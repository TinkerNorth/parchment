// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.robolectric.util.ReflectionHelpers;

final class ProfileViews {

    static final int ITEM_COUNT = 1200;
    static final int CAROUSEL_WIDTH = 192;
    static final int CAROUSEL_HEIGHT = 128;
    static final int CAROUSEL_PAGE_SIZE = 3;
    static final int LIST_WIDTH = 480;
    static final int LIST_HEIGHT = 128;
    static final int LIST_CARD_WIDTH = 64;

    private ProfileViews() {}

    static List<GridPatternItemDefinition> carouselPattern() {
        final GridPatternItemDefinition hero = new GridPatternItemDefinition(0, 0, 2, 2);
        final GridPatternItemDefinition topSmall = new GridPatternItemDefinition(0, 2, 1, 1);
        final GridPatternItemDefinition bottomSmall = new GridPatternItemDefinition(1, 2, 1, 1);
        return Arrays.asList(hero, topSmall, bottomSmall);
    }

    static boolean isPrefetchScheduled(final AbstractAdapterView<?, ?> host) {
        final AdjacentPrefetch prefetch = ReflectionHelpers.getField(host, "mPrefetch");
        if (prefetch == null) {
            return false;
        }
        final Boolean scheduled = ReflectionHelpers.getField(prefetch, "mScheduled");
        return Boolean.TRUE.equals(scheduled);
    }

    static void layoutExact(final View view, final int width, final int height) {
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, width, height);
    }

    static final class OperationCounters {
        int mInvalidates;
        int mRequestLayouts;
        int mAddViewInLayouts;
        int mRemoveViewInLayouts;
        int mDetachViewFromParents;
        int mAttachViewToParents;
        int mRemoveDetachedViews;
        int mChildDetachedFromWindow;
        int mChildAttachedToWindow;
        int mChildMeasures;
        int mChildLayouts;
        int mRowUnbounds;
        int mRowReleases;
        int mBinds;
        int mCreates;

        void reset() {
            mInvalidates = 0;
            mRequestLayouts = 0;
            mAddViewInLayouts = 0;
            mRemoveViewInLayouts = 0;
            mDetachViewFromParents = 0;
            mAttachViewToParents = 0;
            mRemoveDetachedViews = 0;
            mChildDetachedFromWindow = 0;
            mChildAttachedToWindow = 0;
            mChildMeasures = 0;
            mChildLayouts = 0;
            mRowUnbounds = 0;
            mRowReleases = 0;
            mBinds = 0;
            mCreates = 0;
        }
    }

    public static final class ProfileGridPatternView extends GridPatternView<Adapter> {
        final OperationCounters mCounters = new OperationCounters();
        LayoutManager<GridPatternGroup> mLayoutManager;

        public ProfileGridPatternView(final Context context) {
            super(context);
        }

        public ProfileGridPatternView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        public ProfileGridPatternView(
                final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
        }

        @Override
        protected AdapterViewInitializer<GridPatternGroup> createAdapterViewInitializer(
                final Context context,
                final boolean isViewPager,
                final AdapterViewManager adapterViewManager,
                final LayoutManager<GridPatternGroup> layoutManager,
                final boolean isVerticalScroll,
                final Drawable divider,
                final int dividerSize) {
            mLayoutManager = layoutManager;
            return super.createAdapterViewInitializer(
                    context,
                    isViewPager,
                    adapterViewManager,
                    layoutManager,
                    isVerticalScroll,
                    divider,
                    dividerSize);
        }

        @Override
        public void invalidate() {
            if (mCounters != null) {
                mCounters.mInvalidates++;
            }
            super.invalidate();
        }

        @Override
        public void requestLayout() {
            if (mCounters != null) {
                mCounters.mRequestLayouts++;
            }
            super.requestLayout();
        }

        @Override
        protected boolean addViewInLayout(
                final View child,
                final int index,
                final LayoutParams params,
                final boolean preventRequestLayout) {
            mCounters.mAddViewInLayouts++;
            return super.addViewInLayout(child, index, params, preventRequestLayout);
        }

        @Override
        public void removeViewInLayout(final View view) {
            mCounters.mRemoveViewInLayouts++;
            super.removeViewInLayout(view);
        }

        @Override
        protected void detachViewFromParent(final View child) {
            mCounters.mDetachViewFromParents++;
            super.detachViewFromParent(child);
        }

        @Override
        protected void attachViewToParent(
                final View child, final int index, final LayoutParams params) {
            mCounters.mAttachViewToParents++;
            super.attachViewToParent(child, index, params);
        }

        @Override
        protected void removeDetachedView(final View child, final boolean animate) {
            mCounters.mRemoveDetachedViews++;
            super.removeDetachedView(child, animate);
        }

        void runAnimationFrame() {
            onAnimationFrame();
        }
    }

    public static final class ProfileListView extends ListView<Adapter> {
        final OperationCounters mCounters = new OperationCounters();
        LayoutManager<View> mLayoutManager;

        public ProfileListView(final Context context) {
            super(context);
        }

        public ProfileListView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        public ProfileListView(
                final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
        }

        @Override
        protected AdapterViewInitializer<View> createAdapterViewInitializer(
                final Context context,
                final boolean isViewPager,
                final AdapterViewManager adapterViewManager,
                final LayoutManager<View> layoutManager,
                final boolean isVerticalScroll,
                final Drawable divider,
                final int dividerSize) {
            mLayoutManager = layoutManager;
            return super.createAdapterViewInitializer(
                    context,
                    isViewPager,
                    adapterViewManager,
                    layoutManager,
                    isVerticalScroll,
                    divider,
                    dividerSize);
        }

        @Override
        public void invalidate() {
            if (mCounters != null) {
                mCounters.mInvalidates++;
            }
            super.invalidate();
        }

        @Override
        public void requestLayout() {
            if (mCounters != null) {
                mCounters.mRequestLayouts++;
            }
            super.requestLayout();
        }

        @Override
        protected boolean addViewInLayout(
                final View child,
                final int index,
                final LayoutParams params,
                final boolean preventRequestLayout) {
            mCounters.mAddViewInLayouts++;
            return super.addViewInLayout(child, index, params, preventRequestLayout);
        }

        @Override
        public void removeViewInLayout(final View view) {
            mCounters.mRemoveViewInLayouts++;
            super.removeViewInLayout(view);
        }

        @Override
        protected void detachViewFromParent(final View child) {
            mCounters.mDetachViewFromParents++;
            super.detachViewFromParent(child);
        }

        @Override
        protected void attachViewToParent(
                final View child, final int index, final LayoutParams params) {
            mCounters.mAttachViewToParents++;
            super.attachViewToParent(child, index, params);
        }

        @Override
        protected void removeDetachedView(final View child, final boolean animate) {
            mCounters.mRemoveDetachedViews++;
            super.removeDetachedView(child, animate);
        }

        void runAnimationFrame() {
            onAnimationFrame();
        }
    }

    static final class ProfileCard extends View implements RowLifecycle {
        private final OperationCounters mCounters;
        int mPosition = LayoutManager.INVALID_POSITION;
        int mDetaches;
        int mAttaches;
        int mMeasures;
        int mUnbounds;
        int mReleases;

        ProfileCard(final Context context, final OperationCounters counters) {
            super(context);
            mCounters = counters;
        }

        @Override
        protected void onDetachedFromWindow() {
            mDetaches++;
            mCounters.mChildDetachedFromWindow++;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onAttachedToWindow() {
            mAttaches++;
            mCounters.mChildAttachedToWindow++;
            super.onAttachedToWindow();
        }

        @Override
        protected void onMeasure(final int widthSpec, final int heightSpec) {
            mMeasures++;
            mCounters.mChildMeasures++;
            super.onMeasure(widthSpec, heightSpec);
        }

        @Override
        public void layout(final int left, final int top, final int right, final int bottom) {
            mCounters.mChildLayouts++;
            super.layout(left, top, right, bottom);
        }

        @Override
        public void onRowUnbound() {
            mUnbounds++;
            mCounters.mRowUnbounds++;
        }

        @Override
        public void onRowReleased() {
            mReleases++;
            mCounters.mRowReleases++;
        }
    }

    static final class ProfileAdapter extends IncrementalAdapter {
        private final OperationCounters mCounters;
        private final boolean mCarouselTypes;
        private final int mCardWidth;
        private final int mCardHeight;
        private boolean mStableIds = true;
        private int mRevision;

        ProfileAdapter(
                final OperationCounters counters,
                final boolean carouselTypes,
                final int cardWidth,
                final int cardHeight) {
            mCounters = counters;
            mCarouselTypes = carouselTypes;
            mCardWidth = cardWidth;
            mCardHeight = cardHeight;
        }

        void setStableIds(final boolean stableIds) {
            mStableIds = stableIds;
        }

        void incrementRevision() {
            mRevision++;
        }

        String label(final int position) {
            return position + "/" + mRevision + "/" + getItemViewType(position);
        }

        @Override
        public boolean hasStableIds() {
            return mStableIds;
        }

        @Override
        public int getCount() {
            return ITEM_COUNT;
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
        public int getViewTypeCount() {
            return mCarouselTypes ? 2 : 1;
        }

        @Override
        public int getItemViewType(final int position) {
            if (!mCarouselTypes) {
                return 0;
            }
            final boolean isHero = position % CAROUSEL_PAGE_SIZE == 0;
            return isHero ? 0 : 1;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mCounters.mBinds++;
            final ProfileCard card;
            if (convertView == null) {
                mCounters.mCreates++;
                card = new ProfileCard(parent.getContext(), mCounters);
                card.setFocusable(true);
                card.setFocusableInTouchMode(true);
                if (mCardWidth != 0 && mCardHeight != 0) {
                    card.setLayoutParams(new ViewGroup.LayoutParams(mCardWidth, mCardHeight));
                }
            } else {
                card = (ProfileCard) convertView;
            }
            card.mPosition = position;
            card.setContentDescription(label(position));
            return card;
        }
    }
}
