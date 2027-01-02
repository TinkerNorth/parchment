// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.view.View;
import android.view.ViewGroup;
import androidx.recyclerview.widget.RecyclerView;
import java.util.List;
import mobi.parchment.benchmark.StickyHeadersWorkloads.SectionItem;
import mobi.parchment.benchmark.StickyHeadersWorkloads.SectionModel;
import mobi.parchment.widget.adapterview.IncrementalAdapter;

final class StickyHeaderAdapters {
    private StickyHeaderAdapters() {}

    static final class ParchmentSectionChildAdapter extends IncrementalAdapter {
        private final SectionModel mModel;
        private final ReleaseSuiteConfig.ContentProfile mProfile;
        private final SuiteCounters mCounters;
        private final boolean mExplicitHeights;

        ParchmentSectionChildAdapter(
                final SectionModel model,
                final ReleaseSuiteConfig.ContentProfile profile,
                final SuiteCounters counters,
                final boolean explicitHeights) {
            mModel = model;
            mProfile = profile;
            mCounters = counters;
            mExplicitHeights = explicitHeights;
        }

        @Override
        public int getCount() {
            return mModel.mItems.size();
        }

        @Override
        public Object getItem(final int position) {
            return mModel.mItems.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mModel.mItems.get(position).mId;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return mModel.mItems.get(position).mHeading ? 0 : 1;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final SectionItem item = mModel.mItems.get(position);
            final int height =
                    item.mHeading
                            ? StickyHeadersWorkloads.STICKY_HEADER_HEIGHT_PX
                            : StickyHeadersWorkloads.STICKY_ROW_HEIGHT_PX;
            final TrackedViews.SuiteCardView card;
            if (convertView instanceof TrackedViews.SuiteCardView) {
                card = (TrackedViews.SuiteCardView) convertView;
                if (mExplicitHeights && card.getLayoutParams() != null) {
                    card.getLayoutParams().height = height;
                }
            } else {
                card = new TrackedViews.SuiteCardView(parent.getContext());
                card.setCounters(mCounters);
                final int layoutHeight =
                        mExplicitHeights ? height : ViewGroup.LayoutParams.MATCH_PARENT;
                card.setLayoutParams(
                        new ViewGroup.LayoutParams(
                                StickyHeadersWorkloads.STICKY_VIEWPORT_WIDTH_PX, layoutHeight));
                mCounters.mCreates++;
            }
            final String text =
                    SuiteFixtures.itemText(item.mOrdinal, item.mRevision, mProfile, item.mHeading);
            card.bindContent(position, item.mId, item.mRevision, text, item.mHeading);
            mCounters.mBinds++;
            return card;
        }

        long insertBodyRows(final int count) {
            long lastInsertedId = -1L;
            for (int index = 0; index < count; index++) {
                mModel.mNextId++;
                lastInsertedId =
                        mModel.mSectionIndex * StickyHeadersWorkloads.SECTION_ID_STRIDE
                                + mModel.mNextId;
                mModel.mItems.add(
                        StickyHeadersWorkloads.MUTATION_INSERT_INDEX,
                        new SectionItem(lastInsertedId, false, mModel.mNextId, 0));
            }
            notifyItemRangeInserted(StickyHeadersWorkloads.MUTATION_INSERT_INDEX, count);
            return lastInsertedId;
        }

        void updateHeader() {
            mModel.mHeaderRevision++;
            final SectionItem header = mModel.mItems.get(0);
            header.mRevision = mModel.mHeaderRevision;
            notifyItemRangeChanged(0, 1, null);
        }

        long removeBodyRow() {
            if (mModel.mItems.size() <= StickyHeadersWorkloads.MUTATION_INSERT_INDEX + 1) {
                return -1L;
            }
            final SectionItem removed =
                    mModel.mItems.remove(StickyHeadersWorkloads.MUTATION_INSERT_INDEX);
            notifyItemRangeRemoved(StickyHeadersWorkloads.MUTATION_INSERT_INDEX, 1);
            return removed.mId;
        }
    }

    static final class FlatSectionRecyclerAdapter
            extends RecyclerView.Adapter<SuiteFixtures.CardViewHolder> {
        private final List<SectionModel> mModels;
        private final ReleaseSuiteConfig.ContentProfile mProfile;
        private final SuiteCounters mCounters;

        FlatSectionRecyclerAdapter(
                final List<SectionModel> models,
                final ReleaseSuiteConfig.ContentProfile profile,
                final SuiteCounters counters) {
            mModels = models;
            mProfile = profile;
            mCounters = counters;
            setHasStableIds(true);
        }

        private SectionItem itemAt(final int flatPosition) {
            int remaining = flatPosition;
            for (final SectionModel model : mModels) {
                if (remaining < model.mItems.size()) {
                    return model.mItems.get(remaining);
                }
                remaining -= model.mItems.size();
            }
            throw new IndexOutOfBoundsException("Flat position " + flatPosition);
        }

        @Override
        public int getItemCount() {
            int total = 0;
            for (final SectionModel model : mModels) {
                total += model.mItems.size();
            }
            return total;
        }

        @Override
        public long getItemId(final int position) {
            return itemAt(position).mId;
        }

        @Override
        public int getItemViewType(final int position) {
            return itemAt(position).mHeading ? 0 : 1;
        }

        @Override
        public SuiteFixtures.CardViewHolder onCreateViewHolder(
                final ViewGroup parent, final int viewType) {
            final int height =
                    viewType == 0
                            ? StickyHeadersWorkloads.STICKY_HEADER_HEIGHT_PX
                            : StickyHeadersWorkloads.STICKY_ROW_HEIGHT_PX;
            final TrackedViews.SuiteCardView card =
                    new TrackedViews.SuiteCardView(parent.getContext());
            card.setCounters(mCounters);
            card.setLayoutParams(
                    new RecyclerView.LayoutParams(
                            StickyHeadersWorkloads.STICKY_VIEWPORT_WIDTH_PX, height));
            mCounters.mCreates++;
            return new SuiteFixtures.CardViewHolder(card);
        }

        @Override
        public void onBindViewHolder(
                final SuiteFixtures.CardViewHolder holder, final int position) {
            final SectionItem item = itemAt(position);
            final String text =
                    SuiteFixtures.itemText(item.mOrdinal, item.mRevision, mProfile, item.mHeading);
            holder.mCard.bindContent(position, item.mId, item.mRevision, text, item.mHeading);
            mCounters.mBinds++;
        }
    }
}
