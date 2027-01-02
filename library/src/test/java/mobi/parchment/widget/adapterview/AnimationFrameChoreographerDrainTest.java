// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AnimationFrameChoreographerDrainTest extends AnimationFrameSchedulingTestSupport {

    @Test
    public void prefetchUsesTheEarlierOfThePreferredDeadlineAndTheReservedNextCallback() {
        final long start = 1_000_000_000L;
        // 100 Hz => 10 ms interval, margin = min(1 ms, 2.5 ms) = 1 ms.
        assertThat(AdjacentPrefetch.deadline(start, 100f, start + 3_000_000L))
                .isEqualTo(start + 2_000_000L);
        assertThat(AdjacentPrefetch.deadline(start, 100f, start + 20_000_000L))
                .isEqualTo(start + 9_000_000L);
        assertThat(AdjacentPrefetch.deadline(start, 100f, Long.MAX_VALUE))
                .isEqualTo(start + 9_000_000L);
        assertThat(AdjacentPrefetch.deadline(start, 100f, 0L)).isEqualTo(start + 9_000_000L);
        // Unpopulated placeholder deadline <= frameTime falls back to interval - margin.
        assertThat(AdjacentPrefetch.deadline(start, 100f, 10L)).isEqualTo(start + 9_000_000L);
        // Tight real deadline inside render margin yields a deadline before frameTime (no budget).
        assertThat(AdjacentPrefetch.deadline(start, 100f, start + 500_000L))
                .isEqualTo(start - 500_000L);
        // 240 Hz => 4_166_666 ns interval, interval/4 = 1_041_666 ns -> margin stays 1 ms.
        final long interval240 = (long) (1_000_000_000L / 240.0);
        assertThat(AdjacentPrefetch.deadline(start, 240f, start + 3_000_000L))
                .isEqualTo(start + 2_000_000L);
        assertThat(AdjacentPrefetch.deadline(start, 240f, Long.MAX_VALUE))
                .isEqualTo(start + interval240 - AdjacentPrefetch.RENDER_MARGIN_NANOS);
        // Ultra-high refresh (400 Hz => 2.5 ms interval): margin clamps to interval / 4 = 625 us.
        assertThat(AdjacentPrefetch.deadline(start, 400f, start + 1_500_000L))
                .isEqualTo(start + 875_000L);
        assertThat(AdjacentPrefetch.deadline(start, 400f, Long.MAX_VALUE))
                .isEqualTo(start + 1_875_000L);
        assertThat(AdjacentPrefetch.deadline(start, 0f, Long.MAX_VALUE)).isZero();
        assertThat(AdjacentPrefetch.deadline(start, Float.NaN, Long.MAX_VALUE)).isZero();
        assertThat(AdjacentPrefetch.deadline(start, Float.POSITIVE_INFINITY, Long.MAX_VALUE))
                .isZero();
    }

    @Test
    public void firstLayout_centersTheFirstCell() {
        assertThat(mListView.getChildCount()).isGreaterThan(0);
        assertThat(firstChild().getLeft()).isEqualTo(100);
    }

    @Test
    public void requestAnimationFrame_runsTheFrameOnTheNextLooperPassNotSynchronously() {
        mListView.requestAnimationFrame();

        assertThat(mListView.mFramesRun).isEqualTo(0);

        idleMainLooper();

        assertThat(mListView.mFramesRun).isEqualTo(1);
        assertThat(mListView.mLayoutRequests).isEqualTo(0);
        assertThat(mListView.mLayoutPasses).isEqualTo(0);
    }

    @Test
    public void aFrame_movesTheCellsWithoutALayoutPass() {
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);

        idleMainLooper();

        assertThat(firstChild().getLeft()).isEqualTo(55);
        assertThat(mListView.mFramesRun).isEqualTo(1);
        assertThat(mListView.mLayoutPasses).isEqualTo(0);
        assertThat(mListView.mLayoutRequests).isEqualTo(0);
        assertThat(mListView.isLayoutRequested()).isFalse();
    }

    @Test
    public void aFling_runsToRestOnAnimationFramesWithoutLayoutPasses() {
        fling();

        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.mFramesRun).isGreaterThan(1);
        assertThat(mListView.mLayoutPasses).isEqualTo(0);
        assertThat(mListView.mLayoutRequests).isEqualTo(0);
        assertThat(mListView.getChildAt(2).getLeft()).isEqualTo(100);
    }

    @Test
    public void aFrame_whileALayoutIsPending_leavesTheWorkToTheLayoutPass() {
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        mListView.requestLayout();
        assertThat(mListView.mLayoutRequests).isEqualTo(1);

        idleMainLooper();

        assertThat(firstChild().getLeft()).isEqualTo(55);
        assertThat(mListView.mFramesRun).isEqualTo(1);
        assertThat(mListView.mLayoutPasses).isEqualTo(1);
        assertThat(mListView.mLayoutRequests).isEqualTo(1);
    }

    @Test
    public void requestAnimationFrame_twiceBeforeTheFrame_runsOneFrame() {
        mListView.requestAnimationFrame();
        mListView.requestAnimationFrame();

        idleMainLooper();

        assertThat(mListView.mFramesRun).isEqualTo(1);
    }

    @Test
    public void requestAnimationFrame_afterTheFrameRan_runsAnotherFrame() {
        mListView.requestAnimationFrame();
        idleMainLooper();

        mListView.requestAnimationFrame();
        idleMainLooper();

        assertThat(mListView.mFramesRun).isEqualTo(2);
    }

    @Test
    public void detachingTheView_dropsThePendingFrameAndAcceptsANewOne() {
        mListView.requestAnimationFrame();

        mContent.removeView(mListView);
        assertThat(mListView.isAttachedToWindow()).isFalse();
        mContent.addView(mListView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        mListView.reset();

        mListView.requestAnimationFrame();
        idleMainLooper();

        assertThat(mListView.mFramesRun).isEqualTo(1);
    }

    @Test
    public void preAttachDragFrame_runsBeforeNextChoreographerCallbackAfterAttach() {
        final Context context = mContent.getContext();
        final CountingListView detached =
                (CountingListView) View.inflate(context, R.layout.counting_list_view, null);
        detached.setAdapter(new FixedSizeAdapter(context));
        detached.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY));
        detached.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
        assertThat(detached.isAttachedToWindow()).isFalse();
        assertThat(detached.getChildAt(0).getLeft()).isEqualTo(100);
        detached.reset();

        final int[] firstChildLeftAtNextFrame = {Integer.MIN_VALUE};
        final boolean[] scheduledImmediatelyAfterAttach = {false};
        android.view.Choreographer.getInstance()
                .postFrameCallback(frame1Nanos -> {
                    detached.mGestureListener.onDown(down());
                    detached.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
                    android.view.Choreographer.getInstance()
                            .postFrameCallback(frame2Nanos ->
                                    firstChildLeftAtNextFrame[0] =
                                            detached.getChildAt(0).getLeft());
                    mContent.addView(detached, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
                    scheduledImmediatelyAfterAttach[0] =
                            ((AbstractAdapterView<?, ?>) detached).mVsyncScheduler.isScheduled();
                });

        idleMainLooper();

        assertThat(scheduledImmediatelyAfterAttach[0]).isTrue();
        assertThat(((AbstractAdapterView<?, ?>) detached).mVsyncScheduler.isScheduled()).isFalse();
        assertThat(detached.mFramesRun).isEqualTo(0);
        assertThat(detached.getChildAt(0).getLeft()).isEqualTo(55);
        assertThat(firstChildLeftAtNextFrame[0]).isEqualTo(55);
    }

    @Test
    public void attachingDuringLayoutWithPendingAnimationFrame_skipsRequestLayoutAndDrainsFrame() {
        final Context context = mContent.getContext();
        final CountingListView detached =
                (CountingListView) View.inflate(context, R.layout.counting_list_view, null);
        detached.setAdapter(new FixedSizeAdapter(context));
        detached.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY));
        detached.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
        assertThat(detached.isAttachedToWindow()).isFalse();
        assertThat(detached.getChildAt(0).getLeft()).isEqualTo(100);
        detached.reset();

        detached.mGestureListener.onDown(down());
        detached.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        assertThat(((AbstractAdapterView<?, ?>) detached).mVsyncScheduler.isScheduled()).isFalse();
        assertThat(detached.mLayoutRequests).isEqualTo(0);

        final boolean[] attachedDuringLayout = {false};
        final boolean[] inLayoutAtAttach = {false};
        final int[] layoutRequestsRightAfterAttach = {-1};
        final boolean[] scheduledRightAfterAttach = {false};
        final FrameLayout host =
                new FrameLayout(context) {
                    private boolean mAttachedChild;

                    @Override
                    protected void onLayout(
                            final boolean changed,
                            final int left,
                            final int top,
                            final int right,
                            final int bottom) {
                        super.onLayout(changed, left, top, right, bottom);
                        if (!mAttachedChild) {
                            mAttachedChild = true;
                            addViewInLayout(
                                    detached,
                                    -1,
                                    new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE),
                                    true);
                            attachedDuringLayout[0] = detached.isAttachedToWindow();
                            inLayoutAtAttach[0] = detached.isInLayout();
                            layoutRequestsRightAfterAttach[0] = detached.mLayoutRequests;
                            scheduledRightAfterAttach[0] =
                                    ((AbstractAdapterView<?, ?>) detached)
                                            .mVsyncScheduler.isScheduled();
                        }
                    }
                };
        mContent.addView(host, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        host.requestLayout();

        idleMainLooper();

        assertThat(attachedDuringLayout[0]).isTrue();
        assertThat(inLayoutAtAttach[0]).isTrue();
        assertThat(layoutRequestsRightAfterAttach[0]).isEqualTo(0);
        assertThat(scheduledRightAfterAttach[0]).isTrue();
        assertThat(detached.mLayoutRequests).isEqualTo(0);
        assertThat(detached.mFramesRun).isEqualTo(1);
        assertThat(((AbstractAdapterView<?, ?>) detached).mVsyncScheduler.isScheduled()).isFalse();
        assertThat(detached.getChildAt(0).getLeft()).isEqualTo(55);
    }

    @Test
    public void aDrag_movesTheCellsOnTheNextFrameWithoutRequestingLayoutDuringLayout() {
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);

        assertThat(mListView.mFrameRequests).isEqualTo(1);
        assertThat(mListView.mLayoutRequests).isEqualTo(0);
        idleMainLooper();
        assertThat(mListView.mFramesRun).isEqualTo(1);

        measureAndLayout();

        assertThat(firstChild().getLeft()).isEqualTo(55);
        assertThat(mListView.mLayoutRequestsDuringLayout).isEqualTo(0);
    }

    @Test
    public void onLayout_whileAnimating_requestsTheNextFrameThroughTheScheduler() {
        fling();
        mListView.reset();

        measureAndLayout();

        assertThat(mListView.mFrameRequests).isEqualTo(1);
        assertThat(mListView.mLayoutRequestsDuringLayout).isEqualTo(0);
    }

    @Test
    public void aFlingThatEndsInsideOnLayout_comesToRestOnTheSnapPosition() {
        fling();
        ShadowSystemClock.advanceBy(Duration.ofSeconds(5));
        mListView.reset();

        measureAndLayout();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.getChildAt(2).getLeft()).isEqualTo(100);
        assertThat(mListView.mLayoutRequestsDuringLayout).isEqualTo(0);
        assertThat(mListView.mLayoutRequests).isEqualTo(0);
    }

    @Test
    public void anAnimationThatEndsInsideOnLayoutOffTheSnapPosition_handsOffToItsSnapInThatFrame() {
        mListView.mGestureListener.setAnimateToDistance(-45);
        ShadowSystemClock.advanceBy(Duration.ofSeconds(5));
        mListView.reset();

        measureAndLayout();

        assertThat(firstChild().getLeft()).isEqualTo(55);
        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.snapingTo);
        assertThat(mListView.mFramesRun).isEqualTo(0);
        assertThat(mListView.mLayoutRequestsDuringLayout).isEqualTo(0);
        assertThat(mListView.mLayoutRequests).isEqualTo(0);

        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.mFramesRun).isGreaterThan(1);
        assertThat(mListView.mLayoutRequestsDuringLayout).isEqualTo(0);
        assertThat(firstChild().getLeft()).isEqualTo(100);
    }

    @Test
    public void
            preAttachAnimationDrain_atUnchangedBounds_usesMovementFrameWithoutRelayingOutChildren() {
        final Context context = mContent.getContext();
        final CountingListView detached =
                (CountingListView) View.inflate(context, R.layout.counting_list_view, null);
        final int[] childLayouts = {0};
        detached.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return ADAPTER_SIZE;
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        if (convertView != null) return convertView;
                        final FrameLayout row =
                                new FrameLayout(context) {
                                    @Override
                                    protected void onLayout(
                                            final boolean changed,
                                            final int left,
                                            final int top,
                                            final int right,
                                            final int bottom) {
                                        childLayouts[0]++;
                                        super.onLayout(changed, left, top, right, bottom);
                                    }
                                };
                        row.setLayoutParams(new ViewGroup.LayoutParams(CELL_SIZE, CELL_SIZE));
                        return row;
                    }
                });
        detached.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY));
        detached.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
        assertThat(detached.isAttachedToWindow()).isFalse();
        assertThat(detached.getChildAt(0).getLeft()).isEqualTo(100);
        childLayouts[0] = 0;

        // Queue a pre-attach drag frame, then attach and lay out at unchanged bounds.
        detached.mGestureListener.onDown(down());
        detached.mGestureListener.onScroll(down(), moveTo(180f), 20f, 0f);
        mContent.addView(detached, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        detached.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY));
        detached.layout(0, 0, VIEW_SIZE, VIEW_SIZE);

        // Pre-attach drag drained cleanly without re-laying out already-placed visible children.
        assertThat(detached.getChildAt(0).getLeft()).isEqualTo(80);
        assertThat(childLayouts[0]).isZero();
        mContent.removeView(detached);
    }

    @Test
    public void preAttachAnimationDrain_invalidatedByRtlOrRequestLayout_performsFullLayout() {
        final Context context = mContent.getContext();
        context.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;

        // 1) Pre-attach layoutDirection change (LTR -> RTL) must invalidate the clean pre-attach
        // fast-path and perform a full layout on attach even when bounds are unchanged.
        final int[] rtlChildLayouts = {0};
        final CountingListView rtlList = createDetachedCountingList(context, rtlChildLayouts);
        rtlList.mGestureListener.onDown(down());
        rtlList.mGestureListener.onScroll(down(), moveTo(180f), 20f, 0f);
        rtlList.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mContent.addView(rtlList, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        rtlList.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY));
        rtlList.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
        assertThat(rtlChildLayouts[0]).isGreaterThan(0);
        mContent.removeView(rtlList);

        // 2) Explicit pre-attach requestLayout() must invalidate the clean pre-attach fast-path
        // and perform a full layout on attach even when bounds are unchanged.
        final int[] relayoutChildLayouts = {0};
        final CountingListView relayoutList =
                createDetachedCountingList(context, relayoutChildLayouts);
        relayoutList.mGestureListener.onDown(down());
        relayoutList.mGestureListener.onScroll(down(), moveTo(180f), 20f, 0f);
        relayoutList.requestLayout();
        mContent.addView(relayoutList, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        relayoutList.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY));
        relayoutList.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
        assertThat(relayoutChildLayouts[0]).isGreaterThan(0);
        mContent.removeView(relayoutList);
    }

    private static CountingListView createDetachedCountingList(
            final Context context, final int[] childLayouts) {
        final CountingListView detached =
                (CountingListView) View.inflate(context, R.layout.counting_list_view, null);
        detached.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return ADAPTER_SIZE;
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        if (convertView != null) return convertView;
                        final FrameLayout row =
                                new FrameLayout(context) {
                                    @Override
                                    protected void onLayout(
                                            final boolean changed,
                                            final int left,
                                            final int top,
                                            final int right,
                                            final int bottom) {
                                        childLayouts[0]++;
                                        super.onLayout(changed, left, top, right, bottom);
                                    }
                                };
                        row.setLayoutParams(new ViewGroup.LayoutParams(CELL_SIZE, CELL_SIZE));
                        return row;
                    }
                });
        detached.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY));
        detached.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
        childLayouts[0] = 0;
        return detached;
    }
}
