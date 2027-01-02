// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.idleMain;
import static mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.relayout;
import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.os.CancellationSignal;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.FixedRowsAdapter;
import mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.ManualExecutor;
import mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.MutableRowsAdapter;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class PrependExtentAndAnimatorGuardTest {

    private final LibraryInteractionTestSupport mHost = new LibraryInteractionTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @Test
    public void itemExtentIndexRefreshesGenerationOnPrependSoSplicedTreeIsNotDiscarded() {
        final VersionedExtentAdapter adapter = new VersionedExtentAdapter(mHost.mActivity, 40, 100);
        final ListView<VersionedExtentAdapter> list = new ListView<>(mHost.mActivity);
        list.setAdapter(adapter);
        mHost.mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        relayout(list, 200, 300);

        // Materialize scalar extent tree by scrolling mid-list.
        list.scrollByPixels(1000);
        relayout(list, 200, 300);
        final int queriesBeforePrepend = adapter.mExtentQueries;
        assertThat(queriesBeforePrepend).isGreaterThanOrEqualTo(10);

        // Prepend 5 items AND bump provider generation!
        adapter.prepend(5);
        adapter.notifyItemRangeInserted(0, 5);
        final int queriesRightAfterSplice = adapter.mExtentQueries;
        assertThat(queriesRightAfterSplice - queriesBeforePrepend).isEqualTo(5);

        list.scrollByPixels(100);
        relayout(list, 200, 300);
        assertThat(adapter.mExtentQueries - queriesRightAfterSplice).isLessThanOrEqualTo(3);
    }

    @Test
    public void isTopPrependUpdateRejectsMoveAndRemoveAndRetainDrawnWindowSyncsObservers() {
        final MutableRowsAdapter adapter = new MutableRowsAdapter(30, 100);
        final ListView<MutableRowsAdapter> list = new ListView<>(mHost.mActivity);
        list.setSnapAlignment(SnapAlignment.START);
        list.setAdapter(adapter);
        mHost.mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        relayout(list, 200, 300);

        final List<Integer> prepends = new ArrayList<>();
        list.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
        list.setOnPrependAnchorListener((count, first) -> prepends.add(count));

        list.scrollByPixels(1000);
        relayout(list, 200, 300);
        final int visibleBefore = list.getFirstVisiblePosition();
        assertThat(visibleBefore).isEqualTo(10);

        // 1. Move(5 -> 0) and Remove(0, 2) must NOT misfire OnPrependAnchorListener!
        final Long moved = adapter.mIds.remove(5);
        adapter.mIds.add(0, moved);
        adapter.notifyItemRangeMoved(5, 0, 1);
        relayout(list, 200, 300);
        assertThat(prepends).isEmpty();

        adapter.mIds.remove(0);
        adapter.mIds.remove(0);
        adapter.notifyItemRangeRemoved(0, 2);
        relayout(list, 200, 300);
        assertThat(prepends).isEmpty();

        // 2. True prepend while scrolled down takes retainDrawnWindow fast path (no relayout)
        // and immediately syncs ScrollItemState, ViewportObservers, WorkingRangeTracker, and
        // OnScrollListener.onScrollItemsChanged!
        final List<Integer> viewportFirsts = new ArrayList<>();
        list.addOnViewportChangedListener(
                (v, state) -> viewportFirsts.add(state.getFirstVisiblePosition()));
        final List<Integer> workingVisibleFirsts = new ArrayList<>();
        final WorkingRangeSubscription sub =
                list.observeWorkingRange(
                        new OnWorkingRangeListener() {
                            @Override
                            public void onWorkingRangeChanged(
                                    final View view, final WorkingRangeSnapshot snapshot) {
                                workingVisibleFirsts.add(snapshot.getVisibleFirst());
                            }
                        });
        final List<Integer> scrollItemsCurrent = new ArrayList<>();
        list.addOnScrollListener(
                new OnScrollListener() {
                    @Override
                    public void onScrollItemsChanged(
                            final AbstractAdapterView<?, ?> view, final ScrollItemState state) {
                        scrollItemsCurrent.add(state.getCurrentPosition());
                    }

                    @Override
                    public void onScrolled(
                            final AbstractAdapterView<?, ?> view, final int displacement) {}

                    @Override
                    public void onScrollStateChanged(
                            final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {}
                });

        final int beforePos = list.getFirstVisiblePosition();
        viewportFirsts.clear();
        workingVisibleFirsts.clear();
        scrollItemsCurrent.clear();

        adapter.prepend(4);
        adapter.notifyItemRangeInserted(0, 4);

        // No relayout called yet — retainDrawnWindow synced everything immediately!
        assertThat(prepends).containsExactly(4);
        assertThat(list.getScrollItemState().getCurrentPosition()).isEqualTo(beforePos + 4);
        assertThat(workingVisibleFirsts).contains(beforePos + 4);
        assertThat(scrollItemsCurrent).contains(beforePos + 4);
        idleMain(); // ViewportObservers delivers posted snapshot on main looper
        assertThat(viewportFirsts).contains(beforePos + 4);
        sub.close();
    }

    @Test
    public void negativeStartCellPositionInRestoredStateClampsCleanlyWithoutCrashing() {
        final ListView<FixedRowsAdapter> list = new ListView<>(mHost.mActivity);
        list.setAdapter(new FixedRowsAdapter(10, 100, true));
        mHost.mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        relayout(list, 200, 300);

        final LayoutManagerState<?> tampered =
                new LayoutManagerState<>(View.BaseSavedState.EMPTY_STATE, 0, -5);
        ((AbstractAdapterView<?, ?>) list).onRestoreInstanceState(tampered);
        relayout(list, 200, 300);
        assertThat(list.getFirstVisiblePosition()).isZero();
    }

    @Test
    public void circularWorkingRangePruningPreservesWrappedSeamPrefetchJobs() {
        final WorkingRangeTracker tracker = new WorkingRangeTracker();
        // Item count 20, circular visible [18..1] (wrapped!), forward preload [2..4], landing
        // [19..2]
        tracker.update(
                mHost.mRoot, ThermalGovernor.Tier.NOMINAL, 18, 1, 20, 300, 100, 1, 19, 2, true);
        assertThat(tracker.containsAnyWorkingPosition(0)).isTrue();
        assertThat(tracker.containsAnyWorkingPosition(1)).isTrue();
        assertThat(tracker.containsAnyWorkingPosition(2)).isTrue();
        assertThat(tracker.containsAnyWorkingPosition(18)).isTrue();
        assertThat(tracker.containsAnyWorkingPosition(19)).isTrue();
        assertThat(tracker.containsAnyWorkingPosition(10)).isFalse();

        // Verify ItemPreparations.cancelOutside(tracker, ...) keeps wrapped seam jobs and cancels
        // far jobs!
        final ManualExecutor prepExec = new ManualExecutor();
        final SimpleContentAdapter contentAdapter = new SimpleContentAdapter(20, prepExec);
        final ItemPreparations<?, ?> preps = ItemPreparations.forAdapter(contentAdapter);
        assertThat(preps).isNotNull();
        preps.setCapacity(8);
        preps.readyForView(0, 100, 100); // wrapped visible seam
        preps.readyForView(19, 100, 100); // primary visible seam
        preps.readyForView(10, 100, 100); // outside working range
        preps.cancelOutside(tracker, -1, -1, 19, 2);
        assertThat(preps.hasPendingOrReady(0)).isTrue();
        assertThat(preps.hasPendingOrReady(19)).isTrue();
        assertThat(preps.hasPendingOrReady(10)).isFalse();
    }

    @Test
    public void scrollAnimatorRemainingDistanceAndAdapterAnimatorSnapLivelockAreGuarded() {
        final ScrollAnimator scrollAnimator = new ScrollAnimator(mHost.mActivity, true);
        scrollAnimator.setFinalOffset(Integer.MAX_VALUE);
        // Simulate negative current offset -> difference exceeds Integer.MAX_VALUE, saturates
        // safely!
        scrollAnimator.snapTo(-100);
        scrollAnimator.computeScrollOffset(scrollAnimator.nowNanos() + 1_000_000_000L);
        scrollAnimator.setFinalOffset(Integer.MAX_VALUE);
        assertThat(scrollAnimator.getRemainingDistance()).isEqualTo(Integer.MAX_VALUE);

        // AdapterAnimator prevents recursive snap livelock when previousState == State.snapingTo
        // and saturates finalOffset + adjustment without 32-bit wraparound.
        final FrameLayout host = new FrameLayout(mHost.mActivity);
        final AtomicInteger snapCalls = new AtomicInteger();
        final LayoutManagerAttributes attrs =
                new LayoutManagerAttributes(
                        false, true, false, 0, SnapPosition.center, false, 0, false, false, false);
        final ListLayoutManager layout =
                new ListLayoutManager(host, null, new AdapterViewManager(), attrs);
        final LayoutManagerBridge bridge =
                new LayoutManagerBridge(layout) {
                    @Override
                    public int snapTo(final ViewGroup viewGroup) {
                        snapCalls.incrementAndGet();
                        return 10; // Always returns non-zero even after snap!
                    }

                    @Override
                    public int getFlingSnapAdjustment(
                            final ViewGroup viewGroup, final int finalOffset) {
                        return Integer.MAX_VALUE;
                    }
                };
        final AdapterAnimator animator =
                new AdapterAnimator(
                        host,
                        () -> {},
                        false,
                        true,
                        bridge,
                        ViewConfiguration.get(mHost.mActivity),
                        new ScrollListenerDispatcher());

        // 1. Zero-progress snap terminates immediately without re-snapping.
        animator.accumulateDrag(0f, 40f);
        animator.onUp();
        assertThat(animator.getState()).isEqualTo(AdapterAnimator.State.snapingTo);
        assertThat(snapCalls.get()).isEqualTo(1);
        animator.scrollAnimator().forceFinished(true);
        animator.onFrameLaidOut();
        assertThat(animator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(snapCalls.get()).isEqualTo(1);

        // 2. Non-zero-progress snap permits one corrective re-snap (e.g. mid-snap resize)
        // and then stops cleanly even if snapTo keeps returning non-zero.
        snapCalls.set(0);
        animator.accumulateDrag(0f, 40f);
        animator.onUp();
        assertThat(animator.getState()).isEqualTo(AdapterAnimator.State.snapingTo);
        assertThat(snapCalls.get()).isEqualTo(1);
        final long end1 =
                animator.scrollAnimator().nowNanos()
                        + animator.scrollAnimator()
                                .remainingDurationNanos(animator.scrollAnimator().nowNanos())
                        + 1_000_000_000L;
        animator.computeScrollOffset(end1);
        animator.onFrameLaidOut();
        assertThat(animator.getState()).isEqualTo(AdapterAnimator.State.snapingTo);
        assertThat(snapCalls.get()).isEqualTo(2);
        final long end2 =
                animator.scrollAnimator().nowNanos()
                        + animator.scrollAnimator()
                                .remainingDurationNanos(animator.scrollAnimator().nowNanos())
                        + 1_000_000_000L;
        animator.computeScrollOffset(end2);
        animator.onFrameLaidOut();
        assertThat(animator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(snapCalls.get()).isEqualTo(2);

        // Overflowing fling + adjustment saturates to Integer.MAX_VALUE rather than wrapping
        // negative.
        animator.fling(0f, 5000f, false);
        assertThat(animator.scrollAnimator().getFinalOffset()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    public void itemGesturesFollowsDynamicOrientationChanges() {
        final ListView<FixedRowsAdapter> list = new ListView<>(mHost.mActivity);
        list.setSnapAlignment(SnapAlignment.START);
        list.setAdapter(new FixedRowsAdapter(10, 100, true));
        mHost.mRoot.addView(list, new FrameLayout.LayoutParams(300, 300));
        relayout(list, 300, 300);

        final List<Integer> swipeDirs = new ArrayList<>();
        final ItemGestures gestures =
                new ItemGestures(
                        list,
                        new OnItemGestureListener() {
                            @Override
                            public boolean canDrag(final int position) {
                                return false;
                            }

                            @Override
                            public boolean onMove(final int fromPosition, final int toPosition) {
                                return false;
                            }

                            @Override
                            public boolean canSwipe(final int position, final int direction) {
                                return true;
                            }

                            @Override
                            public boolean onSwipe(final int position, final int direction) {
                                swipeDirs.add(direction);
                                return true;
                            }
                        },
                        list.sceneLayout());

        // Start vertical -> horizontal swipe reports FOCUS_RIGHT.
        assertThat(list.sceneLayout().isVerticalScroll()).isTrue();
        final long t0 = SystemClock.uptimeMillis();
        sendSwipe(gestures, t0, 20f, 50f, 240f, 50f);
        assertThat(swipeDirs).containsExactly(View.FOCUS_RIGHT);

        // Flip layout orientation to horizontal dynamically -> vertical swipe reports FOCUS_DOWN!
        list.sceneLayout().getScrollDirectionManager().setVerticalScroll(false);
        assertThat(list.sceneLayout().isVerticalScroll()).isFalse();
        sendSwipe(gestures, t0 + 200, 50f, 20f, 50f, 240f);
        assertThat(swipeDirs).containsExactly(View.FOCUS_RIGHT, View.FOCUS_DOWN);
    }

    private static void sendSwipe(
            final ItemGestures gestures,
            final long t0,
            final float startX,
            final float startY,
            final float endX,
            final float endY) {
        final MotionEvent down =
                MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, startX, startY, 0);
        final MotionEvent mid =
                MotionEvent.obtain(
                        t0,
                        t0 + 16,
                        MotionEvent.ACTION_MOVE,
                        (startX + endX) * 0.5f,
                        (startY + endY) * 0.5f,
                        0);
        final MotionEvent end =
                MotionEvent.obtain(t0, t0 + 32, MotionEvent.ACTION_MOVE, endX, endY, 0);
        final MotionEvent up =
                MotionEvent.obtain(t0, t0 + 48, MotionEvent.ACTION_UP, endX, endY, 0);
        try {
            gestures.touch(down);
            gestures.touch(mid);
            gestures.touch(end);
            gestures.touch(up);
        } finally {
            down.recycle();
            mid.recycle();
            end.recycle();
            up.recycle();
        }
    }

    private static final class VersionedExtentAdapter extends IncrementalAdapter
            implements ItemExtentProvider {
        private final Context mContext;
        private final int mExtent;
        private final List<Long> mIds = new ArrayList<>();
        private long mGeneration = 1L;
        private long mNextPrependId = -1L;
        int mExtentQueries;

        VersionedExtentAdapter(final Context context, final int count, final int extent) {
            mContext = context;
            mExtent = extent;
            for (int i = 0; i < count; i++) {
                mIds.add(5000L + i);
            }
        }

        void prepend(final int count) {
            final List<Long> added = new ArrayList<>(count);
            for (int i = count - 1; i >= 0; i--) {
                added.add(mNextPrependId - i);
            }
            mNextPrependId -= count;
            mIds.addAll(0, added);
            mGeneration++;
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Object getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemExtentGeneration(final ViewGroup parent, final boolean vertical) {
            return mGeneration;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup parent, final boolean vertical) {
            mExtentQueries++;
            return mExtent;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(mContext);
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mExtent));
            return view;
        }
    }

    private static final class SimpleContentAdapter extends IncrementalAdapter
            implements ItemContentAdapter<Integer, String> {
        private final int mCount;
        private final Executor mExecutor;

        SimpleContentAdapter(final int count, final Executor executor) {
            mCount = count;
            mExecutor = executor;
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
            return convertView != null ? convertView : new View(parent.getContext());
        }

        @Override
        public Integer getItemPreparationKey(
                final int position, final int width, final int height) {
            return position;
        }

        @Override
        public Executor getItemPreparationExecutor() {
            return mExecutor;
        }

        @Override
        public String prepareItemContent(final Integer key, final CancellationSignal cancellation) {
            return "item-" + key;
        }

        @Override
        public View bindPreparedItem(
                final int position,
                final View convertView,
                final ViewGroup parent,
                final String content) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setTag(content);
            return view;
        }
    }
}
