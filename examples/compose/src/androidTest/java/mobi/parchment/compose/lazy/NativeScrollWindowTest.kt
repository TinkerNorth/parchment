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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RemeasurementModifier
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
import kotlinx.coroutines.runBlocking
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
    fun aJumpAcrossTwoViewportsOfOnePixelRowsKeepsTheNextDrag() {
        val state = coldState()
        val estimates = ParchmentItemExtentProvider { _, _ -> 1 }
        setWindow(height = 120) {
            LazyParchmentList(state = state, extentProvider = estimates, overscrollEffect = null) {
                items(1_500) { index -> RowTile(index, 1) }
            }
        }
        compose.runOnIdle {
            runBlocking { state.scrollToItem(300, scrollOffset = 240) }
            assertEquals(540, state.firstVisibleItemIndex)
        }
        assertTileAt(540, 0)
        assertTileAt(659, 119)
        compose.runOnIdle {
            assertEquals(5.25f, state.dispatchRawDelta(5.25f), 0f)
            assertEquals(0.75f, state.dispatchRawDelta(0.75f), 0f)
            assertEquals(546, state.firstVisibleItemIndex)
        }
        assertTileAt(546, 0)
        assertTileAt(665, 119)
    }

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
    fun theFirstGridJumpUsesMeasuredRowsEvenWhenTheTailLooksTooShort() {
        val state = coldState()
        setWindow(height = 256) {
            LazyParchmentGrid(
                columns = ParchmentGridCells.Fixed(2),
                verticalSpacing = 8.dp,
                state = state,
                overscrollEffect = null,
            ) {
                items(10_001) { index -> RowTile(index, 144) }
            }
        }
        // The last two rows need 296 px. Their estimates fit inside the viewport.
        repeat(2) {
            compose.runOnIdle {
                runBlocking { state.scrollToItem(9_999, scrollOffset = 7) }
                val visible = state.layoutInfo.visibleItemsInfo
                assertEquals(listOf(9_998, 9_999, 10_000), visible.map { it.index })
                assertEquals(listOf(-7, -7, 145), visible.map { it.offset.y })
                assertEquals(9_998, state.firstVisibleItemIndex)
                assertEquals(7, state.firstVisibleItemScrollOffset)
            }
            assertTileAt(9_999, -7)
            assertTileAt(10_000, 145)
        }
        compose.runOnIdle {
            runBlocking { state.scrollToItem(10_000, scrollOffset = Int.MAX_VALUE) }
            assertFalse(state.canScrollForward)
        }
        assertTileAt(10_000, 112)
    }

    @Test
    fun jumpingToAShortGridTailFillsTheSpaceAboveItImmediately() {
        val state = coldState()
        setWindow(height = 256) {
            LazyParchmentGrid(
                columns = ParchmentGridCells.Fixed(2),
                verticalSpacing = 8.dp,
                state = state,
                overscrollEffect = null,
            ) {
                items(10_001) { index -> RowTile(index, 48) }
            }
        }
        compose.runOnIdle {
            runBlocking { state.scrollToItem(9_997) }
            val visible = state.layoutInfo.visibleItemsInfo
            assertEquals((9_992..10_000).toList(), visible.map { it.index })
            assertEquals(-16, visible.first().offset.y)
            assertEquals(208, visible.last().offset.y)
            assertFalse(state.canScrollForward)
        }
        assertTileAt(9_992, -16)
        assertTileAt(9_997, 96)
        assertTileAt(10_000, 208)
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
    fun movingOnePixelAcrossGridSpacingSelectsTheTallerTile() {
        val state = coldState()
        setWindow(height = 192) {
            LazyParchmentGrid(
                columns = ParchmentGridCells.Fixed(2),
                state = state,
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalSpacing = 8.dp,
                overscrollEffect = null,
            ) {
                items(40) { index -> RowTile(index, if (index == 1) 137 else 96) }
            }
        }
        compose.runOnIdle {
            assertEquals(145f, state.dispatchRawDelta(145f), 0f)
            assertEquals(2, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
        }
        assertTileAt(2, 8)
        compose.runOnIdle {
            assertEquals(-1f, state.dispatchRawDelta(-1f), 0f)
            assertEquals(1, state.firstVisibleItemIndex)
            assertEquals(144, state.firstVisibleItemScrollOffset)
        }
        assertTileAt(1, -136)
        assertTileAt(2, 9)
        compose.runOnIdle {
            assertEquals(1f, state.dispatchRawDelta(1f), 0f)
            assertEquals(2, state.firstVisibleItemIndex)
        }
        assertTileAt(2, 8)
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
    fun signedListJumpMeasuresTheRequestedRowBeforeClamping() {
        val state = coldState()
        setWindow(height = 256) {
            LazyParchmentList(state = state, spacing = 8.dp, overscrollEffect = null) {
                items(10_000) { index -> RowTile(index, 144) }
            }
        }
        repeat(2) {
            compose.runOnIdle {
                runBlocking { state.scrollToItem(9_998, scrollOffset = 7) }
                val visible = state.layoutInfo.visibleItemsInfo
                assertEquals(listOf(9_998, 9_999), visible.map { it.index })
                assertEquals(listOf(-7, 145), visible.map { it.offset.y })
                assertEquals(9_998, state.firstVisibleItemIndex)
                assertEquals(7, state.firstVisibleItemScrollOffset)
            }
            assertTileAt(9_998, -7)
            assertTileAt(9_999, 145)
        }
    }

    @Test
    fun followingABatchOfShortRowsFillsTheWindowAboveTheNewTail() {
        lateinit var host: Remeasurement
        val capture =
            object : RemeasurementModifier {
                override fun onRemeasurementAvailable(remeasurement: Remeasurement) {
                    host = remeasurement
                }
            }
        appendShortRows(capture) { state ->
            // Inspect the first placement without injecting any scroll input.
            host.forceRemeasure()
            assertTail(state, 32)
        }
        assertTileAt(1_500, -32)
        assertTileAt(1_505, 208)
    }

    @Test
    fun aDragInTheAppendCallbackStartsAtTheNewTail() {
        val state =
            appendShortRows(Modifier) {
                assertEquals(-1f, it.dispatchRawDelta(-1f), 0f)
                assertTail(it, 31)
            }
        assertTileAt(1_500, -31)
        assertTileAt(1_505, 209)
        compose.runOnIdle {
            assertEquals(1f, state.dispatchRawDelta(1f), 0f)
            assertTail(state, 32)
        }
        assertTileAt(1_500, -32)
        assertTileAt(1_505, 208)
    }

    private fun appendShortRows(
        modifier: Modifier,
        afterAppend: (ParchmentState) -> Unit,
    ): ParchmentState {
        val count = mutableIntStateOf(1_500)
        val state = coldState(first = 1_499)
        setWindow(height = 256) {
            LazyParchmentList(modifier, state, followTailThreshold = 48.dp, overscrollEffect = null) {
                items(count.intValue, key = { it.toLong() }) { index -> RowTile(index, 48) }
            }
        }
        assertTileAt(1_499, 208)
        compose.runOnIdle {
            count.intValue += 6
            afterAppend(state)
        }
        return state
    }

    private fun assertTail(
        state: ParchmentState,
        offset: Int,
    ) {
        val visible = state.layoutInfo.visibleItemsInfo
        assertEquals((1_500..1_505).toList(), visible.map { it.index })
        assertEquals(List(6) { it * 48 - offset }, visible.map { it.offset.y })
        assertEquals(1_500, state.firstVisibleItemIndex)
        assertEquals(offset, state.firstVisibleItemScrollOffset)
        assertEquals(offset < 32, state.canScrollForward)
    }

    @Test
    fun shortListTailShowsEveryPredecessorOnTheFirstJump() {
        val state = coldState()
        setWindow(height = 256) {
            LazyParchmentList(state = state, spacing = 8.dp, overscrollEffect = null) {
                items(10_000) { index -> RowTile(index, 48) }
            }
        }
        compose.runOnIdle {
            runBlocking { state.scrollToItem(9_997) }
            val visible = state.layoutInfo.visibleItemsInfo
            assertEquals((9_995..9_999).toList(), visible.map { it.index })
            assertEquals(listOf(-16, 40, 96, 152, 208), visible.map { it.offset.y })
            assertFalse(state.canScrollForward)
        }
        assertTileAt(9_995, -16)
        assertTileAt(9_997, 96)
        assertTileAt(9_999, 208)
    }

    @Test
    fun aBackwardOffsetAcrossOverestimatedRowsNeverPassesTheRequestedItem() {
        val state = coldState()
        val estimates = ParchmentItemExtentProvider { _, _ -> 1024 }
        setWindow(height = 120) {
            LazyParchmentList(state = state, extentProvider = estimates, overscrollEffect = null) {
                items(500) { index -> RowTile(index, 24) }
            }
        }
        repeat(2) {
            compose.runOnIdle {
                runBlocking { state.scrollToItem(100, scrollOffset = -300) }
                assertEquals(87, state.firstVisibleItemIndex)
                assertEquals(12, state.firstVisibleItemScrollOffset)
            }
            assertTileAt(87, -12)
            assertTileAt(92, 108)
        }
    }

    @Test
    fun aColdBackwardGridJumpStopsAtTheStartAfterItsFirstRowsShrink() {
        val state = ParchmentState(10, -460).apply { prefetchConfig = ParchmentPrefetchConfig.Disabled }
        val heights = listOf(16, 16, 16, 180, 180)
        setWindow(height = 200) {
            LazyParchmentGrid(
                columns = ParchmentGridCells.Fixed(2),
                state = state,
                overscrollEffect = null,
            ) {
                items(60) { index -> RowTile(index, heights.getOrNull(index / 2) ?: 50) }
            }
        }
        compose.runOnIdle {
            assertEquals(0, state.firstVisibleItemIndex)
            assertFalse(state.canScrollBackward)
        }
        assertTileAt(0, 0)
        assertTileAt(6, 48)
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
