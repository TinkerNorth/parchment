// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.publication

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentListScope
import mobi.parchment.showcase.data.PublicationArticle
import mobi.parchment.showcase.data.PublicationChapterGroup
import mobi.parchment.showcase.domain.CoastFraming
import mobi.parchment.showcase.ui.kit.CoastalArtworkCanvas
import mobi.parchment.showcase.ui.kit.CoastalBadgePill
import mobi.parchment.showcase.ui.kit.CoastalChip
import mobi.parchment.showcase.ui.kit.CoastalWrapRow
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvAudio
import mobi.parchment.showcase.ui.kit.SHOWCASE_BORDER_DP
import mobi.parchment.showcase.ui.kit.coastalTvFocusable
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

internal const val PUBLICATION_THUMB_DP: Int = 56
internal const val PUBLICATION_HERO_MIN_HEIGHT_DP: Int = 148
internal const val PUBLICATION_ARTICLE_MIN_HEIGHT_DP: Int = 76

private const val SUBHEADER_KEY_BASE: Long = 36_000L
private const val TOUCH_TARGET_MIN_DP: Int = 48
private const val HERO_PAD_TOP_DP: Int = 42
private const val CHAPTER_ACCENT_BAR_WIDTH_DP: Int = 3
private const val CHAPTER_ACCENT_BAR_HEIGHT_DP: Int = 22
private const val ARTICLE_MAX_SUMMARY_LINES: Int = 2
private const val SUBCHAPTER_CONTENT_TYPE: String = "pub_subchapter"
private const val ARTICLE_CONTENT_TYPE: String = "pub_article"

internal enum class PublicationToolbarAction {
    ADD_PREFACE,
    REMOVE_CH2,
    JUMP_FEATURE,
    JUMP_MISSING,
    TOGGLE_MILLION,
    JUMP_MILLION,
}

internal fun ParchmentListScope.emitPublicationChapterItems(chapter: PublicationChapterGroup) {
    var lastSub = ""
    for (article in chapter.articles.items) {
        if (article.subChapter != lastSub) {
            lastSub = article.subChapter
            nestedStickyHeader(key = SUBHEADER_KEY_BASE + article.id, contentType = SUBCHAPTER_CONTENT_TYPE) {
                PublicationSubChapterBanner(article.subChapter)
            }
        }
        item(key = article.id, contentType = ARTICLE_CONTENT_TYPE) {
            PublicationArticleCard(article = article)
        }
    }
}

@Composable
internal fun PublicationControlsSection(
    millionMode: Boolean,
    onAction: (PublicationToolbarAction) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current

    Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
        BasicText(text = "ISSUE & ARCHIVE CONTROLS", style = typography.eyebrow)
        CoastalWrapRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            CoastalChip("Add Preface", tag = "g3:preface") { onAction(PublicationToolbarAction.ADD_PREFACE) }
            CoastalChip("Remove Ch2", tag = "g3:remove_ch2") { onAction(PublicationToolbarAction.REMOVE_CH2) }
            CoastalChip("Jump Feature", tag = "g3:jump_feature") { onAction(PublicationToolbarAction.JUMP_FEATURE) }
            CoastalChip("Jump Missing", tag = "g3:jump_missing") { onAction(PublicationToolbarAction.JUMP_MISSING) }
            CoastalChip("1M Survey", selected = millionMode, tag = "g3:million") {
                onAction(PublicationToolbarAction.TOGGLE_MILLION)
            }
            CoastalChip("Jump 750K", tag = "g3:jump_750k") { onAction(PublicationToolbarAction.JUMP_MILLION) }
        }
    }
}

@Composable
internal fun PublicationIssueHeroBanner(
    articleCount: Int,
    expandedCount: Int,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = PUBLICATION_HERO_MIN_HEIGHT_DP.dp)
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card)
                .semantics(mergeDescendants = true) { testTag = "g3:hero_banner" },
    ) {
        CoastalArtworkCanvas(
            resId = tokens.atlasPrints.stacks,
            framing = CoastFraming.StandardPrimary,
            modifier = Modifier.matchParentSize(),
        )
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(tokens.colors.semantic.scrimBrush)
                    .padding(
                        start = tokens.spacing.lg,
                        top = HERO_PAD_TOP_DP.dp,
                        end = tokens.spacing.lg,
                        bottom = tokens.spacing.md,
                    ),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            BasicText(
                text = "ISSUE NO. 42 · COASTAL ARCHIVE",
                style = typography.eyebrow.copy(color = tokens.colors.ink.gold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = "Craft & Motion",
                style = typography.heroDisplay,
                maxLines = ARTICLE_MAX_SUMMARY_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = "$articleCount articles · $expandedCount chapters open",
                style = typography.caption.copy(color = Color.White),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun PublicationChapterHeader(
    modifier: Modifier,
    label: String,
    articleCount: Int,
    isExpanded: Boolean,
    tag: String,
    onToggle: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current
    val glyph = if (isExpanded) "▾" else "▸"

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = TOUCH_TARGET_MIN_DP.dp)
                .coastalTvFocusable(cornerRadius = tokens.spacing.sm)
                .clip(shapes.badge)
                .background(tokens.colors.surfaces.raised)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.badge)
                .semantics {
                    heading()
                    testTag = tag
                }.clickable(role = Role.Button) {
                    audio.playClick(view)
                    onToggle()
                }.padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
    ) {
        Box(
            modifier =
                Modifier
                    .width(CHAPTER_ACCENT_BAR_WIDTH_DP.dp)
                    .height(CHAPTER_ACCENT_BAR_HEIGHT_DP.dp)
                    .clip(shapes.badge)
                    .background(tokens.colors.ink.accent),
        )
        BasicText(
            text = "$glyph $label",
            modifier = Modifier.weight(1f),
            style = typography.cardTitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        CoastalBadgePill(label = "$articleCount articles")
    }
}

@Composable
internal fun PublicationSubChapterBanner(label: String) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(tokens.colors.surfaces.canvas)
                .semantics { heading() }
                .padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.xs),
    ) {
        BasicText(
            text = label.uppercase(),
            style = typography.eyebrow,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun PublicationArticleCard(
    article: PublicationArticle,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = PUBLICATION_ARTICLE_MIN_HEIGHT_DP.dp)
                .coastalTvFocusable(cornerRadius = tokens.spacing.cardRadius, makeFocusable = true)
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card)
                .semantics(mergeDescendants = true) { testTag = "g3:article_${article.id}" }
                .padding(tokens.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.md),
    ) {
        CoastalArtworkCanvas(
            resId = article.artworkRes,
            framing = article.framing,
            modifier = Modifier.size(PUBLICATION_THUMB_DP.dp).clip(shapes.thumbnail),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            BasicText(
                text = article.title,
                style = typography.cardTitle,
                maxLines = ARTICLE_MAX_SUMMARY_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            if (article.summary.isNotEmpty()) {
                BasicText(
                    text = article.summary,
                    style = typography.subtitle,
                    maxLines = ARTICLE_MAX_SUMMARY_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicText(
                text = "${article.chapter} · ${article.subChapter}",
                style = typography.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun PublicationArchiveRowCard(
    index: Int,
    subtitle: String,
    rowHeightDp: Dp,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val ordinal = index + 1

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .height(rowHeightDp)
                .coastalTvFocusable(cornerRadius = tokens.spacing.sm, makeFocusable = true)
                .clip(shapes.badge)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.badge)
                .semantics(mergeDescendants = true) { testTag = "g3:archive_$index" }
                .padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
    ) {
        CoastalBadgePill(label = "#$ordinal")
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(
                text = "Archive Row #$ordinal",
                style = typography.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = subtitle,
                style = typography.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
