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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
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
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentMorphContainer
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.parchmentBackReturnTransition
import mobi.parchment.compose.lazy.rememberParchmentBackReturnState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.MaskedCarouselView

private const val PHOTO_PREPEND_ID_BASE: Long = 2900L
private const val PHOTO_COLUMNS: Int = 2
private const val PHOTO_JUSTIFIED_ROW_DP: Int = 116
private const val PHOTO_CAROUSEL_CARD_DP: Int = 210
private const val PHOTO_CAROUSEL_HEIGHT_DP: Int = 180
private const val PHOTO_CORNER_DP: Int = 14
private const val PHOTO_GRID_CARD_HEIGHT_DP: Int = 112
private const val PHOTO_VIEW_ID_BASE: Long = 220L
private const val BACK_SCRUB_MID: Float = 0.5f

@Composable
internal fun PhotoLibraryScreen(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    onLoadStateChange: (FeedLoadState) -> Unit,
) {
    var photos by remember { mutableStateOf(buildPhotoAlbum()) }
    var mode by remember { mutableStateOf(ParchmentMorphMode.GRID) }
    var selectedId by remember { mutableStateOf<Long?>(photos.firstOrNull()?.id) }
    var detailOpen by remember { mutableStateOf(false) }
    var prependCount by remember { mutableIntStateOf(0) }
    val backState = rememberParchmentBackReturnState()
    val selected = photos.firstOrNull { it.id == selectedId }
    val status =
        "g2:${engine.code} mode=${mode.name.lowercase()} count=${photos.size} " +
            "sel=${selected?.id ?: 0L} detail=${if (detailOpen) "open" else "closed"} " +
            "back=${backState.isCommitted}"

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp)) {
        ShowcaseStatusBar(status = status, tag = "g2:status")
        PhotoToolbar(
            mode = mode,
            onModeChange = { mode = it },
            onPrepend = {
                prependCount++
                photos = listOf(nextPrependedPhoto(prependCount)) + photos
            },
            onDropSelected = {
                selectedId?.let { id ->
                    photos = photos.filterNot { it.id == id }
                    selectedId = photos.firstOrNull()?.id
                    detailOpen = false
                }
            },
            onOpenDetail = {
                if (selected != null) {
                    backState.reset()
                    detailOpen = true
                }
            },
            onBackCancel = { if (detailOpen) finishBackScrub(backState, commit = false) },
            onBackCommit = {
                if (detailOpen) {
                    finishBackScrub(backState, commit = true)
                    detailOpen = false
                }
            },
        )
        Box(Modifier.fillMaxSize()) {
            PhotoStageHost(engine, loadState, mode, photos, selectedId, { selectedId = it }) {
                photos = buildPhotoAlbum()
                selectedId = photos.firstOrNull()?.id
                onLoadStateChange(FeedLoadState.READY)
            }
            if (detailOpen && selected != null) {
                PhotoDetailOverlay(selected, backState) {
                    backState.commit()
                    detailOpen = false
                }
            }
        }
    }
}

private fun nextPrependedPhoto(ordinal: Int): PhotoEntry =
    PhotoEntry(
        id = PHOTO_PREPEND_ID_BASE + ordinal,
        title = "New #$ordinal",
        aspectRatio = aspectRatioForIndex(ordinal),
        tint = tintForIndex(ordinal),
    )

private fun finishBackScrub(
    backState: ParchmentBackReturnState,
    commit: Boolean,
) {
    backState.updateProgress(BACK_SCRUB_MID)
    if (commit) backState.commit() else backState.cancel()
}

@Composable
private fun PhotoToolbar(
    mode: ParchmentMorphMode,
    onModeChange: (ParchmentMorphMode) -> Unit,
    onPrepend: () -> Unit,
    onDropSelected: () -> Unit,
    onOpenDetail: () -> Unit,
    onBackCancel: () -> Unit,
    onBackCommit: () -> Unit,
) {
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
        ShowcaseChip("Prepend", tag = "g2:prepend", onClick = onPrepend)
        ShowcaseChip("Drop Sel", tag = "g2:drop_sel", onClick = onDropSelected)
        ShowcaseChip("Detail", tag = "g2:detail", onClick = onOpenDetail)
        ShowcaseChip("Back Cancel", tag = "g2:back_cancel", onClick = onBackCancel)
        ShowcaseChip("Back Commit", tag = "g2:back_commit", onClick = onBackCommit)
    }
}

@Composable
private fun PhotoStageHost(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    mode: ParchmentMorphMode,
    photos: List<PhotoEntry>,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
    onRestore: () -> Unit,
) {
    when {
        loadState == FeedLoadState.ERROR -> {
            ShowcaseErrorPanel(message = "Local album index unavailable.", onRetry = onRestore)
        }
        loadState == FeedLoadState.EMPTY || photos.isEmpty() -> {
            ShowcaseEmptyPanel(message = "Photo album is empty.", onRestore = onRestore)
        }
        engine == ShowcaseEngine.PARCHMENT_NATIVE -> {
            PhotoNativeStage(mode, photos, selectedId, onSelect)
        }
        engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            PhotoViewStage(mode, photos)
        }
        else -> {
            PhotoFoundationStage(mode, photos, selectedId, onSelect)
        }
    }
}

@Composable
private fun PhotoNativeStage(
    mode: ParchmentMorphMode,
    photos: List<PhotoEntry>,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
) {
    val state = rememberParchmentState()
    val pattern = remember { buildPhotoPattern() }
    val ratios = remember(photos) { ItemAspectRatios { pos -> photos[pos].aspectRatio } }
    val gap = SHOWCASE_GAP_SM_DP.dp

    ParchmentMorphContainer(mode = mode, state = state, modifier = Modifier.fillMaxSize()) { activeMode ->
        when (activeMode) {
            ParchmentMorphMode.MASONRY ->
                LazyParchmentMasonryGrid(
                    ParchmentGridCells.Fixed(PHOTO_COLUMNS),
                    ratios,
                    Modifier.fillMaxSize(),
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
            ParchmentMorphMode.CAROUSEL ->
                LazyParchmentCarousel(
                    Modifier.fillMaxWidth().height(PHOTO_CAROUSEL_HEIGHT_DP.dp),
                    MaskedCarouselView.Preset.HERO,
                    PHOTO_CAROUSEL_CARD_DP.dp,
                    state,
                    spacing = gap,
                    cornerRadius = PHOTO_CORNER_DP.dp,
                    focalSnap = true,
                ) {
                    items(count = photos.size, key = { photos[it].id }) { idx ->
                        PhotoCard(photos[idx], photos[idx].id == selectedId, Modifier.fillMaxSize(), onSelect)
                    }
                }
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
private fun PhotoViewStage(
    mode: ParchmentMorphMode,
    photos: List<PhotoEntry>,
) {
    val store = rememberShelfStateStore()
    val density = LocalDensity.current
    val justifiedPx = with(density) { PHOTO_JUSTIFIED_ROW_DP.dp.roundToPx() }
    val cardPx = with(density) { PHOTO_CAROUSEL_CARD_DP.dp.roundToPx() }
    val cornerPx = with(density) { PHOTO_CORNER_DP.dp.toPx() }
    val layout = remember { buildPhotoViewLayout() }
    val adapter =
        remember(photos) {
            val specs = photos.map { ViewRowSpec(it.id, it.title, it.aspectRatio, it.tint) }
            ShowcaseViewAdapter(specs)
        }
    when (mode) {
        ParchmentMorphMode.MASONRY -> {
            ParchmentMasonryGrid(PHOTO_VIEW_ID_BASE + 1L, adapter, PHOTO_COLUMNS, store, Modifier.fillMaxSize())
        }
        ParchmentMorphMode.JUSTIFIED -> {
            ParchmentJustifiedGrid(PHOTO_VIEW_ID_BASE + 2L, adapter, justifiedPx, store, Modifier.fillMaxSize())
        }
        ParchmentMorphMode.CAROUSEL -> {
            val style = CarouselStyle(MaskedCarouselView.Preset.HERO, cardPx, cornerPx)
            ParchmentCarousel(
                carouselId = PHOTO_VIEW_ID_BASE + PHOTO_COLUMNS + 1L,
                adapter = adapter,
                style = style,
                state = store,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(PHOTO_CAROUSEL_HEIGHT_DP.dp),
            )
        }
        else -> {
            ParchmentPatternGrid(PHOTO_VIEW_ID_BASE, adapter, layout, store, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun PhotoFoundationStage(
    mode: ParchmentMorphMode,
    photos: List<PhotoEntry>,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
) {
    when (mode) {
        ParchmentMorphMode.MASONRY -> {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(PHOTO_COLUMNS),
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
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(PHOTO_CAROUSEL_HEIGHT_DP.dp),
                horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
            ) {
                items(items = photos, key = { it.id }) { photo ->
                    PhotoCard(
                        photo = photo,
                        selected = photo.id == selectedId,
                        modifier =
                            Modifier
                                .width(PHOTO_CAROUSEL_CARD_DP.dp)
                                .height(PHOTO_CAROUSEL_HEIGHT_DP.dp),
                        onSelect = onSelect,
                    )
                }
            }
        }
        else -> {
            LazyVerticalGrid(
                columns = GridCells.Fixed(PHOTO_COLUMNS),
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
                verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
            ) {
                items(items = photos, key = { it.id }) { photo ->
                    PhotoCard(
                        photo = photo,
                        selected = photo.id == selectedId,
                        modifier = Modifier.height(PHOTO_GRID_CARD_HEIGHT_DP.dp),
                        onSelect = onSelect,
                    )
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
        BasicText(text = photo.title, style = ShowcaseBodyStyle)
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
