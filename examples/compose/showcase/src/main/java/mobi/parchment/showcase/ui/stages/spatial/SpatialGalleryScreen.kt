// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.spatial

import android.os.Bundle
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.rememberParchmentCardDeckState
import mobi.parchment.showcase.data.PinnedIdSet
import mobi.parchment.showcase.data.SpatialArtifactList
import mobi.parchment.showcase.data.buildSpatialArtifacts
import mobi.parchment.showcase.domain.FeedLoadState
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.SpatialGalleryMode
import mobi.parchment.showcase.domain.stages.SpatialDeckCommand
import mobi.parchment.showcase.domain.stages.adjacentSpatialMode
import mobi.parchment.showcase.domain.stages.deckDismissal
import mobi.parchment.showcase.ui.kit.CoastalEmptyState
import mobi.parchment.showcase.ui.kit.CoastalErrorState
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvAudio
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvConfig
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvFocusHost
import mobi.parchment.showcase.ui.kit.ShowcaseStageChromeCallbacks
import mobi.parchment.showcase.ui.kit.ShowcaseStageChromeState
import mobi.parchment.showcase.ui.kit.ShowcaseStageScaffold
import mobi.parchment.showcase.ui.kit.ShowcaseTvKeys
import mobi.parchment.showcase.ui.viewhost.SpatialViewHostStage

private const val KEY_SPATIAL_MODE: String = "spatial_mode"
private const val KEY_SPATIAL_ACTION: String = "spatial_action"
private const val KEY_SPATIAL_PINNED: String = "spatial_pinned"

@Stable
internal class SpatialGalleryUiState(
    initialMode: SpatialGalleryMode = SpatialGalleryMode.COVER_FLOW_3D,
) {
    var mode: SpatialGalleryMode by mutableStateOf(initialMode)
    var lastAction: String by mutableStateOf("init")
    var pinnedIds: PinnedIdSet by mutableStateOf(PinnedIdSet())

    fun saveToBundle(): Bundle =
        Bundle().apply {
            putString(KEY_SPATIAL_MODE, mode.code)
            putString(KEY_SPATIAL_ACTION, lastAction)
            putLongArray(KEY_SPATIAL_PINNED, pinnedIds.ids.toLongArray())
        }

    fun restoreFromBundle(bundle: Bundle) {
        mode = SpatialGalleryMode.fromCode(bundle.getString(KEY_SPATIAL_MODE))
        lastAction = bundle.getString(KEY_SPATIAL_ACTION) ?: "init"
        val savedPins = bundle.getLongArray(KEY_SPATIAL_PINNED)
        pinnedIds = if (savedPins != null) PinnedIdSet(savedPins.toSet()) else PinnedIdSet()
    }

    fun togglePin(id: Long) {
        val nextPinned = id !in pinnedIds
        val updated = if (nextPinned) pinnedIds.ids + id else pinnedIds.ids - id
        pinnedIds = PinnedIdSet(updated)
        lastAction = if (nextPinned) "pin:$id" else "unpin:$id"
    }

    fun clearPins() {
        pinnedIds = PinnedIdSet()
        lastAction = "pins:cleared"
    }

    fun selectMode(next: SpatialGalleryMode) {
        mode = next
        lastAction = "mode:${next.code}"
    }

    fun formatStatus(
        engine: ShowcaseEngine,
        deck: ParchmentCardDeckState,
    ): String =
        "g6:${engine.code} mode=${mode.code} circular=${mode.isCircular} " +
            "top=${deck.topIndex} dismissed=${deck.dismissedCount} action=$lastAction pinned=${pinnedIds.size}"
}

@Stable
internal class SpatialStage(
    val artifacts: SpatialArtifactList,
    val ui: SpatialGalleryUiState,
    val deck: SpatialDeckDriver,
) {
    fun dispatch(command: SpatialDeckCommand) {
        ui.lastAction = deck.dispatch(command)
    }

    fun reset() = dispatch(SpatialDeckCommand.RESET)

    fun dismissViewCard(
        id: Long,
        direction: String,
    ) {
        val topId = artifacts.items.getOrNull(deck.state.topIndex)?.id
        deckDismissal(topId, id, direction)?.let(::dispatch)
    }

    fun promote(id: Long) {
        val index = artifacts.items.indexOfFirst { it.id == id }
        if (index >= deck.state.topIndex) {
            deck.state.bringToFront(index)
            ui.lastAction = "focus:$index"
        }
    }

    fun handleShortcut(
        key: Key,
        contentFocused: Boolean,
        repeated: Boolean,
    ): Boolean {
        val deckFocused = contentFocused && ui.mode == SpatialGalleryMode.CARD_DECK
        val command = if (deckFocused) deckCommand(key) else null
        val forward = ShowcaseTvKeys.isNextModeKey(key)
        if (command == null && !forward && !ShowcaseTvKeys.isPrevModeKey(key)) return false
        // In particular, holding L1 after the final undo must not start cycling modes.
        if (!repeated) {
            if (command != null) dispatch(command) else ui.selectMode(adjacentSpatialMode(ui.mode, forward))
        }
        return true
    }

    private fun deckCommand(key: Key): SpatialDeckCommand? =
        when (key) {
            Key.ButtonL1, Key.ButtonB, Key.Backspace, Key.Delete ->
                SpatialDeckCommand.UNDO.takeIf { deck.state.canUndo }
            Key.DirectionLeft -> SpatialDeckCommand.DISMISS_LEFT.takeIf { deck.state.topIndex < artifacts.size }
            Key.DirectionRight -> SpatialDeckCommand.DISMISS_RIGHT.takeIf { deck.state.topIndex < artifacts.size }
            else -> null
        }
}

private val spatialSaver =
    Saver<SpatialGalleryUiState, Bundle>(
        save = { it.saveToBundle() },
        restore = { bundle -> SpatialGalleryUiState().apply { restoreFromBundle(bundle) } },
    )

@Composable
internal fun SpatialGalleryScreen(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
    initialMode: SpatialGalleryMode = SpatialGalleryMode.COVER_FLOW_3D,
) {
    val artifacts = remember { buildSpatialArtifacts() }
    val uiState = rememberSaveable(saver = spatialSaver) { SpatialGalleryUiState(initialMode) }
    val deck = rememberParchmentCardDeckState()
    val stage =
        remember(artifacts, uiState, deck) {
            SpatialStage(artifacts, uiState, SpatialDeckDriver(deck, artifacts.size))
        }
    ShowcaseStageScaffold(
        chrome = chrome,
        callbacks = callbacks,
        statusTag = "g6:status",
        statusProvider = { uiState.formatStatus(chrome.engine, deck) },
        controlsContent = {
            SpatialCardChrome.ControlsSheetSection(
                pinnedCount = uiState.pinnedIds.size,
                isDeckMode = uiState.mode == SpatialGalleryMode.CARD_DECK,
                onClearPins = uiState::clearPins,
                onResetDeck = stage::reset,
            )
        },
    ) {
        SpatialStageColumn(chrome, stage) { callbacks.onSelectLoadState(FeedLoadState.READY) }
    }
}

@Composable
private fun SpatialStageColumn(
    chrome: ShowcaseStageChromeState,
    stage: SpatialStage,
    onRestore: () -> Unit,
) {
    val focusHost = LocalShowcaseTvFocusHost.current
    val mode = stage.ui.mode
    val deck = stage.deck.state
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current
    var size by remember { mutableStateOf(IntSize.Zero) }
    var contentFocused by remember { mutableStateOf(false) }
    DisposableEffect(focusHost) {
        focusHost.stagePrimaryAttached = true
        onDispose { focusHost.stagePrimaryAttached = false }
    }
    Column(
        Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown || chrome.controlsOpen) return@onPreviewKeyEvent false
            val repeated = event.nativeKeyEvent.repeatCount > 0
            val focused = contentFocused && chrome.loadState == FeedLoadState.READY
            val handled = stage.handleShortcut(event.key, focused, repeated)
            if (handled && !repeated) audio.playClick(view)
            handled
        },
    ) {
        if (!chrome.stageOnly) SpatialModeStrip(mode, stage.ui::selectMode)
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { size = it }
                .focusRequester(focusHost.stagePrimaryRequester)
                .onFocusChanged { contentFocused = it.hasFocus }
                .focusGroup()
                .semantics { testTag = "spatial_stage" },
        ) {
            SpatialContent(chrome, stage, size, { contentFocused }, onRestore)
        }
        if (!chrome.stageOnly && mode == SpatialGalleryMode.CARD_DECK) {
            SpatialDeckActionBar({ deck.dismissedCount }, stage::dispatch)
        }
    }
}

@Composable
private fun SpatialRenderer(
    chrome: ShowcaseStageChromeState,
    stage: SpatialStage,
    viewport: DpSize,
) {
    val mode = stage.ui.mode
    val deck = stage.deck.state
    val tv = LocalShowcaseTvConfig.current.isTv
    val top = if (mode == SpatialGalleryMode.CARD_DECK) deck.topIndex else 0
    val focus = remember { SpatialCardFocus() }
    val focusHost = LocalShowcaseTvFocusHost.current
    var lastFocusedId by rememberSaveable { mutableLongStateOf(stage.artifacts[0].id) }
    LaunchedEffect(mode, chrome.engine, top) {
        if (tv && !chrome.controlsOpen && !focusHost.isModalActive) {
            if (chrome.engine == ShowcaseEngine.PARCHMENT_VIEW) {
                if (!focusHost.requestStageContentFocus()) return@LaunchedEffect
            } else {
                focus.pendingId = if (mode == SpatialGalleryMode.CARD_DECK) stage.artifacts[top].id else lastFocusedId
            }
        }
    }
    val cards = remember(stage, focus) { SpatialCards(stage, focus) { lastFocusedId = it } }
    when (chrome.engine) {
        ShowcaseEngine.PARCHMENT_NATIVE -> SpatialNativeStage(cards, viewport)
        ShowcaseEngine.PARCHMENT_VIEW ->
            SpatialViewHostStage(
                mode = mode,
                artifacts = stage.artifacts,
                topIndex = top,
                viewport = viewport,
                pinnedIds = stage.ui.pinnedIds,
                onTogglePin = stage.ui::togglePin,
                onDismiss = stage::dismissViewCard,
                onPromote = stage::promote,
            )
        ShowcaseEngine.FOUNDATION -> SpatialFoundationStage(cards, viewport)
    }
}

@Composable
private fun SpatialContent(
    chrome: ShowcaseStageChromeState,
    stage: SpatialStage,
    size: IntSize,
    hasContentFocus: () -> Boolean,
    onRestore: () -> Unit,
) {
    val mode = stage.ui.mode
    val deck = stage.deck.state
    val states = rememberSaveableStateHolder()
    when {
        chrome.loadState == FeedLoadState.ERROR ->
            CoastalErrorState(message = "3D spatial catalog unavailable.", onRetry = onRestore)
        chrome.loadState == FeedLoadState.EMPTY || stage.artifacts.isEmpty() ->
            CoastalEmptyState(message = "No spatial cards loaded.", onRestore = onRestore)
        mode == SpatialGalleryMode.CARD_DECK && deck.topIndex >= stage.artifacts.size -> {
            // Capture focus before the final card detaches so B still belongs to the deck.
            val keepFocus = LocalShowcaseTvConfig.current.isTv && hasContentFocus() && !chrome.controlsOpen
            val host = LocalShowcaseTvFocusHost.current
            LaunchedEffect(Unit) {
                if (keepFocus && !host.isModalActive) host.requestStageContentFocus()
            }
            SpatialCardChrome.EmptyDeck(stage.artifacts.size, stage::reset)
        }
        size.width > 0 && size.height > 0 ->
            states.SaveableStateProvider("${chrome.engine.code}:${mode.code}") {
                val viewport = with(LocalDensity.current) { DpSize(size.width.toDp(), size.height.toDp()) }
                SpatialRenderer(chrome, stage, viewport)
            }
    }
}
