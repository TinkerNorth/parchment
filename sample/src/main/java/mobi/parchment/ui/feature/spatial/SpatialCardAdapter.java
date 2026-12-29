// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.spatial;

import android.content.Context;
import android.content.res.Resources;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import mobi.parchment.data.SpatialCatalog;
import mobi.parchment.data.SpatialCatalog.SpatialCard;
import mobi.parchment.generated.SpatialGalleryCardFactory;
import mobi.parchment.host.SampleColors;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.widget.adapterview.SharedRowPool;
import mobi.parchment.widget.adapterview.SharedRowPoolProvider;
import mobi.parchment.widget.adapterview.TypedViewFactory;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;

public final class SpatialCardAdapter extends BaseAdapter
        implements SharedRowPoolProvider, FixedItemExtentProvider, ItemExtentProvider {

    public static final int CARD_COUNT = SpatialCatalog.CARD_COUNT;

    interface OnPinToggleListener {
        void onTogglePin(long cardId);
    }

    private final SharedRowPool mCardPool;
    @Nullable private final TypedViewFactory mViewFactory;
    private final OnPinToggleListener mPinToggleListener;
    private final List<SpatialCard> mCards = new ArrayList<>(CARD_COUNT);
    private final Set<Long> mPinnedIds = new HashSet<>();
    private final int mAccentColor;
    private final int mOnAccentColor;
    private final boolean mTvMode;
    private boolean mDeckMode;
    private int mCardWidthPx;
    private int mCardHeightPx;

    SpatialCardAdapter(
            @NonNull final Resources resources,
            @NonNull final SharedRowPool cardPool,
            @NonNull final List<SpatialCard> initialCards,
            @NonNull final Set<Long> initialPinnedIds,
            final int cardWidthPx,
            final int cardHeightPx,
            @NonNull final OnPinToggleListener pinToggleListener) {
        this(
                resources,
                cardPool,
                SpatialGalleryCardFactory.INSTANCE,
                initialCards,
                initialPinnedIds,
                cardWidthPx,
                cardHeightPx,
                false,
                pinToggleListener);
    }

    SpatialCardAdapter(
            @NonNull final Resources resources,
            @NonNull final SharedRowPool cardPool,
            @NonNull final List<SpatialCard> initialCards,
            @NonNull final Set<Long> initialPinnedIds,
            final int cardWidthPx,
            final int cardHeightPx,
            final boolean tvMode,
            @NonNull final OnPinToggleListener pinToggleListener) {
        this(
                resources,
                cardPool,
                SpatialGalleryCardFactory.INSTANCE,
                initialCards,
                initialPinnedIds,
                cardWidthPx,
                cardHeightPx,
                tvMode,
                pinToggleListener);
    }

    SpatialCardAdapter(
            @NonNull final Resources resources,
            @NonNull final SharedRowPool cardPool,
            @Nullable final TypedViewFactory viewFactory,
            @NonNull final List<SpatialCard> initialCards,
            @NonNull final Set<Long> initialPinnedIds,
            final int cardWidthPx,
            final int cardHeightPx,
            final boolean tvMode,
            @NonNull final OnPinToggleListener pinToggleListener) {
        mCardPool = cardPool;
        mViewFactory = viewFactory;
        mPinToggleListener = pinToggleListener;
        mAccentColor = SampleColors.resolve(resources, R.color.suite_accent);
        mOnAccentColor = SampleColors.resolve(resources, R.color.suite_on_accent);
        mTvMode = tvMode;
        mCardWidthPx = cardWidthPx;
        mCardHeightPx = cardHeightPx;
        mCards.addAll(initialCards);
        mPinnedIds.addAll(initialPinnedIds);
    }

    public TypedViewFactory viewFactory() {
        return mViewFactory;
    }

    public int cardWidthPx() {
        return mCardWidthPx;
    }

    public int cardHeightPx() {
        return mCardHeightPx;
    }

    void setCardDimensions(final int widthPx, final int heightPx) {
        if (mCardWidthPx == widthPx && mCardHeightPx == heightPx) {
            return;
        }
        mCardWidthPx = widthPx;
        mCardHeightPx = heightPx;
        notifyDataSetChanged();
    }

    void setDeckMode(final boolean deckMode) {
        mDeckMode = deckMode;
    }

    void setCards(@NonNull final List<SpatialCard> cards) {
        mCards.clear();
        mCards.addAll(cards);
        notifyDataSetChanged();
    }

    void updatePinnedState(@Nullable final ViewGroup host, @NonNull final Set<Long> pinnedIds) {
        mPinnedIds.clear();
        mPinnedIds.addAll(pinnedIds);
        if (host == null) {
            return;
        }
        final int count = host.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = host.getChildAt(index);
            final Object tag = child.getTag();
            if (tag instanceof CardHolder) {
                final CardHolder holder = (CardHolder) tag;
                if (holder.mBoundCard != null) {
                    bindPinButton(
                            holder.mPinButton,
                            holder.mBoundCard,
                            mPinnedIds.contains(Long.valueOf(holder.mBoundCard.mId)));
                }
            }
        }
    }

    @Override
    @Nullable
    public SharedRowPool getSharedRowPool(final int type) {
        return type == 0 ? mCardPool : null;
    }

    @Override
    public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
        return vertical ? mCardHeightPx : mCardWidthPx;
    }

    @Override
    public int getItemExtent(final int position, final ViewGroup viewport, final boolean vertical) {
        return vertical ? mCardHeightPx : mCardWidthPx;
    }

    @Override
    public long getItemExtentPrefix(
            final int exclusiveEnd, final ViewGroup viewport, final boolean vertical) {
        final int extent = vertical ? mCardHeightPx : mCardWidthPx;
        return extent > 0 ? (long) exclusiveEnd * extent : -1L;
    }

    @Override
    public int getCount() {
        return mCards.size();
    }

    @Override
    public SpatialCard getItem(final int position) {
        return mCards.get(position);
    }

    @Override
    public long getItemId(final int position) {
        return mCards.get(position).mId;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public View getView(final int position, final View convertView, final ViewGroup parent) {
        final View card;
        final CardHolder holder;
        if (convertView == null) {
            card =
                    mViewFactory != null
                            ? mViewFactory.createView(parent.getContext(), parent, 0)
                            : LayoutInflater.from(parent.getContext())
                                    .inflate(R.layout.spatial_gallery_card, parent, false);
            holder = new CardHolder(card, mPinToggleListener);
            card.setTag(holder);
        } else {
            card = convertView;
            final Object tag = card.getTag();
            if (tag instanceof CardHolder) {
                holder = (CardHolder) tag;
            } else {
                holder = new CardHolder(card, mPinToggleListener);
                card.setTag(holder);
            }
        }
        if (!card.getClipToOutline()) {
            card.setClipToOutline(true);
        }
        applyCardDimensions(card);

        final SpatialCard item = mCards.get(position);
        holder.mBoundCard = item;
        holder.mArtView.show(item.mArtworkRes, item.mCrop);
        holder.mBadgeView.setText(item.mBadge);
        holder.mTitleView.setText(item.mTitle);
        holder.mSubtitleView.setText(item.mSubtitle);
        holder.mSubtitleView.setAlpha(mDeckMode && position > 0 ? 0f : 1f);
        card.setContentDescription(item.mDescription);
        if (mTvMode) {
            holder.mPinButton.setFocusable(false);
            holder.mPinButton.setFocusableInTouchMode(false);
        }
        bindPinButton(holder.mPinButton, item, mPinnedIds.contains(Long.valueOf(item.mId)));
        return card;
    }

    private void applyCardDimensions(final View card) {
        final int targetWidth =
                mCardWidthPx > 0 ? mCardWidthPx : ViewGroup.LayoutParams.MATCH_PARENT;
        final int targetHeight =
                mCardHeightPx > 0 ? mCardHeightPx : ViewGroup.LayoutParams.MATCH_PARENT;
        final ViewGroup.LayoutParams current = card.getLayoutParams();
        if (current == null) {
            card.setLayoutParams(new ViewGroup.LayoutParams(targetWidth, targetHeight));
        } else if (current.width != targetWidth || current.height != targetHeight) {
            current.width = targetWidth;
            current.height = targetHeight;
            card.setLayoutParams(current);
        }
    }

    private void bindPinButton(
            final Button pinButton, final SpatialCard card, final boolean pinned) {
        final Context context = pinButton.getContext();
        pinButton.setText(pinned ? R.string.spatial_pinned : R.string.spatial_pin);
        pinButton.setTextColor(pinned ? mOnAccentColor : mAccentColor);
        pinButton.setBackground(
                context.getDrawable(
                        pinned ? R.drawable.suite_primary_button : R.drawable.suite_card));
        pinButton.setContentDescription(
                context.getString(
                        pinned ? R.string.spatial_unpin_action : R.string.spatial_pin_action,
                        card.mTitle));
    }

    private static final class CardHolder {
        final CoastImage mArtView;
        final TextView mBadgeView;
        final TextView mTitleView;
        final TextView mSubtitleView;
        final Button mPinButton;
        SpatialCard mBoundCard;

        CardHolder(final View root, final OnPinToggleListener listener) {
            mArtView = root.findViewById(R.id.spatial_card_art);
            mBadgeView = root.findViewById(R.id.spatial_card_badge);
            mTitleView = root.findViewById(R.id.spatial_card_title);
            mSubtitleView = root.findViewById(R.id.spatial_card_subtitle);
            mPinButton = root.findViewById(R.id.spatial_card_pin);
            mPinButton.setOnClickListener(new PinClickListener(this, listener));
        }
    }

    private static final class PinClickListener implements View.OnClickListener {
        private final CardHolder mHolder;
        private final OnPinToggleListener mListener;

        PinClickListener(final CardHolder holder, final OnPinToggleListener listener) {
            mHolder = holder;
            mListener = listener;
        }

        @Override
        public void onClick(final View view) {
            final SpatialCard card = mHolder.mBoundCard;
            if (card != null) {
                mListener.onTogglePin(card.mId);
            }
        }
    }
}
