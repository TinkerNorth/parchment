// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Bundle;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {24, 36})
public final class CheckedItemsRestoreTest extends CheckedItemsRestoreTestSupport {

    @Test
    public void firstInsertionReconcilesByIdOnceAndLaterRemovalsDropCheckedAndKeepUnchecked() {
        final Rows rows = new Rows();
        recreate(rows);
        rows.insert(15, 12, 11, 13);
        verifyRestored();

        rows.mIds.remove(1);
        rows.notifyItemRangeRemoved(1, 1);
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.isItemChecked(1)).isTrue();
        assertThat(mList.isItemChecked(2)).isFalse();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).isEmpty();

        rows.mIds.remove(0);
        rows.notifyItemRangeRemoved(0, 1);
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(11);
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.isItemChecked(1)).isFalse();
        assertThat(mList.getChildAt(0).isActivated()).isTrue();
        assertThat(mList.getChildAt(1).isActivated()).isFalse();
        assertThat(mChanges.mCounts).containsExactly(1);
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED, "listener:1");
        verifyHostSelectionMode(AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE);
        verifyMultiSelectRowAccessibility(0, true, true);
        verifyMultiSelectRowAccessibility(1, false, true);
    }

    @Test
    public void
            reorderAfterRestorationViaIncrementalMovePreservesOrderHighlightsAndAccessibility() {
        final Rows rows = new Rows();
        recreate(rows);
        rows.insert(15, 12, 11, 13);
        verifyRestored();

        final Integer moved = rows.mIds.remove(2);
        rows.mIds.add(0, moved);
        rows.notifyItemRangeMoved(2, 0, 1);
        layout();

        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.isItemChecked(1)).isTrue();
        assertThat(mList.isItemChecked(2)).isFalse();
        assertThat(mList.isItemChecked(3)).isFalse();
        assertThat(mList.getChildAt(0).isActivated()).isTrue();
        assertThat(mList.getChildAt(1).isActivated()).isTrue();
        assertThat(mList.getChildAt(2).isActivated()).isFalse();
        assertThat(mList.getChildAt(3).isActivated()).isFalse();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).isEmpty();
        verifyHostSelectionMode(AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE);
        verifyMultiSelectRowAccessibility(0, true, true);
        verifyMultiSelectRowAccessibility(1, true, true);
        verifyMultiSelectRowAccessibility(2, false, true);
        verifyMultiSelectRowAccessibility(3, false, true);
    }

    @Test
    public void
            reorderAfterRestorationViaAsyncSubmitListPreservesOrderHighlightsAndAccessibility() {
        final Snapshots rows = new Snapshots(new Immediate());
        recreate(rows);
        rows.submitList(Arrays.asList(15, 12, 11, 13));
        shadowOf(Looper.getMainLooper()).idle();
        verifyRestored();

        rows.submitList(Arrays.asList(13, 11, 12, 15));
        shadowOf(Looper.getMainLooper()).idle();
        layout();

        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mList.isItemChecked(0)).isFalse();
        assertThat(mList.isItemChecked(1)).isTrue();
        assertThat(mList.isItemChecked(2)).isFalse();
        assertThat(mList.isItemChecked(3)).isTrue();
        assertThat(mList.getChildAt(0).isActivated()).isFalse();
        assertThat(mList.getChildAt(1).isActivated()).isTrue();
        assertThat(mList.getChildAt(2).isActivated()).isFalse();
        assertThat(mList.getChildAt(3).isActivated()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).isEmpty();
        verifyHostSelectionMode(AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE);
        verifyMultiSelectRowAccessibility(0, false, true);
        verifyMultiSelectRowAccessibility(1, true, true);
        verifyMultiSelectRowAccessibility(2, false, true);
        verifyMultiSelectRowAccessibility(3, true, true);
    }

    @Test
    public void ordinaryBaseAdapterRestoresCheckedIdsThroughNotifyDataSetChanged() {
        final PlainRows rows = new PlainRows();
        recreate(rows);
        rows.mIds.addAll(Arrays.asList(15, 12, 11, 13));
        rows.notifyDataSetChanged();
        verifyRestored();

        rows.mIds.remove(0);
        rows.notifyDataSetChanged();
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(11);
        assertThat(mList.isItemChecked(1)).isTrue();
        assertThat(mList.getChildAt(1).isActivated()).isTrue();
        assertThat(mChanges.mCounts).containsExactly(1);
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED, "listener:1");
    }

    @Test
    public void indexedLookupRestoresAndHandlesGranularUpdatesWithoutScanningLargeDataset() {
        final IndexedRows rows = new IndexedRows();
        recreate(rows);
        final List<Integer> large = buildLargeIds();
        rows.resetCounts();
        rows.insertAll(large);
        layout();

        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mList.isItemChecked(FIRST_CHECKED_INDEX)).isTrue();
        assertThat(mList.isItemChecked(SECOND_CHECKED_INDEX)).isTrue();
        assertThat(rows.lookupCountFor(11L)).isEqualTo(1);
        assertThat(rows.lookupCountFor(15L)).isEqualTo(1);
        assertThat(rows.mGetItemIdCalls).isLessThan(MAX_INDEXED_RESTORE_ID_CALLS);
        assertThat(mChanges.mCounts).isEmpty();

        rows.resetCounts();
        rows.insertAt(0, LARGE_BASE_ID + LARGE_COUNT);
        assertThat(rows.mLookupCalls).isZero();
        assertThat(rows.mGetItemIdCalls).isLessThan(MAX_GRANULAR_ID_CALLS);
        assertThat(mList.isItemChecked(FIRST_CHECKED_INDEX + 1)).isTrue();
        assertThat(mList.isItemChecked(SECOND_CHECKED_INDEX + 1)).isTrue();

        rows.resetCounts();
        rows.move(SECOND_CHECKED_INDEX + 1, 5_000);
        assertThat(rows.mLookupCalls).isZero();
        assertThat(rows.mGetItemIdCalls).isLessThan(MAX_GRANULAR_ID_CALLS);
        assertThat(mList.isItemChecked(5_000)).isTrue();

        rows.resetCounts();
        rows.removeAt(0);
        assertThat(rows.mLookupCalls).isZero();
        assertThat(rows.mGetItemIdCalls).isLessThan(MAX_GRANULAR_ID_CALLS);
        assertThat(mChanges.mCounts).isEmpty();

        rows.resetCounts();
        rows.removeAt(FIRST_CHECKED_INDEX + 1);
        assertThat(rows.mLookupCalls).isZero();
        assertThat(rows.mGetItemIdCalls).isLessThan(MAX_GRANULAR_ID_CALLS);
        assertThat(mList.getCheckedItemIds()).containsExactly(15);
        assertThat(mChanges.mCounts).containsExactly(1);
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED, "listener:1");
    }

    @Test
    public void asyncListAdapterRestoresLargeDatasetThroughIndexWithoutLinearMainThreadScan() {
        final QueuedExecutor worker = new QueuedExecutor();
        final Snapshots rows = new Snapshots(worker);
        recreate(rows);
        final List<Integer> large = buildLargeIds();
        rows.submitList(large);
        worker.runNext();
        rows.mStableIdCalls = 0;
        shadowOf(Looper.getMainLooper()).idle();
        layout();

        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mList.isItemChecked(FIRST_CHECKED_INDEX)).isTrue();
        assertThat(mList.isItemChecked(SECOND_CHECKED_INDEX)).isTrue();
        assertThat(rows.mStableIdCalls).isLessThan(MAX_INDEXED_RESTORE_ID_CALLS);
        assertThat(mChanges.mCounts).isEmpty();
    }

    @Test
    public void ordinaryIncrementalAdapterHandlesGranularUpdatesOnLargeDatasetWithoutScanning() {
        final Rows rows = new Rows();
        recreate(rows);
        final List<Integer> large = buildLargeIds();
        rows.mIds.addAll(large);
        rows.notifyItemRangeInserted(0, large.size());
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);

        rows.mGetItemIdCalls = 0;
        rows.mIds.add(0, LARGE_BASE_ID + LARGE_COUNT);
        rows.notifyItemRangeInserted(0, 1);
        assertThat(rows.mGetItemIdCalls).isLessThan(MAX_GRANULAR_ID_CALLS);

        rows.mGetItemIdCalls = 0;
        final Integer moved = rows.mIds.remove(SECOND_CHECKED_INDEX + 1);
        rows.mIds.add(5_000, moved);
        rows.notifyItemRangeMoved(SECOND_CHECKED_INDEX + 1, 5_000, 1);
        assertThat(rows.mGetItemIdCalls).isLessThan(MAX_GRANULAR_ID_CALLS);

        rows.mGetItemIdCalls = 0;
        rows.mIds.remove(0);
        rows.notifyItemRangeRemoved(0, 1);
        assertThat(rows.mGetItemIdCalls).isLessThan(MAX_GRANULAR_ID_CALLS);
        assertThat(mChanges.mCounts).isEmpty();

        rows.mGetItemIdCalls = 0;
        rows.mIds.remove(FIRST_CHECKED_INDEX + 1);
        rows.notifyItemRangeRemoved(FIRST_CHECKED_INDEX + 1, 1);
        assertThat(rows.mGetItemIdCalls).isLessThan(MAX_GRANULAR_ID_CALLS);
        assertThat(mList.getCheckedItemIds()).containsExactly(15);
        assertThat(mChanges.mCounts).containsExactly(1);
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED, "listener:1");
    }

    @Test
    public void realActivityRecreationWithBackgroundExecutorRestoresAsyncSnapshot()
            throws InterruptedException {
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        AsyncHostActivity.sWorker = worker;
        try {
            final ActivityController<AsyncHostActivity> first =
                    Robolectric.buildActivity(AsyncHostActivity.class).setup();
            final AsyncHostActivity initial = first.get();
            initial.mAdapter.submitList(Arrays.asList(10, 11, 12, 13, 14, 15, 16, 17));
            awaitWorker(worker);
            shadowOf(Looper.getMainLooper()).idle();
            layoutView(initial.mListView);
            initial.mListView.setMultiSelectEnabled(true);
            initial.mListView.setItemChecked(1, true);
            initial.mListView.setItemChecked(5, true);

            final Bundle saved = new Bundle();
            first.saveInstanceState(saved);
            final Bundle unparceled = roundTripBundle(saved);
            first.pause().stop().destroy();

            final ActivityController<AsyncHostActivity> second =
                    Robolectric.buildActivity(AsyncHostActivity.class)
                            .create(unparceled)
                            .start()
                            .restoreInstanceState(unparceled)
                            .resume()
                            .visible();
            final AsyncHostActivity recreated = second.get();
            layoutView(recreated.mListView);
            assertThat(recreated.mAdapter.getCount()).isZero();
            assertThat(recreated.mListView.isMultiSelectEnabled()).isTrue();
            assertThat(recreated.mListView.getCheckedItemIds()).containsExactly(11, 15);
            assertThat(recreated.mListener.mCounts).isEmpty();

            recreated.mAdapter.submitList(Arrays.asList(15, 12, 11, 13));
            awaitWorker(worker);
            shadowOf(Looper.getMainLooper()).idle();
            layoutView(recreated.mListView);

            assertThat(recreated.mListView.getCheckedItemIds()).containsExactly(11, 15);
            assertThat(recreated.mListView.isItemChecked(0)).isTrue();
            assertThat(recreated.mListView.isItemChecked(1)).isFalse();
            assertThat(recreated.mListView.isItemChecked(2)).isTrue();
            assertThat(recreated.mListView.getChildAt(0).isActivated()).isTrue();
            assertThat(recreated.mListView.getChildAt(1).isActivated()).isFalse();
            assertThat(recreated.mListView.getChildAt(2).isActivated()).isTrue();
            assertThat(recreated.mListener.mCounts).isEmpty();
            assertThat(recreated.mEvents).isEmpty();

            mList = recreated.mListView;
            verifyHostSelectionMode(AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE);
            verifyMultiSelectRowAccessibility(0, true, true);
            verifyMultiSelectRowAccessibility(1, false, true);
            verifyMultiSelectRowAccessibility(2, true, true);
            second.pause().stop().destroy();
        } finally {
            AsyncHostActivity.sWorker = null;
            worker.shutdownNow();
            worker.awaitTermination(WORKER_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    @Test
    public void selectingWhole150kCatalogueFitsBudgetAndPreservesExactIdsAcrossInsertion() {
        final Rows rows = selectAllRows(CATALOG_COUNT, 1);
        final long[] expected = mList.getCheckedItemIds();
        final SparseArray<Parcelable> state = saveStateWithinBudget();

        rows.mIds.add(0, PREPENDED_UNRELATED_ID);
        rows.mIds.add(MID_LIST_INSERT_POSITION, MID_LIST_UNRELATED_ID);
        restoreStateOntoNewList(rows, state);
        layout();

        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).isEqualTo(expected);
        assertThat(mList.isItemChecked(0)).isFalse();
        assertThat(mList.isItemChecked(1)).isTrue();
        assertThat(mList.isItemChecked(MID_LIST_INSERT_POSITION - 1)).isTrue();
        assertThat(mList.isItemChecked(MID_LIST_INSERT_POSITION)).isFalse();
        assertThat(mList.isItemChecked(MID_LIST_INSERT_POSITION + 1)).isTrue();
        assertThat(mList.isItemChecked(CATALOG_COUNT + 1)).isTrue();
        assertThat(mChanges.mCounts).isEmpty();
    }

    @Test
    public void consecutiveKeysFitTheHierarchyInAscendingOrderButNeedAppRestoreWhenShuffled() {
        final int count = 100_000;
        final List<Integer> ids = new ArrayList<>(count);
        for (int id = 1; id <= count; id++) ids.add(id);
        assertOrderedHierarchy(ids, false);
        Collections.shuffle(ids, new Random(1));
        assertOrderedHierarchy(ids, true);
    }

    @Test
    public void denseSelectionWithHolesPreservesExact149995IdsWithinBudget() {
        final IndexedRows rows = selectAllIndexedRows(CATALOG_COUNT, 1);
        for (final int hole : HOLE_POSITIONS) {
            mList.setItemChecked(hole, false);
        }
        final long[] expected = mList.getCheckedItemIds();
        assertThat(expected).hasSize(CATALOG_COUNT - HOLE_POSITIONS.length);
        final SparseArray<Parcelable> state = saveStateWithinBudget();

        restoreStateOntoNewList(rows, state);
        layout();

        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).isEqualTo(expected);
        for (final int hole : HOLE_POSITIONS) {
            assertThat(mList.isItemChecked(hole)).isFalse();
        }
        assertThat(mList.isItemChecked(2)).isTrue();
        assertThat(mList.getChildAt(0).isActivated()).isFalse();
        assertThat(mList.getChildAt(1).isActivated()).isFalse();
        assertThat(mList.getChildAt(2).isActivated()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();
    }

    @Test
    public void sparse150kOverflowPreservesLayoutPrimarySelectionAccessibilityAndAppRestore() {
        final IndexedRows rows = selectAllIndexedRows(CATALOG_COUNT, SPARSE_STEP);
        mList.scrollByPixels(ROW * 2 + SCROLL_OFFSET_EXTRA_PX);
        layout();
        mList.setSelection(PRIMARY_SELECTION_POSITION);
        layout();
        final int expectedFirstVisible = mList.getFirstVisiblePosition();
        final int expectedChildTop = mList.getChildAt(0).getTop();
        final int expectedPrimaryPosition = mList.getSelectedItemPosition();
        final long expectedPrimaryId = mList.getSelectedItemId();
        assertThat(expectedFirstVisible).isGreaterThan(0);
        assertThat(expectedChildTop).isNotZero();
        assertThat(expectedPrimaryPosition).isEqualTo(PRIMARY_SELECTION_POSITION);

        final long[] selected = mList.getCheckedItemIds();
        final SparseArray<Parcelable> state = saveStateWithinBudget();
        assertThat(mList.getCheckedItemIds()).isEqualTo(selected);

        restoreStateOntoNewList(rows, state);
        layout();

        assertThat(mList.getFirstVisiblePosition()).isEqualTo(expectedFirstVisible);
        assertThat(mList.getChildAt(0).getTop()).isEqualTo(expectedChildTop);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(expectedPrimaryPosition);
        assertThat(mList.getSelectedItemId()).isEqualTo(expectedPrimaryId);
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();

        verifyHostSelectionMode(AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE);
        verifyMultiSelectRowAccessibility(0, false, true);

        final SparseArray<Parcelable> repeatedOverflowState = saveStateWithinBudget();
        restoreStateOntoNewList(rows, repeatedOverflowState);
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();

        mTimeline.clear();
        mChanges.reset();
        rows.resetCounts();
        mList.restoreCheckedItemIds(selected);

        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).isEqualTo(selected);
        assertThat(mList.getChildAt(0).isActivated()).isTrue();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).containsExactly(EVENT_WINDOW_CONTENT_CHANGED);
        assertThat(rows.mLookupCalls).isEqualTo(CATALOG_COUNT);
        verifyHostSelectionMode(AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE);
        verifyMultiSelectRowAccessibility(0, true, true);
    }

    private void assertOrderedHierarchy(final List<Integer> ids, final boolean external) {
        final int count = ids.size();
        final long[] ordered = new long[count];
        for (int index = 0; index < count; index++) ordered[index] = ids.get(index);
        mRoot.removeView(mList);
        attach(new ArithmeticCatalog(count, 1));
        mList.restoreCheckedItemIds(ordered);
        assertThat(mList.getCheckedItemIds()).isEqualTo(ordered);
        for (int recreation = 0; recreation < 2; recreation++) {
            final SparseArray<Parcelable> saved = new SparseArray<>();
            mRoot.saveHierarchyState(saved);
            assertThat(saved.size()).isEqualTo(1);
            final SparseArray<Parcelable> state =
                    roundTripHierarchyWithinBudget(saved, MAX_VIEW_STATE_BYTES);
            restoreStateOntoNewList(new ArithmeticCatalog(count, 1), state);
            layout();
            assertThat(mList.isCheckedItemRestoreRequired()).isEqualTo(external);
            assertThat(mChanges.mCounts).isEmpty();
            if (external) {
                assertThat(mList.getCheckedItemIds()).isEmpty();
                assertThat(mList.getChildAt(0).isActivated()).isFalse();
                mList.restoreCheckedItemIds(ordered);
            }
            assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
            assertThat(mList.getCheckedItemIds()).isEqualTo(ordered);
            assertThat(mList.getChildAt(0).isActivated()).isTrue();
            assertThat(mList.isItemChecked(count - 1)).isTrue();
            assertThat(mChanges.mCounts).isEmpty();
        }
    }

    private IndexedRows selectAllIndexedRows(final int count, final int step) {
        mList.clearChoices();
        final IndexedRows rows = new IndexedRows();
        final List<Integer> items = new ArrayList<>(count);
        for (int pos = 0; pos < count; pos++) {
            items.add(1 + pos * step);
        }
        rows.insertAll(items);
        mList.setAdapter(rows);
        layout();
        selectAllOn(mList);
        assertThat(mList.getCheckedItemIds()).hasSize(count);
        return rows;
    }

    private static Bundle roundTripBundle(final Bundle source) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(source);
            parcel.setDataPosition(0);
            final Bundle restored = parcel.readBundle(CheckedItemsState.class.getClassLoader());
            assertThat(restored).isNotNull();
            return restored;
        } finally {
            parcel.recycle();
        }
    }

    private static void awaitWorker(final ExecutorService worker) throws InterruptedException {
        final CountDownLatch done = new CountDownLatch(1);
        worker.execute(new SignalLatch(done));
        assertThat(done.await(WORKER_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
    }

    private static final class SignalLatch implements Runnable {
        private final CountDownLatch mLatch;

        private SignalLatch(final CountDownLatch latch) {
            mLatch = latch;
        }

        @Override
        public void run() {
            mLatch.countDown();
        }
    }

    public static final class AsyncHostActivity extends Activity {
        private static Executor sWorker;
        private ListView<BaseAdapter> mListView;
        private Snapshots mAdapter;
        private final List<String> mEvents = new ArrayList<>();
        private final Changes mListener = new Changes(mEvents);
        private final ContentEvents mAccessibility = new ContentEvents(mEvents);

        @Override
        protected void onCreate(final Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            final FrameLayout container = new FrameLayout(this);
            setContentView(container);
            final View inflated = View.inflate(this, R.layout.surface_vertical_list_view, null);
            mListView = inflated.findViewById(R.id.surface_vertical_list_view);
            mAdapter = new Snapshots(sWorker);
            mListView.setAdapter(mAdapter);
            mListView.setAccessibilityDelegate(mAccessibility);
            mListView.setOnCheckedItemsChangedListener(mListener);
            container.addView(mListView, new FrameLayout.LayoutParams(SIDE, SIDE));
        }
    }
}
