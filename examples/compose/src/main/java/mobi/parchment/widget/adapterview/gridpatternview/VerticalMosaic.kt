// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.lazy.layout.LazyLayout
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasurePolicy
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RemeasurementModifier
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.getScrollViewportLength
import androidx.compose.ui.semantics.indexForKey
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.scrollToIndex
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.Constraints
import mobi.parchment.compose.LazyMosaic
import mobi.parchment.compose.MosaicAnchor
import kotlin.math.roundToLong

private object Loading : LazyLayoutItemProvider {
    override val itemCount = 0

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) = Unit
}

/** A single bounded viewport. Each supplied snapshot must keep its own order. */
internal class VerticalMosaic(
    private val layout: LazyMosaic,
    items: LazyLayoutItemProvider,
) : LazyLayoutMeasurePolicy {
    private var items by mutableStateOf(items)
    private var chapters = layout.pattern.verticalIndex(items.itemCount)
    private var anchor: MosaicAnchor? = null
    private var viewport: MosaicViewport? = null
    private var extent by mutableIntStateOf(0)
    private var extra: Long? = null
    private var offset by mutableLongStateOf(0L)
    private var fraction by mutableDoubleStateOf(0.0)
    private var maximum by mutableLongStateOf(0L)
    private var attached by mutableStateOf<Remeasurement?>(null)
    private val control: Remeasurement?
        get() = if (extent == 0) null else attached

    val scroll: ScrollableState =
        object : ScrollableState by ScrollableState(::consume) {
            override val canScrollForward: Boolean
                get() = control != null && (offset < maximum || fraction < 0)

            override val canScrollBackward: Boolean
                get() = control != null && (offset > 0 || fraction > 0)
        }

    // Round only the local movement. Large absolute offsets lose pixels in a Float.
    private fun consume(delta: Float): Float {
        val host = control ?: return 0f
        val movement = (fraction + delta).coerceIn(-offset.toDouble(), (maximum - offset).toDouble())
        val consumed = movement - fraction
        val pixels = movement.roundToLong()
        fraction = movement - pixels
        if (pixels != 0L) {
            offset += pixels
            host.forceRemeasure()
        }
        return consumed.toFloat()
    }

    private val measurement =
        object : RemeasurementModifier {
            override fun onRemeasurementAvailable(remeasurement: Remeasurement) {
                attached = remeasurement
            }
        }

    @Composable
    fun Content(modifier: Modifier = Modifier) {
        DisposableEffect(this) {
            onDispose { attached = null }
        }
        val surface =
            modifier
                .clipToBounds()
                .then(measurement)
                .then(MosaicFocus(this))
                .describeWindow()
                .scrollable(scroll, Orientation.Vertical, reverseDirection = true)
        LazyLayout(itemProvider = { items }, modifier = surface, measurePolicy = this)
    }

    private fun Modifier.describeWindow() =
        semantics {
            isTraversalGroup = true
            val rows = chapters.line(chapters.groupCount()).coerceAtMost(Int.MAX_VALUE.toLong())
            collectionInfo = CollectionInfo(rows.toInt(), chapters.breadth())
            verticalScrollAxisRange = ScrollAxisRange({ offset.toFloat() }, { maximum.toFloat() })
            getScrollViewportLength { extent.toFloat() }
            if (items is KeyedMosaicItems) indexForKey { items.getIndex(it) }
            scrollToIndex { position ->
                if (position !in 0 until items.itemCount || control == null || viewport == null) {
                    false
                } else {
                    jump(position, 0)
                    true
                }
            }
        }

    fun jump(
        position: Int,
        edgeFromPadding: Int,
    ) {
        val host = checkNotNull(control)
        offset = checkNotNull(viewport).pixels.scrollForTile(position, edgeFromPadding, extent)
        fraction = 0.0
        host.forceRemeasure()
    }

    fun <T> search(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        block: () -> T?,
    ): T? {
        val host = control
        val target = viewport?.adjacent(if (forward) offset + extent else offset, forward)
        if (host == null || target == null) return null
        extra = target
        return try {
            host.forceRemeasure()
            val previous = focusedBounds()
            val result = block()
            val next = focusedBounds()?.takeUnless { it == previous }
            if (next != null && (if (forward) next.top >= extent else next.bottom <= 0f)) {
                offset = (if (forward) target else target + 1 - extent).coerceIn(0L, maximum)
                fraction = 0.0
            }
            result
        } finally {
            extra = null
            host.forceRemeasure()
        }
    }

    fun submit(next: KeyedMosaicItems?) {
        require(items is KeyedMosaicItems || items === Loading) { "Start with a keyed snapshot" }
        chapters = layout.pattern.verticalIndex(next?.itemCount ?: 0)
        // No measure runs between submissions while the window is detached.
        if (next?.itemCount == 0) {
            anchor = null
            offset = 0L
            fraction = 0.0
        }
        items = next ?: Loading
        viewport = null
        control?.forceRemeasure()
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        require(constraints.hasBoundedWidth && constraints.hasBoundedHeight) { "A mosaic needs bounded dimensions" }
        require(items.itemCount == chapters.itemCount()) { "Supply a new snapshot when the item count changes" }
        val width = constraints.maxWidth
        extent = if (width == 0) 0 else constraints.maxHeight
        if (extent == 0) return layout(width, constraints.maxHeight) {}
        val snapshot = items as? KeyedMosaicItems
        val window = viewport?.takeIf { it.breadth == width } ?: reflow(width, snapshot)
        maximum = (window.length - extent).coerceAtLeast(0L)
        if (offset > maximum || (offset == maximum && fraction > 0)) {
            offset = maximum
            fraction = 0.0
        }
        val visible = window.visible(offset, extent)
        if (snapshot != null) anchor = visible.firstAnchor(snapshot::idAt)
        return measureTiles(withFocusRow(visible, window), constraints)
    }

    private fun withFocusRow(
        visible: List<VisibleTile>,
        window: MosaicViewport,
    ): List<VisibleTile> {
        val edge = extra ?: return visible
        val adjacent =
            window.visible(edge, 1).map {
                VisibleTile(it.position, it.tile, (edge - offset + it.edge).toInt())
            }
        return (visible + adjacent).distinctBy { it.position }
    }

    private fun reflow(
        width: Int,
        snapshot: KeyedMosaicItems?,
    ): MosaicViewport {
        val window = MosaicViewport(chapters, width, layout.spacingPx, layout.ratio)
        val saved = anchor
        val position = saved?.positionIn(snapshot)
        if (position != null) {
            offset = window.pixels.scrollForTile(position, saved.edgeFromPadding, extent)
            fraction = 0.0
        }
        viewport = window
        return window
    }
}
