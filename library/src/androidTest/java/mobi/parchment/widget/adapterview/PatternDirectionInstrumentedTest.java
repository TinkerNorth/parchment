// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PatternDirectionInstrumentedTest implements ActivityAction<HarnessActivity> {
    private static final int TILE = 120;
    private static final int GAP = 4;
    private static final int STEP = TILE + GAP;
    private static final int SIZE = TILE + STEP;
    private static final int LANES = 2;
    private static final int VISIBLE = 2 * LANES;
    private static final int COUNT = 64;
    private static final int JUMP = 20 * STEP;
    private static final int START = 7;
    private static final int END = 19;
    private static final int CONTROL = 32;
    private static final int EXPLICIT_LTR = 1;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private HarnessActivity mActivity;

    @Before
    public void findActivity() {
        mRule.getScenario().onActivity(this);
    }

    @Override
    public void perform(final HarnessActivity activity) {
        mActivity = activity;
    }

    @Test
    @UiThreadTest
    public void verticalTilesMeasureInRtlAndKeepTheirColumnsAcrossRecycling() {
        checkRecycling(true);
    }

    @Test
    @UiThreadTest
    public void horizontalTilesMeasureInRtlAndKeepTheirRowsAcrossRecycling() {
        checkRecycling(false);
    }

    private void checkRecycling(final boolean vertical) {
        final Tiles tiles = new Tiles();
        final GridPatternView<Tiles> grid = mount(vertical, tiles, View.LAYOUT_DIRECTION_RTL);
        grid.setItemViewCacheSize(0);
        assertWindow(grid, 0, View.LAYOUT_DIRECTION_RTL);
        assertEquals(1, grid.scrollByPixels(1));
        assertWindow(grid, 1, View.LAYOUT_DIRECTION_RTL);
        assertEquals(-1, grid.scrollByPixels(-1));
        assertWindow(grid, 0, View.LAYOUT_DIRECTION_RTL);
        assertEquals(VISIBLE, tiles.mBinds);
        assertEquals(VISIBLE, tiles.mMeasures);

        assertEquals(JUMP, grid.scrollByPixels(JUMP));
        assertWindow(grid, JUMP, View.LAYOUT_DIRECTION_RTL);
        assertTrue(tiles.mReuses > 0);
        final int reuses = tiles.mReuses;
        assertEquals(-JUMP, grid.scrollByPixels(-JUMP));
        assertWindow(grid, 0, View.LAYOUT_DIRECTION_RTL);
        assertTrue(tiles.mReuses > reuses);
        assertEquals(3 * VISIBLE, tiles.mBinds);
    }

    @Test
    @UiThreadTest
    public void clippedTilesRemeasureOncePerDirectionChangeAndKeepSelectionAndFocus() {
        final Tiles tiles = new Tiles();
        final GridPatternView<Tiles> grid = mount(true, tiles, View.LAYOUT_DIRECTION_LTR);
        final Tile first = (Tile) grid.getChildAt(0);
        final View second = grid.getChildAt(1);
        grid.setSelection(1);
        first.setFocusableInTouchMode(true);
        assertTrue(first.requestFocus());
        layout(grid, View.LAYOUT_DIRECTION_LTR);
        assertEquals(1, grid.scrollByPixels(1));
        assertWindow(grid, 1, View.LAYOUT_DIRECTION_LTR);
        final int measures = first.mMeasures;
        layout(grid, View.LAYOUT_DIRECTION_RTL);
        assertWindow(grid, 1, View.LAYOUT_DIRECTION_RTL);
        assertEquals(measures + 1, first.mMeasures);
        assertSame(first, grid.findFocus());
        assertSame(second, grid.getSelectedView());
        layout(grid, View.LAYOUT_DIRECTION_LTR);
        assertWindow(grid, 1, View.LAYOUT_DIRECTION_LTR);
        assertEquals(measures + 2, first.mMeasures);
        assertSame(first, grid.findFocus());
        assertSame(second, grid.getSelectedView());
        assertEquals(VISIBLE, tiles.mBinds);
    }

    @Test
    @UiThreadTest
    public void cachedTilesReturnInRtlWithoutRebinding() {
        checkCachedReturn(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL);
    }

    @Test
    @UiThreadTest
    public void cachedTilesReturnInLtrWithoutRebinding() {
        checkCachedReturn(View.LAYOUT_DIRECTION_RTL, View.LAYOUT_DIRECTION_LTR);
    }

    private void checkCachedReturn(final int from, final int to) {
        final Tiles tiles = new Tiles();
        final GridPatternView<Tiles> grid = mount(false, tiles, from);
        grid.setItemViewCacheSize(2 * VISIBLE);
        final View first = grid.getChildAt(0);
        assertEquals(JUMP, grid.scrollByPixels(JUMP));
        assertWindow(grid, JUMP, from);
        layout(grid, to);
        assertWindow(grid, JUMP, to);
        final int binds = tiles.mBinds;
        assertEquals(-JUMP, grid.scrollByPixels(-JUMP));
        assertWindow(grid, 0, to);
        assertSame(first, grid.getChildAt(0));
        assertEquals(binds, tiles.mBinds);
    }

    @Test
    @UiThreadTest
    public void layoutDirectionOverriddenAtAttachmentAppliesToTheFirstMeasurementOnScreen() {
        final Tiles tiles = new Tiles();
        tiles.mRtlOnAttach = true;
        final GridPatternView<Tiles> grid = mount(true, tiles, View.LAYOUT_DIRECTION_LTR);
        assertControls((Tile) grid.getChildAt(0), View.LAYOUT_DIRECTION_RTL);
        assertControls((Tile) grid.getChildAt(1), View.LAYOUT_DIRECTION_LTR);
        assertEquals(VISIBLE, tiles.mBinds);
    }

    @Test
    @UiThreadTest
    public void reversingDuringRetainedMeasureDiscardsTheOldGroups() {
        final Tiles tiles = new Tiles();
        final GridPatternView<Tiles> grid = mount(true, tiles, View.LAYOUT_DIRECTION_LTR, LANES);
        assertWindow(grid, 0, View.LAYOUT_DIRECTION_LTR, VISIBLE - 1);
        tiles.mReverseOnMeasure = true;
        layout(grid, View.LAYOUT_DIRECTION_RTL);
        grid.requestLayout();
        layout(grid, View.LAYOUT_DIRECTION_RTL);
        assertEquals(VISIBLE, grid.getChildCount());
        final Tile first = (Tile) grid.sceneLayout().getViewForPosition(0);
        assertEquals(SIZE, first.getBottom());
        assertControls(first, View.LAYOUT_DIRECTION_RTL);
    }

    @Test
    @UiThreadTest
    public void replacementDuringRetainedMeasureStopsTheOldGroup() {
        final Tiles first = new Tiles();
        final Tiles next = new Tiles();
        final GridPatternView<Tiles> grid = mount(true, first, View.LAYOUT_DIRECTION_LTR, LANES);
        assertWindow(grid, 0, View.LAYOUT_DIRECTION_LTR, VISIBLE - 1);
        final int layouts = first.mLayouts;
        first.mReplacement = next;
        layout(grid, View.LAYOUT_DIRECTION_RTL);
        assertSame(next, grid.getAdapter());
        assertEquals(layouts, first.mLayouts);
        grid.requestLayout();
        layout(grid, View.LAYOUT_DIRECTION_RTL);
        assertWindow(grid, 0, View.LAYOUT_DIRECTION_RTL, VISIBLE - 1);
    }

    @Test
    @UiThreadTest
    public void replacementDuringAttachedMeasureNeverLaysOutTheObsoleteTile() {
        final Tiles first = new Tiles();
        final Tiles next = new Tiles();
        first.mReplacement = next;
        final GridPatternView<Tiles> grid = mount(true, first, View.LAYOUT_DIRECTION_RTL);
        assertSame(next, grid.getAdapter());
        assertEquals(1, first.mBinds);
        assertEquals(0, first.mLayouts);
        grid.requestLayout();
        layout(grid, View.LAYOUT_DIRECTION_RTL);
        assertWindow(grid, 0, View.LAYOUT_DIRECTION_RTL);
    }

    private GridPatternView<Tiles> mount(
            final boolean vertical, final Tiles tiles, final int direction) {
        return mount(vertical, tiles, direction, COUNT);
    }

    private GridPatternView<Tiles> mount(
            final boolean vertical, final Tiles tiles, final int direction, final int groupSize) {
        final int resource =
                vertical
                        ? R.layout.instrumented_chapter_pattern_vertical
                        : R.layout.instrumented_chapter_pattern_horizontal;
        final View root =
                mActivity.getLayoutInflater().inflate(resource, mActivity.content(), false);
        final GridPatternView<Tiles> grid = root.findViewById(R.id.parchment_view);
        final List<GridPatternItemDefinition> pattern = new ArrayList<>();
        for (int position = 0; position < groupSize; position++) {
            final int lane = position % LANES;
            final int along = position / LANES;
            final int row = vertical ? along : lane;
            final int column = vertical ? lane : along;
            pattern.add(new GridPatternItemDefinition(row, column, 1, 1));
        }
        grid.add(pattern);
        tiles.mHost = grid;
        grid.setLayoutDirection(direction);
        grid.setAdapter(tiles);
        mActivity.content().addView(grid, new FrameLayout.LayoutParams(SIZE, SIZE));
        layout(grid, direction);
        return grid;
    }

    private static void layout(final View grid, final int direction) {
        grid.setLayoutDirection(direction);
        final int exact = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        grid.measure(exact, exact);
        grid.layout(0, 0, SIZE, SIZE);
    }

    private static void assertWindow(
            final GridPatternView<Tiles> grid, final int offset, final int direction) {
        assertWindow(grid, offset, direction, COUNT - 1);
    }

    private static void assertWindow(
            final GridPatternView<Tiles> grid,
            final int offset,
            final int direction,
            final int lastVisible) {
        assertEquals(direction, grid.getLayoutDirection());
        assertEquals(0, grid.getFirstVisiblePosition());
        assertEquals(lastVisible, grid.getLastVisiblePosition());
        assertEquals(VISIBLE, grid.getChildCount());
        final boolean vertical = grid.sceneLayout().isVerticalScroll();
        final int first = offset / STEP * LANES;
        for (int index = 0; index < VISIBLE; index++) {
            final Tile tile = (Tile) grid.getChildAt(index);
            final int position = first + index;
            assertSame(grid.getAdapter(), tile.mTiles);
            assertEquals(position, grid.getPositionForView(tile));
            assertEquals(position, tile.getTag());
            final int across = position % LANES * STEP;
            final int along = position / LANES * STEP - offset;
            assertEquals(vertical ? across : along, tile.getLeft());
            assertEquals(vertical ? along : across, tile.getTop());
            assertEquals(TILE, tile.getWidth());
            assertEquals(TILE, tile.getHeight());
            assertEquals(TILE, tile.getMeasuredWidth());
            assertEquals(CONTROL, tile.getMeasuredHeight());
            final boolean explicit = position % LANES == EXPLICIT_LTR;
            assertControls(tile, explicit ? View.LAYOUT_DIRECTION_LTR : direction);
        }
        if (grid.isLayoutRequested()) {
            assertEquals(AbstractAdapterView.UNKNOWN_SCROLL_OFFSET, grid.getScrollOffsetPixels());
            layout(grid, direction);
        }
        assertEquals(offset, grid.getScrollOffsetPixels());
    }

    private static void assertControls(final Tile tile, final int direction) {
        assertTrue(tile.isAttachedToWindow());
        assertEquals("Measured tile " + tile.getTag(), direction, tile.mMeasuredDirection);
        assertEquals(direction, tile.getLayoutDirection());
        final boolean rtl = direction == View.LAYOUT_DIRECTION_RTL;
        assertEquals(rtl ? END : START, tile.getPaddingLeft());
        assertEquals(rtl ? START : END, tile.getPaddingRight());
        final int first = rtl ? TILE - START - CONTROL : START;
        final int second = rtl ? first - CONTROL : first + CONTROL;
        assertEquals(first, tile.getChildAt(0).getLeft());
        assertEquals(second, tile.getChildAt(1).getLeft());
    }

    private static final class Tiles extends BaseAdapter {
        private GridPatternView<Tiles> mHost;
        private Tiles mReplacement;
        private boolean mRtlOnAttach;
        private boolean mReverseOnMeasure;
        private int mBinds;
        private int mReuses;
        private int mMeasures;
        private int mLayouts;

        @Override
        public int getCount() {
            return COUNT;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public int getViewTypeCount() {
            return LANES;
        }

        @Override
        public int getItemViewType(final int position) {
            return position % LANES;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            mBinds++;
            final View tile;
            if (recycled == null) {
                final boolean explicit = getItemViewType(position) == EXPLICIT_LTR;
                tile = new Tile(parent.getContext(), this, explicit);
            } else {
                tile = recycled;
                mReuses++;
            }
            tile.setTag(position);
            return tile;
        }
    }

    private static final class Tile extends LinearLayout {
        private final Tiles mTiles;
        private int mMeasuredDirection = LAYOUT_DIRECTION_INHERIT;
        private int mMeasures;

        Tile(final Context context, final Tiles tiles, final boolean explicit) {
            super(context);
            mTiles = tiles;
            if (explicit) setLayoutDirection(LAYOUT_DIRECTION_LTR);
            setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, CONTROL));
            setOrientation(HORIZONTAL);
            setPaddingRelative(START, 0, END, 0);
            addView(new View(context), CONTROL, CONTROL);
            addView(new View(context), CONTROL, CONTROL);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (mTiles.mRtlOnAttach && getTag().equals(0)) setLayoutDirection(LAYOUT_DIRECTION_RTL);
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mTiles.mMeasures++;
            mMeasures++;
            mMeasuredDirection = getLayoutDirection();
            super.onMeasure(width, height);
            if (mTiles.mReverseOnMeasure && getParent() == mTiles.mHost) {
                mTiles.mReverseOnMeasure = false;
                mTiles.mHost.setReverseLayout(true);
            }
            if (mTiles.mReplacement != null && getParent() == mTiles.mHost) {
                final Tiles next = mTiles.mReplacement;
                mTiles.mReplacement = null;
                mTiles.mHost.setAdapter(next);
            }
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mTiles.mLayouts++;
            super.onLayout(changed, left, top, right, bottom);
        }
    }
}
