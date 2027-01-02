// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.travel

import android.content.Intent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import mobi.parchment.showcase.ShowcaseActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h720dp")
internal class TravelStoryScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun rendersAllEnginesControlsTabletopPostureAndLoadStates() {
        launchTravelStage(engine = "native", foldPosture = "tabletop").use {
            compose.onNodeWithTag("g4:note_4001").assertIsDisplayed()

            click("stage:controls_toggle")
            compose.onNodeWithTag("g4:status").assertTextContains("g4:native", substring = true)
            click("g4:mid")
            click("g4:end")
            click("g4:reverse")
            click("g4:start")
            click("g4:motion")
            compose.onNodeWithTag("g4:status").assertTextContains("motion=false", substring = true)

            click("engine:view")
            click("g4:mid")
            click("engine:foundation")
            click("g4:end")
            click("g4:start")

            // Cycle back to flat posture and test empty/error load states.
            click("showcase:fold_toggle")
            click("load:empty")
            click("load:error")
            click("load:ready")
            click("engine:native")
            click("stage:controls_close")

            val note = compose.onNodeWithTag("g4:note_4001")
            note.performSemanticsAction(SemanticsActions.RequestFocus)
            note.performKeyInput {
                pressKey(Key.ButtonR1)
                pressKey(Key.ButtonL1)
            }
            compose.waitForIdle()
        }
    }

    private fun launchTravelStage(
        engine: String,
        foldPosture: String,
    ): ActivityScenario<ShowcaseActivity> {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), ShowcaseActivity::class.java).apply {
                putExtra(ShowcaseActivity.EXTRA_SCREEN, "g4")
                putExtra(ShowcaseActivity.EXTRA_ENGINE, engine)
                putExtra(ShowcaseActivity.EXTRA_FOLD_POSTURE, foldPosture)
            }
        return ActivityScenario.launch(intent)
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }
}
