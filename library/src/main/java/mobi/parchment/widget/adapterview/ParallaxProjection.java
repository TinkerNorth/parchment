// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import mobi.parchment.engine.ParallaxProjectionEngine;

/**
 * Resolves a committed physical pose in coordinates local to its first drawn logical cell via
 * {@link ParallaxProjectionEngine} with zero steady-state heap allocations.
 */
final class ParallaxProjection {
    static final long UNKNOWN = ParallaxProjectionEngine.UNKNOWN;

    interface ViewPlane extends ParallaxProjectionEngine.Plane {
        default SnapAlignment snapAlignment() {
            return null;
        }

        default SnapPosition boundAlignment(final SnapPosition fallback) {
            return fallback;
        }

        @Override
        default boolean hasCustomAlignment() {
            return snapAlignment() != null;
        }

        @Override
        default long customAlignedStart(final int viewport, final long extent) {
            final SnapAlignment alignment = snapAlignment();
            return alignment == null ? 0L : alignment.start(viewport, extent);
        }

        @Override
        default int boundAlignment(final int fallback) {
            return toEngineSnap(boundAlignment(fromEngineSnap(fallback)));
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
    private final ParallaxProjectionEngine.Config mConfig = new ParallaxProjectionEngine.Config();

    void clear() {
        mEngine.clear();
        ParallaxOptions.Projection.configure(ParallaxOptions.DEFAULT, mConfig);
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
            final ViewPlane foreground,
            final int foregroundCell,
            final long foregroundStart,
            final SnapPosition effectiveAlignment,
            final ViewPlane background,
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
            final ViewPlane foreground,
            final int foregroundCell,
            final long foregroundStart,
            final double foregroundSubpixel,
            final SnapPosition effectiveAlignment,
            final ViewPlane background,
            final ParallaxOptions options,
            final boolean reducedMotion) {
        ParallaxOptions.Projection.configure(options, mConfig);
        final boolean resolved =
                mEngine.resolve(
                        foreground,
                        foreground,
                        foregroundCell,
                        foregroundStart,
                        foregroundSubpixel,
                        toEngineSnap(effectiveAlignment),
                        background,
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
}
