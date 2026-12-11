// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview;

import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.ViewGroup;

/** Cumulative item steps for one adapter generation and measurement environment. */
final class ItemExtentIndex {
    static final int MAX_ROWS = 65_536;
    private final ItemExtentProvider mProvider;
    private final long mGeneration;
    private final int mCount;
    private final ViewGroup mViewport;
    private final int mWidthSpec;
    private final int mHeightSpec;
    private final int mWidth;
    private final int mHeight;
    private final Rect mPadding;
    private final int mLayoutDirection;
    private final Configuration mConfiguration;
    private final int mSpacing;
    private long[] mStarts;

    ItemExtentIndex(
            final ItemExtentProvider provider,
            final int count,
            final ListLayoutManager layout,
            final ViewGroup viewport) {
        mProvider = provider;
        mGeneration = provider.getItemExtentGeneration(viewport, layout.isVerticalScroll());
        mCount = count;
        mWidthSpec = layout.getWidthMeasureSpec();
        mHeightSpec = layout.getHeightMeasureSpec();
        mWidth = viewport.getMeasuredWidth();
        mHeight = viewport.getMeasuredHeight();
        mViewport = viewport;
        mPadding =
                new Rect(
                        viewport.getPaddingLeft(),
                        viewport.getPaddingTop(),
                        viewport.getPaddingRight(),
                        viewport.getPaddingBottom());
        mLayoutDirection = viewport.getLayoutDirection();
        mConfiguration = new Configuration(viewport.getResources().getConfiguration());
        mSpacing = layout.getCellSpacing();
        final long[] starts = new long[count + 1];
        for (int position = 0; position < count; position++) {
            final int extent =
                    provider.getItemExtent(position, viewport, layout.isVerticalScroll());
            if (extent <= 0) return;
            starts[position + 1] = starts[position] + extent + mSpacing;
        }
        mStarts = starts;
    }

    boolean matches(
            final ItemExtentProvider provider, final int count, final ListLayoutManager layout) {
        return provider == mProvider
                && mGeneration
                        == provider.getItemExtentGeneration(mViewport, layout.isVerticalScroll())
                && mCount == count
                && mWidthSpec == layout.getWidthMeasureSpec()
                && mHeightSpec == layout.getHeightMeasureSpec()
                && mWidth == mViewport.getMeasuredWidth()
                && mHeight == mViewport.getMeasuredHeight()
                && mPadding.left == mViewport.getPaddingLeft()
                && mPadding.top == mViewport.getPaddingTop()
                && mPadding.right == mViewport.getPaddingRight()
                && mPadding.bottom == mViewport.getPaddingBottom()
                && mLayoutDirection == mViewport.getLayoutDirection()
                && mConfiguration.equals(mViewport.getResources().getConfiguration());
    }

    void observe(final int position, final int extent) {
        if (mStarts == null) return;
        final long step = mStarts[position + 1] - mStarts[position];
        if (step - mSpacing != extent) mStarts = null;
    }

    boolean isKnown() {
        return mStarts != null;
    }

    long start(final int cell) {
        return mStarts[cell];
    }
}
