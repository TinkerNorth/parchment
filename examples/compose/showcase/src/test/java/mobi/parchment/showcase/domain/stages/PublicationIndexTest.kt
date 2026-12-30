// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

import org.junit.Assert.assertEquals
import org.junit.Test

internal class PublicationIndexTest {
    private val articles =
        listOf(
            PublicationEntry(1L, "Intro", "A"),
            PublicationEntry(2L, "Intro", "B"),
            PublicationEntry(3L, "Notes", "A"),
            PublicationEntry(4L, "Notes", "A"),
            PublicationEntry(5L, "End", "C"),
        )

    @Test
    fun flatChapterJumpsNeverCountHeroOrAccordionRows() {
        val index = PublicationIndex.flat(articles)
        assertEquals(2, index.chapterStart(1))
        assertEquals(4, index.chapterStart(2))
        assertEquals(3, index.positionOf(4L))
        assertEquals(1, index.stepChapter(1, 1))
        assertEquals(0, index.stepChapter(4, 1))
        assertEquals(2, index.stepChapter(0, -1))
    }

    @Test
    fun chapterTargetSurvivesAPrefaceAndRendererChangeButNotRemoval() {
        val flat = PublicationIndex.flat(articles)
        val title = flat.chapterTitle(requireNotNull(flat.stepChapter(0, 1)))
        val updated = listOf(PublicationEntry(0L, "Preface", "A")) + articles
        val accordion = PublicationIndex.accordion(updated, setOf("Preface", "Notes"))
        assertEquals("Notes", title)
        assertEquals(5, accordion.chapterStart(title))
        assertEquals(3, PublicationIndex.flat(updated).chapterStart(title))
        assertEquals(null, PublicationIndex.flat(updated.filterNot { it.chapter == title }).chapterStart(title))
    }

    @Test
    fun nativePositionsIncludeHeroChaptersAndSubheadersExactlyOnce() {
        val index = PublicationIndex.accordion(articles, setOf("Intro", "Notes", "End"))
        assertEquals(0, index.chapterStart(0))
        assertEquals(6, index.chapterStart(1))
        assertEquals(10, index.chapterStart(2))
        assertEquals(9, index.positionOf(4L))
        assertEquals(2, index.stepChapter(6, 1))
        assertEquals(4L, index.articleIdAt(9))
        assertEquals(null, index.articleIdAt(6))
        assertEquals(null, index.articleIdAt(7))
    }

    @Test
    fun collapsedChaptersRetainOnlyTheirHeader() {
        val index = PublicationIndex.accordion(articles, setOf("Notes"))
        assertEquals(2, index.chapterStart(1))
        assertEquals(6, index.chapterStart(2))
        assertEquals(4, index.positionOf(3L))
        assertEquals(-1, index.positionOf(2L))
        assertEquals(-1, index.positionOf(500L))
        assertEquals(null, index.articleIdAt(-1))
        assertEquals(null, index.articleIdAt(40))
    }

    @Test
    fun emptyIssueHasNoChapterShortcutTarget() {
        assertEquals(null, PublicationIndex.flat(emptyList()).stepChapter(0, 1))
    }
}
