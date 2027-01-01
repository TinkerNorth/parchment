// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Bundle;
import android.util.LongSparseArray;
import android.widget.Adapter;
import androidx.annotation.MainThread;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Comparator;

/**
 * Remembers the viewport, selection and focused control of each nested Parchment collection by its
 * stable shelf key. Keep one store with the outer screen and use it on the UI thread.
 *
 * <p>Saved shelf history is bounded by an LRU capacity ({@link #DEFAULT_MAX_SAVED_ENTRIES} by
 * default) so long-running feeds cannot grow saved instance state past Binder's transaction limit.
 */
@MainThread
public final class ShelfStateStore {
    /**
     * Default maximum number of saved shelf states retained in LRU order ({@code 1024}), keeping
     * serialized saved instance state well within Android's Binder transaction budget.
     */
    public static final int DEFAULT_MAX_SAVED_ENTRIES = 1024;

    private static final Comparator<Entry> KEY_ORDER = new KeyOrder();

    private final LongSparseArray<Entry> mEntries = new LongSparseArray<>();
    private final int mMaxSavedEntries;
    private Entry mLruHead;
    private Entry mLruTail;
    private int mSavedStateCount;
    private Long mFocusedKey;

    /**
     * Creates an empty shelf state store bounded by {@link #DEFAULT_MAX_SAVED_ENTRIES} saved
     * entries.
     */
    public ShelfStateStore() {
        this(DEFAULT_MAX_SAVED_ENTRIES);
    }

    /**
     * Creates an empty shelf state store that retains at most {@code maxSavedEntries} saved shelf
     * states in least-recently-used order.
     *
     * @param maxSavedEntries maximum number of saved shelf states to retain; must be {@code >= 1}
     * @throws IllegalArgumentException if {@code maxSavedEntries < 1}
     */
    public ShelfStateStore(final int maxSavedEntries) {
        if (maxSavedEntries < 1) {
            throw new IllegalArgumentException(
                    "maxSavedEntries must be >= 1, got " + maxSavedEntries);
        }
        mMaxSavedEntries = maxSavedEntries;
    }

    /**
     * Returns the maximum number of saved shelf states retained by this store in LRU order.
     *
     * @return positive LRU capacity for saved shelf entries
     */
    public int getMaxSavedEntries() {
        return mMaxSavedEntries;
    }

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
        final Binding old = shelf.mShelfBinding;
        if (old != null) {
            if (old.mEntry == mEntries.get(key) && old.mReady && shelf.getAdapter() == adapter) {
                touch(old.mEntry);
                return;
            }
            old.store().detaching(shelf);
            if (shelf.mShelfBinding != old) return;
        }
        final Entry entry = entry(key);
        final Binding binding = new Binding(this, entry);
        shelf.setShelfBinding(binding);
        shelf.beginShelfBindLayoutCoalescing();
        try {
            shelf.installShelfAdapter(binding, adapter, preserveRecycledViews);
            if (shelf.mShelfBinding != binding || mEntries.get(key) != entry) return;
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
            if (owner != null) capture(owner, owner.mShelfBinding);
        }
        if (mFocusedKey != null) {
            final Entry focused = mEntries.get(mFocusedKey);
            if (focused != null && focused.mState != null) touch(focused);
        }
        trimToCapacity(null);
        int count = 0;
        for (int i = 0; i < mEntries.size(); i++) {
            if (mEntries.valueAt(i).mState != null) count++;
        }
        if (count <= mMaxSavedEntries) {
            final ShelfStateSnapshot snapshot = new ShelfStateSnapshot(count);
            int saved = 0;
            for (int i = 0; i < mEntries.size(); i++) {
                final Entry entry = mEntries.valueAt(i);
                if (entry.mState != null) snapshot.put(saved++, entry.mKey, entry.mState);
            }
            return snapshot.toBundle(mFocusedKey);
        }
        final Entry[] selected = new Entry[mMaxSavedEntries];
        int selectedCount = 0;
        for (Entry e = mLruTail; e != null && selectedCount < mMaxSavedEntries; e = e.mPrev) {
            if (e.mState != null) selected[selectedCount++] = e;
        }
        Arrays.sort(selected, 0, selectedCount, KEY_ORDER);
        final ShelfStateSnapshot snapshot = new ShelfStateSnapshot(selectedCount);
        for (int i = 0; i < selectedCount; i++) {
            snapshot.put(i, selected[i].mKey, selected[i].mState);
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
        for (int i = 0; i < mEntries.size(); i++) setState(mEntries.valueAt(i), null);
        for (int i = 0; i < snapshot.size(); i++) {
            final Entry entry = entry(snapshot.keyAt(i));
            setState(entry, snapshot.stateAt(i));
            touch(entry);
        }
        mFocusedKey = snapshot.focusedKey();
        if (mFocusedKey != null) {
            final Entry focused = mEntries.get(mFocusedKey);
            if (focused != null) touch(focused);
        }
        trimToCapacity(null);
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
        final Entry entry = mEntries.get(key);
        if (entry != null) {
            removeEntry(entry);
        } else if (mFocusedKey != null && mFocusedKey == key) {
            mFocusedKey = null;
        }
    }

    void attaching(final AbstractAdapterView<?, ?> shelf) {
        final Binding binding = shelf.mShelfBinding;
        if (!current(binding)) return;
        final Entry entry = binding.mEntry;
        final AbstractAdapterView<?, ?> old = entry.owner();
        if (old == shelf) return;
        if (old != null) {
            capture(old, old.mShelfBinding);
            if (entry.owner() != old || shelf.mShelfBinding != binding || !current(binding)) return;
        }
        entry.mOwner = new WeakReference<>(shelf);
        touch(entry);
        // An outer AdapterView may have already measured the prepared rows before attaching them.
        final boolean prepared =
                binding.mPrepared
                        && binding.mPreparedState == entry.mState
                        && (!binding.mFromDetach
                                || shelf.sceneLayout().mCells.isEmpty()
                                || shelf.mBoundCachePreserver.isPreserved())
                        && (entry.mState == null
                                || shelf.getCount() > 0
                                || shelf.sceneLayout().mState.hasPendingRestore());
        binding.mPrepared = false;
        binding.mPreparedState = null;
        binding.mFromDetach = false;
        if (!prepared) shelf.restoreShelfState(entry.mState, ownsFocus(shelf));
        else if (ownsFocus(shelf)) shelf.sceneLayout().mFocus.restoreShelfFocus();
    }

    void detaching(final AbstractAdapterView<?, ?> shelf) {
        final Binding binding = shelf.mShelfBinding;
        if (!owns(shelf, binding)) return;
        capture(shelf, binding);
        if (owns(shelf, binding)) {
            binding.mEntry.mOwner = null;
            binding.mPrepared = binding.mEntry.mState != null;
            binding.mPreparedState = binding.mEntry.mState;
            binding.mFromDetach = binding.mPrepared;
            trimToCapacity(null);
        }
    }

    void focused(final AbstractAdapterView<?, ?> shelf) {
        final Binding binding = shelf.mShelfBinding;
        if (owns(shelf, binding)) {
            mFocusedKey = binding.mEntry.mKey;
            touch(binding.mEntry);
        }
    }

    boolean ownsFocus(final AbstractAdapterView<?, ?> shelf) {
        final Binding binding = shelf.mShelfBinding;
        return owns(shelf, binding) && mFocusedKey != null && mFocusedKey == binding.mEntry.mKey;
    }

    private void capture(final AbstractAdapterView<?, ?> shelf, final Binding binding) {
        if (!owns(shelf, binding) || binding.mCapturing) return;
        binding.mCapturing = true;
        try {
            final StableLayoutManagerState state = shelf.sceneLayout().mState.captureShelfState();
            if (owns(shelf, binding)) {
                setState(binding.mEntry, state);
                touch(binding.mEntry);
                trimToCapacity(binding.mEntry);
            }
        } finally {
            binding.mCapturing = false;
        }
    }

    private boolean owns(final AbstractAdapterView<?, ?> shelf, final Binding binding) {
        return current(binding)
                && binding == shelf.mShelfBinding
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
            linkTail(entry);
            trimToCapacity(entry);
        } else {
            touch(entry);
        }
        return entry;
    }

    private void setState(final Entry entry, final StableLayoutManagerState state) {
        final boolean had = entry.mState != null;
        final boolean has = state != null;
        entry.mState = state;
        if (!had && has) {
            mSavedStateCount++;
        } else if (had && !has) {
            mSavedStateCount--;
        }
    }

    private void removeEntry(final Entry entry) {
        if (entry.mState != null) {
            mSavedStateCount--;
        }
        mEntries.remove(entry.mKey);
        unlink(entry);
        if (mFocusedKey != null && mFocusedKey == entry.mKey) mFocusedKey = null;
    }

    private void linkTail(final Entry entry) {
        entry.mPrev = mLruTail;
        entry.mNext = null;
        if (mLruTail != null) {
            mLruTail.mNext = entry;
        } else {
            mLruHead = entry;
        }
        mLruTail = entry;
    }

    private void unlink(final Entry entry) {
        final Entry prev = entry.mPrev;
        final Entry next = entry.mNext;
        if (prev != null) {
            prev.mNext = next;
        } else if (mLruHead == entry) {
            mLruHead = next;
        }
        if (next != null) {
            next.mPrev = prev;
        } else if (mLruTail == entry) {
            mLruTail = prev;
        }
        entry.mPrev = null;
        entry.mNext = null;
    }

    private void touch(final Entry entry) {
        if (entry == mLruTail) return;
        unlink(entry);
        linkTail(entry);
    }

    private void trimToCapacity(final Entry keep) {
        if (mSavedStateCount > mMaxSavedEntries) {
            for (Entry e = mLruHead; e != null && mSavedStateCount > mMaxSavedEntries; ) {
                final Entry next = e.mNext;
                if (e != keep && e.mState != null && e.owner() == null) {
                    removeEntry(e);
                }
                e = next;
            }
        }
        int unsavedCount = mEntries.size() - mSavedStateCount;
        if (unsavedCount > mMaxSavedEntries) {
            for (Entry e = mLruHead; e != null && unsavedCount > mMaxSavedEntries; ) {
                final Entry next = e.mNext;
                if (e != keep && e.mState == null && e.owner() == null) {
                    removeEntry(e);
                    unsavedCount--;
                }
                e = next;
            }
        }
    }

    private static final class KeyOrder implements Comparator<Entry> {
        @Override
        public int compare(final Entry left, final Entry right) {
            return Long.compare(left.mKey, right.mKey);
        }
    }

    private static final class Entry {
        final long mKey;
        WeakReference<AbstractAdapterView<?, ?>> mOwner;
        StableLayoutManagerState mState;
        Entry mPrev;
        Entry mNext;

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
