// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import mobi.parchment.sample.R;

enum AtlasWalk {
    PASSAGE(
            R.string.atlas_passage,
            R.string.atlas_passage_hint,
            R.layout.atlas_passage,
            AtlasAdapter.Page.CAPTION,
            AtlasAdapter.Page.PRINT),
    FIELD_CARDS(
            R.string.atlas_field_cards,
            R.string.atlas_field_hint,
            R.layout.atlas_field_cards,
            AtlasAdapter.Page.NOTES,
            AtlasAdapter.Page.PRINT),
    CONTACT_SHEETS(
            R.string.atlas_contact,
            R.string.atlas_contact_hint,
            R.layout.atlas_contact,
            AtlasAdapter.Page.CAPTION,
            AtlasAdapter.Page.COLLAGE),
    SOUNDINGS(
            R.string.atlas_soundings,
            R.string.atlas_soundings_hint,
            R.layout.atlas_soundings,
            AtlasAdapter.Page.DEPTH_NOTES,
            AtlasAdapter.Page.DEPTH_PRINT);

    final int mTitle;
    final int mHint;
    final int mLayout;
    final AtlasAdapter.Page mForeground;
    final AtlasAdapter.Page mBackground;

    AtlasWalk(
            final int title,
            final int hint,
            final int layout,
            final AtlasAdapter.Page foreground,
            final AtlasAdapter.Page background) {
        mTitle = title;
        mHint = hint;
        mLayout = layout;
        mForeground = foreground;
        mBackground = background;
    }
}
