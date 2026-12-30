// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.shell

import android.content.Intent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import mobi.parchment.showcase.ShowcaseActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land")
internal class ShowcaseTvRailTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun doubleFontScaleKeepsFocusedActionsVisibleAndSoundOffDuringEngineChanges() {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), ShowcaseActivity::class.java).apply {
                putExtra(ShowcaseActivity.EXTRA_SCREEN, "g1")
                putExtra(ShowcaseActivity.EXTRA_ENGINE, "native")
                putExtra(ShowcaseActivity.EXTRA_TV_MODE, true)
            }
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val original = RuntimeEnvironment.getFontScale()
        try {
            RuntimeEnvironment.setFontScale(2f)
            ActivityScenario.launch<ShowcaseActivity>(intent).use { scenario ->
                scenario.onActivity { assertEquals(2f, it.resources.configuration.fontScale, 0f) }
                switchEnginesWithSoundOff()
            }
        } finally {
            RuntimeEnvironment.setFontScale(original)
        }
    }

    private fun switchEnginesWithSoundOff() {
        val sound = compose.onNodeWithTag("tv:sound_toggle")
        sound.performSemanticsAction(SemanticsActions.RequestFocus)
        focusedAction("tv:sound_toggle").assertIsSelected().performKeyInput { pressKey(Key.DirectionCenter) }
        sound.assertIsNotSelected()

        val native = compose.onNodeWithTag("tv:engine_native")
        native.performSemanticsAction(SemanticsActions.RequestFocus)
        focusedAction("tv:engine_native").assertIsSelected().performKeyInput { pressKey(Key.DirectionRight) }
        for (engine in listOf("view", "foundation")) {
            val tag = "tv:engine_$engine"
            focusedAction(tag).assertIsNotSelected().performKeyInput { pressKey(Key.DirectionCenter) }
            focusedAction(tag).assertIsSelected()
            sound.assertIsNotSelected()
            if (engine == "view") focusedAction(tag).performKeyInput { pressKey(Key.DirectionRight) }
        }
        native.assertIsNotSelected()
        compose.onNodeWithTag("tv:engine_view").assertIsNotSelected()
    }

    private fun focusedAction(tag: String) =
        compose.onNodeWithTag(tag).assertIsFocused().assertIsDisplayed().also {
            val node = it.fetchSemanticsNode()
            assertTrue("$tag clipped vertically", node.boundsInRoot.height + 1f >= node.size.height)
        }
}
