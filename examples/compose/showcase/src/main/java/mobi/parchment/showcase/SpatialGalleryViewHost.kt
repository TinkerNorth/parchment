// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.BaseAdapter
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

private const val VIEW_SHELF_CARD_W_DP: Int = 200
private const val VIEW_CARD_H_DP: Int = 236
private const val VIEW_DECK_CARD_H_DP: Int = 264
private const val VIEW_DECK_MIN_CARD_H_DP: Int = 160
private const val VIEW_DECK_MIN_CLEARANCE_DP: Int = 64
private const val VIEW_DECK_PAD_H_DP: Int = 24
private const val VIEW_SHELF_SPACING_DP: Int = 12
private const val VIEW_CARD_CORNER_DP: Int = 16
private const val VIEW_CARD_BORDER_DP: Int = 2
private const val VIEW_CARD_PAD_DP: Int = 16
private const val VIEW_BADGE_PAD_H_DP: Int = 8
private const val VIEW_BADGE_PAD_V_DP: Int = 4
private const val VIEW_CARD_TITLE_SP: Float = 18f
private const val VIEW_CARD_SUBTITLE_SP: Float = 13f
private const val VIEW_CARD_CAPTION_SP: Float = 12f
private const val VIEW_BADGE_SP: Float = 11f
private const val VIEW_CARD_TITLE_MAX_LINES: Int = 2
private const val VIEW_HALF_DIVISOR: Int = 2
private const val BADGE_GAIN: Float = 1.6f
private const val BADGE_TILT_DEG: Float = 12f
private const val BADGE_BORDER_DP: Int = 2
private const val BADGE_PAD_H_DP: Int = 12
private const val BADGE_PAD_V_DP: Int = 6
private const val BADGE_INSET_DP: Int = 16
private const val BADGE_FONT_SP: Int = 14
private const val COLOR_LIKE_BG: Long = 0xFFE3F6EC
private const val COLOR_LIKE_INK: Long = 0xFF146C43
private const val COLOR_NOPE_BG: Long = 0xFFFCE6E4
private const val COLOR_NOPE_INK: Long = 0xFF9E2A2B
private const val COLOR_SUPER_BG: Long = 0xFFE4E9FA
private const val COLOR_SUPER_INK: Long = 0xFF2846A6

private enum class SpatialViewHostKind {
    SHELF,
    CIRCULAR_WHEEL,
    PAGER,
    ;

    companion object {
        fun forMode(mode: SpatialGalleryMode): SpatialViewHostKind =
            when (mode) {
                SpatialGalleryMode.CYLINDRICAL_WHEEL -> CIRCULAR_WHEEL
                SpatialGalleryMode.CARD_CUBE, SpatialGalleryMode.BOOK_FLIP -> PAGER
                else -> SHELF
            }

        fun createView(
            context: Context,
            kind: SpatialViewHostKind,
        ): SpatialListViewHost =
            when (kind) {
                CIRCULAR_WHEEL -> CircularSpatialListView(context)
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
    var deckItems: List<SpatialArtifact> by mutableStateOf(emptyList())
        private set

    private var sourceArtifacts: List<SpatialArtifact> = emptyList()
    private val undoStack: ArrayDeque<SpatialArtifact> = ArrayDeque()

    fun bindArtifacts(artifacts: List<SpatialArtifact>) {
        if (sourceArtifacts.isEmpty() && artifacts.isNotEmpty()) {
            sourceArtifacts = artifacts
            deckItems = artifacts
        }
    }

    fun recordDismiss(itemId: Long) {
        val current = deckItems
        val dismissed = current.firstOrNull { it.id == itemId } ?: current.firstOrNull()
        if (dismissed != null) {
            undoStack.addLast(dismissed)
            deckItems = current.filterNot { it.id == dismissed.id }
        }
        topIndex = undoStack.size
        dismissedCount = controller.dismissedCount
    }

    fun recordUndo(itemId: Long) {
        val popped = undoStack.removeLastOrNull()
        val restored = popped ?: sourceArtifacts.firstOrNull { it.id == itemId }
        if (restored != null) {
            deckItems = listOf(restored) + deckItems.filterNot { it.id == restored.id }
        }
        topIndex = undoStack.size
        dismissedCount = controller.dismissedCount
    }

    fun promoteFocusedCard(itemId: Long): Int {
        val focused = deckItems.firstOrNull { it.id == itemId } ?: return -1
        if (deckItems.firstOrNull()?.id != itemId) {
            deckItems = listOf(focused) + deckItems.filterNot { it.id == itemId }
        }
        dismissedCount = controller.dismissedCount
        return sourceArtifacts.indexOfFirst { it.id == itemId }
    }

    fun resetDeck() {
        controller.clearUndoHistory()
        undoStack.clear()
        deckItems = sourceArtifacts
        topIndex = 0
        dismissedCount = 0
    }
}

@Stable
private class ViewSwipeProgressHolder {
    var x: Float by mutableFloatStateOf(0f)
    var y: Float by mutableFloatStateOf(0f)
}

@Composable
internal fun SpatialViewHostStage(
    mode: SpatialGalleryMode,
    artifacts: List<SpatialArtifact>,
    viewDeck: ViewDeckUiState,
    pinnedIds: Set<Long>,
    onTogglePin: (Long) -> Unit,
    onDeckAction: (String) -> Unit,
    onDeckReset: () -> Unit,
) {
    if (LocalInspectionMode.current) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(Color(COLOR_SURFACE_ALT)),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(text = "View Host Preview (${mode.label})", style = ShowcaseMutedStyle)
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
    artifacts: List<SpatialArtifact>,
    pinnedIds: Set<Long>,
    onTogglePin: (Long) -> Unit,
) {
    val hostKind = SpatialViewHostKind.forMode(mode)
    val density = LocalDensity.current
    val policy = remember(mode) { resolveViewMotionPolicy(mode) }
    val latestOnTogglePin = rememberUpdatedState(onTogglePin)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val maxWidthPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val maxHeightPx = with(density) { maxHeight.roundToPx() }.coerceAtLeast(1)
        val cardWidthPx =
            if (hostKind == SpatialViewHostKind.PAGER) {
                (maxWidthPx / VIEW_HALF_DIVISOR).coerceAtLeast(1)
            } else {
                with(density) { VIEW_SHELF_CARD_W_DP.dp.roundToPx() }
            }
        val cardHeightPx = with(density) { VIEW_CARD_H_DP.dp.roundToPx() }.coerceAtMost(maxHeightPx)
        val centeredOffsetPx = ((maxWidthPx - cardWidthPx) / VIEW_HALF_DIVISOR).coerceAtLeast(0)
        val adapter =
            remember(artifacts, cardWidthPx, cardHeightPx) {
                SpatialCardViewAdapter(artifacts, cardWidthPx, cardHeightPx, pinnedIds) { id ->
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
                    if (view is PagerSpatialListView) view.applyHorizontalPadding(centeredOffsetPx)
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
    artifacts: List<SpatialArtifact>,
    viewDeck: ViewDeckUiState,
    pinnedIds: Set<Long>,
    onTogglePin: (Long) -> Unit,
    onDeckAction: (String) -> Unit,
    onDeckReset: () -> Unit,
) {
    viewDeck.bindArtifacts(artifacts)
    val remaining = viewDeck.deckItems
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
            remember(remaining, cardHeightPx) {
                SpatialCardViewAdapter(remaining, 0, cardHeightPx, pinnedIds) { latestOnTogglePin.value(it) }
            }

        AndroidView(
            factory = ::DeckSpatialListView,
            modifier = Modifier.fillMaxSize(),
            onReset = { it.releaseDeckHost(viewDeck) },
            onRelease = { it.releaseDeckHost(viewDeck) },
            update = { view ->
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
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp, Alignment.CenterVertically),
    ) {
        BasicText(text = "All $totalCount cards reviewed", style = ShowcaseTitleStyle)
        ShowcaseChip(label = "Reset Deck", tag = "spatial_deck_empty_reset", onClick = onDeckReset)
    }
}

@Composable
internal fun SpatialSwipeBadges(
    progressX: () -> Float,
    progressY: () -> Float,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.padding(BADGE_INSET_DP.dp)) {
        SpatialSwipeBadgePill(
            label = "LIKE",
            backgroundColor = Color(COLOR_LIKE_BG),
            inkColor = Color(COLOR_LIKE_INK),
            modifier =
                Modifier
                    .align(Alignment.TopStart)
                    .graphicsLayer {
                        alpha = (progressX() * BADGE_GAIN).coerceIn(0f, 1f)
                        rotationZ = -BADGE_TILT_DEG
                    },
        )
        SpatialSwipeBadgePill(
            label = "NOPE",
            backgroundColor = Color(COLOR_NOPE_BG),
            inkColor = Color(COLOR_NOPE_INK),
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .graphicsLayer {
                        alpha = (-progressX() * BADGE_GAIN).coerceIn(0f, 1f)
                        rotationZ = BADGE_TILT_DEG
                    },
        )
        SpatialSwipeBadgePill(
            label = "SUPER LIKE",
            backgroundColor = Color(COLOR_SUPER_BG),
            inkColor = Color(COLOR_SUPER_INK),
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
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    Box(
        modifier =
            modifier
                .clip(shape)
                .background(backgroundColor)
                .border(BADGE_BORDER_DP.dp, inkColor, shape)
                .padding(horizontal = BADGE_PAD_H_DP.dp, vertical = BADGE_PAD_V_DP.dp),
    ) {
        BasicText(
            text = label,
            style = TextStyle(color = inkColor, fontSize = BADGE_FONT_SP.sp, fontWeight = FontWeight.Bold),
        )
    }
}

private fun resolveViewMotionPolicy(mode: SpatialGalleryMode): SpatialMotionPolicy =
    when (mode) {
        SpatialGalleryMode.COVER_FLOW_3D -> CardTransformPresets.coverFlow3D()
        SpatialGalleryMode.CYLINDRICAL_WHEEL -> CardTransformPresets.cylindricalWheel()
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
        SpatialDeckCommand.UNDO ->
            if (controller.undoLastDismiss() != null) null else "undo:empty"
        SpatialDeckCommand.RESET -> {
            viewDeck.resetDeck()
            "reset"
        }
    }
}

private data class SpatialCardRow(
    val id: Long,
    val badge: String,
    val title: String,
    val subtitle: String,
    val idLabel: String,
    val cardDescription: String,
    val pinTag: String,
    val tint: Long,
    val accent: Long,
)

private data class SpatialPinAppearance(
    val label: String,
    val description: String,
    val fillColor: Int,
    val inkColor: Int,
    val strokeColor: Int,
)

private class SpatialCardViews(
    val badgeView: TextView,
    val pinView: TextView,
    val titleView: TextView,
    val subtitleView: TextView,
    val idView: TextView,
)

private class SpatialCardViewHolder(
    val root: LinearLayout,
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
    }

    fun bind(
        row: SpatialCardRow,
        pinned: Boolean,
        widthPx: Int,
        heightPx: Int,
    ) {
        boundRow = row
        val context = root.context
        val cardBg = GradientDrawable()
        cardBg.cornerRadius = dpPx(context, VIEW_CARD_CORNER_DP).toFloat()
        cardBg.setColor(row.tint.toInt())
        cardBg.setStroke(dpPx(context, VIEW_CARD_BORDER_DP), row.accent.toInt())
        root.background = cardBg
        root.contentDescription = row.cardDescription

        val badgeBg = GradientDrawable()
        badgeBg.cornerRadius = dpPx(context, SHOWCASE_CORNER_DP).toFloat()
        badgeBg.setColor(row.accent.toInt())
        views.badgeView.background = badgeBg
        views.badgeView.text = row.badge

        views.titleView.text = row.title
        views.subtitleView.text = row.subtitle
        views.idView.text = row.idLabel
        bindPin(row, pinned)

        val width = if (widthPx > 0) widthPx else ViewGroup.LayoutParams.MATCH_PARENT
        root.layoutParams = ViewGroup.LayoutParams(width, heightPx)
    }

    fun bindPin(
        row: SpatialCardRow,
        pinned: Boolean,
    ) {
        val context = views.pinView.context
        val appearance = resolvePinAppearance(row, pinned)
        val pinBg = GradientDrawable()
        pinBg.cornerRadius = dpPx(context, SHOWCASE_CORNER_DP).toFloat()
        pinBg.setColor(appearance.fillColor)
        pinBg.setStroke(dpPx(context, SHOWCASE_BORDER_DP), appearance.strokeColor)
        views.pinView.background = pinBg
        views.pinView.setTextColor(appearance.inkColor)
        views.pinView.text = appearance.label
        views.pinView.contentDescription = appearance.description
        views.pinView.tag = row.pinTag
    }

    companion object {
        fun create(
            context: Context,
            onTogglePin: (Long) -> Unit,
        ): SpatialCardViewHolder {
            val cardPad = dpPx(context, VIEW_CARD_PAD_DP)
            val root =
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(cardPad, cardPad, cardPad, cardPad)
                }
            val (headerRow, badgeView, pinView) = createHeaderRow(context)
            val (body, titleView, subtitleView) = createBodyColumn(context)
            val idView =
                TextView(context).apply {
                    setTextColor(COLOR_MUTED.toInt())
                    textSize = VIEW_CARD_CAPTION_SP
                    maxLines = 1
                }
            val matchWrap =
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            root.addView(headerRow, matchWrap)
            root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            root.addView(
                idView,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            val views = SpatialCardViews(badgeView, pinView, titleView, subtitleView, idView)
            val holder = SpatialCardViewHolder(root, views, onTogglePin)
            root.tag = holder
            return holder
        }

        private fun createHeaderRow(context: Context): Triple<LinearLayout, TextView, TextView> {
            val badgePadH = dpPx(context, VIEW_BADGE_PAD_H_DP)
            val badgePadV = dpPx(context, VIEW_BADGE_PAD_V_DP)
            val headerRow =
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
            val badgeView =
                TextView(context).apply {
                    setTextColor(COLOR_SURFACE.toInt())
                    textSize = VIEW_BADGE_SP
                    setTypeface(null, Typeface.BOLD)
                    maxLines = 1
                    setPadding(badgePadH, badgePadV, badgePadH, badgePadV)
                }
            val pinView =
                TextView(context).apply {
                    textSize = VIEW_BADGE_SP
                    setTypeface(null, Typeface.BOLD)
                    maxLines = 1
                    isClickable = true
                    isFocusable = true
                    setPadding(badgePadH, badgePadV, badgePadH, badgePadV)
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

        private fun createBodyColumn(context: Context): Triple<LinearLayout, TextView, TextView> {
            val body =
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                }
            val titleView =
                TextView(context).apply {
                    setTextColor(COLOR_INK.toInt())
                    textSize = VIEW_CARD_TITLE_SP
                    setTypeface(null, Typeface.BOLD)
                    maxLines = VIEW_CARD_TITLE_MAX_LINES
                    ellipsize = TextUtils.TruncateAt.END
                }
            val subtitleView =
                TextView(context).apply {
                    setTextColor(COLOR_INK.toInt())
                    textSize = VIEW_CARD_SUBTITLE_SP
                }
            val subtitleParams =
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            subtitleParams.topMargin = dpPx(context, SHOWCASE_GAP_XS_DP)
            body.addView(
                titleView,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            body.addView(subtitleView, subtitleParams)
            return Triple(body, titleView, subtitleView)
        }

        private fun resolvePinAppearance(
            row: SpatialCardRow,
            pinned: Boolean,
        ): SpatialPinAppearance {
            val accentInt = row.accent.toInt()
            val surfaceInt = COLOR_SURFACE.toInt()
            return if (pinned) {
                SpatialPinAppearance(
                    label = "★ Pinned",
                    description = "Unpin ${row.title}",
                    fillColor = accentInt,
                    inkColor = surfaceInt,
                    strokeColor = accentInt,
                )
            } else {
                SpatialPinAppearance(
                    label = "★ Pin",
                    description = "Pin ${row.title}",
                    fillColor = surfaceInt,
                    inkColor = accentInt,
                    strokeColor = accentInt,
                )
            }
        }

        private fun dpPx(
            context: Context,
            dp: Int,
        ): Int = (dp * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
    }
}

private class SpatialCardViewAdapter(
    artifacts: List<SpatialArtifact>,
    private val fixedWidthPx: Int,
    private val fixedHeightPx: Int,
    initialPinnedIds: Set<Long>,
    private val onTogglePin: (Long) -> Unit,
) : BaseAdapter(),
    FixedItemExtentProvider,
    ItemExtentProvider {
    private val rows: List<SpatialCardRow> =
        artifacts.map { item ->
            SpatialCardRow(
                id = item.id,
                badge = item.badge,
                title = item.title,
                subtitle = item.subtitle,
                idLabel = "ID #${item.id}",
                cardDescription = "${item.badge} ${item.title}. ${item.subtitle}",
                pinTag = "spatial_card_star_${item.id}",
                tint = item.tint,
                accent = item.accent,
            )
        }
    private var pinnedIds: Set<Long> = initialPinnedIds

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
        nextPinnedIds: Set<Long>,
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
        val holder =
            (convertView?.tag as? SpatialCardViewHolder)
                ?: SpatialCardViewHolder.create(parent.context, onTogglePin)
        holder.bind(row, row.id in pinnedIds, fixedWidthPx, fixedHeightPx)
        return holder.root
    }
}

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

    open fun resetSpatialHost() {
        itemMotionPolicy = null
        adapter = null
    }

    override fun getAdapterViewInitializer(
        context: Context,
        attributeSet: AttributeSet?,
    ): AdapterViewInitializer<View> {
        val manager = AdapterViewManager()
        val spacingPx = (spacingDp * context.resources.displayMetrics.density).toInt()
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

private class HorizontalSpatialListView(
    context: Context,
) : SpatialListViewHost(context)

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

private class PagerSpatialListView(
    context: Context,
) : SpatialListViewHost(context) {
    override val pagerHost: Boolean
        get() = true

    override val spacingDp: Int
        get() = 0

    init {
        clipToPadding = false
    }

    fun applyHorizontalPadding(horizontalPaddingPx: Int) {
        if (paddingLeft != horizontalPaddingPx || paddingRight != horizontalPaddingPx) {
            setPadding(horizontalPaddingPx, 0, horizontalPaddingPx, 0)
        }
    }
}

private class DeckSpatialListView(
    context: Context,
) : SpatialListViewHost(context) {
    override val verticalHost: Boolean
        get() = true

    override val spacingDp: Int
        get() = 0

    init {
        val padHorizontalPx = (VIEW_DECK_PAD_H_DP * context.resources.displayMetrics.density).toInt()
        setPadding(padHorizontalPx, 0, padHorizontalPx, 0)
        clipToPadding = false
    }

    fun releaseDeckHost(viewDeck: ViewDeckUiState) {
        viewDeck.controller.detach()
        resetSpatialHost()
    }
}
