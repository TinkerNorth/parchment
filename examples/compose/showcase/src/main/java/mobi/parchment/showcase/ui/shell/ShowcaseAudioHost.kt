// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.shell

import android.view.SoundEffectConstants
import android.view.View
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import mobi.parchment.showcase.ui.kit.ShowcaseAudioPort

/**
 * Toggleable TV audio cue controller honoring both Android's system sound-effects preference
 * (`View.isSoundEffectsEnabled`) and the showcase's on-screen Sound toggle.
 */
@Stable
internal class ShowcaseAudioHost(
    initialEnabled: Boolean = true,
) : ShowcaseAudioPort {
    override var enabled: Boolean by mutableStateOf(initialEnabled)

    override fun toggle() {
        enabled = !enabled
    }

    override fun playNavigation(
        view: View?,
        effect: Int,
    ) {
        if (enabled && view != null && view.isSoundEffectsEnabled) {
            view.playSoundEffect(effect)
        }
    }

    override fun playClick(view: View?) {
        if (enabled && view != null && view.isSoundEffectsEnabled) {
            view.playSoundEffect(SoundEffectConstants.CLICK)
        }
    }
}
