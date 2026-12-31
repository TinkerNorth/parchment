// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeCrossAxisScrollTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val breadth = mutableIntStateOf(120)
    private val state = ParchmentState().apply { prefetchConfig = ParchmentPrefetchConfig.Disabled }

    @Test
    fun listScrollsForwardWhileWidening() = checkScroll(Surface.LIST, 1)

    @Test
    fun shelfScrollsForwardWhileGrowingTaller() = checkScroll(Surface.SHELF, 1)

    @Test
    fun gridScrollsForwardWhileWidening() = checkScroll(Surface.GRID, 1)

    @Test
    fun listScrollsBackwardWhileWidening() = checkScroll(Surface.LIST, -1)

    @Test
    fun shelfScrollsBackwardWhileGrowingTaller() = checkScroll(Surface.SHELF, -1)

    @Test
    fun gridScrollsBackwardWhileWidening() = checkScroll(Surface.GRID, -1)

    @Test
    fun listKeepsTheScrollWhenItsParentWidens() = checkScroll(Surface.LIST, 1, resizeParent = true)

    @Test
    fun shelfKeepsTheScrollWhenItsParentGrowsTaller() = checkScroll(Surface.SHELF, 1, resizeParent = true)

    @Test
    fun gridKeepsTheScrollWhenItsParentWidens() = checkScroll(Surface.GRID, 1, resizeParent = true)

    @Test
    fun listScrollsBackwardWhenItsParentWidens() = checkScroll(Surface.LIST, -1, resizeParent = true)

    @Test
    fun shelfScrollsBackwardWhenItsParentGrowsTaller() = checkScroll(Surface.SHELF, -1, resizeParent = true)

    @Test
    fun gridScrollsBackwardWhenItsParentWidens() = checkScroll(Surface.GRID, -1, resizeParent = true)

    @Test
    fun wideningTheListUntilItsTailFitsRejectsTheForwardPixel() = checkShortTail(Surface.LIST)

    @Test
    fun growingTheShelfUntilItsTailFitsRejectsTheForwardPixel() = checkShortTail(Surface.SHELF)

    @Test
    fun wideningTheGridUntilItsTailFitsRejectsTheForwardPixel() = checkShortTail(Surface.GRID)

    private fun checkShortTail(surface: Surface) {
        showRows(surface, resizeParent = false, shrinkRows = true)
        compose.runOnIdle { runBlocking { state.scrollToItem(115 * surface.lanes) } }
        assertRow(surface, 115, 0)
        assertRow(surface, 119, 96)
        compose.runOnIdle {
            assertTrue(state.canScrollForward)
            breadth.intValue = 168
            assertEquals(0f, state.dispatchRawDelta(1f), 0f)
            assertFalse(state.canScrollForward)
            assertEquals(112 * surface.lanes, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
        }
        assertRow(surface, 112, 0)
        assertRow(surface, 121, 108)
        compose.runOnIdle {
            assertEquals(0f, state.dispatchRawDelta(0.25f), 0f)
            scroll(-1)
        }
        assertRow(surface, 111, -11)
        assertRow(surface, 121, 109)
    }

    private fun checkScroll(
        surface: Surface,
        delta: Int,
        resizeParent: Boolean = false,
    ) {
        showRows(surface, resizeParent)
        compose.runOnIdle { runBlocking { state.scrollToItem(115 * surface.lanes) } }
        assertRow(surface, 115, 0)
        compose.runOnIdle {
            assertEquals(IntSize(120, 120), state.layoutInfo.viewportSize)
            breadth.intValue = 168
            scroll(delta)
            assertAnchor(surface, delta)
        }
        assertRow(surface, 115, -delta)
        assertRow(surface, 119, 96 - delta)
        compose.runOnIdle {
            val expected = if (surface == Surface.SHELF) IntSize(120, 168) else IntSize(168, 120)
            assertEquals(expected, state.layoutInfo.viewportSize)
            assertAnchor(surface, delta)
            scroll(-delta)
        }
        assertRow(surface, 115, 0)
    }

    private fun scroll(delta: Int) {
        runBlocking { state.scroll { assertEquals(delta.toFloat(), scrollBy(delta.toFloat()), 0f) } }
    }

    private fun assertAnchor(
        surface: Surface,
        delta: Int,
    ) {
        assertEquals((if (delta > 0) 115 else 114) * surface.lanes, state.firstVisibleItemIndex)
        assertEquals(if (delta > 0) 1 else 23, state.firstVisibleItemScrollOffset)
    }

    private fun showRows(
        surface: Surface,
        resizeParent: Boolean,
        shrinkRows: Boolean = false,
    ) {
        val horizontal = surface == Surface.SHELF
        val count = if (shrinkRows) 122 else 240
        val tile =
            when {
                shrinkRows -> Modifier.shrinkingTile(surface)
                horizontal -> Modifier.fillMaxHeight().width(24.dp)
                else -> Modifier.fillMaxWidth().height(24.dp)
            }
        val rows: ParchmentPatternScope.() -> Unit = {
            items(count * surface.lanes, key = { it.toLong() }) { Box(tile.testTag("tile-$it")) }
        }
        // Only a modifier on the scrolling layout reads the new breadth during the scroll's forced measure.
        val resize =
            Modifier.layout { measurable, _ ->
                val cross = breadth.intValue
                val bounds = if (horizontal) Constraints.fixed(120, cross) else Constraints.fixed(cross, 120)
                val child = measurable.measure(bounds)
                layout(child.width, child.height) { child.place(0, 0) }
            }
        val frame = if (resizeParent) Modifier else resize
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.requiredSize(168.dp).testTag("viewport")) {
                    Box(if (resizeParent) resize else Modifier) {
                        when (surface) {
                            Surface.LIST -> LazyParchmentList(frame, state, content = rows)
                            Surface.SHELF -> LazyParchmentShelf(frame, state, content = rows)
                            Surface.GRID -> LazyParchmentGrid(ParchmentGridCells.Fixed(2), frame, state, content = rows)
                        }
                    }
                }
            }
        }
    }

    private fun Modifier.shrinkingTile(surface: Surface): Modifier =
        layout { measurable, constraints ->
            val shelf = surface == Surface.SHELF
            val cross = if (shelf) constraints.maxHeight else constraints.maxWidth
            val extent = if (cross * surface.lanes == 168) 12 else 24
            val bounds = if (shelf) Constraints.fixed(extent, cross) else Constraints.fixed(cross, extent)
            val child = measurable.measure(bounds)
            layout(child.width, child.height) { child.place(0, 0) }
        }

    private fun assertRow(
        surface: Surface,
        row: Int,
        expected: Int,
    ) {
        val viewport = compose.onNodeWithTag("viewport").fetchSemanticsNode()
        repeat(surface.lanes) { lane ->
            val tag = "tile-${row * surface.lanes + lane}"
            val tile = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            val delta = tile.positionInRoot - viewport.positionInRoot
            assertEquals(tag, expected.toFloat(), if (surface == Surface.SHELF) delta.x else delta.y, 0f)
        }
    }

    private enum class Surface(
        val lanes: Int = 1,
    ) {
        LIST,
        SHELF,
        GRID(2),
    }
}
