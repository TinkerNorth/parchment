// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.Choreographer;
import android.view.Display;
import android.view.View;

/** Runs a predicted bind after traversal, against the deadline of the same display frame. */
final class AdjacentPrefetch implements Choreographer.FrameCallback, Runnable {
    private static final long NANOS_PER_SECOND = 1_000_000_000L;
    private static final long RESERVED_NANOS = 1_000_000L;
    private final View mView;
    private final LayoutManager<?> mLayout;
    private int mDisplacement;
    private boolean mScheduled;
    private long mDeadline;

    AdjacentPrefetch(final View view, final LayoutManager<?> layout) {
        mView = view;
        mLayout = layout;
    }

    void schedule(final int displacement) {
        if (displacement == 0 || !mView.isAttachedToWindow()) return;
        mDisplacement = displacement;
        if (mScheduled) return;
        mScheduled = true;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override
    public void doFrame(final long frameTimeNanos) {
        final Display display = mView.getDisplay();
        if (display == null || display.getRefreshRate() <= 0) {
            mScheduled = false;
            return;
        }
        final long interval = (long) (NANOS_PER_SECOND / (double) display.getRefreshRate());
        mDeadline = frameTimeNanos + interval - RESERVED_NANOS;
        mView.post(this);
    }

    @Override
    public void run() {
        mScheduled = false;
        if (!mView.isAttachedToWindow() || mView.isLayoutRequested()) return;
        mLayout.prefetchAdjacent(mDisplacement, mDeadline);
    }

    void cancel() {
        if (!mScheduled) return;
        Choreographer.getInstance().removeFrameCallback(this);
        mView.removeCallbacks(this);
        mScheduled = false;
    }
}
