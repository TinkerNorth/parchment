// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import androidx.annotation.RestrictTo;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.engine.PatternViewportEngine;

/**
 * Pure-JVM grid-unit tile metadata and reusable visible-slice snapshot buffer for {@link
 * PatternViewportEngine}.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternGroupUnits {
    private final int[] mTops;
    private final int[] mLefts;
    private final int[] mHeights;
    private final int[] mWidths;
    private final int[] mFirstPositions;

    private PatternGroupUnits(
            final int[] tops,
            final int[] lefts,
            final int[] heights,
            final int[] widths,
            final int[] firstPositions) {
        mTops = tops;
        mLefts = lefts;
        mHeights = heights;
        mWidths = widths;
        mFirstPositions = firstPositions;
    }

    /**
     * Builds immutable grid-unit metadata from a non-empty list of drawable {@link
     * PatternViewportEngine.TileSpec} tiles.
     *
     * @param vertical {@code true} for vertical scrolling, {@code false} for horizontal
     * @param tiles ordered tile specifications
     * @return immutable {@link PatternGroupUnits}
     */
    public static PatternGroupUnits of(
            final boolean vertical, final List<PatternViewportEngine.TileSpec> tiles) {
        final int count = tiles.size();
        final int[] tops = new int[count];
        final int[] lefts = new int[count];
        final int[] heights = new int[count];
        final int[] widths = new int[count];
        final int[] firstPositions = new int[count];
        int firstCount = 0;
        int firstStart = Integer.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            final PatternViewportEngine.TileSpec tile = tiles.get(i);
            final int top = tile.top();
            final int left = tile.left();
            tops[i] = top;
            lefts[i] = left;
            heights[i] = tile.height();
            widths[i] = tile.width();
            final int start = vertical ? top : left;
            if (i == 0 || start <= firstStart) {
                firstPositions[firstCount++] = i;
                firstStart = start;
            }
        }
        return new PatternGroupUnits(
                tops, lefts, heights, widths, Arrays.copyOf(firstPositions, firstCount));
    }

    /**
     * Builds grid-unit metadata for a full-breadth header or footer band.
     *
     * @param vertical {@code true} for vertical scrolling, {@code false} for horizontal
     * @param breadthUnits cross-axis span in grid units
     * @return immutable band {@link PatternGroupUnits}
     */
    public static PatternGroupUnits fullBand(final boolean vertical, final int breadthUnits) {
        final int span = Math.max(1, breadthUnits);
        return new PatternGroupUnits(
                new int[] {0},
                new int[] {0},
                new int[] {vertical ? 1 : span},
                new int[] {vertical ? span : 1},
                new int[] {0});
    }

    /**
     * Builds grid-unit metadata for an equal-lane grid band.
     *
     * @param vertical {@code true} for vertical scrolling, {@code false} for horizontal
     * @param occupied number of occupied lanes in the group
     * @return immutable equal-lane {@link PatternGroupUnits}
     */
    public static PatternGroupUnits equalLanes(final boolean vertical, final int occupied) {
        final int count = Math.max(1, occupied);
        final int[] tops = new int[count];
        final int[] lefts = new int[count];
        final int[] heights = new int[count];
        final int[] widths = new int[count];
        final int[] firstPositions = new int[count];
        for (int lane = 0; lane < count; lane++) {
            tops[lane] = vertical ? 0 : lane;
            lefts[lane] = vertical ? lane : 0;
            heights[lane] = 1;
            widths[lane] = 1;
            firstPositions[lane] = lane;
        }
        return new PatternGroupUnits(tops, lefts, heights, widths, firstPositions);
    }

    /**
     * Returns the tile row origin in grid units.
     *
     * @param tileIndex zero-based tile index within the group
     * @return row origin in grid units
     */
    public int top(final int tileIndex) {
        return mTops[tileIndex];
    }

    /**
     * Returns the tile column origin in grid units.
     *
     * @param tileIndex zero-based tile index within the group
     * @return column origin in grid units
     */
    public int left(final int tileIndex) {
        return mLefts[tileIndex];
    }

    /**
     * Returns the tile row span in grid units.
     *
     * @param tileIndex zero-based tile index within the group
     * @return row span in grid units
     */
    public int height(final int tileIndex) {
        return mHeights[tileIndex];
    }

    /**
     * Returns the tile column span in grid units.
     *
     * @param tileIndex zero-based tile index within the group
     * @return column span in grid units
     */
    public int width(final int tileIndex) {
        return mWidths[tileIndex];
    }

    /**
     * Returns the leading scroll-axis grid line of {@code tileIndex}.
     *
     * @param tileIndex zero-based tile index within the group
     * @param vertical {@code true} for vertical scrolling, {@code false} for horizontal
     * @return leading grid line
     */
    public int startLine(final int tileIndex, final boolean vertical) {
        return vertical ? mTops[tileIndex] : mLefts[tileIndex];
    }

    /**
     * Returns the index of the leading tile among the first {@code limit} items in this group.
     *
     * @param limit exclusive upper tile count
     * @return leading tile index, or {@code -1} when none exists
     */
    public int firstGridGroupPosition(final int limit) {
        for (int index = mFirstPositions.length - 1; index >= 0; index--) {
            final int position = mFirstPositions[index];
            if (position < limit) return position;
        }
        return -1;
    }

    /**
     * Reusable zero-steady-state-allocation snapshot of visible tiles returned by {@link
     * PatternViewportEngine#queryVisible(long, int)}, insulating layout passes from re-entrant
     * engine queries during child binding or attach callbacks.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class VisibleSlice {
        private static final int INITIAL_CAPACITY = 16;

        private int[] mPositions = new int[INITIAL_CAPACITY];
        private int[] mWidths = new int[INITIAL_CAPACITY];
        private int[] mHeights = new int[INITIAL_CAPACITY];
        private int[] mMainEdges = new int[INITIAL_CAPACITY];
        private int[] mCrossEdges = new int[INITIAL_CAPACITY];
        private boolean[] mPinnedHeading = new boolean[INITIAL_CAPACITY];
        private int mCount;

        /** Creates an empty reusable visible-tile slice. */
        public VisibleSlice() {}

        /**
         * Queries {@code engine} for all tiles intersecting {@code [windowStart, windowEnd)} and
         * snapshots them relative to {@code scrollOffset}.
         *
         * @param engine measured pattern viewport engine
         * @param windowStart inclusive leading content pixel of the query window
         * @param windowEnd exclusive trailing content pixel of the query window
         * @param scrollOffset current layout scroll offset in content pixels
         * @return number of tiles captured into this slice
         */
        public int capture(
                final PatternViewportEngine engine,
                final long windowStart,
                final long windowEnd,
                final long scrollOffset) {
            mCount = 0;
            if (engine == null || windowEnd <= windowStart) return 0;
            final int queryExtent = (int) Math.min(Integer.MAX_VALUE, windowEnd - windowStart);
            final int count = engine.queryVisible(windowStart, queryExtent);
            if (count == 0) return 0;
            ensureCapacity(count);
            final long windowDelta = windowStart - scrollOffset;
            final boolean hasPinned = engine.hasPinnedHeaders();
            for (int slot = 0; slot < count; slot++) {
                final int position = engine.visiblePosition(slot);
                mPositions[slot] = position;
                mWidths[slot] = engine.visibleWidth(slot);
                mHeights[slot] = engine.visibleHeight(slot);
                mMainEdges[slot] = (int) ((long) engine.visibleMainEdge(slot) + windowDelta);
                mCrossEdges[slot] = engine.visibleCrossEdge(slot);
                mPinnedHeading[slot] =
                        hasPinned && engine.isPinnedHeaderGroup(engine.groupForPosition(position));
            }
            mCount = count;
            return count;
        }

        /**
         * Returns the number of captured visible tiles.
         *
         * @return captured tile count
         */
        public int count() {
            return mCount;
        }

        /**
         * Returns the adapter position for {@code slot}.
         *
         * @param slot zero-based slot index
         * @return adapter position
         */
        public int position(final int slot) {
            return mPositions[slot];
        }

        /**
         * Returns the pixel width for {@code slot}.
         *
         * @param slot zero-based slot index
         * @return pixel width
         */
        public int width(final int slot) {
            return mWidths[slot];
        }

        /**
         * Returns the pixel height for {@code slot}.
         *
         * @param slot zero-based slot index
         * @return pixel height
         */
        public int height(final int slot) {
            return mHeights[slot];
        }

        /**
         * Returns the scroll-axis coordinate relative to {@code scrollOffset} for {@code slot}.
         *
         * @param slot zero-based slot index
         * @return scroll-axis pixel offset relative to the viewport leading edge
         */
        public int mainEdge(final int slot) {
            return mMainEdges[slot];
        }

        /**
         * Returns the cross-axis pixel coordinate for {@code slot}.
         *
         * @param slot zero-based slot index
         * @return cross-axis pixel offset from padded cross-axis start
         */
        public int crossEdge(final int slot) {
            return mCrossEdges[slot];
        }

        /**
         * Returns whether {@code slot} belongs to a pinned-header group.
         *
         * @param slot zero-based slot index
         * @return {@code true} if pinned-header tile
         */
        public boolean isPinnedHeading(final int slot) {
            return mPinnedHeading[slot];
        }

        private void ensureCapacity(final int required) {
            if (required <= mPositions.length) return;
            final int next = Math.max(required, mPositions.length << 1);
            mPositions = Arrays.copyOf(mPositions, next);
            mWidths = Arrays.copyOf(mWidths, next);
            mHeights = Arrays.copyOf(mHeights, next);
            mMainEdges = Arrays.copyOf(mMainEdges, next);
            mCrossEdges = Arrays.copyOf(mCrossEdges, next);
            mPinnedHeading = Arrays.copyOf(mPinnedHeading, next);
        }
    }
}
