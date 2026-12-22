// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.focus.getFocusedRect
import androidx.compose.ui.layout.BeyondBoundsLayout
import androidx.compose.ui.layout.BeyondBoundsLayout.BeyondBoundsScope
import androidx.compose.ui.layout.BeyondBoundsLayout.LayoutDirection
import androidx.compose.ui.layout.BeyondBoundsLayoutProviderModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement

internal data class MosaicFocus(
    val surface: VerticalMosaic,
) : ModifierNodeElement<MosaicFocus.Node>() {
    override fun create() = Node(surface)

    override fun update(node: Node) {
        node.surface = surface
    }

    class Node(
        var surface: VerticalMosaic,
    ) : DelegatingNode(),
        BeyondBoundsLayoutProviderModifierNode,
        BeyondBoundsLayout {
        private val focus = delegate(FocusTargetModifierNode(Focusability.Never))

        override val beyondBoundsLayout: BeyondBoundsLayout
            get() = this

        override fun <T> layout(
            direction: LayoutDirection,
            block: BeyondBoundsScope.() -> T?,
        ): T? {
            val forward =
                when (direction) {
                    LayoutDirection.Below -> true
                    LayoutDirection.Above -> false
                    else -> return null
                }
            return surface.search(forward, focus::getFocusedRect) { block(OneRow) }
        }
    }

    private object OneRow : BeyondBoundsScope {
        override val hasMoreContent = false
    }
}
