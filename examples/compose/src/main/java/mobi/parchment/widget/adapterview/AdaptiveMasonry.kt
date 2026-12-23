// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import androidx.compose.foundation.lazy.layout.LazyLayout
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasurePolicy
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.getScrollViewportLength
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.Constraints
import mobi.parchment.compose.MosaicAnchor
import mobi.parchment.widget.adapterview.gridpatternview.KeyedMosaicItems
import kotlin.math.nextUp

internal interface MasonryItems :
    KeyedMosaicItems,
    MasonryPhotos

internal class AdaptiveMasonry(
    private val minimumLane: Int,
    private val gap: Int,
    items: MasonryItems,
    private val placeFromLeft: Boolean = false,
) : LazyLayoutMeasurePolicy {
    private var items by mutableStateOf(items)
    private var viewport: MasonryViewport? = null
    private var firstVisible: MosaicAnchor? = null
    private var resizeAnchor: MosaicAnchor? = null
    private var measuredOffset = 0L
    private var restore = false
    private var extent = 0
    val scroll = SpatialScroll(::constrain)

    private fun constrain(offset: Long): Long = viewport?.constrain(offset, extent) ?: 0L

    @Composable
    fun Content(modifier: Modifier = Modifier) {
        val grid = modifier.describeGrid().spatialScroll(scroll)
        LazyLayout(itemProvider = { items }, modifier = grid, measurePolicy = this)
    }

    private fun Modifier.describeGrid() =
        semantics {
            isTraversalGroup = true
            verticalScrollAxisRange = ScrollAxisRange({ scroll.offset.toFloat() }, ::scrollLimit)
            getScrollViewportLength { extent.toFloat() }
        }

    private fun scrollLimit(): Float {
        val position = scroll.offset.toFloat()
        return if (scroll.state.canScrollForward) maxOf(position + 1f, position.nextUp()) else position
    }

    fun jump(
        position: Int,
        edge: Int,
    ) {
        val target = checkNotNull(viewport).offsetFor(position, edge, extent)
        resizeAnchor = null
        scroll.jump(target)
    }

    /** The unchanged prefix may be reused without consulting the new snapshot. */
    fun submit(
        next: MasonryItems,
        firstChanged: Int,
    ) {
        viewport?.replace(next, firstChanged)
        items = next
        resizeAnchor = null
        if (next.itemCount == 0) {
            firstVisible = null
            scroll.update(0L)
        }
        restore = true
        scroll.forceRemeasure()
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        require(constraints.hasBoundedWidth && constraints.hasBoundedHeight) { "Masonry needs bounded dimensions" }
        val width = constraints.maxWidth
        val previous = viewport
        val resized = previous?.width != width || extent != constraints.maxHeight
        if (measuredOffset != scroll.offset) moved(previous, resized)
        extent = constraints.maxHeight
        if (width == 0 || extent == 0) {
            viewport = null
            scroll.update(0L)
            measuredOffset = scroll.offset
            return layout(width, extent) {}
        }
        val window = if (previous?.width == width) previous else MasonryViewport(width, minimumLane, gap, items)
        viewport = window
        updateScroll(window, resized)
        measuredOffset = scroll.offset
        val visible = window.visible(scroll.offset, extent)
        firstVisible = (visible.firstOrNull() ?: window.gapTile(scroll.offset))?.anchor()
        val children =
            visible.map { tile ->
                compose(tile.position).single().measure(Constraints.fixed(tile.width, tile.height))
            }
        return layout(width, extent) {
            children.forEachIndexed { index, child ->
                val tile = visible[index]
                if (placeFromLeft) child.place(tile.left, tile.top) else child.placeRelative(tile.left, tile.top)
            }
        }
    }

    private fun moved(
        previous: MasonryViewport?,
        resized: Boolean,
    ) {
        resizeAnchor = null
        if (resized && !restore && previous != null) {
            firstVisible = previous.leadingTile(scroll.offset, extent)?.anchor()
        }
    }

    private fun MasonryTile.anchor() = MosaicAnchor(items.idAt(position), position, top)

    private fun updateScroll(
        window: MasonryViewport,
        resized: Boolean,
    ) {
        val saved = resizeAnchor ?: firstVisible
        if (saved != null && (resized || restore)) {
            val position = checkNotNull(saved.positionIn(items))
            scroll.update(window.offsetFor(position, saved.edgeFromPadding, extent))
            if (!restore) resizeAnchor = saved
        } else {
            scroll.update()
        }
        restore = false
    }
}
