// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Adapter;
import java.util.Objects;
import mobi.parchment.R;

/** A finite horizontal carousel whose previews crop full-size adapter content at their centers. */
public class MaskedCarouselView<A extends Adapter> extends AbstractAdapterView<A, View> {
    private static final int PREFERRED_WIDTH_DP = 180;
    private static final int MAX_PREVIEW_DP = 48;

    /** A hero uses one large card. Multi-browse fits several large cards at the preferred width. */
    public enum Preset {
        HERO,
        MULTI_BROWSE
    }

    public MaskedCarouselView(final Context context) {
        super(context);
    }

    public MaskedCarouselView(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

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
        try {
            preset =
                    values.getInt(R.styleable.MaskedCarouselView_parchment_carouselPreset, 0) == 1
                            ? Preset.MULTI_BROWSE
                            : Preset.HERO;
            preferred =
                    values.getDimensionPixelSize(
                            R.styleable.MaskedCarouselView_parchment_preferredCardWidth,
                            Math.max(1, Math.round(PREFERRED_WIDTH_DP * density)));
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
                        spacing);
        return createAdapterViewInitializer(context, false, recycler, manager, false, null, 0);
    }

    /** Returns the current arrangement. The default is HERO. */
    public Preset getPreset() {
        return ((MaskedCarouselLayout) sceneLayout()).mPreset;
    }

    /** Changes the arrangement at the next layout. */
    public void setPreset(final Preset preset) {
        ((MaskedCarouselLayout) sceneLayout()).setPreset(Objects.requireNonNull(preset));
    }

    /** Returns the multi-browse preferred width in pixels. The default is 180dp. */
    public int getPreferredCardWidth() {
        return ((MaskedCarouselLayout) sceneLayout()).mPreferred;
    }

    /** Sets the positive width used to determine how many large multi-browse cards fit. */
    public void setPreferredCardWidth(final int pixels) {
        ((MaskedCarouselLayout) sceneLayout()).setPreferred(pixels);
    }
}
