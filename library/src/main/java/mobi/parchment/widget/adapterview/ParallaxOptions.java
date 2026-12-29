// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.NonNull;
import androidx.annotation.RestrictTo;
import java.util.Objects;
import mobi.parchment.engine.ParallaxProjectionEngine;

/** Immutable placement policies shared by both adapter viewports of a ParallaxView. */
public final class ParallaxOptions {
    /** Linear, ordinal pairing in a strip, with content bounds and centered underfill. */
    public static final ParallaxOptions DEFAULT = new Builder().build();

    /** STRIP admits intersecting neighbors. ONE_SCENE admits only the active logical cell. */
    public enum Presentation {
        /** Renders intersecting neighbouring background scenes in a continuous strip. */
        STRIP,
        /** Isolates only the single active background scene. */
        ONE_SCENE
    }

    /**
     * SNAP follows the effective foreground snap line, using center for onScreen or free scroll.
     */
    public enum Alignment {
        /** Follows the foreground's effective snap alignment. */
        SNAP,
        /** Aligns corresponding scene start edges. */
        START,
        /** Aligns corresponding scene centers. */
        CENTER,
        /** Aligns corresponding scene end edges. */
        END
    }

    /**
     * CONTENT clamps finite strips. GUTTERS permits exact alignment outside the content.
     * ENDS_TOGETHER registers reachable foreground endpoints with finite background ends.
     */
    public enum Edges {
        /** Clamps the finite background strip within its content bounds. */
        CONTENT,
        /** Allows background gutters beyond finite strip bounds to maintain alignment. */
        GUTTERS,
        /** Registers reachable foreground endpoints with finite background endpoints. */
        ENDS_TOGETHER
    }

    /** Placement of the entire strip when its content fits inside the background viewport. */
    public enum Gravity {
        /** Aligns an underfilled strip to the leading viewport edge. */
        START,
        /** Centers an underfilled strip inside the viewport. */
        CENTER,
        /** Aligns an underfilled strip to the trailing viewport edge. */
        END
    }

    /**
     * LOCAL requires exact metadata for distant spans. MEASURE explicitly allows walking and
     * measuring every intervening cell when metadata is unavailable.
     */
    public enum Fallback {
        /** Uses only locally available geometry and exact extent metadata. */
        LOCAL,
        /** Permits walking and measuring intervening cells when exact metadata is unavailable. */
        MEASURE
    }

    /**
     * WRAP repeats the background with each foreground cycle. CUT changes finite backgrounds at the
     * handoff. HOLD keeps the outgoing finite background until the next entry landmark.
     */
    public enum Seam {
        /** Wraps the background continuously across a circular foreground seam. */
        WRAP,
        /** Cuts directly between finite backgrounds at the configured handoff fraction. */
        CUT,
        /** Holds the outgoing finite background until the next scene landmark arrives. */
        HOLD
    }

    /** PAN registers flush edges inside oversized scenes. LANDMARK registers one aligned pose. */
    public enum Interior {
        /** Pans across oversized background scenes so flush edges align at entry and exit. */
        PAN,
        /** Registers a single aligned landmark pose per scene. */
        LANDMARK
    }

    /** Monotone interpolation between consecutive registered poses. */
    public enum Curve {
        /** Linearly interpolates between consecutive scene landmarks. */
        LINEAR,
        /** Applies cubic smoothstep easing between consecutive scene landmarks. */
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

    /** Adapts the shared options to the engine configuration used by library hosts. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class Projection {
        private Projection() {}

        /**
         * Copies every placement policy and the immutable scene mapping into a reusable projection
         * configuration shared by the Views and Compose implementations.
         *
         * @param options immutable placement options supplied by the host
         * @param target caller-owned engine configuration to overwrite
         * @return the supplied configuration
         */
        @NonNull
        public static ParallaxProjectionEngine.Config configure(
                @NonNull final ParallaxOptions options,
                @NonNull final ParallaxProjectionEngine.Config target) {
            return target.set(
                    toEnginePresentation(options.mPresentation),
                    toEngineAlignment(options.mAlignment),
                    toEngineEdges(options.mEdges),
                    toEngineUnderfill(options.mUnderfill),
                    toEngineFallback(options.mFallback),
                    toEngineSeam(options.mSeam),
                    toEngineInterior(options.mInterior),
                    toEngineCurve(options.mCurve),
                    options.mHandoff,
                    options.mSceneMap == null ? null : options.mSceneMap.mMapping,
                    options.mSceneMap);
        }

        private static int toEnginePresentation(final Presentation value) {
            return value == Presentation.ONE_SCENE
                    ? ParallaxProjectionEngine.PRESENTATION_ONE_SCENE
                    : ParallaxProjectionEngine.PRESENTATION_STRIP;
        }

        private static int toEngineAlignment(final Alignment value) {
            switch (value) {
                case START:
                    return ParallaxProjectionEngine.ALIGNMENT_START;
                case CENTER:
                    return ParallaxProjectionEngine.ALIGNMENT_CENTER;
                case END:
                    return ParallaxProjectionEngine.ALIGNMENT_END;
                default:
                    return ParallaxProjectionEngine.ALIGNMENT_SNAP;
            }
        }

        private static int toEngineEdges(final Edges value) {
            switch (value) {
                case GUTTERS:
                    return ParallaxProjectionEngine.EDGES_GUTTERS;
                case ENDS_TOGETHER:
                    return ParallaxProjectionEngine.EDGES_ENDS_TOGETHER;
                default:
                    return ParallaxProjectionEngine.EDGES_CONTENT;
            }
        }

        private static int toEngineUnderfill(final Gravity value) {
            switch (value) {
                case START:
                    return ParallaxProjectionEngine.GRAVITY_START;
                case END:
                    return ParallaxProjectionEngine.GRAVITY_END;
                default:
                    return ParallaxProjectionEngine.GRAVITY_CENTER;
            }
        }

        private static int toEngineFallback(final Fallback value) {
            return value == Fallback.MEASURE
                    ? ParallaxProjectionEngine.FALLBACK_MEASURE
                    : ParallaxProjectionEngine.FALLBACK_LOCAL;
        }

        private static int toEngineSeam(final Seam value) {
            switch (value) {
                case CUT:
                    return ParallaxProjectionEngine.SEAM_CUT;
                case HOLD:
                    return ParallaxProjectionEngine.SEAM_HOLD;
                default:
                    return ParallaxProjectionEngine.SEAM_WRAP;
            }
        }

        private static int toEngineInterior(final Interior value) {
            return value == Interior.LANDMARK
                    ? ParallaxProjectionEngine.INTERIOR_LANDMARK
                    : ParallaxProjectionEngine.INTERIOR_PAN;
        }

        private static int toEngineCurve(final Curve value) {
            return value == Curve.SMOOTHSTEP
                    ? ParallaxProjectionEngine.CURVE_SMOOTHSTEP
                    : ParallaxProjectionEngine.CURVE_LINEAR;
        }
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

        /** Creates a builder initialized to {@link ParallaxOptions#DEFAULT} settings. */
        public Builder() {}

        /**
         * Selects strip or isolated painting.
         *
         * @param value background presentation mode
         * @return this builder
         */
        public Builder presentation(final Presentation value) {
            mPresentation = Objects.requireNonNull(value);
            return this;
        }

        /**
         * Selects the corresponding reading lines in each padded viewport.
         *
         * @param value scene alignment mode
         * @return this builder
         */
        public Builder alignment(final Alignment value) {
            mAlignment = Objects.requireNonNull(value);
            return this;
        }

        /**
         * Selects finite-strip endpoint behavior.
         *
         * @param value finite-strip edge policy
         * @return this builder
         */
        public Builder edges(final Edges value) {
            mEdges = Objects.requireNonNull(value);
            return this;
        }

        /**
         * Places a short strip as a unit, including its internal gaps.
         *
         * @param value placement gravity when content is shorter than the viewport
         * @return this builder
         */
        public Builder underfill(final Gravity value) {
            mUnderfill = Objects.requireNonNull(value);
            return this;
        }

        /**
         * Sets the cost policy for unknown geometry between distant mapped cells.
         *
         * @param value geometry fallback policy
         * @return this builder
         */
        public Builder fallback(final Fallback value) {
            mFallback = Objects.requireNonNull(value);
            return this;
        }

        /**
         * Selects the background transition across the circular foreground's last-to-first gap.
         *
         * @param value seam transition policy
         * @return this builder
         */
        public Builder seam(final Seam value) {
            mSeam = Objects.requireNonNull(value);
            return this;
        }

        /**
         * Selects proportional interior travel or a single registered pose.
         *
         * @param value oversized-scene interior policy
         * @return this builder
         */
        public Builder interior(final Interior value) {
            mInterior = Objects.requireNonNull(value);
            return this;
        }

        /**
         * Chooses interpolation between landmarks. Both curves preserve exact arrivals.
         *
         * @param value interpolation curve
         * @return this builder
         */
        public Builder curve(final Curve value) {
            mCurve = Objects.requireNonNull(value);
            return this;
        }

        /**
         * Fraction of a handoff at which the later scene appears, inclusive. Defaults to 0.5.
         *
         * @param fraction finite handoff fraction in {@code [0, 1]}
         * @return this builder
         */
        public Builder handoff(final double fraction) {
            if (!(fraction >= 0 && fraction <= 1)) {
                throw new IllegalArgumentException("handoff must be a finite fraction in [0, 1]");
            }
            mHandoff = fraction == 0.0 ? 0.0 : fraction;
            return this;
        }

        /**
         * Sets an explicit map. A null map restores ordinal pairing of equal-count sequences.
         *
         * @param value explicit scene correspondence map, or {@code null} for ordinal pairing
         * @return this builder
         */
        public Builder sceneMap(final ParallaxSceneMap value) {
            mSceneMap = value;
            return this;
        }

        /**
         * Takes an immutable snapshot of the options.
         *
         * @return immutable {@link ParallaxOptions} instance
         */
        public ParallaxOptions build() {
            return new ParallaxOptions(this);
        }
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ParallaxOptions)) {
            return false;
        }
        final ParallaxOptions that = (ParallaxOptions) other;
        return mPresentation == that.mPresentation
                && mAlignment == that.mAlignment
                && mEdges == that.mEdges
                && mUnderfill == that.mUnderfill
                && mFallback == that.mFallback
                && mSeam == that.mSeam
                && mInterior == that.mInterior
                && mCurve == that.mCurve
                && Double.compare(mHandoff, that.mHandoff) == 0
                && Objects.equals(mSceneMap, that.mSceneMap);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mPresentation,
                mAlignment,
                mEdges,
                mUnderfill,
                mFallback,
                mSeam,
                mInterior,
                mCurve,
                mHandoff,
                mSceneMap);
    }
}
