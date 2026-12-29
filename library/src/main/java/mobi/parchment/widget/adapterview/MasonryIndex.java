// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import mobi.parchment.engine.SpatialIndexEngine;

/**
 * Packs an adapter prefix in content coordinates via {@link SpatialIndexEngine}. Both item starts
 * and each lane's ends are sorted.
 */
final class MasonryIndex extends SpatialIndex {
    private final SpatialIndexEngine mEngine;

    MasonryIndex(
            final ItemAspectRatios lookup,
            final int contentWidth,
            final int columnCount,
            final int horizontalGap,
            final int verticalGap) {
        super(lookup);
        mEngine =
                SpatialIndexEngine.masonry(
                        bridgeLookup(lookup),
                        contentWidth,
                        columnCount,
                        horizontalGap,
                        verticalGap);
    }

    @Override
    int columnCount() {
        return mEngine.columnCount();
    }

    @Override
    int packedCount() {
        return mEngine.packedCount();
    }

    @Override
    long knownHeight() {
        return mEngine.totalExtent();
    }

    @Override
    int knownRowCount() {
        return mEngine.knownRowCount();
    }

    @Override
    int lane(final int position) {
        return mEngine.itemLane(position);
    }

    @Override
    int row(final int position) {
        return mEngine.itemRow(position);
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
    void ensureThrough(final long end, final int itemCount) {
        mEngine.ensureThrough(end, itemCount);
    }

    @Override
    int collectVisible(final long start, final long end, final int itemCount) {
        return mEngine.queryVisible(start, end, itemCount);
    }

    @Override
    int visiblePosition(final int index) {
        return mEngine.visiblePosition(index);
    }

    int positionInLane(final int lane, final int row, final int itemCount) {
        return mEngine.positionInLane(lane, row, itemCount);
    }

    int rowNear(final int lane, final long y, final int itemCount) {
        return mEngine.rowNear(lane, y, itemCount);
    }

    @Override
    void invalidateFrom(final int position) {
        mEngine.invalidateFrom(position);
    }

    @Override
    void invalidateRange(
            final int firstPosition, final int endPosition, final boolean structureChanged) {
        mEngine.invalidateRange(firstPosition, endPosition, structureChanged);
    }

    @Override
    int gapAnchor(final long y, final int itemCount) {
        return mEngine.gapAnchor(y, itemCount);
    }

    @Override
    void ensurePosition(final int position, final int itemCount) {
        mEngine.ensurePosition(position, itemCount);
    }
}
