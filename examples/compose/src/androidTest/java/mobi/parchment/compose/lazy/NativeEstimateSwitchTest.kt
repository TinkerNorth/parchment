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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeEstimateSwitchTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val state = ParchmentState().apply { prefetchConfig = ParchmentPrefetchConfig.Disabled }
    private lateinit var host: Remeasurement
    private var missingPrefix = false

    @Test
    fun listKeepsTheReadingRowWhenEstimatesGrow() = checkSwitch(horizontal = false, prefix = 30, fallback = 115)

    @Test
    fun listKeepsTheReadingRowWhenEstimatesShrink() = checkSwitch(horizontal = false, prefix = 115, fallback = 30)

    @Test
    fun shelfKeepsTheReadingRowWhenEstimatesGrow() = checkSwitch(horizontal = true, prefix = 30, fallback = 115)

    @Test
    fun shelfKeepsTheReadingRowWhenEstimatesShrink() = checkSwitch(horizontal = true, prefix = 115, fallback = 30)

    @Test
    fun reversingTheFirstDragAfterLargePrefixEstimatesShrinkRestoresTheList() {
        checkLongReversal(horizontal = false, prefix = 96, fallback = 32)
    }

    @Test
    fun reversingTheFirstDragAfterLargePrefixEstimatesGrowRestoresTheList() {
        checkLongReversal(horizontal = false, prefix = 32, fallback = 96)
    }

    @Test
    fun reversingTheFirstDragAfterLargePrefixEstimatesShrinkRestoresTheShelf() {
        checkLongReversal(horizontal = true, prefix = 96, fallback = 32)
    }

    @Test
    fun reversingTheFirstDragAfterLargePrefixEstimatesGrowRestoresTheShelf() {
        checkLongReversal(horizontal = true, prefix = 32, fallback = 96)
    }

    private fun checkLongReversal(
        horizontal: Boolean,
        prefix: Int,
        fallback: Int,
    ) {
        showRows(20_000, 8_000, prefix, fallback, horizontal)
        dragAndCheck(1.25f, 8_000, offset = 1, horizontal = horizontal)
        compose.runOnIdle {
            assertEquals(-1.25f, state.dispatchRawDelta(-1.25f), 0f)
            assertWindow(8_000, 0, horizontal)
            // A lost quarter pixel leaves a negative remainder and moves the leading edge here.
            assertEquals(-0.375f, state.dispatchRawDelta(-0.375f), 0f)
            assertWindow(8_000, 0, horizontal)
        }
        assertTile(8_000, 0, horizontal)
        assertTile(8_004, 96, horizontal)
    }

    // Only three rows remain beyond the viewport. This drag prepares the tail before placement.
    @Test
    fun listConsumesTheDragNearTheEndWhenEstimatesShrink() {
        checkSwitch(horizontal = false, prefix = 115, fallback = 30, first = 492, drag = 3)
    }

    @Test
    fun shelfKeepsTheReadingRowNearTheEndWhenEstimatesGrow() {
        checkSwitch(horizontal = true, prefix = 30, fallback = 115, first = 492, drag = 3)
    }

    @Test
    fun aViewportDragConsumesOnlyTheThreeRowsRemaining() {
        checkTail(first = 42, fallback = 30, drag = 120.25f, consumed = 72f)
    }

    @Test
    fun aShortFallbackEstimateKeepsTheLandingAndTheQuarterPixel() {
        showRows(count = 50, first = 35, prefix = 96, fallback = 1)
        dragAndCheck(72.25f, first = 38)
        compose.runOnIdle {
            // Three eighths of a pixel only rounds up with the quarter pixel left by the drag.
            assertEquals(0.375f, state.dispatchRawDelta(0.375f), 0f)
            assertWindow(38, 1)
        }
        assertTile(38, -1)
    }

    @Test
    fun fillingTheLastWindowBackwardsConsumesOnlyTheFiveRowsRemaining() {
        checkTail(first = 40, fallback = 24, drag = 312f, consumed = 120f)
    }

    @Test
    fun aSettledListSnapKeepsTheNextDragWhenEstimatesGrow() {
        snapAndDrag(horizontal = false, prefix = 30, fallback = 96)
    }

    @Test
    fun aSettledShelfSnapKeepsTheNextDragWhenEstimatesShrink() {
        snapAndDrag(horizontal = true, prefix = 96, fallback = 30)
    }

    private fun snapAndDrag(
        horizontal: Boolean,
        prefix: Int,
        fallback: Int,
    ) {
        showRows(50, 35, prefix, fallback, horizontal)
        compose.runOnIdle {
            assertFalse(missingPrefix)
            // Item 37 is already centered. Looking ahead must keep the next drag on row 35.
            val snap = ParchmentSnapFlingBehavior(state, maxCellsPerFling = 6)
            runBlocking { state.scroll { with(snap) { performFling(0f) } } }
            assertTrue(missingPrefix)
            assertWindow(35, 0, horizontal)
            assertEquals(1.25f, state.dispatchRawDelta(1.25f), 0f)
            assertWindow(35, 1, horizontal)
        }
        assertTile(35, -1, horizontal)
        assertTile(40, 119, horizontal)
        compose.runOnIdle {
            assertEquals(-1.25f, state.dispatchRawDelta(-1.25f), 0f)
            assertWindow(35, 0, horizontal)
        }
        assertTile(35, 0, horizontal)
    }

    private fun checkTail(
        first: Int,
        fallback: Int,
        drag: Float,
        consumed: Float,
    ) {
        showRows(count = 50, first = first, prefix = 96, fallback = fallback)
        dragAndCheck(drag, first = 45, consumed = consumed)
        compose.runOnIdle {
            assertFalse(state.canScrollForward)
            assertEquals(0f, state.dispatchRawDelta(0.25f), 0f)
            assertEquals(-consumed, state.dispatchRawDelta(-consumed), 0f)
            assertWindow(first, 0)
        }
        assertTile(first, 0)
    }

    private fun checkSwitch(
        horizontal: Boolean,
        prefix: Int,
        fallback: Int,
        first: Int = 200,
        drag: Int = 1,
    ) {
        showRows(500, first, prefix, fallback, horizontal)
        dragAndCheck(drag.toFloat(), first, offset = drag, horizontal = horizontal)
        compose.runOnIdle {
            assertEquals(1f, state.dispatchRawDelta(1f), 0f)
            assertWindow(first, drag + 1, horizontal)
        }
        assertTile(first, -drag - 1, horizontal)
        assertTile(first + 5, 119 - drag, horizontal)
    }

    private fun showRows(
        count: Int,
        first: Int,
        prefix: Int,
        fallback: Int,
        horizontal: Boolean = false,
    ) {
        val estimates =
            object : ParchmentItemExtentProvider {
                override fun getItemExtent(
                    position: Int,
                    vertical: Boolean,
                ): Int = fallback

                override fun getItemExtentPrefix(
                    count: Int,
                    vertical: Boolean,
                ): Long {
                    // The first five tiles fit exactly. Omit the prefix immediately after the sixth.
                    if (count != first + 6) return count.toLong() * prefix
                    missingPrefix = true
                    return -1L
                }
            }
        val capture =
            object : RemeasurementModifier {
                override fun onRemeasurementAvailable(remeasurement: Remeasurement) {
                    host = remeasurement
                }
            }
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.requiredSize(120.dp).testTag("viewport")) {
                    if (horizontal) {
                        LazyParchmentShelf(capture, state, extentProvider = estimates, overscrollEffect = null) {
                            items(count, key = { it.toLong() }) {
                                Box(Modifier.fillMaxHeight().width(24.dp).testTag("tile-$it"))
                            }
                        }
                    } else {
                        LazyParchmentList(capture, state, extentProvider = estimates, overscrollEffect = null) {
                            items(count, key = { it.toLong() }) {
                                Box(Modifier.fillMaxWidth().height(24.dp).testTag("tile-$it"))
                            }
                        }
                    }
                }
            }
        }
        compose.runOnIdle {
            runBlocking { state.scrollToItem(first) }
            assertWindow(first, 0, horizontal)
        }
        assertTile(first, 0, horizontal)
    }

    private fun dragAndCheck(
        drag: Float,
        first: Int,
        offset: Int = 0,
        consumed: Float = drag,
        horizontal: Boolean = false,
    ) {
        compose.runOnIdle {
            assertFalse(missingPrefix)
            val actual = state.dispatchRawDelta(drag)
            assertTrue(missingPrefix)
            assertEquals(consumed, actual, 0f)
            assertWindow(first, offset, horizontal)
        }
        compose.runOnIdle {
            host.forceRemeasure()
            assertWindow(first, offset, horizontal)
        }
        val last = if (offset == 0) 4 else 5
        assertTile(first, -offset, horizontal)
        assertTile(first + last, 24 * last - offset, horizontal)
    }

    private fun assertWindow(
        first: Int,
        offset: Int,
        horizontal: Boolean = false,
    ) {
        assertEquals(first, state.firstVisibleItemIndex)
        assertEquals(offset, state.firstVisibleItemScrollOffset)
        val visible = state.layoutInfo.visibleItemsInfo
        assertEquals(if (offset == 0) 5 else 6, visible.size)
        visible.forEachIndexed { i, item ->
            assertEquals(first + i, item.index)
            assertEquals(24 * i - offset, if (horizontal) item.offset.x else item.offset.y)
        }
    }

    private fun assertTile(
        index: Int,
        position: Int,
        horizontal: Boolean = false,
    ) {
        val viewport = compose.onNodeWithTag("viewport").fetchSemanticsNode()
        val tile = compose.onNodeWithTag("tile-$index", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val expected = if (horizontal) IntOffset(position, 0) else IntOffset(0, position)
        assertEquals("tile $index", expected, (tile.positionInRoot - viewport.positionInRoot).round())
    }
}
