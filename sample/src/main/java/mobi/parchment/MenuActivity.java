// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;

public final class MenuActivity extends Activity {
    @Nullable private TvBrowseHome mTvHome;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        if (TvMode.isTelevision(this)) {
            mTvHome = new TvBrowseHome(this, state);
            return;
        }
        setContentView(R.layout.activity_menu);
        findViewById(R.id.menu_search)
                .setOnClickListener(new MenuCard(new Intent(this, CatalogActivity.class)));
        final View atlas = findViewById(R.id.open_atlas);
        atlas.setClipToOutline(true);
        atlas.setOnClickListener(
                new MenuCard(ParallaxGalleryActivity.intentFor(this, AtlasWalk.PASSAGE)));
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
                    CatalogActivity.intentFor(this, topic));
        }
        MenuCard.add(
                        items,
                        R.string.menu_custom_setup,
                        R.string.menu_custom_description,
                        R.drawable.menu_customize,
                        PlaygroundActivity.intentFor(this))
                .setId(R.id.open_custom);

        MenuCard.heading(flagships.findViewById(R.id.menu_flagships_heading));
        addFlagship(
                flagships,
                R.id.open_spatial,
                R.string.spatial_gallery_title,
                R.string.spatial_gallery_description,
                R.drawable.atlas_stacks,
                new Intent(this, SpatialGalleryActivity.class));
        addFlagship(
                flagships,
                R.id.open_editorial,
                R.string.editorial_issue_title,
                R.string.editorial_issue_description,
                R.drawable.atlas_light,
                new Intent(this, EditorialIssueActivity.class));
        addFlagship(
                flagships,
                R.id.open_cinema,
                R.string.coastal_cinema_title,
                R.string.coastal_cinema_description,
                R.drawable.atlas_pool,
                new Intent(this, CoastalCinemaActivity.class));
        items.addView(flagships);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (mTvHome != null) {
            mTvHome.onStart();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mTvHome != null) {
            mTvHome.onResume();
        }
    }

    @Override
    protected void onStop() {
        if (mTvHome != null) {
            mTvHome.onStop();
        }
        super.onStop();
    }

    @Override
    protected void onSaveInstanceState(@NonNull final Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mTvHome != null) {
            mTvHome.onSaveInstanceState(outState);
        }
    }

    @Override
    public void onTrimMemory(final int level) {
        super.onTrimMemory(level);
        if (mTvHome != null) {
            mTvHome.onTrimMemory(level);
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        if (mTvHome != null) {
            mTvHome.onLowMemory();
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

    @Override
    public boolean dispatchKeyEvent(final KeyEvent event) {
        if (mTvHome != null && mTvHome.handleKeyEvent(event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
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
            final Intent intent) {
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
        row.setOnClickListener(new MenuCard(intent));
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
        card.setOnClickListener(new MenuCard(DemoActivity.intentFor(this, preset)));
        this.<CoastImage>findViewById(printId).showCentered(artwork);
    }
}
