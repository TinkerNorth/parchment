// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import mobi.parchment.engine.SpatialIndexEngine;

/**
 * Packs rows in adapter order using fixed-horizon Knuth-Plass dynamic programming via {@link
 * SpatialIndexEngine}.
 */
final class JustifiedIndex extends SpatialIndex {
    static final double HORIZON_ROWS = SpatialIndexEngine.JUSTIFIED_HORIZON_ROWS;
    static final int MAX_HORIZON_ITEMS = SpatialIndexEngine.JUSTIFIED_MAX_HORIZON_ITEMS;

    private final SpatialIndexEngine mEngine;

    JustifiedIndex(
            final ItemAspectRatios lookup, final int width, final int target, final int gap) {
        super(lookup);
        mEngine = SpatialIndexEngine.justified(bridgeLookup(lookup), width, target, gap);
    }

    @Override
    int packedCount() {
        return mEngine.packedCount();
    }

    @Override
    int knownRowCount() {
        return mEngine.knownRowCount();
    }

    @Override
    long knownHeight() {
        return mEngine.totalExtent();
    }

    @Override
    int columnCount() {
        return mEngine.columnCount();
    }

    @Override
    int row(final int position) {
        return mEngine.itemRow(position);
    }

    @Override
    int lane(final int position) {
        return mEngine.itemLane(position);
    }

    @Override
    int left(final int position) {
        return mEngine.itemCrossStart(position);
    }

    @Override
    int width(final int position) {
        return mEngine.itemCrossSize(position);
    }

    @Override
    long top(final int position) {
        return mEngine.itemStart(position);
    }

    @Override
    long bottom(final int position) {
        return mEngine.itemEnd(position);
    }

    @Override
    void ensurePosition(final int position, final int itemCount) {
        mEngine.ensurePosition(position, itemCount);
    }

    @Override
    void ensureThrough(final long end, final int itemCount) {
        mEngine.ensureThrough(end, itemCount);
    }

    int firstInRow(final int row, final int itemCount) {
        return mEngine.firstInRow(row, itemCount);
    }

    int endOfRow(final int row, final int itemCount) {
        return mEngine.endOfRow(row, itemCount);
    }

    @Override
    int collectVisible(final long start, final long end, final int itemCount) {
        return mEngine.queryVisible(start, end, itemCount);
    }

    @Override
    int visiblePosition(final int index) {
        return mEngine.visiblePosition(index);
    }

    @Override
    int gapAnchor(final long pixel, final int itemCount) {
        return mEngine.gapAnchor(pixel, itemCount);
    }

    @Override
    void invalidateFrom(final int position) {
        mEngine.invalidateFrom(position);
    }
}
