// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;
import mobi.parchment.sample.R;

public final class SpotlightRow extends LinearLayout {
    public SpotlightRow(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(final int width, final int height) {
        final View carousel = findViewById(R.id.open_carousel);
        final View mosaic = findViewById(R.id.open_mosaic);
        final int gap = getResources().getDimensionPixelSize(R.dimen.suite_space_md);
        final int minimum =
                Math.max(
                        labelWidth(findViewById(R.id.carousel_label)),
                        labelWidth(findViewById(R.id.mosaic_label)));
        final boolean sideBySide = MeasureSpec.getSize(width) >= minimum * 2 + gap;
        setOrientation(sideBySide ? HORIZONTAL : VERTICAL);
        size(carousel, sideBySide);
        size(mosaic, sideBySide);
        super.onMeasure(width, height);
    }

    private static int labelWidth(final View label) {
        final int free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        label.measure(free, free);
        return label.getMeasuredWidth();
    }

    private static void size(final View card, final boolean sideBySide) {
        final LayoutParams params = (LayoutParams) card.getLayoutParams();
        params.width = sideBySide ? 0 : LayoutParams.MATCH_PARENT;
        params.weight = sideBySide ? 1 : 0;
    }
}
