// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.RestrictTo;

/** Immutable content-coordinate range for one nonempty section in a measured pattern snapshot. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternSectionRange {
    private final int mFirstPosition;
    private final int mItemCount;
    private final long mStart;
    private final long mOccupiedEnd;

    PatternSectionRange(
            final int firstPosition,
            final int itemCount,
            final long start,
            final long occupiedEnd) {
        mFirstPosition = firstPosition;
        mItemCount = itemCount;
        mStart = start;
        mOccupiedEnd = occupiedEnd;
    }

    /**
     * Returns the first adapter position belonging to this section.
     *
     * @return first adapter position
     */
    public int firstPosition() {
        return mFirstPosition;
    }

    /**
     * Returns the item count in this section.
     *
     * @return positive item count
     */
    public int itemCount() {
        return mItemCount;
    }

    /**
     * Returns the inclusive leading content pixel of this section.
     *
     * @return leading content pixel
     */
    public long start() {
        return mStart;
    }

    /**
     * Returns the exclusive trailing occupied content pixel of this section.
     *
     * @return exclusive trailing pixel
     */
    public long occupiedEnd() {
        return mOccupiedEnd;
    }
}
