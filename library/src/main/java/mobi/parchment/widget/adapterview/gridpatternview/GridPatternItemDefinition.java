// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

/**
 * Immutable grid-unit placement and span of one tile inside a {@link GridPatternGroupDefinition}.
 */
public class GridPatternItemDefinition {

    private final int mTop;
    private final int mLeft;
    private final int mHeight;
    private final int mWidth;

    /**
     * Creates a tile definition in grid units.
     *
     * @param top starting row index
     * @param left starting column index
     * @param height row span
     * @param width column span
     */
    public GridPatternItemDefinition(
            final int top, final int left, final int height, final int width) {
        mTop = top;
        mLeft = left;
        mHeight = height;
        mWidth = width;
    }

    /**
     * Returns the starting row index in grid units.
     *
     * @return starting row index
     */
    public int getTop() {
        return mTop;
    }

    /**
     * Returns the starting column index in grid units.
     *
     * @return starting column index
     */
    public int getLeft() {
        return mLeft;
    }

    /**
     * Returns the row span in grid units.
     *
     * @return row span
     */
    public int getHeight() {
        return mHeight;
    }

    /**
     * Returns the column span in grid units.
     *
     * @return column span
     */
    public int getWidth() {
        return mWidth;
    }
}
