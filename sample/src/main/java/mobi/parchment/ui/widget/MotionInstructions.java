// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.ScrollView;

/** Caps the portrait instructions strip so the collection viewport always keeps room to swipe. */
public final class MotionInstructions extends ScrollView {
    private static final float MAX_PORTRAIT_HEIGHT_FRACTION = 0.5f;

    public MotionInstructions(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
        final int heightSpec;
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.AT_MOST) {
            final int maxHeight =
                    Math.max(
                            1,
                            Math.round(
                                    MeasureSpec.getSize(heightMeasureSpec)
                                            * MAX_PORTRAIT_HEIGHT_FRACTION));
            heightSpec = MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST);
        } else {
            heightSpec = heightMeasureSpec;
        }
        super.onMeasure(widthMeasureSpec, heightSpec);
    }
}
