// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import org.junit.Test;

public final class ExtentNodeArraysTest {
    private static final int CAPACITY = ExtentRunNodes.MAX_ENTRIES;

    @Test
    public void aNodeWithSpareCapacityNeedsNoRightSiblingAtAnyInsertionIndex() {
        for (int size = 0; size < CAPACITY; size++) {
            for (int index = 0; index <= size; index++) {
                final int[] left = new int[CAPACITY];
                for (int i = 0; i < size; i++) left[i] = i;
                ExtentNodeArrays.openSlot(left, null, size, size + 1, index);
                left[index] = -1;
                for (int i = 0; i <= size; i++) {
                    final int original = i < index ? i : i - 1;
                    assertEquals(i == index ? -1 : original, left[i]);
                }
            }
        }
    }

    @Test
    public void splitLeavesExactlyOneOpeningAtEveryPossibleInsertionIndex() {
        for (int index = 0; index <= CAPACITY; index++) {
            for (int split = 1; split <= CAPACITY; split++) {
                final long[] left = new long[CAPACITY];
                final long[] right = new long[CAPACITY];
                for (int i = 0; i < CAPACITY; i++) left[i] = Long.MAX_VALUE - i;
                ExtentNodeArrays.openSlot(left, right, CAPACITY, split, index);
                if (index < split) left[index] = Long.MIN_VALUE;
                else right[index - split] = Long.MIN_VALUE;
                for (int i = 0; i <= CAPACITY; i++) {
                    final long value = i < split ? left[i] : right[i - split];
                    final int original = i < index ? i : i - 1;
                    assertEquals(i == index ? Long.MIN_VALUE : Long.MAX_VALUE - original, value);
                }
            }
        }
    }

    @Test
    public void repartitionPreservesObjectIdentityAtEveryLegalBoundaryIncludingMerges() {
        final Object[] order = new Object[CAPACITY * 2];
        for (int i = 0; i < order.length; i++) order[i] = new Object();
        for (int size = 2; size <= order.length; size++) {
            final int first = Math.max(0, size - CAPACITY);
            final int last = Math.min(size, CAPACITY);
            for (int from = first; from <= last; from++) {
                for (int to = first; to <= last; to++) {
                    final Object[] left = new Object[CAPACITY];
                    final Object[] right = new Object[CAPACITY];
                    System.arraycopy(order, 0, left, 0, from);
                    System.arraycopy(order, from, right, 0, size - from);
                    ExtentNodeArrays.partition(left, from, right, size - from, to);
                    for (int i = 0; i < size; i++) {
                        assertSame(order[i], i < to ? left[i] : right[i - to]);
                    }
                }
            }
        }
    }
}
