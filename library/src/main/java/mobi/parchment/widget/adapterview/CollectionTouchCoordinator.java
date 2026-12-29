// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.TextView;

/**
 * Coordinates touch event dispatch, the 3-layer nested touch-intercept contract (child-scroll
 * deferral + scoped horizontal {@code ViewPager2}-ancestor pre-slop disallow with sub-slop
 * cross-axis/boundary release), touch drag coalescing, and visual drag prediction for {@link
 * AbstractAdapterView}.
 */
final class CollectionTouchCoordinator {
    private final AbstractAdapterView<?, ?> mHost;
    private final TouchPredictionController mTouchPredictionController;
    private final int mTouchSlop;
    private final float mHalfTouchSlop;

    private boolean mTouchPredictionEnabled;
    private boolean mPointerDown;
    private boolean mDisallowInterceptThisGesture;
    private boolean mChildDisallowsIntercept;
    private boolean mMultiPointerThisGesture;
    private boolean mUnbufferedRequestedThisGesture;
    private boolean mHasCoalescedDragPending;
    private boolean mFlushingCoalescedDrag;
    private float mLastTouchCrossAxisPx;
    private boolean mHasLastTouchCrossAxis;
    private boolean mDiscardTouchUntilDown;
    private boolean mDispatchingTouch;
    private boolean mGestureObserved;
    private boolean mGestureConsumed;
    private boolean mHandledOwnTouch;
    private int mClickModifiers;

    // Layer B (outer collection checking inner scrollable child before intercepting).
    private float mInterceptDownX;
    private float mInterceptDownY;
    private boolean mHasInterceptDown;
    private boolean mChildCanScrollIntercept;

    // Layer C (scoped pre-slop disallow for horizontal ViewPager2-like ancestors).
    private boolean mPreSlopDisallowParent;
    private float mPreSlopOriginX;
    private float mPreSlopOriginY;

    CollectionTouchCoordinator(
            final AbstractAdapterView<?, ?> host,
            final Context context,
            final ViewConfiguration viewConfiguration) {
        mHost = host;
        mTouchPredictionController = new TouchPredictionController(context);
        mTouchSlop = viewConfiguration.getScaledTouchSlop();
        mHalfTouchSlop = mTouchSlop * 0.5f;
    }

    boolean isPointerDown() {
        return mPointerDown;
    }

    void clearPointerDown() {
        mPointerDown = false;
    }

    boolean isDisallowInterceptActive() {
        return mChildDisallowsIntercept;
    }

    boolean isTouchPredictionEnabled() {
        return mTouchPredictionEnabled;
    }

    TouchPredictionController touchPredictionControllerForTest() {
        return mTouchPredictionController;
    }

    boolean wasUnbufferedRequestedThisGestureForTest() {
        return mUnbufferedRequestedThisGesture;
    }

    boolean isFlushingCoalescedDrag() {
        return mFlushingCoalescedDrag;
    }

    boolean consumeCoalescedDragPending() {
        final boolean pending = mHasCoalescedDragPending;
        mHasCoalescedDragPending = false;
        return pending;
    }

    void clearCoalescedDragPending() {
        mHasCoalescedDragPending = false;
    }

    float lastTouchCrossAxisPx() {
        return mLastTouchCrossAxisPx;
    }

    boolean hasLastTouchCrossAxis() {
        return mHasLastTouchCrossAxis;
    }

    boolean hasFedPredictor() {
        return mTouchPredictionEnabled && mTouchPredictionController.hasFedPredictor();
    }

    int consumeClickModifiers() {
        final int modifiers = mClickModifiers;
        mClickModifiers = 0;
        return modifiers;
    }

    void setTouchPredictionEnabled(final boolean enabled) {
        if (mTouchPredictionEnabled == enabled) {
            return;
        }
        mTouchPredictionEnabled = enabled;
        if (!enabled) {
            mTouchPredictionController.reset();
            mHost.framePipeline().clearDragPredictionAndInvalidateIfNeeded();
            flushPendingCoalescedDrag();
            mUnbufferedRequestedThisGesture = false;
        }
    }

    void resetPredictionOnVisibilityLoss() {
        mTouchPredictionController.reset();
    }

    void resetOnDetach() {
        releasePreSlopDisallow();
        mPointerDown = false;
        mTouchPredictionController.reset();
        mDisallowInterceptThisGesture = false;
        mChildDisallowsIntercept = false;
        mMultiPointerThisGesture = false;
        mUnbufferedRequestedThisGesture = false;
        mHasCoalescedDragPending = false;
        mHasLastTouchCrossAxis = false;
        mHasInterceptDown = false;
        mChildCanScrollIntercept = false;
    }

    void resetOnPassiveToggle() {
        releasePreSlopDisallow();
        mPointerDown = false;
        mTouchPredictionController.reset();
        mDisallowInterceptThisGesture = false;
        mMultiPointerThisGesture = false;
        mUnbufferedRequestedThisGesture = false;
        mHasCoalescedDragPending = false;
        mHasLastTouchCrossAxis = false;
    }

    void resetOnSceneHostAttach() {
        mTouchPredictionController.reset();
        mHasCoalescedDragPending = false;
        mHost.mAdapterViewInitializer.getChildTouchListener().clearPendingScrollDisplacement();
    }

    void resetOnAdapterOrDataChange() {
        mTouchPredictionController.reset();
        mHasCoalescedDragPending = false;
        mHost.mAdapterViewInitializer.getChildTouchListener().clearPendingScrollDisplacement();
    }

    void resetOnConfigurationChange() {
        cancelTouchMotion();
        mTouchPredictionController.reset();
        mHasCoalescedDragPending = false;
        mHost.mAdapterViewInitializer.getChildTouchListener().clearPendingScrollDisplacement();
    }

    boolean dispatchTouchEvent(final MotionEvent event) {
        if (mHost.mPassive || !mHost.isEnabled()) return false;
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            mChildDisallowsIntercept = false;
            mHost.mGenericScroll.reset();
            mHost.focusCoordinator().cancelTabReveal();
        }
        if (mDiscardTouchUntilDown) {
            if (action != MotionEvent.ACTION_DOWN) return true;
            mDiscardTouchUntilDown = false;
        }
        final GridPinchZoomController pinch = mHost.getPinchZoomController();
        if (pinch != null && pinch.onHostTouchEvent(event)) return true;
        final CardDeckTouchController cardDeck = mHost.mCardDeckController;
        if (cardDeck != null && cardDeck.onHostTouchEvent(event)) return true;
        final DragRangeSelectController dragSelect = mHost.getDragRangeSelectController();
        if (dragSelect != null && dragSelect.onHostTouchEvent(event)) return true;
        final ItemGestures gestures = mHost.mItemGestures;
        if (gestures != null && gestures.touch(event)) return true;
        if (mHost.getCheckedItems() == null || action != MotionEvent.ACTION_UP) {
            return dispatchCollectionTouch(event);
        }
        mClickModifiers = KeyEvent.normalizeMetaState(event.getMetaState());
        try {
            return dispatchCollectionTouch(event);
        } finally {
            mClickModifiers = 0;
        }
    }

    boolean onTouchEvent(final MotionEvent event) {
        if (mHost.mPassive || !mHost.isEnabled()) return false;
        final int action = event.getActionMasked();
        final CollectionFramePipeline pipeline = mHost.framePipeline();
        final boolean wasMovingBeforeTouchEnd =
                !mDispatchingTouch
                        && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
                        && (mHost.currentScrollState() != ScrollState.idle
                                || pipeline.mTelemetry.wasMovingForWorkloadHint());
        if (!mDispatchingTouch) {
            if (action == MotionEvent.ACTION_DOWN) {
                beginTouchDownState(event);
                if (mTouchPredictionEnabled && !mMultiPointerThisGesture) {
                    recordTouchPredictionSample(event);
                    if (!mHost.isNestedScrollingEnabled()) {
                        requestUnbufferedDispatchIfEligible(event);
                    }
                }
            } else if (action == MotionEvent.ACTION_POINTER_DOWN
                    || action == MotionEvent.ACTION_POINTER_UP
                    || event.getPointerCount() != 1) {
                handleMultiPointerTransition();
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (mTouchPredictionEnabled
                        && !mMultiPointerThisGesture
                        && !mDisallowInterceptThisGesture) {
                    requestUnbufferedDispatchIfEligible(event);
                    recordTouchPredictionSample(event);
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                mTouchPredictionController.reset();
                pipeline.clearDragPredictionAndInvalidateIfNeeded();
                flushPendingCoalescedDrag();
            }
        }
        mHandledOwnTouch = true;
        observeGesture(event);
        if (!mDispatchingTouch
                && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
            finishTouchEndState(wasMovingBeforeTouchEnd, false);
        }
        return true;
    }

    boolean onInterceptTouchEvent(final MotionEvent event) {
        if (mHost.mPassive || !mHost.isEnabled()) return false;
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            mInterceptDownX = event.getX();
            mInterceptDownY = event.getY();
            mHasInterceptDown = true;
            mChildCanScrollIntercept = false;
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (mChildCanScrollIntercept) {
                return false;
            }
            final float dx = event.getX() - mInterceptDownX;
            final float dy = event.getY() - mInterceptDownY;
            final boolean vertical = mHost.sceneLayout().isVerticalScroll();
            final float axisDelta = vertical ? dy : dx;
            final float crossDelta = vertical ? dx : dy;
            if (Math.abs(axisDelta) > Math.abs(crossDelta) && Math.abs(axisDelta) > mTouchSlop) {
                final int scrollDir = axisDelta > 0f ? -1 : 1;
                final int hitX = Math.round(mHasInterceptDown ? mInterceptDownX : event.getX());
                final int hitY = Math.round(mHasInterceptDown ? mInterceptDownY : event.getY());
                if (canChildScroll(mHost, false, vertical, scrollDir, hitX, hitY)) {
                    mChildCanScrollIntercept = true;
                    return false;
                }
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            mHasInterceptDown = false;
            mChildCanScrollIntercept = false;
        }
        final boolean consumed = observeGesture(event);
        if (consumed) {
            mHost.mAdapterViewInitializer.getChildTouchListener().setIsChildConsumingTouch(false);
        }
        return consumed || mHost.superOnInterceptTouchEvent(event);
    }

    void requestDisallowInterceptTouchEvent(final boolean disallowIntercept) {
        mHost.superRequestDisallowInterceptTouchEvent(disallowIntercept);
        mChildDisallowsIntercept = disallowIntercept;
        if (disallowIntercept) {
            mDisallowInterceptThisGesture = true;
            mTouchPredictionController.reset();
            mHost.framePipeline().clearDragPredictionAndInvalidateIfNeeded();
            flushPendingCoalescedDrag();
        }
    }

    void cancelCollectionTouch(final MotionEvent source) {
        final MotionEvent cancel = MotionEvent.obtain(source);
        try {
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            dispatchCollectionTouch(cancel);
        } finally {
            cancel.recycle();
        }
    }

    void cancelCollectionTouchWithoutSnap(final MotionEvent source) {
        final ChildTouchGestureListener listener =
                mHost.mAdapterViewInitializer.getChildTouchListener();
        listener.setSuppressSnapOnCancel(true);
        try {
            cancelCollectionTouch(source);
            listener.cancelTouchWithoutSnap();
        } finally {
            listener.setSuppressSnapOnCancel(false);
        }
    }

    void cancelActiveTouchOnDisable() {
        final AdapterViewInitializer<?> initializer = mHost.mAdapterViewInitializer;
        if (initializer == null) {
            return;
        }
        final LayoutManager<?> layoutManager = initializer.getLayoutManager();
        if (layoutManager != null) {
            layoutManager.clearPressedView();
        }
        final ChildTouchGestureListener listener = initializer.getChildTouchListener();
        listener.clearInitialTouchView();
        releasePreSlopDisallow();
        final boolean activeTouch =
                mPointerDown
                        || listener.isAFingerDown()
                        || mHasCoalescedDragPending
                        || mMultiPointerThisGesture
                        || mHost.hasNestedScrollingParent();
        if (!activeTouch) {
            return;
        }
        mTouchPredictionController.reset();
        mHasCoalescedDragPending = false;
        mHost.framePipeline().clearStagedDragPrediction();
        mHost.sceneLayout().setDragAdmissionMargins(0, 0);
        mHost.framePipeline().clearDragPredictionAndInvalidateIfNeeded();
        listener.clearPendingScrollDisplacement();
        if (mDispatchingTouch) {
            mDiscardTouchUntilDown = true;
            return;
        }
        final long now = SystemClock.uptimeMillis();
        final MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
        try {
            dispatchCollectionTouch(cancel);
        } finally {
            cancel.recycle();
        }
        mDiscardTouchUntilDown = true;
    }

    void cancelTouchMotion() {
        final ChildTouchGestureListener listener =
                mHost.mAdapterViewInitializer.getChildTouchListener();
        final CollectionFramePipeline pipeline = mHost.framePipeline();
        final boolean wasMoving =
                mHost.currentScrollState() != ScrollState.idle
                        || mHasCoalescedDragPending
                        || pipeline.mTelemetry.wasMovingForWorkloadHint();
        final boolean hadActiveEdges = mHost.edges().isActive();
        final boolean activeGesture =
                mPointerDown
                        || listener.isAFingerDown()
                        || mHasCoalescedDragPending
                        || mMultiPointerThisGesture;
        if (wasMoving) {
            pipeline.mTelemetry.markMovingForWorkloadHint();
        }
        releasePreSlopDisallow();
        mHost.prefetchCoordinator().cancelPrefetch();
        mTouchPredictionController.reset();
        mHasCoalescedDragPending = false;
        pipeline.clearStagedDragPrediction();
        mHost.sceneLayout().setDragAdmissionMargins(0, 0);
        pipeline.clearDragPredictionAndInvalidateIfNeeded();
        pipeline.mTelemetry.discardFlingLayers(false);
        final ItemGestures gestures = mHost.mItemGestures;
        if (gestures != null) gestures.cancel();
        final DragRangeSelectController dragSelect = mHost.getDragRangeSelectController();
        if (dragSelect != null) dragSelect.cancelActiveSelection();
        mHost.nestedDrag().stopFling();
        listener.clearPendingScrollDisplacement();
        listener.discreteScroll(0);
        if (activeGesture) {
            final long now = SystemClock.uptimeMillis();
            final MotionEvent cancel =
                    MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
            try {
                dispatchCollectionTouch(cancel);
            } finally {
                cancel.recycle();
            }
            mDiscardTouchUntilDown = true;
        } else if (wasMoving || hadActiveEdges) {
            mHost.edges().release();
            if (mHost.currentScrollState() == ScrollState.idle) {
                pipeline.onTouchMotionSettledAtRest(wasMoving, true);
            }
        }
    }

    boolean coalesceTouchDragFrame() {
        if (!canCoalesceTouchDrag()) {
            return false;
        }
        mHost.mFramePipeline.mTelemetry.markMovingForWorkloadHint();
        mHasCoalescedDragPending = true;
        mHost.requestAnimationFrame();
        return true;
    }

    void flushPendingCoalescedDrag() {
        final ChildTouchGestureListener listener =
                mHost.mAdapterViewInitializer != null
                        ? mHost.mAdapterViewInitializer.getChildTouchListener()
                        : null;
        final LayoutManager<?> layoutManager =
                mHost.mAdapterViewInitializer != null
                        ? mHost.mAdapterViewInitializer.getLayoutManager()
                        : null;
        final boolean hadCoalescedPending = mHasCoalescedDragPending;
        final boolean hadAdmissionMargins =
                layoutManager != null && layoutManager.hasDragAdmissionMargins();
        mHasCoalescedDragPending = false;
        if (!hadCoalescedPending && !hadAdmissionMargins) {
            return;
        }
        final boolean hasPendingDisplacement =
                hadCoalescedPending && listener != null && listener.hasPendingScrollDisplacement();
        if (hasPendingDisplacement) {
            final int requestedDistance = -listener.pendingScrollDisplacement();
            final boolean previousFlushing = mFlushingCoalescedDrag;
            mFlushingCoalescedDrag = true;
            final int appliedDistance;
            try {
                appliedDistance = mHost.mFramePipeline.layoutTouchDrag();
            } finally {
                mFlushingCoalescedDrag = previousFlushing;
            }
            final int consumed = NestedDrag.clampConsumption(requestedDistance, appliedDistance);
            final int remainder = requestedDistance - consumed;
            if (remainder != 0) {
                mHost.edges().pull(remainder, mLastTouchCrossAxisPx, mHasLastTouchCrossAxis);
            }
            return;
        }
        if (hadAdmissionMargins) {
            if (mHost.isAttachedToWindow() && (mHost.isLaidOut() || mHost.hasDrawnCells())) {
                final boolean previousFlushing = mFlushingCoalescedDrag;
                mFlushingCoalescedDrag = true;
                try {
                    mHost.mFramePipeline.layoutTouchDrag();
                } finally {
                    mFlushingCoalescedDrag = previousFlushing;
                }
            } else {
                mHost.framePipeline().clearStagedDragPrediction();
                layoutManager.setDragAdmissionMargins(0, 0);
            }
        }
    }

    void flushAdmissionMarginsForStopScroll(final LayoutManager<?> layout) {
        final boolean previousFlushing = mFlushingCoalescedDrag;
        mFlushingCoalescedDrag = true;
        mHost.framePipeline().clearStagedDragPrediction();
        layout.setDragAdmissionMargins(0, 0);
        try {
            mHost.mFramePipeline.layoutTouchDrag();
        } finally {
            mFlushingCoalescedDrag = previousFlushing;
        }
        mTouchPredictionController.reset();
    }

    void clearDragPredictionOnNestedConsumption() {
        mTouchPredictionController.reset();
        mHost.framePipeline().clearDragPredictionAndInvalidateIfNeeded();
    }

    float computeRawDragPredictionOffset(
            final LayoutManager<?> layoutManager,
            final ThermalGovernor.Tier thermalTier,
            final long physicsTimeNanos,
            final long frameTimeNanos) {
        if (!mTouchPredictionEnabled
                || mHost.mMotionHost.getItemMotionPolicy() != null
                || mHost.mPassive
                || mHost.hasSceneHost()
                || !mPointerDown
                || mFlushingCoalescedDrag
                || layoutManager == null
                || !layoutManager.supportsSubpixelCanvasTranslation()
                || mHost.edges().isActive()
                || mHost.nestedDrag().hasNestedParent()
                || mHost.nestedDrag().wasParentConsumedThisGesture()
                || mDisallowInterceptThisGesture
                || mMultiPointerThisGesture
                || thermalTier == ThermalGovernor.Tier.SEVERE
                || (mHost.mItemGestures != null && mHost.mItemGestures.hasActiveDropTarget())
                || mHost.getVisibility() != View.VISIBLE
                || !mHost.isShown()) {
            return 0f;
        }
        final long frameIntervalNanos = mHost.mFramePipeline.mTelemetry.displayFrameIntervalNanos();
        final long targetPresentationNanos =
                physicsTimeNanos > frameTimeNanos
                        ? physicsTimeNanos
                        : TouchPredictionController.safeAddNanos(
                                frameTimeNanos, frameIntervalNanos);
        final float density = mHost.getResources().getDisplayMetrics().density;
        final ScrollTrajectoryPredictor predictor = mHost.trajectoryPredictor();
        return mTouchPredictionController.computePredictionOffset(
                frameTimeNanos,
                targetPresentationNanos,
                frameIntervalNanos,
                density,
                predictor,
                Integer.MAX_VALUE,
                predictor.confirmedDirection());
    }

    float clampDragPredictionForStaging(
            final LayoutManager<?> layoutManager,
            final float rawPrediction,
            final int animationId) {
        if (rawPrediction == 0f || !Float.isFinite(rawPrediction) || layoutManager == null) {
            return 0f;
        }
        final int motionDir = rawPrediction > 0f ? 1 : -1;
        final int remainingHeadroomPx =
                layoutManager.getRemainingDragHeadroomPxForStaging(motionDir, animationId);
        return clampToHeadroom(rawPrediction, remainingHeadroomPx);
    }

    float finalizeDragPredictionOffset(
            final LayoutManager<?> layoutManager,
            final float rawPrediction,
            final float stagedPrediction,
            final ScrollState scrollStateAtTheEnd,
            final boolean boundaryClampedFrame) {
        if (rawPrediction == 0f
                || stagedPrediction == 0f
                || !Float.isFinite(rawPrediction)
                || !Float.isFinite(stagedPrediction)
                || scrollStateAtTheEnd != ScrollState.dragging
                || boundaryClampedFrame
                || layoutManager == null
                || !mTouchPredictionEnabled
                || mHost.mMotionHost.getItemMotionPolicy() != null
                || mHost.mPassive
                || mHost.hasSceneHost()
                || !mPointerDown
                || mFlushingCoalescedDrag
                || mHost.edges().isActive()
                || mHost.nestedDrag().hasNestedParent()
                || mHost.nestedDrag().wasParentConsumedThisGesture()
                || mDisallowInterceptThisGesture
                || mMultiPointerThisGesture) {
            return 0f;
        }
        final int motionDir = rawPrediction > 0f ? 1 : -1;
        final int remainingHeadroomPx = layoutManager.getRemainingDragHeadroomPx(motionDir);
        if (remainingHeadroomPx <= 0) {
            return 0f;
        }
        final int materializedLimitPx = (int) Math.ceil(Math.abs(stagedPrediction));
        final int effectiveLimitPx = Math.min(remainingHeadroomPx, materializedLimitPx);
        return clampToHeadroom(rawPrediction, effectiveLimitPx);
    }

    private boolean dispatchCollectionTouch(final MotionEvent event) {
        final int action = event.getActionMasked();
        final CollectionFramePipeline pipeline = mHost.framePipeline();
        final boolean wasMovingBeforeTouchEnd =
                (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP)
                        && (mHost.currentScrollState() != ScrollState.idle
                                || pipeline.mTelemetry.wasMovingForWorkloadHint());
        if (action == MotionEvent.ACTION_DOWN) {
            beginTouchDownState(event);
            if (mTouchPredictionEnabled && !mMultiPointerThisGesture) {
                recordTouchPredictionSample(event);
            }
        } else if (action == MotionEvent.ACTION_POINTER_DOWN
                || action == MotionEvent.ACTION_POINTER_UP
                || event.getPointerCount() != 1) {
            handleMultiPointerTransition();
        } else if (action == MotionEvent.ACTION_MOVE) {
            evaluateSubSlopPreDisallow(event);
            if (mTouchPredictionEnabled
                    && !mMultiPointerThisGesture
                    && !mDisallowInterceptThisGesture) {
                requestUnbufferedDispatchIfEligible(event);
                recordTouchPredictionSample(event);
            }
        } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
            releasePreSlopDisallow();
            mTouchPredictionController.reset();
            pipeline.clearDragPredictionAndInvalidateIfNeeded();
            flushPendingCoalescedDrag();
        }
        mDispatchingTouch = true;
        mGestureObserved = false;
        mHandledOwnTouch = false;
        final boolean handled;
        try {
            handled = mHost.mMotionHost.mHitTestRouter.dispatchTouchWithCulling(event, action);
        } finally {
            mDispatchingTouch = false;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            if (mHost.isEnabled()) {
                mHost.nestedDrag().start();
                if (mHost.nestedDrag().hasNestedParent()) {
                    mTouchPredictionController.reset();
                } else {
                    maybeClaimScopedHorizontalPreSlopDisallow(event);
                    if (mTouchPredictionEnabled
                            && !mHost.isNestedScrollingEnabled()
                            && !mMultiPointerThisGesture
                            && !mDisallowInterceptThisGesture) {
                        requestUnbufferedDispatchIfEligible(event);
                    }
                }
                mHost.mAdapterViewInitializer
                        .getChildTouchListener()
                        .setIsChildConsumingTouch(handled && !mHandledOwnTouch);
            } else {
                releasePreSlopDisallow();
                mPointerDown = false;
                mDisallowInterceptThisGesture = false;
                mChildDisallowsIntercept = false;
                mMultiPointerThisGesture = false;
                mUnbufferedRequestedThisGesture = false;
                mHasLastTouchCrossAxis = false;
                mHost.nestedDrag().resetGestureState();
                mHost.stopNestedScroll();
                pipeline.mTelemetry.onIdleFrameRate();
            }
        } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
            finishTouchEndState(wasMovingBeforeTouchEnd, true);
        }
        return true;
    }

    private void beginTouchDownState(final MotionEvent event) {
        final CollectionFramePipeline pipeline = mHost.framePipeline();
        final boolean wasIdle = mHost.currentScrollState() == ScrollState.idle;
        releasePreSlopDisallow();
        mPointerDown = true;
        mDisallowInterceptThisGesture = false;
        mMultiPointerThisGesture = event.getPointerCount() != 1;
        mUnbufferedRequestedThisGesture = false;
        mHasCoalescedDragPending = false;
        mHasLastTouchCrossAxis = false;
        mHost.nestedDrag().resetGestureState();
        mHost.trajectoryPredictor().reset();
        mTouchPredictionController.reset();
        pipeline.onTouchDown(wasIdle);
    }

    private void handleMultiPointerTransition() {
        releasePreSlopDisallow();
        mMultiPointerThisGesture = true;
        mTouchPredictionController.reset();
        mHost.framePipeline().clearDragPredictionAndInvalidateIfNeeded();
        flushPendingCoalescedDrag();
    }

    private void finishTouchEndState(
            final boolean wasMovingBeforeTouchEnd, final boolean releaseEdgesAndNested) {
        releasePreSlopDisallow();
        mPointerDown = false;
        mDisallowInterceptThisGesture = false;
        mChildDisallowsIntercept = false;
        mMultiPointerThisGesture = false;
        mUnbufferedRequestedThisGesture = false;
        mHasLastTouchCrossAxis = false;
        mHasInterceptDown = false;
        mChildCanScrollIntercept = false;
        mHost.nestedDrag().resetGestureState();
        if (releaseEdgesAndNested) {
            mHost.edges().release();
            mHost.stopNestedScroll();
        }
        if (mHost.currentScrollState() == ScrollState.idle) {
            mHost.framePipeline()
                    .onTouchMotionSettledAtRest(wasMovingBeforeTouchEnd, releaseEdgesAndNested);
        }
    }

    private boolean observeGesture(final MotionEvent event) {
        if (!mDispatchingTouch || !mGestureObserved) {
            mGestureConsumed = mHost.nestedDrag().observe(mHost.mAdapterViewInitializer, event);
            mGestureObserved = true;
        }
        return mGestureConsumed;
    }

    private boolean canCoalesceTouchDrag() {
        return mTouchPredictionEnabled
                && !mHost.mPassive
                && !mHost.hasSceneHost()
                && mHost.isAttachedToWindow()
                && mHost.nestedDrag() != null
                && !mHost.nestedDrag().hasNestedParent()
                && !mDisallowInterceptThisGesture
                && !mMultiPointerThisGesture;
    }

    private void requestUnbufferedDispatchIfEligible(final MotionEvent event) {
        if (mUnbufferedRequestedThisGesture
                || !mTouchPredictionEnabled
                || mHost.mPassive
                || mHost.hasSceneHost()
                || mDisallowInterceptThisGesture
                || mMultiPointerThisGesture
                || mHost.nestedDrag().hasNestedParent()
                || event.getPointerCount() != 1) {
            return;
        }
        mUnbufferedRequestedThisGesture = true;
        mHost.requestUnbufferedDispatch(event);
    }

    private void recordTouchPredictionSample(final MotionEvent event) {
        if (mHost.hasSceneHost() || mHost.nestedDrag().hasNestedParent()) {
            return;
        }
        final boolean vertical = mHost.sceneLayout().isVerticalScroll();
        mLastTouchCrossAxisPx = vertical ? event.getX(0) : event.getY(0);
        mHasLastTouchCrossAxis = true;
        mTouchPredictionController.recordMotionEvent(event, vertical, mHost.trajectoryPredictor());
        final float activePrediction = mHost.framePipeline().dragPredictionOffset();
        if (activePrediction != 0f) {
            final float lastRawDelta = mTouchPredictionController.lastRawDeltaPx();
            final boolean microReversal =
                    lastRawDelta != 0f && lastRawDelta * activePrediction < 0f;
            final boolean holdStale =
                    mTouchPredictionController.isHoldStale(
                            mTouchPredictionController.lastSampleTimeNanos());
            if (microReversal || holdStale) {
                mHost.framePipeline().clearDragPredictionAndInvalidateIfNeeded();
            }
        }
    }

    private void maybeClaimScopedHorizontalPreSlopDisallow(final MotionEvent downEvent) {
        if (mMultiPointerThisGesture || mHost.hasNestedScrollingParent()) {
            return;
        }
        final LayoutManager<?> layout = mHost.sceneLayout();
        if (layout == null || layout.isVerticalScroll()) {
            return;
        }
        if (!mHost.canScrollHorizontally(-1) && !mHost.canScrollHorizontally(1)) {
            return;
        }
        final ViewParent parent = mHost.getParent();
        if (parent == null || !hasHorizontallyScrollableAncestor(parent)) {
            return;
        }
        mPreSlopOriginX = downEvent.getX();
        mPreSlopOriginY = downEvent.getY();
        mPreSlopDisallowParent = true;
        parent.requestDisallowInterceptTouchEvent(true);
    }

    private void evaluateSubSlopPreDisallow(final MotionEvent moveEvent) {
        if (!mPreSlopDisallowParent) {
            return;
        }
        final float dx = moveEvent.getX() - mPreSlopOriginX;
        final float dy = moveEvent.getY() - mPreSlopOriginY;
        final float absX = Math.abs(dx);
        final float absY = Math.abs(dy);
        if (Math.max(absX, absY) < mHalfTouchSlop) {
            return;
        }
        final boolean crossAxis = absY > absX;
        final int scrollDir = dx < 0f ? 1 : (dx > 0f ? -1 : 0);
        final boolean atBoundary = scrollDir != 0 && !mHost.canScrollHorizontally(scrollDir);
        if (crossAxis || atBoundary) {
            releasePreSlopDisallow();
        } else if (absX > mTouchSlop) {
            // Slop crossed along a scrollable horizontal axis; Layer A now holds disallow.
            mPreSlopDisallowParent = false;
        }
    }

    private void releasePreSlopDisallow() {
        if (!mPreSlopDisallowParent) {
            return;
        }
        mPreSlopDisallowParent = false;
        final ViewParent parent = mHost.getParent();
        if (parent != null) {
            parent.requestDisallowInterceptTouchEvent(false);
        }
    }

    static boolean hasHorizontallyScrollableAncestor(final ViewParent start) {
        for (ViewParent parent = start; parent instanceof View; parent = parent.getParent()) {
            final View view = (View) parent;
            if (view.canScrollHorizontally(-1) || view.canScrollHorizontally(1)) {
                return true;
            }
        }
        return false;
    }

    private static boolean canChildScroll(
            final View view,
            final boolean checkSelf,
            final boolean vertical,
            final int direction,
            final int x,
            final int y) {
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            final int scrollX = group.getScrollX();
            final int scrollY = group.getScrollY();
            for (int index = group.getChildCount() - 1; index >= 0; index--) {
                final View child = group.getChildAt(index);
                if (child == null || child.getVisibility() != View.VISIBLE) {
                    continue;
                }
                final int childLeft = child.getLeft() + Math.round(child.getTranslationX());
                final int childTop = child.getTop() + Math.round(child.getTranslationY());
                final int childRight = childLeft + child.getWidth();
                final int childBottom = childTop + child.getHeight();
                final int localX = x + scrollX;
                final int localY = y + scrollY;
                if (localX >= childLeft
                        && localX < childRight
                        && localY >= childTop
                        && localY < childBottom
                        && canChildScroll(
                                child,
                                true,
                                vertical,
                                direction,
                                localX - childLeft,
                                localY - childTop)) {
                    return true;
                }
            }
        }
        if (!checkSelf || !view.isEnabled()) {
            return false;
        }
        // Plain TextView subclasses (e.g. Button) inherit TextView's computeVerticalScrollRange()
        // and report canScrollVertically(+1) == true whenever text overflows a tight height even
        // though they have no MovementMethod and cannot consume touch drags.
        if (view instanceof TextView && ((TextView) view).getMovementMethod() == null) {
            return false;
        }
        return vertical
                ? view.canScrollVertically(direction)
                : view.canScrollHorizontally(direction);
    }

    private static float clampToHeadroom(final float rawPrediction, final int maxHeadroomPx) {
        if (maxHeadroomPx <= 0 || rawPrediction == 0f || !Float.isFinite(rawPrediction)) {
            return 0f;
        }
        final float limit = (float) maxHeadroomPx;
        final float clamped =
                rawPrediction > 0f
                        ? Math.min(rawPrediction, limit)
                        : Math.max(rawPrediction, -limit);
        return clamped == 0f ? 0f : clamped;
    }
}
