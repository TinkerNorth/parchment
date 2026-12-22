// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.layout.BeyondBoundsLayout
import androidx.compose.ui.layout.BeyondBoundsLayout.BeyondBoundsScope
import androidx.compose.ui.layout.BeyondBoundsLayout.LayoutDirection
import androidx.compose.ui.layout.BeyondBoundsLayoutProviderModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement

internal data class CarouselFocus(
    val carousel: NativeCarousel,
) : ModifierNodeElement<CarouselFocus.Node>() {
    override fun create() = Node(carousel)

    override fun update(node: Node) {
        node.carousel = carousel
    }

    class Node(
        var carousel: NativeCarousel,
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
                    LayoutDirection.Before -> false
                    LayoutDirection.After -> true
                    LayoutDirection.Left -> carousel.rtl
                    LayoutDirection.Right -> !carousel.rtl
                    else -> return null
                }
            return if (focus.focusState.hasFocus) carousel.search(forward) { block(OneCard) } else null
        }
    }

    private object OneCard : BeyondBoundsScope {
        override val hasMoreContent = false
    }
}
