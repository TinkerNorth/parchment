// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.showcase.data.HomeTopicCardModel
import mobi.parchment.showcase.data.HomeTopicList
import mobi.parchment.showcase.domain.CoastFraming
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.ShowcaseScreen
import mobi.parchment.showcase.ui.kit.CoastalArtworkCanvas
import mobi.parchment.showcase.ui.kit.CoastalChevronDirection
import mobi.parchment.showcase.ui.kit.CoastalChevronIcon
import mobi.parchment.showcase.ui.kit.LocalCoastalArtworkCache
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvAudio
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvConfig
import mobi.parchment.showcase.ui.kit.SHOWCASE_BORDER_DP
import mobi.parchment.showcase.ui.kit.coastalTvFocusable
import mobi.parchment.showcase.ui.kit.requestFocusIfAttached
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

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
private const val HOME_SPOTLIGHT_STACK_VIEWPORT_DP: Int = 340
private const val HOME_SPOTLIGHT_STACK_FONT_SCALE: Float = 1.75f
private const val HOME_TOPIC_MIN_HEIGHT_DP: Int = 72
private const val HOME_THUMBNAIL_SIZE_DP: Int = 56
private const val HOME_PREFETCH_LOOKAHEAD: Int = 3
private const val HOME_TOPIC_FIRST_INDEX: Int = 4
private const val HOME_MAX_TEXT_LINES: Int = 2
private const val HOME_TV_WIDESCREEN_DP: Int = 560
private const val HOME_TV_HERO_WEIGHT: Float = 1.35f
private const val HOME_TV_TOPIC_SHELF_HEIGHT_DP: Int = 112
private const val HOME_TV_TOPIC_CARD_WIDTH_DP: Int = 232
private const val HOME_PILL_CORNER_DP: Int = 20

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
    val tvConfig = LocalShowcaseTvConfig.current
    val listState = rememberParchmentState()
    val heroFocusRequester = remember { FocusRequester() }
    var heroAttached by remember { mutableStateOf(false) }

    HomeThumbnailPrefetchEffect(listState = listState, topics = topics)

    LaunchedEffect(tvConfig.isTv, heroAttached) {
        if (tvConfig.isTv && heroAttached) {
            withFrameNanos { }
            heroFocusRequester.requestFocusIfAttached(heroAttached)
        }
    }

    var tvWidthPx by remember { mutableIntStateOf(0) }
    val tvSize = if (tvConfig.isTv) Modifier.onSizeChanged { tvWidthPx = it.width } else Modifier
    Box(modifier = modifier.fillMaxSize().background(tokens.colors.surfaces.canvas).then(tvSize)) {
        if (tvConfig.isTv && with(LocalDensity.current) { tvWidthPx.toDp() >= HOME_TV_WIDESCREEN_DP.dp }) {
            CoastalTvWidescreenHome(
                engine = engine,
                topics = topics,
                heroFocusRequester = heroFocusRequester,
                onHeroAttachChanged = { heroAttached = it },
                onOpenScreen = onOpenScreen,
                onCycleEngine = onCycleEngine,
            )
        } else {
            CoastalHomeList(
                listState = listState,
                engine = engine,
                topics = topics,
                heroFocusRequester = if (tvConfig.isTv) heroFocusRequester else null,
                onHeroAttachChanged = { heroAttached = it },
                onOpenScreen = onOpenScreen,
                onCycleEngine = onCycleEngine,
            )
        }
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
private fun CoastalTvWidescreenHome(
    engine: ShowcaseEngine,
    topics: HomeTopicList,
    heroFocusRequester: FocusRequester,
    onHeroAttachChanged: (Boolean) -> Unit,
    onOpenScreen: (ShowcaseScreen) -> Unit,
    onCycleEngine: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shelfState = rememberParchmentState()

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.md),
    ) {
        CoastalHomeHeader(engine, onCycleEngine)
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.md),
        ) {
            CoastalHomeParts.HeroSlot(
                requester = heroFocusRequester,
                onAttachChanged = onHeroAttachChanged,
                modifier = Modifier.weight(HOME_TV_HERO_WEIGHT).fillMaxHeight(),
                onClick = { onOpenScreen(ShowcaseScreen.G4_TRAVEL) },
            )
            CoastalHomeParts.TvSpotlightColumn(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onOpenGallery = { onOpenScreen(ShowcaseScreen.G2_PHOTOS) },
                onOpenSpatial = { onOpenScreen(ShowcaseScreen.SPATIAL_GALLERY) },
            )
        }
        BasicText(
            text = "EXPLORE BY FEATURE",
            style = typography.eyebrow,
            modifier = Modifier.fillMaxWidth().semantics { heading() },
        )
        LazyParchmentShelf(
            modifier = Modifier.fillMaxWidth().height(HOME_TV_TOPIC_SHELF_HEIGHT_DP.dp).parchmentFrameRate(shelfState),
            state = shelfState,
            spacing = tokens.spacing.md,
        ) {
            items(count = topics.size, key = { HOME_KEY_TOPIC_BASE + topics[it].screen.ordinal }) { index ->
                val topic = topics[index]
                CoastalHomeParts.TopicCard(
                    topic = topic,
                    modifier = Modifier.width(HOME_TV_TOPIC_CARD_WIDTH_DP.dp).fillMaxHeight(),
                    onClick = { onOpenScreen(topic.screen) },
                )
            }
        }
    }
}

@Composable
private fun CoastalHomeList(
    listState: ParchmentState,
    engine: ShowcaseEngine,
    topics: HomeTopicList,
    heroFocusRequester: FocusRequester?,
    onHeroAttachChanged: (Boolean) -> Unit,
    onOpenScreen: (ShowcaseScreen) -> Unit,
    onCycleEngine: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val horizontalPad = if (LocalShowcaseTvConfig.current.isTv) tokens.spacing.xs else HOME_HORIZONTAL_PAD_DP.dp
    val listPadding =
        PaddingValues(start = horizontalPad, top = tokens.spacing.md, end = horizontalPad, bottom = tokens.spacing.xl)

    LazyParchmentList(
        modifier = Modifier.fillMaxSize().measureHomeAtPlacement().parchmentFrameRate(listState),
        state = listState,
        contentPadding = listPadding,
        spacing = tokens.spacing.md,
    ) {
        item(key = HOME_KEY_HEADER) { HomeColumnSlot { CoastalHomeHeader(engine, onCycleEngine) } }
        item(key = HOME_KEY_HERO) {
            HomeColumnSlot {
                CoastalHomeParts.HeroSlot(
                    requester = heroFocusRequester,
                    onAttachChanged = onHeroAttachChanged,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onOpenScreen(ShowcaseScreen.G4_TRAVEL) },
                )
            }
        }
        item(key = HOME_KEY_SPOTLIGHTS) {
            HomeColumnSlot {
                CoastalHomeParts.SpotlightRow(
                    horizontalPad = horizontalPad,
                    onOpenGallery = { onOpenScreen(ShowcaseScreen.G2_PHOTOS) },
                    onOpenSpatial = { onOpenScreen(ShowcaseScreen.SPATIAL_GALLERY) },
                )
            }
        }
        item(key = HOME_KEY_HEADING) {
            HomeColumnSlot {
                BasicText(
                    text = "EXPLORE BY FEATURE",
                    style = typography.eyebrow,
                    modifier = Modifier.fillMaxWidth().padding(top = tokens.spacing.md).semantics { heading() },
                )
            }
        }
        items(count = topics.size, key = { HOME_KEY_TOPIC_BASE + topics[it].screen.ordinal }) { index ->
            val topic = topics[index]
            HomeColumnSlot {
                CoastalHomeParts.TopicCard(topic = topic, modifier = Modifier.fillMaxWidth()) {
                    onOpenScreen(topic.screen)
                }
            }
        }
    }
}

// Android can measure the window at full height before applying the system bars. The list
// consumes its saved anchor on first measure, so use the size that reaches placement.
private fun Modifier.measureHomeAtPlacement(): Modifier =
    layout { measurable, constraints ->
        layout(constraints.maxWidth, constraints.maxHeight) {
            measurable.measure(constraints).place(0, 0)
        }
    }

@Composable
private fun HomeColumnSlot(content: @Composable () -> Unit) {
    val isTv = LocalShowcaseTvConfig.current.isTv
    // The list restores its anchor on the first measure. A width reported after layout is too late.
    Box(
        modifier =
            Modifier.layout { measurable, constraints ->
                val width = constraints.maxWidth
                val viewport = (width + 2 * HOME_HORIZONTAL_PAD_DP.dp.roundToPx()).toDp()
                val column =
                    when {
                        isTv -> width
                        viewport >= HOME_BREAKPOINT_LARGE_DP.dp -> HOME_MAX_WIDTH_LARGE_DP.dp.roundToPx()
                        viewport >= HOME_BREAKPOINT_MEDIUM_DP.dp -> HOME_MAX_WIDTH_MEDIUM_DP.dp.roundToPx()
                        else -> width
                    }.coerceAtMost(width)
                val child = measurable.measure(Constraints.fixedWidth(column))
                val left = Alignment.CenterHorizontally.align(column, width, layoutDirection)
                layout(width, child.height) { child.place(left, 0) }
            },
    ) { content() }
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
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current

    Box(
        modifier =
            Modifier
                .widthIn(min = HOME_ENGINE_MIN_DP.dp)
                .heightIn(min = HOME_ENGINE_MIN_DP.dp)
                .coastalTvFocusable(cornerRadius = HOME_PILL_CORNER_DP.dp)
                .clip(shapes.pill)
                .background(tokens.colors.surfaces.raised)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.pill)
                .semantics {
                    testTag = "home:engine_pill"
                    contentDescription = "Engine ${engine.label}. Tap to switch"
                }.clickable(role = Role.Button) {
                    audio.playClick(view)
                    onClick()
                }.padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = engine.label, style = typography.monoBadge, maxLines = 1, softWrap = false)
    }
}

@Immutable
private object CoastalHomeParts {
    @Composable
    fun HeroSlot(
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
        HeroCard(modifier = focusMod, onClick = onClick)
    }

    @Composable
    fun TvSpotlightColumn(
        modifier: Modifier,
        onOpenGallery: () -> Unit,
        onOpenSpatial: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(tokens.spacing.md)) {
            SpotlightCard(
                title = "Coastal Gallery",
                artworkRes = tokens.atlasPrints.arch,
                tag = "home:spotlight_gallery",
                modifier = Modifier.weight(1f).fillMaxWidth(),
                onClick = onOpenGallery,
            )
            SpotlightCard(
                title = "Spatial 3D Folio",
                artworkRes = tokens.atlasPrints.wharf,
                tag = "home:spotlight_spatial",
                modifier = Modifier.weight(1f).fillMaxWidth(),
                onClick = onOpenSpatial,
            )
        }
    }

    @Composable
    fun HeroCard(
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
    fun SpotlightRow(
        horizontalPad: Dp,
        onOpenGallery: () -> Unit,
        onOpenSpatial: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        Layout(
            content = {
                SpotlightCard(
                    "Coastal Gallery",
                    tokens.atlasPrints.arch,
                    "home:spotlight_gallery",
                    Modifier,
                    onOpenGallery,
                )
                SpotlightCard(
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
    fun SpotlightCard(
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
    fun TopicCard(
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
}
