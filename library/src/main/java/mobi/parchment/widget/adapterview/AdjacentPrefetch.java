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
    static final long RENDER_MARGIN_NANOS = 1_000_000L;
    private final View mView;
    private final LayoutManager<?> mLayout;
    private int mDisplacement;
    private boolean mScheduled;
    private boolean mFrameCallbackPosted;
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

    private static boolean hasPreferredDeadline(final long frameTime, final long preferred) {
        return preferred > 0L && preferred > frameTime && preferred != Long.MAX_VALUE;
    }

    private static long deadlineFromPreferred(final long frameTime, final long preferred) {
        final long span = frameTime >= 0L ? preferred - frameTime : preferred;
        final long margin = Math.min(RENDER_MARGIN_NANOS, span / 4L);
        return Math.max(0L, preferred - margin);
    }

    static long deadline(final long frameTime, final float refreshRate, final long preferred) {
        if (refreshRate <= 0f || Float.isNaN(refreshRate) || Float.isInfinite(refreshRate)) {
            return hasPreferredDeadline(frameTime, preferred)
                    ? deadlineFromPreferred(frameTime, preferred)
                    : 0L;
        }
        final double rawInterval = NANOS_PER_SECOND / (double) refreshRate;
        final long interval =
                rawInterval >= (double) NANOS_PER_SECOND
                        ? NANOS_PER_SECOND
                        : Math.max(1L, (long) rawInterval);
        final long margin = Math.min(RENDER_MARGIN_NANOS, interval / 4L);
        final long budget = Math.max(0L, interval - margin);
        final long fallback =
                frameTime > Long.MAX_VALUE - budget ? Long.MAX_VALUE : frameTime + budget;
        if (preferred <= frameTime || preferred == Long.MAX_VALUE) {
            return fallback;
        }
        return Math.max(0L, Math.min(preferred - margin, fallback));
    }

    void schedule(final int displacement) {
        schedule(displacement, true);
    }

    void schedule(final int displacement, final boolean allowReversalCancel) {
        if (!prepareSchedule(displacement, allowReversalCancel)) {
            return;
        }
        if (mScheduled) {
            return;
        }
        if (!mLayout.mPrefetch.shouldSchedulePrefetch(mDisplacement)) {
            return;
        }
        mScheduled = true;
        mFrameCallbackPosted = true;
        postFrame(Choreographer.getInstance());
    }

    void scheduleWithDeadline(
            final int displacement, final long frameTimeNanos, final long preferredDeadlineNanos) {
        scheduleWithDeadline(displacement, frameTimeNanos, preferredDeadlineNanos, true);
    }

    void scheduleWithDeadline(
            final int displacement,
            final long frameTimeNanos,
            final long preferredDeadlineNanos,
            final boolean allowReversalCancel) {
        if (!prepareSchedule(displacement, allowReversalCancel)) {
            return;
        }
        if (mReadyHosts != null) {
            return;
        }
        if (frameTimeNanos <= 0L) {
            if (mScheduled) {
                return;
            }
            if (!mLayout.mPrefetch.shouldSchedulePrefetch(mDisplacement)) {
                return;
            }
            mScheduled = true;
            mFrameCallbackPosted = true;
            postFrame(Choreographer.getInstance());
            return;
        }
        if (mScheduled) {
            if (mFrameCallbackPosted) {
                mFrameCallbackPosted = false;
                removeFrame(Choreographer.getInstance());
            }
            afterVsync(frameTimeNanos, preferredDeadlineNanos);
            return;
        }
        if (!mLayout.mPrefetch.shouldSchedulePrefetch(mDisplacement)) {
            return;
        }
        mScheduled = true;
        afterVsync(frameTimeNanos, preferredDeadlineNanos);
    }

    private boolean prepareSchedule(final int displacement, final boolean allowReversalCancel) {
        if (displacement == 0 || !mView.isAttachedToWindow()) {
            cancel();
            return false;
        }
        if (mDisplacement != 0 && Integer.signum(displacement) != Integer.signum(mDisplacement)) {
            if (allowReversalCancel) {
                cancel();
                mDisplacement = displacement;
            } else {
                return false;
            }
        } else {
            mDisplacement = displacement;
        }
        return true;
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
        mFrameCallbackPosted = false;
        if (!mScheduled || mReadyHosts != null) return;
        final Display display = mView.getDisplay();
        mDeadline =
                deadline(
                        frameTimeNanos, display == null ? 0f : display.getRefreshRate(), preferred);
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
        mLayout.mPrefetch.prefetchAdjacent(mDisplacement, mDeadline);
    }

    final boolean isScheduled() {
        return mScheduled;
    }

    void cancel() {
        mLayout.getAdapterViewManager().cancelPreparedContent();
        mDisplacement = 0;
        if (!mScheduled) return;
        if (mFrameCallbackPosted) {
            mFrameCallbackPosted = false;
            removeFrame(Choreographer.getInstance());
        }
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
            if (mWaiting.isEmpty()) {
                return;
            }
            final ArrayDeque<AdjacentPrefetch> empty = mRunning;
            mRunning = mWaiting;
            mWaiting = empty;
            try {
                final AdjacentPrefetch first = takeFirst();
                first.mLastFirstTurn = ++mTurn;
                first.runAfterTraversal();
                while (!mRunning.isEmpty()) {
                    mRunning.removeFirst().runAfterTraversal();
                }
            } finally {
                while (!mRunning.isEmpty()) {
                    final AdjacentPrefetch abandoned = mRunning.removeFirst();
                    abandoned.mReadyHosts = null;
                    abandoned.mScheduled = false;
                }
            }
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
