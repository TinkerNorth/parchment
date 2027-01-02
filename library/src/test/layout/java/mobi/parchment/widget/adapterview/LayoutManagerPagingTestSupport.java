// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManager;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManagerAttributes;
import mobi.parchment.widget.adapterview.gridview.Group;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.pageinterval.CellCountPageInterval;
import mobi.parchment.widget.adapterview.pageinterval.PageIntervalInterface;
import mobi.parchment.widget.adapterview.pageinterval.PageIntervalSelector;
import mobi.parchment.widget.adapterview.pageinterval.ViewportPageInterval;

/** Shared constants, harnesses, and factories for ViewPager paging method unit tests. */
final class LayoutManagerPagingTestSupport {

    static final int THREE_CELL_VIEWPORT = 300;
    static final int SMALL_VIEWPORT = 100;
    static final int CELL_SIZE = 100;
    static final int LARGE_CELL_SIZE = 250;
    static final int CELL_SPACING = 10;
    static final int NO_CELL_SPACING = 0;
    static final int TEN_CELLS = 10;
    static final int FOUR_CELLS = 4;
    static final int VIEWPORT_PAGING = 0;
    static final int ONE_CELL_PER_GESTURE = 1;
    static final int TWO_CELLS_PER_GESTURE = 2;
    static final int THREE_CELLS_PER_GESTURE = 3;
    static final int MORE_CELLS_THAN_THE_ADAPTER_HAS = 50;
    static final int A_NEGATIVE_INTERVAL = -2;
    static final boolean CIRCULAR = true;
    static final boolean NOT_CIRCULAR = false;
    static final boolean HORIZONTAL = false;
    static final boolean VERTICAL = true;
    static final boolean IS_A_VIEW_PAGER = true;
    static final boolean IS_NOT_A_VIEW_PAGER = false;
    static final boolean NOT_SNAP_TO_POSITION = false;
    static final boolean NOT_SELECT_ON_SNAP = false;
    static final boolean NOT_SELECT_WHILE_SCROLLING = false;
    static final boolean NO_GRAVITY_EDGE = false;
    static final boolean SCROLL_PAST_CONTENT = false;
    static final int NO_VIEWPORT_PADDING = 0;
    static final int VIEWPORT_PADDING = 20;
    static final int NO_DISTANCE = 0;
    static final int NUMBER_OF_VIEWS_PER_CELL = 2;

    static final int FIRST_CELL = 0;
    static final int SECOND_CELL = 1;
    static final int THIRD_CELL = 2;
    static final int FOURTH_CELL = 3;
    static final int LAST_OF_TEN_CELLS = TEN_CELLS - 1;
    static final int ONE_PAST_TEN_CELLS = TEN_CELLS;

    static final int A_WHOLE_VIEWPORT = THREE_CELL_VIEWPORT;
    static final int ONE_PIXEL = 1;
    static final int SPACED_CELL_STEP = CELL_SIZE + CELL_SPACING;
    static final int ROOM_FOR_TWO_SPACED_CELLS = CELL_SIZE + CELL_SPACING + CELL_SIZE;
    static final int A_PAGE_THAT_MISSES_BY_A_PIXEL = A_WHOLE_VIEWPORT - ONE_PIXEL;
    static final int NO_PAGE_ROOM = 0;
    static final int NEGATIVE_PAGE_ROOM = -100;
    static final int A_REST_PART_WAY_THROUGH_A_CELL = -50;
    static final int THE_VIEWPORT_INSIDE_THE_PADDING =
            THREE_CELL_VIEWPORT - VIEWPORT_PADDING - VIEWPORT_PADDING;
    static final int THE_DRAWABLE_LIMIT = Integer.MAX_VALUE / 2;
    static final int THE_CENTRE_SNAP_POSITION = (THREE_CELL_VIEWPORT - CELL_SIZE) / 2;
    static final int THE_END_SNAP_POSITION = THREE_CELL_VIEWPORT - CELL_SIZE;
    static final int PADDING_FIT_CELL_SIZE = THE_VIEWPORT_INSIDE_THE_PADDING / 2;
    static final int OFF_SNAP_CELL_SIZE = 110;
    static final int CELLS_THAT_FIT_FROM_AN_OFF_SNAP_ANCHOR = 2;
    static final int[] UNEQUAL_CELL_SIZES = {100, 50, 150, 100, 100, 100, 100, 100, 100, 100};
    static final int UNEQUAL_CELLS_THAT_FILL_THE_VIEWPORT = 300;
    static final long BEYOND_THE_INT_RANGE = 3000000000L;

    private LayoutManagerPagingTestSupport() {}

    static long forward(final LayoutManager<View> manager, final int viewPagerInterval) {
        final PageIntervalInterface<View> pageInterval =
                PageIntervalSelector.getPageIntervalInterface(viewPagerInterval);
        return pageInterval.getPageCellIndexForward(
                manager, A_WHOLE_VIEWPORT, FIRST_CELL, NO_DISTANCE);
    }

    static long back(final LayoutManager<View> manager, final int viewPagerInterval) {
        final PageIntervalInterface<View> pageInterval =
                PageIntervalSelector.getPageIntervalInterface(viewPagerInterval);
        return pageInterval.getPageCellIndexBack(
                manager, A_WHOLE_VIEWPORT, FOURTH_CELL, FOURTH_CELL * CELL_SIZE);
    }

    static long viewportForward(
            final LayoutManager<View> manager,
            final int maximumPageSize,
            final int anchorIndex,
            final int anchorStart) {
        final ViewportPageInterval<View> pageInterval = new ViewportPageInterval<View>();
        return pageInterval.getPageCellIndexForward(
                manager, maximumPageSize, anchorIndex, anchorStart);
    }

    static long viewportBack(
            final LayoutManager<View> manager,
            final int maximumPageSize,
            final int anchorIndex,
            final int anchorStart) {
        final ViewportPageInterval<View> pageInterval = new ViewportPageInterval<View>();
        return pageInterval.getPageCellIndexBack(
                manager, maximumPageSize, anchorIndex, anchorStart);
    }

    static long forwardByCellCount(final int viewPagerInterval, final int anchorIndex) {
        final CellCountPageInterval<View> pageInterval =
                new CellCountPageInterval<View>(viewPagerInterval);
        return pageInterval.getPageCellIndexForward(null, NO_PAGE_ROOM, anchorIndex, NO_DISTANCE);
    }

    static long backByCellCount(final int viewPagerInterval, final int anchorIndex) {
        final CellCountPageInterval<View> pageInterval =
                new CellCountPageInterval<View>(viewPagerInterval);
        return pageInterval.getPageCellIndexBack(null, NO_PAGE_ROOM, anchorIndex, NO_DISTANCE);
    }

    static int intervalAfterAttributeParsing(final int viewPagerInterval) {
        final LayoutManagerAttributes attributes =
                new LayoutManagerAttributes(
                        NOT_CIRCULAR,
                        NOT_SNAP_TO_POSITION,
                        IS_A_VIEW_PAGER,
                        viewPagerInterval,
                        SnapPosition.start,
                        SCROLL_PAST_CONTENT,
                        NO_CELL_SPACING,
                        NOT_SELECT_ON_SNAP,
                        NOT_SELECT_WHILE_SCROLLING,
                        HORIZONTAL);
        return attributes.getViewPagerInterval();
    }

    static PagingHarness equalCellHarness() {
        return new PagingHarness(
                THREE_CELL_VIEWPORT,
                equalSizes(CELL_SIZE, TEN_CELLS),
                NO_CELL_SPACING,
                VIEWPORT_PAGING,
                NOT_CIRCULAR,
                SnapPosition.start);
    }

    static LayoutManager<View> equalCellManager() {
        return equalCellHarness().manager();
    }

    static LayoutManager<View> intervalManager(final int viewPagerInterval) {
        return new PagingHarness(
                        THREE_CELL_VIEWPORT,
                        equalSizes(CELL_SIZE, TEN_CELLS),
                        NO_CELL_SPACING,
                        viewPagerInterval,
                        NOT_CIRCULAR,
                        SnapPosition.start)
                .manager();
    }

    static LayoutManager<View> spacedCellManager() {
        return new PagingHarness(
                        THREE_CELL_VIEWPORT,
                        equalSizes(CELL_SIZE, TEN_CELLS),
                        CELL_SPACING,
                        VIEWPORT_PAGING,
                        NOT_CIRCULAR,
                        SnapPosition.start)
                .manager();
    }

    static LayoutManager<View> unequalCellManager() {
        return new PagingHarness(
                        THREE_CELL_VIEWPORT,
                        UNEQUAL_CELL_SIZES,
                        NO_CELL_SPACING,
                        VIEWPORT_PAGING,
                        NOT_CIRCULAR,
                        SnapPosition.start)
                .manager();
    }

    static LayoutManager<View> singleCellManager() {
        return new PagingHarness(
                        THREE_CELL_VIEWPORT,
                        new int[] {CELL_SIZE},
                        NO_CELL_SPACING,
                        VIEWPORT_PAGING,
                        NOT_CIRCULAR,
                        SnapPosition.start)
                .manager();
    }

    static LayoutManager<View> largeCellManager() {
        return new PagingHarness(
                        SMALL_VIEWPORT,
                        equalSizes(LARGE_CELL_SIZE, TEN_CELLS),
                        NO_CELL_SPACING,
                        VIEWPORT_PAGING,
                        NOT_CIRCULAR,
                        SnapPosition.start)
                .manager();
    }

    static LayoutManager<View> circularEqualCellManager() {
        return new PagingHarness(
                        THREE_CELL_VIEWPORT,
                        equalSizes(CELL_SIZE, TEN_CELLS),
                        NO_CELL_SPACING,
                        VIEWPORT_PAGING,
                        CIRCULAR,
                        SnapPosition.start)
                .manager();
    }

    static LayoutManager<View> circularSpacedCellManager() {
        return new PagingHarness(
                        THREE_CELL_VIEWPORT,
                        equalSizes(CELL_SIZE, TEN_CELLS),
                        CELL_SPACING,
                        VIEWPORT_PAGING,
                        CIRCULAR,
                        SnapPosition.start)
                .manager();
    }

    static LayoutManager<View> paddedCellsThatFillInsideThePaddingManager() {
        return new PagingHarness(
                        THREE_CELL_VIEWPORT,
                        equalSizes(PADDING_FIT_CELL_SIZE, TEN_CELLS),
                        NO_CELL_SPACING,
                        VIEWPORT_PAGING,
                        NOT_CIRCULAR,
                        SnapPosition.start,
                        VIEWPORT_PADDING,
                        HORIZONTAL,
                        IS_A_VIEW_PAGER)
                .manager();
    }

    static PagingHarness offSnapCellHarness() {
        return new PagingHarness(
                THREE_CELL_VIEWPORT,
                equalSizes(OFF_SNAP_CELL_SIZE, TEN_CELLS),
                NO_CELL_SPACING,
                VIEWPORT_PAGING,
                NOT_CIRCULAR,
                SnapPosition.start);
    }

    static LayoutManager<View> circularFourCellManager() {
        return new PagingHarness(
                        THREE_CELL_VIEWPORT,
                        equalSizes(CELL_SIZE, FOUR_CELLS),
                        NO_CELL_SPACING,
                        VIEWPORT_PAGING,
                        CIRCULAR,
                        SnapPosition.start)
                .manager();
    }

    static LayoutManager<View> verticalEqualCellManager() {
        return new PagingHarness(
                        THREE_CELL_VIEWPORT,
                        equalSizes(CELL_SIZE, TEN_CELLS),
                        NO_CELL_SPACING,
                        VIEWPORT_PAGING,
                        NOT_CIRCULAR,
                        SnapPosition.start,
                        NO_VIEWPORT_PADDING,
                        VERTICAL,
                        IS_A_VIEW_PAGER)
                .manager();
    }

    static LayoutManager<View> paddedManager() {
        return new PagingHarness(
                        THREE_CELL_VIEWPORT,
                        equalSizes(CELL_SIZE, TEN_CELLS),
                        NO_CELL_SPACING,
                        VIEWPORT_PAGING,
                        NOT_CIRCULAR,
                        SnapPosition.start,
                        VIEWPORT_PADDING,
                        HORIZONTAL,
                        IS_A_VIEW_PAGER)
                .manager();
    }

    static LayoutManager<View> notAViewPagerManager() {
        return new PagingHarness(
                        THREE_CELL_VIEWPORT,
                        equalSizes(CELL_SIZE, TEN_CELLS),
                        NO_CELL_SPACING,
                        VIEWPORT_PAGING,
                        NOT_CIRCULAR,
                        SnapPosition.start,
                        NO_VIEWPORT_PADDING,
                        HORIZONTAL,
                        IS_NOT_A_VIEW_PAGER)
                .manager();
    }

    static LayoutManager<View> paddingLargerThanTheViewportManager() {
        return new PagingHarness(
                        SMALL_VIEWPORT,
                        equalSizes(CELL_SIZE, TEN_CELLS),
                        NO_CELL_SPACING,
                        VIEWPORT_PAGING,
                        NOT_CIRCULAR,
                        SnapPosition.start,
                        SMALL_VIEWPORT,
                        HORIZONTAL,
                        IS_A_VIEW_PAGER)
                .manager();
    }

    static PagingHarness endSnapHarness() {
        return new PagingHarness(
                THREE_CELL_VIEWPORT,
                equalSizes(CELL_SIZE, TEN_CELLS),
                NO_CELL_SPACING,
                VIEWPORT_PAGING,
                NOT_CIRCULAR,
                SnapPosition.end);
    }

    static PagingHarness centreSnapHarness() {
        return new PagingHarness(
                THREE_CELL_VIEWPORT,
                equalSizes(CELL_SIZE, TEN_CELLS),
                NO_CELL_SPACING,
                VIEWPORT_PAGING,
                NOT_CIRCULAR,
                SnapPosition.center);
    }

    static LayoutManager<Group> groupManager() {
        final Context context = ApplicationProvider.getApplicationContext();
        final PagingViewGroup gridViewGroup = new PagingViewGroup(context);
        final AdapterViewManager gridAdapterViewManager = new AdapterViewManager();
        final GridLayoutManagerAttributes gridAttributes =
                new GridLayoutManagerAttributes(
                        NUMBER_OF_VIEWS_PER_CELL,
                        NOT_CIRCULAR,
                        NOT_SNAP_TO_POSITION,
                        IS_A_VIEW_PAGER,
                        VIEWPORT_PAGING,
                        SnapPosition.start,
                        SCROLL_PAST_CONTENT,
                        NO_CELL_SPACING,
                        NOT_SELECT_ON_SNAP,
                        NOT_SELECT_WHILE_SCROLLING,
                        HORIZONTAL,
                        NO_GRAVITY_EDGE,
                        NO_GRAVITY_EDGE,
                        NO_GRAVITY_EDGE,
                        NO_GRAVITY_EDGE);
        return new GridLayoutManager(gridViewGroup, null, gridAdapterViewManager, gridAttributes);
    }

    private static int[] equalSizes(final int cellSize, final int cellCount) {
        final int[] sizes = new int[cellCount];
        for (int index = 0; index < cellCount; index++) {
            sizes[index] = cellSize;
        }
        return sizes;
    }

    static final class PagingHarness {
        private final PagingViewGroup mHarnessViewGroup;
        private final LayoutManager<View> mHarnessLayoutManager;
        private final Animation mHarnessAnimation = new Animation();
        private final int mHarnessViewportSize;

        PagingHarness(
                final int viewportSize,
                final int[] cellSizes,
                final int cellSpacing,
                final int viewPagerInterval,
                final boolean isCircularScroll,
                final SnapPosition snapPosition) {
            this(
                    viewportSize,
                    cellSizes,
                    cellSpacing,
                    viewPagerInterval,
                    isCircularScroll,
                    snapPosition,
                    NO_VIEWPORT_PADDING,
                    HORIZONTAL,
                    IS_A_VIEW_PAGER);
        }

        PagingHarness(
                final int viewportSize,
                final int[] cellSizes,
                final int cellSpacing,
                final int viewPagerInterval,
                final boolean isCircularScroll,
                final SnapPosition snapPosition,
                final int viewportPadding,
                final boolean isVertical,
                final boolean isViewPager) {
            mHarnessViewportSize = viewportSize;
            mHarnessViewGroup = new PagingViewGroup(ApplicationProvider.getApplicationContext());
            final AdapterViewManager harnessAdapterViewManager = new AdapterViewManager();
            final LayoutManagerAttributes harnessAttributes =
                    new LayoutManagerAttributes(
                            isCircularScroll,
                            NOT_SNAP_TO_POSITION,
                            isViewPager,
                            viewPagerInterval,
                            snapPosition,
                            SCROLL_PAST_CONTENT,
                            cellSpacing,
                            NOT_SELECT_ON_SNAP,
                            NOT_SELECT_WHILE_SCROLLING,
                            isVertical);
            mHarnessLayoutManager =
                    new ListLayoutManager(
                            mHarnessViewGroup, null, harnessAdapterViewManager, harnessAttributes);
            harnessAdapterViewManager.setAdapter(new SizedCellAdapter(cellSizes));

            mHarnessViewGroup.setPadding(
                    viewportPadding, viewportPadding, viewportPadding, viewportPadding);
            ParchmentViewTestFixtures.layoutExactly(mHarnessViewGroup, viewportSize, viewportSize);

            layout();
            mHarnessAnimation.newAnimation();
            layout();
        }

        private void layout() {
            mHarnessLayoutManager.layout(
                    mHarnessViewGroup,
                    mHarnessAnimation,
                    0,
                    0,
                    mHarnessViewportSize,
                    mHarnessViewportSize);
        }

        LayoutManager<View> manager() {
            return mHarnessLayoutManager;
        }

        View cell(final int cellIndex) {
            return mHarnessLayoutManager.mCells.get(cellIndex);
        }

        void dragBy(final int displacement) {
            mHarnessAnimation.setDisplacement(displacement);
            layout();
        }
    }

    private static final class PagingViewGroup extends LinearLayout implements AdapterViewHandler {
        private final List<View> mChildren = new ArrayList<View>();

        private PagingViewGroup(final Context context) {
            super(context);
        }

        @Override
        public boolean addViewInAdapterView(
                final View view, final int index, final ViewGroup.LayoutParams layoutParams) {
            mChildren.add(index, view);
            return true;
        }

        @Override
        public void removeViewInAdapterView(final View view) {
            mChildren.remove(view);
        }
    }

    private static final class SizedCellAdapter extends BaseAdapter {
        private final int[] mAdapterCellSizes;

        private SizedCellAdapter(final int[] cellSizes) {
            mAdapterCellSizes = cellSizes;
        }

        @Override
        public int getCount() {
            return mAdapterCellSizes.length;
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
            final int cellSize = mAdapterCellSizes[position];
            final FrameLayout view = new FrameLayout(ApplicationProvider.getApplicationContext());
            view.setTag(position);
            view.setLayoutParams(new ViewGroup.LayoutParams(cellSize, cellSize));
            return view;
        }
    }
}
