// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.RestrictTo;

/** Immutable pinned header descriptor in content coordinates along the scroll axis. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternPinnedHeader extends PatternChapterKernel.PinnedHeader {
    PatternPinnedHeader(
            final int group,
            final int position,
            final long naturalStart,
            final long occupiedEnd,
            final int extent) {
        super(group, position, naturalStart, occupiedEnd, extent);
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
}
