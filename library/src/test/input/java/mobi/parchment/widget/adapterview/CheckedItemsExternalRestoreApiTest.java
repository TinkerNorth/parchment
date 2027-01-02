// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.test.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {24, 36})
public final class CheckedItemsExternalRestoreApiTest extends CheckedItemsRestoreTestSupport {

    @Test
    public void restoreCheckedItemIdsErrorPathsLeaveStateUntouched() {
        mList.setMultiSelectEnabled(false);
        try {
            mList.restoreCheckedItemIds(null);
            fail("Expected IllegalArgumentException for null ids when disabled");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessage(CHECKED_IDS_REQUIRED_ERROR);
        }
        assertThat(mList.isMultiSelectEnabled()).isFalse();

        final PlainRows positionOnly = new PlainRows();
        positionOnly.mStable = false;
        positionOnly.mIds.addAll(Arrays.asList(10, 11, 12));
        mList.setAdapter(positionOnly);
        layout();
        try {
            mList.restoreCheckedItemIds(new long[] {10L});
            fail("Expected IllegalArgumentException for position-only adapter");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessage(STABLE_ID_ERROR);
        }
        assertThat(mList.isMultiSelectEnabled()).isFalse();

        selectTwoModels();
        try {
            mList.restoreCheckedItemIds(null);
            fail("Expected IllegalArgumentException for null ids with active checks");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessage(CHECKED_IDS_REQUIRED_ERROR);
        }
        assertThat(mList.getCheckedItemIds()).containsExactly(11L, 15L);

        final Rows sparse = selectAllRows(OVER_DIRECT_LIMIT, SPARSE_STEP);
        restoreStateOntoNewList(sparse, saveStateWithinBudget());
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        try {
            mList.restoreCheckedItemIds(null);
            fail("Expected IllegalArgumentException for null ids when restore required");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessage(CHECKED_IDS_REQUIRED_ERROR);
        }
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
    }

    @Test
    public void
            restoreCheckedItemIdsCoversNullAdapterEmptyArrayPopulatedMatchingMissingAndIndexed() {
        mList.setMultiSelectEnabled(false);
        mList.setAdapter(null);
        final long[] callerIds = {15L, 11L, 11L, 16L};
        mList.restoreCheckedItemIds(callerIds);
        Arrays.fill(callerIds, 13L);
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).containsExactly(15L, 11L, 16L);

        mChanges.reset();
        mTimeline.clear();
        mList.setOnCheckedItemsChangedListener(mChanges);
        final Rows emptyFirst = new Rows();
        mList.setAdapter(emptyFirst);
        assertThat(mList.getCheckedItemIds()).containsExactly(15L, 11L, 16L);
        assertThat(mChanges.mCounts).isEmpty();
        emptyFirst.insert(11, 13, 15);
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(15L, 11L);
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.isItemChecked(1)).isFalse();
        assertThat(mList.isItemChecked(2)).isTrue();
        assertThat(mChanges.mCounts).containsExactly(2);
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED, "listener:2");

        mList.setMultiSelectEnabled(false);
        mList.setAdapter(null);
        mList.restoreCheckedItemIds(new long[] {15L, 11L});
        mChanges.reset();
        mTimeline.clear();
        mList.setAdapter(rowsOf(11, 13, 15));
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(15L, 11L);
        assertThat(mList.getChildAt(0).isActivated()).isTrue();
        assertThat(mList.getChildAt(2).isActivated()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();

        final Rows sparse = selectAllRows(OVER_DIRECT_LIMIT, SPARSE_STEP);
        restoreStateOntoNewList(sparse, saveStateWithinBudget());
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        mChanges.reset();
        mTimeline.clear();
        mList.restoreCheckedItemIds(new long[0]);
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).isEmpty();

        final Rows populated = rowsOf(10, 11, 12, 15);
        mList.setMultiSelectEnabled(false);
        mList.setAdapter(populated);
        layout();
        mChanges.reset();
        mTimeline.clear();
        mList.setOnCheckedItemsChangedListener(mChanges);
        mList.restoreCheckedItemIds(new long[] {11L, 15L});
        assertThat(mList.getCheckedItemIds()).containsExactly(11L, 15L);
        assertThat(mList.getChildAt(1).isActivated()).isTrue();
        assertThat(mList.getChildAt(3).isActivated()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED);

        mList.setMultiSelectEnabled(false);
        layout();
        mChanges.reset();
        mTimeline.clear();
        mList.restoreCheckedItemIds(new long[] {11L, 999L, 15L});
        assertThat(mList.getCheckedItemIds()).containsExactly(11L, 15L);
        assertThat(mList.getChildAt(1).isActivated()).isTrue();
        assertThat(mList.getChildAt(3).isActivated()).isTrue();
        assertThat(mChanges.mCounts).containsExactly(2);
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED, "listener:2");

        final IndexedRows indexed = new IndexedRows();
        indexed.insertAll(buildLargeIds());
        mList.setMultiSelectEnabled(false);
        mList.setAdapter(indexed);
        layout();
        indexed.resetCounts();
        mChanges.reset();
        mTimeline.clear();
        mList.restoreCheckedItemIds(new long[] {11L, 15L});
        assertThat(mList.getCheckedItemIds()).containsExactly(11L, 15L);
        assertThat(indexed.lookupCountFor(11L)).isEqualTo(1);
        assertThat(indexed.lookupCountFor(15L)).isEqualTo(1);
        assertThat(indexed.mGetItemIdCalls).isLessThan(MAX_INDEXED_RESTORE_ID_CALLS);
        assertThat(mChanges.mCounts).isEmpty();

        final QueuedExecutor worker = new QueuedExecutor();
        final Snapshots asyncRows = new Snapshots(worker);
        asyncRows.submitList(buildLargeIds());
        worker.runNext();
        shadowOf(Looper.getMainLooper()).idle();
        mList.setMultiSelectEnabled(false);
        mList.setAdapter(asyncRows);
        layout();
        asyncRows.mStableIdCalls = 0;
        mList.restoreCheckedItemIds(new long[] {11L, 15L});
        assertThat(mList.getCheckedItemIds()).containsExactly(11L, 15L);
        assertThat(mList.isItemChecked(FIRST_CHECKED_INDEX)).isTrue();
        assertThat(mList.isItemChecked(SECOND_CHECKED_INDEX)).isTrue();
        assertThat(asyncRows.mStableIdCalls).isLessThan(MAX_INDEXED_RESTORE_ID_CALLS);
    }

    @Test
    public void recreationWhileAwaitingRestoreAfterAppRestoreHandlesDenseAndSparseCorrectly() {
        final long[] denseIds = new long[CATALOG_COUNT];
        for (int index = 0; index < CATALOG_COUNT; index++) {
            denseIds[index] = 1L + index;
        }
        final IndexedRows emptyDense = new IndexedRows();
        mList.setMultiSelectEnabled(false);
        mList.setAdapter(emptyDense);
        mList.restoreCheckedItemIds(denseIds);
        assertThat(mList.getCheckedItemIds()).isEqualTo(denseIds);

        final SparseArray<Parcelable> denseState = saveStateWithinBudget();
        final IndexedRows nextEmptyDense = new IndexedRows();
        restoreStateOntoNewList(nextEmptyDense, denseState);
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).isEqualTo(denseIds);

        final List<Integer> denseItems = new ArrayList<>(CATALOG_COUNT);
        for (int index = 0; index < CATALOG_COUNT; index++) {
            denseItems.add(1 + index);
        }
        nextEmptyDense.insertAll(denseItems);
        layout();
        assertThat(mList.getCheckedItemIds()).isEqualTo(denseIds);
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.isItemChecked(CATALOG_COUNT - 1)).isTrue();

        final long[] sparseIds = new long[OVER_DIRECT_LIMIT];
        for (int index = 0; index < OVER_DIRECT_LIMIT; index++) {
            sparseIds[index] = 1L + (long) index * SPARSE_STEP;
        }
        final Rows emptySparse = new Rows();
        mList.setMultiSelectEnabled(false);
        mList.setAdapter(emptySparse);
        mList.restoreCheckedItemIds(sparseIds);
        assertThat(mList.getCheckedItemIds()).isEqualTo(sparseIds);

        final SparseArray<Parcelable> sparseState = saveStateWithinBudget();
        final Rows nextEmptySparse = new Rows();
        restoreStateOntoNewList(nextEmptySparse, sparseState);
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();
    }

    @Test
    public void replacingAdapterDoesNotClearPendingRestoreRequiredFlag() {
        final Rows sparse = selectAllRows(OVER_DIRECT_LIMIT, SPARSE_STEP);
        restoreStateOntoNewList(sparse, saveStateWithinBudget());
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();

        mList.setAdapter(rowsOf(100, 101, 102));
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();

        mList.clearChoices();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
    }

    @Test
    public void externalRestoreAndEmptyAppRestoreClearVisibleChecksAndEmitAccessibilityEvent() {
        mChanges.reset();
        mTimeline.clear();
        mList.setOnCheckedItemsChangedListener(mChanges);
        assertThat(mList.getChildAt(1).isActivated()).isTrue();

        final CheckedItemsState externalEmptySuper =
                roundTripState(
                        new CheckedItemsState(
                                View.BaseSavedState.EMPTY_STATE, CheckedIds.EXTERNAL));
        final SparseArray<Parcelable> externalState = new SparseArray<>();
        externalState.put(mList.getId(), externalEmptySuper);
        mList.restoreHierarchyState(externalState);

        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.getChildAt(1).isActivated()).isFalse();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED);

        mList.setItemChecked(1, true);
        assertThat(mList.getChildAt(1).isActivated()).isTrue();
        mChanges.reset();
        mTimeline.clear();

        mList.restoreCheckedItemIds(new long[0]);
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.getChildAt(1).isActivated()).isFalse();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED);
    }

    @Test
    public void selectAllOnAllDisabledRowsIsANoOpAndKeepsRestoreRequired() {
        final Rows sparse = selectAllRows(OVER_DIRECT_LIMIT, SPARSE_STEP);
        final SparseArray<Parcelable> overflowState = saveStateWithinBudget();
        final Rows allDisabled = new Rows();
        for (int pos = 0; pos < OVER_DIRECT_LIMIT; pos++) {
            allDisabled.mIds.add(1 + pos * SPARSE_STEP);
            allDisabled.mDisabledPositions.add(pos);
        }
        restoreStateOntoNewList(allDisabled, overflowState);
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();

        assertThat(dispatchKey(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON)).isTrue();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mChanges.mCounts).isEmpty();
    }

    @Test
    public void emptyAdapterSelectAllIsANoOpAndKeepsRestoreRequired() {
        final Rows sparse = selectAllRows(OVER_DIRECT_LIMIT, SPARSE_STEP);
        final SparseArray<Parcelable> overflowState = saveStateWithinBudget();
        final Rows empty = new Rows();
        restoreStateOntoNewList(empty, overflowState);
        layout();
        assertThat(mList.getCount()).isZero();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        mChanges.reset();
        mTimeline.clear();

        assertThat(dispatchKey(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON)).isTrue();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).isEmpty();
    }

    @Test
    public void
            restoreCheckedItemIdsDuplicateCheckedIdIsAtomicAcrossDisabledOverflowAndActiveStates() {
        final PlainRows duplicateRows = new PlainRows();
        duplicateRows.mIds.addAll(Arrays.asList(10, 11, 12, 11, 15));

        mList.setMultiSelectEnabled(false);
        mList.setAdapter(duplicateRows);
        layout();
        mChanges.reset();
        mTimeline.clear();
        mList.setOnCheckedItemsChangedListener(mChanges);
        try {
            mList.restoreCheckedItemIds(new long[] {11L, 15L});
            fail("Expected IllegalArgumentException for duplicate checked ID when disabled");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessage(DUPLICATE_ID_ERROR);
        }
        assertThat(mList.isMultiSelectEnabled()).isFalse();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).isEmpty();

        mList.setMultiSelectEnabled(true);
        final Rows sparse = selectAllRows(OVER_DIRECT_LIMIT, SPARSE_STEP);
        final SparseArray<Parcelable> overflowState = saveStateWithinBudget();
        restoreStateOntoNewList(duplicateRows, overflowState);
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        mChanges.reset();
        mTimeline.clear();
        try {
            mList.restoreCheckedItemIds(new long[] {11L, 15L});
            fail(
                    "Expected IllegalArgumentException for duplicate checked ID when restore"
                            + " required");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessage(DUPLICATE_ID_ERROR);
        }
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).isEmpty();

        mList.clearChoices();
        mList.setItemChecked(0, true);
        mList.setItemChecked(2, true);
        assertThat(mList.getCheckedItemIds()).containsExactly(10L, 12L);
        assertThat(mList.getChildAt(0).isActivated()).isTrue();
        assertThat(mList.getChildAt(2).isActivated()).isTrue();
        mChanges.reset();
        mTimeline.clear();
        try {
            mList.restoreCheckedItemIds(new long[] {11L, 15L});
            fail("Expected IllegalArgumentException for duplicate checked ID with active checks");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessage(DUPLICATE_ID_ERROR);
        }
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).containsExactly(10L, 12L);
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.isItemChecked(2)).isTrue();
        assertThat(mList.getChildAt(0).isActivated()).isTrue();
        assertThat(mList.getChildAt(2).isActivated()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).isEmpty();
    }

    @Test
    public void restoreCheckedItemIdsOnPreActivatedRowAvoidsDoubleRedrawAndSpuriousEvent() {
        final Rows uniqueRows = rowsOf(10, 11, 12, 13);
        mList.setMultiSelectEnabled(false);
        mList.setAdapter(uniqueRows);
        layout();
        mList.getChildAt(1).setActivated(true);
        mChanges.reset();
        mTimeline.clear();
        mList.setOnCheckedItemsChangedListener(mChanges);

        mList.restoreCheckedItemIds(new long[] {11L});
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).containsExactly(11L);
        assertThat(mList.getChildAt(1).isActivated()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).isEmpty();

        mList.setMultiSelectEnabled(false);
        layout();
        mList.getChildAt(1).setActivated(true);
        mChanges.reset();
        mTimeline.clear();

        mList.restoreCheckedItemIds(new long[] {11L, 12L});
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).containsExactly(11L, 12L);
        assertThat(mList.getChildAt(1).isActivated()).isTrue();
        assertThat(mList.getChildAt(2).isActivated()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED);
    }

    @Test
    public void detachedRestoreCheckedItemIdsHandlesEmptyPopulatedAndOverflowRequestBeforeAttach() {
        mRoot.removeView(mList);
        final View emptyInflated =
                View.inflate(mRoot.getContext(), R.layout.surface_vertical_list_view, null);
        mList = emptyInflated.findViewById(R.id.surface_vertical_list_view);
        final Rows emptyBeforeAttach = new Rows();
        mList.setAdapter(emptyBeforeAttach);
        mChanges.reset();
        mTimeline.clear();
        mList.setAccessibilityDelegate(mAccessibilityEvents);
        mList.setOnCheckedItemsChangedListener(mChanges);
        mList.restoreCheckedItemIds(new long[] {15L, 11L});
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).containsExactly(15L, 11L);

        emptyBeforeAttach.insert(11, 12, 15);
        mRoot.addView(mList, new FrameLayout.LayoutParams(SIDE, SIDE));
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(15L, 11L);
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.isItemChecked(1)).isFalse();
        assertThat(mList.isItemChecked(2)).isTrue();
        assertThat(mList.getChildAt(0).isActivated()).isTrue();
        assertThat(mList.getChildAt(1).isActivated()).isFalse();
        assertThat(mList.getChildAt(2).isActivated()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();

        selectAllRows(OVER_DIRECT_LIMIT, SPARSE_STEP);
        final SparseArray<Parcelable> overflowState = saveStateWithinBudget();
        mRoot.removeView(mList);

        final View populatedInflated =
                View.inflate(mRoot.getContext(), R.layout.surface_vertical_list_view, null);
        mList = populatedInflated.findViewById(R.id.surface_vertical_list_view);
        final Rows populatedBeforeAttach = rowsOf(10, 11, 12, 15);
        mList.setAdapter(populatedBeforeAttach);
        mChanges.reset();
        mTimeline.clear();
        mList.setAccessibilityDelegate(mAccessibilityEvents);
        mList.setOnCheckedItemsChangedListener(mChanges);
        mList.restoreHierarchyState(overflowState);
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();

        mList.restoreCheckedItemIds(new long[] {15L, 11L});
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).containsExactly(15L, 11L);

        mRoot.addView(mList, new FrameLayout.LayoutParams(SIDE, SIDE));
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).containsExactly(15L, 11L);
        assertThat(mList.getChildAt(0).isActivated()).isFalse();
        assertThat(mList.getChildAt(1).isActivated()).isTrue();
        assertThat(mList.getChildAt(2).isActivated()).isFalse();
        assertThat(mList.getChildAt(3).isActivated()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();
    }
}
