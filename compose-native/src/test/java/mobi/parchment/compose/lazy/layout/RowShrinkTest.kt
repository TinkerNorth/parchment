// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.internal.core.observeScroll
import mobi.parchment.compose.lazy.internal.focus.ItemElement
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal class RowShrinkTest {
    @Test
    fun shrinkingTheLeadingRowPlacesEveryExposedPredecessorImmediately() {
        for (axis in Orientation.entries) {
            for (reverse in listOf(false, true)) {
                checkShrink(axis, reverse, 41.25f, 17)
                checkShrink(axis, reverse, 93.25f, 21)
            }
        }
    }

    private fun checkShrink(
        axis: Orientation,
        reverse: Boolean,
        drag: Float,
        hidden: Int,
    ) {
        ShrinkHost(spec(axis), reverse).use { host ->
            host.jumpAndDrag(40, drag)
            host.pin(39)
            host.small = true
            host.forceRemeasure()
            assertEquals(39, host.state.firstVisibleItemIndex)
            assertEquals(hidden, host.state.firstVisibleItemScrollOffset)
            host.assertRow(39, -hidden)
            host.assertRow(40, 24 - hidden)
            host.assertRow(42, 72 - hidden)
            host.assertStable()
            assertEquals(0.375f, host.state.dispatchRawDelta(0.375f), 0f)
            host.assertRow(39, -hidden - 1)
        }
    }

    @Test
    fun aDragDuringShrinkPublishesOnlyTheInputAndKeepsItsFraction() {
        ShrinkHost(spec()).use { host ->
            host.jumpAndDrag(40, 93.25f)
            val events = mutableListOf<Long>()
            val observer = host.state.scrollEngine.observeScroll { events.add(it) }
            host.small = true
            assertEquals(1.375f, host.state.dispatchRawDelta(1.375f), 0f)
            host.assertRow(39, -23)
            host.assertRow(42, 49)
            host.assertStable()
            observer.dispose()
            assertEquals(listOf(2L), events)
            assertEquals(-0.375, host.state.scrollEngine.fraction, 0.0)
        }
    }

    @Test
    fun aMissingSumDuringBackfillKeepsTheSameReadingEdge() {
        val estimates =
            object : ParchmentItemExtentProvider {
                override fun getItemExtent(
                    position: Int,
                    vertical: Boolean,
                ): Int = 32

                override fun getItemExtentPrefix(
                    count: Int,
                    vertical: Boolean,
                ): Long = if (count == 39) -1L else 72L * count
            }
        ShrinkHost(spec(estimates = estimates)).use { host ->
            host.jumpAndDrag(40, 93.25f)
            assertTrue(host.usesPrefix)
            host.small = true
            host.forceRemeasure()
            assertFalse(host.usesPrefix)
            host.assertRow(39, -21)
            host.assertRow(42, 51)
            host.assertStable()
        }
    }

    @Test
    fun aShorterTailBackfillsBeforePlacingAlreadyMeasuredRows() {
        ShrinkHost(spec(count = 47)).use { host ->
            host.jumpAndDrag(40, 93.25f)
            host.small = true
            host.forceRemeasure()
            host.assertRow(33, 0)
            host.assertRow(46, 336)
            assertFalse(host.state.canScrollForward)
            host.assertStable()
        }
    }

    @Test
    fun spacingPaddingAndOverscanRemainCovered() {
        val spec = CircularListHarnessSpec(100, Orientation.Vertical, false, 6, PaddingValues(8.dp)) { _, _ -> 72 }
        ShrinkHost(spec).use { host ->
            host.state.candidateOverscanPx = 5
            host.jumpAndDrag(40, 93.25f)
            host.small = true
            host.forceRemeasure()
            host.assertRow(39, -19)
            host.assertRow(40, 11)
            host.assertRow(42, 71)
            host.assertStable()
        }
    }

    @Test
    fun aGiantRowCollapsingToOnePixelOnlyMeasuresTheExposedWindow() {
        ShrinkHost(spec(count = 50_000), original = 50_000, compact = 1).use { host ->
            host.jumpAndDrag(48_000, 41.25f)
            host.small = true
            host.forceRemeasure()
            assertTrue(host.measured.size <= 360)
            val items = host.state.layoutInfo.visibleItemsInfo
            assertEquals(360, items.size)
            assertEquals(0, items.first().offset.y)
            assertEquals(359, items.last().offset.y)
            host.assertStable()
        }
    }

    private fun spec(
        axis: Orientation = Orientation.Vertical,
        count: Int = 100,
        estimates: ParchmentItemExtentProvider = ParchmentItemExtentProvider { _, _ -> 72 },
    ) = CircularListHarnessSpec(count, axis, false, extentProvider = estimates)
}

private class ShrinkHost(
    spec: CircularListHarnessSpec,
    private val reverse: Boolean = false,
    original: Int = 72,
    compact: Int = 24,
) : Remeasurement,
    AutoCloseable {
    private val host = createCircularListHarness(spec, reverseLayout = reverse)
    private val vertical = spec.orientation == Orientation.Vertical
    val state = host.state
    val measured = mutableListOf<Int>()
    var small = false
    val usesPrefix get() = checkNotNull(host.controller.currentExtentSurface).usesPrefix
    private val scope =
        createCircularAxisMeasureScope(LayoutDirection.Rtl, vertical) {
            measured.add(it)
            when {
                !small -> original
                it == 42 -> 48
                else -> compact
            }
        }

    init {
        state.scrollEngine.onRemeasurementAvailable(this)
        forceRemeasure()
    }

    fun jumpAndDrag(
        index: Int,
        drag: Float,
    ) {
        runBlocking { state.scrollToItem(index) }
        assertEquals(drag, state.dispatchRawDelta(drag), 0f)
    }

    fun pin(index: Int) {
        val key = 100L + index
        val node = ItemElement(host.controller, key, index, null).create()
        state.focusMemory.setRestorationEnabled(true)
        state.focusMemory.onFocusChanged(key, node, true)
        state.focusMemory.onFocusChanged(key, node, false)
    }

    override fun forceRemeasure() {
        measured.clear()
        host.measure(scope, Constraints.fixed(360, 360))
        assertEquals(measured.distinct(), measured)
    }

    fun assertRow(
        index: Int,
        expected: Int,
    ) {
        val row = state.layoutInfo.visibleItemsInfo.single { it.index == index }
        val coordinate = if (vertical) row.offset.y else row.offset.x
        val extent = if (vertical) row.size.height else row.size.width
        assertEquals(expected, if (reverse xor !vertical) 360 - coordinate - extent else coordinate)
    }

    fun assertStable() {
        val layout = state.layoutInfo
        val anchor = state.anchor
        forceRemeasure()
        assertEquals(layout, state.layoutInfo)
        assertEquals(anchor, state.anchor)
    }

    override fun close() = host.close()
}
