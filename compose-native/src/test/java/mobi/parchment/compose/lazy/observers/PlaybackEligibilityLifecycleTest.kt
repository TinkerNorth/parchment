// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentPlaybackEligibility
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.rememberParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.testing.DwellLifecycleHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class PlaybackEligibilityLifecycleTest : DwellLifecycleHarness() {
    @Test
    fun replacingIdleEligibilityUpdatesActiveAndUpcomingWithoutReplacingFocusState() {
        playback()
        val original = focus
        assertEquals(10_002L, focus.activePlaybackKey)
        assertEquals(10_003L, focus.upcomingPlaybackKey)
        eligibility.value = none
        advance()
        assertIdle()
        eligibility.value = all
        advance()
        assertEquals(10_002L, focus.activePlaybackKey)
        assertEquals(10_003L, focus.upcomingPlaybackKey)
        assertSame(original, focus)
    }

    @Test
    fun losingEligibilityBreaksDwellButAnEquivalentReplacementKeepsTheDeadline() {
        playback(dwell = 100L)
        advance(25L)
        eligibility.value = none
        advance()
        advance(50L)
        eligibility.value = all
        advance()
        advance(25L)
        assertNull(focus.activePlaybackKey)
        eligibility.value = ParchmentPlaybackEligibility { index, _ -> index >= 500 }
        advance()
        advance(74L)
        assertNull(focus.activePlaybackKey)
        advance(1L)
        assertEquals(10_002L, focus.activePlaybackKey)
    }

    @Test
    fun trackedReadsIncludeOffscreenLookaheadAndForgetObsoleteDependencies() {
        val allow = mutableStateOf(true)
        val skipFirst = mutableStateOf(false)
        val offscreen = derivedStateOf { if (skipFirst.value) 506 else 505 }
        var calls = 0
        eligibility.value =
            ParchmentPlaybackEligibility { index, _ ->
                calls++
                allow.value && (index == 502 || (index >= 505 && index == offscreen.value))
            }
        playback()
        assertEquals(505, focus.upcomingPlaybackIndex)
        skipFirst.value = true
        advance()
        assertEquals(506, focus.upcomingPlaybackIndex)
        allow.value = false
        advance()
        assertIdle()
        val before = calls
        skipFirst.value = false
        advance()
        assertEquals(before, calls)
        allow.value = true
        advance()
        assertEquals(505, focus.upcomingPlaybackIndex)
    }

    @Test
    fun replacingOnlyOffscreenKeysRescansTheCurrentListProvider() {
        val offscreen = mutableStateOf(10_005L)
        val pins = StickyPinTracker()
        val provider =
            derivedStateOf {
                val next = offscreen.value
                ListItemProvider.collect(pins) {
                    items(count = 1_000, key = { if (it == 505) next else 9_500L + it }) { _ -> }
                }
            }
        val controller = ListLayoutController(state, provider, pins, scope, null)
        state.attach(controller, controller)
        try {
            eligibility.value =
                ParchmentPlaybackEligibility { _, key ->
                    key == 10_002L || key == 10_005L || key == 10_006L
                }
            playback()
            assertEquals(10_005L, focus.upcomingPlaybackKey)
            offscreen.value = 20_005L
            state.applyMeasureResult(playbackFrame(), 500, 0, null)
            advance()
            assertEquals(20_005L, controller.activeSnapshot.idAt(505))
            assertEquals(10_002L, focus.activePlaybackKey)
            assertEquals(506, focus.upcomingPlaybackIndex)
            assertEquals(10_006L, focus.upcomingPlaybackKey)
            offscreen.value = 10_005L
            advance()
            assertEquals(10_005L, focus.upcomingPlaybackKey)
        } finally {
            state.detach(controller)
            controller.dispose()
        }
    }

    @Test
    fun backgroundApplyDuringSamplingAndPendingNotificationsStayWithTheirOwner() {
        val owner = Thread.currentThread()
        val gate = mutableStateOf(true)
        var calls = 0
        eligibility.value =
            ParchmentPlaybackEligibility { index, _ ->
                assertSame(owner, Thread.currentThread())
                val allowed = gate.value
                if (calls++ == 0) {
                    val change = FutureTask { Snapshot.withMutableSnapshot { gate.value = false } }
                    Thread(change).start()
                    change.get(5, TimeUnit.SECONDS)
                }
                allowed && index == 500
            }
        playback()
        assertIdle()
        gate.value = true
        Snapshot.sendApplyNotifications()
        stop()
        val before = calls
        advance()
        assertEquals(before, calls)
        assertIdle()
        restart()
        advance()
        assertEquals(500, focus.activePlaybackIndex)
    }

    @Test
    fun eligibilityChangesBetweenLayoutsDoNotMoveTheVelocityAnchor() {
        val scrolling = CompletableDeferred<Unit>()
        scope.launch { state.scroll { scrolling.await() } }
        playback()
        advance(9L)
        eligibility.value = none
        advance()
        assertIdle()
        advance(7L)
        state.applyMeasureResult(playbackFrame(top = 40), 500, 0, null)
        advance()
        assertTrue(focus.isScrollingTooFast)
        scrolling.complete(Unit)
    }

    @Test
    fun eligibilityChangesPreserveFastScrollDirectionAndOriginalSettleDeadline() {
        val scrolling = CompletableDeferred<Unit>()
        scope.launch { state.scroll { scrolling.await() } }
        playback()
        advance(10L)
        state.applyMeasureResult(playbackFrame(top = 40), 500, 0, null)
        advance()
        assertTrue(focus.isScrollingTooFast)
        advance(9L)
        eligibility.value = ParchmentPlaybackEligibility { index, _ -> index != 501 }
        advance()
        assertTrue(focus.isScrollingTooFast)
        assertNull(focus.activePlaybackKey)
        assertEquals(500, focus.upcomingPlaybackIndex)
        advance(70L)
        assertTrue(focus.isScrollingTooFast)
        advance(1L)
        assertFalse(focus.isScrollingTooFast)
        assertEquals(502, focus.activePlaybackIndex)
        scrolling.complete(Unit)
    }

    @Test
    fun stoppingInEligibilityAbortsTheScanAndCannotRepublishPlayback() {
        var calls = 0
        eligibility.value =
            ParchmentPlaybackEligibility { _, _ ->
                calls++
                stop()
                true
            }
        playback()
        advance(500L)
        assertIdle()
        assertEquals(1, calls)
    }

    @Test
    fun disposingInOffscreenLookaheadClearsPlaybackAndAbortsFurtherPredictions() {
        val visits = mutableListOf<Int>()
        eligibility.value =
            ParchmentPlaybackEligibility { index, _ ->
                if (index >= 505) {
                    visits.add(index)
                    composition.dispose()
                }
                index == 502 || index == 506
            }
        playback()
        advance(500L)
        assertIdle()
        assertEquals(listOf(505), visits)
    }

    @Test
    fun restartingInEligibilityUsesOnlyNewKeysAndNewDwell() {
        var oldCalls = 0
        eligibility.value =
            ParchmentPlaybackEligibility { _, key ->
                if (key < 20_000L && oldCalls++ == 0) {
                    stop()
                    replaceLayout()
                    restart()
                }
                true
            }
        playback(dwell = 30L)
        advance(29L)
        assertEquals(1, oldCalls)
        assertNull(focus.activePlaybackKey)
        assertEquals(20_003L, focus.upcomingPlaybackKey)
        advance(1L)
        assertEquals(20_002L, focus.activePlaybackKey)
    }

    @Test
    fun restartingInEligibilityForgetsReadsFromReplacedPredicates() {
        val obsolete = mutableStateOf(true)
        var first = true
        eligibility.value =
            ParchmentPlaybackEligibility { _, _ ->
                val playable = obsolete.value
                if (first) {
                    first = false
                    stopAndRestart()
                }
                playable
            }
        playback()
        assertEquals(20_002L, focus.activePlaybackKey)
        var calls = 0
        eligibility.value =
            ParchmentPlaybackEligibility { _, _ ->
                calls++
                false
            }
        advance()
        assertIdle()
        val before = calls
        obsolete.value = false
        advance()
        assertEquals(before, calls)
    }

    @Test
    fun stoppingInEligibilityDoesNotLoseDerivedChangesAfterRestart() {
        val gate = mutableStateOf(true)
        val playable = derivedStateOf { gate.value }
        var first = true
        eligibility.value =
            ParchmentPlaybackEligibility { _, _ ->
                if (first) {
                    first = false
                    stop()
                }
                playable.value
            }
        playback()
        assertIdle()
        restart()
        advance()
        assertEquals(10_002L, focus.activePlaybackKey)
        gate.value = false
        advance()
        assertIdle()
        gate.value = true
        advance()
        assertEquals(10_002L, focus.activePlaybackKey)
    }

    @Test
    fun defaultEligibilitySkipsProviderReadsOnScreenAndObservesOffscreenWhenNeeded() {
        val offscreen = mutableLongStateOf(10_005L)
        val pins = StickyPinTracker()
        val providerReads = AtomicInteger(0)
        val provider =
            derivedStateOf {
                providerReads.incrementAndGet()
                val next = offscreen.longValue
                ListItemProvider.collect(pins) {
                    items(count = 1_000, key = { if (it == 505) next else 9_500L + it }) { _ -> }
                }
            }
        val controller = ListLayoutController(state, provider, pins, scope, null)
        state.attach(controller, controller)
        try {
            val useCustom = mutableStateOf(false)
            val config = ParchmentPlaybackFocusConfig(dwellMillis = 0L)
            bind {
                focus =
                    if (useCustom.value) {
                        rememberParchmentPlaybackFocusState(state, config, none)
                    } else {
                        rememberParchmentPlaybackFocusState(state, config)
                    }
            }
            assertEquals(10_002L, focus.activePlaybackKey)
            assertEquals(10_003L, focus.upcomingPlaybackKey)
            // On-screen frames with default ALWAYS_PLAYABLE must never read activeSnapshot.
            assertEquals(0, providerReads.get())

            // Focus the last visible item (504) so upcoming must look offscreen at index 505.
            focus.reportFocusedItem(504, 10_004L)
            advance()
            assertEquals(505, focus.upcomingPlaybackIndex)
            assertEquals(10_005L, focus.upcomingPlaybackKey)
            assertTrue(providerReads.get() > 0)

            // Updating the offscreen key while stationary must still invalidate and refresh.
            offscreen.longValue = 20_005L
            advance()
            assertEquals(20_005L, focus.upcomingPlaybackKey)

            // Clearing focus returns upcoming on-screen and stops reacting to offscreen changes.
            focus.clearFocusedItem(10_004L)
            advance()
            assertEquals(10_003L, focus.upcomingPlaybackKey)
            val readsAfterOnScreen = providerReads.get()
            offscreen.longValue = 30_005L
            advance()
            assertEquals(readsAfterOnScreen, providerReads.get())

            // Switching from default ALWAYS_PLAYABLE to custom eligibility still updates while idle.
            useCustom.value = true
            advance()
            assertIdle()
        } finally {
            state.detach(controller)
            controller.dispose()
        }
    }

    @Test
    fun stopDuringInlineStartAbortsRemainingPredicatesBeforeStopNotification() {
        var calls = 0
        val config = ParchmentPlaybackFocusConfig(dwellMillis = 0L)
        startInline {
            focus =
                rememberParchmentPlaybackFocusState(state, config) { _, _ ->
                    calls++
                    stop()
                    true
                }
        }
        assertEquals(Lifecycle.State.CREATED, lifecycle.currentState)
        assertEquals(1, calls)
        assertIdle()
    }
}
