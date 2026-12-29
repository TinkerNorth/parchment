// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Pure-JVM, zero-allocation host lifecycle fanout hub using parameterless integer event constants,
 * direct stack-passed typed hooks, copy-on-write subscriber snapshots, and a per-subscription
 * active guard for re-entrant unsubscribe safety.
 *
 * @param <Child> host child view type
 */
final class HostLifecycleHub<Child> {
    static final int EVENT_ATTACHED = 1;
    static final int EVENT_DETACHED = 2;
    static final int EVENT_WINDOW_FOCUS_LOST = 3;
    static final int EVENT_FOCUS_CHANGED = 4;
    static final int EVENT_STOP_SCROLL = 5;
    static final int EVENT_INTERACTION_CANCELLED = 6;
    static final int EVENT_ADAPTER_REPLACED = 7;
    static final int EVENT_DATASET_CHANGED = 8;
    static final int EVENT_LAYOUT_COMPLETE = 9;
    static final int EVENT_MOTION_POLICY_CHANGED = 10;
    // A column change retires interactions with the old cells, but can be part of a live pinch.
    static final int EVENT_GRID_REFLOW = 11;

    static final int REMOVAL_SCROLL_OFF = 0;
    static final int REMOVAL_UPDATE_REBUILD = 1;
    static final int REMOVAL_TEARDOWN = 2;
    static final int REMOVAL_PASSIVE_RECONCILE = 3;

    /** Listener receiving host lifecycle events without per-event object allocations. */
    interface Listener<Child> {
        void onHostEvent(int event);

        void onItemsUpdated(AdapterUpdate update);

        void onChildAttached(Child child);

        void onChildRemoved(Child child, int removalReason);
    }

    /** Owned, idempotent subscription handle with mid-dispatch active guard. */
    static final class Subscription<Child> implements AutoCloseable {
        private HostLifecycleHub<Child> mHub;
        private Listener<Child> mListener;
        boolean mActive = true;

        Subscription(final HostLifecycleHub<Child> hub, final Listener<Child> listener) {
            mHub = hub;
            mListener = listener;
        }

        boolean isActive() {
            return mActive;
        }

        Listener<Child> activeListener() {
            return mActive ? mListener : null;
        }

        @Override
        public void close() {
            if (!mActive) {
                return;
            }
            mActive = false;
            final HostLifecycleHub<Child> hub = mHub;
            mHub = null;
            mListener = null;
            if (hub != null) {
                hub.remove(this);
            }
        }
    }

    private List<Subscription<Child>> mSubscriptions = Collections.emptyList();

    Subscription<Child> subscribe(final Listener<Child> listener) {
        Objects.requireNonNull(listener, "listener");
        final Subscription<Child> subscription = new Subscription<>(this, listener);
        final List<Subscription<Child>> current = mSubscriptions;
        final List<Subscription<Child>> next = new ArrayList<>(current.size() + 1);
        next.addAll(current);
        next.add(subscription);
        mSubscriptions = next;
        return subscription;
    }

    boolean hasSubscribers() {
        return !mSubscriptions.isEmpty();
    }

    int subscriberCount() {
        return mSubscriptions.size();
    }

    void clear() {
        final List<Subscription<Child>> snapshot = mSubscriptions;
        mSubscriptions = Collections.emptyList();
        for (int i = 0, size = snapshot.size(); i < size; i++) {
            final Subscription<Child> sub = snapshot.get(i);
            sub.mActive = false;
            sub.mHub = null;
            sub.mListener = null;
        }
    }

    void dispatchEvent(final int event) {
        final List<Subscription<Child>> snapshot = mSubscriptions;
        for (int i = 0, size = snapshot.size(); i < size; i++) {
            final Listener<Child> listener = snapshot.get(i).activeListener();
            if (listener != null) {
                listener.onHostEvent(event);
            }
        }
    }

    void dispatchItemsUpdated(final AdapterUpdate update) {
        final List<Subscription<Child>> snapshot = mSubscriptions;
        for (int i = 0, size = snapshot.size(); i < size; i++) {
            final Listener<Child> listener = snapshot.get(i).activeListener();
            if (listener != null) {
                listener.onItemsUpdated(update);
            }
        }
    }

    void dispatchChildAttached(final Child child) {
        final List<Subscription<Child>> snapshot = mSubscriptions;
        for (int i = 0, size = snapshot.size(); i < size; i++) {
            final Listener<Child> listener = snapshot.get(i).activeListener();
            if (listener != null) {
                listener.onChildAttached(child);
            }
        }
    }

    void dispatchChildRemoved(final Child child, final int removalReason) {
        final List<Subscription<Child>> snapshot = mSubscriptions;
        for (int i = 0, size = snapshot.size(); i < size; i++) {
            final Listener<Child> listener = snapshot.get(i).activeListener();
            if (listener != null) {
                listener.onChildRemoved(child, removalReason);
            }
        }
    }

    private void remove(final Subscription<Child> subscription) {
        final List<Subscription<Child>> current = mSubscriptions;
        final int length = current.size();
        for (int i = 0; i < length; i++) {
            if (current.get(i) != subscription) {
                continue;
            }
            if (length == 1) {
                mSubscriptions = Collections.emptyList();
            } else {
                final List<Subscription<Child>> next = new ArrayList<>(length - 1);
                for (int j = 0; j < length; j++) {
                    if (j != i) {
                        next.add(current.get(j));
                    }
                }
                mSubscriptions = next;
            }
            return;
        }
    }
}
