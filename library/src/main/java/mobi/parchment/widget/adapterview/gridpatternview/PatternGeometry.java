// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.view.ViewGroup;
import java.util.BitSet;
import mobi.parchment.engine.PatternViewportEngine;

/** Supplies View-specific tile measurements and remembers the reusable viewport in its group. */
final class PatternGeometry extends PatternViewportEngine.Intervals {
    PatternGeometry(
            final GridPatternGroupDefinition definition,
            final ViewGroup viewport,
            final boolean vertical,
            final int breadth,
            final int spacing,
            final float ratio) {
        super(
                breadth,
                spacing,
                ratio,
                measureTiles(definition, viewport, vertical, breadth, spacing, ratio));
    }

    PatternGeometry(final int[] starts, final int[] ends) {
        super(0, 0, 0f, intervalTiles(starts, ends));
    }

    // The 3.1.0 RecyclerView bridge links against this exact nested type and return descriptor.
    static final class Tile extends PatternViewportEngine.Intervals.MeasuredTile {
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
            super(index, start, end, left, top, width, height, occupiedWidth, occupiedHeight);
        }
    }

    @Override
    public Tile tile(final int index) {
        return (Tile) super.tile(index);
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

    void visibleTiles(
            final GridPatternGroup group,
            final int start,
            final int viewportEnd,
            final int selected,
            final BitSet visible) {
        final int limit = group.getLogicalItemCount();
        final long bounds = visibleBounds(start, viewportEnd, limit, visible);
        group.rememberViewport(this, viewportEnd, selected, unpackMin(bounds), unpackMax(bounds));
    }
}
