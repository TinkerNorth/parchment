// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;
import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;

/**
 * Renders spatial motion dim and specular overlays with outline-aware clipping and minimal {@link
 * Canvas#saveLayer} fallback on behalf of {@link CollectionMotionAndDrawHost}.
 */
final class CollectionMotionOverlayRenderer {
    private final AbstractAdapterView<?, ?> mHost;
    private final Matrix mMotionSpecularMatrix = new Matrix();
    private final Rect mMotionOutlineRect = new Rect();
    private final Rect mMotionClipRectScratch = new Rect();
    private final Rect mMotionCanvasClipScratch = new Rect();
    private final RectF mMotionLayerBoundsScratch = new RectF();

    private Paint mMotionOverlayPaint;
    private PorterDuffXfermode mMotionSrcAtopMode;
    private LinearGradient mMotionSpecularShader;
    private Outline mMotionOutlineScratch;

    CollectionMotionOverlayRenderer(final AbstractAdapterView<?, ?> host) {
        mHost = host;
    }

    void ensureOverlayPaint() {
        if (mMotionOverlayPaint == null) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStyle(Paint.Style.FILL);
            mMotionOverlayPaint = paint;
        }
    }

    boolean drawChildWithMotionOverlay(
            final Canvas canvas,
            final View child,
            final long drawingTime,
            final float dimAlpha,
            final float specularIntensity) {
        if (child.getVisibility() != View.VISIBLE || child.getAlpha() <= 0f) {
            return mHost.superDrawChild(canvas, child, drawingTime);
        }
        final int width = child.getWidth();
        final int height = child.getHeight();
        if (width <= 0 || height <= 0) {
            return mHost.superDrawChild(canvas, child, drawingTime);
        }
        float drawLeft = 0f;
        float drawTop = 0f;
        float drawRight = width;
        float drawBottom = height;
        float cornerRadius = 0f;
        boolean directSrcOverEligible = false;
        if (child instanceof CarouselWindow) {
            final float cwRadius = ((CarouselWindow) child).cornerRadiusForTest();
            if (cwRadius > 0f) {
                cornerRadius = CarouselWindow.effectiveRadius(width, height, cwRadius);
            }
            directSrcOverEligible = true;
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            final ViewOutlineProvider provider = child.getOutlineProvider();
            if (provider != null) {
                if (mMotionOutlineScratch == null) {
                    mMotionOutlineScratch = new Outline();
                }
                mMotionOutlineScratch.setEmpty();
                provider.getOutline(child, mMotionOutlineScratch);
                final float outlineRadius = Api24Outline.getRadius(mMotionOutlineScratch);
                final boolean hasRect =
                        Api24Outline.getRect(mMotionOutlineScratch, mMotionOutlineRect);
                if (hasRect && !mMotionOutlineRect.isEmpty()) {
                    final boolean matchesFullBounds =
                            mMotionOutlineRect.left == 0
                                    && mMotionOutlineRect.top == 0
                                    && mMotionOutlineRect.right == width
                                    && mMotionOutlineRect.bottom == height;
                    if (child.getClipToOutline()) {
                        drawLeft = mMotionOutlineRect.left;
                        drawTop = mMotionOutlineRect.top;
                        drawRight = mMotionOutlineRect.right;
                        drawBottom = mMotionOutlineRect.bottom;
                        cornerRadius = Math.max(0f, outlineRadius);
                        directSrcOverEligible = true;
                    } else if (outlineRadius > 0f && matchesFullBounds) {
                        drawLeft = mMotionOutlineRect.left;
                        drawTop = mMotionOutlineRect.top;
                        drawRight = mMotionOutlineRect.right;
                        drawBottom = mMotionOutlineRect.bottom;
                        cornerRadius = Math.max(0f, outlineRadius);
                    }
                }
            }
        }
        if (directSrcOverEligible) {
            final boolean more = mHost.superDrawChild(canvas, child, drawingTime);
            drawMotionOverlay(
                    canvas,
                    child,
                    dimAlpha,
                    specularIntensity,
                    drawLeft,
                    drawTop,
                    drawRight,
                    drawBottom,
                    cornerRadius,
                    false);
            return more;
        }
        if (!computeMotionLayerBounds(canvas, child, mMotionLayerBoundsScratch)) {
            return mHost.superDrawChild(canvas, child, drawingTime);
        }
        final int layerSave = canvas.saveLayer(mMotionLayerBoundsScratch, null);
        try {
            final boolean more = mHost.superDrawChild(canvas, child, drawingTime);
            drawMotionOverlay(
                    canvas,
                    child,
                    dimAlpha,
                    specularIntensity,
                    drawLeft,
                    drawTop,
                    drawRight,
                    drawBottom,
                    cornerRadius,
                    true);
            return more;
        } finally {
            canvas.restoreToCount(layerSave);
        }
    }

    private boolean computeMotionLayerBounds(
            @NonNull final Canvas canvas, @NonNull final View child, @NonNull final RectF out) {
        final int width = child.getWidth();
        final int height = child.getHeight();
        if (width <= 0 || height <= 0) {
            return false;
        }
        if (resolveChildClipBounds(child, mMotionClipRectScratch)) {
            out.set(mMotionClipRectScratch);
        } else {
            out.set(0f, 0f, width, height);
        }
        if (out.isEmpty()) {
            return false;
        }
        final Matrix matrix = child.getMatrix();
        if (matrix != null && !matrix.isIdentity()) {
            matrix.mapRect(out);
        }
        out.offset(child.getLeft(), child.getTop());
        if (!Float.isFinite(out.left)
                || !Float.isFinite(out.top)
                || !Float.isFinite(out.right)
                || !Float.isFinite(out.bottom)
                || out.isEmpty()) {
            return false;
        }
        out.inset(-2f, -2f);
        if (canvas.getClipBounds(mMotionCanvasClipScratch)) {
            if (!out.intersect(
                    mMotionCanvasClipScratch.left,
                    mMotionCanvasClipScratch.top,
                    mMotionCanvasClipScratch.right,
                    mMotionCanvasClipScratch.bottom)) {
                return false;
            }
        }
        return !out.isEmpty();
    }

    private void drawMotionOverlay(
            final Canvas canvas,
            final View child,
            final float dimAlpha,
            final float specularIntensity,
            final float drawLeft,
            final float drawTop,
            final float drawRight,
            final float drawBottom,
            final float cornerRadius,
            final boolean useSrcAtop) {
        if (dimAlpha <= 0f && specularIntensity <= 0f) {
            return;
        }
        final Paint paint = mMotionOverlayPaint;
        if (paint == null || child.getVisibility() != View.VISIBLE) {
            return;
        }
        final float childAlpha = child.getAlpha();
        if (childAlpha <= 0f) {
            return;
        }
        if (useSrcAtop && mMotionSrcAtopMode == null) {
            mMotionSrcAtopMode = new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP);
        }
        final float alphaScale = useSrcAtop ? 1f : childAlpha;

        final int save = canvas.save();
        try {
            canvas.translate(child.getLeft(), child.getTop());
            final Matrix matrix = child.getMatrix();
            if (matrix != null && !matrix.isIdentity()) {
                canvas.concat(matrix);
            }
            if (resolveChildClipBounds(child, mMotionClipRectScratch)) {
                canvas.clipRect(mMotionClipRectScratch);
            }
            paint.setXfermode(useSrcAtop ? mMotionSrcAtopMode : null);
            if (dimAlpha > 0f) {
                final int alphaInt = Math.min(255, Math.round(255f * dimAlpha * alphaScale));
                if (alphaInt > 0) {
                    paint.setShader(null);
                    paint.setColor(alphaInt << 24);
                    if (cornerRadius > 0f) {
                        canvas.drawRoundRect(
                                drawLeft,
                                drawTop,
                                drawRight,
                                drawBottom,
                                cornerRadius,
                                cornerRadius,
                                paint);
                    } else {
                        canvas.drawRect(drawLeft, drawTop, drawRight, drawBottom, paint);
                    }
                }
            }
            if (specularIntensity > 0f) {
                final int alphaInt =
                        Math.min(255, Math.round(255f * specularIntensity * alphaScale));
                if (alphaInt > 0) {
                    if (mMotionSpecularShader == null) {
                        mMotionSpecularShader =
                                new LinearGradient(
                                        0f,
                                        0f,
                                        1f,
                                        1f,
                                        new int[] {0xFFFFFFFF, 0x73FFFFFF, 0x00FFFFFF},
                                        new float[] {0f, 0.45f, 1f},
                                        Shader.TileMode.CLAMP);
                    }
                    final float drawWidth = Math.max(1f, drawRight - drawLeft);
                    final float drawHeight = Math.max(1f, drawBottom - drawTop);
                    mMotionSpecularMatrix.setScale(drawWidth, drawHeight);
                    mMotionSpecularMatrix.postTranslate(drawLeft, drawTop);
                    mMotionSpecularShader.setLocalMatrix(mMotionSpecularMatrix);
                    paint.setShader(mMotionSpecularShader);
                    paint.setColor(0xFFFFFFFF);
                    paint.setAlpha(alphaInt);
                    if (cornerRadius > 0f) {
                        canvas.drawRoundRect(
                                drawLeft,
                                drawTop,
                                drawRight,
                                drawBottom,
                                cornerRadius,
                                cornerRadius,
                                paint);
                    } else {
                        canvas.drawRect(drawLeft, drawTop, drawRight, drawBottom, paint);
                    }
                }
            }
        } finally {
            paint.setShader(null);
            paint.setXfermode(null);
            canvas.restoreToCount(save);
        }
    }

    private static boolean resolveChildClipBounds(
            @NonNull final View child, @NonNull final Rect outRect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return Api23ClipBounds.getClipBounds(child, outRect);
        }
        final Rect clipBounds = child.getClipBounds();
        if (clipBounds == null) {
            return false;
        }
        outRect.set(clipBounds);
        return true;
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private static final class Api23ClipBounds {
        private Api23ClipBounds() {}

        static boolean getClipBounds(@NonNull final View child, @NonNull final Rect outRect) {
            return child.getClipBounds(outRect);
        }
    }

    @RequiresApi(Build.VERSION_CODES.N)
    private static final class Api24Outline {
        private Api24Outline() {}

        static float getRadius(@NonNull final Outline outline) {
            return outline.getRadius();
        }

        static boolean getRect(@NonNull final Outline outline, @NonNull final Rect outRect) {
            return outline.getRect(outRect);
        }
    }
}
