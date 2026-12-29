// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.lazy

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyHorizontalParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentJustifiedGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentMasonryGrid
import mobi.parchment.compose.lazy.LazyParchmentPager
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.LocalParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentAccordionState
import mobi.parchment.compose.lazy.ParchmentAutoPlayController
import mobi.parchment.compose.lazy.ParchmentAutoPlayLoopMode
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardTransformPolicy
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentChromeScrollState
import mobi.parchment.compose.lazy.ParchmentCrossCollectionDragState
import mobi.parchment.compose.lazy.ParchmentDepthBackdrop
import mobi.parchment.compose.lazy.ParchmentDepthLayerList
import mobi.parchment.compose.lazy.ParchmentDragHost
import mobi.parchment.compose.lazy.ParchmentDragRangeSelectConfig
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentHapticDetentConfig
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentItemGestureCallbacks
import mobi.parchment.compose.lazy.ParchmentItemGestureConfig
import mobi.parchment.compose.lazy.ParchmentItemGestureState
import mobi.parchment.compose.lazy.ParchmentKeySet
import mobi.parchment.compose.lazy.ParchmentMagneticSnapPolicy
import mobi.parchment.compose.lazy.ParchmentMorphContainer
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentPageIndicator
import mobi.parchment.compose.lazy.ParchmentParallaxLayerList
import mobi.parchment.compose.lazy.ParchmentParallaxStage
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentPinchColumnTiers
import mobi.parchment.compose.lazy.ParchmentPinchZoomState
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy
import mobi.parchment.compose.lazy.ParchmentPrependEvent
import mobi.parchment.compose.lazy.ParchmentProjectedBounds
import mobi.parchment.compose.lazy.ParchmentSceneList
import mobi.parchment.compose.lazy.ParchmentSectionList
import mobi.parchment.compose.lazy.ParchmentSectionScrubber
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.lazy.ParchmentSlotDecoration
import mobi.parchment.compose.lazy.ParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.ParchmentSpatialMotionPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentTransformResult
import mobi.parchment.compose.lazy.ParchmentViewabilityTracker
import mobi.parchment.compose.lazy.expandableSection
import mobi.parchment.compose.lazy.maskClipFade
import mobi.parchment.compose.lazy.parchmentBackReturnTransition
import mobi.parchment.compose.lazy.parchmentCardTransform
import mobi.parchment.compose.lazy.parchmentCollapsingHeader
import mobi.parchment.compose.lazy.parchmentDragRangeSelect
import mobi.parchment.compose.lazy.parchmentDragSource
import mobi.parchment.compose.lazy.parchmentDropTarget
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.parchmentHapticDetents
import mobi.parchment.compose.lazy.parchmentImageParallax
import mobi.parchment.compose.lazy.parchmentItemGestures
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.compose.lazy.parchmentPinchToZoom
import mobi.parchment.compose.lazy.parchmentSlotDecoration
import mobi.parchment.compose.lazy.parchmentSpatialMotion
import mobi.parchment.compose.lazy.parchmentWorkloadHints
import mobi.parchment.compose.lazy.rememberParchmentAccordionState
import mobi.parchment.compose.lazy.rememberParchmentAutoPlayController
import mobi.parchment.compose.lazy.rememberParchmentBackReturnState
import mobi.parchment.compose.lazy.rememberParchmentCardDeckState
import mobi.parchment.compose.lazy.rememberParchmentChromeScrollState
import mobi.parchment.compose.lazy.rememberParchmentCrossCollectionDragState
import mobi.parchment.compose.lazy.rememberParchmentItemGestureState
import mobi.parchment.compose.lazy.rememberParchmentPinchZoomState
import mobi.parchment.compose.lazy.rememberParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.rememberParchmentSelectionState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.lazy.rememberParchmentViewabilityTracker
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.WorkloadHintSink
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition

private const val PROBE_OVERSCAN_PX = 120
private const val PROBE_ITEM_EXTENT_PX = 100f
private const val PROBE_VIEWPORT_EXTENT_PX = 200f
private const val PROBE_CARD_WIDTH_DP = 180
private const val PROBE_MAGNETIC_RADIUS_PX = 48f
private const val PROBE_MAGNETIC_ESCAPE_PX_PER_SEC = 900f
private const val PROBE_AUTO_PLAY_INTERVAL_MS = 3_000L
private const val PROBE_PREFETCH_LOOKAHEAD = 3
private const val PROBE_HINGE_LEFT_PX = 176
private const val PROBE_HINGE_RIGHT_PX = 184
private const val PROBE_HINGE_BOTTOM_PX = 320
private const val PROBE_ACCORDION_SECTION_KEY = 100L
private const val PROBE_PINCH_MAX_COLUMNS = 4
private const val PROBE_ARC_RADIUS_PX = 360f

@Composable
fun PatternReader(
    pattern: ParchmentPattern,
    count: Int,
    modifier: Modifier = Modifier,
) {
    val state: ParchmentState = rememberParchmentState()
    LazyParchmentPattern(pattern = pattern, modifier = modifier, state = state) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
    LazyHorizontalParchmentPattern(pattern = pattern, modifier = modifier, state = rememberParchmentState()) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
}

@Composable
fun ListReader(
    count: Int,
    modifier: Modifier = Modifier,
) {
    val state = rememberParchmentState()
    LazyParchmentList(modifier = modifier, state = state) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
    LazyParchmentShelf(modifier = modifier, state = rememberParchmentState()) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
}

@Composable
fun GridReader(
    columns: ParchmentGridCells,
    count: Int,
    modifier: Modifier = Modifier,
) {
    LazyParchmentGrid(columns = columns, modifier = modifier, state = rememberParchmentState()) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
}

@Composable
fun SpatialGridReader(
    columns: ParchmentGridCells,
    targetRowHeight: Dp,
    aspectRatios: ItemAspectRatios,
    count: Int,
    modifier: Modifier = Modifier,
) {
    LazyParchmentMasonryGrid(
        columns = columns,
        aspectRatios = aspectRatios,
        modifier = modifier,
        state = rememberParchmentState(),
    ) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
    LazyParchmentJustifiedGrid(
        targetRowHeight = targetRowHeight,
        aspectRatios = aspectRatios,
        modifier = modifier,
        state = rememberParchmentState(),
    ) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
}

@Composable
fun CarouselAndPagerReader(
    count: Int,
    modifier: Modifier = Modifier,
) {
    LazyParchmentCarousel(
        modifier = modifier,
        preset = ParchmentCarouselPreset.MULTI_BROWSE,
        preferredCardWidth = PROBE_CARD_WIDTH_DP.dp,
        state = rememberParchmentState(),
    ) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
    LazyParchmentPager(modifier = modifier, state = rememberParchmentState()) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
}

@Composable
fun ParallaxAndDepthReader(
    foreground: ParchmentSceneList,
    background: ParchmentSceneList,
    backgroundLayers: ParchmentParallaxLayerList,
    layers: ParchmentDepthLayerList,
    policy: ParchmentCardTransformPolicy,
    modifier: Modifier = Modifier,
) {
    val state = rememberParchmentState()
    ParchmentParallaxStage(
        foregroundScenes = foreground,
        backgroundScenes = background,
        modifier = modifier,
        state = state,
        backgroundContent = { _ -> Box(modifier = Modifier) },
        foregroundContent = { _ -> Box(modifier = Modifier) },
    )
    ParchmentParallaxStage(
        foregroundScenes = foreground,
        backgroundLayers = backgroundLayers,
        modifier = modifier,
        state = state,
        foregroundContent = { _ ->
            Box(
                modifier =
                    Modifier.parchmentCardTransform(
                        state = state,
                        itemIndex = 0,
                        policy = policy,
                        candidateOverscanPx = PROBE_OVERSCAN_PX,
                        cullOffscreen = true,
                    ),
            )
        },
    )
    val projected =
        ParchmentProjectedBounds.project(
            0f,
            0f,
            PROBE_ITEM_EXTENT_PX,
            PROBE_ITEM_EXTENT_PX,
            ParchmentTransformResult.Identity,
        )
    if (projected.intersectsViewport(PROBE_VIEWPORT_EXTENT_PX, PROBE_VIEWPORT_EXTENT_PX)) {
        ParchmentDepthBackdrop(state = state, layers = layers, modifier = modifier) { _ ->
            Box(modifier = Modifier)
        }
    }
}

@Composable
fun MorphAndScrubberReader(
    sections: ParchmentSectionList,
    mode: ParchmentMorphMode,
    modifier: Modifier = Modifier,
) {
    val state = rememberParchmentState()
    ParchmentMorphContainer(mode = mode, state = state, modifier = modifier) { _ ->
        Box(modifier = Modifier.animateMorphBounds())
    }
    ParchmentSectionScrubber(sections = sections, state = state, modifier = modifier)
}

@Composable
fun MotionCarouselAndDeckReader(
    count: Int,
    spatialPolicy: ParchmentSpatialMotionPolicy,
    modifier: Modifier = Modifier,
) {
    val carouselState = rememberParchmentState()
    val magnetic = ParchmentMagneticSnapPolicy(PROBE_MAGNETIC_RADIUS_PX, PROBE_MAGNETIC_ESCAPE_PX_PER_SEC)
    val snapFling: FlingBehavior =
        ParchmentSnapFlingBehavior(state = carouselState, alignment = SnapAlignment.CENTER, magneticPolicy = magnetic)
    val autoPlay: ParchmentAutoPlayController =
        rememberParchmentAutoPlayController(
            state = carouselState,
            intervalMillis = PROBE_AUTO_PLAY_INTERVAL_MS,
            loopMode = ParchmentAutoPlayLoopMode.PING_PONG,
        )
    val deckState: ParchmentCardDeckState = rememberParchmentCardDeckState()
    val options = ParchmentCarouselOptions(orientation = Orientation.Horizontal, circular = true, tapToFocus = true)
    val presetPolicy: ParchmentSpatialMotionPolicy =
        if (count > 1) ParchmentMotionPresets.coverFlow3D() else spatialPolicy
    val arcPolicy: ParchmentCardTransformPolicy = ParchmentMotionPresets.arcPath(PROBE_ARC_RADIUS_PX)
    LazyParchmentCarousel(
        modifier = modifier,
        preset = ParchmentCarouselPreset.CENTERED_HERO,
        preferredCardWidth = PROBE_CARD_WIDTH_DP.dp,
        state = carouselState,
        flingBehavior = snapFling,
        options = options,
    ) {
        items(count = count, key = { index -> index.toLong() }) { index ->
            Box(
                modifier =
                    Modifier
                        .maskClipFade()
                        .parchmentSpatialMotion(carouselState, index, presetPolicy)
                        .parchmentCardTransform(carouselState, index, arcPolicy)
                        .parchmentImageParallax(carouselState, index),
            )
        }
    }
    ParchmentPageIndicator(
        state = carouselState,
        modifier = modifier,
        style = ParchmentIndicatorStyle.SEGMENTED_BAR,
        autoPlayProgress = { autoPlay.progress },
    )
    LazyParchmentCardDeck(modifier = modifier, state = deckState) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
}

@Composable
fun GesturesAndTransferReader(
    count: Int,
    sink: WorkloadHintSink?,
    modifier: Modifier = Modifier,
) {
    val state = rememberParchmentState()
    state.prefetchConfig = ParchmentPrefetchConfig(lookaheadCount = PROBE_PREFETCH_LOOKAHEAD)
    val backReturn: ParchmentBackReturnState = rememberParchmentBackReturnState()
    val selection: ParchmentSelectionState = rememberParchmentSelectionState()
    val gestureState: ParchmentItemGestureState = rememberParchmentItemGestureState(state)
    val dragState: ParchmentCrossCollectionDragState = rememberParchmentCrossCollectionDragState()
    val slotDecoration = ParchmentSlotDecoration { _ -> drawContent() }
    val keys = List(count) { index -> index.toLong() }
    val hostModifier =
        modifier
            .parchmentBackReturnTransition(backReturn)
            .parchmentHapticDetents(state, ParchmentHapticDetentConfig.Default)
            .parchmentDragRangeSelect(state, selection, { keys }, ParchmentDragRangeSelectConfig.Default)
            .parchmentFrameRate(state)
            .parchmentWorkloadHints(state, sink)
            .parchmentDropTarget(dragState, "target", state) { _, _ -> }
    ParchmentDragHost(dragState = dragState, modifier = modifier) {
        LazyParchmentList(modifier = hostModifier, state = state) {
            items(count = count, key = { index -> index.toLong() }) { index ->
                val itemKey = index.toLong()
                Box(
                    modifier =
                        Modifier
                            .parchmentItemGestures(
                                key = itemKey,
                                index = index,
                                gestureState = gestureState,
                                config = ParchmentItemGestureConfig(dragEnabled = true, swipeEndEnabled = true),
                                callbacks = ParchmentItemGestureCallbacks.None,
                            ).parchmentDragSource(dragState, "source", itemKey, index)
                            .parchmentSlotDecoration(state, index, itemKey, slotDecoration),
                )
            }
        }
    }
}

@Composable
fun FeedZoomAccordionAndHingeReader(
    count: Int,
    onPrepend: (ParchmentPrependEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberParchmentState()
    val gridState = rememberParchmentState()
    val zoomState: ParchmentPinchZoomState =
        rememberParchmentPinchZoomState(
            columnTiers = ParchmentPinchColumnTiers(1, 2, PROBE_PINCH_MAX_COLUMNS),
            initialColumns = 2,
        )
    val accordionState: ParchmentAccordionState =
        rememberParchmentAccordionState(initialExpandedKeys = ParchmentKeySet(PROBE_ACCORDION_SECTION_KEY))
    val chromeState: ParchmentChromeScrollState = rememberParchmentChromeScrollState(state = listState)
    val viewability: ParchmentViewabilityTracker = rememberParchmentViewabilityTracker(state = listState) { _ -> }
    val playback: ParchmentPlaybackFocusState = rememberParchmentPlaybackFocusState(state = listState)
    val hinge =
        ParchmentHingeBounds(
            leftPx = PROBE_HINGE_LEFT_PX,
            topPx = 0,
            rightPx = PROBE_HINGE_RIGHT_PX,
            bottomPx = PROBE_HINGE_BOTTOM_PX,
            isVerticalHinge = true,
            isSeparating = true,
        )
    val dslPattern = parchmentPattern { group(GridPatternItemDefinition(0, 0, 1, 1)) }
    CompositionLocalProvider(LocalParchmentHingeBounds provides hinge) {
        Box(modifier = modifier.parchmentCollapsingHeader(chromeState))
        LazyParchmentList(
            modifier = modifier,
            state = listState,
            prependAnchorPolicy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
            onPrepend = onPrepend,
        ) {
            expandableSection(
                sectionKey = PROBE_ACCORDION_SECTION_KEY,
                accordionState = accordionState,
                stickyHeader = true,
                header = { _, headerModifier -> Box(modifier = headerModifier) },
            ) {
                items(count = count, key = { index -> index.toLong() }) { index ->
                    val highlighted = playback.isActive(index.toLong()) || index.toLong() in viewability.visibleKeys
                    if (highlighted) Box(modifier = Modifier)
                }
            }
        }
        LazyParchmentGrid(
            columns = ParchmentGridCells.Fixed(zoomState.columnCount),
            modifier = modifier.parchmentPinchToZoom(gridState, zoomState),
            state = gridState,
        ) {
            items(count = count, key = { index -> index.toLong() }) { Box(modifier = Modifier) }
        }
        LazyParchmentPattern(pattern = dslPattern, modifier = modifier, state = rememberParchmentState()) {
            items(count = count, key = { index -> index.toLong() }) { Box(modifier = Modifier) }
        }
    }
}
