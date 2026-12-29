// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import java.util.Objects;

/**
 * Thin Android {@link View#postOnAnimation(Runnable)} driver delegating all edge auto-scroll math
 * and sub-pixel accumulation to {@link EdgeAutoScrollMath}.
 */
final class EdgeAutoScroller implements Runnable {
    /** Host bridge supplying scrollability checks and applying incremental pixel steps. */
    interface Host {
        boolean isAutoScrollActive();

        boolean canScrollInDirection(int direction);

        int scrollBy(int pixels);

        void onAutoScrolled(int appliedPixels);
    }

    private final View mView;
    private final Host mHost;
    private final int mTouchSlop;
    private final float mMaxSpeedPxPerSec;
    private final EdgeAutoScrollMath mMath = new EdgeAutoScrollMath();
    private boolean mScheduled;

    EdgeAutoScroller(
            final View view, final Host host, final int touchSlop, final float maxSpeedPxPerSec) {
        mView = Objects.requireNonNull(view, "view");
        mHost = Objects.requireNonNull(host, "host");
        mTouchSlop = touchSlop;
        mMaxSpeedPxPerSec = maxSpeedPxPerSec;
    }

    void updatePointer(final float coordinate, final int axisLength) {
        if (!mMath.updatePointer(coordinate, axisLength, mTouchSlop)) {
            stop();
            return;
        }
        if (!mScheduled) {
            mScheduled = true;
            mView.postOnAnimation(this);
        }
    }

    boolean step(final long nowNanos) {
        if (!mHost.isAutoScrollActive() || !mMath.isActive()) {
            mMath.reset();
            return false;
        }
        final int step =
                mMath.step(
                        nowNanos,
                        mMaxSpeedPxPerSec,
                        mHost.canScrollInDirection(-mMath.direction()));
        if (step == EdgeAutoScrollMath.STEP_STOPPED) {
            return false;
        }
        if (step == 0) {
            return true;
        }
        final int applied = mHost.scrollBy(step);
        if (applied == 0 || !mHost.isAutoScrollActive()) {
            return false;
        }
        mHost.onAutoScrolled(applied);
        return mHost.isAutoScrollActive();
    }

    void stop() {
        mView.removeCallbacks(this);
        mScheduled = false;
        mMath.reset();
    }

    boolean isScheduled() {
        return mScheduled;
    }

    int direction() {
        return mMath.direction();
    }

    float proximity() {
        return mMath.proximity();
    }

    @Override
    public void run() {
        mScheduled = false;
        if (step(System.nanoTime())) {
            mScheduled = true;
            mView.postOnAnimation(this);
        }
    }
}
