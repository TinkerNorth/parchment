// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import androidx.annotation.NonNull;
import java.util.List;

/**
 * Allocation-free deterministic multi-layer repeating Canvas backdrop renderer driven by scroll
 * travel or {@link ParallaxProjection} scene extents.
 *
 * <p>Honors reduced motion by freezing every layer cleanly at its static zero-offset pose.
 */
public final class DepthBackdropRenderer {
    private static final float HALF = 0.5f;

    private final DepthBackdropLayer[] mLayers;
    private final Paint mPaint = new Paint();
    private final RectF mTileRect = new RectF();
    private final ParallaxProjection mProjection = new ParallaxProjection();
    private final FixedSpanPlane mForegroundPlane = new FixedSpanPlane();
    private final FixedSpanPlane mBackgroundPlane = new FixedSpanPlane();

    /**
     * Creates a multi-layer backdrop renderer with an immutable defensive copy of {@code layers}.
     *
     * @param layers ordered list of backdrop layers drawn back-to-front
     */
    public DepthBackdropRenderer(@NonNull final List<DepthBackdropLayer> layers) {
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
     * Projects a foreground scroll position onto a layer's background strip via {@link
     * ParallaxProjection}, honoring {@link ParallaxOptions#DEFAULT} and reduced-motion static
     * fallback.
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
        mForegroundPlane.configure(foregroundExtentPx, viewportExtentPx);
        mBackgroundPlane.configure(backgroundExtentPx, viewportExtentPx);
        final boolean resolved =
                mProjection.resolve(
                        mForegroundPlane,
                        0,
                        -foregroundScrollPx,
                        SnapPosition.start,
                        mBackgroundPlane,
                        ParallaxOptions.DEFAULT,
                        false);
        if (!resolved) {
            return layer.computePhasePx(foregroundScrollPx, false);
        }
        final double projectedScroll = -(mProjection.mStart + mProjection.mSubpixel);
        return (float) (projectedScroll * layer.getSpeed());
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
        if (viewportWidth <= 0 || viewportHeight <= 0 || mLayers.length == 0) {
            return;
        }
        final float axisExtent = vertical ? viewportHeight : viewportWidth;
        for (int index = 0; index < mLayers.length; index++) {
            final DepthBackdropLayer layer = mLayers[index];
            final float span = layer.getPatternSpanPx();
            final float phase = layer.computePhasePx(scrollOffsetPx, reducedMotion);
            float cursor = -phase;
            while (cursor < axisExtent) {
                final float halfSpan = span * HALF;
                drawBand(
                        canvas,
                        cursor,
                        cursor + halfSpan,
                        viewportWidth,
                        viewportHeight,
                        vertical,
                        layer.getPrimaryColor());
                drawBand(
                        canvas,
                        cursor + halfSpan,
                        cursor + span,
                        viewportWidth,
                        viewportHeight,
                        vertical,
                        layer.getAccentColor());
                cursor += span;
            }
        }
    }

    private void drawBand(
            final Canvas canvas,
            final float start,
            final float end,
            final int viewportWidth,
            final int viewportHeight,
            final boolean vertical,
            final int color) {
        if (color == 0) {
            return;
        }
        if (vertical) {
            mTileRect.set(0f, start, viewportWidth, end);
        } else {
            mTileRect.set(start, 0f, end, viewportHeight);
        }
        mPaint.setColor(color);
        canvas.drawRect(mTileRect, mPaint);
    }

    private static final class FixedSpanPlane implements ParallaxProjection.Plane {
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
