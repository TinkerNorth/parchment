// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.IdentityHashMap;
import java.util.Map;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class ScrollItemStateTest {
    private final Rows mRows = new Rows();
    private SettleListView mView;
    private FrameLayout mScreen;

    @Test
    public void draggingChangesCurrentBeforeSettledAndLeavesSelectionAlone() {
        open(R.layout.settle_list_start);
        state(0, 0, 0, ScrollState.idle);
        final ScrollItemState original = mView.getScrollItemState();
        drag(64);
        state(1, 1, 0, ScrollState.dragging);
        assertEquals(-1, mView.getSelectedItemPosition());
        mView.getGestureListener().onUp();
        state(1, 1, 0, ScrollState.settling);
        finish();
        state(1, 1, 1, ScrollState.idle);
        assertEquals(0, original.getCurrentPosition());
        assertEquals(0, original.getSettledPosition());
    }

    @Test
    public void aHorizontalSeekReportsItsDestinationBeforeItCanBeBound() {
        open(R.layout.settle_list_start_within_content_horizontal);
        mView.smoothScrollToPosition(36);
        state(0, 36, 0, ScrollState.settling);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
        assertEquals(36, mView.getScrollItemState().getTargetPosition());
        mView.smoothScrollToPosition(9);
        assertEquals(9, mView.getScrollItemState().getTargetPosition());
        finish();
        state(9, 9, 9, ScrollState.idle);
    }

    @Test
    public void interruptionReplacesThePendingSeekWithTheRealReleaseTarget() {
        open(R.layout.settle_list_start);
        mView.smoothScrollToPosition(2);
        assertEquals(ScrollState.settling, mView.getScrollItemState().getScrollState());
        assertEquals(2, mView.getScrollItemState().getTargetPosition());
        final MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 80, 80, 0);
        mView.getGestureListener().onDown(down);
        down.recycle();
        drag(-240);
        final ScrollItemState interrupted = mView.getScrollItemState();
        assertTrue(interrupted.getCurrentPosition() < 2);
        assertEquals(interrupted.getCurrentPosition(), interrupted.getTargetPosition());
        assertEquals(0, interrupted.getSettledPosition());
        mView.getGestureListener().onUp();
        finish();
        assertEquals(
                interrupted.getTargetPosition(), mView.getScrollItemState().getSettledPosition());
    }

    @Test
    public void pageFlingPublishesOnlyItsAcceptedDestinationAndEmptyStateClearsAllItems() {
        open(R.layout.settle_list_view_pager);
        mView.getGestureListener().fling(0, -1200, false);
        state(0, 1, 0, ScrollState.settling);
        finish();
        state(1, 1, 1, ScrollState.idle);
        mRows.mCount = 0;
        mRows.notifyDataSetChanged();
        state(-1, -1, -1, ScrollState.idle);
        mRows.mCount = 5;
        mRows.notifyDataSetChanged();
        shadowOf(Looper.getMainLooper()).idle();
        state(0, 0, 0, ScrollState.idle);
        mScreen.removeView(mView);
        state(-1, -1, -1, ScrollState.idle);
    }

    @Test
    public void freeFlingHasNoOrdinalTargetAndItsRestingPositionFollowsVisibleContent() {
        open(R.layout.settle_list_on_screen);
        final int before = mView.getScrollItemState().getSettledPosition();
        mView.getGestureListener().fling(0, -900, false);
        assertEquals(-1, mView.getScrollItemState().getTargetPosition());
        assertEquals(before, mView.getScrollItemState().getSettledPosition());
        finish();
        final ScrollItemState landed = mView.getScrollItemState();
        assertTrue(landed.getCurrentPosition() > before);
        assertEquals(landed.getCurrentPosition(), landed.getSettledPosition());
    }

    @Test
    public void observersSeeReplacementAndOnlyDistinctFramesAfterCommit() {
        open(R.layout.settle_list_start);
        final Events observer = new Events();
        mView.setOnScrollListener(observer);
        mView.smoothScrollToPosition(27);
        assertEquals(27, observer.mLast.getTargetPosition());
        mView.smoothScrollToPosition(8);
        assertEquals(8, observer.mLast.getTargetPosition());
        finish();
        assertEquals(8, observer.mLast.getSettledPosition());
        assertEquals(-1, mView.getSelectedItemPosition());
        final int count = observer.mCount;
        mView.forceLayout();
        mView.layout(0, 0, 300, 300);
        assertEquals(count, observer.mCount);
    }

    @Test
    public void aSharedListenerRoutesSimultaneousTargetsByTheirSourceCollections() {
        open(R.layout.settle_list_start);
        final SettleListView other =
                (SettleListView) View.inflate(mView.getContext(), R.layout.settle_list_start, null);
        other.setAdapter(mRows);
        mScreen.addView(other, new FrameLayout.LayoutParams(300, 300));
        shadowOf(Looper.getMainLooper()).idle();
        final Events observer = new Events();
        mView.setOnScrollListener(observer);
        other.setOnScrollListener(observer);

        mView.smoothScrollToPosition(8);
        other.smoothScrollToPosition(27);
        assertEquals(8, observer.mStates.get(mView).getTargetPosition());
        assertEquals(27, observer.mStates.get(other).getTargetPosition());
    }

    private static final class Events implements OnScrollListener {
        final Map<AbstractAdapterView<?, ?>, ScrollItemState> mStates = new IdentityHashMap<>();
        ScrollItemState mLast;
        int mCount;

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {}

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {}

        @Override
        public void onScrollItemsChanged(
                final AbstractAdapterView<?, ?> view, final ScrollItemState state) {
            assertEquals(view.getScrollItemState(), state);
            assertTrue(!state.equals(mStates.put(view, state)));
            mLast = state;
            mCount++;
        }
    }

    @Test
    public void finiteClampSettlesAtTheReachableAlignmentEvenWhenTheRequestedItemIsFarther() {
        mRows.mCount = 5;
        open(R.layout.settle_list_start_within_content);
        mView.smoothScrollToPosition(4);
        assertEquals(4, mView.getScrollItemState().getTargetPosition());
        finish();
        state(2, 2, 2, ScrollState.idle);
        assertTrue(mView.getLastVisiblePosition() >= 4);
    }

    @Test
    public void removingTheActiveAdapterClearsTheSnapshotAndTheRetainedValueStaysImmutable() {
        open(R.layout.settle_list_start);
        mView.smoothScrollToPosition(18);
        final ScrollItemState saved = mView.getScrollItemState();
        mView.setAdapter(null);
        assertEquals(ScrollItemState.EMPTY, mView.getScrollItemState());
        assertEquals(18, saved.getTargetPosition());
        assertEquals(0, saved.getSettledPosition());
    }

    @Test
    public void aGroupedSeekEndsAtTheAlignedRowRepresentative() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout content = new FrameLayout(activity);
        activity.setContentView(content);
        final SnapSettleTest.SettleGridView grid =
                (SnapSettleTest.SettleGridView)
                        activity.getLayoutInflater()
                                .inflate(R.layout.settle_grid_center, content, false);
        grid.setAdapter(mRows);
        content.addView(grid, new FrameLayout.LayoutParams(240, 300));
        shadowOf(Looper.getMainLooper()).idle();
        grid.smoothScrollToPosition(7);
        assertEquals(7, grid.getScrollItemState().getTargetPosition());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        final ScrollItemState atRest = grid.getScrollItemState();
        assertEquals(6, atRest.getCurrentPosition());
        assertEquals(6, atRest.getSettledPosition());
    }

    @Test
    public void alignedCircularSeamKeepsTheLastCommittedRealOrdinalUntilRelease() {
        mRows.mCount = 9;
        open(R.layout.settle_list_centered_loop);
        mView.smoothScrollToPosition(8);
        finish();
        state(8, 8, 8, ScrollState.idle);
        drag(64);
        state(0, 0, 8, ScrollState.dragging);
        mView.getGestureListener().onUp();
        finish();
        state(0, 0, 0, ScrollState.idle);
        drag(-64);
        state(8, 8, 0, ScrollState.dragging);
        mView.getGestureListener().onUp();
        finish();
        state(8, 8, 8, ScrollState.idle);
    }

    @Test
    public void itemStateUsesTheConfiguredReadingLineAfterAResize() {
        open(R.layout.settle_list_start);
        mView.setSnapAlignment(new SnapAlignment(.25, .5, 6));
        mView.smoothScrollToPosition(10);
        finish();
        state(10, 10, 10, ScrollState.idle);
        final View item = mView.getLayoutManager().getViewForPosition(10);
        assertEquals(31, item.getTop());
        mView.setPadding(0, 8, 0, 16);
        mView.setLayoutParams(new FrameLayout.LayoutParams(300, 380));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(64));
        mView.smoothScrollToPosition(10);
        finish();
        state(10, 10, 10, ScrollState.idle);
        assertEquals(53, mView.getLayoutManager().getViewForPosition(10).getTop());
    }

    private void drag(final int distance) {
        mView.getGestureListener().accumulateDrag(distance, distance);
        mView.requestAnimationFrame();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
    }

    private void finish() {
        for (int i = 0;
                i < 600 && mView.getGestureListener().getState() != AdapterAnimator.State.notMoving;
                i++) {
            mView.reset();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
    }

    private void state(
            final int current, final int target, final int settled, final ScrollState motion) {
        final ScrollItemState state = mView.getScrollItemState();
        assertEquals("current", current, state.getCurrentPosition());
        assertEquals("target", target, state.getTargetPosition());
        assertEquals("settled", settled, state.getSettledPosition());
        assertEquals("motion", motion, state.getScrollState());
    }

    private void open(final int resource) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mScreen = new FrameLayout(activity);
        activity.setContentView(mScreen);
        mView = (SettleListView) activity.getLayoutInflater().inflate(resource, mScreen, false);
        mView.setAdapter(mRows);
        mScreen.addView(mView, new FrameLayout.LayoutParams(300, 300));
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class Rows extends BaseAdapter {
        int mCount = 50;

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Long getItem(final int position) {
            return (long) position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            if (recycled != null) return recycled;
            final View row = new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            return row;
        }
    }
}
