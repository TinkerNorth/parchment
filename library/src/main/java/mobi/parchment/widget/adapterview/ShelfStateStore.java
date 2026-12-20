// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Bundle;
import android.util.LongSparseArray;
import android.widget.Adapter;
import androidx.annotation.MainThread;
import java.lang.ref.WeakReference;

/**
 * Remembers the viewport, selection and focused control of each nested Parchment collection by its
 * stable shelf key. Keep one store with the outer screen and use it on the UI thread.
 */
@MainThread
public final class ShelfStateStore {
    private final LongSparseArray<Entry> mEntries = new LongSparseArray<>();
    private Long mFocusedKey;

    /** Creates an empty shelf state store. */
    public ShelfStateStore() {}

    /**
     * Binds a recycled inner view to the shelf's adapter. Repeating the same binding preserves its
     * live rows. Rebinding a shelf to the same adapter instance preserves its detached scrap views;
     * distinct adapters that share a {@link SharedRowPool} via {@link SharedRowPoolProvider} reuse
     * rows through that pool. A detached holder takes ownership when it attaches to the window.
     *
     * @param <A> adapter type bound to the shelf
     * @param key stable key identifying the shelf across reuse and recreation
     * @param shelf nested collection view to bind
     * @param adapter adapter supplying items for the shelf
     */
    public <A extends Adapter> void bind(
            final long key, final AbstractAdapterView<A, ?> shelf, final A adapter) {
        bind(key, shelf, adapter, adapter != null && shelf.getAdapter() == adapter);
    }

    /**
     * Binds a recycled inner view to the shelf's adapter, optionally preserving detached recycled
     * views across distinct adapter instances that share the same view type layout contract.
     *
     * <p>Repeating the same binding preserves its live rows. Pass {@code true} for {@code
     * preserveRecycledViews} only when the outgoing and incoming adapters produce compatible view
     * hierarchies for every view type and report the same {@link Adapter#getViewTypeCount()}. A
     * detached holder takes ownership when it attaches to the window.
     *
     * @param <A> adapter type bound to the shelf
     * @param key stable key identifying the shelf across reuse and recreation
     * @param shelf nested collection view to bind
     * @param adapter adapter supplying items for the shelf
     * @param preserveRecycledViews {@code true} to retain compatible detached scrap views when
     *     switching adapters
     */
    public <A extends Adapter> void bind(
            final long key,
            final AbstractAdapterView<A, ?> shelf,
            final A adapter,
            final boolean preserveRecycledViews) {
        final Binding old = shelf.shelfBinding();
        if (old != null) {
            if (old.mEntry == mEntries.get(key) && old.mReady && shelf.getAdapter() == adapter)
                return;
            old.store().detaching(shelf);
            if (shelf.shelfBinding() != old) return;
        }
        final Entry entry = entry(key);
        final Binding binding = new Binding(this, entry);
        shelf.setShelfBinding(binding);
        shelf.beginShelfBindLayoutCoalescing();
        try {
            shelf.installShelfAdapter(binding, adapter, preserveRecycledViews);
            if (shelf.shelfBinding() != binding || mEntries.get(key) != entry) return;
            binding.mReady = true;
            if (shelf.isAttachedToWindow()) {
                attaching(shelf);
            } else {
                binding.mPrepared = true;
                binding.mPreparedState = entry.mState;
                binding.mFromDetach = false;
                shelf.restoreShelfState(entry.mState, false);
            }
        } finally {
            shelf.endShelfBindLayoutCoalescing();
        }
    }

    /**
     * Returns an independent snapshot suitable for the screen's saved-instance-state Bundle.
     *
     * @return bundle containing saved shelf states and focus ownership
     */
    public Bundle saveState() {
        final LongSparseArray<Entry> live = mEntries.clone();
        for (int i = 0; i < live.size(); i++) {
            final AbstractAdapterView<?, ?> owner = live.valueAt(i).owner();
            if (owner != null) capture(owner, owner.shelfBinding());
        }
        int count = 0;
        for (int i = 0; i < mEntries.size(); i++) {
            if (mEntries.valueAt(i).mState != null) count++;
        }
        final ShelfStateSnapshot snapshot = new ShelfStateSnapshot(count);
        int saved = 0;
        for (int i = 0; i < mEntries.size(); i++) {
            final Entry entry = mEntries.valueAt(i);
            if (entry.mState != null) snapshot.put(saved++, entry.mKey, entry.mState);
        }
        return snapshot.toBundle(mFocusedKey);
    }

    /**
     * Restores an earlier snapshot, including shelves already bound to this screen.
     *
     * @param source bundle previously produced by {@link #saveState()}, or {@code null}
     */
    public void restoreState(final Bundle source) {
        final ShelfStateSnapshot snapshot = ShelfStateSnapshot.fromBundle(source);
        if (snapshot == null) return;
        for (int i = 0; i < mEntries.size(); i++) mEntries.valueAt(i).mState = null;
        for (int i = 0; i < snapshot.size(); i++) {
            entry(snapshot.keyAt(i)).mState = snapshot.stateAt(i);
        }
        mFocusedKey = snapshot.focusedKey();
        final LongSparseArray<Entry> live = mEntries.clone();
        for (int i = 0; i < live.size(); i++) {
            final Entry entry = live.valueAt(i);
            final AbstractAdapterView<?, ?> owner = entry.owner();
            if (owner != null && mEntries.get(entry.mKey) == entry) {
                owner.restoreShelfState(entry.mState, ownsFocus(owner));
            }
        }
    }

    /**
     * Discards a removed shelf's history, including any holder waiting to detach or attach.
     *
     * @param key stable shelf key to remove
     */
    public void forget(final long key) {
        mEntries.remove(key);
        if (mFocusedKey != null && mFocusedKey == key) mFocusedKey = null;
    }

    void attaching(final AbstractAdapterView<?, ?> shelf) {
        final Binding binding = shelf.shelfBinding();
        if (!current(binding)) return;
        final Entry entry = binding.mEntry;
        final AbstractAdapterView<?, ?> old = entry.owner();
        if (old == shelf) return;
        if (old != null) {
            capture(old, old.shelfBinding());
            if (entry.owner() != old || shelf.shelfBinding() != binding || !current(binding))
                return;
        }
        entry.mOwner = new WeakReference<>(shelf);
        // An outer AdapterView may have already measured the prepared rows before attaching them.
        final boolean prepared =
                binding.mPrepared
                        && binding.mPreparedState == entry.mState
                        && (!binding.mFromDetach
                                || !shelf.hasDrawnCells()
                                || shelf.isPreservedInParentBoundCache())
                        && (entry.mState == null
                                || shelf.getCount() > 0
                                || shelf.hasPendingShelfRestore());
        binding.mPrepared = false;
        binding.mPreparedState = null;
        binding.mFromDetach = false;
        if (!prepared) shelf.restoreShelfState(entry.mState, ownsFocus(shelf));
        else if (ownsFocus(shelf)) shelf.restoreShelfFocus();
    }

    void detaching(final AbstractAdapterView<?, ?> shelf) {
        final Binding binding = shelf.shelfBinding();
        if (!owns(shelf, binding)) return;
        capture(shelf, binding);
        if (owns(shelf, binding)) {
            binding.mEntry.mOwner = null;
            binding.mPrepared = binding.mEntry.mState != null;
            binding.mPreparedState = binding.mEntry.mState;
            binding.mFromDetach = binding.mPrepared;
        }
    }

    void focused(final AbstractAdapterView<?, ?> shelf) {
        final Binding binding = shelf.shelfBinding();
        if (owns(shelf, binding)) mFocusedKey = binding.mEntry.mKey;
    }

    boolean ownsFocus(final AbstractAdapterView<?, ?> shelf) {
        final Binding binding = shelf.shelfBinding();
        return owns(shelf, binding) && mFocusedKey != null && mFocusedKey == binding.mEntry.mKey;
    }

    private void capture(final AbstractAdapterView<?, ?> shelf, final Binding binding) {
        if (!owns(shelf, binding) || binding.mCapturing) return;
        binding.mCapturing = true;
        try {
            final StableLayoutManagerState state = shelf.captureShelfState();
            if (owns(shelf, binding)) binding.mEntry.mState = state;
        } finally {
            binding.mCapturing = false;
        }
    }

    private boolean owns(final AbstractAdapterView<?, ?> shelf, final Binding binding) {
        return current(binding)
                && binding == shelf.shelfBinding()
                && binding.mEntry.owner() == shelf;
    }

    private boolean current(final Binding binding) {
        return binding != null
                && binding.mReady
                && mEntries.get(binding.mEntry.mKey) == binding.mEntry;
    }

    private Entry entry(final long key) {
        Entry entry = mEntries.get(key);
        if (entry == null) {
            entry = new Entry(key);
            mEntries.put(key, entry);
        }
        return entry;
    }

    private static final class Entry {
        final long mKey;
        WeakReference<AbstractAdapterView<?, ?>> mOwner;
        StableLayoutManagerState mState;

        Entry(final long key) {
            mKey = key;
        }

        AbstractAdapterView<?, ?> owner() {
            return mOwner == null ? null : mOwner.get();
        }
    }

    static final class Binding {
        private final ShelfStateStore mStore;
        private final Entry mEntry;
        private boolean mReady;
        private boolean mCapturing;
        private boolean mPrepared;
        private boolean mFromDetach;
        private StableLayoutManagerState mPreparedState;

        Binding(final ShelfStateStore store, final Entry entry) {
            mStore = store;
            mEntry = entry;
        }

        ShelfStateStore store() {
            return mStore;
        }

        boolean hasMatchingPreparedState() {
            return mReady
                    && mPrepared
                    && mPreparedState == mEntry.mState
                    && mEntry.owner() == null
                    && mStore.mEntries.get(mEntry.mKey) == mEntry;
        }
    }
}
