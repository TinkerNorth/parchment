// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import mobi.parchment.compose.lazy.FLAG_DRAG_PAUSED
import mobi.parchment.compose.lazy.FLAG_LIFECYCLE_ACTIVE
import mobi.parchment.compose.lazy.ParchmentAutoPlayController
import mobi.parchment.compose.lazy.ParchmentAutoPlayLoopMode
import mobi.parchment.compose.lazy.ParchmentAutoPlayPauseHandle
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPlaybackEligibility
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.DeterministicComposeFuzzHarness
import mobi.parchment.compose.lazy.testing.DeterministicComposeFuzzHarness.FuzzSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

public class AutoPlayAndPlaybackFocusFuzzTest {
    @Test
    public fun manualPauseSurvivesRestoreButFocusAndLifecycleBelongToOldHost() {
        val state = ParchmentState()
        val old = ParchmentAutoPlayController(state)
        val first = old.acquirePauseHandle()
        val second = old.acquirePauseHandle()
        first.close()
        first.close()
        assertTrue(old.isPaused)
        old.setFlag(FLAG_LIFECYCLE_ACTIVE, active = false, cancelJob = true)
        assertFalse(restore(old).isPaused)
        old.pause()
        val restored = restore(old)
        second.close()
        old.resume()
        assertTrue(restored.isPaused)
        assertTrue(restored.isEnabled)
        restored.togglePaused()
        assertFalse(restored.isPaused)
    }

    @Test
    public fun randomizedPausesOwnerHandoffsAndConfigurationChangesPreserveOnlyUserIntent() {
        DeterministicComposeFuzzHarness.runCorpus("AutoPlayAndPlaybackFocusFuzzTest", 10_000) { session, steps ->
            val scenario = PauseScenario()
            repeat(steps) { step -> scenario.transition(session, step) }
        }
    }

    @Test
    public fun scrollingFocusAndRemovalNeverActivateTwoItemsOrKeepAnOffscreenOwner() {
        DeterministicComposeFuzzHarness.runCorpus("AutoPlayAndPlaybackFocusFuzzTest", 10_000, ::runPlayback)
    }

    private fun runPlayback(
        session: FuzzSession,
        steps: Int,
    ) {
        val state = ParchmentPlaybackFocusState(ParchmentPlaybackFocusConfig(dwellMillis = 24L))
        val isPlayable = ParchmentPlaybackEligibility { _, key -> key % 3L != 0L }
        var firstKey = 10_000L
        var now = 0L
        repeat(steps) { step ->
            val focus = session.nextInt(5)
            val velocity = session.nextFloatSigned(2_000f)
            val event = session.nextInt(8)
            session.recordOp(step, "event=$event first=$firstKey focus=$focus velocity=$velocity t=$now")
            when (event) {
                0 -> state.clearFocus()
                1 -> state.reportFocusedItem(500 + focus, firstKey + focus)
                2 -> state.clearFocusedItem(firstKey + focus)
                3 -> firstKey += session.nextInt(-2, 3)
                4 -> firstKey += 8
            }
            val frame = if (event == 5) ParchmentLayoutInfo.Empty else playbackFrame(leadingKey = firstKey)
            now += session.nextInt(16, 45)
            state.evaluate(frame, velocity, velocity.compareTo(0f), now, isPlayable)
            val active = frame.visibleItemsInfo.filter { state.isActive(it.key) }
            if (state.isScrollingTooFast || state.activePlaybackIndex < 0) {
                assertTrue(active.isEmpty())
                assertNull(state.activePlaybackKey)
            } else {
                val winner = active.single()
                assertTrue(isPlayable(winner.index, winner.key))
                assertEquals(winner.key, state.activePlaybackKey)
                assertEquals(winner.index, state.activePlaybackIndex)
            }
        }
    }

    private class PauseScenario {
        private var controller = ParchmentAutoPlayController(ParchmentState())
        private var manual = false
        private var started = true
        private var dragging = false
        private var enabled = true
        private var reducedMotion = false
        private val controls = arrayOfNulls<ParchmentAutoPlayPauseHandle>(4)

        fun transition(
            session: FuzzSession,
            step: Int,
        ) {
            val event = session.nextInt(12)
            val slot = session.nextInt(controls.size)
            session.recordOp(step, "event=$event control=$slot")
            when (event) {
                0, 1, 2 -> toggleControl(slot)
                3 -> {
                    controller.pause()
                    manual = true
                }
                4 -> {
                    controller.resume()
                    manual = false
                }
                5 -> {
                    controller.togglePaused()
                    manual = !manual
                }
                6 -> {
                    started = !started
                    controller.setFlag(FLAG_LIFECYCLE_ACTIVE, started, cancelJob = !started)
                }
                7, 8 -> {
                    dragging = !dragging
                    controller.setFlag(FLAG_DRAG_PAUSED, dragging, cancelJob = dragging)
                }
                9, 10 -> {
                    enabled = session.nextBoolean()
                    reducedMotion = session.nextBoolean()
                    controller.syncConfig(200L, enabled, ParchmentAutoPlayLoopMode.WRAP, 40L, reducedMotion)
                }
                else -> recreate()
            }
            val focused = controls.any { it != null }
            assertEquals(focused, controller.isFocusHeld)
            assertEquals(enabled, controller.isEnabled)
            assertEquals(manual || !started || !enabled || dragging || focused || reducedMotion, controller.isPaused)
        }

        private fun toggleControl(slot: Int) {
            val hold = controls[slot]
            if (hold == null) {
                controls[slot] = controller.acquirePauseHandle()
            } else {
                hold.close()
                hold.close()
                controls[slot] = null
            }
        }

        private fun recreate() {
            controller = restore(controller)
            controls.forEach { it?.close() }
            controls.fill(null)
            dragging = false
            started = true
            enabled = true
            reducedMotion = false
        }
    }
}

private fun restore(old: ParchmentAutoPlayController): ParchmentAutoPlayController {
    val saver = ParchmentAutoPlayController.saver(ParchmentState())
    val saved = with(saver) { requireNotNull(AlwaysAllowSaverScope.save(old)) }
    return requireNotNull(saver.restore(saved))
}
