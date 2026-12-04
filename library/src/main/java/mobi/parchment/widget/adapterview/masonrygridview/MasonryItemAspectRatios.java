// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.masonrygridview;

/** Supplies masonry item dimensions before their views are bound. */
public interface MasonryItemAspectRatios {
    /**
     * Returns the item's width divided by its height, as a positive finite number. Report a data
     * change when the ratio changes. Adapters without this interface use square items.
     */
    float getItemAspectRatio(int position);
}
