// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.rememberParchmentState

private const val HOME_BREAKPOINT_MEDIUM_DP: Int = 600
private const val HOME_BREAKPOINT_LARGE_DP: Int = 840
private const val HOME_MAX_WIDTH_MEDIUM_DP: Int = 560
private const val HOME_MAX_WIDTH_LARGE_DP: Int = 720
private const val HOME_HORIZONTAL_PAD_DP: Int = 20
private const val HOME_MARK_SIZE_DP: Int = 40
private const val HOME_ENGINE_MIN_DP: Int = 48
private const val HOME_HERO_MIN_HEIGHT_DP: Int = 184
private const val HOME_HERO_PAD_H_DP: Int = 18
private const val HOME_HERO_PAD_TOP_DP: Int = 48
private const val HOME_HERO_PAD_BOTTOM_DP: Int = 16
private const val HOME_SPOTLIGHT_MIN_HEIGHT_DP: Int = 116
private const val HOME_SPOTLIGHT_PAD_START_DP: Int = 14
private const val HOME_SPOTLIGHT_PAD_TOP_DP: Int = 32
private const val HOME_SPOTLIGHT_PAD_END_DP: Int = 12
private const val HOME_SPOTLIGHT_PAD_BOTTOM_DP: Int = 12
private const val HOME_SPOTLIGHT_STACK_WIDTH_DP: Int = 300
private const val HOME_SPOTLIGHT_STACK_FONT_SCALE: Float = 1.75f
private const val HOME_TOPIC_MIN_HEIGHT_DP: Int = 72
private const val HOME_THUMBNAIL_SIZE_DP: Int = 56
private const val HOME_PREFETCH_LOOKAHEAD: Int = 3
private const val HOME_TOPIC_FIRST_INDEX: Int = 4
private const val HOME_MAX_TEXT_LINES: Int = 2

private const val HOME_KEY_HEADER: Long = 10_001L
private const val HOME_KEY_HERO: Long = 10_002L
private const val HOME_KEY_SPOTLIGHTS: Long = 10_003L
private const val HOME_KEY_HEADING: Long = 10_004L
private const val HOME_KEY_TOPIC_BASE: Long = 10_100L

@Composable
internal fun CoastalHomeScreen(
    engine: ShowcaseEngine,
    topics: HomeTopicList,
    onOpenScreen: (ShowcaseScreen) -> Unit,
    onCycleEngine: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalCoastalTokens.current
    val listState = rememberParchmentState()
    HomeThumbnailPrefetchEffect(listState = listState, topics = topics)

    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxSize()
                .background(tokens.colors.surfaces.canvas),
    ) {
        val columnMaxWidth =
            when {
                maxWidth >= HOME_BREAKPOINT_LARGE_DP.dp -> HOME_MAX_WIDTH_LARGE_DP.dp
                maxWidth >= HOME_BREAKPOINT_MEDIUM_DP.dp -> HOME_MAX_WIDTH_MEDIUM_DP.dp
                else -> maxWidth
            }
        val effectiveColumnWidth = (columnMaxWidth - (HOME_HORIZONTAL_PAD_DP * 2).dp).coerceAtLeast(0.dp)
        CoastalHomeList(
            listState = listState,
            columnMaxWidth = columnMaxWidth,
            effectiveColumnWidth = effectiveColumnWidth,
            engine = engine,
            topics = topics,
            onOpenScreen = onOpenScreen,
            onCycleEngine = onCycleEngine,
        )
    }
}

@Composable
private fun HomeThumbnailPrefetchEffect(
    listState: ParchmentState,
    topics: HomeTopicList,
) {
    val artworkCache = LocalCoastalArtworkCache.current
    val density = LocalDensity.current

    LaunchedEffect(listState, artworkCache, topics, density) {
        val thumbPx = with(density) { HOME_THUMBNAIL_SIZE_DP.dp.roundToPx() }
        val observer =
            ParchmentWorkingRangeObserver { entered, _, _ ->
                if (artworkCache != null) {
                    for (index in entered) {
                        val topicIndex = index - HOME_TOPIC_FIRST_INDEX
                        if (topicIndex in topics.items.indices) {
                            val topic = topics[topicIndex]
                            artworkCache.prewarm(topic.artworkRes, topic.framing, thumbPx, thumbPx)
                        }
                    }
                }
            }
        listState.prefetchConfig = ParchmentPrefetchConfig(HOME_PREFETCH_LOOKAHEAD, observer)
    }
}

@Composable
private fun CoastalHomeList(
    listState: ParchmentState,
    columnMaxWidth: Dp,
    effectiveColumnWidth: Dp,
    engine: ShowcaseEngine,
    topics: HomeTopicList,
    onOpenScreen: (ShowcaseScreen) -> Unit,
    onCycleEngine: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current

    val listPadding =
        PaddingValues(
            start = HOME_HORIZONTAL_PAD_DP.dp,
            top = tokens.spacing.md,
            end = HOME_HORIZONTAL_PAD_DP.dp,
            bottom = tokens.spacing.xl,
        )

    LazyParchmentList(
        modifier = Modifier.fillMaxSize().parchmentFrameRate(listState),
        state = listState,
        contentPadding = listPadding,
        spacing = tokens.spacing.md,
    ) {
        item(key = HOME_KEY_HEADER) { HomeColumnSlot(columnMaxWidth) { CoastalHomeHeader(engine, onCycleEngine) } }
        item(key = HOME_KEY_HERO) {
            HomeColumnSlot(columnMaxWidth) { CoastalHomeHeroCard { onOpenScreen(ShowcaseScreen.G4_TRAVEL) } }
        }
        item(key = HOME_KEY_SPOTLIGHTS) {
            HomeColumnSlot(columnMaxWidth) {
                CoastalHomeSpotlightRow(
                    availableWidth = effectiveColumnWidth,
                    onOpenGallery = { onOpenScreen(ShowcaseScreen.G2_PHOTOS) },
                    onOpenSpatial = { onOpenScreen(ShowcaseScreen.SPATIAL_GALLERY) },
                )
            }
        }
        item(key = HOME_KEY_HEADING) {
            HomeColumnSlot(columnMaxWidth) {
                BasicText(
                    text = "EXPLORE BY FEATURE",
                    style = typography.eyebrow,
                    modifier = Modifier.fillMaxWidth().padding(top = tokens.spacing.md).semantics { heading() },
                )
            }
        }
        items(count = topics.size, key = { HOME_KEY_TOPIC_BASE + topics[it].screen.ordinal }) { index ->
            val topic = topics[index]
            HomeColumnSlot(columnMaxWidth) { CoastalHomeTopicCard(topic) { onOpenScreen(topic.screen) } }
        }
    }
}

@Composable
private fun HomeColumnSlot(
    maxWidth: Dp,
    content: @Composable () -> Unit,
) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(modifier = Modifier.widthIn(max = maxWidth).fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun CoastalHomeHeader(
    engine: ShowcaseEngine,
    onCycleEngine: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current

    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = tokens.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.md),
    ) {
        Row(
            modifier = Modifier.weight(1f).semantics(mergeDescendants = true) { testTag = "home:header" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.md),
        ) {
            Image(
                painter = painterResource(tokens.markDrawableRes),
                contentDescription = null,
                modifier = Modifier.size(HOME_MARK_SIZE_DP.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText("Parchment", style = typography.brandTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(
                    text = "Coastal Compose Showcase",
                    style = typography.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HomeEnginePill(engine = engine, onClick = onCycleEngine)
    }
}

@Composable
private fun HomeEnginePill(
    engine: ShowcaseEngine,
    onClick: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current

    Box(
        modifier =
            Modifier
                .widthIn(min = HOME_ENGINE_MIN_DP.dp)
                .heightIn(min = HOME_ENGINE_MIN_DP.dp)
                .clip(shapes.pill)
                .background(tokens.colors.surfaces.raised)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.pill)
                .semantics {
                    testTag = "home:engine_pill"
                    contentDescription = "Engine ${engine.label}. Tap to switch"
                }.clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = engine.label, style = typography.monoBadge, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun CoastalHomeHeroCard(onClick: () -> Unit) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = HOME_HERO_MIN_HEIGHT_DP.dp)
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card)
                .semantics(mergeDescendants = true) {
                    testTag = "home:hero_atlas"
                    contentDescription = "Explore Tidal atlas, the parallax gallery"
                }.clickable(role = Role.Button, onClick = onClick),
    ) {
        CoastalArtworkCanvas(tokens.atlasPrints.light, CoastFraming.Top, Modifier.matchParentSize())
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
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
                maxLines = 1,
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
}

@Composable
private fun CoastalHomeSpotlightRow(
    availableWidth: Dp,
    onOpenGallery: () -> Unit,
    onOpenSpatial: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val fontScale = LocalDensity.current.fontScale
    val stackVertically =
        fontScale >= HOME_SPOTLIGHT_STACK_FONT_SCALE || availableWidth < HOME_SPOTLIGHT_STACK_WIDTH_DP.dp

    if (stackVertically) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.md),
        ) {
            CoastalHomeSpotlightCard(
                "Coastal Gallery",
                tokens.atlasPrints.arch,
                "home:spotlight_gallery",
                Modifier.fillMaxWidth(),
                onOpenGallery,
            )
            CoastalHomeSpotlightCard(
                "Spatial 3D Folio",
                tokens.atlasPrints.wharf,
                "home:spotlight_spatial",
                Modifier.fillMaxWidth(),
                onOpenSpatial,
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.md),
        ) {
            CoastalHomeSpotlightCard(
                "Coastal Gallery",
                tokens.atlasPrints.arch,
                "home:spotlight_gallery",
                Modifier.weight(1f),
                onOpenGallery,
            )
            CoastalHomeSpotlightCard(
                "Spatial 3D Folio",
                tokens.atlasPrints.wharf,
                "home:spotlight_spatial",
                Modifier.weight(1f),
                onOpenSpatial,
            )
        }
    }
}

@Composable
private fun CoastalHomeSpotlightCard(
    title: String,
    artworkRes: Int,
    tag: String,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current

    Box(
        modifier =
            modifier
                .heightIn(min = HOME_SPOTLIGHT_MIN_HEIGHT_DP.dp)
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card)
                .semantics(mergeDescendants = true) { testTag = tag }
                .clickable(role = Role.Button, onClick = onClick),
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
private fun CoastalHomeTopicCard(
    topic: HomeTopicCardModel,
    onClick: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = HOME_TOPIC_MIN_HEIGHT_DP.dp)
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card)
                .semantics(mergeDescendants = true) { testTag = topic.tag }
                .clickable(role = Role.Button, onClick = onClick)
                .padding(tokens.spacing.md),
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
                maxLines = HOME_MAX_TEXT_LINES,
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
