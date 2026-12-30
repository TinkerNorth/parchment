// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.Arrays;

/** Sorted, disjoint inclusive ranges of positions delivered to one subscriber for one tier. */
final class DeliveredPositions {
    private static final int NONE = -1;
    private static final int INITIAL_RANGES = 4;
    private static final int BOUNDS_PER_RANGE = 2;

    private int[] mBounds = new int[INITIAL_RANGES * BOUNDS_PER_RANGE];
    private int mBoundCount;

    boolean contains(final int position) {
        final int index = rangeAtOrAfter(position);
        return includes(index, position);
    }

    int firstAtOrAfter(final int position) {
        final int index = rangeAtOrAfter(position);
        if (index == mBoundCount) {
            return NONE;
        }
        return Math.max(position, mBounds[index]);
    }

    int firstMissingAtOrAfter(final int position) {
        final int index = rangeAtOrAfter(position);
        if (!includes(index, position)) {
            return position;
        }
        final int last = mBounds[index + 1];
        return last == Integer.MAX_VALUE ? NONE : last + 1;
    }

    boolean add(final int position) {
        final int index = rangeAtOrAfter(position);
        if (includes(index, position)) {
            return false;
        }
        final boolean joinsPrevious = index > 0 && position - mBounds[index - 1] == 1;
        final boolean joinsNext = index < mBoundCount && mBounds[index] - position == 1;
        if (joinsPrevious && joinsNext) {
            mBounds[index - 1] = mBounds[index + 1];
            removeRange(index);
        } else if (joinsPrevious) {
            mBounds[index - 1] = position;
        } else if (joinsNext) {
            mBounds[index] = position;
        } else {
            insertRange(index, position, position);
        }
        return true;
    }

    boolean remove(final int position) {
        final int index = rangeAtOrAfter(position);
        if (!includes(index, position)) {
            return false;
        }
        final int first = mBounds[index];
        final int last = mBounds[index + 1];
        if (first == last) {
            removeRange(index);
        } else if (position == first) {
            mBounds[index] = first + 1;
        } else if (position == last) {
            mBounds[index + 1] = last - 1;
        } else {
            mBounds[index + 1] = position - 1;
            insertRange(index + BOUNDS_PER_RANGE, position + 1, last);
        }
        return true;
    }

    private int rangeAtOrAfter(final int position) {
        for (int index = 0; index < mBoundCount; index += BOUNDS_PER_RANGE) {
            if (mBounds[index + 1] >= position) {
                return index;
            }
        }
        return mBoundCount;
    }

    private boolean includes(final int index, final int position) {
        return index < mBoundCount && mBounds[index] <= position;
    }

    private void insertRange(final int index, final int first, final int last) {
        if (mBoundCount == mBounds.length) {
            mBounds = Arrays.copyOf(mBounds, mBoundCount * 2);
        }
        final int next = index + BOUNDS_PER_RANGE;
        final int trailing = mBoundCount - index;
        System.arraycopy(mBounds, index, mBounds, next, trailing);
        mBounds[index] = first;
        mBounds[index + 1] = last;
        mBoundCount += BOUNDS_PER_RANGE;
    }

    private void removeRange(final int index) {
        final int next = index + BOUNDS_PER_RANGE;
        final int trailing = mBoundCount - next;
        System.arraycopy(mBounds, next, mBounds, index, trailing);
        mBoundCount -= BOUNDS_PER_RANGE;
    }
}
