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
import java.util.List;
import java.util.Map;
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
    private static final int FIRST_CHECKED_INDEX = 8_500;
    private static final int SECOND_CHECKED_INDEX = 9_500;
    private static final int LARGE_BASE_ID = 100_000;
    private static final int MAX_GRANULAR_ID_CALLS = 16;
    private static final int MAX_INDEXED_RESTORE_ID_CALLS = 64;
    private static final long WORKER_TIMEOUT_SECONDS = 5L;
    private static final String EVENT_WINDOW_CONTENT_CHANGED = "window_content_changed";
    private static final String EVENT_LISTENER_PREFIX = "listener:";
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
                new CheckedItemsState(original.getSuperState(), new long[] {11L, 11L, 15L, 11L});
        state.put(viewId, roundTripState(duplicate));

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
                                View.BaseSavedState.EMPTY_STATE, new long[] {12L, 14L}));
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
                roundTripState(new CheckedItemsState(View.BaseSavedState.EMPTY_STATE, new long[0]));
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
    public void checkedItemsStateNormalizesNullIdsAndSupportsCreatorMethods() {
        final CheckedItemsState fromNull =
                new CheckedItemsState(View.BaseSavedState.EMPTY_STATE, null);
        assertThat(fromNull.ids()).isNotNull().isEmpty();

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
                new CheckedItemsState(layoutState, new long[] {11L, 15L});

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

        final Parcel nullIdsParcel = Parcel.obtain();
        try {
            final View.BaseSavedState header = new View.BaseSavedState(layoutState);
            header.writeToParcel(nullIdsParcel, 0);
            nullIdsParcel.writeLongArray(null);
            nullIdsParcel.setDataPosition(0);
            final CheckedItemsState restoredNullIds =
                    CheckedItemsState.CREATOR.createFromParcel(
                            nullIdsParcel, CheckedItemsState.class.getClassLoader());
            assertThat(restoredNullIds.ids()).isNotNull().isEmpty();
        } finally {
            nullIdsParcel.recycle();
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
            parcel.writeParcelable(layoutState, 0);
            parcel.writeLongArray(new long[] {11L, 15L});

            parcel.setDataPosition(0);
            final CheckedItemsState explicit =
                    CheckedItemsState.readLegacy(parcel, CheckedItemsState.class.getClassLoader());
            assertLegacyStableState(explicit);

            parcel.setDataPosition(0);
            final CheckedItemsState fallbackLoader = CheckedItemsState.readLegacy(parcel, null);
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
    public void legacyParcelPathHandlesEmptySuperStateEmptyIdsAndNullIds() {
        final CheckedItemsState constructedNull = new CheckedItemsState(null, null);
        assertThat(constructedNull.ids()).isNotNull().isEmpty();

        final Parcel nullSuperEmptyIds = Parcel.obtain();
        try {
            nullSuperEmptyIds.writeParcelable(null, 0);
            nullSuperEmptyIds.writeLongArray(new long[0]);
            nullSuperEmptyIds.setDataPosition(0);
            final CheckedItemsState restored =
                    CheckedItemsState.readLegacy(
                            nullSuperEmptyIds, CheckedItemsState.class.getClassLoader());
            assertThat(restored.ids()).isNotNull().isEmpty();
        } finally {
            nullSuperEmptyIds.recycle();
        }

        final Parcel emptySuperNullIds = Parcel.obtain();
        try {
            emptySuperNullIds.writeParcelable(View.BaseSavedState.EMPTY_STATE, 0);
            emptySuperNullIds.writeLongArray(null);
            emptySuperNullIds.setDataPosition(0);
            final CheckedItemsState restored =
                    CheckedItemsState.readLegacy(emptySuperNullIds, null);
            assertThat(restored.ids()).isNotNull().isEmpty();
        } finally {
            emptySuperNullIds.recycle();
        }
    }

    @Test
    public void restoringCheckedItemsStateWithEmptyOrNullSuperStateRestoresChecksCleanly() {
        final CheckedItemsState emptySuperWithIds =
                roundTripState(
                        new CheckedItemsState(
                                View.BaseSavedState.EMPTY_STATE, new long[] {11L, 15L}));
        final SparseArray<Parcelable> stateWithIds = new SparseArray<>();
        stateWithIds.put(mList.getId(), emptySuperWithIds);
        final Rows rowsForEmptySuper = new Rows();
        restoreStateOntoNewList(rowsForEmptySuper, stateWithIds);
        assertThat(mList.isMultiSelectEnabled()).isTrue();
        assertThat(mList.getCheckedItemIds()).containsExactly(11, 15);
        rowsForEmptySuper.insert(15, 12, 11, 13);
        verifyRestored();

        final CheckedItemsState emptySuperNoIds =
                roundTripState(new CheckedItemsState(View.BaseSavedState.EMPTY_STATE, new long[0]));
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
            legacyNullSuper.writeParcelable(null, 0);
            legacyNullSuper.writeLongArray(new long[] {11L, 15L});
            legacyNullSuper.setDataPosition(0);
            legacyWithIds =
                    CheckedItemsState.readLegacy(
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

        final CheckedItemsState constructedNullEmpty = new CheckedItemsState(null, new long[0]);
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
        private int mGetItemIdCalls;

        private void insert(final Integer... ids) {
            final int start = mIds.size();
            mIds.addAll(Arrays.asList(ids));
            notifyItemRangeInserted(start, ids.length);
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
