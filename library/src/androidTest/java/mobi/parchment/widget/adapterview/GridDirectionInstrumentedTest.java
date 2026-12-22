// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class GridDirectionInstrumentedTest implements ActivityAction<HarnessActivity> {
    private static final int LTR = View.LAYOUT_DIRECTION_LTR;
    private static final int RTL = View.LAYOUT_DIRECTION_RTL;
    private static final int LTR_EXTENT = 96;
    private static final int FIXED = 108;
    private static final int RTL_EXTENT = 120;
    private static final int LANE = 120;
    private static final int GAP = 4;
    private static final int VIEWPORT = 180;
    private static final int CLIP = 9;
    private static final int START_PADDING = 7;
    private static final int END_PADDING = 19;
    private static final int BUTTON = 32;
    private static final int COUNT = 64;
    private static final int CACHE = 8;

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
    public void verticalRtlUsesTheTallerSecondItemBeforeStartingTheNextRow() {
        checkEntry(true, false, RTL);
    }

    @Test
    @UiThreadTest
    public void horizontalRtlUsesTheWiderSecondItemAndKeepsPhysicalOrder() {
        checkEntry(false, false, RTL);
    }

    @Test
    @UiThreadTest
    public void verticalLtrKeepsTheExplicitRtlItemAsTheTallest() {
        checkEntry(true, false, LTR);
    }

    @Test
    @UiThreadTest
    public void horizontalLtrKeepsTheExplicitRtlItemAsTheWidest() {
        checkEntry(false, false, LTR);
    }

    @Test
    @UiThreadTest
    public void verticalRtlMeasuresOneAndTwoColumnItemsInTheirOwnSlots() {
        checkEntry(true, true, RTL);
    }

    @Test
    @UiThreadTest
    public void horizontalRtlMeasuresOneAndTwoRowItemsInTheirOwnSlots() {
        checkEntry(false, true, RTL);
    }

    private void checkEntry(final boolean vertical, final boolean spans, final int direction) {
        final GridView<Items> grid = mount(vertical, spans, direction);
        assertWindow(grid, 0, direction, 0, 1, 4);
        assertEquals(CLIP, grid.scrollByPixels(CLIP));
        assertWindow(grid, 0, direction, -CLIP, 1, 4);
        assertEquals(-CLIP, grid.scrollByPixels(-CLIP));
        assertWindow(grid, 0, direction, 0, 1, 4);
    }

    @Test
    @UiThreadTest
    public void retainedRowsChangeTheirTallestMemberTwiceWithoutRebinding() {
        checkFlip(true, false);
    }

    @Test
    @UiThreadTest
    public void retainedSpanningColumnsChangeTheirWidestMemberTwiceWithoutRebinding() {
        checkFlip(false, true);
    }

    private void checkFlip(final boolean vertical, final boolean spans) {
        final GridView<Items> grid = mount(vertical, spans, LTR);
        final Item inherited = item(grid, 1);
        assertEquals(CLIP, grid.scrollByPixels(CLIP));
        assertWindow(grid, 0, LTR, -CLIP, 1, 4);
        grid.setLayoutDirection(RTL);
        layout(grid);
        assertSame(inherited, item(grid, 1));
        assertWindow(grid, 0, RTL, -CLIP, 2, 4);
        grid.setLayoutDirection(LTR);
        layout(grid);
        assertSame(inherited, item(grid, 1));
        assertWindow(grid, 0, LTR, -CLIP, 3, 4);
    }

    @Test
    @UiThreadTest
    public void cachedSpanningRowReturnsTallerInRtlWithoutRebinding() {
        checkReturn(true, true, LTR, RTL);
    }

    @Test
    @UiThreadTest
    public void cachedColumnReturnsNarrowerInLtrWithoutRebinding() {
        checkReturn(false, false, RTL, LTR);
    }

    private void checkReturn(
            final boolean vertical, final boolean spans, final int from, final int to) {
        final GridView<Items> grid = mount(vertical, spans, from);
        grid.setItemViewCacheSize(CACHE);
        final Item cached = item(grid, 1);
        assertWindow(grid, 0, from, 0, 1, 4);
        final int forward = bandExtent(from) + GAP;
        assertEquals(forward, grid.scrollByPixels(forward));
        assertWindow(grid, 2, from, 0, 1, 6);
        assertNull(cached.getParent());
        assertSame(cached, grid.sceneLayout().getAdapterViewManager().peekBoundView(1));

        grid.setLayoutDirection(to);
        layout(grid);
        assertWindow(grid, 2, to, 0, 2, 6);
        assertEquals(1, cached.mMeasures);
        final int back = CLIP - bandExtent(to) - GAP;
        assertEquals(back, grid.scrollByPixels(back));
        assertSame(cached, item(grid, 1));
        assertWindow(grid, 0, to, -CLIP, 2, 6);
    }

    private GridView<Items> mount(
            final boolean vertical, final boolean spans, final int direction) {
        return mount(vertical, spans, direction, COUNT);
    }

    @Test
    @UiThreadTest
    public void partialLastRowCentersItsOnlyItemAndMeasuresItOnceInRtl() {
        final GridView<Items> grid = mount(true, false, RTL, 3);
        assertEquals(3, grid.getChildCount());
        assertEquals(3, grid.getAdapter().mBinds);
        final Item tail = item(grid, 2);
        assertEquals(1, tail.mMeasures);
        assertItem(tail, RTL, RTL_EXTENT + GAP, (LANE + GAP) / 2, RTL_EXTENT, LANE);
    }

    private GridView<Items> mount(
            final boolean vertical, final boolean spans, final int direction, final int count) {
        final int resource =
                vertical
                        ? R.layout.instrumented_adaptive_grid_vertical
                        : R.layout.instrumented_adaptive_grid_horizontal;
        final View root =
                mActivity.getLayoutInflater().inflate(resource, mActivity.content(), false);
        final GridView<Items> grid = root.findViewById(R.id.parchment_view);
        final int lanes = spans ? 3 : 2;
        final int breadth = lanes * LANE + (lanes - 1) * GAP;
        final Items items = new Items(vertical, direction == RTL ? LTR : RTL, count);
        grid.setPadding(0, 0, 0, 0);
        grid.setFixedLaneCount(lanes);
        grid.setLayoutDirection(direction);
        if (spans) grid.setSpanSizeLookup(items);
        grid.setAdapter(items);
        mActivity
                .content()
                .addView(grid, vertical ? breadth : VIEWPORT, vertical ? VIEWPORT : breadth);
        layout(grid);
        assertTrue(grid.isAttachedToWindow());
        assertEquals(vertical, grid.sceneLayout().isVerticalScroll());
        assertEquals(lanes, grid.getResolvedLaneCount());
        return grid;
    }

    private static void layout(final View view) {
        final ViewGroup.LayoutParams params = view.getLayoutParams();
        view.measure(
                View.MeasureSpec.makeMeasureSpec(params.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(params.height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, params.width, params.height);
    }

    private static int bandExtent(final int direction) {
        return direction == RTL ? RTL_EXTENT : FIXED;
    }

    private static Item item(final GridView<Items> grid, final int position) {
        final Item item = (Item) grid.sceneLayout().getViewForPosition(position);
        assertNotNull("Missing item " + position, item);
        assertTrue(item.isAttachedToWindow());
        assertSame(grid, item.getParent());
        assertEquals(position, grid.getPositionForView(item));
        assertEquals(position, item.mPosition);
        return item;
    }

    private static void assertWindow(
            final GridView<Items> grid,
            final int first,
            final int direction,
            final int start,
            final int inheritedMeasures,
            final int binds) {
        assertEquals(direction, grid.getLayoutDirection());
        assertEquals(4, grid.getChildCount());
        assertEquals(binds, grid.getAdapter().mBinds);
        final int band = bandExtent(direction);
        for (int index = 0; index < 4; index++) {
            final int position = first + index;
            final Item item = item(grid, position);
            final boolean fixed = index % 2 == 0;
            final int extent = fixed ? FIXED : direction == RTL ? RTL_EXTENT : LTR_EXTENT;
            final int resolved = fixed ? grid.getAdapter().mOverride : direction;
            final boolean wideFirst = position / 2 % 2 == 0;
            final boolean spans = grid.getResolvedLaneCount() == 3;
            final int breadth = spans && fixed == wideFirst ? 2 * LANE + GAP : LANE;
            final int lane = fixed ? 0 : (spans && wideFirst ? 2 : 1) * (LANE + GAP);
            final int edge = start + index / 2 * (band + GAP);
            // The XML's default top gravity centers the shorter item horizontally.
            final int aligned = item.mVertical ? edge : edge + (band - extent) / 2;
            assertEquals("Measures for " + position, fixed ? 1 : inheritedMeasures, item.mMeasures);
            assertItem(item, resolved, aligned, lane, extent, breadth);
        }
    }

    private static void assertItem(
            final Item item,
            final int direction,
            final int start,
            final int lane,
            final int extent,
            final int breadth) {
        final String label = "Item " + item.mPosition;
        final boolean rtl = direction == RTL;
        final int width = item.mVertical ? breadth : extent;
        final int height = item.mVertical ? extent : breadth;
        final int slot = View.MeasureSpec.makeMeasureSpec(breadth, View.MeasureSpec.EXACTLY);
        final int length =
                extent == FIXED
                        ? View.MeasureSpec.makeMeasureSpec(FIXED, View.MeasureSpec.EXACTLY)
                        : View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        assertEquals(label + " during measure", direction, item.mMeasuredDirection);
        assertEquals(label + " width spec", item.mVertical ? slot : length, item.mWidthSpec);
        assertEquals(label + " height spec", item.mVertical ? length : slot, item.mHeightSpec);
        assertEquals(label, direction, item.getLayoutDirection());
        assertEquals(label, width, item.getMeasuredWidth());
        assertEquals(label, height, item.getMeasuredHeight());
        assertEquals(label, width, item.getWidth());
        assertEquals(label, height, item.getHeight());
        assertEquals(label, item.mVertical ? lane : start, item.getLeft());
        assertEquals(label, item.mVertical ? start : lane, item.getTop());
        assertEquals(label, rtl ? END_PADDING : START_PADDING, item.getPaddingLeft());
        assertEquals(label, rtl ? START_PADDING : END_PADDING, item.getPaddingRight());
        final int first = rtl ? width - START_PADDING - BUTTON : START_PADDING;
        assertEquals(label, direction, item.getChildAt(0).getLayoutDirection());
        assertEquals(label, LTR, item.getChildAt(1).getLayoutDirection());
        assertEquals(label, first, item.getChildAt(0).getLeft());
        assertEquals(label, rtl ? first - BUTTON : first + BUTTON, item.getChildAt(1).getLeft());
    }

    private static final class Items extends BaseAdapter implements GridSpanSizeLookup {
        private final boolean mVertical;
        private final int mOverride;
        private final int mCount;
        private int mBinds;

        Items(final boolean vertical, final int override, final int count) {
            mVertical = vertical;
            mOverride = override;
            mCount = count;
        }

        @Override
        public int getSpanSize(final int position, final int laneCount) {
            return position % 4 == 0 || position % 4 == 3 ? 2 : 1;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final Item item =
                    recycled == null ? new Item(parent.getContext(), mVertical) : (Item) recycled;
            final boolean fixed = position % 2 == 0 && position + 1 < mCount;
            final int extent = fixed ? FIXED : ViewGroup.LayoutParams.WRAP_CONTENT;
            final int fill = ViewGroup.LayoutParams.MATCH_PARENT;
            item.mPosition = position;
            item.setLayoutDirection(fixed ? mOverride : View.LAYOUT_DIRECTION_INHERIT);
            item.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            mVertical ? fill : extent, mVertical ? extent : fill));
            mBinds++;
            return item;
        }
    }

    private static final class Item extends LinearLayout {
        private final boolean mVertical;
        private int mPosition;
        private int mMeasures;
        private int mMeasuredDirection = LAYOUT_DIRECTION_INHERIT;
        private int mWidthSpec;
        private int mHeightSpec;

        Item(final Context context, final boolean vertical) {
            super(context);
            mVertical = vertical;
            setOrientation(HORIZONTAL);
            setPaddingRelative(START_PADDING, 0, END_PADDING, 0);
            addView(new Button(context), BUTTON, BUTTON);
            final Button explicit = new Button(context);
            explicit.setLayoutDirection(LTR);
            addView(explicit, BUTTON, BUTTON);
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasures++;
            mMeasuredDirection = getLayoutDirection();
            mWidthSpec = width;
            mHeightSpec = height;
            final int desired = mMeasuredDirection == RTL ? RTL_EXTENT : LTR_EXTENT;
            final int extent = resolveSize(desired, mVertical ? height : width);
            final int exact = MeasureSpec.makeMeasureSpec(extent, MeasureSpec.EXACTLY);
            super.onMeasure(mVertical ? width : exact, mVertical ? exact : height);
        }
    }
}
