// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;

/** A real input and drawing window over an adapter row that retains its full measured size. */
final class CarouselWindow extends ViewGroup implements RowLifecycle {
    private final Rect mVisible = new Rect();
    private View mContent;

    CarouselWindow(final Context context) {
        super(context);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    static View contentOf(final View row) {
        return row instanceof CarouselWindow ? ((CarouselWindow) row).mContent : row;
    }

    @Override
    protected void onMeasure(final int width, final int height) {
        final int w = MeasureSpec.getSize(width), h = MeasureSpec.getSize(height);
        if (mContent != null
                && (mContent.isLayoutRequested()
                        || mContent.getMeasuredWidth() != w
                        || mContent.getMeasuredHeight() != h)) mContent.measure(width, height);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onLayout(
            final boolean changed,
            final int left,
            final int top,
            final int right,
            final int bottom) {
        if (mContent == null) return;
        final int full = mContent.getMeasuredWidth();
        final int shift = -(full - (right - left)) / 2;
        final int height = mContent.getMeasuredHeight();
        if (mContent.isLayoutRequested()
                || mContent.getWidth() != full
                || mContent.getHeight() != height) mContent.layout(shift, 0, shift + full, height);
        else mContent.offsetLeftAndRight(shift - mContent.getLeft());
    }

    @Override
    public void addFocusables(final ArrayList<View> views, final int direction, final int mode) {
        final int start = views.size();
        super.addFocusables(views, direction, mode);
        if (isCropped()) {
            for (int i = views.size() - 1; i >= start; i--) {
                if (!views.get(i).getLocalVisibleRect(mVisible)) views.remove(i);
            }
        }
    }

    @Override
    protected boolean onRequestFocusInDescendants(final int direction, final Rect previous) {
        if (!isCropped()) return super.onRequestFocusInDescendants(direction, previous);
        final ArrayList<View> visible = getFocusables(direction);
        final boolean forward = (direction & FOCUS_FORWARD) != 0;
        for (int i = 0; i < visible.size(); i++) {
            final View child = visible.get(forward ? i : visible.size() - 1 - i);
            if (child != this && child.requestFocus(direction, previous)) return true;
        }
        return false;
    }

    private boolean isCropped() {
        return mContent != null && getWidth() < mContent.getWidth();
    }

    private void releaseContent() {
        if (mContent.getParent() != this) return;
        removeView(mContent);
        mContent.offsetLeftAndRight(-mContent.getLeft());
    }

    @Override
    public void onRowUnbound() {
        releaseContent();
        if (mContent instanceof RowLifecycle) ((RowLifecycle) mContent).onRowUnbound();
    }

    @Override
    public void onRowReleased() {
        releaseContent();
        if (mContent instanceof RowLifecycle) ((RowLifecycle) mContent).onRowReleased();
    }

    static final class Recycler extends AdapterViewManager {
        Recycler() {
            super(true);
        }

        @Override
        View adapterContent(final View view) {
            return contentOf(view);
        }

        @Override
        View bindView(
                final int position,
                final View convert,
                final ViewGroup host,
                final int width,
                final int height,
                final BindingGeneration generation) {
            final CarouselWindow old = (CarouselWindow) convert;
            final View raw = old == null ? null : old.mContent;
            if (old != null) old.releaseContent();
            final View bound = super.bindView(position, raw, host, width, height, generation);
            if (bound == null) return null;
            final CarouselWindow window =
                    bound == raw ? old : new CarouselWindow(host.getContext());
            window.mContent = bound;
            window.addView(bound);
            return window;
        }
    }
}
