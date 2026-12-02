// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.MotionEvent;
import android.view.View;

final class NestedDrag {
    private final AbstractAdapterView<?, ?> mView;
    private final boolean mVertical;
    private final int[] mConsumed = new int[2];
    private final int[] mOffset = new int[2];
    private NestedFlingConnection mFlingConnection;
    private NestedFlingConnection mActiveFling;
    private int mFlingGeneration;
    private int mOfferedDistance;
    private int mRemainingDistance;
    private boolean mFlingFrame;
    private boolean mChildStopped;
    private MotionEvent mObservedEvent;
    private int mTouchGeneration;
    private int mWindowX;
    private int mWindowY;

    NestedDrag(final AbstractAdapterView<?, ?> view, final boolean vertical) {
        mView = view;
        mVertical = vertical;
    }

    void start() {
        mWindowX = 0;
        mWindowY = 0;
        mView.startNestedScroll(
                mVertical ? View.SCROLL_AXIS_VERTICAL : View.SCROLL_AXIS_HORIZONTAL);
    }

    boolean observe(final AdapterViewInitializer<?> initializer, final MotionEvent event) {
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN
                || action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_CANCEL) mTouchGeneration++;
        final boolean adjust =
                action != MotionEvent.ACTION_DOWN && (mWindowX != 0 || mWindowY != 0);
        final MotionEvent observed = adjust ? MotionEvent.obtain(event) : event;
        if (adjust) observed.offsetLocation(mWindowX, mWindowY);
        final MotionEvent previous = mObservedEvent;
        mObservedEvent = observed;
        try {
            final int generation = mTouchGeneration;
            final boolean handled = initializer.getGestureDetector().onTouchEvent(observed);
            if (generation != mTouchGeneration) return handled;
            return initializer.getChildTouchListener().finishObservedTouch(observed, handled);
        } finally {
            mObservedEvent = previous;
            if (adjust) observed.recycle();
        }
    }

    boolean isObserving(final MotionEvent event) {
        return event != null && event == mObservedEvent;
    }

    int touchGeneration() {
        return mTouchGeneration;
    }

    int afterPreScroll(final int distance) {
        mConsumed[0] = 0;
        mConsumed[1] = 0;
        mOffset[0] = 0;
        mOffset[1] = 0;
        mView.dispatchNestedPreScroll(
                mVertical ? 0 : distance, mVertical ? distance : 0, mConsumed, mOffset);
        accumulateOffset();
        return distance - mConsumed[mVertical ? 1 : 0];
    }

    void applyDrag(final int distance, final boolean nested) {
        final int gesture = mTouchGeneration;
        final int applied = mView.layoutTouchDrag();
        if (!nested || gesture != mTouchGeneration) return;
        final int consumed = clampConsumption(distance, applied);
        final int remainder = distance - consumed;
        mOffset[0] = 0;
        mOffset[1] = 0;
        mView.dispatchNestedScroll(
                mVertical ? 0 : consumed,
                mVertical ? consumed : 0,
                mVertical ? 0 : remainder,
                mVertical ? remainder : 0,
                mOffset);
        accumulateOffset();
    }

    private void accumulateOffset() {
        mWindowX += mOffset[0];
        mWindowY += mOffset[1];
    }

    void setFlingConnection(final NestedFlingConnection connection) {
        stopFling();
        mFlingConnection = connection;
    }

    boolean startFling() {
        stopFling();
        if (mFlingConnection == null
                || !mView.isNestedScrollingEnabled()
                || !mView.isAttachedToWindow()) return false;
        final int axis = mVertical ? View.SCROLL_AXIS_VERTICAL : View.SCROLL_AXIS_HORIZONTAL;
        final NestedFlingConnection connection = mFlingConnection;
        final int generation = mFlingGeneration;
        if (!connection.start(axis)) return false;
        if (generation != mFlingGeneration) {
            connection.stop();
            return false;
        }
        mActiveFling = connection;
        return true;
    }

    void stopFling() {
        if (mFlingConnection == null) return;
        mFlingGeneration++;
        final NestedFlingConnection active = mActiveFling;
        mActiveFling = null;
        mFlingFrame = false;
        if (active != null) active.stop();
    }

    void beforeFlingLayout(final Animation animation, final AdapterAnimator.State state) {
        if (mActiveFling == null) return;
        if (state != AdapterAnimator.State.flinging) {
            stopFling();
            return;
        }
        final int distance = -animation.getDisplacement();
        if (distance == 0) return;
        final int generation = mFlingGeneration;
        final int taken = mActiveFling.preScroll(distance);
        if (generation != mFlingGeneration) return;
        mOfferedDistance = distance;
        mRemainingDistance = distance - clampConsumption(distance, taken);
        mFlingFrame = true;
        mChildStopped = false;
        animation.setDisplacement(-mRemainingDistance);
    }

    boolean deferFlingStop() {
        if (!mFlingFrame) return false;
        mChildStopped = true;
        return true;
    }

    boolean afterFlingLayout(final int applied) {
        if (!mFlingFrame) return false;
        mFlingFrame = false;
        final int consumed = clampConsumption(mRemainingDistance, -applied);
        final int remainder = mRemainingDistance - consumed;
        final int generation = mFlingGeneration;
        final int taken = mActiveFling.scroll(consumed, remainder);
        if (generation != mFlingGeneration) return false;
        if (remainder != clampConsumption(remainder, taken)) return true;
        return mChildStopped && mOfferedDistance == consumed;
    }

    private static int clampConsumption(final int offered, final int taken) {
        return offered > 0
                ? Math.max(0, Math.min(offered, taken))
                : Math.min(0, Math.max(offered, taken));
    }

    boolean offerFling(final float velocityX, final float velocityY) {
        final float x = mVertical ? 0 : -velocityX;
        final float y = mVertical ? -velocityY : 0;
        if (mView.dispatchNestedPreFling(x, y)) return true;
        final float velocity = mVertical ? y : x;
        final int direction = Float.compare(velocity, 0);
        final boolean childCanFling = mView.canScrollInDirection(direction);
        mView.dispatchNestedFling(x, y, childCanFling);
        return !childCanFling;
    }
}
