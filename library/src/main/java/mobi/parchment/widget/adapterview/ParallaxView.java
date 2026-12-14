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
}
