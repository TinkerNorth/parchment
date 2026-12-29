// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public final class FrameRatePolicyTest {
    private static final long FRAME_120_HZ_NANOS = 8_333_333L;

    @Test
    public void fixedRateTelevision_receivesZeroVelocityVotesAndZeroHighCategoryVotes() {
        final RecordingSink sink = new RecordingSink();
        sink.mFixedRateTv = true;
        sink.mRefreshRate = 60f;
        final FrameRatePolicy policy = new FrameRatePolicy(sink);

        policy.onTouchDown(ThermalPolicyMachine.TIER_NOMINAL);
        policy.onProgrammaticJump(ThermalPolicyMachine.TIER_NOMINAL);

        long t = 1_000_000_000L;
        for (int i = 0; i < 60; i++) {
            policy.onFrame(
                    FrameRatePolicy.SCROLL_DRAGGING, 20, 0f, t, ThermalPolicyMachine.TIER_NOMINAL);
            t += FRAME_120_HZ_NANOS;
        }
        policy.onFrame(
                FrameRatePolicy.SCROLL_SETTLING, 15, 1800f, t, ThermalPolicyMachine.TIER_NOMINAL);
        t += FRAME_120_HZ_NANOS;
        policy.onFrame(
                FrameRatePolicy.SCROLL_SETTLING, 15, 1800f, t, ThermalPolicyMachine.TIER_MODERATE);
        t += FRAME_120_HZ_NANOS;
        policy.reportPassiveVelocity(900f, ThermalPolicyMachine.TIER_NOMINAL);
        policy.reportPassiveVelocity(900f, ThermalPolicyMachine.TIER_SEVERE);
        policy.onIdle();

        // ZERO setFrameContentVelocity calls on fixed-rate TV!
        assertThat(sink.mVelocities).isEmpty();
        assertThat(policy.lastVotedVelocity()).isZero();
        // ZERO FRAME_RATE_CATEGORY_HIGH votes on fixed-rate TV!
        assertThat(sink.mRequestedRates).doesNotContain(FrameRatePolicy.FRAME_RATE_CATEGORY_HIGH);
        // Numeric thermal cap clamped to display refresh rate (60Hz -> 50Hz on PAL).
        sink.mRefreshRate = 50f;
        policy.onFrame(
                FrameRatePolicy.SCROLL_SETTLING,
                10,
                1200f,
                t + FRAME_120_HZ_NANOS,
                ThermalPolicyMachine.TIER_SEVERE);
        assertThat(policy.lastRequestedFrameRate()).isEqualTo(50f);
        assertThat(sink.mVelocities).isEmpty();
    }

    @Test
    public void standardDisplay_votesVelocityDeduplicatesAndAppliesThermalCeilings() {
        final RecordingSink sink = new RecordingSink();
        sink.mDensity = 2f;
        sink.mHasArrSupport = true;
        sink.mSuggestedNormalHz = 80f;
        sink.mRefreshRate = 120f;
        final FrameRatePolicy policy = new FrameRatePolicy(sink);

        policy.onTouchDown(ThermalPolicyMachine.TIER_NOMINAL);
        assertThat(sink.mRequestedRates).containsExactly(FrameRatePolicy.FRAME_RATE_CATEGORY_HIGH);

        long t = 2_000_000_000L;
        policy.onFrame(
                FrameRatePolicy.SCROLL_DRAGGING, 10, 0f, t, ThermalPolicyMachine.TIER_NOMINAL);
        t += FRAME_120_HZ_NANOS;
        policy.onFrame(
                FrameRatePolicy.SCROLL_DRAGGING, 10, 0f, t, ThermalPolicyMachine.TIER_NOMINAL);
        assertThat(policy.lastVotedVelocity()).isCloseTo(1200f, within(0.1f));
        assertThat(sink.mVelocities).hasSize(1);

        // Steady velocity deduplicates completely.
        t += FRAME_120_HZ_NANOS;
        policy.onFrame(
                FrameRatePolicy.SCROLL_DRAGGING, 10, 0f, t, ThermalPolicyMachine.TIER_NOMINAL);
        assertThat(sink.mVelocities).hasSize(1);

        // MODERATE clamps to API 36 suggested 80 Hz and AOSP 90 Hz ceiling (300 dp/s * 2 = 600).
        t += FRAME_120_HZ_NANOS;
        policy.onFrame(
                FrameRatePolicy.SCROLL_DRAGGING, 10, 0f, t, ThermalPolicyMachine.TIER_MODERATE);
        assertThat(policy.lastRequestedFrameRate()).isEqualTo(80f);
        assertThat(policy.lastVotedVelocity()).isEqualTo(600f);

        // Detach collapses velocity + frame rate and invokes sink.onDetached().
        policy.onDetached();
        assertThat(policy.lastVotedVelocity()).isZero();
        assertThat(Float.isNaN(policy.lastRequestedFrameRate())).isTrue();
        assertThat(sink.mDetachedCalls).isEqualTo(1);
    }

    @Test
    public void velocityCeilingFromMappingHandlesAscendingDescendingZeroAnchoredAndInvalid() {
        final float[] ascDp = new float[] {110f, 240f, 480f};
        final float[] ascFps = new float[] {60f, 90f, 120f};
        assertThat(FrameRatePolicy.velocityCeilingFromMapping(ascDp, ascFps, 60f, 3f))
                .isEqualTo(330f);
        assertThat(FrameRatePolicy.velocityCeilingFromMapping(ascDp, ascFps, 90f, 3f))
                .isEqualTo(720f);

        final float[] zeroDp = new float[] {0f, 125f, 300f};
        final float[] zeroFps = new float[] {60f, 80f, 120f};
        assertThat(FrameRatePolicy.velocityCeilingFromMapping(zeroDp, zeroFps, 60f, 2f))
                .isEqualTo(248f);

        assertThat(FrameRatePolicy.velocityCeilingFromMapping(null, null, 60f, 2f))
                .isEqualTo(Float.POSITIVE_INFINITY);
    }

    private static final class RecordingSink implements FrameRatePolicy.Sink {
        final List<Float> mVelocities = new ArrayList<>();
        final List<Float> mRequestedRates = new ArrayList<>();
        boolean mFixedRateTv;
        boolean mHasArrSupport;
        float mSuggestedNormalHz;
        float mRefreshRate = 60f;
        float mDensity = 1f;
        int mDetachedCalls;

        @Override
        public void setFrameContentVelocity(final float pixelsPerSecond) {
            mVelocities.add(pixelsPerSecond);
        }

        @Override
        public void setRequestedFrameRate(final float frameRate) {
            mRequestedRates.add(frameRate);
        }

        @Override
        public boolean hasArrSupport() {
            return mHasArrSupport;
        }

        @Override
        public float suggestedFrameRate(final int category) {
            return mSuggestedNormalHz;
        }

        @Override
        public float velocityForFrameRateHz(final float targetHz, final float density) {
            return Float.POSITIVE_INFINITY;
        }

        @Override
        public float displayDensity() {
            return mDensity;
        }

        @Override
        public float displayRefreshRate() {
            return mRefreshRate;
        }

        @Override
        public boolean isFixedRateTelevision() {
            return mFixedRateTv;
        }

        @Override
        public void onDetached() {
            mDetachedCalls++;
        }
    }
}
