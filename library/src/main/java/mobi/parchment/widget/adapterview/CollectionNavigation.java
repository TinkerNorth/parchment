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

final class CollectionNavigation {
    private final AbstractAdapterView<?, ?> mView;
    private final LayoutManager<?> mLayout;
    private final Rect mSource = new Rect();
    private final Rect mCandidate = new Rect();

    CollectionNavigation(final AbstractAdapterView<?, ?> view, final LayoutManager<?> layout) {
        mView = view;
        mLayout = layout;
    }

    boolean move(final int key) {
        return move(key, false);
    }

    boolean move(final int key, final boolean repeating) {
        if (!mView.isEnabled() || mView.getCount() <= 0 || mView.getChildCount() <= 0) return false;
        if (isPageOrBoundaryKey(key)) {
            return movePageOrBoundary(key, repeating);
        }
        final boolean horizontal =
                key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
        final boolean vertical =
                key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
        if (!horizontal && !vertical) return false;
        final boolean physicalForward =
                key == KeyEvent.KEYCODE_DPAD_RIGHT || key == KeyEvent.KEYCODE_DPAD_DOWN;
        final boolean along = vertical == mLayout.isVerticalScroll();
        final boolean forward =
                along && mLayout.axisDelta(1) < 0 ? !physicalForward : physicalForward;
        final View focused = mView.findFocus();
        final int focusedPosition = mView.getPositionForView(focused);
        final int direction = focusDirection(key);
        if (moveWithinItem(focusedPosition, focused, direction)) {
            mView.playNavigationSound(direction, repeating);
            return true;
        }
        final int source =
                focusedPosition == LayoutManager.INVALID_POSITION
                        ? mView.getSelectedItemPosition()
                        : focusedPosition;
        final int target;
        if (source == LayoutManager.INVALID_POSITION) {
            if (!along) return false;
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
                if (mView.canScrollInDirection(physicalDir)) {
                    final int viewport = mLayout.getSizeInsidePadding(mView);
                    final int step = Math.max(1, viewport / 5);
                    if (mView.scrollForInput(-physicalDir * step, false, repeating) != 0) {
                        mView.playNavigationSound(direction, repeating);
                        return true;
                    }
                }
            }
            return false;
        }
        final int beforeSelected = mView.getSelectedItemPosition();
        mView.focusItem(target, direction, repeating, false);
        if (target != source || target != beforeSelected || mView.findFocus() != focused) {
            mView.playNavigationSound(direction, repeating);
        }
        return true;
    }

    boolean enterVisibleFocus(final int key) {
        if (!mView.isEnabled() || mView.getCount() <= 0 || mView.getChildCount() <= 0) return false;
        final boolean physicalForward =
                key == KeyEvent.KEYCODE_DPAD_RIGHT || key == KeyEvent.KEYCODE_DPAD_DOWN;
        final boolean forward = mLayout.axisDelta(1) < 0 ? !physicalForward : physicalForward;
        final int selected = mView.getSelectedItemPosition();
        final int target =
                selected != LayoutManager.INVALID_POSITION
                                && mLayout.isPositionDrawn(selected)
                                && enabled(selected)
                        ? selected
                        : firstEnabled(forward);
        if (target == LayoutManager.INVALID_POSITION) return false;
        final int direction = focusDirection(key);
        final View beforeFocus = mView.findFocus();
        mView.focusItem(target, direction, false, false);
        if (mView.findFocus() != beforeFocus || mView.getSelectedItemPosition() == target) {
            mView.playNavigationSound(direction, false);
            return true;
        }
        return false;
    }

    static boolean isDirectionalKey(final int key) {
        return key == KeyEvent.KEYCODE_DPAD_LEFT
                || key == KeyEvent.KEYCODE_DPAD_RIGHT
                || key == KeyEvent.KEYCODE_DPAD_UP
                || key == KeyEvent.KEYCODE_DPAD_DOWN;
    }

    static boolean isNavigationKey(final int key) {
        return isDirectionalKey(key) || isPageOrBoundaryKey(key);
    }

    static boolean isPageOrBoundaryKey(final int key) {
        return key == KeyEvent.KEYCODE_PAGE_UP
                || key == KeyEvent.KEYCODE_PAGE_DOWN
                || key == KeyEvent.KEYCODE_BUTTON_L1
                || key == KeyEvent.KEYCODE_BUTTON_R1
                || key == KeyEvent.KEYCODE_CHANNEL_UP
                || key == KeyEvent.KEYCODE_CHANNEL_DOWN
                || key == KeyEvent.KEYCODE_MOVE_HOME
                || key == KeyEvent.KEYCODE_MOVE_END;
    }

    private boolean movePageOrBoundary(final int key, final boolean repeating) {
        final int count = mView.getCount();
        if (count <= 0) return false;
        final View beforeFocus = mView.findFocus();
        final int beforePos = mView.getPositionForView(beforeFocus);
        final int beforeSelected = mView.getSelectedItemPosition();
        final int source = beforePos == LayoutManager.INVALID_POSITION ? beforeSelected : beforePos;
        if (key == KeyEvent.KEYCODE_MOVE_HOME || key == KeyEvent.KEYCODE_MOVE_END) {
            final boolean toEnd = key == KeyEvent.KEYCODE_MOVE_END;
            final int target =
                    toEnd
                            ? findEnabledInDirection(count - 1, -1, count)
                            : findEnabledInDirection(0, 1, count);
            if (target == LayoutManager.INVALID_POSITION) return false;
            final int direction = axisFocusDirection(toEnd);
            mView.focusItem(target, direction, repeating, true);
            if (target != source || target != beforeSelected || mView.findFocus() != beforeFocus) {
                mView.playNavigationSound(direction, repeating);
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
        final int direction = axisFocusDirection(forward);
        final int step = computePageStep();
        final int target;
        if (source == LayoutManager.INVALID_POSITION) {
            final int anchor =
                    forward ? mView.getFirstVisiblePosition() : mView.getLastVisiblePosition();
            if (anchor < 0 || anchor >= count) {
                target = firstEnabled(forward);
            } else {
                final int stepped = resolvePageTarget(anchor, step, forward, count);
                target =
                        stepped != LayoutManager.INVALID_POSITION ? stepped : firstEnabled(forward);
            }
        } else {
            target = resolvePageTarget(source, step, forward, count);
        }
        if (target == LayoutManager.INVALID_POSITION) return false;
        mView.focusItem(target, direction, repeating, true);
        if (target != source || target != beforeSelected || mView.findFocus() != beforeFocus) {
            mView.playNavigationSound(direction, repeating);
        }
        return true;
    }

    private int computePageStep() {
        final int firstVisible = mView.getFirstVisiblePosition();
        final int lastVisible = mView.getLastVisiblePosition();
        if (firstVisible < 0 || lastVisible < firstVisible) {
            return Math.max(1, mView.getChildCount());
        }
        final int drawnSpan = lastVisible - firstVisible + 1;
        if (drawnSpan <= 1) return 1;
        final int viewportSize = mLayout.getSizeInsidePadding(mView);
        if (viewportSize <= 0) return drawnSpan;
        final View firstView = mLayout.getViewForPosition(firstVisible);
        final View lastView = mLayout.getViewForPosition(lastVisible);
        if (firstView == null || lastView == null) return drawnSpan;
        final ScrollDirectionManager axis = mLayout.getScrollDirectionManager();
        final int coveredPx = axis.getViewEnd(lastView) - axis.getViewStart(firstView);
        if (coveredPx <= viewportSize) return drawnSpan;
        final int estimated =
                (int) Math.round((double) drawnSpan * (double) viewportSize / (double) coveredPx);
        return Math.max(1, estimated);
    }

    private int resolvePageTarget(
            final int source, final int pageStep, final boolean forward, final int count) {
        final int step = Math.max(1, pageStep);
        if (mLayout.isCircular()) {
            final int start = Math.floorMod(source + (forward ? step : -step), count);
            final int dir = forward ? 1 : -1;
            for (int visited = 0; visited < count; visited++) {
                final int candidate = Math.floorMod(start + dir * visited, count);
                if (candidate != source && enabled(candidate)) return candidate;
            }
            return LayoutManager.INVALID_POSITION;
        }
        final int raw = forward ? Math.min(count - 1, source + step) : Math.max(0, source - step);
        if (raw == source) return LayoutManager.INVALID_POSITION;
        final int dir = forward ? 1 : -1;
        for (int candidate = raw; candidate >= 0 && candidate < count; candidate += dir) {
            if (candidate != source && enabled(candidate)) return candidate;
        }
        for (int candidate = raw - dir;
                forward ? candidate > source : candidate < source;
                candidate -= dir) {
            if (enabled(candidate)) return candidate;
        }
        return LayoutManager.INVALID_POSITION;
    }

    private int findEnabledInDirection(final int start, final int delta, final int count) {
        for (int position = start; position >= 0 && position < count; position += delta) {
            if (enabled(position)) return position;
        }
        return LayoutManager.INVALID_POSITION;
    }

    private int axisFocusDirection(final boolean forward) {
        final boolean physicalForward = mLayout.axisDelta(1) < 0 ? !forward : forward;
        if (mLayout.isVerticalScroll()) {
            return physicalForward ? View.FOCUS_DOWN : View.FOCUS_UP;
        }
        return physicalForward ? View.FOCUS_RIGHT : View.FOCUS_LEFT;
    }

    int neighborForKey(final int source, final int key) {
        if (source == LayoutManager.INVALID_POSITION || mView.getCount() <= 0) {
            return LayoutManager.INVALID_POSITION;
        }
        final boolean horizontal =
                key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
        final boolean vertical =
                key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
        if (!horizontal && !vertical) return LayoutManager.INVALID_POSITION;
        final boolean physicalForward =
                key == KeyEvent.KEYCODE_DPAD_RIGHT || key == KeyEvent.KEYCODE_DPAD_DOWN;
        final boolean along = vertical == mLayout.isVerticalScroll();
        final boolean forward =
                along && mLayout.axisDelta(1) < 0 ? !physicalForward : physicalForward;
        final int direction = focusDirection(key);
        return mLayout instanceof SpatialLayout
                ? ((SpatialLayout) mLayout).neighbor(source, direction)
                : neighbor(source, horizontal, forward, along);
    }

    static int focusDirection(final int key) {
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return View.FOCUS_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return View.FOCUS_RIGHT;
            case KeyEvent.KEYCODE_DPAD_UP:
                return View.FOCUS_UP;
            default:
                return View.FOCUS_DOWN;
        }
    }

    private boolean moveWithinItem(final int position, final View focused, final int direction) {
        if (position == LayoutManager.INVALID_POSITION) return false;
        final View item = mLayout.getViewForPosition(position);
        if (!(item instanceof ViewGroup)) return false;
        final View next =
                FocusFinder.getInstance().findNextFocus((ViewGroup) item, focused, direction);
        return next != null && next != focused && next.requestFocus(direction);
    }

    private int firstEnabled(final boolean forward) {
        final int count = mView.getCount();
        int position = forward ? mView.getFirstVisiblePosition() : mView.getLastVisiblePosition();
        for (int visited = 0; visited < count; visited++) {
            if (position < 0 || position >= count) return LayoutManager.INVALID_POSITION;
            if (enabled(position)) return position;
            position += forward ? 1 : -1;
            if (mLayout.isCircular()) {
                if (position == count) position = 0;
                if (position < 0) position = count - 1;
            }
        }
        return LayoutManager.INVALID_POSITION;
    }

    private boolean enabled(final int position) {
        final Adapter adapter = mView.getAdapter();
        return !(adapter instanceof ListAdapter) || ((ListAdapter) adapter).isEnabled(position);
    }

    private int neighbor(
            final int source,
            final boolean horizontal,
            final boolean forward,
            final boolean along) {
        final int cellLimit = mLayout.windowCellLimit();
        int cell = mLayout.getCellPosition(source);
        final int sourceUnits = mLayout.getCellBreadthUnits(cell);
        mLayout.getItemBoundsInCell(source, mSource);
        for (int visited = 0; visited < cellLimit; visited++) {
            final int first = mLayout.getFirstAdapterPositionInCell(cell);
            if (first >= mView.getCount()) break;
            final int target =
                    nearestInCell(
                            cell, first, source, sourceUnits, horizontal, forward, visited == 0);
            if (target != LayoutManager.INVALID_POSITION) return target;
            if (!along) break;
            cell += forward ? 1 : -1;
            if (cell < 0 || cell >= cellLimit) {
                if (!mLayout.isCircular()) break;
                cell = forward ? 0 : cellLimit - 1;
            }
        }
        return LayoutManager.INVALID_POSITION;
    }

    private int nearestInCell(
            final int cell,
            final int first,
            final int source,
            final int sourceUnits,
            final boolean horizontal,
            final boolean forward,
            final boolean sameCell) {
        final int last = Math.min(mView.getCount() - 1, mLayout.getLastAdapterPositionInCell(cell));
        final int targetUnits = mLayout.getCellBreadthUnits(cell);
        final long sourceStart = (long) (horizontal ? mSource.top : mSource.left) * targetUnits;
        final long sourceEnd = (long) (horizontal ? mSource.bottom : mSource.right) * targetUnits;
        int best = LayoutManager.INVALID_POSITION;
        boolean bestOverlap = false;
        long bestMajor = Long.MAX_VALUE;
        long bestMinor = Long.MAX_VALUE;
        for (int position = first; position <= last; position++) {
            if (position == source || !enabled(position)) continue;
            mLayout.getItemBoundsInCell(position, mCandidate);
            if (sameCell && !isInDirection(horizontal, forward)) continue;
            final long start = (long) (horizontal ? mCandidate.top : mCandidate.left) * sourceUnits;
            final long end =
                    (long) (horizontal ? mCandidate.bottom : mCandidate.right) * sourceUnits;
            final boolean overlap = start < sourceEnd && end > sourceStart;
            final long major = leadingEdge(mCandidate, horizontal, forward);
            final long minor = Math.abs(start + end - sourceStart - sourceEnd);
            if (best != LayoutManager.INVALID_POSITION && !overlap && bestOverlap) continue;
            if (overlap == bestOverlap
                    && (major > bestMajor || major == bestMajor && minor >= bestMinor)) continue;
            best = position;
            bestOverlap = overlap;
            bestMajor = major;
            bestMinor = minor;
        }
        return best;
    }

    private boolean isInDirection(final boolean horizontal, final boolean forward) {
        final long sourceStart = leadingEdge(mSource, horizontal, forward);
        final long candidateStart = leadingEdge(mCandidate, horizontal, forward);
        final long sourceEnd = -leadingEdge(mSource, horizontal, !forward);
        final long candidateEnd = -leadingEdge(mCandidate, horizontal, !forward);
        return candidateStart > sourceStart && candidateEnd > sourceEnd;
    }

    private static long leadingEdge(
            final Rect rect, final boolean horizontal, final boolean forward) {
        if (horizontal) return forward ? rect.left : -(long) rect.right;
        return forward ? rect.top : -(long) rect.bottom;
    }
}
