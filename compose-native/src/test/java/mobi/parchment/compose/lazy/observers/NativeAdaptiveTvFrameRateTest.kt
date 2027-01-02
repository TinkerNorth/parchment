// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import android.content.res.Configuration
import android.view.Display
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.perf.assertLayerVote
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDisplay

@RequiresApi(36)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [NativeAdaptiveTvFrameRateTest.AdaptiveDisplay::class])
internal class NativeAdaptiveTvFrameRateTest {
    @Test
    fun adaptiveTelevisionVotesOnlyWhileScrolling() {
        val state = ParchmentState()
        withComposeNativeHost(200, 200, content = {
            val config = Configuration(LocalConfiguration.current)
            config.uiMode = Configuration.UI_MODE_TYPE_TELEVISION or Configuration.UI_MODE_NIGHT_YES
            CompositionLocalProvider(LocalConfiguration provides config) {
                Box(Modifier.fillMaxSize().parchmentFrameRate(state).testTag("target"))
            }
        }) { host ->
            host.assertLayerVote(FrameRateCategory.Default)
            runBlocking {
                state.scroll {
                    host.stepFrames(2)
                    host.assertLayerVote(FrameRateCategory.High)
                }
            }
            host.stepFrames(2)
            host.assertLayerVote(FrameRateCategory.Default)
        }
    }

    @Test
    fun inaccessibleTelevisionCapabilitiesLeaveTheVoteUnset() {
        AdaptiveDisplay.restricted = true
        try {
            val state = ParchmentState()
            withComposeNativeHost(200, 200, content = {
                val config = Configuration(LocalConfiguration.current)
                config.uiMode = Configuration.UI_MODE_TYPE_TELEVISION
                CompositionLocalProvider(LocalConfiguration provides config) {
                    Box(Modifier.fillMaxSize().parchmentFrameRate(state).testTag("target"))
                }
            }) { host ->
                runBlocking {
                    state.scroll {
                        host.stepFrames(2)
                        host.assertLayerVote(null)
                    }
                }
            }
        } finally {
            AdaptiveDisplay.restricted = false
        }
    }

    @Implements(Display::class, minSdk = 36)
    class AdaptiveDisplay : ShadowDisplay() {
        @Implementation
        fun hasArrSupport(): Boolean {
            check(!restricted) { "Display query failed" }
            return true
        }

        companion object {
            var restricted = false
        }
    }
}
