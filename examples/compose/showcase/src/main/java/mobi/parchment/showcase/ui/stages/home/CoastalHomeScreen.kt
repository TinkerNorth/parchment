// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.showcase.data.HomeTopicList
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.ShowcaseScreen
import mobi.parchment.showcase.ui.kit.LocalCoastalArtworkCache
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvConfig
import mobi.parchment.showcase.ui.kit.requestFocusIfAttached
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

private const val HOME_BREAKPOINT_MEDIUM_DP: Int = 600
private const val HOME_BREAKPOINT_LARGE_DP: Int = 840
private const val HOME_MAX_WIDTH_MEDIUM_DP: Int = 560
private const val HOME_MAX_WIDTH_LARGE_DP: Int = 720
private const val HOME_HORIZONTAL_PAD_DP: Int = 20
private const val HOME_PREFETCH_LOOKAHEAD: Int = 3
private const val HOME_TOPIC_FIRST_INDEX: Int = 4
private const val HOME_TV_WIDESCREEN_DP: Int = 560

private const val HOME_KEY_HEADER: Long = 10_001L
private const val HOME_KEY_HERO: Long = 10_002L
private const val HOME_KEY_SPOTLIGHTS: Long = 10_003L
private const val HOME_KEY_HEADING: Long = 10_004L
internal const val HOME_KEY_TOPIC_BASE: Long = 10_100L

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
        modifier = Modifier.fillMaxSize().parchmentFrameRate(listState),
        state = listState,
        contentPadding = listPadding,
        spacing = tokens.spacing.md,
    ) {
        item(key = HOME_KEY_HEADER) { HomeColumnSlot { CoastalHomeHeader(engine, onCycleEngine) } }
        item(key = HOME_KEY_HERO) {
            HomeColumnSlot {
                HomeHeroSlot(
                    requester = heroFocusRequester,
                    onAttachChanged = onHeroAttachChanged,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onOpenScreen(ShowcaseScreen.G4_TRAVEL) },
                )
            }
        }
        item(key = HOME_KEY_SPOTLIGHTS) {
            HomeColumnSlot {
                HomeSpotlightRow(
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
                HomeTopicCard(topic = topic, modifier = Modifier.fillMaxWidth()) {
                    onOpenScreen(topic.screen)
                }
            }
        }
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
