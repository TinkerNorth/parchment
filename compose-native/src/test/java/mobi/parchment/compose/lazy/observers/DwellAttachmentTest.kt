// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentPlaybackEligibility
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentViewabilityConfig
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType.ENTERED
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType.EXITED
import mobi.parchment.compose.lazy.ParchmentViewabilityTracker
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.rememberParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.rememberParchmentViewabilityTracker
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.DwellLifecycleHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class DwellAttachmentTest : DwellLifecycleHarness() {
    @Test
    fun losingOnlyTheLayoutFlushesBothObserversAndRemountNeedsANewMeasurement() {
        val current = mutableStateOf<ListLayoutController?>(controller())
        val events = mutableListOf<ParchmentViewabilityEventType>()
        lateinit var view: ParchmentViewabilityTracker
        bind {
            current.value?.let { FocusNav.BindResolver(state, it) }
            focus = rememberParchmentPlaybackFocusState(state, ParchmentPlaybackFocusConfig(dwellMillis = 20L))
            val config = ParchmentViewabilityConfig(impressionDwellMillis = 20L)
            view = rememberParchmentViewabilityTracker(state, config) { events.add(it.type) }
        }
        val saved = view.visibleKeys
        val before = state.layoutInfo
        advance(10L)
        current.value = null
        advance()
        assertNull(state.targetResolver)
        advance(40L)
        assertIdle()
        assertTrue(view.visibleKeys.isEmpty())
        assertEquals(List(5) { ENTERED } + List(5) { EXITED }, events)
        assertEquals((10_000L..10_004L).toSet(), saved)
        assertSame(before, state.layoutInfo)
        current.value = controller()
        advance()
        advance(40L)
        assertIdle()
        assertTrue(view.visibleKeys.isEmpty())
        state.applyMeasureResult(playbackFrame(), 500, 0, null)
        advance()
        assertEquals(saved, view.visibleKeys)
        advance(19L)
        assertNull(focus.activePlaybackKey)
        assertEquals(0, view.committedImpressionCount)
        advance(1L)
        assertEquals(10_002L, focus.activePlaybackKey)
        assertEquals(5, view.committedImpressionCount)
    }

    @Test
    fun equalWindowInTheSameFrameFollowsTheReplacementControllerWithoutReopeningVisibleKeys() {
        val old = mutableStateOf(10_005L)
        val next = mutableStateOf(20_005L)
        val first = controller(old)
        val second = controller(next)
        val selected = mutableStateOf(first)
        val events = mutableListOf<ParchmentViewabilityEventType>()
        var calls = 0
        val filter =
            ParchmentPlaybackEligibility { _, key ->
                calls++
                key == 10_002L || key == 10_005L || key == 10_006L
            }
        bind {
            FocusNav.BindResolver(state, selected.value)
            SideEffect { state.applyMeasureResult(playbackFrame(), 500, 0, null) }
            focus = rememberParchmentPlaybackFocusState(state, ParchmentPlaybackFocusConfig(dwellMillis = 0L), filter)
            rememberParchmentViewabilityTracker(state) { events.add(it.type) }
        }
        assertEquals(10_005L, focus.upcomingPlaybackKey)
        selected.value = second
        advance()
        assertSame(second, state.targetResolver)
        assertEquals(20_005L, second.activeSnapshot.idAt(505))
        assertEquals(10_006L, focus.upcomingPlaybackKey)
        val before = calls
        old.value = 30_005L
        advance()
        assertEquals(before, calls)
        next.value = 10_005L
        advance()
        assertEquals(10_005L, focus.upcomingPlaybackKey)
        assertEquals(List(5) { ENTERED }, events)
    }

    @Test
    fun detachedHostRemainsIdleThroughReentrantStopRestartAndDisposal() {
        val current = mutableStateOf<ListLayoutController?>(controller())
        val events = mutableListOf<ParchmentViewabilityEventType>()
        bind {
            current.value?.let { FocusNav.BindResolver(state, it) }
            focus = rememberParchmentPlaybackFocusState(state, ParchmentPlaybackFocusConfig(dwellMillis = 0L))
            rememberParchmentViewabilityTracker(state) {
                events.add(it.type)
                if (events.size == 6 && it.type == EXITED) {
                    stop()
                    restart()
                }
            }
        }
        state.detach(Any())
        advance()
        assertEquals(10_002L, focus.activePlaybackKey)
        current.value = null
        advance()
        advance(500L)
        assertIdle()
        composition.dispose()
        assertEquals(List(5) { ENTERED } + List(5) { EXITED }, events)
    }

    @Test
    fun abandonedRemeasureCannotReactivateARemountedHost() {
        val first = controller()
        val second = controller()
        state.attach(first, first)
        playback()
        state.detach(first)
        first.dispose()
        advance()
        state.attach(second, second)
        try {
            val abandoned = Snapshot.takeMutableSnapshot()
            try {
                abandoned.enter { state.applyMeasureResult(playbackFrame(), 500, 0, null) }
            } finally {
                abandoned.dispose()
            }
            advance()
            assertIdle()
            Snapshot.withMutableSnapshot { state.applyMeasureResult(playbackFrame(), 500, 0, null) }
            advance()
            assertEquals(10_002L, focus.activePlaybackKey)
        } finally {
            state.detach(second)
            second.dispose()
        }
    }

    @Test
    fun detachedHistoryRetainsScrollRestorationAndAcceptsPendingCommands() {
        val host = controller()
        val anchor = ParchmentAnchor(itemId = 10_000L, position = 500, edgeFromPadding = -11)
        state.attach(host, host)
        state.scrollEngine.updateBounds(100_000L)
        state.scrollEngine.jumpTo(5_011L)
        state.applyMeasureResult(playbackFrame(top = -11), 500, 11, anchor)
        playback()
        state.detach(host)
        host.dispose()
        advance()
        assertIdle()
        val restored = roundTrip()
        assertEquals(anchor, restored.anchor)
        assertEquals(5_011L, restored.scrollOffsetPixels)
        assertEquals(500, restored.firstVisibleItemIndex)
        assertEquals(11, restored.firstVisibleItemScrollOffset)

        runBlocking { state.scrollToItem(620, -13) }
        advance()
        assertIdle()
        val queued = roundTrip()
        assertEquals(620, queued.firstVisibleItemIndex)
        assertEquals(-13, queued.firstVisibleItemScrollOffset)
        assertEquals(620, queued.pendingTarget?.index)
        assertNull(queued.anchor)
    }

    private fun roundTrip(): ParchmentState {
        val bundle = with(ParchmentState.Saver) { AlwaysAllowSaverScope.save(state) }
        return checkNotNull(ParchmentState.Saver.restore(checkNotNull(bundle)))
    }

    private fun controller(offscreen: State<Long> = mutableStateOf(10_005L)): ListLayoutController {
        val pins = StickyPinTracker()
        val provider =
            derivedStateOf {
                val next = offscreen.value
                ListItemProvider.collect(pins) {
                    items(count = 1_000, key = { if (it == 505) next else 9_500L + it }) { _ -> }
                }
            }
        return ListLayoutController(state, provider, pins, scope, null)
    }
}
