// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ComposeViewContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.MosaicGroup
import mobi.parchment.widget.adapterview.gridpatternview.MosaicPattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val BREADTH = 107
private const val GAP = 3
private const val RATIO = 1.5f
private const val INSET = 5

@RunWith(AndroidJUnit4::class)
class MosaicGroupTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun verticalGroupKeepsPhysicalColumnsAndTrailingRemainder() {
        activity.scenario.onActivity(::vertical)
    }

    @Test
    fun horizontalGroupMirrorsOnlyItsLogicalAxis() {
        activity.scenario.onActivity(::horizontal)
    }

    @Test
    fun partialGroupEndsAtTheFurthestOccupiedEdge() {
        activity.scenario.onActivity(::partial)
    }

    @Test
    fun tightViewportClipsWithoutResizingTiles() {
        activity.scenario.onActivity(::tight)
    }

    @Test
    fun invalidGroupsFailMeasurementAndLeaveTheScreenUsable() {
        activity.scenario.onActivity(::invalid)
    }

    private fun invalid(screen: ShelfConsumerActivity) {
        reject(screen, count = 5, MeasureSpec.EXACTLY, "Each child needs a tile")
        reject(screen, count = 4, MeasureSpec.UNSPECIFIED, "A mosaic needs a bounded cross axis")
        val recovered = render(screen, vertical = true)
        assertEquals(IntSize(107, 205), recovered.size)
    }

    private fun vertical(screen: ShelfConsumerActivity) {
        for (direction in LayoutDirection.entries) {
            val group = render(screen, vertical = true, direction = direction)
            assertEquals(IntSize(107, 205), group.size)
            val tiles = group.children
            assertEquals(Rect(72f, 52f, 105f, 101f), tiles[0].boundsInRoot)
            assertEquals(Rect(0f, 0f, 69f, 101f), tiles[1].boundsInRoot)
            assertEquals(Rect(72f, 0f, 105f, 49f), tiles[2].boundsInRoot)
            assertEquals(Rect(0f, 156f, 105f, 205f), tiles[3].boundsInRoot)
        }
    }

    private fun horizontal(screen: ShelfConsumerActivity) {
        val group = render(screen, vertical = false)
        assertEquals(IntSize(205, 107), group.size)
        val tiles = group.children
        assertEquals(Rect(52f, 72f, 101f, 105f), tiles[0].boundsInRoot)
        assertEquals(Rect(0f, 0f, 101f, 69f), tiles[1].boundsInRoot)
        assertEquals(Rect(0f, 72f, 49f, 105f), tiles[2].boundsInRoot)
        assertEquals(Rect(156f, 0f, 205f, 105f), tiles[3].boundsInRoot)
        val reversed = render(screen, vertical = false, direction = LayoutDirection.Rtl).children
        assertEquals(Rect(104f, 72f, 153f, 105f), reversed[0].boundsInRoot)
        assertEquals(Rect(0f, 0f, 49f, 105f), reversed[3].boundsInRoot)
    }

    private fun partial(screen: ShelfConsumerActivity) {
        val column = render(screen, vertical = true, count = 3)
        assertEquals(IntSize(107, 101), column.size)
        assertEquals(Rect(72f, 0f, 105f, 49f), column.children.last().boundsInRoot)
        val row = render(screen, vertical = false, count = 2)
        assertEquals(IntSize(101, 107), row.size)
        assertEquals(Rect(0f, 0f, 101f, 69f), row.children.last().boundsInRoot)
        val empty = render(screen, vertical = true, count = 0)
        assertEquals(IntSize(107, 0), empty.size)
    }

    private fun tight(screen: ShelfConsumerActivity) {
        val group = render(screen, vertical = true, viewport = IntSize(BREADTH, 57))
        assertEquals(IntSize(107, 57), group.size)
        val tile = group.children.first()
        assertEquals(IntSize(33, 49), tile.size)
        assertEquals(Rect(72f, 52f, 105f, 57f), tile.boundsInRoot)
        val narrow = render(screen, vertical = true, viewport = IntSize(5, 57))
        assertEquals(IntSize(5, 17), narrow.size)
        assertEquals(Rect(3f, 5f, 5f, 7f), narrow.children.first().boundsInRoot)
    }

    private fun render(
        screen: ShelfConsumerActivity,
        vertical: Boolean,
        count: Int = 4,
        direction: LayoutDirection = LayoutDirection.Ltr,
        viewport: IntSize = if (vertical) IntSize(BREADTH, 300) else IntSize(300, BREADTH),
    ): SemanticsNode {
        val host = ComposeView(screen)
        host.setPadding(INSET, INSET, INSET, INSET)
        val pattern = MosaicPattern(vertical, mosaicPlacements(vertical))
        host.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                MosaicGroup(pattern, GAP, RATIO, Modifier.testTag("group")) {
                    repeat(count) { Tile(it) }
                }
            }
        }
        screen.setContentView(host)
        val widthMode = if (vertical) MeasureSpec.EXACTLY else MeasureSpec.AT_MOST
        val heightMode = if (vertical) MeasureSpec.AT_MOST else MeasureSpec.EXACTLY
        val width = MeasureSpec.makeMeasureSpec(viewport.width + 2 * INSET, widthMode)
        val height = MeasureSpec.makeMeasureSpec(viewport.height + 2 * INSET, heightMode)
        host.measure(width, height)
        host.layout(0, 0, host.measuredWidth, host.measuredHeight)
        val root = host.getChildAt(0) as RootForTest
        val rootNode = root.semanticsOwner.rootSemanticsNode
        val group = rootNode.children.single()
        assertEquals("group", group.config[SemanticsProperties.TestTag])
        assertEquals(count, group.children.size)
        for ((index, child) in group.children.withIndex()) {
            assertEquals(listOf("Tile $index"), child.config[SemanticsProperties.ContentDescription])
        }
        return group
    }
}

private fun reject(
    screen: ShelfConsumerActivity,
    count: Int,
    widthMode: Int,
    expected: String,
) {
    val parent = screen.findViewById<ViewGroup>(android.R.id.content)
    val host = ComposeView(screen)
    val pattern = MosaicPattern(true, mosaicPlacements(true))
    host.setContent {
        MosaicGroup(pattern, GAP, RATIO) {
            repeat(count) { Tile(it) }
        }
    }
    host.createComposition(ComposeViewContext(parent))
    val width = MeasureSpec.makeMeasureSpec(BREADTH, widthMode)
    val height = MeasureSpec.makeMeasureSpec(300, MeasureSpec.AT_MOST)
    try {
        val error = assertThrows(IllegalArgumentException::class.java) { host.measure(width, height) }
        assertEquals(expected, error.message)
    } finally {
        host.disposeComposition()
    }
    assertFalse(host.hasComposition)
}

internal fun mosaicPlacements(vertical: Boolean): List<GridPatternItemDefinition> =
    listOf(
        GridPatternItemDefinition(1, 2, 1, 1),
        GridPatternItemDefinition(0, 0, 2, 2),
        GridPatternItemDefinition(0, 2, 1, 1),
        GridPatternItemDefinition(3, 0, 1, 3),
    ).map { if (vertical) it else GridPatternItemDefinition(it.left, it.top, it.width, it.height) }

@Composable
private fun Tile(index: Int) {
    val tile = Modifier.semantics { contentDescription = "Tile $index" }.drawBehind { drawRect(Color.Blue) }
    Layout(modifier = tile) { _, constraints ->
        layout(constraints.minWidth, constraints.minHeight) {}
    }
}
