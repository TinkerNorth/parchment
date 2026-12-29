// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;

/**
 * Owns post-update focus capture/restore, removed-focus fallback, and bound-shelf focus memory on
 * behalf of {@link LayoutManager} without downcasting the host to {@link AbstractAdapterView}.
 */
final class FocusRestoreCoordinator<Cell> {
    private final LayoutManager<Cell> mLayout;
    private final ViewGroup mViewGroup;
    private UpdateTarget mFocusTarget;
    private int mFocusFallbackPosition = LayoutManager.INVALID_POSITION;
    private boolean mFocusedInsideNestedShelf;
    private int mFocusedDescendantId = View.NO_ID;
    private UpdateTarget mShelfFocus;
    private int mShelfDescendantId = View.NO_ID;
    private boolean mRestoreShelfFocus;

    FocusRestoreCoordinator(final LayoutManager<Cell> layout, final ViewGroup viewGroup) {
        mLayout = layout;
        mViewGroup = viewGroup;
    }

    UpdateTarget focusTarget() {
        return mFocusTarget;
    }

    void setFocusTarget(final UpdateTarget target) {
        mFocusTarget = target;
    }

    int focusedDescendantIdState() {
        return mFocusedDescendantId;
    }

    void setFocusedDescendantIdState(final int id) {
        mFocusedDescendantId = id;
    }

    UpdateTarget shelfFocus() {
        return mShelfFocus;
    }

    void setShelfFocus(final UpdateTarget target, final int descendantId) {
        mShelfFocus = target;
        mShelfDescendantId = descendantId;
    }

    int shelfDescendantId() {
        return mShelfDescendantId;
    }

    void setRestoreShelfFocus(final boolean restore) {
        mRestoreShelfFocus = restore;
    }

    int getFocusPositionToRestore() {
        return mFocusTarget == null ? LayoutManager.INVALID_POSITION : mFocusTarget.getPosition();
    }

    void clearUpdateFocus() {
        mFocusTarget = null;
        mFocusFallbackPosition = LayoutManager.INVALID_POSITION;
        mFocusedInsideNestedShelf = false;
    }

    void clearShelfFocus() {
        mShelfFocus = null;
        mShelfDescendantId = View.NO_ID;
        mRestoreShelfFocus = false;
    }

    void rememberShelfFocus(final View row, final View focused) {
        mShelfFocus = UpdateTarget.forDrawnView(row, mLayout);
        mShelfDescendantId = focused.getId();
    }

    boolean hasRememberedShelfFocus() {
        return mShelfFocus != null || mLayout.stateRestorer().hasPendingRestore();
    }

    void restoreShelfFocus() {
        mRestoreShelfFocus = true;
        commitShelfFocus();
    }

    void commitShelfFocus() {
        if (!mRestoreShelfFocus
                || mLayout.stateRestorer().hasPendingRestore()
                || mLayout.mCells.isEmpty()) {
            return;
        }
        mRestoreShelfFocus = false;
        final LayoutHostPort host = mLayout.hostPort();
        if (host != null && host.canRestoreShelfFocus()) {
            requestShelfFocus(View.FOCUS_FORWARD, null, null);
        }
    }

    boolean isBoundShelf() {
        final LayoutHostPort host = mLayout.hostPort();
        return host != null && host.isBoundShelf();
    }

    int focusedDescendantId() {
        final View focused = mViewGroup.findFocus();
        return focused == null ? View.NO_ID : focused.getId();
    }

    void captureFocusRestoreState(final UpdateTarget target) {
        mFocusTarget = target;
        final int pos = target != null ? target.getPosition() : LayoutManager.INVALID_POSITION;
        mFocusFallbackPosition = pos;
        mFocusedDescendantId = focusedDescendantId();
        mFocusedInsideNestedShelf =
                pos != LayoutManager.INVALID_POSITION
                        && findBoundNestedShelf(
                                        mViewGroup.getFocusedChild(), mViewGroup.findFocus())
                                != null;
    }

    void remapFocusTarget(final AdapterUpdate update, final boolean hasDeferredReveal) {
        if (mFocusTarget == null || (hasDeferredReveal && mFocusTarget.getId() != null)) return;
        final int preUpdatePos = mFocusTarget.getPosition();
        mFocusTarget.apply(update, mLayout.mAdapterViewManager, false);
        if (preUpdatePos != LayoutManager.INVALID_POSITION
                && mFocusTarget.getPosition() == LayoutManager.INVALID_POSITION) {
            mFocusFallbackPosition = resolveRemovedFocusFallback(update, preUpdatePos);
        } else if (mFocusTarget.getPosition() != LayoutManager.INVALID_POSITION) {
            mFocusFallbackPosition = mFocusTarget.getPosition();
        }
    }

    boolean applyDeferredFocusLookup() {
        final UpdateTarget focus = mFocusTarget;
        if (focus == null || focus.getId() == null) return true;
        return focus.apply(null, mLayout.mAdapterViewManager, false);
    }

    private int resolveRemovedFocusFallback(final AdapterUpdate update, final int preUpdatePos) {
        final int count = mLayout.getAdapterCount();
        if (count <= 0) return LayoutManager.INVALID_POSITION;
        if (update != null) {
            final int start = update.changedStart();
            if (start > 0 && start - 1 < count && preUpdatePos >= start) {
                final Adapter adapter = mLayout.resolveHostAdapter();
                if ((adapter instanceof SectionAdapter
                                && ((SectionAdapter) adapter).isCollapsedHeaderAt(start - 1))
                        || mLayout.isCollectionHeading(start - 1)) {
                    return start - 1;
                }
            }
        }
        return Math.max(0, Math.min(preUpdatePos, count - 1));
    }

    void restoreFocusAfterUpdate() {
        final UpdateTarget focusTarget = mFocusTarget;
        final int fallbackPos = mFocusFallbackPosition;
        final boolean insideNestedShelf = mFocusedInsideNestedShelf;
        mFocusTarget = null;
        mFocusFallbackPosition = LayoutManager.INVALID_POSITION;
        mFocusedInsideNestedShelf = false;
        if (focusTarget == null && fallbackPos == LayoutManager.INVALID_POSITION) return;
        final LayoutHostPort host = mLayout.hostPort();
        if (isBoundShelf() && (host == null || !host.canRestoreShelfFocus())) return;
        final int position =
                focusTarget != null ? focusTarget.getPosition() : LayoutManager.INVALID_POSITION;
        View row =
                position != LayoutManager.INVALID_POSITION
                        ? mLayout.getViewForPosition(position)
                        : null;
        boolean usedFallback = false;
        if (row == null) {
            if (fallbackPos == LayoutManager.INVALID_POSITION) return;
            final View root = mViewGroup.getRootView();
            final View rootFocus = root != null ? root.findFocus() : null;
            if (rootFocus != null && !mViewGroup.hasFocus()) return;
            row = findNearestDrawnEnabledRow(fallbackPos);
            if (row == null) return;
            usedFallback = true;
        }
        if (usedFallback) {
            final LayoutHostPort nested = findBoundNestedShelf(row, null);
            if (nested != null && nested.requestHostFocus()) return;
            row.requestFocus();
            return;
        }
        final View target =
                mFocusedDescendantId == View.NO_ID ? null : row.findViewById(mFocusedDescendantId);
        LayoutHostPort nestedShelf = findBoundNestedShelf(row, target);
        if (nestedShelf == null && insideNestedShelf) {
            nestedShelf = findFirstBoundNestedShelf(row);
        }
        if (nestedShelf != null && nestedShelf.requestHostFocus()) return;
        if (target != null && target.requestFocus()) return;
        row.requestFocus();
    }

    boolean requestShelfFocus(final int direction, final Rect previous, final ListTabFocus tabs) {
        final LayoutHostPort host = mLayout.hostPort();
        if (mLayout.stateRestorer().hasPendingRestore()) {
            mRestoreShelfFocus = true;
            if (host != null) host.notifyShelfFocused();
            return false;
        }
        if (mShelfFocus == null) return false;
        final int pos = mShelfFocus.getPosition();
        View row = mLayout.getViewForPosition(pos);
        boolean clamped = false;
        if (row == null
                && pos >= 0
                && pos < mLayout.getAdapterCount()
                && !mLayout.mCells.isEmpty()) {
            if (tabs == null && host != null) {
                if (!mViewGroup.isInLayout() && !host.isInCollectionLayoutPass()) {
                    final int step = mLayout.adjacentFocusScrollDelta(mViewGroup, pos);
                    if (step != 0) {
                        host.scrollForInput(step);
                    } else {
                        mLayout.bringCellIntoLayout(pos);
                        host.scrollForInput(0);
                    }
                    row = mLayout.getViewForPosition(pos);
                }
            }
            if (row == null) {
                row = findNearestDrawnEnabledRow(pos);
                clamped = row != null;
            }
        }
        if (row == null) return false;
        final View target =
                clamped || mShelfDescendantId == View.NO_ID
                        ? null
                        : row.findViewById(mShelfDescendantId);
        if (tabs != null) return tabs.request(row, target, direction, previous);
        if (target != null && target.requestFocus(direction, previous)) return true;
        return row.requestFocus(direction, previous);
    }

    void remapShelfFocus(final AdapterUpdate update) {
        if (mLayout.stateRestorer().hasPendingRestore()) return;
        if (isBoundShelf() && !mLayout.mCells.isEmpty() && mLayout.mAdapterViewManager.isEmpty()) {
            mLayout.stateRestorer().setPendingRestore(mLayout.captureShelfState());
            final LayoutHostPort host = mLayout.hostPort();
            mRestoreShelfFocus = host != null && host.canRestoreShelfFocus();
            return;
        }
        resolveShelfFocus(update);
    }

    void resolveShelfFocus(final AdapterUpdate update) {
        if (mShelfFocus == null) return;
        final boolean positional =
                update == null
                        && (mShelfFocus.getId() == null
                                || !mLayout.mAdapterViewManager.hasStableIds());
        mShelfFocus.apply(update, mLayout.mAdapterViewManager, positional);
    }

    private LayoutHostPort findBoundNestedShelf(final View row, final View descendant) {
        final LayoutHostPort host = mLayout.hostPort();
        return host == null ? null : host.findBoundNestedShelf(row, descendant);
    }

    private LayoutHostPort findFirstBoundNestedShelf(final View view) {
        final LayoutHostPort host = mLayout.hostPort();
        return host == null ? null : host.findFirstBoundNestedShelf(view);
    }

    private View findNearestDrawnEnabledRow(final int preferredPosition) {
        if (mLayout.mCells.isEmpty()) return null;
        final LayoutHostPort host = mLayout.hostPort();
        final int start = mLayout.getStartSizePadding();
        final int end = start + mLayout.getSizeInsidePadding(mViewGroup);
        final ScrollDirectionManager direction = mLayout.getScrollDirectionManager();
        View bestVisible = null;
        int bestVisibleDist = Integer.MAX_VALUE;
        int bestVisiblePos = Integer.MAX_VALUE;
        View bestAny = null;
        int bestAnyDist = Integer.MAX_VALUE;
        int bestAnyPos = Integer.MAX_VALUE;
        final int count = mViewGroup.getChildCount();
        for (int i = 0; i < count; i++) {
            final View child = mViewGroup.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;
            final int pos = mLayout.getPosition(child);
            if (pos == LayoutManager.INVALID_POSITION) continue;
            if (host != null && !host.isItemEnabled(child, pos)) continue;
            final int dist = Math.abs(pos - preferredPosition);
            final int childStart = direction.getViewStart(child);
            final int childEnd = direction.getViewEnd(child);
            final boolean visible = childEnd > start && childStart < end;
            if (visible) {
                if (dist < bestVisibleDist || (dist == bestVisibleDist && pos < bestVisiblePos)) {
                    bestVisible = child;
                    bestVisibleDist = dist;
                    bestVisiblePos = pos;
                }
            } else if (dist < bestAnyDist || (dist == bestAnyDist && pos < bestAnyPos)) {
                bestAny = child;
                bestAnyDist = dist;
                bestAnyPos = pos;
            }
        }
        return bestVisible != null ? bestVisible : bestAny;
    }
}
