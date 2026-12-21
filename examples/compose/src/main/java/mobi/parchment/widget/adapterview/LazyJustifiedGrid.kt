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
import androidx.compose.ui.unit.Constraints
import mobi.parchment.compose.MosaicAnchor
import mobi.parchment.widget.adapterview.gridpatternview.KeyedMosaicItems

internal interface JustifiedItems :
    KeyedMosaicItems,
    JustifiedPhotos

/** One bounded vertical grid. Supply one composable child per photo. */
internal class LazyJustifiedGrid(
    items: JustifiedItems,
    private val targetHeight: Int,
    private val gap: Int,
) : LazyLayoutMeasurePolicy {
    private var items by mutableStateOf(items)
    private var count = items.itemCount
    private var viewport = JustifiedViewport(0, targetHeight, gap, items)
    private var anchor: MosaicAnchor? = null
    private var reflow = false
    private var extent = 0
    private val movement = SpatialScroll(::constrain)
    val scroll = movement.state

    @Composable
    fun Content(modifier: Modifier = Modifier) {
        LazyLayout(itemProvider = { items }, modifier = modifier.spatialScroll(movement), measurePolicy = this)
    }

    private fun constrain(requested: Long): Long = viewport.constrain(requested, extent)

    fun jump(
        position: Int,
        edge: Int,
    ) {
        movement.jump(viewport.offsetFor(position, edge, extent))
    }

    fun append(next: JustifiedItems) {
        viewport.append(next)
        reflow = true
        count = next.itemCount
        items = next
        movement.forceRemeasure()
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        require(constraints.hasBoundedWidth && constraints.hasBoundedHeight) { "A photo grid needs bounded dimensions" }
        require(items.itemCount == count) { "Keep each photo snapshot immutable" }
        val width = constraints.maxWidth
        extent = constraints.maxHeight
        val visible = photos(width)
        val children =
            visible.map { photo ->
                compose(photo.position).single().measure(Constraints.fixed(photo.width, photo.height))
            }
        return layout(width, extent) {
            children.forEachIndexed { index, child ->
                val photo = visible[index]
                child.placeRelative(photo.left, photo.top)
            }
        }
    }

    private fun photos(width: Int): List<VisiblePhoto> {
        if (viewport.width != width) {
            viewport = JustifiedViewport(width, targetHeight, gap, items)
            reflow = true
        }
        val collapsed = width == 0 || extent == 0
        val saved = anchor
        if (!collapsed && reflow && saved != null) {
            val position = checkNotNull(saved.positionIn(items))
            movement.update(viewport.offsetFor(position, saved.edgeFromPadding, extent))
        } else {
            movement.update()
        }
        val visible = viewport.visible(movement.offset, extent)
        reflow = collapsed
        if (!collapsed) {
            val first = visible.firstOrNull() ?: viewport.gapPhoto(movement.offset)
            anchor = first?.let { MosaicAnchor(items.idAt(it.position), it.position, it.top) }
        }
        return visible
    }
}
