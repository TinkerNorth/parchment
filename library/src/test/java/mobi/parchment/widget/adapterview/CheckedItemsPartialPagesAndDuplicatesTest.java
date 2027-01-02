// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.SparseArray;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {24, 36})
public final class CheckedItemsPartialPagesAndDuplicatesTest
        extends CheckedItemsRestoreTestSupport {

    @Test
    public void partialFirstPageDropsMissingIdOnceAndSecondPageDoesNotReviveItIncremental() {
        final Rows rows = new Rows();
        recreate(rows);
        rows.insert(15, 10);
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(15);
        assertThat(mChanges.mCounts).containsExactly(1);
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED, "listener:1");

        rows.insert(11);
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(15);
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.isItemChecked(2)).isFalse();
        assertThat(mList.getChildAt(2).isActivated()).isFalse();
        assertThat(mChanges.mCounts).containsExactly(1);
        verifyMultiSelectRowAccessibility(2, false, true);
    }

    @Test
    public void partialFirstPageDropsMissingIdOnceAndSecondPageDoesNotReviveItAsync() {
        final Snapshots rows = new Snapshots(new Immediate());
        recreate(rows);
        rows.submitList(Arrays.asList(15, 10));
        shadowOf(Looper.getMainLooper()).idle();
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(15);
        assertThat(mChanges.mCounts).containsExactly(1);
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED, "listener:1");

        rows.submitList(Arrays.asList(15, 10, 11));
        shadowOf(Looper.getMainLooper()).idle();
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(15);
        assertThat(mList.isItemChecked(2)).isFalse();
        assertThat(mList.getChildAt(2).isActivated()).isFalse();
        assertThat(mChanges.mCounts).containsExactly(1);
        verifyMultiSelectRowAccessibility(2, false, true);
    }

    @Test
    public void firstPageMissingAllSavedIdsClearsOnceAndSecondPageDoesNotReviveThem() {
        final Rows rows = new Rows();
        recreate(rows);
        rows.insert(20, 21);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mChanges.mCounts).containsExactly(0);
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED, "listener:0");

        rows.insert(11, 15);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.isItemChecked(2)).isFalse();
        assertThat(mList.isItemChecked(3)).isFalse();
        assertThat(mList.getChildAt(2).isActivated()).isFalse();
        assertThat(mList.getChildAt(3).isActivated()).isFalse();
        assertThat(mChanges.mCounts).containsExactly(0);
        verifyMultiSelectRowAccessibility(2, false, true);
        verifyMultiSelectRowAccessibility(3, false, true);

        selectTwoModels();
        final Snapshots asyncRows = new Snapshots(new Immediate());
        recreate(asyncRows);
        asyncRows.submitList(Arrays.asList(20, 21));
        shadowOf(Looper.getMainLooper()).idle();
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mChanges.mCounts).containsExactly(0);
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED, "listener:0");

        asyncRows.submitList(Arrays.asList(20, 21, 11, 15));
        shadowOf(Looper.getMainLooper()).idle();
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.getChildAt(2).isActivated()).isFalse();
        assertThat(mList.getChildAt(3).isActivated()).isFalse();
        assertThat(mChanges.mCounts).containsExactly(0);
    }

    @Test
    public void emptyFinalResultKeepsPendingIdsUntilClearChoicesAndDoesNotReviveAfterClear() {
        final Snapshots asyncRows = new Snapshots(new Immediate());
        recreate(asyncRows);
        asyncRows.submitList(Collections.emptyList());
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mChanges.mCounts).isEmpty();

        mList.clearChoices();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mChanges.mCounts).containsExactly(0);
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED, "listener:0");

        asyncRows.submitList(Arrays.asList(15, 11));
        shadowOf(Looper.getMainLooper()).idle();
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.getChildAt(0).isActivated()).isFalse();
        assertThat(mList.getChildAt(1).isActivated()).isFalse();
        assertThat(mChanges.mCounts).containsExactly(0);

        selectTwoModels();
        final Rows rows = new Rows();
        recreate(rows);
        rows.notifyDataSetChanged();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mChanges.mCounts).isEmpty();

        mList.clearChoices();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mChanges.mCounts).containsExactly(0);

        rows.insert(15, 11);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.getChildAt(0).isActivated()).isFalse();
        assertThat(mChanges.mCounts).containsExactly(0);
    }

    @Test
    public void emptyingAnAlreadyRestoredListDropsIdsAndRefillingDoesNotReviveThem() {
        final Rows rows = new Rows();
        recreate(rows);
        rows.insert(15, 12, 11, 13);
        verifyRestored();

        rows.mIds.clear();
        rows.notifyItemRangeRemoved(0, 4);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mChanges.mCounts).containsExactly(0);
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED, "listener:0");

        rows.insert(15, 12, 11, 13);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.getChildAt(0).isActivated()).isFalse();
        assertThat(mList.getChildAt(2).isActivated()).isFalse();
        assertThat(mChanges.mCounts).containsExactly(0);
    }

    @Test
    public void adapterReplacementFromNullEmptyAndEmptyThroughNullRestoresPendingIds() {
        recreate(null);
        final Rows firstNonEmpty = rowsOf(15, 12, 11, 13);
        mList.setAdapter(firstNonEmpty);
        verifyRestored();

        selectTwoModels();
        recreate(new Rows());
        final Rows secondNonEmpty = rowsOf(15, 12, 11, 13);
        mList.setAdapter(secondNonEmpty);
        verifyRestored();

        selectTwoModels();
        recreate(new Rows());
        mList.setAdapter(null);
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mChanges.mCounts).isEmpty();
        final Rows thirdNonEmpty = rowsOf(15, 12, 11, 13);
        mList.setAdapter(thirdNonEmpty);
        verifyRestored();
    }

    @Test
    public void adapterReplacementAfterRestoreUpdatesOrClearsWithoutReviving() {
        final Rows initial = new Rows();
        recreate(initial);
        initial.insert(15, 12, 11, 13);
        verifyRestored();

        final Rows partial = rowsOf(15, 20);
        mList.setAdapter(partial);
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(15);
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mChanges.mCounts).containsExactly(1);
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED, "listener:1");

        final Rows empty = new Rows();
        mList.setAdapter(empty);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mChanges.mCounts).containsExactly(1, 0);
        empty.insert(15, 11);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();

        selectTwoModels();
        final Rows populated = new Rows();
        recreate(populated);
        populated.insert(15, 12, 11, 13);
        verifyRestored();
        mList.setAdapter(null);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mChanges.mCounts).containsExactly(0);
        mList.setAdapter(rowsOf(15, 11));
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
    }

    @Test
    public void replacingAwaitingAdapterWithNonStableAdapterThrowsAndPreservesPendingState() {
        final Rows waiting = new Rows();
        recreate(waiting);
        final PlainRows unstable = new PlainRows();
        unstable.mStable = false;
        unstable.mIds.addAll(Arrays.asList(11, 15));

        try {
            mList.setAdapter(unstable);
            fail("Expected IllegalArgumentException for unstable adapter");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessage("Multi-selection requires stable adapter IDs.");
        }

        assertThat(mList.getAdapter()).isSameAs(waiting);
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mChanges.mCounts).isEmpty();
        waiting.insert(15, 12, 11, 13);
        verifyRestored();
    }

    @Test
    public void ordinaryAdapterDuplicateCheckedIdThrowsWithoutCorruptingPendingRestoreState() {
        final PlainRows plain = new PlainRows();
        recreate(plain);
        plain.mIds.addAll(Arrays.asList(11, 12, 11, 15));

        try {
            plain.notifyDataSetChanged();
            fail("Expected IllegalArgumentException for duplicate checked stable ID");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessage(DUPLICATE_ID_ERROR);
        }

        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).isEmpty();

        plain.mIds.clear();
        plain.mIds.addAll(Arrays.asList(15, 12, 11, 13));
        plain.notifyDataSetChanged();
        verifyRestored();
    }

    @Test
    public void fullRefreshRelocatingCheckedRowRejectsDuplicateOfAlreadyMatchedCheckedId() {
        final PlainRows plain = new PlainRows();
        recreate(plain);
        plain.mIds.addAll(Arrays.asList(11, 12, 15, 13));
        plain.notifyDataSetChanged();
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.isItemChecked(2)).isTrue();

        plain.mIds.clear();
        plain.mIds.addAll(Arrays.asList(11, 12, 13, 15, 11));
        try {
            plain.notifyDataSetChanged();
            fail("Expected IllegalArgumentException when already-matched checked ID repeats");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessage(DUPLICATE_ID_ERROR);
        }

        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).isEmpty();

        plain.mIds.remove(4);
        plain.notifyDataSetChanged();
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.isItemChecked(3)).isTrue();
        assertThat(mList.getChildAt(0).isActivated()).isTrue();
        assertThat(mList.getChildAt(3).isActivated()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();
    }

    @Test
    public void incrementalAdapterDuplicateCheckedIdThrowsWithoutCorruptingPendingRestoreState() {
        final Rows rows = new Rows();
        recreate(rows);

        try {
            rows.insert(11, 12, 11, 15);
            fail("Expected IllegalArgumentException for duplicate checked stable ID");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessage(DUPLICATE_ID_ERROR);
        }

        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).isEmpty();

        rows.mIds.clear();
        rows.mIds.addAll(Arrays.asList(15, 12, 11, 13));
        rows.notifyDataSetChanged();
        verifyRestored();
    }

    @Test
    public void asyncListAdapterDuplicateIdThrowsOnMainWithoutCorruptingPublishedSnapshot() {
        final Snapshots rows = new Snapshots(new Immediate());
        recreate(rows);
        rows.submitList(Arrays.asList(11, 12, 11, 15));
        try {
            shadowOf(Looper.getMainLooper()).idle();
            fail("Expected IllegalArgumentException for duplicate ID in AsyncListAdapter");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessage(ASYNC_DUPLICATE_PREFIX + 11);
        }

        assertThat(rows.getCount()).isZero();
        assertThat(rows.positionForStableId(11L)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mChanges.mCounts).isEmpty();

        rows.submitList(Arrays.asList(15, 12, 11, 13));
        shadowOf(Looper.getMainLooper()).idle();
        verifyRestored();

        rows.submitList(Arrays.asList(15, 15, 11));
        try {
            shadowOf(Looper.getMainLooper()).idle();
            fail(
                    "Expected IllegalArgumentException for duplicate ID on non-empty"
                            + " AsyncListAdapter");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessage(ASYNC_DUPLICATE_PREFIX + 15);
        }

        assertThat(rows.getCount()).isEqualTo(4);
        assertThat(rows.positionForStableId(15L)).isZero();
        assertThat(rows.positionForStableId(11L)).isEqualTo(2);
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
    }

    @Test
    public void supersededDuplicateAsyncSubmissionDoesNotThrow() {
        final QueuedExecutor worker = new QueuedExecutor();
        final Snapshots rows = new Snapshots(worker);
        recreate(rows);

        rows.submitList(Arrays.asList(11, 11, 15));
        worker.runNext();
        rows.submitList(Arrays.asList(15, 12, 11, 13));
        shadowOf(Looper.getMainLooper()).idle();
        worker.runNext();
        shadowOf(Looper.getMainLooper()).idle();

        verifyRestored();
    }

    @Test
    public void malformedRestoredStateWithDuplicateIdsDeduplicatesInFirstOccurrenceOrder() {
        final SparseArray<Parcelable> state = saveState();
        final int viewId = mList.getId();
        final CheckedItemsState original = (CheckedItemsState) state.get(viewId);
        final CheckedItemsState duplicate =
                parcelRawFlatState(original.getSuperState(), new long[] {11L, 11L, 15L, 11L});
        state.put(viewId, duplicate);

        final Rows rows = new Rows();
        restoreStateOntoNewList(rows, state);
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);

        rows.insert(15, 12, 11, 13);
        verifyRestored();
    }

    private static CheckedItemsState parcelRawFlatState(
            final Parcelable superState, final long[] rawIds) {
        final Parcel parcel = Parcel.obtain();
        try {
            CheckedItemsState.writeSuperState(parcel, superState, 0);
            parcel.writeLongArray(rawIds);
            parcel.setDataPosition(0);
            return CheckedItemsState.CREATOR.createFromParcel(
                    parcel, CheckedItemsState.class.getClassLoader());
        } finally {
            parcel.recycle();
        }
    }
}
