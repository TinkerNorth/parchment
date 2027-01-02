// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;
import android.widget.BaseAdapter;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.ChildTouchGestureListener;
import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class Phase14ControllableListView extends ListView<BaseAdapter> {
    ChildTouchGestureListener mController;
    private int[] mDispatchDrawCounter;
    private boolean[] mCountingDispatchDraw;

    public Phase14ControllableListView(final Context context) {
        super(context);
    }

    public Phase14ControllableListView(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    public Phase14ControllableListView(
            final Context context, final AttributeSet attrs, final int defStyle) {
        super(context, attrs, defStyle);
    }

    void configureDispatchDrawCounter(final int[] counter, final boolean[] enabled) {
        mDispatchDrawCounter = counter;
        mCountingDispatchDraw = enabled;
    }

    @Override
    protected void dispatchDraw(final Canvas canvas) {
        if (mDispatchDrawCounter != null
                && mCountingDispatchDraw != null
                && mCountingDispatchDraw[0]) {
            mDispatchDrawCounter[0]++;
        }
        super.dispatchDraw(canvas);
    }

    @Override
    protected AdapterViewInitializer<View> createAdapterViewInitializer(
            final Context context,
            final boolean pager,
            final AdapterViewManager views,
            final LayoutManager<View> manager,
            final boolean vertical,
            final Drawable divider,
            final int size) {
        final AdapterViewInitializer<View> initializer =
                super.createAdapterViewInitializer(
                        context, pager, views, manager, vertical, divider, size);
        mController = initializer.getChildTouchListener();
        return initializer;
    }
}
