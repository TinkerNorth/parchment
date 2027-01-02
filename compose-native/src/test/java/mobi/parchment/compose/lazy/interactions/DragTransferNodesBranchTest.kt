// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import mobi.parchment.compose.lazy.ParchmentCrossCollectionDragState
import mobi.parchment.compose.lazy.ParchmentDragHost
import mobi.parchment.compose.lazy.ParchmentDragPayload
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.interactions.DragHostOriginElement
import mobi.parchment.compose.lazy.internal.interactions.ParchmentDragSourceElement
import mobi.parchment.compose.lazy.internal.interactions.ParchmentDropTargetElement
import mobi.parchment.compose.lazy.itemKey
import mobi.parchment.compose.lazy.parchmentDragSource
import mobi.parchment.compose.lazy.parchmentDropTarget
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class DragTransferNodesBranchTest {
    @After
    public fun drainMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun assertReflexiveEquals(value: Any) {
        val alias: Any = value
        assertTrue(value == alias)
        assertEquals(value.hashCode(), alias.hashCode())
    }

    private fun MountedGestureHost.sendTouch(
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

    private fun MountedGestureHost.sendTwoFingerDown(
        downTime: Long,
        eventTime: Long,
        first: Offset,
        second: Offset,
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
                    x = first.x
                    y = first.y
                    pressure = 1f
                    size = 1f
                },
                MotionEvent.PointerCoords().apply {
                    x = second.x
                    y = second.y
                    pressure = 1f
                    size = 1f
                },
            )
        val action = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val event = MotionEvent.obtain(downTime, eventTime, action, 2, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            view.dispatchTouchEvent(event)
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            event.recycle()
        }
    }

    private fun makeDropTargetState(): ParchmentState =
        ParchmentState().apply {
            applyMeasureResult(
                ParchmentLayoutInfo(
                    visibleItemsInfo =
                        listOf(
                            ParchmentItemInfo(0, 100L, IntOffset(0, 0), IntSize(200, 50)),
                            ParchmentItemInfo(1, 101L, IntOffset(0, 50), IntSize(200, 50)),
                        ),
                    viewportStartOffset = 0L,
                    viewportEndOffset = 100L,
                    totalItemsCount = 2,
                    viewportSize = IntSize(200, 100),
                    orientation = Orientation.Vertical,
                ),
                firstIndex = 0,
                firstOffset = 0,
                nextAnchor = null,
            )
        }

    @Test
    public fun dragElementsCoverEqualityHashCodeAndInspectableProperties() {
        val dragA = ParchmentCrossCollectionDragState()
        val dragB = ParchmentCrossCollectionDragState()
        val stateA = ParchmentState()
        val stateB = ParchmentState()
        val cbA: (ParchmentDragPayload, Int) -> Unit = { _, _ -> }
        val cbB: (ParchmentDragPayload, Int) -> Unit = { _, _ -> }

        val hostEl = DragHostOriginElement(dragA)
        assertReflexiveEquals(hostEl)
        assertFalse(hostEl.equals("x"))
        assertNotEquals(hostEl, DragHostOriginElement(dragB))
        val hostNode = hostEl.create()
        DragHostOriginElement(dragB).update(hostNode)
        assertEquals(dragB, hostNode.dragState)
        with(hostEl) { InspectorInfo().inspectableProperties() }

        val srcEl = ParchmentDragSourceElement(dragA, "colA", 10L, 0, true)
        assertReflexiveEquals(srcEl)
        assertFalse(srcEl.equals("x"))
        assertNotEquals(srcEl, ParchmentDragSourceElement(dragB, "colA", 10L, 0, true))
        assertNotEquals(srcEl, ParchmentDragSourceElement(dragA, "colB", 10L, 0, true))
        assertNotEquals(srcEl, ParchmentDragSourceElement(dragA, "colA", 11L, 0, true))
        assertNotEquals(srcEl, ParchmentDragSourceElement(dragA, "colA", 10L, 1, true))
        assertNotEquals(srcEl, ParchmentDragSourceElement(dragA, "colA", 10L, 0, false))
        with(srcEl) { InspectorInfo().inspectableProperties() }

        val dstEl = ParchmentDropTargetElement(dragA, "colA", stateA, cbA)
        assertReflexiveEquals(dstEl)
        assertFalse(dstEl.equals("x"))
        assertNotEquals(dstEl, ParchmentDropTargetElement(dragB, "colA", stateA, cbA))
        assertNotEquals(dstEl, ParchmentDropTargetElement(dragA, "colB", stateA, cbA))
        assertNotEquals(dstEl, ParchmentDropTargetElement(dragA, "colA", stateB, cbA))
        assertNotEquals(dstEl, ParchmentDropTargetElement(dragA, "colA", stateA, cbB))
        with(dstEl) { InspectorInfo().inspectableProperties() }
    }

    @Test
    public fun longPressDragTransfersAcrossDropTargetAndCancelsIdleGestures() {
        val dragState = ParchmentCrossCollectionDragState()
        val targetState = makeDropTargetState()
        val committed = ArrayList<Pair<ParchmentDragPayload, Int>>()
        mountDragPair(dragState, targetState, committed) { host, _ ->
            // 1. Complete long-press -> drag into drop target -> release commits transfer.
            val t0 = SystemClock.uptimeMillis()
            host.sendTouch(t0, t0, MotionEvent.ACTION_DOWN, Offset(50f, 40f))
            host.sendTouch(t0, t0 + 10L, MotionEvent.ACTION_MOVE, Offset(51f, 41f))
            awaitHostCondition(host, "Long-press must activate drag transfer") { dragState.isDragging }
            assertEquals(42L, dragState.activePayload?.itemKey)
            host.sendTouch(t0, t0 + 100L, MotionEvent.ACTION_MOVE, Offset(50f, 160f))
            host.stepFrames(1)
            assertEquals("dest", dragState.hoveredCollectionId)
            host.sendTouch(t0, t0 + 120L, MotionEvent.ACTION_UP, Offset(50f, 160f))
            host.stepFrames(1)
            assertFalse(dragState.isDragging)
            assertEquals(1, committed.size)
            assertEquals(42L, committed[0].first.itemKey)

            // 2. Idle pointer cancelled by moving past touch slop before long-press fires.
            val t1 = SystemClock.uptimeMillis()
            host.sendTouch(t1, t1, MotionEvent.ACTION_DOWN, Offset(50f, 40f))
            host.sendTouch(t1, t1 + 10L, MotionEvent.ACTION_MOVE, Offset(50f, 95f))
            host.stepFrames(6)
            assertFalse(dragState.isDragging)
            host.sendTouch(t1, t1 + 120L, MotionEvent.ACTION_UP, Offset(50f, 95f))

            // 3. Idle pointer cancelled by early UP and by second finger down (multi-touch).
            val t2 = SystemClock.uptimeMillis()
            host.sendTouch(t2, t2, MotionEvent.ACTION_DOWN, Offset(50f, 40f))
            host.sendTouch(t2, t2 + 10L, MotionEvent.ACTION_UP, Offset(50f, 40f))
            host.stepFrames(6)
            assertFalse(dragState.isDragging)

            val t3 = SystemClock.uptimeMillis()
            host.sendTouch(t3, t3, MotionEvent.ACTION_DOWN, Offset(50f, 40f))
            host.sendTwoFingerDown(t3, t3 + 10L, Offset(50f, 40f), Offset(80f, 40f))
            host.stepFrames(6)
            assertFalse(dragState.isDragging)
            host.sendTouch(t3, t3 + 120L, MotionEvent.ACTION_CANCEL, Offset(50f, 40f))
        }
    }

    @Test
    public fun activeDragHandlesCancelUpdateTargetDisabledExternalAndDetach() {
        val dragState = ParchmentCrossCollectionDragState()
        val targetState = makeDropTargetState()
        mountDragPair(dragState, targetState, ArrayList()) { host, controls ->
            // Active drag cancelled by ACTION_CANCEL and by updateTarget key change.
            val t4 = SystemClock.uptimeMillis()
            host.sendTouch(t4, t4, MotionEvent.ACTION_DOWN, Offset(50f, 40f))
            awaitHostCondition(host, "Long-press must activate before cancel") { dragState.isDragging }
            host.sendTouch(t4, t4 + 100L, MotionEvent.ACTION_CANCEL, Offset(50f, 40f))
            host.stepFrames(1)
            assertFalse(dragState.isDragging)

            val t5 = SystemClock.uptimeMillis()
            host.sendTouch(t5, t5, MotionEvent.ACTION_DOWN, Offset(50f, 40f))
            awaitHostCondition(host, "Long-press must activate before updateTarget") { dragState.isDragging }
            controls.sourceKey = 99L
            host.stepFrames(2)
            assertFalse(dragState.isDragging)
            host.sendTouch(t5, t5 + 120L, MotionEvent.ACTION_UP, Offset(50f, 40f))

            controls.sourceIndex = 4
            host.stepFrames(1)
            controls.sourceCol = "source2"
            controls.targetCol = "dest2"
            host.stepFrames(2)

            // Drop outside drop zone clears state.
            val t6 = SystemClock.uptimeMillis()
            host.sendTouch(t6, t6, MotionEvent.ACTION_DOWN, Offset(50f, 40f))
            awaitHostCondition(host, "Long-press must activate before drop outside") { dragState.isDragging }
            host.sendTouch(t6, t6 + 100L, MotionEvent.ACTION_MOVE, Offset(50f, 20f))
            host.sendTouch(t6, t6 + 120L, MotionEvent.ACTION_UP, Offset(50f, 20f))
            host.stepFrames(1)
            assertNull(dragState.activePayload)

            // Disabled source & externally active drag are ignored; unmount triggers onDetach.
            controls.sourceEnabled = false
            host.stepFrames(2)
            val t7 = SystemClock.uptimeMillis()
            host.sendTouch(t7, t7, MotionEvent.ACTION_DOWN, Offset(50f, 40f))
            host.stepFrames(6)
            assertFalse(dragState.isDragging)
            host.sendTouch(t7, t7 + 120L, MotionEvent.ACTION_UP, Offset(50f, 40f))

            controls.sourceEnabled = true
            host.stepFrames(2)
            dragState.beginTransfer("external", 777L, 0)
            val t8 = SystemClock.uptimeMillis()
            host.sendTouch(t8, t8, MotionEvent.ACTION_DOWN, Offset(50f, 40f))
            host.stepFrames(6)
            assertEquals(777L, dragState.activePayload?.itemKey)
            host.sendTouch(t8, t8 + 120L, MotionEvent.ACTION_UP, Offset(50f, 40f))
            dragState.cancelTransfer()

            controls.mountSource = false
            controls.mountTarget = false
            host.stepFrames(2)
            dragState.updatePointerPosition(Offset(50f, 150f))
            assertNull(dragState.hoveredCollectionId)
        }
    }

    private class DragPairControls {
        var sourceEnabled by mutableStateOf(true)
        var sourceKey by mutableLongStateOf(42L)
        var sourceCol by mutableStateOf("source")
        var sourceIndex by mutableIntStateOf(3)
        var targetCol by mutableStateOf("dest")
        var mountSource by mutableStateOf(true)
        var mountTarget by mutableStateOf(true)
    }

    private fun mountDragPair(
        dragState: ParchmentCrossCollectionDragState,
        targetState: ParchmentState,
        committed: MutableList<Pair<ParchmentDragPayload, Int>>,
        block: (MountedGestureHost, DragPairControls) -> Unit,
    ) {
        val controls = DragPairControls()
        withMountedGestureHost(
            width = 200,
            height = 200,
            content = {
                val widthDp = with(LocalDensity.current) { 200.toDp() }
                val halfHeightDp = with(LocalDensity.current) { 100.toDp() }
                val baseConfig = LocalViewConfiguration.current
                CompositionLocalProvider(LocalViewConfiguration provides ShortLongPressConfig(baseConfig, 40L)) {
                    val overlay: @androidx.compose.runtime.Composable (ParchmentDragPayload) -> Unit = {
                        Box(Modifier.size(widthDp, halfHeightDp))
                    }
                    ParchmentDragHost(dragState, Modifier.fillMaxSize(), overlay) {
                        Column(Modifier.fillMaxSize()) {
                            if (controls.mountSource) {
                                Box(
                                    Modifier.size(widthDp, halfHeightDp).parchmentDragSource(
                                        dragState,
                                        controls.sourceCol,
                                        controls.sourceKey,
                                        controls.sourceIndex,
                                        controls.sourceEnabled,
                                    ),
                                )
                            }
                            if (controls.mountTarget) {
                                Box(
                                    Modifier.size(widthDp, halfHeightDp).parchmentDropTarget(
                                        dragState,
                                        controls.targetCol,
                                        targetState,
                                    ) { payload, targetIndex -> committed.add(payload to targetIndex) },
                                )
                            }
                        }
                    }
                }
            },
        ) { host -> block(host, controls) }
    }
}
