// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios;

/**
 * Shared Robolectric adapter test doubles for {@code :library} unit tests: {@link TestAdapter},
 * {@link FixedRows}, {@link FixedExtentRows}, {@link AspectRatioRows}, and {@link
 * NeutralBoxAdapter}.
 */
public final class SharedTestAdapters {

    private static final int NO_LAYOUT_PARAMS = Integer.MIN_VALUE;

    private SharedTestAdapters() {}

    /**
     * Configurable {@link BaseAdapter} producing tagged {@link FrameLayout} items for layout
     * manager, divider, pager, and animator unit tests.
     */
    static class TestAdapter extends BaseAdapter {
        private static final int NO_OVERSIZED_VIEW = -1;

        private final int[] mCellSizes;
        private final boolean mNestedInner;
        private final int mRowBreadth;
        private int mAdapterSize;
        private int mViewSize;
        private boolean mIsVertical;
        private int mOversizedPosition = NO_OVERSIZED_VIEW;
        private int mOversizedViewSize;

        TestAdapter(final int viewSize) {
            this(viewSize, false, viewSize, true, null);
        }

        TestAdapter(final int viewSize, final boolean isVertical) {
            this(viewSize, isVertical, ViewGroup.LayoutParams.MATCH_PARENT, false, null);
        }

        TestAdapter(final int viewSize, final boolean isVertical, final int rowBreadth) {
            this(viewSize, isVertical, rowBreadth, false, null);
        }

        private TestAdapter(
                final int viewSize,
                final boolean isVertical,
                final int rowBreadth,
                final boolean nestedInner,
                final int[] cellSizes) {
            mViewSize = viewSize;
            mIsVertical = isVertical;
            mRowBreadth = rowBreadth;
            mNestedInner = nestedInner;
            mCellSizes = cellSizes;
            if (cellSizes != null) {
                mAdapterSize = cellSizes.length;
            }
        }

        static TestAdapter variableNested(final int[] cellSizes) {
            return new TestAdapter(0, false, 0, true, cellSizes);
        }

        static TestAdapter horizontal(final int viewSize) {
            return new TestAdapter(
                    viewSize, false, ViewGroup.LayoutParams.MATCH_PARENT, false, null);
        }

        static TestAdapter square(final int viewSize) {
            return new TestAdapter(viewSize, false, viewSize, false, null);
        }

        static TestAdapter matchParent() {
            return new TestAdapter(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    false,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    false,
                    null);
        }

        void setAdapterSize(final int adapterSize) {
            mAdapterSize = adapterSize;
            notifyDataSetChanged();
        }

        void setViewSize(final int viewSize, final boolean isVertical) {
            mViewSize = viewSize;
            mIsVertical = isVertical;
        }

        void setOversizedView(final int position, final int viewSize) {
            mOversizedPosition = position;
            mOversizedViewSize = viewSize;
        }

        protected int getViewSize(final int position) {
            if (mCellSizes != null) {
                return mCellSizes[position];
            }
            if (position == mOversizedPosition) {
                return mOversizedViewSize;
            }
            return mViewSize;
        }

        @Override
        public int getCount() {
            return mAdapterSize;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final Context context =
                    parent != null
                            ? parent.getContext()
                            : ApplicationProvider.getApplicationContext();
            final int size = getViewSize(position);
            final FrameLayout outer = new FrameLayout(context);
            outer.setTag(position);
            if (mNestedInner) {
                outer.setLayoutParams(new ViewGroup.LayoutParams(size, size));
                final FrameLayout inner = new FrameLayout(context);
                inner.setLayoutParams(new ViewGroup.LayoutParams(size, size));
                outer.addView(inner);
                return outer;
            }
            final int width = mIsVertical ? mRowBreadth : size;
            final int height = mIsVertical ? size : mRowBreadth;
            outer.setLayoutParams(new ViewGroup.LayoutParams(width, height));
            return outer;
        }
    }

    /**
     * Configurable lightweight fixed-size {@link BaseAdapter} retiring exact-duplicate {@code Rows}
     * / {@code Cards} / {@code Fixed*} adapters across {@code :library} unit tests.
     */
    public static class FixedRows extends BaseAdapter {
        private final int mWidth;
        private final int mHeight;
        private Context mContext;
        int mCount;
        boolean mStableIds;
        long mFirstId;
        private boolean mFocusable;
        private boolean mTagWithPosition;
        private boolean mTagWithId;
        private int mBindCount;

        public FixedRows(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
        }

        public static FixedRows unmeasured(final int count) {
            return new FixedRows(count, NO_LAYOUT_PARAMS, NO_LAYOUT_PARAMS);
        }

        public static FixedRows stable(final int count, final int width, final int height) {
            final FixedRows adapter = new FixedRows(count, width, height);
            adapter.mStableIds = true;
            return adapter;
        }

        public FixedRows withContext(final Context context) {
            mContext = context;
            return this;
        }

        public FixedRows withFirstId(final long firstId) {
            mFirstId = firstId;
            return this;
        }

        public FixedRows withFocusable(final boolean focusable) {
            mFocusable = focusable;
            return this;
        }

        public FixedRows withPositionTag() {
            mTagWithPosition = true;
            return this;
        }

        public FixedRows withIdTag() {
            mTagWithId = true;
            return this;
        }

        public int bindCount() {
            return mBindCount;
        }

        public void resetBindCount() {
            mBindCount = 0;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return mFirstId == 0L ? Integer.valueOf(position) : Long.valueOf(getItemId(position));
        }

        @Override
        public long getItemId(final int position) {
            return mFirstId + position;
        }

        @Override
        public boolean hasStableIds() {
            return mStableIds;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBindCount++;
            final Context context = mContext != null ? mContext : parent.getContext();
            final View row = convertView != null ? convertView : new View(context);
            if (convertView == null) {
                if (mWidth != NO_LAYOUT_PARAMS && mHeight != NO_LAYOUT_PARAMS) {
                    row.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
                }
                if (mFocusable) {
                    row.setFocusable(true);
                    row.setFocusableInTouchMode(true);
                }
            }
            if (mTagWithId) {
                row.setTag(Long.valueOf(getItemId(position)));
            } else if (mTagWithPosition) {
                row.setTag(Integer.valueOf(position));
            }
            return row;
        }
    }

    /** Stable fixed-size adapter also implementing {@link FixedItemExtentProvider}. */
    static final class FixedExtentRows extends FixedRows implements FixedItemExtentProvider {
        private final int mWidthPx;
        private final int mHeightPx;

        FixedExtentRows(final int count, final int widthPx, final int heightPx) {
            super(count, widthPx, heightPx);
            mStableIds = true;
            mWidthPx = widthPx;
            mHeightPx = heightPx;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup parent, final boolean isVertical) {
            return isVertical ? mHeightPx : mWidthPx;
        }
    }

    /** Constant aspect-ratio adapter for Masonry and Justified layout unit tests. */
    static final class AspectRatioRows extends BaseAdapter
            implements ItemAspectRatios, MasonryItemAspectRatios {
        private final int mCount;
        private final float mRatio;

        AspectRatioRows(final int count, final float ratio) {
            mCount = count;
            mRatio = ratio;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return Integer.valueOf(position);
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            return mRatio;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView != null ? convertView : new View(parent.getContext());
        }
    }

    /**
     * Stable-ID card container adapter that verifies recycled views have been reset to neutral
     * motion transforms.
     */
    static final class NeutralBoxAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mItemExtentPx;
        private final int mHorizontalCrossExtentPx;
        private final boolean mVertical;
        private final String mLabelPrefix;
        int mRecycledCount;
        boolean mAllRecycledViewsWereNeutral = true;

        NeutralBoxAdapter(
                final Context context,
                final int count,
                final int itemExtentPx,
                final boolean vertical,
                final int horizontalCrossExtentPx,
                final String labelPrefix) {
            mContext = context;
            mCount = count;
            mItemExtentPx = itemExtentPx;
            mVertical = vertical;
            mHorizontalCrossExtentPx = horizontalCrossExtentPx;
            mLabelPrefix = labelPrefix;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return Integer.valueOf(position);
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (convertView != null) {
                mRecycledCount++;
                if (convertView.getTranslationX() != 0f
                        || convertView.getTranslationY() != 0f
                        || convertView.getTranslationZ() != 0f
                        || convertView.getAlpha() != 1f
                        || convertView.getScaleX() != 1f
                        || convertView.getScaleY() != 1f
                        || convertView.getRotation() != 0f
                        || convertView.getRotationX() != 0f
                        || convertView.getRotationY() != 0f) {
                    mAllRecycledViewsWereNeutral = false;
                }
            }
            final FrameLayout container =
                    convertView instanceof FrameLayout
                            ? (FrameLayout) convertView
                            : new FrameLayout(mContext);
            if (container.getChildCount() == 0) {
                container.addView(new TextView(mContext));
            }
            ((TextView) container.getChildAt(0)).setText(mLabelPrefix + position);
            final int width = mVertical ? ViewGroup.LayoutParams.MATCH_PARENT : mItemExtentPx;
            final int height = mVertical ? mItemExtentPx : mHorizontalCrossExtentPx;
            container.setLayoutParams(new ViewGroup.LayoutParams(width, height));
            return container;
        }
    }
}
