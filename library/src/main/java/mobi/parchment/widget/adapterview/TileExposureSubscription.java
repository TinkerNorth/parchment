// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LongSparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import androidx.annotation.RestrictTo;
import java.util.ArrayDeque;
import java.util.Objects;

/** A main-thread observation of continuous tile visibility. Close to end the observation. */
public final class TileExposureSubscription implements AutoCloseable {
    /**
     * Host adapter bridge supplying child positions, identities, and readiness to exposure
     * tracking.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface Source {
        /**
         * Returns the host's current adapter instance.
         *
         * @return current adapter, or {@code null}
         */
        Object adapter();

        /**
         * Returns a monotonic revision incremented when adapter contents change.
         *
         * @return data revision counter
         */
        long revision();

        /**
         * Returns whether child geometry is committed and safe to measure.
         *
         * @return {@code true} when layout is settled
         */
        boolean ready();

        /**
         * Returns the currently pinned header view overlapping content, if any.
         *
         * @return pinned header view, or {@code null}
         */
        View pinned();

        /**
         * Returns the adapter position represented by {@code child}.
         *
         * @param child attached host child view
         * @return adapter position, or a negative value when unbound
         */
        int position(View child);

        /**
         * Returns the stable ID for {@code child}, or {@code null} for positional adapters.
         *
         * @param child attached host child view
         * @return stable item ID, or {@code null}
         */
        Long stableId(View child);

        /**
         * Returns the view whose bounds represent the tile's visible content.
         *
         * @param child attached host child view
         * @return content view to measure, or {@code null}
         */
        View content(View child);

        /** Releases any adapter observers registered by this source. */
        void release();
    }

    private ViewGroup mHost;
    private Source mSource;
    private OnTileExposureListener mListener;
    private final double mThreshold;
    private final long mDwell;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final Watch mWatch = new Watch(this);
    private final Deliver mDeliver = new Deliver(this);
    private final TileClipping mGeometry = new TileClipping();
    private final LongSparseArray<Visit> mVisits = new LongSparseArray<>();
    private final ArrayDeque<Transition> mChanges = new ArrayDeque<>();
    private Object mAdapter;
    private long mRevision;
    private long mPass;
    private long mWake = -1;
    private ViewTreeObserver mTree;

    /**
     * Starts observing continuous geometric tile exposure on {@code host}.
     *
     * @param host collection view being observed
     * @param source host-specific adapter and geometry bridge
     * @param minimumFraction visible area threshold in {@code [0, 1]}
     * @param dwellMillis nonnegative continuous exposure duration in milliseconds
     * @param listener callback notified on enter and exit transitions
     * @return closeable exposure subscription
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static TileExposureSubscription observe(
            final ViewGroup host,
            final Source source,
            final double minimumFraction,
            final long dwellMillis,
            final OnTileExposureListener listener) {
        if (!(minimumFraction >= 0 && minimumFraction <= 1))
            throw new IllegalArgumentException("Visible fraction must be between 0 and 1");
        if (dwellMillis < 0) throw new IllegalArgumentException("Dwell time must be nonnegative");
        return new TileExposureSubscription(
                host, source, minimumFraction, dwellMillis, Objects.requireNonNull(listener));
    }

    private TileExposureSubscription(
            final ViewGroup host,
            final Source source,
            final double threshold,
            final long dwell,
            final OnTileExposureListener listener) {
        mHost = host;
        mSource = source;
        mThreshold = threshold;
        mDwell = dwell;
        mListener = listener;
        host.addOnAttachStateChangeListener(mWatch);
        if (host.isAttachedToWindow()) attach();
    }

    private void attach() {
        mTree = mHost.getViewTreeObserver();
        mTree.addOnPreDrawListener(mWatch);
        mTree.addOnGlobalLayoutListener(mWatch);
        wakeAt(SystemClock.uptimeMillis());
    }

    private void detach() {
        if (mTree != null && mTree.isAlive()) {
            mTree.removeOnPreDrawListener(mWatch);
            mTree.removeOnGlobalLayoutListener(mWatch);
        }
        mTree = null;
        wakeAt(-1);
        clearVisits();
        mAdapter = null;
        mSource.release();
    }

    /**
     * Discards pending dwell timers and queued transitions. Calling close more than once is safe.
     */
    @Override
    public void close() {
        if (mHost == null) return;
        mHost.removeOnAttachStateChangeListener(mWatch);
        detach();
        mMain.removeCallbacks(mDeliver);
        mChanges.clear();
        mListener = null;
        mSource = null;
        mHost = null;
    }

    private void sample() {
        if (mTree == null) return;
        final Object adapter = mSource.adapter();
        final long revision = mSource.revision();
        if (adapter != mAdapter) clearVisits();
        else if (revision != mRevision) clearPositionalVisits();
        mAdapter = adapter;
        mRevision = revision;
        if (!mHost.isShown() || mHost.getWindowVisibility() != View.VISIBLE) {
            clearVisits();
            wakeAt(-1);
            return;
        }
        if (!mSource.ready()) return;
        mPass++;
        final View heading = mSource.pinned();
        if (adapter != null && mGeometry.viewport(mHost, heading)) {
            for (int i = 0; i < mHost.getChildCount(); i++) {
                final View row = mHost.getChildAt(i);
                final int position = mSource.position(row);
                if (position < 0) continue;
                final View content = mSource.content(row);
                if (content == null || !mGeometry.measure(mHost, content)) continue;
                final double fraction = mGeometry.fraction(row == heading);
                if (fraction <= 0) continue;
                final Long id = mSource.stableId(row);
                final long key = id == null ? position : id.longValue();
                Visit visit = mVisits.get(key);
                if (visit == null) {
                    if (fraction < mThreshold) continue;
                    visit = new Visit(id);
                    mVisits.put(key, visit);
                }
                if (visit.mPass != mPass || fraction > visit.mFraction)
                    visit.record(mPass, position, mGeometry.bounds(), fraction);
            }
        }
        finishPass(SystemClock.uptimeMillis());
    }

    private void finishPass(final long now) {
        long next = -1;
        for (int i = mVisits.size() - 1; i >= 0; i--) {
            final Visit visit = mVisits.valueAt(i);
            if (visit.mPass != mPass || visit.mFraction < mThreshold) {
                if (visit.mPass != mPass) visit.hide();
                if (visit.mEntered) enqueue(visit, false);
                mVisits.removeAt(i);
                continue;
            }
            if (visit.mEntered) continue;
            if (visit.mSince < 0) visit.mSince = now;
            final long remaining = mDwell - (now - visit.mSince);
            if (remaining <= 0) {
                visit.mEntered = true;
                enqueue(visit, true);
            } else {
                final long due = now + Math.min(remaining, Long.MAX_VALUE - now);
                if (next < 0 || due < next) next = due;
            }
        }
        wakeAt(next);
    }

    private void clearVisits() {
        for (int i = 0; i < mVisits.size(); i++) exitHidden(mVisits.valueAt(i));
        mVisits.clear();
    }

    private void clearPositionalVisits() {
        for (int i = mVisits.size() - 1; i >= 0; i--) {
            final Visit visit = mVisits.valueAt(i);
            if (visit.mId != null) continue;
            exitHidden(visit);
            mVisits.removeAt(i);
        }
    }

    private void exitHidden(final Visit visit) {
        if (!visit.mEntered) return;
        visit.hide();
        enqueue(visit, false);
    }

    private void wakeAt(final long time) {
        if (time == mWake) return;
        if (mWake >= 0) mMain.removeCallbacks(mWatch);
        mWake = time;
        if (time >= 0) mMain.postAtTime(mWatch, time);
    }

    private void enqueue(final Visit visit, final boolean entered) {
        if (mChanges.isEmpty()) mMain.post(mDeliver);
        mChanges.addLast(
                new Transition(
                        new TileExposure(
                                visit.mPosition, visit.mId, visit.mBounds, visit.mFraction),
                        entered));
    }

    private static final class Watch
            implements Runnable,
                    View.OnAttachStateChangeListener,
                    ViewTreeObserver.OnPreDrawListener,
                    ViewTreeObserver.OnGlobalLayoutListener {
        private final TileExposureSubscription mOwner;

        Watch(final TileExposureSubscription owner) {
            mOwner = owner;
        }

        @Override
        public void run() {
            mOwner.mWake = -1;
            mOwner.sample();
        }

        @Override
        public void onGlobalLayout() {
            mOwner.sample();
        }

        @Override
        public boolean onPreDraw() {
            mOwner.sample();
            return true;
        }

        @Override
        public void onViewAttachedToWindow(final View host) {
            if (mOwner.mHost == host) mOwner.attach();
        }

        @Override
        public void onViewDetachedFromWindow(final View host) {
            if (mOwner.mHost == host) mOwner.detach();
        }
    }

    private static final class Deliver implements Runnable {
        private final TileExposureSubscription mOwner;

        Deliver(final TileExposureSubscription owner) {
            mOwner = owner;
        }

        @Override
        public void run() {
            while (!mOwner.mChanges.isEmpty()) {
                final Transition change = mOwner.mChanges.removeFirst();
                if (change.mEntered) mOwner.mListener.onTileEntered(change.mTile);
                else mOwner.mListener.onTileExited(change.mTile);
            }
        }
    }

    private static final class Transition {
        private final TileExposure mTile;
        private final boolean mEntered;

        Transition(final TileExposure tile, final boolean entered) {
            mTile = tile;
            mEntered = entered;
        }
    }

    private static final class Visit {
        private final Long mId;
        private final Rect mBounds = new Rect();
        private long mSince = -1;
        private long mPass;
        private boolean mEntered;
        private int mPosition;
        private double mFraction;

        Visit(final Long id) {
            mId = id;
        }

        void record(final long pass, final int position, final Rect bounds, final double fraction) {
            mPass = pass;
            mPosition = position;
            mBounds.set(bounds);
            mFraction = fraction;
        }

        void hide() {
            mBounds.setEmpty();
            mFraction = 0;
        }
    }
}
