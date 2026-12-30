// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.NonNull;
import java.util.Objects;

/**
 * A main-thread observation of concentric working-range transitions. Close to end the observation.
 */
public final class WorkingRangeSubscription implements AutoCloseable {
    private WorkingRangeTracker mTracker;
    private OnWorkingRangeListener mListener;
    private boolean mClosed;
    private boolean mAwaitingInitial = true;
    private int mLastSnapshotGeneration;
    private WorkingRangeDelivery mDelivery = new WorkingRangeDelivery(this);

    WorkingRangeSubscription(
            @NonNull final WorkingRangeTracker tracker,
            @NonNull final OnWorkingRangeListener listener) {
        mTracker = Objects.requireNonNull(tracker, "tracker");
        mListener = Objects.requireNonNull(listener, "listener");
    }

    /**
     * Returns whether this subscription has been closed.
     *
     * @return {@code true} after {@link #close()} has been invoked
     */
    public boolean isClosed() {
        return mClosed;
    }

    boolean awaitsInitial() {
        return mAwaitingInitial;
    }

    boolean beginSnapshot(final int generation) {
        if (!mAwaitingInitial && generation == mLastSnapshotGeneration) return false;
        mLastSnapshotGeneration = generation;
        return true;
    }

    void markInitialized() {
        mAwaitingInitial = false;
    }

    boolean canDeliver(final int generation) {
        return mTracker != null && mTracker.isDispatchGenerationCurrent(generation);
    }

    void send(final WorkingRangeTier tier, final int position, final boolean entering) {
        if (!mClosed) mDelivery.send(tier, position, entering);
    }

    void reconcile(
            final WorkingRangeMath.Bounds previous,
            final WorkingRangeMath.Bounds bounds,
            final int generation,
            final boolean entering) {
        if (!mClosed && !mAwaitingInitial)
            mDelivery.reconcile(previous, bounds, generation, entering);
    }

    OnWorkingRangeListener activeListener() {
        return mClosed ? null : mListener;
    }

    /**
     * Ends this working-range observation and releases its listener reference. Calling {@code
     * close()} more than once or re-entrantly from inside a callback is safe.
     */
    @Override
    public void close() {
        if (mClosed) {
            return;
        }
        mClosed = true;
        final WorkingRangeTracker tracker = mTracker;
        mTracker = null;
        mListener = null;
        mDelivery = null;
        if (tracker != null) {
            tracker.remove(this);
        }
    }
}
