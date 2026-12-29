// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;

/** Immutable repeating depth-layer specification for {@link DepthBackdropRenderer}. */
public final class DepthBackdropLayer {
    private final float mSpeed;
    private final float mPatternSpanPx;
    private final int mPrimaryColor;
    private final int mAccentColor;

    /**
     * Creates an immutable backdrop layer specification.
     *
     * @param speed relative scroll speed (for example {@code 0f} fixed sky, {@code 0.25f} distant
     *     ridge, {@code 0.5f} midground)
     * @param patternSpanPx positive repeating tile span in pixels
     * @param primaryColor primary fill color for the layer bands
     * @param accentColor accent fill color drawn across the trailing half of each repeating span
     */
    public DepthBackdropLayer(
            final float speed,
            final float patternSpanPx,
            @ColorInt final int primaryColor,
            @ColorInt final int accentColor) {
        if (!Float.isFinite(speed)) {
            throw new IllegalArgumentException("speed must be finite");
        }
        if (!Float.isFinite(patternSpanPx) || patternSpanPx <= 0f) {
            throw new IllegalArgumentException("patternSpanPx must be finite and positive");
        }
        mSpeed = speed;
        mPatternSpanPx = patternSpanPx;
        mPrimaryColor = primaryColor;
        mAccentColor = accentColor;
    }

    /**
     * Returns the relative scroll speed of this layer.
     *
     * @return relative speed factor
     */
    public float getSpeed() {
        return mSpeed;
    }

    /**
     * Returns the repeating pattern span in pixels.
     *
     * @return positive repeating span in pixels
     */
    public float getPatternSpanPx() {
        return mPatternSpanPx;
    }

    /**
     * Returns the primary band fill color.
     *
     * @return ARGB primary color
     */
    @ColorInt
    public int getPrimaryColor() {
        return mPrimaryColor;
    }

    /**
     * Returns the accent band fill color.
     *
     * @return ARGB accent color
     */
    @ColorInt
    public int getAccentColor() {
        return mAccentColor;
    }

    /**
     * Computes the wrapped repeating phase offset in {@code [0, patternSpanPx)} for a given signed
     * 64-bit scroll offset.
     *
     * @param scrollOffsetPx signed scroll offset in pixels
     * @param reducedMotion {@code true} to freeze at {@code 0f}
     * @return wrapped phase offset in pixels
     */
    public float computePhasePx(final long scrollOffsetPx, final boolean reducedMotion) {
        if (reducedMotion
                || mSpeed == 0f
                || scrollOffsetPx == AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
            return 0f;
        }
        final double raw = (double) scrollOffsetPx * (double) mSpeed;
        final double span = mPatternSpanPx;
        double wrapped = raw % span;
        if (wrapped < 0.0) {
            wrapped += span;
        }
        final float result = (float) wrapped;
        if (!Float.isFinite(result) || result <= 0f || result >= mPatternSpanPx) {
            return 0f;
        }
        return result;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof DepthBackdropLayer)) {
            return false;
        }
        final DepthBackdropLayer that = (DepthBackdropLayer) other;
        return Float.compare(that.mSpeed, mSpeed) == 0
                && Float.compare(that.mPatternSpanPx, mPatternSpanPx) == 0
                && mPrimaryColor == that.mPrimaryColor
                && mAccentColor == that.mAccentColor;
    }

    @Override
    public int hashCode() {
        int result = Float.floatToIntBits(mSpeed);
        result = 31 * result + Float.floatToIntBits(mPatternSpanPx);
        result = 31 * result + mPrimaryColor;
        result = 31 * result + mAccentColor;
        return result;
    }

    @NonNull
    @Override
    public String toString() {
        return "DepthBackdropLayer{speed="
                + mSpeed
                + ", patternSpanPx="
                + mPatternSpanPx
                + ", primaryColor="
                + mPrimaryColor
                + ", accentColor="
                + mAccentColor
                + '}';
    }
}
