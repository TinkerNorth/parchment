// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.editorial;

public final class EditorialSectionIndex {
    private final int[] mKeys;
    private final int[] mStarts;

    private EditorialSectionIndex(final int[] keys, final int[] starts) {
        mKeys = keys;
        mStarts = starts;
    }

    public static EditorialSectionIndex milestones(final int[] starts) {
        return new EditorialSectionIndex(new int[0], starts.clone());
    }

    public static EditorialSectionIndex chapters(final int[] keys, final int[] visibleRows) {
        final int[] starts = new int[keys.length];
        int offset = 0;
        for (int index = 0; index < keys.length; index++) {
            starts[index] = offset;
            offset += visibleRows[index];
        }
        return new EditorialSectionIndex(keys.clone(), starts);
    }

    public int startAt(final int index) {
        return mStarts[index];
    }

    public int startForKey(final int key) {
        for (int index = 0; index < mKeys.length; index++) {
            if (mKeys[index] == key) {
                return startAt(index);
            }
        }
        return -1;
    }

    public int step(final int position, final int delta) {
        if (mStarts.length == 0) {
            return -1;
        }
        int current = 0;
        for (int index = 1; index < mStarts.length; index++) {
            if (position < startAt(index)) {
                break;
            }
            current = index;
        }
        final int next = Math.max(0, Math.min(mStarts.length - 1, current + delta));
        return startAt(next);
    }
}
