// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.home

import android.content.Intent
import android.view.View
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import mobi.parchment.showcase.R
import mobi.parchment.showcase.ShowcaseActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-mdpi")
internal class HomeRestorationTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun returningFromStudioKeepsTheCardInPlaceWithPartlyVisibleSpotlights() = checkBounds()

    @Test
    @Config(qualifiers = "w411dp-h750dp-port-mdpi")
    fun returningFromStudioKeepsTheCardInPlaceWithOnlyTopicsVisible() = checkBounds()

    @Test
    @Config(qualifiers = "w411dp-h1500dp-port-mdpi")
    fun returningFromStudioKeepsTheCardInPlaceWhenHomeFits() = checkBounds()

    @Test
    fun resizingInStudioPreservesTheCardEdgesWithinTheSameHomeLayout() = checkBounds(Action.RESIZE)

    @Test
    fun recreatingHomeKeepsTheLastCardInPlace() = checkBounds(Action.RECREATE)

    private fun checkBounds(action: Action = Action.VISIT_STUDIO) {
        val intent = Intent(ApplicationProvider.getApplicationContext(), ShowcaseActivity::class.java)
        ActivityScenario.launch<ShowcaseActivity>(intent).use { scenario ->
            val tag = "home:topic_custom"
            val card = compose.onNodeWithTag(tag)
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag(tag))
            val before = card.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val viewport = compose.onRoot()
            val oldWidth = viewport.fetchSemanticsNode().size.width
            val newWidth = if (action == Action.RESIZE) 356 else oldWidth
            if (action == Action.RECREATE) {
                scenario.recreate()
            } else {
                card.performClick()
                compose.onNodeWithTag("custom:stage").assertIsDisplayed()
                if (action == Action.RESIZE) {
                    // Both widths keep the two spotlight cards side by side.
                    scenario.onActivity { activity ->
                        val root = checkNotNull(activity.findViewById<View>(R.id.showcase_compose_root))
                        root.layoutParams = root.layoutParams.apply { width = newWidth }
                    }
                    assertEquals(newWidth, viewport.fetchSemanticsNode().size.width)
                }
                compose.onNodeWithTag("stage:back").performClick()
                compose.onNodeWithTag("custom:stage").assertDoesNotExist()
            }
            val after = card.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertEquals(before.copy(right = before.right + (newWidth - oldWidth)), after)
        }
    }

    private enum class Action { VISIT_STUDIO, RESIZE, RECREATE }
}
