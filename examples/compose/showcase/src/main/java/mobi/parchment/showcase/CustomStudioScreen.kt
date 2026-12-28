// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.view.ViewGroup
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.CarouselStyle
import mobi.parchment.compose.ParchmentCarousel
import mobi.parchment.compose.ParchmentCarouselController
import mobi.parchment.compose.ParchmentGrid
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.ParchmentListController
import mobi.parchment.compose.ParchmentPatternGrid
import mobi.parchment.compose.ParchmentShelf
import mobi.parchment.compose.ParchmentShelfController
import mobi.parchment.compose.lazy.LazyHorizontalParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentIndicatorColors
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentPageIndicator
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.maskClipFade
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.parchmentImageParallax
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.compose.lazy.rememberParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberParchmentCarouselController
import mobi.parchment.compose.rememberParchmentGridController
import mobi.parchment.compose.rememberParchmentListController
import mobi.parchment.compose.rememberParchmentPatternGridController
import mobi.parchment.compose.rememberParchmentShelfController
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

private const val STUDIO_SPACING_NONE_DP: Int = 0
private const val STUDIO_SPACING_SM_DP: Int = 8
private const val STUDIO_SPACING_LG_DP: Int = 16
private const val STUDIO_LIST_CARD_HEIGHT_DP: Int = 164
private const val STUDIO_SHELF_CARD_WIDTH_DP: Int = 220
private const val STUDIO_SHELF_CARD_HEIGHT_DP: Int = 240
private const val STUDIO_GRID_CARD_HEIGHT_DP: Int = 148
private const val STUDIO_CAROUSEL_CARD_DP: Int = 228
private const val STUDIO_CAROUSEL_HEIGHT_DP: Int = 256
private const val STUDIO_CAROUSEL_PARALLAX: Float = 0.5f
private const val STUDIO_PATTERN_SPAN: Int = 2
private const val STUDIO_SCRIM_TOP_DP: Int = 36
private const val STUDIO_BADGE_ALPHA: Float = 0.85f
private const val STUDIO_PREFETCH_LOOKAHEAD: Int = 4
private const val STUDIO_PREWARM_EXTENT_DP: Int = 220
private const val STUDIO_MAX_NOTE_LINES: Int = 2
private const val STUDIO_VIEW_LIST_ID: Long = 701L
private const val STUDIO_VIEW_SHELF_ID: Long = 702L
private const val STUDIO_VIEW_GRID_ID: Long = 703L
private const val STUDIO_VIEW_PATTERN_ID: Long = 704L
private const val STUDIO_VIEW_CAROUSEL_ID: Long = 705L
private const val STUDIO_PLATE_CONTENT_TYPE: String = "studio_plate"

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
private class StudioNativeStates(
    val verticalList: ParchmentState,
    val horizontalList: ParchmentState,
    val grid: ParchmentState,
    val verticalPattern: ParchmentState,
    val horizontalPattern: ParchmentState,
    val carousel: ParchmentState,
) {
    fun activeFor(config: CustomStudioConfig): ParchmentState =
        when (config.layout) {
            CustomStudioLayout.LIST ->
                if (config.orientation == CustomStudioOrientation.VERTICAL) verticalList else horizontalList
            CustomStudioLayout.GRID -> grid
            CustomStudioLayout.PATTERN ->
                if (config.orientation == CustomStudioOrientation.VERTICAL) verticalPattern else horizontalPattern
            else -> carousel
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
    var spacingDp by rememberSaveable { mutableIntStateOf(STUDIO_SPACING_SM_DP) }

    val plates = remember { buildCoastalPlates() }
    val config =
        CustomStudioConfig(
            layout = StudioConfigOps.resolveLayout(layoutCode),
            orientation = StudioConfigOps.resolveOrientation(axisCode),
            snap = StudioConfigOps.resolveSnap(snapCode),
            columns = CUSTOM_STUDIO_DEFAULT_COLUMNS,
            spacingDp = spacingDp,
            circular = circular,
        )

    ShowcaseStageScaffold(
        chrome = chrome,
        callbacks = callbacks,
        statusTag = "custom:status",
        statusProvider = { StudioConfigOps.formatStatus(chrome.engine, config) },
        controlsContent = {
            StudioControlsParts.ControlsContent(
                config = config,
                onSelectLayout = { layoutCode = it.code },
                onToggleAxis = { axisCode = StudioConfigOps.toggleOrientation(config.orientation).code },
                onToggleCircular = { circular = !circular },
                onToggleSnap = { snapCode = StudioConfigOps.toggleSnap(config.snap).code },
                onCycleSpacing = { spacingDp = StudioConfigOps.nextSpacing(spacingDp) },
            )
        },
    ) {
        StudioStageBody(
            chrome = chrome,
            config = config,
            plates = plates,
            onSelectLayout = { layoutCode = it.code },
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
    Column(modifier = Modifier.fillMaxSize()) {
        StudioControlsParts.LayoutBar(
            activeLayout = config.layout,
            useCanonicalTags = !chrome.controlsOpen,
            onSelectLayout = onSelectLayout,
        )
        StudioControlsParts.ConfigSummaryStrip(config = config)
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
    val verticalList = rememberParchmentState()
    val horizontalList = rememberParchmentState()
    val gridState = rememberParchmentState()
    val verticalPattern = rememberParchmentState()
    val horizontalPattern = rememberParchmentState()
    val carouselState = rememberParchmentState()
    val states =
        remember(verticalList, horizontalList, gridState, verticalPattern, horizontalPattern, carouselState) {
            StudioNativeStates(
                verticalList = verticalList,
                horizontalList = horizontalList,
                grid = gridState,
                verticalPattern = verticalPattern,
                horizontalPattern = horizontalPattern,
                carousel = carouselState,
            )
        }
    val activeState = states.activeFor(config)
    val snapFling =
        if (config.snap == CustomStudioSnap.CENTER) {
            rememberParchmentSnapFlingBehavior(activeState, SnapAlignment.CENTER)
        } else {
            ScrollableDefaults.flingBehavior()
        }

    StudioNativeParts.PrefetchEffect(state = activeState, plates = plates)

    when (config.layout) {
        CustomStudioLayout.LIST -> StudioNativeParts.ListOrShelf(activeState, config, plates, snapFling)
        CustomStudioLayout.GRID -> StudioNativeParts.Grid(activeState, config, plates, snapFling)
        CustomStudioLayout.PATTERN -> StudioNativeParts.Pattern(activeState, config, plates, snapFling)
        else -> StudioNativeParts.Carousel(activeState, config, plates)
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
    val patternController = rememberParchmentPatternGridController(store)
    val carouselController = rememberParchmentCarouselController(store)
    val patternLayout = remember { buildPhotoViewLayout() }
    val snapAlignment = StudioConfigOps.toSnapAlignment(config.snap)
    val adapters = StudioViewParts.rememberAdapters(plates, config.spacingDp / 2)

    LaunchedEffect(snapAlignment, listController, gridController, patternController) {
        listController.setSnapAlignment(snapAlignment)
        gridController.setSnapAlignment(snapAlignment)
        patternController.setSnapAlignment(snapAlignment)
    }

    when (config.layout) {
        CustomStudioLayout.LIST ->
            StudioViewParts.ListOrShelf(config, adapters, listController, shelfController)
        CustomStudioLayout.GRID ->
            ParchmentGrid(
                STUDIO_VIEW_GRID_ID,
                adapters.grid,
                config.columns,
                gridController,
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
        else ->
            StudioViewParts.Carousel(config, adapters.flexible, carouselController)
    }
}

@Composable
private fun StudioFoundationStage(
    config: CustomStudioConfig,
    plates: CoastalPlateList,
) {
    val tokens = LocalCoastalTokens.current
    val spacing = config.spacingDp.dp
    val pad = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm)
    val isHorizontal = config.orientation == CustomStudioOrientation.HORIZONTAL

    when {
        config.layout == CustomStudioLayout.GRID || config.layout == CustomStudioLayout.PATTERN -> {
            LazyVerticalGrid(
                columns = GridCells.Fixed(config.columns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = pad,
                horizontalArrangement = Arrangement.spacedBy(spacing),
                verticalArrangement = Arrangement.spacedBy(spacing),
            ) {
                items(items = plates.items, key = { it.id }, contentType = { STUDIO_PLATE_CONTENT_TYPE }) { plate ->
                    StudioPlateCard(plate = plate, modifier = Modifier.height(STUDIO_GRID_CARD_HEIGHT_DP.dp))
                }
            }
        }
        isHorizontal -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth().height(STUDIO_SHELF_CARD_HEIGHT_DP.dp),
                    contentPadding = pad,
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                ) {
                    items(items = plates.items, key = { it.id }, contentType = { STUDIO_PLATE_CONTENT_TYPE }) { plate ->
                        val cardMod =
                            Modifier
                                .width(STUDIO_SHELF_CARD_WIDTH_DP.dp)
                                .height(STUDIO_SHELF_CARD_HEIGHT_DP.dp)
                        StudioPlateCard(plate = plate, modifier = cardMod)
                    }
                }
            }
        }
        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = pad,
                verticalArrangement = Arrangement.spacedBy(spacing),
            ) {
                items(items = plates.items, key = { it.id }, contentType = { STUDIO_PLATE_CONTENT_TYPE }) { plate ->
                    val cardMod = Modifier.fillMaxWidth().height(STUDIO_LIST_CARD_HEIGHT_DP.dp)
                    StudioPlateCard(plate = plate, modifier = cardMod)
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
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card),
    ) {
        CoastalArtworkCanvas(
            resId = plate.artworkRes,
            framing = plate.framing,
            modifier = Modifier.matchParentSize().then(artworkModifier),
        )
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
                    .padding(
                        start = tokens.spacing.md,
                        top = STUDIO_SCRIM_TOP_DP.dp,
                        end = tokens.spacing.md,
                        bottom = tokens.spacing.sm,
                    ),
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
            CoastalBadgePill(label = if (config.snap == CustomStudioSnap.CENTER) "CENTER SNAP" else "FREE SCROLL")
            CoastalBadgePill(label = "${config.spacingDp}DP GAP")
        }
    }

    @Composable
    fun ControlsContent(
        config: CustomStudioConfig,
        onSelectLayout: (CustomStudioLayout) -> Unit,
        onToggleAxis: () -> Unit,
        onToggleCircular: () -> Unit,
        onToggleSnap: () -> Unit,
        onCycleSpacing: () -> Unit,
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
                    LayoutChips(config.layout, useCanonicalTags = true, onSelectLayout = onSelectLayout)
                }
            }
            BehaviorChips(config, onToggleAxis, onToggleCircular, onToggleSnap, onCycleSpacing)
        }
    }

    @Composable
    private fun LayoutChips(
        activeLayout: CustomStudioLayout,
        useCanonicalTags: Boolean,
        onSelectLayout: (CustomStudioLayout) -> Unit,
    ) {
        val prefix = if (useCanonicalTags) "custom:layout_" else "custom:stage_layout_"
        CoastalChip("List", selected = activeLayout == CustomStudioLayout.LIST, tag = "${prefix}list") {
            onSelectLayout(CustomStudioLayout.LIST)
        }
        CoastalChip("Grid", selected = activeLayout == CustomStudioLayout.GRID, tag = "${prefix}grid") {
            onSelectLayout(CustomStudioLayout.GRID)
        }
        CoastalChip("Pattern", selected = activeLayout == CustomStudioLayout.PATTERN, tag = "${prefix}pattern") {
            onSelectLayout(CustomStudioLayout.PATTERN)
        }
        CoastalChip("Carousel", selected = activeLayout == CustomStudioLayout.CAROUSEL, tag = "${prefix}carousel") {
            onSelectLayout(CustomStudioLayout.CAROUSEL)
        }
    }

    @Composable
    private fun BehaviorChips(
        config: CustomStudioConfig,
        onToggleAxis: () -> Unit,
        onToggleCircular: () -> Unit,
        onToggleSnap: () -> Unit,
        onCycleSpacing: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val isHorizontal = config.orientation == CustomStudioOrientation.HORIZONTAL
        val isCenterSnap = config.snap == CustomStudioSnap.CENTER

        Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
            BasicText(text = "BEHAVIOR & SPACING", style = typography.eyebrow)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            ) {
                CoastalChip(
                    label = if (isHorizontal) "Axis: Horizontal" else "Axis: Vertical",
                    selected = isHorizontal,
                    tag = "custom:axis_toggle",
                    onClick = onToggleAxis,
                )
                CoastalChip(
                    label = if (config.circular) "Wrap: Circular" else "Wrap: Finite",
                    selected = config.circular,
                    tag = "custom:circular_toggle",
                    onClick = onToggleCircular,
                )
                CoastalChip(
                    label = if (isCenterSnap) "Snap: Center" else "Snap: Free",
                    selected = isCenterSnap,
                    tag = "custom:snap_toggle",
                    onClick = onToggleSnap,
                )
                CoastalChip(
                    label = "Spacing: ${config.spacingDp}dp",
                    selected = config.spacingDp > 0,
                    tag = "custom:spacing_toggle",
                    onClick = onCycleSpacing,
                )
            }
        }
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

        LazyParchmentList(
            modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
            state = state,
            contentPadding = pad,
            spacing = config.spacingDp.dp,
            extentProvider = provider,
            circular = config.circular,
            flingBehavior = flingBehavior,
        ) {
            items(
                count = plates.size,
                key = { plates[it].id },
                contentType = { STUDIO_PLATE_CONTENT_TYPE },
            ) { idx ->
                StudioPlateCard(
                    plate = plates[idx],
                    modifier = Modifier.fillMaxWidth().height(STUDIO_LIST_CARD_HEIGHT_DP.dp),
                    artworkModifier = Modifier.parchmentImageParallax(state, idx),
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

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            LazyParchmentShelf(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(STUDIO_SHELF_CARD_HEIGHT_DP.dp)
                        .parchmentFrameRate(state),
                state = state,
                contentPadding = pad,
                spacing = config.spacingDp.dp,
                extentProvider = provider,
                circular = config.circular,
                flingBehavior = flingBehavior,
            ) {
                items(
                    count = plates.size,
                    key = { plates[it].id },
                    contentType = { STUDIO_PLATE_CONTENT_TYPE },
                ) { idx ->
                    val cardMod =
                        Modifier
                            .width(STUDIO_SHELF_CARD_WIDTH_DP.dp)
                            .height(STUDIO_SHELF_CARD_HEIGHT_DP.dp)
                    StudioPlateCard(
                        plate = plates[idx],
                        modifier = cardMod,
                        artworkModifier = Modifier.parchmentImageParallax(state, idx),
                    )
                }
            }
        }
    }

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

    @Composable
    fun Carousel(
        state: ParchmentState,
        config: CustomStudioConfig,
        plates: CoastalPlateList,
    ) {
        val tokens = LocalCoastalTokens.current
        val isVertical = config.orientation == CustomStudioOrientation.VERTICAL
        val options =
            remember(isVertical, config.circular) {
                ParchmentCarouselOptions(
                    orientation = if (isVertical) Orientation.Vertical else Orientation.Horizontal,
                    circular = config.circular,
                    itemMaskParallaxFactor = STUDIO_CAROUSEL_PARALLAX,
                    tapToFocus = true,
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
                StudioConfigOps.buildViewAdapter(plates, artworkCache, 0, listHeightPx, insetDp)
            }
        val shelfAdapter =
            remember(plates, insetDp, shelfWidthPx, shelfHeightPx, artworkCache) {
                StudioConfigOps.buildViewAdapter(plates, artworkCache, shelfWidthPx, shelfHeightPx, insetDp)
            }
        val gridAdapter =
            remember(plates, insetDp, gridHeightPx, artworkCache) {
                StudioConfigOps.buildViewAdapter(plates, artworkCache, 0, gridHeightPx, insetDp)
            }
        val flexibleAdapter =
            remember(plates, insetDp, artworkCache) {
                StudioConfigOps.buildViewAdapter(plates, artworkCache, 0, 0, insetDp)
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
        controller: ParchmentCarouselController,
    ) {
        val tokens = LocalCoastalTokens.current
        val density = LocalDensity.current
        val isVertical = config.orientation == CustomStudioOrientation.VERTICAL
        val style =
            CarouselStyle(
                preset = MaskedCarouselView.Preset.CENTERED_HERO,
                preferredCardWidthPx = with(density) { STUDIO_CAROUSEL_CARD_DP.dp.roundToPx() },
                cornerRadiusPx = with(density) { tokens.spacing.cardRadius.toPx() },
                isVertical = isVertical,
                isCircular = config.circular,
                itemMaskParallaxFactor = STUDIO_CAROUSEL_PARALLAX,
                tapToFocus = true,
            )
        val carouselMod =
            if (isVertical) {
                Modifier.fillMaxSize().padding(horizontal = tokens.spacing.lg)
            } else {
                Modifier.fillMaxWidth().height(STUDIO_CAROUSEL_HEIGHT_DP.dp).padding(horizontal = tokens.spacing.lg)
            }
        ParchmentCarousel(STUDIO_VIEW_CAROUSEL_ID, adapter, style, controller, carouselMod)
    }
}

@Immutable
private object StudioConfigOps {
    fun resolveLayout(code: String): CustomStudioLayout =
        when (code) {
            CustomStudioLayout.GRID.code -> CustomStudioLayout.GRID
            CustomStudioLayout.PATTERN.code -> CustomStudioLayout.PATTERN
            CustomStudioLayout.CAROUSEL.code -> CustomStudioLayout.CAROUSEL
            else -> CustomStudioLayout.LIST
        }

    fun resolveOrientation(code: String): CustomStudioOrientation =
        if (code == CustomStudioOrientation.HORIZONTAL.code) {
            CustomStudioOrientation.HORIZONTAL
        } else {
            CustomStudioOrientation.VERTICAL
        }

    fun resolveSnap(code: String): CustomStudioSnap =
        if (code == CustomStudioSnap.CENTER.code) CustomStudioSnap.CENTER else CustomStudioSnap.NONE

    fun toggleOrientation(current: CustomStudioOrientation): CustomStudioOrientation =
        if (current == CustomStudioOrientation.VERTICAL) {
            CustomStudioOrientation.HORIZONTAL
        } else {
            CustomStudioOrientation.VERTICAL
        }

    fun toggleSnap(current: CustomStudioSnap): CustomStudioSnap =
        if (current == CustomStudioSnap.CENTER) CustomStudioSnap.NONE else CustomStudioSnap.CENTER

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
            "snap=${config.snap.name.lowercase()} spacing=${config.spacingDp}"

    fun buildHorizontalPattern(): ParchmentPattern =
        parchmentPattern(orientation = Orientation.Horizontal) {
            group(
                GridPatternItemDefinition(0, 0, STUDIO_PATTERN_SPAN, STUDIO_PATTERN_SPAN),
                GridPatternItemDefinition(0, STUDIO_PATTERN_SPAN, 1, 1),
                GridPatternItemDefinition(1, STUDIO_PATTERN_SPAN, 1, 1),
            )
        }

    fun buildViewAdapter(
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
