// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.widget;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.util.Size;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
import androidx.annotation.Nullable;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.request.target.Target;
import mobi.parchment.data.CoastalCatalog;
import mobi.parchment.generated.CoastalCarouselPrintFactory;
import mobi.parchment.generated.CoastalShelfPrintFactory;
import mobi.parchment.generated.ListItemGridPatternViewPictureFactory;
import mobi.parchment.generated.ListItemGridViewPictureFactory;
import mobi.parchment.generated.ListItemHorizontalPictureFactory;
import mobi.parchment.generated.ListItemVerticalPictureFactory;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.ItemAspectRatios;
import mobi.parchment.widget.adapterview.MediaTarget;
import mobi.parchment.widget.adapterview.TypedViewFactory;

public class CoastAdapter extends BaseAdapter implements ItemAspectRatios {
    private static final int SCENES = CoastalCatalog.PLATE_COUNT;
    private final int mLayout;
    @Nullable private final TypedViewFactory mViewFactory;
    private final Plate[] mPlates = new Plate[itemCount()];
    private final int mCount;

    public CoastAdapter(final Resources resources, final int layout) {
        this(resources, layout, factoryForLayout(layout), false);
    }

    public CoastAdapter(final Resources resources, final int layout, final boolean shortLoop) {
        this(resources, layout, factoryForLayout(layout), shortLoop);
    }

    public CoastAdapter(
            final Resources resources,
            final int layout,
            @Nullable final TypedViewFactory viewFactory) {
        this(resources, layout, viewFactory, false);
    }

    public CoastAdapter(
            final Resources resources,
            final int layout,
            @Nullable final TypedViewFactory viewFactory,
            final boolean shortLoop) {
        mLayout = layout;
        mViewFactory = viewFactory;
        mCount = shortLoop ? SCENES : mPlates.length;
        final String[] places = resources.getStringArray(R.array.atlas_places);
        final String[] details = resources.getStringArray(R.array.atlas_details);
        final String[] notes = resources.getStringArray(R.array.atlas_notes);
        for (int scene = 0; scene < CoastalCatalog.SCENE_COUNT; scene++) {
            final int detail = scene * CoastalCatalog.DETAILS_PER_SCENE;
            addScene(
                    resources,
                    scene,
                    CoastalCatalog.artwork(scene),
                    notes[scene],
                    places[scene],
                    details[detail],
                    details[detail + 1]);
        }
        final String[] depths = resources.getStringArray(R.array.atlas_depths);
        addScene(
                resources,
                CoastalCatalog.SCENE_COUNT,
                R.drawable.atlas_pool,
                resources.getString(R.string.demo_pool_note),
                resources.getString(R.string.demo_pool),
                depths[0],
                depths[depths.length - 1]);
    }

    @Nullable
    public static TypedViewFactory factoryForLayout(final int layout) {
        if (layout == R.layout.list_item_horizontal_picture) {
            return ListItemHorizontalPictureFactory.INSTANCE;
        }
        if (layout == R.layout.list_item_vertical_picture) {
            return ListItemVerticalPictureFactory.INSTANCE;
        }
        if (layout == R.layout.list_item_gridview_picture) {
            return ListItemGridViewPictureFactory.INSTANCE;
        }
        if (layout == R.layout.list_item_gridpatternview_picture) {
            return ListItemGridPatternViewPictureFactory.INSTANCE;
        }
        if (layout == R.layout.coastal_carousel_print) {
            return CoastalCarouselPrintFactory.INSTANCE;
        }
        if (layout == R.layout.coastal_shelf_print) {
            return CoastalShelfPrintFactory.INSTANCE;
        }
        return null;
    }

    @Nullable
    public TypedViewFactory viewFactory() {
        return mViewFactory;
    }

    private void addScene(
            final Resources resources,
            final int scene,
            final int artwork,
            final String note,
            final String... titles) {
        for (int crop = 0; crop < titles.length; crop++) {
            final int position = scene + SCENES * crop;
            mPlates[position] = new Plate(resources, position, artwork, crop, titles[crop], note);
        }
    }

    @Override
    public float getItemAspectRatio(final int position) {
        final Size size = CoastImage.sourceSize(mPlates[position].mArtwork);
        return (float) size.getWidth() / size.getHeight();
    }

    public static int itemCount() {
        return SCENES * CoastalCatalog.TILES;
    }

    @Override
    public int getCount() {
        return mCount;
    }

    @Override
    public String getItem(final int position) {
        return mPlates[position].mTitle;
    }

    public String noteAt(final int position) {
        return mPlates[position].mNote;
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
        final View card = convertView == null ? newCard(parent) : convertView;
        if (!card.getClipToOutline()) {
            card.setClipToOutline(true);
        }
        final Plate plate = mPlates[position];
        final CardHolder holder = CardHolder.from(card);
        holder.mImage.show(plate.mArtwork, plate.mCrop);
        holder.mCaption.setText(plate.mTitle);
        holder.mIndex.setText(plate.mIndex);
        if (holder.mNote != null) {
            holder.mNote.setText(plate.mNote);
        }
        card.setContentDescription(holder.mNote == null ? plate.mLabel : plate.mLabelWithNote);
        return card;
    }

    public Target<Bitmap> preload(
            final Context context, final RequestManager requests, final MediaTarget target) {
        final Plate plate = mPlates[target.getPosition()];
        return CoastImage.preload(
                context,
                requests,
                plate.mArtwork,
                plate.mCrop,
                target.getWidthPixels(),
                target.getHeightPixels());
    }

    private View newCard(final ViewGroup parent) {
        final View card;
        if (mViewFactory != null) {
            card = mViewFactory.createView(parent.getContext(), parent, 0);
        } else {
            final LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            card = inflater.inflate(mLayout, parent, false);
        }
        card.setClipToOutline(true);
        return card;
    }

    private static final class Plate {
        private final int mArtwork;
        private final int mCrop;
        private final String mTitle;
        private final String mNote;
        private final String mIndex;
        private final String mLabel;
        private final String mLabelWithNote;

        private Plate(
                final Resources resources,
                final int position,
                final int artwork,
                final int crop,
                final String title,
                final String note) {
            mArtwork = artwork;
            mCrop = crop;
            mTitle = title;
            mNote = note;
            mIndex = resources.getString(R.string.demo_index, position);
            mLabel = resources.getString(R.string.demo_plate_description, position, title);
            mLabelWithNote = resources.getString(R.string.atlas_card_label, mLabel, note);
        }
    }

    public static TextView indexLabel(final View card) {
        return CardHolder.from(card).mIndex;
    }

    public static View noteButton(final View card) {
        return CardHolder.from(card).mNoteButton;
    }

    private static final class CardHolder {
        private final CoastImage mImage;
        private final TextView mCaption;
        private final TextView mIndex;
        private final TextView mNote;
        private final View mNoteButton;

        private CardHolder(final View row) {
            mImage = row.findViewById(R.id.demo_artwork);
            mCaption = row.findViewById(R.id.demo_caption);
            mIndex = row.findViewById(R.id.demo_index);
            mNote = row.findViewById(R.id.demo_note);
            mNoteButton = row.findViewById(R.id.coastal_note);
        }

        private static CardHolder from(final View row) {
            final Object tag = row.getTag();
            if (tag instanceof CardHolder) {
                return (CardHolder) tag;
            }
            final CardHolder holder = new CardHolder(row);
            row.setTag(holder);
            return holder;
        }
    }
}
