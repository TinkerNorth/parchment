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
import java.util.List;
import java.util.Objects;

/**
 * Adaptive Refresh Rate (ARR) frame-rate and content-velocity controller for API 35–37.
 *
 * <p>Delegates pure voting policy, timing, thermal capping, and fixed-rate TV suppression to {@link
 * FrameRatePolicy}, while caching display/configuration capabilities inside {@link ViewArrTarget}
 * so steady-state 120–144 Hz scrolling performs zero {@code Display.getMode()} lookups.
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

    private interface VelocityMappingCache {
        float velocityForFrameRateHz(Display display, float targetHz, float density);

        void invalidate();
    }

    /**
     * Production {@link ArrTarget} backed by a {@link View} across API 21–37.
     *
     * <p>Caches {@code isFixedRateTelevision}, {@code hasArrSupport}, {@code displayRefreshRate},
     * suggested frame rates, and display density, invalidating only on display changes,
     * configuration changes, or window detachment (zero per-frame {@code Display.getMode()}
     * lookups).
     */
    static final class ViewArrTarget implements ArrTarget {
        private final View mView;
        private final VelocityMappingCache mVelocityMappingCache;
        private final DisplayManager mDisplayManager;

        private Display mCachedDisplay;
        private int mCachedDisplayId = -1;
        private boolean mDisplayCacheValid;
        private boolean mHasCachedArrSupport;
        private boolean mCachedArrSupport;
        private boolean mHasCachedSuggestedNormal;
        private float mCachedSuggestedNormalHz;
        private boolean mHasCachedSuggestedHigh;
        private float mCachedSuggestedHighHz;
        private boolean mHasCachedRefreshRate;
        private float mCachedRefreshRate;
        private boolean mHasCachedFixedRateTelevision;
        private boolean mCachedFixedRateTelevision;
        private boolean mHasCachedDensity;
        private float mCachedDensity = 1f;
        private WeakDisplayListener mDisplayListener;

        ViewArrTarget(final View view) {
            mView = view;
            mVelocityMappingCache =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN
                            ? new Api37VelocityMapping()
                            : null;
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
            if (mHasCachedArrSupport) {
                return mCachedArrSupport;
            }
            final Display display = ensureDisplayBound();
            if (display == null) {
                return false;
            }
            mCachedArrSupport = Api36.hasArrSupport(display);
            mHasCachedArrSupport = true;
            return mCachedArrSupport;
        }

        @Override
        public float suggestedFrameRate(final int category) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
                return 0f;
            }
            if (category == DISPLAY_CATEGORY_HIGH) {
                if (mHasCachedSuggestedHigh) {
                    return mCachedSuggestedHighHz;
                }
                final Display display = ensureDisplayBound();
                if (display == null) {
                    return 0f;
                }
                mCachedSuggestedHighHz = Api36.suggestedFrameRate(display, category);
                mHasCachedSuggestedHigh = true;
                return mCachedSuggestedHighHz;
            }
            if (mHasCachedSuggestedNormal) {
                return mCachedSuggestedNormalHz;
            }
            final Display display = ensureDisplayBound();
            if (display == null) {
                return 0f;
            }
            mCachedSuggestedNormalHz = Api36.suggestedFrameRate(display, category);
            mHasCachedSuggestedNormal = true;
            return mCachedSuggestedNormalHz;
        }

        @Override
        public float velocityForFrameRateHz(final float targetHz, final float density) {
            if (mVelocityMappingCache == null) {
                return Float.POSITIVE_INFINITY;
            }
            final Display display = ensureDisplayBound();
            return mVelocityMappingCache.velocityForFrameRateHz(display, targetHz, density);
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
            if (mHasCachedRefreshRate) {
                return mCachedRefreshRate;
            }
            final Display display = ensureDisplayBound();
            if (display == null) {
                return 0f;
            }
            mCachedRefreshRate = display.getRefreshRate();
            mHasCachedRefreshRate = true;
            return mCachedRefreshRate;
        }

        @Override
        public boolean isFixedRateTelevision() {
            if (mHasCachedFixedRateTelevision) {
                return mCachedFixedRateTelevision;
            }
            final boolean hasArr = hasArrSupport();
            final boolean isTv = queryIsTelevision();
            final boolean fixedRateTv = isTv && !hasArr;
            if (mDisplayCacheValid || Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
                mCachedFixedRateTelevision = fixedRateTv;
                mHasCachedFixedRateTelevision = true;
            }
            return fixedRateTv;
        }

        @Override
        public void onDisplayChanged() {
            clearDisplayCache();
            if (mVelocityMappingCache != null) {
                mVelocityMappingCache.invalidate();
            }
        }

        @Override
        public void onConfigurationChanged() {
            clearDisplayCache();
            if (mVelocityMappingCache != null) {
                mVelocityMappingCache.invalidate();
            }
        }

        @Override
        public void onDetached() {
            unregisterDisplayListener();
            clearDisplayCache();
            if (mVelocityMappingCache != null) {
                mVelocityMappingCache.invalidate();
            }
        }

        void handleSystemDisplayChanged(final int displayId) {
            if (!mDisplayCacheValid || mCachedDisplayId == displayId) {
                onDisplayChanged();
            }
        }

        private Display ensureDisplayBound() {
            if (mDisplayCacheValid) {
                return mCachedDisplay;
            }
            final Display display = mView.getDisplay();
            if (display == null) {
                return null;
            }
            mCachedDisplay = display;
            mCachedDisplayId = display.getDisplayId();
            mDisplayCacheValid = true;
            registerDisplayListenerIfNeeded();
            return display;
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

        private void registerDisplayListenerIfNeeded() {
            if (mDisplayListener != null || mDisplayManager == null) {
                return;
            }
            final WeakDisplayListener listener = new WeakDisplayListener(this, mDisplayManager);
            try {
                mDisplayManager.registerDisplayListener(
                        listener, new Handler(Looper.getMainLooper()));
                mDisplayListener = listener;
            } catch (final RuntimeException ignored) {
                // Restricted context or headless test environment.
            }
        }

        private void unregisterDisplayListener() {
            final WeakDisplayListener listener = mDisplayListener;
            if (listener == null) {
                return;
            }
            mDisplayListener = null;
            if (mDisplayManager != null) {
                try {
                    mDisplayManager.unregisterDisplayListener(listener);
                } catch (final RuntimeException ignored) {
                    // Best-effort cleanup on detach.
                }
            }
        }

        private void clearDisplayCache() {
            mCachedDisplay = null;
            mCachedDisplayId = -1;
            mDisplayCacheValid = false;
            mHasCachedArrSupport = false;
            mCachedArrSupport = false;
            mHasCachedSuggestedNormal = false;
            mCachedSuggestedNormalHz = 0f;
            mHasCachedSuggestedHigh = false;
            mCachedSuggestedHighHz = 0f;
            mHasCachedRefreshRate = false;
            mCachedRefreshRate = 0f;
            mHasCachedFixedRateTelevision = false;
            mCachedFixedRateTelevision = false;
            mHasCachedDensity = false;
            mCachedDensity = 1f;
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

        private static final class WeakDisplayListener implements DisplayManager.DisplayListener {
            private final WeakReference<ViewArrTarget> mTargetRef;
            private final WeakReference<DisplayManager> mDisplayManagerRef;

            WeakDisplayListener(final ViewArrTarget target, final DisplayManager displayManager) {
                mTargetRef = new WeakReference<>(target);
                mDisplayManagerRef = new WeakReference<>(displayManager);
            }

            @Override
            public void onDisplayAdded(final int displayId) {}

            @Override
            public void onDisplayRemoved(final int displayId) {
                dispatch(displayId);
            }

            @Override
            public void onDisplayChanged(final int displayId) {
                dispatch(displayId);
            }

            private void dispatch(final int displayId) {
                final ViewArrTarget target = mTargetRef.get();
                if (target != null) {
                    target.handleSystemDisplayChanged(displayId);
                    return;
                }
                final DisplayManager manager = mDisplayManagerRef.get();
                if (manager != null) {
                    try {
                        manager.unregisterDisplayListener(this);
                    } catch (final RuntimeException ignored) {
                        // Best-effort cleanup after GC.
                    }
                }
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
    private static final class Api37VelocityMapping implements VelocityMappingCache {
        private boolean mPopulated;
        private float[] mCachedDpPerSecond;
        private float[] mCachedFramePerSecond;

        @Override
        public float velocityForFrameRateHz(
                final Display display, final float targetHz, final float density) {
            if (display == null) {
                invalidate();
                return Float.POSITIVE_INFINITY;
            }
            if (!mPopulated) {
                refreshCache(display);
            }
            return FrameRatePolicy.velocityCeilingFromMapping(
                    mCachedDpPerSecond, mCachedFramePerSecond, targetHz, density);
        }

        @Override
        public void invalidate() {
            mPopulated = false;
            mCachedDpPerSecond = null;
            mCachedFramePerSecond = null;
        }

        private void refreshCache(final Display display) {
            mPopulated = true;
            mCachedDpPerSecond = null;
            mCachedFramePerSecond = null;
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
            mCachedDpPerSecond = dp;
            mCachedFramePerSecond = fps;
        }
    }
}
