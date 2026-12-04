// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.masonrygridview;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Adapter;
import mobi.parchment.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.MasonryLayoutManager;

/**
 * A finite, vertically scrolling collection that places each item in the shortest column. Adapters
 * may implement {@link MasonryItemAspectRatios} to specify photo dimensions.
 */
public class MasonryGridView<A extends Adapter> extends AbstractAdapterView<A, View> {
    private static final int DEFAULT_LANES = 2;

    public MasonryGridView(final Context context) {
        super(context);
    }

    public MasonryGridView(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    public MasonryGridView(final Context context, final AttributeSet attrs, final int defStyle) {
        super(context, attrs, defStyle);
    }

    @Override
    protected AdapterViewInitializer<View> getAdapterViewInitializer(
            final Context context, final AttributeSet attrs) {
        final TypedArray values =
                context.obtainStyledAttributes(attrs, R.styleable.MasonryGridView);
        final int lanes;
        final int spacing;
        try {
            lanes =
                    values.getInt(
                            R.styleable.MasonryGridView_parchment_numberOfViewsPerCell,
                            DEFAULT_LANES);
            spacing =
                    values.getDimensionPixelSize(
                            R.styleable.MasonryGridView_parchment_cellSpacing, 0);
        } finally {
            values.recycle();
        }
        final AdapterViewManager recycler = AdapterViewManager.withExactItemDimensions();
        final MasonryLayoutManager manager =
                new MasonryLayoutManager(this, this, recycler, lanes, spacing);
        return createAdapterViewInitializer(context, false, recycler, manager, true, null, 0);
    }

    /** Returns the configured number of columns. */
    public int getLaneCount() {
        return ((MasonryLayoutManager) sceneLayout()).getLaneCount();
    }

    /** Sets a positive fixed column count and reflows the collection at the next measure. */
    public void setFixedLaneCount(final int count) {
        ((MasonryLayoutManager) sceneLayout()).setFixedLaneCount(count);
    }
}
