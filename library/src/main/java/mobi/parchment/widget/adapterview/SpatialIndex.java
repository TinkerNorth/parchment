// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import mobi.parchment.engine.SpatialIndexEngine;

/** Shared view coordinates for the masonry and justified layout managers. */
abstract class SpatialIndex {
    private static final class AspectRatioBridge implements SpatialIndexEngine.AspectRatioLookup {
        private final ItemAspectRatios mLookup;

        AspectRatioBridge(final ItemAspectRatios lookup) {
            mLookup = lookup;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            return mLookup.getItemAspectRatio(position);
        }
    }

    final SpatialIndexEngine mEngine;

    SpatialIndex(final SpatialIndexEngine engine) {
        mEngine = engine;
    }

    static SpatialIndexEngine.AspectRatioLookup bridgeLookup(final ItemAspectRatios lookup) {
        return lookup == null ? null : new AspectRatioBridge(lookup);
    }

    final void ensurePosition(final int position, final int itemCount) {
        mEngine.ensurePosition(position, itemCount);
    }

    final void ensureThrough(final long end, final int itemCount) {
        mEngine.ensureThrough(end, itemCount);
    }

    final int collectVisible(final long start, final long end, final int itemCount) {
        return mEngine.queryVisible(start, end, itemCount);
    }

    final int visiblePosition(final int index) {
        return mEngine.visiblePosition(index);
    }

    final int gapAnchor(final long y, final int itemCount) {
        return mEngine.gapAnchor(y, itemCount);
    }

    final int packedCount() {
        return mEngine.packedCount();
    }

    final long knownHeight() {
        return mEngine.totalExtent();
    }

    final int knownRowCount() {
        return mEngine.knownRowCount();
    }

    final int columnCount() {
        return mEngine.columnCount();
    }

    final long top(final int position) {
        return mEngine.itemStart(position);
    }

    final long bottom(final int position) {
        return mEngine.itemEnd(position);
    }

    final int left(final int position) {
        return mEngine.itemCrossStart(position);
    }

    final int width(final int position) {
        return mEngine.itemCrossSize(position);
    }

    final int row(final int position) {
        return mEngine.itemRow(position);
    }

    final int lane(final int position) {
        return mEngine.itemLane(position);
    }

    final void invalidateFrom(final int position) {
        mEngine.invalidateFrom(position);
    }

    final void invalidateRange(
            final int firstPosition, final int endPosition, final boolean structureChanged) {
        mEngine.invalidateRange(firstPosition, endPosition, structureChanged);
    }
}
