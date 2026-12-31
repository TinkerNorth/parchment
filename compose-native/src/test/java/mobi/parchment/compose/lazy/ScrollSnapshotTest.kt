// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.ui.layout.Remeasurement
import kotlinx.coroutines.runBlocking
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
internal class ScrollSnapshotTest {
    private val ids = List(240) { 100L + it }

    @Test
    fun followingAnAppendKeepsTheFirstBackwardDragAndOnlyReportsItsDistance() {
        for (kind in listOf(Kind.LIST, Kind.SHELF)) {
            Host(kind, ParchmentState(ids.lastIndex)).use { host ->
                host.size = 256
                host.extent = 48
                host.followTail = 48
                host.load(ids)
                host.assertEdge(ids.lastIndex, -208)
                val events = mutableListOf<Long>()
                val subscription = host.state.scrollEngine.observeScroll(events::add)
                host.rows = ids + (340L until 346L)
                assertEquals(-1f, host.state.dispatchRawDelta(-1f), 0f)
                host.assertEdge(240, 31)
                host.assertEdge(245, -209)
                host.measure()
                host.assertEdge(240, 31)
                assertEquals(1f, host.state.dispatchRawDelta(2f), 0f)
                host.assertEdge(240, 32)
                host.assertEdge(245, -208)
                subscription.dispose()
                assertEquals(listOf(-1L, 1L), events)
            }
        }
    }

    @Test
    fun trimAndPrependKeepTheFirstDragRelativeToTheSurvivingKey() {
        for (added in listOf(0, 10)) {
            withLayouts {
                rows = if (added == 0) ids.take(188) else List(added) { it.toLong() } + ids
                val events = mutableListOf<Long>()
                val subscription = state.scrollEngine.observeScroll(events::add)
                var consumed = 0f
                runBlocking { state.scroll { consumed = scrollBy(-120.25f) } }
                subscription.dispose()
                assertEquals(-120.25f, consumed, 0f)
                assertEquals(listOf(-120L), events)
                assertEquals(-0.25, state.scrollEngine.fraction, 0.0)
                assertEdge(110 + added, 0)
                assertEdge(114 + added, -96)
                measure()
                assertEdge(110 + added, 0)
            }
        }
    }

    @Test
    fun shorterTailLimitsTheFirstDragAndPublishesOnlyAvailableTravel() {
        withLayouts {
            rows = ids.take(123)
            val events = mutableListOf<Long>()
            val subscription = state.scrollEngine.observeScroll(events::add)
            assertEquals(72f, state.dispatchRawDelta(120f), 0f)
            subscription.dispose()
            assertEquals(listOf(72L), events)
            assertEdge(118, 0)
            assertEdge(122, -96)
            assertEquals(0f, state.dispatchRawDelta(1f), 0f)
        }
    }

    @Test
    fun unmeasuredEditsRejectInputWithoutReplayingItOnResume() {
        withLayouts {
            rows = ids.take(188)
            defer = true
            assertEquals(0f, state.dispatchRawDelta(-24.25f), 0f)
            defer = false
            measure()
            assertEdge(115, 0)
            assertEquals(0.0, state.scrollEngine.fraction, 0.0)
            rows = emptyList()
            assertEquals(0f, state.dispatchRawDelta(-24f), 0f)
            assertEquals(0L, state.scrollOffsetPixels)
        }
    }

    @Test
    fun invalidatingTheSnapshotDuringRefreshStopsAfterOneAttempt() {
        withLayouts {
            val original = this
            var attempts = 0
            rows = ids.take(188)
            state.scrollEngine.onRemeasurementAvailable(
                object : Remeasurement {
                    override fun forceRemeasure() {
                        attempts++
                        original.measure()
                        original.rows = ids.take(180)
                    }
                },
            )
            assertEquals(0f, state.dispatchRawDelta(-24f), 0f)
            assertEquals(1, attempts)
            state.scrollEngine.onRemeasurementAvailable(original)
            assertEquals(-24f, state.dispatchRawDelta(-24f), 0f)
            assertEdge(114, 0)
        }
    }

    @Test
    fun refreshCannotRecursivelyAcceptAnotherDrag() {
        withLayouts {
            val original = this
            var nested = Float.NaN
            var first = true
            rows = ids.take(188)
            state.scrollEngine.onRemeasurementAvailable(
                object : Remeasurement {
                    override fun forceRemeasure() {
                        if (first) {
                            first = false
                            nested = state.dispatchRawDelta(1f)
                        }
                        original.measure()
                    }
                },
            )
            assertEquals(-24f, state.dispatchRawDelta(-24f), 0f)
            assertEquals(0f, nested, 0f)
            assertEdge(114, 0)
        }
    }

    @Test
    fun unchangedDataKeepsTheSingleMeasureAndFractionalFastPaths() {
        withLayouts {
            val initial = requests
            assertEquals(0.25f, state.dispatchRawDelta(0.25f), 0f)
            assertEquals(initial, requests)
            assertEquals(1f, state.dispatchRawDelta(1f), 0f)
            assertEquals(initial + 1, requests)
            assertEdge(115, 1)
        }
    }

    @Test
    fun aNewEstimateGenerationMovesFromTheLastMeasuredKey() {
        for (kind in listOf(Kind.LIST, Kind.SHELF)) {
            Host(kind).use { host ->
                val provider = NavigationRestoreTest.Estimates()
                host.estimates = provider
                host.load(ids)
                host.jump(115, 0)
                host.extent = 144
                provider.value = host.extent
                val events = mutableListOf<Long>()
                val subscription = host.state.scrollEngine.observeScroll(events::add)
                assertEquals(-144.25f, host.state.dispatchRawDelta(-144.25f), 0f)
                subscription.dispose()
                assertEquals(listOf(-144L), events)
                host.assertEdge(114, 0)
                assertEquals(-0.25, host.state.scrollEngine.fraction, 0.0)
                host.measure()
                host.assertEdge(114, 0)
            }
        }
    }

    @Test
    fun anEstimateReadThatReplacesTheScrollRejectsTheOriginalMovement() {
        Host(Kind.LIST).use { host ->
            val provider = NavigationRestoreTest.Estimates()
            host.estimates = provider
            host.load(ids)
            host.jump(115, 0)
            provider.onGenerationRead = {
                provider.onGenerationRead = null
                host.jump(20, 0)
            }
            assertEquals(0f, host.state.dispatchRawDelta(-96f), 0f)
            host.assertEdge(20, 0)
            assertEquals(1f, host.state.dispatchRawDelta(1f), 0f)
            host.assertEdge(20, 1)
        }
    }

    @Test
    fun aChangingGenerationStopsAfterOneRefreshAndAllowsAFreshGesture() {
        Host(Kind.SHELF).use { host ->
            val provider = NavigationRestoreTest.Estimates()
            host.estimates = provider
            host.load(ids)
            host.jump(115, 0)
            val before = host.requests
            provider.onGenerationRead = { provider.value++ }
            assertEquals(0f, host.state.dispatchRawDelta(-96f), 0f)
            assertEquals(before + 1, host.requests)
            provider.onGenerationRead = null
            assertEquals(-96f, host.state.dispatchRawDelta(-96f), 0f)
            host.assertEdge(114, 0)
        }
    }

    @Test
    fun aFailedEstimateReadLeavesNoFractionAndAllowsRetry() {
        Host(Kind.LIST).use { host ->
            val provider = NavigationRestoreTest.Estimates()
            host.estimates = provider
            host.load(ids)
            host.jump(115, 0)
            provider.onGenerationRead = { error("Estimate unavailable") }
            val failure = runCatching { host.state.dispatchRawDelta(-96.25f) }.exceptionOrNull()
            assertEquals("Estimate unavailable", failure?.message)
            provider.onGenerationRead = null
            assertEquals(0.0, host.state.scrollEngine.fraction, 0.0)
            assertEquals(-96f, host.state.dispatchRawDelta(-96f), 0f)
            host.assertEdge(114, 0)
        }
    }

    private fun withLayouts(check: Host.() -> Unit) {
        for (kind in listOf(Kind.LIST, Kind.SHELF, Kind.GRID)) {
            Host(kind).use { host ->
                host.size = 120
                host.extent = 24
                host.load(ids)
                host.jump(115, 0)
                host.check()
            }
        }
    }
}
