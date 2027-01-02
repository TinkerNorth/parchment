// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.res.XmlResourceParser;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Xml;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDecoration;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDrawBounds;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManager;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManagerAttributes;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.gridview.Group;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowSystemClock;
import org.xmlpull.v1.XmlPullParser;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class TouchPredictionTest {

    private static final int VIEWPORT = 300;
    private static final int CELL_SIZE = 100;
    private static final long FRAME_60HZ_NANOS = 16_666_667L;
    private static final long FRAME_90HZ_NANOS = 11_111_111L;
    private static final long FRAME_120HZ_NANOS = 8_333_333L;
    private static final long FRAME_240HZ_NANOS = 4_166_667L;
    private static final long PACKET_240HZ_MS = 4L;

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        shadowOf(Looper.getMainLooper()).idle();
    }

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
        final CountingRowsAdapter syncAdapter = new CountingRowsAdapter(40, VIEWPORT, CELL_SIZE);
        syncList.setAdapter(syncAdapter);
        mount(syncList, VIEWPORT, VIEWPORT);
        assertThat(syncList.isTouchPredictionEnabled()).isFalse();
        assertThat(syncList.getVisualDragPredictionOffsetPx()).isZero();

        final ProbeListView predList = ProbeListView.create(mActivity, true, false);
        final CountingRowsAdapter predAdapter = new CountingRowsAdapter(40, VIEWPORT, CELL_SIZE);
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
        syncAdapter.mBindCount = 0;
        predAdapter.mBindCount = 0;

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
        assertThat(predAdapter.mBindCount).isEqualTo(syncAdapter.mBindCount);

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
        assertThat(predAdapter.mBindCount).isEqualTo(syncAdapter.mBindCount);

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
        vList.setAdapter(new CountingRowsAdapter(10, VIEWPORT, CELL_SIZE));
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
        revList.setAdapter(new CountingRowsAdapter(10, VIEWPORT, CELL_SIZE));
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
        rtlList.setAdapter(new CountingRowsAdapter(10, CELL_SIZE, VIEWPORT));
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
        circular.setAdapter(new CountingRowsAdapter(6, VIEWPORT, CELL_SIZE));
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
        grid.setAdapter(new CountingRowsAdapter(20, VIEWPORT / 2, CELL_SIZE));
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
        pattern.setAdapter(new CountingRowsAdapter(20, VIEWPORT / 2, CELL_SIZE));
        pattern.setTouchPredictionEnabled(true);
        mount(pattern, VIEWPORT, VIEWPORT);
        assertThat(pattern.sceneLayout().getRemainingDragHeadroomPx(+1)).isZero();
        assertThat(pattern.sceneLayout().getRemainingDragHeadroomPx(-1)).isPositive();
        driveFastDragAndDispatchVsync(pattern, true, -1, 10_000_000L);
        assertThat(pattern.getVisualDragPredictionOffsetPx()).isNegative();

        // 7. MasonryGridView (SpatialLayoutManager, finite).
        mRoot.removeAllViews();
        final MasonryGridView<Adapter> masonry = new MasonryGridView<>(mActivity);
        masonry.setAdapter(new AspectRatioRowsAdapter(24, 1.0f));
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
        justified.setAdapter(new AspectRatioRowsAdapter(24, 1.5f));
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

    @Test
    public void canvasCompositing_neverMutatesChildrenAndKeepsStationaryPinnedHeadingFixed() {
        // 1. ListView: canvas translates by exact visual drag prediction; child translation stays
        // 0f.
        final ProbeListView list = ProbeListView.create(mActivity, true, false);
        list.setAdapter(new CountingRowsAdapter(30, VIEWPORT, CELL_SIZE));
        list.setTouchPredictionEnabled(true);
        mount(list, VIEWPORT, VIEWPORT);

        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        final float predicted = list.getVisualDragPredictionOffsetPx();
        assertThat(predicted).isLessThan(-5f);

        final RecordingCanvas canvas = new RecordingCanvas();
        list.draw(canvas);
        assertThat(canvas.mTranslatedDy).contains(predicted);
        for (int i = 0; i < list.getChildCount(); i++) {
            assertThat(list.getChildAt(i).getTranslationX()).isZero();
            assertThat(list.getChildAt(i).getTranslationY()).isZero();
        }

        // 2. GridPatternView with stationary pinned section heading: body tiles translate by
        // predicted offset while pinned heading stays strictly at 0f.
        mRoot.removeAllViews();
        final ProbeGridPatternView pattern = ProbeGridPatternView.createVertical(mActivity);
        final SectionAdapter sections = new SectionAdapter(4, false);
        sections.insertSection(0, new CountingRowsAdapter(16, VIEWPORT / 2, 80));
        sections.insertSection(1, new CountingRowsAdapter(16, VIEWPORT / 2, 80));
        pattern.setAdapter(sections);
        pattern.setSectionLayoutLookup(child -> SectionLayout.grid(2).withPinnedHeader(60));
        pattern.setTouchPredictionEnabled(true);
        mount(pattern, VIEWPORT, VIEWPORT);

        host(pattern).scrollForInput(-40);
        final View pinned = pattern.sceneLayout().getPinnedHeading();
        assertThat(pinned).isNotNull();
        assertThat(pattern.sceneLayout().isPinnedHeadingStationary()).isTrue();

        driveFastDragAndDispatchVsync(pattern, true, -1, 10_000_000L);
        final float patternPredicted = pattern.getVisualDragPredictionOffsetPx();
        assertThat(patternPredicted).isLessThan(-3f);
        final View activePinned = pattern.sceneLayout().getPinnedHeading();
        assertThat(activePinned).isNotNull();
        assertThat(pattern.sceneLayout().isPinnedHeadingStationary()).isTrue();

        pattern.mChildCanvasDy.clear();
        pattern.draw(new RecordingCanvas());
        assertThat(pattern.mChildCanvasDy).containsKey(activePinned);
        assertThat(pattern.mChildCanvasDy.get(activePinned)).isZero();
        int translatedBodyChildren = 0;
        for (int i = 0; i < pattern.getChildCount(); i++) {
            final View child = pattern.getChildAt(i);
            assertThat(child.getTranslationY()).isZero();
            if (child != activePinned && pattern.mChildCanvasDy.containsKey(child)) {
                assertThat(pattern.mChildCanvasDy.get(child))
                        .isCloseTo(patternPredicted, within(1e-4f));
                translatedBodyChildren++;
            }
        }
        assertThat(translatedBodyChildren).isPositive();
    }

    @Test
    public void strictZeroingInvariants_zeroOffsetAcrossAllOptOutsAndInterruptions() {
        // 1. MaskedCarouselView always zeroes prediction.
        final MaskedCarouselView<Adapter> carousel = new MaskedCarouselView<>(mActivity);
        carousel.setAdapter(new CountingRowsAdapter(20, 180, VIEWPORT));
        carousel.setTouchPredictionEnabled(true);
        mount(carousel, 400, VIEWPORT);
        assertThat(carousel.sceneLayout().getRemainingDragHeadroomPx(-1)).isZero();
        driveFastDragAndDispatchVsync(carousel, false, -1, 10_000_000L);
        assertThat(carousel.getVisualDragPredictionOffsetPx()).isZero();

        // 2. Active EdgeEffect zeroes prediction.
        mRoot.removeAllViews();
        final ProbeListView edgeList = ProbeListView.create(mActivity, true, false);
        edgeList.setAdapter(new CountingRowsAdapter(10, VIEWPORT, CELL_SIZE));
        edgeList.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        final int[] edgesCreated = new int[1];
        edgeList.setEdgeEffectFactory((host, edge) -> {
            edgesCreated[0]++;
            return new ActiveEdgeEffect(host.getContext());
        });
        edgeList.setTouchPredictionEnabled(true);
        mount(edgeList, VIEWPORT, VIEWPORT);
        // Drag past top edge to activate top EdgeEffect, then drag DOWN the list (away from top
        // edge, where headroom > 0 and scrollState == dragging) while EdgeEffect remains active ->
        // prediction must STILL be strictly 0f!
        driveFastDragAndDispatchVsync(edgeList, true, +1, 10_000_000L);
        assertThat(edgesCreated[0]).isEqualTo(1);
        assertThat(host(edgeList).edges().isActive()).isTrue();
        assertThat(edgeList.getVisualDragPredictionOffsetPx()).isZero();
        endDragCancel(edgeList);
        // ActiveEdgeEffect stays active until explicitly finished; dragging into interior content
        // (headroom > 0) must still yield 0f while mEdges.isActive() is true!
        assertThat(host(edgeList).edges().isActive()).isTrue();
        driveFastDragAndDispatchVsync(edgeList, true, -1, 10_000_000L);
        assertThat(host(edgeList).currentScrollState()).isEqualTo(ScrollState.dragging);
        assertThat(edgeList.sceneLayout().getRemainingDragHeadroomPx(-1)).isPositive();
        assertThat(edgeList.getVisualDragPredictionOffsetPx()).isZero();
        endDragCancel(edgeList);

        // 3. Nested scrolling parent consumption disables coalescing and zeroes prediction, and
        // never requests unbuffered dispatch; standalone requests unbuffered on DOWN when nested
        // scrolling is disabled, or on first MOVE after startNestedScroll confirms no parent.
        mRoot.removeAllViews();
        final ProbeListView nonNested = ProbeListView.create(mActivity, true, false);
        nonNested.setAdapter(new CountingRowsAdapter(30, VIEWPORT, CELL_SIZE));
        nonNested.setNestedScrollingEnabled(false);
        nonNested.setTouchPredictionEnabled(true);
        mount(nonNested, VIEWPORT, VIEWPORT);
        long t = SystemClock.uptimeMillis();
        dispatchPointer(nonNested, t, t, MotionEvent.ACTION_DOWN, 150f, 250f);
        assertThat(host(nonNested).mTouchCoordinator.wasUnbufferedRequestedThisGestureForTest())
                .isTrue();
        endDragCancel(nonNested);

        mRoot.removeAllViews();
        final ProbeListView standaloneNestedEnabled = ProbeListView.create(mActivity, true, false);
        standaloneNestedEnabled.setAdapter(new CountingRowsAdapter(30, VIEWPORT, CELL_SIZE));
        standaloneNestedEnabled.setTouchPredictionEnabled(true);
        mount(standaloneNestedEnabled, VIEWPORT, VIEWPORT);
        t = SystemClock.uptimeMillis();
        dispatchPointer(standaloneNestedEnabled, t, t, MotionEvent.ACTION_DOWN, 150f, 250f);
        assertThat(
                        host(standaloneNestedEnabled)
                                .mTouchCoordinator
                                .wasUnbufferedRequestedThisGestureForTest())
                .isFalse();
        dispatchPointer(standaloneNestedEnabled, t, t + 4L, MotionEvent.ACTION_MOVE, 150f, 240f);
        assertThat(
                        host(standaloneNestedEnabled)
                                .mTouchCoordinator
                                .wasUnbufferedRequestedThisGestureForTest())
                .isTrue();
        endDragCancel(standaloneNestedEnabled);

        mRoot.removeAllViews();
        final ConsumingNestedParent nestedParent = new ConsumingNestedParent(mActivity);
        final ProbeListView nestedList = ProbeListView.create(mActivity, true, false);
        nestedList.setAdapter(new CountingRowsAdapter(30, VIEWPORT, CELL_SIZE));
        nestedList.setTouchPredictionEnabled(true);
        nestedParent.addView(nestedList, VIEWPORT, VIEWPORT);
        mRoot.addView(nestedParent, VIEWPORT, VIEWPORT);
        layoutExact(nestedParent, VIEWPORT, VIEWPORT);
        driveFastDragAndDispatchVsync(nestedList, true, -1, 10_000_000L);
        assertThat(nestedParent.mPreScrollCalls).isPositive();
        assertThat(host(nestedList).mTouchCoordinator.wasUnbufferedRequestedThisGestureForTest())
                .isFalse();
        assertThat(nestedList.getVisualDragPredictionOffsetPx()).isZero();
        endDragCancel(nestedList);

        // Post-scroll-only nested parent consumption also zeroes prediction immediately.
        mRoot.removeAllViews();
        final PostScrollConsumingNestedParent postParent =
                new PostScrollConsumingNestedParent(mActivity);
        final ProbeListView postList = ProbeListView.create(mActivity, true, false);
        postList.setAdapter(new CountingRowsAdapter(30, VIEWPORT, CELL_SIZE));
        postList.setTouchPredictionEnabled(true);
        postParent.addView(postList, VIEWPORT, VIEWPORT);
        mRoot.addView(postParent, VIEWPORT, VIEWPORT);
        layoutExact(postParent, VIEWPORT, VIEWPORT);
        // Dragging DOWN at top edge produces unconsumed remainder delivered to onNestedScroll.
        driveFastDragAndDispatchVsync(postList, true, +1, 10_000_000L);
        assertThat(postParent.mPostScrollCalls).isPositive();
        assertThat(host(postList).mTouchCoordinator.wasUnbufferedRequestedThisGestureForTest())
                .isFalse();
        assertThat(postList.getVisualDragPredictionOffsetPx()).isZero();
        endDragCancel(postList);

        // 4. requestDisallowInterceptTouchEvent(true), multi-pointer, SEVERE thermal,
        // setTouchPredictionEnabled(false), stopScroll, setAdapter, swapAdapter,
        // notifyDataSetChanged, structural notifyItemRangeInserted, visibility, detach.
        mRoot.removeAllViews();
        final ProbeListView list = ProbeListView.create(mActivity, true, false);
        final IncrementalRowsAdapter adapter = new IncrementalRowsAdapter(40, VIEWPORT, CELL_SIZE);
        final FakeThermalSource thermal = new FakeThermalSource();
        host(list)
                .mFramePipeline
                .mTelemetry
                .installThermalGovernorForTest(new ThermalGovernor(thermal));
        list.setAdapter(adapter);
        list.setTouchPredictionEnabled(true);
        mount(list, VIEWPORT, VIEWPORT);

        // requestDisallowInterceptTouchEvent(true) mid-drag -> immediate 0f + invalidate.
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isNegative();
        list.mInvalidates = 0;
        list.requestDisallowInterceptTouchEvent(true);
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        assertThat(list.mInvalidates).isPositive();
        endDragCancel(list);

        // Multi-pointer touch (ACTION_POINTER_DOWN) mid-drag -> immediate 0f.
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isNegative();
        dispatchTwoPointerDown(list, SystemClock.uptimeMillis() + 50L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        endDragCancel(list);

        // SEVERE thermal tier -> immediate 0f.
        thermal.mHeadroom = 0.95f;
        thermal.mStatus = ThermalGovernor.STATUS_SEVERE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11));
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(host(list).mFramePipeline.mTelemetry.currentThermalTier())
                .isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        endDragCancel(list);

        // Cool back to NOMINAL -> prediction resumes cleanly.
        thermal.mHeadroom = 0.20f;
        thermal.mStatus = ThermalGovernor.STATUS_NONE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11));
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(host(list).mFramePipeline.mTelemetry.currentThermalTier())
                .isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(list.getVisualDragPredictionOffsetPx()).isNegative();

        // setTouchPredictionEnabled(false) -> immediate 0f + invalidate.
        list.mInvalidates = 0;
        list.setTouchPredictionEnabled(false);
        assertThat(list.isTouchPredictionEnabled()).isFalse();
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        assertThat(list.mInvalidates).isPositive();
        endDragCancel(list);
        list.setTouchPredictionEnabled(true);

        // stopScroll() -> immediate 0f.
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isNegative();
        list.stopScroll();
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();

        // setAdapter() -> immediate 0f.
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isNegative();
        list.setAdapter(new IncrementalRowsAdapter(40, VIEWPORT, CELL_SIZE));
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        layoutExact(list, VIEWPORT, VIEWPORT);

        // swapAdapter() -> immediate 0f.
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isNegative();
        final IncrementalRowsAdapter swapped = new IncrementalRowsAdapter(40, VIEWPORT, CELL_SIZE);
        list.swapAdapter(swapped, true);
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        layoutExact(list, VIEWPORT, VIEWPORT);

        // notifyDataSetChanged() -> immediate 0f.
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isNegative();
        swapped.notifyDataSetChanged();
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        layoutExact(list, VIEWPORT, VIEWPORT);

        // Structural IncrementalAdapter insert -> immediate 0f.
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isNegative();
        swapped.insertAt(0, 1);
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        layoutExact(list, VIEWPORT, VIEWPORT);

        // onVisibilityChanged(INVISIBLE) -> immediate 0f.
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isNegative();
        list.setVisibility(View.INVISIBLE);
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        list.setVisibility(View.VISIBLE);
        endDragCancel(list);

        // Holding finger stationary for > 12 ms clears active drag prediction to 0f.
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isNegative();
        final long holdTimeMs =
                (host(list)
                                        .mTouchCoordinator
                                        .touchPredictionControllerForTest()
                                        .lastSampleTimeNanos()
                                / 1_000_000L)
                        + 25L;
        final float holdY =
                host(list).mTouchCoordinator.touchPredictionControllerForTest().lastCoordPx();
        dispatchPointer(list, holdTimeMs - 50L, holdTimeMs, MotionEvent.ACTION_MOVE, 150f, holdY);
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        endDragCancel(list);

        // onDetachedFromWindow() -> immediate 0f.
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isNegative();
        mRoot.removeView(list);
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();

        // 5. ParallaxView opts out of visual drag prediction and coalescing so paired foreground
        // and background planes stay 100% phase-locked, and transitioning a standalone collection
        // with active sub-pixel/prediction offset into passive scene mode invalidates and zeroes.
        mRoot.removeAllViews();
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .presentation(ParallaxOptions.Presentation.STRIP)
                        .build());
        final ProbeListView bg = ProbeListView.create(mActivity, true, false);
        final ProbeListView fg = ProbeListView.create(mActivity, true, false);
        bg.setAdapter(new CountingRowsAdapter(20, VIEWPORT, 150));
        fg.setAdapter(new CountingRowsAdapter(20, VIEWPORT, 200));
        bg.setTouchPredictionEnabled(true);
        fg.setTouchPredictionEnabled(true);
        stage.addView(bg);
        stage.addView(fg);
        mount(stage, VIEWPORT, VIEWPORT);

        fg.resetCounts();
        final int slopFg = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        final long fgDown = SystemClock.uptimeMillis();
        dispatchPointer(fg, fgDown, fgDown, MotionEvent.ACTION_DOWN, 150f, 280f);
        dispatchPointer(
                fg, fgDown, fgDown + 4L, MotionEvent.ACTION_MOVE, 150f, 280f - (slopFg + 12f));
        dispatchPointer(
                fg, fgDown, fgDown + 8L, MotionEvent.ACTION_MOVE, 150f, 280f - (slopFg + 24f));
        assertThat(fg.getVisualDragPredictionOffsetPx()).isZero();
        assertThat(bg.getVisualDragPredictionOffsetPx()).isZero();
        assertThat(host(fg).mTouchCoordinator.wasUnbufferedRequestedThisGestureForTest()).isFalse();
        assertThat(host(fg).mVsyncScheduler.isScheduled()).isFalse();
        assertThat(fg.mAnimationFramesRun).isZero();
        assertThat(host(bg).mFramePipeline.subpixelOffset()).isBetween(-0.5f, 0.5f);
        endDragCancel(fg);

        // setSceneHost(..., true) with a non-zero sub-pixel offset zeroes it and invalidates.
        mRoot.removeAllViews();
        final ProbeListView orphan = ProbeListView.create(mActivity, true, false);
        orphan.setAdapter(new CountingRowsAdapter(10, VIEWPORT, CELL_SIZE));
        mount(orphan, VIEWPORT, VIEWPORT);
        host(orphan).mFramePipeline.setSubpixelOffset(0.35f);
        orphan.mInvalidates = 0;
        host(orphan).setSceneHost(null, true);
        assertThat(host(orphan).mFramePipeline.subpixelOffset()).isZero();
        assertThat(orphan.mInvalidates).isPositive();
    }

    @Test
    @Config(sdk = 35)
    public void api35StylusMotionPredictorAndNanosecondTimestamps_delegateRecycleAndClamp() {
        assertThat(Build.VERSION.SDK_INT).isEqualTo(35);

        // 1. Finger events must NEVER lazily instantiate MotionPredictor.
        final TouchPredictionController fingerOnly = new TouchPredictionController(mActivity);
        final ScrollTrajectoryPredictor fingerPred = new ScrollTrajectoryPredictor(16);
        final MotionEvent fingerDown =
                obtainTypedPointer(
                        1_000L,
                        1_000L,
                        MotionEvent.ACTION_DOWN,
                        100f,
                        300f,
                        MotionEvent.TOOL_TYPE_FINGER);
        try {
            fingerOnly.recordMotionEvent(fingerDown, true, fingerPred);
        } finally {
            fingerDown.recycle();
        }
        assertThat(fingerOnly.isStylusPredictorInstantiated()).isFalse();

        // 2. Real API 35 stylus event lazily instantiates Api34StylusPredictor without crashing
        // and uses getHistoricalEventTimeNanos / getEventTimeNanos.
        final TouchPredictionController realStylus = new TouchPredictionController(mActivity);
        final ScrollTrajectoryPredictor realPred = new ScrollTrajectoryPredictor(16);
        long tMs = 2_000L;
        final MotionEvent stylusDown =
                obtainTypedPointer(
                        tMs,
                        tMs,
                        MotionEvent.ACTION_DOWN,
                        100f,
                        300f,
                        MotionEvent.TOOL_TYPE_STYLUS);
        try {
            realStylus.recordMotionEvent(stylusDown, true, realPred);
        } finally {
            stylusDown.recycle();
        }
        assertThat(realStylus.lastToolType()).isEqualTo(MotionEvent.TOOL_TYPE_STYLUS);
        assertThat(realStylus.isStylusPredictorInstantiated()).isTrue();

        final MotionEvent stylusMove =
                obtainTypedPointer(
                        tMs,
                        tMs + 4L,
                        MotionEvent.ACTION_MOVE,
                        100f,
                        294f,
                        MotionEvent.TOOL_TYPE_STYLUS);
        stylusMove.addBatch(tMs + 8L, 100f, 288f, 1f, 1f, 0);
        stylusMove.addBatch(tMs + 12L, 100f, 282f, 1f, 1f, 0);
        try {
            realStylus.recordMotionEvent(stylusMove, true, realPred);
        } finally {
            stylusMove.recycle();
        }
        assertThat(realStylus.lastSampleTimeNanos()).isEqualTo((tMs + 12L) * 1_000_000L);
        assertThat(
                        realStylus.computePredictionOffset(
                                realStylus.lastSampleTimeNanos(),
                                realStylus.lastSampleTimeNanos() + 10_000_000L,
                                FRAME_60HZ_NANOS,
                                1.0f,
                                realPred,
                                500,
                                realPred.confirmedDirection()))
                .isNegative();

        // 3. Test-injected StylusPredictorBridge verifies record(), clamped targetTimeNanos,
        // headroom clamping, deceleration/reversal zeroing, and ALWAYS recycling MotionEvent in
        // finally.
        final TouchPredictionController wiredStylus = new TouchPredictionController(mActivity);
        final ScrollTrajectoryPredictor wiredPred = new ScrollTrajectoryPredictor(16);
        final RecordingStylusBridge bridge = new RecordingStylusBridge();
        wiredStylus.setStylusPredictorForTest(bridge);

        tMs = 3_000L;
        float y = 400f;
        final MotionEvent sDown =
                obtainTypedPointer(
                        tMs, tMs, MotionEvent.ACTION_DOWN, 100f, y, MotionEvent.TOOL_TYPE_STYLUS);
        try {
            wiredStylus.recordMotionEvent(sDown, true, wiredPred);
        } finally {
            sDown.recycle();
        }
        for (int i = 0; i < 6; i++) {
            tMs += PACKET_240HZ_MS;
            y -= 6f; // -1500 px/s
            final MotionEvent sMove =
                    obtainTypedPointer(
                            3_000L,
                            tMs,
                            MotionEvent.ACTION_MOVE,
                            100f,
                            y,
                            MotionEvent.TOOL_TYPE_STYLUS);
            try {
                wiredStylus.recordMotionEvent(sMove, true, wiredPred);
            } finally {
                sMove.recycle();
            }
        }
        assertThat(bridge.mRecordCount).isEqualTo(7);

        // Request 30 ms horizon at 60 Hz -> predict() must receive clamped <= 12 ms target!
        bridge.mNextPredictedY = y - 14f;
        final float predicted =
                wiredStylus.computePredictionOffset(
                        wiredStylus.lastSampleTimeNanos(),
                        wiredStylus.lastSampleTimeNanos() + 30_000_000L,
                        FRAME_60HZ_NANOS,
                        1.0f,
                        wiredPred,
                        500,
                        wiredPred.confirmedDirection());
        assertThat(bridge.mLastPredictTimeNanos)
                .isEqualTo(wiredStylus.lastSampleTimeNanos() + 12_000_000L);
        assertThat(predicted).isCloseTo(-14f, within(1e-3f));
        assertThat(bridge.mLastReturnedEvent).isNotNull();
        assertThat(isMotionEventRecycled(bridge.mLastReturnedEvent)).isTrue();

        // Headroom clamp (5 px) clamps stylus output and still recycles predicted MotionEvent.
        bridge.mNextPredictedY = y - 20f;
        final float headroomClamped =
                wiredStylus.computePredictionOffset(
                        wiredStylus.lastSampleTimeNanos(),
                        wiredStylus.lastSampleTimeNanos() + 10_000_000L,
                        FRAME_60HZ_NANOS,
                        1.0f,
                        wiredPred,
                        5,
                        wiredPred.confirmedDirection());
        assertThat(headroomClamped).isEqualTo(-5f);
        assertThat(isMotionEventRecycled(bridge.mLastReturnedEvent)).isTrue();

        // Opposite-sign stylus prediction is rejected (0f) and still recycles MotionEvent!
        bridge.mNextPredictedY = y + 10f;
        final float rejectedOpposite =
                wiredStylus.computePredictionOffset(
                        wiredStylus.lastSampleTimeNanos(),
                        wiredStylus.lastSampleTimeNanos() + 10_000_000L,
                        FRAME_60HZ_NANOS,
                        1.0f,
                        wiredPred,
                        500,
                        wiredPred.confirmedDirection());
        assertThat(rejectedOpposite).isZero();
        assertThat(isMotionEventRecycled(bridge.mLastReturnedEvent)).isTrue();

        // Decelerating stylus drag applies braking (< 2 dp snap to 0f) and recycles MotionEvent!
        wiredStylus.reset();
        wiredPred.reset();
        tMs = 5_000L;
        y = 600f;
        final MotionEvent dDown =
                obtainTypedPointer(
                        tMs, tMs, MotionEvent.ACTION_DOWN, 100f, y, MotionEvent.TOOL_TYPE_STYLUS);
        try {
            wiredStylus.recordMotionEvent(dDown, true, wiredPred);
        } finally {
            dDown.recycle();
        }
        final float[] stylusDecel = {
            -9f, -8.5f, -7.5f, -6.5f, -5.5f, -4.5f, -3.5f, -2.5f, -1.8f, -1.2f, -0.8f, -0.5f, -0.3f,
            -0.2f
        };
        for (final float delta : stylusDecel) {
            tMs += PACKET_240HZ_MS;
            y += delta;
            final MotionEvent dMove =
                    obtainTypedPointer(
                            5_000L,
                            tMs,
                            MotionEvent.ACTION_MOVE,
                            100f,
                            y,
                            MotionEvent.TOOL_TYPE_STYLUS);
            try {
                wiredStylus.recordMotionEvent(dMove, true, wiredPred);
            } finally {
                dMove.recycle();
            }
        }
        bridge.mNextPredictedY = y - 10f;
        final float stylusBraked =
                wiredStylus.computePredictionOffset(
                        wiredStylus.lastSampleTimeNanos(),
                        wiredStylus.lastSampleTimeNanos() + 10_000_000L,
                        FRAME_60HZ_NANOS,
                        1.0f,
                        wiredPred,
                        500,
                        wiredPred.confirmedDirection());
        assertThat(stylusBraked).isZero();
        assertThat(isMotionEventRecycled(bridge.mLastReturnedEvent)).isTrue();
    }

    @Test
    @Config(sdk = 24)
    public void api24Fallback_usesMillisecondTimestampsAndSynthesizesPresentationTime() {
        assertThat(Build.VERSION.SDK_INT).isEqualTo(24);

        final ProbeListView list = ProbeListView.create(mActivity, true, false);
        list.setAdapter(new CountingRowsAdapter(30, VIEWPORT, CELL_SIZE));
        list.setTouchPredictionEnabled(true);
        mount(list, VIEWPORT, VIEWPORT);

        // On API 24, LegacyFrameCallbackAdapter delivers presentationTimeNanos == frameTimeNanos;
        // AbstractAdapterView must synthesize targetPresentationNanos = frameTimeNanos +
        // frameIntervalNanos cleanly without touching API 34+ classes.
        driveFastDragAndDispatchVsync(list, true, -1, 0L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isNegative();
        assertThat(
                        host(list)
                                .mTouchCoordinator
                                .touchPredictionControllerForTest()
                                .isStylusPredictorInstantiated())
                .isFalse();

        // Stylus touch on API 24 safely falls back to Kalman prediction without instantiating API
        // 34 MotionPredictor.
        final TouchPredictionController stylus24 = new TouchPredictionController(mActivity);
        final ScrollTrajectoryPredictor pred24 = new ScrollTrajectoryPredictor(16);
        long tMs = 4_000L;
        float y = 400f;
        final MotionEvent down =
                obtainTypedPointer(
                        tMs, tMs, MotionEvent.ACTION_DOWN, 100f, y, MotionEvent.TOOL_TYPE_STYLUS);
        try {
            stylus24.recordMotionEvent(down, true, pred24);
        } finally {
            down.recycle();
        }
        for (int i = 0; i < 6; i++) {
            tMs += PACKET_240HZ_MS;
            y -= 6f;
            final MotionEvent move =
                    obtainTypedPointer(
                            4_000L,
                            tMs,
                            MotionEvent.ACTION_MOVE,
                            100f,
                            y,
                            MotionEvent.TOOL_TYPE_STYLUS);
            try {
                stylus24.recordMotionEvent(move, true, pred24);
            } finally {
                move.recycle();
            }
        }
        assertThat(stylus24.isStylusPredictorInstantiated()).isFalse();
        assertThat(
                        stylus24.computePredictionOffset(
                                stylus24.lastSampleTimeNanos(),
                                stylus24.lastSampleTimeNanos() + 10_000_000L,
                                FRAME_60HZ_NANOS,
                                1.0f,
                                pred24,
                                500,
                                pred24.confirmedDirection()))
                .isNegative();
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void
            enteringEdgeMaterialization_eliminatesBlankGapsAcrossAllFiveLayoutsAndDetachesGuardOnUp() {
        // 1. ListView: position scroll so after a -42 px drag, row 3 ends right at y=300 and row 4
        // starts at y=302 (spacing=2). Under negative drag prediction (~-15 px), row 4 MUST be
        // materialized and painted into the bottom edge with ZERO blank gap, visible range must
        // stay [1, 3], and ACTION_UP must detach guard row 4 cleanly into mBound cache!
        final ProbeListView list = ProbeListView.create(mActivity, true, false, 2, false, null, 0);
        final ColoredRowsAdapter listAdapter = new ColoredRowsAdapter(20, VIEWPORT, 98, Color.BLUE);
        list.setItemViewCacheSize(4);
        list.setAdapter(listAdapter);
        list.setTouchPredictionEnabled(true);
        mount(list, VIEWPORT, VIEWPORT);
        // Pitch = 98 + 2 = 100 px. Scroll -56 px -> after -42 px drag, total = 98 px:
        // row 1=[2, 100], row 2=[102, 200], row 3=[202, 300], row 4=[302, 400] (strictly > 300!).
        host(list).scrollForInput(-56);
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        final float listPred = list.getVisualDragPredictionOffsetPx();
        assertThat(listPred).isLessThan(-10f);
        assertThat(list.sceneLayout().getViewForPosition(4)).isNotNull();
        assertThat(list.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(list.getLastVisiblePosition()).isEqualTo(3);
        final int[] visRange = new int[2];
        assertThat(list.sceneLayout().resolveVisibleRange(visRange)).isTrue();
        assertThat(visRange).containsExactly(1, 3);
        final Bitmap listBmp = renderToBitmap(list, VIEWPORT, VIEWPORT);
        // Bottom row shifted up by listPred reveals guard row 4 across y=296..299!
        assertThat(listBmp.getPixel(VIEWPORT / 2, VIEWPORT - 2)).isEqualTo(Color.BLUE);
        // Stationary hold + ACTION_UP detaches guard row 4 cleanly into mBound (reused with 0
        // binds!).
        endDragWithStationaryUp(list, true);
        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        assertThat(list.sceneLayout().getViewForPosition(4)).isNull();
        final int bindsBeforeReenter = listAdapter.mBindCount;
        host(list).scrollForInput(-20);
        assertThat(list.sceneLayout().getViewForPosition(4)).isNotNull();
        assertThat(listAdapter.mBindCount).isEqualTo(bindsBeforeReenter);

        // 2. GridView (2 columns): guard row (items 8 & 9) at y=302 (> 300) materialized, visible
        // range exact, zero blank gap on Bitmap, detached into mBound on ACTION_UP.
        mRoot.removeAllViews();
        final ProbeGridView grid = ProbeGridView.create(mActivity, 2, 2);
        final ColoredRowsAdapter gridAdapter =
                new ColoredRowsAdapter(30, VIEWPORT / 2, 98, Color.BLUE);
        grid.setItemViewCacheSize(6);
        grid.setAdapter(gridAdapter);
        grid.setTouchPredictionEnabled(true);
        mount(grid, VIEWPORT, VIEWPORT);
        host(grid).scrollForInput(-56);
        driveFastDragAndDispatchVsync(grid, true, -1, 10_000_000L);
        assertThat(grid.getVisualDragPredictionOffsetPx()).isLessThan(-10f);
        assertThat(grid.sceneLayout().getViewForPosition(8)).isNotNull();
        assertThat(grid.getLastVisiblePosition()).isEqualTo(7);
        assertThat(renderToBitmap(grid, VIEWPORT, VIEWPORT).getPixel(VIEWPORT / 4, VIEWPORT - 2))
                .isEqualTo(Color.BLUE);
        endDragWithStationaryUp(grid, true);
        assertThat(grid.sceneLayout().getViewForPosition(8)).isNull();
        final int gridBindsBefore = gridAdapter.mBindCount;
        host(grid).scrollForInput(-20);
        assertThat(grid.sceneLayout().getViewForPosition(8)).isNotNull();
        assertThat(gridAdapter.mBindCount).isEqualTo(gridBindsBefore);

        // 3. GridPatternView (tall 6-row pattern group so entering tiles lie INSIDE the group!):
        mRoot.removeAllViews();
        final ProbeGridPatternView pattern = ProbeGridPatternView.createVertical(mActivity);
        final List<GridPatternItemDefinition> tallGroup = new ArrayList<>();
        // 2 columns x 6 rows (12 tiles per group; GridPatternItemDefinition(top, left, h, w)).
        for (int row = 0; row < 6; row++) {
            tallGroup.add(new GridPatternItemDefinition(row, 0, 1, 1));
            tallGroup.add(new GridPatternItemDefinition(row, 1, 1, 1));
        }
        pattern.addGridPatternGroupDefinition(tallGroup);
        final ColoredRowsAdapter patternAdapter =
                new ColoredRowsAdapter(24, VIEWPORT / 2, 150, Color.BLUE);
        pattern.setItemViewCacheSize(6);
        pattern.setAdapter(patternAdapter);
        pattern.setTouchPredictionEnabled(true);
        mount(pattern, VIEWPORT, VIEWPORT);
        // Compute exact top of tile 6 (row 3) so after -42 px drag it sits at y = 302 (> 300)!
        final View tile0 = pattern.sceneLayout().getViewForPosition(0);
        assertThat(tile0).isNotNull();
        final int tilePitch = tile0.getHeight() + pattern.sceneLayout().getCellSpacing();
        final int row3Start = 3 * tilePitch;
        final int targetScroll = row3Start - VIEWPORT - 2; // leaves tile 6 at y = 302 (> 300)
        host(pattern).scrollForInput(-(targetScroll - 42));
        driveFastDragAndDispatchVsync(pattern, true, -1, 10_000_000L);
        assertThat(pattern.getVisualDragPredictionOffsetPx()).isLessThan(-10f);
        assertThat(pattern.sceneLayout().getViewForPosition(6)).isNotNull();
        assertThat(renderToBitmap(pattern, VIEWPORT, VIEWPORT).getPixel(VIEWPORT / 4, VIEWPORT - 2))
                .isEqualTo(Color.BLUE);
        endDragWithStationaryUp(pattern, true);
        assertThat(pattern.sceneLayout().getViewForPosition(6)).isNull();

        // 4. MasonryGridView (SpatialLayoutManager, 2 columns, aspect 1.0 -> 150x150 tiles):
        mRoot.removeAllViews();
        final MasonryGridView<Adapter> masonry = new MasonryGridView<>(mActivity);
        masonry.setItemViewCacheSize(6);
        final ColoredAspectAdapter masonryAdapter = new ColoredAspectAdapter(24, 1.0f, Color.BLUE);
        masonry.setAdapter(masonryAdapter);
        masonry.setTouchPredictionEnabled(true);
        mount(masonry, VIEWPORT, VIEWPORT);
        // Scroll -106 -> after -42 drag, scrollY = 148: tiles 6..7 start at 450 - 148 = 302 (>
        // 300)!
        host(masonry).scrollForInput(-106);
        driveFastDragAndDispatchVsync(masonry, true, -1, 10_000_000L);
        assertThat(masonry.getVisualDragPredictionOffsetPx()).isLessThan(-10f);
        assertThat(masonry.sceneLayout().getViewForPosition(6)).isNotNull();
        assertThat(masonry.getLastVisiblePosition()).isEqualTo(5);
        assertThat(renderToBitmap(masonry, VIEWPORT, VIEWPORT).getPixel(VIEWPORT / 4, VIEWPORT - 2))
                .isEqualTo(Color.BLUE);
        endDragWithStationaryUp(masonry, true);
        assertThat(masonry.sceneLayout().getViewForPosition(6)).isNull();
        final int masonryBindsBefore = masonryAdapter.mBindCount;
        host(masonry).scrollForInput(-20);
        assertThat(masonry.sceneLayout().getViewForPosition(6)).isNotNull();
        assertThat(masonryAdapter.mBindCount).isEqualTo(masonryBindsBefore);

        // 5. JustifiedGridView (SpatialLayoutManager, aspect 2.0 -> 1 item per row = 150 px tall):
        mRoot.removeAllViews();
        final JustifiedGridView<Adapter> justified = new JustifiedGridView<>(mActivity);
        justified.setTargetRowHeight(150);
        justified.setItemViewCacheSize(6);
        final ColoredAspectAdapter justifiedAdapter =
                new ColoredAspectAdapter(24, 2.0f, Color.BLUE);
        justified.setAdapter(justifiedAdapter);
        justified.setTouchPredictionEnabled(true);
        mount(justified, VIEWPORT, VIEWPORT);
        host(justified).scrollForInput(-106);
        driveFastDragAndDispatchVsync(justified, true, -1, 10_000_000L);
        assertThat(justified.getVisualDragPredictionOffsetPx()).isLessThan(-10f);
        assertThat(justified.sceneLayout().getViewForPosition(3)).isNotNull();
        assertThat(justified.getLastVisiblePosition()).isEqualTo(2);
        assertThat(
                        renderToBitmap(justified, VIEWPORT, VIEWPORT)
                                .getPixel(VIEWPORT / 2, VIEWPORT - 2))
                .isEqualTo(Color.BLUE);
        endDragWithStationaryUp(justified, true);
        assertThat(justified.sceneLayout().getViewForPosition(3)).isNull();
        final int justifiedBindsBefore = justifiedAdapter.mBindCount;
        host(justified).scrollForInput(-20);
        assertThat(justified.sceneLayout().getViewForPosition(3)).isNotNull();
        assertThat(justifiedAdapter.mBindCount).isEqualTo(justifiedBindsBefore);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void
            pinnedStickyHeadingVisualDelta_exactLockstepAcrossPushNaturalStartAndPushedReturn() {
        final ProbeGridPatternView pattern = ProbeGridPatternView.createVertical(mActivity);
        final SectionAdapter sections = new SectionAdapter(4, false);
        // Section 0: header (height 60) + 4 rows of 1 item (each row 100 px) -> occupiedEnd = 460.
        // Push starts when leading = 460 - 60 = 400. Section 1 starts at 460.
        final List<GridPatternItemDefinition> singleRow = new ArrayList<>();
        singleRow.add(new GridPatternItemDefinition(0, 0, 1, 1));
        sections.insertSection(0, new ColoredRowsAdapter(5, VIEWPORT, 100, Color.DKGRAY));
        sections.insertSection(1, new ColoredRowsAdapter(8, VIEWPORT, 100, Color.LTGRAY));
        final OverlayColorDecoration overlay = new OverlayColorDecoration(Color.GREEN);
        pattern.setAdapter(sections);
        pattern.setSectionLayoutLookup(
                child -> SectionLayout.rows().withPinnedHeader(60).withDecoration(overlay));
        pattern.setTouchPredictionEnabled(true);
        mount(pattern, VIEWPORT, VIEWPORT);

        // Find exact section 1 header start coordinate by inspecting layout.
        // Section 0: header (60) + 4 body rows (each 100? With rows(), each row is square unless
        // stretchRatio changes -> width=300, height=300!). Let's verify actual section 0 end:
        final View sec0HeaderInitial = pattern.sceneLayout().getViewForPosition(0);
        assertThat(sec0HeaderInitial).isNotNull();
        final int headerHeight = sec0HeaderInitial.getHeight();
        assertThat(headerHeight).isEqualTo(60);
        final View firstBody = pattern.sceneLayout().getViewForPosition(1);
        assertThat(firstBody).isNotNull();
        final int bodyRowHeight = firstBody.getHeight();
        final int spacing = pattern.sceneLayout().getCellSpacing();
        // Section 0 has 1 header + 4 body rows separated by 4 gaps of `spacing` (8 px in XML).
        final int sec0OccupiedEnd = headerHeight + 4 * bodyRowHeight + 4 * spacing;
        final int sec1NaturalStart = sec0OccupiedEnd + spacing;
        final int pushLeading = sec0OccupiedEnd - headerHeight;

        // Scenario 1 (Push-through): pinned at 0, 5 px before push (leading = pushLeading - 5).
        // Under renderOffset = -15f, predictedLeading = pushLeading + 10 -> heading delta = -10f
        // (sits at [-10, 50] right above incoming section 1 header at [50, 110], 0 px collision!).
        host(pattern).scrollForInput(-(pushLeading - 5));
        final View pinned1 = pattern.sceneLayout().getPinnedHeading();
        assertThat(pinned1).isNotNull();
        assertThat(pinned1.getTop()).isZero();
        assertThat(pattern.sceneLayout().getPinnedHeadingVisualDelta(-15f)).isEqualTo(-10f);
        // Verify drawChild AND SectionDecorations overlay cutout lock to exact partial push!
        final Bitmap pushBmp = Bitmap.createBitmap(VIEWPORT, VIEWPORT, Bitmap.Config.ARGB_8888);
        host(pattern).scrollForInput(+42);
        driveFastDragAndDispatchVsync(pattern, true, -1, 10_000_000L);
        final float livePushOffset = pattern.getVisualDragPredictionOffsetPx();
        assertThat(livePushOffset).isLessThan(-10f);
        final float expectedPushDelta =
                pattern.sceneLayout().getPinnedHeadingVisualDelta(livePushOffset);
        assertThat(expectedPushDelta).isCloseTo(livePushOffset + 5f, within(0.1f));
        final View livePinned = pattern.sceneLayout().getPinnedHeading();
        assertThat(livePinned).isNotNull();
        pattern.mChildCanvasDy.clear();
        pattern.draw(new RecordingCanvas());
        assertThat(pattern.mChildCanvasDy.get(livePinned))
                .isCloseTo(expectedPushDelta, within(0.05f));
        // Overlay decoration cutout must leave shifted heading [0, shiftedHeadingBottom) free of
        // green overlay, leave the inter-section gap [shiftedHeadingBottom, +spacing) clear, and
        // paint green right inside section 1 below the gap!
        pattern.draw(new Canvas(pushBmp));
        final int shiftedHeadingBottom = (int) Math.floor(headerHeight + expectedPushDelta);
        assertThat(pushBmp.getPixel(VIEWPORT / 2, shiftedHeadingBottom - 2))
                .isNotEqualTo(Color.GREEN);
        assertThat(pushBmp.getPixel(VIEWPORT / 2, shiftedHeadingBottom + 2))
                .isNotEqualTo(Color.GREEN);
        assertThat(pushBmp.getPixel(VIEWPORT / 2, shiftedHeadingBottom + spacing + 2))
                .isEqualTo(Color.GREEN);
        endDragCancel(pattern);

        // Scenario 2 (Natural-start unpin): section 1 header pinned 5 px past its natural start
        // (leading = sec1NaturalStart + 5). Under renderOffset = +15f -> heading delta = +10f
        // (unpins to [10, 70] right above its body at 70, 0 px gap!).
        final int currentOffset = (int) pattern.getScrollOffsetPixels();
        host(pattern).scrollForInput(-(sec1NaturalStart + 5 - currentOffset));
        final View pinnedSec1 = pattern.sceneLayout().getPinnedHeading();
        assertThat(pinnedSec1).isNotNull();
        assertThat(pinnedSec1.getTop()).isZero();
        assertThat(pattern.sceneLayout().getPinnedHeadingVisualDelta(+15f)).isEqualTo(+10f);

        // Scenario 3 (Pushed-return): section 0 header pushed 5 px off top (leading = pushLeading +
        // 5, mStickyStart = -5). Under renderOffset = +15f -> heading delta = +5f (returns cleanly
        // to [0, 60], 0 px detachment!).
        final int offsetBefore3 = (int) pattern.getScrollOffsetPixels();
        host(pattern).scrollForInput(offsetBefore3 - (pushLeading + 5));
        final View pushedSec0 = pattern.sceneLayout().getPinnedHeading();
        assertThat(pushedSec0).isNotNull();
        assertThat(pushedSec0.getTop()).isEqualTo(-5);
        assertThat(pattern.sceneLayout().getPinnedHeadingVisualDelta(+15f)).isEqualTo(+5f);
    }

    @Test
    public void stationaryHoldStaleTimestampsAndMicroReversal_decayCleanlyAndRejectOverflow() {
        // 1. Hardware-suppressed stationary hold: 1 follow-up VSYNC clears prediction to 0f and
        // stops scheduling further VSYNC frames!
        final ProbeListView list = ProbeListView.create(mActivity, true, false);
        list.setAdapter(new CountingRowsAdapter(30, VIEWPORT, CELL_SIZE));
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
    public void highRateIntraVsyncReversal_doesNotJamAdjacentPrefetch() {
        final ProbeListView list = ProbeListView.create(mActivity, true, false);
        final TrackingRowsAdapter adapter = new TrackingRowsAdapter(40, VIEWPORT, CELL_SIZE);
        list.setItemViewCacheSize(4);
        list.setItemPrefetchEnabled(true);
        list.setTouchPredictionEnabled(true);
        list.setAdapter(adapter);
        mount(list, VIEWPORT, VIEWPORT);
        host(list).scrollForInput(-1_040); // mOffset = -40 (row 10 at [-40, 60], 11..13 visible)
        adapter.mBoundPositions.clear();

        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        // Anchor synthetic pointer + VSYNC timestamps on Robolectric's uptimeMillis timeline so
        // pointer-to-VSYNC delta is exact (0 jitter) and aligns with
        // ScrollAnimator.defaultNowNanos.
        final long baseMs = SystemClock.uptimeMillis();
        long tMs = baseMs;
        float y = 250f;
        dispatchPointer(list, baseMs, tMs, MotionEvent.ACTION_DOWN, 150f, y);
        // Drag UP -35 px (scroll = 1075, mOffset = -75, mNextCellOffset = 325 <= 300 + 35) + VSYNC
        // 1 -> arms forward prefetch!
        tMs += PACKET_240HZ_MS;
        y -= (slop + 11f);
        dispatchPointer(list, baseMs, tMs, MotionEvent.ACTION_MOVE, 150f, y);
        for (int i = 0; i < 4; i++) {
            tMs += PACKET_240HZ_MS;
            y -= 6f;
            dispatchPointer(list, baseMs, tMs, MotionEvent.ACTION_MOVE, 150f, y);
        }
        final long vsync1 = tMs * 1_000_000L;
        host(list)
                .mVsyncScheduler
                .dispatchFrameForTest(vsync1 + 8_000_000L, vsync1, vsync1 + 50_000_000L);
        // Before idling prefetch, inject 4 intra-VSYNC 240 Hz opposite-direction moves (+10 px
        // each = +40 px total -> scroll = 1035, mOffset = -35, so mOffset + 40 = +5 > 0 approaches
        // row 9!). Sample 2 flips mConfirmedDirection and samples 3 & 4 reset
        // shouldCancelOnReversal back to false!
        for (int i = 0; i < 4; i++) {
            tMs += PACKET_240HZ_MS;
            y += 10f;
            dispatchPointer(list, baseMs, tMs, MotionEvent.ACTION_MOVE, 150f, y);
        }
        assertThat(host(list).mTrajectoryPredictor.confirmedDirection()).isEqualTo(+1);
        assertThat(host(list).mTrajectoryPredictor.shouldCancelOnReversal()).isFalse();

        adapter.mBoundPositions.clear();
        final long vsync2 = tMs * 1_000_000L;
        host(list)
                .mVsyncScheduler
                .dispatchFrameForTest(vsync2 + 8_000_000L, vsync2, vsync2 + 50_000_000L);
        // Prevent the follow-up prediction-decay VSYNC callback (frame N+1) from firing ahead of
        // frame N's post-traversal ReadyHosts prefetch task when idling Robolectric's Looper.
        host(list).mVsyncScheduler.cancel();
        shadowOf(Looper.getMainLooper()).idle();

        // AdjacentPrefetch must have cancelled the stale forward direction and prefetched row 9!
        final int expectedBackwardPrefetch = list.getFirstVisiblePosition() - 1;
        assertThat(expectedBackwardPrefetch).isEqualTo(9);
        assertThat(adapter.mBoundPositions).contains(expectedBackwardPrefetch);
        endDragCancel(list);
    }

    @Test
    public void nestedCoordinatorDeferredConsumption_andCoalescedFlingEdgeDisallowLifecycle() {
        // 1. CoordinatorLayout-style nested parent: consumes 0 on Move 1 and 100% on Move 2 in
        // onNestedPreScroll -> prediction stays strictly 0f on BOTH moves and unbuffered dispatch
        // is never requested!
        final DeferredNestedParent coordParent = new DeferredNestedParent(mActivity);
        final ProbeListView nestedList = ProbeListView.create(mActivity, true, false);
        nestedList.setAdapter(new CountingRowsAdapter(30, VIEWPORT, CELL_SIZE));
        nestedList.setTouchPredictionEnabled(true);
        coordParent.addView(nestedList, VIEWPORT, VIEWPORT);
        mRoot.addView(coordParent, VIEWPORT, VIEWPORT);
        layoutExact(coordParent, VIEWPORT, VIEWPORT);

        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        long downTime = SystemClock.uptimeMillis();
        long eventTime = downTime;
        float y = 260f;
        dispatchPointer(nestedList, downTime, eventTime, MotionEvent.ACTION_DOWN, 150f, y);
        eventTime += PACKET_240HZ_MS;
        y -= (slop + 12f);
        dispatchPointer(nestedList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
        assertThat(coordParent.mPreScrollCalls).isEqualTo(1);
        assertThat(nestedList.getVisualDragPredictionOffsetPx()).isZero();
        assertThat(host(nestedList).mTouchCoordinator.wasUnbufferedRequestedThisGestureForTest())
                .isFalse();

        eventTime += PACKET_240HZ_MS;
        y -= 16f;
        dispatchPointer(nestedList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
        assertThat(coordParent.mPreScrollCalls).isEqualTo(2);
        assertThat(nestedList.getVisualDragPredictionOffsetPx()).isZero();
        endDragCancel(nestedList);

        // 2. ACTION_UP real fling immediately after pending coalesced drag (no stationary hold):
        // pending drag pixels flush first AND fling transitions to ScrollState.settling!
        mRoot.removeAllViews();
        final ProbeListView flingList = ProbeListView.create(mActivity, true, false);
        flingList.setAdapter(new CountingRowsAdapter(40, VIEWPORT, CELL_SIZE));
        flingList.setTouchPredictionEnabled(true);
        mount(flingList, VIEWPORT, VIEWPORT);

        downTime = SystemClock.uptimeMillis() + 50L;
        eventTime = downTime;
        y = 280f;
        dispatchPointer(flingList, downTime, eventTime, MotionEvent.ACTION_DOWN, 150f, y);
        eventTime += PACKET_240HZ_MS;
        y -= (slop + 18f);
        dispatchPointer(flingList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
        for (int i = 0; i < 4; i++) {
            eventTime += PACKET_240HZ_MS;
            y -= 20f;
            dispatchPointer(flingList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
        }
        // Still before VSYNC: offset hasn't moved yet.
        assertThat(flingList.getScrollOffsetPixels()).isZero();
        eventTime += PACKET_240HZ_MS;
        dispatchPointer(flingList, downTime, eventTime, MotionEvent.ACTION_UP, 150f, y);
        // Pending drag flushed before onFling AND real fling started!
        assertThat(flingList.getScrollOffsetPixels()).isGreaterThan(50L);
        assertThat(host(flingList).currentScrollState()).isEqualTo(ScrollState.settling);
        assertThat(flingList.getVisualDragPredictionOffsetPx()).isZero();
        flingList.stopScroll();

        // 3. Coalesced vs sync EdgeEffect pull parity + mid-drag requestDisallowInterceptTouchEvent
        // flushes ONCE with zero double pull!
        mRoot.removeAllViews();
        final ProbeListView syncEdge = ProbeListView.create(mActivity, true, false);
        final ProbeListView coalEdge = ProbeListView.create(mActivity, true, false);
        syncEdge.setAdapter(new CountingRowsAdapter(10, VIEWPORT, CELL_SIZE));
        coalEdge.setAdapter(new CountingRowsAdapter(10, VIEWPORT, CELL_SIZE));
        syncEdge.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        coalEdge.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        final RecordingEdgeEffect[] syncFx = new RecordingEdgeEffect[1];
        final RecordingEdgeEffect[] coalFx = new RecordingEdgeEffect[1];
        syncEdge.setEdgeEffectFactory(
                (h, e) -> (syncFx[0] = new RecordingEdgeEffect(h.getContext())));
        coalEdge.setEdgeEffectFactory(
                (h, e) -> (coalFx[0] = new RecordingEdgeEffect(h.getContext())));
        coalEdge.setTouchPredictionEnabled(true);
        mount(syncEdge, VIEWPORT, VIEWPORT);
        mount(coalEdge, VIEWPORT, VIEWPORT);

        downTime = SystemClock.uptimeMillis() + 100L;
        eventTime = downTime;
        y = 20f;
        dispatchPointer(syncEdge, downTime, eventTime, MotionEvent.ACTION_DOWN, 90f, y);
        dispatchPointer(coalEdge, downTime, eventTime, MotionEvent.ACTION_DOWN, 90f, y);
        eventTime += PACKET_240HZ_MS;
        y += (slop + 12f);
        dispatchPointer(syncEdge, downTime, eventTime, MotionEvent.ACTION_MOVE, 90f, y);
        dispatchPointer(coalEdge, downTime, eventTime, MotionEvent.ACTION_MOVE, 90f, y);
        eventTime += PACKET_240HZ_MS;
        y += 18f;
        dispatchPointer(syncEdge, downTime, eventTime, MotionEvent.ACTION_MOVE, 90f, y);
        dispatchPointer(coalEdge, downTime, eventTime, MotionEvent.ACTION_MOVE, 90f, y);
        final long edgeVsync = eventTime * 1_000_000L;
        host(coalEdge)
                .mVsyncScheduler
                .dispatchFrameForTest(edgeVsync + 8_000_000L, edgeVsync, edgeVsync + 6_000_000L);
        assertThat(coalFx[0]).isNotNull();
        assertThat(syncFx[0]).isNotNull();
        assertThat(coalFx[0].mTotalDelta).isCloseTo(syncFx[0].mTotalDelta, within(1e-4f));
        assertThat(coalFx[0].mLastDisplacement)
                .isCloseTo(syncFx[0].mLastDisplacement, within(1e-4f));

        // Now accumulate more coalesced overscroll and call
        // requestDisallowInterceptTouchEvent(true)
        // mid-drag: must flush and pull ONCE (zero double pull on subsequent sync move or cancel!).
        coalFx[0].mPullCount = 0;
        coalFx[0].mTotalDelta = 0f;
        eventTime += PACKET_240HZ_MS;
        y += 15f;
        dispatchPointer(coalEdge, downTime, eventTime, MotionEvent.ACTION_MOVE, 90f, y);
        assertThat(coalFx[0].mPullCount).isZero();
        coalEdge.requestDisallowInterceptTouchEvent(true);
        assertThat(coalFx[0].mPullCount).isEqualTo(1);
        assertThat(coalFx[0].mTotalDelta).isCloseTo(15f / VIEWPORT, within(1e-4f));
        // Dispatching VSYNC or ACTION_CANCEL afterwards must NOT pull a second time!
        host(coalEdge)
                .mVsyncScheduler
                .dispatchFrameForTest(
                        edgeVsync + 16_000_000L, edgeVsync + 8_000_000L, edgeVsync + 14_000_000L);
        dispatchPointer(coalEdge, downTime, eventTime + 4L, MotionEvent.ACTION_CANCEL, 90f, y);
        assertThat(coalFx[0].mPullCount).isEqualTo(1);
        endDragCancel(syncEdge);

        // 4. setAdapter() and notifyDataSetChanged() mid-drag clear pending coalesced displacement
        // so the fresh adapter starts cleanly at offset 0 (NOT -30 px!).
        mRoot.removeAllViews();
        final ProbeListView resetList = ProbeListView.create(mActivity, true, false);
        final CountingRowsAdapter firstAdapter = new CountingRowsAdapter(30, VIEWPORT, CELL_SIZE);
        resetList.setAdapter(firstAdapter);
        resetList.setTouchPredictionEnabled(true);
        mount(resetList, VIEWPORT, VIEWPORT);

        downTime = SystemClock.uptimeMillis() + 200L;
        eventTime = downTime;
        y = 260f;
        dispatchPointer(resetList, downTime, eventTime, MotionEvent.ACTION_DOWN, 150f, y);
        eventTime += PACKET_240HZ_MS;
        y -= (slop + 30f);
        dispatchPointer(resetList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
        assertThat(resetList.getScrollOffsetPixels()).isZero();
        resetList.setAdapter(new CountingRowsAdapter(30, VIEWPORT, CELL_SIZE));
        layoutExact(resetList, VIEWPORT, VIEWPORT);
        assertThat(resetList.getScrollOffsetPixels()).isZero();
        endDragCancel(resetList);

        final CountingRowsAdapter notifyAdapter = new CountingRowsAdapter(30, VIEWPORT, CELL_SIZE);
        resetList.setAdapter(notifyAdapter);
        layoutExact(resetList, VIEWPORT, VIEWPORT);
        downTime = SystemClock.uptimeMillis() + 250L;
        eventTime = downTime;
        y = 260f;
        dispatchPointer(resetList, downTime, eventTime, MotionEvent.ACTION_DOWN, 150f, y);
        eventTime += PACKET_240HZ_MS;
        y -= (slop + 30f);
        dispatchPointer(resetList, downTime, eventTime, MotionEvent.ACTION_MOVE, 150f, y);
        notifyAdapter.notifyDataSetChanged();
        layoutExact(resetList, VIEWPORT, VIEWPORT);
        assertThat(resetList.getScrollOffsetPixels()).isZero();
        endDragCancel(resetList);
    }

    @Test
    public void viewPagerDirectionalHeadroomAndSingleShortCircular_clampExactly() {
        // 1. Single short item in circular ListView: cannot scroll, headroom = 0, prediction = 0f.
        final ProbeListView shortCircular = ProbeListView.create(mActivity, true, true);
        shortCircular.setAdapter(new CountingRowsAdapter(1, VIEWPORT, CELL_SIZE));
        shortCircular.setTouchPredictionEnabled(true);
        mount(shortCircular, VIEWPORT, VIEWPORT);
        assertThat(shortCircular.sceneLayout().getRemainingDragHeadroomPx(-1)).isZero();
        assertThat(shortCircular.sceneLayout().getRemainingDragHeadroomPx(+1)).isZero();
        driveFastDragAndDispatchVsync(shortCircular, true, -1, 10_000_000L);
        assertThat(shortCircular.getVisualDragPredictionOffsetPx()).isZero();
        endDragCancel(shortCircular);

        // 2. ViewPager ListView with asymmetric forward/back page distances:
        // Item 0 is 100 px, item 1 is 300 px, item 2 is 200 px; start at item 1 so back distance =
        // 100 px and forward distance = 300 px (asymmetric!).
        mRoot.removeAllViews();
        final ProbeListView pager = ProbeListView.create(mActivity, true, false, 0, true, null, 0);
        pager.setAdapter(new VariableHeightAdapter(new int[] {100, 300, 200, 200, 200}, VIEWPORT));
        pager.setTouchPredictionEnabled(true);
        mount(pager, VIEWPORT, VIEWPORT);
        host(pager).scrollForInput(-100); // anchor on item 1 (300 px tall): back=100, forward=300
        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        final long downTime = SystemClock.uptimeMillis() + 10L;
        long tMs = downTime;
        float y = 290f;
        dispatchPointer(pager, downTime, tMs, MotionEvent.ACTION_DOWN, 150f, y);
        // Cross slop and drag forward by 295 px (leaving strictly 5 px of forward page distance!).
        tMs += PACKET_240HZ_MS;
        y -= (slop + 26f);
        dispatchPointer(pager, downTime, tMs, MotionEvent.ACTION_MOVE, 150f, y);
        for (int i = 0; i < 9; i++) {
            tMs += PACKET_240HZ_MS;
            y -= 30f;
            dispatchPointer(pager, downTime, tMs, MotionEvent.ACTION_MOVE, 150f, y);
        }
        final long frameNanos = tMs * 1_000_000L;
        host(pager)
                .mVsyncScheduler
                .dispatchFrameForTest(
                        frameNanos + 10_000_000L, frameNanos, frameNanos + 6_000_000L);
        // Forward remaining page slack = 300 - 295 = 5 px -> prediction clamps strictly to -5f!
        assertThat(pager.sceneLayout().getRemainingDragHeadroomPx(-1)).isEqualTo(5);
        assertThat(pager.getVisualDragPredictionOffsetPx()).isEqualTo(-5f);
        // Reversing backward from -295 px has 100 - (-295) = 395 px headroom (NOT clamped to 0!).
        assertThat(pager.sceneLayout().getRemainingDragHeadroomPx(+1)).isEqualTo(395);
        endDragCancel(pager);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void
            cellDividerScrollAxisPaddingClip_preventsGutterBleedWhilePreservingBreadthOverhang() {
        final int padLeft = 20;
        final int padTop = 24;
        final int padRight = 20;
        final int padBottom = 24;
        final FullBreadthDivider divider = new FullBreadthDivider(Color.GREEN, VIEWPORT);
        final ProbeListView list =
                ProbeListView.create(mActivity, true, false, 6, false, divider, 6);
        list.setPadding(padLeft, padTop, padRight, padBottom);
        list.setClipToPadding(true);
        // Item height 94 + spacing 6 = 100 px pitch; after scroll -58 and -42 drag (total 100 px),
        // item 1 is at [24, 118], divider between item 0 and 1 sits at [18, 24], and divider
        // between item 1 and 2 sits at [118, 124].
        // Scroll -50 -> after -42 drag (total 92 px): item 0 ends at 24 + 94 - 92 = 26, so the
        // divider between item 0 and item 1 sits at y=[26, 32]! Under renderOffset < -10f, that
        // divider shifts up into [12, 20] inside top padding [0, 24) — MUST be clipped out!
        // Meanwhile divider between item 1 and item 2 sits at [126, 132], shifted to ~[112, 118],
        // and MUST still paint green across breadth padding x=5 (overhang preserved!).
        list.setAdapter(new ColoredRowsAdapter(20, VIEWPORT - padLeft - padRight, 94, Color.BLUE));
        list.setTouchPredictionEnabled(true);
        mount(list, VIEWPORT, VIEWPORT);

        host(list).scrollForInput(-50);
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        final float pred = list.getVisualDragPredictionOffsetPx();
        assertThat(pred).isLessThan(-10f);

        final Bitmap bmp = renderToBitmap(list, VIEWPORT, VIEWPORT);
        // Zero green divider bleed anywhere in top or bottom scroll-axis padding gutters!
        for (int y = 0; y < padTop; y++) {
            assertThat(bmp.getPixel(VIEWPORT / 2, y))
                    .as("scroll-axis top padding bleed at y=" + y)
                    .isNotEqualTo(Color.GREEN);
        }
        for (int y = VIEWPORT - padBottom; y < VIEWPORT; y++) {
            assertThat(bmp.getPixel(VIEWPORT / 2, y))
                    .as("scroll-axis bottom padding bleed at y=" + y)
                    .isNotEqualTo(Color.GREEN);
        }
        // Visible divider (between items 1 and 2, shifted by pred) STILL overhangs into left &
        // right breadth padding (x=5 and x=VIEWPORT-5)!
        final int shiftedVisibleDividerY = Math.round(129f + pred);
        assertThat(bmp.getPixel(VIEWPORT / 2, shiftedVisibleDividerY)).isEqualTo(Color.GREEN);
        assertThat(bmp.getPixel(5, shiftedVisibleDividerY)).isEqualTo(Color.GREEN);
        assertThat(bmp.getPixel(VIEWPORT - 5, shiftedVisibleDividerY)).isEqualTo(Color.GREEN);
        endDragCancel(list);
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
    public void stopScrollMidDrag_trimsGuardCellsWithoutAdvancingPendingCoalescedOffset() {
        // 1. ListView: materialize guard row 4 at y=302, buffer -20 px pending coalesced drag, then
        // call stopScroll() -> prediction clears, scroll offset stays at pre-stop committed offset,
        // guard row 4 detaches cleanly into mBound (reused on re-entry with 0 rebinds!).
        final ProbeListView list = ProbeListView.create(mActivity, true, false, 2, false, null, 0);
        final ColoredRowsAdapter listAdapter = new ColoredRowsAdapter(20, VIEWPORT, 98, Color.BLUE);
        list.setItemViewCacheSize(4);
        list.setAdapter(listAdapter);
        list.setTouchPredictionEnabled(true);
        mount(list, VIEWPORT, VIEWPORT);
        host(list).scrollForInput(-56);
        driveFastDragAndDispatchVsync(list, true, -1, 10_000_000L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isLessThan(-10f);
        assertThat(list.sceneLayout().getViewForPosition(4)).isNotNull();
        final long listOffsetBeforeStop = list.getScrollOffsetPixels();

        // Buffer pending coalesced drag move BEFORE calling stopScroll().
        final long listT =
                host(list)
                                .mTouchCoordinator
                                .touchPredictionControllerForTest()
                                .lastSampleTimeNanos()
                        / 1_000_000L;
        final float listY =
                host(list).mTouchCoordinator.touchPredictionControllerForTest().lastCoordPx();
        dispatchPointer(
                list,
                listT - 40L,
                listT + PACKET_240HZ_MS,
                MotionEvent.ACTION_MOVE,
                150f,
                listY - 20f);
        list.stopScroll();

        assertThat(list.getVisualDragPredictionOffsetPx()).isZero();
        assertThat(list.getScrollOffsetPixels()).isEqualTo(listOffsetBeforeStop);
        assertThat(list.sceneLayout().getViewForPosition(4)).isNull();
        final int listBindsBeforeReenter = listAdapter.mBindCount;
        host(list).scrollForInput(-20);
        assertThat(list.sceneLayout().getViewForPosition(4)).isNotNull();
        assertThat(listAdapter.mBindCount).isEqualTo(listBindsBeforeReenter);

        // 2. MasonryGridView (SpatialLayoutManager): same contract on stopScroll() mid-drag!
        mRoot.removeAllViews();
        final MasonryGridView<Adapter> masonry = new MasonryGridView<>(mActivity);
        masonry.setItemViewCacheSize(6);
        final ColoredAspectAdapter masonryAdapter = new ColoredAspectAdapter(24, 1.0f, Color.BLUE);
        masonry.setAdapter(masonryAdapter);
        masonry.setTouchPredictionEnabled(true);
        mount(masonry, VIEWPORT, VIEWPORT);
        host(masonry).scrollForInput(-106);
        driveFastDragAndDispatchVsync(masonry, true, -1, 10_000_000L);
        assertThat(masonry.getVisualDragPredictionOffsetPx()).isLessThan(-10f);
        assertThat(masonry.sceneLayout().getViewForPosition(6)).isNotNull();
        final long masonryOffsetBeforeStop = masonry.getScrollOffsetPixels();

        final long masonryT =
                host(masonry)
                                .mTouchCoordinator
                                .touchPredictionControllerForTest()
                                .lastSampleTimeNanos()
                        / 1_000_000L;
        final float masonryY =
                host(masonry).mTouchCoordinator.touchPredictionControllerForTest().lastCoordPx();
        dispatchPointer(
                masonry,
                masonryT - 40L,
                masonryT + PACKET_240HZ_MS,
                MotionEvent.ACTION_MOVE,
                150f,
                masonryY - 20f);
        masonry.stopScroll();

        assertThat(masonry.getVisualDragPredictionOffsetPx()).isZero();
        assertThat(masonry.getScrollOffsetPixels()).isEqualTo(masonryOffsetBeforeStop);
        assertThat(masonry.sceneLayout().getViewForPosition(6)).isNull();
        final int masonryBindsBeforeReenter = masonryAdapter.mBindCount;
        host(masonry).scrollForInput(-20);
        assertThat(masonry.sceneLayout().getViewForPosition(6)).isNotNull();
        assertThat(masonryAdapter.mBindCount).isEqualTo(masonryBindsBeforeReenter);
    }

    @Test
    public void
            singlePredictionPassPerVsync_andFreshViewPagerGestureStagesGuardCellsOnFirstFrame() {
        // 1. Stylus MotionPredictor.predict() is invoked STRICTLY ONCE per drag VSYNC (never
        // duplicated before & after layOutCells).
        final ProbeListView stylusList = ProbeListView.create(mActivity, true, false);
        stylusList.setAdapter(new CountingRowsAdapter(30, VIEWPORT, CELL_SIZE));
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

    private static void recordSingle(
            final TouchPredictionController controller,
            final ScrollTrajectoryPredictor predictor,
            final long timeMs,
            final int action,
            final float coordPx,
            final boolean vertical) {
        final MotionEvent event =
                MotionEvent.obtain(
                        timeMs,
                        timeMs,
                        action,
                        vertical ? 100f : coordPx,
                        vertical ? coordPx : 100f,
                        0);
        try {
            controller.recordMotionEvent(event, vertical, predictor);
        } finally {
            event.recycle();
        }
    }

    private void driveFastDragAndDispatchVsync(
            final AbstractAdapterView<?, ?> view,
            final boolean vertical,
            final int physicalDirection,
            final long presentationLeadNanos) {
        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        final long downTime = SystemClock.uptimeMillis();
        long eventTime = downTime;
        float pos = physicalDirection < 0 ? 280f : 20f;
        final float step = physicalDirection < 0 ? -6f : 6f;

        dispatchPointer(
                view,
                downTime,
                eventTime,
                MotionEvent.ACTION_DOWN,
                vertical ? 150f : pos,
                vertical ? pos : 150f);

        eventTime += PACKET_240HZ_MS;
        pos += physicalDirection < 0 ? -(slop + 6f) : (slop + 6f);
        dispatchPointer(
                view,
                downTime,
                eventTime,
                MotionEvent.ACTION_MOVE,
                vertical ? 150f : pos,
                vertical ? pos : 150f);

        for (int i = 0; i < 6; i++) {
            eventTime += PACKET_240HZ_MS;
            pos += step;
            dispatchPointer(
                    view,
                    downTime,
                    eventTime,
                    MotionEvent.ACTION_MOVE,
                    vertical ? 150f : pos,
                    vertical ? pos : 150f);
        }

        final long frameTimeNanos = eventTime * 1_000_000L;
        final long presentationNanos =
                presentationLeadNanos > 0L
                        ? frameTimeNanos + presentationLeadNanos
                        : frameTimeNanos;
        host(view)
                .mVsyncScheduler
                .dispatchFrameForTest(
                        presentationNanos, frameTimeNanos, frameTimeNanos + 6_000_000L);
    }

    private static void endDragCancel(final AbstractAdapterView<?, ?> view) {
        final long now = SystemClock.uptimeMillis();
        dispatchPointer(view, now, now, MotionEvent.ACTION_CANCEL, 150f, 150f);
    }

    private static void endDragWithStationaryUp(
            final AbstractAdapterView<?, ?> view, final boolean vertical) {
        final long lastMs =
                host(view)
                                .mTouchCoordinator
                                .touchPredictionControllerForTest()
                                .lastSampleTimeNanos()
                        / 1_000_000L;
        final float lastCoord =
                host(view).mTouchCoordinator.touchPredictionControllerForTest().lastCoordPx();
        final long holdMs = lastMs + 250L;
        dispatchPointer(
                view,
                lastMs - 40L,
                holdMs,
                MotionEvent.ACTION_MOVE,
                vertical ? 150f : lastCoord,
                vertical ? lastCoord : 150f);
        dispatchPointer(
                view,
                lastMs - 40L,
                holdMs + 4L,
                MotionEvent.ACTION_UP,
                vertical ? 150f : lastCoord,
                vertical ? lastCoord : 150f);
    }

    private static Bitmap renderToBitmap(final View view, final int width, final int height) {
        final Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        return bitmap;
    }

    private static void dispatchPointer(
            final View view,
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            view.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static void dispatchTwoPointerDown(final View view, final long eventTime) {
        final MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[2];
        props[0] = new MotionEvent.PointerProperties();
        props[0].id = 0;
        props[0].toolType = MotionEvent.TOOL_TYPE_FINGER;
        props[1] = new MotionEvent.PointerProperties();
        props[1].id = 1;
        props[1].toolType = MotionEvent.TOOL_TYPE_FINGER;

        final MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[2];
        coords[0] = new MotionEvent.PointerCoords();
        coords[0].x = 150f;
        coords[0].y = 150f;
        coords[0].pressure = 1f;
        coords[0].size = 1f;
        coords[1] = new MotionEvent.PointerCoords();
        coords[1].x = 180f;
        coords[1].y = 180f;
        coords[1].pressure = 1f;
        coords[1].size = 1f;

        final int action =
                MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        final MotionEvent event =
                MotionEvent.obtain(
                        eventTime - 20L,
                        eventTime,
                        action,
                        2,
                        props,
                        coords,
                        0,
                        0,
                        1f,
                        1f,
                        1,
                        0,
                        InputDevice.SOURCE_TOUCHSCREEN,
                        0);
        try {
            view.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static MotionEvent obtainTypedPointer(
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y,
            final int toolType) {
        final MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[1];
        props[0] = new MotionEvent.PointerProperties();
        props[0].id = 0;
        props[0].toolType = toolType;

        final MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[1];
        coords[0] = new MotionEvent.PointerCoords();
        coords[0].x = x;
        coords[0].y = y;
        coords[0].pressure = 1f;
        coords[0].size = 1f;

        final int source =
                toolType == MotionEvent.TOOL_TYPE_STYLUS
                        ? InputDevice.SOURCE_STYLUS
                        : InputDevice.SOURCE_TOUCHSCREEN;
        return MotionEvent.obtain(
                downTime, eventTime, action, 1, props, coords, 0, 0, 1f, 1f, 7, 0, source, 0);
    }

    private static boolean isMotionEventRecycled(final MotionEvent event) {
        try {
            event.recycle();
            return false;
        } catch (final RuntimeException alreadyRecycled) {
            return true;
        }
    }

    private void mount(final View view, final int width, final int height) {
        mRoot.addView(view, new FrameLayout.LayoutParams(width, height));
        layoutExact(view, width, height);
    }

    private static void layoutExact(final View view, final int width, final int height) {
        final int wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int hSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(wSpec, hSpec);
        view.layout(0, 0, width, height);
    }

    private static AbstractAdapterView<?, ?> host(final AbstractAdapterView<?, ?> view) {
        return view;
    }

    private static int sum(final List<Integer> values) {
        int total = 0;
        for (final int value : values) {
            total += value;
        }
        return total;
    }

    private static final class RecordingStylusBridge
            implements TouchPredictionController.StylusPredictorBridge {
        int mRecordCount;
        int mPredictCount;
        long mLastPredictTimeNanos;
        float mNextPredictedY;
        MotionEvent mLastReturnedEvent;

        @Override
        public boolean isPredictionAvailable(final int deviceId, final int source) {
            return true;
        }

        @Override
        public void record(final MotionEvent event) {
            mRecordCount++;
        }

        @Override
        public MotionEvent predict(final long predictionTimeNanos) {
            mPredictCount++;
            mLastPredictTimeNanos = predictionTimeNanos;
            mLastReturnedEvent =
                    obtainTypedPointer(
                            predictionTimeNanos / 1_000_000L,
                            predictionTimeNanos / 1_000_000L,
                            MotionEvent.ACTION_MOVE,
                            100f,
                            mNextPredictedY,
                            MotionEvent.TOOL_TYPE_STYLUS);
            return mLastReturnedEvent;
        }
    }

    private static final class FakeThermalSource implements ThermalGovernor.ThermalSignalSource {
        float mHeadroom = 0.20f;
        int mStatus = ThermalGovernor.STATUS_NONE;

        @Override
        public float getThermalHeadroom(final int forecastSeconds) {
            return mHeadroom;
        }

        @Override
        public int getCurrentThermalStatus() {
            return mStatus;
        }

        @Override
        public Map<Integer, Float> getThermalHeadroomThresholds() {
            return null;
        }
    }

    private static final class ActiveEdgeEffect extends EdgeEffect {
        private boolean mPulled;

        ActiveEdgeEffect(final Context context) {
            super(context);
        }

        @Override
        public void onPull(final float deltaDistance) {
            super.onPull(deltaDistance);
            mPulled = true;
        }

        @Override
        public void onPull(final float deltaDistance, final float displacement) {
            super.onPull(deltaDistance, displacement);
            mPulled = true;
        }

        @Override
        public boolean isFinished() {
            return !mPulled;
        }

        @Override
        public void finish() {
            mPulled = false;
            super.finish();
        }
    }

    private static final class ConsumingNestedParent extends FrameLayout {
        int mPreScrollCalls;

        ConsumingNestedParent(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(final View child, final View target, final int axes) {
            return (axes & View.SCROLL_AXIS_VERTICAL) != 0;
        }

        @Override
        public void onNestedPreScroll(
                final View target, final int dx, final int dy, final int[] consumed) {
            mPreScrollCalls++;
            consumed[1] = Integer.signum(dy) * Math.min(2, Math.abs(dy));
        }
    }

    private static final class PostScrollConsumingNestedParent extends FrameLayout {
        int mPostScrollCalls;

        PostScrollConsumingNestedParent(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(final View child, final View target, final int axes) {
            return (axes & View.SCROLL_AXIS_VERTICAL) != 0;
        }

        @Override
        public void onNestedScroll(
                final View target,
                final int dxConsumed,
                final int dyConsumed,
                final int dxUnconsumed,
                final int dyUnconsumed) {
            if (dyUnconsumed != 0) {
                mPostScrollCalls++;
            }
        }
    }

    private static final class DeferredNestedParent extends FrameLayout {
        int mPreScrollCalls;

        DeferredNestedParent(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(final View child, final View target, final int axes) {
            return (axes & View.SCROLL_AXIS_VERTICAL) != 0;
        }

        @Override
        public void onNestedPreScroll(
                final View target, final int dx, final int dy, final int[] consumed) {
            mPreScrollCalls++;
            if (mPreScrollCalls >= 2) {
                consumed[1] = dy;
            }
        }
    }

    private static final class RecordingEdgeEffect extends EdgeEffect {
        int mPullCount;
        float mTotalDelta;
        float mLastDisplacement;

        RecordingEdgeEffect(final Context context) {
            super(context);
        }

        @Override
        public void onPull(final float deltaDistance) {
            super.onPull(deltaDistance);
            mPullCount++;
            mTotalDelta += deltaDistance;
        }

        @Override
        public void onPull(final float deltaDistance, final float displacement) {
            super.onPull(deltaDistance, displacement);
            mPullCount++;
            mTotalDelta += deltaDistance;
            mLastDisplacement = displacement;
        }
    }

    private static final class OverlayColorDecoration implements SectionDecoration {
        private final Paint mPaint = new Paint();

        OverlayColorDecoration(final int color) {
            mPaint.setColor(color);
        }

        @Override
        public void drawBackground(final Canvas canvas, final SectionDrawBounds bounds) {}

        @Override
        public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {
            canvas.drawRect(
                    bounds.getLeft(),
                    bounds.getTop(),
                    bounds.getRight(),
                    bounds.getBottom(),
                    mPaint);
        }
    }

    private static final class FullBreadthDivider extends ColorDrawable {
        private final Paint mPaint = new Paint();
        private final int mHostWidth;

        FullBreadthDivider(final int color, final int hostWidth) {
            super(color);
            mPaint.setColor(color);
            mHostWidth = hostWidth;
        }

        @Override
        public void draw(final Canvas canvas) {
            final Rect b = getBounds();
            canvas.drawRect(0, b.top, mHostWidth, b.bottom, mPaint);
        }
    }

    private static final class ColoredRowsAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;
        private final int mColor;
        int mBindCount;

        ColoredRowsAdapter(final int count, final int width, final int height, final int color) {
            mCount = count;
            mWidth = width;
            mHeight = height;
            mColor = color;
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
            mBindCount++;
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setBackgroundColor(mColor);
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }
    }

    private static final class ColoredAspectAdapter extends BaseAdapter
            implements ItemAspectRatios {
        private final int mCount;
        private final float mRatio;
        private final int mColor;
        int mBindCount;

        ColoredAspectAdapter(final int count, final float ratio, final int color) {
            mCount = count;
            mRatio = ratio;
            mColor = color;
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
        public float getItemAspectRatio(final int position) {
            return mRatio;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBindCount++;
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setBackgroundColor(mColor);
            return view;
        }
    }

    private static final class TrackingRowsAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;
        final List<Integer> mBoundPositions = new ArrayList<>();

        TrackingRowsAdapter(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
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
            mBoundPositions.add(position);
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }
    }

    private static final class VariableHeightAdapter extends BaseAdapter {
        private final int[] mHeights;
        private final int mWidth;

        VariableHeightAdapter(final int[] heights, final int width) {
            mHeights = heights;
            mWidth = width;
        }

        @Override
        public int getCount() {
            return mHeights.length;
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
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeights[position]));
            return view;
        }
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

    private static final class RecordingCanvas extends Canvas {
        final List<Float> mTranslatedDx = new ArrayList<>();
        final List<Float> mTranslatedDy = new ArrayList<>();

        @Override
        public void translate(final float dx, final float dy) {
            if (dx != 0f) {
                mTranslatedDx.add(dx);
            }
            if (dy != 0f) {
                mTranslatedDy.add(dy);
            }
            super.translate(dx, dy);
        }
    }

    private static final class CountingRowsAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;
        int mBindCount;

        CountingRowsAdapter(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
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
            mBindCount++;
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }
    }

    private static final class IncrementalRowsAdapter extends IncrementalAdapter {
        private int mCount;
        private final int mWidth;
        private final int mHeight;

        IncrementalRowsAdapter(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
        }

        void insertAt(final int position, final int count) {
            mCount += count;
            notifyItemRangeInserted(position, count);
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
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }
    }

    private static final class AspectRatioRowsAdapter extends BaseAdapter
            implements ItemAspectRatios {
        private final int mCount;
        private final float mRatio;

        AspectRatioRowsAdapter(final int count, final float ratio) {
            mCount = count;
            mRatio = ratio;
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
        public float getItemAspectRatio(final int position) {
            return mRatio;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView != null ? convertView : new View(parent.getContext());
        }
    }

    private static final class ProbeListView extends ListView<Adapter> {
        private static boolean sVertical = true;
        private static boolean sCircular;
        private static int sSpacing;
        private static boolean sViewPager;
        private static Drawable sDivider;
        private static int sDividerSize;
        int mAnimationFramesRun;
        int mInvalidates;

        static ProbeListView create(
                final Context context, final boolean vertical, final boolean circular) {
            return create(context, vertical, circular, 0, false, null, 0);
        }

        static ProbeListView create(
                final Context context,
                final boolean vertical,
                final boolean circular,
                final int spacing,
                final boolean isViewPager,
                final Drawable divider,
                final int dividerSize) {
            sVertical = vertical;
            sCircular = circular;
            sSpacing = spacing;
            sViewPager = isViewPager;
            sDivider = divider;
            sDividerSize = dividerSize;
            return new ProbeListView(context);
        }

        private ProbeListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributeSet) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes attrs =
                    new LayoutManagerAttributes(
                            sCircular,
                            sViewPager,
                            sViewPager,
                            sViewPager ? 1 : 0,
                            sViewPager ? SnapPosition.start : SnapPosition.onScreen,
                            false,
                            sSpacing,
                            false,
                            false,
                            sVertical);
            final ListLayoutManager layout = new ListLayoutManager(this, this, recycler, attrs);
            return createAdapterViewInitializer(
                    context, sViewPager, recycler, layout, sVertical, sDivider, sDividerSize);
        }

        void resetCounts() {
            mAnimationFramesRun = 0;
            mInvalidates = 0;
        }

        @Override
        protected void onAnimationFrame() {
            mAnimationFramesRun++;
            super.onAnimationFrame();
        }

        @Override
        public void invalidate() {
            mInvalidates++;
            super.invalidate();
        }
    }

    private static final class ProbeGridView extends GridView<Adapter> {
        private static int sColumns = 2;
        private static int sSpacing;

        static ProbeGridView create(final Context context, final int columns) {
            return create(context, columns, 0);
        }

        static ProbeGridView create(final Context context, final int columns, final int spacing) {
            sColumns = columns;
            sSpacing = spacing;
            return new ProbeGridView(context);
        }

        private ProbeGridView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<Group> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final GridLayoutManagerAttributes attrs =
                    new GridLayoutManagerAttributes(
                            sColumns,
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            sSpacing,
                            false,
                            false,
                            true,
                            false,
                            false,
                            false,
                            false);
            final GridLayoutManager layout = new GridLayoutManager(this, this, recycler, attrs);
            return createAdapterViewInitializer(
                    context, false, recycler, layout, true, (Drawable) null, 0);
        }
    }

    private static final class ProbeGridPatternView extends GridPatternView<Adapter> {
        final Map<View, Float> mChildCanvasDy = new IdentityHashMap<>();

        static ProbeGridPatternView createVertical(final Context context) {
            try (XmlResourceParser parser =
                    context.getResources()
                            .getLayout(mobi.parchment.test.R.layout.sticky_pattern_vertical)) {
                int event = parser.getEventType();
                while (event != XmlPullParser.START_TAG && event != XmlPullParser.END_DOCUMENT) {
                    event = parser.next();
                }
                return new ProbeGridPatternView(context, Xml.asAttributeSet(parser));
            } catch (final Exception failure) {
                throw new AssertionError("Failed to parse vertical pattern attributes", failure);
            }
        }

        private ProbeGridPatternView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        @Override
        protected boolean drawChild(final Canvas canvas, final View child, final long drawingTime) {
            if (canvas instanceof RecordingCanvas) {
                final RecordingCanvas rc = (RecordingCanvas) canvas;
                final int before = rc.mTranslatedDy.size();
                final boolean drawn = super.drawChild(canvas, child, drawingTime);
                float totalDy = 0f;
                for (int i = before; i < rc.mTranslatedDy.size(); i++) {
                    totalDy += rc.mTranslatedDy.get(i);
                }
                mChildCanvasDy.put(child, totalDy - child.getTop());
                return drawn;
            }
            return super.drawChild(canvas, child, drawingTime);
        }
    }
}
