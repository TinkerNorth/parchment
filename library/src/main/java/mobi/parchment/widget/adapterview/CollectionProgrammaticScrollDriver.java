// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Executes programmatic scrolling, input-driven stepping, stops, reveals, stable seeks, smooth
 * scrolls, and selection jumps on behalf of {@link CollectionFramePipeline}.
 */
final class CollectionProgrammaticScrollDriver {
    private final AbstractAdapterView<?, ?> mHost;
    private final CollectionFramePipeline mPipeline;
    private final CollectionViewportTelemetry mTelemetry;
    private final ScrollListenerDispatcher mScrollListenerDispatcher;

    CollectionProgrammaticScrollDriver(
            final AbstractAdapterView<?, ?> host,
            final CollectionFramePipeline pipeline,
            final CollectionViewportTelemetry telemetry,
            final ScrollListenerDispatcher scrollListenerDispatcher) {
        mHost = host;
        mPipeline = pipeline;
        mTelemetry = telemetry;
        mScrollListenerDispatcher = scrollListenerDispatcher;
    }

    int scrollForInput(
            final int displacement, final boolean measurePixels, final boolean repeating) {
        mPipeline.clearScrollBarAwakenedThisFrame();
        final LayoutManager<?> layout = mHost.sceneLayout();
        final long request = layout.mRequests.viewportRequest();
        mHost.mNestedDrag.stopFling();
        if (!repeating) {
            mHost.mPrefetchCoordinator.cancelPrefetch();
        }
        mTelemetry.discardFlingLayers(false);
        final int generation = layout.bindingGeneration();
        final long before =
                measurePixels && !movesDrawnWindow(layout, displacement)
                        ? layout.exactScrollOffset()
                        : AbstractAdapterView.UNKNOWN_SCROLL_OFFSET;
        if (measurePixels
                && (request != layout.mRequests.viewportRequest()
                        || generation != layout.bindingGeneration())) {
            return 0;
        }
        final ChildTouchGestureListener motion =
                mHost.mAdapterViewInitializer.getChildTouchListener();
        final boolean wasMoving =
                mHost.currentScrollState() != ScrollState.idle
                        || mTelemetry.wasMovingForWorkloadHint();
        final ScrollCompletion.Outcome outcome =
                measurePixels
                        ? ScrollCompletion.Outcome.REPLACED
                        : ScrollCompletion.Outcome.INTERRUPTED;
        final long now = mPipeline.nowFrameTimeNanos();
        mPipeline.setCurrentFrameTimeNanos(now);
        final ThermalGovernor.Tier thermalTier = mTelemetry.updateThermalTier(now);
        mHost.mPrefetchCoordinator.applyEffectivePrefetchCount(thermalTier, false);
        final Animation animation = motion.discreteScroll(displacement, outcome);
        mPipeline.clearPendingVsyncFrame();
        mHost.mTouchCoordinator.clearCoalescedDragPending();
        mTelemetry.clearPendingProgrammaticJumpVote();
        mPipeline.setDragPredictionOffset(0f);
        final int frame =
                (int)
                        mPipeline.layOutCells(
                                layout,
                                animation,
                                animation.getDisplacement(),
                                mHost.getLeft(),
                                mHost.getTop(),
                                mHost.getRight(),
                                mHost.getBottom(),
                                !mHost.isLayoutRequested(),
                                false,
                                0f);
        layout.mPrefetch.clearSettlingLandingZone();
        layout.mPrefetch.clearPlannedCandidates();
        final int adapterDir;
        if (repeating) {
            final int physicalBias = frame != 0 ? frame : displacement;
            adapterDir = physicalBias != 0 ? layout.physicalToAdapterDirection(physicalBias) : 0;
        } else {
            adapterDir = 0;
        }
        final CollectionPrefetchCoordinator prefetch = mHost.mPrefetchCoordinator;
        if (prefetch.hasSubscribers() || prefetch.effectivePrefetchCount() > 0) {
            prefetch.updateWorkingRangeFromLayout(layout, thermalTier, adapterDir);
        }
        if (repeating && frame != 0) {
            prefetch.scheduleForRepeatingInput(layout.axisDelta(frame), thermalTier);
        }
        final long after =
                before == AbstractAdapterView.UNKNOWN_SCROLL_OFFSET
                                || generation != layout.bindingGeneration()
                        ? AbstractAdapterView.UNKNOWN_SCROLL_OFFSET
                        : layout.exactScrollOffset();
        final int applied =
                after == AbstractAdapterView.UNKNOWN_SCROLL_OFFSET ? frame : (int) (before - after);
        final boolean moved = frame != 0 || applied != 0;
        if (moved && mPipeline.hasEnabledScrollBar()) {
            mPipeline.setScrollBarAwakenedThisFrame(mHost.awakenScrollBarsInternal());
        }
        if (!mHost.mTouchCoordinator.isPointerDown()) {
            if (repeating && moved) {
                mTelemetry.armProgrammaticJumpVote(true);
            } else {
                if (moved || wasMoving || mTelemetry.wasMovingForWorkloadHint()) {
                    mTelemetry.recordMotionEndedForWorkloadHint(now);
                }
                mTelemetry.onIdleFrameRate();
            }
        }
        mTelemetry.commitScrollItems(ScrollState.idle);
        mTelemetry.maybeEmitSnapCrossingHaptic(applied != 0 ? applied : frame, ScrollState.idle);
        mTelemetry.scheduleScrollAccessibilityEvent(applied != 0 ? applied : frame);
        mScrollListenerDispatcher.dispatch(mHost, applied, ScrollState.idle, ScrollState.idle);
        mScrollListenerDispatcher.dispatchItems(mHost);
        mHost.mMotionHost.mSpatialHost.applyItemMotionPolicyIfNeeded();
        mPipeline.invalidateAfterLayoutFrame(false, moved);
        return applied;
    }

    private boolean movesDrawnWindow(final LayoutManager<?> layout, final int displacement) {
        if (mHost.isLayoutRequested() || !layout.hasContiguousWindow()) return false;
        final int count = layout.getDrawnCellCount();
        if (count == 0) return false;
        // An overlapping window reports the clamped frame displacement directly. Computing
        // absolute offsets here could index every unvisited row before the viewport.
        final long delta = layout.axisDelta(displacement);
        if (delta < 0L) {
            return layout.getDrawnCellEnd(count - 1) + delta >= 0L;
        }
        final int end = layout.getScrollDirectionManager().getViewGroupLaidOutSize(mHost);
        return layout.getDrawnCellStart(0) + delta <= end;
    }

    void stopScroll() {
        if (mHost.mPassive) return;
        mTelemetry.discardFlingLayers(false);
        final LayoutManager<?> layout = mHost.sceneLayout();
        final boolean hadAdmissionMargins = layout.mWindow.hasDragAdmissionMargins();
        layout.mRequests.holdViewport();
        layout.mPrefetch.clearSettlingLandingZone();
        layout.mPrefetch.clearPlannedCandidates();
        mHost.mTrajectoryPredictor.reset();
        mHost.mGenericScroll.clearScrollFraction();
        mHost.mTouchCoordinator.resetOnAdapterOrDataChange();
        mPipeline.clearStagedDragPrediction();
        layout.mWindow.setDragAdmissionMargins(0, 0);
        mPipeline.clearDragPredictionAndInvalidateIfNeeded();
        mHost.mAdapterViewInitializer.getAdapterViewManager().cancelAllPreparedJobs();
        final ChildTouchGestureListener motion =
                mHost.mAdapterViewInitializer.getChildTouchListener();
        final boolean wasMoving =
                mHost.currentScrollState() != ScrollState.idle
                        || mTelemetry.wasMovingForWorkloadHint();
        if (motion.isAFingerDown()) {
            mHost.mTouchCoordinator.cancelTouchMotion();
        } else {
            mHost.mPrefetchCoordinator.cancelPrefetch();
            motion.discreteScroll(0);
            mHost.mNestedDrag.stopFling();
        }
        if (hadAdmissionMargins
                && mHost.isAttachedToWindow()
                && (mHost.isLaidOut() || !mHost.sceneLayout().mCells.isEmpty())) {
            mHost.mTouchCoordinator.flushAdmissionMarginsForStopScroll(layout);
            mPipeline.setDragPredictionOffset(0f);
        }
        final ScrollState state = ScrollState.from(motion.getState());
        if (state == ScrollState.idle) {
            if (wasMoving || mTelemetry.wasMovingForWorkloadHint()) {
                mTelemetry.recordMotionEndedForWorkloadHint(mPipeline.nowFrameTimeNanos());
            }
            mHost.mTouchCoordinator.clearPointerDown();
            mTelemetry.clearPendingProgrammaticJumpVote();
            mPipeline.clearPendingVsyncFrame();
            mTelemetry.onIdleFrameRate();
            mPipeline.setSubpixelOffset(0f);
            mPipeline.setDragPredictionOffset(0f);
            if (mPipeline.consumeRenderOffsetChanged()) {
                mHost.invalidate();
            }
            if (mHost.mSceneHost != null) mHost.mSceneHost.onForegroundCommitted();
            mHost.mPrefetchCoordinator.refreshWorkingRangeAtRest();
        }
        mTelemetry.commitScrollItems(state);
        if (state == ScrollState.idle) {
            mTelemetry.flushScrollAccessibilityEventIfPending();
        }
        mScrollListenerDispatcher.dispatch(mHost, 0, state, state);
        mScrollListenerDispatcher.dispatchItems(mHost);
    }

    void reveal(final int position, final Integer edgeFromPadding) {
        if (mHost.mPassive) return;
        final LayoutManager<?> layout = mHost.mAdapterViewInitializer.getLayoutManager();
        if (!layout.mRequests.requestReveal(position, edgeFromPadding)) return;
        mHost.mPrefetchCoordinator.cancelPrefetch();
        mTelemetry.discardFlingLayers(false);
        mHost.mAdapterViewInitializer
                .getChildTouchListener()
                .discreteScroll(0, ScrollCompletion.Outcome.REPLACED);
        mHost.mNestedDrag.stopFling();
        mTelemetry.armProgrammaticJumpVote(true);
        if (mHost.isInLayout()) layout.postRequestLayout();
        else mHost.requestLayout();
    }

    boolean seekStableItem(
            final long itemId, final SnapAlignment alignment, final ScrollCompletion completion) {
        if (mHost.mPassive) return false;
        final ChildTouchGestureListener animator =
                mHost.mAdapterViewInitializer.getChildTouchListener();
        final boolean wasMoving =
                mHost.currentScrollState() != ScrollState.idle
                        || mTelemetry.wasMovingForWorkloadHint();
        final boolean accepted = animator.smoothScrollToItemId(itemId, alignment, completion);
        if (accepted) {
            onAcceptedSeekMotion(animator, wasMoving);
        }
        return accepted;
    }

    boolean smoothScrollToPosition(final int position, final ScrollCompletion completion) {
        if (mHost.mPassive) return false;
        final ChildTouchGestureListener animator =
                mHost.mAdapterViewInitializer.getChildTouchListener();
        final boolean wasMoving =
                mHost.currentScrollState() != ScrollState.idle
                        || mTelemetry.wasMovingForWorkloadHint();
        final LayoutManager<?> layout = mHost.sceneLayout();
        final long request = layout.mRequests.viewportRequest();
        final boolean accepted = animator.smoothScrollToPosition(position, completion);
        if (accepted) {
            onAcceptedSeekMotion(animator, wasMoving);
            if (request == layout.mRequests.viewportRequest()) {
                layout.mRequests.cancelReveal();
                layout.mRequests.clearPendingJump();
            }
        }
        return accepted;
    }

    void setSelection(final int position) {
        if (mHost.mPassive) return;
        final boolean wasMoving =
                mHost.currentScrollState() != ScrollState.idle
                        || mTelemetry.wasMovingForWorkloadHint();
        mTelemetry.discardFlingLayers(false);
        final LayoutManager<?> layoutManager = mHost.mAdapterViewInitializer.getLayoutManager();
        if (layoutManager.usesSpatialPlacement()) layoutManager.mRequests.cancelReveal();
        final long viewport = layoutManager.mRequests.viewportRequest();
        final long selection = layoutManager.mRequests.selectionRequest();
        mHost.mAdapterViewInitializer
                .getChildTouchListener()
                .cancelItemSeek(ScrollCompletion.Outcome.REPLACED);
        mHost.mNestedDrag.stopFling();
        mHost.mPrefetchCoordinator.cancelPrefetch();
        if (selection == layoutManager.mRequests.selectionRequest()) {
            layoutManager.mRequests.selectFromHost(position, mHost, viewport);
        }
        final boolean hasPendingJump = layoutManager.mRequests.hasPendingJump();
        if (!hasPendingJump
                && !mHost.mTouchCoordinator.isPointerDown()
                && mHost.currentScrollState() == ScrollState.idle
                && (wasMoving || mTelemetry.wasMovingForWorkloadHint())) {
            mTelemetry.recordMotionEndedForWorkloadHint(mPipeline.nowFrameTimeNanos());
        }
        mTelemetry.armProgrammaticJumpVote(hasPendingJump);
        mHost.requestLayout();
    }

    private void onAcceptedSeekMotion(
            final ChildTouchGestureListener animator, final boolean wasMoving) {
        mTelemetry.discardFlingLayers(false);
        mTelemetry.clearPendingProgrammaticJumpVote();
        if (ScrollState.from(animator.getState()) == ScrollState.settling) {
            mTelemetry.markMovingForWorkloadHint();
            final long nowNanos = mPipeline.nowFrameTimeNanos();
            final ThermalGovernor.Tier thermalTier = mTelemetry.updateThermalTier(nowNanos);
            mTelemetry.onProgrammaticJumpFrameRate(thermalTier);
            mTelemetry.markSettlingStart(animator.nowNanos());
            mTelemetry.maybeNotifyWorkloadIncrease(
                    WorkloadHintSink.Reason.PROGRAMMATIC_JUMP, thermalTier, nowNanos);
        } else if (!mHost.mTouchCoordinator.isPointerDown()) {
            if (wasMoving || mTelemetry.wasMovingForWorkloadHint()) {
                mTelemetry.recordMotionEndedForWorkloadHint(mPipeline.nowFrameTimeNanos());
            }
            mTelemetry.onIdleFrameRate();
        }
        mHost.mNestedDrag.stopFling();
        mTelemetry.viewportChanged();
        mScrollListenerDispatcher.dispatchItems(mHost);
    }
}
