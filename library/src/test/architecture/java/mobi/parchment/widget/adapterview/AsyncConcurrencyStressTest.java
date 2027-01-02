// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.database.DataSetObserver;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Real multi-threaded {@link ExecutorService} contention stress tests for {@link AsyncListAdapter},
 * {@link StagedAdapter} + {@link PreparedRowJob}, {@link AsyncPoolWarmer}, and {@link
 * WorkingRangeTracker}.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class AsyncConcurrencyStressTest {

    private static final long TIMEOUT_SECONDS = 10L;
    private static final int SPEC_W =
            View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY);
    private static final int SPEC_H =
            View.MeasureSpec.makeMeasureSpec(64, View.MeasureSpec.EXACTLY);

    private Context mContext;
    private FrameLayout mParent;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        mParent = new FrameLayout(mContext);
    }

    // -------------------------------------------------------------------------
    // 1. AsyncListAdapter Multi-Threaded Burst & Version Monotonicity Stress
    // -------------------------------------------------------------------------

    @Test
    public void asyncListAdapterConcurrentSubmitBurstsPreserveMonotonicityAndLatestWinner()
            throws Exception {
        final ExecutorService diffPool = Executors.newFixedThreadPool(6);
        final ExecutorService producerPool = Executors.newFixedThreadPool(4);
        final TrackingExecutor trackedWorker = new TrackingExecutor(diffPool);
        final AtomicReference<Throwable> failure = new AtomicReference<>();

        try {
            final VersionedAsyncAdapter adapter = new VersionedAsyncAdapter(trackedWorker);
            final Handler mainHandler = new Handler(Looper.getMainLooper());
            final AtomicInteger submittedSequence = new AtomicInteger(0);
            final AtomicInteger lastPublishedVersion = new AtomicInteger(0);
            final AtomicInteger publishCount = new AtomicInteger(0);

            adapter.registerDataSetObserver(
                    new DataSetObserver() {
                        @Override
                        public void onChanged() {
                            publishCount.incrementAndGet();
                            verifyAdapterConsistency(adapter, lastPublishedVersion);
                        }
                    });

            final int producerThreads = 4;
            final int burstsPerProducer = 45;
            final CountDownLatch producersDone = new CountDownLatch(producerThreads);

            for (int threadIndex = 0; threadIndex < producerThreads; threadIndex++) {
                final int workerId = threadIndex;
                producerPool.execute(() -> {
                    try {
                        for (int burst = 0; burst < burstsPerProducer; burst++) {
                            final int count = 12 + ((workerId * 7 + burst) % 24);
                            final long baseId = 1_000L + ((burst % 5) * 3L);
                            mainHandler.post(() -> {
                                final int version = submittedSequence.incrementAndGet();
                                adapter.submitList(buildItems(version, count, baseId));
                            });
                            if ((burst & 3) == 0) {
                                Thread.yield();
                            }
                        }
                    } catch (final Throwable t) {
                        failure.compareAndSet(null, t);
                    } finally {
                        producersDone.countDown();
                    }
                });
            }

            // Interleave UI-thread drains and live reads while 4 producers + 6 diff threads race.
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
            while (!producersDone.await(2L, TimeUnit.MILLISECONDS)) {
                shadowOf(Looper.getMainLooper()).idle();
                verifyAdapterConsistency(adapter, lastPublishedVersion);
                assertTrue("Producers timed out", System.nanoTime() < deadline);
            }
            shadowOf(Looper.getMainLooper()).idle();

            // Submit an unambiguous final sentinel snapshot and wait for all worker diffs to drain.
            final int finalVersion = submittedSequence.incrementAndGet();
            final List<VersionedItem> finalSnapshot = buildItems(finalVersion, 30, 50_000L);
            adapter.submitList(finalSnapshot);

            assertTrue(
                    "Worker diffs did not drain in time",
                    trackedWorker.awaitIdle(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            shadowOf(Looper.getMainLooper()).idle();
            // A second idle handles any Publish posted right as the last worker completed.
            assertTrue(
                    "Worker diffs did not settle",
                    trackedWorker.awaitIdle(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            shadowOf(Looper.getMainLooper()).idle();

            assertNull("Unexpected producer failure: " + failure.get(), failure.get());
            assertNull(
                    "Unexpected worker failure: " + trackedWorker.mFailure.get(),
                    trackedWorker.mFailure.get());
            assertTrue("Expected published updates", publishCount.get() > 0);
            assertEquals(finalSnapshot.size(), adapter.getCount());
            for (int index = 0; index < finalSnapshot.size(); index++) {
                final VersionedItem expected = finalSnapshot.get(index);
                final VersionedItem actual = adapter.getItem(index);
                assertEquals(expected.mId, actual.mId);
                assertEquals(finalVersion, actual.mVersion);
                assertEquals(index, adapter.positionForStableId(expected.mId));
            }
            assertEquals(finalVersion, lastPublishedVersion.get());
        } finally {
            shutdownPool(producerPool);
            shutdownPool(diffPool);
        }
    }

    @Test
    public void asyncListAdapterDelayedOlderDiffNeverOverwritesNewerSnapshot() throws Exception {
        final ExecutorService diffPool = Executors.newFixedThreadPool(4);
        final TrackingExecutor trackedWorker = new TrackingExecutor(diffPool);
        try {
            final CountDownLatch gen1Entered = new CountDownLatch(1);
            final CountDownLatch releaseGen1 = new CountDownLatch(1);
            final AtomicBoolean releaseSignaled = new AtomicBoolean(false);
            final VersionedAsyncAdapter adapter =
                    new VersionedAsyncAdapter(trackedWorker) {
                        @Override
                        protected boolean areContentsTheSame(
                                final VersionedItem previous, final VersionedItem next) {
                            if (next.mVersion == 2) {
                                gen1Entered.countDown();
                                try {
                                    releaseSignaled.set(
                                            releaseGen1.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                                } catch (final InterruptedException ignored) {
                                    Thread.currentThread().interrupt();
                                }
                            }
                            return super.areContentsTheSame(previous, next);
                        }
                    };

            // Seed initial items so generation 2 calls areContentsTheSame on overlapping IDs.
            adapter.submitList(buildItems(1, 10, 1L));
            assertTrue(trackedWorker.awaitIdle(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, adapter.getItem(0).mVersion);

            // Start slow generation 2 and wait until a worker thread is actively diffing it.
            adapter.submitList(buildItems(2, 10, 1L));
            assertTrue(
                    "Slow diff did not start",
                    gen1Entered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));

            // Flood newer generations 3..25 while generation 2 is blocked on worker thread 1.
            for (int version = 3; version <= 25; version++) {
                adapter.submitList(buildItems(version, 10, 1L));
            }

            // Wait until generation 25 completes and publishes on main while generation 2 is held.
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
            while (adapter.getItem(0).mVersion != 25) {
                shadowOf(Looper.getMainLooper()).idle();
                assertTrue("Generation 25 never published", System.nanoTime() < deadline);
                Thread.sleep(2L);
            }

            // Now release the stale blocked generation 2 diff and ensure it is completely ignored.
            releaseGen1.countDown();
            assertTrue(trackedWorker.awaitIdle(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            shadowOf(Looper.getMainLooper()).idle();

            assertTrue(
                    "Delayed generation 2 worker timed out waiting for release signal",
                    releaseSignaled.get());
            assertNull(trackedWorker.mFailure.get());
            assertEquals(25, adapter.getItem(0).mVersion);
        } finally {
            shutdownPool(diffPool);
        }
    }

    // -------------------------------------------------------------------------
    // 2. StagedAdapter & PreparedRowJob Multi-Threaded Contention Stress
    // -------------------------------------------------------------------------

    @Test
    public void stagedAdapterAndPreparedRowJobMultiThreadedPrepareCancelRebindStress()
            throws Exception {
        final ExecutorService workers = Executors.newFixedThreadPool(6);
        final TrackingExecutor trackedExecutor = new TrackingExecutor(workers);
        try {
            // Part A: Direct PreparedRowJob prepare / cancel / exception stress across 6 workers.
            final ConcurrentStagedAdapter directAdapter = new ConcurrentStagedAdapter(1, 300, true);
            final int totalJobs = 180;
            final PreparedRowJob[] jobs = new PreparedRowJob[totalJobs];
            final PreparedRowJob.AsyncPrepareTask[] tasks =
                    new PreparedRowJob.AsyncPrepareTask[totalJobs];
            final boolean[] cancelled = new boolean[totalJobs];

            for (int i = 0; i < totalJobs; i++) {
                jobs[i] = new PreparedRowJob();
                assertTrue(jobs[i].startAsyncPrepare(directAdapter, null, i, trackedExecutor));
                tasks[i] = jobs[i].mAsyncTask;
                assertNotNull(tasks[i]);
                if (i % 3 == 0) {
                    cancelled[i] = true;
                    tasks[i].cancel();
                }
            }

            assertTrue(
                    "PreparedRowJob workers timed out",
                    trackedExecutor.awaitIdle(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            assertNull(trackedExecutor.mFailure.get());

            for (int i = 0; i < totalJobs; i++) {
                assertTrue("Job " + i + " must finish", tasks[i].isDone());
                if (i % 11 == 0) {
                    // Simulated worker RuntimeException must fail cleanly without poisoning pool.
                    assertFalse(tasks[i].succeeded());
                } else if (!cancelled[i]) {
                    assertTrue("Uncancelled job " + i + " must succeed", tasks[i].succeeded());
                    final PreparedPayload payload = (PreparedPayload) tasks[i].result();
                    assertNotNull(payload);
                    assertEquals(1, payload.mGeneration);
                    assertEquals(i, payload.mPosition);
                } else if (tasks[i].succeeded()) {
                    // If worker won the race before cancel(), payload must still match its own pos.
                    final PreparedPayload payload = (PreparedPayload) tasks[i].result();
                    assertNotNull(payload);
                    assertEquals(i, payload.mPosition);
                }
            }

            // Part B: Full AdapterViewManager staged prefetch + cancel + adapter swap + rebind.
            final AdapterViewManager recycler = new AdapterViewManager();
            recycler.setStagedPrepareExecutorForTest(trackedExecutor);
            recycler.setItemViewCacheSize(8);
            recycler.setItemPrefetchEnabled(true);

            int currentGeneration = 1;
            ConcurrentStagedAdapter currentAdapter =
                    new ConcurrentStagedAdapter(currentGeneration, 60, false);
            recycler.setAdapter(currentAdapter);

            for (int round = 0; round < 60; round++) {
                final long deadline = Long.MAX_VALUE;
                for (int offset = 0; offset < 6; offset++) {
                    final int pos = (round * 3 + offset) % currentAdapter.getCount();
                    recycler.prefetchStep(mParent, pos, SPEC_W, SPEC_H, deadline, false);
                }

                // Periodically swap adapters or invalidate data mid-flight while workers run!
                if (round % 10 == 5) {
                    currentGeneration++;
                    currentAdapter = new ConcurrentStagedAdapter(currentGeneration, 60, false);
                    recycler.setAdapter(currentAdapter);
                } else if (round % 5 == 2) {
                    recycler.invalidateBoundViews();
                }

                // Demand-bind several rows and assert ZERO stale generation or position leaks.
                for (int offset = 0; offset < 4; offset++) {
                    final int pos = (round * 3 + offset) % currentAdapter.getCount();
                    final StagedTrackedView row =
                            (StagedTrackedView) recycler.getView(mParent, pos, SPEC_W, SPEC_H);
                    assertEquals(
                            "Row must match active adapter generation",
                            currentGeneration,
                            row.mBoundGeneration);
                    assertEquals("Row must match requested position", pos, row.mBoundPosition);
                    if (row.mPreparedPayload != null) {
                        assertEquals(currentGeneration, row.mPreparedPayload.mGeneration);
                        assertEquals(pos, row.mPreparedPayload.mPosition);
                    }
                    recycler.recycle(row);
                }
            }

            assertTrue(
                    "Staged prefetch workers did not drain",
                    trackedExecutor.awaitIdle(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            assertNull(trackedExecutor.mFailure.get());
        } finally {
            shutdownPool(workers);
        }
    }

    // -------------------------------------------------------------------------
    // 3. AsyncPoolWarmer Multi-Threaded Warm / Take / Clear / Close Stress
    // -------------------------------------------------------------------------

    @Test
    public void asyncPoolWarmerMultiThreadedWarmTakeClearCloseStressReleasesEveryRow()
            throws Exception {
        final ExecutorService workers = Executors.newFixedThreadPool(6);
        final TrackingExecutor trackedExecutor = new TrackingExecutor(workers);
        final SharedRowPool pool = new SharedRowPool(24);
        final AsyncPoolWarmer warmer = new AsyncPoolWarmer(mContext, trackedExecutor);

        final AtomicInteger created = new AtomicInteger(0);
        final AtomicInteger released = new AtomicInteger(0);
        final CountDownLatch firstCreated = new CountDownLatch(1);
        final CountDownLatch allowReturn = new CountDownLatch(1);
        int taken = 0;

        final TypedViewFactory factory =
                (context, parent, viewType) -> {
                    assertFalse("Row created on main", Looper.myLooper() == Looper.getMainLooper());
                    final LifecycleTrackedRow row = new LifecycleTrackedRow(context, released);
                    if (created.incrementAndGet() == 1) {
                        firstCreated.countDown();
                        try {
                            assertTrue(
                                    "First row was not released by the test",
                                    allowReturn.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                        } catch (final InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError(interrupted);
                        }
                    }
                    return row;
                };

        try {
            for (int round = 0; round < 50; round++) {
                warmer.warm(pool, factory, round % 3, 6);
                if (round == 0) {
                    // Cancel with a real row in flight even if no worker ran before warm returned.
                    assertTrue(
                            "Worker did not create the first row",
                            firstCreated.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                }
                warmer.warm(pool, factory, (round + 1) % 3, 4);
                shadowOf(Looper.getMainLooper()).idle();

                for (int takes = 0; takes < 3; takes++) {
                    final View takenRow = pool.take(mContext);
                    if (takenRow != null) {
                        ((LifecycleTrackedRow) takenRow).finish();
                        taken++;
                    }
                }
                if (round % 7 == 0) {
                    pool.clear();
                }
                if (round % 9 == 0) {
                    warmer.cancel();
                    if (round == 0) allowReturn.countDown();
                }
                shadowOf(Looper.getMainLooper()).idle();
            }

            // Enqueue final bursts and immediately close warmer + pool mid-flight.
            warmer.warm(pool, factory, 0, 12);
            warmer.warm(pool, factory, 1, 12);
            warmer.close();
            pool.close();

            assertTrue(
                    "AsyncPoolWarmer workers timed out",
                    trackedExecutor.awaitIdle(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(
                    "AsyncPoolWarmer follow-up tasks timed out",
                    trackedExecutor.awaitIdle(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            shadowOf(Looper.getMainLooper()).idle();

            assertNull(trackedExecutor.mFailure.get());
            assertTrue("Expected off-thread view creations", created.get() > 0);
            assertEquals(
                    "Every created row must be either taken or cleanly released on main",
                    created.get(),
                    taken + released.get());

            // Post-close warm() must be a clean no-op.
            final int createdAfterClose = created.get();
            warmer.warm(pool, factory, 0, 8);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(createdAfterClose, created.get());
        } finally {
            allowReturn.countDown();
            warmer.close();
            pool.close();
            shutdownPool(workers);
        }
    }

    // -------------------------------------------------------------------------
    // 4. WorkingRangeTracker Rapid Oscillation & Concurrent Cancel/Close Stress
    // -------------------------------------------------------------------------

    @Test
    public void workingRangeTrackerRapidOscillationAndConcurrentCancelCloseStress()
            throws Exception {
        final ExecutorService mediaWorkers = Executors.newFixedThreadPool(6);
        final ExecutorService churnThreads = Executors.newFixedThreadPool(4);
        final AtomicReference<Throwable> failure = new AtomicReference<>();

        try {
            final WorkingRangeTracker tracker =
                    new WorkingRangeTracker(
                            new WorkingRangeSpec.Builder()
                                    .preloadLeadingScreens(2.0f)
                                    .displayLeadingScreens(1.0f)
                                    .trailingScreens(0.5f)
                                    .build());
            final Handler mainHandler = new Handler(Looper.getMainLooper());
            final ConcurrentHashMap<Integer, Future<?>> activePrefetches =
                    new ConcurrentHashMap<>();
            final ConcurrentLinkedQueue<WorkingRangeSubscription> dynamicSubscriptions =
                    new ConcurrentLinkedQueue<>();
            final AtomicInteger enteredCount = new AtomicInteger(0);
            final AtomicInteger exitedCount = new AtomicInteger(0);

            // Primary observer launching & cancelling real multi-threaded tasks on enter/exit.
            final WorkingRangeSubscription primarySub =
                    tracker.subscribe(
                            new OnWorkingRangeListener() {
                                @Override
                                public void onWorkingRangeChanged(
                                        @NonNull final View host,
                                        @NonNull final WorkingRangeSnapshot snapshot) {
                                    assertTrue(snapshot.getScrollDirection() >= -1);
                                    assertTrue(snapshot.getScrollDirection() <= 1);
                                }

                                @Override
                                public void onItemEnteredRange(
                                        final int position, @NonNull final WorkingRangeTier tier) {
                                    enteredCount.incrementAndGet();
                                    final Future<?> future =
                                            mediaWorkers.submit(() -> {
                                                // Simulate lightweight background prefetch.
                                                if (Thread.currentThread().isInterrupted()) {
                                                    return;
                                                }
                                                Math.sin(position);
                                            });
                                    final Future<?> prior = activePrefetches.put(position, future);
                                    if (prior != null) {
                                        prior.cancel(true);
                                    }
                                }

                                @Override
                                public void onItemExitedRange(
                                        final int position, @NonNull final WorkingRangeTier tier) {
                                    exitedCount.incrementAndGet();
                                    final Future<?> running = activePrefetches.remove(position);
                                    if (running != null) {
                                        running.cancel(true);
                                    }
                                }
                            });

            // 4 background threads schedule rapid dynamic subscribe + self-closing churn on main.
            final CountDownLatch churnDone = new CountDownLatch(4);
            for (int t = 0; t < 4; t++) {
                churnThreads.execute(() -> {
                    try {
                        for (int i = 0; i < 40; i++) {
                            mainHandler.post(() -> {
                                final AtomicReference<WorkingRangeSubscription> ref =
                                        new AtomicReference<>();
                                final WorkingRangeSubscription sub =
                                        tracker.subscribe(
                                                new OnWorkingRangeListener() {
                                                    private int mEvents;

                                                    @Override
                                                    public void onWorkingRangeChanged(
                                                            @NonNull final View host,
                                                            @NonNull
                                                                    final WorkingRangeSnapshot
                                                                            snapshot) {
                                                        if (++mEvents >= 2) {
                                                            final WorkingRangeSubscription s =
                                                                    ref.get();
                                                            if (s != null) {
                                                                s.close();
                                                            }
                                                        }
                                                    }
                                                });
                                ref.set(sub);
                                dynamicSubscriptions.add(sub);
                            });
                            if ((i & 1) == 0) {
                                mainHandler.post(() -> {
                                    final WorkingRangeSubscription old =
                                            dynamicSubscriptions.poll();
                                    if (old != null) {
                                        old.close();
                                    }
                                });
                            }
                            Thread.yield();
                        }
                    } catch (final Throwable error) {
                        failure.compareAndSet(null, error);
                    } finally {
                        churnDone.countDown();
                    }
                });
            }

            // Main thread rapidly oscillates forward, reverse, wraparound, thermal tiers, & empty.
            final ThermalGovernor.Tier[] tiers = {
                ThermalGovernor.Tier.NOMINAL,
                ThermalGovernor.Tier.MODERATE,
                ThermalGovernor.Tier.SEVERE
            };
            final int itemCount = 200;
            for (int step = 0; step < 500; step++) {
                final boolean circular = (step % 3) == 0;
                final int direction = (step % 2 == 0) ? 1 : -1;
                final ThermalGovernor.Tier tier = tiers[step % tiers.length];
                if (step % 50 == 49) {
                    tracker.clear(mParent);
                } else {
                    final int first = (step * 7) % itemCount;
                    final int last =
                            circular ? (first + 5) % itemCount : Math.min(itemCount - 1, first + 5);
                    tracker.update(
                            mParent, tier, first, last, itemCount, 600, 100, direction, first, last,
                            circular);
                }
                if ((step & 3) == 0) {
                    shadowOf(Looper.getMainLooper()).idle();
                }
            }

            assertTrue(
                    "Churn threads timed out", churnDone.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            shadowOf(Looper.getMainLooper()).idle();

            // Clear ranges and close every subscription cleanly.
            tracker.clear(mParent);
            primarySub.close();
            WorkingRangeSubscription leftover;
            while ((leftover = dynamicSubscriptions.poll()) != null) {
                leftover.close();
            }

            // Cancel any remaining in-flight media tasks cleanly.
            for (final Future<?> future : activePrefetches.values()) {
                future.cancel(true);
            }
            activePrefetches.clear();

            assertNull("Unexpected churn failure: " + failure.get(), failure.get());
            assertEquals(0, tracker.subscriberCount());
            assertTrue(tracker.isEmpty());
            assertTrue("Expected enter callbacks during oscillation", enteredCount.get() > 0);
            assertTrue("Expected exit callbacks during oscillation", exitedCount.get() > 0);
        } finally {
            shutdownPool(churnThreads);
            shutdownPool(mediaWorkers);
        }
    }

    // -------------------------------------------------------------------------
    // Helpers & Fixtures
    // -------------------------------------------------------------------------

    private static void verifyAdapterConsistency(
            final VersionedAsyncAdapter adapter, final AtomicInteger lastVersion) {
        final int count = adapter.getCount();
        if (count == 0) {
            return;
        }
        final int version = adapter.getItem(0).mVersion;
        final int previous = lastVersion.get();
        assertTrue(
                "Published version must never regress: saw " + version + " after " + previous,
                version >= previous);
        lastVersion.set(version);
        for (int index = 0; index < count; index++) {
            final VersionedItem item = adapter.getItem(index);
            assertEquals(
                    "All items in a published snapshot must share the same version",
                    version,
                    item.mVersion);
            assertEquals(index, adapter.positionForStableId(item.mId));
        }
    }

    private static List<VersionedItem> buildItems(
            final int version, final int count, final long baseId) {
        final List<VersionedItem> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new VersionedItem(baseId + i, version, "v" + version + "-item-" + i));
        }
        return Collections.unmodifiableList(list);
    }

    private static void shutdownPool(final ExecutorService pool) {
        pool.shutdownNow();
        try {
            pool.awaitTermination(5L, TimeUnit.SECONDS);
        } catch (final InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class TrackingExecutor implements Executor {
        private final ExecutorService mDelegate;
        private final AtomicInteger mInFlight = new AtomicInteger(0);
        final AtomicReference<Throwable> mFailure = new AtomicReference<>();

        TrackingExecutor(final ExecutorService delegate) {
            mDelegate = delegate;
        }

        @Override
        public void execute(final Runnable command) {
            mInFlight.incrementAndGet();
            try {
                mDelegate.execute(() -> {
                    try {
                        command.run();
                    } catch (final Throwable t) {
                        mFailure.compareAndSet(null, t);
                    } finally {
                        mInFlight.decrementAndGet();
                    }
                });
            } catch (final RuntimeException | Error failure) {
                mInFlight.decrementAndGet();
                throw failure;
            }
        }

        boolean awaitIdle(final long timeout, final TimeUnit unit) throws InterruptedException {
            final long deadline = System.nanoTime() + unit.toNanos(timeout);
            while (mInFlight.get() > 0) {
                if (System.nanoTime() >= deadline) {
                    return false;
                }
                Thread.sleep(2L);
            }
            return true;
        }
    }

    private static final class VersionedItem {
        final long mId;
        final int mVersion;
        final String mLabel;

        VersionedItem(final long id, final int version, final String label) {
            mId = id;
            mVersion = version;
            mLabel = label;
        }
    }

    private static class VersionedAsyncAdapter extends AsyncListAdapter<VersionedItem> {
        VersionedAsyncAdapter(final Executor worker) {
            super(worker);
        }

        @Override
        protected long getStableId(final VersionedItem item) {
            return item.mId;
        }

        @Override
        protected boolean areContentsTheSame(
                final VersionedItem previous, final VersionedItem next) {
            return previous.mVersion == next.mVersion && previous.mLabel.equals(next.mLabel);
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView != null ? convertView : new View(parent.getContext());
        }
    }

    private static final class PreparedPayload {
        final int mGeneration;
        final int mPosition;

        PreparedPayload(final int generation, final int position) {
            mGeneration = generation;
            mPosition = position;
        }
    }

    private static final class StagedTrackedView extends View {
        int mBoundGeneration;
        int mBoundPosition = -1;
        PreparedPayload mPreparedPayload;

        StagedTrackedView(final Context context) {
            super(context);
        }
    }

    private static final class ConcurrentStagedAdapter extends BaseAdapter
            implements StagedAdapter {
        private final int mGeneration;
        private final int mCount;
        private final boolean mThrowOnEleventh;

        ConcurrentStagedAdapter(
                final int generation, final int count, final boolean throwOnEleventh) {
            mGeneration = generation;
            mCount = count;
            mThrowOnEleventh = throwOnEleventh;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return (long) mGeneration * 10_000L + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public boolean supportsAsyncPreparation() {
            return true;
        }

        @Override
        public Object prepareItem(final int position) {
            if (mThrowOnEleventh && position % 11 == 0) {
                throw new IllegalStateException("Injected worker failure at " + position);
            }
            if ((position & 1) == 0) {
                Thread.yield();
            }
            return new PreparedPayload(mGeneration, position);
        }

        @NonNull
        @Override
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            return new StagedTrackedView(context);
        }

        @Override
        public void bindView(
                final int position, @NonNull final View view, @NonNull final ViewGroup parent) {
            bindView(position, view, parent, null);
        }

        @Override
        public void bindView(
                final int position,
                @NonNull final View view,
                @NonNull final ViewGroup parent,
                final Object prepared) {
            final StagedTrackedView row = (StagedTrackedView) view;
            row.mBoundGeneration = mGeneration;
            row.mBoundPosition = position;
            row.mPreparedPayload =
                    prepared instanceof PreparedPayload ? (PreparedPayload) prepared : null;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view =
                    convertView != null ? convertView : createView(parent.getContext(), parent, 0);
            bindView(position, view, parent);
            return view;
        }
    }

    private static final class LifecycleTrackedRow extends View implements RowLifecycle {
        private final AtomicInteger mReleased;
        private final AtomicBoolean mFinished = new AtomicBoolean(false);

        LifecycleTrackedRow(final Context context, final AtomicInteger released) {
            super(context);
            mReleased = released;
        }

        @Override
        public void onRowReleased() {
            finish();
            mReleased.incrementAndGet();
        }

        void finish() {
            assertTrue("Row retired off main", Looper.myLooper() == Looper.getMainLooper());
            assertTrue("Row taken or released twice", mFinished.compareAndSet(false, true));
        }
    }
}
