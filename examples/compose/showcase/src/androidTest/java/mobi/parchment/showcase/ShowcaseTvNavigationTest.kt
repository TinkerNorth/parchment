// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.content.ComponentCallbacks2
import android.content.Intent
import android.graphics.Rect
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.isNotEmpty
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import mobi.parchment.showcase.data.buildSpatialArtifacts
import mobi.parchment.showcase.domain.ShowcaseScreen
import mobi.parchment.showcase.domain.SpatialGalleryMode
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvConfig
import mobi.parchment.showcase.ui.kit.ShowcaseTvConfig
import mobi.parchment.showcase.ui.shell.ShowcaseAppRoot
import mobi.parchment.showcase.ui.stages.social.SOCIAL_CARD_WIDTH_DP
import mobi.parchment.widget.adapterview.AbstractAdapterView
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShowcaseTvNavigationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ui = ShowcaseUiDriver(instrumentation)

    @Test
    fun tvOverscanNavRailHintBarEngineSwitchAndCompositionLocalOverride() {
        launchTvShowcase().use { scenario ->
            assertTvOverscanBounds(scenario)
            assertNotNull(ui.awaitNode("tv:nav_rail"))
            assertNotNull(ui.awaitNode("tv:hint_bar"))
            ui.awaitStatus("home:header", "Parchment")
            ui.awaitStatus("home:hero_atlas", "Tidal atlas")

            ui.awaitStatus("tv:sound_toggle", "Sound: On")
            ui.clickTag("tv:sound_toggle")
            ui.awaitStatus("tv:sound_toggle", "Sound: Off")
            ui.clickTag("tv:sound_toggle")
            ui.awaitStatus("tv:sound_toggle", "Sound: On")

            ui.clickTag("tv:nav_g1")
            assertNotNull(ui.awaitNode("stage:controls_toggle"))
            assertNotNull(ui.awaitNode("tv:engine_foundation"))
            assertNotNull(ui.awaitNode("tv:sound_toggle"))
            assertTvRailFits1080pBudget(scenario)
            val topBackNode =
                ui.freshRoot()?.let { root ->
                    ui.findNode(root) { it.viewIdResourceName == "stage:back" }
                }
            assertNull("TV left rail must replace phone top bar (stage:back)", topBackNode)

            ui.clickTag("tv:engine_view")
            ui.openControls()
            ui.awaitStatus("g1:status", "g1:view")
            ui.closeControls()
            ui.clickTag("tv:engine_foundation")
            ui.openControls()
            ui.awaitStatus("g1:status", "g1:foundation")
            ui.closeControls()

            scenario.onActivity { activity ->
                val composeView = activity.findViewById<ComposeView>(R.id.showcase_compose_root)
                val cache = activity.artworkCache
                composeView.setContent {
                    CompositionLocalProvider(LocalShowcaseTvConfig provides ShowcaseTvConfig.television(activity)) {
                        ShowcaseAppRoot(initialScreen = ShowcaseScreen.HOME, artworkCache = cache)
                    }
                }
            }
            ui.waitForIdle()
            assertNotNull(ui.awaitNode("tv:nav_rail"))
            assertNotNull(ui.awaitNode("tv:hint_bar"))
        }
    }

    private fun assertTvOverscanBounds(scenario: ActivityScenario<ShowcaseActivity>) {
        var density = 1f
        val decorRect = Rect()
        scenario.onActivity { activity ->
            density = activity.resources.displayMetrics.density
            val visible = activity.window.decorView.getGlobalVisibleRect(decorRect)
            assertTrue("Decor view must have visible bounds", visible)
        }
        val overscanNode = ui.awaitNode("tv:overscan_root")
        val overscanRect = Rect().also(overscanNode::getBoundsInScreen)
        val expectedMinH = (TV_OVERSCAN_HORIZONTAL_DP * density).toInt() - OVERSCAN_TOLERANCE_PX
        val expectedMinV = (TV_OVERSCAN_VERTICAL_DP * density).toInt() - OVERSCAN_TOLERANCE_PX
        assertTrue(
            "Expected >= 48dp left overscan: decor=$decorRect overscan=$overscanRect minH=$expectedMinH",
            overscanRect.left - decorRect.left >= expectedMinH,
        )
        assertTrue(
            "Expected >= 48dp right overscan: decor=$decorRect overscan=$overscanRect minH=$expectedMinH",
            decorRect.right - overscanRect.right >= expectedMinH,
        )
        assertTrue(
            "Expected >= 27dp vertical overscan: decor=$decorRect overscan=$overscanRect minV=$expectedMinV",
            overscanRect.top - decorRect.top >= expectedMinV &&
                decorRect.bottom - overscanRect.bottom >= expectedMinV,
        )
    }

    private fun assertTvRailFits1080pBudget(scenario: ActivityScenario<ShowcaseActivity>) {
        var density = 1f
        scenario.onActivity { activity ->
            density = activity.resources.displayMetrics.density
        }
        val railRect = Rect().also(ui.awaitNode("tv:nav_rail")::getBoundsInScreen)
        val soundRect = Rect().also(ui.awaitNode("tv:sound_toggle")::getBoundsInScreen)
        val controlsRect = Rect().also(ui.awaitNode("stage:controls_toggle")::getBoundsInScreen)
        val foundationRect = Rect().also(ui.awaitNode("tv:engine_foundation")::getBoundsInScreen)
        val requiredHeightDp = (soundRect.bottom - railRect.top) / density
        assertTrue(
            "TV Nav Rail content (${requiredHeightDp}dp) must fit inside 486dp 1080p TV overscan height " +
                "(rail=$railRect sound=$soundRect controls=$controlsRect foundation=$foundationRect)",
            requiredHeightDp <= TV_1080P_USABLE_HEIGHT_DP &&
                soundRect.bottom <= railRect.bottom &&
                controlsRect.bottom <= railRect.bottom &&
                foundationRect.bottom <= railRect.bottom,
        )
    }

    @Test
    fun tvCarouselRightExpandsTheNextPhotoAndBackRestoresItsFocusAndWidth() {
        launchTvShowcase(screen = "g2", engine = "native", photoMode = "carousel").use {
            val first = "g2:photo_2001"
            val second = "g2:photo_2002"
            val heroWidth = awaitCarouselHero(first, second)
            injectKey(KeyEvent.KEYCODE_DPAD_RIGHT, InputDevice.SOURCE_DPAD)
            awaitCarouselHero(second, first, heroWidth)

            injectKey(KeyEvent.KEYCODE_MENU, InputDevice.SOURCE_KEYBOARD)
            awaitFocusedTag("stage:controls_close")
            ui.awaitStatus("g2:status", "mode=carousel")
            injectKey(KeyEvent.KEYCODE_BACK, InputDevice.SOURCE_DPAD)
            ui.awaitTagGone("tv:controls_drawer")
            awaitCarouselHero(second, first, heroWidth)
        }
    }

    // Focus moves before the carousel finishes expanding the new hero.
    private fun awaitCarouselHero(
        hero: String,
        preview: String,
        expectedWidth: Int? = null,
    ): Int {
        awaitFocusedTag(hero)
        val deadline = SystemClock.uptimeMillis() + FOCUS_POLL_TIMEOUT_MS
        var previousWidth = 0
        var lastBounds = "<none>"
        while (SystemClock.uptimeMillis() < deadline) {
            val root = ui.freshRoot()
            val focused = root?.let { ui.findNode(it) { node -> node.isFocused && node.viewIdResourceName == hero } }
            val neighbor = root?.let { ui.findNode(it) { node -> node.viewIdResourceName == preview } }
            val heroBounds = Rect()
            val previewBounds = Rect()
            focused?.getBoundsInScreen(heroBounds)
            neighbor?.getBoundsInScreen(previewBounds)
            val width = heroBounds.width()
            lastBounds = "$hero=$heroBounds, $preview=$previewBounds"
            val expanded = previewBounds.width() in 1 until width
            val matchesHero = expectedWidth == null || width == expectedWidth
            if (expanded && matchesHero && width == previousWidth) {
                return width
            }
            previousWidth = if (expanded) width else 0
            SystemClock.sleep(FOCUS_POLL_INTERVAL_MS)
        }
        throw AssertionError("Expected focused hero '$hero' at width $expectedWidth, last bounds $lastBounds")
    }

    @Test
    fun tvControlsAndPhotoDetailOverlayFocusTrapAndBackRestore() {
        launchTvShowcase(screen = "g2", engine = "native").use { scenario ->
            val rail = Rect().also(ui.awaitNode("tv:nav_rail")::getBoundsInScreen)
            assertNotNull(ui.awaitNode("g2:photo_2001"))
            awaitFocusedTag("g2:photo_2001")

            // Open Controls via KEYCODE_MENU from photo 2002 and verify BACK restores focus to photo 2002.
            focusTag("g2:photo_2002")
            awaitFocusedTag("g2:photo_2002")
            injectKey(KeyEvent.KEYCODE_MENU, InputDevice.SOURCE_KEYBOARD)
            assertNotNull(ui.awaitNode("tv:controls_drawer"))
            val scrim = Rect().also(ui.awaitNode("controls:scrim")::getBoundsInScreen)
            assertTrue("Controls scrim $scrim must cover the navigation rail $rail", scrim.contains(rail))
            awaitFocusedTag("stage:controls_close")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            ui.waitForIdle()
            ui.awaitTagGone("tv:controls_drawer")
            awaitFocusedTag("g2:photo_2002")

            // Open right TV Controls drawer via trigger and verify focus trap + BACK restoration.
            ui.clickTag("stage:controls_toggle")
            assertNotNull(ui.awaitNode("tv:controls_drawer"))
            awaitFocusedTag("stage:controls_close")
            repeat(TRAP_PROBE_STEPS) {
                injectKey(KeyEvent.KEYCODE_DPAD_LEFT, InputDevice.SOURCE_DPAD)
                assertFocusNotInTags("tv:nav_rail", "tv:nav_home", "tv:nav_g2", "g2:photo_2001")
            }
            injectKey(KeyEvent.KEYCODE_DPAD_DOWN, InputDevice.SOURCE_DPAD)
            assertFocusNotInTags("tv:nav_rail", "tv:nav_home", "g2:photo_2001")

            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            ui.waitForIdle()
            ui.awaitTagGone("tv:controls_drawer")
            awaitFocusedTag("stage:controls_toggle")

            // Open PhotoDetailOverlay on photo 2001, verify TV hint text, focus trap, and exact restoration.
            ui.clickTag("g2:photo_2001")
            assertNotNull(ui.awaitNode("g2:detail_overlay"))
            val detail = Rect().also(ui.awaitNode("g2:detail_overlay")::getBoundsInScreen)
            assertTrue("Photo detail $detail must cover the navigation rail $rail", detail.contains(rail))
            ui.awaitStatus("g2:detail_overlay", "Press Back to return to gallery.")
            awaitFocusedTag("g2:detail_close")
            repeat(TRAP_PROBE_STEPS) {
                injectKey(KeyEvent.KEYCODE_DPAD_LEFT, InputDevice.SOURCE_DPAD)
                assertFocusNotInTags("tv:nav_rail", "tv:nav_home", "g2:photo_2001", "stage:controls_toggle")
            }
            injectKey(KeyEvent.KEYCODE_DPAD_DOWN, InputDevice.SOURCE_DPAD)
            assertFocusNotInTags("tv:nav_rail", "g2:photo_2001")

            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            ui.waitForIdle()
            ui.awaitTagGone("g2:detail_overlay")
            awaitFocusedTag("g2:photo_2001")
        }
    }

    @Test
    fun tvMenuAndStartLeaveTheDrawerBehindPhotoDetail() {
        launchTvShowcase(screen = "g2", engine = "native").use { scenario ->
            awaitFocusedTag("g2:photo_2001")
            injectKey(KeyEvent.KEYCODE_MENU, InputDevice.SOURCE_KEYBOARD) {
                awaitFocusedTag("stage:controls_close")
            }
            awaitFocusedTag("stage:controls_close")
            val shortcuts =
                listOf(
                    KeyEvent.KEYCODE_MENU to InputDevice.SOURCE_KEYBOARD,
                    KeyEvent.KEYCODE_BUTTON_START to InputDevice.SOURCE_GAMEPAD,
                )
            for ((key, source) in shortcuts) {
                ui.clickTag("g2:detail")
                awaitFocusedTag("g2:detail_close")
                injectKey(key, source)
                awaitFocusedTag("g2:detail_close")
                scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                ui.awaitTagGone("g2:detail_overlay")
                awaitFocusedTag("g2:detail")
            }
            injectKey(KeyEvent.KEYCODE_BUTTON_START, InputDevice.SOURCE_GAMEPAD) {
                awaitFocusedTag("g2:photo_2001")
            }
            ui.awaitTagGone("tv:controls_drawer")
            awaitFocusedTag("g2:photo_2001")
        }
    }

    @Test
    fun tvDpadTraversalG1G3G4AndViewHostParity() {
        launchTvShowcase(screen = "g1", engine = "native").use { scenario ->
            assertNotNull(ui.awaitNode("g1:card_101_0"))
            focusTag("g1:card_101_0")
            repeat(G1_SHELF_SCROLL_STEPS) { injectKey(KeyEvent.KEYCODE_DPAD_RIGHT, InputDevice.SOURCE_DPAD) }
            awaitFocusedTag("g1:card_101_4")
            assertG1CardFullyRevealed(scenario, "g1:card_101_4")
            ui.clickTag("g1:card_101_4")
            ui.openControls()
            ui.awaitStatus("g1:status", "react=2")
            ui.closeControls()
            ui.clickTag("g1:shelf_down_101")
            ui.openControls()
            ui.awaitStatus("g1:status", "top=102")
            ui.closeControls()
            ui.clickTag("tv:engine_view")
            assertViewHostItemsFocusable(scenario, "G1(view)")
        }

        launchTvShowcase(screen = "g3", engine = "native").use { scenario ->
            assertNotNull(ui.awaitNode("g3:scrubber"))
            assertNotNull(ui.awaitNode("g3:article_3001"))
            injectKey(KeyEvent.KEYCODE_DPAD_DOWN, InputDevice.SOURCE_DPAD)
            injectKey(KeyEvent.KEYCODE_DPAD_DOWN, InputDevice.SOURCE_DPAD)
            ui.openControls()
            ui.clickTag("g3:million")
            ui.awaitStatus("g3:status", "g3:native mode=1M")
            ui.closeControls()
            assertNotNull(ui.awaitNode("g3:archive_0"))
            focusTag("g3:archive_0")
            injectKey(KeyEvent.KEYCODE_BUTTON_R1, InputDevice.SOURCE_GAMEPAD)
            awaitFocusedTag("g3:archive_750000")
            ui.openControls()
            ui.awaitStatus("g3:status", "jump=jump:750000")
            ui.closeControls()
            ui.clickTag("tv:engine_view")
            assertViewHostItemsFocusable(scenario, "G3(view 1M)")
        }

        launchTvShowcase(screen = "g4", engine = "native").use { scenario ->
            assertNotNull(ui.awaitNode("g4:note_4001"))
            focusTag("g4:note_4001")
            injectKey(KeyEvent.KEYCODE_BUTTON_R1, InputDevice.SOURCE_GAMEPAD)
            ui.openControls()
            ui.awaitStatus("g4:status", "note=1")
            ui.closeControls()
            ui.clickTag("tv:engine_view")
            assertViewHostItemsFocusable(scenario, "G4(view)")
        }
    }

    @Test
    fun tvDpadTraversalG5G6G7AndTrimMemoryHardening() {
        launchTvShowcase(screen = "g5", engine = "native").use { scenario ->
            assertNotNull(ui.awaitNode("g5:clip_5001"))
            focusTag("g5:clip_5001")
            injectKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, InputDevice.SOURCE_KEYBOARD)
            ui.awaitStatus("g5:clip_5001", "PAUSED")
            injectKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, InputDevice.SOURCE_KEYBOARD)
            injectKey(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, InputDevice.SOURCE_KEYBOARD)
            injectKey(KeyEvent.KEYCODE_BUTTON_R1, InputDevice.SOURCE_GAMEPAD)
            ui.openControls()
            ui.awaitStatus("g5:status", "pos=15000")
            ui.awaitStatus("g5:status", "pages=0,1")
            ui.closeControls()
            ui.clickTag("tv:engine_view")
            assertViewHostItemsFocusable(scenario, "G5(view)")
        }

        launchTvShowcase(screen = "g6", engine = "view").use { scenario ->
            assertNotNull(ui.awaitNode("spatial_stage"))
            assertViewHostItemsFocusable(scenario, "G6(view)")
            scenario.onActivity { activity ->
                activity.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
            }
            ui.waitForIdle()
            assertNotNull(ui.awaitNode("spatial_stage"))
        }

        launchTvShowcase(screen = "custom", engine = "native").use { scenario ->
            assertNotNull(ui.awaitNode("custom:plate_2500"))
            focusTag("custom:plate_2500")
            injectKey(KeyEvent.KEYCODE_BUTTON_R1, InputDevice.SOURCE_GAMEPAD)
            ui.openControls()
            ui.awaitStatus("custom:status", "layout=grid")
            ui.closeControls()
            ui.clickTag("tv:engine_view")
            assertViewHostItemsFocusable(scenario, "G7(view)")
        }
    }

    @Test
    fun tvGamepadModeCyclingAndCardDeckDismissUndo() {
        assertG2GamepadModeAndPresetCycling()
        assertG6GamepadCycleAndDeckDismissUndo()
    }

    @Test
    fun tvGamepadBRestoresTheLastFocusedCardFromTheEmptyDeck() {
        val cards = buildSpatialArtifacts().items
        launchTvShowcase(screen = "g6", engine = "native", spatialMode = "deck").use {
            for (card in cards) {
                awaitFocusedTag("spatial_card_${card.id}")
                injectKey(KeyEvent.KEYCODE_DPAD_RIGHT, InputDevice.SOURCE_DPAD)
            }
            awaitFocusedTag("spatial_deck_empty_reset")
            val lastTag = "spatial_card_${cards.last().id}"
            ui.awaitTagGone(lastTag)
            injectKey(KeyEvent.KEYCODE_BUTTON_B, InputDevice.SOURCE_GAMEPAD)
            awaitFocusedTag(lastTag)
            ui.awaitTagGone("spatial_deck_empty_reset")
            ui.openControls()
            ui.awaitStatus("g6:status", "top=${cards.lastIndex} dismissed=${cards.lastIndex} action=undo")
            ui.closeControls()
        }
    }

    private fun assertG2GamepadModeAndPresetCycling() {
        launchTvShowcase(screen = "g2", engine = "native").use {
            assertNotNull(ui.awaitNode("g2:photo_2001"))
            awaitFocusedTag("g2:photo_2001")
            injectKey(KeyEvent.KEYCODE_BUTTON_R1, InputDevice.SOURCE_GAMEPAD)
            awaitFocusedTag("g2:photo_2001")
            ui.openControls()
            ui.awaitStatus("g2:status", "mode=masonry")
            ui.closeControls()
            focusTag("g2:photo_2001")
            injectKey(KeyEvent.KEYCODE_BUTTON_R1, InputDevice.SOURCE_GAMEPAD)
            awaitFocusedTag("g2:photo_2001")
            injectKey(KeyEvent.KEYCODE_BUTTON_R1, InputDevice.SOURCE_GAMEPAD)
            awaitFocusedTag("g2:photo_2001")
            ui.openControls()
            ui.awaitStatus("g2:status", "mode=carousel")
            ui.closeControls()
            focusTag("g2:photo_2001")
            injectKey(KeyEvent.KEYCODE_CHANNEL_UP, InputDevice.SOURCE_KEYBOARD)
            ui.openControls()
            ui.awaitStatus("g2:status", "preset=uncontained")
            ui.closeControls()
            focusTag("g2:photo_2001")
            injectKey(KeyEvent.KEYCODE_BUTTON_L1, InputDevice.SOURCE_GAMEPAD)
            awaitFocusedTag("g2:photo_2001")
            ui.openControls()
            ui.awaitStatus("g2:status", "mode=justified")
            ui.closeControls()
        }
    }

    private fun assertG6GamepadCycleAndDeckDismissUndo() {
        launchTvShowcase(screen = "g6", engine = "native").use {
            assertNotNull(ui.awaitNode("spatial_card_6001"))
            awaitFocusedTag("spatial_card_6001")
            repeat(SpatialGalleryMode.entries.size - 1) {
                injectKey(KeyEvent.KEYCODE_BUTTON_R1, InputDevice.SOURCE_GAMEPAD)
                awaitFocusedTag("spatial_card_6001")
            }
            ui.openControls()
            ui.awaitStatus("g6:status", "mode=deck")
            ui.closeControls()
            focusDeckCardAfterControls("spatial_card_6001")
            injectKey(KeyEvent.KEYCODE_DPAD_RIGHT, InputDevice.SOURCE_DPAD)
            ui.openControls()
            ui.awaitStatus("g6:status", "mode=deck circular=false top=1 dismissed=1 action=dismiss:right")
            ui.closeControls()

            focusDeckCardAfterControls("spatial_card_6002")
            injectKey(KeyEvent.KEYCODE_DPAD_LEFT, InputDevice.SOURCE_DPAD)
            ui.openControls()
            ui.awaitStatus("g6:status", "top=2 dismissed=2 action=dismiss:left")
            ui.closeControls()

            focusDeckCardAfterControls("spatial_card_6003")
            injectKey(KeyEvent.KEYCODE_BUTTON_B, InputDevice.SOURCE_GAMEPAD)
            ui.openControls()
            ui.awaitStatus("g6:status", "top=1 dismissed=1")
            ui.closeControls()

            focusDeckCardAfterControls("spatial_card_6002")
            injectKey(KeyEvent.KEYCODE_BUTTON_B, InputDevice.SOURCE_GAMEPAD)
            ui.openControls()
            ui.awaitStatus("g6:status", "top=0 dismissed=0")
            ui.closeControls()

            focusDeckCardAfterControls("spatial_card_6001")
            injectKey(KeyEvent.KEYCODE_BUTTON_R1, InputDevice.SOURCE_GAMEPAD)
            awaitFocusedTag("spatial_card_6001")
            ui.openControls()
            ui.awaitStatus("g6:status", "mode=coverflow")
            ui.closeControls()

            injectKey(KeyEvent.KEYCODE_BUTTON_B, InputDevice.SOURCE_GAMEPAD)
            ui.awaitStatus("home:header", "Parchment")
        }
    }

    private fun focusDeckCardAfterControls(tag: String) {
        // Closing the drawer restores the rail on the next frame. A directional fallback
        // on a deck card would dismiss it, so confirm both focus transitions explicitly.
        awaitFocusedTag("stage:controls_toggle")
        val card = ui.awaitNode(tag)
        assertTrue("Cannot focus deck card '$tag'", card.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
        awaitFocusedTag(tag)
    }

    private fun assertG1CardFullyRevealed(
        scenario: ActivityScenario<ShowcaseActivity>,
        tag: String,
    ) {
        var density = 1f
        scenario.onActivity { activity ->
            density = activity.resources.displayMetrics.density
        }
        val overscanRect = Rect().also(ui.awaitNode("tv:overscan_root")::getBoundsInScreen)
        val railRect = Rect().also(ui.awaitNode("tv:nav_rail")::getBoundsInScreen)
        val cardRect = Rect().also(ui.awaitNode(tag)::getBoundsInScreen)
        val shelfAllowancePx = (G1_SHELF_CHROME_INSET_DP * density).toInt()
        val availableShelfPx = (overscanRect.right - railRect.right - shelfAllowancePx).coerceAtLeast(1)
        val fullCardPx = (SOCIAL_CARD_WIDTH_DP * density).toInt()
        val minVisiblePx = (minOf(fullCardPx, availableShelfPx) * FULL_CARD_WIDTH_RATIO).toInt()
        assertTrue(
            "Expected $tag start edge unclipped past nav rail (rail=$railRect card=$cardRect minW=$minVisiblePx)",
            cardRect.left >= railRect.right && cardRect.width() >= minVisiblePx,
        )
    }

    private fun launchTvShowcase(
        screen: String? = null,
        engine: String? = null,
        spatialMode: String? = null,
        photoMode: String? = null,
    ): ActivityScenario<ShowcaseActivity> {
        exitTouchMode()
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), ShowcaseActivity::class.java).apply {
                putExtra(ShowcaseActivity.EXTRA_TV_MODE, true)
                if (screen != null) putExtra(ShowcaseActivity.EXTRA_SCREEN, screen)
                if (engine != null) putExtra(ShowcaseActivity.EXTRA_ENGINE, engine)
                if (spatialMode != null) putExtra(ShowcaseActivity.EXTRA_SPATIAL_MODE, spatialMode)
                if (photoMode != null) putExtra(ShowcaseActivity.EXTRA_PHOTO_MODE, photoMode)
            }
        val scenario = ActivityScenario.launch<ShowcaseActivity>(intent)
        exitTouchMode()
        return scenario
    }

    private fun exitTouchMode() {
        instrumentation.setInTouchMode(false)
        instrumentation.waitForIdleSync()
    }

    private fun focusTag(tag: String) {
        exitTouchMode()
        val node = ui.awaitNode(tag)
        val focused = node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        if (!focused) {
            injectKey(KeyEvent.KEYCODE_DPAD_RIGHT, InputDevice.SOURCE_DPAD)
        }
        ui.waitForIdle()
    }

    private fun awaitFocusedTag(expectedTag: String) {
        exitTouchMode()
        val deadline = SystemClock.uptimeMillis() + FOCUS_POLL_TIMEOUT_MS
        var lastFocused = "<none>"
        while (SystemClock.uptimeMillis() < deadline) {
            val root = ui.freshRoot()
            val focusedNode = if (root != null) ui.findNode(root) { it.isFocused } else null
            val focusedTag = focusedNode?.viewIdResourceName
            if (focusedTag != null) lastFocused = focusedTag
            if (focusedTag == expectedTag) return
            SystemClock.sleep(FOCUS_POLL_INTERVAL_MS)
        }
        throw AssertionError("Timed out waiting for focus on '$expectedTag'; last focused='$lastFocused'")
    }

    private fun assertFocusNotInTags(vararg forbiddenTags: String) {
        val root = ui.freshRoot()
        val focusedNode = if (root != null) ui.findNode(root) { it.isFocused } else null
        val focusedTag = focusedNode?.viewIdResourceName
        assertFalse(
            "Focus escaped overlay trap onto forbidden tag '$focusedTag'",
            focusedTag != null && focusedTag in forbiddenTags,
        )
    }

    private fun assertViewHostItemsFocusable(
        scenario: ActivityScenario<ShowcaseActivity>,
        label: String,
    ) {
        val deadline = SystemClock.uptimeMillis() + FOCUS_POLL_TIMEOUT_MS
        var verified = false
        var lastReport = "no AbstractAdapterView found"
        while (!verified && SystemClock.uptimeMillis() < deadline) {
            scenario.onActivity { activity ->
                val adapterViews = ArrayList<AbstractAdapterView<*, *>>()
                collectAdapterViews(activity.window.decorView, adapterViews)
                for (adapterView in adapterViews) {
                    if (adapterView.isNotEmpty()) {
                        val child = adapterView.getChildAt(0)
                        val hasRing = child.foreground is StateListDrawable || child.foreground is InsetDrawable
                        lastReport = "child=${child.javaClass.simpleName} focusable=${child.isFocusable} ring=$hasRing"
                        if (child.isFocusable && hasRing) {
                            verified = true
                        }
                    }
                }
            }
            if (!verified) SystemClock.sleep(FOCUS_POLL_INTERVAL_MS)
        }
        assertTrue("$label View-Host item must be focusable with TV focus ring ($lastReport)", verified)
    }

    private fun collectAdapterViews(
        root: View,
        out: MutableList<AbstractAdapterView<*, *>>,
    ) {
        if (root is AbstractAdapterView<*, *>) {
            out += root
        }
        if (root is ViewGroup) {
            for (idx in 0 until root.childCount) {
                collectAdapterViews(root.getChildAt(idx), out)
            }
        }
    }

    private fun injectKey(
        keyCode: Int,
        source: Int,
        beforeRepeat: (() -> Unit)? = null,
    ) {
        val uiAutomation = instrumentation.uiAutomation
        val downTime = SystemClock.uptimeMillis()
        val down = KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, keyCode, 0, 0, -1, 0, 0, source)
        assertTrue("Failed to inject key down $keyCode", uiAutomation.injectInputEvent(down, true))
        try {
            if (beforeRepeat != null) {
                beforeRepeat()
                val repeat = KeyEvent.changeTimeRepeat(down, SystemClock.uptimeMillis(), 1)
                assertTrue("Failed to repeat key $keyCode", uiAutomation.injectInputEvent(repeat, true))
            }
        } finally {
            val up = KeyEvent(downTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, keyCode, 0, 0, -1, 0, 0, source)
            assertTrue("Failed to inject key up $keyCode", uiAutomation.injectInputEvent(up, true))
        }
        instrumentation.waitForIdleSync()
    }

    private companion object {
        const val TV_OVERSCAN_HORIZONTAL_DP = 48
        const val TV_OVERSCAN_VERTICAL_DP = 27
        const val OVERSCAN_TOLERANCE_PX: Int = 4
        const val TV_1080P_USABLE_HEIGHT_DP: Float = 486f
        const val G1_SHELF_SCROLL_STEPS: Int = 4
        const val G1_SHELF_CHROME_INSET_DP: Int = 96
        const val FULL_CARD_WIDTH_RATIO: Float = 0.75f
        const val TRAP_PROBE_STEPS: Int = 3
        const val FOCUS_POLL_TIMEOUT_MS: Long = 5_000L
        const val FOCUS_POLL_INTERVAL_MS: Long = 50L
    }
}
