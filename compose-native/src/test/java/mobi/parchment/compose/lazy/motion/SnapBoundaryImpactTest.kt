// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentMagneticSnapPolicy
import mobi.parchment.compose.lazy.ParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.CriticalSpringDriver
import mobi.parchment.compose.lazy.internal.layout.CarouselFocalSnapFlingBehavior
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutController
import mobi.parchment.compose.lazy.internal.layout.MaskedCarouselItemProvider
import mobi.parchment.compose.lazy.internal.layout.projectCoastDistance
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.TestNoopRemeasurement
import mobi.parchment.compose.lazy.testing.TestStepFrameClock
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import mobi.parchment.engine.ScrollPhysicsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class SnapBoundaryImpactTest {
    @Test
    fun pageLimitedFlingReachesBothEdgesAtNaturalSplineSpeed() {
        for (velocity in listOf(-4000f, 4000f)) {
            val scope = BoundedScope(velocity, room = 20)
            val fling = ParchmentSnapFlingBehavior(scope.state, maxCellsPerFling = 1)
            val residual = runBlocking(TestStepFrameClock()) { with(fling) { scope.performFling(velocity) } }
            assertFirstFrameImpact(scope, velocity, residual)
        }
    }

    @Test
    fun delayedFrameThatFinishesTheSplineUsesDistanceAtImpact() {
        val scope = BoundedScope(4000f, room = 120)
        val fling = ParchmentSnapFlingBehavior(scope.state)
        val residual = runBlocking(TestStepFrameClock(10_000_000_000L)) { with(fling) { scope.performFling(4000f) } }
        assertEquals(2, scope.calls)
        assertEquals(impact(4000f, 120.0), residual, 0.001f)
    }

    @Test
    fun unboundedFlingStopsOnPartialFrameEvenWhenMoreThanHalfWasConsumed() {
        val scope = BoundedScope(-4000f, room = 20)
        val fling = ParchmentSnapFlingBehavior(scope.state)
        val residual = runBlocking(TestStepFrameClock()) { with(fling) { scope.performFling(-4000f) } }
        assertFirstFrameImpact(scope, -4000f, residual)
    }

    @Test
    fun reducedMotionAtEitherEdgeReturnsSplinePowerImpactEvenUnderMagneticCapture() {
        for (velocity in listOf(-4000f, 4000f)) {
            val scope = BoundedScope(velocity, room = 20)
            val policy = ParchmentMagneticSnapPolicy(5000f, 5000f)
            val fling = ParchmentSnapFlingBehavior(scope.state, maxCellsPerFling = 1, magneticPolicy = policy)
            val residual = reduced(scope, fling, velocity)
            assertEquals(impact(velocity, 20.0), residual, 0.001f)
            assertEquals(1, scope.calls)
        }
    }

    @Test
    fun reducedMotionCoastRecognizesBothSidesOfTheOldHalfDistanceCutoff() {
        for (room in listOf(20, 120)) {
            val scope = BoundedScope(1000f, room)
            val residual = reduced(scope, ParchmentSnapFlingBehavior(scope.state), 1000f)
            assertEquals(impact(1000f, room.toDouble()), residual, 0.001f)
        }
    }

    @Test
    fun fullyConsumedCoastAtAnAlignedBoundaryDoesNotTransferTheLaunchVelocityAgain() {
        val host = BoundedScope(1000f, room = 200)
        val state = host.state
        val scope =
            object : ScrollScope {
                override fun scrollBy(pixels: Float): Float {
                    state.scrollEngine.jumpTo(1000L)
                    publishPage(state, 1000)
                    return pixels
                }
            }
        val residual = reduced(scope, ParchmentSnapFlingBehavior(state), 1000f)
        assertEquals(0f, residual, 0f)
    }

    @Test
    fun secondReducedMotionSnapReportsVelocityWhenTheNewTargetHitsALimit() {
        val state = ParchmentState()
        publishPage(state, 0)
        var calls = 0
        val scope =
            object : ScrollScope {
                override fun scrollBy(pixels: Float): Float {
                    calls++
                    if (calls == 1) publishPage(state, 170)
                    return if (calls == 1) pixels else 0f
                }
            }
        val residual = reduced(scope, ParchmentSnapFlingBehavior(state), 1000f)
        assertEquals(2, calls)
        assertEquals(1000f, residual, 0f)
    }

    @Test
    fun interiorAndCircularPageLimitsKeepTheirSpringEvenOnFastFlings() {
        for (circular in listOf(false, true)) {
            val scope = BoundedScope(4000f, room = if (circular) 20 else 420)
            val fling = ParchmentSnapFlingBehavior(scope.state, maxCellsPerFling = 1, isCircular = circular)
            val residual = reduced(scope, fling, 4000f)
            assertEquals(0f, residual, 0f)
            assertEquals(20f, scope.firstRequest, 0f)
        }
    }

    @Test
    fun attachedHostIgnoresPartialParentConsumptionAndPixelRounding() {
        for (shortfall in listOf(1.5f, 150f)) {
            val host = BoundedScope(1000f, room = 800)
            val scope =
                object : ScrollScope {
                    override fun scrollBy(pixels: Float): Float {
                        if (shortfall == 1.5f) host.state.scrollEngine.jumpTo(1000)
                        return pixels - shortfall
                    }
                }
            val residual = reduced(scope, ParchmentSnapFlingBehavior(host.state), 1000f)
            assertEquals(0f, residual, 0f)
        }
    }

    @Test
    fun carouselFocalSnapHandsOffMomentumAtMeasuredLeadingAndTrailingEdges() {
        runBlocking(TestStepFrameClock()) {
            val state = ParchmentState()
            val source = PatternItemProvider.collect { items(6, key = { it.toLong() }) {} }
            val provider = mutableStateOf(MaskedCarouselItemProvider(source, RectangleShape))
            val controller = CarouselLayoutController(state, provider, this, null)
            state.scrollEngine.onRemeasurementAvailable(TestNoopRemeasurement())
            controller.sync(CarouselLayoutConfig(ParchmentCarouselPreset.FULL_SCREEN, 300, 0, 0, true))
            val measure = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 300 }
            try {
                with(controller) { measure.measure(Constraints.fixed(300, 200)) }.placeChildren()
                val fling = CarouselFocalSnapFlingBehavior(state, controller, 160f)
                for (velocity in listOf(-4000f, 4000f)) {
                    val start = if (velocity < 0f) 20L else state.scrollEngine.maximum - 20
                    state.scrollEngine.jumpTo(start)
                    val scope = RecordingScope(state)
                    val residual = with(fling) { scope.performFling(velocity) }
                    assertFirstFrameImpact(scope, velocity, residual)
                    state.scrollEngine.jumpTo(start)
                    assertEquals(impact(velocity, 20.0), reduced(scope, fling, velocity), 0.001f)
                }
            } finally {
                controller.dispose()
            }
        }
    }

    private fun assertFirstFrameImpact(
        scope: RecordingScope,
        velocity: Float,
        residual: Float,
    ) {
        val physics = ScrollPhysicsEngine()
        projectCoastDistance(physics, velocity, 160f)
        assertTrue(physics.step(CriticalSpringDriver.INITIAL_FRAME_LEAD_NANOS))
        assertEquals(physics.currentOffset().toFloat(), scope.firstRequest, 0.001f)
        assertEquals(1, scope.calls)
        assertEquals(physics.currentVelocity().toFloat(), residual, 0.001f)
    }

    private fun impact(
        velocity: Float,
        distance: Double,
    ): Float {
        val total = projectCoastDistance(ScrollPhysicsEngine(), velocity, 160f)
        return ScrollPhysicsEngine.splineImpactVelocity(velocity.toDouble(), distance, abs(total)).toFloat()
    }

    private fun reduced(
        scope: ScrollScope,
        behavior: FlingBehavior,
        velocity: Float,
    ): Float = runBlocking(NoMotion) { with(behavior) { scope.performFling(velocity) } }

    private object NoMotion : MotionDurationScale {
        override val scaleFactor: Float = 0f
    }

    private open class RecordingScope(
        val state: ParchmentState,
    ) : ScrollScope {
        var calls = 0
        var firstRequest = 0f

        override fun scrollBy(pixels: Float): Float {
            if (calls++ == 0) firstRequest = pixels
            return state.scrollEngine.consume(pixels)
        }
    }

    private class BoundedScope(
        velocity: Float,
        room: Int,
    ) : RecordingScope(ParchmentState()) {
        init {
            val start = if (velocity < 0f) room else 1000 - room
            state.scrollEngine.onRemeasurementAvailable(TestNoopRemeasurement())
            state.scrollEngine.updateBounds(1000)
            state.scrollEngine.jumpTo(start.toLong())
            publishPage(state, start)
        }
    }
}

private fun publishPage(
    state: ParchmentState,
    offset: Int,
) {
    val pages =
        List(if (offset == 1000) 1 else 2) {
            val index = offset / 100 + it
            ParchmentItemInfo(index, index.toLong(), IntOffset(0, index * 100 - offset), IntSize(100, 100))
        }
    val info = ParchmentLayoutInfo(pages, offset.toLong(), offset + 100L, 11, IntSize(100, 100), Orientation.Vertical)
    state.applyMeasureResult(info, pages.first().index, offset % 100, null)
}
