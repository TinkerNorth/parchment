// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.CarouselStyle
import mobi.parchment.compose.ParchmentCarousel
import mobi.parchment.compose.ParchmentJustifiedGrid
import mobi.parchment.compose.ParchmentMasonryGrid
import mobi.parchment.compose.ParchmentPatternGrid
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentJustifiedGrid
import mobi.parchment.compose.lazy.LazyParchmentMasonryGrid
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentIndicatorColors
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentMorphContainer
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentPageIndicator
import mobi.parchment.compose.lazy.ParchmentPinchZoomState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.maskClipFade
import mobi.parchment.compose.lazy.parchmentBackReturnTransition
import mobi.parchment.compose.lazy.parchmentPinchToZoom
import mobi.parchment.compose.lazy.rememberParchmentAutoPlayController
import mobi.parchment.compose.lazy.rememberParchmentBackReturnState
import mobi.parchment.compose.lazy.rememberParchmentPinchZoomState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.MaskedCarouselView

private const val PHOTO_PREPEND_ID_BASE: Long = 2900L
private const val PHOTO_MIN_COLUMNS: Int = 1
private const val PHOTO_INITIAL_COLUMNS: Int = 2
private const val PHOTO_THREE_COLUMNS: Int = 3
private const val PHOTO_MAX_COLUMNS: Int = 4
private const val PHOTO_CAROUSEL_ID_OFFSET: Long = 3L
private const val PHOTO_JUSTIFIED_ROW_DP: Int = 116
private const val PHOTO_CAROUSEL_CARD_DP: Int = 210
private const val PHOTO_CAROUSEL_HEIGHT_DP: Int = 180
private const val PHOTO_CORNER_DP: Int = 14
private const val PHOTO_GRID_CARD_HEIGHT_DP: Int = 112
private const val PHOTO_VIEW_ID_BASE: Long = 220L
private const val BACK_SCRUB_MID: Float = 0.5f
private const val PHOTO_CAROUSEL_PARALLAX: Float = 0.5f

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

private enum class PhotoToolbarAction {
    PREPEND,
    DROP_SELECTED,
    OPEN_DETAIL,
    BACK_CANCEL,
    BACK_COMMIT,
    ZOOM_IN,
    ZOOM_OUT,
}

private enum class PhotoCarouselPreset(
    val preset: MaskedCarouselView.Preset,
    val label: String,
) {
    CENTERED_HERO(MaskedCarouselView.Preset.CENTERED_HERO, "Centered Hero"),
    HERO(MaskedCarouselView.Preset.HERO, "Hero"),
    MULTI_BROWSE(MaskedCarouselView.Preset.MULTI_BROWSE, "Multi-Browse"),
    UNCONTAINED(MaskedCarouselView.Preset.UNCONTAINED, "Uncontained"),
    FULL_SCREEN(MaskedCarouselView.Preset.FULL_SCREEN, "Full Screen"),
    ;

    val code: String
        get() = preset.name.lowercase()

    val testTag: String
        get() = "g2:preset_$code"
}

@Immutable
private data class PhotoCarouselConfig(
    val preset: PhotoCarouselPreset = PhotoCarouselPreset.CENTERED_HERO,
    val autoPlayEnabled: Boolean = false,
)

@Stable
private data class PhotoStageInput(
    val mode: ParchmentMorphMode,
    val photos: List<PhotoEntry>,
    val selectedId: Long?,
    val carousel: PhotoCarouselConfig,
    val zoomState: ParchmentPinchZoomState,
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
            "back=${backState.isCommitted}$carouselSuffix cols=${zoomState.columnCount}"
    val stage = PhotoStageInput(uiState.mode, uiState.photos, uiState.selectedId, uiState.carousel, zoomState)

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp)) {
        ShowcaseStatusBar(status = status, tag = "g2:status")
        PhotoToolbar(
            mode = uiState.mode,
            carousel = uiState.carousel,
            onModeChange = { uiState.mode = it },
            onCarouselChange = { uiState.carousel = it },
            onAction = { action -> applyPhotoAction(uiState, backState, zoomState, action) },
        )
        Box(Modifier.fillMaxSize()) {
            PhotoStageHost(engine, loadState, stage, { uiState.selectedId = it }) {
                uiState.photos = buildPhotoAlbum()
                uiState.selectedId = uiState.photos.firstOrNull()?.id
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
    zoomState: ParchmentPinchZoomState,
    action: PhotoToolbarAction,
) {
    when (action) {
        PhotoToolbarAction.PREPEND -> {
            uiState.prependCount++
            val ordinal = uiState.prependCount
            val added =
                PhotoEntry(
                    id = PHOTO_PREPEND_ID_BASE + ordinal,
                    title = "New #$ordinal",
                    aspectRatio = aspectRatioForIndex(ordinal),
                    tint = tintForIndex(ordinal),
                )
            uiState.photos = listOf(added) + uiState.photos
        }
        PhotoToolbarAction.DROP_SELECTED -> {
            uiState.selectedId?.let { id ->
                uiState.photos = uiState.photos.filterNot { it.id == id }
                uiState.selectedId = uiState.photos.firstOrNull()?.id
                uiState.detailOpen = false
            }
        }
        PhotoToolbarAction.OPEN_DETAIL -> {
            if (uiState.photos.any { it.id == uiState.selectedId }) {
                backState.reset()
                uiState.detailOpen = true
            }
        }
        PhotoToolbarAction.BACK_CANCEL -> {
            if (uiState.detailOpen) {
                backState.updateProgress(BACK_SCRUB_MID)
                backState.cancel()
            }
        }
        PhotoToolbarAction.BACK_COMMIT -> {
            if (uiState.detailOpen) {
                backState.updateProgress(BACK_SCRUB_MID)
                backState.commit()
                uiState.detailOpen = false
            }
        }
        PhotoToolbarAction.ZOOM_IN -> {
            if (zoomState.zoomIn()) uiState.detailOpen = false
        }
        PhotoToolbarAction.ZOOM_OUT -> {
            if (zoomState.zoomOut()) uiState.detailOpen = false
        }
    }
}

@Composable
private fun PhotoToolbar(
    mode: ParchmentMorphMode,
    carousel: PhotoCarouselConfig,
    onModeChange: (ParchmentMorphMode) -> Unit,
    onCarouselChange: (PhotoCarouselConfig) -> Unit,
    onAction: (PhotoToolbarAction) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
            verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
        ) {
            ShowcaseChip("Pattern", mode == ParchmentMorphMode.GRID, "g2:mode_pattern") {
                onModeChange(ParchmentMorphMode.GRID)
            }
            ShowcaseChip("Masonry", mode == ParchmentMorphMode.MASONRY, "g2:mode_masonry") {
                onModeChange(ParchmentMorphMode.MASONRY)
            }
            ShowcaseChip("Justified", mode == ParchmentMorphMode.JUSTIFIED, "g2:mode_justified") {
                onModeChange(ParchmentMorphMode.JUSTIFIED)
            }
            ShowcaseChip("Carousel", mode == ParchmentMorphMode.CAROUSEL, "g2:mode_carousel") {
                onModeChange(ParchmentMorphMode.CAROUSEL)
            }
            ShowcaseChip("Prepend", tag = "g2:prepend") { onAction(PhotoToolbarAction.PREPEND) }
            ShowcaseChip("Drop Sel", tag = "g2:drop_sel") { onAction(PhotoToolbarAction.DROP_SELECTED) }
            ShowcaseChip("Detail", tag = "g2:detail") { onAction(PhotoToolbarAction.OPEN_DETAIL) }
            ShowcaseChip("Back Cancel", tag = "g2:back_cancel") { onAction(PhotoToolbarAction.BACK_CANCEL) }
            ShowcaseChip("Back Commit", tag = "g2:back_commit") { onAction(PhotoToolbarAction.BACK_COMMIT) }
            ShowcaseChip("Cols -", tag = "g2:zoom_in") { onAction(PhotoToolbarAction.ZOOM_IN) }
            ShowcaseChip("Cols +", tag = "g2:zoom_out") { onAction(PhotoToolbarAction.ZOOM_OUT) }
        }
        if (mode == ParchmentMorphMode.CAROUSEL) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
                verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
            ) {
                for (option in PhotoCarouselPreset.entries) {
                    ShowcaseChip(
                        label = option.label,
                        selected = carousel.preset == option,
                        tag = option.testTag,
                        onClick = { onCarouselChange(carousel.copy(preset = option)) },
                    )
                }
                ShowcaseChip(
                    label = if (carousel.autoPlayEnabled) "Pause" else "Auto-Play",
                    selected = carousel.autoPlayEnabled,
                    tag = "g2:carousel_autoplay",
                    onClick = { onCarouselChange(carousel.copy(autoPlayEnabled = !carousel.autoPlayEnabled)) },
                )
            }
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
            ShowcaseErrorPanel(message = "Local album index unavailable.", onRetry = onRestore)
        }
        loadState == FeedLoadState.EMPTY || stage.photos.isEmpty() -> {
            ShowcaseEmptyPanel(message = "Photo album is empty.", onRestore = onRestore)
        }
        engine == ShowcaseEngine.PARCHMENT_NATIVE -> {
            PhotoNativeStage(stage, onSelect)
        }
        engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            PhotoViewStage(stage)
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
    val selectedId = stage.selectedId
    val ratios = remember(photos) { ItemAspectRatios { pos -> photos[pos].aspectRatio } }
    val gap = SHOWCASE_GAP_SM_DP.dp

    ParchmentMorphContainer(mode = stage.mode, state = state, modifier = Modifier.fillMaxSize()) { activeMode ->
        when (activeMode) {
            ParchmentMorphMode.MASONRY ->
                LazyParchmentMasonryGrid(
                    ParchmentGridCells.Fixed(stage.zoomState.columnCount),
                    ratios,
                    Modifier.fillMaxSize().parchmentPinchToZoom(state, stage.zoomState),
                    state,
                    horizontalSpacing = gap,
                    verticalSpacing = gap,
                ) {
                    items(count = photos.size, key = { photos[it].id }) { idx ->
                        PhotoCard(photos[idx], photos[idx].id == selectedId, Modifier.animateItem(), onSelect)
                    }
                }
            ParchmentMorphMode.JUSTIFIED ->
                LazyParchmentJustifiedGrid(
                    PHOTO_JUSTIFIED_ROW_DP.dp,
                    ratios,
                    Modifier.fillMaxSize(),
                    state,
                    spacing = gap,
                ) {
                    items(count = photos.size, key = { photos[it].id }) { idx ->
                        PhotoCard(photos[idx], photos[idx].id == selectedId, Modifier.animateItem(), onSelect)
                    }
                }
            ParchmentMorphMode.CAROUSEL -> PhotoNativeCarousel(state, stage, onSelect)
            else ->
                LazyParchmentPattern(pattern, Modifier.fillMaxSize(), state, spacing = gap) {
                    items(count = photos.size, key = { photos[it].id }) { idx ->
                        val cardMod = Modifier.animateItem().animateMorphBounds()
                        PhotoCard(photos[idx], photos[idx].id == selectedId, cardMod, onSelect)
                    }
                }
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
    val autoPlay = rememberParchmentAutoPlayController(state, enabled = stage.carousel.autoPlayEnabled)
    val indicatorStyle =
        if (stage.carousel.autoPlayEnabled) {
            ParchmentIndicatorStyle.SEGMENTED_BAR
        } else {
            ParchmentIndicatorStyle.EXPANDING_PILL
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
                val selected = photos[idx].id == stage.selectedId
                PhotoCard(photos[idx], selected, Modifier.fillMaxSize(), onSelect, captionOverlay = true)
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
private fun PhotoViewStage(stage: PhotoStageInput) {
    val store = rememberShelfStateStore()
    val density = LocalDensity.current
    val justifiedPx = with(density) { PHOTO_JUSTIFIED_ROW_DP.dp.roundToPx() }
    val cardPx = with(density) { PHOTO_CAROUSEL_CARD_DP.dp.roundToPx() }
    val cornerPx = with(density) { PHOTO_CORNER_DP.dp.toPx() }
    val layout = remember { buildPhotoViewLayout() }
    val adapter =
        remember(stage.photos) {
            val specs = stage.photos.map { ViewRowSpec(it.id, it.title, it.aspectRatio, it.tint) }
            ShowcaseViewAdapter(specs)
        }
    when (stage.mode) {
        ParchmentMorphMode.MASONRY -> {
            ParchmentMasonryGrid(
                PHOTO_VIEW_ID_BASE + 1L,
                adapter,
                stage.zoomState.columnCount,
                store,
                Modifier.fillMaxSize(),
            )
        }
        ParchmentMorphMode.JUSTIFIED -> {
            ParchmentJustifiedGrid(PHOTO_VIEW_ID_BASE + 2L, adapter, justifiedPx, store, Modifier.fillMaxSize())
        }
        ParchmentMorphMode.CAROUSEL -> {
            val style =
                CarouselStyle(
                    preset = stage.carousel.preset.preset,
                    preferredCardWidthPx = cardPx,
                    cornerRadiusPx = cornerPx,
                    itemMaskParallaxFactor = PHOTO_CAROUSEL_PARALLAX,
                    tapToFocus = true,
                )
            ParchmentCarousel(
                carouselId = PHOTO_VIEW_ID_BASE + PHOTO_CAROUSEL_ID_OFFSET,
                adapter = adapter,
                style = style,
                state = store,
                modifier = Modifier.fillMaxWidth().height(PHOTO_CAROUSEL_HEIGHT_DP.dp),
            )
        }
        else -> {
            ParchmentPatternGrid(PHOTO_VIEW_ID_BASE, adapter, layout, store, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun PhotoFoundationStage(
    stage: PhotoStageInput,
    onSelect: (Long) -> Unit,
) {
    val photos = stage.photos
    val selectedId = stage.selectedId
    val columns = stage.zoomState.columnCount
    when (stage.mode) {
        ParchmentMorphMode.MASONRY -> {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
                verticalItemSpacing = SHOWCASE_GAP_SM_DP.dp,
            ) {
                items(items = photos, key = { it.id }) { photo ->
                    PhotoCard(photo, photo.id == selectedId, Modifier.aspectRatio(photo.aspectRatio), onSelect)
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
                    PhotoCard(photo, photo.id == selectedId, cardMod, onSelect)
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
                    PhotoCard(photo, photo.id == selectedId, Modifier.height(PHOTO_GRID_CARD_HEIGHT_DP.dp), onSelect)
                }
            }
        }
    }
}

@Composable
private fun PhotoCard(
    photo: PhotoEntry,
    selected: Boolean,
    modifier: Modifier,
    onSelect: (Long) -> Unit,
    captionOverlay: Boolean = false,
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    val borderColor = if (selected) Color(COLOR_ACCENT) else Color(COLOR_BORDER)
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(photo.tint))
                .border(SHOWCASE_BORDER_DP.dp, borderColor, shape)
                .clickable { onSelect(photo.id) }
                .padding(SHOWCASE_GAP_SM_DP.dp),
    ) {
        if (captionOverlay) {
            Column(
                modifier =
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .maskClipFade()
                        .clip(shape)
                        .background(Color(COLOR_SURFACE))
                        .padding(SHOWCASE_GAP_SM_DP.dp),
                verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
            ) {
                BasicText(text = photo.title, style = ShowcaseTitleStyle)
                BasicText(text = "Ratio ${photo.aspectRatio}", style = ShowcaseMutedStyle)
            }
        } else {
            BasicText(text = photo.title, style = ShowcaseBodyStyle)
        }
    }
}

@Composable
private fun PhotoDetailOverlay(
    photo: PhotoEntry,
    backState: ParchmentBackReturnState,
    onClose: () -> Unit,
) {
    val shape = RoundedCornerShape(PHOTO_CORNER_DP.dp)
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .parchmentBackReturnTransition(backState)
                .clip(shape)
                .background(Color(photo.tint))
                .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_ACCENT), shape)
                .padding(SHOWCASE_GAP_MD_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
    ) {
        BasicText(text = "Detail: ${photo.title} (id=${photo.id})", style = ShowcaseTitleStyle)
        BasicText(
            text = "Aspect ratio ${photo.aspectRatio} • Back progress ${backState.progress}",
            style = ShowcaseBodyStyle,
        )
        ShowcaseChip(label = "Close Detail", tag = "g2:close_detail", onClick = onClose)
    }
}
