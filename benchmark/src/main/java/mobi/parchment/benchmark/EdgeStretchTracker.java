// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.view.View;
import android.widget.EdgeEffect;
import androidx.recyclerview.widget.RecyclerView;

final class EdgeStretchTracker {
    private boolean mSupported = true;
    private int mPullCount;
    private boolean mFirstPullAtStart;
    private int mReleaseCount;
    private int mAbsorbCount;
    private float mMaxPullDistance;

    void markUnsupported() {
        mSupported = false;
    }

    boolean isSupported() {
        return mSupported;
    }

    int pullCount() {
        return mPullCount;
    }

    boolean firstPullAtStart() {
        return mFirstPullAtStart;
    }

    int releaseCount() {
        return mReleaseCount;
    }

    int absorbCount() {
        return mAbsorbCount;
    }

    float maxPullDistance() {
        return mMaxPullDistance;
    }

    void resetCounts() {
        mPullCount = 0;
        mFirstPullAtStart = false;
        mReleaseCount = 0;
        mAbsorbCount = 0;
        mMaxPullDistance = 0f;
    }

    private void onPullRecorded(final boolean atStart, final float deltaDistance) {
        final float positiveDelta = Math.abs(deltaDistance);
        if (positiveDelta > 0f) {
            if (mPullCount == 0) mFirstPullAtStart = atStart;
            mPullCount++;
            if (positiveDelta > mMaxPullDistance) {
                mMaxPullDistance = positiveDelta;
            }
        }
    }

    void onReleaseRecorded() {
        mReleaseCount++;
    }

    void onAbsorbRecorded() {
        mAbsorbCount++;
    }

    EdgeEffect createEffect(final Context context, final boolean atStart) {
        return new TrackingEdgeEffect(context, this, atStart);
    }

    static final class TrackingEdgeEffect extends EdgeEffect {
        private final EdgeStretchTracker mTracker;
        private final boolean mAtStart;
        private boolean mDispatchingDistance;

        TrackingEdgeEffect(
                final Context context, final EdgeStretchTracker tracker, final boolean atStart) {
            super(context);
            mTracker = tracker;
            mAtStart = atStart;
        }

        @Override
        public void onPull(final float deltaDistance, final float displacement) {
            // The one-argument overload delegates here. onPullDistance can also delegate
            // here when animations are enabled, after we have counted the request.
            if (!mDispatchingDistance) mTracker.onPullRecorded(mAtStart, deltaDistance);
            super.onPull(deltaDistance, displacement);
        }

        @Override
        public float onPullDistance(final float deltaDistance, final float displacement) {
            mTracker.onPullRecorded(mAtStart, deltaDistance);
            mDispatchingDistance = true;
            try {
                return super.onPullDistance(deltaDistance, displacement);
            } finally {
                mDispatchingDistance = false;
            }
        }

        @Override
        public void onRelease() {
            mTracker.onReleaseRecorded();
            super.onRelease();
        }

        @Override
        public void onAbsorb(final int velocity) {
            mTracker.onAbsorbRecorded();
            super.onAbsorb(velocity);
        }
    }

    static final class RecyclerEdgeFactory extends RecyclerView.EdgeEffectFactory {
        private final EdgeStretchTracker mTracker;

        RecyclerEdgeFactory(final EdgeStretchTracker tracker) {
            mTracker = tracker;
        }

        @Override
        protected EdgeEffect createEdgeEffect(final RecyclerView view, final int direction) {
            final int start =
                    view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                            ? DIRECTION_RIGHT
                            : DIRECTION_LEFT;
            return mTracker.createEffect(view.getContext(), direction == start);
        }
    }
}
