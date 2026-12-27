// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentListScope

private const val CHAPTER_KEY_BASE: Long = 100_000_000_000L
private const val SUBHEADER_KEY_BASE: Long = 36_000L
private const val ARTICLE_HEIGHT_DP: Int = 64
private const val ROW_PAD_V_DP: Int = 6

@Immutable
internal data class PublicationChapterGroup(
    val key: Long,
    val title: String,
    val articles: List<PublicationArticle>,
)

internal fun chapterKeyFor(chapter: String): Long = CHAPTER_KEY_BASE + chapter.hashCode().toLong()

internal fun groupPublicationChapters(articles: List<PublicationArticle>): List<PublicationChapterGroup> {
    val grouped = LinkedHashMap<String, MutableList<PublicationArticle>>()
    for (article in articles) {
        grouped.getOrPut(article.chapter) { ArrayList() }.add(article)
    }
    return grouped.entries.map { (chapter, items) ->
        PublicationChapterGroup(key = chapterKeyFor(chapter), title = chapter, articles = items)
    }
}

internal fun ParchmentListScope.emitPublicationChapterItems(chapter: PublicationChapterGroup) {
    var lastSub = ""
    for (article in chapter.articles) {
        if (article.subChapter != lastSub) {
            lastSub = article.subChapter
            nestedStickyHeader(key = SUBHEADER_KEY_BASE + article.id) {
                PublicationSubChapterBanner(article.subChapter)
            }
        }
        item(key = article.id) {
            PublicationRowCard(article.title, "${article.chapter} • ${article.subChapter}", ARTICLE_HEIGHT_DP)
        }
    }
}

@Composable
internal fun PublicationIssueHeroBanner(
    articleCount: Int,
    expandedCount: Int,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(COLOR_ACCENT_SOFT))
                .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_ACCENT), shape)
                .semantics { testTag = "g3:hero_banner" }
                .padding(horizontal = SHOWCASE_GAP_MD_DP.dp, vertical = SHOWCASE_GAP_SM_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        BasicText(text = "Issue No. 42 · Craft & Motion", style = ShowcaseTitleStyle)
        BasicText(
            text = "$articleCount articles · $expandedCount chapters open",
            style = ShowcaseMutedStyle,
        )
    }
}

@Composable
internal fun PublicationChapterHeader(
    label: String,
    articleCount: Int,
    isExpanded: Boolean,
    tag: String,
    onToggle: () -> Unit,
) {
    val glyph = if (isExpanded) "▾" else "▸"
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(Color(COLOR_ACCENT))
                .semantics {
                    heading()
                    testTag = tag
                }.clickable(role = Role.Button, onClick = onToggle)
                .padding(horizontal = SHOWCASE_GAP_SM_DP.dp, vertical = SHOWCASE_GAP_XS_DP.dp),
        horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
    ) {
        BasicText(
            text = "$glyph $label",
            modifier = Modifier.weight(1f),
            style = ShowcaseTitleStyle.copy(color = Color(COLOR_SURFACE)),
        )
        BasicText(
            text = "$articleCount articles",
            style = ShowcaseMutedStyle.copy(color = Color(COLOR_ACCENT_SOFT)),
        )
    }
}

@Composable
internal fun PublicationSubChapterBanner(label: String) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(Color(COLOR_ACCENT_SOFT))
                .semantics { heading() }
                .padding(horizontal = SHOWCASE_GAP_SM_DP.dp, vertical = SHOWCASE_GAP_XS_DP.dp),
    ) {
        BasicText(text = label, style = ShowcaseTitleStyle.copy(color = Color(COLOR_INK)))
    }
}

@Composable
internal fun PublicationRowCard(
    title: String,
    subtitle: String,
    heightDp: Int,
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = heightDp.dp)
                .clip(shape)
                .background(Color(COLOR_SURFACE))
                .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_BORDER), shape)
                .padding(horizontal = SHOWCASE_GAP_SM_DP.dp, vertical = ROW_PAD_V_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        BasicText(text = title, style = ShowcaseTitleStyle)
        BasicText(text = subtitle, style = ShowcaseMutedStyle)
    }
}
