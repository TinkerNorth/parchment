// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.content.Context;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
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
        findViewById(R.id.menu_gallery_print).addOnLayoutChangeListener(new FrameLighthouse());
        bindCard(
                findViewById(R.id.open_custom),
                R.string.menu_custom_setup,
                R.string.menu_custom_description,
                R.drawable.menu_customize,
                ImageView.ScaleType.CENTER,
                new OpenCustom());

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
        final ImageView thumbnail = card.findViewById(R.id.menu_thumbnail);
        thumbnail.setImageResource(artwork);
        thumbnail.setScaleType(scale);
        thumbnail.setClipToOutline(true);
        final TextView heading = card.findViewById(R.id.menu_row_title);
        heading.setText(title);
        final TextView detail = card.findViewById(R.id.menu_row_description);
        detail.setText(description);
        card.setContentDescription(
                getString(R.string.menu_card_description, heading.getText(), detail.getText()));
        card.setOnClickListener(listener);
    }

    private static final class FrameLighthouse implements View.OnLayoutChangeListener {
        @Override
        public void onLayoutChange(
                final View view,
                final int left,
                final int top,
                final int right,
                final int bottom,
                final int oldLeft,
                final int oldTop,
                final int oldRight,
                final int oldBottom) {
            final ImageView image = (ImageView) view;
            final Drawable print = image.getDrawable();
            final float width = print.getIntrinsicWidth();
            final float height = print.getIntrinsicHeight();
            final float scale = Math.max(image.getWidth() / width, image.getHeight() / height);
            final float horizontalInset = (image.getWidth() - width * scale) / 2f;
            final Matrix crop = new Matrix();
            crop.setScale(scale, scale);
            crop.postTranslate(horizontalInset, 0);
            image.setImageMatrix(crop);
        }
    }

    private static final class OpenAtlas implements View.OnClickListener {
        @Override
        public void onClick(final View view) {
            final Context context = view.getContext();
            context.startActivity(ParallaxGalleryActivity.intentFor(context, AtlasWalk.PASSAGE));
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
