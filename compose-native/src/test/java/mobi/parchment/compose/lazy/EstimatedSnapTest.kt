// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.NavigationRestoreTest.Estimates
import mobi.parchment.compose.lazy.NavigationRestoreTest.Host
import mobi.parchment.compose.lazy.NavigationRestoreTest.Kind
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class EstimatedSnapTest {
    private val ids = List(50) { it + 100L }

    @Test
    fun aMovingSnapKeepsTheFractionFromTheRelease() {
        for (fraction in listOf(-0.25f, 0.25f)) {
            Host(Kind.LIST).use { host ->
                host.show(32, 35)
                val drag = 47f + fraction
                assertEquals(drag, host.state.dispatchRawDelta(drag), 0f)
                assertEquals(73f, host.state.fling(562.5f), 0.001f)
                host.assertEdge(42, -48)
                assertEquals(fraction.toDouble(), host.state.scrollEngine.fraction, 0.001)
                assertEquals(-drag, host.state.dispatchRawDelta(-drag), 0f)
                host.assertEdge(40, -47)
            }
        }
    }

    @Test
    fun aMovingSnapCentersTheSelectedKeyAfterAPrepend() {
        Host(Kind.LIST).use { host ->
            host.show(32, 35)
            assertEquals(47.25f, host.state.dispatchRawDelta(47.25f), 0f)
            var inserted = false
            val taken =
                host.state.fling(562.5f) {
                    if (!inserted) {
                        host.rows = listOf(99L) + ids
                        inserted = true
                    }
                }
            assertEquals(73f, taken, 0.001f)
            assertEquals(142L, host.rows[43])
            host.assertEdge(43, -48)
            host.measure()
            host.assertEdge(43, -48)
        }
    }

    @Test
    fun aVariableRowFlingKeepsTheSixItemLimitInBothDirections() {
        val heights = intArrayOf(16, 31, 21, 28, 24)
        val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = true) { heights[it % heights.size] }
        val provider = circularFixedExtentProvider(96)
        val spec = CircularListHarnessSpec(50, Orientation.Vertical, false, extentProvider = provider)
        for (forward in listOf(true, false)) {
            val host = createCircularListHarness(spec)
            val state = host.state
            val measure =
                object : Remeasurement {
                    override fun forceRemeasure() = host.measure(scope, Constraints.fixed(120, 120))
                }
            try {
                state.scrollEngine.onRemeasurementAvailable(measure)
                measure.forceRemeasure()
                runBlocking { state.scrollToItem(20) }
                val sign = if (forward) 1f else -1f
                assertEquals(sign, state.dispatchRawDelta(sign), 0f)
                // The launch anchor is row 22 going forward and row 23 going back.
                val target = if (forward) 28 else 17
                val taken = state.fling(1420f * sign) { assertTrue(it * sign >= 0f) }
                assertEquals(if (forward) 141f else -121f, taken, 0.001f)
                val item = state.layoutInfo.visibleItemsInfo.single { it.index == target }
                assertEquals(if (forward) 46 else 49, item.offset.y)
            } finally {
                host.close()
            }
        }
    }

    @Test
    fun reducedMotionAndADelayedLastFrameKeepTheSelectedShelfItem() {
        for (clock in listOf(ZeroMotion, TestStepFrameClock(1_000_000_000L))) {
            Host(Kind.SHELF, direction = LayoutDirection.Rtl).use { host ->
                host.show(96, 20)
                assertEquals(47f, host.state.dispatchRawDelta(47f), 0f)
                host.state.fling(1048.4305f, clock, direction = LayoutDirection.Rtl)
                host.assertEdge(28, -48)
            }
        }
    }

    @Test
    fun anUnderestimateCanLeaveTheTrailingTargetOutsideTheFirstLanding() {
        Host(Kind.SHELF, direction = LayoutDirection.Rtl).use { host ->
            host.show(16, 20)
            assertEquals(47f, host.state.dispatchRawDelta(47f), 0f)
            val taken = host.state.fling(562.5f, direction = LayoutDirection.Rtl, alignment = SnapAlignment.END)
            assertEquals(97f, taken, 0.001f)
            host.assertEdge(30, 0)
        }
    }

    private fun Host.show(
        estimate: Int,
        start: Int,
    ) {
        extent = 24
        size = 120
        estimates = Estimates().apply { value = estimate }
        load(ids)
        jump(start, 0)
    }

    private fun ParchmentState.fling(
        velocity: Float,
        clock: CoroutineContext = TestStepFrameClock(),
        direction: LayoutDirection = LayoutDirection.Ltr,
        alignment: SnapAlignment = SnapAlignment.CENTER,
        beforeStep: (Float) -> Unit = {},
    ): Float {
        val behavior = ParchmentSnapFlingBehavior(this, alignment, maxCellsPerFling = 6, layoutDirection = direction)
        var taken = 0f
        runBlocking(clock) {
            scroll {
                val parent = this
                val scope =
                    object : ScrollScope {
                        override fun scrollBy(pixels: Float): Float {
                            beforeStep(pixels)
                            return parent.scrollBy(pixels).also { taken += it }
                        }
                    }
                with(behavior) { assertEquals(0f, scope.performFling(velocity), 0f) }
            }
        }
        return taken
    }

    private object ZeroMotion : MotionDurationScale {
        override val scaleFactor = 0f
    }
}
