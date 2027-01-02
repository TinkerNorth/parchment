// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.Nullable;

/** Package-private policy constants, plane/config contracts, and strip state for parallax math. */
final class ParallaxContracts {
    static final long UNKNOWN = Long.MIN_VALUE;

    static final int PRESENTATION_STRIP = 0;
    static final int PRESENTATION_ONE_SCENE = 1;

    static final int ALIGNMENT_SNAP = 0;
    static final int ALIGNMENT_START = 1;
    static final int ALIGNMENT_CENTER = 2;
    static final int ALIGNMENT_END = 3;

    static final int SNAP_START = 0;
    static final int SNAP_CENTER = 1;
    static final int SNAP_END = 2;
    static final int SNAP_ON_SCREEN = 3;

    static final int EDGES_CONTENT = 0;
    static final int EDGES_GUTTERS = 1;
    static final int EDGES_ENDS_TOGETHER = 2;

    static final int GRAVITY_START = 0;
    static final int GRAVITY_CENTER = 1;
    static final int GRAVITY_END = 2;

    static final int FALLBACK_LOCAL = 0;
    static final int FALLBACK_MEASURE = 1;

    static final int SEAM_WRAP = 0;
    static final int SEAM_CUT = 1;
    static final int SEAM_HOLD = 2;

    static final int INTERIOR_PAN = 0;
    static final int INTERIOR_LANDMARK = 1;

    static final int CURVE_LINEAR = 0;
    static final int CURVE_SMOOTHSTEP = 1;

    private ParallaxContracts() {}

    /** Package-private strip plane contract extended by the public parallax plane interface. */
    interface PlaneSpec {
        /**
         * Returns the number of logical cells in this plane.
         *
         * @return nonnegative cell count
         */
        int count();

        /**
         * Returns the viewport extent along the scroll axis in pixels.
         *
         * @return viewport extent in pixels
         */
        int viewport();

        /**
         * Returns the spacing between consecutive cells in pixels.
         *
         * @return cell spacing in pixels
         */
        int spacing();

        /**
         * Returns whether this plane wraps circularly.
         *
         * @return {@code true} if circular
         */
        boolean circular();

        /**
         * Returns a monotonic generation token invalidated when cell keys or counts change.
         *
         * @return generation token
         */
        long generation();

        /**
         * Returns the stable key of logical {@code cell}.
         *
         * @param cell zero-based logical cell index
         * @return stable scene key
         */
        long key(int cell);

        /**
         * Returns the pixel extent of logical {@code cell}, or a negative value if unknown.
         *
         * @param cell zero-based logical cell index
         * @return cell extent in pixels, or negative when unknown
         */
        long extent(int cell);

        /**
         * Returns the start-to-start distance between two ordered cells, or {@code UNKNOWN}.
         *
         * @param first earlier cell index
         * @param last later cell index
         * @param traverse {@code true} when fallback traversal/measurement is permitted
         * @return pixel distance, or {@code UNKNOWN}
         */
        long distance(int first, int last, boolean traverse);

        /**
         * Returns whether this plane defines a custom fractional reading-line alignment.
         *
         * @return {@code true} if {@code customAlignedStart(int, long)} should be used
         */
        default boolean hasCustomAlignment() {
            return false;
        }

        /**
         * Computes the leading offset for a cell of {@code extent} inside {@code viewport} under
         * the custom reading-line alignment.
         *
         * @param viewport viewport extent in pixels
         * @param extent cell extent in pixels
         * @return aligned leading offset in pixels
         */
        default long customAlignedStart(final int viewport, final long extent) {
            return 0L;
        }

        /**
         * Returns the effective snap rule used for content endpoints when unbounded.
         *
         * @param fallback default snap rule constant ({@code SNAP_*})
         * @return resolved snap rule constant
         */
        default int boundAlignment(final int fallback) {
            return fallback;
        }

        /**
         * Returns whether finite endpoints clamp to content edges rather than reading lines.
         *
         * @return {@code true} when bounded to content edges
         */
        default boolean boundsToContent() {
            return true;
        }
    }

    /** Package-private mutable configuration base extended by the public parallax config holder. */
    static class ConfigData {
        int mPresentation = PRESENTATION_STRIP;
        int mAlignment = ALIGNMENT_SNAP;
        int mEdges = EDGES_CONTENT;
        int mUnderfill = GRAVITY_CENTER;
        int mFallback = FALLBACK_LOCAL;
        int mSeam = SEAM_WRAP;
        int mInterior = INTERIOR_PAN;
        int mCurve = CURVE_LINEAR;
        double mHandoff = 0.5;
        boolean mHasSceneMapping;
        boolean mSceneMappingUsesKeys;
        @Nullable Object mSceneMapToken;

        @Nullable
        int[] resolveSceneMapping(
                final PlaneSpec foreground,
                final PlaneSpec background,
                final long foregroundGeneration,
                final long backgroundGeneration) {
            return null;
        }
    }

    /** Reusable strip-bound output state owned by the resolver kernel with zero allocation. */
    static final class StripState {
        int mScene;
        long mStart;
        double mSubpixel;
        boolean mWrap;
    }
}
