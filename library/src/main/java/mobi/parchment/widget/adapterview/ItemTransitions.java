// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.util.SparseArray;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

final class ItemTransitions extends AnimatorListenerAdapter
        implements ValueAnimator.AnimatorUpdateListener {
    private static final long DURATION = 200L;
    private static final float CHANGED_ALPHA = 0.45f;
    private final AbstractAdapterView<?, ?> mView;
    private final ValueAnimator mClock = ValueAnimator.ofFloat(0f, 1f);
    private SparseArray<Origin> mOrigins = new SparseArray<>();
    private final List<View> mRemoved = new ArrayList<>();
    private final List<Track> mTracks = new ArrayList<>();
    private boolean mPending;
    private boolean mCanceling;

    ItemTransitions(final AbstractAdapterView<?, ?> view) {
        mView = view;
        mClock.setDuration(DURATION);
        mClock.addUpdateListener(this);
        mClock.addListener(this);
    }

    void beforeUpdate(final AdapterUpdate update) {
        if (!mView.isEnabled() || !mView.isShown() || !mView.isAttachedToWindow()) return;
        if (!mPending) {
            cancel();
            for (int index = 0; index < mView.getChildCount(); index++) {
                final View row = mView.getChildAt(index);
                final int position = mView.getPositionForView(row);
                if (position >= 0) mOrigins.put(position, new Origin(row));
            }
        }
        final SparseArray<Origin> next = new SparseArray<>(mOrigins.size());
        for (int index = 0; index < mOrigins.size(); index++) {
            final Origin origin = mOrigins.valueAt(index);
            final int target = update.mapPosition(mOrigins.keyAt(index));
            if (target >= 0) {
                origin.mChanged |= update.payloadAt(target) != AdapterUpdate.UNCHANGED;
                next.put(target, origin);
            } else if (origin.mRow.getParent() == mView && visible(origin.mRow)) {
                mRemoved.add(origin.mRow);
            }
        }
        mOrigins = next;
        mPending = true;
    }

    private boolean visible(final View row) {
        return row.getLeft() < mView.getWidth()
                && row.getRight() > 0
                && row.getTop() < mView.getHeight()
                && row.getBottom() > 0;
    }

    boolean removed(final View row) {
        releaseTrack(row);
        if (!mRemoved.remove(row)) return false;
        mView.getOverlay().add(row);
        mTracks.add(new Track(row, 0, 0, 1, 0, true));
        return true;
    }

    void beforeAttach(final View row) {
        releaseTrack(row);
    }

    boolean isAnimating(final View row) {
        if (row == null || mTracks.isEmpty()) return false;
        for (int index = 0; index < mTracks.size(); index++) {
            if (mTracks.get(index).mRow == row) return true;
        }
        return false;
    }

    void releaseTrack(final View row) {
        for (int index = mTracks.size() - 1; index >= 0; index--) {
            final Track track = mTracks.get(index);
            if (track.mRow != row) continue;
            mTracks.remove(index);
            release(track);
            return;
        }
    }

    void finishWhenLaidOut() {
        if (!mPending) return;
        mPending = false;
        for (int index = 0; index < mView.getChildCount(); index++) {
            final View row = mView.getChildAt(index);
            final int position = mView.getPositionForView(row);
            final ChildTransformArbiter arbiter = mView.transformArbiter();
            if (arbiter.activeLeaseOwner(
                            row,
                            ChildTransformArbiter.PROP_TRANSLATION
                                    | ChildTransformArbiter.PROP_ALPHA)
                    != ChildTransformArbiter.OWNER_NONE) continue;
            final Origin origin = mOrigins.get(position);
            final int dx = origin == null ? 0 : origin.mLeft - row.getLeft();
            final int dy = origin == null ? 0 : origin.mTop - row.getTop();
            final float alpha = origin == null ? 0f : origin.mChanged ? CHANGED_ALPHA : 1f;
            if (dx != 0 || dy != 0 || alpha != 1f)
                mTracks.add(new Track(row, dx, dy, alpha, 1f, false));
        }
        mOrigins.clear();
        mRemoved.clear();
        if (mTracks.isEmpty()) return;
        draw(0);
        mClock.start();
    }

    @Override
    public void onAnimationUpdate(final ValueAnimator clock) {
        draw(clock.getAnimatedFraction());
    }

    private void draw(final float fraction) {
        for (int index = 0; index < mTracks.size(); index++) mTracks.get(index).apply(fraction);
    }

    @Override
    public void onAnimationEnd(final Animator animation) {
        final boolean hadTracks = !mTracks.isEmpty();
        clearTracks();
        if (hadTracks && !mCanceling) {
            mView.onItemTransitionsEnded();
        }
    }

    void cancel() {
        mPending = false;
        mOrigins.clear();
        mRemoved.clear();
        mCanceling = true;
        try {
            mClock.cancel();
            clearTracks();
        } finally {
            mCanceling = false;
        }
    }

    private void clearTracks() {
        while (!mTracks.isEmpty()) {
            final Track track = mTracks.remove(mTracks.size() - 1);
            release(track);
        }
    }

    private void release(final Track track) {
        track.restore();
        if (track.mGhost) mView.getOverlay().remove(track.mRow);
    }

    private static final class Origin {
        private final View mRow;
        private final int mLeft, mTop;
        private boolean mChanged;

        Origin(final View row) {
            mRow = row;
            mLeft = row.getLeft();
            mTop = row.getTop();
        }
    }

    private static final class Track {
        private final View mRow;
        private final int mDx, mDy;
        private final float mX, mY, mAlpha, mStart, mEnd;
        private final boolean mGhost;

        Track(
                final View row,
                final int dx,
                final int dy,
                final float start,
                final float end,
                final boolean ghost) {
            mRow = row;
            mDx = dx;
            mDy = dy;
            mStart = start;
            mEnd = end;
            mGhost = ghost;
            mX = row.getTranslationX();
            mY = row.getTranslationY();
            mAlpha = row.getAlpha();
        }

        void apply(final float fraction) {
            final float remaining = 1f - fraction;
            if (mDx != 0) mRow.setTranslationX(mX + mDx * remaining);
            if (mDy != 0) mRow.setTranslationY(mY + mDy * remaining);
            if (mStart != mEnd) mRow.setAlpha(mAlpha * (mStart * remaining + mEnd * fraction));
        }

        void restore() {
            if (mDx != 0) mRow.setTranslationX(mX);
            if (mDy != 0) mRow.setTranslationY(mY);
            if (mStart != mEnd) mRow.setAlpha(mAlpha);
        }
    }
}
