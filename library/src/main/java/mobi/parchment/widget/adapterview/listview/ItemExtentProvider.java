// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview;

import android.view.ViewGroup;

/** Optional adapter contract for lists with exact, independently known row dimensions. */
public interface ItemExtentProvider {
    /**
     * Returns the measured height (vertical) or width (horizontal) in pixels, excluding spacing.
     * Return zero when unknown. This method must be cheap and must not create or measure a view.
     */
    int getItemExtent(int position, ViewGroup viewport, boolean vertical);

    /** Change this value when size metadata changes without an adapter notification. */
    default long getItemExtentGeneration() {
        return 0;
    }

    /** Returns the current generation for this measurement environment. */
    default long getItemExtentGeneration(final ViewGroup viewport, final boolean vertical) {
        return getItemExtentGeneration();
    }
}
