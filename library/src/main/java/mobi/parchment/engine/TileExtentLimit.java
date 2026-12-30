// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.RestrictTo;

/** Host measurement limits fixed for the lifetime of a tile index. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface TileExtentLimit {
    /**
     * Returns the maximum representable extent for a tile of the given breadth. Wider tiles must
     * have the same or a smaller limit.
     *
     * @param breadthPx tile size perpendicular to scrolling, in pixels
     * @return positive scroll-axis size limit in pixels
     */
    int maxExtentPx(int breadthPx);
}
