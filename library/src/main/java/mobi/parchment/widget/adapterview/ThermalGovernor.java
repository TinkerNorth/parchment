// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.view.Display;
import androidx.annotation.RequiresApi;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Three-tier thermal degradation governor backed by {@link PowerManager} headroom and status APIs.
 *
 * <p>Delegates pure rate-limiting, hysteresis, threshold calibration, monotonic session-token
 * filtering, and detach reset to {@link ThermalPolicyMachine}, and shares platform listeners and
 * cached live readings across attached views via a refcounted {@link ThermalSignalHub}.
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

    interface TierListener {
        void onThermalTierChanged();
    }

    private TierListener mTierListener;
    private final ThermalSignalSource mSource;
    private final Object mHubKey;
    private final int mDeviceId;
    private final Executor mMainExecutor;
    final ThermalPolicyMachine mMachine = new ThermalPolicyMachine();
    ThermalSignalHub mActiveHub;

    static ThermalGovernor create(final Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return new ThermalGovernor(null, 0, null, null);
        }
        final int deviceId =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                        ? Api34.deviceId(context)
                        : 0;
        final Context appContext = context.getApplicationContext();
        final Context serviceContext =
                appContext != null
                                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                                        || Api34.deviceId(appContext) == deviceId)
                        ? appContext
                        : context;
        final PowerManager powerManager = resolvePowerManager(serviceContext);
        if (powerManager == null) {
            return new ThermalGovernor(null, 0, null, null);
        }
        return new ThermalGovernor(
                powerManager, deviceId, Api29.mainExecutor(serviceContext), null);
    }

    static ThermalGovernor createShared(
            final Object hubKey, final int deviceId, final ThermalSignalSource source) {
        return new ThermalGovernor(
                Objects.requireNonNull(hubKey, "hubKey"),
                deviceId,
                null,
                Objects.requireNonNull(source, "source"));
    }

    ThermalGovernor(final ThermalSignalSource source) {
        this(null, 0, null, Objects.requireNonNull(source, "source"));
    }

    private ThermalGovernor(
            final Object hubKey,
            final int deviceId,
            final Executor mainExecutor,
            final ThermalSignalSource source) {
        mHubKey = hubKey;
        mDeviceId = deviceId;
        mMainExecutor = mainExecutor;
        mSource = source;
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
        if (mHubKey != null) {
            ThermalSignalHub.acquire(mHubKey, mDeviceId, mMainExecutor, mSource, this);
            return;
        }
        if (mSource == null) {
            return;
        }
        final SessionObserver observer = new SessionObserver(this, sessionToken);
        mMachine.setListenersActive(
                safeRegisterHeadroom(mSource, observer), safeRegisterStatus(mSource, observer));
    }

    /** Detaches any registered asynchronous thermal listeners and resets session state. */
    void detach() {
        mTierListener = null;
        if (!mMachine.detach()) {
            return;
        }
        final ThermalSignalHub hub = mActiveHub;
        if (hub != null) {
            mActiveHub = null;
            ThermalSignalHub.release(hub, this);
            return;
        }
        if (mSource != null) {
            safeUnregister(mSource, true, true);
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
        final ThermalSignalHub hub =
                mActiveHub != null
                        ? mActiveHub
                        : (mHubKey != null
                                ? ThermalSignalHub.findActive(mHubKey, mDeviceId)
                                : null);
        if (hub != null) {
            ThermalSignalHub.updateSubscriber(hub, this, nowNanos);
            return tier();
        }
        final PowerManager powerManager =
                mHubKey instanceof PowerManager ? (PowerManager) mHubKey : null;
        if (mSource == null && powerManager == null) {
            return tier();
        }
        final int previous = mMachine.tier();
        pollInto(mMachine, powerManager, mSource, nowNanos);
        notifyIfTierChanged(previous);
        return tier();
    }

    /** Returns the most recently evaluated thermal tier without performing IPC. */
    Tier tier() {
        return TIERS[mMachine.tier()];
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

    void syncFromHub(final ThermalPolicyMachine hubState) {
        final int previous = mMachine.tier();
        mMachine.seedFrom(hubState);
        notifyIfTierChanged(previous);
    }

    private void notifyIfTierChanged(final int previous) {
        if (previous != mMachine.tier() && mTierListener != null) {
            mTierListener.onThermalTierChanged();
        }
    }

    static int fromTier(final Tier tier) {
        return tier == null ? ThermalPolicyMachine.TIER_NOMINAL : tier.ordinal();
    }

    static void pollInto(
            final ThermalPolicyMachine machine,
            final PowerManager powerManager,
            final ThermalSignalSource source,
            final long nowNanos) {
        if (machine.needsThresholdCalibration()) {
            Map<Integer, Float> thresholds = null;
            if (source != null) {
                try {
                    thresholds = source.getThermalHeadroomThresholds();
                } catch (final RuntimeException ignored) {
                    // Fall back to default thresholds.
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                thresholds = Api35.getThermalHeadroomThresholds(powerManager);
            }
            if (thresholds != null) {
                machine.applyThresholds(thresholds);
            }
        }
        if (machine.shouldPollHeadroom(nowNanos)) {
            float headroom = Float.NaN;
            if (source != null) {
                try {
                    headroom = source.getThermalHeadroom(HEADROOM_FORECAST_SECONDS);
                } catch (final RuntimeException ignored) {
                    // Preserve last valid headroom.
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                headroom = Api30.getThermalHeadroom(powerManager, HEADROOM_FORECAST_SECONDS);
            }
            machine.recordHeadroomPoll(nowNanos, headroom);
        }
        if (machine.shouldPollStatus(nowNanos)) {
            int status = STATUS_NONE;
            if (source != null) {
                try {
                    status = source.getCurrentThermalStatus();
                } catch (final RuntimeException ignored) {
                    // Default to STATUS_NONE.
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                status = Api29.getCurrentThermalStatus(powerManager);
            }
            machine.recordStatusPoll(nowNanos, status);
        }
        machine.evaluateTier();
    }

    static boolean safeRegisterHeadroom(
            final ThermalSignalSource source, final HeadroomObserver observer) {
        try {
            return source.registerHeadroomListener(observer);
        } catch (final RuntimeException ignored) {
            return false;
        }
    }

    static boolean safeRegisterStatus(
            final ThermalSignalSource source, final StatusObserver observer) {
        try {
            return source.registerStatusListener(observer);
        } catch (final RuntimeException ignored) {
            return false;
        }
    }

    static void safeUnregister(
            final ThermalSignalSource source, final boolean headroom, final boolean status) {
        if (headroom) {
            try {
                source.unregisterHeadroomListener();
            } catch (final RuntimeException ignored) {
                // Best-effort cleanup on detach.
            }
        }
        if (status) {
            try {
                source.unregisterStatusListener();
            } catch (final RuntimeException ignored) {
                // Best-effort cleanup on detach.
            }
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

    /**
     * Compact refcounted thermal hub keyed by {@code (PowerManager, deviceId)}.
     *
     * <p>Shares both thermal status (API 29+) and headroom (API 36+) system listeners, caches
     * thresholds and live readings across attached views via {@link #mState}, and unregisters and
     * clears all state as soon as {@code refCount} drops to {@code 0}.
     */
    static final class ThermalSignalHub implements HeadroomObserver, StatusObserver {
        private static final ArrayList<WeakReference<ThermalSignalHub>> sHubs =
                new ArrayList<WeakReference<ThermalSignalHub>>(2);

        private final WeakReference<Object> mKeyRef;
        private final int mDeviceId;
        private final ThermalSignalSource mSource;
        private final ThermalPolicyMachine mState = new ThermalPolicyMachine();
        private final ArrayList<WeakReference<ThermalGovernor>> mSubscribers =
                new ArrayList<WeakReference<ThermalGovernor>>(4);

        int mRefCount;
        private Object mHeadroomListener;
        private Object mStatusListener;
        private boolean mSourceHeadroomRegistered;
        private boolean mSourceStatusRegistered;

        private ThermalSignalHub(
                final Object key, final int deviceId, final ThermalSignalSource source) {
            mKeyRef = new WeakReference<Object>(key);
            mDeviceId = deviceId;
            mSource = source;
        }

        static synchronized ThermalSignalHub findActive(final Object key, final int deviceId) {
            for (int i = sHubs.size() - 1; i >= 0; i--) {
                final ThermalSignalHub hub = sHubs.get(i).get();
                final Object hubKey = hub != null ? hub.mKeyRef.get() : null;
                if (hubKey == null) {
                    sHubs.remove(i);
                } else if (hubKey == key && hub.mDeviceId == deviceId) {
                    return hub;
                }
            }
            return null;
        }

        static synchronized void acquire(
                final Object key,
                final int deviceId,
                final Executor executor,
                final ThermalSignalSource source,
                final ThermalGovernor governor) {
            ThermalSignalHub hub = findActive(key, deviceId);
            final boolean isFirst = hub == null;
            if (isFirst) {
                hub = new ThermalSignalHub(key, deviceId, source);
                hub.mState.beginAttach();
                sHubs.add(new WeakReference<ThermalSignalHub>(hub));
            }
            hub.mRefCount++;
            hub.mSubscribers.add(new WeakReference<ThermalGovernor>(governor));
            governor.mActiveHub = hub;
            if (!isFirst) {
                governor.syncFromHub(hub.mState);
                return;
            }
            final boolean headroomActive = hub.registerHeadroom(executor);
            final boolean statusActive = hub.mRefCount > 0 && hub.registerStatus(executor);
            if (hub.mRefCount <= 0) {
                hub.unregisterListeners();
                return;
            }
            hub.mState.setListenersActive(headroomActive, statusActive);
            for (int i = hub.mSubscribers.size() - 1; i >= 0; i--) {
                final ThermalGovernor sub = hub.mSubscribers.get(i).get();
                if (sub == null) {
                    hub.mSubscribers.remove(i);
                } else if (sub.mActiveHub == hub) {
                    sub.mMachine.setListenersActive(headroomActive, statusActive);
                }
            }
        }

        static synchronized void release(
                final ThermalSignalHub hub, final ThermalGovernor governor) {
            for (int i = hub.mSubscribers.size() - 1; i >= 0; i--) {
                final ThermalGovernor sub = hub.mSubscribers.get(i).get();
                if (sub == null || sub == governor) {
                    hub.mSubscribers.remove(i);
                }
            }
            if (hub.mRefCount > 0 && --hub.mRefCount > 0) {
                return;
            }
            for (int i = sHubs.size() - 1; i >= 0; i--) {
                final ThermalSignalHub entry = sHubs.get(i).get();
                if (entry == null || entry == hub) {
                    sHubs.remove(i);
                }
            }
            hub.mState.detach();
            hub.mSubscribers.clear();
            hub.unregisterListeners();
        }

        static synchronized void updateSubscriber(
                final ThermalSignalHub hub, final ThermalGovernor governor, final long nowNanos) {
            if (hub.mRefCount <= 0) {
                return;
            }
            pollInto(hub.mState, hub.powerManager(), hub.mSource, nowNanos);
            governor.syncFromHub(hub.mState);
        }

        @Override
        public void onHeadroomChanged(final float headroom, final Map<Integer, Float> thresholds) {
            dispatchHeadroom(this, headroom, thresholds);
        }

        @Override
        public void onThermalStatusChanged(final int status) {
            dispatchStatus(this, status);
        }

        private static synchronized void dispatchHeadroom(
                final ThermalSignalHub hub,
                final float headroom,
                final Map<Integer, Float> thresholds) {
            if (hub.mRefCount <= 0) {
                return;
            }
            hub.mState.onHeadroomPush(hub.mState.sessionToken(), headroom, thresholds);
            hub.notifySubscribersLocked();
        }

        private static synchronized void dispatchStatus(
                final ThermalSignalHub hub, final int status) {
            if (hub.mRefCount <= 0) {
                return;
            }
            hub.mState.onStatusPush(hub.mState.sessionToken(), status);
            hub.notifySubscribersLocked();
        }

        private void notifySubscribersLocked() {
            for (int i = mSubscribers.size() - 1; i >= 0; i--) {
                if (i >= mSubscribers.size()) {
                    i = mSubscribers.size();
                    continue;
                }
                final ThermalGovernor sub = mSubscribers.get(i).get();
                if (sub == null) {
                    mSubscribers.remove(i);
                } else if (sub.mActiveHub == this) {
                    sub.syncFromHub(mState);
                }
            }
        }

        private PowerManager powerManager() {
            final Object key = mKeyRef.get();
            return key instanceof PowerManager ? (PowerManager) key : null;
        }

        private boolean registerHeadroom(final Executor executor) {
            if (mSource != null) {
                mSourceHeadroomRegistered = safeRegisterHeadroom(mSource, this);
                return mSourceHeadroomRegistered;
            }
            final PowerManager powerManager = powerManager();
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA
                    || powerManager == null
                    || executor == null) {
                return false;
            }
            mHeadroomListener = Api36.addHeadroomListener(powerManager, executor, this);
            return mHeadroomListener != null;
        }

        private boolean registerStatus(final Executor executor) {
            if (mSource != null) {
                mSourceStatusRegistered = safeRegisterStatus(mSource, this);
                return mSourceStatusRegistered;
            }
            final PowerManager powerManager = powerManager();
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                    || powerManager == null
                    || executor == null) {
                return false;
            }
            mStatusListener = Api29.addStatusListener(powerManager, executor, this);
            return mStatusListener != null;
        }

        private void unregisterListeners() {
            if (mSource != null) {
                final boolean headroom = mSourceHeadroomRegistered;
                final boolean status = mSourceStatusRegistered;
                mSourceHeadroomRegistered = false;
                mSourceStatusRegistered = false;
                safeUnregister(mSource, headroom, status);
                return;
            }
            final PowerManager powerManager = powerManager();
            final Object headroom = mHeadroomListener;
            mHeadroomListener = null;
            if (headroom != null
                    && powerManager != null
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                Api36.removeHeadroomListener(powerManager, headroom);
            }
            final Object status = mStatusListener;
            mStatusListener = null;
            if (status != null
                    && powerManager != null
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Api29.removeStatusListener(powerManager, status);
            }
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

    @RequiresApi(Build.VERSION_CODES.Q)
    private static final class Api29 implements PowerManager.OnThermalStatusChangedListener {
        private final StatusObserver mObserver;

        private Api29(final StatusObserver observer) {
            mObserver = observer;
        }

        @Override
        public void onThermalStatusChanged(final int status) {
            mObserver.onThermalStatusChanged(status);
        }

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

        static Object addStatusListener(
                final PowerManager powerManager,
                final Executor executor,
                final StatusObserver observer) {
            final Api29 listener = new Api29(observer);
            try {
                powerManager.addThermalStatusListener(executor, listener);
                return listener;
            } catch (final RuntimeException ignored) {
                return null;
            }
        }

        static void removeStatusListener(final PowerManager powerManager, final Object listener) {
            try {
                powerManager.removeThermalStatusListener(
                        (PowerManager.OnThermalStatusChangedListener) listener);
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

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private static final class Api34 {
        static int deviceId(final Context context) {
            try {
                return context.getDeviceId();
            } catch (final RuntimeException ignored) {
                return 0;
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
    private static final class Api36 implements PowerManager.OnThermalHeadroomChangedListener {
        private final HeadroomObserver mObserver;

        private Api36(final HeadroomObserver observer) {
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

        static float suggestedNormalFrameRate(final Display display) {
            try {
                return display.getSuggestedFrameRate(Display.FRAME_RATE_CATEGORY_NORMAL);
            } catch (final RuntimeException ignored) {
                return 0f;
            }
        }

        static Object addHeadroomListener(
                final PowerManager powerManager,
                final Executor executor,
                final HeadroomObserver observer) {
            final Api36 listener = new Api36(observer);
            try {
                powerManager.addThermalHeadroomListener(executor, listener);
                return listener;
            } catch (final RuntimeException ignored) {
                return null;
            }
        }

        static void removeHeadroomListener(final PowerManager powerManager, final Object listener) {
            try {
                powerManager.removeThermalHeadroomListener(
                        (PowerManager.OnThermalHeadroomChangedListener) listener);
            } catch (final RuntimeException ignored) {
                // Best-effort cleanup on detach.
            }
        }
    }
}
