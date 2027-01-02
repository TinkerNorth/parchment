// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import android.content.Context
import android.view.View
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import mobi.parchment.compose.lazy.DRAG_LIFT_ELEVATION_DP
import mobi.parchment.compose.lazy.DRAG_LIFT_SCALE
import mobi.parchment.compose.lazy.ParchmentCrossCollectionDragState
import mobi.parchment.compose.lazy.ParchmentDragPayload
import mobi.parchment.compose.lazy.ParchmentHapticDetentConfig
import mobi.parchment.compose.lazy.ParchmentHapticDetentController
import mobi.parchment.compose.lazy.ParchmentHapticDetentType
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.ParchmentItemGestureCallbacks
import mobi.parchment.compose.lazy.ParchmentItemGestureConfig
import mobi.parchment.compose.lazy.ParchmentItemGestureNode
import mobi.parchment.compose.lazy.ParchmentItemGestureState
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentZIndexProvider
import mobi.parchment.compose.lazy.animateTapToFocus
import mobi.parchment.compose.lazy.applyItemGestureLayerTransform
import mobi.parchment.compose.lazy.chainZIndexParentData
import mobi.parchment.compose.lazy.computeBoundaryVelocityPxPerSec
import mobi.parchment.compose.lazy.computeTapToFocusDelta
import mobi.parchment.compose.lazy.extractItemAnimationSpec
import mobi.parchment.compose.lazy.extractZIndexProvider
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.ParchmentSemantics
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.focus.KeyboardNav
import mobi.parchment.compose.lazy.internal.interactions.LassoSession
import mobi.parchment.compose.lazy.internal.interactions.computeQuadraticEdgeAutoScrollSpeed
import mobi.parchment.compose.lazy.internal.layout.SnapDeltaOptions
import mobi.parchment.compose.lazy.internal.layout.computeSnapDelta
import mobi.parchment.compose.lazy.itemKey
import mobi.parchment.compose.lazy.resolveHapticBoundaryIndex
import mobi.parchment.compose.lazy.resolveLassoItemAt
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeHapticsLassoDragKeyboardTest {
    @Test
    public fun offscreenMultiItemSnapResolvesViaResolverInLogKAndClampsToMaxCellsPerFling() {
        val info = createOffscreenSnapInfo(startIndex = 10, totalItems = 1_000, scrollOffset = 1_000L)
        val resolver = CountingScrollTargetResolver(totalItems = 1_000, itemExtentPx = 100, viewportExtent = 300)
        val options = SnapDeltaOptions(targetResolver = resolver, currentScrollOffset = 1_000L)

        val forwardClamped = computeSnapDelta(info, SnapAlignment.START, 1_200.0, maxCellsPerFling = 5, options)
        assertEquals(500.0, forwardClamped, 0.001)
        assertTrue("Expected O(log K) resolver probes, got ${resolver.probeCount}", resolver.probeCount <= 6)

        resolver.probeCount = 0
        val backwardClamped = computeSnapDelta(info, SnapAlignment.START, -1_200.0, maxCellsPerFling = 5, options)
        assertEquals(-500.0, backwardClamped, 0.001)
        assertTrue("Expected O(log K) resolver probes, got ${resolver.probeCount}", resolver.probeCount <= 6)

        resolver.probeCount = 0
        val unbounded = computeSnapDelta(info, SnapAlignment.START, 2_470.0, maxCellsPerFling = 0, options)
        assertEquals(2_500.0, unbounded, 0.001)
        assertTrue("Expected O(log 1000) <= 16 probes, got ${resolver.probeCount}", resolver.probeCount <= 16)

        val fallback = computeSnapDelta(info, SnapAlignment.START, 1_200.0, maxCellsPerFling = 5)
        assertEquals(200.0, fallback, 0.001)
    }

    @Test
    public fun offscreenSnapWrapsCircularlyAcrossSeam() {
        val forwardDelta =
            resolveCircularOffscreenDelta(
                anchorIndex = 9,
                currentScroll = 10_900L,
                projectedDelta = 270.0,
                maxCellsPerFling = 3,
            )
        assertEquals(300.0, forwardDelta, 0.001)

        val backwardDelta =
            resolveCircularOffscreenDelta(
                anchorIndex = 1,
                currentScroll = 10_100L,
                projectedDelta = -270.0,
                maxCellsPerFling = 3,
            )
        assertEquals(-300.0, backwardDelta, 0.001)
    }

    @Test
    public fun tapToFocusComputesExactDeltaAcrossAlignmentsAndAnimatesUnderReducedMotion() {
        val state = ParchmentState()
        val resolver = CountingScrollTargetResolver(totalItems = 20, itemExtentPx = 100, viewportExtent = 300)
        state.attach(owner = this, resolver = resolver)
        state.scrollEngine.onRemeasurementAvailable(NoOpRemeasurement)
        state.scrollEngine.updateBounds(1_700L)
        state.scrollEngine.jumpTo(300L)
        val info = createOffscreenSnapInfo(startIndex = 3, totalItems = 20, scrollOffset = 300L)
        state.applyMeasureResult(info, firstIndex = 3, firstOffset = 0, nextAnchor = null)

        assertEquals(100.0, computeTapToFocusDelta(state, itemIndex = 5, alignment = SnapAlignment.CENTER)!!, 0.001)
        assertEquals(200.0, computeTapToFocusDelta(state, itemIndex = 5, alignment = SnapAlignment.START)!!, 0.001)
        assertEquals(-200.0, computeTapToFocusDelta(state, itemIndex = 3, alignment = SnapAlignment.END)!!, 0.001)
        assertEquals(600.0, computeTapToFocusDelta(state, itemIndex = 10, alignment = SnapAlignment.CENTER)!!, 0.001)

        val zeroMotion =
            object : MotionDurationScale {
                override val scaleFactor: Float = 0f
            }
        runBlocking {
            withContext(zeroMotion) {
                animateTapToFocus(state, itemIndex = 5, alignment = SnapAlignment.CENTER, densityDpi = 160f)
            }
        }
        assertEquals(400L, state.scrollOffsetPixels)
    }

    @Test
    public fun hapticDetentConfigValidatesAndSupportsValueEquality() {
        val custom =
            ParchmentHapticDetentConfig(
                enabled = true,
                minIntervalMillis = 30L,
                maxVelocityPxPerSec = 2_000f,
                snapTickEnabled = true,
                scrubTickEnabled = false,
                gestureDetentsEnabled = true,
            )
        assertTrue(custom.enabled)
        assertEquals(30L, custom.minIntervalMillis)
        assertEquals(2_000f, custom.maxVelocityPxPerSec, 0.001f)
        assertTrue(custom.snapTickEnabled)
        assertFalse(custom.scrubTickEnabled)
        assertTrue(custom.gestureDetentsEnabled)
        assertEquals(custom, ParchmentHapticDetentConfig(true, 30L, 2_000f, true, false, true))

        try {
            ParchmentHapticDetentConfig(minIntervalMillis = -1L)
            fail("Expected negative minIntervalMillis to fail")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
        try {
            ParchmentHapticDetentConfig(maxVelocityPxPerSec = Float.NaN)
            fail("Expected NaN maxVelocityPxPerSec to fail")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    public fun hapticDetentControllerEnforcesVelocityGatingCooldownAndReset() {
        val config =
            ParchmentHapticDetentConfig(
                minIntervalMillis = 30L,
                maxVelocityPxPerSec = 2_000f,
                scrubTickEnabled = false,
            )
        val view = RecordingHapticView(RuntimeEnvironment.getApplication())
        val controller = ParchmentHapticDetentController(config)

        assertTrue(controller.trigger(view, ParchmentHapticDetentType.SNAP_TICK, velocityPxPerSec = 1_500f))
        assertFalse(controller.trigger(view, ParchmentHapticDetentType.SNAP_TICK, velocityPxPerSec = 1_500f))

        ShadowSystemClock.advanceBy(35L, TimeUnit.MILLISECONDS)
        assertTrue(controller.trigger(view, ParchmentHapticDetentType.SNAP_TICK, velocityPxPerSec = 1_800f))

        ShadowSystemClock.advanceBy(40L, TimeUnit.MILLISECONDS)
        assertFalse(controller.trigger(view, ParchmentHapticDetentType.SNAP_TICK, velocityPxPerSec = 2_500f))
        assertFalse(controller.trigger(view, ParchmentHapticDetentType.SCRUB_TICK, velocityPxPerSec = 100f))

        assertTrue(controller.trigger(view, ParchmentHapticDetentType.DRAG_START, velocityPxPerSec = 9_000f))
        assertFalse(controller.trigger(view, ParchmentHapticDetentType.CONFIRM))
        controller.reset()
        assertTrue(controller.trigger(view, ParchmentHapticDetentType.CONFIRM))
        assertEquals(4, view.feedbackConstants.size)

        val disabled = ParchmentHapticDetentController(ParchmentHapticDetentConfig.Disabled)
        assertFalse(disabled.trigger(view, ParchmentHapticDetentType.DRAG_START))

        assertEquals(1_000f, computeBoundaryVelocityPxPerSec(deltaOffsetPx = 16L, deltaNanos = 16_000_000L), 1f)
        val info = createOffscreenSnapInfo(startIndex = 0, totalItems = 3, scrollOffset = 0L)
        assertEquals(1, resolveHapticBoundaryIndex(ParchmentState(), info))
    }

    @Test
    public fun quadraticProximityAutoScrollRampsSmoothlyClampsFrameDeltaAndClearsDeletedDragKey() {
        assertEquals(0f, computeQuadraticEdgeAutoScrollSpeed(150f, 300, 60f, 1_000f), 0.001f)
        assertEquals(-250f, computeQuadraticEdgeAutoScrollSpeed(30f, 300, 60f, 1_000f), 0.01f)
        assertEquals(-1_000f, computeQuadraticEdgeAutoScrollSpeed(0f, 300, 60f, 1_000f), 0.01f)
        assertEquals(-1_000f, computeQuadraticEdgeAutoScrollSpeed(-20f, 300, 60f, 1_000f), 0.01f)
        assertEquals(250f, computeQuadraticEdgeAutoScrollSpeed(270f, 300, 60f, 1_000f), 0.01f)
        assertEquals(1_000f, computeQuadraticEdgeAutoScrollSpeed(300f, 300, 60f, 1_000f), 0.01f)

        val state = ParchmentState()
        state.scrollEngine.onRemeasurementAvailable(NoOpRemeasurement)
        state.scrollEngine.updateBounds(2_000L)
        val info = createThreeItemVerticalInfo()
        state.applyMeasureResult(info, 0, 0, null)

        val gestureState = ParchmentItemGestureState(state)
        gestureState.activeMaxAutoScrollSpeedPxPerSec = 1_000f
        gestureState.beginDrag(key = 300L, autoScrollZonePx = 60f)
        gestureState.advanceDrag2D(key = 300L, deltaX = 0f, deltaY = 20f, autoScrollZonePx = 60f, onMove = null)

        assertEquals(4f, gestureState.stepDragAutoScroll(deltaNanos = 16_000_000L), 0.05f)
        assertEquals(4L, state.scrollOffsetPixels)
        assertEquals(24f, gestureState.dragOffsetY, 0.05f)

        assertEquals(8f, gestureState.stepDragAutoScroll(deltaNanos = 500_000_000L), 0.05f)
        assertEquals(12L, state.scrollOffsetPixels)

        val withoutDragged =
            ParchmentLayoutInfo(
                visibleItemsInfo = info.visibleItemsInfo.filter { it.key != 300L },
                viewportStartOffset = 12L,
                viewportEndOffset = 312L,
                totalItemsCount = 19,
                viewportSize = IntSize(200, 300),
                orientation = Orientation.Vertical,
            )
        state.applyMeasureResult(withoutDragged, 0, 12, null)
        assertEquals(0f, gestureState.stepDragAutoScroll(16_000_000L), 0.001f)
        assertNull(gestureState.activeDragKey)
        assertEquals(0f, gestureState.dragOffsetY, 0.001f)
    }

    @Test
    public fun replacingOrClearingTheHapticControllerInvalidatesGestureStateReaders() {
        val gestures = ParchmentItemGestureState(ParchmentState())
        val first = ParchmentHapticDetentController()
        val second = ParchmentHapticDetentController()
        val observer = SnapshotStateObserver { it() }
        var invalidations = 0
        val onChange: (ParchmentItemGestureState) -> Unit = { invalidations++ }
        observer.start()
        try {
            fun observeAndSet(next: ParchmentHapticDetentController?) {
                val previous = gestures.hapticController
                observer.observeReads(gestures, onChange) { assertSame(previous, gestures.hapticController) }
                Snapshot.withMutableSnapshot { gestures.hapticController = next }
                assertSame(next, gestures.hapticController)
            }

            observeAndSet(first)
            assertEquals(1, invalidations)
            observeAndSet(first)
            assertEquals(1, invalidations)
            observeAndSet(second)
            assertEquals(2, invalidations)
            observeAndSet(null)
            assertEquals(3, invalidations)
        } finally {
            observer.stop()
        }
    }

    @Test
    public fun rtlSwipeDirectionConcurrentSwipeRejectionLiveIndexAndHapticsWork() {
        val state = ParchmentState()
        state.applyMeasureResult(createThreeItemVerticalInfo(), 0, 0, null)

        val view = RecordingHapticView(RuntimeEnvironment.getApplication())
        val gestures = ParchmentItemGestureState(state)
        gestures.hapticController = ParchmentHapticDetentController(ParchmentHapticDetentConfig(minIntervalMillis = 0L))
        gestures.hapticHostView = view
        gestures.activeSwipeThresholdPx = 72f

        var startHit = -1 to -1L
        var endHit = -1 to -1L
        val callbacks =
            ParchmentItemGestureCallbacks(
                onSwipeStart = { idx, key -> startHit = idx to key },
                onSwipeEnd = { idx, key -> endHit = idx to key },
            )

        val rtl = LayoutDirection.Rtl
        gestures.updateSwipe(200L, deltaPx = -40f, allowStart = true, allowEnd = false, layoutDirection = rtl)
        assertEquals(0f, gestures.swipeOffsetPx, 0.001f)
        gestures.updateSwipe(200L, deltaPx = 90f, allowStart = true, allowEnd = false, layoutDirection = rtl)
        assertEquals(90f, gestures.swipeOffsetPx, 0.001f)

        // Concurrent second-finger swipe is rejected while key 200L owns activeSwipeKey.
        gestures.updateSwipe(300L, deltaPx = 100f, allowStart = true, allowEnd = true, layoutDirection = rtl)
        assertEquals(200L, gestures.activeSwipeKey)

        // Live row insertion shifts key 200L from index 1 -> index 4 before swipe commits.
        val shiftedInfo =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(4, 200L, IntOffset(0, 100), IntSize(200, 100)),
                        ParchmentItemInfo(5, 300L, IntOffset(0, 200), IntSize(200, 100)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 300L,
                totalItemsCount = 6,
                viewportSize = IntSize(200, 300),
                orientation = Orientation.Vertical,
            )
        state.applyMeasureResult(shiftedInfo, 4, 0, null)
        gestures.finishSwipe(200L, index = 1, thresholdPx = 72f, callbacks = callbacks, layoutDirection = rtl)
        assertEquals(4 to 200L, startHit)
        assertTrue("Expected SWIPE_THRESHOLD + CONFIRM haptics", view.feedbackConstants.size >= 2)

        gestures.updateSwipe(300L, deltaPx = -85f, allowStart = false, allowEnd = true, layoutDirection = rtl)
        gestures.finishSwipe(300L, index = 2, thresholdPx = 72f, callbacks = callbacks, layoutDirection = rtl)
        assertEquals(5 to 300L, endHit)
    }

    @Test
    public fun dragLiftElevatesZOrderScaleShadowAndFlattensUnderReducedMotion() {
        val state = ParchmentState()
        state.applyMeasureResult(createThreeItemVerticalInfo(), 0, 0, null)
        val gestures = ParchmentItemGestureState(state)
        gestures.beginDrag(200L)

        val density = Density(2f)
        val layerScope = GraphicsLayerScope()
        layerScope.applyItemGestureLayerTransform(200L, gestures)
        assertEquals(DRAG_LIFT_SCALE, layerScope.scaleX, 0.001f)
        assertEquals(DRAG_LIFT_SCALE, layerScope.scaleY, 0.001f)
        assertEquals(with(layerScope) { DRAG_LIFT_ELEVATION_DP.dp.toPx() }, layerScope.shadowElevation, 0.01f)

        val reducedGestures = ParchmentItemGestureState(state, reducedMotion = true)
        reducedGestures.beginDrag(200L)
        val reducedLayer = GraphicsLayerScope()
        reducedLayer.applyItemGestureLayerTransform(200L, reducedGestures)
        assertEquals(1f, reducedLayer.scaleX, 0.001f)
        assertEquals(1f, reducedLayer.scaleY, 0.001f)
        assertEquals(0f, reducedLayer.shadowElevation, 0.001f)

        val animSpec = ParchmentItemAnimationSpec(fadeInSpec = tween(100), placementSpec = null, fadeOutSpec = null)
        val existingParentData = chainZIndexParentData(animSpec, ParchmentZIndexProvider { 5f })
        val node =
            ParchmentItemGestureNode(
                itemKey = 200L,
                itemIndex = 1,
                gestureState = gestures,
                config = ParchmentItemGestureConfig(dragEnabled = true),
                callbacks = ParchmentItemGestureCallbacks.None,
            )
        val chained = with(density) { with(node) { modifyParentData(existingParentData) } }
        assertEquals(animSpec, extractItemAnimationSpec(chained))
        assertEquals(105f, extractZIndexProvider(chained)!!.resolveZIndex(), 0.001f)
        gestures.endDrag(200L)
        assertEquals(5f, extractZIndexProvider(chained)!!.resolveZIndex(), 0.001f)
    }

    @Test
    public fun dragRangeSelectLassoSupportsForwardReverseShrinkRollbackAnd2DHitTesting() {
        val keys = listOf(10L, 11L, 12L, 13L, 14L, 15L)
        val selection = ParchmentSelectionState(initialSelectedKeys = longArrayOf(11L, 14L))
        val selectSession = LassoSession(2, 12L, !selection.isSelected(12L), selection.keySet)
        assertTrue(selectSession.targetSelected)

        assertTrue(selectSession.apply(selection, keys, index = 2))
        assertTrue(selectSession.apply(selection, keys, index = 5))
        assertEquals(setOf(11L, 12L, 13L, 14L, 15L), selection.selectedKeys.toSet())

        // Shrink back to index 3 rolls back 15L while preserving pre-lasso 14L.
        assertTrue(selectSession.apply(selection, keys, index = 3))
        assertEquals(setOf(11L, 12L, 13L, 14L), selection.selectedKeys.toSet())

        // Reverse drag past anchor to index 0 rolls back 13L and selects 10L..12L.
        assertTrue(selectSession.apply(selection, keys, index = 0))
        assertEquals(setOf(10L, 11L, 12L, 14L), selection.selectedKeys.toSet())

        // Deselect lasso restores pre-lasso items when shrunk back.
        val deselectState = ParchmentSelectionState(initialSelectedKeys = longArrayOf(11L, 12L, 13L, 14L))
        val deselectSession =
            LassoSession(2, 12L, !deselectState.isSelected(12L), deselectState.keySet)
        assertFalse(deselectSession.targetSelected)
        assertTrue(deselectSession.apply(deselectState, keys, index = 4))
        assertEquals(setOf(11L), deselectState.selectedKeys.toSet())
        assertTrue(deselectSession.apply(deselectState, keys, index = 2))
        assertEquals(setOf(11L, 13L, 14L), deselectState.selectedKeys.toSet())

        val masonryInfo =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(0, 10L, IntOffset(0, 0), IntSize(140, 180)),
                        ParchmentItemInfo(1, 11L, IntOffset(160, 0), IntSize(140, 90)),
                        ParchmentItemInfo(2, 12L, IntOffset(160, 110), IntSize(140, 140)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 300L,
                totalItemsCount = 3,
                viewportSize = IntSize(300, 300),
                orientation = Orientation.Vertical,
            )
        assertEquals(2, resolveLassoItemAt(masonryInfo, pointerX = 200f, pointerY = 150f)?.index)
        assertEquals(2, resolveLassoItemAt(masonryInfo, pointerX = 155f, pointerY = 140f)?.index)
    }

    @Test
    public fun crossCollectionDragStateHitTestsDropZonesCommitsAndCancelsCleanly() {
        val stateA = createTwoItemZoneState(firstKey = 10L, secondKey = 20L)
        val stateB = createTwoItemZoneState(firstKey = 30L, secondKey = 40L)
        val emptyStateC = ParchmentState()

        val dragState = ParchmentCrossCollectionDragState()
        var transferredPayload: ParchmentDragPayload? = null
        var transferredTargetIndex = -1
        var transferredZone = ""

        dragState.registerDropZone("A", Rect(0f, 0f, 300f, 400f), stateA) { payload, idx ->
            transferredZone = "A"
            transferredPayload = payload
            transferredTargetIndex = idx
        }
        dragState.registerDropZone("B", Rect(320f, 0f, 620f, 400f), stateB) { payload, idx ->
            transferredZone = "B"
            transferredPayload = payload
            transferredTargetIndex = idx
        }
        dragState.registerDropZone("C", Rect(640f, 0f, 940f, 400f), emptyStateC) { payload, idx ->
            transferredZone = "C"
            transferredPayload = payload
            transferredTargetIndex = idx
        }

        assertFalse(dragState.isDragging)
        dragState.beginTransfer(sourceCollectionId = "A", itemKey = 10L, sourceIndex = 0)
        assertTrue(dragState.isDragging)

        dragState.updatePointerPosition(Offset(400f, 150f))
        assertEquals(Offset(400f, 150f), dragState.dragPositionInRoot)
        assertEquals("B", dragState.hoveredCollectionId)
        assertEquals(1, dragState.hoveredTargetIndex)

        dragState.updatePointerPosition(Offset(310f, 150f))
        assertNull(dragState.hoveredCollectionId)
        assertEquals(-1, dragState.hoveredTargetIndex)

        dragState.updatePointerPosition(Offset(700f, 100f))
        assertEquals("C", dragState.hoveredCollectionId)
        assertEquals(0, dragState.hoveredTargetIndex)
        assertTrue(dragState.commitActiveDropZone())
        assertEquals("C", transferredZone)
        assertEquals(ParchmentDragPayload("A", 10L, 0), transferredPayload)
        assertEquals(0, transferredTargetIndex)
        assertFalse(dragState.isDragging)

        dragState.unregisterDropZone("B")
        dragState.beginTransfer("A", 20L, 1)
        dragState.updatePointerPosition(Offset(400f, 150f))
        assertNull(dragState.hoveredCollectionId)
        dragState.cancelTransfer()
        assertFalse(dragState.isDragging)
        assertNull(dragState.activePayload)
    }

    @Test
    public fun keyboardNavigationHandlesVerticalHorizontalReversedRtlAndEmptyBounds() {
        val vertical = createNavigableSurface(Orientation.Vertical, reverseLayout = false, itemCount = 25)
        assertFalse(KeyboardNav.handleNavigationKey(vertical, Key.PageDown, KeyEventType.KeyUp))
        assertFalse(KeyboardNav.handleNavigationKey(vertical, Key.Spacebar, KeyEventType.KeyDown))

        assertTrue(KeyboardNav.handleNavigationKey(vertical, Key.PageDown, KeyEventType.KeyDown))
        assertEquals(400L, vertical.scrollOffset)
        assertTrue(KeyboardNav.handleNavigationKey(vertical, Key.PageUp, KeyEventType.KeyDown))
        assertEquals(0L, vertical.scrollOffset)
        assertTrue(KeyboardNav.handleNavigationKey(vertical, Key.MoveEnd, KeyEventType.KeyDown))
        assertEquals(24, vertical.lastJumpedIndex)
        assertTrue(KeyboardNav.handleNavigationKey(vertical, Key.MoveHome, KeyEventType.KeyDown))
        assertEquals(0, vertical.lastJumpedIndex)

        val reversed = createNavigableSurface(Orientation.Vertical, reverseLayout = true, itemCount = 20)
        reversed.scrollHostState.scrollEngine.jumpTo(500L)
        assertTrue(KeyboardNav.handleNavigationKey(reversed, Key.PageDown, KeyEventType.KeyDown))
        assertEquals(100L, reversed.scrollOffset)
        assertTrue(KeyboardNav.handleNavigationKey(reversed, Key.PageUp, KeyEventType.KeyDown))
        assertEquals(500L, reversed.scrollOffset)

        val horizontal = createNavigableSurface(Orientation.Horizontal, reverseLayout = false, itemCount = 20)
        horizontal.scrollHostState.scrollEngine.jumpTo(500L)
        assertTrue(KeyboardNav.handleNavigationKey(horizontal, Key.PageDown, KeyEventType.KeyDown))
        assertEquals(900L, horizontal.scrollOffset)
        assertTrue(KeyboardNav.handleNavigationKey(horizontal, Key.PageDown, KeyEventType.KeyDown))
        assertEquals(1_300L, horizontal.scrollOffset)
        assertTrue(KeyboardNav.handleNavigationKey(horizontal, Key.PageUp, KeyEventType.KeyDown))
        assertEquals(900L, horizontal.scrollOffset)

        val horizontalReversed = createNavigableSurface(Orientation.Horizontal, reverseLayout = true, itemCount = 20)
        horizontalReversed.scrollHostState.scrollEngine.jumpTo(900L)
        assertTrue(KeyboardNav.handleNavigationKey(horizontalReversed, Key.PageDown, KeyEventType.KeyDown))
        assertEquals(500L, horizontalReversed.scrollOffset)
        assertTrue(KeyboardNav.handleNavigationKey(horizontalReversed, Key.PageUp, KeyEventType.KeyDown))
        assertEquals(900L, horizontalReversed.scrollOffset)

        val empty = createNavigableSurface(Orientation.Vertical, reverseLayout = false, itemCount = 0)
        assertFalse(KeyboardNav.handleNavigationKey(empty, Key.PageDown, KeyEventType.KeyDown))
        assertFalse(KeyboardNav.handleNavigationKey(empty, Key.PageUp, KeyEventType.KeyDown))
        assertFalse(KeyboardNav.handleNavigationKey(empty, Key.MoveHome, KeyEventType.KeyDown))
        assertFalse(KeyboardNav.handleNavigationKey(empty, Key.MoveEnd, KeyEventType.KeyDown))

        val nonScrollable = createNavigableSurface(Orientation.Vertical, false, itemCount = 2, maxScroll = 0L)
        assertFalse(KeyboardNav.handleNavigationKey(nonScrollable, Key.PageDown, KeyEventType.KeyDown))
    }

    private fun createOffscreenSnapInfo(
        startIndex: Int,
        totalItems: Int,
        scrollOffset: Long,
    ): ParchmentLayoutInfo =
        ParchmentLayoutInfo(
            visibleItemsInfo =
                listOf(
                    ParchmentItemInfo(startIndex, startIndex.toLong(), IntOffset(0, 0), IntSize(200, 100)),
                    ParchmentItemInfo(startIndex + 1, (startIndex + 1).toLong(), IntOffset(0, 100), IntSize(200, 100)),
                    ParchmentItemInfo(startIndex + 2, (startIndex + 2).toLong(), IntOffset(0, 200), IntSize(200, 100)),
                ),
            viewportStartOffset = scrollOffset,
            viewportEndOffset = scrollOffset + 300L,
            totalItemsCount = totalItems,
            viewportSize = IntSize(200, 300),
            orientation = Orientation.Vertical,
        )

    private fun resolveCircularOffscreenDelta(
        anchorIndex: Int,
        currentScroll: Long,
        projectedDelta: Double,
        maxCellsPerFling: Int,
    ): Double {
        val resolver =
            CircularCountingResolver(
                totalItems = 10,
                itemExtentPx = 100,
                viewportExtent = 300,
                currentScrollOffset = currentScroll,
                period = 1_000L,
            )
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(anchorIndex, anchorIndex.toLong(), IntOffset(0, 0), IntSize(200, 100)),
                    ),
                viewportStartOffset = currentScroll,
                viewportEndOffset = currentScroll + 300L,
                totalItemsCount = 10,
                viewportSize = IntSize(200, 300),
                orientation = Orientation.Vertical,
            )
        return computeSnapDelta(
            info = info,
            alignment = SnapAlignment.START,
            projectedDelta = projectedDelta,
            maxCellsPerFling = maxCellsPerFling,
            options =
                SnapDeltaOptions(isCircular = true, targetResolver = resolver, currentScrollOffset = currentScroll),
        )
    }

    private fun createThreeItemVerticalInfo(): ParchmentLayoutInfo =
        ParchmentLayoutInfo(
            visibleItemsInfo =
                listOf(
                    ParchmentItemInfo(0, 100L, IntOffset(0, 0), IntSize(200, 100)),
                    ParchmentItemInfo(1, 200L, IntOffset(0, 100), IntSize(200, 100)),
                    ParchmentItemInfo(2, 300L, IntOffset(0, 200), IntSize(200, 100)),
                ),
            viewportStartOffset = 0L,
            viewportEndOffset = 300L,
            totalItemsCount = 20,
            viewportSize = IntSize(200, 300),
            orientation = Orientation.Vertical,
        )

    private fun createTwoItemZoneState(
        firstKey: Long,
        secondKey: Long,
    ): ParchmentState {
        val state = ParchmentState()
        state.applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(0, firstKey, IntOffset(0, 0), IntSize(300, 100)),
                        ParchmentItemInfo(1, secondKey, IntOffset(0, 100), IntSize(300, 100)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 400L,
                totalItemsCount = 2,
                viewportSize = IntSize(300, 400),
                orientation = Orientation.Vertical,
            ),
            0,
            0,
            null,
        )
        return state
    }

    private fun createNavigableSurface(
        orientation: Orientation,
        reverseLayout: Boolean,
        itemCount: Int,
        maxScroll: Long = 2_000L,
    ): TestKeyboardSemanticsSurface {
        val state = ParchmentState()
        state.scrollEngine.onRemeasurementAvailable(NoOpRemeasurement)
        state.scrollEngine.updateBounds(maxScroll)
        return TestKeyboardSemanticsSurface(
            scrollHostState = state,
            orientation = orientation,
            reverseLayout = reverseLayout,
            itemCount = itemCount,
            viewportExtent = 400,
        )
    }

    private object NoOpRemeasurement : Remeasurement {
        override fun forceRemeasure() = Unit
    }

    private class RecordingHapticView(
        context: Context,
    ) : View(context) {
        val feedbackConstants: MutableList<Int> = mutableListOf()

        override fun performHapticFeedback(feedbackConstant: Int): Boolean {
            feedbackConstants.add(feedbackConstant)
            return true
        }
    }

    private class CountingScrollTargetResolver(
        private val totalItems: Int,
        private val itemExtentPx: Int,
        override val viewportExtent: Int,
    ) : ScrollTargetResolver {
        var probeCount: Int = 0
        override val itemCount: Int
            get() = totalItems

        override fun scrollOffsetForItem(
            index: Int,
            edgeFromPadding: Int,
        ): Long {
            probeCount++
            val bounded = index.coerceIn(0, (totalItems - 1).coerceAtLeast(0))
            val maxScroll = ((totalItems * itemExtentPx) - viewportExtent).coerceAtLeast(0).toLong()
            return (bounded.toLong() * itemExtentPx.toLong() + edgeFromPadding.toLong()).coerceIn(0L, maxScroll)
        }
    }

    private class CircularCountingResolver(
        private val totalItems: Int,
        private val itemExtentPx: Int,
        override val viewportExtent: Int,
        private val currentScrollOffset: Long,
        private val period: Long,
    ) : ScrollTargetResolver,
        ParchmentSemantics {
        override val scrollHostState: ParchmentState = ParchmentState()
        override val orientation: Orientation = Orientation.Vertical
        override val reverseLayout: Boolean = false
        override val lineCount: Int = totalItems
        override val itemCount: Int = totalItems
        override val breadthUnits: Int = 1
        override val scrollOffset: Long = currentScrollOffset
        override val maxScrollOffset: Long = period * 2_048L
        override val isCircular: Boolean = true
        override val circularPeriod: Long = period

        override fun indexForKey(key: Any): Int = -1

        override fun scrollToIndex(position: Int): Boolean = false

        override fun scrollOffsetForItem(
            index: Int,
            edgeFromPadding: Int,
        ): Long {
            val wrapped = Math.floorMod(index, totalItems)
            val targetInPeriod = wrapped.toLong() * itemExtentPx.toLong() + edgeFromPadding.toLong()
            return CircularVirtualSpace.nearestCircularOffset(
                currentScrollOffset,
                period,
                targetInPeriod,
                maxScrollOffset,
            )
        }
    }

    private class TestKeyboardSemanticsSurface(
        override val scrollHostState: ParchmentState,
        override val orientation: Orientation,
        override val reverseLayout: Boolean,
        override val itemCount: Int,
        override val viewportExtent: Int,
    ) : ParchmentSemantics {
        var lastJumpedIndex: Int = -1
        override val lineCount: Int = itemCount
        override val breadthUnits: Int = 1
        override val scrollOffset: Long
            get() = scrollHostState.scrollOffsetPixels
        override val maxScrollOffset: Long
            get() = scrollHostState.scrollEngine.maximum

        override fun indexForKey(key: Any): Int = -1

        override fun scrollToIndex(position: Int): Boolean {
            if (position !in 0 until itemCount) return false
            lastJumpedIndex = position
            return true
        }
    }
}
