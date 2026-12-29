// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.data;

import mobi.parchment.domain.spatial.SpatialMode;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.Preset;

/** Immutable screen descriptions. Android extras are materialized only when navigating. */
public final class SampleDestination {
    public enum Screen {
        CATALOG,
        SPATIAL,
        EDITORIAL,
        CINEMA,
        MOTION,
        ARCHIVE,
        SELECTION,
        LOAD_STATES,
        DISPATCHES,
        RECYCLING,
        SURVEY,
        PLAYGROUND,
        ATLAS,
        ATLAS_SETUP,
        DEMO,
        GUIDE,
        FIELD_NOTE
    }

    public static final SampleDestination CATALOG = new SampleDestination(Screen.CATALOG, null);
    public static final SampleDestination SPATIAL = new SampleDestination(Screen.SPATIAL, null);
    public static final SampleDestination EDITORIAL = new SampleDestination(Screen.EDITORIAL, null);
    public static final SampleDestination CINEMA = new SampleDestination(Screen.CINEMA, null);
    public static final SampleDestination MOTION = new SampleDestination(Screen.MOTION, null);
    public static final SampleDestination ARCHIVE = new SampleDestination(Screen.ARCHIVE, null);
    public static final SampleDestination SELECTION = new SampleDestination(Screen.SELECTION, null);
    public static final SampleDestination LOAD_STATES =
            new SampleDestination(Screen.LOAD_STATES, null);
    public static final SampleDestination DISPATCHES =
            new SampleDestination(Screen.DISPATCHES, null);
    public static final SampleDestination RECYCLING = new SampleDestination(Screen.RECYCLING, null);
    public static final SampleDestination SURVEY = new SampleDestination(Screen.SURVEY, null);
    public static final SampleDestination PLAYGROUND =
            new SampleDestination(Screen.PLAYGROUND, null);

    public final Screen mScreen;
    public final String mName;
    public final int mPlace;
    public final PlaygroundOptions mOptions;
    public final AtlasPair mPair;

    private SampleDestination(final Screen screen, final String name) {
        this(screen, name, -1, null, null);
    }

    private SampleDestination(
            final Screen screen,
            final String name,
            final int place,
            final PlaygroundOptions options,
            final AtlasPair pair) {
        mScreen = screen;
        mName = name;
        mPlace = place;
        mOptions = options;
        mPair = pair;
    }

    public static SampleDestination spatial(final SpatialMode selection) {
        return new SampleDestination(Screen.SPATIAL, selection.name());
    }

    public static SampleDestination catalog(final Topic selection) {
        return new SampleDestination(Screen.CATALOG, selection.name());
    }

    public static SampleDestination playground(final SetupPage selection) {
        return new SampleDestination(Screen.PLAYGROUND, selection.name());
    }

    public static SampleDestination atlas(final AtlasWalk selection) {
        return new SampleDestination(Screen.ATLAS, selection.name());
    }

    public static SampleDestination demo(final Preset selection) {
        return new SampleDestination(Screen.DEMO, selection.name());
    }

    public static SampleDestination guide(final Guide selection) {
        return new SampleDestination(Screen.GUIDE, selection.name());
    }

    public static SampleDestination fieldNote(final int place) {
        return new SampleDestination(Screen.FIELD_NOTE, null, place, null, null);
    }

    public static SampleDestination atlasSetup(final PlaygroundOptions front) {
        return new SampleDestination(Screen.ATLAS_SETUP, null, -1, front, null);
    }

    public static SampleDestination demo(final PlaygroundOptions options) {
        return new SampleDestination(Screen.DEMO, null, -1, options, null);
    }

    public static SampleDestination atlas(final AtlasPair pair) {
        return new SampleDestination(Screen.ATLAS, null, -1, null, pair);
    }
}
