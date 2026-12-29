// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.RestrictTo;

/** Immutable pinned header descriptor in content coordinates along the scroll axis. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternPinnedHeader {
    private final int mGroup;
    private final int mPosition;
    private final long mNaturalStart;
    private final long mOccupiedEnd;
    private final int mExtent;

    PatternPinnedHeader(
            final int group,
            final int position,
            final long naturalStart,
            final long occupiedEnd,
            final int extent) {
        mGroup = group;
        mPosition = position;
        mNaturalStart = naturalStart;
        mOccupiedEnd = occupiedEnd;
        mExtent = extent;
    }

    /**
     * Returns the pattern group ordinal owning this pinned header.
     *
     * @return group ordinal
     */
    public int group() {
        return mGroup;
    }

    /**
     * Returns the adapter item position of this pinned header.
     *
     * @return adapter item position
     */
    public int position() {
        return mPosition;
    }

    /**
     * Returns the natural (unpinned) leading coordinate in content pixels.
     *
     * @return natural leading content pixel
     */
    public long naturalStart() {
        return mNaturalStart;
    }

    /**
     * Returns the exclusive trailing coordinate of the owning section in content pixels.
     *
     * @return exclusive trailing section pixel
     */
    public long occupiedEnd() {
        return mOccupiedEnd;
    }

    /**
     * Returns the scroll-axis extent of this pinned header in pixels.
     *
     * @return positive header extent in pixels
     */
    public int extent() {
        return mExtent;
    }

    /**
     * Computes the clamped placed leading coordinate for the given viewport leading edge.
     *
     * @param leading current viewport leading pixel in content coordinates
     * @return placed header start pixel in content coordinates
     */
    public long placedStart(final long leading) {
        return Math.max(mNaturalStart, Math.min(leading, mOccupiedEnd - mExtent));
    }
}
