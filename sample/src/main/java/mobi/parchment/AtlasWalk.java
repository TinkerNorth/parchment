// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.ParallaxOptions;

enum AtlasWalk {
    PASSAGE(
            R.string.atlas_passage,
            R.string.atlas_passage_hint,
            R.layout.atlas_passage,
            ParallaxOptions.Presentation.STRIP,
            ParallaxOptions.Alignment.CENTER,
            AtlasAdapter.Page.CAPTION,
            AtlasAdapter.Page.PRINT),
    FIELD_CARDS(
            R.string.atlas_field_cards,
            R.string.atlas_field_hint,
            R.layout.atlas_field_cards,
            ParallaxOptions.Presentation.STRIP,
            ParallaxOptions.Alignment.START,
            AtlasAdapter.Page.NOTES,
            AtlasAdapter.Page.PRINT),
    CONTACT_SHEETS(
            R.string.atlas_contact,
            R.string.atlas_contact_hint,
            R.layout.atlas_contact,
            ParallaxOptions.Presentation.ONE_SCENE,
            ParallaxOptions.Alignment.SNAP,
            AtlasAdapter.Page.CAPTION,
            AtlasAdapter.Page.COLLAGE),
    SOUNDINGS(
            R.string.atlas_soundings,
            R.string.atlas_soundings_hint,
            R.layout.atlas_soundings,
            ParallaxOptions.Presentation.ONE_SCENE,
            ParallaxOptions.Alignment.SNAP,
            AtlasAdapter.Page.DEPTH_NOTES,
            AtlasAdapter.Page.DEPTH_PRINT),
    FIELD_LOG(
            R.string.atlas_field_log,
            R.string.atlas_log_hint,
            R.layout.atlas_field_log,
            ParallaxOptions.Presentation.ONE_SCENE,
            ParallaxOptions.Alignment.START,
            AtlasAdapter.Page.FIELD_NOTE,
            AtlasAdapter.Page.PRINT);

    final ParallaxOptions.Presentation mPresentation;
    final ParallaxOptions mOptions;
    final int mTitle;
    final int mHint;
    final int mLayout;
    final AtlasAdapter.Page mForeground;
    final AtlasAdapter.Page mBackground;

    AtlasWalk(
            final int title,
            final int hint,
            final int layout,
            final ParallaxOptions.Presentation presentation,
            final ParallaxOptions.Alignment alignment,
            final AtlasAdapter.Page foreground,
            final AtlasAdapter.Page background) {
        mPresentation = presentation;
        final ParallaxOptions.Builder options =
                new ParallaxOptions.Builder().presentation(presentation).alignment(alignment);
        if (presentation == ParallaxOptions.Presentation.STRIP) {
            options.interior(ParallaxOptions.Interior.LANDMARK)
                    .edges(ParallaxOptions.Edges.ENDS_TOGETHER);
        }
        if (foreground == AtlasAdapter.Page.FIELD_NOTE) options.sceneMap(AtlasFieldLog.scenes());
        mOptions = options.build();
        mTitle = title;
        mHint = hint;
        mLayout = layout;
        mForeground = foreground;
        mBackground = background;
    }
}
