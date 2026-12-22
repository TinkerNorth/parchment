// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.Arrays;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PatternOverlapDirectionInstrumentedTest
        implements ActivityAction<HarnessActivity> {
    private static final int TILE = 120;
    private static final int SPACING = -4;
    private static final int STEP = TILE + SPACING;
    private static final int DOUBLE_TILE = TILE + STEP;
    private static final int BREADTH = DOUBLE_TILE;
    private static final int EXTENT = 300;
    private static final int CENTER = (EXTENT - TILE) / 2;
    private static final int END = EXTENT - TILE;
    private static final int LANES = 2;
    private static final int APPENDED = 2 * LANES;
    private static final int TARGET = 17 * LANES;
    private static final int COUNT = 64;
    private static final int START_PADDING = 7;
    private static final int END_PADDING = 19;
    private static final int BUTTON = 32;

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
    public void appendedGroupMeasuresItsInheritedTileOnceInRtlAndKeepsBothColumns() {
        final GridPatternView<Tiles> grid = grid(true);
        mount(grid, new Tiles(grid), View.LAYOUT_DIRECTION_RTL);
        final View retained = grid.sceneLayout().getViewForPosition(LANES);
        assertNotNull(retained);
        assertNull(grid.sceneLayout().getViewForPosition(APPENDED));

        assertEquals(STEP, grid.scrollByPixels(STEP));
        assertSame(retained, grid.sceneLayout().getViewForPosition(LANES));
        assertEquals(CENTER, retained.getTop());
        final Tile entering = assertGroup(grid, APPENDED, CENTER + STEP, TILE);
        assertEquals(1, entering.mMeasures);
    }

    @Test
    @UiThreadTest
    public void prependedGroupMeasuresItsInheritedTileOnceInRtlAndKeepsBothRows() {
        final GridPatternView<Tiles> grid = grid(false);
        mount(grid, new Tiles(grid), View.LAYOUT_DIRECTION_RTL);
        final View original = grid.getChildAt(0);
        assertEquals(END, original.getLeft());
        assertEquals(EXTENT, grid.scrollByPixels(EXTENT));
        assertEquals(STEP, grid.scrollByPixels(STEP));
        assertNull(grid.sceneLayout().getViewForPosition(0));

        final int back = -2 * STEP;
        assertEquals(back, grid.scrollByPixels(back));
        final Tile entering = assertGroup(grid, 0, SPACING, TILE);
        assertNotSame(original, entering);
        assertSame(entering, grid.getChildAt(0));
        assertEquals(1, entering.mMeasures);
    }

    @Test
    @UiThreadTest
    public void centerJumpMeasuresTheTallerTargetAndLaysOutItsControlsInRtl() {
        checkJump(true, (EXTENT - DOUBLE_TILE) / 2);
    }

    @Test
    @UiThreadTest
    public void endJumpMeasuresTheWiderTargetAndLaysOutItsControlsInRtl() {
        checkJump(false, EXTENT - DOUBLE_TILE);
    }

    private void checkJump(final boolean vertical, final int start) {
        final GridPatternView<Tiles> grid = grid(vertical);
        addGroup(grid, vertical, 2);
        mount(grid, new Tiles(grid), View.LAYOUT_DIRECTION_RTL);
        assertNull(grid.sceneLayout().getViewForPosition(TARGET));
        grid.setSelection(TARGET);
        layout(grid);
        final Tile landing = assertGroup(grid, TARGET, start, DOUBLE_TILE);
        assertEquals(1, grid.getAdapter().mTargetBinds);
        assertSame(grid.getAdapter().mTarget, landing);
        assertEquals(2, landing.mMeasures);
        assertEquals(TARGET, grid.getSelectedItemPosition());
        assertSame(landing, grid.getSelectedView());
    }

    @Test
    @UiThreadTest
    public void replacementDuringFirstAttachedMeasureStopsLayoutOfTheEntireOldGroup() {
        final GridPatternView<Tiles> grid = grid(true);
        final Tiles first = new Tiles(grid);
        final Tiles next = new Tiles(grid);
        first.mReplacement = next;
        checkReplacement(grid, first, next);
    }

    @Test
    @UiThreadTest
    public void replacementWhenClearingSelectionSkipsBothTilesOfTheEnteringGroup() {
        final GridPatternView<Tiles> grid = grid(true);
        final Tiles first = new Tiles(grid);
        final Tiles next = new Tiles(grid);
        first.mReplacementOnDeselect = next;
        checkReplacement(grid, first, next);
    }

    private void checkReplacement(
            final GridPatternView<Tiles> grid, final Tiles first, final Tiles next) {
        mount(grid, first, View.LAYOUT_DIRECTION_RTL);
        assertSame(next, grid.getAdapter());
        assertEquals(0, first.mLayouts);
        grid.requestLayout();
        layout(grid);
        assertEquals(2 * LANES, grid.getChildCount());
        assertGroup(grid, 0, CENTER, TILE);
        assertGroup(grid, LANES, CENTER + STEP, TILE);
    }

    @Test
    @UiThreadTest
    public void aTileCanChooseRtlDuringAttachmentToAnLtrGrid() {
        final GridPatternView<Tiles> grid = grid(true);
        final Tiles tiles = new Tiles(grid);
        tiles.mRtlOnAttach = true;
        mount(grid, tiles, View.LAYOUT_DIRECTION_LTR);
        assertButton(tile(grid, 0), View.LAYOUT_DIRECTION_RTL, TILE, TILE);
        assertButton(tile(grid, 1), View.LAYOUT_DIRECTION_LTR, TILE, TILE);
    }

    @Test
    @UiThreadTest
    public void bindingAnOverlappingGroupCanReplaceTheAdapterWithAnEmptyOne() {
        final GridPatternView<Tiles> grid = grid(true);
        final Tiles tiles = new Tiles(grid);
        mount(grid, tiles, View.LAYOUT_DIRECTION_RTL);
        final Tiles empty = new Tiles(grid, 0);
        tiles.mReplacementOnBind = empty;
        grid.scrollByPixels(STEP);
        assertSame(empty, grid.getAdapter());
        grid.requestLayout();
        layout(grid);
        assertEquals(0, grid.getChildCount());
        grid.setAdapter(new Tiles(grid));
        layout(grid);
        assertGroup(grid, 0, CENTER, TILE);
    }

    @Test
    @UiThreadTest
    public void ltrAppendKeepsBothButtonsAtTheLeftAndTheSamePhysicalColumns() {
        final GridPatternView<Tiles> grid = grid(true);
        mount(grid, new Tiles(grid), View.LAYOUT_DIRECTION_LTR);
        assertEquals(STEP, grid.scrollByPixels(STEP));
        final Tile entering = assertGroup(grid, APPENDED, CENTER + STEP, TILE);
        assertEquals(1, entering.mMeasures);
    }

    private GridPatternView<Tiles> grid(final boolean vertical) {
        final int resource =
                vertical
                        ? R.layout.instrumented_overlap_pattern_vertical
                        : R.layout.instrumented_overlap_pattern_horizontal;
        final View root =
                mActivity.getLayoutInflater().inflate(resource, mActivity.content(), false);
        final GridPatternView<Tiles> grid = root.findViewById(R.id.parchment_view);
        addGroup(grid, vertical, 1);
        grid.setItemViewCacheSize(0);
        return grid;
    }

    private static void addGroup(
            final GridPatternView<Tiles> grid, final boolean vertical, final int span) {
        final int rows = vertical ? span : 1;
        final int columns = vertical ? 1 : span;
        final int row = vertical ? 0 : 1;
        final int column = vertical ? 1 : 0;
        final GridPatternItemDefinition first = new GridPatternItemDefinition(0, 0, rows, columns);
        final GridPatternItemDefinition second =
                new GridPatternItemDefinition(row, column, rows, columns);
        grid.add(Arrays.asList(first, second));
    }

    private void mount(final GridPatternView<Tiles> grid, final Tiles tiles, final int direction) {
        grid.setLayoutDirection(direction);
        grid.setAdapter(tiles);
        final boolean vertical = grid.sceneLayout().isVerticalScroll();
        final int width = vertical ? BREADTH : EXTENT;
        final int height = vertical ? EXTENT : BREADTH;
        mActivity.content().addView(grid, width, height);
        layout(grid);
        assertEquals(direction, grid.getLayoutDirection());
        assertEquals(SPACING, grid.sceneLayout().getCellSpacing());
    }

    private static void layout(final View grid) {
        final ViewGroup.LayoutParams params = grid.getLayoutParams();
        final int width = View.MeasureSpec.makeMeasureSpec(params.width, View.MeasureSpec.EXACTLY);
        final int height =
                View.MeasureSpec.makeMeasureSpec(params.height, View.MeasureSpec.EXACTLY);
        grid.measure(width, height);
        grid.layout(0, 0, params.width, params.height);
    }

    private static Tile assertGroup(
            final GridPatternView<Tiles> grid, final int first, final int start, final int extent) {
        final boolean vertical = grid.sceneLayout().isVerticalScroll();
        final int width = vertical ? TILE : extent;
        final int height = vertical ? extent : TILE;
        final Tile inherited = tile(grid, first);
        final Tile explicit = tile(grid, first + 1);
        assertEquals(grid.indexOfChild(inherited) + 1, grid.indexOfChild(explicit));
        assertEquals(vertical ? 0 : start, inherited.getLeft());
        assertEquals(vertical ? start : 0, inherited.getTop());
        assertEquals(vertical ? STEP : start, explicit.getLeft());
        assertEquals(vertical ? start : STEP, explicit.getTop());
        assertButton(explicit, View.LAYOUT_DIRECTION_LTR, width, height);
        assertButton(inherited, grid.getLayoutDirection(), width, height);
        return inherited;
    }

    private static Tile tile(final GridPatternView<Tiles> grid, final int position) {
        final Tile tile = (Tile) grid.sceneLayout().getViewForPosition(position);
        assertNotNull(tile);
        assertSame(grid.getAdapter(), tile.mTiles);
        assertSame(grid, tile.getParent());
        assertTrue(tile.isAttachedToWindow());
        assertEquals(position, tile.mPosition);
        assertEquals(position, grid.getPositionForView(tile));
        return tile;
    }

    private static void assertButton(
            final Tile tile, final int direction, final int width, final int height) {
        assertEquals(width, tile.getWidth());
        assertEquals(height, tile.getHeight());
        assertEquals(width, tile.getMeasuredWidth());
        assertEquals(height, tile.getMeasuredHeight());
        assertEquals(
                "First layout of tile " + tile.mPosition, direction, tile.mFirstLayoutDirection);
        assertEquals(direction, tile.mMeasureBeforeLayout);
        final boolean rtl = direction == View.LAYOUT_DIRECTION_RTL;
        if (rtl) assertEquals(1, tile.mAttachedMeasuresBeforeLayout);
        assertEquals(rtl ? END_PADDING : START_PADDING, tile.getPaddingLeft());
        assertEquals(rtl ? START_PADDING : END_PADDING, tile.getPaddingRight());
        final View button = tile.getChildAt(0);
        assertEquals(direction, button.getLayoutDirection());
        assertEquals(rtl ? width - START_PADDING - BUTTON : START_PADDING, button.getLeft());
    }

    private static final class Tiles extends BaseAdapter {
        private final GridPatternView<Tiles> mHost;
        private final int mCount;
        private Tiles mReplacement;
        private Tiles mReplacementOnDeselect;
        private Tiles mReplacementOnBind;
        private boolean mRtlOnAttach;
        private Tile mTarget;
        private int mTargetBinds;
        private int mLayouts;

        Tiles(final GridPatternView<Tiles> host) {
            this(host, COUNT);
        }

        Tiles(final GridPatternView<Tiles> host, final int count) {
            mHost = host;
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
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
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            assertTrue(position >= 0 && position < mCount);
            if (mReplacementOnBind != null) {
                final Tiles next = mReplacementOnBind;
                mReplacementOnBind = null;
                mHost.setAdapter(next);
            }
            final Tile tile = new Tile(this, position);
            if (position == TARGET) {
                mTargetBinds++;
                mTarget = tile;
            }
            return tile;
        }
    }

    private static final class Tile extends LinearLayout {
        private final Tiles mTiles;
        private final int mPosition;
        private int mMeasures;
        private int mAttachedMeasures;
        private int mMeasuredDirection = LAYOUT_DIRECTION_INHERIT;
        private int mFirstLayoutDirection = LAYOUT_DIRECTION_INHERIT;
        private int mMeasureBeforeLayout = LAYOUT_DIRECTION_INHERIT;
        private int mAttachedMeasuresBeforeLayout;

        Tile(final Tiles tiles, final int position) {
            super(tiles.mHost.getContext());
            mTiles = tiles;
            mPosition = position;
            if (position % LANES != 0) setLayoutDirection(LAYOUT_DIRECTION_LTR);
            setLayoutParams(
                    new ViewGroup.LayoutParams(
                            LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            setOrientation(HORIZONTAL);
            setPaddingRelative(START_PADDING, 0, END_PADDING, 0);
            addView(new Button(getContext()), BUTTON, BUTTON);
            if (position == 0 && tiles.mReplacementOnDeselect != null) setSelected(true);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (mTiles.mRtlOnAttach && mPosition == 0) setLayoutDirection(LAYOUT_DIRECTION_RTL);
        }

        @Override
        public void setSelected(final boolean selected) {
            super.setSelected(selected);
            if (selected || mPosition != 0 || !isAttachedToWindow()) return;
            if (getParent() != mTiles.mHost) return;
            final Tiles replacement = mTiles.mReplacementOnDeselect;
            if (replacement == null) return;
            mTiles.mReplacementOnDeselect = null;
            mTiles.mHost.setAdapter(replacement);
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasures++;
            mMeasuredDirection = getLayoutDirection();
            super.onMeasure(width, height);
            if (getParent() != mTiles.mHost || !isAttachedToWindow()) return;
            mAttachedMeasures++;
            final Tiles replacement = mTiles.mReplacement;
            if (replacement == null || mPosition != 0) return;
            mTiles.mReplacement = null;
            mTiles.mHost.setAdapter(replacement);
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mTiles.mLayouts++;
            if (mFirstLayoutDirection == LAYOUT_DIRECTION_INHERIT) {
                mFirstLayoutDirection = getLayoutDirection();
                mMeasureBeforeLayout = mMeasuredDirection;
                mAttachedMeasuresBeforeLayout = mAttachedMeasures;
            }
            super.onLayout(changed, left, top, right, bottom);
        }
    }
}
