// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AdapterViewSurfaceTest.SurfaceListView;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingListView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.robolectric.Robolectric;

abstract class IndexedListLayoutManagerTestSupport {
    static final int DRIFT_JUMP = 48_013;
    final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();

    void assertDriftingRoundTrip(
            final SurfaceListView oracle,
            final SurfaceListView list,
            final PrefixRows rows,
            final boolean programmatic) {
        rows.mBinds = 0;
        rows.mPrefixes = 0;
        assertJump(oracle, list, programmatic, rows.mVertical, DRIFT_JUMP);
        assertThat(rows.mPrefixes).isPositive();
        assertThat(rows.mBinds).isGreaterThan(900);

        rows.mPrefixes = 0;
        for (final int distance : new int[] {-DRIFT_JUMP, DRIFT_JUMP, -DRIFT_JUMP}) {
            assertJump(oracle, list, programmatic, rows.mVertical, distance);
            assertThat(rows.mPrefixes).isZero();
        }

        rows.mDriftPerRow = 0;
        rows.mGeneration++;
        rows.mBinds = 0;
        assertJump(oracle, list, programmatic, rows.mVertical, DRIFT_JUMP);
        assertThat(rows.mPrefixes).isPositive();
        assertThat(rows.mBinds).isLessThanOrEqualTo(oracle.getChildCount() + 4);
        assertJump(oracle, list, programmatic, rows.mVertical, -DRIFT_JUMP);
    }

    SurfaceListView attachWindow(final FrameLayout root, final Rows rows, final int viewport) {
        final int resource =
                rows.mVertical ? R.layout.surface_vertical_list_view : R.layout.surface_list_view;
        final SurfaceListView list = (SurfaceListView) View.inflate(mActivity, resource, null);
        list.setAdapter(rows);
        final int width = rows.mVertical ? 48 : viewport;
        final int height = rows.mVertical ? viewport : 48;
        root.addView(list, new FrameLayout.LayoutParams(width, height));
        list.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, width, height);
        return list;
    }

    static void assertJump(
            final AbstractAdapterView<?, ?> oracle,
            final AbstractAdapterView<?, ?> list,
            final boolean programmatic,
            final boolean vertical,
            final int distance) {
        assertThat(-oracle.scrollForInput(-distance)).isEqualTo(distance);
        final int consumed =
                programmatic ? list.scrollByPixels(distance) : -list.scrollForInput(-distance);
        assertThat(consumed).isEqualTo(distance);
        final View first = oracle.getChildAt(0);
        final int firstPosition = distance > 0 ? 1_200 : 0;
        assertThat(vertical ? first.getTop() : first.getLeft()).isEqualTo(distance > 0 ? -13 : 0);
        assertSameWindow(oracle, list);
        for (int index = 0; index < list.getChildCount(); index++) {
            final View child = list.getChildAt(index);
            assertThat(list.getPositionForView(child)).isEqualTo(firstPosition + index);
        }
    }

    CountingListView list(final int resource, final BaseAdapter rows) {
        final CountingListView list = (CountingListView) View.inflate(mActivity, resource, null);
        list.setAdapter(rows);
        layout(list, 192);
        return list;
    }

    SettleListView settleList(final int resource, final BaseAdapter rows) {
        final SettleListView list = (SettleListView) View.inflate(mActivity, resource, null);
        list.setAdapter(rows);
        layout(list, 192);
        return list;
    }

    static void layout(final View list, final int width) {
        list.forceLayout();
        ParchmentViewTestFixtures.layoutExactly(list, width, 128);
    }

    static void scroll(final AbstractAdapterView<?, ?> list, final int delta) {
        list.scrollForInput(delta);
    }

    static void assertSameWindow(
            final AbstractAdapterView<?, ?> oracle, final AbstractAdapterView<?, ?> list) {
        assertThat(list.getChildCount()).isEqualTo(oracle.getChildCount());
        for (int index = 0; index < list.getChildCount(); index++) {
            final View row = list.getChildAt(index);
            final View expected = oracle.getChildAt(index);
            assertThat(list.getPositionForView(row)).isEqualTo(oracle.getPositionForView(expected));
            assertThat(row.getLeft()).isEqualTo(expected.getLeft());
            assertThat(row.getTop()).isEqualTo(expected.getTop());
            assertThat(row.getRight()).isEqualTo(expected.getRight());
            assertThat(row.getBottom()).isEqualTo(expected.getBottom());
        }
    }

    interface BindHook {
        void onBind(int position);
    }

    interface PrefixOverride {
        long prefix(int exclusiveEnd);
    }

    static class Rows extends IncrementalAdapter {
        final boolean mVertical;
        int mCount = 1000;
        int mBinds;
        int mScale = 1;
        int mLarge = -1;
        int mFirstMovedTo = -1;
        boolean mFocusable;
        BindHook mOnBind;

        Rows(final boolean vertical) {
            mVertical = vertical;
        }

        int extent(final int position) {
            final int original =
                    position == mFirstMovedTo
                            ? 0
                            : position < mFirstMovedTo ? position + 1 : position;
            return (original % 2 == 0 ? 32 : 48) * mScale + (position == mLarge ? 577 : 0);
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
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            mBinds++;
            if (mOnBind != null) {
                mOnBind.onBind(position);
            }
            final View row = reusable == null ? new View(parent.getContext()) : reusable;
            if (mFocusable) {
                row.setFocusable(true);
                row.setFocusableInTouchMode(true);
            }
            final int size = extent(position);
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(mVertical ? 48 : size, mVertical ? size : 48));
            return row;
        }
    }

    static final class FixedRows extends Rows implements FixedItemExtentProvider {
        int mSize;

        FixedRows(final boolean vertical, final int size) {
            super(vertical);
            mSize = size;
        }

        @Override
        int extent(final int position) {
            return mSize;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            assertThat(vertical).isEqualTo(mVertical);
            return mSize;
        }
    }

    static final class PrefixRows extends Rows implements ItemExtentProvider {
        int mPrefixes;
        int mExtentReads;
        boolean mMissingMiddle;
        int mWrongBoundary = -1;
        int mMissingBoundary = -1;
        int mInvalidBoundary = -1;
        int mDriftFromRow;
        int mDriftPerRow;
        int mReverseOnBoundary = -1;
        boolean mReverseDuringSearch;
        ListView<?> mReverseHost;
        ListView<?> mStackFromEndHost;
        Runnable mOnPrefixQuery;
        PrefixOverride mCustomPrefix;
        long mGeneration;
        SectionAdapter mRemoveFrom;

        @Override
        public long getItemExtentGeneration() {
            if (mStackFromEndHost != null) {
                final ListView<?> host = mStackFromEndHost;
                mStackFromEndHost = null;
                host.setStackFromEnd(true);
            }
            return mGeneration;
        }

        PrefixRows(final boolean vertical) {
            super(vertical);
            mCount = Integer.MAX_VALUE;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            mExtentReads++;
            return extent(position);
        }

        @Override
        public long getItemExtentPrefix(
                final int end, final ViewGroup viewport, final boolean vertical) {
            assertThat(vertical).isEqualTo(mVertical);
            mPrefixes++;
            if (mReverseHost != null
                    && (end == mReverseOnBoundary
                            || (mReverseDuringSearch && end > 2000 && end < mCount))) {
                final ListView<?> host = mReverseHost;
                mReverseHost = null;
                host.setReverseLayout(true);
            }
            if (mRemoveFrom != null) {
                final SectionAdapter parent = mRemoveFrom;
                mRemoveFrom = null;
                parent.removeSection(0);
            }
            if (mOnPrefixQuery != null) {
                mOnPrefixQuery.run();
            }
            if (mCustomPrefix != null) {
                return mCustomPrefix.prefix(end);
            }
            if (end == mMissingBoundary) {
                return -1L;
            }
            if (end == mInvalidBoundary) {
                return 0L;
            }
            if (mMissingMiddle && end > 2000 && end < mCount) {
                return -1L;
            }
            final long scaled = ((end / 2L) * 80L + (end % 2) * 32L) * mScale;
            final long drift =
                    mDriftPerRow != 0 && end > mDriftFromRow
                            ? (long) (end - mDriftFromRow) * mDriftPerRow
                            : 0L;
            return scaled + drift + (end == mWrongBoundary ? 1L : 0L);
        }
    }

    static final class ExactRows extends Rows implements ItemExtentProvider {
        int mReads;
        int mUnknown = -1;
        int mWrong = -1;
        int mWrongFrom = -1;
        int mWrongTo = -1;
        Runnable mOnExtentQuery;
        long mGeneration;

        ExactRows(final boolean vertical) {
            super(vertical);
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            assertThat(vertical).isEqualTo(mVertical);
            mReads++;
            if (mOnExtentQuery != null) {
                mOnExtentQuery.run();
            }
            if (position == mUnknown) return 0;
            final boolean isWrong =
                    position == mWrong
                            || (mWrongFrom >= 0 && position >= mWrongFrom && position < mWrongTo);
            return extent(position) + (isWrong ? 1 : 0);
        }

        @Override
        public long getItemExtentGeneration() {
            return mGeneration;
        }
    }
}
