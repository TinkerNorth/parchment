// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RulerScope
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutController
import mobi.parchment.compose.lazy.internal.layout.MaskedCarouselItemProvider
import mobi.parchment.compose.lazy.internal.motion.DeckGestureRuntime
import mobi.parchment.compose.lazy.internal.motion.DeckGestureSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import kotlin.coroutines.CoroutineContext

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

        withRobolectricComposeHost(width = 360, height = 440, content = {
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
            host.stepFrames(frameCount = 2)
            assertEquals("Tapping depth=1 peeking strip brings card 1 to front", 1, deckState.topIndex)
            assertEquals("Hidden background card clickable must not fire", 0, cardClicks[1])

            // Now topIndex=1, depth 1 is card 2 (312..336], depth 2 is card 3 (336..360].
            dispatchRobolectricTap(host.view, x = 180f, y = 348f)
            host.stepFrames(frameCount = 2)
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

        withRobolectricComposeHost(width = 360, height = 400, content = {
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
            host.stepFrames(frameCount = 6)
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

        withRobolectricComposeHost(width = 360, height = 400, content = {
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
            host.stepFrames(frameCount = 2)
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
            host.stepFrames(frameCount = 6)
            assertEquals(0, deckState.topIndex)
            assertEquals(0f, deckState.swipeProgressX, 1e-4f)
        }
    }

    @Test
    public fun cancelDuringDragRejectsRemainingMovesButTheNextGestureCanCommit() {
        val state = ParchmentCardDeckState()
        val dismissed = mutableListOf<Long>()
        withRobolectricComposeHost(360, 400, content = {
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
        withRobolectricComposeHost(360, 400, content = {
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

    @Test
    public fun carouselChildButtonInNonFocalCardReceivesClicksWhileEmptySurfaceStillFocuses() {
        val carouselState = ParchmentState()
        val buttonClicks = IntArray(6)

        withRobolectricComposeHost(width = 420, height = 240, content = {
            val density = LocalDensity.current
            val preferredWidth = with(density) { 220.toDp() }
            val topHalfHeight = with(density) { 100.toDp() }
            LazyParchmentCarousel(
                modifier = Modifier.fillMaxSize(),
                preset = ParchmentCarouselPreset.CENTERED_HERO,
                preferredCardWidth = preferredWidth,
                state = carouselState,
                overscrollEffect = null,
                options = ParchmentCarouselOptions(tapToFocus = true, itemMaskParallaxFactor = 0f),
            ) {
                items(6, key = { it.toLong() + 1L }) { index ->
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(topHalfHeight)
                                .clickable { buttonClicks[index]++ },
                        )
                        Box(Modifier.fillMaxWidth().weight(1f))
                    }
                }
            }
        }) { host ->
            val visible = carouselState.layoutInfo.visibleItemsInfo
            assertTrue("Expected focal + cropped preview cards", visible.size >= 2)
            val maxExtent = visible.maxOf { it.size.width }
            val preview = visible.first { it.index > 0 && it.size.width < maxExtent }
            val previewCenterX = preview.offset.x + preview.size.width * 0.5f

            // 1. Tap the child button in the top half of the cropped non-focal preview card.
            dispatchRobolectricTap(host.view, x = previewCenterX, y = 50f)
            host.stepFrames(frameCount = 6)
            assertEquals("Child button inside non-focal card must receive click", 1, buttonClicks[preview.index])
            assertEquals("carouselTapToFocus must not steal child button click", 0L, carouselState.scrollOffsetPixels)

            // 2. Multi-touch tap on empty bottom half must NOT trigger tap-to-focus.
            dispatchRobolectricTwoFingerTap(
                host.view,
                first = Offset(previewCenterX, 180f),
                second = Offset(100f, 180f),
            )
            host.stepFrames(frameCount = 6)
            assertEquals("Multi-touch must not trigger tap-to-focus", 0L, carouselState.scrollOffsetPixels)

            // 3. Single tap on empty bottom half outside the button MUST focus the card.
            dispatchRobolectricTap(host.view, x = previewCenterX, y = 180f)
            host.stepFrames(frameCount = 45)
            assertEquals("Empty-surface tap must not re-click button", 1, buttonClicks[preview.index])
            assertTrue(
                "Tapping empty surface of non-focal card must focus it, offset=${carouselState.scrollOffsetPixels}",
                carouselState.scrollOffsetPixels > 0L,
            )
        }
    }

    @Test
    public fun circularCarouselBackwardFocusSearchAtIndexZeroWrapsToLastItem() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            verifyCarouselBeyondBoundsBackwardSearch(scope, circular = true)
            verifyCarouselBeyondBoundsBackwardSearch(scope, circular = false)
        } finally {
            scope.cancel()
        }
    }

    @Test
    public fun maskedCarouselItemProviderForwardsParchmentZIndexProviderAlongsideAnimateItem() {
        val state = ParchmentState()
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(0, 10L, IntOffset(0, 0), IntSize(200, 200)),
                        ParchmentItemInfo(1, 11L, IntOffset(200, 0), IntSize(200, 200)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 400L,
                totalItemsCount = 2,
                viewportSize = IntSize(400, 200),
                axisConfig = ParchmentAxisConfig(Orientation.Horizontal),
            )
        state.applyMeasureResult(info, firstIndex = 0, firstOffset = 0, nextAnchor = null)

        val zPolicy =
            ParchmentSpatialMotionPolicy { pose ->
                zIndex = if (pose.itemIndex == 1) 7.5f else 1.25f
            }
        val animSpec = tween<Float>(durationMillis = 120)
        val patternProvider =
            PatternItemProvider.collect {
                items(2, key = { 10L + it.toLong() }) { index ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .animateItem(fadeInSpec = animSpec, placementSpec = null, fadeOutSpec = null)
                            .parchmentSpatialMotion(state, index, zPolicy),
                    )
                }
            }
        val carouselProvider = MaskedCarouselItemProvider(patternProvider, RectangleShape)
        var capturedParentData: Any? = null
        var capturedResolvedZ = 0f
        var capturedAnimSpec: ParchmentItemAnimationSpec? = null

        withRobolectricComposeHost(width = 200, height = 200, content = {
            Layout(content = { carouselProvider.Item(index = 1, key = 11L) }) { measurables, constraints ->
                val primary = measurables[0].measure(constraints)
                capturedParentData = primary.parentData
                capturedResolvedZ = LayoutPlacementCore.resolvePlacedZIndex(primary)
                capturedAnimSpec = carouselProvider.animationSpecAt(1)
                layout(primary.width, primary.height) { primary.place(0, 0) }
            }
        }) {
            val provider = extractZIndexProvider(capturedParentData)
            assertNotNull("MaskedCarouselItemProvider must forward ParchmentZIndexProvider", provider)
            assertEquals(7.5f, capturedResolvedZ, 1e-4f)
            assertEquals(7.5f, requireNotNull(provider).resolveZIndex(), 1e-4f)
            assertNotNull("animateItem spec must still be extracted", capturedAnimSpec)
            assertEquals(animSpec, requireNotNull(capturedAnimSpec).fadeInSpec)
        }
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
            HookedSteppingFrameClock(stepNanos = 16_000_000L) { frame ->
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

    private fun verifyCarouselBeyondBoundsBackwardSearch(
        scope: CoroutineScope,
        circular: Boolean,
    ) {
        val state = ParchmentState()
        val controller = createTestCarouselController(state, scope, circular)
        val composedIndices = ArrayList<Int>()
        val measureScope = createCarouselProxyMeasureScope { idx -> composedIndices += idx }
        val remeasurement =
            object : Remeasurement {
                override fun forceRemeasure() {
                    val result = with(controller) { measureScope.measure(Constraints.fixed(400, 200)) }
                    result.placeChildren()
                }
            }
        state.scrollEngine.onRemeasurementAvailable(remeasurement)
        state.attach(controller, controller)
        try {
            remeasurement.forceRemeasure()
            assertEquals(circular, controller.isCircular)
            assertEquals(
                0,
                state.layoutInfo.visibleItemsInfo
                    .first()
                    .index,
            )
            val initialOffset = state.scrollOffsetPixels
            composedIndices.clear()

            var moved = false
            val result =
                controller.searchBeyondBounds(
                    forward = false,
                    focusedBounds = { if (moved) Rect(0f, 0f, 50f, 50f) else Rect(10f, 0f, 60f, 50f) },
                ) {
                    moved = true
                    "wrapped-focus"
                }
            if (circular) {
                assertEquals("wrapped-focus", result)
                assertTrue("Expected index 4 composed during backward wrap, got $composedIndices", 4 in composedIndices)
                assertEquals(
                    "searchBeyondBounds must defer scrolling to BringIntoView instead of synchronous jumpTo",
                    initialOffset,
                    state.scrollOffsetPixels,
                )
            } else {
                assertNull("Finite carousel must not wrap backward past index 0", result)
                assertEquals(initialOffset, state.scrollOffsetPixels)
            }
        } finally {
            controller.dispose()
            state.detach(controller)
        }
    }

    private fun createTestCarouselController(
        state: ParchmentState,
        scope: CoroutineScope,
        circular: Boolean,
    ): CarouselLayoutController {
        val options = ParchmentCarouselOptions(circular = circular)
        val provider =
            mutableStateOf(
                MaskedCarouselItemProvider(
                    PatternItemProvider.collect { items(5, key = { it.toLong() + 10L }) {} },
                    RectangleShape,
                    options,
                ),
            )
        val controller = CarouselLayoutController(state, provider, scope, graphicsContext = null)
        val config =
            CarouselLayoutConfig(
                preset = ParchmentCarouselPreset.HERO,
                preferredWidthPx = 180,
                previewPx = 48,
                spacingPx = 8,
                isInspection = false,
            ).withOptions(options)
        controller.sync(config)
        return controller
    }
}

private class IsolatedRobolectricComposeHost(
    val view: ComposeView,
    private val width: Int,
    private val height: Int,
    private val frameClock: BroadcastFrameClock,
) {
    private var frameTimeNanos: Long = 0L

    fun stepFrames(frameCount: Int) {
        repeat(frameCount) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
            frameTimeNanos += 16_000_000L
            frameClock.sendFrame(frameTimeNanos)
            shadowOf(Looper.getMainLooper()).idle()
            measureAndLayoutRobolectricView(view, width, height)
        }
    }
}

private class MainLooperTestDispatcher : CoroutineDispatcher() {
    private val handler = Handler(Looper.getMainLooper())

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        handler.post(block)
    }
}

private fun withRobolectricComposeHost(
    width: Int,
    height: Int,
    content: @Composable () -> Unit,
    block: (IsolatedRobolectricComposeHost) -> Unit,
) {
    val activityController = Robolectric.buildActivity(Activity::class.java).setup()
    val composeView = ComposeView(activityController.get())
    val owner = DeckCarouselRobolectricOwner()
    val frameClock = BroadcastFrameClock()
    val durationScale =
        object : MotionDurationScale {
            override val scaleFactor: Float = 1f
        }
    val hostContext = MainLooperTestDispatcher() + frameClock + durationScale
    val recomposer = Recomposer(hostContext)
    val recomposeScope = CoroutineScope(SupervisorJob() + hostContext)
    val recomposeJob = recomposeScope.launch { recomposer.runRecomposeAndApplyChanges() }
    try {
        val decor = activityController.get().window.decorView
        decor.setViewTreeLifecycleOwner(owner)
        decor.setViewTreeSavedStateRegistryOwner(owner)
        composeView.setParentCompositionContext(recomposer)
        activityController.get().setContentView(composeView, ViewGroup.LayoutParams(width, height))
        composeView.setContent(content)
        val host = IsolatedRobolectricComposeHost(composeView, width, height, frameClock)
        measureAndLayoutRobolectricView(composeView, width, height)
        host.stepFrames(frameCount = 2)
        block(host)
    } finally {
        composeView.disposeComposition()
        recomposer.cancel()
        recomposeJob.cancel()
        recomposeScope.cancel()
        owner.destroy()
        activityController.close()
        shadowOf(Looper.getMainLooper()).idle()
    }
}

private fun measureAndLayoutRobolectricView(
    view: View,
    width: Int,
    height: Int,
) {
    view.forceLayout()
    val wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
    val hSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
    view.measure(wSpec, hSpec)
    view.layout(0, 0, width, height)
    shadowOf(Looper.getMainLooper()).idle()
}

private fun dispatchRobolectricTap(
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

private fun dispatchRobolectricTwoFingerTap(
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

private class HookedSteppingFrameClock(
    private val stepNanos: Long,
    private val onFrameIndex: (Int) -> Unit,
) : MonotonicFrameClock {
    private var nowNanos: Long = 0L
    var frameCount: Int = 0
        private set

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        val current = nowNanos
        nowNanos += stepNanos
        frameCount++
        onFrameIndex(frameCount)
        return onFrame(current)
    }
}

private class DeckCarouselRobolectricOwner :
    LifecycleOwner,
    SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = registry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    init {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

private fun createCarouselProxyMeasureScope(onCompose: (Int) -> Unit): LazyLayoutMeasureScope {
    val delegate = CarouselProxyMeasureScope()
    return Proxy.newProxyInstance(
        LazyLayoutMeasureScope::class.java.classLoader,
        arrayOf(LazyLayoutMeasureScope::class.java),
    ) { _, method, args ->
        val safeArgs = args ?: emptyArray()
        if (method.name == "compose" && safeArgs.size == 1 && safeArgs[0] is Int) {
            onCompose(safeArgs[0] as Int)
            listOf(CarouselProxyMeasurable())
        } else {
            val target = delegate.javaClass.getMethod(method.name, *method.parameterTypes)
            target.invoke(delegate, *safeArgs)
        }
    } as LazyLayoutMeasureScope
}

private class CarouselProxyPlacementScope : Placeable.PlacementScope() {
    override val parentWidth: Int = 400
    override val parentLayoutDirection: LayoutDirection = LayoutDirection.Ltr
}

private class CarouselProxyMeasureScope : MeasureScope {
    override val density: Float = 1f
    override val fontScale: Float = 1f
    override val layoutDirection: LayoutDirection = LayoutDirection.Ltr

    override fun layout(
        width: Int,
        height: Int,
        alignmentLines: Map<AlignmentLine, Int>,
        rulers: (RulerScope.() -> Unit)?,
        placementBlock: Placeable.PlacementScope.() -> Unit,
    ): MeasureResult =
        object : MeasureResult {
            override val width: Int = width
            override val height: Int = height
            override val alignmentLines: Map<AlignmentLine, Int> = alignmentLines

            override fun placeChildren() {
                CarouselProxyPlacementScope().placementBlock()
            }
        }
}

private class CarouselProxyMeasurable : Measurable {
    override val parentData: Any? = null

    override fun measure(constraints: Constraints): Placeable {
        val width = if (constraints.hasBoundedWidth) constraints.minWidth else 180
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else 200
        return CarouselProxyPlaceable(width, height)
    }

    override fun minIntrinsicWidth(height: Int): Int = 180

    override fun maxIntrinsicWidth(height: Int): Int = 180

    override fun minIntrinsicHeight(width: Int): Int = 200

    override fun maxIntrinsicHeight(width: Int): Int = 200
}

private class CarouselProxyPlaceable(
    width: Int,
    height: Int,
) : Placeable() {
    init {
        measurementConstraints = Constraints.fixed(width, height)
        measuredSize = IntSize(width, height)
    }

    override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

    override fun placeAt(
        position: IntOffset,
        zIndex: Float,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) = Unit
}
