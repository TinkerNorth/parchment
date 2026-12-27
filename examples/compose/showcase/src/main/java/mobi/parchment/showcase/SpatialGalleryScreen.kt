// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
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
import mobi.parchment.compose.lazy.parchmentTapToFocus
import mobi.parchment.compose.lazy.rememberParchmentCardDeckState
import mobi.parchment.compose.lazy.rememberParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

private const val SPATIAL_SHELF_CARD_W_DP: Int = 200
private const val SPATIAL_CARD_H_DP: Int = 236
private const val SPATIAL_STAGE_PAD_V_DP: Int = 16
private const val SPATIAL_PAGER_MIN_PAD_H_DP: Int = 24
private const val SPATIAL_PAGER_PAD_DIVISOR: Int = 4
private const val SPATIAL_DECK_PAD_H_DP: Int = 24
private const val SPATIAL_DECK_HEIGHT_DP: Int = 304
private const val SPATIAL_DECK_CARD_H_DP: Int = 264
private const val SPATIAL_CARD_CORNER_DP: Int = 16
private const val SPATIAL_CARD_BORDER_DP: Int = 2
private const val SPATIAL_CARD_PAD_DP: Int = 16
private const val SPATIAL_BADGE_PAD_H_DP: Int = 8
private const val SPATIAL_BADGE_PAD_V_DP: Int = 4
private const val SPATIAL_CARD_TITLE_SP: Int = 18
private const val SPATIAL_BADGE_SP: Int = 11
private const val SPATIAL_HALF_DIVISOR: Int = 2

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
    val pinnedIds: Set<Long>,
    val onTogglePin: (Long) -> Unit,
    val onDeckReset: () -> Unit,
)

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
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    onLoadStateChange: (FeedLoadState) -> Unit,
) {
    val artifacts = remember { buildSpatialArtifacts() }
    var mode by remember { mutableStateOf(SpatialGalleryMode.COVER_FLOW_3D) }
    var lastAction by remember { mutableStateOf("init") }
    var pinnedIds by remember { mutableStateOf(emptySet<Long>()) }
    val nativeDeckState = rememberParchmentCardDeckState()
    val foundationDeckState = rememberParchmentCardDeckState()
    val viewDeck = remember { ViewDeckUiState() }.also { it.bindArtifacts(artifacts) }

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
    val togglePin: (Long) -> Unit = { id ->
        val nextPinned = id !in pinnedIds
        pinnedIds = if (nextPinned) pinnedIds + id else pinnedIds - id
        lastAction = if (nextPinned) "pin:$id" else "unpin:$id"
    }
    val selectMode: (SpatialGalleryMode) -> Unit = { next ->
        mode = next
        lastAction = "mode:${next.code}"
    }
    val handles =
        SpatialDeckHandles(nativeDeckState, foundationDeckState, viewDeck, pinnedIds, togglePin) {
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
                pinnedIds = handles.pinnedIds,
                onTogglePin = handles.onTogglePin,
                onDeckDismissed = { dir -> onAction("dismiss:${dir.name.lowercase()}") },
                onDeckReset = handles.onDeckReset,
            )
        }
        engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            SpatialViewHostStage(
                mode = mode,
                artifacts = artifacts,
                viewDeck = handles.viewDeck,
                pinnedIds = handles.pinnedIds,
                onTogglePin = handles.onTogglePin,
                onDeckAction = onAction,
                onDeckReset = handles.onDeckReset,
            )
        }
        else -> {
            SpatialFoundationStage(
                mode = mode,
                artifacts = artifacts,
                deckState = handles.foundationState,
                pinnedIds = handles.pinnedIds,
                onTogglePin = handles.onTogglePin,
                onDeckReset = handles.onDeckReset,
            )
        }
    }
}

@Composable
private fun SpatialNativeStage(
    mode: SpatialGalleryMode,
    artifacts: List<SpatialArtifact>,
    deckState: ParchmentCardDeckState,
    pinnedIds: Set<Long>,
    onTogglePin: (Long) -> Unit,
    onDeckDismissed: (ParchmentCardSwipeDirection) -> Unit,
    onDeckReset: () -> Unit,
) {
    val coverFlowState = rememberParchmentState()
    val wheelState = rememberParchmentState()
    val helixState = rememberParchmentState()
    val cubeState = rememberParchmentState()
    val bookState = rememberParchmentState()
    val coverFlowPolicy = remember { ParchmentMotionPresets.coverFlow3D() }
    val wheelPolicy = remember { ParchmentMotionPresets.cylindricalWheel() }
    val helixPolicy = remember { ParchmentMotionPresets.helixDepthWheel() }
    val cubePolicy = remember { ParchmentMotionPresets.cardCube() }
    val bookPolicy = remember { ParchmentMotionPresets.bookFlip() }

    when (mode) {
        SpatialGalleryMode.COVER_FLOW_3D ->
            SpatialNativeShelf(artifacts, coverFlowState, false, coverFlowPolicy, pinnedIds, onTogglePin)
        SpatialGalleryMode.CYLINDRICAL_WHEEL ->
            SpatialNativeShelf(artifacts, wheelState, true, wheelPolicy, pinnedIds, onTogglePin)
        SpatialGalleryMode.HELIX_DEPTH ->
            SpatialNativeShelf(artifacts, helixState, false, helixPolicy, pinnedIds, onTogglePin)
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
    artifacts: List<SpatialArtifact>,
    state: ParchmentState,
    circular: Boolean,
    policy: ParchmentSpatialMotionPolicy,
    pinnedIds: Set<Long>,
    onTogglePin: (Long) -> Unit,
) {
    val flingBehavior = rememberParchmentSnapFlingBehavior(state = state)
    val density = LocalDensity.current
    val cardWidthPx = with(density) { SPATIAL_SHELF_CARD_W_DP.dp.roundToPx() }
    val extentProvider = remember(cardWidthPx) { FixedSpatialExtentProvider(cardWidthPx) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val horizontalPad = ((maxWidth - SPATIAL_SHELF_CARD_W_DP.dp) / SPATIAL_HALF_DIVISOR).coerceAtLeast(0.dp)
        val verticalPad =
            ((maxHeight - SPATIAL_CARD_H_DP.dp) / SPATIAL_HALF_DIVISOR).coerceAtLeast(SPATIAL_STAGE_PAD_V_DP.dp)
        LazyParchmentShelf(
            modifier = Modifier.fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(horizontal = horizontalPad, vertical = verticalPad),
            spacing = SHOWCASE_GAP_MD_DP.dp,
            extentProvider = extentProvider,
            circular = circular,
            flingBehavior = flingBehavior,
            clipToPadding = false,
        ) {
            items(count = artifacts.size, key = { artifacts[it].id }) { index ->
                val artifact = artifacts[index]
                SpatialArtifactCard(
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
    artifacts: List<SpatialArtifact>,
    state: ParchmentState,
    policy: ParchmentSpatialMotionPolicy,
    pinnedIds: Set<Long>,
    onTogglePin: (Long) -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val horizontalPad = (maxWidth / SPATIAL_PAGER_PAD_DIVISOR).coerceAtLeast(SPATIAL_PAGER_MIN_PAD_H_DP.dp)
        val verticalPad =
            ((maxHeight - SPATIAL_CARD_H_DP.dp) / SPATIAL_HALF_DIVISOR).coerceAtLeast(SPATIAL_STAGE_PAD_V_DP.dp)
        LazyParchmentPager(
            modifier = Modifier.fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(horizontal = horizontalPad, vertical = verticalPad),
        ) {
            items(count = artifacts.size, key = { artifacts[it].id }) { index ->
                val artifact = artifacts[index]
                SpatialArtifactCard(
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
    artifacts: List<SpatialArtifact>,
    deckState: ParchmentCardDeckState,
    pinnedIds: Set<Long>,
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
                    SpatialArtifactCard(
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
    artifacts: List<SpatialArtifact>,
    deckState: ParchmentCardDeckState,
    pinnedIds: Set<Long>,
    onTogglePin: (Long) -> Unit,
    onDeckReset: () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        if (mode == SpatialGalleryMode.CARD_DECK) {
            val current = artifacts.getOrNull(deckState.topIndex)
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
                    SpatialArtifactCard(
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
                ((maxWidth - SPATIAL_SHELF_CARD_W_DP.dp) / SPATIAL_HALF_DIVISOR).coerceAtLeast(SHOWCASE_GAP_MD_DP.dp)
            LazyRow(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = horizontalPad, vertical = SPATIAL_STAGE_PAD_V_DP.dp),
                horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_MD_DP.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(items = artifacts, key = { it.id }) { artifact ->
                    SpatialArtifactCard(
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

@Composable
private fun SpatialArtifactCard(
    artifact: SpatialArtifact,
    isPinned: Boolean,
    onTogglePin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(SPATIAL_CARD_CORNER_DP.dp)
    val accentColor = Color(artifact.accent)
    Column(
        modifier =
            modifier
                .clip(shape)
                .background(Color(artifact.tint))
                .border(SPATIAL_CARD_BORDER_DP.dp, accentColor, shape)
                .padding(SPATIAL_CARD_PAD_DP.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        SpatialCardChrome.Header(artifact, accentColor, isPinned, onTogglePin)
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

private object SpatialCardChrome {
    @Composable
    fun EmptyDeck(
        totalCount: Int,
        onReset: () -> Unit,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp, Alignment.CenterVertically),
        ) {
            BasicText(text = "All $totalCount cards reviewed", style = ShowcaseTitleStyle)
            ShowcaseChip(label = "Reset Deck", tag = "spatial_deck_empty_reset", onClick = onReset)
        }
    }

    @Composable
    fun Header(
        artifact: SpatialArtifact,
        accentColor: Color,
        isPinned: Boolean,
        onTogglePin: () -> Unit,
    ) {
        val surfaceColor = Color(COLOR_SURFACE)
        val pinBg = if (isPinned) accentColor else surfaceColor
        val pinInk = if (isPinned) surfaceColor else accentColor
        val pinLabel = if (isPinned) "★ Pinned" else "★ Pin"
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Pill(label = artifact.badge, bg = accentColor, ink = surfaceColor, border = accentColor)
            Pill(
                label = pinLabel,
                bg = pinBg,
                ink = pinInk,
                border = accentColor,
                tag = "spatial_card_star_${artifact.id}",
                onClick = onTogglePin,
            )
        }
    }

    @Composable
    private fun Pill(
        label: String,
        bg: Color,
        ink: Color,
        border: Color,
        tag: String? = null,
        onClick: (() -> Unit)? = null,
    ) {
        val badgeShape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
        val interaction =
            if (tag != null && onClick != null) {
                Modifier
                    .semantics { testTag = tag }
                    .clickable(role = Role.Button, onClick = onClick)
            } else {
                Modifier
            }
        Box(
            modifier =
                Modifier
                    .clip(badgeShape)
                    .background(bg)
                    .border(SHOWCASE_BORDER_DP.dp, border, badgeShape)
                    .then(interaction)
                    .padding(horizontal = SPATIAL_BADGE_PAD_H_DP.dp, vertical = SPATIAL_BADGE_PAD_V_DP.dp),
        ) {
            BasicText(
                text = label,
                style = TextStyle(color = ink, fontSize = SPATIAL_BADGE_SP.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
