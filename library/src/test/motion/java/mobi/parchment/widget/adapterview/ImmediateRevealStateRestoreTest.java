// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.os.Parcelable;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import java.util.concurrent.TimeUnit;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class ImmediateRevealStateRestoreTest extends ImmediateRevealTestSupport {

    @Test
    public void anUndrawnSelectionSurvivesSavingAndRestoringAfterAPrepend() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        layout(list);
        final Rows replacement = new Rows();
        replacement.mFirstId = 1000;
        list.setAdapter(replacement);
        list.setSelection(12);
        final Parcelable saved = roundTrip(list.onSaveInstanceState());
        final AbstractAdapterView<BaseAdapter, ?> restored =
                list(R.layout.reveal_selecting_horizontal);
        final Rows moved = new Rows();
        moved.mFirstId = 999;
        restored.setAdapter(moved);
        restored.onRestoreInstanceState(saved);
        layout(restored);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(13);
        assertThat(restored.getSelectedItemId()).isEqualTo(1012L);
        assertThat(restored.getSelectedView()).isNotNull();
        assertThat(restored.getSelectedView().getLeft()).isEqualTo(96);
    }

    @Test
    public void aRestoredSelectionKeepsTheFocusedNeighborThroughAPrepend() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        list.setSelection(12);
        layout(list);
        assertThat(row(list, 12).requestFocusFromTouch()).isTrue();
        mRows.notifyDataSetChanged();
        list.setSelection(13);
        final Parcelable saved = roundTrip(list.onSaveInstanceState());
        final AbstractAdapterView<BaseAdapter, ?> restored =
                list(R.layout.reveal_selecting_horizontal);
        restored.onRestoreInstanceState(saved);
        mRows.mOnId = new OnNextIdRead(mRows, new Prepend(mRows));
        layout(restored);
        assertThat(mRows.getCount()).isEqualTo(51);
        assertThat(restored.getSelectedItemId()).isEqualTo(13L);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(14);
        assertThat(restored.getSelectedView().getLeft()).isEqualTo(96);
        assertThat(restored.findFocus()).isSameAs(row(restored, 13));
        layout(restored);
        assertThat(restored.findFocus()).isSameAs(row(restored, 13));
    }

    @Test
    public void savingBeforeLayoutKeepsABoundedEdgeForEarlierReaders() {
        assertSavedSnapEdge(true, 100, 96);
        assertSavedSnapEdge(true, 32, 130);
        assertSavedSnapEdge(false, 100, 96);
        assertSavedSnapEdge(false, 32, 130);
    }

    @Test
    public void theRestoredSnapUsesTheReplacementWidth() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        layout(list);
        final Rows replacement = new Rows();
        replacement.mExtent = 32;
        list.setAdapter(replacement);
        list.setSelection(12);
        final Parcelable saved = roundTrip(list.onSaveInstanceState());
        final AbstractAdapterView<BaseAdapter, ?> restored =
                list(R.layout.reveal_selecting_horizontal);
        restored.setAdapter(replacement);
        restored.onRestoreInstanceState(saved);
        layout(restored);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(12);
        assertThat(restored.getSelectedView().getLeft()).isEqualTo(130);
    }

    @Test
    public void aNewSelectionSupersedesTheUndrawnSelectionInRestoredState() {
        final AbstractAdapterView<BaseAdapter, ?> restored = restoredWithPendingSelection(12);
        restored.setSelection(25);
        layout(restored);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(25);
        assertThat(restored.getSelectedView()).isNotNull();
        assertThat(restored.getSelectedView().getTop()).isEqualTo(100);
    }

    @Test
    public void aNewSelectionSurvivesAPrependBeforeTheFirstRestoredLayout() {
        final AbstractAdapterView<BaseAdapter, ?> restored = restoredWithPendingSelection(12);
        restored.setSelection(25);
        mRows.mFirstId--;
        mRows.mCount++;
        mRows.notifyDataSetChanged();
        layout(restored);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(26);
        assertThat(restored.getSelectedItemId()).isEqualTo(25L);
        assertThat(restored.getSelectedView()).isNotNull();
        assertThat(restored.getSelectedView().getTop()).isEqualTo(100);
    }

    @Test
    public void aNewSelectionSurvivesASaveBeforeTheFirstRestoredLayout() {
        final AbstractAdapterView<BaseAdapter, ?> restored = restoredWithPendingSelection(12);
        restored.setSelection(25);
        final Parcelable newer = roundTrip(restored.onSaveInstanceState());
        final AbstractAdapterView<BaseAdapter, ?> latest = list(R.layout.settle_list_center);
        latest.onRestoreInstanceState(newer);
        layout(latest);
        assertThat(latest.getSelectedItemPosition()).isEqualTo(25);
        assertThat(latest.getSelectedView()).isNotNull();
        assertThat(latest.getSelectedView().getTop()).isEqualTo(100);
    }

    @Test
    public void aReplacementSelectionDuringRestoreOwnsTheNextLayout() {
        final AbstractAdapterView<BaseAdapter, ?> restored = restoredWithPendingSelection(25);
        final Rows replacement = new Rows();
        replacement.mFirstId = 1000;
        mRows.mOnId = new ReplaceAndSelect(restored, replacement);
        layout(restored);
        assertThat(restored.getAdapter()).isSameAs(replacement);
        assertThat(restored.getSelectedItemId()).isEqualTo(1012L);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(12);
        assertThat(restored.getSelectedView()).isNotNull();
        assertThat(restored.getSelectedView().getTop()).isEqualTo(100);
    }

    @Test
    public void aSelectionMadeDuringRestoreSurvivesAnImmediatePrepend() {
        final AbstractAdapterView<BaseAdapter, ?> restored = restoredWithPendingSelection(12);
        mRows.mOnId = new SelectAndPrepend(restored, mRows, 25);
        layout(restored);
        assertThat(mRows.getCount()).isEqualTo(51);
        assertThat(restored.getSelectedItemId()).isEqualTo(25L);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(26);
        assertThat(restored.getSelectedView()).isNotNull();
        assertThat(restored.getSelectedView().getTop()).isEqualTo(100);
    }

    @Test
    public void aPrependDuringFallbackLookupRestoresTheRequestedId() {
        final AbstractAdapterView<BaseAdapter, ?> restored = restoredWithPendingSelection(12);
        final Rows replacement = new PrependingLookupRows(12, 0);
        replacement.mFirstId = 13;
        replacement.mCount = 5;
        replacement.mOnId = new Prepend(replacement);
        restored.setAdapter(replacement);
        layout(restored);
        shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS);
        layout(restored);
        assertThat(replacement.getCount()).isEqualTo(6);
        assertThat(restored.getSelectedItemPosition()).isZero();
        assertThat(restored.getSelectedItemId()).isEqualTo(12L);
        assertThat(restored.getSelectedView()).isNotNull();
        assertThat(restored.getSelectedView().getTop()).isEqualTo(100);
    }

    @Test
    public void aMissingSavedIdUsesTheLastRowAfterTheFallbackLookupShrinksTheList() {
        assertRestoredAfterShrink(new PrependingLookupRows(12, 0));
    }

    @Test
    public void aSavedPositionUsesTheLastRowAfterTheNewStableAdapterShrinks() {
        mRows.mStable = false;
        assertRestoredAfterShrink(new Rows());
    }

    @Test
    public void clearingTheAdapterOnTheSecondRestoredIdReadLeavesNoSelection() {
        final AbstractAdapterView<BaseAdapter, ?> restored = restoredWithPendingSelection(12);
        mRows.mOnId = new OnNextIdRead(mRows, new ReplaceRows(restored, null));
        layout(restored);
        assertThat(restored.getAdapter()).isNull();
        assertThat(restored.getChildCount()).isZero();
        assertThat(restored.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void selectingTheSamePositionAfterAPrependUsesTheNewIdentity() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        list.setSelection(12);
        mRows.mRefreshes = 1;
        mRows.mOnRefreshId = new Reselect(list);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        assertThat(list.getSelectedItemId()).isEqualTo(11L);
        assertThat(list.getSelectedView()).isNotNull();
        assertThat(list.getSelectedView().getTop()).isEqualTo(100);
    }

    @Test
    public void aStackFromEndGridStillStartsAtTheTailWhenSavedBeforeItsFirstDraw() {
        final AbstractAdapterView<BaseAdapter, ?> grid = stackedGrid();
        grid.setSelection(12);
        final Rows replacement = new Rows();
        replacement.mFirstId = 1000;
        grid.setAdapter(replacement);
        final Parcelable saved = roundTrip(grid.onSaveInstanceState());
        final AbstractAdapterView<BaseAdapter, ?> restored = stackedGrid();
        restored.setAdapter(replacement);
        restored.onRestoreInstanceState(saved);
        layout(restored);
        assertThat(restored.getFirstVisiblePosition()).isEqualTo(44);
        assertThat(restored.getLastVisiblePosition()).isEqualTo(49);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(12);
        assertThat(restored.getSelectedView()).isNull();
    }

    @Test
    public void anUndrawnSelectionWithoutStableIdsWaitsForTheRestoredRows() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        layout(list);
        final Rows replacement = new Rows();
        replacement.mStable = false;
        list.setAdapter(replacement);
        list.setSelection(12);
        final Parcelable saved = roundTrip(list.onSaveInstanceState());
        final AbstractAdapterView<BaseAdapter, ?> restored =
                list(R.layout.reveal_selecting_horizontal);
        final Rows waiting = new Rows();
        waiting.mStable = false;
        waiting.mCount = 0;
        restored.setAdapter(waiting);
        restored.onRestoreInstanceState(saved);
        layout(restored);
        assertThat(restored.getChildCount()).isZero();
        waiting.mCount = 50;
        waiting.notifyDataSetChanged();
        layout(restored);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(12);
        assertThat(restored.getSelectedView()).isNotNull();
        assertThat(restored.getSelectedView().getLeft()).isEqualTo(96);
    }

    @Test
    public void aWrappedSelectionRestoresAtTheConfiguredCircularReadingLine() {
        assertRestoredLoop(R.layout.settle_list_centered_loop, 92);
    }

    @Test
    public void aLegacyLoopKeepsItsWrappedSelectionAtThePaddedStart() {
        assertRestoredLoop(R.layout.settle_list_legacy_loop_center, 12);
    }

    @Test
    public void selectingDuringTheRestoredSpanCountKeepsTheNewItem() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreSpanGrid(rows);
        duringRestoredSpanCount(rows, new SelectRow(restored, 12));
        assertSelectionCentered(restored, 12, 12L);
    }

    @Test
    public void swappingDuringTheRestoredSpanCountDiscardsTheSavedItem() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreSpanGrid(rows);
        final Rows replacement = new BoundsCheckedRows();
        replacement.mFirstId = 2000;
        replacement.mCount = 2;
        duringRestoredSpanCount(rows, new ReplaceRows(restored, replacement));
        layout(restored);
        assertThat(restored.getAdapter()).isSameAs(replacement);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void shrinkingDuringTheRestoredSpanCountSelectsTheLastItem() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreSpanGrid(rows);
        duringRestoredSpanCount(rows, new ShrinkRows(rows));
        layout(restored);
        assertThat(rows.getCount()).isEqualTo(2);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(1);
        assertThat(restored.getSelectedItemId()).isEqualTo(1L);
        assertThat(restored.getSelectedView()).isNotNull();
    }

    @Test
    public void aGridWithUnchangedSpansKeepsTheRestoredItem() {
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreSpanGrid(new Rows());
        assertSelectionCentered(restored, 25, 25L);
    }

    @Test
    public void swappingDuringTheRestoreRetryCountDiscardsTheSavedItem() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoredWithPendingSelection(25);
        restored.setAdapter(rows);
        final Rows replacement = new BoundsCheckedRows();
        replacement.mFirstId = 2000;
        replacement.mCount = 2;
        duringRestoreRetryCount(rows, new ReplaceRows(restored, replacement));
        layout(restored);
        assertThat(restored.getAdapter()).isSameAs(replacement);
        layout(restored);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void removingDuringTheRestoreRetryCountPreventsRevivalOnTheNextAdapter() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoredWithPendingSelection(25);
        restored.setAdapter(rows);
        duringRestoreRetryCount(rows, new ReplaceRows(restored, null));
        layout(restored);
        assertThat(restored.getAdapter()).isNull();
        assertThat(restored.getChildCount()).isZero();
        restored.setAdapter(new Rows());
        layout(restored);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void replacingAnEmptyAdapterDuringTheInitialRestoreCountDiscardsTheSavedSelection() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        final Rows data = rows;
        data.mCount = 0;
        final Rows replacement = new BoundsCheckedRows();
        replacement.mFirstId = 2000;
        replacement.mCount = 2;
        new OnNextBoundsCheck(rows, new ReplaceRows(restored, replacement)).run();
        layout(restored);
        layout(restored);
        assertThat(restored.getAdapter()).isSameAs(replacement);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void installingDataAfterAnEmptyLayoutRestoresTheSelection() {
        final Rows rows = new Rows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        rows.mCount = 0;
        layout(restored);
        assertThat(restored.getChildCount()).isZero();
        final Rows replacement = new BoundsCheckedRows();
        replacement.mFirstId = 2000;
        replacement.mCount = 2;
        restored.setAdapter(replacement);
        layout(restored);
        assertThat(restored.getAdapter()).isSameAs(replacement);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(1);
        assertThat(restored.getSelectedItemId()).isEqualTo(2001L);
    }

    @Test
    public void removingTheAdapterDuringTheInitialRestoreCountLeavesNoSelection() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        new OnNextBoundsCheck(rows, new ReplaceRows(restored, null)).run();
        layout(restored);
        assertThat(restored.getAdapter()).isNull();
        assertThat(restored.getChildCount()).isZero();
        assertThat(restored.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        final Rows replacement = new Rows();
        replacement.mFirstId = 2000;
        restored.setAdapter(replacement);
        layout(restored);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void replacingTheAdapterDuringTheInitialRestoreCountDiscardsTheSavedSelection() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> restored = restoreDrawnList(rows);
        final Rows replacement = new BoundsCheckedRows();
        replacement.mFirstId = 2000;
        replacement.mCount = 2;
        new OnNextBoundsCheck(rows, new ReplaceRows(restored, replacement)).run();
        layout(restored);
        assertThat(restored.getAdapter()).isSameAs(replacement);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void aSelectionDuringTheFinalUndrawnRestoreCountOwnsTheJump() {
        final AbstractAdapterView<BaseAdapter, ?> restored = restoredWithPendingSelection(25);
        final FallbackCountRows rows = new FallbackCountRows();
        restored.setAdapter(rows);
        final Rows data = rows;
        data.mOnId = new OnNextBoundsCheck(rows, new SelectRow(restored, 1));
        assertSelectionCentered(restored, 1, 1L);
    }

    private void assertSavedSnapEdge(final boolean stable, final int width, final int edge) {
        mRows.mStable = stable;
        mRows.mExtent = width;
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        layout(list);
        final Rows replacement = new Rows();
        replacement.mStable = stable;
        replacement.mFirstId = 1000;
        replacement.mExtent = width;
        list.setAdapter(replacement);
        list.setSelection(12);
        final Parcelable saved = roundTrip(list.onSaveInstanceState());
        final StableLayoutManagerState state = (StableLayoutManagerState) saved;
        assertThat(replacement.mBinds).isZero();
        assertThat(state.getStartCellPosition()).isEqualTo(12);
        assertThat(state.getOffset()).isEqualTo(edge);
        assertThat(state.selection().getId()).isNotNull();
        final AbstractAdapterView<BaseAdapter, ?> restored =
                list(R.layout.reveal_selecting_horizontal);
        restored.setAdapter(replacement);
        restored.onRestoreInstanceState(saved);
        layout(restored);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(12);
        assertThat(restored.getSelectedView().getLeft()).isEqualTo(edge);
    }

    private void assertRestoredAfterShrink(final Rows replacement) {
        final AbstractAdapterView<BaseAdapter, ?> restored = restoredWithPendingSelection(12);
        replacement.mFirstId = 1000;
        replacement.mCount = 5;
        replacement.mOnId = new ShrinkRows(replacement);
        restored.setAdapter(replacement);
        layout(restored);
        shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS);
        layout(restored);
        assertThat(replacement.getCount()).isEqualTo(2);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(1);
        assertThat(restored.getSelectedItemId()).isEqualTo(1001L);
        assertThat(restored.getSelectedView()).isNotNull();
        assertThat(restored.getSelectedView().getTop()).isEqualTo(100);
    }

    private static final class Reselect implements Runnable {
        private final AbstractAdapterView<BaseAdapter, ?> mHost;

        Reselect(final AbstractAdapterView<BaseAdapter, ?> host) {
            mHost = host;
        }

        @Override
        public void run() {
            mHost.setSelection(mHost.getSelectedItemPosition());
        }
    }

    private void assertRestoredLoop(final int resource, final int top) {
        final AbstractAdapterView<BaseAdapter, ?> list = list(resource);
        layout(list);
        list.setAdapter(new Rows());
        list.setSelection(-2);
        final Parcelable saved = roundTrip(list.onSaveInstanceState());
        final AbstractAdapterView<BaseAdapter, ?> restored = list(resource);
        restored.onRestoreInstanceState(saved);
        layout(restored);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(48);
        assertThat(restored.getSelectedView()).isNotNull();
        assertThat(restored.getSelectedView().getTop()).isEqualTo(top);
        layout(restored);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(48);
    }

    private AbstractAdapterView<BaseAdapter, ?> restoreSpanGrid(final Rows rows) {
        final AbstractAdapterView<BaseAdapter, ?> source = stackedGrid();
        source.setSelection(25);
        final Parcelable saved = roundTrip(source.onSaveInstanceState());
        assertThat(((StableLayoutManagerState) saved).alignsSelection()).isTrue();
        final GridView<BaseAdapter> restored = stackedGrid();
        restored.setSpanSizeLookup(new SingleLane());
        restored.setAdapter(rows);
        final AbstractAdapterView<BaseAdapter, ?> host = restored;
        host.onRestoreInstanceState(saved);
        return host;
    }

    private static void duringRestoredSpanCount(
            final FallbackCountRows rows, final Runnable action) {
        final Rows data = rows;
        data.mOnId = new OnNextBoundsCheck(rows, new OnNextBoundsCheck(rows, action));
    }

    private static void duringRestoreRetryCount(
            final FallbackCountRows rows, final Runnable action) {
        final Rows data = rows;
        Runnable edit = new InOrder(new Prepend(data), new OnNextBoundsCheck(rows, action));
        // Interrupt both ID reads during measurement and both during layout.
        for (int i = 1; i < 4; i++) {
            edit = new InOrder(new Prepend(data), new OnNextIdRead(data, edit));
        }
        data.mOnId = edit;
    }
}
