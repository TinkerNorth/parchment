// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import mobi.parchment.showcase.domain.ShowcaseScreen
import mobi.parchment.showcase.ui.shell.ShowcaseAppRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Shard 5 runs actual process death outside instrumentation, after this lifecycle soak. */
@RunWith(AndroidJUnit4::class)
class ShowcaseProcessDeathAndConfigSoakTest {
    private val ui = ShowcaseUiDriver(InstrumentationRegistry.getInstrumentation())

    @Test
    fun modalAndEditedStateSurviveRepeatedRecreationAndMemoryPressure() {
        ui.launchShowcase(screen = "g1").use { scenario ->
            ui.openControls()
            ui.clickTag("g1:edit")
            ui.clickTag("engine:view")
            repeat(RECREATIONS) {
                ui.awaitStatus("g1:status", "note=edited")
                scenario.onActivity { activity ->
                    val cache = activity.artworkCache
                    val epoch = cache.trimEpoch
                    activity.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
                    assertTrue(cache.trimEpoch > epoch)
                    assertEquals(0, cache.sizeKb)
                    verifyLegacyMemoryCallback(activity)
                }
                scenario.recreate()
                ui.awaitStatus("g1:status", "g1:view")
                ui.awaitStatus("g1:status", "note=edited")
            }
            val scrim = ui.awaitNode("controls:scrim")
            assertTrue(scrim.isClickable)
            ui.clickTag("controls:scrim")
            ui.awaitTagGone("stage:controls_close")
            ui.awaitNode("stage:controls_toggle")
        }
    }

    @Test
    fun liveNightAndFontChangesKeepStageStateWithoutMutatingDeviceSettings() {
        ui.launchShowcase(screen = "g1").use { scenario ->
            val largeNight = mutableStateOf(false)
            scenario.onActivity { activity ->
                val compose = activity.findViewById<ComposeView>(R.id.showcase_compose_root)
                val metrics = activity.resources.displayMetrics
                compose.setContent {
                    val config = Configuration(LocalConfiguration.current)
                    val night =
                        if (largeNight.value) {
                            Configuration.UI_MODE_NIGHT_YES
                        } else {
                            Configuration.UI_MODE_NIGHT_NO
                        }
                    val modeWithoutNight = config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()
                    config.uiMode = modeWithoutNight or night
                    config.fontScale = if (largeNight.value) LARGE_FONT else 1f
                    CompositionLocalProvider(
                        LocalConfiguration provides config,
                        LocalDensity provides Density(metrics.density, config.fontScale),
                    ) {
                        ShowcaseAppRoot(initialScreen = ShowcaseScreen.G1_SOCIAL, artworkCache = activity.artworkCache)
                    }
                }
            }
            ui.openControls()
            ui.clickTag("g1:edit")
            repeat(CONFIG_CHANGES) {
                scenario.onActivity { largeNight.value = !largeNight.value }
                ui.waitForIdle()
                ui.awaitStatus("g1:status", "note=edited")
                ui.closeControls()
                ui.openControls()
            }
        }
    }

    @Test
    fun escapeAndGamepadBackEachConsumeExactlyOneDownUpPair() {
        ui.launchShowcase(screen = "g1").use { scenario ->
            for (code in listOf(KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_B)) {
                ui.openControls()
                ui.waitForIdle()
                scenario.onActivity { activity ->
                    val window = activity.window.decorView
                    // A drawer can be visible before its focus requester has run.
                    activity.currentFocus?.clearFocus()
                    val down = KeyEvent(KeyEvent.ACTION_DOWN, code)
                    assertTrue("Down was unhandled for $code", window.dispatchKeyEvent(down))
                    val repeat = KeyEvent.changeTimeRepeat(down, SystemClock.uptimeMillis(), 1)
                    assertTrue("Repeat was unhandled for $code", window.dispatchKeyEvent(repeat))
                }
                ui.awaitTagGone("stage:controls_close")
                scenario.onActivity { activity ->
                    val up = KeyEvent(KeyEvent.ACTION_UP, code)
                    assertTrue("Up was unhandled for $code", activity.window.decorView.dispatchKeyEvent(up))
                }
                ui.awaitNode("stage:controls_toggle")
            }
        }
    }

    private fun verifyLegacyMemoryCallback(activity: ShowcaseActivity) {
        val cache = activity.artworkCache
        val epoch = cache.trimEpoch
        // API 35 stopped delivering this callback. Check that the activity still declares
        // the pre-35 entry point and exercise it on the same instance as the trim callback.
        ShowcaseActivity::class.java.getDeclaredMethod("onLowMemory").invoke(activity)
        assertTrue(cache.trimEpoch > epoch)
        assertEquals(0, cache.sizeKb)
    }

    private companion object {
        const val RECREATIONS = 3
        const val CONFIG_CHANGES = 4
        const val LARGE_FONT = 2f
    }
}
