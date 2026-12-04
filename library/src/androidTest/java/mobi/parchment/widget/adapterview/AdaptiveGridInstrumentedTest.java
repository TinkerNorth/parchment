// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo.CollectionInfo;
import android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class AdaptiveGridInstrumentedTest implements ActivityAction<HarnessActivity> {
    private static final int GAP = 4;
    private static final int PADDING = 4;
    private static final int ITEM_SIZE = 24;
    private static final int ITEM_COUNT = 4;
    private static final int VIEWPORT_LENGTH = 100;
    private static final int THIRD_ITEM = 2;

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
    public void verticalGridAddsAndRemovesAColumnAtThePaddedXmlThreshold() {
        final AbstractAdapterView<BaseAdapter, ?> grid =
                inflate(R.layout.instrumented_adaptive_grid_vertical);
        mActivity.content().addView(grid);
        grid.setAdapter(new StableItems(ITEM_COUNT));
        final int threshold = threeLaneThreshold();
        measureAndLayout(grid, threshold - 1, VIEWPORT_LENGTH);
        assertThirdItem(grid, 1, 0);
        assertEquals(2, collection(grid).getColumnCount());
        measureAndLayout(grid, threshold, VIEWPORT_LENGTH);
        assertThirdItem(grid, 0, 2);
        assertEquals(3, collection(grid).getColumnCount());
        measureAndLayout(grid, threshold - 1, VIEWPORT_LENGTH);
        assertThirdItem(grid, 1, 0);
        assertEquals(2, collection(grid).getColumnCount());
    }

    @UiThreadTest
    @Test
    public void horizontalGridAddsAndRemovesARowAtThePaddedXmlThreshold() {
        final AbstractAdapterView<BaseAdapter, ?> grid =
                inflate(R.layout.instrumented_adaptive_grid_horizontal);
        mActivity.content().addView(grid);
        grid.setAdapter(new StableItems(ITEM_COUNT));
        final int threshold = threeLaneThreshold();
        measureAndLayout(grid, VIEWPORT_LENGTH, threshold - 1);
        assertThirdItem(grid, 0, 1);
        assertEquals(2, collection(grid).getRowCount());
        measureAndLayout(grid, VIEWPORT_LENGTH, threshold);
        assertThirdItem(grid, 2, 0);
        assertEquals(3, collection(grid).getRowCount());
        measureAndLayout(grid, VIEWPORT_LENGTH, threshold - 1);
        assertThirdItem(grid, 0, 1);
        assertEquals(2, collection(grid).getRowCount());
    }

    @UiThreadTest
    @Test
    public void dpadDownFromTheSameFocusedItemUsesTheNewColumnCount() {
        final AbstractAdapterView<BaseAdapter, ?> grid =
                inflate(R.layout.instrumented_adaptive_grid_vertical);
        grid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        mActivity.content().addView(grid);
        grid.setAdapter(new StableItems(9));
        final int threshold = threeLaneThreshold();
        measureAndLayout(grid, threshold - 1, VIEWPORT_LENGTH);
        final View control = grid.getChildAt(1).findViewById(android.R.id.button1);
        assertTrue(control.requestFocus());
        measureAndLayout(grid, threshold, VIEWPORT_LENGTH);
        assertEquals(android.R.id.button1, grid.findFocus().getId());
        assertEquals(1, grid.getPositionForView(grid.findFocus()));
        final int down = KeyEvent.KEYCODE_DPAD_DOWN;
        assertTrue(grid.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, down)));
        grid.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, down));
        assertEquals(4, grid.getPositionForView(grid.findFocus()));
    }

    @UiThreadTest
    @Test
    public void pairedBackgroundReresolvesBandKeysEvenWhenItsBandCountStaysAtTwo() {
        final AbstractAdapterView<BaseAdapter, ?> back =
                inflate(R.layout.instrumented_adaptive_grid_vertical);
        final AbstractAdapterView<BaseAdapter, ?> front =
                inflate(R.layout.instrumented_surface_list);
        back.setAdapter(new StableItems(ITEM_COUNT));
        front.setAdapter(new StableItems(1));
        final ParallaxView host = new ParallaxView(mActivity);
        final ParallaxSceneMap sceneMap = new ParallaxSceneMap(new long[] {0}, new long[] {2});
        host.setOptions(new ParallaxOptions.Builder().sceneMap(sceneMap).build());
        host.addView(back);
        host.addView(front);
        mActivity.content().addView(host);
        final int threshold = threeLaneThreshold();
        measureAndLayout(host, threshold - 1, VIEWPORT_LENGTH);
        assertTrue("item 2 starts the second two-column band", back.getChildCount() > 0);
        measureAndLayout(host, threshold, VIEWPORT_LENGTH);
        assertEquals("item 3 now starts the second band", 0, back.getChildCount());
        measureAndLayout(host, threshold - 1, VIEWPORT_LENGTH);
        assertTrue("item 2 is a band key again", back.getChildCount() > 0);
    }

    private int threeLaneThreshold() {
        final int minimum =
                mActivity.getResources().getDimensionPixelSize(R.dimen.instrumented_min_lane_size);
        return 2 * PADDING + 3 * minimum + 2 * GAP;
    }

    private AbstractAdapterView<BaseAdapter, ?> inflate(final int resource) {
        final View view =
                mActivity.getLayoutInflater().inflate(resource, mActivity.content(), false);
        return view.findViewById(R.id.parchment_view);
    }

    private static void measureAndLayout(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static CollectionInfo collection(final View view) {
        return view.createAccessibilityNodeInfo().getCollectionInfo();
    }

    private static void assertThirdItem(
            final AbstractAdapterView<BaseAdapter, ?> grid, final int row, final int column) {
        final View item = grid.getChildAt(THIRD_ITEM);
        assertEquals(THIRD_ITEM, grid.getPositionForView(item));
        final CollectionItemInfo info = item.createAccessibilityNodeInfo().getCollectionItemInfo();
        assertEquals(row, info.getRowIndex());
        assertEquals(column, info.getColumnIndex());
        final View first = grid.getChildAt(0);
        assertEquals(ITEM_SIZE, item.getWidth());
        assertEquals(ITEM_SIZE, item.getHeight());
        assertEquals(row == 0, item.getTop() == first.getTop());
        assertEquals(column == 0, item.getLeft() == first.getLeft());
    }

    private static final class StableItems extends BaseAdapter {
        private final int mCount;

        StableItems(final int count) {
            mCount = count;
        }

        @Override
        public int getCount() {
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            if (reusable != null) return reusable;
            final FrameLayout item = new FrameLayout(parent.getContext());
            item.setLayoutParams(new ViewGroup.LayoutParams(ITEM_SIZE, ITEM_SIZE));
            final View control = new View(parent.getContext());
            control.setId(android.R.id.button1);
            control.setFocusableInTouchMode(true);
            item.addView(control);
            return item;
        }
    }
}
