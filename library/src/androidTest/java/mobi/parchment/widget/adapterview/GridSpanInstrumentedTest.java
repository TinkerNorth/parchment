// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo.CollectionInfo;
import android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.foldable.FoldHingeBounds;
import mobi.parchment.widget.foldable.HingeSpanPolicy;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class GridSpanInstrumentedTest implements ActivityAction<HarnessActivity> {
    private static final int GAP = 4;
    private static final int PADDING = 4;
    private static final int ITEM_LENGTH = 24;
    private static final int VIEWPORT_LENGTH = 200;
    private static final int FULL_BAND = Integer.MAX_VALUE;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivityRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private HarnessActivity mActivity;

    @Before
    public void findActivity() {
        mActivityRule.getScenario().onActivity(this);
    }

    @Override
    public void perform(final HarnessActivity activity) {
        mActivity = activity;
    }

    @UiThreadTest
    @Test
    public void verticalGridUsesTheSameColumnSpansForPixelsNodesAndDpad() {
        final GridView<BaseAdapter> grid = gallery(true);
        grid.setFixedLaneCount(3);
        measure(grid, breadth(3), VIEWPORT_LENGTH);
        final CollectionInfo collection = grid.createAccessibilityNodeInfo().getCollectionInfo();
        assertEquals(5, collection.getRowCount());
        assertEquals(3, collection.getColumnCount());
        final View heading = item(grid, 0);
        final View feature = item(grid, 1);
        final View print = item(grid, 2);
        assertEquals(breadth(3) - 2 * PADDING, heading.getWidth());
        assertEquals(2 * print.getWidth() + GAP, feature.getWidth());
        assertEquals(feature.getRight() + GAP, print.getLeft());
        assertEquals(feature.getTop(), print.getTop());
        assertTrue(item(grid, 3).getTop() < item(grid, 4).getTop());
        assertNode(heading, 0, 0, 1, 3);
        assertNode(feature, 1, 0, 1, 2);
        assertNode(print, 1, 2, 1, 1);
        assertNode(item(grid, 4), 3, 0, 1, 3);
        assertNode(item(grid, 5), 4, 0, 1, 1);
        assertTrue(feature.requestFocus());
        press(grid, KeyEvent.KEYCODE_DPAD_RIGHT, 2);
        press(grid, KeyEvent.KEYCODE_DPAD_UP, 0);
    }

    @UiThreadTest
    @Test
    public void horizontalGridUsesTheSameRowSpansForPixelsNodesAndDpad() {
        final GridView<BaseAdapter> grid = gallery(false);
        grid.setFixedLaneCount(3);
        measure(grid, VIEWPORT_LENGTH, breadth(3));
        final CollectionInfo collection = grid.createAccessibilityNodeInfo().getCollectionInfo();
        assertEquals(3, collection.getRowCount());
        assertEquals(5, collection.getColumnCount());
        final View heading = item(grid, 0);
        final View feature = item(grid, 1);
        final View print = item(grid, 2);
        assertEquals(breadth(3) - 2 * PADDING, heading.getHeight());
        assertEquals(2 * print.getHeight() + GAP, feature.getHeight());
        assertEquals(feature.getBottom() + GAP, print.getTop());
        assertEquals(feature.getLeft(), print.getLeft());
        assertTrue(item(grid, 3).getLeft() < item(grid, 4).getLeft());
        assertNode(heading, 0, 0, 3, 1);
        assertNode(feature, 0, 1, 2, 1);
        assertNode(print, 2, 1, 1, 1);
        assertNode(item(grid, 4), 0, 3, 3, 1);
        assertNode(item(grid, 5), 0, 4, 1, 1);
        assertTrue(feature.requestFocus());
        press(grid, KeyEvent.KEYCODE_DPAD_DOWN, 2);
        press(grid, KeyEvent.KEYCODE_DPAD_LEFT, 0);
    }

    @UiThreadTest
    @Test
    public void adaptiveResizeKeepsFocusOnThePrintThatJoinsTheFeaturedRow() {
        final GridView<BaseAdapter> grid = gallery(true);
        measure(grid, breadth(2), VIEWPORT_LENGTH);
        final View print = item(grid, 2);
        assertNode(print, 2, 0, 1, 1);
        assertTrue(print.requestFocus());
        measure(grid, breadth(3), VIEWPORT_LENGTH);
        assertEquals(2, grid.getPositionForView(grid.findFocus()));
        assertNode(grid.findFocus(), 1, 2, 1, 1);
        press(grid, KeyEvent.KEYCODE_DPAD_LEFT, 1);
        measure(grid, breadth(1), VIEWPORT_LENGTH);
        assertEquals(1, grid.getPositionForView(grid.findFocus()));
        assertNode(grid.findFocus(), 1, 0, 1, 1);
        assertNode(item(grid, 0), 0, 0, 1, 1);
    }

    @UiThreadTest
    @Test
    public void wrappedGridKeepsPaneBoundsAndDpadTargetsWhenTheOfferShrinks() {
        final FrameLayout host = new FrameLayout(mActivity);
        mActivity.content().addView(host);
        final GridView<BaseAdapter> grid =
                new GridView<>(mActivity, Orientation.vertical, SnapPosition.start);
        grid.setFixedLaneCount(4);
        grid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        grid.setFoldHingeBounds(
                new FoldHingeBounds(new Rect(480, 0, 520, VIEWPORT_LENGTH), true, true));
        final PaneItems items = new PaneItems();
        grid.setSpanSizeLookup(items);
        grid.setAdapter(items);
        host.addView(
                grid, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);

        measure(host, 1000, VIEWPORT_LENGTH);
        assertPanePair(grid, 2);
        assertTrue(item(grid, 0).requestFocus());
        press(grid, KeyEvent.KEYCODE_DPAD_RIGHT, 1);

        measure(host, 760, VIEWPORT_LENGTH);
        assertPanePair(grid, 3);
        assertTrue(item(grid, 1).hasFocus());
        press(grid, KeyEvent.KEYCODE_DPAD_LEFT, 0);
    }

    private static void assertPanePair(final GridView<BaseAdapter> grid, final int leftLanes) {
        assertEquals(760, grid.getWidth());
        final View left = item(grid, 0);
        final View right = item(grid, 1);
        assertEquals(0, left.getLeft());
        assertEquals(480, left.getRight());
        assertEquals(520, right.getLeft());
        assertEquals(grid.getWidth(), right.getRight());
        assertEquals(left.getTop(), right.getTop());
        assertNode(left, 0, 0, 1, leftLanes);
        assertNode(right, 0, leftLanes, 1, 1);
    }

    @UiThreadTest
    @Test
    public void pairedBackgroundResolvesNewBandKeysAfterASameCountSpanChange() {
        final GridView<BaseAdapter> back = inflateGrid(true);
        back.setFixedLaneCount(3);
        final Items items = new Items(true, 1, 1, 1, 1);
        back.setAdapter(items);
        back.setSpanSizeLookup(items);
        final View inflated =
                mActivity
                        .getLayoutInflater()
                        .inflate(R.layout.instrumented_surface_list, mActivity.content(), false);
        final AbstractAdapterView<BaseAdapter, ?> front =
                inflated.findViewById(R.id.parchment_view);
        front.setAdapter(new Items(true, 1));
        final ParallaxView host = new ParallaxView(mActivity);
        final ParallaxSceneMap sceneMap = new ParallaxSceneMap(new long[] {0}, new long[] {2});
        host.setOptions(new ParallaxOptions.Builder().sceneMap(sceneMap).build());
        host.addView(back);
        host.addView(front);
        mActivity.content().addView(host);
        measure(host, breadth(3), VIEWPORT_LENGTH);
        assertEquals(0, back.getChildCount());
        items.changeSpan(0, 2);
        measure(host, breadth(3), VIEWPORT_LENGTH);
        assertTrue("item 2 now starts the second band", back.getChildCount() > 0);
        assertNode(item(back, 2), 1, 0, 1, 1);
        items.changeSpan(0, 1);
        measure(host, breadth(3), VIEWPORT_LENGTH);
        assertEquals(0, back.getChildCount());
    }

    private GridView<BaseAdapter> gallery(final boolean vertical) {
        final GridView<BaseAdapter> grid = inflateGrid(vertical);
        mActivity.content().addView(grid);
        final Items items = new Items(vertical, FULL_BAND, 2, 1, 1, FULL_BAND, 1);
        grid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        grid.setSpanSizeLookup(items);
        grid.setAdapter(items);
        return grid;
    }

    private GridView<BaseAdapter> inflateGrid(final boolean vertical) {
        final int layout =
                vertical
                        ? R.layout.instrumented_adaptive_grid_vertical
                        : R.layout.instrumented_adaptive_grid_horizontal;
        final View inflated =
                mActivity.getLayoutInflater().inflate(layout, mActivity.content(), false);
        return inflated.findViewById(R.id.parchment_view);
    }

    private int breadth(final int lanes) {
        final int minimum =
                mActivity.getResources().getDimensionPixelSize(R.dimen.instrumented_min_lane_size);
        return 2 * PADDING + lanes * minimum + (lanes - 1) * GAP;
    }

    private static void measure(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static View item(final GridView<BaseAdapter> grid, final int position) {
        for (int index = 0; index < grid.getChildCount(); index++) {
            final View child = grid.getChildAt(index);
            if (grid.getPositionForView(child) == position) return child;
        }
        throw new AssertionError("missing adapter position " + position);
    }

    private static void assertNode(
            final View item, final int row, final int column, final int rows, final int columns) {
        final CollectionItemInfo info = item.createAccessibilityNodeInfo().getCollectionItemInfo();
        assertEquals(row, info.getRowIndex());
        assertEquals(column, info.getColumnIndex());
        assertEquals(rows, info.getRowSpan());
        assertEquals(columns, info.getColumnSpan());
    }

    private static void press(final GridView<BaseAdapter> grid, final int key, final int target) {
        assertTrue(grid.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key)));
        grid.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
        assertEquals(target, grid.getPositionForView(grid.findFocus()));
    }

    private static final class PaneItems extends Items {
        PaneItems() {
            super(true, FULL_BAND, 1);
        }

        @NonNull
        @Override
        public HingeSpanPolicy getHingeSpanPolicy(final int position, final int laneCount) {
            return position == 0 ? HingeSpanPolicy.LEFT_PANE_ONLY : HingeSpanPolicy.RIGHT_PANE_ONLY;
        }
    }

    private static class Items extends BaseAdapter implements GridSpanSizeLookup {
        private final boolean mVertical;
        private final int[] mSpans;

        Items(final boolean vertical, final int... spans) {
            mVertical = vertical;
            mSpans = spans;
        }

        void changeSpan(final int position, final int span) {
            mSpans[position] = span;
            notifyDataSetChanged();
        }

        @Override
        public int getSpanSize(final int position, final int laneCount) {
            return Math.min(mSpans[position], laneCount);
        }

        @Override
        public int getCount() {
            return mSpans.length;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            if (reusable != null) return reusable;
            final View item = new View(parent.getContext());
            final int fill = ViewGroup.LayoutParams.MATCH_PARENT;
            final int width = mVertical ? fill : ITEM_LENGTH;
            final int height = mVertical ? ITEM_LENGTH : fill;
            item.setLayoutParams(new ViewGroup.LayoutParams(width, height));
            item.setFocusableInTouchMode(true);
            return item;
        }
    }
}
