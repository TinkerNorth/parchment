// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Rect
import android.view.View
import android.widget.TextView
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.roundToIntRect
import androidx.core.view.allViews
import androidx.core.view.children
import mobi.parchment.compose.test.R
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

internal data class MasonryPrint(
    val label: String,
    val artwork: IntRect,
    val clip: IntRect,
)

internal fun masonryViews(
    host: ComposeView,
    grid: MasonryGridView<*>,
): Map<Long, MasonryPrint> =
    buildMap {
        assertEquals(48, grid.adapter.count)
        assertEquals(host.layoutDirection, grid.layoutDirection)
        val viewport = IntRect(0, 0, host.width, host.height)
        val window = Rect()
        assertTrue(host.getLocalVisibleRect(window))
        val exposed = IntRect(window.left, window.top, window.right, window.bottom)
        for (child in grid.children) {
            val id = grid.adapter.getItemId(grid.getPositionForView(child))
            val card = child.allViews.filterIsInstance<TextView>().single()
            assertEquals("Direction of print $id", host.layoutDirection, card.layoutDirection)
            val artwork = host.bounds(card, Rect(0, 0, card.width, card.height))
            val clip = artwork.intersect(viewport)
            val visible = Rect()
            val expected = clip.intersect(exposed)
            val shown = card.getLocalVisibleRect(visible)
            assertEquals("Visibility of print $id", !expected.isEmpty, shown)
            if (shown) assertEquals("Window clip of print $id", expected, host.bounds(card, visible))
            record(host, id, MasonryPrint(card.text.toString(), artwork, clip))
        }
        assertTrue(isNotEmpty())
    }

private fun ComposeView.bounds(
    card: TextView,
    rect: Rect,
): IntRect {
    offsetDescendantRectToMyCoords(card, rect)
    return IntRect(rect.left, rect.top, rect.right, rect.bottom)
}

internal fun masonryCompose(host: ComposeView): Map<Long, MasonryPrint> =
    buildMap {
        val rtl = host.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val direction = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr

        fun collect(node: SemanticsNode) {
            val tag = node.config.getOrNull(SemanticsProperties.TestTag)
            if (tag != null && node.layoutInfo.isPlaced) {
                val id = tag.substringAfter('/').toLong()
                assertEquals("48/$id", tag)
                assertEquals("Direction of print $id", direction, node.layoutInfo.layoutDirection)
                val label = node.config[SemanticsProperties.Text].single().text
                val artwork = IntRect(node.positionInRoot.round(), node.size)
                record(host, id, MasonryPrint(label, artwork, node.boundsInRoot.roundToIntRect()))
            }
            for (child in node.children) collect(child)
        }

        val root = host.getChildAt(0) as RootForTest
        collect(root.semanticsOwner.rootSemanticsNode)
        assertTrue(isNotEmpty())
        assertEquals(size, root.semanticsOwner.unmergedRootSemanticsNode.checkCaptionDirections(direction))
    }

internal fun SemanticsNode.checkCaptionDirections(direction: LayoutDirection): Int {
    val caption = layoutInfo.isPlaced && SemanticsProperties.Text in config
    if (caption) assertEquals("Caption layout direction", direction, layoutInfo.layoutDirection)
    return children.sumOf { it.checkCaptionDirections(direction) } + if (caption) 1 else 0
}

private fun MutableMap<Long, MasonryPrint>.record(
    host: ComposeView,
    id: Long,
    print: MasonryPrint,
) {
    assertTrue("Unknown print $id", id in 0L until 48L)
    assertEquals(host.context.getString(R.string.gallery_card, id + 1), print.label)
    val viewport = IntRect(0, 0, host.width, host.height)
    assertTrue("Empty clip on ${print.label}", !print.clip.isEmpty)
    assertEquals(print.label, viewport.intersect(print.artwork), print.clip)
    assertNull("Duplicate print $id", put(id, print))
}
