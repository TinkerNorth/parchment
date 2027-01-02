// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class ImmediateRevealTest extends ImmediateRevealTestSupport {

    @Test
    public void anOffsetRevealFollowsBothInsertsWhenTheMappedIdReadIsInterrupted() {
        final ListView<BaseAdapter> list = list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.scrollToPositionWithOffset(19, 39);
        mRows.mOnId = new Prepend(mRows);
        new Prepend(mRows).run();
        assertThat(mRows.getCount()).isEqualTo(52);
        assertSettled(list, 21, 19, 69);
    }

    @Test
    public void aDrawnSelectionIsInBoundsWhenANestedInsertFollowsAShrink() {
        final Rows rows = new PrependingLookupRows(27L, 0);
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        list.setAdapter(rows);
        layout(list);
        list.setSelection(27);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(27);
        rows.mCount = 12;
        rows.mOnId = new Prepend(rows);
        rows.notifyDataSetChanged();
        assertThat(rows.getCount()).isEqualTo(13);
        assertThat(list.getSelectedItemPosition()).isBetween(0, 12);
        assertThat(list.getSelectedItem()).isNotNull();
    }

    @Test
    public void aPendingSelectionUpdatesImmediatelyWhenTheFourthLookupSucceeds() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(27);
        mRows.mFirstId--;
        mRows.mCount++;
        mRows.mOnId = new Prepend(mRows, 3);
        mRows.notifyDataSetChanged();
        assertThat(mRows.getCount()).isEqualTo(54);
        assertThat(list.getSelectedItemPosition()).isEqualTo(31);
        assertThat(list.getSelectedItemId()).isEqualTo(27L);
        assertSelectionCentered(list, 31, 27L);
    }

    @Test
    public void aDeferredRequestCannotSurviveAnEmptySnapshot() {
        final ListView<BaseAdapter> list = interruptedLookup(19, 39);
        mRows.mCount = 0;
        mRows.notifyDataSetChanged();
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isFalse();
        mRows.mCount = 53;
        mRows.notifyDataSetChanged();
        layout(list);
        assertThat(row(list, 22)).isNull();
    }

    @Test
    public void aDeferredRequestCannotSurviveRemovingAndReinsertingItsTarget() {
        final ListView<BaseAdapter> list = interruptedLookup(49, 140);
        mRows.mCount--;
        mRows.notifyItemRangeRemoved(52, 1);
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isFalse();
        mRows.mCount++;
        mRows.notifyItemRangeInserted(52, 1);
        layout(list);
        assertThat(row(list, 52)).isNull();
    }

    @Test
    public void aLayoutWaitingForAnIdDoesNotRepeatThePreviousScroll() {
        final ListView<BaseAdapter> list = list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        assertThat(list.scrollByPixels(35)).isEqualTo(35);
        assertThat(list.sceneLayout().getFrameDisplacement()).isEqualTo(-35);
        list.scrollToPositionWithOffset(19, 39);
        mRows.mFirstId--;
        mRows.mCount++;
        mRows.mOnId = new Prepend(mRows, 2);
        mRows.notifyDataSetChanged();
        mRows.mOnId = new Prepend(mRows, 2);
        layout(list);
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isTrue();
        assertThat(list.sceneLayout().getFrameDisplacement()).isZero();
        assertSettled(list, 24, 19, 69);
    }

    @Test
    public void repeatedLookupEditsMoveTheLastItemBeyondBothPreviousCounts() {
        final ListView<BaseAdapter> list = interruptedLookup(49, 140);
        assertSettled(list, 52, 49, 170);
    }

    @Test
    public void repeatedLookupEditsKeepTheMiddleItemAtItsRequestedEdge() {
        final ListView<BaseAdapter> list = interruptedLookup(19, 39);
        assertSettled(list, 22, 19, 69);
    }

    @Test
    public void anotherEditBeforeTheDeferredLookupKeepsTheOriginalIdentity() {
        final ListView<BaseAdapter> list = interruptedLookup(19, 39);
        new Prepend(mRows).run();
        assertSettled(list, 23, 19, 69);
    }

    @Test
    public void removingTheTargetBeforeTheDeferredLookupCancelsTheRequest() {
        final ListView<BaseAdapter> list = interruptedLookup(49, 140);
        mRows.mCount--;
        mRows.notifyItemRangeRemoved(52, 1);
        layout(list);
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isFalse();
        assertThat(row(list, 51)).isNull();
    }

    @Test
    public void stoppingTheScrollCancelsTheDeferredLookup() {
        final ListView<BaseAdapter> list = interruptedLookup(19, 39);
        list.stopScroll();
        layout(list);
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isFalse();
        assertThat(row(list, 22)).isNull();
    }

    @Test
    public void aReplacementWithTheSameIdsDiscardsTheDeferredLookup() {
        final ListView<BaseAdapter> list = interruptedLookup(19, 39);
        list.setAdapter(new Rows());
        layout(list);
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isFalse();
        assertThat(list.getFirstVisiblePosition()).isEqualTo(3);
        assertThat(row(list, 3).getTop()).isEqualTo(30);
        assertThat(row(list, 19)).isNull();
    }

    @Test
    public void aNewerRequestOwnsTheOffsetAfterAnInterruptedLookup() {
        final ListView<BaseAdapter> list = interruptedLookup(19, 39);
        list.scrollToPositionWithOffset(8, 13);
        assertSettled(list, 8, 5, 43);
    }

    @Test
    public void aNewerRequestFromTheDeferredLookupWins() {
        final ListView<BaseAdapter> list = interruptedLookup(19, 39);
        mRows.mOnId = new Reveal(list, 14);
        assertSettled(list, 14, 11, 30);
    }

    @Test
    public void repeatedLookupEditsWaitForTheNextLayoutWithoutSpinning() {
        final ListView<BaseAdapter> list = interruptedLookup(19, 39);
        mRows.mOnId = new Prepend(mRows, 2);
        assertThat(mRows.getCount()).isEqualTo(53);
        layout(list);
        assertThat(mRows.getCount()).isEqualTo(55);
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isTrue();
        shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS);
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isFalse();
        assertThat(row(list, 24).getTop()).isEqualTo(69);
        assertSettled(list, 24, 19, 69);
    }

    @Test
    public void aColdRequestOnAFreeListBindsOnlyTheDestinationWindowWithoutSelecting() {
        mRows.mCount = 1000000;
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        list.scrollToPosition(900000);
        layout(list);
        assertThat(row(list, 900000).getTop()).isEqualTo(30);
        assertThat(list.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(mRows.mBinds).isLessThan(15);
    }

    @Test
    public void aClippedItemMovesOnlyToTheNearestPaddedEdgeAndAVisibleItemStaysPut() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.setSelection(1);
        layout(list);
        final View selected = row(list, 1);
        assertThat(selected.requestFocusFromTouch()).isTrue();
        list.scrollToPosition(1);
        layout(list);
        assertThat(row(list, 1)).isSameAs(selected);
        assertThat(selected.getTop()).isEqualTo(130);
        assertThat(selected.hasFocus()).isTrue();
        list.scrollToPosition(2);
        layout(list);
        assertThat(row(list, 2).getBottom()).isEqualTo(270);
        assertThat(list.getSelectedItemPosition()).isEqualTo(1);
        assertThat(selected.hasFocus()).isTrue();
        list.scrollToPosition(0);
        layout(list);
        assertThat(row(list, 0).getTop()).isEqualTo(30);
    }

    @Test
    public void aSmoothScrollIsStoppedAndASnapPolicyCannotChooseTheRevealedItem() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        layout(list);
        final int selection = list.getSelectedItemPosition();
        final Button outside = new Button(mActivity);
        mRoot.addView(outside);
        assertThat(outside.requestFocusFromTouch()).isTrue();
        list.smoothScrollToPosition(45);
        list.scrollToPosition(17);
        layout(list);
        assertThat(row(list, 17).getLeft()).as("first reveal traversal").isEqualTo(16);

        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS);
        layout(list);
        assertThat(row(list, 17).getLeft()).isEqualTo(16);
        assertThat(list.getSelectedItemPosition()).isEqualTo(selection);
        assertThat(outside.hasFocus()).isTrue();
    }

    @Test
    public void aVisibleRevealSupersedesAReadingLineChangeQueuedForTheSameLayout() {
        final ListView<BaseAdapter> list = list(R.layout.reveal_selecting_horizontal);
        layout(list);
        list.setSelection(8);
        layout(list);
        final View tile = row(list, 8);
        final int before = tile.getLeft();
        final long selectedId = list.getSelectedItemId();
        assertThat(before).isGreaterThan(list.getPaddingLeft());
        assertThat(tile.getRight()).isLessThan(list.getWidth() - list.getPaddingRight());
        list.setSnapAlignment(new SnapAlignment(0, 0));
        list.scrollToPosition(8);
        layout(list);
        assertThat(tile.getLeft()).isEqualTo(before);
        assertThat(list.getSelectedItemPosition()).isEqualTo(8);
        assertThat(list.getSelectedItemId()).isEqualTo(selectedId);
        final ScrollItemState state = list.getScrollItemState();
        assertThat(state.getScrollState()).isEqualTo(ScrollState.idle);
        assertThat(state.getCurrentPosition()).isGreaterThanOrEqualTo(0);
        assertThat(state.getSettledPosition()).isEqualTo(state.getCurrentPosition());
    }

    @Test
    public void requestsWrapInCircularCollectionsAndClampAtFiniteEnds() {
        final AbstractAdapterView<BaseAdapter, ?> finite =
                list(R.layout.surface_vertical_padded_list_view);
        layout(finite);
        finite.scrollToPosition(Integer.MAX_VALUE);
        layout(finite);
        assertThat(row(finite, 49).getBottom()).isLessThanOrEqualTo(270);
        finite.scrollToPosition(Integer.MIN_VALUE);
        layout(finite);
        assertThat(row(finite, 0).getTop()).isEqualTo(30);
        final AbstractAdapterView<BaseAdapter, ?> circular =
                list(R.layout.surface_circular_list_view);
        layout(circular);
        circular.scrollToPosition(-6);
        layout(circular);
        assertThat(row(circular, 44)).isNotNull();
        assertThat(circular.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void latestRequestTracksItsStableItemAcrossRefreshAndDisappearsWhenItIsRemoved() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.scrollToPosition(10);
        list.scrollToPosition(20);
        mRows.mFirstId = -4;
        mRows.notifyDataSetChanged();
        layout(list);
        assertThat(row(list, 24).getTop()).isEqualTo(30);
        list.scrollToPosition(40);
        mRows.mCount = 32;
        mRows.notifyDataSetChanged();
        layout(list);
        assertThat(row(list, 24).getTop()).isEqualTo(30);
    }

    @Test
    public void aRefreshDuringTheFirstDestinationBindKeepsTheRequestedItemAtItsOffset() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        final long id = mRows.getItemId(20);
        mRows.mRefreshes = 1;
        list.scrollToPositionWithOffset(20, 39);
        layout(list);
        assertThat(mRows.getItemId(21)).isEqualTo(id);
        assertThat(row(list, 21).getTop()).isEqualTo(69);
        assertThat(list.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void aRefreshDuringAnIndexedBindKeepsAnOffsetOutsideTheViewport() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        final Rows indexed = new IndexedRows();
        list.setAdapter(indexed);
        layout(list);
        indexed.mRefreshes = 1;
        list.scrollToPositionWithOffset(20, 401);
        layout(list);
        assertThat(list.getScrollOffsetPixels()).isEqualTo(1699);
    }

    @Test
    public void aRefreshDuringAWrappedOffsetUsesTheNewCircularLength() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.surface_circular_list_view);
        final Rows indexed = new IndexedRows();
        list.setAdapter(indexed);
        layout(list);
        final long id = indexed.getItemId(48);
        indexed.mRefreshes = 1;
        list.scrollToPositionWithOffset(48, -401);
        layout(list);
        assertThat(indexed.getItemId(49)).isEqualTo(id);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(2);
        assertThat(row(list, 2).getLeft()).isEqualTo(-1);
    }

    @Test
    public void emptyingAndRefillingDuringBindingCancelsTheScroll() {
        assertCanceledDuringBinding(new ReplaceContents(mRows));
    }

    @Test
    public void removingAndReinsertingAfterARefreshDuringBindingCancelsTheScroll() {
        assertCanceledDuringBinding(new RemoveAndReinsert(mRows));
    }

    @Test
    public void swappingTheAdapterDiscardsItsPendingReveal() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.scrollToPosition(23);
        list.setAdapter(new Rows());
        layout(list);
        assertThat(row(list, 0).getTop()).isEqualTo(30);
        assertThat(row(list, 23)).isNull();
    }

    @Test
    public void aSparsePatternRevealsTheRequestedTileInsideItsTallGroup() {
        final GridPatternView<BaseAdapter> pattern = new GridPatternView<>(mActivity);
        pattern.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 2),
                        new GridPatternItemDefinition(12, 1, 1, 1)));
        pattern.setPadding(0, 20, 0, 30);
        setUp(pattern);
        layout(pattern);
        pattern.scrollToPosition(21);
        layout(pattern);
        final View tile = row(pattern, 21);
        assertThat(tile).isNotNull();
        assertThat(tile.getTop()).isEqualTo(20);
        assertThat(tile.getBottom()).isLessThanOrEqualTo(270);
        assertThat(pattern.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void aFocusOwnerStillInTheDestinationWindowKeepsItsItemAndControl() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.scrollToPosition(10);
        layout(list);
        row(list, 10).requestFocusFromTouch();
        list.scrollToPosition(9);
        layout(list);
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(10);
        assertThat(row(list, 9).getTop()).isEqualTo(30);
    }

    @Test
    public void anOversizedItemCoveringTheViewportIsAlreadyRevealed() {
        mRows.mExtent = 420;
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.scrollForInput(-65);
        final int before = row(list, 0).getTop();
        list.scrollToPosition(0);
        layout(list);
        assertThat(row(list, 0).getTop()).isEqualTo(before);
        list.scrollForInput(-140);
        list.scrollToPosition(0);
        layout(list);
        assertThat(row(list, 0).getBottom()).isEqualTo(270);
    }

    @Test
    public void aNewOffsetFromTheCountCallbackRejectsTheOuterRequest() {
        mRows.mStable = false;
        final ListView<BaseAdapter> list = list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.setSelection(1);
        layout(list);
        final LayoutManager<?> manager = list.sceneLayout();
        final int generation = manager.bindingGeneration();
        mRows.mOnCount = new Reveal(list, 14, 13);
        assertThat(manager.mRequests.requestReveal(35, 39)).isFalse();
        assertThat(manager.bindingGeneration()).isEqualTo(generation);
        assertSettled(list, 14, 14, 43);
        assertThat(list.getSelectedItemPosition()).isEqualTo(1);
        assertThat(row(list, 35)).isNull();
    }

    @Test
    public void aNewRequestFromTheStableIdCallbackSupersedesTheOuterRequest() {
        final ListView<BaseAdapter> list = list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        mRows.mOnId = new Reveal(list, 14);
        list.scrollToPosition(35);
        assertSettled(list, 14, 14, 30);
        assertThat(row(list, 35)).isNull();
    }

    @Test
    public void aLaterRevealFromAnOutgoingRowWinsOnTheFollowingLayout() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        mRows.mOnUnbind = new Reveal(list, 37);
        list.scrollToPosition(16);
        layout(list);
        layout(list);
        assertThat(row(list, 37).getTop()).isEqualTo(30);
        assertThat(row(list, 16)).isNull();
    }

    @Test
    public void adapterReplacementDuringOutgoingUnbindLeavesOnlyTheNewAdapterWindow() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        final Rows replacement = new Rows();
        replacement.mCount = 4;
        mRows.mOnUnbind = new ReplaceRows(list, replacement);
        list.scrollToPosition(38);
        layout(list);
        layout(list);
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(row(list, 0).getTop()).isEqualTo(30);
        assertThat(row(list, 38)).isNull();
    }

    @Test
    public void anEmptyCollectionAndAPassiveBackgroundIgnoreRequests() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        list.setAdapter(null);
        list.scrollToPosition(10);
        list.setAdapter(mRows);
        layout(list);
        assertThat(row(list, 0).getTop()).isEqualTo(30);
        list.setSceneHost(null, true);
        list.scrollToPosition(17);
        list.setSceneHost(null, false);
        layout(list);
        assertThat(row(list, 0).getTop()).isEqualTo(30);
        assertThat(row(list, 17)).isNull();
    }

    @Test
    public void granularMovesAndRemovalsRemapAnUnkeyedPendingRow() {
        mRows.mStable = false;
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.scrollToPosition(16);
        mRows.mCount += 3;
        mRows.notifyItemRangeInserted(2, 3);
        layout(list);
        assertThat(row(list, 19).getTop()).isEqualTo(30);
        list.scrollToPosition(39);
        mRows.mCount--;
        mRows.notifyItemRangeRemoved(39, 1);
        layout(list);
        assertThat(row(list, 19).getTop()).isEqualTo(30);
    }

    @Test
    public void justifiedWindowsAndMasonryWindowsCanRevealTheirOwnItems() {
        final int[] resources = {R.layout.justified_grid, R.layout.masonry_large_gap};
        for (final int resource : resources) {
            final View inflated = LayoutInflater.from(mActivity).inflate(resource, mRoot, false);
            @SuppressWarnings("unchecked") // Inflated layout is a collection populated with mRows.
            final AbstractAdapterView<BaseAdapter, ?> view =
                    (AbstractAdapterView<BaseAdapter, ?>) inflated;
            view.setPadding(10, 20, 10, 30);
            setUp(view);
            layout(view);
            view.scrollToPosition(31);
            layout(view);
            final View target = row(view, 31);
            assertThat(target).isNotNull();
            assertThat(target.getTop()).isEqualTo(20);
            assertThat(view.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        }
    }

    private ListView<BaseAdapter> interruptedLookup(final int position, final int edge) {
        final ListView<BaseAdapter> list = list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.scrollToPositionWithOffset(position, edge);
        mRows.mFirstId--;
        mRows.mCount++;
        mRows.mOnId = new Prepend(mRows, 2);
        mRows.notifyDataSetChanged();
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isTrue();
        return list;
    }

    private void assertSettled(
            final ListView<BaseAdapter> list, final int position, final int id, final int top) {
        for (int pass = 0; pass < 2; pass++) {
            layout(list);
            assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isFalse();
            assertThat(mRows.getItemId(position)).isEqualTo(id);
            assertThat(row(list, position)).isNotNull();
            assertThat(row(list, position).getTop()).isEqualTo(top);
        }
    }

    private void assertCanceledDuringBinding(final Runnable edit) {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        mRows.mOnRetryBind = edit;
        list.scrollToPositionWithOffset(49, 140);
        layout(list);
        shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS);
        layout(list);
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isFalse();
        assertThat(row(list, 49)).isNull();
        assertThat(list.getFirstVisiblePosition()).isZero();
    }

    private static final class RemoveAndReinsert implements Runnable {
        private final Rows mRows;

        RemoveAndReinsert(final Rows rows) {
            mRows = rows;
        }

        @Override
        public void run() {
            mRows.notifyDataSetChanged();
            mRows.mCount--;
            mRows.notifyItemRangeRemoved(49, 1);
            mRows.mCount++;
            mRows.notifyItemRangeInserted(49, 1);
        }
    }

    private static final class IndexedRows extends Rows implements FixedItemExtentProvider {
        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return 100;
        }
    }
}
