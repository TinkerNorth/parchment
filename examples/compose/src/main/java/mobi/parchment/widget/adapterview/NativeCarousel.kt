// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.layout.LazyLayout
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasurePolicy
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.getScrollViewportLength
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.scrollToIndex
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.CarouselStyle
import kotlin.math.nextDown

private val maxPreview = 48.dp

/** One bounded horizontal viewport over full-width Compose cards. */
internal class NativeCarousel(
    override val itemCount: Int,
    private val style: CarouselStyle,
    private val initialOffset: Long,
    private val spacing: Int,
    private val card: @Composable (Int) -> Unit,
) : LazyLayoutItemProvider,
    LazyLayoutMeasurePolicy {
    private val mask = if (style.cornerRadiusPx > 0f) RoundedCornerShape(style.cornerRadiusPx) else RectangleShape
    private var frame: CarouselGeometry? = null
    private var rtl = false
    private var viewportWidth by mutableIntStateOf(0)
    private var maximum by mutableLongStateOf(0L)
    val scroll = SpatialScroll(::constrain)

    init {
        require(itemCount >= 0 && spacing >= 0) { "Supply a nonnegative card count and spacing" }
    }

    @Composable
    fun Content(modifier: Modifier = Modifier) {
        val strip = modifier.describeCards().spatialScroll(scroll, Orientation.Horizontal)
        LazyLayout(itemProvider = { this }, modifier = strip, measurePolicy = this)
    }

    private fun Modifier.describeCards() =
        semantics {
            val owner = scroll.host
            isTraversalGroup = true
            collectionInfo = CollectionInfo(1, itemCount)
            horizontalScrollAxisRange = ScrollAxisRange(::position, { maximum.toFloat() })
            getScrollViewportLength { viewportWidth.toFloat() }
            scrollToIndex { index ->
                val attached = owner != null && owner === scroll.host
                if (!attached || viewportWidth == 0 || index !in 0 until itemCount) {
                    false
                } else {
                    jump(index)
                    true
                }
            }
        }

    private fun position(): Float {
        val end = maximum.toFloat()
        return if (scroll.offset >= maximum) end else minOf(scroll.offset.toFloat(), end.nextDown())
    }

    private fun constrain(offset: Long) = frame?.clamp(offset) ?: 0L

    fun jump(
        position: Int,
        physicalLeft: Int? = null,
    ) {
        if (itemCount == 0) return
        val geometry = checkNotNull(frame)
        val index = position.coerceIn(0, itemCount - 1)
        val target =
            if (physicalLeft == null) {
                geometry.focalScroll(index)
            } else {
                geometry.scrollForEdge(index, physicalLeft, rtl)
            }
        scroll.jump(target)
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        require(constraints.hasBoundedWidth && constraints.hasBoundedHeight) { "Bound both carousel dimensions" }
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val geometry =
            CarouselGeometry(
                width,
                spacing,
                style.preferredCardWidthPx,
                maxPreview.roundToPx().coerceAtLeast(1),
                style.preset == MaskedCarouselView.Preset.MULTI_BROWSE,
                itemCount,
            )
        val firstMeasure = frame == null
        frame = geometry
        rtl = layoutDirection == LayoutDirection.Rtl
        viewportWidth = if (height == 0) 0 else width
        maximum = if (height == 0) 0L else geometry.maxScroll()
        scroll.update(if (firstMeasure) initialOffset else scroll.offset)
        val offset = scroll.offset
        val candidates = geometry.first(offset) until geometry.endExclusive(offset)
        val windows =
            candidates.mapNotNull { index ->
                val start = geometry.start(index, offset)
                val exposed = geometry.end(index, offset) - start
                if (height == 0 || exposed <= 0) return@mapNotNull null
                val bounds = Constraints(exposed, geometry.fullWidth(), height, height)
                start to compose(index).single().measure(bounds)
            }
        return layout(width, height) {
            for ((start, window) in windows) window.placeRelative(start, 0)
        }
    }

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        // The window uses the exposed width. The artwork keeps the full width.
        Layout(content = { card(index) }, modifier = Modifier.clip(mask)) { children, bounds ->
            val shown = bounds.minWidth
            val full = bounds.maxWidth
            val artwork = children.single().measure(Constraints.fixed(full, bounds.maxHeight))
            layout(shown, artwork.height) { artwork.place(-(full - shown) / 2, 0) }
        }
    }
}
