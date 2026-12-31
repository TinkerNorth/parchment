// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Matrix;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.View.OnLongClickListener;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Touch gesture controller routing child taps, long-presses, drags, and nested flings. */
public class ChildTouchGestureListener extends AdapterAnimator {

    private NestedDrag mNestedDrag;
    private LayoutHostPort mHostPort;
    private boolean mCrossAxisDrag;
    private boolean mTouchDragStarted;
    private float mLastTouchCoordinate;
    private boolean mHasTouchOrigin;
    private float mTouchOriginX;
    private float mTouchOriginY;
    private float mAccumulatedScrollX;
    private float mAccumulatedScrollY;
    private final OnClickListener mOnClickListener;
    private OnLongClickListener mOnLongClickListener;
    private final int mScaledTouchSlop;
    private final float[] mTouchPoint = new float[2];
    private final Matrix mInverseMatrix = new Matrix();
    private View mInitialTouchView;
    private boolean mIsChildConsumingTouch;
    private boolean mIsSingleTapUp;
    private boolean mDispatchingSingleTapUp;
    private boolean mSuppressSnapOnCancel;
    private boolean mDisallowedParentIntercept;

    /**
     * Creates a child-touch gesture listener.
     *
     * @param viewGroup host collection view
     * @param frameScheduler animation frame scheduler
     * @param isViewPager {@code true} for paging mode
     * @param isVertical {@code true} for vertical scrolling, {@code false} for horizontal
     * @param onClickListener item click listener, or {@code null}
     * @param onLongClickListener item long-click listener, or {@code null}
     * @param layoutManagerBridge bridge to the host's layout manager
     * @param viewConfiguration system view configuration supplying touch slop and velocities
     * @param scrollListenerDispatcher scroll event dispatcher
     */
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

    void setHostPort(final LayoutHostPort hostPort) {
        mHostPort = hostPort;
    }

    @Override
    public boolean onFling(
            final MotionEvent first,
            final MotionEvent last,
            final float velocityX,
            final float velocityY) {
        if (!isHostEnabled() || mCrossAxisDrag) return false;
        flushPendingCoalescedDragIfNeeded();
        if (mNestedDrag != null) {
            final int mode = mNestedDrag.prepareFling(velocityX, velocityY);
            if (mode == NestedDrag.FLING_CONSUMED_BY_PARENT) return true;
            return fling(velocityX, velocityY, mode == NestedDrag.FLING_SHARED);
        }
        return fling(velocityX, velocityY, false);
    }

    @Override
    public void onAnimationStopped() {
        if (mNestedDrag != null && mNestedDrag.deferFlingStop()) return;
        super.onAnimationStopped();
    }

    @Override
    public void onLongPress(final MotionEvent motionEvent) {
        final View target = mInitialTouchView;
        mInitialTouchView = null;
        if (target != null) {
            target.setPressed(false);
            if (isInteractiveTouchTarget(target)) {
                onItemLongClick(target);
            }
        }
        if (isHostEnabled()) {
            super.onLongPress(motionEvent);
        }
    }

    @Override
    public boolean onScroll(
            @Nullable final MotionEvent e1,
            @NonNull final MotionEvent e2,
            final float distanceX,
            final float distanceY) {
        if (!isHostEnabled() || e2 == null) return false;
        final boolean first = !mTouchDragStarted && !isAFingerDown();
        final float xTouchSlop;
        final float yTouchSlop;
        if (e1 != null) {
            xTouchSlop = getXTouchSlop(e1, e2);
            yTouchSlop = getYTouchSlop(e1, e2);
        } else {
            final float safeDx = Float.isFinite(distanceX) ? distanceX : 0f;
            final float safeDy = Float.isFinite(distanceY) ? distanceY : 0f;
            if (!mHasTouchOrigin) {
                mTouchOriginX = e2.getX() + safeDx;
                mTouchOriginY = e2.getY() + safeDy;
                mLastTouchCoordinate = isVertical() ? mTouchOriginY : mTouchOriginX;
                mHasTouchOrigin = true;
            }
            if (first) {
                mAccumulatedScrollX += safeDx;
                mAccumulatedScrollY += safeDy;
            }
            xTouchSlop =
                    Math.max(Math.abs(e2.getX() - mTouchOriginX), Math.abs(mAccumulatedScrollX));
            yTouchSlop =
                    Math.max(Math.abs(e2.getY() - mTouchOriginY), Math.abs(mAccumulatedScrollY));
        }
        if (first && xTouchSlop <= mScaledTouchSlop && yTouchSlop <= mScaledTouchSlop) return false;
        if (mInitialTouchView != null) {
            mInitialTouchView.setPressed(false);
            mInitialTouchView = null;
        }
        if (first && !mCrossAxisDrag) {
            mCrossAxisDrag = isVertical() ? xTouchSlop > yTouchSlop : yTouchSlop > xTouchSlop;
        }
        if (mCrossAxisDrag) return false;

        final boolean vertical = isVertical();
        final float travel = vertical ? yTouchSlop : xTouchSlop;
        if (first && travel <= mScaledTouchSlop) return false;

        final boolean nested = mNestedDrag != null && getViewGroup().hasNestedScrollingParent();
        if (!nested && (mNestedDrag == null || !mNestedDrag.isObserving(e2))) {
            final boolean wasStarted = mTouchDragStarted;
            final boolean handled =
                    e1 == null && first
                            ? dispatchFallbackSuperScroll(e2, distanceX, distanceY)
                            : super.onScroll(e1, e2, distanceX, distanceY);
            if (handled) {
                mTouchDragStarted = true;
                if (!wasStarted) {
                    claimParentInterceptIfScrollable(
                            Integer.signum((int) (vertical ? distanceY : distanceX)), false);
                }
            }
            return handled;
        }

        final boolean singlePointer = mNestedDrag.isObserving(e2) && e2.getPointerCount() == 1;
        int distance =
                singlePointer
                        ? takeTouchDistance(e2, nested)
                        : (int) (vertical ? distanceY : distanceX);
        // Nested scrolling parents intentionally receive full first travel past slop; standalone
        // drags subtract touch slop once on the initial frame.
        if (first && !nested) {
            final int travelPx = singlePointer ? Math.abs(distance) : (int) travel;
            final int beyondSlop = Math.max(0, travelPx - mScaledTouchSlop);
            distance = Integer.signum(distance) * Math.min(Math.abs(distance), beyondSlop);
        }
        applyTouchDistance(distance, nested);
        return true;
    }

    private boolean dispatchFallbackSuperScroll(
            @NonNull final MotionEvent e2, final float distanceX, final float distanceY) {
        final float originX =
                Math.abs(e2.getX() - mTouchOriginX) >= Math.abs(mAccumulatedScrollX)
                        ? mTouchOriginX
                        : e2.getX() + mAccumulatedScrollX;
        final float originY =
                Math.abs(e2.getY() - mTouchOriginY) >= Math.abs(mAccumulatedScrollY)
                        ? mTouchOriginY
                        : e2.getY() + mAccumulatedScrollY;
        final MotionEvent syntheticDown =
                MotionEvent.obtain(
                        e2.getDownTime(),
                        e2.getEventTime(),
                        MotionEvent.ACTION_DOWN,
                        originX,
                        originY,
                        0);
        try {
            return super.onScroll(syntheticDown, e2, distanceX, distanceY);
        } finally {
            syntheticDown.recycle();
        }
    }

    boolean finishObservedTouch(final MotionEvent event, final boolean handled) {
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_POINTER_UP && event.getPointerCount() == 2) {
            mLastTouchCoordinate = touchCoordinate(event, 1 - event.getActionIndex());
        } else if (action == MotionEvent.ACTION_MOVE
                && event.getPointerCount() == 1
                && mTouchDragStarted
                && !handled) {
            // GestureDetector can suppress a MOVE smaller than one pixel even after ownership.
            final boolean nested = getViewGroup().hasNestedScrollingParent();
            final int distance = takeTouchDistance(event, nested);
            if (distance != 0) applyTouchDistance(distance, nested);
            return true;
        }
        return handled;
    }

    private float touchCoordinate(final MotionEvent event, final int pointer) {
        return isVertical() ? event.getY(pointer) : event.getX(pointer);
    }

    private int takeTouchDistance(final MotionEvent event, final boolean nested) {
        final float previous = mLastTouchCoordinate;
        final float current = touchCoordinate(event, 0);
        mLastTouchCoordinate = current;
        return touchPixel(previous, nested) - touchPixel(current, nested);
    }

    private static int touchPixel(final float coordinate, final boolean nested) {
        // Preserve signed nested rounding and RecyclerView's standalone MOVE conversion.
        final int pixel = nested ? Math.round(coordinate) : (int) (coordinate + 0.5f);
        // A pointer may leave the viewport. Leave room for subtraction and child offsets.
        final int limit = Integer.MAX_VALUE / 4;
        return Math.max(-limit, Math.min(limit, pixel));
    }

    private void applyTouchDistance(final int distance, final boolean nested) {
        final boolean wasStarted = mTouchDragStarted;
        int remaining = mNestedDrag.releaseStretch(distance);
        if (nested) {
            final int gesture = mNestedDrag.touchGeneration();
            remaining = mNestedDrag.afterPreScroll(remaining);
            if (gesture != mNestedDrag.touchGeneration()) return;
        }
        mTouchDragStarted = true;
        if (!wasStarted) {
            claimParentInterceptIfScrollable(Integer.signum(distance), nested);
        }
        final boolean vertical = isVertical();
        accumulateDrag(vertical ? 0 : remaining, vertical ? remaining : 0);
        if (remaining == 0) {
            requestFrameForUndispatchedScrollState();
        } else if (!nested && mNestedDrag.coalesceDragIfEligible()) {
            requestFrameForUndispatchedScrollState();
        } else {
            mNestedDrag.applyDrag(remaining, nested);
        }
    }

    @Override
    public boolean onSingleTapUp(MotionEvent motionEvent) {
        mIsSingleTapUp = true;
        final View target = mInitialTouchView;
        // Both the adapter's enabled check and the click listener can issue a newer scroll.
        final long command = currentItemCommand();
        if (!mIsChildConsumingTouch && isInteractiveTouchTarget(target)) {
            mDispatchingSingleTapUp = true;
            try {
                onItemClick(target);
            } finally {
                mDispatchingSingleTapUp = false;
            }
            if (command != currentItemCommand()) {
                clearInitialTouchView();
                return true;
            }
            return super.onSingleTapUp(motionEvent, target);
        }
        if (target != null) {
            target.setPressed(false);
        }
        mInitialTouchView = null;
        if (!isHostEnabled() || command != currentItemCommand()) {
            return false;
        }
        return super.onSingleTapUp(motionEvent);
    }

    final boolean isDispatchingSingleTapUp() {
        return mDispatchingSingleTapUp;
    }

    final void snapToTapTarget(final View view) {
        super.onSingleTapUp(null, view);
    }

    @Override
    public void onShowPress(final MotionEvent event) {
        if (!mIsChildConsumingTouch && isInteractiveTouchTarget(mInitialTouchView)) {
            mInitialTouchView.setPressed(true);
        } else {
            clearInitialTouchView();
        }
        if (isHostEnabled()) {
            super.onShowPress(event);
        }
    }

    @Override
    public boolean onDown(final MotionEvent event) {
        mLastTouchCoordinate = touchCoordinate(event, 0);
        mHasTouchOrigin = true;
        mTouchOriginX = event.getX(0);
        mTouchOriginY = event.getY(0);
        mAccumulatedScrollX = 0f;
        mAccumulatedScrollY = 0f;
        mInitialTouchView = null;
        mCrossAxisDrag = false;
        mTouchDragStarted = false;
        mIsSingleTapUp = false;

        if (!isHostEnabled()) {
            return false;
        }
        if (mNestedDrag != null) mNestedDrag.stopFling();

        final ViewGroup viewGroup = getViewGroup();

        final int pointerCount = event.getPointerCount();

        final LayoutHostPort hostPort = mHostPort;
        final int childCount = viewGroup.getChildCount();
        final int scrollX = viewGroup.getScrollX();
        final int scrollY = viewGroup.getScrollY();

        if (hostPort != null) {
            final int[] order = hostPort.acquireHitTestOrder(childCount);
            try {
                final int effectiveCount = Math.min(childCount, order.length);
                for (int p = 0; p < pointerCount; p++) {
                    final float touchX = event.getX(p);
                    final float touchY = event.getY(p);

                    for (int i = effectiveCount - 1; i >= 0; i--) {
                        final View child = hostPort.childAtOrderedIndex(effectiveCount, order[i]);
                        if (hitTestsChild(child, touchX, touchY, scrollX, scrollY)) {
                            if (isInteractiveTouchTarget(child)) {
                                mInitialTouchView = child;
                            }
                            return super.onDown(event);
                        }
                    }
                }
            } finally {
                hostPort.releaseHitTestOrder(order);
            }
            return super.onDown(event);
        }

        int[] genericOrder = null;
        if (childCount > 1) {
            boolean hasNonZeroZ = false;
            for (int i = 0; i < childCount; i++) {
                final View child = viewGroup.getChildAt(i);
                final float z = child != null ? child.getZ() : 0f;
                if (Float.isFinite(z) && z != 0f) {
                    hasNonZeroZ = true;
                    break;
                }
            }
            if (hasNonZeroZ) {
                genericOrder = new int[childCount];
                final float[] zValues = new float[childCount];
                for (int i = 0; i < childCount; i++) {
                    genericOrder[i] = i;
                    final View child = viewGroup.getChildAt(i);
                    final float z = child != null ? child.getZ() : 0f;
                    zValues[i] = Float.isFinite(z) ? z : 0f;
                }
                for (int i = 1; i < childCount; i++) {
                    final int keyIndex = genericOrder[i];
                    final float keyZ = zValues[i];
                    int j = i - 1;
                    while (j >= 0 && zValues[j] > keyZ) {
                        genericOrder[j + 1] = genericOrder[j];
                        zValues[j + 1] = zValues[j];
                        j--;
                    }
                    genericOrder[j + 1] = keyIndex;
                    zValues[j + 1] = keyZ;
                }
            }
        }
        for (int p = 0; p < pointerCount; p++) {
            final float touchX = event.getX(p);
            final float touchY = event.getY(p);

            for (int i = childCount - 1; i >= 0; i--) {
                final int childIndex = genericOrder != null ? genericOrder[i] : i;
                final View child = viewGroup.getChildAt(childIndex);
                if (hitTestsChild(child, touchX, touchY, scrollX, scrollY)) {
                    if (isInteractiveTouchTarget(child)) {
                        mInitialTouchView = child;
                    }
                    return super.onDown(event);
                }
            }
        }
        return super.onDown(event);
    }

    private boolean hitTestsChild(
            final View child,
            final float touchX,
            final float touchY,
            final int scrollX,
            final int scrollY) {
        if (child == null || child.getVisibility() != View.VISIBLE) {
            return false;
        }
        final int width = child.getWidth();
        final int height = child.getHeight();
        if (width <= 0 || height <= 0) {
            return false;
        }
        final float localX = touchX + scrollX - child.getLeft();
        final float localY = touchY + scrollY - child.getTop();
        final Matrix matrix = child.getMatrix();
        final float mappedX;
        final float mappedY;
        if (matrix == null) {
            mappedX = localX - child.getTranslationX();
            mappedY = localY - child.getTranslationY();
        } else if (matrix.isIdentity()) {
            mappedX = localX;
            mappedY = localY;
        } else {
            if (!matrix.invert(mInverseMatrix)) {
                return false;
            }
            mTouchPoint[0] = localX;
            mTouchPoint[1] = localY;
            mInverseMatrix.mapPoints(mTouchPoint);
            mappedX = mTouchPoint[0];
            mappedY = mTouchPoint[1];
        }
        final boolean xFits = mappedX >= 0f && mappedX < width;
        final boolean yFits = mappedY >= 0f && mappedY < height;
        return xFits && yFits;
    }

    void clearInitialTouchView() {
        if (mInitialTouchView != null) {
            mInitialTouchView.setPressed(false);
            mInitialTouchView = null;
        }
    }

    private boolean isHostEnabled() {
        final ViewGroup viewGroup = getViewGroup();
        return viewGroup != null && viewGroup.isEnabled();
    }

    private boolean isInteractiveTouchTarget(final View view) {
        if (view == null || !isHostEnabled()) {
            return false;
        }
        if (mHostPort != null) {
            return mHostPort.isItemEnabled(view);
        }
        return view.isEnabled();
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

    final void setSuppressSnapOnCancel(final boolean suppress) {
        mSuppressSnapOnCancel = suppress;
    }

    /** Cancels an active touch gesture and stops any nested fling. */
    public void onCancel() {
        flushPendingCoalescedDragIfNeeded();
        if (mNestedDrag != null) mNestedDrag.stopFling();
        stopTouch();
        if (mSuppressSnapOnCancel) {
            cancelTouchWithoutSnap();
        } else {
            super.onUp();
        }
    }

    @Override
    public void onUp() {
        flushPendingCoalescedDragIfNeeded();
        stopTouch();
        super.onUp();
    }

    private void flushPendingCoalescedDragIfNeeded() {
        if (mNestedDrag != null && hasPendingScrollDisplacement()) {
            mNestedDrag.flushPendingCoalescedDrag();
        }
    }

    private void claimParentInterceptIfScrollable(final int direction, final boolean nested) {
        if (mDisallowedParentIntercept) return;
        final ViewGroup viewGroup = getViewGroup();
        if (viewGroup == null) return;
        final ViewParent parent = viewGroup.getParent();
        if (parent == null) return;
        final boolean canScroll;
        if (nested) {
            canScroll = true;
        } else if (!viewGroup.isNestedScrollingEnabled()
                && (isVertical()
                        || !CollectionTouchCoordinator.hasHorizontallyScrollableAncestor(parent))) {
            // Respect explicit nested-scrolling opt-out outside horizontal pager ancestors so
            // parents such as Compose AndroidViewHolder/LazyColumn can observe and claim the drag.
            canScroll = false;
        } else if (mHostPort != null) {
            canScroll =
                    mHostPort.hasHostNestedScrollingParent()
                            || (direction != 0 && mHostPort.canHostScrollInDirection(direction));
        } else {
            canScroll =
                    direction != 0
                            && (isVertical()
                                    ? viewGroup.canScrollVertically(direction)
                                    : viewGroup.canScrollHorizontally(direction));
        }
        if (canScroll) {
            parent.requestDisallowInterceptTouchEvent(true);
            mDisallowedParentIntercept = true;
        }
    }

    private void releaseParentInterceptDisallow() {
        if (!mDisallowedParentIntercept) return;
        mDisallowedParentIntercept = false;
        final ViewGroup viewGroup = getViewGroup();
        final ViewParent parent = viewGroup != null ? viewGroup.getParent() : null;
        if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
    }

    private void stopTouch() {
        releaseParentInterceptDisallow();
        if (!mIsSingleTapUp && mInitialTouchView != null) {
            mInitialTouchView.setPressed(false);
        }
        mIsSingleTapUp = false;
        mTouchDragStarted = false;
        mCrossAxisDrag = false;
        mHasTouchOrigin = false;
        mTouchOriginX = 0f;
        mTouchOriginY = 0f;
        mAccumulatedScrollX = 0f;
        mAccumulatedScrollY = 0f;
        mInitialTouchView = null;
        mIsChildConsumingTouch = false;
    }

    /**
     * Records whether a child view is currently consuming touch events.
     *
     * @param isChildConsumingTouch {@code true} when a child handles the active gesture
     */
    public void setIsChildConsumingTouch(final boolean isChildConsumingTouch) {
        mIsChildConsumingTouch = isChildConsumingTouch;
    }
}
