// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Objects;

/**
 * Coordinates adapter structural/content updates, grid reflow anchoring, row regrouping, prepend
 * anchoring, and tail-follow state on behalf of {@link LayoutManager}.
 */
final class LayoutUpdateCoordinator<Cell> {
    private final LayoutManager<Cell> mLayout;
    private final ViewGroup mViewGroup;
    private final Rect mDescendantBounds = new Rect();
    private ItemTransitions mItemTransitions;
    private TailFollow<Cell> mTailFollow;
    private UpdateTarget mUpdateAnchor;
    private RuntimeLayoutAnchor mRuntimeAnchor;
    private PrependAnchorPolicy mPrependAnchorPolicy = PrependAnchorPolicy.DEFAULT;
    private OnPrependAnchorListener mOnPrependAnchorListener;
    private int mLastLayoutStartPadding;

    LayoutUpdateCoordinator(final LayoutManager<Cell> layout, final ViewGroup viewGroup) {
        mLayout = layout;
        mViewGroup = viewGroup;
    }

    UpdateTarget updateAnchor() {
        return mUpdateAnchor;
    }

    void setUpdateAnchor(final UpdateTarget anchor) {
        mUpdateAnchor = anchor;
    }

    void clearRuntimeAnchor() {
        mRuntimeAnchor = null;
    }

    void clearAnchorsOnly() {
        mRuntimeAnchor = null;
        mUpdateAnchor = null;
    }

    void setLastLayoutStartPadding(final int padding) {
        mLastLayoutStartPadding = padding;
    }

    void setItemTransitions(final ItemTransitions transitions) {
        mItemTransitions = transitions;
    }

    void setPrependAnchorPolicy(@NonNull final PrependAnchorPolicy policy) {
        mPrependAnchorPolicy = Objects.requireNonNull(policy, "policy");
    }

    @NonNull
    PrependAnchorPolicy getPrependAnchorPolicy() {
        return mPrependAnchorPolicy;
    }

    void setOnPrependAnchorListener(@Nullable final OnPrependAnchorListener listener) {
        mOnPrependAnchorListener = listener;
    }

    void configureTailFollow(final int distancePx) {
        mTailFollow = distancePx < 0 ? null : new TailFollow<>(mLayout, distancePx);
    }

    TailFollow<Cell> tailFollow() {
        return mTailFollow;
    }

    void resetTailFollow() {
        if (mTailFollow != null) mTailFollow.reset();
    }

    boolean consumeTailFollow() {
        return mTailFollow != null && mTailFollow.consume();
    }

    void clearUpdateTargets() {
        mRuntimeAnchor = null;
        mUpdateAnchor = null;
        mLayout.focusCoordinator().clearUpdateFocus();
    }

    void onFinishWindowLayout(final boolean restoreFocus) {
        if (!restoreFocus) return;
        mRuntimeAnchor = null;
        if (mUpdateAnchor == null) return;
        mUpdateAnchor = null;
        mLayout.focusCoordinator().restoreFocusAfterUpdate();
    }

    void beginGridReflow() {
        if (mLayout.hasPendingJump()) mLayout.applyPendingJump(mLayout.cellHost(), false);
        if (mLayout.mCells.isEmpty()) {
            if (mLayout.cellHost() == null || mLayout.isPassive()) return;
            if (!mLayout.windowDriver().isStopOwedToJump()) {
                retainGridAnchor();
                return;
            }
            if (mUpdateAnchor == null) {
                final int selected = mLayout.getSelectedPosition();
                final int position =
                        selected != LayoutManager.INVALID_POSITION
                                        && mLayout.getCellPosition(selected)
                                                == mLayout.getStartCellPosition()
                                ? selected
                                : mLayout.getFirstDrawnAdapterPosition();
                mUpdateAnchor = new UpdateTarget(position, mLayout.stableIdAt(position));
            }
            cancelGridMotion();
            return;
        }
        if (mLayout.isPassive()) {
            mLayout.releaseDrawnCells();
            return;
        }
        final View focused = mViewGroup.findFocus();
        final View focusedRow = mViewGroup.getFocusedChild();
        rememberGridTargets();
        retainGridAnchor();
        cancelGridMotion();
        if (!regroupDrawnRows(null, true, false, true, LayoutManager.INVALID_POSITION)) {
            mLayout.releaseDrawnCells();
        }
        if (focused != null && focusedRow != null && focusedRow.getParent() == null) {
            focused.requestLayout();
        }
    }

    private void retainGridAnchor() {
        if (mLayout.focusCoordinator().focusTarget() != null) mLayout.discardReflowAnchor();
        else if (mUpdateAnchor != null) {
            mLayout.rememberReflowAnchor(mUpdateAnchor.getPosition(), mLayout.getOffset());
        }
    }

    void rememberGridTargets() {
        final UpdateTarget visibleFocus = visibleGridFocus();
        mLayout.focusCoordinator().captureFocusRestoreState(focusToRestore(visibleFocus));
        final Cell anchor = gridAnchorCell(visibleFocus);
        mUpdateAnchor = gridAnchorOf(anchor, visibleFocus);
        mLayout.setOffset(mLayout.getPlacedSceneStart(anchor));
        if (mLayout.usesViewportTiles()) {
            mRuntimeAnchor =
                    RuntimeLayoutAnchor.capture(
                            mLayout, visibleFocus, mUpdateAnchor, mLastLayoutStartPadding);
        }
    }

    UpdateTarget focusToRestore(final UpdateTarget visibleFocus) {
        if (visibleFocus != null
                || (!mLayout.hasPinnedChildren() && mLayout.getPinnedHeading() == null)) {
            return visibleFocus;
        }
        return UpdateTarget.forDrawnView(mViewGroup.getFocusedChild(), mLayout);
    }

    void cancelGridMotion() {
        final LayoutHostPort host = mLayout.hostPort();
        if (host != null) host.cancelForGridReflow();
        mLayout.windowDriver().markStopOwedToJumpAndClearHeld();
    }

    void endGridReflow(final boolean newPolicy) {
        final RuntimeLayoutAnchor anchor = mRuntimeAnchor;
        if (newPolicy && anchor != null && anchor.mItem.getPosition() >= 0) {
            final UpdateTarget body = anchor.mItem;
            final int position = body.getPosition();
            final int bodyStart = mLayout.policyCellStart(position, anchor.mEdge);
            final UpdateTarget heading = anchor.mHeading;
            final boolean useHeading =
                    heading != null
                            && heading.getPosition() >= 0
                            && !mLayout.headingKeepsEdge(
                                    heading.getPosition(),
                                    anchor.mHeadingEdge,
                                    position,
                                    bodyStart);
            final UpdateTarget chosen = useHeading ? heading : body;
            final int start =
                    useHeading
                            ? mLayout.policyCellStart(heading.getPosition(), anchor.mHeadingEdge)
                            : bodyStart;
            if (mRuntimeAnchor == anchor && body.getPosition() == position) {
                mUpdateAnchor = UpdateTarget.copy(chosen);
                mLayout.setOffset(start);
            }
        }
        if (mUpdateAnchor != null) {
            mLayout.setStartCellPosition(mLayout.getCellPosition(mUpdateAnchor.getPosition()));
        }
        mLayout.reconfigureSceneGeometry();
    }

    Cell gridAnchorCell(final UpdateTarget focus) {
        if (focus != null) {
            final Cell focused = mLayout.getCellContainingView(mViewGroup.getFocusedChild());
            if (focused != null) return focused;
        }
        final int preferred = mLayout.preferredAnchorCellIndex();
        if (preferred >= 0 && preferred < mLayout.mCells.size()) {
            return mLayout.mCells.get(preferred);
        }
        for (int i = 0; i < mLayout.mCells.size(); i++) {
            final Cell cell = mLayout.mCells.get(i);
            if (firstVisibleGridMember(cell) != null) return cell;
        }
        return mLayout.mCells.get(0);
    }

    UpdateTarget gridAnchorOf(final Cell cell, final UpdateTarget focus) {
        if (focus != null) return UpdateTarget.copy(focus);
        final View first = firstVisibleGridMember(cell);
        return first == null ? anchorOf(cell) : UpdateTarget.forDrawnView(first, mLayout);
    }

    View firstVisibleGridMember(final Cell cell) {
        final int count = mLayout.getCellViewCount(cell);
        for (int index = 0; index < count; index++) {
            final View row = mLayout.getCellView(cell, index);
            if (row != mLayout.getPinnedHeading()
                    && row.getVisibility() == View.VISIBLE
                    && gridRectIntersectsViewport(
                            row.getLeft(), row.getTop(), row.getRight(), row.getBottom())) {
                return row;
            }
        }
        return null;
    }

    UpdateTarget visibleGridFocus() {
        final View row = mViewGroup.getFocusedChild();
        if (row == null || row == mLayout.getPinnedHeading()) return null;
        return visibleGridDescendant(row, row.findFocus())
                ? UpdateTarget.forDrawnView(row, mLayout)
                : null;
    }

    boolean visibleGridDescendant(final View row, final View descendant) {
        if (descendant == null || descendant.getVisibility() != View.VISIBLE) return false;
        final Rect bounds = mDescendantBounds;
        descendant.getDrawingRect(bounds);
        mViewGroup.offsetDescendantRectToMyCoords(descendant, bounds);
        return bounds.intersect(row.getLeft(), row.getTop(), row.getRight(), row.getBottom())
                && gridRectIntersectsViewport(bounds.left, bounds.top, bounds.right, bounds.bottom);
    }

    boolean gridRectIntersectsViewport(
            final int left, final int top, final int right, final int bottom) {
        final boolean padded = mViewGroup.getClipToPadding();
        return right > left
                && bottom > top
                && right > (padded ? mViewGroup.getPaddingLeft() : 0)
                && bottom > (padded ? mViewGroup.getPaddingTop() : 0)
                && left < mViewGroup.getWidth() - (padded ? mViewGroup.getPaddingRight() : 0)
                && top < mViewGroup.getHeight() - (padded ? mViewGroup.getPaddingBottom() : 0);
    }

    void rememberUpdateTargets(final boolean fullRefresh) {
        final LayoutRequestCoordinator<Cell> req = mLayout.requestCoordinator();
        if (req.bindingReveal() != null && req.bindingReveal() == req.pendingReveal()) return;
        if (mLayout.mCells.isEmpty()) return;
        if (mLayout.hasVariableCellMembership()) {
            rememberGridTargets();
            return;
        }
        final Cell first = mLayout.mCells.get(0);
        final Cell anchor = fullRefresh ? stableRefreshAnchor(first) : first;
        mUpdateAnchor = anchorOf(anchor);
        mLayout.setOffset(mLayout.getCellStart(anchor));
        mLayout.focusCoordinator()
                .captureFocusRestoreState(
                        UpdateTarget.forDrawnView(mViewGroup.getFocusedChild(), mLayout));
    }

    private Cell stableRefreshAnchor(final Cell first) {
        final int size = mLayout.getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup);
        final Cell reader = mLayout.windowDriver().finiteReadingRow(size);
        if (reader == null || reader == first) return first;
        final Long id = mLayout.getAnchorId(reader);
        if (id == null) return first;
        final int previous = mLayout.getFirstPositionInDrawnCell(first);
        final int current =
                mLayout.mAdapterViewManager.findStableId(mLayout.getAnchorId(first), previous);
        if (current == LayoutManager.INVALID_POSITION) return first;
        final int distance = mLayout.getFirstPositionInDrawnCell(reader) - previous;
        return id.equals(mLayout.stableIdAt(current + distance)) ? reader : first;
    }

    UpdateTarget anchorOf(final Cell first) {
        return new UpdateTarget(
                mLayout.getFirstPositionInDrawnCell(first), mLayout.getAnchorId(first));
    }

    void remapUpdateTargets(final AdapterUpdate update) {
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        if (mRuntimeAnchor != null) {
            mRuntimeAnchor.mItem.apply(update, views, true);
            if (mRuntimeAnchor.mHeading != null) {
                mRuntimeAnchor.mHeading.apply(update, views, false);
            }
        }
        if (views.isEmpty()) {
            clearUpdateTargets();
            mLayout.windowDriver().resetWindowOrigin();
            return;
        }
        final UpdateTarget anchor = mUpdateAnchor;
        if (anchor != null) {
            anchor.apply(update, views, true);
            if (mUpdateAnchor != anchor) return;
            mLayout.setStartCellPosition(mLayout.getCellPosition(anchor.getPosition()));
        }
        mLayout.focusCoordinator()
                .remapFocusTarget(update, mLayout.requestCoordinator().deferredReveal() != null);
    }

    void onItemsUpdated(final AdapterUpdate update) {
        final int reset = mLayout.sharedObserver().resetGeneration();
        final int swap = mLayout.mAdapterViewManager.adapterSwapGeneration();
        mLayout.mWindowRetainedPendingHostSync = false;
        final LayoutRequestCoordinator<Cell> req = mLayout.requestCoordinator();
        req.remapReveal(update);
        if (mTailFollow != null && update.changesStructure()) {
            mTailFollow.onChanged(update, mLayout.isAFingerDown());
        }
        final int prependedCount = update.prependedCount();
        final boolean regroup =
                prependedCount > 0
                        ? mLayout.onItemsPrependedGeometry(prependedCount)
                        : mLayout.invalidateItemGeometry(
                                update.changedStart(),
                                update.changedEnd(),
                                update.changesStructure());
        if (!mLayout.mAdapterViewManager.isAdapterSwapCurrent(swap)
                || reset != mLayout.sharedObserver().resetGeneration()) {
            return;
        }
        if (mLayout.isPassive()) {
            mLayout.clearScene();
            mLayout.mAdapterViewManager.updateBoundViews(update);
            mLayout.notifySceneHost();
            return;
        }
        if (regroup) cancelGridMotion();
        if (update.changesStructure()) mLayout.focusCoordinator().remapShelfFocus(update);
        if (mItemTransitions != null) mItemTransitions.beforeUpdate(update);
        final int generation = mLayout.mAdapterViewManager.updateBoundViews(update);
        if (generation != mLayout.mAdapterViewManager.bindingGeneration()) return;
        if (req.hasPendingJump()) {
            final long request = req.viewportRequest();
            final long selection = req.selectionRequest();
            if (selection == req.resolvingSelectionRequest()) return;
            req.remapPendingJump(update);
            if (generation != mLayout.bindingGeneration()) return;
            if (req.hasPendingJump()) {
                if (req.isCurrentJump(request, selection)) req.remapSelection(update);
                req.applyPendingJump(mLayout.cellHost(), false);
                mViewGroup.requestLayout();
                mLayout.notifySceneHost();
                return;
            }
            if (!req.isSelectionRequestCurrent(selection)) req.setDeferredSelection(true);
        }
        if (regroup) {
            rebuildAfterUpdate(update, true);
        } else if (update.changesStructure()) {
            updateStructure(update);
        } else {
            bindChangedViews(update);
        }
        if (mItemTransitions != null && !mViewGroup.isLayoutRequested()) {
            mItemTransitions.finishWhenLaidOut();
        }
        mLayout.notifySceneHost();
    }

    void onDataSetChanged() {
        final LayoutRequestCoordinator<Cell> req = mLayout.requestCoordinator();
        mLayout.clearPressedView();
        req.remapReveal(null);
        if (mTailFollow != null) mTailFollow.onChanged(null, mLayout.isAFingerDown());
        mLayout.focusCoordinator().remapShelfFocus(null);
        mLayout.invalidatePixelIndex();
        if (mLayout.isPassive()) mLayout.clearScene();
        mLayout.mAdapterViewManager.invalidateBoundViews();
        mLayout.notifySceneHost();
        if (mLayout.isPassive()) return;
        req.syncPendingLandingZone();
        if (req.isBindingSelection()
                && mLayout.snapEngine().alignmentTarget() != LayoutManager.INVALID_POSITION) {
            if (req.hasPendingJump()) {
                mLayout.snapEngine().setAlignmentTarget(req.pendingJumpPosition());
                req.clearPendingJump();
            }
            req.setDeferredSelection(true);
            mLayout.releaseDrawnCells();
            return;
        }
        if (req.hasPendingJump()) {
            if (req.resolvingSelectionRequest() == req.selectionRequest()) return;
            final boolean followsSelection =
                    req.pendingJumpHasId()
                            && !req.selectionIdChanged(true, req.pendingJumpId())
                            && !mLayout.mAdapterViewManager.isEmpty();
            if (followsSelection) {
                if (!req.remapSelectedJump()) return;
            } else {
                req.remapPendingJump(null);
            }
            if (req.hasPendingJump()) {
                if (mLayout.hasVariableCellMembership()) cancelGridMotion();
                if (!followsSelection) req.remapSelection(null);
                req.applyPendingJump(mLayout.cellHost(), false);
                mViewGroup.requestLayout();
                return;
            }
        }
        if (mLayout.hasVariableCellMembership()) cancelGridMotion();
        if (mLayout.mAdapterViewManager.hasStableIds() || mLayout.hasVariableCellMembership()) {
            rebuildAfterUpdate(null, false);
            return;
        }
        onPositionsChanged();
    }

    private void onPositionsChanged() {
        if (mLayout.mAdapterViewManager.isEmpty()) {
            mLayout.setStartCellPosition(0);
            mLayout.setOffset(0);
            mLayout.mSelectedPositionManager.setSelectNothing();
            mLayout.releaseDrawnCells();
            mLayout.windowDriver().markStopOwedToJump();
            return;
        }
        final int lastItemIndex = mLayout.mAdapterViewManager.getAdapterCount() - 1;
        if (mLayout.getSelectedPosition() > lastItemIndex) mLayout.selectPosition(lastItemIndex);
        final Cell nearestCell =
                mLayout.snapEngine()
                        .getNearestCellToSnapPosition(mLayout.getSizeInsidePadding(mViewGroup));
        final int positionOfNearestView =
                nearestCell == null
                        ? LayoutManager.INVALID_POSITION
                        : mLayout.getRepresentativePosition(nearestCell);
        if (positionOfNearestView == LayoutManager.INVALID_POSITION) return;
        final int incomingPosition = Math.min(positionOfNearestView, lastItemIndex);
        if (incomingPosition != LayoutManager.INVALID_POSITION) {
            mLayout.requestCoordinator()
                    .jumpToPosition(mLayout.cellHost(), incomingPosition, false, false);
            mLayout.windowDriver().markStopOwedToJump();
        }
    }

    private void updateStructure(final AdapterUpdate update) {
        if (mPrependAnchorPolicy == PrependAnchorPolicy.PIN_TOP_IF_AT_TOP
                && isTopPrependUpdate(update)
                && isAnchorAtVeryTop()) {
            rebuildAfterUpdate(update, mLayout.hasContiguousWindow() && !mLayout.isCircular());
            return;
        }
        final int generation = mLayout.mAdapterViewManager.bindingGeneration();
        final int startCell = retainedStartCell(update);
        if (generation != mLayout.mAdapterViewManager.bindingGeneration()) return;
        if (startCell == LayoutManager.INVALID_POSITION) {
            rebuildAfterUpdate(update, mLayout.hasContiguousWindow() && !mLayout.isCircular());
        } else {
            final int oldFirst =
                    mLayout.mCells.isEmpty()
                            ? LayoutManager.INVALID_POSITION
                            : mLayout.getFirstPositionInDrawnCell(mLayout.mCells.get(0));
            final int nextFirst =
                    oldFirst == LayoutManager.INVALID_POSITION
                            ? LayoutManager.INVALID_POSITION
                            : update.mapPosition(oldFirst);
            retainDrawnWindow(update, startCell);
            if (mPrependAnchorPolicy != PrependAnchorPolicy.DEFAULT
                    && isTopPrependUpdate(update)
                    && oldFirst != LayoutManager.INVALID_POSITION
                    && nextFirst > oldFirst) {
                notifyItemsPrepended(nextFirst - oldFirst, 0);
            }
        }
    }

    private int retainedStartCell(final AdapterUpdate update) {
        if (mLayout.mCells.isEmpty()
                || mLayout.hasPinnedChildren()
                || mLayout.isCircular()
                || mLayout.usesSpatialPlacement()) {
            return LayoutManager.INVALID_POSITION;
        }
        final Cell first = mLayout.mCells.get(0);
        if (mLayout.getCellStart(first) > mLayout.getStartSizePadding()) {
            return LayoutManager.INVALID_POSITION;
        }
        final Cell last = mLayout.mCells.get(mLayout.mCells.size() - 1);
        final int viewportEnd =
                mLayout.getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup)
                        - mLayout.getEndSizePadding();
        if (mLayout.getCellEnd(last) < viewportEnd) return LayoutManager.INVALID_POSITION;
        final int oldFirst = mLayout.getFirstPositionInDrawnCell(first);
        final int nextFirst = update.mapPosition(oldFirst);
        if (nextFirst == LayoutManager.INVALID_POSITION) return LayoutManager.INVALID_POSITION;
        final int start = mLayout.getCellPosition(nextFirst);
        if (start != mLayout.getStartCellPosition() && !mLayout.canShiftDrawnCells()) {
            return LayoutManager.INVALID_POSITION;
        }
        for (int index = 0; index < mLayout.mCells.size(); index++) {
            if (!cellRetainsItsRows(mLayout.mCells.get(index), start + index, update)) {
                return LayoutManager.INVALID_POSITION;
            }
        }
        return start;
    }

    private boolean cellRetainsItsRows(
            final Cell cell, final int cellPosition, final AdapterUpdate update) {
        final int start = mLayout.getFirstAdapterPositionInCell(cellPosition);
        final int end =
                Math.min(
                        mLayout.getLastAdapterPositionInCell(cellPosition),
                        mLayout.getAdapterCount() - 1);
        final int count = mLayout.getCellViewCount(cell);
        if (end - start + 1 != count) return false;
        for (int index = 0; index < count; index++) {
            final View view = mLayout.getCellView(cell, index);
            final int position = start + index;
            if (update.mapPosition(mLayout.getPosition(view)) != position) return false;
            if (update.payloadAt(position) != AdapterUpdate.UNCHANGED) return false;
            if (!mLayout.mAdapterViewManager.hasCompatibleType(view, position)) return false;
        }
        return true;
    }

    private void retainDrawnWindow(final AdapterUpdate update, final int startCell) {
        mLayout.setStartCellPosition(startCell);
        mLayout.mAdapterViewManager.remapViewportPositions(update);
        mLayout.requestCoordinator().remapDrawnSelection(update);
        mLayout.requestCoordinator().remapSelection(update);
        mLayout.mSelectedPositionManager.onViewsDrawn(mLayout);
        final int viewportEnd =
                mLayout.getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup);
        mLayout.prefetchCoordinator().syncBoundCacheViewport(0, viewportEnd);
        mLayout.mWindowRetainedPendingHostSync = true;
    }

    private void bindChangedViews(final AdapterUpdate update) {
        if (mLayout.hasContiguousWindow()) {
            bindChangedWindow(update);
            return;
        }
        final int count = mLayout.mAdapterViewManager.viewportCount();
        for (int index = 0; index < count; index++) {
            if (!rebindChangedView(
                    update,
                    mLayout.mAdapterViewManager.viewportViewAt(index),
                    mLayout.mAdapterViewManager.viewportPositionAt(index))) {
                return;
            }
        }
    }

    private void bindChangedWindow(final AdapterUpdate update) {
        if (mLayout.mCells.isEmpty()) return;
        final int first = mLayout.getFirstPositionInDrawnCell(mLayout.mCells.get(0));
        final int last =
                mLayout.getLastPositionInDrawnCell(mLayout.mCells.get(mLayout.mCells.size() - 1));
        if (first <= last) {
            bindChangedRange(update, first, last + 1);
            return;
        }
        if (bindChangedRange(update, first, mLayout.getAdapterCount())) {
            bindChangedRange(update, 0, last + 1);
        }
    }

    private boolean bindChangedRange(final AdapterUpdate update, final int first, final int end) {
        final int start = Math.max(first, update.changedStart());
        final int limit = Math.min(end, update.changedEnd());
        for (int position = start; position < limit; position++) {
            final int cellPosition = mLayout.getCellPosition(position);
            final Cell cell =
                    mLayout.mCells.get((int) mLayout.snapEngine().getCellIndexOf(cellPosition));
            final int tile = position - mLayout.getFirstAdapterPositionInCell(cellPosition);
            if (!rebindChangedView(update, mLayout.getCellView(cell, tile), position)) return false;
        }
        return true;
    }

    private boolean rebindChangedView(
            final AdapterUpdate update, final View view, final int position) {
        final Object payload = update.payloadAt(position);
        if (payload == AdapterUpdate.UNCHANGED) return true;
        final int generation = mLayout.mAdapterViewManager.bindingGeneration();
        final boolean rebound =
                mLayout.mAdapterViewManager.rebind(mViewGroup, view, position, payload);
        if (generation != mLayout.mAdapterViewManager.bindingGeneration()) return false;
        if (!rebound) {
            rebuildAfterUpdate(update, false);
            return false;
        }
        view.invalidate();
        return true;
    }

    private void rebuildAfterUpdate(final AdapterUpdate update, final boolean transferBindings) {
        final boolean trackPrepend =
                mPrependAnchorPolicy != PrependAnchorPolicy.DEFAULT
                        && (update == null || isTopPrependUpdate(update));
        final boolean wasAtVeryTop = trackPrepend && isAnchorAtVeryTop();
        final int previousLeadingEdge = trackPrepend ? currentLeadingAnchorEdge() : 0;
        // For notifyDataSetChanged() (update == null), capture a second drawn anchor's pre-update
        // position and stable ID so re-sorts or filters that move a single item forward do not
        // spuriously fire OnPrependAnchorListener.
        int witnessOldPos = LayoutManager.INVALID_POSITION;
        Long witnessOldId = null;
        if (trackPrepend && update == null && mLayout.mCells.size() >= 2) {
            final Cell second = mLayout.mCells.get(1);
            witnessOldPos = mLayout.getFirstPositionInDrawnCell(second);
            witnessOldId = mLayout.getAnchorId(second);
        }
        rememberUpdateTargets(update == null);
        final int previousAnchorPos =
                trackPrepend && mUpdateAnchor != null
                        ? mUpdateAnchor.getPosition()
                        : LayoutManager.INVALID_POSITION;
        final Long previousAnchorId =
                trackPrepend && mUpdateAnchor != null ? mUpdateAnchor.getId() : null;
        if (witnessOldPos == previousAnchorPos && mLayout.mCells.size() >= 2) {
            final Cell first = mLayout.mCells.get(0);
            final int firstPos = mLayout.getFirstPositionInDrawnCell(first);
            if (firstPos != previousAnchorPos) {
                witnessOldPos = firstPos;
                witnessOldId = mLayout.getAnchorId(first);
            } else {
                witnessOldPos = LayoutManager.INVALID_POSITION;
                witnessOldId = null;
            }
        }
        if (transferBindings || (mRuntimeAnchor != null && mRuntimeAnchor.mAccessibleRow != null)) {
            if (!regroupDrawnRows(
                    update, transferBindings, false, false, LayoutManager.INVALID_POSITION)) {
                return;
            }
        } else {
            mLayout.releaseDrawnCells();
        }
        mLayout.requestCoordinator().remapSelection(update);
        remapUpdateTargets(update);
        mLayout.windowDriver().markStopOwedToJump();
        mViewGroup.requestLayout();

        if (trackPrepend
                && previousAnchorPos != LayoutManager.INVALID_POSITION
                && mUpdateAnchor != null) {
            final int nextAnchorPos = mUpdateAnchor.getPosition();
            final boolean identitySurvived =
                    update != null
                            ? (update.mapPosition(previousAnchorPos) == nextAnchorPos)
                            : (previousAnchorId != null
                                    && previousAnchorId.equals(mUpdateAnchor.getId()));
            if (identitySurvived && nextAnchorPos > previousAnchorPos) {
                final int delta = nextAnchorPos - previousAnchorPos;
                if (update == null && witnessOldId != null) {
                    final int expectedWitnessPos = witnessOldPos + delta;
                    if (expectedWitnessPos < 0
                            || expectedWitnessPos >= mLayout.getAdapterCount()
                            || !witnessOldId.equals(mLayout.stableIdAt(expectedWitnessPos))) {
                        return;
                    }
                }
                if (mPrependAnchorPolicy == PrependAnchorPolicy.PIN_TOP_IF_AT_TOP && wasAtVeryTop) {
                    pinViewportToTopAfterPrepend(previousLeadingEdge);
                } else {
                    notifyItemsPrepended(delta, 0);
                }
            }
        }
    }

    private static boolean isTopPrependUpdate(final AdapterUpdate update) {
        return update.prependedCount() > 0;
    }

    private boolean isAnchorAtVeryTop() {
        final int startPadding = mLayout.getStartSizePadding();
        if (!mLayout.mCells.isEmpty()) {
            final Cell first = mLayout.mCells.get(0);
            final int firstPos = mLayout.getFirstPositionInDrawnCell(first);
            final int firstEdge =
                    mLayout.usesSpatialPlacement()
                            ? mLayout.getPlacedSceneStart(first)
                            : mLayout.getCellStart(first);
            return firstPos == 0 && firstEdge >= startPadding;
        }
        return mUpdateAnchor != null
                && mUpdateAnchor.getPosition() == 0
                && mLayout.getOffset() >= startPadding;
    }

    private int currentLeadingAnchorEdge() {
        if (!mLayout.mCells.isEmpty()) {
            final Cell first = mLayout.mCells.get(0);
            return mLayout.usesSpatialPlacement()
                    ? mLayout.getPlacedSceneStart(first)
                    : mLayout.getCellStart(first);
        }
        return mLayout.getOffset();
    }

    private void pinViewportToTopAfterPrepend(final int previousLeadingEdge) {
        final int startPadding = mLayout.getStartSizePadding();
        mLayout.setStartCellPosition(0);
        mLayout.setOffset(
                mLayout.usesSpatialPlacement()
                        ? startPadding
                        : Math.max(startPadding, previousLeadingEdge));
        mUpdateAnchor = new UpdateTarget(0, mLayout.stableIdAt(0));
        mRuntimeAnchor = null;
        mLayout.discardReflowAnchor();
    }

    private void notifyItemsPrepended(final int prependedCount, final int firstNewItemPosition) {
        final OnPrependAnchorListener listener = mOnPrependAnchorListener;
        if (listener != null && prependedCount > 0) {
            listener.onItemsPrepended(prependedCount, firstNewItemPosition);
        }
    }

    boolean regroupDrawnRows(
            final AdapterUpdate update,
            final boolean transferBindings,
            final boolean retainJumpCache,
            final boolean temporaryDetach,
            final long discardBeforeCellIndex) {
        return regroupDrawnRows(
                update,
                transferBindings,
                retainJumpCache,
                temporaryDetach,
                discardBeforeCellIndex,
                LayoutManager.INVALID_POSITION);
    }

    boolean regroupDrawnRows(
            final AdapterUpdate update,
            final boolean transferBindings,
            final boolean retainJumpCache,
            final boolean temporaryDetach,
            final long discardBeforeCellIndex,
            final int adjacentJumpTarget) {
        final AdapterViewHandler host = mLayout.cellHost();
        if (host == null) return true;
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        final int generation = views.bindingGeneration();
        if (retainJumpCache) {
            views.beginJump(views.viewportCount(), true, adjacentJumpTarget);
        } else {
            views.finishJump();
        }
        if (!mLayout.hasActiveHost(generation)) return false;
        final View serviceRow = mRuntimeAnchor == null ? null : mRuntimeAnchor.mAccessibleRow;
        final int retainedPosition =
                views.reflowPosition(mViewGroup, serviceRow, update, !transferBindings);
        if (!mLayout.hasActiveHost(generation)) return false;
        final View retained =
                retainedPosition == LayoutManager.INVALID_POSITION ? null : serviceRow;
        if (retained != null || mLayout.hasPinnedChildren() || mLayout.getPinnedHeading() != null) {
            View pinned;
            while ((pinned = mLayout.takePinnedChildForUpdate()) != null) {
                if (pinned != retained
                        && (!scrapRowForUpdate(
                                        host, pinned, update, generation, transferBindings, false)
                                || !mLayout.hasActiveHost(generation))) {
                    mLayout.recycleSupersededView(host, pinned, generation);
                    return false;
                }
            }
        }
        mLayout.regroupPinnedChildren(retained);
        if (!mLayout.hasActiveHost(generation)) return false;
        for (int cellIndex = mLayout.mCells.size() - 1; cellIndex >= 0; cellIndex--) {
            if (cellIndex >= mLayout.mCells.size()) return false;
            final Cell cell = mLayout.mCells.remove(cellIndex);
            final boolean discardLeadingCell =
                    discardBeforeCellIndex > 0 && cellIndex < discardBeforeCellIndex;
            final boolean transferCellBindings = transferBindings && !discardLeadingCell;
            final boolean detachCellTemporarily = temporaryDetach && !discardLeadingCell;
            boolean superseded = false;
            for (int index = mLayout.getCellViewCount(cell) - 1; index >= 0; index--) {
                final View view = mLayout.getCellView(cell, index);
                if (view == retained) continue;
                if (superseded) {
                    mLayout.recycleSupersededView(host, view, generation);
                    continue;
                }
                if (!scrapRowForUpdate(
                                host,
                                view,
                                update,
                                generation,
                                transferCellBindings,
                                detachCellTemporarily)
                        || !mLayout.hasActiveHost(generation)) {
                    mLayout.recycleSupersededView(host, view, generation);
                    superseded = true;
                }
            }
            mLayout.retireCell(cell);
            if (superseded) return false;
        }
        if (!mLayout.hasActiveHost(generation)) return false;
        mLayout.mCells.clear();
        views.clearAllInViewport();
        if (retained == null) mLayout.setCellHost(null);
        else views.markInViewport(retained, retainedPosition);
        return true;
    }

    private boolean scrapRowForUpdate(
            final AdapterViewHandler host,
            final View view,
            final AdapterUpdate update,
            final int generation,
            final boolean transferBindings,
            final boolean temporaryDetach) {
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        mLayout.clearPressedView(view);
        final boolean rebound = transferBindings && rebindBeforeRegrouping(view, update);
        if (generation != views.bindingGeneration()) return false;
        final boolean canDetachTemporarily =
                temporaryDetach && transferBindings && views.canKeepBinding(view);
        if (canDetachTemporarily) {
            mLayout.detachOrRemoveViewForLayout(host, view, RemovalReason.UPDATE_REBUILD);
        } else {
            host.removeViewInAdapterView(view);
        }
        if (generation != views.bindingGeneration()) return false;
        if (transferBindings) views.scrapForUpdate(view, rebound ? null : update);
        else views.recycleOutgoing(view);
        return generation == views.bindingGeneration();
    }

    private boolean rebindBeforeRegrouping(final View view, final AdapterUpdate update) {
        if (update == null || update.changesStructure()) return false;
        final int position = mLayout.getPosition(view);
        final Object payload = update.payloadAt(position);
        return payload != AdapterUpdate.UNCHANGED
                && mLayout.mAdapterViewManager.rebind(mViewGroup, view, position, payload);
    }
}
