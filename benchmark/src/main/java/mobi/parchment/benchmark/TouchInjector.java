// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Insets;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowMetrics;
import java.util.concurrent.TimeUnit;

// Runs on the instrumentation thread with uptime-based spacing independent of Choreographer.
public final class TouchInjector extends Instrumentation {
    private Bundle mArguments;
    private android.app.UiAutomation mAutomation;

    @Override
    public void onCreate(final Bundle arguments) {
        super.onCreate(arguments);
        mArguments = arguments;
        start();
    }

    @Override
    public void onStart() {
        final Bundle result = new Bundle();
        String trialId = null;
        try {
            trialId =
                    TrialLog.requireTrialId(
                            mArguments == null ? null : mArguments.getString("token"));
            mAutomation = getUiAutomation();
            if (mAutomation == null)
                throw new IllegalStateException("am instrument -w is required");
            final Intent intent = new Intent(getTargetContext(), BenchmarkActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            intent.putExtra("engine", mArguments.getString("engine"));
            intent.putExtra("token", trialId);
            intent.putExtra("workload", "systemDrag");
            if (mArguments.containsKey("paired_arm")) {
                intent.putExtra("paired_arm", mArguments.getString("paired_arm"));
            }
            intent.putExtra("phase_probe", true);
            intent.putExtra(
                    "cache_size", Integer.parseInt(mArguments.getString("cache_size", "2")));
            intent.putExtra(
                    "prefetch_count",
                    Integer.parseInt(mArguments.getString("prefetch_count", "1")));
            final BenchmarkActivity activity = (BenchmarkActivity) startActivitySync(intent);
            if (activity.isFinishing() || !activity.mInputReady.await(10, TimeUnit.SECONDS))
                throw new IllegalStateException("Input not ready");
            final int gap = Integer.parseInt(mArguments.getString("gap_ms", "47"));
            final int slop = ViewConfiguration.get(activity).getScaledTouchSlop();
            final long down = SystemClock.uptimeMillis();
            int x = activity.mInputOrigin[0];
            final int y = activity.mInputOrigin[1];
            inject(down, MotionEvent.ACTION_DOWN, x, y);
            for (int i = 0; i <= TouchTrial.LEG_STEPS; i++) {
                final long delay = down + (i + 1L) * gap - SystemClock.uptimeMillis();
                if (delay > 0) SystemClock.sleep(delay);
                x -= i == 0 ? slop + TouchTrial.STEP_PX : TouchTrial.STEP_PX;
                inject(down, MotionEvent.ACTION_MOVE, x, y);
            }
            for (int i = 0; i < 6; i++) {
                SystemClock.sleep(45);
                inject(down, MotionEvent.ACTION_MOVE, x, y);
            }
            inject(down, MotionEvent.ACTION_UP, x, y);
            if (!activity.mInputDone.await(10, TimeUnit.SECONDS))
                throw new IllegalStateException("Missing result");
            finish(Activity.RESULT_OK, result);
        } catch (final InterruptedException | RuntimeException failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            TrialLog.failed(trialId, TrialLog.Stage.INJECT);
            result.putString("error", "Touch injection failed");
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    static void positionStart(
            final int[] origin,
            final int width,
            final int height,
            final WindowMetrics window,
            final int slop) {
        final Rect bounds = window.getBounds();
        final Insets gestures =
                window.getWindowInsets().getInsets(WindowInsets.Type.systemGestures());
        final int travel = slop + (1 + TouchTrial.LEG_STEPS) * TouchTrial.STEP_PX;
        final int left = Math.max(origin[0], bounds.left);
        final int firstX = Math.max(left + travel, bounds.left + gestures.left);
        final int right = Math.min(origin[0] + width, bounds.right - gestures.right);
        final int top = Math.max(origin[1], bounds.top + gestures.top);
        final int bottom = Math.min(origin[1] + height, bounds.bottom - gestures.bottom);
        if (firstX >= right || top >= bottom) {
            throw new IllegalStateException("Window has no gesture-safe start for the full drag");
        }
        origin[0] = Math.max(firstX, right - 10);
        origin[1] = Math.max(top, Math.min(origin[1] + height / 2, bottom - 1));
    }

    private void inject(final long down, final int action, final int x, final int y) {
        final MotionEvent event =
                MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            if (!mAutomation.injectInputEvent(event, false))
                throw new IllegalStateException("Input injection rejected");
        } finally {
            event.recycle();
        }
    }
}
