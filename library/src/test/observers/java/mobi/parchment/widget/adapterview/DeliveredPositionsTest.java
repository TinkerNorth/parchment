// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.util.Random;
import java.util.TreeSet;
import org.junit.Test;

public final class DeliveredPositionsTest {
    private static final int MAX = Integer.MAX_VALUE;

    @Test
    public void emptySet_hasNoDeliveryAndEveryPositionIsMissing() {
        final DeliveredPositions delivered = new DeliveredPositions();
        assertFalse(delivered.remove(0));
        assertFalse(delivered.contains(0));
        assertEquals(-1, delivered.firstAtOrAfter(0));
        assertEquals(0, delivered.firstMissingAtOrAfter(0));
        assertEquals(MAX, delivered.firstMissingAtOrAfter(MAX));
    }

    @Test
    public void descendingAdds_bridgeGapAndSkipEntireJoinedRange() {
        final DeliveredPositions delivered = new DeliveredPositions();
        assertTrue(delivered.add(6));
        assertTrue(delivered.add(5));
        assertTrue(delivered.add(3));
        assertTrue(delivered.add(2));
        assertFalse(delivered.remove(4));
        assertEquals(2, delivered.firstAtOrAfter(0));
        assertEquals(5, delivered.firstAtOrAfter(4));
        assertEquals(4, delivered.firstMissingAtOrAfter(3));
        assertTrue(delivered.add(4));
        assertFalse(delivered.add(4));
        assertEquals(4, delivered.firstAtOrAfter(4));
        assertEquals(7, delivered.firstMissingAtOrAfter(2));
        assertEquals(-1, delivered.firstAtOrAfter(7));
    }

    @Test
    public void removals_splitTrimAndDrainWithoutDisturbingLaterRanges() {
        final DeliveredPositions delivered = new DeliveredPositions();
        for (int position = 0; position <= 4; position++) {
            assertTrue(delivered.add(position));
        }
        assertTrue(delivered.add(9));
        assertTrue(delivered.remove(2));
        assertFalse(delivered.remove(2));
        assertEquals(2, delivered.firstMissingAtOrAfter(0));
        assertEquals(3, delivered.firstAtOrAfter(2));
        assertEquals(5, delivered.firstMissingAtOrAfter(3));
        assertTrue(delivered.remove(0));
        assertTrue(delivered.remove(4));
        assertEquals(1, delivered.firstAtOrAfter(0));
        assertEquals(9, delivered.firstAtOrAfter(4));
        assertTrue(delivered.remove(3));
        assertTrue(delivered.remove(1));
        assertEquals(9, delivered.firstAtOrAfter(0));
        assertTrue(delivered.remove(9));
        assertEquals(-1, delivered.firstAtOrAfter(0));
    }

    @Test
    public void maximumPosition_canBeJoinedAndSplitWithoutWrappingToZero() {
        final DeliveredPositions delivered = new DeliveredPositions();
        assertTrue(delivered.add(0));
        assertTrue(delivered.add(MAX));
        assertFalse(delivered.add(MAX));
        assertTrue(delivered.add(MAX - 2));
        assertEquals(MAX, delivered.firstAtOrAfter(MAX - 1));
        assertEquals(MAX - 1, delivered.firstMissingAtOrAfter(MAX - 2));
        assertTrue(delivered.add(MAX - 1));
        assertEquals(-1, delivered.firstMissingAtOrAfter(MAX - 2));
        assertEquals(-1, delivered.firstMissingAtOrAfter(MAX));
        assertTrue(delivered.remove(MAX - 1));
        assertEquals(MAX, delivered.firstAtOrAfter(MAX - 1));
        assertTrue(delivered.remove(MAX));
        assertTrue(delivered.add(MAX - 1));
        assertTrue(delivered.add(MAX));
        assertEquals(-1, delivered.firstMissingAtOrAfter(MAX - 1));
        assertEquals(1, delivered.firstMissingAtOrAfter(0));
    }

    @Test
    public void longRangeWithThreeHoles_reusesInitialBuffer() throws ReflectiveOperationException {
        final DeliveredPositions delivered = new DeliveredPositions();
        final Field bounds = DeliveredPositions.class.getDeclaredField("mBounds");
        bounds.setAccessible(true);
        final Object initial = bounds.get(delivered);
        for (int position = 0; position < 100_000; position++) {
            assertTrue(delivered.add(position));
        }
        assertTrue(delivered.remove(50));
        assertTrue(delivered.remove(30));
        assertTrue(delivered.remove(10));
        assertEquals(100_000, delivered.firstMissingAtOrAfter(51));
        assertSame(initial, bounds.get(delivered));
    }

    @Test
    public void fragmentedDeliveries_matchSortedSetAtBothIntegerBoundaries() {
        final Random random = new Random(0x51deL);
        final TreeSet<Integer> expected = new TreeSet<>();
        final DeliveredPositions delivered = new DeliveredPositions();
        for (int step = 0; step < 5_000; step++) {
            final int position = randomPosition(random);
            if (random.nextBoolean()) {
                assertEquals(expected.add(position), delivered.add(position));
            } else {
                assertEquals(expected.remove(position), delivered.remove(position));
            }
            assertMatches(expected, delivered, position);
            assertMatches(expected, delivered, randomPosition(random));
        }
    }

    private static int randomPosition(final Random random) {
        final int offset = random.nextInt(64);
        return random.nextBoolean() ? offset : MAX - offset;
    }

    private static void assertMatches(
            final TreeSet<Integer> expected, final DeliveredPositions delivered, final int start) {
        final Integer first = expected.ceiling(start);
        assertEquals(expected.contains(start), delivered.contains(start));
        assertEquals(first == null ? -1 : first, delivered.firstAtOrAfter(start));
        int missing = start;
        while (expected.contains(missing)) {
            if (missing == MAX) {
                missing = -1;
                break;
            }
            missing++;
        }
        assertEquals(missing, delivered.firstMissingAtOrAfter(start));
    }
}
