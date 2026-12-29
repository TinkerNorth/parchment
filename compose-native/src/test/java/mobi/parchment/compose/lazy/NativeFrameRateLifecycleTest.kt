// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalConfiguration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
public class NativeFrameRateLifecycleTest {
    @Test
    public fun fixedRateTelevisionDoesNotVoteHighAndConfigurationChangesReevaluateTheVote() {
        val state = ParchmentState()
        val element = FrameRateProbe(state)
        var television by mutableStateOf(true)
        withComposeNativeHost(200, 200, content = {
            val config = Configuration(LocalConfiguration.current)
            config.uiMode = if (television) Configuration.UI_MODE_TYPE_TELEVISION else Configuration.UI_MODE_TYPE_NORMAL
            CompositionLocalProvider(LocalConfiguration provides config) {
                Box(Modifier.fillMaxSize().then(element))
            }
        }) { host ->
            runBlocking {
                state.scroll {
                    host.stepFrames(2)
                    assertEquals(FrameRateCategory.Default, element.node.activeCategory)
                    television = false
                    host.stepFrames(2)
                    assertEquals(FrameRateCategory.High, element.node.activeCategory)
                    television = true
                    host.stepFrames(2)
                    assertEquals(FrameRateCategory.Default, element.node.activeCategory)
                }
            }
        }
    }

    @Test
    public fun removingTheVotingModifierDropsTheDelegateEvenWhileScrolling() {
        val state = ParchmentState()
        val element = FrameRateProbe(state)
        var visible by mutableStateOf(true)
        withComposeNativeHost(200, 200, content = {
            if (visible) Box(Modifier.fillMaxSize().then(element))
        }) { host ->
            runBlocking {
                state.scroll {
                    host.stepFrames(2)
                    assertNotNull(element.node.activeDelegate)
                    visible = false
                    host.stepFrames(2)
                    assertNull(element.node.activeDelegate)
                }
            }
        }
    }

    private data class FrameRateProbe(
        val state: ParchmentState,
    ) : ModifierNodeElement<Modifier.Node>() {
        val node = ParchmentFrameRateNode(state)

        override fun create(): Modifier.Node = node

        override fun update(node: Modifier.Node) = Unit

        override fun InspectorInfo.inspectableProperties() {
            name = "frameRateProbe"
            properties["state"] = state
        }
    }
}
