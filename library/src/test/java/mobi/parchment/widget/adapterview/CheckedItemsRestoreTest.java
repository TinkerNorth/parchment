// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {24, 36})
public final class CheckedItemsRestoreTest {
    private static final int SIDE = 300;
    private static final int ROW = 64;
    private static final int LARGE_COUNT = 10_000;
    private static final int CATALOG_COUNT = 150_000;
    private static final int SPARSE_STEP = 37;
    private static final int DIRECT_LIMIT = 1_024;
    private static final int OVER_DIRECT_LIMIT = 1_025;
    private static final int MAX_VIEW_STATE_BYTES = 10 * 1_024;
    private static final int MAX_ACTIVITY_STATE_BYTES = 16 * 1_024;
    private static final int PREPENDED_UNRELATED_ID = 900_000;
    private static final int MID_LIST_UNRELATED_ID = 900_001;
    private static final int MID_LIST_INSERT_POSITION = 75_000;
    private static final int SCROLL_OFFSET_EXTRA_PX = 17;
    private static final int PRIMARY_SELECTION_POSITION = 5;
    private static final int SECOND_LIST_VIEW_ID = 0x7f09_1234;
    private static final int[] HOLE_POSITIONS = {0, 1, 50_000, 100_000, 149_999};
    private static final long KEY_EVENT_DOWN_TIME = 1L;
    private static final long KEY_EVENT_TIME = 2L;
    private static final int FIRST_CHECKED_INDEX = 8_500;
    private static final int SECOND_CHECKED_INDEX = 9_500;
    private static final int LARGE_BASE_ID = 100_000;
    private static final int MAX_GRANULAR_ID_CALLS = 16;
    private static final int MAX_INDEXED_RESTORE_ID_CALLS = 64;
    private static final long WORKER_TIMEOUT_SECONDS = 5L;
    private static final String EVENT_WINDOW_CONTENT_CHANGED = "window_content_changed";
    private static final String EVENT_LISTENER_PREFIX = "listener:";
    private static final String STABLE_ID_ERROR = "Multi-selection requires stable adapter IDs.";
    private static final String CHECKED_IDS_REQUIRED_ERROR = "Checked IDs must be supplied.";
    private static final String DUPLICATE_ID_ERROR =
            "Multi-selection requires unique stable adapter IDs.";
    private static final String ASYNC_DUPLICATE_PREFIX =
            "AsyncListAdapter requires unique stable IDs. Duplicate ID: ";

    private final List<String> mTimeline = new ArrayList<>();
    private final Changes mChanges = new Changes(mTimeline);
    private final ContentEvents mAccessibilityEvents = new ContentEvents(mTimeline);
    private FrameLayout mRoot;
    private ListView<BaseAdapter> mList;

    @Before
    public void selectTwoModels() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mRoot = new FrameLayout(activity);
        activity.setContentView(mRoot);
        final Rows rows = new Rows();
        rows.mIds.addAll(Arrays.asList(10, 11, 12, 13, 14, 15, 16, 17));
        attach(rows);
        mList.setMultiSelectEnabled(true);
        mList.setItemChecked(1, true);
        mList.setItemChecked(5, true);
    }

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

    @Test
    public void checkedIdsAndASignedLayoutOffsetSurviveTheSameParcel() {
        final StableLayoutManagerState layout =
                new StableLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE,
                        -36,
                        17,
                        new UpdateTarget(17, 198L),
                        null,
                        null,
                        View.NO_ID);
        final CheckedItemsState result =
                roundTripState(new CheckedItemsState(layout, checkedIdsOf(1_001L, 5_017L)));
        assertThat(result.ids()).containsExactly(1_001L, 5_017L);
        final StableLayoutManagerState restored = (StableLayoutManagerState) result.getSuperState();
        assertThat(restored.getOffset()).isEqualTo(-36);
        assertThat(restored.anchor().getId()).isEqualTo(198L);
    }

    @Test
    public void checkedItemsStateNormalizesNullIdsToExternalAndSupportsCreatorMethods() {
        final CheckedItemsState fromNull =
                new CheckedItemsState(View.BaseSavedState.EMPTY_STATE, null);
        assertThat(fromNull.ids()).isNull();

        final StableLayoutManagerState layoutState =
                new StableLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE,
                        12,
                        2,
                        new UpdateTarget(2, 12L),
                        null,
                        null,
                        View.NO_ID);
        final CheckedItemsState original =
                new CheckedItemsState(layoutState, checkedIdsOf(11L, 15L));

        final Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);

            parcel.setDataPosition(0);
            final CheckedItemsState explicitLoader =
                    CheckedItemsState.CREATOR.createFromParcel(
                            parcel, CheckedItemsState.class.getClassLoader());
            assertThat(explicitLoader.ids()).containsExactly(11L, 15L);
            assertThat(explicitLoader.getSuperState()).isInstanceOf(StableLayoutManagerState.class);

            parcel.setDataPosition(0);
            final CheckedItemsState nullLoader =
                    CheckedItemsState.CREATOR.createFromParcel(parcel, null);
            assertThat(nullLoader.ids()).containsExactly(11L, 15L);
            assertThat(nullLoader.getSuperState()).isInstanceOf(StableLayoutManagerState.class);

            parcel.setDataPosition(0);
            final CheckedItemsState singleArg = CheckedItemsState.CREATOR.createFromParcel(parcel);
            assertThat(singleArg.ids()).containsExactly(11L, 15L);
            assertThat(singleArg.getSuperState()).isInstanceOf(StableLayoutManagerState.class);
        } finally {
            parcel.recycle();
        }

        final Parcel externalParcel = Parcel.obtain();
        try {
            CheckedItemsState.writeSuperState(externalParcel, layoutState, 0);
            externalParcel.writeLongArray(null);
            externalParcel.writeLongArray(null);
            externalParcel.setDataPosition(0);
            final CheckedItemsState restoredExternal =
                    CheckedItemsState.CREATOR.createFromParcel(
                            externalParcel, CheckedItemsState.class.getClassLoader());
            assertThat(restoredExternal.ids()).isNull();
        } finally {
            externalParcel.recycle();
        }

        final CheckedItemsState[] array = CheckedItemsState.CREATOR.newArray(3);
        assertThat(array).hasSize(3).containsOnlyNulls();
    }

    @Test
    public void legacyParcelPathReadsStableLayoutStateWithExplicitAndNullClassLoader() {
        final StableLayoutManagerState layoutState =
                new StableLayoutManagerState(
                        View.BaseSavedState.EMPTY_STATE,
                        18,
                        3,
                        new UpdateTarget(3, 13L),
                        new UpdateTarget(1, 11L),
                        null,
                        View.NO_ID);
        final Parcel parcel = Parcel.obtain();
        try {
            CheckedItemsState.writeSuperState(parcel, layoutState, 0);
            parcel.writeLongArray(new long[] {11L, 15L});

            parcel.setDataPosition(0);
            final CheckedItemsState explicit =
                    CheckedItemsState.readFromParcel(
                            parcel, CheckedItemsState.class.getClassLoader());
            assertLegacyStableState(explicit);

            parcel.setDataPosition(0);
            final CheckedItemsState fallbackLoader = CheckedItemsState.readFromParcel(parcel, null);
            assertLegacyStableState(fallbackLoader);

            final SparseArray<Parcelable> state = new SparseArray<>();
            state.put(mList.getId(), fallbackLoader);
            final Rows rows = new Rows();
            restoreStateOntoNewList(rows, state);
            assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
            rows.insert(15, 12, 11, 13);
            verifyRestored();
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void legacyParcelPathHandlesEmptySuperStateEmptyIdsAndExternalIds() {
        final CheckedItemsState constructedNull = new CheckedItemsState(null, null);
        assertThat(constructedNull.ids()).isNull();

        final Parcel nullSuperEmptyIds = Parcel.obtain();
        try {
            CheckedItemsState.writeSuperState(nullSuperEmptyIds, null, 0);
            nullSuperEmptyIds.writeLongArray(new long[0]);
            nullSuperEmptyIds.setDataPosition(0);
            final CheckedItemsState restored =
                    CheckedItemsState.readFromParcel(
                            nullSuperEmptyIds, CheckedItemsState.class.getClassLoader());
            assertThat(restored.getSuperState()).isSameAs(View.BaseSavedState.EMPTY_STATE);
            assertThat(restored.ids()).isNotNull().isEmpty();
        } finally {
            nullSuperEmptyIds.recycle();
        }

        final Parcel emptySuperExternalIds = Parcel.obtain();
        try {
            CheckedItemsState.writeSuperState(
                    emptySuperExternalIds, View.BaseSavedState.EMPTY_STATE, 0);
            emptySuperExternalIds.writeLongArray(null);
            emptySuperExternalIds.writeLongArray(null);
            emptySuperExternalIds.setDataPosition(0);
            final CheckedItemsState restored =
                    CheckedItemsState.readFromParcel(emptySuperExternalIds, null);
            assertThat(restored.getSuperState()).isSameAs(View.BaseSavedState.EMPTY_STATE);
            assertThat(restored.ids()).isNull();
        } finally {
            emptySuperExternalIds.recycle();
        }
    }

    @Test
    public void restoringCheckedItemsStateWithEmptyOrNullSuperStateRestoresChecksCleanly() {
        final CheckedItemsState emptySuperWithIds =
                roundTripState(
                        new CheckedItemsState(
                                View.BaseSavedState.EMPTY_STATE, checkedIdsOf(11L, 15L)));
        final SparseArray<Parcelable> stateWithIds = new SparseArray<>();
        stateWithIds.put(mList.getId(), emptySuperWithIds);
        final Rows rowsForEmptySuper = new Rows();
        restoreStateOntoNewList(rowsForEmptySuper, stateWithIds);
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        rowsForEmptySuper.insert(15, 12, 11, 13);
        verifyRestored();

        final CheckedItemsState emptySuperNoIds =
                roundTripState(
                        new CheckedItemsState(View.BaseSavedState.EMPTY_STATE, checkedIdsOf()));
        final SparseArray<Parcelable> stateNoIds = new SparseArray<>();
        stateNoIds.put(mList.getId(), emptySuperNoIds);
        final Rows rowsForEmptyNoIds = new Rows();
        restoreStateOntoNewList(rowsForEmptyNoIds, stateNoIds);
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        rowsForEmptyNoIds.insert(15, 11);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();

        final Parcel legacyNullSuper = Parcel.obtain();
        final CheckedItemsState legacyWithIds;
        try {
            CheckedItemsState.writeSuperState(legacyNullSuper, null, 0);
            legacyNullSuper.writeLongArray(new long[] {11L, 15L});
            legacyNullSuper.setDataPosition(0);
            legacyWithIds =
                    CheckedItemsState.readFromParcel(
                            legacyNullSuper, CheckedItemsState.class.getClassLoader());
        } finally {
            legacyNullSuper.recycle();
        }
        final SparseArray<Parcelable> legacyState = new SparseArray<>();
        legacyState.put(mList.getId(), legacyWithIds);
        final Rows rowsForLegacyNull = new Rows();
        restoreStateOntoNewList(rowsForLegacyNull, legacyState);
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        rowsForLegacyNull.insert(15, 12, 11, 13);
        verifyRestored();

        final CheckedItemsState constructedNullEmpty = new CheckedItemsState(null, checkedIdsOf());
        final SparseArray<Parcelable> nullEmptyState = new SparseArray<>();
        nullEmptyState.put(mList.getId(), constructedNullEmpty);
        final Rows rowsForNullEmpty = new Rows();
        restoreStateOntoNewList(rowsForNullEmpty, nullEmptyState);
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        rowsForNullEmpty.insert(15, 11);
        layout();
        assertThat(mList.getCheckedItemIds()).isEmpty();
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

    @Test
    public void multipleViewsInOneActivityShareSingleSparseArrayAndBundleWithinBudget() {
        final TwoListHostActivity.Config denseAndSparse =
                new TwoListHostActivity.Config(CATALOG_COUNT, 1, CATALOG_COUNT, SPARSE_STEP);
        TwoListHostActivity.sConfig = denseAndSparse;
        try {
            final ActivityController<TwoListHostActivity> first =
                    Robolectric.buildActivity(TwoListHostActivity.class).setup();
            final TwoListHostActivity initial = first.get();
            layoutView(initial.mDenseList);
            layoutView(initial.mSparseList);
            initial.mDenseList.setMultiSelectEnabled(true);
            initial.mSparseList.setMultiSelectEnabled(true);
            selectAllOn(initial.mDenseList);
            selectAllOn(initial.mSparseList);
            final long[] expectedDense = initial.mDenseList.getCheckedItemIds();
            final long[] expectedSparse = initial.mSparseList.getCheckedItemIds();
            assertThat(expectedDense).hasSize(CATALOG_COUNT);
            assertThat(expectedSparse).hasSize(CATALOG_COUNT);

            final Bundle savedBundle = new Bundle();
            first.saveInstanceState(savedBundle);
            final Parcel activityParcel = Parcel.obtain();
            final Bundle unparceledBundle;
            try {
                activityParcel.writeBundle(savedBundle);
                assertThat(activityParcel.dataSize()).isLessThan(MAX_ACTIVITY_STATE_BYTES);
                activityParcel.setDataPosition(0);
                unparceledBundle =
                        activityParcel.readBundle(CheckedItemsState.class.getClassLoader());
                assertThat(unparceledBundle).isNotNull();
            } finally {
                activityParcel.recycle();
            }

            final SparseArray<Parcelable> hierarchy = new SparseArray<>();
            initial.mContainer.saveHierarchyState(hierarchy);
            final SparseArray<Parcelable> unparceledHierarchy =
                    roundTripHierarchyWithinBudget(hierarchy, MAX_ACTIVITY_STATE_BYTES);

            first.pause().stop().destroy();

            final ActivityController<TwoListHostActivity> second =
                    Robolectric.buildActivity(TwoListHostActivity.class)
                            .create(unparceledBundle)
                            .start()
                            .restoreInstanceState(unparceledBundle)
                            .resume()
                            .visible();
            final TwoListHostActivity recreated = second.get();
            layoutView(recreated.mDenseList);
            layoutView(recreated.mSparseList);

            assertThat(recreated.mDenseList.isCheckedItemRestoreRequired()).isFalse();
            assertThat(recreated.mDenseList.getCheckedItemIds()).isEqualTo(expectedDense);
            assertThat(recreated.mSparseList.isCheckedItemRestoreRequired()).isTrue();
            assertThat(recreated.mSparseList.getCheckedItemIds()).isEmpty();

            recreated.mSparseList.restoreCheckedItemIds(expectedSparse);
            assertThat(recreated.mSparseList.isCheckedItemRestoreRequired()).isFalse();
            assertThat(recreated.mSparseList.getCheckedItemIds()).isEqualTo(expectedSparse);
            assertThat(recreated.mDenseList.getCheckedItemIds()).isEqualTo(expectedDense);
            second.pause().stop().destroy();

            final ActivityController<TwoListHostActivity> third =
                    Robolectric.buildActivity(TwoListHostActivity.class).setup();
            final TwoListHostActivity fromHierarchy = third.get();
            fromHierarchy.mContainer.restoreHierarchyState(unparceledHierarchy);
            layoutView(fromHierarchy.mDenseList);
            layoutView(fromHierarchy.mSparseList);
            assertThat(fromHierarchy.mDenseList.isCheckedItemRestoreRequired()).isFalse();
            assertThat(fromHierarchy.mDenseList.getCheckedItemIds()).isEqualTo(expectedDense);
            assertThat(fromHierarchy.mSparseList.isCheckedItemRestoreRequired()).isTrue();
            assertThat(fromHierarchy.mSparseList.getCheckedItemIds()).isEmpty();
            third.pause().stop().destroy();
        } finally {
            TwoListHostActivity.sConfig = null;
        }
    }

    @Test
    public void exactBoundary1024Vs1025AndSupersedingByAllUserChoicesAndNoOps() {
        final Rows rows = selectAllRows(DIRECT_LIMIT, SPARSE_STEP);
        final long[] exactFlat = mList.getCheckedItemIds();
        restoreStateOntoNewList(rows, saveStateWithinBudget());
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).isEqualTo(exactFlat);

        rows.insert(PREPENDED_UNRELATED_ID);
        mList.setItemChecked(DIRECT_LIMIT, true);
        assertThat(mList.getCheckedItemIds()).hasSize(OVER_DIRECT_LIMIT);
        final SparseArray<Parcelable> overflowState = saveStateWithinBudget();

        final Rows disabledFirst = rowsWithDisabled(rows.mIds, 0);
        restoreStateOntoNewList(disabledFirst, overflowState);
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();

        mList.setItemChecked(1, false);
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        mList.onClick(mList.getChildAt(0));
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        assertThat(mList.getCheckedItemIds()).isEmpty();

        mList.setItemChecked(1, true);
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).containsExactly(1L + SPARSE_STEP);

        restoreStateOntoNewList(rows, overflowState);
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isTrue();
        mList.onClick(mList.getChildAt(1));
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).containsExactly(1L + SPARSE_STEP);

        restoreStateOntoNewList(rows, overflowState);
        layout();
        mList.setSelection(1);
        assertThat(dispatchKey(KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON)).isTrue();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).containsExactly(1L + SPARSE_STEP);

        restoreStateOntoNewList(rows, overflowState);
        layout();
        assertThat(dispatchKey(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON)).isTrue();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).hasSize(OVER_DIRECT_LIMIT);

        restoreStateOntoNewList(rows, overflowState);
        layout();
        mList.setSelection(0);
        assertThat(dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON)).isTrue();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).containsExactly(1L, 1L + SPARSE_STEP);

        restoreStateOntoNewList(rows, overflowState);
        layout();
        final View row = mList.getChildAt(1);
        assertThat(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SELECT, null))
                .isTrue();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).containsExactly(1L + SPARSE_STEP);

        restoreStateOntoNewList(rows, overflowState);
        layout();
        mList.clearChoices();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).isEmpty();
        restoreStateOntoNewList(rows, saveStateWithinBudget());
        layout();
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        assertThat(mList.getCheckedItemIds()).isEmpty();

        restoreStateOntoNewList(rows, overflowState);
        layout();
        mList.setMultiSelectEnabled(false);
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
        mList.setMultiSelectEnabled(true);
        assertThat(mList.isCheckedItemRestoreRequired()).isFalse();
    }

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

    private static void assertLegacyStableState(final CheckedItemsState state) {
        assertThat(state.ids()).containsExactly(11L, 15L);
        assertThat(state.getSuperState()).isInstanceOf(StableLayoutManagerState.class);
        final StableLayoutManagerState restoredLayout =
                (StableLayoutManagerState) state.getSuperState();
        assertThat(restoredLayout.getOffset()).isEqualTo(18);
        assertThat(restoredLayout.getStartCellPosition()).isEqualTo(3);
        assertThat(restoredLayout.anchor().getId()).isEqualTo(13L);
        assertThat(restoredLayout.selection().getId()).isEqualTo(11L);
    }

    private void verifyRestored() {
        layout();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mList.isItemChecked(0)).isTrue();
        assertThat(mList.isItemChecked(1)).isFalse();
        assertThat(mList.isItemChecked(2)).isTrue();
        assertThat(mList.isItemChecked(3)).isFalse();
        assertThat(mList.getChildAt(0).isActivated()).isTrue();
        assertThat(mList.getChildAt(1).isActivated()).isFalse();
        assertThat(mList.getChildAt(2).isActivated()).isTrue();
        assertThat(mList.getChildAt(3).isActivated()).isFalse();
        assertThat(mChanges.mCounts).isEmpty();
        assertThat(mTimeline).isEmpty();
        verifyHostSelectionMode(AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE);
        verifyMultiSelectRowAccessibility(0, true, true);
        verifyMultiSelectRowAccessibility(1, false, true);
        verifyMultiSelectRowAccessibility(2, true, true);
        verifyMultiSelectRowAccessibility(3, false, true);
    }

    private void verifyHostSelectionMode(final int expectedMode) {
        final AccessibilityNodeInfo hostInfo = mList.createAccessibilityNodeInfo();
        final AccessibilityNodeInfo.CollectionInfo collection = hostInfo.getCollectionInfo();
        assertThat(collection).isNotNull();
        assertThat(collection.getSelectionMode()).isEqualTo(expectedMode);
    }

    private void verifyMultiSelectRowAccessibility(
            final int childIndex, final boolean expectedChecked, final boolean hostEnabled) {
        final View child = mList.getChildAt(childIndex);
        final AccessibilityNodeInfo info = child.createAccessibilityNodeInfo();
        assertThat(info.isCheckable()).isTrue();
        assertCheckedNode(info, expectedChecked);
        assertThat(info.isSelected()).isEqualTo(expectedChecked);
        final AccessibilityNodeInfo.CollectionItemInfo itemInfo = info.getCollectionItemInfo();
        assertThat(itemInfo).isNotNull();
        assertThat(itemInfo.isSelected()).isEqualTo(expectedChecked);
        final List<AccessibilityNodeInfo.AccessibilityAction> actions = info.getActionList();
        if (!hostEnabled) {
            assertThat(actions)
                    .doesNotContain(
                            AccessibilityNodeInfo.AccessibilityAction.ACTION_SELECT,
                            AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_SELECTION);
        } else if (expectedChecked) {
            assertThat(actions)
                    .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_SELECTION)
                    .doesNotContain(AccessibilityNodeInfo.AccessibilityAction.ACTION_SELECT);
        } else {
            assertThat(actions)
                    .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SELECT)
                    .doesNotContain(
                            AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_SELECTION);
        }
    }

    private static void assertCheckedNode(
            final AccessibilityNodeInfo info, final boolean expected) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            final int expectedState =
                    expected
                            ? AccessibilityNodeInfo.CHECKED_STATE_TRUE
                            : AccessibilityNodeInfo.CHECKED_STATE_FALSE;
            assertThat(info.getChecked()).isEqualTo(expectedState);
        } else {
            assertThat(isLegacyChecked(info)).isEqualTo(expected);
        }
    }

    @SuppressWarnings("deprecation") // isChecked is the only checked getter on API 21–35.
    private static boolean isLegacyChecked(final AccessibilityNodeInfo info) {
        return info.isChecked();
    }

    private static CheckedIds checkedIdsOf(final long... ids) {
        final Set<Long> set = new LinkedHashSet<>(ids.length);
        for (final long id : ids) set.add(id);
        return CheckedIds.capture(set);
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

    private Rows selectAllRows(final int count, final int step) {
        mList.clearChoices();
        final Rows rows = new Rows();
        for (int pos = 0; pos < count; pos++) {
            rows.mIds.add(1 + pos * step);
        }
        mList.setAdapter(rows);
        layout();
        selectAllOn(mList);
        assertThat(mList.getCheckedItemIds()).hasSize(count);
        return rows;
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

    private static void selectAllOn(final ListView<BaseAdapter> list) {
        final KeyEvent selectAll =
                new KeyEvent(
                        KEY_EVENT_DOWN_TIME,
                        KEY_EVENT_TIME,
                        KeyEvent.ACTION_DOWN,
                        KeyEvent.KEYCODE_A,
                        0,
                        KeyEvent.META_CTRL_ON);
        assertThat(list.dispatchKeyEvent(selectAll)).isTrue();
    }

    private boolean dispatchKey(final int keyCode, final int modifiers) {
        final KeyEvent event =
                new KeyEvent(
                        KEY_EVENT_DOWN_TIME,
                        KEY_EVENT_TIME,
                        KeyEvent.ACTION_DOWN,
                        keyCode,
                        0,
                        modifiers);
        return mList.dispatchKeyEvent(event);
    }

    private SparseArray<Parcelable> saveStateWithinBudget() {
        final SparseArray<Parcelable> state = new SparseArray<>();
        mList.saveHierarchyState(state);
        final int viewId = mList.getId();
        final CheckedItemsState selection = (CheckedItemsState) state.get(viewId);
        final Parcel parcel = Parcel.obtain();
        try {
            selection.writeToParcel(parcel, 0);
            assertThat(parcel.dataSize()).isLessThan(MAX_VIEW_STATE_BYTES);
            parcel.setDataPosition(0);
            state.put(viewId, CheckedItemsState.CREATOR.createFromParcel(parcel));
        } finally {
            parcel.recycle();
        }
        return state;
    }

    private static SparseArray<Parcelable> roundTripHierarchyWithinBudget(
            final SparseArray<Parcelable> source, final int maxBytes) {
        final Parcel parcel = Parcel.obtain();
        try {
            final int count = source.size();
            parcel.writeInt(count);
            for (int index = 0; index < count; index++) {
                parcel.writeInt(source.keyAt(index));
                final CheckedItemsState item = (CheckedItemsState) source.valueAt(index);
                item.writeToParcel(parcel, 0);
            }
            assertThat(parcel.dataSize()).isLessThan(maxBytes);
            parcel.setDataPosition(0);
            final int restoredCount = parcel.readInt();
            final SparseArray<Parcelable> restored = new SparseArray<>(restoredCount);
            final ClassLoader loader = CheckedItemsState.class.getClassLoader();
            for (int index = 0; index < restoredCount; index++) {
                final int key = parcel.readInt();
                final CheckedItemsState item =
                        CheckedItemsState.CREATOR.createFromParcel(parcel, loader);
                restored.put(key, item);
            }
            return restored;
        } finally {
            parcel.recycle();
        }
    }

    private static Rows rowsWithDisabled(final List<Integer> ids, final int disabledPosition) {
        final Rows rows = new Rows();
        rows.mIds.addAll(ids);
        rows.mDisabledPositions.add(disabledPosition);
        return rows;
    }

    private SparseArray<Parcelable> saveState() {
        final SparseArray<Parcelable> state = new SparseArray<>();
        mList.saveHierarchyState(state);
        final int viewId = mList.getId();
        final CheckedItemsState selection = (CheckedItemsState) state.get(viewId);
        state.put(viewId, roundTripState(selection));
        return state;
    }

    private static CheckedItemsState roundTripState(final CheckedItemsState selection) {
        final Parcel parcel = Parcel.obtain();
        try {
            selection.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return CheckedItemsState.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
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

    private void recreate(final BaseAdapter adapter) {
        final SparseArray<Parcelable> state = saveState();
        restoreStateOntoNewList(adapter, state);
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
    }

    private void restoreStateOntoNewList(
            final BaseAdapter adapter, final SparseArray<Parcelable> state) {
        mRoot.removeView(mList);
        attach(adapter);
        mChanges.reset();
        mTimeline.clear();
        mList.setOnCheckedItemsChangedListener(mChanges);
        mList.restoreHierarchyState(state);
    }

    private void attach(final BaseAdapter adapter) {
        final View view =
                View.inflate(mRoot.getContext(), R.layout.surface_vertical_list_view, null);
        mList = view.findViewById(R.id.surface_vertical_list_view);
        mList.setAdapter(adapter);
        mList.setAccessibilityDelegate(mAccessibilityEvents);
        mRoot.addView(mList, new FrameLayout.LayoutParams(SIDE, SIDE));
        layout();
    }

    private void layout() {
        layoutView(mList);
    }

    private static void layoutView(final View view) {
        final int spec = View.MeasureSpec.makeMeasureSpec(SIDE, View.MeasureSpec.EXACTLY);
        view.measure(spec, spec);
        view.layout(0, 0, SIDE, SIDE);
    }

    private static List<Integer> buildLargeIds() {
        final List<Integer> ids = new ArrayList<>(LARGE_COUNT);
        for (int index = 0; index < LARGE_COUNT; index++) {
            ids.add(LARGE_BASE_ID + index);
        }
        ids.set(FIRST_CHECKED_INDEX, 11);
        ids.set(SECOND_CHECKED_INDEX, 15);
        return ids;
    }

    private static Rows rowsOf(final Integer... ids) {
        final Rows rows = new Rows();
        rows.mIds.addAll(Arrays.asList(ids));
        return rows;
    }

    private static void awaitWorker(final ExecutorService worker) throws InterruptedException {
        final CountDownLatch done = new CountDownLatch(1);
        worker.execute(new SignalLatch(done));
        assertThat(done.await(WORKER_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
    }

    private static View row(final View recycled, final ViewGroup parent) {
        if (recycled != null) return recycled;
        final View view = new View(parent.getContext());
        view.setLayoutParams(new ViewGroup.LayoutParams(ROW, ROW));
        return view;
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

    private static final class ContentEvents extends View.AccessibilityDelegate {
        private final List<String> mTimeline;

        private ContentEvents(final List<String> timeline) {
            mTimeline = timeline;
        }

        @Override
        public void sendAccessibilityEvent(final View host, final int eventType) {
            if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
                mTimeline.add(EVENT_WINDOW_CONTENT_CHANGED);
            }
            super.sendAccessibilityEvent(host, eventType);
        }
    }

    private static final class Changes
            implements AbstractAdapterView.OnCheckedItemsChangedListener {
        private final List<String> mTimeline;
        private final List<Integer> mCounts = new ArrayList<>();

        private Changes(final List<String> timeline) {
            mTimeline = timeline;
        }

        @Override
        public void onCheckedItemsChanged(final AbstractAdapterView<?, ?> host) {
            final int count = host.getCheckedItemIds().length;
            mCounts.add(count);
            mTimeline.add(EVENT_LISTENER_PREFIX + count);
        }

        private void reset() {
            mCounts.clear();
        }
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

    private static final class PlainRows extends BaseAdapter {
        private final List<Integer> mIds = new ArrayList<>();
        private boolean mStable = true;

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Integer getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return getItem(position);
        }

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return row(recycled, parent);
        }
    }

    private static final class Rows extends IncrementalAdapter {
        private final List<Integer> mIds = new ArrayList<>();
        private final Set<Integer> mDisabledPositions = new HashSet<>();
        private int mGetItemIdCalls;

        private void insert(final Integer... ids) {
            final int start = mIds.size();
            mIds.addAll(Arrays.asList(ids));
            notifyItemRangeInserted(start, ids.length);
        }

        @Override
        public boolean isEnabled(final int position) {
            return !mDisabledPositions.contains(position);
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Integer getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            mGetItemIdCalls++;
            return getItem(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return row(recycled, parent);
        }
    }

    private static final class IndexedRows extends IncrementalAdapter implements StableIdLookup {
        private final List<Integer> mIds = new ArrayList<>();
        private final Map<Long, Integer> mIndex = new HashMap<>();
        private final Map<Long, Integer> mLookupsById = new HashMap<>();
        private int mLookupCalls;
        private int mGetItemIdCalls;

        private void resetCounts() {
            mLookupCalls = 0;
            mGetItemIdCalls = 0;
            mLookupsById.clear();
        }

        private int lookupCountFor(final long id) {
            final Integer count = mLookupsById.get(id);
            return count == null ? 0 : count;
        }

        private void insertAll(final List<Integer> items) {
            final int start = mIds.size();
            mIds.addAll(items);
            rebuildIndex();
            notifyItemRangeInserted(start, items.size());
        }

        private void insertAt(final int index, final int id) {
            mIds.add(index, id);
            rebuildIndex();
            notifyItemRangeInserted(index, 1);
        }

        private void move(final int from, final int to) {
            final Integer item = mIds.remove(from);
            mIds.add(to, item);
            rebuildIndex();
            notifyItemRangeMoved(from, to, 1);
        }

        private void removeAt(final int index) {
            mIds.remove(index);
            rebuildIndex();
            notifyItemRangeRemoved(index, 1);
        }

        private void rebuildIndex() {
            mIndex.clear();
            for (int index = 0; index < mIds.size(); index++) {
                mIndex.put((long) mIds.get(index), index);
            }
        }

        @Override
        public int positionForStableId(final long id) {
            mLookupCalls++;
            final Integer existing = mLookupsById.get(id);
            mLookupsById.put(id, existing == null ? 1 : existing + 1);
            final Integer position = mIndex.get(id);
            return position == null ? LayoutManager.INVALID_POSITION : position;
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Integer getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            mGetItemIdCalls++;
            return getItem(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return row(recycled, parent);
        }
    }

    private static final class Immediate implements Executor {
        @Override
        public void execute(final Runnable work) {
            work.run();
        }
    }

    private static final class QueuedExecutor implements Executor {
        private final List<Runnable> mTasks = new ArrayList<>();

        @Override
        public void execute(final Runnable work) {
            mTasks.add(work);
        }

        private void runNext() {
            assertThat(mTasks).isNotEmpty();
            mTasks.remove(0).run();
        }
    }

    private static final class Snapshots extends AsyncListAdapter<Integer> {
        private int mStableIdCalls;

        private Snapshots(final Executor executor) {
            super(executor);
        }

        @Override
        protected long getStableId(final Integer item) {
            mStableIdCalls++;
            return item;
        }

        @Override
        protected boolean areContentsTheSame(final Integer previous, final Integer next) {
            return previous.equals(next);
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return row(recycled, parent);
        }
    }

    private static final class ArithmeticCatalog extends IncrementalAdapter
            implements StableIdLookup {
        private final int mCount;
        private final int mStep;

        private ArithmeticCatalog(final int count, final int step) {
            mCount = count;
            mStep = step;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Long getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return 1L + (long) position * mStep;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int positionForStableId(final long stableId) {
            final long delta = stableId - 1L;
            if (delta < 0L || delta % mStep != 0L) return LayoutManager.INVALID_POSITION;
            final long position = delta / mStep;
            return position < mCount ? (int) position : LayoutManager.INVALID_POSITION;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return row(recycled, parent);
        }
    }

    public static final class TwoListHostActivity extends Activity {
        private static final class Config {
            private final int mDenseCount;
            private final int mDenseStep;
            private final int mSparseCount;
            private final int mSparseStep;

            private Config(
                    final int denseCount,
                    final int denseStep,
                    final int sparseCount,
                    final int sparseStep) {
                mDenseCount = denseCount;
                mDenseStep = denseStep;
                mSparseCount = sparseCount;
                mSparseStep = sparseStep;
            }
        }

        private static Config sConfig;
        private FrameLayout mContainer;
        private ListView<BaseAdapter> mDenseList;
        private ListView<BaseAdapter> mSparseList;

        @Override
        protected void onCreate(final Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            mContainer = new FrameLayout(this);
            setContentView(mContainer);
            final View firstInflated =
                    View.inflate(this, R.layout.surface_vertical_list_view, null);
            mDenseList = firstInflated.findViewById(R.id.surface_vertical_list_view);
            final View secondInflated =
                    View.inflate(this, R.layout.surface_vertical_list_view, null);
            mSparseList = secondInflated.findViewById(R.id.surface_vertical_list_view);
            mSparseList.setId(SECOND_LIST_VIEW_ID);
            mDenseList.setAdapter(new ArithmeticCatalog(sConfig.mDenseCount, sConfig.mDenseStep));
            mSparseList.setAdapter(
                    new ArithmeticCatalog(sConfig.mSparseCount, sConfig.mSparseStep));
            mContainer.addView(mDenseList, new FrameLayout.LayoutParams(SIDE, SIDE));
            mContainer.addView(mSparseList, new FrameLayout.LayoutParams(SIDE, SIDE));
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
