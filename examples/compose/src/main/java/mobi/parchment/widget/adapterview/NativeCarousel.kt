// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.Remeasurement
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
import mobi.parchment.engine.CarouselEngine
import kotlin.math.nextDown

private val maxPreview = 48.dp

private object RevealCard : BringIntoViewSpec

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
    private var frame: CarouselEngine? = null
    private val focus = CardFocus()
    var rtl = false
        private set
    private var viewportWidth by mutableIntStateOf(0)
    private var maximum by mutableLongStateOf(0L)
    val scroll = SpatialScroll(::constrain)

    init {
        require(itemCount >= 0 && spacing >= 0) { "Supply a nonnegative card count and spacing" }
    }

    @Composable
    fun Content(modifier: Modifier = Modifier) {
        val strip =
            modifier
                .then(CarouselFocus(this))
                .describeCards()
                .spatialScroll(scroll, Orientation.Horizontal, RevealCard)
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

    private data class Neighbor(
        val index: Int,
        val forward: Boolean,
        val owner: Remeasurement,
    )

    private inner class CardFocus {
        private var focused: Int? = null
        private var pending: Neighbor? = null

        fun outside(): Neighbor? =
            pending?.takeIf {
                it.owner === scroll.host && viewportWidth > 0 && neighbor(it.forward) == it.index
            }

        fun changed(
            index: Int,
            active: Boolean,
        ) {
            if (active) {
                focused = index
                if (pending?.owner !== scroll.host) reveal()
            } else if (focused == index) {
                focused = null
            }
        }

        private fun reveal(retract: Boolean = false) {
            val geometry = frame ?: return
            val target = offsetFor(geometry, scroll.offset)
            if (scroll.host != null && target != scroll.offset) {
                scroll.jump(target)
            } else if (retract) {
                scroll.forceRemeasure()
            }
        }

        fun offsetFor(
            geometry: CarouselEngine,
            offset: Long,
        ): Long {
            val index = focused ?: return offset
            val exposed = geometry.end(index, offset) - geometry.start(index, offset)
            return if (exposed < geometry.fullWidth()) geometry.focalScroll(index) else offset
        }

        private fun neighbor(forward: Boolean): Int? {
            val geometry = frame ?: return null
            val offset = scroll.offset
            val candidates = geometry.first(offset) until geometry.endExclusive(offset)

            fun visible(index: Int) = geometry.end(index, offset) > geometry.start(index, offset)

            val adjacent =
                if (forward) {
                    candidates.lastOrNull(::visible)?.plus(1)
                } else {
                    candidates.firstOrNull(::visible)?.minus(1)
                }
            return adjacent?.takeIf { it in 0 until itemCount }
        }

        fun <T> search(
            forward: Boolean,
            block: () -> T?,
        ): T? {
            val owner = scroll.host
            val target = if (pending == null && viewportWidth > 0) neighbor(forward) else null
            if (owner == null || target == null) return null
            val previous = focused
            pending = Neighbor(target, forward, owner)
            return try {
                owner.forceRemeasure()
                block()
            } finally {
                pending = null
                if (owner === scroll.host) {
                    if (focused == previous) owner.forceRemeasure() else reveal(retract = true)
                }
            }
        }
    }

    fun <T> search(
        forward: Boolean,
        block: () -> T?,
    ): T? = focus.search(forward, block)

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

    private fun updateViewport(
        geometry: CarouselEngine,
        width: Int,
        height: Int,
    ) {
        val firstMeasure = frame == null
        val resized = viewportWidth != width || frame?.fullWidth() != geometry.fullWidth()
        frame = geometry
        viewportWidth = if (height == 0) 0 else width
        maximum = if (height == 0) 0L else geometry.maxScroll()
        val requested = if (firstMeasure) initialOffset else scroll.offset
        scroll.update(if (resized && viewportWidth > 0) focus.offsetFor(geometry, requested) else requested)
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        require(constraints.hasBoundedWidth && constraints.hasBoundedHeight) { "Bound both carousel dimensions" }
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val geometry =
            CarouselEngine.create(
                width,
                spacing,
                style.preferredCardWidthPx,
                maxPreview.roundToPx().coerceAtLeast(1),
                if (style.preset == MaskedCarouselView.Preset.MULTI_BROWSE) {
                    CarouselEngine.Preset.MULTI_BROWSE
                } else {
                    CarouselEngine.Preset.HERO
                },
                itemCount,
                false,
            )
        rtl = layoutDirection == LayoutDirection.Rtl
        updateViewport(geometry, width, height)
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
        val adjacent = focus.outside()
        val outside =
            adjacent?.let {
                val bounds = Constraints.fixed(geometry.fullWidth(), height)
                compose(it.index).single().measure(bounds)
            }
        val before = adjacent?.forward == false
        return layout(width, height) {
            if (before) outside?.placeRelative(-geometry.fullWidth(), 0)
            for ((start, window) in windows) window.placeRelative(start, 0)
            if (!before) outside?.placeRelative(width, 0)
        }
    }

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        // The window uses the exposed width. The artwork keeps the full width.
        val window = Modifier.clip(mask).onFocusChanged { focus.changed(index, it.hasFocus) }.focusGroup()
        Layout(content = { card(index) }, modifier = window) { children, bounds ->
            val shown = bounds.minWidth
            val full = bounds.maxWidth
            val artwork = children.single().measure(Constraints.fixed(full, bounds.maxHeight))
            layout(shown, artwork.height) { artwork.place(-(full - shown) / 2, 0) }
        }
    }
}
