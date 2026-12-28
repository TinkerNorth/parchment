// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Arrays;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.DepthBackdropLayer;
import mobi.parchment.widget.adapterview.DepthBackdropRenderer;

public final class DepthBackdropDrawable extends Drawable {
    private static final float FAR_SPEED = 0.15f;
    private static final float MID_SPEED = 0.35f;
    private static final float NEAR_SPEED = 0.6f;
    private static final float FAR_SPAN_DP = 240f;
    private static final float MID_SPAN_DP = 160f;
    private static final float NEAR_SPAN_DP = 96f;
    private static final int MID_PRIMARY_ALPHA = 0x70;
    private static final int MID_ACCENT_ALPHA = 0x48;
    private static final int NEAR_PRIMARY_ALPHA = 0x28;
    private static final int NEAR_ACCENT_ALPHA = 0x1C;
    private static final int RGB_MASK = 0x00FFFFFF;

    private final DepthBackdropRenderer mRenderer;
    private long mScrollOffsetPx;
    private boolean mVertical;
    private boolean mReducedMotion;

    public DepthBackdropDrawable(@NonNull final Context context) {
        final Resources resources = context.getResources();
        final float density = Math.max(1f, resources.getDisplayMetrics().density);
        final int canvasColor = resolveColor(resources, R.color.suite_canvas);
        final int surfaceColor = resolveColor(resources, R.color.suite_surface);
        final int raisedColor = resolveColor(resources, R.color.suite_raised);
        final int outlineColor = resolveColor(resources, R.color.suite_outline);
        final int accentColor = resolveColor(resources, R.color.suite_accent);
        final int goldColor = resolveColor(resources, R.color.suite_gold);

        mRenderer =
                new DepthBackdropRenderer(
                        Arrays.asList(
                                new DepthBackdropLayer(
                                        FAR_SPEED,
                                        FAR_SPAN_DP * density,
                                        canvasColor,
                                        surfaceColor),
                                new DepthBackdropLayer(
                                        MID_SPEED,
                                        MID_SPAN_DP * density,
                                        withAlpha(raisedColor, MID_PRIMARY_ALPHA),
                                        withAlpha(outlineColor, MID_ACCENT_ALPHA)),
                                new DepthBackdropLayer(
                                        NEAR_SPEED,
                                        NEAR_SPAN_DP * density,
                                        withAlpha(accentColor, NEAR_PRIMARY_ALPHA),
                                        withAlpha(goldColor, NEAR_ACCENT_ALPHA))));
    }

    public void setScrollOffset(final long scrollOffsetPx) {
        if (mScrollOffsetPx != scrollOffsetPx) {
            mScrollOffsetPx = scrollOffsetPx;
            invalidateSelf();
        }
    }

    public long getScrollOffset() {
        return mScrollOffsetPx;
    }

    public void setVertical(final boolean vertical) {
        if (mVertical != vertical) {
            mVertical = vertical;
            invalidateSelf();
        }
    }

    public boolean isVertical() {
        return mVertical;
    }

    public void setReducedMotion(final boolean reducedMotion) {
        if (mReducedMotion != reducedMotion) {
            mReducedMotion = reducedMotion;
            invalidateSelf();
        }
    }

    public boolean isReducedMotion() {
        return mReducedMotion;
    }

    public int getLayerCount() {
        return mRenderer.getLayerCount();
    }

    public float computeLayerPhasePx(final int layerIndex) {
        return mRenderer.computeLayerPhasePx(layerIndex, mScrollOffsetPx, mReducedMotion);
    }

    @Override
    public void draw(@NonNull final Canvas canvas) {
        final Rect bounds = getBounds();
        final int width = bounds.width();
        final int height = bounds.height();
        if (width <= 0 || height <= 0) {
            return;
        }
        if (bounds.left != 0 || bounds.top != 0) {
            final int saveCount = canvas.save();
            canvas.translate(bounds.left, bounds.top);
            mRenderer.draw(canvas, width, height, mScrollOffsetPx, mVertical, mReducedMotion);
            canvas.restoreToCount(saveCount);
        } else {
            mRenderer.draw(canvas, width, height, mScrollOffsetPx, mVertical, mReducedMotion);
        }
    }

    @Override
    public void setAlpha(final int alpha) {}

    @Override
    public void setColorFilter(@Nullable final ColorFilter colorFilter) {}

    @Deprecated
    @Override
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }

    private static int resolveColor(final Resources resources, final int colorRes) {
        final TypedValue value = new TypedValue();
        resources.getValue(colorRes, value, true);
        return value.data;
    }

    private static int withAlpha(final int color, final int alpha) {
        return (alpha << 24) | (color & RGB_MASK);
    }
}
