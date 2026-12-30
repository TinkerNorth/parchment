// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.social

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.view.allViews
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import mobi.parchment.showcase.ShowcaseActivity
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp")
internal class SocialShelfResetTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun resetReturnsTheMountedViewShelfToStartAndSavesItsNextPosition() {
        start(ShowcaseEngine.PARCHMENT_VIEW).use { scenario ->
            scenario.onFirstShelf { scrollToPositionWithOffset(3, 0) }
            scenario.onFirstShelf { assertEquals(3, firstVisiblePosition) }

            reset()

            scenario.onFirstShelf {
                assertEquals(0, firstVisiblePosition)
                assertEquals(0, getChildAt(0).left)
                scrollToPositionWithOffset(2, -12)
            }
            compose.waitForIdle()
            scenario.recreate()
            scenario.onFirstShelf {
                assertEquals(2, firstVisiblePosition)
                assertEquals(-12, getChildAt(0).left)
            }
        }
    }

    @Test
    fun resetReturnsTheMountedNativeShelfToStart() {
        checkComposeShelfReset(ShowcaseEngine.PARCHMENT_NATIVE)
    }

    @Test
    fun resetReturnsTheMountedFoundationShelfToStart() {
        checkComposeShelfReset(ShowcaseEngine.FOUNDATION)
    }

    private fun checkComposeShelfReset(engine: ShowcaseEngine) {
        start(engine).use {
            val firstCard = "g1:card_101_0"
            val horizontal = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)
            compose.onNode(horizontal and hasAnyDescendant(hasTestTag(firstCard))).performScrollToIndex(3)
            compose.onNodeWithTag("g1:card_101_3").assertIsDisplayed()
            compose.onNodeWithTag(firstCard).assertIsNotDisplayed()

            reset()

            compose.onNodeWithTag(firstCard).assertIsDisplayed()
        }
    }

    private fun start(engine: ShowcaseEngine): ActivityScenario<ShowcaseActivity> {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), ShowcaseActivity::class.java).apply {
                putExtra(ShowcaseActivity.EXTRA_SCREEN, "g1")
                putExtra(ShowcaseActivity.EXTRA_ENGINE, engine.code)
            }
        return ActivityScenario.launch(intent)
    }

    private fun ActivityScenario<ShowcaseActivity>.onFirstShelf(action: ListView<*>.() -> Unit) {
        compose.waitForIdle()
        onActivity { activity ->
            val views = activity.window.decorView.allViews
            val first = views.filterIsInstance<ListView<*>>().single { it.adapter?.getItemId(0) == 10_100L }
            first.action()
        }
    }

    private fun reset() {
        for (tag in listOf("stage:controls_toggle", "g1:reset", "stage:controls_close")) {
            compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        }
    }
}
