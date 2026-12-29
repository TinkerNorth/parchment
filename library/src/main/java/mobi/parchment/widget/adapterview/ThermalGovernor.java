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
 * <p>Delegates pure rate-limiting, hysteresis, threshold calibration, monotonic session-token
 * filtering, and detach reset to {@link ThermalPolicyMachine}.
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

    static final long HEADROOM_POLL_INTERVAL_NANOS =
            ThermalPolicyMachine.HEADROOM_POLL_INTERVAL_NANOS;
    static final long STATUS_POLL_INTERVAL_NANOS = ThermalPolicyMachine.STATUS_POLL_INTERVAL_NANOS;
    static final int HEADROOM_FORECAST_SECONDS = ThermalPolicyMachine.HEADROOM_FORECAST_SECONDS;

    static final float DEFAULT_MODERATE_THRESHOLD = ThermalPolicyMachine.DEFAULT_MODERATE_THRESHOLD;
    static final float DEFAULT_SEVERE_THRESHOLD = ThermalPolicyMachine.DEFAULT_SEVERE_THRESHOLD;
    static final float MIN_MODERATE_THRESHOLD = ThermalPolicyMachine.MIN_MODERATE_THRESHOLD;
    static final float MAX_MODERATE_THRESHOLD = ThermalPolicyMachine.MAX_MODERATE_THRESHOLD;
    static final float MIN_THRESHOLD_GAP = ThermalPolicyMachine.MIN_THRESHOLD_GAP;
    static final float MAX_SEVERE_THRESHOLD = ThermalPolicyMachine.MAX_SEVERE_THRESHOLD;
    static final float HYSTERESIS = ThermalPolicyMachine.HYSTERESIS;

    static final float NOMINAL_MAX_FRAME_RATE_HZ = ThermalPolicyMachine.NOMINAL_MAX_FRAME_RATE_HZ;
    static final float MODERATE_MAX_FRAME_RATE_HZ = ThermalPolicyMachine.MODERATE_MAX_FRAME_RATE_HZ;
    static final float SEVERE_MAX_FRAME_RATE_HZ = ThermalPolicyMachine.SEVERE_MAX_FRAME_RATE_HZ;

    /** Mirror of {@code PowerManager.THERMAL_STATUS_*} values safe to reference on minSdk 21. */
    static final int STATUS_NONE = ThermalPolicyMachine.STATUS_NONE;

    static final int STATUS_LIGHT = ThermalPolicyMachine.STATUS_LIGHT;
    static final int STATUS_MODERATE = ThermalPolicyMachine.STATUS_MODERATE;
    static final int STATUS_SEVERE = ThermalPolicyMachine.STATUS_SEVERE;

    private static final Tier[] TIERS = new Tier[] {Tier.NOMINAL, Tier.MODERATE, Tier.SEVERE};
    private static final ThermalSignalSource NO_OP_SOURCE = new NoOpThermalSignalSource();

    interface TierListener {
        void onThermalTierChanged();
    }

    private TierListener mTierListener;
    private final ThermalSignalSource mSource;
    private final ThermalPolicyMachine mMachine = new ThermalPolicyMachine();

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
        attach(null);
    }

    void attach(final TierListener listener) {
        if (mMachine.isAttached()) {
            return;
        }
        mTierListener = listener;
        final long sessionToken = mMachine.beginAttach();
        final SessionObserver observer = new SessionObserver(this, sessionToken);
        final boolean headroomActive = safeRegisterHeadroomListener(observer);
        final boolean statusActive = safeRegisterStatusListener(observer);
        mMachine.setListenersActive(headroomActive, statusActive);
    }

    /** Detaches any registered asynchronous thermal listeners and resets session state. */
    void detach() {
        mTierListener = null;
        if (!mMachine.detach()) {
            return;
        }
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
        if (mMachine.shouldPollHeadroom(nowNanos)) {
            mMachine.recordHeadroomPoll(nowNanos, safeGetThermalHeadroom());
        }
        if (mMachine.shouldPollStatus(nowNanos)) {
            mMachine.recordStatusPoll(nowNanos, safeGetCurrentThermalStatus());
        }
        final int previous = mMachine.tier();
        mMachine.evaluateTier();
        notifyIfTierChanged(previous);
        return tier();
    }

    /** Returns the most recently evaluated thermal tier without performing IPC. */
    Tier tier() {
        return toTier(mMachine.tier());
    }

    /** Clamps the configured speculative prefetch count according to the active thermal tier. */
    int clampPrefetchCount(final int configured) {
        return ThermalPolicyMachine.clampPrefetchCount(mMachine.tier(), configured);
    }

    static int clampPrefetchCount(final Tier tier, final int configured) {
        return ThermalPolicyMachine.clampPrefetchCount(fromTier(tier), configured);
    }

    /**
     * Returns the frame rate ceiling in Hz for the active tier, or {@code 0f} when uncapped.
     *
     * @param display optional active display queried on API 36+ for the normal suggested frame rate
     * @return frame rate ceiling in Hz, or {@code 0f} when uncapped
     */
    float maxFrameRateHz(final Display display) {
        final float refreshRate = display != null ? display.getRefreshRate() : 0f;
        return ThermalPolicyMachine.maxFrameRateHz(
                mMachine.tier(), suggestedNormalFrameRateHz(display), refreshRate);
    }

    /**
     * Returns the frame rate ceiling in Hz for the active tier given an optional suggested normal
     * display frame rate.
     */
    float maxFrameRateHz(final float suggestedNormalHz) {
        return ThermalPolicyMachine.maxFrameRateHz(mMachine.tier(), suggestedNormalHz);
    }

    static float maxFrameRateHz(final Tier tier, final float suggestedNormalHz) {
        return ThermalPolicyMachine.maxFrameRateHz(fromTier(tier), suggestedNormalHz);
    }

    /**
     * Returns {@code true} when thermal pressure requires parallax stages to degrade to
     * reduced-motion snap cuts.
     */
    boolean forceReducedParallaxMotion() {
        return ThermalPolicyMachine.forceReducedParallaxMotion(mMachine.tier());
    }

    static boolean forceReducedParallaxMotion(final Tier tier) {
        return ThermalPolicyMachine.forceReducedParallaxMotion(fromTier(tier));
    }

    float moderateThreshold() {
        return mMachine.moderateThreshold();
    }

    float severeThreshold() {
        return mMachine.severeThreshold();
    }

    float lastValidHeadroom() {
        return mMachine.lastValidHeadroom();
    }

    long sessionToken() {
        return mMachine.sessionToken();
    }

    void onHeadroomPush(
            final long sessionToken, final float headroom, final Map<Integer, Float> thresholds) {
        final int previous = mMachine.tier();
        mMachine.onHeadroomPush(sessionToken, headroom, thresholds);
        notifyIfTierChanged(previous);
    }

    void onStatusPush(final long sessionToken, final int status) {
        final int previous = mMachine.tier();
        mMachine.onStatusPush(sessionToken, status);
        notifyIfTierChanged(previous);
    }

    private void notifyIfTierChanged(final int previous) {
        if (previous != mMachine.tier() && mTierListener != null) {
            mTierListener.onThermalTierChanged();
        }
    }

    static int fromTier(final Tier tier) {
        if (tier == null) {
            return ThermalPolicyMachine.TIER_NOMINAL;
        }
        return tier.ordinal();
    }

    private static Tier toTier(final int tierOrdinal) {
        return TIERS[tierOrdinal];
    }

    private boolean safeRegisterHeadroomListener(final HeadroomObserver observer) {
        try {
            return mSource.registerHeadroomListener(observer);
        } catch (final RuntimeException ignored) {
            return false;
        }
    }

    private boolean safeRegisterStatusListener(final StatusObserver observer) {
        try {
            return mSource.registerStatusListener(observer);
        } catch (final RuntimeException ignored) {
            return false;
        }
    }

    private void calibrateThresholdsOnce() {
        if (!mMachine.needsThresholdCalibration()) {
            return;
        }
        final Map<Integer, Float> thresholds;
        try {
            thresholds = mSource.getThermalHeadroomThresholds();
        } catch (final RuntimeException ignored) {
            return;
        }
        mMachine.applyThresholds(thresholds);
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

    private static final class NoOpThermalSignalSource implements ThermalSignalSource {
        NoOpThermalSignalSource() {}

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
    }

    private static final class SessionObserver implements HeadroomObserver, StatusObserver {
        private final ThermalGovernor mGovernor;
        private final long mSessionToken;

        SessionObserver(final ThermalGovernor governor, final long sessionToken) {
            mGovernor = governor;
            mSessionToken = sessionToken;
        }

        @Override
        public void onHeadroomChanged(final float headroom, final Map<Integer, Float> thresholds) {
            mGovernor.onHeadroomPush(mSessionToken, headroom, thresholds);
        }

        @Override
        public void onThermalStatusChanged(final int status) {
            mGovernor.onStatusPush(mSessionToken, status);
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
    private static final class Api29StatusListener
            implements PowerManager.OnThermalStatusChangedListener {
        private final StatusObserver mObserver;

        Api29StatusListener(final StatusObserver observer) {
            mObserver = observer;
        }

        @Override
        public void onThermalStatusChanged(final int status) {
            mObserver.onThermalStatusChanged(status);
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
                    new Api29StatusListener(observer);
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
    private static final class Api36HeadroomListener
            implements PowerManager.OnThermalHeadroomChangedListener {
        private final HeadroomObserver mObserver;

        Api36HeadroomListener(final HeadroomObserver observer) {
            mObserver = observer;
        }

        @Override
        public void onThermalHeadroomChanged(
                final float headroom,
                final float forecastHeadroom,
                final int forecastSeconds,
                final Map<Integer, Float> thresholds) {
            final float selected =
                    ThermalPolicyMachine.isValidHeadroom(forecastHeadroom)
                            ? forecastHeadroom
                            : headroom;
            mObserver.onHeadroomChanged(selected, thresholds);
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
                    new Api36HeadroomListener(observer);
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
