// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.spatial

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import mobi.parchment.showcase.ShowcaseActivity
import mobi.parchment.showcase.domain.SpatialGalleryMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h720dp")
internal class SpatialViewHostScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun cyclesEverySpatialModeAcrossViewNativeAndFoundationHosts() {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), ShowcaseActivity::class.java).apply {
                putExtra(ShowcaseActivity.EXTRA_SCREEN, "g6")
                putExtra(ShowcaseActivity.EXTRA_ENGINE, "view")
            }
        ActivityScenario.launch<ShowcaseActivity>(intent).use {
            compose.waitForIdle()
            for (mode in SpatialGalleryMode.entries) {
                click(mode.testTag)
            }
            click("stage:controls_toggle")
            compose.onNodeWithTag("g6:status").assertTextContains("g6:view", substring = true)
            click("engine:native")
            click("stage:controls_close")
            for (mode in SpatialGalleryMode.entries) {
                click(mode.testTag)
            }
            click("stage:controls_toggle")
            click("engine:foundation")
            click("load:empty")
            click("load:error")
            click("load:ready")
            compose.onNodeWithTag("g6:status").assertTextContains("g6:foundation", substring = true)
        }
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }
}
