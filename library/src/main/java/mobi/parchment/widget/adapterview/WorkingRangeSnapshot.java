// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.NonNull;
import java.util.Objects;

/**
 * Immutable snapshot of a collection's visible range, concentric speculative working ranges,
 * predicted fling landing zone, and scroll direction.
 *
 * <p>Every range is represented as an inclusive adapter position interval {@code [first, last]}.
 * Empty ranges use {@code -1} for both endpoints.
 */
public final class WorkingRangeSnapshot {
    /** Sentinel value indicating an empty range endpoint. */
    public static final int EMPTY_POSITION = -1;

    /** Empty snapshot with no visible, speculative, or landing ranges. */
    @NonNull
    public static final WorkingRangeSnapshot EMPTY =
            new WorkingRangeSnapshot(
                    EMPTY_POSITION,
                    EMPTY_POSITION,
                    EMPTY_POSITION,
                    EMPTY_POSITION,
                    EMPTY_POSITION,
                    EMPTY_POSITION,
                    EMPTY_POSITION,
                    EMPTY_POSITION,
                    EMPTY_POSITION,
                    EMPTY_POSITION,
                    0);

    private final int mVisibleFirst;
    private final int mVisibleLast;
    private final int mDisplayFirst;
    private final int mDisplayLast;
    private final int mPreloadFirst;
    private final int mPreloadLast;
    private final int mTrailingFirst;
    private final int mTrailingLast;
    private final int mLandingFirst;
    private final int mLandingLast;
    private final int mScrollDirection;

    WorkingRangeSnapshot(
            final int visibleFirst,
            final int visibleLast,
            final int displayFirst,
            final int displayLast,
            final int preloadFirst,
            final int preloadLast,
            final int trailingFirst,
            final int trailingLast,
            final int landingFirst,
            final int landingLast,
            final int scrollDirection) {
        final boolean validVisible = isValidRange(visibleFirst, visibleLast);
        final boolean validDisplay = isValidRange(displayFirst, displayLast);
        final boolean validPreload = isValidRange(preloadFirst, preloadLast);
        final boolean validTrailing = isValidRange(trailingFirst, trailingLast);
        final boolean validLanding = isValidRange(landingFirst, landingLast);
        mVisibleFirst = validVisible ? visibleFirst : EMPTY_POSITION;
        mVisibleLast = validVisible ? visibleLast : EMPTY_POSITION;
        mDisplayFirst = validDisplay ? displayFirst : EMPTY_POSITION;
        mDisplayLast = validDisplay ? displayLast : EMPTY_POSITION;
        mPreloadFirst = validPreload ? preloadFirst : EMPTY_POSITION;
        mPreloadLast = validPreload ? preloadLast : EMPTY_POSITION;
        mTrailingFirst = validTrailing ? trailingFirst : EMPTY_POSITION;
        mTrailingLast = validTrailing ? trailingLast : EMPTY_POSITION;
        mLandingFirst = validLanding ? landingFirst : EMPTY_POSITION;
        mLandingLast = validLanding ? landingLast : EMPTY_POSITION;
        mScrollDirection = Integer.signum(scrollDirection);
    }

    static boolean isValidRange(final int first, final int last) {
        return first >= 0 && last >= first;
    }

    /**
     * Zero-allocation comparison against normalized range bounds used to suppress duplicate
     * emissions on steady frames.
     *
     * @param visibleFirst normalized first visible position or {@code -1}
     * @param visibleLast normalized last visible position or {@code -1}
     * @param displayFirst normalized first display-tier position or {@code -1}
     * @param displayLast normalized last display-tier position or {@code -1}
     * @param preloadFirst normalized first preload-tier position or {@code -1}
     * @param preloadLast normalized last preload-tier position or {@code -1}
     * @param trailingFirst normalized first trailing-tier position or {@code -1}
     * @param trailingLast normalized last trailing-tier position or {@code -1}
     * @param landingFirst normalized first landing-zone position or {@code -1}
     * @param landingLast normalized last landing-zone position or {@code -1}
     * @param scrollDirection normalized scroll direction ({@code -1}, {@code 0}, or {@code +1})
     * @return {@code true} if every field matches exactly
     */
    public boolean matches(
            final int visibleFirst,
            final int visibleLast,
            final int displayFirst,
            final int displayLast,
            final int preloadFirst,
            final int preloadLast,
            final int trailingFirst,
            final int trailingLast,
            final int landingFirst,
            final int landingLast,
            final int scrollDirection) {
        return mVisibleFirst == visibleFirst
                && mVisibleLast == visibleLast
                && mDisplayFirst == displayFirst
                && mDisplayLast == displayLast
                && mPreloadFirst == preloadFirst
                && mPreloadLast == preloadLast
                && mTrailingFirst == trailingFirst
                && mTrailingLast == trailingLast
                && mLandingFirst == landingFirst
                && mLandingLast == landingLast
                && mScrollDirection == Integer.signum(scrollDirection);
    }

    /**
     * Returns the first visible adapter position, or {@code -1} when empty.
     *
     * @return first visible position or {@code -1}
     */
    public int getVisibleFirst() {
        return mVisibleFirst;
    }

    /**
     * Returns the last visible adapter position, or {@code -1} when empty.
     *
     * @return last visible position or {@code -1}
     */
    public int getVisibleLast() {
        return mVisibleLast;
    }

    /**
     * Returns the first adapter position in the leading {@link WorkingRangeTier#DISPLAY} range, or
     * {@code -1} when empty.
     *
     * @return first display-range position or {@code -1}
     */
    public int getDisplayFirst() {
        return mDisplayFirst;
    }

    /**
     * Returns the last adapter position in the leading {@link WorkingRangeTier#DISPLAY} range, or
     * {@code -1} when empty.
     *
     * @return last display-range position or {@code -1}
     */
    public int getDisplayLast() {
        return mDisplayLast;
    }

    /**
     * Returns the first adapter position in the leading {@link WorkingRangeTier#PRELOAD} range, or
     * {@code -1} when empty.
     *
     * @return first preload-range position or {@code -1}
     */
    public int getPreloadFirst() {
        return mPreloadFirst;
    }

    /**
     * Returns the last adapter position in the leading {@link WorkingRangeTier#PRELOAD} range, or
     * {@code -1} when empty.
     *
     * @return last preload-range position or {@code -1}
     */
    public int getPreloadLast() {
        return mPreloadLast;
    }

    /**
     * Returns the first adapter position in the {@link WorkingRangeTier#TRAILING} retention range,
     * or {@code -1} when empty.
     *
     * @return first trailing-range position or {@code -1}
     */
    public int getTrailingFirst() {
        return mTrailingFirst;
    }

    /**
     * Returns the last adapter position in the {@link WorkingRangeTier#TRAILING} retention range,
     * or {@code -1} when empty.
     *
     * @return last trailing-range position or {@code -1}
     */
    public int getTrailingLast() {
        return mTrailingLast;
    }

    /**
     * Returns the first adapter position in the predicted fling landing zone, or {@code -1} when no
     * landing zone is active.
     *
     * @return first landing-zone position or {@code -1}
     */
    public int getLandingFirst() {
        return mLandingFirst;
    }

    /**
     * Returns the last adapter position in the predicted fling landing zone, or {@code -1} when no
     * landing zone is active.
     *
     * @return last landing-zone position or {@code -1}
     */
    public int getLandingLast() {
        return mLandingLast;
    }

    /**
     * Returns the scroll direction in adapter-index order: {@code +1} toward higher positions,
     * {@code -1} toward lower positions, or {@code 0} when stationary.
     *
     * @return {@code -1}, {@code 0}, or {@code +1}
     */
    public int getScrollDirection() {
        return mScrollDirection;
    }

    /**
     * Returns {@code true} when all visible, speculative, and landing ranges are empty.
     *
     * @return {@code true} if no range contains any adapter position
     */
    public boolean isEmpty() {
        return mVisibleFirst == EMPTY_POSITION
                && mDisplayFirst == EMPTY_POSITION
                && mPreloadFirst == EMPTY_POSITION
                && mTrailingFirst == EMPTY_POSITION
                && mLandingFirst == EMPTY_POSITION;
    }

    /**
     * Returns whether {@code position} lies within the inclusive range for {@code tier}.
     *
     * @param position adapter position to test
     * @param tier speculative working-range tier
     * @return {@code true} when {@code position} is inside the tier's inclusive range
     */
    public boolean contains(final int position, @NonNull final WorkingRangeTier tier) {
        Objects.requireNonNull(tier, "tier");
        if (position < 0) {
            return false;
        }
        switch (tier) {
            case PRELOAD:
                return mPreloadFirst != EMPTY_POSITION
                        && position >= mPreloadFirst
                        && position <= mPreloadLast;
            case DISPLAY:
                return mDisplayFirst != EMPTY_POSITION
                        && position >= mDisplayFirst
                        && position <= mDisplayLast;
            case TRAILING:
                return mTrailingFirst != EMPTY_POSITION
                        && position >= mTrailingFirst
                        && position <= mTrailingLast;
            default:
                return false;
        }
    }

    @Override
    public boolean equals(final Object value) {
        if (this == value) {
            return true;
        }
        if (!(value instanceof WorkingRangeSnapshot)) {
            return false;
        }
        final WorkingRangeSnapshot other = (WorkingRangeSnapshot) value;
        return matches(
                other.mVisibleFirst,
                other.mVisibleLast,
                other.mDisplayFirst,
                other.mDisplayLast,
                other.mPreloadFirst,
                other.mPreloadLast,
                other.mTrailingFirst,
                other.mTrailingLast,
                other.mLandingFirst,
                other.mLandingLast,
                other.mScrollDirection);
    }

    @Override
    public int hashCode() {
        int result = mVisibleFirst;
        result = 31 * result + mVisibleLast;
        result = 31 * result + mDisplayFirst;
        result = 31 * result + mDisplayLast;
        result = 31 * result + mPreloadFirst;
        result = 31 * result + mPreloadLast;
        result = 31 * result + mTrailingFirst;
        result = 31 * result + mTrailingLast;
        result = 31 * result + mLandingFirst;
        result = 31 * result + mLandingLast;
        result = 31 * result + mScrollDirection;
        return result;
    }

    @NonNull
    @Override
    public String toString() {
        return "WorkingRangeSnapshot{visible=["
                + mVisibleFirst
                + ".."
                + mVisibleLast
                + "], display=["
                + mDisplayFirst
                + ".."
                + mDisplayLast
                + "], preload=["
                + mPreloadFirst
                + ".."
                + mPreloadLast
                + "], trailing=["
                + mTrailingFirst
                + ".."
                + mTrailingLast
                + "], landing=["
                + mLandingFirst
                + ".."
                + mLandingLast
                + "], direction="
                + mScrollDirection
                + '}';
    }
}
