// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.activity.ComponentActivity
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class NativeMovingReleaseTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val state = ParchmentState().apply { prefetchConfig = ParchmentPrefetchConfig.Disabled }
    private val breadth = mutableIntStateOf(120)
    private lateinit var scope: CoroutineScope
    private lateinit var decay: FlingBehavior

    @Test
    fun listFlingKeepsTheStepThatWidensItsViewport() = resizeDuringFling(Surface.LIST)

    @Test
    fun shelfFlingKeepsTheStepThatIncreasesItsHeight() = resizeDuringFling(Surface.SHELF)

    @Test
    fun gridFlingKeepsTheStepThatWidensBothLanes() = resizeDuringFling(Surface.GRID)

    @Test
    fun listAcceptsTheNextDragAfterMovingReleaseWithSmallerEstimates() = snapAndDrag(Surface.LIST, 96, 32)

    @Test
    fun listAcceptsTheNextDragAfterMovingReleaseWithLargerEstimates() = snapAndDrag(Surface.LIST, 32, 96)

    @Test
    fun shelfAcceptsTheNextDragAfterMovingReleaseWithSmallerEstimates() = snapAndDrag(Surface.SHELF, 96, 32)

    @Test
    fun shelfAcceptsTheNextDragAfterMovingReleaseWithLargerEstimates() = snapAndDrag(Surface.SHELF, 32, 96)

    @Test
    fun aMovingReleaseCentersTheMeasuredListItemAfterLosingAnExactSum() = snapAndDrag(Surface.LIST, 24, 24)

    @Test
    fun aMovingReleaseCentersTheMeasuredShelfItemAfterLosingAnExactSum() = snapAndDrag(Surface.SHELF, 24, 24)

    @Test
    fun backwardListStepsKeepTheirDirectionAcrossTheViewportBoundary() = checkBackwardWindow(Surface.LIST)

    @Test
    fun backwardShelfStepsKeepTheirDirectionAcrossTheViewportBoundary() = checkBackwardWindow(Surface.SHELF)

    private fun checkBackwardWindow(surface: Surface) {
        showRows(surface, 500) { _, _ -> 96 }
        // Use a cold landing on every run. The rows are a quarter of the estimated size.
        for ((index, distance) in listOf(119, 120, 121).withIndex()) {
            val start = (index + 1) * 100
            compose.runOnIdle {
                runBlocking { state.scrollToItem(start) }
                assertEquals(0, coordinate(surface, start))
                assertEquals(-distance.toFloat(), state.dispatchRawDelta(-distance.toFloat()), 0f)
                assertEquals(start * 24 - distance, position(surface))
            }
            compose.runOnIdle {
                assertEquals(distance - 120, coordinate(surface, start - 5))
                assertEquals(1f, state.dispatchRawDelta(1f), 0f)
            }
            compose.runOnIdle { assertEquals(start * 24 - distance + 1, position(surface)) }
        }
    }

    @Test
    fun reducedMotionReachesTheMeasuredTailAndAcceptsTheNextDrag() {
        showRows(Surface.LIST, 50) { _, _ -> 16 }
        val snap = ParchmentSnapFlingBehavior(state, maxCellsPerFling = 6)
        compose.runOnIdle {
            runBlocking(ReducedMotion) {
                state.scrollToItem(39)
                assertEquals(47.25f, state.dispatchRawDelta(47.25f), 0f)
                assertEquals(983, position(Surface.LIST))
                state.scroll {
                    val impact = with(snap) { performFling(1048.4305f) }
                    assertTrue(impact > 0f)
                }
            }
        }
        compose.runOnIdle {
            assertFalse(state.canScrollForward)
            assertEquals(48, coordinate(Surface.LIST, 47))
            assertEquals(-1.25f, state.dispatchRawDelta(-1.25f), 0f)
        }
        compose.runOnIdle { assertEquals(49, coordinate(Surface.LIST, 47)) }
    }

    @Test
    fun reducedMotionAlignsAnItemAcrossTheTrailingGap() = checkSpacedEnd(start = 40, estimate = 72)

    @Test
    fun reducedMotionRechecksTheTailAcrossTheTrailingGap() = checkSpacedEnd(start = 44, estimate = 36)

    private fun checkSpacedEnd(
        start: Int,
        estimate: Int,
    ) {
        val snap = ParchmentSnapFlingBehavior(state, SnapAlignment.END, maxCellsPerFling = 6, densityDpi = 420f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                LazyParchmentList(
                    Modifier.requiredSize(360.dp),
                    state,
                    spacing = 24.dp,
                    extentProvider = { _, _ -> estimate },
                    flingBehavior = snap,
                ) {
                    items(50, key = { it.toLong() }) { Box(Modifier.fillMaxWidth().height(72.dp)) }
                }
            }
        }
        val target = start + 5
        compose.runOnIdle {
            runBlocking(ReducedMotion) {
                state.scrollToItem(start)
                assertEquals(41.25f, state.dispatchRawDelta(41.25f), 0f)
                assertEquals(343, coordinate(Surface.LIST, target - 1))
                state.scroll { with(snap) { assertEquals(0f, performFling(1250f), 0f) } }
                assertEquals(288, coordinate(Surface.LIST, target))
            }
        }
        compose.runOnIdle {
            assertEquals(target < 49, state.canScrollForward)
            assertEquals(288, coordinate(Surface.LIST, target))
            assertEquals(-1.25f, state.dispatchRawDelta(-1.25f), 0f)
        }
        compose.runOnIdle { assertEquals(289, coordinate(Surface.LIST, target)) }
    }

    private fun resizeDuringFling(surface: Surface) {
        showRows(surface, 240, null)
        compose.runOnIdle { runBlocking { state.scrollToItem(115 * surface.lanes) } }
        val start = compose.runOnIdle { position(surface) }
        val delivered = release(decay, surface, resize = true)
        compose.runOnIdle {
            val size = state.layoutInfo.viewportSize
            assertEquals(168, if (surface == Surface.SHELF) size.height else size.width)
            assertEquals(start + delivered.roundToInt(), position(surface))
        }
    }

    private fun snapAndDrag(
        surface: Surface,
        prefix: Int,
        fallback: Int,
    ) {
        var missing = false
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
                    if (count != 41) return count.toLong() * prefix
                    missing = true
                    return -1L
                }
            }
        showRows(surface, 50, estimates)
        compose.runOnIdle {
            runBlocking { state.scrollToItem(35) }
            assertFalse(missing)
            // Item 37 is centered. The first movement exposes the missing sum after item 40.
            assertEquals(48, coordinate(surface, 37))
            assertEquals(47f, state.dispatchRawDelta(47f), 0f)
            assertTrue(missing)
            assertEquals(35 * 24 + 47, position(surface))
        }
        val delivered = release(ParchmentSnapFlingBehavior(state, maxCellsPerFling = 6), surface, resize = false)
        val settled = 35 * 24 + 47 + delivered.roundToInt()
        compose.runOnIdle {
            assertEquals(settled, position(surface))
            // With a 96 px estimate the last visible row wins. The smaller estimates
            // select row 42 just beyond the window. Its measured width or height is 24 px.
            val target = if (fallback == 96) 41 else 42
            assertEquals(48, coordinate(surface, target))
            assertEquals(1.25f, state.dispatchRawDelta(1.25f), 0f)
            assertEquals(settled + 1, position(surface))
        }
        compose.runOnIdle {
            // Three eighths rounds up only if the previous quarter survived the intervening frame.
            assertEquals(0.375f, state.dispatchRawDelta(0.375f), 0f)
            assertEquals(settled + 2, position(surface))
            assertEquals(-1.625f, state.dispatchRawDelta(-1.625f), 0f)
            assertEquals(settled, position(surface))
        }
    }

    private fun release(
        behavior: FlingBehavior,
        surface: Surface,
        resize: Boolean,
    ): Float {
        var callbacks = 0
        var delivered = 0f
        var finished = false
        compose.runOnIdle {
            scope.launch(ActiveMotion) {
                state.scroll {
                    val start = position(surface)
                    val parent = this
                    val recording =
                        object : ScrollScope {
                            override fun scrollBy(pixels: Float): Float {
                                if (resize && callbacks == 1) breadth.intValue = 168
                                callbacks++
                                val taken = parent.scrollBy(pixels)
                                delivered += taken
                                // Check before the next frame can correct a missed step.
                                assertEquals(start + delivered.roundToInt(), position(surface))
                                if (resize && callbacks == 2) {
                                    val size = state.layoutInfo.viewportSize
                                    assertEquals(168, if (surface == Surface.SHELF) size.height else size.width)
                                }
                                return taken
                            }
                        }
                    with(behavior) { recording.performFling(562.5f) }
                }
                finished = true
            }
        }
        compose.runOnIdle {
            assertTrue(finished)
            assertFalse(state.isScrollInProgress)
            assertTrue(callbacks > 2)
            assertTrue(delivered > 0f)
        }
        return delivered
    }

    private fun position(surface: Surface): Int {
        val row = state.firstVisibleItemIndex / surface.lanes
        return row * 24 + state.firstVisibleItemScrollOffset
    }

    private fun coordinate(
        surface: Surface,
        index: Int,
    ): Int {
        val item = state.layoutInfo.visibleItemsInfo.single { it.index == index }
        return if (surface == Surface.SHELF) item.offset.x else item.offset.y
    }

    private fun showRows(
        surface: Surface,
        count: Int,
        estimates: ParchmentItemExtentProvider?,
    ) {
        val shelf = surface == Surface.SHELF
        val tile = if (shelf) Modifier.fillMaxHeight().width(24.dp) else Modifier.fillMaxWidth().height(24.dp)
        val rows: ParchmentPatternScope.() -> Unit = {
            items(count * surface.lanes, key = { it.toLong() }) { Box(tile) }
        }
        val resize =
            Modifier.layout { measurable, _ ->
                val cross = breadth.intValue
                val bounds = if (shelf) Constraints.fixed(120, cross) else Constraints.fixed(cross, 120)
                val child = measurable.measure(bounds)
                layout(child.width, child.height) { child.place(0, 0) }
            }
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                scope = rememberCoroutineScope()
                decay = ScrollableDefaults.flingBehavior()
                Box(Modifier.requiredSize(168.dp)) {
                    when (surface) {
                        Surface.LIST -> LazyParchmentList(resize, state, extentProvider = estimates, content = rows)
                        Surface.SHELF -> LazyParchmentShelf(resize, state, extentProvider = estimates, content = rows)
                        Surface.GRID -> LazyParchmentGrid(ParchmentGridCells.Fixed(2), resize, state, content = rows)
                    }
                }
            }
        }
    }

    private enum class Surface(
        val lanes: Int = 1,
    ) {
        LIST,
        SHELF,
        GRID(2),
    }

    private object ActiveMotion : MotionDurationScale {
        override val scaleFactor = 1f
    }

    private object ReducedMotion : MotionDurationScale {
        override val scaleFactor = 0f
    }
}
