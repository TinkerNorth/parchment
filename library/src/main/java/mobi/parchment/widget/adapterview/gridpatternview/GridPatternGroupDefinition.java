// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.utilities.ViewGroupUtilities;

public class GridPatternGroupDefinition {

    private enum Edge {
        START,
        END
    }

    private static final int ONE_PIXEL = 1;
    private static final int LARGEST_SIZE = View.MEASURED_SIZE_MASK;
    private static final int LAST_PIXEL = LARGEST_SIZE - ONE_PIXEL;
    private static final int NO_POSITION = -1;
    private static final int FIRST_ROW = 0;
    private static final int FIRST_COLUMN = 0;
    private static final int ONE_ROW = 1;
    private static final int ONE_COLUMN = 1;

    private final boolean mIsVerticalScroll;
    private final int mFixedExtent;
    private boolean mPrivateSnapshot;
    private volatile PatternGeometry mGeometry;
    private final List<GridPatternItemDefinition> mGridPatternItemDefinitions =
            new ArrayList<GridPatternItemDefinition>();

    public GridPatternGroupDefinition(
            final boolean isVerticalScroll,
            final List<GridPatternItemDefinition> gridPatternItemDefinitions) {
        mFixedExtent = 0;
        mIsVerticalScroll = isVerticalScroll;
        final boolean hasNoItemList = gridPatternItemDefinitions == null;
        if (hasNoItemList) {
            return;
        }
        final List<GridPatternItemDefinition> gridPatternItemDefinitionsToAdd =
                new ArrayList<GridPatternItemDefinition>(gridPatternItemDefinitions);
        for (final GridPatternItemDefinition gridPatternItemDefinition :
                gridPatternItemDefinitionsToAdd) {
            addGridPatternItemDefinition(gridPatternItemDefinition);
        }
    }

    static GridPatternGroupDefinition fullBand(
            final boolean vertical, final int lanes, final int extent) {
        final GridPatternItemDefinition item =
                new GridPatternItemDefinition(0, 0, vertical ? 1 : lanes, vertical ? lanes : 1);
        return new GridPatternGroupDefinition(vertical, item, extent);
    }

    private GridPatternGroupDefinition(
            final boolean vertical, final GridPatternItemDefinition item, final int extent) {
        mIsVerticalScroll = vertical;
        mFixedExtent = extent;
        addGridPatternItemDefinition(item);
        mPrivateSnapshot = true;
    }

    GridPatternGroupDefinition(final boolean vertical, final int lanes, final int occupied) {
        mFixedExtent = 0;
        mIsVerticalScroll = vertical;
        mPrivateSnapshot = true;
        for (int lane = 0; lane < occupied; lane++) {
            final int top = vertical ? 0 : lane;
            final int left = vertical ? lane : 0;
            addGridPatternItemDefinition(new GridPatternItemDefinition(top, left, 1, 1));
        }
        if (vertical) mWidth = lanes;
        else mHeight = lanes;
    }

    protected GridPatternGroupDefinition(
            final GridPatternGroupDefinition gridPatternGroupDefinition,
            final boolean isVerticalScroll) {
        mFixedExtent = 0;
        mIsVerticalScroll = isVerticalScroll;
        mPrivateSnapshot = true;
        final boolean hasNoGroup = gridPatternGroupDefinition == null;
        if (hasNoGroup) {
            return;
        }
        final List<GridPatternItemDefinition> gridPatternItemDefinitionsToCopy =
                new ArrayList<GridPatternItemDefinition>(
                        gridPatternGroupDefinition.mGridPatternItemDefinitions);
        for (final GridPatternItemDefinition gridPatternItemDefinition :
                gridPatternItemDefinitionsToCopy) {
            final boolean isAbsent = gridPatternItemDefinition == null;
            if (isAbsent) {
                continue;
            }
            final GridPatternItemDefinition copiedGridPatternItemDefinition =
                    valuesOf(gridPatternItemDefinition);
            addGridPatternItemDefinition(copiedGridPatternItemDefinition);
        }
    }

    private static GridPatternItemDefinition valuesOf(
            final GridPatternItemDefinition gridPatternItemDefinition) {
        final int top = gridPatternItemDefinition.getTop();
        final int left = gridPatternItemDefinition.getLeft();
        final int height = gridPatternItemDefinition.getHeight();
        final int width = gridPatternItemDefinition.getWidth();
        return new GridPatternItemDefinition(top, left, height, width);
    }

    private final List<Integer> mFirstGridGroupPositions = new ArrayList<Integer>();
    private final List<Integer> mLastGridGroupPositions = new ArrayList<Integer>();

    private int mHeight;
    private int mWidth;
    private int mFirstStart;
    private int mLastEnd;

    public int getFirstGridGroupPosition(final int gridPosition) {
        return firstPositionBelow(mFirstGridGroupPositions, gridPosition);
    }

    public int getLastGridGroupPosition(final int gridPosition) {
        return firstPositionBelow(mLastGridGroupPositions, gridPosition);
    }

    private static int firstPositionBelow(final List<Integer> positions, final int limit) {
        for (int index = positions.size() - 1; index >= 0; index--) {
            final int position = positions.get(index);
            if (position < limit) return position;
        }
        return NO_POSITION;
    }

    public int getFirstGridGroupPosition() {
        final int count = mGridPatternItemDefinitions.size();
        return firstPositionBelow(mFirstGridGroupPositions, count);
    }

    public int getLastGridGroupPosition() {
        final int count = mGridPatternItemDefinitions.size();
        return firstPositionBelow(mLastGridGroupPositions, count);
    }

    public void addGridPatternItemDefinition(
            final GridPatternItemDefinition gridPatternItemDefinition) {
        if (gridPatternItemDefinition == null) return;
        final int top = gridPatternItemDefinition.getTop();
        final int left = gridPatternItemDefinition.getLeft();
        final int height = gridPatternItemDefinition.getHeight();
        final int width = gridPatternItemDefinition.getWidth();
        final boolean isUndrawable = isUndrawable(top, left, height, width);
        if (isUndrawable) return;
        mGridPatternItemDefinitions.add(gridPatternItemDefinition);
        mGeometry = null;
        final int gridPosition = mGridPatternItemDefinitions.size() - 1;
        final int endRow = top + height;
        final int endColumn = left + width;
        final int start = mIsVerticalScroll ? top : left;
        final int end = mIsVerticalScroll ? endRow : endColumn;
        if (gridPosition == 0) {
            mFirstGridGroupPositions.clear();
            mLastGridGroupPositions.clear();
            mHeight = endRow;
            mWidth = endColumn;
            mFirstStart = start;
            mLastEnd = end;
        }
        mHeight = Math.max(mHeight, endRow);
        mWidth = Math.max(mWidth, endColumn);
        if (start <= mFirstStart) {
            mFirstGridGroupPositions.add(gridPosition);
            mFirstStart = start;
        }
        if (end >= mLastEnd) {
            mLastGridGroupPositions.add(gridPosition);
            mLastEnd = end;
        }
    }

    private static boolean isUndrawable(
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

    public int getNumberOfItems() {
        return mGridPatternItemDefinitions.size();
    }

    final GridPatternItemDefinition itemAt(final int index) {
        return mGridPatternItemDefinitions.get(index);
    }

    public List<GridPatternItemDefinition> getGridPatternItemDefinitions() {
        mPrivateSnapshot = false;
        mGeometry = null;
        return mGridPatternItemDefinitions;
    }

    public int getWidth() {
        return mWidth;
    }

    public int getHeight() {
        return mHeight;
    }

    public int getGroupHeight(final ViewGroup viewGroup, final int cellSpacing, final float ratio) {
        if (!mIsVerticalScroll) return availableBreadth(viewGroup);
        return pixelEdge(viewGroup, cellSpacing, ratio, false, mHeight, Edge.END);
    }

    public int getGroupWidth(final ViewGroup viewGroup, final int cellSpacing, final float ratio) {
        if (mIsVerticalScroll) return availableBreadth(viewGroup);
        return pixelEdge(viewGroup, cellSpacing, ratio, false, mWidth, Edge.END);
    }

    public int getGridHeight(final ViewGroup viewGroup, final int cellSpacing, final float ratio) {
        return pixelEdge(viewGroup, cellSpacing, ratio, !mIsVerticalScroll, ONE_ROW, Edge.END);
    }

    public int getGridWidth(final ViewGroup viewGroup, final int cellSpacing, final float ratio) {
        return pixelEdge(viewGroup, cellSpacing, ratio, mIsVerticalScroll, ONE_COLUMN, Edge.END);
    }

    public int getTopOffset(
            final ViewGroup viewGroup, final int cellSpacing, final float ratio, final int index) {
        final int top = getItemTop(viewGroup, cellSpacing, ratio, index);
        if (mIsVerticalScroll) return top;
        return offsetWithSpacing(top, cellSpacing);
    }

    public int getLeftOffset(
            final ViewGroup viewGroup, final int cellSpacing, final float ratio, final int index) {
        final int left = getItemLeft(viewGroup, cellSpacing, ratio, index);
        if (!mIsVerticalScroll) return left;
        return offsetWithSpacing(left, cellSpacing);
    }

    static int offsetWithSpacing(final int offset, final int cellSpacing) {
        final long spacedOffset = (long) offset + cellSpacing;
        return (int) Math.min(spacedOffset, Integer.MAX_VALUE);
    }

    protected final int getItemTop(
            final ViewGroup viewGroup, final int cellSpacing, final float ratio, final int index) {
        final GridPatternItemDefinition item = mGridPatternItemDefinitions.get(index);
        final int top = item.getTop();
        return pixelEdge(viewGroup, cellSpacing, ratio, !mIsVerticalScroll, top, Edge.START);
    }

    protected final int getItemLeft(
            final ViewGroup viewGroup, final int cellSpacing, final float ratio, final int index) {
        final GridPatternItemDefinition item = mGridPatternItemDefinitions.get(index);
        final int left = item.getLeft();
        return pixelEdge(viewGroup, cellSpacing, ratio, mIsVerticalScroll, left, Edge.START);
    }

    public int getItemWidth(
            final ViewGroup viewGroup, final int cellSpacing, final float ratio, final int index) {
        final GridPatternItemDefinition item = mGridPatternItemDefinitions.get(index);
        final int left = item.getLeft();
        final int width = item.getWidth();
        return pixelSpan(viewGroup, cellSpacing, ratio, mIsVerticalScroll, left, width);
    }

    public int getItemHeight(
            final ViewGroup viewGroup, final int cellSpacing, final float ratio, final int index) {
        final GridPatternItemDefinition item = mGridPatternItemDefinitions.get(index);
        final int top = item.getTop();
        final int height = item.getHeight();
        return pixelSpan(viewGroup, cellSpacing, ratio, !mIsVerticalScroll, top, height);
    }

    private int pixelSpan(
            final ViewGroup viewGroup,
            final int cellSpacing,
            final float ratio,
            final boolean across,
            final int start,
            final int count) {
        return pixelSpan(availableBreadth(viewGroup), cellSpacing, ratio, across, start, count);
    }

    final int pixelSpan(
            final int breadth,
            final int cellSpacing,
            final float ratio,
            final boolean across,
            final int start,
            final int count) {
        final long end = (long) start + count;
        final int startPixel = pixelEdge(breadth, cellSpacing, ratio, across, start, Edge.START);
        final int endPixel = pixelEdge(breadth, cellSpacing, ratio, across, end, Edge.END);
        return Math.max(0, endPixel - startPixel);
    }

    final PatternGeometry geometry(final ViewGroup viewport, final int spacing, final float ratio) {
        return geometry(viewport, availableBreadth(viewport), spacing, ratio, mPrivateSnapshot);
    }

    final PatternGeometry geometry(final int breadth, final int spacing, final float ratio) {
        final boolean shared = mPrivateSnapshot && getClass() == GridPatternGroupDefinition.class;
        return geometry(null, breadth, spacing, ratio, shared);
    }

    private PatternGeometry geometry(
            final ViewGroup viewport,
            final int breadth,
            final int spacing,
            final float ratio,
            final boolean cache) {
        final PatternGeometry prior = mGeometry;
        if (cache && prior != null && prior.matches(breadth, spacing, ratio)) return prior;
        final PatternGeometry measured =
                new PatternGeometry(this, viewport, mIsVerticalScroll, breadth, spacing, ratio);
        if (cache) mGeometry = measured;
        return measured;
    }

    final int pixelStart(
            final int breadth,
            final int spacing,
            final float ratio,
            final boolean across,
            final int line) {
        return pixelEdge(breadth, spacing, ratio, across, line, Edge.START);
    }

    private int availableBreadth(final ViewGroup viewGroup) {
        if (mIsVerticalScroll)
            return ViewGroupUtilities.getViewGroupMeasuredWidthPadding(viewGroup);
        return ViewGroupUtilities.getViewGroupMeasuredHeightPadding(viewGroup);
    }

    private int pixelEdge(
            final ViewGroup viewGroup,
            final int cellSpacing,
            final float ratio,
            final boolean across,
            final long line,
            final Edge edge) {
        return pixelEdge(availableBreadth(viewGroup), cellSpacing, ratio, across, line, edge);
    }

    private int pixelEdge(
            final int breadth,
            final int cellSpacing,
            final float ratio,
            final boolean across,
            final long line,
            final Edge edge) {
        final int units = mIsVerticalScroll ? mWidth : mHeight;
        if (units <= 0 || line == 0) return 0;
        if (mFixedExtent > 0) {
            if (!across) return mFixedExtent;
            if (line == units) return Math.max(0, breadth);
        }
        final long gapCount = units - 1L;
        final long gaps = gapCount * cellSpacing;
        final long available = breadth - gaps;
        final long wholeUnit = available / units;
        if (across && wholeUnit < ONE_PIXEL) {
            return proportionalEdge(breadth, units, line, edge);
        }
        final int unit =
                across
                        ? boundedPixel(wholeUnit, Edge.END)
                        : scrollUnit(breadth, units, wholeUnit, ratio);
        final long step = (long) unit + cellSpacing;
        final long start = line * step;
        final long position = edge == Edge.START ? start : start - cellSpacing;
        return boundedPixel(position, edge);
    }

    private static int scrollUnit(
            final int breadth, final int units, final long wholeUnit, final float ratio) {
        final float breadthUnit = wholeUnit >= ONE_PIXEL ? wholeUnit : (float) breadth / units;
        final long scaled = (long) (breadthUnit * ratio);
        final int size = boundedPixel(scaled, Edge.END);
        return Math.max(ONE_PIXEL, size);
    }

    private static int proportionalEdge(
            final int breadth, final int units, final long line, final Edge edge) {
        final int pixels = Math.max(0, breadth);
        final long numerator = line * pixels;
        final long rounding = edge == Edge.START ? 0 : units - 1L;
        final long pixel = (numerator + rounding) / units;
        return boundedPixel(pixel, edge);
    }

    private static int boundedPixel(final long pixel, final Edge edge) {
        final int limit = edge == Edge.START ? LAST_PIXEL : LARGEST_SIZE;
        final long nonnegative = Math.max(0L, pixel);
        final long bounded = Math.min(nonnegative, limit);
        return (int) bounded;
    }
}
