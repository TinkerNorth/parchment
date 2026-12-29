// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.view.Display;
import android.view.FrameRateVelocityPoint;
import android.view.View;
import androidx.annotation.RequiresApi;
import java.util.List;
import java.util.Objects;

/**
 * Adaptive Refresh Rate (ARR) frame-rate and content-velocity controller for API 35–37.
 *
 * <p>Computes content velocity from exact nanosecond frame timestamps (with analytic velocity
 * fallback for sub-pixel settling frames), votes across both {@link ScrollState#dragging} and
 * {@link ScrollState#settling}, issues upfront {@code HIGH} votes on touch-down and programmatic
 * jumps, deduplicates unchanged votes, collapses to idle immediately at rest, enforces {@link
 * ThermalGovernor.Tier} frame-rate and velocity ceilings, and forwards scaled velocity to passive
 * parallax background planes.
 */
final class FrameRateController {

    /** Platform ARR sink abstraction enabling deterministic JVM testing across API 21–37. */
    interface ArrTarget {
        void setFrameContentVelocity(float pixelsPerSecond);

        void setRequestedFrameRate(float frameRate);

        boolean hasArrSupport();

        float suggestedFrameRate(int category);

        /**
         * Returns the velocity ceiling in pixels/second that keeps the display at or below {@code
         * targetHz}, or {@link Float#POSITIVE_INFINITY} when no platform velocity mapping exists.
         */
        float velocityForFrameRateHz(float targetHz, float density);

        default float displayDensity() {
            return 1f;
        }

        default float displayRefreshRate() {
            return 0f;
        }

        default boolean isFixedRateTelevision() {
            return false;
        }

        default void onDisplayChanged() {}
    }

    static final long NO_FRAME = Long.MIN_VALUE;

    /** Mirror of {@code View.REQUESTED_FRAME_RATE_CATEGORY_*} values safe on minSdk 21. */
    static final float FRAME_RATE_CATEGORY_DEFAULT = Float.NaN;

    static final float FRAME_RATE_CATEGORY_NO_PREFERENCE = -1.0f;
    static final float FRAME_RATE_CATEGORY_LOW = -2.0f;
    static final float FRAME_RATE_CATEGORY_NORMAL = -3.0f;
    static final float FRAME_RATE_CATEGORY_HIGH = -4.0f;

    /** Mirror of {@code Display.FRAME_RATE_CATEGORY_*} values safe on minSdk 21. */
    static final int DISPLAY_CATEGORY_NORMAL = 0;

    static final int DISPLAY_CATEGORY_HIGH = 1;

    static final float VELOCITY_EPSILON_PX_PER_SEC = 1.0f;
    static final float FRAME_RATE_EPSILON_HZ = 0.01f;

    /** AOSP default velocity thresholds from {@code View.convertVelocityToFrameRate}. */
    static final float DEFAULT_60HZ_VELOCITY_DP_PER_SEC = 125.0f;

    static final float DEFAULT_90HZ_VELOCITY_DP_PER_SEC = 300.0f;

    private static final double NANOS_PER_SECOND = 1_000_000_000.0;

    private final ArrTarget mTarget;

    private boolean mHasPreviousFrame;
    private long mPreviousFrameNanos = NO_FRAME;
    private float mLastVotedVelocity;
    private float mLastRequestedFrameRate = FRAME_RATE_CATEGORY_DEFAULT;

    static FrameRateController create(final View view) {
        return new FrameRateController(new ViewArrTarget(Objects.requireNonNull(view, "view")));
    }

    FrameRateController(final ArrTarget target) {
        mTarget = Objects.requireNonNull(target, "target");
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
        resetFrameTiming();
        voteUpfrontFrameRate(tier);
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
        resetFrameTiming();
        voteUpfrontFrameRate(tier);
    }

    /**
     * Anchors the start timestamp of a settling animation so its first layout frame measures exact
     * elapsed time since motion began.
     */
    void markSettlingStart(final long startNanos) {
        if (!mHasPreviousFrame) {
            mHasPreviousFrame = true;
            mPreviousFrameNanos = startNanos;
        }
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
        if (state == null || state == ScrollState.idle) {
            onIdle();
            return;
        }
        final ThermalGovernor.Tier effectiveTier =
                tier != null ? tier : ThermalGovernor.Tier.NOMINAL;
        final boolean hadPrevious = mHasPreviousFrame;
        final long dtNanos = hadPrevious ? (frameTimeNanos - mPreviousFrameNanos) : 0L;
        mHasPreviousFrame = true;
        mPreviousFrameNanos = frameTimeNanos;

        final float analytic =
                isFinite(analyticVelocityPxPerSec) ? Math.abs(analyticVelocityPxPerSec) : 0f;
        final boolean hasVelocitySample;
        final float rawVelocity;
        if (hadPrevious && dtNanos > 0L && displacementPx != 0) {
            rawVelocity =
                    (float) ((Math.abs((double) displacementPx) * NANOS_PER_SECOND) / dtNanos);
            hasVelocitySample = true;
        } else if (analytic > 0f) {
            rawVelocity = analytic;
            hasVelocitySample = true;
        } else if (hadPrevious && dtNanos > 0L) {
            rawVelocity = 0f;
            hasVelocitySample = true;
        } else {
            rawVelocity = 0f;
            hasVelocitySample = false;
        }

        if (effectiveTier == ThermalGovernor.Tier.NOMINAL) {
            applyNominalFrame(state, hasVelocitySample, rawVelocity);
        } else {
            final float capHz = thermalCapHz(effectiveTier);
            voteRequestedFrameRate(capHz);
            if (hasVelocitySample) {
                final float ceiling = velocityCeilingForHz(capHz);
                voteVelocity(Math.min(rawVelocity, ceiling));
            }
        }
    }

    /**
     * Forwards scaled velocity to a passive background plane (such as a parallax backdrop). Passing
     * a zero or non-finite velocity collapses the passive plane cleanly to idle.
     */
    void reportPassiveVelocity(final float velocityPxPerSec, final ThermalGovernor.Tier tier) {
        final float rawVelocity = isFinite(velocityPxPerSec) ? Math.abs(velocityPxPerSec) : 0f;
        if (rawVelocity <= 0f) {
            onIdle();
            return;
        }
        final ThermalGovernor.Tier effectiveTier =
                tier != null ? tier : ThermalGovernor.Tier.NOMINAL;
        if (effectiveTier == ThermalGovernor.Tier.NOMINAL) {
            if (mLastRequestedFrameRate > 0f) {
                voteRequestedFrameRate(FRAME_RATE_CATEGORY_DEFAULT);
            }
            voteVelocity(rawVelocity);
        } else {
            final float capHz = thermalCapHz(effectiveTier);
            voteRequestedFrameRate(capHz);
            voteVelocity(Math.min(rawVelocity, velocityCeilingForHz(capHz)));
        }
    }

    /** Immediately collapses ARR votes to rest so LTPO panels can drop to low refresh rates. */
    void onIdle() {
        resetFrameTiming();
        voteVelocity(0f);
        voteRequestedFrameRate(FRAME_RATE_CATEGORY_DEFAULT);
    }

    /** Collapses ARR votes and clears cached display mappings when detached from the window. */
    void onDetached() {
        onIdle();
        mTarget.onDisplayChanged();
    }

    /** Invalidates cached display-specific ARR velocity mappings when the display changes. */
    void onDisplayChanged() {
        mTarget.onDisplayChanged();
    }

    /** Returns {@code true} when the underlying display reports ARR support (API 36+). */
    boolean hasArrSupport() {
        return mTarget.hasArrSupport();
    }

    /** Returns the cached refresh rate in Hz reported by the host display, or {@code 0f}. */
    float displayRefreshRate() {
        return mTarget.displayRefreshRate();
    }

    /** Returns the most recently voted content velocity in pixels/second. */
    float lastVotedVelocity() {
        return mLastVotedVelocity;
    }

    /** Returns the most recently voted frame rate or category sentinel. */
    float lastRequestedFrameRate() {
        return mLastRequestedFrameRate;
    }

    /**
     * Computes the maximum velocity in pixels/second that keeps ARR voting at or below {@code
     * targetHz}, preferring the API 37 platform table when available and falling back to AOSP's
     * default dp/s thresholds.
     */
    float velocityCeilingForHz(final float targetHz) {
        if (!isFinite(targetHz) || targetHz <= 0f) {
            return Float.POSITIVE_INFINITY;
        }
        final float rawDensity = mTarget.displayDensity();
        final float density = isFinite(rawDensity) && rawDensity > 0f ? rawDensity : 1f;
        final float platformCeiling = mTarget.velocityForFrameRateHz(targetHz, density);
        if (isFinite(platformCeiling) && platformCeiling > 0f) {
            return platformCeiling;
        }
        if (targetHz <= ThermalGovernor.SEVERE_MAX_FRAME_RATE_HZ) {
            return DEFAULT_60HZ_VELOCITY_DP_PER_SEC * density;
        }
        if (targetHz <= ThermalGovernor.MODERATE_MAX_FRAME_RATE_HZ) {
            return DEFAULT_90HZ_VELOCITY_DP_PER_SEC * density;
        }
        return Float.POSITIVE_INFINITY;
    }

    /**
     * Maps a target frame-rate cap in Hz to a pixel/second velocity ceiling from a display's
     * velocity-to-FPS mapping table.
     *
     * <p>Selects the highest positive {@code dpPerSecond} point whose {@code framePerSecond <=
     * targetHz}. When no positive point is at or below {@code targetHz} (for example, a table
     * anchored at {@code 0 dp/s -> 60 fps}), returns a positive velocity strictly below the lowest
     * threshold exceeding {@code targetHz}. Returns {@link Float#POSITIVE_INFINITY} when the table
     * is empty or contains no usable entries.
     */
    static float velocityCeilingFromMapping(
            final float[] dpPerSecond,
            final float[] framePerSecond,
            final float targetHz,
            final float density) {
        if (dpPerSecond == null
                || framePerSecond == null
                || dpPerSecond.length == 0
                || dpPerSecond.length != framePerSecond.length
                || !isFinite(targetHz)
                || targetHz <= 0f
                || !isFinite(density)
                || density <= 0f) {
            return Float.POSITIVE_INFINITY;
        }
        float bestDpAtOrBelow = -1f;
        float lowestDpAbove = Float.POSITIVE_INFINITY;
        for (int i = 0; i < dpPerSecond.length; i++) {
            final float dp = dpPerSecond[i];
            final float fps = framePerSecond[i];
            if (!isFinite(dp) || !isFinite(fps) || dp < 0f || fps <= 0f) {
                continue;
            }
            if (fps <= targetHz) {
                if (dp > bestDpAtOrBelow) {
                    bestDpAtOrBelow = dp;
                }
            } else if (dp > 0f && dp < lowestDpAbove) {
                lowestDpAbove = dp;
            }
        }
        if (bestDpAtOrBelow > 0f) {
            return bestDpAtOrBelow * density;
        }
        if (isFinite(lowestDpAbove)) {
            final float safeDp = lowestDpAbove > 1f ? lowestDpAbove - 1f : lowestDpAbove * 0.5f;
            return safeDp * density;
        }
        return Float.POSITIVE_INFINITY;
    }

    private void applyNominalFrame(
            final ScrollState state, final boolean hasVelocitySample, final float rawVelocity) {
        if (state == ScrollState.dragging) {
            voteRequestedFrameRate(FRAME_RATE_CATEGORY_HIGH);
            if (hasVelocitySample) {
                voteVelocity(rawVelocity);
            }
            return;
        }
        if (!hasVelocitySample) {
            return;
        }
        voteRequestedFrameRate(FRAME_RATE_CATEGORY_DEFAULT);
        voteVelocity(rawVelocity);
    }

    private void voteUpfrontFrameRate(final ThermalGovernor.Tier tier) {
        final ThermalGovernor.Tier effectiveTier =
                tier != null ? tier : ThermalGovernor.Tier.NOMINAL;
        if (effectiveTier == ThermalGovernor.Tier.NOMINAL) {
            voteRequestedFrameRate(FRAME_RATE_CATEGORY_HIGH);
        } else {
            voteRequestedFrameRate(thermalCapHz(effectiveTier));
        }
    }

    private float thermalCapHz(final ThermalGovernor.Tier tier) {
        final float suggestedNormalHz =
                tier == ThermalGovernor.Tier.MODERATE && mTarget.hasArrSupport()
                        ? mTarget.suggestedFrameRate(DISPLAY_CATEGORY_NORMAL)
                        : 0f;
        final float cap = ThermalGovernor.maxFrameRateHz(tier, suggestedNormalHz);
        final float refreshRate = mTarget.displayRefreshRate();
        if (cap > 0f && isFinite(refreshRate) && refreshRate > 0f) {
            return Math.min(cap, refreshRate);
        }
        return cap;
    }

    private void voteVelocity(final float velocityPxPerSec) {
        final float sanitized =
                isFinite(velocityPxPerSec) && velocityPxPerSec > 0f ? velocityPxPerSec : 0f;
        if (sanitized == 0f) {
            if (mLastVotedVelocity == 0f) {
                return;
            }
            mLastVotedVelocity = 0f;
            mTarget.setFrameContentVelocity(0f);
            return;
        }
        if (mLastVotedVelocity > 0f
                && Math.abs(sanitized - mLastVotedVelocity) <= VELOCITY_EPSILON_PX_PER_SEC) {
            return;
        }
        mLastVotedVelocity = sanitized;
        mTarget.setFrameContentVelocity(sanitized);
    }

    private void voteRequestedFrameRate(final float frameRate) {
        float effective = frameRate;
        if (mTarget.isFixedRateTelevision()) {
            if (effective == FRAME_RATE_CATEGORY_HIGH) {
                effective = FRAME_RATE_CATEGORY_DEFAULT;
            } else if (effective > 0f) {
                final float refreshRate = mTarget.displayRefreshRate();
                if (isFinite(refreshRate) && refreshRate > 0f && effective > refreshRate) {
                    effective = refreshRate;
                }
            }
        } else if (effective > 0f) {
            final float refreshRate = mTarget.displayRefreshRate();
            if (isFinite(refreshRate) && refreshRate > 0f && effective > refreshRate) {
                effective = refreshRate;
            }
        }
        if (Float.isNaN(effective)) {
            if (Float.isNaN(mLastRequestedFrameRate)) {
                return;
            }
            mLastRequestedFrameRate = FRAME_RATE_CATEGORY_DEFAULT;
            mTarget.setRequestedFrameRate(FRAME_RATE_CATEGORY_DEFAULT);
            return;
        }
        if (!Float.isNaN(mLastRequestedFrameRate)
                && Math.abs(effective - mLastRequestedFrameRate) <= FRAME_RATE_EPSILON_HZ) {
            return;
        }
        mLastRequestedFrameRate = effective;
        mTarget.setRequestedFrameRate(effective);
    }

    static int displayModeId(final Display display) {
        if (display == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return -1;
        }
        return Api23DisplayMode.getModeId(display);
    }

    private void resetFrameTiming() {
        mHasPreviousFrame = false;
        mPreviousFrameNanos = NO_FRAME;
    }

    private static boolean isFinite(final float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value);
    }

    private interface VelocityMappingCache {
        float velocityForFrameRateHz(Display display, float targetHz, float density);

        void invalidate();
    }

    /** Production {@link ArrTarget} backed by a {@link View} across API 21–37. */
    static final class ViewArrTarget implements ArrTarget {
        private final View mView;
        private final VelocityMappingCache mVelocityMappingCache;
        private int mCachedDisplayId = -1;
        private int mCachedDisplayModeId = -1;
        private boolean mDisplayCacheValid;
        private boolean mHasCachedArrSupport;
        private boolean mCachedArrSupport;
        private boolean mHasCachedSuggestedNormal;
        private float mCachedSuggestedNormalHz;
        private boolean mHasCachedSuggestedHigh;
        private float mCachedSuggestedHighHz;
        private boolean mHasCachedRefreshRate;
        private float mCachedRefreshRate;

        ViewArrTarget(final View view) {
            mView = view;
            mVelocityMappingCache =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN
                            ? new Api37VelocityMapping()
                            : null;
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
            final Display display = resolveDisplayAndSyncCache();
            if (display == null) {
                return false;
            }
            if (!mHasCachedArrSupport) {
                mCachedArrSupport = Api36.hasArrSupport(display);
                mHasCachedArrSupport = true;
            }
            return mCachedArrSupport;
        }

        @Override
        public float suggestedFrameRate(final int category) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
                return 0f;
            }
            final Display display = resolveDisplayAndSyncCache();
            if (display == null) {
                return 0f;
            }
            if (category == DISPLAY_CATEGORY_HIGH) {
                if (!mHasCachedSuggestedHigh) {
                    mCachedSuggestedHighHz = Api36.suggestedFrameRate(display, category);
                    mHasCachedSuggestedHigh = true;
                }
                return mCachedSuggestedHighHz;
            }
            if (!mHasCachedSuggestedNormal) {
                mCachedSuggestedNormalHz = Api36.suggestedFrameRate(display, category);
                mHasCachedSuggestedNormal = true;
            }
            return mCachedSuggestedNormalHz;
        }

        @Override
        public float velocityForFrameRateHz(final float targetHz, final float density) {
            if (mVelocityMappingCache == null) {
                return Float.POSITIVE_INFINITY;
            }
            return mVelocityMappingCache.velocityForFrameRateHz(
                    mView.getDisplay(), targetHz, density);
        }

        @Override
        public float displayDensity() {
            final Resources resources = mView.getResources();
            return resources != null ? resources.getDisplayMetrics().density : 1f;
        }

        @Override
        public float displayRefreshRate() {
            final Display display = resolveDisplayAndSyncCache();
            if (display == null) {
                return 0f;
            }
            if (!mHasCachedRefreshRate) {
                mCachedRefreshRate = display.getRefreshRate();
                mHasCachedRefreshRate = true;
            }
            return mCachedRefreshRate;
        }

        @Override
        public boolean isFixedRateTelevision() {
            if (hasArrSupport()) {
                return false;
            }
            final Resources resources = mView.getResources();
            if (resources == null) {
                return false;
            }
            final Configuration config = resources.getConfiguration();
            return config != null
                    && (config.uiMode & Configuration.UI_MODE_TYPE_MASK)
                            == Configuration.UI_MODE_TYPE_TELEVISION;
        }

        @Override
        public void onDisplayChanged() {
            clearDisplayCache();
            if (mVelocityMappingCache != null) {
                mVelocityMappingCache.invalidate();
            }
        }

        private Display resolveDisplayAndSyncCache() {
            final Display display = mView.getDisplay();
            if (display == null) {
                if (mDisplayCacheValid) {
                    clearDisplayCache();
                }
                return null;
            }
            final int displayId = display.getDisplayId();
            final int modeId = displayModeId(display);
            if (!mDisplayCacheValid
                    || displayId != mCachedDisplayId
                    || modeId != mCachedDisplayModeId) {
                clearDisplayCache();
                mCachedDisplayId = displayId;
                mCachedDisplayModeId = modeId;
                mDisplayCacheValid = true;
            }
            return display;
        }

        private void clearDisplayCache() {
            mCachedDisplayId = -1;
            mCachedDisplayModeId = -1;
            mDisplayCacheValid = false;
            mHasCachedArrSupport = false;
            mCachedArrSupport = false;
            mHasCachedSuggestedNormal = false;
            mCachedSuggestedNormalHz = 0f;
            mHasCachedSuggestedHigh = false;
            mCachedSuggestedHighHz = 0f;
            mHasCachedRefreshRate = false;
            mCachedRefreshRate = 0f;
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
        private int mCachedDisplayId = -1;
        private int mCachedModeId = -1;
        private float[] mCachedDpPerSecond;
        private float[] mCachedFramePerSecond;

        @Override
        public float velocityForFrameRateHz(
                final Display display, final float targetHz, final float density) {
            if (display == null) {
                invalidate();
                return Float.POSITIVE_INFINITY;
            }
            final int displayId = display.getDisplayId();
            final int modeId = displayModeId(display);
            if (displayId != mCachedDisplayId || modeId != mCachedModeId) {
                refreshCache(display, displayId, modeId);
            }
            return velocityCeilingFromMapping(
                    mCachedDpPerSecond, mCachedFramePerSecond, targetHz, density);
        }

        @Override
        public void invalidate() {
            mCachedDisplayId = -1;
            mCachedModeId = -1;
            mCachedDpPerSecond = null;
            mCachedFramePerSecond = null;
        }

        private void refreshCache(final Display display, final int displayId, final int modeId) {
            mCachedDisplayId = displayId;
            mCachedModeId = modeId;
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
