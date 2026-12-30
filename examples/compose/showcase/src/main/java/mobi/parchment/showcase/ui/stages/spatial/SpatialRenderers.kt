// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.spatial

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.LazyParchmentPager
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentSpatialMotionPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.parchmentFocusToAlign
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.parchmentSpatialMotion
import mobi.parchment.compose.lazy.parchmentTapToFocus
import mobi.parchment.compose.lazy.rememberParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.showcase.data.SpatialArtifactList
import mobi.parchment.showcase.domain.SpatialGalleryMode
import mobi.parchment.showcase.domain.stages.spatialPagerTarget
import mobi.parchment.showcase.ui.kit.LocalCoastalArtworkCache
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvFocusHost
import mobi.parchment.showcase.ui.kit.SpatialSwipeBadges
import mobi.parchment.showcase.ui.kit.showcasePreviewKeyDownHandler
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import kotlin.math.abs

private const val SPATIAL_SHELF_CARD_W_DP: Int = 212
private const val SPATIAL_CARD_H_DP: Int = 264
private const val SPATIAL_MIN_CARD_H_DP: Int = 160
private const val SPATIAL_STAGE_PAD_V_DP: Int = 16
private const val SPATIAL_PAGER_MIN_PAD_H_DP: Int = 24
private const val SPATIAL_PAGER_PAD_DIVISOR: Int = 4
private const val SPATIAL_DECK_PAD_H_DP: Int = 24
private const val SPATIAL_DECK_MAX_WIDTH_DP: Int = 440
private const val SPATIAL_DECK_HEIGHT_DP: Int = 304
private const val SPATIAL_DECK_CARD_H_DP: Int = 280
private const val SPATIAL_HALF_DIVISOR: Int = 2
private const val SPATIAL_PREFETCH_LOOKAHEAD: Int = 3

@Stable
private class FixedSpatialExtentProvider(
    private val extentPx: Int,
) : ParchmentItemExtentProvider {
    override fun getItemExtent(
        position: Int,
        vertical: Boolean,
    ): Int = extentPx

    override fun getItemExtentPrefix(
        count: Int,
        vertical: Boolean,
    ): Long = if (extentPx > 0) count.toLong() * extentPx.toLong() else -1L
}

@Composable
internal fun SpatialNativeStage(
    cards: SpatialCards,
    viewport: DpSize,
) {
    val mode = cards.stage.ui.mode
    if (mode == SpatialGalleryMode.CARD_DECK) {
        SpatialNativeCardDeck(cards)
        return
    }
    val state = rememberParchmentState()
    val policy = remember(mode) { motionPolicyFor(mode) }
    val dimensions = spatialDimensions(viewport, mode)
    val density = LocalDensity.current
    val width = with(density) { dimensions.width.roundToPx().coerceAtLeast(1) }
    val height = with(density) { dimensions.height.roundToPx().coerceAtLeast(1) }
    SideEffect { state.candidateOverscanPx = width }
    PrefetchEffect(state, cards.stage.artifacts, width, height)
    if (mode == SpatialGalleryMode.CARD_CUBE || mode == SpatialGalleryMode.BOOK_FLIP) {
        SpatialNativePager(cards, state, policy, dimensions)
    } else {
        SpatialNativeShelf(cards, state, policy, dimensions)
    }
}

private data class SpatialDimensions(
    val width: Dp,
    val height: Dp,
    val padding: PaddingValues,
)

@Composable
private fun spatialDimensions(
    viewport: DpSize,
    mode: SpatialGalleryMode,
): SpatialDimensions {
    val pager = mode == SpatialGalleryMode.CARD_CUBE || mode == SpatialGalleryMode.BOOK_FLIP
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val shelfWidth = SPATIAL_SHELF_CARD_W_DP.dp * fontScale
    val width =
        if (pager) {
            val pad = (viewport.width / SPATIAL_PAGER_PAD_DIVISOR).coerceAtLeast(SPATIAL_PAGER_MIN_PAD_H_DP.dp)
            (viewport.width - pad * 2).coerceAtLeast(shelfWidth.coerceAtMost(viewport.width))
        } else {
            shelfWidth.coerceAtMost(viewport.width)
        }
    val height =
        (SPATIAL_CARD_H_DP.dp * fontScale)
            .coerceAtMost((viewport.height - SPATIAL_STAGE_PAD_V_DP.dp).coerceAtLeast(SPATIAL_MIN_CARD_H_DP.dp))
            .coerceAtMost(viewport.height)
    val horizontal = (viewport.width - width) / SPATIAL_HALF_DIVISOR
    val vertical = (viewport.height - height) / SPATIAL_HALF_DIVISOR
    return SpatialDimensions(width, height, PaddingValues(horizontal = horizontal, vertical = vertical))
}

@Composable
private fun SpatialNativeShelf(
    cards: SpatialCards,
    state: ParchmentState,
    policy: ParchmentSpatialMotionPolicy,
    dimensions: SpatialDimensions,
) {
    val artifacts = cards.stage.artifacts
    val mode = cards.stage.ui.mode
    val circular = mode.isCircular
    val spacing = if (mode == SpatialGalleryMode.ACCORDION) 0.dp else LocalCoastalTokens.current.spacing.md
    val flingBehavior = rememberParchmentSnapFlingBehavior(state = state)
    val shapes = LocalCoastalShapes.current
    val density = LocalDensity.current
    val cardWidthPx = with(density) { dimensions.width.roundToPx().coerceAtLeast(1) }
    val extentProvider = remember(cardWidthPx) { FixedSpatialExtentProvider(cardWidthPx) }
    LazyParchmentShelf(
        modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
        state = state,
        contentPadding = dimensions.padding,
        spacing = spacing,
        extentProvider = extentProvider,
        circular = circular,
        flingBehavior = flingBehavior,
        clipToPadding = false,
    ) {
        items(count = artifacts.size, key = { artifacts[it].id }) { index ->
            val artifact = artifacts[index]
            SpatialCardChrome.ArtifactCard(
                artifact = artifact,
                cards = cards,
                modifier =
                    Modifier
                        .width(dimensions.width)
                        .height(dimensions.height)
                        .parchmentSpatialMotion(state, index, policy, clipShape = shapes.card)
                        .parchmentTapToFocus(state, index)
                        .parchmentFocusToAlign(state, index),
            )
        }
    }
}

@Composable
private fun SpatialNativePager(
    cards: SpatialCards,
    state: ParchmentState,
    policy: ParchmentSpatialMotionPolicy,
    dimensions: SpatialDimensions,
) {
    val artifacts = cards.stage.artifacts
    val shapes = LocalCoastalShapes.current
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val host = LocalShowcaseTvFocusHost.current
    LazyParchmentPager(
        modifier =
            Modifier
                .fillMaxSize()
                .parchmentFrameRate(state)
                .showcasePreviewKeyDownHandler { key ->
                    val target = pagerTurnIndex(key, state, artifacts.size, rtl)
                    if (target != null) {
                        scope.launch {
                            state.animateScrollToItem(target)
                            if (!host.isModalActive) cards.focus.pendingId = artifacts[target].id
                        }
                    }
                    target != null
                },
        state = state,
        contentPadding = dimensions.padding,
    ) {
        items(count = artifacts.size, key = { artifacts[it].id }) { index ->
            val artifact = artifacts[index]
            SpatialCardChrome.ArtifactCard(
                artifact = artifact,
                cards = cards,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .parchmentSpatialMotion(state, index, policy, clipShape = shapes.card)
                        .parchmentFocusToAlign(state, index),
            )
        }
    }
}

private fun pagerTurnIndex(
    key: Key,
    state: ParchmentState,
    count: Int,
    rtl: Boolean,
): Int? {
    if (key != Key.DirectionLeft && key != Key.DirectionRight) return null
    val info = state.layoutInfo
    val center = info.viewportSize.width / SPATIAL_HALF_DIVISOR
    val current =
        info.visibleItemsInfo.minByOrNull {
            abs(it.offset.x + it.size.width / SPATIAL_HALF_DIVISOR - center)
        }
    return current?.let { spatialPagerTarget(it.index, count, key == Key.DirectionRight, rtl) }
}

@Composable
private fun SpatialNativeCardDeck(cards: SpatialCards) {
    val artifacts = cards.stage.artifacts
    val deckState = cards.stage.deck.state
    val shapes = LocalCoastalShapes.current
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val deckHeight = SPATIAL_DECK_HEIGHT_DP.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        LazyParchmentCardDeck(
            modifier =
                Modifier
                    .widthIn(max = SPATIAL_DECK_MAX_WIDTH_DP.dp)
                    .fillMaxWidth()
                    .padding(horizontal = SPATIAL_DECK_PAD_H_DP.dp)
                    .height(deckHeight),
            state = deckState,
            onCardDismissed = { _, _, direction ->
                cards.stage.ui.lastAction = "dismiss:${direction.name.lowercase()}"
            },
            cardShape = shapes.card,
        ) {
            items(count = artifacts.size, key = { artifacts[it].id }) { index ->
                val artifact = artifacts[index]
                val isTopCard = index == deckState.topIndex
                Box(modifier = Modifier.fillMaxSize()) {
                    SpatialCardChrome.ArtifactCard(
                        artifact = artifact,
                        cards = cards,
                        showCaption = isTopCard,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (isTopCard) {
                        SpatialSwipeBadges(
                            progressX = { deckState.swipeProgressX },
                            progressY = { deckState.swipeProgressY },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SpatialFoundationStage(
    cards: SpatialCards,
    viewport: DpSize,
) {
    val stage = cards.stage
    val artifacts = stage.artifacts
    if (stage.ui.mode == SpatialGalleryMode.CARD_DECK) {
        val cardHeight = SPATIAL_DECK_CARD_H_DP.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            SpatialCardChrome.ArtifactCard(
                artifact = artifacts[stage.deck.state.topIndex],
                cards = cards,
                modifier =
                    Modifier
                        .widthIn(max = SPATIAL_DECK_MAX_WIDTH_DP.dp)
                        .fillMaxWidth()
                        .padding(horizontal = SPATIAL_DECK_PAD_H_DP.dp)
                        .height(cardHeight),
            )
        }
    } else {
        val dimensions = spatialDimensions(viewport, stage.ui.mode)
        LazyRow(
            modifier = Modifier.fillMaxSize(),
            contentPadding = dimensions.padding,
            horizontalArrangement = Arrangement.spacedBy(LocalCoastalTokens.current.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(items = artifacts.items, key = { it.id }) { artifact ->
                SpatialCardChrome.ArtifactCard(
                    artifact = artifact,
                    cards = cards,
                    modifier = Modifier.width(dimensions.width).height(dimensions.height),
                )
            }
        }
    }
}

private fun motionPolicyFor(mode: SpatialGalleryMode): ParchmentSpatialMotionPolicy =
    when (mode) {
        SpatialGalleryMode.CYLINDRICAL_WHEEL -> ParchmentMotionPresets.cylindricalWheel()
        SpatialGalleryMode.ACCORDION -> ParchmentMotionPresets.accordionFold()
        SpatialGalleryMode.HELIX_DEPTH -> ParchmentMotionPresets.helixDepthWheel()
        SpatialGalleryMode.CARD_CUBE -> ParchmentMotionPresets.cardCube()
        SpatialGalleryMode.BOOK_FLIP -> ParchmentMotionPresets.bookFlip()
        else -> ParchmentMotionPresets.coverFlow3D()
    }

@Composable
private fun PrefetchEffect(
    state: ParchmentState,
    artifacts: SpatialArtifactList,
    cardWidthPx: Int,
    cardHeightPx: Int,
) {
    val artworkCache = LocalCoastalArtworkCache.current
    DisposableEffect(state, artifacts, artworkCache, cardWidthPx, cardHeightPx) {
        if (artworkCache != null) {
            val observer =
                ParchmentWorkingRangeObserver { entered, _, _ ->
                    for (idx in entered) {
                        if (idx in artifacts.items.indices) {
                            val artifact = artifacts[idx]
                            artworkCache.prewarm(artifact.artworkRes, artifact.framing, cardWidthPx, cardHeightPx)
                        }
                    }
                }
            state.prefetchConfig = ParchmentPrefetchConfig(SPATIAL_PREFETCH_LOOKAHEAD, observer)
        }
        onDispose { state.prefetchConfig = ParchmentPrefetchConfig.Default }
    }
}
