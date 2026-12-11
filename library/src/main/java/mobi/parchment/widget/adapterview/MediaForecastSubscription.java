// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewTreeObserver;
import androidx.annotation.RestrictTo;
import java.util.ArrayList;
import java.util.Objects;

/** A main-thread observation of upcoming media. Closing cancels outstanding speculative work. */
public final class MediaForecastSubscription implements AutoCloseable {
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface Source {
        void start(MediaForecastSubscription subscription);

        void stop();

        Object adapter();

        boolean collect(int physicalDirection, MediaForecastSubscription sink);
    }

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final Watch mWatch = new Watch(this);
    private final ArrayList<MediaTarget> mActive = new ArrayList<>(2);
    private final ArrayList<MediaTarget> mNext = new ArrayList<>(2);
    private View mHost;
    private Source mSource;
    private OnUpcomingMediaListener mListener;
    private Object mAdapter;
    private ViewTreeObserver mTree;
    private int mDirection;
    private boolean mQueued;
    private long mRevision;

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static MediaForecastSubscription observe(
            final View host, final Source source, final OnUpcomingMediaListener listener) {
        return new MediaForecastSubscription(host, source, Objects.requireNonNull(listener));
    }

    private MediaForecastSubscription(
            final View host, final Source source, final OnUpcomingMediaListener listener) {
        mHost = host;
        mSource = source;
        mListener = listener;
        host.addOnAttachStateChangeListener(mWatch);
        if (host.isAttachedToWindow()) attach();
    }

    private void attach() {
        mTree = mHost.getViewTreeObserver();
        mTree.addOnGlobalLayoutListener(mWatch);
        mSource.start(this);
        changed(0);
    }

    private void detach() {
        mRevision++;
        if (mTree != null && mTree.isAlive()) mTree.removeOnGlobalLayoutListener(mWatch);
        mTree = null;
        mMain.removeCallbacks(mWatch);
        mQueued = false;
        mSource.stop();
        mAdapter = null;
        cancelAll();
    }

    @Override
    public void close() {
        final View host = mHost;
        if (host == null) return;
        mHost = null;
        host.removeOnAttachStateChangeListener(mWatch);
        detach();
        mSource = null;
        mListener = null;
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public void changed(final int physicalDirection) {
        mRevision++;
        if (physicalDirection != 0) mDirection = physicalDirection > 0 ? 1 : -1;
        if (mQueued || mTree == null) return;
        mQueued = true;
        mMain.post(mWatch);
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public void offer(final int position, final long id, final int width, final int height) {
        if (mNext.size() == 2) return;
        for (final MediaTarget target : mNext) if (target.getItemId() == id) return;
        for (final MediaTarget target : mActive) {
            if (target.matches(id, position, width, height)) {
                mNext.add(target);
                return;
            }
        }
        mNext.add(new MediaTarget(id, position, width, height));
    }

    private void update() {
        mQueued = false;
        if (mTree == null) return;
        final long revision = mRevision;
        final Object adapter = mSource.adapter();
        if (mAdapter != adapter) {
            mAdapter = adapter;
            cancelAll();
        }
        if (revision != mRevision) return;
        mNext.clear();
        if (adapter != null && !mSource.collect(mDirection, this)) mNext.clear();
        if (revision != mRevision) return;
        for (int i = mActive.size() - 1; i >= 0; i--) {
            if (!mNext.contains(mActive.get(i))) mListener.onMediaCancelled(mActive.remove(i));
            if (revision != mRevision) return;
        }
        for (final MediaTarget next : mNext) {
            if (mActive.contains(next)) continue;
            mActive.add(next);
            mListener.onMediaRequested(next);
            if (revision != mRevision) return;
        }
    }

    private void cancelAll() {
        while (!mActive.isEmpty()) {
            final MediaTarget previous = mActive.remove(mActive.size() - 1);
            mListener.onMediaCancelled(previous);
        }
    }

    private static final class Watch
            implements Runnable,
                    View.OnAttachStateChangeListener,
                    ViewTreeObserver.OnGlobalLayoutListener {
        private final MediaForecastSubscription mOwner;

        Watch(final MediaForecastSubscription owner) {
            mOwner = owner;
        }

        @Override
        public void onGlobalLayout() {
            mOwner.changed(0);
        }

        @Override
        public void onViewAttachedToWindow(final View view) {
            mOwner.attach();
        }

        @Override
        public void onViewDetachedFromWindow(final View view) {
            mOwner.detach();
        }

        @Override
        public void run() {
            mOwner.update();
        }
    }
}
