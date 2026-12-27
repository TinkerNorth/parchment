// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Paint;
import android.os.Build;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.widget.Adapter;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Objects;
import mobi.parchment.R;

/**
 * A Material 3 masked carousel supporting hero, multi-browse, centered-hero, uncontained, and
 * full-screen arrangements in horizontal or vertical orientation with optional circular wrapping,
 * inner mask parallax reveal, and tap-to-focus scrolling.
 *
 * @param <A> adapter type bound to this carousel
 */
public class MaskedCarouselView<A extends Adapter> extends AbstractAdapterView<A, View> {
    private static final int PREFERRED_WIDTH_DP = 180;
    private static final int MAX_PREVIEW_DP = 48;

    private MaskedCarouselLayout mCarouselLayout;
    private boolean mVerticalDragging;
    private float mVerticalDownX;
    private float mVerticalDownY;
    private float mVerticalLastY;
    private int mTouchSlop = -1;
    private int mDispatchTouchDepth;
    private int mPendingTapToFocusPosition = INVALID_POSITION;

    /** Layout arrangements for {@link MaskedCarouselView}. */
    public enum Preset {
        /** Displays one dominant hero card alongside cropped preview cards. */
        HERO,
        /** Displays multiple large cards sized near the preferred card width with previews. */
        MULTI_BROWSE,
        /**
         * Displays one centered hero card framed symmetrically by small preview cards on both the
         * leading and trailing edges.
         */
        CENTERED_HERO,
        /**
         * Displays uniform preferred-extent cards flowing smoothly off the viewport edge without
         * progressive keyline shrinking or clipping.
         */
        UNCONTAINED,
        /** Displays a single 100% viewport main-axis card with optional inter-card spacing. */
        FULL_SCREEN
    }

    /**
     * Listener notified whenever a visible carousel card's exposed mask extent or focal prominence
     * changes.
     */
    public interface OnCarouselItemMaskListener {

        /**
         * Invoked when a visible carousel item's exposed mask geometry changes.
         *
         * @param carousel host carousel view
         * @param itemView adapter content view unwrapped from the internal mask window
         * @param position adapter position of {@code itemView}
         * @param maskFraction fraction of {@code fullExtentPx} currently exposed in {@code [0, 1]}
         * @param focalFraction normalized focal prominence in {@code [0, 1]}
         * @param exposedExtentPx exposed extent along the scroll axis in pixels
         * @param fullExtentPx full unmasked card extent along the scroll axis in pixels
         */
        void onCarouselItemMaskChanged(
                @NonNull MaskedCarouselView<?> carousel,
                @NonNull View itemView,
                int position,
                float maskFraction,
                float focalFraction,
                int exposedExtentPx,
                int fullExtentPx);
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
                    presetFromXml(
                            values.getInt(
                                    R.styleable.MaskedCarouselView_parchment_carouselPreset, 0));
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

    private static Preset presetFromXml(final int value) {
        switch (value) {
            case 1:
                return Preset.MULTI_BROWSE;
            case 2:
                return Preset.CENTERED_HERO;
            case 3:
                return Preset.UNCONTAINED;
            case 4:
                return Preset.FULL_SCREEN;
            default:
                return Preset.HERO;
        }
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

    @Override
    public boolean dispatchTouchEvent(final MotionEvent event) {
        mDispatchTouchDepth++;
        try {
            return super.dispatchTouchEvent(event);
        } finally {
            mDispatchTouchDepth--;
            if (mDispatchTouchDepth == 0 && mPendingTapToFocusPosition != INVALID_POSITION) {
                final int target = mPendingTapToFocusPosition;
                mPendingTapToFocusPosition = INVALID_POSITION;
                smoothScrollToPosition(target);
            }
        }
    }

    @Override
    public boolean performItemClick(final View row, final int position, final long id) {
        if (mCarouselLayout != null
                && mCarouselLayout.isTapToFocusEnabled()
                && mCarouselLayout.isNonFocalPreview(row, position)) {
            if (mDispatchTouchDepth > 0) {
                mPendingTapToFocusPosition = position;
                return true;
            }
            return smoothScrollToPosition(position, null);
        }
        return super.performItemClick(row, position, id);
    }

    @Override
    public boolean onInterceptTouchEvent(final MotionEvent event) {
        if (mCarouselLayout == null || !mCarouselLayout.isVerticalScroll() || !isEnabled()) {
            return super.onInterceptTouchEvent(event);
        }
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            mVerticalDragging = false;
            mVerticalDownX = event.getX();
            mVerticalDownY = event.getY();
            mVerticalLastY = mVerticalDownY;
            return super.onInterceptTouchEvent(event);
        }
        if (action == MotionEvent.ACTION_MOVE) {
            final float dx = Math.abs(event.getX() - mVerticalDownX);
            final float dy = Math.abs(event.getY() - mVerticalDownY);
            if (mVerticalDragging || (dy > getVerticalTouchSlop() && dy >= dx)) {
                mVerticalDragging = true;
                mVerticalLastY = event.getY();
                final ViewParent parent = getParent();
                if (parent != null) {
                    parent.requestDisallowInterceptTouchEvent(true);
                }
                return true;
            }
            return super.onInterceptTouchEvent(event);
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            mVerticalDragging = false;
        }
        return super.onInterceptTouchEvent(event);
    }

    @Override
    public boolean onTouchEvent(final MotionEvent event) {
        if (mCarouselLayout == null || !mCarouselLayout.isVerticalScroll() || !isEnabled()) {
            return super.onTouchEvent(event);
        }
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            mVerticalDragging = false;
            mVerticalDownX = event.getX();
            mVerticalDownY = event.getY();
            mVerticalLastY = mVerticalDownY;
            return super.onTouchEvent(event);
        }
        if (action == MotionEvent.ACTION_MOVE) {
            final float y = event.getY();
            if (!mVerticalDragging) {
                final float dx = Math.abs(event.getX() - mVerticalDownX);
                final float dy = Math.abs(y - mVerticalDownY);
                if (dy > getVerticalTouchSlop() && dy >= dx) {
                    mVerticalDragging = true;
                    final MotionEvent cancel = MotionEvent.obtain(event);
                    try {
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.onTouchEvent(cancel);
                    } finally {
                        cancel.recycle();
                    }
                    final int delta = Math.round(y - mVerticalDownY);
                    mVerticalLastY = y;
                    if (delta != 0) {
                        scrollForInput(delta);
                    }
                    return true;
                }
                return super.onTouchEvent(event);
            }
            final int delta = Math.round(y - mVerticalLastY);
            mVerticalLastY = y;
            if (delta != 0) {
                scrollForInput(delta);
            }
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (mVerticalDragging) {
                mVerticalDragging = false;
                if (action == MotionEvent.ACTION_UP && mCarouselLayout.hasFocalSnap()) {
                    final int target = mCarouselLayout.projectedFocalScrollItem(0);
                    if (target != INVALID_POSITION) {
                        smoothScrollToPosition(target);
                    }
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP) {
                performClick();
            }
        }
        return super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private int getVerticalTouchSlop() {
        if (mTouchSlop < 0) {
            mTouchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        }
        return mTouchSlop;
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
     * Returns whether this carousel scrolls vertically instead of horizontally. The default is
     * {@code false} (horizontal).
     *
     * @return {@code true} for vertical scrolling, {@code false} for horizontal scrolling
     */
    public boolean isVertical() {
        return mCarouselLayout.isVerticalScroll();
    }

    /**
     * Switches between horizontal (default) and vertical carousel orientation at the next layout.
     *
     * @param vertical {@code true} for vertical scrolling, {@code false} for horizontal scrolling
     */
    public void setVertical(final boolean vertical) {
        mCarouselLayout.setVertical(vertical);
    }

    /**
     * Returns whether opt-in circular wraparound scrolling is enabled. The default is {@code false}
     * (finite bounds).
     *
     * @return {@code true} when items wrap infinitely across the seam
     */
    public boolean isCircularScroll() {
        return mCarouselLayout.isCircularScrollEnabled();
    }

    /**
     * Enables or disables opt-in circular wraparound scrolling across all carousel presets.
     * Disabled by default so finite scrolling remains unchanged.
     *
     * @param circular {@code true} for infinite circular wrapping, {@code false} for finite bounds
     */
    public void setCircularScroll(final boolean circular) {
        mCarouselLayout.setCircularScroll(circular);
    }

    /**
     * Returns the multi-browse or uncontained preferred card extent in pixels. The default is
     * 180dp.
     *
     * @return preferred large-card extent in pixels
     */
    public int getPreferredCardWidth() {
        return mCarouselLayout.mPreferred;
    }

    /**
     * Sets the positive extent used to size large multi-browse or uncontained cards.
     *
     * @param pixels positive preferred card extent in pixels
     */
    public void setPreferredCardWidth(final int pixels) {
        mCarouselLayout.setPreferred(pixels);
    }

    /**
     * Returns the inner content parallax factor applied inside cropped carousel windows in {@code
     * [0, 1]}. {@code 0f} pins content to the leading window edge, {@code 0.5f} centers the crop
     * (default), and {@code 1f} produces a viewport-anchored parallax reveal.
     *
     * @return parallax factor in {@code [0, 1]}
     */
    public float getItemMaskParallaxFactor() {
        return mCarouselLayout.getItemMaskParallaxFactor();
    }

    /**
     * Sets the inner content parallax factor applied inside cropped carousel windows.
     *
     * @param factor finite factor in {@code [0, 1]}: {@code 0f} pins content to the leading window
     *     edge, {@code 0.5f} centers the crop (default), and {@code 1f} anchors content for a
     *     parallax reveal as the mask expands and contracts
     * @throws IllegalArgumentException if {@code factor} is outside {@code [0, 1]} or non-finite
     */
    public void setItemMaskParallaxFactor(final float factor) {
        mCarouselLayout.setItemMaskParallaxFactor(factor);
    }

    /**
     * Returns whether tapping a cropped non-focal preview card smoothly scrolls that card into its
     * focal slot. The default is {@code false}.
     *
     * @return {@code true} when tap-to-focus is enabled
     */
    public boolean isTapToFocusEnabled() {
        return mCarouselLayout.isTapToFocusEnabled();
    }

    /**
     * Enables or disables tap-to-focus scrolling for cropped non-focal preview cards. Disabled by
     * default so normal click delivery to preview cards remains unchanged.
     *
     * @param enabled {@code true} to scroll tapped non-focal preview cards smoothly to their focal
     *     scroll offset, {@code false} to deliver item clicks directly
     */
    public void setTapToFocusEnabled(final boolean enabled) {
        mCarouselLayout.setTapToFocusEnabled(enabled);
    }

    /**
     * Returns the logical focal scroll offset in pixels that places {@code position} in its resting
     * focal slot.
     *
     * @param position adapter position to query
     * @return focal scroll offset in pixels, or {@code 0L} when unmeasured or empty
     */
    public long focalOffsetForPosition(final int position) {
        return mCarouselLayout != null ? mCarouselLayout.focalOffsetForPosition(position) : 0L;
    }

    /**
     * Returns the adapter position currently closest to the carousel's resting focal slot, or
     * {@link #INVALID_POSITION} when empty.
     *
     * @return current focal adapter position, or {@link #INVALID_POSITION}
     */
    public int getCurrentFocalPosition() {
        return mCarouselLayout != null
                ? mCarouselLayout.getCurrentFocalPosition()
                : INVALID_POSITION;
    }

    /**
     * Returns the registered item mask progress listener, or {@code null} if none is set.
     *
     * @return active {@link OnCarouselItemMaskListener}, or {@code null}
     */
    @Nullable
    public OnCarouselItemMaskListener getOnCarouselItemMaskListener() {
        return mCarouselLayout.getOnCarouselItemMaskListener();
    }

    /**
     * Registers a listener notified whenever a visible carousel card's exposed mask extent or focal
     * prominence changes.
     *
     * @param listener mask listener to install, or {@code null} to clear
     */
    public void setOnCarouselItemMaskListener(@Nullable final OnCarouselItemMaskListener listener) {
        mCarouselLayout.setOnCarouselItemMaskListener(listener);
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

    boolean readIndicatorPageState(final int[] outCountAndPage, final float[] outOffsetFraction) {
        return mCarouselLayout != null
                && mCarouselLayout.readIndicatorPageState(outCountAndPage, outOffsetFraction);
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
