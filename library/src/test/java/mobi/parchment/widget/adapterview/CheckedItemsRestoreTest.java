// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class CheckedItemsRestoreTest {
    private static final int SIDE = 300;
    private static final int ROW = 64;
    private final Changes mChanges = new Changes();
    private FrameLayout mRoot;
    private ListView<IncrementalAdapter> mList;

    @Before
    public void selectTwoModels() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mRoot = new FrameLayout(activity);
        activity.setContentView(mRoot);
        final Rows rows = new Rows();
        rows.mIds.addAll(Arrays.asList(10, 11, 12, 13, 14, 15, 16, 17));
        attach(rows);
        mList.setMultiSelectEnabled(true);
        mList.setItemChecked(1, true);
        mList.setItemChecked(5, true);
    }

    @Test
    public void firstInsertionReconcilesByIdOnceAndLaterRemovalStillDropsTheModel() {
        final Rows rows = new Rows();
        recreate(rows);
        rows.notifyDataSetChanged();
        layout();
        recreate(rows);
        rows.insert(15, 12, 11, 13);
        verifyRestored();
        rows.mIds.remove(0);
        rows.notifyItemRangeRemoved(0, 1);
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(11);
        assertThat(mList.isItemChecked(1)).isTrue();
        assertThat(mChanges.mCounts).containsExactly(1);
    }

    @Test
    public void asyncSnapshotResolvesRestoredIdsThroughTheIndex() {
        final Snapshots rows = new Snapshots();
        recreate(rows);
        rows.submitList(Arrays.asList(15, 12, 11, 13));
        shadowOf(Looper.getMainLooper()).idle();
        verifyRestored();
    }

    @Test
    public void fullRefreshAndAdapterReplacementUseTheSameKeys() {
        final Rows rows = new Rows();
        recreate(rows);
        rows.mIds.addAll(Arrays.asList(15, 12, 11, 13));
        rows.notifyDataSetChanged();
        verifyRestored();
        final Rows replacement = new Rows();
        replacement.mIds.addAll(Arrays.asList(11, 15));
        mList.setAdapter(replacement);
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mChanges.mCounts).isEmpty();
    }

    @Test
    public void missingIdsDropOnceAndDoNotReturnWhenAppendedLater() {
        final Rows rows = new Rows();
        recreate(rows);
        rows.insert(15, 10);
        assertThat(mList.getCheckedItemIds()).containsExactly(15);
        rows.insert(11);
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(15);
        assertThat(mList.isItemChecked(2)).isFalse();
        assertThat(mChanges.mCounts).containsExactly(1);
    }

    @Test
    public void disablingSelectionWhileWaitingCancelsRestoration() {
        final Rows rows = new Rows();
        recreate(rows);
        mList.setMultiSelectEnabled(false);
        rows.insert(15, 11);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.getChildAt(0).isActivated()).isFalse();
        assertThat(mChanges.mCounts).containsExactly(0);
    }

    private void verifyRestored() {
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.isItemChecked(1)).isFalse();
        assertThat(mList.isItemChecked(2)).isTrue();
        assertThat(mList.getChildAt(0).isActivated()).isTrue();
        assertThat(mList.getChildAt(1).isActivated()).isFalse();
        assertThat(mList.getChildAt(2).isActivated()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();
    }

    private void recreate(final IncrementalAdapter adapter) {
        final SparseArray<Parcelable> state = new SparseArray<>();
        mList.saveHierarchyState(state);
        final int viewId = mList.getId();
        final CheckedItemsState selection = (CheckedItemsState) state.get(viewId);
        final Parcel parcel = Parcel.obtain();
        try {
            selection.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            state.put(viewId, CheckedItemsState.CREATOR.createFromParcel(parcel));
        } finally {
            parcel.recycle();
        }
        mRoot.removeView(mList);
        attach(adapter);
        mList.setOnCheckedItemsChangedListener(mChanges);
        mList.restoreHierarchyState(state);
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
    }

    private void attach(final IncrementalAdapter adapter) {
        final View view =
                View.inflate(mRoot.getContext(), R.layout.surface_vertical_list_view, null);
        mList = view.findViewById(R.id.surface_vertical_list_view);
        mList.setAdapter(adapter);
        mRoot.addView(mList, new FrameLayout.LayoutParams(SIDE, SIDE));
        layout();
    }

    private void layout() {
        final int spec = View.MeasureSpec.makeMeasureSpec(SIDE, View.MeasureSpec.EXACTLY);
        mList.measure(spec, spec);
        mList.layout(0, 0, SIDE, SIDE);
    }

    private static View row(final View recycled, final ViewGroup parent) {
        if (recycled != null) return recycled;
        final View view = new View(parent.getContext());
        view.setLayoutParams(new ViewGroup.LayoutParams(ROW, ROW));
        return view;
    }

    private static final class Changes
            implements AbstractAdapterView.OnCheckedItemsChangedListener {
        private final List<Integer> mCounts = new ArrayList<>();

        @Override
        public void onCheckedItemsChanged(final AbstractAdapterView<?, ?> host) {
            mCounts.add(host.getCheckedItemIds().length);
        }
    }

    private static final class Rows extends IncrementalAdapter {
        private final List<Integer> mIds = new ArrayList<>();

        private void insert(final Integer... ids) {
            final int start = mIds.size();
            mIds.addAll(Arrays.asList(ids));
            notifyItemRangeInserted(start, ids.length);
        }

        @Override
        public int getCount() {
            return mIds.size();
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return row(recycled, parent);
        }
    }

    private static final class Immediate implements Executor {
        @Override
        public void execute(final Runnable work) {
            work.run();
        }
    }

    private static final class Snapshots extends AsyncListAdapter<Integer> {
        private Snapshots() {
            super(new Immediate());
        }

        @Override
        protected long getStableId(final Integer item) {
            return item;
        }

        @Override
        protected boolean areContentsTheSame(final Integer previous, final Integer next) {
            return previous.equals(next);
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return row(recycled, parent);
        }
    }
}
