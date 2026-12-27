// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;
import java.util.Objects;
import mobi.parchment.R;

/**
 * Hardware-accelerated blur utilities backed by API 31+ {@code RenderEffect} with safe no-op
 * fallbacks on earlier Android releases.
 *
 * <p>For live animated blur overlays, prefer {@link DownsampledBlur} at {@link
 * #DEFAULT_DOWNSAMPLE_SCALE} ({@code 0.25f}) to reduce fragment bandwidth by roughly 16x while
 * maintaining smooth visual results.
 */
public final class BlurEffects {
    /** Default quarter-resolution downsample scale ({@code 0.25f}) for {@link DownsampledBlur}. */
    public static final float DEFAULT_DOWNSAMPLE_SCALE = 0.25f;

    private BlurEffects() {}

    /**
     * Returns whether the current Android release and runtime support hardware {@code RenderEffect}
     * blurs (API 31+).
     *
     * @return {@code true} on Android 12 (API 31) and newer when blur {@code RenderEffect} creation
     *     is available
     */
    public static boolean isBlurSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Api31.isSupported();
    }

    /**
     * Applies a symmetric Gaussian blur to {@code target} on API 31+, or clears any existing blur
     * when {@code radiusPx == 0f}.
     *
     * @param target non-null view to blur or clear
     * @param radiusPx finite nonnegative blur radius in pixels
     * @return {@code true} if a positive blur effect was applied on API 31+, {@code false} if
     *     cleared or unsupported
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws IllegalArgumentException if {@code radiusPx} is negative, NaN, or infinite
     */
    public static boolean apply(@NonNull final View target, final float radiusPx) {
        Objects.requireNonNull(target, "target");
        validateRadius(radiusPx);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            clearEffectTag(target);
            return false;
        }
        if (radiusPx == 0f) {
            Api31.clear(target);
            clearEffectTag(target);
            return false;
        }
        return Api31.apply(target, radiusPx);
    }

    /**
     * Clears any {@code RenderEffect} attached to {@code target} on API 31+; no-op on earlier
     * Android releases.
     *
     * @param target non-null view to clear
     * @throws NullPointerException if {@code target} is {@code null}
     */
    public static void clear(@NonNull final View target) {
        Objects.requireNonNull(target, "target");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Api31.clear(target);
        }
        clearEffectTag(target);
    }

    static boolean hasAppliedEffect(final View target) {
        if (target == null) {
            return false;
        }
        final Object tag = target.getTag(R.id.parchment_blur_effect);
        return Boolean.TRUE.equals(tag) || tag instanceof Float;
    }

    private static void clearEffectTag(final View target) {
        if (target.getTag(R.id.parchment_blur_effect) != null) {
            target.setTag(R.id.parchment_blur_effect, null);
        }
    }

    private static void validateRadius(final float radiusPx) {
        if (!Float.isFinite(radiusPx) || radiusPx < 0f) {
            throw new IllegalArgumentException(
                    "Blur radius must be finite and nonnegative: " + radiusPx);
        }
    }

    /**
     * Reusable downsampled offscreen blur helper that records a source {@link View} into a scaled
     * API 31+ {@code RenderNode}, applies a quantized-scale blur effect, and draws the result back
     * onto a hardware {@link Canvas}.
     *
     * <p><strong>RenderThread deferral invariants:</strong> Keep one {@code DownsampledBlur}
     * instance per blurred layer per frame; do not call {@link #draw(Canvas, View, float)} more
     * than once on the same instance within a single frame before RenderThread sync, because
     * re-recording overwrites the shared {@code RenderNode} display list referenced by earlier draw
     * calls in that frame.
     *
     * <p>Never call {@link #discard()} or {@link #close()} during the same draw pass after {@link
     * #draw(Canvas, View, float)} returns {@code true} (for example, do not wrap a live hardware
     * draw pass in {@code try-with-resources}); release backing GPU display-list memory only when
     * the blurred layer is hidden, detached, destroyed, or falling back without a live draw.
     */
    public static final class DownsampledBlur implements AutoCloseable {
        private final float mScale;
        private DownsampledBlurEngine mEngine;

        /** Creates a downsampled blur helper using {@link #DEFAULT_DOWNSAMPLE_SCALE}. */
        public DownsampledBlur() {
            this(DEFAULT_DOWNSAMPLE_SCALE);
        }

        /**
         * Creates a downsampled blur helper using the specified resolution scale factor.
         *
         * @param scale finite scale factor in {@code (0, 1]}
         * @throws IllegalArgumentException if {@code scale} is not finite, {@code <= 0f}, or {@code
         *     > 1f}
         */
        public DownsampledBlur(final float scale) {
            if (!Float.isFinite(scale) || scale <= 0f || scale > 1f) {
                throw new IllegalArgumentException(
                        "Downsample scale must be finite and in (0, 1]: " + scale);
            }
            mScale = scale;
        }

        /**
         * Returns the configured resolution scale factor in {@code (0, 1]}.
         *
         * @return downsample scale factor
         */
        public float getScale() {
            return mScale;
        }

        /**
         * Draws a downsampled blurred rendering of {@code source} onto {@code destination} when
         * running on API 31+ with a hardware-accelerated recording canvas.
         *
         * <p>When {@code radiusPx == 0f}, blur support is unavailable, {@code destination} is not a
         * hardware-accelerated recording canvas, {@code source} has non-positive dimensions, or the
         * quantized blur radius underflows to {@code 0f}, any cached display list is discarded and
         * {@code false} is returned.
         *
         * <p>Call at most once per instance per frame before RenderThread sync, and do not call
         * {@link #discard()} or {@link #close()} in the same draw pass after this method returns
         * {@code true}.
         *
         * @param destination non-null target canvas
         * @param source non-null source view to sample and blur
         * @param radiusPx finite nonnegative blur radius in full-resolution pixels
         * @return {@code true} if the downsampled blur was drawn, {@code false} otherwise
         * @throws NullPointerException if {@code destination} or {@code source} is {@code null}
         * @throws IllegalArgumentException if {@code radiusPx} is negative, NaN, or infinite
         */
        public boolean draw(
                @NonNull final Canvas destination,
                @NonNull final View source,
                final float radiusPx) {
            Objects.requireNonNull(destination, "destination");
            Objects.requireNonNull(source, "source");
            validateRadius(radiusPx);
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                    || radiusPx == 0f
                    || !destination.isHardwareAccelerated()
                    || source.getWidth() <= 0
                    || source.getHeight() <= 0
                    || !Api31.isSupported()
                    || !Api31.isRecordingCanvas(destination)) {
                discard();
                return false;
            }
            final int w = source.getWidth();
            final int h = source.getHeight();
            final int downW = Math.max(1, Math.round(w * mScale));
            final int downH = Math.max(1, Math.round(h * mScale));
            final float scaleX = (float) downW / (float) w;
            final float scaleY = (float) downH / (float) h;
            final float scaledRadiusX = radiusPx * scaleX;
            final float scaledRadiusY = radiusPx * scaleY;
            if (!Float.isFinite(scaledRadiusX)
                    || !Float.isFinite(scaledRadiusY)
                    || scaledRadiusX <= 0f
                    || scaledRadiusY <= 0f) {
                discard();
                return false;
            }
            if (mEngine == null) {
                mEngine = Api31.createEngine();
            }
            if (!mEngine.draw(
                    destination, source, w, h, downW, downH, scaledRadiusX, scaledRadiusY)) {
                discard();
                return false;
            }
            return true;
        }

        /**
         * Discards the cached offscreen display list and blur effect so no persistent GPU memory is
         * retained while idle.
         *
         * <p>Invoke only when the blurred layer is hidden, detached, destroyed, or falling back
         * without a live draw — never during the same draw pass after {@link #draw(Canvas, View,
         * float)} returned {@code true}.
         */
        public void discard() {
            if (mEngine != null) {
                mEngine.discard();
            }
        }

        /**
         * Releases cached display list and blur resources.
         *
         * <p>Invoke only when tearing down or hiding the blurred layer — never during the same draw
         * pass after {@link #draw(Canvas, View, float)} returned {@code true}.
         */
        @Override
        public void close() {
            discard();
        }

        boolean hasEngineForTest() {
            return mEngine != null;
        }

        boolean hasDisplayListForTest() {
            return mEngine != null && mEngine.hasDisplayList();
        }

        int renderNodeWidthForTest() {
            return mEngine == null ? 0 : mEngine.nodeWidth();
        }

        int renderNodeHeightForTest() {
            return mEngine == null ? 0 : mEngine.nodeHeight();
        }

        int effectUpdateCountForTest() {
            return mEngine == null ? 0 : mEngine.effectUpdateCount();
        }

        float cachedRadiusXForTest() {
            return mEngine == null ? Float.NaN : mEngine.cachedRadiusX();
        }

        float cachedRadiusYForTest() {
            return mEngine == null ? Float.NaN : mEngine.cachedRadiusY();
        }

        Object renderNodeForTest() {
            return mEngine == null ? null : mEngine.nodeInstance();
        }
    }

    private interface DownsampledBlurEngine {
        boolean draw(
                Canvas destination,
                View source,
                int width,
                int height,
                int downWidth,
                int downHeight,
                float scaledRadiusX,
                float scaledRadiusY);

        void discard();

        boolean hasDisplayList();

        int nodeWidth();

        int nodeHeight();

        int effectUpdateCount();

        float cachedRadiusX();

        float cachedRadiusY();

        Object nodeInstance();
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private static final class Api31 {
        private static final int SUPPORT_UNKNOWN = 0;
        private static final int SUPPORT_AVAILABLE = 1;
        private static final int SUPPORT_UNAVAILABLE = -1;
        private static volatile int sSupportState = SUPPORT_UNKNOWN;

        private Api31() {}

        static boolean isSupported() {
            int state = sSupportState;
            if (state == SUPPORT_UNKNOWN) {
                state = probeSupport() ? SUPPORT_AVAILABLE : SUPPORT_UNAVAILABLE;
                sSupportState = state;
            }
            return state == SUPPORT_AVAILABLE;
        }

        private static boolean probeSupport() {
            try {
                return RenderEffect.createBlurEffect(1f, 1f, Shader.TileMode.CLAMP) != null;
            } catch (final RuntimeException unavailable) {
                return false;
            }
        }

        static boolean isRecordingCanvas(final Canvas canvas) {
            return canvas instanceof RecordingCanvas;
        }

        static boolean apply(final View target, final float radiusPx) {
            if (!isSupported()) {
                tryClearEffectAndTag(target);
                return false;
            }
            final Object existingTag = target.getTag(R.id.parchment_blur_effect);
            if (existingTag instanceof Float
                    && Float.compare(((Float) existingTag).floatValue(), radiusPx) == 0) {
                return true;
            }
            try {
                final RenderEffect effect =
                        RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP);
                if (effect == null) {
                    tryClearEffectAndTag(target);
                    return false;
                }
                target.setRenderEffect(effect);
                target.setTag(R.id.parchment_blur_effect, Float.valueOf(radiusPx));
                return true;
            } catch (final RuntimeException unavailable) {
                tryClearEffectAndTag(target);
                return false;
            }
        }

        private static void tryClearEffectAndTag(final View target) {
            try {
                target.setRenderEffect(null);
                clearEffectTag(target);
            } catch (final RuntimeException ignored) {
                // Preserve existing tag because any prior RenderEffect may still be attached.
            }
        }

        static void clear(final View target) {
            target.setRenderEffect(null);
        }

        static DownsampledBlurEngine createEngine() {
            return new DownsampledEngine();
        }

        @RequiresApi(Build.VERSION_CODES.S)
        private static final class DownsampledEngine implements DownsampledBlurEngine {
            private static final float RADIUS_QUANTUM_PX = 0.25f;
            private static final float INV_RADIUS_QUANTUM = 4f;
            private static final float MAX_QUANTIZED_RADIUS = 1_000_000f;

            private RenderNode mNode;
            private RenderEffect mCachedEffect;
            private float mCachedRadiusX = Float.NaN;
            private float mCachedRadiusY = Float.NaN;
            private int mEffectUpdateCount;

            private static float quantizeRadius(final float scaledRadius) {
                if (scaledRadius >= MAX_QUANTIZED_RADIUS) {
                    return scaledRadius;
                }
                final float quantized =
                        Math.round(scaledRadius * INV_RADIUS_QUANTUM) * RADIUS_QUANTUM_PX;
                return quantized > 0f ? quantized : RADIUS_QUANTUM_PX;
            }

            @Override
            public boolean draw(
                    final Canvas destination,
                    final View source,
                    final int width,
                    final int height,
                    final int downWidth,
                    final int downHeight,
                    final float scaledRadiusX,
                    final float scaledRadiusY) {
                if (!(destination instanceof RecordingCanvas)) {
                    return false;
                }
                if (mNode == null) {
                    mNode = new RenderNode("parchment-downsampled-blur");
                }
                final float quantRadiusX = quantizeRadius(scaledRadiusX);
                final float quantRadiusY = quantizeRadius(scaledRadiusY);
                final RecordingCanvas recording;
                try {
                    if (mCachedEffect == null
                            || Float.compare(mCachedRadiusX, quantRadiusX) != 0
                            || Float.compare(mCachedRadiusY, quantRadiusY) != 0) {
                        final RenderEffect effect =
                                RenderEffect.createBlurEffect(
                                        quantRadiusX, quantRadiusY, Shader.TileMode.CLAMP);
                        if (effect == null) {
                            discard();
                            return false;
                        }
                        mNode.setRenderEffect(effect);
                        mCachedEffect = effect;
                        mCachedRadiusX = quantRadiusX;
                        mCachedRadiusY = quantRadiusY;
                        mEffectUpdateCount++;
                    }
                    mNode.setPosition(0, 0, downWidth, downHeight);
                    recording = mNode.beginRecording(downWidth, downHeight);
                } catch (final RuntimeException unavailable) {
                    discard();
                    return false;
                }
                if (recording == null) {
                    discard();
                    return false;
                }
                boolean recorded = false;
                try {
                    recording.scale(
                            (float) downWidth / (float) width, (float) downHeight / (float) height);
                    final int scrollX = source.getScrollX();
                    final int scrollY = source.getScrollY();
                    if (scrollX != 0 || scrollY != 0) {
                        recording.translate((float) -scrollX, (float) -scrollY);
                    }
                    source.draw(recording);
                    recorded = true;
                } finally {
                    mNode.endRecording();
                    if (!recorded) {
                        discard();
                    }
                }
                try {
                    final RecordingCanvas target = (RecordingCanvas) destination;
                    final int save = target.save();
                    try {
                        target.scale(
                                (float) width / (float) downWidth,
                                (float) height / (float) downHeight);
                        target.drawRenderNode(mNode);
                    } finally {
                        target.restoreToCount(save);
                    }
                    return true;
                } catch (final RuntimeException unavailable) {
                    discard();
                    return false;
                }
            }

            @Override
            public void discard() {
                if (mNode != null) {
                    mNode.setRenderEffect(null);
                    mNode.discardDisplayList();
                }
                mCachedEffect = null;
                mCachedRadiusX = Float.NaN;
                mCachedRadiusY = Float.NaN;
            }

            @Override
            public boolean hasDisplayList() {
                return mNode != null && mNode.hasDisplayList();
            }

            @Override
            public int nodeWidth() {
                return mNode == null ? 0 : mNode.getWidth();
            }

            @Override
            public int nodeHeight() {
                return mNode == null ? 0 : mNode.getHeight();
            }

            @Override
            public int effectUpdateCount() {
                return mEffectUpdateCount;
            }

            @Override
            public float cachedRadiusX() {
                return mCachedRadiusX;
            }

            @Override
            public float cachedRadiusY() {
                return mCachedRadiusY;
            }

            @Override
            public Object nodeInstance() {
                return mNode;
            }
        }
    }
}
