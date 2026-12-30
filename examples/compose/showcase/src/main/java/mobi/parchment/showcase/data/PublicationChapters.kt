// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.data

private const val CHAPTER_KEY_BASE: Long = 100_000_000_000L

internal fun chapterKeyFor(chapter: String): Long = CHAPTER_KEY_BASE + chapter.hashCode().toLong()

internal fun groupPublicationChapters(articles: PublicationArticleList): PublicationChapterList {
    val grouped = LinkedHashMap<String, MutableList<PublicationArticle>>()
    for (article in articles.items) {
        grouped.getOrPut(article.chapter) { ArrayList() } += article
    }
    val chapters =
        grouped.entries.map { (chapter, items) ->
            PublicationChapterGroup(
                key = chapterKeyFor(chapter),
                title = chapter,
                articles = PublicationArticleList(items),
            )
        }
    return PublicationChapterList(chapters)
}
