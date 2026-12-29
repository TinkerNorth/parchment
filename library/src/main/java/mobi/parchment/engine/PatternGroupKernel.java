// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import java.util.Arrays;
import java.util.List;

/**
 * Pure-JVM grid-pattern group definition and pixel-edge math matching GridPatternGroupDefinition.
 */
final class PatternGroupKernel {
    private static final int ONE_PIXEL = 1;
    private static final int LARGEST_SIZE = SpatialKernel.MAX_MEASURED_SIZE_PX;
    private static final int LAST_PIXEL = LARGEST_SIZE - ONE_PIXEL;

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
            if (isUndrawable(top, left, height, width)) {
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
        return pixelEdge(breadth, spacing, ratio, across, line, true);
    }

    int pixelSpan(
            final int breadth,
            final int spacing,
            final float ratio,
            final boolean across,
            final int start,
            final int count) {
        final long end = (long) start + count;
        final int startPixel = pixelEdge(breadth, spacing, ratio, across, start, true);
        final int endPixel = pixelEdge(breadth, spacing, ratio, across, end, false);
        return Math.max(0, endPixel - startPixel);
    }

    static int offsetWithSpacing(final int offset, final int cellSpacing) {
        final long spaced = (long) offset + cellSpacing;
        return (int) Math.min(spaced, Integer.MAX_VALUE);
    }

    private int pixelEdge(
            final int breadth,
            final int cellSpacing,
            final float ratio,
            final boolean across,
            final long line,
            final boolean isStart) {
        final int units = mVertical ? mWidthUnits : mHeightUnits;
        if (units <= 0 || line == 0L) {
            return 0;
        }
        if (mFixedExtent > 0) {
            if (!across) {
                return mFixedExtent;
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

    private static boolean isUndrawable(
            final int top, final int left, final int height, final int width) {
        return top < 0
                || left < 0
                || height < 1
                || width < 1
                || (long) top + height > Integer.MAX_VALUE
                || (long) left + width > Integer.MAX_VALUE;
    }
}
