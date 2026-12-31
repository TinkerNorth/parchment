// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeLeadingPaddingTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var expanded by mutableStateOf(false)
    private val state = ParchmentState().apply { prefetchConfig = ParchmentPrefetchConfig.Disabled }

    @Test
    fun listFillsNewlyUnclippedPaddingOnTheFirstMeasure() = checkWindow(Surface.LIST, Change.UNCLIP)

    @Test
    fun shelfFillsNewlyUnclippedPaddingOnTheFirstMeasure() = checkWindow(Surface.SHELF, Change.UNCLIP)

    @Test
    fun gridFillsNewlyUnclippedPaddingOnTheFirstMeasure() = checkWindow(Surface.GRID, Change.UNCLIP)

    @Test
    fun listFillsNewTopPaddingOnTheFirstMeasure() = checkWindow(Surface.LIST, Change.ADD_PADDING)

    @Test
    fun shelfFillsNewStartPaddingOnTheFirstMeasure() = checkWindow(Surface.SHELF, Change.ADD_PADDING)

    @Test
    fun gridFillsNewTopPaddingOnTheFirstMeasure() = checkWindow(Surface.GRID, Change.ADD_PADDING)

    @Test
    fun listMeasuresBothPrecedingRowsWhenOverscanGrows() = checkWindow(Surface.LIST, Change.OVERSCAN)

    @Test
    fun shelfMeasuresBothPrecedingRowsWhenOverscanGrows() = checkWindow(Surface.SHELF, Change.OVERSCAN)

    @Test
    fun listMovesOneViewportWhenOverscanGrowsDuringTheScroll() = checkOverscanScroll(Surface.LIST)

    @Test
    fun shelfMovesOneViewportWhenOverscanGrowsDuringTheScroll() = checkOverscanScroll(Surface.SHELF)

    private fun checkOverscanScroll(surface: Surface) {
        showRows(surface, Change.OVERSCAN, Modifier)
        compose.runOnIdle { runBlocking { state.scrollToItem(115) } }
        assertTile(surface, 115, 0)
        compose.runOnIdle {
            state.candidateOverscanPx = 240
            runBlocking { state.scroll { assertEquals(120f, scrollBy(120f), 0f) } }
            assertEquals(120, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
        }
        assertTile(surface, 120, 0)
        assertTile(surface, 124, 96)
        compose.runOnIdle { runBlocking { state.scroll { assertEquals(-1f, scrollBy(-1f), 0f) } } }
        assertTile(surface, 119, -23)
        assertTile(surface, 120, 1)
    }

    @Test
    fun listFillsLargerViewportAtEnd() = checkWindow(Surface.LIST, Change.GROW_VIEWPORT, 120)

    @Test
    fun shelfFillsLargerViewportAtEnd() = checkWindow(Surface.SHELF, Change.GROW_VIEWPORT, 120)

    @Test
    fun gridFillsLargerViewportAtEnd() = checkWindow(Surface.GRID, Change.GROW_VIEWPORT, 120)

    @Test
    fun listFillsLargerViewportOneRowFromEnd() = checkWindow(Surface.LIST, Change.GROW_VIEWPORT, 121)

    @Test
    fun shelfFillsLargerViewportOneRowFromEnd() = checkWindow(Surface.SHELF, Change.GROW_VIEWPORT, 121)

    @Test
    fun gridFillsLargerViewportOneRowFromEnd() = checkWindow(Surface.GRID, Change.GROW_VIEWPORT, 121)

    private fun showRows(
        surface: Surface,
        change: Change,
        frame: Modifier,
        rowCount: Int = 240,
    ) {
        val horizontal = surface == Surface.SHELF
        val tile = if (horizontal) Modifier.fillMaxHeight().width(24.dp) else Modifier.fillMaxWidth().height(24.dp)
        val rows: ParchmentPatternScope.() -> Unit = {
            items(rowCount * surface.lanes, key = { it.toLong() }) { Box(tile.testTag("tile-$it")) }
        }
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                val padded = change == Change.UNCLIP || (change == Change.ADD_PADDING && expanded)
                val clip = change == Change.UNCLIP && !expanded
                val inset = if (padded) 48.dp else 0.dp
                val pad = if (horizontal) PaddingValues(start = inset) else PaddingValues(top = inset)
                val size = if (change == Change.GROW_VIEWPORT && expanded) 168.dp else 120.dp + inset
                val width = if (horizontal) size else 120.dp
                val height = if (horizontal) 120.dp else size
                Box(Modifier.requiredSize(width, height).testTag("viewport")) {
                    val grid = ParchmentGridCells.Fixed(2)
                    when (surface) {
                        Surface.LIST -> LazyParchmentList(frame, state, pad, clipToPadding = clip, content = rows)
                        Surface.SHELF -> LazyParchmentShelf(frame, state, pad, clipToPadding = clip, content = rows)
                        Surface.GRID -> LazyParchmentGrid(grid, frame, state, pad, clipToPadding = clip, content = rows)
                    }
                }
            }
        }
    }

    private fun checkWindow(
        surface: Surface,
        change: Change,
        rowCount: Int = 240,
    ) {
        var capture = false
        var firstPass: ParchmentLayoutInfo? = null
        val frame =
            Modifier.layout { measurable, constraints ->
                val child = measurable.measure(constraints)
                // A later measure can fill the gap before the test reaches idle.
                if (capture && firstPass == null) firstPass = Snapshot.withoutReadObservation { state.layoutInfo }
                layout(child.width, child.height) { child.place(0, 0) }
            }
        showRows(surface, change, frame, rowCount)
        compose.runOnIdle { runBlocking { state.scrollToItem(115 * surface.lanes) } }
        assertTile(surface, 115, if (change == Change.UNCLIP) 48 else 0)
        compose.runOnIdle {
            capture = true
            if (change == Change.OVERSCAN) state.candidateOverscanPx = 48 else expanded = true
        }
        val firstRow = if (change == Change.GROW_VIEWPORT) rowCount - 7 else 113
        compose.runOnIdle {
            assertRows(surface, change, firstRow, checkNotNull(firstPass))
            assertRows(surface, change, firstRow, state.layoutInfo)
        }
        if (change != Change.OVERSCAN) assertTile(surface, firstRow, 0)
        assertTile(surface, 115, if (change == Change.OVERSCAN) 0 else 24 * (115 - firstRow))
    }

    private fun assertRows(
        surface: Surface,
        change: Change,
        firstRow: Int,
        layout: ParchmentLayoutInfo,
    ) {
        val extra = change == Change.OVERSCAN
        assertEquals(if (extra || change == Change.GROW_VIEWPORT) 0 else 48, layout.beforeContentPadding)
        val tiles = layout.visibleItemsInfo
        assertEquals(firstRow * surface.lanes, tiles.first().index)
        assertEquals((if (extra) 9 else 7) * surface.lanes, tiles.size)
        tiles.forEachIndexed { i, tile ->
            assertEquals(firstRow * surface.lanes + i, tile.index)
            val expected = 24 * (i / surface.lanes) - if (extra) 48 else 0
            assertEquals(expected, if (surface == Surface.SHELF) tile.offset.x else tile.offset.y)
        }
    }

    private fun assertTile(
        surface: Surface,
        row: Int,
        expected: Int,
    ) {
        val viewport = compose.onNodeWithTag("viewport").fetchSemanticsNode()
        repeat(surface.lanes) { lane ->
            val tag = "tile-${row * surface.lanes + lane}"
            val tile = compose.onNodeWithTag(tag, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val delta = tile.positionInRoot - viewport.positionInRoot
            assertEquals(tag, expected.toFloat(), if (surface == Surface.SHELF) delta.x else delta.y, 0f)
        }
    }

    private enum class Change { UNCLIP, ADD_PADDING, OVERSCAN, GROW_VIEWPORT }

    private enum class Surface(
        val lanes: Int = 1,
    ) {
        LIST,
        SHELF,
        GRID(2),
    }
}
