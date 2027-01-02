// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class ImmediateRevealPendingJumpReentryTest extends ImmediateRevealTestSupport {

    @Test
    public void replacingRowsAndReselectingDuringTheJumpIdReadKeepsTheNewId() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        final Rows replacement = new Rows();
        replacement.mFirstId = 10;
        mRows.mOnId = new OnNextIdRead(mRows, new ReplaceAndSelect(list, replacement));
        list.setSelection(12);
        assertThat(list.getSelectedItemId()).isEqualTo(22L);
        replacement.mFirstId--;
        replacement.mCount++;
        replacement.notifyDataSetChanged();
        assertSelectionCentered(list, 13, 22L);
    }

    @Test
    public void aLayoutSelectionDuringThePendingJumpRemapOwnsTheJump() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(12);
        mRows.mOnId = new SelectThroughLayout(list, 27);
        mRows.notifyDataSetChanged();
        assertSelectionCentered(list, 27, 27L);
    }

    @Test
    public void aLayoutSelectionDuringTheInitialIdReadOwnsTheJump() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        mRows.mOnId = new SelectThroughLayout(list, 27);
        list.setSelection(12);
        assertSelectionCentered(list, 27, 27L);
    }

    @Test
    public void aLayoutSelectionDuringThePendingJumpInsertUsesTheCurrentPosition() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(12);
        mRows.mOnId = new SelectThroughLayout(list, 27);
        new Prepend(mRows).run();
        assertSelectionCentered(list, 27, 26L);
    }

    @Test
    public void aNewSelectionDuringTheJumpIdReadSurvivesARefresh() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        mRows.mOnId = new OnNextIdRead(mRows, new SelectRow(list, 27));
        list.setSelection(12);
        assertThat(list.getSelectedItemPosition()).isEqualTo(27);
        mRows.mFirstId--;
        mRows.mCount++;
        mRows.notifyDataSetChanged();
        assertSelectionCentered(list, 28, 27L);
    }

    @Test
    public void aReplacementDuringPendingJumpLookupSelectsItsOwnRow() {
        final AbstractAdapterView<BaseAdapter, ?> list = reattachedSelectingList();
        final Rows replacement = new Rows();
        replacement.mFirstId = 1000;
        list.setSelection(27);
        mRows.mOnId = new ReplaceAndSelect(list, replacement);
        mRows.notifyDataSetChanged();
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        assertThat(list.getSelectedItemId()).isEqualTo(1012L);
        layout(list);
        assertThat(list.getSelectedView()).isNotNull();
        assertThat(list.getSelectedView().getLeft()).isEqualTo(96);
    }

    @Test
    public void invalidatingDuringAPendingJumpCanClearTheAdapter() {
        final AbstractAdapterView<BaseAdapter, ?> list = reattachedSelectingList();
        list.setSelection(27);
        mRows.mOnId = new ReplaceRows(list, null);
        mRows.notifyDataSetInvalidated();
        assertThat(list.getAdapter()).isNull();
        assertThat(list.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        layout(list);
        assertThat(list.getChildCount()).isZero();
    }

    @Test
    public void aNewSelectionDuringThePendingJumpRemapOwnsTheJump() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(12);
        mRows.mOnId = new SelectRow(list, 27);
        mRows.notifyDataSetChanged();
        assertSelectionCentered(list, 27, 27L);
    }

    @Test
    public void replacingRowsDuringTheInitialSelectionIdReadKeepsTheNewSelection() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        final Rows replacement = new Rows();
        replacement.mFirstId = 1000;
        mRows.mOnId = new ReplaceAndSelect(list, replacement);
        list.setSelection(27);
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertSelectionCentered(list, 12, 1012L);
    }

    @Test
    public void replacingRowsWithNullDuringTheInitialIdReadClearsTheSelection() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        mRows.mOnId = new ReplaceRows(list, null);
        list.setSelection(27);
        assertThat(list.getAdapter()).isNull();
        assertThat(list.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(list.sceneLayout().mRequests.hasPendingJump()).isFalse();
        layout(list);
        assertThat(list.getChildCount()).isZero();
    }

    @Test
    public void insertingRowsDuringTheJumpIdReadKeepsTheNewSelection() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        mRows.mOnId = new OnNextIdRead(mRows, new Prepend(mRows));
        list.setSelection(12);
        assertThat(mRows.mCount).isEqualTo(51);
        assertSelectionCentered(list, 13, 12L);
    }

    @Test
    public void aNewSelectionDuringThePendingJumpInsertUsesTheCurrentPosition() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(12);
        mRows.mOnId = new SelectRow(list, 27);
        new Prepend(mRows).run();
        assertSelectionCentered(list, 27, 26L);
    }

    @Test
    public void aPendingJumpFollowsAnInsertDuringTheFallbackIdRead() {
        final Rows rows = new PrependingLookupRows(27L, 0);
        final AbstractAdapterView<BaseAdapter, ?> list = pendingSelection(rows);
        rows.mCount = 12;
        rows.mOnId = new Prepend(rows);
        rows.notifyDataSetChanged();
        assertThat(rows.getCount()).isEqualTo(13);
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        assertThat(list.getSelectedItemId()).isEqualTo(11L);
        assertSelectionCentered(list, 12, 11L);
    }

    @Test
    public void aPendingJumpStaysInBoundsWhenTheFallbackIdReadShrinksTheListAgain() {
        final Rows rows = new PrependingLookupRows(27L, 0);
        final AbstractAdapterView<BaseAdapter, ?> list = pendingSelection(rows);
        rows.mCount = 12;
        rows.mOnId = new ShrinkRows(rows);
        rows.notifyDataSetChanged();
        assertThat(rows.getCount()).isEqualTo(2);
        assertThat(list.getSelectedItemPosition()).isEqualTo(1);
        assertThat(list.getSelectedItemId()).isEqualTo(1L);
        assertThat(list.getSelectedItem()).isEqualTo(1);
        assertSelectionCentered(list, 1, 1L);
    }

    @Test
    public void aPendingJumpFollowsANewerLayoutSelectionThroughAPrepend() {
        final AbstractAdapterView<BaseAdapter, ?> list = pendingSelection(mRows);
        mRows.mOnId = new InOrder(new SelectThroughLayout(list, 12), new Prepend(mRows));
        mRows.notifyDataSetChanged();
        assertThat(list.getSelectedItemPosition()).isEqualTo(13);
        assertThat(list.getSelectedItemId()).isEqualTo(12L);
        assertSelectionCentered(list, 13, 12L);
    }

    @Test
    public void aPendingJumpRemapsTheReplacementSelectionOnItsOwnInsert() {
        final AbstractAdapterView<BaseAdapter, ?> list = pendingSelection(mRows);
        final Rows replacement = new Rows();
        replacement.mFirstId = 1000;
        mRows.mOnId = new InOrder(new ReplaceRows(list, replacement), new Prepend(replacement));
        mRows.notifyDataSetChanged();
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(list.getSelectedItemPosition()).isEqualTo(28);
        assertThat(list.getSelectedItemId()).isEqualTo(1027L);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(28);
        assertThat(list.getSelectedItemId()).isEqualTo(1027L);
    }

    @Test
    public void aPendingJumpKeepsTheSelectedIdWhenARevealPrecedesAnotherInsert() {
        final AbstractAdapterView<BaseAdapter, ?> list = pendingSelection(mRows);
        mRows.mFirstId--;
        mRows.mCount++;
        mRows.mOnId = new InOrder(new Reveal(list, 12), new Prepend(mRows));
        mRows.notifyDataSetChanged();
        assertThat(list.getSelectedItemPosition()).isEqualTo(29);
        assertThat(list.getSelectedItemId()).isEqualTo(27L);
        assertRevealAndSelection(list, 13, 29, 27L);
    }

    @Test
    public void aPendingJumpKeepsANewerRevealInBoundsAfterRepeatedEdits() {
        final AbstractAdapterView<BaseAdapter, ?> list = pendingSelection(mRows);
        mRows.mCount = 12;
        mRows.mOnId = new InOrder(new Reveal(list, 5), new Prepend(mRows, 4));
        mRows.notifyDataSetChanged();
        assertThat(list.getSelectedItemPosition()).isBetween(0, mRows.getCount() - 1);
        assertRevealAndSelection(list, 9, 15, 11L);
    }

    @Test
    public void aPendingJumpLeavesANewerInterruptedSelectionForLayout() {
        final AbstractAdapterView<BaseAdapter, ?> list = pendingSelection(mRows);
        mRows.mOnId = new InOrder(new SelectRow(list, 12), new InterruptedRefresh(mRows));
        mRows.notifyDataSetChanged();
        assertThat(mRows.getCount()).isEqualTo(55);
        assertSelectionCentered(list, 17, 12L);
    }

    @Test
    public void aPendingJumpClearsSelectionWhenTheLastLookupEmptiesTheAdapter() {
        final InterruptingRows rows = new InterruptingRows();
        final AbstractAdapterView<BaseAdapter, ?> list = pendingSelection(rows);
        rows.shrinkDuringLookups(null);
        assertThat(rows.getCount()).isZero();
        assertThat(list.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(list.getSelectedItemId()).isEqualTo(AdapterView.INVALID_ROW_ID);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(list.getChildCount()).isZero();
    }

    @Test
    public void aPendingJumpYieldsToANewerSelectionDuringTheDeferredCount() {
        final InterruptingRows rows = new InterruptingRows();
        final AbstractAdapterView<BaseAdapter, ?> list = pendingSelection(rows);
        rows.shrinkDuringLookups(new SelectRow(list, 5));
        assertThat(list.getSelectedItemPosition()).isEqualTo(5);
        assertThat(list.getSelectedItemId()).isEqualTo(1L);
        assertSelectionCentered(list, 5, 1L);
    }

    @Test
    public void aPendingJumpKeepsANewerRevealDuringTheDeferredCount() {
        final InterruptingRows rows = new InterruptingRows();
        final AbstractAdapterView<BaseAdapter, ?> list = pendingSelection(rows);
        rows.shrinkDuringLookups(new Reveal(list, 5));
        assertThat(list.getSelectedItemPosition()).isEqualTo(15);
        assertThat(list.getSelectedItemId()).isEqualTo(11L);
        assertRevealAndSelection(list, 5, 15, 11L);
    }

    @Test
    public void aPendingJumpCannotRestoreSelectionAfterRemovalDuringTheDeferredCount() {
        final InterruptingRows rows = new InterruptingRows();
        final AbstractAdapterView<BaseAdapter, ?> list = pendingSelection(rows);
        rows.shrinkDuringLookups(new ReplaceRows(list, null));
        assertThat(list.getAdapter()).isNull();
        assertThat(list.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(list.getChildCount()).isZero();
    }

    @Test
    public void aPendingJumpKeepsTheReplacementSelectionDuringTheDeferredCount() {
        final InterruptingRows rows = new InterruptingRows();
        final AbstractAdapterView<BaseAdapter, ?> list = pendingSelection(rows);
        final Rows replacement = new Rows();
        replacement.mFirstId = 1000;
        rows.shrinkDuringLookups(new ReplaceAndSelect(list, replacement));
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        assertSelectionCentered(list, 12, 1012L);
    }

    @Test
    public void aPendingJumpFollowsItsIdThroughInsertsDuringRefreshLookup() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(27);
        mRows.mFirstId--;
        mRows.mCount++;
        mRows.mOnId = new Prepend(mRows, 2);
        mRows.notifyDataSetChanged();
        assertThat(mRows.getCount()).isEqualTo(53);
        assertThat(list.getSelectedItemPosition()).isEqualTo(30);
        assertThat(list.getSelectedItemId()).isEqualTo(27L);
        assertThat(list.getSelectedItem()).isEqualTo(27);
        assertSelectionCentered(list, 30, 27L);
    }

    @Test
    public void aPendingJumpFollowsItsIdThroughInsertsDuringAnIndexedLookup() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        final Rows rows = new PrependingLookupRows(27L, 2);
        list.setAdapter(rows);
        layout(list);
        list.setSelection(27);
        rows.mFirstId--;
        rows.mCount++;
        rows.notifyDataSetChanged();
        assertThat(list.getSelectedItemPosition()).isEqualTo(30);
        assertThat(list.getSelectedItemId()).isEqualTo(27L);
        assertThat(rows.getCount()).isEqualTo(53);
        assertSelectionCentered(list, 30, 27L);
    }

    @Test
    public void aPendingJumpExposesTheLastSurvivorBeforeLayoutAfterAShrink() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(27);
        mRows.mCount = 12;
        mRows.notifyDataSetChanged();
        assertThat(list.getSelectedItemPosition()).isEqualTo(11);
        assertThat(list.getSelectedItemId()).isEqualTo(11L);
        assertThat(list.getSelectedItem()).isEqualTo(11);
        assertSelectionCentered(list, 11, 11L);
    }

    @Test
    public void aPendingJumpYieldsToANewerSelectionAndItsPrepend() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(27);
        mRows.mOnId = new SelectAndPrepend(list, mRows, 12);
        mRows.notifyDataSetChanged();
        assertThat(list.getSelectedItemPosition()).isEqualTo(13);
        assertThat(list.getSelectedItemId()).isEqualTo(12L);
        assertSelectionCentered(list, 13, 12L);
    }

    @Test
    public void aPendingJumpKeepsTheExposedPositionInBoundsWhenShrinkingDuringRepeatedEdits() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(27);
        mRows.mCount = 12;
        mRows.mOnId = new Prepend(mRows, 12);
        mRows.notifyDataSetChanged();
        mRows.mOnId = null;
        final int expected = mRows.getCount() - 1;
        assertThat(list.getSelectedItemPosition()).isEqualTo(expected);
        assertThat(list.getSelectedItemId()).isEqualTo(11L);
        assertSelectionCentered(list, expected, 11L);
    }

    @Test
    public void aPendingJumpYieldsToANewerRevealAfterAPrepend() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(27);
        mRows.mFirstId--;
        mRows.mCount++;
        mRows.mOnId = new Reveal(list, 12);
        mRows.notifyDataSetChanged();
        assertThat(list.getSelectedItemPosition()).isEqualTo(28);
        assertThat(list.getSelectedItemId()).isEqualTo(27L);
        layout(list);
        assertThat(row(list, 12)).isNotNull();
        assertThat(row(list, 28)).isNull();
    }

    @Test
    public void aPendingJumpLimitsLookupsEvenWhenEachReadInsertsAgain() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(27);
        mRows.mFirstId--;
        mRows.mCount++;
        mRows.mOnId = new Prepend(mRows, 12);
        mRows.notifyDataSetChanged();
        assertThat(mRows.getCount()).isLessThan(63);
        mRows.mOnId = null;
        assertSelectionCentered(list, 27 - mRows.mFirstId, 27L);
    }

    @Test
    public void replacingAPlatformAdapterDuringJumpLookupAfterReattachKeepsSelection() {
        checkReattachment(false);
    }

    @Test
    public void replacingAPlatformAdapterDuringCheckedIdLookupAfterReattachKeepsSelection() {
        checkReattachment(true);
    }

    @Test
    public void replacingTheAdapterDuringAnInsertionKeepsTheCheckedItemInTheNewList() {
        final ListView<BaseAdapter> list = attachedListWithCheckedItem();
        final Rows replacement = new Rows();
        mRows.mOnId = new ReplaceRows(list, replacement);
        mRows.mFirstId--;
        mRows.mCount++;
        mRows.notifyItemRangeInserted(0, 1);
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(list.getCheckedItemIds()).containsExactly(1L);
        layout(list);
        assertThat(list.isItemChecked(1)).isTrue();
    }

    @Test
    public void reattachingTheSameListDuringAnInsertionKeepsTheCheckedItem() {
        final ListView<BaseAdapter> list = attachedListWithCheckedItem();
        mRows.mOnId = new Reattach(mRoot, list);
        mRows.mFirstId--;
        mRows.mCount++;
        mRows.notifyItemRangeInserted(0, 1);
        assertThat(mRows.mOnId).isNull();
        assertThat(list.getCheckedItemIds()).containsExactly(1L);
        layout(list);
        assertThat(list.isItemChecked(2)).isTrue();
    }

    @Test
    public void aNewSelectionDuringSelectedIdLookupSupersedesThePreviousSelection() {
        assertNewSelectionDuringLookup(25);
    }

    @Test
    public void reselectingTheSamePositionAfterAPrependKeepsItsNewId() {
        assertNewSelectionDuringLookup(12);
    }

    private AbstractAdapterView<BaseAdapter, ?> pendingSelection(final Rows rows) {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        if (rows != mRows) list.setAdapter(rows);
        layout(list);
        list.setSelection(27);
        return list;
    }

    private static void assertRevealAndSelection(
            final AbstractAdapterView<BaseAdapter, ?> list,
            final int revealed,
            final int selected,
            final long id) {
        for (int pass = 0; pass < 2; pass++) {
            layout(list);
            assertThat(row(list, revealed)).isNotNull();
            assertThat(row(list, revealed).getTop()).isZero();
            assertThat(row(list, selected)).isNull();
            assertThat(list.getSelectedItemPosition()).isEqualTo(selected);
            assertThat(list.getSelectedItemId()).isEqualTo(id);
        }
    }

    private static final class InterruptedRefresh implements Runnable {
        private final Rows mRows;

        InterruptedRefresh(final Rows rows) {
            mRows = rows;
        }

        @Override
        public void run() {
            mRows.mFirstId--;
            mRows.mCount++;
            mRows.mOnId = new Prepend(mRows, 4);
            mRows.notifyDataSetChanged();
        }
    }

    private static final class InterruptingRows extends Rows {
        private int mRemaining;
        private Runnable mAfterEdits;
        private Runnable mOnDeferredCount;

        void shrinkDuringLookups(final Runnable action) {
            final Rows rows = this;
            rows.mCount = 12;
            mRemaining = 4;
            mAfterEdits = action;
            notifyDataSetChanged();
        }

        @Override
        public long getItemId(final int position) {
            if (mRemaining > 0) interruptLookup();
            return super.getItemId(position);
        }

        private void interruptLookup() {
            mRemaining--;
            if (mRemaining == 0 && mAfterEdits == null) {
                final Rows rows = this;
                rows.mCount = 0;
                notifyDataSetChanged();
            } else {
                new Prepend(this).run();
                if (mRemaining == 0) mOnDeferredCount = mAfterEdits;
            }
        }

        @Override
        public int getCount() {
            final Runnable action = mOnDeferredCount;
            mOnDeferredCount = null;
            if (action != null) action.run();
            return super.getCount();
        }
    }

    private void checkReattachment(final boolean checked) {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        final PlatformRows plain = new PlatformRows(mRows);
        list.setAdapter(plain);
        layout(list);
        if (checked) {
            list.setMultiSelectEnabled(true);
            list.setItemChecked(1, true);
        }
        mRoot.removeView(list);
        if (checked) list.sceneLayout().listenForDataSetChanges();
        mRoot.addView(list);
        layout(list);
        list.setSelection(27);
        final Rows replacement = new Rows();
        plain.mReplacePosition = checked ? 1 : 27;
        plain.mOnId = new ReplaceRows(list, replacement);
        plain.notifyDataSetChanged();
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(list.getSelectedItemPosition()).isEqualTo(27);
        if (checked) assertThat(list.getCheckedItemIds()).containsExactly(1L);
        assertSelectionCentered(list, 27, 27L);
    }

    private static final class PlatformRows extends BaseAdapter {
        private final Rows mRows;
        private int mReplacePosition;
        private Runnable mOnId;

        PlatformRows(final Rows rows) {
            mRows = rows;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getCount() {
            return mRows.getCount();
        }

        @Override
        public Object getItem(final int position) {
            return mRows.getItem(position);
        }

        @Override
        public long getItemId(final int position) {
            if (position == mReplacePosition && mOnId != null) {
                final Runnable callback = mOnId;
                mOnId = null;
                callback.run();
            }
            return mRows.getItemId(position);
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            return mRows.getView(position, convert, parent);
        }
    }

    private ListView<BaseAdapter> attachedListWithCheckedItem() {
        final ListView<BaseAdapter> list = new ListView<>(mActivity);
        list.setAdapter(mRows);
        mActivity.setContentView(mRoot);
        mRoot.addView(list);
        layout(list);
        list.setSelection(27);
        list.setMultiSelectEnabled(true);
        list.setItemChecked(1, true);
        return list;
    }

    private static final class Reattach implements Runnable {
        private final ViewGroup mParent;
        private final View mList;

        Reattach(final ViewGroup parent, final View list) {
            mParent = parent;
            mList = list;
        }

        @Override
        public void run() {
            mParent.removeView(mList);
            mParent.addView(mList);
        }
    }

    private void assertNewSelectionDuringLookup(final int position) {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(12);
        layout(list);
        list.scrollToPositionWithOffset(20, 39);
        mRows.mRefreshes = 1;
        mRows.mOnRefreshId = new SelectRow(list, position);
        layout(list);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(position);
        assertThat(list.getSelectedItemId()).isEqualTo(position - 1L);
        assertThat(list.getSelectedView()).isNotNull();
        assertThat(list.getSelectedView().getTop()).isEqualTo(100);
    }
}
