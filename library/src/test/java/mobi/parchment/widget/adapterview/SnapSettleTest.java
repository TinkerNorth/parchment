// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.gridview.Group;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class SnapSettleTest extends SnapSettleTestSupport {

    @Test
    public void onScreenPatternFlingContinuesToFollowTheNaturalSpline() {
        final SettleGridPatternView view =
                gridPatternView(
                        R.layout.settle_grid_pattern_on_screen, MANY_GROUPS_ADAPTER_SIZE, true);
        final ScrollAnimator flight = new ScrollAnimator(mActivity, true);
        flight.flingBy(0, FLING_VELOCITY);
        final ScrollAnimator snap = new ScrollAnimator(mActivity, true);
        snap.snapTo(flight.getFinalOffset());
        assertThat(snap.getDuration()).isLessThan(flight.getDuration());

        final ChildTouchGestureListener gesture = view.getGestureListener();
        gesture.onDown(down());
        gesture.onFling(down(), moveBy(DRAG_DISTANCE), 0, FLING_VELOCITY);
        gesture.onUp();
        ShadowSystemClock.advanceBy(Duration.ofMillis(snap.getDuration()));
        flight.computeScrollOffset();
        layOutAtRest(view);
        assertThat(gesture.getState()).isEqualTo(AdapterAnimator.State.flinging);
        assertThat(view.getLayoutManager().getFrameDisplacement())
                .isEqualTo(flight.getCurrrentOffset());

        ShadowSystemClock.advanceBy(Duration.ofMillis(flight.getDuration() - snap.getDuration()));
        layOutAtRest(view);
        assertSettled(view);
    }

    @Test
    public void flingingAcrossAlternatingGroupExtentsSettlesOnTheMeasuredGroup() {
        final SettleGridPatternView view = nonUniformGridPatternView();

        fling(view, -1400f);

        assertSettled(view);
        assertThat(view.getLayoutManager().snapTo(view)).isZero();
        assertThat(topOfPosition(view, 5)).isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_afterADrag_settlesWithTheCellCentred() {
        final SettleGridPatternView view = centerGridPatternView(ADAPTER_SIZE);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(CENTRED_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_afterAFling_settlesWithTheCellCentred() {
        final SettleGridPatternView view = centerGridPatternView(ADAPTER_SIZE);

        fling(view, FLING_VELOCITY);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(CENTRED_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_afterTappingACell_settlesWithThatCellCentred() {
        final SettleGridPatternView view = centerGridPatternView(ADAPTER_SIZE);
        final View firstViewOfTheSecondCell = view.getChildAt(FIRST_VIEW_OF_SECOND_CELL);

        tap(view, firstViewOfTheSecondCell);

        assertSettled(view);
        assertThat(firstViewOfTheSecondCell.getTop()).isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_onceTheCellIsCentred_asksForNoFurtherMovement() {
        final SettleGridPatternView view = centerGridPatternView(ADAPTER_SIZE);

        drag(view);

        assertThat(view.getLayoutManager().snapTo(view)).isEqualTo(0);
    }

    @Test
    public void gridPatternEndSnap_onceTheCellIsAtTheEnd_asksForNoFurtherMovement() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_end, ADAPTER_SIZE, true);

        drag(view);

        assertThat(view.getLayoutManager().snapTo(view)).isEqualTo(0);
    }

    @Test
    public void gridPatternCenterSnap_withContentShorterThanTheViewport_centresTheOnlyCell() {
        final SettleGridPatternView view = centerGridPatternView(SHORT_ADAPTER_SIZE);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).containsExactly(CENTRED_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_withPadding_centresTheCellInsideThePadding() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_padded, ADAPTER_SIZE, true);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(PADDED_CENTRED_CELL_START);
        assertThat(view.getChildAt(0).getLeft()).isEqualTo(PADDED_CELL_BREADTH_START);
    }

    @Test
    public void gridPatternCenterSnap_withCircularScroll_settlesWithTheCellOnScreen() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_circular, ADAPTER_SIZE, true);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(ON_SCREEN_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_scrollingHorizontally_settlesWithTheCellCentred() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_horizontal, ADAPTER_SIZE, false);

        drag(view);

        assertSettled(view);
        assertThat(horizontalCellStarts(view)).contains(HORIZONTAL_CENTRED_CELL_START);
    }

    @Test
    public void gridPatternStartSnap_afterADrag_settlesWithTheCellAtTheStart() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_start, ADAPTER_SIZE, true);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(STARTED_CELL_START);
    }

    @Test
    public void gridPatternEndSnap_afterADrag_settlesWithTheCellAtTheEnd() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_end, ADAPTER_SIZE, true);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(ENDED_CELL_START);
    }

    @Test
    public void gridPatternStartSnap_withPadding_settlesWithTheCellAtThePaddingEdge() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_start_padded, ADAPTER_SIZE, true);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(PADDED_STARTED_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_scrollingHorizontallyWithPadding_centresInsideThePadding() {
        final SettleGridPatternView view =
                gridPatternView(
                        R.layout.settle_grid_pattern_horizontal_padded, ADAPTER_SIZE, false);

        drag(view);

        assertSettled(view);
        assertThat(horizontalCellStarts(view)).contains(HORIZONTAL_PADDED_CENTRED_CELL_START);
    }

    @Test
    public void gridPatternOnScreenSnap_afterADrag_settlesWhereTheDragLeftIt() {
        final SettleGridPatternView view =
                gridPatternView(R.layout.settle_grid_pattern_on_screen, ADAPTER_SIZE, true);

        drag(view);

        assertSettled(view);
        assertThat(cellStarts(view)).contains(DRAGGED_CELL_START);
    }

    @Test
    public void centerSnap_cellTallerThanTheViewportByAnOddNumberOfPixels_settles() {
        final SettleListView view = tallCellListView();

        drag(view);

        assertSettled(view);
        assertThat(childTops(view)).contains(CENTRED_TALL_CELL_START);
    }

    @Test
    public void centerSnap_cellTallerThanTheViewportByAnEvenNumberOfPixels_settles() {
        final SettleListView view = evenTallCellListView();

        drag(view);

        assertSettled(view);
        assertThat(childTops(view)).contains(CENTRED_EVEN_TALL_CELL_START);
    }

    @Test
    public void gridPatternCenterSnap_afterTappingAViewThatIsNotItsCellsFirst_centresThatCell() {
        final SettleGridPatternView view = centerGridPatternView(ADAPTER_SIZE);
        // Move the second row of the second group into reach before tapping its trailing tile.
        final AbstractAdapterView<?, ?> viewport = view;
        viewport.scrollForInput(-PATTERN_ROW_SIZE);
        final View lastViewOfTheSecondCell = childOfPosition(view, LAST_VIEW_OF_SECOND_CELL);
        assertThat(lastViewOfTheSecondCell.getTop()).isLessThan(view.getHeight());
        final int startInsideItsCell = lastViewOfTheSecondCell.getTop() - cellStarts(view).get(1);

        tap(view, lastViewOfTheSecondCell);

        assertSettled(view);
        assertThat(lastViewOfTheSecondCell.getTop())
                .isEqualTo(CENTRED_CELL_START + startInsideItsCell);
    }

    @Test
    public void snapping_toAViewThatBelongsToNoDrawnCell_asksForNoMovement() {
        final SettleGridPatternView view = centerGridPatternView(ADAPTER_SIZE);
        final View viewOutsideTheAdapter = new FrameLayout(mActivity);
        final LayoutManager<?> layoutManager = view.getLayoutManager();
        final int size = layoutManager.getSizeInsidePadding(view);

        final int distance =
                layoutManager.getSnapToPixelDistanceForView(size, viewOutsideTheAdapter);

        assertThat(distance).isEqualTo(0);
    }

    @Test
    public void listCenterSnap_afterADrag_settlesWithTheCellCentred() {
        final SettleListView view = listView();

        drag(view);

        assertSettled(view);
        assertThat(childTops(view)).contains(CENTRED_LIST_CELL_START);
    }

    @Test
    public void listCenterSnap_afterAFling_settlesWithTheCellCentred() {
        final SettleListView view = listView();

        fling(view, FLING_VELOCITY);

        assertSettled(view);
        assertThat(childTops(view)).contains(CENTRED_LIST_CELL_START);
    }

    @Test
    public void listCenterSnap_draggedIntoTheEnd_holdsTheLastCellCentredUnderTheFinger() {
        final SettleListView view = listView();

        pressAndDragBy(view, DRAG_NEAR_THE_END);
        dragOnBy(view, DRAG_INTO_THE_END);
        assertThat(contentEnd(view)).isEqualTo(CENTRED_LAST_LIST_CELL_END);

        release(view);

        assertSettled(view);
        assertThat(contentEnd(view)).isEqualTo(CENTRED_LAST_LIST_CELL_END);
    }

    @Test
    public void gridCenterSnap_afterADrag_settlesWithTheTallestViewOfTheCellCentred() {
        final SettleGridView view = gridView();

        drag(view);

        assertSettled(view);
        assertThat(childTops(view)).contains(CENTRED_LIST_CELL_START);
    }

    @Test
    public void gridCenterSnap_afterAFling_settlesWithTheTallestViewOfTheCellCentred() {
        final SettleGridView view = gridView();

        fling(view, FLING_VELOCITY);

        assertSettled(view);
        assertThat(childTops(view)).contains(CENTRED_LIST_CELL_START);
    }

    private List<Integer> horizontalCellStarts(final SettleGridPatternView view) {
        final List<Integer> starts = new ArrayList<Integer>();
        for (int index = 0; index < view.getChildCount(); index++) {
            final View child = view.getChildAt(index);
            final int childBreadth = child.getBottom() - child.getTop();
            final boolean isTheCellsFirstView = childBreadth == VIEW_SIZE;
            if (isTheCellsFirstView) starts.add(child.getLeft());
        }
        return starts;
    }

    private SettleListView tallCellListView() {
        return listView(R.layout.settle_list_tall_cells, ODD_TALL_CELL_SIZE, ADAPTER_SIZE);
    }

    private SettleListView evenTallCellListView() {
        return listView(R.layout.settle_list_tall_cells, EVEN_TALL_CELL_SIZE, ADAPTER_SIZE);
    }

    public static final class SettleGridPatternView extends GridPatternView<BaseAdapter>
            implements SettleView {
        int mFrameRequests;
        ChildTouchGestureListener mGestureListener;
        LayoutManager<GridPatternGroup> mLayoutManager;

        public SettleGridPatternView(final Context context, final AttributeSet attributeSet) {
            super(context, attributeSet);
        }

        @Override
        public void reset() {
            mFrameRequests = 0;
        }

        @Override
        public int getFrameRequests() {
            return mFrameRequests;
        }

        @Override
        public ChildTouchGestureListener getGestureListener() {
            return mGestureListener;
        }

        @Override
        public LayoutManager<?> getLayoutManager() {
            return mLayoutManager;
        }

        @Override
        protected AdapterViewInitializer<GridPatternGroup> createAdapterViewInitializer(
                final Context context,
                final boolean isViewPager,
                final AdapterViewManager adapterViewManager,
                final LayoutManager<GridPatternGroup> layoutManager,
                final boolean isVerticalScroll,
                final Drawable divider,
                final int dividerSize) {
            final AdapterViewInitializer<GridPatternGroup> initializer =
                    super.createAdapterViewInitializer(
                            context,
                            isViewPager,
                            adapterViewManager,
                            layoutManager,
                            isVerticalScroll,
                            divider,
                            dividerSize);
            mGestureListener = initializer.getChildTouchListener();
            mLayoutManager = initializer.getLayoutManager();
            return initializer;
        }

        @Override
        public void requestAnimationFrame() {
            mFrameRequests++;
            if (mFrameRequests > FRAME_BUDGET) return;
            super.requestAnimationFrame();
        }
    }

    public static final class SettleListView extends ListView<BaseAdapter> implements SettleView {
        int mFrameRequests;
        ChildTouchGestureListener mGestureListener;
        LayoutManager<View> mLayoutManager;

        public SettleListView(final Context context, final AttributeSet attributeSet) {
            super(context, attributeSet);
        }

        @Override
        public void reset() {
            mFrameRequests = 0;
        }

        @Override
        public int getFrameRequests() {
            return mFrameRequests;
        }

        @Override
        public ChildTouchGestureListener getGestureListener() {
            return mGestureListener;
        }

        @Override
        public LayoutManager<?> getLayoutManager() {
            return mLayoutManager;
        }

        @Override
        protected AdapterViewInitializer<View> createAdapterViewInitializer(
                final Context context,
                final boolean isViewPager,
                final AdapterViewManager adapterViewManager,
                final LayoutManager<View> layoutManager,
                final boolean isVerticalScroll,
                final Drawable divider,
                final int dividerSize) {
            final AdapterViewInitializer<View> initializer =
                    super.createAdapterViewInitializer(
                            context,
                            isViewPager,
                            adapterViewManager,
                            layoutManager,
                            isVerticalScroll,
                            divider,
                            dividerSize);
            mGestureListener = initializer.getChildTouchListener();
            mLayoutManager = initializer.getLayoutManager();
            return initializer;
        }

        @Override
        public void requestAnimationFrame() {
            mFrameRequests++;
            if (mFrameRequests > FRAME_BUDGET) return;
            super.requestAnimationFrame();
        }
    }

    public static final class SettleGridView extends GridView<BaseAdapter> implements SettleView {
        int mFrameRequests;
        ChildTouchGestureListener mGestureListener;
        LayoutManager<Group> mLayoutManager;

        public SettleGridView(final Context context, final AttributeSet attributeSet) {
            super(context, attributeSet);
        }

        @Override
        public void reset() {
            mFrameRequests = 0;
        }

        @Override
        public int getFrameRequests() {
            return mFrameRequests;
        }

        @Override
        public ChildTouchGestureListener getGestureListener() {
            return mGestureListener;
        }

        @Override
        public LayoutManager<?> getLayoutManager() {
            return mLayoutManager;
        }

        @Override
        protected AdapterViewInitializer<Group> createAdapterViewInitializer(
                final Context context,
                final boolean isViewPager,
                final AdapterViewManager adapterViewManager,
                final LayoutManager<Group> layoutManager,
                final boolean isVerticalScroll,
                final Drawable divider,
                final int dividerSize) {
            final AdapterViewInitializer<Group> initializer =
                    super.createAdapterViewInitializer(
                            context,
                            isViewPager,
                            adapterViewManager,
                            layoutManager,
                            isVerticalScroll,
                            divider,
                            dividerSize);
            mGestureListener = initializer.getChildTouchListener();
            mLayoutManager = initializer.getLayoutManager();
            return initializer;
        }

        @Override
        public void requestAnimationFrame() {
            mFrameRequests++;
            if (mFrameRequests > FRAME_BUDGET) return;
            super.requestAnimationFrame();
        }
    }
}
