// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.Adapter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.showcase.data.PinnedIdSet
import mobi.parchment.showcase.data.SpatialArtifactList
import mobi.parchment.showcase.domain.SpatialGalleryMode
import mobi.parchment.showcase.ui.kit.LocalCoastalArtworkCache
import mobi.parchment.showcase.ui.kit.SpatialSwipeBadges
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography
import mobi.parchment.widget.adapterview.AdapterViewInitializer
import mobi.parchment.widget.adapterview.AdapterViewManager
import mobi.parchment.widget.adapterview.CardDeckTouchController
import mobi.parchment.widget.adapterview.CardTransformPresets
import mobi.parchment.widget.adapterview.LayoutManagerAttributes
import mobi.parchment.widget.adapterview.SnapPosition
import mobi.parchment.widget.adapterview.SpatialMotionPolicy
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
private const val VIEW_HALF_DIVISOR: Int = 2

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
private class ViewSwipeProgressHolder {
    var x: Float by mutableFloatStateOf(0f)
    var y: Float by mutableFloatStateOf(0f)
}

@Composable
internal fun SpatialViewHostStage(
    mode: SpatialGalleryMode,
    artifacts: SpatialArtifactList,
    topIndex: Int,
    viewport: DpSize,
    pinnedIds: PinnedIdSet,
    onTogglePin: (Long) -> Unit,
    onDismiss: (Long, String) -> Unit,
    onPromote: (Long) -> Unit,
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
        val remaining = remember(artifacts, topIndex) { SpatialArtifactList(artifacts.items.drop(topIndex)) }
        SpatialViewDeckStage(remaining, viewport.height, pinnedIds, onTogglePin, onDismiss, onPromote)
    } else {
        SpatialViewMotionStage(mode, artifacts, viewport, pinnedIds, onTogglePin)
    }
}

@Composable
private fun SpatialViewMotionStage(
    mode: SpatialGalleryMode,
    artifacts: SpatialArtifactList,
    viewport: DpSize,
    pinnedIds: PinnedIdSet,
    onTogglePin: (Long) -> Unit,
) {
    val hostKind = SpatialViewHostKind.forMode(mode)
    val density = LocalDensity.current
    val artworkCache = LocalCoastalArtworkCache.current
    val policy = remember(mode) { resolveViewMotionPolicy(mode) }
    val latestOnTogglePin = rememberUpdatedState(onTogglePin)
    val store = rememberShelfStateStore()
    var centered by rememberSaveable { mutableStateOf(false) }
    val maxWidthPx = with(density) { viewport.width.roundToPx() }.coerceAtLeast(1)
    val maxHeightPx = with(density) { viewport.height.roundToPx() }.coerceAtLeast(1)
    val scale = density.fontScale.coerceAtLeast(1f)
    val shelf = with(density) { (VIEW_SHELF_CARD_W_DP.dp * scale).roundToPx() }.coerceAtMost(maxWidthPx)
    val cardWidthPx = if (hostKind == SpatialViewHostKind.PAGER) maxOf(shelf, maxWidthPx / VIEW_HALF_DIVISOR) else shelf
    val cardHeightPx = with(density) { (VIEW_CARD_H_DP.dp * scale).roundToPx() }.coerceAtMost(maxHeightPx)
    val centeredOffsetPx = ((maxWidthPx - cardWidthPx) / VIEW_HALF_DIVISOR).coerceAtLeast(0)
    val adapter =
        remember(artifacts, artworkCache, cardWidthPx, cardHeightPx) {
            val size = IntSize(cardWidthPx, cardHeightPx)
            createSpatialAdapter(artifacts, artworkCache, size, pinnedIds) { id ->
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
                store.bind(mode.ordinal.toLong(), view, adapter)
                if (view.itemMotionPolicy !== policy) view.itemMotionPolicy = policy
                adapter.updatePinnedState(view, pinnedIds)
                if (view is CircularSpatialListView && !centered && centeredOffsetPx > 0) {
                    view.scrollToPositionWithOffset(0, centeredOffsetPx)
                    centered = true
                }
                view.refreshItemMotion()
            },
        )
    }
}

@Composable
private fun SpatialViewDeckStage(
    remaining: SpatialArtifactList,
    maxHeight: Dp,
    pinnedIds: PinnedIdSet,
    onTogglePin: (Long) -> Unit,
    onDismiss: (Long, String) -> Unit,
    onPromote: (Long) -> Unit,
) {
    val controller = remember { CardDeckTouchController(0).apply { setKeyboardControlEnabled(false) } }
    val progress = remember { ViewSwipeProgressHolder() }
    val dismiss = rememberUpdatedState(onDismiss)
    val promote = rememberUpdatedState(onPromote)
    val toggle = rememberUpdatedState(onTogglePin)
    DisposableEffect(controller) {
        controller.setOnSwipeProgressListener { _, x, y, _ ->
            progress.x = x
            progress.y = y
        }
        controller.setOnCardDismissedListener { _, id, direction -> dismiss.value(id, direction.name) }
        controller.setOnCardFocusListener { _, id -> promote.value(id) }
        onDispose { controller.close() }
    }
    val density = LocalDensity.current
    val available = (maxHeight - VIEW_DECK_MIN_CLEARANCE_DP.dp).coerceAtLeast(VIEW_DECK_MIN_CARD_H_DP.dp)
    val requested = VIEW_DECK_CARD_H_DP.dp * density.fontScale.coerceAtLeast(1f)
    val height = requested.coerceAtMost(available).coerceAtMost(maxHeight)
    val pixels = with(density) { height.roundToPx().coerceAtLeast(1) }
    val artwork = LocalCoastalArtworkCache.current
    val policy = remember { CardTransformPresets.cardDeckStack() }
    val adapter =
        remember(artwork, pixels) {
            createSpatialAdapter(remaining, artwork, IntSize(0, pixels), pinnedIds) { toggle.value(it) }
        }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = ::DeckSpatialListView,
            modifier = Modifier.widthIn(max = VIEW_DECK_MAX_WIDTH_DP.dp).fillMaxSize(),
            onReset = { it.releaseDeckHost(controller) },
            onRelease = { it.releaseDeckHost(controller) },
            update = { view ->
                adapter.updateArtifacts(remaining)
                if (view.adapter !== adapter) view.adapter = adapter
                if (view.itemMotionPolicy !== policy) view.itemMotionPolicy = policy
                adapter.updatePinnedState(view, pinnedIds)
                controller.attach(view)
                view.refreshItemMotion()
            },
        )
        SpatialSwipeBadges(
            { progress.x },
            { progress.y },
            Modifier
                .widthIn(max = VIEW_DECK_MAX_WIDTH_DP.dp)
                .fillMaxWidth()
                .padding(horizontal = VIEW_DECK_PAD_H_DP.dp)
                .height(height),
        )
    }
}

internal fun resolveViewMotionPolicy(mode: SpatialGalleryMode): SpatialMotionPolicy =
    when (mode) {
        SpatialGalleryMode.COVER_FLOW_3D -> CardTransformPresets.coverFlow3D()
        SpatialGalleryMode.CYLINDRICAL_WHEEL -> CardTransformPresets.cylindricalWheel()
        SpatialGalleryMode.ACCORDION -> CardTransformPresets.accordionFold()
        SpatialGalleryMode.CARD_CUBE -> CardTransformPresets.cardCube()
        SpatialGalleryMode.BOOK_FLIP -> CardTransformPresets.bookFlip()
        SpatialGalleryMode.HELIX_DEPTH -> CardTransformPresets.helixDepthWheel()
        SpatialGalleryMode.CARD_DECK -> CardTransformPresets.cardDeckStack()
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

    init {
        clipToPadding = false
        setUseLogicalDirection(true)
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

private class HorizontalSpatialListView(
    context: Context,
) : SpatialListViewHost(context)

private class AccordionSpatialListView(
    context: Context,
) : SpatialListViewHost(context) {
    override val spacingDp: Int
        get() = 0
}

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
        val padHorizontalPx = coastalDpToPx(context, VIEW_DECK_PAD_H_DP)
        setPadding(padHorizontalPx, 0, padHorizontalPx, 0)
    }

    fun releaseDeckHost(controller: CardDeckTouchController) {
        controller.detach()
        resetSpatialHost()
    }
}
