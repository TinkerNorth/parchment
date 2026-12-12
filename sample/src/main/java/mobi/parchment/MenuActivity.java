// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;

public final class MenuActivity extends Activity {
    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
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
