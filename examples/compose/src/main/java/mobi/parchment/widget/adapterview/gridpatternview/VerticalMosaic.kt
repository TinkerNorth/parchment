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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RemeasurementModifier
import androidx.compose.ui.unit.Constraints
import mobi.parchment.compose.LazyMosaic
import kotlin.math.roundToLong

/** A single bounded viewport over a fixed item snapshot. */
internal class VerticalMosaic(
    private val layout: LazyMosaic,
    private val items: LazyLayoutItemProvider,
) : LazyLayoutMeasurePolicy {
    private val chapters = layout.pattern.verticalIndex(items.itemCount)
    private var viewport: MosaicViewport? = null
    private var extent = 0
    private var offset by mutableLongStateOf(0L)
    private var fraction by mutableDoubleStateOf(0.0)
    private var maximum by mutableLongStateOf(0L)
    private var control by mutableStateOf<Remeasurement?>(null)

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
                control = remeasurement
            }
        }

    @Composable
    fun Content(modifier: Modifier = Modifier) {
        DisposableEffect(this) {
            onDispose { control = null }
        }
        val surface =
            modifier
                .clipToBounds()
                .then(measurement)
                .scrollable(scroll, Orientation.Vertical, reverseDirection = true)
        LazyLayout(itemProvider = { items }, modifier = surface, measurePolicy = this)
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

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        require(constraints.hasBoundedWidth && constraints.hasBoundedHeight) { "A mosaic needs bounded dimensions" }
        require(items.itemCount == chapters.itemCount()) { "Supply a new snapshot when the item count changes" }
        val width = constraints.maxWidth
        val window =
            viewport?.takeIf { it.breadth == width }
                ?: MosaicViewport(chapters, width, layout.spacingPx, layout.ratio)
        viewport = window
        extent = constraints.maxHeight
        maximum = (window.length - extent).coerceAtLeast(0L)
        if (offset > maximum || (offset == maximum && fraction > 0)) {
            offset = maximum
            fraction = 0.0
        }
        return measureTiles(window.visible(offset, extent), constraints)
    }
}
