// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.NavigationRestoreTest.Estimates
import mobi.parchment.compose.lazy.NavigationRestoreTest.Host
import mobi.parchment.compose.lazy.NavigationRestoreTest.Kind
import mobi.parchment.compose.lazy.internal.layout.projectCoastDistance
import mobi.parchment.engine.ScrollPhysicsEngine
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class MeasuredSnapMotionTest {
    private val noMotion =
        object : MotionDurationScale {
            override val scaleFactor = 0f
        }

    @Test
    fun expandingTailReselectsTheNearestAlignmentBeforeTheSplinePassesIt() {
        for (speed in listOf(500f, 550f)) {
            Host(Kind.LIST).use { host ->
                host.estimates = Estimates().apply { value = 16 }
                host.show(start = 40, count = 50)
                val flight = host.release(speed)
                flight.assertMonotone()
                assertEquals(0f, flight.impact, 0f)
                val target = if (speed == 500f) 46 else 47
                host.assertEdge(target, -48)
                assertEquals(target == 46, host.state.canScrollForward)
                assertEquals(-1.25f, host.state.dispatchRawDelta(-1.25f), 0f)
                host.assertEdge(target, -49)
            }
        }
    }

    @Test
    fun aDelayedTickCannotCrossTheNearestMeasuredAlignmentAndComeBack() {
        Host(Kind.LIST).use { host ->
            host.estimates = Estimates().apply { value = 16 }
            host.show(start = 40, count = 50)
            val flight = host.release(500f, frames = FrameClock(1_000_000_000L))
            flight.assertMonotone()
            host.assertEdge(46, -48)
            assertEquals(0.25, host.state.scrollEngine.fraction, 0.001)
        }
    }

    @Test
    fun aLongStepDoesNotStopAtAnUnderestimatedTail() {
        val velocity = 1048.4305f
        val coast = projectCoastDistance(ScrollPhysicsEngine(), velocity, 160f)
        val expected = ScrollPhysicsEngine.splineImpactVelocity(velocity.toDouble(), 96.75, coast)
        for (delay in listOf(0L, 1_000_000_000L)) {
            Host(Kind.SHELF).use { host ->
                host.estimates = Estimates().apply { value = 16 }
                host.show(start = 39, count = 50)
                val flight = host.release(velocity, frames = FrameClock(delay))
                flight.assertMonotone()
                host.assertEdge(47, -48)
                assertFalse(host.state.canScrollForward)
                assertEquals(expected, flight.impact.toDouble(), 0.001)
                assertEquals(-1.25f, host.state.dispatchRawDelta(-1.25f), 0f)
                host.assertEdge(47, -49)
            }
        }
    }

    @Test
    fun exposingAnUnderestimatedTailDoesNotResetThePagingLimit() {
        Host(Kind.LIST).use { host ->
            host.estimates = Estimates().apply { value = 12 }
            host.show(start = 36, count = 50)
            val result = host.release(1048.4305f)
            result.assertMonotone()
            // Row 39 is the last center behind the release.
            host.assertEdge(45, -48)
            assertEquals(0f, result.impact, 0f)
        }
    }

    @Test
    fun anUnboundedLateFrameDoesNotCoastPastItsSnap() {
        for (delay in listOf(0L, 1_000_000_000L)) {
            Host(Kind.LIST).use { host ->
                host.estimates = Estimates().apply { value = 32 }
                host.show()
                val snap = ParchmentSnapFlingBehavior(host.state)
                val result = host.release(1048.4305f, frames = FrameClock(delay), behavior = snap)
                result.assertMonotone()
                assertEquals(0f, result.impact, 0f)
                assertEquals(0, host.state.firstVisibleItemScrollOffset)
            }
        }
    }

    @Test
    fun measuredTailPreservesMomentumOnBothAxes() {
        val velocity = 1048.4305f
        val coast = projectCoastDistance(ScrollPhysicsEngine(), velocity, 160f)
        val expected = ScrollPhysicsEngine.splineImpactVelocity(velocity.toDouble(), 96.75, coast)

        for (kind in listOf(Kind.LIST, Kind.SHELF)) {
            Host(kind).use { host ->
                host.show(start = 39, count = 50)
                val impact = host.release(velocity).impact
                host.assertEdge(47, -48)
                assertFalse(host.state.canScrollForward)
                assertEquals(expected, impact.toDouble(), 0.001)
            }
        }
    }

    @Test
    fun halfPixelDragAtTheSameTailReachesTheEdge() {
        Host(Kind.LIST).use { host ->
            host.show(start = 39, count = 50, drag = 47.5f)
            host.release(1048.4305f)
            host.assertEdge(47, -48)
            assertFalse(host.state.canScrollForward)
        }
    }

    @Test
    fun endSnapDoesNotReverseAcrossOrdinaryFrames() {
        Host(Kind.LIST).use { host ->
            host.show()
            val snap = ParchmentSnapFlingBehavior(host.state, SnapAlignment.END, maxCellsPerFling = 6)
            host.release(1420f, behavior = snap).assertMonotone()
            host.assertEdge(45, -96)
        }
    }

    @Test
    fun centerSnapDoesNotReverseAfterOneLongFrame() {
        Host(Kind.LIST).use { host ->
            host.show()
            host.release(4400f, frames = FrameClock(67_000_000L)).assertMonotone()
            host.assertEdge(44, -48)
        }
    }

    @Test
    fun reducedMotionDoesNotSendAReverseStepToAParent() {
        Host(Kind.LIST).use { host ->
            host.show()
            val result = host.release(1048.4305f, frames = FrameClock(0L))
            assertEquals(0f, result.reverseRequests, 0f)
            host.assertEdge(43, -48)
        }
    }

    @Test
    fun capturedKeyMovingBehindTheOriginDoesNotPullTheListBackward() {
        Host(Kind.LIST).use { host ->
            host.estimates = Estimates().apply { value = 32 }
            host.show()
            val policy = ParchmentMagneticSnapPolicy(100f, 2000f)
            val snap = ParchmentSnapFlingBehavior(host.state, maxCellsPerFling = 6, magneticPolicy = policy)
            val result =
                host.release(562.4954f, behavior = snap) { call ->
                    if (call == 1) {
                        host.rows = host.rows.toMutableList().apply { add(38, removeAt(42)) }
                        host.measure()
                    }
                }
            result.assertMonotone()
        }
    }

    @Test
    fun delayedLandingPreservesTheReleaseFraction() {
        Host(Kind.LIST).use { host ->
            host.show()
            host.release(1048.4305f, frames = FrameClock(1_000_000_000L))
            host.assertEdge(43, -48)
            assertEquals(0.25, host.state.scrollEngine.fraction, 0.001)
            assertEquals(-1.25f, host.state.dispatchRawDelta(-1.25f), 0f)
            host.assertEdge(43, -49)
        }
    }

    @Test
    fun aMeasuredKeyCanMoveDuringTheSpring() {
        assertReorderedKey(callToMove = 7, frames = FrameClock(16_666_667L))
    }

    @Test
    fun delayedFrameFindsAKeyThatMovedBeforeMeasurement() {
        assertReorderedKey(callToMove = 1, frames = FrameClock(1_000_000_000L))
    }

    private fun assertReorderedKey(
        callToMove: Int,
        frames: FrameClock,
    ) {
        Host(Kind.LIST).use { host ->
            host.estimates = Estimates().apply { value = 32 }
            host.show()
            val result =
                host.release(562.4954f, frames = frames) { call ->
                    if (call == callToMove) {
                        host.rows = host.rows.toMutableList().apply { add(44, removeAt(42)) }
                        host.measure()
                    }
                }
            result.assertMonotone()
            host.assertEdge(44, -48)
            assertEquals(142L, host.rows[44])
        }
    }

    @Test
    fun aMeasuredTargetCanGrowDuringTheSpring() {
        Host(Kind.LIST).use { host ->
            host.estimates = Estimates().apply { value = 32 }
            host.show()
            host.release(562.4954f) { call ->
                if (call == 7) {
                    host.extent = 40
                    host.measure()
                }
            }
            host.assertEdge(42, -40)
        }
    }

    @Test
    fun cancellationPreventsMoreInputInTheSameFrame() {
        Host(Kind.LIST).use { host ->
            host.show()
            val fling = ParchmentSnapFlingBehavior(host.state, maxCellsPerFling = 6)
            var calls = 0
            runBlocking(noMotion) {
                launch {
                    val gesture = this
                    host.state.scroll {
                        val child = this
                        val recording =
                            object : ScrollScope {
                                override fun scrollBy(pixels: Float): Float {
                                    calls++
                                    gesture.cancel()
                                    return child.scrollBy(pixels)
                                }
                            }
                        with(fling) { recording.performFling(1048.4305f) }
                    }
                }.join()
            }
            assertEquals(1, calls)
        }
    }

    private fun Host.show(
        start: Int = 35,
        count: Int = 80,
        drag: Float = 47.25f,
    ) {
        extent = 24
        size = 120
        load(List(count) { it + 100L })
        jump(start, 0)
        assertEquals(drag, state.dispatchRawDelta(drag), 0f)
    }

    private data class Result(
        val positions: List<Int>,
        val impact: Float,
        val reverseRequests: Float,
    ) {
        fun assertMonotone() {
            assertEquals(0f, reverseRequests, 0f)
            val ticks = listOf(0) + positions
            assertTrue("Reversed across ticks $ticks", ticks.zipWithNext().all { (a, b) -> a <= b })
        }
    }

    private fun Host.release(
        speed: Float,
        frames: FrameClock = FrameClock(16_666_667L),
        behavior: ParchmentSnapFlingBehavior = ParchmentSnapFlingBehavior(state, maxCellsPerFling = 6),
        beforeStep: (Int) -> Unit = {},
    ): Result {
        var calls = 0
        var impact = Float.NaN
        var reverseRequests = 0f
        val samples = linkedMapOf<Int, Int>()

        fun read() = state.firstVisibleItemIndex * 24 + state.firstVisibleItemScrollOffset
        val origin = read()
        runBlocking(if (frames.reduced) frames + noMotion else frames) {
            state.scroll {
                val child = this
                val recording =
                    object : ScrollScope {
                        override fun scrollBy(pixels: Float): Float {
                            beforeStep(++calls)
                            if (pixels < 0f) reverseRequests += pixels
                            val taken = if (frames.reduced && pixels < 0f) pixels else child.scrollBy(pixels)
                            samples[frames.number] = read() - origin
                            return taken
                        }
                    }
                with(behavior) { impact = recording.performFling(speed) }
            }
        }
        return Result(samples.values.toList(), impact, reverseRequests)
    }

    private class FrameClock(
        private val secondFrame: Long,
    ) : MonotonicFrameClock {
        private var now = 0L
        var number = 0
        val reduced = secondFrame == 0L

        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            now += if (++number == 2) secondFrame else 16_666_667L
            return onFrame(now)
        }
    }
}
