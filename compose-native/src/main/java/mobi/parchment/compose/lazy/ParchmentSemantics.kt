// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.getScrollViewportLength
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.indexForKey
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.scrollByOffset
import androidx.compose.ui.semantics.scrollToIndex
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.LayoutDirection

private const val CIRCULAR_FALLBACK_CYCLES = 2048L

internal interface ParchmentSemantics {
    val scrollHostState: ParchmentState
    val orientation: Orientation
    val reverseLayout: Boolean
    val lineCount: Int
    val itemCount: Int
        get() = lineCount
    val breadthUnits: Int
    val viewportExtent: Int
    val scrollOffset: Long
    val maxScrollOffset: Long
    val isCircular: Boolean
        get() = false
    val circularPeriod: Long
        get() = 0L

    fun indexForKey(key: Any): Int

    fun scrollToIndex(position: Int): Boolean
}

internal fun isEffectiveReverseScrolling(
    orientation: Orientation,
    reverseLayout: Boolean,
    layoutDirection: LayoutDirection,
): Boolean = reverseLayout xor (orientation == Orientation.Horizontal && layoutDirection == LayoutDirection.Rtl)

internal fun resolveCircularSemanticsPeriod(surface: ParchmentSemantics): Long {
    val explicit = surface.circularPeriod
    val maxOffset = surface.maxScrollOffset
    return when {
        explicit > 0L -> explicit
        maxOffset <= 0L -> 0L
        maxOffset >= CIRCULAR_FALLBACK_CYCLES -> (maxOffset / CIRCULAR_FALLBACK_CYCLES).coerceAtLeast(1L)
        else -> maxOffset
    }
}

internal fun createScrollAxisRange(
    surface: ParchmentSemantics,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    isCircular: Boolean = surface.isCircular,
): ScrollAxisRange = createScrollAxisRange(surface, layoutDirection) { isCircular }

private fun createScrollAxisRange(
    surface: ParchmentSemantics,
    layoutDirection: LayoutDirection,
    circularProvider: () -> Boolean,
): ScrollAxisRange {
    val reverseScrolling =
        isEffectiveReverseScrolling(
            orientation = surface.orientation,
            reverseLayout = surface.reverseLayout,
            layoutDirection = layoutDirection,
        )
    return ScrollAxisRange(
        value = {
            if (circularProvider()) {
                val period = resolveCircularSemanticsPeriod(surface)
                if (period > 0L) wrapCircularPosition(surface.scrollOffset, period).toFloat() else 0f
            } else {
                surface.scrollOffset.toFloat()
            }
        },
        maxValue = {
            if (circularProvider()) {
                resolveCircularSemanticsPeriod(surface).toFloat()
            } else {
                surface.maxScrollOffset.toFloat()
            }
        },
        reverseScrolling = reverseScrolling,
    )
}

internal fun scrollSurfaceByDelta(
    surface: ParchmentSemantics,
    x: Float,
    y: Float,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
): Boolean {
    val raw = if (surface.orientation == Orientation.Vertical) y else x
    if (!raw.isFinite() || raw == 0f) return false
    val effectiveReverse = isEffectiveReverseScrolling(surface.orientation, surface.reverseLayout, layoutDirection)
    val signed = if (effectiveReverse) -raw else raw
    val consumed = surface.scrollHostState.dispatchRawDelta(signed)
    return consumed != 0f
}

internal suspend fun scrollSurfaceByOffset(
    surface: ParchmentSemantics,
    delta: Offset,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
): Offset {
    val vertical = surface.orientation == Orientation.Vertical
    val raw = if (vertical) delta.y else delta.x
    if (!raw.isFinite() || raw == 0f) return Offset.Zero
    val effectiveReverse = isEffectiveReverseScrolling(surface.orientation, surface.reverseLayout, layoutDirection)
    val signed = if (effectiveReverse) -raw else raw
    var consumedSigned = 0f
    surface.scrollHostState.scroll {
        consumedSigned = scrollBy(signed)
    }
    val consumedLogical = if (effectiveReverse) -consumedSigned else consumedSigned
    return if (vertical) Offset(0f, consumedLogical) else Offset(consumedLogical, 0f)
}

internal fun handleParchmentNavigationKey(
    surface: ParchmentSemantics,
    key: Key,
    type: KeyEventType,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
): Boolean {
    if (type != KeyEventType.KeyDown) return false
    return when (key) {
        Key.PageDown -> scrollSurfaceByPage(surface, forward = true, layoutDirection = layoutDirection)
        Key.PageUp -> scrollSurfaceByPage(surface, forward = false, layoutDirection = layoutDirection)
        Key.MoveHome -> surface.itemCount > 0 && surface.scrollToIndex(0)
        Key.MoveEnd -> surface.itemCount > 0 && surface.scrollToIndex(surface.itemCount - 1)
        else -> false
    }
}

private fun scrollSurfaceByPage(
    surface: ParchmentSemantics,
    forward: Boolean,
    layoutDirection: LayoutDirection,
): Boolean {
    val pageExtent = surface.viewportExtent.toFloat()
    val valid = surface.itemCount > 0 && pageExtent.isFinite() && pageExtent > 0f
    if (!valid) return false
    val effectiveReverse = isEffectiveReverseScrolling(surface.orientation, surface.reverseLayout, layoutDirection)
    val raw = if (forward) pageExtent else -pageExtent
    val signed = if (effectiveReverse) -raw else raw
    val consumed = surface.scrollHostState.dispatchRawDelta(signed)
    val scrollable =
        surface.maxScrollOffset > 0L &&
            (surface.scrollHostState.canScrollForward || surface.scrollHostState.canScrollBackward)
    return consumed != 0f || scrollable
}

internal fun Modifier.parchmentSemantics(
    surface: ParchmentSemantics,
    layoutDirection: LayoutDirection? = null,
    isCircular: Boolean? = null,
): Modifier = this.then(ParchmentSemanticsElement(surface, layoutDirection, isCircular))

private data class ParchmentSemanticsElement(
    val surface: ParchmentSemantics,
    val explicitLayoutDirection: LayoutDirection?,
    val explicitCircular: Boolean?,
) : ModifierNodeElement<ParchmentSemanticsNode>() {
    override fun create(): ParchmentSemanticsNode =
        ParchmentSemanticsNode(
            surface = surface,
            explicitLayoutDirection = explicitLayoutDirection,
            explicitCircular = explicitCircular,
        )

    override fun update(node: ParchmentSemanticsNode) {
        val changed =
            node.surface !== surface ||
                node.explicitLayoutDirection != explicitLayoutDirection ||
                node.explicitCircular != explicitCircular
        node.surface = surface
        node.explicitLayoutDirection = explicitLayoutDirection
        node.explicitCircular = explicitCircular
        if (changed) {
            node.invalidateSemantics()
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentSemantics"
        properties["orientation"] = surface.orientation
        properties["reverseLayout"] = surface.reverseLayout
        properties["isCircular"] = explicitCircular ?: surface.isCircular
    }
}

private class ParchmentSemanticsNode(
    var surface: ParchmentSemantics,
    var explicitLayoutDirection: LayoutDirection?,
    var explicitCircular: Boolean?,
) : Modifier.Node(),
    SemanticsModifierNode,
    KeyInputModifierNode {
    override fun onPreKeyEvent(event: KeyEvent): Boolean = false

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val resolvedDirection =
            explicitLayoutDirection ?: if (isAttached) requireLayoutDirection() else LayoutDirection.Ltr
        return handleParchmentNavigationKey(
            surface = surface,
            key = event.key,
            type = event.type,
            layoutDirection = resolvedDirection,
        )
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        val resolvedDirection = explicitLayoutDirection ?: requireLayoutDirection()
        isTraversalGroup = true
        val vertical = surface.orientation == Orientation.Vertical
        collectionInfo =
            if (vertical) {
                CollectionInfo(rowCount = surface.lineCount, columnCount = surface.breadthUnits)
            } else {
                CollectionInfo(rowCount = surface.breadthUnits, columnCount = surface.lineCount)
            }
        val axisRange =
            createScrollAxisRange(
                surface = surface,
                layoutDirection = resolvedDirection,
                circularProvider = { explicitCircular ?: surface.isCircular },
            )
        if (vertical) {
            verticalScrollAxisRange = axisRange
        } else {
            horizontalScrollAxisRange = axisRange
        }
        getScrollViewportLength { surface.viewportExtent.toFloat() }
        indexForKey(surface::indexForKey)
        scrollToIndex { position -> surface.scrollToIndex(position) }
        scrollBy { x, y ->
            val currentDirection =
                explicitLayoutDirection ?: if (isAttached) requireLayoutDirection() else resolvedDirection
            scrollSurfaceByDelta(surface, x, y, currentDirection)
        }
        scrollByOffset { delta ->
            val currentDirection =
                explicitLayoutDirection ?: if (isAttached) requireLayoutDirection() else resolvedDirection
            scrollSurfaceByOffset(surface, delta, currentDirection)
        }
    }
}
