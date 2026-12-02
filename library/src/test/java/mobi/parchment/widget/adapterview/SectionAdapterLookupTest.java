// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.database.DataSetObserver;
import android.view.View;
import android.view.ViewGroup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class SectionAdapterLookupTest {
    private final AdapterViewManager mRecycler = new AdapterViewManager();
    private final SectionAdapter mIsolated =
            new SectionAdapter(
                    3, SectionAdapter.StableIdMode.ISOLATED, SectionAdapter.ViewTypeMode.ISOLATED);
    private final Rows mPrefix = new Rows(-10, 10_000);
    private final IndexedRows mTarget = new IndexedRows(-10, 10_000);

    @Test
    public void isolatedLookupRoutesToTheKeyedIndexAndSurvivesCountAndOrderChanges() {
        mIsolated.insertSection(0, mPrefix, 3);
        mIsolated.insertSection(1, mTarget, 7);
        mIsolated.registerDataSetObserver(new Observer());
        mRecycler.setAdapter(mIsolated);
        final long id = mIsolated.getItemId(17_000);
        mPrefix.mReads = 0;
        mTarget.mReads = 0;
        assertThat(mRecycler.findStableId(id, -1)).isEqualTo(17_000);
        assertThat(mPrefix.mReads).isZero();
        assertThat(mTarget.mReads).isBetween(1, 2);
        assertThat(mTarget.mQueries).isOne();
        mPrefix.mCount--;
        mPrefix.notifyItemRangeRemoved(0, 1);
        assertThat(mRecycler.findStableId(id, -1)).isEqualTo(16_999);
        mIsolated.removeSection(0);
        assertThat(mRecycler.findStableId(id, -1)).isEqualTo(7_000);
    }

    @Test
    public void aRemovedNamespaceOrAnIndexedMissDoesNoRowScan() {
        mIsolated.insertSection(0, mPrefix, 3);
        mIsolated.insertSection(1, mTarget, 7);
        final long id = mIsolated.getItemId(19_999);
        mRecycler.setAdapter(mIsolated);
        mTarget.mCount--;
        mTarget.mReads = 0;
        assertThat(mRecycler.findStableId(id, -1)).isEqualTo(-1);
        assertThat(mPrefix.mReads).isZero();
        assertThat(mTarget.mReads).isZero();
        assertThat(mTarget.mQueries).isOne();
        mIsolated.removeSection(1);
        mIsolated.insertSection(1, mTarget, 11);
        assertThat(mRecycler.findStableId(id, -1)).isEqualTo(-1);
        assertThat(mRecycler.findStableId(-1L, -1)).isEqualTo(-1);
        assertThat(mTarget.mQueries).isOne();
    }

    @Test
    public void invalidAndOutdatedChildHintsScanOnlyTheOwningSection() {
        mTarget.mCount = 4;
        mIsolated.insertSection(0, mPrefix, 3);
        mIsolated.insertSection(1, mTarget, 7);
        final long id = mIsolated.getItemId(10_002);
        mRecycler.setAdapter(mIsolated);
        mTarget.mHint = 0;
        assertThat(mRecycler.findStableId(id, -1)).isEqualTo(10_002);
        mTarget.mHint = 4;
        assertThat(mRecycler.findStableId(id, -1)).isEqualTo(10_002);
        assertThat(mTarget.mQueries).isEqualTo(2);
        assertThat(mPrefix.mReads).isZero();
    }

    @Test
    public void aSharedCompositeUsesNestedIndexesAndScansPlainChildrenForTheirFullWidthIds() {
        mIsolated.insertSection(0, mTarget, 7);
        final Rows plain = new Rows(Long.MAX_VALUE - 2, 3);
        final SectionAdapter shared = new SectionAdapter(4, true);
        shared.insertSection(0, mIsolated);
        shared.insertSection(1, plain);
        mRecycler.setAdapter(shared);
        final long id = shared.getItemId(6000);
        mTarget.mReads = 0;
        assertThat(mRecycler.findStableId(id, -1)).isEqualTo(6000);
        assertThat(mTarget.mQueries).isOne();
        assertThat(mTarget.mReads).isLessThanOrEqualTo(3);
        assertThat(plain.mReads).isZero();
        assertThat(mRecycler.findStableId(Long.MAX_VALUE, -1)).isEqualTo(10_002);
        assertThat(plain.mReads).isBetween(3, 4);
        assertThat(mRecycler.findStableId(Long.MIN_VALUE, -1)).isEqualTo(-1);
    }

    @Test
    public void anIsolatedLookupPreservesTheSignOfNegativeLocalIdsInPlainAndIndexedChildren() {
        final IndexedRows minimum = new IndexedRows(Integer.MIN_VALUE, 4);
        mIsolated.insertSection(0, mPrefix, 0);
        mIsolated.insertSection(1, minimum, Integer.MAX_VALUE);
        final long negativeOne = mIsolated.getItemId(9);
        final long minimumId = mIsolated.getItemId(10_000);
        assertThat(mIsolated.positionForStableId(negativeOne)).isEqualTo(9);
        assertThat(mIsolated.positionForStableId(minimumId)).isEqualTo(10_000);
        assertThat(minimum.mQueries).isOne();
    }

    @Test
    public void anUnstableCompositeReturnsNoStablePositionWithoutReadingChildren() {
        final SectionAdapter unstable = new SectionAdapter(2, false);
        unstable.insertSection(0, mTarget);
        assertThat(unstable.positionForStableId(-10L)).isEqualTo(-1);
        assertThat(mTarget.mReads).isZero();
        assertThat(mTarget.mQueries).isZero();
    }

    @Test
    public void aSharedLookupChecksAnIndexedChildBeforeScanningALargePlainSibling() {
        final Rows plain = new Rows(20_000, 10_000);
        final SectionAdapter shared = new SectionAdapter(2, true);
        shared.insertSection(0, plain);
        shared.insertSection(1, mTarget);
        assertThat(shared.positionForStableId(50)).isEqualTo(10_060);
        assertThat(plain.mReads).isZero();
        assertThat(mTarget.mQueries).isOne();
    }

    private static final class Observer extends DataSetObserver {}

    private static class Rows extends IncrementalAdapter {
        final long mBase;
        int mCount;
        int mReads;

        Rows(final long base, final int count) {
            mBase = base;
            mCount = count;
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
            mReads++;
            return mBase + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View view, final ViewGroup parent) {
            throw new AssertionError("An ID lookup must not bind a row");
        }
    }

    private static final class IndexedRows extends Rows implements StableIdLookup {
        private int mQueries;
        private Integer mHint;

        IndexedRows(final long base, final int count) {
            super(base, count);
        }

        @Override
        public int positionForStableId(final long id) {
            mQueries++;
            if (mHint != null) return mHint;
            final long position = id - mBase;
            return position >= 0 && position < mCount ? (int) position : -1;
        }
    }
}
