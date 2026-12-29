// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.view.ViewGroup
import android.widget.Adapter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import mobi.parchment.compose.ParchmentGrid
import mobi.parchment.compose.ParchmentJustifiedGrid
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.ParchmentListController
import mobi.parchment.compose.ParchmentMasonryGrid
import mobi.parchment.compose.ParchmentPatternGrid
import mobi.parchment.compose.ParchmentShelf
import mobi.parchment.compose.ParchmentShelfController
import mobi.parchment.compose.lazy.LazyHorizontalParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentJustifiedGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentMasonryGrid
import mobi.parchment.compose.lazy.LazyParchmentPager
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentIndicatorColors
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentPageIndicator
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentSectionDecoration
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.maskClipFade
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.parchmentImageParallax
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.compose.lazy.rememberParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberParchmentGridController
import mobi.parchment.compose.rememberParchmentJustifiedGridController
import mobi.parchment.compose.rememberParchmentListController
import mobi.parchment.compose.rememberParchmentMasonryGridController
import mobi.parchment.compose.rememberParchmentPatternGridController
import mobi.parchment.compose.rememberParchmentShelfController
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

private const val STUDIO_SPACING_NONE_DP: Int = 0
private const val STUDIO_SPACING_SM_DP: Int = 8
private const val STUDIO_SPACING_LG_DP: Int = 16
private const val STUDIO_MIN_COLUMNS: Int = 1
private const val STUDIO_THREE_COLUMNS: Int = 3
private const val STUDIO_MAX_COLUMNS: Int = 4
private const val STUDIO_LIST_CARD_HEIGHT_DP: Int = 164
private const val STUDIO_SHELF_CARD_WIDTH_DP: Int = 220
private const val STUDIO_SHELF_CARD_HEIGHT_DP: Int = 240
private const val STUDIO_GRID_CARD_HEIGHT_DP: Int = 148
private const val STUDIO_JUSTIFIED_ROW_DP: Int = 132
private const val STUDIO_CAROUSEL_CARD_DP: Int = 228
private const val STUDIO_CAROUSEL_HEIGHT_DP: Int = 256
private const val STUDIO_CAROUSEL_PARALLAX: Float = 0.5f
private const val STUDIO_PATTERN_SPAN: Int = 2
private const val STUDIO_SCRIM_TOP_DP: Int = 36
private const val STUDIO_BADGE_ALPHA: Float = 0.85f
private const val STUDIO_PREFETCH_LOOKAHEAD: Int = 4
private const val STUDIO_PREWARM_EXTENT_DP: Int = 220
private const val STUDIO_MAX_NOTE_LINES: Int = 2
private const val STUDIO_DIVIDER_STROKE_DP: Float = 1f
private const val STUDIO_VIEW_LIST_ID: Long = 701L
private const val STUDIO_VIEW_SHELF_ID: Long = 702L
private const val STUDIO_VIEW_GRID_ID: Long = 703L
private const val STUDIO_VIEW_PATTERN_ID: Long = 704L
private const val STUDIO_VIEW_MASONRY_ID: Long = 706L
private const val STUDIO_VIEW_JUSTIFIED_ID: Long = 707L
private const val STUDIO_PLATE_CONTENT_TYPE: String = "studio_plate"

@Immutable
private data class StudioControlCallbacks(
    val onSelectLayout: (CustomStudioLayout) -> Unit,
    val onToggleAxis: () -> Unit,
    val onToggleCircular: () -> Unit,
    val onToggleSnap: () -> Unit,
    val onSelectSnap: (CustomStudioSnap) -> Unit,
    val onCycleColumns: () -> Unit,
    val onCycleSpacing: () -> Unit,
    val onToggleReverse: () -> Unit,
    val onToggleDividers: () -> Unit,
    val onToggleReducedMotion: () -> Unit,
)

@Immutable
private class StudioExtentProvider(
    private val extentPx: Int,
) : ItemExtentProvider {
    override fun getItemExtent(
        position: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Int = extentPx

    override fun getItemExtentPrefix(
        exclusiveEnd: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Long = exclusiveEnd.toLong() * extentPx.toLong()
}

@Stable
private data class StudioViewAdapters(
    val list: ShowcaseViewAdapter,
    val shelf: ShowcaseViewAdapter,
    val grid: ShowcaseViewAdapter,
    val flexible: ShowcaseViewAdapter,
)

@Stable
private class StudioLinearStates(
    val verticalList: ParchmentState,
    val horizontalList: ParchmentState,
    val grid: ParchmentState,
    val masonry: ParchmentState,
    val justified: ParchmentState,
)

@Stable
private class StudioSpatialStates(
    val verticalPattern: ParchmentState,
    val horizontalPattern: ParchmentState,
    val carousel: ParchmentState,
    val pager: ParchmentState,
)

@Stable
private class StudioNativeStates(
    val linear: StudioLinearStates,
    val spatial: StudioSpatialStates,
) {
    fun activeFor(config: CustomStudioConfig): ParchmentState =
        when (config.layout) {
            CustomStudioLayout.LIST ->
                if (config.orientation == CustomStudioOrientation.VERTICAL) {
                    linear.verticalList
                } else {
                    linear.horizontalList
                }
            CustomStudioLayout.GRID -> linear.grid
            CustomStudioLayout.MASONRY -> linear.masonry
            CustomStudioLayout.JUSTIFIED -> linear.justified
            CustomStudioLayout.PATTERN ->
                if (config.orientation == CustomStudioOrientation.VERTICAL) {
                    spatial.verticalPattern
                } else {
                    spatial.horizontalPattern
                }
            CustomStudioLayout.CAROUSEL -> spatial.carousel
            CustomStudioLayout.PAGER -> spatial.pager
        }
}

@Composable
internal fun CustomStudioScreen(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
) {
    var layoutCode by rememberSaveable { mutableStateOf(CustomStudioLayout.LIST.code) }
    var axisCode by rememberSaveable { mutableStateOf(CustomStudioOrientation.VERTICAL.code) }
    var circular by rememberSaveable { mutableStateOf(false) }
    var snapCode by rememberSaveable { mutableStateOf(CustomStudioSnap.NONE.code) }
    var columns by rememberSaveable { mutableIntStateOf(CUSTOM_STUDIO_DEFAULT_COLUMNS) }
    var spacingDp by rememberSaveable { mutableIntStateOf(STUDIO_SPACING_SM_DP) }
    var reverseLayout by rememberSaveable { mutableStateOf(false) }
    var showDividers by rememberSaveable { mutableStateOf(false) }
    var reducedMotion by rememberSaveable { mutableStateOf(false) }

    val plates = remember { buildCoastalPlates() }
    val config =
        CustomStudioConfig(
            layout = StudioConfigOps.resolveLayout(layoutCode),
            orientation = StudioConfigOps.resolveOrientation(axisCode),
            snap = StudioConfigOps.resolveSnap(snapCode),
            columns = columns,
            spacingDp = spacingDp,
            circular = circular,
            reverseLayout = reverseLayout,
            showDividers = showDividers,
            reducedMotion = reducedMotion,
        )
    val studioCallbacks =
        StudioControlCallbacks(
            onSelectLayout = { layoutCode = it.code },
            onToggleAxis = { axisCode = StudioConfigOps.toggleOrientation(config.orientation).code },
            onToggleCircular = { circular = !circular },
            onToggleSnap = { snapCode = StudioConfigOps.toggleSnap(config.snap).code },
            onSelectSnap = { target ->
                snapCode = if (config.snap == target) CustomStudioSnap.NONE.code else target.code
            },
            onCycleColumns = { columns = StudioConfigOps.nextColumns(columns) },
            onCycleSpacing = { spacingDp = StudioConfigOps.nextSpacing(spacingDp) },
            onToggleReverse = { reverseLayout = !reverseLayout },
            onToggleDividers = { showDividers = !showDividers },
            onToggleReducedMotion = { reducedMotion = !reducedMotion },
        )

    ShowcaseStageScaffold(
        chrome = chrome,
        callbacks = callbacks,
        statusTag = "custom:status",
        statusProvider = { StudioConfigOps.formatStatus(chrome.engine, config) },
        controlsContent = { StudioControlsParts.ControlsContent(config = config, callbacks = studioCallbacks) },
    ) {
        StudioStageBody(
            chrome = chrome,
            config = config,
            plates = plates,
            onSelectLayout = studioCallbacks.onSelectLayout,
            onRestoreReady = { callbacks.onSelectLoadState(FeedLoadState.READY) },
        )
    }
}

@Composable
private fun StudioStageBody(
    chrome: ShowcaseStageChromeState,
    config: CustomStudioConfig,
    plates: CoastalPlateList,
    onSelectLayout: (CustomStudioLayout) -> Unit,
    onRestoreReady: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .showcasePreviewKeyDownHandler { key ->
                    val layouts = CustomStudioLayout.entries
                    when {
                        ShowcaseTvKeys.isNextModeKey(key) -> {
                            onSelectLayout(layouts[(config.layout.ordinal + 1) % layouts.size])
                            true
                        }
                        ShowcaseTvKeys.isPrevModeKey(key) -> {
                            onSelectLayout(layouts[(config.layout.ordinal - 1 + layouts.size) % layouts.size])
                            true
                        }
                        else -> false
                    }
                },
    ) {
        if (!chrome.stageOnly) {
            StudioControlsParts.LayoutBar(
                activeLayout = config.layout,
                useCanonicalTags = !chrome.controlsOpen,
                onSelectLayout = onSelectLayout,
            )
            StudioControlsParts.ConfigSummaryStrip(config = config)
        }
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .semantics { testTag = "custom:stage" },
        ) {
            when {
                chrome.loadState == FeedLoadState.ERROR -> {
                    CoastalErrorState(message = "Studio preview failed to load.", onRetry = onRestoreReady)
                }
                chrome.loadState == FeedLoadState.EMPTY || plates.isEmpty() -> {
                    CoastalEmptyState(message = "No coastal plates available for preview.", onRestore = onRestoreReady)
                }
                chrome.engine == ShowcaseEngine.PARCHMENT_NATIVE -> StudioNativeStage(config, plates)
                chrome.engine == ShowcaseEngine.PARCHMENT_VIEW -> StudioViewStage(config, plates)
                else -> StudioFoundationStage(config, plates)
            }
        }
    }
}

@Composable
private fun StudioNativeStage(
    config: CustomStudioConfig,
    plates: CoastalPlateList,
) {
    val linear =
        StudioLinearStates(
            verticalList = rememberParchmentState(),
            horizontalList = rememberParchmentState(),
            grid = rememberParchmentState(),
            masonry = rememberParchmentState(),
            justified = rememberParchmentState(),
        )
    val spatial =
        StudioSpatialStates(
            verticalPattern = rememberParchmentState(),
            horizontalPattern = rememberParchmentState(),
            carousel = rememberParchmentState(),
            pager = rememberParchmentState(),
        )
    val states = remember(linear, spatial) { StudioNativeStates(linear, spatial) }
    val activeState = states.activeFor(config)
    val snapAlignment = StudioConfigOps.toSnapAlignment(config.snap)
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

@Composable
private fun StudioViewStage(
    config: CustomStudioConfig,
    plates: CoastalPlateList,
) {
    val store = rememberShelfStateStore()
    val listController = rememberParchmentListController(store)
    val shelfController = rememberParchmentShelfController(store)
    val gridController = rememberParchmentGridController(store)
    val masonryController = rememberParchmentMasonryGridController(store)
    val justifiedController = rememberParchmentJustifiedGridController(store)
    val patternController = rememberParchmentPatternGridController(store)
    val patternLayout = remember { buildPhotoViewLayout() }
    val justifiedRowPx = with(LocalDensity.current) { STUDIO_JUSTIFIED_ROW_DP.dp.roundToPx().coerceAtLeast(1) }
    val snapAlignment = StudioConfigOps.toSnapAlignment(config.snap)
    val adapters = StudioViewParts.rememberAdapters(plates, config.spacingDp / 2)

    LaunchedEffect(snapAlignment, listController, gridController, patternController) {
        listController.setSnapAlignment(snapAlignment)
        gridController.setSnapAlignment(snapAlignment)
        patternController.setSnapAlignment(snapAlignment)
    }

    when (config.layout) {
        CustomStudioLayout.LIST -> StudioViewParts.ListOrShelf(config, adapters, listController, shelfController)
        CustomStudioLayout.GRID ->
            ParchmentGrid(STUDIO_VIEW_GRID_ID, adapters.grid, config.columns, gridController, Modifier.fillMaxSize())
        CustomStudioLayout.MASONRY ->
            ParchmentMasonryGrid(
                STUDIO_VIEW_MASONRY_ID,
                adapters.flexible,
                config.columns,
                masonryController,
                Modifier.fillMaxSize(),
            )
        CustomStudioLayout.JUSTIFIED ->
            ParchmentJustifiedGrid(
                STUDIO_VIEW_JUSTIFIED_ID,
                adapters.flexible,
                justifiedRowPx,
                justifiedController,
                Modifier.fillMaxSize(),
            )
        CustomStudioLayout.PATTERN ->
            ParchmentPatternGrid(
                STUDIO_VIEW_PATTERN_ID,
                adapters.flexible,
                patternLayout,
                patternController,
                Modifier.fillMaxSize(),
            )
        CustomStudioLayout.CAROUSEL, CustomStudioLayout.PAGER ->
            StudioViewParts.Carousel(config, adapters.flexible)
    }
}

@Composable
private fun StudioFoundationStage(
    config: CustomStudioConfig,
    plates: CoastalPlateList,
) {
    val tokens = LocalCoastalTokens.current
    val pad = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm)
    val isHorizontal = config.orientation == CustomStudioOrientation.HORIZONTAL

    when {
        config.layout == CustomStudioLayout.MASONRY -> StudioFoundationParts.Masonry(config, plates, pad)
        config.layout == CustomStudioLayout.GRID ||
            config.layout == CustomStudioLayout.PATTERN ||
            config.layout == CustomStudioLayout.JUSTIFIED -> StudioFoundationParts.Grid(config, plates, pad)
        isHorizontal -> StudioFoundationParts.HorizontalRow(config, plates, pad)
        else -> StudioFoundationParts.VerticalColumn(config, plates, pad)
    }
}

@Immutable
private object StudioFoundationParts {
    @Composable
    fun Masonry(
        config: CustomStudioConfig,
        plates: CoastalPlateList,
        pad: PaddingValues,
    ) {
        val spacing = config.spacingDp.dp
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(config.columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = pad,
            reverseLayout = config.reverseLayout,
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalItemSpacing = spacing,
        ) {
            items(items = plates.items, key = { it.id }, contentType = { STUDIO_PLATE_CONTENT_TYPE }) { plate ->
                StudioPlateCard(plate = plate, modifier = Modifier.aspectRatio(plate.aspectRatio))
            }
        }
    }

    @Composable
    fun Grid(
        config: CustomStudioConfig,
        plates: CoastalPlateList,
        pad: PaddingValues,
    ) {
        val spacing = config.spacingDp.dp
        LazyVerticalGrid(
            columns = GridCells.Fixed(config.columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = pad,
            reverseLayout = config.reverseLayout,
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            items(items = plates.items, key = { it.id }, contentType = { STUDIO_PLATE_CONTENT_TYPE }) { plate ->
                StudioPlateCard(plate = plate, modifier = Modifier.height(STUDIO_GRID_CARD_HEIGHT_DP.dp))
            }
        }
    }

    @Composable
    fun HorizontalRow(
        config: CustomStudioConfig,
        plates: CoastalPlateList,
        pad: PaddingValues,
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().height(STUDIO_SHELF_CARD_HEIGHT_DP.dp),
                contentPadding = pad,
                reverseLayout = config.reverseLayout,
                horizontalArrangement = Arrangement.spacedBy(config.spacingDp.dp),
            ) {
                itemsIndexed(
                    items = plates.items,
                    key = { _, plate -> plate.id },
                    contentType = { _, _ -> STUDIO_PLATE_CONTENT_TYPE },
                ) { _, plate ->
                    val cardMod =
                        Modifier
                            .width(STUDIO_SHELF_CARD_WIDTH_DP.dp)
                            .height(STUDIO_SHELF_CARD_HEIGHT_DP.dp)
                    StudioPlateCard(plate = plate, modifier = cardMod)
                }
            }
        }
    }

    @Composable
    fun VerticalColumn(
        config: CustomStudioConfig,
        plates: CoastalPlateList,
        pad: PaddingValues,
    ) {
        val tokens = LocalCoastalTokens.current
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = pad,
            reverseLayout = config.reverseLayout,
            verticalArrangement = Arrangement.spacedBy(config.spacingDp.dp),
        ) {
            itemsIndexed(
                items = plates.items,
                key = { _, plate -> plate.id },
                contentType = { _, _ -> STUDIO_PLATE_CONTENT_TYPE },
            ) { idx, plate ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    StudioPlateCard(
                        plate = plate,
                        modifier = Modifier.fillMaxWidth().height(STUDIO_LIST_CARD_HEIGHT_DP.dp),
                    )
                    if (config.showDividers && idx < plates.size - 1) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = tokens.spacing.xs)
                                    .height(STUDIO_DIVIDER_STROKE_DP.dp)
                                    .background(tokens.colors.surfaces.outline),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioPlateCard(
    plate: CoastalPlateSpec,
    modifier: Modifier = Modifier,
    fadeCaptionWithMask: Boolean = false,
    artworkModifier: Modifier = Modifier,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val fadeMod = if (fadeCaptionWithMask) Modifier.maskClipFade() else Modifier

    Box(
        modifier =
            modifier
                .coastalTvFocusable(
                    cornerRadius = tokens.spacing.cardRadius,
                    makeFocusable = true,
                    scaleOnFocus = !fadeCaptionWithMask,
                ).clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card)
                .semantics(mergeDescendants = true) { testTag = "custom:plate_${plate.id}" },
    ) {
        CoastalArtworkCanvas(plate.artworkRes, plate.framing, Modifier.matchParentSize().then(artworkModifier))
        CoastalBadgePill(
            label = plate.indexLabel,
            background =
                tokens.colors.surfaces.canvas
                    .copy(alpha = STUDIO_BADGE_ALPHA),
            textColor = tokens.colors.ink.accent,
            borderColor = tokens.colors.surfaces.outline,
            modifier = Modifier.align(Alignment.TopStart).then(fadeMod).padding(tokens.spacing.sm),
        )
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .then(fadeMod)
                    .background(tokens.colors.semantic.scrimBrush)
                    .padding(tokens.spacing.md, STUDIO_SCRIM_TOP_DP.dp, tokens.spacing.md, tokens.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            BasicText(
                text = plate.title,
                style = typography.cardTitle.copy(color = Color.White),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = plate.note,
                style = typography.caption.copy(color = tokens.colors.ink.muted),
                maxLines = STUDIO_MAX_NOTE_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Immutable
private object StudioControlsParts {
    @Composable
    fun LayoutBar(
        activeLayout: CustomStudioLayout,
        useCanonicalTags: Boolean,
        onSelectLayout: (CustomStudioLayout) -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LayoutChips(activeLayout, useCanonicalTags, onSelectLayout)
        }
    }

    @Composable
    fun ConfigSummaryStrip(config: CustomStudioConfig) {
        val tokens = LocalCoastalTokens.current
        val snapLabel =
            when (config.snap) {
                CustomStudioSnap.NONE -> "FREE SCROLL"
                CustomStudioSnap.START -> "START SNAP"
                CustomStudioSnap.CENTER -> "CENTER SNAP"
                CustomStudioSnap.END -> "END SNAP"
            }
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = tokens.spacing.lg, vertical = tokens.spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            CoastalBadgePill(label = config.orientation.label.uppercase())
            CoastalBadgePill(label = if (config.circular) "CIRCULAR" else "FINITE")
            CoastalBadgePill(label = snapLabel)
            CoastalBadgePill(label = "${config.columns} COLS")
            CoastalBadgePill(label = "${config.spacingDp}DP GAP")
            if (config.reverseLayout) CoastalBadgePill(label = "REVERSED")
            if (config.showDividers) CoastalBadgePill(label = "DIVIDERS")
            if (config.reducedMotion) CoastalBadgePill(label = "REDUCED MOTION")
        }
    }

    @Composable
    fun ControlsContent(
        config: CustomStudioConfig,
        callbacks: StudioControlCallbacks,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current

        Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.md)) {
            Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
                BasicText(text = "LAYOUT", style = typography.eyebrow)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                ) {
                    LayoutChips(config.layout, useCanonicalTags = true, onSelectLayout = callbacks.onSelectLayout)
                }
            }
            BehaviorChips(config, callbacks)
        }
    }

    @Composable
    private fun LayoutChips(
        activeLayout: CustomStudioLayout,
        useCanonicalTags: Boolean,
        onSelectLayout: (CustomStudioLayout) -> Unit,
    ) {
        val prefix = if (useCanonicalTags) "custom:layout_" else "custom:stage_layout_"
        for (candidate in CustomStudioLayout.entries) {
            CoastalChip(
                label = candidate.label,
                selected = activeLayout == candidate,
                tag = "$prefix${candidate.code}",
                onClick = { onSelectLayout(candidate) },
            )
        }
    }

    @Composable
    private fun BehaviorChips(
        config: CustomStudioConfig,
        callbacks: StudioControlCallbacks,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current

        Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
            BasicText(text = "BEHAVIOR & SPACING", style = typography.eyebrow)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            ) {
                AxisAndSnapChips(config, callbacks)
                OptionToggleChips(config, callbacks)
            }
        }
    }

    @Composable
    private fun AxisAndSnapChips(
        config: CustomStudioConfig,
        callbacks: StudioControlCallbacks,
    ) {
        val isHorizontal = config.orientation == CustomStudioOrientation.HORIZONTAL
        CoastalChip(
            label = if (isHorizontal) "Axis: Horizontal" else "Axis: Vertical",
            selected = isHorizontal,
            tag = "custom:axis_toggle",
            onClick = callbacks.onToggleAxis,
        )
        CoastalChip(
            label = if (config.circular) "Wrap: Circular" else "Wrap: Finite",
            selected = config.circular,
            tag = "custom:circular_toggle",
            onClick = callbacks.onToggleCircular,
        )
        CoastalChip(
            label = "Snap: ${config.snap.label}",
            selected = config.snap == CustomStudioSnap.CENTER,
            tag = "custom:snap_toggle",
            onClick = callbacks.onToggleSnap,
        )
        CoastalChip(
            label = "Snap: Start",
            selected = config.snap == CustomStudioSnap.START,
            tag = "custom:snap_start",
            onClick = { callbacks.onSelectSnap(CustomStudioSnap.START) },
        )
        CoastalChip(
            label = "Snap: End",
            selected = config.snap == CustomStudioSnap.END,
            tag = "custom:snap_end",
            onClick = { callbacks.onSelectSnap(CustomStudioSnap.END) },
        )
    }

    @Composable
    private fun OptionToggleChips(
        config: CustomStudioConfig,
        callbacks: StudioControlCallbacks,
    ) {
        CoastalChip(
            label = "Cols: ${config.columns}",
            selected = config.columns != CUSTOM_STUDIO_DEFAULT_COLUMNS,
            tag = "custom:columns_toggle",
            onClick = callbacks.onCycleColumns,
        )
        CoastalChip(
            label = "Spacing: ${config.spacingDp}dp",
            selected = config.spacingDp > 0,
            tag = "custom:spacing_toggle",
            onClick = callbacks.onCycleSpacing,
        )
        CoastalChip(
            label = "Reverse",
            selected = config.reverseLayout,
            tag = "custom:reverse_toggle",
            onClick = callbacks.onToggleReverse,
        )
        CoastalChip(
            label = "Dividers",
            selected = config.showDividers,
            tag = "custom:dividers_toggle",
            onClick = callbacks.onToggleDividers,
        )
        CoastalChip(
            label = "Reduced Motion",
            selected = config.reducedMotion,
            tag = "custom:reduced_motion_toggle",
            onClick = callbacks.onToggleReducedMotion,
        )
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

        LaunchedEffect(state, plates, artworkCache, density) {
            val extentPx = with(density) { STUDIO_PREWARM_EXTENT_DP.dp.roundToPx() }
            val observer =
                ParchmentWorkingRangeObserver { entered, _, _ ->
                    if (artworkCache != null) {
                        prewarmEnteredPlates(artworkCache, plates, entered, extentPx)
                    }
                }
            state.prefetchConfig = ParchmentPrefetchConfig(STUDIO_PREFETCH_LOOKAHEAD, observer)
        }
    }

    @Composable
    fun ListOrShelf(
        state: ParchmentState,
        config: CustomStudioConfig,
        plates: CoastalPlateList,
        flingBehavior: FlingBehavior,
    ) {
        if (config.orientation == CustomStudioOrientation.VERTICAL) {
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
        config: CustomStudioConfig,
        plates: CoastalPlateList,
        flingBehavior: FlingBehavior,
    ) {
        val tokens = LocalCoastalTokens.current
        val density = LocalDensity.current
        val pad = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm)
        val heightPx = with(density) { STUDIO_LIST_CARD_HEIGHT_DP.dp.roundToPx().coerceAtLeast(1) }
        val provider = remember(heightPx) { StudioExtentProvider(heightPx) }
        val dividerDecoration = rememberDividerDecoration(config.showDividers, horizontal = false)

        LazyParchmentList(
            modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
            state = state,
            contentPadding = pad,
            reverseLayout = config.reverseLayout,
            spacing = config.spacingDp.dp,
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
                    modifier = Modifier.fillMaxWidth().height(STUDIO_LIST_CARD_HEIGHT_DP.dp),
                    artworkModifier = parallaxMod,
                )
            }
        }
    }

    @Composable
    private fun HorizontalShelf(
        state: ParchmentState,
        config: CustomStudioConfig,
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
                        .height(STUDIO_SHELF_CARD_HEIGHT_DP.dp)
                        .parchmentFrameRate(state),
                state = state,
                contentPadding = pad,
                reverseLayout = config.reverseLayout,
                spacing = config.spacingDp.dp,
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
                            .height(STUDIO_SHELF_CARD_HEIGHT_DP.dp)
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
        config: CustomStudioConfig,
        plates: CoastalPlateList,
    ) {
        val tokens = LocalCoastalTokens.current
        val isVertical = config.orientation == CustomStudioOrientation.VERTICAL
        val parallax = if (config.reducedMotion) 0f else STUDIO_CAROUSEL_PARALLAX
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
                    Modifier.fillMaxWidth().height(STUDIO_CAROUSEL_HEIGHT_DP.dp).parchmentFrameRate(state)
                }
            LazyParchmentCarousel(
                modifier = carouselMod,
                preset = MaskedCarouselView.Preset.CENTERED_HERO,
                preferredCardWidth = STUDIO_CAROUSEL_CARD_DP.dp,
                state = state,
                spacing = config.spacingDp.dp,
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
        config: CustomStudioConfig,
        plates: CoastalPlateList,
    ) {
        val tokens = LocalCoastalTokens.current
        val orientation =
            if (config.orientation == CustomStudioOrientation.VERTICAL) Orientation.Vertical else Orientation.Horizontal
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
                pageSpacing = config.spacingDp.dp,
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

@Immutable
private object StudioNativeGridParts {
    @Composable
    fun Grid(
        state: ParchmentState,
        config: CustomStudioConfig,
        plates: CoastalPlateList,
        flingBehavior: FlingBehavior,
    ) {
        val tokens = LocalCoastalTokens.current
        val spacing = config.spacingDp.dp
        LazyParchmentGrid(
            columns = ParchmentGridCells.Fixed(config.columns),
            modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
            state = state,
            contentPadding = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm),
            reverseLayout = config.reverseLayout,
            verticalSpacing = spacing,
            horizontalSpacing = spacing,
            flingBehavior = flingBehavior,
        ) {
            items(count = plates.size, key = { plates[it].id }, contentType = { STUDIO_PLATE_CONTENT_TYPE }) { idx ->
                StudioPlateCard(plate = plates[idx], modifier = Modifier.height(STUDIO_GRID_CARD_HEIGHT_DP.dp))
            }
        }
    }

    @Composable
    fun Masonry(
        state: ParchmentState,
        config: CustomStudioConfig,
        plates: CoastalPlateList,
        flingBehavior: FlingBehavior,
    ) {
        val tokens = LocalCoastalTokens.current
        val spacing = config.spacingDp.dp
        val ratios = remember(plates) { ItemAspectRatios { pos -> plates[pos].aspectRatio } }
        LazyParchmentMasonryGrid(
            columns = ParchmentGridCells.Fixed(config.columns),
            aspectRatios = ratios,
            modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
            state = state,
            contentPadding = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm),
            reverseLayout = config.reverseLayout,
            horizontalSpacing = spacing,
            verticalSpacing = spacing,
            flingBehavior = flingBehavior,
        ) {
            items(count = plates.size, key = { plates[it].id }, contentType = { STUDIO_PLATE_CONTENT_TYPE }) { idx ->
                StudioPlateCard(plate = plates[idx], modifier = Modifier.fillMaxSize())
            }
        }
    }

    @Composable
    fun Justified(
        state: ParchmentState,
        config: CustomStudioConfig,
        plates: CoastalPlateList,
        flingBehavior: FlingBehavior,
    ) {
        val tokens = LocalCoastalTokens.current
        val ratios = remember(plates) { ItemAspectRatios { pos -> plates[pos].aspectRatio } }
        LazyParchmentJustifiedGrid(
            targetRowHeight = STUDIO_JUSTIFIED_ROW_DP.dp,
            aspectRatios = ratios,
            modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
            state = state,
            contentPadding = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm),
            reverseLayout = config.reverseLayout,
            spacing = config.spacingDp.dp,
            flingBehavior = flingBehavior,
        ) {
            items(count = plates.size, key = { plates[it].id }, contentType = { STUDIO_PLATE_CONTENT_TYPE }) { idx ->
                StudioPlateCard(plate = plates[idx], modifier = Modifier.fillMaxSize())
            }
        }
    }

    @Composable
    fun Pattern(
        state: ParchmentState,
        config: CustomStudioConfig,
        plates: CoastalPlateList,
        flingBehavior: FlingBehavior,
    ) {
        val tokens = LocalCoastalTokens.current
        val spacing = config.spacingDp.dp
        val pad = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm)
        val verticalPattern = remember { buildPhotoPattern() }
        val horizontalPattern = remember { StudioConfigOps.buildHorizontalPattern() }

        if (config.orientation == CustomStudioOrientation.VERTICAL) {
            LazyParchmentPattern(
                pattern = verticalPattern,
                modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
                state = state,
                contentPadding = pad,
                spacing = spacing,
                circular = config.circular,
                flingBehavior = flingBehavior,
            ) {
                items(
                    count = plates.size,
                    key = { plates[it].id },
                    contentType = { STUDIO_PLATE_CONTENT_TYPE },
                ) { idx ->
                    StudioPlateCard(plate = plates[idx], modifier = Modifier.fillMaxSize())
                }
            }
        } else {
            LazyHorizontalParchmentPattern(
                pattern = horizontalPattern,
                modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
                state = state,
                contentPadding = pad,
                spacing = spacing,
                circular = config.circular,
                flingBehavior = flingBehavior,
            ) {
                items(
                    count = plates.size,
                    key = { plates[it].id },
                    contentType = { STUDIO_PLATE_CONTENT_TYPE },
                ) { idx ->
                    StudioPlateCard(plate = plates[idx], modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Immutable
private object StudioViewParts {
    @Composable
    fun rememberAdapters(
        plates: CoastalPlateList,
        insetDp: Int,
    ): StudioViewAdapters {
        val density = LocalDensity.current
        val artworkCache = LocalCoastalArtworkCache.current
        val listHeightPx = with(density) { STUDIO_LIST_CARD_HEIGHT_DP.dp.roundToPx() }
        val shelfWidthPx = with(density) { STUDIO_SHELF_CARD_WIDTH_DP.dp.roundToPx() }
        val shelfHeightPx = with(density) { STUDIO_SHELF_CARD_HEIGHT_DP.dp.roundToPx() }
        val gridHeightPx = with(density) { STUDIO_GRID_CARD_HEIGHT_DP.dp.roundToPx() }

        val listAdapter =
            remember(plates, insetDp, listHeightPx, artworkCache) {
                buildViewAdapter(plates, artworkCache, 0, listHeightPx, insetDp)
            }
        val shelfAdapter =
            remember(plates, insetDp, shelfWidthPx, shelfHeightPx, artworkCache) {
                buildViewAdapter(plates, artworkCache, shelfWidthPx, shelfHeightPx, insetDp)
            }
        val gridAdapter =
            remember(plates, insetDp, gridHeightPx, artworkCache) {
                buildViewAdapter(plates, artworkCache, 0, gridHeightPx, insetDp)
            }
        val flexibleAdapter =
            remember(plates, insetDp, artworkCache) {
                buildViewAdapter(plates, artworkCache, 0, 0, insetDp)
            }
        return remember(listAdapter, shelfAdapter, gridAdapter, flexibleAdapter) {
            StudioViewAdapters(listAdapter, shelfAdapter, gridAdapter, flexibleAdapter)
        }
    }

    @Composable
    fun ListOrShelf(
        config: CustomStudioConfig,
        adapters: StudioViewAdapters,
        listController: ParchmentListController,
        shelfController: ParchmentShelfController,
    ) {
        if (config.orientation == CustomStudioOrientation.VERTICAL) {
            ParchmentList(STUDIO_VIEW_LIST_ID, adapters.list, listController, Modifier.fillMaxSize())
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ParchmentShelf(
                    shelfId = STUDIO_VIEW_SHELF_ID,
                    adapter = adapters.shelf,
                    controller = shelfController,
                    modifier = Modifier.fillMaxWidth().height(STUDIO_SHELF_CARD_HEIGHT_DP.dp),
                )
            }
        }
    }

    @Composable
    fun Carousel(
        config: CustomStudioConfig,
        adapter: ShowcaseViewAdapter,
    ) {
        val tokens = LocalCoastalTokens.current
        if (LocalInspectionMode.current) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BasicText(text = "View Carousel Preview", style = LocalCoastalTypography.current.caption)
            }
            return
        }
        val density = LocalDensity.current
        val isVertical = config.orientation == CustomStudioOrientation.VERTICAL
        val preset =
            if (config.layout == CustomStudioLayout.PAGER) {
                MaskedCarouselView.Preset.FULL_SCREEN
            } else {
                MaskedCarouselView.Preset.CENTERED_HERO
            }
        val preferredWidthPx = with(density) { STUDIO_CAROUSEL_CARD_DP.dp.roundToPx().coerceAtLeast(1) }
        val cornerRadiusPx = with(density) { tokens.spacing.cardRadius.toPx() }
        val focalSnap = config.layout == CustomStudioLayout.PAGER || config.snap != CustomStudioSnap.NONE
        val parallax = if (config.reducedMotion) 0f else STUDIO_CAROUSEL_PARALLAX
        val carouselMod =
            if (isVertical || config.layout == CustomStudioLayout.PAGER) {
                Modifier.fillMaxSize().padding(horizontal = tokens.spacing.lg)
            } else {
                Modifier.fillMaxWidth().height(STUDIO_CAROUSEL_HEIGHT_DP.dp).padding(horizontal = tokens.spacing.lg)
            }
        AndroidView(
            factory = { context -> MaskedCarouselView<Adapter>(context) },
            modifier = carouselMod,
            onReset = { it.adapter = null },
            onRelease = { it.adapter = null },
            update = { view ->
                view.preset = preset
                view.preferredCardWidth = preferredWidthPx
                view.cardCornerRadius = cornerRadiusPx
                view.isVertical = isVertical
                view.isCircularScroll = config.circular
                view.isFocalSnapEnabled = focalSnap
                view.itemMaskParallaxFactor = parallax
                view.isTapToFocusEnabled = true
                if (view.adapter !== adapter) {
                    view.adapter = adapter
                }
            },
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
            fixedWidthPx = fixedWidthPx,
            fixedHeightPx = fixedHeightPx,
            horizontalInsetDp = insetDp,
            verticalInsetDp = insetDp,
        )
    }
}

@Immutable
private object StudioConfigOps {
    fun resolveLayout(code: String): CustomStudioLayout =
        CustomStudioLayout.entries.firstOrNull { it.code == code } ?: CustomStudioLayout.LIST

    fun resolveOrientation(code: String): CustomStudioOrientation =
        if (code == CustomStudioOrientation.HORIZONTAL.code) {
            CustomStudioOrientation.HORIZONTAL
        } else {
            CustomStudioOrientation.VERTICAL
        }

    fun resolveSnap(code: String): CustomStudioSnap {
        val matched = CustomStudioSnap.entries.firstOrNull { it.code == code }
        return matched ?: CustomStudioSnap.NONE
    }

    fun toggleOrientation(current: CustomStudioOrientation): CustomStudioOrientation =
        if (current == CustomStudioOrientation.VERTICAL) {
            CustomStudioOrientation.HORIZONTAL
        } else {
            CustomStudioOrientation.VERTICAL
        }

    fun toggleSnap(current: CustomStudioSnap): CustomStudioSnap =
        if (current == CustomStudioSnap.CENTER) CustomStudioSnap.NONE else CustomStudioSnap.CENTER

    fun nextColumns(current: Int): Int =
        when (current) {
            STUDIO_MIN_COLUMNS -> CUSTOM_STUDIO_DEFAULT_COLUMNS
            CUSTOM_STUDIO_DEFAULT_COLUMNS -> STUDIO_THREE_COLUMNS
            STUDIO_THREE_COLUMNS -> STUDIO_MAX_COLUMNS
            else -> STUDIO_MIN_COLUMNS
        }

    fun nextSpacing(current: Int): Int =
        when (current) {
            STUDIO_SPACING_NONE_DP -> STUDIO_SPACING_SM_DP
            STUDIO_SPACING_SM_DP -> STUDIO_SPACING_LG_DP
            else -> STUDIO_SPACING_NONE_DP
        }

    fun toSnapAlignment(snap: CustomStudioSnap): SnapAlignment? =
        when (snap) {
            CustomStudioSnap.START -> SnapAlignment.START
            CustomStudioSnap.CENTER -> SnapAlignment.CENTER
            CustomStudioSnap.END -> SnapAlignment.END
            CustomStudioSnap.NONE -> null
        }

    fun formatStatus(
        engine: ShowcaseEngine,
        config: CustomStudioConfig,
    ): String =
        "custom:${engine.code} layout=${config.layout.name.lowercase()} " +
            "axis=${config.orientation.name.lowercase()} circular=${config.circular} " +
            "snap=${config.snap.name.lowercase()} spacing=${config.spacingDp} " +
            "cols=${config.columns} rev=${config.reverseLayout} " +
            "div=${config.showDividers} reduced=${config.reducedMotion}"

    fun buildHorizontalPattern(): ParchmentPattern =
        parchmentPattern(orientation = Orientation.Horizontal) {
            group(
                GridPatternItemDefinition(0, 0, STUDIO_PATTERN_SPAN, STUDIO_PATTERN_SPAN),
                GridPatternItemDefinition(0, STUDIO_PATTERN_SPAN, 1, 1),
                GridPatternItemDefinition(1, STUDIO_PATTERN_SPAN, 1, 1),
            )
        }
}
