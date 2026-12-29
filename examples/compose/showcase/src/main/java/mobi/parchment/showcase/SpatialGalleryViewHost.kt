// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.KeyEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import mobi.parchment.widget.adapterview.AdapterViewInitializer
import mobi.parchment.widget.adapterview.AdapterViewManager
import mobi.parchment.widget.adapterview.CardDeckTouchController
import mobi.parchment.widget.adapterview.CardTransformPresets
import mobi.parchment.widget.adapterview.LayoutManagerAttributes
import mobi.parchment.widget.adapterview.SnapPosition
import mobi.parchment.widget.adapterview.SpatialMotionPolicy
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider
import mobi.parchment.widget.adapterview.listview.ListLayoutManager
import mobi.parchment.widget.adapterview.listview.ListView

private const val VIEW_SHELF_CARD_W_DP: Int = 212
private const val VIEW_CARD_H_DP: Int = 264
private const val VIEW_DECK_CARD_H_DP: Int = 280
private const val VIEW_DECK_MIN_CARD_H_DP: Int = 160
private const val VIEW_DECK_MIN_CLEARANCE_DP: Int = 48
private const val VIEW_DECK_PAD_H_DP: Int = 24
private const val VIEW_DECK_MAX_WIDTH_DP: Int = 440
private const val VIEW_SHELF_SPACING_DP: Int = 12
private const val VIEW_CARD_CORNER_DP: Int = 16
private const val VIEW_CARD_BORDER_DP: Int = 1
private const val VIEW_HEADER_PAD_START_DP: Int = 10
private const val VIEW_HEADER_PAD_END_DP: Int = 6
private const val VIEW_HEADER_PAD_TOP_DP: Int = 6
private const val VIEW_SCRIM_PAD_H_DP: Int = 14
private const val VIEW_SCRIM_PAD_TOP_DP: Int = 36
private const val VIEW_SCRIM_PAD_BOTTOM_DP: Int = 14
private const val VIEW_BADGE_PAD_H_DP: Int = 8
private const val VIEW_BADGE_PAD_V_DP: Int = 4
private const val VIEW_BADGE_CORNER_DP: Int = 8
private const val VIEW_PIN_MIN_TOUCH_DP: Int = 48
private const val VIEW_PIN_PAD_H_DP: Int = 10
private const val VIEW_PIN_PAD_V_DP: Int = 6
private const val VIEW_PIN_CORNER_DP: Int = 20
private const val VIEW_CARD_TITLE_SP: Float = 17f
private const val VIEW_CARD_SUBTITLE_SP: Float = 13f
private const val VIEW_BADGE_SP: Float = 11f
private const val VIEW_CARD_TITLE_MAX_LINES: Int = 2
private const val VIEW_HALF_DIVISOR: Int = 2
private const val BADGE_GAIN: Float = 1.6f
private const val BADGE_TILT_DEG: Float = 12f
private const val BADGE_BORDER_DP: Int = 2
private const val BADGE_PAD_H_DP: Int = 12
private const val BADGE_PAD_V_DP: Int = 6
private const val BADGE_INSET_DP: Int = 16
private const val KEY_DECK_REMAINING_IDS: String = "deck_remaining_ids"
private const val KEY_DECK_UNDO_IDS: String = "deck_undo_ids"

private enum class SpatialViewHostKind {
    SHELF,
    CIRCULAR_WHEEL,
    ACCORDION,
    PAGER,
    ;

    companion object {
        fun forMode(mode: SpatialGalleryMode): SpatialViewHostKind =
            when (mode) {
                SpatialGalleryMode.CYLINDRICAL_WHEEL -> CIRCULAR_WHEEL
                SpatialGalleryMode.ACCORDION -> ACCORDION
                SpatialGalleryMode.CARD_CUBE, SpatialGalleryMode.BOOK_FLIP -> PAGER
                else -> SHELF
            }

        fun createView(
            context: Context,
            kind: SpatialViewHostKind,
        ): SpatialListViewHost =
            when (kind) {
                CIRCULAR_WHEEL -> CircularSpatialListView(context)
                ACCORDION -> AccordionSpatialListView(context)
                PAGER -> PagerSpatialListView(context)
                SHELF -> HorizontalSpatialListView(context)
            }
    }
}

@Stable
internal class ViewDeckUiState {
    val controller: CardDeckTouchController = CardDeckTouchController()
    var topIndex: Int by mutableIntStateOf(0)
    var dismissedCount: Int by mutableIntStateOf(0)
    var deckItems: SpatialArtifactList by mutableStateOf(SpatialArtifactList(emptyList()))
        private set

    private var sourceArtifacts: SpatialArtifactList = SpatialArtifactList(emptyList())
    private val undoStack: ArrayDeque<SpatialArtifact> = ArrayDeque()

    fun bindArtifacts(artifacts: SpatialArtifactList) {
        if (sourceArtifacts.isEmpty() && !artifacts.isEmpty()) {
            sourceArtifacts = artifacts
            deckItems = artifacts
        }
    }

    fun recordDismiss(itemId: Long) {
        val current = deckItems.items
        val dismissed = current.firstOrNull { it.id == itemId } ?: current.firstOrNull()
        if (dismissed != null) {
            undoStack.addLast(dismissed)
            deckItems = SpatialArtifactList(current.filterNot { it.id == dismissed.id })
        }
        topIndex = undoStack.size
        dismissedCount = undoStack.size
    }

    fun recordUndo(itemId: Long) {
        val popped = undoStack.removeLastOrNull()
        val restored = popped ?: sourceArtifacts.items.firstOrNull { it.id == itemId }
        if (restored != null) {
            deckItems = SpatialArtifactList(listOf(restored) + deckItems.items.filterNot { it.id == restored.id })
        }
        topIndex = undoStack.size
        dismissedCount = undoStack.size
    }

    fun undoRestoredCard(): Boolean {
        val restored = undoStack.removeLastOrNull() ?: return false
        deckItems = SpatialArtifactList(listOf(restored) + deckItems.items.filterNot { it.id == restored.id })
        topIndex = undoStack.size
        dismissedCount = undoStack.size
        return true
    }

    fun promoteFocusedCard(itemId: Long): Int {
        val focused = deckItems.items.firstOrNull { it.id == itemId } ?: return -1
        if (deckItems.items.firstOrNull()?.id != itemId) {
            deckItems = SpatialArtifactList(listOf(focused) + deckItems.items.filterNot { it.id == itemId })
        }
        dismissedCount = undoStack.size
        return sourceArtifacts.items.indexOfFirst { it.id == itemId }
    }

    fun resetDeck() {
        controller.clearUndoHistory()
        undoStack.clear()
        deckItems = sourceArtifacts
        topIndex = 0
        dismissedCount = 0
    }

    fun saveToBundle(): Bundle =
        Bundle().apply {
            putLongArray(KEY_DECK_REMAINING_IDS, deckItems.items.map { it.id }.toLongArray())
            putLongArray(KEY_DECK_UNDO_IDS, undoStack.map { it.id }.toLongArray())
        }

    fun restoreFromBundle(
        bundle: Bundle,
        artifacts: SpatialArtifactList,
    ) {
        sourceArtifacts = artifacts
        val byId = artifacts.items.associateBy { it.id }
        val remainingIds = bundle.getLongArray(KEY_DECK_REMAINING_IDS)
        val undoIds = bundle.getLongArray(KEY_DECK_UNDO_IDS)
        undoStack.clear()
        if (undoIds != null) {
            for (id in undoIds) {
                byId[id]?.let { undoStack.addLast(it) }
            }
        }
        deckItems =
            if (remainingIds != null) {
                SpatialArtifactList(remainingIds.toList().mapNotNull { byId[it] })
            } else {
                artifacts
            }
        topIndex = undoStack.size
        dismissedCount = undoStack.size
    }
}

internal fun viewDeckUiStateSaver(artifacts: SpatialArtifactList): Saver<ViewDeckUiState, Bundle> =
    Saver(
        save = { it.saveToBundle() },
        restore = { bundle -> ViewDeckUiState().apply { restoreFromBundle(bundle, artifacts) } },
    )

@Stable
private class ViewSwipeProgressHolder {
    var x: Float by mutableFloatStateOf(0f)
    var y: Float by mutableFloatStateOf(0f)
}

@Composable
internal fun SpatialViewHostStage(
    mode: SpatialGalleryMode,
    artifacts: SpatialArtifactList,
    viewDeck: ViewDeckUiState,
    pinnedIds: PinnedIdSet,
    onTogglePin: (Long) -> Unit,
    onDeckAction: (String) -> Unit,
    onDeckReset: () -> Unit,
) {
    if (LocalInspectionMode.current) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        Box(
            modifier = Modifier.fillMaxSize().background(tokens.colors.surfaces.surface),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(text = "View Host Preview (${mode.label})", style = typography.caption)
        }
        return
    }
    if (mode == SpatialGalleryMode.CARD_DECK) {
        SpatialViewDeckStage(artifacts, viewDeck, pinnedIds, onTogglePin, onDeckAction, onDeckReset)
    } else {
        SpatialViewMotionStage(mode, artifacts, pinnedIds, onTogglePin)
    }
}

@Composable
private fun SpatialViewMotionStage(
    mode: SpatialGalleryMode,
    artifacts: SpatialArtifactList,
    pinnedIds: PinnedIdSet,
    onTogglePin: (Long) -> Unit,
) {
    val hostKind = SpatialViewHostKind.forMode(mode)
    val density = LocalDensity.current
    val artworkCache = LocalCoastalArtworkCache.current
    val policy = remember(mode) { resolveViewMotionPolicy(mode) }
    val latestOnTogglePin = rememberUpdatedState(onTogglePin)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val maxWidthPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val maxHeightPx = with(density) { maxHeight.roundToPx() }.coerceAtLeast(1)
        val cardWidthPx =
            if (hostKind == SpatialViewHostKind.PAGER) {
                (maxWidthPx / VIEW_HALF_DIVISOR).coerceAtLeast(1)
            } else {
                with(density) { VIEW_SHELF_CARD_W_DP.dp.roundToPx() }.coerceAtMost(maxWidthPx)
            }
        val cardHeightPx = with(density) { VIEW_CARD_H_DP.dp.roundToPx() }.coerceAtMost(maxHeightPx)
        val centeredOffsetPx = ((maxWidthPx - cardWidthPx) / VIEW_HALF_DIVISOR).coerceAtLeast(0)
        val adapter =
            remember(artifacts, artworkCache, cardWidthPx, cardHeightPx) {
                SpatialCardViewAdapter(artifacts, artworkCache, cardWidthPx, cardHeightPx, pinnedIds) { id ->
                    latestOnTogglePin.value(id)
                }
            }

        key(hostKind) {
            AndroidView(
                factory = { context -> SpatialViewHostKind.createView(context, hostKind) },
                modifier = Modifier.fillMaxSize(),
                onReset = { it.resetSpatialHost() },
                onRelease = { it.resetSpatialHost() },
                update = { view ->
                    if (view !is CircularSpatialListView) view.applyHorizontalPadding(centeredOffsetPx)
                    if (view.adapter !== adapter) view.adapter = adapter
                    if (view.itemMotionPolicy !== policy) view.itemMotionPolicy = policy
                    adapter.updatePinnedState(view, pinnedIds)
                    if (view is CircularSpatialListView) view.ensureInitialCentered(centeredOffsetPx)
                    view.refreshItemMotion()
                },
            )
        }
    }
}

@Composable
private fun SpatialViewDeckStage(
    artifacts: SpatialArtifactList,
    viewDeck: ViewDeckUiState,
    pinnedIds: PinnedIdSet,
    onTogglePin: (Long) -> Unit,
    onDeckAction: (String) -> Unit,
    onDeckReset: () -> Unit,
) {
    viewDeck.bindArtifacts(artifacts)
    val remaining = viewDeck.deckItems
    val artworkCache = LocalCoastalArtworkCache.current
    val deckPolicy = remember { CardTransformPresets.cardDeckStack() }
    val swipeProgress = remember { ViewSwipeProgressHolder() }
    val latestOnAction = rememberUpdatedState(onDeckAction)
    val latestOnTogglePin = rememberUpdatedState(onTogglePin)

    DisposableEffect(viewDeck) {
        onDispose(attachDeckControllerListeners(viewDeck, swipeProgress) { latestOnAction.value(it) })
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val maxCardHeight = (maxHeight - VIEW_DECK_MIN_CLEARANCE_DP.dp).coerceAtLeast(VIEW_DECK_MIN_CARD_H_DP.dp)
        val cardHeightDp = VIEW_DECK_CARD_H_DP.dp.coerceAtMost(maxCardHeight).coerceAtMost(maxHeight)
        val cardHeightPx = with(LocalDensity.current) { cardHeightDp.roundToPx() }.coerceAtLeast(1)
        val adapter =
            remember(artworkCache, cardHeightPx) {
                SpatialCardViewAdapter(remaining, artworkCache, 0, cardHeightPx, pinnedIds) { id ->
                    latestOnTogglePin.value(id)
                }
            }

        AndroidView(
            factory = ::DeckSpatialListView,
            modifier =
                Modifier
                    .align(Alignment.Center)
                    .widthIn(max = VIEW_DECK_MAX_WIDTH_DP.dp)
                    .fillMaxSize()
                    .showcaseKeyDownHandler { key ->
                        SpatialViewDeckKeyOps.handleViewDeckKey(key, viewDeck) { latestOnAction.value(it) }
                    },
            onReset = { it.releaseDeckHost(viewDeck) },
            onRelease = { it.releaseDeckHost(viewDeck) },
            update = { view ->
                adapter.updateArtifacts(remaining)
                if (view.adapter !== adapter) view.adapter = adapter
                if (view.itemMotionPolicy !== deckPolicy) view.itemMotionPolicy = deckPolicy
                adapter.updatePinnedState(view, pinnedIds)
                viewDeck.controller.attach(view)
                view.refreshItemMotion()
            },
        )
        if (remaining.isEmpty()) {
            SpatialViewDeckEmptyOverlay(artifacts.size, onDeckReset)
        } else {
            val badgeModifier =
                Modifier
                    .align(Alignment.Center)
                    .widthIn(max = VIEW_DECK_MAX_WIDTH_DP.dp)
                    .fillMaxWidth()
                    .padding(horizontal = VIEW_DECK_PAD_H_DP.dp)
                    .height(cardHeightDp)
            SpatialSwipeBadges({ swipeProgress.x }, { swipeProgress.y }, badgeModifier)
        }
    }
}

@Composable
private fun SpatialViewDeckEmptyOverlay(
    totalCount: Int,
    onDeckReset: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm, Alignment.CenterVertically),
    ) {
        BasicText(text = "All $totalCount cards reviewed", style = typography.cardTitle)
        CoastalChip(label = "Reset Deck", selected = true, tag = "spatial_deck_empty_reset", onClick = onDeckReset)
    }
}

@Composable
internal fun SpatialSwipeBadges(
    progressX: () -> Float,
    progressY: () -> Float,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalCoastalTokens.current.colors.semantic
    Box(modifier = modifier.padding(BADGE_INSET_DP.dp)) {
        SpatialSwipeBadgePill(
            label = "LIKE",
            backgroundColor = semantic.likeSurface,
            inkColor = semantic.likeInk,
            modifier =
                Modifier
                    .align(AbsoluteAlignment.TopLeft)
                    .graphicsLayer {
                        alpha = (progressX() * BADGE_GAIN).coerceIn(0f, 1f)
                        rotationZ = -BADGE_TILT_DEG
                    },
        )
        SpatialSwipeBadgePill(
            label = "NOPE",
            backgroundColor = semantic.nopeSurface,
            inkColor = semantic.nopeInk,
            modifier =
                Modifier
                    .align(AbsoluteAlignment.TopRight)
                    .graphicsLayer {
                        alpha = (-progressX() * BADGE_GAIN).coerceIn(0f, 1f)
                        rotationZ = BADGE_TILT_DEG
                    },
        )
        SpatialSwipeBadgePill(
            label = "SUPER LIKE",
            backgroundColor = semantic.superLikeSurface,
            inkColor = semantic.superLikeInk,
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer {
                        alpha = (-progressY() * BADGE_GAIN).coerceIn(0f, 1f)
                    },
        )
    }
}

@Composable
private fun SpatialSwipeBadgePill(
    label: String,
    backgroundColor: Color,
    inkColor: Color,
    modifier: Modifier = Modifier,
) {
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    Box(
        modifier =
            modifier
                .clip(shapes.badge)
                .background(backgroundColor)
                .border(BADGE_BORDER_DP.dp, inkColor, shapes.badge)
                .padding(horizontal = BADGE_PAD_H_DP.dp, vertical = BADGE_PAD_V_DP.dp),
    ) {
        BasicText(
            text = label,
            style = typography.stageTitle.copy(color = inkColor),
        )
    }
}

private fun resolveViewMotionPolicy(mode: SpatialGalleryMode): SpatialMotionPolicy =
    when (mode) {
        SpatialGalleryMode.COVER_FLOW_3D -> CardTransformPresets.coverFlow3D()
        SpatialGalleryMode.CYLINDRICAL_WHEEL -> CardTransformPresets.cylindricalWheel()
        SpatialGalleryMode.ACCORDION -> CardTransformPresets.accordionFold()
        SpatialGalleryMode.CARD_CUBE -> CardTransformPresets.cardCube()
        SpatialGalleryMode.BOOK_FLIP -> CardTransformPresets.bookFlip()
        SpatialGalleryMode.HELIX_DEPTH -> CardTransformPresets.helixDepthWheel()
        SpatialGalleryMode.CARD_DECK -> CardTransformPresets.cardDeckStack()
    }

private fun attachDeckControllerListeners(
    viewDeck: ViewDeckUiState,
    swipeProgress: ViewSwipeProgressHolder,
    onAction: (String) -> Unit,
): () -> Unit {
    val controller = viewDeck.controller
    controller.setOnSwipeProgressListener { _, sx, sy, _ ->
        swipeProgress.x = sx
        swipeProgress.y = sy
    }
    controller.setOnCardDismissedListener { _, itemId, direction ->
        viewDeck.recordDismiss(itemId)
        onAction("dismiss:${direction.name.lowercase()}")
    }
    controller.setOnCardUndoListener { _, itemId, _ ->
        viewDeck.recordUndo(itemId)
        onAction("undo")
    }
    controller.setOnCardFocusListener { _, itemId ->
        val found = viewDeck.promoteFocusedCard(itemId)
        if (found >= 0) {
            onAction("focus:$found")
        }
    }
    return {
        controller.setOnSwipeProgressListener(null)
        controller.setOnCardDismissedListener(null)
        controller.setOnCardUndoListener(null)
        controller.setOnCardFocusListener(null)
        controller.detach()
    }
}

@Immutable
private object SpatialViewDeckKeyOps {
    fun handleViewDeckKey(
        key: Key,
        viewDeck: ViewDeckUiState,
        onAction: (String) -> Unit,
    ): Boolean {
        val command =
            when {
                key == Key.DirectionLeft -> SpatialDeckCommand.DISMISS_LEFT
                key == Key.DirectionRight -> SpatialDeckCommand.DISMISS_RIGHT
                key == Key.DirectionUp -> SpatialDeckCommand.DISMISS_UP
                key == Key.Delete || key == Key.Backspace -> SpatialDeckCommand.UNDO
                key == Key.ButtonB && viewDeck.dismissedCount > 0 -> SpatialDeckCommand.UNDO
                else -> null
            }
        if (command != null) {
            val syncAction = applyViewDeckAction(viewDeck, command)
            if (syncAction != null) onAction(syncAction)
        }
        return command != null
    }
}

internal fun applyViewDeckAction(
    viewDeck: ViewDeckUiState,
    command: SpatialDeckCommand,
): String? {
    val controller = viewDeck.controller
    return when (command) {
        SpatialDeckCommand.DISMISS_LEFT ->
            if (controller.dismiss(CardDeckTouchController.SwipeDirection.LEFT)) null else "deck:empty"
        SpatialDeckCommand.DISMISS_RIGHT ->
            if (controller.dismiss(CardDeckTouchController.SwipeDirection.RIGHT)) null else "deck:empty"
        SpatialDeckCommand.DISMISS_UP ->
            if (controller.dismiss(CardDeckTouchController.SwipeDirection.UP)) null else "deck:empty"
        SpatialDeckCommand.UNDO ->
            when {
                controller.undoLastDismiss() != null -> null
                viewDeck.undoRestoredCard() -> "undo"
                else -> "undo:empty"
            }
        SpatialDeckCommand.RESET -> {
            viewDeck.resetDeck()
            "reset"
        }
    }
}

@Immutable
private data class SpatialCardRow(
    val id: Long,
    val badge: String,
    val title: String,
    val subtitle: String,
    val cardDescription: String,
    val pinTag: String,
    val artworkRes: Int,
    val framing: CoastFraming,
    val accent: Long,
)

@Immutable
private data class SpatialPinAppearance(
    val label: String,
    val description: String,
    val fillColor: Int,
    val inkColor: Int,
    val strokeColor: Int,
)

@Stable
private class SpatialCardViews(
    val imageView: CoastalPlateImageView,
    val badgeView: TextView,
    val pinView: Button,
    val titleView: TextView,
    val subtitleView: TextView,
    val borderOverlay: View,
)

@Stable
private class SpatialCardViewHolder(
    val root: FrameLayout,
    private val views: SpatialCardViews,
    private val onTogglePin: (Long) -> Unit,
) {
    var boundRow: SpatialCardRow? = null
        private set

    init {
        views.pinView.setOnClickListener {
            val row = boundRow
            if (row != null) onTogglePin(row.id)
        }
        root.setOnKeyListener { view, keyCode, event ->
            val isConfirm =
                keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                    keyCode == KeyEvent.KEYCODE_ENTER ||
                    keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                    keyCode == KeyEvent.KEYCODE_BUTTON_A
            if (isConfirm && event.action == KeyEvent.ACTION_DOWN) {
                val row = boundRow
                if (row != null) {
                    if (view.isSoundEffectsEnabled) view.playSoundEffect(SoundEffectConstants.CLICK)
                    onTogglePin(row.id)
                    true
                } else {
                    false
                }
            } else {
                false
            }
        }
    }

    fun bind(
        row: SpatialCardRow,
        pinned: Boolean,
        widthPx: Int,
        heightPx: Int,
    ) {
        boundRow = row
        val context = root.context
        views.imageView.bindArtwork(row.artworkRes, row.framing)
        root.contentDescription = row.cardDescription
        resetCoastalViewFocusVisual(root)

        views.badgeView.background =
            createCoastalRoundedBackground(
                context = context,
                fillColor = COASTAL_ATLAS_LEGEND_HEX.toInt(),
                strokeColor = row.accent.toInt(),
                cornerDp = VIEW_BADGE_CORNER_DP,
            )
        views.badgeView.text = row.badge
        views.titleView.text = row.title
        views.subtitleView.text = row.subtitle
        bindPin(row, pinned)

        val width = if (widthPx > 0) widthPx else ViewGroup.LayoutParams.MATCH_PARENT
        val params = root.layoutParams
        if (params == null || params.width != width || params.height != heightPx) {
            root.layoutParams = ViewGroup.LayoutParams(width, heightPx)
        }
    }

    fun bindPin(
        row: SpatialCardRow,
        pinned: Boolean,
    ) {
        val context = views.pinView.context
        val appearance = resolvePinAppearance(row, pinned)
        views.borderOverlay.background =
            createCoastalRoundedBackground(
                context = context,
                fillColor = 0,
                strokeColor = if (pinned) row.accent.toInt() else COASTAL_OUTLINE_HEX.toInt(),
                cornerDp = VIEW_CARD_CORNER_DP,
                strokeDp = VIEW_CARD_BORDER_DP,
            )
        views.pinView.background =
            createCoastalRoundedBackground(
                context = context,
                fillColor = appearance.fillColor,
                strokeColor = appearance.strokeColor,
                cornerDp = VIEW_PIN_CORNER_DP,
            )
        views.pinView.setTextColor(appearance.inkColor)
        views.pinView.text = appearance.label
        views.pinView.contentDescription = appearance.description
        views.pinView.tag = row.pinTag
    }

    companion object {
        fun create(
            context: Context,
            cache: CoastalArtworkCache,
            onTogglePin: (Long) -> Unit,
        ): SpatialCardViewHolder {
            val root =
                FrameLayout(context).apply {
                    applyCoastalRoundedOutline(this, VIEW_CARD_CORNER_DP)
                    installCoastalViewTvFocus(this, VIEW_CARD_CORNER_DP)
                }
            val imageView = CoastalPlateImageView(context, cache)
            val borderOverlay = View(context)
            val (headerRow, badgeView, pinView) = createHeaderRow(context)
            val (scrimColumn, titleView, subtitleView) = createCaptionScrim(context)
            val match =
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            root.addView(imageView, match)
            root.addView(
                scrimColumn,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM,
                ),
            )
            root.addView(
                borderOverlay,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
            )
            root.addView(
                headerRow,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP,
                ),
            )
            val views = SpatialCardViews(imageView, badgeView, pinView, titleView, subtitleView, borderOverlay)
            val holder = SpatialCardViewHolder(root, views, onTogglePin)
            root.tag = holder
            return holder
        }

        private fun createHeaderRow(context: Context): Triple<LinearLayout, TextView, Button> {
            val badgePadH = coastalDpToPx(context, VIEW_BADGE_PAD_H_DP)
            val badgePadV = coastalDpToPx(context, VIEW_BADGE_PAD_V_DP)
            val pinMinPx = coastalDpToPx(context, VIEW_PIN_MIN_TOUCH_DP)
            val pinPadH = coastalDpToPx(context, VIEW_PIN_PAD_H_DP)
            val pinPadV = coastalDpToPx(context, VIEW_PIN_PAD_V_DP)
            val headerRow =
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(
                        coastalDpToPx(context, VIEW_HEADER_PAD_START_DP),
                        coastalDpToPx(context, VIEW_HEADER_PAD_TOP_DP),
                        coastalDpToPx(context, VIEW_HEADER_PAD_END_DP),
                        0,
                    )
                }
            val badgeView =
                TextView(context).apply {
                    typeface = Typeface.MONOSPACE
                    setTextColor(COASTAL_TEXT_HEX.toInt())
                    textSize = VIEW_BADGE_SP
                    setPadding(badgePadH, badgePadV, badgePadH, badgePadV)
                    maxLines = 1
                }
            val pinView =
                Button(context).apply {
                    isAllCaps = false
                    typeface = Typeface.MONOSPACE
                    textSize = VIEW_BADGE_SP
                    gravity = Gravity.CENTER
                    maxLines = 1
                    minWidth = pinMinPx
                    minHeight = pinMinPx
                    minimumWidth = pinMinPx
                    minimumHeight = pinMinPx
                    setPadding(pinPadH, pinPadV, pinPadH, pinPadV)
                }
            headerRow.addView(
                badgeView,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            headerRow.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
            headerRow.addView(
                pinView,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            return Triple(headerRow, badgeView, pinView)
        }

        private fun createCaptionScrim(context: Context): Triple<LinearLayout, TextView, TextView> {
            val scrim =
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = createCoastalScrimDrawable()
                    val padH = coastalDpToPx(context, VIEW_SCRIM_PAD_H_DP)
                    setPadding(
                        padH,
                        coastalDpToPx(context, VIEW_SCRIM_PAD_TOP_DP),
                        padH,
                        coastalDpToPx(context, VIEW_SCRIM_PAD_BOTTOM_DP),
                    )
                }
            val titleView =
                TextView(context).apply {
                    setTextColor(COASTAL_TEXT_HEX.toInt())
                    textSize = VIEW_CARD_TITLE_SP
                    setTypeface(null, Typeface.BOLD)
                    maxLines = VIEW_CARD_TITLE_MAX_LINES
                    ellipsize = TextUtils.TruncateAt.END
                }
            val subtitleView =
                TextView(context).apply {
                    setTextColor(COASTAL_MUTED_HEX.toInt())
                    textSize = VIEW_CARD_SUBTITLE_SP
                    maxLines = VIEW_CARD_TITLE_MAX_LINES
                    ellipsize = TextUtils.TruncateAt.END
                }
            val subtitleParams =
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            subtitleParams.topMargin = coastalDpToPx(context, SHOWCASE_GAP_XS_DP)
            scrim.addView(
                titleView,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            scrim.addView(subtitleView, subtitleParams)
            return Triple(scrim, titleView, subtitleView)
        }

        private fun resolvePinAppearance(
            row: SpatialCardRow,
            pinned: Boolean,
        ): SpatialPinAppearance {
            val accentInt = row.accent.toInt()
            return if (pinned) {
                SpatialPinAppearance(
                    label = "★ Pinned",
                    description = "Pinned ${row.title}",
                    fillColor = accentInt,
                    inkColor = COASTAL_CANVAS_HEX.toInt(),
                    strokeColor = accentInt,
                )
            } else {
                SpatialPinAppearance(
                    label = "★ Pin",
                    description = "Pin ${row.title}",
                    fillColor = COASTAL_ATLAS_LEGEND_HEX.toInt(),
                    inkColor = COASTAL_TEXT_HEX.toInt(),
                    strokeColor = accentInt,
                )
            }
        }
    }
}

@Immutable
private object SpatialCardRowMapper {
    fun map(artifacts: SpatialArtifactList): List<SpatialCardRow> =
        artifacts.items.map { item ->
            SpatialCardRow(
                id = item.id,
                badge = item.badge,
                title = item.title,
                subtitle = item.subtitle,
                cardDescription = "${item.badge} ${item.title}. ${item.subtitle}",
                pinTag = "spatial_card_star_${item.id}",
                artworkRes = item.artworkRes,
                framing = item.framing,
                accent = item.accent,
            )
        }
}

@Stable
private class SpatialCardViewAdapter(
    initialArtifacts: SpatialArtifactList,
    private val artworkCache: CoastalArtworkCache?,
    private val fixedWidthPx: Int,
    private val fixedHeightPx: Int,
    initialPinnedIds: PinnedIdSet,
    private val onTogglePin: (Long) -> Unit,
) : BaseAdapter(),
    FixedItemExtentProvider,
    ItemExtentProvider {
    private var lastArtifacts: SpatialArtifactList = initialArtifacts
    private var rows: List<SpatialCardRow> = SpatialCardRowMapper.map(initialArtifacts)
    private var pinnedIds: PinnedIdSet = initialPinnedIds

    fun updateArtifacts(nextArtifacts: SpatialArtifactList) {
        if (lastArtifacts == nextArtifacts) return
        lastArtifacts = nextArtifacts
        rows = SpatialCardRowMapper.map(nextArtifacts)
        notifyDataSetChanged()
    }

    override fun getCount(): Int = rows.size

    override fun getItem(position: Int): Any = rows[position]

    override fun getItemId(position: Int): Long = rows[position].id

    override fun hasStableIds(): Boolean = true

    override fun getFixedItemExtent(
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Int = if (vertical) fixedHeightPx else fixedWidthPx

    override fun getItemExtent(
        position: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Int = if (vertical) fixedHeightPx else fixedWidthPx

    override fun getItemExtentPrefix(
        exclusiveEnd: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Long {
        val extent = if (vertical) fixedHeightPx else fixedWidthPx
        return if (extent > 0) exclusiveEnd.toLong() * extent.toLong() else -1L
    }

    fun updatePinnedState(
        host: ViewGroup,
        nextPinnedIds: PinnedIdSet,
    ) {
        if (pinnedIds == nextPinnedIds) return
        pinnedIds = nextPinnedIds
        for (index in 0 until host.childCount) {
            val holder = host.getChildAt(index).tag as? SpatialCardViewHolder
            val row = holder?.boundRow
            if (holder != null && row != null) {
                holder.bindPin(row, row.id in pinnedIds)
            }
        }
    }

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val row = rows[position]
        val context = parent.context
        val cache = artworkCache ?: resolveSharedArtworkCache(context)
        val holder =
            (convertView?.tag as? SpatialCardViewHolder)
                ?: SpatialCardViewHolder.create(context, cache, onTogglePin)
        holder.bind(row, row.id in pinnedIds, fixedWidthPx, fixedHeightPx)
        return holder.root
    }
}

@Stable
private open class SpatialListViewHost(
    context: Context,
) : ListView<Adapter>(context) {
    protected open val circularHost: Boolean
        get() = false

    protected open val pagerHost: Boolean
        get() = false

    protected open val verticalHost: Boolean
        get() = false

    protected open val spacingDp: Int
        get() = VIEW_SHELF_SPACING_DP

    init {
        clipToPadding = false
    }

    fun applyHorizontalPadding(horizontalPaddingPx: Int) {
        if (paddingLeft != horizontalPaddingPx || paddingRight != horizontalPaddingPx) {
            setPadding(horizontalPaddingPx, 0, horizontalPaddingPx, 0)
        }
    }

    open fun resetSpatialHost() {
        itemMotionPolicy = null
        adapter = null
    }

    override fun getAdapterViewInitializer(
        context: Context,
        attributeSet: AttributeSet?,
    ): AdapterViewInitializer<View> {
        val manager = AdapterViewManager()
        val spacingPx = if (spacingDp > 0) coastalDpToPx(context, spacingDp) else 0
        val attributes =
            LayoutManagerAttributes(
                circularHost,
                true,
                pagerHost,
                0,
                SnapPosition.center,
                false,
                spacingPx,
                false,
                false,
                verticalHost,
            )
        val layoutManager = ListLayoutManager(this, this, manager, attributes)
        return createAdapterViewInitializer(context, pagerHost, manager, layoutManager, verticalHost, null, 0)
    }
}

@Stable
private class HorizontalSpatialListView(
    context: Context,
) : SpatialListViewHost(context)

@Stable
private class AccordionSpatialListView(
    context: Context,
) : SpatialListViewHost(context) {
    override val spacingDp: Int
        get() = 0
}

@Stable
private class CircularSpatialListView(
    context: Context,
) : SpatialListViewHost(context) {
    private var initialCenterApplied: Boolean = false

    override val circularHost: Boolean
        get() = true

    fun ensureInitialCentered(centeredOffsetPx: Int) {
        if (!initialCenterApplied && centeredOffsetPx > 0) {
            initialCenterApplied = true
            scrollToPositionWithOffset(0, centeredOffsetPx)
        }
    }

    override fun resetSpatialHost() {
        initialCenterApplied = false
        super.resetSpatialHost()
    }
}

@Stable
private class PagerSpatialListView(
    context: Context,
) : SpatialListViewHost(context) {
    override val pagerHost: Boolean
        get() = true

    override val spacingDp: Int
        get() = 0
}

@Stable
private class DeckSpatialListView(
    context: Context,
) : SpatialListViewHost(context) {
    override val verticalHost: Boolean
        get() = true

    override val spacingDp: Int
        get() = 0

    init {
        val padHorizontalPx = coastalDpToPx(context, VIEW_DECK_PAD_H_DP)
        setPadding(padHorizontalPx, 0, padHorizontalPx, 0)
    }

    fun releaseDeckHost(viewDeck: ViewDeckUiState) {
        viewDeck.controller.detach()
        resetSpatialHost()
    }
}
