// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import mobi.parchment.R;
import mobi.parchment.widget.adapterview.Attributes;

/** Parsed XML attributes for {@link GridPatternView}. */
public class GridPatternAttributes extends Attributes {

    private final float mRatio;

    private static class DefaultValues {
        private static final float RATIO = 1.0f;
    }

    /**
     * Parses grid-pattern XML attributes.
     *
     * @param context view context
     * @param attributeSet XML attribute set, or {@code null}
     */
    public GridPatternAttributes(Context context, AttributeSet attributeSet) {
        super(context, attributeSet);
        if (attributeSet != null) {
            final TypedArray typedArray =
                    context.obtainStyledAttributes(attributeSet, R.styleable.GridPatternView, 0, 0);

            try {

                final float ratio =
                        typedArray.getFloat(
                                R.styleable.GridPatternView_parchment_ratio, DefaultValues.RATIO);
                mRatio = ratio;
            } finally {
                typedArray.recycle();
            }
        } else {
            mRatio = DefaultValues.RATIO;
        }
    }

    /**
     * Returns the tile aspect ratio along the scrolling axis.
     *
     * @return positive height-to-width ratio per unit tile
     */
    public float getRatio() {
        return mRatio;
    }
}
