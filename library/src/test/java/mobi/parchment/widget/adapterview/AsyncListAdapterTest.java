// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.fail;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public class AsyncListAdapterTest {
    private static final String DUPLICATE_ID_ERROR =
            "AsyncListAdapter requires unique stable IDs. Duplicate ID: ";

    private final Tasks mTasks = new Tasks();
    private final Labels mLabels = new Labels(mTasks);
    private final Changes mChanges = new Changes();

    @Test
    public void nestedListUsesItsOwnSnapshotAndReceivesOneOutcomeOnMain() {
        final AtomicReference<Runnable> next = new AtomicReference<>();
        final Labels labels =
                new Labels(task -> {
                    mTasks.execute(task);
                    final Runnable callback = next.getAndSet(null);
                    if (callback != null) callback.run();
                });
        final List<String> events = new ArrayList<>();
        final List<String> nested = new ArrayList<>(Collections.singletonList("banana"));
        next.set(() -> {
            labels.submitList(
                    nested,
                    result -> {
                        assertThat(Looper.myLooper()).isSameAs(Looper.getMainLooper());
                        events.add("nested " + result);
                    });
            nested.clear();
        });
        labels.submitList(
                Collections.singletonList("apple"), result -> events.add("first " + result));
        assertThat(mTasks.mPending).hasSize(1);
        mTasks.run(0);
        idle();
        assertThat(events).containsExactly("first SUPERSEDED", "nested COMMITTED");
        assertThat(labels.getItem(0)).isEqualTo("banana");
        assertThat(labels.getCount()).isEqualTo(1);
    }

    @Test
    public void nestedBurstsCompareBoundedSnapshotsAndClearTheOnlyPublishedList() {
        for (final boolean inline : new boolean[] {false, true}) {
            for (final boolean callbacks : new boolean[] {false, true}) {
                checkNestedBurst(inline, callbacks);
            }
        }
    }

    private void checkNestedBurst(final boolean inline, final boolean callbacks) {
        final AtomicReference<Runnable> nested = new AtomicReference<>();
        final Labels labels =
                new Labels(task -> {
                    if (inline) task.run();
                    else mTasks.execute(task);
                    final Runnable submit = nested.getAndSet(null);
                    if (submit != null) submit.run();
                });
        final Changes changes = new Changes();
        labels.registerDataSetObserver(changes);
        final int count = 10_000;
        final int[] deliveries = new int[count];
        final List<AsyncListAdapter.SubmitOutcome> first = new ArrayList<>();
        nested.set(() -> {
            for (int i = 0; i < count; i++) {
                final int index = i;
                final List<String> snapshot = Collections.singletonList("row " + i);
                if (callbacks) {
                    labels.submitList(
                            snapshot,
                            outcome -> {
                                final AsyncListAdapter.SubmitOutcome expected =
                                        index == count - 1
                                                ? AsyncListAdapter.SubmitOutcome.COMMITTED
                                                : AsyncListAdapter.SubmitOutcome.SUPERSEDED;
                                assertThat(outcome).isEqualTo(expected);
                                deliveries[index]++;
                            });
                } else {
                    labels.submitList(snapshot);
                }
            }
        });
        labels.submitList(Collections.singletonList("initial"), first::add);
        assertThat(mTasks.mPending).hasSize(inline ? 0 : 1);
        if (!inline) mTasks.run(0);
        assertThat(labels.getCount()).isZero();
        idle();
        assertThat(first).containsExactly(AsyncListAdapter.SubmitOutcome.SUPERSEDED);
        assertThat(deliveries).containsOnly(callbacks ? 1 : 0);
        // An inline worker can claim the original task and one extra attempt before coalescing.
        assertThat(labels.mIds).hasSizeLessThanOrEqualTo(inline ? 3 : 1);
        assertThat(changes.mCount).isOne();
        assertThat(labels.getCount()).isOne();
        assertThat(labels.getItem(0)).isEqualTo("row 9999");
        assertThat(labels.positionForStableId('r')).isZero();
        assertThat(labels.positionForStableId('i')).isEqualTo(-1);

        final List<AsyncListAdapter.SubmitOutcome> clear = new ArrayList<>();
        labels.submitList(null, clear::add);
        if (!inline) mTasks.run(0);
        idle();
        assertThat(clear).containsExactly(AsyncListAdapter.SubmitOutcome.COMMITTED);
        assertThat(changes.mCount).isEqualTo(2);
        assertThat(labels.getCount()).isZero();
        assertThat(labels.positionForStableId('r')).isEqualTo(-1);
        assertThat(labels.mIds).hasSizeLessThanOrEqualTo(inline ? 3 : 1);
        assertThat(mTasks.mPending).isEmpty();
    }

    @Test
    public void submittedList_isCopiedAndBecomesVisibleOnlyOnMainThreadCommit() {
        final List<String> items = new ArrayList<>(Arrays.asList("apple", "banana"));
        mLabels.submitList(items);
        items.clear();
        assertThat(mLabels.getCount()).isZero();
        mTasks.run(0);
        assertThat(mLabels.getCount()).isZero();
        idle();
        assertThat(mLabels.getCount()).isEqualTo(2);
        assertThat(mLabels.getItem(1)).isEqualTo("banana");
        assertThat(mLabels.getItemId(0)).isEqualTo('a');
        assertThat(mLabels.hasStableIds()).isTrue();
    }

    @Test
    public void olderComparisonWaitingOnMainCannotReplaceNewerSubmission() {
        mLabels.registerDataSetObserver(mChanges);
        mLabels.submitList(Collections.singletonList("apple"));
        mTasks.run(0);
        mLabels.submitList(Collections.singletonList("banana"));
        idle();
        assertThat(mLabels.getCount()).isZero();
        mTasks.run(0);
        idle();
        assertThat(mLabels.getItem(0)).isEqualTo("banana");
        assertThat(mLabels.positionForStableId('a')).isEqualTo(-1);
        assertThat(mLabels.positionForStableId('b')).isZero();
        assertThat(mChanges.mCount).isEqualTo(1);
    }

    @Test
    public void stableIdPositionsChangeWithThePublishedSnapshot() {
        submit("apple", "banana", "cherry");
        mLabels.submitList(Arrays.asList("cherry", "apple"));
        mTasks.run(0);
        assertThat(mLabels.positionForStableId('c')).isEqualTo(2);
        idle();
        assertThat(mLabels.positionForStableId('c')).isZero();
        assertThat(mLabels.positionForStableId('b')).isEqualTo(-1);
        assertThat(mLabels.positionForStableId('a')).isOne();
    }

    @Test
    public void burstQueuesOneComparisonOfLatestCopyAgainstCommittedRows() {
        submit("apple", "banana");
        mLabels.registerDataSetObserver(mChanges);
        mLabels.mIds.clear();
        for (int index = 0; index < 9; index++) {
            mLabels.submitList(Collections.singletonList("discarded"));
        }
        final List<String> latest = new ArrayList<>(Arrays.asList("apricot", "banana"));
        mLabels.submitList(latest);
        latest.clear();
        assertThat(mTasks.mPending).hasSize(1);
        mTasks.run(0);
        assertThat(mLabels.mIds).containsExactly("apricot", "banana");
        assertThat(mLabels.mPayloads).containsExactly("apple to apricot");
        idle();
        assertThat(mLabels.getItem(0)).isEqualTo("apricot");
        assertThat(mLabels.getItem(1)).isEqualTo("banana");
        assertThat(mChanges.mCount).isEqualTo(1);
    }

    @Test
    public void newSubmissionDuringNewIdIndexStopsTheComparison() throws InterruptedException {
        submit("apple", "banana", "cherry");
        mLabels.mIds.clear();
        mLabels.mPauseAtId = "apricot";
        supersedeRunningComparison();
        assertThat(mLabels.mIds).containsExactly("apricot");
        assertThat(mLabels.mPayloads).isEmpty();
        commitLatest();
    }

    @Test
    public void newSubmissionDuringContentComparisonStopsRemainingRows()
            throws InterruptedException {
        submit("apple", "banana", "cherry");
        mLabels.mIds.clear();
        mLabels.mPauseAtContent = "apricot";
        supersedeRunningComparison();
        assertThat(mLabels.mIds).containsExactly("apricot");
        assertThat(mLabels.mPayloads).isEmpty();
        commitLatest();
    }

    private void supersedeRunningComparison() throws InterruptedException {
        mLabels.registerDataSetObserver(mChanges);
        mLabels.submitList(Arrays.asList("apricot", "blueberry", "cranberry"));
        final Thread worker = new Thread(mTasks.mPending.remove(0));
        worker.start();
        try {
            assertThat(mLabels.mComparing.await(10, TimeUnit.SECONDS)).isTrue();
            mLabels.submitList(Collections.singletonList("latest"));
        } finally {
            mLabels.mContinue.countDown();
            worker.join(TimeUnit.SECONDS.toMillis(10));
        }
        assertThat(worker.isAlive()).isFalse();
    }

    private void commitLatest() {
        idle();
        assertThat(mChanges.mCount).isZero();
        mTasks.run(0);
        idle();
        assertThat(mLabels.getCount()).isOne();
        assertThat(mLabels.getItem(0)).isEqualTo("latest");
        assertThat(mChanges.mCount).isOne();
    }

    @Test
    public void rejectedWorkerSubmissionCanBeRetried() {
        mTasks.mReject = true;
        assertThatExceptionOfType(RejectedExecutionException.class)
                .isThrownBy(this::submitRejected);
        mTasks.mReject = false;
        submit("apple");
        assertThat(mLabels.getItem(0)).isEqualTo("apple");
    }

    private void submitRejected() {
        mLabels.submitList(Collections.singletonList("rejected"));
    }

    @Test
    public void equalContents_commitNewObjectsWithoutNotifying() {
        mLabels.registerDataSetObserver(mChanges);
        final String first = new String("apple");
        final String next = new String("apple");
        submit(first);
        submit(next);
        assertThat(mLabels.getItem(0)).isSameAs(next);
        assertThat(mChanges.mCount).isEqualTo(1);
    }

    @Test
    public void changedContentComputesThePayloadAndStructuralChangesPublishOnce() {
        mLabels.registerDataSetObserver(mChanges);
        submit("apple", "banana");
        submit("apricot", "banana");
        assertThat(mLabels.mPayloads).containsExactly("apple to apricot");
        assertThat(mChanges.mUpdate.payloadAt(0)).isEqualTo("apple to apricot");
        assertThat(mChanges.mUpdate.payloadAt(1)).isSameAs(AdapterUpdate.UNCHANGED);
        submit("banana", "cherry", "apricot");
        assertThat(mChanges.mCount).isEqualTo(3);
        assertThat(mLabels.getItemId(2)).isEqualTo('a');
        submit();
        assertThat(mLabels.getCount()).isZero();
    }

    @Test
    public void publishingAMovedChangedAndRemovedSnapshotKeepsOnlyTheUnchangedBinding() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ListView<Labels> list =
                View.inflate(activity, R.layout.surface_vertical_list_view, null)
                        .findViewById(R.id.surface_vertical_list_view);
        list.setItemViewCacheSize(3);
        list.setAdapter(mLabels);
        submit("apple", "banana", "cherry");
        final AdapterViewInitializer<?> initializer =
                ReflectionHelpers.getField(list, "mAdapterViewInitializer");
        final AdapterViewManager recycler = initializer.getAdapterViewManager();
        final int spec = View.MeasureSpec.makeMeasureSpec(64, View.MeasureSpec.EXACTLY);
        final View apple = recycler.getView(list, 0, spec, spec);
        recycler.recycleDetached(apple);
        recycler.recycleDetached(recycler.getView(list, 1, spec, spec));
        recycler.recycleDetached(recycler.getView(list, 2, spec, spec));
        submit("blueberry", "date", "apple");
        assertThat(recycler.getView(list, 2, spec, spec)).isSameAs(apple);
        assertThat(recycler.getView(list, 0, spec, spec).getTag()).isEqualTo("blueberry");
        assertThat(recycler.getView(list, 1, spec, spec).getTag()).isEqualTo("date");
    }

    @Test
    public void oneSnapshotAnimatesTheChangedMovedInsertedAndRemovedRowsTogether() {
        final Activity activity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        final ListView<SnapshotRows> list =
                View.inflate(activity, R.layout.surface_vertical_list_view, null)
                        .findViewById(R.id.surface_vertical_list_view);
        final SnapshotRows rows = new SnapshotRows(mTasks);
        list.setAdapter(rows);
        final FrameLayout content = new FrameLayout(activity);
        activity.setContentView(content);
        content.addView(list, 240, 240);
        rows.submitList(Arrays.asList("apple", "banana", "cherry", "date", "elder", "fig"));
        mTasks.run(0);
        idle();
        measureWindow(list);
        assertThat(list.isShown()).isTrue();
        assertThat(list.isAttachedToWindow()).isTrue();
        final View cherry = list.getChildAt(2);
        final View date = list.getChildAt(3);
        final int bananaTop = list.getChildAt(1).getTop();
        final int cherryTop = cherry.getTop();
        list.setItemAnimationsEnabled(true);
        rows.registerDataSetObserver(mChanges);
        rows.submitList(Arrays.asList("apple", "cherry", "blueberry", "grape", "elder", "fig"));
        mTasks.run(0);
        final ShadowLooper main = shadowOf(Looper.getMainLooper());
        while (mChanges.mCount == 0 && !main.isIdle()) main.runOneTask();
        measureWindow(list);
        assertThat(mChanges.mCount).isOne();
        final View changed = list.getChildAt(2);
        final View inserted = list.getChildAt(3);
        assertThat(changed.getTag()).isEqualTo("blueberry");
        assertThat(changed.getTranslationY()).isEqualTo(bananaTop - changed.getTop());
        assertThat(changed.getAlpha()).isBetween(0.01f, 0.99f);
        assertThat(list.getChildAt(1)).isSameAs(cherry);
        assertThat(cherry.getTranslationY()).isEqualTo(cherryTop - cherry.getTop());
        assertThat(cherry.getAlpha()).isEqualTo(1f);
        assertThat(inserted.getTag()).isEqualTo("grape");
        assertThat(inserted.getAlpha()).isZero();
        assertThat(date.getParent()).isNotNull().isNotSameAs(list);
        list.setItemAnimationsEnabled(false);
        assertThat(date.getParent()).isNull();
        assertThat(changed.getAlpha()).isEqualTo(1f);
        assertThat(changed.getTranslationY()).isZero();
        assertThat(inserted.getAlpha()).isEqualTo(1f);
    }

    private static void measureWindow(final View view) {
        final int exact = View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY);
        view.measure(exact, exact);
        view.layout(0, 0, 240, 240);
    }

    private static final class SnapshotRows extends DefaultPayloadLabels {
        SnapshotRows(final Executor executor) {
            super(executor);
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View row = recycled == null ? new View(parent.getContext()) : recycled;
            row.setLayoutParams(new ViewGroup.LayoutParams(240, 48));
            row.setTag(getItem(position));
            return row;
        }
    }

    @Test
    public void defaultPayloadRequestsFullBindingOnlyForChangedItems() {
        final DefaultPayloadLabels labels = new DefaultPayloadLabels(mTasks);
        labels.registerDataSetObserver(mChanges);
        labels.submitList(Arrays.asList("apple", "banana"));
        mTasks.run(0);
        idle();
        labels.submitList(Arrays.asList("apricot", "banana"));
        mTasks.run(0);
        idle();

        assertThat(mChanges.mUpdate.payloadAt(0)).isNull();
        assertThat(mChanges.mUpdate.payloadAt(1)).isSameAs(AdapterUpdate.UNCHANGED);
    }

    @Test
    public void duplicateStableIdsRejectOnMainWithoutCorruptingPublishedSnapshot() {
        mLabels.registerDataSetObserver(mChanges);
        submit("apple", "banana");
        mLabels.submitList(Arrays.asList("apple", "apricot"));
        mTasks.run(0);
        try {
            idle();
            fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessage(DUPLICATE_ID_ERROR + (int) 'a');
        }
        assertThat(mLabels.getCount()).isEqualTo(2);
        assertThat(mLabels.getItem(0)).isEqualTo("apple");
        assertThat(mLabels.getItem(1)).isEqualTo("banana");
        assertThat(mLabels.positionForStableId('a')).isZero();
        assertThat(mLabels.positionForStableId('b')).isOne();
        assertThat(mChanges.mCount).isEqualTo(1);

        submit("cherry", "date");
        assertThat(mLabels.getCount()).isEqualTo(2);
        assertThat(mLabels.getItem(0)).isEqualTo("cherry");
        assertThat(mLabels.getItem(1)).isEqualTo("date");
        assertThat(mLabels.positionForStableId('c')).isZero();
        assertThat(mLabels.positionForStableId('d')).isOne();
        assertThat(mLabels.positionForStableId('a')).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(mChanges.mCount).isEqualTo(2);
    }

    @Test
    public void supersededDuplicateSubmissionDoesNotThrowOnMain() {
        mLabels.registerDataSetObserver(mChanges);
        mLabels.submitList(Arrays.asList("apple", "apricot"));
        mTasks.run(0);
        mLabels.submitList(Arrays.asList("banana", "cherry"));
        idle();
        mTasks.run(0);
        idle();
        assertThat(mLabels.getCount()).isEqualTo(2);
        assertThat(mLabels.getItem(0)).isEqualTo("banana");
        assertThat(mLabels.getItem(1)).isEqualTo("cherry");
        assertThat(mChanges.mCount).isEqualTo(1);
    }

    @Test
    public void supersededDuplicateDuringWorkerComparisonDoesNotPostRejection()
            throws InterruptedException {
        mLabels.registerDataSetObserver(mChanges);
        mLabels.mPauseAtId = "apricot";
        mLabels.submitList(Arrays.asList("apple", "apricot"));
        final Thread worker = new Thread(mTasks.mPending.remove(0));
        worker.start();
        try {
            assertThat(mLabels.mComparing.await(10, TimeUnit.SECONDS)).isTrue();
            mLabels.submitList(Collections.singletonList("latest"));
        } finally {
            mLabels.mContinue.countDown();
            worker.join(TimeUnit.SECONDS.toMillis(10));
        }
        assertThat(worker.isAlive()).isFalse();
        commitLatest();
    }

    @Test
    public void differenceBoundsChecksOutOfRangePositionsAndDetectsBoundedEvictionPrepend() {
        mLabels.registerDataSetObserver(mChanges);
        submit("cherry", "date", "elder");
        assertThat(mChanges.mUpdate.mapPosition(-1)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(mChanges.mUpdate.mapPosition(50)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(mChanges.mUpdate.payloadAt(-1)).isSameAs(AdapterUpdate.UNCHANGED);
        assertThat(mChanges.mUpdate.payloadAt(50)).isSameAs(AdapterUpdate.UNCHANGED);

        // Bounded-eviction prepend keeping list size constant (prepend "apple", evict "elder").
        submit("apple", "cherry", "date");
        assertThat(mChanges.mUpdate.prependedCount()).isEqualTo(1);
    }

    private void submit(final String... labels) {
        mLabels.submitList(Arrays.asList(labels));
        mTasks.run(0);
        idle();
    }

    private void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class Changes extends ItemUpdateObserver {
        private int mCount;
        private AdapterUpdate mUpdate;

        @Override
        void onItemsUpdated(final AdapterUpdate update) {
            mUpdate = update;
            mCount++;
        }
    }

    private static final class Tasks implements Executor {
        private final List<Runnable> mPending = new ArrayList<>();
        private boolean mReject;

        @Override
        public void execute(final Runnable command) {
            if (mReject) throw new RejectedExecutionException();
            mPending.add(command);
        }

        private void run(final int index) {
            mPending.remove(index).run();
        }
    }

    private static class DefaultPayloadLabels extends AsyncListAdapter<String> {
        private DefaultPayloadLabels(final Executor executor) {
            super(executor);
        }

        @Override
        protected long getStableId(final String item) {
            return item.charAt(0);
        }

        @Override
        protected boolean areContentsTheSame(final String previous, final String next) {
            return previous.equals(next);
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = new View(parent.getContext());
            view.setTag(getItem(position));
            return view;
        }
    }

    private static final class Labels extends DefaultPayloadLabels {
        private final List<String> mPayloads = new ArrayList<>();

        private final List<String> mIds = new ArrayList<>();
        private final CountDownLatch mComparing = new CountDownLatch(1);
        private final CountDownLatch mContinue = new CountDownLatch(1);
        private String mPauseAtId;
        private String mPauseAtContent;

        private Labels(final Executor executor) {
            super(executor);
        }

        @Override
        protected long getStableId(final String item) {
            mIds.add(item);
            if (item.equals(mPauseAtId)) awaitSubmission();
            return super.getStableId(item);
        }

        @Override
        protected boolean areContentsTheSame(final String previous, final String next) {
            if (next.equals(mPauseAtContent)) awaitSubmission();
            return super.areContentsTheSame(previous, next);
        }

        private void awaitSubmission() {
            mComparing.countDown();
            try {
                assertThat(mContinue.await(10, TimeUnit.SECONDS)).isTrue();
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        }

        @Override
        protected Object getChangePayload(final String previous, final String next) {
            final String change = previous + " to " + next;
            mPayloads.add(change);
            return change;
        }
    }
}
