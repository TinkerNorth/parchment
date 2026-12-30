// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.host;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import androidx.annotation.Nullable;
import mobi.parchment.ArchivePrintsActivity;
import mobi.parchment.AtlasSetupActivity;
import mobi.parchment.CatalogActivity;
import mobi.parchment.CoastalCinemaActivity;
import mobi.parchment.CollectionLoadStatesActivity;
import mobi.parchment.DemoActivity;
import mobi.parchment.DispatchesActivity;
import mobi.parchment.EditorialIssueActivity;
import mobi.parchment.FieldNoteActivity;
import mobi.parchment.GuideActivity;
import mobi.parchment.MotionActivity;
import mobi.parchment.ParallaxGalleryActivity;
import mobi.parchment.PlaygroundActivity;
import mobi.parchment.PrintSelectionActivity;
import mobi.parchment.RecyclingActivity;
import mobi.parchment.SpatialGalleryActivity;
import mobi.parchment.SurveyIndexActivity;
import mobi.parchment.data.SampleDestination;

public final class SampleNavigator {
    private SampleNavigator() {}

    public static void open(final Context context, final SampleDestination destination) {
        final Intent intent = intent(context, destination);
        context.startActivity(intent);
    }

    public static void openSource(final Context context, final Uri source) {
        final Intent browser = new Intent(Intent.ACTION_VIEW, source);
        context.startActivity(browser);
    }

    public static Intent intent(final Context context, final SampleDestination destination) {
        switch (destination.mScreen) {
            case CATALOG:
                return named(
                        new Intent(context, CatalogActivity.class),
                        CatalogActivity.TOPIC,
                        destination.mName);
            case SPATIAL:
                return named(
                        new Intent(context, SpatialGalleryActivity.class),
                        SpatialGalleryActivity.EXTRA_MODE,
                        destination.mName);
            case EDITORIAL:
                return new Intent(context, EditorialIssueActivity.class);
            case CINEMA:
                return new Intent(context, CoastalCinemaActivity.class);
            case MOTION:
                return new Intent(context, MotionActivity.class);
            case ARCHIVE:
                return new Intent(context, ArchivePrintsActivity.class);
            case SELECTION:
                return new Intent(context, PrintSelectionActivity.class);
            case LOAD_STATES:
                return new Intent(context, CollectionLoadStatesActivity.class);
            case DISPATCHES:
                return new Intent(context, DispatchesActivity.class);
            case RECYCLING:
                return new Intent(context, RecyclingActivity.class);
            case SURVEY:
                return new Intent(context, SurveyIndexActivity.class);
            case PLAYGROUND:
                return named(
                        new Intent(context, PlaygroundActivity.class),
                        PlaygroundActivity.PAGE,
                        destination.mName);
            case ATLAS:
                if (destination.mPair != null) {
                    return new Intent(context, ParallaxGalleryActivity.class)
                            .putExtra(ParallaxGalleryActivity.CUSTOM, destination.mPair.toBundle());
                }
                return new Intent(context, ParallaxGalleryActivity.class)
                        .putExtra(ParallaxGalleryActivity.WALK, destination.mName);
            case ATLAS_SETUP:
                return new Intent(context, AtlasSetupActivity.class)
                        .putExtra(
                                AtlasSetupActivity.FRONT, destination.requireOptions().toBundle());
            case DEMO:
                if (destination.mName != null) {
                    return new Intent(context, DemoActivity.class)
                            .putExtra(DemoActivity.EXTRA_PRESET, destination.mName);
                }
                return new Intent(context, DemoActivity.class)
                        .putExtra(
                                DemoActivity.EXTRA_OPTIONS,
                                destination.requireOptions().toBundle());
            case GUIDE:
                return new Intent(context, GuideActivity.class)
                        .putExtra(GuideActivity.EXTRA_GUIDE, destination.mName);
            case FIELD_NOTE:
                return new Intent(context, FieldNoteActivity.class)
                        .putExtra(FieldNoteActivity.PLACE, destination.mPlace);
            default:
                throw new AssertionError(destination.mScreen);
        }
    }

    private static Intent named(
            final Intent intent, final String key, @Nullable final String selection) {
        if (selection != null) {
            intent.putExtra(key, selection);
        }
        return intent;
    }
}
