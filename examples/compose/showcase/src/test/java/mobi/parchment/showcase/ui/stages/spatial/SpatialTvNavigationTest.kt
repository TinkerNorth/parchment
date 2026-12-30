// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.spatial

import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import mobi.parchment.showcase.ShowcaseActivity
import mobi.parchment.showcase.data.buildSpatialArtifacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land")
internal class SpatialTvNavigationTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun downVisitsTheActionBarWithoutDismissingTheCard() {
        launch("deck").use { scenario ->
            val first = compose.onNodeWithTag("spatial_card_6001")
            first.assertIsFocused()
            press(scenario, KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(isFocused() and hasAnyAncestor(hasTestTag("spatial:deck_bar"))).assertIsDisplayed()
            compose.onNodeWithTag("spatial_deck_undo").assertTextContains("Undo (0)")
            first.assertIsDisplayed()
        }
    }

    @Test
    fun bRestoresTheLastCardAndItsFocusFromTheEmptyDeck() {
        val cards = buildSpatialArtifacts().items
        launch("deck").use { scenario ->
            for (card in cards) {
                compose.onNodeWithTag("spatial_card_${card.id}").assertIsFocused()
                press(scenario, KeyEvent.KEYCODE_DPAD_RIGHT)
            }
            val last = compose.onNodeWithTag("spatial_card_${cards.last().id}")
            last.assertDoesNotExist()
            compose.onNodeWithTag("spatial_deck_undo").assertTextContains("Undo (${cards.size})")
            val reset = compose.onNodeWithTag("spatial_deck_empty_reset")
            reset.assertIsDisplayed().assertIsFocused()
            press(scenario, KeyEvent.KEYCODE_BUTTON_B)
            reset.assertDoesNotExist()
            last.assertIsDisplayed().assertIsFocused()
            compose.onNodeWithTag("spatial_deck_undo").assertTextContains("Undo (${cards.size - 1})")
            compose.onNodeWithTag("home:header").assertDoesNotExist()
        }
    }

    @Test
    fun dismissingTheLastCardFromTheActionBarLeavesFocusOnTheAction() {
        val cards = buildSpatialArtifacts().items
        launch("deck").use { scenario ->
            compose.onNodeWithTag("spatial_card_${cards.first().id}").assertIsFocused()
            repeat(cards.size - 1) { press(scenario, KeyEvent.KEYCODE_DPAD_RIGHT) }
            compose.onNodeWithTag("spatial_card_${cards.last().id}").assertIsFocused()
            val like = compose.onNodeWithTag("spatial_deck_like")
            like.performSemanticsAction(SemanticsActions.RequestFocus)
            like.assertIsFocused()
            press(scenario, KeyEvent.KEYCODE_DPAD_CENTER)
            compose.onNodeWithTag("spatial_deck_empty_reset").assertIsDisplayed()
            like.assertIsFocused()
            press(scenario, KeyEvent.KEYCODE_BUTTON_B)
            compose.onNodeWithTag("home:header").assertIsDisplayed()
        }
    }

    @Test
    fun rightTwicePinsTheCenteredThirdCard() = pinThirdCard(LayoutDirection.Ltr, KeyEvent.KEYCODE_DPAD_RIGHT)

    @Test
    @Config(qualifiers = "ar-ldrtl-w960dp-h540dp-land")
    fun leftTwicePinsTheCenteredThirdCardInRtl() = pinThirdCard(LayoutDirection.Rtl, KeyEvent.KEYCODE_DPAD_LEFT)

    private fun pinThirdCard(
        direction: LayoutDirection,
        forward: Int,
    ) {
        launch("cube").use { scenario ->
            val stage = compose.onNodeWithTag("spatial_stage").fetchSemanticsNode()
            assertEquals(direction, stage.layoutInfo.layoutDirection)
            val center = stage.boundsInRoot.center.x
            for (id in 6001..6003) {
                if (id > 6001) press(scenario, forward)
                val card = compose.onNodeWithTag("spatial_card_$id").assertIsDisplayed().assertIsFocused()
                assertEquals(
                    "Card $id",
                    center,
                    card
                        .fetchSemanticsNode()
                        .boundsInRoot.center.x,
                    1f,
                )
            }
            val star = compose.onNodeWithTag("spatial_card_star_6003")
            star.assertContentDescriptionEquals("Pin Spruce Reach")
            press(scenario, KeyEvent.KEYCODE_DPAD_CENTER)
            star.assertContentDescriptionEquals("Pinned Spruce Reach")
            compose.onNodeWithTag("spatial_card_6003").assertIsFocused()
            press(scenario, KeyEvent.KEYCODE_MENU)
            compose.onNodeWithTag("g6:status").assertTextContains("action=pin:6003 pinned=1", substring = true)
        }
    }

    private fun launch(mode: String): ActivityScenario<ShowcaseActivity> {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), ShowcaseActivity::class.java).apply {
                putExtra(ShowcaseActivity.EXTRA_SCREEN, "g6")
                putExtra(ShowcaseActivity.EXTRA_ENGINE, "native")
                putExtra(ShowcaseActivity.EXTRA_TV_MODE, true)
                putExtra(ShowcaseActivity.EXTRA_SPATIAL_MODE, mode)
            }
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        return ActivityScenario.launch(intent)
    }

    private fun press(
        scenario: ActivityScenario<ShowcaseActivity>,
        code: Int,
    ) {
        scenario.onActivity {
            val decor = it.window.decorView
            assertTrue("Key $code", decor.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)))
            val released = decor.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            if (code == KeyEvent.KEYCODE_BUTTON_B) assertTrue(released)
        }
        compose.waitForIdle()
    }
}
