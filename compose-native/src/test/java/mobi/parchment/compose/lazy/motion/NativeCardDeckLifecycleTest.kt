// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import android.os.Bundle
import android.os.Parcel
import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirections
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.ComposeNativeHost
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeCardDeckLifecycleTest {
    @Test
    public fun initialAndRestoredPositionsSurviveEmptyFramesUntilDataArrives() {
        val initial = ParchmentCardDeckState(4)
        repeat(3) { initial.syncItemCount(0) }
        assertEquals(4, initial.topIndex)
        initial.syncItemCount(10)
        initial.dismiss(ParchmentCardSwipeDirection.DOWN)
        val restored = roundTrip(initial)
        repeat(3) { restored.syncItemCount(0) }
        assertEquals(5, restored.topIndex)
        assertEquals(1, restored.dismissedCount)
        restored.syncItemCount(7)
        assertTrue(restored.undo())
        assertEquals(4, restored.topIndex)
        restored.syncItemCount(0)
        assertEquals(0, restored.topIndex)
        assertFalse(restored.canUndo)
    }

    @Test
    public fun restoredHistoryWithTopAtZeroWaitsForDataAndHonorsReset() {
        val state = ParchmentCardDeckState(3)
        state.dismiss(ParchmentCardSwipeDirection.RIGHT)
        state.bringToFront(0)
        val restored = roundTrip(state)
        restored.syncItemCount(0)
        assertTrue(restored.canUndo)
        restored.reset()
        restored.syncItemCount(4)
        assertFalse(restored.canUndo)
        assertEquals(0, restored.topIndex)
    }

    @Test
    public fun jumpWhileWaitingForDataStillPrunesHistoryAgainstTheFirstRealCount() {
        val original = ParchmentCardDeckState(7)
        original.dismiss(ParchmentCardSwipeDirection.RIGHT)
        val restored = roundTrip(original)
        restored.syncItemCount(0)
        restored.bringToFront(0)
        restored.syncItemCount(2)
        assertFalse(restored.undo())
        assertEquals(0, restored.topIndex)
    }

    @Test
    public fun malformedHistoryAndDirectionCannotProduceInvalidOrDuplicateUndos() {
        val bundle = Bundle()
        bundle.putIntArray("dismissed_history", intArrayOf(5, 1, -2, Int.MAX_VALUE, 5))
        bundle.putString("last_dismissed_direction", "SIDEWAYS")
        val state = requireNotNull(ParchmentCardDeckState.Saver.restore(bundle))
        assertNull(state.lastDismissedDirection)
        assertEquals(2, state.dismissedCount)
        assertTrue(state.undo())
        assertEquals(5, state.topIndex)
        assertTrue(state.undo())
        assertEquals(1, state.topIndex)
        assertFalse(state.undo())
    }

    @Test
    public fun longDeckPreservesOnlyLatest64DismissalsAndTheirDirectionAcrossParcel() {
        val state = ParchmentCardDeckState()
        repeat(10_000) { state.dismiss(ParchmentCardSwipeDirection.DOWN) }
        val restored = roundTrip(state)
        assertEquals(64, state.dismissedCount)
        assertEquals(64, restored.dismissedCount)
        assertEquals(ParchmentCardSwipeDirection.DOWN, restored.lastDismissedDirection)
        repeat(64) {
            assertTrue(restored.undo())
            assertEquals(9_999 - it, restored.topIndex)
        }
        assertFalse(restored.undo())
    }

    @Test
    public fun legacyOversizedHistoryIsBoundedFilteredAndClampedAfterLoading() {
        val bundle = Bundle()
        bundle.putInt("top_index", -1)
        bundle.putIntArray("dismissed_history", IntArray(10_000) { it - 1 })
        val restored = requireNotNull(ParchmentCardDeckState.Saver.restore(bundle))
        assertEquals(0, restored.topIndex)
        assertEquals(64, restored.dismissedCount)
        restored.syncItemCount(9_998)
        assertEquals(63, restored.dismissedCount)
        assertTrue(restored.undo())
        assertEquals(9_997, restored.topIndex)
        assertNull(restored.lastDismissedDirection)
    }

    @Test
    public fun sameIndexResetBeforeFirstSpringFrameInvalidatesDismiss() {
        val state = ParchmentCardDeckState()
        val requester = FocusRequester()
        var callbacks = 0
        withComposeNativeHost(320, 320, content = {
            LazyParchmentCardDeck(state = state, onCardDismissed = { _, _, _ -> callbacks++ }) {
                item { Box(Modifier.fillMaxSize().focusRequester(requester).focusable()) }
            }
        }) { host ->
            assertTrue(requester.requestFocus())
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_RIGHT))
            state.reset()
            host.stepFrames(50)
            assertEquals(0, callbacks)
            assertEquals(0, state.topIndex)
            assertFalse(state.canUndo)
        }
    }

    @Test
    public fun replacingSameIndexCardByKeyCancelsOldSpring() {
        val state = ParchmentCardDeckState()
        val requester = FocusRequester()
        var key by mutableStateOf(1L)
        var callbacks = 0
        withComposeNativeHost(320, 320, content = {
            LazyParchmentCardDeck(state = state, onCardDismissed = { _, _, _ -> callbacks++ }) {
                item(key = key) { Box(Modifier.fillMaxSize().focusRequester(requester).focusable()) }
            }
        }) { host ->
            assertTrue(requester.requestFocus())
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_RIGHT))
            host.stepFrames(2)
            key = 2L
            host.stepFrames(50)
            assertEquals(0, callbacks)
            assertEquals(0, state.topIndex)
            assertNull(state.activeSwipeDirection)
        }
    }

    @Test
    public fun cancellationStopsSettlingAndRepeatCancelsAreSafe() {
        val state = ParchmentCardDeckState()
        val requester = FocusRequester()
        var callbacks = 0
        withComposeNativeHost(320, 320, content = {
            LazyParchmentCardDeck(state = state, onCardDismissed = { _, _, _ -> callbacks++ }) {
                item { Box(Modifier.fillMaxSize().focusRequester(requester).focusable()) }
            }
        }) { host ->
            assertTrue(requester.requestFocus())
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_RIGHT))
            host.stepFrames(2)
            assertTrue(state.isDragging)
            repeat(2) { state.cancelActiveInteraction() }
            assertFalse(state.isDragging)
            assertEquals(0f, state.swipeProgressX, 0f)
            host.stepFrames(50)
            assertEquals(0, callbacks)
            assertEquals(0, state.topIndex)
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_LEFT))
            host.stepFrames(50)
            assertEquals(1, callbacks)
            assertEquals(1, state.topIndex)
            assertFalse(state.isDragging)
        }
    }

    @Test
    public fun verticalOnlyDismissWorksWithReducedMotionAndHorizontalNavigationEscapes() {
        val state = ParchmentCardDeckState()
        val requester = FocusRequester()
        val keys = mutableListOf<Int>()
        val up = ParchmentCardSwipeDirections(ParchmentCardSwipeDirection.UP)
        withComposeNativeHost(320, 320, motionScaleFactor = 0f, content = {
            Box(Modifier.onKeyEvent { keys.add(it.nativeKeyEvent.keyCode) }) {
                LazyParchmentCardDeck(state = state, allowedDirections = up) {
                    item { Box(Modifier.fillMaxSize().focusRequester(requester).focusable()) }
                }
            }
        }) { host ->
            assertTrue(requester.requestFocus())
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_RIGHT))
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_UP))
            assertEquals(listOf(KeyEvent.KEYCODE_DPAD_RIGHT), keys)
            assertEquals(1, state.topIndex)
            assertFalse(state.isDragging)
        }
    }

    @Test
    public fun defaultDpadPolicyLeavesVerticalKeysToParent() {
        val state = ParchmentCardDeckState()
        val requester = FocusRequester()
        val keys = mutableListOf<Int>()
        withComposeNativeHost(320, 320, content = {
            Box(Modifier.onKeyEvent { keys.add(it.nativeKeyEvent.keyCode) }) {
                LazyParchmentCardDeck(state = state) {
                    item { Box(Modifier.fillMaxSize().focusRequester(requester).focusable()) }
                }
            }
        }) { host ->
            assertTrue(requester.requestFocus())
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN))
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_UP))
            host.stepFrames(50)
            assertEquals(listOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP), keys)
            assertEquals(0, state.topIndex)
        }
    }

    @Test
    public fun nonKeyDismissUndoAndFocusJumpRestoreThePromotedCard() {
        val state = ParchmentCardDeckState()
        val requesters = List(3) { FocusRequester() }
        var focused: Int? = null
        withComposeNativeHost(320, 320, content = {
            LazyParchmentCardDeck(state = state) {
                items(3) { index ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .focusRequester(requesters[index])
                            .onFocusChanged {
                                if (it.isFocused) {
                                    focused = index
                                } else if (focused == index) {
                                    focused = null
                                }
                            }.focusable(),
                    )
                }
            }
        }) { host ->
            assertTrue(requesters.first().requestFocus())
            host.stepFrames(2)
            assertEquals(0, focused)
            state.dismiss(ParchmentCardSwipeDirection.UP)
            host.stepFrames(3)
            assertEquals(1, focused)
            assertTrue(state.undo())
            host.stepFrames(3)
            assertEquals(0, focused)
            state.bringToFront(2)
            host.stepFrames(3)
            assertEquals(2, focused)
        }
    }

    @Test
    public fun reserveRejectsFocusAndAddsNoBringToFrontActionEvenWhileRevealed() {
        val state = ParchmentCardDeckState()
        val reserve = FocusRequester()
        withComposeNativeHost(320, 320, content = {
            LazyParchmentCardDeck(state = state, visibleDepth = 2) {
                items(2) { Box(Modifier.fillMaxSize()) }
                item { Box(Modifier.fillMaxSize().focusRequester(reserve).focusable()) }
            }
        }) { host ->
            assertFalse(reserve.requestFocus())
            assertEquals(1, host.deckActions().count { it.label == "Bring to front" })
            state.beginInteraction()
            state.updateDrag(0f, 100f, 320f, 320f)
            host.stepFrames(2)
            assertFalse(reserve.requestFocus())
            assertEquals(1, host.deckActions().count { it.label == "Bring to front" })
        }
    }

    @Test
    public fun emptyContainerPublishesWorkingUndoAfterFinalDismissal() {
        val state = ParchmentCardDeckState()
        withComposeNativeHost(320, 320, content = {
            LazyParchmentCardDeck(modifier = Modifier.fillMaxSize(), state = state) {
                item { Box(Modifier.fillMaxSize()) }
            }
        }) { host ->
            assertTrue(host.deckActions().single { it.label == "Dismiss up" }.action())
            host.stepFrames(3)
            assertEquals(1, state.topIndex)
            assertTrue(host.deckActions().single { it.label == "Undo" }.action())
            host.stepFrames(3)
            assertEquals(0, state.topIndex)
            assertFalse(host.deckActions().any { it.label == "Undo" })
        }
    }

    private fun ComposeNativeHost.deckActions(): List<CustomAccessibilityAction> {
        val root = (view.getChildAt(0) as RootForTest).semanticsOwner.unmergedRootSemanticsNode
        return root.allActions()
    }

    private fun SemanticsNode.allActions(): List<CustomAccessibilityAction> =
        config.getOrNull(SemanticsActions.CustomActions).orEmpty() + children.flatMap { it.allActions() }

    private fun roundTrip(state: ParchmentCardDeckState): ParchmentCardDeckState {
        val saver = ParchmentCardDeckState.Saver
        val saved = with(saver) { requireNotNull(AlwaysAllowSaverScope.save(state)) }
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(saved)
            assertTrue(parcel.dataSize() < 64 * 1024)
            parcel.setDataPosition(0)
            return requireNotNull(saver.restore(requireNotNull(parcel.readBundle(javaClass.classLoader))))
        } finally {
            parcel.recycle()
        }
    }
}
