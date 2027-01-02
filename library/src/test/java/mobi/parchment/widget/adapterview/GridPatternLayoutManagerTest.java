// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManagerAttributes;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class GridPatternLayoutManagerTest {

    public static final int VIEW_GROUP_SIZE = 300;
    public static final int VIEW_SIZE = 145;
    public static final int CELL_SPACING = 10;
    private static final int ONE_GROUP_PER_GESTURE = 1;
    private static final int VIEWPORT_PAGING = 0;
    private static final int THREE_GROUPS = 3;
    private static final int FIRST_ITEM = 0;
    private static final int FIRST_ITEM_OF_THE_FOURTH_GROUP = 5;
    private static final int TALL_VIEW_GROUP_SIZE = 500;
    private static final int GROUP_SPAN = VIEW_SIZE + CELL_SPACING;
    private static final int THIRD_GROUP_POSITION = 3;
    private static final int ONE_UNIT_TALL = 1;
    private static final int TWO_UNITS_TALL = 2;
    private static final int SECOND_GROUP_POSITION = 2;
    private static final int PAGER_ADAPTER_SIZE = 9;
    private static final int NOT_DRAWN = Integer.MIN_VALUE;
    final MyViewGroup mViewGroup = new MyViewGroup(ApplicationProvider.getApplicationContext());
    final AdapterViewManager adapterViewManager = new AdapterViewManager();
    TestAdapter mTestAdapter;
    GridPatternLayoutManagerAttributes attributes;
    GridPatternLayoutManager listLayoutManager;

    @Before
    public void setup() {
        attributes =
                new GridPatternLayoutManagerAttributes(
                        false,
                        true,
                        false,
                        0,
                        SnapPosition.onScreen,
                        false,
                        CELL_SPACING,
                        true,
                        true,
                        true,
                        1f);
        listLayoutManager =
                new GridPatternLayoutManager(mViewGroup, null, adapterViewManager, attributes);
        mTestAdapter = new TestAdapter(VIEW_SIZE);
        adapterViewManager.setAdapter(mTestAdapter);
        doFirstLayout(VIEW_GROUP_SIZE);

        {
            final List<GridPatternItemDefinition> gridPatternItemDefinitions =
                    new ArrayList<GridPatternItemDefinition>();
            gridPatternItemDefinitions.add(new GridPatternItemDefinition(0, 0, 1, 1));
            gridPatternItemDefinitions.add(new GridPatternItemDefinition(0, 1, 1, 1));
            final GridPatternGroupDefinition gridPatternGroupDefinition =
                    new GridPatternGroupDefinition(true, gridPatternItemDefinitions);
            listLayoutManager.addGridPatternGroupDefinition(gridPatternGroupDefinition);
        }
        {
            final List<GridPatternItemDefinition> gridPatternItemDefinitions =
                    new ArrayList<GridPatternItemDefinition>();
            gridPatternItemDefinitions.add(new GridPatternItemDefinition(0, 0, 1, 2));
            final GridPatternGroupDefinition gridPatternGroupDefinition =
                    new GridPatternGroupDefinition(true, gridPatternItemDefinitions);
            listLayoutManager.addGridPatternGroupDefinition(gridPatternGroupDefinition);
        }
    }

    @Test
    public void changingADistantTileDuringAScrollRestoresTheMissingTileAtRest() {
        expectSettledTiles(30, 1800, 1);
    }

    @Test
    public void aSecondEditDuringTheReturnTripStillRestoresTheSameTwoTiles() {
        expectSettledTiles(34, -2100, 2);
    }

    private void expectSettledTiles(final int start, final int distance, final int edits) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ChangingRows rows = new ChangingRows(edits);
        final GridPatternView<BaseAdapter> grid = sparseGrid(rows);
        activity.setContentView(grid, new ViewGroup.LayoutParams(VIEW_GROUP_SIZE, VIEW_GROUP_SIZE));
        advanceFrames();
        grid.scrollToPosition(start);
        advanceFrames();
        assertThat(grid.sceneLayout().getViewForPosition(start).getTop()).isEqualTo(20);

        assertThat(grid.scrollByPixels(distance)).isEqualTo(distance);
        assertThat(rows.mAttempts).isEqualTo(1);
        assertThat(grid.sceneLayout().getViewForPosition(31)).isNull();
        advanceFrames();

        final View tile = grid.sceneLayout().getViewForPosition(31);
        assertThat(tile).isNotNull();
        assertThat(tile.getTag()).isEqualTo(31);
        assertThat(tile.getTop()).isEqualTo(20);
        final View next = grid.sceneLayout().getViewForPosition(32);
        assertThat(next.getTag()).isEqualTo(32);
        assertThat(next.getTop()).isEqualTo(170);
        assertThat(grid.getChildCount()).isEqualTo(2);
        assertThat(rows.mAttempts).isEqualTo(edits + 1);
        assertThat(rows.mDistantBinds).isZero();
    }

    private static void advanceFrames() {
        shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS);
    }

    private static final class ChangingRows extends IncrementalAdapter {
        private final int mEdits;
        private int mAttempts;
        private int mDistantBinds;

        ChangingRows(final int edits) {
            mEdits = edits;
        }

        @Override
        public int getCount() {
            return 50;
        }

        @Override
        public Integer getItem(final int position) {
            return position == 49 ? position + Math.min(mAttempts, mEdits) : position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final View tile = convert == null ? new View(parent.getContext()) : convert;
            tile.setTag(getItem(position));
            if (position == 49) mDistantBinds++;
            if (position == 31) {
                mAttempts++;
                if (mAttempts <= mEdits) notifyItemRangeChanged(49, 1, null);
            }
            return tile;
        }
    }

    @Test
    public void insertingBeforeTheSecondBoundTileRevealsItsNewSlotInTheGroup() {
        final InsertingRows rows = new InsertingRows(30, false, 1);
        final GridPatternView<BaseAdapter> grid = sparseGrid(rows);
        grid.scrollToPosition(30);
        layoutGrid(grid);

        assertThat(rows.mAttachedAtInsert).isEqualTo(1);
        assertThat(grid.getChildCount()).isZero();
        assertThat(grid.sceneLayout().mRequests.hasPendingReveal()).isTrue();
        layoutGrid(grid);
        assertMovedTile(grid, 31, 20);
    }

    @Test
    public void aRefreshDuringTheFirstTileBindPlacesTheOriginalItemAtItsRequestedOffset() {
        final InsertingRows rows = new InsertingRows(31, true, 1);
        final GridPatternView<BaseAdapter> grid = sparseGrid(rows);
        grid.scrollToPositionWithOffset(31, 39);
        layoutGrid(grid);

        assertThat(rows.mAttachedAtInsert).isZero();
        assertThat(grid.getChildCount()).isZero();
        assertThat(grid.sceneLayout().mRequests.hasPendingReveal()).isTrue();
        layoutGrid(grid);
        assertMovedTile(grid, 32, 59);
    }

    @Test
    public void repeatedInsertsDuringTileBindingWaitForTheNextLayout() {
        final InsertingRows rows = new InsertingRows(30, false, 3);
        final GridPatternView<BaseAdapter> grid = sparseGrid(rows);
        grid.scrollToPosition(30);
        for (int inserted = 1; inserted <= 3; inserted++) {
            layoutGrid(grid);
            assertThat(rows.mInserted).isEqualTo(inserted);
            assertThat(grid.getChildCount()).isZero();
            assertThat(grid.sceneLayout().mRequests.hasPendingReveal()).isTrue();
        }
        layoutGrid(grid);
        assertThat(grid.sceneLayout().mRequests.hasPendingReveal()).isFalse();
        final View tile = grid.sceneLayout().getViewForPosition(33);
        assertThat(tile).isNotNull();
        assertThat(tile.getTag()).isEqualTo(30);
        assertThat(tile.getTop()).isEqualTo(20);
    }

    @Test
    public void removingTheAdapterDuringASparseRevealLeavesTheViewportEmpty() {
        final GridPatternView<BaseAdapter> grid = sparseGrid(new ClearingRows(true));
        grid.scrollToPosition(30);
        layoutGrid(grid);

        assertThat(grid.getAdapter()).isNull();
        assertThat(grid.getChildCount()).isZero();
        assertThat(grid.sceneLayout().mRequests.hasPendingReveal()).isFalse();
    }

    @Test
    public void emptyingTheAdapterDuringASparseOffsetPlacementDiscardsThePendingTile() {
        final ClearingRows rows = new ClearingRows(false);
        final GridPatternView<BaseAdapter> grid = sparseGrid(rows);
        grid.scrollToPositionWithOffset(30, 39);
        layoutGrid(grid);

        assertThat(rows.getCount()).isZero();
        assertThat(grid.getChildCount()).isZero();
        assertThat(grid.sceneLayout().mRequests.hasPendingReveal()).isFalse();
    }

    @Test
    public void clearingTheDataDuringAPlainRecyclerBindLeavesNoTile() {
        assertEmptyAfterBinding(new ClearingRows(false));
    }

    @Test
    public void removingTheAdapterDuringAPlainRecyclerBindLeavesNoTile() {
        assertEmptyAfterBinding(new RemovingRows(listLayoutManager));
    }

    private void assertEmptyAfterBinding(final TestAdapter rows) {
        adapterViewManager.setAdapter(rows);
        final LayoutManager<?> layout = listLayoutManager;
        layout.mRequests.requestReveal(30, null);
        doLayout();

        assertThat(adapterViewManager.getAdapterCount()).isZero();
        assertThat(mViewGroup.mViews).isEmpty();
        assertThat(layout.mRequests.hasPendingReveal()).isFalse();
        assertThat(listLayoutManager.getDrawnCellCount()).isZero();
        doLayout();
        assertThat(mViewGroup.mViews).isEmpty();
    }

    private static final class RemovingRows extends TestAdapter {
        private final GridPatternLayoutManager mManager;

        RemovingRows(final GridPatternLayoutManager manager) {
            super(VIEW_SIZE);
            mManager = manager;
            setAdapterSize(50);
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final View tile = super.getView(position, convert, parent);
            if (position == 30) mManager.replaceAdapter(null);
            return tile;
        }
    }

    private static final class ClearingRows extends TestAdapter {
        private final boolean mRemoveAdapter;

        ClearingRows(final boolean removeAdapter) {
            super(VIEW_SIZE);
            mRemoveAdapter = removeAdapter;
            setAdapterSize(50);
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final View tile = super.getView(position, convert, parent);
            if (position == 30) {
                if (mRemoveAdapter) ((GridPatternView<?>) parent).setAdapter(null);
                else setAdapterSize(0);
            }
            return tile;
        }
    }

    private static GridPatternView<BaseAdapter> sparseGrid(final BaseAdapter rows) {
        final Context context = ApplicationProvider.getApplicationContext();
        final GridPatternView<BaseAdapter> grid = new GridPatternView<>(context);
        grid.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 2),
                        new GridPatternItemDefinition(12, 1, 1, 1)));
        grid.setPadding(0, 20, 0, 30);
        grid.setAdapter(rows);
        layoutGrid(grid);
        return grid;
    }

    private static void layoutGrid(final View grid) {
        final int spec =
                View.MeasureSpec.makeMeasureSpec(VIEW_GROUP_SIZE, View.MeasureSpec.EXACTLY);
        grid.forceLayout();
        grid.measure(spec, spec);
        grid.layout(0, 0, VIEW_GROUP_SIZE, VIEW_GROUP_SIZE);
    }

    private static void assertMovedTile(
            final GridPatternView<BaseAdapter> grid, final int position, final int top) {
        final View tile = grid.sceneLayout().getViewForPosition(position);
        assertThat(tile).isNotNull();
        assertThat(tile.getTag()).isEqualTo(position - 1);
        assertThat(tile.getTop()).isEqualTo(top);
        assertThat(grid.getSelectedItemPosition()).isEqualTo(LayoutManager.INVALID_POSITION);
    }

    private static final class InsertingRows extends IncrementalAdapter {
        private final int mTarget;
        private final boolean mRefresh;
        private final int mInsertLimit;
        private int mInserted;
        private int mAttachedAtInsert = -1;

        InsertingRows(final int target, final boolean refresh, final int insertLimit) {
            mInsertLimit = insertLimit;
            mTarget = target;
            mRefresh = refresh;
        }

        @Override
        public int getCount() {
            return 50 + mInserted;
        }

        @Override
        public Integer getItem(final int position) {
            return position - mInserted;
        }

        @Override
        public long getItemId(final int position) {
            return getItem(position);
        }

        @Override
        public boolean hasStableIds() {
            return mRefresh;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final View tile = convert == null ? new View(parent.getContext()) : convert;
            tile.setTag(getItem(position));
            if (position == mTarget + mInserted && mInserted < mInsertLimit) {
                mAttachedAtInsert = parent.getChildCount();
                mInserted++;
                if (mRefresh) notifyDataSetChanged();
                else notifyItemRangeInserted(0, 1);
            }
            return tile;
        }
    }

    @Test
    public void movingTowardLaterItemsAfterSelectingOnAnEmptyAdapterReportsNoDisplacement() {
        mTestAdapter.setAdapterSize(0);
        listLayoutManager.setSelected(FIRST_ITEM, mViewGroup);
        doLayout();
        final Animation drag = new Animation();
        drag.setDisplacement(-CELL_SPACING);

        doLayout(drag);

        assertThat(listLayoutManager.getFrameDisplacement()).isZero();
        assertThat(listLayoutManager.getDrawnCellCount()).isZero();
    }

    @Test
    public void movingBackTowardTheFirstItemOfAnEmptyAdapterKeepsItsSurfaceEmpty() {
        mTestAdapter.setAdapterSize(0);
        listLayoutManager.setSelected(FIRST_ITEM, mViewGroup);
        doLayout();
        final Animation drag = new Animation();
        drag.setDisplacement(CELL_SPACING);

        doLayout(drag);

        assertThat(listLayoutManager.getFrameDisplacement()).isZero();
        assertThat(listLayoutManager.getDrawnCellCount()).isZero();
        assertThat(mViewGroup.mViews).isEmpty();
    }

    @Test
    public void initialMeasureTest() {
        mTestAdapter.setAdapterSize(3);
        doLayout();

        final View firstView = mViewGroup.mViews.get(0);
        final View secondView = mViewGroup.mViews.get(1);
        final View thirdView = mViewGroup.mViews.get(2);

        assertThat(firstView.getWidth()).isLessThanOrEqualTo(145);
        assertThat(secondView.getWidth()).isLessThanOrEqualTo(145);
        assertThat(thirdView.getWidth()).isLessThanOrEqualTo(300);

        assertThat(firstView.getHeight()).isLessThanOrEqualTo(145);
        assertThat(secondView.getHeight()).isLessThanOrEqualTo(145);
        assertThat(thirdView.getHeight()).isLessThanOrEqualTo(300);
    }

    @Test
    public void initialLayoutTest() {
        mTestAdapter.setAdapterSize(3);
        final Animation animation = new Animation();
        animation.newAnimation();
        doLayout(animation);

        View firstView = mViewGroup.mViews.get(0);
        View secondView = mViewGroup.mViews.get(1);
        View thirdView = mViewGroup.mViews.get(2);

        assertThat(firstView.getTop()).isEqualTo(0);
        assertThat(secondView.getTop()).isEqualTo(00);
        assertThat(thirdView.getTop()).isEqualTo(155);

        assertThat(firstView.getLeft()).isEqualTo(0);
        assertThat(secondView.getLeft()).isEqualTo(155);
        assertThat(thirdView.getLeft()).isEqualTo(0);
    }

    @Test
    public void initialScrollTest() {
        mTestAdapter.setAdapterSize(3);

        final Animation animation = new Animation();
        animation.newAnimation();
        doLayout(animation);

        int displacement = -10;
        animation.newAnimation();
        animation.setDisplacement(displacement);
        doLayout(animation);

        View firstView = mViewGroup.mViews.get(0);
        View secondView = mViewGroup.mViews.get(1);
        View thirdView = mViewGroup.mViews.get(2);

        assertThat(firstView.getTop()).isEqualTo(0);
        assertThat(secondView.getTop()).isEqualTo(0);
        assertThat(thirdView.getTop()).isEqualTo(155);
    }

    @Test
    public void layoutNonFullSectionsWithRepetition() {
        mTestAdapter.setAdapterSize(1);

        final Animation animation = new Animation();
        animation.newAnimation();
        doLayout(animation);

        int displacement = -150;
        animation.newAnimation();
        animation.setDisplacement(displacement);
        doLayout(animation);

        animation.newAnimation();
        animation.setDisplacement(-displacement);
        doLayout(animation);
    }

    @Test
    public void scrollOneItemOffOfTop() {
        mTestAdapter.setAdapterSize(1);

        final Animation animation = new Animation();
        animation.newAnimation();
        doLayout(animation);

        int displacement = -10;
        animation.newAnimation();
        animation.setDisplacement(displacement);
        doLayout(animation);

        View firstView = mViewGroup.mViews.get(0);

        assertThat(firstView.getTop()).isEqualTo(78);
    }

    @Test
    public void scrollOneItemOffOfBottom() {
        mTestAdapter.setAdapterSize(1);

        final Animation animation = new Animation();
        animation.newAnimation();
        doLayout(animation);

        int displacement = 320;
        animation.newAnimation();
        animation.setDisplacement(displacement);
        doLayout(animation);

        View firstView = mViewGroup.mViews.get(0);

        assertThat(firstView.getTop()).isIn(77, 78);
    }

    @Test
    public void scrollTwoItemsOffOfTop() {
        mTestAdapter.setAdapterSize(2);

        final Animation animation = new Animation();
        animation.newAnimation();
        doLayout(animation);

        View firstView = mViewGroup.mViews.get(0);

        assertThat(firstView.getTop()).isEqualTo(78);

        int displacement = -10;
        animation.newAnimation();
        animation.setDisplacement(displacement);
        doLayout(animation);

        firstView = mViewGroup.mViews.get(0);

        assertThat(firstView.getTop()).isEqualTo(78);
    }

    @Test
    public void scrollTwoItemsOffOfBottom() {
        mTestAdapter.setAdapterSize(2);

        final Animation animation = new Animation();
        animation.newAnimation();
        doLayout(animation);

        int displacement = 320;
        animation.newAnimation();
        animation.setDisplacement(displacement);
        doLayout(animation);

        View firstView = mViewGroup.mViews.get(0);

        assertThat(firstView.getTop()).isIn(77, 78);
    }

    @Test
    public void gridRepetitionTest() {
        mTestAdapter.setAdapterSize(8);

        final Animation animation = new Animation();
        animation.newAnimation();
        animation.setDisplacement(-20);
        doLayout(animation);

        View fourthView = mViewGroup.mViews.get(3);
        View fifthView = mViewGroup.mViews.get(4);

        assertThat(fourthView.getTop()).isEqualTo(290);
        assertThat(fifthView.getTop()).isEqualTo(290);

        assertThat(fourthView.getLeft()).isEqualTo(0);
        assertThat(fifthView.getLeft()).isEqualTo(155);
    }

    @Test
    public void scrollItemOffScreen() {
        mTestAdapter.setAdapterSize(8);

        final Animation animation = new Animation();
        animation.newAnimation();
        doLayout(animation);

        int displacement = -160;
        animation.newAnimation();
        animation.setDisplacement(displacement);
        doLayout(animation);

        View firstView = mViewGroup.mViews.get(0);
        View secondView = mViewGroup.mViews.get(1);

        assertThat(firstView.getLeft()).isEqualTo(0);
        assertThat(firstView.getRight()).isEqualTo(300);
        assertThat(firstView.getTop()).isEqualTo(-5);
        assertThat(firstView.getBottom()).isEqualTo(140);
        assertThat(secondView.getLeft()).isEqualTo(0);
        assertThat(secondView.getRight()).isEqualTo(145);
        assertThat(secondView.getTop()).isEqualTo(150);
        assertThat(secondView.getBottom()).isEqualTo(295);

        displacement = -displacement;
        animation.newAnimation();
        animation.setDisplacement(displacement);
        doLayout(animation);

        assertThat(mViewGroup.mViews.size()).isEqualTo(3);

        firstView = mViewGroup.mViews.get(0);
        secondView = mViewGroup.mViews.get(1);
        View thirdView = mViewGroup.mViews.get(2);
        assertThat(firstView.getLeft()).isEqualTo(0);
        assertThat(firstView.getRight()).isEqualTo(145);
        assertThat(firstView.getTop()).isEqualTo(0);
        assertThat(firstView.getBottom()).isEqualTo(145);

        assertThat(secondView.getLeft()).isEqualTo(155);
        assertThat(secondView.getRight()).isEqualTo(300);
        assertThat(secondView.getTop()).isEqualTo(0);
        assertThat(secondView.getBottom()).isEqualTo(145);

        assertThat(thirdView.getLeft()).isEqualTo(0);
        assertThat(thirdView.getRight()).isEqualTo(300);
        assertThat(thirdView.getTop()).isEqualTo(155);
        assertThat(thirdView.getBottom()).isEqualTo(300);
    }

    @Test
    public void viewPagerGesture_onAGridPattern_advancesOneWholePatternGroup() {
        final PatternPager pager = new PatternPager();

        final int firstGroupSpan = pager.topOf(SECOND_GROUP_POSITION) - pager.topOf(0);
        assertThat(firstGroupSpan).isGreaterThan(0);

        pager.startGesture();

        assertThat(pager.pageDistance(Move.forward)).isEqualTo(-firstGroupSpan);

        pager.page(Move.forward);

        assertThat(pager.topOf(SECOND_GROUP_POSITION)).isEqualTo(0);
    }

    @Test
    public void viewportPaging_onAGridPattern_advancesEveryWholePatternGroupThatFits() {
        final PatternPager pager = new PatternPager(VIEWPORT_PAGING, TALL_VIEW_GROUP_SIZE);

        final int groupSpan = pager.topOf(SECOND_GROUP_POSITION) - pager.topOf(FIRST_ITEM);
        assertThat(groupSpan).isEqualTo(GROUP_SPAN);

        pager.startGesture();

        assertThat(pager.pageDistance(Move.forward)).isEqualTo(-THREE_GROUPS * groupSpan);

        pager.page(Move.forward);

        assertThat(pager.topOf(FIRST_ITEM_OF_THE_FOURTH_GROUP)).isEqualTo(0);
    }

    @Test
    public void viewportPaging_onAPatternWhoseGroupsDifferInHeight_advancesBothOfTheirOwnSpans() {
        final PatternPager pager =
                new PatternPager(VIEWPORT_PAGING, TALL_VIEW_GROUP_SIZE, TWO_UNITS_TALL);

        final int firstGroupSpan = pager.topOf(SECOND_GROUP_POSITION) - pager.topOf(FIRST_ITEM);
        final int secondGroupSpan =
                pager.topOf(THIRD_GROUP_POSITION) - pager.topOf(SECOND_GROUP_POSITION);

        assertThat(secondGroupSpan).isNotEqualTo(firstGroupSpan);

        pager.startGesture();

        assertThat(pager.pageDistance(Move.forward)).isEqualTo(-(firstGroupSpan + secondGroupSpan));

        pager.page(Move.forward);

        assertThat(pager.topOf(THIRD_GROUP_POSITION)).isEqualTo(0);
    }

    private static final class PatternPager {
        private final MyViewGroup mPagerViewGroup;
        private final GridPatternLayoutManager mPagerLayoutManager;
        private final Animation mPagerAnimation = new Animation();
        private final int mViewGroupSize;

        private PatternPager() {
            this(ONE_GROUP_PER_GESTURE, VIEW_GROUP_SIZE, ONE_UNIT_TALL);
        }

        private PatternPager(final int viewPagerInterval, final int viewGroupSize) {
            this(viewPagerInterval, viewGroupSize, ONE_UNIT_TALL);
        }

        private PatternPager(
                final int viewPagerInterval, final int viewGroupSize, final int secondGroupHeight) {
            mViewGroupSize = viewGroupSize;
            mPagerViewGroup = new MyViewGroup(ApplicationProvider.getApplicationContext());
            final AdapterViewManager pagerAdapterViewManager = new AdapterViewManager();
            final GridPatternLayoutManagerAttributes pagerAttributes =
                    new GridPatternLayoutManagerAttributes(
                            false,
                            false,
                            true,
                            viewPagerInterval,
                            SnapPosition.start,
                            false,
                            CELL_SPACING,
                            false,
                            false,
                            true,
                            1f);
            mPagerLayoutManager =
                    new GridPatternLayoutManager(
                            mPagerViewGroup, null, pagerAdapterViewManager, pagerAttributes);

            final List<GridPatternItemDefinition> firstGroupItems =
                    new ArrayList<GridPatternItemDefinition>();
            firstGroupItems.add(new GridPatternItemDefinition(0, 0, 1, 1));
            firstGroupItems.add(new GridPatternItemDefinition(0, 1, 1, 1));
            mPagerLayoutManager.addGridPatternGroupDefinition(
                    new GridPatternGroupDefinition(true, firstGroupItems));

            final List<GridPatternItemDefinition> secondGroupItems =
                    new ArrayList<GridPatternItemDefinition>();
            secondGroupItems.add(new GridPatternItemDefinition(0, 0, secondGroupHeight, 2));
            mPagerLayoutManager.addGridPatternGroupDefinition(
                    new GridPatternGroupDefinition(true, secondGroupItems));

            final TestAdapter pagerAdapter = new TestAdapter(VIEW_SIZE);
            pagerAdapterViewManager.setAdapter(pagerAdapter);
            pagerAdapter.setAdapterSize(PAGER_ADAPTER_SIZE);

            final int breadthMeasureSpec =
                    View.MeasureSpec.makeMeasureSpec(VIEW_GROUP_SIZE, View.MeasureSpec.EXACTLY);
            final int sizeMeasureSpec =
                    View.MeasureSpec.makeMeasureSpec(mViewGroupSize, View.MeasureSpec.EXACTLY);
            mPagerViewGroup.measure(breadthMeasureSpec, sizeMeasureSpec);
            mPagerViewGroup.layout(0, 0, VIEW_GROUP_SIZE, mViewGroupSize);

            layout();
        }

        private void layout() {
            mPagerLayoutManager.layout(
                    mPagerViewGroup, mPagerAnimation, 0, 0, VIEW_GROUP_SIZE, mViewGroupSize);
        }

        private void startGesture() {
            mPagerAnimation.newAnimation();
            layout();
        }

        private int pageDistance(final Move move) {
            return mPagerLayoutManager.getViewPagerScrollDistance(move);
        }

        private void page(final Move move) {
            mPagerAnimation.setDisplacement(pageDistance(move));
            layout();
        }

        private int topOf(final int adapterPosition) {
            for (final View view : mPagerViewGroup.mViews) {
                final Object tag = view.getTag();
                final boolean isTheWantedView = tag.equals(Integer.valueOf(adapterPosition));
                if (isTheWantedView) return view.getTop();
            }
            return NOT_DRAWN;
        }
    }

    private void doLayout() {
        doLayout(new Animation());
    }

    private void doLayout(Animation animation) {
        listLayoutManager.layout(mViewGroup, animation, 0, 0, VIEW_GROUP_SIZE, VIEW_GROUP_SIZE);
    }

    private void doFirstLayout(int viewGroupSize) {
        final int measureSpec =
                View.MeasureSpec.makeMeasureSpec(VIEW_GROUP_SIZE, View.MeasureSpec.EXACTLY);
        mViewGroup.measure(measureSpec, measureSpec);
        mViewGroup.layout(0, 0, viewGroupSize, viewGroupSize);
    }

    public static class MyViewGroup extends LinearLayout implements AdapterViewHandler {
        public final List<View> mViews = new ArrayList<View>();

        public MyViewGroup(Context context) {
            super(context);
        }

        public View forPosition(int position) {
            Collections.sort(mViews, new LeftToRightComparator());

            return mViews.get(position);
        }

        @Override
        public boolean addViewInAdapterView(
                View view, int index, ViewGroup.LayoutParams layoutParams) {
            mViews.add(index, view);
            return true;
        }

        @Override
        public void removeViewInAdapterView(View view) {
            mViews.remove(view);
        }
    }

    private static final class LeftToRightComparator implements Comparator<View> {
        @Override
        public int compare(final View lhs, final View rhs) {
            return lhs.getLeft() - rhs.getLeft();
        }
    }

    public static class TestAdapter extends BaseAdapter {
        private final int mViewSize;
        private int mAdapterSize;

        public TestAdapter(int viewSize) {
            mViewSize = viewSize;
        }

        public void setAdapterSize(final int adapterSize) {
            mAdapterSize = adapterSize;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return mAdapterSize;
        }

        @Override
        public Object getItem(int position) {
            return position;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            FrameLayout outer = new FrameLayout(ApplicationProvider.getApplicationContext());
            outer.setTag(position);
            outer.setLayoutParams(new ViewGroup.LayoutParams(mViewSize, mViewSize));

            // TODO: necessary to have an outer and an inner?
            final FrameLayout inner = new FrameLayout(ApplicationProvider.getApplicationContext());
            inner.setLayoutParams(new ViewGroup.LayoutParams(mViewSize, mViewSize));
            outer.addView(inner);
            return outer;
        }
    }
}
