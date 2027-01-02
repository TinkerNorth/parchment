// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import java.util.concurrent.TimeUnit;
import mobi.parchment.test.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class ImmediateRevealBindRefreshReentryTest extends ImmediateRevealTestSupport {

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

    private AbstractAdapterView<BaseAdapter, ?> selectedList(final FallbackCountRows rows) {
        final AbstractAdapterView<BaseAdapter, ?> list = list(R.layout.settle_list_center);
        list.setAdapter(rows);
        layout(list);
        list.setSelection(27);
        return list;
    }
}
