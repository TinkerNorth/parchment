// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

internal class SocialShelvesTest {
    private fun sampleShelves(): SocialShelfList =
        SocialShelfList(
            listOf(
                SocialShelfSection(101L, "First", StringList(listOf("A")), reactions = 1),
                SocialShelfSection(102L, "Second", StringList(listOf("B")), reactions = 2),
                SocialShelfSection(103L, "Third", StringList(listOf("C")), reactions = 3),
            ),
        )

    @Test
    fun moveShelfToTopMovesMatchingSectionAndIgnoresMissingIds() {
        val shelves = sampleShelves()
        val moved = moveShelfToTop(shelves, 103L)
        assertEquals(listOf(103L, 101L, 102L), moved.items.map { it.id })

        val alreadyTop = moveShelfToTop(shelves, 101L)
        assertEquals(listOf(101L, 102L, 103L), alreadyTop.items.map { it.id })

        val unchanged = moveShelfToTop(shelves, 999L)
        assertSame(shelves, unchanged)
    }

    @Test
    fun incrementTopReactionsUpdatesHeadAndNoOpsWhenEmpty() {
        val empty = SocialShelfList(emptyList())
        assertSame(empty, incrementTopReactions(empty))

        val shelves = sampleShelves()
        val updated = incrementTopReactions(shelves)
        assertEquals(listOf(2, 2, 3), updated.items.map { it.reactions })
    }

    @Test
    fun incrementShelfReactionsUpdatesOnlyMatchingId() {
        val shelves = sampleShelves()
        val updated = incrementShelfReactions(shelves, 102L)
        assertEquals(listOf(1, 3, 3), updated.items.map { it.reactions })

        val missing = incrementShelfReactions(shelves, 999L)
        assertEquals(shelves, missing)
    }

    @Test
    fun reorderShelvesHandlesForwardBackwardAndOutOfBoundsIndices() {
        val shelves = sampleShelves()
        assertEquals(listOf(102L, 103L, 101L), reorderShelves(shelves, 0, 2).items.map { it.id })
        assertEquals(listOf(103L, 101L, 102L), reorderShelves(shelves, 2, 0).items.map { it.id })
        assertSame(shelves, reorderShelves(shelves, 1, 1))
        assertSame(shelves, reorderShelves(shelves, -1, 1))
        assertSame(shelves, reorderShelves(shelves, 3, 1))
        assertSame(shelves, reorderShelves(shelves, 0, -1))
        assertSame(shelves, reorderShelves(shelves, 0, 3))
        val empty = SocialShelfList(emptyList())
        assertSame(empty, reorderShelves(empty, 0, 0))
    }

    @Test
    fun prependedSocialShelvesProduceDistinctBatchesWithBoundedHeights() {
        val batch1 = buildPrependedSocialShelves(1)
        val batch2 = buildPrependedSocialShelves(2)
        assertEquals(50, batch1.size)
        assertEquals(50, batch2.size)
        assertTrue(batch1.items.all { it.cards.size in 3..7 && it.rowHeightDp in setOf(64, 84, 104, 124) })
        val batch1Ids = batch1.items.map { it.id }.toSet()
        val batch2Ids = batch2.items.map { it.id }.toSet()
        assertEquals(emptySet<Long>(), batch1Ids.intersect(batch2Ids))
    }

    @Test
    fun groupPublicationChaptersPreservesOrderAndStableKeys() {
        val empty = groupPublicationChapters(PublicationArticleList(emptyList()))
        assertTrue(empty.items.isEmpty())

        val issue = buildPublicationIssue()
        val grouped = groupPublicationChapters(issue)
        assertTrue(grouped.items.size >= 3)
        assertEquals(issue.size, grouped.items.sumOf { it.articles.size })
        assertEquals(chapterKeyFor(grouped.items[0].title), grouped.items[0].key)
        assertNotEquals(grouped.items[0].key, grouped.items[1].key)
    }
}
