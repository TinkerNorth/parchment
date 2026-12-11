// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;

public final class MenuActivity extends Activity {

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_menu);
        final View gallery = findViewById(R.id.open_atlas);
        gallery.setClipToOutline(true);
        gallery.setOnClickListener(new OpenAtlas());
        final CoastImage hero = findViewById(R.id.menu_gallery_print);
        hero.showTop(R.drawable.atlas_light);
        bindCard(
                findViewById(R.id.open_custom),
                R.string.menu_custom_setup,
                R.string.menu_custom_description,
                R.drawable.menu_customize,
                ImageView.ScaleType.CENTER,
                new OpenCustom());

        bindCard(
                findViewById(R.id.open_load_states),
                R.string.load_title,
                R.string.load_description,
                R.drawable.menu_listener,
                ImageView.ScaleType.CENTER,
                new OpenLoadStates());
        bindCard(
                findViewById(R.id.open_archive_prints),
                R.string.archive_title,
                R.string.archive_description,
                R.drawable.menu_listener,
                ImageView.ScaleType.CENTER,
                new OpenArchivePrints());
        final ViewGroup items = findViewById(R.id.menu_items);
        for (final Preset.Group group : Preset.Group.values()) {
            addGroup(items, group);
        }
    }

    private void addGroup(final ViewGroup items, final Preset.Group group) {
        final LayoutInflater inflater = getLayoutInflater();
        final TextView heading = (TextView) inflater.inflate(R.layout.menu_heading, items, false);
        heading.setText(group.getTitleResourceId());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            heading.setAccessibilityHeading(true);
        }
        items.addView(heading);

        final ImageView.ScaleType scale =
                group == Preset.Group.views
                        ? ImageView.ScaleType.CENTER_CROP
                        : ImageView.ScaleType.CENTER;
        for (final Preset preset : Preset.in(group)) {
            final View card = inflater.inflate(R.layout.menu_button, items, false);
            bindCard(
                    card,
                    preset.getTitleResourceId(),
                    preset.getDescriptionResourceId(),
                    preset.getArtworkResourceId(),
                    scale,
                    new OpenExample(preset));
            items.addView(card);
        }
    }

    private void bindCard(
            final View card,
            final int title,
            final int description,
            final int artwork,
            final ImageView.ScaleType scale,
            final View.OnClickListener listener) {
        final CoastImage thumbnail = card.findViewById(R.id.menu_thumbnail);
        if (scale == ImageView.ScaleType.CENTER_CROP) {
            thumbnail.showCentered(artwork);
        } else {
            thumbnail.setScaleType(scale);
            thumbnail.setImageResource(artwork);
        }
        thumbnail.setClipToOutline(true);
        final TextView heading = card.findViewById(R.id.menu_row_title);
        heading.setText(title);
        final TextView detail = card.findViewById(R.id.menu_row_description);
        detail.setText(description);
        card.setContentDescription(
                getString(R.string.menu_card_description, heading.getText(), detail.getText()));
        card.setOnClickListener(listener);
    }

    private static final class OpenAtlas implements View.OnClickListener {
        @Override
        public void onClick(final View view) {
            final Context context = view.getContext();
            context.startActivity(ParallaxGalleryActivity.intentFor(context, AtlasWalk.PASSAGE));
        }
    }

    private static final class OpenArchivePrints implements View.OnClickListener {
        @Override
        public void onClick(final View view) {
            final Context context = view.getContext();
            context.startActivity(new Intent(context, ArchivePrintsActivity.class));
        }
    }

    private static final class OpenLoadStates implements View.OnClickListener {
        @Override
        public void onClick(final View view) {
            final Context context = view.getContext();
            context.startActivity(new Intent(context, CollectionLoadStatesActivity.class));
        }
    }

    private static final class OpenCustom implements View.OnClickListener {
        @Override
        public void onClick(final View view) {
            final Context context = view.getContext();
            context.startActivity(PlaygroundActivity.intentFor(context));
        }
    }

    private static final class OpenExample implements View.OnClickListener {

        private final Preset mPreset;

        private OpenExample(final Preset preset) {
            mPreset = preset;
        }

        @Override
        public void onClick(final View view) {
            final Context context = view.getContext();
            context.startActivity(DemoActivity.intentFor(context, mPreset));
        }
    }
}
