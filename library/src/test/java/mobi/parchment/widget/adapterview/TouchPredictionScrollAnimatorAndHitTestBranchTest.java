// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Matrix;
import android.util.DisplayMetrics;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Branch coverage for {@link TouchPredictionController}, {@link ScrollAnimator}, and {@link
 * ViewHitTest}.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class TouchPredictionScrollAnimatorAndHitTestBranchTest {

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @Test
    public void touchPredictionControllerMultiPointerStylusAndClampingBranches() {
        final TouchPredictionController ctrl = new TouchPredictionController(mActivity);
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(8);

        // Null event, empty state, and out-of-bounds ring accessors.
        ctrl.recordMotionEvent(null, true, predictor);
        assertFalse(ctrl.hasSample());
        assertTrue(ctrl.isHoldStale(1_000_000L));
        assertEquals(0f, ctrl.computePredictionOffset(1L, 2L, 0L, 1f, predictor, 100, 0), 0f);
        try {
            ctrl.sampleTimeNanosAt(0);
            fail("Expected IndexOutOfBoundsException");
        } catch (final IndexOutOfBoundsException expected) {
            // Expected.
        }
        try {
            ctrl.sampleCoordPxAt(-1);
            fail("Expected IndexOutOfBoundsException");
        } catch (final IndexOutOfBoundsException expected) {
            // Expected.
        }

        // ACTION_MOVE without prior ACTION_DOWN initializes active pointer ID, then pointer ID
        // mismatch resets, and historical horizontal batch is ingested.
        final MotionEvent moveFirst = obtainSingle(10L, MotionEvent.ACTION_MOVE, 10f, 0f, 3, 0);
        ctrl.recordMotionEvent(moveFirst, false, predictor);
        assertTrue(ctrl.hasSample());
        moveFirst.recycle();

        final MotionEvent moveOtherPtr = obtainSingle(20L, MotionEvent.ACTION_MOVE, 30f, 0f, 7, 0);
        moveOtherPtr.addBatch(15L, 20f, 0f, 1f, 1f, 0);
        ctrl.recordMotionEvent(moveOtherPtr, false, predictor);
        assertTrue(ctrl.sampleCount() >= 1);
        moveOtherPtr.recycle();

        // Multi-pointer ACTION_POINTER_DOWN resets controller.
        final MotionEvent multi = obtainTwoPointers(25L, MotionEvent.ACTION_POINTER_DOWN);
        ctrl.recordMotionEvent(multi, false, predictor);
        assertFalse(ctrl.hasSample());
        multi.recycle();

        // Build clean fast vertical stroke to exercise computePredictionOffset branches.
        predictor.reset();
        final MotionEvent down = obtainSingle(100L, MotionEvent.ACTION_DOWN, 0f, 0f, 0, 0);
        ctrl.recordMotionEvent(down, true, predictor);
        down.recycle();
        final MotionEvent m1 = obtainSingle(108L, MotionEvent.ACTION_MOVE, 0f, 12f, 0, 0);
        ctrl.recordMotionEvent(m1, true, predictor);
        m1.recycle();
        final MotionEvent m2 = obtainSingle(116L, MotionEvent.ACTION_MOVE, 0f, 24f, 0, 0);
        ctrl.recordMotionEvent(m2, true, predictor);
        m2.recycle();

        final long lastNs = ctrl.lastSampleTimeNanos();
        // Various rejection guards in computePredictionOffset.
        assertEquals(
                0f,
                ctrl.computePredictionOffset(
                        lastNs, lastNs + 4_000_000L, 16_000_000L, 1f, null, 100, 0),
                0f);
        assertEquals(
                0f,
                ctrl.computePredictionOffset(
                        lastNs, lastNs + 4_000_000L, 16_000_000L, 1f, predictor, 0, 0),
                0f);
        assertEquals(
                0f,
                ctrl.computePredictionOffset(
                        lastNs + 30_000_000L,
                        lastNs + 34_000_000L,
                        16_000_000L,
                        1f,
                        predictor,
                        100,
                        0),
                0f);
        assertEquals(
                0f,
                ctrl.computePredictionOffset(
                        lastNs - 50_000_000L,
                        lastNs + 4_000_000L,
                        16_000_000L,
                        1f,
                        predictor,
                        100,
                        0),
                0f);
        assertEquals(
                0f,
                ctrl.computePredictionOffset(lastNs, lastNs, 16_000_000L, 1f, predictor, 100, 0),
                0f);
        assertEquals(
                0f,
                ctrl.computePredictionOffset(
                        lastNs,
                        lastNs + ScrollTrajectoryPredictor.MAX_DT_NANOS + 10L,
                        16_000_000L,
                        1f,
                        predictor,
                        100,
                        0),
                0f);
        // Confirmed physical direction opposite to positive velocity rejects prediction.
        assertEquals(
                0f,
                ctrl.computePredictionOffset(
                        lastNs, lastNs + 6_000_000L, 16_000_000L, 1f, predictor, 100, -1),
                0f);
        // Valid prediction with fallback interval (<=0) & non-positive density -> clamped to
        // headroom.
        final float positivePred =
                ctrl.computePredictionOffset(lastNs, lastNs + 8_000_000L, 0L, 0f, predictor, 3, 1);
        assertTrue(positivePred > 0f && positivePred <= 3f);

        // Decelerating stroke (v > 0, a < 0) hits braking branch and residual snap.
        final MotionEvent m3 = obtainSingle(124L, MotionEvent.ACTION_MOVE, 0f, 30f, 0, 0);
        ctrl.recordMotionEvent(m3, true, predictor);
        m3.recycle();
        final MotionEvent m4 = obtainSingle(132L, MotionEvent.ACTION_MOVE, 0f, 33f, 0, 0);
        ctrl.recordMotionEvent(m4, true, predictor);
        m4.recycle();
        ctrl.computePredictionOffset(
                ctrl.lastSampleTimeNanos(),
                ctrl.lastSampleTimeNanos() + 6_000_000L,
                16_000_000L,
                1f,
                predictor,
                50,
                1);

        // Stylus prediction bridge branches: available, vertical & horizontal, opposing delta,
        // null,
        // NaN, unavailable, and terminal ACTION_UP forwarding (both active & standalone stylus).
        final FakeStylusBridge bridge = new FakeStylusBridge();
        ctrl.setStylusPredictorForTest(bridge);
        assertTrue(ctrl.isStylusPredictorInstantiated());

        predictor.reset();
        final MotionEvent sDown =
                obtainSingle(
                        200L, MotionEvent.ACTION_DOWN, 0f, 0f, 0, MotionEvent.TOOL_TYPE_STYLUS);
        ctrl.recordMotionEvent(sDown, true, predictor);
        sDown.recycle();
        final MotionEvent sMove1 =
                obtainSingle(
                        208L, MotionEvent.ACTION_MOVE, 0f, 15f, 0, MotionEvent.TOOL_TYPE_STYLUS);
        ctrl.recordMotionEvent(sMove1, true, predictor);
        sMove1.recycle();
        final MotionEvent sMove2 =
                obtainSingle(
                        216L, MotionEvent.ACTION_MOVE, 0f, 30f, 0, MotionEvent.TOOL_TYPE_STYLUS);
        ctrl.recordMotionEvent(sMove2, true, predictor);
        sMove2.recycle();

        final long sNs = ctrl.lastSampleTimeNanos();
        // Valid stylus prediction.
        bridge.mNextPredicted =
                obtainSingle(
                        224L, MotionEvent.ACTION_MOVE, 0f, 45f, 0, MotionEvent.TOOL_TYPE_STYLUS);
        assertTrue(
                ctrl.computePredictionOffset(
                                sNs, sNs + 8_000_000L, 16_000_000L, 1f, predictor, 100, 1)
                        > 0f);
        // Opposing stylus delta cancels prediction.
        bridge.mNextPredicted =
                obtainSingle(
                        224L, MotionEvent.ACTION_MOVE, 0f, 10f, 0, MotionEvent.TOOL_TYPE_STYLUS);
        assertEquals(
                0f,
                ctrl.computePredictionOffset(
                        sNs, sNs + 8_000_000L, 16_000_000L, 1f, predictor, 100, 1),
                0f);
        // NaN stylus coordinate falls back to kinematic prediction.
        bridge.mNextPredicted =
                obtainSingle(
                        224L,
                        MotionEvent.ACTION_MOVE,
                        0f,
                        Float.NaN,
                        0,
                        MotionEvent.TOOL_TYPE_STYLUS);
        assertTrue(
                ctrl.computePredictionOffset(
                                sNs, sNs + 8_000_000L, 16_000_000L, 1f, predictor, 100, 1)
                        > 0f);
        // Null predicted event falls back to kinematic prediction.
        bridge.mNextPredicted = null;
        assertTrue(
                ctrl.computePredictionOffset(
                                sNs, sNs + 8_000_000L, 16_000_000L, 1f, predictor, 100, 1)
                        > 0f);

        // Terminal ACTION_UP forwards to stylus bridge during active stroke.
        final int recordedBeforeUp = bridge.mRecordCount;
        final MotionEvent sUp =
                obtainSingle(225L, MotionEvent.ACTION_UP, 0f, 30f, 0, MotionEvent.TOOL_TYPE_STYLUS);
        ctrl.recordMotionEvent(sUp, true, predictor);
        assertTrue(bridge.mRecordCount > recordedBeforeUp);
        // Standalone stylus ACTION_UP when !mStylusStrokeActive hits hasStylusPointer branch.
        ctrl.recordMotionEvent(sUp, true, predictor);
        assertTrue(bridge.mRecordCount > recordedBeforeUp + 1);
        sUp.recycle();

        // Unavailable stylus bridge branch.
        bridge.mAvailable = false;
        final MotionEvent sCancel =
                obtainSingle(
                        230L, MotionEvent.ACTION_CANCEL, 0f, 0f, 0, MotionEvent.TOOL_TYPE_STYLUS);
        ctrl.recordMotionEvent(sCancel, true, predictor);
        sCancel.recycle();

        // Static helpers & null-context stylus lazy init guard.
        final TouchPredictionController nullCtxCtrl = new TouchPredictionController(null);
        final MotionEvent stylusDownNullCtx =
                obtainSingle(
                        300L, MotionEvent.ACTION_DOWN, 0f, 0f, 0, MotionEvent.TOOL_TYPE_STYLUS);
        nullCtxCtrl.recordMotionEvent(stylusDownNullCtx, true, predictor);
        stylusDownNullCtx.recycle();
        assertFalse(nullCtxCtrl.isStylusPredictorInstantiated());

        assertEquals(
                TouchPredictionController.MAX_HORIZON_NANOS,
                TouchPredictionController.computeMaxHorizonNanos(0L));
        assertEquals(0.0, TouchPredictionController.velocityGateGain(Double.NaN), 0.0);
        assertEquals(0.0, TouchPredictionController.velocityGateGain(100.0), 0.0);
        assertEquals(1.0, TouchPredictionController.velocityGateGain(600.0), 0.0);
        assertTrue(TouchPredictionController.velocityGateGain(300.0) > 0.0);
        assertEquals(50L, TouchPredictionController.safeAddNanos(50L, 0L));
        assertEquals(
                Long.MAX_VALUE, TouchPredictionController.safeAddNanos(Long.MAX_VALUE - 5L, 100L));
        assertEquals(60L, TouchPredictionController.safeAddNanos(50L, 10L));
        assertTrue(ctrl.isHoldStale(Long.MAX_VALUE));
    }

    @Test
    public void scrollAnimatorDensityFallbacksClockAndRemainingDurationBranches() {
        // densityDpi == 0 with density > 0, and densityDpi == 0 with density == 0.
        final Context densityOnlyCtx = contextWithDisplayMetrics(0, 2.0f);
        final Context zeroMetricsCtx = contextWithDisplayMetrics(0, 0f);
        final long[] clockNs = {1_000_000_000L};
        final ScrollAnimator anim1 = new ScrollAnimator(densityOnlyCtx, true, () -> clockNs[0]);
        final ScrollAnimator anim2 = new ScrollAnimator(zeroMetricsCtx, false, () -> clockNs[0]);
        assertTrue(ScrollAnimator.defaultNowNanos() >= 0L);

        // Finished state queries.
        anim1.forceFinished(true);
        assertEquals(0f, anim1.getInstantaneousSignedVelocity(), 0f);
        assertEquals(0.0, anim1.predictVelocityAtNanos(clockNs[0]), 0.0);
        assertEquals(0.0, anim1.predictRemainingTotalOffset(), 0.0);
        assertEquals(0L, anim1.remainingDurationNanos(clockNs[0]));
        assertEquals(anim1.getCurrentExactOffset(), anim1.predictOffsetAtNanos(clockNs[0]), 0.001);

        // Running snap animation: remainingDurationNanos lead/start/mid/past/overflow branches.
        anim1.snapTo(400);
        assertFalse(anim1.isFinished());
        assertTrue(anim1.getDuration() > 0);
        assertTrue(anim1.getInstantaneousSignedVelocity() != 0f);
        assertTrue(anim1.predictVelocityAtNanos(clockNs[0] + 5_000_000L) != 0.0);
        assertTrue(anim1.predictOffsetAtNanos(clockNs[0] + 5_000_000L) != 0.0);
        assertTrue(anim1.predictRemainingTotalOffset() > 0.0);

        final long durNs = anim1.remainingDurationNanos(clockNs[0]);
        assertTrue(durNs > 0L);
        assertEquals(durNs + 5_000_000L, anim1.remainingDurationNanos(clockNs[0] - 5_000_000L));
        assertEquals(Long.MAX_VALUE, anim1.remainingDurationNanos(Long.MIN_VALUE));
        assertTrue(anim1.remainingDurationNanos(clockNs[0] + 1_000_000L) < durNs);
        assertEquals(0L, anim1.remainingDurationNanos(clockNs[0] + durNs + 10_000_000L));

        // Zero-duration animation branch.
        anim2.snapTo(0);
        assertEquals(0L, anim2.remainingDurationNanos(clockNs[0]));

        // Fling settle paths: settleFlingAt (shorter & longer) and settleFlingWithSpring (0,
        // matched decel, and critical spring fallback when velocity opposes target).
        anim1.flingBy(0f, 3000f);
        anim1.settleFlingAt(50);
        assertEquals(50, anim1.getFinalOffset());

        anim1.flingBy(0f, 3000f);
        anim1.settleFlingAt(50000);
        assertEquals(50000, anim1.getFinalOffset());

        anim1.flingBy(0f, 2000f);
        anim1.settleFlingWithSpring(0);
        assertEquals(0, anim1.getFinalOffset());

        anim1.flingBy(0f, 2000f);
        anim1.settleFlingWithSpring(120);
        assertEquals(120, anim1.getFinalOffset());

        anim1.flingBy(0f, 2000f);
        anim1.settleFlingWithSpring(-120);
        assertEquals(-120, anim1.getFinalOffset());

        anim2.seekBy(200);
        anim2.landBy(100);
        clockNs[0] += 50_000_000L;
        anim2.computeScrollOffset();
    }

    @Test
    public void viewHitTestTransformsZeroSizeVisibilityAndPinnedBranches() {
        final SharedTestViews.VerticalListView<SharedTestAdapters.FixedExtentRows> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        mRoot.addView(list);
        final Matrix inverse = new Matrix();
        final float[] pt = new float[2];

        // Empty host returns null for both hit-test methods.
        assertNull(ViewHitTest.findTopTransformedChild(list, 10f, 10f, null, true, inverse, pt));
        assertNull(
                ViewHitTest.findTopBoundsHitChild(
                        list, new ItemGestureBounds(list), 10f, 10f, null));

        // Zero-width and zero-height child return false in mapPointsToChild.
        final View zeroW = new View(mActivity);
        zeroW.layout(0, 0, 0, 50);
        assertFalse(ViewHitTest.mapPointsToChild(list, zeroW, inverse, pt, 1));
        final View zeroH = new View(mActivity);
        zeroH.layout(0, 0, 50, 0);
        assertFalse(ViewHitTest.mapPointsToChild(list, zeroH, inverse, pt, 1));

        // Populated list: hit normal child, scaled/rotated child, singular matrix (scale=0),
        // excluded child, and invisible child.
        list.setAdapter(new SharedTestAdapters.FixedExtentRows(4, 200, 80));
        ParchmentViewTestFixtures.layoutExactly(list, 200, 320);
        final View child0 = list.getChildAt(0);
        final View child1 = list.getChildAt(1);
        assertNotNull(child0);
        assertNotNull(child1);

        // Normal hit.
        assertSame(
                child0,
                ViewHitTest.findTopTransformedChild(list, 50f, 40f, null, true, inverse, pt));
        // Exclude child0 -> miss.
        assertNull(ViewHitTest.findTopTransformedChild(list, 50f, 40f, child0, false, inverse, pt));

        // Non-identity invertible matrix (scale 2x).
        child0.setScaleX(2f);
        child0.setScaleY(2f);
        assertSame(
                child0,
                ViewHitTest.findTopTransformedChild(list, 50f, 40f, null, true, inverse, pt));

        // Singular matrix (scale 0) -> invert fails -> returns null.
        child0.setScaleX(0f);
        child0.setScaleY(0f);
        assertFalse(ViewHitTest.isPointInTransformedChild(list, child0, 50f, 40f, inverse, pt));
        child0.setScaleX(1f);
        child0.setScaleY(1f);

        // Invisible child skipped by both; visible child1 hit by bounds hit test.
        final ItemGestureBounds bounds = new ItemGestureBounds(list);
        child0.setVisibility(View.INVISIBLE);
        assertNull(ViewHitTest.findTopTransformedChild(list, 50f, 40f, null, true, inverse, pt));
        assertNull(ViewHitTest.findTopBoundsHitChild(list, bounds, 50f, 40f, null));
        child0.setVisibility(View.VISIBLE);

        assertSame(child1, ViewHitTest.findTopBoundsHitChild(list, bounds, 50f, 120f, null));
        assertNull(ViewHitTest.findTopBoundsHitChild(list, bounds, 50f, 120f, child1));
    }

    private Context contextWithDisplayMetrics(final int densityDpi, final float density) {
        final Configuration config = new Configuration(mActivity.getResources().getConfiguration());
        final Context derived = mActivity.createConfigurationContext(config);
        final DisplayMetrics metrics = derived.getResources().getDisplayMetrics();
        metrics.densityDpi = densityDpi;
        metrics.density = density;
        return derived;
    }

    private static MotionEvent obtainSingle(
            final long timeMs,
            final int action,
            final float x,
            final float y,
            final int pointerId,
            final int toolType) {
        final MotionEvent.PointerProperties props = new MotionEvent.PointerProperties();
        props.id = pointerId;
        props.toolType = toolType;
        final MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
        coords.x = x;
        coords.y = y;
        coords.pressure = 1f;
        coords.size = 1f;
        return MotionEvent.obtain(
                timeMs,
                timeMs,
                action,
                1,
                new MotionEvent.PointerProperties[] {props},
                new MotionEvent.PointerCoords[] {coords},
                0,
                0,
                1f,
                1f,
                1,
                0,
                InputDevice.SOURCE_TOUCHSCREEN,
                0);
    }

    private static MotionEvent obtainTwoPointers(final long timeMs, final int action) {
        final MotionEvent.PointerProperties p0 = new MotionEvent.PointerProperties();
        p0.id = 0;
        final MotionEvent.PointerProperties p1 = new MotionEvent.PointerProperties();
        p1.id = 1;
        final MotionEvent.PointerCoords c0 = new MotionEvent.PointerCoords();
        c0.x = 10f;
        c0.y = 10f;
        final MotionEvent.PointerCoords c1 = new MotionEvent.PointerCoords();
        c1.x = 20f;
        c1.y = 20f;
        return MotionEvent.obtain(
                timeMs,
                timeMs,
                action,
                2,
                new MotionEvent.PointerProperties[] {p0, p1},
                new MotionEvent.PointerCoords[] {c0, c1},
                0,
                0,
                1f,
                1f,
                1,
                0,
                InputDevice.SOURCE_TOUCHSCREEN,
                0);
    }

    private static final class FakeStylusBridge
            implements TouchPredictionController.StylusPredictorBridge {
        boolean mAvailable = true;
        int mRecordCount;
        MotionEvent mNextPredicted;

        @Override
        public boolean isPredictionAvailable(final int deviceId, final int source) {
            return mAvailable;
        }

        @Override
        public void record(final MotionEvent event) {
            mRecordCount++;
        }

        @Override
        public MotionEvent predict(final long predictionTimeNanos) {
            final MotionEvent out = mNextPredicted;
            mNextPredicted = null;
            return out;
        }
    }
}
