// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.backdrop;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import androidx.annotation.NonNull;
import java.util.List;
import java.util.Objects;
import mobi.parchment.engine.ParallaxProjectionEngine;

/**
 * Allocation-free deterministic multi-layer repeating Canvas backdrop renderer driven by scroll
 * travel or projected scene extents.
 *
 * <p>Honors reduced motion by freezing every layer cleanly at its static zero-offset pose.
 */
public final class DepthBackdropRenderer {
    private static final double HALF = 0.5;
    private static final double MIN_RENDER_SPAN_PX = 1.0;
    private static final int MAX_TILES_PER_LAYER = 4096;

    private final DepthBackdropLayer[] mLayers;
    private final Paint mPaint = new Paint();
    private final RectF mTileRect = new RectF();
    private final ParallaxProjectionEngine mProjection = new ParallaxProjectionEngine();
    private final ParallaxProjectionEngine.Config mProjectionConfig =
            new ParallaxProjectionEngine.Config();
    private final FixedSpanPlane mForegroundPlane = new FixedSpanPlane();
    private final FixedSpanPlane mBackgroundPlane = new FixedSpanPlane();

    /**
     * Creates a multi-layer backdrop renderer with an immutable defensive copy of {@code layers}.
     *
     * @param layers ordered list of backdrop layers drawn back-to-front
     */
    public DepthBackdropRenderer(@NonNull final List<DepthBackdropLayer> layers) {
        Objects.requireNonNull(layers, "layers");
        final int count = layers.size();
        mLayers = new DepthBackdropLayer[count];
        for (int index = 0; index < count; index++) {
            final DepthBackdropLayer layer = layers.get(index);
            if (layer == null) {
                throw new IllegalArgumentException("Backdrop layer must not be null at " + index);
            }
            mLayers[index] = layer;
        }
        mPaint.setStyle(Paint.Style.FILL);
    }

    /**
     * Returns the number of configured depth layers.
     *
     * @return layer count
     */
    public int getLayerCount() {
        return mLayers.length;
    }

    /**
     * Returns the depth layer at {@code index}.
     *
     * @param index zero-based layer index
     * @return layer specification
     */
    @NonNull
    public DepthBackdropLayer getLayer(final int index) {
        return mLayers[index];
    }

    /**
     * Computes the wrapped repeating phase offset in pixels for one layer at a given 64-bit scroll
     * offset.
     *
     * @param layerIndex zero-based layer index
     * @param scrollOffsetPx signed scroll offset in pixels
     * @param reducedMotion {@code true} to return the static zero fallback
     * @return wrapped phase offset in {@code [0, patternSpanPx)}
     */
    public float computeLayerPhasePx(
            final int layerIndex, final long scrollOffsetPx, final boolean reducedMotion) {
        return mLayers[layerIndex].computePhasePx(scrollOffsetPx, reducedMotion);
    }

    /**
     * Projects a foreground scroll position onto a layer's background strip using Parchment's
     * default continuous-strip parallax projection, honoring reduced-motion static fallback.
     *
     * @param layerIndex zero-based layer index
     * @param foregroundScrollPx signed foreground scroll offset in pixels
     * @param foregroundExtentPx positive foreground scene extent in pixels
     * @param backgroundExtentPx positive background scene extent in pixels
     * @param viewportExtentPx positive viewport extent in pixels
     * @param reducedMotion {@code true} to cut cleanly to static offset {@code 0f}
     * @return projected background scroll offset in pixels
     */
    public float computeProjectedOffsetPx(
            final int layerIndex,
            final long foregroundScrollPx,
            final long foregroundExtentPx,
            final long backgroundExtentPx,
            final int viewportExtentPx,
            final boolean reducedMotion) {
        final DepthBackdropLayer layer = mLayers[layerIndex];
        if (reducedMotion || layer.getSpeed() == 0f) {
            return 0f;
        }
        if (foregroundExtentPx <= 0L || backgroundExtentPx <= 0L || viewportExtentPx <= 0) {
            return 0f;
        }
        if (foregroundScrollPx == Long.MIN_VALUE
                || (foregroundScrollPx < 0L
                        && -foregroundScrollPx > Long.MAX_VALUE - foregroundExtentPx)) {
            return computeFallbackProjectedOffsetPx(
                    foregroundScrollPx, foregroundExtentPx, backgroundExtentPx, viewportExtentPx);
        }
        mForegroundPlane.configure(foregroundExtentPx, viewportExtentPx);
        mBackgroundPlane.configure(backgroundExtentPx, viewportExtentPx);
        final boolean resolved =
                mProjection.resolve(
                        mForegroundPlane,
                        mForegroundPlane,
                        0,
                        -foregroundScrollPx,
                        0.0,
                        ParallaxProjectionEngine.SNAP_START,
                        mBackgroundPlane,
                        mBackgroundPlane,
                        mProjectionConfig,
                        false);
        if (!resolved) {
            return computeFallbackProjectedOffsetPx(
                    foregroundScrollPx, foregroundExtentPx, backgroundExtentPx, viewportExtentPx);
        }
        final double projectedScroll = -(mProjection.start() + mProjection.subpixel());
        return (!Double.isFinite(projectedScroll) || projectedScroll == 0.0)
                ? 0f
                : (float) projectedScroll;
    }

    private static float computeFallbackProjectedOffsetPx(
            final long foregroundScrollPx,
            final long foregroundExtentPx,
            final long backgroundExtentPx,
            final int viewportExtentPx) {
        if (backgroundExtentPx <= viewportExtentPx) {
            final long inset = ((long) viewportExtentPx - backgroundExtentPx) / 2L;
            return inset == 0L ? 0f : (float) (-inset);
        }
        final long foregroundTravel = foregroundExtentPx - viewportExtentPx;
        final long backgroundTravel = backgroundExtentPx - viewportExtentPx;
        if (foregroundTravel <= 0L || foregroundScrollPx <= 0L) {
            return 0f;
        }
        if (foregroundScrollPx >= foregroundTravel) {
            return (float) backgroundTravel;
        }
        final double fraction = (double) foregroundScrollPx / (double) foregroundTravel;
        final double projected = fraction * (double) backgroundTravel;
        return (!Double.isFinite(projected) || projected == 0.0) ? 0f : (float) projected;
    }

    /**
     * Draws all configured repeating depth layers back-to-front into {@code canvas} without
     * per-frame object allocations.
     *
     * @param canvas destination canvas
     * @param viewportWidth viewport width in pixels
     * @param viewportHeight viewport height in pixels
     * @param scrollOffsetPx signed scroll offset in pixels
     * @param vertical {@code true} for vertical scrolling, {@code false} for horizontal
     * @param reducedMotion {@code true} to freeze all layers at their zero-offset static pose
     */
    public void draw(
            @NonNull final Canvas canvas,
            final int viewportWidth,
            final int viewportHeight,
            final long scrollOffsetPx,
            final boolean vertical,
            final boolean reducedMotion) {
        Objects.requireNonNull(canvas, "canvas");
        if (viewportWidth <= 0 || viewportHeight <= 0 || mLayers.length == 0) {
            return;
        }
        final double axisExtent = vertical ? viewportHeight : viewportWidth;
        for (int index = 0; index < mLayers.length; index++) {
            final DepthBackdropLayer layer = mLayers[index];
            final int primaryColor = layer.getPrimaryColor();
            final int accentColor = layer.getAccentColor();
            if (primaryColor == 0 && accentColor == 0) {
                continue;
            }
            final double rawSpan = layer.getPatternSpanPx();
            final double phase = layer.computePhasePx(scrollOffsetPx, reducedMotion);
            final double minSpanForCap = (axisExtent + phase) / MAX_TILES_PER_LAYER;
            final double span = Math.max(rawSpan, Math.max(MIN_RENDER_SPAN_PX, minSpanForCap));
            final double halfSpan = span * HALF;
            final double origin = -phase;
            final double rawSteps = Math.ceil((axisExtent - origin) / span);
            final int steps =
                    Double.isFinite(rawSteps) && rawSteps > 0.0
                            ? (int) Math.min((double) MAX_TILES_PER_LAYER, rawSteps)
                            : 0;
            for (int step = 0; step < steps; step++) {
                final double tileStart = origin + (step * span);
                if (tileStart >= axisExtent) {
                    break;
                }
                final double tileMid = tileStart + halfSpan;
                final double tileEnd = tileStart + span;
                drawBand(
                        canvas,
                        tileStart,
                        tileMid,
                        axisExtent,
                        viewportWidth,
                        viewportHeight,
                        vertical,
                        primaryColor);
                drawBand(
                        canvas,
                        tileMid,
                        tileEnd,
                        axisExtent,
                        viewportWidth,
                        viewportHeight,
                        vertical,
                        accentColor);
            }
        }
    }

    private void drawBand(
            final Canvas canvas,
            final double start,
            final double end,
            final double axisExtent,
            final int viewportWidth,
            final int viewportHeight,
            final boolean vertical,
            final int color) {
        if (color == 0) {
            return;
        }
        final double clampedStart = Math.max(0.0, Math.min(axisExtent, start));
        final double clampedEnd = Math.max(0.0, Math.min(axisExtent, end));
        if (clampedEnd <= clampedStart) {
            return;
        }
        if (vertical) {
            mTileRect.set(0f, (float) clampedStart, viewportWidth, (float) clampedEnd);
        } else {
            mTileRect.set((float) clampedStart, 0f, (float) clampedEnd, viewportHeight);
        }
        mPaint.setColor(color);
        canvas.drawRect(mTileRect, mPaint);
    }

    private static final class FixedSpanPlane implements ParallaxProjectionEngine.Plane {
        private long mExtent;
        private int mViewport;
        private long mGeneration;

        void configure(final long extent, final int viewport) {
            if (mExtent != extent || mViewport != viewport) {
                mExtent = extent;
                mViewport = viewport;
                mGeneration++;
            }
        }

        @Override
        public int count() {
            return 1;
        }

        @Override
        public int viewport() {
            return mViewport;
        }

        @Override
        public int spacing() {
            return 0;
        }

        @Override
        public boolean circular() {
            return false;
        }

        @Override
        public long generation() {
            return mGeneration;
        }

        @Override
        public long key(final int cell) {
            return 1L;
        }

        @Override
        public long extent(final int cell) {
            return mExtent;
        }

        @Override
        public long distance(final int first, final int last, final boolean traverse) {
            return 0L;
        }
    }
}
