// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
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
    private final PendingComparison<T> mPending = new PendingComparison<>();

    Map<Long, Integer> mPositions = Collections.emptyMap();
    List<T> mItems = Collections.emptyList();

    private long mNextGeneration;
    volatile long mActiveGeneration;
    private OutcomeListener mPendingListener;
    private long mPendingListenerGeneration;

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
        final List<T> snapshot =
                items == null || items.isEmpty() ? Collections.emptyList() : new ArrayList<>(items);
        final long generation = ++mNextGeneration;

        if (mItems.isEmpty() && snapshot.isEmpty()) {
            mActiveGeneration = generation;
            mPending.mLatest.set(null);
            final OutcomeListener superseded = mPendingListener;
            mPendingListener = null;
            mPendingListenerGeneration = 0L;
            if (superseded != null) {
                superseded.onOutcome(OUTCOME_SUPERSEDED);
            }
            if (listener != null) {
                listener.onOutcome(OUTCOME_COMMITTED);
            }
            return;
        }

        final Compare<T> comparison = new Compare<>(this, mItems, mPositions, snapshot, generation);
        try {
            mPending.submit(mWorker, comparison);
        } catch (final RuntimeException | Error failure) {
            if (mPending.rollback(comparison)) {
                if (listener != null) {
                    listener.onOutcome(OUTCOME_REJECTED);
                }
            }
            throw failure;
        }

        final OutcomeListener superseded = mPendingListener;
        mActiveGeneration = generation;
        mPendingListener = listener;
        mPendingListenerGeneration = listener == null ? 0L : generation;
        if (superseded != null) {
            superseded.onOutcome(OUTCOME_SUPERSEDED);
        }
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

    OutcomeListener takePendingListener(final long generation) {
        if (mPendingListener == null || mPendingListenerGeneration != generation) {
            return null;
        }
        final OutcomeListener listener = mPendingListener;
        mPendingListener = null;
        mPendingListenerGeneration = 0L;
        return listener;
    }

    private static final class PendingComparison<T> implements Runnable {
        final AtomicReference<Compare<T>> mLatest = new AtomicReference<>();

        PendingComparison() {}

        void submit(final Executor worker, final Compare<T> comparison) {
            final Compare<T> replaced = mLatest.getAndSet(comparison);
            if (replaced != null) {
                return;
            }
            worker.execute(this);
        }

        boolean rollback(final Compare<T> comparison) {
            return mLatest.compareAndSet(comparison, null);
        }

        @Override
        public void run() {
            final Compare<T> latest = mLatest.getAndSet(null);
            if (latest != null) {
                latest.run();
            }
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
            if (result.mStatus == ListDiffEngine.DiffResult.STATUS_DUPLICATE_ID) {
                mMachine.mMain.post(
                        new RejectDuplicateId<>(mMachine, mGeneration, result.mDuplicateId));
                return;
            }
            mMachine.mMain.post(
                    new Publish<>(
                            mMachine,
                            mNext,
                            result.mNextPositions,
                            result.mDifference,
                            mGeneration));
        }
    }

    private static final class Publish<T> implements Runnable {
        private final AsyncSubmissionMachine<T> mMachine;
        private final List<T> mNext;
        private final Map<Long, Integer> mPositions;
        private final ListDiffEngine.Difference mDifference;
        private final long mGeneration;

        Publish(
                final AsyncSubmissionMachine<T> machine,
                final List<T> next,
                final Map<Long, Integer> positions,
                final ListDiffEngine.Difference difference,
                final long generation) {
            mMachine = machine;
            mNext = next;
            mPositions = positions;
            mDifference = difference;
            mGeneration = generation;
        }

        @Override
        public void run() {
            if (mGeneration != mMachine.mActiveGeneration) {
                return;
            }
            final OutcomeListener listener = mMachine.takePendingListener(mGeneration);
            mMachine.mItems = mNext;
            mMachine.mPositions = mPositions;
            mMachine.mSink.onSnapshotPublished(mDifference);
            if (listener != null) {
                listener.onOutcome(OUTCOME_COMMITTED);
            }
        }
    }

    private static final class RejectDuplicateId<T> implements Runnable {
        private final AsyncSubmissionMachine<T> mMachine;
        private final long mGeneration;
        private final long mDuplicateId;

        RejectDuplicateId(
                final AsyncSubmissionMachine<T> machine,
                final long generation,
                final long duplicateId) {
            mMachine = machine;
            mGeneration = generation;
            mDuplicateId = duplicateId;
        }

        @Override
        public void run() {
            if (mGeneration != mMachine.mActiveGeneration) {
                return;
            }
            final OutcomeListener listener = mMachine.takePendingListener(mGeneration);
            if (listener != null) {
                listener.onOutcome(OUTCOME_REJECTED);
            }
            mMachine.mSink.onDuplicateIdRejected(mDuplicateId);
        }
    }
}
