// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.os.Parcelable;
import android.util.LongSparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.benchmark.NestedShelfWorkloads.NestedRig;
import mobi.parchment.widget.adapterview.IncrementalAdapter;

final class NestedShelfRigs {
    private NestedShelfRigs() {}

    static NestedRig create(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters,
            final boolean rtl) {
        return config.mEngine == ReleaseSuiteConfig.Engine.PARCHMENT
                ? new ParchmentNestedRig(context, container, config, counters, rtl)
                : new RecyclerNestedRig(context, container, config, counters, rtl);
    }

    private static void layoutShelfContainer(final FrameLayout container) {
        SuiteFixtures.measureAndLayout(
                container,
                NestedShelfWorkloads.SHELF_VIEWPORT_WIDTH_PX,
                NestedShelfWorkloads.SHELF_VIEWPORT_HEIGHT_PX);
    }

    private static final class ParchmentNestedRig implements NestedRig {
        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final boolean mRtl;
        private final ShelfBridge mShelfBridge;
        private final List<BaseAdapter> mShelfAdapters = new ArrayList<>();
        private TrackedViews.TrackedListView mOuterList;
        private SuiteFixtures.ControllerDrag mOuterDrag;
        private SuiteFixtures.ControllerDrag mActiveShelfDrag;

        ParchmentNestedRig(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters,
                final boolean rtl) {
            mContext = context;
            mContainer = container;
            mConfig = config;
            mCounters = counters;
            mRtl = rtl;
            mShelfBridge = ReleaseSuiteCompat.createShelfBridge();
        }

        @Override
        public void mount() {
            mContainer.removeAllViews();
            mShelfAdapters.clear();
            for (int shelf = 0; shelf < NestedShelfWorkloads.SHELF_COUNT; shelf++) {
                mShelfAdapters.add(
                        new SuiteFixtures.FixedCardAdapter(
                                NestedShelfWorkloads.ITEMS_PER_SHELF,
                                NestedShelfWorkloads.SHELF_CARD_WIDTH_PX,
                                NestedShelfWorkloads.SHELF_HEIGHT_PX,
                                mConfig.mContentProfile,
                                mCounters,
                                false));
            }
            mOuterList =
                    SuiteFixtures.inflateTrackedList(
                            mContext, mContainer, R.layout.suite_vertical_list);
            mOuterList.setCounters(mCounters);
            BenchmarkAdapter.configure(mOuterList, mConfig.mCacheSize, mConfig.mPrefetchCount);
            mOuterList.setAdapter(
                    new OuterParchmentAdapter(
                            mShelfAdapters, mShelfBridge, mConfig, mCounters, mRtl));
            mContainer.addView(
                    mOuterList,
                    new FrameLayout.LayoutParams(
                            NestedShelfWorkloads.SHELF_VIEWPORT_WIDTH_PX,
                            NestedShelfWorkloads.SHELF_VIEWPORT_HEIGHT_PX));
            layoutShelfContainer(mContainer);
            mOuterDrag = new SuiteFixtures.ControllerDrag(mOuterList.mController, true);
        }

        @Override
        public void syncLayout() {
            layoutShelfContainer(mContainer);
        }

        @Override
        public void scrollOuterVertical(final int deltaPx) {
            mOuterDrag.scroll(0, deltaPx);
        }

        @Override
        public void releaseOuter() {
            if (mOuterDrag != null) {
                mOuterDrag.release();
            }
        }

        @Override
        public void scrollShelfHorizontal(final int shelfIndex, final int deltaPx) {
            final TrackedViews.TrackedListView shelf = findShelf(shelfIndex);
            if (shelf == null) {
                return;
            }
            final int signed = mRtl ? -deltaPx : deltaPx;
            mActiveShelfDrag = new SuiteFixtures.ControllerDrag(shelf.mController, false);
            mActiveShelfDrag.scroll(signed, 0);
        }

        @Override
        public boolean releaseShelf(final int shelfIndex) {
            if (mActiveShelfDrag != null) {
                mActiveShelfDrag.release();
                mActiveShelfDrag = null;
            }
            final TrackedViews.TrackedListView shelf = findShelf(shelfIndex);
            return shelf != null && mShelfBridge.release(shelfIndex, shelf);
        }

        @Override
        public int outerVerticalOffset() {
            return NestedShelfWorkloads.measureOuterShelfOffsetPx(mOuterList);
        }

        @Override
        public int shelfHorizontalOffset(final int shelfIndex) {
            final TrackedViews.TrackedListView shelf = findShelf(shelfIndex);
            if (shelf == null) {
                return -1;
            }
            return SuiteFixtures.horizontalLogicalOffset(
                    shelf, NestedShelfWorkloads.SHELF_CARD_WIDTH_PX, mRtl);
        }

        @Override
        public ViewGroup outerHost() {
            return mOuterList;
        }

        @Override
        public ViewGroup visibleShelfView(final int shelfIndex) {
            return findShelf(shelfIndex);
        }

        private TrackedViews.TrackedListView findShelf(final int shelfIndex) {
            for (int index = 0; index < mOuterList.getChildCount(); index++) {
                final View child = mOuterList.getChildAt(index);
                if (child instanceof TrackedViews.TrackedListView) {
                    final Object tag = child.getTag();
                    if (tag instanceof Integer && ((Integer) tag).intValue() == shelfIndex) {
                        return (TrackedViews.TrackedListView) child;
                    }
                }
            }
            return null;
        }
    }

    private static final class OuterParchmentAdapter extends IncrementalAdapter {
        private final List<BaseAdapter> mShelfAdapters;
        private final ShelfBridge mShelfBridge;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final boolean mRtl;

        OuterParchmentAdapter(
                final List<BaseAdapter> shelfAdapters,
                final ShelfBridge shelfBridge,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters,
                final boolean rtl) {
            mShelfAdapters = shelfAdapters;
            mShelfBridge = shelfBridge;
            mConfig = config;
            mCounters = counters;
            mRtl = rtl;
        }

        @Override
        public int getCount() {
            return mShelfAdapters.size();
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TrackedViews.TrackedListView shelf;
            if (convertView instanceof TrackedViews.TrackedListView) {
                shelf = (TrackedViews.TrackedListView) convertView;
            } else {
                shelf =
                        SuiteFixtures.inflateTrackedList(
                                parent.getContext(), parent, R.layout.suite_horizontal_list);
                shelf.setCounters(mCounters);
                BenchmarkAdapter.configure(shelf, mConfig.mCacheSize, mConfig.mPrefetchCount);
                if (mRtl) {
                    SuiteFixtures.applyLayoutDirection(shelf, mConfig.mDirection);
                    ReleaseSuiteCompat.enableLogicalDirection(shelf);
                }
                shelf.setLayoutParams(
                        new ViewGroup.LayoutParams(
                                NestedShelfWorkloads.SHELF_VIEWPORT_WIDTH_PX,
                                NestedShelfWorkloads.SHELF_HEIGHT_PX));
                mCounters.mCreates++;
            }
            shelf.setTag(position);
            mShelfBridge.bind(position, shelf, mShelfAdapters.get(position));
            mCounters.mBinds++;
            return shelf;
        }
    }

    private static final class RecyclerNestedRig implements NestedRig {
        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final boolean mRtl;
        private final LongSparseArray<Parcelable> mSavedStates = new LongSparseArray<>();
        private final List<SuiteFixtures.FixedCardRecyclerAdapter> mShelfAdapters =
                new ArrayList<>();
        private TrackedViews.TrackedRecyclerView mOuterRecycler;

        RecyclerNestedRig(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters,
                final boolean rtl) {
            mContext = context;
            mContainer = container;
            mConfig = config;
            mCounters = counters;
            mRtl = rtl;
        }

        @Override
        public void mount() {
            mContainer.removeAllViews();
            mShelfAdapters.clear();
            for (int shelf = 0; shelf < NestedShelfWorkloads.SHELF_COUNT; shelf++) {
                mShelfAdapters.add(
                        new SuiteFixtures.FixedCardRecyclerAdapter(
                                NestedShelfWorkloads.ITEMS_PER_SHELF,
                                NestedShelfWorkloads.SHELF_CARD_WIDTH_PX,
                                NestedShelfWorkloads.SHELF_HEIGHT_PX,
                                mConfig.mContentProfile,
                                mCounters));
            }
            mOuterRecycler =
                    SuiteHostFixtures.createLinearRecycler(
                            mContext, mCounters, RecyclerView.VERTICAL, mConfig);
            mOuterRecycler.setAdapter(
                    new OuterRecyclerAdapter(
                            mShelfAdapters, mSavedStates, mConfig, mCounters, mRtl));
            mContainer.addView(
                    mOuterRecycler,
                    new FrameLayout.LayoutParams(
                            NestedShelfWorkloads.SHELF_VIEWPORT_WIDTH_PX,
                            NestedShelfWorkloads.SHELF_VIEWPORT_HEIGHT_PX));
            layoutShelfContainer(mContainer);
        }

        @Override
        public void syncLayout() {
            layoutShelfContainer(mContainer);
        }

        @Override
        public void scrollOuterVertical(final int deltaPx) {
            mOuterRecycler.scrollBy(0, deltaPx);
        }

        @Override
        public void releaseOuter() {}

        @Override
        public void scrollShelfHorizontal(final int shelfIndex, final int deltaPx) {
            final TrackedViews.TrackedRecyclerView shelf = findShelf(shelfIndex);
            if (shelf == null) {
                return;
            }
            final int signed = mRtl ? -deltaPx : deltaPx;
            shelf.scrollBy(signed, 0);
        }

        @Override
        public boolean releaseShelf(final int shelfIndex) {
            final TrackedViews.TrackedRecyclerView shelf = findShelf(shelfIndex);
            if (shelf == null || shelf.getAdapter() != mShelfAdapters.get(shelfIndex)) return false;
            final RecyclerView.LayoutManager layout = shelf.getLayoutManager();
            if (layout == null) return false;
            mSavedStates.put(shelfIndex, layout.onSaveInstanceState());
            return true;
        }

        @Override
        public int outerVerticalOffset() {
            return NestedShelfWorkloads.measureOuterShelfOffsetPx(mOuterRecycler);
        }

        @Override
        public int shelfHorizontalOffset(final int shelfIndex) {
            final TrackedViews.TrackedRecyclerView shelf = findShelf(shelfIndex);
            if (shelf == null) {
                return -1;
            }
            return SuiteFixtures.horizontalLogicalOffset(
                    shelf, NestedShelfWorkloads.SHELF_CARD_WIDTH_PX, mRtl);
        }

        @Override
        public ViewGroup outerHost() {
            return mOuterRecycler;
        }

        @Override
        public ViewGroup visibleShelfView(final int shelfIndex) {
            return findShelf(shelfIndex);
        }

        private TrackedViews.TrackedRecyclerView findShelf(final int shelfIndex) {
            for (int index = 0; index < mOuterRecycler.getChildCount(); index++) {
                final View child = mOuterRecycler.getChildAt(index);
                final Object tag = child.getTag();
                if (!(tag instanceof Integer) || ((Integer) tag).intValue() != shelfIndex) {
                    continue;
                }
                if (child instanceof TrackedViews.TrackedRecyclerView) {
                    return (TrackedViews.TrackedRecyclerView) child;
                }
                if (child instanceof ViewGroup) {
                    final ViewGroup wrapper = (ViewGroup) child;
                    if (wrapper.getChildCount() > 0
                            && wrapper.getChildAt(0) instanceof TrackedViews.TrackedRecyclerView) {
                        return (TrackedViews.TrackedRecyclerView) wrapper.getChildAt(0);
                    }
                }
            }
            return null;
        }
    }

    private static final class ShelfViewHolder extends RecyclerView.ViewHolder {
        final FrameLayout mWrapper;
        final TrackedViews.TrackedRecyclerView mShelf;
        final LinearLayoutManager mLayout;
        long mBoundShelfKey = -1L;

        ShelfViewHolder(
                final FrameLayout wrapper,
                final TrackedViews.TrackedRecyclerView shelf,
                final LinearLayoutManager layout) {
            super(wrapper);
            mWrapper = wrapper;
            mShelf = shelf;
            mLayout = layout;
        }
    }

    private static final class OuterRecyclerAdapter extends RecyclerView.Adapter<ShelfViewHolder> {
        private final List<SuiteFixtures.FixedCardRecyclerAdapter> mShelfAdapters;
        private final LongSparseArray<Parcelable> mSavedStates;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final boolean mRtl;

        OuterRecyclerAdapter(
                final List<SuiteFixtures.FixedCardRecyclerAdapter> shelfAdapters,
                final LongSparseArray<Parcelable> savedStates,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters,
                final boolean rtl) {
            mShelfAdapters = shelfAdapters;
            mSavedStates = savedStates;
            mConfig = config;
            mCounters = counters;
            mRtl = rtl;
            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            return mShelfAdapters.size();
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public ShelfViewHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            final Context context = parent.getContext();
            final FrameLayout wrapper = new FrameLayout(context);
            wrapper.setLayoutParams(
                    new RecyclerView.LayoutParams(
                            NestedShelfWorkloads.SHELF_VIEWPORT_WIDTH_PX,
                            NestedShelfWorkloads.SHELF_HEIGHT_PX));
            final TrackedViews.TrackedRecyclerView shelf =
                    SuiteHostFixtures.createLinearRecycler(
                            context, mCounters, RecyclerView.HORIZONTAL, mConfig);
            final LinearLayoutManager layout = (LinearLayoutManager) shelf.getLayoutManager();
            if (mRtl) {
                SuiteFixtures.applyLayoutDirection(shelf, mConfig.mDirection);
            }
            wrapper.addView(
                    shelf,
                    new FrameLayout.LayoutParams(
                            NestedShelfWorkloads.SHELF_VIEWPORT_WIDTH_PX,
                            NestedShelfWorkloads.SHELF_HEIGHT_PX));
            mCounters.mCreates++;
            return new ShelfViewHolder(wrapper, shelf, layout);
        }

        @Override
        public void onBindViewHolder(final ShelfViewHolder holder, final int position) {
            final long shelfKey = getItemId(position);
            final int shelfIndex = (int) shelfKey;
            if (holder.mBoundShelfKey >= 0L && holder.mBoundShelfKey != shelfKey) {
                mSavedStates.put(holder.mBoundShelfKey, holder.mLayout.onSaveInstanceState());
            }
            holder.mBoundShelfKey = shelfKey;
            holder.mWrapper.setTag(shelfIndex);
            holder.mShelf.setTag(shelfIndex);
            holder.mShelf.setAdapter(mShelfAdapters.get(shelfIndex));
            final Parcelable saved = mSavedStates.get(shelfKey);
            if (saved != null) {
                holder.mLayout.onRestoreInstanceState(saved);
            } else {
                holder.mLayout.scrollToPositionWithOffset(0, 0);
            }
            mCounters.mBinds++;
        }

        @Override
        public void onViewRecycled(final ShelfViewHolder holder) {
            if (holder.mBoundShelfKey >= 0L) {
                mSavedStates.put(holder.mBoundShelfKey, holder.mLayout.onSaveInstanceState());
            }
            super.onViewRecycled(holder);
        }
    }
}
