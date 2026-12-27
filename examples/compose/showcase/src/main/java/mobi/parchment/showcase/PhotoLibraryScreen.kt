// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.ParchmentItemCallbacks
import mobi.parchment.compose.ParchmentJustifiedGrid
import mobi.parchment.compose.ParchmentMasonryGrid
import mobi.parchment.compose.ParchmentPatternGrid
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentJustifiedGrid
import mobi.parchment.compose.lazy.LazyParchmentMasonryGrid
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.LocalParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentIndicatorColors
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentMorphContainer
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentMorphScope
import mobi.parchment.compose.lazy.ParchmentPageIndicator
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentPinchZoomState
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.parchmentDragRangeSelect
import mobi.parchment.compose.lazy.parchmentHapticDetents
import mobi.parchment.compose.lazy.parchmentPinchToZoom
import mobi.parchment.compose.lazy.rememberParchmentAutoPlayController
import mobi.parchment.compose.lazy.rememberParchmentBackReturnState
import mobi.parchment.compose.lazy.rememberParchmentPinchZoomState
import mobi.parchment.compose.lazy.rememberParchmentSelectionState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberParchmentCarouselController
import mobi.parchment.compose.rememberParchmentJustifiedGridController
import mobi.parchment.compose.rememberParchmentMasonryGridController
import mobi.parchment.compose.rememberParchmentPatternGridController
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.widget.adapterview.ItemAspectRatios

private const val PHOTO_PREPEND_ID_BASE: Long = 2900L
private const val PHOTO_MIN_COLUMNS: Int = 1
private const val PHOTO_INITIAL_COLUMNS: Int = 2
private const val PHOTO_THREE_COLUMNS: Int = 3
private const val PHOTO_MAX_COLUMNS: Int = 4
private const val PHOTO_CAROUSEL_ID_OFFSET: Long = 3L
private const val PHOTO_JUSTIFIED_ROW_DP: Int = 116
private const val PHOTO_GRID_CARD_HEIGHT_DP: Int = 112
private const val PHOTO_VIEW_ID_BASE: Long = 220L
private const val BACK_SCRUB_MID: Float = 0.5f
private const val LASSO_DEMO_COUNT: Int = 3

private val photoColumnTiers: IntArray =
    intArrayOf(PHOTO_MIN_COLUMNS, PHOTO_INITIAL_COLUMNS, PHOTO_THREE_COLUMNS, PHOTO_MAX_COLUMNS)

private val photoCarouselOptions: ParchmentCarouselOptions =
    ParchmentCarouselOptions(
        itemMaskParallaxFactor = PHOTO_CAROUSEL_PARALLAX,
        tapToFocus = true,
    )

private val photoIndicatorColors: ParchmentIndicatorColors =
    ParchmentIndicatorColors(
        activeColor = Color(COLOR_ACCENT),
        inactiveColor = Color(COLOR_BORDER),
    )

@Stable
private data class PhotoInteractionState(
    val zoomState: ParchmentPinchZoomState,
    val selectionState: ParchmentSelectionState,
)

@Stable
private data class PhotoStageInput(
    val mode: ParchmentMorphMode,
    val photos: List<PhotoEntry>,
    val selectedId: Long?,
    val carousel: PhotoCarouselConfig,
    val interactions: PhotoInteractionState,
)

@Stable
private class PhotoLibraryUiState(
    initialPhotos: List<PhotoEntry>,
) {
    var photos: List<PhotoEntry> by mutableStateOf(initialPhotos)
    var mode: ParchmentMorphMode by mutableStateOf(ParchmentMorphMode.GRID)
    var carousel: PhotoCarouselConfig by mutableStateOf(PhotoCarouselConfig())
    var selectedId: Long? by mutableStateOf(initialPhotos.firstOrNull()?.id)
    var detailOpen: Boolean by mutableStateOf(false)
    var prependCount: Int by mutableIntStateOf(0)

    fun prependNewPhoto() {
        prependCount++
        val ordinal = prependCount
        val added =
            PhotoEntry(
                id = PHOTO_PREPEND_ID_BASE + ordinal,
                title = "New #$ordinal",
                aspectRatio = aspectRatioForIndex(ordinal),
                tint = tintForIndex(ordinal),
            )
        photos = listOf(added) + photos
    }

    fun dropSelected(selectionState: ParchmentSelectionState) {
        val id = selectedId ?: return
        photos = photos.filterNot { it.id == id }
        selectionState.setSelected(id, false)
        selectedId = photos.firstOrNull()?.id
        detailOpen = false
    }

    fun openDetail(backState: ParchmentBackReturnState) {
        if (photos.any { it.id == selectedId }) {
            backState.reset()
            detailOpen = true
        }
    }

    fun finishBack(
        backState: ParchmentBackReturnState,
        commit: Boolean,
    ) {
        if (!detailOpen) return
        backState.updateProgress(BACK_SCRUB_MID)
        if (commit) {
            backState.commit()
            detailOpen = false
        } else {
            backState.cancel()
        }
    }
}

@Composable
internal fun PhotoLibraryScreen(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    onLoadStateChange: (FeedLoadState) -> Unit,
) {
    val uiState = remember { PhotoLibraryUiState(buildPhotoAlbum()) }
    val backState = rememberParchmentBackReturnState()
    val zoomState =
        rememberParchmentPinchZoomState(
            columnTiers = photoColumnTiers,
            initialColumns = PHOTO_INITIAL_COLUMNS,
        )
    val selectionState = rememberParchmentSelectionState()
    val interactions = PhotoInteractionState(zoomState, selectionState)
    val selected = uiState.photos.firstOrNull { it.id == uiState.selectedId }
    val carouselSuffix =
        if (uiState.mode == ParchmentMorphMode.CAROUSEL) {
            " preset=${uiState.carousel.preset.code} autoplay=${uiState.carousel.autoPlayEnabled}"
        } else {
            ""
        }
    val status =
        "g2:${engine.code} mode=${uiState.mode.name.lowercase()} count=${uiState.photos.size} " +
            "sel=${selected?.id ?: 0L} detail=${if (uiState.detailOpen) "open" else "closed"} " +
            "back=${backState.isCommitted}$carouselSuffix cols=${zoomState.columnCount} " +
            "selCount=${selectionState.selectedKeys.size}"
    val stage = PhotoStageInput(uiState.mode, uiState.photos, uiState.selectedId, uiState.carousel, interactions)
    val toolbarState = PhotoToolbarState(uiState.mode, uiState.carousel, selectionState.selectedKeys.isNotEmpty())

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp)) {
        ShowcaseStatusBar(status = status, tag = "g2:status")
        PhotoToolbar(
            state = toolbarState,
            onModeChange = { uiState.mode = it },
            onCarouselChange = { uiState.carousel = it },
            onAction = { action -> applyPhotoAction(uiState, backState, interactions, action) },
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            PhotoStageHost(engine, loadState, stage, { uiState.selectedId = it }) {
                uiState.photos = buildPhotoAlbum()
                uiState.selectedId = uiState.photos.firstOrNull()?.id
                selectionState.clear()
                onLoadStateChange(FeedLoadState.READY)
            }
            if (uiState.detailOpen && selected != null) {
                PhotoDetailOverlay(selected, backState) {
                    backState.commit()
                    uiState.detailOpen = false
                }
            }
        }
    }
}

private fun applyPhotoAction(
    uiState: PhotoLibraryUiState,
    backState: ParchmentBackReturnState,
    interactions: PhotoInteractionState,
    action: PhotoToolbarAction,
) {
    when (action) {
        PhotoToolbarAction.PREPEND -> uiState.prependNewPhoto()
        PhotoToolbarAction.DROP_SELECTED -> uiState.dropSelected(interactions.selectionState)
        PhotoToolbarAction.OPEN_DETAIL -> uiState.openDetail(backState)
        PhotoToolbarAction.BACK_CANCEL -> uiState.finishBack(backState, commit = false)
        PhotoToolbarAction.BACK_COMMIT -> uiState.finishBack(backState, commit = true)
        PhotoToolbarAction.ZOOM_IN -> if (interactions.zoomState.zoomIn()) uiState.detailOpen = false
        PhotoToolbarAction.ZOOM_OUT -> if (interactions.zoomState.zoomOut()) uiState.detailOpen = false
        PhotoToolbarAction.LASSO_DEMO -> applyLassoDemo(uiState.photos, interactions.selectionState)
    }
}

private fun applyLassoDemo(
    photos: List<PhotoEntry>,
    selectionState: ParchmentSelectionState,
) {
    if (selectionState.selectedKeys.size >= LASSO_DEMO_COUNT) {
        selectionState.clear()
    } else if (photos.isNotEmpty()) {
        val orderedKeys = LongArray(photos.size) { photos[it].id }
        val endIndex = (LASSO_DEMO_COUNT - 1).coerceAtMost(orderedKeys.lastIndex)
        selectionState.selectRange(orderedKeys, orderedKeys[0], orderedKeys[endIndex])
    }
}

@Composable
private fun PhotoStageHost(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    stage: PhotoStageInput,
    onSelect: (Long) -> Unit,
    onRestore: () -> Unit,
) {
    when {
        loadState == FeedLoadState.ERROR -> {
            ShowcaseErrorPanel(message = "Local album index unavailable.", onRetry = onRestore)
        }
        loadState == FeedLoadState.EMPTY || stage.photos.isEmpty() -> {
            ShowcaseEmptyPanel(message = "Photo album is empty.", onRestore = onRestore)
        }
        engine == ShowcaseEngine.PARCHMENT_NATIVE -> {
            PhotoNativeStage(stage, onSelect)
        }
        engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            PhotoViewStage(stage, onSelect)
        }
        else -> {
            PhotoFoundationStage(stage, onSelect)
        }
    }
}

@Composable
private fun PhotoNativeStage(
    stage: PhotoStageInput,
    onSelect: (Long) -> Unit,
) {
    val state = rememberParchmentState()
    val pattern = remember { buildPhotoPattern() }
    val photos = stage.photos
    val selectionState = stage.interactions.selectionState
    val orderedKeys = remember(photos) { photos.map { it.id } }
    val ratios = remember(photos) { ItemAspectRatios { pos -> photos[pos].aspectRatio } }
    val gap = SHOWCASE_GAP_SM_DP.dp
    val hingeBounds = LocalParchmentHingeBounds.current
    val isBookHinge = hingeBounds.isVerticalHinge && hingeBounds.isSeparating && !hingeBounds.isEmpty
    val lassoHapticMod =
        Modifier
            .fillMaxSize()
            .parchmentHapticDetents(state)
            .parchmentDragRangeSelect(
                state = state,
                selectionState = selectionState,
                orderedKeys = { orderedKeys },
            )

    ParchmentMorphContainer(mode = stage.mode, state = state, modifier = Modifier.fillMaxSize()) { activeMode ->
        when (activeMode) {
            ParchmentMorphMode.MASONRY ->
                PhotoNativeMasonry(state, stage, ratios, lassoHapticMod, onSelect)
            ParchmentMorphMode.JUSTIFIED ->
                LazyParchmentJustifiedGrid(
                    PHOTO_JUSTIFIED_ROW_DP.dp,
                    ratios,
                    lassoHapticMod,
                    state,
                    spacing = gap,
                ) {
                    items(count = photos.size, key = { photos[it].id }) { idx ->
                        val photo = photos[idx]
                        val selected = photo.id == stage.selectedId || selectionState.isSelected(photo.id)
                        val cardMod = Modifier.animateItem().animateMorphBounds()
                        PhotoCard(photo, selected, cardMod, onSelect)
                    }
                }
            ParchmentMorphMode.CAROUSEL -> PhotoNativeCarousel(state, stage, onSelect)
            else -> PhotoNativeGrid(state, stage, pattern, isBookHinge, lassoHapticMod, onSelect)
        }
    }
}

@Composable
private fun ParchmentMorphScope.PhotoNativeGrid(
    state: ParchmentState,
    stage: PhotoStageInput,
    pattern: ParchmentPattern,
    isBookHinge: Boolean,
    modifier: Modifier,
    onSelect: (Long) -> Unit,
) {
    val photos = stage.photos
    val selectionState = stage.interactions.selectionState
    val gap = SHOWCASE_GAP_SM_DP.dp
    if (isBookHinge) {
        val zoomState = stage.interactions.zoomState
        val bookColumns = zoomState.columnCount.coerceAtLeast(PHOTO_INITIAL_COLUMNS)
        LazyParchmentGrid(
            columns = ParchmentGridCells.Fixed(bookColumns),
            modifier = modifier.parchmentPinchToZoom(state, zoomState),
            state = state,
            verticalSpacing = gap,
            horizontalSpacing = gap,
        ) {
            items(count = photos.size, key = { photos[it].id }) { idx ->
                val photo = photos[idx]
                val selected = photo.id == stage.selectedId || selectionState.isSelected(photo.id)
                val cardMod =
                    Modifier
                        .height(PHOTO_GRID_CARD_HEIGHT_DP.dp)
                        .animateItem()
                        .animateMorphBounds()
                PhotoCard(photo, selected, cardMod, onSelect)
            }
        }
    } else {
        LazyParchmentPattern(pattern, modifier, state, spacing = gap) {
            items(count = photos.size, key = { photos[it].id }) { idx ->
                val photo = photos[idx]
                val selected = photo.id == stage.selectedId || selectionState.isSelected(photo.id)
                val cardMod = Modifier.animateItem().animateMorphBounds()
                PhotoCard(photo, selected, cardMod, onSelect)
            }
        }
    }
}

@Composable
private fun ParchmentMorphScope.PhotoNativeMasonry(
    state: ParchmentState,
    stage: PhotoStageInput,
    ratios: ItemAspectRatios,
    modifier: Modifier,
    onSelect: (Long) -> Unit,
) {
    val photos = stage.photos
    val selectionState = stage.interactions.selectionState
    val gap = SHOWCASE_GAP_SM_DP.dp
    LazyParchmentMasonryGrid(
        ParchmentGridCells.Fixed(stage.interactions.zoomState.columnCount),
        ratios,
        modifier.parchmentPinchToZoom(state, stage.interactions.zoomState),
        state,
        horizontalSpacing = gap,
        verticalSpacing = gap,
    ) {
        items(count = photos.size, key = { photos[it].id }) { idx ->
            val photo = photos[idx]
            val selected = photo.id == stage.selectedId || selectionState.isSelected(photo.id)
            val cardMod = Modifier.animateItem().animateMorphBounds()
            PhotoCard(photo, selected, cardMod, onSelect)
        }
    }
}

@Composable
private fun PhotoNativeCarousel(
    state: ParchmentState,
    stage: PhotoStageInput,
    onSelect: (Long) -> Unit,
) {
    val photos = stage.photos
    val selectionState = stage.interactions.selectionState
    val autoPlay = rememberParchmentAutoPlayController(state, enabled = stage.carousel.autoPlayEnabled)
    val indicatorStyle =
        if (stage.carousel.autoPlayEnabled) {
            ParchmentIndicatorStyle.SEGMENTED_BAR
        } else {
            ParchmentIndicatorStyle.SCROLLING_DOTS
        }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LazyParchmentCarousel(
            modifier = Modifier.fillMaxWidth().height(PHOTO_CAROUSEL_HEIGHT_DP.dp),
            preset = stage.carousel.preset.preset,
            preferredCardWidth = PHOTO_CAROUSEL_CARD_DP.dp,
            state = state,
            spacing = SHOWCASE_GAP_SM_DP.dp,
            cornerRadius = PHOTO_CORNER_DP.dp,
            focalSnap = true,
            options = photoCarouselOptions,
        ) {
            items(count = photos.size, key = { photos[it].id }) { idx ->
                val photo = photos[idx]
                val selected = photo.id == stage.selectedId || selectionState.isSelected(photo.id)
                PhotoCard(photo, selected, Modifier.fillMaxSize(), onSelect, captionOverlay = true)
            }
        }
        ParchmentPageIndicator(
            state = state,
            style = indicatorStyle,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = SHOWCASE_GAP_XS_DP.dp)
                    .semantics { testTag = "g2:carousel_indicator" },
            autoPlayProgress = { autoPlay.progress },
            colors = photoIndicatorColors,
        )
    }
}

@Composable
private fun PhotoViewStage(
    stage: PhotoStageInput,
    onSelect: (Long) -> Unit,
) {
    val store = rememberShelfStateStore()
    val patternController = rememberParchmentPatternGridController(store)
    val masonryController = rememberParchmentMasonryGridController(store)
    val justifiedController = rememberParchmentJustifiedGridController(store)
    val carouselController = rememberParchmentCarouselController(store)
    val callbacks = remember(onSelect) { ParchmentItemCallbacks(onItemClick = { _, id -> onSelect(id) }) }
    val justifiedPx = with(LocalDensity.current) { PHOTO_JUSTIFIED_ROW_DP.dp.roundToPx() }
    val layout = remember { buildPhotoViewLayout() }
    val selection = stage.interactions.selectionState
    val adapter =
        remember(stage.photos, stage.selectedId, selection.selectedKeys) {
            ShowcaseViewAdapter(
                stage.photos.map { photo ->
                    val isSelected = photo.id == stage.selectedId || selection.isSelected(photo.id)
                    ViewRowSpec(photo.id, photo.title, photo.aspectRatio, photo.tint, selected = isSelected)
                },
            )
        }
    val fill = Modifier.fillMaxSize()
    val columns = stage.interactions.zoomState.columnCount
    when (stage.mode) {
        ParchmentMorphMode.MASONRY ->
            ParchmentMasonryGrid(PHOTO_VIEW_ID_BASE + 1L, adapter, columns, masonryController, fill, callbacks)
        ParchmentMorphMode.JUSTIFIED ->
            ParchmentJustifiedGrid(PHOTO_VIEW_ID_BASE + 2L, adapter, justifiedPx, justifiedController, fill, callbacks)
        ParchmentMorphMode.CAROUSEL ->
            PhotoViewCarousel(
                PHOTO_VIEW_ID_BASE + PHOTO_CAROUSEL_ID_OFFSET,
                adapter,
                carouselController,
                callbacks,
                stage.photos.size,
                stage.carousel,
            )
        else ->
            ParchmentPatternGrid(PHOTO_VIEW_ID_BASE, adapter, layout, patternController, fill, callbacks)
    }
}

@Composable
private fun PhotoFoundationStage(
    stage: PhotoStageInput,
    onSelect: (Long) -> Unit,
) {
    val photos = stage.photos
    val selectedId = stage.selectedId
    val selectionState = stage.interactions.selectionState
    val columns = stage.interactions.zoomState.columnCount
    when (stage.mode) {
        ParchmentMorphMode.MASONRY -> {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
                verticalItemSpacing = SHOWCASE_GAP_SM_DP.dp,
            ) {
                items(items = photos, key = { it.id }) { photo ->
                    val selected = photo.id == selectedId || selectionState.isSelected(photo.id)
                    PhotoCard(photo, selected, Modifier.aspectRatio(photo.aspectRatio), onSelect)
                }
            }
        }
        ParchmentMorphMode.CAROUSEL -> {
            LazyRow(
                modifier = Modifier.fillMaxWidth().height(PHOTO_CAROUSEL_HEIGHT_DP.dp),
                horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
            ) {
                items(items = photos, key = { it.id }) { photo ->
                    val cardMod = Modifier.width(PHOTO_CAROUSEL_CARD_DP.dp).height(PHOTO_CAROUSEL_HEIGHT_DP.dp)
                    val selected = photo.id == selectedId || selectionState.isSelected(photo.id)
                    PhotoCard(photo, selected, cardMod, onSelect)
                }
            }
        }
        else -> {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
                verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
            ) {
                items(items = photos, key = { it.id }) { photo ->
                    val selected = photo.id == selectedId || selectionState.isSelected(photo.id)
                    PhotoCard(photo, selected, Modifier.height(PHOTO_GRID_CARD_HEIGHT_DP.dp), onSelect)
                }
            }
        }
    }
}
