// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.app.Activity
import android.content.Context
import android.view.SoundEffectConstants
import android.view.View
import mobi.parchment.showcase.R
import mobi.parchment.showcase.ui.shell.ShowcaseAudioHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class CoastalViewFocusTest {
    @Test
    fun navigationRespectsTheCurrentWindowMuteAndSystemSoundSettings() {
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val audio = ShowcaseAudioHost(initialEnabled = false)
            activity.window.decorView.setTag(R.id.showcase_audio, audio)
            val view = SoundProbe(activity)
            activity.setContentView(view)
            installCoastalViewTvFocus(view, 12, onFocused = view::onFocused)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                assertFalse(view.defaultFocusHighlightEnabled)
            }
            val listener = requireNotNull(view.onFocusChangeListener)
            listener.onFocusChange(view, true)
            assertSame(view, view.lastFocused)
            assertEquals(emptyList<Int>(), view.effects)
            audio.toggle()
            listener.onFocusChange(view, false)
            listener.onFocusChange(view, true)
            assertEquals(listOf(SoundEffectConstants.NAVIGATION_DOWN), view.effects)
            view.isSoundEffectsEnabled = false
            listener.onFocusChange(view, true)
            assertEquals(1, view.effects.size)
        }
    }

    private class SoundProbe(
        context: Context,
    ) : View(context) {
        val effects = mutableListOf<Int>()
        var lastFocused: View? = null

        override fun playSoundEffect(soundConstant: Int) {
            effects += soundConstant
        }

        fun onFocused(target: View) {
            lastFocused = target
        }
    }
}
