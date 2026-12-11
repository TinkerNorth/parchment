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
    public ParallaxView(final Context context) {
        super(context);
    }

    public ParallaxView(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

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
