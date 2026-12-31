// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Pure-JVM asynchronous list submission state machine separating main-thread generation allocation
 * ({@code mNextGeneration}) from published active generation ({@code mActiveGeneration}).
 *
 * <p>Because {@code mActiveGeneration} is published only after worker submission succeeds and
 * worker cancellation checks {@code mActiveGeneration > mGeneration}, a worker rejection ({@code
 * RejectedExecutionException}) never causes an already in-flight comparison to abort or orphan its
 * listener.
 *
 * @param <T> immutable item model type
 */
final class AsyncSubmissionMachine<T> {
    static final int OUTCOME_COMMITTED = 0;
    static final int OUTCOME_SUPERSEDED = 1;
    static final int OUTCOME_REJECTED = 2;

    /** Enqueues main-thread completion runnables asynchronously. */
    interface MainDispatcher {
        void post(Runnable task);
    }

    /** Receives exactly one terminal submission outcome on the main thread. */
    interface OutcomeListener {
        void onOutcome(int outcome);
    }

    /** Receives committed snapshots and duplicate-ID rejections on the main thread. */
    interface PublishSink {
        void onSnapshotPublished(ListDiffEngine.Difference difference);

        void onDuplicateIdRejected(long duplicateId);
    }

    private final Executor mWorker;
    private final MainDispatcher mMain;
    private final ListDiffEngine.ItemDiffer<T> mDiffer;
    private final PublishSink mSink;
    private final PendingComparison mPending = new PendingComparison();
    private boolean mSubmitting;
    private boolean mDraining;
    private ArrayDeque<Runnable> mDeferred;
    private Submission mAttempt;
    private Submission mLatest;
    private int mDeferredSubmissions;

    Map<Long, Integer> mPositions = Collections.emptyMap();
    List<T> mItems = Collections.emptyList();

    private long mNextGeneration;
    volatile long mActiveGeneration;
    private OutcomeListener mPendingListener;

    AsyncSubmissionMachine(
            final Executor worker,
            final MainDispatcher main,
            final ListDiffEngine.ItemDiffer<T> differ,
            final PublishSink sink) {
        mWorker = Objects.requireNonNull(worker, "worker");
        mMain = Objects.requireNonNull(main, "main");
        mDiffer = Objects.requireNonNull(differ, "differ");
        mSink = Objects.requireNonNull(sink, "sink");
    }

    void submitList(final List<? extends T> items, final OutcomeListener listener) {
        // Accessing a caller-supplied List may itself call submitList.
        final long generation = ++mNextGeneration;
        final List<T> snapshot =
                items == null || items.isEmpty() ? Collections.emptyList() : new ArrayList<>(items);
        if (mSubmitting) {
            defer(snapshot, listener, generation);
            return;
        }
        try {
            submitSnapshot(snapshot, listener, generation, false);
        } finally {
            drain();
        }
    }

    private void defer(
            final List<T> snapshot, final OutcomeListener listener, final long generation) {
        if (mLatest != null && mLatest.mGeneration > generation) {
            enqueueOutcome(listener, OUTCOME_SUPERSEDED);
            return;
        }
        // A worker that already claimed its task needs another execute() attempt.
        // Reserve that attempt independently: rejection must not strand a later request.
        final Submission request = new Submission(snapshot, listener, generation);
        if (mAttempt == null && !mPending.queued() && mLatest == null) {
            mAttempt = request;
        } else {
            if (mLatest != null) {
                mDeferred.removeLastOccurrence(mLatest);
                mDeferredSubmissions--;
                enqueueOutcome(mLatest.mListener, OUTCOME_SUPERSEDED);
            }
            // Empty-to-empty commits don't require a worker. Preserve their outcomes in
            // order, without retaining any of the lists that preceded them.
            mLatest = mItems.isEmpty() && snapshot.isEmpty() ? null : request;
        }
        mDeferredSubmissions++;
        enqueue(request);
    }

    private final class Submission implements Runnable {
        final List<T> mSnapshot;
        final OutcomeListener mListener;
        final long mGeneration;

        Submission(final List<T> snapshot, final OutcomeListener listener, final long generation) {
            mSnapshot = snapshot;
            mListener = listener;
            mGeneration = generation;
        }

        @Override
        public void run() {
            mDeferredSubmissions--;
            if (this == mAttempt) mAttempt = null;
            if (this == mLatest) mLatest = null;
            submitSnapshot(mSnapshot, mListener, mGeneration, true);
        }
    }

    private void enqueueOutcome(final OutcomeListener listener, final int outcome) {
        if (listener != null) enqueue(new Delivery(listener, outcome));
    }

    private static final class Delivery implements Runnable {
        private final OutcomeListener mListener;
        private final int mOutcome;

        Delivery(final OutcomeListener listener, final int outcome) {
            mListener = listener;
            mOutcome = outcome;
        }

        @Override
        public void run() {
            mListener.onOutcome(mOutcome);
        }
    }

    private void enqueue(final Runnable task) {
        if (mDeferred == null) mDeferred = new ArrayDeque<>();
        mDeferred.addLast(task);
    }

    // Callbacks can submit again or throw. Drain iteratively so that a long feedback
    // chain cannot overflow the stack and one failure cannot orphan the rest.
    private void drain() {
        if (mDraining || mDeferred == null) return;
        mDraining = true;
        Throwable failure = null;
        while (!mDeferred.isEmpty()) {
            try {
                mDeferred.removeFirst().run();
            } catch (final RuntimeException | Error thrown) {
                if (failure == null) failure = thrown;
                else if (failure != thrown) failure.addSuppressed(thrown);
            }
        }
        mDeferred = null;
        mDraining = false;
        if (failure instanceof RuntimeException) throw (RuntimeException) failure;
        if (failure != null) throw (Error) failure;
    }

    private void deliver(final OutcomeListener listener, final int outcome) {
        if (listener == null) return;
        if (mDraining || mSubmitting) {
            enqueueOutcome(listener, outcome);
            return;
        }
        mDraining = true;
        try {
            listener.onOutcome(outcome);
        } finally {
            mDraining = false;
            drain();
        }
    }

    private boolean canPublish(final long generation, final Runnable completion) {
        // An executor can dispatch main-loop work before returning from execute().
        if (generation < mActiveGeneration) return false;
        // A replacement can move behind this completion when its earlier snapshot is
        // coalesced. Resolve all outstanding submissions before choosing a winner.
        if (mSubmitting || mDeferredSubmissions != 0) {
            enqueue(completion);
            return false;
        }
        return generation == mActiveGeneration;
    }

    private void submitSnapshot(
            final List<T> snapshot,
            final OutcomeListener listener,
            final long generation,
            final boolean deferred) {
        if (generation < mActiveGeneration) {
            deliver(listener, OUTCOME_SUPERSEDED);
            return;
        }
        if (mItems.isEmpty() && snapshot.isEmpty()) {
            mActiveGeneration = generation;
            mPending.clear();
            try {
                deliver(takePendingListener(), OUTCOME_SUPERSEDED);
            } finally {
                deliver(listener, OUTCOME_COMMITTED);
            }
            return;
        }

        final Compare<T> comparison = new Compare<>(this, mItems, mPositions, snapshot, generation);
        try {
            mSubmitting = true;
            try {
                mPending.submit(mWorker, comparison);
            } finally {
                mSubmitting = false;
            }
        } catch (final RuntimeException | Error failure) {
            mPending.rollback(comparison);
            deliver(listener, OUTCOME_REJECTED);
            // A reentrant request has already returned. Its rejection belongs to its own
            // listener, not the caller whose worker was accepted. Keep draining later requests.
            if (!deferred || !(failure instanceof RejectedExecutionException)) throw failure;
            return;
        }

        final OutcomeListener superseded = mPendingListener;
        mActiveGeneration = generation;
        mPendingListener = listener;
        deliver(superseded, OUTCOME_SUPERSEDED);
    }

    int getCount() {
        return mItems.size();
    }

    T getItem(final int position) {
        return mItems.get(position);
    }

    int positionForStableId(final long id) {
        final Integer position = mPositions.get(id);
        return position == null ? ListDiffEngine.INVALID_POSITION : position;
    }

    List<T> currentItems() {
        return mItems;
    }

    Map<Long, Integer> currentPositions() {
        return mPositions;
    }

    long activeGeneration() {
        return mActiveGeneration;
    }

    private OutcomeListener takePendingListener() {
        final OutcomeListener listener = mPendingListener;
        mPendingListener = null;
        return listener;
    }

    private static final class PendingComparison implements Runnable {
        // Null means no worker is queued. Clearing the dataset releases the old snapshot
        // but keeps an already queued worker available for the next submission.
        // This pending task itself is the empty marker. Only comparisons can be submitted.
        private final AtomicReference<Runnable> mLatest = new AtomicReference<>();

        boolean queued() {
            return mLatest.get() != null;
        }

        void submit(final Executor worker, final Runnable comparison) {
            if (mLatest.getAndSet(comparison) == null) worker.execute(this);
        }

        void rollback(final Runnable comparison) {
            mLatest.compareAndSet(comparison, null);
        }

        void clear() {
            final Runnable latest = mLatest.get();
            if (latest != null) mLatest.compareAndSet(latest, this);
        }

        @Override
        public void run() {
            final Runnable latest = mLatest.getAndSet(null);
            if (latest != null && latest != this) latest.run();
        }
    }

    private static final class Compare<T> implements Runnable, ListDiffEngine.CancellationSignal {
        private final AsyncSubmissionMachine<T> mMachine;
        private final List<T> mPrevious;
        private final Map<Long, Integer> mPreviousPositions;
        private final List<T> mNext;
        private final long mGeneration;

        Compare(
                final AsyncSubmissionMachine<T> machine,
                final List<T> previous,
                final Map<Long, Integer> previousPositions,
                final List<T> next,
                final long generation) {
            mMachine = machine;
            mPrevious = previous;
            mPreviousPositions = previousPositions;
            mNext = next;
            mGeneration = generation;
        }

        @Override
        public boolean isCancelled() {
            return mMachine.mActiveGeneration > mGeneration;
        }

        @Override
        public void run() {
            final ListDiffEngine.DiffResult result =
                    ListDiffEngine.computeDiff(
                            mPrevious, mPreviousPositions, mNext, mMachine.mDiffer, this);
            if (result.mStatus == ListDiffEngine.DiffResult.STATUS_CANCELLED || isCancelled()) {
                return;
            }
            mMachine.mMain.post(new Publish<>(mMachine, mNext, result, mGeneration));
        }
    }

    private static final class Publish<T> implements Runnable {
        private final AsyncSubmissionMachine<T> mMachine;
        private final List<T> mNext;
        private final ListDiffEngine.DiffResult mResult;
        private final long mGeneration;

        Publish(
                final AsyncSubmissionMachine<T> machine,
                final List<T> next,
                final ListDiffEngine.DiffResult result,
                final long generation) {
            mMachine = machine;
            mNext = result.mStatus == ListDiffEngine.DiffResult.STATUS_DUPLICATE_ID ? null : next;
            mResult = result;
            mGeneration = generation;
        }

        @Override
        public void run() {
            if (!mMachine.canPublish(mGeneration, this)) return;
            final OutcomeListener listener = mMachine.takePendingListener();
            if (mNext == null) {
                mMachine.deliver(listener, OUTCOME_REJECTED);
                mMachine.mSink.onDuplicateIdRejected(mResult.mDuplicateId);
                return;
            }
            mMachine.mItems = mNext;
            mMachine.mPositions = mResult.mNextPositions;
            try {
                mMachine.mSink.onSnapshotPublished(mResult.mDifference);
            } finally {
                mMachine.deliver(listener, OUTCOME_COMMITTED);
            }
        }
    }
}
