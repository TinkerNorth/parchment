// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.focus

import android.view.KeyEvent
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentTvFocusGroup
import mobi.parchment.compose.lazy.testing.ComposeNativeHost
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val WIDTH = 960
private const val HEIGHT = 400
private const val RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT
private const val LEFT = KeyEvent.KEYCODE_DPAD_LEFT
private const val DOWN = KeyEvent.KEYCODE_DPAD_DOWN
private const val UP = KeyEvent.KEYCODE_DPAD_UP
private const val SETTLE_FRAMES = 40

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeCarouselTraversalTest {
    private val state = ParchmentState()
    private val first = FocusRequester()
    private val surface = Modifier.fillMaxSize().parchmentTvFocusGroup()

    @Test
    public fun heldArrowAdvancesExactlyOneCardPerFrameAndSettlesAtTheCenteredPivot() {
        withComposeNativeHost(WIDTH, HEIGHT, content = { Carousel() }) { host ->
            start(host)
            val initial = checkNotNull(state.layoutInfo.findVisibleItem(0))
            for (index in 1..20) {
                press(host, RIGHT, index, 1)
            }
            host.stepFrames(SETTLE_FRAMES)
            val target = checkNotNull(state.layoutInfo.findVisibleItem(20))
            assertEquals(initial.size.width, target.size.width)
            assertEquals(WIDTH, 2 * target.offset.x + target.size.width)
        }
    }

    @Test
    public fun queuedRepeatsBetweenFramesKeepTheirOrderWithoutATvFocusGroup() {
        withComposeNativeHost(WIDTH, HEIGHT, content = { Carousel(withFocusGroup = false) }) { host ->
            start(host)
            press(host, RIGHT, 1, 2)
            for (index in 2..6) {
                val key = KeyEvent(0L, index.toLong(), KeyEvent.ACTION_DOWN, RIGHT, index - 1)
                val handled = host.view.dispatchKeyEvent(key)
                val context = "target=$index handled=$handled offset=${state.scrollOffsetPixels}"
                assertEquals(context, index.toLong(), state.focusMemory.focusedKey)
                assertTrue(handled)
            }
            host.stepFrames(SETTLE_FRAMES)
            val target = checkNotNull(state.layoutInfo.findVisibleItem(6))
            assertEquals(WIDTH, 2 * target.offset.x + target.size.width)
        }
    }

    @Test
    public fun heroAdvancesBeyondThePreviewAndReversesAtTheEnd() {
        traverseToEnd(ParchmentCarouselPreset.HERO)
    }

    @Test
    public fun multiBrowseTraversesBothFullAndCroppedCards() {
        traverseToEnd(ParchmentCarouselPreset.MULTI_BROWSE)
    }

    @Test
    public fun uncontainedTraversesBothFullAndCroppedCards() {
        traverseToEnd(ParchmentCarouselPreset.UNCONTAINED)
    }

    @Test
    public fun fullScreenTraversesOffscreenCardsInBothDirections() {
        traverseToEnd(ParchmentCarouselPreset.FULL_SCREEN)
    }

    private fun traverseToEnd(preset: ParchmentCarouselPreset) {
        withComposeNativeHost(WIDTH, HEIGHT, content = { Carousel(count = 12, preset = preset) }) { host ->
            start(host)
            for (index in 1..11) press(host, RIGHT, index, 2)
            assertFalse(host.dispatchKey(RIGHT))
            host.stepFrames(SETTLE_FRAMES)
            assertEquals(11L, state.focusMemory.focusedKey)
            assertFalse(state.canScrollForward)
            for (index in 10 downTo 0) press(host, LEFT, index, 2)
            assertFalse(host.dispatchKey(LEFT))
            host.stepFrames(SETTLE_FRAMES)
            assertEquals(0L, state.focusMemory.focusedKey)
            assertEquals(0L, state.scrollOffsetPixels)
            assertFalse(state.isScrollInProgress)
        }
    }

    @Test
    public fun keyUpUnrelatedKeysAndCrossAxisArrowsLeaveTheGlideRunning() {
        withComposeNativeHost(WIDTH, HEIGHT, content = { Carousel() }) { host ->
            start(host)
            press(host, RIGHT, 1, 2)
            val before = state.scrollOffsetPixels
            assertTrue(state.isScrollInProgress)
            val up = KeyEvent(KeyEvent.ACTION_UP, RIGHT)
            val released = host.view.dispatchKeyEvent(up)
            assertEquals("key up handled=$released", before, state.scrollOffsetPixels)
            assertFalse(host.dispatchKey(KeyEvent.KEYCODE_A))
            assertFalse(host.dispatchKey(UP))
            assertEquals(before, state.scrollOffsetPixels)
            host.stepFrames(SETTLE_FRAMES)
            assertTrue(before < state.scrollOffsetPixels)
            assertEquals(1L, state.focusMemory.focusedKey)
        }
    }

    @Test
    public fun reverseArrowDuringASwipeDoesNotRestartTheCancelledFocusGlide() {
        withComposeNativeHost(WIDTH, HEIGHT, content = { Carousel() }) { host ->
            start(host)
            press(host, RIGHT, 1, 2)
            val interrupted = swipeAndReverse(host)
            host.stepFrames(SETTLE_FRAMES)
            assertEquals(interrupted, state.scrollOffsetPixels)
            assertEquals(0L, state.focusMemory.focusedKey)
            assertFalse(state.isScrollInProgress)
            press(host, RIGHT, 1, 2)
            host.stepFrames(SETTLE_FRAMES)
            assertTrue(interrupted < state.scrollOffsetPixels)
        }
    }

    private fun swipeAndReverse(host: ComposeNativeHost): Long =
        runBlocking {
            var interrupted = -1L
            val swipe =
                launch(Dispatchers.Main.immediate) {
                    state.scroll(MutatePriority.UserInput) {
                        assertEquals(12f, scrollBy(12f), 0f)
                        interrupted = state.scrollOffsetPixels
                        assertTrue(host.dispatchKey(LEFT))
                        assertEquals(interrupted, state.scrollOffsetPixels)
                    }
                }
            host.stepFrames(2)
            assertTrue(swipe.isCompleted)
            interrupted
        }

    @Test
    public fun interruptedAlignmentsRespectRtlAndImmediateReversals() {
        withComposeNativeHost(WIDTH, HEIGHT, content = {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Carousel()
            }
        }) { host ->
            start(host)
            for (index in 1..8) press(host, LEFT, index, 3)
            for (index in 7 downTo 0) press(host, RIGHT, index, 2)
            host.stepFrames(SETTLE_FRAMES)
            assertEquals(0L, state.scrollOffsetPixels)
        }
    }

    @Test
    public fun verticalArrowsAdvanceAndReverseAcrossTheCircularSeam() {
        val options = ParchmentCarouselOptions(orientation = Orientation.Vertical, circular = true)
        withComposeNativeHost(WIDTH, HEIGHT, content = { Carousel(options, count = 5) }) { host ->
            start(host)
            press(host, UP, 4, 2)
            press(host, UP, 3, 2)
            press(host, DOWN, 4, 1)
            press(host, DOWN, 0, 1)
            press(host, DOWN, 1, 1)
            host.stepFrames(SETTLE_FRAMES)
            val target = checkNotNull(state.layoutInfo.findVisibleItem(1))
            assertEquals(HEIGHT, 2 * target.offset.y + target.size.height)
        }
    }

    @Test
    public fun childActionsMoveWithinTheCardBeforeSkippingUnavailableCardsAndLeavingTheEdge() {
        withComposeNativeHost(WIDTH, HEIGHT, content = { Actions() }) { host ->
            start(host)
            press(host, RIGHT, 0, 1)
            press(host, RIGHT, 1, 2)
            press(host, RIGHT, 1, 1)
            press(host, RIGHT, 3, 1)
            host.stepFrames(SETTLE_FRAMES)
            press(host, RIGHT, 3, 1)
            assertFalse(host.dispatchKey(RIGHT))
        }
    }

    private fun start(host: ComposeNativeHost) {
        assertTrue(first.requestFocus())
        host.stepFrames(2)
        assertEquals(0L, state.focusMemory.focusedKey)
    }

    private fun press(
        host: ComposeNativeHost,
        key: Int,
        expectedIndex: Int,
        frames: Int,
    ) {
        val handled = host.dispatchKey(key)
        host.stepFrames(frames)
        val context = "key=$key handled=$handled offset=${state.scrollOffsetPixels}"
        assertEquals(context, expectedIndex.toLong(), state.focusMemory.focusedKey)
        assertTrue(handled)
    }

    @Composable
    private fun Carousel(
        options: ParchmentCarouselOptions = ParchmentCarouselOptions.Default,
        count: Int = 1_000_000,
        preset: ParchmentCarouselPreset = ParchmentCarouselPreset.CENTERED_HERO,
        withFocusGroup: Boolean = true,
    ) {
        LazyParchmentCarousel(
            modifier = if (withFocusGroup) surface else Modifier.fillMaxSize(),
            state = state,
            preset = preset,
            spacing = 8.dp,
            options = options,
            overscrollEffect = null,
        ) {
            items(count) { index ->
                val card = if (index == 0) Modifier.focusRequester(first) else Modifier
                Box(card.fillMaxSize().focusable())
            }
        }
    }

    @Composable
    private fun Actions() {
        LazyParchmentCarousel(
            modifier = surface,
            state = state,
            preset = ParchmentCarouselPreset.CENTERED_HERO,
            overscrollEffect = null,
        ) {
            items(4) { index ->
                Row(Modifier.fillMaxSize()) {
                    val action = Modifier.weight(1f).fillMaxHeight()
                    val start = if (index == 0) action.focusRequester(first) else action
                    Box(start.focusable(enabled = index != 2))
                    Box(action.focusable(enabled = index != 2))
                }
            }
        }
    }
}
