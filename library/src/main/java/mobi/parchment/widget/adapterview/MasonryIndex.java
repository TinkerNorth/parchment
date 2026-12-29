// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import mobi.parchment.engine.SpatialIndexEngine;

/** Lane navigation for the published masonry layout. */
final class MasonryIndex extends SpatialIndex {
    MasonryIndex(
            final ItemAspectRatios lookup,
            final int contentWidth,
            final int columnCount,
            final int horizontalGap,
            final int verticalGap) {
        super(
                SpatialIndexEngine.masonry(
                        bridgeLookup(lookup),
                        contentWidth,
                        columnCount,
                        horizontalGap,
                        verticalGap));
    }

    int positionInLane(final int lane, final int row, final int itemCount) {
        return mEngine.positionInLane(lane, row, itemCount);
    }

    int rowNear(final int lane, final long y, final int itemCount) {
        return mEngine.rowNear(lane, y, itemCount);
    }
}
