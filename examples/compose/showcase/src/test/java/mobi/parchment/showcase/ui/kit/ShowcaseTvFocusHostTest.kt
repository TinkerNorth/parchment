// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class ShowcaseTvFocusHostTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private class FocusHarness {
        val host = ShowcaseTvFocusHost()
        val item1Requester = FocusRequester()
        val item2Requester = FocusRequester()
        val otherRequester = FocusRequester()
        val plainChildRequester = FocusRequester()
        var showItem1 by mutableStateOf(true)
        var showPrimary by mutableStateOf(true)
        var railFocused = false
        var otherFocused = false
        var item1Focused = false
        var item2Focused = false
        var plainChildFocused = false
    }

    private fun mountFocusTree(
        activity: ComponentActivity,
        harness: FocusHarness,
    ) {
        val composeView = ComposeView(activity)
        activity.setContentView(composeView)
        composeView.setContent {
            CompositionLocalProvider(
                LocalShowcaseTvConfig provides ShowcaseTvConfig(isTv = true),
                LocalShowcaseTvFocusHost provides harness.host,
            ) {
                Column {
                    Box(
                        Modifier
                            .size(40.dp)
                            .focusRequester(harness.host.railControlsRequester)
                            .onFocusChanged { harness.railFocused = it.isFocused }
                            .focusable(),
                    )
                    Box(
                        Modifier
                            .size(40.dp)
                            .focusRequester(harness.otherRequester)
                            .onFocusChanged { harness.otherFocused = it.isFocused }
                            .focusable(),
                    )
                    StageFocusGroup(harness)
                }
            }
        }
        compose.waitForIdle()
    }

    @Composable
    private fun StageFocusGroup(harness: FocusHarness) {
        Box(Modifier.size(120.dp).focusRequester(harness.host.stageContentRequester).focusGroup()) {
            Column {
                if (harness.showItem1) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .focusRequester(harness.item1Requester)
                            .onFocusChanged { harness.item1Focused = it.isFocused }
                            .coastalTvFocusable(cornerRadius = 8.dp, makeFocusable = true),
                    )
                }
                if (harness.showPrimary) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .focusRequester(harness.host.stagePrimaryRequester)
                            .focusRequester(harness.item2Requester)
                            .onFocusChanged { harness.item2Focused = it.isFocused }
                            .coastalTvFocusable(cornerRadius = 8.dp, makeFocusable = true, scaleOnFocus = false),
                    )
                }
                Box(
                    Modifier
                        .size(24.dp)
                        .focusRequester(harness.plainChildRequester)
                        .onFocusChanged { harness.plainChildFocused = it.isFocused }
                        .focusable(),
                )
            }
        }
    }

    @Test
    fun tvFocusHostRestoresSavedStageNodeAndFallbacks() {
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            val harness = FocusHarness()
            mountFocusTree(controller.get(), harness)
            val host = harness.host

            verifyDetachedAndRailFocus(harness)
            verifyDirectNodeAndModalGuard(harness)
            verifyDetachedNodePrimaryAndGroupFallbacks(harness)

            compose.runOnIdle { host.railControlsRequester.requestFocusIfAttached(attached = true) }
            compose.waitForIdle()
            assertTrue(harness.railFocused)
        }
    }

    private fun verifyDetachedAndRailFocus(harness: FocusHarness) {
        val host = harness.host
        assertFalse(host.requestRailControlsFocus())
        assertFalse(host.requestStageContentFocus())
        assertFalse(host.restoreStageFocusAfterControls())
        host.railControlsRequester.requestFocusIfAttached(attached = false)

        host.railControlsAttached = true
        host.stageContentAttached = true
        host.stagePrimaryAttached = true
        host.armControls(fromTrigger = true)
        assertTrue(host.controlsOpenedFromTrigger)
        host.finishControls()
        assertFalse(host.controlsOpenedFromTrigger)

        compose.runOnIdle { assertTrue(host.requestRailControlsFocus()) }
        compose.waitForIdle()
        assertTrue(harness.railFocused)
    }

    private fun verifyDirectNodeAndModalGuard(harness: FocusHarness) {
        val host = harness.host
        compose.runOnIdle { harness.item1Requester.requestFocus() }
        compose.waitForIdle()
        assertTrue(harness.item1Focused)

        host.pushModal()
        assertTrue(host.isModalActive)
        compose.runOnIdle { harness.item2Requester.requestFocus() }
        compose.waitForIdle()
        host.popModal()
        assertFalse(host.isModalActive)

        compose.runOnIdle {
            harness.item1Requester.requestFocus()
            host.captureStageFocusBeforeControls()
            harness.otherRequester.requestFocus()
        }
        compose.waitForIdle()
        assertTrue(harness.otherFocused)

        compose.runOnIdle { assertTrue(host.restoreStageFocusAfterControls()) }
        compose.waitForIdle()
        assertTrue(harness.item1Focused)
    }

    private fun verifyDetachedNodePrimaryAndGroupFallbacks(harness: FocusHarness) {
        val host = harness.host
        compose.runOnIdle {
            host.captureStageFocusBeforeControls()
            harness.otherRequester.requestFocus()
            harness.showItem1 = false
        }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(host.restoreStageFocusAfterControls()) }
        compose.waitForIdle()
        assertTrue(harness.item2Focused)

        compose.runOnIdle {
            harness.showPrimary = false
            host.stagePrimaryAttached = false
        }
        compose.waitForIdle()
        compose.runOnIdle { harness.plainChildRequester.requestFocus() }
        compose.waitForIdle()
        assertTrue(harness.plainChildFocused)

        compose.runOnIdle {
            host.captureStageFocusBeforeControls()
            harness.otherRequester.requestFocus()
        }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(host.restoreStageFocusAfterControls()) }
        compose.waitForIdle()
        assertTrue(harness.plainChildFocused)

        compose.runOnIdle { harness.otherRequester.requestFocus() }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(host.requestStageContentFocus()) }
        compose.waitForIdle()
        assertTrue(harness.plainChildFocused)
    }

    @Test
    fun resolveShowcaseTvConfigHonorsOverridesAndUiMode() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()

        val forcedPhone = resolveShowcaseTvConfig(appContext, tvModeOverride = false)
        assertEquals(ShowcaseTvConfig.Phone, forcedPhone)

        val forcedTv = resolveShowcaseTvConfig(appContext, tvModeOverride = true)
        assertTrue(forcedTv.isTv)
        assertEquals(TV_TEXT_SCALE, forcedTv.textScale, 0.001f)
        assertTrue(forcedTv.overscanHorizontalDp > 0)
        assertTrue(forcedTv.overscanVerticalDp > 0)

        val phoneConfig =
            Configuration(appContext.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_TYPE_MASK.inv()) or Configuration.UI_MODE_TYPE_NORMAL
            }
        assertFalse(resolveShowcaseTvConfig(appContext.createConfigurationContext(phoneConfig)).isTv)

        val tvConfig =
            Configuration(appContext.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_TYPE_MASK.inv()) or Configuration.UI_MODE_TYPE_TELEVISION
            }
        assertTrue(resolveShowcaseTvConfig(appContext.createConfigurationContext(tvConfig)).isTv)
    }

    @Test
    fun coastalFocusIndicationEqualityAndBlockingModifiersWorkCleanly() {
        val a = CoastalFocusIndication(Color.White, Color.Blue, Color.Cyan, 8.dp, 2.dp)
        val same = CoastalFocusIndication(Color.White, Color.Blue, Color.Cyan, 8.dp, 2.dp)
        val diffHalo = CoastalFocusIndication(Color.Red, Color.Blue, Color.Cyan, 8.dp, 2.dp)
        val diffPressed = CoastalFocusIndication(Color.White, Color.Green, Color.Cyan, 8.dp, 2.dp)
        val diffWash = CoastalFocusIndication(Color.White, Color.Blue, Color.Yellow, 8.dp, 2.dp)
        val diffCorner = CoastalFocusIndication(Color.White, Color.Blue, Color.Cyan, 12.dp, 2.dp)
        val diffStroke = CoastalFocusIndication(Color.White, Color.Blue, Color.Cyan, 8.dp, 3.dp)

        assertEquals(a, a)
        assertEquals(a, same)
        assertEquals(a.hashCode(), same.hashCode())
        assertFalse(a.equals("not-indication"))
        assertNotEquals(a, diffHalo)
        assertNotEquals(a, diffPressed)
        assertNotEquals(a, diffWash)
        assertNotEquals(a, diffCorner)
        assertNotEquals(a, diffStroke)

        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val composeView = ComposeView(activity)
            activity.setContentView(composeView)
            composeView.setContent {
                Column {
                    Box(Modifier.size(20.dp).tvFocusBlocked(true).tvFocusTrapGroup())
                    Box(Modifier.size(20.dp).tvFocusBlocked(false))
                }
            }
            compose.waitForIdle()
        }
    }
}
