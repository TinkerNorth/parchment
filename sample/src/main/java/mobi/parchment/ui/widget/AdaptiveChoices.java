// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.RadioGroup;

/** Keeps a choice group on one line when its labels fit at the current font scale. */
public final class AdaptiveChoices extends RadioGroup {
    public AdaptiveChoices(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
        final int unconstrained = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        int width = getPaddingLeft() + getPaddingRight();
        for (int i = 0; i < getChildCount(); i++) {
            final View choice = getChildAt(i);
            if (choice.getVisibility() == GONE) continue;
            choice.measure(unconstrained, unconstrained);
            width += choice.getMeasuredWidth();
        }
        setOrientation(
                MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                                || width <= MeasureSpec.getSize(widthMeasureSpec)
                        ? HORIZONTAL
                        : VERTICAL);
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
}
