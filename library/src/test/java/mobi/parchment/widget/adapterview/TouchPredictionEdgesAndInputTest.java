// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.BaseAdapter;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TouchPredictionEdgesAndInputTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void collectionEdgesCoversPullStretchReleaseAbsorbDrawPaddingAndOrientationFlip() {
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        list.setAdapter(SharedTestAdapters.FixedRows.stable(12, 200, 100));
        list.setPadding(8, 12, 8, 12);
        list.setClipToPadding(true);
        list.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 300);

        final AbstractAdapterView<?, ?> host = list;
        final AtomicInteger created = new AtomicInteger();
        final CollectionEdges edges =
                new CollectionEdges(
                        host,
                        true,
                        (v, gravity) -> {
                            created.incrementAndGet();
                            return new EdgeEffect(v.getContext());
                        });

        // Pull leading & trailing with touch & null touch, test releaseStretch, draw, release,
        // absorb, finish.
        final MotionEvent touch =
                MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_MOVE, 100f, 150f, 0);
        edges.pull(0, touch); // no-op
        edges.pull(-60, touch);
        edges.pull(60, null);
        assertEquals(2, created.get());
        edges.isActive();

        // releaseStretch partially & completely consumes stretch on API 31+.
        edges.releaseStretch(0, touch);
        edges.releaseStretch(30, touch);
        edges.releaseStretch(200, null);
        edges.releaseStretch(-30, touch);

        final Canvas canvas = new Canvas(Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888));
        edges.draw(canvas);
        edges.release();
        edges.absorb(0, 1000);
        edges.absorb(-40, 0);
        edges.absorb(-40, 1200);
        edges.absorb(40, 1200);
        edges.draw(canvas);
        edges.finish();

        // Horizontal host with clipToPadding=false covers horizontal draw & displacement paths!
        final SharedTestViews.HorizontalListView hList =
                new SharedTestViews.HorizontalListView(mActivity);
        hList.setAdapter(SharedTestAdapters.FixedRows.stable(12, 100, 200));
        hList.setClipToPadding(false);
        hList.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, hList, 300, 200);
        final CollectionEdges hEdges =
                new CollectionEdges(hList, true, null); // orientation flips true -> false!
        hEdges.pull(-50, touch);
        hEdges.pull(50, Float.NaN, true);
        hEdges.draw(canvas);
        hEdges.release();
        hEdges.finish();
        touch.recycle();
    }

    private static MotionEvent stylusEvent(
            final long timeMs, final int action, final float x, final float y) {
        final MotionEvent.PointerProperties prop = new MotionEvent.PointerProperties();
        prop.id = 0;
        prop.toolType = MotionEvent.TOOL_TYPE_STYLUS;
        final MotionEvent.PointerCoords coord = new MotionEvent.PointerCoords();
        coord.x = x;
        coord.y = y;
        return MotionEvent.obtain(
                0L,
                timeMs,
                action,
                1,
                new MotionEvent.PointerProperties[] {prop},
                new MotionEvent.PointerCoords[] {coord},
                0,
                0,
                1f,
                1f,
                7,
                0,
                InputDevice.SOURCE_STYLUS,
                0);
    }

    @Test
    public void touchPredictionControllerCoversRingBufferStylusDecelBrakingAndGuards() {
        final TouchPredictionController ctrl = new TouchPredictionController(mActivity);
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(8);

        // Static helpers: velocityGateGain, computeMaxHorizonNanos, safeAddNanos.
        assertEquals(0.0, TouchPredictionController.velocityGateGain(Double.NaN), 0.0);
        assertEquals(0.0, TouchPredictionController.velocityGateGain(100.0), 0.0);
        assertEquals(1.0, TouchPredictionController.velocityGateGain(600.0), 0.0);
        assertTrue(TouchPredictionController.velocityGateGain(300.0) > 0.4);
        assertEquals(
                TouchPredictionController.MAX_HORIZON_NANOS,
                TouchPredictionController.computeMaxHorizonNanos(0L));
        assertTrue(
                TouchPredictionController.computeMaxHorizonNanos(4_000_000L)
                        < TouchPredictionController.MAX_HORIZON_NANOS);
        assertEquals(10L, TouchPredictionController.safeAddNanos(10L, 0L));
        assertEquals(
                Long.MAX_VALUE, TouchPredictionController.safeAddNanos(Long.MAX_VALUE - 5L, 10L));
        assertEquals(15L, TouchPredictionController.safeAddNanos(10L, 5L));

        assertTrue(ctrl.isHoldStale(100L));
        assertThrows(IndexOutOfBoundsException.class, () -> ctrl.sampleTimeNanosAt(0));
        assertThrows(IndexOutOfBoundsException.class, () -> ctrl.sampleCoordPxAt(0));
        ctrl.recordMotionEvent(null, true, predictor);

        // High-speed finger drag with > CAPACITY samples (wraps ring buffer!).
        final MotionEvent down = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_DOWN, 50f, 500f, 0);
        ctrl.recordMotionEvent(down, true, predictor);
        down.recycle();
        float y = 500f;
        for (int i = 1; i <= 36; i++) {
            y -= 20f;
            final MotionEvent mv =
                    MotionEvent.obtain(0L, 10L + i * 8L, MotionEvent.ACTION_MOVE, 50f, y, 0);
            ctrl.recordMotionEvent(mv, true, predictor);
            mv.recycle();
        }
        assertEquals(TouchPredictionController.CAPACITY, ctrl.sampleCount());
        assertTrue(ctrl.hasSample() && ctrl.hasFedPredictor());
        assertTrue(ctrl.sampleTimeNanosAt(0) < ctrl.lastSampleTimeNanos());
        assertTrue(Float.isFinite(ctrl.sampleCoordPxAt(0)));
        final long lastT = ctrl.lastSampleTimeNanos();
        assertFalse(ctrl.isHoldStale(lastT + 1_000_000L));
        assertTrue(ctrl.isHoldStale(lastT - 1L));
        assertTrue(ctrl.isHoldStale(lastT + 20_000_000L));

        // computePredictionOffset: valid prediction + guard rejections (stale, headroom=0, opposite
        // dir, postVsync lead).
        final float pred =
                ctrl.computePredictionOffset(
                        lastT, lastT + 8_000_000L, 16_666_667L, 1f, predictor, 50, -1);
        assertTrue(pred < 0f && pred >= -50f);
        assertEquals(
                0f,
                ctrl.computePredictionOffset(
                        lastT, lastT + 8_000_000L, 16_666_667L, 1f, predictor, 0, -1),
                0f);
        assertEquals(
                0f,
                ctrl.computePredictionOffset(
                        lastT, lastT + 8_000_000L, 16_666_667L, 1f, predictor, 50, 1),
                0f);
        assertEquals(
                0f,
                ctrl.computePredictionOffset(lastT, lastT - 1L, 16_666_667L, 1f, predictor, 50, -1),
                0f);
        assertEquals(
                0f,
                ctrl.computePredictionOffset(
                        lastT - 50_000_000L,
                        lastT + 8_000_000L,
                        16_666_667L,
                        1f,
                        predictor,
                        50,
                        -1),
                0f);
        assertEquals(
                0f,
                ctrl.computePredictionOffset(
                        lastT + 50_000_000L,
                        lastT + 55_000_000L,
                        16_666_667L,
                        1f,
                        predictor,
                        50,
                        -1),
                0f);

        // Deceleration braking path (slow down while continuing in same direction).
        for (int i = 1; i <= 4; i++) {
            y -= Math.max(1f, 6f - i);
            final MotionEvent mv =
                    MotionEvent.obtain(0L, 300L + i * 8L, MotionEvent.ACTION_MOVE, 50f, y, 0);
            ctrl.recordMotionEvent(mv, true, predictor);
            mv.recycle();
        }
        ctrl.computePredictionOffset(
                ctrl.lastSampleTimeNanos(),
                ctrl.lastSampleTimeNanos() + 8_000_000L,
                16_666_667L,
                1f,
                predictor,
                50,
                -1);

        // Stylus prediction bridge (aligned prediction, opposite prediction, terminal UP
        // forwarding).
        final float[] predictedY = {200f};
        final AtomicInteger stylusRecorded = new AtomicInteger();
        ctrl.setStylusPredictorForTest(
                new TouchPredictionController.StylusPredictorBridge() {
                    @Override
                    public boolean isPredictionAvailable(final int deviceId, final int source) {
                        return true;
                    }

                    @Override
                    public void record(final MotionEvent event) {
                        stylusRecorded.incrementAndGet();
                    }

                    @Override
                    public MotionEvent predict(final long predictionTimeNanos) {
                        return stylusEvent(
                                predictionTimeNanos / 1_000_000L,
                                MotionEvent.ACTION_MOVE,
                                50f,
                                predictedY[0]);
                    }
                });
        assertTrue(ctrl.isStylusPredictorInstantiated());
        predictor.reset();
        final MotionEvent sDown = stylusEvent(1000L, MotionEvent.ACTION_DOWN, 50f, 300f);
        final MotionEvent sMove1 = stylusEvent(1008L, MotionEvent.ACTION_MOVE, 50f, 270f);
        final MotionEvent sMove2 = stylusEvent(1016L, MotionEvent.ACTION_MOVE, 50f, 240f);
        ctrl.recordMotionEvent(sDown, true, predictor);
        ctrl.recordMotionEvent(sMove1, true, predictor);
        ctrl.recordMotionEvent(sMove2, true, predictor);
        assertEquals(MotionEvent.TOOL_TYPE_STYLUS, ctrl.lastToolType());
        assertTrue(
                ctrl.computePredictionOffset(
                                ctrl.lastSampleTimeNanos(),
                                ctrl.lastSampleTimeNanos() + 8_000_000L,
                                16_666_667L,
                                1f,
                                predictor,
                                100,
                                -1)
                        < 0f);
        // Opposite stylus prediction returns 0.
        predictedY[0] = 400f;
        assertEquals(
                0f,
                ctrl.computePredictionOffset(
                        ctrl.lastSampleTimeNanos(),
                        ctrl.lastSampleTimeNanos() + 8_000_000L,
                        16_666_667L,
                        1f,
                        predictor,
                        100,
                        -1),
                0f);
        final MotionEvent sUp = stylusEvent(1024L, MotionEvent.ACTION_UP, 50f, 240f);
        ctrl.recordMotionEvent(sUp, true, predictor);
        assertFalse(ctrl.hasSample());
        assertTrue(stylusRecorded.get() >= 4);
        sDown.recycle();
        sMove1.recycle();
        sMove2.recycle();
        sUp.recycle();
    }

    @Test
    public void nestedDragAndGenericScrollInputCoverFlingConnectionsWheelRotaryAndJoystick() {
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        list.setAdapter(SharedTestAdapters.FixedRows.stable(20, 200, 100).withFocusable(true));
        list.setNestedScrollingEnabled(true);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 300);

        final AbstractAdapterView<?, ?> host = list;
        final NestedDrag drag = new NestedDrag(host, true);
        drag.start();
        assertEquals(20, drag.afterPreScroll(20));
        drag.applyDrag(20, false);

        // Install combined NestedFlingConnection + NestedTouchConnection!
        final AtomicInteger starts = new AtomicInteger();
        final AtomicInteger stops = new AtomicInteger();
        final class DualConn implements NestedFlingConnection, NestedTouchConnection {
            @Override
            public boolean start(final int axes) {
                starts.incrementAndGet();
                return true;
            }

            @Override
            public int preScroll(final int distance) {
                return distance / 2;
            }

            @Override
            public int scroll(final int consumed, final int unconsumed) {
                return unconsumed / 2;
            }

            @Override
            public void stop() {
                stops.incrementAndGet();
            }

            @Override
            public boolean dispatchNestedTouchScroll(
                    final int dxConsumed,
                    final int dyConsumed,
                    final int dxUnconsumed,
                    final int dyUnconsumed,
                    final int[] offsetInWindow,
                    final int[] consumed) {
                consumed[1] = dyUnconsumed / 2;
                offsetInWindow[1] = 2;
                return true;
            }
        }
        final DualConn conn = new DualConn();
        drag.setFlingConnection(conn);
        assertTrue(drag.hasFlingConnection());
        drag.applyDrag(40, true);
        assertTrue(drag.wasParentConsumedThisGesture());
        drag.resetGestureState();
        drag.setTouchConnection(null);

        assertEquals(NestedDrag.FLING_SHARED, drag.prepareFling(0f, -2000f));
        assertTrue(starts.get() >= 1);
        final Animation anim = new Animation();
        anim.setDisplacement(-60);
        final NestedDrag.Fling fling = drag.beforeFlingLayout(anim, true);
        assertTrue(fling != null);
        assertTrue(drag.deferFlingStop());
        drag.afterFlingLayout(fling, 60, -10, -1500.0, -300.0);
        drag.beforeFlingLayout(anim, false);
        assertTrue(stops.get() >= 1);
        drag.setFlingConnection(null);
        assertEquals(NestedDrag.FLING_LOCAL, drag.prepareFling(0f, -2000f));

        // GenericScrollInput: rotary encoder, mouse wheel vertical/horizontal/SHIFT, disabled,
        // joystick hat/stick/cancel/repeat!
        final GenericScrollInput generic = new GenericScrollInput(host, true);
        final MotionEvent.PointerProperties pp = new MotionEvent.PointerProperties();
        pp.id = 0;
        final MotionEvent.PointerCoords pc = new MotionEvent.PointerCoords();
        pc.setAxisValue(MotionEvent.AXIS_SCROLL, -1f);
        final MotionEvent rotary =
                MotionEvent.obtain(
                        0L,
                        10L,
                        MotionEvent.ACTION_SCROLL,
                        1,
                        new MotionEvent.PointerProperties[] {pp},
                        new MotionEvent.PointerCoords[] {pc},
                        0,
                        0,
                        1f,
                        1f,
                        1,
                        0,
                        InputDevice.SOURCE_ROTARY_ENCODER,
                        0);
        generic.scroll(rotary);
        rotary.recycle();

        pc.clear();
        pc.setAxisValue(MotionEvent.AXIS_VSCROLL, -1f);
        final MotionEvent wheel =
                MotionEvent.obtain(
                        0L,
                        20L,
                        MotionEvent.ACTION_SCROLL,
                        1,
                        new MotionEvent.PointerProperties[] {pp},
                        new MotionEvent.PointerCoords[] {pc},
                        0,
                        0,
                        1f,
                        1f,
                        2,
                        0,
                        InputDevice.SOURCE_MOUSE,
                        0);
        generic.scroll(wheel);
        wheel.recycle();

        // Joystick stick + hat + cancel + stick repeat run() + disabled host.
        list.getChildAt(0).requestFocus();
        ParchmentViewTestFixtures.dispatchJoystickAxis(list, MotionEvent.AXIS_Y, 1f, 30L);
        ParchmentViewTestFixtures.dispatchJoystickAxis(list, MotionEvent.AXIS_HAT_Y, 1f, 40L);
        generic.run();
        generic.cancelRepeatOnFocusLoss();
        final MotionEvent joyCancel =
                MotionEvent.obtain(
                        0L,
                        50L,
                        MotionEvent.ACTION_CANCEL,
                        1,
                        new MotionEvent.PointerProperties[] {pp},
                        new MotionEvent.PointerCoords[] {pc},
                        0,
                        0,
                        1f,
                        1f,
                        7,
                        0,
                        InputDevice.SOURCE_JOYSTICK,
                        0);
        assertFalse(generic.scroll(joyCancel));
        joyCancel.recycle();

        host.setEnabled(false);
        assertFalse(
                generic.scroll(MotionEvent.obtain(0L, 60L, MotionEvent.ACTION_SCROLL, 0f, 0f, 0)));
        host.setEnabled(true);
        generic.reset();
    }
}
