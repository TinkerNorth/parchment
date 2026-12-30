// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeScrollWindowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun scrollingAcrossAShortRowAndBackKeepsTheSameEdges() {
        val state = coldState()
        setWindow {
            LazyParchmentList(state = state, overscrollEffect = null) {
                items(100) { index -> RowTile(index, if (index == 3) 16 else 96) }
            }
        }
        compose.runOnIdle {
            assertEquals(300f, state.dispatchRawDelta(300f), 0f)
            // Check the synchronous result before another frame can heal the first placement.
            assertEquals(3, state.firstVisibleItemIndex)
            assertEquals(12, state.firstVisibleItemScrollOffset)
        }
        assertTileAt(3, -12)
        assertTileAt(4, 4)
        compose.runOnIdle { assertEquals(5f, state.dispatchRawDelta(5f), 0f) }
        assertTileAt(4, -1)
        compose.runOnIdle { assertEquals(-5f, state.dispatchRawDelta(-5f), 0f) }
        assertTileAt(3, -12)
        assertTileAt(4, 4)
    }

    @Test
    fun jumpingAcrossSpacingCountsThePreviousRowOnlyWhileAPixelIsVisible() {
        val state = coldState()
        lateinit var scope: CoroutineScope
        setWindow(height = 192) {
            scope = rememberCoroutineScope()
            LazyParchmentList(
                state = state,
                contentPadding = PaddingValues(vertical = 8.dp),
                spacing = 8.dp,
                overscrollEffect = null,
            ) {
                items(20) { index -> RowTile(index, if (index == 10) 137 else 96) }
            }
        }
        compose.runOnIdle { scope.launch { state.scrollToItem(11) } }
        assertTileAt(11, 8)
        compose.runOnIdle {
            assertEquals(11, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
            assertEquals(-1f, state.dispatchRawDelta(-1f), 0f)
            assertEquals(10, state.firstVisibleItemIndex)
            assertEquals(144, state.firstVisibleItemScrollOffset)
        }
        assertTileAt(10, -136)
        assertTileAt(11, 9)
        compose.runOnIdle {
            assertEquals(1f, state.dispatchRawDelta(1f), 0f)
            assertEquals(11, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
        }
        assertTileAt(11, 8)
    }

    @Test
    fun aReversedGridStopsAtItsMeasuredTailAndFillsBothLanes() {
        val state = coldState()
        setWindow {
            LazyParchmentGrid(
                columns = ParchmentGridCells.Fixed(2),
                state = state,
                reverseLayout = true,
                overscrollEffect = null,
            ) {
                items(14) { index -> RowTile(index, if (index < 6) 96 else 1) }
            }
        }
        compose.runOnIdle {
            assertEquals(228f, state.dispatchRawDelta(588f), 0f)
            assertEquals(228L, state.scrollOffsetPixels)
            assertFalse(state.canScrollForward)
        }
        assertTileAt(4, 4)
        assertTileAt(5, 4)
        assertTileAt(12, 0)
        assertTileAt(13, 0)
    }

    @Test
    fun fractionalStepsAcrossColdPredecessorsStopAtTheRtlShelfStart() {
        val state = coldState(first = 12)
        setWindow(width = 64, height = 96) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                LazyParchmentShelf(state = state, overscrollEffect = null) {
                    items(30) { index ->
                        val width = if (index < 12) 1 else 96
                        val size = Modifier.fillMaxHeight().width(width.dp)
                        Box(size.background(Color.Blue).testTag("tile-$index"))
                    }
                }
            }
        }
        repeat(9) {
            compose.runOnIdle { assertEquals(-1.25f, state.dispatchRawDelta(-1.25f), 0f) }
        }
        compose.runOnIdle {
            assertEquals(-0.75f, state.dispatchRawDelta(-1.25f), 0f)
            assertFalse(state.canScrollBackward)
        }
        assertTileAt(0, 63, horizontal = true)
        assertTileAt(12, -44, horizontal = true)
    }

    @Test
    fun pinningAPreviouslyUnseenHeaderDoesNotMoveTheReadingRow() {
        val state = coldState()
        setWindow {
            LazyParchmentList(state = state, overscrollEffect = null) {
                items(3) { index -> RowTile(index, 96) }
                stickyHeader { RowTile(3, 16) }
                items(8) { index -> RowTile(index + 4, 96) }
            }
        }
        compose.runOnIdle { assertEquals(394f, state.dispatchRawDelta(394f), 0f) }
        assertTileAt(3, 0)
        assertTileAt(4, -10)
        compose.runOnIdle { assertEquals(1f, state.dispatchRawDelta(1f), 0f) }
        assertTileAt(3, 0)
        assertTileAt(4, -11)
    }

    @Test
    fun animatedScrollLandsSevenPixelsInsideATallRow() {
        val state = coldState()
        lateinit var scope: CoroutineScope
        setWindow(height = 384) {
            scope = rememberCoroutineScope()
            LazyParchmentList(state = state, overscrollEffect = null) {
                items(100) { index -> RowTile(index, if (index in 3..52) 480 else 96) }
            }
        }
        compose.mainClock.autoAdvance = false
        val job =
            compose.runOnIdle {
                scope.launch(SharedSwitchableMotionScale()) { state.animateScrollToItem(42, scrollOffset = 7) }
            }
        compose.mainClock.advanceTimeUntil(timeoutMillis = 10_000) { job.isCompleted }
        assertFalse(job.isCancelled)
        compose.mainClock.autoAdvance = true
        assertTileAt(42, -7)
        compose.runOnIdle {
            assertEquals(42, state.firstVisibleItemIndex)
            assertEquals(7, state.firstVisibleItemScrollOffset)
            assertFalse(state.isScrollInProgress)
        }
    }

    private fun coldState(first: Int = 0): ParchmentState =
        ParchmentState(first).apply { prefetchConfig = ParchmentPrefetchConfig.Disabled }

    private fun setWindow(
        width: Int = 192,
        height: Int = 64,
        content: @Composable () -> Unit,
    ) {
        compose.setContent {
            // Keep the physical sizes identical across device densities and font scales.
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.requiredSize(width.dp, height.dp).testTag("window")) { content() }
            }
        }
    }

    private fun assertTileAt(
        index: Int,
        expected: Int,
        horizontal: Boolean = false,
    ) {
        val window = compose.onNodeWithTag("window").fetchSemanticsNode()
        val tile = compose.onNodeWithTag("tile-$index", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val offset = tile.positionInRoot - window.positionInRoot
        assertEquals("tile $index", expected.toFloat(), if (horizontal) offset.x else offset.y, 0f)
    }
}

@Composable
private fun RowTile(
    index: Int,
    height: Int,
) {
    val color = if (index % 2 == 0) Color.Blue else Color.Red
    val size = Modifier.fillMaxWidth().height(height.dp)
    Box(size.background(color).testTag("tile-$index"))
}
