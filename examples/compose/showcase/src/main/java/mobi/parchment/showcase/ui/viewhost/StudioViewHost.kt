// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.CarouselStyle
import mobi.parchment.compose.ParchmentCarousel
import mobi.parchment.compose.ParchmentGrid
import mobi.parchment.compose.ParchmentJustifiedGrid
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.ParchmentMasonryGrid
import mobi.parchment.compose.ParchmentPatternGrid
import mobi.parchment.compose.ParchmentShelf
import mobi.parchment.compose.rememberParchmentGridController
import mobi.parchment.compose.rememberParchmentListController
import mobi.parchment.compose.rememberParchmentPatternGridController
import mobi.parchment.compose.rememberParchmentShelfController
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.CoastalDatasetStyle
import mobi.parchment.showcase.data.CoastalPlateList
import mobi.parchment.showcase.data.ViewRowSpec
import mobi.parchment.showcase.data.ViewRowSpecList
import mobi.parchment.showcase.domain.CustomStudioLayout
import mobi.parchment.showcase.domain.CustomStudioSnap
import mobi.parchment.showcase.ui.kit.LocalCoastalArtworkCache
import mobi.parchment.showcase.ui.kit.STUDIO_CAROUSEL_CARD_DP
import mobi.parchment.showcase.ui.kit.STUDIO_CAROUSEL_HEIGHT_DP
import mobi.parchment.showcase.ui.kit.STUDIO_GRID_CARD_HEIGHT_DP
import mobi.parchment.showcase.ui.kit.STUDIO_JUSTIFIED_ROW_DP
import mobi.parchment.showcase.ui.kit.STUDIO_LIST_CARD_HEIGHT_DP
import mobi.parchment.showcase.ui.kit.STUDIO_SHELF_CARD_HEIGHT_DP
import mobi.parchment.showcase.ui.kit.STUDIO_SHELF_CARD_WIDTH_DP
import mobi.parchment.showcase.ui.kit.StudioPresentation
import mobi.parchment.showcase.ui.kit.studioCardHeight
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.SnapAlignment

private const val STUDIO_VIEW_LIST_ID: Long = 701L
private const val STUDIO_VIEW_SHELF_ID: Long = 702L
private const val STUDIO_VIEW_GRID_ID: Long = 703L
private const val STUDIO_VIEW_PATTERN_ID: Long = 704L
private const val STUDIO_VIEW_MASONRY_ID: Long = 706L
private const val STUDIO_VIEW_JUSTIFIED_ID: Long = 707L
private const val STUDIO_VIEW_CAROUSEL_ID = 705L
private const val STUDIO_VIEW_PAGER_ID = 708L

@Composable
internal fun StudioViewStage(
    config: StudioPresentation,
    plates: CoastalPlateList,
) {
    val density = LocalDensity.current
    val adapter = rememberStudioAdapter(config, plates)
    val horizontal = config.horizontal
    val modifier = Modifier.fillMaxSize()
    val snap = studioSnapAlignment(config.snap)
    when (config.layout) {
        CustomStudioLayout.LIST ->
            if (horizontal) {
                val controller = rememberParchmentShelfController()
                LaunchedEffect(controller, snap) { controller.snapAlignment = snap }
                Box(modifier, contentAlignment = Alignment.Center) {
                    ParchmentShelf(
                        STUDIO_VIEW_SHELF_ID,
                        adapter,
                        controller,
                        Modifier.fillMaxWidth().height(studioCardHeight(STUDIO_SHELF_CARD_HEIGHT_DP)),
                    )
                }
            } else {
                val controller = rememberParchmentListController()
                LaunchedEffect(controller, snap) { controller.snapAlignment = snap }
                ParchmentList(STUDIO_VIEW_LIST_ID, adapter, controller, modifier)
            }
        CustomStudioLayout.GRID -> {
            val controller = rememberParchmentGridController()
            LaunchedEffect(controller, snap) { controller.snapAlignment = snap }
            ParchmentGrid(STUDIO_VIEW_GRID_ID, adapter, config.columns, controller, modifier)
        }
        CustomStudioLayout.MASONRY ->
            ParchmentMasonryGrid(STUDIO_VIEW_MASONRY_ID, adapter, config.columns, rememberShelfStateStore(), modifier)
        CustomStudioLayout.JUSTIFIED -> {
            val row = with(density) { studioCardHeight(STUDIO_JUSTIFIED_ROW_DP).roundToPx().coerceAtLeast(1) }
            ParchmentJustifiedGrid(STUDIO_VIEW_JUSTIFIED_ID, adapter, row, rememberShelfStateStore(), modifier)
        }
        CustomStudioLayout.PATTERN -> {
            val controller = rememberParchmentPatternGridController()
            LaunchedEffect(controller, snap) { controller.snapAlignment = snap }
            val pattern = remember { buildPhotoViewLayout() }
            ParchmentPatternGrid(STUDIO_VIEW_PATTERN_ID, adapter, pattern, controller, modifier)
        }
        CustomStudioLayout.CAROUSEL, CustomStudioLayout.PAGER -> {
            val pager = config.layout == CustomStudioLayout.PAGER
            val id = if (pager) STUDIO_VIEW_PAGER_ID else STUDIO_VIEW_CAROUSEL_ID
            val spacing = LocalCoastalTokens.current.spacing
            val size =
                if (horizontal && !pager) {
                    Modifier.fillMaxWidth().height(studioCardHeight(STUDIO_CAROUSEL_HEIGHT_DP))
                } else {
                    modifier
                }
            val style = studioCarouselStyle(config, spacing.cardRadius, density)
            ParchmentCarousel(id, adapter, style, rememberShelfStateStore(), size.padding(horizontal = spacing.lg))
        }
    }
}

internal fun studioCarouselStyle(
    config: StudioPresentation,
    cornerRadius: Dp,
    density: androidx.compose.ui.unit.Density,
): CarouselStyle {
    val pager = config.layout == CustomStudioLayout.PAGER
    return CarouselStyle(
        preset = if (pager) MaskedCarouselView.Preset.FULL_SCREEN else MaskedCarouselView.Preset.CENTERED_HERO,
        preferredCardWidthPx = with(density) { STUDIO_CAROUSEL_CARD_DP.dp.roundToPx().coerceAtLeast(1) },
        cornerRadiusPx = with(density) { cornerRadius.toPx() },
        isVertical = !config.horizontal,
        isCircular = config.circular,
        itemMaskParallaxFactor = config.carouselParallax,
        tapToFocus = true,
        focalSnap = pager || config.snap != CustomStudioSnap.NONE,
    )
}

private fun buildViewAdapter(
    plates: CoastalPlateList,
    artworkCache: CoastalArtworkCache?,
    fixedWidthPx: Int,
    fixedHeightPx: Int,
    insetDp: Int,
): ShowcaseViewAdapter {
    val specs =
        ViewRowSpecList(
            plates.items.mapIndexed { idx, plate ->
                ViewRowSpec(
                    id = plate.id,
                    label = plate.title,
                    aspectRatio = plate.aspectRatio,
                    tint = CoastalDatasetStyle.tintForIndex(idx),
                    subtitle = plate.note,
                    artworkRes = plate.artworkRes,
                    framing = plate.framing,
                    fullBleedArtwork = true,
                )
            },
        )
    return ShowcaseViewAdapter(
        rows = specs,
        artworkCache = artworkCache,
        layout =
            ViewRowLayout(
                fixedWidthPx = fixedWidthPx,
                fixedHeightPx = fixedHeightPx,
                horizontalInsetDp = insetDp,
                verticalInsetDp = insetDp,
            ),
    )
}

internal fun studioSnapAlignment(snap: CustomStudioSnap): SnapAlignment? =
    when (snap) {
        CustomStudioSnap.START -> SnapAlignment.START
        CustomStudioSnap.CENTER -> SnapAlignment.CENTER
        CustomStudioSnap.END -> SnapAlignment.END
        CustomStudioSnap.NONE -> null
    }

@Composable
private fun rememberStudioAdapter(
    config: StudioPresentation,
    plates: CoastalPlateList,
): ShowcaseViewAdapter {
    val density = LocalDensity.current
    val artworkCache = LocalCoastalArtworkCache.current
    val horizontal = config.horizontal
    val list = config.layout == CustomStudioLayout.LIST
    val width = if (list && horizontal) STUDIO_SHELF_CARD_WIDTH_DP.dp else 0.dp
    val height =
        when {
            list && horizontal -> studioCardHeight(STUDIO_SHELF_CARD_HEIGHT_DP)
            list -> studioCardHeight(STUDIO_LIST_CARD_HEIGHT_DP)
            config.layout == CustomStudioLayout.GRID -> studioCardHeight(STUDIO_GRID_CARD_HEIGHT_DP)
            else -> 0.dp
        }
    val widthPx = with(density) { width.roundToPx() }
    val heightPx = with(density) { height.roundToPx() }
    val inset = config.insetDp
    return remember(plates, artworkCache, widthPx, heightPx, inset) {
        buildViewAdapter(plates, artworkCache, widthPx, heightPx, inset)
    }
}
