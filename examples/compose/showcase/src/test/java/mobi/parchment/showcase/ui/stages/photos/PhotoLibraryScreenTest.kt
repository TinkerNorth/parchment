// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.photos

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
import androidx.core.view.allViews
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import mobi.parchment.compose.ParchmentCarouselController
import mobi.parchment.showcase.ShowcaseActivity
import mobi.parchment.showcase.ui.viewhost.resolveViewCarouselPageState
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ShelfStateStore
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h720dp")
internal class PhotoLibraryScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun cyclesAllModesEnginesControlsDetailLifecycleAndLoadStates() {
        launchPhotoStage(engine = "native", photoMode = "grid").use {
            compose.onNodeWithTag("g2:photo_2001").assertIsDisplayed()
            click("g2:photo_2002")

            for (modeTag in listOf("g2:mode_masonry", "g2:mode_justified", "g2:mode_carousel", "g2:mode_pattern")) {
                click(modeTag)
            }

            click("stage:controls_toggle")
            click("g2:prepend")
            click("g2:lasso_demo")
            click("g2:zoom_out")
            click("g2:zoom_in")
            click("g2:drop_sel")
            click("showcase:fold_toggle")
            click("engine:view")
            click("stage:controls_close")

            for (modeTag in listOf("g2:mode_masonry", "g2:mode_justified", "g2:mode_carousel")) {
                click(modeTag)
            }
            click("stage:controls_toggle")
            click("g2:carousel_preset")
            click("g2:carousel_vertical")
            click("g2:carousel_circular")
            click("g2:carousel_indicator_style")
            click("engine:foundation")
            click("stage:controls_close")
            compose.onNodeWithTag("g2:mode_carousel").assertIsDisplayed()

            click("g2:mode_masonry")
            click("g2:mode_pattern")

            click("stage:controls_toggle")
            click("g2:detail")
            compose.onNodeWithTag("g2:detail_overlay").assertIsDisplayed()
            click("g2:back_cancel")
            compose.onNodeWithTag("g2:detail_overlay").assertIsDisplayed()
            click("g2:back_commit")

            click("load:empty")
            click("load:error")
            click("load:ready")
            compose.onNodeWithTag("g2:status").assertTextContains("g2:foundation", substring = true)
        }
    }

    @Test
    fun tvModeHandlesShortcutKeysDetailFocusAndViewCarouselInterpolation() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        launchPhotoStage(engine = "view", photoMode = "carousel", tvMode = true).use { scenario ->
            compose.waitForIdle()
            scenario.onActivity { activity ->
                val carousel =
                    activity.window.decorView.allViews
                        .filterIsInstance<MaskedCarouselView<*>>()
                        .firstOrNull()
                assertTrue("Expected mounted MaskedCarouselView", carousel != null)
                val mounted = requireNotNull(carousel)
                val controller = ParchmentCarouselController(ShelfStateStore())
                mounted.scrollToPosition(1)
                mounted.scrollBy(20, 0)
                mounted.scrollToPosition(requireNotNull(mounted.adapter).count - 1)
                assertTrue(resolveViewCarouselPageState(controller, 6, circular = true).activePage == 0)
            }
            compose.waitForIdle()

            click("tv:engine_native")
            val firstPhoto = compose.onNodeWithTag("g2:photo_2001")
            firstPhoto.performSemanticsAction(SemanticsActions.RequestFocus)
            firstPhoto.performKeyInput { pressKey(Key.ButtonR1) }
            compose.waitForIdle()
            click("g2:mode_pattern")
            click("g2:photo_2001")
            compose.onNodeWithTag("g2:detail_overlay").assertIsDisplayed()
            click("g2:detail_close")
            compose.waitForIdle()
        }
    }

    private fun launchPhotoStage(
        engine: String,
        photoMode: String,
        tvMode: Boolean = false,
    ): ActivityScenario<ShowcaseActivity> {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), ShowcaseActivity::class.java).apply {
                putExtra(ShowcaseActivity.EXTRA_SCREEN, "g2")
                putExtra(ShowcaseActivity.EXTRA_ENGINE, engine)
                putExtra(ShowcaseActivity.EXTRA_PHOTO_MODE, photoMode)
                if (tvMode) putExtra(ShowcaseActivity.EXTRA_TV_MODE, true)
            }
        return ActivityScenario.launch(intent)
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }
}
