// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.home;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.TextView;
import java.util.List;
import mobi.parchment.data.TvBrowseCatalog.BrowseItem;
import mobi.parchment.data.TvBrowseCatalog.RailSpec;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.ui.widget.TvFocusHelper;
import mobi.parchment.widget.adapterview.SharedRowPool;
import mobi.parchment.widget.adapterview.SharedRowPoolProvider;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.listview.ListView;

final class TvBrowseRailsAdapter extends BaseAdapter {
    private static final int INNER_CACHE_SIZE = 4;
    private static final double KEYLINE_FRACTION = 0.16;
    private final TvBrowseHome mOwner;
    private final List<RailSpec> mRails;
    private final RailCardsAdapter[] mRailAdapters;
    private final SnapAlignment mKeylineAlignment = SnapAlignment.keyline(KEYLINE_FRACTION, 0);

    TvBrowseRailsAdapter(final TvBrowseHome owner, final List<RailSpec> rails) {
        mOwner = owner;
        mRails = rails;
        mRailAdapters = new RailCardsAdapter[rails.size()];
        for (int index = 0; index < rails.size(); index++) {
            mRailAdapters[index] = new RailCardsAdapter(owner, rails.get(index));
        }
    }

    @Override
    public int getCount() {
        return mRails.size();
    }

    @Override
    public RailSpec getItem(final int position) {
        return mRails.get(position);
    }

    @Override
    public long getItemId(final int position) {
        return mRails.get(position).mId;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public View getView(final int position, final View recycled, final ViewGroup parent) {
        final View row;
        final RailHolder holder;
        if (recycled == null) {
            row =
                    LayoutInflater.from(parent.getContext())
                            .inflate(R.layout.tv_browse_rail, parent, false);
            holder = new RailHolder(row, mKeylineAlignment);
            row.setTag(holder);
        } else {
            row = recycled;
            holder = (RailHolder) row.getTag();
        }
        final RailSpec rail = mRails.get(position);
        holder.mTitle.setText(rail.mTitleRes);
        final RailCardsAdapter cards = mRailAdapters[position];
        holder.mList.setOnItemClickListener(cards);
        holder.mList.setSoundEffectsEnabled(!mOwner.audio().isActive());
        mOwner.shelfState().bind(rail.mId, holder.mList, cards);
        return row;
    }

    private static final class RailHolder {
        private final TextView mTitle;
        private final ListView<RailCardsAdapter> mList;

        private RailHolder(final View row, final SnapAlignment alignment) {
            mTitle = row.findViewById(R.id.tv_rail_title);
            MenuCard.heading(mTitle);
            mList = row.findViewById(R.id.tv_rail_list);
            TvFocusHelper.disableClippingForFocus(mList);
            mList.setFocusAlignment(alignment);
            mList.setItemViewCacheSize(INNER_CACHE_SIZE);
            mList.setItemPrefetchEnabled(true);
        }
    }

    static final class RailCardsAdapter extends BaseAdapter
            implements SharedRowPoolProvider, AdapterView.OnItemClickListener {
        private final TvBrowseHome mOwner;
        private final RailSpec mRail;

        RailCardsAdapter(final TvBrowseHome owner, final RailSpec rail) {
            mOwner = owner;
            mRail = rail;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int type) {
            return type == 0 ? mOwner.cardPool() : null;
        }

        @Override
        public int getCount() {
            return mRail.mItems.size();
        }

        @Override
        public BrowseItem getItem(final int position) {
            return mRail.mItems.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mRail.mItems.get(position).mId;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View card;
            final CardHolder holder;
            if (recycled == null) {
                card =
                        LayoutInflater.from(parent.getContext())
                                .inflate(R.layout.tv_browse_card, parent, false);
                card.setClipToOutline(true);
                holder = new CardHolder(card, mOwner);
                card.setTag(holder);
                TvFocusHelper.installFocusLift(card, holder);
            } else {
                card = recycled;
                holder = (CardHolder) card.getTag();
                TvFocusHelper.resetForRecycle(card);
            }
            final BrowseItem item = mRail.mItems.get(position);
            holder.mRail = mRail;
            holder.mItem = item;
            holder.mArt.showCentered(item.mArtworkRes);
            holder.mTitle.setText(item.mTitleRes);
            holder.mBadge.setText(item.mBadgeRes);
            final Context context = card.getContext();
            card.setContentDescription(
                    context.getString(
                            R.string.menu_card_description,
                            context.getString(item.mTitleRes),
                            context.getString(item.mDescriptionRes)));
            card.setSoundEffectsEnabled(!mOwner.audio().isActive());
            return card;
        }

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            if (position >= 0 && position < mRail.mItems.size()) {
                mOwner.onCardActivated(mRail.mItems.get(position));
            }
        }
    }

    private static final class CardHolder implements TvFocusHelper.FocusCallback {
        final CoastImage mArt;
        final TextView mBadge;
        final TextView mTitle;
        final TvBrowseHome mOwner;
        RailSpec mRail;
        BrowseItem mItem;

        CardHolder(final View root, final TvBrowseHome owner) {
            mOwner = owner;
            mArt = root.findViewById(R.id.tv_card_art);
            mBadge = root.findViewById(R.id.tv_card_badge);
            mTitle = root.findViewById(R.id.tv_card_title);
        }

        @Override
        public void onFocusChanged(final boolean hasFocus) {
            if (hasFocus && mRail != null && mItem != null) {
                mOwner.onCardFocused(mRail, mItem);
            }
        }
    }
}
