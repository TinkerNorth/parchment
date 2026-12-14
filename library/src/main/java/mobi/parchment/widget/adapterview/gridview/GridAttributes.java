// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import mobi.parchment.R;
import mobi.parchment.widget.adapterview.Attributes;

/** Parsed XML attributes for {@link GridView}. */
public class GridAttributes extends Attributes {

    private final int mNumberOfViewsPerCell;
    private final GridLaneSizing mLaneSizing;
    private boolean mIsLeft;
    private boolean mIsRight;
    private boolean mIsTop;
    private boolean mIsBottom;

    private static class DefaultValues {
        private static final int NUMBER_OF_VIEWS_PER_CELL = 1;
        private static final int GRAVITY = Gravity.TOP;
    }

    /**
     * Parses grid attributes from XML.
     *
     * @param context view context
     * @param attributeSet XML attribute set, or {@code null}
     */
    public GridAttributes(Context context, AttributeSet attributeSet) {
        super(context, attributeSet);
        if (attributeSet != null) {
            final TypedArray typedArray =
                    context.obtainStyledAttributes(attributeSet, R.styleable.GridView, 0, 0);

            try {
                final int numberOfColumns =
                        typedArray.getInteger(
                                R.styleable.GridView_parchment_numberOfViewsPerCell,
                                DefaultValues.NUMBER_OF_VIEWS_PER_CELL);
                mNumberOfViewsPerCell =
                        Math.max(numberOfColumns, DefaultValues.NUMBER_OF_VIEWS_PER_CELL);

                mLaneSizing = readLaneSizing(typedArray);

                final int gravity =
                        typedArray.getInt(
                                R.styleable.GridView_parchment_gravity, DefaultValues.GRAVITY);
                setGravityValues(gravity);

            } finally {
                typedArray.recycle();
            }
        } else {
            setGravityValues(DefaultValues.GRAVITY);
            mNumberOfViewsPerCell = DefaultValues.NUMBER_OF_VIEWS_PER_CELL;
            mLaneSizing = GridLaneSizing.fixed(mNumberOfViewsPerCell);
        }
    }

    private GridLaneSizing readLaneSizing(final TypedArray attributes) {
        final int attribute = R.styleable.GridView_parchment_minLaneSize;
        if (!attributes.hasValue(attribute)) return GridLaneSizing.fixed(mNumberOfViewsPerCell);
        final int minimumSize = attributes.getDimensionPixelSize(attribute, 0);
        return GridLaneSizing.adaptive(minimumSize, (int) getCellSpacing());
    }

    GridLaneSizing getLaneSizing() {
        return mLaneSizing;
    }

    private void setGravityValues(int gravity) {
        mIsLeft = (gravity & Gravity.LEFT) != 0x0;
        mIsRight = (gravity & Gravity.RIGHT) != 0x0 && !mIsLeft;
        mIsTop = (gravity & Gravity.TOP) != 0x0;
        mIsBottom = (gravity & Gravity.BOTTOM) != 0x0 && !mIsTop;
    }

    /**
     * Returns the configured number of views per grid row or column.
     *
     * @return positive lane count
     */
    public int getNumberOfViewsPerCell() {
        return mNumberOfViewsPerCell;
    }

    /**
     * Returns whether left gravity is enabled.
     *
     * @return {@code true} when left-aligned
     */
    public boolean isLeft() {
        return mIsLeft;
    }

    /**
     * Returns whether right gravity is enabled.
     *
     * @return {@code true} when right-aligned
     */
    public boolean isRight() {
        return mIsRight;
    }

    /**
     * Returns whether top gravity is enabled.
     *
     * @return {@code true} when top-aligned
     */
    public boolean isTop() {
        return mIsTop;
    }

    /**
     * Returns whether bottom gravity is enabled.
     *
     * @return {@code true} when bottom-aligned
     */
    public boolean isBottom() {
        return mIsBottom;
    }
}
