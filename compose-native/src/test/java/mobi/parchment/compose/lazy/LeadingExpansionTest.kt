// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.NavigationRestoreTest.Host
import mobi.parchment.compose.lazy.NavigationRestoreTest.Kind
import mobi.parchment.compose.lazy.internal.core.observeScroll
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class LeadingExpansionTest {
    private val ids = List(240) { it.toLong() }
    private val lists = listOf(Kind.LIST, Kind.SHELF)

    @Test
    fun removingClippingFillsThePaddingOnTheFirstMeasure() {
        for (kind in lists) {
            Host(kind).use { host ->
                host.padding = leadingPadding(kind)
                host.clip = true
                host.openAt(168)
                host.assertEdge(115, -48)
                host.clip = false
                host.checkExpansion(0)
            }
        }
    }

    @Test
    fun addingLeadingPaddingFillsEveryNewlyExposedRow() {
        for (kind in lists + Kind.GRID) {
            Host(kind).use { host ->
                host.openAt(120)
                host.padding = leadingPadding(kind)
                host.size = 168
                host.checkExpansion(0)
            }
        }
    }

    @Test
    fun increasingOverscanIncludesAllPrecedingCandidatesImmediately() {
        for (kind in lists) {
            Host(kind).use { host ->
                host.openAt(120)
                assertEquals(0.25f, host.state.dispatchRawDelta(0.25f), 0f)
                host.state.candidateOverscanPx = 48
                host.checkExpansion(48)
                assertEquals(0.25, host.state.scrollEngine.fraction, 0.0)
            }
        }
    }

    @Test
    fun overscanGrowthBeforeTheNextDragKeepsTheWindowAligned() {
        for (kind in lists) {
            checkDrag(kind, 1, 48)
            checkDrag(kind, 24, 48)
            checkDrag(kind, 47, 48)
            checkDrag(kind, 120, 240)
        }
    }

    @Test
    fun overscanGrowthRevealsTheShortTailBeforeAcceptingInput() {
        for (kind in lists) {
            checkShortTail(kind, 24f)
            checkShortTail(kind, 47f)
        }
    }

    @Test
    fun aLargerViewportFillsTheLeadingEdgeAtAndNearTheEnd() {
        for (kind in lists + Kind.GRID) {
            checkViewportGrowth(kind, 120)
            checkViewportGrowth(kind, 121)
        }
    }

    private fun checkDrag(
        kind: Kind,
        pixels: Int,
        margin: Int,
    ) {
        Host(kind).use { host ->
            host.openAt(120)
            host.state.candidateOverscanPx = margin
            assertEquals(pixels.toFloat(), host.state.dispatchRawDelta(pixels.toFloat()), 0f)
            val row = 115 + pixels / 24
            val clipped = pixels % 24
            host.assertEdge(row, clipped)
            host.assertEdge(row - margin / 24, margin + clipped)
            host.assertStable()
        }
    }

    private fun checkShortTail(
        kind: Kind,
        pixels: Float,
    ) {
        Host(kind).use { host ->
            host.openAt(120, 121)
            host.state.candidateOverscanPx = 48
            val events = mutableListOf<Long>()
            val subscription = host.state.scrollEngine.observeScroll(events::add)
            assertEquals(24f, host.state.dispatchRawDelta(pixels), 0f)
            subscription.dispose()
            assertEquals(listOf(24L), events)
            host.assertEdge(114, 48)
            host.assertEdge(116, 0)
            host.assertEdge(120, -96)
        }
    }

    private fun checkViewportGrowth(
        kind: Kind,
        count: Int,
    ) {
        Host(kind).use { host ->
            host.openAt(120, count)
            val events = mutableListOf<Long>()
            val subscription = host.state.scrollEngine.observeScroll(events::add)
            host.size = 168
            host.measure()
            host.assertEdge(count - 7, 0)
            host.assertEdge(count - 1, -144)
            host.assertStable()
            subscription.dispose()
            assertEquals(emptyList<Long>(), events)
        }
    }

    @Test
    fun growingDuringTheDragMeasureKeepsThePublishedPixel() {
        for (kind in listOf(Kind.LIST, Kind.SHELF, Kind.GRID)) {
            checkResizeDrag(kind, 0, 1)
            checkResizeDrag(kind, 0, 23)
            checkResizeDrag(kind, 23, -1)
            checkResizeDrag(kind, 23, -23)
        }
    }

    private fun checkResizeDrag(
        kind: Kind,
        offset: Int,
        pixels: Int,
    ) {
        Host(kind).use { host ->
            host.size = 120
            host.extent = 24
            host.load(List(240) { it.toLong() })
            host.jump(115, offset)
            val events = mutableListOf<Long>()
            val engine = host.state.scrollEngine
            val subscription = engine.observeScroll(events::add)
            engine.onRemeasurementAvailable(
                object : Remeasurement {
                    override fun forceRemeasure() {
                        host.size = 168
                        host.measure()
                    }
                },
            )
            assertEquals(pixels.toFloat(), host.state.dispatchRawDelta(pixels.toFloat()), 0f)
            subscription.dispose()
            assertEquals(listOf(pixels.toLong()), events)
            host.assertEdge(115, offset + pixels)
            host.measure()
            host.assertEdge(115, offset + pixels)
        }
    }

    private fun leadingPadding(kind: Kind): PaddingValues =
        if (kind == Kind.SHELF) PaddingValues(start = 48.dp) else PaddingValues(top = 48.dp)

    private fun Host.openAt(
        viewport: Int,
        count: Int = ids.size,
    ) {
        size = viewport
        extent = 24
        load(ids.take(count))
        jump(115, 0)
    }

    private fun Host.checkExpansion(offset: Int) {
        val events = mutableListOf<Long>()
        val subscription = state.scrollEngine.observeScroll(events::add)
        measure()
        assertEdge(113, offset)
        assertEdge(115, offset - 48)
        assertStable()
        subscription.dispose()
        assertEquals(emptyList<Long>(), events)
    }

    private fun Host.assertStable() {
        val first = state.layoutInfo.visibleItemsInfo
        measure()
        assertEquals(first, state.layoutInfo.visibleItemsInfo)
    }
}
