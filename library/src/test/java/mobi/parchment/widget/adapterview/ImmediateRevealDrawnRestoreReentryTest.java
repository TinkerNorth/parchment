// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.os.Parcelable;
import android.util.SparseArray;
import android.view.View;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class ImmediateRevealDrawnRestoreReentryTest extends ImmediateRevealTestSupport {

    @Test
    public void aSelectionDuringTheFirstDrawnRestoreCountOwnsTheJump() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        new OnNextBoundsCheck(rows, new SelectRow(restored, 1)).run();
        assertSelectionCentered(restored, 1, 1001L);
    }

    @Test
    public void aSelectionDuringTheFirstDrawnRestoreCountAfterReloadOwnsTheJump() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        reloadDrawnRows(restored, rows);
        new OnNextBoundsCheck(rows, new SelectRow(restored, 1)).run();
        assertSelectionCentered(restored, 1, 1001L);
    }

    @Test
    public void aSelectionDuringTheFinalDrawnRestoreCountOwnsTheJump() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        duringFinalDrawnCount(rows, new SelectRow(restored, 1));
        assertSelectionCentered(restored, 1, 1001L);
    }

    @Test
    public void aRevealDuringTheFinalDrawnRestoreCountKeepsTheSelection() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        duringFinalDrawnCount(rows, new Reveal(restored, 1));
        layout(restored);
        assertThat(row(restored, 1)).isNotNull();
        assertThat(restored.getSelectedItemPosition()).isEqualTo(4);
        assertThat(restored.getSelectedItemId()).isEqualTo(1004L);
    }

    @Test
    public void anAdapterRemovalDuringTheFinalDrawnRestoreCountDiscardsTheSavedSelection() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        duringFinalDrawnCount(rows, new ReplaceRows(restored, null));
        layout(restored);
        assertThat(restored.getAdapter()).isNull();
        assertThat(restored.getChildCount()).isZero();
        final Rows replacement = new Rows();
        replacement.mFirstId = 2000;
        restored.setAdapter(replacement);
        layout(restored);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void aReplacementSelectionDuringTheFinalDrawnRestoreCountOwnsTheJump() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        final Rows replacement = new Rows();
        replacement.mFirstId = 2000;
        duringFinalDrawnCount(rows, new ReplaceAndSelect(restored, replacement));
        assertSelectionCentered(restored, 12, 2012L);
        assertThat(restored.getAdapter()).isSameAs(replacement);
    }

    @Test
    public void anotherStateDuringTheFinalDrawnRestoreCountReplacesTheSavedSelection() {
        final AbstractAdapterView<BaseAdapter, ?> source = list(R.layout.settle_list_center);
        source.setSelection(1);
        layout(source);
        final Parcelable newer = roundTrip(source.onSaveInstanceState());
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        duringFinalDrawnCount(rows, new RestoreAgain(restored, newer));
        layout(restored);
        assertSelectionCentered(restored, 1, 1001L);
    }

    @Test
    public void anEmptyListWaitsForRowsBeforeTheFinalDrawnRestoreCount() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        reloadDrawnRows(restored, rows);
        duringFinalDrawnCount(rows, new SelectRow(restored, 1));
        assertSelectionCentered(restored, 1, 1001L);
    }

    @Test
    public void selectingBeforeRestoringADrawnWindowReplacesTheSavedSelection() {
        final Rows rows = new Rows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        restored.setSelection(1);
        assertSelectionCentered(restored, 1, 1001L);
    }

    @Test
    public void revealingAnotherItemDuringAnchorLookupKeepsTheDrawnSelection() {
        final Rows rows = new PrependingLookupRows(0, 0);
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        rows.mOnId = new Reveal(restored, 1);
        layout(restored);
        assertThat(row(restored, 1)).isNotNull();
        assertThat(restored.getSelectedItemPosition()).isEqualTo(4);
        assertThat(restored.getSelectedItemId()).isEqualTo(1004L);
    }

    @Test
    public void revealingAnotherItemDuringDrawnSelectionLookupKeepsTheSelection() {
        final Rows rows = new PrependingLookupRows(0, 0);
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        rows.mOnId = new OnNextIdRead(rows, new Reveal(restored, 1));
        layout(restored);
        assertThat(row(restored, 1)).isNotNull();
        assertThat(restored.getSelectedItemPosition()).isEqualTo(4);
        assertThat(restored.getSelectedItemId()).isEqualTo(1004L);
    }

    @Test
    public void aDrawnSelectionUsesTheSmallerListAfterAnEditToItsFallbackRow() {
        final Rows rows = new PrependingLookupRows(0, 0);
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        rows.mOnId = new OnNextIdRead(rows, new TrimTail(rows));
        layout(restored);
        assertThat(rows.getCount()).isEqualTo(2);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(1);
        assertThat(restored.getSelectedItemId()).isEqualTo(1001L);
        assertThat(restored.getSelectedView()).isNotNull();
    }

    @Test
    public void aRefreshDuringFallbackRestoresTheOriginalDrawnItemAndItsOffset() {
        final Rows rows = new PrependingLookupRows(0, 0);
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        rows.mOnId = new OnNextIdRead(rows, new RestoreOriginalRows(rows));
        assertSelectionCentered(restored, 26, 25L);
        assertThat(restored.getFirstVisiblePosition()).isEqualTo(25);
    }

    @Test
    public void clearingTheAdapterDuringDrawnSelectionLookupLeavesNoSelection() {
        final Rows rows = new PrependingLookupRows(0, 0);
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        rows.mOnId = new OnNextIdRead(rows, new ReplaceRows(restored, null));
        layout(restored);
        assertThat(restored.getAdapter()).isNull();
        assertThat(restored.getChildCount()).isZero();
        assertThat(restored.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void aNewSelectionDuringDrawnSelectionLookupOwnsTheJump() {
        final Rows rows = new PrependingLookupRows(0, 0);
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        rows.mOnId = new OnNextIdRead(rows, new SelectRow(restored, 1));
        assertSelectionCentered(restored, 1, 1001L);
    }

    @Test
    public void replacingTheAdapterDuringAnchorLookupKeepsTheNewSelection() {
        final Rows rows = new Rows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        final Rows replacement = new Rows();
        replacement.mFirstId = 2000;
        rows.mOnId = new ReplaceAndSelect(restored, replacement);
        assertSelectionCentered(restored, 12, 2012L);
        assertThat(restored.getAdapter()).isSameAs(replacement);
    }

    @Test
    public void aRefreshDuringThePositionalRestoreCountRetriesTheSavedPosition() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restorePositionalGrid(rows);
        duringPositionalRestoreCount(rows, new ReplaceContents(rows));
        layout(restored);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(25);
        assertThat(restored.getSelectedView()).isNotNull();
    }

    @Test
    public void removingTheAdapterDuringThePositionalRestoreCountLeavesTheGridEmpty() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restorePositionalGrid(rows);
        duringPositionalRestoreCount(rows, new ReplaceRows(restored, null));
        layout(restored);
        assertThat(restored.getAdapter()).isNull();
        assertThat(restored.getChildCount()).isZero();
        assertThat(restored.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void replacingTheGridDuringThePositionalRestoreCountKeepsItsNewSelection() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restorePositionalGrid(rows);
        final Rows replacement = new Rows();
        replacement.mFirstId = 2000;
        duringPositionalRestoreCount(rows, new ReplaceAndSelect(restored, replacement));
        layout(restored);
        assertThat(restored.getAdapter()).isSameAs(replacement);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(12);
        assertThat(restored.getSelectedItemId()).isEqualTo(2012L);
        assertThat(restored.getSelectedView()).isNotNull();
    }

    @Test
    public void aSelectionDuringThePositionalRestoreCountOwnsTheJump() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restorePositionalGrid(rows);
        duringPositionalRestoreCount(rows, new SelectRow(restored, 12));
        layout(restored);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(12);
        assertThat(restored.getSelectedView()).isNotNull();
    }

    @Test
    public void aGridWithoutEditsKeepsItsSelectionAfterThePositionalRestoreCount() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restorePositionalGrid(rows);
        layout(restored);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(25);
        assertThat(restored.getSelectedView()).isNotNull();
    }

    @Test
    public void aNewViewportDuringTheDrawnSpanCountReplacesTheOlderAnchor() {
        assertDrawnSpanViewport(true);
    }

    @Test
    public void aNewViewportBeforeTheDrawnSpanCountReplacesTheOlderAnchor() {
        assertDrawnSpanViewport(false);
    }

    @Test
    public void aPrependDuringRefreshKeepsTheIdOfTheDrawnSelection() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(12);
        layout(list);
        final long selectedId = list.getSelectedItemId();
        mRows.mFirstId--;
        mRows.mCount++;
        mRows.mOnId = new Prepend(mRows);
        mRows.notifyDataSetChanged();
        layout(list);
        assertThat(mRows.getCount()).isEqualTo(52);
        assertThat(list.getSelectedItemId()).isEqualTo(selectedId);
        assertThat(list.getSelectedItemPosition()).isEqualTo(14);
    }

    @Test
    public void aRefreshDuringARevealMovesTheSelectionAndDestinationByStableId() {
        final AbstractAdapterView<BaseAdapter, ?> list = reattachedSelectingList();
        final long selectedId = list.getSelectedItemId();
        mRows.mRefreshes = 1;
        list.scrollToPositionWithOffset(20, 39);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(1);
        assertThat(list.getSelectedItemId()).isEqualTo(selectedId);
        assertThat(row(list, 21).getLeft()).isEqualTo(55);
    }

    private static void reloadDrawnRows(
            final AbstractAdapterView<BaseAdapter, ?> restored, final Rows rows) {
        rows.mCount = 0;
        rows.notifyDataSetChanged();
        layout(restored);
        assertThat(restored.getChildCount()).isZero();
        rows.mCount = 5;
        rows.notifyDataSetChanged();
    }

    private static void duringFinalDrawnCount(final FallbackCountRows rows, final Runnable action) {
        final Rows data = rows;
        final Runnable onCount = new OnNextBoundsCheck(rows, action);
        data.mOnId = new OnNextIdRead(data, onCount);
    }

    private static final class RestoreAgain implements Runnable {
        private final AbstractAdapterView<BaseAdapter, ?> mRestored;
        private final Parcelable mState;

        RestoreAgain(final AbstractAdapterView<BaseAdapter, ?> restored, final Parcelable state) {
            mRestored = restored;
            mState = state;
        }

        @Override
        public void run() {
            mRestored.onRestoreInstanceState(mState);
        }
    }

    private static final class TrimTail implements Runnable {
        private final Rows mRows;

        TrimTail(final Rows rows) {
            mRows = rows;
        }

        @Override
        public void run() {
            mRows.mCount = 2;
            mRows.notifyItemRangeRemoved(2, 3);
        }
    }

    private static final class RestoreOriginalRows implements Runnable {
        private final Rows mRows;

        RestoreOriginalRows(final Rows rows) {
            mRows = rows;
        }

        @Override
        public void run() {
            mRows.mCount = 51;
            mRows.mFirstId = -1;
            mRows.notifyDataSetChanged();
        }
    }

    private AbstractAdapterView<BaseAdapter, ?> restorePositionalGrid(final Rows rows) {
        mRows.mStable = false;
        final AbstractAdapterView<BaseAdapter, ?> source = stackedGrid();
        source.setSelection(25);
        layout(source);
        final Parcelable saved = roundTrip(source.onSaveInstanceState());
        final StableLayoutManagerState state = (StableLayoutManagerState) saved;
        final UpdateTarget anchor = state.anchor();
        assertThat(anchor).isNotNull();
        assertThat(anchor.getId()).isNull();
        final AbstractAdapterView<BaseAdapter, ?> restored = stackedGrid();
        restored.setAdapter(rows);
        restored.onRestoreInstanceState(saved);
        return restored;
    }

    private static void duringPositionalRestoreCount(
            final FallbackCountRows rows, final Runnable action) {
        final Runnable onCount = new OnNextBoundsCheck(rows, action);
        new OnNextBoundsCheck(rows, onCount).run();
    }

    private void assertDrawnSpanViewport(final boolean duringLookup) {
        mRows.mStable = false;
        final GridView<BaseAdapter> fixed = stackedGrid();
        fixed.setFixedLaneCount(2);
        fixed.setSelection(7);
        layout(fixed);
        final int first = fixed.getFirstVisiblePosition();
        final int top = row(fixed, first).getTop();
        final SparseArray<Parcelable> newer = new SparseArray<>();
        fixed.saveHierarchyState(newer);
        assertThat(newer.get(fixed.getId())).isExactlyInstanceOf(LayoutManagerState.class);
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restorePositionalGrid(rows);
        ((GridView<?>) restored).setSpanSizeLookup(new SingleLane());
        if (duringLookup) {
            final Runnable next = new RestoreHierarchy(restored, newer);
            duringPositionalRestoreCount(rows, new OnNextBoundsCheck(rows, next));
        } else {
            restored.restoreHierarchyState(newer);
        }
        for (int pass = 0; pass < 2; pass++) {
            layout(restored);
            assertThat(restored.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
            assertThat(restored.getFirstVisiblePosition()).isEqualTo(first);
            assertThat(row(restored, first).getTop()).isEqualTo(top);
        }
    }

    private static final class RestoreHierarchy implements Runnable {
        private final View mHost;
        private final SparseArray<Parcelable> mState;

        RestoreHierarchy(final View host, final SparseArray<Parcelable> state) {
            mHost = host;
            mState = state;
        }

        @Override
        public void run() {
            mHost.restoreHierarchyState(mState);
        }
    }
}
