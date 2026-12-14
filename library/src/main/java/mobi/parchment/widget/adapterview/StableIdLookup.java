// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Optional index over the current rows of an adapter with stable IDs. */
public interface StableIdLookup {
    /**
     * Returns the current position for the ID, or -1 if the current snapshot has no such row.
     *
     * @param id stable adapter item ID
     * @return current adapter position, or {@code -1} if absent
     */
    int positionForStableId(long id);
}
