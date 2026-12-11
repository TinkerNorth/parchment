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
    private final boolean mVertical;
    private long mGeneration;
    private long mTotal = -1;
    private boolean mRetired;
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
        mVertical = layout.isVerticalScroll();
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
    }

    void build() {
        mGeneration = mProvider.getItemExtentGeneration(mViewport, mVertical);
        if (mRetired) return;
        final long total = mProvider.getItemExtentPrefix(mCount, mViewport, mVertical);
        if (mRetired) return;
        if (total >= mCount && total <= (long) mCount * Integer.MAX_VALUE) {
            if (mProvider.getItemExtentPrefix(0, mViewport, mVertical) == 0 && !mRetired) {
                mTotal = total;
                return;
            }
        }
        if (mRetired || mCount > MAX_ROWS) return;
        final long[] starts = new long[mCount + 1];
        for (int position = 0; position < mCount; position++) {
            final int extent = mProvider.getItemExtent(position, mViewport, mVertical);
            if (extent <= 0 || mRetired) return;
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
        if (!isKnown()) return;
        if (position < 0
                || position >= mCount
                || start(position + 1) - start(position) - mSpacing != extent) {
            mStarts = null;
            mTotal = -1;
        }
    }

    boolean isKnown() {
        return !mRetired && (mStarts != null || mTotal >= 0);
    }

    long start(final int cell) {
        if (mRetired) return -1;
        if (mStarts != null) return mStarts[cell];
        if (mTotal < 0) return -1;
        final long prefix =
                cell == mCount
                        ? mTotal
                        : cell == 0 ? 0 : mProvider.getItemExtentPrefix(cell, mViewport, mVertical);
        final int remaining = mCount - cell;
        if (mRetired
                || prefix < cell
                || prefix > (long) cell * Integer.MAX_VALUE
                || prefix > mTotal - remaining
                || mTotal - prefix > (long) remaining * Integer.MAX_VALUE) {
            mTotal = -1;
            return -1;
        }
        return prefix + (long) cell * mSpacing;
    }

    void retire() {
        mRetired = true;
    }
}
