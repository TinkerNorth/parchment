// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
public final class ImmediateRevealTest {
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    private final FrameLayout mRoot = new FrameLayout(mActivity);
    private final Rows mRows = new Rows();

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

    private static final class ReplaceContents implements Runnable {
        private final Rows mRows;

        ReplaceContents(final Rows rows) {
            mRows = rows;
        }

        @Override
        public void run() {
            final int count = mRows.mCount;
            mRows.mCount = 0;
            mRows.notifyDataSetChanged();
            mRows.mCount = count;
            mRows.notifyDataSetChanged();
        }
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

    @Test
    public void aRefreshOnTheSecondBindKeepsFocusOnTheOriginalControl() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.scrollToPosition(22);
        layout(list);
        assertThat(row(list, 22).requestFocusFromTouch()).isTrue();
        mRows.mRefreshPosition = 21;
        mRows.mRefreshes = 1;
        list.scrollToPositionWithOffset(20, -20);
        layout(list);
        shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS);
        layout(list);
        assertThat(mRows.getCount()).isEqualTo(51);
        assertThat(row(list, 21).getTop()).isEqualTo(10);
        assertThat(row(list, 23)).isNotNull();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(23);
    }

    @Test
    public void aSecondRefreshKeepsFocusAcrossThePostedLayout() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.scrollToPosition(21);
        layout(list);
        assertThat(row(list, 21).requestFocusFromTouch()).isTrue();
        mRows.mRefreshes = 2;
        list.scrollToPositionWithOffset(20, -20);
        layout(list);
        shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS);
        layout(list);
        assertThat(mRows.getCount()).isEqualTo(52);
        assertThat(row(list, 22).getTop()).isEqualTo(10);
        assertThat(row(list, 23)).isNotNull();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(23);
    }

    @Test
    public void successivePrependsDuringSelectionLookupKeepTheDrawnItem() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        list.setSelection(12);
        layout(list);
        final long selectedId = list.getSelectedItemId();
        mRows.mFirstId--;
        mRows.mCount++;
        mRows.mOnId = new Prepend(mRows, 2);
        mRows.notifyDataSetChanged();
        layout(list);
        shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS);
        layout(list);
        assertThat(mRows.getCount()).isEqualTo(53);
        assertThat(list.getSelectedItemId()).isEqualTo(selectedId);
        assertThat(list.getSelectedItemPosition()).isEqualTo(15);
    }

    @Test
    public void aSwapDuringTheSecondBindRefreshKeepsTheCommittedWindow() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.scrollToPositionWithOffset(7, -24);
        layout(list);
        assertThat(row(list, 7).getTop()).isEqualTo(6);
        final Rows replacement = new Rows();
        mRows.mRefreshPosition = 21;
        final LayoutManager<?> layout = list.sceneLayout();
        mRows.unregisterDataSetObserver(layout.mObserver);
        mRows.registerDataSetObserver(layout.mObserver);
        mRows.mRefreshes = 1;
        mRows.mOnRefreshId = new ReplaceRows(list, replacement);
        list.scrollToPositionWithOffset(20, -20);
        layout(list);
        shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS);
        layout(list);
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(row(list, 7).getTop()).isEqualTo(6);
        assertThat(row(list, 20)).isNull();
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isFalse();
    }

    @Test
    public void aRefreshDuringOffsetPlacementRestoresFocusToTheSurvivingItem() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.scrollToPosition(21);
        layout(list);
        final long id = mRows.getItemId(21);
        assertThat(row(list, 21).requestFocusFromTouch()).isTrue();
        mRows.mRefreshes = 1;
        list.scrollToPositionWithOffset(20, 39);
        layout(list);
        assertThat(row(list, 21).getTop()).isEqualTo(69);
        assertThat(mRows.getItemId(22)).isEqualTo(id);
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(22);
    }

    @Test
    public void aSupersededJumpCannotReadItsIdAfterASelectionInTheBoundsCheck() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        list.setAdapter(rows);
        layout(list);
        final Rows source = rows;
        source.mOnId = new OnNextBoundsCheck(rows, new SelectRow(list, 12));
        list.setSelection(27);
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        assertThat(rows.mRequestedIdReads).isEqualTo(1);
        assertSelectionCentered(list, 12, 12L);
    }

    @Test
    public void replacingDuringTheJumpBoundsCheckFollowsARefresh() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        list.setAdapter(rows);
        layout(list);
        final Rows replacement = new BoundsCheckedRows();
        replacement.mFirstId = 1000;
        final Rows source = rows;
        source.mOnId = new OnNextBoundsCheck(rows, new ReplaceAndSelect(list, replacement));
        list.setSelection(27);
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(list.getSelectedItemId()).isEqualTo(1012L);
        replacement.mFirstId--;
        replacement.mCount++;
        replacement.notifyDataSetChanged();
        assertThat(list.getSelectedItemPosition()).isEqualTo(13);
        assertSelectionCentered(list, 13, 1012L);
    }

    private static final class OnNextBoundsCheck implements Runnable {
        private final FallbackCountRows mRows;
        private final Runnable mCallback;

        OnNextBoundsCheck(final FallbackCountRows rows, final Runnable callback) {
            mRows = rows;
            mCallback = callback;
        }

        @Override
        public void run() {
            mRows.mOnBoundsCheck = mCallback;
            mRows.mRemaining = 1;
        }
    }

    @Test
    public void removingTheAdapterDuringTheNeighborBoundsCheckCancelsThePendingSelection() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> list = selectedList(rows);
        rows.shrinkAndSwapDuringBoundsCheck(new ReplaceRows(list, null));
        assertThat(list.getAdapter()).isNull();
        assertThat(list.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        layout(list);
        assertThat(list.getChildCount()).isZero();
    }

    @Test
    public void aNeighborBoundsCheckCannotReadTheOldPositionFromASmallerReplacement() {
        final FallbackCountRows rows = new FallbackCountRows();
        final AbstractAdapterView<BaseAdapter, ?> list = selectedList(rows);
        final Rows replacement = new BoundsCheckedRows();
        replacement.mCount = 1;
        replacement.mFirstId = 1000;
        rows.shrinkAndSwapDuringBoundsCheck(new ReplaceRows(list, replacement));
        assertThat(list.getAdapter()).isSameAs(replacement);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isZero();
        assertThat(list.getSelectedItemId()).isEqualTo(1000L);
    }

    private AbstractAdapterView<BaseAdapter, ?> selectedList(final FallbackCountRows rows) {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        list.setAdapter(rows);
        layout(list);
        list.setSelection(27);
        return list;
    }

    private static final class BoundsCheckedRows extends Rows {
        @Override
        public long getItemId(final int position) {
            assertThat(position).isBetween(0, getCount() - 1);
            return super.getItemId(position);
        }
    }

    private static final class FallbackCountRows extends Rows implements StableIdLookup {
        private int mRemaining;
        private Runnable mOnBoundsCheck;
        private int mRequestedIdReads;

        @Override
        public long getItemId(final int position) {
            if (position == 27) mRequestedIdReads++;
            return super.getItemId(position);
        }

        void shrinkAndSwapDuringBoundsCheck(final Runnable swap) {
            final Rows data = this;
            data.mCount = 12;
            mOnBoundsCheck = swap;
            notifyDataSetChanged();
        }

        @Override
        public int positionForStableId(final long id) {
            if (id == 27L && mOnBoundsCheck != null) mRemaining = 2;
            return id >= 0 && id < super.getCount() ? (int) id : AdapterView.INVALID_POSITION;
        }

        @Override
        public int getCount() {
            if (mRemaining == 0) return super.getCount();
            mRemaining--;
            if (mRemaining == 0) {
                final Runnable action = mOnBoundsCheck;
                mOnBoundsCheck = null;
                action.run();
            }
            return super.getCount();
        }
    }

    @Test
    public void aPrependDuringStableIdLookupFollowsTheOriginalItemAcrossBothEdits() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        final long id = mRows.getItemId(49);
        list.scrollToPositionWithOffset(49, 140);
        mRows.mFirstId--;
        mRows.mCount++;
        mRows.mOnId = new Prepend(mRows);
        mRows.notifyDataSetChanged();
        layout(list);
        assertThat(mRows.getItemId(51)).isEqualTo(id);
        assertThat(row(list, 51).getTop()).isEqualTo(170);
    }

    @Test
    public void aPrependOnTheSecondIdReadKeepsTheOriginalItemThroughAnotherRefresh() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        final long id = mRows.getItemId(19);
        list.scrollToPositionWithOffset(19, 39);
        mRows.mOnId = new OnNextIdRead(mRows, new Prepend(mRows));
        mRows.notifyDataSetChanged();
        mRows.notifyDataSetChanged();
        mRows.notifyDataSetChanged();
        layout(list);
        assertThat(mRows.getCount()).isEqualTo(51);
        assertThat(mRows.getItemId(20)).isEqualTo(id);
        assertThat(row(list, 20).getTop()).isEqualTo(69);
    }

    private static final class OnNextIdRead implements Runnable {
        private final Rows mRows;
        private final Runnable mCallback;

        OnNextIdRead(final Rows rows, final Runnable callback) {
            mRows = rows;
            mCallback = callback;
        }

        @Override
        public void run() {
            mRows.mOnId = mCallback;
        }
    }

    @Test
    public void aPrependDuringTheFirstBindRefreshKeepsTheOriginalItemAtItsOffset() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        final long id = mRows.getItemId(20);
        mRows.mRefreshes = 1;
        mRows.mOnRefreshId = new Prepend(mRows);
        list.scrollToPositionWithOffset(20, 39);
        layout(list);
        assertThat(mRows.getItemId(22)).isEqualTo(id);
        assertThat(row(list, 22).getTop()).isEqualTo(69);
    }

    private static final class Prepend implements Runnable {
        private final Rows mRows;

        private final int mRemaining;

        Prepend(final Rows rows) {
            this(rows, 1);
        }

        Prepend(final Rows rows, final int remaining) {
            mRemaining = remaining;
            mRows = rows;
        }

        @Override
        public void run() {
            mRows.mFirstId--;
            mRows.mCount++;
            mRows.notifyItemRangeInserted(0, 1);
            if (mRemaining > 1) mRows.mOnId = new Prepend(mRows, mRemaining - 1);
        }
    }

    @Test
    public void removingTheAdapterWhileLookingUpARefreshedDestinationStopsTheReveal() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        mRows.mRefreshes = 1;
        mRows.mOnRefreshId = new ReplaceRows(list, null);
        list.scrollToPositionWithOffset(20, 39);
        layout(list);
        assertThat(list.getAdapter()).isNull();
        assertThat(list.getChildCount()).isZero();
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isFalse();
    }

    @Test
    public void replacingRowsDuringRefreshedIdLookupKeepsTheCommittedWindow() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.scrollToPositionWithOffset(7, -24);
        layout(list);
        assertThat(row(list, 7).getTop()).isEqualTo(6);
        final Rows replacement = new Rows();
        mRows.mRefreshes = 1;
        mRows.mOnRefreshId = new ReplaceRows(list, replacement);
        list.scrollToPositionWithOffset(20, 39);
        layout(list);
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(row(list, 7).getTop()).isEqualTo(6);
        assertThat(row(list, 20)).isNull();
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isFalse();
    }

    @Test
    public void replacingRowsWithFocusDuringRefreshLeavesTheNewWindowAtTheStart() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        assertThat(row(list, 0).requestFocusFromTouch()).isTrue();
        final LayoutManager<?> layout = list.sceneLayout();
        mRows.unregisterDataSetObserver(layout.mObserver);
        mRows.registerDataSetObserver(layout.mObserver);
        final Rows replacement = new Rows();
        mRows.mRefreshes = 1;
        mRows.mOnRefreshId = new ReplaceRows(list, replacement);
        list.scrollToPositionWithOffset(20, 39);
        layout(list);
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(row(list, 0).getTop()).isEqualTo(30);
        assertThat(row(list, 20)).isNull();
        assertThat(layout.mRequests.hasPendingReveal()).isFalse();
    }

    @Test
    public void replacingRowsOnTheRetryDiscardsBothProposedWindows() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        final Rows replacement = new Rows();
        mRows.mRefreshes = 1;
        mRows.mOnRetryBind = new ReplaceRows(list, replacement);
        list.scrollToPositionWithOffset(20, 39);
        layout(list);
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(row(list, 0).getTop()).isEqualTo(30);
        assertThat(row(list, 21)).isNull();
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isFalse();
    }

    @Test
    public void aNewRevealFromTheReplacementWinsDuringRefreshedIdLookup() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        final Rows replacement = new Rows();
        mRows.mRefreshes = 1;
        mRows.mOnRefreshId = new ReplaceAndReveal(list, replacement);
        list.scrollToPositionWithOffset(20, 39);
        layout(list);
        layout(list);
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(row(list, 13).getTop()).isEqualTo(45);
        assertThat(row(list, 20)).isNull();
        assertThat(list.sceneLayout().mRequests.hasPendingReveal()).isFalse();
    }

    @Test
    public void aSelectionBeforeTheFirstLayoutCentersTheRequestedRow() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        list.setSelection(12);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        assertThat(list.getSelectedView()).isNotNull();
        assertThat(list.getSelectedView().getLeft()).isEqualTo(96);
    }

    @Test
    public void aSelectionBeforeTheReplacementDrawsOverridesTheOldViewport() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        layout(list);
        list.setSelection(30);
        layout(list);
        final Rows replacement = new Rows();
        replacement.mFirstId = 1000;
        list.setAdapter(replacement);
        list.setSelection(12);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        assertThat(list.getSelectedItemId()).isEqualTo(1012L);
        assertThat(list.getSelectedView()).isNotNull();
        assertThat(list.getSelectedView().getLeft()).isEqualTo(96);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        assertThat(row(list, 30)).isNull();
    }

    @Test
    public void aFreeListStillIgnoresAnUndrawnSelectionOnReplacement() {
        final AbstractAdapterView<BaseAdapter, ?> list =
                list(R.layout.surface_vertical_padded_list_view);
        layout(list);
        list.setAdapter(new Rows());
        list.setSelection(12);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(list.getFirstVisiblePosition()).isZero();
        assertThat(row(list, 12)).isNull();
    }

    @Test
    public void aSelectionInsideAReplacementCallbackOwnsTheNextLayout() {
        final AbstractAdapterView<BaseAdapter, ?> list = reattachedSelectingList();
        final Rows replacement = new Rows();
        replacement.mFirstId = 1000;
        mRows.mRefreshes = 1;
        mRows.mOnRefreshId = new ReplaceAndSelect(list, replacement);
        list.scrollToPositionWithOffset(20, 39);
        layout(list);
        layout(list);
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        assertThat(list.getSelectedItemId()).isEqualTo(1012L);
        assertThat(list.getSelectedView()).isNotNull();
        assertThat(list.getSelectedView().getLeft()).isEqualTo(96);
        assertThat(row(list, 21)).isNull();
    }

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

    private AbstractAdapterView<BaseAdapter, ?> restoredWithPendingSelection(final int position) {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        list.setSelection(position);
        final Parcelable saved = roundTrip(list.onSaveInstanceState());
        final AbstractAdapterView<BaseAdapter, ?> restored = list(R.layout.settle_list_center);
        restored.onRestoreInstanceState(saved);
        return restored;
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

    private static final class SelectAndPrepend implements Runnable {
        private final AbstractAdapterView<BaseAdapter, ?> mHost;
        private final Rows mRows;
        private final int mPosition;

        SelectAndPrepend(
                final AbstractAdapterView<BaseAdapter, ?> host,
                final Rows rows,
                final int position) {
            mHost = host;
            mRows = rows;
            mPosition = position;
        }

        @Override
        public void run() {
            mHost.setSelection(mPosition);
            new Prepend(mRows).run();
        }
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

    private static final class ShrinkRows implements Runnable {
        private final Rows mRows;

        ShrinkRows(final Rows rows) {
            mRows = rows;
        }

        @Override
        public void run() {
            mRows.mCount = 2;
            mRows.notifyDataSetChanged();
        }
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

    private GridView<BaseAdapter> stackedGrid() {
        final View inflated =
                LayoutInflater.from(mActivity).inflate(R.layout.settle_grid_center, mRoot, false);
        @SuppressWarnings("unchecked") // The grid is populated with Rows in setUp.
        final GridView<BaseAdapter> grid = (GridView<BaseAdapter>) inflated;
        grid.setMinLaneSize(120);
        grid.setStackFromEnd(true);
        setUp(grid);
        return grid;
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

    private static Parcelable roundTrip(final Parcelable state) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeParcelable(state, 0);
            parcel.setDataPosition(0);
            return parcel.readParcelable(state.getClass().getClassLoader(), Parcelable.class);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void aSecondPrependDuringSelectedIdLookupKeepsTheReplacementRow() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        layout(list);
        final Rows replacement = new Rows();
        replacement.mFirstId = 1000;
        list.setAdapter(replacement);
        list.setSelection(12);
        replacement.mRefreshes = 1;
        replacement.mOnRefreshId = new Prepend(replacement);
        layout(list);
        shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS);
        layout(list);
        assertThat(replacement.getCount()).isEqualTo(52);
        assertThat(list.getSelectedItemId()).isEqualTo(1012L);
        assertThat(list.getSelectedItemPosition()).isEqualTo(14);
        assertThat(list.getSelectedView()).isNotNull();
        assertThat(list.getSelectedView().getLeft()).isEqualTo(96);
    }

    @Test
    public void aSecondPrependDuringSelectedIdLookupKeepsTheRestoredRow() {
        final AbstractAdapterView<BaseAdapter, ?> restored = restoredWithPendingSelection(12);
        mRows.mRefreshes = 1;
        mRows.mOnRefreshId = new Prepend(mRows);
        layout(restored);
        shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS);
        layout(restored);
        assertThat(mRows.getCount()).isEqualTo(52);
        assertThat(restored.getSelectedItemId()).isEqualTo(12L);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(14);
        assertThat(restored.getSelectedView()).isNotNull();
        assertThat(restored.getSelectedView().getTop()).isEqualTo(100);
    }

    @Test
    public void aRestoredSelectionFollowsItsIdThroughThreePrepends() {
        final AbstractAdapterView<BaseAdapter, ?> restored = restoredWithPendingSelection(12);
        mRows.mOnId = new Prepend(mRows, 3);
        layout(restored);
        shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS);
        layout(restored);
        assertThat(mRows.getCount()).isEqualTo(53);
        assertThat(restored.getSelectedItemId()).isEqualTo(12L);
        assertThat(restored.getSelectedItemPosition()).isEqualTo(15);
        assertThat(restored.getSelectedView()).isNotNull();
        assertThat(restored.getSelectedView().getTop()).isEqualTo(100);
    }

    @Test
    public void aNewSelectionDuringTheFirstBindFollowsItsIdAcrossAPrepend() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        list.setSelection(12);
        mRows.mRefreshes = 1;
        mRows.mBeforeRefresh = new SelectRow(list, 27);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(28);
        assertThat(list.getSelectedItemId()).isEqualTo(27L);
        assertThat(list.getSelectedView()).isNotNull();
        assertThat(list.getSelectedView().getLeft()).isEqualTo(96);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(28);
        assertThat(row(list, 12)).isNull();
    }

    @Test
    public void aRevealDuringTheFirstBindLookupKeepsTheRemappedSelection() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        list.setSelection(12);
        mRows.mRefreshes = 1;
        mRows.mBeforeRefresh = new SelectRow(list, 27);
        mRows.mOnRefreshId = new Reveal(list, 37);
        layout(list);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(28);
        assertThat(list.getSelectedItemId()).isEqualTo(27L);
        assertThat(row(list, 37).getLeft()).isEqualTo(16);
        assertThat(row(list, 27)).isNull();
        assertThat(list.sceneLayout().mRequests.hasPendingJump()).isFalse();
    }

    @Test
    public void aReplacementDuringTheFirstBindLookupGetsItsOwnJump() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        final Rows replacement = new Rows();
        replacement.mFirstId = 1000;
        list.setSelection(12);
        mRows.mRefreshes = 1;
        mRows.mBeforeRefresh = new SelectRow(list, 27);
        mRows.mOnRefreshId = new ReplaceAndSelect(list, replacement);
        layout(list);
        layout(list);
        assertThat(list.getAdapter()).isSameAs(replacement);
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        assertThat(list.getSelectedItemId()).isEqualTo(1012L);
        assertThat(list.getSelectedView()).isNotNull();
        assertThat(list.getSelectedView().getLeft()).isEqualTo(96);
        assertThat(row(list, 28)).isNull();
    }

    @Test
    public void aPrependInTheFirstBindKeepsTheReplacementSelectionCenteredById() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        layout(list);
        final Rows replacement = new Rows();
        replacement.mFirstId = 1000;
        list.setAdapter(replacement);
        list.setSelection(12);
        replacement.mRefreshes = 1;
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(13);
        assertThat(list.getSelectedItemId()).isEqualTo(1012L);
        assertThat(list.getSelectedView()).isNotNull();
        assertThat(list.getSelectedView().getLeft()).isEqualTo(96);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isEqualTo(13);
    }

    @Test
    public void clearingTheAdapterDuringTheFirstSelectionRefreshLeavesNoChildren() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        layout(list);
        final Rows replacement = new Rows();
        list.setAdapter(replacement);
        mRoot.removeView(list);
        mRoot.addView(list);
        list.setSelection(12);
        replacement.mRefreshes = 1;
        replacement.mOnRefreshId = new ReplaceRows(list, null);
        layout(list);
        assertThat(list.getAdapter()).isNull();
        assertThat(list.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(list.getChildCount()).isZero();
    }

    @Test
    public void clearingTheAdapterWhileBindingTheLeadingNeighborLeavesNoChildren() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        final Rows replacement = new Rows();
        list.setAdapter(replacement);
        mRoot.removeView(list);
        mRoot.addView(list);
        list.setSelection(12);
        replacement.mRefreshes = 1;
        replacement.mRefreshPosition = 11;
        replacement.mOnRefreshId = new ReplaceRows(list, null);
        layout(list);
        assertThat(list.getAdapter()).isNull();
        assertThat(list.getSelectedItemPosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(list.getChildCount()).isZero();
    }

    @Test
    public void refreshingTheLeadingNeighborWithoutStableIdsKeepsTheSelectionVisible() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        final Rows replacement = new Rows();
        replacement.mStable = false;
        list.setAdapter(replacement);
        list.setSelection(12);
        replacement.mRefreshes = 1;
        replacement.mRefreshPosition = 11;
        layout(list);
        assertThat(replacement.mCount).isEqualTo(51);
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        assertThat(list.getSelectedView()).isNotNull();
        assertThat(list.getSelectedView().getTop()).isEqualTo(100);
    }

    @Test
    public void aSecondReplacementDuringTheFirstSelectionBindUsesItsOwnCenter() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        layout(list);
        final Rows first = new Rows();
        final Rows second = new Rows();
        second.mFirstId = 1000;
        list.setAdapter(first);
        list.setSelection(20);
        first.mOnRetryBind = new ReplaceAndSelect(list, second);
        layout(list);
        layout(list);
        assertThat(list.getAdapter()).isSameAs(second);
        assertThat(list.getSelectedItemPosition()).isEqualTo(12);
        assertThat(list.getSelectedItemId()).isEqualTo(1012L);
        assertThat(list.getSelectedView()).isNotNull();
        assertThat(list.getSelectedView().getLeft()).isEqualTo(96);
    }

    private static final class ReplaceAndSelect implements Runnable {
        private final AbstractAdapterView<BaseAdapter, ?> mHost;
        private final Rows mReplacement;

        ReplaceAndSelect(final AbstractAdapterView<BaseAdapter, ?> host, final Rows replacement) {
            mHost = host;
            mReplacement = replacement;
        }

        @Override
        public void run() {
            mHost.setAdapter(mReplacement);
            mHost.setSelection(12);
        }
    }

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

    private static final class PrependingLookupRows extends Rows implements StableIdLookup {
        private final long mEditedId;
        private int mRemaining;

        PrependingLookupRows(final long editedId, final int inserts) {
            mEditedId = editedId;
            mRemaining = inserts;
        }

        @Override
        public int positionForStableId(final long id) {
            if (id == mEditedId && mRemaining > 0) {
                mRemaining--;
                new Prepend(this).run();
            }
            final int position = (int) id - getItem(0);
            return position < 0 || position >= getCount() ? AdapterView.INVALID_POSITION : position;
        }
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

    @Test
    public void aRevealDuringTheInitialIdReadKeepsTheSelectionWithoutSnappingBack() {
        assertRevealDuringSelection(R.layout.settle_list_center, 12);
    }

    @Test
    public void aRevealDuringTheInitialIdReadKeepsTheDrawnSelectionOnAFreeList() {
        assertRevealDuringSelection(R.layout.surface_vertical_padded_list_view, 1);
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

    @Test
    public void aFreeListHonorsANewerDrawnSelectionDuringTheInitialIdRead() {
        assertFreeSelectionDuringLookup(2, 2);
    }

    @Test
    public void aFreeListIgnoresAnUndrawnSelectionDuringTheInitialIdRead() {
        assertFreeSelectionDuringLookup(27, 1);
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

    @Test
    public void aDirectSelectionCanReplaceAnOlderHostSelectionDuringTheCount() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        layout(list);
        mRows.mOnCount = new SelectThroughLayout(list, 27);
        list.setSelection(12);
        assertSelectionCentered(list, 27, 27L);
    }

    private static final class ExhaustPrefetchBudget implements Runnable {
        @Override
        public void run() {
            ShadowSystemClock.advanceBy(Duration.ofMillis(100));
        }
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

    private static final class SelectThroughLayout implements Runnable {
        private final AbstractAdapterView<BaseAdapter, ?> mHost;
        private final int mPosition;

        SelectThroughLayout(final AbstractAdapterView<BaseAdapter, ?> host, final int position) {
            mHost = host;
            mPosition = position;
        }

        @Override
        public void run() {
            mHost.sceneLayout().setSelected(mPosition, mHost);
        }
    }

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

    private static final class InOrder implements Runnable {
        private final Runnable mFirst;
        private final Runnable mSecond;

        InOrder(final Runnable first, final Runnable second) {
            mFirst = first;
            mSecond = second;
        }

        @Override
        public void run() {
            mFirst.run();
            mSecond.run();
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

    private static void assertSelectionCentered(
            final AbstractAdapterView<BaseAdapter, ?> list, final int position, final long id) {
        for (int pass = 0; pass < 2; pass++) {
            layout(list);
            assertThat(list.getSelectedItemPosition()).isEqualTo(position);
            assertThat(list.getSelectedItemId()).isEqualTo(id);
            assertThat(list.getSelectedView()).isNotNull();
            assertThat(list.getSelectedView().getTop()).isEqualTo(100);
        }
    }

    @Test
    public void aNewSelectionDuringSelectedIdLookupSupersedesThePreviousSelection() {
        assertNewSelectionDuringLookup(25);
    }

    @Test
    public void reselectingTheSamePositionAfterAPrependKeepsItsNewId() {
        assertNewSelectionDuringLookup(12);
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

    private static final class SelectRow implements Runnable {
        private final AbstractAdapterView<BaseAdapter, ?> mHost;
        private final int mPosition;

        SelectRow(final AbstractAdapterView<BaseAdapter, ?> host, final int position) {
            mHost = host;
            mPosition = position;
        }

        @Override
        public void run() {
            mHost.setSelection(mPosition);
        }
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

    private static final class SingleLane implements GridSpanSizeLookup {
        @Override
        public int getSpanSize(final int position, final int laneCount) {
            return 1;
        }
    }

    private static void duringRestoredSpanCount(
            final FallbackCountRows rows, final Runnable action) {
        final Rows data = rows;
        data.mOnId = new OnNextBoundsCheck(rows, new OnNextBoundsCheck(rows, action));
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

    private AbstractAdapterView<BaseAdapter, ?> restoreDrawnList(final Rows rows) {
        final AbstractAdapterView<BaseAdapter, ?> source = list(R.layout.settle_list_center);
        source.setSelection(25);
        layout(source);
        final Parcelable saved = roundTrip(source.onSaveInstanceState());
        final AbstractAdapterView<BaseAdapter, ?> restored = list(R.layout.settle_list_center);
        rows.mFirstId = 1000;
        rows.mCount = 5;
        restored.setAdapter(rows);
        restored.onRestoreInstanceState(saved);
        return restored;
    }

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

    @Test
    public void aNewViewportDuringTheDrawnSpanCountReplacesTheOlderAnchor() {
        assertDrawnSpanViewport(true);
    }

    @Test
    public void aNewViewportBeforeTheDrawnSpanCountReplacesTheOlderAnchor() {
        assertDrawnSpanViewport(false);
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

    private AbstractAdapterView<BaseAdapter, ?> reattachedSelectingList() {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.reveal_selecting_horizontal);
        layout(list);
        mRoot.removeView(list);
        mRoot.addView(list);
        layout(list);
        assertThat(list.getSelectedItemPosition()).isZero();
        return list;
    }

    private static final class ReplaceAndReveal implements Runnable {
        private final AbstractAdapterView<BaseAdapter, ?> mHost;
        private final Rows mReplacement;

        ReplaceAndReveal(final AbstractAdapterView<BaseAdapter, ?> host, final Rows replacement) {
            mHost = host;
            mReplacement = replacement;
        }

        @Override
        public void run() {
            mHost.setAdapter(mReplacement);
            mHost.scrollToPositionWithOffset(13, 15);
        }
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

    private static final class ReplaceRows implements Runnable {
        final AbstractAdapterView<BaseAdapter, ?> mHost;
        final BaseAdapter mReplacement;

        ReplaceRows(final AbstractAdapterView<BaseAdapter, ?> host, final BaseAdapter replacement) {
            mHost = host;
            mReplacement = replacement;
        }

        @Override
        public void run() {
            mHost.setAdapter(mReplacement);
        }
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

    private static final class Reveal implements Runnable {
        private final AbstractAdapterView<?, ?> mHost;
        private final int mPosition;
        private final Integer mEdge;

        Reveal(final AbstractAdapterView<?, ?> host, final int position) {
            this(host, position, null);
        }

        Reveal(final AbstractAdapterView<?, ?> host, final int position, final Integer edge) {
            mHost = host;
            mPosition = position;
            mEdge = edge;
        }

        @Override
        public void run() {
            if (mEdge == null) mHost.scrollToPosition(mPosition);
            else mHost.scrollToPositionWithOffset(mPosition, mEdge);
        }
    }

    private ListView<BaseAdapter> list(final int resource) {
        final View inflated = LayoutInflater.from(mActivity).inflate(resource, mRoot, false);
        @SuppressWarnings("unchecked") // Inflated layout is a ListView populated with mRows.
        final ListView<BaseAdapter> list = (ListView<BaseAdapter>) inflated;
        setUp(list);
        return list;
    }

    private void setUp(final AbstractAdapterView<BaseAdapter, ?> view) {
        mActivity.setContentView(mRoot);
        mRoot.removeAllViews();
        mRoot.addView(view, new FrameLayout.LayoutParams(300, 300));
        view.setAdapter(mRows);
    }

    private static View row(final AbstractAdapterView<?, ?> host, final int position) {
        return host.sceneLayout().getViewForPosition(position);
    }

    private static void layout(final View host) {
        final int spec = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY);
        host.forceLayout();
        host.measure(spec, spec);
        host.layout(0, 0, 300, 300);
    }

    private static final class Card extends Button implements RowLifecycle {
        private final Rows mRows;

        Card(final Rows rows, final ViewGroup parent) {
            super(parent.getContext());
            mRows = rows;
        }

        @Override
        public void onRowUnbound() {
            final Runnable callback = mRows.mOnUnbind;
            mRows.mOnUnbind = null;
            if (callback != null) callback.run();
        }

        @Override
        public void onRowReleased() {}
    }

    private static final class IndexedRows extends Rows implements FixedItemExtentProvider {
        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return 100;
        }
    }

    private static class Rows extends IncrementalAdapter {
        private boolean mStable = true;
        private int mRefreshes;
        private int mRefreshPosition = AdapterView.INVALID_POSITION;
        private Runnable mBeforeRefresh;
        private Runnable mOnRefreshId;
        private Runnable mOnRetryBind;
        private int mExtent = 100;
        private Runnable mOnId;
        private Runnable mOnUnbind;
        private int mCount = 50;
        private int mFirstId;
        private int mBinds;
        private Runnable mOnCount;

        @Override
        public int getCount() {
            final Runnable action = mOnCount;
            mOnCount = null;
            if (action != null) action.run();
            return mCount;
        }

        @Override
        public Integer getItem(final int position) {
            return position + mFirstId;
        }

        @Override
        public long getItemId(final int position) {
            final Runnable callback = mOnId;
            mOnId = null;
            if (callback != null) callback.run();
            return position + mFirstId;
        }

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            mBinds++;
            if (mRefreshes > 0
                    && (mRefreshPosition == AdapterView.INVALID_POSITION
                            || mRefreshPosition == position)) {
                mRefreshes--;
                final Runnable callback = mBeforeRefresh;
                mBeforeRefresh = null;
                if (callback != null) callback.run();
                mCount++;
                mFirstId--;
                mOnId = mOnRefreshId;
                notifyDataSetChanged();
            } else if (mOnRetryBind != null) {
                final Runnable callback = mOnRetryBind;
                mOnRetryBind = null;
                callback.run();
            }
            if (convert != null) return convert;
            final Button row = new Card(this, parent);
            row.setFocusableInTouchMode(true);
            row.setLayoutParams(new ViewGroup.LayoutParams(mExtent, mExtent));
            return row;
        }
    }
}
