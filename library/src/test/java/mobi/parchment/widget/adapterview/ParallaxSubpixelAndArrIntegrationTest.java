// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.FRAME_120HZ_NANOS;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.VIEWPORT;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.advance120HzFrames;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.drive120HzToRest;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.host;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.layoutExact;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.triggerFling;
import static org.assertj.core.api.Assertions.assertThat;

import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import java.time.Duration;
import mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.ProbeListView;
import mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.RecordingArrTarget;
import mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.RecordingCanvas;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedExtentRows;
import mobi.parchment.widget.adapterview.SharedTestViews.FakeThermalSource;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class ParallaxSubpixelAndArrIntegrationTest {

    private final NanosecondPhysicsTestSupport mHost = new NanosecondPhysicsTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @Test
    public void
            parallaxStage_threeToFourRatio_forwardsSubpixelVelocityAndThermalSevereReducedMotion() {
        final ParallaxView stage = new ParallaxView(mHost.mActivity);
        stage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .presentation(ParallaxOptions.Presentation.STRIP)
                        .build());

        final ProbeListView background =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        final ProbeListView foreground =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);

        // 3:4 exact ratio: foreground 400 px cells, background 300 px cells.
        background.setAdapter(new FixedExtentRows(20, VIEWPORT, 300));
        foreground.setAdapter(new FixedExtentRows(20, VIEWPORT, 400));

        final RecordingArrTarget bgArr = new RecordingArrTarget();
        final FakeThermalSource thermalSource = new FakeThermalSource(0.25f);
        final ThermalGovernor governor = new ThermalGovernor(thermalSource);
        host(foreground).mFramePipeline.mTelemetry.installThermalGovernorForTest(governor);
        host(background)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(bgArr));

        stage.addView(background);
        stage.addView(foreground);
        mHost.mount(stage, VIEWPORT, VIEWPORT);

        // Drive a foreground fling at 120 Hz: verify 3:4 background sub-pixel + ARR velocity.
        triggerFling(foreground.mGestureListener, 0f, -1200f);
        long now = foreground.mGestureListener.nowNanos();
        int nonZeroBgSubpixelFrames = 0;
        boolean verifiedBgCanvasTranslate = false;
        while (foreground.mGestureListener.getState() != AdapterAnimator.State.notMoving) {
            now += FRAME_120HZ_NANOS;
            host(foreground).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            final float bgSubpixel = host(background).mFramePipeline.subpixelOffset();
            assertThat(bgSubpixel).isBetween(-0.5f, 0.5f);
            if (Math.abs(bgSubpixel) > 0.02f) {
                nonZeroBgSubpixelFrames++;
                if (!verifiedBgCanvasTranslate) {
                    final RecordingCanvas canvas = new RecordingCanvas();
                    background.draw(canvas);
                    assertThat(canvas.mTranslatedDy).contains(bgSubpixel);
                    for (int i = 0; i < background.getChildCount(); i++) {
                        assertThat(background.getChildAt(i).getTranslationY()).isZero();
                    }
                    verifiedBgCanvasTranslate = true;
                }
            }
        }
        assertThat(nonZeroBgSubpixelFrames).isGreaterThan(10);
        assertThat(verifiedBgCanvasTranslate).isTrue();
        assertThat(bgArr.mPeakVelocity).isPositive();
        assertThat(host(background).mFramePipeline.subpixelOffset()).isZero();
        assertThat(bgArr.mLastVelocity).isZero();
        assertThat(Float.isNaN(bgArr.mLastFrameRate)).isTrue();

        // Escalate thermal governor to SEVERE -> parallax degrades to reduced-motion snap cuts.
        thermalSource.mHeadroom = 0.92f;
        thermalSource.mStatus = ThermalGovernor.STATUS_SEVERE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11));
        now = foreground.mGestureListener.nowNanos();
        bgArr.reset();

        triggerFling(foreground.mGestureListener, 0f, -1200f);
        while (foreground.mGestureListener.getState() != AdapterAnimator.State.notMoving) {
            now += FRAME_120HZ_NANOS;
            host(foreground).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            assertThat(host(background).mFramePipeline.subpixelOffset()).isZero();
        }
        assertThat(host(foreground).mFramePipeline.mTelemetry.currentThermalTier())
                .isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(bgArr.mPeakVelocity).isZero();

        // Cool back to NOMINAL -> continuous sub-pixel parallax & background ARR resume.
        thermalSource.mHeadroom = 0.30f;
        thermalSource.mStatus = ThermalGovernor.STATUS_NONE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11));
        now = foreground.mGestureListener.nowNanos();
        bgArr.reset();

        triggerFling(foreground.mGestureListener, 0f, -1200f);
        int resumedBgSubpixelFrames = 0;
        while (foreground.mGestureListener.getState() != AdapterAnimator.State.notMoving) {
            now += FRAME_120HZ_NANOS;
            host(foreground).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            if (Math.abs(host(background).mFramePipeline.subpixelOffset()) > 0.02f) {
                resumedBgSubpixelFrames++;
            }
        }
        assertThat(host(foreground).mFramePipeline.mTelemetry.currentThermalTier())
                .isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(resumedBgSubpixelFrames).isGreaterThan(5);
        assertThat(bgArr.mPeakVelocity).isPositive();
    }

    @Test
    public void parallaxStage_idleCleanupOnDragReleaseStopScrollAndBoundaryClamp() {
        final ParallaxView stage = new ParallaxView(mHost.mActivity);
        stage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .presentation(ParallaxOptions.Presentation.STRIP)
                        .build());

        final ProbeListView background =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        final ProbeListView foreground =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        background.setAdapter(new FixedExtentRows(12, VIEWPORT, 150));
        foreground.setAdapter(new FixedExtentRows(12, VIEWPORT, 200));

        final RecordingArrTarget bgArr = new RecordingArrTarget();
        host(background)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(bgArr));
        stage.addView(background);
        stage.addView(foreground);
        mHost.mount(stage, VIEWPORT, VIEWPORT);

        // 1. Drag-release without snap must collapse passive background ARR velocity to 0 + idle.
        final int slop = ViewConfiguration.get(mHost.mActivity).getScaledTouchSlop();
        float y = 260f;
        long eventTime = 0L;
        final MotionEvent down =
                MotionEvent.obtain(0L, eventTime, MotionEvent.ACTION_DOWN, 150f, y, 0);
        foreground.dispatchTouchEvent(down);
        down.recycle();
        eventTime += 16L;
        y -= (slop + 12f);
        final MotionEvent move1 =
                MotionEvent.obtain(0L, eventTime, MotionEvent.ACTION_MOVE, 150f, y, 0);
        foreground.dispatchTouchEvent(move1);
        move1.recycle();
        for (int i = 0; i < 4; i++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(16));
            eventTime += 16L;
            y -= 12f;
            final MotionEvent move =
                    MotionEvent.obtain(0L, eventTime, MotionEvent.ACTION_MOVE, 150f, y, 0);
            foreground.dispatchTouchEvent(move);
            move.recycle();
        }
        assertThat(foreground.getChildAt(0).getTop()).isNegative();
        assertThat(host(foreground).currentScrollState()).isEqualTo(ScrollState.dragging);
        assertThat(bgArr.mLastVelocity).isPositive();

        // Hold finger still before lifting so VelocityTracker does not fire a fling on UP.
        eventTime += 250L;
        final MotionEvent hold =
                MotionEvent.obtain(0L, eventTime, MotionEvent.ACTION_MOVE, 150f, y, 0);
        foreground.dispatchTouchEvent(hold);
        hold.recycle();
        eventTime += 16L;
        final MotionEvent up = MotionEvent.obtain(0L, eventTime, MotionEvent.ACTION_UP, 150f, y, 0);
        foreground.dispatchTouchEvent(up);
        up.recycle();
        assertThat(host(foreground).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(bgArr.mLastVelocity).isZero();
        assertThat(Float.isNaN(bgArr.mLastFrameRate)).isTrue();
        assertThat(host(background).mFramePipeline.subpixelOffset()).isZero();

        // 2. stopScroll() mid-fling immediately zeroes passive background sub-pixel and ARR.
        bgArr.reset();
        triggerFling(foreground.mGestureListener, 0f, -1200f);
        advance120HzFrames(foreground, 4);
        assertThat(host(foreground).currentScrollState()).isEqualTo(ScrollState.settling);
        assertThat(bgArr.mLastVelocity).isPositive();

        foreground.stopScroll();
        assertThat(bgArr.mLastVelocity).isZero();
        assertThat(Float.isNaN(bgArr.mLastFrameRate)).isTrue();
        assertThat(host(background).mFramePipeline.subpixelOffset()).isZero();

        // 3. Fling into end boundary stop clears passive background sub-pixel and ARR.
        foreground.scrollToPosition(11);
        layoutExact(stage, VIEWPORT, VIEWPORT);
        host(foreground).scrollForInput(60);
        bgArr.reset();
        triggerFling(foreground.mGestureListener, 0f, -2000f);
        drive120HzToRest(foreground);
        assertThat(host(foreground).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(bgArr.mLastVelocity).isZero();
        assertThat(Float.isNaN(bgArr.mLastFrameRate)).isTrue();
        assertThat(host(background).mFramePipeline.subpixelOffset()).isZero();
    }

    @Test
    public void parallaxStage_circularSeamWrap_reportsShortVelocityWithoutFullCycleSpike() {
        final ParallaxView stage = new ParallaxView(mHost.mActivity);
        stage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .presentation(ParallaxOptions.Presentation.STRIP)
                        .seam(ParallaxOptions.Seam.WRAP)
                        .build());

        final ProbeListView background =
                ProbeListView.createCircular(mHost.mActivity, true, false, SnapPosition.onScreen);
        final ProbeListView foreground =
                ProbeListView.createCircular(mHost.mActivity, true, false, SnapPosition.onScreen);
        // 4 scenes of 300 px each -> 1200 px full background cycle.
        background.setAdapter(new FixedExtentRows(4, VIEWPORT, 300));
        foreground.setAdapter(new FixedExtentRows(4, VIEWPORT, 300));

        final RecordingArrTarget bgArr = new RecordingArrTarget();
        host(background)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(bgArr));
        stage.addView(background);
        stage.addView(foreground);
        mHost.mount(stage, VIEWPORT, VIEWPORT);

        // Start near the wrap seam (scene 3) and fling across scene 3 -> scene 0.
        foreground.scrollToPosition(3);
        layoutExact(stage, VIEWPORT, VIEWPORT);
        bgArr.reset();
        triggerFling(foreground.mGestureListener, 0f, -2000f);

        long now = foreground.mGestureListener.nowNanos();
        boolean sawScene3 = false;
        boolean crossedToScene0 = false;
        for (int frame = 0;
                frame < 80
                        && foreground.mGestureListener.getState()
                                != AdapterAnimator.State.notMoving;
                frame++) {
            now += FRAME_120HZ_NANOS;
            host(foreground).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            final int first = foreground.getFirstVisiblePosition();
            if (first == 3) sawScene3 = true;
            else if (sawScene3 && first == 0) crossedToScene0 = true;
        }
        assertThat(sawScene3).isTrue();
        assertThat(crossedToScene0).isTrue();
        // Full-cycle wrap bug would spike > 100,000 px/s; shortest signed shift stays ~<= 2,500.
        assertThat(bgArr.mPeakVelocity).isPositive().isLessThan(4_000f);
    }

    @Test
    public void passiveParallax_preservesClipToPaddingAndAdmitsDetachesEdgeCellOnSubpixel() {
        final ParallaxView stage = new ParallaxView(mHost.mActivity);
        final ProbeListView background =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        final ProbeListView foreground =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        // Padded viewport height is 300 - 20 - 20 = 260 px, matching cell 0 exactly.
        background.setPadding(0, 20, 0, 20);
        background.setClipToPadding(true);
        background.setAdapter(new FixedExtentRows(10, VIEWPORT, 260));
        foreground.setAdapter(new FixedExtentRows(10, VIEWPORT, 300));
        stage.addView(background);
        stage.addView(foreground);
        mHost.mount(stage, VIEWPORT, VIEWPORT);

        // At rest (0f subpixel), only cell 0 is admitted and attached.
        assertThat(background.getChildCount()).isEqualTo(1);

        // Negative sub-pixel (-0.35f) reveals trailing 1 px edge -> cell 1 is bound and attached.
        host(background).placeScene(0, 0, false, false, 0, -0.35f);
        assertThat(background.getChildCount()).isEqualTo(2);

        final RecordingCanvas canvas = new RecordingCanvas();
        background.draw(canvas);
        // Untranslated padding clip rect (0, 20, 300, 280) is applied BEFORE child sub-pixel shift.
        assertThat(canvas.mClipRects).contains(new Rect(0, 20, VIEWPORT, VIEWPORT - 20));
        assertThat(canvas.mFirstClipIndex).isGreaterThanOrEqualTo(0);
        assertThat(canvas.mFirstSubpixelTranslateIndex).isGreaterThan(canvas.mFirstClipIndex);
        assertThat(canvas.mTranslatedDy).contains(-0.35f);

        // Returning to 0f detaches the 1-px edge-admitted cell cleanly.
        host(background).placeScene(0, 0, false, false, 0, 0f);
        assertThat(background.getChildCount()).isEqualTo(1);
    }
}
