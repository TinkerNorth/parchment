// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.Adapter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import mobi.parchment.widget.adapterview.listview.ListLayoutManager
import mobi.parchment.widget.adapterview.listview.ListView

private const val VIEW_SHELF_CARD_W_DP: Int = 184
private const val VIEW_PAGER_CARD_W_DP: Int = 248
private const val VIEW_CARD_H_DP: Int = 220
private const val VIEW_DECK_CARD_H_DP: Int = 124
private const val VIEW_DECK_PAD_H_DP: Int = 24
private const val VIEW_SHELF_SPACING_DP: Int = 12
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
}

@Stable
internal class ViewDeckUiState {
    val controller: CardDeckTouchController = CardDeckTouchController()
    var topIndex: Int by mutableIntStateOf(0)
    var dismissedCount: Int by mutableIntStateOf(0)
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
    onDeckAction: (String) -> Unit,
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
        SpatialViewDeckStage(artifacts, viewDeck, onDeckAction)
    } else {
        SpatialViewMotionStage(mode, artifacts)
    }
}

@Composable
private fun SpatialViewMotionStage(
    mode: SpatialGalleryMode,
    artifacts: List<SpatialArtifact>,
) {
    val hostKind =
        when (mode) {
            SpatialGalleryMode.CYLINDRICAL_WHEEL -> SpatialViewHostKind.CIRCULAR_WHEEL
            SpatialGalleryMode.CARD_CUBE, SpatialGalleryMode.BOOK_FLIP -> SpatialViewHostKind.PAGER
            else -> SpatialViewHostKind.SHELF
        }
    val density = LocalDensity.current
    val cardWidthDp = if (hostKind == SpatialViewHostKind.PAGER) VIEW_PAGER_CARD_W_DP else VIEW_SHELF_CARD_W_DP
    val cardWidthPx = with(density) { cardWidthDp.dp.roundToPx() }
    val cardHeightPx = with(density) { VIEW_CARD_H_DP.dp.roundToPx() }
    val adapter =
        remember(artifacts, cardWidthPx, cardHeightPx) {
            ShowcaseViewAdapter(buildSpatialViewSpecs(artifacts), cardWidthPx, cardHeightPx)
        }
    val policy = remember(mode) { resolveViewMotionPolicy(mode) }

    key(hostKind) {
        AndroidView(
            factory = { context ->
                when (hostKind) {
                    SpatialViewHostKind.CIRCULAR_WHEEL -> CircularSpatialListView(context)
                    SpatialViewHostKind.PAGER -> PagerSpatialListView(context)
                    SpatialViewHostKind.SHELF -> HorizontalSpatialListView(context)
                }
            },
            modifier = Modifier.fillMaxSize(),
            onReset = { view ->
                view.itemMotionPolicy = null
                view.adapter = null
            },
            onRelease = { view ->
                view.itemMotionPolicy = null
                view.adapter = null
            },
            update = { view ->
                if (view.adapter !== adapter) view.adapter = adapter
                if (view.itemMotionPolicy !== policy) view.itemMotionPolicy = policy
                view.refreshItemMotion()
            },
        )
    }
}

@Composable
private fun SpatialViewDeckStage(
    artifacts: List<SpatialArtifact>,
    viewDeck: ViewDeckUiState,
    onDeckAction: (String) -> Unit,
) {
    val cardHeightPx = with(LocalDensity.current) { VIEW_DECK_CARD_H_DP.dp.roundToPx() }
    val remaining = remember(artifacts, viewDeck.topIndex) { artifacts.drop(viewDeck.topIndex) }
    val adapter =
        remember(remaining, cardHeightPx) {
            ShowcaseViewAdapter(buildSpatialViewSpecs(remaining), fixedHeightPx = cardHeightPx)
        }
    val deckPolicy = remember { CardTransformPresets.cardDeckStack() }
    val swipeProgress = remember { ViewSwipeProgressHolder() }
    val latestArtifacts = rememberUpdatedState(artifacts)
    val latestOnAction = rememberUpdatedState(onDeckAction)

    DisposableEffect(viewDeck) {
        val cleanup =
            attachDeckControllerListeners(viewDeck, swipeProgress, { latestArtifacts.value }) { action ->
                latestOnAction.value(action)
            }
        onDispose(cleanup)
    }

    val releaseView: (ListView<Adapter>) -> Unit = { view ->
        viewDeck.controller.detach()
        view.itemMotionPolicy = null
        view.adapter = null
    }
    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = ::DeckSpatialListView,
            modifier = Modifier.fillMaxSize(),
            onReset = releaseView,
            onRelease = releaseView,
            update = { view ->
                if (view.adapter !== adapter) view.adapter = adapter
                if (view.itemMotionPolicy !== deckPolicy) view.itemMotionPolicy = deckPolicy
                viewDeck.controller.attach(view)
                view.refreshItemMotion()
            },
        )
        if (remaining.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BasicText(text = "All cards reviewed • Tap Undo or Reset", style = ShowcaseTitleStyle)
            }
        }
        SpatialSwipeBadges({ swipeProgress.x }, { swipeProgress.y }, Modifier.fillMaxSize())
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
    artifactsProvider: () -> List<SpatialArtifact>,
    onAction: (String) -> Unit,
): () -> Unit {
    val controller = viewDeck.controller
    controller.setOnSwipeProgressListener { _, sx, sy, _ ->
        swipeProgress.x = sx
        swipeProgress.y = sy
    }
    controller.setOnCardDismissedListener { _, _, direction ->
        viewDeck.topIndex = (viewDeck.topIndex + 1).coerceAtMost(artifactsProvider().size)
        viewDeck.dismissedCount = controller.dismissedCount
        onAction("dismiss:${direction.name.lowercase()}")
    }
    controller.setOnCardUndoListener { _, itemId, _ ->
        val found = artifactsProvider().indexOfFirst { it.id == itemId }
        viewDeck.topIndex = if (found >= 0) found else (viewDeck.topIndex - 1).coerceAtLeast(0)
        viewDeck.dismissedCount = controller.dismissedCount
        onAction("undo")
    }
    controller.setOnCardFocusListener { _, itemId ->
        val found = artifactsProvider().indexOfFirst { it.id == itemId }
        if (found >= 0) {
            viewDeck.topIndex = found
            viewDeck.dismissedCount = controller.dismissedCount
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

private fun buildSpatialViewSpecs(artifacts: List<SpatialArtifact>): List<ViewRowSpec> =
    artifacts.map { item ->
        ViewRowSpec(item.id, "${item.badge} • ${item.title}\n${item.subtitle}", 1f, item.tint)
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
            controller.clearUndoHistory()
            viewDeck.topIndex = 0
            viewDeck.dismissedCount = 0
            "reset"
        }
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
    override val circularHost: Boolean
        get() = true
}

private class PagerSpatialListView(
    context: Context,
) : SpatialListViewHost(context) {
    override val pagerHost: Boolean
        get() = true

    override val spacingDp: Int
        get() = 0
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
}
