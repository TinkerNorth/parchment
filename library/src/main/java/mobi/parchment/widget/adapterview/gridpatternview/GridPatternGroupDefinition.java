// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.utilities.ViewGroupUtilities;

/** Defines one repeating tile group template and resolves its pixel geometry. */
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

    /**
     * Creates a group definition from the supplied tile placements.
     *
     * @param isVerticalScroll {@code true} for vertical scrolling, {@code false} for horizontal
     * @param gridPatternItemDefinitions ordered list of tile definitions, or {@code null}
     */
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

    /**
     * Copies tile definitions into an immutable private snapshot for the given scroll axis.
     *
     * @param gridPatternGroupDefinition source group definition to copy, or {@code null}
     * @param isVerticalScroll {@code true} for vertical scrolling, {@code false} for horizontal
     */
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

    /**
     * Returns the index of the leading tile among the first {@code gridPosition} items.
     *
     * @param gridPosition exclusive upper tile count
     * @return leading tile index, or {@code -1} when none exists
     */
    public int getFirstGridGroupPosition(final int gridPosition) {
        return firstPositionBelow(mFirstGridGroupPositions, gridPosition);
    }

    /**
     * Returns the index of the trailing tile among the first {@code gridPosition} items.
     *
     * @param gridPosition exclusive upper tile count
     * @return trailing tile index, or {@code -1} when none exists
     */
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

    /**
     * Returns the index of the leading tile across the full group.
     *
     * @return leading tile index, or {@code -1} when empty
     */
    public int getFirstGridGroupPosition() {
        final int count = mGridPatternItemDefinitions.size();
        return firstPositionBelow(mFirstGridGroupPositions, count);
    }

    /**
     * Returns the index of the trailing tile across the full group.
     *
     * @return trailing tile index, or {@code -1} when empty
     */
    public int getLastGridGroupPosition() {
        final int count = mGridPatternItemDefinitions.size();
        return firstPositionBelow(mLastGridGroupPositions, count);
    }

    /**
     * Appends a drawable tile definition to this group.
     *
     * @param gridPatternItemDefinition tile placement to add; ignored if {@code null} or undrawable
     */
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

    /**
     * Returns the number of drawable tile definitions in this group.
     *
     * @return tile count
     */
    public int getNumberOfItems() {
        return mGridPatternItemDefinitions.size();
    }

    final GridPatternItemDefinition itemAt(final int index) {
        return mGridPatternItemDefinitions.get(index);
    }

    /**
     * Returns the backing list of tile definitions for this group.
     *
     * @return list of tile definitions
     */
    public List<GridPatternItemDefinition> getGridPatternItemDefinitions() {
        mPrivateSnapshot = false;
        mGeometry = null;
        return mGridPatternItemDefinitions;
    }

    /**
     * Returns the total width of this group in grid units.
     *
     * @return width in grid units
     */
    public int getWidth() {
        return mWidth;
    }

    /**
     * Returns the total height of this group in grid units.
     *
     * @return height in grid units
     */
    public int getHeight() {
        return mHeight;
    }

    /**
     * Resolves the full pixel height of this group for the given viewport.
     *
     * @param viewGroup measured host viewport
     * @param cellSpacing spacing between tiles in pixels
     * @param ratio height-to-width unit aspect ratio
     * @return group height in pixels
     */
    public int getGroupHeight(final ViewGroup viewGroup, final int cellSpacing, final float ratio) {
        if (!mIsVerticalScroll) return availableBreadth(viewGroup);
        return pixelEdge(viewGroup, cellSpacing, ratio, false, mHeight, Edge.END);
    }

    /**
     * Resolves the full pixel width of this group for the given viewport.
     *
     * @param viewGroup measured host viewport
     * @param cellSpacing spacing between tiles in pixels
     * @param ratio height-to-width unit aspect ratio
     * @return group width in pixels
     */
    public int getGroupWidth(final ViewGroup viewGroup, final int cellSpacing, final float ratio) {
        if (mIsVerticalScroll) return availableBreadth(viewGroup);
        return pixelEdge(viewGroup, cellSpacing, ratio, false, mWidth, Edge.END);
    }

    /**
     * Resolves the height of one grid unit in pixels.
     *
     * @param viewGroup measured host viewport
     * @param cellSpacing spacing between tiles in pixels
     * @param ratio height-to-width unit aspect ratio
     * @return single-row height in pixels
     */
    public int getGridHeight(final ViewGroup viewGroup, final int cellSpacing, final float ratio) {
        return pixelEdge(viewGroup, cellSpacing, ratio, !mIsVerticalScroll, ONE_ROW, Edge.END);
    }

    /**
     * Resolves the width of one grid unit in pixels.
     *
     * @param viewGroup measured host viewport
     * @param cellSpacing spacing between tiles in pixels
     * @param ratio height-to-width unit aspect ratio
     * @return single-column width in pixels
     */
    public int getGridWidth(final ViewGroup viewGroup, final int cellSpacing, final float ratio) {
        return pixelEdge(viewGroup, cellSpacing, ratio, mIsVerticalScroll, ONE_COLUMN, Edge.END);
    }

    /**
     * Resolves the top offset of a tile in pixels, including cross-axis spacing when horizontal.
     *
     * @param viewGroup measured host viewport
     * @param cellSpacing spacing between tiles in pixels
     * @param ratio height-to-width unit aspect ratio
     * @param index tile index in this group
     * @return top offset in pixels
     */
    public int getTopOffset(
            final ViewGroup viewGroup, final int cellSpacing, final float ratio, final int index) {
        final int top = getItemTop(viewGroup, cellSpacing, ratio, index);
        if (mIsVerticalScroll) return top;
        return offsetWithSpacing(top, cellSpacing);
    }

    /**
     * Resolves the left offset of a tile in pixels, including cross-axis spacing when vertical.
     *
     * @param viewGroup measured host viewport
     * @param cellSpacing spacing between tiles in pixels
     * @param ratio height-to-width unit aspect ratio
     * @param index tile index in this group
     * @return left offset in pixels
     */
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

    /**
     * Resolves the group-local top pixel coordinate of a tile.
     *
     * @param viewGroup measured host viewport
     * @param cellSpacing spacing between tiles in pixels
     * @param ratio height-to-width unit aspect ratio
     * @param index tile index in this group
     * @return top coordinate in pixels
     */
    protected final int getItemTop(
            final ViewGroup viewGroup, final int cellSpacing, final float ratio, final int index) {
        final GridPatternItemDefinition item = mGridPatternItemDefinitions.get(index);
        final int top = item.getTop();
        return pixelEdge(viewGroup, cellSpacing, ratio, !mIsVerticalScroll, top, Edge.START);
    }

    /**
     * Resolves the group-local left pixel coordinate of a tile.
     *
     * @param viewGroup measured host viewport
     * @param cellSpacing spacing between tiles in pixels
     * @param ratio height-to-width unit aspect ratio
     * @param index tile index in this group
     * @return left coordinate in pixels
     */
    protected final int getItemLeft(
            final ViewGroup viewGroup, final int cellSpacing, final float ratio, final int index) {
        final GridPatternItemDefinition item = mGridPatternItemDefinitions.get(index);
        final int left = item.getLeft();
        return pixelEdge(viewGroup, cellSpacing, ratio, mIsVerticalScroll, left, Edge.START);
    }

    /**
     * Resolves the pixel width of a tile.
     *
     * @param viewGroup measured host viewport
     * @param cellSpacing spacing between tiles in pixels
     * @param ratio height-to-width unit aspect ratio
     * @param index tile index in this group
     * @return tile width in pixels
     */
    public int getItemWidth(
            final ViewGroup viewGroup, final int cellSpacing, final float ratio, final int index) {
        final GridPatternItemDefinition item = mGridPatternItemDefinitions.get(index);
        final int left = item.getLeft();
        final int width = item.getWidth();
        return pixelSpan(viewGroup, cellSpacing, ratio, mIsVerticalScroll, left, width);
    }

    /**
     * Resolves the pixel height of a tile.
     *
     * @param viewGroup measured host viewport
     * @param cellSpacing spacing between tiles in pixels
     * @param ratio height-to-width unit aspect ratio
     * @param index tile index in this group
     * @return tile height in pixels
     */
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
