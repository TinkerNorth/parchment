// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.social

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextContains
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
import org.junit.Assert.assertTrue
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
            scenario.onShelf(101L) { scrollToPositionWithOffset(3, 0) }
            scenario.onShelf(101L) { assertEquals(3, firstVisiblePosition) }

            controls("g1:reset")

            scenario.onShelf(101L) {
                assertEquals(0, firstVisiblePosition)
                assertEquals(0, getChildAt(0).left)
                scrollToPositionWithOffset(2, -12)
            }
            compose.waitForIdle()
            scenario.recreate()
            scenario.onShelf(101L) {
                assertEquals(2, firstVisiblePosition)
                assertEquals(-12, getChildAt(0).left)
            }
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h960dp")
    fun hidingAndReorderingShelvesKeepsTheReadingWithItsIdThroughRecreation() {
        start(ShowcaseEngine.PARCHMENT_VIEW).use { scenario ->
            scenario.onShelf(101L) { scrollToPositionWithOffset(3, -12) }
            scenario.onShelf(101L) { assertReading(10_103L, -12) }
            controls("load:empty")
            scenario.assertNoShelves()
            controls("g1:move_s4")
            scenario.recreate()
            scenario.assertNoShelves()

            controls("load:ready")
            var movedTop = 0
            scenario.onShelf(104L) {
                assertReading(10_400L, 0)
                movedTop = windowTop()
            }
            scenario.onShelf(101L) {
                assertTrue("Shelf 4 must precede shelf 1", movedTop < windowTop())
                assertReading(10_103L, -12)
                assertTrue(performItemClick(getChildAt(0), firstVisiblePosition, 10_103L))
            }

            // The click belongs to shelf 1, even though shelf 4 now occupies its old slot.
            click("stage:controls_toggle")
            compose.onNodeWithTag("g1:status").assertTextContains("top=104 react=4 ", substring = true)
            click("g1:delete_first")
            compose.onNodeWithTag("g1:status").assertTextContains("shelves=5 top=101 react=2 ", substring = true)
            click("stage:controls_close")
            scenario.onShelf(101L) {
                assertEquals(movedTop, windowTop())
                assertReading(10_103L, -12)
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

            controls("g1:reset")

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

    private fun ActivityScenario<ShowcaseActivity>.assertNoShelves() {
        compose.waitForIdle()
        onActivity { activity ->
            val views = activity.window.decorView.allViews
            assertTrue(views.none { it is ListView<*> })
        }
    }

    private fun ListView<*>.windowTop(): Int {
        val location = IntArray(2)
        getLocationInWindow(location)
        return location[1]
    }

    private fun ListView<*>.assertReading(
        id: Long,
        left: Int,
    ) {
        assertEquals(id, requireNotNull(adapter).getItemId(firstVisiblePosition))
        assertEquals(left, getChildAt(0).left)
    }

    private fun ActivityScenario<ShowcaseActivity>.onShelf(
        id: Long,
        action: ListView<*>.() -> Unit,
    ) {
        compose.waitForIdle()
        onActivity { activity ->
            val views = activity.window.decorView.allViews
            val shelf = views.filterIsInstance<ListView<*>>().single { it.adapter?.getItemId(0) == id * 100 }
            shelf.action()
        }
    }

    private fun controls(action: String) {
        click("stage:controls_toggle")
        click(action)
        click("stage:controls_close")
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
    }
}
