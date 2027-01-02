// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import java.time.Duration;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.FakeThermalSource;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class TouchPredictionZeroingAndGuardsTest extends TouchPredictionTestSupport {

    @Test
    public void strictZeroingInvariants_zeroOffsetAcrossAllOptOutsAndInterruptions() {
        // 1. MaskedCarouselView always zeroes prediction.
        final MaskedCarouselView<Adapter> carousel = new MaskedCarouselView<>(mActivity);
        carousel.setAdapter(new FixedRows(20, 180, VIEWPORT));
        carousel.setTouchPredictionEnabled(true);
        mount(carousel, 400, VIEWPORT);
        assertThat(carousel.sceneLayout().getRemainingDragHeadroomPx(-1)).isZero();
        driveFastDragAndDispatchVsync(carousel, false, -1, 10_000_000L);
        assertThat(carousel.getVisualDragPredictionOffsetPx()).isZero();

        // 2. Active EdgeEffect zeroes prediction.
        mRoot.removeAllViews();
        final ProbeListView edgeList = ProbeListView.create(mActivity, true, false);
        edgeList.setAdapter(new FixedRows(10, VIEWPORT, CELL_SIZE));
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
        nonNested.setAdapter(new FixedRows(30, VIEWPORT, CELL_SIZE));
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
        standaloneNestedEnabled.setAdapter(new FixedRows(30, VIEWPORT, CELL_SIZE));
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
        nestedList.setAdapter(new FixedRows(30, VIEWPORT, CELL_SIZE));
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
        postList.setAdapter(new FixedRows(30, VIEWPORT, CELL_SIZE));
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
        final FakeThermalSource thermal = new FakeThermalSource(0.20f);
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
        bg.setAdapter(new FixedRows(20, VIEWPORT, 150));
        fg.setAdapter(new FixedRows(20, VIEWPORT, 200));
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
        orphan.setAdapter(new FixedRows(10, VIEWPORT, CELL_SIZE));
        mount(orphan, VIEWPORT, VIEWPORT);
        host(orphan).mFramePipeline.setSubpixelOffset(0.35f);
        orphan.mInvalidates = 0;
        host(orphan).setSceneHost(null, true);
        assertThat(host(orphan).mFramePipeline.subpixelOffset()).isZero();
        assertThat(orphan.mInvalidates).isPositive();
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
}
