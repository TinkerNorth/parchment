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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentSection
import mobi.parchment.compose.lazy.ParchmentSectionList
import mobi.parchment.compose.lazy.ParchmentSectionScrubber
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.computeScrubberTickStep
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.parchmentFocusToAlign
import mobi.parchment.compose.lazy.parchmentTapToFocus
import mobi.parchment.compose.lazy.resolveScrubberKeyTarget
import mobi.parchment.compose.lazy.scrubberIndexForY
import mobi.parchment.compose.lazy.testing.ComposeNativeHost
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.After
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
public class TapToFocusAndSectionScrubberBranchTest {
    @After
    public fun drainMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun ComposeNativeHost.sendTouch(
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

    private fun ComposeNativeHost.sendTwoFingerDown(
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

    private fun createScrollableState(): ParchmentState {
        val state = ParchmentState()
        val resolver =
            object : ScrollTargetResolver {
                override val viewportExtent: Int = 200
                override val itemCount: Int = 10

                override fun indexForKey(key: Any): Int = (key as? Long)?.toInt() ?: -1

                override fun scrollOffsetForItem(
                    index: Int,
                    edgeFromPadding: Int,
                ): Long = (index * 100L + edgeFromPadding).coerceIn(0L, 800L)
            }
        state.scrollEngine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() = Unit
            },
        )
        state.scrollEngine.updateBounds(800L)
        state.attach(resolver, resolver)
        state.applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(0, 0L, IntOffset(0, 0), IntSize(200, 100)),
                        ParchmentItemInfo(1, 1L, IntOffset(0, 100), IntSize(200, 100)),
                        ParchmentItemInfo(2, 2L, IntOffset(0, 200), IntSize(200, 100)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 200L,
                totalItemsCount = 10,
                viewportSize = IntSize(200, 200),
                orientation = Orientation.Vertical,
            ),
            firstIndex = 0,
            firstOffset = 0,
            nextAnchor = null,
        )
        return state
    }

    @Test
    public fun tapToFocusNodeCoversCleanTapSlopOutOfBoundsAndMultiTouch() {
        val state = createScrollableState()
        withComposeNativeHost(
            width = 200,
            height = 200,
            motionScaleFactor = 0f,
            content = {
                val sizeDp = with(LocalDensity.current) { 100.toDp() }
                Box(Modifier.size(sizeDp, sizeDp).parchmentTapToFocus(state, 2, SnapAlignment.CENTER, true))
            },
        ) { host ->
            val t0 = SystemClock.uptimeMillis()
            host.sendTouch(t0, t0, MotionEvent.ACTION_DOWN, Offset(50f, 50f))
            host.sendTouch(t0, t0 + 10L, MotionEvent.ACTION_MOVE, Offset(52f, 52f))
            host.sendTouch(t0, t0 + 20L, MotionEvent.ACTION_UP, Offset(52f, 52f))
            host.stepFrames(3)
            assertTrue(state.scrollOffsetPixels > 0L)

            state.scrollEngine.jumpTo(0L)
            val t1 = SystemClock.uptimeMillis()
            host.sendTouch(t1, t1, MotionEvent.ACTION_DOWN, Offset(20f, 20f))
            host.sendTouch(t1, t1 + 10L, MotionEvent.ACTION_MOVE, Offset(20f, 95f))
            host.sendTouch(t1, t1 + 20L, MotionEvent.ACTION_UP, Offset(20f, 95f))
            host.stepFrames(2)
            assertEquals(0L, state.scrollOffsetPixels)

            val t2 = SystemClock.uptimeMillis()
            host.sendTouch(t2, t2, MotionEvent.ACTION_DOWN, Offset(50f, 50f))
            host.sendTouch(t2, t2 + 10L, MotionEvent.ACTION_UP, Offset(150f, 50f))
            host.stepFrames(2)
            assertEquals(0L, state.scrollOffsetPixels)

            val t3 = SystemClock.uptimeMillis()
            host.sendTouch(t3, t3, MotionEvent.ACTION_DOWN, Offset(30f, 30f))
            host.sendTwoFingerDown(t3, t3 + 10L, Offset(30f, 30f), Offset(60f, 30f))
            host.sendTouch(t3, t3 + 20L, MotionEvent.ACTION_CANCEL, Offset(30f, 30f))
            host.stepFrames(2)
            assertEquals(0L, state.scrollOffsetPixels)
        }
    }

    @Test
    public fun tapToFocusNodeCoversCancelDisableFocusAlignAndDetach() {
        val state = createScrollableState()
        var targetIndex by mutableIntStateOf(2)
        var enabled by mutableStateOf(true)
        var triggerOnFocus by mutableStateOf(false)
        var mountNode by mutableStateOf(true)
        val focusRequester = FocusRequester()

        withComposeNativeHost(
            width = 200,
            height = 200,
            motionScaleFactor = 0f,
            content = {
                val sizeDp = with(LocalDensity.current) { 100.toDp() }
                if (mountNode) {
                    val baseMod = Modifier.size(sizeDp, sizeDp).focusRequester(focusRequester)
                    val tapMod =
                        if (triggerOnFocus) {
                            baseMod.parchmentFocusToAlign(state, targetIndex, SnapAlignment.CENTER, enabled)
                        } else {
                            baseMod.parchmentTapToFocus(state, targetIndex, SnapAlignment.CENTER, enabled)
                        }
                    Box(modifier = tapMod.focusable())
                }
            },
        ) { host ->
            val t4 = SystemClock.uptimeMillis()
            host.sendTouch(t4, t4, MotionEvent.ACTION_DOWN, Offset(40f, 40f))
            host.sendTouch(t4, t4 + 10L, MotionEvent.ACTION_CANCEL, Offset(40f, 40f))
            host.stepFrames(1)

            enabled = false
            host.stepFrames(2)
            val t5 = SystemClock.uptimeMillis()
            host.sendTouch(t5, t5, MotionEvent.ACTION_DOWN, Offset(50f, 50f))
            host.sendTouch(t5, t5 + 10L, MotionEvent.ACTION_UP, Offset(50f, 50f))
            host.stepFrames(2)
            assertEquals(0L, state.scrollOffsetPixels)

            enabled = true
            triggerOnFocus = true
            targetIndex = 2
            host.stepFrames(2)
            val t6 = SystemClock.uptimeMillis()
            host.sendTouch(t6, t6, MotionEvent.ACTION_DOWN, Offset(50f, 50f))
            host.sendTouch(t6, t6 + 10L, MotionEvent.ACTION_UP, Offset(50f, 50f))
            host.stepFrames(2)
            assertEquals(0L, state.scrollOffsetPixels)
            focusRequester.requestFocus()
            host.stepFrames(3)
            assertTrue(state.scrollOffsetPixels > 0L)

            mountNode = false
            host.stepFrames(2)
        }
    }

    @Test
    public fun sectionScrubberPureMathAndKeyTargetsCoverAllBranches() {
        assertEquals(1, computeScrubberTickStep(sectionCount = 1, spanPx = 100f, tickRadiusPx = 2f))
        assertEquals(1, computeScrubberTickStep(sectionCount = 10, spanPx = 100f, tickRadiusPx = 0f))
        assertEquals(10, computeScrubberTickStep(sectionCount = 10, spanPx = 0f, tickRadiusPx = 2f))
        assertTrue(computeScrubberTickStep(sectionCount = 100, spanPx = 50f, tickRadiusPx = 4f) > 1)
        assertEquals(1, computeScrubberTickStep(sectionCount = 4, spanPx = 300f, tickRadiusPx = 2f))

        assertEquals(0, scrubberIndexForY(Float.NaN, 100, 5))
        assertEquals(0, scrubberIndexForY(50f, 0, 5))
        assertEquals(0, scrubberIndexForY(50f, 100, 1))
        assertEquals(0, scrubberIndexForY(50f, 4, 5, thumbRadiusPx = 10f))
        assertEquals(4, scrubberIndexForY(0f, 100, 5, thumbRadiusPx = 0f, reverseLayout = true))

        assertEquals(-1, resolveScrubberKeyTarget(Key.DirectionDown, KeyEventType.KeyUp, 0, 5, false))
        assertEquals(-1, resolveScrubberKeyTarget(Key.DirectionDown, KeyEventType.KeyDown, 0, 0, false))
        assertEquals(-1, resolveScrubberKeyTarget(Key.Spacebar, KeyEventType.KeyDown, 1, 5, false))
        assertEquals(2, resolveScrubberKeyTarget(Key.DirectionDown, KeyEventType.KeyDown, 1, 5, false))
        assertEquals(0, resolveScrubberKeyTarget(Key.DirectionUp, KeyEventType.KeyDown, 1, 5, false))
        assertEquals(0, resolveScrubberKeyTarget(Key.MoveHome, KeyEventType.KeyDown, 3, 5, false))
        assertEquals(4, resolveScrubberKeyTarget(Key.MoveEnd, KeyEventType.KeyDown, 1, 5, false))
        assertEquals(0, resolveScrubberKeyTarget(Key.DirectionDown, KeyEventType.KeyDown, 1, 5, true))
        assertEquals(2, resolveScrubberKeyTarget(Key.DirectionUp, KeyEventType.KeyDown, 1, 5, true))
        assertEquals(4, resolveScrubberKeyTarget(Key.MoveHome, KeyEventType.KeyDown, 1, 5, true))
        assertEquals(0, resolveScrubberKeyTarget(Key.MoveEnd, KeyEventType.KeyDown, 3, 5, true))
        assertEquals(-1, resolveScrubberKeyTarget(Key.MoveHome, KeyEventType.KeyDown, 0, 5, false))
    }

    @Test
    public fun mountedSectionScrubberCoversTapDragKeyboardReverseAndEmpty() {
        val state = createScrollableState()
        val sections =
            ParchmentSectionList.of(
                ParchmentSection(1L, "A", 0),
                ParchmentSection(2L, "B", 3),
                ParchmentSection(3L, "Empty", -1),
                ParchmentSection(4L, "D", 7),
            )
        val selected = ArrayList<String>()
        var enabled by mutableStateOf(true)
        var activeSections by mutableStateOf(sections)
        val requester = FocusRequester()

        withComposeNativeHost(
            width = 80,
            height = 200,
            content = {
                ParchmentSectionScrubber(
                    sections = activeSections,
                    state = state,
                    modifier = Modifier.fillMaxSize().focusRequester(requester),
                    enabled = enabled,
                    contentPadding = PaddingValues(vertical = 4.dp),
                    onSectionSelected = { selected.add(it.label) },
                )
            },
        ) { host ->
            val t0 = SystemClock.uptimeMillis()
            host.sendTouch(t0, t0, MotionEvent.ACTION_DOWN, Offset(40f, 185f))
            host.sendTouch(t0, t0 + 15L, MotionEvent.ACTION_UP, Offset(40f, 185f))
            host.stepFrames(2)
            assertTrue(selected.contains("D"))

            dispatchGestureDrag(host.view, Offset(40f, 10f), Offset(40f, 190f), steps = 16, stepMs = 16L)
            host.stepFrames(2)
            assertTrue(selected.contains("B"))
            assertTrue(selected.contains("Empty"))

            requester.requestFocus()
            host.stepFrames(2)
            host.view.isSoundEffectsEnabled = true
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN))
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_UP))
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_PAGE_DOWN))
            host.view.isSoundEffectsEnabled = false
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_MOVE_END))
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_MOVE_HOME))
            assertFalse(host.dispatchKey(KeyEvent.KEYCODE_SPACE))
            host.drawFrame()
            applyReverseLayout(state)
            host.stepFrames(2)
            enabled = false
            host.stepFrames(2)
            activeSections = ParchmentSectionList.of(ParchmentSection(1L, "Only", 0))
            enabled = true
            host.stepFrames(2)
            activeSections = ParchmentSectionList(emptyList())
            host.stepFrames(2)
        }
    }

    private fun applyReverseLayout(state: ParchmentState) {
        state.applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(0, 0L, IntOffset(0, 0), IntSize(200, 100))),
                viewportStartOffset = 0L,
                viewportEndOffset = 200L,
                totalItemsCount = 10,
                viewportSize = IntSize(200, 200),
                axisConfig = ParchmentAxisConfig(Orientation.Vertical, reverseLayout = true),
            ),
            0,
            0,
            null,
        )
    }
}
