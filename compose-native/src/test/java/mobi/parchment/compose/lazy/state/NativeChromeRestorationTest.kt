// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentChromeScrollState
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.rememberParchmentChromeScrollState
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "mdpi")
public class NativeChromeRestorationTest {
    @Test
    public fun enterAlwaysTracksOnlyConsumedVerticalMotionAndNeverStealsDistance() {
        val chrome = ParchmentChromeScrollState(ParchmentState(), 100f, 20f, 10f)
        val source = NestedScrollSource.UserInput

        fun childScroll(y: Float) {
            val delta = Offset(25f, y)
            assertEquals(Offset.Zero, chrome.onPreScroll(delta, source))
            assertEquals(Offset.Zero, chrome.onPostScroll(delta, Offset(0f, -500f), source))
        }
        childScroll(-250f)
        assertEquals(1f, chrome.collapseProgress, 0f)
        assertFalse(chrome.isFloatingChromeVisible)
        childScroll(0f)
        childScroll(Float.NaN)
        childScroll(6f)
        assertFalse(chrome.isFloatingChromeVisible)
        childScroll(4f)
        assertTrue(chrome.isFloatingChromeVisible)
        assertEquals(0.9f, chrome.collapseProgress, 0.0001f)
    }

    @Test
    public fun chromeRoundTripsTenThousandHysteresisAndSnapTransitions() {
        val random = java.util.Random(4938)
        val state = ParchmentState()
        var restored = ParchmentChromeScrollState(state, 100f, 24f, 16f)
        val control = ParchmentChromeScrollState(state, 100f, 24f, 16f)
        repeat(10_000) {
            val dy = random.nextInt(41) - 20
            for (chrome in listOf(control, restored)) {
                chrome.onPostScroll(Offset(0f, dy.toFloat()), Offset.Zero, NestedScrollSource.UserInput)
                if (it % 13 == 0) chrome.snapToNearestEdge()
            }
            if (it % 7 == 0) {
                val saved = restored.save()
                restored = ParchmentChromeScrollState(state, 100f, 24f, 16f).also { it.restore(saved) }
            }
            assertEquals(control.isFloatingChromeVisible, restored.isFloatingChromeVisible)
            assertEquals(control.collapseProgress, restored.collapseProgress, 0f)
        }
    }

    @Test
    public fun headerMovesSynchronouslyAndFloatingChromeTracksPhysicalTravelInReverse() {
        val state = ParchmentState()
        lateinit var chrome: ParchmentChromeScrollState
        withComposeNativeHost(320, 400, content = {
            chrome = rememberParchmentChromeScrollState(state)
            val height = with(LocalDensity.current) { 100.toDp() }
            LazyParchmentList(
                state = state,
                reverseLayout = true,
                extentProvider = ParchmentItemExtentProvider { _, _ -> 100 },
            ) {
                items(10) { Box(Modifier.fillMaxWidth().height(height)) }
            }
        }) { host ->
            host.stepFrames(4)
            assertEquals(1f, chrome.collapseProgress, 0f)
            state.scrollEngine.jumpTo(Long.MAX_VALUE)
            assertEquals(0f, chrome.collapseProgress, 0f)
            assertTrue(chrome.isFloatingChromeVisible)
            state.scrollEngine.jumpTo(state.scrollEngine.maximum - 120L)
            assertEquals(-120f, chrome.headerOffsetPx, 0.01f)
            assertFalse(chrome.isFloatingChromeVisible)
            state.scrollEngine.jumpTo(Long.MAX_VALUE)
            assertTrue(chrome.isFloatingChromeVisible)
        }
    }

    @Test
    public fun recreationPreservesSnappedHeaderVisibilityAndPartialThreshold() {
        val state = ParchmentState()
        var registry = SaveableStateRegistry(null) { true }
        lateinit var chrome: ParchmentChromeScrollState
        repeat(2) { pass ->
            withComposeNativeHost(320, 400, content = {
                CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                    chrome = rememberParchmentChromeScrollState(state, 200.dp, 12.dp, 16.dp)
                }
                val height = with(LocalDensity.current) { 100.toDp() }
                LazyParchmentList(state = state) {
                    items(10) { Box(Modifier.fillMaxWidth().height(height)) }
                }
            }) { host ->
                host.stepFrames(4)
                if (pass == 0) {
                    state.scrollEngine.jumpTo(170)
                    host.stepFrames(3)
                    state.scrollEngine.jumpTo(160)
                    host.stepFrames(3)
                    assertFalse(chrome.isFloatingChromeVisible)
                    chrome.snapToNearestEdge()
                    registry = SaveableStateRegistry(registry.performSave()) { true }
                } else {
                    assertFalse(chrome.isFloatingChromeVisible)
                    assertEquals(1f, chrome.collapseProgress, 0f)
                    assertEquals(1, state.firstVisibleItemIndex)
                    assertEquals(60, state.firstVisibleItemScrollOffset)
                    // Earlier rows can be estimates again after recreation. The restored
                    // item anchor must stay fixed and only six new pixels should reveal.
                    val restored = state.scrollOffsetPixels
                    state.scrollEngine.jumpTo(restored - 5L)
                    assertFalse(chrome.isFloatingChromeVisible)
                    state.scrollEngine.jumpTo(restored - 6L)
                    assertTrue(chrome.isFloatingChromeVisible)
                }
            }
        }
    }

    @Test
    public fun closingImeAtTailDoesNotRevealHiddenChrome() {
        val state = ParchmentState()
        var imeOpen by mutableStateOf(true)
        lateinit var chrome: ParchmentChromeScrollState
        withComposeNativeHost(320, 400, content = {
            chrome = rememberParchmentChromeScrollState(state)
            val rowHeight = with(LocalDensity.current) { 100.toDp() }
            val padding = WindowInsets(bottom = if (imeOpen) 120 else 0).asPaddingValues()
            LazyParchmentList(
                state = state,
                contentPadding = padding,
                extentProvider = ParchmentItemExtentProvider { _, _ -> 100 },
            ) {
                items(10) { Box(Modifier.fillMaxWidth().height(rowHeight)) }
            }
        }) { host ->
            state.scrollEngine.jumpTo(Long.MAX_VALUE)
            host.stepFrames(5)
            assertFalse(chrome.isFloatingChromeVisible)
            val before = state.scrollOffsetPixels
            imeOpen = false
            host.stepFrames(5)
            assertEquals(before - 120L, state.scrollOffsetPixels)
            assertFalse(chrome.isFloatingChromeVisible)
        }
    }
}
