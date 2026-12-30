// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import java.util.Arrays;
import java.util.BitSet;

/** Reusable primitive visible-tile buffer backing {@link PatternViewportEngine} with 0 B/op. */
final class PatternVisibleBuffer {
    private static final int INITIAL_CAPACITY = 16;

    private final BitSet mScratchMatches = new BitSet();
    private int[] mPositions = new int[INITIAL_CAPACITY];
    private int[] mWidths = new int[INITIAL_CAPACITY];
    private int[] mHeights = new int[INITIAL_CAPACITY];
    private int[] mMainEdges = new int[INITIAL_CAPACITY];
    private int[] mCrossEdges = new int[INITIAL_CAPACITY];
    private int[] mLefts = new int[INITIAL_CAPACITY];
    private int[] mTops = new int[INITIAL_CAPACITY];
    private int mCount;

    int query(
            final PatternChapterKernel chapters,
            final PatternChapterKernel.Pixels pixels,
            final boolean vertical,
            final long offset,
            final int extent) {
        mCount = 0;
        final int groupCount = chapters.groupCount();
        final long queryEnd = offset + (long) extent;
        if (extent <= 0 || groupCount == 0 || queryEnd <= 0L) {
            return 0;
        }
        final long queryStart = Math.max(0L, offset);
        final int first = pixels.groupForPixel(queryStart);
        final int last = pixels.groupForPixel(queryEnd - 1L);
        for (int group = first; group <= last; group++) {
            final long origin = pixels.start(group);
            final long localStart = offset - origin;
            final long localEnd = queryEnd - origin;
            final PatternIntervalKernel geometry = pixels.geometry(group);
            geometry.intersecting(localStart, localEnd, chapters.count(group), mScratchMatches);
            final int basePosition = chapters.first(group);
            int index = mScratchMatches.nextSetBit(0);
            while (index >= 0) {
                final PatternIntervalKernel.MeasuredTile tile = geometry.tile(index);
                final int slot = mCount++;
                ensureCapacity(mCount);
                mPositions[slot] = basePosition + index;
                mWidths[slot] = tile.mWidth;
                mHeights[slot] = tile.mHeight;
                mMainEdges[slot] = (int) ((long) tile.mStart - localStart);
                mCrossEdges[slot] = vertical ? tile.mLeft : tile.mTop;
                mLefts[slot] = tile.mLeft;
                mTops[slot] = tile.mTop;
                index = mScratchMatches.nextSetBit(index + 1);
            }
        }
        return mCount;
    }

    static long findAdjacentEdge(
            final PatternChapterKernel chapters,
            final PatternChapterKernel.Pixels pixels,
            final long edge,
            final boolean forward) {
        final int groupCount = chapters.groupCount();
        if (groupCount == 0) {
            return PatternViewportEngine.NO_EDGE;
        }
        final int first = pixels.groupForPixel(forward ? edge : edge - 1L);
        final long primary = findAdjacentInGroup(chapters, pixels, first, edge, forward);
        if (primary != PatternViewportEngine.NO_EDGE) {
            return primary;
        }
        return findAdjacentInGroup(chapters, pixels, first + (forward ? 1 : -1), edge, forward);
    }

    private static long findAdjacentInGroup(
            final PatternChapterKernel chapters,
            final PatternChapterKernel.Pixels pixels,
            final int group,
            final long edge,
            final boolean forward) {
        if (group < 0 || group >= chapters.groupCount()) {
            return PatternViewportEngine.NO_EDGE;
        }
        final long origin = pixels.start(group);
        final PatternIntervalKernel geometry = pixels.geometry(group);
        final int count = chapters.count(group);
        boolean found = false;
        long best = forward ? Long.MAX_VALUE : Long.MIN_VALUE;
        for (int index = 0; index < count; index++) {
            final PatternIntervalKernel.MeasuredTile tile = geometry.tile(index);
            final long candidate = forward ? origin + tile.mStart : origin + tile.mEnd - 1L;
            final boolean matches =
                    forward
                            ? (candidate >= edge && candidate < best)
                            : (candidate < edge && candidate > best);
            if (matches) {
                best = candidate;
                found = true;
            }
        }
        return found ? best : PatternViewportEngine.NO_EDGE;
    }

    int count() {
        return mCount;
    }

    int position(final int slot) {
        return mPositions[slot];
    }

    int width(final int slot) {
        return mWidths[slot];
    }

    int height(final int slot) {
        return mHeights[slot];
    }

    int mainEdge(final int slot) {
        return mMainEdges[slot];
    }

    int crossEdge(final int slot) {
        return mCrossEdges[slot];
    }

    int left(final int slot) {
        return mLefts[slot];
    }

    int top(final int slot) {
        return mTops[slot];
    }

    private void ensureCapacity(final int required) {
        if (required <= mPositions.length) {
            return;
        }
        final int next = Math.max(required, mPositions.length << 1);
        mPositions = Arrays.copyOf(mPositions, next);
        mWidths = Arrays.copyOf(mWidths, next);
        mHeights = Arrays.copyOf(mHeights, next);
        mMainEdges = Arrays.copyOf(mMainEdges, next);
        mCrossEdges = Arrays.copyOf(mCrossEdges, next);
        mLefts = Arrays.copyOf(mLefts, next);
        mTops = Arrays.copyOf(mTops, next);
    }
}
