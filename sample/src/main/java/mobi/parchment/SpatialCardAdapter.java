// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Context;
import android.content.res.Resources;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import mobi.parchment.generated.SpatialGalleryCardFactory;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.SharedRowPool;
import mobi.parchment.widget.adapterview.SharedRowPoolProvider;
import mobi.parchment.widget.adapterview.TypedViewFactory;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;

final class SpatialCardAdapter extends BaseAdapter
        implements SharedRowPoolProvider, FixedItemExtentProvider, ItemExtentProvider {

    static final int CARD_COUNT = 12;
    private static final long BASE_CARD_ID = 1001L;
    private static final int[] COASTAL_PLATES = {
        R.drawable.atlas_light,
        R.drawable.atlas_arch,
        R.drawable.atlas_spruce,
        R.drawable.atlas_wharf,
        R.drawable.atlas_stacks,
        R.drawable.atlas_pool
    };

    interface OnPinToggleListener {
        void onTogglePin(long cardId);
    }

    static final class SpatialCard {
        final long mId;
        final int mArtworkRes;
        final int mCrop;
        final String mBadge;
        final String mTitle;
        final String mSubtitle;
        final String mDescription;

        SpatialCard(
                final long id,
                final int artworkRes,
                final int crop,
                final String badge,
                final String title,
                final String subtitle,
                final String description) {
            mId = id;
            mArtworkRes = artworkRes;
            mCrop = crop;
            mBadge = badge;
            mTitle = title;
            mSubtitle = subtitle;
            mDescription = description;
        }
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
        mAccentColor = resolveColor(resources, R.color.suite_accent);
        mOnAccentColor = resolveColor(resources, R.color.suite_on_accent);
        mTvMode = tvMode;
        mCardWidthPx = cardWidthPx;
        mCardHeightPx = cardHeightPx;
        mCards.addAll(initialCards);
        mPinnedIds.addAll(initialPinnedIds);
    }

    static List<SpatialCard> buildCatalog(@NonNull final Resources resources) {
        final String[] titles = resources.getStringArray(R.array.spatial_card_titles);
        final String[] subtitles = resources.getStringArray(R.array.spatial_card_subtitles);
        final List<SpatialCard> catalog = new ArrayList<>(CARD_COUNT);
        for (int index = 0; index < CARD_COUNT; index++) {
            final int artwork = COASTAL_PLATES[index % COASTAL_PLATES.length];
            final int crop = index / COASTAL_PLATES.length;
            final String badge = resources.getString(R.string.spatial_card_badge, index + 1);
            final String title = titles[index % titles.length];
            final String subtitle = subtitles[index % subtitles.length];
            final String description =
                    resources.getString(R.string.spatial_card_description, badge, title, subtitle);
            catalog.add(
                    new SpatialCard(
                            BASE_CARD_ID + index,
                            artwork,
                            crop,
                            badge,
                            title,
                            subtitle,
                            description));
        }
        return Collections.unmodifiableList(catalog);
    }

    TypedViewFactory viewFactory() {
        return mViewFactory;
    }

    int cardWidthPx() {
        return mCardWidthPx;
    }

    int cardHeightPx() {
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

    static int resolveColor(final Resources resources, final int colorResId) {
        final TypedValue value = new TypedValue();
        resources.getValue(colorResId, value, true);
        return value.data;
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
