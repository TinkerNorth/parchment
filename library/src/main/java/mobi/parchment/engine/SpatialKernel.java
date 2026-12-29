// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.Nullable;

/** Package-private pure-JVM base kernel for masonry and justified spatial layout indexes. */
abstract class SpatialKernel {
    /** Matches Android {@code View.MEASURED_SIZE_MASK} ({@code (1 << 24) - 1}) without SDK deps. */
    static final int MAX_MEASURED_SIZE_PX = 0x00ffffff;

    @Nullable private final SpatialIndexEngine.AspectRatioLookup mLookup;

    SpatialKernel(@Nullable final SpatialIndexEngine.AspectRatioLookup lookup) {
        mLookup = lookup;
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

    abstract int visiblePosition(int slot);

    abstract int gapAnchor(long pixel, int itemCount);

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

    int positionInLane(final int lane, final int row, final int itemCount) {
        return -1;
    }

    int rowNear(final int lane, final long y, final int itemCount) {
        return -1;
    }

    int firstInRow(final int row, final int itemCount) {
        return -1;
    }

    int endOfRow(final int row, final int itemCount) {
        return -1;
    }
}
