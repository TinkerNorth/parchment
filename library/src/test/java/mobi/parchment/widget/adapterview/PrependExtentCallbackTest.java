// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PrependExtentCallbackTest {
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();

    @Test
    public void removingAllRowsFromTheFirstScalarReadStopsThePrependScan() {
        final Rows rows = new Rows();
        final ListView<Rows> list = open(rows);
        rows.mRead = Read.SCALAR;
        rows.mEdit = rows::removeAll;
        rows.insert(0, 100, 101, 102, 103);
        assertThat(rows.mEdit).isNull();
        layout(list);
        assertThat(list.getCount()).isZero();
        assertThat(list.getChildCount()).isZero();

        rows.insert(0, 201, 202);
        layout(list);
        assertThat(list.getChildAt(0).getTag()).isEqualTo(201);
        assertThat(list.getScrollOffsetPixels()).isZero();
    }

    @Test
    public void insertingAtTheShiftedAnchorDuringAPrependKeepsTheOriginalReader() {
        for (final Read read : Read.values()) {
            final Rows rows = new Rows();
            final ListView<Rows> list = open(rows);
            rows.mRead = read;
            rows.mEdit = () -> rows.insert(43, 101);
            rows.insert(0, 100);
            assertThat(rows.mEdit).as("callback at %s", read).isNull();
            layout(list);
            assertReader(list, 44);
            assertThat(list.scrollByPixels(-100)).isEqualTo(-100);
            assertThat(list.getChildAt(0).getTag()).isEqualTo(101);
            assertThat(list.scrollByPixels(100)).isEqualTo(100);
            assertReader(list, 44);
        }
    }

    private ListView<Rows> open(final Rows rows) {
        final ListView<Rows> list =
                new ListView<>(mActivity, Orientation.vertical, SnapPosition.onScreen);
        list.setAdapter(rows);
        list.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
        mActivity.setContentView(list);
        layout(list);
        assertThat(list.scrollByPixels(4225)).isEqualTo(4225);
        assertReader(list, 42);
        return list;
    }

    private static void assertReader(final ListView<Rows> list, final int position) {
        final View reader = list.getChildAt(0);
        assertThat(reader.getTag()).isEqualTo(42);
        assertThat(reader.getTop()).isEqualTo(-25);
        assertThat(list.getPositionForView(reader)).isEqualTo(position);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(position);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(position * 100L + 25);
    }

    private static void layout(final View list) {
        final int spec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        list.forceLayout();
        list.measure(spec, spec);
        list.layout(0, 0, 200, 200);
    }

    private enum Read {
        GENERATION,
        TOTAL,
        ZERO,
        SCALAR
    }

    private static final class Rows extends IncrementalAdapter implements ItemExtentProvider {
        private final List<Integer> mIds = new ArrayList<>();
        private Read mRead;
        private Runnable mEdit;

        Rows() {
            for (int id = 0; id < 90; id++) mIds.add(id);
        }

        void insert(final int position, final Integer... ids) {
            mIds.addAll(position, List.of(ids));
            notifyItemRangeInserted(position, ids.length);
        }

        void removeAll() {
            final int count = getCount();
            mIds.clear();
            notifyItemRangeRemoved(0, count);
        }

        private void editDuring(final Read read) {
            if (mRead != read || mEdit == null) return;
            final Runnable edit = mEdit;
            mEdit = null;
            edit.run();
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public Integer getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return getItem(position);
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            assertThat(position).isNotNegative().isLessThan(getCount());
            editDuring(Read.SCALAR);
            return 100;
        }

        @Override
        public long getItemExtentGeneration() {
            editDuring(Read.GENERATION);
            return getCount();
        }

        @Override
        public long getItemExtentPrefix(
                final int end, final ViewGroup viewport, final boolean vertical) {
            if (mRead != Read.TOTAL && mRead != Read.ZERO) return -1;
            if (end == 0) editDuring(Read.ZERO);
            else if (end == getCount()) editDuring(Read.TOTAL);
            return 100L * end;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View row = recycled != null ? recycled : new View(parent.getContext());
            row.setTag(getItem(position));
            row.setLayoutParams(new ViewGroup.LayoutParams(48, 100));
            return row;
        }
    }
}
