// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.media

import android.content.Intent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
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
internal class MediaBrowserScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun rendersPosterAndCatalogAcrossAllEnginesControlsAndShortcuts() {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), ShowcaseActivity::class.java).apply {
                putExtra(ShowcaseActivity.EXTRA_SCREEN, "g5")
                putExtra(ShowcaseActivity.EXTRA_ENGINE, "native")
            }
        ActivityScenario.launch<ShowcaseActivity>(intent).use {
            compose.waitForIdle()
            click("stage:controls_toggle")
            compose.onNodeWithTag("g5:status").assertTextContains("g5:native", substring = true)

            click("g5:next_page")
            click("g5:seek_15")
            click("g5:seek_30")
            click("g5:flush_seek")
            click("g5:replace_src")
            click("g5:offline")
            click("g5:error")
            compose.onNodeWithTag("g5:status").assertTextContains("offline=true", substring = true)

            click("g5:offline")
            click("load:ready")
            click("load:empty")
            click("load:ready")

            click("engine:view")
            click("stage:controls_close")
            compose.waitForIdle()

            click("stage:controls_toggle")
            click("engine:foundation")
            click("stage:controls_close")
            compose.waitForIdle()

            val clip = compose.onNodeWithTag("g5:clip_5001")
            clip.performSemanticsAction(SemanticsActions.OnClick)
            clip.performSemanticsAction(SemanticsActions.RequestFocus)
            clip.performKeyInput {
                pressKey(Key.MediaPlayPause)
                pressKey(Key.MediaFastForward)
            }
            compose.waitForIdle()
        }
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }
}
