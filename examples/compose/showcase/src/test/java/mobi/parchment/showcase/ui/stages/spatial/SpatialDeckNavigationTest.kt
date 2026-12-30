// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.spatial

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import mobi.parchment.showcase.ShowcaseActivity
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp")
internal class SpatialDeckNavigationTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun heldKeysPerformOneDeckActionAndTheModeStripLeavesBackToTheShell() {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), ShowcaseActivity::class.java).apply {
                putExtra(ShowcaseActivity.EXTRA_SCREEN, "g6")
                putExtra(ShowcaseActivity.EXTRA_TV_MODE, true)
                putExtra(ShowcaseActivity.EXTRA_SPATIAL_MODE, "deck")
            }
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch<ShowcaseActivity>(intent).use { scenario ->
            compose.onNodeWithTag("spatial_card_6001").assertIsFocused()
            hold(scenario, KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.onNodeWithTag("spatial_deck_undo").assertTextContains("Undo (1)")
            compose.onNodeWithTag("spatial_card_6002").assertIsFocused()
            hold(scenario, KeyEvent.KEYCODE_BUTTON_L1)
            compose.onNodeWithTag("spatial_deck_undo").assertTextContains("Undo (0)")
            compose.onNodeWithTag("spatial_card_6001").assertIsFocused()
            hold(scenario, KeyEvent.KEYCODE_DPAD_LEFT)
            compose.onNodeWithTag("spatial_deck_undo").assertTextContains("Undo (1)")
            val mode = compose.onNodeWithTag("spatial_mode_deck")
            mode.performSemanticsAction(SemanticsActions.RequestFocus)
            mode.assertIsFocused()
            hold(scenario, KeyEvent.KEYCODE_BUTTON_B)
            compose.onNodeWithTag("home:header").assertIsDisplayed()
        }
    }

    private fun hold(
        scenario: ActivityScenario<ShowcaseActivity>,
        code: Int,
    ) {
        val down = KeyEvent(KeyEvent.ACTION_DOWN, code)
        scenario.onActivity { assertTrue(it.window.decorView.dispatchKeyEvent(down)) }
        compose.waitForIdle()
        scenario.onActivity {
            val decor = it.window.decorView
            val repeat = KeyEvent.changeTimeRepeat(down, SystemClock.uptimeMillis(), 1)
            assertTrue(decor.dispatchKeyEvent(repeat))
            val released = decor.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            if (code == KeyEvent.KEYCODE_BUTTON_B) assertTrue(released)
        }
    }
}
