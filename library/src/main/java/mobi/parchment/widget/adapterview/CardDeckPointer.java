// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.MotionEvent;
import android.view.VelocityTracker;

/** Tracks one drag across pointer changes without carrying velocity between fingers. */
final class CardDeckPointer {
    private static final long STATIONARY_RELEASE_DECAY_MS = 100L;

    private VelocityTracker mTracker;
    private long mLastTime;
    private float mLastX, mLastY;
    int mId = MotionEvent.INVALID_POINTER_ID;
    float mDownX, mDownY, mVelocityX, mVelocityY;

    void begin(final MotionEvent event, final float dx, final float dy) {
        select(event, 0, dx, dy);
        if (mTracker == null) mTracker = VelocityTracker.obtain();
        mTracker.addMovement(event);
    }

    void select(final MotionEvent event, final int index, final float dx, final float dy) {
        mId = event.getPointerId(index);
        mLastX = event.getX(index);
        mLastY = event.getY(index);
        mDownX = mLastX - dx;
        mDownY = mLastY - dy;
        mLastTime = event.getEventTime();
        mVelocityX = mVelocityY = 0f;
        if (mTracker != null) mTracker.clear();
    }

    void move(final MotionEvent event, final float x, final float y) {
        mTracker.addMovement(event);
        final long now = event.getEventTime();
        final long elapsed = now - mLastTime;
        if (elapsed > 0L) {
            mVelocityX = ((x - mLastX) * 1000f) / elapsed;
            mVelocityY = ((y - mLastY) * 1000f) / elapsed;
        }
        mLastX = x;
        mLastY = y;
        mLastTime = now;
    }

    void finish(final MotionEvent event, final CardDeckStateMachine state) {
        final int index = event.findPointerIndex(mId);
        if (index >= 0) {
            final float x = event.getX(index);
            final float y = event.getY(index);
            if (x != mLastX || y != mLastY) move(event, x, y);
            state.mCurrentDx = x - mDownX;
            state.mCurrentDy = y - mDownY;
        }
        // Android need not emit moves during a hold. Both velocity sources then describe an old
        // fling.
        if (event.getEventTime() - mLastTime > STATIONARY_RELEASE_DECAY_MS) {
            clear();
            return;
        }
        mTracker.computeCurrentVelocity(1000);
        mVelocityX =
                state.resolveReleaseVelocity(
                        state.mCurrentDx, mTracker.getXVelocity(mId), mVelocityX);
        mVelocityY =
                state.resolveReleaseVelocity(
                        state.mCurrentDy, mTracker.getYVelocity(mId), mVelocityY);
        recycle();
    }

    void clear() {
        if (mTracker != null) recycle();
        mId = MotionEvent.INVALID_POINTER_ID;
        mVelocityX = mVelocityY = 0f;
    }

    private void recycle() {
        mTracker.recycle();
        mTracker = null;
    }
}
