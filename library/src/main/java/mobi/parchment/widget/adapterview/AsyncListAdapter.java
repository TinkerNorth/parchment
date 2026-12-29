// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Handler;
import android.os.Looper;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * Compares immutable items on the supplied worker executor and publishes the newest list on main.
 *
 * @param <T> immutable item model type
 */
public abstract class AsyncListAdapter<T> extends IncrementalAdapter implements StableIdLookup {
    private static final String DUPLICATE_ID_ERROR =
            "AsyncListAdapter requires unique stable IDs. Duplicate ID: ";

    /** Terminal outcome of an {@link #submitList(List, OnListSubmittedListener)} request. */
    public enum SubmitOutcome {
        /** The submitted snapshot was published as the active adapter contents. */
        COMMITTED,
        /** A newer {@link #submitList} call superseded this submission before it published. */
        SUPERSEDED,
        /** The submission was rejected (for example, duplicate stable IDs or worker rejection). */
        REJECTED
    }

    /** Receives one terminal outcome on the main looper for a {@link #submitList} request. */
    public interface OnListSubmittedListener {
        /**
         * Called once on the main looper when the submission commits, is superseded, or is
         * rejected.
         *
         * @param outcome terminal submission outcome
         */
        void onListSubmitted(@NonNull SubmitOutcome outcome);
    }

    private static final SubmitOutcome[] OUTCOMES =
            new SubmitOutcome[] {
                SubmitOutcome.COMMITTED, SubmitOutcome.SUPERSEDED, SubmitOutcome.REJECTED
            };

    final Handler mMain = new Handler(Looper.getMainLooper());
    private final AsyncSubmissionMachine<T> mMachine;

    /**
     * Creates an asynchronous diffing list adapter.
     *
     * @param worker background executor running list comparisons and payload creation
     */
    protected AsyncListAdapter(final Executor worker) {
        mMachine =
                new AsyncSubmissionMachine<>(
                        worker,
                        new MainHandlerDispatcher(mMain),
                        new AdapterDiffer<>(this),
                        new AdapterPublishSink(this));
    }

    /**
     * The ID must be unique within a snapshot and remain stable for the item's lifetime.
     *
     * @param item list item
     * @return stable unique ID for {@code item}
     */
    protected abstract long getStableId(T item);

    /**
     * Returns whether two versions of the same stable item have identical bound content.
     *
     * @param previous previously published item
     * @param next newly submitted item
     * @return {@code true} if no rebind is required
     */
    protected abstract boolean areContentsTheSame(T previous, T next);

    /**
     * Returns a partial-bind payload for two versions of the same stable item. The default requests
     * a full bind. Overrides can compare the previously published item with the submitted item on
     * the worker executor.
     *
     * @param previous previously published item
     * @param next newly submitted item
     * @return change payload for partial rebinding, or {@code null} for a full bind
     */
    protected Object getChangePayload(final T previous, final T next) {
        return null;
    }

    /**
     * Takes a shallow snapshot. Item comparisons and payload creation run on the worker executor.
     *
     * @param items ordered list of items to diff and publish, or {@code null} for an empty list
     */
    @MainThread
    public final void submitList(@Nullable final List<? extends T> items) {
        submitList(items, null);
    }

    /**
     * Takes a shallow snapshot, compares it on the worker executor, publishes it on the main
     * looper, and invokes {@code listener} once on the main looper with the terminal {@link
     * SubmitOutcome}.
     *
     * <p>{@code listener} receives {@link SubmitOutcome#COMMITTED} even when the submitted snapshot
     * has identical contents or is an immediate empty-to-empty no-op, {@link
     * SubmitOutcome#SUPERSEDED} if a newer {@code submitList} call replaces this submission before
     * publication, and {@link SubmitOutcome#REJECTED} if the worker rejects execution or the
     * snapshot contains duplicate stable IDs.
     *
     * @param items ordered list of items to diff and publish, or {@code null} for an empty list
     * @param listener optional main-thread callback receiving the terminal submission outcome
     */
    @MainThread
    public final void submitList(
            @Nullable final List<? extends T> items,
            @Nullable final OnListSubmittedListener listener) {
        final AsyncSubmissionMachine.OutcomeListener adapterListener =
                listener == null ? null : new OutcomeAdapter(listener);
        mMachine.submitList(items, adapterListener);
    }

    @Override
    public final boolean hasStableIds() {
        return true;
    }

    @Override
    public final int getCount() {
        return mMachine.getCount();
    }

    @Override
    public final T getItem(final int position) {
        return mMachine.getItem(position);
    }

    @Override
    public final long getItemId(final int position) {
        return getStableId(getItem(position));
    }

    @Override
    public final int positionForStableId(final long id) {
        return mMachine.positionForStableId(id);
    }

    void publishDifference(final ListDiffEngine.Difference difference) {
        if (difference.mStructureChanged || difference.mContentChanged) {
            dispatchUpdate(difference);
        }
    }

    private static final class MainHandlerDispatcher
            implements AsyncSubmissionMachine.MainDispatcher {
        private final Handler mHandler;

        MainHandlerDispatcher(final Handler handler) {
            mHandler = handler;
        }

        @Override
        public void post(final Runnable task) {
            mHandler.post(task);
        }
    }

    private static final class AdapterDiffer<T> implements ListDiffEngine.ItemDiffer<T> {
        private final AsyncListAdapter<T> mAdapter;

        AdapterDiffer(final AsyncListAdapter<T> adapter) {
            mAdapter = adapter;
        }

        @Override
        public long getStableId(final T item) {
            return mAdapter.getStableId(item);
        }

        @Override
        public boolean areContentsTheSame(final T previous, final T next) {
            return mAdapter.areContentsTheSame(previous, next);
        }

        @Override
        public Object getChangePayload(final T previous, final T next) {
            return mAdapter.getChangePayload(previous, next);
        }
    }

    private static final class AdapterPublishSink implements AsyncSubmissionMachine.PublishSink {
        private final AsyncListAdapter<?> mAdapter;

        AdapterPublishSink(final AsyncListAdapter<?> adapter) {
            mAdapter = adapter;
        }

        @Override
        public void onSnapshotPublished(final ListDiffEngine.Difference difference) {
            mAdapter.publishDifference(difference);
        }

        @Override
        public void onDuplicateIdRejected(final long duplicateId) {
            throw new IllegalArgumentException(DUPLICATE_ID_ERROR + duplicateId);
        }
    }

    private static final class OutcomeAdapter implements AsyncSubmissionMachine.OutcomeListener {
        private final OnListSubmittedListener mListener;

        OutcomeAdapter(final OnListSubmittedListener listener) {
            mListener = listener;
        }

        @Override
        public void onOutcome(final int outcome) {
            mListener.onListSubmitted(OUTCOMES[outcome]);
        }
    }
}
