// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.widget.BaseAdapter;
import mobi.parchment.playground.OrientationOption;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.PlaygroundTheme;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;

final class AtlasPair {
    final PlaygroundOptions mFront;
    final PlaygroundOptions mBackground;
    final ParallaxOptions.Presentation mPresentation;
    final ParallaxOptions.Alignment mAlignment;
    final ParallaxOptions.Curve mCurve;
    final ParallaxOptions.Edges mEdges;
    final ParallaxOptions.Interior mInterior;

    final ParallaxOptions.Gravity mUnderfill;
    final ParallaxOptions.Seam mSeam;
    final double mHandoff;
    final ParallaxOptions.Fallback mFallback;

    AtlasPair(
            final PlaygroundOptions front,
            final PlaygroundOptions background,
            final ParallaxOptions.Presentation presentation,
            final ParallaxOptions.Alignment alignment,
            final ParallaxOptions.Curve curve,
            final ParallaxOptions.Edges edges,
            final ParallaxOptions.Interior interior,
            final ParallaxOptions.Gravity underfill,
            final ParallaxOptions.Seam seam,
            final double handoff,
            final ParallaxOptions.Fallback fallback) {
        mFront = front;
        mBackground = background;
        mPresentation = presentation;
        mAlignment = alignment;
        mCurve = curve;
        mEdges = edges;
        mInterior = interior;
        mUnderfill = underfill;
        mSeam = seam;
        mHandoff = handoff;
        mFallback = fallback;
    }

    Bundle toBundle() {
        final Bundle bundle = new Bundle();
        bundle.putBundle("foreground", mFront.toBundle());
        bundle.putBundle("background", mBackground.toBundle());
        bundle.putString("presentation", mPresentation.name());
        bundle.putString("alignment", mAlignment.name());
        bundle.putString("curve", mCurve.name());
        bundle.putString("edges", mEdges.name());
        bundle.putString("interior", mInterior.name());
        bundle.putString("underfill", mUnderfill.name());
        bundle.putString("seam", mSeam.name());
        bundle.putDouble("handoff", mHandoff);
        bundle.putString("fallback", mFallback.name());
        return bundle;
    }

    static AtlasPair fromBundle(final Bundle bundle) {
        if (bundle == null) {
            return new AtlasPair(
                    new PlaygroundOptions.Builder().build(),
                    new PlaygroundOptions.Builder().build(),
                    ParallaxOptions.Presentation.STRIP,
                    ParallaxOptions.Alignment.CENTER,
                    ParallaxOptions.Curve.LINEAR,
                    ParallaxOptions.Edges.CONTENT,
                    ParallaxOptions.Interior.PAN,
                    ParallaxOptions.Gravity.CENTER,
                    ParallaxOptions.Seam.WRAP,
                    0.5,
                    ParallaxOptions.Fallback.LOCAL);
        }
        return new AtlasPair(
                PlaygroundOptions.fromBundle(bundle.getBundle("foreground")),
                PlaygroundOptions.fromBundle(bundle.getBundle("background")),
                readEnum(
                        bundle,
                        "presentation",
                        ParallaxOptions.Presentation.class,
                        ParallaxOptions.Presentation.STRIP),
                readEnum(
                        bundle,
                        "alignment",
                        ParallaxOptions.Alignment.class,
                        ParallaxOptions.Alignment.CENTER),
                readEnum(
                        bundle, "curve", ParallaxOptions.Curve.class, ParallaxOptions.Curve.LINEAR),
                readEnum(
                        bundle,
                        "edges",
                        ParallaxOptions.Edges.class,
                        ParallaxOptions.Edges.CONTENT),
                readEnum(
                        bundle,
                        "interior",
                        ParallaxOptions.Interior.class,
                        ParallaxOptions.Interior.PAN),
                readEnum(
                        bundle,
                        "underfill",
                        ParallaxOptions.Gravity.class,
                        ParallaxOptions.Gravity.CENTER),
                readEnum(bundle, "seam", ParallaxOptions.Seam.class, ParallaxOptions.Seam.WRAP),
                bundle.getDouble("handoff", 0.5),
                readEnum(
                        bundle,
                        "fallback",
                        ParallaxOptions.Fallback.class,
                        ParallaxOptions.Fallback.LOCAL));
    }

    private static <T extends Enum<T>> T readEnum(
            final Bundle bundle, final String key, final Class<T> type, final T fallback) {
        final String name = bundle.getString(key);
        if (name == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, name);
        } catch (final IllegalArgumentException ignored) {
            return fallback;
        }
    }

    ParallaxView create(final Context context) {
        final ParallaxView stage = new ParallaxView(context);
        addPlane(stage, mBackground, false);
        addPlane(stage, mFront, true);
        stage.setOptions(
                new ParallaxOptions.Builder()
                        .presentation(mPresentation)
                        .alignment(mAlignment)
                        .curve(mCurve)
                        .edges(mEdges)
                        .interior(mInterior)
                        .underfill(mUnderfill)
                        .seam(mSeam)
                        .handoff(mHandoff)
                        .fallback(mFallback)
                        .build());
        return stage;
    }

    private static void addPlane(
            final ParallaxView stage, final PlaygroundOptions options, final boolean foreground) {
        final Context theme = PlaygroundTheme.contextFor(stage.getContext(), options);
        final ViewKind kind = options.getViewKind();
        final AbstractAdapterView<BaseAdapter, ?> plane =
                inflatePlane(theme, kind.getLayoutResourceId(), stage);
        plane.setId(foreground ? R.id.atlas_foreground : R.id.atlas_background);
        plane.setPadding(0, 0, 0, 0);
        if (kind == ViewKind.gridPatternView)
            options.getPattern().addTo((GridPatternView<?>) plane);
        plane.setAdapter(AtlasAdapter.forPlane(stage.getContext(), options, foreground));
        stage.addView(plane);
    }

    @SuppressWarnings(
            "unchecked") // Each ViewKind layout inflates an AbstractAdapterView for BaseAdapter.
    private static AbstractAdapterView<BaseAdapter, ?> inflatePlane(
            final Context theme, final int layoutResourceId, final ParallaxView stage) {
        return (AbstractAdapterView<BaseAdapter, ?>)
                LayoutInflater.from(theme).inflate(layoutResourceId, stage, false);
    }

    String description(final Context context) {
        final int direction =
                mFront.getOrientation() == OrientationOption.vertical
                        ? R.string.atlas_swipe_vertical
                        : R.string.atlas_swipe_horizontal;
        return context.getString(
                R.string.atlas_pair_summary,
                context.getString(mFront.getViewKind().getTitleResourceId()),
                context.getString(mBackground.getViewKind().getTitleResourceId()),
                context.getString(direction));
    }
}
