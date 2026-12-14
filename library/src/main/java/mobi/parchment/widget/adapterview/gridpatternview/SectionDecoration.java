// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.Canvas;

/**
 * Paints inside the occupied bounds of one section, including its internal gaps and empty lanes.
 * Mutate a paint or drawable and invalidate the host to redraw an existing treatment. The canvas
 * uses host coordinates and is restored after each callback. Native patterned hosts draw
 * decorations when cell spacing is nonnegative.
 */
public interface SectionDecoration {
    /**
     * Draws underneath the section's real adapter items.
     *
     * @param canvas host canvas in view coordinates
     * @param bounds visible geometry of the decorated section
     */
    default void drawBackground(Canvas canvas, SectionDrawBounds bounds) {}

    /**
     * Draws above the items, clipped outside the active pinned heading.
     *
     * @param canvas host canvas in view coordinates
     * @param bounds visible geometry of the decorated section
     */
    default void drawOverlay(Canvas canvas, SectionDrawBounds bounds) {}
}
