// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.LazyParchmentPager
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentSpatialMotionPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.parchmentSpatialMotion
import mobi.parchment.compose.lazy.rememberParchmentCardDeckState
import mobi.parchment.compose.lazy.rememberParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.rememberParchmentState

private const val SPATIAL_SHELF_CARD_W_DP: Int = 200
private const val SPATIAL_CARD_H_DP: Int = 236
private const val SPATIAL_SHELF_PAD_H_DP: Int = 56
private const val SPATIAL_STAGE_PAD_V_DP: Int = 16
private const val SPATIAL_DECK_INSET_DP: Int = 20
private const val SPATIAL_CARD_CORNER_DP: Int = 16
private const val SPATIAL_CARD_BORDER_DP: Int = 2
private const val SPATIAL_CARD_PAD_DP: Int = 16
private const val SPATIAL_BADGE_PAD_H_DP: Int = 8
private const val SPATIAL_BADGE_PAD_V_DP: Int = 4
private const val SPATIAL_CARD_TITLE_SP: Int = 18
private const val SPATIAL_BADGE_SP: Int = 11

internal enum class SpatialDeckCommand {
    DISMISS_LEFT,
    DISMISS_RIGHT,
    UNDO,
    RESET,
}

@Stable
private class SpatialDeckHandles(
    val nativeState: ParchmentCardDeckState,
    val foundationState: ParchmentCardDeckState,
    val viewDeck: ViewDeckUiState,
    val onDeckReset: () -> Unit,
)

@Composable
internal fun SpatialGalleryScreen(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    onLoadStateChange: (FeedLoadState) -> Unit,
) {
    val artifacts = remember { buildSpatialArtifacts() }
    var mode by remember { mutableStateOf(SpatialGalleryMode.COVER_FLOW_3D) }
    var lastAction by remember { mutableStateOf("init") }
    val nativeDeckState = rememberParchmentCardDeckState()
    val foundationDeckState = rememberParchmentCardDeckState()
    val viewDeck = remember { ViewDeckUiState() }

    val (activeTop, activeDismissed) =
        when (engine) {
            ShowcaseEngine.PARCHMENT_NATIVE -> nativeDeckState.topIndex to nativeDeckState.dismissedCount
            ShowcaseEngine.PARCHMENT_VIEW -> viewDeck.topIndex to viewDeck.dismissedCount
            ShowcaseEngine.FOUNDATION -> foundationDeckState.topIndex to foundationDeckState.dismissedCount
        }
    val status =
        "g6:${engine.code} mode=${mode.code} circular=${mode.isCircular} " +
            "top=$activeTop dismissed=$activeDismissed action=$lastAction"
    val dispatchDeck: (SpatialDeckCommand) -> Unit = { command ->
        if (engine == ShowcaseEngine.PARCHMENT_VIEW) {
            val syncAction = applyViewDeckAction(viewDeck, command)
            if (syncAction != null) lastAction = syncAction
        } else {
            val state = if (engine == ShowcaseEngine.FOUNDATION) foundationDeckState else nativeDeckState
            lastAction = applyComposeDeckAction(state, artifacts.size, command)
        }
    }
    val selectMode: (SpatialGalleryMode) -> Unit = { next ->
        mode = next
        lastAction = "mode:${next.code}"
    }
    val handles =
        SpatialDeckHandles(nativeDeckState, foundationDeckState, viewDeck) {
            dispatchDeck(SpatialDeckCommand.RESET)
        }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp)) {
        ShowcaseStatusBar(status = status, tag = "g6:status")
        SpatialControls(mode, activeDismissed, selectMode, dispatchDeck)
        Box(Modifier.weight(1f).fillMaxWidth().semantics { testTag = "spatial_stage" }) {
            SpatialStageContent(engine, loadState, mode, artifacts, handles, { lastAction = it }) {
                onLoadStateChange(FeedLoadState.READY)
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
        SpatialDeckCommand.UNDO -> if (state.undo()) "undo" else "undo:empty"
        SpatialDeckCommand.RESET -> {
            state.reset(0)
            "reset"
        }
    }

@Composable
private fun SpatialControls(
    mode: SpatialGalleryMode,
    dismissedCount: Int,
    onSelectMode: (SpatialGalleryMode) -> Unit,
    onDeckCommand: (SpatialDeckCommand) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
            verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
        ) {
            for (candidate in SpatialGalleryMode.entries) {
                ShowcaseChip(
                    label = candidate.label,
                    selected = candidate == mode,
                    tag = candidate.testTag,
                    onClick = { onSelectMode(candidate) },
                )
            }
        }
        if (mode == SpatialGalleryMode.CARD_DECK) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
                verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
            ) {
                ShowcaseChip("Nope (Left)", tag = "spatial_deck_dismiss_left") {
                    onDeckCommand(SpatialDeckCommand.DISMISS_LEFT)
                }
                ShowcaseChip("Like (Right)", tag = "spatial_deck_dismiss_right") {
                    onDeckCommand(SpatialDeckCommand.DISMISS_RIGHT)
                }
                ShowcaseChip("Undo ($dismissedCount)", tag = "spatial_deck_undo") {
                    onDeckCommand(SpatialDeckCommand.UNDO)
                }
                ShowcaseChip("Reset", tag = "spatial_deck_reset") {
                    onDeckCommand(SpatialDeckCommand.RESET)
                }
            }
        }
    }
}

@Composable
private fun SpatialStageContent(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    mode: SpatialGalleryMode,
    artifacts: List<SpatialArtifact>,
    handles: SpatialDeckHandles,
    onAction: (String) -> Unit,
    onRestore: () -> Unit,
) {
    when {
        loadState == FeedLoadState.ERROR -> {
            ShowcaseErrorPanel(message = "3D spatial catalog unavailable.", onRetry = onRestore)
        }
        loadState == FeedLoadState.EMPTY || artifacts.isEmpty() -> {
            ShowcaseEmptyPanel(message = "No spatial cards loaded.", onRestore = onRestore)
        }
        engine == ShowcaseEngine.PARCHMENT_NATIVE -> {
            SpatialNativeStage(
                mode = mode,
                artifacts = artifacts,
                deckState = handles.nativeState,
                onDeckDismissed = { dir -> onAction("dismiss:${dir.name.lowercase()}") },
                onDeckReset = handles.onDeckReset,
            )
        }
        engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            SpatialViewHostStage(mode, artifacts, handles.viewDeck, onAction)
        }
        else -> {
            SpatialFoundationStage(mode, artifacts, handles.foundationState, handles.onDeckReset)
        }
    }
}

@Composable
private fun SpatialNativeStage(
    mode: SpatialGalleryMode,
    artifacts: List<SpatialArtifact>,
    deckState: ParchmentCardDeckState,
    onDeckDismissed: (ParchmentCardSwipeDirection) -> Unit,
    onDeckReset: () -> Unit,
) {
    val coverFlowState = rememberParchmentState()
    val wheelState = rememberParchmentState()
    val helixState = rememberParchmentState()
    val cubeState = rememberParchmentState()
    val bookState = rememberParchmentState()

    when (mode) {
        SpatialGalleryMode.COVER_FLOW_3D ->
            SpatialNativeShelf(artifacts, coverFlowState, false, remember { ParchmentMotionPresets.coverFlow3D() })
        SpatialGalleryMode.CYLINDRICAL_WHEEL ->
            SpatialNativeShelf(artifacts, wheelState, true, remember { ParchmentMotionPresets.cylindricalWheel() })
        SpatialGalleryMode.HELIX_DEPTH ->
            SpatialNativeShelf(artifacts, helixState, false, remember { ParchmentMotionPresets.helixDepthWheel() })
        SpatialGalleryMode.CARD_CUBE ->
            SpatialNativePager(artifacts, cubeState, remember { ParchmentMotionPresets.cardCube() })
        SpatialGalleryMode.BOOK_FLIP ->
            SpatialNativePager(artifacts, bookState, remember { ParchmentMotionPresets.bookFlip() })
        SpatialGalleryMode.CARD_DECK ->
            SpatialNativeCardDeck(artifacts, deckState, onDeckDismissed, onDeckReset)
    }
}

@Composable
private fun SpatialNativeShelf(
    artifacts: List<SpatialArtifact>,
    state: ParchmentState,
    circular: Boolean,
    policy: ParchmentSpatialMotionPolicy,
) {
    val flingBehavior = rememberParchmentSnapFlingBehavior(state = state)
    val padding =
        if (circular) {
            PaddingValues(vertical = SPATIAL_STAGE_PAD_V_DP.dp)
        } else {
            PaddingValues(horizontal = SPATIAL_SHELF_PAD_H_DP.dp, vertical = SPATIAL_STAGE_PAD_V_DP.dp)
        }
    LazyParchmentShelf(
        modifier = Modifier.fillMaxSize(),
        state = state,
        contentPadding = padding,
        spacing = SHOWCASE_GAP_MD_DP.dp,
        circular = circular,
        flingBehavior = flingBehavior,
    ) {
        items(count = artifacts.size, key = { artifacts[it].id }) { index ->
            SpatialArtifactCard(
                artifact = artifacts[index],
                modifier =
                    Modifier
                        .width(SPATIAL_SHELF_CARD_W_DP.dp)
                        .height(SPATIAL_CARD_H_DP.dp)
                        .parchmentSpatialMotion(state, index, policy),
            )
        }
    }
}

@Composable
private fun SpatialNativePager(
    artifacts: List<SpatialArtifact>,
    state: ParchmentState,
    policy: ParchmentSpatialMotionPolicy,
) {
    LazyParchmentPager(
        modifier = Modifier.fillMaxSize(),
        state = state,
        contentPadding = PaddingValues(vertical = SPATIAL_STAGE_PAD_V_DP.dp),
    ) {
        items(count = artifacts.size, key = { artifacts[it].id }) { index ->
            SpatialArtifactCard(
                artifact = artifacts[index],
                modifier =
                    Modifier
                        .fillMaxSize()
                        .parchmentSpatialMotion(state, index, policy),
            )
        }
    }
}

@Composable
private fun SpatialNativeCardDeck(
    artifacts: List<SpatialArtifact>,
    deckState: ParchmentCardDeckState,
    onDismissed: (ParchmentCardSwipeDirection) -> Unit,
    onReset: () -> Unit,
) {
    if (deckState.topIndex >= artifacts.size) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp, Alignment.CenterVertically),
        ) {
            BasicText(text = "All ${artifacts.size} cards reviewed", style = ShowcaseTitleStyle)
            ShowcaseChip(label = "Reset Deck", tag = "spatial_deck_empty_reset", onClick = onReset)
        }
        return
    }
    LazyParchmentCardDeck(
        modifier = Modifier.fillMaxSize().padding(SPATIAL_DECK_INSET_DP.dp),
        state = deckState,
        onCardDismissed = { _, _, direction -> onDismissed(direction) },
    ) {
        items(count = artifacts.size, key = { artifacts[it].id }) { index ->
            Box(modifier = Modifier.fillMaxSize()) {
                SpatialArtifactCard(artifact = artifacts[index], modifier = Modifier.fillMaxSize())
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

@Composable
private fun SpatialFoundationStage(
    mode: SpatialGalleryMode,
    artifacts: List<SpatialArtifact>,
    deckState: ParchmentCardDeckState,
    onDeckReset: () -> Unit,
) {
    if (mode == SpatialGalleryMode.CARD_DECK) {
        val current = artifacts.getOrNull(deckState.topIndex)
        if (current != null) {
            Box(modifier = Modifier.fillMaxSize().padding(SPATIAL_DECK_INSET_DP.dp)) {
                SpatialArtifactCard(artifact = current, modifier = Modifier.fillMaxSize())
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp, Alignment.CenterVertically),
            ) {
                BasicText(text = "All ${artifacts.size} cards reviewed", style = ShowcaseTitleStyle)
                ShowcaseChip(label = "Reset Deck", tag = "spatial_deck_empty_reset", onClick = onDeckReset)
            }
        }
    } else {
        LazyRow(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = SHOWCASE_GAP_MD_DP.dp, vertical = SPATIAL_STAGE_PAD_V_DP.dp),
            horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_MD_DP.dp),
        ) {
            items(items = artifacts, key = { it.id }) { artifact ->
                SpatialArtifactCard(
                    artifact = artifact,
                    modifier =
                        Modifier
                            .width(SPATIAL_SHELF_CARD_W_DP.dp)
                            .height(SPATIAL_CARD_H_DP.dp),
                )
            }
        }
    }
}

@Composable
private fun SpatialArtifactCard(
    artifact: SpatialArtifact,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(SPATIAL_CARD_CORNER_DP.dp)
    val badgeShape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    Column(
        modifier =
            modifier
                .clip(shape)
                .background(Color(artifact.tint))
                .border(SPATIAL_CARD_BORDER_DP.dp, Color(artifact.accent), shape)
                .padding(SPATIAL_CARD_PAD_DP.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            modifier =
                Modifier
                    .clip(badgeShape)
                    .background(Color(artifact.accent))
                    .padding(horizontal = SPATIAL_BADGE_PAD_H_DP.dp, vertical = SPATIAL_BADGE_PAD_V_DP.dp),
        ) {
            BasicText(
                text = artifact.badge,
                style =
                    TextStyle(
                        color = Color(COLOR_SURFACE),
                        fontSize = SPATIAL_BADGE_SP.sp,
                        fontWeight = FontWeight.Bold,
                    ),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp)) {
            BasicText(
                text = artifact.title,
                style =
                    TextStyle(
                        color = Color(COLOR_INK),
                        fontSize = SPATIAL_CARD_TITLE_SP.sp,
                        fontWeight = FontWeight.Bold,
                    ),
            )
            BasicText(text = artifact.subtitle, style = ShowcaseBodyStyle)
        }
        BasicText(text = "ID #${artifact.id}", style = ShowcaseMutedStyle)
    }
}
