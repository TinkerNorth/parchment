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

    boolean wasParentConsumedThisGesture() {
        return mParentConsumedThisGesture;
    }

    boolean coalesceDragIfEligible() {
        return mView.coalesceTouchDragFrame();
    }

    void flushPendingCoalescedDrag() {
        mView.flushPendingCoalescedDrag();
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
            mView.clearDragPredictionOnNestedConsumption();
        }
        accumulateOffset(touch);
        return distance - mConsumed[vertical ? 1 : 0];
    }

    void applyDrag(final int distance, final boolean nested) {
        final boolean vertical = isVertical();
        final Touch touch = mTouch;
        final int applied = mView.layoutTouchDrag();
        if (touch.mEnded) return;
        final int consumed = clampConsumption(distance, applied);
        final int remainder = distance - consumed;
        if (!nested) {
            mView.edges().pull(remainder, mObservedEvent);
            return;
        }
        mOffset[0] = 0;
        mOffset[1] = 0;
        final boolean dispatched =
                mView.dispatchNestedScroll(
                        vertical ? 0 : consumed,
                        vertical ? consumed : 0,
                        vertical ? 0 : remainder,
                        vertical ? remainder : 0,
                        mOffset);
        if (dispatched && (remainder != 0 || mOffset[0] != 0 || mOffset[1] != 0)) {
            mParentConsumedThisGesture = true;
            mView.clearDragPredictionOnNestedConsumption();
        }
        if (!dispatched && !touch.mEnded) mView.edges().pull(remainder, mObservedEvent);
        accumulateOffset(touch);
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

    boolean startFling() {
        stopFling();
        if (mFlingConnection == null
                || !mView.isNestedScrollingEnabled()
                || !mView.isAttachedToWindow()) return false;
        final int axis = isVertical() ? View.SCROLL_AXIS_VERTICAL : View.SCROLL_AXIS_HORIZONTAL;
        mFling = new Fling(mFlingConnection);
        return mFling.start(axis);
    }

    void stopFling() {
        final Fling fling = mFling;
        mFling = null;
        if (fling != null) fling.stop();
    }

    void beforeFlingLayout(final Animation animation, final AdapterAnimator.State state) {
        if (mFling == null || !mFling.mAccepted) return;
        if (state == AdapterAnimator.State.flinging) mFling.beforeLayout(animation);
        else stopFling();
    }

    boolean deferFlingStop() {
        if (mFling == null || !mFling.mFrame) return false;
        mFling.mChildStopped = true;
        return true;
    }

    boolean afterFlingLayout(final int offered, final int applied, final int velocity) {
        if (mFling != null && mFling.mFrame)
            return mFling.afterLayout(applied, mView.edges(), velocity);
        if (velocity > 0)
            mView.edges().absorb(offered - clampConsumption(offered, -applied), velocity);
        return false;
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
    private static final class Fling {
        final NestedFlingConnection mParent;
        boolean mAccepted;
        boolean mStopped;
        boolean mFrame;
        boolean mChildStopped;
        int mOffered;
        int mRemaining;

        Fling(final NestedFlingConnection parent) {
            mParent = parent;
        }

        boolean start(final int axis) {
            mAccepted = mParent.start(axis);
            if (mStopped && mAccepted) mParent.stop();
            return mAccepted && !mStopped;
        }

        void stop() {
            mStopped = true;
            mFrame = false;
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

        boolean afterLayout(final int applied, final CollectionEdges edges, final int velocity) {
            if (!mFrame) return false;
            mFrame = false;
            final int consumed = clampConsumption(mRemaining, -applied);
            final int remainder = mRemaining - consumed;
            final int taken = mParent.scroll(consumed, remainder);
            if (mStopped) return false;
            final int residual = remainder - clampConsumption(remainder, taken);
            if (residual != 0) {
                edges.absorb(residual, velocity);
                return true;
            }
            return mChildStopped && mOffered == consumed;
        }
    }

    static int clampConsumption(final int offered, final int taken) {
        return offered > 0
                ? Math.max(0, Math.min(offered, taken))
                : Math.min(0, Math.max(offered, taken));
    }

    boolean offerFling(final float velocityX, final float velocityY) {
        final boolean vertical = isVertical();
        final float x = vertical ? 0 : -velocityX;
        final float y = vertical ? -velocityY : 0;
        if (mView.dispatchNestedPreFling(x, y)) return true;
        final float velocity = vertical ? y : x;
        final int direction = Float.compare(velocity, 0);
        final boolean childCanFling = mView.canScrollInDirection(direction);
        mView.dispatchNestedFling(x, y, childCanFling);
        return !childCanFling;
    }
}
