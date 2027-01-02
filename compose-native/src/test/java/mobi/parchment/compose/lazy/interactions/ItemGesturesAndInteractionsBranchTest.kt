// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentHapticDetentConfig
import mobi.parchment.compose.lazy.ParchmentHapticDetentController
import mobi.parchment.compose.lazy.ParchmentItemGestureCallbacks
import mobi.parchment.compose.lazy.ParchmentItemGestureConfig
import mobi.parchment.compose.lazy.ParchmentItemGestureElement
import mobi.parchment.compose.lazy.ParchmentItemGestureNode
import mobi.parchment.compose.lazy.ParchmentItemGestureState
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.interactions.GestureInteractions
import mobi.parchment.compose.lazy.itemKey
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentItemGestures
import mobi.parchment.compose.lazy.rememberParchmentItemGestureState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class ItemGesturesAndInteractionsBranchTest {
    @After
    public fun drainMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun assertReflexiveEquals(value: Any) {
        val alias: Any = value
        assertTrue(value == alias)
        assertEquals(value.hashCode(), alias.hashCode())
    }

    private fun makeState(orientation: Orientation = Orientation.Vertical): ParchmentState {
        val state = ParchmentState()
        state.scrollEngine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() = Unit
            },
        )
        state.scrollEngine.updateBounds(800L)
        val items =
            if (orientation == Orientation.Vertical) {
                listOf(
                    ParchmentItemInfo(0, 10L, IntOffset(0, 0), IntSize(200, 100)),
                    ParchmentItemInfo(1, 20L, IntOffset(0, 100), IntSize(200, 100)),
                    ParchmentItemInfo(2, 30L, IntOffset(0, 200), IntSize(200, 100)),
                )
            } else {
                listOf(
                    ParchmentItemInfo(0, 10L, IntOffset(0, 0), IntSize(100, 200)),
                    ParchmentItemInfo(1, 20L, IntOffset(100, 0), IntSize(100, 200)),
                    ParchmentItemInfo(2, 30L, IntOffset(200, 0), IntSize(100, 200)),
                )
            }
        state.applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo = items,
                viewportStartOffset = 0L,
                viewportEndOffset = 300L,
                totalItemsCount = 3,
                viewportSize = IntSize(300, 300),
                orientation = orientation,
            ),
            0,
            0,
            null,
        )
        return state
    }

    private fun keyEvent(
        action: Int,
        keyCode: Int,
        meta: Int = 0,
    ): ComposeKeyEvent = ComposeKeyEvent(KeyEvent(0L, 0L, action, keyCode, 0, meta))

    @Test
    public fun gestureInteractionsCoversKeyboardDragToggleAndDropKeys() {
        val state = makeState(Orientation.Vertical)
        val gestureState = ParchmentItemGestureState(state)
        val hapticCfg = ParchmentHapticDetentConfig(soundFallbackEnabled = true)
        gestureState.hapticController = ParchmentHapticDetentController(hapticCfg)
        val moves = ArrayList<Pair<Int, Int>>()
        val fullConfig = ParchmentItemGestureConfig(true, true, true)
        val callbacks = ParchmentItemGestureCallbacks(onMove = { from, to -> moves.add(from to to) })
        val hostView = View(RuntimeEnvironment.getApplication()).apply { isSoundEffectsEnabled = true }
        val node = ParchmentItemGestureNode(20L, 1, gestureState, fullConfig, callbacks)
        val disabledNode = ParchmentItemGestureNode(20L, 1, gestureState, ParchmentItemGestureConfig.None, callbacks)

        fun send(
            target: ParchmentItemGestureNode,
            ev: ComposeKeyEvent,
            view: View? = hostView,
        ): Boolean = GestureInteractions.handleItemGestureKeyEvent(target, ev, LayoutDirection.Ltr, view)

        assertFalse(send(disabledNode, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_Y)))
        assertFalse(send(node, keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_Y)))
        assertTrue(send(node, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_Y)))
        assertEquals(20L, gestureState.activeDragKey)
        assertTrue(send(node, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(send(node, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertFalse(send(node, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE)))
        assertTrue(send(node, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
        assertNull(gestureState.activeDragKey)

        val dropKeys =
            intArrayOf(
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_ESCAPE,
                KeyEvent.KEYCODE_BUTTON_A,
                KeyEvent.KEYCODE_BUTTON_B,
            )
        for (dropKey in dropKeys) {
            assertTrue(send(node, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_Y)))
            assertTrue(send(node, keyEvent(KeyEvent.ACTION_DOWN, dropKey)))
        }
        assertTrue(send(node, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_Y)))
        assertTrue(send(node, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_Y), null))
        assertNull(gestureState.activeDragKey)
        gestureState.beginDrag(10L)
        assertFalse(send(node, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_Y)))
        gestureState.endDrag(10L)
        assertTrue(moves.isNotEmpty())
    }

    @Test
    public fun gestureInteractionsCoversAltArrowsAndSwipeKeys() {
        val state = makeState(Orientation.Vertical)
        val gestureState = ParchmentItemGestureState(state)
        val moves = ArrayList<Pair<Int, Int>>()
        val startSwipes = ArrayList<Pair<Int, Long>>()
        val endSwipes = ArrayList<Pair<Int, Long>>()
        val fullConfig = ParchmentItemGestureConfig(true, true, true)
        val callbacks =
            ParchmentItemGestureCallbacks(
                onMove = { from, to -> moves.add(from to to) },
                onSwipeStart = { idx, key -> startSwipes.add(idx to key) },
                onSwipeEnd = { idx, key -> endSwipes.add(idx to key) },
            )
        val hostView = View(RuntimeEnvironment.getApplication()).apply { isSoundEffectsEnabled = true }
        val node = ParchmentItemGestureNode(20L, 1, gestureState, fullConfig, callbacks)

        fun sendAlt(
            code: Int,
            dir: LayoutDirection = LayoutDirection.Ltr,
        ): Boolean =
            GestureInteractions.handleItemGestureKeyEvent(
                node,
                keyEvent(KeyEvent.ACTION_DOWN, code, KeyEvent.META_ALT_ON),
                dir,
                hostView,
            )

        assertTrue(sendAlt(KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(sendAlt(KeyEvent.KEYCODE_DPAD_LEFT, LayoutDirection.Ltr))
        assertTrue(sendAlt(KeyEvent.KEYCODE_DPAD_RIGHT, LayoutDirection.Ltr))
        assertTrue(sendAlt(KeyEvent.KEYCODE_DPAD_LEFT, LayoutDirection.Rtl))
        assertTrue(sendAlt(KeyEvent.KEYCODE_DPAD_RIGHT, LayoutDirection.Rtl))
        assertFalse(sendAlt(KeyEvent.KEYCODE_SPACE))
        verifySwipeKeysAndBoundaryReorder(gestureState, node, fullConfig, callbacks, hostView)
        assertTrue(moves.isNotEmpty())
        assertTrue(startSwipes.isNotEmpty())
        assertTrue(endSwipes.isNotEmpty())
    }

    private fun verifySwipeKeysAndBoundaryReorder(
        gestureState: ParchmentItemGestureState,
        node: ParchmentItemGestureNode,
        fullConfig: ParchmentItemGestureConfig,
        callbacks: ParchmentItemGestureCallbacks,
        hostView: View,
    ) {
        fun send(
            target: ParchmentItemGestureNode,
            code: Int,
            meta: Int = 0,
            view: View? = hostView,
        ): Boolean =
            GestureInteractions.handleItemGestureKeyEvent(
                target,
                keyEvent(KeyEvent.ACTION_DOWN, code, meta),
                LayoutDirection.Ltr,
                view,
            )

        assertTrue(send(node, KeyEvent.KEYCODE_DEL))
        assertTrue(send(node, KeyEvent.KEYCODE_FORWARD_DEL))
        assertTrue(send(node, KeyEvent.KEYCODE_BUTTON_X))
        val endCfg = ParchmentItemGestureConfig(swipeStartEnabled = false, swipeEndEnabled = true)
        val endOnlyNode = ParchmentItemGestureNode(20L, 1, gestureState, endCfg, callbacks)
        assertTrue(send(endOnlyNode, KeyEvent.KEYCODE_BUTTON_X, view = null))
        val noCb = ParchmentItemGestureCallbacks.None
        val noCallbackNode = ParchmentItemGestureNode(20L, 1, gestureState, fullConfig, noCb)
        assertFalse(send(noCallbackNode, KeyEvent.KEYCODE_BUTTON_X))
        val edgeNode = ParchmentItemGestureNode(10L, 0, gestureState, fullConfig, callbacks)
        assertFalse(send(edgeNode, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.META_ALT_ON))
    }

    @Test
    public fun itemGestureElementStateAndPointerHandlersCoverSwipeDragAutoScrollAndUpdates() {
        val stateV = makeState(Orientation.Vertical)
        val stateH = makeState(Orientation.Horizontal)
        val gsA = ParchmentItemGestureState(stateV)
        val gsB = ParchmentItemGestureState(stateH)
        val cfgA =
            ParchmentItemGestureConfig(
                dragEnabled = true,
                swipeStartEnabled = true,
                swipeEndEnabled = true,
                swipeThreshold = 30.dp,
                autoScrollZone = 40.dp,
            )
        val cfgB = ParchmentItemGestureConfig(dragEnabled = false, swipeStartEnabled = true, swipeEndEnabled = false)
        val cbA =
            ParchmentItemGestureCallbacks(
                onMove = { _, _ -> },
                onSwipeStart = { _, _ -> },
                onSwipeEnd = { _, _ -> },
            )
        val cbB = ParchmentItemGestureCallbacks()

        // Element equals/hashCode/inspectableProperties/update.
        val el = ParchmentItemGestureElement(10L, 0, gsA, cfgA, cbA)
        assertReflexiveEquals(el)
        assertFalse(el.equals("x"))
        assertNotEquals(el, ParchmentItemGestureElement(11L, 0, gsA, cfgA, cbA))
        assertNotEquals(el, ParchmentItemGestureElement(10L, 1, gsA, cfgA, cbA))
        assertNotEquals(el, ParchmentItemGestureElement(10L, 0, gsB, cfgA, cbA))
        assertNotEquals(el, ParchmentItemGestureElement(10L, 0, gsA, cfgB, cbA))
        assertNotEquals(el, ParchmentItemGestureElement(10L, 0, gsA, cfgA, cbB))
        with(el) { InspectorInfo().inspectableProperties() }
        val rawNode = el.create()
        ParchmentItemGestureElement(10L, 1, gsA, cfgA, cbA).update(rawNode)
        ParchmentItemGestureElement(11L, 1, gsB, cfgB, cbB).update(rawNode)

        // State horizontal drag + missing item + edge auto-scroll + swipe commit/cancel.
        gsB.beginDrag(10L, autoScrollZonePx = 60f, layoutDirection = LayoutDirection.Ltr)
        gsB.beginDrag(20L) // blocked by active drag on 10L
        assertEquals(10L, gsB.activeDragKey)
        gsB.advanceDrag2D(10L, Float.NaN, 0f, 60f, null) // non-finite ignored
        gsB.advanceDrag2D(10L, 250f, 0f, 60f, null)
        gsB.stepDragAutoScroll(16_000_000L)
        gsB.endDrag(999L) // wrong key no-op
        gsB.endDrag(10L)
        assertNull(gsB.activeDragKey)
        // Missing key drag center -> NaN, advanceDrag2D clears drag.
        gsB.beginDrag(999L)
        gsB.advanceDrag2D(999L, 5f, 0f, 40f, null)
        assertNull(gsB.activeDragKey)
        gsB.beginDrag(999L)
        assertEquals(0f, gsB.stepDragAutoScroll(16_000_000L), 0f)
        assertNull(gsB.activeDragKey)
    }

    private class GestureControls(
        initialConfig: ParchmentItemGestureConfig,
    ) {
        var itemKey by mutableLongStateOf(10L)
        var itemIndex by mutableIntStateOf(0)
        var activeConfig by mutableStateOf(initialConfig)
        var layoutDir by mutableStateOf(LayoutDirection.Ltr)
        val swipedStart = ArrayList<Long>()
        val swipedEnd = ArrayList<Long>()
        val reordered = ArrayList<Pair<Int, Int>>()
        val requester = FocusRequester()
        lateinit var gestureState: ParchmentItemGestureState
    }

    private fun mountItemGestureBox(
        stateV: ParchmentState,
        cfg: ParchmentItemGestureConfig,
        block: (MountedGestureHost, GestureControls) -> Unit,
    ) {
        val controls = GestureControls(cfg)
        withMountedGestureHost(
            width = 200,
            height = 200,
            content = {
                controls.gestureState = rememberParchmentItemGestureState(stateV)
                val sizeDp = with(LocalDensity.current) { 180.toDp() }
                val baseVc = LocalViewConfiguration.current
                val callbacks =
                    ParchmentItemGestureCallbacks(
                        onMove = { from, to -> controls.reordered.add(from to to) },
                        onSwipeStart = { _, k -> controls.swipedStart.add(k) },
                        onSwipeEnd = { _, k -> controls.swipedEnd.add(k) },
                    )
                CompositionLocalProvider(
                    LocalViewConfiguration provides ShortLongPressConfig(baseVc, 30L),
                    LocalLayoutDirection provides controls.layoutDir,
                ) {
                    Box(
                        Modifier
                            .size(sizeDp, sizeDp)
                            .focusRequester(controls.requester)
                            .parchmentItemGestures(
                                controls.itemKey,
                                controls.itemIndex,
                                controls.gestureState,
                                controls.activeConfig,
                                callbacks,
                            ).focusable(),
                    )
                }
            },
        ) { host -> block(host, controls) }
    }

    @Test
    public fun mountedItemGestureNodeCoversSwipesAndLongPressDrag() {
        val cfgA = ParchmentItemGestureConfig(true, true, true, swipeThreshold = 30.dp, autoScrollZone = 40.dp)
        mountItemGestureBox(makeState(Orientation.Vertical), cfgA) { host, c ->
            dispatchGestureDrag(host.view, Offset(120f, 50f), Offset(20f, 50f), steps = 5, stepMs = 8L)
            host.stepFrames(2)
            assertEquals(listOf(10L), c.swipedStart)

            dispatchGestureDrag(host.view, Offset(20f, 50f), Offset(130f, 50f), steps = 5, stepMs = 8L)
            host.stepFrames(2)
            assertEquals(listOf(10L), c.swipedEnd)

            dispatchGestureDrag(host.view, Offset(80f, 20f), Offset(80f, 140f), steps = 4, stepMs = 8L)
            host.stepFrames(2)
            assertNull(c.gestureState.activeDragKey)
            assertNull(c.gestureState.activeSwipeKey)

            val t0 = SystemClock.uptimeMillis()
            sendGestureMotion(host.view, t0, t0, MotionEvent.ACTION_DOWN, Offset(80f, 40f))
            awaitHostCondition(host, "Long-press must activate item drag") { c.gestureState.activeDragKey == 10L }
            sendGestureMotion(host.view, t0, t0 + 60L, MotionEvent.ACTION_MOVE, Offset(80f, 150f))
            host.stepFrames(2)
            sendGestureMotion(host.view, t0, t0 + 80L, MotionEvent.ACTION_UP, Offset(80f, 150f))
            host.stepFrames(2)
            assertNull(c.gestureState.activeDragKey)
        }
    }

    @Test
    public fun mountedItemGestureNodeCoversRtlKeysAndDisableUpdates() {
        val cfgA = ParchmentItemGestureConfig(true, true, true, swipeThreshold = 30.dp, autoScrollZone = 40.dp)
        mountItemGestureBox(makeState(Orientation.Vertical), cfgA) { host, c ->
            c.layoutDir = LayoutDirection.Rtl
            c.activeConfig = ParchmentItemGestureConfig(true, true, false, swipeThreshold = 25.dp)
            c.itemIndex = 1
            host.stepFrames(2)
            dispatchGestureDrag(host.view, Offset(20f, 50f), Offset(120f, 50f), steps = 5, stepMs = 8L)
            host.stepFrames(2)
            assertEquals(1, c.swipedStart.size)

            c.requester.requestFocus()
            host.stepFrames(1)
            host.view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_X))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(2, c.swipedStart.size)

            c.activeConfig = ParchmentItemGestureConfig.None
            c.itemKey = 20L
            host.stepFrames(2)
            val t0 = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, 50f, 50f, 0)
            down.source = InputDevice.SOURCE_TOUCHSCREEN
            host.view.dispatchTouchEvent(down)
            down.recycle()
            host.stepFrames(1)
            assertTrue(c.reordered.isEmpty())
            assertNull(c.gestureState.activeDragKey)
            assertEquals(2, c.swipedStart.size)
        }
    }
}
