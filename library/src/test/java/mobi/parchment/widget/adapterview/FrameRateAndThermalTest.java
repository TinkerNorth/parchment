// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
public class FrameRateAndThermalTest {

    private static final long FRAME_120_HZ_NANOS = 8_333_333L;
    private static final long FRAME_240_HZ_NANOS = 4_166_667L;
    private static final long ONE_SECOND_NANOS = 1_000_000_000L;
    private static final long TEN_SECONDS_NANOS = 10_000_000_000L;

    @Test
    public void draggingAt120HzForOverFiveSeconds_hasZeroChatterAndNeverDropsMidDrag() {
        final RecordingArrTarget target = new RecordingArrTarget();
        final FrameRateController controller = new FrameRateController(target);

        controller.onTouchDown(ThermalGovernor.Tier.NOMINAL);
        assertThat(target.mRequestedFrameRates)
                .containsExactly(FrameRateController.FRAME_RATE_CATEGORY_HIGH);

        long nowNanos = 1_000_000_000L;
        final int framesForSixSeconds = 720;
        for (int frame = 0; frame < framesForSixSeconds; frame++) {
            controller.onFrame(
                    ScrollState.dragging, 10, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
            nowNanos += FRAME_120_HZ_NANOS;
        }

        // 10 px / 8_333_333 ns = 1200.000048 px/s with 0.0% chatter across 6 full seconds.
        assertThat(controller.lastVotedVelocity()).isCloseTo(1200f, within(0.01f));
        assertThat(target.mVelocities).hasSize(1);
        assertThat(target.mVelocities.get(0)).isCloseTo(1200f, within(0.01f));
        assertThat(target.mRequestedFrameRates)
                .containsExactly(FrameRateController.FRAME_RATE_CATEGORY_HIGH);

        // Varying displacements update velocity cleanly in both directions without integer-ms
        // jitter.
        controller.onFrame(ScrollState.dragging, -15, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        nowNanos += FRAME_120_HZ_NANOS;
        controller.onFrame(ScrollState.dragging, 12, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);

        assertThat(target.mVelocities).hasSize(3);
        assertThat(target.mVelocities.get(1)).isCloseTo(1800f, within(0.01f));
        assertThat(target.mVelocities.get(2)).isCloseTo(1440f, within(0.01f));
    }

    @Test
    public void settlingAt120HzAnd240Hz_usesNanosecondTimingAndAnalyticSubpixelFallback() {
        final RecordingArrTarget target = new RecordingArrTarget();
        final FrameRateController controller = new FrameRateController(target);

        // First settling frame with analytic velocity votes immediately without waiting a frame.
        long nowNanos = 5_000_000_000L;
        controller.onProgrammaticJump(ThermalGovernor.Tier.NOMINAL);
        controller.onFrame(ScrollState.settling, 0, -2400f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        assertThat(controller.lastVotedVelocity()).isCloseTo(2400f, within(0.01f));
        assertThat(Float.isNaN(controller.lastRequestedFrameRate())).isTrue();

        // Exact 120 Hz settling frame: 10 px / 8_333_333 ns = 1200 px/s.
        nowNanos += FRAME_120_HZ_NANOS;
        controller.onFrame(ScrollState.settling, 10, 1180f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        assertThat(controller.lastVotedVelocity()).isCloseTo(1200f, within(0.01f));

        // Exact 240 Hz settling frame: 5 px / 4_166_667 ns = 1200 px/s (deduplicated within 1
        // px/s).
        nowNanos += FRAME_240_HZ_NANOS;
        controller.onFrame(ScrollState.settling, 5, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        assertThat(target.mVelocities).hasSize(2);

        // Exact 240 Hz settling frame with 8 px / 4_166_667 ns = 1920 px/s.
        nowNanos += FRAME_240_HZ_NANOS;
        controller.onFrame(ScrollState.settling, -8, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        assertThat(controller.lastVotedVelocity()).isCloseTo(1920f, within(0.01f));

        // Zero-integer-pixel sub-pixel tail frame falls back to exact analytic velocity.
        nowNanos += FRAME_240_HZ_NANOS;
        controller.onFrame(ScrollState.settling, 0, -48.5f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        assertThat(controller.lastVotedVelocity()).isCloseTo(48.5f, within(0.01f));

        nowNanos += FRAME_240_HZ_NANOS;
        controller.onFrame(ScrollState.settling, 0, 18.25f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        assertThat(controller.lastVotedVelocity()).isCloseTo(18.25f, within(0.01f));

        // Duplicate frame timestamp (dtNanos == 0) never emits Infinity or NaN.
        controller.onFrame(ScrollState.settling, 4, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        assertThat(controller.lastVotedVelocity()).isCloseTo(18.25f, within(0.01f));
    }

    @Test
    public void touchDownProgrammaticJumpAndIdleDetach_voteUpfrontDeduplicateAndCollapse() {
        final RecordingArrTarget target = new RecordingArrTarget();
        final FrameRateController controller = new FrameRateController(target);

        controller.onTouchDown();
        controller.onTouchDown();
        assertThat(target.mRequestedFrameRates)
                .containsExactly(FrameRateController.FRAME_RATE_CATEGORY_HIGH);

        // Touch-down followed by immediate idle collapses requestedFrameRate once and skips 0->0
        // velocity.
        controller.onIdle();
        controller.onIdle();
        assertThat(target.mVelocities).isEmpty();
        assertThat(target.mRequestedFrameRates).hasSize(2);
        assertThat(Float.isNaN(target.mRequestedFrameRates.get(1))).isTrue();

        // Programmatic jump votes HIGH upfront and collapses on detach.
        controller.onProgrammaticJump();
        controller.onProgrammaticJump();
        assertThat(target.mRequestedFrameRates).hasSize(3);
        assertThat(target.mRequestedFrameRates.get(2))
                .isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);

        long nowNanos = 10_000_000_000L;
        controller.onFrame(ScrollState.dragging, 10, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        nowNanos += FRAME_120_HZ_NANOS;
        controller.onFrame(ScrollState.dragging, 10, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        assertThat(target.mVelocities).hasSize(1);

        // Velocity change within 1 px/s epsilon is deduplicated; change > 1 px/s is emitted.
        controller.reportPassiveVelocity(1200.5f, ThermalGovernor.Tier.NOMINAL);
        assertThat(target.mVelocities).hasSize(1);
        controller.reportPassiveVelocity(1202.0f, ThermalGovernor.Tier.NOMINAL);
        assertThat(target.mVelocities).hasSize(2);

        controller.onDetached();
        controller.onDetached();
        assertThat(target.mVelocities).hasSize(3);
        assertThat(target.mVelocities.get(2)).isEqualTo(0f);
        assertThat(target.mRequestedFrameRates).hasSize(4);
        assertThat(Float.isNaN(target.mRequestedFrameRates.get(3))).isTrue();
        assertThat(target.mDisplayChangeInvalidations).isEqualTo(2);

        // ScrollState.idle in onFrame also triggers clean idle collapse.
        controller.onTouchDown();
        controller.onFrame(
                ScrollState.idle,
                0,
                0f,
                nowNanos + FRAME_120_HZ_NANOS,
                ThermalGovernor.Tier.NOMINAL);
        assertThat(Float.isNaN(controller.lastRequestedFrameRate())).isTrue();
        assertThat(controller.lastVotedVelocity()).isEqualTo(0f);
    }

    @Test
    public void touchDownAndProgrammaticJump_respectModerateAndSevereThermalCaps() {
        final RecordingArrTarget target = new RecordingArrTarget();
        final FrameRateController controller = new FrameRateController(target);

        controller.onTouchDown(ThermalGovernor.Tier.MODERATE);
        assertThat(controller.lastRequestedFrameRate()).isEqualTo(90f);

        controller.onProgrammaticJump(ThermalGovernor.Tier.SEVERE);
        assertThat(controller.lastRequestedFrameRate()).isEqualTo(60f);

        // API 36 ARR display refines MODERATE upfront vote to suggested normal Hz when <= 90 Hz.
        target.mHasArrSupport = true;
        target.mSuggestedNormalHz = 80f;
        controller.onTouchDown(ThermalGovernor.Tier.MODERATE);
        assertThat(controller.lastRequestedFrameRate()).isEqualTo(80f);
    }

    @Test
    public void reportPassiveVelocity_forwardsScaledVelocityAppliesThermalCapsAndCollapses() {
        final RecordingArrTarget target = new RecordingArrTarget();
        target.mDensity = 2f;
        final FrameRateController controller = new FrameRateController(target);

        controller.reportPassiveVelocity(-450f, ThermalGovernor.Tier.NOMINAL);
        assertThat(controller.lastVotedVelocity()).isEqualTo(450f);
        assertThat(Float.isNaN(controller.lastRequestedFrameRate())).isTrue();

        // Deduplicates within epsilon.
        controller.reportPassiveVelocity(450.8f, ThermalGovernor.Tier.NOMINAL);
        assertThat(target.mVelocities).hasSize(1);

        // MODERATE caps passive plane at 90 Hz and default 300 dp/s * 2 = 600 px/s.
        controller.reportPassiveVelocity(1500f, ThermalGovernor.Tier.MODERATE);
        assertThat(controller.lastRequestedFrameRate()).isEqualTo(90f);
        assertThat(controller.lastVotedVelocity()).isEqualTo(600f);

        // SEVERE caps passive plane at 60 Hz and default 125 dp/s * 2 = 250 px/s.
        controller.reportPassiveVelocity(1500f, ThermalGovernor.Tier.SEVERE);
        assertThat(controller.lastRequestedFrameRate()).isEqualTo(60f);
        assertThat(controller.lastVotedVelocity()).isEqualTo(250f);

        // Recovering to NOMINAL lifts the numeric Hz cap back to DEFAULT.
        controller.reportPassiveVelocity(900f, ThermalGovernor.Tier.NOMINAL);
        assertThat(Float.isNaN(controller.lastRequestedFrameRate())).isTrue();
        assertThat(controller.lastVotedVelocity()).isEqualTo(900f);

        // Zero and non-finite passive velocity collapse cleanly and deduplicate.
        controller.reportPassiveVelocity(0f, ThermalGovernor.Tier.NOMINAL);
        final int velocityVotesAfterCollapse = target.mVelocities.size();
        controller.reportPassiveVelocity(Float.NaN, ThermalGovernor.Tier.NOMINAL);
        controller.reportPassiveVelocity(Float.POSITIVE_INFINITY, ThermalGovernor.Tier.NOMINAL);
        assertThat(controller.lastVotedVelocity()).isEqualTo(0f);
        assertThat(target.mVelocities).hasSize(velocityVotesAfterCollapse);
    }

    @Test
    public void thermalGovernor_fullThreeTierLadderWithHysteresis() {
        final FakeThermalSignalSource source = new FakeThermalSignalSource();
        final ThermalGovernor governor = new ThermalGovernor(source);
        long nowNanos = 0L;

        // Start NOMINAL at headroom 0.50.
        source.mHeadroom = 0.50f;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(governor.clampPrefetchCount(2)).isEqualTo(2);
        assertThat(governor.clampPrefetchCount(-1)).isEqualTo(0);
        assertThat(governor.maxFrameRateHz((Display) null)).isEqualTo(0f);
        assertThat(governor.forceReducedParallaxMotion()).isFalse();

        // Escalate NOMINAL -> MODERATE at 0.70.
        nowNanos += TEN_SECONDS_NANOS;
        source.mHeadroom = 0.70f;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.MODERATE);
        assertThat(governor.clampPrefetchCount(2)).isEqualTo(1);
        assertThat(governor.clampPrefetchCount(0)).isEqualTo(0);
        assertThat(governor.maxFrameRateHz((Display) null)).isEqualTo(90f);
        assertThat(governor.forceReducedParallaxMotion()).isFalse();

        // Hysteresis prevents chatter when hovering just below 0.70 (down to 0.66).
        nowNanos += TEN_SECONDS_NANOS;
        source.mHeadroom = 0.69f;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.MODERATE);
        nowNanos += TEN_SECONDS_NANOS;
        source.mHeadroom = 0.66f;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.MODERATE);

        // Escalate MODERATE -> SEVERE at 0.85.
        nowNanos += TEN_SECONDS_NANOS;
        source.mHeadroom = 0.85f;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(governor.clampPrefetchCount(2)).isEqualTo(0);
        assertThat(governor.maxFrameRateHz((Display) null)).isEqualTo(60f);
        assertThat(governor.forceReducedParallaxMotion()).isTrue();

        // Hysteresis keeps SEVERE at 0.83 and 0.81.
        nowNanos += TEN_SECONDS_NANOS;
        source.mHeadroom = 0.83f;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.SEVERE);
        nowNanos += TEN_SECONDS_NANOS;
        source.mHeadroom = 0.81f;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.SEVERE);

        // De-escalate SEVERE -> MODERATE below 0.81 (at 0.80).
        nowNanos += TEN_SECONDS_NANOS;
        source.mHeadroom = 0.80f;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.MODERATE);
        assertThat(governor.clampPrefetchCount(2)).isEqualTo(1);
        assertThat(governor.maxFrameRateHz((Display) null)).isEqualTo(90f);
        assertThat(governor.forceReducedParallaxMotion()).isFalse();

        // Rising to 0.84 stays MODERATE until >= 0.85.
        nowNanos += TEN_SECONDS_NANOS;
        source.mHeadroom = 0.84f;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.MODERATE);

        // De-escalate MODERATE -> NOMINAL below 0.66 (at 0.65).
        nowNanos += TEN_SECONDS_NANOS;
        source.mHeadroom = 0.65f;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(governor.clampPrefetchCount(2)).isEqualTo(2);
        assertThat(governor.maxFrameRateHz((Display) null)).isEqualTo(0f);
        assertThat(governor.forceReducedParallaxMotion()).isFalse();
    }

    @Test
    public void thermalGovernor_enforcesTenSecondHeadroomRateLimitAndImmediateStatusEscalation() {
        final FakeThermalSignalSource source = new FakeThermalSignalSource();
        final ThermalGovernor governor = new ThermalGovernor(source);

        // Supports negative monotonic nanoTime values cleanly without sentinel collision.
        final long startNanos = -30_000_000_000L;
        source.mHeadroom = 0.40f;
        assertThat(governor.update(startNanos)).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(source.mHeadroomCalls).isEqualTo(1);
        assertThat(source.mLastForecastSeconds)
                .isEqualTo(ThermalGovernor.HEADROOM_FORECAST_SECONDS);
        assertThat(source.mStatusCalls).isEqualTo(1);

        // Sub-second frames perform zero IPC calls.
        source.mHeadroom = 0.95f;
        source.mStatus = ThermalGovernor.STATUS_SEVERE;
        assertThat(governor.update(startNanos + 500_000_000L))
                .isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(source.mHeadroomCalls).isEqualTo(1);
        assertThat(source.mStatusCalls).isEqualTo(1);

        // At +1s, thermal status escalates immediately to SEVERE while headroom remains
        // rate-limited.
        assertThat(governor.update(startNanos + ONE_SECOND_NANOS))
                .isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(source.mHeadroomCalls).isEqualTo(1);
        assertThat(source.mStatusCalls).isEqualTo(2);

        // At +9.999999999s, headroom is STILL not polled.
        source.mStatus = ThermalGovernor.STATUS_NONE;
        assertThat(governor.update(startNanos + TEN_SECONDS_NANOS - 1L))
                .isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(source.mHeadroomCalls).isEqualTo(1);

        // At +10s, the second headroom poll executes and sees 0.95 -> SEVERE.
        assertThat(governor.update(startNanos + TEN_SECONDS_NANOS))
                .isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(source.mHeadroomCalls).isEqualTo(2);
    }

    @Test
    public void thermalGovernor_nanNegativeAndExceptionsAreResilient() {
        final FakeThermalSignalSource source = new FakeThermalSignalSource();
        final ThermalGovernor governor = new ThermalGovernor(source);
        long nowNanos = 0L;

        // Initial NaN, negative, infinite, and throwing polls stay NOMINAL.
        source.mHeadroom = Float.NaN;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(Float.isNaN(governor.lastValidHeadroom())).isTrue();

        nowNanos += TEN_SECONDS_NANOS;
        source.mHeadroom = -0.25f;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.NOMINAL);

        nowNanos += TEN_SECONDS_NANOS;
        source.mThrowOnHeadroom = new SecurityException("denied");
        source.mThrowOnStatus = new UnsupportedOperationException("unsupported");
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.NOMINAL);

        // Once valid SEVERE headroom is observed, later NaN/negative/exceptions preserve last
        // valid.
        source.mThrowOnHeadroom = null;
        source.mThrowOnStatus = null;
        nowNanos += TEN_SECONDS_NANOS;
        source.mHeadroom = 0.90f;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.SEVERE);

        nowNanos += TEN_SECONDS_NANOS;
        source.mHeadroom = Float.NaN;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(governor.lastValidHeadroom()).isEqualTo(0.90f);

        nowNanos += TEN_SECONDS_NANOS;
        source.mHeadroom = Float.POSITIVE_INFINITY;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.SEVERE);

        nowNanos += TEN_SECONDS_NANOS;
        source.mThrowOnHeadroom = new UnsupportedOperationException("transient");
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.SEVERE);

        // Next valid low headroom recovers cleanly.
        source.mThrowOnHeadroom = null;
        nowNanos += TEN_SECONDS_NANOS;
        source.mHeadroom = 0.50f;
        assertThat(governor.update(nowNanos)).isEqualTo(ThermalGovernor.Tier.NOMINAL);
    }

    @Test
    public void thermalGovernor_api35ThresholdCalibrationIsCachedOnceAndClamped() {
        // Custom calibrated thresholds inside bounds.
        final FakeThermalSignalSource calibrated = new FakeThermalSignalSource();
        calibrated.mThresholds = thresholdsMap(0.75f, 0.92f);
        final ThermalGovernor governor = new ThermalGovernor(calibrated);

        calibrated.mHeadroom = 0.74f;
        assertThat(governor.update(0L)).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(governor.moderateThreshold()).isEqualTo(0.75f);
        assertThat(governor.severeThreshold()).isEqualTo(0.92f);

        calibrated.mHeadroom = 0.75f;
        assertThat(governor.update(TEN_SECONDS_NANOS)).isEqualTo(ThermalGovernor.Tier.MODERATE);
        calibrated.mHeadroom = 0.92f;
        assertThat(governor.update(2 * TEN_SECONDS_NANOS)).isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(calibrated.mThresholdCalls).isEqualTo(1);

        // Low out-of-range thresholds clamp to [0.50, 0.90] and [moderate + 0.05, 1.00].
        final FakeThermalSignalSource lowSource = new FakeThermalSignalSource();
        lowSource.mThresholds = thresholdsMap(0.20f, 0.30f);
        final ThermalGovernor lowGovernor = new ThermalGovernor(lowSource);
        lowGovernor.update(0L);
        assertThat(lowGovernor.moderateThreshold()).isEqualTo(0.50f);
        assertThat(lowGovernor.severeThreshold()).isEqualTo(0.55f);

        // High out-of-range thresholds clamp to 0.90 and 1.00.
        final FakeThermalSignalSource highSource = new FakeThermalSignalSource();
        highSource.mThresholds = thresholdsMap(0.98f, 1.40f);
        final ThermalGovernor highGovernor = new ThermalGovernor(highSource);
        highGovernor.update(0L);
        assertThat(highGovernor.moderateThreshold()).isEqualTo(0.90f);
        assertThat(highGovernor.severeThreshold()).isEqualTo(1.00f);

        // NaN severe threshold with high moderate threshold still enforces minimum 0.05 gap.
        final FakeThermalSignalSource partialSource = new FakeThermalSignalSource();
        partialSource.mThresholds = thresholdsMap(0.88f, Float.NaN);
        final ThermalGovernor partialGovernor = new ThermalGovernor(partialSource);
        partialGovernor.update(0L);
        assertThat(partialGovernor.moderateThreshold()).isEqualTo(0.88f);
        assertThat(partialGovernor.severeThreshold()).isCloseTo(0.93f, within(0.0001f));

        // Throwing or null threshold lookup falls back cleanly to 0.70 / 0.85.
        final FakeThermalSignalSource failingSource = new FakeThermalSignalSource();
        failingSource.mThrowOnThresholds = new SecurityException("no thresholds");
        final ThermalGovernor failingGovernor = new ThermalGovernor(failingSource);
        failingGovernor.update(0L);
        assertThat(failingGovernor.moderateThreshold()).isEqualTo(0.70f);
        assertThat(failingGovernor.severeThreshold()).isEqualTo(0.85f);
    }

    @Test
    public void thermalGovernor_api36HeadroomListenerPushUpdatesTierAndThresholds() {
        final FakeThermalSignalSource source = new FakeThermalSignalSource();
        final ThermalGovernor governor = new ThermalGovernor(source);

        governor.attach();
        governor.attach();
        assertThat(source.mListenerRegistrations).isEqualTo(1);
        assertThat(source.mObserver).isNotNull();

        source.mObserver.onHeadroomChanged(0.82f, thresholdsMap(0.65f, 0.80f));
        assertThat(governor.moderateThreshold()).isEqualTo(0.65f);
        assertThat(governor.severeThreshold()).isEqualTo(0.80f);
        assertThat(governor.tier()).isEqualTo(ThermalGovernor.Tier.SEVERE);

        governor.detach();
        governor.detach();
        assertThat(source.mListenerUnregistrations).isEqualTo(1);
        assertThat(source.mObserver).isNull();
    }

    @Test
    public void api36ArrSupportAndSuggestedNormalFrameRate_refineModerateThermalCap() {
        final RecordingArrTarget target = new RecordingArrTarget();
        target.mDensity = 2f;
        target.mHasArrSupport = true;
        target.mSuggestedNormalHz = 80f;

        final FrameRateController controller = new FrameRateController(target);
        assertThat(controller.hasArrSupport()).isTrue();
        assertThat(ThermalGovernor.maxFrameRateHz(ThermalGovernor.Tier.MODERATE, 80f))
                .isEqualTo(80f);
        assertThat(ThermalGovernor.maxFrameRateHz(ThermalGovernor.Tier.MODERATE, 120f))
                .isEqualTo(90f);
        assertThat(ThermalGovernor.maxFrameRateHz(ThermalGovernor.Tier.MODERATE, 0f))
                .isEqualTo(90f);
        assertThat(ThermalGovernor.maxFrameRateHz(ThermalGovernor.Tier.MODERATE, Float.NaN))
                .isEqualTo(90f);

        // Slow drag under MODERATE on API 36 ARR display votes suggested normal 80 Hz.
        long nowNanos = 1_000_000_000L;
        controller.onFrame(ScrollState.dragging, 2, 0f, nowNanos, ThermalGovernor.Tier.MODERATE);
        nowNanos += FRAME_120_HZ_NANOS;
        controller.onFrame(ScrollState.dragging, 2, 0f, nowNanos, ThermalGovernor.Tier.MODERATE);
        assertThat(controller.lastRequestedFrameRate()).isEqualTo(80f);
        assertThat(controller.lastVotedVelocity()).isCloseTo(240f, within(0.1f));

        // When hasArrSupport() is false, suggestedFrameRate is bypassed and MODERATE caps at 90 Hz.
        target.mHasArrSupport = false;
        target.mSuggestedFrameRateQueries = 0;
        nowNanos += FRAME_120_HZ_NANOS;
        controller.onFrame(ScrollState.dragging, 2, 0f, nowNanos, ThermalGovernor.Tier.MODERATE);
        assertThat(controller.hasArrSupport()).isFalse();
        assertThat(target.mSuggestedFrameRateQueries).isEqualTo(0);
        assertThat(controller.lastRequestedFrameRate()).isEqualTo(90f);
    }

    @Test
    public void api37VelocityMapping_computesAndEnforcesCalibratedCeilingsAcrossTiers() {
        // Ascending table: (110 dp/s -> 60 fps), (240 dp/s -> 90 fps), (480 dp/s -> 120 fps).
        final float[] ascDp = new float[] {110f, 240f, 480f};
        final float[] ascFps = new float[] {60f, 90f, 120f};
        assertThat(FrameRateController.velocityCeilingFromMapping(ascDp, ascFps, 60f, 3f))
                .isEqualTo(330f);
        assertThat(FrameRateController.velocityCeilingFromMapping(ascDp, ascFps, 80f, 3f))
                .isEqualTo(330f);
        assertThat(FrameRateController.velocityCeilingFromMapping(ascDp, ascFps, 90f, 3f))
                .isEqualTo(720f);
        assertThat(FrameRateController.velocityCeilingFromMapping(ascDp, ascFps, 120f, 3f))
                .isEqualTo(1440f);

        // Descending table produces identical ceilings.
        final float[] descDp = new float[] {480f, 240f, 110f};
        final float[] descFps = new float[] {120f, 90f, 60f};
        assertThat(FrameRateController.velocityCeilingFromMapping(descDp, descFps, 60f, 2f))
                .isEqualTo(220f);
        assertThat(FrameRateController.velocityCeilingFromMapping(descDp, descFps, 90f, 2f))
                .isEqualTo(480f);

        // Zero-anchored table returns a positive velocity strictly below the next higher-Hz step.
        final float[] zeroDp = new float[] {0f, 125f, 300f};
        final float[] zeroFps = new float[] {60f, 80f, 120f};
        assertThat(FrameRateController.velocityCeilingFromMapping(zeroDp, zeroFps, 60f, 2f))
                .isEqualTo(248f);
        assertThat(FrameRateController.velocityCeilingFromMapping(zeroDp, zeroFps, 90f, 2f))
                .isEqualTo(250f);

        // Empty or invalid tables return POSITIVE_INFINITY to trigger AOSP fallback.
        assertThat(
                        FrameRateController.velocityCeilingFromMapping(
                                new float[0], new float[0], 60f, 2f))
                .isEqualTo(Float.POSITIVE_INFINITY);
        assertThat(FrameRateController.velocityCeilingFromMapping(null, null, 60f, 2f))
                .isEqualTo(Float.POSITIVE_INFINITY);

        // End-to-end controller enforcement with API 37 mapping at density = 3.0.
        final RecordingArrTarget target = new RecordingArrTarget();
        target.mDensity = 3f;
        target.mHasArrSupport = true;
        target.mSuggestedNormalHz = 90f;
        target.mVelocityTableDp = ascDp;
        target.mVelocityTableFps = ascFps;

        final FrameRateController controller = new FrameRateController(target);
        long nowNanos = 1_000_000_000L;

        // Fast drag at 20 px / 8.333 ms = 2400 px/s under NOMINAL is uncapped.
        controller.onTouchDown(ThermalGovernor.Tier.NOMINAL);
        controller.onFrame(ScrollState.dragging, 20, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        nowNanos += FRAME_120_HZ_NANOS;
        controller.onFrame(ScrollState.dragging, 20, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        assertThat(controller.lastVotedVelocity()).isCloseTo(2400f, within(0.1f));
        assertThat(controller.lastRequestedFrameRate())
                .isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);

        // Escalating to MODERATE clamps velocity to 240 dp/s * 3 = 720 px/s and Hz to 90.
        nowNanos += FRAME_120_HZ_NANOS;
        controller.onFrame(ScrollState.dragging, 20, 0f, nowNanos, ThermalGovernor.Tier.MODERATE);
        assertThat(controller.lastRequestedFrameRate()).isEqualTo(90f);
        assertThat(controller.lastVotedVelocity()).isEqualTo(720f);

        // Escalating to SEVERE clamps velocity to 110 dp/s * 3 = 330 px/s and Hz to 60.
        nowNanos += FRAME_120_HZ_NANOS;
        controller.onFrame(ScrollState.dragging, 20, 0f, nowNanos, ThermalGovernor.Tier.SEVERE);
        assertThat(controller.lastRequestedFrameRate()).isEqualTo(60f);
        assertThat(controller.lastVotedVelocity()).isEqualTo(330f);

        // Recovering to NOMINAL mid-drag lifts thermal cap back to HIGH and uncapped velocity.
        nowNanos += FRAME_120_HZ_NANOS;
        controller.onFrame(ScrollState.dragging, 20, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        assertThat(controller.lastRequestedFrameRate())
                .isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        assertThat(controller.lastVotedVelocity()).isCloseTo(2400f, within(0.1f));

        // Without API 37 table, controller falls back to AOSP 125 dp/s (60 Hz) and 300 dp/s (90
        // Hz).
        target.mVelocityTableDp = null;
        target.mVelocityTableFps = null;
        assertThat(controller.velocityCeilingForHz(60f)).isEqualTo(375f);
        assertThat(controller.velocityCeilingForHz(90f)).isEqualTo(900f);
    }

    @Test
    @Config(sdk = 36)
    public void platformConstantsMatchAndroidAbiValues() {
        assertThat(ThermalGovernor.STATUS_NONE).isEqualTo(PowerManager.THERMAL_STATUS_NONE);
        assertThat(ThermalGovernor.STATUS_LIGHT).isEqualTo(PowerManager.THERMAL_STATUS_LIGHT);
        assertThat(ThermalGovernor.STATUS_MODERATE).isEqualTo(PowerManager.THERMAL_STATUS_MODERATE);
        assertThat(ThermalGovernor.STATUS_SEVERE).isEqualTo(PowerManager.THERMAL_STATUS_SEVERE);

        assertThat(Float.isNaN(FrameRateController.FRAME_RATE_CATEGORY_DEFAULT)).isTrue();
        assertThat(Float.isNaN(View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT)).isTrue();
        assertThat(FrameRateController.FRAME_RATE_CATEGORY_NO_PREFERENCE)
                .isEqualTo(View.REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE);
        assertThat(FrameRateController.FRAME_RATE_CATEGORY_LOW)
                .isEqualTo(View.REQUESTED_FRAME_RATE_CATEGORY_LOW);
        assertThat(FrameRateController.FRAME_RATE_CATEGORY_NORMAL)
                .isEqualTo(View.REQUESTED_FRAME_RATE_CATEGORY_NORMAL);
        assertThat(FrameRateController.FRAME_RATE_CATEGORY_HIGH)
                .isEqualTo(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH);

        assertThat(FrameRateController.DISPLAY_CATEGORY_NORMAL)
                .isEqualTo(Display.FRAME_RATE_CATEGORY_NORMAL);
        assertThat(FrameRateController.DISPLAY_CATEGORY_HIGH)
                .isEqualTo(Display.FRAME_RATE_CATEGORY_HIGH);
    }

    @Test
    @Config(sdk = {24, 29, 30, 35, 36})
    public void productionFactoriesAreSafeAcrossAndroidApiLevels() {
        final Context context = ApplicationProvider.getApplicationContext();

        final ThermalGovernor nullContextGovernor = ThermalGovernor.create(null);
        assertThat(nullContextGovernor.update()).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(nullContextGovernor.clampPrefetchCount(2)).isEqualTo(2);

        final ThermalGovernor governor = ThermalGovernor.create(context);
        governor.attach();
        assertThat(governor.update(1_000_000_000L)).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(governor.maxFrameRateHz((Display) null)).isEqualTo(0f);
        assertThat(governor.forceReducedParallaxMotion()).isFalse();
        governor.detach();

        final View view = new View(context);
        final FrameRateController controller = FrameRateController.create(view);
        controller.onTouchDown(ThermalGovernor.Tier.NOMINAL);
        controller.onFrame(
                ScrollState.dragging, 10, 0f, 1_000_000_000L, ThermalGovernor.Tier.NOMINAL);
        controller.onFrame(
                ScrollState.dragging,
                10,
                0f,
                1_000_000_000L + FRAME_120_HZ_NANOS,
                ThermalGovernor.Tier.NOMINAL);
        controller.onFrame(
                ScrollState.settling,
                5,
                600f,
                1_000_000_000L + 2 * FRAME_120_HZ_NANOS,
                ThermalGovernor.Tier.SEVERE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            assertThat(controller.lastRequestedFrameRate()).isEqualTo(60f);
        }
        controller.onDisplayChanged();
        controller.onIdle();
        controller.onDetached();
        assertThat(controller.lastVotedVelocity()).isEqualTo(0f);
        assertThat(Float.isNaN(controller.lastRequestedFrameRate())).isTrue();
    }

    @Test
    public void draggingAfterInterveningIdle_restoresHighFrameRateVoteWithoutDuplicateVotes() {
        final RecordingArrTarget target = new RecordingArrTarget();
        final FrameRateController controller = new FrameRateController(target);

        controller.onTouchDown(ThermalGovernor.Tier.NOMINAL);
        assertThat(controller.lastRequestedFrameRate())
                .isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);

        // An intervening idle layout before touch-slop collapses the upfront HIGH vote to DEFAULT.
        controller.onIdle();
        assertThat(Float.isNaN(controller.lastRequestedFrameRate())).isTrue();

        // First active dragging frame immediately restores HIGH and deduplicates subsequent frames.
        long nowNanos = 3_000_000_000L;
        controller.onFrame(ScrollState.dragging, 10, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        assertThat(controller.lastRequestedFrameRate())
                .isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        final int votesAfterRestore = target.mRequestedFrameRates.size();

        nowNanos += FRAME_120_HZ_NANOS;
        controller.onFrame(ScrollState.dragging, 10, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        nowNanos += FRAME_120_HZ_NANOS;
        controller.onFrame(ScrollState.dragging, 12, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        assertThat(target.mRequestedFrameRates).hasSize(votesAfterRestore);
    }

    @Test
    public void
            thermalGovernor_api36PushSuppressesSynchronousHeadroomIpcAndFallsBackWhenInactive() {
        // Case 1: synchronous initial push inside attach() avoids even the first synchronous poll.
        final FakeThermalSignalSource syncPushSource = new FakeThermalSignalSource();
        syncPushSource.mSyncPushOnRegister = 0.55f;
        final ThermalGovernor syncGovernor = new ThermalGovernor(syncPushSource);
        syncGovernor.attach();
        assertThat(syncGovernor.update(0L)).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(syncGovernor.update(TEN_SECONDS_NANOS)).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(syncGovernor.update(2 * TEN_SECONDS_NANOS))
                .isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(syncPushSource.mHeadroomCalls).isZero();

        // Detach + re-attach without a new push resumes synchronous polling until pushed again.
        syncPushSource.mSyncPushOnRegister = Float.NaN;
        syncPushSource.mHeadroom = 0.72f;
        syncGovernor.detach();
        syncGovernor.attach();
        assertThat(syncGovernor.update(3 * TEN_SECONDS_NANOS))
                .isEqualTo(ThermalGovernor.Tier.MODERATE);
        assertThat(syncPushSource.mHeadroomCalls).isEqualTo(1);

        // Once an async push arrives, subsequent 10 s intervals skip synchronous headroom IPC.
        syncPushSource.mObserver.onHeadroomChanged(0.40f, null);
        assertThat(syncGovernor.update(4 * TEN_SECONDS_NANOS))
                .isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(syncGovernor.update(5 * TEN_SECONDS_NANOS))
                .isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(syncPushSource.mHeadroomCalls).isEqualTo(1);

        // Case 2: failed listener registration keeps normal 10 s polling active.
        final FakeThermalSignalSource failingRegSource = new FakeThermalSignalSource();
        failingRegSource.mRegisterResult = false;
        failingRegSource.mHeadroom = 0.75f;
        final ThermalGovernor fallbackGovernor = new ThermalGovernor(failingRegSource);
        fallbackGovernor.attach();
        assertThat(fallbackGovernor.update(0L)).isEqualTo(ThermalGovernor.Tier.MODERATE);
        failingRegSource.mHeadroom = 0.90f;
        assertThat(fallbackGovernor.update(TEN_SECONDS_NANOS))
                .isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(failingRegSource.mHeadroomCalls).isEqualTo(2);
    }

    @Test
    public void passiveWindow_subpixelAdmissionAdmitsOneEdgePixelAndRestoresExactCountAtRest() {
        final Context context = ApplicationProvider.getApplicationContext();
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(context);
        plane.setSceneHost(null, true);
        plane.setAdapter(new FixedRowAdapter(context, 10, 100));
        final int spec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        plane.measure(spec, spec);
        plane.layout(0, 0, 200, 200);

        final PassiveWindow<?> window = createPassiveWindow(plane.sceneLayout());

        // At rest (logicalSubpixel == 0f): exact half-open [0, 200) admits only scenes 2 and 3.
        window.locate(2, 0, false, false, 0, 200, 100, 0f);
        assertThat(window.size()).isEqualTo(2);
        assertThat(window.first()).isEqualTo(2);
        assertThat(window.start()).isEqualTo(0);
        assertThat(window.admitClipStart()).isEqualTo(0);
        assertThat(window.admitClipEnd()).isEqualTo(200);

        // Positive subpixel shifts content forward, revealing scene 1 at [0, 0.4).
        window.locate(2, 0, false, false, 0, 200, 100, 0.4f);
        assertThat(window.size()).isEqualTo(3);
        assertThat(window.first()).isEqualTo(1);
        assertThat(window.start()).isEqualTo(-100);
        assertThat(window.admitClipStart()).isEqualTo(-1);
        assertThat(window.admitClipEnd()).isEqualTo(200);

        // Negative subpixel shifts content backward, revealing scene 4 at [199.6, 200).
        window.locate(2, 0, false, false, 0, 200, 100, -0.4f);
        assertThat(window.size()).isEqualTo(3);
        assertThat(window.first()).isEqualTo(2);
        assertThat(window.start()).isEqualTo(0);
        assertThat(window.admitClipStart()).isEqualTo(0);
        assertThat(window.admitClipEnd()).isEqualTo(201);

        // Empty viewport never admits scenes even with non-zero subpixel.
        window.locate(2, 0, false, false, 100, 100, 100, 0.4f);
        assertThat(window.size()).isZero();

        // Isolated single scene respects the 1 px subpixel clip expansion.
        window.locate(2, -100, true, false, 0, 200, 100, 0f);
        assertThat(window.size()).isZero();
        window.locate(2, -100, true, false, 0, 200, 100, 0.4f);
        assertThat(window.size()).isEqualTo(1);
        window.locate(2, 200, true, false, 0, 200, 100, 0f);
        assertThat(window.size()).isZero();
        window.locate(2, 200, true, false, 0, 200, 100, -0.4f);
        assertThat(window.size()).isEqualTo(1);

        // 7-arg locate reads host subpixelOffset() automatically via placeScene.
        plane.placeScene(2, 0, false, false, 100, 0.4f);
        window.locate(2, 0, false, false, 0, 200, 100);
        assertThat(window.size()).isEqualTo(3);
        assertThat(window.first()).isEqualTo(1);

        // Returning to rest (0f) restores exact 2-scene admission.
        plane.placeScene(2, 0, false, false, 100, 0f);
        window.locate(2, 0, false, false, 0, 200, 100);
        assertThat(window.size()).isEqualTo(2);
        assertThat(window.first()).isEqualTo(2);
    }

    @Test
    @Config(sdk = {24, 35, 36})
    public void viewArrTarget_dispatchesToRealViewOnApi35PlusAndNoOpsBelowApi35() {
        final Context context = ApplicationProvider.getApplicationContext();
        final SpyArrView view = new SpyArrView(context);
        final FrameRateController controller = FrameRateController.create(view);

        controller.onTouchDown(ThermalGovernor.Tier.NOMINAL);
        long nowNanos = 2_000_000_000L;
        controller.onFrame(ScrollState.dragging, 10, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        nowNanos += FRAME_120_HZ_NANOS;
        controller.onFrame(ScrollState.dragging, 10, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        controller.onIdle();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            assertThat(view.mRequestedRates).hasSize(2);
            assertThat(view.mRequestedRates.get(0))
                    .isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
            assertThat(Float.isNaN(view.mRequestedRates.get(1))).isTrue();
            assertThat(view.mVelocities).hasSize(2);
            assertThat(view.mVelocities.get(0)).isCloseTo(1200f, within(0.01f));
            assertThat(view.mVelocities.get(1)).isEqualTo(0f);
        } else {
            assertThat(view.mRequestedRates).isEmpty();
            assertThat(view.mVelocities).isEmpty();
        }
    }

    @Test
    @Config(sdk = 35)
    public void fixedRateTvTargetSuppressesVelocityVotesAndCachesViewConfiguration() {
        final RecordingArrTarget tvTarget = new RecordingArrTarget();
        tvTarget.mFixedRateTv = true;
        final FrameRateController controller = new FrameRateController(tvTarget);

        long nowNanos = 1_000_000_000L;
        controller.onTouchDown(ThermalGovernor.Tier.NOMINAL);
        controller.onFrame(ScrollState.dragging, 12, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        nowNanos += FRAME_120_HZ_NANOS;
        controller.onFrame(ScrollState.dragging, 12, 0f, nowNanos, ThermalGovernor.Tier.NOMINAL);
        controller.reportPassiveVelocity(1500f, ThermalGovernor.Tier.NOMINAL);
        controller.onFrame(
                ScrollState.settling,
                12,
                1440f,
                nowNanos + FRAME_120_HZ_NANOS,
                ThermalGovernor.Tier.SEVERE);
        controller.onIdle();

        assertThat(tvTarget.mVelocities).isEmpty();
        assertThat(tvTarget.mRequestedFrameRates)
                .doesNotContain(FrameRateController.FRAME_RATE_CATEGORY_HIGH);

        // ViewArrTarget caches isFixedRateTelevision, hasArrSupport, and displayRefreshRate
        // with zero per-frame getDisplay()/getResources() lookups across 120 frames, invalidating
        // cleanly on onDisplayChanged / onConfigurationChanged / onDetached.
        final android.app.Activity activity =
                org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().get();
        final CountingDisplayView countingView = new CountingDisplayView(activity);
        activity.setContentView(countingView);
        assertThat(countingView.getDisplay()).isNotNull();
        countingView.mDisplayCalls = 0;
        countingView.mResourcesCalls = 0;
        final FrameRateController.ViewArrTarget viewTarget =
                new FrameRateController.ViewArrTarget(countingView);
        final FrameRateController viewController = new FrameRateController(viewTarget);
        long t = 2_000_000_000L;
        viewController.onTouchDown(ThermalGovernor.Tier.NOMINAL);
        viewController.onFrame(ScrollState.dragging, 10, 0f, t, ThermalGovernor.Tier.MODERATE);
        t += FRAME_120_HZ_NANOS;
        viewController.onFrame(ScrollState.dragging, 10, 0f, t, ThermalGovernor.Tier.MODERATE);
        final int resourcesAfterWarmup = countingView.mResourcesCalls;
        final int displayAfterWarmup = countingView.mDisplayCalls;
        for (int i = 0; i < 120; i++) {
            t += FRAME_120_HZ_NANOS;
            viewController.onFrame(ScrollState.dragging, 10, 0f, t, ThermalGovernor.Tier.MODERATE);
        }
        assertThat(countingView.mDisplayCalls).isEqualTo(displayAfterWarmup);
        assertThat(countingView.mResourcesCalls).isEqualTo(resourcesAfterWarmup);

        final int beforeInvalidation = countingView.mDisplayCalls;
        viewController.onConfigurationChanged();
        viewTarget.displayRefreshRate();
        assertThat(countingView.mDisplayCalls).isGreaterThan(beforeInvalidation);
        viewController.onDetached();
    }

    private static final class CountingDisplayView extends View {
        int mDisplayCalls;
        int mResourcesCalls;

        CountingDisplayView(final Context context) {
            super(context);
        }

        @Override
        public Display getDisplay() {
            mDisplayCalls++;
            return super.getDisplay();
        }

        @Override
        public android.content.res.Resources getResources() {
            mResourcesCalls++;
            return super.getResources();
        }
    }

    @Test
    public void thermalGovernor_ignoresLatePushAfterDetachAndResetsSession() {
        final FakeThermalSignalSource source = new FakeThermalSignalSource();
        final ThermalGovernor governor = new ThermalGovernor(source);
        governor.attach();
        final ThermalGovernor.HeadroomObserver oldObserver = source.mObserver;
        assertThat(oldObserver).isNotNull();

        oldObserver.onHeadroomChanged(0.92f, null);
        assertThat(governor.tier()).isEqualTo(ThermalGovernor.Tier.SEVERE);

        governor.detach();
        // Polling after detach immediately samples fresh nominal headroom without waiting 10s.
        source.mHeadroom = 0.40f;
        assertThat(governor.update(0L)).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        // Late callback delivered after detach must be dropped.
        oldObserver.onHeadroomChanged(0.95f, null);
        assertThat(governor.tier()).isEqualTo(ThermalGovernor.Tier.NOMINAL);

        // Re-attach allocates new session token; old observer still ignored.
        governor.attach();
        oldObserver.onHeadroomChanged(0.95f, null);
        assertThat(governor.tier()).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        governor.detach();
    }

    private static final class SpyArrView extends View {
        final List<Float> mVelocities = new ArrayList<>();
        final List<Float> mRequestedRates = new ArrayList<>();

        SpyArrView(final Context context) {
            super(context);
        }

        @Override
        public void setFrameContentVelocity(final float pixelsPerSecond) {
            mVelocities.add(pixelsPerSecond);
        }

        @Override
        public void setRequestedFrameRate(final float frameRate) {
            mRequestedRates.add(frameRate);
        }
    }

    private static <Cell> PassiveWindow<Cell> createPassiveWindow(
            final LayoutManager<Cell> layout) {
        return new PassiveWindow<>(layout, layout.mPassive.sceneGeometry());
    }

    private static Map<Integer, Float> thresholdsMap(final float moderate, final float severe) {
        final Map<Integer, Float> map = new HashMap<>();
        map.put(ThermalGovernor.STATUS_MODERATE, moderate);
        map.put(ThermalGovernor.STATUS_SEVERE, severe);
        return Collections.unmodifiableMap(map);
    }

    private static final class RecordingArrTarget implements FrameRateController.ArrTarget {
        final List<Float> mVelocities = new ArrayList<>();
        final List<Float> mRequestedFrameRates = new ArrayList<>();
        boolean mHasArrSupport;
        boolean mFixedRateTv;
        float mSuggestedNormalHz;
        float mSuggestedHighHz;
        float mDensity = 1f;
        float[] mVelocityTableDp;
        float[] mVelocityTableFps;
        int mSuggestedFrameRateQueries;
        int mDisplayChangeInvalidations;

        @Override
        public void setFrameContentVelocity(final float pixelsPerSecond) {
            mVelocities.add(pixelsPerSecond);
        }

        @Override
        public void setRequestedFrameRate(final float frameRate) {
            mRequestedFrameRates.add(frameRate);
        }

        @Override
        public boolean hasArrSupport() {
            return mHasArrSupport;
        }

        @Override
        public boolean isFixedRateTelevision() {
            return mFixedRateTv;
        }

        @Override
        public float suggestedFrameRate(final int category) {
            mSuggestedFrameRateQueries++;
            return category == FrameRateController.DISPLAY_CATEGORY_HIGH
                    ? mSuggestedHighHz
                    : mSuggestedNormalHz;
        }

        @Override
        public float velocityForFrameRateHz(final float targetHz, final float density) {
            return FrameRateController.velocityCeilingFromMapping(
                    mVelocityTableDp, mVelocityTableFps, targetHz, density);
        }

        @Override
        public float displayDensity() {
            return mDensity;
        }

        @Override
        public void onDisplayChanged() {
            mDisplayChangeInvalidations++;
        }
    }

    private static final class FakeThermalSignalSource
            implements ThermalGovernor.ThermalSignalSource {
        float mHeadroom = Float.NaN;
        int mStatus = ThermalGovernor.STATUS_NONE;
        Map<Integer, Float> mThresholds;
        RuntimeException mThrowOnHeadroom;
        RuntimeException mThrowOnStatus;
        RuntimeException mThrowOnThresholds;

        int mHeadroomCalls;
        int mLastForecastSeconds;
        int mStatusCalls;
        int mThresholdCalls;
        int mListenerRegistrations;
        int mListenerUnregistrations;
        boolean mRegisterResult = true;
        float mSyncPushOnRegister = Float.NaN;
        ThermalGovernor.HeadroomObserver mObserver;

        @Override
        public float getThermalHeadroom(final int forecastSeconds) {
            mHeadroomCalls++;
            mLastForecastSeconds = forecastSeconds;
            if (mThrowOnHeadroom != null) {
                throw mThrowOnHeadroom;
            }
            return mHeadroom;
        }

        @Override
        public int getCurrentThermalStatus() {
            mStatusCalls++;
            if (mThrowOnStatus != null) {
                throw mThrowOnStatus;
            }
            return mStatus;
        }

        @Override
        public Map<Integer, Float> getThermalHeadroomThresholds() {
            mThresholdCalls++;
            if (mThrowOnThresholds != null) {
                throw mThrowOnThresholds;
            }
            return mThresholds;
        }

        @Override
        public boolean registerHeadroomListener(final ThermalGovernor.HeadroomObserver observer) {
            mListenerRegistrations++;
            if (!mRegisterResult) {
                return false;
            }
            mObserver = observer;
            if (!Float.isNaN(mSyncPushOnRegister)) {
                observer.onHeadroomChanged(mSyncPushOnRegister, mThresholds);
            }
            return true;
        }

        @Override
        public void unregisterHeadroomListener() {
            mListenerUnregistrations++;
            mObserver = null;
        }
    }

    private static final class FixedRowAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mRowHeight;

        FixedRowAdapter(final Context context, final int count, final int rowHeight) {
            mContext = context;
            mCount = count;
            mRowHeight = rowHeight;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(mContext);
            view.setLayoutParams(new ViewGroup.LayoutParams(mRowHeight, mRowHeight));
            return view;
        }
    }
}
