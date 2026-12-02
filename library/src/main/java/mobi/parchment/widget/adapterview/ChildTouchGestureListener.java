// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.View.OnLongClickListener;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

public class ChildTouchGestureListener extends AdapterAnimator {

    private NestedDrag mNestedDrag;
    private boolean mCrossAxisDrag;
    private boolean mTouchDragStarted;
    private final OnClickListener mOnClickListener;
    private OnLongClickListener mOnLongClickListener;
    private final int mScaledTouchSlop;
    private View mInitialTouchView;
    private boolean mIsChildConsumingTouch;
    private boolean mIsSingleTapUp;

    public ChildTouchGestureListener(
            final ViewGroup viewGroup,
            final AnimationFrameScheduler frameScheduler,
            final boolean isViewPager,
            final boolean isVertical,
            final OnClickListener onClickListener,
            final OnLongClickListener onLongClickListener,
            final LayoutManagerBridge layoutManagerBridge,
            final ViewConfiguration viewConfiguration,
            final ScrollListenerDispatcher scrollListenerDispatcher) {
        super(
                viewGroup,
                frameScheduler,
                isViewPager,
                isVertical,
                layoutManagerBridge,
                viewConfiguration,
                scrollListenerDispatcher);
        mOnClickListener = onClickListener;
        mOnLongClickListener = onLongClickListener;
        mScaledTouchSlop = viewConfiguration.getScaledTouchSlop();
    }

    void setNestedDrag(final NestedDrag nestedDrag) {
        mNestedDrag = nestedDrag;
    }

    @Override
    public boolean onFling(
            final MotionEvent first,
            final MotionEvent last,
            final float velocityX,
            final float velocityY) {
        if (mCrossAxisDrag) return false;
        if (getViewGroup().hasNestedScrollingParent()
                && mNestedDrag != null
                && mNestedDrag.offerFling(velocityX, velocityY)) return true;
        final boolean sharedDistance = mNestedDrag != null && mNestedDrag.startFling();
        return fling(velocityX, velocityY, sharedDistance);
    }

    @Override
    public void onAnimationStopped() {
        if (mNestedDrag != null && mNestedDrag.deferFlingStop()) return;
        super.onAnimationStopped();
    }

    @Override
    public void onLongPress(final MotionEvent motionEvent) {
        if (mInitialTouchView != null) {
            mInitialTouchView.setPressed(false);
            onItemLongClick(mInitialTouchView);
            super.onLongPress(motionEvent);
        }
        mInitialTouchView = null;
        super.onLongPress(motionEvent);
    }

    @Override
    public boolean onScroll(
            final MotionEvent e1,
            final MotionEvent e2,
            final float distanceX,
            final float distanceY) {
        final float xTouchSlop = getXTouchSlop(e1, e2);
        final float yTouchSlop = getYTouchSlop(e1, e2);
        final boolean first = !mTouchDragStarted && !isAFingerDown();
        if (first && xTouchSlop <= mScaledTouchSlop && yTouchSlop <= mScaledTouchSlop) return false;
        if (mInitialTouchView != null) {
            mInitialTouchView.setPressed(false);
            mInitialTouchView = null;
        }
        if (first && !mCrossAxisDrag) {
            mCrossAxisDrag = isVertical() ? xTouchSlop > yTouchSlop : yTouchSlop > xTouchSlop;
        }
        if (mCrossAxisDrag) return false;

        final boolean nested = mNestedDrag != null && getViewGroup().hasNestedScrollingParent();
        if (!nested && (mNestedDrag == null || !mNestedDrag.isObserving(e2))) {
            return super.onScroll(e1, e2, distanceX, distanceY);
        }

        final boolean vertical = isVertical();
        final float travel = vertical ? yTouchSlop : xTouchSlop;
        if (first && travel <= mScaledTouchSlop) return false;
        final int distance = (int) (vertical ? distanceY : distanceX);
        final int remaining;
        if (nested) {
            final int gesture = mNestedDrag.touchGeneration();
            remaining = mNestedDrag.afterPreScroll(distance);
            if (gesture != mNestedDrag.touchGeneration()) return true;
        } else if (first) {
            final int beyondSlop = (int) (travel - mScaledTouchSlop);
            remaining = Integer.signum(distance) * Math.min(Math.abs(distance), beyondSlop);
        } else {
            remaining = distance;
        }
        mTouchDragStarted = true;
        accumulateDrag(vertical ? 0 : remaining, vertical ? remaining : 0);
        if (remaining == 0) {
            requestFrameForUndispatchedScrollState();
        } else {
            mNestedDrag.applyDrag(remaining, nested);
        }
        return true;
    }

    @Override
    public boolean onSingleTapUp(MotionEvent motionEvent) {
        mIsSingleTapUp = true;
        if (!mIsChildConsumingTouch && mInitialTouchView != null) {
            onItemClick(mInitialTouchView);
            return super.onSingleTapUp(motionEvent, mInitialTouchView);
        }
        mInitialTouchView = null;
        return super.onSingleTapUp(motionEvent);
    }

    @Override
    public void onShowPress(final MotionEvent event) {
        if (!mIsChildConsumingTouch && mInitialTouchView != null) {
            mInitialTouchView.setPressed(true);
        }
        super.onShowPress(event);
    }

    @Override
    public boolean onDown(final MotionEvent event) {
        if (mNestedDrag != null) mNestedDrag.stopFling();
        mInitialTouchView = null;
        mCrossAxisDrag = false;
        mTouchDragStarted = false;
        mIsSingleTapUp = false;

        final ViewGroup viewGroup = getViewGroup();

        final int pointerCount = event.getPointerCount();

        for (int p = 0; p < pointerCount; p++) {
            final double touchX = event.getX(p);
            final double touchY = event.getY(p);

            for (int i = viewGroup.getChildCount() - 1; i >= 0; i--) {
                final View child = viewGroup.getChildAt(i);
                final float childLeft = child.getLeft();
                final float childTop = child.getTop();
                final float childRight = child.getWidth() + childLeft;
                final float childBottom = child.getHeight() + childTop;

                final boolean xFits = touchX >= childLeft && touchX <= childRight;
                final boolean yFits = touchY >= childTop && touchY <= childBottom;

                if (xFits && yFits) {
                    mInitialTouchView = child;
                    return super.onDown(event);
                }
            }
        }
        return super.onDown(event);
    }

    private void onItemLongClick(final View view) {
        if (mOnLongClickListener == null) {
            return;
        }

        mOnLongClickListener.onLongClick(view);
    }

    private void onItemClick(final View view) {
        if (mOnClickListener == null) {
            return;
        }

        mOnClickListener.onClick(view);
    }

    public void onCancel() {
        if (mNestedDrag != null) mNestedDrag.stopFling();
        stopTouch();
        super.onUp();
    }

    @Override
    public void onUp() {
        stopTouch();
        super.onUp();
    }

    private void stopTouch() {
        if (!mIsSingleTapUp && mInitialTouchView != null) {
            mInitialTouchView.setPressed(false);
        }
        mIsSingleTapUp = false;
        mTouchDragStarted = false;
        mInitialTouchView = null;
        mIsChildConsumingTouch = false;
    }

    public void setIsChildConsumingTouch(final boolean isChildConsumingTouch) {
        mIsChildConsumingTouch = isChildConsumingTouch;
    }
}
