// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.publication

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import mobi.parchment.showcase.ShowcaseActivity
import mobi.parchment.showcase.domain.ShowcaseEngine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h420dp")
internal class PublicationNavigationTest {
    @get:Rule
    val compose = createEmptyComposeRule()
    private var scenario: ActivityScenario<ShowcaseActivity>? = null

    @After
    fun close() {
        scenario?.close()
    }

    @Test
    fun flatFeatureJumpWaitsForTheNativeAccordion() {
        start(ShowcaseEngine.FOUNDATION)
        click("g3:jump_feature")
        click("engine:native")
        click("load:ready")
        assertFeatureAt(11)
        // The scrubber and list share a padded leading edge. A pinned header must not shift the article.
        val leadingEdge =
            compose
                .onNodeWithTag("g3:scrubber")
                .fetchSemanticsNode()
                .positionInRoot.y
        val feature = compose.onNodeWithTag("g3:article_3006").fetchSemanticsNode()
        assertEquals(leadingEdge, feature.positionInRoot.y, 0f)
    }

    @Test
    fun nativeFeatureJumpAccountsForANewPrefaceInTheFlatList() {
        start(ShowcaseEngine.PARCHMENT_NATIVE)
        click("g3:jump_feature")
        click("g3:preface")
        click("engine:foundation")
        click("load:ready")
        assertFeatureAt(6)
    }

    @Test
    fun removingTheRequestedArticleCancelsTheJump() {
        start(ShowcaseEngine.FOUNDATION)
        click("g3:jump_feature")
        click("g3:remove_ch2")
        click("load:ready")
        compose.onNodeWithTag("g3:status").assertTextContains("first=0 ", substring = true)
        click("stage:controls_close")
        compose.onNodeWithTag("g3:article_3001").assertIsDisplayed()
    }

    @Test
    fun millionSurveyAndErrorStateRenderAcrossAllEngines() {
        start(ShowcaseEngine.PARCHMENT_NATIVE)
        click("load:ready")
        click("g3:jump_missing")
        compose.onNodeWithTag("g3:status").assertTextContains("fallback:$MISSING_ARTICLE_ID", substring = true)
        click("g3:jump_750k")
        compose.onNodeWithTag("g3:status").assertTextContains("mode=1M", substring = true)
        click("engine:view")
        click("g3:million")
        click("g3:million")
        click("engine:foundation")
        click("load:error")
        click("load:ready")
        click("stage:controls_close")
        compose.waitForIdle()
    }

    private fun start(engine: ShowcaseEngine) {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), ShowcaseActivity::class.java).apply {
                putExtra(ShowcaseActivity.EXTRA_SCREEN, "g3")
                putExtra(ShowcaseActivity.EXTRA_ENGINE, engine.code)
                putExtra(ShowcaseActivity.EXTRA_LOAD_STATE, "empty")
            }
        scenario = ActivityScenario.launch(intent)
        click("stage:controls_toggle")
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun assertFeatureAt(index: Int) {
        compose.onNodeWithTag("g3:status").assertTextContains("first=$index ", substring = true)
        click("stage:controls_close")
        compose.onNodeWithTag("g3:article_3006").assertIsDisplayed()
    }
}
