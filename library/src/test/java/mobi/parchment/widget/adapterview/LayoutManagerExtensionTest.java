// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.database.DataSetObserver;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ArrayAdapter;
import java.util.ArrayList;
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
                        new ArrayList<>(
                                Arrays.asList(
                                        "first", "second", "third", "fourth", "fifth", "sixth",
                                        "seventh", "eighth", "ninth", "tenth"))));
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
    public void hostSelectionCallsThePublicOverrideWithoutDispatchingToClientHelpers() {
        final OrderedLayout layout = mList.mManager;
        final long request = layout.selectionRequest();
        layout.selectFromHost(2, mList, request);
        assertThat(layout.mRequestedPosition).isEqualTo(2);
        mList.setSelection(4);
        assertThat(layout.mRequestedPosition).isEqualTo(4);
        assertThat(layout.mClientSelections).isEqualTo(1);
        assertThat(layout.selectionRequest()).isEqualTo(request + 1);
    }

    @Test
    public void appendingCellsUsesTheCustomChildDrawOrder() {
        final int count = mList.getChildCount();
        assertThat(count).isGreaterThan(1);
        assertThat(mList.getPositionForView(mList.getChildAt(0))).isEqualTo(count - 1);
        assertThat(mList.getPositionForView(mList.getChildAt(count - 1))).isZero();
    }

    @Test
    public void plainChildDrawSkipsMotionAndPinnedHeadingQueries() {
        final View child = mList.mManager.getViewForPosition(0);
        final int countQueries = mList.mChildCountQueries;
        final int headingQueries = mList.mManager.mHeadingQueries;
        mList.drawChild(new Canvas(), child, 0L);
        assertThat(mList.mChildCountQueries).isEqualTo(countQueries);
        assertThat(mList.mManager.mHeadingQueries).isEqualTo(headingQueries);
    }

    @Test
    public void offsetChildDrawConsultsTheCustomPinnedHeading() {
        final AbstractAdapterView<?, ?> host = mList;
        final View heading = mList.mManager.getViewForPosition(0);
        mList.mManager.mHeading = heading;
        host.mFramePipeline.setSubpixelOffset(0.25f);
        mList.drawChild(new Canvas(), heading, 0L);
        assertThat(mList.mManager.mHeadingOffset).isEqualTo(0.25f);
    }

    @Test
    public void scrollingRetainedCustomCellsRunsTheirLayoutPolicy() {
        final View first = mList.mManager.getViewForPosition(0);
        mList.dragBy(12);
        assertThat(first.getTop()).isEqualTo(-12);
        assertThat(first.getTag()).isEqualTo(first.getTop());
    }

    @Test
    public void changedReevaluatesTheEmptyViewWhenTheLayoutCallsItsChangeHookDirectly() {
        checkEmptyView(false);
    }

    @Test
    public void invalidatedReevaluatesTheEmptyViewWhenTheLayoutCallsItsChangeHookDirectly() {
        checkEmptyView(true);
    }

    private void checkEmptyView(final boolean invalidated) {
        final View empty = new View(mList.getContext());
        mList.setEmptyView(empty);
        assertThat(empty.getVisibility()).isEqualTo(View.GONE);
        final ArrayAdapter<String> adapter = mList.getAdapter();
        adapter.setNotifyOnChange(false);
        adapter.clear();
        if (invalidated) adapter.notifyDataSetInvalidated();
        else adapter.notifyDataSetChanged();
        assertThat(mList.mManager.mNotifications).isEqualTo(1);
        assertThat(empty.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(mList.getVisibility()).isEqualTo(View.GONE);
    }

    @Test
    public void stoppingLayoutObservationLeavesTheAttachedViewListening() {
        final OrderedLayout layout = mList.mManager;
        final AdapterViewManager manager = layout.getAdapterViewManager();
        final ArrayAdapter<String> adapter = mList.getAdapter();
        final View empty = new View(mList.getContext());
        mList.setEmptyView(empty);
        manager.unregisterDataSetObserver(layout);
        manager.unregisterDataSetObserver(layout);
        adapter.clear();
        assertThat(layout.mNotifications).isZero();
        assertThat(empty.getVisibility()).isEqualTo(View.VISIBLE);

        layout.listenForDataSetChanges();
        manager.registerDataSetObserver(layout);
        layout.listenForDataSetChanges();
        adapter.add("again");
        assertThat(layout.mNotifications).isEqualTo(1);
        assertThat(empty.getVisibility()).isEqualTo(View.GONE);
    }

    @Test
    public void aDirectLayoutObserverCanStopAndResumeAcrossAdapterReplacement() {
        final AdapterViewManager manager = new AdapterViewManager();
        final OrderedLayout layout = new OrderedLayout(mList, manager);
        final ArrayAdapter<String> first = mList.getAdapter();
        final ArrayAdapter<String> next =
                new ArrayAdapter<>(mList.getContext(), android.R.layout.simple_list_item_1);
        manager.setAdapter(first);
        manager.registerDataSetObserver(layout);
        layout.listenForDataSetChanges();
        first.notifyDataSetChanged();
        assertThat(layout.mNotifications).isEqualTo(1);
        layout.destroy();
        first.notifyDataSetInvalidated();
        manager.setAdapter(next);
        next.notifyDataSetChanged();
        assertThat(layout.mNotifications).isEqualTo(1);
        layout.listenForDataSetChanges();
        first.notifyDataSetChanged();
        assertThat(layout.mNotifications).isEqualTo(1);
        next.notifyDataSetInvalidated();
        assertThat(layout.mNotifications).isEqualTo(2);
        manager.unregisterDataSetObserver(layout);
        next.notifyDataSetChanged();
        assertThat(layout.mNotifications).isEqualTo(2);
    }

    @Test
    public void clientObserverLookupCanPauseTheLayout() {
        final OrderedLayout layout = mList.mManager;
        final AdapterViewManager manager = layout.getAdapterViewManager();
        manager.unregisterDataSetObserver(layout.observerFor(layout));
        mList.getAdapter().notifyDataSetChanged();
        assertThat(layout.mNotifications).isZero();
        manager.registerDataSetObserver(layout.observerFor(layout));
        mList.getAdapter().notifyDataSetChanged();
        assertThat(layout.mNotifications).isEqualTo(1);
    }

    @Test
    public void clientObserverHelpersRemainIndependent() {
        final CustomManager manager = new CustomManager();
        final OrderedLayout layout = new OrderedLayout(mList, manager);
        manager.setAdapter(mList.getAdapter());
        manager.updateRegistration(layout.observer(), false);
        mList.getAdapter().notifyDataSetChanged();
        assertThat(layout.mNotifications).isZero();
        manager.updateRegistration(layout.observer(), true);
        mList.getAdapter().notifyDataSetChanged();
        assertThat(layout.mNotifications).isEqualTo(1);
        manager.setAdapter(null);
    }

    private static final class CustomManager extends AdapterViewManager {
        void updateRegistration(final DataSetObserver observer, final boolean listen) {
            if (listen) registerDataSetObserver(observer);
            else unregisterDataSetObserver(observer);
        }

        @Override
        public void registerDataSetObserver(final DataSetObserver observer) {
            assertThat(observer).isInstanceOf(OrderedLayout.class);
            super.registerDataSetObserver(observer);
        }

        @Override
        public void unregisterDataSetObserver(final DataSetObserver observer) {
            assertThat(observer).isInstanceOf(OrderedLayout.class);
            super.unregisterDataSetObserver(observer);
        }
    }

    private static final class OrderedList extends ListView<ArrayAdapter<String>> {
        private OrderedLayout mManager;
        private ChildTouchGestureListener mGestures;
        private int mChildCountQueries;

        @Override
        public int getChildCount() {
            mChildCountQueries++;
            return super.getChildCount();
        }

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
        private int mNotifications;
        private int mRequestedPosition;
        private int mClientSelections;
        private long mClientRequest;
        private int mHeadingQueries;
        private View mHeading;
        private float mHeadingOffset;

        @Override
        protected View getPinnedHeading() {
            mHeadingQueries++;
            return mHeading;
        }

        @Override
        protected float getPinnedHeadingVisualDelta(final float renderOffset) {
            mHeadingOffset = renderOffset;
            return 0f;
        }

        long selectionRequest() {
            return selectionRequest(this);
        }

        long selectionRequest(final LayoutManager<?> layout) {
            assertThat(layout).isSameAs(this);
            return ++mClientRequest;
        }

        void selectFromHost(final int position, final AdapterViewHandler host, final long request) {
            selectFromHost(this, position, host, request);
        }

        void selectFromHost(
                final LayoutManager<?> layout,
                final int position,
                final AdapterViewHandler host,
                final long request) {
            mClientSelections++;
            if (request == mClientRequest) layout.setSelected(position, host);
        }

        @Override
        public void setSelected(final int position, final AdapterViewHandler host) {
            mRequestedPosition = position;
            super.setSelected(position, host);
        }

        DataSetObserver observer() {
            return this;
        }

        public DataSetObserver observerFor(final LayoutManager<?> target) {
            return target;
        }

        @Override
        public void onChanged() {
            mNotifications++;
            onDataSetChanged();
        }

        @Override
        public void onInvalidated() {
            mNotifications++;
            onDataSetChanged();
        }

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
