// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.os.Bundle
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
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
import mobi.parchment.compose.lazy.ParchmentPinchColumnTiers
import mobi.parchment.compose.lazy.ParchmentPinchZoomState
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.parchmentDragRangeSelect
import mobi.parchment.compose.lazy.parchmentFrameRate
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
private const val PHOTO_JUSTIFIED_ROW_DP: Int = 132
private const val PHOTO_GRID_CARD_HEIGHT_DP: Int = 136
private const val PHOTO_VIEW_ID_BASE: Long = 220L
private const val PHOTO_PREFETCH_LOOKAHEAD: Int = 4
private const val PHOTO_PREWARM_EXTENT_DP: Int = 180
private const val BACK_SCRUB_MID: Float = 0.5f
private const val LASSO_DEMO_COUNT: Int = 3
private const val PHOTO_CONTENT_TYPE: String = "coastal_photo"
private const val KEY_PHOTO_MODE: String = "photo_mode"
private const val KEY_PHOTO_PRESET: String = "photo_preset"
private const val KEY_PHOTO_AUTOPLAY: String = "photo_autoplay"
private const val KEY_PHOTO_VERTICAL: String = "photo_vertical"
private const val KEY_PHOTO_CIRCULAR: String = "photo_circular"
private const val KEY_PHOTO_INDICATOR: String = "photo_indicator"
private const val KEY_PHOTO_SELECTED_ID: String = "photo_selected_id"
private const val KEY_PHOTO_DETAIL_OPEN: String = "photo_detail_open"
private const val KEY_PHOTO_PREPEND_COUNT: String = "photo_prepend_count"
private const val KEY_PHOTO_IDS: String = "photo_ids"
private const val PHOTO_FOCUS_RETRY_FRAMES: Int = 24
private const val NO_PHOTO_SELECTED_ID: Long = Long.MIN_VALUE

private val photoColumnTiers =
    ParchmentPinchColumnTiers(PHOTO_MIN_COLUMNS, PHOTO_INITIAL_COLUMNS, PHOTO_THREE_COLUMNS, PHOTO_MAX_COLUMNS)

@Stable
private data class PhotoInteractionState(
    val zoomState: ParchmentPinchZoomState,
    val selectionState: ParchmentSelectionState,
)

@Stable
private data class PhotoStageInput(
    val mode: ParchmentMorphMode,
    val photos: PhotoAlbumList,
    val selectedId: Long?,
    val carousel: PhotoCarouselConfig,
    val interactions: PhotoInteractionState,
    val focusRegistry: PhotoFocusRegistry,
)

@Stable
private class PhotoLibraryUiState(
    initialPhotos: PhotoAlbumList,
    initialMode: ParchmentMorphMode = ParchmentMorphMode.GRID,
    initialCarousel: PhotoCarouselConfig = PhotoCarouselConfig(),
) {
    var photos: PhotoAlbumList by mutableStateOf(initialPhotos)
    var mode: ParchmentMorphMode by mutableStateOf(initialMode)
    var carousel: PhotoCarouselConfig by mutableStateOf(initialCarousel)
    var selectedId: Long? by mutableStateOf(initialPhotos.items.firstOrNull()?.id)
    var detailOpen: Boolean by mutableStateOf(false)
    var prependCount: Int by mutableIntStateOf(0)

    fun saveToBundle(): Bundle =
        Bundle().apply {
            putString(KEY_PHOTO_MODE, mode.name)
            putString(KEY_PHOTO_PRESET, carousel.preset.code)
            putBoolean(KEY_PHOTO_AUTOPLAY, carousel.autoPlayEnabled)
            putBoolean(KEY_PHOTO_VERTICAL, carousel.vertical)
            putBoolean(KEY_PHOTO_CIRCULAR, carousel.circular)
            putString(KEY_PHOTO_INDICATOR, carousel.indicatorStyle.name)
            putLong(KEY_PHOTO_SELECTED_ID, selectedId ?: NO_PHOTO_SELECTED_ID)
            putBoolean(KEY_PHOTO_DETAIL_OPEN, detailOpen)
            putInt(KEY_PHOTO_PREPEND_COUNT, prependCount)
            putLongArray(KEY_PHOTO_IDS, photos.items.map { it.id }.toLongArray())
        }

    fun restoreFromBundle(
        bundle: Bundle,
        basePhotos: PhotoAlbumList,
    ) {
        mode = parsePhotoMorphMode(bundle.getString(KEY_PHOTO_MODE))
        val savedIndicator =
            ParchmentIndicatorStyle.entries.firstOrNull { it.name == bundle.getString(KEY_PHOTO_INDICATOR) }
                ?: ParchmentIndicatorStyle.SCROLLING_DOTS
        carousel =
            PhotoCarouselConfig(
                preset = PhotoCarouselPreset.fromCode(bundle.getString(KEY_PHOTO_PRESET)),
                autoPlayEnabled = bundle.getBoolean(KEY_PHOTO_AUTOPLAY, false),
                vertical = bundle.getBoolean(KEY_PHOTO_VERTICAL, false),
                circular = bundle.getBoolean(KEY_PHOTO_CIRCULAR, false),
                indicatorStyle = savedIndicator,
            )
        prependCount = bundle.getInt(KEY_PHOTO_PREPEND_COUNT, 0).coerceAtLeast(0)
        val savedIds = bundle.getLongArray(KEY_PHOTO_IDS)
        if (savedIds != null) {
            val baseById = basePhotos.items.associateBy { it.id }
            val restored =
                savedIds.toList().mapNotNull { id ->
                    baseById[id]
                        ?: if (id > PHOTO_PREPEND_ID_BASE) {
                            PhotoNativeParts.buildPrependedPhoto((id - PHOTO_PREPEND_ID_BASE).toInt())
                        } else {
                            null
                        }
                }
            photos = PhotoAlbumList(restored)
        }
        val rawSelected = bundle.getLong(KEY_PHOTO_SELECTED_ID, NO_PHOTO_SELECTED_ID)
        selectedId =
            if (rawSelected == NO_PHOTO_SELECTED_ID) {
                null
            } else {
                photos.items.firstOrNull { it.id == rawSelected }?.id ?: photos.items.firstOrNull()?.id
            }
        detailOpen = bundle.getBoolean(KEY_PHOTO_DETAIL_OPEN, false) && selectedId != null
    }

    fun formatStatus(
        engine: ShowcaseEngine,
        backState: ParchmentBackReturnState,
        zoomState: ParchmentPinchZoomState,
        selectionState: ParchmentSelectionState,
    ): String {
        val selected = photos.items.firstOrNull { it.id == selectedId }
        val carouselSuffix =
            if (mode == ParchmentMorphMode.CAROUSEL) {
                " preset=${carousel.preset.code} autoplay=${carousel.autoPlayEnabled} " +
                    "vertical=${carousel.vertical} circular=${carousel.circular}"
            } else {
                ""
            }
        return "g2:${engine.code} mode=${mode.name.lowercase()} count=${photos.size} " +
            "sel=${selected?.id ?: 0L} detail=${if (detailOpen) "open" else "closed"} " +
            "back=${backState.isCommitted}$carouselSuffix cols=${zoomState.columnCount} " +
            "selCount=${selectionState.selectedKeys.size}"
    }

    fun prependNewPhoto() {
        prependCount++
        photos = PhotoAlbumList(listOf(PhotoNativeParts.buildPrependedPhoto(prependCount)) + photos.items)
    }

    fun dropSelected(selectionState: ParchmentSelectionState) {
        val id = selectedId ?: return
        photos = PhotoAlbumList(photos.items.filterNot { it.id == id })
        selectionState.setSelected(id, false)
        selectedId = photos.items.firstOrNull()?.id
        detailOpen = false
    }

    fun resetAlbum(selectionState: ParchmentSelectionState) {
        photos = buildPhotoAlbum()
        selectedId = photos.items.firstOrNull()?.id
        selectionState.clear()
    }

    fun controlsState(lassoActive: Boolean): PhotoControlsState =
        PhotoControlsState(
            mode = mode,
            carousel = carousel,
            lassoActive = lassoActive,
            detailOpen = detailOpen,
        )

    fun openDetail(backState: ParchmentBackReturnState) {
        if (photos.items.any { it.id == selectedId }) {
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

@Stable
private class PhotoDetailBackInterceptor(
    private val uiState: PhotoLibraryUiState,
    private val backState: ParchmentBackReturnState,
) : ShowcaseBackInterceptor {
    override val isActive: Boolean
        get() = uiState.detailOpen

    override fun onBackStarted() {
        backState.start()
    }

    override fun onBackProgressed(progress: Float) {
        backState.updateProgress(progress)
    }

    override fun onBackCancelled() {
        backState.cancel()
    }

    override fun onBackPressed(): Boolean {
        if (!uiState.detailOpen) return false
        backState.commit()
        uiState.detailOpen = false
        return true
    }
}

@Composable
internal fun PhotoLibraryScreen(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
    backRegistry: ShowcasePredictiveBackRegistry,
    launchConfig: ShowcaseLaunchConfig = ShowcaseLaunchConfig(),
) {
    val basePhotos = remember { buildPhotoAlbum() }
    val initialCarousel = remember(launchConfig) { PhotoNativeParts.carouselFromLaunch(launchConfig) }
    val uiState =
        rememberSaveable(basePhotos, saver = PhotoNativeParts.uiStateSaver(basePhotos)) {
            PhotoLibraryUiState(basePhotos, launchConfig.photoMode, initialCarousel)
        }
    val backState = rememberParchmentBackReturnState()
    val zoomState = rememberParchmentPinchZoomState(photoColumnTiers, initialColumns = PHOTO_INITIAL_COLUMNS)
    val selectionState = rememberParchmentSelectionState()
    val interactions = remember(zoomState, selectionState) { PhotoInteractionState(zoomState, selectionState) }
    val focusRegistry = remember { PhotoFocusRegistry() }
    val backInterceptor = remember(uiState, backState) { PhotoDetailBackInterceptor(uiState, backState) }
    val tvConfig = LocalShowcaseTvConfig.current

    DisposableEffect(backRegistry, backInterceptor) {
        backRegistry.register(backInterceptor)
        onDispose { backRegistry.unregister(backInterceptor) }
    }
    PhotoStageKeyOps.DetailFocusRestoreEffect(uiState.detailOpen, uiState.selectedId, focusRegistry)

    val selected = uiState.photos.items.firstOrNull { it.id == uiState.selectedId }
    val statusProvider: () -> String = { uiState.formatStatus(chrome.engine, backState, zoomState, selectionState) }
    val onActivatePhoto: (Long) -> Unit = { photoId ->
        uiState.selectedId = photoId
        if (tvConfig.isTv) uiState.openDetail(backState)
    }
    Box(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize().tvFocusBlocked(uiState.detailOpen)) {
            PhotoLibraryScaffold(
                chrome = chrome,
                callbacks = callbacks,
                uiState = uiState,
                backState = backState,
                interactions = interactions,
                focusRegistry = focusRegistry,
                statusProvider = statusProvider,
                onActivatePhoto = onActivatePhoto,
            )
        }
        if (uiState.detailOpen && selected != null) {
            PhotoDetailOverlay(
                photo = selected,
                backState = backState,
                showStatus = chrome.controlsOpen,
                statusProvider = statusProvider,
                onBackCancel = { uiState.finishBack(backState, commit = false) },
                onBackCommit = { uiState.finishBack(backState, commit = true) },
                onClose = { uiState.finishBack(backState, commit = true) },
            )
        }
    }
}

@Composable
private fun PhotoLibraryScaffold(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
    uiState: PhotoLibraryUiState,
    backState: ParchmentBackReturnState,
    interactions: PhotoInteractionState,
    focusRegistry: PhotoFocusRegistry,
    statusProvider: () -> String,
    onActivatePhoto: (Long) -> Unit,
) {
    ShowcaseStageScaffold(
        chrome = chrome,
        callbacks = callbacks,
        statusTag = "g2:status",
        statusProvider = statusProvider,
        controlsContent = {
            PhotoControlsSection(
                state = uiState.controlsState(interactions.selectionState.selectedKeys.isNotEmpty()),
                onCarouselChange = { uiState.carousel = it },
                onAction = { action -> applyPhotoAction(uiState, backState, interactions, action) },
            )
        },
    ) {
        PhotoStageSurface(chrome, uiState, interactions, focusRegistry, onActivatePhoto) {
            uiState.resetAlbum(interactions.selectionState)
            callbacks.onSelectLoadState(FeedLoadState.READY)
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
    photos: PhotoAlbumList,
    selectionState: ParchmentSelectionState,
) {
    if (selectionState.selectedKeys.size >= LASSO_DEMO_COUNT) {
        selectionState.clear()
    } else if (!photos.isEmpty()) {
        val orderedKeys = LongArray(photos.size) { photos[it].id }
        val endIndex = (LASSO_DEMO_COUNT - 1).coerceAtMost(orderedKeys.lastIndex)
        selectionState.selectRange(orderedKeys, orderedKeys[0], orderedKeys[endIndex])
    }
}

@Composable
private fun PhotoStageSurface(
    chrome: ShowcaseStageChromeState,
    uiState: PhotoLibraryUiState,
    interactions: PhotoInteractionState,
    focusRegistry: PhotoFocusRegistry,
    onActivatePhoto: (Long) -> Unit,
    onRestoreReady: () -> Unit,
) {
    val tvConfig = LocalShowcaseTvConfig.current
    val focusHost = LocalShowcaseTvFocusHost.current
    var stageHasFocus by remember { mutableStateOf(false) }
    var modeFocusEpoch by remember { mutableIntStateOf(0) }
    val stage =
        PhotoStageInput(
            uiState.mode,
            uiState.photos,
            uiState.selectedId,
            uiState.carousel,
            interactions,
            focusRegistry,
        )

    DisposableEffect(focusHost) {
        focusHost.stagePrimaryAttached = true
        onDispose { focusHost.stagePrimaryAttached = false }
    }
    val firstPhoto = uiState.photos.items.firstOrNull()
    val initialPhotoId = uiState.selectedId ?: firstPhoto?.id
    PhotoStageKeyOps.StageContentFocusEffect(
        chrome = chrome,
        detailOpen = uiState.detailOpen,
        focusEpoch = modeFocusEpoch,
        targetPhotoId = initialPhotoId,
        focusRegistry = focusRegistry,
        stageHasFocus = { stageHasFocus },
    )

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .showcasePreviewKeyDownHandler { key ->
                    PhotoStageKeyOps.handleStageKey(key, uiState) {
                        if (tvConfig.isTv || stageHasFocus) modeFocusEpoch++
                    }
                },
    ) {
        if (!chrome.stageOnly) PhotoModeSelectorBar(activeMode = uiState.mode, onModeChange = { uiState.mode = it })
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .focusRequester(focusHost.stagePrimaryRequester)
                    .focusGroup()
                    .onFocusChanged { stageHasFocus = it.hasFocus },
        ) {
            PhotoStageHost(chrome.engine, chrome.loadState, stage, onActivatePhoto, onRestoreReady)
        }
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
            CoastalErrorState(message = "Local coastal album index unavailable.", onRetry = onRestore)
        }
        loadState == FeedLoadState.EMPTY || stage.photos.isEmpty() -> {
            CoastalEmptyState(message = "Coastal photo album is empty.", onRestore = onRestore)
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
    val artworkCache = LocalCoastalArtworkCache.current
    val layout = remember { buildPhotoViewLayout() }
    val selection = stage.interactions.selectionState
    val specs =
        remember(stage.photos, stage.selectedId, selection.selectedKeys) {
            PhotoNativeParts.buildViewSpecs(stage.photos, stage.selectedId, selection)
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
    val tokens = LocalCoastalTokens.current
    val photos = stage.photos
    val selectedId = stage.selectedId
    val selectionState = stage.interactions.selectionState
    val columns = stage.interactions.zoomState.columnCount
    val pad = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm)

    when (stage.mode) {
        ParchmentMorphMode.MASONRY ->
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = pad,
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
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
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            ) {
                items(items = photos.items, key = { it.id }, contentType = { PHOTO_CONTENT_TYPE }) { photo ->
                    val selected = photo.id == selectedId || selectionState.isSelected(photo.id)
                    PhotoCard(
                        photo = photo,
                        selected = selected,
                        modifier = Modifier.height(PHOTO_GRID_CARD_HEIGHT_DP.dp),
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

@Immutable
private object PhotoStageKeyOps {
    @Suppress("LongParameterList")
    @Composable
    fun StageContentFocusEffect(
        chrome: ShowcaseStageChromeState,
        detailOpen: Boolean,
        focusEpoch: Int,
        targetPhotoId: Long?,
        focusRegistry: PhotoFocusRegistry,
        stageHasFocus: () -> Boolean,
    ) {
        val isTv = LocalShowcaseTvConfig.current.isTv
        val focusHost = LocalShowcaseTvFocusHost.current
        LaunchedEffect(isTv, chrome.engine, focusEpoch) {
            if (!isTv || chrome.controlsOpen || detailOpen) return@LaunchedEffect
            var acquired = false
            repeat(PHOTO_FOCUS_RETRY_FRAMES) {
                withFrameNanos { }
                if (focusRegistry.tryRequestFocus(targetPhotoId)) {
                    acquired = true
                    withFrameNanos { }
                    if (stageHasFocus() || focusRegistry.tryRequestFocus(targetPhotoId)) return@LaunchedEffect
                }
            }
            if (!acquired && !focusHost.requestStageContentFocus()) return@LaunchedEffect
        }
    }

    @Composable
    fun DetailFocusRestoreEffect(
        detailOpen: Boolean,
        selectedId: Long?,
        focusRegistry: PhotoFocusRegistry,
    ) {
        var wasDetailOpen by remember { mutableStateOf(detailOpen) }
        var lastDetailPhotoId by remember { mutableStateOf(selectedId) }
        LaunchedEffect(detailOpen, selectedId) {
            if (detailOpen) {
                lastDetailPhotoId = selectedId
            } else if (wasDetailOpen) {
                withFrameNanos { }
                focusRegistry.requestFocusIfAttached(lastDetailPhotoId ?: selectedId)
            }
            wasDetailOpen = detailOpen
        }
    }

    fun handleStageKey(
        key: Key,
        uiState: PhotoLibraryUiState,
        onModeChanged: () -> Unit,
    ): Boolean =
        when (key) {
            Key.ButtonR1 -> {
                uiState.mode = nextMorphMode(uiState.mode)
                onModeChanged()
                true
            }
            Key.ButtonL1 -> {
                uiState.mode = prevMorphMode(uiState.mode)
                onModeChanged()
                true
            }
            Key.ChannelUp, Key.ButtonR2 -> {
                if (uiState.mode == ParchmentMorphMode.CAROUSEL) {
                    uiState.carousel = uiState.carousel.copy(preset = uiState.carousel.preset.next())
                } else {
                    uiState.mode = nextMorphMode(uiState.mode)
                    onModeChanged()
                }
                true
            }
            Key.ChannelDown, Key.ButtonL2 -> {
                if (uiState.mode == ParchmentMorphMode.CAROUSEL) {
                    uiState.carousel = uiState.carousel.copy(preset = uiState.carousel.preset.previous())
                } else {
                    uiState.mode = prevMorphMode(uiState.mode)
                    onModeChanged()
                }
                true
            }
            else -> false
        }

    private fun nextMorphMode(current: ParchmentMorphMode): ParchmentMorphMode =
        when (current) {
            ParchmentMorphMode.GRID -> ParchmentMorphMode.MASONRY
            ParchmentMorphMode.MASONRY -> ParchmentMorphMode.JUSTIFIED
            ParchmentMorphMode.JUSTIFIED -> ParchmentMorphMode.CAROUSEL
            ParchmentMorphMode.CAROUSEL -> ParchmentMorphMode.GRID
            else -> ParchmentMorphMode.GRID
        }

    private fun prevMorphMode(current: ParchmentMorphMode): ParchmentMorphMode =
        when (current) {
            ParchmentMorphMode.GRID -> ParchmentMorphMode.CAROUSEL
            ParchmentMorphMode.MASONRY -> ParchmentMorphMode.GRID
            ParchmentMorphMode.JUSTIFIED -> ParchmentMorphMode.MASONRY
            ParchmentMorphMode.CAROUSEL -> ParchmentMorphMode.JUSTIFIED
            else -> ParchmentMorphMode.GRID
        }
}

@Immutable
private object PhotoNativeParts {
    fun buildPrependedPhoto(ordinal: Int): PhotoEntry {
        val plate = coastalPlateForIndex(ordinal)
        return PhotoEntry(
            id = PHOTO_PREPEND_ID_BASE + ordinal,
            title = "New #$ordinal · ${plate.title}",
            aspectRatio = CoastalDatasetStyle.aspectRatioForIndex(ordinal),
            tint = CoastalDatasetStyle.tintForIndex(ordinal),
            note = plate.note,
            artworkRes = plate.artworkRes,
            framing = plate.framing,
        )
    }

    fun carouselFromLaunch(launchConfig: ShowcaseLaunchConfig): PhotoCarouselConfig =
        PhotoCarouselConfig(
            preset = launchConfig.carouselPreset,
            autoPlayEnabled = launchConfig.carouselAutoPlay,
            vertical = launchConfig.carouselVertical,
            circular = launchConfig.carouselCircular,
            indicatorStyle =
                if (launchConfig.carouselAutoPlay) {
                    ParchmentIndicatorStyle.SEGMENTED_BAR
                } else {
                    ParchmentIndicatorStyle.SCROLLING_DOTS
                },
        )

    fun uiStateSaver(basePhotos: PhotoAlbumList): Saver<PhotoLibraryUiState, Bundle> =
        Saver(
            save = { it.saveToBundle() },
            restore = { bundle -> PhotoLibraryUiState(basePhotos).apply { restoreFromBundle(bundle, basePhotos) } },
        )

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

    fun buildViewSpecs(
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
                    val cardMod = Modifier.height(PHOTO_GRID_CARD_HEIGHT_DP.dp).animateItem().animateMorphBounds()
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
                preset = stage.carousel.preset.nativePreset,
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
