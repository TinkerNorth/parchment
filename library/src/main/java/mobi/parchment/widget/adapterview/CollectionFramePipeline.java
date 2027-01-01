// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.Build;
import android.widget.AdapterView;

/**
 * Drives VSync animation scheduling, layout-frame execution with integer re-entrancy depth ({@code
 * mLayoutFrameDepth}), subpixel/drag-prediction render offsets, and programmatic scroll/seek
 * coordination for {@link AbstractAdapterView}.
 */
final class CollectionFramePipeline {
    static final long WORKLOAD_HINT_COOLDOWN_NANOS =
            CollectionViewportTelemetry.WORKLOAD_HINT_COOLDOWN_NANOS;
    static final long POST_IDLE_REST_NANOS = CollectionViewportTelemetry.POST_IDLE_REST_NANOS;

    private final AbstractAdapterView<?, ?> mHost;
    private final VsyncFrameScheduler mVsyncScheduler;
    private final ScrollListenerDispatcher mScrollListenerDispatcher;
    final CollectionViewportTelemetry mTelemetry;
    final CollectionProgrammaticScrollDriver mScrollDriver;

    private boolean mAnimationFrameRequested;
    private boolean mHasActiveVsyncFrame;
    private long mActivePresentationTimeNanos;
    private long mActiveFrameTimeNanos;
    private long mActiveDeadlineNanos;
    private boolean mHasPendingVsyncFrame;
    private long mPendingVsyncPresentationNanos;
    private long mPendingVsyncFrameTimeNanos;
    private long mPendingVsyncDeadlineNanos;
    private long mCurrentFrameTimeNanos;
    private long mCurrentDeadlineNanos;
    private long mCurrentPhysicsTimeNanos;
    private int mLastPhysicalFrameDisplacement;
    private int mLayoutFrameDepth;
    private boolean mLastLayoutFrameAborted;
    private boolean mHasPendingDataSetChange;
    private int mLastLaidOutAdapterCount = AdapterView.INVALID_POSITION;
    private boolean mScrollBarAwakenedThisFrame;

    private float mSubpixelOffset;
    private float mDragPredictionOffset;
    private float mStagedDragPredictionOffset;
    private boolean mRenderOffsetChanged;

    CollectionFramePipeline(
            final AbstractAdapterView<?, ?> host,
            final Context context,
            final VsyncFrameScheduler vsyncScheduler,
            final ScrollListenerDispatcher scrollListenerDispatcher,
            final FlingLayerCache.Host flingHost,
            final ViewportObservers.Source viewportSource,
            final Runnable clearJumpVoteRunnable,
            final Runnable scrollA11yRunnable) {
        mHost = host;
        mVsyncScheduler = vsyncScheduler;
        mScrollListenerDispatcher = scrollListenerDispatcher;
        mTelemetry =
                new CollectionViewportTelemetry(
                        host,
                        this,
                        context,
                        flingHost,
                        viewportSource,
                        clearJumpVoteRunnable,
                        scrollA11yRunnable);
        mScrollDriver =
                new CollectionProgrammaticScrollDriver(
                        host, this, mTelemetry, scrollListenerDispatcher);
    }

    boolean isInLayoutFrame() {
        return mLayoutFrameDepth > 0;
    }

    boolean isAnimationFrameRequested() {
        return mAnimationFrameRequested;
    }

    boolean lastLayoutFrameAborted() {
        return mLastLayoutFrameAborted;
    }

    boolean hasPendingDataSetChange() {
        return mHasPendingDataSetChange;
    }

    void markPendingDataSetChange() {
        mHasPendingDataSetChange = true;
    }

    int lastLaidOutAdapterCount() {
        return mLastLaidOutAdapterCount;
    }

    float subpixelOffset() {
        return mSubpixelOffset;
    }

    float dragPredictionOffset() {
        return mDragPredictionOffset;
    }

    float totalRenderOffset() {
        return mSubpixelOffset + mDragPredictionOffset;
    }

    float stagedRenderOffsetForAdmission() {
        return mSubpixelOffset + mStagedDragPredictionOffset;
    }

    void clearStagedDragPrediction() {
        mStagedDragPredictionOffset = 0f;
    }

    long currentFrameTimeNanos() {
        return mCurrentFrameTimeNanos != 0L ? mCurrentFrameTimeNanos : nowFrameTimeNanos();
    }

    long currentDeadlineNanos() {
        return mCurrentDeadlineNanos;
    }

    long currentPhysicsTimeNanos() {
        return mCurrentPhysicsTimeNanos != 0L ? mCurrentPhysicsTimeNanos : currentFrameTimeNanos();
    }

    long activeVsyncFrameTimeNanos() {
        return mHasActiveVsyncFrame ? mActiveFrameTimeNanos : 0L;
    }

    long activeVsyncDeadlineNanos() {
        return mHasActiveVsyncFrame ? mActiveDeadlineNanos : 0L;
    }

    int lastPhysicalFrameDisplacement() {
        return mLastPhysicalFrameDisplacement;
    }

    long nowFrameTimeNanos() {
        return mHasActiveVsyncFrame
                ? mActiveFrameTimeNanos
                : mHost.mAdapterViewInitializer != null
                        ? mHost.mAdapterViewInitializer.getChildTouchListener().nowNanos()
                        : ScrollAnimator.defaultNowNanos();
    }

    void onDetachedFromWindow() {
        mTelemetry.onDetachedFromWindow();
        mVsyncScheduler.cancel();
        mAnimationFrameRequested = false;
        mHasPendingVsyncFrame = false;
        mSubpixelOffset = 0f;
        mDragPredictionOffset = 0f;
        mStagedDragPredictionOffset = 0f;
        mRenderOffsetChanged = false;
    }

    void onVisibilityHidden() {
        clearDragPredictionAndInvalidateIfNeeded();
        mTelemetry.onVisibilityHidden();
    }

    void onPassiveChanged(final boolean passive) {
        final boolean hadRenderOffset = mSubpixelOffset != 0f || mDragPredictionOffset != 0f;
        mVsyncScheduler.cancel();
        mAnimationFrameRequested = false;
        mHasPendingVsyncFrame = false;
        mScrollBarAwakenedThisFrame = false;
        mSubpixelOffset = 0f;
        mDragPredictionOffset = 0f;
        mStagedDragPredictionOffset = 0f;
        mRenderOffsetChanged = false;
        mTelemetry.onPassiveChanged(passive);
        if (hadRenderOffset) {
            mHost.invalidate();
        }
    }

    void onAdapterSwapped() {
        mStagedDragPredictionOffset = 0f;
        clearDragPredictionAndInvalidateIfNeeded();
        mHasPendingVsyncFrame = false;
        setSubpixelOffset(0f);
        mTelemetry.onAdapterSwapped();
    }

    void onDataSetChanged() {
        mHasPendingDataSetChange = true;
        mStagedDragPredictionOffset = 0f;
        setDragPredictionOffset(0f);
        mTelemetry.onDataSetChanged();
    }

    void onItemsUpdatedStructureChanged(final AdapterUpdate update) {
        mHasPendingDataSetChange = true;
        mStagedDragPredictionOffset = 0f;
        clearDragPredictionAndInvalidateIfNeeded();
        mTelemetry.onItemsUpdatedStructureChanged(update);
    }

    void syncAfterRetainedWindow() {
        mTelemetry.syncAfterRetainedWindow();
        mScrollListenerDispatcher.dispatchItems(mHost);
        if (hasEnabledScrollBar()) {
            mHost.invalidate();
        }
    }

    void requestAnimationFrame() {
        if (mHost.mPassive) return;
        final AdapterAnimator animator = mHost.mAdapterViewInitializer.getChildTouchListener();
        if (ScrollState.from(animator.getState()) == ScrollState.settling) {
            mTelemetry.markSettlingStart(animator.nowNanos());
            if (!animator.isScrollAnimatorFinished()) {
                mTelemetry.markMovingForWorkloadHint();
            }
        }
        if (mAnimationFrameRequested) return;
        mAnimationFrameRequested = true;
        if (mHost.isAttachedToWindow()) {
            mVsyncScheduler.requestFrame();
        }
    }

    void onVsyncAnimationFrame(
            final long presentationTimeNanos, final long frameTimeNanos, final long deadlineNanos) {
        mActivePresentationTimeNanos = presentationTimeNanos;
        mActiveFrameTimeNanos = frameTimeNanos;
        mActiveDeadlineNanos = deadlineNanos;
        mHasActiveVsyncFrame = true;
        try {
            mHost.onAnimationFrame();
        } finally {
            mHasActiveVsyncFrame = false;
        }
    }

    void onAnimationFrame() {
        if (mHost.mPassive) return;
        mAnimationFrameRequested = false;
        if (mHost.isLayoutRequested()) {
            if (mHasActiveVsyncFrame) {
                mHasPendingVsyncFrame = true;
                mPendingVsyncPresentationNanos = mActivePresentationTimeNanos;
                mPendingVsyncFrameTimeNanos = mActiveFrameTimeNanos;
                mPendingVsyncDeadlineNanos = mActiveDeadlineNanos;
            }
            return;
        }
        final int applied =
                layoutFrame(
                        mHost.getLeft(), mHost.getTop(), mHost.getRight(), mHost.getBottom(), true);
        invalidateAfterLayoutFrame(false, applied != 0);
    }

    void cancelPendingAnimationFrameForLayout() {
        if (mAnimationFrameRequested) {
            mAnimationFrameRequested = false;
            mVsyncScheduler.cancel();
        }
    }

    int layoutFrame(
            final int left,
            final int top,
            final int right,
            final int bottom,
            final boolean movementFrame) {
        mLayoutFrameDepth++;
        final int applied;
        try {
            applied = layoutFrameInternal(left, top, right, bottom, movementFrame);
        } finally {
            mLayoutFrameDepth--;
        }
        if (!movementFrame && !mLastLayoutFrameAborted) {
            mHasPendingDataSetChange = false;
            mLastLaidOutAdapterCount = mHost.getCount();
        }
        mHost.mMotionHost.mSpatialHost.applyItemMotionPolicyIfNeeded();
        mHost.extensions().dispatchHostEvent(HostLifecycleHub.EVENT_LAYOUT_COMPLETE);
        mHost.mPrefetchCoordinator.drainWorkingRangeSpecUpdatesAfterLayout();
        return applied;
    }

    int layoutTouchDrag() {
        final boolean needsMeasure = mHost.isLayoutRequested();
        if (needsMeasure) {
            final LayoutManager<?> layout = mHost.mAdapterViewInitializer.getLayoutManager();
            layout.measure(mHost, layout.getWidthMeasureSpec(), layout.getHeightMeasureSpec());
        }
        final int applied =
                layoutFrame(
                        mHost.getLeft(),
                        mHost.getTop(),
                        mHost.getRight(),
                        mHost.getBottom(),
                        !needsMeasure);
        invalidateAfterLayoutFrame(needsMeasure, applied != 0);
        return -applied;
    }

    void clearScrollBarAwakenedThisFrame() {
        mScrollBarAwakenedThisFrame = false;
    }

    void setScrollBarAwakenedThisFrame(final boolean awakened) {
        mScrollBarAwakenedThisFrame = awakened;
    }

    void setCurrentFrameTimeNanos(final long now) {
        mCurrentFrameTimeNanos = now;
    }

    void clearPendingVsyncFrame() {
        mHasPendingVsyncFrame = false;
    }

    void onTouchDown(final boolean wasIdle) {
        if (!wasIdle) {
            mTelemetry.markMovingForWorkloadHint();
        }
        mTelemetry.clearPendingProgrammaticJumpVote();
        clearDragPredictionAndInvalidateIfNeeded();
        mTelemetry.discardFlingLayers(false);
        mHost.sceneLayout().mPrefetch.clearSettlingLandingZone();
        mHost.sceneLayout().mPrefetch.clearPlannedCandidates();
        final long nowNanos = nowFrameTimeNanos();
        final ThermalGovernor.Tier thermalTier = mTelemetry.updateThermalTier(nowNanos);
        mTelemetry.onTouchDownFrameRate(thermalTier);
        if (wasIdle && mTelemetry.hasSatisfiedPostIdleRest(nowNanos)) {
            mTelemetry.maybeNotifyWorkloadIncrease(
                    WorkloadHintSink.Reason.TOUCH_DOWN, thermalTier, nowNanos);
        }
    }

    void onTouchMotionSettledAtRest(final boolean wasMoving, final boolean flushA11y) {
        if (wasMoving || mTelemetry.wasMovingForWorkloadHint()) {
            mTelemetry.recordMotionEndedForWorkloadHint(nowFrameTimeNanos());
        }
        if (mAnimationFrameRequested
                && !mScrollListenerDispatcher.hasUndispatchedScrollState(ScrollState.idle)) {
            mVsyncScheduler.cancel();
            mAnimationFrameRequested = false;
        }
        mHost.mPrefetchCoordinator.cancelPrefetch();
        final LayoutManager<?> layout = mHost.sceneLayout();
        layout.mPrefetch.clearSettlingLandingZone();
        layout.mPrefetch.clearPlannedCandidates();
        mHost.mPrefetchCoordinator.refreshWorkingRangeAtRest();
        mTelemetry.onIdleFrameRate();
        if (mHost.mSceneHost != null) mHost.mSceneHost.onForegroundCommitted();
        if (flushA11y) {
            mTelemetry.flushScrollAccessibilityEventIfPending();
        }
    }

    boolean needsParentRedrawOnMove(final int sdkInt) {
        if (sdkInt < Build.VERSION_CODES.M
                || mHost.isVerticalFadingEdgeEnabled()
                || mHost.isHorizontalFadingEdgeEnabled()) {
            return true;
        }
        final LayoutManager<?> layoutManager = mHost.mAdapterViewInitializer.getLayoutManager();
        final CellDivider cellDivider = mHost.mAdapterViewInitializer.getCellDivider();
        final FlingLayerCache flingCache = mTelemetry.flingLayerCache();
        return (mHost.mPassive && layoutManager.mPassive.isPassiveSceneIsolated())
                || (flingCache != null && flingCache.isActive())
                || mHost.mMotionHost.mSpatialHost.needsParentRedrawForMotion()
                || cellDivider.hasDivider()
                || layoutManager.hasVisibleSectionDecorations()
                || mHost.edges().isActive()
                || (mHost.mItemGestures != null && mHost.mItemGestures.hasActiveDropTarget())
                || (hasEnabledScrollBar() && !mScrollBarAwakenedThisFrame);
    }

    boolean consumeRenderOffsetChanged() {
        final boolean changed = mRenderOffsetChanged;
        mRenderOffsetChanged = false;
        return changed;
    }

    void setSubpixelOffset(final float nextSubpixel) {
        final float normalized = sanitizeSubpixel(nextSubpixel);
        if (Float.compare(normalized, mSubpixelOffset) != 0) {
            mSubpixelOffset = normalized;
            mRenderOffsetChanged = true;
        }
    }

    void clearDragPredictionAndInvalidateIfNeeded() {
        if (Float.compare(0f, mDragPredictionOffset) != 0) {
            mDragPredictionOffset = 0f;
            mRenderOffsetChanged = true;
            if (mLayoutFrameDepth == 0) {
                consumeRenderOffsetChanged();
                mHost.invalidate();
            }
        }
    }

    private int layoutFrameInternal(
            final int left,
            final int top,
            final int right,
            final int bottom,
            final boolean movementFrame) {
        final CollectionViewportTelemetry telemetry = mTelemetry;
        final AbstractAdapterView<?, ?> host = mHost;
        mScrollBarAwakenedThisFrame = false;
        mLastLayoutFrameAborted = false;
        if (!movementFrame) {
            telemetry.discardFlingLayers(false);
        }
        final ChildTouchGestureListener childTouchListener =
                host.mAdapterViewInitializer.getChildTouchListener();
        final LayoutManager<?> layoutManager = host.mAdapterViewInitializer.getLayoutManager();
        final CollectionTouchCoordinator touch = host.mTouchCoordinator;

        final boolean useActiveVsync = mHasActiveVsyncFrame;
        final boolean usePendingVsync = !useActiveVsync && mHasPendingVsyncFrame;
        final long physicsTimeNanos;
        final long frameTimeNanos;
        final long deadlineNanos;
        if (useActiveVsync) {
            physicsTimeNanos = mActivePresentationTimeNanos;
            frameTimeNanos = mActiveFrameTimeNanos;
            deadlineNanos = mActiveDeadlineNanos;
            mHasPendingVsyncFrame = false;
        } else if (usePendingVsync) {
            physicsTimeNanos = mPendingVsyncPresentationNanos;
            frameTimeNanos = mPendingVsyncFrameTimeNanos;
            deadlineNanos = mPendingVsyncDeadlineNanos;
            mHasPendingVsyncFrame = false;
        } else {
            physicsTimeNanos = childTouchListener.nowNanos();
            frameTimeNanos = physicsTimeNanos;
            deadlineNanos = 0L;
        }
        mCurrentFrameTimeNanos = frameTimeNanos;
        mCurrentDeadlineNanos = deadlineNanos;
        mCurrentPhysicsTimeNanos = physicsTimeNanos;
        final ThermalGovernor.Tier thermalTier = telemetry.updateThermalTier(frameTimeNanos);
        host.mPrefetchCoordinator.applyEffectivePrefetchCount(thermalTier, false);

        if (useActiveVsync || usePendingVsync) {
            childTouchListener.computeScrollOffset(physicsTimeNanos);
        } else {
            childTouchListener.computeScrollOffset();
        }
        final Animation animation = childTouchListener.getAnimation();
        final AdapterAnimator.State stateDuringTheFrame = childTouchListener.getState();
        final int requestedDisplacement = animation.getDisplacement();

        // Snapshot before parent callbacks and layout can stop or replace this animation.
        // A final spline step can cross an edge even though it ends at zero speed.
        // A pending jump discards the step. It did not reach a physical boundary.
        final boolean flinging =
                stateDuringTheFrame == AdapterAnimator.State.flinging
                        && layoutManager != null
                        && !layoutManager.mWindow.isStopOwedToJump()
                        && !layoutManager.mRequests.hasPendingJump();
        final ScrollAnimator scroller = childTouchListener.scrollAnimator();
        final double splineTarget = flinging ? scroller.completedSplineTarget() : 0.0;
        final double flingVelocity =
                splineTarget != 0.0
                        ? scroller.initialSplineVelocity()
                        : flinging ? childTouchListener.flingVelocity() : 0.0;
        final NestedDrag nestedDrag = host.mNestedDrag;
        final long command = childTouchListener.currentItemCommand();
        final NestedDrag.Fling parent = nestedDrag.beforeFlingLayout(animation, flinging);
        // A parent can interrupt the fling or scroll the list itself from preScroll.
        // Both commands share the animation. Never replay the replacement's displacement.
        if (flinging && command != childTouchListener.currentItemCommand()) {
            animation.setDisplacement(0);
        }
        final int offered = -animation.getDisplacement();
        final boolean isDragFrame =
                movementFrame && stateDuringTheFrame == AdapterAnimator.State.scrolling;
        final boolean coalescedDrag =
                stateDuringTheFrame == AdapterAnimator.State.scrolling
                        && touch.consumeCoalescedDragPending();
        final float rawDragPrediction =
                isDragFrame && !touch.isFlushingCoalescedDrag()
                        ? touch.computeRawDragPredictionOffset(
                                layoutManager, thermalTier, physicsTimeNanos, frameTimeNanos)
                        : 0f;
        final float stagedDragPrediction =
                touch.clampDragPredictionForStaging(
                        layoutManager, rawDragPrediction, animation.getId());
        final long movement =
                layOutCells(
                        layoutManager,
                        animation,
                        requestedDisplacement,
                        left,
                        top,
                        right,
                        bottom,
                        movementFrame,
                        isDragFrame,
                        stagedDragPrediction);
        final int frameDisplacement = (int) movement;
        final int consumedDisplacement = (int) (movement >> Integer.SIZE);
        if (coalescedDrag && requestedDisplacement != 0) {
            final int requestedDistance = -requestedDisplacement;
            final int appliedDistance = -consumedDisplacement;
            final int consumed = NestedDrag.clampConsumption(requestedDistance, appliedDistance);
            final int remainder = requestedDistance - consumed;
            if (remainder != 0) {
                host.edges()
                        .pull(
                                remainder,
                                touch.lastTouchCrossAxisPx(),
                                touch.hasLastTouchCrossAxis());
            }
        }
        if (flinging
                && !mLastLayoutFrameAborted
                && command == childTouchListener.currentItemCommand()
                && nestedDrag.afterFlingLayout(
                        parent, offered, consumedDisplacement, flingVelocity, splineTarget)) {
            childTouchListener.onAnimationStopped();
        }
        childTouchListener.onFrameLaidOut();
        final AdapterAnimator.State state = childTouchListener.getState();
        if (state != AdapterAnimator.State.flinging) {
            nestedDrag.completeFling();
        }
        if (state == AdapterAnimator.State.notMoving) {
            if (layoutManager != null) layoutManager.reportTheSelectionAtRest();
        } else {
            if (state != AdapterAnimator.State.scrolling) host.requestAnimationFrame();
            if (frameDisplacement != 0 && hasEnabledScrollBar()) {
                mScrollBarAwakenedThisFrame = host.awakenScrollBarsInternal();
            }
        }
        final ScrollState scrollStateDuringTheFrame = ScrollState.from(stateDuringTheFrame);
        final ScrollState scrollStateAtTheEnd = ScrollState.from(state);
        final int logicalDisplacement =
                movementFrame && frameDisplacement != 0 ? layoutManager.getFrameDisplacement() : 0;
        host.mPrefetchCoordinator.updatePredictiveStateAndPrefetch(
                layoutManager,
                childTouchListener,
                scrollStateAtTheEnd,
                logicalDisplacement,
                frameDisplacement,
                physicsTimeNanos,
                frameTimeNanos,
                deadlineNanos,
                useActiveVsync,
                thermalTier);
        final boolean boundaryClampedFrame =
                requestedDisplacement != 0 && frameDisplacement != requestedDisplacement;
        final float nextDragPrediction =
                touch.finalizeDragPredictionOffset(
                        layoutManager,
                        rawDragPrediction,
                        mStagedDragPredictionOffset,
                        scrollStateAtTheEnd,
                        boundaryClampedFrame);
        setDragPredictionOffset(nextDragPrediction);
        final boolean wasMoving = scrollStateDuringTheFrame != ScrollState.idle;
        if (scrollStateAtTheEnd != ScrollState.idle) {
            telemetry.markMovingForWorkloadHint();
            telemetry.clearPendingProgrammaticJumpVote();
            if (scrollStateAtTheEnd == ScrollState.dragging && mDragPredictionOffset != 0f) {
                host.requestAnimationFrame();
            }
        } else {
            if (!touch.isPointerDown() && (wasMoving || telemetry.wasMovingForWorkloadHint())) {
                telemetry.recordMotionEndedForWorkloadHint(frameTimeNanos);
            }
            setSubpixelOffset(0f);
            setDragPredictionOffset(0f);
            if (wasMoving) {
                if (host.mSceneHost != null) host.mSceneHost.onForegroundCommitted();
            }
        }
        final float arrVelocity =
                (requestedDisplacement != 0 && frameDisplacement == 0)
                        ? 0f
                        : childTouchListener.currentSignedVelocityPxPerSec();
        if (scrollStateAtTheEnd != ScrollState.idle
                || (!touch.isPointerDown() && !telemetry.hasPendingProgrammaticJumpVote())) {
            telemetry.onFrameRateFrame(
                    scrollStateAtTheEnd,
                    frameDisplacement,
                    arrVelocity,
                    frameTimeNanos,
                    thermalTier);
        }
        telemetry.updateFlingLayerCacheMotionState(state, arrVelocity, thermalTier);
        telemetry.commitScrollItems(scrollStateAtTheEnd);
        telemetry.maybeEmitSnapCrossingHaptic(frameDisplacement, scrollStateAtTheEnd);
        telemetry.scheduleScrollAccessibilityEvent(frameDisplacement);
        if (scrollStateAtTheEnd == ScrollState.idle) {
            telemetry.flushScrollAccessibilityEventIfPending();
        }
        mScrollListenerDispatcher.dispatch(
                host, frameDisplacement, scrollStateDuringTheFrame, scrollStateAtTheEnd);
        mScrollListenerDispatcher.dispatchItems(host);
        return consumedDisplacement;
    }

    /**
     * Returns signed physical pixels. The low word reports scroll to listeners and the high word
     * reports travel consumed from a gesture. A jump to an endpoint can consume input without
     * scrolling any previously visible child. Keep both results local across scene callbacks.
     */
    long layOutCells(
            final LayoutManager<?> layoutManager,
            final Animation animation,
            final int requestedDisplacement,
            final int left,
            final int top,
            final int right,
            final int bottom,
            final boolean movementFrame,
            final boolean isDragFrame,
            final float stagedDragPrediction) {
        if (layoutManager == null) {
            mLastLayoutFrameAborted = true;
            return ScrollListenerDispatcher.NO_DISPLACEMENT;
        }
        final float previousSubpixel = mSubpixelOffset;
        final boolean supportsSubpixel =
                !mHost.mPassive
                        && mHost.mMotionHost.mSpatialHost.mItemMotionPolicy == null
                        && layoutManager.supportsSubpixelCanvasTranslation();
        final boolean preConsumed =
                requestedDisplacement != 0 && animation.getDisplacement() != requestedDisplacement;
        final float stagedSubpixel =
                supportsSubpixel && !preConsumed && mHost.currentScrollState() != ScrollState.idle
                        ? sanitizeSubpixel(
                                mHost.mAdapterViewInitializer
                                        .getChildTouchListener()
                                        .getSubpixelResidual())
                        : 0f;
        final float safeStagedPrediction =
                supportsSubpixel
                                && mHost.mSceneHost == null
                                && !preConsumed
                                && mHost.currentScrollState() != ScrollState.idle
                        ? sanitizeDragPrediction(stagedDragPrediction)
                        : 0f;
        mSubpixelOffset = stagedSubpixel;
        mStagedDragPredictionOffset = safeStagedPrediction;
        final int leadMargin;
        final int trailMargin;
        if (safeStagedPrediction != 0f) {
            final float totalRenderOffset = stagedSubpixel + safeStagedPrediction;
            final float logicalRenderOffset =
                    (float) layoutManager.axisDelta(1) * totalRenderOffset;
            final int padPx = (int) Math.ceil(Math.abs(logicalRenderOffset));
            leadMargin = logicalRenderOffset > 0f ? padPx : 0;
            trailMargin = logicalRenderOffset < 0f ? padPx : 0;
        } else {
            leadMargin = 0;
            trailMargin = 0;
        }
        layoutManager.mWindow.setDragAdmissionMargins(leadMargin, trailMargin);

        final AdapterViewManager recycler = mHost.mAdapterViewInitializer.getAdapterViewManager();
        if (mHost.mSceneHost == null && !recycler.hasDeferredRowMeasurement()) {
            layoutManager.layout(mHost, animation, left, top, right, bottom, movementFrame);
        } else {
            recycler.beginSceneBindings();
            try {
                layoutManager.layout(mHost, animation, left, top, right, bottom, movementFrame);
            } catch (final AdapterViewManager.StaleSceneBinding changed) {
                mLastLayoutFrameAborted = true;
                mSubpixelOffset = previousSubpixel;
                mStagedDragPredictionOffset = 0f;
                layoutManager.mWindow.setDragAdmissionMargins(0, 0);
                if (mHost.mSceneHost != null) mHost.mSceneHost.onSceneDataChanged();
                return ScrollListenerDispatcher.NO_DISPLACEMENT;
            } finally {
                recycler.endSceneBindings();
            }
        }
        final ItemTransitions transitions = mHost.mItemTransitions;
        if (transitions != null) transitions.finishWhenLaidOut();
        final int applied = layoutManager.getFrameDisplacement();
        final int physicalApplied = layoutManager.axisDelta(applied);
        final int physicalConsumed =
                layoutManager.axisDelta(layoutManager.mWindow.frameConsumption());
        mLastPhysicalFrameDisplacement = physicalApplied;
        final CollectionTouchCoordinator touch = mHost.mTouchCoordinator;
        if (!mHost.mPassive
                && isDragFrame
                && physicalApplied != 0
                && !touch.isFlushingCoalescedDrag()
                && !touch.hasFedPredictor()) {
            mHost.mTrajectoryPredictor.observeDrag(physicalApplied, mCurrentFrameTimeNanos);
        }
        final boolean clampedOrConsumed =
                requestedDisplacement != 0 && physicalApplied != requestedDisplacement;
        final float finalSubpixel =
                (!supportsSubpixel || clampedOrConsumed)
                        ? 0f
                        : sanitizeSubpixel(
                                mHost.mAdapterViewInitializer
                                        .getChildTouchListener()
                                        .getSubpixelResidual());
        mSubpixelOffset = finalSubpixel;
        if (Float.compare(finalSubpixel, previousSubpixel) != 0) {
            mRenderOffsetChanged = true;
        }
        if (mHost.mSceneHost != null) mHost.mSceneHost.onForegroundCommitted();
        return ((long) physicalConsumed << Integer.SIZE) | (physicalApplied & 0xffff_ffffL);
    }

    void invalidateAfterLayoutFrame(final boolean force, final boolean moved) {
        final boolean childrenChanged = mHost.consumeChildrenChanged();
        final boolean renderOffsetChanged = consumeRenderOffsetChanged();
        final boolean decorationRedraw =
                mHost.mAdapterViewInitializer.getLayoutManager().consumeSectionDecorationRedraw();
        if (force
                || childrenChanged
                || renderOffsetChanged
                || decorationRedraw
                || (moved && needsParentRedrawOnMove(Build.VERSION.SDK_INT))) {
            mHost.invalidate();
        }
    }

    void setDragPredictionOffset(final float nextPrediction) {
        final float normalized = sanitizeDragPrediction(nextPrediction);
        if (Float.compare(normalized, mDragPredictionOffset) != 0) {
            mDragPredictionOffset = normalized;
            mRenderOffsetChanged = true;
        }
    }

    boolean hasEnabledScrollBar() {
        return mHost.isHorizontalScrollBarEnabled() || mHost.isVerticalScrollBarEnabled();
    }

    private static float sanitizeSubpixel(final float nextSubpixel) {
        if (Float.isNaN(nextSubpixel) || Float.isInfinite(nextSubpixel)) {
            return 0f;
        }
        final float clamped = Math.max(-0.5f, Math.min(0.5f, nextSubpixel));
        return clamped == 0f ? 0f : clamped;
    }

    private static float sanitizeDragPrediction(final float nextPrediction) {
        if (!Float.isFinite(nextPrediction) || nextPrediction == 0f) {
            return 0f;
        }
        return nextPrediction;
    }
}
