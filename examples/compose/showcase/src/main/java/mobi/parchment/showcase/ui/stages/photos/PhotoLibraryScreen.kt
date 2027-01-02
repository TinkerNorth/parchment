// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.photos

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentPinchColumnTiers
import mobi.parchment.compose.lazy.ParchmentPinchZoomState
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.lazy.rememberParchmentBackReturnState
import mobi.parchment.compose.lazy.rememberParchmentPinchZoomState
import mobi.parchment.compose.lazy.rememberParchmentSelectionState
import mobi.parchment.showcase.data.PhotoAlbumList
import mobi.parchment.showcase.data.buildPhotoAlbum
import mobi.parchment.showcase.domain.FeedLoadState
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.ui.kit.CoastalEmptyState
import mobi.parchment.showcase.ui.kit.CoastalErrorState
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvConfig
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvFocusHost
import mobi.parchment.showcase.ui.kit.PhotoCarouselConfig
import mobi.parchment.showcase.ui.kit.ShowcaseBackInterceptor
import mobi.parchment.showcase.ui.kit.ShowcaseLaunchConfig
import mobi.parchment.showcase.ui.kit.ShowcaseOverlay
import mobi.parchment.showcase.ui.kit.ShowcasePredictiveBackRegistry
import mobi.parchment.showcase.ui.kit.ShowcaseStageChromeCallbacks
import mobi.parchment.showcase.ui.kit.ShowcaseStageChromeState
import mobi.parchment.showcase.ui.kit.ShowcaseStageOverlay
import mobi.parchment.showcase.ui.kit.ShowcaseStageScaffold
import mobi.parchment.showcase.ui.kit.showcasePreviewKeyDownHandler

internal const val PHOTO_PREPEND_ID_BASE: Long = 2900L
internal const val PHOTO_MIN_COLUMNS: Int = 1
internal const val PHOTO_INITIAL_COLUMNS: Int = 2
internal const val PHOTO_THREE_COLUMNS: Int = 3
internal const val PHOTO_MAX_COLUMNS: Int = 4
internal const val PHOTO_CAROUSEL_ID_OFFSET: Long = 3L
internal const val PHOTO_JUSTIFIED_ROW_DP: Int = 132
internal const val PHOTO_GRID_CARD_HEIGHT_DP: Int = 136
internal const val PHOTO_VIEW_ID_BASE: Long = 220L
internal const val PHOTO_PREFETCH_LOOKAHEAD: Int = 4
internal const val PHOTO_PREWARM_EXTENT_DP: Int = 180
internal const val BACK_SCRUB_MID: Float = 0.5f
internal const val LASSO_DEMO_COUNT: Int = 3
internal const val PHOTO_CONTENT_TYPE: String = "coastal_photo"
internal const val KEY_PHOTO_MODE: String = "photo_mode"
internal const val KEY_PHOTO_PRESET: String = "photo_preset"
internal const val KEY_PHOTO_AUTOPLAY: String = "photo_autoplay"
internal const val KEY_PHOTO_VERTICAL: String = "photo_vertical"
internal const val KEY_PHOTO_CIRCULAR: String = "photo_circular"
internal const val KEY_PHOTO_INDICATOR: String = "photo_indicator"
internal const val KEY_PHOTO_SELECTED_ID: String = "photo_selected_id"
internal const val KEY_PHOTO_DETAIL_OPEN: String = "photo_detail_open"
internal const val KEY_PHOTO_PREPEND_COUNT: String = "photo_prepend_count"
internal const val KEY_PHOTO_IDS: String = "photo_ids"
internal const val NO_PHOTO_SELECTED_ID: Long = Long.MIN_VALUE

private val photoColumnTiers =
    ParchmentPinchColumnTiers(PHOTO_MIN_COLUMNS, PHOTO_INITIAL_COLUMNS, PHOTO_THREE_COLUMNS, PHOTO_MAX_COLUMNS)

@Stable
internal data class PhotoInteractionState(
    val zoomState: ParchmentPinchZoomState,
    val selectionState: ParchmentSelectionState,
)

@Stable
internal data class PhotoStageInput(
    val mode: ParchmentMorphMode,
    val photos: PhotoAlbumList,
    val selectedId: Long?,
    val carousel: PhotoCarouselConfig,
    val interactions: PhotoInteractionState,
    val focusRegistry: PhotoFocusRegistry,
)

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
        if (progress.isFinite()) backState.updateProgress(progress)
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
    val initialCarousel = remember(launchConfig) { PhotoLibraryStateParts.carouselFromLaunch(launchConfig) }
    val uiState =
        rememberSaveable(basePhotos, saver = PhotoLibraryStateParts.uiStateSaver(basePhotos)) {
            PhotoLibraryUiState(basePhotos, launchConfig.photoMode, initialCarousel)
        }
    val backState = rememberParchmentBackReturnState()
    val zoomState = rememberParchmentPinchZoomState(photoColumnTiers, initialColumns = PHOTO_INITIAL_COLUMNS)
    val selectionState = rememberParchmentSelectionState()
    val interactions = remember(zoomState, selectionState) { PhotoInteractionState(zoomState, selectionState) }
    val focusRegistry = remember { PhotoFocusRegistry() }
    val tvConfig = LocalShowcaseTvConfig.current

    PhotoBackHandler(backRegistry, uiState, backState)
    PhotoStageKeyOps.DetailFocusRestoreEffect(
        uiState.detailOpen,
        uiState.selectedId,
        focusRegistry,
        chrome.controlsOpen,
    )

    val selected = uiState.photos.items.firstOrNull { it.id == uiState.selectedId }
    val statusProvider: () -> String = { uiState.formatStatus(chrome.engine, backState, zoomState, selectionState) }
    val onActivatePhoto: (Long) -> Unit = { photoId ->
        uiState.selectedId = photoId
        if (tvConfig.isTv) uiState.openDetail(backState)
    }
    ShowcaseStageOverlay(
        layer = ShowcaseOverlay.DETAIL,
        visible = uiState.detailOpen && selected != null,
        background = {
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
        },
        overlay = {
            val photo = requireNotNull(selected)
            PhotoDetailOverlay(
                photo = photo,
                targetBounds = remember(photo.id) { focusRegistry.bounds(photo.id) },
                backState = backState,
                showStatus = chrome.controlsOpen,
                statusProvider = statusProvider,
                onBackCancel = { uiState.finishBack(backState, commit = false) },
                onBackCommit = { uiState.finishBack(backState, commit = true) },
                onClose = { uiState.finishBack(backState, commit = true) },
            )
        },
    )
}

@Composable
private fun PhotoBackHandler(
    backRegistry: ShowcasePredictiveBackRegistry,
    uiState: PhotoLibraryUiState,
    backState: ParchmentBackReturnState,
) {
    val backInterceptor = remember(uiState, backState) { PhotoDetailBackInterceptor(uiState, backState) }

    DisposableEffect(backRegistry, backInterceptor) {
        backRegistry.register(backInterceptor)
        onDispose { backRegistry.unregister(backInterceptor) }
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
                focusRegistry = focusRegistry,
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

internal fun applyPhotoAction(
    uiState: PhotoLibraryUiState,
    backState: ParchmentBackReturnState,
    interactions: PhotoInteractionState,
    action: PhotoToolbarAction,
) {
    when (action) {
        PhotoToolbarAction.PREPEND -> uiState.prependNewPhoto()
        PhotoToolbarAction.DROP_SELECTED -> uiState.dropSelected(interactions.selectionState)
        PhotoToolbarAction.OPEN_DETAIL -> uiState.openDetail(backState)
        PhotoToolbarAction.ZOOM_IN -> if (interactions.zoomState.zoomIn()) uiState.detailOpen = false
        PhotoToolbarAction.ZOOM_OUT -> if (interactions.zoomState.zoomOut()) uiState.detailOpen = false
        PhotoToolbarAction.LASSO_DEMO -> applyLassoDemo(uiState.photos, interactions.selectionState)
    }
}

internal fun applyLassoDemo(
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
            if (uiState.detailOpen) uiState.carousel.copy(autoPlayEnabled = false) else uiState.carousel,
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
internal fun photoGridHeight(): Dp = (PHOTO_GRID_CARD_HEIGHT_DP * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp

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

@Immutable
internal object PhotoStageKeyOps {
    @Composable
    fun StageContentFocusEffect(
        chrome: ShowcaseStageChromeState,
        detailOpen: Boolean,
        focusEpoch: Int,
        targetPhotoId: Long?,
        focusRegistry: PhotoFocusRegistry,
    ) {
        val isTv = LocalShowcaseTvConfig.current.isTv
        val focusHost = LocalShowcaseTvFocusHost.current
        LaunchedEffect(isTv, chrome.engine, focusEpoch) {
            if (!isTv || chrome.controlsOpen || detailOpen) return@LaunchedEffect
            withFrameNanos { }
            if (!focusRegistry.tryRequestFocus(targetPhotoId)) focusHost.requestStageContentFocus()
        }
    }

    @Composable
    fun DetailFocusRestoreEffect(
        detailOpen: Boolean,
        selectedId: Long?,
        focusRegistry: PhotoFocusRegistry,
        controlsOpen: Boolean,
    ) {
        val isTv = LocalShowcaseTvConfig.current.isTv
        val focusHost = LocalShowcaseTvFocusHost.current
        var wasDetailOpen by remember { mutableStateOf(detailOpen) }
        var lastDetailPhotoId by remember { mutableStateOf(selectedId) }
        LaunchedEffect(detailOpen, selectedId) {
            if (detailOpen) {
                lastDetailPhotoId = selectedId
            } else if (wasDetailOpen && isTv) {
                withFrameNanos { }
                if (controlsOpen) {
                    focusRegistry.detailTrigger?.requestFocus()
                } else if (!focusRegistry.tryRequestFocus(lastDetailPhotoId ?: selectedId)) {
                    focusHost.requestStageContentFocus()
                }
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
