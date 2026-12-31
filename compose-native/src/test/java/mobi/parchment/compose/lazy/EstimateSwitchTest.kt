// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.internal.core.observeScroll
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class EstimateSwitchTest {
    @Test
    fun aMissingSumOnTheNextRowKeepsTheDragWhenTheEstimatedRangeShrinks() {
        checkDrag(200, 1f, Estimates(206, 115, 30))
    }

    @Test
    fun aMissingSumOnTheNextRowKeepsTheDragWhenTheEstimatedRangeGrows() {
        checkDrag(200, 1f, Estimates(206, 30, 115))
    }

    @Test
    fun preparingAShortTailKeepsTheDragWhenTheEstimatedRangeShrinks() {
        checkDrag(492, 3f, Estimates(498, 115, 30))
    }

    @Test
    fun preparingAShortTailKeepsTheDragWhenTheEstimatedRangeGrows() {
        checkDrag(492, 3f, Estimates(498, 30, 115))
    }

    @Test
    fun aQuarterPixelSurvivesTheSwitchAndReverseDragInATwentyThousandRowList() {
        checkDrag(8_000, 1.25f, Estimates(8_006, 96, 32), count = 20_000)
        checkDrag(8_000, 1.25f, Estimates(8_006, 32, 96), count = 20_000)
    }

    @Test
    fun probingAnOffscreenSnapAtRestPreservesTheNextDragInBothDirections() {
        checkDrag(35, 1.25f, Estimates(41, 30, 96), count = 50, beforeDrag = ::snapAtRest)
        checkDrag(35, 1.25f, Estimates(41, 96, 30), count = 50, beforeDrag = ::snapAtRest)
    }

    private fun snapAtRest(state: ParchmentState) {
        val snap = ParchmentSnapFlingBehavior(state, maxCellsPerFling = 6)
        val events = mutableListOf<Long>()
        state.scrollEngine.observeScroll { events.add(it) }
        runBlocking {
            state.scroll {
                with(snap) { assertEquals(0f, performFling(0f), 0f) }
            }
        }
        assertTrue(events.isEmpty())
        assertEquals(state.scrollOffsetPixels, state.layoutInfo.viewportStartOffset)
    }

    private fun checkDrag(
        index: Int,
        distance: Float,
        estimates: Estimates,
        count: Int = 500,
        beforeDrag: ((ParchmentState) -> Unit)? = null,
    ) {
        for (orientation in listOf(Orientation.Vertical, Orientation.Horizontal)) {
            val vertical = orientation == Orientation.Vertical
            val measured = mutableListOf<Int>()
            estimates.switched = false
            val spec = CircularListHarnessSpec(count, orientation, circular = false, extentProvider = estimates)
            val host = createCircularListHarness(spec)
            val bounds = Constraints.fixed(120, 120)
            val scope =
                createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical) {
                    measured.add(it)
                    24
                }

            fun measure() {
                measured.clear()
                host.measure(scope, bounds)
            }

            fun checkWindow(offset: Int) {
                val rows = (index..index + 5).toList()
                assertEquals(rows.size, measured.size)
                assertEquals(rows, measured)
                assertEquals(ParchmentAnchor(100L + index, index, -offset), host.state.anchor)
                val visible = host.state.layoutInfo.visibleItemsInfo
                assertEquals(rows, visible.map { it.index })
                assertEquals(List(6) { it * 24 - offset }, visible.map { if (vertical) it.offset.y else it.offset.x })
            }

            try {
                val state = host.state
                state.prefetchConfig = ParchmentPrefetchConfig.Disabled
                state.scrollEngine.onRemeasurementAvailable(
                    object : Remeasurement {
                        override fun forceRemeasure() = measure()
                    },
                )
                measure()
                runBlocking { state.scrollToItem(index) }
                assertEquals((index..index + 4).toList(), measured)
                assertFalse(estimates.switched)
                if (beforeDrag != null) {
                    beforeDrag(state)
                    assertTrue(estimates.switched)
                }
                assertEquals(distance, state.dispatchRawDelta(distance), 0f)
                assertTrue(estimates.switched)
                val whole = distance.toInt()
                checkWindow(whole)
                measure()
                checkWindow(whole)
                assertEquals(distance.toDouble() - whole, state.scrollEngine.fraction, 0.0)
                assertEquals(1f, state.dispatchRawDelta(1f), 0f)
                checkWindow(whole + 1)
                val back = -distance - 1f
                assertEquals(back, state.dispatchRawDelta(back), 0f)
                assertEquals(0.0, state.scrollEngine.fraction, 0.0)
                assertEquals(ParchmentAnchor(100L + index, index, 0), state.anchor)
            } finally {
                host.close()
            }
        }
    }

    @Test
    fun aMissingSumWhileFindingTheFirstRowDefersClampingUntilTheTailIsMeasured() {
        checkBoundary(35, Estimates(41, 96, 1), 72.25f, 72.25f)
    }

    @Test
    fun aMissingSumDuringForwardMeasurementKeepsAFractionInsideTheMeasuredEnd() {
        checkBoundary(35, Estimates(41, 96, 1), 48.25f, 48.25f)
    }

    @Test
    fun aFullViewportDragPublishesOnlyTheDistanceToTheMeasuredEnd() {
        checkBoundary(42, Estimates(48, 96, 30), 120.25f, 72f)
    }

    @Test
    fun theLastWholePixelLeavesTheQuarterPixelForTheParent() {
        checkBoundary(40, Estimates(46, 96, 24), 120.25f, 120f)
    }

    @Test
    fun prependingTheLastMissingRowLimitsACompletedWindowToItsKnownDistance() {
        checkBoundary(40, Estimates(46, 96, 24), 312f, 120f)
    }

    @Test
    fun measuringTheLandingBeforeBackfillKeepsThePreviouslyVisibleEdge() {
        checkBoundary(40, Estimates(48, 30, 96), 150f, 120f)
    }

    private fun checkBoundary(
        index: Int,
        estimates: Estimates,
        drag: Float,
        consumed: Float,
    ) {
        val spec = CircularListHarnessSpec(50, Orientation.Vertical, circular = false, extentProvider = estimates)
        val host = createCircularListHarness(spec)
        val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = true) { 24 }
        val bounds = Constraints.fixed(120, 120)
        val state = host.state
        try {
            state.scrollEngine.onRemeasurementAvailable(
                object : Remeasurement {
                    override fun forceRemeasure() = host.measure(scope, bounds)
                },
            )
            host.measure(scope, bounds)
            runBlocking { state.scrollToItem(index) }
            val events = mutableListOf<Long>()
            state.scrollEngine.observeScroll { events.add(it) }
            assertFalse(estimates.switched)
            assertEquals(consumed, state.dispatchRawDelta(drag), 0f)
            assertTrue(estimates.switched)
            val whole = consumed.toLong()
            val first = index + (whole / 24).toInt()
            val anchor = ParchmentAnchor(100L + first, first, 0)
            assertEquals(listOf(whole), events)
            assertEquals(anchor, state.anchor)
            assertEquals(consumed.toDouble() - whole, state.scrollEngine.fraction, 0.0)
            host.measure(scope, bounds)
            assertEquals(anchor, state.anchor)
            assertEquals(-consumed, state.dispatchRawDelta(-consumed), 0f)
            assertEquals(ParchmentAnchor(100L + index, index, 0), state.anchor)
            assertEquals(listOf(whole, -whole), events)
        } finally {
            host.close()
        }
    }

    @Test
    fun fillingTheTailFromTheEndStillPublishesTheDragWhenTheRangeShrinks() {
        checkBackfill(1)
    }

    @Test
    fun fillingTheTailFromTheEndDoesNotReverseTheDragWhenTheRangeGrows() {
        checkBackfill(96)
    }

    private fun checkBackfill(fallback: Int) {
        val estimates = Estimates(45, 30, fallback)
        val spec = CircularListHarnessSpec(50, Orientation.Vertical, circular = false, extentProvider = estimates)
        val host = createCircularListHarness(spec)
        val measured = mutableListOf<Int>()
        val scope =
            createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = true) {
                measured.add(it)
                24
            }
        val bounds = Constraints.fixed(120, 120)
        val state = host.state
        try {
            state.scrollEngine.onRemeasurementAvailable(
                object : Remeasurement {
                    override fun forceRemeasure() = host.measure(scope, bounds)
                },
            )
            host.measure(scope, bounds)
            runBlocking { state.scrollToItem(35) }
            val events = mutableListOf<Long>()
            state.scrollEngine.observeScroll { events.add(it) }
            assertFalse(estimates.switched)
            measured.clear()
            // Row 45 enters last. The unknown heights of 40..44 still affect the distance.
            val consumed = state.dispatchRawDelta(300f)
            assertTrue(estimates.switched)
            assertEquals(listOf(46, 47, 48, 49, 45), measured)
            assertTrue(consumed > 0f && consumed <= 300f)
            assertEquals(listOf(consumed.toLong()), events)
            val end = ParchmentAnchor(145L, 45, 0)
            assertEquals(end, state.anchor)
            host.measure(scope, bounds)
            assertEquals(end, state.anchor)
            assertFalse(state.canScrollForward)
            assertEquals(-1f, state.dispatchRawDelta(-1f), 0f)
            assertEquals(ParchmentAnchor(144L, 44, -23), state.anchor)
        } finally {
            host.close()
        }
    }

    private class Estimates(
        val missing: Int,
        val step: Int,
        val fallback: Int,
    ) : ParchmentItemExtentProvider {
        var switched = false

        override fun getItemExtent(
            position: Int,
            vertical: Boolean,
        ): Int = fallback

        override fun getItemExtentPrefix(
            count: Int,
            vertical: Boolean,
        ): Long {
            if (count != missing) return step.toLong() * count
            switched = true
            return -1L
        }
    }
}
