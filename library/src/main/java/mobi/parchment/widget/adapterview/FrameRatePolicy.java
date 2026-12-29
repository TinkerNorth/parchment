// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.Objects;

/**
 * Pure-JVM Adaptive Refresh Rate (ARR) frame-rate and content-velocity voting policy.
 *
 * <p>Short-circuits both {@code FRAME_RATE_CATEGORY_HIGH} and {@code setFrameContentVelocity} ARR
 * votes on fixed-rate television displays so fixed-60Hz TVs receive zero spurious ARR velocity
 * votes.
 */
final class FrameRatePolicy {
    static final long NO_FRAME = Long.MIN_VALUE;

    static final float FRAME_RATE_CATEGORY_DEFAULT = Float.NaN;
    static final float FRAME_RATE_CATEGORY_NO_PREFERENCE = -1.0f;
    static final float FRAME_RATE_CATEGORY_LOW = -2.0f;
    static final float FRAME_RATE_CATEGORY_NORMAL = -3.0f;
    static final float FRAME_RATE_CATEGORY_HIGH = -4.0f;

    static final int DISPLAY_CATEGORY_NORMAL = 0;
    static final int DISPLAY_CATEGORY_HIGH = 1;

    static final int SCROLL_IDLE = 0;
    static final int SCROLL_DRAGGING = 1;
    static final int SCROLL_SETTLING = 2;

    static final float VELOCITY_EPSILON_PX_PER_SEC = 1.0f;
    static final float FRAME_RATE_EPSILON_HZ = 0.01f;

    static final float DEFAULT_60HZ_VELOCITY_DP_PER_SEC = 125.0f;
    static final float DEFAULT_90HZ_VELOCITY_DP_PER_SEC = 300.0f;

    private static final double NANOS_PER_SECOND = 1_000_000_000.0;

    /** Pure-JVM output sink receiving deduplicated ARR votes and display capability queries. */
    interface Sink {
        void setFrameContentVelocity(float pixelsPerSecond);

        void setRequestedFrameRate(float frameRate);

        boolean hasArrSupport();

        float suggestedFrameRate(int category);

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

        default void onConfigurationChanged() {
            onDisplayChanged();
        }

        default void onDetached() {
            onDisplayChanged();
        }
    }

    private final Sink mSink;

    private boolean mHasPreviousFrame;
    private long mPreviousFrameNanos = NO_FRAME;
    private float mLastVotedVelocity;
    private float mLastRequestedFrameRate = FRAME_RATE_CATEGORY_DEFAULT;

    FrameRatePolicy(final Sink sink) {
        mSink = Objects.requireNonNull(sink, "sink");
    }

    void onTouchDown(final int thermalTier) {
        resetFrameTiming();
        voteUpfrontFrameRate(thermalTier);
    }

    void onProgrammaticJump(final int thermalTier) {
        resetFrameTiming();
        voteUpfrontFrameRate(thermalTier);
    }

    void markSettlingStart(final long startNanos) {
        if (!mHasPreviousFrame) {
            mHasPreviousFrame = true;
            mPreviousFrameNanos = startNanos;
        }
    }

    void onFrame(
            final int scrollState,
            final int displacementPx,
            final float analyticVelocityPxPerSec,
            final long frameTimeNanos,
            final int thermalTier) {
        if (scrollState == SCROLL_IDLE) {
            onIdle();
            return;
        }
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

        if (thermalTier == ThermalPolicyMachine.TIER_NOMINAL) {
            applyNominalFrame(scrollState, hasVelocitySample, rawVelocity);
        } else {
            final float capHz = thermalCapHz(thermalTier);
            voteRequestedFrameRate(capHz);
            if (hasVelocitySample) {
                final float ceiling = velocityCeilingForHz(capHz);
                voteVelocity(Math.min(rawVelocity, ceiling));
            }
        }
    }

    void reportPassiveVelocity(final float velocityPxPerSec, final int thermalTier) {
        final float rawVelocity = isFinite(velocityPxPerSec) ? Math.abs(velocityPxPerSec) : 0f;
        if (rawVelocity <= 0f) {
            onIdle();
            return;
        }
        if (thermalTier == ThermalPolicyMachine.TIER_NOMINAL) {
            if (mLastRequestedFrameRate > 0f) {
                voteRequestedFrameRate(FRAME_RATE_CATEGORY_DEFAULT);
            }
            voteVelocity(rawVelocity);
        } else {
            final float capHz = thermalCapHz(thermalTier);
            voteRequestedFrameRate(capHz);
            voteVelocity(Math.min(rawVelocity, velocityCeilingForHz(capHz)));
        }
    }

    void onIdle() {
        resetFrameTiming();
        voteVelocity(0f);
        voteRequestedFrameRate(FRAME_RATE_CATEGORY_DEFAULT);
    }

    void onDetached() {
        onIdle();
        mSink.onDetached();
    }

    void onDisplayChanged() {
        mSink.onDisplayChanged();
    }

    void onConfigurationChanged() {
        mSink.onConfigurationChanged();
    }

    boolean hasArrSupport() {
        return mSink.hasArrSupport();
    }

    float displayRefreshRate() {
        return mSink.displayRefreshRate();
    }

    float lastVotedVelocity() {
        return mLastVotedVelocity;
    }

    float lastRequestedFrameRate() {
        return mLastRequestedFrameRate;
    }

    float velocityCeilingForHz(final float targetHz) {
        if (!isFinite(targetHz) || targetHz <= 0f) {
            return Float.POSITIVE_INFINITY;
        }
        final float rawDensity = mSink.displayDensity();
        final float density = isFinite(rawDensity) && rawDensity > 0f ? rawDensity : 1f;
        final float platformCeiling = mSink.velocityForFrameRateHz(targetHz, density);
        if (isFinite(platformCeiling) && platformCeiling > 0f) {
            return platformCeiling;
        }
        if (targetHz <= ThermalPolicyMachine.SEVERE_MAX_FRAME_RATE_HZ) {
            return DEFAULT_60HZ_VELOCITY_DP_PER_SEC * density;
        }
        if (targetHz <= ThermalPolicyMachine.MODERATE_MAX_FRAME_RATE_HZ) {
            return DEFAULT_90HZ_VELOCITY_DP_PER_SEC * density;
        }
        return Float.POSITIVE_INFINITY;
    }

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
            final int scrollState, final boolean hasVelocitySample, final float rawVelocity) {
        if (scrollState == SCROLL_DRAGGING) {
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

    private void voteUpfrontFrameRate(final int thermalTier) {
        if (thermalTier == ThermalPolicyMachine.TIER_NOMINAL) {
            voteRequestedFrameRate(FRAME_RATE_CATEGORY_HIGH);
        } else {
            voteRequestedFrameRate(thermalCapHz(thermalTier));
        }
    }

    private float thermalCapHz(final int thermalTier) {
        final float suggestedNormalHz =
                thermalTier == ThermalPolicyMachine.TIER_MODERATE && mSink.hasArrSupport()
                        ? mSink.suggestedFrameRate(DISPLAY_CATEGORY_NORMAL)
                        : 0f;
        return ThermalPolicyMachine.maxFrameRateHz(
                thermalTier, suggestedNormalHz, mSink.displayRefreshRate());
    }

    private void voteVelocity(final float velocityPxPerSec) {
        if (mSink.isFixedRateTelevision()) {
            if (mLastVotedVelocity != 0f) {
                mLastVotedVelocity = 0f;
                mSink.setFrameContentVelocity(0f);
            }
            return;
        }
        final float sanitized =
                isFinite(velocityPxPerSec) && velocityPxPerSec > 0f ? velocityPxPerSec : 0f;
        if (sanitized == 0f) {
            if (mLastVotedVelocity == 0f) {
                return;
            }
            mLastVotedVelocity = 0f;
            mSink.setFrameContentVelocity(0f);
            return;
        }
        if (mLastVotedVelocity > 0f
                && Math.abs(sanitized - mLastVotedVelocity) <= VELOCITY_EPSILON_PX_PER_SEC) {
            return;
        }
        mLastVotedVelocity = sanitized;
        mSink.setFrameContentVelocity(sanitized);
    }

    private void voteRequestedFrameRate(final float frameRate) {
        float effective = frameRate;
        if (effective == FRAME_RATE_CATEGORY_HIGH && mSink.isFixedRateTelevision()) {
            effective = FRAME_RATE_CATEGORY_DEFAULT;
        } else if (effective > 0f) {
            final float refreshRate = mSink.displayRefreshRate();
            if (isFinite(refreshRate) && refreshRate > 0f && effective > refreshRate) {
                effective = refreshRate;
            }
        }
        if (Float.isNaN(effective)) {
            if (Float.isNaN(mLastRequestedFrameRate)) {
                return;
            }
            mLastRequestedFrameRate = FRAME_RATE_CATEGORY_DEFAULT;
            mSink.setRequestedFrameRate(FRAME_RATE_CATEGORY_DEFAULT);
            return;
        }
        if (!Float.isNaN(mLastRequestedFrameRate)
                && Math.abs(effective - mLastRequestedFrameRate) <= FRAME_RATE_EPSILON_HZ) {
            return;
        }
        mLastRequestedFrameRate = effective;
        mSink.setRequestedFrameRate(effective);
    }

    private void resetFrameTiming() {
        mHasPreviousFrame = false;
        mPreviousFrameNanos = NO_FRAME;
    }

    private static boolean isFinite(final float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value);
    }
}
