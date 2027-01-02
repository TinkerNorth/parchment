// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.layout.projectCoastDistance
import mobi.parchment.compose.lazy.layout.CircularListHarnessSpec
import mobi.parchment.compose.lazy.layout.circularFixedExtentProvider
import mobi.parchment.compose.lazy.layout.createCircularListHarness
import mobi.parchment.compose.lazy.state.NavigationRestoreTest.Estimates
import mobi.parchment.compose.lazy.state.NavigationRestoreTest.Host
import mobi.parchment.compose.lazy.state.NavigationRestoreTest.Kind
import mobi.parchment.compose.lazy.testing.FakeMonotonicFrameClock
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.TestStepFrameClock
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import mobi.parchment.engine.ScrollPhysicsEngine
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs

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
            val measure = FakeRemeasurement { host.measure(scope, Constraints.fixed(120, 120)) }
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

    @Test
    fun anEndSnapCrossesTheGapWithoutMeasuringEachPixel() {
        for (interval in listOf(0L, 8_333_333L, 16_666_667L, 1_000_000_000L)) {
            Host(Kind.LIST).use { host ->
                host.showSpaced(start = 40, estimate = 72)
                val taken = host.releaseAcrossGap(interval)
                assertEquals(151f, taken, 0.001f)
                host.assertEdge(45, -288)
                assertTrue(host.state.canScrollForward)
                assertEquals(0.25, host.state.scrollEngine.fraction, 0.001)
            }
        }
    }

    @Test
    fun anUnderestimatedTailBeyondTheGapReachesTheEndOfAnRtlShelf() {
        for (interval in listOf(0L, 16_666_667L, 1_000_000_000L)) {
            Host(Kind.SHELF, direction = LayoutDirection.Rtl).use { host ->
                host.showSpaced(start = 44, estimate = 36)
                // The provisional end is 115 px away. The last item adds another 36 px.
                assertEquals(115L, host.state.scrollEngine.maximum - host.state.scrollOffsetPixels)
                assertEquals(150.75f, host.releaseAcrossGap(interval), 0.001f)
                host.assertEdge(49, 0)
                assertFalse(host.state.canScrollForward)
                assertEquals(-1.25f, host.state.dispatchRawDelta(-1.25f), 0f)
                host.assertEdge(49, 1)
            }
        }
    }

    @Test
    fun aDelayedEndSnapTransfersMomentumAfterTheFinalFractionOfTheGap() {
        Host(Kind.LIST).use { host ->
            host.extent = 72
            host.spacing = 42
            host.size = 360
            host.load(ids)
            host.jump(45, 0)
            val state = host.state
            assertEquals(41.25f, state.dispatchRawDelta(41.25f), 0f)
            val snap = ParchmentSnapFlingBehavior(state, SnapAlignment.END, maxCellsPerFling = 6, densityDpi = 420f)
            val projection = projectCoastDistance(ScrollPhysicsEngine(), 1250f, 420f)
            val expected = ScrollPhysicsEngine.splineImpactVelocity(1250.0, 126.75, projection)
            runBlocking(frameClock(16_666_667L, 67_000_000L)) {
                state.scroll {
                    val impact = with(snap) { performFling(1250f) }
                    assertEquals(expected, impact.toDouble(), 0.001)
                }
            }
            host.assertEdge(49, -288)
            assertFalse(state.canScrollForward)
            assertEquals(0.0, state.scrollEngine.fraction, 0.0)
        }
    }

    @Test
    fun anUnboundedCoastHandsOffTheVelocityAfterTheLastFractionInEitherDirection() {
        for (forward in listOf(false, true)) {
            checkCoast(forward, ZeroMotion, intercept = false)
            checkCoast(forward, frameClock(16_666_667L, 1_000_000_000L), intercept = false)
        }
    }

    @Test
    fun aParentTakingTheLastFractionGetsNoSecondHandoff() {
        checkCoast(forward = true, ZeroMotion, intercept = true)
        checkCoast(forward = false, frameClock(16_666_667L, 1_000_000_000L), intercept = true)
    }

    private fun checkCoast(
        forward: Boolean,
        clock: CoroutineContext,
        intercept: Boolean,
    ) {
        Host(Kind.LIST).use { host ->
            host.extent = 72
            host.size = 360
            host.estimates = Estimates().apply { value = 72 }
            host.load(ids)
            host.jump(if (forward) 44 else 1, 0)
            val state = host.state
            val sign = if (forward) 1f else -1f
            val velocity = sign * 2250f
            val alignment = if (forward) SnapAlignment.END else SnapAlignment.START
            val snap = ParchmentSnapFlingBehavior(state, alignment, densityDpi = 420f)
            val projection = abs(projectCoastDistance(ScrollPhysicsEngine(), velocity, 420f))
            assertEquals(41.25f * sign, state.dispatchRawDelta(41.25f * sign), 0f)
            var lastStep = 0f
            var impact = Float.NaN
            runBlocking(clock) {
                state.scroll {
                    val child = this
                    val scope =
                        object : ScrollScope {
                            override fun scrollBy(pixels: Float): Float {
                                assertEquals(0f, lastStep, 0f)
                                if (abs(pixels) < 1f) {
                                    lastStep = pixels
                                    if (intercept) return pixels
                                }
                                return child.scrollBy(pixels)
                            }
                        }
                    with(snap) { impact = scope.performFling(velocity) }
                }
            }
            // The first coast leaves about 0.45 px to the limit, but the row is already aligned.
            assertEquals((390.75 - projection) * sign, lastStep.toDouble(), 0.001)
            val expected = ScrollPhysicsEngine.splineImpactVelocity(velocity.toDouble(), 30.75, projection)
            assertEquals(if (intercept) 0.0 else expected, impact.toDouble(), 0.001)
            assertEquals(intercept, if (forward) state.canScrollForward else state.canScrollBackward)
            host.assertEdge(if (forward) 49 else 0, if (forward) -288 else 0)
        }
    }

    private fun Host.showSpaced(
        start: Int,
        estimate: Int,
    ) {
        extent = 72
        spacing = 24
        size = 360
        estimates = Estimates().apply { value = estimate }
        load(ids)
        jump(start, 0)
        assertEquals(41.25f, state.dispatchRawDelta(41.25f), 0f)
    }

    private fun Host.releaseAcrossGap(interval: Long): Float {
        var steps = 0
        val frames = frameClock(interval) { steps = 0 }
        val motion = if (interval == 0L) ZeroMotion else frames
        return state.fling(840f, motion, direction, SnapAlignment.END) {
            assertTrue(it > 0f)
            assertTrue("Too many requests in a frame", ++steps <= 3)
        }
    }

    private fun frameClock(
        interval: Long,
        second: Long = interval,
        onFrame: () -> Unit = {},
    ): FakeMonotonicFrameClock =
        FakeMonotonicFrameClock(stepNanos = interval, advanceBeforeFrame = true, onFrameIndex = { onFrame() }).apply {
            if (second != interval) {
                enqueueFrames(interval, interval + second)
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
