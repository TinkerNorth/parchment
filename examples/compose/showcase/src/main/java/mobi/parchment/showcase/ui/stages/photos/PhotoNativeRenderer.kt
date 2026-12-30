// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.photos

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentJustifiedGrid
import mobi.parchment.compose.lazy.LazyParchmentMasonryGrid
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.LocalParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentIndicatorColors
import mobi.parchment.compose.lazy.ParchmentMorphContainer
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentMorphScope
import mobi.parchment.compose.lazy.ParchmentPageIndicator
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.parchmentDragRangeSelect
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.parchmentHapticDetents
import mobi.parchment.compose.lazy.parchmentPinchToZoom
import mobi.parchment.compose.lazy.rememberParchmentAutoPlayController
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.PhotoAlbumList
import mobi.parchment.showcase.ui.kit.LocalCoastalArtworkCache
import mobi.parchment.showcase.ui.kit.PHOTO_CAROUSEL_CARD_DP
import mobi.parchment.showcase.ui.kit.PHOTO_CAROUSEL_HEIGHT_DP
import mobi.parchment.showcase.ui.kit.PHOTO_CAROUSEL_PARALLAX
import mobi.parchment.showcase.ui.kit.PHOTO_CORNER_DP
import mobi.parchment.showcase.ui.kit.PhotoCarouselConfig
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.viewhost.buildPhotoPattern
import mobi.parchment.widget.adapterview.ItemAspectRatios

@Composable
internal fun PhotoNativeStage(
    stage: PhotoStageInput,
    onSelect: (Long) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val state = rememberParchmentState()
    val pattern = remember { buildPhotoPattern() }
    val photos = stage.photos
    val selectionState = stage.interactions.selectionState
    val orderedKeys = remember(photos) { photos.items.map { it.id } }
    val ratios = remember(photos) { ItemAspectRatios { pos -> photos[pos].aspectRatio } }
    val hingeBounds = LocalParchmentHingeBounds.current
    val isBookHinge = hingeBounds.isVerticalHinge && hingeBounds.isSeparating && !hingeBounds.isEmpty
    val stageMod =
        Modifier
            .fillMaxSize()
            .parchmentFrameRate(state)
            .parchmentHapticDetents(state)
            .parchmentDragRangeSelect(
                state = state,
                selectionState = selectionState,
                orderedKeys = { orderedKeys },
            )

    PhotoNativeParts.PrefetchEffect(state = state, photos = photos)

    ParchmentMorphContainer(mode = stage.mode, state = state, modifier = Modifier.fillMaxSize()) { activeMode ->
        when (activeMode) {
            ParchmentMorphMode.MASONRY ->
                PhotoNativeParts.run { Masonry(state, stage, ratios, stageMod, onSelect) }
            ParchmentMorphMode.JUSTIFIED ->
                LazyParchmentJustifiedGrid(
                    targetRowHeight = PHOTO_JUSTIFIED_ROW_DP.dp,
                    aspectRatios = ratios,
                    modifier = stageMod,
                    state = state,
                    contentPadding = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm),
                    spacing = tokens.spacing.sm,
                ) {
                    items(count = photos.size, key = { photos[it].id }, contentType = { PHOTO_CONTENT_TYPE }) { idx ->
                        val photo = photos[idx]
                        val selected = photo.id == stage.selectedId || selectionState.isSelected(photo.id)
                        PhotoCard(
                            photo = photo,
                            selected = selected,
                            modifier = Modifier.animateItem().animateMorphBounds(),
                            onSelect = onSelect,
                            focusRegistry = stage.focusRegistry,
                        )
                    }
                }
            ParchmentMorphMode.CAROUSEL -> PhotoNativeParts.Carousel(state, stage, onSelect)
            else -> PhotoNativeParts.run { PatternOrBookGrid(state, stage, pattern, isBookHinge, stageMod, onSelect) }
        }
    }
}

@Immutable
private object PhotoNativeParts {
    @Composable
    fun PrefetchEffect(
        state: ParchmentState,
        photos: PhotoAlbumList,
    ) {
        val artworkCache = LocalCoastalArtworkCache.current
        val density = LocalDensity.current

        LaunchedEffect(state, photos, artworkCache, density) {
            val extentPx = with(density) { PHOTO_PREWARM_EXTENT_DP.dp.roundToPx() }
            val observer =
                ParchmentWorkingRangeObserver { entered, _, _ ->
                    if (artworkCache != null) {
                        prewarmEnteredPhotos(artworkCache, photos, entered, extentPx)
                    }
                }
            state.prefetchConfig = ParchmentPrefetchConfig(PHOTO_PREFETCH_LOOKAHEAD, observer)
        }
    }

    private fun prewarmEnteredPhotos(
        cache: CoastalArtworkCache,
        photos: PhotoAlbumList,
        entered: IntArray,
        extentPx: Int,
    ) {
        for (index in entered) {
            if (index in photos.items.indices) {
                val photo = photos[index]
                cache.prewarm(photo.artworkRes, photo.framing, extentPx, extentPx)
            }
        }
    }

    @Composable
    fun ParchmentMorphScope.PatternOrBookGrid(
        state: ParchmentState,
        stage: PhotoStageInput,
        pattern: ParchmentPattern,
        isBookHinge: Boolean,
        modifier: Modifier,
        onSelect: (Long) -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val photos = stage.photos
        val selectionState = stage.interactions.selectionState
        val pad = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm)

        if (isBookHinge) {
            val zoomState = stage.interactions.zoomState
            val bookColumns = zoomState.columnCount.coerceAtLeast(PHOTO_INITIAL_COLUMNS)
            LazyParchmentGrid(
                columns = ParchmentGridCells.Fixed(bookColumns),
                modifier = modifier.parchmentPinchToZoom(state, zoomState),
                state = state,
                contentPadding = pad,
                verticalSpacing = tokens.spacing.sm,
                horizontalSpacing = tokens.spacing.sm,
            ) {
                items(count = photos.size, key = { photos[it].id }, contentType = { PHOTO_CONTENT_TYPE }) { idx ->
                    val photo = photos[idx]
                    val selected = photo.id == stage.selectedId || selectionState.isSelected(photo.id)
                    val cardMod = Modifier.height(photoGridHeight()).animateItem().animateMorphBounds()
                    PhotoCard(photo, selected, cardMod, onSelect, focusRegistry = stage.focusRegistry)
                }
            }
        } else {
            LazyParchmentPattern(pattern, modifier, state, contentPadding = pad, spacing = tokens.spacing.sm) {
                items(count = photos.size, key = { photos[it].id }, contentType = { PHOTO_CONTENT_TYPE }) { idx ->
                    val photo = photos[idx]
                    val selected = photo.id == stage.selectedId || selectionState.isSelected(photo.id)
                    PhotoCard(
                        photo = photo,
                        selected = selected,
                        modifier = Modifier.animateItem().animateMorphBounds(),
                        onSelect = onSelect,
                        focusRegistry = stage.focusRegistry,
                    )
                }
            }
        }
    }

    @Composable
    fun ParchmentMorphScope.Masonry(
        state: ParchmentState,
        stage: PhotoStageInput,
        ratios: ItemAspectRatios,
        modifier: Modifier,
        onSelect: (Long) -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val photos = stage.photos
        val selectionState = stage.interactions.selectionState
        val pad = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm)

        LazyParchmentMasonryGrid(
            columns = ParchmentGridCells.Fixed(stage.interactions.zoomState.columnCount),
            aspectRatios = ratios,
            modifier = modifier.parchmentPinchToZoom(state, stage.interactions.zoomState),
            state = state,
            contentPadding = pad,
            horizontalSpacing = tokens.spacing.sm,
            verticalSpacing = tokens.spacing.sm,
        ) {
            items(count = photos.size, key = { photos[it].id }, contentType = { PHOTO_CONTENT_TYPE }) { idx ->
                val photo = photos[idx]
                val selected = photo.id == stage.selectedId || selectionState.isSelected(photo.id)
                PhotoCard(
                    photo = photo,
                    selected = selected,
                    modifier = Modifier.animateItem().animateMorphBounds(),
                    onSelect = onSelect,
                    focusRegistry = stage.focusRegistry,
                )
            }
        }
    }

    @Composable
    fun Carousel(
        state: ParchmentState,
        stage: PhotoStageInput,
        onSelect: (Long) -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val photos = stage.photos
        val selectionState = stage.interactions.selectionState
        val autoPlay = rememberParchmentAutoPlayController(state, enabled = stage.carousel.autoPlayEnabled)
        val options = rememberCarouselOptions(stage.carousel)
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
                if (stage.carousel.vertical) {
                    Modifier.weight(1f).fillMaxWidth().parchmentFrameRate(state)
                } else {
                    Modifier.fillMaxWidth().height(PHOTO_CAROUSEL_HEIGHT_DP.dp).parchmentFrameRate(state)
                }
            LazyParchmentCarousel(
                modifier = carouselMod,
                preset = ParchmentCarouselPreset.valueOf(stage.carousel.preset.name),
                preferredCardWidth = PHOTO_CAROUSEL_CARD_DP.dp,
                state = state,
                spacing = tokens.spacing.sm,
                cornerRadius = PHOTO_CORNER_DP.dp,
                focalSnap = true,
                options = options,
            ) {
                items(count = photos.size, key = { photos[it].id }, contentType = { PHOTO_CONTENT_TYPE }) { idx ->
                    val photo = photos[idx]
                    val selected = photo.id == stage.selectedId || selectionState.isSelected(photo.id)
                    PhotoCard(
                        photo = photo,
                        selected = selected,
                        modifier = Modifier.fillMaxSize(),
                        onSelect = onSelect,
                        captionOverlay = true,
                        focusRegistry = stage.focusRegistry,
                    )
                }
            }
            ParchmentPageIndicator(
                state = state,
                style = stage.carousel.indicatorStyle,
                circular = stage.carousel.circular,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = tokens.spacing.xs)
                        .semantics { testTag = "g2:carousel_indicator" },
                autoPlayProgress = { autoPlay.progress },
                colors = indicatorColors,
            )
        }
    }

    @Composable
    private fun rememberCarouselOptions(config: PhotoCarouselConfig): ParchmentCarouselOptions =
        remember(config.vertical, config.circular) {
            ParchmentCarouselOptions(
                orientation = if (config.vertical) Orientation.Vertical else Orientation.Horizontal,
                circular = config.circular,
                itemMaskParallaxFactor = PHOTO_CAROUSEL_PARALLAX,
                tapToFocus = true,
                focusToFocus = true,
            )
        }
}
