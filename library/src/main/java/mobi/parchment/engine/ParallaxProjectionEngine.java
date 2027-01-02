// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RestrictTo;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure-JVM parallax camera/layer projection engine resolving committed background poses in
 * coordinates local to the active foreground cell with zero steady-state heap allocations.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class ParallaxProjectionEngine {

    /** Sentinel distance or offset indicating unavailable plane geometry. */
    public static final long UNKNOWN = ParallaxContracts.UNKNOWN;

    /** Presentation mode admitting intersecting neighboring scenes in a continuous strip. */
    public static final int PRESENTATION_STRIP = ParallaxContracts.PRESENTATION_STRIP;

    /** Presentation mode isolating only the single active background scene. */
    public static final int PRESENTATION_ONE_SCENE = ParallaxContracts.PRESENTATION_ONE_SCENE;

    /** Alignment following the foreground plane's effective snap alignment. */
    public static final int ALIGNMENT_SNAP = ParallaxContracts.ALIGNMENT_SNAP;

    /** Alignment matching leading edges. */
    public static final int ALIGNMENT_START = ParallaxContracts.ALIGNMENT_START;

    /** Alignment matching centers. */
    public static final int ALIGNMENT_CENTER = ParallaxContracts.ALIGNMENT_CENTER;

    /** Alignment matching trailing edges. */
    public static final int ALIGNMENT_END = ParallaxContracts.ALIGNMENT_END;

    /** Effective snap rule aligning leading edges. */
    public static final int SNAP_START = ParallaxContracts.SNAP_START;

    /** Effective snap rule aligning centers. */
    public static final int SNAP_CENTER = ParallaxContracts.SNAP_CENTER;

    /** Effective snap rule aligning trailing edges. */
    public static final int SNAP_END = ParallaxContracts.SNAP_END;

    /** Effective snap rule representing on-screen / free-scroll alignment. */
    public static final int SNAP_ON_SCREEN = ParallaxContracts.SNAP_ON_SCREEN;

    /** Finite-strip edge policy clamping background movement inside content bounds. */
    public static final int EDGES_CONTENT = ParallaxContracts.EDGES_CONTENT;

    /** Finite-strip edge policy permitting gutters beyond content bounds. */
    public static final int EDGES_GUTTERS = ParallaxContracts.EDGES_GUTTERS;

    /** Finite-strip edge policy pairing foreground endpoints with finite background ends. */
    public static final int EDGES_ENDS_TOGETHER = ParallaxContracts.EDGES_ENDS_TOGETHER;

    /** Underfill placement gravity pinning a short strip to the leading edge. */
    public static final int GRAVITY_START = ParallaxContracts.GRAVITY_START;

    /** Underfill placement gravity centering a short strip in the viewport. */
    public static final int GRAVITY_CENTER = ParallaxContracts.GRAVITY_CENTER;

    /** Underfill placement gravity pinning a short strip to the trailing edge. */
    public static final int GRAVITY_END = ParallaxContracts.GRAVITY_END;

    /** Geometry fallback policy using only locally available / indexed metadata. */
    public static final int FALLBACK_LOCAL = ParallaxContracts.FALLBACK_LOCAL;

    /** Geometry fallback policy allowing traversal/measurement of intervening cells. */
    public static final int FALLBACK_MEASURE = ParallaxContracts.FALLBACK_MEASURE;

    /** Circular seam policy wrapping the background continuously with the foreground. */
    public static final int SEAM_WRAP = ParallaxContracts.SEAM_WRAP;

    /** Circular seam policy cutting directly between scenes at the handoff fraction. */
    public static final int SEAM_CUT = ParallaxContracts.SEAM_CUT;

    /** Circular seam policy holding the outgoing background across the seam. */
    public static final int SEAM_HOLD = ParallaxContracts.SEAM_HOLD;

    /** Interior policy panning proportionally across oversized scenes. */
    public static final int INTERIOR_PAN = ParallaxContracts.INTERIOR_PAN;

    /** Interior policy registering one aligned landmark pose per scene. */
    public static final int INTERIOR_LANDMARK = ParallaxContracts.INTERIOR_LANDMARK;

    /** Linear interpolation between consecutive scene landmarks. */
    public static final int CURVE_LINEAR = ParallaxContracts.CURVE_LINEAR;

    /** Cubic smoothstep interpolation between consecutive scene landmarks. */
    public static final int CURVE_SMOOTHSTEP = ParallaxContracts.CURVE_SMOOTHSTEP;

    /** Pure-JVM abstraction of one foreground or background strip plane. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface Plane extends ParallaxContracts.PlaneSpec {}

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
    public static final class Config extends ParallaxContracts.ConfigData {
        @Nullable SceneMapping mSceneMapping;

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
            mHasSceneMapping = sceneMapping != null;
            mSceneMappingUsesKeys = sceneMapping != null && sceneMapping.usesKeys();
            mSceneMapToken = sceneMapToken != null ? sceneMapToken : sceneMapping;
            return this;
        }

        @Override
        @Nullable
        int[] resolveSceneMapping(
                final ParallaxContracts.PlaneSpec foreground,
                final ParallaxContracts.PlaneSpec background,
                final long foregroundGeneration,
                final long backgroundGeneration) {
            return mSceneMapping == null
                    ? null
                    : mSceneMapping.resolve(
                            (Plane) foreground,
                            (Plane) background,
                            foregroundGeneration,
                            backgroundGeneration);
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
        final int[] copy = Objects.requireNonNull(targets, "targets").clone();
        for (int i = 0; i < copy.length; i++) {
            if (copy[i] < -1) {
                throw new IllegalArgumentException("Invalid scene ordinal " + copy[i]);
            }
        }
        return new PositionalMapping(copy);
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
        Objects.requireNonNull(foregroundKeys, "foregroundKeys");
        Objects.requireNonNull(pairedBackgroundKeys, "pairedBackgroundKeys");
        if (foregroundKeys.length != pairedBackgroundKeys.length) {
            throw new IllegalArgumentException("Each foreground key needs a paired background key");
        }
        final Map<Long, Long> map = new HashMap<>(foregroundKeys.length);
        for (int i = 0; i < foregroundKeys.length; i++) {
            final Long key = Long.valueOf(foregroundKeys[i]);
            if (map.put(key, Long.valueOf(pairedBackgroundKeys[i])) != null) {
                throw new IllegalArgumentException("Duplicate foreground key " + foregroundKeys[i]);
            }
        }
        return new KeyedMapping(map);
    }

    private static final class PositionalMapping implements SceneMapping {
        private final int[] mPositions;

        PositionalMapping(final int[] positions) {
            mPositions = positions;
        }

        @Override
        public boolean equals(final Object other) {
            return this == other
                    || (other instanceof PositionalMapping
                            && Arrays.equals(mPositions, ((PositionalMapping) other).mPositions));
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(mPositions);
        }

        @Override
        public boolean usesKeys() {
            return false;
        }

        @Override
        public int[] resolve(
                @NonNull final Plane foreground,
                @NonNull final Plane background,
                final long foregroundGeneration,
                final long backgroundGeneration) {
            final ParallaxContracts.PlaneSpec fg = foreground;
            final ParallaxContracts.PlaneSpec bg = background;
            final int count = fg.count();
            final int[] resolved = new int[count];
            final int bgCount = bg.count();
            for (int i = 0; i < count; i++) {
                final int target = count == mPositions.length ? mPositions[i] : -1;
                resolved[i] = target < bgCount ? target : -1;
            }
            return resolved;
        }
    }

    private static final class KeyedMapping implements SceneMapping {
        private static final int HASH_MULTIPLIER = 31;

        private final Map<Long, Long> mKeys;

        KeyedMapping(final Map<Long, Long> keys) {
            mKeys = keys;
        }

        @Override
        public boolean equals(final Object other) {
            return this == other
                    || (other instanceof KeyedMapping
                            && mKeys.equals(((KeyedMapping) other).mKeys));
        }

        @Override
        public int hashCode() {
            return HASH_MULTIPLIER * mKeys.hashCode();
        }

        @Override
        public boolean usesKeys() {
            return true;
        }

        @Override
        public int[] resolve(
                @NonNull final Plane foreground,
                @NonNull final Plane background,
                final long foregroundGeneration,
                final long backgroundGeneration) {
            final ParallaxContracts.PlaneSpec fg = foreground;
            final ParallaxContracts.PlaneSpec bg = background;
            final int count = fg.count();
            final int[] resolved = new int[count];
            final int bgCount = bg.count();
            final Map<Long, Integer> ordinals = new HashMap<>(bgCount);
            for (int i = 0; i < bgCount; i++) {
                final long key = bg.key(i);
                if (bg.generation() != backgroundGeneration
                        || fg.generation() != foregroundGeneration) {
                    return null;
                }
                if (ordinals.put(Long.valueOf(key), Integer.valueOf(i)) != null) {
                    throw new IllegalArgumentException("Duplicate background scene key " + key);
                }
            }
            final Set<Long> seen = new HashSet<>(count);
            for (int i = 0; i < count; i++) {
                final long key = fg.key(i);
                if (fg.generation() != foregroundGeneration
                        || bg.generation() != backgroundGeneration) {
                    return null;
                }
                final Long boxedKey = Long.valueOf(key);
                if (!seen.add(boxedKey)) {
                    throw new IllegalArgumentException("Duplicate foreground scene key " + key);
                }
                final Long desiredKey = mKeys.get(boxedKey);
                final Integer target = ordinals.get(desiredKey);
                resolved[i] = target == null ? -1 : target.intValue();
            }
            return resolved;
        }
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
        return mKernel.mStrip.mScene;
    }

    /**
     * Returns the resolved integer leading pixel start offset of {@link #scene()}.
     *
     * @return leading start pixel offset
     */
    public long start() {
        return mKernel.mStrip.mStart;
    }

    /**
     * Returns the subpixel residual in {@code [-0.5, 0.5]} complementing {@link #start()}.
     *
     * @return subpixel residual in pixels
     */
    public double subpixel() {
        return mKernel.mStrip.mSubpixel;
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
        return mKernel.mStrip.mWrap;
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
        return mKernel.handoffScene(adapterDirection);
    }

    /**
     * Returns the pixel distance remaining until the isolated handoff in {@code adapterDirection}.
     *
     * @param adapterDirection positive for forward handoff, non-positive for backward handoff
     * @return remaining handoff distance in pixels, or {@link Double#POSITIVE_INFINITY}
     */
    public double handoffDistancePx(final int adapterDirection) {
        return mKernel.handoffDistancePx(adapterDirection);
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
