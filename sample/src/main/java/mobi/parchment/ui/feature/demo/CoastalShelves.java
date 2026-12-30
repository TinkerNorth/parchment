// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.demo;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.TextView;
import mobi.parchment.data.CoastalCatalog;
import mobi.parchment.generated.CoastalShelfPrintFactory;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastAdapter;
import mobi.parchment.ui.widget.TvFocusHelper;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.HapticDetentConfig;
import mobi.parchment.widget.adapterview.MagneticSnapPolicy;
import mobi.parchment.widget.adapterview.SharedRowPool;
import mobi.parchment.widget.adapterview.SharedRowPoolProvider;
import mobi.parchment.widget.adapterview.ShelfStateStore;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class CoastalShelves extends BaseAdapter {
    private static final SnapAlignment FOCUS_LINE = new SnapAlignment(.5, .5);
    private static final int POOL_CAPACITY = 8;
    private static final int WARM_CARD_COUNT = 6;
    private static final int SHELF_CACHE_SIZE = 4;
    private static final int MAGNETIC_CAPTURE_RADIUS_DP = 48;
    private static final int MAGNETIC_ESCAPE_VELOCITY_DP_PER_SEC = 2200;

    private final ShelfStateStore mState = new ShelfStateStore();
    private final Prints[] mShelves;
    private final SharedRowPool mCards = new SharedRowPool(POOL_CAPACITY);
    private final CoastAdapter mPhotos;
    private final MagneticSnapPolicy mMagneticSnapPolicy;
    private final boolean mTvMode;

    CoastalShelves(
            final AsyncPoolWarmer warmer,
            final Context context,
            final PrintNoteListener listener,
            final Bundle saved) {
        mState.restoreState(saved);
        mTvMode = TvMode.isTelevision(context);
        final float density = context.getResources().getDisplayMetrics().density;
        mMagneticSnapPolicy =
                new MagneticSnapPolicy(
                        Math.max(1, Math.round(MAGNETIC_CAPTURE_RADIUS_DP * density)),
                        Math.max(1f, MAGNETIC_ESCAPE_VELOCITY_DP_PER_SEC * density));
        mPhotos =
                new CoastAdapter(
                        context.getResources(),
                        R.layout.coastal_shelf_print,
                        CoastalShelfPrintFactory.INSTANCE);
        warmer.warm(mCards, CoastalShelfPrintFactory.INSTANCE, 0, WARM_CARD_COUNT);
        mShelves =
                new Prints[] {
                    new Prints(101, 0, mPhotos, listener, mCards, mTvMode),
                    new Prints(203, 1, mPhotos, listener, mCards, mTvMode),
                    new Prints(307, 2, mPhotos, listener, mCards, mTvMode),
                    new Prints(409, 3, mPhotos, listener, mCards, mTvMode),
                    new Prints(503, 4, mPhotos, listener, mCards, mTvMode),
                    new Prints(607, 5, mPhotos, listener, mCards, mTvMode)
                };
    }

    public boolean openFocusedFieldNote(final View outerHost) {
        if (outerHost == null) {
            return false;
        }
        final View focused = outerHost.findFocus();
        if (focused == null) {
            return false;
        }
        final View note = focused.findViewById(R.id.coastal_note);
        if (note != null) {
            return note.performClick();
        }
        return false;
    }

    public SharedRowPool sharedPool() {
        return mCards;
    }

    public CoastAdapter photosAdapter() {
        return mPhotos;
    }

    public MagneticSnapPolicy magneticSnapPolicy() {
        return mMagneticSnapPolicy;
    }

    public Bundle saveState() {
        return mState.saveState();
    }

    @Override
    public int getCount() {
        return mShelves.length;
    }

    @Override
    public Prints getItem(final int position) {
        return mShelves[position];
    }

    @Override
    public long getItemId(final int position) {
        return getItem(position).mId;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public View getView(final int position, final View recycled, final ViewGroup parent) {
        final View row =
                recycled == null
                        ? LayoutInflater.from(parent.getContext())
                                .inflate(R.layout.coastal_shelf, parent, false)
                        : recycled;
        final Prints prints = getItem(position);
        final ShelfHolder holder = ShelfHolder.from(row);
        holder.mTitle.setText(prints.getItem(0));
        final ListView<Prints> shelf = holder.mShelf;
        if (recycled == null) {
            TvFocusHelper.disableClippingForFocus(shelf);
            shelf.setFocusAlignment(FOCUS_LINE);
            shelf.setMagneticSnapPolicy(mMagneticSnapPolicy);
            shelf.setHapticDetentConfig(HapticDetentConfig.defaults());
            shelf.setItemViewCacheSize(SHELF_CACHE_SIZE);
            shelf.setItemPrefetchEnabled(true);
        }
        shelf.setOnItemClickListener(prints);
        mState.bind(prints.mId, shelf, prints);
        return row;
    }

    private static final class Prints extends BaseAdapter
            implements AdapterView.OnItemClickListener,
                    View.OnClickListener,
                    SharedRowPoolProvider {
        private final long mId;
        private final int mScene;
        private final CoastAdapter mPhotos;
        private final PrintNoteListener mListener;
        private final SharedRowPool mPool;
        private final boolean mTvMode;

        Prints(
                final long id,
                final int scene,
                final CoastAdapter photos,
                final PrintNoteListener listener,
                final SharedRowPool pool,
                final boolean tvMode) {
            mPool = pool;
            mId = id;
            mScene = scene;
            mPhotos = photos;
            mListener = listener;
            mTvMode = tvMode;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int type) {
            return type == 0 ? mPool : null;
        }

        private int photoAt(final int crop) {
            return mScene + crop * (mPhotos.getCount() / CoastalCatalog.TILES);
        }

        @Override
        public int getCount() {
            return CoastalCatalog.TILES;
        }

        @Override
        public String getItem(final int position) {
            return mPhotos.getItem(photoAt(position));
        }

        @Override
        public long getItemId(final int position) {
            return mPhotos.getItemId(photoAt(position));
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final int photo = photoAt(position);
            final View card = mPhotos.getView(photo, recycled, parent);
            final View note = CoastAdapter.noteButton(card);
            note.setTag(mPhotos.noteAt(photo));
            note.setContentDescription(
                    card.getResources().getString(R.string.coastal_note_for, getItem(position)));
            note.setOnClickListener(this);
            if (mTvMode) {
                // Single-step TV focus: focus lands on card root; OK opens print, Y opens note.
                note.setFocusable(false);
                note.setFocusableInTouchMode(false);
            }
            return card;
        }

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mListener.onPrintSelected(getItem(position));
        }

        @Override
        public void onClick(final View note) {
            mListener.onPrintSelected((String) note.getTag());
        }
    }

    private static final class ShelfHolder {
        private final TextView mTitle;
        private final ListView<Prints> mShelf;

        private ShelfHolder(final View row) {
            mTitle = row.findViewById(R.id.coastal_shelf_title);
            mShelf = row.findViewById(R.id.coastal_shelf);
        }

        private static ShelfHolder from(final View row) {
            final Object tag = row.getTag();
            if (tag instanceof ShelfHolder) {
                return (ShelfHolder) tag;
            }
            final ShelfHolder holder = new ShelfHolder(row);
            row.setTag(holder);
            return holder;
        }
    }
}
