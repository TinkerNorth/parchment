// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import kotlinx.coroutines.CancellationException
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentMorphContainer
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.interop.startBack
import mobi.parchment.compose.lazy.interop.verifyBackReturn
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentDragRangeSelect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
public class NativePredictiveBackInteropTest {
    @get:Rule
    public val compose: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule<ComponentActivity>()

    @Test
    public fun offsetOverlayReturnsToItsRootTargetAfterCancelAndRetry() {
        compose.verifyBackReturn()
    }

    @Test
    public fun committingBackDuringADismissSpringPreventsLateDismissalAndAllowsANewSwipe() {
        val deck = ParchmentCardDeckState()
        var dismisses = 0
        compose.setContent {
            PredictiveBackHandler { events ->
                events.collect {}
                deck.cancelActiveInteraction()
            }
            LazyParchmentCardDeck(
                state = deck,
                modifier = Modifier.size(240.dp, 320.dp).testTag("deck"),
                onCardDismissed = { _, _, _ -> dismisses++ },
            ) {
                items(4) { Box(Modifier.fillMaxSize()) }
            }
        }
        compose.mainClock.autoAdvance = false
        swipeCard()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnUiThread {
            assertTrue(deck.isDragging)
            assertTrue(deck.swipeProgressX > 0.38f)
        }
        compose.startBack()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(1_000L)
        compose.runOnUiThread {
            assertFalse(deck.isDragging)
            assertEquals(0f, deck.swipeProgressX, 0f)
            assertEquals(0, deck.topIndex)
            assertEquals(0, dismisses)
        }
        swipeCard()
        compose.mainClock.advanceTimeBy(1_000L)
        compose.runOnUiThread {
            assertEquals(1, deck.topIndex)
            assertEquals(1, dismisses)
        }
    }

    private fun swipeCard() {
        compose.onNodeWithTag("deck").performTouchInput {
            swipe(Offset(width * 0.1f, center.y), Offset(width * 0.9f, center.y), 120L)
        }
    }

    @Test
    public fun cancelledBackDuringMorphReturnsFocusToTheOriginalCell() {
        val state = ParchmentState()
        val target = FocusRequester()
        var mode by mutableStateOf(ParchmentMorphMode.GRID)
        var focused = false
        compose.setContent {
            PredictiveBackHandler { events ->
                try {
                    events.collect { mode = ParchmentMorphMode.LIST }
                } catch (cancel: CancellationException) {
                    mode = ParchmentMorphMode.GRID
                    throw cancel
                }
            }
            ParchmentMorphContainer(mode, state, modifier = Modifier.size(240.dp, 320.dp)) { active ->
                val cell: @Composable (Int) -> Unit = { index ->
                    val focus =
                        if (index == 8) {
                            Modifier.focusRequester(target).onFocusChanged { focused = it.isFocused }
                        } else {
                            Modifier
                        }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .then(focus)
                            .focusable(),
                    )
                }
                if (active == ParchmentMorphMode.GRID) {
                    LazyParchmentGrid(ParchmentGridCells.Fixed(3), state = state) {
                        items(32, key = { it.toLong() }) { cell(it) }
                    }
                } else {
                    LazyParchmentList(state = state) {
                        items(32, key = { it.toLong() }) { cell(it) }
                    }
                }
            }
        }
        compose.runOnIdle { assertTrue(target.requestFocus()) }
        compose.runOnIdle { assertTrue(focused) }
        compose.mainClock.autoAdvance = false
        compose.startBack()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnUiThread {
            assertEquals(ParchmentMorphMode.LIST, mode)
            compose.activity.onBackPressedDispatcher.dispatchOnBackCancelled()
        }
        compose.mainClock.advanceTimeBy(240L)
        compose.runOnUiThread {
            assertEquals(ParchmentMorphMode.GRID, mode)
            assertTrue(focused)
        }
    }

    @Test
    public fun committedBackRestoresTheOriginalLassoAndStopsEdgeScrollingWhileTouchIsDown() {
        val state = ParchmentState()
        val selection = ParchmentSelectionState(longArrayOf(9L, 1L))
        val focus = FocusRequester()
        compose.setContent { RangeSelection(state, selection, focus) }
        compose.mainClock.autoAdvance = false
        val list = compose.onNodeWithTag("range")
        list.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(700L)
        compose.runOnUiThread { assertTrue(selection.rangeSelectState.isActive) }
        list.performTouchInput { moveTo(Offset(center.x, height - 1f)) }
        compose.mainClock.advanceTimeBy(180L)
        compose.runOnUiThread {
            assertTrue(selection.count > 2)
            assertTrue(state.scrollOffsetPixels > 0L)
        }
        compose.startBack()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeByFrame()
        val stopped = compose.runOnUiThread { state.scrollOffsetPixels }
        compose.mainClock.advanceTimeBy(200L)
        compose.runOnUiThread {
            assertFalse(selection.rangeSelectState.isActive)
            assertEquals(stopped, state.scrollOffsetPixels)
            assertEquals(listOf(9L, 1L), selection.selectedKeys)
        }
        list.performTouchInput { up() }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnUiThread { assertEquals(listOf(9L, 1L), selection.selectedKeys) }
    }

    @Test
    public fun cancelledBackKeepsTheKeyboardPreviewAndRetryRollsItBack() {
        val focus = FocusRequester()
        val selection = ParchmentSelectionState(longArrayOf(9L, 7L))
        val state = ParchmentState()
        compose.setContent { RangeSelection(state, selection, focus) }
        compose.runOnIdle { assertTrue(focus.requestFocus()) }
        compose.onNodeWithTag("range").performKeyInput {
            keyDown(Key.ShiftLeft)
            pressKey(Key.DirectionDown)
            keyUp(Key.ShiftLeft)
        }
        val preview =
            compose.runOnIdle {
                assertTrue(selection.rangeSelectState.isActive)
                assertTrue(selection.count > 2)
                selection.selectedKeys.toList()
            }
        compose.startBack()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.dispatchOnBackCancelled() }
        compose.runOnIdle {
            assertTrue(selection.rangeSelectState.isActive)
            assertEquals(preview, selection.selectedKeys)
        }
        compose.startBack()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle {
            assertFalse(selection.rangeSelectState.isActive)
            assertEquals(listOf(9L, 7L), selection.selectedKeys)
        }
    }

    @Composable
    private fun RangeSelection(
        state: ParchmentState,
        selection: ParchmentSelectionState,
        focus: FocusRequester,
    ) {
        val keys = (0L until 64L).toList()
        PredictiveBackHandler(enabled = selection.rangeSelectState.isActive) { events ->
            events.collect {}
            selection.rangeSelectState.cancel()
        }
        LazyParchmentList(
            state = state,
            modifier =
                Modifier
                    .size(240.dp, 320.dp)
                    .testTag("range")
                    .parchmentDragRangeSelect(state, selection, { keys }),
        ) {
            items(keys.size, key = { keys[it] }) { index ->
                val target = if (index == 0) Modifier.focusRequester(focus) else Modifier
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .then(target)
                        .focusable(),
                )
            }
        }
    }
}
