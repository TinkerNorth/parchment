// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import androidx.compose.foundation.lazy.layout.LazyLayout
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasurePolicy
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RemeasurementModifier
import androidx.compose.ui.unit.Constraints
import mobi.parchment.compose.LazyMosaic

/** A single bounded viewport over a fixed item snapshot. */
internal class VerticalMosaic(
    private val layout: LazyMosaic,
    private val items: LazyLayoutItemProvider,
) : LazyLayoutMeasurePolicy {
    private val chapters = layout.pattern.verticalIndex(items.itemCount)
    private var viewport: MosaicViewport? = null
    private var extent = 0
    private var offset = 0L
    private var control: Remeasurement? = null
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
        LazyLayout(itemProvider = { items }, modifier = modifier.clipToBounds().then(measurement), measurePolicy = this)
    }

    fun jump(
        position: Int,
        edgeFromPadding: Int,
    ) {
        val host = checkNotNull(control)
        offset = checkNotNull(viewport).pixels.scrollForTile(position, edgeFromPadding, extent)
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
        offset = offset.coerceAtMost((window.length - extent).coerceAtLeast(0L))
        return measureTiles(window.visible(offset, extent), constraints)
    }
}
