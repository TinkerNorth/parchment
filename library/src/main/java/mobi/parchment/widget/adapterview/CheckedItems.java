// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Build;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Adapter;
import android.widget.ListAdapter;
import java.util.Arrays;

/**
 * Manages stable-ID multi-selection state for an {@link AbstractAdapterView}.
 *
 * <p>Stable keys are the selection; ordinal hints keep range and edit lookups local.
 */
final class CheckedItems extends CollectionHostExtension {
    private static final String STABLE_IDS_REQUIRED =
            "Multi-selection requires stable adapter IDs.";
    private static final String UNIQUE_IDS_REQUIRED =
            "Multi-selection requires unique stable adapter IDs.";
    private static final int DEFAULT_HASH_CAPACITY = 16;
    private static final int NONE = -1;

    private final AbstractAdapterView<?, ?> mHost;
    private final AdapterViewManager mBindings;
    private LongIntTable mChecked = new LongIntTable();
    private LongIntTable mRangeBase;
    private boolean mHasAnchor;
    private long mAnchor;
    private int mAnchorPosition;
    private boolean mAwaitingRestore;
    private boolean mRestoreRequired;
    private int mHandledKey = KeyEvent.KEYCODE_UNKNOWN;

    CheckedItems(final AbstractAdapterView<?, ?> host, final AdapterViewManager bindings) {
        super(CAP_KEY | CAP_CLICK | CAP_ITEM_A11Y | CAP_CHILD_EVENTS, PRIORITY_CHOICE);
        mHost = host;
        mBindings = bindings;
    }

    void attachExtension() {
        mHost.extensions().register(this);
    }

    void detachExtension() {
        mHandledKey = KeyEvent.KEYCODE_UNKNOWN;
        unregisterFromHost();
    }

    @Override
    boolean onHostKeyEvent(final KeyEvent event, final CollectionNavigation navigation) {
        final int key = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_UP && mHandledKey == key) {
            mHandledKey = KeyEvent.KEYCODE_UNKNOWN;
            return true;
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN || !mHost.isEnabled()) return false;
        final boolean cancel = key == KeyEvent.KEYCODE_ESCAPE || key == KeyEvent.KEYCODE_BUTTON_B;
        if (cancel && event.getRepeatCount() > 0) return mHandledKey == key;
        final View focus = mHost.findFocus();
        if (focus != null && focus.onCheckIsTextEditor()) return false;
        final int focusPos = mHost.getPositionForView(focus);
        final int before = focusPos >= 0 ? focusPos : mHost.getSelectedItemPosition();
        final boolean arrow = CollectionNavigation.isDirectionalKey(key);
        if (event.hasModifiers(KeyEvent.META_CTRL_ON)
                && key == KeyEvent.KEYCODE_SPACE
                && mHost.isItemEnabled(null, before)) {
            if (event.getRepeatCount() == 0) set(before, !checked(before));
        } else if ((event.hasModifiers(KeyEvent.META_SHIFT_ON)
                        || event.hasModifiers(KeyEvent.META_CTRL_ON | KeyEvent.META_SHIFT_ON))
                && navigation.move(key, event.getRepeatCount() > 0)) {
            final int afterPos = mHost.getPositionForView(mHost.findFocus());
            final int after = afterPos >= 0 ? afterPos : mHost.getSelectedItemPosition();
            if (after != before && mHost.isItemEnabled(null, after)) {
                range(before < 0 ? after : before, after, event.isCtrlPressed());
            }
        } else if (event.hasModifiers(KeyEvent.META_CTRL_ON) && arrow) {
            endRange();
            if (!navigation.move(key, event.getRepeatCount() > 0)) return false;
        } else if (event.hasModifiers(KeyEvent.META_CTRL_ON) && key == KeyEvent.KEYCODE_A) {
            if (event.getRepeatCount() == 0) selectAll();
        } else if (event.hasNoModifiers() && cancel && !mChecked.isEmpty()) {
            clear();
        } else {
            if (event.hasNoModifiers() && arrow) endRange();
            return false;
        }
        mHandledKey = key;
        return true;
    }

    @Override
    void onItemClick(final int position, final int modifiers) {
        if ((modifiers & KeyEvent.META_SHIFT_ON) != 0
                && mHasAnchor
                && mHost.isItemEnabled(null, position)) {
            range(mAnchorPosition, position, (modifiers & KeyEvent.META_CTRL_ON) != 0);
        } else {
            set(position, !checked(position));
        }
    }

    @Override
    void onChildAttached(final View child) {
        bind(child);
    }

    @Override
    void onPopulateItemAccessibility(final int position, final AccessibilityNodeInfo info) {
        final boolean checked = checked(position);
        info.setCheckable(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            info.setChecked(
                    checked
                            ? AccessibilityNodeInfo.CHECKED_STATE_TRUE
                            : AccessibilityNodeInfo.CHECKED_STATE_FALSE);
        } else {
            setLegacyChecked(info, checked);
        }
        info.setSelected(checked);
        info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SELECT);
        info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_SELECTION);
        if (mHost.isItemEnabled(null, position)) {
            info.addAction(
                    checked
                            ? AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_SELECTION
                            : AccessibilityNodeInfo.AccessibilityAction.ACTION_SELECT);
        }
    }

    static void requireKeys(final Adapter adapter) {
        if (adapter != null && !adapter.hasStableIds()) {
            throw new IllegalArgumentException(STABLE_IDS_REQUIRED);
        }
    }

    long[] ids() {
        return mChecked.toKeyArray();
    }

    CheckedIds snapshot() {
        if (mRestoreRequired) return CheckedIds.EXTERNAL;
        return mChecked.captureSnapshot();
    }

    boolean restoreRequired() {
        return mRestoreRequired;
    }

    LongIntTable captureLassoSnapshot() {
        return mChecked.copy();
    }

    int applyLassoRange(
            final LongIntTable snapshot,
            final int anchorPosition,
            final int currentPosition,
            final boolean targetChecked) {
        final Adapter adapter = mHost.getAdapter();
        if (adapter == null || !mHost.isEnabled()) {
            return mChecked.size();
        }
        final int count = adapter.getCount();
        if (count <= 0) {
            endRange();
            if (!mChecked.isEmpty()) {
                mChecked.clear();
                changed();
            }
            return 0;
        }
        endRange();
        populateLiveFromSnapshot(snapshot, adapter);
        final int from = Math.max(0, Math.min(anchorPosition, currentPosition));
        final int to = Math.min(count - 1, Math.max(anchorPosition, currentPosition));
        final ListAdapter listAdapter =
                adapter instanceof ListAdapter ? (ListAdapter) adapter : null;
        for (int pos = from; pos <= to; pos++) {
            if (listAdapter == null || listAdapter.isEnabled(pos)) {
                final long id = adapter.getItemId(pos);
                if (targetChecked) {
                    mChecked.put(id, pos);
                } else {
                    mChecked.remove(id);
                }
            }
        }
        mHasAnchor = true;
        mAnchorPosition = anchorPosition;
        mAnchor =
                anchorPosition >= 0 && anchorPosition < count
                        ? adapter.getItemId(anchorPosition)
                        : 0L;
        changed();
        return mChecked.size();
    }

    void restoreLassoSnapshot(final LongIntTable snapshot) {
        final Adapter adapter = mHost.getAdapter();
        endRange();
        if (adapter == null) {
            if (!mChecked.isEmpty()) {
                mChecked.clear();
                changed();
            }
            return;
        }
        final long[] before = ids();
        populateLiveFromSnapshot(snapshot, adapter);
        final long[] after = ids();
        boolean equal = before.length == after.length;
        for (int index = 0; equal && index < before.length; index++) {
            equal = before[index] == after[index];
        }
        if (!equal) {
            changed();
        } else {
            redraw();
        }
    }

    private void populateLiveFromSnapshot(final LongIntTable source, final Adapter adapter) {
        mChecked.clear();
        if (source.isEmpty()) {
            return;
        }
        final int count = adapter.getCount();
        if (count <= 0) {
            return;
        }
        if (adapter instanceof StableIdLookup) {
            final StableIdLookup lookup = (StableIdLookup) adapter;
            for (int slot = source.head(); slot != NONE; slot = source.next(slot)) {
                final long id = source.keyAt(slot);
                final int pos = lookup.positionForStableId(id);
                if (pos >= 0 && pos < count && adapter.getItemId(pos) == id) {
                    mChecked.put(id, pos);
                }
            }
            return;
        }
        boolean needsScan = false;
        for (int slot = source.head(); slot != NONE; slot = source.next(slot)) {
            final long id = source.keyAt(slot);
            final int hint = source.valueAt(slot);
            if (hint >= 0 && hint < count && adapter.getItemId(hint) == id) {
                mChecked.put(id, hint);
            } else {
                needsScan = true;
            }
        }
        if (!needsScan) {
            return;
        }
        final int slotLimit = source.slotLimit();
        final boolean[] found = new boolean[slotLimit];
        final int[] livePositions = new int[slotLimit];
        for (int pos = 0; pos < count; pos++) {
            final int slot = source.findSlot(adapter.getItemId(pos));
            if (slot != NONE && !found[slot]) {
                found[slot] = true;
                livePositions[slot] = pos;
            }
        }
        mChecked.clear();
        for (int slot = source.head(); slot != NONE; slot = source.next(slot)) {
            if (found[slot]) {
                mChecked.put(source.keyAt(slot), livePositions[slot]);
            }
        }
    }

    boolean checked(final int position) {
        if (mChecked.isEmpty() || !mBindings.hasStableIdAt(position)) {
            return false;
        }
        return mChecked.containsKey(mBindings.stableIdValueAt(position));
    }

    void restoreState(final long[] ids) {
        if (ids == null) {
            requireRestore();
        } else {
            restore(ids);
        }
    }

    void requireRestore() {
        mHost.installCheckedItems(this);
        endRange();
        mChecked = new LongIntTable();
        mRestoreRequired = true;
        mAwaitingRestore = false;
        final boolean visibleChanged = redraw();
        if (visibleChanged) {
            mHost.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
        }
    }

    void restore(final long[] ids) {
        final LongIntTable restored = new LongIntTable(ids.length);
        for (final long id : ids) {
            restored.put(id, LayoutManager.INVALID_POSITION);
        }
        final int restoredCount = restored.size();
        final int swap = mBindings.adapterSwapGeneration();
        final boolean waitingForFirstSnapshot = restoredCount > 0 && mHost.getCount() == 0;
        if (!mBindings.isAdapterSwapCurrent(swap)) return;
        if (restoredCount > 0 && !waitingForFirstSnapshot) {
            reconcile(restored, null, true, swap);
            if (!mBindings.isAdapterSwapCurrent(swap)) return;
        }
        mHost.installCheckedItems(this);
        endRange();
        mRestoreRequired = false;
        mChecked = restored;
        mAwaitingRestore = waitingForFirstSnapshot;
        if (waitingForFirstSnapshot) return;
        finishReconciliation(restoredCount);
    }

    void updated(final AdapterUpdate update) {
        final int swap = mBindings.adapterSwapGeneration();
        final boolean waitingForFirstSnapshot = mAwaitingRestore && mHost.getCount() == 0;
        if (waitingForFirstSnapshot || !mBindings.isAdapterSwapCurrent(swap)) return;
        final boolean resolveById = mAwaitingRestore || update == null;
        final int previousCount = mChecked.size();
        if (previousCount > 0) {
            reconcile(mChecked, update, resolveById, swap);
            if (!mBindings.isAdapterSwapCurrent(swap)) return;
        }
        mAwaitingRestore = false;
        endRange();
        finishReconciliation(previousCount);
    }

    private void finishReconciliation(final int expectedCount) {
        final boolean visibleChanged = redraw();
        final boolean membershipChanged = expectedCount != mChecked.size();
        if (visibleChanged || membershipChanged) {
            mHost.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
        }
        if (membershipChanged) {
            mHost.checkedItemsChanged();
        }
    }

    // A nested adapter replacement reconciles the same slots. Do not apply the old scan's
    // position hints or removals once the new adapter owns the checked keys.
    private void reconcile(
            final LongIntTable checked,
            final AdapterUpdate update,
            final boolean resolveById,
            final int swap) {
        final int initialCap = Math.max(DEFAULT_HASH_CAPACITY, checked.size());
        int[] updatedSlots = null;
        int[] updatedPositions = null;
        int updatedCount = 0;
        int[] missingSlots = null;
        int missingCount = 0;

        for (int slot = checked.head(); slot != NONE; slot = checked.next(slot)) {
            final long key = checked.keyAt(slot);
            final int oldPosition = checked.valueAt(slot);
            final int candidate =
                    update != null && oldPosition >= 0
                            ? update.mapPosition(oldPosition)
                            : oldPosition;
            final boolean matches =
                    candidate >= 0
                            && mBindings.hasStableIdAt(candidate)
                            && mBindings.stableIdValueAt(candidate) == key;
            if (!mBindings.isAdapterSwapCurrent(swap)) return;
            if (matches) {
                if (candidate != oldPosition) {
                    if (updatedSlots == null) {
                        updatedSlots = new int[initialCap];
                        updatedPositions = new int[initialCap];
                    } else if (updatedCount == updatedSlots.length) {
                        updatedSlots = Arrays.copyOf(updatedSlots, updatedSlots.length * 2);
                        updatedPositions =
                                Arrays.copyOf(updatedPositions, updatedPositions.length * 2);
                    }
                    updatedSlots[updatedCount] = slot;
                    updatedPositions[updatedCount++] = candidate;
                }
            } else {
                if (missingSlots == null) {
                    missingSlots = new int[initialCap];
                } else if (missingCount == missingSlots.length) {
                    missingSlots = Arrays.copyOf(missingSlots, missingSlots.length * 2);
                }
                missingSlots[missingCount++] = slot;
            }
        }

        if (resolveById && missingCount > 0) {
            final Adapter adapter = mHost.getAdapter();
            final boolean stable = adapter != null && adapter.hasStableIds();
            if (!mBindings.isAdapterSwapCurrent(swap)) return;
            if (stable) {
                if (adapter instanceof StableIdLookup) {
                    int write = 0;
                    for (int i = 0; i < missingCount; i++) {
                        final int slot = missingSlots[i];
                        final int position =
                                mBindings.findStableIdPrimitive(
                                        checked.keyAt(slot), LayoutManager.INVALID_POSITION);
                        if (!mBindings.isAdapterSwapCurrent(swap)) return;
                        if (position >= 0) {
                            if (updatedSlots == null) {
                                updatedSlots = new int[initialCap];
                                updatedPositions = new int[initialCap];
                            } else if (updatedCount == updatedSlots.length) {
                                updatedSlots = Arrays.copyOf(updatedSlots, updatedSlots.length * 2);
                                updatedPositions =
                                        Arrays.copyOf(
                                                updatedPositions, updatedPositions.length * 2);
                            }
                            updatedSlots[updatedCount] = slot;
                            updatedPositions[updatedCount++] = position;
                        } else {
                            missingSlots[write++] = slot;
                        }
                    }
                    missingCount = write;
                } else {
                    final int count = adapter.getCount();
                    if (!mBindings.isAdapterSwapCurrent(swap)) return;
                    final int slotLimit = checked.slotLimit();
                    final boolean[] seen = new boolean[slotLimit];
                    final int[] foundPositions = new int[slotLimit];
                    for (int pos = 0; pos < count; pos++) {
                        final int slot = checked.findSlot(adapter.getItemId(pos));
                        if (!mBindings.isAdapterSwapCurrent(swap)) return;
                        if (slot == NONE) continue;
                        if (seen[slot]) throw new IllegalArgumentException(UNIQUE_IDS_REQUIRED);
                        seen[slot] = true;
                        foundPositions[slot] = pos;
                    }
                    int write = 0;
                    for (int i = 0; i < missingCount; i++) {
                        final int slot = missingSlots[i];
                        if (seen[slot]) {
                            if (updatedSlots == null) {
                                updatedSlots = new int[initialCap];
                                updatedPositions = new int[initialCap];
                            } else if (updatedCount == updatedSlots.length) {
                                updatedSlots = Arrays.copyOf(updatedSlots, updatedSlots.length * 2);
                                updatedPositions =
                                        Arrays.copyOf(
                                                updatedPositions, updatedPositions.length * 2);
                            }
                            updatedSlots[updatedCount] = slot;
                            updatedPositions[updatedCount++] = foundPositions[slot];
                        } else {
                            missingSlots[write++] = slot;
                        }
                    }
                    missingCount = write;
                }
            }
        }

        for (int i = 0; i < updatedCount; i++) {
            checked.setValueAt(updatedSlots[i], updatedPositions[i]);
        }
        for (int i = 0; i < missingCount; i++) {
            checked.removeSlot(missingSlots[i]);
        }
    }

    boolean bind(final View row) {
        final boolean before = row.isActivated();
        final boolean activated;
        if (mChecked.isEmpty() || !mBindings.hasStableIds() || !mBindings.hasRecordedId(row)) {
            activated = false;
        } else {
            activated = mChecked.containsKey(mBindings.recordedIdValue(row));
        }
        if (before != activated) {
            row.setActivated(activated);
            return row.isActivated() != before;
        }
        return false;
    }

    void set(final int position, final boolean checked) {
        if (!mHost.isItemEnabled(null, position) || checked(position) == checked) return;
        endRange();
        final long id = mHost.getItemIdAtPosition(position);
        if (checked) mChecked.put(id, position);
        else mChecked.remove(id);
        mHasAnchor = true;
        mAnchor = id;
        mAnchorPosition = position;
        changed();
    }

    void clear() {
        mRestoreRequired = false;
        mAwaitingRestore = false;
        mHandledKey = KeyEvent.KEYCODE_UNKNOWN;
        endRange();
        if (mChecked.isEmpty()) return;
        mChecked = new LongIntTable();
        changed();
    }

    void endRange() {
        mRangeBase = null;
        mHasAnchor = false;
        mAnchor = 0L;
    }

    private void selectAll() {
        endRange();
        final Adapter adapter = mHost.getAdapter();
        if (adapter == null || !mHost.isEnabled()) return;
        final int count = adapter.getCount();
        if (count <= 0) return;
        final int previous = mChecked.size();
        final boolean presized = mChecked.isEmpty() && count > DEFAULT_HASH_CAPACITY;
        if (presized) {
            mChecked = new LongIntTable(count);
        }
        final ListAdapter listAdapter =
                adapter instanceof ListAdapter ? (ListAdapter) adapter : null;
        for (int pos = 0; pos < count; pos++) {
            if (listAdapter == null || listAdapter.isEnabled(pos)) {
                mChecked.put(adapter.getItemId(pos), pos);
            }
        }
        if (presized && mChecked.isEmpty()) {
            mChecked = new LongIntTable();
        }
        if (previous != mChecked.size()) changed();
    }

    private void range(final int start, final int end, final boolean additive) {
        final Adapter adapter = mHost.getAdapter();
        if (adapter == null || !mHost.isEnabled()) return;
        final int count = adapter.getCount();
        if (mRangeBase == null) {
            mRangeBase = additive ? mChecked.copy() : new LongIntTable();
            mAnchor = start >= 0 && start < count ? adapter.getItemId(start) : 0L;
            mHasAnchor = true;
            mAnchorPosition = start;
        }
        mChecked.clear();
        mChecked.putAll(mRangeBase);
        final int from = Math.max(0, Math.min(mAnchorPosition, end));
        final int to = Math.min(count - 1, Math.max(mAnchorPosition, end));
        final ListAdapter listAdapter =
                adapter instanceof ListAdapter ? (ListAdapter) adapter : null;
        for (int pos = from; pos <= to; pos++) {
            if (listAdapter == null || listAdapter.isEnabled(pos)) {
                mChecked.put(adapter.getItemId(pos), pos);
            }
        }
        changed();
    }

    boolean action(final int position, final int action) {
        if (action != AccessibilityNodeInfo.ACTION_SELECT
                && action != AccessibilityNodeInfo.ACTION_CLEAR_SELECTION) return false;
        final boolean select = action == AccessibilityNodeInfo.ACTION_SELECT;
        if (!mHost.isItemEnabled(null, position) || select == checked(position)) return false;
        set(position, select);
        return true;
    }

    @SuppressWarnings("deprecation") // setChecked(boolean) supports Android 21 through 35.
    private static void setLegacyChecked(final AccessibilityNodeInfo info, final boolean checked) {
        info.setChecked(checked);
    }

    private void changed() {
        mRestoreRequired = false;
        redraw();
        mHost.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
        mHost.checkedItemsChanged();
    }

    private boolean redraw() {
        boolean changed = false;
        final int count = mHost.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = mHost.getChildAt(index);
            if (bind(child)) changed = true;
        }
        return changed;
    }

    /**
     * Zero-boxing insertion-ordered primitive {@code long -> int} hash table preserving exact
     * insertion order with O(1) lookup, update, and removal.
     */
    static final class LongIntTable {
        private long[] mKeys;
        private int[] mValues;
        private int[] mOrderPrev;
        private int[] mOrderNext;
        private int[] mBuckets;
        private int[] mBucketNext;
        private int mHead = NONE;
        private int mTail = NONE;
        private int mFreeHead = NONE;
        private int mSlotLimit;
        private int mSize;

        LongIntTable() {}

        LongIntTable(final int expectedSize) {
            if (expectedSize > 0) {
                growEntries(expectedSize);
                mBuckets = new int[bucketCapacityFor(expectedSize)];
                Arrays.fill(mBuckets, NONE);
            }
        }

        int size() {
            return mSize;
        }

        boolean isEmpty() {
            return mSize == 0;
        }

        int head() {
            return mHead;
        }

        int next(final int slot) {
            return mOrderNext[slot];
        }

        long keyAt(final int slot) {
            return mKeys[slot];
        }

        int valueAt(final int slot) {
            return mValues[slot];
        }

        void setValueAt(final int slot, final int value) {
            mValues[slot] = value;
        }

        int slotLimit() {
            return mSlotLimit;
        }

        boolean containsKey(final long key) {
            return findSlot(key) != NONE;
        }

        int findSlot(final long key) {
            if (mSize == 0 || mBuckets == null) return NONE;
            int slot = mBuckets[mix(key) & (mBuckets.length - 1)];
            while (slot != NONE) {
                if (mKeys[slot] == key) return slot;
                slot = mBucketNext[slot];
            }
            return NONE;
        }

        void put(final long key, final int value) {
            final long[] existingKeys = mKeys;
            if (mBuckets != null && existingKeys != null && mSize > 0) {
                int existing = mBuckets[mix(key) & (mBuckets.length - 1)];
                while (existing != NONE) {
                    if (existingKeys[existing] == key) {
                        mValues[existing] = value;
                        return;
                    }
                    existing = mBucketNext[existing];
                }
            }
            final int slot;
            if (mFreeHead != NONE) {
                slot = mFreeHead;
                mFreeHead = mOrderNext[slot];
            } else {
                if (mKeys == null || mSlotLimit == mKeys.length) {
                    growEntries(mKeys == null ? DEFAULT_HASH_CAPACITY : mKeys.length * 2);
                }
                slot = mSlotLimit++;
            }
            if (mBuckets == null || mSize + 1 > ((mBuckets.length * 3) >>> 2)) {
                rehash(bucketCapacityFor(mSize + 1));
            }
            final long[] keys = mKeys;
            if (keys == null) {
                throw new IllegalStateException("CheckedItems key storage not initialized");
            }
            final int bucket = mix(key) & (mBuckets.length - 1);
            keys[slot] = key;
            mValues[slot] = value;
            mBucketNext[slot] = mBuckets[bucket];
            mBuckets[bucket] = slot;
            mOrderPrev[slot] = mTail;
            mOrderNext[slot] = NONE;
            if (mTail != NONE) {
                mOrderNext[mTail] = slot;
            } else {
                mHead = slot;
            }
            mTail = slot;
            mSize++;
        }

        boolean remove(final long key) {
            final int slot = findSlot(key);
            if (slot == NONE) return false;
            removeSlot(slot);
            return true;
        }

        void removeSlot(final int slot) {
            final int bucket = mix(mKeys[slot]) & (mBuckets.length - 1);
            int prevBucket = NONE;
            int curr = mBuckets[bucket];
            while (curr != NONE) {
                if (curr == slot) {
                    if (prevBucket == NONE) {
                        mBuckets[bucket] = mBucketNext[curr];
                    } else {
                        mBucketNext[prevBucket] = mBucketNext[curr];
                    }
                    break;
                }
                prevBucket = curr;
                curr = mBucketNext[curr];
            }
            final int prev = mOrderPrev[slot];
            final int next = mOrderNext[slot];
            if (prev != NONE) {
                mOrderNext[prev] = next;
            } else {
                mHead = next;
            }
            if (next != NONE) {
                mOrderPrev[next] = prev;
            } else {
                mTail = prev;
            }
            mOrderNext[slot] = mFreeHead;
            mFreeHead = slot;
            mSize--;
        }

        void clear() {
            mHead = NONE;
            mTail = NONE;
            mFreeHead = NONE;
            mSlotLimit = 0;
            mSize = 0;
            if (mBuckets != null) {
                Arrays.fill(mBuckets, NONE);
            }
        }

        LongIntTable copy() {
            final LongIntTable clone = new LongIntTable(mSize);
            for (int slot = mHead; slot != NONE; slot = mOrderNext[slot]) {
                clone.put(mKeys[slot], mValues[slot]);
            }
            return clone;
        }

        void putAll(final LongIntTable other) {
            if (other.mSize == 0) return;
            for (int slot = other.mHead; slot != NONE; slot = other.mOrderNext[slot]) {
                put(other.mKeys[slot], other.mValues[slot]);
            }
        }

        long[] toKeyArray() {
            final long[] out = new long[mSize];
            int index = 0;
            for (int slot = mHead; slot != NONE; slot = mOrderNext[slot]) {
                out[index++] = mKeys[slot];
            }
            return out;
        }

        CheckedIds captureSnapshot() {
            if (mSize == 0) return CheckedIds.capture(null, null, NONE, 0);
            return CheckedIds.capture(mKeys, mOrderNext, mHead, mSize);
        }

        private void growEntries(final int newCapacity) {
            final int cap = Math.max(DEFAULT_HASH_CAPACITY, newCapacity);
            if (mKeys == null) {
                mKeys = new long[cap];
                mValues = new int[cap];
                mOrderPrev = new int[cap];
                mOrderNext = new int[cap];
                mBucketNext = new int[cap];
            } else {
                mKeys = Arrays.copyOf(mKeys, cap);
                mValues = Arrays.copyOf(mValues, cap);
                mOrderPrev = Arrays.copyOf(mOrderPrev, cap);
                mOrderNext = Arrays.copyOf(mOrderNext, cap);
                mBucketNext = Arrays.copyOf(mBucketNext, cap);
            }
        }

        private void rehash(final int newBucketCount) {
            final int[] buckets = new int[newBucketCount];
            Arrays.fill(buckets, NONE);
            final int mask = newBucketCount - 1;
            for (int slot = mHead; slot != NONE; slot = mOrderNext[slot]) {
                final int b = mix(mKeys[slot]) & mask;
                mBucketNext[slot] = buckets[b];
                buckets[b] = slot;
            }
            mBuckets = buckets;
        }

        private static int mix(final long key) {
            long h = key ^ (key >>> 32);
            h ^= (h >>> 16);
            return (int) h;
        }

        private static int bucketCapacityFor(final int expectedSize) {
            final long needed = ((long) expectedSize * 4L) / 3L + 1L;
            if (needed <= DEFAULT_HASH_CAPACITY) return DEFAULT_HASH_CAPACITY;
            if (needed >= (1L << 30)) return 1 << 30;
            final int cap = Integer.highestOneBit((int) (needed - 1L)) << 1;
            return Math.max(DEFAULT_HASH_CAPACITY, cap);
        }
    }
}
