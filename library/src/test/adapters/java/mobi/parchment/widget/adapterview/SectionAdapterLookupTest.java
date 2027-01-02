// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.database.DataSetObserver;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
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

    @Test
    public void removingAnIndexedChildDuringLookupInvalidatesAHintBeforeTheFirstIdRead() {
        for (final boolean observed : new boolean[] {false, true}) {
            for (final boolean isolated : new boolean[] {false, true}) {
                final SectionAdapter parent = composite(isolated, observed);
                final IndexedRows rows = new IndexedRows(200, 2);
                parent.insertSection(0, rows, 7);
                final long id = parent.getItemId(1);
                rows.mReads = 0;
                rows.mOnLookup = () -> parent.removeSection(0);
                assertThat(parent.positionForStableId(id)).isEqualTo(-1);
                assertThat(rows.mReads).isZero();
                assertThat(parent.getCount()).isZero();
            }
        }
    }

    @Test
    public void sharedMissStopsBeforeScanningSiblingsAfterNestedRemoval() {
        final SectionAdapter parent = composite(false, true);
        final SectionAdapter nested = new SectionAdapter(1, true);
        final IndexedRows rows = new IndexedRows(200, 2);
        nested.insertSection(0, rows, 7);
        parent.insertSection(0, nested, 11);
        parent.insertSection(1, mPrefix, 12);
        rows.mOnLookup = () -> nested.removeSection(0);
        assertThat(parent.positionForStableId(50000L)).isEqualTo(-1);
        assertThat(mPrefix.mReads).isZero();
        assertThat(parent.getCount()).isEqualTo(mPrefix.mCount);
    }

    @Test
    public void collapseDuringPlainScanStopsAtTheInvalidatingRead() {
        for (final boolean isolated : new boolean[] {false, true}) {
            final SectionAdapter parent = composite(isolated, true);
            final Rows rows = new Rows(200, 3);
            parent.insertSection(0, rows, 7);
            final long id = parent.getItemId(2);
            rows.mReads = 0;
            rows.mOnRead = () -> parent.setSectionExpanded(7, false);
            assertThat(parent.positionForStableId(id)).isEqualTo(-1);
            assertThat(rows.mReads).isOne();
            parent.setSectionExpanded(7, true);
            assertThat(parent.positionForStableId(id)).isEqualTo(2);
        }
    }

    @Test
    public void removalFromCountStopsBeforeConsultingTheFormerChildIndex() {
        final SectionAdapter parent = composite(true, false);
        parent.insertSection(0, mTarget, 7);
        final long id = parent.getItemId(2);
        mTarget.mOnCount = () -> parent.removeSection(0);
        assertThat(parent.positionForStableId(id)).isEqualTo(-1);
        assertThat(mTarget.mQueries).isZero();
    }

    @Test
    public void readingLivePrefixCountsCanInvalidateAnAlreadyResolvedTarget() {
        final SectionAdapter parent = composite(true, false);
        parent.insertSection(0, mPrefix, 4);
        parent.insertSection(1, mTarget, 7);
        final long id = parent.getItemId(10005);
        mPrefix.mOnCount = () -> parent.removeSection(1);
        assertThat(parent.positionForStableId(id)).isEqualTo(-1);
        assertThat(parent.getCount()).isEqualTo(mPrefix.mCount);
    }

    @Test
    public void replacingTheSameSectionDuringHintValidationDiscardsOldCoordinates() {
        final SectionAdapter parent = composite(true, true);
        parent.insertSection(0, mTarget, 7);
        final long id = parent.getItemId(10);
        mTarget.mOnRead =
                () -> {
                    parent.removeSection(0);
                    parent.insertSection(0, mTarget, 7);
                };
        assertThat(parent.positionForStableId(id)).isEqualTo(-1);
        assertThat(parent.positionForStableId(id)).isEqualTo(10);
    }

    @Test
    public void sameSizeMoveDuringIdReadInvalidatesOldCoordinatesAcrossNestedSections() {
        for (final boolean observed : new boolean[] {false, true}) {
            for (final boolean isolated : new boolean[] {false, true}) {
                final SectionAdapter parent = composite(isolated, observed);
                final SectionAdapter nested = composite(false, false);
                final Rows rows = new Rows(200, 2);
                nested.insertSection(0, rows, 7);
                parent.insertSection(0, nested, 11);
                final long id = parent.getItemId(0);
                rows.mOnRead =
                        () -> {
                            rows.mReversed = true;
                            rows.notifyItemRangeMoved(0, 1, 1);
                        };
                assertThat(parent.positionForStableId(id)).isEqualTo(-1);
                assertThat(parent.positionForStableId(id)).isEqualTo(1);
            }
        }
    }

    @Test
    public void reentrantRemovalDuringCountingDoesNotExposeAPartialTotal() {
        final SectionAdapter parent = composite(false, false);
        parent.insertSection(0, mPrefix, 4);
        parent.insertSection(1, new Rows(100, 1), 5);
        parent.insertSection(2, mTarget, 7);
        mPrefix.mOnCount = () -> parent.removeSection(1);
        assertThat(parent.getCount()).isEqualTo(20_000);
    }

    @Test
    public void unobservedChildCannotInvalidateTheNextReadDuringAPlainScanOrHint() {
        for (final boolean isolated : new boolean[] {true, false}) {
            for (final boolean indexed : new boolean[] {true, false}) {
                final SectionAdapter parent = composite(isolated, false);
                final Rows rows = indexed ? new IndexedRows(200, 3) : new Rows(200, 3);
                parent.insertSection(0, rows, 7);
                final long id = parent.getItemId(2);
                rows.mReads = 0;
                final Runnable shrink =
                        () -> {
                            rows.mCount = 1;
                            rows.notifyItemRangeRemoved(1, 2);
                        };
                if (indexed) {
                    final IndexedRows hints = (IndexedRows) rows;
                    hints.mHint = 2;
                    hints.mOnLookup = shrink;
                } else {
                    rows.mOnRead = shrink;
                }
                assertThat(parent.positionForStableId(id)).isEqualTo(-1);
                assertThat(rows.mReads).isEqualTo(indexed ? 0 : 1);
                assertThat(parent.getCount()).isOne();
            }
        }
    }

    @Test
    public void unobservedPlatformChildShrinkingOnTheFirstReadStopsAScan() {
        final SectionAdapter parent = composite(false, false);
        final BaseAdapter child =
                new BaseAdapter() {
                    private int mSize = 2;

                    @Override
                    public int getCount() {
                        return mSize;
                    }

                    @Override
                    public Object getItem(final int position) {
                        return position;
                    }

                    @Override
                    public boolean hasStableIds() {
                        return true;
                    }

                    @Override
                    public long getItemId(final int position) {
                        if (position >= mSize) throw new IndexOutOfBoundsException();
                        mSize = 1;
                        notifyDataSetChanged();
                        return position;
                    }

                    @Override
                    public View getView(
                            final int position, final View view, final ViewGroup group) {
                        throw new AssertionError();
                    }
                };
        parent.insertSection(0, child, 7);
        assertThat(parent.positionForStableId(1L)).isEqualTo(-1);
        assertThat(parent.getCount()).isOne();
    }

    @Test
    public void livePrefixCountInvalidatesAResolvedChildTarget() {
        final SectionAdapter parent = composite(true, false);
        parent.insertSection(0, mPrefix, 4);
        parent.insertSection(1, mTarget, 7);
        final long id = parent.getItemId(10_005);
        mPrefix.mOnCount =
                () -> {
                    mTarget.mCount = 1;
                    mTarget.notifyDataSetChanged();
                };
        assertThat(parent.positionForStableId(id)).isEqualTo(-1);
        assertThat(parent.getCount()).isEqualTo(mPrefix.mCount + 1);
    }

    @Test
    public void unobservedChildNotifyingDuringCountCannotLeaveAScanWithAStaleLimit() {
        final SectionAdapter parent = composite(false, false);
        final Rows rows =
                new Rows(200, 3) {
                    @Override
                    public int getCount() {
                        final int before = mCount;
                        super.getCount();
                        return before;
                    }
                };
        parent.insertSection(0, rows, 7);
        rows.mOnCount =
                () -> {
                    rows.mCount = 1;
                    rows.notifyDataSetChanged();
                };
        assertThat(parent.positionForStableId(202L)).isEqualTo(-1);
        assertThat(parent.getCount()).isEqualTo(1);
    }

    @Test
    public void unobservedChildShrinkStopsSharedLookupBeforeScanningSiblings() {
        final SectionAdapter parent = composite(false, false);
        final Rows rows = new Rows(200, 3);
        final Rows sibling = new Rows(400, 3);
        parent.insertSection(0, rows, 7);
        parent.insertSection(1, sibling, 8);
        rows.mOnRead =
                () -> {
                    rows.mCount = 1;
                    rows.notifyDataSetChanged();
                };
        assertThat(parent.positionForStableId(401L)).isEqualTo(-1);
        assertThat(sibling.mReads).isZero();
        assertThat(parent.positionForStableId(401L)).isEqualTo(2);
    }

    private static SectionAdapter composite(final boolean isolated, final boolean observed) {
        final SectionAdapter parent =
                new SectionAdapter(
                        4,
                        isolated
                                ? SectionAdapter.StableIdMode.ISOLATED
                                : SectionAdapter.StableIdMode.SHARED,
                        SectionAdapter.ViewTypeMode.ISOLATED);
        if (observed) parent.registerDataSetObserver(new Observer());
        return parent;
    }

    private static final class Observer extends DataSetObserver {}

    private static class Rows extends IncrementalAdapter {
        final long mBase;
        int mCount;
        int mReads;
        Runnable mOnCount;
        Runnable mOnRead;
        boolean mReversed;

        Rows(final long base, final int count) {
            mBase = base;
            mCount = count;
        }

        @Override
        public int getCount() {
            final Runnable action = mOnCount;
            mOnCount = null;
            if (action != null) action.run();
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            if (position >= mCount) throw new IndexOutOfBoundsException();
            mReads++;
            final long id = mBase + (mReversed ? mCount - 1 - position : position);
            final Runnable action = mOnRead;
            mOnRead = null;
            if (action != null) action.run();
            return id;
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
        private Runnable mOnLookup;

        IndexedRows(final long base, final int count) {
            super(base, count);
        }

        @Override
        public int positionForStableId(final long id) {
            mQueries++;
            final Runnable action = mOnLookup;
            mOnLookup = null;
            if (action != null) action.run();
            if (mHint != null) return mHint;
            final long position = id - mBase;
            return position >= 0 && position < mCount ? (int) position : -1;
        }
    }
}
