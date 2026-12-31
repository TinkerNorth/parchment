// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;

/**
 * Coordinates asynchronous viewport reveal, jump, and selection requests on behalf of {@link
 * LayoutManager}.
 */
final class LayoutRequestCoordinator<Cell> {
    private final LayoutManager<Cell> mLayout;
    private final ViewGroup mViewGroup;
    private final LayoutManagerAttributes mAttributes;

    private UpdateTarget mResolvingReveal;
    private boolean mRetryReveal;
    private UpdateTarget mPendingReveal;
    private UpdateTarget mBindingReveal;
    private UpdateTarget mDeferredReveal;
    private long mResolvingSelectionRequest = -1L;
    private boolean mDeferredSelection;
    private boolean mRevealPrepared;
    private Integer mRevealEdge;
    private long mRevealRequest;
    private long mSelectionRequest;
    private long mHostSelectionViewport = -1L;
    private boolean mHoldingReveal;
    private int mPendingJumpPosition = LayoutManager.INVALID_POSITION;
    private long mPendingJumpId;
    private boolean mPendingJumpHasId;
    private boolean mPendingJumpBindingsCurrent;
    private AdapterViewHandler mPendingJumpHost;
    private boolean mBindingSelection;
    private long mSelectedId;
    private boolean mHasSelectedId;
    private int mDrawnSelection = LayoutManager.INVALID_POSITION;

    LayoutRequestCoordinator(
            final LayoutManager<Cell> layout,
            final ViewGroup viewGroup,
            final LayoutManagerAttributes attributes) {
        mLayout = layout;
        mViewGroup = viewGroup;
        mAttributes = attributes;
    }

    UpdateTarget pendingReveal() {
        return mPendingReveal;
    }

    UpdateTarget bindingReveal() {
        return mBindingReveal;
    }

    void setBindingReveal(final UpdateTarget target) {
        mBindingReveal = target;
    }

    UpdateTarget deferredReveal() {
        return mDeferredReveal;
    }

    Integer revealEdge() {
        return mRevealEdge;
    }

    boolean retryReveal() {
        return mRetryReveal;
    }

    boolean hasPendingReveal() {
        return mPendingReveal != null;
    }

    boolean isHoldingReveal() {
        return mHoldingReveal;
    }

    void setHoldingReveal(final boolean holding) {
        mHoldingReveal = holding;
    }

    boolean isDeferredSelection() {
        return mDeferredSelection;
    }

    void setDeferredSelection(final boolean deferred) {
        mDeferredSelection = deferred;
    }

    void clearDeferredSelection() {
        mDeferredSelection = false;
        mResolvingSelectionRequest = -1L;
    }

    boolean isBindingSelection() {
        return mBindingSelection;
    }

    void setBindingSelection(final boolean binding) {
        mBindingSelection = binding;
    }

    long selectionRequest() {
        return mSelectionRequest;
    }

    long resolvingSelectionRequest() {
        return mResolvingSelectionRequest;
    }

    long viewportRequest() {
        return mRevealRequest;
    }

    int pendingJumpPosition() {
        return mPendingJumpPosition;
    }

    boolean pendingJumpHasId() {
        return mPendingJumpHasId;
    }

    long pendingJumpId() {
        return mPendingJumpId;
    }

    AdapterViewHandler pendingJumpHostForTest() {
        return mPendingJumpHost;
    }

    void setPendingJumpHostForTest(final AdapterViewHandler host) {
        mPendingJumpHost = host;
    }

    void resetDrawnSelection() {
        mDrawnSelection = LayoutManager.INVALID_POSITION;
    }

    void remapDrawnSelection(final AdapterUpdate update) {
        if (mDrawnSelection != LayoutManager.INVALID_POSITION) {
            mDrawnSelection = update.mapPosition(mDrawnSelection);
        }
    }

    void updateDrawnSelection() {
        final int selection = mLayout.getSelectedPosition();
        if (mDrawnSelection == selection) return;
        final View previous = mLayout.getViewForPosition(mDrawnSelection);
        if (previous != null) previous.setSelected(false);
        final View selected = mLayout.getViewForPosition(selection);
        if (selected != null) selected.setSelected(true);
        mDrawnSelection = selection;
    }

    Long selectedIdBoxed() {
        return mHasSelectedId ? mSelectedId : null;
    }

    boolean hasUndrawnSelection() {
        final int target = mLayout.snapEngine().alignmentTarget();
        return target != LayoutManager.INVALID_POSITION
                && target == mLayout.getSelectedPosition()
                && mLayout.mCells.isEmpty();
    }

    boolean selectionNeedsRetry() {
        return mDeferredSelection
                || (mBindingSelection && hasPendingJump() && mLayout.mCells.isEmpty());
    }

    boolean pendingJumpReplacesCells() {
        if (!hasPendingJump()) return false;
        if (mLayout.snapEngine().hasExplicitReadingLine() || mLayout.usesSpatialPlacement()) {
            return !mLayout.isPositionDrawn(mPendingJumpPosition);
        }
        return true;
    }

    void remapSelection(final AdapterUpdate update) {
        if (mResolvingSelectionRequest == mSelectionRequest
                || (mDeferredReveal != null && mHasSelectedId)) {
            return;
        }
        if (!resolveSelection(mDeferredSelection ? null : update)) mDeferredSelection = true;
    }

    boolean resolveSelection(final AdapterUpdate update) {
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        final int swap = views.adapterSwapGeneration();
        final int previous = mLayout.getSelectedPosition();
        final boolean hadId = mHasSelectedId;
        final long previousId = mSelectedId;
        final UpdateTarget selected = new UpdateTarget(previous, selectedIdBoxed());
        final boolean resolvingJump = update == null && hadId && hasPendingJump();
        final int generation = mLayout.bindingGeneration();
        final boolean resolved;
        mResolvingSelectionRequest = update == null && mHasSelectedId ? mSelectionRequest : -1L;
        try {
            resolved = selected.apply(update, views, true);
        } finally {
            mResolvingSelectionRequest = -1L;
        }
        if (!views.isAdapterSwapCurrent(swap)
                || previous != mLayout.getSelectedPosition()
                || selectionIdChanged(hadId, previousId)) {
            return true;
        }
        if (!resolved) return false;
        final Long id = selected.getId();
        if (resolvingJump
                && generation != mLayout.bindingGeneration()
                && (id == null || id != previousId)) {
            return false;
        }
        final int nextSelection = selected.getPosition();
        if (hasUndrawnSelection()) {
            mLayout.snapEngine().setAlignmentTarget(nextSelection);
            if (nextSelection != LayoutManager.INVALID_POSITION) {
                mLayout.setStartCellPosition(mLayout.getCellPosition(nextSelection));
            }
        }
        if (nextSelection == LayoutManager.INVALID_POSITION
                && mLayout.getSelectedPosition() != LayoutManager.INVALID_POSITION) {
            clearMissingSelection();
        } else {
            applySelection(nextSelection, id != null, id != null ? id : 0L);
        }
        return true;
    }

    void clearMissingSelection() {
        mDeferredSelection = false;
        mHasSelectedId = false;
        mSelectedId = 0L;
        mLayout.mSelectedPositionManager.setSelectNothing();
    }

    boolean restoreAfterAdapterSwap(final int pendingPosition, final int swap) {
        final AdapterViewManager manager = mLayout.mAdapterViewManager;
        final int selected = mLayout.getSelectedPosition();
        selectPosition(selected);
        if (!manager.isAdapterSwapCurrent(swap)) return false;
        final boolean empty = manager.isEmpty();
        if (!manager.isAdapterSwapCurrent(swap)) return false;
        final SnapAndReadingLineEngine<Cell> snap = mLayout.snapEngine();
        final WindowLayoutDriver<Cell> window = mLayout.windowDriver();
        if (empty) {
            snap.clearAlignmentTarget();
            window.resetWindowOrigin();
            if (selected != LayoutManager.INVALID_POSITION)
                mLayout.mSelectedPositionManager.setSelectNothing();
            return manager.isAdapterSwapCurrent(swap);
        }
        final int last = mLayout.getAdapterCount() - 1;
        if (!manager.isAdapterSwapCurrent(swap)) return false;
        if (selected > last) selectPosition(last);
        if (!manager.isAdapterSwapCurrent(swap)) return false;
        if (pendingPosition == LayoutManager.INVALID_POSITION) return true;
        final int clamped = mLayout.clampToAdapter(pendingPosition);
        if (!manager.isAdapterSwapCurrent(swap)) return false;
        final int cell = mLayout.getCellPosition(clamped);
        if (!manager.isAdapterSwapCurrent(swap)) return false;
        window.setStartCellPosition(cell);
        window.setOffset(mLayout.getStartSizePadding());
        if (snap.hasExplicitReadingLine()) snap.setAlignmentTarget(clamped);
        if (mLayout.savesItemPositionAnchor()) {
            final Long id = mLayout.stableIdAt(clamped);
            if (!manager.isAdapterSwapCurrent(swap)) return false;
            mLayout.updateCoordinator().setUpdateAnchor(new UpdateTarget(clamped, id));
        }
        if (!window.isStackFromEnd()
                && !snap.hasExplicitReadingLine()
                && snap.needsIncomingViewForRedrawOffset()) {
            window.setFirstLayout(true);
        }
        return true;
    }

    boolean selectPosition(final int position) {
        return selectPosition(position, ++mSelectionRequest);
    }

    private boolean selectAndCheckRequest(final int position, final long viewport) {
        final long request = ++mSelectionRequest;
        selectPosition(position, request);
        return isSelectionRequestCurrent(request) && viewport == viewportRequest();
    }

    private boolean selectPosition(final int position, final long request) {
        final int swap = mLayout.mAdapterViewManager.adapterSwapGeneration();
        final boolean hasNextId = mLayout.hasStableIdAt(position);
        final long nextId = hasNextId ? mLayout.stableIdValueAt(position) : 0L;
        return isSelectionRequestCurrent(request)
                && mLayout.mAdapterViewManager.isAdapterSwapCurrent(swap)
                && applySelection(position, hasNextId, nextId);
    }

    boolean isSelectionRequestCurrent(final long request) {
        return request == mSelectionRequest;
    }

    boolean selectionIdChanged(final boolean hasId, final long id) {
        return hasId != mHasSelectedId || (hasId && id != mSelectedId);
    }

    boolean applySelection(final int position, final boolean hasNextId, final long nextId) {
        final boolean identityChanged = selectionIdChanged(hasNextId, nextId);
        mDeferredSelection = false;
        mHasSelectedId = hasNextId;
        mSelectedId = nextId;
        return mLayout.mSelectedPositionManager.setSelectedPosition(position, identityChanged);
    }

    void selectStableSeekTarget(final int position) {
        if (mLayout.isSnapToPosition()
                && mAttributes.selectOnSnap()
                && mLayout.isPositionDrawn(position)) {
            selectPosition(position);
            mLayout.reportTheSelectionAtRest();
        }
    }

    void selectFromHost(final int position, final AdapterViewHandler host, final long viewport) {
        final long previous = mHostSelectionViewport;
        mHostSelectionViewport = viewport;
        try {
            mLayout.setSelected(position, host);
        } finally {
            mHostSelectionViewport = previous;
        }
    }

    private long viewportForSelection() {
        if (mHostSelectionViewport != -1L) {
            final long viewport = mHostSelectionViewport;
            mHostSelectionViewport = -1L;
            return viewport;
        }
        if (mLayout.usesSpatialPlacement() && (hasPendingReveal() || mHoldingReveal)) {
            cancelReveal();
        }
        return viewportRequest();
    }

    void setSelected(final int requestedPosition, final AdapterViewHandler adapterViewHandler) {
        final long request = viewportForSelection();
        final long selection = mSelectionRequest;
        final int adapterCount = mLayout.getAdapterCount();
        if (adapterCount == 0) return;
        final int position = getSelectionPosition(requestedPosition, adapterCount);
        if (!isSelectionRequestCurrent(selection)) return;
        if (mLayout.usesSpatialPlacement()) {
            if (!selectAndCheckRequest(position, request)) return;
            if (!mLayout.isPositionDrawn(position)) {
                schedulePendingJump(position, true, adapterViewHandler);
            } else {
                clearPendingJump();
            }
            return;
        }
        final boolean isViewOnScreen =
                mLayout.usesViewportTiles()
                        ? mLayout.isPositionDrawn(position)
                        : mLayout.getViewForPosition(position) != null;
        if (!mLayout.isSnapToPosition()) {
            clearPendingJump();
            if (!isViewOnScreen) return;
            if (request == viewportRequest() && adapterViewHandler == mViewGroup) cancelReveal();
            selectPosition(position);
            return;
        }
        if (!selectAndCheckRequest(position, request)) return;
        cancelReveal();
        mLayout.stateRestorer().clearPendingRestore();
        schedulePendingJump(position, true, adapterViewHandler);
    }

    boolean setSelected(final View view) {
        cancelReveal();
        clearPendingJump();
        return selectPosition(mLayout.getPosition(view));
    }

    int getSelectionPosition(final int requestedPosition, final int adapterCount) {
        if (mAttributes.isCircularScroll()) {
            final int remainder = requestedPosition % adapterCount;
            return remainder < 0 ? remainder + adapterCount : remainder;
        }
        return mLayout.clampToAdapter(requestedPosition);
    }

    boolean requestReveal(final int requested, final Integer edge) {
        clearPendingJump();
        final long request = ++mRevealRequest;
        final long selection = mSelectionRequest;
        final int generation = mLayout.bindingGeneration();
        final int count = mLayout.getAdapterCount();
        if (count == 0) return false;
        final int position = getSelectionPosition(requested, count);
        final Long id = mLayout.stableIdAt(position);
        if (request != viewportRequest()
                || !isSelectionRequestCurrent(selection)
                || generation != mLayout.bindingGeneration()) {
            return false;
        }
        mRetryReveal = false;
        mPendingReveal = new UpdateTarget(position, id);
        mRevealPrepared = false;
        mRevealEdge = edge;
        syncPendingLandingZone();
        return true;
    }

    void holdViewport() {
        clearReveal();
        clearPendingJump();
        mLayout.updateCoordinator().consumeTailFollow();
        mHoldingReveal = true;
        mLayout.windowDriver().clearHeldCellAndJumpStop();
        mLayout.snapEngine().clearAlignmentTarget();
    }

    void syncPendingLandingZone() {
        final LayoutPrefetchCoordinator<Cell> prefetch = mLayout.prefetchCoordinator();
        if (hasPendingJump()) {
            mLayout.mAdapterViewManager.setBoundCacheLandingZone(
                    mPendingJumpPosition, mPendingJumpPosition);
        } else if (mPendingReveal != null && !mRetryReveal) {
            final int revealPosition = mPendingReveal.getPosition();
            mLayout.mAdapterViewManager.setBoundCacheLandingZone(revealPosition, revealPosition);
        } else if (prefetch.settlingLandingFirst() >= 0
                && prefetch.settlingLandingLast() >= prefetch.settlingLandingFirst()) {
            mLayout.mAdapterViewManager.setBoundCacheLandingZone(
                    prefetch.settlingLandingFirst(), prefetch.settlingLandingLast());
        } else {
            mLayout.mAdapterViewManager.clearBoundCacheLandingZone();
        }
    }

    void cancelReveal() {
        mLayout.discardReflowAnchor();
        clearReveal();
    }

    void clearReveal() {
        mRevealRequest++;
        mRetryReveal = false;
        mPendingReveal = null;
        mHoldingReveal = false;
        syncPendingLandingZone();
    }

    void remapReveal(final AdapterUpdate update) {
        final UpdateTarget target = mPendingReveal;
        if (target == null) return;
        if (mLayout.mAdapterViewManager.isEmpty()) {
            clearReveal();
            return;
        }
        if (target == mResolvingReveal) return;
        if (update == null && target == mDeferredReveal) return;
        if (target == mBindingReveal && update == null && target.getId() != null) {
            mDeferredReveal = target;
            return;
        }
        final boolean needsLookup = mRetryReveal || target == mDeferredReveal;
        final AdapterUpdate change = needsLookup ? null : update;
        if (change == null && target.getId() != null) mResolvingReveal = target;
        final boolean resolved;
        try {
            resolved = target.apply(change, mLayout.mAdapterViewManager, false);
        } finally {
            if (mResolvingReveal == target) mResolvingReveal = null;
        }
        if (mPendingReveal != target) return;
        mRetryReveal = !resolved;
        if (resolved && target.getPosition() == LayoutManager.INVALID_POSITION)
            mPendingReveal = null;
        syncPendingLandingZone();
    }

    boolean resolveDeferredReveal() {
        final UpdateTarget reveal = mDeferredReveal;
        if (mHasSelectedId && !resolveSelection(null)) return false;
        final int generation = mLayout.bindingGeneration();
        if (!mLayout.focusCoordinator().applyDeferredFocusLookup()) return false;
        if (generation != mLayout.bindingGeneration() && mHasSelectedId) return false;
        mDeferredReveal = null;
        if (mPendingReveal == reveal) remapReveal(null);
        return true;
    }

    void commitReveal() {
        mLayout.updateCoordinator().setUpdateAnchor(mPendingReveal);
        mPendingReveal = null;
        syncPendingLandingZone();
    }

    int prepareReveal(final int size) {
        final int start = mLayout.getStartSizePadding();
        final int end = size - mLayout.getEndSizePadding();
        if (start >= end) return 0;
        mLayout.discardReflowAnchor();
        final UpdateTarget target = mPendingReveal;
        final int position = target.getPosition();
        final View drawn = mLayout.getViewForPosition(position);
        mLayout.windowDriver().clearHeldCellAndJumpStop();
        mLayout.snapEngine().clearAlignmentTarget();
        mHoldingReveal = true;
        final Integer edge = mRevealEdge;
        if (drawn != null && edge == null) {
            mPendingReveal = null;
            syncPendingLandingZone();
            return mLayout.drawnRevealDisplacement(drawn, start, end);
        }
        final int generation = mLayout.bindingGeneration();
        final View focused = mRevealPrepared ? null : mViewGroup.getFocusedChild();
        final UpdateTarget focus =
                focused == null ? null : UpdateTarget.forDrawnView(focused, mLayout);
        final int descendant =
                focused == null ? View.NO_ID : mLayout.focusCoordinator().focusedDescendantId();
        int cell = mLayout.getCellPosition(position);
        long offset;
        if (edge == null) {
            offset = mLayout.revealCellStart(position);
        } else if (mLayout.getScrollDirectionManager().reversed()
                && !mLayout.usesSpatialPlacement()) {
            offset = (long) end - edge - mLayout.itemEndInCell(position);
        } else {
            offset = mLayout.cellStartForEdge(position, edge);
        }
        if (edge != null
                && !mLayout.usesSpatialPlacement()
                && (offset < 0 || offset >= size)
                && mLayout.preparePixelIndex()
                && mLayout.hasFastTotalExtent()
                && generation == mLayout.bindingGeneration()) {
            final int count = mLayout.getCellCount();
            final long length = mLayout.getIndexedCellStart(count);
            final long cellStart =
                    length > 0L
                                    && mLayout.measuredIndexIsValid()
                                    && generation == mLayout.bindingGeneration()
                            ? mLayout.getIndexedCellStart(cell)
                            : -1L;
            if (length > 0L
                    && cellStart >= 0L
                    && mLayout.measuredIndexIsValid()
                    && generation == mLayout.bindingGeneration()) {
                final long destination = cellStart + start - offset;
                final long origin =
                        mLayout.isCircular()
                                ? Math.floorMod(destination, length)
                                : Math.max(1L - (end - start), Math.min(length - 1, destination));
                final int found = mLayout.findIndexedCell(origin + 1, count);
                final long foundStart =
                        found >= 0
                                        && mLayout.measuredIndexIsValid()
                                        && generation == mLayout.bindingGeneration()
                                ? mLayout.getIndexedCellStart(found)
                                : -1L;
                if (found >= 0
                        && foundStart >= 0L
                        && mLayout.measuredIndexIsValid()
                        && generation == mLayout.bindingGeneration()) {
                    cell = found;
                    offset = foundStart + start - origin;
                }
            }
        }
        final boolean overlapReveal = mLayout.getViewForPosition(position) != null;
        final int nextOffset = LayoutManager.drawingCoordinate(offset);
        final long targetCellIndex =
                overlapReveal
                        ? mLayout.snapEngine().getCellIndexOf(cell)
                        : LayoutManager.INVALID_POSITION;
        final boolean canDiscardLeading =
                overlapReveal
                        && nextOffset <= 0
                        && targetCellIndex > 0
                        && !mLayout.hasPinnedChildren()
                        && mLayout.getPinnedHeading() == null
                        && (!mLayout.isCircular()
                                || mLayout.getCellCount() > mLayout.mCells.size());
        final long discardBeforeCellIndex =
                canDiscardLeading ? targetCellIndex : LayoutManager.INVALID_POSITION;
        final int adjacentJumpTarget =
                overlapReveal
                        ? LayoutManager.INVALID_POSITION
                        : adjacentJumpTargetPosition(position);
        if (generation != mLayout.bindingGeneration()
                || mPendingReveal != target
                || !mLayout.updateCoordinator()
                        .regroupDrawnRows(
                                null,
                                overlapReveal,
                                true,
                                overlapReveal,
                                discardBeforeCellIndex,
                                adjacentJumpTarget)
                || mPendingReveal != target) {
            mLayout.postRequestLayout();
            return 0;
        }
        mLayout.updateCoordinator().clearAnchorsOnly();
        if (!mRevealPrepared) {
            mRevealPrepared = true;
            mLayout.focusCoordinator().setFocusTarget(focus);
            mLayout.focusCoordinator().setFocusedDescendantIdState(descendant);
        }
        mLayout.setStartCellPosition(cell);
        mLayout.setOffset(nextOffset);
        mLayout.windowDriver().setFirstLayout(false);
        return 0;
    }

    boolean hasPendingJump() {
        return mPendingJumpPosition != LayoutManager.INVALID_POSITION;
    }

    void clearPendingJump() {
        mPendingJumpPosition = LayoutManager.INVALID_POSITION;
        mPendingJumpId = 0L;
        mPendingJumpHasId = false;
        mPendingJumpBindingsCurrent = false;
        mPendingJumpHost = null;
        syncPendingLandingZone();
    }

    boolean isCurrentJump(final long request, final long selection) {
        return request == viewportRequest()
                && isSelectionRequestCurrent(selection)
                && hasPendingJump();
    }

    void schedulePendingJump(
            final int position,
            final boolean bindingsAreCurrent,
            final AdapterViewHandler adapterViewHandler) {
        final long request = viewportRequest();
        final long selection = mSelectionRequest;
        mPendingJumpPosition = position;
        final boolean hasId = mLayout.hasStableIdAt(position);
        if (!isCurrentJump(request, selection)) return;
        mPendingJumpHasId = hasId;
        final long id = hasId ? mLayout.stableIdValueAt(position) : 0L;
        if (!isCurrentJump(request, selection)) return;
        mPendingJumpId = id;
        mPendingJumpBindingsCurrent = bindingsAreCurrent;
        mPendingJumpHost = adapterViewHandler;
        syncPendingLandingZone();
    }

    boolean remapSelectedJump() {
        final long request = viewportRequest();
        final long selection = mSelectionRequest;
        remapSelection(null);
        if (isSelectionRequestCurrent(selection) && mDeferredSelection) remapSelection(null);
        if (!isSelectionRequestCurrent(selection)) return false;
        if (mDeferredSelection) {
            deferSelectedJump(selection);
            return false;
        }
        if (!isCurrentJump(request, selection)) return false;
        mPendingJumpPosition = mLayout.getSelectedPosition();
        mPendingJumpBindingsCurrent = false;
        if (!hasPendingJump()) clearPendingJump();
        return true;
    }

    private void deferSelectedJump(final long selection) {
        final int generation = mLayout.bindingGeneration();
        final int last = mLayout.getAdapterCount() - 1;
        if (generation != mLayout.bindingGeneration() || !isSelectionRequestCurrent(selection)) {
            return;
        }
        final int position = Math.min(mLayout.getSelectedPosition(), last);
        if (position == LayoutManager.INVALID_POSITION) clearMissingSelection();
        else mLayout.mSelectedPositionManager.setSelectedPosition(position);
        if (!isSelectionRequestCurrent(selection)) return;
        mLayout.snapEngine().setAlignmentTarget(position);
        clearPendingJump();
        mLayout.releaseDrawnCells();
        mViewGroup.requestLayout();
    }

    void remapPendingJump(final AdapterUpdate update) {
        if (!hasPendingJump()) return;
        if (mLayout.mAdapterViewManager.isEmpty()) {
            clearPendingJump();
            return;
        }
        final long request = viewportRequest();
        final long selection = mSelectionRequest;
        final int previous = mPendingJumpPosition;
        final int mapped;
        if (update != null) {
            mapped = update.mapPosition(previous);
        } else if (mPendingJumpHasId && mLayout.mAdapterViewManager.hasStableIds()) {
            mapped = mLayout.mAdapterViewManager.findStableIdPrimitive(mPendingJumpId, previous);
        } else {
            mapped =
                    previous < mLayout.getAdapterCount()
                            ? previous
                            : LayoutManager.INVALID_POSITION;
        }
        if (!isCurrentJump(request, selection)) return;
        final int nextPosition =
                mapped == LayoutManager.INVALID_POSITION
                        ? mLayout.clampToAdapter(previous)
                        : mapped;
        schedulePendingJump(nextPosition, false, mPendingJumpHost);
    }

    void applyPendingJump(final AdapterViewHandler adapterViewHandler, final boolean insideLayout) {
        final int requestedPosition = mPendingJumpPosition;
        final boolean bindingsAreCurrent = mPendingJumpBindingsCurrent;
        final AdapterViewHandler jumpHost =
                adapterViewHandler != null ? adapterViewHandler : mPendingJumpHost;
        clearPendingJump();
        final int adapterCount = mLayout.getAdapterCount();
        if (adapterCount == 0) return;
        final int position = getSelectionPosition(requestedPosition, adapterCount);
        mLayout.mAdapterViewManager.setBoundCacheLandingZone(position, position);
        try {
            if (mLayout.usesSpatialPlacement()) {
                if (!mLayout.isPositionDrawn(position)) {
                    mLayout.discardReflowAnchor();
                    mLayout.bringCellIntoLayout(position);
                    mLayout.updateCoordinator()
                            .setUpdateAnchor(
                                    new UpdateTarget(position, mLayout.stableIdAt(position)));
                    mLayout.focusCoordinator().setFocusTarget(null);
                    mLayout.windowDriver().setFirstLayout(false);
                    mLayout.windowDriver().markStopOwedToJump();
                }
                return;
            }
            if (!insideLayout && mLayout.attachmentMeasurer() != null) {
                mLayout.mAdapterViewManager.beginSceneBindings();
                try {
                    jumpToPosition(jumpHost, position, bindingsAreCurrent, false);
                } catch (final AdapterViewManager.StaleSceneBinding changed) {
                    return;
                } finally {
                    mLayout.mAdapterViewManager.endSceneBindings();
                }
            } else {
                jumpToPosition(jumpHost, position, bindingsAreCurrent, insideLayout);
            }
            mLayout.windowDriver().markStopOwedToJump();
        } finally {
            syncPendingLandingZone();
        }
    }

    void jumpToPosition(
            final AdapterViewHandler adapterViewHandler,
            final int position,
            final boolean bindingsAreCurrent,
            final boolean insideLayout) {
        final int size = mLayout.getSizeInsidePadding(mViewGroup);
        final SnapAndReadingLineEngine<Cell> snap = mLayout.snapEngine();
        if (snap.hasExplicitReadingLine() || mLayout.mCells.isEmpty()) {
            snap.setAlignmentTarget(position);
            if (!mLayout.isPositionDrawn(position)) {
                mLayout.bringCellIntoLayout(position);
                mLayout.windowDriver().setFirstLayout(false);
                if (mLayout.savesItemPositionAnchor()) {
                    mLayout.updateCoordinator()
                            .setUpdateAnchor(
                                    new UpdateTarget(position, mLayout.stableIdAt(position)));
                }
            }
            return;
        }
        final Cell outgoingCell = snap.getNearestCellToSnapPosition(size);
        if (outgoingCell == null
                || mLayout.getRepresentativePosition(outgoingCell)
                        == LayoutManager.INVALID_POSITION) {
            return;
        }
        mLayout.updateCoordinator().clearRuntimeAnchor();
        final boolean targetHasDrawnView = mLayout.getViewForPosition(position) != null;
        final boolean sameWindow =
                insideLayout
                        && bindingsAreCurrent
                        && targetHasDrawnView
                        && !mLayout.hasPinnedChildren()
                        && mLayout.getPinnedHeading() == null;
        final int adjacentJumpTarget =
                !sameWindow && bindingsAreCurrent
                        ? adjacentJumpTargetPosition(position)
                        : LayoutManager.INVALID_POSITION;
        mLayout.mAdapterViewManager.beginJump(
                mLayout.mAdapterViewManager.viewportCount(),
                bindingsAreCurrent,
                adjacentJumpTarget);
        final int incomingCellOffset = mLayout.getJumpCellOffset(position, outgoingCell);
        final int outgoingSnapDistance = snap.getSnapDisplacement(size, outgoingCell);
        final int outgoingReachableSnapDistance = snap.getSnapToPixelDistance(size, outgoingCell);
        final int nextOffset =
                incomingCellOffset + (outgoingSnapDistance - outgoingReachableSnapDistance);
        final int nextStartCell = mLayout.getCellPosition(position);
        final long targetCellIndex =
                sameWindow ? snap.getCellIndexOf(nextStartCell) : LayoutManager.INVALID_POSITION;

        mLayout.setOffset(nextOffset);
        mLayout.setStartCellPosition(nextStartCell);
        mLayout.updateCoordinator()
                .setUpdateAnchor(
                        mLayout.savesItemPositionAnchor()
                                ? new UpdateTarget(position, mLayout.stableIdAt(position))
                                : null);
        mLayout.focusCoordinator().setFocusTarget(null);

        if (sameWindow) {
            recycleCellsForSameWindowJump(adapterViewHandler, targetCellIndex, nextOffset);
        } else {
            mLayout.recycleCells(adapterViewHandler);
        }
    }

    int adjacentJumpTargetPosition(final int position) {
        if (mLayout.mCells.isEmpty() || position < 0) return LayoutManager.INVALID_POSITION;
        final int firstDrawn = mLayout.getFirstPositionInDrawnCell(mLayout.mCells.get(0));
        final int lastDrawn =
                mLayout.getLastPositionInDrawnCell(mLayout.mCells.get(mLayout.mCells.size() - 1));
        if (firstDrawn == LayoutManager.INVALID_POSITION
                || lastDrawn == LayoutManager.INVALID_POSITION) {
            return LayoutManager.INVALID_POSITION;
        }
        if (position == lastDrawn + 1
                || (position < firstDrawn
                        && firstDrawn - position <= mLayout.mAdapterViewManager.boundCapacity())) {
            return position;
        }
        return LayoutManager.INVALID_POSITION;
    }

    private void recycleCellsForSameWindowJump(
            final AdapterViewHandler adapterViewHandler,
            final long targetCellIndex,
            final int nextOffset) {
        mLayout.releasePinnedChildren();
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        final int generation = mLayout.bindingGeneration();
        final boolean canDiscardLeading =
                nextOffset <= 0
                        && targetCellIndex >= 0
                        && (!mLayout.isCircular()
                                || mLayout.getCellCount() > mLayout.mCells.size());
        for (int cellIndex = mLayout.mCells.size() - 1; cellIndex >= 0; cellIndex--) {
            if (generation != mLayout.bindingGeneration() || cellIndex >= mLayout.mCells.size()) {
                return;
            }
            final Cell cell = mLayout.mCells.remove(cellIndex);
            final boolean cellKeptForSamePass = !canDiscardLeading || cellIndex >= targetCellIndex;
            for (int viewIndex = mLayout.getCellViewCount(cell) - 1; viewIndex >= 0; viewIndex--) {
                final View view = mLayout.getCellView(cell, viewIndex);
                final boolean sameGeneration = generation == mLayout.bindingGeneration();
                if (sameGeneration && cellKeptForSamePass && views.canKeepBinding(view)) {
                    mLayout.detachOrRemoveViewForLayout(
                            adapterViewHandler, view, RemovalReason.UPDATE_REBUILD);
                    if (generation == mLayout.bindingGeneration()) {
                        views.scrapForUpdate(view, null);
                    } else {
                        mLayout.recycleSupersededView(adapterViewHandler, view, generation);
                    }
                } else if (sameGeneration) {
                    mLayout.detachOrRemoveOutgoingView(
                            adapterViewHandler,
                            view,
                            views.canCacheOutgoing(view),
                            RemovalReason.SCROLL_OFF);
                    if (generation == mLayout.bindingGeneration()) {
                        views.recycleOutgoing(view);
                    } else {
                        mLayout.recycleSupersededView(adapterViewHandler, view, generation);
                    }
                } else {
                    mLayout.recycleSupersededView(adapterViewHandler, view, generation);
                }
            }
            mLayout.retireCell(cell);
        }
        if (generation == mLayout.bindingGeneration()) {
            mLayout.mCells.clear();
            views.clearAllInViewport();
        }
    }

    int getJumpCellOffset(final int position, final Cell outgoingCell) {
        final AttachmentMeasurer rows = mLayout.attachmentMeasurer();
        final boolean grid = rows != null && rows.isMultiViewCellLayout();
        if (grid || mLayout.hasVariableCellMembership()) {
            return getRegroupedJumpOffset(position, outgoingCell, grid);
        }
        final View outgoing = mLayout.getView(outgoingCell);
        if (outgoing == null) return mLayout.getCellStart(outgoingCell);
        final int inset = mLayout.getViewStart(outgoing) - mLayout.getCellStart(outgoingCell);
        return getRedrawOffset(position, outgoing) - inset;
    }

    private int getRegroupedJumpOffset(
            final int position, final Cell outgoing, final boolean grid) {
        final int start = mLayout.getPlacedSceneStart(outgoing);
        final SnapPosition snap = mLayout.getEffectiveSnapPosition();
        if (snap == SnapPosition.start || snap == SnapPosition.onScreen) return start;
        final int cellPosition = mLayout.getCellPosition(position);
        final long index = mLayout.snapEngine().getCellIndexOf(cellPosition);
        final int generation = mLayout.bindingGeneration();
        final int outgoingSize = mLayout.getCellSize(outgoing);
        final int incomingSize;
        if (mLayout.snapEngine().isDrawn(index)) {
            final Cell incoming = mLayout.mCells.get((int) index);
            if (grid) mLayout.measure(incoming, mViewGroup);
            incomingSize = mLayout.getCellSize(incoming);
        } else {
            incomingSize = mLayout.passiveReconciler().measureScene(cellPosition, grid);
        }
        if (grid && generation != mLayout.bindingGeneration()) {
            throw new AdapterViewManager.StaleSceneBinding();
        }
        final int difference = outgoingSize - incomingSize;
        return start + (snap == SnapPosition.center ? difference / 2 : difference);
    }

    private int getRedrawOffset(final int position, final View outgoingView) {
        final SnapAndReadingLineEngine<Cell> snap = mLayout.snapEngine();
        if (!snap.needsIncomingViewForRedrawOffset()) {
            return snap.redrawOffset(null, outgoingView);
        }
        final View drawn = mLayout.getViewForPosition(position);
        if (drawn != null) return snap.redrawOffset(drawn, outgoingView);
        final View probe =
                mLayout.mAdapterViewManager.getView(
                        mViewGroup,
                        position,
                        mLayout.getChildWidthMeasureSpec(position),
                        mLayout.getChildHeightMeasureSpec(position));
        final int offset = snap.redrawOffset(probe, outgoingView);
        mLayout.mAdapterViewManager.keepJumpTarget(probe);
        return offset;
    }
}
