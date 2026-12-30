// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.photos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.ParchmentGrid
import mobi.parchment.compose.ParchmentItemCallbacks
import mobi.parchment.compose.ParchmentJustifiedGrid
import mobi.parchment.compose.ParchmentMasonryGrid
import mobi.parchment.compose.ParchmentPatternGrid
import mobi.parchment.compose.lazy.LocalParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.rememberParchmentCarouselController
import mobi.parchment.compose.rememberParchmentGridController
import mobi.parchment.compose.rememberParchmentJustifiedGridController
import mobi.parchment.compose.rememberParchmentMasonryGridController
import mobi.parchment.compose.rememberParchmentPatternGridController
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.showcase.data.PhotoAlbumList
import mobi.parchment.showcase.data.ViewRowSpec
import mobi.parchment.showcase.data.ViewRowSpecList
import mobi.parchment.showcase.ui.kit.LocalCoastalArtworkCache
import mobi.parchment.showcase.ui.kit.PHOTO_CAROUSEL_CARD_DP
import mobi.parchment.showcase.ui.kit.PHOTO_CAROUSEL_HEIGHT_DP
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.viewhost.PhotoViewCarousel
import mobi.parchment.showcase.ui.viewhost.ShowcaseViewAdapter
import mobi.parchment.showcase.ui.viewhost.buildPhotoViewLayout
import mobi.parchment.showcase.ui.viewhost.photoBookHinge

@Composable
internal fun PhotoViewStage(
    stage: PhotoStageInput,
    onSelect: (Long) -> Unit,
) {
    val store = rememberShelfStateStore()
    val hinge = LocalParchmentHingeBounds.current
    val isBookHinge = hinge.isVerticalHinge && hinge.isSeparating && !hinge.isEmpty
    val gridController = rememberParchmentGridController(store)
    val patternController = rememberParchmentPatternGridController(store)
    val masonryController = rememberParchmentMasonryGridController(store)
    val justifiedController = rememberParchmentJustifiedGridController(store)
    val carouselController = rememberParchmentCarouselController(store)
    val callbacks = remember(onSelect) { ParchmentItemCallbacks(onItemClick = { _, id -> onSelect(id) }) }
    val justifiedPx = with(LocalDensity.current) { PHOTO_JUSTIFIED_ROW_DP.dp.roundToPx() }
    val artworkCache = LocalCoastalArtworkCache.current
    val layout = remember { buildPhotoViewLayout() }
    val selection = stage.interactions.selectionState
    val specs =
        remember(stage.photos, stage.selectedId, selection.selectedKeys) {
            buildViewSpecs(stage.photos, stage.selectedId, selection)
        }
    if (stage.mode == ParchmentMorphMode.CAROUSEL) {
        PhotoViewCarousel(
            PHOTO_VIEW_ID_BASE + PHOTO_CAROUSEL_ID_OFFSET,
            specs,
            carouselController,
            callbacks,
            stage.carousel,
        )
        return
    }
    val adapter = remember(artworkCache) { ShowcaseViewAdapter(rows = specs, artworkCache = artworkCache) }
    SideEffect {
        adapter.rows = specs
    }
    val fill = Modifier.fillMaxSize()
    val columns = stage.interactions.zoomState.columnCount
    when (stage.mode) {
        ParchmentMorphMode.MASONRY ->
            ParchmentMasonryGrid(PHOTO_VIEW_ID_BASE + 1L, adapter, columns, masonryController, fill, callbacks)
        ParchmentMorphMode.JUSTIFIED ->
            ParchmentJustifiedGrid(PHOTO_VIEW_ID_BASE + 2L, adapter, justifiedPx, justifiedController, fill, callbacks)
        else -> {
            if (isBookHinge) {
                SideEffect { gridController.foldHingeBounds = photoBookHinge(hinge) }
                val lanes = columns.coerceAtLeast(PHOTO_INITIAL_COLUMNS)
                ParchmentGrid(PHOTO_VIEW_ID_BASE, adapter, lanes, gridController, fill, callbacks)
            } else {
                ParchmentPatternGrid(PHOTO_VIEW_ID_BASE, adapter, layout, patternController, fill, callbacks)
            }
        }
    }
}

@Composable
internal fun PhotoFoundationStage(
    stage: PhotoStageInput,
    onSelect: (Long) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val photos = stage.photos
    val selectedId = stage.selectedId
    val selectionState = stage.interactions.selectionState
    val hinge = LocalParchmentHingeBounds.current
    val isBook = hinge.isVerticalHinge && hinge.isSeparating && !hinge.isEmpty
    val columns = if (isBook) PHOTO_INITIAL_COLUMNS else stage.interactions.zoomState.columnCount
    val hingeWidth = if (isBook) with(LocalDensity.current) { hinge.widthPx.toDp() } else 0.dp
    val gap = hingeWidth + tokens.spacing.sm
    val pad = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm)

    when (stage.mode) {
        ParchmentMorphMode.MASONRY ->
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = pad,
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalItemSpacing = tokens.spacing.sm,
            ) {
                items(items = photos.items, key = { it.id }, contentType = { PHOTO_CONTENT_TYPE }) { photo ->
                    val selected = photo.id == selectedId || selectionState.isSelected(photo.id)
                    PhotoCard(
                        photo = photo,
                        selected = selected,
                        modifier = Modifier.aspectRatio(photo.aspectRatio),
                        onSelect = onSelect,
                        focusRegistry = stage.focusRegistry,
                    )
                }
            }
        ParchmentMorphMode.CAROUSEL -> PhotoFoundationCarousel(stage, pad, onSelect)
        else ->
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = pad,
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            ) {
                items(items = photos.items, key = { it.id }, contentType = { PHOTO_CONTENT_TYPE }) { photo ->
                    val selected = photo.id == selectedId || selectionState.isSelected(photo.id)
                    PhotoCard(
                        photo = photo,
                        selected = selected,
                        modifier = Modifier.height(photoGridHeight()),
                        onSelect = onSelect,
                        focusRegistry = stage.focusRegistry,
                    )
                }
            }
    }
}

@Composable
private fun PhotoFoundationCarousel(
    stage: PhotoStageInput,
    contentPadding: PaddingValues,
    onSelect: (Long) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val photos = stage.photos
    val selectedId = stage.selectedId
    val selectionState = stage.interactions.selectionState

    if (stage.carousel.vertical) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            items(items = photos.items, key = { it.id }, contentType = { PHOTO_CONTENT_TYPE }) { photo ->
                val selected = photo.id == selectedId || selectionState.isSelected(photo.id)
                PhotoCard(
                    photo = photo,
                    selected = selected,
                    modifier = Modifier.fillMaxWidth().height(PHOTO_CAROUSEL_HEIGHT_DP.dp),
                    onSelect = onSelect,
                    focusRegistry = stage.focusRegistry,
                )
            }
        }
    } else {
        LazyRow(
            modifier = Modifier.fillMaxWidth().height(PHOTO_CAROUSEL_HEIGHT_DP.dp),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            items(items = photos.items, key = { it.id }, contentType = { PHOTO_CONTENT_TYPE }) { photo ->
                val cardMod = Modifier.width(PHOTO_CAROUSEL_CARD_DP.dp).height(PHOTO_CAROUSEL_HEIGHT_DP.dp)
                val selected = photo.id == selectedId || selectionState.isSelected(photo.id)
                PhotoCard(
                    photo = photo,
                    selected = selected,
                    modifier = cardMod,
                    onSelect = onSelect,
                    focusRegistry = stage.focusRegistry,
                )
            }
        }
    }
}

private fun buildViewSpecs(
    photos: PhotoAlbumList,
    selectedId: Long?,
    selection: ParchmentSelectionState,
): ViewRowSpecList =
    ViewRowSpecList(
        photos.items.map { photo ->
            val isSelected = photo.id == selectedId || selection.isSelected(photo.id)
            ViewRowSpec(
                id = photo.id,
                label = photo.title,
                aspectRatio = photo.aspectRatio,
                tint = photo.tint,
                selected = isSelected,
                subtitle = photo.note,
                artworkRes = photo.artworkRes,
                framing = photo.framing,
                fullBleedArtwork = true,
            )
        },
    )
