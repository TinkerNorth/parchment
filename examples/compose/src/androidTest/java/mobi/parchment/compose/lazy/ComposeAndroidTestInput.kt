// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.test.platform.app.InstrumentationRegistry

/** Specification for a single synthetic [MotionEvent] dispatch. */
internal data class TouchEventSpec(
    val downTime: Long,
    val eventTime: Long,
    val action: Int,
    val point: Offset,
    val source: Int = InputDevice.SOURCE_UNKNOWN,
)

/** Specification for a synthetic single-pointer touch swipe or drag gesture. */
internal data class TouchStroke(
    val start: Offset,
    val end: Offset,
    val steps: Int,
    val stepMs: Long = 16L,
    val cancel: Boolean = false,
    val source: Int = InputDevice.SOURCE_UNKNOWN,
)

/**
 * Shared synthetic key, tap, drag, and swipe dispatch helpers for instrumented Compose tests.
 *
 * Preserves exact event timestamps, [InputDevice] sources, and step counts across test suites.
 */
internal object ComposeAndroidTestInput {
    fun dispatchKey(
        view: View,
        keyCode: Int,
        metaState: Int = 0,
        repeat: Int = 0,
        eventTime: Long = SystemClock.uptimeMillis(),
    ): Boolean {
        val down = KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, repeat, metaState)
        val handled = view.dispatchKeyEvent(down)
        Snapshot.sendApplyNotifications()
        return handled
    }

    fun sendInstrumentationKey(
        keyCode: Int,
        metaState: Int = 0,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val now = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState))
        instrumentation.sendKeySync(KeyEvent(now, now + 16L, KeyEvent.ACTION_UP, keyCode, 0, metaState))
        instrumentation.waitForIdleSync()
    }

    fun dispatchTouch(
        view: View,
        spec: TouchEventSpec,
    ): Boolean {
        val event = MotionEvent.obtain(spec.downTime, spec.eventTime, spec.action, spec.point.x, spec.point.y, 0)
        if (spec.source != InputDevice.SOURCE_UNKNOWN) {
            event.source = spec.source
        }
        return try {
            view.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    fun dispatchTouch(
        view: View,
        downTime: Long,
        eventTime: Long,
        action: Int,
        point: Offset,
    ): Boolean = dispatchTouch(view, TouchEventSpec(downTime, eventTime, action, point))

    fun dispatchTouchscreen(
        view: View,
        downTime: Long,
        eventTime: Long,
        action: Int,
        point: Offset,
    ): Boolean =
        dispatchTouch(
            view,
            TouchEventSpec(downTime, eventTime, action, point, InputDevice.SOURCE_TOUCHSCREEN),
        )

    fun dispatchTap(
        view: View,
        point: Offset,
        upDelayMs: Long = 24L,
        source: Int = InputDevice.SOURCE_UNKNOWN,
    ) {
        ComposeAndroidTestHost.runOnMain {
            val downTime = SystemClock.uptimeMillis()
            dispatchTouch(view, TouchEventSpec(downTime, downTime, MotionEvent.ACTION_DOWN, point, source))
            dispatchTouch(view, TouchEventSpec(downTime, downTime + upDelayMs, MotionEvent.ACTION_UP, point, source))
            Snapshot.sendApplyNotifications()
        }
    }

    fun dispatchTouchSwipe(
        view: View,
        stroke: TouchStroke,
    ) {
        ComposeAndroidTestHost.runOnMain {
            val downTime = SystemClock.uptimeMillis()
            dispatchTouch(
                view,
                TouchEventSpec(downTime, downTime, MotionEvent.ACTION_DOWN, stroke.start, stroke.source),
            )
            for (step in 1..stroke.steps) {
                val frac = step.toFloat() / stroke.steps.toFloat()
                val point =
                    Offset(
                        stroke.start.x + (stroke.end.x - stroke.start.x) * frac,
                        stroke.start.y + (stroke.end.y - stroke.start.y) * frac,
                    )
                val eventTime = downTime + step * stroke.stepMs
                dispatchTouch(view, TouchEventSpec(downTime, eventTime, MotionEvent.ACTION_MOVE, point, stroke.source))
            }
            val terminal = if (stroke.cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
            val endTime = downTime + (stroke.steps + 1) * stroke.stepMs
            dispatchTouch(view, TouchEventSpec(downTime, endTime, terminal, stroke.end, stroke.source))
            Snapshot.sendApplyNotifications()
        }
    }

    fun dispatchTouchSwipe(
        view: View,
        start: Offset,
        end: Offset,
        steps: Int,
        stepMs: Long,
    ) {
        dispatchTouchSwipe(view, TouchStroke(start = start, end = end, steps = steps, stepMs = stepMs))
    }

    fun dispatchTouchscreenSwipe(
        view: View,
        start: Offset,
        end: Offset,
        steps: Int,
        stepMs: Long,
    ) {
        dispatchTouchSwipe(
            view,
            TouchStroke(
                start = start,
                end = end,
                steps = steps,
                stepMs = stepMs,
                source = InputDevice.SOURCE_TOUCHSCREEN,
            ),
        )
    }

    fun dispatchTouchscreenTap(
        view: View,
        point: Offset,
        upDelayMs: Long = 24L,
    ) {
        dispatchTap(view, point, upDelayMs = upDelayMs, source = InputDevice.SOURCE_TOUCHSCREEN)
    }

    fun dispatchDragMove(
        view: View,
        downTime: Long,
        stroke: TouchStroke,
    ) {
        ComposeAndroidTestHost.runOnMain {
            val baseTime = SystemClock.uptimeMillis()
            for (step in 1..stroke.steps) {
                val frac = step.toFloat() / stroke.steps.toFloat()
                val point =
                    Offset(
                        stroke.start.x + (stroke.end.x - stroke.start.x) * frac,
                        stroke.start.y + (stroke.end.y - stroke.start.y) * frac,
                    )
                val eventTime = baseTime + step * stroke.stepMs
                dispatchTouch(view, TouchEventSpec(downTime, eventTime, MotionEvent.ACTION_MOVE, point, stroke.source))
            }
            Snapshot.sendApplyNotifications()
        }
    }

    fun dispatchTouchscreenDragMove(
        view: View,
        downTime: Long,
        start: Offset,
        end: Offset,
        steps: Int,
    ) {
        dispatchDragMove(
            view,
            downTime,
            TouchStroke(start = start, end = end, steps = steps, stepMs = 16L, source = InputDevice.SOURCE_TOUCHSCREEN),
        )
    }
}
