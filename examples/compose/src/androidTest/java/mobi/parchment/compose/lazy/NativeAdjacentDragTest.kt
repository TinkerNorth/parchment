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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RemeasurementModifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeAdjacentDragTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val state = ParchmentState().apply { prefetchConfig = ParchmentPrefetchConfig.Disabled }
    private lateinit var host: Remeasurement
    private val capture =
        object : RemeasurementModifier {
            override fun onRemeasurementAvailable(remeasurement: Remeasurement) {
                host = remeasurement
            }
        }

    @Test
    fun listKeepsTheLeadingGapWhenDraggingBackOneViewport() = checkList(-120f, 3)

    @Test
    fun listKeepsTheGapOnePixelBeforeTheAdjacentWindow() = checkList(-119f, 2)

    @Test
    fun listKeepsTheGapOnePixelPastTheAdjacentWindow() = checkList(-121f, 4)

    private fun checkList(
        drag: Float,
        edge: Int,
    ) {
        checkDrag(Surface.LIST, offset = -3, drag = drag, edge = edge) {
            LazyParchmentList(capture, state, spacing = 6.dp, overscrollEffect = null) {
                items(500, key = { it.toLong() }) { Box(Modifier.fillMaxWidth().height(24.dp).testTag("tile-$it")) }
            }
        }
    }

    @Test
    fun shelfFillsTheWindowWhenDraggingBackOnePixelLessThanItsWidth() = checkShelf(Surface.SHELF, -119f, 2)

    @Test
    fun rtlShelfKeepsTheGapOnePixelBeforeTheAdjacentWindow() = checkShelf(Surface.RTL_SHELF, -119f, 2)

    @Test
    fun rtlShelfKeepsTheGapAtTheAdjacentWindow() = checkShelf(Surface.RTL_SHELF, -120f, 3)

    @Test
    fun rtlShelfKeepsTheGapOnePixelPastTheAdjacentWindow() = checkShelf(Surface.RTL_SHELF, -121f, 4)

    private fun checkShelf(
        surface: Surface,
        drag: Float,
        edge: Int,
    ) {
        checkDrag(surface, offset = -3, drag = drag, edge = edge) {
            LazyParchmentShelf(capture, state, spacing = 6.dp, overscrollEffect = null) {
                items(500, key = { it.toLong() }) { Box(Modifier.fillMaxHeight().width(24.dp).testTag("tile-$it")) }
            }
        }
    }

    @Test
    fun gridKeepsBothLanesWhenDraggingBackOnePixelMoreThanItsHeight() = checkGrid(-121f, -7)

    @Test
    fun gridKeepsBothLanesAtTheAdjacentWindow() = checkGrid(-120f, -8)

    @Test
    fun gridKeepsBothLanesOnePixelBeforeTheAdjacentWindow() = checkGrid(-119f, -9)

    private fun checkGrid(
        drag: Float,
        edge: Int,
    ) {
        checkDrag(Surface.GRID, offset = 8, drag = drag, edge = edge) {
            val columns = ParchmentGridCells.Fixed(2)
            LazyParchmentGrid(columns, capture, state, verticalSpacing = 6.dp, overscrollEffect = null) {
                items(1_000, key = { it.toLong() }) { Box(Modifier.fillMaxWidth().height(24.dp).testTag("tile-$it")) }
            }
        }
    }

    private fun checkDrag(
        surface: Surface,
        offset: Int,
        drag: Float,
        edge: Int,
        content: @Composable () -> Unit,
    ) {
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides surface.direction,
            ) {
                Box(Modifier.requiredSize(120.dp).testTag("viewport")) { content() }
            }
        }
        compose.runOnIdle { runBlocking { state.scrollToItem(200 * surface.lanes, offset) } }
        assertRow(surface, 200, -offset)
        compose.runOnIdle {
            assertEquals(drag, state.dispatchRawDelta(drag), 0f)
            assertWindow(surface, edge)
        }
        compose.runOnIdle {
            host.forceRemeasure()
            assertWindow(surface, edge)
        }
        assertEdges(surface, edge)
        compose.runOnIdle {
            assertEquals(1f, state.dispatchRawDelta(1f), 0f)
            assertWindow(surface, edge - 1)
        }
        assertEdges(surface, edge - 1)
    }

    private fun assertWindow(
        surface: Surface,
        edge: Int,
    ) {
        val first = 196 * surface.lanes
        assertEquals(first, state.firstVisibleItemIndex)
        assertEquals(maxOf(0, -edge), state.firstVisibleItemScrollOffset)
        // A preceding tile can still be measured when only its trailing spacing is visible.
        val tiles =
            state.layoutInfo.visibleItemsInfo.filter {
                val start = surface.start(it.offset)
                start + 24 > 0 && start < 120
            }
        val rows = if (edge < 0) 5 else 4
        assertEquals(rows * surface.lanes, tiles.size)
        tiles.forEachIndexed { i, item ->
            assertEquals(first + i, item.index)
            assertEquals(edge + 30 * (i / surface.lanes), surface.start(item.offset))
        }
    }

    private fun assertEdges(
        surface: Surface,
        edge: Int,
    ) {
        assertRow(surface, 196, edge)
        assertRow(surface, 199, edge + 90)
        if (edge < 0) assertRow(surface, 200, edge + 120)
    }

    private fun assertRow(
        surface: Surface,
        row: Int,
        position: Int,
    ) {
        val viewport = compose.onNodeWithTag("viewport").fetchSemanticsNode()
        repeat(surface.lanes) { lane ->
            val tag = "tile-${row * surface.lanes + lane}"
            val tile = compose.onNodeWithTag(tag, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val expected =
                when (surface) {
                    Surface.SHELF -> IntOffset(position, 0)
                    Surface.RTL_SHELF -> IntOffset(96 - position, 0)
                    else -> IntOffset(60 * lane, position)
                }
            assertEquals(tag, expected, (tile.positionInRoot - viewport.positionInRoot).round())
        }
    }

    private enum class Surface(
        val lanes: Int = 1,
        val direction: LayoutDirection = LayoutDirection.Ltr,
    ) {
        LIST,
        SHELF,
        RTL_SHELF(direction = LayoutDirection.Rtl),
        GRID(2),
        ;

        fun start(position: IntOffset): Int =
            when (this) {
                SHELF -> position.x
                RTL_SHELF -> 96 - position.x
                else -> position.y
            }
    }
}
