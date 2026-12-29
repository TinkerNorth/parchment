// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Parcelable;
import android.view.View;
import android.view.ViewGroup;

/**
 * Owns instance-state saving/restoration and shelf viewport state snapshots on behalf of {@link
 * LayoutManager}.
 */
final class LayoutStateRestorer<Cell> {
    private final LayoutManager<Cell> mLayout;
    private final ViewGroup mViewGroup;
    private StableLayoutManagerState mPendingRestore;

    LayoutStateRestorer(final LayoutManager<Cell> layout, final ViewGroup viewGroup) {
        mLayout = layout;
        mViewGroup = viewGroup;
    }

    boolean hasPendingRestore() {
        return mPendingRestore != null;
    }

    void clearPendingRestore() {
        mPendingRestore = null;
    }

    void setPendingRestore(final StableLayoutManagerState state) {
        mPendingRestore = state;
    }

    Parcelable onSaveInstanceState(final Parcelable parcelable) {
        if (mLayout.isPassive()) return new LayoutManagerState<>(parcelable, 0, 0);
        if (mPendingRestore != null) return mPendingRestore.withSuperState(parcelable);
        if (mLayout.hasPendingJump()) mLayout.applyPendingJump(mLayout.cellHost(), false);
        if (!mLayout.mAdapterViewManager.hasStableIds()
                && !mLayout.savesItemPositionAnchor()
                && !mLayout.hasUndrawnSelection()) {
            return new LayoutManagerState<>(parcelable, mLayout.getOffset(), savedStartCell());
        }
        return savedItemState(parcelable, false);
    }

    private int savedStartCell() {
        return mLayout.windowDriver().isFirstLayout() && mLayout.windowDriver().isStackFromEnd()
                ? LayoutManager.INVALID_POSITION
                : mLayout.getStartCellPosition();
    }

    StableLayoutManagerState captureShelfState() {
        final Parcelable empty = View.BaseSavedState.EMPTY_STATE;
        if (mPendingRestore != null) return mPendingRestore.withSuperState(empty);
        if (mLayout.hasPendingJump()) mLayout.applyPendingJump(mLayout.cellHost(), false);
        return savedItemState(empty, true);
    }

    StableLayoutManagerState captureViewportState() {
        final Parcelable empty = View.BaseSavedState.EMPTY_STATE;
        if (mPendingRestore != null) return mPendingRestore.withSuperState(empty);
        if (mLayout.hasPendingJump()) mLayout.applyPendingJump(mLayout.cellHost(), false);
        return savedItemState(empty, mLayout.focusCoordinator().isBoundShelf());
    }

    private StableLayoutManagerState savedItemState(
            final Parcelable parcelable, final boolean shelf) {
        final boolean drawn = !mLayout.mCells.isEmpty();
        final Cell first = drawn ? mLayout.mCells.get(0) : null;
        final boolean adaptiveAnchor = drawn && mLayout.savesItemPositionAnchor();
        final LayoutUpdateCoordinator<Cell> updates = mLayout.updateCoordinator();
        final FocusRestoreCoordinator<Cell> focusCoord = mLayout.focusCoordinator();
        final UpdateTarget visibleFocus = adaptiveAnchor ? updates.visibleGridFocus() : null;
        final UpdateTarget focus;
        if (shelf) {
            focus = focusCoord.shelfFocus();
        } else if (adaptiveAnchor) {
            focus = updates.focusToRestore(visibleFocus);
        } else {
            focus =
                    drawn
                            ? UpdateTarget.forDrawnView(mViewGroup.getFocusedChild(), mLayout)
                            : focusCoord.focusTarget();
        }
        final Cell anchorCell = adaptiveAnchor ? updates.gridAnchorCell(visibleFocus) : first;
        final UpdateTarget anchor =
                adaptiveAnchor
                        ? updates.gridAnchorOf(anchorCell, visibleFocus)
                        : drawn ? updates.anchorOf(anchorCell) : updates.updateAnchor();
        final int offset =
                adaptiveAnchor
                        ? mLayout.getPlacedSceneStart(anchorCell)
                        : drawn ? mLayout.getCellStart(anchorCell) : mLayout.getOffset();
        final UpdateTarget selection =
                new UpdateTarget(
                        mLayout.getSelectedPosition(),
                        mLayout.requestCoordinator().selectedIdBoxed());
        final int descendantId =
                shelf
                        ? focusCoord.shelfDescendantId()
                        : drawn
                                ? focusCoord.focusedDescendantId()
                                : focusCoord.focusedDescendantIdState();
        if (mLayout.hasUndrawnSelection()) {
            return StableLayoutManagerState.beforeLayout(
                    parcelable,
                    savedSnapOffset(),
                    mLayout.getStartCellPosition(),
                    selection,
                    focus,
                    descendantId);
        }
        return new StableLayoutManagerState(
                parcelable, offset, savedStartCell(), anchor, selection, focus, descendantId);
    }

    void restoreShelfState(final StableLayoutManagerState state, final boolean restoreFocus) {
        mLayout.discardReflowAnchor();
        mLayout.clearPendingJump();
        mLayout.focusCoordinator().clearShelfFocus();
        mLayout.focusCoordinator().setRestoreShelfFocus(restoreFocus);
        mLayout.windowDriver().resetTransientMotionState();
        mLayout.requestCoordinator().resetDrawnSelection();
        mLayout.selectPosition(LayoutManager.INVALID_POSITION);
        if (state == null) {
            mLayout.releaseDrawnCells();
            mLayout.updateCoordinator().clearUpdateTargets();
            mPendingRestore = null;
            mLayout.windowDriver().resetWindowOrigin();
        } else {
            onRestoreInstanceState(state);
        }
        mLayout.requestHostLayout();
    }

    void retireShelfState() {
        mPendingRestore = null;
        mLayout.focusCoordinator().setFocusTarget(null);
        mLayout.focusCoordinator().clearShelfFocus();
    }

    void onRestoreInstanceState(final Parcelable parcelable) {
        if (mLayout.isPassive() || !(parcelable instanceof LayoutManagerState)) return;
        mLayout.discardReflowAnchor();
        mLayout.clearPendingJump();
        mLayout.snapEngine().clearAlignmentTarget();
        mLayout.requestCoordinator().clearDeferredSelection();
        final LayoutManagerState<?> state = (LayoutManagerState<?>) parcelable;
        final boolean replacingDrawnRows = !mLayout.mCells.isEmpty();
        mLayout.releaseDrawnCells();
        mLayout.updateCoordinator().clearUpdateTargets();
        restoreViewportStart(state);
        mPendingRestore =
                state instanceof StableLayoutManagerState ? (StableLayoutManagerState) state : null;
        if (replacingDrawnRows) mLayout.requestHostLayout();
    }

    private int savedSnapOffset() {
        final int size = mLayout.getSizeInsidePadding(mViewGroup);
        final int start = mLayout.getStartSizePadding();
        if (size <= 0 || mLayout.mLayoutCellCount <= 0) return start;
        final int extent = Math.round(mLayout.mLayoutSize / mLayout.mLayoutCellCount);
        if (extent <= 0 || extent > size) return start;
        final int snap = mLayout.snapEngine().absoluteSnapPosition(size, extent, Move.none);
        return snap < start || snap >= size + start ? start : snap;
    }

    private void restoreViewportStart(final LayoutManagerState<?> state) {
        mLayout.setOffset(state.getOffset());
        final int start = state.getStartCellPosition();
        final boolean firstLayout = start == LayoutManager.INVALID_POSITION;
        mLayout.windowDriver().setFirstLayout(firstLayout);
        mLayout.setStartCellPosition(firstLayout || start < 0 ? 0 : start);
    }

    void restoreWhenDataArrives() {
        final StableLayoutManagerState state = mPendingRestore;
        if (state == null) return;
        final int swap = mLayout.mAdapterViewManager.adapterSwapGeneration();
        final boolean empty = mLayout.mAdapterViewManager.isEmpty();
        if (!keepRestoreForCurrentAdapter(state, swap) || empty) return;
        if (state.alignsSelection()) restoreSelection(state);
        else restoreDrawnState(state);
    }

    private void restoreSelection(final StableLayoutManagerState state) {
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        final UpdateTarget selected = state.pendingSelection();
        final UpdateTarget focus = state.pendingFocus();
        final int swap = views.adapterSwapGeneration();
        final boolean focused = focus == null || focus.apply(null, views, false);
        final int generation = mLayout.bindingGeneration();
        final boolean resolved =
                focused
                        && state == mPendingRestore
                        && views.isAdapterSwapCurrent(swap)
                        && selected.apply(null, views, true);
        if (!canFinishRestore(state, swap, generation, resolved)) return;
        final int cell = mLayout.getCellPosition(selected.getPosition());
        if (!keepRestoreForCurrentAdapter(state, swap)
                || generation != mLayout.bindingGeneration()) {
            return;
        }
        mPendingRestore = null;
        mLayout.snapEngine().setAlignmentTarget(selected.getPosition());
        mLayout.setStartCellPosition(cell);
        mLayout.windowDriver().setFirstLayout(false);
        mLayout.setOffset(mLayout.getStartSizePadding());
        mLayout.updateCoordinator().setUpdateAnchor(selected);
        final FocusRestoreCoordinator<Cell> focusCoord = mLayout.focusCoordinator();
        if (focusCoord.isBoundShelf()) {
            focusCoord.setShelfFocus(focus, focus == null ? View.NO_ID : state.descendantId());
        } else {
            focusCoord.setFocusTarget(focus);
            focusCoord.setFocusedDescendantIdState(
                    focus == null ? View.NO_ID : state.descendantId());
        }
        final Long id = selected.getId();
        mLayout.requestCoordinator()
                .applySelection(selected.getPosition(), id != null, id == null ? 0L : id);
    }

    private void restoreDrawnState(final StableLayoutManagerState state) {
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        final int swap = views.adapterSwapGeneration();
        final int generation = mLayout.bindingGeneration();
        restoreViewportStart(state);
        final LayoutUpdateCoordinator<Cell> updates = mLayout.updateCoordinator();
        final FocusRestoreCoordinator<Cell> focusCoord = mLayout.focusCoordinator();
        updates.setUpdateAnchor(state.anchor());
        focusCoord.setFocusTarget(state.focus());
        focusCoord.setFocusedDescendantIdState(state.descendantId());
        if (focusCoord.isBoundShelf()) {
            focusCoord.setShelfFocus(state.focus(), state.descendantId());
            focusCoord.resolveShelfFocus(null);
            focusCoord.setFocusTarget(null);
        }
        final UpdateTarget anchor = updates.updateAnchor();
        final boolean positional = anchor != null && anchor.getId() == null;
        if (positional) {
            final int position = anchor.getPosition();
            final int count = mLayout.getAdapterCount();
            if (!keepRestoreForCurrentAdapter(state, swap)
                    || generation != mLayout.bindingGeneration()) {
                return;
            }
            final int cell = mLayout.getCellPosition(Math.min(position, count - 1));
            if (!keepRestoreForCurrentAdapter(state, swap)
                    || generation != mLayout.bindingGeneration()) {
                return;
            }
            mLayout.setStartCellPosition(cell);
        } else {
            updates.remapUpdateTargets(null);
        }
        final UpdateTarget selected = state.selection();
        final boolean resolved =
                selected == null
                        || (state == mPendingRestore
                                && views.isAdapterSwapCurrent(swap)
                                && selected.apply(null, views, true));
        if (!canFinishRestore(state, swap, generation, resolved)) return;
        mPendingRestore = null;
        if (selected == null) {
            mLayout.selectPosition(LayoutManager.INVALID_POSITION);
            return;
        }
        final Long id = selected.getId();
        mLayout.requestCoordinator()
                .applySelection(selected.getPosition(), id != null, id == null ? 0L : id);
    }

    private boolean canFinishRestore(
            final StableLayoutManagerState state,
            final int swap,
            final int generation,
            final boolean resolved) {
        if (!keepRestoreForCurrentAdapter(state, swap) || !resolved) return false;
        final boolean empty = mLayout.mAdapterViewManager.isEmpty();
        return keepRestoreForCurrentAdapter(state, swap)
                && !empty
                && generation == mLayout.bindingGeneration();
    }

    boolean shouldRetryRestore() {
        final StableLayoutManagerState state = mPendingRestore;
        if (state == null) return false;
        final int swap = mLayout.mAdapterViewManager.adapterSwapGeneration();
        final boolean empty = mLayout.mAdapterViewManager.isEmpty();
        return keepRestoreForCurrentAdapter(state, swap) ? !empty : mPendingRestore != null;
    }

    private boolean keepRestoreForCurrentAdapter(
            final StableLayoutManagerState state, final int swap) {
        if (mPendingRestore != state) return false;
        if (mLayout.mAdapterViewManager.isAdapterSwapCurrent(swap)) return true;
        mPendingRestore = null;
        return false;
    }
}
