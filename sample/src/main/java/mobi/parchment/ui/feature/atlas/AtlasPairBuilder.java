// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.atlas;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.BaseAdapter;
import mobi.parchment.data.AtlasPair;
import mobi.parchment.playground.OrientationOption;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.PlaygroundTheme;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;

public final class AtlasPairBuilder {
    private AtlasPairBuilder() {}

    public static ParallaxView create(final Context context, final AtlasPair pair) {
        final ParallaxView stage = new ParallaxView(context);
        addPlane(stage, pair.mBackground, false);
        addPlane(stage, pair.mFront, true);
        stage.setOptions(
                new ParallaxOptions.Builder()
                        .presentation(pair.mPresentation)
                        .alignment(pair.mAlignment)
                        .curve(pair.mCurve)
                        .edges(pair.mEdges)
                        .interior(pair.mInterior)
                        .underfill(pair.mUnderfill)
                        .seam(pair.mSeam)
                        .handoff(pair.mHandoff)
                        .fallback(pair.mFallback)
                        .build());
        return stage;
    }

    private static void addPlane(
            final ParallaxView stage, final PlaygroundOptions options, final boolean foreground) {
        final Context theme = PlaygroundTheme.contextFor(stage.getContext(), options);
        final ViewKind kind = options.getViewKind();
        final LayoutInflater inflater = LayoutInflater.from(theme);
        final View layout = inflater.inflate(kind.getLayoutResourceId(), stage, false);
        final AbstractAdapterView<BaseAdapter, ?> plane = layout.findViewById(R.id.parchment_view);
        plane.setId(foreground ? R.id.atlas_foreground : R.id.atlas_background);
        plane.setPadding(0, 0, 0, 0);
        if (kind == ViewKind.gridPatternView)
            options.getPattern().addTo((GridPatternView<?>) plane);
        plane.setAdapter(AtlasAdapter.forPlane(stage.getContext(), options, foreground));
        stage.addView(plane);
    }

    public static String description(final Context context, final AtlasPair pair) {
        final int direction =
                pair.mFront.getOrientation() == OrientationOption.vertical
                        ? R.string.atlas_swipe_vertical
                        : R.string.atlas_swipe_horizontal;
        return context.getString(
                R.string.atlas_pair_summary,
                context.getString(pair.mFront.getViewKind().getTitleResourceId()),
                context.getString(pair.mBackground.getViewKind().getTitleResourceId()),
                context.getString(direction));
    }
}
