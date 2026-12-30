// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.AbstractList;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.Test;

/**
 * Pure-JVM deterministic 10,000-step fuzzer and regression suite for {@link ListDiffEngine} and
 * {@link AsyncSubmissionMachine} (zero Robolectric, zero threads, &lt; 200 ms).
 */
public final class AsyncListAdapterFuzzTest {
    private static final long[] SEEDS =
            new long[] {
                0x50415243484D454EL,
                0x1337C0DECAFEBABEL,
                0x9E3779B97F4A7C15L,
                0xBF58476D1CE4E5B9L,
                0x94D049BB133111EBL
            };
    private static final int STEPS_PER_SEED = 2_000;

    @Test
    public void callbacksCanKeepReplacingEachOtherWithoutGrowingTheStackOrTheWorkerQueue() {
        final ManualExecutor worker = new ManualExecutor();
        final ManualMain main = new ManualMain();
        final AsyncSubmissionMachine<FuzzItem> machine =
                new AsyncSubmissionMachine<>(
                        worker, main, new ItemDifferImpl(), new RecordingSink());
        // The two producers alternate. Superseding row 1 queues row 3, which supersedes row 2.
        final int last = 10_001;
        final int[] deliveries = new int[last];
        class Producer {
            void submit(final int id) {
                machine.submitList(
                        Collections.singletonList(new FuzzItem(id, 1)),
                        outcome -> {
                            deliveries[id - 1]++;
                            if (id == last) {
                                assertThat(outcome)
                                        .isEqualTo(AsyncSubmissionMachine.OUTCOME_COMMITTED);
                            } else {
                                assertThat(outcome)
                                        .isEqualTo(AsyncSubmissionMachine.OUTCOME_SUPERSEDED);
                                if (id + 2 <= last) submit(id + 2);
                            }
                        });
            }
        }
        final Producer producer = new Producer();
        producer.submit(1);
        producer.submit(2);
        assertThat(worker.mQueue).hasSize(1);
        worker.runNext();
        assertThat(main.mQueue).hasSize(1);
        main.runNext();
        assertThat(deliveries).containsOnly(1);
        assertThat(machine.getCount()).isOne();
        assertThat(machine.getItem(0).mId).isEqualTo(last);
        assertThat(worker.isEmpty()).isTrue();
        assertThat(main.isEmpty()).isTrue();
    }

    @Test
    public void aCallbackCanReplaceAnExecutorsNestedRequestUnlessItsOwnWorkerIsRejected() {
        for (final boolean reject : new boolean[] {false, true}) {
            final ManualMain main = new ManualMain();
            final ManualExecutor worker = new ManualExecutor();
            final AtomicReference<Runnable> nested = new AtomicReference<>();
            final Executor executor =
                    task -> {
                        worker.execute(task);
                        worker.runNext();
                        final Runnable submit = nested.getAndSet(null);
                        if (submit != null) submit.run();
                    };
            final RecordingSink sink = new RecordingSink();
            final AsyncSubmissionMachine<FuzzItem> machine =
                    new AsyncSubmissionMachine<>(executor, main, new ItemDifferImpl(), sink);
            final List<Long> published = new ArrayList<>();
            sink.mOnPublished = () -> published.add(machine.getItem(0).mId);
            final RecordingOutcome first = new RecordingOutcome();
            final RecordingOutcome second = new RecordingOutcome();
            final RecordingOutcome fromExecutor = new RecordingOutcome();
            final RecordingOutcome fromListener = new RecordingOutcome();
            machine.submitList(
                    Collections.singletonList(new FuzzItem(1, 1)),
                    outcome -> {
                        first.onOutcome(outcome);
                        worker.mRejectNext = reject;
                        final Runnable submit =
                                () ->
                                        machine.submitList(
                                                Collections.singletonList(new FuzzItem(4, 1)),
                                                fromListener);
                        if (reject) {
                            assertThatThrownBy(submit::run)
                                    .isInstanceOf(RejectedExecutionException.class);
                        } else {
                            submit.run();
                        }
                    });
            nested.set(() ->
                    machine.submitList(
                            Collections.singletonList(new FuzzItem(3, 1)), fromExecutor));
            machine.submitList(Collections.singletonList(new FuzzItem(2, 1)), second);
            main.runAll();
            assertThat(first.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_SUPERSEDED);
            assertThat(second.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_SUPERSEDED);
            assertThat(fromExecutor.mOutcomes)
                    .containsExactly(
                            reject
                                    ? AsyncSubmissionMachine.OUTCOME_COMMITTED
                                    : AsyncSubmissionMachine.OUTCOME_SUPERSEDED);
            assertThat(fromListener.mOutcomes)
                    .containsExactly(
                            reject
                                    ? AsyncSubmissionMachine.OUTCOME_REJECTED
                                    : AsyncSubmissionMachine.OUTCOME_COMMITTED);
            assertThat(published).containsExactly(reject ? 3L : 4L);
        }
    }

    @Test
    public void nestedBurstOnInlineWorkerBoundsComparisonsAndResolvesEachListener() {
        final ManualMain main = new ManualMain();
        final AtomicReference<Runnable> nested = new AtomicReference<>();
        final Executor worker =
                task -> {
                    task.run();
                    final Runnable callback = nested.getAndSet(null);
                    if (callback != null) callback.run();
                };
        final AsyncSubmissionMachine<FuzzItem> machine =
                new AsyncSubmissionMachine<>(
                        worker, main, new ItemDifferImpl(), new RecordingSink());
        final List<RecordingOutcome> outcomes = new ArrayList<>();
        nested.set(() -> {
            for (int i = 1; i <= 1000; i++) {
                final RecordingOutcome listener = new RecordingOutcome();
                outcomes.add(listener);
                machine.submitList(Collections.singletonList(new FuzzItem(i, 1)), listener);
            }
        });
        machine.submitList(Collections.singletonList(new FuzzItem(0, 1)), null);
        // Initial comparison, one fresh execution attempt, and the latest replacement.
        assertThat(main.mQueue.size()).isLessThanOrEqualTo(3);
        main.runAll();
        for (int i = 0; i < 999; i++) {
            assertThat(outcomes.get(i).mOutcomes)
                    .containsExactly(AsyncSubmissionMachine.OUTCOME_SUPERSEDED);
        }
        assertThat(outcomes.get(999).mOutcomes)
                .containsExactly(AsyncSubmissionMachine.OUTCOME_COMMITTED);
        assertThat(machine.getItem(0).mId).isEqualTo(1000);
    }

    @Test
    public void nestedRejectionCannotLoseAnEmptyCommitOrPublishedOutcome() {
        for (final boolean clear : new boolean[] {true, false}) {
            final ManualMain main = new ManualMain();
            final ManualExecutor worker = new ManualExecutor();
            final RecordingSink sink = new RecordingSink();
            final AsyncSubmissionMachine<FuzzItem> machine =
                    new AsyncSubmissionMachine<>(worker, main, new ItemDifferImpl(), sink);
            final RecordingOutcome original = new RecordingOutcome();
            final RecordingOutcome committed = new RecordingOutcome();
            final RecordingOutcome rejected = new RecordingOutcome();
            final Runnable reject =
                    () -> {
                        worker.mRejectNext = true;
                        machine.submitList(Collections.singletonList(new FuzzItem(2, 1)), rejected);
                    };
            if (clear) {
                machine.submitList(
                        Collections.singletonList(new FuzzItem(1, 1)),
                        outcome -> {
                            original.onOutcome(outcome);
                            reject.run();
                        });
                worker.runAll();
                assertThatThrownBy(() -> machine.submitList(null, committed))
                        .isInstanceOf(RejectedExecutionException.class);
                assertThat(original.mOutcomes)
                        .containsExactly(AsyncSubmissionMachine.OUTCOME_SUPERSEDED);
            } else {
                sink.mOnPublished = reject;
                machine.submitList(Collections.singletonList(new FuzzItem(1, 1)), committed);
                worker.runAll();
                assertThatThrownBy(main::runAll).isInstanceOf(RejectedExecutionException.class);
            }
            main.runAll();
            assertThat(machine.getCount()).isEqualTo(clear ? 0 : 1);
            assertThat(committed.mOutcomes)
                    .containsExactly(AsyncSubmissionMachine.OUTCOME_COMMITTED);
            assertThat(rejected.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_REJECTED);
        }
    }

    @Test
    public void reentryWhileCopyingTheSourceListPreservesCallOrder() {
        final ManualMain main = new ManualMain();
        final AsyncSubmissionMachine<FuzzItem> machine =
                new AsyncSubmissionMachine<>(
                        Runnable::run, main, new ItemDifferImpl(), new RecordingSink());
        final RecordingOutcome outer = new RecordingOutcome();
        final RecordingOutcome inner = new RecordingOutcome();
        final List<FuzzItem> source =
                new AbstractList<FuzzItem>() {
                    @Override
                    public int size() {
                        return 1;
                    }

                    @Override
                    public FuzzItem get(final int index) {
                        machine.submitList(Collections.singletonList(new FuzzItem(2, 1)), inner);
                        return new FuzzItem(1, 1);
                    }
                };
        machine.submitList(source, outer);
        main.runAll();
        assertThat(machine.getItem(0).mId).isEqualTo(2);
        assertThat(outer.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_SUPERSEDED);
        assertThat(inner.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_COMMITTED);
    }

    @Test
    public void completionDispatchedInsideExecuteWaitsForWorkerAcceptance() {
        final ManualMain main = new ManualMain();
        final Executor worker =
                task -> {
                    task.run();
                    main.runAll();
                };
        final AsyncSubmissionMachine<FuzzItem> machine =
                new AsyncSubmissionMachine<>(
                        worker, main, new ItemDifferImpl(), new RecordingSink());
        final RecordingOutcome listener = new RecordingOutcome();
        machine.submitList(Collections.singletonList(new FuzzItem(1, 1)), listener);
        assertThat(listener.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_COMMITTED);
        assertThat(machine.getItem(0).mId).isEqualTo(1);
    }

    @Test
    public void completionBetweenCoalescedSubmissionsCannotPublishOrRejectTheStaleList() {
        for (final boolean duplicate : new boolean[] {false, true}) {
            final ManualMain main = new ManualMain();
            final RecordingSink sink = new RecordingSink();
            final AtomicReference<Consumer<Runnable>> action = new AtomicReference<>();
            final Executor executor =
                    task -> {
                        final Consumer<Runnable> nested = action.getAndSet(null);
                        if (nested == null) task.run();
                        else nested.accept(task);
                    };
            final AsyncSubmissionMachine<FuzzItem> machine =
                    new AsyncSubmissionMachine<>(executor, main, new ItemDifferImpl(), sink);
            final RecordingOutcome outer = new RecordingOutcome();
            final RecordingOutcome middle = new RecordingOutcome();
            final RecordingOutcome last = new RecordingOutcome();
            final List<Long> published = new ArrayList<>();
            sink.mOnPublished = () -> published.add(machine.getItem(0).mId);
            action.set(task -> {
                machine.submitList(Collections.singletonList(new FuzzItem(2, 1)), middle);
                task.run();
                main.runAll();
                machine.submitList(Collections.singletonList(new FuzzItem(3, 1)), last);
            });
            final FuzzItem first = new FuzzItem(1, 1);
            machine.submitList(
                    duplicate ? Arrays.asList(first, first) : Collections.singletonList(first),
                    outer);
            main.runAll();
            assertThat(published).containsExactly(3L);
            assertThat(sink.mDuplicateCount).isZero();
            assertThat(outer.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_SUPERSEDED);
            assertThat(middle.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_SUPERSEDED);
            assertThat(last.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_COMMITTED);
        }
    }

    @Test
    public void rejectionOfDeferredWorkerDoesNotStrandTheNextRequest() {
        checkDeferredRejection(false);
        checkDeferredRejection(true);
    }

    private static void checkDeferredRejection(final boolean listenerThrows) {
        final ManualMain main = new ManualMain();
        final ManualExecutor queue = new ManualExecutor();
        final AtomicReference<Runnable> action = new AtomicReference<>();
        final Executor executor =
                task -> {
                    final Runnable nested = action.getAndSet(null);
                    if (nested != null) {
                        task.run();
                        nested.run();
                    } else {
                        queue.execute(task);
                    }
                };
        final AsyncSubmissionMachine<FuzzItem> machine =
                new AsyncSubmissionMachine<>(
                        executor, main, new ItemDifferImpl(), new RecordingSink());
        final RecordingOutcome first = new RecordingOutcome();
        final RecordingOutcome rejected = new RecordingOutcome();
        final RecordingOutcome last = new RecordingOutcome();
        action.set(() -> {
            queue.mRejectNext = true;
            machine.submitList(
                    Collections.singletonList(new FuzzItem(2, 1)),
                    outcome -> {
                        rejected.onOutcome(outcome);
                        if (listenerThrows) throw new IllegalStateException("callback failed");
                    });
            machine.submitList(Collections.singletonList(new FuzzItem(3, 1)), last);
        });
        final Runnable submit =
                () -> machine.submitList(Collections.singletonList(new FuzzItem(1, 1)), first);
        if (listenerThrows) {
            assertThatThrownBy(submit::run)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("callback failed");
        } else {
            submit.run();
        }
        queue.runAll();
        main.runAll();
        assertThat(first.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_SUPERSEDED);
        assertThat(rejected.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_REJECTED);
        assertThat(last.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_COMMITTED);
        assertThat(machine.getItem(0).mId).isEqualTo(3L);
    }

    @Test
    public void reentrantExecutorKeepsTheNewestSubmissionAndBothOutcomes() {
        for (final boolean inline : new boolean[] {true, false}) {
            final ManualExecutor queue = new ManualExecutor();
            final ManualMain main = new ManualMain();
            final AtomicReference<Runnable> action = new AtomicReference<>();
            final Executor executor =
                    task -> {
                        if (inline) task.run();
                        else queue.execute(task);
                        final Runnable nested = action.getAndSet(null);
                        if (nested != null) nested.run();
                    };
            final AsyncSubmissionMachine<FuzzItem> machine =
                    new AsyncSubmissionMachine<>(
                            executor, main, new ItemDifferImpl(), new RecordingSink());
            final RecordingOutcome outer = new RecordingOutcome();
            final RecordingOutcome inner = new RecordingOutcome();
            action.set(
                    () -> machine.submitList(Collections.singletonList(new FuzzItem(2, 1)), inner));
            machine.submitList(Collections.singletonList(new FuzzItem(1, 1)), outer);
            assertThat(queue.mQueue).hasSize(inline ? 0 : 1);
            queue.runAll();
            main.runAll();
            assertThat(machine.getCount()).isEqualTo(1);
            assertThat(machine.getItem(0).mId).isEqualTo(2L);
            assertThat(outer.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_SUPERSEDED);
            assertThat(inner.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_COMMITTED);
        }
    }

    @Test
    public void emptySupersessionReleasesTheListButReusesTheQueuedWorker() {
        final ManualExecutor worker = new ManualExecutor();
        final ManualMain main = new ManualMain();
        final AsyncSubmissionMachine<FuzzItem> machine =
                new AsyncSubmissionMachine<>(
                        worker, main, new ItemDifferImpl(), new RecordingSink());
        for (int id = 1; id <= 1_000; id++) {
            final RecordingOutcome first = new RecordingOutcome();
            final RecordingOutcome clear = new RecordingOutcome();
            machine.submitList(Collections.singletonList(new FuzzItem(id, 1)), first);
            machine.submitList(null, clear);
            assertThat(first.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_SUPERSEDED);
            assertThat(clear.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_COMMITTED);
        }
        final RecordingOutcome last = new RecordingOutcome();
        machine.submitList(Collections.singletonList(new FuzzItem(1001, 1)), last);
        assertThat(worker.mQueue).hasSize(1);
        worker.runAll();
        main.runAll();
        assertThat(last.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_COMMITTED);
        assertThat(machine.getItem(0).mId).isEqualTo(1001L);
    }

    @Test
    public void rejectingAfterReentryCannotStrandAnAcceptedNestedList() {
        final ManualExecutor worker = new ManualExecutor();
        final ManualMain main = new ManualMain();
        final AtomicReference<Runnable> action = new AtomicReference<>();
        final Executor executor =
                task -> {
                    final Runnable nested = action.getAndSet(null);
                    if (nested == null) {
                        worker.execute(task);
                    } else {
                        nested.run();
                        throw new RejectedExecutionException();
                    }
                };
        final AsyncSubmissionMachine<FuzzItem> machine =
                new AsyncSubmissionMachine<>(
                        executor, main, new ItemDifferImpl(), new RecordingSink());
        final RecordingOutcome rejected = new RecordingOutcome();
        final RecordingOutcome nested = new RecordingOutcome();
        action.set(() -> machine.submitList(Collections.singletonList(new FuzzItem(2, 1)), nested));
        assertThatThrownBy(() ->
                        machine.submitList(Collections.singletonList(new FuzzItem(1, 1)), rejected))
                .isInstanceOf(RejectedExecutionException.class);
        worker.runAll();
        main.runAll();
        assertThat(rejected.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_REJECTED);
        assertThat(nested.mOutcomes).containsExactly(AsyncSubmissionMachine.OUTCOME_COMMITTED);
        assertThat(machine.getItem(0).mId).isEqualTo(2L);
    }

    @Test
    public void differenceMapPositionAndPayloadAt_areBoundsCheckedForAllIndices() {
        final ListDiffEngine.Difference emptyToPopulated = new ListDiffEngine.Difference(0, 100);
        assertThat(emptyToPopulated.mapPosition(-1)).isEqualTo(ListDiffEngine.INVALID_POSITION);
        assertThat(emptyToPopulated.mapPosition(0)).isEqualTo(ListDiffEngine.INVALID_POSITION);
        assertThat(emptyToPopulated.mapPosition(50)).isEqualTo(ListDiffEngine.INVALID_POSITION);
        assertThat(emptyToPopulated.mapPosition(Integer.MAX_VALUE))
                .isEqualTo(ListDiffEngine.INVALID_POSITION);

        assertThat(emptyToPopulated.payloadAt(-1)).isSameAs(AdapterUpdate.UNCHANGED);
        assertThat(emptyToPopulated.payloadAt(0)).isSameAs(AdapterUpdate.UNCHANGED);
        assertThat(emptyToPopulated.payloadAt(99)).isSameAs(AdapterUpdate.UNCHANGED);
        assertThat(emptyToPopulated.payloadAt(100)).isSameAs(AdapterUpdate.UNCHANGED);
        assertThat(emptyToPopulated.payloadAt(Integer.MAX_VALUE)).isSameAs(AdapterUpdate.UNCHANGED);
    }

    @Test
    public void boundedEvictionPrepend_detectsPrefixShiftWhileRejectingRotationsAndEdits() {
        final ItemDifferImpl differ = new ItemDifferImpl();
        final NeverCancelled notCancelled = new NeverCancelled();

        final List<FuzzItem> base =
                Arrays.asList(
                        new FuzzItem(10, 1),
                        new FuzzItem(11, 1),
                        new FuzzItem(12, 1),
                        new FuzzItem(13, 1));
        final Map<Long, Integer> basePos =
                ListDiffEngine.computeDiff(
                                Collections.<FuzzItem>emptyList(),
                                Collections.<Long, Integer>emptyMap(),
                                base,
                                differ,
                                notCancelled)
                        .mNextPositions;

        // 1. Bounded-eviction prepend keeping nextSize == oldSize (prepend 2, evict tail 2).
        final List<FuzzItem> boundedPrepend =
                Arrays.asList(
                        new FuzzItem(8, 1),
                        new FuzzItem(9, 1),
                        new FuzzItem(10, 1),
                        new FuzzItem(11, 1));
        final ListDiffEngine.DiffResult bounded =
                ListDiffEngine.computeDiff(base, basePos, boundedPrepend, differ, notCancelled);
        assertThat(bounded.mDifference.prependedCount()).isEqualTo(2);

        // 2. Prepend 2 + evict 1 (nextSize = 5 > oldSize = 4, still < oldSize + delta = 6).
        final List<FuzzItem> partialEvictPrepend =
                Arrays.asList(
                        new FuzzItem(8, 1),
                        new FuzzItem(9, 1),
                        new FuzzItem(10, 1),
                        new FuzzItem(11, 1),
                        new FuzzItem(12, 1));
        final ListDiffEngine.DiffResult partialEvict =
                ListDiffEngine.computeDiff(
                        base, basePos, partialEvictPrepend, differ, notCancelled);
        assertThat(partialEvict.mDifference.prependedCount()).isEqualTo(2);

        // 3. Rotation [10, 11, 12, 13] -> [12, 13, 10, 11] MUST NOT false-positive as prepend!
        final List<FuzzItem> rotated =
                Arrays.asList(
                        new FuzzItem(12, 1),
                        new FuzzItem(13, 1),
                        new FuzzItem(10, 1),
                        new FuzzItem(11, 1));
        final ListDiffEngine.DiffResult rotatedResult =
                ListDiffEngine.computeDiff(base, basePos, rotated, differ, notCancelled);
        assertThat(rotatedResult.mDifference.prependedCount()).isZero();

        // 4. Prepend with modified content MUST report prependedCount == 0.
        final List<FuzzItem> contentEdited =
                Arrays.asList(
                        new FuzzItem(8, 1),
                        new FuzzItem(9, 1),
                        new FuzzItem(10, 99),
                        new FuzzItem(11, 1));
        final ListDiffEngine.DiffResult editedResult =
                ListDiffEngine.computeDiff(base, basePos, contentEdited, differ, notCancelled);
        assertThat(editedResult.mDifference.prependedCount()).isZero();
    }

    @Test
    public void rejectedSubmissionDuringInFlightWorkerDiff_doesNotAbortOrOrphanEarlierListener() {
        final ManualExecutor worker = new ManualExecutor();
        final ManualMain main = new ManualMain();
        final RecordingSink sink = new RecordingSink();
        final boolean[] injectedReject = new boolean[1];
        final RecordingOutcome firstOutcome = new RecordingOutcome();
        final RecordingOutcome rejectedOutcome = new RecordingOutcome();
        final AtomicReference<AsyncSubmissionMachine<FuzzItem>> machineHolder =
                new AtomicReference<>();

        final ListDiffEngine.ItemDiffer<FuzzItem> racingDiffer =
                new ListDiffEngine.ItemDiffer<FuzzItem>() {
                    @Override
                    public long getStableId(final FuzzItem item) {
                        // Simulate main thread submitting a new list that gets rejected by the
                        // worker WHILE Compare(N) is mid-loop!
                        if (!injectedReject[0] && item.mId == 1L) {
                            injectedReject[0] = true;
                            worker.mRejectNext = true;
                            assertThatThrownBy(() ->
                                            machineHolder
                                                    .get()
                                                    .submitList(
                                                            Collections.singletonList(
                                                                    new FuzzItem(99L, 1)),
                                                            rejectedOutcome))
                                    .isInstanceOf(RejectedExecutionException.class);
                        }
                        return item.mId;
                    }

                    @Override
                    public boolean areContentsTheSame(
                            final FuzzItem previous, final FuzzItem next) {
                        return previous.mVersion == next.mVersion;
                    }

                    @Override
                    public Object getChangePayload(final FuzzItem previous, final FuzzItem next) {
                        return next.mVersion;
                    }
                };

        final AsyncSubmissionMachine<FuzzItem> machine =
                new AsyncSubmissionMachine<>(worker, main, racingDiffer, sink);
        machineHolder.set(machine);

        // Submit list N and run Compare(N): mid-diff, submit(N+1) throws
        // RejectedExecutionException.
        machine.submitList(Arrays.asList(new FuzzItem(1L, 1), new FuzzItem(2L, 1)), firstOutcome);
        worker.runAll();
        main.runAll();

        // Rejected submission received REJECTED; in-flight Compare(N) was NOT aborted and
        // COMMITTED!
        assertThat(rejectedOutcome.mOutcomes)
                .containsExactly(AsyncSubmissionMachine.OUTCOME_REJECTED);
        assertThat(firstOutcome.mOutcomes)
                .containsExactly(AsyncSubmissionMachine.OUTCOME_COMMITTED);
        assertThat(machine.getCount()).isEqualTo(2);
        assertThat(machine.getItem(0).mId).isEqualTo(1L);
        assertThat(machine.getItem(1).mId).isEqualTo(2L);
    }

    @Test
    public void tenThousandStepDeterministicFuzz_preservesSingleOutcomeAndBoundsInvariants() {
        final String seedOverride = System.getProperty("parchment.fuzz.seed");
        final long[] seeds =
                seedOverride != null
                        ? new long[] {Long.parseUnsignedLong(seedOverride, 16)}
                        : SEEDS;
        final int steps = Integer.getInteger("parchment.fuzz.steps", STEPS_PER_SEED);

        for (int s = 0; s < seeds.length; s++) {
            runSeed(seeds[s], steps);
        }
    }

    private static void runSeed(final long seed, final int steps) {
        final SplitMix64 rng = new SplitMix64(seed);
        final ManualExecutor worker = new ManualExecutor();
        final ManualMain main = new ManualMain();
        final RecordingSink sink = new RecordingSink();
        final ItemDifferImpl differ = new ItemDifferImpl();
        final AsyncSubmissionMachine<FuzzItem> machine =
                new AsyncSubmissionMachine<>(worker, main, differ, sink);

        final List<RecordingOutcome> allListeners = new ArrayList<>();
        List<FuzzItem> latestExpectedValid = Collections.emptyList();
        boolean latestWasDuplicate = false;
        long nextUniqueId = 1L;

        for (int step = 0; step < steps; step++) {
            final int op = rng.nextInt(10);
            if (op < 5) {
                // Submit a new snapshot (empty, prepend, bounded prepend, edit, duplicate, or
                // random).
                final int kind = rng.nextInt(7);
                final List<FuzzItem> candidate;
                final boolean duplicate;
                if (kind == 0) {
                    candidate = Collections.emptyList();
                    duplicate = false;
                } else if (kind == 1 && !latestExpectedValid.isEmpty()) {
                    // Pure prepend.
                    candidate = new ArrayList<>(latestExpectedValid.size() + 2);
                    candidate.add(new FuzzItem(nextUniqueId++, 1));
                    candidate.add(new FuzzItem(nextUniqueId++, 1));
                    candidate.addAll(latestExpectedValid);
                    duplicate = false;
                } else if (kind == 2 && latestExpectedValid.size() >= 2) {
                    // Bounded-eviction prepend keeping size constant.
                    candidate = new ArrayList<>(latestExpectedValid.size());
                    candidate.add(new FuzzItem(nextUniqueId++, 1));
                    for (int i = 0; i < latestExpectedValid.size() - 1; i++) {
                        candidate.add(latestExpectedValid.get(i));
                    }
                    duplicate = false;
                } else if (kind == 3 && !latestExpectedValid.isEmpty()) {
                    // Content edit on existing item.
                    candidate = new ArrayList<>(latestExpectedValid);
                    final int idx = rng.nextInt(candidate.size());
                    final FuzzItem old = candidate.get(idx);
                    candidate.set(idx, new FuzzItem(old.mId, old.mVersion + 1));
                    duplicate = false;
                } else if (kind == 4) {
                    // Duplicate stable ID snapshot.
                    final long dupId = nextUniqueId++;
                    candidate = Arrays.asList(new FuzzItem(dupId, 1), new FuzzItem(dupId, 2));
                    duplicate = true;
                } else if (kind == 5) {
                    // Identical copy of current expected list.
                    candidate = new ArrayList<>(latestExpectedValid);
                    duplicate = false;
                } else {
                    // Fresh random snapshot of size 1..12.
                    final int size = 1 + rng.nextInt(12);
                    candidate = new ArrayList<>(size);
                    for (int i = 0; i < size; i++) {
                        candidate.add(new FuzzItem(nextUniqueId++, 1 + rng.nextInt(4)));
                    }
                    duplicate = false;
                }

                final boolean rejectWorker = rng.nextInt(8) == 0;
                final RecordingOutcome outcome = new RecordingOutcome();
                allListeners.add(outcome);
                worker.mRejectNext = rejectWorker;
                boolean threw = false;
                try {
                    machine.submitList(candidate, outcome);
                } catch (final RejectedExecutionException expected) {
                    threw = true;
                } finally {
                    worker.mRejectNext = false;
                }
                if (threw) {
                    assertThat(outcome.mOutcomes)
                            .as("seed=%x step=%d rejected outcome", seed, step)
                            .containsExactly(AsyncSubmissionMachine.OUTCOME_REJECTED);
                } else if (!duplicate) {
                    latestExpectedValid = candidate;
                    latestWasDuplicate = false;
                } else {
                    latestWasDuplicate = true;
                }
            } else if (op < 8) {
                worker.runNext();
            } else {
                main.runNext();
            }

            // Bounds-check any freshly published Difference.
            if (sink.mLastDifference != null) {
                final ListDiffEngine.Difference diff = sink.mLastDifference;
                assertThat(diff.mapPosition(-1)).isEqualTo(ListDiffEngine.INVALID_POSITION);
                assertThat(diff.mapPosition(diff.mPositions.length))
                        .isEqualTo(ListDiffEngine.INVALID_POSITION);
                assertThat(diff.mapPosition(diff.mPositions.length + 50))
                        .isEqualTo(ListDiffEngine.INVALID_POSITION);
                assertThat(diff.payloadAt(-1)).isSameAs(AdapterUpdate.UNCHANGED);
                assertThat(diff.payloadAt(diff.mPayloads.length)).isSameAs(AdapterUpdate.UNCHANGED);
                assertThat(diff.payloadAt(diff.mPayloads.length + 50))
                        .isSameAs(AdapterUpdate.UNCHANGED);
            }
        }

        // Drain all queued worker and main tasks to quiescence.
        for (int guard = 0; guard < 100 && (!worker.isEmpty() || !main.isEmpty()); guard++) {
            worker.runAll();
            main.runAll();
        }
        assertThat(worker.isEmpty()).as("seed=%x worker drained", seed).isTrue();
        assertThat(main.isEmpty()).as("seed=%x main drained", seed).isTrue();

        // Invariant 1: Every single submitted listener received EXACTLY ONE terminal outcome.
        for (int i = 0; i < allListeners.size(); i++) {
            assertThat(allListeners.get(i).mOutcomes)
                    .as("seed=%x listener #%d must resolve exactly once", seed, i)
                    .hasSize(1);
        }

        // Invariant 2: Final committed snapshot matches latest valid non-duplicate submission.
        if (!latestWasDuplicate) {
            assertThat(machine.getCount())
                    .as("seed=%x committed count", seed)
                    .isEqualTo(latestExpectedValid.size());
            for (int i = 0; i < latestExpectedValid.size(); i++) {
                final FuzzItem expected = latestExpectedValid.get(i);
                assertThat(machine.getItem(i).mId).isEqualTo(expected.mId);
                assertThat(machine.getItem(i).mVersion).isEqualTo(expected.mVersion);
                assertThat(machine.positionForStableId(expected.mId)).isEqualTo(i);
            }
        }
    }

    private static final class FuzzItem {
        final long mId;
        final int mVersion;

        FuzzItem(final long id, final int version) {
            mId = id;
            mVersion = version;
        }
    }

    private static final class ItemDifferImpl implements ListDiffEngine.ItemDiffer<FuzzItem> {
        @Override
        public long getStableId(final FuzzItem item) {
            return item.mId;
        }

        @Override
        public boolean areContentsTheSame(final FuzzItem previous, final FuzzItem next) {
            return previous.mVersion == next.mVersion;
        }

        @Override
        public Object getChangePayload(final FuzzItem previous, final FuzzItem next) {
            return next.mVersion;
        }
    }

    private static final class NeverCancelled implements ListDiffEngine.CancellationSignal {
        @Override
        public boolean isCancelled() {
            return false;
        }
    }

    private static final class RecordingOutcome implements AsyncSubmissionMachine.OutcomeListener {
        final List<Integer> mOutcomes = new ArrayList<>();

        @Override
        public void onOutcome(final int outcome) {
            mOutcomes.add(outcome);
        }
    }

    private static final class RecordingSink implements AsyncSubmissionMachine.PublishSink {
        ListDiffEngine.Difference mLastDifference;
        int mDuplicateCount;
        Runnable mOnPublished;

        @Override
        public void onSnapshotPublished(final ListDiffEngine.Difference difference) {
            mLastDifference = difference;
            if (mOnPublished != null) mOnPublished.run();
        }

        @Override
        public void onDuplicateIdRejected(final long duplicateId) {
            mDuplicateCount++;
        }
    }

    private static final class ManualExecutor implements Executor {
        private final ArrayDeque<Runnable> mQueue = new ArrayDeque<>();
        boolean mRejectNext;

        @Override
        public void execute(final Runnable command) {
            if (mRejectNext) {
                mRejectNext = false;
                throw new RejectedExecutionException("injected worker rejection");
            }
            mQueue.addLast(command);
        }

        boolean isEmpty() {
            return mQueue.isEmpty();
        }

        void runNext() {
            final Runnable next = mQueue.pollFirst();
            if (next != null) {
                next.run();
            }
        }

        void runAll() {
            while (!mQueue.isEmpty()) {
                mQueue.removeFirst().run();
            }
        }
    }

    private static final class ManualMain implements AsyncSubmissionMachine.MainDispatcher {
        private final ArrayDeque<Runnable> mQueue = new ArrayDeque<>();

        @Override
        public void post(final Runnable task) {
            mQueue.addLast(task);
        }

        boolean isEmpty() {
            return mQueue.isEmpty();
        }

        void runNext() {
            final Runnable next = mQueue.pollFirst();
            if (next != null) {
                next.run();
            }
        }

        void runAll() {
            while (!mQueue.isEmpty()) {
                mQueue.removeFirst().run();
            }
        }
    }

    private static final class SplitMix64 {
        private long mState;

        SplitMix64(final long seed) {
            mState = seed;
        }

        long nextLong() {
            long z = (mState += 0x9E3779B97F4A7C15L);
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            return z ^ (z >>> 31);
        }

        int nextInt(final int bound) {
            return Math.floorMod(nextLong(), bound);
        }
    }
}
