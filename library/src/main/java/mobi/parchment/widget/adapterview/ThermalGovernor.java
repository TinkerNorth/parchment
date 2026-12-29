// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.view.Display;
import androidx.annotation.RequiresApi;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Three-tier thermal degradation governor backed by {@link PowerManager} headroom and status APIs.
 *
 * <p>Polls {@code PowerManager.getThermalHeadroom(10)} at most once every 10 seconds to respect
 * AOSP's rate-limit contract, uses {@code PowerManager.getCurrentThermalStatus()} as a low-latency
 * fallback signal, calibrates tier thresholds once on API 35+, and applies de-escalation hysteresis
 * so readings near a threshold do not oscillate between frame-rate ceilings.
 */
final class ThermalGovernor {

    /** Thermal degradation tier ordered from least to most constrained. */
    enum Tier {
        /** Unconstrained prefetch, full ARR frame rate, and continuous parallax motion. */
        NOMINAL,
        /** Prefetch clamped to 1 item and frame rate capped at 90 Hz (or API 36 normal rate). */
        MODERATE,
        /** Speculative prefetch suspended, frame rate capped at 60 Hz, and reduced parallax. */
        SEVERE
    }

    /** Callback receiving asynchronous thermal headroom updates on API 36+. */
    interface HeadroomObserver {
        void onHeadroomChanged(float headroom, Map<Integer, Float> thresholds);
    }

    /** Callback receiving asynchronous thermal status updates on API 29+. */
    interface StatusObserver {
        void onThermalStatusChanged(int status);
    }

    /** Platform thermal signal abstraction enabling deterministic unit testing. */
    interface ThermalSignalSource {
        /**
         * Returns the predicted thermal headroom over {@code forecastSeconds}, or {@link Float#NaN}
         * when unavailable.
         */
        float getThermalHeadroom(int forecastSeconds);

        /**
         * Returns the current thermal status code matching {@code PowerManager.THERMAL_STATUS_*},
         * or {@link #STATUS_NONE} when unavailable.
         */
        int getCurrentThermalStatus();

        /**
         * Returns device-calibrated thermal headroom thresholds keyed by {@code
         * PowerManager.THERMAL_STATUS_*}, or {@code null} when unavailable.
         */
        Map<Integer, Float> getThermalHeadroomThresholds();

        /** Registers an asynchronous headroom observer when supported by the platform. */
        default boolean registerHeadroomListener(final HeadroomObserver observer) {
            return false;
        }

        /** Unregisters a previously registered headroom observer. */
        default void unregisterHeadroomListener() {}

        /** Registers an asynchronous thermal status observer on API 29+. */
        default boolean registerStatusListener(final StatusObserver observer) {
            return false;
        }

        /** Unregisters a previously registered thermal status observer. */
        default void unregisterStatusListener() {}
    }

    static final long HEADROOM_POLL_INTERVAL_NANOS = 10_000_000_000L;
    static final long STATUS_POLL_INTERVAL_NANOS = 1_000_000_000L;
    static final int HEADROOM_FORECAST_SECONDS = 10;

    static final float DEFAULT_MODERATE_THRESHOLD = 0.70f;
    static final float DEFAULT_SEVERE_THRESHOLD = 0.85f;
    static final float MIN_MODERATE_THRESHOLD = 0.50f;
    static final float MAX_MODERATE_THRESHOLD = 0.90f;
    static final float MIN_THRESHOLD_GAP = 0.05f;
    static final float MAX_SEVERE_THRESHOLD = 1.00f;
    static final float HYSTERESIS = 0.04f;

    static final float NOMINAL_MAX_FRAME_RATE_HZ = 0f;
    static final float MODERATE_MAX_FRAME_RATE_HZ = 90f;
    static final float SEVERE_MAX_FRAME_RATE_HZ = 60f;

    /** Mirror of {@code PowerManager.THERMAL_STATUS_*} values safe to reference on minSdk 21. */
    static final int STATUS_NONE = 0;

    static final int STATUS_LIGHT = 1;
    static final int STATUS_MODERATE = 2;
    static final int STATUS_SEVERE = 3;

    private static final ThermalSignalSource NO_OP_SOURCE =
            new ThermalSignalSource() {
                @Override
                public float getThermalHeadroom(final int forecastSeconds) {
                    return Float.NaN;
                }

                @Override
                public int getCurrentThermalStatus() {
                    return STATUS_NONE;
                }

                @Override
                public Map<Integer, Float> getThermalHeadroomThresholds() {
                    return null;
                }
            };

    private final ThermalSignalSource mSource;
    private final ObserverBridge mObserverBridge = new ObserverBridge(this);

    private Tier mTier = Tier.NOMINAL;
    private float mModerateThreshold = DEFAULT_MODERATE_THRESHOLD;
    private float mSevereThreshold = DEFAULT_SEVERE_THRESHOLD;
    private boolean mThresholdsCalibrated;

    private boolean mHasPolledHeadroom;
    private long mLastHeadroomPollNanos;
    private boolean mHasPolledStatus;
    private long mLastStatusPollNanos;

    private float mLastValidHeadroom = Float.NaN;
    private int mLastThermalStatus = STATUS_NONE;
    private boolean mAttached;
    private boolean mHeadroomListenerActive;
    private boolean mReceivedHeadroomPush;
    private boolean mStatusListenerActive;
    private boolean mReceivedStatusPush;

    static ThermalGovernor create(final Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return new ThermalGovernor(NO_OP_SOURCE);
        }
        final PowerManager powerManager = resolvePowerManager(context);
        if (powerManager == null) {
            return new ThermalGovernor(NO_OP_SOURCE);
        }
        final Executor mainExecutor = Api29.mainExecutor(context);
        return new ThermalGovernor(new PowerManagerThermalSource(powerManager, mainExecutor));
    }

    ThermalGovernor(final ThermalSignalSource source) {
        mSource = Objects.requireNonNull(source, "source");
    }

    /** Attaches asynchronous thermal status (API 29+) and headroom (API 36+) notifications. */
    void attach() {
        if (mAttached) {
            return;
        }
        mAttached = true;
        mReceivedHeadroomPush = false;
        mReceivedStatusPush = false;
        mHeadroomListenerActive = safeRegisterHeadroomListener();
        mStatusListenerActive = safeRegisterStatusListener();
    }

    /** Detaches any registered asynchronous thermal listeners. */
    void detach() {
        if (!mAttached) {
            return;
        }
        mAttached = false;
        mHeadroomListenerActive = false;
        mReceivedHeadroomPush = false;
        mStatusListenerActive = false;
        mReceivedStatusPush = false;
        try {
            mSource.unregisterHeadroomListener();
        } catch (final RuntimeException ignored) {
            // Best-effort cleanup on detach.
        }
        try {
            mSource.unregisterStatusListener();
        } catch (final RuntimeException ignored) {
            // Best-effort cleanup on detach.
        }
    }

    /**
     * Samples rate-limited thermal signals using {@link System#nanoTime()} and returns the tier.
     */
    Tier update() {
        return update(System.nanoTime());
    }

    /**
     * Samples thermal signals subject to strict rate limits and updates the active degradation
     * tier.
     *
     * @param nowNanos monotonic timestamp in nanoseconds
     * @return active thermal tier after evaluation
     */
    Tier update(final long nowNanos) {
        calibrateThresholdsOnce();
        final boolean pushActive = mHeadroomListenerActive && mReceivedHeadroomPush;
        if (!pushActive
                && (!mHasPolledHeadroom
                        || nowNanos - mLastHeadroomPollNanos >= HEADROOM_POLL_INTERVAL_NANOS)) {
            mHasPolledHeadroom = true;
            mLastHeadroomPollNanos = nowNanos;
            final float headroom = safeGetThermalHeadroom();
            if (isValidHeadroom(headroom)) {
                mLastValidHeadroom = headroom;
            }
        }
        final boolean statusPushActive =
                mStatusListenerActive && (mReceivedStatusPush || mHasPolledStatus);
        if (!statusPushActive
                && (!mHasPolledStatus
                        || nowNanos - mLastStatusPollNanos >= STATUS_POLL_INTERVAL_NANOS)) {
            mHasPolledStatus = true;
            mLastStatusPollNanos = nowNanos;
            mLastThermalStatus = safeGetCurrentThermalStatus();
        }
        evaluateTier();
        return mTier;
    }

    /** Returns the most recently evaluated thermal tier without performing IPC. */
    Tier tier() {
        return mTier;
    }

    /** Clamps the configured speculative prefetch count according to the active thermal tier. */
    int clampPrefetchCount(final int configured) {
        return clampPrefetchCount(mTier, configured);
    }

    static int clampPrefetchCount(final Tier tier, final int configured) {
        final int nonNegative = Math.max(0, configured);
        if (tier == null) {
            return nonNegative;
        }
        switch (tier) {
            case SEVERE:
                return 0;
            case MODERATE:
                return Math.min(nonNegative, 1);
            case NOMINAL:
            default:
                return nonNegative;
        }
    }

    /**
     * Returns the frame rate ceiling in Hz for the active tier, or {@code 0f} when uncapped.
     *
     * @param display optional active display queried on API 36+ for the normal suggested frame rate
     * @return frame rate ceiling in Hz, or {@code 0f} when uncapped
     */
    float maxFrameRateHz(final Display display) {
        final float cap = maxFrameRateHz(mTier, suggestedNormalFrameRateHz(display));
        if (cap > 0f && display != null) {
            final float refreshRate = display.getRefreshRate();
            if (isFinite(refreshRate) && refreshRate > 0f) {
                return Math.min(cap, refreshRate);
            }
        }
        return cap;
    }

    /**
     * Returns the frame rate ceiling in Hz for the active tier given an optional suggested normal
     * display frame rate.
     */
    float maxFrameRateHz(final float suggestedNormalHz) {
        return maxFrameRateHz(mTier, suggestedNormalHz);
    }

    static float maxFrameRateHz(final Tier tier, final float suggestedNormalHz) {
        if (tier == null) {
            return NOMINAL_MAX_FRAME_RATE_HZ;
        }
        switch (tier) {
            case SEVERE:
                return SEVERE_MAX_FRAME_RATE_HZ;
            case MODERATE:
                if (isFinite(suggestedNormalHz)
                        && suggestedNormalHz > 0f
                        && suggestedNormalHz <= MODERATE_MAX_FRAME_RATE_HZ) {
                    return suggestedNormalHz;
                }
                return MODERATE_MAX_FRAME_RATE_HZ;
            case NOMINAL:
            default:
                return NOMINAL_MAX_FRAME_RATE_HZ;
        }
    }

    /**
     * Returns {@code true} when thermal pressure requires parallax stages to degrade to
     * reduced-motion snap cuts.
     */
    boolean forceReducedParallaxMotion() {
        return forceReducedParallaxMotion(mTier);
    }

    static boolean forceReducedParallaxMotion(final Tier tier) {
        return tier == Tier.SEVERE;
    }

    float moderateThreshold() {
        return mModerateThreshold;
    }

    float severeThreshold() {
        return mSevereThreshold;
    }

    float lastValidHeadroom() {
        return mLastValidHeadroom;
    }

    int lastThermalStatus() {
        return mLastThermalStatus;
    }

    void onHeadroomPush(final float headroom, final Map<Integer, Float> thresholds) {
        if (thresholds != null && !thresholds.isEmpty()) {
            mThresholdsCalibrated = true;
            applyThresholds(thresholds);
        }
        if (isValidHeadroom(headroom)) {
            mLastValidHeadroom = headroom;
            mReceivedHeadroomPush = true;
        }
        evaluateTier();
    }

    void onStatusPush(final int status) {
        mLastThermalStatus = status;
        mHasPolledStatus = true;
        mReceivedStatusPush = true;
        evaluateTier();
    }

    private boolean safeRegisterHeadroomListener() {
        try {
            return mSource.registerHeadroomListener(mObserverBridge);
        } catch (final RuntimeException ignored) {
            return false;
        }
    }

    private boolean safeRegisterStatusListener() {
        try {
            return mSource.registerStatusListener(mObserverBridge);
        } catch (final RuntimeException ignored) {
            return false;
        }
    }

    private void calibrateThresholdsOnce() {
        if (mThresholdsCalibrated) {
            return;
        }
        mThresholdsCalibrated = true;
        final Map<Integer, Float> thresholds;
        try {
            thresholds = mSource.getThermalHeadroomThresholds();
        } catch (final RuntimeException ignored) {
            return;
        }
        applyThresholds(thresholds);
    }

    private void applyThresholds(final Map<Integer, Float> thresholds) {
        float moderate = DEFAULT_MODERATE_THRESHOLD;
        float severeCandidate = DEFAULT_SEVERE_THRESHOLD;
        if (thresholds != null) {
            final Float rawModerate = thresholds.get(STATUS_MODERATE);
            if (rawModerate != null && isFinite(rawModerate)) {
                moderate = clamp(rawModerate, MIN_MODERATE_THRESHOLD, MAX_MODERATE_THRESHOLD);
            }
            final Float rawSevere = thresholds.get(STATUS_SEVERE);
            if (rawSevere != null && isFinite(rawSevere)) {
                severeCandidate = rawSevere;
            }
        }
        final float severe =
                clamp(severeCandidate, moderate + MIN_THRESHOLD_GAP, MAX_SEVERE_THRESHOLD);
        mModerateThreshold = moderate;
        mSevereThreshold = severe;
    }

    private float safeGetThermalHeadroom() {
        try {
            return mSource.getThermalHeadroom(HEADROOM_FORECAST_SECONDS);
        } catch (final RuntimeException ignored) {
            return Float.NaN;
        }
    }

    private int safeGetCurrentThermalStatus() {
        try {
            return mSource.getCurrentThermalStatus();
        } catch (final RuntimeException ignored) {
            return STATUS_NONE;
        }
    }

    private void evaluateTier() {
        final Tier statusTier = tierFromStatus(mLastThermalStatus);
        final Tier headroomTier = tierFromHeadroom(mLastValidHeadroom, mTier);
        mTier = statusTier.ordinal() >= headroomTier.ordinal() ? statusTier : headroomTier;
    }

    private static Tier tierFromStatus(final int status) {
        if (status >= STATUS_SEVERE) {
            return Tier.SEVERE;
        }
        if (status == STATUS_MODERATE) {
            return Tier.MODERATE;
        }
        return Tier.NOMINAL;
    }

    private Tier tierFromHeadroom(final float headroom, final Tier currentTier) {
        if (!isValidHeadroom(headroom)) {
            return Tier.NOMINAL;
        }
        final float moderateExit = mModerateThreshold - HYSTERESIS;
        final float severeExit = mSevereThreshold - HYSTERESIS;
        switch (currentTier) {
            case SEVERE:
                if (headroom >= severeExit) {
                    return Tier.SEVERE;
                }
                if (headroom >= moderateExit) {
                    return Tier.MODERATE;
                }
                return Tier.NOMINAL;
            case MODERATE:
                if (headroom >= mSevereThreshold) {
                    return Tier.SEVERE;
                }
                if (headroom < moderateExit) {
                    return Tier.NOMINAL;
                }
                return Tier.MODERATE;
            case NOMINAL:
            default:
                if (headroom >= mSevereThreshold) {
                    return Tier.SEVERE;
                }
                if (headroom >= mModerateThreshold) {
                    return Tier.MODERATE;
                }
                return Tier.NOMINAL;
        }
    }

    private static boolean isValidHeadroom(final float value) {
        return isFinite(value) && value >= 0f;
    }

    private static boolean isFinite(final float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value);
    }

    private static float clamp(final float value, final float min, final float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static PowerManager resolvePowerManager(final Context context) {
        try {
            final Object service = context.getSystemService(Context.POWER_SERVICE);
            return service instanceof PowerManager ? (PowerManager) service : null;
        } catch (final RuntimeException ignored) {
            return null;
        }
    }

    private static float suggestedNormalFrameRateHz(final Display display) {
        if (display == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            return 0f;
        }
        return Api36.suggestedNormalFrameRate(display);
    }

    private static final class ObserverBridge implements HeadroomObserver, StatusObserver {
        private final ThermalGovernor mGovernor;

        ObserverBridge(final ThermalGovernor governor) {
            mGovernor = governor;
        }

        @Override
        public void onHeadroomChanged(final float headroom, final Map<Integer, Float> thresholds) {
            mGovernor.onHeadroomPush(headroom, thresholds);
        }

        @Override
        public void onThermalStatusChanged(final int status) {
            mGovernor.onStatusPush(status);
        }
    }

    private interface HeadroomListenerRegistration {
        boolean register(PowerManager powerManager, Executor executor, HeadroomObserver observer);

        void unregister(PowerManager powerManager);
    }

    private interface StatusListenerRegistration {
        boolean register(PowerManager powerManager, Executor executor, StatusObserver observer);

        void unregister(PowerManager powerManager);
    }

    private static final class PowerManagerThermalSource implements ThermalSignalSource {
        private final PowerManager mPowerManager;
        private final Executor mMainExecutor;
        private final HeadroomListenerRegistration mListenerRegistration;
        private final StatusListenerRegistration mStatusRegistration;

        PowerManagerThermalSource(final PowerManager powerManager, final Executor mainExecutor) {
            mPowerManager = powerManager;
            mMainExecutor = mainExecutor;
            mListenerRegistration =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
                            ? new Api36HeadroomListenerRegistration()
                            : null;
            mStatusRegistration =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                            ? new Api29StatusListenerRegistration()
                            : null;
        }

        @Override
        public float getThermalHeadroom(final int forecastSeconds) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                return Float.NaN;
            }
            return Api30.getThermalHeadroom(mPowerManager, forecastSeconds);
        }

        @Override
        public int getCurrentThermalStatus() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                return STATUS_NONE;
            }
            return Api29.getCurrentThermalStatus(mPowerManager);
        }

        @Override
        public Map<Integer, Float> getThermalHeadroomThresholds() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                return null;
            }
            return Api35.getThermalHeadroomThresholds(mPowerManager);
        }

        @Override
        public boolean registerHeadroomListener(final HeadroomObserver observer) {
            if (mListenerRegistration == null || mMainExecutor == null || observer == null) {
                return false;
            }
            return mListenerRegistration.register(mPowerManager, mMainExecutor, observer);
        }

        @Override
        public void unregisterHeadroomListener() {
            if (mListenerRegistration != null) {
                mListenerRegistration.unregister(mPowerManager);
            }
        }

        @Override
        public boolean registerStatusListener(final StatusObserver observer) {
            if (mStatusRegistration == null || mMainExecutor == null || observer == null) {
                return false;
            }
            return mStatusRegistration.register(mPowerManager, mMainExecutor, observer);
        }

        @Override
        public void unregisterStatusListener() {
            if (mStatusRegistration != null) {
                mStatusRegistration.unregister(mPowerManager);
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static final class Api29 {
        static Executor mainExecutor(final Context context) {
            try {
                return context.getMainExecutor();
            } catch (final RuntimeException ignored) {
                return null;
            }
        }

        static int getCurrentThermalStatus(final PowerManager powerManager) {
            try {
                return powerManager.getCurrentThermalStatus();
            } catch (final RuntimeException ignored) {
                return PowerManager.THERMAL_STATUS_NONE;
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static final class Api29StatusListenerRegistration
            implements StatusListenerRegistration {
        private PowerManager.OnThermalStatusChangedListener mListener;

        @Override
        public boolean register(
                final PowerManager powerManager,
                final Executor executor,
                final StatusObserver observer) {
            if (mListener != null) {
                return true;
            }
            final PowerManager.OnThermalStatusChangedListener listener =
                    observer::onThermalStatusChanged;
            try {
                powerManager.addThermalStatusListener(executor, listener);
                mListener = listener;
                return true;
            } catch (final RuntimeException ignored) {
                return false;
            }
        }

        @Override
        public void unregister(final PowerManager powerManager) {
            final PowerManager.OnThermalStatusChangedListener listener = mListener;
            if (listener == null) {
                return;
            }
            mListener = null;
            try {
                powerManager.removeThermalStatusListener(listener);
            } catch (final RuntimeException ignored) {
                // Best-effort cleanup on detach.
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private static final class Api30 {
        static float getThermalHeadroom(
                final PowerManager powerManager, final int forecastSeconds) {
            try {
                return powerManager.getThermalHeadroom(forecastSeconds);
            } catch (final RuntimeException ignored) {
                return Float.NaN;
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private static final class Api35 {
        static Map<Integer, Float> getThermalHeadroomThresholds(final PowerManager powerManager) {
            try {
                return powerManager.getThermalHeadroomThresholds();
            } catch (final RuntimeException ignored) {
                return null;
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private static final class Api36 {
        static float suggestedNormalFrameRate(final Display display) {
            try {
                return display.getSuggestedFrameRate(Display.FRAME_RATE_CATEGORY_NORMAL);
            } catch (final RuntimeException ignored) {
                return 0f;
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private static final class Api36HeadroomListenerRegistration
            implements HeadroomListenerRegistration {
        private PowerManager.OnThermalHeadroomChangedListener mListener;

        @Override
        public boolean register(
                final PowerManager powerManager,
                final Executor executor,
                final HeadroomObserver observer) {
            if (mListener != null) {
                return true;
            }
            final PowerManager.OnThermalHeadroomChangedListener listener =
                    (headroom, forecastHeadroom, forecastSeconds, thresholds) -> {
                        final float selected =
                                isValidHeadroom(forecastHeadroom) ? forecastHeadroom : headroom;
                        observer.onHeadroomChanged(selected, thresholds);
                    };
            try {
                powerManager.addThermalHeadroomListener(executor, listener);
                mListener = listener;
                return true;
            } catch (final RuntimeException ignored) {
                return false;
            }
        }

        @Override
        public void unregister(final PowerManager powerManager) {
            final PowerManager.OnThermalHeadroomChangedListener listener = mListener;
            if (listener == null) {
                return;
            }
            mListener = null;
            try {
                powerManager.removeThermalHeadroomListener(listener);
            } catch (final RuntimeException ignored) {
                // Best-effort cleanup on detach.
            }
        }
    }
}
