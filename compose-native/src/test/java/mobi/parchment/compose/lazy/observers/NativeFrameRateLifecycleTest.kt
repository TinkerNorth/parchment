// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import android.content.res.Configuration
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.perf.assertLayerVote
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RequiresApi(35)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
internal class NativeFrameRateLifecycleTest {
    @Test
    fun scrollChangesTheInstalledVoteWithoutRecomposingTheCaller() {
        val state = ParchmentState()
        var compositions = 0
        withComposeNativeHost(200, 200, content = {
            SideEffect { compositions++ }
            Box(Modifier.fillMaxSize().parchmentFrameRate(state).testTag("target"))
        }) { host ->
            host.assertLayerVote(FrameRateCategory.Default)
            val initialCompositions = compositions
            runBlocking {
                state.scroll {
                    host.stepFrames(2)
                    host.assertLayerVote(FrameRateCategory.High)
                }
            }
            host.stepFrames(2)
            host.assertLayerVote(FrameRateCategory.Default)
            assertEquals(initialCompositions, compositions)
        }
    }

    @Test
    fun inlineBoxScrollChangesTheVoteWithoutRecomposingTheCaller() {
        val state = ParchmentState()
        var compositions = 0
        withComposeNativeHost(200, 200, content = {
            SideEffect { compositions++ }
            // The overload with content inlines the layout into the caller's restart scope.
            Box(Modifier.fillMaxSize().parchmentFrameRate(state).testTag("target")) {
                Box(Modifier.fillMaxSize())
            }
        }) { host ->
            host.assertLayerVote(FrameRateCategory.Default)
            val initialCompositions = compositions
            runBlocking {
                state.scroll {
                    host.stepFrames(2)
                    host.assertLayerVote(FrameRateCategory.High)
                }
            }
            host.stepFrames(2)
            host.assertLayerVote(FrameRateCategory.Default)
            assertEquals(initialCompositions, compositions)
        }
    }

    @Test
    fun nestedVotesStayIndependentWhenTheInnerModifierDetachesDuringScroll() {
        val parent = ParchmentState()
        val child = ParchmentState()
        var enabled by mutableStateOf(true)
        withComposeNativeHost(200, 200, content = {
            Box(Modifier.fillMaxSize().parchmentFrameRate(parent).testTag("target")) {
                Box(Modifier.fillMaxSize().parchmentFrameRate(child, enabled).testTag("child"))
            }
        }) { host ->
            host.assertLayerVote(FrameRateCategory.Default)
            host.assertLayerVote(FrameRateCategory.Default, child = true)
            runBlocking {
                child.scroll {
                    host.stepFrames(2)
                    host.assertLayerVote(FrameRateCategory.Default)
                    host.assertLayerVote(FrameRateCategory.High, child = true)
                    parent.scroll {
                        host.stepFrames(2)
                        host.assertLayerVote(FrameRateCategory.High)
                        host.assertLayerVote(FrameRateCategory.High, child = true)
                        enabled = false
                        host.stepFrames(2)
                        host.assertLayerVote(FrameRateCategory.High)
                        host.assertLayerVote(null, child = true)
                    }
                    host.stepFrames(2)
                    host.assertLayerVote(FrameRateCategory.Default)
                    host.assertLayerVote(null, child = true)
                }
            }
        }
    }

    @Test
    fun fixedTelevisionOmitsTheLayerAndRechecksTheConfigurationDuringScroll() {
        val state = ParchmentState()
        var television by mutableStateOf(true)
        withComposeNativeHost(200, 200, content = {
            val config = Configuration(LocalConfiguration.current)
            config.uiMode = if (television) Configuration.UI_MODE_TYPE_TELEVISION else Configuration.UI_MODE_TYPE_NORMAL
            CompositionLocalProvider(LocalConfiguration provides config) {
                Box(Modifier.fillMaxSize().parchmentFrameRate(state).testTag("target"))
            }
        }) { host ->
            host.assertLayerVote(null)
            runBlocking {
                state.scroll {
                    host.stepFrames(2)
                    host.assertLayerVote(null)
                    television = false
                    host.stepFrames(2)
                    host.assertLayerVote(FrameRateCategory.High)
                    television = true
                    host.stepFrames(2)
                    host.assertLayerVote(null)
                }
            }
        }
    }

    @Test
    fun replacingDisablingAndRemovingTheModifierReleaseTheOldVote() {
        val first = ParchmentState()
        val second = ParchmentState()
        var target by mutableStateOf(first)
        var enabled by mutableStateOf(true)
        var mounted by mutableStateOf(true)
        val prefix = Modifier.fillMaxSize()
        assertSame(prefix, prefix.parchmentFrameRate(first, enabled = false))
        withComposeNativeHost(200, 200, content = {
            val modifier = if (mounted) prefix.parchmentFrameRate(target, enabled) else prefix
            Box(modifier.testTag("target"))
        }) { host ->
            runBlocking {
                first.scroll {
                    host.stepFrames(2)
                    host.assertLayerVote(FrameRateCategory.High)
                    target = second
                    host.stepFrames(2)
                    host.assertLayerVote(FrameRateCategory.Default)
                    target = first
                    host.stepFrames(2)
                    host.assertLayerVote(FrameRateCategory.High)
                    enabled = false
                    host.stepFrames(2)
                    host.assertLayerVote(null)
                    enabled = true
                    host.stepFrames(2)
                    host.assertLayerVote(FrameRateCategory.High)
                    mounted = false
                    host.stepFrames(2)
                    host.assertLayerVote(null)
                }
            }
            host.stepFrames(2)
            host.assertLayerVote(null)
        }
    }
}
