// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import android.view.Display;
import android.view.View;
import androidx.annotation.RequiresApi;
import java.util.ArrayDeque;
import java.util.Objects;

/** Runs predicted binds after traversal, against the deadline of the same display frame. */
class AdjacentPrefetch implements Choreographer.FrameCallback {
    private static final long NANOS_PER_SECOND = 1_000_000_000L;
    private static final long RESERVED_NANOS = 1_000_000L;
    private final View mView;
    private final LayoutManager<?> mLayout;
    private int mDisplacement;
    private boolean mScheduled;
    private long mDeadline;
    private ReadyHosts mReadyHosts;
    private long mLastFirstTurn;

    private AdjacentPrefetch(final View view, final LayoutManager<?> layout) {
        mView = view;
        mLayout = layout;
    }

    static AdjacentPrefetch create(final View view, final LayoutManager<?> layout) {
        if (Build.VERSION.SDK_INT >= 33) return new TimelinePrefetch(view, layout);
        return new AdjacentPrefetch(view, layout);
    }

    static long deadline(final long frameTime, final float refreshRate, final long preferred) {
        if (refreshRate <= 0) return 0;
        final long interval = (long) (NANOS_PER_SECOND / (double) refreshRate);
        return Math.min(preferred, frameTime + interval - RESERVED_NANOS);
    }

    void schedule(final int displacement) {
        if (displacement == 0 || !mView.isAttachedToWindow()) {
            cancel();
            return;
        }
        if (Integer.signum(displacement) != Integer.signum(mDisplacement)) {
            cancel();
        }
        mDisplacement = displacement;
        if (mScheduled) {
            return;
        }
        if (!mLayout.shouldSchedulePrefetch(displacement)) {
            return;
        }
        mScheduled = true;
        postFrame(Choreographer.getInstance());
    }

    void postFrame(final Choreographer clock) {
        clock.postFrameCallback(this);
    }

    void removeFrame(final Choreographer clock) {
        clock.removeFrameCallback(this);
    }

    @Override
    public void doFrame(final long frameTimeNanos) {
        afterVsync(frameTimeNanos, Long.MAX_VALUE);
    }

    final void afterVsync(final long frameTimeNanos, final long preferred) {
        if (!mScheduled || mReadyHosts != null) return;
        final Display display = mView.getDisplay();
        mDeadline =
                deadline(frameTimeNanos, display == null ? 0 : display.getRefreshRate(), preferred);
        if (mDeadline == 0) {
            mScheduled = false;
            return;
        }
        mReadyHosts = ReadyHosts.current();
        mReadyHosts.add(this);
    }

    private void runAfterTraversal() {
        mReadyHosts = null;
        mScheduled = false;
        if (!mView.isAttachedToWindow() || mView.isLayoutRequested()) return;
        mLayout.prefetchAdjacent(mDisplacement, mDeadline);
    }

    final boolean isScheduled() {
        return mScheduled;
    }

    void cancel() {
        mLayout.getAdapterViewManager().cancelPreparedContent();
        if (!mScheduled) return;
        removeFrame(Choreographer.getInstance());
        if (mReadyHosts != null) {
            mReadyHosts.remove(this);
            mReadyHosts = null;
        }
        mScheduled = false;
    }

    private static final class ReadyHosts implements Runnable {
        private static final ThreadLocal<ReadyHosts> LOCAL = new ThreadLocal<>();
        private final Handler mHandler = new Handler(Objects.requireNonNull(Looper.myLooper()));
        private ArrayDeque<AdjacentPrefetch> mWaiting = new ArrayDeque<>();
        private ArrayDeque<AdjacentPrefetch> mRunning = new ArrayDeque<>();
        private long mTurn;

        static ReadyHosts current() {
            ReadyHosts hosts = LOCAL.get();
            if (hosts == null) {
                hosts = new ReadyHosts();
                LOCAL.set(hosts);
            }
            return hosts;
        }

        void add(final AdjacentPrefetch host) {
            if (mWaiting.isEmpty()) mHandler.post(this);
            mWaiting.addLast(host);
        }

        void remove(final AdjacentPrefetch host) {
            if (mWaiting.remove(host)) {
                if (mWaiting.isEmpty()) mHandler.removeCallbacks(this);
            } else {
                mRunning.remove(host);
            }
        }

        @Override
        public void run() {
            final ArrayDeque<AdjacentPrefetch> empty = mRunning;
            mRunning = mWaiting;
            mWaiting = empty;
            final AdjacentPrefetch first = takeFirst();
            first.mLastFirstTurn = ++mTurn;
            first.runAfterTraversal();
            while (!mRunning.isEmpty()) mRunning.removeFirst().runAfterTraversal();
        }

        private AdjacentPrefetch takeFirst() {
            int remaining = mRunning.size();
            if (remaining == 1) return mRunning.removeFirst();
            AdjacentPrefetch oldest = mRunning.getFirst();
            while (remaining-- > 0) {
                final AdjacentPrefetch host = mRunning.removeFirst();
                if (host.mLastFirstTurn < oldest.mLastFirstTurn) oldest = host;
                mRunning.addLast(host);
            }
            mRunning.remove(oldest);
            return oldest;
        }
    }

    @RequiresApi(33)
    private static final class TimelinePrefetch extends AdjacentPrefetch
            implements Choreographer.VsyncCallback {
        private TimelinePrefetch(final View view, final LayoutManager<?> layout) {
            super(view, layout);
        }

        @Override
        void postFrame(final Choreographer clock) {
            clock.postVsyncCallback(this);
        }

        @Override
        void removeFrame(final Choreographer clock) {
            clock.removeVsyncCallback(this);
        }

        @Override
        public void onVsync(final Choreographer.FrameData frame) {
            afterVsync(
                    frame.getFrameTimeNanos(),
                    frame.getPreferredFrameTimeline().getDeadlineNanos());
        }
    }
}
