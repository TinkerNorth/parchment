// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;

/** Pure-JVM tile bounds, occupied extents, and centered interval tree for one pattern group. */
final class PatternIntervalKernel {
    private static final int NO_NODE = -1;
    private static final Tile[] EMPTY_TILES = new Tile[0];
    private static final int[] EMPTY_INTS = new int[0];

    private final int mBreadth;
    private final int mSpacing;
    private final float mRatio;
    private final Tile[] mTiles;
    private final Tile[] mCenterByStart;
    private final Tile[] mCenterByEnd;
    private final int[] mNodeCenter;
    private final int[] mNodeLeft;
    private final int[] mNodeRight;
    private final int[] mNodeMinStart;
    private final int[] mNodeMaxEnd;
    private final int[] mNodeSpanStart;
    private final int[] mNodeSpanEnd;

    PatternIntervalKernel(
            final PatternGroupKernel group,
            final boolean vertical,
            final int breadth,
            final int spacing,
            final float ratio) {
        mBreadth = breadth;
        mSpacing = spacing;
        mRatio = ratio;
        mTiles = measureTiles(group, vertical, breadth, spacing, ratio);
        final int count = mTiles.length;
        if (count == 0) {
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
        final Tile[] byStart = mTiles.clone();
        Arrays.sort(byStart, StartOrder.INSTANCE);
        final Tile[] byEnd = mTiles.clone();
        Arrays.sort(byEnd, EndOrder.INSTANCE);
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

    private static Tile[] measureTiles(
            final PatternGroupKernel group,
            final boolean vertical,
            final int breadth,
            final int spacing,
            final float ratio) {
        final int count = group.itemCount();
        final Tile[] tiles = new Tile[count];
        int minimumLeft = vertical ? Integer.MAX_VALUE : 0;
        int minimumTop = vertical ? 0 : Integer.MAX_VALUE;
        int maximumRight = 0;
        int maximumBottom = 0;
        for (int index = 0; index < count; index++) {
            final int itemLeft = group.tileLeft(index);
            final int itemTop = group.tileTop(index);
            final int itemWidth = group.tileWidth(index);
            final int itemHeight = group.tileHeight(index);
            final int left = group.pixelStart(breadth, spacing, ratio, vertical, itemLeft);
            final int top = group.pixelStart(breadth, spacing, ratio, !vertical, itemTop);
            final int width =
                    group.pixelSpan(breadth, spacing, ratio, vertical, itemLeft, itemWidth);
            final int height =
                    group.pixelSpan(breadth, spacing, ratio, !vertical, itemTop, itemHeight);
            final int leftOffset =
                    vertical ? PatternGroupKernel.offsetWithSpacing(left, spacing) : left;
            final int topOffset =
                    vertical ? top : PatternGroupKernel.offsetWithSpacing(top, spacing);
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

    private static int[] trim(final int[] values, final int length) {
        return length == values.length ? values : Arrays.copyOf(values, length);
    }

    boolean matches(final int breadth, final int spacing, final float ratio) {
        return mBreadth == breadth && mSpacing == spacing && Float.compare(mRatio, ratio) == 0;
    }

    Tile tile(final int index) {
        return mTiles[index];
    }

    void intersecting(final long start, final long end, final int limit, final BitSet visible) {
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
                final Tile tile = mCenterByStart[index];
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
                final Tile tile = mCenterByEnd[index];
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
                final Tile tile = mCenterByStart[index];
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
            if (low == 0) {
                return byEndDesc[from].mEnd;
            }
            if (low == count) {
                return byStart[to - 1].mStart;
            }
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

        Tile(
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
