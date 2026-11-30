// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.view.ViewGroup;

/** Tile bounds and occupied extents for each possible final, partially populated group. */
final class PatternGeometry {
    private final int mBreadth;
    private final int mSpacing;
    private final float mRatio;
    private final Tile[] mTiles;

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
            final int left = definition.getItemLeft(viewport, spacing, ratio, index);
            final int top = definition.getItemTop(viewport, spacing, ratio, index);
            final int width = definition.getItemWidth(viewport, spacing, ratio, index);
            final int height = definition.getItemHeight(viewport, spacing, ratio, index);
            final int leftOffset = definition.getLeftOffset(viewport, spacing, ratio, index);
            final int topOffset = definition.getTopOffset(viewport, spacing, ratio, index);
            minimumLeft = Math.min(minimumLeft, leftOffset);
            minimumTop = Math.min(minimumTop, topOffset);
            maximumRight = Math.max(maximumRight, leftOffset + width);
            maximumBottom = Math.max(maximumBottom, topOffset + height);
            final int occupiedWidth = maximumRight - minimumLeft;
            final int occupiedHeight = maximumBottom - minimumTop;
            mTiles[index] = new Tile(left, top, width, height, occupiedWidth, occupiedHeight);
        }
    }

    boolean matches(final int breadth, final int spacing, final float ratio) {
        return mBreadth == breadth && mSpacing == spacing && Float.compare(mRatio, ratio) == 0;
    }

    Tile tile(final int index) {
        return mTiles[index];
    }

    static final class Tile {
        final int mLeft;
        final int mTop;
        final int mWidth;
        final int mHeight;
        final int mOccupiedWidth;
        final int mOccupiedHeight;

        private Tile(
                final int left,
                final int top,
                final int width,
                final int height,
                final int occupiedWidth,
                final int occupiedHeight) {
            mLeft = left;
            mTop = top;
            mWidth = width;
            mHeight = height;
            mOccupiedWidth = occupiedWidth;
            mOccupiedHeight = occupiedHeight;
        }
    }
}
