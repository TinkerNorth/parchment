// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.view.ViewGroup;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;

/** Tile bounds, occupied extents, and centered interval tree for one measured pattern. */
final class PatternGeometry {
    private static final int NO_NODE = -1;
    private static final Tile[] EMPTY_TILES = new Tile[0];
    private static final int[] EMPTY_INTS = new int[0];

    private final int mBreadth;
    private final int mSpacing;
    private final float mRatio;
    private final Tile[] mTiles;
    private final Tile[] mByStart;
    private final Tile[] mByEnd;
    private final Tile[] mCenterByStart;
    private final Tile[] mCenterByEnd;
    private final int[] mNodeCenter;
    private final int[] mNodeLeft;
    private final int[] mNodeRight;
    private final int[] mNodeMinStart;
    private final int[] mNodeMaxEnd;
    private final int[] mNodeSpanStart;
    private final int[] mNodeSpanEnd;

    PatternGeometry(
            final GridPatternGroupDefinition definition,
            final ViewGroup viewport,
            final boolean vertical,
            final int breadth,
            final int spacing,
            final float ratio) {
        this(
                breadth,
                spacing,
                ratio,
                measureTiles(definition, viewport, vertical, breadth, spacing, ratio));
    }

    PatternGeometry(final int[] starts, final int[] ends) {
        this(0, 0, 0f, intervalTiles(starts, ends));
    }

    private PatternGeometry(
            final int breadth, final int spacing, final float ratio, final Tile[] tiles) {
        mBreadth = breadth;
        mSpacing = spacing;
        mRatio = ratio;
        mTiles = tiles;
        final int count = tiles.length;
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
        mByStart = tiles.clone();
        Arrays.sort(mByStart, StartOrder.INSTANCE);
        mByEnd = tiles.clone();
        Arrays.sort(mByEnd, EndOrder.INSTANCE);
        final TreeBuilder builder = new TreeBuilder(mByStart, mByEnd);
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

    private static Tile[] measureTiles(
            final GridPatternGroupDefinition definition,
            final ViewGroup viewport,
            final boolean vertical,
            final int breadth,
            final int spacing,
            final float ratio) {
        final Tile[] tiles = new Tile[definition.getNumberOfItems()];
        int minimumLeft = vertical ? Integer.MAX_VALUE : 0;
        int minimumTop = vertical ? 0 : Integer.MAX_VALUE;
        int maximumRight = 0;
        int maximumBottom = 0;
        for (int index = 0; index < tiles.length; index++) {
            final GridPatternItemDefinition item = definition.itemAt(index);
            final int left =
                    definition.pixelStart(breadth, spacing, ratio, vertical, item.getLeft());
            final int top =
                    definition.pixelStart(breadth, spacing, ratio, !vertical, item.getTop());
            final int width;
            final int height;
            final int leftOffset;
            final int topOffset;
            if (viewport == null) {
                width =
                        definition.pixelSpan(
                                breadth, spacing, ratio, vertical, item.getLeft(), item.getWidth());
                height =
                        definition.pixelSpan(
                                breadth,
                                spacing,
                                ratio,
                                !vertical,
                                item.getTop(),
                                item.getHeight());
                leftOffset =
                        vertical
                                ? GridPatternGroupDefinition.offsetWithSpacing(left, spacing)
                                : left;
                topOffset =
                        vertical ? top : GridPatternGroupDefinition.offsetWithSpacing(top, spacing);
            } else {
                width = definition.getItemWidth(viewport, spacing, ratio, index);
                height = definition.getItemHeight(viewport, spacing, ratio, index);
                leftOffset = definition.getLeftOffset(viewport, spacing, ratio, index);
                topOffset = definition.getTopOffset(viewport, spacing, ratio, index);
            }
            minimumLeft = Math.min(minimumLeft, leftOffset);
            minimumTop = Math.min(minimumTop, topOffset);
            maximumRight = Math.max(maximumRight, leftOffset + width);
            maximumBottom = Math.max(maximumBottom, topOffset + height);
            final int occupiedWidth = maximumRight - minimumLeft;
            final int occupiedHeight = maximumBottom - minimumTop;
            final int start = vertical ? top : left;
            final int end = Math.max(start, vertical ? top + height : left + width);
            tiles[index] =
                    new Tile(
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
        return tiles;
    }

    private static Tile[] intervalTiles(final int[] starts, final int[] ends) {
        if (starts.length != ends.length) {
            throw new IllegalArgumentException("Mismatched interval arrays");
        }
        final Tile[] tiles = new Tile[starts.length];
        for (int index = 0; index < starts.length; index++) {
            final int start = starts[index];
            final int end = ends[index];
            if (start > end) {
                throw new IllegalArgumentException("Inverted interval at index " + index);
            }
            tiles[index] = new Tile(index, start, end, 0, start, 0, 0, 0, 0);
        }
        return tiles;
    }

    private static int[] trim(final int[] values, final int length) {
        return length == values.length ? values : Arrays.copyOf(values, length);
    }

    void intersecting(final long start, final long end, final int limit, final BitSet visible) {
        visible.clear();
        if (mNodeCenter.length == 0 || limit <= 0 || start >= end) return;
        if (mNodeMaxEnd[0] <= start || mNodeMinStart[0] >= end) return;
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
                final Tile tile = mCenterByStart[index];
                if (tile.mStart >= end) break;
                if (tile.mIndex < limit) visible.set(tile.mIndex);
            }
            final int left = mNodeLeft[node];
            if (left != NO_NODE && mNodeMaxEnd[left] > start && mNodeMinStart[left] < end) {
                queryIntersecting(left, start, end, limit, visible);
            }
        } else if (start >= center) {
            for (int index = spanStart; index < spanEnd; index++) {
                final Tile tile = mCenterByEnd[index];
                if (tile.mEnd <= start) break;
                if (tile.mIndex < limit) visible.set(tile.mIndex);
            }
            final int right = mNodeRight[node];
            if (right != NO_NODE && mNodeMinStart[right] < end && mNodeMaxEnd[right] > start) {
                queryIntersecting(right, start, end, limit, visible);
            }
        } else {
            for (int index = spanStart; index < spanEnd; index++) {
                final Tile tile = mCenterByStart[index];
                if (tile.mIndex < limit) visible.set(tile.mIndex);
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

    void visibleTiles(
            final GridPatternGroup group,
            final int start,
            final int viewportEnd,
            final int selected,
            final BitSet visible) {
        visible.clear();
        final int limit = group.getLogicalItemCount();
        if (mNodeCenter.length == 0 || limit <= 0 || viewportEnd <= 0) {
            group.rememberViewport(
                    this, viewportEnd, selected, Integer.MIN_VALUE, Integer.MAX_VALUE);
            return;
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

        if (mNodeMaxEnd[0] > left && mNodeMinStart[0] < right) {
            final long bounds =
                    queryVisible(
                            0,
                            left,
                            right,
                            viewportEnd,
                            limit,
                            visible,
                            packBounds(minimumStart, maximumStart));
            minimumStart = unpackMin(bounds);
            maximumStart = unpackMax(bounds);
        }
        group.rememberViewport(this, viewportEnd, selected, minimumStart, maximumStart);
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
                final Tile tile = mCenterByStart[index];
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
                final Tile tile = mCenterByEnd[index];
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
            final Tile tile = mCenterByStart[index];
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

    int countQueryVisits(final long start, final long end) {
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

    int treeDepth() {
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

    private static int unpackMin(final long bounds) {
        return (int) (bounds >> 32);
    }

    private static int unpackMax(final long bounds) {
        return (int) bounds;
    }

    boolean matches(final int breadth, final int spacing, final float ratio) {
        return mBreadth == breadth && mSpacing == spacing && Float.compare(mRatio, ratio) == 0;
    }

    Tile tile(final int index) {
        return mTiles[index];
    }

    private enum StartOrder implements Comparator<Tile> {
        INSTANCE;

        @Override
        public int compare(final Tile first, final Tile second) {
            return Integer.compare(first.mStart, second.mStart);
        }
    }

    private enum EndOrder implements Comparator<Tile> {
        INSTANCE;

        @Override
        public int compare(final Tile first, final Tile second) {
            return Integer.compare(first.mEnd, second.mEnd);
        }
    }

    private static final class TreeBuilder {
        private final Tile[] mWorkByStart;
        private final Tile[] mWorkByEnd;
        private final Tile[] mScratch;
        private final Tile[] mCenterByStart;
        private final Tile[] mCenterByEnd;
        private final int[] mNodeCenter;
        private final int[] mNodeLeft;
        private final int[] mNodeRight;
        private final int[] mNodeMinStart;
        private final int[] mNodeMaxEnd;
        private final int[] mNodeSpanStart;
        private final int[] mNodeSpanEnd;
        private int mNodeCount;
        private int mSpanCursor;

        private TreeBuilder(final Tile[] byStart, final Tile[] byEndAsc) {
            final int count = byStart.length;
            mWorkByStart = byStart.clone();
            mWorkByEnd = new Tile[count];
            for (int index = 0; index < count; index++) {
                mWorkByEnd[index] = byEndAsc[count - 1 - index];
            }
            mScratch = new Tile[count];
            mCenterByStart = new Tile[count];
            mCenterByEnd = new Tile[count];
            mNodeCenter = new int[count];
            mNodeLeft = new int[count];
            mNodeRight = new int[count];
            mNodeMinStart = new int[count];
            mNodeMaxEnd = new int[count];
            mNodeSpanStart = new int[count];
            mNodeSpanEnd = new int[count];
        }

        private int build(final int from, final int to) {
            if (from >= to) return NO_NODE;
            final int node = mNodeCount++;
            final int center = medianEndpoint(mWorkByStart, mWorkByEnd, from, to);
            final int spanStart = mSpanCursor;
            int leftEnd = from;
            int centerCursor = spanStart;
            int rightCount = 0;
            for (int index = from; index < to; index++) {
                final Tile tile = mWorkByStart[index];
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
                final Tile tile = mWorkByEnd[index];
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
                final Tile[] byStart, final Tile[] byEndDesc, final int from, final int to) {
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
            if (low == 0) return byEndDesc[from].mEnd;
            if (low == count) return byStart[to - 1].mStart;
            return Math.max(byStart[from + low - 1].mStart, byEndDesc[from + low].mEnd);
        }
    }

    static final class Tile {
        final int mIndex;
        final int mStart;
        final int mEnd;
        final int mLeft;
        final int mTop;
        final int mWidth;
        final int mHeight;
        final int mOccupiedWidth;
        final int mOccupiedHeight;

        private Tile(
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
