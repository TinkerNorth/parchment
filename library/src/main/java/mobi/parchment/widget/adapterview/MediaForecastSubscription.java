// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewTreeObserver;
import java.util.ArrayList;
import java.util.Objects;

/** A main-thread observation of upcoming media. Closing cancels outstanding speculative work. */
public final class MediaForecastSubscription implements AutoCloseable {
    interface Source {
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

    static MediaForecastSubscription observe(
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
        if (mHost == null) return;
        final ViewTreeObserver tree = mHost.getViewTreeObserver();
        if (tree != mTree) {
            final boolean start = mTree == null;
            if (mTree != null) {
                final ViewTreeObserver old = mTree.isAlive() ? mTree : tree;
                if (old != null && old.isAlive()) old.removeOnGlobalLayoutListener(mWatch);
            }
            mTree = tree;
            if (tree != null && tree.isAlive()) tree.addOnGlobalLayoutListener(mWatch);
            if (start) mSource.start(this);
        }
        changed(0);
    }

    private void detach() {
        detach(mHost);
    }

    private void detach(final View host) {
        mRevision++;
        mMain.removeCallbacks(mWatch);
        mQueued = false;
        if (mTree == null) return;
        final ViewTreeObserver observer =
                mTree.isAlive() ? mTree : host != null ? host.getViewTreeObserver() : null;
        if (observer != null && observer.isAlive()) {
            observer.removeOnGlobalLayoutListener(mWatch);
        }
        mTree = null;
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
        detach(host);
        mSource = null;
        mListener = null;
    }

    void changed(final int physicalDirection) {
        mRevision++;
        if (physicalDirection != 0) mDirection = physicalDirection > 0 ? 1 : -1;
        if (mQueued || mTree == null) return;
        mQueued = true;
        mMain.post(mWatch);
    }

    void offer(final int position, final long id, final int width, final int height) {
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
        if (!mHost.isAttachedToWindow()) {
            detach();
            return;
        }
        final long revision = mRevision;
        collect(revision, mSource.adapter());
    }

    private void collect(final long revision, final Object adapter) {
        if (revision != mRevision) return;
        if (mAdapter != adapter) {
            mAdapter = adapter;
            if (!mActive.isEmpty()) {
                changed(0);
                cancelAll();
                return;
            }
        }
        mNext.clear();
        if (adapter != null && !mSource.collect(mDirection, this)) mNext.clear();
        publishNext(revision);
    }

    private void publishNext(final long revision) {
        if (revision != mRevision) return;
        for (int i = mActive.size() - 1; i >= 0; i--) {
            if (!mNext.contains(mActive.get(i))) {
                final MediaTarget target = mActive.remove(i);
                changed(0);
                mListener.onMediaCancelled(target);
                return;
            }
        }
        for (final MediaTarget next : mNext) {
            if (!mActive.contains(next)) {
                mActive.add(next);
                changed(0);
                mListener.onMediaRequested(next);
                return;
            }
        }
    }

    private void cancelAll() {
        if (mActive.isEmpty()) return;
        final OnUpcomingMediaListener listener = mListener;
        final ArrayList<MediaTarget> cancelled = new ArrayList<>(mActive);
        mActive.clear();
        for (int i = cancelled.size() - 1; i >= 0; i--) listener.onMediaCancelled(cancelled.get(i));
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
