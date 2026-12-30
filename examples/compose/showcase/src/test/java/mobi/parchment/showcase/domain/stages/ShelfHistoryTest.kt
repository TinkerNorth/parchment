// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

internal class ShelfHistoryTest {
    @Test
    fun invalidCapacityIsRejectedBeforeTheFirstAccess() {
        assertThrows(IllegalArgumentException::class.java) { ShelfHistory(0) }
        assertThrows(IllegalArgumentException::class.java) { ShelfHistory(-1) }
    }

    @Test
    fun readingAnOlderShelfKeepsItWhenTheLeastRecentlyUsedAnchorIsEvicted() {
        val history = ShelfHistory(2)
        val first = history.access(emptyList(), 10L)
        val second = history.access(first, 20L)
        val revisited = history.access(second, 10L)
        val third = history.access(revisited, 30L)
        assertEquals(listOf(20L, 10L), revisited)
        assertEquals(listOf(10L, 30L), third)
        assertEquals(listOf(10L, 20L), second)
    }

    @Test
    fun deletingOneShelfRetainsAllOtherPositions() {
        val history = ShelfHistory(3)
        val original = listOf(10L, 20L, 30L)
        val removed = history.forget(original, 20L)
        assertEquals(listOf(10L, 30L), removed)
        assertEquals(removed, history.forget(removed, 20L))
        assertEquals(listOf(10L, 20L, 30L), original)
    }

    @Test
    fun capacityOneHandlesRepeatedAccessAndTheFullRangeOfShelfIds() {
        val history = ShelfHistory(1)
        val first = history.access(emptyList(), Long.MIN_VALUE)
        assertEquals(first, history.access(first, Long.MIN_VALUE))
        assertEquals(listOf(Long.MAX_VALUE), history.access(first, Long.MAX_VALUE))
        assertEquals(emptyList<Long>(), history.forget(first, Long.MIN_VALUE))
    }
}
