// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class AdapterViewReuseTest {
    private static final int SIZE = 64;
    private static final int COUNT = 12;
    private final Context mContext = ApplicationProvider.getApplicationContext();
    private final FrameLayout mParent = new FrameLayout(mContext);
    private final TimedRecycler mRecycler = new TimedRecycler();
    private final Rows mRows = new Rows();

    public AdapterViewReuseTest() {
        mRecycler.setAdapter(mRows);
    }

    private View obtain(final int position, final int size) {
        final int spec = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY);
        return mRecycler.getView(mParent, position, spec, spec);
    }

    @Test
    public void aCleanRecycledChildIsMeasuredForTheNewPatternSlot() {
        final View original = obtain(0, SIZE);
        original.layout(0, 0, SIZE, SIZE);
        mRecycler.recycle(original);
        final View smaller = obtain(1, SIZE / 2);
        assertThat(smaller).isSameAs(original);
        assertThat(smaller.getMeasuredWidth()).isEqualTo(SIZE / 2);
        assertThat(smaller.getMeasuredHeight()).isEqualTo(SIZE / 2);
    }

    @Test
    public void ignoredViewTypesAlwaysReceiveAnEmptyConvertView() {
        mRows.mType = Adapter.IGNORE_ITEM_VIEW_TYPE;
        final View original = obtain(0, SIZE);
        mRecycler.recycle(original);
        assertThat(obtain(1, SIZE)).isNotSameAs(original);
        assertThat(mRows.mCreates).isEqualTo(2);
    }

    @Test
    public void anOldLargeViewportRetainsAtMostFiveScrapViewsOfOneType() {
        final View[] largeViewport = new View[COUNT];
        for (int index = 0; index < COUNT; index++) largeViewport[index] = obtain(index, SIZE);
        for (final View view : largeViewport) mRecycler.recycle(view);
        for (int index = 0; index < COUNT; index++) obtain(index, SIZE);
        assertThat(mRows.mCreates).isEqualTo(COUNT * 2 - 5);
    }

    @Test
    public void aReversalReusesTheLastBoundRowsAndEvictsTheOldest() {
        mRecycler.setItemViewCacheSize(2);
        final View first = obtain(0, SIZE);
        final View middle = obtain(1, SIZE);
        final View last = obtain(2, SIZE);
        mRecycler.recycleDetached(first);
        mRecycler.recycleDetached(middle);
        mRecycler.recycleDetached(last);
        assertThat(obtain(2, SIZE)).isSameAs(last);
        assertThat(obtain(1, SIZE)).isSameAs(middle);
        assertThat(mRows.mBinds).isEqualTo(3);
        assertThat(obtain(0, SIZE)).isSameAs(first);
        assertThat(mRows.mBinds).isEqualTo(4);
    }

    @Test
    public void smallerCacheAndInvalidationReturnBoundRowsToReusableScrap() {
        mRecycler.setItemViewCacheSize(2);
        mRecycler.recycleDetached(obtain(0, SIZE));
        mRecycler.recycleDetached(obtain(1, SIZE));
        mRecycler.setItemViewCacheSize(1);
        obtain(0, SIZE);
        mRecycler.invalidateBoundViews();
        obtain(1, SIZE);
        assertThat(mRows.mCreates).isEqualTo(2);
        assertThat(mRows.mBinds).isEqualTo(4);
    }

    @Test
    public void legacyBindingAndNonrecyclableRowsNeverUseThePositionCacheByDefault() {
        mRecycler.recycleDetached(obtain(0, SIZE));
        obtain(0, SIZE);
        assertThat(mRows.mBinds).isEqualTo(2);
        mRecycler.setItemViewCacheSize(2);
        mRows.mType = Adapter.IGNORE_ITEM_VIEW_TYPE;
        mRecycler.recycleDetached(obtain(1, SIZE));
        obtain(1, SIZE);
        assertThat(mRows.mCreates).isEqualTo(3);
    }

    @Test
    public void requestedPrefetchOnlyBindsTheMissingRowWhenTheObservedCostFits() {
        mRecycler.setItemPrefetchEnabled(true);
        obtain(0, SIZE);
        final int spec = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        mRecycler.prefetch(mParent, 1, spec, spec, mRecycler.mNow);
        assertThat(mRows.mBinds).isOne();
        mRecycler.prefetch(mParent, 1, spec, spec, mRecycler.mNow + 500);
        assertThat(mRows.mBinds).isEqualTo(2);
        mRecycler.prefetch(mParent, 1, spec, spec, mRecycler.mNow + 500);
        final View row = obtain(1, SIZE / 2);
        assertThat(mRows.mBinds).isEqualTo(2);
        assertThat(row.getMeasuredWidth()).isEqualTo(SIZE / 2);
        mRecycler.recycleDetached(row);
        mRecycler.setItemPrefetchEnabled(false);
        mRecycler.prefetch(mParent, 2, spec, spec, mRecycler.mNow + 500);
        obtain(1, SIZE);
        assertThat(mRows.mBinds).isEqualTo(3);
    }

    @Test
    public void aFullPrefetchCacheRebindsItsOldestCompatibleTileAtTheObservedReuseCost() {
        mRecycler.setItemPrefetchEnabled(true);
        mRecycler.setItemViewCacheSize(2);
        mRecycler.mStep = 10_000;
        final View donor = obtain(0, SIZE);
        final View recent = obtain(1, SIZE);
        mRecycler.recycle(donor);
        mRecycler.mStep = 10;
        mRecycler.recycleDetached(obtain(2, SIZE));
        mRecycler.recycleDetached(recent);
        final int spec = View.MeasureSpec.makeMeasureSpec(SIZE / 2, View.MeasureSpec.EXACTLY);
        assertThat(mRecycler.prefetch(mParent, 3, spec, spec, mRecycler.mNow + 300)).isTrue();
        assertThat(obtain(3, SIZE / 2)).isSameAs(donor);
        assertThat(donor.getMeasuredHeight()).isEqualTo(SIZE / 2);
        assertThat(obtain(1, SIZE)).isSameAs(recent);
        assertThat(mRows.mCreates).isEqualTo(2);
        assertThat(mRows.mBinds).isEqualTo(4);
    }

    @Test
    public void aPrefetchWithSpaceInTheCacheKeepsAnExistingBinding() {
        mRecycler.setItemPrefetchEnabled(true);
        mRecycler.setItemViewCacheSize(2);
        final View original = obtain(0, SIZE);
        mRecycler.recycleDetached(original);
        assertThat(mRecycler.prefetch(mParent, 1, SIZE, SIZE, Long.MAX_VALUE)).isTrue();
        assertThat(obtain(0, SIZE)).isSameAs(original);
        assertThat(mRows.mBinds).isEqualTo(2);
        assertThat(mRows.mCreates).isEqualTo(2);
    }

    @Test
    public void anIncompatibleEvictionNeverSacrificesANewerSameTypeBinding() {
        mRecycler.setItemPrefetchEnabled(true);
        mRecycler.setItemViewCacheSize(2);
        mRows.mType = 1;
        mRecycler.recycleDetached(obtain(0, SIZE));
        mRows.mType = 0;
        final View recent = obtain(1, SIZE);
        mRecycler.recycleDetached(recent);
        assertThat(mRecycler.prefetch(mParent, 2, SIZE, SIZE, Long.MAX_VALUE)).isTrue();
        assertThat(obtain(1, SIZE)).isSameAs(recent);
        assertThat(mRows.mCreates).isEqualTo(3);
        assertThat(mRows.mBinds).isEqualTo(3);
    }

    @Test
    public void aTransientScrapDonorCannotAdmitACreateAtTheCheaperReuseCost() {
        mRecycler.setItemPrefetchEnabled(true);
        mRecycler.mStep = 10_000;
        final View donor = obtain(0, SIZE);
        mRecycler.recycle(donor);
        mRecycler.mStep = 10;
        final View reused = obtain(1, SIZE);
        assertThat(reused).isSameAs(donor);
        mRecycler.recycle(reused);
        reused.setHasTransientState(true);
        final int spec = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        mRecycler.prefetch(mParent, 2, spec, spec, mRecycler.mNow + 300);
        assertThat(mRows.mBinds).isEqualTo(2);
        mRecycler.prefetch(mParent, 2, spec, spec, mRecycler.mNow + 20_000);
        assertThat(mRows.mBinds).isEqualTo(3);
        assertThat(mRows.mCreates).isEqualTo(2);
    }

    @Test
    public void aHealthySecondScrapDonorStillAdmitsTheObservedReuseCost() {
        mRecycler.setItemPrefetchEnabled(true);
        mRecycler.mStep = 10_000;
        final View first = obtain(0, SIZE);
        final View second = obtain(1, SIZE);
        mRecycler.recycle(first);
        mRecycler.mStep = 10;
        final View reused = obtain(2, SIZE);
        mRecycler.recycle(reused);
        mRecycler.recycle(second);
        reused.setHasTransientState(true);
        final int spec = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        mRecycler.prefetch(mParent, 3, spec, spec, mRecycler.mNow + 300);
        assertThat(mRows.mBinds).isEqualTo(4);
        assertThat(mRows.mCreates).isEqualTo(2);
    }

    @Test
    public void aSlowFirstBindDoesNotPermanentlyPreventPrefetch() {
        mRecycler.setItemPrefetchEnabled(true);
        mRecycler.mStep = 10_000;
        obtain(0, SIZE);
        mRecycler.mStep = 10;
        final int spec = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        mRecycler.prefetch(mParent, 1, spec, spec, mRecycler.mNow + 2_000);
        assertThat(mRows.mBinds).isOne();

        for (int position = 1; position < COUNT - 1; position++) obtain(position, SIZE);
        mRecycler.prefetch(mParent, COUNT - 1, spec, spec, mRecycler.mNow + 2_000);
        assertThat(mRows.mBinds).isEqualTo(COUNT);
    }

    @Test
    public void disabledUnknownAndIgnoredPrefetchesDoNoWorkAndANewAdapterStartsCold() {
        final int spec = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        mRecycler.prefetch(mParent, 0, spec, spec, 500);
        mRecycler.setItemPrefetchEnabled(true);
        mRecycler.prefetch(mParent, 0, spec, spec, 500);
        assertThat(mRows.mBinds).isZero();
        obtain(0, SIZE);
        mRows.mType = Adapter.IGNORE_ITEM_VIEW_TYPE;
        mRecycler.prefetch(mParent, 1, spec, spec, 500);
        assertThat(mRows.mBinds).isOne();
        mRows.mType = 0;
        mRecycler.prefetch(mParent, -1, spec, spec, 500);
        mRecycler.prefetch(mParent, COUNT, spec, spec, 500);
        mRecycler.setAdapter(mRows);
        mRecycler.prefetch(mParent, 1, spec, spec, 500);
        assertThat(mRows.mBinds).isOne();
    }

    private static final class TimedRecycler extends AdapterViewManager {
        private long mNow;
        private long mStep = 10;

        @Override
        long nanoTime() {
            mNow += mStep;
            return mNow;
        }
    }

    private static final class Rows extends BaseAdapter {
        private int mType;
        private int mCreates;
        private int mBinds;

        @Override
        public int getCount() {
            return COUNT;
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
        public int getItemViewType(final int position) {
            return mType;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBinds++;
            if (convertView != null) return convertView;
            mCreates++;
            final View view = new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(-1, -1));
            return view;
        }
    }
}
