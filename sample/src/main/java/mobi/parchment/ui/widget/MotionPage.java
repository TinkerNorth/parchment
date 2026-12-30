// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import androidx.core.widget.NestedScrollView;
import mobi.parchment.sample.R;

public final class MotionPage extends NestedScrollView {
    public MotionPage(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    public boolean onInterceptTouchEvent(final MotionEvent event) {
        return (canScrollVertically(1) || canScrollVertically(-1))
                && super.onInterceptTouchEvent(event);
    }

    @Override
    public void onNestedPreScroll(
            final View target, final int dx, final int dy, final int[] consumed, final int type) {
        final int returnToGrid = Math.max(-getScrollY(), Math.min(0, dy));
        scrollBy(0, returnToGrid);
        consumed[1] = returnToGrid;
    }

    @Override
    protected void onMeasure(final int widthSpec, final int heightSpec) {
        findViewById(R.id.parchment_view).getLayoutParams().height =
                MeasureSpec.getSize(heightSpec);
        super.onMeasure(widthSpec, heightSpec);
    }
}
