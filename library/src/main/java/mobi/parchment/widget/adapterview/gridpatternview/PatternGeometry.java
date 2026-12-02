// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.view.ViewGroup;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;

/** Tile bounds and occupied extents for each possible final, partially populated group. */
final class PatternGeometry {
    private final int mBreadth;
    private final int mSpacing;
    private final float mRatio;
    private final Tile[] mTiles;
    private final Tile[] mByStart;
    private final int[] mMaxEnds;

    PatternGeometry(
            final GridPatternGroupDefinition definition,
            final ViewGroup viewport,
            final boolean vertical,
            final int breadth,
            final int spacing,
            final float ratio) {
        mBreadth = breadth;
        mSpacing = spacing;
        mRatio = ratio;
        mTiles = new Tile[definition.getNumberOfItems()];
        int minimumLeft = vertical ? Integer.MAX_VALUE : 0;
        int minimumTop = vertical ? 0 : Integer.MAX_VALUE;
        int maximumRight = 0;
        int maximumBottom = 0;
        for (int index = 0; index < mTiles.length; index++) {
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
            mTiles[index] =
                    new Tile(
                            index,
                            vertical ? top : left,
                            vertical ? top + height : left + width,
                            left,
                            top,
                            width,
                            height,
                            occupiedWidth,
                            occupiedHeight);
        }
        mByStart = mTiles.clone();
        Arrays.sort(mByStart, TileOrder.INSTANCE);
        mMaxEnds = new int[mTiles.length];
        int max = 0;
        for (int index = 0; index < mByStart.length; index++) {
            max = Math.max(max, mByStart[index].mEnd);
            mMaxEnds[index] = max;
        }
    }

    void intersecting(final long start, final long end, final int limit, final BitSet visible) {
        visible.clear();
        for (int index = firstEndingAfter(start); index < mByStart.length; index++) {
            final Tile tile = mByStart[index];
            if (tile.mStart >= end) break;
            if (tile.mEnd > start && tile.mIndex < limit) visible.set(tile.mIndex);
        }
    }

    private int firstEndingAfter(final long start) {
        int low = 0;
        int high = mByStart.length;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (mMaxEnds[mid] <= start) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    void visibleTiles(
            final GridPatternGroup group,
            final int start,
            final int viewportEnd,
            final int selected,
            final BitSet visible) {
        visible.clear();
        final long left = -(long) start;
        final long right = (long) viewportEnd - start;
        final int limit = group.getLogicalItemCount();
        int index = firstEndingAfter(left);
        int minimumStart = Integer.MIN_VALUE;
        int maximumStart = index == 0 ? Integer.MAX_VALUE : -mMaxEnds[index - 1];
        for (; index < mByStart.length; index++) {
            final Tile tile = mByStart[index];
            if (tile.mStart >= right) {
                minimumStart = Math.max(minimumStart, viewportEnd - tile.mStart);
                break;
            }
            if (tile.mIndex >= limit) continue;
            if (tile.mEnd <= left) {
                maximumStart = Math.min(maximumStart, -tile.mEnd);
                continue;
            }
            visible.set(tile.mIndex);
            minimumStart = Math.max(minimumStart, 1 - tile.mEnd);
            maximumStart = Math.min(maximumStart, viewportEnd - tile.mStart - 1);
        }
        group.rememberViewport(this, viewportEnd, selected, minimumStart, maximumStart);
    }

    boolean matches(final int breadth, final int spacing, final float ratio) {
        return mBreadth == breadth && mSpacing == spacing && Float.compare(mRatio, ratio) == 0;
    }

    Tile tile(final int index) {
        return mTiles[index];
    }

    private enum TileOrder implements Comparator<Tile> {
        INSTANCE;

        @Override
        public int compare(final Tile first, final Tile second) {
            return Integer.compare(first.mStart, second.mStart);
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
