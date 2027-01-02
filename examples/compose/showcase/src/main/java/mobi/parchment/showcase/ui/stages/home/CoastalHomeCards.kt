// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.home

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.showcase.data.HomeTopicCardModel
import mobi.parchment.showcase.domain.CoastFraming
import mobi.parchment.showcase.ui.kit.CoastalArtworkCanvas
import mobi.parchment.showcase.ui.kit.CoastalChevronDirection
import mobi.parchment.showcase.ui.kit.CoastalChevronIcon
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvAudio
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvConfig
import mobi.parchment.showcase.ui.kit.SHOWCASE_BORDER_DP
import mobi.parchment.showcase.ui.kit.coastalTvFocusable
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

internal const val HOME_THUMBNAIL_SIZE_DP: Int = 56

private const val HOME_HERO_MIN_HEIGHT_DP: Int = 184
private const val HOME_HERO_PAD_H_DP: Int = 18
private const val HOME_HERO_PAD_TOP_DP: Int = 48
private const val HOME_HERO_PAD_BOTTOM_DP: Int = 16
private const val HOME_SPOTLIGHT_MIN_HEIGHT_DP: Int = 116
private const val HOME_SPOTLIGHT_PAD_START_DP: Int = 14
private const val HOME_SPOTLIGHT_PAD_TOP_DP: Int = 32
private const val HOME_SPOTLIGHT_PAD_END_DP: Int = 12
private const val HOME_SPOTLIGHT_PAD_BOTTOM_DP: Int = 12
private const val HOME_SPOTLIGHT_STACK_VIEWPORT_DP: Int = 340
private const val HOME_SPOTLIGHT_STACK_FONT_SCALE: Float = 1.75f
private const val HOME_TOPIC_MIN_HEIGHT_DP: Int = 72
private const val HOME_MAX_TEXT_LINES: Int = 2

@Composable
internal fun HomeHeroSlot(
    requester: FocusRequester?,
    onAttachChanged: (Boolean) -> Unit,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    if (requester != null) {
        DisposableEffect(Unit) {
            onAttachChanged(true)
            onDispose { onAttachChanged(false) }
        }
    }
    val focusMod = if (requester != null) modifier.focusRequester(requester) else modifier
    HomeHeroCard(modifier = focusMod, onClick = onClick)
}

@Composable
private fun HomeHeroCard(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current

    Box(
        modifier =
            modifier
                .heightIn(min = HOME_HERO_MIN_HEIGHT_DP.dp)
                .coastalTvFocusable(cornerRadius = tokens.spacing.cardRadius)
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card)
                .semantics(mergeDescendants = true) {
                    testTag = "home:hero_atlas"
                    contentDescription = "Explore Tidal atlas, the parallax gallery"
                }.clickable(role = Role.Button) {
                    audio.playClick(view)
                    onClick()
                },
    ) {
        CoastalArtworkCanvas(tokens.atlasPrints.light, CoastFraming.Top, Modifier.matchParentSize())
        HeroCaption(Modifier.align(Alignment.BottomStart).fillMaxWidth())
    }
}

@Composable
private fun HeroCaption(modifier: Modifier = Modifier) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    Column(
        modifier =
            modifier
                .background(tokens.colors.semantic.scrimBrush)
                .padding(
                    start = HOME_HERO_PAD_H_DP.dp,
                    top = HOME_HERO_PAD_TOP_DP.dp,
                    end = HOME_HERO_PAD_H_DP.dp,
                    bottom = HOME_HERO_PAD_BOTTOM_DP.dp,
                ),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
    ) {
        BasicText(
            text = "PARALLAX GALLERY",
            style = typography.eyebrow.copy(color = tokens.colors.ink.gold),
            maxLines = HOME_MAX_TEXT_LINES,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            BasicText(
                text = "Tidal atlas",
                style = typography.heroDisplay,
                modifier = Modifier.weight(1f),
                maxLines = HOME_MAX_TEXT_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            CoastalChevronIcon(CoastalChevronDirection.FORWARD, tokens.colors.ink.accent)
        }
    }
}

@Composable
internal fun HomeSpotlightRow(
    horizontalPad: Dp,
    onOpenGallery: () -> Unit,
    onOpenSpatial: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    Layout(
        content = {
            HomeSpotlightCard(
                "Coastal Gallery",
                tokens.atlasPrints.arch,
                "home:spotlight_gallery",
                Modifier,
                onOpenGallery,
            )
            HomeSpotlightCard(
                "Spatial 3D Folio",
                tokens.atlasPrints.wharf,
                "home:spotlight_spatial",
                Modifier,
                onOpenSpatial,
            )
        },
        modifier = Modifier.fillMaxWidth(),
    ) { (gallery, spatial), constraints ->
        val width = constraints.maxWidth
        val gap = tokens.spacing.md.roundToPx()
        // Use the same viewport breakpoint on TV, where the list has smaller insets.
        val viewport = (width + 2 * horizontalPad.roundToPx()).toDp()
        val stack =
            fontScale >= HOME_SPOTLIGHT_STACK_FONT_SCALE || viewport < HOME_SPOTLIGHT_STACK_VIEWPORT_DP.dp
        val firstWidth = if (stack) width else (width - gap) / 2
        val secondWidth = if (stack) width else width - gap - firstWidth
        val first = gallery.measure(Constraints.fixedWidth(firstWidth))
        val second = spatial.measure(Constraints.fixedWidth(secondWidth))
        val height = if (stack) first.height + gap + second.height else maxOf(first.height, second.height)
        layout(width, height) {
            first.placeRelative(0, 0)
            if (stack) second.placeRelative(0, first.height + gap) else second.placeRelative(first.width + gap, 0)
        }
    }
}

@Composable
internal fun HomeSpotlightCard(
    title: String,
    artworkRes: Int,
    tag: String,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current

    Box(
        modifier =
            modifier
                .heightIn(min = HOME_SPOTLIGHT_MIN_HEIGHT_DP.dp)
                .coastalTvFocusable(cornerRadius = tokens.spacing.cardRadius)
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card)
                .semantics(mergeDescendants = true) { testTag = tag }
                .clickable(role = Role.Button) {
                    audio.playClick(view)
                    onClick()
                },
    ) {
        CoastalArtworkCanvas(artworkRes, CoastFraming.Center, Modifier.matchParentSize())
        Row(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(tokens.colors.semantic.scrimBrush)
                    .padding(
                        start = HOME_SPOTLIGHT_PAD_START_DP.dp,
                        top = HOME_SPOTLIGHT_PAD_TOP_DP.dp,
                        end = HOME_SPOTLIGHT_PAD_END_DP.dp,
                        bottom = HOME_SPOTLIGHT_PAD_BOTTOM_DP.dp,
                    ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            BasicText(
                text = title,
                style = typography.cardTitle.copy(color = Color.White),
                modifier = Modifier.weight(1f),
                maxLines = HOME_MAX_TEXT_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            CoastalChevronIcon(CoastalChevronDirection.FORWARD, tokens.colors.ink.accent)
        }
    }
}

@Composable
internal fun HomeTopicCard(
    topic: HomeTopicCardModel,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current

    Row(
        modifier =
            modifier
                .heightIn(min = HOME_TOPIC_MIN_HEIGHT_DP.dp)
                .coastalTvFocusable(cornerRadius = tokens.spacing.cardRadius)
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card)
                .semantics(mergeDescendants = true) { testTag = topic.tag }
                .clickable(role = Role.Button) {
                    audio.playClick(view)
                    onClick()
                }.padding(tokens.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.md),
    ) {
        CoastalArtworkCanvas(
            resId = topic.artworkRes,
            framing = topic.framing,
            modifier = Modifier.size(HOME_THUMBNAIL_SIZE_DP.dp).clip(shapes.thumbnail),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(
                text = topic.title,
                style = typography.cardTitle,
                maxLines = if (LocalShowcaseTvConfig.current.isTv) 1 else HOME_MAX_TEXT_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = topic.subtitle,
                style = typography.subtitle,
                maxLines = HOME_MAX_TEXT_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
        CoastalChevronIcon(CoastalChevronDirection.FORWARD, tokens.colors.ink.accent)
    }
}
