// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPlaybackEligibility
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.ParchmentViewabilityConfig
import mobi.parchment.compose.lazy.ParchmentViewabilityEvent
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType.ENTERED
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType.EXITED
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType.IMPRESSION_COMMITTED
import mobi.parchment.compose.lazy.ParchmentViewabilityTracker
import mobi.parchment.compose.lazy.rememberParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.rememberParchmentViewabilityTracker
import mobi.parchment.compose.lazy.testing.DwellLifecycleHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class DwellObserverLifecycleTest : DwellLifecycleHarness() {
    @Test
    fun stopDuringInlineStartSkipsRemainingEntriesAndZeroDwellImpressions() {
        val events = mutableListOf<ParchmentViewabilityEventType>()
        val config = ParchmentViewabilityConfig(impressionDwellMillis = 0L)
        startInline {
            rememberParchmentViewabilityTracker(state, config) { event ->
                events.add(event.type)
                if (events.size == 1) stop()
            }
        }
        assertEquals(Lifecycle.State.CREATED, lifecycle.currentState)
        assertEquals(listOf(ENTERED, EXITED), events)
    }

    @Test
    fun restartingDuringInlineExitResumesEvenWhenRegistryCoalescesStopAndStart() {
        val events = mutableListOf<ParchmentViewabilityEventType>()
        val config = ParchmentViewabilityConfig(impressionDwellMillis = 0L)
        startInline {
            rememberParchmentViewabilityTracker(state, config) { event ->
                events.add(event.type)
                when (events.size) {
                    1 -> stop()
                    2 -> restart()
                }
            }
        }
        assertEquals(Lifecycle.State.STARTED, lifecycle.currentState)
        val resumed = List(5) { ENTERED } + List(5) { IMPRESSION_COMMITTED } + List(5) { EXITED }
        assertEquals(listOf(ENTERED, EXITED) + resumed, events)
    }

    @Test
    fun cancellingRecomposerBeforeDisposalReleasesBothObservers() {
        val gate = mutableStateOf(true)
        var reads = 0
        val playable =
            derivedStateOf {
                reads++
                gate.value
            }
        val events = mutableListOf<ParchmentViewabilityEventType>()
        lateinit var tracker: ParchmentViewabilityTracker
        val config = ParchmentPlaybackFocusConfig(dwellMillis = 0L)
        bind {
            focus = rememberParchmentPlaybackFocusState(state, config) { _, _ -> playable.value }
            tracker = rememberParchmentViewabilityTracker(state) { events.add(it.type) }
        }
        assertEquals(10_002L, focus.activePlaybackKey)
        recomposer.cancel()
        advance()
        val before = reads
        gate.value = false
        advance(500L)
        assertEquals(before, reads)
        assertIdle()
        assertTrue(tracker.visibleKeys.isEmpty())
        composition.dispose()
        assertEquals(List(5) { ENTERED } + List(5) { EXITED }, events)
    }

    @Test
    fun cancellingRecomposerInAnEntrySkipsRemainingCallbacks() {
        val events = mutableListOf<ParchmentViewabilityEventType>()
        val config = ParchmentViewabilityConfig(impressionDwellMillis = 0L)
        bind {
            rememberParchmentViewabilityTracker(state, config) { event ->
                events.add(event.type)
                if (events.size == 1) recomposer.cancel()
            }
        }
        assertEquals(listOf(ENTERED, EXITED), events)
    }

    @Test
    fun cancellingTheHostScopeInEligibilityAbortsBeforePublishing() {
        var calls = 0
        eligibility.value =
            ParchmentPlaybackEligibility { _, _ ->
                calls++
                scope.cancel()
                true
            }
        playback()
        advance(500L)
        assertEquals(Lifecycle.State.STARTED, lifecycle.currentState)
        assertEquals(1, calls)
        assertIdle()
    }

    @Test
    fun stopOnLastExitStillClearsThePublishedWindow() {
        lateinit var tracker: ParchmentViewabilityTracker
        var exits = 0

        fun record(event: ParchmentViewabilityEvent) {
            if (event.type == EXITED && ++exits == 5) stop()
        }
        bind { tracker = rememberParchmentViewabilityTracker(state, onEvent = ::record) }
        val saved = tracker.visibleKeys
        state.applyMeasureResult(ParchmentLayoutInfo.Empty, 0, 0, null)
        advance()
        assertEquals(5, exits)
        assertTrue(tracker.visibleKeys.isEmpty())
        assertEquals((10_000L..10_004L).toSet(), saved)
    }

    @Test
    fun idleInvalidationsBelongOnlyToTheObserverThatReadTheState() {
        val allowed = mutableStateOf(false)
        val gated = ParchmentPlaybackEligibility { _, _ -> allowed.value }
        var calls = 0
        val second =
            ParchmentPlaybackEligibility { _, _ ->
                calls++
                true
            }
        val config = ParchmentPlaybackFocusConfig(dwellMillis = 0L)
        lateinit var other: ParchmentPlaybackFocusState
        bind {
            focus = rememberParchmentPlaybackFocusState(state, config, gated)
            other = rememberParchmentPlaybackFocusState(state, config, second)
        }
        assertIdle()
        val before = calls
        allowed.value = true
        advance()
        assertEquals(502, focus.activePlaybackIndex)
        assertEquals(502, other.activePlaybackIndex)
        assertEquals(before, calls)
    }

    @Test
    fun stopInEntryFlushesOnlyEmittedEntries() = interruptDelivery(ENTERED, Action.STOP)

    @Test
    fun stopInImpressionPreservesOnlyTheCommittedImpression() = interruptDelivery(IMPRESSION_COMMITTED, Action.STOP)

    @Test
    fun stopInExitFinishesCurrentRemovalBeforeFlushingOtherKeys() = interruptDelivery(EXITED, Action.STOP)

    @Test
    fun disposeInEntryFlushesOnlyEmittedEntries() = interruptDelivery(ENTERED, Action.DISPOSE)

    @Test
    fun disposeInImpressionCommitsOnce() = interruptDelivery(IMPRESSION_COMMITTED, Action.DISPOSE)

    @Test
    fun disposeInExitDoesNotRepeatTheExit() = interruptDelivery(EXITED, Action.DISPOSE)

    @Test
    fun restartInEntryFlushesBeforeStartingTheNewWindow() = interruptDelivery(ENTERED, Action.RESTART)

    @Test
    fun restartInImpressionSkipsRemainingOldKeys() = interruptDelivery(IMPRESSION_COMMITTED, Action.RESTART)

    @Test
    fun restartInExitDoesNotClearTheNewWindow() = interruptDelivery(EXITED, Action.RESTART)

    @Test
    fun stopDuringDeferredExitCancelsThePendingRestart() {
        lateinit var tracker: ParchmentViewabilityTracker
        val events = mutableListOf<ParchmentViewabilityEventType>()

        fun record(event: ParchmentViewabilityEvent) {
            events.add(event.type)
            when (event.type) {
                ENTERED -> if (events.size == 1) stopAndRestart()
                EXITED -> stop()
                IMPRESSION_COMMITTED -> Unit
            }
        }
        bind { tracker = rememberParchmentViewabilityTracker(state, onEvent = ::record) }
        advance(500L)
        assertEquals(listOf(ENTERED, EXITED), events)
        assertTrue(tracker.visibleKeys.isEmpty())
        assertEquals(Lifecycle.State.CREATED, lifecycle.currentState)
    }

    @Test
    fun stopInExitFlushesOverlappingKeysBeforeZeroDwellCanCommitTheNewEntry() {
        val config = ParchmentViewabilityConfig(impressionDwellMillis = 0L)
        val events = mutableListOf<ParchmentViewabilityEvent>()

        fun record(event: ParchmentViewabilityEvent) {
            events.add(event)
            if (event.type == EXITED && event.key == 10_000L) stop()
        }
        bind { rememberParchmentViewabilityTracker(state, config, ::record) }
        state.applyMeasureResult(playbackFrame(leadingKey = 10_001L), 500, 0, null)
        advance()
        val exits = events.filter { it.type == EXITED }.map { it.key }.sorted()
        assertEquals((10_000L..10_005L).toList(), exits)
        val impressions = events.filter { it.type == IMPRESSION_COMMITTED }.map { it.key }.sorted()
        assertEquals((10_000L..10_004L).toList(), impressions)
    }

    @Test
    fun disposingDuringStopFlushDoesNotReenterTheCallback() {
        val exits = mutableListOf<Long>()

        fun record(event: ParchmentViewabilityEvent) {
            if (event.type == EXITED) {
                exits.add(event.key)
                if (exits.size == 1) {
                    composition.dispose()
                    assertEquals(1, exits.size)
                }
            }
        }
        bind { rememberParchmentViewabilityTracker(state, onEvent = ::record) }
        stop()
        assertEquals((10_000L..10_004L).toList(), exits.sorted())
    }

    @Test
    fun callbackReplacementKeepsOriginalDeadlinesAndRoutesFutureEventsToNewCallback() {
        val first = mutableListOf<ParchmentViewabilityEvent>()
        val second = mutableListOf<ParchmentViewabilityEvent>()

        fun collectFirst(event: ParchmentViewabilityEvent) {
            first.add(event)
        }
        val sink = mutableStateOf<(ParchmentViewabilityEvent) -> Unit>(::collectFirst)
        val config = ParchmentViewabilityConfig(impressionDwellMillis = 30L)
        bind { rememberParchmentViewabilityTracker(state, config, sink.value) }
        advance(20L)
        sink.value = second::add
        advance()
        advance(9L)
        assertTrue(second.isEmpty())
        advance(1L)
        assertEquals(List(5) { IMPRESSION_COMMITTED }, second.map { it.type })
        assertTrue(second.all { it.dwellMillis == 30L })
        stop()
        assertEquals(List(5) { ENTERED }, first.map { it.type })
        assertEquals(List(5) { EXITED }, second.takeLast(5).map { it.type })
    }

    private enum class Action { STOP, DISPOSE, RESTART }

    private fun interruptDelivery(
        trigger: ParchmentViewabilityEventType,
        action: Action,
    ) {
        val events = mutableListOf<ParchmentViewabilityEvent>()
        var interrupted = false
        var delivering = false
        var nested = false

        fun record(event: ParchmentViewabilityEvent) {
            if (delivering) nested = true
            events.add(event)
            if (event.type == trigger && !interrupted) {
                interrupted = true
                delivering = true
                when (action) {
                    Action.STOP -> stop()
                    Action.DISPOSE -> composition.dispose()
                    Action.RESTART -> stopAndRestart()
                }
                delivering = false
            }
        }
        lateinit var tracker: ParchmentViewabilityTracker
        val config = ParchmentViewabilityConfig(impressionDwellMillis = 30L)
        bind { tracker = rememberParchmentViewabilityTracker(state, config, ::record) }
        if (trigger == EXITED) state.applyMeasureResult(ParchmentLayoutInfo.Empty, 0, 0, null)
        advance(30L)
        assertTrue(interrupted)
        assertFalse("Recursive callbacks: $events", nested)
        val old = events.filter { it.key < 20_000L }
        val entries = if (trigger == ENTERED) listOf(10_000L) else (10_000L..10_004L).toList()
        assertEquals(entries, old.filter { it.type == ENTERED }.map { it.key })
        assertEquals(entries, old.filter { it.type == EXITED }.map { it.key }.sorted())
        val committed = if (trigger == IMPRESSION_COMMITTED) 1 else 0
        assertEquals(committed, old.count { it.type == IMPRESSION_COMMITTED })
        advance(500L)
        if (action == Action.RESTART) {
            assertEquals(old, events.take(old.size))
            assertEquals((20_000L..20_004L).toSet(), tracker.visibleKeys)
            assertEquals(committed + 5, tracker.committedImpressionCount)
        } else {
            assertTrue(tracker.visibleKeys.isEmpty())
            assertEquals(committed, tracker.committedImpressionCount)
            assertEquals(old, events)
        }
    }
}
