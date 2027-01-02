// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.internal.core.observeScroll
import mobi.parchment.compose.lazy.state.NavigationRestoreTest.Host
import mobi.parchment.compose.lazy.state.NavigationRestoreTest.Kind
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.roundToInt

internal class CrossAxisDragTest {
    private val layouts = listOf(Kind.LIST, Kind.SHELF, Kind.GRID)
    private val ids = List(240) { it.toLong() }

    @Test
    fun resizingAcrossTheScrollAxisPreservesTheFirstDragInBothDirections() {
        for (kind in layouts) {
            checkMotion(kind, 1f)
            checkMotion(kind, -1f)
            checkMotion(kind, 23.25f)
            checkMotion(kind, -23.25f)
        }
    }

    @Test
    fun aFullViewportStepAlsoStartsAtTheSavedEdge() {
        for (kind in layouts) {
            checkMotion(kind, 120f)
            checkMotion(kind, -120f)
        }
    }

    @Test
    fun aShortTailLimitsTheMovementPublishedDuringTheResize() {
        for (kind in layouts) {
            checkMotion(kind, 120f, count = 121, expected = 24f)
        }
    }

    @Test
    fun theLastPixelIsNotPublishedWhenNarrowerRowsRemoveItDuringResize() {
        for (kind in layouts) {
            Host(kind).use { host ->
                host.extent = 24
                host.size = 120
                host.load(ids.take(121))
                host.jump(115, 23)
                val engine = host.state.scrollEngine
                assertEquals(1L, engine.maximum - engine.offset)
                val resize = createResize(host, kind != Kind.SHELF)
                engine.onRemeasurementAvailable(resize)
                host.extent = 12
                val events = mutableListOf<Long>()
                val subscription = engine.observeScroll(events::add)
                assertEquals(0f, host.state.dispatchRawDelta(1f), 0f)
                subscription.dispose()
                assertEquals(emptyList<Long>(), events)
                assertEquals(0L, engine.lastConsumedPixels)
                host.assertEdge(111, 0)
                host.assertEdge(120, -108)
                resize.forceRemeasure()
                host.assertEdge(111, 0)
            }
        }
    }

    @Test
    fun twoUnmeasuredRowsCanFitWhenTheResizeHalvesEveryHeight() {
        withResizedTail { host ->
            host.extent = 12
            val engine = host.state.scrollEngine
            val events = mutableListOf<Long>()
            val subscription = engine.observeScroll(events::add)
            assertEquals(0f, host.state.dispatchRawDelta(1f), 0f)
            subscription.dispose()
            assertEquals(emptyList<Long>(), events)
            assertEquals(0L, engine.lastConsumedPixels)
            host.assertEdge(112, 0)
            host.assertEdge(121, -108)
        }
    }

    @Test
    fun anAcceptedPixelPublishesAfterTheNewBoundsAreAvailable() {
        withResizedTail { host ->
            val engine = host.state.scrollEngine
            val events = mutableListOf<Long>()
            var publishedMaximum = -1L
            val subscription =
                engine.observeScroll {
                    events.add(it)
                    publishedMaximum = engine.maximum
                    val size = host.state.layoutInfo.viewportSize
                    assertEquals(168, maxOf(size.width, size.height))
                    host.assertEdge(115, 1)
                }
            assertEquals(1f, host.state.dispatchRawDelta(1f), 0f)
            subscription.dispose()
            assertEquals(listOf(1L), events)
            assertEquals(engine.maximum, publishedMaximum)
            host.assertEdge(115, 1)
        }
    }

    private fun withResizedTail(check: (Host) -> Unit) {
        for (kind in layouts) {
            Host(kind).use { host ->
                host.extent = 24
                host.size = 120
                host.load(ids.take(122))
                host.jump(115, 0)
                val resize = createResize(host, kind != Kind.SHELF)
                host.state.scrollEngine.onRemeasurementAvailable(resize)
                check(host)
                assertEquals(1, resize.remeasureCount)
                val first = host.state.layoutInfo.visibleItemsInfo
                resize.forceRemeasure()
                assertEquals(first, host.state.layoutInfo.visibleItemsInfo)
            }
        }
    }

    private fun checkMotion(
        kind: Kind,
        request: Float,
        count: Int = ids.size,
        expected: Float = request,
    ) {
        Host(kind).use { host ->
            host.size = 120
            host.extent = 24
            host.load(ids.take(count))
            host.jump(115, 0)
            val resize = createResize(host, kind != Kind.SHELF)
            val engine = host.state.scrollEngine
            engine.onRemeasurementAvailable(resize)
            val events = mutableListOf<Long>()
            val subscription = engine.observeScroll(events::add)
            var consumed = 0f
            runBlocking { host.state.scroll { consumed = scrollBy(request) } }
            subscription.dispose()
            val pixels = expected.roundToInt()
            assertEquals(expected, consumed, 0f)
            assertEquals(listOf(pixels.toLong()), events)
            assertEquals((expected - pixels).toDouble(), engine.fraction, 0.0)
            assertEquals(1, resize.remeasureCount)
            val index = 115 + Math.floorDiv(pixels, 24)
            host.assertEdge(index, Math.floorMod(pixels, 24))
            resize.forceRemeasure()
            host.assertEdge(index, Math.floorMod(pixels, 24))
        }
    }

    private fun createResize(
        host: Host,
        vertical: Boolean,
    ): FakeRemeasurement {
        val scope = createCircularAxisMeasureScope(host.direction, vertical) { host.extent }
        val bounds = if (vertical) Constraints.fixed(168, 120) else Constraints.fixed(120, 168)
        return FakeRemeasurement {
            with(host.controller) { scope.measure(bounds) }.placeChildren()
        }
    }
}
