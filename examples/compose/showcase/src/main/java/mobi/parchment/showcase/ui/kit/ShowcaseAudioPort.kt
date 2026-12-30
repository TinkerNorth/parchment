// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import android.view.SoundEffectConstants
import android.view.View
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf

@Stable
internal interface ShowcaseAudioPort {
    val enabled: Boolean

    fun toggle()

    fun playNavigation(
        view: View?,
        effect: Int = SoundEffectConstants.NAVIGATION_DOWN,
    )

    fun playClick(view: View?)
}

private object SilentAudio : ShowcaseAudioPort {
    override val enabled = false

    override fun toggle() = Unit

    override fun playNavigation(
        view: View?,
        effect: Int,
    ) = Unit

    override fun playClick(view: View?) = Unit
}

internal val LocalShowcaseTvAudio = staticCompositionLocalOf<ShowcaseAudioPort> { SilentAudio }
