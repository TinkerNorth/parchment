// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.app.UiAutomation;
import android.graphics.Insets;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowMetrics;
import mobi.parchment.widget.adapterview.ChildTouchGestureListener;

final class Phase14InstrumentationInput {
    private static final int GESTURE_VERTICAL_MARGIN_PX = 48;
    private static final int MIN_VERTICAL_GESTURE_SPAN_PX = 320;
    private static final long FLING_MOVE_DELTA_MS = 10L;

    private Phase14InstrumentationInput() {}

    static final class VerticalTouchTrack {
        final int mX;
        final int mStartY;
        final int mEndY;

        VerticalTouchTrack(final int x, final int startY, final int endY) {
            mX = x;
            mStartY = startY;
            mEndY = endY;
        }
    }

    static VerticalTouchTrack computeVerticalTouchTrack(
            final Phase14AbActivity activity, final View target, final String scenarioName) {
        final int[] origin = new int[2];
        target.getLocationOnScreen(origin);
        final WindowMetrics metrics = activity.getWindowManager().getCurrentWindowMetrics();
        final Rect bounds = metrics.getBounds();
        final Insets gestures =
                metrics.getWindowInsets().getInsets(WindowInsets.Type.systemGestures());
        final int safeLeft = Math.max(origin[0], bounds.left + gestures.left);
        final int safeRight =
                Math.min(origin[0] + target.getWidth(), bounds.right - gestures.right);
        final int safeTop =
                Math.max(origin[1], bounds.top + gestures.top) + GESTURE_VERTICAL_MARGIN_PX;
        final int safeBottom =
                Math.min(origin[1] + target.getHeight(), bounds.bottom - gestures.bottom)
                        - GESTURE_VERTICAL_MARGIN_PX;
        if (safeRight <= safeLeft || safeBottom - safeTop < MIN_VERTICAL_GESTURE_SPAN_PX) {
            throw new IllegalStateException(
                    "Insufficient gesture-safe vertical viewport for " + scenarioName);
        }
        return new VerticalTouchTrack((safeLeft + safeRight) / 2, safeBottom, safeTop);
    }

    static void injectTouch(
            final UiAutomation automation,
            final long downTimeMs,
            final long eventTimeMs,
            final int action,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTimeMs, eventTimeMs, action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            if (!automation.injectInputEvent(event, false)) {
                throw new IllegalStateException(
                        "UiAutomation rejected touch event action=" + action);
            }
        } finally {
            event.recycle();
        }
    }

    static void launchFling(
            final ChildTouchGestureListener controller,
            final float startX,
            final float startY,
            final float moveX,
            final float moveY,
            final float velocityX,
            final float velocityY) {
        final long now = SystemClock.uptimeMillis();
        final MotionEvent down =
                MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, startX, startY, 0);
        final MotionEvent move =
                MotionEvent.obtain(
                        now, now + FLING_MOVE_DELTA_MS, MotionEvent.ACTION_MOVE, moveX, moveY, 0);
        try {
            controller.onDown(down);
            controller.onFling(down, move, velocityX, velocityY);
            controller.onUp();
        } finally {
            down.recycle();
            move.recycle();
        }
    }
}
