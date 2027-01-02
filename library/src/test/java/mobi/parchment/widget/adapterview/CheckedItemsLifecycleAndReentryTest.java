// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.os.Parcelable;
import android.util.SparseArray;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {24, 36})
public final class CheckedItemsLifecycleAndReentryTest extends CheckedItemsRestoreTestSupport {

    @Test
    public void disablingSelectionWhileWaitingCancelsRestorationAndResetsAccessibility() {
        final Rows rows = new Rows();
        recreate(rows);
        mList.setMultiSelectEnabled(false);
        assertThat(mChanges.mCounts).containsExactly(0);
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED, "listener:0");
        verifyHostSelectionMode(AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_SINGLE);

        rows.insert(15, 11);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.getChildAt(0).isActivated()).isFalse();
        assertThat(mList.getChildAt(1).isActivated()).isFalse();
        final AccessibilityNodeInfo rowInfo = mList.getChildAt(0).createAccessibilityNodeInfo();
        assertThat(rowInfo.isCheckable()).isFalse();
        assertCheckedNode(rowInfo, false);
        assertThat(rowInfo.isSelected()).isFalse();
        assertThat(rowInfo.getCollectionItemInfo().isSelected()).isFalse();
    }

    @Test
    public void disablingThenReenablingWhileEmptyDoesNotRevivePendingIds() {
        final Rows rows = new Rows();
        recreate(rows);
        mList.setMultiSelectEnabled(false);
        mList.setMultiSelectEnabled(true);
        assertThat(mList.getCheckedItemIds()).isEmpty();

        rows.insert(15, 11);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.getChildAt(0).isActivated()).isFalse();
        assertThat(mList.getChildAt(1).isActivated()).isFalse();
        assertThat(mChanges.mCounts).containsExactly(0);
    }

    @Test
    public void disabledHostKeepsRestoredChecksAndOmitsClearSelectionAction() {
        final Rows rows = new Rows();
        recreate(rows);
        mList.setEnabled(false);
        rows.insert(15, 12, 11, 13);
        layout();

        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mList.getChildAt(0).isActivated()).isTrue();
        assertThat(mList.getChildAt(1).isActivated()).isFalse();
        assertThat(mList.getChildAt(2).isActivated()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();
        verifyHostSelectionMode(AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE);
        verifyMultiSelectRowAccessibility(0, true, false);
        verifyMultiSelectRowAccessibility(1, false, false);
        verifyMultiSelectRowAccessibility(2, true, false);
    }

    @Test
    public void twoConsecutiveRecreationsWhileEmptyWithNewAdaptersPreservePendingIds() {
        final Rows firstEmpty = new Rows();
        recreate(firstEmpty);
        final Rows secondEmpty = new Rows();
        recreate(secondEmpty);
        secondEmpty.insert(15, 12, 11, 13);
        verifyRestored();
    }

    @Test
    public void secondRestoreWhileAwaitingEmptyAdapterReplacesOrCancelsPriorPendingSelection() {
        final Rows rows = new Rows();
        recreate(rows);
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);

        final CheckedItemsState replacementChecked =
                roundTripState(
                        new CheckedItemsState(
                                View.BaseSavedState.EMPTY_STATE, checkedIdsOf(12L, 14L)));
        final SparseArray<Parcelable> replacementState = new SparseArray<>();
        replacementState.put(mList.getId(), replacementChecked);
        mList.restoreHierarchyState(replacementState);
        assertThat(mList.getCheckedItemIds()).containsExactly(12, 14);
        assertThat(mChanges.mCounts).isEmpty();

        rows.insert(11, 12, 14, 15);
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(12, 14);
        assertThat(mList.isItemChecked(0)).isFalse();
        assertThat(mList.isItemChecked(1)).isTrue();
        assertThat(mList.isItemChecked(2)).isTrue();
        assertThat(mList.isItemChecked(3)).isFalse();
        assertThat(mList.getChildAt(0).isActivated()).isFalse();
        assertThat(mList.getChildAt(1).isActivated()).isTrue();
        assertThat(mList.getChildAt(2).isActivated()).isTrue();
        assertThat(mList.getChildAt(3).isActivated()).isFalse();
        assertThat(mChanges.mCounts).isEmpty();

        selectTwoModels();
        final Rows cancelRows = new Rows();
        recreate(cancelRows);
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);

        final CheckedItemsState emptyChecked =
                roundTripState(
                        new CheckedItemsState(View.BaseSavedState.EMPTY_STATE, checkedIdsOf()));
        final SparseArray<Parcelable> emptyState = new SparseArray<>();
        emptyState.put(mList.getId(), emptyChecked);
        mList.restoreHierarchyState(emptyState);
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mChanges.mCounts).isEmpty();

        cancelRows.insert(11, 15);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.getChildAt(0).isActivated()).isFalse();
        assertThat(mList.getChildAt(1).isActivated()).isFalse();
        assertThat(mChanges.mCounts).isEmpty();
    }

    @Test
    public void secondRecreationAfterRestorationAndEditPreservesUpdatedSelection() {
        final Rows first = new Rows();
        recreate(first);
        first.insert(15, 12, 11, 13);
        verifyRestored();

        mList.setItemChecked(3, true);
        mList.setItemChecked(0, false);
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 13);

        final Rows second = new Rows();
        final SparseArray<Parcelable> state = saveState();
        restoreStateOntoNewList(second, state);
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 13);

        second.insert(13, 10, 11);
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 13);
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.isItemChecked(1)).isFalse();
        assertThat(mList.isItemChecked(2)).isTrue();
        assertThat(mList.getChildAt(0).isActivated()).isTrue();
        assertThat(mList.getChildAt(1).isActivated()).isFalse();
        assertThat(mList.getChildAt(2).isActivated()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();
    }

    @Test
    public void restoringEmptySelectionEnablesMultiSelectWithoutAwaitingOrNotifying() {
        mList.clearChoices();
        final SparseArray<Parcelable> state = saveState();
        final Rows rows = new Rows();
        restoreStateOntoNewList(rows, state);

        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mChanges.mCounts).isEmpty();

        rows.insert(15, 11);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.getChildAt(0).isActivated()).isFalse();
        assertThat(mChanges.mCounts).isEmpty();
        verifyHostSelectionMode(AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE);
        verifyMultiSelectRowAccessibility(0, false, true);
    }

    @Test
    public void restoringOntoPopulatedAdapterRestoresLayoutAndSuperStateBeforeFiringListener() {
        mList.scrollByPixels(ROW * 2);
        layout();
        final SparseArray<Parcelable> state = saveState();
        final CheckedItemsState savedChecked = (CheckedItemsState) state.get(mList.getId());
        final LayoutManagerState<?> savedLayout =
                (LayoutManagerState<?>) savedChecked.getSuperState();
        final int expectedStart = savedLayout.getStartCellPosition();
        final int expectedOffset = savedLayout.getOffset();

        final Rows allPresent = rowsOf(15, 12, 11, 13);
        restoreStateOntoNewList(allPresent, state);
        verifyRestored();

        final Rows missingOne = rowsOf(15, 12, 13, 14, 16, 17);
        final RestoreOrderObserver observer = new RestoreOrderObserver(mTimeline);
        mRoot.removeView(mList);
        attach(missingOne);
        mChanges.reset();
        mTimeline.clear();
        mList.setOnCheckedItemsChangedListener(observer);

        mList.restoreHierarchyState(state);
        assertThat(observer.mCallCount).isEqualTo(1);
        assertThat(observer.mChildCountDuringCallback).isZero();
        assertThat(observer.mLayoutRequestedDuringCallback).isTrue();
        assertThat(observer.mStartDuringCallback).isEqualTo(expectedStart);
        assertThat(observer.mOffsetDuringCallback).isEqualTo(expectedOffset);
        assertThat(observer.mIdsDuringCallback).containsExactly(15);
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED, "observer:1");
    }

    @Test
    public void detachedRestoreReconcilesWhenRowsArriveBeforeAttach() {
        final SparseArray<Parcelable> state = saveState();
        mRoot.removeView(mList);

        final View inflated =
                View.inflate(mRoot.getContext(), R.layout.surface_vertical_list_view, null);
        mList = inflated.findViewById(R.id.surface_vertical_list_view);
        final Rows rows = new Rows();
        mList.setAdapter(rows);
        mChanges.reset();
        mTimeline.clear();
        mList.setAccessibilityDelegate(mAccessibilityEvents);
        mList.setOnCheckedItemsChangedListener(mChanges);
        mList.restoreHierarchyState(state);
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);

        rows.insert(15, 12, 11, 13);
        mRoot.addView(mList, new FrameLayout.LayoutParams(SIDE, SIDE));
        verifyRestored();

        rows.mIds.remove(0);
        rows.notifyItemRangeRemoved(0, 1);
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(11);
        assertThat(mChanges.mCounts).containsExactly(1);
    }

    @Test
    public void nonStructuralItemRangeChangedPreservesPendingAndRestoredChecks() {
        final Rows rows = new Rows();
        recreate(rows);
        rows.notifyItemRangeChanged(0, 0, "noop");
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);

        rows.insert(15, 12, 11, 13);
        verifyRestored();

        rows.notifyItemRangeChanged(0, 2, "payload");
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mList.getChildAt(0).isActivated()).isTrue();
        assertThat(mList.getChildAt(2).isActivated()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();
        verifyMultiSelectRowAccessibility(0, true, true);
        verifyMultiSelectRowAccessibility(2, true, true);
    }

    @Test
    public void reentrantClearChoicesAndDisableInsideListenerLeaveConsistentState() {
        final Rows firstRows = new Rows();
        recreate(firstRows);
        final ReentrantListener clearListener = new ReentrantListener(false);
        mList.setOnCheckedItemsChangedListener(clearListener);
        firstRows.insert(15, 10);
        layout();
        assertThat(clearListener.mObservedCounts).containsExactly(1, 0);
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.getChildAt(0).isActivated()).isFalse();
        firstRows.insert(11);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();

        selectTwoModels();
        final Rows secondRows = new Rows();
        recreate(secondRows);
        final ReentrantListener disableListener = new ReentrantListener(true);
        mList.setOnCheckedItemsChangedListener(disableListener);
        secondRows.insert(15, 10);
        layout();
        assertThat(disableListener.mObservedCounts).containsExactly(1, 0);
        assertThat(mList.isMultiSelectEnabled()).isFalse();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.getChildAt(0).isActivated()).isFalse();
        assertThat(mList.getChildAt(0).createAccessibilityNodeInfo().isCheckable()).isFalse();
        secondRows.insert(11);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
    }

    @Test
    public void restoringASecondListKeepsTheFirstListsOutstandingRequest() {
        final Rows sparse = selectAllRows(OVER_DIRECT_LIMIT, SPARSE_STEP);
        final SparseArray<Parcelable> firstState = saveStateWithinBudget();
        final Rows contiguous = selectAllRows(5_000, 1);
        final SparseArray<Parcelable> secondState = saveStateWithinBudget();

        restoreStateOntoNewList(sparse, firstState);
        final ListView<BaseAdapter> first = mList;
        assertThat(first.isCheckedItemRestoreRequired()).isTrue();
        attach(contiguous);
        mList.restoreHierarchyState(secondState);
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).hasSize(5_000);
        assertThat(first.isCheckedItemRestoreRequired()).isTrue();

        first.restoreCheckedItemIds(new long[] {1L + SPARSE_STEP});
        assertThat(first.isCheckedItemRestoreRequired()).isFalse();
        assertThat(first.getCheckedItemIds()).containsExactly(1L + SPARSE_STEP);
        assertThat(mList.getCheckedItemIds()).hasSize(5_000);
    }

    private static final class RestoreOrderObserver
            implements AbstractAdapterView.OnCheckedItemsChangedListener {
        private final List<String> mTimeline;
        private int mCallCount;
        private int mChildCountDuringCallback;
        private boolean mLayoutRequestedDuringCallback;
        private int mStartDuringCallback;
        private int mOffsetDuringCallback;
        private long[] mIdsDuringCallback;

        private RestoreOrderObserver(final List<String> timeline) {
            mTimeline = timeline;
        }

        @Override
        public void onCheckedItemsChanged(final AbstractAdapterView<?, ?> host) {
            mCallCount++;
            mChildCountDuringCallback = host.getChildCount();
            mLayoutRequestedDuringCallback = host.isLayoutRequested();
            mIdsDuringCallback = host.getCheckedItemIds();
            final CheckedItemsState current = (CheckedItemsState) host.onSaveInstanceState();
            final LayoutManagerState<?> layout = (LayoutManagerState<?>) current.getSuperState();
            mStartDuringCallback = layout.getStartCellPosition();
            mOffsetDuringCallback = layout.getOffset();
            mTimeline.add("observer:" + mIdsDuringCallback.length);
        }
    }

    private static final class ReentrantListener
            implements AbstractAdapterView.OnCheckedItemsChangedListener {
        private final boolean mDisable;
        private final List<Integer> mObservedCounts = new ArrayList<>();
        private boolean mMutated;

        private ReentrantListener(final boolean disable) {
            mDisable = disable;
        }

        @Override
        public void onCheckedItemsChanged(final AbstractAdapterView<?, ?> host) {
            final int count = host.getCheckedItemIds().length;
            mObservedCounts.add(count);
            if (mMutated) return;
            mMutated = true;
            if (mDisable) {
                host.setMultiSelectEnabled(false);
            } else {
                host.clearChoices();
            }
        }
    }
}
