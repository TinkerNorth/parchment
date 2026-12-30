// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import mobi.parchment.engine.SpatialIndexEngine;

/** Row navigation for the published justified layout. */
final class JustifiedIndex extends SpatialIndex {
    JustifiedIndex(
            final ItemAspectRatios lookup, final int width, final int target, final int gap) {
        super(SpatialIndexEngine.justified(bridgeLookup(lookup), width, target, gap));
    }

    int firstInRow(final int row, final int itemCount) {
        return mEngine.firstInRow(row, itemCount);
    }

    int endOfRow(final int row, final int itemCount) {
        return mEngine.endOfRow(row, itemCount);
    }
}
