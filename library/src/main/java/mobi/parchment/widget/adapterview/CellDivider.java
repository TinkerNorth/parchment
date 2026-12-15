// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManager;

/** Draws dividers in the gaps between adjacent laid-out collection cells. */
public final class CellDivider {

    /** Sentinel indicating the divider's intrinsic drawable size should be used. */
    protected static final int INTRINSIC_SIZE = -1;

    private static final int NO_DIVIDER_SIZE = 0;
    private static final int ONE_CELL = 1;
    private static final int HALVES = 2;

    private final Rect mBounds = new Rect();
    private final Rect mClip = new Rect();
    private final ScrollDirectionManager mDirection;
    private final DividerGeometry mGeometry;
    private final DividerGeometry.Rectangles mLiveSegments;
    private PatternDividers mPatterns;
    private final Drawable mDivider;
    private final int mDividerSize;

    /**
     * Creates a cell divider renderer.
     *
     * @param divider drawable to paint in gaps, or {@code null} to disable dividers
     * @param dividerSize explicit divider thickness in pixels, or {@link #INTRINSIC_SIZE}
     * @param scrollDirectionManager orientation helper mapping logical edges to canvas bounds
     */
    public CellDivider(
            final Drawable divider,
            final int dividerSize,
            final ScrollDirectionManager scrollDirectionManager) {
        mDivider = divider;
        mDirection = scrollDirectionManager;
        mDividerSize = getResolvedDividerSize(divider, dividerSize, scrollDirectionManager);
        mGeometry = mDividerSize > 0 ? new DividerGeometry() : null;
        mLiveSegments = mDividerSize > 0 ? new DividerGeometry.Rectangles() : null;
    }

    boolean hasDivider() {
        return mDividerSize > NO_DIVIDER_SIZE;
    }

    private static int getResolvedDividerSize(
            final Drawable divider,
            final int dividerSize,
            final ScrollDirectionManager scrollDirectionManager) {
        if (divider == null) return NO_DIVIDER_SIZE;

        final boolean isDividerSizeDeclared = dividerSize != INTRINSIC_SIZE;
        if (isDividerSizeDeclared) {
            return getDeclaredDividerSize(dividerSize);
        }
        return getIntrinsicDividerSize(divider, scrollDirectionManager);
    }

    private static int getDeclaredDividerSize(final int dividerSize) {
        return Math.max(dividerSize, NO_DIVIDER_SIZE);
    }

    private static int getIntrinsicDividerSize(
            final Drawable divider, final ScrollDirectionManager scrollDirectionManager) {
        final int intrinsicSize = scrollDirectionManager.getDrawableSize(divider);
        return Math.max(intrinsicSize, NO_DIVIDER_SIZE);
    }

    /**
     * Computes the centered start coordinate of a divider inside a gap.
     *
     * @param gapStart start of the gap in pixels
     * @param gapEnd end of the gap in pixels
     * @param dividerSize thickness of the divider in pixels
     * @return divider start coordinate in pixels
     */
    protected static int getDividerStart(
            final int gapStart, final int gapEnd, final int dividerSize) {
        final int gapSize = gapEnd - gapStart;
        final int halfGapSize = gapSize / HALVES;
        final int gapMiddle = gapStart + halfGapSize;
        final int halfDividerSize = dividerSize / HALVES;
        final int dividerStart = gapMiddle - halfDividerSize;
        return dividerStart;
    }

    /**
     * Returns the index of the next cell to inspect when finding neighbouring edges.
     *
     * @param cellIndex current cell index
     * @param cellCount total drawn cell count
     * @return clamped neighbour cell index
     */
    protected static int getLastCandidateCellIndex(final int cellIndex, final int cellCount) {
        final int nextCellIndex = cellIndex + ONE_CELL;
        final int lastCellIndex = cellCount - ONE_CELL;
        return Math.min(nextCellIndex, lastCellIndex);
    }

    /**
     * Draws all visible divider segments between cells laid out by {@code layoutManager}.
     *
     * @param canvas target canvas
     * @param layoutManager active layout manager supplying drawn cells
     */
    public void draw(final Canvas canvas, final LayoutManager<?> layoutManager) {
        if (mDividerSize == NO_DIVIDER_SIZE) return;

        final boolean clip = canvas.getWidth() > 0 && canvas.getHeight() > 0;
        if (clip && !canvas.getClipBounds(mClip)) return;
        final int count = layoutManager.getDrawnCellCount();
        if (layoutManager.getClass() == GridPatternLayoutManager.class
                && layoutManager.getCellSpacing() >= 0) {
            drawPattern(canvas, (GridPatternLayoutManager) layoutManager, count, clip);
            return;
        }
        for (int index = 0; index < count; index++) {
            mGeometry.clear();
            appendViews(layoutManager, index);
            final int owners = mGeometry.size();
            final int next = getLastCandidateCellIndex(index, count);
            if (next != index) appendViews(layoutManager, next);
            mGeometry.edges(owners, mDividerSize, mLiveSegments);
            drawSegments(canvas, mLiveSegments, 0, 0, clip);
        }
    }

    private void appendViews(final LayoutManager<?> layout, final int cell) {
        final int count = layout.getDrawnCellViewCount(cell);
        for (int index = 0; index < count; index++) {
            final View item = layout.getDrawnCellView(cell, index);
            mGeometry.add(
                    mDirection.getViewStart(item),
                    mDirection.getViewBreadthStart(item),
                    mDirection.getViewEnd(item),
                    mDirection.getViewBreadthEnd(item));
        }
    }

    private void drawPattern(
            final Canvas canvas,
            final LayoutManager<GridPatternGroup> layout,
            final int count,
            final boolean clip) {
        if (mPatterns == null) {
            mPatterns = new PatternDividers(mGeometry, mDividerSize, mDirection.isVerticalScroll());
        }
        final int breadthStart = layout.getStartBreadthPadding();
        for (int index = 0; index < count; index++) {
            final GridPatternGroup group = layout.mCells.get(index);
            final int start = layout.getCellStart(group);
            final GridPatternGroup next = index + 1 < count ? layout.mCells.get(index + 1) : null;
            final int offset = next == null ? 0 : layout.getCellStart(next) - start;
            final DividerGeometry.Rectangles segments = mPatterns.segments(group, next, offset);
            drawSegments(canvas, segments, start, breadthStart, clip);
        }
    }

    private void drawSegments(
            final Canvas canvas,
            final DividerGeometry.Rectangles segments,
            final int start,
            final int breadth,
            final boolean clip) {
        for (int index = 0; index < segments.size(); index++) {
            final Rect segment = segments.get(index);
            mDirection.setDrawBounds(
                    mBounds,
                    start + segment.left,
                    start + segment.right,
                    breadth + segment.top,
                    breadth + segment.bottom);
            if (clip && !Rect.intersects(mClip, mBounds)) continue;
            mDivider.setBounds(mBounds);
            mDivider.draw(canvas);
        }
    }
}
