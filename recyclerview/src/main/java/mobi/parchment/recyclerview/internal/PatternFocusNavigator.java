// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import android.graphics.Rect;
import android.view.FocusFinder;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.RestrictTo;
import androidx.recyclerview.widget.RecyclerView;
import mobi.parchment.engine.PatternPinnedHeader;
import mobi.parchment.engine.PatternViewportEngine;

/**
 * Focus search, pinned-header rectangle reveal, and incoming focused-candidate retention
 * collaborator for {@code PatternLayoutManager}.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternFocusNavigator {
    private static final int MAX_FOCUS_SEARCH_VIEWPORTS = 3;

    /** Callback contract for filling and recycling temporary offscreen focus-search chunks. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface SearchHost {
        /**
         * Fills offscreen tiles intersecting {@code [chunkStart, chunkEnd)}.
         *
         * @param recycler RecyclerView recycler
         * @param chunkStart inclusive leading pixel
         * @param chunkEnd exclusive trailing pixel
         * @param preLayout whether running in pre-layout
         */
        void fillChunk(
                RecyclerView.Recycler recycler, long chunkStart, long chunkEnd, boolean preLayout);

        /**
         * Returns whether {@code position} intersects the committed viewport.
         *
         * @param position adapter position
         * @return {@code true} if visible
         */
        boolean isPositionVisible(int position);
    }

    private PatternFocusNavigator() {}

    /**
     * Resolves whether a focus-search direction expands forward ({@code +1}) or backward ({@code
     * -1}) in content coordinates so newly inflated offscreen items sit in the exact physical
     * reading-order direction searched by Android's {@link FocusFinder} and AndroidX {@code
     * LinearLayoutManager}.
     *
     * <p>{@link View#FOCUS_FORWARD} advances top-to-bottom vertically, left-to-right horizontally
     * in LTR, and right-to-left horizontally in RTL; {@link View#FOCUS_BACKWARD} advances in the
     * opposite reading direction. Projecting through {@code reverseLayout} aligns the expanded
     * content chunk with {@link FocusFinder} across all vertical/horizontal/RTL/reverseLayout
     * combinations without bouncing across viewport edges.
     *
     * @param direction focus direction constant from {@link View}
     * @param vertical {@code true} for vertical scrolling, {@code false} for horizontal
     * @param reverseLayout {@code true} when physical progression is reversed
     * @param rtl {@code true} when host layout direction is {@link View#LAYOUT_DIRECTION_RTL}
     * @return {@code 1} to expand toward higher content offsets, {@code -1} toward lower offsets,
     *     or {@code 0} for orthogonal/unknown directions
     */
    public static int resolveSearchStep(
            final int direction,
            final boolean vertical,
            final boolean reverseLayout,
            final boolean rtl) {
        final int resolvedDirection;
        if (direction == View.FOCUS_FORWARD) {
            resolvedDirection =
                    vertical ? View.FOCUS_DOWN : (rtl ? View.FOCUS_LEFT : View.FOCUS_RIGHT);
        } else if (direction == View.FOCUS_BACKWARD) {
            resolvedDirection =
                    vertical ? View.FOCUS_UP : (rtl ? View.FOCUS_RIGHT : View.FOCUS_LEFT);
        } else {
            resolvedDirection = direction;
        }
        final int forwardPhysical =
                vertical
                        ? (reverseLayout ? View.FOCUS_UP : View.FOCUS_DOWN)
                        : (reverseLayout ? View.FOCUS_LEFT : View.FOCUS_RIGHT);
        if (resolvedDirection == forwardPhysical) return 1;
        final int backwardPhysical =
                vertical
                        ? (reverseLayout ? View.FOCUS_DOWN : View.FOCUS_UP)
                        : (reverseLayout ? View.FOCUS_RIGHT : View.FOCUS_LEFT);
        if (resolvedDirection == backwardPhysical) return -1;
        return 0;
    }

    /**
     * Expands up to three offscreen viewports in the requested focus direction to locate a
     * focusable descendant across non-focusable headers or spacers, recycling temporary views.
     *
     * @param layout owning layout manager
     * @param searchHost chunk fill and visibility callbacks
     * @param focused currently focused view, or {@code null}
     * @param direction focus direction constant
     * @param recycler RecyclerView recycler
     * @param state RecyclerView state
     * @param vertical {@code true} for vertical scrolling
     * @param reverseLayout {@code true} when physical progression is reversed
     * @param offset current scroll offset in content pixels
     * @param content total content extent in pixels
     * @param viewportSize padded viewport extent along scroll axis
     * @return next focusable view, or {@code null}
     */
    public static View findNextOffscreenFocus(
            final RecyclerView.LayoutManager layout,
            final SearchHost searchHost,
            final View focused,
            final int direction,
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final boolean vertical,
            final boolean reverseLayout,
            final long offset,
            final long content,
            final int viewportSize) {
        if (layout.getChildCount() == 0 || viewportSize <= 0) return null;
        final boolean rtl = layout.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        final int stepDirection = resolveSearchStep(direction, vertical, reverseLayout, rtl);
        if (stepDirection == 0) return null;
        final boolean forward = stepDirection > 0;
        final View firstChild = layout.getChildAt(0);
        if (firstChild == null || !(firstChild.getParent() instanceof ViewGroup)) return null;
        final ViewGroup host = (ViewGroup) firstChild.getParent();
        final View focusedChild = focused != null ? layout.findContainingItemView(focused) : null;
        for (int step = 0; step < MAX_FOCUS_SEARCH_VIEWPORTS; step++) {
            final long chunkStart;
            final long chunkEnd;
            if (forward) {
                chunkStart = offset + (long) (step + 1) * viewportSize;
                if (chunkStart >= content) break;
                chunkEnd = Math.min(content, chunkStart + viewportSize);
            } else {
                chunkEnd = offset - (long) step * viewportSize;
                if (chunkEnd <= 0L) break;
                chunkStart = Math.max(0L, chunkEnd - viewportSize);
            }
            if (chunkEnd <= chunkStart) break;
            searchHost.fillChunk(recycler, chunkStart, chunkEnd, state.isPreLayout());
            final View nextFocus =
                    FocusFinder.getInstance().findNextFocus(host, focused, direction);
            final View keepChild =
                    nextFocus != null ? layout.findContainingItemView(nextFocus) : null;
            for (int index = layout.getChildCount() - 1; index >= 0; index--) {
                final View child = layout.getChildAt(index);
                if (child == null || child == keepChild || child == focusedChild) continue;
                final int position = layout.getPosition(child);
                if (!searchHost.isPositionVisible(position)) {
                    layout.removeAndRecycleViewAt(index, recycler);
                }
            }
            if (nextFocus != null) return nextFocus;
        }
        return null;
    }

    /**
     * Computes pinned-header scroll-axis clearance in pixels for {@code child}.
     *
     * @param layout owning layout manager
     * @param pinned active pinned header, or {@code null}
     * @param child target item view, or {@code null}
     * @param offset current scroll offset in content pixels
     * @param viewportSize padded viewport extent along scroll axis
     * @return clearance in pixels, or {@code 0} when none applies
     */
    public static int pinnedHeaderClearanceFor(
            final RecyclerView.LayoutManager layout,
            final PatternPinnedHeader pinned,
            final View child,
            final long offset,
            final int viewportSize) {
        if (pinned == null || child == null) return 0;
        final int position = layout.getPosition(child);
        if (position == pinned.position()) return 0;
        final long visibleEnd = pinned.placedStart(offset) + pinned.extent() - offset;
        return (int) Math.max(0L, Math.min(viewportSize, visibleEnd));
    }

    /**
     * Reveals {@code rect} inside {@code child} while clearing an active pinned header without
     * using any shared mutable {@link Rect}.
     *
     * @param layout owning layout manager
     * @param parent host RecyclerView
     * @param child item child view
     * @param rect rectangle in {@code child}'s coordinates
     * @param immediate {@code true} to jump immediately, {@code false} to smooth scroll
     * @param focusedChildVisible {@code true} to abort if the focused child would be scrolled off
     * @param vertical {@code true} for vertical scrolling
     * @param reverseLayout {@code true} when physical progression is reversed
     * @param clearance positive pinned-header clearance in pixels
     * @return {@code true} if the parent scrolled
     */
    public static boolean requestChildRectangleClearingHeader(
            final RecyclerView.LayoutManager layout,
            final RecyclerView parent,
            final View child,
            final Rect rect,
            final boolean immediate,
            final boolean focusedChildVisible,
            final boolean vertical,
            final boolean reverseLayout,
            final int clearance) {
        final int parentLeft =
                layout.getPaddingLeft() + (!vertical && !reverseLayout ? clearance : 0);
        final int parentTop = layout.getPaddingTop() + (vertical && !reverseLayout ? clearance : 0);
        final int parentRight =
                layout.getWidth()
                        - layout.getPaddingRight()
                        - (!vertical && reverseLayout ? clearance : 0);
        final int parentBottom =
                layout.getHeight()
                        - layout.getPaddingBottom()
                        - (vertical && reverseLayout ? clearance : 0);
        final int childLeft = child.getLeft() + rect.left - child.getScrollX();
        final int childTop = child.getTop() + rect.top - child.getScrollY();
        final int childRight = childLeft + rect.width();
        final int childBottom = childTop + rect.height();
        final int dx =
                vertical ? 0 : rectangleScrollDelta(parentLeft, parentRight, childLeft, childRight);
        final int dy =
                vertical ? rectangleScrollDelta(parentTop, parentBottom, childTop, childBottom) : 0;
        if (dx == 0 && dy == 0) return false;
        if (focusedChildVisible
                && !isFocusedChildVisibleAfterScroll(
                        layout, parent, parentLeft, parentTop, parentRight, parentBottom, dx, dy)) {
            return false;
        }
        if (immediate) parent.scrollBy(dx, dy);
        else parent.smoothScrollBy(dx, dy);
        return true;
    }

    /**
     * Returns whether an offscreen focused child is moving toward the viewport during an
     * incremental scroll step and therefore must not be recycled yet.
     *
     * @param row candidate child view
     * @param focusedChild currently focused direct child of host, or {@code null}
     * @param position adapter position of {@code row}
     * @param engine current measured pattern viewport engine, or {@code null}
     * @param itemCount current item count
     * @param previousOffset scroll offset before the step
     * @param nextOffset scroll offset after the step
     * @param viewportSize padded viewport extent along scroll axis
     * @return {@code true} if {@code row} should stay attached while approaching the viewport
     */
    public static boolean isFocusedCandidateMovingTowardViewport(
            final View row,
            final View focusedChild,
            final int position,
            final PatternViewportEngine engine,
            final int itemCount,
            final long previousOffset,
            final long nextOffset,
            final int viewportSize) {
        if (!row.hasFocus() && row != focusedChild) return false;
        if (position < 0 || position >= itemCount || engine == null) return false;
        final long tileStart = engine.tileStart(position);
        final long tileEnd = engine.tileEnd(position);
        if (nextOffset > previousOffset) return tileStart >= nextOffset + viewportSize;
        if (nextOffset < previousOffset) return tileEnd <= nextOffset;
        return false;
    }

    private static int rectangleScrollDelta(
            final int parentStart, final int parentEnd, final int childStart, final int childEnd) {
        final int offScreenStart = Math.min(0, childStart - parentStart);
        final int offScreenEnd = Math.max(0, childEnd - parentEnd);
        if (offScreenStart != 0) return offScreenStart;
        return Math.min(childStart - parentStart, offScreenEnd);
    }

    private static boolean isFocusedChildVisibleAfterScroll(
            final RecyclerView.LayoutManager layout,
            final RecyclerView parent,
            final int parentLeft,
            final int parentTop,
            final int parentRight,
            final int parentBottom,
            final int dx,
            final int dy) {
        final View focusedChild = parent.getFocusedChild();
        if (focusedChild == null) return false;
        final Rect decor = new Rect();
        layout.getDecoratedBoundsWithMargins(focusedChild, decor);
        return decor.left - dx < parentRight
                && decor.right - dx > parentLeft
                && decor.top - dy < parentBottom
                && decor.bottom - dy > parentTop;
    }
}
