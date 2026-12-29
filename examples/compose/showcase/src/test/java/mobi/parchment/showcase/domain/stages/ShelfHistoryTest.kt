// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

internal class ShelfHistoryTest {
    @Test
    fun readingAnOlderShelfKeepsItWhenTheLeastRecentlyUsedAnchorIsEvicted() {
        val first = ShelfHistory<Int>(2).access(10L) { 15 }
        val second = first.access(20L) { 29 }
        val revisited = second.access(10L) { 0 }
        val third = revisited.access(30L) { 74 }
        assertEquals(15, revisited.latest)
        assertEquals(listOf(10L, 30L), third.entries.map { it.id })
        assertEquals(listOf(10L, 20L), second.entries.map { it.id })
    }

    @Test
    fun deletingOneShelfRetainsAllOtherPositions() {
        val state = Any()
        val original = ShelfHistory<Any>(2).access(10L) { state }.access(20L) { Any() }
        val removed = original.forget(20L)
        assertSame(state, removed.latest)
        assertEquals(listOf(10L), removed.entries.map { it.id })
        assertEquals(emptyList<ShelfPosition<Any>>(), removed.forget(10L).entries)
    }
}
