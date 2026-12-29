// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.focus.getFocusedRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.BeyondBoundsLayout
import androidx.compose.ui.layout.BeyondBoundsLayout.BeyondBoundsScope
import androidx.compose.ui.layout.BeyondBoundsLayout.LayoutDirection
import androidx.compose.ui.layout.BeyondBoundsLayoutProviderModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.LayoutDirection as ComposeLayoutDirection

internal const val MAX_BEYOND_BOUNDS_STEPS: Int = 8

internal interface BeyondBoundsNavigator {
    fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        block: () -> T?,
    ): T?

    fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        maxSteps: Int,
        block: (hasMoreContent: Boolean) -> T?,
    ): T? = searchBeyondBounds(forward, focusedBounds) { block(false) }
}

internal inline fun <T> runBeyondBoundsSteps(
    maxSteps: Int,
    hasTarget: (step: Int) -> Boolean,
    evaluate: (step: Int, hasMoreContent: Boolean) -> T?,
): T? {
    val limit = maxSteps.coerceAtLeast(1)
    var result: T? = null
    var step = 1
    while (step <= limit && result == null && hasTarget(step)) {
        val hasMore = step < limit && hasTarget(step + 1)
        result = evaluate(step, hasMore)
        step++
    }
    return result
}

private const val HASH_MULTIPLIER = 31

internal class ParchmentBeyondBoundsElement(
    private val navigator: BeyondBoundsNavigator,
    private val orientation: Orientation,
    private val reverseLayout: Boolean,
) : ModifierNodeElement<ParchmentBeyondBoundsNode>() {
    override fun create(): ParchmentBeyondBoundsNode = ParchmentBeyondBoundsNode(navigator, orientation, reverseLayout)

    override fun update(node: ParchmentBeyondBoundsNode) {
        node.navigator = navigator
        node.orientation = orientation
        node.reverseLayout = reverseLayout
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentBeyondBounds"
        properties["orientation"] = orientation
        properties["reverseLayout"] = reverseLayout
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentBeyondBoundsElement) return false
        return navigator == other.navigator &&
            orientation == other.orientation &&
            reverseLayout == other.reverseLayout
    }

    override fun hashCode(): Int {
        var result = navigator.hashCode()
        result = HASH_MULTIPLIER * result + orientation.hashCode()
        result = HASH_MULTIPLIER * result + reverseLayout.hashCode()
        return result
    }
}

internal class ParchmentBeyondBoundsNode(
    var navigator: BeyondBoundsNavigator,
    var orientation: Orientation,
    var reverseLayout: Boolean,
) : DelegatingNode(),
    BeyondBoundsLayoutProviderModifierNode,
    BeyondBoundsLayout {
    private val focusTarget = delegate(FocusTargetModifierNode(Focusability.Never))

    override val beyondBoundsLayout: BeyondBoundsLayout
        get() = this

    override fun <T> layout(
        direction: LayoutDirection,
        block: BeyondBoundsScope.() -> T?,
    ): T? {
        val forward = resolveForward(direction, requireLayoutDirection()) ?: return null
        return navigator.searchBeyondBounds(
            forward = forward,
            focusedBounds = focusTarget::getFocusedRect,
            maxSteps = MAX_BEYOND_BOUNDS_STEPS,
        ) { hasMore ->
            val scope = if (hasMore) MoreContentScope else ExhaustedScope
            block(scope)
        }
    }

    internal fun resolveForward(
        direction: LayoutDirection,
        layoutDirection: ComposeLayoutDirection,
    ): Boolean? =
        when (direction) {
            LayoutDirection.After -> true
            LayoutDirection.Before -> false
            LayoutDirection.Below -> if (orientation == Orientation.Vertical) !reverseLayout else null
            LayoutDirection.Above -> if (orientation == Orientation.Vertical) reverseLayout else null
            LayoutDirection.Right -> resolveHorizontalDirection(right = true, layoutDirection = layoutDirection)
            LayoutDirection.Left -> resolveHorizontalDirection(right = false, layoutDirection = layoutDirection)
            else -> null
        }

    private fun resolveHorizontalDirection(
        right: Boolean,
        layoutDirection: ComposeLayoutDirection,
    ): Boolean? {
        if (orientation != Orientation.Horizontal) return null
        val effectiveReverse = (layoutDirection == ComposeLayoutDirection.Rtl) xor reverseLayout
        return if (effectiveReverse) !right else right
    }

    private object MoreContentScope : BeyondBoundsScope {
        override val hasMoreContent: Boolean = true
    }

    private object ExhaustedScope : BeyondBoundsScope {
        override val hasMoreContent: Boolean = false
    }
}
