// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeTailGeometryTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val state = ParchmentState().apply { prefetchConfig = ParchmentPrefetchConfig.Disabled }
    private val viewport = IntSize(1_080, 2_400)
    private val measured = mutableListOf<Int>()
    private val passes = mutableListOf<List<ParchmentItemInfo>>()
    private val tiles = mutableMapOf<Int, LayoutCoordinates>()
    private lateinit var panel: LayoutCoordinates
    private var paused by mutableStateOf(false)

    @Test
    fun jumpingToTheThirdLaneNearTheEndMeasuresOnlyTheEightVisibleRows() {
        showRows(columns = 3)
        checkJump(9_950, grid(9_948..9_971, 0))
    }

    @Test
    fun aListJumpWithEighteenRowsLeftLandsAtTheTopOnBothAttempts() {
        showRows(columns = 1)
        checkJump(9_982, rows(9_982..9_989, 0))
    }

    @Test
    fun theIncompleteFinalGridRowFillsFromSevenMeasuredPredecessors() {
        showRows(columns = 3)
        checkJump(9_999, grid(9_978..9_999, -99))
        compose.runOnIdle { assertFalse(state.canScrollForward) }
    }

    @Test
    fun aNegativeGridOffsetExposesTenPixelsAboveTheGap() {
        showRows(columns = 3)
        checkJump(9_950, grid(9_945..9_971, -284), offset = -31)
    }

    @Test
    fun aPositiveListOffsetLandsInsideTheRequestedRow() {
        showRows(columns = 1)
        checkJump(9_982, rows(9_982..9_989, -31), offset = 31)
    }

    @Test
    fun theListKeepsQuarterPixelsThroughSinglePixelReversals() {
        showRows(columns = 1)
        checkReversals(9_982) { rows(9_982..9_989, it) }
    }

    @Test
    fun theGridKeepsQuarterPixelsThroughSinglePixelReversals() {
        showRows(columns = 3)
        checkReversals(9_950) { grid(9_948..9_971, it) }
    }

    private fun checkReversals(
        target: Int,
        window: (Int) -> List<ParchmentItemInfo>,
    ) {
        compose.runOnIdle { runBlocking { state.scrollToItem(target, 31) } }
        checkNextFrame(window(-31))
        for (sign in listOf(1, -1)) {
            move(sign * 0.25f, window(-31))
            move(sign * 1f, window(-31 - sign))
            move(sign * 0.375f, window(-31 - 2 * sign))
            move(-sign * 0.375f, window(-31 - sign))
            move(-sign * 1f, window(-31))
            move(-sign * 0.25f, window(-31))
        }
    }

    private fun move(
        delta: Float,
        expected: List<ParchmentItemInfo>,
    ) {
        compose.runOnIdle {
            passes.clear()
            assertEquals(delta, state.dispatchRawDelta(delta), 0f)
            assertWindow(expected)
            if (delta == 0.25f || delta == -0.25f) assertTrue(passes.isEmpty())
        }
        checkNextFrame(expected)
    }

    @Test
    fun resumingOnTheFirstDragKeepsTheJumpAndTheQuarterPixel() {
        showRows(columns = 3)
        val afterDrag = grid(9_945..9_971, -268)
        compose.runOnIdle {
            paused = true
            runBlocking { state.scrollToItem(9_950) }
            assertEquals(4_998, state.firstVisibleItemIndex)
            assertTrue(passes.isEmpty())
            paused = false
            assertEquals(-47.25f, state.dispatchRawDelta(-47.25f), 0f)
            assertEquals(listOf(grid(9_948..9_971, 0), afterDrag), passes)
            assertWindow(afterDrag)
        }
        checkNextFrame(afterDrag)
        val afterFraction = grid(9_945..9_971, -267)
        compose.runOnIdle {
            // Three eighths rounds to a pixel only if the previous quarter survived.
            assertEquals(-0.375f, state.dispatchRawDelta(-0.375f), 0f)
            assertWindow(afterFraction)
        }
        checkNextFrame(afterFraction)
    }

    private fun checkJump(
        target: Int,
        expected: List<ParchmentItemInfo>,
        offset: Int = 0,
    ) {
        repeat(2) { attempt ->
            compose.runOnIdle {
                measured.clear()
                passes.clear()
                runBlocking { state.scrollToItem(target, offset) }
                assertWindow(expected)
                if (attempt == 0) {
                    assertEquals(listOf(expected), passes)
                    assertEquals(expected.map { it.index }, measured.sorted())
                }
            }
            checkNextFrame(expected)
        }
    }

    private fun checkNextFrame(expected: List<ParchmentItemInfo>) {
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle {
            assertWindow(expected)
            assertEquals(viewport, panel.size)
            for (item in expected) {
                val tile = tiles.getValue(item.index)
                val placed = panel.localPositionOf(tile, Offset.Zero).round()
                assertEquals("tile ${item.index}", item.offset, placed)
                assertEquals("tile ${item.index}", item.size, tile.size)
            }
        }
    }

    private fun assertWindow(expected: List<ParchmentItemInfo>) {
        assertEquals(viewport, state.layoutInfo.viewportSize)
        assertEquals(10_000, state.layoutInfo.totalItemsCount)
        assertEquals(expected.first().index, state.firstVisibleItemIndex)
        assertEquals(-expected.first().offset.y, state.firstVisibleItemScrollOffset)
        assertEquals(expected, state.layoutInfo.visibleItemsInfo)
    }

    private fun showRows(columns: Int) {
        val density = Density(420f / 160f)
        val bounds = with(density) { Modifier.requiredSize(viewport.width.toDp(), viewport.height.toDp()) }
        val host =
            Modifier.layout { measurable, constraints ->
                if (paused) return@layout layout(0, 0) {}
                val child = measurable.measure(constraints)
                Snapshot.withoutReadObservation { passes.add(state.layoutInfo.visibleItemsInfo) }
                layout(child.width, child.height) { child.place(0, 0) }
            }
        val content: ParchmentPatternScope.() -> Unit = {
            items(10_000, key = { it.toLong() }) { Tile(it) }
        }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides density, LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(bounds.onGloballyPositioned { panel = it }) {
                    if (columns == 1) {
                        LazyParchmentList(host, state, spacing = 8.dp, overscrollEffect = null, content = content)
                    } else {
                        LazyParchmentGrid(
                            ParchmentGridCells.Fixed(columns),
                            host,
                            state,
                            verticalSpacing = 8.dp,
                            horizontalSpacing = 8.dp,
                            overscrollEffect = null,
                            content = content,
                        )
                    }
                }
            }
        }
        compose.runOnIdle { runBlocking { state.scrollToItem(5_000) } }
        compose.runOnIdle {
            assertEquals(5_000 / columns * columns, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
            passes.clear()
        }
        compose.mainClock.autoAdvance = false
    }

    @Composable
    private fun Tile(index: Int) {
        val color = if (index % 2 == 0) Color.Blue else Color.Red
        val size = Modifier.fillMaxWidth().height(112.dp)
        val tile =
            size.layout { measurable, constraints ->
                measured.add(index)
                val child = measurable.measure(constraints)
                layout(child.width, child.height) { child.place(0, 0) }
            }
        Box(tile.background(color).onGloballyPositioned { tiles[index] = it })
    }

    private fun grid(
        indices: IntRange,
        start: Int,
    ): List<ParchmentItemInfo> =
        indices.map { index ->
            val column = index % 3
            val row = (index - indices.first) / 3
            val position = IntOffset(column * 367, start + row * 315)
            ParchmentItemInfo(index, index.toLong(), position, IntSize(346, 294))
        }

    private fun rows(
        indices: IntRange,
        start: Int,
    ): List<ParchmentItemInfo> =
        indices.map { index ->
            val position = IntOffset(0, start + (index - indices.first) * 315)
            ParchmentItemInfo(index, index.toLong(), position, IntSize(1_080, 294))
        }
}
