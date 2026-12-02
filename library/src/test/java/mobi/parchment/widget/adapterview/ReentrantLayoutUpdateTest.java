// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class ReentrantLayoutUpdateTest {
    @Test
    public void anAdapterReplacementDuringStructuralTransferOwnsTheNextLayout() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final View root = View.inflate(activity, R.layout.surface_vertical_list_view, null);
        final ListView<Rows> list = root.findViewById(R.id.surface_vertical_list_view);
        activity.setContentView(root);
        final Rows original = new Rows(8);
        final Rows replacement = new Rows(2);
        list.setAdapter(original);
        layout(list);
        assertThat(list.getChildCount()).isGreaterThan(2);
        original.mHost = list;
        original.mReplacement = replacement;
        original.mCount--;
        original.notifyItemRangeRemoved(0, 1);
        layout(list);
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(list.getChildCount()).isEqualTo(2);
        assertThat(list.getChildAt(0).getTag()).isSameAs(replacement);
        assertThat(list.getChildAt(1).getTag()).isSameAs(replacement);
        assertThat(list.getPositionForView(list.getChildAt(1))).isOne();
    }

    @Test
    public void aContentUpdateFollowsTheRowAfterAnApplicationChangesChildDrawingOrder() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final View root = View.inflate(activity, R.layout.surface_vertical_list_view, null);
        final ListView<Rows> list = root.findViewById(R.id.surface_vertical_list_view);
        activity.setContentView(root);
        final Rows rows = new Rows(8);
        list.setAdapter(rows);
        layout(list);
        final View first = list.getChildAt(0);
        final View second = list.getChildAt(1);
        first.bringToFront();
        rows.notifyItemRangeChanged(0, 1, "changed");
        assertThat(first.getTag()).isEqualTo("changed");
        assertThat(second.getTag()).isSameAs(rows);
    }

    private static void layout(final View list) {
        final int exact = View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY);
        list.measure(exact, exact);
        list.layout(0, 0, 240, 240);
    }

    private static final class Rows extends IncrementalAdapter {
        private int mCount;
        private ListView<Rows> mHost;
        private Rows mReplacement;

        private Rows(final int count) {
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
        public int getItemViewType(final int position) {
            if (mReplacement != null) {
                final Rows replacement = mReplacement;
                mReplacement = null;
                mHost.setAdapter(replacement);
            }
            return 0;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final View row = convert == null ? new View(parent.getContext()) : convert;
            row.setLayoutParams(new ViewGroup.LayoutParams(240, 64));
            row.setTag(this);
            return row;
        }

        @Override
        public View getView(
                final int position, final View row, final ViewGroup parent, final Object payload) {
            row.setTag(payload);
            return row;
        }
    }
}
