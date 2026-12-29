// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.os.Bundle
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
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
import mobi.parchment.compose.lazy.parchmentFocusToAlign
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.parchmentSpatialMotion
import mobi.parchment.compose.lazy.parchmentTapToFocus
import mobi.parchment.compose.lazy.rememberParchmentCardDeckState
import mobi.parchment.compose.lazy.rememberParchmentSnapFlingBehavior
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

private const val SPATIAL_SHELF_CARD_W_DP: Int = 212
private const val SPATIAL_CARD_H_DP: Int = 264
private const val SPATIAL_MIN_CARD_H_DP: Int = 160
private const val SPATIAL_STAGE_PAD_V_DP: Int = 16
private const val SPATIAL_PAGER_MIN_PAD_H_DP: Int = 24
private const val SPATIAL_PAGER_PAD_DIVISOR: Int = 4
private const val SPATIAL_DECK_PAD_H_DP: Int = 24
private const val SPATIAL_DECK_MAX_WIDTH_DP: Int = 440
private const val SPATIAL_DECK_HEIGHT_DP: Int = 304
private const val SPATIAL_DECK_CARD_H_DP: Int = 280
private const val SPATIAL_FOCUS_RETRY_FRAMES: Int = 24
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
private class SpatialCardFocusRegistry {
    private val requesters: HashMap<Long, FocusRequester> = HashMap()
    private val attachedIds: HashSet<Long> = HashSet()

    fun requesterFor(id: Long): FocusRequester = requesters.getOrPut(id) { FocusRequester() }

    fun setAttached(
        id: Long,
        attached: Boolean,
    ) {
        if (attached) {
            if (!attachedIds.add(id)) return
        } else {
            if (!attachedIds.remove(id)) return
        }
    }

    fun tryRequestFocus(id: Long?): Boolean {
        val requester = id?.let { requesters[it] }
        return id != null && requester != null && id in attachedIds && requester.requestFocus()
    }
}

@Stable
private class SpatialDeckHandles(
    val nativeState: ParchmentCardDeckState,
    val foundationState: ParchmentCardDeckState,
    val viewDeck: ViewDeckUiState,
    val cardFocus: SpatialCardFocusRegistry,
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
    val cardFocus = remember { SpatialCardFocusRegistry() }
    val handles =
        remember(nativeDeckState, foundationDeckState, viewDeck, cardFocus, uiState) {
            SpatialDeckHandles(nativeDeckState, foundationDeckState, viewDeck, cardFocus, uiState::togglePin)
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
        SpatialCardChrome.StageColumn(
            chrome = chrome,
            uiState = uiState,
            artifacts = artifacts,
            handles = handles,
            dispatchDeck = dispatchDeck,
            resetDeck = resetDeck,
            onRestore = { callbacks.onSelectLoadState(FeedLoadState.READY) },
        )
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
    val tvConfig = LocalShowcaseTvConfig.current
    val scrollState = rememberScrollState()
    val chipOffsets = remember { IntArray(SpatialGalleryMode.entries.size) }
    val chipWidths = remember { IntArray(SpatialGalleryMode.entries.size) }
    var viewportWidth by remember { mutableIntStateOf(0) }

    LaunchedEffect(mode, viewportWidth) {
        if (viewportWidth <= 0) return@LaunchedEffect
        val ord = mode.ordinal
        val width = chipWidths[ord]
        if (width > 0) {
            val centered = (chipOffsets[ord] + width / SPATIAL_HALF_DIVISOR - viewportWidth / SPATIAL_HALF_DIVISOR)
            scrollState.animateScrollTo(centered.coerceIn(0, scrollState.maxValue))
        }
    }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .onGloballyPositioned { viewportWidth = it.size.width }
                .semantics { testTag = "spatial:mode_strip" }
                .horizontalScroll(scrollState)
                .padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(if (tvConfig.isTv) tokens.spacing.xs else tokens.spacing.sm),
    ) {
        for (candidate in SpatialGalleryMode.entries) {
            val ord = candidate.ordinal
            val label = if (tvConfig.isTv) SpatialTvKeyOps.tvModeLabel(candidate) else candidate.label
            CoastalChip(
                label = label,
                selected = candidate == mode,
                tag = candidate.testTag,
                modifier =
                    Modifier.onGloballyPositioned { coords ->
                        chipOffsets[ord] = coords.positionInParent().x.toInt()
                        chipWidths[ord] = coords.size.width
                    },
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
                cardFocus = handles.cardFocus,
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
                cardFocus = handles.cardFocus,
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
    cardFocus: SpatialCardFocusRegistry,
    onTogglePin: (Long) -> Unit,
    onDeckDismissed: (ParchmentCardSwipeDirection) -> Unit,
    onDeckReset: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val shelfStates = remember { HashMap<SpatialGalleryMode, ParchmentState>() }
    val state = remember(mode, shelfStates) { shelfStates.getOrPut(mode) { ParchmentState() } }
    val policy = remember(mode) { SpatialTvKeyOps.motionPolicyFor(mode) }

    when (mode) {
        SpatialGalleryMode.CARD_CUBE,
        SpatialGalleryMode.BOOK_FLIP,
        -> SpatialNativePager(artifacts, state, policy, pinnedIds, cardFocus, onTogglePin)
        SpatialGalleryMode.CARD_DECK ->
            SpatialNativeCardDeck(artifacts, deckState, pinnedIds, cardFocus, onTogglePin, onDeckDismissed, onDeckReset)
        else -> {
            val spacing = if (mode == SpatialGalleryMode.ACCORDION) 0.dp else tokens.spacing.md
            SpatialNativeShelf(
                artifacts,
                state,
                mode == SpatialGalleryMode.CYLINDRICAL_WHEEL,
                spacing,
                policy,
                pinnedIds,
                cardFocus,
                onTogglePin,
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun SpatialNativeShelf(
    artifacts: SpatialArtifactList,
    state: ParchmentState,
    circular: Boolean,
    spacing: Dp,
    policy: ParchmentSpatialMotionPolicy,
    pinnedIds: PinnedIdSet,
    cardFocus: SpatialCardFocusRegistry,
    onTogglePin: (Long) -> Unit,
) {
    val flingBehavior = rememberParchmentSnapFlingBehavior(state = state)
    val shapes = LocalCoastalShapes.current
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
        val cardHeight =
            SPATIAL_CARD_H_DP.dp
                .coerceAtMost((maxHeight - SPATIAL_STAGE_PAD_V_DP.dp).coerceAtLeast(SPATIAL_MIN_CARD_H_DP.dp))
                .coerceAtMost(maxHeight)
        val horizontalPad = ((maxWidth - SPATIAL_SHELF_CARD_W_DP.dp) / SPATIAL_HALF_DIVISOR).coerceAtLeast(0.dp)
        val verticalPad =
            ((maxHeight - cardHeight) / SPATIAL_HALF_DIVISOR).coerceAtLeast(0.dp)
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
                    cardFocus = cardFocus,
                    modifier =
                        Modifier
                            .width(SPATIAL_SHELF_CARD_W_DP.dp)
                            .height(cardHeight)
                            .parchmentSpatialMotion(state, index, policy, clipShape = shapes.card)
                            .parchmentTapToFocus(state, index)
                            .parchmentFocusToAlign(state, index),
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
    cardFocus: SpatialCardFocusRegistry,
    onTogglePin: (Long) -> Unit,
) {
    val shapes = LocalCoastalShapes.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val cardHeight =
            SPATIAL_CARD_H_DP.dp
                .coerceAtMost((maxHeight - SPATIAL_STAGE_PAD_V_DP.dp).coerceAtLeast(SPATIAL_MIN_CARD_H_DP.dp))
                .coerceAtMost(maxHeight)
        val horizontalPad = (maxWidth / SPATIAL_PAGER_PAD_DIVISOR).coerceAtLeast(SPATIAL_PAGER_MIN_PAD_H_DP.dp)
        val verticalPad =
            ((maxHeight - cardHeight) / SPATIAL_HALF_DIVISOR).coerceAtLeast(0.dp)
        val pageWidthPx = with(density) { (maxWidth - horizontalPad * 2).coerceAtLeast(1.dp).roundToPx() }
        val pageHeightPx = with(density) { cardHeight.roundToPx().coerceAtLeast(1) }
        SideEffect {
            if (state.candidateOverscanPx != pageWidthPx) {
                state.candidateOverscanPx = pageWidthPx
            }
        }
        SpatialCardChrome.PrefetchEffect(state, artifacts, pageWidthPx, pageHeightPx)

        LazyParchmentPager(
            modifier =
                Modifier
                    .fillMaxSize()
                    .parchmentFrameRate(state)
                    .showcaseKeyDownHandler { key ->
                        SpatialTvKeyOps.handlePagerTurnKey(key, state, artifacts.size, scope, audio, view)
                    },
            state = state,
            contentPadding = PaddingValues(horizontal = horizontalPad, vertical = verticalPad),
        ) {
            items(count = artifacts.size, key = { artifacts[it].id }) { index ->
                val artifact = artifacts[index]
                SpatialCardChrome.ArtifactCard(
                    artifact = artifact,
                    isPinned = artifact.id in pinnedIds,
                    onTogglePin = { onTogglePin(artifact.id) },
                    cardFocus = cardFocus,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .parchmentSpatialMotion(state, index, policy, clipShape = shapes.card)
                            .parchmentFocusToAlign(state, index),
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
    cardFocus: SpatialCardFocusRegistry,
    onTogglePin: (Long) -> Unit,
    onDismissed: (ParchmentCardSwipeDirection) -> Unit,
    onReset: () -> Unit,
) {
    if (deckState.topIndex >= artifacts.size) {
        SpatialCardChrome.EmptyDeck(artifacts.size, onReset)
        return
    }
    val shapes = LocalCoastalShapes.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val deckHeight = SPATIAL_DECK_HEIGHT_DP.dp.coerceAtMost(maxHeight)
        LazyParchmentCardDeck(
            modifier =
                Modifier
                    .widthIn(max = SPATIAL_DECK_MAX_WIDTH_DP.dp)
                    .fillMaxWidth()
                    .padding(horizontal = SPATIAL_DECK_PAD_H_DP.dp)
                    .height(deckHeight),
            state = deckState,
            onCardDismissed = { _, _, direction -> onDismissed(direction) },
            cardShape = shapes.card,
        ) {
            items(count = artifacts.size, key = { artifacts[it].id }) { index ->
                val artifact = artifacts[index]
                val isTopCard = index == deckState.topIndex
                Box(modifier = Modifier.fillMaxSize()) {
                    SpatialCardChrome.ArtifactCard(
                        artifact = artifact,
                        isPinned = artifact.id in pinnedIds,
                        onTogglePin = { onTogglePin(artifact.id) },
                        showCaption = isTopCard,
                        cardFocus = cardFocus,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (isTopCard) {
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
    cardFocus: SpatialCardFocusRegistry,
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
                            .widthIn(max = SPATIAL_DECK_MAX_WIDTH_DP.dp)
                            .fillMaxWidth()
                            .padding(horizontal = SPATIAL_DECK_PAD_H_DP.dp)
                            .height(cardHeight),
                ) {
                    SpatialCardChrome.ArtifactCard(
                        artifact = current,
                        isPinned = current.id in pinnedIds,
                        onTogglePin = { onTogglePin(current.id) },
                        cardFocus = cardFocus,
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
                        cardFocus = cardFocus,
                        modifier = Modifier.width(SPATIAL_SHELF_CARD_W_DP.dp).height(SPATIAL_CARD_H_DP.dp),
                    )
                }
            }
        }
    }
}

@Immutable
private object SpatialTvKeyOps {
    fun motionPolicyFor(mode: SpatialGalleryMode): ParchmentSpatialMotionPolicy =
        when (mode) {
            SpatialGalleryMode.CYLINDRICAL_WHEEL -> ParchmentMotionPresets.cylindricalWheel()
            SpatialGalleryMode.ACCORDION -> ParchmentMotionPresets.accordionFold()
            SpatialGalleryMode.HELIX_DEPTH -> ParchmentMotionPresets.helixDepthWheel()
            SpatialGalleryMode.CARD_CUBE -> ParchmentMotionPresets.cardCube()
            SpatialGalleryMode.BOOK_FLIP -> ParchmentMotionPresets.bookFlip()
            else -> ParchmentMotionPresets.coverFlow3D()
        }

    fun tvModeLabel(mode: SpatialGalleryMode): String =
        when (mode) {
            SpatialGalleryMode.COVER_FLOW_3D -> "CoverFlow"
            SpatialGalleryMode.CYLINDRICAL_WHEEL -> "Cylinder"
            SpatialGalleryMode.ACCORDION -> "Accordion"
            SpatialGalleryMode.CARD_CUBE -> "Cube"
            SpatialGalleryMode.BOOK_FLIP -> "Book Flip"
            SpatialGalleryMode.HELIX_DEPTH -> "Helix"
            SpatialGalleryMode.CARD_DECK -> "Card Deck"
        }

    @Composable
    fun StageFocusEffect(
        chrome: ShowcaseStageChromeState,
        mode: SpatialGalleryMode,
        focusEpoch: Int,
        artifacts: SpatialArtifactList,
        handles: SpatialDeckHandles,
    ) {
        val isTv = LocalShowcaseTvConfig.current.isTv
        val focusHost = LocalShowcaseTvFocusHost.current
        LaunchedEffect(isTv, chrome.engine, focusEpoch) {
            if (!isTv || chrome.controlsOpen) return@LaunchedEffect
            val targetId =
                if (mode == SpatialGalleryMode.CARD_DECK) {
                    artifacts.items.getOrNull(handles.activeTop(chrome.engine))?.id
                } else {
                    artifacts.items.firstOrNull()?.id
                }
            repeat(SPATIAL_FOCUS_RETRY_FRAMES) {
                withFrameNanos { }
                if (handles.cardFocus.tryRequestFocus(targetId)) return@LaunchedEffect
            }
            if (!focusHost.requestStageContentFocus()) return@LaunchedEffect
        }
    }

    fun handleStageShortcutKey(
        key: Key,
        engine: ShowcaseEngine,
        uiState: SpatialGalleryUiState,
        handles: SpatialDeckHandles,
        onModeChanged: () -> Unit,
    ): Boolean {
        val deckCanUndo =
            uiState.mode == SpatialGalleryMode.CARD_DECK && handles.activeDismissed(engine) > 0
        return if (deckCanUndo && key == Key.ButtonL1) {
            false
        } else {
            handleModeShortcutKey(key, uiState.mode) { next ->
                uiState.selectMode(next)
                onModeChanged()
            }
        }
    }

    fun handleModeShortcutKey(
        key: Key,
        current: SpatialGalleryMode,
        onSelect: (SpatialGalleryMode) -> Unit,
    ): Boolean {
        val modes = SpatialGalleryMode.entries
        return when {
            ShowcaseTvKeys.isNextModeKey(key) -> {
                onSelect(modes[(current.ordinal + 1) % modes.size])
                true
            }
            ShowcaseTvKeys.isPrevModeKey(key) -> {
                onSelect(modes[(current.ordinal - 1 + modes.size) % modes.size])
                true
            }
            else -> false
        }
    }

    @Suppress("LongParameterList")
    fun handlePagerTurnKey(
        key: Key,
        state: ParchmentState,
        itemCount: Int,
        scope: CoroutineScope,
        audio: ShowcaseTvAudioController,
        view: View,
    ): Boolean {
        val maxIndex = (itemCount - 1).coerceAtLeast(0)
        val current = state.firstVisibleItemIndex.coerceIn(0, maxIndex)
        val delta =
            when (key) {
                Key.DirectionRight -> 1
                Key.DirectionLeft -> -1
                else -> 0
            }
        val target = (current + delta).coerceIn(0, maxIndex)
        val moved = delta != 0 && target != current
        if (moved) {
            val effect =
                if (delta > 0) SoundEffectConstants.NAVIGATION_RIGHT else SoundEffectConstants.NAVIGATION_LEFT
            audio.playNavigation(view, effect)
            scope.launch { state.animateScrollToItem(target) }
        }
        return moved
    }
}

@Immutable
private object SpatialCardChrome {
    @Composable
    fun StageColumn(
        chrome: ShowcaseStageChromeState,
        uiState: SpatialGalleryUiState,
        artifacts: SpatialArtifactList,
        handles: SpatialDeckHandles,
        dispatchDeck: (SpatialDeckCommand) -> Unit,
        resetDeck: () -> Unit,
        onRestore: () -> Unit,
    ) {
        val tvConfig = LocalShowcaseTvConfig.current
        val focusHost = LocalShowcaseTvFocusHost.current
        var stageHasFocus by remember { mutableStateOf(false) }
        var modeFocusEpoch by remember { mutableIntStateOf(0) }

        DisposableEffect(focusHost) {
            focusHost.stagePrimaryAttached = true
            onDispose { focusHost.stagePrimaryAttached = false }
        }
        SpatialTvKeyOps.StageFocusEffect(chrome, uiState.mode, modeFocusEpoch, artifacts, handles)

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .showcasePreviewKeyDownHandler { key ->
                        SpatialTvKeyOps.handleStageShortcutKey(key, chrome.engine, uiState, handles) {
                            if (tvConfig.isTv || stageHasFocus) modeFocusEpoch++
                        }
                    },
        ) {
            if (!chrome.stageOnly) SpatialModeStrip(mode = uiState.mode, onSelectMode = { uiState.selectMode(it) })
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .focusRequester(focusHost.stagePrimaryRequester)
                    .focusGroup()
                    .onFocusChanged { stageHasFocus = it.hasFocus }
                    .semantics { testTag = "spatial_stage" },
            ) {
                SpatialStageContent(
                    chrome = chrome,
                    mode = uiState.mode,
                    artifacts = artifacts,
                    pinnedIds = uiState.pinnedIds,
                    handles = handles,
                    onAction = { uiState.lastAction = it },
                    onDeckReset = resetDeck,
                    onRestore = onRestore,
                )
            }
            if (!chrome.stageOnly && uiState.mode == SpatialGalleryMode.CARD_DECK) {
                SpatialDeckActionBar({ handles.activeDismissed(chrome.engine) }, dispatchDeck)
            }
        }
    }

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
        showCaption: Boolean = true,
        cardFocus: SpatialCardFocusRegistry? = null,
    ) {
        val tokens = LocalCoastalTokens.current
        val shapes = LocalCoastalShapes.current
        val audio = LocalShowcaseTvAudio.current
        val view = LocalView.current
        val accentColor = Color(artifact.accent)
        val borderColor = if (isPinned) accentColor else tokens.colors.surfaces.outline
        val requesterMod =
            if (cardFocus != null) {
                DisposableEffect(cardFocus, artifact.id) {
                    cardFocus.setAttached(artifact.id, true)
                    onDispose { cardFocus.setAttached(artifact.id, false) }
                }
                Modifier.focusRequester(cardFocus.requesterFor(artifact.id))
            } else {
                Modifier
            }

        Box(
            modifier =
                modifier
                    .then(requesterMod)
                    .coastalTvFocusable(
                        cornerRadius = tokens.spacing.cardRadius,
                        makeFocusable = true,
                        scaleOnFocus = false,
                    ).clip(shapes.card)
                    .background(tokens.colors.surfaces.surface)
                    .border(SHOWCASE_BORDER_DP.dp, borderColor, shapes.card)
                    .semantics { testTag = "spatial_card_${artifact.id}" }
                    .showcaseKeyDownHandler { key ->
                        val confirm = ShowcaseTvKeys.isConfirmKey(key)
                        if (confirm) {
                            audio.playClick(view)
                            onTogglePin()
                        }
                        confirm
                    },
        ) {
            CoastalArtworkCanvas(artifact.artworkRes, artifact.framing, Modifier.matchParentSize())
            CardHeader(artifact, accentColor, isPinned, onTogglePin, Modifier.align(Alignment.TopCenter).fillMaxWidth())
            if (showCaption) CardCaption(artifact, Modifier.align(Alignment.BottomStart).fillMaxWidth())
        }
    }

    @Composable
    private fun CardCaption(
        artifact: SpatialArtifact,
        modifier: Modifier = Modifier,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        Column(
            modifier =
                modifier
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
        val tvConfig = LocalShowcaseTvConfig.current
        val audio = LocalShowcaseTvAudio.current
        val view = LocalView.current
        val pinBg = if (isPinned) accentColor else tokens.colors.atlas.legend
        val pinInk = if (isPinned) tokens.colors.ink.onAccent else Color.White
        val pinLabel = if (isPinned) "★ Pinned" else "★ Pin"
        val pinDescription = if (isPinned) "Pinned ${artifact.title}" else "Pin ${artifact.title}"

        Box(
            modifier =
                Modifier
                    .widthIn(min = SPATIAL_PIN_TOUCH_DP.dp)
                    .heightIn(min = SPATIAL_PIN_TOUCH_DP.dp)
                    .focusProperties { canFocus = !tvConfig.isTv }
                    .semantics(mergeDescendants = true) {
                        testTag = "spatial_card_star_${artifact.id}"
                        contentDescription = pinDescription
                    }.clickable(role = Role.Button) {
                        audio.playClick(view)
                        onTogglePin()
                    },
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
