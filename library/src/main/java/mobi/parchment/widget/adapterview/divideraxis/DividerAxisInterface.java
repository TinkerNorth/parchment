// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.divideraxis;

import android.graphics.Rect;
import android.view.View;

/** Maps child bounds onto the divider axis and perpendicular band axis. */
public interface DividerAxisInterface {

    /**
     * Returns the child's start coordinate along the divider axis.
     *
     * @param view laid-out child view
     * @return start coordinate in pixels
     */
    public int getStart(final View view);

    /**
     * Returns the child's end coordinate along the divider axis.
     *
     * @param view laid-out child view
     * @return end coordinate in pixels
     */
    public int getEnd(final View view);

    /**
     * Returns the child's start coordinate along the band axis.
     *
     * @param view laid-out child view
     * @return band start coordinate in pixels
     */
    public int getBandStart(final View view);

    /**
     * Returns the child's end coordinate along the band axis.
     *
     * @param view laid-out child view
     * @return band end coordinate in pixels
     */
    public int getBandEnd(final View view);

    /**
     * Writes divider drawing bounds in physical coordinates.
     *
     * @param bounds rectangle to populate
     * @param dividerStart start coordinate along the divider axis in pixels
     * @param dividerEnd end coordinate along the divider axis in pixels
     * @param bandStart start coordinate along the band axis in pixels
     * @param bandEnd end coordinate along the band axis in pixels
     */
    public void setDividerBounds(
            final Rect bounds,
            final int dividerStart,
            final int dividerEnd,
            final int bandStart,
            final int bandEnd);
}
