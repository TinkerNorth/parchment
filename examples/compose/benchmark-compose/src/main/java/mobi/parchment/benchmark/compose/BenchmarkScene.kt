// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentJustifiedGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentMasonryGrid
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCarouselItemInfo
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentViewabilityTracker
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.compose.lazy.parchmentSpatialMotion
import mobi.parchment.compose.lazy.rememberCarouselItemInfo
import mobi.parchment.compose.lazy.rememberParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.rememberParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.rememberParchmentViewabilityTracker
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition

internal const val WIDE_PX = 1080
internal const val NARROW_PX = 840
internal const val PHONE_CARD_DP = 260
internal const val TV_CARD_DP = 340
internal const val MASK_RADIUS_DP = 16
internal const val COLUMN_COUNT = 3
internal const val ROW_HEIGHT_DP = 112
internal const val SHELF_COUNT = 6
internal const val SHELF_ITEMS = 150
internal const val GRID_GAP_DP = 8
internal const val LIST_GAP_DP = 16
private const val TARGET_ROW_DP = 220
private const val ART_WIDTH_DP = 240
private const val ART_HEIGHT_DP = 320
private const val DECK_RADIUS_DP = 20
private const val DECK_DEPTH = 3

internal class Scene(
    val trial: TrialRequest,
) {
    val state = ParchmentState()
    val deck = ParchmentCardDeckState()
    val counts = CompositionCounts()
    val initialFocus = FocusRequester()
    val shelves by lazy { List(SHELF_COUNT) { ParchmentState() } }
    val coverFlow = ParchmentMotionPresets.coverFlow3D()
    val masks = arrayOfNulls<State<ParchmentCarouselItemInfo>>(trial.workload.count)
    val preferredWidthDp = if (trial.arm == "phone") PHONE_CARD_DP else TV_CARD_DP
    var playback: ParchmentPlaybackFocusState? = null
    var viewability: ParchmentViewabilityTracker? = null
    var viewabilityEvents = 0
    var focusedIndex = -1
    var measures = 0
    var focusedShelf = 0
    var widthPx by mutableIntStateOf(WIDE_PX)
    var data by mutableStateOf(TrialData(trial.workload.count))
    lateinit var fling: FlingBehavior
}

@Composable
internal fun BenchmarkScene(scene: Scene) {
    key(scene) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when (scene.trial.workload) {
                Workload.COVERFLOW -> CoverFlow(scene)
                Workload.DECK -> Deck(scene)
                Workload.CAROUSEL -> Carousel(scene, Modifier.fillMaxWidth().height(ART_HEIGHT_DP.dp))
                Workload.CORE -> Core(scene)
                Workload.GALLERY -> Gallery(scene)
                Workload.TV -> Tv(scene)
            }
        }
    }
}

@Composable
private fun CoverFlow(scene: Scene) {
    val shape = remember { RoundedCornerShape(MASK_RADIUS_DP.dp) }
    val snap = rememberParchmentSnapFlingBehavior(scene.state)
    val width = with(LocalDensity.current) { ART_WIDTH_DP.dp.roundToPx() }
    SideEffect { scene.fling = snap }
    LazyParchmentShelf(
        modifier = Modifier.fillMaxWidth().height(ART_HEIGHT_DP.dp),
        state = scene.state,
        spacing = LIST_GAP_DP.dp,
        extentProvider = remember(width) { ParchmentItemExtentProvider { _, _ -> width } },
        flingBehavior = snap,
    ) {
        snapshot(scene.data) { index ->
            val card =
                Modifier
                    .size(ART_WIDTH_DP.dp, ART_HEIGHT_DP.dp)
                    .parchmentSpatialMotion(scene.state, index, scene.coverFlow, clipShape = shape)
            Tile(scene, index, card)
        }
    }
}

@Composable
private fun Deck(scene: Scene) {
    LazyParchmentCardDeck(
        modifier = Modifier.fillMaxSize(),
        state = scene.deck,
        visibleDepth = DECK_DEPTH,
        cardShape = RoundedCornerShape(DECK_RADIUS_DP.dp),
    ) {
        snapshot(scene.data) { index -> Tile(scene, index, Modifier.fillMaxSize()) }
    }
}

@Composable
internal fun Carousel(
    scene: Scene,
    modifier: Modifier,
) {
    LazyParchmentCarousel(
        modifier = modifier,
        state = scene.state,
        preset = ParchmentCarouselPreset.CENTERED_HERO,
        preferredCardWidth = scene.preferredWidthDp.dp,
        cornerRadius = MASK_RADIUS_DP.dp,
        spacing = GRID_GAP_DP.dp,
        focalSnap = true,
    ) {
        snapshot(scene.data) { index ->
            val mask = rememberCarouselItemInfo()
            SideEffect { scene.masks[index] = mask }
            val card = Modifier.fillMaxSize()
            val focusable = if (scene.trial.workload == Workload.TV) card.tvItem(scene, index) else card
            Tile(scene, index, focusable)
        }
    }
}

private val pattern =
    parchmentPattern {
        group(
            GridPatternItemDefinition(0, 0, 2, 2),
            GridPatternItemDefinition(0, 2, 1, 1),
            GridPatternItemDefinition(1, 2, 1, 1),
        )
    }

@Composable
private fun Core(scene: Scene) {
    val fling = ScrollableDefaults.flingBehavior()
    SideEffect { scene.fling = fling }
    if (scene.trial.tracked) {
        val playback = rememberParchmentPlaybackFocusState(scene.state)
        val tracker = rememberParchmentViewabilityTracker(scene.state) { scene.viewabilityEvents++ }
        SideEffect {
            scene.playback = playback
            scene.viewability = tracker
        }
    }
    val tile = Modifier.fillMaxWidth().height(ROW_HEIGHT_DP.dp)
    when (scene.trial.layout) {
        "list" ->
            LazyParchmentList(
                modifier = Modifier.fillMaxSize(),
                state = scene.state,
                spacing = LIST_GAP_DP.dp,
                flingBehavior = fling,
            ) { snapshot(scene.data) { index -> Tile(scene, index, tile) } }
        "grid" ->
            LazyParchmentGrid(
                columns = ParchmentGridCells.Fixed(COLUMN_COUNT),
                modifier = Modifier.fillMaxSize(),
                horizontalSpacing = GRID_GAP_DP.dp,
                verticalSpacing = GRID_GAP_DP.dp,
                state = scene.state,
                flingBehavior = fling,
            ) { snapshot(scene.data) { index -> Tile(scene, index, tile) } }
        "pattern" ->
            LazyParchmentPattern(
                pattern = pattern,
                modifier = Modifier.fillMaxSize(),
                state = scene.state,
                spacing = GRID_GAP_DP.dp,
                flingBehavior = fling,
            ) { snapshot(scene.data) { index -> Tile(scene, index, Modifier.fillMaxSize()) } }
    }
}

private val ratios = ItemAspectRatios(TrialData::ratio)

@Composable
private fun Gallery(scene: Scene) {
    val width = with(LocalDensity.current) { scene.widthPx.toDp() }
    val modifier = Modifier.requiredWidth(width).fillMaxSize()
    if (scene.trial.arm == "masonry") {
        LazyParchmentMasonryGrid(
            columns = ParchmentGridCells.Fixed(COLUMN_COUNT),
            aspectRatios = ratios,
            modifier = modifier,
            state = scene.state,
            horizontalSpacing = GRID_GAP_DP.dp,
            verticalSpacing = GRID_GAP_DP.dp,
        ) { snapshot(scene.data) { index -> Tile(scene, index, Modifier.fillMaxSize()) } }
    } else {
        LazyParchmentJustifiedGrid(
            targetRowHeight = TARGET_ROW_DP.dp,
            aspectRatios = ratios,
            modifier = modifier,
            state = scene.state,
            spacing = GRID_GAP_DP.dp,
        ) { snapshot(scene.data) { index -> Tile(scene, index, Modifier.fillMaxSize()) } }
    }
}

private const val TEAL = 0xFF226C79
private const val AMBER = 0xFFF6B56A
private const val NAVY = 0xFF1F4053
private const val RED = 0xFFB54841
private val palette = listOf(Color(TEAL), Color(AMBER), Color(NAVY), Color(RED))

@Composable
@NonRestartableComposable
internal fun Tile(
    scene: Scene,
    index: Int,
    modifier: Modifier,
) {
    val item = remember(scene, index) { scene.counts.item() }
    SideEffect(item::commit)
    Box(modifier.background(palette[index % palette.size]))
}
