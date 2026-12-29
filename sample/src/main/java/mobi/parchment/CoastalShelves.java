// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.TextView;
import androidx.annotation.Nullable;
import mobi.parchment.generated.CoastalShelfPrintFactory;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.HapticDetentConfig;
import mobi.parchment.widget.adapterview.MagneticSnapPolicy;
import mobi.parchment.widget.adapterview.SharedRowPool;
import mobi.parchment.widget.adapterview.SharedRowPoolProvider;
import mobi.parchment.widget.adapterview.ShelfStateStore;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.listview.ListView;

final class CoastalShelves extends BaseAdapter {
    private static final SnapAlignment FOCUS_LINE = new SnapAlignment(.5, .5);
    private static final int POOL_CAPACITY = 8;
    private static final int WARM_CARD_COUNT = 6;
    private static final int SHELF_CACHE_SIZE = 4;
    private static final int MAGNETIC_CAPTURE_RADIUS_DP = 48;
    private static final int MAGNETIC_ESCAPE_VELOCITY_DP_PER_SEC = 2200;

    private final ShelfStateStore mState = new ShelfStateStore();
    private final Prints[] mShelves;
    private final SharedRowPool mCards = new SharedRowPool(POOL_CAPACITY);
    private AsyncPoolWarmer mWarmer;
    private final CoastAdapter mPhotos;
    private final MagneticSnapPolicy mMagneticSnapPolicy;
    private final boolean mTvMode;
    @Nullable private final TvAudioFeedback mAudio;

    CoastalShelves(final Context context, final TextView status, final Bundle saved) {
        this(context, status, saved, null);
    }

    CoastalShelves(
            final Context context,
            final TextView status,
            final Bundle saved,
            @Nullable final TvAudioFeedback audio) {
        mState.restoreState(saved);
        mTvMode = TvMode.isTelevision(context);
        mAudio = audio;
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
        mWarmer = new AsyncPoolWarmer(context);
        mWarmer.warm(mCards, CoastalShelfPrintFactory.INSTANCE, 0, WARM_CARD_COUNT);
        mShelves =
                new Prints[] {
                    new Prints(101, 0, mPhotos, status, mCards, mTvMode),
                    new Prints(203, 1, mPhotos, status, mCards, mTvMode),
                    new Prints(307, 2, mPhotos, status, mCards, mTvMode),
                    new Prints(409, 3, mPhotos, status, mCards, mTvMode),
                    new Prints(503, 4, mPhotos, status, mCards, mTvMode),
                    new Prints(607, 5, mPhotos, status, mCards, mTvMode)
                };
    }

    void close() {
        if (mWarmer != null) {
            mWarmer.close();
            mWarmer = null;
        }
        mCards.close();
    }

    void trimMemory() {
        mCards.clear();
        if (mWarmer != null) {
            mWarmer.close();
            mWarmer = null;
        }
    }

    boolean openFocusedFieldNote(final View outerHost) {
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

    SharedRowPool sharedPool() {
        return mCards;
    }

    CoastAdapter photosAdapter() {
        return mPhotos;
    }

    MagneticSnapPolicy magneticSnapPolicy() {
        return mMagneticSnapPolicy;
    }

    Bundle saveState() {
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
        final TextView title = row.findViewById(R.id.coastal_shelf_title);
        title.setText(prints.getItem(0));
        final ListView<Prints> shelf = row.findViewById(R.id.coastal_shelf);
        if (recycled == null) {
            TvFocusHelper.disableClippingForFocus(shelf);
            shelf.setFocusAlignment(FOCUS_LINE);
            shelf.setMagneticSnapPolicy(mMagneticSnapPolicy);
            shelf.setHapticDetentConfig(HapticDetentConfig.defaults());
            shelf.setItemViewCacheSize(SHELF_CACHE_SIZE);
            shelf.setItemPrefetchEnabled(true);
            if (mAudio != null) {
                mAudio.manageSystemSoundSuppression(shelf);
            }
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
        private final TextView mStatus;
        private final SharedRowPool mPool;
        private final boolean mTvMode;

        Prints(
                final long id,
                final int scene,
                final CoastAdapter photos,
                final TextView status,
                final SharedRowPool pool,
                final boolean tvMode) {
            mPool = pool;
            mId = id;
            mScene = scene;
            mPhotos = photos;
            mStatus = status;
            mTvMode = tvMode;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int type) {
            return type == 0 ? mPool : null;
        }

        private int photoAt(final int crop) {
            return mScene + crop * (mPhotos.getCount() / AtlasAdapter.TILES);
        }

        @Override
        public int getCount() {
            return AtlasAdapter.TILES;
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
            final View note = card.findViewById(R.id.coastal_note);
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
            mStatus.setText(getItem(position));
        }

        @Override
        public void onClick(final View note) {
            mStatus.setText((String) note.getTag());
        }
    }
}
