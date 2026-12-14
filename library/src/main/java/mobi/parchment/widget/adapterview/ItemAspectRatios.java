// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Supplies item dimensions for aspect-ratio collections before their views are bound. */
public interface ItemAspectRatios {
    /**
     * Returns the item's width divided by its height, as a positive finite number. Report a data
     * change when the ratio changes. The default aspect ratio is one.
     *
     * @param position adapter item position
     * @return positive finite width-to-height ratio
     */
    float getItemAspectRatio(int position);
}
