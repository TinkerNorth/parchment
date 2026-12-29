// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import java.util.Arrays;
import java.util.List;

/** Immutable group definitions and cached measurements for the engine host. */
final class PatternGroupKernel {
    private final boolean mVertical;
    private final int mFixedExtent;
    private final int[] mTops;
    private final int[] mLefts;
    private final int[] mHeights;
    private final int[] mWidths;
    private final int mWidthUnits;
    private final int mHeightUnits;
    private volatile PatternIntervalKernel mCachedGeometry;

    PatternGroupKernel(final boolean vertical, final List<PatternViewportEngine.TileSpec> tiles) {
        this(vertical, tiles, 0, 0);
    }

    private PatternGroupKernel(
            final boolean vertical,
            final List<PatternViewportEngine.TileSpec> tiles,
            final int fixedExtent,
            final int forcedBreadthUnits) {
        mVertical = vertical;
        mFixedExtent = fixedExtent;
        final int rawCount = tiles == null ? 0 : tiles.size();
        final int[] tops = new int[rawCount];
        final int[] lefts = new int[rawCount];
        final int[] heights = new int[rawCount];
        final int[] widths = new int[rawCount];
        int count = 0;
        int maxWidth = 0;
        int maxHeight = 0;
        for (int i = 0; i < rawCount; i++) {
            final PatternViewportEngine.TileSpec tile = tiles.get(i);
            if (tile == null) {
                continue;
            }
            final int top = tile.top();
            final int left = tile.left();
            final int height = tile.height();
            final int width = tile.width();
            if (PatternIntervalKernel.isUndrawable(top, left, height, width)) {
                continue;
            }
            tops[count] = top;
            lefts[count] = left;
            heights[count] = height;
            widths[count] = width;
            count++;
            maxHeight = Math.max(maxHeight, top + height);
            maxWidth = Math.max(maxWidth, left + width);
        }
        mTops = count == rawCount ? tops : Arrays.copyOf(tops, count);
        mLefts = count == rawCount ? lefts : Arrays.copyOf(lefts, count);
        mHeights = count == rawCount ? heights : Arrays.copyOf(heights, count);
        mWidths = count == rawCount ? widths : Arrays.copyOf(widths, count);
        if (forcedBreadthUnits > 0) {
            if (vertical) {
                maxWidth = forcedBreadthUnits;
            } else {
                maxHeight = forcedBreadthUnits;
            }
        }
        mWidthUnits = maxWidth;
        mHeightUnits = maxHeight;
    }

    private PatternGroupKernel(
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

    static PatternGroupKernel fullBand(
            final boolean vertical, final int lanes, final int extentPx) {
        final int w = vertical ? lanes : 1;
        final int h = vertical ? 1 : lanes;
        return new PatternGroupKernel(
                vertical,
                extentPx,
                new int[] {0},
                new int[] {0},
                new int[] {h},
                new int[] {w},
                w,
                h);
    }

    static PatternGroupKernel equalLanes(
            final boolean vertical, final int lanes, final int occupied) {
        final int[] tops = new int[occupied];
        final int[] lefts = new int[occupied];
        final int[] heights = new int[occupied];
        final int[] widths = new int[occupied];
        for (int lane = 0; lane < occupied; lane++) {
            tops[lane] = vertical ? 0 : lane;
            lefts[lane] = vertical ? lane : 0;
            heights[lane] = 1;
            widths[lane] = 1;
        }
        return new PatternGroupKernel(
                vertical,
                0,
                tops,
                lefts,
                heights,
                widths,
                vertical ? lanes : (occupied > 0 ? 1 : 0),
                vertical ? (occupied > 0 ? 1 : 0) : lanes);
    }

    PatternGroupKernel forAxis(final boolean vertical) {
        if (mVertical == vertical) {
            return this;
        }
        return new PatternGroupKernel(
                vertical,
                mFixedExtent,
                mTops,
                mLefts,
                mHeights,
                mWidths,
                mWidthUnits,
                mHeightUnits);
    }

    boolean isVertical() {
        return mVertical;
    }

    int itemCount() {
        return mTops.length;
    }

    int tileTop(final int index) {
        return mTops[index];
    }

    int tileLeft(final int index) {
        return mLefts[index];
    }

    int tileHeight(final int index) {
        return mHeights[index];
    }

    int tileWidth(final int index) {
        return mWidths[index];
    }

    int widthUnits() {
        return mWidthUnits;
    }

    int heightUnits() {
        return mHeightUnits;
    }

    PatternIntervalKernel geometry(final int breadth, final int spacing, final float ratio) {
        final PatternIntervalKernel cached = mCachedGeometry;
        if (cached != null && cached.matches(breadth, spacing, ratio)) {
            return cached;
        }
        final PatternIntervalKernel measured =
                new PatternIntervalKernel(this, mVertical, breadth, spacing, ratio);
        mCachedGeometry = measured;
        return measured;
    }

    int pixelStart(
            final int breadth,
            final int spacing,
            final float ratio,
            final boolean across,
            final int line) {
        final int units = mVertical ? mWidthUnits : mHeightUnits;
        return PatternIntervalKernel.pixelEdge(
                units, mFixedExtent, breadth, spacing, ratio, across, line, true);
    }

    int pixelSpan(
            final int breadth,
            final int spacing,
            final float ratio,
            final boolean across,
            final int start,
            final int count) {
        final int units = mVertical ? mWidthUnits : mHeightUnits;
        return PatternIntervalKernel.pixelSpan(
                units, mFixedExtent, breadth, spacing, ratio, across, start, count);
    }
}
