// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPinchColumnTiers
import mobi.parchment.compose.lazy.ParchmentPinchZoomState
import mobi.parchment.compose.lazy.ParchmentPlaybackEligibility
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentViewabilityConfig
import mobi.parchment.compose.lazy.ParchmentViewabilityEvent
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType
import mobi.parchment.compose.lazy.ParchmentViewabilityTracker
import mobi.parchment.compose.lazy.internal.core.NO_DEADLINE
import mobi.parchment.compose.lazy.internal.interactions.PinchZoomNode
import mobi.parchment.compose.lazy.internal.interactions.buildPinchZoomAccessibilityActions
import mobi.parchment.compose.lazy.internal.interactions.findPinchFocalAnchor
import mobi.parchment.compose.lazy.internal.interactions.lockFocalAnchor
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

public class NativePinchAndPlaybackFocusTest {
    @Test
    public fun pinchZoomStateValidatesTiersStepsClampsAndRoundTripsSaver() {
        assertThrowsIllegalArgument { ParchmentPinchZoomState(ParchmentPinchColumnTiers(2), 2) }
        assertThrowsIllegalArgument { ParchmentPinchZoomState(ParchmentPinchColumnTiers(2, 2), 2) }
        assertThrowsIllegalArgument { ParchmentPinchZoomState(ParchmentPinchColumnTiers(0, 2), 2) }
        assertThrowsIllegalArgument { ParchmentPinchZoomState(ParchmentPinchColumnTiers(-1, 3), 3) }

        val state = ParchmentPinchZoomState(ParchmentPinchColumnTiers(5, 2, 4, 2, 1), initialColumns = 3)
        assertEquals(listOf(1, 2, 4, 5), state.columnTiers)
        assertEquals(2, state.columnCount)
        assertEquals(1, state.tierIndex)
        assertEquals(1f, state.zoomProgress, 0.0001f)
        assertEquals(1f, state.visualScale, 0.0001f)
        assertEquals(0.5f, state.pivotFractionX, 0.0001f)
        assertEquals(0.5f, state.pivotFractionY, 0.0001f)
        assertFalse(state.isPinching)
        assertNull(state.focalItemKey)
        assertTrue(state.canZoomIn)
        assertTrue(state.canZoomOut)

        assertTrue(state.zoomIn())
        assertEquals(1, state.columnCount)
        assertFalse(state.canZoomIn)
        assertFalse(state.zoomIn())

        assertTrue(state.zoomOut())
        assertEquals(2, state.columnCount)
        assertTrue(state.setColumnCount(5))
        assertEquals(5, state.columnCount)
        assertFalse(state.canZoomOut)
        assertFalse(state.zoomOut())
        assertFalse(state.setColumnCount(5))
        assertFalse(state.setColumnCount(0))
        assertFalse(state.setColumnCount(-3))

        val saved = with(ParchmentPinchZoomState.Saver) { AlwaysAllowSaverScope.save(state) }
        assertNotNull(saved)
        val restored = ParchmentPinchZoomState.Saver.restore(saved!!)
        assertNotNull(restored)
        assertEquals(listOf(1, 2, 4, 5), restored!!.columnTiers)
        assertEquals(5, restored.columnCount)
        assertEquals(3, restored.tierIndex)
        assertEquals(1f, restored.visualScale, 0.0001f)
        assertNull(ParchmentPinchZoomState.Saver.restore(listOf(0, 1)))
    }

    @Test
    public fun pinchZoomContinuousProgressCrossesTiersAndResetsOnSettle() {
        val zoomState = ParchmentPinchZoomState(ParchmentPinchColumnTiers(1, 2, 3, 4), initialColumns = 3)
        zoomState.beginPinch(focalKey = 42L, pivotX = 0.4f, pivotY = 0.6f)
        assertTrue(zoomState.isPinching)
        assertEquals(42L, zoomState.focalItemKey)
        assertEquals(0.4f, zoomState.pivotFractionX, 0.0001f)
        assertEquals(0.6f, zoomState.pivotFractionY, 0.0001f)

        assertFalse(zoomState.updatePinchScale(scaleFactor = 1.15f, pivotX = 0.4f, pivotY = 0.6f))
        assertEquals(3, zoomState.columnCount)
        assertTrue(zoomState.zoomProgress < 2f)
        assertTrue(zoomState.visualScale > 1f)

        assertTrue(zoomState.updatePinchScale(scaleFactor = 1.35f, pivotX = 0.4f, pivotY = 0.6f))
        assertEquals(2, zoomState.columnCount)
        assertEquals(1, zoomState.tierIndex)

        assertTrue(zoomState.updatePinchScale(scaleFactor = 0.55f, pivotX = 0.5f, pivotY = 0.5f))
        assertTrue(zoomState.columnCount >= 3)

        zoomState.endPinch(settleImmediately = true)
        assertFalse(zoomState.isPinching)
        assertEquals(1f, zoomState.visualScale, 0.0001f)
        assertEquals(zoomState.tierIndex.toFloat(), zoomState.zoomProgress, 0.0001f)
        assertNull(zoomState.focalItemKey)
    }

    @Test
    public fun pinchZoomFocalLookupLocksAnchorAndRegistersTalkBackActions() {
        val layoutInfo =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(10, 100L, IntOffset(0, 20), IntSize(140, 140)),
                        ParchmentItemInfo(11, 101L, IntOffset(160, 20), IntSize(140, 140)),
                        ParchmentItemInfo(12, 102L, IntOffset(0, 180), IntSize(140, 140)),
                    ),
                viewportStartOffset = 500L,
                viewportEndOffset = 1_100L,
                totalItemsCount = 40,
                viewportSize = IntSize(300, 600),
                axisConfig =
                    ParchmentAxisConfig(
                        orientation = Orientation.Vertical,
                        reverseLayout = false,
                        beforeContentPadding = 20,
                    ),
            )
        val hit = findPinchFocalAnchor(layoutInfo, centroidX = 200f, centroidY = 90f)
        assertNotNull(hit)
        assertEquals(101L, hit!!.key)
        assertEquals(11, hit.index)
        assertEquals(0, hit.edgeFromPadding)

        val gapNearest = findPinchFocalAnchor(layoutInfo, centroidX = 150f, centroidY = 260f)
        assertNotNull(gapNearest)
        assertEquals(102L, gapNearest!!.key)
        assertEquals(160, gapNearest.edgeFromPadding)

        val parchmentState = ParchmentState()
        parchmentState.applyMeasureResult(layoutInfo, 10, 0, ParchmentAnchor(100L, 10, 0))
        lockFocalAnchor(parchmentState, hit)
        assertEquals(ParchmentAnchor(101L, 11, 0), parchmentState.anchor)
        assertEquals(11, parchmentState.pendingTarget?.index)
        assertEquals(0, parchmentState.pendingTarget?.scrollOffset)

        val zoomState = ParchmentPinchZoomState(ParchmentPinchColumnTiers(1, 2, 3, 4), initialColumns = 3)
        val tierEvents = ArrayList<Int>()
        val actions =
            buildPinchZoomAccessibilityActions(
                state = parchmentState,
                zoomState = zoomState,
                layoutDirection = LayoutDirection.Ltr,
                onTierChanged = { tierEvents.add(it) },
            )
        assertEquals(setOf("Zoom in", "Zoom out"), actions.map { it.label }.toSet())
        val zoomInAction = actions.first { it.label == "Zoom in" }
        assertTrue(zoomInAction.action())
        assertEquals(2, zoomState.columnCount)
        assertEquals(listOf(2), tierEvents)
    }

    @Test
    public fun pinchZoomNodeIgnoresSingleFingerAndHandlesTwoFingerSpread() {
        val parchmentState = ParchmentState()
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(4, 400L, IntOffset(0, 100), IntSize(150, 150)),
                        ParchmentItemInfo(5, 500L, IntOffset(150, 100), IntSize(150, 150)),
                    ),
                viewportStartOffset = 200L,
                viewportEndOffset = 800L,
                totalItemsCount = 30,
                viewportSize = IntSize(300, 600),
                axisConfig = ParchmentAxisConfig(Orientation.Vertical),
            )
        parchmentState.applyMeasureResult(info, 4, 0, ParchmentAnchor(400L, 4, 100))
        val zoomState = ParchmentPinchZoomState(ParchmentPinchColumnTiers(1, 2, 3, 4), initialColumns = 3)
        val tierChanges = ArrayList<Int>()
        val node = PinchZoomNode(parchmentState, zoomState, enabled = true, onTierChanged = { tierChanges.add(it) })
        val bounds = IntSize(300, 600)

        val singleFinger = pointerChange(id = 1L, position = Offset(200f, 150f), pressed = true)
        node.onPointerEvent(PointerEvent(listOf(singleFinger)), PointerEventPass.Initial, bounds)
        assertFalse(singleFinger.isConsumed)
        assertFalse(zoomState.isPinching)

        val downA = pointerChange(id = 1L, position = Offset(150f, 175f), pressed = true)
        val downB = pointerChange(id = 2L, position = Offset(250f, 175f), pressed = true)
        node.onPointerEvent(PointerEvent(listOf(downA, downB)), PointerEventPass.Initial, bounds)
        assertTrue(downA.isConsumed && downB.isConsumed)
        assertTrue(zoomState.isPinching)
        assertEquals(500L, zoomState.focalItemKey)

        val spreadA = pointerChange(id = 1L, position = Offset(100f, 175f), pressed = true)
        val spreadB = pointerChange(id = 2L, position = Offset(300f, 175f), pressed = true)
        node.onPointerEvent(PointerEvent(listOf(spreadA, spreadB)), PointerEventPass.Initial, bounds)
        assertTrue(zoomState.columnCount < 3)
        assertEquals(listOf(zoomState.columnCount), tierChanges)
        assertEquals(500L, parchmentState.anchor?.itemId)
        assertEquals(5, parchmentState.pendingTarget?.index)
        assertEquals(-100, parchmentState.pendingTarget?.scrollOffset)

        val liftA = pointerChange(id = 1L, position = Offset(100f, 175f), pressed = true)
        val liftB = pointerChange(id = 2L, position = Offset(300f, 175f), pressed = false)
        node.onPointerEvent(PointerEvent(listOf(liftA, liftB)), PointerEventPass.Initial, bounds)
        assertFalse(zoomState.isPinching)
        assertEquals(1f, zoomState.visualScale, 0.0001f)
    }

    @Test
    public fun viewabilityTrackerEmitsLifecycleCancelsEarlyExitAndFlushesOnDispose() {
        assertThrowsIllegalArgument { ParchmentViewabilityConfig(minVisibleFraction = 0f) }
        assertThrowsIllegalArgument { ParchmentViewabilityConfig(minVisibleFraction = 1.1f) }
        assertThrowsIllegalArgument { ParchmentViewabilityConfig(impressionDwellMillis = -1L) }
        assertEquals(ParchmentViewabilityConfig.Default, ParchmentViewabilityConfig(0.5f, 500L))

        val events = ArrayList<ParchmentViewabilityEvent>()
        val tracker = ParchmentViewabilityTracker(ParchmentViewabilityConfig(0.5f, 500L))

        val frame0 =
            verticalLayoutInfo(
                viewportHeight = 400,
                items =
                    listOf(
                        ParchmentItemInfo(0, 1000L, IntOffset(0, 0), IntSize(300, 200)),
                        ParchmentItemInfo(1, 1001L, IntOffset(0, 320), IntSize(300, 200)),
                    ),
            )
        assertEquals(500L, tracker.evaluateLayoutInfo(frame0, 1_000L) { events.add(it) })
        assertEquals(setOf(1000L), tracker.visibleKeys)
        assertEquals(ParchmentViewabilityEventType.ENTERED, events.single().type)

        val frame1 =
            verticalLayoutInfo(
                viewportHeight = 400,
                items =
                    listOf(
                        ParchmentItemInfo(0, 1000L, IntOffset(0, 0), IntSize(300, 200)),
                        ParchmentItemInfo(1, 1001L, IntOffset(0, 260), IntSize(300, 200)),
                    ),
            )
        assertEquals(300L, tracker.evaluateLayoutInfo(frame1, 1_200L) { events.add(it) })
        assertEquals(setOf(1000L, 1001L), tracker.visibleKeys)

        val frame2 =
            verticalLayoutInfo(
                viewportHeight = 400,
                items =
                    listOf(
                        ParchmentItemInfo(0, 1000L, IntOffset(0, 0), IntSize(300, 200)),
                        ParchmentItemInfo(1, 1001L, IntOffset(0, 360), IntSize(300, 200)),
                    ),
            )
        assertEquals(100L, tracker.evaluateLayoutInfo(frame2, 1_400L) { events.add(it) })
        assertEquals(0, tracker.committedImpressionCount)
        assertEquals(ParchmentViewabilityEventType.EXITED, events.last().type)
        assertEquals(1001L, events.last().key)
        assertEquals(200L, events.last().dwellMillis)

        assertEquals(NO_DEADLINE, tracker.evaluateDwell(1_500L) { events.add(it) })
        assertEquals(1, tracker.committedImpressionCount)
        assertEquals(ParchmentViewabilityEventType.IMPRESSION_COMMITTED, events.last().type)
        assertEquals(1000L, events.last().key)

        tracker.flushExits(2_000L) { events.add(it) }
        assertTrue(tracker.visibleKeys.isEmpty())
        assertEquals(ParchmentViewabilityEventType.EXITED, events.last().type)
        assertEquals(1_000L, events.last().dwellMillis)
    }

    @Test
    public fun playbackFocusHandlesCenterHysteresisDwellVelocityUpcomingAndClear() {
        val focus = ParchmentPlaybackFocusState(ParchmentPlaybackFocusConfig.Default)
        val playableAll = ParchmentPlaybackEligibility { _, _ -> true }
        val centered =
            verticalLayoutInfo(
                viewportHeight = 1_000,
                items =
                    listOf(
                        ParchmentItemInfo(0, 10L, IntOffset(0, 0), IntSize(300, 300)),
                        ParchmentItemInfo(1, 20L, IntOffset(0, 350), IntSize(300, 300)),
                        ParchmentItemInfo(2, 30L, IntOffset(0, 700), IntSize(300, 300)),
                    ),
            )
        assertEquals(150L, focus.evaluate(centered, 0f, 1, 100L, playableAll))
        assertNull(focus.activePlaybackKey)
        assertEquals(30L, focus.upcomingPlaybackKey)

        assertEquals(NO_DEADLINE, focus.evaluate(centered, 0f, 1, 250L, playableAll))
        assertEquals(20L, focus.activePlaybackKey)
        assertTrue(focus.isActive(20L))

        val slightShift =
            verticalLayoutInfo(
                viewportHeight = 1_000,
                items =
                    listOf(
                        ParchmentItemInfo(1, 20L, IntOffset(0, 210), IntSize(300, 300)),
                        ParchmentItemInfo(2, 30L, IntOffset(0, 410), IntSize(300, 300)),
                    ),
            )
        assertEquals(NO_DEADLINE, focus.evaluate(slightShift, 100f, 1, 300L, playableAll))
        assertEquals(20L, focus.activePlaybackKey)

        val decisiveShift =
            verticalLayoutInfo(
                viewportHeight = 1_000,
                items =
                    listOf(
                        ParchmentItemInfo(1, 20L, IntOffset(0, 100), IntSize(300, 300)),
                        ParchmentItemInfo(2, 30L, IntOffset(0, 350), IntSize(300, 300)),
                        ParchmentItemInfo(3, 40L, IntOffset(0, 700), IntSize(300, 300)),
                    ),
            )
        assertEquals(150L, focus.evaluate(decisiveShift, 200f, 1, 400L, playableAll))
        assertEquals(NO_DEADLINE, focus.evaluate(decisiveShift, 0f, 1, 550L, playableAll))
        assertEquals(30L, focus.activePlaybackKey)
        assertEquals(40L, focus.upcomingPlaybackKey)

        assertEquals(NO_DEADLINE, focus.evaluate(decisiveShift, -100f, -1, 600L, playableAll))
        assertEquals(20L, focus.upcomingPlaybackKey)

        assertEquals(NO_DEADLINE, focus.evaluate(decisiveShift, 2_500f, 1, 650L, playableAll))
        assertTrue(focus.isScrollingTooFast)
        assertNull(focus.activePlaybackKey)

        focus.clearFocus()
        assertFalse(focus.isScrollingTooFast)
        assertNull(focus.activePlaybackKey)
        assertNull(focus.upcomingPlaybackKey)
    }

    @Test
    public fun playbackFocusSupportsUpperThirdTargetConfigValidationAndFiltering() {
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(minVisibleFraction = 0f) }
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(targetFocusFraction = 1.5f) }
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(maxScrollVelocityPxPerSec = 0f) }
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(dwellMillis = -1L) }
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(hysteresisFraction = -0.1f) }
        assertEquals(ParchmentPlaybackFocusConfig.Default, ParchmentPlaybackFocusConfig())
        assertNotEquals(ParchmentPlaybackFocusConfig.Default, ParchmentPlaybackFocusConfig(targetFocusFraction = 0.33f))

        val upperThird =
            ParchmentPlaybackFocusState(
                ParchmentPlaybackFocusConfig(targetFocusFraction = 0.33f, dwellMillis = 0L),
            )
        val filteredFrame =
            verticalLayoutInfo(
                viewportHeight = 900,
                items =
                    listOf(
                        ParchmentItemInfo(0, 1L, IntOffset(0, 0), IntSize(300, 200)),
                        ParchmentItemInfo(1, 2L, IntOffset(0, 200), IntSize(300, 200)),
                        ParchmentItemInfo(2, 3L, IntOffset(0, 400), IntSize(300, 200)),
                        ParchmentItemInfo(3, 4L, IntOffset(0, 600), IntSize(300, 200)),
                    ),
            )
        val playableFilter = ParchmentPlaybackEligibility { index, _ -> index == 1 || index == 3 }
        val next = upperThird.evaluate(filteredFrame, 0f, scrollDirection = 1, nowMillis = 0L, playableFilter)
        assertEquals(NO_DEADLINE, next)
        assertEquals(2L, upperThird.activePlaybackKey)
        assertEquals(1, upperThird.activePlaybackIndex)
        assertEquals(4L, upperThird.upcomingPlaybackKey)
        assertEquals(3, upperThird.upcomingPlaybackIndex)
    }
}

private fun verticalLayoutInfo(
    viewportHeight: Int,
    items: List<ParchmentItemInfo>,
): ParchmentLayoutInfo =
    ParchmentLayoutInfo(
        visibleItemsInfo = items,
        viewportStartOffset = 0L,
        viewportEndOffset = viewportHeight.toLong(),
        totalItemsCount = items.size,
        viewportSize = IntSize(300, viewportHeight),
        axisConfig = ParchmentAxisConfig(Orientation.Vertical),
    )

private fun pointerChange(
    id: Long,
    position: Offset,
    pressed: Boolean,
): PointerInputChange =
    PointerInputChange(
        id = PointerId(id),
        uptimeMillis = 100L,
        position = position,
        pressed = pressed,
        pressure = if (pressed) 1f else 0f,
        previousUptimeMillis = 84L,
        previousPosition = position,
        previousPressed = pressed,
        isInitiallyConsumed = false,
    )

private fun assertThrowsIllegalArgument(block: () -> Unit) {
    try {
        block()
        fail("Expected IllegalArgumentException")
    } catch (expected: IllegalArgumentException) {
        assertTrue(expected.message.orEmpty().isNotEmpty())
    }
}
