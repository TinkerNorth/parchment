// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import android.view.FocusFinder;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.ListAdapter;

final class CollectionNavigation
        implements NavigationPlanner.PositionPredicate, NavigationPlanner.CellGeometrySource {
    private final AbstractAdapterView<?, ?> mView;
    private final LayoutManager<?> mLayout;
    private final Rect mBoundsScratch = new Rect();
    private final int[] mSourceBounds = new int[4];
    private final int[] mCandidateBounds = new int[4];

    CollectionNavigation(final AbstractAdapterView<?, ?> view, final LayoutManager<?> layout) {
        mView = view;
        mLayout = layout;
    }

    boolean move(final int key) {
        return move(key, false);
    }

    boolean move(final int key, final boolean repeating) {
        if (!mView.isEnabled() || mView.getCount() <= 0 || mView.getChildCount() <= 0) {
            return false;
        }
        if (NavigationPlanner.isPageOrBoundaryKey(key)) {
            return movePageOrBoundary(key, repeating);
        }
        final boolean horizontal = NavigationPlanner.isHorizontalKey(key);
        final boolean vertical = NavigationPlanner.isVerticalKey(key);
        if (!horizontal && !vertical) {
            return false;
        }
        final boolean physicalForward = NavigationPlanner.isPhysicalForward(key);
        final boolean along = vertical == mLayout.isVerticalScroll();
        final boolean forward =
                NavigationPlanner.resolveLogicalForward(
                        physicalForward, along, mLayout.axisDelta(1));
        final View focused = mView.findFocus();
        final int focusedPosition = mView.getPositionForView(focused);
        final int direction = NavigationPlanner.focusDirection(key);
        if (moveWithinItem(focusedPosition, focused, direction)) {
            mView.mInputRouter.playNavigationSound(direction, repeating);
            return true;
        }
        final int source =
                focusedPosition == LayoutManager.INVALID_POSITION
                        ? mView.getSelectedItemPosition()
                        : focusedPosition;
        final int target;
        if (source == LayoutManager.INVALID_POSITION) {
            if (!along) {
                return false;
            }
            target = firstEnabled(forward);
        } else {
            target =
                    mLayout instanceof SpatialLayout
                            ? ((SpatialLayout) mLayout).neighbor(source, direction)
                            : neighbor(source, horizontal, forward, along);
        }
        if (target == LayoutManager.INVALID_POSITION) {
            if (along && mView.getCount() == 1) {
                final int physicalDir = physicalForward ? 1 : -1;
                if (mView.mInputRouter.canScrollInDirection(physicalDir)) {
                    final int viewport = mLayout.getSizeInsidePadding(mView);
                    final int step = NavigationPlanner.singleOversizedItemStepPx(viewport);
                    if (mView.mFramePipeline.mScrollDriver.scrollForInput(
                                    -physicalDir * step, false, repeating)
                            != 0) {
                        mView.mInputRouter.playNavigationSound(direction, repeating);
                        return true;
                    }
                }
            }
            return false;
        }
        final int beforeSelected = mView.getSelectedItemPosition();
        mView.mFocusCoordinator.focusItem(target, direction, repeating, false);
        if (target != source || target != beforeSelected || mView.findFocus() != focused) {
            mView.mInputRouter.playNavigationSound(direction, repeating);
        }
        return true;
    }

    boolean enterVisibleFocus(final int key) {
        if (!mView.isEnabled() || mView.getCount() <= 0 || mView.getChildCount() <= 0) {
            return false;
        }
        final boolean physicalForward = NavigationPlanner.isPhysicalForward(key);
        final boolean forward =
                NavigationPlanner.resolveLogicalForward(
                        physicalForward, true, mLayout.axisDelta(1));
        final int selected = mView.getSelectedItemPosition();
        final int target =
                selected != LayoutManager.INVALID_POSITION
                                && mLayout.isPositionDrawn(selected)
                                && isEnabled(selected)
                        ? selected
                        : firstEnabled(forward);
        if (target == LayoutManager.INVALID_POSITION) {
            return false;
        }
        final int direction = NavigationPlanner.focusDirection(key);
        final View beforeFocus = mView.findFocus();
        mView.mFocusCoordinator.focusItem(target, direction, false, false);
        if (mView.findFocus() != beforeFocus || mView.getSelectedItemPosition() == target) {
            mView.mInputRouter.playNavigationSound(direction, false);
            return true;
        }
        return false;
    }

    static boolean isDirectionalKey(final int key) {
        return NavigationPlanner.isDirectionalKey(key);
    }

    static boolean isNavigationKey(final int key) {
        return NavigationPlanner.isNavigationKey(key);
    }

    static boolean isPageOrBoundaryKey(final int key) {
        return NavigationPlanner.isPageOrBoundaryKey(key);
    }

    private boolean movePageOrBoundary(final int key, final boolean repeating) {
        final int count = mView.getCount();
        if (count <= 0) {
            return false;
        }
        final View beforeFocus = mView.findFocus();
        final int beforePos = mView.getPositionForView(beforeFocus);
        final int beforeSelected = mView.getSelectedItemPosition();
        final int source = beforePos == LayoutManager.INVALID_POSITION ? beforeSelected : beforePos;
        if (key == KeyEvent.KEYCODE_MOVE_HOME || key == KeyEvent.KEYCODE_MOVE_END) {
            final boolean toEnd = key == KeyEvent.KEYCODE_MOVE_END;
            final int target = NavigationPlanner.findBoundaryTarget(toEnd, count, this);
            if (target == LayoutManager.INVALID_POSITION) {
                return false;
            }
            final int direction =
                    NavigationPlanner.axisFocusDirection(
                            toEnd, mLayout.isVerticalScroll(), mLayout.axisDelta(1));
            mView.mFocusCoordinator.focusItem(target, direction, repeating, true);
            if (target != source || target != beforeSelected || mView.findFocus() != beforeFocus) {
                mView.mInputRouter.playNavigationSound(direction, repeating);
            }
            return true;
        }
        boolean forward =
                key == KeyEvent.KEYCODE_PAGE_DOWN
                        || key == KeyEvent.KEYCODE_BUTTON_R1
                        || key == KeyEvent.KEYCODE_CHANNEL_DOWN;
        if (mLayout.getScrollDirectionManager().reversedFromReadingLine()) {
            forward = !forward;
        }
        final int direction =
                NavigationPlanner.axisFocusDirection(
                        forward, mLayout.isVerticalScroll(), mLayout.axisDelta(1));
        final int step = computePageStep();
        final int target;
        if (source == LayoutManager.INVALID_POSITION) {
            final int anchor =
                    forward ? mView.getFirstVisiblePosition() : mView.getLastVisiblePosition();
            if (anchor < 0 || anchor >= count) {
                target = firstEnabled(forward);
            } else {
                final int stepped =
                        NavigationPlanner.resolvePageTarget(
                                anchor, step, forward, count, mLayout.isCircular(), this);
                target =
                        stepped != LayoutManager.INVALID_POSITION ? stepped : firstEnabled(forward);
            }
        } else {
            target =
                    NavigationPlanner.resolvePageTarget(
                            source, step, forward, count, mLayout.isCircular(), this);
        }
        if (target == LayoutManager.INVALID_POSITION) {
            return false;
        }
        mView.mFocusCoordinator.focusItem(target, direction, repeating, true);
        if (target != source || target != beforeSelected || mView.findFocus() != beforeFocus) {
            mView.mInputRouter.playNavigationSound(direction, repeating);
        }
        return true;
    }

    private int computePageStep() {
        final int firstVisible = mView.getFirstVisiblePosition();
        final int lastVisible = mView.getLastVisiblePosition();
        final int viewportSize = mLayout.getSizeInsidePadding(mView);
        int coveredPx = 0;
        if (firstVisible >= 0 && lastVisible >= firstVisible && viewportSize > 0) {
            final View firstView = mLayout.getViewForPosition(firstVisible);
            final View lastView = mLayout.getViewForPosition(lastVisible);
            if (firstView != null && lastView != null) {
                final ScrollDirectionManager axis = mLayout.getScrollDirectionManager();
                coveredPx = axis.getViewEnd(lastView) - axis.getViewStart(firstView);
            }
        }
        return NavigationPlanner.estimatePageStep(
                firstVisible, lastVisible, mView.getChildCount(), viewportSize, coveredPx);
    }

    int neighborForKey(final int source, final int key) {
        if (source == LayoutManager.INVALID_POSITION || mView.getCount() <= 0) {
            return LayoutManager.INVALID_POSITION;
        }
        final boolean horizontal = NavigationPlanner.isHorizontalKey(key);
        final boolean vertical = NavigationPlanner.isVerticalKey(key);
        if (!horizontal && !vertical) {
            return LayoutManager.INVALID_POSITION;
        }
        final boolean physicalForward = NavigationPlanner.isPhysicalForward(key);
        final boolean along = vertical == mLayout.isVerticalScroll();
        final boolean forward =
                NavigationPlanner.resolveLogicalForward(
                        physicalForward, along, mLayout.axisDelta(1));
        final int direction = NavigationPlanner.focusDirection(key);
        return mLayout instanceof SpatialLayout
                ? ((SpatialLayout) mLayout).neighbor(source, direction)
                : neighbor(source, horizontal, forward, along);
    }

    static int focusDirection(final int key) {
        return NavigationPlanner.focusDirection(key);
    }

    private boolean moveWithinItem(final int position, final View focused, final int direction) {
        if (position == LayoutManager.INVALID_POSITION) {
            return false;
        }
        final View item = mLayout.getViewForPosition(position);
        if (!(item instanceof ViewGroup)) {
            return false;
        }
        final View next =
                FocusFinder.getInstance().findNextFocus((ViewGroup) item, focused, direction);
        return next != null && next != focused && next.requestFocus(direction);
    }

    private int firstEnabled(final boolean forward) {
        return NavigationPlanner.findFirstEnabled(
                mView.getFirstVisiblePosition(),
                mView.getLastVisiblePosition(),
                forward,
                mView.getCount(),
                mLayout.isCircular(),
                this);
    }

    private int neighbor(
            final int source,
            final boolean horizontal,
            final boolean forward,
            final boolean along) {
        return NavigationPlanner.findCellNeighbor(
                source,
                horizontal,
                forward,
                along,
                mView.getCount(),
                mLayout.isCircular(),
                this,
                this,
                mSourceBounds,
                mCandidateBounds);
    }

    @Override
    public boolean isEnabled(final int position) {
        final Adapter adapter = mView.getAdapter();
        return !(adapter instanceof ListAdapter) || ((ListAdapter) adapter).isEnabled(position);
    }

    @Override
    public int windowCellLimit() {
        return mLayout.windowCellLimit();
    }

    @Override
    public int getCellPosition(final int adapterPosition) {
        return mLayout.getCellPosition(adapterPosition);
    }

    @Override
    public int getCellBreadthUnits(final int cell) {
        return mLayout.getCellBreadthUnits(cell);
    }

    @Override
    public int getFirstAdapterPositionInCell(final int cell) {
        return mLayout.getFirstAdapterPositionInCell(cell);
    }

    @Override
    public int getLastAdapterPositionInCell(final int cell) {
        return mLayout.getLastAdapterPositionInCell(cell);
    }

    @Override
    public void getItemBoundsInCell(final int adapterPosition, final int[] out) {
        mLayout.getItemBoundsInCell(adapterPosition, mBoundsScratch);
        out[0] = mBoundsScratch.left;
        out[1] = mBoundsScratch.top;
        out[2] = mBoundsScratch.right;
        out[3] = mBoundsScratch.bottom;
    }
}
