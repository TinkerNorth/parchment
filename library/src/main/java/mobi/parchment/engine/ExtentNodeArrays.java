// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

/** Moves a B+ tree boundary without allocating a temporary node or boxing either leaf column. */
final class ExtentNodeArrays {
    private ExtentNodeArrays() {}

    /**
     * Opens a slot in a packed node. When the node splits, move the suffix directly into the new
     * sibling, then open the slot only in the destination array.
     */
    static void openSlot(
            final Object left,
            final Object right,
            final int size,
            final int split,
            final int index) {
        if (right == null) {
            shift(left, size, index);
        } else if (index < split) {
            System.arraycopy(left, split - 1, right, 0, size - split + 1);
            shift(left, split - 1, index);
        } else {
            if (index > split) System.arraycopy(left, split, right, 0, index - split);
            if (index < size) System.arraycopy(left, index, right, index - split + 1, size - index);
        }
    }

    private static void shift(final Object items, final int size, final int index) {
        if (index < size) System.arraycopy(items, index, items, index + 1, size - index);
    }

    /**
     * Preserves the concatenated order of two adjacent arrays of the same type. A split at either
     * end merges the siblings. The caller owns size, aggregate and reference updates.
     */
    static void partition(
            final Object left,
            final int leftSize,
            final Object right,
            final int rightSize,
            final int split) {
        if (split < leftSize) {
            final int count = leftSize - split;
            System.arraycopy(right, 0, right, count, rightSize);
            System.arraycopy(left, split, right, 0, count);
        } else if (split > leftSize) {
            final int count = split - leftSize;
            System.arraycopy(right, 0, left, leftSize, count);
            if (count < rightSize) System.arraycopy(right, count, right, 0, rightSize - count);
        }
    }
}
