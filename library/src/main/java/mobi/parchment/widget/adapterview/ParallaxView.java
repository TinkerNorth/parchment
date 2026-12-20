// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.util.AttributeSet;

/**
 * Pairs two Parchment collections along one scroll axis. Add the background first and the
 * foreground second. Set adapters and configure snap, paging and input on the foreground normally.
 * A logical scene is a list item, a regular grid band, or a patterned group on its own plane.
 */
public final class ParallaxView extends ParallaxStage {
    /**
     * Creates a parallax stage for two native Parchment collections.
     *
     * @param context view context
     */
    public ParallaxView(final Context context) {
        super(context);
    }

    /**
     * Creates a parallax stage from XML attributes.
     *
     * @param context view context
     * @param attrs XML attribute set, or {@code null}
     */
    public ParallaxView(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    /**
     * Creates a parallax stage with a default style attribute.
     *
     * @param context view context
     * @param attrs XML attribute set, or {@code null}
     * @param defStyle default style attribute resource ID
     */
    public ParallaxView(final Context context, final AttributeSet attrs, final int defStyle) {
        super(context, attrs, defStyle);
    }

    /** Replaces presentation and scene mapping, including while idle. */
    @Override
    public void setOptions(final ParallaxOptions options) {
        super.setOptions(options);
    }

    /** Returns the current immutable presentation and mapping. */
    @Override
    public ParallaxOptions getOptions() {
        return super.getOptions();
    }

    /** Disables continuous motion when false. System animator settings also apply. */
    @Override
    public void setMotionEnabled(final boolean enabled) {
        super.setMotionEnabled(enabled);
    }

    /**
     * Enables or disables the opt-in API 34+ hardware composer (DPU) background parallax plane.
     *
     * <p>Disabled ({@code false}) by default. On Android versions below API 34, or whenever the
     * host or background plane does not meet hardware composition eligibility requirements, the
     * stage transparently falls back to normal Canvas rendering.
     *
     * @param enabled {@code true} to opt in to hardware background plane composition, {@code false}
     *     to render the background exclusively through the standard View Canvas pipeline
     */
    @Override
    public void setHardwareBackgroundPlaneEnabled(final boolean enabled) {
        super.setHardwareBackgroundPlaneEnabled(enabled);
    }

    /**
     * Returns whether the opt-in hardware composer background parallax plane is enabled.
     *
     * @return {@code true} if hardware background plane composition has been requested, {@code
     *     false} otherwise
     */
    @Override
    public boolean isHardwareBackgroundPlaneEnabled() {
        return super.isHardwareBackgroundPlaneEnabled();
    }

    /**
     * Returns whether the hardware composer background parallax plane is currently active and
     * presenting a latched hardware buffer on screen.
     *
     * @return {@code true} when a hardware background buffer is actively composited behind the
     *     foreground plane, {@code false} when disabled, unsupported, cold-starting, or fallen back
     *     to Canvas
     */
    @Override
    public boolean isHardwareBackgroundPlaneActive() {
        return super.isHardwareBackgroundPlaneActive();
    }
}
