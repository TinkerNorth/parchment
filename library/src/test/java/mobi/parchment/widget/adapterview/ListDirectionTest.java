// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static android.view.View.LAYOUT_DIRECTION_LTR;
import static android.view.View.LAYOUT_DIRECTION_RTL;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AdapterViewSurfaceTest.SurfaceListView;
import mobi.parchment.widget.adapterview.GridPatternLayoutManagerTest.MyViewGroup;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class ListDirectionTest {
    private static final int SIZE = 180;
    private static final int EXACT =
            View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
    private static final int LTR_SIZE = 96;
    private static final int RTL_SIZE = 120;
    private static final int EXTRA = 12;
    private static final int CLIP = 9;
    private static final int FAR = 24;
    private static final int NEAR = 6;
    private static final int WINDOW = 2;
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();

    @Before
    public void enableRtl() {
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
    }

    @Test
    public void fixedRtlHeightSkipsIntermediateBindingsInBothDirections() {
        checkJumps(new FixedRows(), true, LAYOUT_DIRECTION_RTL);
    }

    @Test
    public void reversedHorizontalJumpsKeepTheRtlPrefixIndexAndSignedInset() {
        checkJumps(new IndexedRows(), false, LAYOUT_DIRECTION_RTL);
    }

    @Test
    public void skippedVerticalRowsContributeTheirRtlHeightWithoutWindowAttachment() {
        checkJumps(new Rows(), true, LAYOUT_DIRECTION_RTL);
    }

    @Test
    public void skippedReversedRowsContributeTheirRtlWidthWithoutWindowAttachment() {
        checkJumps(new Rows(), false, LAYOUT_DIRECTION_RTL);
    }

    @Test
    public void skippedReversedRowsStillUseTheirNarrowerWidthInLtr() {
        checkJumps(new Rows(), false, LAYOUT_DIRECTION_LTR);
    }

    private void checkJumps(final Rows rows, final boolean vertical, final int direction) {
        final SurfaceListView list = list(vertical, direction, rows);
        list.setReverseLayout(!vertical);
        list.measure(EXACT, EXACT);
        list.layout(0, 0, SIZE, SIZE);
        final int extent = direction == LAYOUT_DIRECTION_RTL ? RTL_SIZE : LTR_SIZE;
        final int extra = rows instanceof IndexedRows ? EXTRA : 0;
        final int pair = 2 * extent + extra;
        final int forward = FAR / 2 * pair + CLIP;
        final int back = (FAR - NEAR) / 2 * pair;
        jump(list, rows, vertical ? -forward : forward, FAR, extent, extra);
        jump(list, rows, vertical ? back : -back, NEAR, extent, extra);
    }

    private static void jump(
            final AbstractAdapterView<?, ?> list,
            final Rows rows,
            final int displacement,
            final int target,
            final int extent,
            final int extra) {
        rows.mBinds = 0;
        rows.mAttaches = 0;
        list.scrollForInput(displacement);
        final LayoutManager<?> layout = list.sceneLayout();
        final View first = layout.getViewForPosition(target);
        final View second = layout.getViewForPosition(target + 1);
        assertThat(first).as("target %s", target).isNotNull();
        assertThat(second).isNotNull();
        assertThat(first.getLayoutDirection()).isEqualTo(list.getLayoutDirection());
        final boolean vertical = layout.isVerticalScroll();
        assertThat(vertical ? first.getTop() : SIZE - first.getRight()).isEqualTo(-CLIP);
        assertThat(vertical ? second.getTop() : SIZE - second.getRight()).isEqualTo(extent - CLIP);
        assertThat(vertical ? first.getHeight() : first.getWidth()).isEqualTo(extent);
        assertThat(vertical ? second.getHeight() : second.getWidth()).isEqualTo(extent + extra);
        assertThat(list.getChildCount()).isEqualTo(WINDOW);
        assertThat(rows.mAttaches).isEqualTo(WINDOW);
        if (rows instanceof FixedItemExtentProvider || rows instanceof ItemExtentProvider) {
            assertThat(rows.mBinds).isEqualTo(WINDOW);
        } else {
            assertThat(rows.mBinds).isGreaterThan(WINDOW);
        }
    }

    @Test
    public void passiveHorizontalRtlWrapAdmitsOnePixelThenOnlyOffsetsBothRows() {
        final Rows rows = new Rows();
        final SurfaceListView list = list(false, LAYOUT_DIRECTION_RTL, rows);
        final AbstractAdapterView<?, ?> plane = list;
        list.setUseLogicalDirection(true);
        plane.setSceneHost(null, true);
        plane.measure(View.MeasureSpec.makeMeasureSpec(RTL_SIZE, View.MeasureSpec.EXACTLY), EXACT);
        plane.layout(0, 0, RTL_SIZE, SIZE);
        final int last = rows.getCount() - 1;
        plane.placeScene(last, 0, false, true, RTL_SIZE / 2);
        assertThat(plane.getChildCount()).isEqualTo(1);
        final Row first = (Row) plane.getChildAt(0);
        assertThat(plane.getPositionForView(first)).isEqualTo(last);
        assertThat(first.getLeft()).isZero();
        assertThat(first.mPlacedDirection).isEqualTo(LAYOUT_DIRECTION_RTL);

        plane.placeScene(last, -1, false, true, RTL_SIZE / 2);
        assertThat(plane.getChildCount()).isEqualTo(2);
        final Row wrapped = (Row) plane.getChildAt(1);
        assertThat(plane.getPositionForView(wrapped)).isZero();
        assertThat(wrapped.mPlacedDirection).isEqualTo(LAYOUT_DIRECTION_RTL);
        assertThat(wrapped.getRight()).isEqualTo(1);
        final int binds = rows.mBinds;
        final int measures = rows.mMeasures;
        final int layouts = rows.mLayouts;
        for (final int shift : new int[] {2, 12, 3, 1}) {
            plane.placeScene(last, -shift, false, true, RTL_SIZE / 2);
            assertThat(plane.getChildAt(0)).isSameAs(first);
            assertThat(plane.getChildAt(1)).isSameAs(wrapped);
            assertThat(first.getRight()).isEqualTo(RTL_SIZE + shift);
            assertThat(wrapped.getRight()).isEqualTo(shift);
        }
        assertThat(rows.mBinds).isEqualTo(binds);
        assertThat(rows.mMeasures).isEqualTo(measures);
        assertThat(rows.mLayouts).isEqualTo(layouts);
        assertThat(rows.mAttaches).isEqualTo(2);
    }

    @Test
    public void wrapContentMeasuresRtlBreadthBeforeAnyRowIsAttached() {
        final Rows rows = new Rows();
        final SurfaceListView list = list(true, LAYOUT_DIRECTION_RTL, rows);
        final int cap = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.AT_MOST);
        list.measure(cap, EXACT);
        assertThat(list.getMeasuredWidth()).isEqualTo(RTL_SIZE);
        assertThat(list.getChildCount()).isZero();
        assertThat(rows.mAttaches).isZero();
        assertThat(rows.mBinds).isEqualTo(WINDOW);
    }

    private SurfaceListView list(final boolean vertical, final int direction, final Rows rows) {
        final int resource =
                vertical ? R.layout.surface_vertical_list_view : R.layout.surface_list_view;
        final SurfaceListView list = (SurfaceListView) View.inflate(mActivity, resource, null);
        list.setLayoutDirection(direction);
        list.setItemViewCacheSize(0);
        list.setAdapter(rows);
        mActivity.setContentView(list);
        assertThat(list.isAttachedToWindow()).isTrue();
        assertThat(list.getLayoutDirection()).isEqualTo(direction);
        return list;
    }

    @Test
    public void regularLayoutStillObtainsMeasuredRowsThroughThePublicRecyclerOverride() {
        final MyViewGroup host = new MyViewGroup(mActivity);
        host.setLayoutDirection(LAYOUT_DIRECTION_RTL);
        host.measure(EXACT, EXACT);
        host.layout(0, 0, SIZE, SIZE);
        final RecordingRecycler recycler = new RecordingRecycler();
        recycler.setAdapter(new Rows());
        final LayoutManagerAttributes attributes =
                new LayoutManagerAttributes(
                        false, false, false, 0, SnapPosition.start, false, 0, false, false, true);
        final ListLayoutManager layout = new ListLayoutManager(host, null, recycler, attributes);
        layout.measure(host, EXACT, EXACT);
        layout.layout(host, new Animation(), 0, 0, SIZE, SIZE);
        assertThat(recycler.mCalls).isEqualTo(WINDOW);
    }

    private static final class RecordingRecycler extends AdapterViewManager {
        private int mCalls;

        @Override
        public View getView(
                final ViewGroup host, final int position, final int width, final int height) {
            mCalls++;
            final View row = super.getView(host, position, width, height);
            assertThat(row.getParent()).isNull();
            assertThat(row.getMeasuredWidth()).isEqualTo(extent(row));
            assertThat(row.getMeasuredHeight()).isEqualTo(extent(row));
            return row;
        }
    }

    private static int extent(final View view) {
        return view.getLayoutDirection() == LAYOUT_DIRECTION_RTL ? RTL_SIZE : LTR_SIZE;
    }

    private static class Rows extends BaseAdapter {
        int mBinds;
        int mAttaches;
        int mMeasures;
        int mLayouts;

        @Override
        public int getCount() {
            return 64;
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
            mBinds++;
            final int extra = this instanceof IndexedRows ? position % 2 * EXTRA : 0;
            return new Row(parent.getContext(), this, extra);
        }
    }

    private static final class FixedRows extends Rows implements FixedItemExtentProvider {
        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return extent(viewport);
        }
    }

    private static final class IndexedRows extends Rows implements ItemExtentProvider {
        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            return extent(viewport) + position % 2 * EXTRA;
        }

        @Override
        public long getItemExtentPrefix(
                final int end, final ViewGroup viewport, final boolean vertical) {
            return (long) end * extent(viewport) + end / 2 * EXTRA;
        }
    }

    private static final class Row extends View {
        private final Rows mRows;
        private final int mExtra;
        private int mPlacedDirection;

        Row(final Context context, final Rows rows, final int extra) {
            super(context);
            mRows = rows;
            mExtra = extra;
            setLayoutParams(new ViewGroup.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mRows.mMeasures++;
            final int size = extent(this) + mExtra;
            setMeasuredDimension(resolveSize(size, width), resolveSize(size, height));
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mRows.mLayouts++;
            mPlacedDirection = getLayoutDirection();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            mRows.mAttaches++;
        }
    }
}
