// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class ImmediateRevealSelectionPrecedenceTest extends ImmediateRevealTestSupport {

    @Test
    public void aSwapOnTheRetryKeepsTheNewerOffsetRequestOnASelectingList() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        layout(list);
        final Rows replacement = new Rows();
        mRows.mRefreshes = 1;
        mRows.mOnRetryBind = new ReplaceAndReveal(list, replacement);
        list.scrollToPositionWithOffset(20, 39);
        layout(list);
        layout(list);
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(12);
        assertThat(row(list, 13).getLeft()).isEqualTo(31);
        assertThat(row(list, 21)).isNull();
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isFalse();
    }

    @Test
    public void aSwapDuringSelectedIdLookupOnAReattachedListKeepsTheNewOffsetRequest() {
        final AbstractAdapterView<BaseAdapter, ?> list = reattachedSelectingList();
        final Rows replacement = new Rows();
        mRows.mRefreshes = 1;
        mRows.mOnRefreshId = new ReplaceAndReveal(list, replacement);
        list.scrollToPositionWithOffset(20, 39);
        layout(list);
        layout(list);
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(list.getSelectedItemPosition()).isZero();
        assertThat(list.getFirstVisiblePosition()).isEqualTo(12);
        assertThat(row(list, 13).getLeft()).isEqualTo(31);
        assertThat(row(list, 21)).isNull();
    }

    @Test
    public void clearingTheAdapterDuringSelectedIdLookupClearsSelection() {
        final AbstractAdapterView<BaseAdapter, ?> list = reattachedSelectingList();
        mRows.mRefreshes = 1;
        mRows.mOnRefreshId = new ReplaceRows(list, null);
        list.scrollToPositionWithOffset(20, 39);
        layout(list);
        assertThat(list.getAdapter()).isNull();
        assertThat(list.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(list.getChildCount()).isZero();
    }

    @Test
    public void anInsertDuringSelectionLookupKeepsTheRevealOnItsOwnId() {
        assertRevealAfterSelectionLookup(false, 0);
    }

    @Test
    public void anInsertDuringSelectionLookupKeepsTheRequestedOffset() {
        assertRevealAfterSelectionLookup(true, 39);
    }

    @Test
    public void anInsertDuringRevealLookupPreservesTheFocusedItem() {
        assertItemsAfterLookupEdits(20L, 1);
    }

    @Test
    public void repeatedInsertsDuringFocusLookupPreserveTheFocusedItem() {
        assertItemsAfterLookupEdits(21L, 2);
    }

    @Test
    public void repeatedInsertsDuringSelectionLookupPreserveTheSelectedItem() {
        assertItemsAfterLookupEdits(12L, 2);
    }

    @Test
    public void selectingACachedRowOnAFreeListKeepsThePendingOffset() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        list.setItemViewCacheSize(2);
        list.setItemPrefetchEnabled(true);
        layout(list);
        list.setSelection(1);
        layout(list);
        final AdapterViewManager views = list.sceneLayout().getAdapterViewManager();
        assertThat(views.prefetch(list, 40, 0, 0, Long.MAX_VALUE)).isTrue();
        assertThat(row(list, 40)).isNull();
        list.scrollToPositionWithOffset(27, 39);
        list.setSelection(40);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(1);
        assertThat(row(list, 27)).isNotNull();
        assertThat(row(list, 27).getTop()).isEqualTo(69);
    }

    @Test
    public void aRevealFromTheAdapterCountSurvivesADrawnSelection() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        mRows.mOnCount = new Reveal(list, 27);
        list.setSelection(1);
        layout(list);
        assertThat(list.getSelectedItemId()).isEqualTo(1L);
        assertThat(row(list, 27)).isNotNull();
        assertThat(row(list, 27).getTop()).isEqualTo(30);
    }

    @Test
    public void aRevealDuringSeekDistanceMeasurementOwnsThePaddedViewport() {
        final ListView<BaseAdapter> list = list(R.layout.surface_vertical_padded_list_view);
        replaceSeekDuringMeasurement(list, new Reveal(list, 14));
        assertThat(row(list, 14)).isNotNull();
        assertThat(row(list, 14).getTop()).isEqualTo(list.getPaddingTop());
    }

    @Test
    public void aRevealWhileCheckingTheDrawnCircularRowsOwnsTheViewport() {
        final ListView<BaseAdapter> list = list(R.layout.surface_circular_list_view);
        replaceSeekDuringMeasurement(list, new Reveal(list, 14));
        assertThat(row(list, 14)).isNotNull();
        assertThat(row(list, 14).getLeft()).isEqualTo(list.getPaddingLeft());
    }

    @Test
    public void aSelectionDuringSeekDistanceMeasurementKeepsItsJump() {
        final ListView<BaseAdapter> list = list(R.layout.settle_list_center);
        replaceSeekDuringMeasurement(list, new SelectRow(list, 14));
        assertSelectionCentered(list, 14, 14L);
    }

    @Test
    public void aSeekReplacedDuringValidationIsRejectedWithoutAReceipt() {
        final ListView<BaseAdapter> list = list(R.layout.surface_vertical_padded_list_view);
        shadowOf(Looper.getMainLooper()).idle();
        final List<String> receipts = new ArrayList<>();
        final ScrollCompletion completion = new ScrollCompletionTest.Receipt(receipts, "seek");
        mRows.mOnCount = new Reveal(list, 14);
        assertThat(list.smoothScrollToPosition(35, completion)).isFalse();
        shadowOf(Looper.getMainLooper()).idleFor(4, TimeUnit.SECONDS);
        assertThat(receipts).isEmpty();
        assertThat(row(list, 35)).isNull();
        assertThat(row(list, 14)).isNotNull();
        assertThat(row(list, 14).getTop()).isEqualTo(list.getPaddingTop());
    }

    @Test
    public void anAcceptedSeekReplacesAnOlderPendingOffset() {
        final ListView<BaseAdapter> list = list(R.layout.surface_vertical_padded_list_view);
        shadowOf(Looper.getMainLooper()).idle();
        final List<String> receipts = new ArrayList<>();
        final ScrollCompletion completion = new ScrollCompletionTest.Receipt(receipts, "seek");
        list.scrollToPositionWithOffset(14, 13);
        assertThat(list.smoothScrollToPosition(35, completion)).isTrue();
        shadowOf(Looper.getMainLooper()).idleFor(4, TimeUnit.SECONDS);
        assertThat(receipts).containsExactly("seek COMPLETED");
        assertThat(row(list, 14)).isNull();
        assertThat(row(list, 35)).isNotNull();
    }

    @Test
    public void anUndrawnSelectionStillReplacesAnAnimatedSeekOnAFreeList() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        shadowOf(Looper.getMainLooper()).idle();
        final List<String> receipts = new ArrayList<>();
        final ScrollCompletion completion = new ScrollCompletionTest.Receipt(receipts, "seek");
        assertThat(list.smoothScrollToPosition(27, completion)).isTrue();
        list.setSelection(40);
        shadowOf(Looper.getMainLooper()).idleFor(4, TimeUnit.SECONDS);
        assertThat(receipts).containsExactly("seek REPLACED");
        assertThat(row(list, 27)).isNull();
    }

    @Test
    public void anUndrawnFreeSelectionDuringRevealLookupKeepsTheRequestedOffset() {
        assertIgnoredSelectionDuringReveal(false);
    }

    @Test
    public void anUndrawnFreeSelectionDuringAnInsertKeepsTheRemappedOffset() {
        assertIgnoredSelectionDuringReveal(true);
    }

    @Test
    public void aRevealDuringTheInitialIdReadKeepsTheSelectionWithoutSnappingBack() {
        assertRevealDuringSelection(R.layout.settle_list_center, 12);
    }

    @Test
    public void aRevealDuringTheInitialIdReadKeepsTheDrawnSelectionOnAFreeList() {
        assertRevealDuringSelection(R.layout.surface_vertical_padded_list_view, 1);
    }

    @Test
    public void aFreeListHonorsANewerDrawnSelectionDuringTheInitialIdRead() {
        assertFreeSelectionDuringLookup(2, 2);
    }

    @Test
    public void aFreeListIgnoresAnUndrawnSelectionDuringTheInitialIdRead() {
        assertFreeSelectionDuringLookup(27, 1);
    }

    @Test
    public void aRevealAfterReselectingDuringAnInsertKeepsTheNewIdentity() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(12);
        mRows.mOnId = new ReselectAndReveal(list);
        new Prepend(mRows).run();
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        for (int pass = 0; pass < 2; pass++) {
            layout(list);
            assertThat(list.getSelectedItemPosition()).isEqualTo(12);
            assertThat(list.getSelectedItemId()).isEqualTo(11L);
            assertThat(row(list, 27)).isNotNull();
            assertThat(row(list, 27).getTop()).isEqualTo(39);
        }
    }

    @Test
    public void anInsertDuringJumpLookupDoesNotMoveTheReplacementSelection() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(12);
        final Rows replacement = new Rows();
        replacement.mFirstId = 1000;
        mRows.mOnId = new ReplaceRows(list, replacement);
        new Prepend(mRows).run();
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        assertThat(list.getSelectedItemId()).isEqualTo(1012L);
    }

    @Test
    public void aNewSelectionDuringTheInitialIdReadOwnsTheJump() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        mRows.mOnId = new SelectRow(list, 27);
        list.setSelection(12);
        assertSelectionCentered(list, 27, 27L);
    }

    @Test
    public void enablingSnapDuringSelectionReplacesTheOlderOffset() {
        final ListView<BaseAdapter> list = freeListWithPendingOffset();
        mRows.mOnCount = new ChangeAlignment(list, new SnapAlignment(0, 0));
        list.setSelection(12);
        assertAlignedSelection(list);
    }

    @Test
    public void enablingSnapDuringLayoutSelectionReplacesTheOlderOffset() {
        final ListView<BaseAdapter> list = freeListWithPendingOffset();
        mRows.mOnCount = new ChangeAlignment(list, new SnapAlignment(0, 0));
        list.sceneLayout().setSelected(12, list);
        assertAlignedSelection(list);
    }

    @Test
    public void disablingSnapDuringAnUndrawnSelectionKeepsTheOffset() {
        final ListView<BaseAdapter> list = listClearingAlignmentDuringCount();
        list.setSelection(12);
        assertRetainedOffset(list);
    }

    @Test
    public void disablingSnapDuringAnUndrawnLayoutSelectionKeepsTheOffset() {
        final ListView<BaseAdapter> list = listClearingAlignmentDuringCount();
        list.sceneLayout().setSelected(12, list);
        assertRetainedOffset(list);
    }

    @Test
    public void aNewRevealBeforeEnablingSnapDuringSelectionWins() {
        final ListView<BaseAdapter> list = freeListWithPendingOffset();
        final Runnable enable = new ChangeAlignment(list, new SnapAlignment(0, 0));
        mRows.mOnCount = new InOrder(new Reveal(list, 17), enable);
        list.setSelection(12);
        assertNewerReveal(list);
    }

    @Test
    public void aNewRevealAfterEnablingSnapDuringLayoutSelectionWins() {
        final ListView<BaseAdapter> list = freeListWithPendingOffset();
        final Runnable enable = new ChangeAlignment(list, new SnapAlignment(0, 0));
        mRows.mOnCount = new InOrder(enable, new Reveal(list, 17));
        list.sceneLayout().setSelected(12, list);
        assertNewerReveal(list);
    }

    @Test
    public void aLayoutSelectionReplacesAPendingReveal() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.scrollToPositionWithOffset(27, 39);
        list.sceneLayout().setSelected(12, list);
        assertSelectionCentered(list, 12, 12L);
    }

    @Test
    public void aLayoutSelectionAfterARevealInTheSameCallbackOwnsTheJump() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        mRows.mOnId = new RevealAndLayoutSelection(list);
        list.setSelection(12);
        assertSelectionCentered(list, 17, 17L);
    }

    @Test
    public void aLayoutSelectionDuringARevealIdReadOwnsTheJump() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        mRows.mOnId = new SelectThroughLayout(list, 12);
        list.scrollToPositionWithOffset(27, 39);
        assertSelectionCentered(list, 12, 12L);
    }

    @Test
    public void aRevealDuringTheLayoutSelectionCountKeepsItsPosition() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.scrollToPositionWithOffset(17, 39);
        mRows.mOnCount = new Reveal(list, 27);
        list.sceneLayout().setSelected(12, list);
        for (int pass = 0; pass < 2; pass++) {
            layout(list);
            assertThat(list.getSelectedItemId()).isEqualTo(12L);
            assertThat(row(list, 27)).isNotNull();
            assertThat(row(list, 27).getTop()).isEqualTo(list.getPaddingTop());
        }
    }

    @Test
    public void aLayoutSelectionReleasesThePreviousOffset() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.scrollToPositionWithOffset(27, 39);
        layout(list);
        list.sceneLayout().setSelected(12, list);
        layout(list);
        assertThat(list.getSelectedItemId()).isEqualTo(12L);
        assertThat(list.getSelectedView()).isNotNull();
        final int top = list.getSelectedView().getTop();
        assertThat(list.sceneLayout().snapTo(list)).isEqualTo(100 - top);
    }

    @Test
    public void aHostSelectionCancelsAnOffsetExactlyOnce() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.scrollToPositionWithOffset(27, 39);
        final long request = list.viewportRequestGeneration();
        list.setSelection(12);
        assertThat(list.viewportRequestGeneration()).isEqualTo(request + 1);
        assertSelectionCentered(list, 12, 12L);
    }

    @Test
    public void anUndrawnLayoutSelectionOnAFreeListLeavesTheOffsetAlone() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.setSelection(1);
        list.scrollToPositionWithOffset(27, 39);
        final long request = list.viewportRequestGeneration();
        list.sceneLayout().setSelected(40, list);
        assertThat(list.viewportRequestGeneration()).isEqualTo(request);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(1);
        assertThat(row(list, 27).getTop()).isEqualTo(69);
    }

    @Test
    public void aDrawnSpatialSelectionCancelsAnOlderReveal() {
        final AbstractAdapterView<BaseAdapter, ?> grid = new JustifiedGridView<>(mActivity);
        setUp(grid);
        layout(grid);
        assertThat(row(grid, 1)).isNotNull();
        grid.scrollToPositionWithOffset(31, 39);
        grid.sceneLayout().setSelected(1, grid);
        layout(grid);
        assertThat(grid.getSelectedItemId()).isEqualTo(1L);
        assertThat(row(grid, 1)).isNotNull();
        assertThat(row(grid, 31)).isNull();
    }

    @Test
    public void aRevealDuringPrefetchCancellationKeepsItsPosition() {
        final AbstractAdapterView<BaseAdapter, ?> list = listWithPrefetchedRow();
        mRows.mOnUnbind = new Reveal(list, 27);
        list.setSelection(12);
        assertThat(mRows.mOnUnbind).isNull();
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        for (int pass = 0; pass < 2; pass++) {
            layout(list);
            assertThat(row(list, 27)).isNotNull();
            assertThat(row(list, 27).getTop()).isEqualTo(list.getPaddingTop());
        }
    }

    @Test
    public void aLayoutSelectionDuringPrefetchCancellationTakesPriority() {
        final AbstractAdapterView<BaseAdapter, ?> list = listWithPrefetchedRow();
        mRows.mOnUnbind = new SelectThroughLayout(list, 27);
        list.setSelection(12);
        assertThat(mRows.mOnUnbind).isNull();
        assertSelectionCentered(list, 27, 27L);
    }

    @Test
    public void aDirectSelectionCanReplaceAnOlderHostSelectionDuringTheCount() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        mRows.mOnCount = new SelectThroughLayout(list, 27);
        list.setSelection(12);
        assertSelectionCentered(list, 27, 27L);
    }

    @Test
    public void aLayoutSelectionDuringTheJumpIdReadSurvivesARefresh() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        mRows.mOnId = new OnNextIdRead(mRows, new SelectThroughLayout(list, 27));
        list.setSelection(12);
        assertThat(list.getSelectedItemPosition()).isEqualTo(27);
        mRows.mFirstId--;
        mRows.mCount++;
        mRows.notifyDataSetChanged();
        assertSelectionCentered(list, 28, 27L);
    }

    private void assertRevealAfterSelectionLookup(final boolean offset, final int edge) {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(12);
        layout(list);
        if (offset) list.scrollToPositionWithOffset(25, edge);
        else list.scrollToPosition(25);
        mRows.mRefreshes = 1;
        mRows.mOnRefreshId = new Prepend(mRows);
        layout(list);
        assertThat(mRows.getCount()).isEqualTo(52);
        assertThat(row(list, 27).getTop()).isEqualTo(edge);
        assertThat(list.getSelectedItemPosition()).isEqualTo(14);
        assertThat(list.getSelectedItemId()).isEqualTo(12L);
        layout(list);
        assertThat(row(list, 27).getTop()).isEqualTo(edge);
        assertThat(list.getSelectedItemId()).isEqualTo(12L);
    }

    private void assertItemsAfterLookupEdits(final long editedId, final int inserts) {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        final Rows rows = new PrependingLookupRows(editedId, inserts);
        list.setAdapter(rows);
        layout(list);
        list.setSelection(12);
        layout(list);
        list.scrollToPosition(21);
        layout(list);
        assertThat(row(list, 21).requestFocusFromTouch()).isTrue();
        rows.mRefreshes = 1;
        list.scrollToPositionWithOffset(20, 39);
        layout(list);
        layout(list);
        final int prepends = inserts + 1;
        assertThat(rows.getCount()).isEqualTo(50 + prepends);
        assertThat(row(list, 20 + prepends).getTop()).isEqualTo(39);
        assertThat(list.getSelectedItemId()).isEqualTo(12L);
        assertThat(list.getSelectedItemPosition()).isEqualTo(12 + prepends);
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(21 + prepends);
    }

    private void replaceSeekDuringMeasurement(
            final ListView<BaseAdapter> list, final Runnable replacement) {
        shadowOf(Looper.getMainLooper()).idle();
        final List<String> receipts = new ArrayList<>();
        final ScrollCompletion completion = new ScrollCompletionTest.Receipt(receipts, "seek");
        final Runnable afterClamping = new OnNextCountRead(mRows, replacement);
        mRows.mOnCount = new OnNextCountRead(mRows, afterClamping);
        assertThat(list.smoothScrollToPosition(35, completion)).isTrue();
        shadowOf(Looper.getMainLooper()).idleFor(4, TimeUnit.SECONDS);
        assertThat(receipts).containsExactly("seek REPLACED");
        assertThat(row(list, 35)).isNull();
    }

    private static final class OnNextCountRead implements Runnable {
        private final Rows mRows;
        private final Runnable mCallback;

        OnNextCountRead(final Rows rows, final Runnable callback) {
            mRows = rows;
            mCallback = callback;
        }

        @Override
        public void run() {
            mRows.mOnCount = mCallback;
        }
    }

    private void assertIgnoredSelectionDuringReveal(final boolean insert) {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.setSelection(1);
        layout(list);
        if (!insert) mRows.mOnId = new SelectRow(list, 40);
        list.scrollToPositionWithOffset(27, 39);
        if (insert) {
            mRows.mOnId = new SelectRow(list, 40);
            new Prepend(mRows).run();
        }
        final int position = insert ? 28 : 27;
        for (int pass = 0; pass < 2; pass++) {
            layout(list);
            assertThat(list.getSelectedItemPosition()).isEqualTo(insert ? 2 : 1);
            assertThat(list.getSelectedItemId()).isEqualTo(1L);
            assertThat(row(list, position)).isNotNull();
            assertThat(row(list, position).getTop()).isEqualTo(69);
        }
    }

    private void assertRevealDuringSelection(final int resource, final int position) {
        final AbstractAdapterView<BaseAdapter, ?> list = list(resource);
        layout(list);
        mRows.mOnId = new Reveal(list, 27);
        list.setSelection(position);
        for (int pass = 0; pass < 2; pass++) {
            layout(list);
            assertThat(list.getSelectedItemPosition()).isEqualTo(position);
            assertThat(list.getSelectedItemId()).isEqualTo((long) position);
            assertThat(row(list, 27)).isNotNull();
            assertThat(row(list, 27).getTop()).isEqualTo(list.getPaddingTop());
        }
    }

    private void assertFreeSelectionDuringLookup(final int requested, final int expected) {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.setSelection(2);
        mRows.mOnId = new SelectRow(list, requested);
        list.setSelection(1);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(expected);
        assertThat(list.getSelectedItemId()).isEqualTo((long) expected);
        assertThat(list.getFirstVisiblePosition()).isZero();
    }

    private static final class ReselectAndReveal implements Runnable {
        private final AbstractAdapterView<BaseAdapter, ?> mHost;

        ReselectAndReveal(final AbstractAdapterView<BaseAdapter, ?> host) {
            mHost = host;
        }

        @Override
        public void run() {
            mHost.setSelection(mHost.getSelectedItemPosition());
            mHost.scrollToPositionWithOffset(27, 39);
        }
    }

    private ListView<BaseAdapter> freeListWithPendingOffset() {
        final ListView<BaseAdapter> list = list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.scrollToPositionWithOffset(27, 39);
        return list;
    }

    private static void assertAlignedSelection(final ListView<BaseAdapter> list) {
        for (int pass = 0; pass < 2; pass++) {
            layout(list);
            assertThat(list.getSelectedItemId()).isEqualTo(12L);
            assertThat(row(list, 12)).isNotNull();
            assertThat(row(list, 12).getTop()).isEqualTo(list.getPaddingTop());
            assertThat(row(list, 27)).isNull();
        }
    }

    private ListView<BaseAdapter> listClearingAlignmentDuringCount() {
        final ListView<BaseAdapter> list = list(R.layout.surface_vertical_padded_list_view);
        list.setSnapAlignment(new SnapAlignment(0, 0));
        layout(list);
        list.setSelection(1);
        layout(list);
        list.scrollToPositionWithOffset(27, 39);
        mRows.mOnCount = new ChangeAlignment(list, null);
        return list;
    }

    private static void assertRetainedOffset(final ListView<BaseAdapter> list) {
        for (int pass = 0; pass < 2; pass++) {
            layout(list);
            assertThat(list.getSelectedItemId()).isEqualTo(1L);
            assertThat(row(list, 27)).isNotNull();
            assertThat(row(list, 27).getTop()).isEqualTo(69);
        }
    }

    private static void assertNewerReveal(final ListView<BaseAdapter> list) {
        for (int pass = 0; pass < 2; pass++) {
            layout(list);
            assertThat(list.getSelectedItemId()).isEqualTo(12L);
            assertThat(row(list, 17)).isNotNull();
            assertThat(row(list, 17).getTop()).isEqualTo(list.getPaddingTop());
        }
    }

    private static final class ChangeAlignment implements Runnable {
        private final ListView<BaseAdapter> mHost;
        private final SnapAlignment mAlignment;

        ChangeAlignment(final ListView<BaseAdapter> host, final SnapAlignment alignment) {
            mHost = host;
            mAlignment = alignment;
        }

        @Override
        public void run() {
            mHost.setSnapAlignment(mAlignment);
        }
    }

    private static final class RevealAndLayoutSelection implements Runnable {
        private final AbstractAdapterView<BaseAdapter, ?> mHost;

        RevealAndLayoutSelection(final AbstractAdapterView<BaseAdapter, ?> host) {
            mHost = host;
        }

        @Override
        public void run() {
            mHost.scrollToPositionWithOffset(27, 39);
            mHost.sceneLayout().setSelected(17, mHost);
        }
    }

    private AbstractAdapterView<BaseAdapter, ?> listWithPrefetchedRow() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        list.setItemViewCacheSize(2);
        list.setItemPrefetchEnabled(true);
        layout(list);
        final AdapterViewManager views = list.sceneLayout().getAdapterViewManager();
        mRows.mOnRetryBind = new ExhaustPrefetchBudget();
        final long deadline = views.nanoTime() + TimeUnit.MILLISECONDS.toNanos(50);
        assertThat(views.prefetchStep(list, 40, 0, 0, deadline, false)).isTrue();
        assertThat(views.hasPendingPreparedJob()).isTrue();
        return list;
    }

    private static final class ExhaustPrefetchBudget implements Runnable {
        @Override
        public void run() {
            ShadowSystemClock.advanceBy(Duration.ofMillis(100));
        }
    }
}
