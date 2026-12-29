// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.studio

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentPager
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentIndicatorColors
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentPageIndicator
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentSectionDecoration
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.parchmentImageParallax
import mobi.parchment.compose.lazy.rememberParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.CoastalPlateList
import mobi.parchment.showcase.domain.CustomStudioLayout
import mobi.parchment.showcase.domain.CustomStudioSnap
import mobi.parchment.showcase.ui.kit.LocalCoastalArtworkCache
import mobi.parchment.showcase.ui.kit.STUDIO_CAROUSEL_CARD_DP
import mobi.parchment.showcase.ui.kit.STUDIO_CAROUSEL_HEIGHT_DP
import mobi.parchment.showcase.ui.kit.STUDIO_LIST_CARD_HEIGHT_DP
import mobi.parchment.showcase.ui.kit.STUDIO_SHELF_CARD_HEIGHT_DP
import mobi.parchment.showcase.ui.kit.STUDIO_SHELF_CARD_WIDTH_DP
import mobi.parchment.showcase.ui.kit.StudioPresentation
import mobi.parchment.showcase.ui.kit.studioCardHeight
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.viewhost.studioSnapAlignment

private const val STUDIO_PREFETCH_LOOKAHEAD: Int = 4
private const val STUDIO_PREWARM_EXTENT_DP: Int = 220

@Immutable
private class StudioExtentProvider(
    private val extentPx: Int,
) : ParchmentItemExtentProvider {
    override fun getItemExtent(
        position: Int,
        vertical: Boolean,
    ): Int = extentPx

    override fun getItemExtentPrefix(
        count: Int,
        vertical: Boolean,
    ): Long = count.toLong() * extentPx.toLong()
}

@Composable
internal fun StudioNativeStage(
    config: StudioPresentation,
    plates: CoastalPlateList,
) {
    val activeState = rememberParchmentState()
    val snapAlignment = studioSnapAlignment(config.snap)
    val snapFling =
        if (snapAlignment != null) {
            rememberParchmentSnapFlingBehavior(activeState, snapAlignment)
        } else {
            ScrollableDefaults.flingBehavior()
        }

    StudioNativeParts.PrefetchEffect(state = activeState, plates = plates)

    when (config.layout) {
        CustomStudioLayout.LIST -> StudioNativeParts.ListOrShelf(activeState, config, plates, snapFling)
        CustomStudioLayout.GRID -> StudioNativeGridParts.Grid(activeState, config, plates, snapFling)
        CustomStudioLayout.MASONRY -> StudioNativeGridParts.Masonry(activeState, config, plates, snapFling)
        CustomStudioLayout.JUSTIFIED -> StudioNativeGridParts.Justified(activeState, config, plates, snapFling)
        CustomStudioLayout.PATTERN -> StudioNativeGridParts.Pattern(activeState, config, plates, snapFling)
        CustomStudioLayout.CAROUSEL -> StudioNativeParts.Carousel(activeState, config, plates)
        CustomStudioLayout.PAGER -> StudioNativeParts.Pager(activeState, config, plates)
    }
}

@Immutable
private object StudioNativeParts {
    @Composable
    fun PrefetchEffect(
        state: ParchmentState,
        plates: CoastalPlateList,
    ) {
        val artworkCache = LocalCoastalArtworkCache.current
        val density = LocalDensity.current

        DisposableEffect(state, plates, artworkCache, density) {
            val extentPx = with(density) { STUDIO_PREWARM_EXTENT_DP.dp.roundToPx() }
            val observer =
                ParchmentWorkingRangeObserver { entered, _, _ ->
                    if (artworkCache != null) {
                        prewarmEnteredPlates(artworkCache, plates, entered, extentPx)
                    }
                }
            state.prefetchConfig = ParchmentPrefetchConfig(STUDIO_PREFETCH_LOOKAHEAD, observer)
            onDispose { state.prefetchConfig = ParchmentPrefetchConfig.Default }
        }
    }

    @Composable
    fun ListOrShelf(
        state: ParchmentState,
        config: StudioPresentation,
        plates: CoastalPlateList,
        flingBehavior: FlingBehavior,
    ) {
        if (!config.horizontal) {
            VerticalList(state, config, plates, flingBehavior)
        } else {
            HorizontalShelf(state, config, plates, flingBehavior)
        }
    }

    @Composable
    private fun rememberDividerDecoration(
        showDividers: Boolean,
        horizontal: Boolean,
    ): ParchmentSectionDecoration? {
        val dividerColor = LocalCoastalTokens.current.colors.surfaces.outline
        val strokePx = with(LocalDensity.current) { STUDIO_DIVIDER_STROKE_DP.dp.toPx() }
        return remember(showDividers, horizontal, dividerColor, strokePx) {
            if (!showDividers) {
                null
            } else {
                ParchmentSectionDecoration(
                    divider = { offset, itemSize ->
                        if (horizontal) {
                            val x = (offset.x + itemSize.width).toFloat()
                            drawLine(
                                color = dividerColor,
                                start = Offset(x, offset.y.toFloat()),
                                end = Offset(x, (offset.y + itemSize.height).toFloat()),
                                strokeWidth = strokePx,
                            )
                        } else {
                            val y = (offset.y + itemSize.height).toFloat()
                            drawLine(
                                color = dividerColor,
                                start = Offset(offset.x.toFloat(), y),
                                end = Offset((offset.x + itemSize.width).toFloat(), y),
                                strokeWidth = strokePx,
                            )
                        }
                    },
                )
            }
        }
    }

    @Composable
    private fun VerticalList(
        state: ParchmentState,
        config: StudioPresentation,
        plates: CoastalPlateList,
        flingBehavior: FlingBehavior,
    ) {
        val tokens = LocalCoastalTokens.current
        val density = LocalDensity.current
        val pad = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm)
        val heightPx = with(density) { studioCardHeight(STUDIO_LIST_CARD_HEIGHT_DP).roundToPx().coerceAtLeast(1) }
        val provider = remember(heightPx) { StudioExtentProvider(heightPx) }
        val dividerDecoration = rememberDividerDecoration(config.showDividers, horizontal = false)

        LazyParchmentList(
            modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
            state = state,
            contentPadding = pad,
            reverseLayout = config.reverseLayout,
            spacing = config.spacing,
            extentProvider = provider,
            circular = config.circular,
            flingBehavior = flingBehavior,
        ) {
            if (dividerDecoration != null) sectionDecoration(dividerDecoration)
            items(
                count = plates.size,
                key = { plates[it].id },
                contentType = { STUDIO_PLATE_CONTENT_TYPE },
            ) { idx ->
                val parallaxMod = if (config.reducedMotion) Modifier else Modifier.parchmentImageParallax(state, idx)
                StudioPlateCard(
                    plate = plates[idx],
                    modifier = Modifier.fillMaxWidth().height(studioCardHeight(STUDIO_LIST_CARD_HEIGHT_DP)),
                    artworkModifier = parallaxMod,
                )
            }
        }
    }

    @Composable
    private fun HorizontalShelf(
        state: ParchmentState,
        config: StudioPresentation,
        plates: CoastalPlateList,
        flingBehavior: FlingBehavior,
    ) {
        val tokens = LocalCoastalTokens.current
        val density = LocalDensity.current
        val pad = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm)
        val widthPx = with(density) { STUDIO_SHELF_CARD_WIDTH_DP.dp.roundToPx().coerceAtLeast(1) }
        val provider = remember(widthPx) { StudioExtentProvider(widthPx) }
        val dividerDecoration = rememberDividerDecoration(config.showDividers, horizontal = true)

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            LazyParchmentShelf(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(studioCardHeight(STUDIO_SHELF_CARD_HEIGHT_DP))
                        .parchmentFrameRate(state),
                state = state,
                contentPadding = pad,
                reverseLayout = config.reverseLayout,
                spacing = config.spacing,
                extentProvider = provider,
                circular = config.circular,
                flingBehavior = flingBehavior,
            ) {
                if (dividerDecoration != null) sectionDecoration(dividerDecoration)
                items(
                    count = plates.size,
                    key = { plates[it].id },
                    contentType = { STUDIO_PLATE_CONTENT_TYPE },
                ) { idx ->
                    val cardMod =
                        Modifier
                            .width(STUDIO_SHELF_CARD_WIDTH_DP.dp)
                            .height(studioCardHeight(STUDIO_SHELF_CARD_HEIGHT_DP))
                    val parallaxMod =
                        if (config.reducedMotion) Modifier else Modifier.parchmentImageParallax(state, idx)
                    StudioPlateCard(plate = plates[idx], modifier = cardMod, artworkModifier = parallaxMod)
                }
            }
        }
    }

    @Composable
    fun Carousel(
        state: ParchmentState,
        config: StudioPresentation,
        plates: CoastalPlateList,
    ) {
        val tokens = LocalCoastalTokens.current
        val isVertical = !config.horizontal
        val parallax = config.carouselParallax
        val options =
            remember(isVertical, config.circular, parallax) {
                ParchmentCarouselOptions(
                    orientation = if (isVertical) Orientation.Vertical else Orientation.Horizontal,
                    circular = config.circular,
                    itemMaskParallaxFactor = parallax,
                    tapToFocus = true,
                    focusToFocus = true,
                )
            }
        val indicatorColors =
            remember(tokens.colors.ink.accent, tokens.colors.surfaces.outline) {
                ParchmentIndicatorColors(tokens.colors.ink.accent, tokens.colors.surfaces.outline)
            }
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val carouselMod =
                if (isVertical) {
                    Modifier.weight(1f).fillMaxWidth().parchmentFrameRate(state)
                } else {
                    val height = studioCardHeight(STUDIO_CAROUSEL_HEIGHT_DP)
                    Modifier.fillMaxWidth().height(height).parchmentFrameRate(state)
                }
            LazyParchmentCarousel(
                modifier = carouselMod,
                preset = ParchmentCarouselPreset.CENTERED_HERO,
                preferredCardWidth = STUDIO_CAROUSEL_CARD_DP.dp,
                state = state,
                spacing = config.spacing,
                cornerRadius = tokens.spacing.cardRadius,
                focalSnap = config.snap != CustomStudioSnap.NONE,
                options = options,
            ) {
                items(
                    count = plates.size,
                    key = { plates[it].id },
                    contentType = { STUDIO_PLATE_CONTENT_TYPE },
                ) { idx ->
                    StudioPlateCard(plate = plates[idx], modifier = Modifier.fillMaxSize(), fadeCaptionWithMask = true)
                }
            }
            ParchmentPageIndicator(
                state = state,
                style = ParchmentIndicatorStyle.SCROLLING_DOTS,
                circular = config.circular,
                modifier = Modifier.fillMaxWidth().padding(vertical = tokens.spacing.xs),
                colors = indicatorColors,
            )
        }
    }

    @Composable
    fun Pager(
        state: ParchmentState,
        config: StudioPresentation,
        plates: CoastalPlateList,
    ) {
        val tokens = LocalCoastalTokens.current
        val orientation =
            if (!config.horizontal) Orientation.Vertical else Orientation.Horizontal
        val indicatorColors =
            remember(tokens.colors.ink.accent, tokens.colors.surfaces.outline) {
                ParchmentIndicatorColors(tokens.colors.ink.accent, tokens.colors.surfaces.outline)
            }
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LazyParchmentPager(
                modifier = Modifier.weight(1f).fillMaxWidth().parchmentFrameRate(state),
                state = state,
                orientation = orientation,
                circular = config.circular,
                pageSpacing = config.spacing,
            ) {
                items(
                    count = plates.size,
                    key = { plates[it].id },
                    contentType = { STUDIO_PLATE_CONTENT_TYPE },
                ) { idx ->
                    StudioPlateCard(plate = plates[idx], modifier = Modifier.fillMaxSize())
                }
            }
            ParchmentPageIndicator(
                state = state,
                style = ParchmentIndicatorStyle.EXPANDING_PILL,
                circular = config.circular,
                modifier = Modifier.fillMaxWidth().padding(vertical = tokens.spacing.xs),
                colors = indicatorColors,
            )
        }
    }

    private fun prewarmEnteredPlates(
        cache: CoastalArtworkCache,
        plates: CoastalPlateList,
        entered: IntArray,
        extentPx: Int,
    ) {
        for (index in entered) {
            if (index in plates.items.indices) {
                val plate = plates[index]
                cache.prewarm(plate.artworkRes, plate.framing, extentPx, extentPx)
            }
        }
    }
}
