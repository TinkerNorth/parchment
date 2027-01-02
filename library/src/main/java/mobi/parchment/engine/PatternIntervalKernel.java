// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.Nullable;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;

/** Pure-JVM tile bounds, occupied extents, and centered interval tree for one pattern group. */
class PatternIntervalKernel {
    static class GroupGeometrySource {
        final boolean mVertical;
        final int mFixedExtent;
        final int[] mTops;
        final int[] mLefts;
        final int[] mHeights;
        final int[] mWidths;
        final int mWidthUnits;
        final int mHeightUnits;

        GroupGeometrySource(
                final boolean vertical,
                final int fixedExtent,
                final int[] tops,
                final int[] lefts,
                final int[] heights,
                final int[] widths,
                final int widthUnits,
                final int heightUnits) {
            mVertical = vertical;
            mFixedExtent = fixedExtent;
            mTops = tops;
            mLefts = lefts;
            mHeights = heights;
            mWidths = widths;
            mWidthUnits = widthUnits;
            mHeightUnits = heightUnits;
        }
    }

    private static final int ONE_PIXEL = 1;
    private static final int LARGEST_SIZE = SpatialKernel.MAX_MEASURED_SIZE_PX;
    private static final int LAST_PIXEL = LARGEST_SIZE - ONE_PIXEL;

    private static final int FIRST_ROW = 0;
    private static final int FIRST_COLUMN = 0;
    private static final int ONE_ROW = 1;
    private static final int ONE_COLUMN = 1;

    private static final int NO_NODE = -1;
    private static final MeasuredTile[] EMPTY_TILES = new MeasuredTile[0];
    private static final int[] EMPTY_INTS = new int[0];

    private final int mBreadth;
    private final int mSpacing;
    private final float mRatio;
    private final MeasuredTile[] mTiles;
    private final MeasuredTile[] mByStart;
    private final MeasuredTile[] mByEnd;
    private final MeasuredTile[] mCenterByStart;
    private final MeasuredTile[] mCenterByEnd;
    private final int[] mNodeCenter;
    private final int[] mNodeLeft;
    private final int[] mNodeRight;
    private final int[] mNodeMinStart;
    private final int[] mNodeMaxEnd;
    private final int[] mNodeSpanStart;
    private final int[] mNodeSpanEnd;

    PatternIntervalKernel(
            final GroupGeometrySource group,
            final boolean vertical,
            final int breadth,
            final int spacing,
            final float ratio,
            @Nullable final TileExtentLimit limit) {
        this(
                breadth,
                spacing,
                ratio,
                measureTiles(group, vertical, breadth, spacing, ratio, limit),
                false);
    }

    PatternIntervalKernel(
            final int breadth,
            final int spacing,
            final float ratio,
            final MeasuredTile[] tiles,
            final boolean retainViewportOrder) {
        mBreadth = breadth;
        mSpacing = spacing;
        mRatio = ratio;
        mTiles = tiles;
        final int count = mTiles.length;
        if (count == 0) {
            mByStart = EMPTY_TILES;
            mByEnd = EMPTY_TILES;
            mCenterByStart = EMPTY_TILES;
            mCenterByEnd = EMPTY_TILES;
            mNodeCenter = EMPTY_INTS;
            mNodeLeft = EMPTY_INTS;
            mNodeRight = EMPTY_INTS;
            mNodeMinStart = EMPTY_INTS;
            mNodeMaxEnd = EMPTY_INTS;
            mNodeSpanStart = EMPTY_INTS;
            mNodeSpanEnd = EMPTY_INTS;
            return;
        }
        final MeasuredTile[] byStart = mTiles.clone();
        Arrays.sort(byStart, StartOrder.INSTANCE);
        final MeasuredTile[] byEnd = mTiles.clone();
        Arrays.sort(byEnd, EndOrder.INSTANCE);
        mByStart = retainViewportOrder ? byStart : EMPTY_TILES;
        mByEnd = retainViewportOrder ? byEnd : EMPTY_TILES;
        final TreeBuilder builder = new TreeBuilder(byStart, byEnd);
        builder.build(0, count);
        mCenterByStart = builder.mCenterByStart;
        mCenterByEnd = builder.mCenterByEnd;
        final int nodes = builder.mNodeCount;
        mNodeCenter = trim(builder.mNodeCenter, nodes);
        mNodeLeft = trim(builder.mNodeLeft, nodes);
        mNodeRight = trim(builder.mNodeRight, nodes);
        mNodeMinStart = trim(builder.mNodeMinStart, nodes);
        mNodeMaxEnd = trim(builder.mNodeMaxEnd, nodes);
        mNodeSpanStart = trim(builder.mNodeSpanStart, nodes);
        mNodeSpanEnd = trim(builder.mNodeSpanEnd, nodes);
    }

    /**
     * Rejects tiles that cannot be indexed by a nonnegative, signed grid coordinate.
     *
     * @param top first row
     * @param left first column
     * @param height row span
     * @param width column span
     * @return whether a span is empty or a boundary is out of range
     */
    public static boolean isUndrawable(
            final int top, final int left, final int height, final int width) {
        final boolean startsAboveTheFirstRow = top < FIRST_ROW;
        final boolean startsLeftOfTheFirstColumn = left < FIRST_COLUMN;
        final boolean spansLessThanARow = height < ONE_ROW;
        final boolean spansLessThanAColumn = width < ONE_COLUMN;
        final long rowCount = (long) top + height;
        final long columnCount = (long) left + width;
        final boolean spansTooManyRows = rowCount > Integer.MAX_VALUE;
        final boolean spansTooManyColumns = columnCount > Integer.MAX_VALUE;
        return startsAboveTheFirstRow
                || startsLeftOfTheFirstColumn
                || spansLessThanARow
                || spansLessThanAColumn
                || spansTooManyRows
                || spansTooManyColumns;
    }

    /**
     * Measures a contiguous span without including the gap beyond its trailing edge.
     *
     * @param units cross-axis units in the group
     * @param fixedExtent fixed band size in pixels, or zero for ordinary tiles
     * @param breadth available cross-axis pixels
     * @param spacing gap between tiles in pixels
     * @param ratio scroll-axis stretch ratio
     * @param across whether this span is on the cross axis
     * @param start logical start coordinate
     * @param count number of logical units
     * @return nonnegative pixel span
     */
    public static int pixelSpan(
            final int units,
            final int fixedExtent,
            final int breadth,
            final int spacing,
            final float ratio,
            final boolean across,
            final int start,
            final int count) {
        final long end = (long) start + count;
        final int startPixel =
                pixelEdge(units, fixedExtent, breadth, spacing, ratio, across, start, true);
        final int endPixel =
                pixelEdge(units, fixedExtent, breadth, spacing, ratio, across, end, false);
        return Math.max(0, endPixel - startPixel);
    }

    /**
     * Adds the leading gap to a cross-axis offset.
     *
     * @param offset group-local pixel coordinate
     * @param cellSpacing gap in pixels
     * @return spaced offset capped at the largest signed integer
     */
    public static int offsetWithSpacing(final int offset, final int cellSpacing) {
        final long spaced = (long) offset + cellSpacing;
        return (int) Math.min(spaced, Integer.MAX_VALUE);
    }

    /**
     * Maps a logical boundary using the same rounding for measured and virtual groups.
     *
     * @param units cross-axis units in the group
     * @param fixedExtent fixed band size in pixels, or zero for ordinary tiles
     * @param breadth available cross-axis pixels
     * @param cellSpacing gap between tiles in pixels
     * @param ratio scroll-axis stretch ratio
     * @param across whether this edge is on the cross axis
     * @param line logical boundary coordinate
     * @param isStart whether the edge begins a tile
     * @return pixel coordinate of the boundary
     */
    public static int pixelEdge(
            final int units,
            final int fixedExtent,
            final int breadth,
            final int cellSpacing,
            final float ratio,
            final boolean across,
            final long line,
            final boolean isStart) {
        if (units <= 0 || line == 0L) {
            return 0;
        }
        if (fixedExtent > 0) {
            if (!across) {
                return fixedExtent;
            }
            if (line == units) {
                return Math.max(0, breadth);
            }
        }
        final long gapCount = units - 1L;
        final long gaps = gapCount * cellSpacing;
        final long available = breadth - gaps;
        final long wholeUnit = available / units;
        if (across && wholeUnit < ONE_PIXEL) {
            return proportionalEdge(breadth, units, line, isStart);
        }
        final int unit =
                across
                        ? boundedPixel(wholeUnit, false)
                        : scrollUnit(breadth, units, wholeUnit, ratio);
        final long step = (long) unit + cellSpacing;
        final long start = line * step;
        final long position = isStart ? start : start - cellSpacing;
        return boundedPixel(position, isStart);
    }

    private static int scrollUnit(
            final int breadth, final int units, final long wholeUnit, final float ratio) {
        final float breadthUnit = wholeUnit >= ONE_PIXEL ? wholeUnit : (float) breadth / units;
        final long scaled = (long) (breadthUnit * ratio);
        final int size = boundedPixel(scaled, false);
        return Math.max(ONE_PIXEL, size);
    }

    private static int proportionalEdge(
            final int breadth, final int units, final long line, final boolean isStart) {
        final int pixels = Math.max(0, breadth);
        final long numerator = line * pixels;
        final long rounding = isStart ? 0L : units - 1L;
        final long pixel = (numerator + rounding) / units;
        return boundedPixel(pixel, isStart);
    }

    private static int boundedPixel(final long pixel, final boolean isStart) {
        final int limit = isStart ? LAST_PIXEL : LARGEST_SIZE;
        final long nonnegative = Math.max(0L, pixel);
        final long bounded = Math.min(nonnegative, limit);
        return (int) bounded;
    }

    private static MeasuredTile[] measureTiles(
            final GroupGeometrySource group,
            final boolean vertical,
            final int breadth,
            final int spacing,
            final float ratio,
            @Nullable final TileExtentLimit limit) {
        final int count = group.mTops.length;
        final int units = group.mVertical ? group.mWidthUnits : group.mHeightUnits;
        final int fixedExtent = group.mFixedExtent;
        final MeasuredTile[] tiles = new MeasuredTile[count];
        int minimumLeft = vertical ? Integer.MAX_VALUE : 0;
        int minimumTop = vertical ? 0 : Integer.MAX_VALUE;
        int maximumRight = 0;
        int maximumBottom = 0;
        for (int index = 0; index < count; index++) {
            final int itemLeft = group.mLefts[index];
            final int itemTop = group.mTops[index];
            final int itemWidth = group.mWidths[index];
            final int itemHeight = group.mHeights[index];
            final int left =
                    pixelEdge(
                            units, fixedExtent, breadth, spacing, ratio, vertical, itemLeft, true);
            final int top =
                    pixelEdge(
                            units, fixedExtent, breadth, spacing, ratio, !vertical, itemTop, true);
            final int width =
                    pixelSpan(
                            units,
                            fixedExtent,
                            breadth,
                            spacing,
                            ratio,
                            vertical,
                            itemLeft,
                            itemWidth);
            final int height =
                    pixelSpan(
                            units,
                            fixedExtent,
                            breadth,
                            spacing,
                            ratio,
                            !vertical,
                            itemTop,
                            itemHeight);
            final int leftOffset = vertical ? offsetWithSpacing(left, spacing) : left;
            final int topOffset = vertical ? top : offsetWithSpacing(top, spacing);
            minimumLeft = Math.min(minimumLeft, leftOffset);
            minimumTop = Math.min(minimumTop, topOffset);
            maximumRight = Math.max(maximumRight, leftOffset + width);
            maximumBottom = Math.max(maximumBottom, topOffset + height);
            final int occupiedWidth = maximumRight - minimumLeft;
            final int occupiedHeight = maximumBottom - minimumTop;
            final int start = vertical ? top : left;
            final int end = Math.max(start, vertical ? top + height : left + width);
            tiles[index] =
                    new MeasuredTile(
                            index,
                            start,
                            end,
                            left,
                            top,
                            width,
                            height,
                            occupiedWidth,
                            occupiedHeight);
        }
        if (limit != null) {
            fitMainAxis(tiles, vertical, spacing, limit);
        }
        return tiles;
    }

    private static void fitMainAxis(
            final MeasuredTile[] tiles,
            final boolean vertical,
            final int spacing,
            final TileExtentLimit limit) {
        // Scale shared grid edges, including one trailing gap in each pitch. Scaling spans
        // independently would separate adjacent tiles or move overlaps across group boundaries.
        long numerator = 1L;
        long denominator = 1L;
        for (final MeasuredTile tile : tiles) {
            final int breadth = vertical ? tile.mWidth : tile.mHeight;
            final long allowed = (long) limit.maxExtentPx(breadth) + spacing;
            final long requested = (long) tile.mEnd - tile.mStart + spacing;
            if (allowed * denominator < requested * numerator) {
                numerator = allowed;
                denominator = requested;
            }
        }
        if (numerator == denominator) {
            return;
        }
        int occupied = 0;
        for (final MeasuredTile tile : tiles) {
            final int start = (int) (tile.mStart * numerator / denominator);
            final long next = (tile.mEnd + (long) spacing) * numerator / denominator;
            final int end = Math.max(start + ONE_PIXEL, (int) (next - spacing));
            final int extent = end - start;
            occupied = Math.max(occupied, end);
            tiles[tile.mIndex] =
                    new MeasuredTile(
                            tile.mIndex,
                            start,
                            end,
                            vertical ? tile.mLeft : start,
                            vertical ? start : tile.mTop,
                            vertical ? tile.mWidth : extent,
                            vertical ? extent : tile.mHeight,
                            vertical ? tile.mOccupiedWidth : occupied,
                            vertical ? occupied : tile.mOccupiedHeight);
        }
    }

    private static int[] trim(final int[] values, final int length) {
        return length == values.length ? values : Arrays.copyOf(values, length);
    }

    /**
     * Checks whether the measured geometry can be reused.
     *
     * @param breadth cross-axis size in pixels
     * @param spacing gap between tiles in pixels
     * @param ratio scroll-axis stretch ratio
     * @return whether this snapshot uses those measurements
     */
    public final boolean matches(final int breadth, final int spacing, final float ratio) {
        return mBreadth == breadth && mSpacing == spacing && Float.compare(mRatio, ratio) == 0;
    }

    /**
     * Looks up a tile without permuting the original group order.
     *
     * @param index group-local tile index
     * @return immutable tile in adapter order
     */
    public MeasuredTile tile(final int index) {
        return mTiles[index];
    }

    /**
     * Selects tiles that intersect a half-open interval.
     *
     * @param start inclusive local start
     * @param end exclusive local end
     * @param limit number of occupied tiles in adapter order
     * @param visible bit set replaced with the intersecting tile indices
     */
    public final void intersecting(
            final long start, final long end, final int limit, final BitSet visible) {
        visible.clear();
        if (mNodeCenter.length == 0 || limit <= 0 || start >= end) {
            return;
        }
        if (mNodeMaxEnd[0] <= start || mNodeMinStart[0] >= end) {
            return;
        }
        queryIntersecting(0, start, end, limit, visible);
    }

    private void queryIntersecting(
            final int node,
            final long start,
            final long end,
            final int limit,
            final BitSet visible) {
        final int center = mNodeCenter[node];
        final int spanStart = mNodeSpanStart[node];
        final int spanEnd = mNodeSpanEnd[node];
        if (end <= center) {
            for (int index = spanStart; index < spanEnd; index++) {
                final MeasuredTile tile = mCenterByStart[index];
                if (tile.mStart >= end) {
                    break;
                }
                if (tile.mIndex < limit) {
                    visible.set(tile.mIndex);
                }
            }
            final int left = mNodeLeft[node];
            if (left != NO_NODE && mNodeMaxEnd[left] > start && mNodeMinStart[left] < end) {
                queryIntersecting(left, start, end, limit, visible);
            }
        } else if (start >= center) {
            for (int index = spanStart; index < spanEnd; index++) {
                final MeasuredTile tile = mCenterByEnd[index];
                if (tile.mEnd <= start) {
                    break;
                }
                if (tile.mIndex < limit) {
                    visible.set(tile.mIndex);
                }
            }
            final int right = mNodeRight[node];
            if (right != NO_NODE && mNodeMinStart[right] < end && mNodeMaxEnd[right] > start) {
                queryIntersecting(right, start, end, limit, visible);
            }
        } else {
            for (int index = spanStart; index < spanEnd; index++) {
                final MeasuredTile tile = mCenterByStart[index];
                if (tile.mIndex < limit) {
                    visible.set(tile.mIndex);
                }
            }
            final int left = mNodeLeft[node];
            if (left != NO_NODE && mNodeMaxEnd[left] > start) {
                queryIntersecting(left, start, end, limit, visible);
            }
            final int right = mNodeRight[node];
            if (right != NO_NODE && mNodeMinStart[right] < end) {
                queryIntersecting(right, start, end, limit, visible);
            }
        }
    }

    /**
     * Selects visible tiles and finds the nearest viewport changes on either side.
     *
     * @param start leading edge of the group relative to the viewport
     * @param viewportEnd exclusive end of the viewport in pixels
     * @param limit number of occupied tiles in adapter order
     * @param visible bit set replaced with the visible tile indices
     * @return packed inclusive range of group starts preserving the visible set
     */
    protected final long visibleBounds(
            final int start, final int viewportEnd, final int limit, final BitSet visible) {
        visible.clear();
        if (mNodeCenter.length == 0 || limit <= 0 || viewportEnd <= 0) {
            return packBounds(Integer.MIN_VALUE, Integer.MAX_VALUE);
        }
        final long left = -(long) start;
        final long right = (long) viewportEnd - start;
        int minimumStart = Integer.MIN_VALUE;
        int maximumStart = Integer.MAX_VALUE;

        final int nextIndex = firstStartingAtOrAfter(right);
        if (nextIndex < mByStart.length) {
            final int nextStart = clampInt((long) viewportEnd - mByStart[nextIndex].mStart);
            minimumStart = Math.max(minimumStart, nextStart);
        }
        final int prevIndex = lastEndingAtOrBefore(left);
        if (prevIndex >= 0) {
            maximumStart = Math.min(maximumStart, clampInt(-(long) mByEnd[prevIndex].mEnd));
        }

        final long bounds = packBounds(minimumStart, maximumStart);
        if (mNodeMaxEnd[0] <= left || mNodeMinStart[0] >= right) {
            return bounds;
        }
        return queryVisible(0, left, right, viewportEnd, limit, visible, bounds);
    }

    private long queryVisible(
            final int node,
            final long left,
            final long right,
            final int viewportEnd,
            final int limit,
            final BitSet visible,
            final long bounds) {
        int minimumStart = unpackMin(bounds);
        int maximumStart = unpackMax(bounds);
        final int center = mNodeCenter[node];
        final int spanStart = mNodeSpanStart[node];
        final int spanEnd = mNodeSpanEnd[node];
        if (right <= center) {
            for (int index = spanStart; index < spanEnd; index++) {
                final MeasuredTile tile = mCenterByStart[index];
                if (tile.mStart >= right) break;
                if (tile.mIndex < limit) {
                    visible.set(tile.mIndex);
                    final int tileMin = clampInt(1L - tile.mEnd);
                    final int tileMax = clampInt((long) viewportEnd - tile.mStart - 1L);
                    minimumStart = Math.max(minimumStart, tileMin);
                    maximumStart = Math.min(maximumStart, tileMax);
                }
            }
            final int leftChild = mNodeLeft[node];
            if (leftChild != NO_NODE
                    && mNodeMaxEnd[leftChild] > left
                    && mNodeMinStart[leftChild] < right) {
                return queryVisible(
                        leftChild,
                        left,
                        right,
                        viewportEnd,
                        limit,
                        visible,
                        packBounds(minimumStart, maximumStart));
            }
            return packBounds(minimumStart, maximumStart);
        }
        if (left >= center) {
            for (int index = spanStart; index < spanEnd; index++) {
                final MeasuredTile tile = mCenterByEnd[index];
                if (tile.mEnd <= left) break;
                if (tile.mIndex < limit) {
                    visible.set(tile.mIndex);
                    final int tileMin = clampInt(1L - tile.mEnd);
                    final int tileMax = clampInt((long) viewportEnd - tile.mStart - 1L);
                    minimumStart = Math.max(minimumStart, tileMin);
                    maximumStart = Math.min(maximumStart, tileMax);
                }
            }
            final int rightChild = mNodeRight[node];
            if (rightChild != NO_NODE
                    && mNodeMinStart[rightChild] < right
                    && mNodeMaxEnd[rightChild] > left) {
                return queryVisible(
                        rightChild,
                        left,
                        right,
                        viewportEnd,
                        limit,
                        visible,
                        packBounds(minimumStart, maximumStart));
            }
            return packBounds(minimumStart, maximumStart);
        }
        for (int index = spanStart; index < spanEnd; index++) {
            final MeasuredTile tile = mCenterByStart[index];
            if (tile.mIndex < limit) {
                visible.set(tile.mIndex);
                final int tileMin = clampInt(1L - tile.mEnd);
                final int tileMax = clampInt((long) viewportEnd - tile.mStart - 1L);
                minimumStart = Math.max(minimumStart, tileMin);
                maximumStart = Math.min(maximumStart, tileMax);
            }
        }
        long updated = packBounds(minimumStart, maximumStart);
        final int leftChild = mNodeLeft[node];
        if (leftChild != NO_NODE && mNodeMaxEnd[leftChild] > left) {
            updated = queryVisible(leftChild, left, right, viewportEnd, limit, visible, updated);
        }
        final int rightChild = mNodeRight[node];
        if (rightChild != NO_NODE && mNodeMinStart[rightChild] < right) {
            updated = queryVisible(rightChild, left, right, viewportEnd, limit, visible, updated);
        }
        return updated;
    }

    /**
     * Measures interval query work without instrumenting the hot path.
     *
     * @param start inclusive local start
     * @param end exclusive local end
     * @return nodes and centered intervals examined for the query
     */
    public final int countQueryVisits(final long start, final long end) {
        if (mNodeCenter.length == 0 || start >= end) return 0;
        if (mNodeMaxEnd[0] <= start || mNodeMinStart[0] >= end) return 1;
        return countVisits(0, start, end);
    }

    private int countVisits(final int node, final long start, final long end) {
        int visits = 1;
        final int center = mNodeCenter[node];
        final int spanStart = mNodeSpanStart[node];
        final int spanEnd = mNodeSpanEnd[node];
        if (end <= center) {
            for (int index = spanStart; index < spanEnd; index++) {
                visits++;
                if (mCenterByStart[index].mStart >= end) break;
            }
            final int left = mNodeLeft[node];
            if (left != NO_NODE && mNodeMaxEnd[left] > start && mNodeMinStart[left] < end) {
                visits += countVisits(left, start, end);
            }
        } else if (start >= center) {
            for (int index = spanStart; index < spanEnd; index++) {
                visits++;
                if (mCenterByEnd[index].mEnd <= start) break;
            }
            final int right = mNodeRight[node];
            if (right != NO_NODE && mNodeMinStart[right] < end && mNodeMaxEnd[right] > start) {
                visits += countVisits(right, start, end);
            }
        } else {
            visits += spanEnd - spanStart;
            final int left = mNodeLeft[node];
            if (left != NO_NODE && mNodeMaxEnd[left] > start) {
                visits += countVisits(left, start, end);
            }
            final int right = mNodeRight[node];
            if (right != NO_NODE && mNodeMinStart[right] < end) {
                visits += countVisits(right, start, end);
            }
        }
        return visits;
    }

    /**
     * Measures the height of the centered interval tree.
     *
     * @return longest root-to-leaf path in nodes, or zero for an empty tree
     */
    public final int treeDepth() {
        return mNodeCenter.length == 0 ? 0 : subtreeDepth(0);
    }

    private int subtreeDepth(final int node) {
        if (node == NO_NODE) return 0;
        return 1 + Math.max(subtreeDepth(mNodeLeft[node]), subtreeDepth(mNodeRight[node]));
    }

    private int firstStartingAtOrAfter(final long right) {
        int low = 0;
        int high = mByStart.length;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (mByStart[mid].mStart < right) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    private int lastEndingAtOrBefore(final long left) {
        int low = 0;
        int high = mByEnd.length;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (mByEnd[mid].mEnd <= left) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low - 1;
    }

    private static int clampInt(final long value) {
        if (value <= Integer.MIN_VALUE) return Integer.MIN_VALUE;
        if (value >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
        return (int) value;
    }

    private static long packBounds(final int minimumStart, final int maximumStart) {
        return ((long) minimumStart << 32) | (maximumStart & 0xFFFFFFFFL);
    }

    /**
     * Reads the lower limit of a cached viewport.
     *
     * @param bounds packed viewport bounds
     * @return earliest reusable group start
     */
    protected static int unpackMin(final long bounds) {
        return (int) (bounds >> 32);
    }

    /**
     * Reads the upper limit of a cached viewport.
     *
     * @param bounds packed viewport bounds
     * @return latest reusable group start
     */
    protected static int unpackMax(final long bounds) {
        return (int) bounds;
    }

    private static final class StartOrder implements Comparator<MeasuredTile> {
        static final StartOrder INSTANCE = new StartOrder();

        private StartOrder() {}

        @Override
        public int compare(final MeasuredTile first, final MeasuredTile second) {
            return Integer.compare(first.mStart, second.mStart);
        }
    }

    private static final class EndOrder implements Comparator<MeasuredTile> {
        static final EndOrder INSTANCE = new EndOrder();

        private EndOrder() {}

        @Override
        public int compare(final MeasuredTile first, final MeasuredTile second) {
            return Integer.compare(first.mEnd, second.mEnd);
        }
    }

    private static final class TreeBuilder {
        private final MeasuredTile[] mWorkByStart;
        private final MeasuredTile[] mWorkByEnd;
        private final MeasuredTile[] mScratch;
        final MeasuredTile[] mCenterByStart;
        final MeasuredTile[] mCenterByEnd;
        final int[] mNodeCenter;
        final int[] mNodeLeft;
        final int[] mNodeRight;
        final int[] mNodeMinStart;
        final int[] mNodeMaxEnd;
        final int[] mNodeSpanStart;
        final int[] mNodeSpanEnd;
        int mNodeCount;
        private int mSpanCursor;

        private TreeBuilder(final MeasuredTile[] byStart, final MeasuredTile[] byEndAsc) {
            final int count = byStart.length;
            mWorkByStart = byStart.clone();
            mWorkByEnd = new MeasuredTile[count];
            for (int index = 0; index < count; index++) {
                mWorkByEnd[index] = byEndAsc[count - 1 - index];
            }
            mScratch = new MeasuredTile[count];
            mCenterByStart = new MeasuredTile[count];
            mCenterByEnd = new MeasuredTile[count];
            mNodeCenter = new int[count];
            mNodeLeft = new int[count];
            mNodeRight = new int[count];
            mNodeMinStart = new int[count];
            mNodeMaxEnd = new int[count];
            mNodeSpanStart = new int[count];
            mNodeSpanEnd = new int[count];
        }

        int build(final int from, final int to) {
            if (from >= to) {
                return NO_NODE;
            }
            final int node = mNodeCount++;
            final int center = medianEndpoint(mWorkByStart, mWorkByEnd, from, to);
            final int spanStart = mSpanCursor;
            int leftEnd = from;
            int centerCursor = spanStart;
            int rightCount = 0;
            for (int index = from; index < to; index++) {
                final MeasuredTile tile = mWorkByStart[index];
                if (tile.mEnd < center) {
                    mWorkByStart[leftEnd++] = tile;
                } else if (tile.mStart > center) {
                    mScratch[rightCount++] = tile;
                } else {
                    mCenterByStart[centerCursor++] = tile;
                }
            }
            System.arraycopy(mScratch, 0, mWorkByStart, leftEnd, rightCount);

            int leftEndByEnd = from;
            int centerEndCursor = spanStart;
            int rightEndCount = 0;
            for (int index = from; index < to; index++) {
                final MeasuredTile tile = mWorkByEnd[index];
                if (tile.mEnd < center) {
                    mWorkByEnd[leftEndByEnd++] = tile;
                } else if (tile.mStart > center) {
                    mScratch[rightEndCount++] = tile;
                } else {
                    mCenterByEnd[centerEndCursor++] = tile;
                }
            }
            System.arraycopy(mScratch, 0, mWorkByEnd, leftEndByEnd, rightEndCount);

            final int spanEnd = centerCursor;
            mSpanCursor = spanEnd;
            mNodeCenter[node] = center;
            mNodeSpanStart[node] = spanStart;
            mNodeSpanEnd[node] = spanEnd;

            final int leftChild = build(from, leftEnd);
            final int rightChild = build(leftEnd, leftEnd + rightCount);
            mNodeLeft[node] = leftChild;
            mNodeRight[node] = rightChild;

            int minStart = mCenterByStart[spanStart].mStart;
            int maxEnd = mCenterByEnd[spanStart].mEnd;
            if (leftChild != NO_NODE) {
                minStart = Math.min(minStart, mNodeMinStart[leftChild]);
                maxEnd = Math.max(maxEnd, mNodeMaxEnd[leftChild]);
            }
            if (rightChild != NO_NODE) {
                minStart = Math.min(minStart, mNodeMinStart[rightChild]);
                maxEnd = Math.max(maxEnd, mNodeMaxEnd[rightChild]);
            }
            mNodeMinStart[node] = minStart;
            mNodeMaxEnd[node] = maxEnd;
            return node;
        }

        private static int medianEndpoint(
                final MeasuredTile[] byStart,
                final MeasuredTile[] byEndDesc,
                final int from,
                final int to) {
            final int count = to - from;
            int low = 0;
            int high = count;
            while (low < high) {
                final int mid = (low + high) >>> 1;
                if (byEndDesc[from + mid].mEnd <= byStart[from + mid].mStart) {
                    high = mid;
                } else {
                    low = mid + 1;
                }
            }
            if (low == 0) {
                return byEndDesc[from].mEnd;
            }
            if (low == count) {
                return byStart[to - 1].mStart;
            }
            return Math.max(byStart[from + low - 1].mStart, byEndDesc[from + low].mEnd);
        }
    }

    public static class MeasuredTile {
        public final int mIndex;
        public final int mStart;
        public final int mEnd;
        public final int mLeft;
        public final int mTop;
        public final int mWidth;
        public final int mHeight;
        public final int mOccupiedWidth;
        public final int mOccupiedHeight;

        public MeasuredTile(
                final int index,
                final int start,
                final int end,
                final int left,
                final int top,
                final int width,
                final int height,
                final int occupiedWidth,
                final int occupiedHeight) {
            mIndex = index;
            mStart = start;
            mEnd = end;
            mLeft = left;
            mTop = top;
            mWidth = width;
            mHeight = height;
            mOccupiedWidth = occupiedWidth;
            mOccupiedHeight = occupiedHeight;
        }
    }
}
