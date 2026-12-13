// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

final class Touches {
    private static final float CROSS_AXIS_COORDINATE = 80f;
    private static final int NO_META_STATE = 0;

    private Touches() {}

    static void drag(
            final View target,
            final boolean vertical,
            final float from,
            final float to,
            final int steps,
            final long stepMillis) {
        dragAndHold(target, vertical, from, to, steps, stepMillis, null);
    }

    static void dragAndHold(
            final View target,
            final boolean vertical,
            final float from,
            final float to,
            final int steps,
            final long stepMillis,
            final Runnable whileHeld) {
        final long downTime = SystemClock.uptimeMillis();
        dispatchPoint(target, downTime, downTime, MotionEvent.ACTION_DOWN, vertical, from);
        final float delta = to - from;
        long eventTime = downTime;
        for (int step = 1; step <= steps; step++) {
            eventTime = downTime + (step * stepMillis);
            final float fraction = (float) step / (float) steps;
            final float coordinate = from + (delta * fraction);
            dispatchPoint(
                    target, downTime, eventTime, MotionEvent.ACTION_MOVE, vertical, coordinate);
        }
        if (whileHeld != null) {
            whileHeld.run();
        }
        final long upTime = eventTime + stepMillis;
        dispatchPoint(target, downTime, upTime, MotionEvent.ACTION_UP, vertical, to);
    }

    static void fling(
            final View target,
            final boolean vertical,
            final float from,
            final float to,
            final int steps,
            final long stepMillis) {
        final long downTime = SystemClock.uptimeMillis();
        dispatchPoint(target, downTime, downTime, MotionEvent.ACTION_DOWN, vertical, from);
        final float delta = to - from;
        for (int step = 1; step < steps; step++) {
            final long eventTime = downTime + (step * stepMillis);
            final float fraction = (float) step / (float) steps;
            final float coordinate = from + (delta * fraction);
            dispatchPoint(
                    target, downTime, eventTime, MotionEvent.ACTION_MOVE, vertical, coordinate);
        }
        final long upTime = downTime + (steps * stepMillis);
        dispatchPoint(target, downTime, upTime, MotionEvent.ACTION_UP, vertical, to);
    }

    private static void dispatchPoint(
            final View target,
            final long downTime,
            final long eventTime,
            final int action,
            final boolean vertical,
            final float coordinate) {
        final float x = vertical ? CROSS_AXIS_COORDINATE : coordinate;
        final float y = vertical ? coordinate : CROSS_AXIS_COORDINATE;
        final MotionEvent event =
                MotionEvent.obtain(downTime, eventTime, action, x, y, NO_META_STATE);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }
}
