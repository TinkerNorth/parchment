// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.os.Bundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import mobi.parchment.compose.ParallaxLayers
import mobi.parchment.compose.ParchmentParallax
import mobi.parchment.compose.ParchmentParallaxController
import mobi.parchment.compose.lazy.LocalParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentParallaxStage
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberParchmentParallaxController
import kotlin.math.roundToInt

private const val TRAVEL_VIEW_PAIR_ID: Long = 440L
private const val TRAVEL_FG_SPACING_DP: Int = 24
private const val TRAVEL_PREFETCH_LOOKAHEAD: Int = 3
private const val TRAVEL_PREWARM_STRIP_W_DP: Int = 136
private const val TRAVEL_PREWARM_STRIP_H_DP: Int = 72
private const val TRAVEL_PREWARM_STAGE_W_DP: Int = 360
private const val TRAVEL_PREWARM_STAGE_H_DP: Int = 460
private const val KEY_TRAVEL_NOTE_INDEX: String = "travel_note_index"
private const val KEY_TRAVEL_SYNC_OWNER: String = "travel_sync_owner"
private const val KEY_TRAVEL_MOTION: String = "travel_motion"

@Stable
private class TravelStoryUiState {
    var activeNoteIndex: Int by mutableIntStateOf(0)
    var syncOwner: String by mutableStateOf("init")
    var motionEnabled: Boolean by mutableStateOf(true)
    var programmaticCount: Int by mutableIntStateOf(0)
    var stageTopYPx: Int by mutableIntStateOf(0)

    fun saveToBundle(): Bundle =
        Bundle().apply {
            putInt(KEY_TRAVEL_NOTE_INDEX, activeNoteIndex)
            putString(KEY_TRAVEL_SYNC_OWNER, syncOwner)
            putBoolean(KEY_TRAVEL_MOTION, motionEnabled)
        }

    fun restoreFromBundle(bundle: Bundle) {
        activeNoteIndex = bundle.getInt(KEY_TRAVEL_NOTE_INDEX, 0).coerceAtLeast(0)
        syncOwner = bundle.getString(KEY_TRAVEL_SYNC_OWNER) ?: "init"
        motionEnabled = bundle.getBoolean(KEY_TRAVEL_MOTION, true)
    }

    fun statusText(
        engine: ShowcaseEngine,
        notes: TravelNoteList,
    ): String {
        val safeIdx = activeNoteIndex.coerceIn(0, (notes.size - 1).coerceAtLeast(0))
        val activeNote = notes[safeIdx]
        return "g4:${engine.code} note=$activeNoteIndex ch=${activeNote.chapterIndex} " +
            "phase=${activeNote.phase} owner=$syncOwner motion=$motionEnabled"
    }

    fun onUserScrolled(
        index: Int,
        stripState: ParchmentState,
        scope: CoroutineScope,
    ) {
        if (index != activeNoteIndex || syncOwner != "scroll") {
            activeNoteIndex = index
            syncOwner = "scroll"
            scope.launch { stripState.scrollToItem(index) }
        }
    }

    fun jumpTo(
        target: Int,
        owner: String,
        engine: ShowcaseEngine,
        states: TravelStageStates,
        scope: CoroutineScope,
    ) {
        activeNoteIndex = target
        syncOwner = owner
        programmaticCount++
        scope.launch {
            try {
                if (owner != "strip") states.stripState.scrollToItem(target)
                when (engine) {
                    ShowcaseEngine.FOUNDATION -> states.foundationState.scrollToItem(target)
                    ShowcaseEngine.PARCHMENT_VIEW -> states.viewController.scrollToPosition(target)
                    ShowcaseEngine.PARCHMENT_NATIVE -> states.stageState.scrollToItem(target)
                }
                withFrameNanos { }
            } finally {
                programmaticCount = (programmaticCount - 1).coerceAtLeast(0)
            }
        }
    }
}

private fun travelStoryUiStateSaver(): Saver<TravelStoryUiState, Bundle> =
    Saver(
        save = { it.saveToBundle() },
        restore = { bundle -> TravelStoryUiState().apply { restoreFromBundle(bundle) } },
    )

@Composable
internal fun TravelStoryScreen(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
) {
    val notes = remember { buildTravelNotes() }
    val uiState = rememberSaveable(saver = travelStoryUiStateSaver()) { TravelStoryUiState() }
    val stageState = rememberParchmentState()
    val stripState = rememberParchmentState()
    val viewController = rememberParchmentParallaxController()
    val foundationState = rememberLazyListState()
    val states =
        remember(stageState, stripState, viewController, foundationState) {
            TravelStageStates(stageState, stripState, viewController, foundationState)
        }
    val scope = rememberCoroutineScope()

    TravelScrollSyncEffect(chrome.engine, notes.size, states, { uiState.programmaticCount > 0 }) { idx ->
        uiState.onUserScrolled(idx, states.stripState, scope)
    }
    TravelPrefetchEffect(notes = notes, states = states)

    val jumpToNote: (Int, String) -> Unit = { target, owner ->
        val clamped = target.coerceIn(0, (notes.size - 1).coerceAtLeast(0))
        uiState.jumpTo(clamped, owner, chrome.engine, states, scope)
    }

    ShowcaseStageScaffold(
        chrome = chrome,
        callbacks = callbacks,
        statusTag = "g4:status",
        statusProvider = { uiState.statusText(chrome.engine, notes) },
        controlsContent = {
            TravelControlsSection(
                motionEnabled = uiState.motionEnabled,
                onJumpStart = { jumpToNote(0, "toolbar") },
                onJumpMid = { jumpToNote(notes.size / 2, "toolbar") },
                onJumpEnd = { jumpToNote((notes.size - 1).coerceAtLeast(0), "toolbar") },
                onReverseStep = { jumpToNote((uiState.activeNoteIndex - 1).coerceAtLeast(0), "reverse") },
                onToggleMotion = { uiState.motionEnabled = !uiState.motionEnabled },
            )
        },
    ) {
        TravelStageParts.StageColumn(chrome, notes, uiState, states, jumpToNote, scope) {
            callbacks.onSelectLoadState(FeedLoadState.READY)
        }
    }
}

@Immutable
private object TravelStageParts {
    @Composable
    fun StageColumn(
        chrome: ShowcaseStageChromeState,
        notes: TravelNoteList,
        uiState: TravelStoryUiState,
        states: TravelStageStates,
        jumpToNote: (Int, String) -> Unit,
        scope: CoroutineScope,
        onRestore: () -> Unit,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .showcasePreviewKeyDownHandler { key ->
                        handleShortcutKey(key, uiState.activeNoteIndex, jumpToNote)
                    },
        ) {
            if (!chrome.stageOnly) {
                TravelFilmstripShelf(
                    notes = notes,
                    activeIndexProvider = { uiState.activeNoteIndex },
                    stripState = states.stripState,
                    onSelect = { idx -> jumpToNote(idx, "strip") },
                )
            }
            TravelStageHost(
                chrome = chrome,
                notes = notes,
                uiState = uiState,
                states = states,
                onNoteFocused = { idx -> uiState.onUserScrolled(idx, states.stripState, scope) },
                onRestore = onRestore,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }

    private fun handleShortcutKey(
        key: Key,
        activeNoteIndex: Int,
        onJump: (Int, String) -> Unit,
    ): Boolean =
        when {
            ShowcaseTvKeys.isNextModeKey(key) -> {
                onJump(activeNoteIndex + 1, "toolbar")
                true
            }
            ShowcaseTvKeys.isPrevModeKey(key) -> {
                onJump(activeNoteIndex - 1, "toolbar")
                true
            }
            else -> false
        }
}

@Composable
private fun TravelStageHost(
    chrome: ShowcaseStageChromeState,
    notes: TravelNoteList,
    uiState: TravelStoryUiState,
    states: TravelStageStates,
    onNoteFocused: (Int) -> Unit,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val safeTopPx = WindowInsets.safeDrawing.getTop(density)
    val screenHinge = LocalParchmentHingeBounds.current
    val stageHinge =
        remember(screenHinge, uiState.stageTopYPx) {
            TravelScrollSync.toStageHinge(screenHinge, uiState.stageTopYPx)
        }
    Box(
        modifier =
            modifier.onGloballyPositioned { coords ->
                val nextTop = (coords.positionInRoot().y.roundToInt() - safeTopPx).coerceAtLeast(0)
                if (uiState.stageTopYPx != nextTop) {
                    uiState.stageTopYPx = nextTop
                }
            },
    ) {
        CompositionLocalProvider(LocalParchmentHingeBounds provides stageHinge) {
            TravelStageBody(
                engine = chrome.engine,
                loadState = chrome.loadState,
                notes = notes,
                motionEnabled = uiState.motionEnabled,
                states = states,
                onNoteFocused = onNoteFocused,
                onRestore = onRestore,
            )
        }
    }
}

@Composable
private fun TravelScrollSyncEffect(
    engine: ShowcaseEngine,
    noteCount: Int,
    states: TravelStageStates,
    isProgrammaticScroll: () -> Boolean,
    onScrollNoteChanged: (Int) -> Unit,
) {
    val latestProgrammatic by rememberUpdatedState(isProgrammaticScroll)
    val latestOnChanged by rememberUpdatedState(onScrollNoteChanged)

    LaunchedEffect(engine, noteCount, states) {
        if (noteCount > 0) {
            var userScrollActive = false
            val maxIndex = noteCount - 1
            snapshotFlow { TravelScrollSync.sample(engine, maxIndex, states) }.collect { sample ->
                when {
                    latestProgrammatic() -> userScrollActive = false
                    sample.isUserGesture -> {
                        userScrollActive = true
                        if (sample.index >= 0) latestOnChanged(sample.index)
                    }
                    userScrollActive -> {
                        if (sample.index >= 0) latestOnChanged(sample.index)
                        if (sample.isSettled) userScrollActive = false
                    }
                }
            }
        }
    }
}

@Composable
private fun TravelPrefetchEffect(
    notes: TravelNoteList,
    states: TravelStageStates,
) {
    val artworkCache = LocalCoastalArtworkCache.current
    val density = LocalDensity.current

    LaunchedEffect(states, notes, artworkCache, density) {
        if (artworkCache != null) {
            val stripW = with(density) { TRAVEL_PREWARM_STRIP_W_DP.dp.roundToPx() }
            val stripH = with(density) { TRAVEL_PREWARM_STRIP_H_DP.dp.roundToPx() }
            val stageW = with(density) { TRAVEL_PREWARM_STAGE_W_DP.dp.roundToPx() }
            val stageH = with(density) { TRAVEL_PREWARM_STAGE_H_DP.dp.roundToPx() }
            val stripObserver =
                ParchmentWorkingRangeObserver { entered, _, _ ->
                    for (idx in entered) {
                        if (idx in notes.items.indices) {
                            val note = notes[idx]
                            artworkCache.prewarm(note.artworkRes, note.framing, stripW, stripH)
                        }
                    }
                }
            val stageObserver =
                ParchmentWorkingRangeObserver { entered, _, _ ->
                    val allMeta = CoastalPlates.AllMeta
                    for (idx in entered) {
                        if (idx in allMeta.indices) {
                            val meta = allMeta[idx]
                            val framing = TravelBackdropChrome.farFramingFor(idx)
                            artworkCache.prewarm(meta.resId, framing, stageW, stageH)
                        }
                    }
                }
            states.stripState.prefetchConfig = ParchmentPrefetchConfig(TRAVEL_PREFETCH_LOOKAHEAD, stripObserver)
            states.stageState.prefetchConfig = ParchmentPrefetchConfig(TRAVEL_PREFETCH_LOOKAHEAD, stageObserver)
        }
    }
}

@Composable
private fun TravelStageBody(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    notes: TravelNoteList,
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
        engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            ViewTravelParallax(notes, motionEnabled, states.viewController)
        }
        else -> {
            FoundationTravelParallax(notes, states.foundationState, onNoteFocused)
        }
    }
}

@Composable
private fun NativeTravelParallax(
    notes: TravelNoteList,
    motionEnabled: Boolean,
    stageState: ParchmentState,
    onNoteFocused: (Int) -> Unit,
) {
    val fgScenes = remember(notes) { TravelBackdropChrome.buildForegroundScenes(notes) }
    val bgLayers =
        remember(motionEnabled) {
            TravelBackdropChrome.buildBackdropLayers(
                motionEnabled = motionEnabled,
                farContent = { sceneId -> TravelBackdropChrome.FarCoastalLayer(sceneId) },
                midContent = { sceneId -> TravelBackdropChrome.MidCoastalDetailLayer(sceneId) },
            )
        }
    val options = remember(notes, motionEnabled) { TravelBackdropChrome.buildNativeSceneOptions(notes, motionEnabled) }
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
) {
    val density = LocalDensity.current
    val artworkCache = LocalCoastalArtworkCache.current
    val fgPx = with(density) { TRAVEL_FG_SCENE_HEIGHT_DP.dp.roundToPx().coerceAtLeast(1) }
    val bgPx = with(density) { TRAVEL_BG_FAR_HEIGHT_DP.dp.roundToPx().coerceAtLeast(1) }
    val plates = remember { CoastalPlates.allAtlasPrints() }
    val options = remember(notes, motionEnabled) { TravelBackdropChrome.buildSceneOptions(notes, motionEnabled) }
    val layers =
        remember(notes, plates, options, motionEnabled, fgPx, bgPx, artworkCache) {
            ParallaxLayers(
                background = TravelBackdropViewAdapter(plates, artworkCache, bgPx),
                foreground = TravelNoteViewAdapter(notes, fgPx),
                options = options,
                motionEnabled = motionEnabled,
            )
        }
    ParchmentParallax(TRAVEL_VIEW_PAIR_ID, layers, controller, Modifier.fillMaxSize())
}

@Composable
private fun FoundationTravelParallax(
    notes: TravelNoteList,
    foundationState: LazyListState,
    onNoteFocused: (Int) -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        TravelBackdropChrome.FarCoastalLayer(TRAVEL_BG_FAR_ID_BASE)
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
