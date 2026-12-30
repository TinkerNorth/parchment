// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.data.Topic;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.home.MenuCard;
import mobi.parchment.ui.feature.home.TvBrowseHome;
import mobi.parchment.ui.widget.CoastImage;

public final class MenuActivity extends BaseSampleActivity {
    @Nullable private TvBrowseHome mTvHome;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        if (isTv()) {
            setContentView(R.layout.activity_menu_tv);
            setTvHint(R.string.tv_hint_home);
            mTvHome = new TvBrowseHome(this, state);
            managePool(mTvHome.cardPool());
            return;
        }
        setContentView(R.layout.activity_menu);
        findViewById(R.id.menu_search).setOnClickListener(new MenuCard(SampleDestination.CATALOG));
        final View atlas = findViewById(R.id.open_atlas);
        atlas.setClipToOutline(true);
        atlas.setOnClickListener(new MenuCard(SampleDestination.atlas(AtlasWalk.PASSAGE)));
        this.<CoastImage>findViewById(R.id.menu_gallery_print).showTop(R.drawable.atlas_light);
        feature(
                R.id.open_carousel,
                R.id.menu_carousel_print,
                R.drawable.atlas_arch,
                Preset.coastalCarousel);
        feature(
                R.id.open_mosaic,
                R.id.menu_mosaic_print,
                R.drawable.atlas_wharf,
                Preset.chapterMosaics);

        MenuCard.heading(findViewById(R.id.menu_browse));
        final ViewGroup items = findViewById(R.id.menu_items);
        final ViewGroup flagships = findViewById(R.id.menu_flagships);
        items.removeView(flagships);
        for (final Topic topic : Topic.values()) {
            MenuCard.add(
                    items,
                    topic.mTitle,
                    topic.mDetail,
                    topic.mIcon,
                    SampleDestination.catalog(topic));
        }
        MenuCard.add(
                        items,
                        R.string.menu_custom_setup,
                        R.string.menu_custom_description,
                        R.drawable.menu_customize,
                        SampleDestination.PLAYGROUND)
                .setId(R.id.open_custom);

        MenuCard.heading(flagships.findViewById(R.id.menu_flagships_heading));
        addFlagship(
                flagships,
                R.id.open_spatial,
                R.string.spatial_gallery_title,
                R.string.spatial_gallery_description,
                R.drawable.atlas_stacks,
                SampleDestination.SPATIAL);
        addFlagship(
                flagships,
                R.id.open_editorial,
                R.string.editorial_issue_title,
                R.string.editorial_issue_description,
                R.drawable.atlas_light,
                SampleDestination.EDITORIAL);
        addFlagship(
                flagships,
                R.id.open_cinema,
                R.string.coastal_cinema_title,
                R.string.coastal_cinema_description,
                R.drawable.atlas_pool,
                SampleDestination.CINEMA);
        items.addView(flagships);
    }

    @Override
    protected void onSaveInstanceState(@NonNull final Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mTvHome != null) {
            mTvHome.onSaveInstanceState(outState);
        }
    }

    @Override
    protected void onDestroy() {
        if (mTvHome != null) {
            mTvHome.onDestroy();
            mTvHome = null;
        }
        super.onDestroy();
    }

    @Nullable
    TvBrowseHome tvHomeForTest() {
        return mTvHome;
    }

    private void addFlagship(
            final ViewGroup container,
            final int id,
            final int title,
            final int detail,
            final int artwork,
            final SampleDestination destination) {
        final View row =
                LayoutInflater.from(container.getContext())
                        .inflate(R.layout.flagship_card, container, false);
        row.setId(id);
        final CoastImage thumbnail = row.findViewById(R.id.flagship_thumbnail);
        thumbnail.showCentered(artwork);
        thumbnail.setClipToOutline(true);
        final TextView titleView = row.findViewById(R.id.flagship_title);
        final TextView detailView = row.findViewById(R.id.flagship_detail);
        titleView.setText(title);
        detailView.setText(detail);
        row.setContentDescription(
                getString(
                        R.string.menu_card_description, titleView.getText(), detailView.getText()));
        row.setOnClickListener(new MenuCard(destination));
        container.addView(row);
    }

    private void feature(
            final int cardId, final int printId, final int artwork, final Preset preset) {
        final View card = findViewById(cardId);
        card.setClipToOutline(true);
        card.setContentDescription(
                getString(
                        R.string.menu_card_description,
                        getString(preset.getTitleResourceId()),
                        getString(preset.getDescriptionResourceId())));
        card.setOnClickListener(new MenuCard(SampleDestination.demo(preset)));
        this.<CoastImage>findViewById(printId).showCentered(artwork);
    }
}
