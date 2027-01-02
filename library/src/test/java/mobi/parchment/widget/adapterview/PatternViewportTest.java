// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingGridPatternView;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingListView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleGridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManagerAttributes;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternViewportTest {
    private static final int WIDTH = 192;
    private static final int HEIGHT = 64;
    private final CountingTiles mTiles = new CountingTiles();
    private CountingGridPatternView mGrid;
    private Activity mActivity;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mGrid =
                (CountingGridPatternView)
                        View.inflate(mActivity, R.layout.counting_grid_pattern_view, null);
    }

    @Test
    public void aDormantChapterPreservesTheDefaultCollectionDimensionsUntilItsLeadItemExists() {
        mGrid.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(4, 5, 1, 1)));
        mTiles.mCount = 1;
        start();
        assertCollectionDimensions(5, 6);
        final View first = mGrid.mLayoutManager.getViewForPosition(0);
        mGrid.setPatternChapterStarts(100);
        layout(mGrid, WIDTH, HEIGHT);
        assertThat(mGrid.mLayoutManager.getViewForPosition(0)).isSameAs(first);
        assertCollectionDimensions(5, 6);

        mTiles.mCount = 0;
        mTiles.notifyItemRangeRemoved(0, 1);
        mGrid.setPatternChapterStarts(1, 100);
        layout(mGrid, WIDTH, HEIGHT);
        assertCollectionDimensions(0, 0);
        mTiles.mCount = 1;
        mTiles.notifyItemRangeInserted(0, 1);
        layout(mGrid, WIDTH, HEIGHT);
        assertCollectionDimensions(5, 6);

        mTiles.mCount = 2;
        mTiles.notifyItemRangeInserted(1, 1);
        layout(mGrid, WIDTH, HEIGHT);
        assertCollectionDimensions(1, 2);
        assertThat(mGrid.mLayoutManager.getViewForPosition(1).getTop()).isZero();
        mTiles.mCount = 1;
        mTiles.notifyItemRangeRemoved(1, 1);
        layout(mGrid, WIDTH, HEIGHT);
        assertCollectionDimensions(5, 6);
    }

    private void assertCollectionDimensions(final int rows, final int columns) {
        final android.view.accessibility.AccessibilityNodeInfo.CollectionInfo collection =
                mGrid.createAccessibilityNodeInfo().getCollectionInfo();
        assertThat(collection.getRowCount()).isEqualTo(rows);
        assertThat(collection.getColumnCount()).isEqualTo(columns);
    }

    @Test
    public void onlyIntersectingPanoramaTilesAreBoundOnFirstLayoutAndReversal() {
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        for (int index = 0; index < 64; index++) {
            tiles.add(new GridPatternItemDefinition(0, index, 1, 1));
        }
        mGrid.addGridPatternGroupDefinition(tiles);
        start();
        assertWindow(0, 3, 0);
        assertThat(mGrid.getFirstVisiblePosition()).isZero();
        assertThat(mGrid.getLastVisiblePosition()).isEqualTo(63);
        assertThat(mTiles.mBinds).isEqualTo(3);
        scroll(-1);
        assertWindow(0, 4, -1);
        scroll(-639);
        assertWindow(10, 3, 0);
        scroll(576);
        assertWindow(1, 3, 0);
    }

    @Test
    public void horizontalRtlJumpsMeasureOnlyTheLandingTilesInPhysicalOrder() {
        checkSparseJumps(false);
    }

    @Test
    public void verticalRtlJumpsMeasureOnlyTheLandingTilesInPhysicalOrder() {
        mGrid = new CountingGridPatternView(mActivity, null);
        checkSparseJumps(true);
    }

    private void checkSparseJumps(final boolean vertical) {
        mGrid.setCellSnapAlignment(new SnapAlignment(0, 0));
        final int width = vertical ? HEIGHT : WIDTH;
        final int height = vertical ? WIDTH : HEIGHT;
        final List<GridPatternItemDefinition> group = new ArrayList<>();
        for (int index = 0; index < 64; index++) {
            group.add(
                    new GridPatternItemDefinition(
                            vertical ? index : 0, vertical ? 0 : index, 1, 1));
        }
        mGrid.addGridPatternGroupDefinition(group);
        final DirectionTiles tiles = mount(mGrid, width, height, View.LAYOUT_DIRECTION_RTL);
        assertLanding(tiles, vertical, 0, 63);
        scroll(-64000);
        assertLanding(tiles, vertical, 1000, 1023);
        scroll(63936);
        assertLanding(tiles, vertical, 1, 63);
    }

    private void assertLanding(
            final DirectionTiles tiles, final boolean vertical, final int first, final int last) {
        assertThat(mGrid.getLastVisiblePosition()).isEqualTo(last);
        assertThat(mGrid.getChildCount()).isEqualTo(3);
        assertThat(tiles.mBinds).isEqualTo(3);
        assertThat(tiles.mCountReads).isLessThan(100);
        for (int index = 0; index < 3; index++) {
            final DirectionTile tile = (DirectionTile) mGrid.getChildAt(index);
            assertThat(mGrid.getPositionForView(tile)).isEqualTo(first + index);
            assertThat(tile.getLeft()).isEqualTo(vertical ? 0 : index * HEIGHT);
            assertThat(tile.getTop()).isEqualTo(vertical ? index * HEIGHT : 0);
            tile.assertMeasurement(View.LAYOUT_DIRECTION_RTL);
        }
        tiles.mBinds = 0;
        tiles.mCountReads = 0;
    }

    @Test
    public void aRetainedTileRemeasuresOncePerDirectionChangeAndNeverForInteriorScroll()
            throws ReflectiveOperationException {
        final DirectionTiles tiles = mount(mGrid, WIDTH, HEIGHT, View.LAYOUT_DIRECTION_LTR);
        final DirectionTile tile = (DirectionTile) mGrid.getChildAt(1);
        tile.assertMeasurement(View.LAYOUT_DIRECTION_LTR);
        assertThat(tile.mMeasures).isOne();
        scroll(-1);
        final CountingVisibleSet visible = countVisibleSets(mGrid.mLayoutManager);
        scroll(-15);
        scroll(15);
        assertThat(visible.mQueries).isZero();
        assertThat(tile.mMeasures).isOne();
        final int binds = tiles.mBinds;
        mGrid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        layout(mGrid, WIDTH, HEIGHT);
        assertThat(mGrid.getChildAt(1)).isSameAs(tile);
        tile.assertMeasurement(View.LAYOUT_DIRECTION_RTL);
        assertThat(tile.mMeasures).isEqualTo(2);
        mGrid.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        layout(mGrid, WIDTH, HEIGHT);
        assertThat(mGrid.getChildAt(1)).isSameAs(tile);
        tile.assertMeasurement(View.LAYOUT_DIRECTION_LTR);
        assertThat(tile.mMeasures).isEqualTo(3);
        assertThat(tiles.mBinds).isEqualTo(binds);
        assertWindow(0, 4, -1);
    }

    @Test
    public void measuringAnEnteringRtlTilePreservesItsSiblingsLayoutRequest() {
        final DirectionTiles tiles = mount(mGrid, WIDTH, HEIGHT, View.LAYOUT_DIRECTION_RTL);
        final View sibling = mGrid.getChildAt(1);
        assertThat(mGrid.isLayoutRequested()).isFalse();
        tiles.mRequestLayoutOn = sibling;
        scroll(-1);
        assertThat(sibling.isLayoutRequested()).isTrue();
        assertThat(mGrid.isLayoutRequested()).isTrue();
        layout(mGrid, WIDTH, HEIGHT);
        assertThat(sibling.isLayoutRequested()).isFalse();
        assertThat(mGrid.isLayoutRequested()).isFalse();
    }

    @Test
    public void measuringAnEnteringRtlTilePreservesTheGridsOwnLayoutRequest() {
        final DirectionTiles tiles = mount(mGrid, WIDTH, HEIGHT, View.LAYOUT_DIRECTION_RTL);
        assertThat(mGrid.isLayoutRequested()).isFalse();
        tiles.mRequestLayoutOn = mGrid;
        scroll(-1);
        assertThat(mGrid.isLayoutRequested()).isTrue();
        layout(mGrid, WIDTH, HEIGHT);
        assertThat(mGrid.isLayoutRequested()).isFalse();
    }

    @Test
    public void prefetchedTilesReuseTheDetachedMeasurementInLtr() {
        checkPrefetchedTile(View.LAYOUT_DIRECTION_LTR, 1);
    }

    @Test
    public void prefetchedTilesRemeasureOnceWhenTheyInheritRtl() {
        checkPrefetchedTile(View.LAYOUT_DIRECTION_RTL, 2);
    }

    private void checkPrefetchedTile(final int direction, final int measures) {
        final DirectionTiles tiles = mount(mGrid, WIDTH, HEIGHT, direction);
        mGrid.setItemViewCacheSize(3);
        mGrid.setItemPrefetchEnabled(true);
        final LayoutManager<?> layout = mGrid.mLayoutManager;
        final AdapterViewManager recycler = layout.getAdapterViewManager();
        assertThat(layout.mPrefetch.adjacentPosition(-1)).isEqualTo(3);
        layout.mPrefetch.prefetchAdjacent(-1, Long.MAX_VALUE);
        final DirectionTile cached = (DirectionTile) recycler.peekBoundView(3);
        assertThat(cached).isNotNull();
        assertThat(cached.getParent()).isNull();
        assertThat(cached.mMeasures).isOne();
        final int binds = tiles.mBinds;
        scroll(-1);
        assertThat(layout.getViewForPosition(3)).isSameAs(cached);
        assertThat(tiles.mBinds).isEqualTo(binds);
        cached.assertMeasurement(direction);
        assertThat(cached.mMeasures).isEqualTo(measures);
    }

    private DirectionTiles mount(
            final GridPatternView<? super DirectionTiles> grid,
            final int width,
            final int height,
            final int direction) {
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        grid.setLayoutDirection(direction);
        mActivity.setContentView(grid, new FrameLayout.LayoutParams(width, height));
        final DirectionTiles tiles = new DirectionTiles();
        grid.setAdapter(tiles);
        layout(grid, width, height);
        return tiles;
    }

    private static final class DirectionTiles extends CountingTiles {
        private View mRequestLayoutOn;

        @Override
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            mBinds++;
            return reusable == null ? new DirectionTile(parent.getContext(), this) : reusable;
        }
    }

    private static final class DirectionTile extends View {
        private final DirectionTiles mTiles;
        private int mMeasures;
        private int mDirection;
        private int mWidthSpec;
        private int mHeightSpec;

        DirectionTile(final Context context, final DirectionTiles tiles) {
            super(context);
            mTiles = tiles;
            setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 17));
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasures++;
            mDirection = getLayoutDirection();
            mWidthSpec = width;
            mHeightSpec = height;
            super.onMeasure(width, height);
            if (mTiles.mRequestLayoutOn != null) {
                final View target = mTiles.mRequestLayoutOn;
                mTiles.mRequestLayoutOn = null;
                target.requestLayout();
            }
        }

        void assertMeasurement(final int direction) {
            assertThat(mDirection).isEqualTo(direction);
            assertThat(getLayoutDirection()).isEqualTo(direction);
            assertThat(mWidthSpec)
                    .isEqualTo(MeasureSpec.makeMeasureSpec(HEIGHT, MeasureSpec.AT_MOST));
            assertThat(mHeightSpec).isEqualTo(MeasureSpec.makeMeasureSpec(17, MeasureSpec.EXACTLY));
            assertThat(getMeasuredHeight()).isEqualTo(17);
            assertThat(getWidth()).isEqualTo(HEIGHT);
            assertThat(getHeight()).isEqualTo(HEIGHT);
        }
    }

    @Test
    public void movingWithinTheSameTileBoundariesDoesNotRebuildTheVisibleSet()
            throws ReflectiveOperationException {
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        for (int index = 0; index < 64; index++) {
            tiles.add(new GridPatternItemDefinition(0, index, 1, 1));
        }
        mGrid.addGridPatternGroupDefinition(tiles);
        final CountingVisibleSet visible = countVisibleSets(mGrid.mLayoutManager);
        start();
        scroll(-1);
        assertWindow(0, 4, -1);
        visible.mQueries = 0;
        for (int frame = 0; frame < 31; frame++) scroll(-1);
        for (int frame = 0; frame < 31; frame++) scroll(1);
        assertWindow(0, 4, -1);
        assertThat(visible.mQueries).isZero();
        scroll(1);
        assertWindow(0, 3, 0);
        assertThat(visible.mQueries).isOne();
    }

    @Test
    public void carouselInteriorMovementRetainsBothGroupsAcrossTheCircularSeam()
            throws ReflectiveOperationException {
        final SettleGridPatternView grid =
                (SettleGridPatternView)
                        View.inflate(mActivity, R.layout.settle_grid_pattern_carousel, null);
        grid.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 2, 2),
                        new GridPatternItemDefinition(0, 2, 1, 1),
                        new GridPatternItemDefinition(1, 2, 1, 1)));
        mTiles.mCount = 1200;
        grid.setAdapter(mTiles);
        layout(grid, WIDTH, HEIGHT * 2);
        grid.setSelection(1197);
        layout(grid, WIDTH, HEIGHT * 2);
        final AbstractAdapterView<?, ?> host = grid;
        host.scrollForInput(-1);
        final CountingVisibleSet visible = countVisibleSets(grid.getLayoutManager());
        final View first = grid.getLayoutManager().getViewForPosition(0);
        final View last = grid.getLayoutManager().getViewForPosition(1199);
        for (int frame = 0; frame < 12; frame++) host.scrollForInput(-8);
        for (int frame = 0; frame < 12; frame++) host.scrollForInput(8);
        assertThat(visible.mQueries).isZero();
        assertThat(grid.getLayoutManager().getViewForPosition(0)).isSameAs(first);
        assertThat(grid.getLayoutManager().getViewForPosition(1199)).isSameAs(last);
        assertThat(first.getLeft()).isEqualTo(191);
        assertThat(last.getLeft()).isEqualTo(127);
    }

    private static CountingVisibleSet countVisibleSets(final LayoutManager<?> manager)
            throws ReflectiveOperationException {
        final CountingVisibleSet visible = new CountingVisibleSet();
        final Field scratch = GridPatternLayoutManager.class.getDeclaredField("mVisibleTiles");
        scratch.setAccessible(true);
        scratch.set(manager, visible);
        return visible;
    }

    @Test
    public void aSelectionChangeInsideAStableWindowAddsAndReleasesTheOffscreenTile() {
        mGrid.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 8),
                        new GridPatternItemDefinition(0, 1, 1, 1),
                        new GridPatternItemDefinition(0, 5, 1, 1)));
        start();
        scroll(-1);
        final LayoutManager<?> manager = mGrid.mLayoutManager;
        manager.mRequests.selectPosition(2);
        scroll(-1);
        assertThat(manager.getViewForPosition(2).isSelected()).isTrue();
        manager.mRequests.selectPosition(0);
        scroll(1);
        assertThat(manager.getViewForPosition(2)).isNull();
        scroll(-126);
        assertThat(manager.getViewForPosition(1)).isNotNull();
        scroll(-1);
        assertThat(manager.getViewForPosition(1)).isNull();
        scroll(1);
        assertThat(manager.getViewForPosition(1)).isNotNull();
    }

    @Test
    public void contentNotificationsBindOnlyTheMatchingVisibleTileInsideALongGroup() {
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        for (int index = 0; index < 64; index++) {
            tiles.add(new GridPatternItemDefinition(0, index, 1, 1));
        }
        mGrid.addGridPatternGroupDefinition(tiles);
        final TaggedTiles rows = new TaggedTiles();
        mGrid.setAdapter(rows);
        layout(mGrid, WIDTH, HEIGHT);
        scroll(-640);
        assertWindow(10, 3, 0);
        final int binds = rows.mBinds;
        rows.notifyItemRangeChanged(0, 1, "offscreen");
        assertThat(rows.mBinds).isEqualTo(binds);
        assertThat(mGrid.getChildAt(0).getTag()).isEqualTo(10);
        rows.notifyItemRangeChanged(11, 1, "onscreen");
        assertThat(rows.mBinds).isEqualTo(binds + 1);
        assertThat(mGrid.getChildAt(0).getTag()).isEqualTo(10);
        assertThat(mGrid.getChildAt(1).getTag()).isEqualTo("onscreen");
        assertThat(mGrid.getChildAt(2).getTag()).isEqualTo(12);
    }

    private static final class TaggedTiles extends CountingTiles {
        @Override
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            final View tile = super.getView(position, reusable, parent);
            tile.setTag(position);
            return tile;
        }

        @Override
        public View getView(
                final int position, final View tile, final ViewGroup parent, final Object payload) {
            mBinds++;
            tile.setTag(payload);
            return tile;
        }
    }

    private static final class CountingVisibleSet extends BitSet {
        private static final long serialVersionUID = 1L;
        private int mQueries;

        @Override
        public void clear() {
            mQueries++;
            super.clear();
        }
    }

    @Test
    public void transformedPixelsKeepAnAttachedTileUntilItsMatrixLeavesTheViewport() {
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            tiles.add(new GridPatternItemDefinition(0, index, 1, 1));
        }
        mGrid.addGridPatternGroupDefinition(tiles);
        start();
        final View translated = mGrid.getChildAt(0);
        translated.setTranslationX(128);
        scroll(-80);
        assertThat(mGrid.mLayoutManager.getViewForPosition(0)).isSameAs(translated);
        assertThat(translated.getLeft() + translated.getTranslationX()).isEqualTo(48);
        scroll(-510);
        assertThat(mGrid.mLayoutManager.getViewForPosition(0)).isNull();
    }

    @Test
    public void aMatrixThatCrossesAGroupBoundaryRemainsDrawnWithoutBindingAnOffscreenRow() {
        start();
        final View translated = mGrid.getChildAt(0);
        translated.setTranslationX(700);
        scroll(-700);
        assertThat(mGrid.mLayoutManager.getViewForPosition(0)).isSameAs(translated);
        assertThat(translated.getLeft() + translated.getTranslationX()).isZero();
        assertThat(mGrid.getChildAt(0)).isSameAs(translated);
        translated.setTranslationX(0);
        mGrid.getViewTreeObserver().dispatchOnPreDraw();
        assertThat(mGrid.isLayoutRequested()).isTrue();
        layout(mGrid, WIDTH, HEIGHT);
        assertThat(mGrid.mLayoutManager.getViewForPosition(0)).isNull();
    }

    @Test
    public void aLegacyTileAnimationCanFinishAfterTheViewportMovesWithinItsGroup() {
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        for (int index = 0; index < 8; index++)
            tiles.add(new GridPatternItemDefinition(0, index, 1, 1));
        mGrid.addGridPatternGroupDefinition(tiles);
        start();
        final View moving = mGrid.getChildAt(0);
        final android.view.animation.TranslateAnimation slide =
                new android.view.animation.TranslateAnimation(128, 128, 0, 0);
        slide.setDuration(200);
        moving.startAnimation(slide);
        scroll(-80);
        assertThat(mGrid.mLayoutManager.getViewForPosition(0)).isSameAs(moving);
        assertThat(moving.getAnimation()).isSameAs(slide);
        moving.clearAnimation();
        mGrid.getViewTreeObserver().dispatchOnPreDraw();
        assertThat(mGrid.isLayoutRequested()).isTrue();
        layout(mGrid, WIDTH, HEIGHT);
        assertThat(mGrid.mLayoutManager.getViewForPosition(0)).isNull();
    }

    @Test
    public void aViewAndroidIsStillDrawingAsDisappearingCannotBeReboundToAnEnteringRow() {
        start();
        final android.view.animation.TranslateAnimation slide =
                new android.view.animation.TranslateAnimation(20, 0, 0, 0);
        slide.setDuration(200);
        final View outgoing = mGrid.getChildAt(0);
        outgoing.startAnimation(slide);
        scroll(-700);
        assertThat(mGrid.getPositionForView(outgoing)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(outgoing.getAnimation()).isSameAs(slide);
    }

    @Test
    public void aPixelJumpAcrossDifferentSizedGroupsBindsOnlyTheDestinationInEitherDirection() {
        mGrid.addGridPatternGroupDefinition(
                Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        mGrid.addGridPatternGroupDefinition(
                Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 2)));
        start();
        mTiles.mBinds = 0;
        mTiles.mCountReads = 0;
        scroll(-64000);
        assertThat(mTiles.mBinds).isEqualTo(2);
        assertThat(mTiles.mCountReads).isLessThan(100);
        assertThat(mGrid.getPositionForView(mGrid.getChildAt(0))).isEqualTo(667);
        assertThat(mGrid.getChildAt(0).getLeft()).isZero();
        mTiles.mBinds = 0;
        mTiles.mCountReads = 0;
        scroll(63808);
        assertThat(mGrid.getPositionForView(mGrid.getChildAt(0))).isEqualTo(2);
        assertThat(mGrid.getChildAt(0).getLeft()).isZero();
        assertThat(mTiles.mBinds).isEqualTo(2);
        assertThat(mTiles.mCountReads).isLessThan(100);
    }

    @Test
    public void navigationRevealsAnUnattachedTileInTheCurrentGroup() {
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        for (int index = 0; index < 64; index++) {
            tiles.add(new GridPatternItemDefinition(0, index, 1, 1));
        }
        mGrid.addGridPatternGroupDefinition(tiles);
        start();
        final AbstractAdapterView<?, ?> view = mGrid;
        view.mFocusCoordinator.focusItem(17, View.FOCUS_RIGHT, false, true);
        assertThat(mGrid.getSelectedItemPosition()).isEqualTo(17);
        assertThat(mGrid.mLayoutManager.getViewForPosition(17).getRight()).isEqualTo(WIDTH);
        assertThat(mGrid.getChildCount()).isLessThanOrEqualTo(4);
    }

    @Test
    public void focusSurvivesAWindowMovingAcrossGroupsAndReturning() {
        mGrid.addGridPatternGroupDefinition(
                Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        final FrameLayout root = new FrameLayout(mActivity);
        mActivity.setContentView(root);
        root.addView(mGrid, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        start();
        final View focused = mGrid.mLayoutManager.getViewForPosition(1);
        focused.setFocusableInTouchMode(true);
        assertThat(focused.requestFocus()).isTrue();
        scroll(-64000);
        assertThat(mGrid.findFocus()).isSameAs(focused);
        assertThat(mGrid.getPositionForView(focused)).isOne();
        assertThat(focused.getRight()).isLessThanOrEqualTo(0);
        assertThat(mGrid.getChildCount()).isEqualTo(4);
        final int binds = mTiles.mBinds;
        mTiles.notifyItemRangeChanged(1, 1, null);
        assertThat(mTiles.mBinds).isEqualTo(binds + 1);
        scroll(64000);
        assertThat(mGrid.findFocus()).isSameAs(focused);
        assertThat(mGrid.getChildAt(1)).isSameAs(focused);
        assertWindow(0, 3, 0);
    }

    @Test
    public void fixedExtentListsSeekBothWaysWithoutBindingIntermediateRows() {
        final FixedRows rows = new FixedRows();
        final CountingListView list =
                (CountingListView)
                        View.inflate(mActivity, R.layout.counting_circular_list_view, null);
        list.setAdapter(rows);
        list.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, WIDTH, HEIGHT);
        final AbstractAdapterView<?, ?> view = list;
        rows.mBinds = 0;
        view.scrollForInput(-64003);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(1000);
        assertThat(list.mLayoutManager.getViewForPosition(1000).getLeft()).isEqualTo(-3);
        assertThat(rows.mBinds).isLessThanOrEqualTo(4);
        rows.mBinds = 0;
        view.scrollForInput(64128);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(rows.getCount() - 2);
        assertThat(list.mLayoutManager.getViewForPosition(rows.getCount() - 2).getLeft())
                .isEqualTo(-3);
        assertThat(rows.mBinds).isLessThanOrEqualTo(4);
    }

    @Test
    public void aSpacedPartialFinalGroupDefinesThePixelPeriodAtTheCircularSeam() {
        final SettleGridPatternView grid =
                (SettleGridPatternView)
                        View.inflate(mActivity, R.layout.settle_grid_pattern_circular, null);
        final List<GridPatternItemDefinition> pair = new ArrayList<>();
        pair.add(new GridPatternItemDefinition(0, 0, 1, 1));
        pair.add(new GridPatternItemDefinition(1, 0, 1, 1));
        grid.addGridPatternGroupDefinition(pair);
        mTiles.mCount = 7;
        grid.setAdapter(mTiles);
        layout(grid, WIDTH, HEIGHT);
        final AbstractAdapterView<?, ?> host = grid;
        // The vertical tiles are 96 px high, with 10 px of spacing. The last group has one tile.
        final int period = 7 * 106;
        mTiles.mBinds = 0;
        host.scrollForInput(-(100 * period + 6 * 106 + 3));
        final View last = grid.getLayoutManager().getViewForPosition(6);
        assertThat(last.getTop()).isEqualTo(-3);
        assertThat(grid.getChildCount()).isOne();
        assertThat(mTiles.mBinds).isOne();
        host.scrollForInput(100 * period + 6 * 106);
        assertThat(grid.getLayoutManager().getViewForPosition(0).getTop()).isEqualTo(-3);
        assertThat(grid.getChildCount()).isOne();
    }

    @Test
    public void circularJumpsUseTheOccupiedPrefixAtEachChapterEnd() {
        final SettleGridPatternView grid =
                (SettleGridPatternView)
                        View.inflate(mActivity, R.layout.settle_grid_pattern_circular, null);
        grid.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(3, 0, 1, 1)));
        grid.setPatternChapterStarts(1, 4);
        mTiles.mCount = 8;
        grid.setAdapter(mTiles);
        layout(grid, WIDTH, HEIGHT);

        // The three chapters occupy 1, 5 and 8 rows. Each row advances 96px plus a 10px gap.
        final int travel = (100 * 14 + 13) * 106 + 3;
        final AbstractAdapterView<?, ?> host = grid;
        mTiles.mBinds = 0;
        host.scrollForInput(-travel);
        assertThat(grid.getLayoutManager().getViewForPosition(7).getTop()).isEqualTo(-3);
        assertThat(mTiles.mBinds).isOne();
        host.scrollForInput(travel);
        assertThat(grid.getLayoutManager().getViewForPosition(0).getTop()).isZero();
        assertThat(mTiles.mBinds).isEqualTo(2);
    }

    @Test
    public void prefetchCrossesAnUnfilledGapAtBothEndsOfAPartialCircularGroup() {
        final SettleGridPatternView grid =
                (SettleGridPatternView)
                        View.inflate(mActivity, R.layout.settle_grid_pattern_circular, null);
        final List<GridPatternItemDefinition> pair = new ArrayList<>();
        pair.add(new GridPatternItemDefinition(0, 0, 1, 1));
        pair.add(new GridPatternItemDefinition(1, 0, 1, 1));
        grid.addGridPatternGroupDefinition(pair);
        mTiles.mCount = 7;
        grid.setItemViewCacheSize(4);
        grid.setItemPrefetchEnabled(true);
        mActivity.setContentView(grid, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        grid.setAdapter(mTiles);
        layout(grid, WIDTH, HEIGHT);
        final AbstractAdapterView<?, ?> host = grid;
        final LayoutManager<?> manager = grid.getLayoutManager();
        host.scrollForInput(-(100 * 7 * 106 + 6 * 106 + 39));
        assertThat(manager.getViewForPosition(6).getBottom()).isEqualTo(57);
        assertThat(manager.getViewForPosition(0)).isNull();
        assertThat(manager.mPrefetch.adjacentPosition(-3))
                .isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(manager.mPrefetch.adjacentPosition(-4)).isZero();
        mTiles.mCountReads = 0;
        manager.mPrefetch.prefetchAdjacent(-4, 0);
        assertThat(mTiles.mCountReads).isZero();
        host.scrollForInput(-64);
        assertThat(manager.getViewForPosition(0).getTop()).isEqualTo(3);
        assertThat(manager.getViewForPosition(6)).isNull();
        assertThat(manager.mPrefetch.adjacentPosition(7)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(manager.mPrefetch.adjacentPosition(8)).isEqualTo(6);
        host.scrollForInput(8);
        final View focused = manager.getViewForPosition(6);
        focused.setFocusableInTouchMode(true);
        assertThat(focused.requestFocus()).isTrue();
        host.scrollForInput(-8);
        final int binds = mTiles.mBinds;
        manager.mPrefetch.prefetchAdjacent(8, Long.MAX_VALUE);
        assertThat(mTiles.mBinds).isEqualTo(binds);
        mTiles.notifyItemRangeChanged(6, 1, null);
        assertThat(mTiles.mBinds).isEqualTo(binds + 1);
        host.scrollForInput(8);
        assertThat(grid.findFocus()).isSameAs(focused);
        assertThat(manager.getViewForPosition(6)).isSameAs(focused);
    }

    @Test
    public void theNextLargeMoveUsesTheResizedPatternAndKeepsTheSubgroupOffset() {
        mGrid.addGridPatternGroupDefinition(
                Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        mGrid.addGridPatternGroupDefinition(
                Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 2)));
        start();
        scroll(-64000);
        final View survivor = mGrid.mLayoutManager.getViewForPosition(667);
        layout(mGrid, WIDTH, 96);
        assertThat(mGrid.mLayoutManager.getViewForPosition(667)).isSameAs(survivor);
        assertThat(survivor.getWidth()).isEqualTo(192);
        scroll(-96000);
        assertThat(mGrid.getPositionForView(mGrid.getChildAt(0))).isEqualTo(1333);
        assertThat(mGrid.getChildAt(0).getLeft()).isEqualTo(-64);
    }

    @Test
    public void aPinnedStableRowIsRemappedAndReboundWhenItsPositionChanges() {
        checkPinnedStableRow(false);
    }

    @Test
    public void chapterReplacementDuringAnInsertionPreservesTheOffscreenFocusedRow() {
        mGrid.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(0, 1, 1, 1)));
        mGrid.setPatternChapterStarts(5);
        checkPinnedStableRow(true);
    }

    private void checkPinnedStableRow(final boolean updateChapter) {
        final StableTiles stable = new StableTiles();
        final FrameLayout root = new FrameLayout(mActivity);
        mActivity.setContentView(root);
        root.addView(mGrid, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        mGrid.setAdapter(stable);
        mGrid.setItemViewCacheSize(4);
        layout(mGrid, WIDTH, HEIGHT);
        final View original = mGrid.mLayoutManager.getViewForPosition(1);
        original.setFocusableInTouchMode(true);
        assertThat(original.requestFocus()).isTrue();
        scroll(-64000);
        final StableLayoutManagerState saved =
                (StableLayoutManagerState)
                        mGrid.mLayoutManager.onSaveInstanceState(View.BaseSavedState.EMPTY_STATE);
        assertThat(saved.anchor().getPosition()).isGreaterThan(1);
        assertThat(saved.focus()).isNotNull();
        assertThat(saved.focus().getId()).isEqualTo(1L);
        stable.mInserted = true;
        if (updateChapter) mGrid.setPatternChapterStarts(6);
        stable.notifyItemRangeInserted(0, 1);
        layout(mGrid, WIDTH, HEIGHT);
        final View restored = mGrid.findFocus();
        assertThat(mGrid.getPositionForView(restored)).isEqualTo(2);
        assertThat(restored.getTag()).isEqualTo(1L);
        assertThat(restored.getRight()).isLessThanOrEqualTo(0);
    }

    @Test
    public void overlappingSignedSpacingAndCustomManagersKeepTheirFullCellLayout() {
        assertFullCellFallback(-4, false);
        assertFullCellFallback(0, true);
    }

    @Test
    public void negativeSpacingMeasuresEvenTheOffscreenTilesOfAnEagerGroupInRtl() {
        final View inflated =
                View.inflate(mActivity, R.layout.supplementary_negative_spacing, null);
        final GridPatternView<DirectionTiles> grid = inflated.findViewById(R.id.sticky_pattern);
        grid.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(1, 0, 1, 1),
                        new GridPatternItemDefinition(2, 0, 1, 1)));
        final DirectionTiles tiles = mount(grid, HEIGHT, HEIGHT, View.LAYOUT_DIRECTION_RTL);
        assertThat(grid.getChildCount()).isEqualTo(3);
        final DirectionTile last = (DirectionTile) grid.getChildAt(2);
        assertThat(last.getTop()).isEqualTo(112);
        last.assertMeasurement(View.LAYOUT_DIRECTION_RTL);
        assertThat(last.mMeasures).isOne();
        final int binds = tiles.mBinds;
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        layout(grid, HEIGHT, HEIGHT);
        assertThat(grid.getChildAt(2)).isSameAs(last);
        last.assertMeasurement(View.LAYOUT_DIRECTION_LTR);
        assertThat(last.mMeasures).isEqualTo(2);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        layout(grid, HEIGHT, HEIGHT);
        assertThat(grid.getChildAt(2)).isSameAs(last);
        last.assertMeasurement(View.LAYOUT_DIRECTION_RTL);
        assertThat(last.mMeasures).isEqualTo(3);
        assertThat(tiles.mBinds).isEqualTo(binds);
    }

    @Test
    public void rtlViewportStillObtainsEveryTileThroughThePublicRecyclerOverride() {
        checkCustomRecycler(0, 0, 1, 2);
    }

    @Test
    public void overlappingRtlGroupsKeepThePublicMeasuredRecyclerOverride() {
        checkCustomRecycler(-4, 0, 1, 2, 3);
    }

    private void checkCustomRecycler(final int spacing, final Integer... expected) {
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        final GridPatternLayoutManagerTest.MyViewGroup host =
                new GridPatternLayoutManagerTest.MyViewGroup(mActivity);
        host.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        layout(host, WIDTH, HEIGHT);
        assertThat(host.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        final RecordingRecycler views = new RecordingRecycler();
        views.setAdapter(mTiles);
        final GridPatternLayoutManager manager =
                new GridPatternLayoutManager(host, null, views, horizontalAttributes(spacing));
        manager.layout(host, new Animation(), 0, 0, WIDTH, HEIGHT);
        assertThat(views.mObtained).containsExactly(expected);
        assertThat(mTiles.mBinds).isEqualTo(expected.length);
    }

    private static final class RecordingRecycler extends AdapterViewManager {
        private final List<Integer> mObtained = new ArrayList<>();

        @Override
        public View getView(
                final ViewGroup host, final int position, final int width, final int height) {
            mObtained.add(position);
            final View tile = super.getView(host, position, width, height);
            assertThat(tile.getMeasuredWidth()).isEqualTo(HEIGHT);
            assertThat(tile.getMeasuredHeight()).isEqualTo(HEIGHT);
            return tile;
        }
    }

    private static GridPatternLayoutManagerAttributes horizontalAttributes(final int spacing) {
        return new GridPatternLayoutManagerAttributes(
                false, true, false, 0, SnapPosition.start, false, spacing, true, false, false, 1f);
    }

    private void assertFullCellFallback(final int spacing, final boolean custom) {
        final GridPatternLayoutManagerTest.MyViewGroup host =
                new GridPatternLayoutManagerTest.MyViewGroup(mActivity);
        layout(host, WIDTH, HEIGHT);
        final AdapterViewManager views = new AdapterViewManager();
        views.setAdapter(mTiles);
        final GridPatternLayoutManagerAttributes attributes = horizontalAttributes(spacing);
        final GridPatternLayoutManager manager =
                custom
                        ? new CustomPatternLayout(host, views, attributes)
                        : new GridPatternLayoutManager(host, null, views, attributes);
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        for (int index = 0; index < 64; index++)
            tiles.add(new GridPatternItemDefinition(0, index, 1, 1));
        manager.addGridPatternGroupDefinition(new GridPatternGroupDefinition(false, tiles));
        manager.layout(host, new Animation(), 0, 0, WIDTH, HEIGHT);
        assertThat(manager.getViewForPosition(63).getLeft()).isGreaterThan(WIDTH);
        final LayoutManager<?> layout = manager;
        assertThat(layout.mPrefetch.adjacentPosition(-8)).isEqualTo(64);
        if (custom) {
            manager.snapTo(host);
            assertThat(((CustomPatternLayout) manager).mSnapSelection)
                    .isSameAs(manager.getViewForPosition(0));
        }
    }

    private static final class CustomPatternLayout extends GridPatternLayoutManager {
        private View mSnapSelection;

        @Override
        public boolean setSelected(final View view) {
            mSnapSelection = view;
            return super.setSelected(view);
        }

        CustomPatternLayout(
                final ViewGroup host,
                final AdapterViewManager views,
                final GridPatternLayoutManagerAttributes attributes) {
            super(host, null, views, attributes);
        }
    }

    @Test
    public void customPatternGeometryDoesNotChangeItsFlingTiming() {
        final GridPatternLayoutManagerTest.MyViewGroup host =
                new GridPatternLayoutManagerTest.MyViewGroup(mActivity);
        layout(host, WIDTH, HEIGHT);
        final AdapterViewManager views = new AdapterViewManager();
        views.setAdapter(mTiles);
        final GridPatternLayoutManagerAttributes attributes =
                new GridPatternLayoutManagerAttributes(
                        false,
                        true,
                        false,
                        0,
                        SnapPosition.start,
                        false,
                        0,
                        false,
                        false,
                        false,
                        1f);
        final CustomViewportPattern manager = new CustomViewportPattern(host, views, attributes);
        manager.layout(host, new Animation(), 0, 0, WIDTH, HEIGHT);
        final LayoutManagerBridge bridge = new LayoutManagerBridge(manager);

        assertThat(bridge.hasAScrollTarget()).isTrue();
        assertThat(bridge.hasPatternFlingTarget()).isFalse();
    }

    private static final class CustomViewportPattern extends GridPatternLayoutManager {
        CustomViewportPattern(
                final ViewGroup host,
                final AdapterViewManager views,
                final GridPatternLayoutManagerAttributes attributes) {
            super(host, null, views, attributes);
        }

        @Override
        protected boolean usesViewportTiles() {
            return true;
        }
    }

    private static final class StableTiles extends CountingTiles {
        private boolean mInserted;

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getCount() {
            return super.getCount() + (mInserted ? 1 : 0);
        }

        @Override
        public long getItemId(final int position) {
            return mInserted ? position - 1L : position;
        }

        @Override
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            final View view = super.getView(position, reusable, parent);
            view.setFocusableInTouchMode(true);
            view.setTag(getItemId(position));
            return view;
        }
    }

    @Test
    public void aReverseJumpKeepsTheTrailingCopyWhenACircularGroupIsShorterThanTheViewport() {
        final SettleGridPatternView grid =
                (SettleGridPatternView)
                        View.inflate(mActivity, R.layout.settle_grid_pattern_circular, null);
        mTiles.mCount = 1;
        grid.setAdapter(mTiles);
        layout(grid, WIDTH, 300);
        final AbstractAdapterView<?, ?> host = grid;
        host.scrollForInput(1200);
        assertThat(grid.getLayoutManager().getViewForPosition(0).getTop()).isEqualTo(246);
    }

    private static final class FixedRows extends CountingTiles implements FixedItemExtentProvider {
        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return HEIGHT;
        }
    }

    private void start() {
        mGrid.setAdapter(mTiles);
        layout(mGrid, WIDTH, HEIGHT);
    }

    private static void layout(final View view, final int width, final int height) {
        view.forceLayout();
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private void scroll(final int displacement) {
        final AbstractAdapterView<?, ?> view = mGrid;
        view.scrollForInput(displacement);
    }

    private void assertWindow(final int first, final int count, final int left) {
        assertThat(mGrid.getChildCount()).isEqualTo(count);
        for (int index = 0; index < count; index++) {
            final View child = mGrid.getChildAt(index);
            assertThat(mGrid.getPositionForView(child)).isEqualTo(first + index);
            assertThat(child.getLeft()).isEqualTo(left + HEIGHT * index);
        }
    }

    private static class CountingTiles extends IncrementalAdapter {
        int mBinds;
        int mCountReads;
        int mCount = 20000;

        @Override
        public int getCount() {
            mCountReads++;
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
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            mBinds++;
            if (reusable != null) return reusable;
            final View tile = new View(parent.getContext());
            tile.setLayoutParams(new ViewGroup.LayoutParams(HEIGHT, HEIGHT));
            tile.setFocusable(true);
            return tile;
        }
    }
}
