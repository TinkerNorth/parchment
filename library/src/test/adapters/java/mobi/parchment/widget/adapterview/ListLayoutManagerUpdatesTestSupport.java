// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.robolectric.Robolectric;
import org.robolectric.util.ReflectionHelpers;

/** Shared list host, parcel helper, and incremental rows adapter for list update test suites. */
final class ListLayoutManagerUpdatesTestSupport {

    static final int SIZE = 300;
    static final int CARD = 64;

    final Rows mRows = new Rows();
    ListView<Rows> mList;
    FrameLayout mContent;

    void attach() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mContent = new FrameLayout(activity);
        activity.setContentView(mContent);
        final View inflated = View.inflate(activity, R.layout.surface_vertical_list_view, null);
        mList = inflated.findViewById(R.id.surface_vertical_list_view);
        mList.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        mList.setAdapter(mRows);
        mContent.addView(mList, new FrameLayout.LayoutParams(SIZE, SIZE));
        layout();
        assertThat(mList.getChildCount()).isEqualTo(5);
        mRows.mBinds.clear();
    }

    AdapterViewInitializer<?> initializer() {
        return ReflectionHelpers.getField(mList, "mAdapterViewInitializer");
    }

    AdapterViewManager recycler() {
        return initializer().getAdapterViewManager();
    }

    View obtain(final int position) {
        final int spec = View.MeasureSpec.makeMeasureSpec(CARD, View.MeasureSpec.EXACTLY);
        return recycler().getView(mList, position, spec, spec);
    }

    View cache(final int position) {
        final View row = obtain(position);
        recycler().recycleDetached(row);
        return row;
    }

    void layout() {
        ParchmentViewTestFixtures.layoutExactly(mList, SIZE, SIZE);
    }

    boolean modifierKey(final int key, final int modifiers) {
        final boolean handled =
                mList.dispatchKeyEvent(new KeyEvent(1, 2, KeyEvent.ACTION_DOWN, key, 0, modifiers));
        mList.dispatchKeyEvent(new KeyEvent(1, 3, KeyEvent.ACTION_UP, key, 0, modifiers));
        return handled;
    }

    void browse(final int distance) {
        ((AbstractAdapterView<?, ?>) mList).scrollForInput(distance);
    }

    void append(final Integer... ids) {
        final int start = mRows.getCount();
        mRows.mIds.addAll(Arrays.asList(ids));
        mRows.notifyItemRangeInserted(start, ids.length);
        layout();
    }

    void showPartiallyScrolledWindow() {
        recreate();
        mList.setAdapter(mRows);
        final Parcelable state = new LayoutManagerState<>(View.BaseSavedState.EMPTY_STATE, -16, 1);
        mList.onRestoreInstanceState(state);
        layout();
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(mList.getChildAt(0).getTop()).isEqualTo(-16);
    }

    Rows reorderedRows() {
        final Rows next = new Rows();
        next.mIds.add(0, 80);
        return next;
    }

    void recreate() {
        mContent.removeView(mList);
        final View inflated =
                View.inflate(mContent.getContext(), R.layout.surface_vertical_list_view, null);
        mList = inflated.findViewById(R.id.surface_vertical_list_view);
        mList.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        mContent.addView(mList, new FrameLayout.LayoutParams(SIZE, SIZE));
    }

    Parcelable parcelRoundTrip(final Parcelable state) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeParcelable(state, 0);
            parcel.writeInt(9876);
            parcel.setDataPosition(0);
            final Parcelable result =
                    parcel.readParcelable(
                            LayoutManagerState.class.getClassLoader(), Parcelable.class);
            assertThat(parcel.readInt()).isEqualTo(9876);
            return result;
        } finally {
            parcel.recycle();
        }
    }

    static final class CountedRow extends FrameLayout {
        private final Rows mRows;

        CountedRow(final ViewGroup parent, final Rows rows) {
            super(parent.getContext());
            mRows = rows;
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mRows.mLayoutCalls++;
            super.onLayout(changed, left, top, right, bottom);
        }
    }

    static class Rows extends IncrementalAdapter {
        static final int CHILD = 0x2030001;
        static final int ORDINARY = 0x2030002;
        static final int ALTERNATE = 0x2030003;

        int mLayoutCalls;
        final List<Integer> mIds = new ArrayList<>(Arrays.asList(10, 11, 12, 13, 14, 15, 16, 17));
        final List<Integer> mBinds = new ArrayList<>();
        int mAlternateAt = -1;
        boolean mReplace;
        boolean mStable = true;
        int mExpandedId = -1;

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
            return mStable;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return position == mAlternateAt ? 1 : 0;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            mBinds.add(position);
            final int type = getItemViewType(position);
            final int expectedId = type == 0 ? ORDINARY : ALTERNATE;
            final FrameLayout row;
            if (recycled == null || mReplace) {
                row = new CountedRow(parent, this);
                row.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD));
                row.setId(expectedId);
                final View child = new View(parent.getContext());
                child.setId(CHILD);
                child.setFocusableInTouchMode(true);
                row.addView(child);
            } else {
                row = (FrameLayout) recycled;
                assertThat(row.getId()).isEqualTo(expectedId);
            }
            if (mExpandedId >= 0) {
                final int height = getItemId(position) == mExpandedId ? CARD * 2 : CARD;
                row.setLayoutParams(new ViewGroup.LayoutParams(CARD, height));
            }
            row.setTag(getItem(position));
            return row;
        }

        @Override
        public View getView(
                final int position, final View view, final ViewGroup parent, final Object payload) {
            if (payload == null) return getView(position, view, parent);
            mBinds.add(position);
            view.setTag(payload);
            if ("grow".equals(payload)) {
                view.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD * 2));
            }
            return view;
        }
    }
}
