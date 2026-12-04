// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Bundle;
import android.view.View;
import java.util.Arrays;

/**
 * Fixed-width primitive records in signed shelf-key order for a screen's saved state. Each target
 * position has a separate ID-presence bit so every signed long can be an item ID.
 */
final class ShelfStateSnapshot {
    private static final int VERSION = 1;
    private static final String FORMAT = "version";
    private static final String KEYS = "keys";
    private static final String FIELDS = "fields";
    private static final String IDS = "ids";
    private static final String FOCUSED_INDEX = "focus";

    private static final int OFFSET = 0;
    private static final int START_CELL = 1;
    private static final int DESCENDANT = 2;
    private static final int ID_FLAGS = 3;
    private static final int FIRST_TARGET_POSITION = 4;
    private static final int ANCHOR = 0;
    private static final int SELECTION = 1;
    private static final int FOCUS = 2;
    private static final int TARGETS = 3;
    private static final int FIELDS_PER_SHELF = FIRST_TARGET_POSITION + TARGETS;
    private static final int MISSING = LayoutManager.INVALID_POSITION;

    private final long[] mKeys;
    private final int[] mFields;
    private final long[] mIds;
    private final int mFocusedIndex;

    ShelfStateSnapshot(final int count) {
        this(
                new long[count],
                new int[count * FIELDS_PER_SHELF],
                new long[count * TARGETS],
                MISSING);
    }

    private ShelfStateSnapshot(
            final long[] keys, final int[] fields, final long[] ids, final int focusedIndex) {
        mKeys = keys;
        mFields = fields;
        mIds = ids;
        mFocusedIndex = focusedIndex;
    }

    void put(final int shelf, final long key, final StableLayoutManagerState state) {
        mKeys[shelf] = key;
        final int base = shelf * FIELDS_PER_SHELF;
        mFields[base + OFFSET] = state.getOffset();
        mFields[base + START_CELL] = state.getStartCellPosition();
        mFields[base + DESCENDANT] = state.descendantId();
        putTarget(shelf, ANCHOR, state.anchor());
        putTarget(shelf, SELECTION, state.selection());
        putTarget(shelf, FOCUS, state.focus());
    }

    private void putTarget(final int shelf, final int role, final UpdateTarget target) {
        final int base = shelf * FIELDS_PER_SHELF;
        mFields[base + FIRST_TARGET_POSITION + role] =
                target == null ? MISSING : target.getPosition();
        if (target != null && target.getId() != null) {
            mFields[base + ID_FLAGS] |= 1 << role;
            mIds[shelf * TARGETS + role] = target.getId();
        }
    }

    Bundle toBundle(final Long focusedKey) {
        final Bundle bundle = new Bundle();
        bundle.putInt(FORMAT, VERSION);
        bundle.putLongArray(KEYS, mKeys);
        bundle.putIntArray(FIELDS, mFields);
        bundle.putLongArray(IDS, mIds);
        final int index = focusedKey == null ? MISSING : Arrays.binarySearch(mKeys, focusedKey);
        bundle.putInt(FOCUSED_INDEX, index < 0 ? MISSING : index);
        return bundle;
    }

    static ShelfStateSnapshot fromBundle(final Bundle source) {
        if (source == null || source.getInt(FORMAT) != VERSION) return null;
        final long[] keys = source.getLongArray(KEYS);
        final int[] fields = source.getIntArray(FIELDS);
        final long[] ids = source.getLongArray(IDS);
        final int focusedIndex = source.getInt(FOCUSED_INDEX, Integer.MIN_VALUE);
        if (keys == null || fields == null || ids == null) return null;
        if (fields.length != (long) keys.length * FIELDS_PER_SHELF
                || ids.length != (long) keys.length * TARGETS
                || focusedIndex < MISSING
                || focusedIndex >= keys.length) return null;
        for (int shelf = 0; shelf < keys.length; shelf++) {
            if (shelf > 0 && keys[shelf] <= keys[shelf - 1]) return null;
            if (!validTargets(fields, shelf * FIELDS_PER_SHELF)) return null;
        }
        return new ShelfStateSnapshot(keys, fields, ids, focusedIndex);
    }

    private static boolean validTargets(final int[] fields, final int base) {
        final int flags = fields[base + ID_FLAGS];
        if ((flags >>> TARGETS) != 0) return false;
        for (int role = 0; role < TARGETS; role++) {
            final int position = fields[base + FIRST_TARGET_POSITION + role];
            if (position < MISSING || (position == MISSING && (flags & (1 << role)) != 0))
                return false;
        }
        return true;
    }

    int size() {
        return mKeys.length;
    }

    long keyAt(final int shelf) {
        return mKeys[shelf];
    }

    Long focusedKey() {
        return mFocusedIndex == MISSING ? null : mKeys[mFocusedIndex];
    }

    StableLayoutManagerState stateAt(final int shelf) {
        final int base = shelf * FIELDS_PER_SHELF;
        return new StableLayoutManagerState(
                View.BaseSavedState.EMPTY_STATE,
                mFields[base + OFFSET],
                mFields[base + START_CELL],
                target(shelf, ANCHOR),
                target(shelf, SELECTION),
                target(shelf, FOCUS),
                mFields[base + DESCENDANT]);
    }

    private UpdateTarget target(final int shelf, final int role) {
        final int base = shelf * FIELDS_PER_SHELF;
        final int position = mFields[base + FIRST_TARGET_POSITION + role];
        if (position == MISSING) return null;
        final boolean hasId = (mFields[base + ID_FLAGS] & (1 << role)) != 0;
        return new UpdateTarget(position, hasId ? mIds[shelf * TARGETS + role] : null);
    }
}
