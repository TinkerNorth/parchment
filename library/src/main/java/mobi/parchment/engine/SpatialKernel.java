// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.Nullable;

/** Package-private pure-JVM base kernel for masonry and justified spatial layout indexes. */
abstract class SpatialKernel {
    interface RatioLookup {
        /**
         * Returns the positive finite width-to-height aspect ratio for {@code position}.
         *
         * @param position nonnegative adapter item position
         * @return positive finite aspect ratio
         */
        float getItemAspectRatio(int position);
    }

    /** Matches Android {@code View.MEASURED_SIZE_MASK} ({@code (1 << 24) - 1}) without SDK deps. */
    static final int MAX_MEASURED_SIZE_PX = 0x00ffffff;

    private static final int NO_LOOKUP = -1;
    private static final int INVALIDATED_LOOKUP = -2;

    @Nullable private final RatioLookup mLookup;
    private int mLookupPosition = NO_LOOKUP;
    private int mOuterLookupPosition = NO_LOOKUP;

    SpatialKernel(@Nullable final RatioLookup lookup) {
        mLookup = lookup;
    }

    final boolean inLookup() {
        return mLookupPosition != NO_LOOKUP;
    }

    // A nested pack can consume cached justified ratios without invoking the lookup again.
    final void checkCanPack() {
        if (mOuterLookupPosition != NO_LOOKUP || mLookupPosition == INVALIDATED_LOOKUP) {
            throw new IllegalStateException("Recursive packing during aspect ratio lookup");
        }
    }

    final void invalidateLookupFrom(final int position) {
        if (mLookupPosition >= 0 && position <= mLookupPosition) {
            mLookupPosition = INVALIDATED_LOOKUP;
        }
        if (mOuterLookupPosition >= 0 && position <= mOuterLookupPosition) {
            mOuterLookupPosition = INVALIDATED_LOOKUP;
        }
    }

    /**
     * Reads a ratio for the row or tile starting at {@code start}. The host can reenter packing
     * from the lookup. Return zero if that request already advanced the packed prefix, so the
     * caller leaves the new lane or lookahead intact. A host-supplied zero is still invalid.
     */
    final float aspectRatioForPacking(final int start, final int offset) {
        if (mLookup == null) {
            return 1f;
        }
        final int position = start + offset;
        final float ratio;
        mOuterLookupPosition = mLookupPosition;
        mLookupPosition = position;
        try {
            ratio = mLookup.getItemAspectRatio(position);
            // Let invalidation complete and preserve any exception thrown by the host.
            if (mLookupPosition == INVALIDATED_LOOKUP) {
                throw new IllegalStateException("Index invalidated during aspect ratio lookup");
            }
        } finally {
            mLookupPosition = mOuterLookupPosition;
            mOuterLookupPosition = NO_LOOKUP;
        }
        if (!(ratio > 0f) || Float.isInfinite(ratio)) {
            throw new IllegalArgumentException(
                    "Aspect ratio "
                            + ratio
                            + " at position "
                            + position
                            + " must be positive and finite");
        }
        return packedCount() == start ? ratio : 0f;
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
