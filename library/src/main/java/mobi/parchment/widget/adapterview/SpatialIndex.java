// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import mobi.parchment.engine.SpatialIndexEngine;

/** Geometry in content coordinates for the adapter prefix needed by a spatial viewport. */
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

    private final ItemAspectRatios mLookup;

    SpatialIndex(final ItemAspectRatios lookup) {
        mLookup = lookup;
    }

    static SpatialIndexEngine.AspectRatioLookup bridgeLookup(final ItemAspectRatios lookup) {
        return lookup == null ? null : new AspectRatioBridge(lookup);
    }

    final float aspectRatio(final int position) {
        final float ratio = mLookup == null ? 1f : mLookup.getItemAspectRatio(position);
        if (!(ratio > 0f) || Float.isInfinite(ratio)) {
            throw new IllegalArgumentException(
                    "Aspect ratio "
                            + ratio
                            + " at position "
                            + position
                            + " must be positive and finite");
        }
        return ratio;
    }

    abstract void ensurePosition(int position, int itemCount);

    abstract void ensureThrough(long end, int itemCount);

    abstract int collectVisible(long start, long end, int itemCount);

    abstract int visiblePosition(int index);

    abstract int gapAnchor(long y, int itemCount);

    abstract int packedCount();

    abstract long knownHeight();

    abstract int knownRowCount();

    abstract int columnCount();

    abstract long top(int position);

    abstract long bottom(int position);

    abstract int left(int position);

    abstract int width(int position);

    abstract int row(int position);

    abstract int lane(int position);

    abstract void invalidateFrom(int position);

    void invalidateRange(
            final int firstPosition, final int endPosition, final boolean structureChanged) {
        invalidateFrom(firstPosition);
    }
}
