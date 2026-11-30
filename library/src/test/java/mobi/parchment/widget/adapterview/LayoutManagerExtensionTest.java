// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ArrayAdapter;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class LayoutManagerExtensionTest {
    private OrderedList mList;

    @Before
    public void attachCustomLayoutManager() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mList = new OrderedList(activity);
        mList.setAdapter(
                new ArrayAdapter<>(
                        activity,
                        android.R.layout.simple_list_item_1,
                        Arrays.asList(
                                "first", "second", "third", "fourth", "fifth", "sixth", "seventh",
                                "eighth", "ninth", "tenth")));
        activity.setContentView(mList);
        final int size = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY);
        mList.measure(size, size);
        mList.layout(0, 0, 300, 300);
    }

    @Test
    public void normalWidgetTraversalCallsThePublicLayoutOverride() {
        assertThat(mList.mManager.mLayouts).isPositive();
    }

    @Test
    public void appendingCellsUsesTheCustomChildDrawOrder() {
        final int count = mList.getChildCount();
        assertThat(count).isGreaterThan(1);
        assertThat(mList.getPositionForView(mList.getChildAt(0))).isEqualTo(count - 1);
        assertThat(mList.getPositionForView(mList.getChildAt(count - 1))).isZero();
    }

    @Test
    public void scrollingRetainedCustomCellsRunsTheirLayoutPolicy() {
        final View first = mList.mManager.getViewForPosition(0);
        mList.dragBy(12);
        assertThat(first.getTop()).isEqualTo(-12);
        assertThat(first.getTag()).isEqualTo(first.getTop());
    }

    private static final class OrderedList extends ListView<ArrayAdapter<String>> {
        private OrderedLayout mManager;
        private ChildTouchGestureListener mGestures;

        private void dragBy(final int distance) {
            final MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 100, 100, 0);
            final MotionEvent move = MotionEvent.obtain(0, 10, MotionEvent.ACTION_MOVE, 100, 20, 0);
            mGestures.onDown(down);
            mGestures.onScroll(down, move, 0, distance);
            onAnimationFrame();
            down.recycle();
            move.recycle();
        }

        private OrderedList(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager views = new AdapterViewManager();
            mManager = new OrderedLayout(this, views);
            final AdapterViewInitializer<View> initializer =
                    createAdapterViewInitializer(context, false, views, mManager, true, null, 0);
            mGestures = initializer.getChildTouchListener();
            return initializer;
        }
    }

    private static final class OrderedLayout extends ListLayoutManager {
        private int mLayouts;

        private OrderedLayout(final OrderedList list, final AdapterViewManager views) {
            super(
                    list,
                    list,
                    views,
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.start,
                            true,
                            0,
                            false,
                            false,
                            true));
        }

        @Override
        public void layout(
                final AdapterViewHandler host,
                final Animation animation,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mLayouts++;
            super.layout(host, animation, left, top, right, bottom);
        }

        @Override
        public void layoutCell(
                final View view,
                final int start,
                final int end,
                final int position,
                final int breadth,
                final int spacing) {
            super.layoutCell(view, start, end, position, breadth, spacing);
            view.setTag(start);
        }

        @Override
        protected int getDrawPosition(final List<View> cells, final int drawCellPosition) {
            return 0;
        }
    }
}
