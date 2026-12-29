// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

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

class CoastAdapter extends BaseAdapter implements ItemAspectRatios {
    private static final int SCENES = AtlasAdapter.PRINTS.length + 1;
    private final int mLayout;
    @Nullable private final TypedViewFactory mViewFactory;
    private final Plate[] mPlates = new Plate[itemCount()];
    private final int mCount;

    CoastAdapter(final Resources resources, final int layout) {
        this(resources, layout, factoryForLayout(layout), false);
    }

    CoastAdapter(final Resources resources, final int layout, final boolean shortLoop) {
        this(resources, layout, factoryForLayout(layout), shortLoop);
    }

    CoastAdapter(
            final Resources resources,
            final int layout,
            @Nullable final TypedViewFactory viewFactory) {
        this(resources, layout, viewFactory, false);
    }

    CoastAdapter(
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
        for (int scene = 0; scene < AtlasAdapter.PRINTS.length; scene++) {
            final int detail = scene * AtlasAdapter.DETAILS_PER_SCENE;
            addScene(
                    resources,
                    scene,
                    AtlasAdapter.PRINTS[scene],
                    notes[scene],
                    places[scene],
                    details[detail],
                    details[detail + 1]);
        }
        final String[] depths = resources.getStringArray(R.array.atlas_depths);
        addScene(
                resources,
                AtlasAdapter.PRINTS.length,
                R.drawable.atlas_pool,
                resources.getString(R.string.demo_pool_note),
                resources.getString(R.string.demo_pool),
                depths[0],
                depths[depths.length - 1]);
    }

    @Nullable
    static TypedViewFactory factoryForLayout(final int layout) {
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
    TypedViewFactory viewFactory() {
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

    static int itemCount() {
        return SCENES * AtlasAdapter.TILES;
    }

    @Override
    public int getCount() {
        return mCount;
    }

    @Override
    public String getItem(final int position) {
        return mPlates[position].mTitle;
    }

    String noteAt(final int position) {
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
        final CoastImage image = card.findViewById(R.id.demo_artwork);
        image.show(plate.mArtwork, plate.mCrop);
        final TextView caption = card.findViewById(R.id.demo_caption);
        caption.setText(plate.mTitle);
        final TextView index = card.findViewById(R.id.demo_index);
        index.setText(plate.mIndex);
        final TextView note = card.findViewById(R.id.demo_note);
        if (note != null) note.setText(plate.mNote);
        card.setContentDescription(note == null ? plate.mLabel : plate.mLabelWithNote);
        return card;
    }

    Target<Bitmap> preload(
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
}
