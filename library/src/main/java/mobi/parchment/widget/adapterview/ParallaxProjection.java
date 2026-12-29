// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.engine.ParallaxProjectionEngine;

/**
 * Resolves a committed physical pose in coordinates local to its first drawn logical cell via
 * {@link ParallaxProjectionEngine} with zero steady-state heap allocations.
 */
final class ParallaxProjection {
    static final long UNKNOWN = ParallaxProjectionEngine.UNKNOWN;

    interface Plane {
        int count();

        int viewport();

        int spacing();

        boolean circular();

        long generation();

        long key(int cell);

        long extent(int cell);

        /** Start-to-start distance between two ordered cells in one occurrence. */
        long distance(int first, int last, boolean traverse);

        default SnapAlignment snapAlignment() {
            return null;
        }

        default SnapPosition boundAlignment(final SnapPosition fallback) {
            return fallback;
        }

        default boolean boundsToContent() {
            return true;
        }
    }

    private static final class PlaneBridge implements ParallaxProjectionEngine.Plane {
        Plane mPlane;

        @Override
        public int count() {
            return mPlane.count();
        }

        @Override
        public int viewport() {
            return mPlane.viewport();
        }

        @Override
        public int spacing() {
            return mPlane.spacing();
        }

        @Override
        public boolean circular() {
            return mPlane.circular();
        }

        @Override
        public long generation() {
            return mPlane.generation();
        }

        @Override
        public long key(final int cell) {
            return mPlane.key(cell);
        }

        @Override
        public long extent(final int cell) {
            return mPlane.extent(cell);
        }

        @Override
        public long distance(final int first, final int last, final boolean traverse) {
            return mPlane.distance(first, last, traverse);
        }

        @Override
        public boolean hasCustomAlignment() {
            return mPlane.snapAlignment() != null;
        }

        @Override
        public long customAlignedStart(final int viewport, final long extent) {
            final SnapAlignment alignment = mPlane.snapAlignment();
            return alignment == null ? 0L : alignment.start(viewport, extent);
        }

        @Override
        public int boundAlignment(final int fallback) {
            return toEngineSnap(mPlane.boundAlignment(fromEngineSnap(fallback)));
        }

        @Override
        public boolean boundsToContent() {
            return mPlane.boundsToContent();
        }
    }

    private static final class SceneMapBridge implements ParallaxProjectionEngine.SceneMapping {
        ParallaxSceneMap mMap;
        Plane mForeground;
        Plane mBackground;

        @Override
        public boolean usesKeys() {
            return mMap.usesKeys();
        }

        @Nullable
        @Override
        public int[] resolve(
                @NonNull final ParallaxProjectionEngine.Plane foreground,
                @NonNull final ParallaxProjectionEngine.Plane background,
                final long foregroundGeneration,
                final long backgroundGeneration) {
            return mMap.resolve(
                    mForeground, mBackground, foregroundGeneration, backgroundGeneration);
        }
    }

    int mScene;
    int mForegroundFirstCell = -1;
    int mForegroundLastCell = -1;
    int mForwardHandoffScene = -1;
    double mForwardHandoffDistancePx = Double.POSITIVE_INFINITY;
    int mBackwardHandoffScene = -1;
    double mBackwardHandoffDistancePx = Double.POSITIVE_INFINITY;
    long mStart;
    double mSubpixel;
    boolean mIsolated;
    boolean mWrap;
    int mReadingLine;

    private final ParallaxProjectionEngine mEngine = new ParallaxProjectionEngine();
    private final PlaneBridge mForegroundBridge = new PlaneBridge();
    private final PlaneBridge mBackgroundBridge = new PlaneBridge();
    private final SceneMapBridge mSceneMapBridge = new SceneMapBridge();
    private final ParallaxProjectionEngine.Config mConfig = new ParallaxProjectionEngine.Config();

    void clear() {
        mEngine.clear();
        mForegroundBridge.mPlane = null;
        mBackgroundBridge.mPlane = null;
        mSceneMapBridge.mMap = null;
        mSceneMapBridge.mForeground = null;
        mSceneMapBridge.mBackground = null;
        mWrap = false;
        mSubpixel = 0.0;
        mForegroundFirstCell = -1;
        mForegroundLastCell = -1;
        mForwardHandoffScene = -1;
        mForwardHandoffDistancePx = Double.POSITIVE_INFINITY;
        mBackwardHandoffScene = -1;
        mBackwardHandoffDistancePx = Double.POSITIVE_INFINITY;
    }

    int peekTargetScene(final int foregroundCell, final int backgroundCount) {
        return mEngine.peekTargetScene(foregroundCell, backgroundCount);
    }

    int handoffScene(final int adapterDirection) {
        return mEngine.handoffScene(adapterDirection);
    }

    double handoffDistancePx(final int adapterDirection) {
        return mEngine.handoffDistancePx(adapterDirection);
    }

    boolean resolve(
            final Plane foreground,
            final int foregroundCell,
            final long foregroundStart,
            final SnapPosition effectiveAlignment,
            final Plane background,
            final ParallaxOptions options,
            final boolean reducedMotion) {
        return resolve(
                foreground,
                foregroundCell,
                foregroundStart,
                0.0,
                effectiveAlignment,
                background,
                options,
                reducedMotion);
    }

    boolean resolve(
            final Plane foreground,
            final int foregroundCell,
            final long foregroundStart,
            final double foregroundSubpixel,
            final SnapPosition effectiveAlignment,
            final Plane background,
            final ParallaxOptions options,
            final boolean reducedMotion) {
        mForegroundBridge.mPlane = foreground;
        mBackgroundBridge.mPlane = background;
        final ParallaxProjectionEngine.SceneMapping mapping;
        if (options.mSceneMap != null) {
            mSceneMapBridge.mMap = options.mSceneMap;
            mSceneMapBridge.mForeground = foreground;
            mSceneMapBridge.mBackground = background;
            mapping = mSceneMapBridge;
        } else {
            mSceneMapBridge.mMap = null;
            mapping = null;
        }
        mConfig.set(
                toEnginePresentation(options.mPresentation),
                toEngineAlignment(options.mAlignment),
                toEngineEdges(options.mEdges),
                toEngineUnderfill(options.mUnderfill),
                toEngineFallback(options.mFallback),
                toEngineSeam(options.mSeam),
                toEngineInterior(options.mInterior),
                toEngineCurve(options.mCurve),
                options.mHandoff,
                mapping,
                options.mSceneMap);
        final boolean resolved =
                mEngine.resolve(
                        mForegroundBridge,
                        foreground,
                        foregroundCell,
                        foregroundStart,
                        foregroundSubpixel,
                        toEngineSnap(effectiveAlignment),
                        mBackgroundBridge,
                        background,
                        mConfig,
                        reducedMotion);
        syncOutputs(resolved);
        return resolved;
    }

    private void syncOutputs(final boolean resolved) {
        mScene = mEngine.scene();
        mForegroundFirstCell = mEngine.foregroundFirstCell();
        mForegroundLastCell = mEngine.foregroundLastCell();
        mForwardHandoffScene = mEngine.handoffScene(1);
        mForwardHandoffDistancePx = mEngine.handoffDistancePx(1);
        mBackwardHandoffScene = mEngine.handoffScene(-1);
        mBackwardHandoffDistancePx = mEngine.handoffDistancePx(-1);
        if (resolved) {
            mStart = mEngine.start();
        }
        mSubpixel = mEngine.subpixel();
        mIsolated = mEngine.isIsolated();
        mWrap = mEngine.isWrap();
        mReadingLine = mEngine.readingLine();
    }

    private static int toEnginePresentation(final ParallaxOptions.Presentation value) {
        return value == ParallaxOptions.Presentation.ONE_SCENE
                ? ParallaxProjectionEngine.PRESENTATION_ONE_SCENE
                : ParallaxProjectionEngine.PRESENTATION_STRIP;
    }

    private static int toEngineAlignment(final ParallaxOptions.Alignment value) {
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

    private static int toEngineSnap(final SnapPosition value) {
        if (value == null) {
            return ParallaxProjectionEngine.SNAP_CENTER;
        }
        switch (value) {
            case start:
                return ParallaxProjectionEngine.SNAP_START;
            case end:
                return ParallaxProjectionEngine.SNAP_END;
            case onScreen:
                return ParallaxProjectionEngine.SNAP_ON_SCREEN;
            default:
                return ParallaxProjectionEngine.SNAP_CENTER;
        }
    }

    private static SnapPosition fromEngineSnap(final int value) {
        switch (value) {
            case ParallaxProjectionEngine.SNAP_START:
                return SnapPosition.start;
            case ParallaxProjectionEngine.SNAP_END:
                return SnapPosition.end;
            case ParallaxProjectionEngine.SNAP_ON_SCREEN:
                return SnapPosition.onScreen;
            default:
                return SnapPosition.center;
        }
    }

    private static int toEngineEdges(final ParallaxOptions.Edges value) {
        switch (value) {
            case GUTTERS:
                return ParallaxProjectionEngine.EDGES_GUTTERS;
            case ENDS_TOGETHER:
                return ParallaxProjectionEngine.EDGES_ENDS_TOGETHER;
            default:
                return ParallaxProjectionEngine.EDGES_CONTENT;
        }
    }

    private static int toEngineUnderfill(final ParallaxOptions.Gravity value) {
        switch (value) {
            case START:
                return ParallaxProjectionEngine.GRAVITY_START;
            case END:
                return ParallaxProjectionEngine.GRAVITY_END;
            default:
                return ParallaxProjectionEngine.GRAVITY_CENTER;
        }
    }

    private static int toEngineFallback(final ParallaxOptions.Fallback value) {
        return value == ParallaxOptions.Fallback.MEASURE
                ? ParallaxProjectionEngine.FALLBACK_MEASURE
                : ParallaxProjectionEngine.FALLBACK_LOCAL;
    }

    private static int toEngineSeam(final ParallaxOptions.Seam value) {
        switch (value) {
            case CUT:
                return ParallaxProjectionEngine.SEAM_CUT;
            case HOLD:
                return ParallaxProjectionEngine.SEAM_HOLD;
            default:
                return ParallaxProjectionEngine.SEAM_WRAP;
        }
    }

    private static int toEngineInterior(final ParallaxOptions.Interior value) {
        return value == ParallaxOptions.Interior.LANDMARK
                ? ParallaxProjectionEngine.INTERIOR_LANDMARK
                : ParallaxProjectionEngine.INTERIOR_PAN;
    }

    private static int toEngineCurve(final ParallaxOptions.Curve value) {
        return value == ParallaxOptions.Curve.SMOOTHSTEP
                ? ParallaxProjectionEngine.CURVE_SMOOTHSTEP
                : ParallaxProjectionEngine.CURVE_LINEAR;
    }
}
