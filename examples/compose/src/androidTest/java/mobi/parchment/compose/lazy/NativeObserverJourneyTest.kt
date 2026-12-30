// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType.ENTERED
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType.EXITED
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType.IMPRESSION_COMMITTED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeObserverJourneyTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun changingEligibilityAtRestUpdatesThePlayerWithoutAnotherGesture() {
        val state = ParchmentState()
        var allowed by mutableStateOf(false)
        val filter = ParchmentPlaybackEligibility { _, key -> key == 101L && allowed }
        lateinit var focus: ParchmentPlaybackFocusState
        compose.setContent {
            focus = rememberParchmentPlaybackFocusState(state, ParchmentPlaybackFocusConfig(dwellMillis = 0L), filter)
            LazyParchmentList(state = state, modifier = Modifier.size(120.dp, 80.dp)) {
                items(3, key = { 101L + it }) { index ->
                    val playing = focus.activePlaybackKey == 101L + index
                    Box(Modifier.fillMaxWidth().height(80.dp).testTag("row-$index-$playing"))
                }
            }
        }
        assertDisplayed("row-0-false")
        compose.runOnIdle { allowed = true }
        assertDisplayed("row-0-true")
        compose.runOnIdle { allowed = false }
        assertDisplayed("row-0-false")
        compose.runOnIdle { assertEquals(0L, state.scrollOffsetPixels) }
    }

    @Test
    fun removingAndReturningTheListClosesTheOldExposureAndStartsANewOne() {
        val state = ParchmentState()
        val events = mutableListOf<ParchmentViewabilityEvent>()
        val viewability = ParchmentViewabilityConfig(impressionDwellMillis = 0L)
        val playback = ParchmentPlaybackFocusConfig(dwellMillis = 0L)
        var mounted by mutableStateOf(true)
        lateinit var tracker: ParchmentViewabilityTracker
        lateinit var focus: ParchmentPlaybackFocusState
        compose.setContent {
            tracker = rememberParchmentViewabilityTracker(state, viewability) { events.add(it) }
            focus = rememberParchmentPlaybackFocusState(state, playback)
            if (mounted) {
                LazyParchmentList(state = state, modifier = Modifier.size(120.dp, 80.dp)) {
                    item(key = 101L) { Box(Modifier.fillMaxWidth().height(80.dp).testTag("article")) }
                }
            }
        }
        assertDisplayed("article")
        val saved =
            compose.runOnIdle {
                assertEquals(101L, focus.activePlaybackKey)
                assertEquals(listOf(ENTERED, IMPRESSION_COMMITTED), events.map { it.type })
                tracker.visibleKeys
            }
        compose.runOnIdle { mounted = false }
        compose.onNodeWithTag("article", useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle {
            assertNull(focus.activePlaybackKey)
            assertTrue(tracker.visibleKeys.isEmpty())
            assertEquals(setOf(101L), saved)
            assertEquals(listOf(ENTERED, IMPRESSION_COMMITTED, EXITED), events.map { it.type })
            mounted = true
        }
        assertDisplayed("article")
        compose.runOnIdle {
            assertEquals(101L, focus.activePlaybackKey)
            assertEquals(setOf(101L), tracker.visibleKeys)
            assertTrue(events.all { it.key == 101L })
            assertEquals(
                listOf(ENTERED, IMPRESSION_COMMITTED, EXITED, ENTERED, IMPRESSION_COMMITTED),
                events.map { it.type },
            )
        }
    }

    private fun assertDisplayed(tag: String) {
        compose.onNodeWithTag(tag, useUnmergedTree = true).assertIsDisplayed()
    }
}
