// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import mobi.parchment.compose.lazy.ParchmentAutoPlayController
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPlaybackEligibility
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentViewabilityConfig
import mobi.parchment.compose.lazy.ParchmentViewabilityEvent
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType
import mobi.parchment.compose.lazy.ParchmentViewabilityTracker
import mobi.parchment.compose.lazy.VelocitySampleTracker
import mobi.parchment.compose.lazy.internal.core.NO_DEADLINE
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentAutoPlayFocusPause
import mobi.parchment.compose.lazy.parchmentPlaybackFocusTarget
import mobi.parchment.compose.lazy.testing.minimumAllocatedBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

public class PlaybackAllocationAndOwnershipTest {
    private val frames = arrayOf(playbackFrame(), playbackFrame(top = -8))
    private val ignoreEvent: (ParchmentViewabilityEvent) -> Unit = {}
    private val playable = ParchmentPlaybackEligibility { index, key -> index >= 500 && key > 127 }

    @Test
    public fun playbackAllocatesNothingWhileScanningLargeKeysAndDwelling() {
        val state = ParchmentPlaybackFocusState(ParchmentPlaybackFocusConfig(dwellMillis = 10_000L))
        val tracker = VelocitySampleTracker()
        val allocated =
            minimumAllocatedBytes(4096) { i ->
                val velocity = tracker.sample(5_000L + i, 16L * i, scrolling = true)
                val delay = state.evaluate(frames[i and 1], velocity, tracker.lastDirection, 500L + i, playable)
                check(delay == 10_000L - i)
            }
        assertEquals(10_003L, state.upcomingPlaybackKey)
        assertEquals(0L, allocated)
    }

    @Test
    public fun playbackAllocatesNothingAfterDwellCommits() {
        val state = ParchmentPlaybackFocusState(ParchmentPlaybackFocusConfig(dwellMillis = 0L))
        val allocated =
            minimumAllocatedBytes(4096) { i ->
                state.evaluate(frames[i and 1], 0f, 1, 500L + i, playable)
                check(state.isActive(10_002L))
            }
        assertEquals(503, state.upcomingPlaybackIndex)
        assertEquals(0L, allocated)
    }

    @Test
    public fun viewabilityAllocatesNothingWhileLargeKeysRemainVisible() {
        val tracker = ParchmentViewabilityTracker(ParchmentViewabilityConfig(impressionDwellMillis = 10_000L))
        tracker.evaluateLayoutInfo(frames.first(), 500L, ignoreEvent)
        val originalKeys = tracker.visibleKeys
        val allocated =
            minimumAllocatedBytes(4096) { i ->
                val delay = tracker.evaluateLayoutInfo(frames[i and 1], 500L + i, ignoreEvent)
                check(delay == 10_000L - i)
            }
        assertSame(originalKeys, tracker.visibleKeys)
        assertEquals(0L, allocated)
    }

    @Test
    public fun focusLossBeforeNextFocusGainStillPredictsReverseTravel() {
        val state = ParchmentPlaybackFocusState(ParchmentPlaybackFocusConfig(dwellMillis = 0L))
        state.reportFocusedItem(504, 10_004L)
        state.clearFocusedItem(10_004L)
        state.reportFocusedItem(503, 10_003L)
        state.evaluate(frames.first(), 0f, 1, 500L, playable)
        assertEquals(10_003L, state.activePlaybackKey)
        assertEquals(10_002L, state.upcomingPlaybackKey)
    }

    @Test
    public fun activeKeyRetainsItsNewIndexWhileChallengerIsDwelling() {
        val state = ParchmentPlaybackFocusState()
        val info = frames.first()
        state.evaluate(info, 0f, 1, 0L, playable)
        state.evaluate(info, 0f, 1, 200L, playable)
        val moved = playbackFrame(leadingKey = 10_001L)
        state.evaluate(moved, 0f, 1, 210L, playable)
        assertEquals(10_002L, state.activePlaybackKey)
        assertEquals(501, state.activePlaybackIndex)
        assertEquals(10_003L, state.upcomingPlaybackKey)
    }

    @Test
    public fun partlyVisibleFocusedItemDoesNotHaveToDwellAgainAfterCommit() {
        val state = ParchmentPlaybackFocusState()
        val partial = playbackFrame(top = -80)
        state.reportFocusedItem(500, 10_000L)
        assertEquals(150L, state.evaluate(partial, 0f, 1, 500L, playable))
        assertEquals(NO_DEADLINE, state.evaluate(partial, 0f, 1, 650L, playable))
        assertTrue(state.isActive(10_000L))
        assertEquals(NO_DEADLINE, state.evaluate(partial, 0f, 1, 660L, playable))
        assertTrue(state.isActive(10_000L))
        state.evaluate(playbackFrame(top = -100), 0f, 1, 700L, playable)
        assertFalse(state.isActive(10_000L))
    }

    @Test
    public fun viewabilityReplacesSameSizeKeySetWithoutMutatingPreviousSnapshot() {
        val tracker = ParchmentViewabilityTracker(ParchmentViewabilityConfig(impressionDwellMillis = Long.MAX_VALUE))
        val events = ArrayList<ParchmentViewabilityEvent>()
        assertEquals(Long.MAX_VALUE, tracker.evaluateLayoutInfo(frames.first(), 1_000L, events::add))
        val previous = tracker.visibleKeys
        tracker.evaluateLayoutInfo(playbackFrame(leadingKey = -2L), 2_000L, events::add)
        assertEquals((10_000L..10_004L).toSet(), previous)
        assertEquals((-2L..2L).toSet(), tracker.visibleKeys)
        assertEquals(5, events.count { it.type == ParchmentViewabilityEventType.EXITED })
        tracker.flushExits(2_005L, events::add)
        assertEquals(10, events.count { it.type == ParchmentViewabilityEventType.EXITED })
    }

    @Test
    public fun detachedPlaybackFocusTargetDoesNotSpuriouslyReportFocusOnReuse() {
        val state = ParchmentPlaybackFocusState(ParchmentPlaybackFocusConfig(dwellMillis = 0L))
        val node = createFocusTargetNode(state, index = 504, key = 10_004L)
        val focusEventNode = node as FocusEventModifierNode

        focusEventNode.onFocusEvent(ControlFocus(true))
        state.evaluate(frames.first(), 0f, 1, 500L, playable)
        assertEquals(10_004L, state.activePlaybackKey)

        node.onDetach()
        val revisionAfterDetach = state.focusRevision

        // Simulate SubcomposeLayout / LazyLayout node reuse with a different item target.
        updateFocusTargetNode(node, state, index = 503, key = 10_003L)
        assertEquals(revisionAfterDetach, state.focusRevision)

        // Without focus, viewport-center item 10_002L wins instead of the reused node's 10_003L.
        state.evaluate(frames.first(), 0f, 1, 600L, playable)
        assertEquals(10_002L, state.activePlaybackKey)
        assertEquals(10_003L, state.upcomingPlaybackKey)
    }

    @Test
    public fun playbackSlotsPreserveFrozenSnapshotValuesAcrossHandoffAndClear() {
        val state = ParchmentPlaybackFocusState(ParchmentPlaybackFocusConfig(dwellMillis = 0L))
        state.evaluate(frames.first(), 0f, 1, 500L, playable)
        assertEquals(10_002L, state.activePlaybackKey)
        assertEquals(502, state.activePlaybackIndex)
        assertEquals(10_003L, state.upcomingPlaybackKey)
        assertEquals(503, state.upcomingPlaybackIndex)

        val frozen = Snapshot.takeSnapshot()
        try {
            state.evaluate(playbackFrame(leadingKey = 20_000L), 0f, 1, 600L, playable)
            assertEquals(20_002L, state.activePlaybackKey)
            assertEquals(20_003L, state.upcomingPlaybackKey)

            state.clearFocus()
            assertNull(state.activePlaybackKey)
            assertEquals(-1, state.activePlaybackIndex)
            assertNull(state.upcomingPlaybackKey)
            assertEquals(-1, state.upcomingPlaybackIndex)

            frozen.enter {
                assertEquals(10_002L, state.activePlaybackKey)
                assertEquals(502, state.activePlaybackIndex)
                assertTrue(state.isActive(10_002L))
                assertEquals(10_003L, state.upcomingPlaybackKey)
                assertEquals(503, state.upcomingPlaybackIndex)
            }
        } finally {
            frozen.dispose()
        }
    }

    @Test
    public fun overlappingExternalControlsEachHoldOnePauseThroughDetach() {
        val controller = ParchmentAutoPlayController(ParchmentState())
        val first = pauseNode(controller)
        val second = pauseNode(controller)
        first.onFocusEvent(ControlFocus(true))
        second.onFocusEvent(ControlFocus(true))
        second.onFocusEvent(ControlFocus(true))
        first.onFocusEvent(ControlFocus(false))
        assertTrue(controller.isPaused)
        second.node.onDetach()
        assertFalse(controller.isPaused)
    }

    @Suppress("UNCHECKED_CAST")
    private fun createFocusTargetNode(
        state: ParchmentPlaybackFocusState,
        index: Int,
        key: Long,
    ): Modifier.Node {
        val element = Modifier.parchmentPlaybackFocusTarget(state, index, key) as ModifierNodeElement<Modifier.Node>
        return element.create()
    }

    @Suppress("UNCHECKED_CAST")
    private fun updateFocusTargetNode(
        node: Modifier.Node,
        state: ParchmentPlaybackFocusState,
        index: Int,
        key: Long,
    ) {
        val element = Modifier.parchmentPlaybackFocusTarget(state, index, key) as ModifierNodeElement<Modifier.Node>
        element.update(node)
    }

    private fun pauseNode(controller: ParchmentAutoPlayController): FocusEventModifierNode {
        val element = Modifier.parchmentAutoPlayFocusPause(controller) as ModifierNodeElement<*>
        return element.create() as FocusEventModifierNode
    }

    private class ControlFocus(
        override val isFocused: Boolean,
        override val hasFocus: Boolean = isFocused,
        override val isCaptured: Boolean = false,
    ) : FocusState
}

internal fun playbackFrame(
    top: Int = 0,
    leadingKey: Long = 10_000L,
): ParchmentLayoutInfo {
    val items =
        List(5) { index ->
            ParchmentItemInfo(500 + index, leadingKey + index, IntOffset(0, top + index * 100), IntSize(200, 100))
        }
    return ParchmentLayoutInfo(items, 5_000L - top, 5_500L - top, 1_000, IntSize(200, 500), Orientation.Vertical)
}
