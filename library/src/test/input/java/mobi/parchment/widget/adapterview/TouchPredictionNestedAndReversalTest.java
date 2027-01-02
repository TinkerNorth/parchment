// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class TouchPredictionNestedAndReversalTest extends TouchPredictionTestSupport {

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
        nestedList.setAdapter(new FixedRows(30, VIEWPORT, CELL_SIZE));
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
        flingList.setAdapter(new FixedRows(40, VIEWPORT, CELL_SIZE));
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
        syncEdge.setAdapter(new FixedRows(10, VIEWPORT, CELL_SIZE));
        coalEdge.setAdapter(new FixedRows(10, VIEWPORT, CELL_SIZE));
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
        final FixedRows firstAdapter = new FixedRows(30, VIEWPORT, CELL_SIZE);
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
        resetList.setAdapter(new FixedRows(30, VIEWPORT, CELL_SIZE));
        layoutExact(resetList, VIEWPORT, VIEWPORT);
        assertThat(resetList.getScrollOffsetPixels()).isZero();
        endDragCancel(resetList);

        final FixedRows notifyAdapter = new FixedRows(30, VIEWPORT, CELL_SIZE);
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
}
