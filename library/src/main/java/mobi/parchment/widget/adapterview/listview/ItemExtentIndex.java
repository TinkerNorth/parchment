// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview;

import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.ViewGroup;

/** Cumulative item steps for one adapter generation and measurement environment. */
final class ItemExtentIndex {
    static final int MAX_ROWS = 65_536;
    private static final long NO_TOTAL = -1L;
    private static final long NO_START = -1L;

    private final ItemExtentProvider mProvider;
    private final boolean mVertical;
    private final boolean mCircular;
    private long mGeneration;
    private long mTotal = NO_TOTAL;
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
    private MeasuredRows mMeasured;

    ItemExtentIndex(
            final ItemExtentProvider provider,
            final int count,
            final ListLayoutManager layout,
            final ViewGroup viewport) {
        mProvider = provider;
        mVertical = layout.isVerticalScroll();
        mCircular = layout.isCircularScroll();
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
        if (mRetired || mCount <= 0) {
            return;
        }
        final long total = mProvider.getItemExtentPrefix(mCount, mViewport, mVertical);
        if (mRetired) {
            return;
        }
        if (isTotalInRange(total)) {
            final long startPrefix = mProvider.getItemExtentPrefix(0, mViewport, mVertical);
            if (mRetired) {
                return;
            }
            if (startPrefix == 0L) {
                mTotal = total;
                return;
            }
        }
        final boolean prefixRejected = total != NO_TOTAL;
        if (mCount <= MAX_ROWS && buildPerItemTable()) {
            return;
        }
        if (prefixRejected && !mRetired) {
            ensureMeasuredRows();
        }
    }

    private boolean isTotalInRange(final long total) {
        final long maxTotal = (long) mCount * Integer.MAX_VALUE;
        final boolean atLeastCount = total >= mCount;
        final boolean withinMax = total <= maxTotal;
        return atLeastCount && withinMax;
    }

    private boolean buildPerItemTable() {
        final long[] starts = new long[mCount + 1];
        for (int position = 0; position < mCount; position++) {
            final int extent = mProvider.getItemExtent(position, mViewport, mVertical);
            if (extent <= 0 || mRetired) {
                return false;
            }
            starts[position + 1] = starts[position] + extent + mSpacing;
        }
        mStarts = starts;
        return true;
    }

    boolean matches(
            final ItemExtentProvider provider, final int count, final ListLayoutManager layout) {
        final boolean sameProvider = provider == mProvider;
        if (!sameProvider) {
            return false;
        }
        final boolean vertical = layout.isVerticalScroll();
        final long generation = provider.getItemExtentGeneration(mViewport, vertical);
        final boolean sameGeneration = mGeneration == generation;
        final boolean sameDimensions =
                mCount == count
                        && mVertical == vertical
                        && mCircular == layout.isCircularScroll()
                        && mSpacing == layout.getCellSpacing()
                        && mWidthSpec == layout.getWidthMeasureSpec()
                        && mHeightSpec == layout.getHeightMeasureSpec()
                        && mWidth == mViewport.getMeasuredWidth()
                        && mHeight == mViewport.getMeasuredHeight();
        final boolean sameEnvironment =
                mPadding.left == mViewport.getPaddingLeft()
                        && mPadding.top == mViewport.getPaddingTop()
                        && mPadding.right == mViewport.getPaddingRight()
                        && mPadding.bottom == mViewport.getPaddingBottom()
                        && mLayoutDirection == mViewport.getLayoutDirection()
                        && mConfiguration.equals(mViewport.getResources().getConfiguration());
        return sameGeneration && sameDimensions && sameEnvironment;
    }

    void observe(final int position, final int extent) {
        if (mRetired) {
            return;
        }
        if (mMeasured != null) {
            mMeasured.observe(position, extent, mSpacing);
            return;
        }
        if (!isKnown()) {
            return;
        }
        final boolean outOfRange = position < 0 || position >= mCount;
        if (outOfRange) {
            invalidateKnownExtents();
            return;
        }
        final boolean hadPrefix = mTotal >= 0L;
        final long cellStart = start(position);
        final long nextStart = start(position + 1);
        if (mRetired) {
            return;
        }
        final boolean missingBoundary = cellStart < 0L || nextStart < 0L;
        final long expected = missingBoundary ? NO_START : nextStart - cellStart - mSpacing;
        final boolean extentMatches = !missingBoundary && expected == extent;
        if (extentMatches) {
            return;
        }
        invalidateKnownExtents();
        if (hadPrefix) {
            final MeasuredRows measured = ensureMeasuredRows();
            if (measured != null) {
                measured.observe(position, extent, mSpacing);
            }
        }
    }

    private void invalidateKnownExtents() {
        mStarts = null;
        mTotal = NO_TOTAL;
    }

    private void failPrefixIndex() {
        mTotal = NO_TOTAL;
        if (!mRetired) {
            ensureMeasuredRows();
        }
    }

    private MeasuredRows ensureMeasuredRows() {
        if (mCircular || mRetired) {
            return null;
        }
        if (mMeasured == null) {
            mMeasured = new MeasuredRows();
        }
        return mMeasured;
    }

    MeasuredRows measured() {
        return mRetired ? null : mMeasured;
    }

    boolean isKnown() {
        final boolean hasTable = mStarts != null;
        final boolean hasPrefix = mTotal >= 0L;
        return !mRetired && (hasTable || hasPrefix);
    }

    long start(final int cell) {
        final boolean outOfRange = cell < 0 || cell > mCount;
        if (mRetired || outOfRange) {
            return NO_START;
        }
        if (mStarts != null) {
            return mStarts[cell];
        }
        if (mTotal < 0L) {
            return NO_START;
        }
        final long prefix = prefixAt(cell);
        final int remaining = mCount - cell;
        if (mRetired || isPrefixOutOfBounds(cell, prefix, remaining)) {
            failPrefixIndex();
            return NO_START;
        }
        return prefix + (long) cell * mSpacing;
    }

    private long prefixAt(final int cell) {
        if (cell == mCount) {
            return mTotal;
        }
        if (cell == 0) {
            return 0L;
        }
        return mProvider.getItemExtentPrefix(cell, mViewport, mVertical);
    }

    private boolean isPrefixOutOfBounds(final int cell, final long prefix, final int remaining) {
        final long maxPrefix = (long) cell * Integer.MAX_VALUE;
        final long maxRemaining = (long) remaining * Integer.MAX_VALUE;
        final boolean belowMinimum = prefix < cell;
        final boolean aboveMaximum = prefix > maxPrefix;
        final boolean leavesTooLittle = prefix > mTotal - remaining;
        final boolean leavesTooMuch = mTotal - prefix > maxRemaining;
        return belowMinimum || aboveMaximum || leavesTooLittle || leavesTooMuch;
    }

    void retire() {
        mRetired = true;
        invalidateKnownExtents();
        mMeasured = null;
    }
}
