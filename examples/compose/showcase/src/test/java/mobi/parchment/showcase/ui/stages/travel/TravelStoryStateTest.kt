// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.travel

import android.os.Bundle
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.ParchmentParallaxController
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.showcase.data.buildTravelNotes
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.widget.adapterview.ShelfStateStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class TravelStoryStateTest {
    private fun createStates(
        nativeFirst: Int = 0,
        foundationFirst: Int = 0,
        foundationOffset: Int = 0,
    ): TravelStageStates =
        TravelStageStates(
            stageState = ParchmentState(nativeFirst),
            stripState = ParchmentState(),
            viewController = ParchmentParallaxController(ShelfStateStore()),
            foundationState = LazyListState(foundationFirst, foundationOffset),
        )

    @Test
    fun uiStateBundleRoundTripsAndClampsSavedNoteIndex() {
        val notes = buildTravelNotes()
        val state = TravelStoryUiState()
        state.story = state.story.copy(activeNoteIndex = 3, syncOwner = "strip", motionEnabled = false)

        val restored = TravelStoryUiState()
        restored.restoreFromBundle(state.saveToBundle(), notes.size)
        assertEquals(3, restored.activeNoteIndex)
        assertEquals("strip", restored.syncOwner)
        assertFalse(restored.motionEnabled)

        // Empty bundle restores defaults.
        restored.restoreFromBundle(Bundle(), notes.size)
        assertEquals(0, restored.activeNoteIndex)
        assertEquals("init", restored.syncOwner)
        assertTrue(restored.motionEnabled)
    }

    @Test
    fun statusTextUserScrollAndJumpUpdateStoryAcrossAllEngines() {
        val notes = buildTravelNotes()
        val states = createStates()
        val state = TravelStoryUiState()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val initialStatus = state.statusText(ShowcaseEngine.PARCHMENT_NATIVE, notes)
            assertTrue(initialStatus.startsWith("g4:native note=0 "))
            assertTrue(initialStatus.contains("owner=init motion=true"))

            state.onUserScrolled(2, states.stripState, scope)
            assertEquals(2, state.activeNoteIndex)
            assertEquals("scroll", state.syncOwner)

            // Duplicate scroll event for same index and scroll owner is a no-op.
            state.onUserScrolled(2, states.stripState, scope)
            assertEquals(2, state.activeNoteIndex)

            state.jumpTo(4, "strip", ShowcaseEngine.PARCHMENT_VIEW, states, scope)
            assertEquals(4, state.activeNoteIndex)
            assertEquals("strip", state.syncOwner)

            state.jumpTo(1, "toolbar", ShowcaseEngine.FOUNDATION, states, scope)
            assertEquals(1, state.activeNoteIndex)
            assertEquals("toolbar", state.syncOwner)

            state.jumpTo(3, "reverse", ShowcaseEngine.PARCHMENT_NATIVE, states, scope)
            assertEquals(3, state.activeNoteIndex)
            assertEquals("reverse", state.syncOwner)

            // Status clamps out-of-range note index safely.
            state.story = state.story.copy(activeNoteIndex = 999)
            val clampedStatus = state.statusText(ShowcaseEngine.FOUNDATION, notes)
            assertTrue(clampedStatus.contains("g4:foundation note=999"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun travelScrollSyncSamplesInitialAndOffsetStatesForAllEngines() {
        val initial = createStates()
        val nativeTop = TravelScrollSync.sample(ShowcaseEngine.PARCHMENT_NATIVE, maxIndex = 9, initial)
        assertEquals(TravelScrollSample(isUserGesture = false, isSettled = true, index = 0), nativeTop)

        val viewDetached = TravelScrollSync.sample(ShowcaseEngine.PARCHMENT_VIEW, maxIndex = 9, initial)
        assertEquals(TravelScrollSample(isUserGesture = false, isSettled = true, index = -1), viewDetached)

        val foundationTop = TravelScrollSync.sample(ShowcaseEngine.FOUNDATION, maxIndex = 9, initial)
        assertEquals(TravelScrollSample(isUserGesture = false, isSettled = true, index = 0), foundationTop)

        val foundationMid =
            TravelScrollSync.sample(
                ShowcaseEngine.FOUNDATION,
                maxIndex = 9,
                createStates(foundationFirst = 4, foundationOffset = 20),
            )
        assertEquals(TravelScrollSample(isUserGesture = false, isSettled = true, index = 4), foundationMid)
    }
}
