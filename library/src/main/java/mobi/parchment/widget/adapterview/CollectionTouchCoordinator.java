// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;

/**
 * Coordinates touch event dispatch, the 3-layer nested touch-intercept contract (child-scroll
 * deferral + scoped horizontal {@code ViewPager2}-ancestor pre-slop disallow with sub-slop
 * cross-axis/boundary release), touch drag coalescing, and visual drag prediction for {@link
 * AbstractAdapterView}.
 */
final class CollectionTouchCoordinator {
    private final AbstractAdapterView<?, ?> mHost;
    private final int mTouchSlop;
    private final float mHalfTouchSlop;

    private TouchPredictionController mTouchPredictionController;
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
    private View mInterceptTarget;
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
        return mTouchPredictionEnabled
                && mTouchPredictionController != null
                && mTouchPredictionController.hasFedPredictor();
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
        if (enabled) {
            ensureTouchPredictionController();
        } else {
            resetTouchPrediction();
            mHost.mFramePipeline.clearDragPredictionAndInvalidateIfNeeded();
            flushPendingCoalescedDrag();
            mUnbufferedRequestedThisGesture = false;
        }
    }

    private TouchPredictionController ensureTouchPredictionController() {
        if (mTouchPredictionController == null) {
            mTouchPredictionController = new TouchPredictionController(mHost.getContext());
        }
        return mTouchPredictionController;
    }

    private void resetTouchPrediction() {
        if (mTouchPredictionController != null) {
            mTouchPredictionController.reset();
        }
    }

    void resetPredictionOnVisibilityLoss() {
        resetTouchPrediction();
    }

    void resetOnDetach() {
        releasePreSlopDisallow();
        mPointerDown = false;
        resetTouchPrediction();
        mDisallowInterceptThisGesture = false;
        mChildDisallowsIntercept = false;
        mMultiPointerThisGesture = false;
        mUnbufferedRequestedThisGesture = false;
        mHasCoalescedDragPending = false;
        mHasLastTouchCrossAxis = false;
        mInterceptTarget = null;
        mChildCanScrollIntercept = false;
    }

    void resetOnPassiveToggle() {
        mInterceptTarget = null;
        releasePreSlopDisallow();
        mPointerDown = false;
        resetTouchPrediction();
        mDisallowInterceptThisGesture = false;
        mMultiPointerThisGesture = false;
        mUnbufferedRequestedThisGesture = false;
        mHasCoalescedDragPending = false;
        mHasLastTouchCrossAxis = false;
    }

    void resetOnSceneHostAttach() {
        resetTouchPrediction();
        mHasCoalescedDragPending = false;
        mHost.mAdapterViewInitializer.getChildTouchListener().clearPendingScrollDisplacement();
    }

    void resetOnAdapterOrDataChange() {
        mInterceptTarget = null;
        resetTouchPrediction();
        mHasCoalescedDragPending = false;
        mHost.mAdapterViewInitializer.getChildTouchListener().clearPendingScrollDisplacement();
    }

    void resetOnConfigurationChange() {
        cancelTouchMotion();
        resetTouchPrediction();
        mHasCoalescedDragPending = false;
        mHost.mAdapterViewInitializer.getChildTouchListener().clearPendingScrollDisplacement();
    }

    boolean dispatchTouchEvent(final MotionEvent event) {
        if (mHost.mPassive || !mHost.isEnabled()) return false;
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            mChildDisallowsIntercept = false;
            mHost.mGenericScroll.reset();
            mHost.mFocusCoordinator.cancelTabReveal();
        }
        if (mDiscardTouchUntilDown) {
            if (action != MotionEvent.ACTION_DOWN) return true;
            mDiscardTouchUntilDown = false;
        }
        if (mHost.extensions().dispatchTouchEvent(event)) return true;
        if (!mHost.extensions().hasCapability(CollectionHostExtension.CAP_CLICK)
                || action != MotionEvent.ACTION_UP) {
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
        final CollectionFramePipeline pipeline = mHost.mFramePipeline;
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
                resetTouchPrediction();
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
            mInterceptTarget =
                    mHost.mMotionHost.mHitTestRouter.findDragTarget(
                            mInterceptDownX, mInterceptDownY);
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
                if (mInterceptTarget != null
                        && mHost.mMotionHost.mHitTestRouter.canScrollAlongDrag(
                                mInterceptTarget,
                                mInterceptDownX,
                                mInterceptDownY,
                                event.getX(),
                                event.getY())) {
                    mInterceptTarget = null;
                    mChildCanScrollIntercept = true;
                    return false;
                }
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            mInterceptTarget = null;
            mChildCanScrollIntercept = false;
        }
        final boolean consumed = observeGesture(event);
        if (consumed) {
            mInterceptTarget = null;
            mHost.mAdapterViewInitializer.getChildTouchListener().setIsChildConsumingTouch(false);
        }
        return consumed || mHost.superOnInterceptTouchEvent(event);
    }

    void requestDisallowInterceptTouchEvent(final boolean disallowIntercept) {
        mHost.superRequestDisallowInterceptTouchEvent(disallowIntercept);
        mChildDisallowsIntercept = disallowIntercept;
        if (disallowIntercept) {
            mDisallowInterceptThisGesture = true;
            resetTouchPrediction();
            mHost.mFramePipeline.clearDragPredictionAndInvalidateIfNeeded();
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
        mInterceptTarget = null;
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
        resetTouchPrediction();
        mHasCoalescedDragPending = false;
        mHost.mFramePipeline.clearStagedDragPrediction();
        mHost.sceneLayout().mWindow.setDragAdmissionMargins(0, 0);
        mHost.mFramePipeline.clearDragPredictionAndInvalidateIfNeeded();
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
        cancelTouchMotion(HostLifecycleHub.EVENT_INTERACTION_CANCELLED);
    }

    void cancelTouchMotion(final int reason) {
        mInterceptTarget = null;
        final ChildTouchGestureListener listener =
                mHost.mAdapterViewInitializer.getChildTouchListener();
        final CollectionFramePipeline pipeline = mHost.mFramePipeline;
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
        mHost.mPrefetchCoordinator.cancelPrefetch();
        resetTouchPrediction();
        mHasCoalescedDragPending = false;
        pipeline.clearStagedDragPrediction();
        mHost.sceneLayout().mWindow.setDragAdmissionMargins(0, 0);
        pipeline.clearDragPredictionAndInvalidateIfNeeded();
        pipeline.mTelemetry.discardFlingLayers(false);
        mHost.extensions().dispatchHostEvent(reason);
        mHost.mNestedDrag.stopFling();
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
                layoutManager != null && layoutManager.mWindow.hasDragAdmissionMargins();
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
            if (mHost.isAttachedToWindow()
                    && (mHost.isLaidOut() || !mHost.sceneLayout().mCells.isEmpty())) {
                final boolean previousFlushing = mFlushingCoalescedDrag;
                mFlushingCoalescedDrag = true;
                try {
                    mHost.mFramePipeline.layoutTouchDrag();
                } finally {
                    mFlushingCoalescedDrag = previousFlushing;
                }
            } else {
                mHost.mFramePipeline.clearStagedDragPrediction();
                layoutManager.mWindow.setDragAdmissionMargins(0, 0);
            }
        }
    }

    void flushAdmissionMarginsForStopScroll(final LayoutManager<?> layout) {
        final boolean previousFlushing = mFlushingCoalescedDrag;
        mFlushingCoalescedDrag = true;
        mHost.mFramePipeline.clearStagedDragPrediction();
        layout.mWindow.setDragAdmissionMargins(0, 0);
        try {
            mHost.mFramePipeline.layoutTouchDrag();
        } finally {
            mFlushingCoalescedDrag = previousFlushing;
        }
        resetTouchPrediction();
    }

    void clearDragPredictionOnNestedConsumption() {
        resetTouchPrediction();
        mHost.mFramePipeline.clearDragPredictionAndInvalidateIfNeeded();
    }

    float computeRawDragPredictionOffset(
            final LayoutManager<?> layoutManager,
            final ThermalGovernor.Tier thermalTier,
            final long physicsTimeNanos,
            final long frameTimeNanos) {
        final TouchPredictionController controller = mTouchPredictionController;
        if (!mTouchPredictionEnabled
                || controller == null
                || mHost.mMotionHost.mSpatialHost.mItemMotionPolicy != null
                || mHost.mPassive
                || mHost.mSceneHost != null
                || !mPointerDown
                || mFlushingCoalescedDrag
                || layoutManager == null
                || !layoutManager.supportsSubpixelCanvasTranslation()
                || mHost.edges().isActive()
                || mHost.mNestedDrag.hasNestedParent()
                || mHost.mNestedDrag.wasParentConsumedThisGesture()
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
        final ScrollTrajectoryPredictor predictor = mHost.mTrajectoryPredictor;
        return controller.computePredictionOffset(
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
                layoutManager.mMetrics.getRemainingDragHeadroomPxForStaging(motionDir, animationId);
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
                || mHost.mMotionHost.mSpatialHost.mItemMotionPolicy != null
                || mHost.mPassive
                || mHost.mSceneHost != null
                || !mPointerDown
                || mFlushingCoalescedDrag
                || mHost.edges().isActive()
                || mHost.mNestedDrag.hasNestedParent()
                || mHost.mNestedDrag.wasParentConsumedThisGesture()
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
        final CollectionFramePipeline pipeline = mHost.mFramePipeline;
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
            resetTouchPrediction();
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
                mHost.mNestedDrag.start();
                if (mHost.mNestedDrag.hasNestedParent()) {
                    resetTouchPrediction();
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
                mHost.mNestedDrag.resetGestureState();
                mHost.stopNestedScroll();
                pipeline.mTelemetry.onIdleFrameRate();
            }
        } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
            finishTouchEndState(wasMovingBeforeTouchEnd, true);
        }
        return true;
    }

    private void beginTouchDownState(final MotionEvent event) {
        final CollectionFramePipeline pipeline = mHost.mFramePipeline;
        final boolean wasIdle = mHost.currentScrollState() == ScrollState.idle;
        releasePreSlopDisallow();
        mPointerDown = true;
        mDisallowInterceptThisGesture = false;
        mMultiPointerThisGesture = event.getPointerCount() != 1;
        mUnbufferedRequestedThisGesture = false;
        mHasCoalescedDragPending = false;
        mHasLastTouchCrossAxis = false;
        mHost.mNestedDrag.resetGestureState();
        mHost.mTrajectoryPredictor.reset();
        resetTouchPrediction();
        pipeline.onTouchDown(wasIdle);
    }

    private void handleMultiPointerTransition() {
        releasePreSlopDisallow();
        mMultiPointerThisGesture = true;
        resetTouchPrediction();
        mHost.mFramePipeline.clearDragPredictionAndInvalidateIfNeeded();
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
        mInterceptTarget = null;
        mChildCanScrollIntercept = false;
        mHost.mNestedDrag.resetGestureState();
        if (releaseEdgesAndNested) {
            mHost.edges().release();
            mHost.stopNestedScroll();
        }
        if (mHost.currentScrollState() == ScrollState.idle) {
            mHost.mFramePipeline.onTouchMotionSettledAtRest(
                    wasMovingBeforeTouchEnd, releaseEdgesAndNested);
        }
    }

    private boolean observeGesture(final MotionEvent event) {
        if (!mDispatchingTouch || !mGestureObserved) {
            mGestureConsumed = mHost.mNestedDrag.observe(mHost.mAdapterViewInitializer, event);
            mGestureObserved = true;
        }
        return mGestureConsumed;
    }

    private boolean canCoalesceTouchDrag() {
        return mTouchPredictionEnabled
                && !mHost.mPassive
                && mHost.mSceneHost == null
                && mHost.isAttachedToWindow()
                && mHost.mNestedDrag != null
                && !mHost.mNestedDrag.hasNestedParent()
                && !mDisallowInterceptThisGesture
                && !mMultiPointerThisGesture;
    }

    private void requestUnbufferedDispatchIfEligible(final MotionEvent event) {
        if (mUnbufferedRequestedThisGesture
                || !mTouchPredictionEnabled
                || mHost.mPassive
                || mHost.mSceneHost != null
                || mDisallowInterceptThisGesture
                || mMultiPointerThisGesture
                || mHost.mNestedDrag.hasNestedParent()
                || event.getPointerCount() != 1) {
            return;
        }
        mUnbufferedRequestedThisGesture = true;
        mHost.requestUnbufferedDispatch(event);
    }

    private void recordTouchPredictionSample(final MotionEvent event) {
        if (mHost.mSceneHost != null || mHost.mNestedDrag.hasNestedParent()) {
            return;
        }
        final TouchPredictionController controller = ensureTouchPredictionController();
        final boolean vertical = mHost.sceneLayout().isVerticalScroll();
        mLastTouchCrossAxisPx = vertical ? event.getX(0) : event.getY(0);
        mHasLastTouchCrossAxis = true;
        controller.recordMotionEvent(event, vertical, mHost.mTrajectoryPredictor);
        final float activePrediction = mHost.mFramePipeline.dragPredictionOffset();
        if (activePrediction != 0f) {
            final float lastRawDelta = controller.lastRawDeltaPx();
            final boolean microReversal =
                    lastRawDelta != 0f && lastRawDelta * activePrediction < 0f;
            final boolean holdStale = controller.isHoldStale(controller.lastSampleTimeNanos());
            if (microReversal || holdStale) {
                mHost.mFramePipeline.clearDragPredictionAndInvalidateIfNeeded();
            }
        }
    }

    private void maybeClaimScopedHorizontalPreSlopDisallow(final MotionEvent downEvent) {
        if (mMultiPointerThisGesture || mHost.hasNestedScrollingParent()) {
            return;
        }
        final ViewParent parent = mHost.getParent();
        if (parent == null || !hasHorizontallyScrollableAncestor(parent)) {
            return;
        }
        // Ask only after startNestedScroll. DOWN may have just established a nested parent.
        if (!canHandleHorizontalDrag(-1) && !canHandleHorizontalDrag(1)) {
            return;
        }
        mPreSlopOriginX = downEvent.getX();
        mPreSlopOriginY = downEvent.getY();
        mPreSlopDisallowParent = true;
        parent.requestDisallowInterceptTouchEvent(true);
    }

    private boolean canHandleHorizontalDrag(final int scrollDirection) {
        final LayoutManager<?> layout = mHost.sceneLayout();
        if (layout == null) return false;
        if (!layout.isVerticalScroll() && mHost.canScrollHorizontally(scrollDirection)) return true;
        final int swipeDirection = scrollDirection > 0 ? View.FOCUS_LEFT : View.FOCUS_RIGHT;
        return mHost.extensions().canSwipeHorizontally(swipeDirection);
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
        final boolean atBoundary = scrollDir != 0 && !canHandleHorizontalDrag(scrollDir);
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
