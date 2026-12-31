// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Window;
import java.util.function.Consumer;

/** A single trial owns its listener until queued callbacks finish or reporting is cancelled. */
abstract class FrameMetricsListener implements Window.OnFrameMetricsAvailableListener {
    private static final long DRAIN_TIMEOUT_MS = 2_000L;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final Runnable mBeginDrain = this::beginDrain;
    private final Runnable mTimeout = () -> completeDrain(false);
    private Consumer<Boolean> mPendingDrain;
    private final HandlerThread mThread;
    private Window mWindow;

    FrameMetricsListener(final String threadName) {
        mThread =
                new HandlerThread(threadName) {
                    @Override
                    public void run() {
                        super.run();
                        // Shutdown drains every accepted immediate observer callback, even one
                        // still iterating the native frame buffers when the listener was removed.
                        mMain.post(() -> completeDrain(mWindow == null));
                    }
                };
    }

    final void attach(final Window window) {
        if (mWindow != null) {
            return;
        }
        mThread.start();
        try {
            window.addOnFrameMetricsAvailableListener(this, new Handler(mThread.getLooper()));
            mWindow = window;
        } finally {
            if (mWindow == null) {
                mThread.quitSafely();
            }
        }
    }

    // Lifecycle operations and completion all run on the main looper. No report reads are
    // allowed on failure, including a timeout while a callback holds this collector's lock.
    final void drainAfter(final long delayMillis, final Consumer<Boolean> completion) {
        if (mPendingDrain != null) {
            throw new IllegalStateException("Report already pending");
        }
        mPendingDrain = completion;
        if (delayMillis == 0) {
            beginDrain();
        } else if (!mMain.postDelayed(mBeginDrain, delayMillis)) {
            detach();
        }
    }

    private void beginDrain() {
        if (mWindow == null) {
            completeDrain(mThread.getState() == Thread.State.NEW);
        } else if (!stop()
                || Thread.currentThread().isInterrupted()
                || !mMain.postDelayed(mTimeout, DRAIN_TIMEOUT_MS)) {
            completeDrain(false);
        }
    }

    private void completeDrain(final boolean success) {
        final Consumer<Boolean> completion = mPendingDrain;
        if (completion != null) {
            mPendingDrain = null;
            mMain.removeCallbacks(mBeginDrain);
            mMain.removeCallbacks(mTimeout);
            completion.accept(success && !Thread.currentThread().isInterrupted());
        }
    }

    final void detach() {
        if (mWindow != null) {
            stop();
        }
        completeDrain(false);
    }

    private boolean stop() {
        final boolean quitting;
        try {
            mWindow.removeOnFrameMetricsAvailableListener(this);
        } catch (final RuntimeException failure) {
            return false;
        } finally {
            mWindow = null;
            quitting = mThread.quitSafely();
        }
        return quitting;
    }
}
