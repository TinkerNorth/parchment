// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.widget.EdgeEffect;
import androidx.recyclerview.widget.RecyclerView;

final class EdgeStretchTracker {
    private boolean mSupported = true;
    private int mPullCount;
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
        mReleaseCount = 0;
        mAbsorbCount = 0;
        mMaxPullDistance = 0f;
    }

    void onPullRecorded(final float deltaDistance) {
        final float positiveDelta = Math.abs(deltaDistance);
        if (positiveDelta > 0f) {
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

    EdgeEffect createEffect(final Context context) {
        return new TrackingEdgeEffect(context, this);
    }

    static final class TrackingEdgeEffect extends EdgeEffect {
        private final EdgeStretchTracker mTracker;

        TrackingEdgeEffect(final Context context, final EdgeStretchTracker tracker) {
            super(context);
            mTracker = tracker;
        }

        @Override
        public void onPull(final float deltaDistance) {
            mTracker.onPullRecorded(deltaDistance);
            super.onPull(deltaDistance);
        }

        @Override
        public void onPull(final float deltaDistance, final float displacement) {
            mTracker.onPullRecorded(deltaDistance);
            super.onPull(deltaDistance, displacement);
        }

        @Override
        public float onPullDistance(final float deltaDistance, final float displacement) {
            mTracker.onPullRecorded(deltaDistance);
            return super.onPullDistance(deltaDistance, displacement);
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
            return mTracker.createEffect(view.getContext());
        }
    }
}
