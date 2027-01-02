// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.studio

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
internal class CustomStudioScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun rendersAllLayoutsAndBehaviorTogglesAcrossNativeViewAndFoundation() {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), ShowcaseActivity::class.java).apply {
                putExtra(ShowcaseActivity.EXTRA_SCREEN, "custom")
                putExtra(ShowcaseActivity.EXTRA_ENGINE, "native")
            }
        ActivityScenario.launch<ShowcaseActivity>(intent).use {
            val layouts = listOf("list", "grid", "pattern", "masonry", "justified", "carousel", "pager")
            compose.waitForIdle()
            click("stage:controls_toggle")

            // Exercise all behavior toggles while on Native.
            click("custom:axis_toggle")
            click("custom:circular_toggle")
            click("custom:snap_toggle")
            click("custom:snap_start")
            click("custom:snap_end")
            click("custom:columns_toggle")
            click("custom:spacing_toggle")
            click("custom:reverse_toggle")
            click("custom:dividers_toggle")
            click("custom:reduced_motion_toggle")
            compose.onNodeWithTag("custom:status").assertTextContains("reduced=true", substring = true)

            for (engine in listOf("native", "view", "foundation")) {
                click("engine:$engine")
                for (layout in layouts) {
                    click("custom:layout_$layout")
                }
                // Flip axis to cover both vertical and horizontal branches for list/shelf/carousel/pager.
                click("custom:axis_toggle")
                click("custom:layout_list")
                click("custom:layout_carousel")
                click("custom:layout_pager")
            }

            click("load:empty")
            click("load:error")
            click("load:ready")
            click("stage:controls_close")

            val chip = compose.onNodeWithTag("custom:layout_list")
            chip.performSemanticsAction(SemanticsActions.RequestFocus)
            chip.performKeyInput {
                pressKey(Key.ButtonR1)
                pressKey(Key.ButtonL1)
            }
            compose.waitForIdle()
        }
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }
}
