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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Stable keys are the selection; ordinal hints keep range and edit lookups local. */
final class CheckedItems {
    private static final String STABLE_IDS_REQUIRED =
            "Multi-selection requires stable adapter IDs.";
    private static final String UNIQUE_IDS_REQUIRED =
            "Multi-selection requires unique stable adapter IDs.";
    private static final int NO_CAPACITY = 0;
    private static final int DEFAULT_HASH_CAPACITY = 16;
    private static final long HASH_LOAD_NUMERATOR = 4L;
    private static final long HASH_LOAD_DENOMINATOR = 3L;
    private static final long HASH_CAPACITY_MARGIN = 1L;

    private final AbstractAdapterView<?, ?> mHost;
    private final AdapterViewManager mBindings;
    private Map<Long, Integer> mChecked = new LinkedHashMap<>();
    private Map<Long, Integer> mRangeBase;
    private Long mAnchor;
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
        final long[] ids = new long[mChecked.size()];
        int index = 0;
        for (final Long id : mChecked.keySet()) ids[index++] = id;
        return ids;
    }

    CheckedIds snapshot() {
        if (mRestoreRequired) return CheckedIds.EXTERNAL;
        return CheckedIds.capture(mChecked.keySet());
    }

    boolean restoreRequired() {
        return mRestoreRequired;
    }

    boolean checked(final int position) {
        final Long id = mBindings.stableIdAt(position);
        return id != null && mChecked.containsKey(id);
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
        mChecked = new LinkedHashMap<>();
        mRestoreRequired = true;
        mAwaitingRestore = false;
        final boolean visibleChanged = redraw();
        if (visibleChanged) {
            mHost.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
        }
    }

    void restore(final long[] ids) {
        final Map<Long, Integer> restored = new LinkedHashMap<>(hashCapacity(ids.length));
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
            final Map<Long, Integer> checked,
            final AdapterUpdate update,
            final Reconciliation reconciliation) {
        for (final Map.Entry<Long, Integer> entry : checked.entrySet()) {
            final Long key = entry.getKey();
            final int oldPosition = entry.getValue();
            final int candidate =
                    update != null && oldPosition >= 0
                            ? update.mapPosition(oldPosition)
                            : oldPosition;
            final Long stableId = candidate >= 0 ? mBindings.stableIdAt(candidate) : null;
            final boolean matchesCandidate = key.equals(stableId);
            if (matchesCandidate) {
                if (candidate != oldPosition) {
                    reconciliation.recordUpdated(key, candidate);
                }
            } else {
                reconciliation.recordMissing(key);
            }
        }
    }

    private void resolveMissing(
            final Map<Long, Integer> checked, final Reconciliation reconciliation) {
        final Adapter adapter = mHost.getAdapter();
        if (adapter == null || !adapter.hasStableIds()) return;
        if (adapter instanceof StableIdLookup) {
            resolveIndexed(reconciliation);
        } else {
            resolveByScan(adapter, checked, reconciliation);
        }
    }

    private void resolveIndexed(final Reconciliation reconciliation) {
        final Iterator<Long> keys = reconciliation.missing().iterator();
        while (keys.hasNext()) {
            final Long key = keys.next();
            final int position = mBindings.findStableId(key, LayoutManager.INVALID_POSITION);
            if (position >= 0) {
                reconciliation.recordUpdated(key, position);
                keys.remove();
            }
        }
    }

    private void resolveByScan(
            final Adapter adapter,
            final Map<Long, Integer> checked,
            final Reconciliation reconciliation) {
        final int count = adapter.getCount();
        final Map<Long, Integer> found = new HashMap<>(hashCapacity(checked.size()));
        for (int pos = 0; pos < count; pos++) {
            final long key = adapter.getItemId(pos);
            final boolean tracked = checked.containsKey(key);
            if (!tracked) continue;
            final Integer previous = found.put(key, pos);
            if (previous != null) throw new IllegalArgumentException(UNIQUE_IDS_REQUIRED);
        }
        final Set<Long> missing = reconciliation.missing();
        for (final Map.Entry<Long, Integer> entry : found.entrySet()) {
            final Long key = entry.getKey();
            if (missing.remove(key)) {
                reconciliation.recordUpdated(key, entry.getValue());
            }
        }
    }

    boolean bind(final View row) {
        final boolean before = row.isActivated();
        final Long id = mBindings.getBoundId(row);
        final boolean activated = id != null && mChecked.containsKey(id);
        row.setActivated(activated);
        final boolean after = row.isActivated();
        return before != after;
    }

    private boolean enabled(final int position) {
        final Adapter adapter = mHost.getAdapter();
        return mHost.isEnabled()
                && adapter != null
                && position >= 0
                && position < adapter.getCount()
                && (!(adapter instanceof ListAdapter)
                        || ((ListAdapter) adapter).isEnabled(position));
    }

    void set(final int position, final boolean checked) {
        if (!enabled(position) || checked(position) == checked) return;
        endRange();
        final long id = mHost.getItemIdAtPosition(position);
        if (checked) mChecked.put(id, position);
        else mChecked.remove(id);
        mAnchor = id;
        mAnchorPosition = position;
        changed();
    }

    void clear() {
        mRestoreRequired = false;
        mAwaitingRestore = false;
        endRange();
        if (mChecked.isEmpty()) return;
        mChecked = new LinkedHashMap<>();
        changed();
    }

    void endRange() {
        mRangeBase = null;
        mAnchor = null;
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
                && navigation.move(key)) {
            final int after = cursor();
            if (after != before && enabled(after))
                range(before < 0 ? after : before, after, event.isCtrlPressed());
        } else if (event.hasModifiers(KeyEvent.META_CTRL_ON) && isArrow(key)) {
            endRange();
            if (!navigation.move(key)) return false;
        } else if (event.hasModifiers(KeyEvent.META_CTRL_ON) && key == KeyEvent.KEYCODE_A) {
            if (event.getRepeatCount() == 0) selectAll();
        } else if (event.hasNoModifiers()
                && key == KeyEvent.KEYCODE_ESCAPE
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
        final int previous = mChecked.size();
        final int count = mHost.getCount();
        final boolean presized = mChecked.isEmpty() && count > DEFAULT_HASH_CAPACITY;
        if (presized) {
            mChecked = new LinkedHashMap<>(hashCapacity(count));
        }
        for (int pos = 0; pos < count; pos++) {
            if (enabled(pos)) mChecked.put(mHost.getItemIdAtPosition(pos), pos);
        }
        if (presized && mChecked.isEmpty()) {
            mChecked = new LinkedHashMap<>();
        }
        if (previous != mChecked.size()) changed();
    }

    private int cursor() {
        final int position = mHost.getPositionForView(mHost.findFocus());
        return position >= 0 ? position : mHost.getSelectedItemPosition();
    }

    void click(final int position, final int modifiers) {
        if ((modifiers & KeyEvent.META_SHIFT_ON) != 0 && mAnchor != null && enabled(position)) {
            range(mAnchorPosition, position, (modifiers & KeyEvent.META_CTRL_ON) != 0);
        } else {
            set(position, !checked(position));
        }
    }

    private void range(final int start, final int end, final boolean additive) {
        if (mRangeBase == null) {
            mRangeBase =
                    additive ? new LinkedHashMap<>(mChecked) : new LinkedHashMap<Long, Integer>();
            mAnchor = mHost.getItemIdAtPosition(start);
            mAnchorPosition = start;
        }
        mChecked.clear();
        mChecked.putAll(mRangeBase);
        for (int pos = Math.min(mAnchorPosition, end);
                pos <= Math.max(mAnchorPosition, end);
                pos++) {
            if (enabled(pos)) mChecked.put(mHost.getItemIdAtPosition(pos), pos);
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

    private static int hashCapacity(final int expectedSize) {
        if (expectedSize <= NO_CAPACITY) return NO_CAPACITY;
        final long needed =
                ((long) expectedSize * HASH_LOAD_NUMERATOR) / HASH_LOAD_DENOMINATOR
                        + HASH_CAPACITY_MARGIN;
        return (int) Math.min(needed, Integer.MAX_VALUE);
    }

    private static final class Reconciliation {
        private final int mExpectedCapacity;
        private Map<Long, Integer> mUpdatedPositions;
        private Set<Long> mMissing;

        private Reconciliation(final int expectedCapacity) {
            mExpectedCapacity = expectedCapacity;
        }

        private void recordUpdated(final Long key, final int position) {
            if (mUpdatedPositions == null) {
                mUpdatedPositions = new HashMap<>(hashCapacity(mExpectedCapacity));
            }
            mUpdatedPositions.put(key, position);
        }

        private void recordMissing(final Long key) {
            if (mMissing == null) {
                mMissing = new HashSet<>(hashCapacity(mExpectedCapacity));
            }
            mMissing.add(key);
        }

        private boolean hasMissing() {
            return mMissing != null && !mMissing.isEmpty();
        }

        private Set<Long> missing() {
            return mMissing;
        }

        private void applyTo(final Map<Long, Integer> checked) {
            if (mUpdatedPositions != null) {
                for (final Map.Entry<Long, Integer> entry : mUpdatedPositions.entrySet()) {
                    checked.put(entry.getKey(), entry.getValue());
                }
            }
            if (mMissing != null) {
                checked.keySet().removeAll(mMissing);
            }
        }
    }
}
