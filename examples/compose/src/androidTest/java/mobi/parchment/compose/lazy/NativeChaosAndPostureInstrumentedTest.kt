// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
import android.view.Choreographer
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.ShelfConsumerActivity
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import androidx.compose.ui.platform.ViewConfiguration as ComposeViewConfiguration

private const val CHAOS_W = 360
private const val CHAOS_H = 520
private const val POSTURE_W = 480
private const val POSTURE_STAGE_H = 600
private const val BOOK_HINGE_LEFT = 224
private const val BOOK_HINGE_RIGHT = 256
private const val TABLETOP_HINGE_TOP = 260
private const val TABLETOP_HINGE_BOTTOM = 300
private const val CHAOS_ROW_PX = 80
private const val CHAOS_TIMEOUT_MS = 6_000L

@RunWith(AndroidJUnit4::class)
class NativeChaosAndPostureInstrumentedTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun midFlingTapStopReverseFlingLivePrependAndDeletePreservesAnchor() {
        val state = ParchmentState()
        val itemsState = mutableStateOf(List(80) { 1_000L + it.toLong() })
        val prependEvents = mutableListOf<ParchmentPrependEvent>()
        withChaosRecomposer(CHAOS_W, CHAOS_H, content = {
            val rowHeight = with(LocalDensity.current) { CHAOS_ROW_PX.toDp() }
            LazyParchmentList(
                state = state,
                overscrollEffect = null,
                prependAnchorPolicy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                onPrepend = { prependEvents.add(it) },
                modifier = Modifier.fillMaxSize(),
            ) {
                val keys = itemsState.value
                items(count = keys.size, key = { keys[it] }) {
                    Box(Modifier.fillMaxWidth().height(rowHeight))
                }
            }
        }) { host ->
            awaitFrames(3)
            runMidFlingStopReverseAndLiveMutations(host, state, itemsState, prependEvents)
            verifySettledPrependAnchorPreservation(state, itemsState, prependEvents)
        }
    }

    @Test
    fun multiPointerCancelDuringScrollAndPinchToZoomMorphing() {
        val state = ParchmentState()
        val zoomState = ParchmentPinchZoomState(columnTiers = ParchmentPinchColumnTiers(1, 2, 3), initialColumns = 2)
        val tierEvents = mutableListOf<Int>()
        withChaosRecomposer(CHAOS_W, CHAOS_H, content = {
            val tileHeight = with(LocalDensity.current) { 96.toDp() }
            LazyParchmentGrid(
                columns = ParchmentGridCells.Fixed(zoomState.columnCount),
                state = state,
                overscrollEffect = null,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .parchmentPinchToZoom(state, zoomState) { tierEvents.add(it) },
            ) {
                items(60, key = { it.toLong() + 1L }) {
                    Box(Modifier.fillMaxWidth().height(tileHeight))
                }
            }
        }) { host ->
            awaitFrames(3)
            verifyMultiPointerCancelDuringScroll(host, state, zoomState)
            verifyPinchToZoomColumnMorphsAndCancel(host, state, zoomState, tierEvents)
        }
    }

    @Test
    fun livePostureAndThemeChaosOnGridAndParallaxStage() {
        verifyLiveHingeAndThemeOnGrid()
        verifyLiveHingePosturesOnParallaxStage()
    }

    @Test
    fun cardDeckRealSwipeDismissSnapBackAndMultiStepUndo() {
        val deckState = ParchmentCardDeckState()
        val dismissed = mutableListOf<Triple<Int, Long, ParchmentCardSwipeDirection>>()
        withChaosRecomposer(CHAOS_W, 440, content = {
            LazyParchmentCardDeck(
                modifier = Modifier.fillMaxSize(),
                state = deckState,
                dismissThresholdFraction = 0.35f,
                onCardDismissed = { idx, key, dir -> dismissed.add(Triple(idx, key, dir)) },
            ) {
                items(6, key = { it.toLong() + 1L }) {
                    Box(Modifier.fillMaxSize())
                }
            }
        }) { host ->
            awaitFrames(3)
            dispatchSwipe(host, Offset(70f, 220f), Offset(310f, 220f), steps = 8, stepMs = 14L)
            awaitCondition("Card 0 dismissed right") { deckState.topIndex == 1 && deckState.dismissedCount == 1 }
            assertEquals(Triple(0, 1L, ParchmentCardSwipeDirection.RIGHT), dismissed.last())

            dispatchSwipe(host, Offset(290f, 220f), Offset(40f, 220f), steps = 8, stepMs = 14L)
            awaitCondition("Card 1 dismissed left") { deckState.topIndex == 2 && deckState.dismissedCount == 2 }
            assertEquals(Triple(1, 2L, ParchmentCardSwipeDirection.LEFT), dismissed.last())

            dispatchSwipe(host, Offset(180f, 220f), Offset(225f, 220f), steps = 10, stepMs = 30L)
            awaitCondition("Sub-threshold drag snaps back cleanly") {
                deckState.topIndex == 2 && abs(deckState.swipeProgressX) < 0.01f
            }
            assertEquals(2, deckState.dismissedCount)

            runOnMain {
                assertTrue(deckState.undo())
                assertEquals(1, deckState.topIndex)
                assertEquals(1, deckState.dismissedCount)
                assertTrue(deckState.undo())
                assertEquals(0, deckState.topIndex)
                assertEquals(0, deckState.dismissedCount)
                assertFalse(deckState.canUndo)
                assertFalse(deckState.undo())
            }
        }
    }

    @Test
    fun brakingPeelCommitsAtHighRefreshButARealReversalCancels() {
        val state = ParchmentCardDeckState()
        val dismissed = mutableListOf<ParchmentCardSwipeDirection>()
        withChaosRecomposer(CHAOS_W, 440, content = {
            LazyParchmentCardDeck(
                modifier = Modifier.fillMaxSize(),
                state = state,
                onCardDismissed = { _, _, direction -> dismissed.add(direction) },
            ) {
                items(6) { Box(Modifier.fillMaxSize()) }
            }
        }) { host ->
            awaitFrames(3)
            dispatchDeckPeel(host, state, brakingPeel(18, 0.25f))
            assertEquals(0, state.topIndex)
            assertFalse(state.canUndo)

            // Cross the threshold, then retreat from 60% to 45% over the last 15 moves.
            val reversal = FloatArray(20) { if (it < 5) (it + 1) * 0.12f else 0.6f - (it - 4) * 0.01f }
            dispatchDeckPeel(host, state, reversal)
            assertEquals(0, state.topIndex)
            assertFalse(state.canUndo)
            assertTrue(dismissed.isEmpty())

            dispatchDeckPeel(host, state, brakingPeel(20, 0.55f))
            assertEquals(1, state.topIndex)
            assertEquals(1, state.dismissedCount)
            assertEquals(listOf(ParchmentCardSwipeDirection.RIGHT), dismissed)
            runOnMain {
                assertTrue(state.undo())
                assertEquals(0, state.topIndex)
                assertFalse(state.canUndo)
            }
        }
    }

    @Test
    fun brakingOneWaySwipeCommitsOnlyOnePixelPastTheThreshold() {
        val state = ParchmentCardDeckState()
        val right = ParchmentCardSwipeDirection.RIGHT
        val dismissed = mutableListOf<Triple<Int, Long, ParchmentCardSwipeDirection>>()
        withChaosRecomposer(CHAOS_W, 440, content = {
            LazyParchmentCardDeck(
                modifier = Modifier.fillMaxSize(),
                state = state,
                allowedDirections = ParchmentCardSwipeDirections(right),
                dismissThresholdFraction = 0.35f,
                onCardDismissed = { index, key, direction -> dismissed.add(Triple(index, key, direction)) },
            ) {
                items(3, key = { it + 10L }) { Box(Modifier.fillMaxSize()) }
            }
        }) { host ->
            awaitFrames(3)
            // At 360 px wide the threshold is 126 px. Slowing down without reversing
            // must neither propel the short swipe nor pull back the longer one.
            dispatchDeckPeel(host, state, brakingPeel(20, 125f / CHAOS_W))
            assertEquals(0, state.topIndex)
            assertFalse(state.canUndo)
            assertTrue(dismissed.isEmpty())

            dispatchDeckPeel(host, state, brakingPeel(20, 127f / CHAOS_W))
            assertEquals(listOf(Triple(0, 10L, right)), dismissed)
            assertEquals(1, state.topIndex)
            assertEquals(1, state.dismissedCount)
            runOnMain {
                assertTrue(state.undo())
                assertEquals(0, state.topIndex)
                assertFalse(state.canUndo)
            }
        }
    }

    @Test
    fun fontScaleChangeAtFixedDensityCancelsHeldDeckSwipe() {
        verifyDeckPointerReset(changeFontScale = true)
    }

    @Test
    fun touchSlopChangeCancelsHeldDeckSwipe() {
        verifyDeckPointerReset(changeFontScale = false)
    }

    private fun verifyDeckPointerReset(changeFontScale: Boolean) {
        val swipe = HeldCardSwipe(changeFontScale)
        withChaosRecomposer(CHAOS_W, 440, content = { swipe.Content() }, block = swipe::verify)
    }

    @Test
    fun carouselCenteredHeroTapToFocusAndPageIndicatorSync() {
        val carouselState = ParchmentState()
        withChaosRecomposer(420, 300, content = {
            val density = LocalDensity.current
            val preferredWidth = with(density) { 220.toDp() }
            val carouselHeight = with(density) { 240.toDp() }
            Column(Modifier.fillMaxSize()) {
                LazyParchmentCarousel(
                    modifier = Modifier.fillMaxWidth().height(carouselHeight),
                    preset = ParchmentCarouselPreset.CENTERED_HERO,
                    preferredCardWidth = preferredWidth,
                    state = carouselState,
                    focalSnap = true,
                    overscrollEffect = null,
                    options = ParchmentCarouselOptions(tapToFocus = true),
                ) {
                    items(8, key = { it.toLong() + 1L }) { Box(Modifier.fillMaxSize()) }
                }
                ParchmentPageIndicator(
                    state = carouselState,
                    style = ParchmentIndicatorStyle.EXPANDING_PILL,
                    modifier = Modifier.testTag("carousel-indicator"),
                )
            }
        }) { host ->
            awaitFrames(4)
            assertEquals("Page 1 of 8", readContentDescription(host, "carousel-indicator"))

            val tapTarget = findCroppedPreviewCenter(carouselState)
            dispatchTap(host, tapTarget)
            awaitCondition("Tap-to-focus scrolls carousel forward and settles") {
                !carouselState.isScrollInProgress && carouselState.scrollOffsetPixels > 0L
            }
            awaitFrames(3)
            val updatedDescription = readContentDescription(host, "carousel-indicator")
            assertTrue(
                "Expected page indicator to advance beyond Page 1 of 8, got '$updatedDescription'",
                updatedDescription.startsWith("Page ") &&
                    updatedDescription.endsWith(" of 8") &&
                    updatedDescription != "Page 1 of 8",
            )
        }
    }

    @Test
    fun accordionExpandableSectionAndChromeScrollStateEndToEnd() {
        val listState = ParchmentState()
        val accordion = ParchmentAccordionState(initialExpandedKeys = ParchmentKeySet(100L, 200L), singleExpand = false)
        val chromeRef = arrayOfNulls<ParchmentChromeScrollState>(1)
        withChaosRecomposer(CHAOS_W, 480, content = {
            AccordionChromeHarness(listState, accordion) { chromeRef[0] = it }
        }) { host ->
            awaitFrames(3)
            val chrome = checkNotNull(chromeRef[0])
            assertEquals(14, listState.layoutInfo.totalItemsCount)
            assertEquals("Expanded", readStateDescription(host, "sec-100"))
            assertEquals(0f, chrome.collapseProgress, 0.01f)
            assertTrue("Floating chrome starts visible", chrome.isFloatingChromeVisible)

            runOnMain {
                accordion.collapse(100L)
                Snapshot.sendApplyNotifications()
            }
            awaitCondition("Section 100 collapses to 8 total items") { listState.layoutInfo.totalItemsCount == 8 }
            assertEquals("Collapsed", readStateDescription(host, "sec-100"))

            runOnMain {
                accordion.expand(100L)
                Snapshot.sendApplyNotifications()
            }
            awaitCondition("Section 100 expands back to 14 items") { listState.layoutInfo.totalItemsCount == 14 }
            assertEquals("Expanded", readStateDescription(host, "sec-100"))

            dispatchSwipe(host, Offset(180f, 430f), Offset(180f, 120f), steps = 8, stepMs = 14L)
            awaitCondition("Downward scroll collapses hero and hides floating chrome") {
                !listState.isScrollInProgress && chrome.collapseProgress > 0.4f && !chrome.isFloatingChromeVisible
            }

            dispatchSwipe(host, Offset(180f, 160f), Offset(180f, 380f), steps = 8, stepMs = 14L)
            awaitCondition("Upward scroll reveals floating chrome") {
                !listState.isScrollInProgress && chrome.isFloatingChromeVisible
            }
        }
    }

    @Test
    fun dragRangeSelectLassoSelectsSpanAndRollsBackOnReversal() {
        val gridState = ParchmentState()
        val selection = ParchmentSelectionState()
        val keys = List(18) { it.toLong() + 1L }
        val counts = mutableListOf<Int>()
        withChaosRecomposer(CHAOS_W, 480, content = {
            val tileHeight = with(LocalDensity.current) { 90.toDp() }
            LazyParchmentGrid(
                columns = ParchmentGridCells.Fixed(3),
                state = gridState,
                overscrollEffect = null,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .testTag("lasso-grid")
                        .parchmentDragRangeSelect(
                            state = gridState,
                            selectionState = selection,
                            orderedKeys = { keys },
                            onSelectionChanged = { counts.add(it) },
                        ),
            ) {
                items(count = keys.size, key = { keys[it] }) {
                    Box(Modifier.fillMaxWidth().height(tileHeight))
                }
            }
        }) { host ->
            awaitFrames(3)
            val p0 = itemCenter(gridState, 0)
            val p2 = itemCenter(gridState, 2)
            val p4 = itemCenter(gridState, 4)

            val downTime = SystemClock.uptimeMillis()
            runOnMain { sendSingleTouch(host, downTime, downTime, MotionEvent.ACTION_DOWN, p0) }
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout().toLong() + 200L)
            awaitCondition("Long press activates lasso on item 0") { selection.isSelected(1L) && selection.count == 1 }
            assertEquals("1 selected", readStateDescription(host, "lasso-grid"))

            dispatchDragMove(host, downTime, p0, p4, steps = 6)
            awaitCondition("Drag to item 4 selects span 0..4") { selection.count == 5 }
            assertEquals(listOf(1L, 2L, 3L, 4L, 5L), selection.selectedKeys)

            dispatchDragMove(host, downTime, p4, p2, steps = 6)
            awaitCondition("Reverse drag to item 2 rolls back items 3..4") { selection.count == 3 }
            assertEquals(listOf(1L, 2L, 3L), selection.selectedKeys)

            runOnMain {
                sendSingleTouch(host, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, p2)
                Snapshot.sendApplyNotifications()
            }
            awaitFrames(2)
            assertEquals(listOf(1L, 2L, 3L), selection.selectedKeys)
            assertTrue("Selection change callback observed updates", counts.isNotEmpty())
        }
    }

    private fun runMidFlingStopReverseAndLiveMutations(
        host: ComposeView,
        state: ParchmentState,
        itemsState: androidx.compose.runtime.MutableState<List<Long>>,
        prependEvents: List<ParchmentPrependEvent>,
    ) {
        dispatchSwipe(host, Offset(180f, 460f), Offset(180f, 60f), steps = 4, stepMs = 10L)
        awaitFrames(2)
        assertTrue("Initial fling advances offset", state.scrollOffsetPixels > 0L)

        // Mid-fling tap stop, then immediate reverse fling, then forward fling.
        dispatchTap(host, Offset(180f, 260f))
        awaitFrames(1)
        dispatchSwipe(host, Offset(180f, 80f), Offset(180f, 460f), steps = 4, stepMs = 10L)
        awaitFrames(1)
        dispatchSwipe(host, Offset(180f, 460f), Offset(180f, 60f), steps = 4, stepMs = 10L)
        awaitFrames(1)

        // Live prepend 30 items and delete head item during active scroll.
        runOnMain {
            val prepended = List(30) { 2_000L + it.toLong() }
            itemsState.value = prepended + itemsState.value
            Snapshot.sendApplyNotifications()
        }
        awaitFrames(2)
        runOnMain {
            val current = itemsState.value
            itemsState.value = current.drop(1)
            Snapshot.sendApplyNotifications()
        }
        awaitCondition("Mid-fling chaos settles cleanly") { !state.isScrollInProgress }
        awaitFrames(2)

        assertEquals(109, state.layoutInfo.totalItemsCount)
        assertTrue("Prepend event recorded 30 items", prependEvents.any { it.prependedCount == 30 })
        assertValidNonOverlappingVerticalItems(state)
    }

    private fun verifySettledPrependAnchorPreservation(
        state: ParchmentState,
        itemsState: androidx.compose.runtime.MutableState<List<Long>>,
        prependEvents: List<ParchmentPrependEvent>,
    ) {
        runOnMain { runBlocking { state.scrollToItem(45, 0) } }
        awaitFrames(2)
        val anchorBefore = state.layoutInfo.visibleItemsInfo.first()
        val beforeCount = prependEvents.size
        runOnMain {
            val prepended = List(30) { 3_000L + it.toLong() }
            itemsState.value = prepended + itemsState.value.dropLast(1)
            Snapshot.sendApplyNotifications()
        }
        awaitFrames(3)
        assertTrue("Second prepend emitted anchor event", prependEvents.size > beforeCount)
        val anchorAfter = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == anchorBefore.key }
        assertTrue("Anchored key ${anchorBefore.key} stayed visible after prepend+delete", anchorAfter != null)
        assertTrue(
            "Anchor Y drift bounded: before=${anchorBefore.offset.y}, after=${anchorAfter!!.offset.y}",
            abs(anchorAfter.offset.y - anchorBefore.offset.y) <= 2,
        )
    }

    private fun verifyMultiPointerCancelDuringScroll(
        host: ComposeView,
        state: ParchmentState,
        zoomState: ParchmentPinchZoomState,
    ) {
        runOnMain {
            val downTime = SystemClock.uptimeMillis()
            sendSingleTouch(host, downTime, downTime, MotionEvent.ACTION_DOWN, Offset(180f, 400f))
            sendSingleTouch(host, downTime, downTime + 16L, MotionEvent.ACTION_MOVE, Offset(180f, 320f))
            sendTwoFingerTouch(
                host,
                TwoFingerEvent(
                    downTime = downTime,
                    eventTime = downTime + 32L,
                    action = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    first = Offset(160f, 300f),
                    second = Offset(220f, 240f),
                ),
            )
            sendTwoFingerTouch(
                host,
                TwoFingerEvent(
                    downTime = downTime,
                    eventTime = downTime + 48L,
                    action = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    first = Offset(160f, 300f),
                    second = Offset(220f, 240f),
                ),
            )
            sendSingleTouch(host, downTime, downTime + 64L, MotionEvent.ACTION_CANCEL, Offset(160f, 300f))
            Snapshot.sendApplyNotifications()
        }
        awaitCondition("Multi-pointer cancel clears pinch state") {
            !zoomState.isPinching && abs(zoomState.visualScale - 1f) < 0.01f
        }
        assertTrue("Grid still populated after cancel", state.layoutInfo.visibleItemsInfo.isNotEmpty())
    }

    private fun verifyPinchToZoomColumnMorphsAndCancel(
        host: ComposeView,
        state: ParchmentState,
        zoomState: ParchmentPinchZoomState,
        tierEvents: List<Int>,
    ) {
        // Pinch OUT (spread): 2 -> 1 column.
        dispatchPinch(host, startSpanHalf = 30f, endSpanHalf = 110f, cancel = false)
        awaitCondition("Pinch out settles at 1 column") {
            zoomState.columnCount == 1 && !zoomState.isPinching && abs(zoomState.visualScale - 1f) < 0.01f
        }
        assertTrue(
            "Single-column tile fills width: ${state.layoutInfo.visibleItemsInfo.first().size.width}",
            state.layoutInfo.visibleItemsInfo
                .first()
                .size.width >= CHAOS_W - 2,
        )

        // Pinch IN (contract): 1 -> 2 -> 3 columns.
        dispatchPinch(host, startSpanHalf = 130f, endSpanHalf = 22f, cancel = false)
        awaitCondition("Pinch in settles at 3 columns") {
            zoomState.columnCount == 3 && !zoomState.isPinching && abs(zoomState.visualScale - 1f) < 0.01f
        }
        val distinctX =
            state.layoutInfo.visibleItemsInfo
                .take(3)
                .map { it.offset.x }
                .toSet()
        assertEquals("Three columns occupy 3 distinct X lanes", 3, distinctX.size)
        assertTrue("Tier events observed 1 and 3, saw $tierEvents", 1 in tierEvents && 3 in tierEvents)

        // Mid-pinch ACTION_CANCEL settles cleanly without sticking in pinch state.
        dispatchPinch(host, startSpanHalf = 40f, endSpanHalf = 80f, cancel = true)
        awaitCondition("Cancelled pinch settles cleanly") {
            !zoomState.isPinching && abs(zoomState.visualScale - 1f) < 0.01f
        }
        assertTrue("Grid remains valid after pinch cancel", state.layoutInfo.visibleItemsInfo.isNotEmpty())
    }

    private fun verifyLiveHingeAndThemeOnGrid() {
        val gridState = ParchmentState()
        val hingeState = mutableStateOf(ParchmentHingeBounds.None)
        val darkThemeState = mutableStateOf(false)
        val bookHinge = ParchmentHingeBounds(BOOK_HINGE_LEFT, 0, BOOK_HINGE_RIGHT, CHAOS_H, true, true)
        val tabletopHinge = ParchmentHingeBounds(0, TABLETOP_HINGE_TOP, POSTURE_W, TABLETOP_HINGE_BOTTOM, false, true)
        withChaosRecomposer(POSTURE_W, CHAOS_H, content = {
            val tileHeight = with(LocalDensity.current) { 90.toDp() }
            val surfaceColor = if (darkThemeState.value) Color.DarkGray else Color.White
            CompositionLocalProvider(LocalParchmentHingeBounds provides hingeState.value) {
                LazyParchmentGrid(
                    columns = ParchmentGridCells.Fixed(4),
                    state = gridState,
                    overscrollEffect = null,
                    modifier = Modifier.fillMaxSize().background(surfaceColor),
                ) {
                    items(40, key = { it.toLong() + 1L }) { Box(Modifier.fillMaxWidth().height(tileHeight)) }
                }
            }
        }) {
            awaitFrames(3)
            assertTrue(gridState.layoutInfo.visibleItemsInfo.isNotEmpty())
            toggleHingeAndTheme(hingeState, darkThemeState, bookHinge, dark = true)
            assertZeroGridItemsCrossBookHinge(gridState)
            toggleHingeAndTheme(hingeState, darkThemeState, tabletopHinge, dark = false)
            assertTrue("Grid stays populated in tabletop posture", gridState.layoutInfo.visibleItemsInfo.isNotEmpty())
            toggleHingeAndTheme(hingeState, darkThemeState, ParchmentHingeBounds.None, dark = false)
            assertTrue("Grid stays populated returning to flat", gridState.layoutInfo.visibleItemsInfo.isNotEmpty())
        }
    }

    private fun toggleHingeAndTheme(
        hingeState: androidx.compose.runtime.MutableState<ParchmentHingeBounds>,
        darkThemeState: androidx.compose.runtime.MutableState<Boolean>,
        nextHinge: ParchmentHingeBounds,
        dark: Boolean,
    ) {
        runOnMain {
            hingeState.value = nextHinge
            darkThemeState.value = dark
            Snapshot.sendApplyNotifications()
        }
        awaitFrames(4)
    }

    private fun verifyLiveHingePosturesOnParallaxStage() {
        val stageState = ParchmentState()
        val hingeState = mutableStateOf(ParchmentHingeBounds.None)
        val bgCoords = HashMap<Long, LayoutCoordinates>()
        val bookHinge = ParchmentHingeBounds(BOOK_HINGE_LEFT, 0, BOOK_HINGE_RIGHT, POSTURE_STAGE_H, true, true)
        val tabletopHinge = ParchmentHingeBounds(0, TABLETOP_HINGE_TOP, POSTURE_W, TABLETOP_HINGE_BOTTOM, false, true)

        withChaosRecomposer(POSTURE_W, POSTURE_STAGE_H, content = {
            ParallaxPostureHarness(stageState, hingeState.value, bgCoords)
        }) {
            awaitFrames(3)
            assertEquals(POSTURE_STAGE_H, stageState.layoutInfo.viewportSize.height)
            assertEquals(0, firstVisibleOffsetY(stageState))

            updateHinge(hingeState, bookHinge)
            assertEquals(POSTURE_STAGE_H, stageState.layoutInfo.viewportSize.height)

            updateHinge(hingeState, tabletopHinge)
            assertEquals(POSTURE_STAGE_H - TABLETOP_HINGE_BOTTOM, stageState.layoutInfo.viewportSize.height)
            assertEquals(TABLETOP_HINGE_BOTTOM, firstVisibleOffsetY(stageState))
            runOnMain {
                val bgY = checkNotNull(bgCoords[1L]).positionInRoot().y
                assertTrue("Tabletop background stays in upper pane: y=$bgY", bgY <= TABLETOP_HINGE_TOP.toFloat())
            }

            updateHinge(hingeState, ParchmentHingeBounds.None)
            assertEquals(POSTURE_STAGE_H, stageState.layoutInfo.viewportSize.height)
            assertEquals(0, firstVisibleOffsetY(stageState))
        }
    }

    private fun updateHinge(
        hingeState: androidx.compose.runtime.MutableState<ParchmentHingeBounds>,
        next: ParchmentHingeBounds,
    ) {
        runOnMain {
            hingeState.value = next
            Snapshot.sendApplyNotifications()
        }
        awaitFrames(4)
    }

    private fun firstVisibleOffsetY(state: ParchmentState): Int =
        state.layoutInfo.visibleItemsInfo
            .first()
            .offset.y

    @Composable
    private fun ParallaxPostureHarness(
        stageState: ParchmentState,
        hinge: ParchmentHingeBounds,
        bgCoords: MutableMap<Long, LayoutCoordinates>,
    ) {
        val density = LocalDensity.current
        val sceneHeight = with(density) { 400.toDp() }
        val scenes =
            remember(sceneHeight) {
                ParchmentSceneList.of(ParchmentSceneSpec(1L, sceneHeight), ParchmentSceneSpec(2L, sceneHeight))
            }
        CompositionLocalProvider(LocalParchmentHingeBounds provides hinge) {
            ParchmentParallaxStage(
                foregroundScenes = scenes,
                backgroundScenes = scenes,
                state = stageState,
                overscrollEffect = null,
                modifier = Modifier.fillMaxSize(),
                backgroundContent = { id -> Box(Modifier.fillMaxSize().onPlaced { bgCoords[id] = it }) },
                foregroundContent = { Box(Modifier.fillMaxSize()) },
            )
        }
    }

    private fun withChaosRecomposer(
        widthPx: Int,
        heightPx: Int,
        content: @Composable () -> Unit,
        block: (ComposeView) -> Unit,
    ) {
        val recomposerJob = Job()
        val context = AndroidUiDispatcher.Main + ChaosActiveMotionScale + recomposerJob
        val recomposer = Recomposer(context)
        var runner: Job? = null
        lateinit var host: ComposeView
        try {
            runOnMain {
                runner = CoroutineScope(context).launch { recomposer.runRecomposeAndApplyChanges() }
                activity.scenario.onActivity { screen ->
                    val view = ComposeView(screen)
                    view.setParentCompositionContext(recomposer)
                    view.setContent(content)
                    screen.setContentView(view, ViewGroup.LayoutParams(widthPx, heightPx))
                    host = view
                }
            }
            block(host)
        } finally {
            runOnMain {
                recomposer.cancel()
                runner?.cancel()
                recomposerJob.cancel()
            }
        }
    }
}

private class HeldCardSwipe(
    private val changeFontScale: Boolean,
) {
    private val state = ParchmentCardDeckState()
    private val dismissed = mutableListOf<Triple<Int, Long, ParchmentCardSwipeDirection>>()
    private val changed = mutableStateOf(false)
    private var applied = false

    @Composable
    fun Content() {
        val updated = changed.value
        val scale = if (updated && changeFontScale) 1.25f else 1f
        val density = remember(scale) { Density(2.625f, scale) }
        val base = LocalViewConfiguration.current
        val slop = if (updated && !changeFontScale) 28f else 21f
        val config =
            remember(base, slop) {
                object : ComposeViewConfiguration by base {
                    override val touchSlop: Float = slop
                }
            }
        CompositionLocalProvider(LocalDensity provides density, LocalViewConfiguration provides config) {
            LazyParchmentCardDeck(
                modifier = Modifier.fillMaxSize(),
                state = state,
                dismissThresholdFraction = 0.35f,
                onCardDismissed = { index, key, direction -> dismissed.add(Triple(index, key, direction)) },
            ) {
                items(6, key = { it.toLong() + 1L }) { Box(Modifier.fillMaxSize()) }
            }
            SideEffect { applied = updated }
        }
    }

    fun verify(host: ComposeView) {
        awaitFrames(3)
        val start = Offset(72f, 220f)
        val end = Offset(270f, 220f)
        val down = SystemClock.uptimeMillis() - 8L
        runOnMain {
            sendSingleTouch(host, down, down, MotionEvent.ACTION_DOWN, start)
            sendSingleTouch(host, down, down + 8L, MotionEvent.ACTION_MOVE, end)
            assertTrue(state.isDragging)
            assertEquals(0.55f, state.swipeProgressX, 0.001f)
            changed.value = true
            Snapshot.sendApplyNotifications()
        }
        awaitCondition("Configuration applied with pointer still down") { applied }
        runOnMain {
            assertSwipeCancelled()
            sendSingleTouch(host, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, end)
            Snapshot.sendApplyNotifications()
        }
        awaitFrames(2)
        runOnMain { assertSwipeCancelled() }

        // Reverse direction so a stale right dismissal cannot pass as the new swipe.
        val next = SystemClock.uptimeMillis()
        runOnMain {
            sendSingleTouch(host, next, next, MotionEvent.ACTION_DOWN, end)
            assertSwipeCancelled()
        }
        awaitFrames(1)
        runOnMain {
            val first = end - Offset(36f, 0f)
            sendSingleTouch(host, next, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, first)
            assertTrue(state.isDragging)
            assertEquals(-0.1f, state.swipeProgressX, 0.001f)
            assertEquals(0f, state.swipeProgressY, 0f)
        }
        awaitFrames(1)
        runOnMain {
            sendSingleTouch(host, next, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, start)
            sendSingleTouch(host, next, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, start)
            Snapshot.sendApplyNotifications()
        }
        awaitCondition("Fresh swipe settles") { !state.isDragging }
        assertEquals(0f, state.swipeProgressX, 0f)
        assertEquals(0f, state.swipeProgressY, 0f)
        assertEquals(listOf(Triple(0, 1L, ParchmentCardSwipeDirection.LEFT)), dismissed)
        assertEquals(1, state.topIndex)
        assertEquals(1, state.dismissedCount)
    }

    private fun assertSwipeCancelled() {
        assertFalse(state.isDragging)
        assertEquals(0f, state.swipeProgressX, 0f)
        assertEquals(0f, state.swipeProgressY, 0f)
        assertEquals(0, state.topIndex)
        assertFalse(state.canUndo)
        assertTrue(dismissed.isEmpty())
    }
}

private fun assertZeroGridItemsCrossBookHinge(gridState: ParchmentState) {
    val visible = gridState.layoutInfo.visibleItemsInfo
    assertTrue("Expected visible items in Book posture", visible.isNotEmpty())
    var leftCount = 0
    var rightCount = 0
    for (item in visible) {
        val left = item.offset.x
        val right = left + item.size.width
        val strictlyLeft = right <= BOOK_HINGE_LEFT
        val strictlyRight = left >= BOOK_HINGE_RIGHT
        val hingeMsg =
            "Single-pane grid card ${item.index} [$left..$right] intersects " +
                "hinge [$BOOK_HINGE_LEFT..$BOOK_HINGE_RIGHT]"
        assertTrue(hingeMsg, strictlyLeft || strictlyRight)
        if (strictlyLeft) leftCount++ else rightCount++
    }
    assertTrue("Expected cards in left pane, got $leftCount", leftCount > 0)
    assertTrue("Expected cards in right pane, got $rightCount", rightCount > 0)
}

private fun assertValidNonOverlappingVerticalItems(state: ParchmentState) {
    val visible = state.layoutInfo.visibleItemsInfo
    assertTrue("Expected visible items after chaos", visible.isNotEmpty())
    var previousBottom = Int.MIN_VALUE
    for (item in visible) {
        assertTrue("Positive item height", item.size.height > 0)
        assertTrue("Non-overlapping item ${item.index}", item.offset.y >= previousBottom)
        previousBottom = item.offset.y + item.size.height
    }
}

@Composable
private fun AccordionChromeHarness(
    listState: ParchmentState,
    accordion: ParchmentAccordionState,
    onChromeReady: (ParchmentChromeScrollState) -> Unit,
) {
    val density = LocalDensity.current
    val rowHeight = with(density) { 70.toDp() }
    val headerHeight = with(density) { 48.toDp() }
    val chrome =
        rememberParchmentChromeScrollState(
            state = listState,
            collapseRange = with(density) { 160.toDp() },
            hideThreshold = with(density) { 24.toDp() },
            showThreshold = with(density) { 16.toDp() },
        )
    onChromeReady(chrome)
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(headerHeight).parchmentCollapsingHeader(chrome))
        LazyParchmentList(
            state = listState,
            overscrollEffect = null,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            expandableSection(
                sectionKey = 100L,
                accordionState = accordion,
                stickyHeader = true,
                header = { _, headerModifier ->
                    Box(
                        headerModifier
                            .fillMaxWidth()
                            .height(headerHeight)
                            .testTag("sec-100")
                            .clickable { accordion.toggle(100L) },
                    )
                },
            ) {
                items(6, key = { 101L + it.toLong() }) { Box(Modifier.fillMaxWidth().height(rowHeight)) }
            }
            expandableSection(
                sectionKey = 200L,
                accordionState = accordion,
                stickyHeader = true,
                header = { _, headerModifier ->
                    Box(
                        headerModifier
                            .fillMaxWidth()
                            .height(headerHeight)
                            .testTag("sec-200")
                            .clickable { accordion.toggle(200L) },
                    )
                },
            ) {
                items(6, key = { 201L + it.toLong() }) { Box(Modifier.fillMaxWidth().height(rowHeight)) }
            }
        }
    }
}

private fun findCroppedPreviewCenter(state: ParchmentState): Offset {
    val visible = state.layoutInfo.visibleItemsInfo
    assertTrue("Expected at least 2 visible carousel cards", visible.size >= 2)
    val maxWidth = visible.maxOf { it.size.width }
    val preview =
        visible.firstOrNull { it.index > 0 && it.size.width < maxWidth }
            ?: visible.last()
    return Offset(
        preview.offset.x + preview.size.width * 0.5f,
        preview.offset.y + preview.size.height * 0.5f,
    )
}

private fun itemCenter(
    state: ParchmentState,
    index: Int,
): Offset {
    val item = state.layoutInfo.visibleItemsInfo.first { it.index == index }
    return Offset(item.offset.x + item.size.width * 0.5f, item.offset.y + item.size.height * 0.5f)
}

private fun dispatchPinch(
    view: View,
    startSpanHalf: Float,
    endSpanHalf: Float,
    cancel: Boolean,
) {
    runOnMain {
        val cx = CHAOS_W * 0.5f
        val cy = CHAOS_H * 0.5f
        val downTime = SystemClock.uptimeMillis()
        val pointerDown = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val pointerUp = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val p0Start = Offset(cx - startSpanHalf, cy)
        val p1Start = Offset(cx + startSpanHalf, cy)
        sendSingleTouch(view, downTime, downTime, MotionEvent.ACTION_DOWN, p0Start)
        sendTwoFingerTouch(view, TwoFingerEvent(downTime, downTime + 12L, pointerDown, p0Start, p1Start))
        val steps = 8
        for (step in 1..steps) {
            val fraction = step.toFloat() / steps.toFloat()
            val spanDelta = (endSpanHalf - startSpanHalf) * fraction
            val half = startSpanHalf + spanDelta
            val stepOffsetMs = (step + 1) * 16L
            val move =
                TwoFingerEvent(
                    downTime = downTime,
                    eventTime = downTime + stepOffsetMs,
                    action = MotionEvent.ACTION_MOVE,
                    first = Offset(cx - half, cy),
                    second = Offset(cx + half, cy),
                )
            sendTwoFingerTouch(view, move)
        }
        val p0End = Offset(cx - endSpanHalf, cy)
        val p1End = Offset(cx + endSpanHalf, cy)
        val endOffsetMs = (steps + 2) * 16L
        val endTime = downTime + endOffsetMs
        if (cancel) {
            sendTwoFingerTouch(view, TwoFingerEvent(downTime, endTime, MotionEvent.ACTION_CANCEL, p0End, p1End))
        } else {
            sendTwoFingerTouch(view, TwoFingerEvent(downTime, endTime, pointerUp, p0End, p1End))
            sendSingleTouch(view, downTime, endTime + 16L, MotionEvent.ACTION_UP, p0End)
        }
        Snapshot.sendApplyNotifications()
    }
}

private fun dispatchDragMove(
    view: View,
    downTime: Long,
    start: Offset,
    end: Offset,
    steps: Int,
) {
    runOnMain {
        val baseTime = SystemClock.uptimeMillis()
        for (step in 1..steps) {
            val frac = step.toFloat() / steps.toFloat()
            val pt = Offset(start.x + (end.x - start.x) * frac, start.y + (end.y - start.y) * frac)
            sendSingleTouch(view, downTime, baseTime + step * 16L, MotionEvent.ACTION_MOVE, pt)
        }
        Snapshot.sendApplyNotifications()
    }
}

private fun brakingPeel(
    steps: Int,
    distance: Float,
): FloatArray =
    FloatArray(steps) {
        val remaining = 1f - (it + 1).toFloat() / steps
        distance * (1f - remaining * remaining * remaining)
    }

private fun dispatchDeckPeel(
    view: View,
    state: ParchmentCardDeckState,
    offsets: FloatArray,
) {
    runOnMain {
        // Replay a 144 Hz touch stream independently of the display and main thread scheduling.
        val down = SystemClock.uptimeMillis() - (offsets.size + 1) * 1_000L / 144
        val start = Offset(view.width * 0.2f, view.height * 0.5f)
        sendSingleTouch(view, down, down, MotionEvent.ACTION_DOWN, start)
        var point = start
        offsets.forEachIndexed { index, offset ->
            point = Offset(start.x + view.width * offset, start.y)
            val time = down + (index + 1) * 1_000L / 144
            sendSingleTouch(view, down, time, MotionEvent.ACTION_MOVE, point)
        }
        assertTrue(state.isDragging)
        assertEquals(offsets.last(), state.swipeProgressX, 0.001f)
        sendSingleTouch(view, down, down + (offsets.size + 1) * 1_000L / 144, MotionEvent.ACTION_UP, point)
        Snapshot.sendApplyNotifications()
    }
    awaitCondition("Deck settles after peel") { !state.isDragging }
    assertEquals(0f, state.swipeProgressX, 0f)
    assertEquals(0f, state.swipeProgressY, 0f)
}

private fun dispatchSwipe(
    view: View,
    start: Offset,
    end: Offset,
    steps: Int,
    stepMs: Long,
) {
    runOnMain {
        val downTime = SystemClock.uptimeMillis()
        sendSingleTouch(view, downTime, downTime, MotionEvent.ACTION_DOWN, start)
        for (step in 1..steps) {
            val frac = step.toFloat() / steps.toFloat()
            val pt = Offset(start.x + (end.x - start.x) * frac, start.y + (end.y - start.y) * frac)
            sendSingleTouch(view, downTime, downTime + step * stepMs, MotionEvent.ACTION_MOVE, pt)
        }
        sendSingleTouch(view, downTime, downTime + (steps + 1) * stepMs, MotionEvent.ACTION_UP, end)
        Snapshot.sendApplyNotifications()
    }
}

private fun dispatchTap(
    view: View,
    point: Offset,
) {
    runOnMain {
        val downTime = SystemClock.uptimeMillis()
        sendSingleTouch(view, downTime, downTime, MotionEvent.ACTION_DOWN, point)
        sendSingleTouch(view, downTime, downTime + 20L, MotionEvent.ACTION_UP, point)
        Snapshot.sendApplyNotifications()
    }
}

private fun sendSingleTouch(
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
    } finally {
        event.recycle()
    }
}

private fun sendTwoFingerTouch(
    view: View,
    spec: TwoFingerEvent,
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
                x = spec.first.x
                y = spec.first.y
                pressure = 1f
                size = 1f
            },
            MotionEvent.PointerCoords().apply {
                x = spec.second.x
                y = spec.second.y
                pressure = 1f
                size = 1f
            },
        )
    val event =
        MotionEvent.obtain(
            spec.downTime,
            spec.eventTime,
            spec.action,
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
    } finally {
        event.recycle()
    }
}

private fun readContentDescription(
    host: ComposeView,
    tag: String,
): String {
    var result = ""
    runOnMain {
        val root = findRootForTest(host).semanticsOwner.unmergedRootSemanticsNode
        val node = findNodeByTag(root, tag)
        result =
            node.config
                .getOrNull(SemanticsProperties.ContentDescription)
                ?.singleOrNull()
                .orEmpty()
    }
    return result
}

private fun readStateDescription(
    host: ComposeView,
    tag: String,
): String {
    var result = ""
    runOnMain {
        val root = findRootForTest(host).semanticsOwner.unmergedRootSemanticsNode
        val node = findNodeByTag(root, tag)
        val direct = node.config.getOrNull(SemanticsProperties.StateDescription)
        val parent = node.parent?.config?.getOrNull(SemanticsProperties.StateDescription)
        result = direct ?: parent.orEmpty()
    }
    return result
}

private fun findRootForTest(view: View): RootForTest {
    if (view is RootForTest) return view
    if (view is ViewGroup) {
        for (index in 0 until view.childCount) {
            val found = runCatching { findRootForTest(view.getChildAt(index)) }.getOrNull()
            if (found != null) return found
        }
    }
    error("No RootForTest found under $view")
}

private fun findNodeByTag(
    node: SemanticsNode,
    tag: String,
): SemanticsNode {
    if (node.config.getOrNull(SemanticsProperties.TestTag) == tag) return node
    for (child in node.children) {
        val found = runCatching { findNodeByTag(child, tag) }.getOrNull()
        if (found != null) return found
    }
    error("No semantics node with tag $tag")
}

private fun awaitCondition(
    description: String,
    predicate: () -> Boolean,
) {
    val deadline = SystemClock.uptimeMillis() + CHAOS_TIMEOUT_MS
    var satisfied = false
    while (!satisfied && SystemClock.uptimeMillis() < deadline) {
        awaitFrames(1)
        runOnMain { satisfied = predicate() }
    }
    assertTrue(description, satisfied)
}

private fun awaitFrames(count: Int) {
    repeat(count) {
        val latch = CountDownLatch(1)
        runOnMain { Choreographer.getInstance().postFrameCallback { latch.countDown() } }
        assertTrue("Timed out waiting for frame", latch.await(5, TimeUnit.SECONDS))
    }
    InstrumentationRegistry.getInstrumentation().waitForIdleSync()
}

private fun runOnMain(block: () -> Unit) {
    InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
}

private class TwoFingerEvent(
    val downTime: Long,
    val eventTime: Long,
    val action: Int,
    val first: Offset,
    val second: Offset,
)

private object ChaosActiveMotionScale : MotionDurationScale {
    override val scaleFactor: Float = 1f
}
