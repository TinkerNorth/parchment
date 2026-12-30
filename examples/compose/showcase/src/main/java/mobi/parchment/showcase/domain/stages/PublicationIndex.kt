// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

internal data class PublicationEntry(
    val id: Long,
    val chapter: String,
    val subChapter: String,
)

/** Maps logical chapter and article targets to the actual row slots of one renderer. */
internal class PublicationIndex private constructor(
    private val chapters: Map<String, Int>,
    private val slots: List<Long?>,
) {
    private val starts = chapters.values.toList()

    fun chapterStart(index: Int): Int = starts[index]

    fun chapterTitle(index: Int): String = chapters.keys.elementAt(index)

    fun chapterStart(title: String): Int? = chapters[title]

    fun positionOf(articleId: Long): Int = slots.indexOf(articleId)

    fun articleIdAt(position: Int): Long? = slots.getOrNull(position)

    fun stepChapter(
        firstVisible: Int,
        direction: Int,
    ): Int? {
        if (starts.isEmpty()) return null
        val current = starts.indexOfLast { it <= firstVisible }.coerceAtLeast(0)
        return (current + direction).mod(starts.size)
    }

    companion object {
        fun flat(articles: List<PublicationEntry>): PublicationIndex {
            val starts = linkedMapOf<String, Int>()
            articles.forEachIndexed { index, article ->
                if (article.chapter !in starts) starts[article.chapter] = index
            }
            return PublicationIndex(starts, articles.map { it.id })
        }

        fun accordion(
            articles: List<PublicationEntry>,
            expanded: Set<String>,
        ): PublicationIndex {
            val starts = linkedMapOf<String, Int>()
            val slots = mutableListOf<Long?>(null) // The first chapter includes the hero spacer.
            for ((title, group) in articles.groupBy { it.chapter }) {
                starts[title] = if (starts.isEmpty()) 0 else slots.size
                slots.add(null)
                if (title !in expanded) continue
                var subChapter = ""
                for (article in group) {
                    if (article.subChapter != subChapter) {
                        slots.add(null)
                        subChapter = article.subChapter
                    }
                    slots.add(article.id)
                }
            }
            return PublicationIndex(starts, slots)
        }
    }
}
