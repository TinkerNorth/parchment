// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.home;

import android.os.Bundle;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.List;
import java.util.Objects;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.data.TvBrowseCatalog;
import mobi.parchment.data.TvBrowseCatalog.BrowseItem;
import mobi.parchment.data.TvBrowseCatalog.RailSpec;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.host.TvAudioEngine;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.TvFocusHelper;
import mobi.parchment.widget.adapterview.SharedRowPool;
import mobi.parchment.widget.adapterview.ShelfStateStore;
import mobi.parchment.widget.adapterview.listview.ListView;

/** Coordinates focus, playback and navigation across the TV home rails. */
public final class TvBrowseHome {
    private static final String STATE_SHELVES = "tvBrowseShelves";
    private static final int SHARED_CARD_POOL_CAPACITY = 16;
    private static final int SHELF_CACHE_SIZE = 2;

    private final BaseSampleActivity mActivity;
    private final ShelfStateStore mShelfState = new ShelfStateStore();
    private final SharedRowPool mCardPool = new SharedRowPool(SHARED_CARD_POOL_CAPACITY);
    private final TvAudioEngine mAudio;
    private final TvBrowseHeroBinder mHero;
    private final List<RailSpec> mRails = TvBrowseCatalog.buildRails();
    private final ListView<TvBrowseRailsAdapter> mOuterShelves;
    private boolean mDestroyed;

    public TvBrowseHome(
            @NonNull final BaseSampleActivity activity, @Nullable final Bundle savedState) {
        mActivity = activity;
        if (savedState != null) {
            mShelfState.restoreState(savedState.getBundle(STATE_SHELVES));
        }
        mAudio = Objects.requireNonNull(activity.tvAudio());
        mHero = new TvBrowseHeroBinder(activity);
        mOuterShelves = activity.findViewById(R.id.tv_browse_shelves);
        final View searchButton = activity.findViewById(R.id.tv_home_search);
        searchButton.setOnClickListener(new SearchClickListener(this));
        TvFocusHelper.disableClippingForFocus(mOuterShelves);
        mOuterShelves.setItemViewCacheSize(SHELF_CACHE_SIZE);
        mOuterShelves.setItemPrefetchEnabled(true);
        mOuterShelves.setAdapter(new TvBrowseRailsAdapter(this, mRails));
        final RailSpec first = mRails.get(0);
        mHero.show(first, first.mItems.get(0), false);
        TvFocusHelper.requestInitialContentFocus(mOuterShelves);
    }

    public void onSaveInstanceState(@NonNull final Bundle outState) {
        outState.putBundle(STATE_SHELVES, mShelfState.saveState());
    }

    public void onDestroy() {
        mDestroyed = true;
        mActivity.findViewById(R.id.tv_home_search).setOnClickListener(null);
        for (int index = 0; index < mOuterShelves.getChildCount(); index++) {
            final View row = mOuterShelves.getChildAt(index);
            final ListView<?> rail = row.findViewById(R.id.tv_rail_list);
            rail.setOnItemClickListener(null);
            rail.setAdapter(null);
        }
        mOuterShelves.setAdapter(null);
        mHero.close();
    }

    public ListView<?> outerShelvesForTest() {
        return mOuterShelves;
    }

    public List<RailSpec> railsForTest() {
        return mRails;
    }

    public SharedRowPool cardPool() {
        return mCardPool;
    }

    ShelfStateStore shelfState() {
        return mShelfState;
    }

    TvAudioEngine audio() {
        return mAudio;
    }

    private void open(final SampleDestination destination) {
        if (mDestroyed) {
            return;
        }
        mAudio.playSelectChime();
        SampleNavigator.open(mActivity, destination);
    }

    void onCardFocused(@NonNull final RailSpec rail, @NonNull final BrowseItem item) {
        if (mDestroyed) {
            return;
        }
        mHero.show(rail, item, true);
        mAudio.playFocusTick();
    }

    void onCardActivated(@NonNull final BrowseItem item) {
        open(item.mDestination);
    }

    private static final class SearchClickListener implements View.OnClickListener {
        private final TvBrowseHome mHome;

        private SearchClickListener(final TvBrowseHome home) {
            mHome = home;
        }

        @Override
        public void onClick(final View view) {
            mHome.open(SampleDestination.CATALOG);
        }
    }
}
