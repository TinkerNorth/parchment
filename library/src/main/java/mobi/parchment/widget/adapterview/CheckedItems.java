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
import androidx.annotation.NonNull;
import java.util.Arrays;

/**
 * Manages stable-ID multi-selection state for an {@link AbstractAdapterView}.
 *
 * <p>Stable keys are the selection; ordinal hints keep range and edit lookups local.
 */
public final class CheckedItems {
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
        mHost = host;
        mBindings = bindings;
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

    /**
     * Returns whether the item at {@code position} is currently checked.
     *
     * @param position adapter item position
     * @return {@code true} if the item is checked
     */
    public boolean isChecked(final int position) {
        return checked(position);
    }

    /**
     * Updates the checked state of an enabled item at {@code position}.
     *
     * @param position adapter item position
     * @param checked {@code true} to check the item, {@code false} to uncheck it
     */
    public void setChecked(final int position, final boolean checked) {
        set(position, checked);
    }

    /**
     * Returns the number of currently checked items.
     *
     * @return checked item count
     */
    public int getCheckedCount() {
        return mChecked.size();
    }

    /**
     * Returns a snapshot of the checked stable item IDs in selection order.
     *
     * @return array of checked stable item IDs
     */
    @NonNull
    public long[] getCheckedIds() {
        return ids();
    }

    /** Clears all checked items and any active range anchor. */
    public void clearChoices() {
        clear();
    }

    static final class LassoSnapshot {
        final LongIntTable mTable;

        LassoSnapshot(final LongIntTable table) {
            mTable = table;
        }
    }

    LassoSnapshot captureLassoSnapshot() {
        return new LassoSnapshot(mChecked.copy());
    }

    int applyLassoRange(
            final LassoSnapshot snapshot,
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

    void restoreLassoSnapshot(final LassoSnapshot snapshot) {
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

    private void populateLiveFromSnapshot(final LassoSnapshot snapshot, final Adapter adapter) {
        mChecked.clear();
        final LongIntTable source = snapshot.mTable;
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
        final boolean waitingForFirstSnapshot = restoredCount > 0 && mHost.getCount() == 0;
        if (restoredCount > 0 && !waitingForFirstSnapshot) {
            final Reconciliation reconciliation = new Reconciliation(restoredCount);
            collectPositions(restored, null, reconciliation);
            if (reconciliation.hasMissing()) {
                resolveMissing(restored, reconciliation);
            }
            reconciliation.applyTo(restored);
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
        final boolean waitingForFirstSnapshot = mAwaitingRestore && mHost.getCount() == 0;
        if (waitingForFirstSnapshot) return;
        final boolean resolveById = mAwaitingRestore || update == null;
        final int previousCount = mChecked.size();
        if (previousCount > 0) {
            final int expectedCapacity = mAwaitingRestore ? previousCount : DEFAULT_HASH_CAPACITY;
            final Reconciliation reconciliation = new Reconciliation(expectedCapacity);
            collectPositions(mChecked, update, reconciliation);
            if (resolveById && reconciliation.hasMissing()) {
                resolveMissing(mChecked, reconciliation);
            }
            mAwaitingRestore = false;
            endRange();
            reconciliation.applyTo(mChecked);
        } else {
            mAwaitingRestore = false;
            endRange();
        }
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

    private void collectPositions(
            final LongIntTable checked,
            final AdapterUpdate update,
            final Reconciliation reconciliation) {
        for (int slot = checked.head(); slot != NONE; slot = checked.next(slot)) {
            final long key = checked.keyAt(slot);
            final int oldPosition = checked.valueAt(slot);
            final int candidate =
                    update != null && oldPosition >= 0
                            ? update.mapPosition(oldPosition)
                            : oldPosition;
            final boolean matchesCandidate =
                    candidate >= 0
                            && mBindings.hasStableIdAt(candidate)
                            && mBindings.stableIdValueAt(candidate) == key;
            if (matchesCandidate) {
                if (candidate != oldPosition) {
                    reconciliation.recordUpdated(slot, candidate);
                }
            } else {
                reconciliation.recordMissing(slot);
            }
        }
    }

    private void resolveMissing(final LongIntTable checked, final Reconciliation reconciliation) {
        final Adapter adapter = mHost.getAdapter();
        if (adapter == null || !adapter.hasStableIds()) return;
        if (adapter instanceof StableIdLookup) {
            reconciliation.resolveIndexed(checked, mBindings);
        } else {
            resolveByScan(adapter, checked, reconciliation);
        }
    }

    private void resolveByScan(
            final Adapter adapter,
            final LongIntTable checked,
            final Reconciliation reconciliation) {
        final int count = adapter.getCount();
        final int slotLimit = checked.slotLimit();
        final boolean[] seen = new boolean[slotLimit];
        final int[] foundPositions = new int[slotLimit];
        for (int pos = 0; pos < count; pos++) {
            final long key = adapter.getItemId(pos);
            final int slot = checked.findSlot(key);
            if (slot == NONE) continue;
            if (seen[slot]) throw new IllegalArgumentException(UNIQUE_IDS_REQUIRED);
            seen[slot] = true;
            foundPositions[slot] = pos;
        }
        reconciliation.resolveFromScan(seen, foundPositions);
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

    private boolean enabled(final int position) {
        return mHost.isItemEnabled(null, position);
    }

    void set(final int position, final boolean checked) {
        if (!enabled(position) || checked(position) == checked) return;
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

    boolean key(final KeyEvent event, final CollectionNavigation navigation) {
        final int key = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_UP && mHandledKey == key) {
            mHandledKey = KeyEvent.KEYCODE_UNKNOWN;
            return true;
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN || !mHost.isEnabled()) return false;
        final View focus = mHost.findFocus();
        if (focus != null && focus.onCheckIsTextEditor()) return false;
        final int before = cursor();
        if (event.hasModifiers(KeyEvent.META_CTRL_ON)
                && key == KeyEvent.KEYCODE_SPACE
                && enabled(before)) {
            if (event.getRepeatCount() == 0) set(before, !checked(before));
        } else if ((event.hasModifiers(KeyEvent.META_SHIFT_ON)
                        || event.hasModifiers(KeyEvent.META_CTRL_ON | KeyEvent.META_SHIFT_ON))
                && navigation.move(key, event.getRepeatCount() > 0)) {
            final int after = cursor();
            if (after != before && enabled(after))
                range(before < 0 ? after : before, after, event.isCtrlPressed());
        } else if (event.hasModifiers(KeyEvent.META_CTRL_ON) && isArrow(key)) {
            endRange();
            if (!navigation.move(key, event.getRepeatCount() > 0)) return false;
        } else if (event.hasModifiers(KeyEvent.META_CTRL_ON) && key == KeyEvent.KEYCODE_A) {
            if (event.getRepeatCount() == 0) selectAll();
        } else if (event.hasNoModifiers()
                && (key == KeyEvent.KEYCODE_ESCAPE || key == KeyEvent.KEYCODE_BUTTON_B)
                && !mChecked.isEmpty()) {
            clear();
        } else {
            if (event.hasNoModifiers() && isArrow(key)) endRange();
            return false;
        }
        mHandledKey = key;
        return true;
    }

    private static boolean isArrow(final int key) {
        return key == KeyEvent.KEYCODE_DPAD_LEFT
                || key == KeyEvent.KEYCODE_DPAD_RIGHT
                || key == KeyEvent.KEYCODE_DPAD_UP
                || key == KeyEvent.KEYCODE_DPAD_DOWN;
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

    private int cursor() {
        final int position = mHost.getPositionForView(mHost.findFocus());
        return position >= 0 ? position : mHost.getSelectedItemPosition();
    }

    void click(final int position, final int modifiers) {
        if ((modifiers & KeyEvent.META_SHIFT_ON) != 0 && mHasAnchor && enabled(position)) {
            range(mAnchorPosition, position, (modifiers & KeyEvent.META_CTRL_ON) != 0);
        } else {
            set(position, !checked(position));
        }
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
        if (!enabled(position) || select == checked(position)) return false;
        set(position, select);
        return true;
    }

    void describe(final int position, final AccessibilityNodeInfo info) {
        final boolean checked = checked(position);
        info.setCheckable(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            final int state =
                    checked
                            ? AccessibilityNodeInfo.CHECKED_STATE_TRUE
                            : AccessibilityNodeInfo.CHECKED_STATE_FALSE;
            info.setChecked(state);
        } else {
            setLegacyChecked(info, checked);
        }
        info.setSelected(checked);
        info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SELECT);
        info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_SELECTION);
        if (enabled(position)) {
            final AccessibilityNodeInfo.AccessibilityAction action =
                    checked
                            ? AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_SELECTION
                            : AccessibilityNodeInfo.AccessibilityAction.ACTION_SELECT;
            info.addAction(action);
        }
    }

    @SuppressWarnings("deprecation") // setChecked(boolean) supports Android 21 through 35.
    private static void setLegacyChecked(final AccessibilityNodeInfo info, final boolean checked) {
        info.setChecked(checked);
    }

    private void notifyMembershipChanged() {
        mHost.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
        mHost.checkedItemsChanged();
    }

    private void changed() {
        mRestoreRequired = false;
        redraw();
        notifyMembershipChanged();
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
    private static final class LongIntTable {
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

    private static final class Reconciliation {
        private final int mInitialCapacity;
        private int[] mUpdatedSlots;
        private int[] mUpdatedPositions;
        private int mUpdatedCount;
        private int[] mMissingSlots;
        private int mMissingCount;

        private Reconciliation(final int initialCapacity) {
            mInitialCapacity = Math.max(DEFAULT_HASH_CAPACITY, initialCapacity);
        }

        private void recordUpdated(final int slot, final int position) {
            if (mUpdatedSlots == null) {
                mUpdatedSlots = new int[mInitialCapacity];
                mUpdatedPositions = new int[mInitialCapacity];
            } else if (mUpdatedCount == mUpdatedSlots.length) {
                final int next = mUpdatedSlots.length * 2;
                mUpdatedSlots = Arrays.copyOf(mUpdatedSlots, next);
                mUpdatedPositions = Arrays.copyOf(mUpdatedPositions, next);
            }
            mUpdatedSlots[mUpdatedCount] = slot;
            mUpdatedPositions[mUpdatedCount] = position;
            mUpdatedCount++;
        }

        private void recordMissing(final int slot) {
            if (mMissingSlots == null) {
                mMissingSlots = new int[mInitialCapacity];
            } else if (mMissingCount == mMissingSlots.length) {
                mMissingSlots = Arrays.copyOf(mMissingSlots, mMissingSlots.length * 2);
            }
            mMissingSlots[mMissingCount++] = slot;
        }

        private boolean hasMissing() {
            return mMissingCount > 0;
        }

        private void resolveIndexed(final LongIntTable checked, final AdapterViewManager bindings) {
            int write = 0;
            for (int i = 0; i < mMissingCount; i++) {
                final int slot = mMissingSlots[i];
                final int position =
                        bindings.findStableIdPrimitive(
                                checked.keyAt(slot), LayoutManager.INVALID_POSITION);
                if (position >= 0) {
                    recordUpdated(slot, position);
                } else {
                    mMissingSlots[write++] = slot;
                }
            }
            mMissingCount = write;
        }

        private void resolveFromScan(final boolean[] seen, final int[] foundPositions) {
            int write = 0;
            for (int i = 0; i < mMissingCount; i++) {
                final int slot = mMissingSlots[i];
                if (seen[slot]) {
                    recordUpdated(slot, foundPositions[slot]);
                } else {
                    mMissingSlots[write++] = slot;
                }
            }
            mMissingCount = write;
        }

        private void applyTo(final LongIntTable checked) {
            for (int i = 0; i < mUpdatedCount; i++) {
                checked.setValueAt(mUpdatedSlots[i], mUpdatedPositions[i]);
            }
            for (int i = 0; i < mMissingCount; i++) {
                checked.removeSlot(mMissingSlots[i]);
            }
        }
    }
}
