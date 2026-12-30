// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.ui.layout.Remeasurement
import mobi.parchment.compose.lazy.internal.core.Disposal
import mobi.parchment.compose.lazy.internal.core.SpatialScrollEngine
import mobi.parchment.compose.lazy.internal.core.observeScroll
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal class MeasuredScrollConsumptionTest {
    private val engine = SpatialScrollEngine()
    private val events = mutableListOf<Long>()
    private var clock = 1_000_000_000L
    private var onMeasure: () -> Unit = {}

    init {
        engine.updateBounds(1_000)
        engine.setOffsetSilently(100)
        engine.velocityClockNanos = { clock }
        engine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() = onMeasure()
            },
        )
        engine.consume(-10f)
        clock += 20_000_000L
        engine.forwardThreshold = 12L
        engine.observeScroll { events.add(it) }
    }

    @Test
    fun aNestedScrollFinishesTheEarlierMovementExactlyOnce() {
        onMeasure = {
            onMeasure = {}
            engine.consume(-3f)
        }
        assertEquals(20f, engine.consume(20f), 0f)
        assertEquals(listOf(20L, -3L), events)
        assertEquals(-3L, engine.lastConsumedPixels)
        assertEquals(107L, engine.offset)
        assertTrue(engine.lastScrolledBackward)
    }

    @Test
    fun aNestedJumpKeepsItsOwnDirectionAndClearsVelocity() {
        onMeasure = {
            onMeasure = {}
            engine.jumpTo(70)
        }
        assertEquals(20f, engine.consume(20f), 0f)
        assertEquals(listOf(20L, -40L), events)
        assertEquals(-40L, engine.lastConsumedPixels)
        assertTrue(engine.lastScrolledBackward)
        assertEquals(0f, engine.scrollVelocityPxPerSec, 0f)
    }

    @Test
    fun aFullyUnconsumedRequestKeepsThePreviousDirection() {
        onMeasure = {
            engine.pendingMotion?.limit(0)
            engine.updateBounds(90)
        }
        assertEquals(0f, engine.consume(20f), 0f)
        assertEquals(90L, engine.offset)
        assertEquals(0L, engine.lastConsumedPixels)
        assertTrue(engine.lastScrolledBackward)
        assertFalse(engine.lastScrolledForward)
        assertTrue(events.isEmpty())
        assertEquals(0f, engine.scrollVelocityPxPerSec, 0f)
    }

    @Test
    fun velocityUsesTheShorterDistanceAtTheOriginalTimestamp() {
        onMeasure = {
            clock += 50_000_000L
            engine.pendingMotion?.limit(5)
            engine.updateBounds(95)
        }
        assertEquals(5f, engine.consume(20f), 0f)
        assertEquals(listOf(5L), events)
        assertEquals(250f, engine.scrollVelocityPxPerSec, 0f)
    }

    @Test
    fun aSilentRebaseDoesNotAddMovementOrRestoreVelocity() {
        onMeasure = { engine.setOffsetSilently(175) }
        assertEquals(20f, engine.consume(20f), 0f)
        assertEquals(listOf(20L), events)
        assertEquals(175L, engine.offset)
        assertEquals(0f, engine.scrollVelocityPxPerSec, 0f)
    }

    @Test
    fun anObserverCanUnsubscribeAndStartAnotherMovement() {
        val subscriptions = mutableListOf<Disposal>()
        subscriptions +=
            engine.observeScroll {
                subscriptions.single().dispose()
                engine.consume(-4f)
            }
        assertEquals(20f, engine.consume(20f), 0f)
        assertEquals(listOf(20L, -4L), events)
        assertEquals(-4L, engine.lastConsumedPixels)
        assertEquals(106L, engine.offset)
    }
}
