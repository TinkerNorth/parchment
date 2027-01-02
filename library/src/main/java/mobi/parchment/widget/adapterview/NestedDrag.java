// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.MotionEvent;
import android.view.View;
import mobi.parchment.engine.ScrollPhysicsEngine;

final class NestedDrag {
    static final int FLING_CONSUMED_BY_PARENT = 0;
    static final int FLING_LOCAL = 1;
    static final int FLING_SHARED = 2;

    private final AbstractAdapterView<?, ?> mView;
    private final boolean mVertical;
    private final int[] mConsumed = new int[2];
    private final int[] mOffset = new int[2];
    private NestedFlingConnection mFlingConnection;
    private NestedTouchConnection mTouchConnection;
    private Fling mFling;
    private MotionEvent mObservedEvent;
    private Touch mTouch = new Touch(0);
    private int mWindowX;
    private int mWindowY;
    private boolean mParentConsumedThisGesture;

    NestedDrag(final AbstractAdapterView<?, ?> view, final boolean vertical) {
        mView = view;
        mVertical = vertical;
    }

    private boolean isVertical() {
        final LayoutManager<?> layout = mView != null ? mView.sceneLayout() : null;
        return layout != null ? layout.isVerticalScroll() : mVertical;
    }

    void start() {
        mWindowX = 0;
        mWindowY = 0;
        mParentConsumedThisGesture = false;
        mView.startNestedScroll(
                isVertical() ? View.SCROLL_AXIS_VERTICAL : View.SCROLL_AXIS_HORIZONTAL);
    }

    void resetGestureState() {
        mParentConsumedThisGesture = false;
    }

    boolean hasNestedParent() {
        return mView.hasNestedScrollingParent();
    }

    boolean hasFlingConnection() {
        return mFlingConnection != null
                && mView.isNestedScrollingEnabled()
                && mView.isAttachedToWindow();
    }

    boolean wasParentConsumedThisGesture() {
        return mParentConsumedThisGesture;
    }

    boolean coalesceDragIfEligible() {
        return mView.mTouchCoordinator.coalesceTouchDragFrame();
    }

    void flushPendingCoalescedDrag() {
        mView.mTouchCoordinator.flushPendingCoalescedDrag();
    }

    boolean observe(final AdapterViewInitializer<?> initializer, final MotionEvent event) {
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN
                || action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_CANCEL) {
            mTouch = mTouch.next();
            mParentConsumedThisGesture = false;
        }
        final boolean adjust =
                action != MotionEvent.ACTION_DOWN && (mWindowX != 0 || mWindowY != 0);
        final MotionEvent observed = adjust ? MotionEvent.obtain(event) : event;
        if (adjust) observed.offsetLocation(mWindowX, mWindowY);
        final MotionEvent previous = mObservedEvent;
        mObservedEvent = observed;
        try {
            final Touch touch = mTouch;
            final boolean handled = initializer.getGestureDetector().onTouchEvent(observed);
            if (touch.mEnded) return handled;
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
        return mTouch.mGeneration;
    }

    int releaseStretch(final int distance) {
        return mView.edges().releaseStretch(distance, mObservedEvent);
    }

    int afterPreScroll(final int distance) {
        final boolean vertical = isVertical();
        final Touch touch = mTouch;
        mConsumed[0] = 0;
        mConsumed[1] = 0;
        mOffset[0] = 0;
        mOffset[1] = 0;
        mView.dispatchNestedPreScroll(
                vertical ? 0 : distance, vertical ? distance : 0, mConsumed, mOffset);
        if (mConsumed[0] != 0 || mConsumed[1] != 0 || mOffset[0] != 0 || mOffset[1] != 0) {
            mParentConsumedThisGesture = true;
            mView.mTouchCoordinator.clearDragPredictionOnNestedConsumption();
        }
        accumulateOffset(touch);
        return distance - mConsumed[vertical ? 1 : 0];
    }

    void applyDrag(final int distance, final boolean nested) {
        final boolean vertical = isVertical();
        final Touch touch = mTouch;
        final int applied = mView.mFramePipeline.layoutTouchDrag();
        if (touch.mEnded) return;
        final int consumed = clampConsumption(distance, applied);
        final int remainder = distance - consumed;
        if (!nested) {
            mView.edges().pull(remainder, mObservedEvent);
            return;
        }
        final NestedTouchConnection touchConn = activeTouchConnection();
        mOffset[0] = 0;
        mOffset[1] = 0;
        if (touchConn != null) {
            mConsumed[0] = 0;
            mConsumed[1] = 0;
            final boolean dispatched =
                    touchConn.dispatchNestedTouchScroll(
                            vertical ? 0 : consumed,
                            vertical ? consumed : 0,
                            vertical ? 0 : remainder,
                            vertical ? remainder : 0,
                            mOffset,
                            mConsumed);
            final int parentTaken = mConsumed[vertical ? 1 : 0];
            final int residual = remainder - clampConsumption(remainder, parentTaken);
            if (dispatched && (parentTaken != 0 || mOffset[0] != 0 || mOffset[1] != 0)) {
                mParentConsumedThisGesture = true;
                mView.mTouchCoordinator.clearDragPredictionOnNestedConsumption();
            }
            if (residual != 0 && !touch.mEnded) mView.edges().pull(residual, mObservedEvent);
            accumulateOffset(touch);
            return;
        }
        final boolean dispatched =
                mView.dispatchNestedScroll(
                        vertical ? 0 : consumed,
                        vertical ? consumed : 0,
                        vertical ? 0 : remainder,
                        vertical ? remainder : 0,
                        mOffset);
        if (dispatched && (remainder != 0 || mOffset[0] != 0 || mOffset[1] != 0)) {
            mParentConsumedThisGesture = true;
            mView.mTouchCoordinator.clearDragPredictionOnNestedConsumption();
        }
        if (!dispatched && !touch.mEnded) mView.edges().pull(remainder, mObservedEvent);
        accumulateOffset(touch);
    }

    private NestedTouchConnection activeTouchConnection() {
        if (mTouchConnection != null) return mTouchConnection;
        if (mFlingConnection instanceof NestedTouchConnection) {
            return (NestedTouchConnection) mFlingConnection;
        }
        return null;
    }

    private void accumulateOffset(final Touch touch) {
        if (touch.mEnded) return;
        mWindowX += mOffset[0];
        mWindowY += mOffset[1];
    }

    void setFlingConnection(final NestedFlingConnection connection) {
        stopFling();
        mFlingConnection = connection;
    }

    void setTouchConnection(final NestedTouchConnection connection) {
        mTouchConnection = connection;
    }

    boolean startFling() {
        return startFlingInternal(false, 0f, 0f, 0);
    }

    private boolean startFlingInternal(
            final boolean deferPostFling, final float postX, final float postY, final int axis) {
        stopFling();
        if (!hasFlingConnection()) return false;
        final int flingAxis =
                axis != 0
                        ? axis
                        : (isVertical() ? View.SCROLL_AXIS_VERTICAL : View.SCROLL_AXIS_HORIZONTAL);
        final Fling fling = new Fling(mFlingConnection);
        if (deferPostFling) fling.setDeferredPostFling(postX, postY, flingAxis);
        mFling = fling;
        if (!fling.start(flingAxis)) {
            if (mFling == fling) mFling = null;
            return false;
        }
        return true;
    }

    /** Stops an active nested fling due to interruption (does not emit deferred post-fling). */
    void stopFling() {
        final Fling fling = mFling;
        mFling = null;
        if (fling != null) fling.stop();
    }

    /**
     * Completes an active nested fling naturally, closing {@code TYPE_NON_TOUCH} and emitting any
     * deferred {@code dispatchNestedFling(..., true)} so parents such as Material 3 {@code
     * TopAppBarScrollBehavior} settle cleanly after the fling finishes.
     */
    void completeFling() {
        final Fling fling = mFling;
        mFling = null;
        if (fling == null) return;
        final boolean shouldDispatch = fling.mDeferPostFling && fling.mAccepted && !fling.mStopped;
        final float postX = fling.mPostFlingX;
        final float postY = fling.mPostFlingY;
        final int axis = fling.mAxis;
        fling.stop();
        if (!shouldDispatch || !mView.isNestedScrollingEnabled() || !mView.isAttachedToWindow()) {
            return;
        }
        final boolean hadParent = mView.hasNestedScrollingParent();
        final boolean reopened = !hadParent && axis != 0 && mView.startNestedScroll(axis);
        try {
            if (hadParent || reopened) {
                mView.dispatchNestedFling(postX, postY, true);
            }
        } finally {
            if (reopened) mView.stopNestedScroll();
        }
    }

    Fling beforeFlingLayout(final Animation animation, final boolean flinging) {
        final Fling fling = mFling;
        if (fling == null || !fling.mAccepted) return null;
        if (flinging) {
            fling.beforeLayout(animation);
            return fling;
        }
        completeFling();
        return null;
    }

    boolean deferFlingStop() {
        if (mFling == null || !mFling.mFrame) return false;
        mFling.mChildStopped = true;
        return true;
    }

    boolean afterFlingLayout(
            final Fling fling,
            final int offered,
            final int applied,
            final double velocity,
            final double splineTarget) {
        if (fling != mFling) return false;
        final int residual;
        if (fling != null) {
            if (!fling.afterLayout(applied)) return false;
            residual = fling.mRemaining;
        } else {
            residual = offered - clampConsumption(offered, -applied);
        }
        if (residual != 0 && velocity != 0.0) {
            // Scroll deltas oppose physical motion. Remove only the distance that neither
            // the child nor the parent consumed, including any earlier frames in the trip.
            final double speed =
                    splineTarget == 0.0
                            ? velocity
                            : ScrollPhysicsEngine.splineImpactVelocity(
                                    velocity,
                                    Math.abs(Math.round(splineTarget) + residual),
                                    Math.abs(splineTarget));
            mView.edges().absorb(residual, Math.round((float) Math.abs(speed)));
        }
        // A custom edge effect may have started a new motion in onAbsorb.
        return fling != null && !fling.mStopped;
    }

    int prepareFling(final float velocityX, final float velocityY) {
        final boolean vertical = isVertical();
        final float x = vertical ? 0f : -velocityX;
        final float y = vertical ? -velocityY : 0f;
        final int axis = vertical ? View.SCROLL_AXIS_VERTICAL : View.SCROLL_AXIS_HORIZONTAL;
        final boolean hasParent = mView.hasNestedScrollingParent();
        if (hasParent && mView.dispatchNestedPreFling(x, y)) return FLING_CONSUMED_BY_PARENT;
        if (hasFlingConnection() && startFlingInternal(hasParent, x, y, axis)) return FLING_SHARED;
        final float velocity = vertical ? y : x;
        final int direction = Float.compare(velocity, 0f);
        final boolean childCanFling = mView.mInputRouter.canScrollInDirection(direction);
        if (hasParent) {
            mView.dispatchNestedFling(x, y, childCanFling);
            if (!childCanFling) return FLING_CONSUMED_BY_PARENT;
        }
        return FLING_LOCAL;
    }

    static int clampConsumption(final int offered, final int taken) {
        return offered > 0
                ? Math.max(0, Math.min(offered, taken))
                : Math.min(0, Math.max(offered, taken));
    }

    /** A stream can end while an Android parent or scroll listener is handling its event. */
    private static final class Touch {
        final int mGeneration;
        boolean mEnded;

        Touch(final int generation) {
            mGeneration = generation;
        }

        Touch next() {
            mEnded = true;
            return new Touch(mGeneration + 1);
        }
    }

    /** Keeps an accepting parent's start, frame distances and eventual stop in the same session. */
    static final class Fling {
        final NestedFlingConnection mParent;
        boolean mAccepted;
        boolean mStopped;
        boolean mFrame;
        boolean mChildStopped;
        boolean mDeferPostFling;
        float mPostFlingX;
        float mPostFlingY;
        int mAxis;
        int mOffered;
        int mRemaining;

        Fling(final NestedFlingConnection parent) {
            mParent = parent;
        }

        void setDeferredPostFling(final float x, final float y, final int axis) {
            mDeferPostFling = true;
            mPostFlingX = x;
            mPostFlingY = y;
            mAxis = axis;
        }

        boolean start(final int axis) {
            mAxis = axis;
            mAccepted = mParent.start(axis);
            if (mStopped && mAccepted) mParent.stop();
            return mAccepted && !mStopped;
        }

        void stop() {
            mStopped = true;
            mFrame = false;
            mDeferPostFling = false;
            if (mAccepted) mParent.stop();
        }

        void beforeLayout(final Animation animation) {
            final int distance = -animation.getDisplacement();
            if (distance == 0) return;
            final int taken = mParent.preScroll(distance);
            if (mStopped) return;
            mOffered = distance;
            mRemaining = distance - clampConsumption(distance, taken);
            mFrame = true;
            mChildStopped = false;
            animation.setDisplacement(-mRemaining);
        }

        boolean afterLayout(final int applied) {
            if (!mFrame) return false;
            mFrame = false;
            final int consumed = clampConsumption(mRemaining, -applied);
            final int remainder = mRemaining - consumed;
            final int taken = mParent.scroll(consumed, remainder);
            if (mStopped) return false;
            mRemaining = remainder - clampConsumption(remainder, taken);
            return mRemaining != 0 || (mChildStopped && mOffered == consumed);
        }
    }
}
