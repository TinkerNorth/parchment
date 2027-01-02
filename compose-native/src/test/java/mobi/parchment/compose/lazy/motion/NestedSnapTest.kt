// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.internal.layout.projectCoastDistance
import mobi.parchment.compose.lazy.state.NavigationRestoreTest.Estimates
import mobi.parchment.compose.lazy.state.NavigationRestoreTest.Host
import mobi.parchment.compose.lazy.state.NavigationRestoreTest.Kind
import mobi.parchment.compose.lazy.testing.FakeMonotonicFrameClock
import mobi.parchment.compose.lazy.testing.TestStepFrameClock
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
import kotlin.math.roundToLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class NestedSnapTest {
    @Test
    fun aParentTakingOverAfterTheTargetAppearsCannotExtendTheSpring() {
        Host(Kind.LIST).use { host ->
            host.show()
            val release = host.state.scrollOffsetPixels
            val result = host.fling { call, pixels -> if (call > 7) pixels else 0f }
            assertTrue(result.child in 190.0..225.0)
            result.assertTravel(391.0)
            val moved = host.state.scrollOffsetPixels - release
            assertEquals((result.child + 0.25).roundToLong(), moved)
            host.measure()
            assertEquals(moved, host.state.scrollOffsetPixels - release)
            assertEquals(-1.25f, host.state.dispatchRawDelta(-1.25f), 0f)
            assertEquals((result.child - 1.0).roundToLong(), host.state.scrollOffsetPixels - release)
        }
    }

    @Test
    fun partialInterceptionCountsBeforeAndAfterTheKeyIsMeasured() {
        for (share in listOf(0.5f, 0.9f, 1f)) {
            assertSharedTravel(-2250f, -391.0, share)
            assertSharedTravel(2250f, 391.0, share)
        }
    }

    private fun assertSharedTravel(
        speed: Float,
        distance: Double,
        share: Float,
    ) {
        Host(Kind.SHELF, direction = LayoutDirection.Rtl).use { host ->
            host.show(forward = speed > 0f)
            val result = host.fling(speed) { _, pixels -> pixels * share }
            result.assertTravel(distance)
            assertEquals(distance * share, result.parent, 0.001)
        }
    }

    @Test
    fun delayedAndReducedMotionChargeParentTravelAgainstTheFinalCorrection() {
        for (clock in listOf(Reduced, TestStepFrameClock(1_000_000_000L))) {
            Host(Kind.LIST).use { host ->
                host.show()
                val result = host.fling(clock = clock) { _, pixels -> pixels * 0.5f }
                result.assertTravel(391.0)
                assertEquals(195.5, result.child, 0.001)
            }
        }
    }

    @Test
    fun aSharedCoastCannotSnapBackAfterProbingTheTail() {
        checkTailProbe(72, Reduced)
    }

    @Test
    fun aDelayedTailProbeKeepsItsDirectionWhenTheEstimateIsShort() {
        checkTailProbe(36, TestStepFrameClock(1_000_000_000L))
    }

    @Test
    fun aSharedTailProbeHandsOffOnlyTheVelocityLeftAtThePhysicalEdge() {
        Host(Kind.LIST).use { host ->
            host.showTail(estimate = 72, gap = 12)
            val result = host.fling(1450f, Reduced) { _, pixels -> pixels / 2 }
            val projection = projectCoastDistance(ScrollPhysicsEngine(), 1450f, 420f)
            assertFalse(host.state.canScrollForward)
            assertEquals(90.75, result.child, 0.001)
            assertEquals(projection / 2, result.parent, 0.001)
            val expected = ScrollPhysicsEngine.splineImpactVelocity(1450.0, result.child + result.parent, projection)
            assertTrue(expected > 0.0)
            assertEquals(expected, result.impact.toDouble(), 0.001)
        }
    }

    private fun Host.showTail(
        estimate: Int,
        gap: Int,
    ) {
        size = 360
        extent = 72
        spacing = gap
        estimates = Estimates().apply { value = estimate }
        load(List(50) { it + 100L })
        jump(44, 0)
        assertEquals(41.25f, state.dispatchRawDelta(41.25f), 0f)
    }

    private fun checkTailProbe(
        estimate: Int,
        clock: CoroutineContext,
    ) {
        Host(Kind.LIST).use { host ->
            host.showTail(estimate, gap = 42)
            val state = host.state
            val projection = projectCoastDistance(ScrollPhysicsEngine(), 2250f, 420f)
            val result = host.fling(clock = clock) { _, pixels -> pixels / 2 }
            result.assertTravel(projection)
            assertEquals(projection / 2, result.child, 0.001)
            assertTrue(state.canScrollForward)
            val offset = state.scrollOffsetPixels
            host.measure()
            assertEquals(offset, state.scrollOffsetPixels)
            assertEquals(-1.25f, state.dispatchRawDelta(-1.25f), 0f)
        }
    }

    @Test
    fun aPrependDoesNotCountAsPartOfTheParentsShare() {
        Host(Kind.LIST).use { host ->
            host.show()
            val result =
                host.fling { call, pixels ->
                    if (call == 8) {
                        host.rows = listOf(99L) + host.rows
                        host.measure()
                    }
                    if (call >= 8) pixels / 2 else 0f
                }
            result.assertTravel(391.0)
            assertTrue(result.parent > 50.0)
            assertEquals(148L, host.rows[49])
        }
    }

    @Test
    fun arrivingAtANewEdgeTransfersOnlyTheUnspentVelocity() {
        Host(Kind.LIST).use { host ->
            host.show()
            var reset = 0.0
            val result =
                host.fling { call, pixels ->
                    if (call == 8) {
                        val before = host.state.scrollEngine.fraction
                        host.rows = host.rows.take(49)
                        host.measure()
                        reset = before - host.state.scrollEngine.fraction
                    }
                    pixels / 4
                }
            assertFalse(host.state.canScrollForward)
            assertEquals(246.75 + reset, result.child, 0.001)
            val coast = projectCoastDistance(ScrollPhysicsEngine(), 2250f, 420f)
            val expected = ScrollPhysicsEngine.splineImpactVelocity(2250.0, result.child + result.parent, coast)
            assertTrue(expected > 0.0)
            assertEquals(expected, result.impact.toDouble(), 0.001)
        }
    }

    @Test
    fun cancellationDuringNestedDispatchPreventsAnotherRequest() {
        Host(Kind.LIST).use { host ->
            host.show()
            val state = host.state
            val snap = ParchmentSnapFlingBehavior(state, maxCellsPerFling = 6, densityDpi = 420f)
            var calls = 0
            runBlocking(nestedFlingClock()) {
                launch {
                    val gesture = this
                    state.scroll {
                        val child = this
                        val scope =
                            object : ScrollScope {
                                override fun scrollBy(pixels: Float): Float {
                                    if (++calls <= 7) return child.scrollBy(pixels)
                                    gesture.cancel()
                                    return pixels
                                }
                            }
                        with(snap) { scope.performFling(2250f) }
                    }
                }.join()
            }
            assertEquals(8, calls)
            assertFalse(state.isScrollInProgress)
            assertEquals(-1f, state.dispatchRawDelta(-1f), 0f)
            host.show()
            host.fling { _, pixels -> pixels / 2 }.assertTravel(391.0)
        }
    }

    private fun Host.show(forward: Boolean = true) {
        size = 360
        extent = 72
        estimates = Estimates().apply { value = 72 }
        load(List(100) { it + 100L })
        jump(40, 0)
        val drag = if (forward) 41.25f else -41.25f
        assertEquals(drag, state.dispatchRawDelta(drag), 0f)
    }

    private fun Host.fling(
        velocity: Float = 2250f,
        clock: CoroutineContext = nestedFlingClock(),
        take: (Int, Float) -> Float,
    ): Travel {
        val snap = ParchmentSnapFlingBehavior(state, SnapAlignment.CENTER, 6, 420f, layoutDirection = direction)
        val travel = Travel()
        var calls = 0
        runBlocking(clock) {
            state.scroll {
                val child = this
                val scope =
                    object : ScrollScope {
                        override fun scrollBy(pixels: Float): Float {
                            assertTrue("Unexpected $pixels px request at $velocity px/s", pixels * velocity > 0f)
                            val parent = take(++calls, pixels)
                            val amount = if (pixels == parent) 0f else child.scrollBy(pixels - parent)
                            travel.child += amount
                            travel.parent += parent
                            return amount + parent
                        }
                    }
                with(snap) { travel.impact = scope.performFling(velocity) }
            }
        }
        assertFalse(state.isScrollInProgress)
        return travel
    }

    private class Travel {
        var parent = 0.0
        var child = 0.0
        var impact = Float.NaN

        fun assertTravel(distance: Double) {
            assertEquals(0f, impact, 0f)
            assertEquals(distance, parent + child, 0.001)
        }
    }

    private object Reduced : MotionDurationScale {
        override val scaleFactor = 0f
    }

    private fun nestedFlingClock(): FakeMonotonicFrameClock =
        FakeMonotonicFrameClock(stepNanos = 16_666_667L, advanceBeforeFrame = true) { frames ->
            assertTrue("Nested fling still active after two seconds", frames <= 120)
        }
}
