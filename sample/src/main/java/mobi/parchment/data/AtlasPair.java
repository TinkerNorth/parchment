// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.data;

import android.os.Bundle;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.widget.adapterview.ParallaxOptions;

public final class AtlasPair {
    public final PlaygroundOptions mFront;
    public final PlaygroundOptions mBackground;
    public final ParallaxOptions.Presentation mPresentation;
    public final ParallaxOptions.Alignment mAlignment;
    public final ParallaxOptions.Curve mCurve;
    public final ParallaxOptions.Edges mEdges;
    public final ParallaxOptions.Interior mInterior;

    public final ParallaxOptions.Gravity mUnderfill;
    public final ParallaxOptions.Seam mSeam;
    public final double mHandoff;
    public final ParallaxOptions.Fallback mFallback;

    public AtlasPair(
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

    public Bundle toBundle() {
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

    public static AtlasPair fromBundle(final Bundle bundle) {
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
}
