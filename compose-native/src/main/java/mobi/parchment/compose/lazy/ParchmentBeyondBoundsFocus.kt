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

internal interface BeyondBoundsNavigator {
    fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        block: () -> T?,
    ): T?
}

internal data class ParchmentBeyondBoundsElement(
    val navigator: BeyondBoundsNavigator,
    val orientation: Orientation,
    val reverseLayout: Boolean,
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
        val forward = resolveForward(direction) ?: return null
        return navigator.searchBeyondBounds(forward, focusTarget::getFocusedRect) {
            block(SingleStepScope)
        }
    }

    private fun resolveForward(direction: LayoutDirection): Boolean? {
        val naturalForward =
            when (direction) {
                LayoutDirection.After -> true
                LayoutDirection.Before -> false
                LayoutDirection.Below -> if (orientation == Orientation.Vertical) true else null
                LayoutDirection.Above -> if (orientation == Orientation.Vertical) false else null
                LayoutDirection.Right -> resolveHorizontalDirection(right = true)
                LayoutDirection.Left -> resolveHorizontalDirection(right = false)
                else -> null
            }
        return naturalForward?.let { if (reverseLayout) !it else it }
    }

    private fun resolveHorizontalDirection(right: Boolean): Boolean? {
        if (orientation != Orientation.Horizontal) return null
        val rtl = requireLayoutDirection() == ComposeLayoutDirection.Rtl
        return if (rtl) !right else right
    }

    private object SingleStepScope : BeyondBoundsScope {
        override val hasMoreContent: Boolean = false
    }
}
