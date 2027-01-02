// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.ALL_DECK_SWIPE_DIRECTIONS
import mobi.parchment.compose.lazy.DeckBoundsHolder
import mobi.parchment.compose.lazy.DeckCardSlotInfo
import mobi.parchment.compose.lazy.DeckLayoutMath
import mobi.parchment.compose.lazy.DeckVisualConfig
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirections
import mobi.parchment.compose.lazy.internal.motion.DeckGestureRuntime
import mobi.parchment.compose.lazy.internal.motion.DeckGestureSupport
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.FakeMonotonicFrameClock
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class CardDeckAndCarouselHardeningTest {
    @Test
    public fun tapsThroughTheFannedReserveReachTheParentBeforeAndAfterUndo() {
        verifyReserveTaps(fan = 2.5f, gapX = 342f, shape = null)
    }

    @Test
    public fun tapsThroughTheMirroredRoundedReserveReachTheParentBeforeAndAfterUndo() {
        verifyReserveTaps(fan = -2.5f, gapX = 18f, shape = RoundedCornerShape(20f))
    }

    private fun verifyReserveTaps(
        fan: Float,
        gapX: Float,
        shape: RoundedCornerShape?,
    ) {
        val state = ParchmentCardDeckState()
        val clicks = mutableListOf<Int>()
        var parentClicks = 0
        withComposeNativeHost(360, 360, content = {
            Box(Modifier.fillMaxSize().clickable { parentClicks++ }) {
                LazyParchmentCardDeck(
                    modifier = Modifier.fillMaxSize(),
                    state = state,
                    visibleDepth = 3,
                    offsetStep = with(LocalDensity.current) { 24.toDp() },
                    fanRotationDeg = fan,
                    cardShape = shape,
                ) {
                    items(4, key = { it.toLong() }) { index ->
                        Box(Modifier.fillMaxSize().clickable { clicks += index })
                    }
                }
            }
        }) { host ->
            // Only the transparent fourth card extends into this corner of the fan.
            dispatchRobolectricTap(host.view, gapX, 338f)
            assertEquals(emptyList<Int>(), clicks)
            assertEquals(1, parentClicks)
            assertEquals(0, state.topIndex)

            state.beginInteraction()
            state.updateDrag(180f, 0f, 360f, 360f)
            host.stepFrames(2)
            state.cancelActiveInteraction()
            host.stepFrames(2)
            dispatchRobolectricTap(host.view, gapX, 338f)
            assertEquals(emptyList<Int>(), clicks)
            assertEquals(2, parentClicks)

            state.dismiss(ParchmentCardSwipeDirection.LEFT)
            host.stepFrames(2)
            dispatchRobolectricTap(host.view, 180f, 348f)
            assertEquals("The fourth card now peeks out below the other two", 3, state.topIndex)
            host.stepFrames(2)
            dispatchRobolectricTap(host.view, 180f, 180f)
            assertEquals(listOf(3), clicks)

            assertTrue(state.undo())
            host.stepFrames(2)
            dispatchRobolectricTap(host.view, gapX, 338f)
            assertEquals(listOf(3), clicks)
            assertEquals(3, parentClicks)
            assertEquals(0, state.topIndex)
        }
    }

    @Test
    public fun reserveStaysMeasuredAndRevealsOnEitherAxisWithoutRecomposingCards() {
        val state = ParchmentCardDeckState()
        var compositions = 0
        var reserveSize = IntSize.Zero
        val reservePlacements = mutableListOf<IntSize>()
        withComposeNativeHost(360, 360, motionScaleFactor = 0f, content = {
            LazyParchmentCardDeck(state = state, visibleDepth = 1) {
                items(2) { index ->
                    SideEffect { compositions++ }
                    val modifier = Modifier.fillMaxSize()
                    if (index == 1) {
                        Box(modifier.onSizeChanged { reserveSize = it }.onPlaced { reservePlacements.add(it.size) })
                    } else {
                        Box(modifier)
                    }
                }
            }
        }) { host ->
            assertEquals(IntSize(360, 360), reserveSize)
            assertTrue(reservePlacements.isEmpty())
            val beforeDrag = compositions
            state.beginInteraction()
            state.updateDrag(0f, -1f, 360f, 360f)
            host.stepFrames(2)
            assertEquals(IntSize(360, 360), reservePlacements.last())
            reservePlacements.clear()
            state.updateDrag(0f, 0f, 360f, 360f)
            host.stepFrames(2)
            assertTrue(state.isDragging)
            assertTrue(reservePlacements.isEmpty())
            state.updateDrag(180f, 0f, 360f, 360f)
            host.stepFrames(2)
            assertEquals(IntSize(360, 360), reservePlacements.last())
            state.cancelActiveInteraction()
            host.stepFrames(2)
            assertEquals(beforeDrag, compositions)
        }
    }

    @Test
    public fun tappingPeekingBackgroundDeckCardsFocusesThemWithoutOverflowingOntoSiblingButton() {
        val deckState = ParchmentCardDeckState()
        val cardClicks = IntArray(5)
        var siblingClicks = 0

        withComposeNativeHost(width = 360, height = 440, content = {
            val density = LocalDensity.current
            val deckHeight = with(density) { 360.toDp() }
            val siblingHeight = with(density) { 80.toDp() }
            val offsetStep = with(density) { 24.toDp() }
            Column(Modifier.fillMaxSize()) {
                LazyParchmentCardDeck(
                    modifier = Modifier.fillMaxWidth().height(deckHeight),
                    state = deckState,
                    visibleDepth = 3,
                    scaleStep = 0.05f,
                    offsetStep = offsetStep,
                    fanRotationDeg = 0f,
                ) {
                    items(5, key = { it.toLong() + 1L }) { index ->
                        Box(Modifier.fillMaxSize().clickable { cardClicks[index]++ })
                    }
                }
                Box(Modifier.fillMaxWidth().height(siblingHeight).clickable { siblingClicks++ })
            }
        }) { host ->
            // Sibling button below the deck [360..440] must not be blocked by stacked background cards.
            dispatchRobolectricTap(host.view, x = 180f, y = 400f)
            assertEquals("Sibling button below deck receives tap cleanly", 1, siblingClicks)
            assertEquals(0, deckState.topIndex)

            // Deck card height is 360 - (24 * 2) = 312px; depth 1 peeks across (312..336].
            dispatchRobolectricTap(host.view, x = 180f, y = 324f)
            host.stepFrames(count = 2)
            assertEquals("Tapping depth=1 peeking strip brings card 1 to front", 1, deckState.topIndex)
            assertEquals("Hidden background card clickable must not fire", 0, cardClicks[1])

            // Now topIndex=1, depth 1 is card 2 (312..336], depth 2 is card 3 (336..360].
            dispatchRobolectricTap(host.view, x = 180f, y = 348f)
            host.stepFrames(count = 2)
            assertEquals("Tapping depth=2 peeking strip brings card 3 to front", 3, deckState.topIndex)
            assertEquals(0, cardClicks[3])
        }

        // Tall 800px card compensates scale shrinkage so bottom edge still peeks by exact offsetStep.
        val tallState = ParchmentCardDeckState()
        val tallConfig = DeckVisualConfig(visibleDepth = 3, scaleStep = 0.05f, offsetStepPx = 18f, 0f, 0.38f)
        val tallBounds = DeckBoundsHolder(400f, 836f, cardHeightPx = 800f, effectiveOffsetStepPx = 18f)
        val depth1OffsetY = DeckLayoutMath.computeBackgroundOffsetYPx(1, tallState, tallConfig, tallBounds)
        val depth1VisualBottom = depth1OffsetY + tallBounds.cardHeightPx * 0.5f * (1f + 0.95f)
        assertEquals(818f, depth1VisualBottom, 0.01f)
    }

    @Test
    public fun verticalDragOnHorizontalOnlyCardDeckPassesThroughToParentScrollContainer() {
        val deckState = ParchmentCardDeckState()
        var scrollStateRef: ScrollState? = null
        val horizOnly =
            ParchmentCardSwipeDirections(
                ParchmentCardSwipeDirection.LEFT,
                ParchmentCardSwipeDirection.RIGHT,
            )

        withComposeNativeHost(width = 360, height = 400, content = {
            val density = LocalDensity.current
            val deckHeight = with(density) { 300.toDp() }
            val fillerHeight = with(density) { 600.toDp() }
            val scrollState = rememberScrollState()
            scrollStateRef = scrollState
            Column(Modifier.fillMaxSize().verticalScroll(scrollState)) {
                LazyParchmentCardDeck(
                    modifier = Modifier.fillMaxWidth().height(deckHeight),
                    state = deckState,
                    allowedDirections = horizOnly,
                ) {
                    items(4, key = { it.toLong() + 1L }) {
                        Box(Modifier.fillMaxSize())
                    }
                }
                Box(Modifier.fillMaxWidth().height(fillerHeight))
            }
        }) { host ->
            dispatchRobolectricDrag(
                view = host.view,
                start = Offset(180f, 220f),
                end = Offset(180f, 40f),
                steps = 6,
                stepMs = 16L,
            )
            host.stepFrames(count = 6)
            val scrolled = checkNotNull(scrollStateRef).value
            assertTrue("Parent vertical scroll must advance, got $scrolled", scrolled > 50)
            assertEquals(0, deckState.topIndex)
            assertEquals(0f, deckState.swipeProgressX, 1e-4f)
            assertEquals(0f, deckState.swipeProgressY, 1e-4f)
        }

        val rightOnly = ParchmentCardSwipeDirections(ParchmentCardSwipeDirection.RIGHT)
        assertFalse(DeckGestureSupport.isAllowedInitialDrag(-30f, 0f, rightOnly))
        assertTrue(DeckGestureSupport.isAllowedInitialDrag(30f, 0f, rightOnly))
        assertFalse(DeckGestureSupport.isAllowedInitialDrag(0f, 30f, horizOnly))
        assertFalse(DeckGestureSupport.isAllowedInitialDrag(30f, 0f, ParchmentCardSwipeDirections()))
        assertEquals(Offset.Zero, DeckGestureSupport.clampDragOffset(-80f, 50f, rightOnly))
        assertEquals(Offset(80f, 0f), DeckGestureSupport.clampDragOffset(80f, 50f, rightOnly))
        assertEquals(Offset.Zero, DeckGestureSupport.clampDragOffset(80f, 50f, ParchmentCardSwipeDirections()))
    }

    @Test
    public fun childButtonInsideTopDeckCardReceivesClickWithoutStartingDrag() {
        val deckState = ParchmentCardDeckState()
        val buttonClicks = IntArray(4)
        val rightOnly = ParchmentCardSwipeDirections(ParchmentCardSwipeDirection.RIGHT)

        withComposeNativeHost(width = 360, height = 400, content = {
            val density = LocalDensity.current
            val btnSize = with(density) { 120.toDp() }
            LazyParchmentCardDeck(
                modifier = Modifier.fillMaxSize(),
                state = deckState,
                allowedDirections = rightOnly,
            ) {
                items(4, key = { it.toLong() + 1L }) { index ->
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .size(btnSize)
                                .clickable { buttonClicks[index]++ },
                        )
                    }
                }
            }
        }) { host ->
            dispatchRobolectricTap(host.view, x = 180f, y = 180f)
            host.stepFrames(count = 2)
            assertEquals(1, buttonClicks[0])
            assertEquals(0, deckState.topIndex)
            assertEquals(0f, deckState.swipeProgressX, 1e-4f)
            assertEquals(0f, deckState.swipeProgressY, 1e-4f)

            dispatchRobolectricDrag(
                view = host.view,
                start = Offset(280f, 180f),
                end = Offset(40f, 180f),
                steps = 6,
                stepMs = 16L,
            )
            host.stepFrames(count = 6)
            assertEquals(0, deckState.topIndex)
            assertEquals(0f, deckState.swipeProgressX, 1e-4f)
        }
    }

    @Test
    public fun cancelDuringDragRejectsRemainingMovesButTheNextGestureCanCommit() {
        val state = ParchmentCardDeckState()
        val dismissed = mutableListOf<Long>()
        withComposeNativeHost(360, 400, content = {
            LazyParchmentCardDeck(
                state = state,
                modifier = Modifier.fillMaxSize(),
                onCardDismissed = { _, key, _ -> dismissed += key },
            ) {
                items(3, key = { it + 10L }) { Box(Modifier.fillMaxSize()) }
            }
        }) { host ->
            val down = SystemClock.uptimeMillis()
            sendRobolectricMotion(host.view, down, down, MotionEvent.ACTION_DOWN, Offset(50f, 100f))
            sendRobolectricMotion(host.view, down, down + 16, MotionEvent.ACTION_MOVE, Offset(210f, 100f))
            assertTrue(state.isDragging)
            assertTrue(state.swipeProgressX > 0.3f)
            state.cancelActiveInteraction()
            sendRobolectricMotion(host.view, down, down + 32, MotionEvent.ACTION_MOVE, Offset(320f, 100f))
            sendRobolectricMotion(host.view, down, down + 48, MotionEvent.ACTION_UP, Offset(320f, 100f))
            host.stepFrames(40)
            assertFalse(state.isDragging)
            assertEquals(0f, state.swipeProgressX, 0f)
            assertTrue(dismissed.isEmpty())
            dispatchRobolectricDrag(host.view, Offset(50f, 100f), Offset(320f, 100f), 6, 16L)
            host.stepFrames(40)
            assertEquals(listOf(10L), dismissed)
            assertEquals(1, state.topIndex)
            assertFalse(state.isDragging)
        }
    }

    @Test
    public fun shortSlowDragSettlesBackAndDetachedStateCannotFireAQueuedDismissal() {
        val state = ParchmentCardDeckState()
        val next = ParchmentCardDeckState()
        val current = mutableStateOf(state)
        var callbacks = 0
        withComposeNativeHost(360, 400, content = {
            LazyParchmentCardDeck(
                state = current.value,
                modifier = Modifier.fillMaxSize(),
                onCardDismissed = { _, _, _ -> callbacks++ },
            ) {
                items(3) { Box(Modifier.fillMaxSize()) }
            }
        }) { host ->
            dispatchRobolectricDrag(host.view, Offset(50f, 100f), Offset(100f, 100f), 6, 50L)
            assertTrue(state.isDragging)
            host.stepFrames(50)
            assertFalse(state.isDragging)
            assertEquals(0f, state.swipeProgressX, 0f)
            assertEquals(0, state.topIndex)
            dispatchRobolectricDrag(host.view, Offset(50f, 100f), Offset(320f, 100f), 6, 16L)
            assertTrue(state.isDragging)
            current.value = next
            host.stepFrames(50)
            assertFalse(state.isDragging)
            assertEquals(0, callbacks)
            assertEquals(0, state.topIndex)
            assertEquals(0, next.topIndex)
        }
    }

    @Test
    public fun externalBringToFrontAndResetDuringDismissSpringNeverDoubleDismissNewTopCard() {
        verifyMidSpringMutationAbortsDismiss(
            expectedTopAfter = 1,
            expectedDismissedCount = 1,
            mutateOnFrameTwo = {},
        )
        verifyMidSpringMutationAbortsDismiss(
            expectedTopAfter = 3,
            expectedDismissedCount = 0,
            mutateOnFrameTwo = { it.bringToFront(3) },
        )
        verifyMidSpringMutationAbortsDismiss(
            expectedTopAfter = 0,
            expectedDismissedCount = 0,
            mutateOnFrameTwo = { it.reset(topIndex = 0) },
        )

        // Background dim skips offscreen saveLayer when dim == 0 (front, invisible back, or full drag).
        val dimState = ParchmentCardDeckState()
        assertEquals(0f, DeckLayoutMath.computeBackgroundDimAlpha(0, dimState, visibleDepth = 3), 0f)
        assertTrue(DeckLayoutMath.computeBackgroundDimAlpha(1, dimState, visibleDepth = 3) > 0f)
        assertEquals(0f, DeckLayoutMath.computeBackgroundDimAlpha(3, dimState, visibleDepth = 3), 0f)
        dimState.updateDrag(400f, 0f, 400f, 600f)
        assertEquals(0f, DeckLayoutMath.computeBackgroundDimAlpha(1, dimState, visibleDepth = 3), 1e-5f)
    }

    private fun verifyMidSpringMutationAbortsDismiss(
        expectedTopAfter: Int,
        expectedDismissedCount: Int,
        mutateOnFrameTwo: (ParchmentCardDeckState) -> Unit,
    ) {
        val state = ParchmentCardDeckState(initialTopIndex = 0)
        state.syncItemCount(6)
        state.updateDrag(220f, 0f, 400f, 600f)
        val dismissed = ArrayList<Triple<Int, Long, ParchmentCardSwipeDirection>>()
        val clock =
            FakeMonotonicFrameClock(stepNanos = 16_000_000L) { frame ->
                if (frame == 2) mutateOnFrameTwo(state)
            }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + clock)
        try {
            val runtime =
                DeckGestureRuntime(
                    allowedDirections = ALL_DECK_SWIPE_DIRECTIONS,
                    onDismissed = mutableStateOf({ i, k, d -> dismissed += Triple(i, k, d) }),
                    coroutineScope = scope,
                    densityDpi = 160f,
                    reducedMotion = false,
                    bounds = DeckBoundsHolder(400f, 600f, 560f, 18f),
                )
            runtime.settle(
                slot = DeckCardSlotInfo(cardIndex = 0, cardKey = 1L, depth = 0, visibleCount = 4),
                state = state,
                direction = ParchmentCardSwipeDirection.RIGHT,
                velocityX = 900f,
                velocityY = 0f,
            )
            assertTrue("Expected spring to step at least 2 frames", clock.frameCount >= 2)
            assertEquals(expectedTopAfter, state.topIndex)
            assertEquals(expectedDismissedCount, state.dismissedCount)
            assertEquals(expectedDismissedCount, dismissed.size)
        } finally {
            scope.cancel()
        }
    }
}

internal fun dispatchRobolectricTap(
    view: View,
    x: Float,
    y: Float,
) {
    val downTime = SystemClock.uptimeMillis()
    sendRobolectricMotion(view, downTime, downTime, MotionEvent.ACTION_DOWN, Offset(x, y))
    sendRobolectricMotion(view, downTime, downTime + 24L, MotionEvent.ACTION_UP, Offset(x, y))
}

private fun dispatchRobolectricDrag(
    view: View,
    start: Offset,
    end: Offset,
    steps: Int,
    stepMs: Long,
) {
    val downTime = SystemClock.uptimeMillis()
    sendRobolectricMotion(view, downTime, downTime, MotionEvent.ACTION_DOWN, start)
    for (step in 1..steps) {
        val frac = step.toFloat() / steps.toFloat()
        val pt = Offset(start.x + (end.x - start.x) * frac, start.y + (end.y - start.y) * frac)
        sendRobolectricMotion(view, downTime, downTime + step * stepMs, MotionEvent.ACTION_MOVE, pt)
    }
    sendRobolectricMotion(view, downTime, downTime + (steps + 1) * stepMs, MotionEvent.ACTION_UP, end)
}

internal fun dispatchRobolectricTwoFingerTap(
    view: View,
    first: Offset,
    second: Offset,
) {
    val downTime = SystemClock.uptimeMillis()
    sendRobolectricMotion(view, downTime, downTime, MotionEvent.ACTION_DOWN, first)
    val pointerDown = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
    val pointerUp = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
    sendTwoPointerMotion(view, TwoFingerTouchEvent(downTime, downTime + 12L, pointerDown, first, second))
    sendTwoPointerMotion(view, TwoFingerTouchEvent(downTime, downTime + 24L, pointerUp, first, second))
    sendRobolectricMotion(view, downTime, downTime + 36L, MotionEvent.ACTION_UP, first)
}

internal fun sendRobolectricMotion(
    view: View,
    downTime: Long,
    eventTime: Long,
    action: Int,
    point: Offset,
) {
    val event = MotionEvent.obtain(downTime, eventTime, action, point.x, point.y, 0)
    event.source = InputDevice.SOURCE_TOUCHSCREEN
    try {
        view.dispatchTouchEvent(event)
        shadowOf(Looper.getMainLooper()).idle()
    } finally {
        event.recycle()
    }
}

internal class TwoFingerTouchEvent(
    val downTime: Long,
    val eventTime: Long,
    val action: Int,
    val first: Offset,
    val second: Offset,
)

internal fun sendTwoPointerMotion(
    view: View,
    touch: TwoFingerTouchEvent,
) {
    val props =
        arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_FINGER
            },
            MotionEvent.PointerProperties().apply {
                id = 1
                toolType = MotionEvent.TOOL_TYPE_FINGER
            },
        )
    val coords =
        arrayOf(
            MotionEvent.PointerCoords().apply {
                x = touch.first.x
                y = touch.first.y
                pressure = 1f
                size = 1f
            },
            MotionEvent.PointerCoords().apply {
                x = touch.second.x
                y = touch.second.y
                pressure = 1f
                size = 1f
            },
        )
    val event =
        MotionEvent.obtain(
            touch.downTime,
            touch.eventTime,
            touch.action,
            2,
            props,
            coords,
            0,
            0,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0,
        )
    try {
        view.dispatchTouchEvent(event)
        shadowOf(Looper.getMainLooper()).idle()
    } finally {
        event.recycle()
    }
}
