// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.Objects;

/** Immutable placement policies shared by both adapter viewports of a ParallaxView. */
public final class ParallaxOptions {
    /** Linear, ordinal pairing in a strip, with content bounds and centered underfill. */
    public static final ParallaxOptions DEFAULT = new Builder().build();

    /** STRIP admits intersecting neighbors. ONE_SCENE admits only the active logical cell. */
    public enum Presentation {
        STRIP,
        ONE_SCENE
    }

    /**
     * SNAP follows the effective foreground snap line, using center for onScreen or free scroll.
     */
    public enum Alignment {
        SNAP,
        START,
        CENTER,
        END
    }

    /**
     * CONTENT clamps finite strips. GUTTERS permits exact alignment outside the content.
     * ENDS_TOGETHER registers reachable foreground endpoints with finite background ends.
     */
    public enum Edges {
        CONTENT,
        GUTTERS,
        ENDS_TOGETHER
    }

    /** Placement of the entire strip when its content fits inside the background viewport. */
    public enum Gravity {
        START,
        CENTER,
        END
    }

    /**
     * LOCAL requires exact metadata for distant spans. MEASURE explicitly allows walking and
     * measuring every intervening cell when metadata is unavailable.
     */
    public enum Fallback {
        LOCAL,
        MEASURE
    }

    /**
     * WRAP repeats the background with each foreground cycle. CUT changes finite backgrounds at the
     * handoff. HOLD keeps the outgoing finite background until the next entry landmark.
     */
    public enum Seam {
        WRAP,
        CUT,
        HOLD
    }

    /** PAN registers flush edges inside oversized scenes. LANDMARK registers one aligned pose. */
    public enum Interior {
        PAN,
        LANDMARK
    }

    /** Monotone interpolation between consecutive registered poses. */
    public enum Curve {
        LINEAR,
        SMOOTHSTEP
    }

    final Presentation mPresentation;
    final Alignment mAlignment;
    final Edges mEdges;
    final Gravity mUnderfill;
    final Fallback mFallback;
    final Seam mSeam;
    final Interior mInterior;
    final Curve mCurve;
    final double mHandoff;
    final ParallaxSceneMap mSceneMap;

    private ParallaxOptions(final Builder builder) {
        mPresentation = builder.mPresentation;
        mAlignment = builder.mAlignment;
        mEdges = builder.mEdges;
        mUnderfill = builder.mUnderfill;
        mFallback = builder.mFallback;
        mSeam = builder.mSeam;
        mInterior = builder.mInterior;
        mCurve = builder.mCurve;
        mHandoff = builder.mHandoff;
        mSceneMap = builder.mSceneMap;
    }

    /** Constructs independent, immutable configurations. */
    public static final class Builder {
        private Presentation mPresentation = Presentation.STRIP;
        private Alignment mAlignment = Alignment.SNAP;
        private Edges mEdges = Edges.CONTENT;
        private Gravity mUnderfill = Gravity.CENTER;
        private Fallback mFallback = Fallback.LOCAL;
        private Seam mSeam = Seam.WRAP;
        private Interior mInterior = Interior.PAN;
        private Curve mCurve = Curve.LINEAR;
        private double mHandoff = 0.5;
        private ParallaxSceneMap mSceneMap;

        /** Selects strip or isolated painting. */
        public Builder presentation(final Presentation value) {
            mPresentation = Objects.requireNonNull(value);
            return this;
        }

        /** Selects the corresponding reading lines in each padded viewport. */
        public Builder alignment(final Alignment value) {
            mAlignment = Objects.requireNonNull(value);
            return this;
        }

        /** Selects finite-strip endpoint behavior. */
        public Builder edges(final Edges value) {
            mEdges = Objects.requireNonNull(value);
            return this;
        }

        /** Places a short strip as a unit, including its internal gaps. */
        public Builder underfill(final Gravity value) {
            mUnderfill = Objects.requireNonNull(value);
            return this;
        }

        /** Sets the cost policy for unknown geometry between distant mapped cells. */
        public Builder fallback(final Fallback value) {
            mFallback = Objects.requireNonNull(value);
            return this;
        }

        /** Selects the background transition across the circular foreground's last-to-first gap. */
        public Builder seam(final Seam value) {
            mSeam = Objects.requireNonNull(value);
            return this;
        }

        /** Selects proportional interior travel or a single registered pose. */
        public Builder interior(final Interior value) {
            mInterior = Objects.requireNonNull(value);
            return this;
        }

        /** Chooses interpolation between landmarks. Both curves preserve exact arrivals. */
        public Builder curve(final Curve value) {
            mCurve = Objects.requireNonNull(value);
            return this;
        }

        /** Fraction of a handoff at which the later scene appears, inclusive. Defaults to 0.5. */
        public Builder handoff(final double fraction) {
            if (!(fraction >= 0 && fraction <= 1)) {
                throw new IllegalArgumentException("handoff must be a finite fraction in [0, 1]");
            }
            mHandoff = fraction;
            return this;
        }

        /** Sets an explicit map. A null map restores ordinal pairing of equal-count sequences. */
        public Builder sceneMap(final ParallaxSceneMap value) {
            mSceneMap = value;
            return this;
        }

        /** Takes an immutable snapshot of the options. */
        public ParallaxOptions build() {
            return new ParallaxOptions(this);
        }
    }
}
