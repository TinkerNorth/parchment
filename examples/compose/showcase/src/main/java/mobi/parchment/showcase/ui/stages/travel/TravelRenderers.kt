// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.travel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.ParchmentItemCallbacks
import mobi.parchment.compose.ParchmentParallax
import mobi.parchment.compose.ParchmentParallaxController
import mobi.parchment.compose.lazy.LocalParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentParallaxStage
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.showcase.data.TravelNoteList
import mobi.parchment.showcase.domain.FeedLoadState
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.ui.kit.CoastalEmptyState
import mobi.parchment.showcase.ui.kit.CoastalErrorState
import mobi.parchment.showcase.ui.viewhost.rememberTravelLayers

@Composable
internal fun TravelStageBody(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    notes: TravelNoteList,
    activeNoteIndex: Int,
    motionEnabled: Boolean,
    states: TravelStageStates,
    onNoteFocused: (Int) -> Unit,
    onRestore: () -> Unit,
) {
    when {
        loadState == FeedLoadState.ERROR -> {
            CoastalErrorState(message = "Tidal atlas prints unavailable.", onRetry = onRestore)
        }
        loadState == FeedLoadState.EMPTY -> {
            CoastalEmptyState(message = "No tidal atlas notes loaded.", onRestore = onRestore)
        }
        engine == ShowcaseEngine.PARCHMENT_NATIVE -> {
            NativeTravelParallax(notes, motionEnabled, states.stageState, onNoteFocused)
        }
        else -> {
            TravelPanes(activeNoteIndex) {
                if (engine == ShowcaseEngine.PARCHMENT_VIEW) {
                    ViewTravelParallax(notes, motionEnabled, states.viewController, onNoteFocused)
                } else {
                    FoundationTravelParallax(notes, states.foundationState, onNoteFocused)
                }
            }
        }
    }
}

@Composable
private fun TravelPanes(
    activeIndex: Int,
    content: @Composable () -> Unit,
) {
    val hinge = LocalParchmentHingeBounds.current
    val split = !hinge.isVerticalHinge && !hinge.isEmpty && hinge.isSeparating
    val density = LocalDensity.current
    val lowerTop = if (split) with(density) { hinge.bottomPx.toDp() } else 0.dp
    Box(modifier = Modifier.fillMaxSize()) {
        if (split) {
            Box(modifier = Modifier.fillMaxWidth().height(with(density) { hinge.topPx.toDp() })) {
                TravelBackdropChrome.FarCoastalLayer(TRAVEL_BG_FAR_ID_BASE + activeIndex)
            }
        }
        Box(modifier = Modifier.fillMaxSize().padding(top = lowerTop)) { content() }
    }
}

private const val EXTRA_WRAP_HEIGHT = 72

@Composable
private fun noteHeight(): Dp {
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    return (TRAVEL_FG_SCENE_HEIGHT_DP * scale + EXTRA_WRAP_HEIGHT * (scale - 1f)).dp
}

@Composable
private fun NativeTravelParallax(
    notes: TravelNoteList,
    motionEnabled: Boolean,
    stageState: ParchmentState,
    onNoteFocused: (Int) -> Unit,
) {
    val height = noteHeight()
    val fgScenes = remember(notes, height) { TravelBackdropChrome.buildForegroundScenes(notes, height) }
    val bgLayers =
        remember(motionEnabled) {
            TravelBackdropChrome.buildBackdropLayers(
                motionEnabled = motionEnabled,
                farContent = { sceneId -> TravelBackdropChrome.FarCoastalLayer(sceneId) },
                midContent = { sceneId -> TravelBackdropChrome.MidCoastalDetailLayer(sceneId) },
            )
        }
    val options = remember(notes, motionEnabled) { TravelBackdropChrome.buildSceneOptions(notes, motionEnabled) }
    val byId = remember(notes) { notes.items.associateBy { it.id } }
    val indexById = remember(notes) { notes.items.mapIndexed { idx, item -> item.id to idx }.toMap() }
    val hinge = LocalParchmentHingeBounds.current
    val useTabletopSplit = !hinge.isVerticalHinge && hinge.isSeparating && !hinge.isEmpty && hinge.topPx > 0
    val stageModifier = Modifier.fillMaxSize().parchmentFrameRate(stageState)

    if (useTabletopSplit) {
        ParchmentParallaxStage(
            foregroundScenes = fgScenes,
            backgroundScenes = bgLayers[0].scenes,
            modifier = stageModifier,
            state = stageState,
            options = options,
            foregroundSpacing = TRAVEL_FG_SPACING_DP.dp,
            backgroundContent = { sceneId -> TravelBackdropChrome.FarCoastalLayer(sceneId) },
            foregroundContent = { sceneId ->
                val note = byId[sceneId]
                val idx = indexById[sceneId] ?: 0
                if (note != null) TravelAtlasNoteCard(note) { onNoteFocused(idx) }
            },
        )
    } else {
        ParchmentParallaxStage(
            foregroundScenes = fgScenes,
            backgroundLayers = bgLayers,
            modifier = stageModifier,
            state = stageState,
            options = options,
            foregroundSpacing = TRAVEL_FG_SPACING_DP.dp,
        ) { sceneId ->
            val note = byId[sceneId]
            val idx = indexById[sceneId] ?: 0
            if (note != null) TravelAtlasNoteCard(note) { onNoteFocused(idx) }
        }
    }
}

@Composable
private fun ViewTravelParallax(
    notes: TravelNoteList,
    motionEnabled: Boolean,
    controller: ParchmentParallaxController,
    onNoteFocused: (Int) -> Unit,
) {
    val options = remember(notes, motionEnabled) { TravelBackdropChrome.buildSceneOptions(notes, motionEnabled) }
    val layers = rememberTravelLayers(notes, options, motionEnabled, noteHeight(), TRAVEL_BG_FAR_HEIGHT_DP.dp)
    val callbacks =
        remember(onNoteFocused) {
            ParchmentItemCallbacks(onItemFocused = { index, _ -> onNoteFocused(index) })
        }
    ParchmentParallax(TRAVEL_VIEW_PAIR_ID, layers, controller, Modifier.fillMaxSize(), callbacks)
}

@Composable
private fun FoundationTravelParallax(
    notes: TravelNoteList,
    foundationState: LazyListState,
    onNoteFocused: (Int) -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        val index by remember(foundationState) { derivedStateOf { foundationState.firstVisibleItemIndex } }
        TravelBackdropChrome.FarCoastalLayer(TRAVEL_BG_FAR_ID_BASE + index)
        LazyColumn(
            state = foundationState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(TRAVEL_FG_SPACING_DP.dp),
        ) {
            itemsIndexed(items = notes.items, key = { _, item -> item.id }) { idx, note ->
                TravelAtlasNoteCard(note) { onNoteFocused(idx) }
            }
        }
    }
}
