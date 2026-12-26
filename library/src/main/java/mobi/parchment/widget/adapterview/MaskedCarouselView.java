// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Paint;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewParent;
import android.widget.Adapter;
import androidx.annotation.Nullable;
import java.util.Objects;
import mobi.parchment.R;

/**
 * A finite horizontal carousel whose previews crop full-size adapter content at their centers.
 *
 * @param <A> adapter type bound to this carousel
 */
public class MaskedCarouselView<A extends Adapter> extends AbstractAdapterView<A, View> {
    private static final int PREFERRED_WIDTH_DP = 180;
    private static final int MAX_PREVIEW_DP = 48;

    private MaskedCarouselLayout mCarouselLayout;

    /** A hero uses one large card. Multi-browse fits several large cards at the preferred width. */
    public enum Preset {
        /** Displays one dominant hero card alongside cropped preview cards. */
        HERO,
        /** Displays multiple large cards sized near the preferred card width with previews. */
        MULTI_BROWSE
    }

    /**
     * Creates a masked carousel view.
     *
     * @param context view context
     */
    public MaskedCarouselView(final Context context) {
        super(context);
    }

    /**
     * Creates a masked carousel view from XML attributes.
     *
     * @param context view context
     * @param attrs XML attribute set, or {@code null}
     */
    public MaskedCarouselView(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    /**
     * Creates a masked carousel view with a default style attribute.
     *
     * @param context view context
     * @param attrs XML attribute set, or {@code null}
     * @param defStyle default style attribute resource ID
     */
    public MaskedCarouselView(final Context context, final AttributeSet attrs, final int defStyle) {
        super(context, attrs, defStyle);
    }

    @Override
    protected AdapterViewInitializer<View> getAdapterViewInitializer(
            final Context context, final AttributeSet attrs) {
        final float density = context.getResources().getDisplayMetrics().density;
        final TypedArray values =
                context.obtainStyledAttributes(attrs, R.styleable.MaskedCarouselView);
        final Preset preset;
        final int preferred, spacing;
        final float cornerRadius;
        try {
            preset =
                    values.getInt(R.styleable.MaskedCarouselView_parchment_carouselPreset, 0) == 1
                            ? Preset.MULTI_BROWSE
                            : Preset.HERO;
            preferred =
                    values.getDimensionPixelSize(
                            R.styleable.MaskedCarouselView_parchment_preferredCardWidth,
                            Math.max(1, Math.round(PREFERRED_WIDTH_DP * density)));
            cornerRadius =
                    values.getDimension(
                            R.styleable.MaskedCarouselView_parchment_cardCornerRadius, 0f);
            spacing =
                    values.getDimensionPixelSize(
                            R.styleable.MaskedCarouselView_parchment_cellSpacing, 0);
        } finally {
            values.recycle();
        }
        final AdapterViewManager recycler = new CarouselWindow.Recycler();
        final MaskedCarouselLayout manager =
                new MaskedCarouselLayout(
                        this,
                        recycler,
                        preset,
                        preferred,
                        Math.max(1, Math.round(MAX_PREVIEW_DP * density)),
                        spacing,
                        cornerRadius);
        mCarouselLayout = manager;
        return createAdapterViewInitializer(context, false, recycler, manager, false, null, 0);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (mCarouselLayout != null) {
            mCarouselLayout.syncWindowMasks();
        }
    }

    @Override
    public void setLayerType(final int layerType, @Nullable final Paint paint) {
        super.setLayerType(layerType, paint);
        if (mCarouselLayout != null) {
            mCarouselLayout.syncWindowMasks();
        }
    }

    /**
     * Returns the current arrangement. The default is HERO.
     *
     * @return active carousel preset
     */
    public Preset getPreset() {
        return mCarouselLayout.mPreset;
    }

    /**
     * Changes the arrangement at the next layout.
     *
     * @param preset non-null carousel preset
     */
    public void setPreset(final Preset preset) {
        mCarouselLayout.setPreset(Objects.requireNonNull(preset));
    }

    /**
     * Returns the multi-browse preferred width in pixels. The default is 180dp.
     *
     * @return preferred large-card width in pixels
     */
    public int getPreferredCardWidth() {
        return mCarouselLayout.mPreferred;
    }

    /**
     * Sets the positive width used to determine how many large multi-browse cards fit.
     *
     * @param pixels positive preferred width in pixels
     */
    public void setPreferredCardWidth(final int pixels) {
        mCarouselLayout.setPreferred(pixels);
    }

    /**
     * Returns whether opt-in finite focal snapping is enabled for drag releases and flings. The
     * default is {@code false}, preserving free carousel scrolling.
     *
     * @return {@code true} when drags and flings settle on reachable focal offsets
     */
    public boolean isFocalSnapEnabled() {
        return mCarouselLayout.isFocalSnapEnabled();
    }

    /**
     * Enables or disables opt-in finite focal snapping derived from reachable carousel focal
     * offsets. Disabled by default so free carousel scrolling remains unchanged.
     *
     * @param enabled {@code true} to snap subsequent drag releases and flings to reachable focal
     *     offsets, {@code false} for free scrolling
     */
    public void setFocalSnapEnabled(final boolean enabled) {
        mCarouselLayout.setFocalSnapEnabled(enabled);
    }

    /**
     * Returns the card corner radius in pixels used to mask each carousel card window. The default
     * is {@code 0f} (rectangular clipping with zero mask overhead).
     *
     * @return finite nonnegative corner radius in pixels
     */
    public float getCardCornerRadius() {
        return mCarouselLayout.getCardCornerRadius();
    }

    /**
     * Sets the card corner radius in pixels applied to each carousel card window without modifying
     * adapter child clip bounds.
     *
     * @param radiusPx finite nonnegative corner radius in pixels; {@code 0f} disables rounded
     *     corner masking
     * @throws IllegalArgumentException if {@code radiusPx} is negative, NaN, or infinite
     */
    public void setCardCornerRadius(final float radiusPx) {
        mCarouselLayout.setCardCornerRadius(radiusPx);
    }

    /**
     * Returns whether API 33+ hardware AGSL rounded-rectangle shader masking is enabled when
     * supported. The default is {@code true}.
     *
     * @return {@code true} when hardware shader masking is enabled
     */
    public boolean isHardwareShaderMaskingEnabled() {
        return mCarouselLayout.isHardwareShaderMaskingEnabled();
    }

    /**
     * Enables or disables API 33+ hardware AGSL rounded-rectangle shader masking. When disabled (or
     * unsupported), rounded corners fall back to rounded-rectangle outline clipping and software
     * path clipping.
     *
     * @param enabled {@code true} to prefer hardware AGSL shader masking on API 33+, {@code false}
     *     to use outline and path fallback masking
     */
    public void setHardwareShaderMaskingEnabled(final boolean enabled) {
        mCarouselLayout.setHardwareShaderMaskingEnabled(enabled);
    }

    /**
     * Returns whether API 33+ hardware AGSL shader masking is currently active for this carousel.
     *
     * @return {@code true} iff running on API 33+, shader masking is enabled, card corner radius is
     *     positive, the view is hardware-accelerated without a software layer on itself or an
     *     ancestor, and AGSL shader compilation is supported and has not failed
     */
    public boolean isHardwareShaderMaskingActive() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && mCarouselLayout.isHardwareShaderMaskingEnabled()
                && mCarouselLayout.getCardCornerRadius() > 0f
                && !hasSoftwareLayerInHierarchy()
                && isHardwareAccelerated()
                && !mCarouselLayout.isAgslUnavailable()
                && CarouselWindow.isAgslRuntimeSupported();
    }

    boolean hasSoftwareLayerInHierarchy() {
        if (getLayerType() == View.LAYER_TYPE_SOFTWARE) {
            return true;
        }
        ViewParent parent = getParent();
        while (parent instanceof View) {
            if (((View) parent).getLayerType() == View.LAYER_TYPE_SOFTWARE) {
                return true;
            }
            parent = parent.getParent();
        }
        return false;
    }
}
