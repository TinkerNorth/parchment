// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.MorphTransitionState
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentDragRangeSelectConfig
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentMorphContainer
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentPinchColumnTiers
import mobi.parchment.compose.lazy.ParchmentPinchZoomState
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.captureMorphAnchor
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.interactions.PinchFocalAnchor
import mobi.parchment.compose.lazy.internal.interactions.PinchZoomElement
import mobi.parchment.compose.lazy.internal.interactions.buildPinchZoomAccessibilityActions
import mobi.parchment.compose.lazy.internal.interactions.findPinchFocalAnchor
import mobi.parchment.compose.lazy.internal.interactions.lockFocalAnchor
import mobi.parchment.compose.lazy.parchmentDragRangeSelect
import mobi.parchment.compose.lazy.parchmentPinchToZoom
import mobi.parchment.compose.lazy.restoreMorphSubpixelOffset
import mobi.parchment.compose.lazy.synthesizeLeadingAnchor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class PinchZoomRangeSelectAndMorphBranchTest {
    @After
    public fun drainMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun assertReflexiveEquals(value: Any) {
        val alias: Any = value
        assertTrue(value == alias)
        assertEquals(value.hashCode(), alias.hashCode())
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull()
        assertTrue("Expected IllegalArgumentException but got $error", error is IllegalArgumentException)
    }

    private fun dispatchPinchEvent(
        host: MountedGestureHost,
        downTime: Long,
        eventTime: Long,
        action: Int,
        points: List<Pair<Int, Offset>>,
    ) {
        val props =
            Array(points.size) { i ->
                MotionEvent.PointerProperties().apply {
                    id = points[i].first
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }
        val coords =
            Array(points.size) { i ->
                MotionEvent.PointerCoords().apply {
                    x = points[i].second.x
                    y = points[i].second.y
                    pressure = 1f
                    size = 1f
                }
            }
        val event =
            MotionEvent.obtain(downTime, eventTime, action, points.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            host.view.dispatchTouchEvent(event)
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            event.recycle()
        }
    }

    private fun stateWithGridItems(
        orientation: Orientation = Orientation.Vertical,
        reverseLayout: Boolean = false,
    ): ParchmentState {
        val state = ParchmentState()
        val resolver =
            object : ScrollTargetResolver {
                override val viewportExtent: Int = 200
                override val itemCount: Int = 10

                override fun indexForKey(key: Any): Int {
                    val idx = (key as? Long)?.minus(1L)?.toInt() ?: return -1
                    return idx.takeIf { it in 0..9 } ?: -1
                }

                override fun scrollOffsetForItem(
                    index: Int,
                    edgeFromPadding: Int,
                ): Long = (index * 50L + edgeFromPadding).coerceIn(0L, 400L)
            }
        state.scrollEngine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() = Unit
            },
        )
        state.scrollEngine.updateBounds(400L)
        state.attach(resolver, resolver)
        state.applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(0, 1L, IntOffset(0, 0), IntSize(100, 100)),
                        ParchmentItemInfo(1, 2L, IntOffset(100, 0), IntSize(100, 100)),
                        ParchmentItemInfo(2, 3L, IntOffset(0, 100), IntSize(100, 100)),
                        ParchmentItemInfo(3, 4L, IntOffset(100, 100), IntSize(100, 100)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 200L,
                totalItemsCount = 10,
                viewportSize = IntSize(200, 200),
                axisConfig = ParchmentAxisConfig(orientation, reverseLayout, 10, 10),
            ),
            0,
            0,
            null,
        )
        return state
    }

    @Test
    public fun pinchZoomNodeCoversMultiTouchSettleSpringFocalLockA11yAndUpdates() {
        val stateA = stateWithGridItems(Orientation.Vertical, reverseLayout = false)
        val stateB = stateWithGridItems(Orientation.Horizontal, reverseLayout = true)
        val zoomA = ParchmentPinchZoomState(ParchmentPinchColumnTiers(2, 3, 4), initialColumns = 3)
        val zoomB = ParchmentPinchZoomState(ParchmentPinchColumnTiers(2, 3, 4), initialColumns = 2)

        // findPinchFocalAnchor & computeLogicalEdge across vertical/horizontal/reverse/RTL/nearest/empty.
        assertNull(findPinchFocalAnchor(ParchmentLayoutInfo.Empty, 50f, 50f))
        val focalV = checkNotNull(findPinchFocalAnchor(stateA.layoutInfo, 150f, 150f, LayoutDirection.Ltr))
        assertEquals(4L, focalV.key)
        val focalNearest = checkNotNull(findPinchFocalAnchor(stateA.layoutInfo, 300f, 300f, LayoutDirection.Ltr))
        assertEquals(4L, focalNearest.key)
        val revVInfo = stateWithGridItems(Orientation.Vertical, true).layoutInfo
        assertNotNull(findPinchFocalAnchor(revVInfo, 50f, 50f))
        val hInfo = stateWithGridItems(Orientation.Horizontal, false).layoutInfo
        assertNotNull(findPinchFocalAnchor(hInfo, 50f, 50f, LayoutDirection.Ltr))
        val focalHRtl = checkNotNull(findPinchFocalAnchor(stateB.layoutInfo, 50f, 50f, LayoutDirection.Rtl))
        assertNotNull(focalHRtl)

        // lockFocalAnchor with resolved key and missing key fallback.
        lockFocalAnchor(stateA, focalV)
        assertEquals(4L, stateA.anchor?.itemId)
        lockFocalAnchor(stateA, PinchFocalAnchor(999L, 2, 0))
        assertEquals(2, stateA.anchor?.position)

        // Accessibility actions zoom in & zoom out.
        val tierEvents = ArrayList<Int>()
        val actions = buildPinchZoomAccessibilityActions(stateA, zoomA, LayoutDirection.Ltr, { tierEvents.add(it) })
        assertEquals(2, actions.size)
        assertTrue(actions[0].action())
        assertTrue(actions[1].action())
        assertEquals(listOf(2, 3), tierEvents)

        // Element equals/hashCode/inspectableProperties.
        val cb1: (Int) -> Unit = {}
        val cb2: (Int) -> Unit = {}
        val el = PinchZoomElement(stateA, zoomA, true, cb1)
        assertReflexiveEquals(el)
        assertFalse(el.equals("x"))
        assertNotEquals(el, PinchZoomElement(stateB, zoomA, true, cb1))
        assertNotEquals(el, PinchZoomElement(stateA, zoomB, true, cb1))
        assertNotEquals(el, PinchZoomElement(stateA, zoomA, false, cb1))
        assertNotEquals(el, PinchZoomElement(stateA, zoomA, true, cb2))
        with(el) { InspectorInfo().inspectableProperties() }
    }

    @Test
    public fun mountedPinchZoomNodeCoversMultiTouchSettleSpringAndUpdates() {
        val stateA = stateWithGridItems(Orientation.Vertical, reverseLayout = false)
        val stateB = stateWithGridItems(Orientation.Horizontal, reverseLayout = true)
        val zoomA = ParchmentPinchZoomState(ParchmentPinchColumnTiers(2, 3, 4), initialColumns = 3)
        val zoomB = ParchmentPinchZoomState(ParchmentPinchColumnTiers(2, 3, 4), initialColumns = 2)
        val cb1: (Int) -> Unit = {}
        val cb2: (Int) -> Unit = {}

        // Mounted PinchZoomNode: multi-touch spread, 3-finger transition, settle spring, updates, cancel.
        var activeState by mutableStateOf(stateA)
        var activeZoom by mutableStateOf(zoomA)
        var enabled by mutableStateOf(true)
        var activeCb by mutableStateOf<((Int) -> Unit)?>(cb1)

        withMountedGestureHost(
            width = 200,
            height = 200,
            content = {
                Box(Modifier.fillMaxSize().parchmentPinchToZoom(activeState, activeZoom, enabled, activeCb))
            },
        ) { host ->
            val p1Down = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            val p2Down = MotionEvent.ACTION_POINTER_DOWN or (2 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            val t0 = SystemClock.uptimeMillis()
            dispatchPinchEvent(host, t0, t0, MotionEvent.ACTION_DOWN, listOf(0 to Offset(80f, 100f)))
            dispatchPinchEvent(host, t0, t0 + 10L, p1Down, listOf(0 to Offset(80f, 100f), 1 to Offset(120f, 100f)))
            val spread = listOf(0 to Offset(40f, 100f), 1 to Offset(160f, 100f))
            dispatchPinchEvent(host, t0, t0 + 20L, MotionEvent.ACTION_MOVE, spread)
            val threeA = listOf(0 to Offset(40f, 100f), 1 to Offset(160f, 100f), 2 to Offset(100f, 40f))
            val threeB = listOf(0 to Offset(35f, 100f), 1 to Offset(165f, 100f), 2 to Offset(100f, 35f))
            dispatchPinchEvent(host, t0, t0 + 30L, p2Down, threeA)
            dispatchPinchEvent(host, t0, t0 + 40L, MotionEvent.ACTION_MOVE, threeB)
            dispatchPinchEvent(host, t0, t0 + 50L, MotionEvent.ACTION_UP, listOf(0 to Offset(35f, 100f)))
            host.stepFrames(35)
            assertFalse(activeZoom.isPinching)
            assertEquals(1f, activeZoom.visualScale, 0.01f)

            activeCb = cb2
            host.stepFrames(1)
            activeState = stateB
            activeZoom = zoomB
            host.stepFrames(1)
            val t1 = SystemClock.uptimeMillis()
            dispatchPinchEvent(host, t1, t1, MotionEvent.ACTION_DOWN, listOf(0 to Offset(80f, 100f)))
            dispatchPinchEvent(host, t1, t1 + 10L, p1Down, listOf(0 to Offset(80f, 100f), 1 to Offset(120f, 100f)))
            enabled = false
            host.stepFrames(2)
            dispatchPinchEvent(host, t1, t1 + 20L, MotionEvent.ACTION_CANCEL, listOf(0 to Offset(80f, 100f)))
        }
    }

    @Test
    public fun dragRangeSelectAndMorphContainerCoverKeyboardPointerAndAnchorPaths() {
        // ParchmentDragRangeSelectConfig validation & equality.
        assertThrowsIllegalArgument { ParchmentDragRangeSelectConfig(autoScrollZone = (-1).dp) }
        assertThrowsIllegalArgument { ParchmentDragRangeSelectConfig(autoScrollZone = Float.NaN.dp) }
        assertThrowsIllegalArgument { ParchmentDragRangeSelectConfig(maxAutoScrollSpeed = (-1).dp) }
        assertThrowsIllegalArgument { ParchmentDragRangeSelectConfig(maxAutoScrollSpeed = Float.POSITIVE_INFINITY.dp) }
        val cfgA = ParchmentDragRangeSelectConfig.Default
        assertReflexiveEquals(cfgA)
        assertFalse(cfgA.equals("x"))
        assertNotEquals(cfgA, ParchmentDragRangeSelectConfig(enabled = false))
        assertNotEquals(cfgA, ParchmentDragRangeSelectConfig(autoScrollZone = 20.dp))
        assertNotEquals(cfgA, ParchmentDragRangeSelectConfig(maxAutoScrollSpeed = 200.dp))
    }

    @Test
    public fun mountedDragRangeSelectCoversLassoAutoScrollAndKeyboardBranches() {
        val state = stateWithGridItems(Orientation.Vertical)
        val selection = ParchmentSelectionState()
        var orderedKeys by mutableStateOf(listOf(1L, 2L, 3L, 4L))
        var enabled by mutableStateOf(true)
        val changesCount = AtomicInteger(0)
        val requester = FocusRequester()
        val shiftDown = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, 0, KeyEvent.META_SHIFT_ON)

        withMountedGestureHost(
            width = 200,
            height = 200,
            content = {
                val baseVc = LocalViewConfiguration.current
                val cfg = ParchmentDragRangeSelectConfig(enabled = enabled, autoScrollZone = 60.dp)
                CompositionLocalProvider(LocalViewConfiguration provides ShortLongPressConfig(baseVc, 30L)) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .focusRequester(requester)
                            .parchmentDragRangeSelect(state, selection, { orderedKeys }, cfg) {
                                changesCount.incrementAndGet()
                            }.focusable(),
                    )
                }
            },
        ) { host ->
            val t0 = SystemClock.uptimeMillis()
            sendGestureMotion(host.view, t0, t0, MotionEvent.ACTION_DOWN, Offset(50f, 50f))
            sendGestureMotion(host.view, t0, t0 + 10L, MotionEvent.ACTION_MOVE, Offset(50f, 150f))
            host.stepFrames(5)
            assertEquals(0, selection.count)
            sendGestureMotion(host.view, t0, t0 + 40L, MotionEvent.ACTION_UP, Offset(50f, 150f))

            val t1 = SystemClock.uptimeMillis()
            sendGestureMotion(host.view, t1, t1, MotionEvent.ACTION_DOWN, Offset(50f, 50f))
            awaitHostCondition(host, "Lasso must activate") { selection.count == 1 }
            sendGestureMotion(host.view, t1, t1 + 60L, MotionEvent.ACTION_MOVE, Offset(150f, 180f))
            host.stepFrames(4)
            requester.requestFocus()
            host.stepFrames(1)
            dispatchRangeSelectKeys(host, selection, shiftDown) { orderedKeys = emptyList() }
            enabled = false
            host.stepFrames(2)
            assertTrue(changesCount.get() > 0)
        }
    }

    private fun dispatchRangeSelectKeys(
        host: MountedGestureHost,
        selection: ParchmentSelectionState,
        shiftDown: KeyEvent,
        clearKeys: () -> Unit,
    ) {
        host.view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE))
        host.view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, selection.count)
        sendGestureMotion(host.view, 0L, 100L, MotionEvent.ACTION_CANCEL, Offset(150f, 180f))

        host.view.isSoundEffectsEnabled = true
        host.view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, selection.count)
        host.view.dispatchKeyEvent(shiftDown)
        shadowOf(Looper.getMainLooper()).idle()
        host.view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        host.view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        shadowOf(Looper.getMainLooper()).idle()

        clearKeys()
        host.view.dispatchKeyEvent(shiftDown)
        host.view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE))
    }

    @Test
    public fun morphContainerCoversAnchorCaptureSubpixelRestoreAndModeSwitch() {
        // ParchmentMorphContainer pure helpers + mounted mode switches (normal & reduced motion).
        val morphState = stateWithGridItems(Orientation.Horizontal, reverseLayout = true)
        morphState.dispatchRawDelta(0.25f)
        val trans = MorphTransitionState(ParchmentMorphMode.LIST).apply { containerHasFocus = true }
        val snapFocused = captureMorphAnchor(morphState, trans)
        assertNotNull(snapFocused.anchor)
        assertEquals(0.25, snapFocused.subpixelFraction, 0.01)

        // Ordinal fallback when anchor == null and firstVisibleItemIndex > 0.
        val bareState = ParchmentState(initialFirstVisibleItemIndex = 3, initialFirstVisibleItemScrollOffset = 12)
        val bareSnap = captureMorphAnchor(bareState, MorphTransitionState(ParchmentMorphMode.LIST))
        assertEquals(3, bareSnap.ordinal?.index)
        assertEquals(0.0, bareSnap.subpixelFraction, 0.0)
        restoreMorphSubpixelOffset(bareState, 0.0)
        restoreMorphSubpixelOffset(bareState, Double.NaN)
        restoreMorphSubpixelOffset(bareState, 0.4) // host == null no-op
        morphState.scrollEngine.jumpTo(0L)
        restoreMorphSubpixelOffset(morphState, 0.4) // attached host consumes clamped delta
        assertNotNull(synthesizeLeadingAnchor(morphState.layoutInfo, LayoutDirection.Rtl))
        assertNull(synthesizeLeadingAnchor(ParchmentLayoutInfo.Empty, LayoutDirection.Ltr))

        var mode by mutableStateOf(ParchmentMorphMode.LIST)
        withMountedGestureHost(
            width = 200,
            height = 200,
            content = {
                ParchmentMorphContainer(mode = mode, state = morphState, modifier = Modifier.fillMaxSize()) { active ->
                    Box(Modifier.fillMaxSize().animateMorphBounds().focusable())
                    assertEquals(mode, active)
                }
            },
        ) { host ->
            mode = ParchmentMorphMode.GRID
            host.stepFrames(5)
            // Touch & key spy cancel pending morph handoff.
            sendGestureMotion(host.view, 0L, 0L, MotionEvent.ACTION_DOWN, Offset(10f, 10f))
            host.view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
            mode = ParchmentMorphMode.CAROUSEL
            host.stepFrames(25)
        }
    }
}
