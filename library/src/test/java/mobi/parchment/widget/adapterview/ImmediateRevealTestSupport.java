// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.robolectric.Robolectric;

abstract class ImmediateRevealTestSupport {
    final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    final FrameLayout mRoot = new FrameLayout(mActivity);
    final Rows mRows = new Rows();

    static final class ReplaceContents implements Runnable {
        final Rows mRows;

        ReplaceContents(final Rows rows) {
            mRows = rows;
        }

        @Override
        public void run() {
            final int count = mRows.mCount;
            mRows.mCount = 0;
            mRows.notifyDataSetChanged();
            mRows.mCount = count;
            mRows.notifyDataSetChanged();
        }
    }

    static final class OnNextBoundsCheck implements Runnable {
        final FallbackCountRows mRows;
        final Runnable mCallback;

        OnNextBoundsCheck(final FallbackCountRows rows, final Runnable callback) {
            mRows = rows;
            mCallback = callback;
        }

        @Override
        public void run() {
            mRows.mOnBoundsCheck = mCallback;
            mRows.mRemaining = 1;
        }
    }

    static final class BoundsCheckedRows extends Rows {
        @Override
        public long getItemId(final int position) {
            assertThat(position).isBetween(0, getCount() - 1);
            return super.getItemId(position);
        }
    }

    static final class FallbackCountRows extends Rows implements StableIdLookup {
        int mRemaining;
        Runnable mOnBoundsCheck;
        int mRequestedIdReads;

        @Override
        public long getItemId(final int position) {
            if (position == 27) mRequestedIdReads++;
            return super.getItemId(position);
        }

        void shrinkAndSwapDuringBoundsCheck(final Runnable swap) {
            final Rows data = this;
            data.mCount = 12;
            mOnBoundsCheck = swap;
            notifyDataSetChanged();
        }

        @Override
        public int positionForStableId(final long id) {
            if (id == 27L && mOnBoundsCheck != null) mRemaining = 2;
            return id >= 0 && id < super.getCount() ? (int) id : AdapterView.INVALID_POSITION;
        }

        @Override
        public int getCount() {
            if (mRemaining == 0) return super.getCount();
            mRemaining--;
            if (mRemaining == 0) {
                final Runnable action = mOnBoundsCheck;
                mOnBoundsCheck = null;
                action.run();
            }
            return super.getCount();
        }
    }

    static final class OnNextIdRead implements Runnable {
        final Rows mRows;
        final Runnable mCallback;

        OnNextIdRead(final Rows rows, final Runnable callback) {
            mRows = rows;
            mCallback = callback;
        }

        @Override
        public void run() {
            mRows.mOnId = mCallback;
        }
    }

    static final class Prepend implements Runnable {
        final Rows mRows;

        final int mRemaining;

        Prepend(final Rows rows) {
            this(rows, 1);
        }

        Prepend(final Rows rows, final int remaining) {
            mRemaining = remaining;
            mRows = rows;
        }

        @Override
        public void run() {
            mRows.mFirstId--;
            mRows.mCount++;
            mRows.notifyItemRangeInserted(0, 1);
            if (mRemaining > 1) mRows.mOnId = new Prepend(mRows, mRemaining - 1);
        }
    }

    AbstractAdapterView<BaseAdapter, ?> restoredWithPendingSelection(final int position) {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        list.setSelection(position);
        final Parcelable saved = roundTrip(list.onSaveInstanceState());
        final AbstractAdapterView<BaseAdapter, ?> restored = list(R.layout.settle_list_center);
        restored.onRestoreInstanceState(saved);
        return restored;
    }

    static final class SelectAndPrepend implements Runnable {
        final AbstractAdapterView<BaseAdapter, ?> mHost;
        final Rows mRows;
        final int mPosition;

        SelectAndPrepend(
                final AbstractAdapterView<BaseAdapter, ?> host,
                final Rows rows,
                final int position) {
            mHost = host;
            mRows = rows;
            mPosition = position;
        }

        @Override
        public void run() {
            mHost.setSelection(mPosition);
            new Prepend(mRows).run();
        }
    }

    static final class ShrinkRows implements Runnable {
        final Rows mRows;

        ShrinkRows(final Rows rows) {
            mRows = rows;
        }

        @Override
        public void run() {
            mRows.mCount = 2;
            mRows.notifyDataSetChanged();
        }
    }

    GridView<BaseAdapter> stackedGrid() {
        final View inflated =
                LayoutInflater.from(mActivity).inflate(R.layout.settle_grid_center, mRoot, false);
        @SuppressWarnings("unchecked") // The grid is populated with Rows in setUp.
        final GridView<BaseAdapter> grid = (GridView<BaseAdapter>) inflated;
        grid.setMinLaneSize(120);
        grid.setStackFromEnd(true);
        setUp(grid);
        return grid;
    }

    static Parcelable roundTrip(final Parcelable state) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeParcelable(state, 0);
            parcel.setDataPosition(0);
            return parcel.readParcelable(state.getClass().getClassLoader(), Parcelable.class);
        } finally {
            parcel.recycle();
        }
    }

    static final class ReplaceAndSelect implements Runnable {
        final AbstractAdapterView<BaseAdapter, ?> mHost;
        final Rows mReplacement;

        ReplaceAndSelect(final AbstractAdapterView<BaseAdapter, ?> host, final Rows replacement) {
            mHost = host;
            mReplacement = replacement;
        }

        @Override
        public void run() {
            mHost.setAdapter(mReplacement);
            mHost.setSelection(12);
        }
    }

    static final class PrependingLookupRows extends Rows implements StableIdLookup {
        final long mEditedId;
        int mRemaining;

        PrependingLookupRows(final long editedId, final int inserts) {
            mEditedId = editedId;
            mRemaining = inserts;
        }

        @Override
        public int positionForStableId(final long id) {
            if (id == mEditedId && mRemaining > 0) {
                mRemaining--;
                new Prepend(this).run();
            }
            final int position = (int) id - getItem(0);
            return position < 0 || position >= getCount() ? AdapterView.INVALID_POSITION : position;
        }
    }

    static final class SelectThroughLayout implements Runnable {
        final AbstractAdapterView<BaseAdapter, ?> mHost;
        final int mPosition;

        SelectThroughLayout(final AbstractAdapterView<BaseAdapter, ?> host, final int position) {
            mHost = host;
            mPosition = position;
        }

        @Override
        public void run() {
            mHost.sceneLayout().setSelected(mPosition, mHost);
        }
    }

    static final class InOrder implements Runnable {
        final Runnable mFirst;
        final Runnable mSecond;

        InOrder(final Runnable first, final Runnable second) {
            mFirst = first;
            mSecond = second;
        }

        @Override
        public void run() {
            mFirst.run();
            mSecond.run();
        }
    }

    static void assertSelectionCentered(
            final AbstractAdapterView<BaseAdapter, ?> list, final int position, final long id) {
        for (int pass = 0; pass < 2; pass++) {
            layout(list);
            assertThat(list.getSelectedItemPosition()).isEqualTo(position);
            assertThat(list.getSelectedItemId()).isEqualTo(id);
            assertThat(list.getSelectedView()).isNotNull();
            assertThat(list.getSelectedView().getTop()).isEqualTo(100);
        }
    }

    static final class SelectRow implements Runnable {
        final AbstractAdapterView<BaseAdapter, ?> mHost;
        final int mPosition;

        SelectRow(final AbstractAdapterView<BaseAdapter, ?> host, final int position) {
            mHost = host;
            mPosition = position;
        }

        @Override
        public void run() {
            mHost.setSelection(mPosition);
        }
    }

    static final class SingleLane implements GridSpanSizeLookup {
        @Override
        public int getSpanSize(final int position, final int laneCount) {
            return 1;
        }
    }

    AbstractAdapterView<BaseAdapter, ?> restoreDrawnList(final Rows rows) {
        final AbstractAdapterView<BaseAdapter, ?> source = list(R.layout.settle_list_center);
        source.setSelection(25);
        layout(source);
        final Parcelable saved = roundTrip(source.onSaveInstanceState());
        final AbstractAdapterView<BaseAdapter, ?> restored = list(R.layout.settle_list_center);
        rows.mFirstId = 1000;
        rows.mCount = 5;
        restored.setAdapter(rows);
        restored.onRestoreInstanceState(saved);
        return restored;
    }

    AbstractAdapterView<BaseAdapter, ?> reattachedSelectingList() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        layout(list);
        mRoot.removeView(list);
        mRoot.addView(list);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isZero();
        return list;
    }

    static final class ReplaceAndReveal implements Runnable {
        final AbstractAdapterView<BaseAdapter, ?> mHost;
        final Rows mReplacement;

        ReplaceAndReveal(final AbstractAdapterView<BaseAdapter, ?> host, final Rows replacement) {
            mHost = host;
            mReplacement = replacement;
        }

        @Override
        public void run() {
            mHost.setAdapter(mReplacement);
            mHost.scrollToPositionWithOffset(13, 15);
        }
    }

    static final class ReplaceRows implements Runnable {
        final AbstractAdapterView<BaseAdapter, ?> mHost;
        final BaseAdapter mReplacement;

        ReplaceRows(final AbstractAdapterView<BaseAdapter, ?> host, final BaseAdapter replacement) {
            mHost = host;
            mReplacement = replacement;
        }

        @Override
        public void run() {
            mHost.setAdapter(mReplacement);
        }
    }

    static final class Reveal implements Runnable {
        final AbstractAdapterView<?, ?> mHost;
        final int mPosition;
        final Integer mEdge;

        Reveal(final AbstractAdapterView<?, ?> host, final int position) {
            this(host, position, null);
        }

        Reveal(final AbstractAdapterView<?, ?> host, final int position, final Integer edge) {
            mHost = host;
            mPosition = position;
            mEdge = edge;
        }

        @Override
        public void run() {
            if (mEdge == null) mHost.scrollToPosition(mPosition);
            else mHost.scrollToPositionWithOffset(mPosition, mEdge);
        }
    }

    ListView<BaseAdapter> list(final int resource) {
        final View inflated = LayoutInflater.from(mActivity).inflate(resource, mRoot, false);
        @SuppressWarnings("unchecked") // Inflated layout is a ListView populated with mRows.
        final ListView<BaseAdapter> list = (ListView<BaseAdapter>) inflated;
        setUp(list);
        return list;
    }

    void setUp(final AbstractAdapterView<BaseAdapter, ?> view) {
        mActivity.setContentView(mRoot);
        mRoot.removeAllViews();
        mRoot.addView(view, new FrameLayout.LayoutParams(300, 300));
        view.setAdapter(mRows);
    }

    static View row(final AbstractAdapterView<?, ?> host, final int position) {
        return host.sceneLayout().getViewForPosition(position);
    }

    static void layout(final View host) {
        final int spec = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY);
        host.forceLayout();
        host.measure(spec, spec);
        host.layout(0, 0, 300, 300);
    }

    static final class Card extends Button implements RowLifecycle {
        final Rows mRows;

        Card(final Rows rows, final ViewGroup parent) {
            super(parent.getContext());
            mRows = rows;
        }

        @Override
        public void onRowUnbound() {
            final Runnable callback = mRows.mOnUnbind;
            mRows.mOnUnbind = null;
            if (callback != null) callback.run();
        }

        @Override
        public void onRowReleased() {}
    }

    static class Rows extends IncrementalAdapter {
        boolean mStable = true;
        int mRefreshes;
        int mRefreshPosition = AdapterView.INVALID_POSITION;
        Runnable mBeforeRefresh;
        Runnable mOnRefreshId;
        Runnable mOnRetryBind;
        int mExtent = 100;
        Runnable mOnId;
        Runnable mOnUnbind;
        int mCount = 50;
        int mFirstId;
        int mBinds;
        Runnable mOnCount;

        @Override
        public int getCount() {
            final Runnable action = mOnCount;
            mOnCount = null;
            if (action != null) action.run();
            return mCount;
        }

        @Override
        public Integer getItem(final int position) {
            return position + mFirstId;
        }

        @Override
        public long getItemId(final int position) {
            final Runnable callback = mOnId;
            mOnId = null;
            if (callback != null) callback.run();
            return position + mFirstId;
        }

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            mBinds++;
            if (mRefreshes > 0
                    && (mRefreshPosition == AdapterView.INVALID_POSITION
                            || mRefreshPosition == position)) {
                mRefreshes--;
                final Runnable callback = mBeforeRefresh;
                mBeforeRefresh = null;
                if (callback != null) callback.run();
                mCount++;
                mFirstId--;
                mOnId = mOnRefreshId;
                notifyDataSetChanged();
            } else if (mOnRetryBind != null) {
                final Runnable callback = mOnRetryBind;
                mOnRetryBind = null;
                callback.run();
            }
            if (convert != null) return convert;
            final Button row = new Card(this, parent);
            row.setFocusableInTouchMode(true);
            row.setLayoutParams(new ViewGroup.LayoutParams(mExtent, mExtent));
            return row;
        }
    }
}
