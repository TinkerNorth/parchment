// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.CELL_SIZE;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.FRAME_120HZ_NANOS;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.VIEWPORT;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.advance120HzFrames;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.downEvent;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.drive120HzToRest;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.host;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.layoutExact;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.moveEvent;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.triggerFling;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.res.Configuration;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import java.time.Duration;
import mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.ProbeListView;
import mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.RecordingArrTarget;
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
public final class ArrFrameRateAndThermalIntegrationTest {

    private final NanosecondPhysicsTestSupport mHost = new NanosecondPhysicsTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @Test
    public void arrAndThermalGovernor_upfrontVotesSustainedDragIdleCollapseAndThreeTierPrefetch() {
        final ProbeListView list =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        list.setAdapter(new FixedExtentRows(200, VIEWPORT, CELL_SIZE));

        final RecordingArrTarget arr = new RecordingArrTarget();
        final FakeThermalSource thermal = new FakeThermalSource(0.25f);
        final ThermalGovernor governor = new ThermalGovernor(thermal);
        host(list)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(arr));
        host(list).mFramePipeline.mTelemetry.installThermalGovernorForTest(governor);
        list.setItemPrefetchCount(2);
        mHost.mount(list, VIEWPORT, VIEWPORT);

        // 1. Touch-down emits upfront HIGH frame rate vote.
        arr.reset();
        final MotionEvent down = downEvent(150f, 200f);
        list.dispatchTouchEvent(down);
        down.recycle();
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);

        final MotionEvent cancel =
                MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_CANCEL, 150f, 200f, 0);
        list.dispatchTouchEvent(cancel);
        cancel.recycle();
        // Releasing or cancelling without entering a scroll collapses upfront HIGH back to DEFAULT.
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 2. Programmatic jumps emit upfront HIGH, survive onLayout() through draw(), then idle.
        arr.reset();
        list.setSelection(10);
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        layoutExact(list, VIEWPORT, VIEWPORT);
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        list.draw(new Canvas());
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        arr.reset();
        list.scrollToPosition(20);
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        layoutExact(list, VIEWPORT, VIEWPORT);
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        list.draw(new Canvas());
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        arr.reset();
        list.smoothScrollToPosition(25);
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        drive120HzToRest(list);
        assertThat(arr.mLastVelocity).isZero();
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 3. Sustained > 5s drag continuously reports positive nanosecond velocity votes.
        arr.reset();
        list.scrollToPosition(0);
        layoutExact(list, VIEWPORT, VIEWPORT);
        final int slop = ViewConfiguration.get(mHost.mActivity).getScaledTouchSlop();
        float y = 250f;
        final MotionEvent dragDown = downEvent(150f, y);
        list.dispatchTouchEvent(dragDown);
        dragDown.recycle();
        y -= (slop + 10f);
        final MotionEvent crossSlop = moveEvent(150f, y);
        list.dispatchTouchEvent(crossSlop);
        crossSlop.recycle();

        int votesPastFiveSeconds = 0;
        for (int step = 0; step < 360; step++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(16));
            y -= 8f;
            final MotionEvent move = moveEvent(150f, y);
            list.dispatchTouchEvent(move);
            move.recycle();
            if (step >= 320 && arr.mLastVelocity > 0f) {
                votesPastFiveSeconds++;
            }
        }
        assertThat(votesPastFiveSeconds).isGreaterThan(30);

        // stopScroll collapses immediately to 0f + DEFAULT.
        list.stopScroll();
        assertThat(arr.mLastVelocity).isZero();
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 4. Three-tier thermal prefetch clamping and restoration.
        assertThat(host(list).mPrefetchCoordinator.configuredPrefetchCount()).isEqualTo(2);
        assertThat(host(list).mPrefetchCoordinator.effectivePrefetchCount()).isEqualTo(2);
        assertThat(list.mRecycler.getPrefetchCount()).isEqualTo(2);

        // Escalate to MODERATE -> prefetch clamped to 1, ARR capped at 90 Hz.
        thermal.mHeadroom = 0.78f;
        thermal.mStatus = ThermalGovernor.STATUS_MODERATE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11));
        arr.reset();
        triggerFling(list.mGestureListener, 0f, -1500f);
        advance120HzFrames(list, 3);
        assertThat(host(list).mFramePipeline.mTelemetry.currentThermalTier())
                .isEqualTo(ThermalGovernor.Tier.MODERATE);
        assertThat(host(list).mPrefetchCoordinator.configuredPrefetchCount()).isEqualTo(2);
        assertThat(host(list).mPrefetchCoordinator.effectivePrefetchCount()).isEqualTo(1);
        assertThat(list.mRecycler.getPrefetchCount()).isEqualTo(1);
        assertThat(arr.mLastFrameRate).isEqualTo(ThermalGovernor.MODERATE_MAX_FRAME_RATE_HZ);

        // Escalate to SEVERE -> prefetch suspended (0), ARR capped at 60 Hz.
        thermal.mHeadroom = 0.92f;
        thermal.mStatus = ThermalGovernor.STATUS_SEVERE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11));
        arr.reset();
        triggerFling(list.mGestureListener, 0f, -1500f);
        advance120HzFrames(list, 3);
        assertThat(host(list).mFramePipeline.mTelemetry.currentThermalTier())
                .isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(host(list).mPrefetchCoordinator.configuredPrefetchCount()).isEqualTo(2);
        assertThat(host(list).mPrefetchCoordinator.effectivePrefetchCount()).isZero();
        assertThat(list.mRecycler.getPrefetchCount()).isZero();
        assertThat(arr.mLastFrameRate).isEqualTo(ThermalGovernor.SEVERE_MAX_FRAME_RATE_HZ);

        // Cool back to NOMINAL -> effective prefetch restores to configured 2.
        thermal.mHeadroom = 0.30f;
        thermal.mStatus = ThermalGovernor.STATUS_NONE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11));
        triggerFling(list.mGestureListener, 0f, -1500f);
        advance120HzFrames(list, 2);
        assertThat(host(list).mFramePipeline.mTelemetry.currentThermalTier())
                .isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(host(list).mPrefetchCoordinator.configuredPrefetchCount()).isEqualTo(2);
        assertThat(host(list).mPrefetchCoordinator.effectivePrefetchCount()).isEqualTo(2);
        assertThat(list.mRecycler.getPrefetchCount()).isEqualTo(2);

        // 5. Detach while flinging collapses ARR immediately.
        mHost.mRoot.removeView(list);
        assertThat(arr.mLastVelocity).isZero();
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();
    }

    @Test
    public void arrVotes_zeroDistanceSeekNoLeak_touchDownAndDirectOnTouchEventAndConfigChange() {
        final ProbeListView list =
                ProbeListView.create(mHost.mActivity, true, true, false, SnapPosition.start);
        list.setAdapter(new FixedExtentRows(40, VIEWPORT, CELL_SIZE));

        final RecordingArrTarget arr = new RecordingArrTarget();
        host(list)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(arr));
        mHost.mount(list, VIEWPORT, VIEWPORT);

        // 1. Zero-distance smoothScrollToPosition(0) and seekStableItem(0) never leak HIGH.
        arr.reset();
        assertThat(list.smoothScrollToPosition(0, null)).isTrue();
        assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();
        assertThat(arr.mLastVelocity).isZero();

        arr.reset();
        assertThat(list.seekStableItemForTest(0L)).isTrue();
        assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();
        assertThat(arr.mLastVelocity).isZero();

        // 2. Fling-catch ACTION_DOWN preserves HIGH across an intervening idle onLayout().
        mHost.mRoot.removeAllViews();
        final ProbeListView freeList =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        freeList.setAdapter(new FixedExtentRows(40, VIEWPORT, CELL_SIZE));
        final RecordingArrTarget freeArr = new RecordingArrTarget();
        host(freeList)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(freeArr));
        mHost.mount(freeList, VIEWPORT, VIEWPORT);

        triggerFling(freeList.mGestureListener, 0f, -1500f);
        advance120HzFrames(freeList, 3);
        freeArr.reset();
        final MotionEvent catchDown = downEvent(150f, 150f);
        freeList.dispatchTouchEvent(catchDown);
        catchDown.recycle();
        assertThat(host(freeList).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(freeArr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);

        layoutExact(freeList, VIEWPORT, VIEWPORT);
        assertThat(freeArr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);

        final MotionEvent catchUp =
                MotionEvent.obtain(0L, 20L, MotionEvent.ACTION_UP, 150f, 150f, 0);
        freeList.dispatchTouchEvent(catchUp);
        catchUp.recycle();
        assertThat(host(freeList).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(Float.isNaN(freeArr.mLastFrameRate)).isTrue();

        // 3. Direct onTouchEvent DOWN -> UP / CANCEL collapses to DEFAULT cleanly.
        mHost.mRoot.removeAllViews();
        mHost.mount(list, VIEWPORT, VIEWPORT);
        list.scrollToPosition(0);
        layoutExact(list, VIEWPORT, VIEWPORT);
        list.draw(new Canvas());
        shadowOf(Looper.getMainLooper()).idle();

        arr.reset();
        final MotionEvent directDown = downEvent(150f, 50f);
        list.onTouchEvent(directDown);
        directDown.recycle();
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        final MotionEvent directUp =
                MotionEvent.obtain(0L, 15L, MotionEvent.ACTION_UP, 150f, 50f, 0);
        list.onTouchEvent(directUp);
        directUp.recycle();
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        arr.reset();
        final MotionEvent directDown2 = downEvent(150f, 50f);
        list.onTouchEvent(directDown2);
        directDown2.recycle();
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        final MotionEvent directCancel =
                MotionEvent.obtain(0L, 15L, MotionEvent.ACTION_CANCEL, 150f, 50f, 0);
        list.onTouchEvent(directCancel);
        directCancel.recycle();
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 4. onConfigurationChanged invalidates display ARR cache; non-finite sub-pixel clamps to
        // +0f.
        final int beforeDisplayChange = arr.mDisplayChangedCount;
        list.onConfigurationChanged(new Configuration());
        assertThat(arr.mDisplayChangedCount).isEqualTo(beforeDisplayChange + 1);

        for (final float bad :
                new float[] {Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NaN, -0.0f}) {
            host(list).mFramePipeline.setSubpixelOffset(bad);
            assertThat(Float.floatToRawIntBits(host(list).mFramePipeline.subpixelOffset()))
                    .isZero();
        }
    }

    @Test
    public void nestedFlingConsumptionAndPartialEdgeClamp_zeroSubpixelAndArrVelocity() {
        // 1. 100% nested parent preScroll consumption -> 0f subpixel and 0f ARR velocity.
        final ProbeListView nested =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        nested.setAdapter(new FixedExtentRows(40, VIEWPORT, CELL_SIZE));
        final RecordingArrTarget arr = new RecordingArrTarget();
        host(nested)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(arr));
        nested.setNestedScrollingEnabled(true);
        nested.setNestedFlingConnection(
                new NestedFlingConnection() {
                    @Override
                    public boolean start(final int axis) {
                        return true;
                    }

                    @Override
                    public int preScroll(final int distance) {
                        return distance;
                    }

                    @Override
                    public int scroll(final int consumed, final int unconsumed) {
                        return unconsumed;
                    }

                    @Override
                    public void stop() {}
                });
        mHost.mount(nested, VIEWPORT, VIEWPORT);

        arr.reset();
        triggerFling(nested.mGestureListener, 0f, -1500f);
        long now = nested.mGestureListener.nowNanos();
        for (int i = 0; i < 5; i++) {
            now += FRAME_120HZ_NANOS;
            host(nested).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            assertThat(host(nested).mFramePipeline.subpixelOffset()).isZero();
            assertThat(arr.mLastVelocity).isZero();
        }

        // 2. Partial edge clamp with deferred fling stop -> 0f subpixel on the clamped frame.
        mHost.mRoot.removeAllViews();
        final ProbeListView clamped =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        clamped.setAdapter(new FixedExtentRows(5, VIEWPORT, CELL_SIZE));
        clamped.setNestedScrollingEnabled(true);
        clamped.setNestedFlingConnection(
                new NestedFlingConnection() {
                    @Override
                    public boolean start(final int axis) {
                        return true;
                    }

                    @Override
                    public int preScroll(final int distance) {
                        return 0;
                    }

                    @Override
                    public int scroll(final int consumed, final int unconsumed) {
                        return unconsumed;
                    }

                    @Override
                    public void stop() {}
                });
        mHost.mount(clamped, VIEWPORT, VIEWPORT);
        // Total content = 500 px, viewport = 300 px -> max scroll = 200 px; move 195 px so 5 px
        // left.
        host(clamped).scrollForInput(-195);
        triggerFling(clamped.mGestureListener, 0f, -1500f);
        now = clamped.mGestureListener.nowNanos() + FRAME_120HZ_NANOS;
        host(clamped).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
        assertThat(host(clamped).mFramePipeline.subpixelOffset()).isZero();
    }

    @Test
    public void programmaticJumpArrVote_ignoresHiddenViewsAndClearsOnVisibilityLoss() {
        final ProbeListView list =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        list.setAdapter(new FixedExtentRows(40, VIEWPORT, CELL_SIZE));
        final RecordingArrTarget arr = new RecordingArrTarget();
        host(list)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(arr));
        mHost.mount(list, VIEWPORT, VIEWPORT);

        // 1. INVISIBLE view: scrollToPosition and setSelection must NOT emit HIGH.
        list.setVisibility(View.INVISIBLE);
        arr.reset();
        list.scrollToPosition(10);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();
        list.setSelection(12);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 2. GONE view: scrollToPosition and setSelection must NOT emit HIGH.
        list.setVisibility(View.GONE);
        arr.reset();
        list.scrollToPosition(15);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();
        list.setSelection(16);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 3. VISIBLE view inside an INVISIBLE ancestor (!isShown()): must NOT emit HIGH.
        list.setVisibility(View.VISIBLE);
        mHost.mRoot.setVisibility(View.INVISIBLE);
        arr.reset();
        list.scrollToPosition(18);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 4. VISIBLE -> INVISIBLE transition before dispatchDraw() clears armed HIGH vote.
        mHost.mRoot.setVisibility(View.VISIBLE);
        arr.reset();
        list.scrollToPosition(20);
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        list.setVisibility(View.INVISIBLE);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 5. Ancestor VISIBLE -> GONE transition before dispatchDraw() clears armed HIGH vote.
        list.setVisibility(View.VISIBLE);
        arr.reset();
        list.setSelection(22);
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        mHost.mRoot.setVisibility(View.GONE);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();
        mHost.mRoot.setVisibility(View.VISIBLE);
    }
}
