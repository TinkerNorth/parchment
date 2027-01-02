// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.Looper
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RulerScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.NO_DEADLINE
import mobi.parchment.compose.lazy.internal.core.PrependAnchorOptions
import mobi.parchment.compose.lazy.internal.interactions.PinchZoomNode
import mobi.parchment.compose.lazy.internal.interactions.buildPinchZoomAccessibilityActions
import mobi.parchment.compose.lazy.internal.interactions.findPinchFocalAnchor
import mobi.parchment.compose.lazy.internal.interactions.lockFocalAnchor
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.widget.adapterview.ItemAspectRatios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativePinchPrependPlaybackTest {
    private val alwaysAllowSaverScope = SaverScope { true }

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

        val saved = with(ParchmentPinchZoomState.Saver) { alwaysAllowSaverScope.save(state) }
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
    public fun listExtentSurfaceSplicePrependAndTrimPreserves100kTreeExtents() {
        val initialCount = 100_000
        val surface =
            ListExtentSurface(
                itemCount = initialCount,
                spacingPx = 4,
                provider = null,
                vertical = true,
                defaultExtentPx = 100,
            )
        assertTrue(surface.observeMeasured(0, 180))
        assertTrue(surface.observeMeasured(500, 260))
        assertTrue(surface.observeMeasured(50_000, 320))
        assertTrue(surface.observeMeasured(initialCount - 1, 220))

        assertTrue(surface.canSpliceInsertAt(0, 25))
        surface.spliceInsertAt(0, 25, 0)
        assertEquals(initialCount + 25, surface.itemCount)
        assertEquals(100, surface.extentOf(0))
        assertEquals(180, surface.extentOf(25))
        assertEquals(260, surface.extentOf(525))
        assertEquals(320, surface.extentOf(50_025))
        assertEquals(220, surface.extentOf(initialCount + 24))
        assertEquals(25L * 104L, surface.startOf(25))
        assertEquals(25L * 104L + 184L, surface.startOf(26))

        val beforeTrimCount = surface.itemCount
        assertTrue(surface.canSpliceInsertAt(0, 20, 20))
        surface.spliceInsertAt(0, 20, 20)
        assertEquals(beforeTrimCount, surface.itemCount)
        assertEquals(100, surface.extentOf(0))
        assertEquals(180, surface.extentOf(45))
        assertEquals(260, surface.extentOf(545))
        assertEquals(320, surface.extentOf(50_045))
        assertEquals(100, surface.extentOf(beforeTrimCount - 1))
    }

    @Test
    public fun listExtentSurfaceSplicePrependAndTrimShiftsPrefixDeltas() {
        val prefixProvider =
            object : ParchmentItemExtentProvider {
                override fun getItemExtent(
                    position: Int,
                    vertical: Boolean,
                ): Int = 80

                override fun getItemExtentPrefix(
                    count: Int,
                    vertical: Boolean,
                ): Long = count.toLong() * 80L
            }
        val surface = ListExtentSurface(itemCount = 50, spacingPx = 0, provider = prefixProvider, vertical = true)
        assertTrue(surface.observeMeasured(5, 140))
        assertTrue(surface.observeMeasured(45, 200))

        assertTrue(surface.canSpliceInsertAt(0, 10))
        surface.spliceInsertAt(0, 10, 0)
        assertEquals(60, surface.itemCount)
        assertEquals(140, surface.extentOf(15))
        assertEquals(200, surface.extentOf(55))
        assertEquals(80, surface.extentOf(5))

        assertTrue(surface.canSpliceInsertAt(0, 10, 10))
        surface.spliceInsertAt(0, 10, 10)
        assertEquals(60, surface.itemCount)
        assertEquals(140, surface.extentOf(25))
        assertEquals(80, surface.extentOf(55))
    }

    @Test
    public fun listControllerMaintainAnchorSlidingWindowAndUpwardHealHaveZeroDrift() {
        val heightsByKey = variableHeightsByKey()
        val events = ArrayList<ParchmentPrependEvent>()
        val state = ParchmentState()
        val ids = mutableStateOf((100L until 200L).toList())
        val harness =
            ListControllerHarness(
                state = state,
                idsState = ids,
                heightsByKey = heightsByKey,
                policy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                onPrepend = { events.add(it) },
            )
        try {
            harness.measure(300, 600)
            val surfaceBefore = harness.controller.currentExtentSurface
            assertNotNull(surfaceBefore)

            ids.value = (80L until 200L).toList()
            harness.measure(300, 600)
            assertSame(surfaceBefore, harness.controller.currentExtentSurface)
            val firstAfter = state.layoutInfo.visibleItemsInfo.first()
            assertEquals(100L, firstAfter.key)
            assertEquals(20, firstAfter.index)
            assertEquals(0, firstAfter.offset.y)
            assertEquals(listOf(ParchmentPrependEvent(20, 0, 100L)), events)
            assertEquals(120, surfaceBefore!!.extentOf(20))
            assertEquals(160, surfaceBefore.extentOf(21))

            // Scroll up 50px into unmeasured tall prepended row 19 (key=99, height=240): 0.0px drift on key=100!
            assertEquals(-50f, state.scrollEngine.consume(-50f), 0.01f)
            harness.measure(300, 600)
            val item100 = state.layoutInfo.visibleItemsInfo.first { it.key == 100L }
            val item99 = state.layoutInfo.visibleItemsInfo.first { it.key == 99L }
            assertEquals(50, item100.offset.y)
            assertEquals(240, item99.size.height)
            assertEquals(item100.offset.y, item99.offset.y + item99.size.height)

            // Constant-count sliding window (still 120 items): prepend 20, trim 20.
            events.clear()
            ids.value = (60L until 180L).toList()
            harness.measure(300, 600)
            assertSame(surfaceBefore, harness.controller.currentExtentSurface)
            val item100AfterSlide = state.layoutInfo.visibleItemsInfo.first { it.key == 100L }
            assertEquals(40, item100AfterSlide.index)
            assertEquals(50, item100AfterSlide.offset.y)
            assertEquals(1, events.size)
            assertEquals(20, events[0].prependedCount)
        } finally {
            harness.dispose()
        }
    }

    @Test
    public fun listControllerPinStartIfAtStartRevealsAtTopAndAnchorsWhenScrolled() {
        val heightsByKey = variableHeightsByKey()
        val pinEvents = ArrayList<ParchmentPrependEvent>()
        val pinState = ParchmentState()
        val pinIds = mutableStateOf((100L until 200L).toList())
        val pinHarness =
            ListControllerHarness(
                state = pinState,
                idsState = pinIds,
                heightsByKey = heightsByKey,
                policy = ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START,
                onPrepend = { pinEvents.add(it) },
            )
        try {
            pinHarness.measure(300, 600)
            pinIds.value = (90L until 200L).toList()
            pinHarness.measure(300, 600)
            assertEquals(0L, pinState.scrollOffsetPixels)
            assertEquals(
                90L,
                pinState.layoutInfo.visibleItemsInfo
                    .first()
                    .key,
            )
            assertTrue(pinEvents.isEmpty())

            assertEquals(500f, pinState.scrollEngine.consume(500f), 0.01f)
            pinHarness.measure(300, 600)
            val anchorBefore = pinState.layoutInfo.visibleItemsInfo.first()
            pinIds.value = (80L until 200L).toList()
            pinHarness.measure(300, 600)
            val anchorAfter = pinState.layoutInfo.visibleItemsInfo.first { it.key == anchorBefore.key }
            assertEquals(anchorBefore.index + 10, anchorAfter.index)
            assertEquals(anchorBefore.offset.y, anchorAfter.offset.y)
            assertEquals(listOf(ParchmentPrependEvent(10, 0, anchorBefore.key)), pinEvents)
        } finally {
            pinHarness.dispose()
        }
    }

    @Test
    public fun listControllerNonePolicyLeavesScrollOffsetUntouched() {
        val uniformHeights = HashMap<Long, Int>().apply { for (id in 0L..300L) put(id, 96) }
        val noneEvents = ArrayList<ParchmentPrependEvent>()
        val noneState = ParchmentState()
        val noneIds = mutableStateOf((100L until 200L).toList())
        val noneHarness =
            ListControllerHarness(
                state = noneState,
                idsState = noneIds,
                heightsByKey = uniformHeights,
                policy = ParchmentPrependAnchorPolicy.NONE,
                onPrepend = { noneEvents.add(it) },
            )
        try {
            noneHarness.measure(300, 600)
            assertEquals(300f, noneState.scrollEngine.consume(300f), 0.01f)
            noneHarness.measure(300, 600)
            val offsetBefore = noneState.scrollOffsetPixels
            noneIds.value = (80L until 200L).toList()
            noneHarness.measure(300, 600)
            assertEquals(offsetBefore, noneState.scrollOffsetPixels)
            assertEquals(
                83L,
                noneState.layoutInfo.visibleItemsInfo
                    .first()
                    .key,
            )
            assertTrue(noneEvents.isEmpty())
        } finally {
            noneHarness.dispose()
        }
    }

    @Test
    public fun gridControllerHandlesPrependBandSpliceAndConstantCountSlidingWindow() {
        val events = ArrayList<ParchmentPrependEvent>()
        val state = ParchmentState()
        val ids = mutableStateOf((100L until 190L).toList())
        val harness = GridControllerHarness(state, ids) { events.add(it) }
        try {
            harness.measure(ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR)
            val bandsBefore = harness.controller.currentBandExtents
            assertNotNull(bandsBefore)
            assertEquals(
                100L,
                state.layoutInfo.visibleItemsInfo
                    .first()
                    .key,
            )

            ids.value = (88L until 190L).toList()
            harness.measure(ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR)
            assertSame(bandsBefore, harness.controller.currentBandExtents)
            val item100 = state.layoutInfo.visibleItemsInfo.first { it.key == 100L }
            assertEquals(12, item100.index)
            assertEquals(0, item100.offset.y)
            assertEquals(listOf(ParchmentPrependEvent(12, 0, 100L)), events)

            events.clear()
            ids.value = (76L until 178L).toList()
            harness.measure(ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR)
            assertSame(bandsBefore, harness.controller.currentBandExtents)
            val item100AfterSlide = state.layoutInfo.visibleItemsInfo.first { it.key == 100L }
            assertEquals(24, item100AfterSlide.index)
            assertEquals(0, item100AfterSlide.offset.y)
            assertEquals(listOf(ParchmentPrependEvent(12, 0, 100L)), events)
        } finally {
            harness.dispose()
        }
    }

    @Test
    public fun spatialGridControllerHandlesPrependPoliciesAndSlidingWindow() {
        val events = ArrayList<ParchmentPrependEvent>()
        val state = ParchmentState()
        val ids = mutableStateOf((100L until 160L).toList())
        val harness = SpatialControllerHarness(state, ids) { events.add(it) }
        try {
            harness.measure(ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START)
            assertEquals(
                100L,
                state.layoutInfo.visibleItemsInfo
                    .first()
                    .key,
            )
            ids.value = (90L until 160L).toList()
            harness.measure(ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START)
            assertEquals(0L, state.scrollOffsetPixels)
            assertEquals(
                90L,
                state.layoutInfo.visibleItemsInfo
                    .first()
                    .key,
            )
            assertTrue(events.isEmpty())

            ids.value = (80L until 150L).toList()
            harness.measure(ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR)
            val tile90 = state.layoutInfo.visibleItemsInfo.first { it.key == 90L }
            assertEquals(10, tile90.index)
            assertEquals(0, tile90.offset.y)
            assertEquals(listOf(ParchmentPrependEvent(10, 0, 90L)), events)

            events.clear()
            val offsetBeforeNone = state.scrollOffsetPixels
            ids.value = (70L until 150L).toList()
            harness.measure(ParchmentPrependAnchorPolicy.NONE)
            assertEquals(offsetBeforeNone, state.scrollOffsetPixels)
            assertTrue(events.isEmpty())
        } finally {
            harness.dispose()
        }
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

private fun variableHeightsByKey(): Map<Long, Int> {
    val map = HashMap<Long, Int>()
    for (id in 0L..300L) {
        map[id] =
            if (id < 100L) {
                240
            } else if (id % 2L == 0L) {
                120
            } else {
                160
            }
    }
    return map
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

internal class ListControllerHarness(
    private val state: ParchmentState,
    private val idsState: MutableState<List<Long>>,
    private val heightsByKey: Map<Long, Int>,
    private val policy: ParchmentPrependAnchorPolicy,
    private val extentProvider: ParchmentItemExtentProvider? = null,
    private val onPrepend: (ParchmentPrependEvent) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val stickyTracker = StickyPinTracker()
    private val providerState = mutableStateOf(buildProvider(idsState.value))
    val controller: ListLayoutController =
        ListLayoutController(state, providerState, stickyTracker, scope, graphicsContext = null)

    init {
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
    }

    fun measure(
        width: Int,
        height: Int,
    ) {
        val ids = idsState.value
        providerState.value = buildProvider(ids)
        val flags =
            ListLayoutFlags(
                reverseLayout = false,
                circular = false,
                prependOptions = PrependAnchorOptions(policy, onPrepend),
            )
        val config =
            ListLayoutConfig(
                orientation = Orientation.Vertical,
                spacingPx = 0,
                extentProvider = extentProvider,
                followTailPx = 48,
                contentPadding = PaddingValues(),
                flags = flags,
            )
        controller.sync(config, clip = false, inspection = true, disableAnimations = true)
        val measureScope = createFakeLazyLayoutMeasureScope { index -> heightsByKey[ids[index]] ?: 96 }
        val result = with(controller) { measureScope.measure(Constraints.fixed(width, height)) }
        result.placeChildren()
        shadowOf(Looper.getMainLooper()).idle()
    }

    fun dispose() {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }

    private fun buildProvider(ids: List<Long>): ListItemProvider =
        ListItemProvider.collect(stickyTracker) {
            items(ids, key = { it }) { _ -> }
        }
}

internal class GridControllerHarness(
    private val state: ParchmentState,
    private val idsState: MutableState<List<Long>>,
    private val onPrepend: (ParchmentPrependEvent) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val providerState = mutableStateOf(buildProvider(idsState.value))
    val controller: GridLayoutController =
        GridLayoutController(state, providerState, scope, graphicsContext = null)

    init {
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
    }

    fun measure(policy: ParchmentPrependAnchorPolicy) {
        val ids = idsState.value
        providerState.value = buildProvider(ids)
        controller.sync(
            GridLayoutConfig(3, 0, 0, 0, null, PaddingValues()),
            GridLayoutFlags(
                reverseLayout = false,
                clipToPadding = false,
                isInspection = true,
                animationsDisabled = true,
                prependOptions = PrependAnchorOptions(policy, onPrepend),
            ),
        )
        val measureScope =
            createFakeLazyLayoutMeasureScope { index ->
                if ((ids[index] / 3L) % 2L == 0L) 110 else 150
            }
        val result = with(controller) { measureScope.measure(Constraints.fixed(300, 600)) }
        result.placeChildren()
        shadowOf(Looper.getMainLooper()).idle()
    }

    fun dispose() {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }

    private fun buildProvider(ids: List<Long>): PatternItemProvider =
        PatternItemProvider.collect {
            items(ids, key = { it }) { _ -> }
        }
}

private class SpatialControllerHarness(
    private val state: ParchmentState,
    private val idsState: MutableState<List<Long>>,
    private val onPrepend: (ParchmentPrependEvent) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val ratios = ItemAspectRatios { pos -> if (pos % 2 == 0) 1.0f else 0.75f }
    private val providerState = mutableStateOf(buildProvider(idsState.value))
    val controller: SpatialGridController =
        SpatialGridController(state, providerState, scope, graphicsContext = null)

    init {
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
    }

    fun measure(policy: ParchmentPrependAnchorPolicy) {
        providerState.value = buildProvider(idsState.value)
        controller.sync(
            SpatialGridConfig(true, ratios, fixedLanes = 2, 0, 0, 0),
            SpatialGridFlags(
                contentPadding = PaddingValues(),
                reverseLayout = false,
                clipToPadding = false,
                isInspection = true,
                animationsDisabled = true,
                prependOptions = PrependAnchorOptions(policy, onPrepend),
            ),
        )
        val measureScope = createFakeLazyLayoutMeasureScope { 150 }
        val result = with(controller) { measureScope.measure(Constraints.fixed(300, 600)) }
        result.placeChildren()
        shadowOf(Looper.getMainLooper()).idle()
    }

    fun dispose() {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }

    private fun buildProvider(ids: List<Long>): PatternItemProvider =
        PatternItemProvider.collect {
            items(ids, key = { it }) { _ -> }
        }
}

private class FakeRemeasurement : Remeasurement {
    override fun forceRemeasure() = Unit
}

private class FakeTestPlacementScope : Placeable.PlacementScope() {
    override val parentWidth: Int = 300
    override val parentLayoutDirection: LayoutDirection = LayoutDirection.Ltr
}

private class FakeTestMeasureScope : MeasureScope {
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
                FakeTestPlacementScope().placementBlock()
            }
        }
}

private fun createFakeLazyLayoutMeasureScope(heightForIndex: (Int) -> Int): LazyLayoutMeasureScope {
    val delegate = FakeTestMeasureScope()
    return Proxy.newProxyInstance(
        LazyLayoutMeasureScope::class.java.classLoader,
        arrayOf(LazyLayoutMeasureScope::class.java),
    ) { _, method, args ->
        val safeArgs = args ?: emptyArray()
        if (method.name == "compose" && safeArgs.size == 1 && safeArgs[0] is Int) {
            listOf(FixedHeightMeasurable(heightForIndex(safeArgs[0] as Int)))
        } else {
            val target = delegate.javaClass.getMethod(method.name, *method.parameterTypes)
            target.invoke(delegate, *safeArgs)
        }
    } as LazyLayoutMeasureScope
}

private class FixedHeightMeasurable(
    private val preferredHeight: Int,
) : Measurable {
    override val parentData: Any? = null

    override fun measure(constraints: Constraints): Placeable {
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
        val height =
            if (constraints.hasFixedHeight) {
                constraints.maxHeight
            } else {
                preferredHeight.coerceIn(constraints.minHeight, constraints.maxHeight)
            }
        return FixedTestPlaceable(width, height)
    }

    override fun minIntrinsicWidth(height: Int): Int = 0

    override fun maxIntrinsicWidth(height: Int): Int = 0

    override fun minIntrinsicHeight(width: Int): Int = preferredHeight

    override fun maxIntrinsicHeight(width: Int): Int = preferredHeight
}

private class FixedTestPlaceable(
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
