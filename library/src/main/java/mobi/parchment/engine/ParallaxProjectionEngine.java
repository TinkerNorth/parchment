// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RestrictTo;
import java.util.Objects;

/**
 * Pure-JVM parallax camera/layer projection engine resolving committed background poses in
 * coordinates local to the active foreground cell with zero steady-state heap allocations.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class ParallaxProjectionEngine {

    /** Sentinel distance or offset indicating unavailable plane geometry. */
    public static final long UNKNOWN = Long.MIN_VALUE;

    /** Presentation mode admitting intersecting neighboring scenes in a continuous strip. */
    public static final int PRESENTATION_STRIP = 0;

    /** Presentation mode isolating only the single active background scene. */
    public static final int PRESENTATION_ONE_SCENE = 1;

    /** Alignment following the foreground plane's effective snap alignment. */
    public static final int ALIGNMENT_SNAP = 0;

    /** Alignment matching leading edges. */
    public static final int ALIGNMENT_START = 1;

    /** Alignment matching centers. */
    public static final int ALIGNMENT_CENTER = 2;

    /** Alignment matching trailing edges. */
    public static final int ALIGNMENT_END = 3;

    /** Effective snap rule aligning leading edges. */
    public static final int SNAP_START = 0;

    /** Effective snap rule aligning centers. */
    public static final int SNAP_CENTER = 1;

    /** Effective snap rule aligning trailing edges. */
    public static final int SNAP_END = 2;

    /** Effective snap rule representing on-screen / free-scroll alignment. */
    public static final int SNAP_ON_SCREEN = 3;

    /** Finite-strip edge policy clamping background movement inside content bounds. */
    public static final int EDGES_CONTENT = 0;

    /** Finite-strip edge policy permitting gutters beyond content bounds. */
    public static final int EDGES_GUTTERS = 1;

    /** Finite-strip edge policy pairing foreground endpoints with finite background ends. */
    public static final int EDGES_ENDS_TOGETHER = 2;

    /** Underfill placement gravity pinning a short strip to the leading edge. */
    public static final int GRAVITY_START = 0;

    /** Underfill placement gravity centering a short strip in the viewport. */
    public static final int GRAVITY_CENTER = 1;

    /** Underfill placement gravity pinning a short strip to the trailing edge. */
    public static final int GRAVITY_END = 2;

    /** Geometry fallback policy using only locally available / indexed metadata. */
    public static final int FALLBACK_LOCAL = 0;

    /** Geometry fallback policy allowing traversal/measurement of intervening cells. */
    public static final int FALLBACK_MEASURE = 1;

    /** Circular seam policy wrapping the background continuously with the foreground. */
    public static final int SEAM_WRAP = 0;

    /** Circular seam policy cutting directly between scenes at the handoff fraction. */
    public static final int SEAM_CUT = 1;

    /** Circular seam policy holding the outgoing background across the seam. */
    public static final int SEAM_HOLD = 2;

    /** Interior policy panning proportionally across oversized scenes. */
    public static final int INTERIOR_PAN = 0;

    /** Interior policy registering one aligned landmark pose per scene. */
    public static final int INTERIOR_LANDMARK = 1;

    /** Linear interpolation between consecutive scene landmarks. */
    public static final int CURVE_LINEAR = 0;

    /** Cubic smoothstep interpolation between consecutive scene landmarks. */
    public static final int CURVE_SMOOTHSTEP = 1;

    /** Pure-JVM abstraction of one foreground or background strip plane. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface Plane {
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
         * Returns the start-to-start distance between two ordered cells, or {@link #UNKNOWN}.
         *
         * @param first earlier cell index
         * @param last later cell index
         * @param traverse {@code true} when fallback traversal/measurement is permitted
         * @return pixel distance, or {@link #UNKNOWN}
         */
        long distance(int first, int last, boolean traverse);

        /**
         * Returns whether this plane defines a custom fractional reading-line alignment.
         *
         * @return {@code true} if {@link #customAlignedStart(int, long)} should be used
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

    /** Pure-JVM correspondence resolver between foreground and background planes. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface SceneMapping {
        /**
         * Returns whether this mapping pairs cells by stable keys rather than ordinal positions.
         *
         * @return {@code true} for key-based mapping
         */
        boolean usesKeys();

        /**
         * Resolves the target background ordinal for each foreground cell, or {@code null} if a
         * concurrent generation mismatch occurred.
         *
         * @param foreground foreground plane
         * @param background background plane
         * @param foregroundGeneration expected foreground generation token
         * @param backgroundGeneration expected background generation token
         * @return array of background scene ordinals ({@code -1} when unpaired), or {@code null}
         */
        @Nullable
        int[] resolve(
                @NonNull Plane foreground,
                @NonNull Plane background,
                long foregroundGeneration,
                long backgroundGeneration);
    }

    /**
     * Reusable configuration holder for {@link ParallaxProjectionEngine#resolve} avoiding per-frame
     * allocation when callers hold a single instance.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class Config {
        int mPresentation = PRESENTATION_STRIP;
        int mAlignment = ALIGNMENT_SNAP;
        int mEdges = EDGES_CONTENT;
        int mUnderfill = GRAVITY_CENTER;
        int mFallback = FALLBACK_LOCAL;
        int mSeam = SEAM_WRAP;
        int mInterior = INTERIOR_PAN;
        int mCurve = CURVE_LINEAR;
        double mHandoff = 0.5;
        @Nullable SceneMapping mSceneMapping;
        @Nullable Object mSceneMapToken;

        /** Creates a configuration initialized to default continuous strip parallax settings. */
        public Config() {}

        /**
         * Updates all policy fields in place with zero heap allocation.
         *
         * @param presentation {@link #PRESENTATION_STRIP} or {@link #PRESENTATION_ONE_SCENE}
         * @param alignment {@code ALIGNMENT_*} constant
         * @param edges {@code EDGES_*} constant
         * @param underfill {@code GRAVITY_*} constant
         * @param fallback {@code FALLBACK_*} constant
         * @param seam {@code SEAM_*} constant
         * @param interior {@code INTERIOR_*} constant
         * @param curve {@code CURVE_*} constant
         * @param handoff handoff fraction in {@code [0, 1]}
         * @param sceneMapping optional scene mapping resolver, or {@code null} for 1:1 pairing
         * @param sceneMapToken optional identity token used to cache resolved target arrays
         * @return this configuration instance
         */
        @NonNull
        public Config set(
                final int presentation,
                final int alignment,
                final int edges,
                final int underfill,
                final int fallback,
                final int seam,
                final int interior,
                final int curve,
                final double handoff,
                @Nullable final SceneMapping sceneMapping,
                @Nullable final Object sceneMapToken) {
            mPresentation = presentation;
            mAlignment = alignment;
            mEdges = edges;
            mUnderfill = underfill;
            mFallback = fallback;
            mSeam = seam;
            mInterior = interior;
            mCurve = curve;
            mHandoff = handoff;
            mSceneMapping = sceneMapping;
            mSceneMapToken = sceneMapToken != null ? sceneMapToken : sceneMapping;
            return this;
        }
    }

    /**
     * Pure-JVM fixed-scene strip plane backed by primitive arrays for Compose or host-JVM callers.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class StripPlane implements Plane {
        private final int mViewportPx;
        private final int mGapPx;
        private final long[] mIds;
        private final int[] mExtents;
        private final long[] mStarts;
        private final long mTotalExtent;
        private final long mMaximumScroll;

        /**
         * Builds an immutable strip plane from parallel scene IDs and positive pixel extents.
         *
         * @param viewportPx viewport extent in pixels
         * @param gapPx inter-scene spacing in pixels
         * @param ids stable scene keys
         * @param extents positive scene extents in pixels matching {@code ids}
         */
        public StripPlane(
                final int viewportPx,
                final int gapPx,
                @NonNull final long[] ids,
                @NonNull final int[] extents) {
            Objects.requireNonNull(ids, "ids");
            Objects.requireNonNull(extents, "extents");
            if (ids.length != extents.length) {
                throw new IllegalArgumentException("Scene ids and extents must have equal length.");
            }
            mViewportPx = viewportPx;
            mGapPx = gapPx;
            mIds = ids.clone();
            mExtents = extents.clone();
            mStarts = new long[mIds.length];
            long cursor = 0L;
            for (int i = 0; i < mIds.length; i++) {
                if (mExtents[i] <= 0) {
                    throw new IllegalArgumentException("Parallax scene height must be positive.");
                }
                mStarts[i] = i == 0 ? 0L : cursor + gapPx;
                cursor = mStarts[i] + mExtents[i];
            }
            mTotalExtent = cursor;
            mMaximumScroll = Math.max(0L, mTotalExtent - viewportPx);
        }

        /**
         * Returns the cumulative extent of all scenes including internal gaps.
         *
         * @return total extent in pixels
         */
        public long totalExtent() {
            return mTotalExtent;
        }

        /**
         * Returns the maximum scroll offset for this strip.
         *
         * @return nonnegative maximum scroll offset in pixels
         */
        public long maximumScroll() {
            return mMaximumScroll;
        }

        /**
         * Returns the start pixel coordinate of scene {@code index}.
         *
         * @param index zero-based scene index
         * @return scene start coordinate in pixels
         */
        public long startOf(final int index) {
            return mStarts[index];
        }

        /**
         * Finds the last scene whose start coordinate is at or before {@code offset}.
         *
         * @param offset scroll offset in pixels
         * @return scene index in {@code [0, count())}, or {@code -1} when empty
         */
        public int findSceneAt(final long offset) {
            if (mStarts.length == 0) {
                return -1;
            }
            int low = 0;
            int high = mStarts.length - 1;
            while (low < high) {
                final int mid = (low + high + 1) >>> 1;
                if (mStarts[mid] <= offset) {
                    low = mid;
                } else {
                    high = mid - 1;
                }
            }
            return low;
        }

        @Override
        public int count() {
            return mIds.length;
        }

        @Override
        public int viewport() {
            return mViewportPx;
        }

        @Override
        public int spacing() {
            return mGapPx;
        }

        @Override
        public boolean circular() {
            return false;
        }

        @Override
        public long generation() {
            return 0L;
        }

        @Override
        public long key(final int cell) {
            return mIds[cell];
        }

        @Override
        public long extent(final int cell) {
            return mExtents[cell];
        }

        @Override
        public long distance(final int first, final int last, final boolean traverse) {
            return mStarts[last] - mStarts[first];
        }
    }

    /**
     * Creates a pure-JVM positional scene mapping from background scene ordinals.
     *
     * @param targets background ordinal per foreground scene, or {@code -1} when unpaired
     * @return immutable {@link SceneMapping}
     */
    @NonNull
    public static SceneMapping mapByPosition(@NonNull final int[] targets) {
        return ParallaxMappingKernel.byPosition(Objects.requireNonNull(targets, "targets"));
    }

    /**
     * Creates a pure-JVM key-based scene mapping from parallel foreground and background key
     * arrays.
     *
     * @param foregroundKeys unique foreground scene keys
     * @param pairedBackgroundKeys matching background scene keys
     * @return immutable {@link SceneMapping}
     */
    @NonNull
    public static SceneMapping mapByKeys(
            @NonNull final long[] foregroundKeys, @NonNull final long[] pairedBackgroundKeys) {
        return ParallaxMappingKernel.byKeys(
                Objects.requireNonNull(foregroundKeys, "foregroundKeys"),
                Objects.requireNonNull(pairedBackgroundKeys, "pairedBackgroundKeys"));
    }

    private final ParallaxResolverKernel mKernel = new ParallaxResolverKernel();

    /** Creates a reusable parallax projection engine instance. */
    public ParallaxProjectionEngine() {}

    /** Clears all cached plane references, resolved pose state, and cached scene maps. */
    public void clear() {
        mKernel.clear();
    }

    /**
     * Returns the resolved target background scene ordinal.
     *
     * @return scene ordinal, or {@code -1} when unresolved
     */
    public int scene() {
        return mKernel.mScene;
    }

    /**
     * Returns the resolved integer leading pixel start offset of {@link #scene()}.
     *
     * @return leading start pixel offset
     */
    public long start() {
        return mKernel.mStart;
    }

    /**
     * Returns the subpixel residual in {@code [-0.5, 0.5]} complementing {@link #start()}.
     *
     * @return subpixel residual in pixels
     */
    public double subpixel() {
        return mKernel.mSubpixel;
    }

    /**
     * Returns whether the last resolution operated in isolated single-scene mode.
     *
     * @return {@code true} when isolated
     */
    public boolean isIsolated() {
        return mKernel.mIsolated;
    }

    /**
     * Returns whether circular background wrapping is active for the last resolution.
     *
     * @return {@code true} when wrapping
     */
    public boolean isWrap() {
        return mKernel.mWrap;
    }

    /**
     * Returns the computed background viewport reading line in pixels.
     *
     * @return reading line pixel coordinate
     */
    public int readingLine() {
        return mKernel.mReadingLine;
    }

    /**
     * Returns the first foreground cell ordinal in the active resolved chapter, or {@code -1}.
     *
     * @return first foreground chapter cell, or {@code -1}
     */
    public int foregroundFirstCell() {
        return mKernel.mForegroundFirstCell;
    }

    /**
     * Returns the last foreground cell ordinal in the active resolved chapter, or {@code -1}.
     *
     * @return last foreground chapter cell, or {@code -1}
     */
    public int foregroundLastCell() {
        return mKernel.mForegroundLastCell;
    }

    /**
     * Returns the upcoming isolated handoff target scene in {@code adapterDirection}, or {@code
     * -1}.
     *
     * @param adapterDirection positive for forward handoff, non-positive for backward handoff
     * @return target background scene ordinal, or {@code -1}
     */
    public int handoffScene(final int adapterDirection) {
        return adapterDirection > 0 ? mKernel.mForwardHandoffScene : mKernel.mBackwardHandoffScene;
    }

    /**
     * Returns the pixel distance remaining until the isolated handoff in {@code adapterDirection}.
     *
     * @param adapterDirection positive for forward handoff, non-positive for backward handoff
     * @return remaining handoff distance in pixels, or {@link Double#POSITIVE_INFINITY}
     */
    public double handoffDistancePx(final int adapterDirection) {
        return adapterDirection > 0
                ? mKernel.mForwardHandoffDistancePx
                : mKernel.mBackwardHandoffDistancePx;
    }

    /**
     * Read-only lookup mapping a foreground cell ordinal to its target background scene ordinal
     * using cached targets (or 1:1 pairing when unmapped).
     *
     * @param foregroundCell foreground cell ordinal
     * @param backgroundCount total background scene count
     * @return mapped background scene ordinal, or {@code -1} when out of bounds or unpaired
     */
    public int peekTargetScene(final int foregroundCell, final int backgroundCount) {
        return mKernel.peekTargetScene(foregroundCell, backgroundCount);
    }

    /**
     * Convenience strip-offset resolution for Compose / pure-JVM {@link StripPlane} pairs.
     *
     * @param foreground foreground scene strip
     * @param scrollOffset current foreground scroll offset in pixels
     * @param background background scene strip
     * @param config parallax projection configuration
     * @param reducedMotion {@code true} when reduced motion is active
     * @return {@code true} if a valid pose was resolved into this engine's output fields
     */
    public boolean resolveStripOffset(
            @NonNull final StripPlane foreground,
            final long scrollOffset,
            @NonNull final StripPlane background,
            @NonNull final Config config,
            final boolean reducedMotion) {
        if (foreground.count() == 0) {
            return false;
        }
        final long clamped = Math.max(0L, Math.min(foreground.maximumScroll(), scrollOffset));
        final int cell = foreground.findSceneAt(clamped);
        return resolve(
                foreground,
                foreground,
                cell,
                foreground.startOf(cell) - clamped,
                0.0,
                SNAP_CENTER,
                background,
                background,
                config,
                reducedMotion);
    }

    /**
     * Resolves a background pose for the supplied foreground cell and subpixel residual with zero
     * steady-state heap allocation.
     *
     * @param foreground foreground plane
     * @param foregroundToken identity token representing the underlying foreground plane for cache
     *     reuse
     * @param foregroundCell active logical foreground cell index
     * @param foregroundStart integer start offset of {@code foregroundCell} relative to viewport
     * @param foregroundSubpixel subpixel residual in pixels
     * @param effectiveAlignment effective {@code SNAP_*} alignment constant
     * @param background background plane
     * @param backgroundToken identity token representing the underlying background plane for cache
     *     reuse
     * @param config reusable projection configuration
     * @param reducedMotion {@code true} when reduced motion forces isolated scene transitions
     * @return {@code true} if a valid background pose was resolved
     */
    public boolean resolve(
            @NonNull final Plane foreground,
            @NonNull final Object foregroundToken,
            final int foregroundCell,
            final long foregroundStart,
            final double foregroundSubpixel,
            final int effectiveAlignment,
            @NonNull final Plane background,
            @NonNull final Object backgroundToken,
            @NonNull final Config config,
            final boolean reducedMotion) {
        return mKernel.resolve(
                foreground,
                foregroundToken,
                foregroundCell,
                foregroundStart,
                foregroundSubpixel,
                effectiveAlignment,
                background,
                backgroundToken,
                config,
                reducedMotion);
    }
}
