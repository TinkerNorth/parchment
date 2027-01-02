// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingGridView;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingListView;
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.assertj.core.api.Condition;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AnimationFrameAdaptivePagerAndSmoothScrollTest
        extends AnimationFrameSchedulingTestSupport {

    @Test
    public void regroupingCancelsTheOldPageFlingAndTheNextFlingPagesByTheNewBand() {
        final CountingGridView grid = adaptivePager();
        flingPage(grid);
        assertThat(grid.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.flinging);
        resizePager(grid, 3 * CELL_SIZE);
        idleMainLooper();
        assertThat(grid.getFirstVisiblePosition()).isZero();

        flingPage(grid);
        idleMainLooper();
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(3);
        assertThat(grid.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.notMoving);
    }

    @Test
    public void pagingAdvancesFromTheHeaderToTheFeaturedBandAndThenToTheNextThreeCards() {
        final CountingGridView grid = adaptivePager();
        grid.setSpanSizeLookup(GallerySpans.INSTANCE);
        resizePager(grid, 3 * CELL_SIZE);
        flingPage(grid);
        idleMainLooper();
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(grid.mLayoutManager.getViewForPosition(2).getLeft()).isZero();

        flingPage(grid);
        idleMainLooper();
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(3);
        assertThat(grid.mLayoutManager.getViewForPosition(5).getLeft()).isZero();
    }

    @Test
    public void circularGridPlacesTheHeaderAfterThePartiallyFilledLastBand() {
        final Context context = mContent.getContext();
        final View inflated = View.inflate(context, R.layout.adaptive_grid_circular, null);
        final GridView<BaseAdapter> grid = inflated.findViewById(R.id.surface_grid_view);
        grid.setFixedLaneCount(3);
        grid.setSpanSizeLookup(GallerySpans.INSTANCE);
        grid.setAdapter(new FixedSizeAdapter(context));
        mContent.addView(grid, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        layOut(grid);
        final AbstractAdapterView<?, ?> host = grid;
        for (int band = 0; band < 4; band++) host.scrollForInput(-CELL_SIZE);
        host.scrollForInput(-9);
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(LAST_CELL);
        assertThat(host.sceneLayout().getViewForPosition(LAST_CELL).getLeft()).isEqualTo(-9);
        assertThat(host.sceneLayout().getViewForPosition(0).getLeft()).isEqualTo(CELL_SIZE - 9);
    }

    @Test
    public void aResizeDuringDragDiscardsTheOldPointerUntilTheNextDown() {
        final CountingGridView grid = adaptivePager();
        final long firstDown = SystemClock.uptimeMillis();
        dragEvent(grid, firstDown, 0, MotionEvent.ACTION_DOWN, 250);
        dragEvent(grid, firstDown, 16, MotionEvent.ACTION_MOVE, 200);
        resizePager(grid, 3 * CELL_SIZE);
        final int afterResize = grid.getChildAt(0).getLeft();
        dragEvent(grid, firstDown, 32, MotionEvent.ACTION_MOVE, 140);
        assertThat(grid.getChildAt(0).getLeft()).isEqualTo(afterResize);
        dragEvent(grid, firstDown, 48, MotionEvent.ACTION_UP, 140);
        idleMainLooper();

        final View tracked = grid.getChildAt(0);
        final int beforeDrag = tracked.getLeft();
        final long nextDown = SystemClock.uptimeMillis() + 64;
        dragEvent(grid, nextDown, 0, MotionEvent.ACTION_DOWN, 250);
        dragEvent(grid, nextDown, 16, MotionEvent.ACTION_MOVE, 210);
        assertThat(tracked.getLeft()).isLessThan(beforeDrag);
        dragEvent(grid, nextDown, 32, MotionEvent.ACTION_CANCEL, 210);
    }

    @Test
    public void aPendingSelectionBeforeResizeAlsoCancelsTheHeldPointer() {
        final CountingGridView grid = adaptivePager();
        final long firstDown = SystemClock.uptimeMillis();
        dragEvent(grid, firstDown, 0, MotionEvent.ACTION_DOWN, 250);
        dragEvent(grid, firstDown, 16, MotionEvent.ACTION_MOVE, 200);
        grid.setSelection(3);
        resizePager(grid, 3 * CELL_SIZE);
        assertThat(grid.getSelectedItemPosition()).isEqualTo(3);
        final View tracked = grid.getSelectedView();
        assertThat(tracked).isNotNull();
        final int oldLeft = tracked.getLeft();
        dragEvent(grid, firstDown, 32, MotionEvent.ACTION_MOVE, 140);
        assertThat(tracked.getLeft()).isEqualTo(oldLeft);
    }

    @Test
    public void changingAnOccupiedSpanDuringADragDiscardsTheHeldPointer() {
        final CountingGridView grid = adaptivePager();
        final MutableSpans spans = new MutableSpans();
        grid.setSpanSizeLookup(spans);
        resizePager(grid, 2 * CELL_SIZE);
        final long downTime = SystemClock.uptimeMillis();
        dragEvent(grid, downTime, 0, MotionEvent.ACTION_DOWN, 250);
        dragEvent(grid, downTime, 16, MotionEvent.ACTION_MOVE, 200);
        spans.mFirst = 2;
        grid.getAdapter().notifyDataSetChanged();
        resizePager(grid, 2 * CELL_SIZE);
        final int before = grid.getChildAt(0).getLeft();
        dragEvent(grid, downTime, 32, MotionEvent.ACTION_MOVE, 140);
        assertThat(grid.getChildAt(0).getLeft()).isEqualTo(before);
    }

    @Test
    public void payloadWithUnchangedSpanContinuesThePageFlingAndAResizedSpanCancelsIt() {
        final CountingGridView grid = adaptivePager();
        final MutableSpans spans = new MutableSpans();
        final PagerRows rows = new PagerRows();
        grid.setAdapter(rows);
        grid.setSpanSizeLookup(spans);
        resizePager(grid, 2 * CELL_SIZE);
        flingPage(grid);
        rows.notifyItemRangeChanged(0, 1, "label");
        resizePager(grid, 2 * CELL_SIZE);
        idleMainLooper();
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(2);

        flingPage(grid);
        spans.mFirst = 2;
        rows.notifyItemRangeChanged(0, 1, "wide");
        assertThat(grid.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        resizePager(grid, 2 * CELL_SIZE);
        final int afterReflow = grid.getFirstVisiblePosition();
        idleMainLooper();
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(afterReflow);
    }

    @Test
    public void aSmoothScrollToPositionFromRest_reportsSettlingThenIdleOnceEach() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.smoothScrollToPosition(SEVENTH_CELL);
        idleMainLooper();

        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void aSmoothScrollToADrawnCell_reportsSettlingThenIdleOnceEach() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.smoothScrollToPosition(SECOND_CELL);
        idleMainLooper();

        assertThat(mListView.mLayoutManager.getViewForPosition(SECOND_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void theSummedDisplacementOfASmoothScroll_isTheDistanceTheContentMoved() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        final int before = mListView.mLayoutManager.getViewForPosition(FIRST_CELL).getLeft();

        mListView.smoothScrollToPosition(THIRD_CELL);
        idleMainLooper();

        final int after = mListView.mLayoutManager.getViewForPosition(FIRST_CELL).getLeft();
        assertThat(after - before).isEqualTo(-TWO_CELLS_OF_MOVEMENT);
        assertThat(listener.mDisplacementSum).isEqualTo(after - before);
    }

    @Test
    public void aSmoothScrollToTheCellAlreadyInPlace_reportsNothing() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.smoothScrollToPosition(FIRST_CELL);
        idleMainLooper();

        assertThat(mListView.mFrameRequests).isEqualTo(0);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void aSmoothScroll_runsOnAnimationFramesWithoutLayoutPasses() {
        mListView.smoothScrollToPosition(SEVENTH_CELL);
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.mFramesRun).isGreaterThan(1);
        assertThat(mListView.mLayoutPasses).isEqualTo(0);
        assertThat(mListView.mLayoutRequests).isEqualTo(0);
        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void aSmoothScroll_whileALayoutIsPending_isCarriedForwardByTheLayoutPass() {
        mListView.smoothScrollToPosition(SEVENTH_CELL);
        mListView.requestLayout();
        assertThat(mListView.mLayoutRequests).isEqualTo(1);

        idleMainLooper();

        assertThat(mListView.mLayoutPasses).isEqualTo(1);
        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void detachingTheViewMidSmoothScroll_stopsTheCallbacks() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.smoothScrollToPosition(SEVENTH_CELL);
        runOneFrame();
        final int callsBeforeDetach = listener.mCalls.size();
        assertThat(callsBeforeDetach).isGreaterThan(0);

        mContent.removeView(mListView);
        assertThat(mListView.isAttachedToWindow()).isFalse();
        idleMainLooper();

        assertThat(listener.mCalls).hasSize(callsBeforeDetach);
    }

    @Test
    public void aFlingRefusedAtTheStart_movesNothingAndReportsNothing() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        final int before = firstChild().getLeft();

        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(245f), -45f, 0f);
        idleMainLooper();
        mListView.mGestureListener.onFling(down(), moveTo(300f), -FLING_VELOCITY, 0f);
        mListView.mGestureListener.onUp();
        idleMainLooper();

        assertThat(firstChild().getLeft()).isEqualTo(before);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void aSmoothScrollThatEndsInItsFirstFrame_stillReportsSettlingThenIdle() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.smoothScrollToPosition(SEVENTH_CELL);
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        idleMainLooper();

        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mMovementSources).containsOnly(mListView);
        assertThat(listener.mStateSources).containsOnly(mListView);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void aFlingThatEndsInItsFirstFrame_stillReportsSettlingThenIdle() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        fling();
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void
            aFlingThatEndsOnASnapPoint_withSelectOnSnap_reportsTheSelectionWithoutALayoutPass() {
        final CountingListView listView = selectOnSnapListView();
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        listView.setOnItemSelectedListener(selections);
        listView.reset();

        fling(listView);
        idleMainLooper();

        assertThat(listView.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(listView.mLayoutPasses).isEqualTo(0);
        assertThat(selections.mPositions).containsExactly(FIRST_CELL, THIRD_CELL);
    }

    @Test
    public void
            aTapUnderCircularScroll_withSelectOnSnap_reportsTheTappedCellOnceInTheFrameThatRests() {
        final CountingListView listView = circularSelectOnSnapListView();
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        listView.setOnItemSelectedListener(selections);
        final View tappedCell = listView.mLayoutManager.getViewForPosition(SECOND_CELL);
        listView.reset();

        tap(listView, tappedCell);
        idleMainLooper();

        assertThat(listView.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(selections.mPositions).containsExactly(SECOND_CELL);

        layOut(listView);
        idleMainLooper();

        assertThat(selections.mPositions).containsExactly(SECOND_CELL);
    }

    @Test
    public void aFlingUnderCircularScroll_withSelectOnSnap_reportsNoSelection() {
        final CountingListView listView = circularSelectOnSnapListView();
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        listView.setOnItemSelectedListener(selections);

        fling(listView);
        idleMainLooper();

        assertThat(listView.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(selections.mPositions).isEmpty();
    }

    @Test
    public void reattachingMidSeekAfterAStall_neverStepsBackAndLandsExactly() {
        final ResizableAdapter adapter = new ResizableAdapter(mListView.getContext());
        adapter.setCount(A_LONG_ADAPTER);
        mListView.setAdapter(adapter);
        measureAndLayout();
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.smoothScrollToPosition(A_CELL_FAR_DOWN_THE_LIST);
        runFrames(FRAMES_INTO_THE_FLING);
        mContent.removeView(mListView);
        idleMainLooper();
        mContent.addView(mListView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));

        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mLayoutManager.getViewForPosition(A_CELL_FAR_DOWN_THE_LIST).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mDisplacements).are(new IsNegative());
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void replacingTheAdapterMidFlingWithAnEmptyOneSettlesWithoutChildren() {
        fling();
        runFrames(FRAMES_INTO_THE_FLING);
        assertThat(mListView.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.flinging);
        final ResizableAdapter replacement = new ResizableAdapter(mListView.getContext());
        replacement.setCount(EMPTY_ADAPTER);

        mListView.setAdapter(replacement);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.getChildCount()).isZero();
        assertThat(mListView.getLastVisiblePosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void replacingTheAdapterMidFlingWithAShorterOneSettlesOnItsChildren() {
        fling();
        runFrames(FRAMES_INTO_THE_FLING);
        final View oldChild = mListView.getChildAt(0);
        assertThat(mListView.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.flinging);
        final ResizableAdapter replacement = new ResizableAdapter(mListView.getContext());
        replacement.setCount(2);

        mListView.setAdapter(replacement);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(oldChild.getParent()).isNull();
        assertThat(mListView.getLastVisiblePosition()).isEqualTo(1);
        assertThat(mListView.getChildCount()).isEqualTo(2);
    }

    @Test
    public void reattachingTheViewAfterADetachMidSmoothScroll_resumesTheScrollAndLands() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.smoothScrollToPosition(SEVENTH_CELL);
        runOneFrame();
        mContent.removeView(mListView);
        idleMainLooper();

        mContent.addView(mListView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    private CountingGridView adaptivePager() {
        final Context context = mContent.getContext();
        final CountingGridView grid =
                (CountingGridView)
                        View.inflate(context, R.layout.counting_adaptive_pager_grid, null);
        grid.setAdapter(new FixedSizeAdapter(context));
        mContent.addView(grid);
        resizePager(grid, 2 * CELL_SIZE);
        return grid;
    }

    private enum GallerySpans implements GridSpanSizeLookup {
        INSTANCE;

        @Override
        public int getSpanSize(final int position, final int laneCount) {
            if (position == 0) return laneCount;
            if (position == 1) return Math.min(2, laneCount);
            return 1;
        }
    }

    private static final class MutableSpans implements GridSpanSizeLookup {
        private int mFirst = 1;

        @Override
        public int getSpanSize(final int position, final int laneCount) {
            return position == 0 ? Math.min(mFirst, laneCount) : 1;
        }
    }

    private static final class PagerRows extends IncrementalAdapter {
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
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            if (recycled != null) return recycled;
            final View row = new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(CELL_SIZE, CELL_SIZE));
            return row;
        }
    }

    private static void dragEvent(
            final View grid,
            final long downTime,
            final long elapsed,
            final int action,
            final int x) {
        final MotionEvent event =
                MotionEvent.obtain(downTime, downTime + elapsed, action, x, 50, 0);
        try {
            grid.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static void resizePager(final CountingGridView grid, final int height) {
        grid.setLayoutParams(new FrameLayout.LayoutParams(VIEW_SIZE, height));
        grid.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        grid.layout(0, 0, VIEW_SIZE, height);
    }

    private static void flingPage(final CountingGridView grid) {
        grid.mGestureListener.onDown(down());
        grid.mGestureListener.onFling(down(), moveTo(100f), FLING_VELOCITY, 0f);
        grid.mGestureListener.onUp();
    }

    private CountingListView circularSelectOnSnapListView() {
        return countingListView(R.layout.counting_circular_select_on_snap_list_view);
    }

    private static void tap(final CountingListView listView, final View cell) {
        final int cellStart = cell.getLeft();
        final int cellEnd = cell.getRight();
        final float cellCentre = (cellStart + cellEnd) / 2f;
        listView.mGestureListener.onDown(downAt(cellCentre));
        listView.mGestureListener.onSingleTapUp(upAt(cellCentre));
        listView.mGestureListener.onUp();
    }

    private static MotionEvent upAt(final float x) {
        return MotionEvent.obtain(0, 50, MotionEvent.ACTION_UP, x, 150f, 0);
    }

    private static MotionEvent downAt(final float x) {
        return MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, 150f, 0);
    }

    private static final class IsNegative extends Condition<Integer> {
        @Override
        public boolean matches(final Integer displacement) {
            return displacement < 0;
        }
    }
}
