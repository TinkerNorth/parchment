// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LongSparseArray;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import java.util.ArrayDeque;
import java.util.Objects;

/** A main-thread observation of continuous tile visibility. Close to end the observation. */
public final class TileExposureSubscription implements AutoCloseable {
    interface Source {
        Object adapter();

        long revision();

        boolean ready();

        View pinned();

        int position(View child);

        Long stableId(View child);

        default boolean supportsPrimitiveStableIds() {
            return false;
        }

        default boolean hasStableIds() {
            return false;
        }

        default boolean hasStableId(final View child) {
            return hasStableIds();
        }

        default long stableIdValue(final View child) {
            final Long id = stableId(child);
            return id == null ? 0L : id.longValue();
        }

        View content(View child);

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
    private final LongSparseArray<Visit> mStableVisits = new LongSparseArray<>();
    private final SparseArray<Visit> mPositionalVisits = new SparseArray<>();
    private final ArrayDeque<Transition> mChanges = new ArrayDeque<>();
    private Object mAdapter;
    private long mRevision;
    private long mPass;
    private long mWake = -1;
    private ViewTreeObserver mTree;

    static TileExposureSubscription observe(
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
        if (mHost == null) return;
        final ViewTreeObserver tree = mHost.getViewTreeObserver();
        if (tree != mTree) {
            if (mTree != null) {
                final ViewTreeObserver old = mTree.isAlive() ? mTree : tree;
                if (old != null && old.isAlive()) {
                    old.removeOnPreDrawListener(mWatch);
                    old.removeOnGlobalLayoutListener(mWatch);
                }
            }
            mTree = tree;
            if (tree != null && tree.isAlive()) {
                tree.addOnPreDrawListener(mWatch);
                tree.addOnGlobalLayoutListener(mWatch);
            }
        }
        wakeAt(SystemClock.uptimeMillis());
    }

    private void detach() {
        detach(mHost);
    }

    private void detach(final ViewGroup host) {
        final ViewTreeObserver observer =
                mTree != null && mTree.isAlive()
                        ? mTree
                        : host != null ? host.getViewTreeObserver() : null;
        if (observer != null && observer.isAlive()) {
            observer.removeOnPreDrawListener(mWatch);
            observer.removeOnGlobalLayoutListener(mWatch);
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
        final ViewGroup host = mHost;
        if (host == null) return;
        mHost = null;
        host.removeOnAttachStateChangeListener(mWatch);
        detach(host);
        mMain.removeCallbacks(mDeliver);
        mChanges.clear();
        mListener = null;
        mSource = null;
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
            final boolean primitiveIds = mSource.supportsPrimitiveStableIds();
            final boolean adapterHasStableIds = primitiveIds && mSource.hasStableIds();
            for (int i = 0; i < mHost.getChildCount(); i++) {
                final View row = mHost.getChildAt(i);
                final int position = mSource.position(row);
                if (position < 0) continue;
                final View content = mSource.content(row);
                if (content == null || !mGeometry.measure(mHost, content)) continue;
                final double fraction = mGeometry.fraction(row == heading);
                if (fraction <= 0) continue;
                final boolean hasStable;
                final long stableKey;
                if (primitiveIds) {
                    hasStable = adapterHasStableIds && mSource.hasStableId(row);
                    stableKey = hasStable ? mSource.stableIdValue(row) : 0L;
                } else {
                    final Long id = mSource.stableId(row);
                    hasStable = id != null;
                    stableKey = hasStable ? id.longValue() : 0L;
                }
                Visit visit;
                if (hasStable) {
                    visit = mStableVisits.get(stableKey);
                    if (visit == null) {
                        if (fraction < mThreshold) continue;
                        visit = new Visit(true, stableKey);
                        mStableVisits.put(stableKey, visit);
                    }
                } else {
                    visit = mPositionalVisits.get(position);
                    if (visit == null) {
                        if (fraction < mThreshold) continue;
                        visit = new Visit(false, 0L);
                        mPositionalVisits.put(position, visit);
                    }
                }
                if (visit.mPass != mPass || fraction > visit.mFraction)
                    visit.record(mPass, position, mGeometry.bounds(), fraction);
            }
        }
        finishPass(SystemClock.uptimeMillis());
    }

    private void finishPass(final long now) {
        long next = -1;
        for (int i = mStableVisits.size() - 1; i >= 0; i--) {
            final Visit visit = mStableVisits.valueAt(i);
            if (visit.mPass != mPass || visit.mFraction < mThreshold) {
                if (visit.mPass != mPass) visit.hide();
                if (visit.mEntered) enqueue(visit, false);
                mStableVisits.removeAt(i);
                continue;
            }
            next = settleVisit(visit, now, next);
        }
        for (int i = mPositionalVisits.size() - 1; i >= 0; i--) {
            final Visit visit = mPositionalVisits.valueAt(i);
            if (visit.mPass != mPass || visit.mFraction < mThreshold) {
                if (visit.mPass != mPass) visit.hide();
                if (visit.mEntered) enqueue(visit, false);
                mPositionalVisits.removeAt(i);
                continue;
            }
            next = settleVisit(visit, now, next);
        }
        wakeAt(next);
    }

    private long settleVisit(final Visit visit, final long now, final long next) {
        if (visit.mEntered) return next;
        if (visit.mSince < 0) visit.mSince = now;
        final long remaining = mDwell - (now - visit.mSince);
        if (remaining <= 0) {
            visit.mEntered = true;
            enqueue(visit, true);
            return next;
        }
        final long due = now + Math.min(remaining, Long.MAX_VALUE - now);
        return next < 0 || due < next ? due : next;
    }

    private void clearVisits() {
        for (int i = 0; i < mStableVisits.size(); i++) exitHidden(mStableVisits.valueAt(i));
        mStableVisits.clear();
        clearPositionalVisits();
    }

    private void clearPositionalVisits() {
        for (int i = 0; i < mPositionalVisits.size(); i++) {
            exitHidden(mPositionalVisits.valueAt(i));
        }
        mPositionalVisits.clear();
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
                                visit.mPosition,
                                visit.mHasId ? Long.valueOf(visit.mId) : null,
                                visit.mBounds,
                                visit.mFraction),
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
        private final boolean mHasId;
        private final long mId;
        private final Rect mBounds = new Rect();
        private long mSince = -1;
        private long mPass;
        private boolean mEntered;
        private int mPosition;
        private double mFraction;

        Visit(final boolean hasId, final long id) {
            mHasId = hasId;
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
