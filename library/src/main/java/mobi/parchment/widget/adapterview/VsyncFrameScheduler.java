// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Build;
import android.view.Choreographer;
import androidx.annotation.RequiresApi;
import java.util.Objects;

/**
 * Unified nanosecond VSYNC frame scheduler backed by {@link Choreographer.VsyncCallback} on API 33+
 * and {@link Choreographer.FrameCallback} on API 21–32 with zero steady-state allocations.
 */
final class VsyncFrameScheduler {
    interface FrameListener {
        void onVsyncFrame(long presentationTimeNanos, long frameTimeNanos, long deadlineNanos);
    }

    private interface CallbackAdapter {
        void post(Choreographer choreographer);

        void remove(Choreographer choreographer);
    }

    private final FrameListener mListener;
    private final CallbackAdapter mAdapter;
    private boolean mScheduled;
    private long mLastFrameTimeNanos;
    private long mLastPresentationTimeNanos;
    private long mLastDeadlineNanos;

    VsyncFrameScheduler(final FrameListener listener) {
        mListener = Objects.requireNonNull(listener, "listener");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            mAdapter = createVsyncAdapter();
        } else {
            mAdapter = new LegacyFrameCallbackAdapter(this);
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private CallbackAdapter createVsyncAdapter() {
        return new VsyncCallbackAdapter(this);
    }

    boolean requestFrame() {
        if (mScheduled) {
            return false;
        }
        mScheduled = true;
        mAdapter.post(Choreographer.getInstance());
        return true;
    }

    void cancel() {
        if (!mScheduled) {
            return;
        }
        mScheduled = false;
        mAdapter.remove(Choreographer.getInstance());
    }

    boolean isScheduled() {
        return mScheduled;
    }

    boolean usesVsyncCallback() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
    }

    long lastFrameTimeNanos() {
        return mLastFrameTimeNanos;
    }

    long lastPresentationTimeNanos() {
        return mLastPresentationTimeNanos;
    }

    long lastDeadlineNanos() {
        return mLastDeadlineNanos;
    }

    void dispatchFrameForTest(
            final long presentationTimeNanos, final long frameTimeNanos, final long deadlineNanos) {
        if (mScheduled) {
            mScheduled = false;
            mAdapter.remove(Choreographer.getInstance());
        }
        final long effectivePresentation =
                (presentationTimeNanos > 0L && presentationTimeNanos >= frameTimeNanos)
                        ? presentationTimeNanos
                        : frameTimeNanos;
        final long effectiveDeadline = deadlineNanos > 0L ? deadlineNanos : 0L;
        mLastPresentationTimeNanos = effectivePresentation;
        mLastFrameTimeNanos = frameTimeNanos;
        mLastDeadlineNanos = effectiveDeadline;
        mListener.onVsyncFrame(effectivePresentation, frameTimeNanos, effectiveDeadline);
    }

    private void onFrameDispatched(
            final long presentationTimeNanos, final long frameTimeNanos, final long deadlineNanos) {
        if (!mScheduled) {
            return;
        }
        mScheduled = false;
        mLastPresentationTimeNanos = presentationTimeNanos;
        mLastFrameTimeNanos = frameTimeNanos;
        mLastDeadlineNanos = deadlineNanos;
        mListener.onVsyncFrame(presentationTimeNanos, frameTimeNanos, deadlineNanos);
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static final class VsyncCallbackAdapter
            implements CallbackAdapter, Choreographer.VsyncCallback {
        private final VsyncFrameScheduler mOwner;

        VsyncCallbackAdapter(final VsyncFrameScheduler owner) {
            mOwner = owner;
        }

        @Override
        public void post(final Choreographer choreographer) {
            choreographer.postVsyncCallback(this);
        }

        @Override
        public void remove(final Choreographer choreographer) {
            choreographer.removeVsyncCallback(this);
        }

        @Override
        public void onVsync(final Choreographer.FrameData data) {
            final long frameTimeNanos = data.getFrameTimeNanos();
            final Choreographer.FrameTimeline preferred = data.getPreferredFrameTimeline();
            final long expectedPresentation =
                    preferred != null ? preferred.getExpectedPresentationTimeNanos() : 0L;
            final long presentationTimeNanos =
                    (expectedPresentation > 0L && expectedPresentation >= frameTimeNanos)
                            ? expectedPresentation
                            : frameTimeNanos;
            final long rawDeadline = preferred != null ? preferred.getDeadlineNanos() : 0L;
            final long deadlineNanos = rawDeadline > 0L ? rawDeadline : 0L;
            mOwner.onFrameDispatched(presentationTimeNanos, frameTimeNanos, deadlineNanos);
        }
    }

    private static final class LegacyFrameCallbackAdapter
            implements CallbackAdapter, Choreographer.FrameCallback {
        private final VsyncFrameScheduler mOwner;

        LegacyFrameCallbackAdapter(final VsyncFrameScheduler owner) {
            mOwner = owner;
        }

        @Override
        public void post(final Choreographer choreographer) {
            choreographer.postFrameCallback(this);
        }

        @Override
        public void remove(final Choreographer choreographer) {
            choreographer.removeFrameCallback(this);
        }

        @Override
        public void doFrame(final long frameTimeNanos) {
            mOwner.onFrameDispatched(frameTimeNanos, frameTimeNanos, 0L);
        }
    }
}
