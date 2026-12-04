// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.justifiedgridview;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Adapter;
import mobi.parchment.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.ItemAspectRatios;
import mobi.parchment.widget.adapterview.JustifiedLayoutManager;

/**
 * A finite, vertically scrolling collection of aspect-ratio items packed into rows. Adapters may
 * implement {@link ItemAspectRatios} to supply dimensions before binding. A complete row fills the
 * available width. An underfilled final row starts at the leading edge and keeps the target height.
 */
public class JustifiedGridView<A extends Adapter> extends AbstractAdapterView<A, View> {
    private static final int DEFAULT_TARGET_HEIGHT_DP = 120;

    public JustifiedGridView(final Context context) {
        super(context);
    }

    public JustifiedGridView(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    public JustifiedGridView(final Context context, final AttributeSet attrs, final int defStyle) {
        super(context, attrs, defStyle);
    }

    @Override
    protected AdapterViewInitializer<View> getAdapterViewInitializer(
            final Context context, final AttributeSet attrs) {
        final TypedArray values =
                context.obtainStyledAttributes(attrs, R.styleable.JustifiedGridView);
        final int targetHeight;
        final int spacing;
        try {
            final float density = context.getResources().getDisplayMetrics().density;
            final int defaultHeight = Math.round(DEFAULT_TARGET_HEIGHT_DP * density);
            targetHeight =
                    values.getDimensionPixelSize(
                            R.styleable.JustifiedGridView_parchment_targetRowHeight, defaultHeight);
            spacing =
                    values.getDimensionPixelSize(
                            R.styleable.JustifiedGridView_parchment_cellSpacing, 0);
        } finally {
            values.recycle();
        }
        final AdapterViewManager recycler = AdapterViewManager.withExactItemDimensions();
        final JustifiedLayoutManager manager =
                new JustifiedLayoutManager(this, this, recycler, targetHeight, spacing);
        return createAdapterViewInitializer(context, false, recycler, manager, true, null, 0);
    }

    /** Returns the target row height in pixels. The default is 120dp. */
    public int getTargetRowHeight() {
        return ((JustifiedLayoutManager) sceneLayout()).getTargetRowHeight();
    }

    /** Sets the positive target row height in pixels and reflows at the next measure. */
    public void setTargetRowHeight(final int pixels) {
        ((JustifiedLayoutManager) sceneLayout()).setTargetRowHeight(pixels);
    }
}
