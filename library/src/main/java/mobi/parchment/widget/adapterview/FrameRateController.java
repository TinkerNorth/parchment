// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.FrameRateVelocityPoint;
import android.view.View;
import androidx.annotation.RequiresApi;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Adaptive Refresh Rate (ARR) frame-rate and content-velocity controller for API 35–37.
 *
 * <p>Delegates pure voting policy, timing, thermal capping, and fixed-rate TV suppression to {@link
 * FrameRatePolicy}, while sharing display capability caches and a single refcounted {@link
 * DisplayManager.DisplayListener} inside {@link DisplayCapabilityCache} so steady-state 120–144 Hz
 * scrolling performs zero {@code Display.getMode()} lookups.
 */
final class FrameRateController {

    /** Platform ARR sink abstraction enabling deterministic JVM testing across API 21–37. */
    interface ArrTarget extends FrameRatePolicy.Sink {}

    static final long NO_FRAME = FrameRatePolicy.NO_FRAME;

    /** Mirror of {@code View.REQUESTED_FRAME_RATE_CATEGORY_*} values safe on minSdk 21. */
    static final float FRAME_RATE_CATEGORY_DEFAULT = FrameRatePolicy.FRAME_RATE_CATEGORY_DEFAULT;

    static final float FRAME_RATE_CATEGORY_NO_PREFERENCE =
            FrameRatePolicy.FRAME_RATE_CATEGORY_NO_PREFERENCE;
    static final float FRAME_RATE_CATEGORY_LOW = FrameRatePolicy.FRAME_RATE_CATEGORY_LOW;
    static final float FRAME_RATE_CATEGORY_NORMAL = FrameRatePolicy.FRAME_RATE_CATEGORY_NORMAL;
    static final float FRAME_RATE_CATEGORY_HIGH = FrameRatePolicy.FRAME_RATE_CATEGORY_HIGH;

    /** Mirror of {@code Display.FRAME_RATE_CATEGORY_*} values safe on minSdk 21. */
    static final int DISPLAY_CATEGORY_NORMAL = FrameRatePolicy.DISPLAY_CATEGORY_NORMAL;

    static final int DISPLAY_CATEGORY_HIGH = FrameRatePolicy.DISPLAY_CATEGORY_HIGH;

    static final float VELOCITY_EPSILON_PX_PER_SEC = FrameRatePolicy.VELOCITY_EPSILON_PX_PER_SEC;
    static final float FRAME_RATE_EPSILON_HZ = FrameRatePolicy.FRAME_RATE_EPSILON_HZ;

    /** AOSP default velocity thresholds from {@code View.convertVelocityToFrameRate}. */
    static final float DEFAULT_60HZ_VELOCITY_DP_PER_SEC =
            FrameRatePolicy.DEFAULT_60HZ_VELOCITY_DP_PER_SEC;

    static final float DEFAULT_90HZ_VELOCITY_DP_PER_SEC =
            FrameRatePolicy.DEFAULT_90HZ_VELOCITY_DP_PER_SEC;

    private final FrameRatePolicy mPolicy;

    static FrameRateController create(final View view) {
        return new FrameRateController(new ViewArrTarget(Objects.requireNonNull(view, "view")));
    }

    FrameRateController(final ArrTarget target) {
        mPolicy = new FrameRatePolicy(Objects.requireNonNull(target, "target"));
    }

    /** Votes immediately on touch-down to eliminate cold-start LTPO ramp-up lag. */
    void onTouchDown() {
        onTouchDown(ThermalGovernor.Tier.NOMINAL);
    }

    /**
     * Votes immediately on touch-down, respecting any active {@link ThermalGovernor.Tier} frame
     * rate ceiling.
     */
    void onTouchDown(final ThermalGovernor.Tier tier) {
        mPolicy.onTouchDown(ThermalGovernor.fromTier(tier));
    }

    /** Votes immediately on a programmatic scroll or jump start. */
    void onProgrammaticJump() {
        onProgrammaticJump(ThermalGovernor.Tier.NOMINAL);
    }

    /**
     * Votes immediately on a programmatic scroll or jump start, respecting any active {@link
     * ThermalGovernor.Tier} frame rate ceiling.
     */
    void onProgrammaticJump(final ThermalGovernor.Tier tier) {
        mPolicy.onProgrammaticJump(ThermalGovernor.fromTier(tier));
    }

    /**
     * Anchors the start timestamp of a settling animation so its first layout frame measures exact
     * elapsed time since motion began.
     */
    void markSettlingStart(final long startNanos) {
        mPolicy.markSettlingStart(startNanos);
    }

    /**
     * Reports one motion frame using displacement and exact nanosecond VSYNC timing.
     *
     * @param state active scroll state
     * @param displacementPx integer pixel displacement laid out on this frame
     * @param frameTimeNanos monotonic nanosecond frame timestamp
     * @param tier active thermal tier
     */
    void onFrame(
            final ScrollState state,
            final int displacementPx,
            final long frameTimeNanos,
            final ThermalGovernor.Tier tier) {
        onFrame(state, displacementPx, 0f, frameTimeNanos, tier);
    }

    /**
     * Reports one motion frame using exact nanosecond timing with an optional analytic velocity
     * fallback for sub-pixel frames where integer displacement is zero.
     *
     * @param state active scroll state
     * @param displacementPx integer pixel displacement laid out on this frame
     * @param analyticVelocityPxPerSec instantaneous velocity from {@code ScrollAnimator} in px/s
     * @param frameTimeNanos monotonic nanosecond frame timestamp
     * @param tier active thermal tier
     */
    void onFrame(
            final ScrollState state,
            final int displacementPx,
            final float analyticVelocityPxPerSec,
            final long frameTimeNanos,
            final ThermalGovernor.Tier tier) {
        mPolicy.onFrame(
                toScrollStateCode(state),
                displacementPx,
                analyticVelocityPxPerSec,
                frameTimeNanos,
                ThermalGovernor.fromTier(tier));
    }

    /**
     * Forwards scaled velocity to a passive background plane (such as a parallax backdrop). Passing
     * a zero or non-finite velocity collapses the passive plane cleanly to idle.
     */
    void reportPassiveVelocity(final float velocityPxPerSec, final ThermalGovernor.Tier tier) {
        mPolicy.reportPassiveVelocity(velocityPxPerSec, ThermalGovernor.fromTier(tier));
    }

    /** Immediately collapses ARR votes to rest so LTPO panels can drop to low refresh rates. */
    void onIdle() {
        mPolicy.onIdle();
    }

    /** Collapses ARR votes and clears cached display mappings when detached from the window. */
    void onDetached() {
        mPolicy.onDetached();
    }

    /** Invalidates cached display-specific ARR velocity mappings when the display changes. */
    void onDisplayChanged() {
        mPolicy.onDisplayChanged();
    }

    /** Invalidates cached configuration and display mappings when configuration changes. */
    void onConfigurationChanged() {
        mPolicy.onConfigurationChanged();
    }

    /** Returns {@code true} when the underlying display reports ARR support (API 36+). */
    boolean hasArrSupport() {
        return mPolicy.hasArrSupport();
    }

    /** Returns the cached refresh rate in Hz reported by the host display, or {@code 0f}. */
    float displayRefreshRate() {
        return mPolicy.displayRefreshRate();
    }

    /** Returns the most recently voted content velocity in pixels/second. */
    float lastVotedVelocity() {
        return mPolicy.lastVotedVelocity();
    }

    /** Returns the most recently voted frame rate or category sentinel. */
    float lastRequestedFrameRate() {
        return mPolicy.lastRequestedFrameRate();
    }

    /**
     * Computes the maximum velocity in pixels/second that keeps ARR voting at or below {@code
     * targetHz}, preferring the API 37 platform table when available and falling back to AOSP's
     * default dp/s thresholds.
     */
    float velocityCeilingForHz(final float targetHz) {
        return mPolicy.velocityCeilingForHz(targetHz);
    }

    /**
     * Maps a target frame-rate cap in Hz to a pixel/second velocity ceiling from a display's
     * velocity-to-FPS mapping table.
     */
    static float velocityCeilingFromMapping(
            final float[] dpPerSecond,
            final float[] framePerSecond,
            final float targetHz,
            final float density) {
        return FrameRatePolicy.velocityCeilingFromMapping(
                dpPerSecond, framePerSecond, targetHz, density);
    }

    static int displayModeId(final Display display) {
        if (display == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return -1;
        }
        return Api23DisplayMode.getModeId(display);
    }

    private static int toScrollStateCode(final ScrollState state) {
        if (state == ScrollState.dragging) {
            return FrameRatePolicy.SCROLL_DRAGGING;
        }
        if (state == ScrollState.settling) {
            return FrameRatePolicy.SCROLL_SETTLING;
        }
        return FrameRatePolicy.SCROLL_IDLE;
    }

    /**
     * Shared refcounted display capability cache keyed by {@code (DisplayManager, displayId)},
     * sharing one {@link DisplayManager.DisplayListener} and one main {@link Handler}.
     */
    static final class DisplayCapabilityCache implements DisplayManager.DisplayListener {
        private static final ArrayList<WeakReference<DisplayCapabilityCache>> sCaches =
                new ArrayList<WeakReference<DisplayCapabilityCache>>(2);
        private static Handler sMainHandler;

        static final int FLAG_ARR = 1;
        static final int FLAG_NORMAL = 2;
        static final int FLAG_HIGH = 4;
        static final int FLAG_REFRESH = 8;
        static final int FLAG_VELOCITY = 16;

        private final WeakReference<DisplayManager> mDisplayManagerRef;
        final int mDisplayId;
        int mRefCount;
        private boolean mRegistered;
        volatile int mGeneration;
        int mCachedMask;
        boolean mArrSupport;
        float mSuggestedNormalHz;
        float mSuggestedHighHz;
        float mRefreshRate;
        float[] mCachedDpPerSecond;
        float[] mCachedFramePerSecond;

        private DisplayCapabilityCache(final DisplayManager displayManager, final int displayId) {
            mDisplayManagerRef =
                    displayManager != null
                            ? new WeakReference<DisplayManager>(displayManager)
                            : null;
            mDisplayId = displayId;
        }

        static synchronized DisplayCapabilityCache findActive(
                final DisplayManager displayManager, final int displayId) {
            for (int i = sCaches.size() - 1; i >= 0; i--) {
                final DisplayCapabilityCache cache = sCaches.get(i).get();
                final DisplayManager cachedDm =
                        cache != null && cache.mDisplayManagerRef != null
                                ? cache.mDisplayManagerRef.get()
                                : null;
                if (cachedDm == null) {
                    sCaches.remove(i);
                } else if (cachedDm == displayManager && cache.mDisplayId == displayId) {
                    return cache;
                }
            }
            return null;
        }

        static synchronized DisplayCapabilityCache acquire(
                final DisplayManager displayManager, final int displayId) {
            if (displayManager == null) {
                return new DisplayCapabilityCache(null, displayId);
            }
            DisplayCapabilityCache cache = findActive(displayManager, displayId);
            if (cache == null) {
                cache = new DisplayCapabilityCache(displayManager, displayId);
                sCaches.add(new WeakReference<DisplayCapabilityCache>(cache));
                final Looper mainLooper = Looper.getMainLooper();
                if (mainLooper != null
                        && (sMainHandler == null || sMainHandler.getLooper() != mainLooper)) {
                    sMainHandler = new Handler(mainLooper);
                }
                try {
                    displayManager.registerDisplayListener(cache, sMainHandler);
                    cache.mRegistered = true;
                } catch (final RuntimeException ignored) {
                    // Restricted context or headless test environment.
                }
            }
            cache.mRefCount++;
            return cache;
        }

        static synchronized void release(final DisplayCapabilityCache cache) {
            if (cache.mDisplayManagerRef == null) {
                cache.invalidate();
                return;
            }
            if (cache.mRefCount > 0 && --cache.mRefCount > 0) {
                return;
            }
            for (int i = sCaches.size() - 1; i >= 0; i--) {
                final DisplayCapabilityCache entry = sCaches.get(i).get();
                if (entry == null || entry == cache) {
                    sCaches.remove(i);
                }
            }
            if (sCaches.isEmpty()) {
                sMainHandler = null;
            }
            cache.invalidate();
            if (cache.mRegistered) {
                cache.mRegistered = false;
                final DisplayManager displayManager = cache.mDisplayManagerRef.get();
                if (displayManager != null) {
                    try {
                        displayManager.unregisterDisplayListener(cache);
                    } catch (final RuntimeException ignored) {
                        // Best-effort cleanup on detach.
                    }
                }
            }
        }

        synchronized void invalidate() {
            mCachedMask = 0;
            mCachedDpPerSecond = null;
            mCachedFramePerSecond = null;
            mGeneration++;
        }

        @Override
        public void onDisplayAdded(final int displayId) {}

        @Override
        public void onDisplayRemoved(final int displayId) {
            if (displayId == mDisplayId) {
                invalidate();
            }
        }

        @Override
        public void onDisplayChanged(final int displayId) {
            if (displayId == mDisplayId) {
                invalidate();
            }
        }
    }

    /**
     * Production {@link ArrTarget} backed by a {@link View} across API 21–37.
     *
     * <p>Shares {@code hasArrSupport}, {@code displayRefreshRate}, suggested frame rates, and API
     * 37 velocity mappings across attached views via {@link DisplayCapabilityCache}, invalidating
     * only on display changes, configuration changes, or window detachment (zero per-frame {@code
     * Display.getMode()} lookups).
     */
    static final class ViewArrTarget implements ArrTarget {
        private final View mView;
        private final DisplayManager mDisplayManager;

        private DisplayCapabilityCache mCache;
        private Display mCachedDisplay;
        private int mObservedGeneration = -1;
        private boolean mHasCachedFixedRateTelevision;
        private boolean mCachedFixedRateTelevision;
        private boolean mHasCachedDensity;
        private float mCachedDensity = 1f;

        ViewArrTarget(final View view) {
            mView = view;
            mDisplayManager = resolveDisplayManager(view);
        }

        @Override
        public void setFrameContentVelocity(final float pixelsPerSecond) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                Api35.setFrameContentVelocity(mView, pixelsPerSecond);
            }
        }

        @Override
        public void setRequestedFrameRate(final float frameRate) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                Api35.setRequestedFrameRate(mView, frameRate);
            }
        }

        @Override
        public boolean hasArrSupport() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
                return false;
            }
            final DisplayCapabilityCache cache = ensureCache();
            if (cache == null) {
                return false;
            }
            if ((cache.mCachedMask & DisplayCapabilityCache.FLAG_ARR) == 0) {
                cache.mArrSupport = Api36.hasArrSupport(mCachedDisplay);
                cache.mCachedMask |= DisplayCapabilityCache.FLAG_ARR;
            }
            return cache.mArrSupport;
        }

        @Override
        public float suggestedFrameRate(final int category) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
                return 0f;
            }
            final DisplayCapabilityCache cache = ensureCache();
            if (cache == null) {
                return 0f;
            }
            if (category == DISPLAY_CATEGORY_HIGH) {
                if ((cache.mCachedMask & DisplayCapabilityCache.FLAG_HIGH) == 0) {
                    cache.mSuggestedHighHz = Api36.suggestedFrameRate(mCachedDisplay, category);
                    cache.mCachedMask |= DisplayCapabilityCache.FLAG_HIGH;
                }
                return cache.mSuggestedHighHz;
            }
            if ((cache.mCachedMask & DisplayCapabilityCache.FLAG_NORMAL) == 0) {
                cache.mSuggestedNormalHz = Api36.suggestedFrameRate(mCachedDisplay, category);
                cache.mCachedMask |= DisplayCapabilityCache.FLAG_NORMAL;
            }
            return cache.mSuggestedNormalHz;
        }

        @Override
        public float velocityForFrameRateHz(final float targetHz, final float density) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) {
                return Float.POSITIVE_INFINITY;
            }
            final DisplayCapabilityCache cache = ensureCache();
            if (cache == null) {
                return Float.POSITIVE_INFINITY;
            }
            if ((cache.mCachedMask & DisplayCapabilityCache.FLAG_VELOCITY) == 0) {
                Api37.populateVelocityMapping(mCachedDisplay, cache);
            }
            return FrameRatePolicy.velocityCeilingFromMapping(
                    cache.mCachedDpPerSecond, cache.mCachedFramePerSecond, targetHz, density);
        }

        @Override
        public float displayDensity() {
            if (mHasCachedDensity) {
                return mCachedDensity;
            }
            final Resources resources = mView.getResources();
            final float density = resources != null ? resources.getDisplayMetrics().density : 1f;
            mCachedDensity = density;
            mHasCachedDensity = true;
            return density;
        }

        @Override
        public float displayRefreshRate() {
            final DisplayCapabilityCache cache = ensureCache();
            if (cache == null) {
                return 0f;
            }
            if ((cache.mCachedMask & DisplayCapabilityCache.FLAG_REFRESH) == 0) {
                cache.mRefreshRate = mCachedDisplay.getRefreshRate();
                cache.mCachedMask |= DisplayCapabilityCache.FLAG_REFRESH;
            }
            return cache.mRefreshRate;
        }

        @Override
        public boolean isFixedRateTelevision() {
            if (mHasCachedFixedRateTelevision
                    && (mCache == null || mObservedGeneration == mCache.mGeneration)) {
                return mCachedFixedRateTelevision;
            }
            final boolean hasArr = hasArrSupport();
            final boolean isTv = queryIsTelevision();
            final boolean fixedRateTv = isTv && !hasArr;
            if (mCache != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
                mCachedFixedRateTelevision = fixedRateTv;
                mHasCachedFixedRateTelevision = true;
            }
            return fixedRateTv;
        }

        @Override
        public void onDisplayChanged() {
            if (mCache != null) {
                mCache.invalidate();
            }
            clearLocalCache();
        }

        @Override
        public void onConfigurationChanged() {
            onDisplayChanged();
        }

        @Override
        public void onDetached() {
            final DisplayCapabilityCache cache = mCache;
            mCache = null;
            clearLocalCache();
            if (cache != null) {
                DisplayCapabilityCache.release(cache);
            }
        }

        private DisplayCapabilityCache ensureCache() {
            final DisplayCapabilityCache current = mCache;
            if (current != null
                    && mCachedDisplay != null
                    && mObservedGeneration == current.mGeneration) {
                return current;
            }
            final Display display = mView.getDisplay();
            if (display == null) {
                mCachedDisplay = null;
                mObservedGeneration = -1;
                mHasCachedFixedRateTelevision = false;
                mCachedFixedRateTelevision = false;
                return null;
            }
            final int displayId = display.getDisplayId();
            if (current == null || current.mDisplayId != displayId) {
                if (current != null) {
                    DisplayCapabilityCache.release(current);
                }
                mCache = DisplayCapabilityCache.acquire(mDisplayManager, displayId);
            }
            mCachedDisplay = display;
            mObservedGeneration = mCache.mGeneration;
            mHasCachedFixedRateTelevision = false;
            mCachedFixedRateTelevision = false;
            return mCache;
        }

        private boolean queryIsTelevision() {
            final Resources resources = mView.getResources();
            if (resources == null) {
                return false;
            }
            final Configuration config = resources.getConfiguration();
            return config != null
                    && (config.uiMode & Configuration.UI_MODE_TYPE_MASK)
                            == Configuration.UI_MODE_TYPE_TELEVISION;
        }

        private void clearLocalCache() {
            mCachedDisplay = null;
            mObservedGeneration = -1;
            mHasCachedFixedRateTelevision = false;
            mHasCachedDensity = false;
        }

        private static DisplayManager resolveDisplayManager(final View view) {
            final Context context = view.getContext();
            if (context == null) {
                return null;
            }
            final Context appContext =
                    context.getApplicationContext() != null
                            ? context.getApplicationContext()
                            : context;
            try {
                final Object service = appContext.getSystemService(Context.DISPLAY_SERVICE);
                return service instanceof DisplayManager ? (DisplayManager) service : null;
            } catch (final RuntimeException ignored) {
                return null;
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private static final class Api23DisplayMode {
        static int getModeId(final Display display) {
            try {
                final Display.Mode mode = display.getMode();
                return mode != null ? mode.getModeId() : -1;
            } catch (final RuntimeException ignored) {
                return -1;
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private static final class Api35 {
        static void setFrameContentVelocity(final View view, final float pixelsPerSecond) {
            view.setFrameContentVelocity(pixelsPerSecond);
        }

        static void setRequestedFrameRate(final View view, final float frameRate) {
            view.setRequestedFrameRate(frameRate);
        }
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private static final class Api36 {
        static boolean hasArrSupport(final Display display) {
            try {
                return display.hasArrSupport();
            } catch (final RuntimeException ignored) {
                return false;
            }
        }

        static float suggestedFrameRate(final Display display, final int category) {
            try {
                final int platformCategory =
                        category == DISPLAY_CATEGORY_HIGH
                                ? Display.FRAME_RATE_CATEGORY_HIGH
                                : Display.FRAME_RATE_CATEGORY_NORMAL;
                return display.getSuggestedFrameRate(platformCategory);
            } catch (final RuntimeException ignored) {
                return 0f;
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    private static final class Api37 {
        static void populateVelocityMapping(
                final Display display, final DisplayCapabilityCache cache) {
            cache.mCachedMask |= DisplayCapabilityCache.FLAG_VELOCITY;
            cache.mCachedDpPerSecond = null;
            cache.mCachedFramePerSecond = null;
            final List<FrameRateVelocityPoint> points;
            try {
                points = display.getFrameRateVelocityMapping();
            } catch (final RuntimeException ignored) {
                return;
            }
            if (points == null || points.isEmpty()) {
                return;
            }
            final int count = points.size();
            final float[] dp = new float[count];
            final float[] fps = new float[count];
            for (int i = 0; i < count; i++) {
                final FrameRateVelocityPoint point = points.get(i);
                if (point != null) {
                    dp[i] = point.getDpPerSecond();
                    fps[i] = point.getFramePerSecond();
                } else {
                    dp[i] = Float.NaN;
                    fps[i] = Float.NaN;
                }
            }
            cache.mCachedDpPerSecond = dp;
            cache.mCachedFramePerSecond = fps;
        }
    }
}
