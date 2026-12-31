// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;

/**
 * Orchestrates the primary viewport layout pass, overscroll correction, logical direction
 * resolution, first-layout anchoring, and idle-guarded IME viewport-shrink tail pinning on behalf
 * of {@link LayoutManager}.
 */
final class WindowLayoutDriver<Cell> {
    private static final int MAX_PATCH_RESEEKS = 4;

    private final LayoutManager<Cell> mLayout;
    private final ViewGroup mViewGroup;
    private final LayoutManagerAttributes mAttributes;
    private final WindowCellFiller<Cell> mFiller;

    private boolean mIsFirstLayout = true;
    private boolean mStackFromEnd;
    private boolean mReverseLayout;
    private boolean mUseLogicalDirection;
    private boolean mResolvingDirection;
    private int mAnimationId = -1;
    private boolean mAnimationIsAGesture;
    private boolean mAStopIsOwedToAJump;
    private int mOffset;
    private int mStartCellPosition;
    private int mNextCellOffset;
    private int mAnimationDisplacement;
    private int mFrameDisplacement;
    private int mResetConsumption;
    private long mClippedSeekOffset;
    private Cell mHeldCell;
    private int mLeadingAdmissionMargin;
    private int mTrailingAdmissionMargin;
    private boolean mAdmissionMarginsChanged;
    private int mLastLaidOutSize = -1;
    private int mLastLayoutEndPadding;

    WindowLayoutDriver(
            final LayoutManager<Cell> layout,
            final ViewGroup viewGroup,
            final LayoutManagerAttributes attributes) {
        mLayout = layout;
        mViewGroup = viewGroup;
        mAttributes = attributes;
        mFiller = new WindowCellFiller<>(layout, viewGroup, this);
    }

    boolean isFirstLayout() {
        return mIsFirstLayout;
    }

    void setFirstLayout(final boolean firstLayout) {
        mIsFirstLayout = firstLayout;
    }

    boolean isStackFromEnd() {
        return mStackFromEnd;
    }

    boolean isReverseLayout() {
        return mReverseLayout;
    }

    boolean useLogicalDirection() {
        return mUseLogicalDirection;
    }

    int offset() {
        return mOffset;
    }

    void setOffset(final int offset) {
        mOffset = offset;
    }

    void setSeekOffset(final long requested, final int clamped) {
        // The drawing coordinate is bounded. Preserve the overflow for endpoint accounting.
        mClippedSeekOffset = requested - clamped;
        mOffset = clamped;
        mNextCellOffset = clamped;
    }

    int startCellPosition() {
        return mStartCellPosition;
    }

    void setStartCellPosition(final int startCellPosition) {
        mStartCellPosition = startCellPosition;
    }

    int nextCellOffset() {
        return mNextCellOffset;
    }

    void setNextCellOffset(final int nextCellOffset) {
        mNextCellOffset = nextCellOffset;
    }

    int animationId() {
        return mAnimationId;
    }

    boolean isAnimationGesture() {
        return mAnimationIsAGesture;
    }

    int animationDisplacement() {
        return mAnimationDisplacement;
    }

    int frameDisplacement() {
        return mFrameDisplacement;
    }

    // Endpoint recovery is a jump for scroll listeners, but a nested parent can only
    // take the portion of the gesture that did not carry this window to its edge.
    int frameConsumption() {
        return LayoutManager.drawingCoordinate((long) mFrameDisplacement + mResetConsumption);
    }

    boolean isStopOwedToJump() {
        return mAStopIsOwedToAJump;
    }

    void markStopOwedToJump() {
        mAStopIsOwedToAJump = true;
    }

    void markStopOwedToJumpAndClearHeld() {
        mAStopIsOwedToAJump = true;
        mHeldCell = null;
    }

    void clearHeldCellAndJumpStop() {
        mHeldCell = null;
        mAStopIsOwedToAJump = false;
    }

    void clearHeldCellIfSame(final Cell cell) {
        if (cell == mHeldCell) mHeldCell = null;
    }

    void resetWindowOrigin() {
        mIsFirstLayout = true;
        mStartCellPosition = 0;
        mOffset = 0;
        mLastLaidOutSize = -1;
    }

    void resetTransientMotionState() {
        mHeldCell = null;
        mAStopIsOwedToAJump = false;
        mAnimationDisplacement = 0;
        mFrameDisplacement = 0;
        mResetConsumption = 0;
    }

    void setDragAdmissionMargins(final int leadingMargin, final int trailingMargin) {
        final int safeLeading = Math.max(0, leadingMargin);
        final int safeTrailing = Math.max(0, trailingMargin);
        if (safeLeading != mLeadingAdmissionMargin || safeTrailing != mTrailingAdmissionMargin) {
            mLeadingAdmissionMargin = safeLeading;
            mTrailingAdmissionMargin = safeTrailing;
            mAdmissionMarginsChanged = true;
        }
    }

    void clearAdmissionMargins() {
        mLeadingAdmissionMargin = 0;
        mTrailingAdmissionMargin = 0;
        mAdmissionMarginsChanged = false;
    }

    boolean hasDragAdmissionMargins() {
        return mLeadingAdmissionMargin > 0 || mTrailingAdmissionMargin > 0;
    }

    int leadingAdmissionMargin() {
        return mLeadingAdmissionMargin;
    }

    int trailingAdmissionMargin() {
        return mTrailingAdmissionMargin;
    }

    boolean admissionMarginsChanged() {
        return mAdmissionMarginsChanged;
    }

    void clearAdmissionMarginsChanged() {
        mAdmissionMarginsChanged = false;
    }

    void initializeCellOrder(
            final boolean reverse, final boolean logical, final boolean stackFromEnd) {
        if (mLayout.usesSpatialPlacement()) return;
        mReverseLayout = reverse;
        mUseLogicalDirection = logical && !mLayout.isVerticalScroll();
        mLayout.getScrollDirectionManager().setOrder(reverse, mLayout.logicalRtl());
        mStackFromEnd = stackFromEnd;
        if (mUseLogicalDirection && reverse) mLayout.snapEngine().updateSnapStrategy();
    }

    void setUseLogicalDirection(final boolean enabled) {
        if (mLayout.usesSpatialPlacement()
                || mLayout.isVerticalScroll()
                || enabled == mUseLogicalDirection) {
            return;
        }
        if (mLayout.snapEngine().hasExplicitReadingLine()) {
            mLayout.snapEngine().rememberAlignmentTarget(mLayout.getSizeInsidePadding(mViewGroup));
        }
        mUseLogicalDirection = enabled;
        mLayout.snapEngine().updateSnapStrategy();
        mViewGroup.requestLayout();
    }

    boolean logicalRtl() {
        return mUseLogicalDirection && mViewGroup.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    }

    void resolveLogicalDirection() {
        final boolean rtl = mLayout.logicalRtl();
        if (mResolvingDirection
                || mLayout.getScrollDirectionManager().reversed() == (mReverseLayout != rtl)) {
            return;
        }
        final int padding = mLayout.getStartSizePadding();
        mResolvingDirection = true;
        try {
            if (mLayout.mCells.isEmpty() || mLayout.isPassive()) mLayout.beginGridReflow();
            else mLayout.updateCoordinator().cancelGridMotion();
            mLayout.getScrollDirectionManager().setOrder(mReverseLayout, mLayout.logicalRtl());
            if (!mIsFirstLayout) mOffset += mLayout.getStartSizePadding() - padding;
            mLayout.endGridReflow();
        } finally {
            mResolvingDirection = false;
        }
    }

    void setReverseLayout(final boolean reversed) {
        if (mLayout.usesSpatialPlacement() || reversed == mReverseLayout) return;
        mReverseLayout = reversed;
        resetForCellOrder();
        mLayout.getScrollDirectionManager().setOrder(mReverseLayout, mLayout.logicalRtl());
        if (mUseLogicalDirection) mLayout.snapEngine().updateSnapStrategy();
    }

    void setStackFromEnd(final boolean enabled) {
        if (mLayout.usesSpatialPlacement() || enabled == mStackFromEnd) return;
        resetForCellOrder();
        mStackFromEnd = enabled;
    }

    private void resetForCellOrder() {
        mLayout.cancelReveal();
        mLayout.clearPendingJump();
        final LayoutHostPort host = mLayout.hostPort();
        if (host != null) host.cancelForGridReflow();
        mLayout.releaseDrawnCells();
        mLayout.updateCoordinator().clearUpdateTargets();
        mLayout.snapEngine().clearAlignmentTarget();
        resetWindowOrigin();
        mLayout.reconfigureSceneGeometry();
        mViewGroup.requestLayout();
    }

    void layoutFrame(
            final AdapterViewHandler adapterViewHandler,
            final Animation animation,
            final int left,
            final int top,
            final int right,
            final int bottom,
            final boolean movementFrame) {
        if (layoutPass(adapterViewHandler, animation, left, top, right, bottom, movementFrame)) {
            return;
        }
        if (!layoutPass(adapterViewHandler, animation, left, top, right, bottom, false)) {
            mLayout.postRequestLayout();
        }
    }

    private boolean layoutPass(
            final AdapterViewHandler adapterViewHandler,
            final Animation animation,
            final int left,
            final int top,
            final int right,
            final int bottom,
            final boolean movementFrame) {
        mResetConsumption = 0;
        mClippedSeekOffset = 0L;
        resolveLogicalDirection();
        mLayout.stateRestorer().restoreWhenDataArrives();
        final LayoutRequestCoordinator<Cell> req = mLayout.requestCoordinator();
        if (req.isDeferredSelection()) req.remapSelection(null);
        if (req.isDeferredSelection()
                || mLayout.stateRestorer().shouldRetryRestore()
                || (req.deferredReveal() != null && !req.resolveDeferredReveal())) {
            mFrameDisplacement = 0;
            mLayout.postRequestLayout();
            return true;
        }
        if (req.retryReveal()) {
            req.remapReveal(null);
            if (req.retryReveal()) {
                mFrameDisplacement = 0;
                mLayout.postRequestLayout();
                return true;
            }
        }
        final int size = mLayout.getScrollDirectionManager().getDrawSize(left, top, right, bottom);
        mLayout.getScrollDirectionManager().setViewport(size);
        final UpdateTarget reveal = req.pendingReveal();
        final boolean revealing = reveal != null;
        final int revealGeneration = revealing ? mLayout.bindingGeneration() : 0;
        final int committedStart = mStartCellPosition;
        final int committedOffset = mOffset;
        final boolean firstLayout = mIsFirstLayout;
        mLayout.setCellHost(adapterViewHandler);
        mLayout.mAdapterViewManager.beginLayoutPass();
        try {
            final int revealDisplacement = revealing ? req.prepareReveal(size) : 0;
            if (revealing && req.pendingReveal() == reveal) req.setBindingReveal(reveal);
            mLayout.setCellHost(adapterViewHandler);
            if (!revealing && req.hasPendingJump()) {
                req.applyPendingJump(adapterViewHandler, true);
                mLayout.setCellHost(adapterViewHandler);
            }
            req.setBindingSelection(!revealing && req.hasUndrawnSelection());
            mStartCellPosition = getStartCellPositionToDraw();

            final boolean appendedTail =
                    mLayout.updateCoordinator().consumeTailFollow()
                            && !revealing
                            && !mLayout.isAFingerDown()
                            && animation.getDisplacement() == 0
                            && animation.getSeekTarget() == Animation.NO_SEEK_TARGET;
            if (appendedTail) {
                placeAppendedTail(adapterViewHandler, size);
            }
            final int displacement =
                    revealing ? revealDisplacement : getDisplacementToApply(animation);
            if (!revealing && displacement != 0 && animation.isAGesture()) {
                req.setHoldingReveal(false);
            }
            if (mLayout.usesSpatialPlacement()) {
                return layoutSpatialWindow(
                        adapterViewHandler, (SpatialLayout) mLayout, size, displacement);
            }

            final int breadth =
                    mLayout.getScrollDirectionManager().getDrawBreadth(left, top, right, bottom);
            final int newSize = size - mLayout.getStartSizePadding() - mLayout.getEndSizePadding();
            final SnapAndReadingLineEngine<Cell> snap = mLayout.snapEngine();
            if (snap.hasExplicitReadingLine()) {
                final int paddedBreadth =
                        breadth - mLayout.getStartBreadthPadding() - mLayout.getEndBreadthPadding();
                if (!revealing && snap.alignmentViewportChanged(newSize, paddedBreadth)) {
                    snap.rememberAlignmentTarget(snap.alignmentSize());
                }
                snap.updateAlignmentViewport(newSize, paddedBreadth);
            }
            if (mIsFirstLayout) {
                initializeFirstLayoutAnchor(size, newSize);
            }

            final int animationId = animation.getId();
            final boolean continuedAnimation = animationId == mAnimationId;

            mLayout.updateCoordinator().setLastLayoutStartPadding(mLayout.getStartSizePadding());
            if (!continuedAnimation && !mLayout.mCells.isEmpty()) {
                startAnimation(animation, newSize, displacement);
            } else if (continuedAnimation) {
                mAnimationDisplacement += displacement;
            }

            if (!movementFrame && !mAStopIsOwedToAJump) {
                mOffset = remeasuredWindowStart(size);
                if (!revealing
                        && !appendedTail
                        && !firstLayout
                        && displacement == 0
                        && animation.getSeekTarget() == Animation.NO_SEEK_TARGET) {
                    applyViewportShrinkTailPinning(size);
                }
            }
            final int previousOffset = mOffset;
            final int adjust = setOffset(displacement, newSize);
            mAnimationDisplacement += adjust;
            mFrameDisplacement = displacement + adjust;

            final int viewportEnd = size;
            final long movedStart = (long) previousOffset + mFrameDisplacement;
            final int sourceCell = mStartCellPosition;
            final int seekGeneration = mLayout.bindingGeneration();
            final boolean seekReversed = mLayout.getScrollDirectionManager().reversed();
            final boolean seekStackFromEnd = mStackFromEnd;
            if (!mLayout.mCells.isEmpty()) {
                mLayout.prefetchCoordinator()
                        .syncBoundCacheViewport(mFrameDisplacement, viewportEnd);
            }
            try {
                final boolean indexed =
                        mFiller.seekDisjointWindow(
                                movedStart,
                                viewportEnd,
                                seekGeneration,
                                seekReversed,
                                seekStackFromEnd);
                if (mLayout.cellHost() == null) {
                    mLayout.setCellHost(adapterViewHandler);
                    if (mIsFirstLayout) {
                        initializeFirstLayoutAnchor(size, newSize);
                        mAnimationDisplacement = 0;
                        mFrameDisplacement = 0;
                    }
                }
                if (movementFrame && !mLayout.mCells.isEmpty()) {
                    mFiller.moveCells(mFrameDisplacement, viewportEnd, breadth);
                } else {
                    mFiller.layoutCells(viewportEnd, breadth);
                }

                final boolean prepend = movedStart > viewportEnd;
                int reseekAttempts = 0;
                while (indexed
                        && mFiller.seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)
                        && mLayout.measuredIndexIsValid()
                        && mLayout.indexedSeekNeedsReseek()) {
                    if (++reseekAttempts > MAX_PATCH_RESEEKS) {
                        mLayout.failIndexedSeek();
                        break;
                    }
                    while (!mLayout.mCells.isEmpty()) {
                        mFiller.removeEdgeCell(mLayout.mCells.size() - 1);
                    }
                    if (!mFiller.reseekDisjointWindow(
                            sourceCell,
                            movedStart,
                            viewportEnd,
                            prepend,
                            seekGeneration,
                            seekReversed,
                            seekStackFromEnd)) {
                        if (mFiller.seekSceneIntact(
                                seekGeneration, seekReversed, seekStackFromEnd)) {
                            mLayout.failIndexedSeek();
                        }
                        break;
                    }
                    mFiller.layoutCells(viewportEnd, breadth);
                }

                final boolean replayRequired =
                        indexed
                                && mFiller.seekSceneIntact(
                                        seekGeneration, seekReversed, seekStackFromEnd)
                                && !mLayout.measuredIndexIsValid();
                mLayout.finishFiniteSeek();
                if (replayRequired) {
                    while (!mLayout.mCells.isEmpty()) {
                        mFiller.removeEdgeCell(mLayout.mCells.size() - 1);
                    }
                    mStartCellPosition = sourceCell;
                    mClippedSeekOffset = 0L;
                    mOffset = (int) movedStart;
                    mFiller.layoutCells(viewportEnd, breadth);
                }
            } finally {
                mLayout.finishFiniteSeek();
            }

            if (req.selectionNeedsRetry()) return false;
            if (req.bindingReveal() != null && revealGeneration != mLayout.bindingGeneration()) {
                if (mLayout.mCells.isEmpty()
                        && mLayout.updateCoordinator().updateAnchor() == null
                        && !mIsFirstLayout
                        && !req.hasPendingJump()) {
                    mStartCellPosition = committedStart;
                    mOffset = committedOffset;
                    mIsFirstLayout = firstLayout;
                }
                if (reveal == req.pendingReveal()) return false;
            }
            if (mLayout.cellHost() == null) {
                mLayout.setCellHost(adapterViewHandler);
                if (mIsFirstLayout) initializeFirstLayoutAnchor(size, newSize);
                mAnimationDisplacement = 0;
                mFrameDisplacement = 0;
                if (mLayout.getAdapterCount() > 0 && mLayout.mCells.isEmpty()) {
                    final int count = mLayout.getCellCount();
                    if (count > 0) {
                        mStartCellPosition = Math.max(0, Math.min(mStartCellPosition, count - 1));
                    }
                    mFiller.layoutCells(viewportEnd, breadth);
                }
            } else if (!mFiller.seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)
                    && mLayout.mCells.isEmpty()
                    && mLayout.getCellCount() > 0) {
                mStartCellPosition =
                        Math.max(0, Math.min(mStartCellPosition, mLayout.getCellCount() - 1));
            }

            final int endpointDirection =
                    revealing && req.revealEdge() != null && !mLayout.isCircular()
                            ? Integer.signum(mOffset)
                            : displacement;
            if (resetWhenNoCellsAreDrawn(newSize, endpointDirection)) {
                if (revealing
                        || firstLayout
                        || !animation.isAGesture()
                        || mLayout.isCircular()
                        || !mFiller.seekSceneIntact(
                                seekGeneration, seekReversed, seekStackFromEnd)) {
                    mResetConsumption = 0;
                }
                mLayout.onAnimationStopped();
                mAnimationDisplacement = 0;
                mFrameDisplacement = 0;
                mFiller.layoutCells(viewportEnd, breadth);
            }

            if (snap.alignmentTarget() != LayoutManager.INVALID_POSITION
                    && !mLayout.mCells.isEmpty()) {
                final int position = mLayout.clampToAdapter(snap.alignmentTarget());
                final Cell cell = mLayout.drawnScene(mLayout.getCellPosition(position));
                if (cell != null) {
                    applyOverScrollCorrection(
                            newSize, breadth, snap.getSnapToPixelDistance(newSize, cell));
                }
                if (req.selectionNeedsRetry()) return false;
                snap.clearAlignmentTarget();
            }
            correctOverScroll(newSize, breadth);
            holdTheSeekTarget(animation, displacement, newSize, breadth);
            mLayout.metrics().requestLayoutWhenADrawnCellOutgrowsTheMeasure();
            stopWhenAJumpIsOwed();
            stopAndSelectWhenHeld(newSize);

            if (!req.isHoldingReveal() && !req.hasPendingReveal() && !req.hasPendingJump()) {
                checkSelectWhileScrollingAttribute(newSize);
            }
            mLayout.prefetchCoordinator().syncBoundCacheViewport(mFrameDisplacement, viewportEnd);
            mLayout.synchronizeViewportChildren(viewportEnd);
            if (revealing && reveal == req.pendingReveal() && newSize > 0) {
                if (revealGeneration != mLayout.bindingGeneration()) {
                    mLayout.postRequestLayout();
                    return true;
                }
                req.commitReveal();
            }
            mLayout.prefetchCoordinator().syncBoundCacheViewport(mFrameDisplacement, viewportEnd);
            mLastLaidOutSize = size;
            mLastLayoutEndPadding = mLayout.getEndSizePadding();
            finishWindowLayout(true);
            return true;
        } finally {
            endLayoutPass(req, reveal);
        }
    }

    private void endLayoutPass(
            final LayoutRequestCoordinator<Cell> req, final UpdateTarget reveal) {
        req.setBindingReveal(null);
        req.setBindingSelection(false);
        mLayout.mAdapterViewManager.endLayoutPass();
        mLayout.finishDetachedViews();
        if (req.deferredReveal() != null && req.deferredReveal() == reveal) {
            req.resolveDeferredReveal();
        }
    }

    /**
     * Idle-guarded viewport-shrink tail pinning for chat/stackFromEnd/TailFollow layouts when an
     * IME or inset change reduces the available viewport without changing item count.
     */
    private void applyViewportShrinkTailPinning(final int newSize) {
        if (mLastLaidOutSize <= 0 || mLayout.mCells.isEmpty() || mLayout.isCircular()) return;
        final int previousEnd = mLastLaidOutSize - mLastLayoutEndPadding;
        final int currentEnd = newSize - mLayout.getEndSizePadding();
        final int shrink = previousEnd - currentEnd;
        if (shrink <= 0) return;
        if (mLayout.isAFingerDown()) return;
        final LayoutHostPort host = mLayout.hostPort();
        if (host != null && host.isUserActivelyScrolling()) return;

        final Cell last = mLayout.mCells.get(mLayout.mCells.size() - 1);
        final int lastAdapterPos = mLayout.getAdapterCount() - 1;
        final boolean atTailForStackFromEnd =
                mStackFromEnd
                        && lastAdapterPos >= 0
                        && mLayout.getLastPositionInDrawnCell(last) == lastAdapterPos
                        && mLayout.getCellEnd(last) <= previousEnd + 1;
        final TailFollow<Cell> tailFollow = mLayout.updateCoordinator().tailFollow();
        final boolean nearTailForFollow =
                !atTailForStackFromEnd
                        && tailFollow != null
                        && tailFollow.isNearTailForViewportShrink(previousEnd);
        if (atTailForStackFromEnd || nearTailForFollow) {
            mOffset = LayoutManager.drawingCoordinate((long) mOffset - shrink);
        }
    }

    private void initializeFirstLayoutAnchor(final int size, final int newSize) {
        if (mLayout.getAdapterCount() == 0) return;
        mIsFirstLayout = false;
        final SnapAndReadingLineEngine<Cell> snap = mLayout.snapEngine();
        if (mStackFromEnd) {
            mStartCellPosition = mLayout.getCellPosition(mLayout.getAdapterCount() - 1);
        }
        if (!mStackFromEnd && !snap.needsIncomingViewForRedrawOffset()) {
            mOffset =
                    snap.absoluteSnapPosition(
                            snap.hasExplicitReadingLine() ? newSize : size, 0, Move.none);
            return;
        }
        final int firstPosition = mLayout.getFirstAdapterPositionInCell(mStartCellPosition);
        final Cell cell = mLayout.getLayoutCell(firstPosition);
        final int cellSize = mLayout.getCellSize(cell);
        mOffset =
                mStackFromEnd
                        ? size - mLayout.getEndSizePadding() - cellSize
                        : snap.absoluteSnapPosition(
                                snap.hasExplicitReadingLine() ? newSize : size,
                                cellSize,
                                Move.none);
        mLayout.recycleViews(cell);
    }

    private void placeAppendedTail(final AdapterViewHandler host, final int size) {
        final int last = mLayout.getAdapterCount() - 1;
        final TailFollow<Cell> tailFollow = mLayout.updateCoordinator().tailFollow();
        if (last < 0 || tailFollow == null) return;
        final int extent = tailFollow.measure(last);
        if (extent < 0) return;
        mLayout.updateCoordinator().rememberUpdateTargets(false);
        mLayout.recycleCells(host);
        mStartCellPosition = last;
        mOffset = size - mLayout.getEndSizePadding() - extent;
        mIsFirstLayout = false;
    }

    private boolean layoutSpatialWindow(
            final AdapterViewHandler host,
            final SpatialLayout layout,
            final int size,
            final int displacement) {
        if (!mLayout.mCells.isEmpty()) {
            mLayout.prefetchCoordinator().syncBoundCacheViewport(displacement, size);
        }
        final LayoutRequestCoordinator<Cell> req = mLayout.requestCoordinator();
        if (!placeSpatialWindow(layout, size, displacement)) {
            if (req.bindingReveal() != null && req.pendingReveal() == req.bindingReveal()) {
                return false;
            }
            mLayout.setCellHost(host);
            mStartCellPosition = getStartCellPositionToDraw();
            if (!placeSpatialWindow(layout, size, 0)) {
                mFrameDisplacement = 0;
                mLayout.mAdapterViewManager.finishJump();
                mLayout.postRequestLayout();
                return true;
            }
        }
        if (req.bindingReveal() != null
                && req.pendingReveal() == req.bindingReveal()
                && size - mLayout.getStartSizePadding() - mLayout.getEndSizePadding() > 0) {
            req.commitReveal();
        }
        if (mFrameDisplacement != 0) mLayout.discardReflowAnchor();
        if (!mLayout.mCells.isEmpty()) {
            final Cell first = mLayout.mCells.get(0);
            mStartCellPosition = mLayout.getFirstPositionInDrawnCell(first);
            mOffset = mLayout.getPlacedSceneStart(first);
            mIsFirstLayout = false;
        } else if (layout.gapAnchorPosition() != LayoutManager.INVALID_POSITION) {
            mStartCellPosition = layout.gapAnchorPosition();
            mOffset = layout.gapAnchorOffset();
            mIsFirstLayout = false;
            final UpdateTarget anchor = mLayout.updateCoordinator().updateAnchor();
            if (anchor == null || anchor.getPosition() != mStartCellPosition) {
                mLayout.updateCoordinator()
                        .setUpdateAnchor(
                                new UpdateTarget(
                                        mStartCellPosition,
                                        mLayout.stableIdAt(mStartCellPosition)));
            }
        }
        stopWhenAJumpIsOwed();
        if (mFrameDisplacement != displacement && !mLayout.isAFingerDown()) {
            mLayout.onAnimationStopped();
        }
        mLayout.prefetchCoordinator().syncBoundCacheViewport(mFrameDisplacement, size);
        mLastLaidOutSize = size;
        mLastLayoutEndPadding = mLayout.getEndSizePadding();
        finishWindowLayout(!mLayout.mCells.isEmpty());
        return true;
    }

    private boolean placeSpatialWindow(
            final SpatialLayout layout, final int size, final int displacement) {
        final int generation = mLayout.bindingGeneration();
        final int offset = mIsFirstLayout ? mLayout.getStartSizePadding() : mOffset;
        mLayout.mAdapterViewManager.beginSceneBindings();
        try {
            mFrameDisplacement = layout.placeWindow(mStartCellPosition, offset, displacement, size);
            return generation == mLayout.bindingGeneration();
        } catch (final AdapterViewManager.StaleSceneBinding changed) {
            return false;
        } finally {
            mLayout.mAdapterViewManager.endSceneBindings();
        }
    }

    private void finishWindowLayout(final boolean restoreFocus) {
        mLayout.mAdapterViewManager.finishUpdateLayout();
        mLayout.mAdapterViewManager.finishJump();
        mLayout.finishDetachedViews();
        if (restoreFocus) {
            mLayout.updateCoordinator().onFinishWindowLayout(true);
            mLayout.focusCoordinator().commitShelfFocus();
        }
        mLayout.requestCoordinator().updateDrawnSelection();
        mLayout.mSelectedPositionManager.onViewsDrawn(mLayout);
    }

    int getStartCellPositionToDraw() {
        final int startCell = mStartCellPosition < 0 ? 0 : mStartCellPosition;
        final int adapterCount = mLayout.getAdapterCount();
        if (mLayout.getFirstAdapterPositionInCell(startCell) < adapterCount) return startCell;
        return mLayout.getCellPosition(Math.max(adapterCount - 1, 0));
    }

    Cell finiteReadingRow(final int viewportEnd) {
        if (mLayout.hasSceneGeometry()
                || mLayout.isCircular()
                || mLayout.isSnapToPosition()
                || mLayout.getCellSpacing() < 0
                || mLayout.mCells.isEmpty()) {
            return null;
        }
        return mLayout.readingRow(viewportEnd);
    }

    private int remeasuredWindowStart(final int viewportEnd) {
        final Cell anchor = finiteReadingRow(viewportEnd);
        if (anchor == null || anchor == mLayout.mCells.get(0)) return mOffset;
        long corrected = mOffset;
        for (int i = 0; i < mLayout.mCells.size(); i++) {
            final Cell cell = mLayout.mCells.get(i);
            if (cell == anchor) break;
            final int placedExtent = mLayout.getCellEnd(cell) - mLayout.getCellStart(cell);
            corrected += (long) placedExtent - mLayout.getCellSize(cell);
        }
        return LayoutManager.drawingCoordinate(corrected);
    }

    private boolean resetWhenNoCellsAreDrawn(final int size, final int scrollDisplacement) {
        if (mLayout.mAdapterViewManager.getAdapterCount() <= 0 || !mLayout.mCells.isEmpty()) {
            return false;
        }
        final Move direction = mLayout.getMove(scrollDisplacement);
        // After skipping the entire finite list, the cursor is at the first cell's start
        // for prepend, or just beyond the last cell including its trailing spacing for append.
        final long cursor = (long) mOffset + mClippedSeekOffset;
        if (scrollDisplacement == 0) return true;
        final boolean prepend = scrollDisplacement > 0;
        final int endpoint = prepend ? 0 : mLayout.getCellCount() - 1;
        final Cell cell =
                mLayout.getLayoutCell(
                        prepend ? 0 : mLayout.getFirstAdapterPositionInCell(endpoint));
        final int extent = mLayout.getCellSize(cell);
        mOffset = mLayout.snapEngine().absoluteSnapPosition(size, extent, direction);
        mLayout.recycleViews(cell);
        mStartCellPosition = endpoint;
        final long alignedCursor =
                prepend ? mOffset : (long) mOffset + extent + mLayout.getCellSpacing();
        mResetConsumption =
                LayoutManager.drawingCoordinate(mFrameDisplacement + alignedCursor - cursor);
        return true;
    }

    private void correctOverScroll(final int size, final int breadth) {
        if (mLayout.mCells.isEmpty() || mAttributes.isCircularScroll()) return;
        if (shortContentAtEnd(size)) {
            final Cell last = mLayout.mCells.get(mLayout.mCells.size() - 1);
            applyOverScrollCorrection(
                    size, breadth, mLayout.getStartSizePadding() + size - mLayout.getCellEnd(last));
            return;
        }
        applyOverScrollCorrection(size, breadth, getMoveForwardOverDrawAdjust(size, 0));
        applyOverScrollCorrection(size, breadth, getMoveBackwardOverDrawAdjust(size, 0));
    }

    boolean shortContentAtEnd(final int size) {
        if (!mStackFromEnd || mStartCellPosition != 0) return false;
        final Cell last = mLayout.mCells.get(mLayout.mCells.size() - 1);
        return mLayout.getLastPositionInDrawnCell(last) == mLayout.getAdapterCount() - 1
                && (long) mLayout.getCellEnd(last) - mLayout.getCellStart(mLayout.mCells.get(0))
                        <= size;
    }

    private void applyOverScrollCorrection(
            final int size, final int breadth, final int correction) {
        if (correction == 0) return;
        mAnimationDisplacement = 0;
        mFrameDisplacement += correction;
        mOffset += correction;
        final int viewportEnd = size + mLayout.getStartSizePadding() + mLayout.getEndSizePadding();
        if (mLayout.usesStandardCellLayout()) mFiller.moveCells(correction, viewportEnd, breadth);
        else mFiller.layoutCells(viewportEnd, breadth);
    }

    private void holdTheSeekTarget(
            final Animation animation, final int displacement, final int size, final int breadth) {
        final int seekTarget = animation.getSeekTarget();
        if (seekTarget == Animation.NO_SEEK_TARGET || !mLayout.isPositionDrawn(seekTarget)) return;
        final long cellIndex =
                mLayout.snapEngine().getCellIndexOf(mLayout.getCellPosition(seekTarget));
        final int distanceLeft =
                mLayout.snapEngine().getScrollDistanceToADrawnCell(size, cellIndex);
        if (Integer.signum(distanceLeft) == -Integer.signum(displacement)) {
            applyOverScrollCorrection(size, breadth, distanceLeft);
        }
    }

    private int getDisplacementToApply(final Animation animation) {
        if (mLayout.mAdapterViewManager.isEmpty() || isAJumpStoppingAnAnimation()) return 0;
        return mLayout.axisDelta(animation.getDisplacement());
    }

    private void stopWhenAJumpIsOwed() {
        final boolean stops = isAJumpStoppingAnAnimation();
        mAStopIsOwedToAJump = false;
        if (!stops) return;
        mHeldCell = null;
        mLayout.onAnimationStopped();
    }

    private boolean isAJumpStoppingAnAnimation() {
        return mAStopIsOwedToAJump && !mLayout.isAFingerDown();
    }

    private void stopAndSelectWhenHeld(final int size) {
        final Cell heldCell = mHeldCell;
        mHeldCell = null;
        if (heldCell == null) return;
        mLayout.onAnimationStopped();
        if (mAttributes.selectOnSnap() && mLayout.isSnapToPosition()) {
            final Cell snapCell = mLayout.snapEngine().getCellToSnapTo(size);
            mLayout.snapEngine().selectFromCell(snapCell == null ? heldCell : snapCell);
        }
    }

    private void checkSelectWhileScrollingAttribute(final int newWidth) {
        if (mAttributes.selectWhileScrolling()
                && (mLayout.snapEngine().alignment() != null
                        || mLayout.getEffectiveSnapPosition() != SnapPosition.onScreen)) {
            final Cell cell = mLayout.snapEngine().getNearestCellToSnapPosition(newWidth);
            if (cell != null) mLayout.snapEngine().selectFromCell(cell);
        }
    }

    void startAnimation(final Animation animation, final int size, final int displacement) {
        mAnimationId = animation.getId();
        mAnimationIsAGesture = animation.isAGesture();
        mLayout.setViewPageDistances(size);
        mAnimationDisplacement = displacement;
    }

    void preparePageFling(final Animation animation) {
        if (mLayout.mCells.isEmpty() || animation.getId() == mAnimationId) return;
        startAnimation(animation, mLayout.getSizeInsidePadding(mViewGroup), 0);
    }

    private int setOffset(final int displacement, final int size) {
        final int overDrawAdjust =
                getOverDrawAdjust(mAttributes.isCircularScroll(), size, displacement);
        mOffset += displacement + overDrawAdjust;
        return overDrawAdjust;
    }

    private int getOverDrawAdjust(
            final boolean isCircularScroll, final int size, final int displacement) {
        if (mLayout.mCells.isEmpty() || isCircularScroll) return 0;
        if (mAttributes.isViewPager() && mAnimationIsAGesture) {
            final int pageDistance =
                    mAnimationDisplacement < 0
                            ? mLayout.mViewPageDistanceForward
                            : mLayout.mViewPageDistanceBack;
            if (Math.abs(mAnimationDisplacement) > pageDistance) return -displacement;
        }
        final Move move = mLayout.getMove(displacement);
        if (move == Move.forward) {
            return getMoveForwardOverDrawAdjust(size, displacement);
        }
        return getMoveBackwardOverDrawAdjust(size, displacement);
    }

    private int getMoveBackwardOverDrawAdjust(final int size, final int displacement) {
        final Cell cell = mLayout.mCells.get(mLayout.mCells.size() - 1);
        if (mLayout.getLastPositionInDrawnCell(cell)
                != mLayout.mAdapterViewManager.getAdapterCount() - 1) {
            return 0;
        }
        final int drawLimit = mLayout.snapEngine().drawLimitMoveBackward(size, cell);
        final int startMostPixel = mLayout.getCellStart(cell) + displacement;
        if (startMostPixel >= drawLimit) return 0;
        mHeldCell = cell;
        return drawLimit - startMostPixel;
    }

    private int getMoveForwardOverDrawAdjust(final int size, final int displacement) {
        final Cell firstCell = mLayout.mCells.get(0);
        if (mLayout.getFirstPositionInDrawnCell(firstCell) != 0) return 0;
        final int drawLimit = mLayout.snapEngine().drawLimitMoveForward(size, firstCell);
        final int endMostPixel = mLayout.getCellEnd(firstCell) + displacement;
        if (endMostPixel <= drawLimit) return 0;
        mHeldCell = firstCell;
        return drawLimit - endMostPixel;
    }

    int getNextCellPosition() {
        if (mLayout.mCells.isEmpty()) return mStartCellPosition;
        final Cell last = mLayout.mCells.get(mLayout.mCells.size() - 1);
        return incrementCellPosition(
                mLayout.getCellPosition(mLayout.getFirstPositionInDrawnCell(last)));
    }

    int incrementCellPosition(int endCellPosition) {
        if (mLayout.mAdapterViewManager.isEmpty()) return endCellPosition;
        endCellPosition++;
        final int cellCount = mLayout.windowCellLimit();
        if (endCellPosition >= cellCount && mAttributes.isCircularScroll()) return 0;
        return mAttributes.isCircularScroll()
                ? endCellPosition
                : Math.min(cellCount, endCellPosition);
    }

    int decrementCellPosition(int position) {
        if (mLayout.mAdapterViewManager.isEmpty()) return position;
        position--;
        final int cellCount = mLayout.windowCellLimit();
        if (position < 0 && mAttributes.isCircularScroll()) return cellCount - 1;
        return mAttributes.isCircularScroll() ? position : Math.max(-1, position);
    }
}
