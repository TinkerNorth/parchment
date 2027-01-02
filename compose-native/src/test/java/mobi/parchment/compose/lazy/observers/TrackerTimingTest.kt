// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import android.os.Looper
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentViewabilityEvent
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType.EXITED
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType.IMPRESSION_COMMITTED
import mobi.parchment.compose.lazy.ParchmentViewabilityTracker
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.rememberParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.rememberParchmentViewabilityTracker
import mobi.parchment.compose.lazy.testing.DwellLifecycleHarness
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class TrackerTimingTest : DwellLifecycleHarness() {
    @Test
    fun aDwellWakeupBeforeTheNextFrameMustNotShortenTheVelocityInterval() {
        val scrolling = CompletableDeferred<Unit>()
        scope.launch { state.scroll { scrolling.await() } }
        bind { focus = rememberParchmentPlaybackFocusState(state) }

        fun move(offset: Int) {
            state.applyMeasureResult(playbackFrame(top = -offset), 500, offset, null)
            advance()
        }

        try {
            advance(141L)
            move(7)
            advance(9L)
            assertEquals(10_002L, focus.activePlaybackKey)
            // The timer ran at 150 ms, just before the frame at that same uptime.
            move(13)
            advance(8L)
            move(20)
            // 6 px in 9 ms then 7 px in 8 ms. Neither interval exceeds 1,500 px/s.
            assertFalse(focus.isScrollingTooFast)
            assertEquals(10_002L, focus.activePlaybackKey)

            advance(8L)
            move(40)
            assertTrue(focus.isScrollingTooFast)
            assertNull(focus.activePlaybackKey)
            advance(150L)
            assertFalse(focus.isScrollingTooFast)
            assertNull(focus.activePlaybackKey)
            advance(150L)
            assertEquals(10_002L, focus.activePlaybackKey)
        } finally {
            scrolling.complete(Unit)
        }
    }

    @Test
    fun lateWakeupCannotCommitTheReplacedWindow() {
        val impressions = mutableListOf<ParchmentViewabilityEvent>()
        lateinit var view: ParchmentViewabilityTracker
        bind {
            focus = rememberParchmentPlaybackFocusState(state)
            view =
                rememberParchmentViewabilityTracker(state) {
                    if (it.type == IMPRESSION_COMMITTED) impressions.add(it)
                }
        }

        // No owner dispatch until after both deadlines and the replacement.
        ShadowSystemClock.advanceBy(508L, TimeUnit.MILLISECONDS)
        replaceLayout()
        advance()
        assertTrue(impressions.isEmpty())
        assertNull(focus.activePlaybackKey)
        assertEquals((20_000L..20_004L).toSet(), view.visibleKeys)
        advance(149L)
        assertNull(focus.activePlaybackKey)
        advance(1L)
        assertEquals(20_002L, focus.activePlaybackKey)
        advance(349L)
        assertTrue(impressions.isEmpty())
        advance(1L)
        assertEquals(view.visibleKeys, impressions.map { it.key }.toSet())
        assertEquals(5, view.committedImpressionCount)
        assertTrue(impressions.all { it.dwellMillis == 500L })
    }

    @Test
    fun alternatingFrameGapsKeepPlaybackAndImpressionClocksIndependent() {
        val scrolling = CompletableDeferred<Unit>()
        scope.launch { state.scroll { scrolling.await() } }
        val events = mutableListOf<ParchmentViewabilityEvent>()
        var compositions = 0
        lateinit var view: ParchmentViewabilityTracker
        bind {
            focus = rememberParchmentPlaybackFocusState(state)
            view = rememberParchmentViewabilityTracker(state) { events.add(it) }
            SideEffect { compositions++ }
        }
        val initial = compositions
        val frozen = Snapshot.takeSnapshot()
        try {
            // At the default 1,500 px/s threshold, 47 px is fast over 31 ms and slow over 32.
            advance(31L)
            state.applyMeasureResult(playbackFrame(top = -47), 500, 47, null)
            advance()
            assertTrue(focus.isScrollingTooFast)
            advance(32L)
            state.applyMeasureResult(playbackFrame(top = -94), 500, 94, null)
            advance()
            assertFalse(focus.isScrollingTooFast)
            assertEquals(63L, events.single { it.type == EXITED }.dwellMillis)
            advance(149L)
            assertNull(focus.activePlaybackKey)
            advance(1L)
            assertEquals(10_003L, focus.activePlaybackKey)
            advance(286L)
            assertEquals(0, view.committedImpressionCount)
            advance(1L)
            assertEquals(4, view.committedImpressionCount)
            assertEquals((10_001L..10_004L).toSet(), view.visibleKeys)
            assertEquals(initial, compositions)
            frozen.enter {
                assertEquals((10_000L..10_004L).toSet(), view.visibleKeys)
                assertEquals(0, view.committedImpressionCount)
                assertNull(focus.activePlaybackKey)
            }
        } finally {
            frozen.dispose()
            scrolling.complete(Unit)
        }
    }

    @Test
    fun queuedReversalBeforeTheNextLayoutSampleKeepsTheOriginalDwell() {
        val events = mutableListOf<ParchmentViewabilityEvent>()
        val view = bindGrid(events)
        advance(490L)
        assertEquals(630f, state.dispatchRawDelta(630f), 0f)
        assertEquals(6, state.firstVisibleItemIndex)
        scope.launch { state.dispatchRawDelta(-630f) }

        // Drain the queued reversal before the next apply notification or timer sample.
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0L, state.scrollOffsetPixels)
        advance(9L)
        assertEquals(0, view.committedImpressionCount)
        advance(1L)
        assertEquals(24, view.committedImpressionCount)
        assertEquals((0L..23L).toList(), events.map { it.key }.sorted())
        assertTrue(events.all { it.type == IMPRESSION_COMMITTED && it.dwellMillis == 500L })
    }

    @Test
    fun reversalAfterAnInterveningSampleRestartsOnlyTheReturningKeys() {
        val events = mutableListOf<ParchmentViewabilityEvent>()
        val view = bindGrid(events)
        advance(490L)
        assertEquals(630f, state.dispatchRawDelta(630f), 0f)
        advance()
        assertEquals((6L..29L).toSet(), view.visibleKeys)
        assertEquals(-630f, state.dispatchRawDelta(-630f), 0f)
        advance()
        assertEquals((0L..23L).toSet(), view.visibleKeys)
        events.clear()
        advance(10L)
        assertEquals(18, view.committedImpressionCount)
        assertEquals((6L..23L).toList(), events.map { it.key }.sorted())
        advance(489L)
        assertEquals(18, view.committedImpressionCount)
        advance(1L)
        assertEquals(24, view.committedImpressionCount)
        assertEquals((0L..5L).toList(), events.takeLast(6).map { it.key }.sorted())
        assertTrue(events.all { it.type == IMPRESSION_COMMITTED && it.dwellMillis == 500L })
    }

    private fun bindGrid(events: MutableList<ParchmentViewabilityEvent>): ParchmentViewabilityTracker {
        val columnStarts = intArrayOf(0, 315, 630)
        val host =
            FakeRemeasurement {
                val offset = state.scrollOffsetPixels
                val first = (offset / 315L).toInt() * columnStarts.size
                val items =
                    List(24) { slot ->
                        val index = first + slot
                        val x = columnStarts[slot % columnStarts.size]
                        val position = IntOffset(x, slot / columnStarts.size * 315)
                        ParchmentItemInfo(index, index.toLong(), position, IntSize(315, 315))
                    }
                val viewport = IntSize(945, 2_520)
                val end = offset + viewport.height
                val frame = ParchmentLayoutInfo(items, offset, end, 30, viewport, Orientation.Vertical)
                state.applyMeasureResult(frame, first, 0, null)
            }
        state.scrollEngine.updateBounds(630L)
        state.scrollEngine.onRemeasurementAvailable(host)
        host.forceRemeasure()
        lateinit var view: ParchmentViewabilityTracker
        bind { view = rememberParchmentViewabilityTracker(state) { events.add(it) } }
        assertEquals((0L..23L).toSet(), view.visibleKeys)
        events.clear()
        return view
    }
}
