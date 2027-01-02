// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import android.graphics.Color;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class TouchPredictionVsyncTimelinesTest extends TouchPredictionTestSupport {

    @Test
    public void stationaryHoldStaleTimestampsAndMicroReversal_decayCleanlyAndRejectOverflow() {
        // 1. Hardware-suppressed stationary hold: 1 follow-up VSYNC clears prediction to 0f and
        // stops scheduling further VSYNC frames!
        final ProbeListView list = ProbeListView.create(mActivity, true, false);
        list.setAdapter(new FixedRows(30, VIEWPORT, CELL_SIZE));
        list.setTouchPredictionEnabled(true);
        mount(list, VIEWPORT, VIEWPORT);

        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isLessThan(-5f);
        assertThat(host(list).mVsyncScheduler.isScheduled()).isTrue();
        final long lastSampleNanos =
                host(list)
                        .mTouchCoordinator
                        .touchPredictionControllerForTest()
                        .lastSampleTimeNanos();
        final int framesAfterDrag = list.mAnimationFramesRun;
        list.mInvalidates = 0;

        // Follow-up VSYNC 16.67 ms later with ZERO new touch events: detects staleness (> 12 ms),
        // zeroes prediction, invalidates once, and stops scheduling!
        final long followUpFrameNanos = lastSampleNanos + FRAME_60HZ_NANOS;
        host(list)
                .mVsyncScheduler
                .dispatchFrameForTest(
                        followUpFrameNanos + 10_000_000L,
                        followUpFrameNanos,
                        followUpFrameNanos + 6_000_000L);
        assertThat(list.mAnimationFramesRun).isEqualTo(framesAfterDrag + 1);
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        assertThat(list.mInvalidates).isPositive();
        assertThat(host(list).mVsyncScheduler.isScheduled()).isFalse();
        endDragCancel(list);

        // 2. Continuous 240 Hz zero-delta hold stream (every 4 ms, coord unchanged): clears once
        // > 12 ms has elapsed since last non-zero movement!
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isLessThan(-5f);
        long tMs =
                host(list)
                                .mTouchCoordinator
                                .touchPredictionControllerForTest()
                                .lastSampleTimeNanos()
                        / 1_000_000L;
        final float holdY =
                host(list).mTouchCoordinator.touchPredictionControllerForTest().lastCoordPx();
        final long downMs = tMs - 40L;
        // 4 ms, 8 ms, 12 ms zero-delta packets are still <= 12 ms; 16 ms packet exceeds 12 ms!
        for (int i = 1; i <= 3; i++) {
            dispatchPointer(list, downMs, tMs + i * 4L, MotionEvent.ACTION_MOVE, 150f, holdY);
        }
        assertThat(list.getVisualDragPredictionOffsetPx()).isNegative();
        dispatchPointer(list, downMs, tMs + 16L, MotionEvent.ACTION_MOVE, 150f, holdY);
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        endDragCancel(list);

        // 3. Sub-pixel micro-reversal (+0.5f opposite to negative prediction) clears immediately on
        // ACTION_MOVE!
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isLessThan(-5f);
        tMs =
                host(list)
                                .mTouchCoordinator
                                .touchPredictionControllerForTest()
                                .lastSampleTimeNanos()
                        / 1_000_000L;
        final float curY =
                host(list).mTouchCoordinator.touchPredictionControllerForTest().lastCoordPx();
        list.mInvalidates = 0;
        dispatchPointer(list, tMs - 40L, tMs + 4L, MotionEvent.ACTION_MOVE, 150f, curY + 0.5f);
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        assertThat(list.mInvalidates).isPositive();
        endDragCancel(list);

        // 4. Direct unit proof: stale 200 ms presentation gap and signed-overflow timestamps return
        // strictly 0f (NEVER clamped to 12 ms!).
        final TouchPredictionController controller = new TouchPredictionController(mActivity);
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(16);
        long uMs = 5_000L;
        float uY = 500f;
        recordSingle(controller, predictor, uMs, MotionEvent.ACTION_DOWN, uY, true);
        for (int i = 0; i < 10; i++) {
            uMs += PACKET_240HZ_MS;
            uY -= 6f;
            recordSingle(controller, predictor, uMs, MotionEvent.ACTION_MOVE, uY, true);
        }
        final long lastMoveNanos = controller.lastSampleTimeNanos();
        // Fresh -> non-zero
        assertThat(
                        controller.computePredictionOffset(
                                lastMoveNanos,
                                lastMoveNanos + 10_000_000L,
                                FRAME_60HZ_NANOS,
                                1f,
                                predictor,
                                500,
                                predictor.confirmedDirection()))
                .isNegative();
        // Stale 200 ms presentation gap -> strictly 0f
        assertThat(
                        controller.computePredictionOffset(
                                lastMoveNanos,
                                lastMoveNanos + 200_000_000L,
                                FRAME_60HZ_NANOS,
                                1f,
                                predictor,
                                500,
                                predictor.confirmedDirection()))
                .isZero();
        // Stale frameTimeNanos (20 ms past last movement) -> strictly 0f
        assertThat(
                        controller.computePredictionOffset(
                                lastMoveNanos + 20_000_000L,
                                lastMoveNanos + 30_000_000L,
                                FRAME_60HZ_NANOS,
                                1f,
                                predictor,
                                500,
                                predictor.confirmedDirection()))
                .isZero();
        // Retrograde / signed overflow timestamp -> strictly 0f
        assertThat(
                        controller.computePredictionOffset(
                                Long.MIN_VALUE,
                                Long.MAX_VALUE,
                                FRAME_60HZ_NANOS,
                                1f,
                                predictor,
                                500,
                                predictor.confirmedDirection()))
                .isZero();
    }

    @Test
    public void
            hardwareVsyncTimelines_handlePostVsyncTouchTripleBufferingTrailingHoldAndRetrograde() {
        final TouchPredictionController controller = new TouchPredictionController(mActivity);
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(16);
        long tMs = 10_000L;
        float y = 800f;
        recordSingle(controller, predictor, tMs, MotionEvent.ACTION_DOWN, y, true);
        for (int i = 0; i < 16; i++) {
            tMs += PACKET_240HZ_MS;
            y -= 6f; // steady -1500 px/s
            recordSingle(controller, predictor, tMs, MotionEvent.ACTION_MOVE, y, true);
        }
        final long lastMoveNanos = controller.lastSampleTimeNanos();

        // (a) Post-VSYNC unbuffered touch (touch arrived 2 ms AFTER T_vsync): must produce full
        // non-zero prediction rather than collapsing to 0f!
        final long postVsyncFrameNanos = lastMoveNanos - 2_000_000L;
        final float postVsyncPred =
                controller.computePredictionOffset(
                        postVsyncFrameNanos,
                        postVsyncFrameNanos + FRAME_60HZ_NANOS,
                        FRAME_60HZ_NANOS,
                        1.0f,
                        predictor,
                        500,
                        predictor.confirmedDirection());
        assertThat(postVsyncPred).isCloseTo(-18.0f, within(1.0f));

        // (b) Normal 60 Hz triple-buffered FrameTimeline (touch 8 ms before VSYNC, presentation
        // +33.33 ms past VSYNC => rawDt = 41.33 ms): caps cleanly to -12 ms (NOT 0f!).
        final long triple60Frame = lastMoveNanos + 8_000_000L;
        final float triple60Pred =
                controller.computePredictionOffset(
                        triple60Frame,
                        triple60Frame + 2L * FRAME_60HZ_NANOS,
                        FRAME_60HZ_NANOS,
                        1.0f,
                        predictor,
                        500,
                        predictor.confirmedDirection());
        assertThat(triple60Pred).isCloseTo(-18.0f, within(1.0f));

        // (c) Normal 120 Hz 3-frame pipeline (touch 8 ms before VSYNC, presentation +25 ms past
        // VSYNC => rawDt = 33 ms): caps cleanly to -1.25 * 8.333 ms = -10.42 ms (NOT 0f!).
        final long pipe120Frame = lastMoveNanos + 8_000_000L;
        final float pipe120Pred =
                controller.computePredictionOffset(
                        pipe120Frame,
                        pipe120Frame + 3L * FRAME_120HZ_NANOS,
                        FRAME_120HZ_NANOS,
                        1.0f,
                        predictor,
                        500,
                        predictor.confirmedDirection());
        assertThat(pipe120Pred).isCloseTo(-15.625f, within(1.0f));

        // (e) Retrograde / epoch-mismatched frameTimeNanos (> 1 frame behind touch or
        // Long.MIN_VALUE)
        // must still return strictly 0f!
        assertThat(
                        controller.computePredictionOffset(
                                lastMoveNanos - 2L * FRAME_60HZ_NANOS,
                                lastMoveNanos + 10_000_000L,
                                FRAME_60HZ_NANOS,
                                1.0f,
                                predictor,
                                500,
                                predictor.confirmedDirection()))
                .isZero();
        assertThat(
                        controller.computePredictionOffset(
                                Long.MIN_VALUE,
                                lastMoveNanos + 10_000_000L,
                                FRAME_60HZ_NANOS,
                                1.0f,
                                predictor,
                                500,
                                predictor.confirmedDirection()))
                .isZero();

        // (d) Trailing zero-delta hold where mLastSampleTimeNanos - mLastMovementTimeNanos > 12 ms
        // even though frameTimeNanos lags slightly (only +10 ms past lastMoveNanos): strictly 0f!
        for (int i = 1; i <= 4; i++) {
            recordSingle(
                    controller,
                    predictor,
                    tMs + i * PACKET_240HZ_MS,
                    MotionEvent.ACTION_MOVE,
                    y,
                    true);
        }
        assertThat(controller.lastSampleTimeNanos() - lastMoveNanos).isEqualTo(16_000_000L);
        assertThat(
                        controller.computePredictionOffset(
                                lastMoveNanos + 10_000_000L,
                                controller.lastSampleTimeNanos() + 10_000_000L,
                                FRAME_60HZ_NANOS,
                                1.0f,
                                predictor,
                                500,
                                predictor.confirmedDirection()))
                .isZero();
    }

    @Test
    public void
            singlePredictionPassPerVsync_andFreshViewPagerGestureStagesGuardCellsOnFirstFrame() {
        // 1. Stylus MotionPredictor.predict() is invoked STRICTLY ONCE per drag VSYNC (never
        // duplicated before & after layOutCells).
        final ProbeListView stylusList = ProbeListView.create(mActivity, true, false);
        stylusList.setAdapter(new FixedRows(30, VIEWPORT, CELL_SIZE));
        stylusList.setTouchPredictionEnabled(true);
        mount(stylusList, VIEWPORT, VIEWPORT);
        final RecordingStylusBridge bridge = new RecordingStylusBridge();
        host(stylusList)
                .mTouchCoordinator
                .touchPredictionControllerForTest()
                .setStylusPredictorForTest(bridge);

        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        final long downMs = SystemClock.uptimeMillis() + 50L;
        long tMs = downMs;
        float y = 280f;
        final MotionEvent sDown =
                obtainTypedPointer(
                        downMs,
                        tMs,
                        MotionEvent.ACTION_DOWN,
                        150f,
                        y,
                        MotionEvent.TOOL_TYPE_STYLUS);
        try {
            stylusList.dispatchTouchEvent(sDown);
        } finally {
            sDown.recycle();
        }
        tMs += PACKET_240HZ_MS;
        y -= (slop + 6f);
        final MotionEvent sMove0 =
                obtainTypedPointer(
                        downMs,
                        tMs,
                        MotionEvent.ACTION_MOVE,
                        150f,
                        y,
                        MotionEvent.TOOL_TYPE_STYLUS);
        try {
            stylusList.dispatchTouchEvent(sMove0);
        } finally {
            sMove0.recycle();
        }
        for (int i = 0; i < 6; i++) {
            tMs += PACKET_240HZ_MS;
            y -= 6f;
            final MotionEvent sMove =
                    obtainTypedPointer(
                            downMs,
                            tMs,
                            MotionEvent.ACTION_MOVE,
                            150f,
                            y,
                            MotionEvent.TOOL_TYPE_STYLUS);
            try {
                stylusList.dispatchTouchEvent(sMove);
            } finally {
                sMove.recycle();
            }
        }
        bridge.mNextPredictedY = y - 14f;
        bridge.mPredictCount = 0;
        final long frameNanos = tMs * 1_000_000L;
        host(stylusList)
                .mVsyncScheduler
                .dispatchFrameForTest(
                        frameNanos + 10_000_000L, frameNanos, frameNanos + 6_000_000L);
        assertThat(bridge.mPredictCount).isEqualTo(1);
        assertThat(stylusList.getVisualDragPredictionOffsetPx()).isCloseTo(-14f, within(1e-3f));
        assertThat(isMotionEventRecycled(bridge.mLastReturnedEvent)).isTrue();
        endDragCancel(stylusList);

        // 2. Fresh isViewPager gesture immediately after Gesture 1 hits the exact forward page
        // boundary (stale mAnimationDisplacement == -mViewPageDistanceForward): Frame 1 of Gesture
        // 2 MUST stage entering guard cell margins (item 3 at y=302 > 300) AND produce full
        // non-zero drag prediction!
        mRoot.removeAllViews();
        final ProbeListView pager = ProbeListView.create(mActivity, true, false, 2, true, null, 0);
        // Pitch = 198 + 2 = 200 px per page in 300 px viewport.
        pager.setAdapter(new ColoredRowsAdapter(10, VIEWPORT, 198, Color.BLUE));
        pager.setTouchPredictionEnabled(true);
        mount(pager, VIEWPORT, VIEWPORT);

        // Gesture 1: drag forward 200 px to hit exact page 1 boundary (mAnimationDisplacement =
        // -200 == -mViewPageDistanceForward), then release cleanly without fling.
        long pDown = SystemClock.uptimeMillis() + 200L;
        long pT = pDown;
        float pY = 290f;
        dispatchPointer(pager, pDown, pT, MotionEvent.ACTION_DOWN, 150f, pY);
        pT += PACKET_240HZ_MS;
        pY -= (slop + 20f);
        dispatchPointer(pager, pDown, pT, MotionEvent.ACTION_MOVE, 150f, pY);
        for (int i = 0; i < 9; i++) {
            pT += PACKET_240HZ_MS;
            pY -= 20f;
            dispatchPointer(pager, pDown, pT, MotionEvent.ACTION_MOVE, 150f, pY);
        }
        final long p1Frame = pT * 1_000_000L;
        host(pager)
                .mVsyncScheduler
                .dispatchFrameForTest(p1Frame + 10_000_000L, p1Frame, p1Frame + 6_000_000L);
        assertThat(pager.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(pager.sceneLayout().getViewForPosition(1).getTop()).isZero();
        // Stale Gesture 1 headroom at page boundary is strictly 0!
        assertThat(pager.sceneLayout().getRemainingDragHeadroomPx(-1)).isZero();
        endDragWithStationaryUp(pager, true);
        assertThat(pager.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(pager.sceneLayout().getViewForPosition(1).getTop()).isZero();
        assertThat(pager.sceneLayout().getRemainingDragHeadroomPx(-1)).isZero();

        // Gesture 2 (new animationId!): drag forward -98 px in ONE coalesced VSYNC so scroll lands
        // at 298 px (item 1=[-98, 100], item 2=[102, 300], guard item 3=[302, 500] strictly > 300)
        // with 102 px fresh page headroom -> Frame 1 MUST materialize guard item 3 AND predict!
        pDown = pT + 300L;
        pT = pDown;
        pY = 290f;
        dispatchPointer(pager, pDown, pT, MotionEvent.ACTION_DOWN, 150f, pY);
        pT += PACKET_240HZ_MS;
        pY -= (slop + 18f);
        dispatchPointer(pager, pDown, pT, MotionEvent.ACTION_MOVE, 150f, pY);
        for (int i = 0; i < 4; i++) {
            pT += PACKET_240HZ_MS;
            pY -= 20f;
            dispatchPointer(pager, pDown, pT, MotionEvent.ACTION_MOVE, 150f, pY);
        }
        final long p2Frame = pT * 1_000_000L;
        host(pager)
                .mVsyncScheduler
                .dispatchFrameForTest(p2Frame + 10_000_000L, p2Frame, p2Frame + 6_000_000L);
        assertThat(pager.sceneLayout().getViewForPosition(1).getTop()).isEqualTo(-98);
        assertThat(pager.sceneLayout().getViewForPosition(2).getBottom()).isEqualTo(300);
        assertThat(pager.getVisualDragPredictionOffsetPx()).isLessThan(-10f);
        final View guardItem3 = pager.sceneLayout().getViewForPosition(3);
        assertThat(guardItem3).isNotNull();
        assertThat(guardItem3.getTop()).isEqualTo(302);
        assertThat(pager.getLastVisiblePosition()).isEqualTo(2);
        endDragCancel(pager);
    }
}
