// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.perf

import android.view.View
import android.view.ViewGroup
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.GraphicLayerInfo
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.testing.ComposeNativeHost
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RequiresApi(35)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
internal class NativeLayerVoteProbeTest {
    @Test
    fun androidReceivesTheVoteOnEachScrollAndReleasesItAtRest() {
        val state = ParchmentState()
        withComposeNativeHost(200, 200, content = {
            Box(Modifier.fillMaxSize().parchmentFrameRate(state).testTag("target"))
        }) { host ->
            // In this Compose-only fixture the owner has one Android child. Compose writes
            // categories to that View and explicit rates in Hz to the owner itself.
            val owner = host.view.getChildAt(0) as ViewGroup
            assertEquals("Expected only the Compose category view", 1, owner.childCount)
            val categoryView = owner.getChildAt(0)
            host.assertLayerVote(FrameRateCategory.Default)
            assertEquals(View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT, categoryView.requestedFrameRate, 0f)
            repeat(2) {
                runBlocking {
                    state.scroll {
                        // The first draw records the changed category. The next draw votes with it.
                        host.stepFrames(2)
                        host.assertLayerVote(FrameRateCategory.High)
                        assertEquals(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH, categoryView.requestedFrameRate, 0f)
                    }
                }
                host.stepFrames(2)
                host.assertLayerVote(FrameRateCategory.Default)
                assertEquals(View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT, categoryView.requestedFrameRate, 0f)
            }
        }
    }
}

// The tag shares the vote's coordinator. The outer fill modifier can have a separate host layer.
@RequiresApi(35)
internal fun ComposeNativeHost.assertLayerVote(
    category: FrameRateCategory?,
    child: Boolean = false,
) {
    val root = (view.getChildAt(0) as RootForTest).semanticsOwner.unmergedRootSemanticsNode
    val parent = root.children.single()
    val node = if (child) parent.children.single() else parent
    val tag = if (child) "child" else "target"
    val extra =
        node.layoutInfo
            .getModifierInfo()
            .single { it.modifier == Modifier.testTag(tag) }
            .extra
    if (category == null) {
        assertNull("Unexpected graphics layer on $tag", extra)
        return
    }
    val layer = checkNotNull(extra as? GraphicLayerInfo) { "Missing graphics layer on $tag" }
    // GraphicLayerInfo exposes IDs only. Read the public JVM getter on the actual layer
    // in tests only. A layer with no vote returns 0f, while an explicit Default is NaN.
    val actual = layer.javaClass.getMethod("getFrameRate").invoke(layer) as Float
    val expected =
        when (category) {
            FrameRateCategory.High -> View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
            FrameRateCategory.Default -> View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT
            else -> error("Unexpected frame rate category $category")
        }
    assertEquals("Expected $category on $tag", expected, actual, 0f)
}
