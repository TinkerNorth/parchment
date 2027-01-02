// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import android.content.pm.ApplicationInfo;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Adapter;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.SharedTestAdapters.AspectRatioRows;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class TouchPredictionTest extends TouchPredictionTestSupport {

    @Test
    public void ringBufferAnd240HzCoalescing_batchesIntoSingleVsyncAndFlushesZeroDroppedPixels() {
        // 1. Ring buffer wraps past CAPACITY (32) cleanly, ignoring non-monotonic & NaN samples.
        final TouchPredictionController controller = new TouchPredictionController(mActivity);
        final ScrollTrajectoryPredictor unitPredictor = new ScrollTrajectoryPredictor(16);
        long tMs = 1_000L;
        float coord = 500f;
        final MotionEvent down0 =
                MotionEvent.obtain(tMs, tMs, MotionEvent.ACTION_DOWN, 50f, coord, 0);
        try {
            controller.recordMotionEvent(down0, true, unitPredictor);
        } finally {
            down0.recycle();
        }
        assertThat(controller.sampleCount()).isEqualTo(1);

        // Push 40 advancing 240 Hz samples (wrapping CAPACITY = 32) plus duplicate & NaN guards.
        for (int i = 1; i <= 40; i++) {
            tMs += PACKET_240HZ_MS;
            coord -= 4f;
            final MotionEvent move =
                    MotionEvent.obtain(1_000L, tMs, MotionEvent.ACTION_MOVE, 50f, coord, 0);
            try {
                controller.recordMotionEvent(move, true, unitPredictor);
            } finally {
                move.recycle();
            }
        }
        assertThat(controller.sampleCount()).isEqualTo(TouchPredictionController.CAPACITY);
        assertThat(controller.lastCoordPx()).isEqualTo(coord);
        assertThat(controller.lastRawDeltaPx()).isEqualTo(-4f);
        assertThat(controller.sampleCoordPxAt(0)).isEqualTo(500f - 9 * 4f);
        assertThat(controller.sampleCoordPxAt(TouchPredictionController.CAPACITY - 1))
                .isEqualTo(coord);
        assertThat(controller.sampleTimeNanosAt(0))
                .isEqualTo((1_000L + 9L * PACKET_240HZ_MS) * 1_000_000L);
        assertThat(controller.sampleTimeNanosAt(TouchPredictionController.CAPACITY - 1))
                .isEqualTo(tMs * 1_000_000L);
        // Non-monotonic timestamp and NaN coordinate are safely ignored.
        final MotionEvent stale =
                MotionEvent.obtain(1_000L, tMs - 10L, MotionEvent.ACTION_MOVE, 50f, coord - 20f, 0);
        final MotionEvent nanMove =
                MotionEvent.obtain(1_000L, tMs + 4L, MotionEvent.ACTION_MOVE, 50f, Float.NaN, 0);
        try {
            controller.recordMotionEvent(stale, true, unitPredictor);
            controller.recordMotionEvent(nanMove, true, unitPredictor);
        } finally {
            stale.recycle();
            nanMove.recycle();
        }
        assertThat(controller.lastCoordPx()).isEqualTo(coord);
        assertThat(controller.lastSampleTimeNanos()).isEqualTo(tMs * 1_000_000L);
        assertThat(unitPredictor.dragVelocityPxPerSec()).isCloseTo(-1000.0, within(60.0));

        // 2. End-to-end 240 Hz multi-packet coalescing into ONE VSYNC layout pass + zero dropped
        // pixels on ACTION_UP and ACTION_CANCEL, and zero extra binds vs synchronous drag.
        final ProbeListView syncList = ProbeListView.create(mActivity, true, false);
        final FixedRows syncAdapter = new FixedRows(40, VIEWPORT, CELL_SIZE);
        syncList.setAdapter(syncAdapter);
        mount(syncList, VIEWPORT, VIEWPORT);
        assertThat(syncList.isTouchPredictionEnabled()).isFalse();
        assertThat(syncList.getVisualDragPredictionOffsetPx()).isZero();

        final ProbeListView predList = ProbeListView.create(mActivity, true, false);
        final FixedRows predAdapter = new FixedRows(40, VIEWPORT, CELL_SIZE);
        predList.setAdapter(predAdapter);
        predList.setTouchPredictionEnabled(true);
        assertThat(predList.isTouchPredictionEnabled()).isTrue();
        mount(predList, VIEWPORT, VIEWPORT);

        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        final RecordingScrollListener syncScroll = new RecordingScrollListener();
        final RecordingScrollListener predScroll = new RecordingScrollListener();
        syncList.setOnScrollListener(syncScroll);
        predList.setOnScrollListener(predScroll);

        syncList.resetCounts();
        predList.resetCounts();
        syncAdapter.resetBindCount();
        predAdapter.resetBindCount();

        long downTime = SystemClock.uptimeMillis();
        long eventTime = downTime;
        float y = 280f;
        dispatchPointer(syncList, downTime, eventTime, MotionEvent.ACTION_DOWN, 150f, y);
        dispatchPointer(predList, downTime, eventTime, MotionEvent.ACTION_DOWN, 150f, y);

        // Cross slop with first batched 240 Hz MotionEvent (3 historical + 1 current sample).
        final MotionEvent batched =
                MotionEvent.obtain(
                        downTime, eventTime + 4L, MotionEvent.ACTION_MOVE, 150f, y - 4f, 0);
        batched.addBatch(eventTime + 8L, 150f, y - 8f, 1f, 1f, 0);
        batched.addBatch(eventTime + 12L, 150f, y - 12f, 1f, 1f, 0);
        y -= (slop + 16f);
        eventTime += 16L;
        batched.addBatch(eventTime, 150f, y, 1f, 1f, 0);
        try {
            syncList.dispatchTouchEvent(batched);
            predList.dispatchTouchEvent(batched);
        } finally {
            batched.recycle();
        }
        // Send three more unbuffered 240 Hz ACTION_MOVE packets BEFORE any VSYNC fires.
        for (int i = 0; i < 3; i++) {
            eventTime += PACKET_240HZ_MS;
            y -= 6f;
            dispatchPointer(syncList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
            dispatchPointer(predList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
        }

        // Before VSYNC: synchronous list already laid out every move; coalesced list laid out 0!
        assertThat(predList.mAnimationFramesRun).isZero();
        assertThat(predScroll.mDisplacements).isEmpty();
        assertThat(syncScroll.mDisplacements).hasSize(4);

        // Dispatch ONE VSYNC frame at t + 8 ms presentation horizon.
        final long frameTimeNanos = eventTime * 1_000_000L;
        final long presentationNanos = frameTimeNanos + 8_000_000L;
        host(predList)
                .mVsyncScheduler
                .dispatchFrameForTest(
                        presentationNanos, frameTimeNanos, frameTimeNanos + 6_000_000L);

        assertThat(predList.mAnimationFramesRun).isEqualTo(1);
        assertThat(predScroll.mDisplacements).hasSize(1);
        assertThat(sum(predScroll.mDisplacements)).isEqualTo(sum(syncScroll.mDisplacements));
        assertThat(predList.getVisualDragPredictionOffsetPx()).isNegative();
        assertThat(predAdapter.bindCount()).isEqualTo(syncAdapter.bindCount());

        // Accumulate two more unbuffered 240 Hz moves BEFORE VSYNC, then lift with ACTION_UP.
        for (int i = 0; i < 2; i++) {
            eventTime += PACKET_240HZ_MS;
            y -= 8f;
            dispatchPointer(syncList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
            dispatchPointer(predList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
        }
        final int framesBeforeUp = predList.mAnimationFramesRun;
        // Hold briefly before ACTION_UP so fling velocity doesn't run past the drag endpoint.
        eventTime += 250L;
        dispatchPointer(syncList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
        dispatchPointer(predList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
        eventTime += 4L;
        dispatchPointer(syncList, downTime, eventTime, MotionEvent.ACTION_UP, 150f, y);
        dispatchPointer(predList, downTime, eventTime, MotionEvent.ACTION_UP, 150f, y);

        assertThat(predList.mAnimationFramesRun).isEqualTo(framesBeforeUp);
        assertThat(sum(predScroll.mDisplacements)).isEqualTo(sum(syncScroll.mDisplacements));
        assertThat(predList.getVisualDragPredictionOffsetPx()).isZero();
        assertThat(predList.getScrollOffsetPixels()).isEqualTo(syncList.getScrollOffsetPixels());
        assertThat(predAdapter.bindCount()).isEqualTo(syncAdapter.bindCount());

        // Verify ACTION_CANCEL also flushes coalesced drag with zero dropped pixels and zeroes
        // prediction immediately.
        downTime = eventTime + 20L;
        eventTime = downTime;
        y = 280f;
        dispatchPointer(syncList, downTime, eventTime, MotionEvent.ACTION_DOWN, 150f, y);
        dispatchPointer(predList, downTime, eventTime, MotionEvent.ACTION_DOWN, 150f, y);
        eventTime += PACKET_240HZ_MS;
        y -= (slop + 12f);
        dispatchPointer(syncList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
        dispatchPointer(predList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
        eventTime += PACKET_240HZ_MS;
        y -= 10f;
        dispatchPointer(syncList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
        dispatchPointer(predList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
        eventTime += PACKET_240HZ_MS;
        dispatchPointer(syncList, downTime, eventTime, MotionEvent.ACTION_CANCEL, 150f, y);
        dispatchPointer(predList, downTime, eventTime, MotionEvent.ACTION_CANCEL, 150f, y);

        assertThat(sum(predScroll.mDisplacements)).isEqualTo(sum(syncScroll.mDisplacements));
        assertThat(predList.getVisualDragPredictionOffsetPx()).isZero();
        assertThat(predList.getScrollOffsetPixels()).isEqualTo(syncList.getScrollOffsetPixels());
    }

    @Test
    public void velocityGateSmoothstepAndHorizonCap_matchExactFormulaAcrossRefreshRates() {
        // Direct smoothstep gate formula invariants.
        assertThat(TouchPredictionController.velocityGateGain(0.0)).isZero();
        assertThat(TouchPredictionController.velocityGateGain(150.0)).isZero();
        assertThat(TouchPredictionController.velocityGateGain(300.0)).isCloseTo(0.5, within(1e-9));
        assertThat(TouchPredictionController.velocityGateGain(450.0)).isCloseTo(1.0, within(1e-9));
        assertThat(TouchPredictionController.velocityGateGain(1200.0)).isCloseTo(1.0, within(1e-9));
        assertThat(TouchPredictionController.velocityGateGain(Double.NaN)).isZero();

        // Horizon cap invariants across 60/90/120/240 Hz and fallback.
        assertThat(TouchPredictionController.computeMaxHorizonNanos(FRAME_60HZ_NANOS))
                .isEqualTo(12_000_000L);
        assertThat(TouchPredictionController.computeMaxHorizonNanos(FRAME_90HZ_NANOS))
                .isEqualTo(12_000_000L);
        assertThat(TouchPredictionController.computeMaxHorizonNanos(FRAME_120HZ_NANOS))
                .isEqualTo(Math.round(1.25 * FRAME_120HZ_NANOS));
        assertThat(TouchPredictionController.computeMaxHorizonNanos(FRAME_240HZ_NANOS))
                .isEqualTo(Math.round(1.25 * FRAME_240HZ_NANOS));
        assertThat(TouchPredictionController.computeMaxHorizonNanos(0L)).isEqualTo(12_000_000L);
        assertThat(TouchPredictionController.computeMaxHorizonNanos(-1L)).isEqualTo(12_000_000L);

        // Drive steady constant velocity through TouchPredictionController and test each velocity
        // tier at density = 2.0f (so 150 dp/s = 300 px/s, 300 dp/s = 600 px/s, 450 dp/s = 900
        // px/s).
        final float density = 2.0f;
        final long dtNanos = 10_000_000L; // 10 ms (< 12 ms cap at 60 Hz)

        // <= 150 dp/s (290 px/s = 145 dp/s at density 2) -> strictly 0f
        assertThat(predictConstantVelocity(-290.0, density, FRAME_60HZ_NANOS, dtNanos)).isZero();
        // 300 dp/s (600 px/s) -> exact 0.5 gain => -600 * 0.010 * 0.5 = -3.0 px
        assertThat(predictConstantVelocity(-600.0, density, FRAME_60HZ_NANOS, dtNanos))
                .isCloseTo(-3.0f, within(0.15f));
        // >= 450 dp/s (1200 px/s) -> 1.0 gain => -1200 * 0.010 * 1.0 = -12.0 px
        assertThat(predictConstantVelocity(-1200.0, density, FRAME_60HZ_NANOS, dtNanos))
                .isCloseTo(-12.0f, within(0.3f));

        // 25 ms target horizon at 60 Hz MUST cap to 12 ms: -1200 * 0.012 = -14.4 px (NOT -30 px).
        assertThat(predictConstantVelocity(-1200.0, density, FRAME_60HZ_NANOS, 25_000_000L))
                .isCloseTo(-14.4f, within(0.4f));

        // 25 ms target horizon at 240 Hz MUST cap to 1.25 * 4.167 ms = 5.208 ms: -1200 * 0.005208
        // = -6.25 px.
        assertThat(predictConstantVelocity(-1200.0, density, FRAME_240HZ_NANOS, 25_000_000L))
                .isCloseTo(-6.25f, within(0.3f));

        // Retrograde presentation timestamp <= last sample -> strictly +0.0f.
        final float retro =
                predictConstantVelocity(-1200.0, density, FRAME_60HZ_NANOS, -5_000_000L);
        assertThat(Float.floatToRawIntBits(retro)).isEqualTo(Float.floatToRawIntBits(0f));
    }

    @Test
    public void decelerationBrakingAndInstantReversalZeroing_preventOvershootAndSnapBelowTwoDp() {
        final TouchPredictionController controller = new TouchPredictionController(mActivity);
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(16);

        // Mildly decelerating negative drag: braked prediction stays strictly below linear v * dt.
        long tMs = 1_000L;
        float coord = 800f;
        recordSingle(controller, predictor, tMs, MotionEvent.ACTION_DOWN, coord, true);
        final float[] mildDecelDeltas = {-8f, -8f, -7.5f, -6.8f, -6.0f, -5.2f, -4.5f, -3.8f};
        for (final float delta : mildDecelDeltas) {
            tMs += PACKET_240HZ_MS;
            coord += delta;
            recordSingle(controller, predictor, tMs, MotionEvent.ACTION_MOVE, coord, true);
        }
        final double v = predictor.dragVelocityPxPerSec();
        final double a = predictor.dragAccelerationPxPerSecSq();
        assertThat(v).isNegative();
        assertThat(a).isPositive(); // decelerating (opposes negative velocity)

        final long lastNanos = controller.lastSampleTimeNanos();
        final float brakedDensity1 =
                controller.computePredictionOffset(
                        lastNanos,
                        lastNanos + 10_000_000L,
                        FRAME_60HZ_NANOS,
                        1.0f,
                        predictor,
                        500,
                        predictor.confirmedDirection());
        final double linearUnbraked = v * 0.010;
        assertThat((double) Math.abs(brakedDensity1)).isLessThan(Math.abs(linearUnbraked));
        assertThat(brakedDensity1).isNegative();

        // Strongly decelerating drag whose braked residual falls below 2 dp snaps cleanly to +0.0f.
        controller.reset();
        predictor.reset();
        tMs = 1_500L;
        coord = 800f;
        recordSingle(controller, predictor, tMs, MotionEvent.ACTION_DOWN, coord, true);
        final float[] strongDecelDeltas = {
            -9f, -8.5f, -7.5f, -6.5f, -5.5f, -4.5f, -3.5f, -2.5f, -1.8f, -1.2f, -0.8f, -0.5f, -0.3f,
            -0.2f
        };
        for (final float delta : strongDecelDeltas) {
            tMs += PACKET_240HZ_MS;
            coord += delta;
            recordSingle(controller, predictor, tMs, MotionEvent.ACTION_MOVE, coord, true);
        }
        assertThat(predictor.dragVelocityPxPerSec()).isNegative();
        assertThat(predictor.dragAccelerationPxPerSecSq()).isPositive();
        final float snappedBelowTwoDp =
                controller.computePredictionOffset(
                        controller.lastSampleTimeNanos(),
                        controller.lastSampleTimeNanos() + 10_000_000L,
                        FRAME_60HZ_NANOS,
                        1.0f,
                        predictor,
                        500,
                        predictor.confirmedDirection());
        assertThat(Float.floatToRawIntBits(snappedBelowTwoDp))
                .as(
                        "v=%s, a=%s, offset=%s",
                        predictor.dragVelocityPxPerSec(),
                        predictor.dragAccelerationPxPerSecSq(),
                        snappedBelowTwoDp)
                .isEqualTo(Float.floatToRawIntBits(0f));

        // Now establish steady fast negative drag, then inject ONE single opposite-sign packet.
        controller.reset();
        predictor.reset();
        tMs = 2_000L;
        coord = 800f;
        recordSingle(controller, predictor, tMs, MotionEvent.ACTION_DOWN, coord, true);
        for (int i = 0; i < 10; i++) {
            tMs += PACKET_240HZ_MS;
            coord -= 6f; // -1500 px/s
            recordSingle(controller, predictor, tMs, MotionEvent.ACTION_MOVE, coord, true);
        }
        assertThat(
                        controller.computePredictionOffset(
                                controller.lastSampleTimeNanos(),
                                controller.lastSampleTimeNanos() + 10_000_000L,
                                FRAME_60HZ_NANOS,
                                1.0f,
                                predictor,
                                500,
                                predictor.confirmedDirection()))
                .isLessThan(-10f);

        // Mismatched confirmedPhysicalDirection zeroes immediately.
        assertThat(
                        controller.computePredictionOffset(
                                controller.lastSampleTimeNanos(),
                                controller.lastSampleTimeNanos() + 10_000_000L,
                                FRAME_60HZ_NANOS,
                                1.0f,
                                predictor,
                                500,
                                +1))
                .isZero();

        // Single 1 px reversal packet immediately zeroes prediction even before hysteresis flips!
        tMs += PACKET_240HZ_MS;
        coord += 1f;
        recordSingle(controller, predictor, tMs, MotionEvent.ACTION_MOVE, coord, true);
        assertThat(predictor.shouldCancelOnReversal()).isFalse();
        assertThat(
                        controller.computePredictionOffset(
                                controller.lastSampleTimeNanos(),
                                controller.lastSampleTimeNanos() + 10_000_000L,
                                FRAME_60HZ_NANOS,
                                1.0f,
                                predictor,
                                500,
                                predictor.confirmedDirection()))
                .isZero();

        // Second opposite packet triggers shouldCancelOnReversal() -> still strictly 0f.
        tMs += PACKET_240HZ_MS;
        coord += 2f;
        recordSingle(controller, predictor, tMs, MotionEvent.ACTION_MOVE, coord, true);
        assertThat(predictor.shouldCancelOnReversal()).isTrue();
        assertThat(
                        controller.computePredictionOffset(
                                controller.lastSampleTimeNanos(),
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
            finiteContentHeadroomClamping_clampsAtBoundariesAcrossAllLayoutsRtlReverseCircular() {
        // 1. Vertical finite ListView: start edge, near start, middle, near end, end edge.
        final ProbeListView vList = ProbeListView.create(mActivity, true, false);
        vList.setAdapter(new FixedRows(10, VIEWPORT, CELL_SIZE));
        vList.setTouchPredictionEnabled(true);
        mount(vList, VIEWPORT, VIEWPORT);
        assertThat(vList.sceneLayout().getRemainingDragHeadroomPx(+1)).isZero();
        assertThat(vList.sceneLayout().getRemainingDragHeadroomPx(-1)).isPositive();

        // Scroll to 6 px from start edge -> positive drag prediction clamps strictly to <= 6 px!
        host(vList).scrollForInput(-6);
        assertThat(vList.sceneLayout().getRemainingDragHeadroomPx(+1)).isEqualTo(6);
        // Scroll to 653 px (47 px before end edge of 1000 px list in 300 px viewport) so a -42 px
        // fast drag lands with strictly 5 px remaining headroom and clamps prediction to exact -5f!
        host(vList).scrollForInput(-647);
        assertThat(vList.sceneLayout().getRemainingDragHeadroomPx(-1)).isEqualTo(47);
        driveFastDragAndDispatchVsync(vList, true, -1, 10_000_000L);
        assertThat(vList.sceneLayout().getRemainingDragHeadroomPx(-1)).isEqualTo(5);
        assertThat(vList.getVisualDragPredictionOffsetPx()).isEqualTo(-5f);

        // At exact end boundary -> headroom = 0, prediction = 0f.
        vList.stopScroll();
        host(vList).scrollForInput(-100);
        assertThat(vList.sceneLayout().getRemainingDragHeadroomPx(-1)).isZero();
        driveFastDragAndDispatchVsync(vList, true, -1, 10_000_000L);
        assertThat(vList.getVisualDragPredictionOffsetPx()).isZero();

        // 2. Vertical reverseLayout ListView: item 0 at bottom; dragging UP at item 0 has 0
        // headroom, dragging DOWN reveals items 1..9 with positive prediction sign!
        mRoot.removeAllViews();
        final ProbeListView revList = ProbeListView.create(mActivity, true, false);
        revList.setReverseLayout(true);
        revList.setAdapter(new FixedRows(10, VIEWPORT, CELL_SIZE));
        revList.setTouchPredictionEnabled(true);
        mount(revList, VIEWPORT, VIEWPORT);
        assertThat(revList.sceneLayout().getRemainingDragHeadroomPx(-1)).isZero();
        assertThat(revList.sceneLayout().getRemainingDragHeadroomPx(+1)).isPositive();
        driveFastDragAndDispatchVsync(revList, true, +1, 10_000_000L);
        assertThat(revList.getVisualDragPredictionOffsetPx()).isPositive();
        final RecordingCanvas revCanvas = new RecordingCanvas();
        revList.draw(revCanvas);
        assertThat(revCanvas.mTranslatedDy).contains(revList.getVisualDragPredictionOffsetPx());

        // 3. Horizontal RTL ListView with logical direction: item 0 at right; dragging LEFT at
        // item 0 has 0 headroom; dragging RIGHT reveals items 1..9 with positive prediction sign!
        mRoot.removeAllViews();
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        final ProbeListView rtlList = ProbeListView.create(mActivity, false, false);
        rtlList.setUseLogicalDirection(true);
        rtlList.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rtlList.setAdapter(new FixedRows(10, CELL_SIZE, VIEWPORT));
        rtlList.setTouchPredictionEnabled(true);
        mount(rtlList, VIEWPORT, VIEWPORT);
        assertThat(rtlList.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        assertThat(rtlList.sceneLayout().getRemainingDragHeadroomPx(-1)).isZero();
        assertThat(rtlList.sceneLayout().getRemainingDragHeadroomPx(+1)).isPositive();
        driveFastDragAndDispatchVsync(rtlList, false, +1, 10_000_000L);
        assertThat(rtlList.getVisualDragPredictionOffsetPx()).isPositive();
        final RecordingCanvas rtlCanvas = new RecordingCanvas();
        rtlList.draw(rtlCanvas);
        assertThat(rtlCanvas.mTranslatedDx).contains(rtlList.getVisualDragPredictionOffsetPx());

        // 4. Circular ListView: unbounded headroom in both directions.
        mRoot.removeAllViews();
        final ProbeListView circular = ProbeListView.create(mActivity, true, true);
        circular.setAdapter(new FixedRows(6, VIEWPORT, CELL_SIZE));
        circular.setTouchPredictionEnabled(true);
        mount(circular, VIEWPORT, VIEWPORT);
        assertThat(circular.sceneLayout().getRemainingDragHeadroomPx(-1))
                .isEqualTo(Integer.MAX_VALUE);
        assertThat(circular.sceneLayout().getRemainingDragHeadroomPx(+1))
                .isEqualTo(Integer.MAX_VALUE);
        driveFastDragAndDispatchVsync(circular, true, +1, 10_000_000L);
        assertThat(circular.getVisualDragPredictionOffsetPx()).isPositive();

        // 5. GridView (2 columns, finite).
        mRoot.removeAllViews();
        final ProbeGridView grid = ProbeGridView.create(mActivity, 2);
        grid.setAdapter(new FixedRows(20, VIEWPORT / 2, CELL_SIZE));
        grid.setTouchPredictionEnabled(true);
        mount(grid, VIEWPORT, VIEWPORT);
        assertThat(grid.sceneLayout().getRemainingDragHeadroomPx(+1)).isZero();
        assertThat(grid.sceneLayout().getRemainingDragHeadroomPx(-1)).isPositive();
        driveFastDragAndDispatchVsync(grid, true, -1, 10_000_000L);
        assertThat(grid.getVisualDragPredictionOffsetPx()).isNegative();

        // 6. GridPatternView (repeating pattern, finite).
        mRoot.removeAllViews();
        final ProbeGridPatternView pattern = ProbeGridPatternView.createVertical(mActivity);
        final List<GridPatternItemDefinition> defs = new ArrayList<>();
        defs.add(new GridPatternItemDefinition(0, 0, 1, 1));
        defs.add(new GridPatternItemDefinition(0, 1, 1, 1));
        pattern.addGridPatternGroupDefinition(defs);
        pattern.setAdapter(new FixedRows(20, VIEWPORT / 2, CELL_SIZE));
        pattern.setTouchPredictionEnabled(true);
        mount(pattern, VIEWPORT, VIEWPORT);
        assertThat(pattern.sceneLayout().getRemainingDragHeadroomPx(+1)).isZero();
        assertThat(pattern.sceneLayout().getRemainingDragHeadroomPx(-1)).isPositive();
        driveFastDragAndDispatchVsync(pattern, true, -1, 10_000_000L);
        assertThat(pattern.getVisualDragPredictionOffsetPx()).isNegative();

        // 7. MasonryGridView (SpatialLayoutManager, finite).
        mRoot.removeAllViews();
        final MasonryGridView<Adapter> masonry = new MasonryGridView<>(mActivity);
        masonry.setAdapter(new AspectRatioRows(24, 1.0f));
        masonry.setTouchPredictionEnabled(true);
        mount(masonry, VIEWPORT, VIEWPORT);
        assertThat(masonry.sceneLayout().getRemainingDragHeadroomPx(+1)).isZero();
        assertThat(masonry.sceneLayout().getRemainingDragHeadroomPx(-1)).isPositive();
        driveFastDragAndDispatchVsync(masonry, true, -1, 10_000_000L);
        assertThat(masonry.getVisualDragPredictionOffsetPx()).isNegative();
        // Scroll to exact bottom edge of masonry -> headroom 0, prediction 0f.
        masonry.stopScroll();
        host(masonry).scrollForInput(-10_000);
        assertThat(masonry.sceneLayout().getRemainingDragHeadroomPx(-1)).isZero();
        driveFastDragAndDispatchVsync(masonry, true, -1, 10_000_000L);
        assertThat(masonry.getVisualDragPredictionOffsetPx()).isZero();

        // 8. JustifiedGridView (SpatialLayoutManager, finite).
        mRoot.removeAllViews();
        final JustifiedGridView<Adapter> justified = new JustifiedGridView<>(mActivity);
        justified.setAdapter(new AspectRatioRows(24, 1.5f));
        justified.setTouchPredictionEnabled(true);
        mount(justified, VIEWPORT, VIEWPORT);
        assertThat(justified.sceneLayout().getRemainingDragHeadroomPx(+1)).isZero();
        assertThat(justified.sceneLayout().getRemainingDragHeadroomPx(-1)).isPositive();
        driveFastDragAndDispatchVsync(justified, true, -1, 10_000_000L);
        assertThat(justified.getVisualDragPredictionOffsetPx()).isNegative();
        justified.stopScroll();
        host(justified).scrollForInput(-10_000);
        assertThat(justified.sceneLayout().getRemainingDragHeadroomPx(-1)).isZero();
        driveFastDragAndDispatchVsync(justified, true, -1, 10_000_000L);
        assertThat(justified.getVisualDragPredictionOffsetPx()).isZero();
    }

    private float predictConstantVelocity(
            final double velocityPxPerSec,
            final float density,
            final long frameIntervalNanos,
            final long targetDeltaNanos) {
        final TouchPredictionController controller = new TouchPredictionController(mActivity);
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(16);
        long tMs = 10_000L;
        double coord = 1000.0;
        recordSingle(controller, predictor, tMs, MotionEvent.ACTION_DOWN, (float) coord, true);
        final double stepPx = velocityPxPerSec * (PACKET_240HZ_MS / 1000.0);
        for (int i = 0; i < 16; i++) {
            tMs += PACKET_240HZ_MS;
            coord += stepPx;
            recordSingle(controller, predictor, tMs, MotionEvent.ACTION_MOVE, (float) coord, true);
        }
        final long frameTimeNanos = controller.lastSampleTimeNanos();
        final long presentationNanos = frameTimeNanos + targetDeltaNanos;
        return controller.computePredictionOffset(
                frameTimeNanos,
                presentationNanos,
                frameIntervalNanos,
                density,
                predictor,
                500,
                predictor.confirmedDirection());
    }

    private static int sum(final List<Integer> values) {
        int total = 0;
        for (final int value : values) {
            total += value;
        }
        return total;
    }

    private static final class RecordingScrollListener implements OnScrollListener {
        final List<Integer> mDisplacements = new ArrayList<>();

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            mDisplacements.add(displacement);
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {}
    }
}
