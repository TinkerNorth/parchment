// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.layout.Remeasurement
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpatialScrollTest : Remeasurement {
    private var maximum = 4_294_967_300L
    private val scroll = SpatialScroll(::constrain)
    private var measured = -1L

    @Test
    fun absoluteOffsetsStayPreciseAndSubpixelsSurviveRemeasurement() {
        move(1f, 0f)
        scroll.onRemeasurementAvailable(this)
        scroll.update()
        assertTrue(scroll.state.canScrollForward)
        assertFalse(scroll.state.canScrollBackward)
        scroll.jump(maximum - 1)
        assertEquals(maximum - 1, measured)
        move(0.25f)
        scroll.update()
        move(1f, 0.75f)
        assertEquals(maximum, measured)
        assertFalse(scroll.state.canScrollForward)
        move(-0.25f)
        assertTrue(scroll.state.canScrollForward)
        move(-0.75f)
        assertEquals(maximum - 1, measured)
    }

    @Test
    fun shrinkingAndDetachingClampMotionImmediately() {
        scroll.onRemeasurementAvailable(this)
        scroll.jump(90)
        move(0.25f)
        maximum = 80L
        scroll.update()
        assertEquals(80L, scroll.offset)
        move(1f, 0f)
        move(-100f, -80f)
        assertEquals(0L, measured)
        scroll.detach()
        move(50f, 0f)
        assertFalse(scroll.state.canScrollForward)
        assertFalse(scroll.state.canScrollBackward)
    }

    override fun forceRemeasure() {
        scroll.update()
        measured = scroll.offset
    }

    private fun constrain(requested: Long): Long = requested.coerceIn(0L, maximum)

    private fun move(
        requested: Float,
        expected: Float = requested,
    ) {
        val consumed = runBlocking { scroll.state.scrollBy(requested) }
        assertEquals("Requested $requested", expected, consumed, 0f)
    }
}
