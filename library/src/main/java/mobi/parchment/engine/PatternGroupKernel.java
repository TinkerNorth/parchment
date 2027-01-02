// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.Nullable;
import java.util.Arrays;

/** Immutable group definitions and cached measurements for the engine host. */
final class PatternGroupKernel extends PatternIntervalKernel.GroupGeometrySource {
    @Nullable private final TileExtentLimit mLimit;
    private volatile PatternIntervalKernel mCachedGeometry;

    static PatternGroupKernel ofTiles(
            final boolean vertical,
            final int[] tops,
            final int[] lefts,
            final int[] heights,
            final int[] widths,
            final int count,
            @Nullable final TileExtentLimit limit) {
        int maxWidth = 0;
        int maxHeight = 0;
        for (int i = 0; i < count; i++) {
            maxHeight = Math.max(maxHeight, tops[i] + heights[i]);
            maxWidth = Math.max(maxWidth, lefts[i] + widths[i]);
        }
        return new PatternGroupKernel(
                vertical,
                0,
                count == tops.length ? tops : Arrays.copyOf(tops, count),
                count == lefts.length ? lefts : Arrays.copyOf(lefts, count),
                count == heights.length ? heights : Arrays.copyOf(heights, count),
                count == widths.length ? widths : Arrays.copyOf(widths, count),
                maxWidth,
                maxHeight,
                limit);
    }

    private PatternGroupKernel(
            final boolean vertical,
            final int fixedExtent,
            final int[] tops,
            final int[] lefts,
            final int[] heights,
            final int[] widths,
            final int widthUnits,
            final int heightUnits,
            @Nullable final TileExtentLimit limit) {
        super(vertical, fixedExtent, tops, lefts, heights, widths, widthUnits, heightUnits);
        mLimit = limit;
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
                h,
                null);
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
                vertical ? (occupied > 0 ? 1 : 0) : lanes,
                null);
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
                mHeightUnits,
                mLimit);
    }

    PatternIntervalKernel geometry(final int breadth, final int spacing, final float ratio) {
        final PatternIntervalKernel cached = mCachedGeometry;
        if (cached != null && cached.matches(breadth, spacing, ratio)) {
            return cached;
        }
        final PatternIntervalKernel measured =
                new PatternIntervalKernel(this, mVertical, breadth, spacing, ratio, mLimit);
        mCachedGeometry = measured;
        return measured;
    }
}
