// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.data;

import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import mobi.parchment.widget.adapterview.ParallaxSceneMap;

public enum AtlasWalk {
    PASSAGE(
            R.string.atlas_passage,
            R.string.atlas_passage_hint,
            R.layout.atlas_passage,
            ParallaxOptions.Presentation.STRIP,
            ParallaxOptions.Alignment.CENTER,
            Page.CAPTION,
            Page.PRINT),
    FIELD_CARDS(
            R.string.atlas_field_cards,
            R.string.atlas_field_hint,
            R.layout.atlas_field_cards,
            ParallaxOptions.Presentation.STRIP,
            ParallaxOptions.Alignment.START,
            Page.NOTES,
            Page.PRINT),
    CONTACT_SHEETS(
            R.string.atlas_contact,
            R.string.atlas_contact_hint,
            R.layout.atlas_contact,
            ParallaxOptions.Presentation.ONE_SCENE,
            ParallaxOptions.Alignment.SNAP,
            Page.CAPTION,
            Page.COLLAGE),
    SOUNDINGS(
            R.string.atlas_soundings,
            R.string.atlas_soundings_hint,
            R.layout.atlas_soundings,
            ParallaxOptions.Presentation.ONE_SCENE,
            ParallaxOptions.Alignment.SNAP,
            Page.DEPTH_NOTES,
            Page.DEPTH_PRINT),
    FIELD_LOG(
            R.string.atlas_field_log,
            R.string.atlas_log_hint,
            R.layout.atlas_field_log,
            ParallaxOptions.Presentation.ONE_SCENE,
            ParallaxOptions.Alignment.START,
            Page.FIELD_NOTE,
            Page.PRINT);

    public enum Page {
        CAPTION,
        PRINT,
        NOTES,
        COLLAGE,
        DEPTH_NOTES,
        DEPTH_PRINT,
        FIELD_NOTE;

        public long idFor(final int position) {
            return ((long) ordinal() << Integer.SIZE) + position;
        }
    }

    public static final class FieldLog {
        private static final int[] ROUTE = {3, 0, 2, 1, 4};

        private FieldLog() {}

        public static int size() {
            return ROUTE.length;
        }

        public static int place(final int position) {
            return ROUTE[position];
        }

        private static ParallaxSceneMap scenes() {
            final long[] notes = new long[ROUTE.length];
            final long[] prints = new long[ROUTE.length];
            for (int index = 0; index < ROUTE.length; index++) {
                final int place = ROUTE[index];
                notes[index] = Page.FIELD_NOTE.idFor(place);
                prints[index] = Page.PRINT.idFor(place);
            }
            return new ParallaxSceneMap(notes, prints);
        }
    }

    public final ParallaxOptions.Presentation mPresentation;
    public final ParallaxOptions mOptions;
    public final int mTitle;
    public final int mHint;
    public final int mLayout;
    public final Page mForeground;
    public final Page mBackground;

    AtlasWalk(
            final int title,
            final int hint,
            final int layout,
            final ParallaxOptions.Presentation presentation,
            final ParallaxOptions.Alignment alignment,
            final Page foreground,
            final Page background) {
        mPresentation = presentation;
        final ParallaxOptions.Builder options =
                new ParallaxOptions.Builder().presentation(presentation).alignment(alignment);
        if (presentation == ParallaxOptions.Presentation.STRIP) {
            options.interior(ParallaxOptions.Interior.LANDMARK)
                    .edges(ParallaxOptions.Edges.ENDS_TOGETHER);
        }
        if (foreground == Page.FIELD_NOTE) options.sceneMap(FieldLog.scenes());
        mOptions = options.build();
        mTitle = title;
        mHint = hint;
        mLayout = layout;
        mForeground = foreground;
        mBackground = background;
    }
}
