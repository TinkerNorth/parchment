// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Density
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.ComposeNativeHost
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class DeckPointerResetTest {
    @Test
    public fun changingTouchSlopDuringDragClearsProgressAndAllowsAnotherSwipe() {
        checkReset(changeFontScale = false)
    }

    @Test
    public fun changingFontScaleDuringDragClearsProgressAndAllowsAnotherSwipe() {
        checkReset(changeFontScale = true)
    }

    @Test
    public fun fontScaleChangeDuringDragPreservesANewerDpadDismissal() {
        checkReset(changeFontScale = true, pressLeft = true)
    }

    private fun checkReset(
        changeFontScale: Boolean,
        pressLeft: Boolean = false,
    ) {
        val state = ParchmentCardDeckState()
        state.dismiss(ParchmentCardSwipeDirection.UP)
        val requester = FocusRequester()
        var changed by mutableStateOf(false)
        val callbacks = mutableListOf<Pair<Long, ParchmentCardSwipeDirection>>()
        withComposeNativeHost(360, 400, content = {
            val base = LocalViewConfiguration.current
            val slop = if (changed && !changeFontScale) 24f else 21f
            val config =
                remember(base, slop) {
                    object : ViewConfiguration by base {
                        override val touchSlop: Float = slop
                    }
                }
            val density = Density(2.625f, if (changed && changeFontScale) 1.25f else 1f)
            CompositionLocalProvider(LocalViewConfiguration provides config, LocalDensity provides density) {
                LazyParchmentCardDeck(
                    state = state,
                    modifier = Modifier.fillMaxSize().focusRequester(requester),
                    onCardDismissed = { _, key, direction -> callbacks += key to direction },
                ) {
                    items(3, key = { it.toLong() }) { Box(Modifier.fillMaxSize()) }
                }
            }
        }) { host ->
            val down = SystemClock.uptimeMillis()
            sendRobolectricMotion(host.view, down, down, MotionEvent.ACTION_DOWN, Offset(72f, 100f))
            sendRobolectricMotion(host.view, down, down + 8, MotionEvent.ACTION_MOVE, Offset(270f, 100f))
            assertTrue(state.isDragging)
            assertEquals(0.55f, state.swipeProgressX, 0.001f)
            if (pressLeft) {
                assertTrue(requester.requestFocus())
                assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_LEFT))
            }
            changed = true
            host.stepFrames(2)
            assertEquals(pressLeft, state.isDragging)
            sendRobolectricMotion(host.view, down, down + 40, MotionEvent.ACTION_MOVE, Offset(320f, 100f))
            sendRobolectricMotion(host.view, down, down + 48, MotionEvent.ACTION_UP, Offset(320f, 100f))
            host.stepFrames(50)
            assertFalse(state.isDragging)
            assertEquals(0f, state.swipeProgressX, 0f)
            assertEquals(0f, state.swipeProgressY, 0f)
            if (pressLeft) {
                assertEquals(listOf(1L to ParchmentCardSwipeDirection.LEFT), callbacks)
                assertEquals(2, state.topIndex)
                assertEquals(2, state.dismissedCount)
                return@withComposeNativeHost
            }
            host.verifyRecovery(state, callbacks, down + 100)
        }
    }

    private fun ComposeNativeHost.verifyRecovery(
        state: ParchmentCardDeckState,
        callbacks: List<Pair<Long, ParchmentCardSwipeDirection>>,
        next: Long,
    ) {
        assertTrue(callbacks.isEmpty())
        assertEquals(1, state.topIndex)
        assertTrue(state.undo())
        assertEquals(0, state.topIndex)
        assertFalse(state.canUndo)
        stepFrames(2)
        sendRobolectricMotion(view, next, next, MotionEvent.ACTION_DOWN, Offset(72f, 100f))
        sendRobolectricMotion(view, next, next + 8, MotionEvent.ACTION_MOVE, Offset(270f, 100f))
        sendRobolectricMotion(view, next, next + 16, MotionEvent.ACTION_UP, Offset(270f, 100f))
        stepFrames(50)
        assertEquals(listOf(0L to ParchmentCardSwipeDirection.RIGHT), callbacks)
        assertEquals(1, state.topIndex)
        assertFalse(state.isDragging)
    }
}
