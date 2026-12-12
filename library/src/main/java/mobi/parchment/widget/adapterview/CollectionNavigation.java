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
        final boolean horizontal =
                key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
        final boolean vertical =
                key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
        if (!horizontal && !vertical || !mView.isEnabled() || !mLayout.hasAScrollTarget())
            return false;
        final boolean physicalForward =
                key == KeyEvent.KEYCODE_DPAD_RIGHT || key == KeyEvent.KEYCODE_DPAD_DOWN;
        final boolean along = vertical == mLayout.isVerticalScroll();
        final boolean forward =
                along && mLayout.axisDelta(1) < 0 ? !physicalForward : physicalForward;
        final View focused = mView.findFocus();
        final int focusedPosition = mView.getPositionForView(focused);
        final int direction = focusDirection(key);
        if (moveWithinItem(focusedPosition, focused, direction)) return true;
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
        if (target == LayoutManager.INVALID_POSITION) return false;
        mView.focusItem(target, direction);
        return true;
    }

    private static int focusDirection(final int key) {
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
