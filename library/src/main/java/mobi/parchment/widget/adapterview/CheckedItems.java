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
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Stable keys are the selection; ordinal hints keep range and edit lookups local. */
final class CheckedItems {
    private final AbstractAdapterView<?, ?> mHost;
    private final AdapterViewManager mBindings;
    private final Map<Long, Integer> mChecked = new LinkedHashMap<>();
    private Map<Long, Integer> mRangeBase;
    private Long mAnchor;
    private int mAnchorPosition;
    private boolean mAwaitingRestore;
    private int mHandledKey = KeyEvent.KEYCODE_UNKNOWN;

    CheckedItems(final AbstractAdapterView<?, ?> host, final AdapterViewManager bindings) {
        mHost = host;
        mBindings = bindings;
    }

    static void requireKeys(final Adapter adapter) {
        if (adapter != null && !adapter.hasStableIds())
            throw new IllegalArgumentException("Multi-selection requires stable adapter IDs.");
    }

    long[] ids() {
        final long[] ids = new long[mChecked.size()];
        int index = 0;
        for (final Long id : mChecked.keySet()) ids[index++] = id;
        return ids;
    }

    boolean checked(final int position) {
        final Long id = mBindings.stableIdAt(position);
        return id != null && mChecked.containsKey(id);
    }

    void restore(final long[] ids) {
        mChecked.clear();
        for (final long id : ids) mChecked.put(id, LayoutManager.INVALID_POSITION);
        mAwaitingRestore = true;
        updated(null);
    }

    void updated(final AdapterUpdate update) {
        if (mAwaitingRestore && mHost.getCount() == 0) return;
        final boolean resolveById = mAwaitingRestore || update == null;
        mAwaitingRestore = false;
        endRange();
        final int previousCount = mChecked.size();
        final Set<Long> missing = new HashSet<>();
        for (final Map.Entry<Long, Integer> entry : mChecked.entrySet()) {
            final int old = entry.getValue();
            final int pos = update != null && old >= 0 ? update.mapPosition(old) : old;
            if (entry.getKey().equals(mBindings.stableIdAt(pos))) entry.setValue(pos);
            else missing.add(entry.getKey());
        }
        if (resolveById && !missing.isEmpty()) resolveMissing(missing);
        mChecked.keySet().removeAll(missing);
        redraw();
        if (previousCount != mChecked.size()) mHost.checkedItemsChanged();
    }

    private void resolveMissing(final Set<Long> missing) {
        final Adapter adapter = mHost.getAdapter();
        if (adapter instanceof StableIdLookup) {
            final Iterator<Long> keys = missing.iterator();
            while (keys.hasNext()) {
                final long key = keys.next();
                final int pos = mBindings.findStableId(key, LayoutManager.INVALID_POSITION);
                if (pos >= 0) {
                    mChecked.put(key, pos);
                    keys.remove();
                }
            }
        } else {
            for (int pos = 0; pos < mHost.getCount() && !missing.isEmpty(); pos++) {
                final long key = mHost.getItemIdAtPosition(pos);
                if (missing.remove(key)) mChecked.put(key, pos);
            }
        }
    }

    void bind(final View row) {
        final Long id = mBindings.getBoundId(row);
        row.setActivated(id != null && mChecked.containsKey(id));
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
        endRange();
        if (mChecked.isEmpty()) return;
        mChecked.clear();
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
        for (int pos = 0; pos < mHost.getCount(); pos++) {
            if (enabled(pos)) mChecked.put(mHost.getItemIdAtPosition(pos), pos);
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

    @SuppressWarnings("deprecation") // setChecked(boolean) supports Android 21 through 35.
    void describe(final int position, final AccessibilityNodeInfo info) {
        final boolean checked = checked(position);
        info.setCheckable(true);
        if (Build.VERSION.SDK_INT >= 36) {
            info.setChecked(
                    checked
                            ? AccessibilityNodeInfo.CHECKED_STATE_TRUE
                            : AccessibilityNodeInfo.CHECKED_STATE_FALSE);
        } else {
            info.setChecked(checked);
        }
        info.setSelected(checked);
        info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SELECT);
        info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_SELECTION);
        if (enabled(position))
            info.addAction(
                    checked
                            ? AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_SELECTION
                            : AccessibilityNodeInfo.AccessibilityAction.ACTION_SELECT);
    }

    private void changed() {
        redraw();
        mHost.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
        mHost.checkedItemsChanged();
    }

    private void redraw() {
        for (int i = 0; i < mHost.getChildCount(); i++) bind(mHost.getChildAt(i));
    }
}
