// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.os.Bundle
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.LazyParchmentPager
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentSpatialMotionPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.parchmentSpatialMotion
import mobi.parchment.compose.lazy.parchmentTapToFocus
import mobi.parchment.compose.lazy.rememberParchmentCardDeckState
import mobi.parchment.compose.lazy.rememberParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

private const val SPATIAL_SHELF_CARD_W_DP: Int = 212
private const val SPATIAL_CARD_H_DP: Int = 264
private const val SPATIAL_STAGE_PAD_V_DP: Int = 16
private const val SPATIAL_PAGER_MIN_PAD_H_DP: Int = 24
private const val SPATIAL_PAGER_PAD_DIVISOR: Int = 4
private const val SPATIAL_DECK_PAD_H_DP: Int = 24
private const val SPATIAL_DECK_HEIGHT_DP: Int = 304
private const val SPATIAL_DECK_CARD_H_DP: Int = 280
private const val SPATIAL_HEADER_START_DP: Int = 10
private const val SPATIAL_HEADER_END_DP: Int = 4
private const val SPATIAL_HEADER_TOP_DP: Int = 4
private const val SPATIAL_SCRIM_TOP_DP: Int = 36
private const val SPATIAL_PIN_TOUCH_DP: Int = 48
private const val SPATIAL_PIN_PAD_H_DP: Int = 10
private const val SPATIAL_PIN_PAD_V_DP: Int = 5
private const val SPATIAL_MAX_LINES: Int = 2
private const val SPATIAL_HALF_DIVISOR: Int = 2
private const val SPATIAL_PREFETCH_LOOKAHEAD: Int = 3
private const val KEY_SPATIAL_MODE: String = "spatial_mode"
private const val KEY_SPATIAL_ACTION: String = "spatial_action"
private const val KEY_SPATIAL_PINNED: String = "spatial_pinned"

internal enum class SpatialDeckCommand {
    DISMISS_LEFT,
    DISMISS_RIGHT,
    DISMISS_UP,
    UNDO,
    RESET,
}

@Stable
private class SpatialGalleryUiState(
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

    fun dispatchDeck(
        engine: ShowcaseEngine,
        artifactCount: Int,
        command: SpatialDeckCommand,
        handles: SpatialDeckHandles,
    ) {
        if (engine == ShowcaseEngine.PARCHMENT_VIEW) {
            val syncAction = applyViewDeckAction(handles.viewDeck, command)
            if (syncAction != null) lastAction = syncAction
        } else {
            val state = if (engine == ShowcaseEngine.FOUNDATION) handles.foundationState else handles.nativeState
            lastAction = applyComposeDeckAction(state, artifactCount, command)
        }
    }

    fun formatStatus(
        engine: ShowcaseEngine,
        handles: SpatialDeckHandles,
    ): String {
        val activeTop = handles.activeTop(engine)
        val activeDismissed = handles.activeDismissed(engine)
        return "g6:${engine.code} mode=${mode.code} circular=${mode.isCircular} " +
            "top=$activeTop dismissed=$activeDismissed action=$lastAction pinned=${pinnedIds.size}"
    }
}

@Stable
private class SpatialDeckHandles(
    val nativeState: ParchmentCardDeckState,
    val foundationState: ParchmentCardDeckState,
    val viewDeck: ViewDeckUiState,
    val onTogglePin: (Long) -> Unit,
) {
    fun activeTop(engine: ShowcaseEngine): Int =
        when (engine) {
            ShowcaseEngine.PARCHMENT_NATIVE -> nativeState.topIndex
            ShowcaseEngine.PARCHMENT_VIEW -> viewDeck.topIndex
            ShowcaseEngine.FOUNDATION -> foundationState.topIndex
        }

    fun activeDismissed(engine: ShowcaseEngine): Int =
        when (engine) {
            ShowcaseEngine.PARCHMENT_NATIVE -> nativeState.dismissedCount
            ShowcaseEngine.PARCHMENT_VIEW -> viewDeck.dismissedCount
            ShowcaseEngine.FOUNDATION -> foundationState.dismissedCount
        }
}

@Stable
private class FixedSpatialExtentProvider(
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
    ): Long = if (extentPx > 0) exclusiveEnd.toLong() * extentPx.toLong() else -1L
}

@Composable
internal fun SpatialGalleryScreen(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
    initialMode: SpatialGalleryMode = SpatialGalleryMode.COVER_FLOW_3D,
) {
    val artifacts = remember { buildSpatialArtifacts() }
    val uiState = rememberSaveable(saver = SpatialCardChrome.stateSaver()) { SpatialGalleryUiState(initialMode) }
    val nativeDeckState = rememberParchmentCardDeckState()
    val foundationDeckState = rememberParchmentCardDeckState()
    val viewDeck =
        rememberSaveable(artifacts, saver = viewDeckUiStateSaver(artifacts)) { ViewDeckUiState() }
            .also { it.bindArtifacts(artifacts) }
    val handles =
        remember(nativeDeckState, foundationDeckState, viewDeck, uiState) {
            SpatialDeckHandles(nativeDeckState, foundationDeckState, viewDeck, uiState::togglePin)
        }
    val dispatchDeck: (SpatialDeckCommand) -> Unit = { cmd ->
        uiState.dispatchDeck(chrome.engine, artifacts.size, cmd, handles)
    }
    val resetDeck: () -> Unit = { dispatchDeck(SpatialDeckCommand.RESET) }

    ShowcaseStageScaffold(
        chrome = chrome,
        callbacks = callbacks,
        statusTag = "g6:status",
        statusProvider = { uiState.formatStatus(chrome.engine, handles) },
        controlsContent = {
            SpatialCardChrome.ControlsSheetSection(
                pinnedCount = uiState.pinnedIds.size,
                isDeckMode = uiState.mode == SpatialGalleryMode.CARD_DECK,
                onClearPins = { uiState.clearPins() },
                onResetDeck = resetDeck,
            )
        },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (!chrome.stageOnly) SpatialModeStrip(mode = uiState.mode, onSelectMode = { uiState.selectMode(it) })
            Box(Modifier.weight(1f).fillMaxWidth().semantics { testTag = "spatial_stage" }) {
                SpatialStageContent(
                    chrome = chrome,
                    mode = uiState.mode,
                    artifacts = artifacts,
                    pinnedIds = uiState.pinnedIds,
                    handles = handles,
                    onAction = { uiState.lastAction = it },
                    onDeckReset = resetDeck,
                    onRestore = { callbacks.onSelectLoadState(FeedLoadState.READY) },
                )
            }
            if (!chrome.stageOnly && uiState.mode == SpatialGalleryMode.CARD_DECK) {
                SpatialDeckActionBar(
                    dismissedProvider = { handles.activeDismissed(chrome.engine) },
                    onDeckCommand = dispatchDeck,
                )
            }
        }
    }
}

private fun applyComposeDeckAction(
    state: ParchmentCardDeckState,
    itemCount: Int,
    command: SpatialDeckCommand,
): String =
    when (command) {
        SpatialDeckCommand.DISMISS_LEFT ->
            if (state.topIndex < itemCount) {
                state.dismiss(ParchmentCardSwipeDirection.LEFT)
                "dismiss:left"
            } else {
                "deck:empty"
            }
        SpatialDeckCommand.DISMISS_RIGHT ->
            if (state.topIndex < itemCount) {
                state.dismiss(ParchmentCardSwipeDirection.RIGHT)
                "dismiss:right"
            } else {
                "deck:empty"
            }
        SpatialDeckCommand.DISMISS_UP ->
            if (state.topIndex < itemCount) {
                state.dismiss(ParchmentCardSwipeDirection.UP)
                "dismiss:up"
            } else {
                "deck:empty"
            }
        SpatialDeckCommand.UNDO -> if (state.undo()) "undo" else "undo:empty"
        SpatialDeckCommand.RESET -> {
            state.reset(0)
            "reset"
        }
    }

@Composable
private fun SpatialModeStrip(
    mode: SpatialGalleryMode,
    onSelectMode: (SpatialGalleryMode) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics { testTag = "spatial:mode_strip" }
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
    ) {
        for (candidate in SpatialGalleryMode.entries) {
            CoastalChip(
                label = candidate.label,
                selected = candidate == mode,
                tag = candidate.testTag,
                onClick = { onSelectMode(candidate) },
            )
        }
    }
}

@Composable
private fun SpatialDeckActionBar(
    dismissedProvider: () -> Int,
    onDeckCommand: (SpatialDeckCommand) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val dismissedCount by remember(dismissedProvider) { derivedStateOf { dismissedProvider() } }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics { testTag = "spatial:deck_bar" }
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
    ) {
        CoastalChip("Nope", tag = "spatial_deck_nope") { onDeckCommand(SpatialDeckCommand.DISMISS_LEFT) }
        CoastalChip("Super", tag = "spatial_deck_super") { onDeckCommand(SpatialDeckCommand.DISMISS_UP) }
        CoastalChip("Undo ($dismissedCount)", tag = "spatial_deck_undo") { onDeckCommand(SpatialDeckCommand.UNDO) }
        CoastalChip("Like", selected = true, tag = "spatial_deck_like") {
            onDeckCommand(SpatialDeckCommand.DISMISS_RIGHT)
        }
        CoastalChip("Reset", tag = "spatial_deck_reset") { onDeckCommand(SpatialDeckCommand.RESET) }
    }
}

@Composable
private fun SpatialStageContent(
    chrome: ShowcaseStageChromeState,
    mode: SpatialGalleryMode,
    artifacts: SpatialArtifactList,
    pinnedIds: PinnedIdSet,
    handles: SpatialDeckHandles,
    onAction: (String) -> Unit,
    onDeckReset: () -> Unit,
    onRestore: () -> Unit,
) {
    when {
        chrome.loadState == FeedLoadState.ERROR -> {
            CoastalErrorState(message = "3D spatial catalog unavailable.", onRetry = onRestore)
        }
        chrome.loadState == FeedLoadState.EMPTY || artifacts.isEmpty() -> {
            CoastalEmptyState(message = "No spatial cards loaded.", onRestore = onRestore)
        }
        chrome.engine == ShowcaseEngine.PARCHMENT_NATIVE -> {
            SpatialNativeStage(
                mode = mode,
                artifacts = artifacts,
                deckState = handles.nativeState,
                pinnedIds = pinnedIds,
                onTogglePin = handles.onTogglePin,
                onDeckDismissed = { dir -> onAction("dismiss:${dir.name.lowercase()}") },
                onDeckReset = onDeckReset,
            )
        }
        chrome.engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            SpatialViewHostStage(
                mode = mode,
                artifacts = artifacts,
                viewDeck = handles.viewDeck,
                pinnedIds = pinnedIds,
                onTogglePin = handles.onTogglePin,
                onDeckAction = onAction,
                onDeckReset = onDeckReset,
            )
        }
        else -> {
            SpatialFoundationStage(
                mode = mode,
                artifacts = artifacts,
                deckState = handles.foundationState,
                pinnedIds = pinnedIds,
                onTogglePin = handles.onTogglePin,
                onDeckReset = onDeckReset,
            )
        }
    }
}

@Composable
private fun SpatialNativeStage(
    mode: SpatialGalleryMode,
    artifacts: SpatialArtifactList,
    deckState: ParchmentCardDeckState,
    pinnedIds: PinnedIdSet,
    onTogglePin: (Long) -> Unit,
    onDeckDismissed: (ParchmentCardSwipeDirection) -> Unit,
    onDeckReset: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val coverFlowState = rememberParchmentState()
    val wheelState = rememberParchmentState()
    val accordionState = rememberParchmentState()
    val helixState = rememberParchmentState()
    val cubeState = rememberParchmentState()
    val bookState = rememberParchmentState()
    val coverFlowPolicy = remember { ParchmentMotionPresets.coverFlow3D() }
    val wheelPolicy = remember { ParchmentMotionPresets.cylindricalWheel() }
    val accordionPolicy = remember { ParchmentMotionPresets.accordionFold() }
    val helixPolicy = remember { ParchmentMotionPresets.helixDepthWheel() }
    val cubePolicy = remember { ParchmentMotionPresets.cardCube() }
    val bookPolicy = remember { ParchmentMotionPresets.bookFlip() }

    when (mode) {
        SpatialGalleryMode.COVER_FLOW_3D ->
            SpatialNativeShelf(
                artifacts,
                coverFlowState,
                false,
                tokens.spacing.md,
                coverFlowPolicy,
                pinnedIds,
                onTogglePin,
            )
        SpatialGalleryMode.CYLINDRICAL_WHEEL ->
            SpatialNativeShelf(artifacts, wheelState, true, tokens.spacing.md, wheelPolicy, pinnedIds, onTogglePin)
        SpatialGalleryMode.ACCORDION ->
            SpatialNativeShelf(artifacts, accordionState, false, 0.dp, accordionPolicy, pinnedIds, onTogglePin)
        SpatialGalleryMode.HELIX_DEPTH ->
            SpatialNativeShelf(artifacts, helixState, false, tokens.spacing.md, helixPolicy, pinnedIds, onTogglePin)
        SpatialGalleryMode.CARD_CUBE ->
            SpatialNativePager(artifacts, cubeState, cubePolicy, pinnedIds, onTogglePin)
        SpatialGalleryMode.BOOK_FLIP ->
            SpatialNativePager(artifacts, bookState, bookPolicy, pinnedIds, onTogglePin)
        SpatialGalleryMode.CARD_DECK ->
            SpatialNativeCardDeck(artifacts, deckState, pinnedIds, onTogglePin, onDeckDismissed, onDeckReset)
    }
}

@Composable
private fun SpatialNativeShelf(
    artifacts: SpatialArtifactList,
    state: ParchmentState,
    circular: Boolean,
    spacing: Dp,
    policy: ParchmentSpatialMotionPolicy,
    pinnedIds: PinnedIdSet,
    onTogglePin: (Long) -> Unit,
) {
    val flingBehavior = rememberParchmentSnapFlingBehavior(state = state)
    val density = LocalDensity.current
    val cardWidthPx = with(density) { SPATIAL_SHELF_CARD_W_DP.dp.roundToPx() }
    val cardHeightPx = with(density) { SPATIAL_CARD_H_DP.dp.roundToPx() }
    val extentProvider = remember(cardWidthPx) { FixedSpatialExtentProvider(cardWidthPx) }
    SideEffect {
        if (state.candidateOverscanPx != cardWidthPx) {
            state.candidateOverscanPx = cardWidthPx
        }
    }
    SpatialCardChrome.PrefetchEffect(state, artifacts, cardWidthPx, cardHeightPx)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val horizontalPad = ((maxWidth - SPATIAL_SHELF_CARD_W_DP.dp) / SPATIAL_HALF_DIVISOR).coerceAtLeast(0.dp)
        val verticalPad =
            ((maxHeight - SPATIAL_CARD_H_DP.dp) / SPATIAL_HALF_DIVISOR).coerceAtLeast(SPATIAL_STAGE_PAD_V_DP.dp)
        LazyParchmentShelf(
            modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
            state = state,
            contentPadding = PaddingValues(horizontal = horizontalPad, vertical = verticalPad),
            spacing = spacing,
            extentProvider = extentProvider,
            circular = circular,
            flingBehavior = flingBehavior,
            clipToPadding = false,
        ) {
            items(count = artifacts.size, key = { artifacts[it].id }) { index ->
                val artifact = artifacts[index]
                SpatialCardChrome.ArtifactCard(
                    artifact = artifact,
                    isPinned = artifact.id in pinnedIds,
                    onTogglePin = { onTogglePin(artifact.id) },
                    modifier =
                        Modifier
                            .width(SPATIAL_SHELF_CARD_W_DP.dp)
                            .height(SPATIAL_CARD_H_DP.dp)
                            .parchmentSpatialMotion(state, index, policy)
                            .parchmentTapToFocus(state, index),
                )
            }
        }
    }
}

@Composable
private fun SpatialNativePager(
    artifacts: SpatialArtifactList,
    state: ParchmentState,
    policy: ParchmentSpatialMotionPolicy,
    pinnedIds: PinnedIdSet,
    onTogglePin: (Long) -> Unit,
) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val horizontalPad = (maxWidth / SPATIAL_PAGER_PAD_DIVISOR).coerceAtLeast(SPATIAL_PAGER_MIN_PAD_H_DP.dp)
        val verticalPad =
            ((maxHeight - SPATIAL_CARD_H_DP.dp) / SPATIAL_HALF_DIVISOR).coerceAtLeast(SPATIAL_STAGE_PAD_V_DP.dp)
        val pageWidthPx = with(density) { (maxWidth - horizontalPad * 2).coerceAtLeast(1.dp).roundToPx() }
        val pageHeightPx = with(density) { SPATIAL_CARD_H_DP.dp.roundToPx() }
        SideEffect {
            if (state.candidateOverscanPx != pageWidthPx) {
                state.candidateOverscanPx = pageWidthPx
            }
        }
        SpatialCardChrome.PrefetchEffect(state, artifacts, pageWidthPx, pageHeightPx)

        LazyParchmentPager(
            modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
            state = state,
            contentPadding = PaddingValues(horizontal = horizontalPad, vertical = verticalPad),
        ) {
            items(count = artifacts.size, key = { artifacts[it].id }) { index ->
                val artifact = artifacts[index]
                SpatialCardChrome.ArtifactCard(
                    artifact = artifact,
                    isPinned = artifact.id in pinnedIds,
                    onTogglePin = { onTogglePin(artifact.id) },
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .parchmentSpatialMotion(state, index, policy),
                )
            }
        }
    }
}

@Composable
private fun SpatialNativeCardDeck(
    artifacts: SpatialArtifactList,
    deckState: ParchmentCardDeckState,
    pinnedIds: PinnedIdSet,
    onTogglePin: (Long) -> Unit,
    onDismissed: (ParchmentCardSwipeDirection) -> Unit,
    onReset: () -> Unit,
) {
    if (deckState.topIndex >= artifacts.size) {
        SpatialCardChrome.EmptyDeck(artifacts.size, onReset)
        return
    }
    BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val deckHeight = SPATIAL_DECK_HEIGHT_DP.dp.coerceAtMost(maxHeight)
        LazyParchmentCardDeck(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = SPATIAL_DECK_PAD_H_DP.dp)
                    .height(deckHeight),
            state = deckState,
            onCardDismissed = { _, _, direction -> onDismissed(direction) },
        ) {
            items(count = artifacts.size, key = { artifacts[it].id }) { index ->
                val artifact = artifacts[index]
                Box(modifier = Modifier.fillMaxSize()) {
                    SpatialCardChrome.ArtifactCard(
                        artifact = artifact,
                        isPinned = artifact.id in pinnedIds,
                        onTogglePin = { onTogglePin(artifact.id) },
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (index == deckState.topIndex) {
                        SpatialSwipeBadges(
                            progressX = { deckState.swipeProgressX },
                            progressY = { deckState.swipeProgressY },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpatialFoundationStage(
    mode: SpatialGalleryMode,
    artifacts: SpatialArtifactList,
    deckState: ParchmentCardDeckState,
    pinnedIds: PinnedIdSet,
    onTogglePin: (Long) -> Unit,
    onDeckReset: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        if (mode == SpatialGalleryMode.CARD_DECK) {
            val current = artifacts.items.getOrNull(deckState.topIndex)
            if (current != null) {
                val cardHeight = SPATIAL_DECK_CARD_H_DP.dp.coerceAtMost(maxHeight)
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth()
                            .padding(horizontal = SPATIAL_DECK_PAD_H_DP.dp)
                            .height(cardHeight),
                ) {
                    SpatialCardChrome.ArtifactCard(
                        artifact = current,
                        isPinned = current.id in pinnedIds,
                        onTogglePin = { onTogglePin(current.id) },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                SpatialCardChrome.EmptyDeck(artifacts.size, onDeckReset)
            }
        } else {
            val horizontalPad =
                ((maxWidth - SPATIAL_SHELF_CARD_W_DP.dp) / SPATIAL_HALF_DIVISOR).coerceAtLeast(tokens.spacing.md)
            LazyRow(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = horizontalPad, vertical = SPATIAL_STAGE_PAD_V_DP.dp),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(items = artifacts.items, key = { it.id }) { artifact ->
                    SpatialCardChrome.ArtifactCard(
                        artifact = artifact,
                        isPinned = artifact.id in pinnedIds,
                        onTogglePin = { onTogglePin(artifact.id) },
                        modifier = Modifier.width(SPATIAL_SHELF_CARD_W_DP.dp).height(SPATIAL_CARD_H_DP.dp),
                    )
                }
            }
        }
    }
}

@Immutable
private object SpatialCardChrome {
    fun stateSaver(): Saver<SpatialGalleryUiState, Bundle> =
        Saver(
            save = { it.saveToBundle() },
            restore = { bundle -> SpatialGalleryUiState().apply { restoreFromBundle(bundle) } },
        )

    @Composable
    fun PrefetchEffect(
        state: ParchmentState,
        artifacts: SpatialArtifactList,
        cardWidthPx: Int,
        cardHeightPx: Int,
    ) {
        val artworkCache = LocalCoastalArtworkCache.current
        LaunchedEffect(state, artifacts, artworkCache, cardWidthPx, cardHeightPx) {
            if (artworkCache != null) {
                val observer =
                    ParchmentWorkingRangeObserver { entered, _, _ ->
                        for (idx in entered) {
                            if (idx in artifacts.items.indices) {
                                val artifact = artifacts[idx]
                                artworkCache.prewarm(artifact.artworkRes, artifact.framing, cardWidthPx, cardHeightPx)
                            }
                        }
                    }
                state.prefetchConfig = ParchmentPrefetchConfig(SPATIAL_PREFETCH_LOOKAHEAD, observer)
            }
        }
    }

    @Composable
    fun ControlsSheetSection(
        pinnedCount: Int,
        isDeckMode: Boolean,
        onClearPins: () -> Unit,
        onResetDeck: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
            BasicText(text = "SPATIAL FOLIO ACTIONS", style = typography.eyebrow)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            ) {
                CoastalChip(
                    label = "Clear Pins ($pinnedCount)",
                    selected = pinnedCount > 0,
                    tag = "g6:clear_pins",
                    onClick = onClearPins,
                )
                if (isDeckMode) {
                    CoastalChip(label = "Reset Deck", tag = "g6:controls_reset_deck", onClick = onResetDeck)
                }
            }
        }
    }

    @Composable
    fun EmptyDeck(
        totalCount: Int,
        onReset: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm, Alignment.CenterVertically),
        ) {
            BasicText(text = "All $totalCount cards reviewed", style = typography.cardTitle)
            CoastalChip(label = "Reset Deck", selected = true, tag = "spatial_deck_empty_reset", onClick = onReset)
        }
    }

    @Composable
    fun ArtifactCard(
        artifact: SpatialArtifact,
        isPinned: Boolean,
        onTogglePin: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val shapes = LocalCoastalShapes.current
        val accentColor = Color(artifact.accent)
        val borderColor = if (isPinned) accentColor else tokens.colors.surfaces.outline

        Box(
            modifier =
                modifier
                    .clip(shapes.card)
                    .background(tokens.colors.surfaces.surface)
                    .border(SHOWCASE_BORDER_DP.dp, borderColor, shapes.card),
        ) {
            CoastalArtworkCanvas(
                resId = artifact.artworkRes,
                framing = artifact.framing,
                modifier = Modifier.matchParentSize(),
            )
            CardHeader(
                artifact = artifact,
                accentColor = accentColor,
                isPinned = isPinned,
                onTogglePin = onTogglePin,
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
            )
            Column(
                modifier =
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(tokens.colors.semantic.scrimBrush)
                        .padding(
                            start = tokens.spacing.md,
                            top = SPATIAL_SCRIM_TOP_DP.dp,
                            end = tokens.spacing.md,
                            bottom = tokens.spacing.md,
                        ),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
            ) {
                BasicText(
                    text = artifact.title,
                    style = typography.cardTitle.copy(color = Color.White),
                    maxLines = SPATIAL_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    text = artifact.subtitle,
                    style = typography.caption,
                    maxLines = SPATIAL_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    @Composable
    private fun CardHeader(
        artifact: SpatialArtifact,
        accentColor: Color,
        isPinned: Boolean,
        onTogglePin: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val tokens = LocalCoastalTokens.current
        Row(
            modifier =
                modifier.padding(
                    start = SPATIAL_HEADER_START_DP.dp,
                    top = SPATIAL_HEADER_TOP_DP.dp,
                    end = SPATIAL_HEADER_END_DP.dp,
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoastalBadgePill(
                label = artifact.badge,
                background = tokens.colors.atlas.legend,
                textColor = Color.White,
                borderColor = accentColor,
            )
            PinButton(
                artifact = artifact,
                accentColor = accentColor,
                isPinned = isPinned,
                onTogglePin = onTogglePin,
            )
        }
    }

    @Composable
    private fun PinButton(
        artifact: SpatialArtifact,
        accentColor: Color,
        isPinned: Boolean,
        onTogglePin: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val shapes = LocalCoastalShapes.current
        val pinBg = if (isPinned) accentColor else tokens.colors.atlas.legend
        val pinInk = if (isPinned) tokens.colors.ink.onAccent else Color.White
        val pinLabel = if (isPinned) "★ Pinned" else "★ Pin"
        val pinDescription = if (isPinned) "Pinned ${artifact.title}" else "Pin ${artifact.title}"

        Box(
            modifier =
                Modifier
                    .widthIn(min = SPATIAL_PIN_TOUCH_DP.dp)
                    .heightIn(min = SPATIAL_PIN_TOUCH_DP.dp)
                    .semantics(mergeDescendants = true) {
                        testTag = "spatial_card_star_${artifact.id}"
                        contentDescription = pinDescription
                    }.clickable(role = Role.Button, onClick = onTogglePin),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier =
                    Modifier
                        .clip(shapes.pill)
                        .background(pinBg)
                        .border(SHOWCASE_BORDER_DP.dp, accentColor, shapes.pill)
                        .padding(horizontal = SPATIAL_PIN_PAD_H_DP.dp, vertical = SPATIAL_PIN_PAD_V_DP.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = pinLabel,
                    style = typography.monoBadge.copy(color = pinInk),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
