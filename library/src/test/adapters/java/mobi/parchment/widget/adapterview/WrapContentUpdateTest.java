// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class WrapContentUpdateTest {
    @Test
    public void wrapContentMeasurementReturnsUnchangedRowsForLayoutAtTheNewBreadth() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final View root = View.inflate(activity, R.layout.surface_vertical_list_view, null);
        final ListView<WidthRows> list = root.findViewById(R.id.surface_vertical_list_view);
        activity.setContentView(root);
        final WidthRows rows = new WidthRows();
        list.setAdapter(rows);
        layout(list, 240);
        final View survivor = list.getChildAt(1);
        assertThat(survivor.getMeasuredWidth()).isEqualTo(240);
        final int previousBinds = rows.mBinds[1];
        rows.mRemoved = 1;
        rows.notifyItemRangeRemoved(0, 1);
        layout(list, 180);
        assertThat(list.getMeasuredWidth()).isEqualTo(180);
        assertThat(list.getChildAt(0)).isSameAs(survivor);
        assertThat(survivor.getMeasuredWidth()).isEqualTo(180);
        assertThat(survivor.getWidth()).isEqualTo(180);
        assertThat(rows.mBinds[1]).isEqualTo(previousBinds);
    }

    @Test
    public void aTransferredRowThatBecomesTransientDuringMeasurementIsReleased() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final View root = View.inflate(activity, R.layout.surface_vertical_list_view, null);
        final ListView<WidthRows> list = root.findViewById(R.id.surface_vertical_list_view);
        activity.setContentView(root);
        final WidthRows rows = new WidthRows();
        list.setAdapter(rows);
        layout(list, 240);
        final WidthRow measured = (WidthRow) list.getChildAt(1);
        final int unbinds = measured.mUnbinds;
        final int releases = measured.mReleases;
        measured.mTransientOnMeasure = true;
        rows.mRemoved = 1;
        rows.notifyItemRangeRemoved(0, 1);
        layout(list, 180);
        assertThat(measured.hasTransientState()).isTrue();
        assertThat(list.getChildAt(0)).isNotSameAs(measured);
        assertThat(measured.mUnbinds).isEqualTo(unbinds + 1);
        assertThat(measured.mReleases).isEqualTo(releases + 1);
    }

    private static void layout(final View list, final int breadth) {
        list.measure(
                View.MeasureSpec.makeMeasureSpec(breadth, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, list.getMeasuredWidth(), list.getMeasuredHeight());
    }

    private static final class WidthRows extends IncrementalAdapter {
        private final int[] mBinds = new int[8];
        private int mRemoved;

        @Override
        public int getCount() {
            return mBinds.length - mRemoved;
        }

        @Override
        public Integer getItem(final int position) {
            return position + mRemoved;
        }

        @Override
        public long getItemId(final int position) {
            return position + mRemoved;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            mBinds[position + mRemoved]++;
            if (convert != null) return convert;
            final View row = new WidthRow(parent.getContext());
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 64));
            return row;
        }
    }

    private static final class WidthRow extends View implements RowLifecycle {
        private boolean mTransientOnMeasure;
        private int mUnbinds;
        private int mReleases;

        private WidthRow(final Context context) {
            super(context);
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            super.onMeasure(width, height);
            if (mTransientOnMeasure && !hasTransientState()) setHasTransientState(true);
        }

        @Override
        public void onRowUnbound() {
            mUnbinds++;
        }

        @Override
        public void onRowReleased() {
            mReleases++;
        }
    }
}
