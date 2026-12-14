// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview;

import android.view.ViewGroup;

/** Optional adapter contract for lists whose rows all measure to the same scroll-axis size. */
public interface FixedItemExtentProvider {
    /**
     * Returns every row's measured height for a vertical list or width for a horizontal list, in
     * pixels, excluding cell spacing. The viewport reflects the current size and configuration.
     * Return zero when the extent is unknown or varies by position.
     *
     * @param viewport host collection viewport
     * @param vertical {@code true} for vertical lists, {@code false} for horizontal lists
     * @return uniform row extent in pixels, or {@code 0} when unavailable
     */
    int getFixedItemExtent(ViewGroup viewport, boolean vertical);
}
