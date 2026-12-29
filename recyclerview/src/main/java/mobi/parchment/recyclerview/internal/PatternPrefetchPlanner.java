// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import androidx.annotation.RestrictTo;
import androidx.recyclerview.widget.RecyclerView;
import mobi.parchment.engine.PatternViewportEngine;

/**
 * Initial and adjacent prefetch + upcoming-media position planner backed directly by {@link
 * PatternViewportEngine} and {@link PatternGroupUnits}.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternPrefetchPlanner {

    /** Resolves grid-unit definitions for a given pattern group ordinal. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface GroupUnitsProvider {
        /**
         * Returns grid-unit tile metadata for {@code group}.
         *
         * @param group pattern group ordinal
         * @return tile metadata for {@code group}
         */
        PatternGroupUnits unitsForGroup(int group);
    }

    private PatternPrefetchPlanner() {}

    /**
     * Collects initial prefetch positions for a cold or pending-jump layout pass.
     *
     * @param itemCount adapter item count
     * @param pendingTarget explicit pending jump or restored tile, or {@link
     *     RecyclerView#NO_POSITION}
     * @param initialAnchor {@code true} before the first committed layout
     * @param stackFromEnd {@code true} when stacking from the trailing end
     * @param anchor current anchor adapter position
     * @param vertical {@code true} for vertical scrolling
     * @param engine measured or unmeasured engine for {@code itemCount}, or {@code null} when
     *     section snapshot could not complete
     * @param unitsProvider group-unit provider matching {@code engine}
     * @param registry RecyclerView prefetch registry
     */
    public static void collectInitial(
            final int itemCount,
            final int pendingTarget,
            final boolean initialAnchor,
            final boolean stackFromEnd,
            final int anchor,
            final boolean vertical,
            final PatternViewportEngine engine,
            final GroupUnitsProvider unitsProvider,
            final RecyclerView.LayoutManager.LayoutPrefetchRegistry registry) {
        if (itemCount <= 0) return;
        if (pendingTarget != RecyclerView.NO_POSITION) {
            registry.addPosition(Math.min(itemCount - 1, pendingTarget), 0);
            return;
        }
        if (engine == null) return;
        if (initialAnchor && stackFromEnd) {
            registry.addPosition(itemCount - 1, 0);
            return;
        }
        final int group = engine.groupForPosition(Math.min(itemCount - 1, anchor));
        if (group < 0) return;
        final int first = engine.firstPositionInGroup(group);
        final PatternGroupUnits units = unitsProvider.unitsForGroup(group);
        final int leading = units.firstGridGroupPosition(engine.itemCountInGroup(group));
        if (leading < 0) return;
        final int previous = units.firstGridGroupPosition(leading);
        if (previous >= 0
                && units.startLine(previous, vertical) == units.startLine(leading, vertical)) {
            registry.addPosition(first + previous, 0);
        }
        registry.addPosition(first + leading, 0);
    }

    /**
     * Collects up to two nearest unbound tiles ahead of the viewport edge along the scroll
     * direction using {@link PatternViewportEngine#queryVisible(long, int)}.
     *
     * @param layout owning layout manager used to skip already-attached tiles
     * @param engine committed pattern viewport engine
     * @param distance signed scroll delta along the scroll axis
     * @param vertical {@code true} for vertical scrolling
     * @param reverseLayout {@code true} when physical progression is reversed
     * @param offset current scroll offset in content pixels
     * @param content total content extent in pixels
     * @param viewportSize padded viewport extent along the scroll axis
     * @param registry destination prefetch registry
     */
    public static void collectAdjacent(
            final RecyclerView.LayoutManager layout,
            final PatternViewportEngine engine,
            final int distance,
            final boolean vertical,
            final boolean reverseLayout,
            final long offset,
            final long content,
            final int viewportSize,
            final RecyclerView.LayoutManager.LayoutPrefetchRegistry registry) {
        if (engine == null || distance == 0 || viewportSize <= 0) return;
        final boolean forward = reverseLayout ? distance < 0 : distance > 0;
        final long edge = forward ? offset + viewportSize : offset;
        final long low = forward ? edge : Math.max(0L, edge - viewportSize);
        final long high = forward ? Math.min(content, edge + viewportSize) : edge;
        if (low >= high) return;
        final long span = high - low;
        final int queryExtent = (int) Math.min(Integer.MAX_VALUE, span);
        final int count = engine.queryVisible(low, queryExtent);
        if (count == 0) return;

        if (forward) {
            int slot = 0;
            while (slot < count) {
                final int group = engine.groupForPosition(engine.visiblePosition(slot));
                int groupEnd = slot + 1;
                while (groupEnd < count
                        && engine.groupForPosition(engine.visiblePosition(groupEnd)) == group) {
                    groupEnd++;
                }
                if (registerNearestInGroup(
                        layout, engine, slot, groupEnd, span, vertical, true, registry)) {
                    return;
                }
                slot = groupEnd;
            }
        } else {
            int groupEnd = count;
            while (groupEnd > 0) {
                final int group = engine.groupForPosition(engine.visiblePosition(groupEnd - 1));
                int groupStart = groupEnd - 1;
                while (groupStart > 0
                        && engine.groupForPosition(engine.visiblePosition(groupStart - 1))
                                == group) {
                    groupStart--;
                }
                if (registerNearestInGroup(
                        layout, engine, groupStart, groupEnd, span, vertical, false, registry)) {
                    return;
                }
                groupEnd = groupStart;
            }
        }
    }

    private static boolean registerNearestInGroup(
            final RecyclerView.LayoutManager layout,
            final PatternViewportEngine engine,
            final int startSlot,
            final int endSlot,
            final long span,
            final boolean vertical,
            final boolean forward,
            final RecyclerView.LayoutManager.LayoutPrefetchRegistry registry) {
        long nearest = Long.MAX_VALUE;
        int candidate = RecyclerView.NO_POSITION;
        int neighbor = RecyclerView.NO_POSITION;
        for (int slot = startSlot; slot < endSlot; slot++) {
            final int mainEdge = engine.visibleMainEdge(slot);
            final long gap;
            if (forward) {
                gap = mainEdge;
            } else {
                final int extent =
                        vertical ? engine.visibleHeight(slot) : engine.visibleWidth(slot);
                gap = span - ((long) mainEdge + extent);
            }
            if (gap < 0L || gap > nearest) continue;
            if (gap == nearest && neighbor != RecyclerView.NO_POSITION) continue;
            final int position = engine.visiblePosition(slot);
            if (layout.findViewByPosition(position) != null) continue;
            if (gap < nearest) {
                nearest = gap;
                candidate = position;
                neighbor = RecyclerView.NO_POSITION;
            } else if (neighbor == RecyclerView.NO_POSITION) {
                neighbor = position;
            }
        }
        if (candidate == RecyclerView.NO_POSITION) return false;
        registry.addPosition(candidate, (int) nearest);
        if (neighbor != RecyclerView.NO_POSITION) registry.addPosition(neighbor, (int) nearest);
        return true;
    }
}
