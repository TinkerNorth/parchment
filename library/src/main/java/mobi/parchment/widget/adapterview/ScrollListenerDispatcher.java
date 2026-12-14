// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.ArrayDeque;
import java.util.Arrays;

/** Dispatches scroll deltas, state transitions, and item snapshots to registered listeners. */
public final class ScrollListenerDispatcher {
    /** Zero-pixel scroll delta sentinel. */
    public static final int NO_DISPLACEMENT = 0;

    private Registration[] mEntries = {};
    private Registration mPrimary;
    private ScrollState mLastPrimaryState = ScrollState.idle;
    private boolean mDispatching;
    private ArrayDeque<Event> mDeferred;

    /** Creates an empty scroll listener dispatcher. */
    public ScrollListenerDispatcher() {}

    /**
     * Replaces the primary scroll listener while preserving additive listeners.
     *
     * @param observer primary scroll listener, or {@code null} to clear
     */
    public void setOnScrollListener(final OnScrollListener observer) {
        if (mPrimary != null && mPrimary.mObserver == observer) return;
        if (mPrimary != null) {
            mLastPrimaryState = mPrimary.mState;
            if (!mPrimary.mAdded) discard(mPrimary);
        }
        mPrimary = observer == null ? null : register(observer);
        if (mPrimary != null && !mPrimary.mAdded) mPrimary.mState = mLastPrimaryState;
    }

    void add(final OnScrollListener observer) {
        if (observer != null) register(observer).mAdded = true;
    }

    void remove(final OnScrollListener observer) {
        for (final Registration entry : mEntries) {
            if (entry.mObserver != observer) continue;
            entry.mAdded = false;
            if (entry != mPrimary) discard(entry);
            return;
        }
    }

    private Registration register(final OnScrollListener observer) {
        for (final Registration entry : mEntries) if (entry.mObserver == observer) return entry;
        final Registration entry = new Registration(observer);
        mEntries = Arrays.copyOf(mEntries, mEntries.length + 1);
        mEntries[mEntries.length - 1] = entry;
        return entry;
    }

    private void discard(final Registration entry) {
        entry.mActive = false;
        final Registration[] retained = new Registration[mEntries.length - 1];
        int index = 0;
        for (final Registration other : mEntries) if (other != entry) retained[index++] = other;
        mEntries = retained;
    }

    void dispatchItems(final AbstractAdapterView<?, ?> view) {
        if (mEntries.length != 0) notify(view, 0, null, null, view.getScrollItemState());
    }

    /**
     * Returns whether any registered listener has not yet received the given scroll state.
     *
     * @param state candidate scroll state
     * @return {@code true} if at least one listener last saw a different state
     */
    public boolean hasUndispatchedScrollState(final ScrollState state) {
        for (final Registration entry : mEntries) if (entry.mState != state) return true;
        return false;
    }

    /**
     * Dispatches a scroll displacement and state transitions to all active listeners.
     *
     * @param view collection that produced the motion
     * @param displacement signed scroll delta in pixels
     * @param during scroll state active during displacement
     * @param end scroll state reached at the end of the step
     */
    public void dispatch(
            final AbstractAdapterView<?, ?> view,
            final int displacement,
            final ScrollState during,
            final ScrollState end) {
        if (mEntries.length != 0) notify(view, displacement, during, end, null);
    }

    private void notify(
            final AbstractAdapterView<?, ?> view,
            final int displacement,
            final ScrollState during,
            final ScrollState end,
            final ScrollItemState items) {
        if (mDispatching) {
            if (mDeferred == null) mDeferred = new ArrayDeque<>();
            mDeferred.addLast(new Event(mEntries, view, displacement, during, end, items));
            return;
        }
        mDispatching = true;
        try {
            deliver(mEntries, view, displacement, during, end, items);
            while (mDeferred != null && !mDeferred.isEmpty()) mDeferred.removeFirst().deliver();
        } finally {
            mDispatching = false;
            if (mDeferred != null) mDeferred.clear();
        }
    }

    private static void deliver(
            final Registration[] entries,
            final AbstractAdapterView<?, ?> view,
            final int displacement,
            final ScrollState during,
            final ScrollState end,
            final ScrollItemState items) {
        for (final Registration entry : entries) {
            if (!entry.mActive) continue;
            if (items != null) {
                if (!items.equals(entry.mItems)) {
                    entry.mItems = items;
                    entry.mObserver.onScrollItemsChanged(view, items);
                }
            } else {
                if (displacement != NO_DISPLACEMENT) {
                    entry.mObserver.onScrolled(view, displacement);
                    entry.report(view, during);
                }
                entry.report(view, end);
            }
        }
    }

    private static final class Registration {
        final OnScrollListener mObserver;
        boolean mActive = true;
        boolean mAdded;
        ScrollItemState mItems;
        ScrollState mState = ScrollState.idle;

        Registration(final OnScrollListener observer) {
            mObserver = observer;
        }

        void report(final AbstractAdapterView<?, ?> view, final ScrollState state) {
            if (!mActive || mState == state) return;
            mState = state;
            mObserver.onScrollStateChanged(view, state);
        }
    }

    private static final class Event {
        private final Registration[] mEntries;
        private final AbstractAdapterView<?, ?> mView;
        private final int mDisplacement;
        private final ScrollState mDuring;
        private final ScrollState mEnd;
        private final ScrollItemState mItems;

        Event(
                final Registration[] entries,
                final AbstractAdapterView<?, ?> view,
                final int displacement,
                final ScrollState during,
                final ScrollState end,
                final ScrollItemState items) {
            mEntries = entries;
            mView = view;
            mDisplacement = displacement;
            mDuring = during;
            mEnd = end;
            mItems = items;
        }

        void deliver() {
            ScrollListenerDispatcher.deliver(mEntries, mView, mDisplacement, mDuring, mEnd, mItems);
        }
    }
}
