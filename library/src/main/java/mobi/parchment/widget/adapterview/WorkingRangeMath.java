// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Pure-JVM, zero-allocation concentric working-range geometry, thermal horizon scaling, circular
 * segment wrap math, and range-diff iteration.
 */
final class WorkingRangeMath {
    static final int EMPTY = WorkingRangeSnapshot.EMPTY_POSITION;

    static final float MODERATE_MAX_PRELOAD_SCREENS = 1.0f;
    static final float MODERATE_MAX_DISPLAY_SCREENS = 0.5f;
    static final float MODERATE_MAX_TRAILING_SCREENS = WorkingRangeSpec.DEFAULT_TRAILING_SCREENS;

    static final int TIER_PRELOAD = 0;
    static final int TIER_DISPLAY = 1;
    static final int TIER_TRAILING = 2;

    /** Callback invoked per adapter position entering or exiting a tier range. */
    interface DiffConsumer {
        boolean onPosition(int position, int tier, boolean entering);
    }

    /** Mutable zero-allocation container holding normalized primary and circular-wrap bounds. */
    static final class Bounds {
        int mVisibleFirst;
        int mVisibleLast;
        int mVisibleWrapFirst;
        int mVisibleWrapLast;
        int mDisplayFirst;
        int mDisplayLast;
        int mDisplayWrapFirst;
        int mDisplayWrapLast;
        int mPreloadFirst;
        int mPreloadLast;
        int mPreloadWrapFirst;
        int mPreloadWrapLast;
        int mTrailingFirst;
        int mTrailingLast;
        int mTrailingWrapFirst;
        int mTrailingWrapLast;
        int mLandingFirst;
        int mLandingLast;
        int mLandingWrapFirst;
        int mLandingWrapLast;
        int mScrollDirection;

        Bounds() {
            clear();
        }

        void clear() {
            mVisibleFirst = EMPTY;
            mVisibleLast = EMPTY;
            mVisibleWrapFirst = EMPTY;
            mVisibleWrapLast = EMPTY;
            mDisplayFirst = EMPTY;
            mDisplayLast = EMPTY;
            mDisplayWrapFirst = EMPTY;
            mDisplayWrapLast = EMPTY;
            mPreloadFirst = EMPTY;
            mPreloadLast = EMPTY;
            mPreloadWrapFirst = EMPTY;
            mPreloadWrapLast = EMPTY;
            mTrailingFirst = EMPTY;
            mTrailingLast = EMPTY;
            mTrailingWrapFirst = EMPTY;
            mTrailingWrapLast = EMPTY;
            mLandingFirst = EMPTY;
            mLandingLast = EMPTY;
            mLandingWrapFirst = EMPTY;
            mLandingWrapLast = EMPTY;
            mScrollDirection = 0;
        }

        /** A passive scene publishes only primary intervals, never a second segment. */
        void setPrimaryRanges(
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
            final boolean validVis = isValidRange(visibleFirst, visibleLast);
            final boolean validDisp = isValidRange(displayFirst, displayLast);
            final boolean validPre = isValidRange(preloadFirst, preloadLast);
            final boolean validTrail = isValidRange(trailingFirst, trailingLast);
            final boolean validLand = isValidRange(landingFirst, landingLast);

            mVisibleFirst = validVis ? visibleFirst : EMPTY;
            mVisibleLast = validVis ? visibleLast : EMPTY;
            mVisibleWrapFirst = EMPTY;
            mVisibleWrapLast = EMPTY;
            mDisplayFirst = validDisp ? displayFirst : EMPTY;
            mDisplayLast = validDisp ? displayLast : EMPTY;
            mDisplayWrapFirst = EMPTY;
            mDisplayWrapLast = EMPTY;
            mPreloadFirst = validPre ? preloadFirst : EMPTY;
            mPreloadLast = validPre ? preloadLast : EMPTY;
            mPreloadWrapFirst = EMPTY;
            mPreloadWrapLast = EMPTY;
            mTrailingFirst = validTrail ? trailingFirst : EMPTY;
            mTrailingLast = validTrail ? trailingLast : EMPTY;
            mTrailingWrapFirst = EMPTY;
            mTrailingWrapLast = EMPTY;
            mLandingFirst = validLand ? landingFirst : EMPTY;
            mLandingLast = validLand ? landingLast : EMPTY;
            mLandingWrapFirst = EMPTY;
            mLandingWrapLast = EMPTY;
            mScrollDirection = Integer.signum(scrollDirection);
        }

        boolean isEmpty() {
            return mVisibleFirst == EMPTY
                    && mDisplayFirst == EMPTY
                    && mPreloadFirst == EMPTY
                    && mTrailingFirst == EMPTY
                    && mLandingFirst == EMPTY;
        }

        boolean matchesEmptySnapshot() {
            // Each pair is normalized, so an empty first implies an empty last.
            return isEmpty() && mScrollDirection == 0;
        }

        boolean primaryMatches(final Bounds other) {
            return mVisibleFirst == other.mVisibleFirst
                    && mVisibleLast == other.mVisibleLast
                    && mDisplayFirst == other.mDisplayFirst
                    && mDisplayLast == other.mDisplayLast
                    && mPreloadFirst == other.mPreloadFirst
                    && mPreloadLast == other.mPreloadLast
                    && mTrailingFirst == other.mTrailingFirst
                    && mTrailingLast == other.mTrailingLast
                    && mLandingFirst == other.mLandingFirst
                    && mLandingLast == other.mLandingLast
                    && mScrollDirection == other.mScrollDirection;
        }

        boolean wrapMatches(final Bounds other) {
            return mVisibleWrapFirst == other.mVisibleWrapFirst
                    && mVisibleWrapLast == other.mVisibleWrapLast
                    && mDisplayWrapFirst == other.mDisplayWrapFirst
                    && mDisplayWrapLast == other.mDisplayWrapLast
                    && mPreloadWrapFirst == other.mPreloadWrapFirst
                    && mPreloadWrapLast == other.mPreloadWrapLast
                    && mTrailingWrapFirst == other.mTrailingWrapFirst
                    && mTrailingWrapLast == other.mTrailingWrapLast
                    && mLandingWrapFirst == other.mLandingWrapFirst
                    && mLandingWrapLast == other.mLandingWrapLast;
        }

        boolean containsVisible(final int position) {
            return containsInSegments(
                    position, mVisibleFirst, mVisibleLast, mVisibleWrapFirst, mVisibleWrapLast);
        }

        boolean containsLanding(final int position) {
            return containsInSegments(
                    position, mLandingFirst, mLandingLast, mLandingWrapFirst, mLandingWrapLast);
        }

        boolean containsTier(final int position, final int tier) {
            switch (tier) {
                case TIER_PRELOAD:
                    return containsInSegments(
                            position,
                            mPreloadFirst,
                            mPreloadLast,
                            mPreloadWrapFirst,
                            mPreloadWrapLast);
                case TIER_DISPLAY:
                    return containsInSegments(
                            position,
                            mDisplayFirst,
                            mDisplayLast,
                            mDisplayWrapFirst,
                            mDisplayWrapLast);
                case TIER_TRAILING:
                    return containsInSegments(
                            position,
                            mTrailingFirst,
                            mTrailingLast,
                            mTrailingWrapFirst,
                            mTrailingWrapLast);
                default:
                    return false;
            }
        }

        boolean containsAnyWorkingPosition(final int position) {
            return containsVisible(position)
                    || containsTier(position, TIER_DISPLAY)
                    || containsTier(position, TIER_PRELOAD)
                    || containsTier(position, TIER_TRAILING)
                    || containsLanding(position);
        }
    }

    private WorkingRangeMath() {}

    static boolean isValidRange(final int first, final int last) {
        return first >= 0 && last >= first;
    }

    static boolean containsInSegments(
            final int position,
            final int first1,
            final int last1,
            final int first2,
            final int last2) {
        if (position < 0) {
            return false;
        }
        return (first1 != EMPTY && position >= first1 && position <= last1)
                || (first2 != EMPTY && position >= first2 && position <= last2);
    }

    static float effectivePreloadScreens(final WorkingRangeSpec spec, final int thermalTier) {
        final float configured = spec.getPreloadLeadingScreens();
        if (thermalTier == ThermalPolicyMachine.TIER_SEVERE) {
            return 0f;
        }
        if (thermalTier == ThermalPolicyMachine.TIER_MODERATE) {
            return Math.min(configured, MODERATE_MAX_PRELOAD_SCREENS);
        }
        return configured;
    }

    static float effectiveDisplayScreens(final WorkingRangeSpec spec, final int thermalTier) {
        final float configured = spec.getDisplayLeadingScreens();
        if (thermalTier == ThermalPolicyMachine.TIER_SEVERE) {
            return 0f;
        }
        if (thermalTier == ThermalPolicyMachine.TIER_MODERATE) {
            return Math.min(configured, MODERATE_MAX_DISPLAY_SCREENS);
        }
        return configured;
    }

    static float effectiveTrailingScreens(final WorkingRangeSpec spec, final int thermalTier) {
        final float configured = spec.getTrailingScreens();
        if (thermalTier == ThermalPolicyMachine.TIER_SEVERE) {
            return 0f;
        }
        if (thermalTier == ThermalPolicyMachine.TIER_MODERATE) {
            return Math.min(configured, MODERATE_MAX_TRAILING_SCREENS);
        }
        return configured;
    }

    /**
     * Computes concentric working-range bounds into {@code out} using zero heap allocations.
     *
     * @param rangeScratch caller-owned 4-element scratch buffer
     */
    static void computeBounds(
            final WorkingRangeSpec spec,
            final int thermalTier,
            final int visibleFirst,
            final int visibleLast,
            final int itemCount,
            final int viewportExtentPx,
            final int averageItemExtentPx,
            final int scrollDirection,
            final int landingFirst,
            final int landingLast,
            final boolean circular,
            final int[] rangeScratch,
            final Bounds out) {
        if (itemCount <= 0
                || visibleFirst < 0
                || visibleLast < 0
                || visibleFirst >= itemCount
                || (!circular && visibleFirst > visibleLast)) {
            out.clear();
            return;
        }
        final int last = Math.min(itemCount - 1, visibleLast);
        final boolean wrapped = visibleFirst > last;
        final int visibleCount =
                wrapped ? (itemCount - visibleFirst) + (last + 1) : last - visibleFirst + 1;
        out.mVisibleFirst = visibleFirst;
        out.mVisibleLast = wrapped ? itemCount - 1 : last;
        out.mVisibleWrapFirst = wrapped ? 0 : EMPTY;
        out.mVisibleWrapLast = wrapped ? last : EMPTY;
        out.mScrollDirection = Integer.signum(scrollDirection);
        final boolean forward = scrollDirection >= 0;

        final int displayItems =
                itemsForScreens(
                        effectiveDisplayScreens(spec, thermalTier),
                        viewportExtentPx,
                        averageItemExtentPx,
                        visibleCount,
                        itemCount);
        computeRange(displayItems, visibleFirst, last, itemCount, circular, forward, rangeScratch);
        out.mDisplayFirst = rangeScratch[0];
        out.mDisplayLast = rangeScratch[1];
        out.mDisplayWrapFirst = rangeScratch[2];
        out.mDisplayWrapLast = rangeScratch[3];

        final int preloadItems =
                itemsForScreens(
                        effectivePreloadScreens(spec, thermalTier),
                        viewportExtentPx,
                        averageItemExtentPx,
                        visibleCount,
                        itemCount);
        computeRange(preloadItems, visibleFirst, last, itemCount, circular, forward, rangeScratch);
        out.mPreloadFirst = rangeScratch[0];
        out.mPreloadLast = rangeScratch[1];
        out.mPreloadWrapFirst = rangeScratch[2];
        out.mPreloadWrapLast = rangeScratch[3];

        final int trailingItems =
                itemsForScreens(
                        effectiveTrailingScreens(spec, thermalTier),
                        viewportExtentPx,
                        averageItemExtentPx,
                        visibleCount,
                        itemCount);
        computeRange(
                trailingItems, visibleFirst, last, itemCount, circular, !forward, rangeScratch);
        out.mTrailingFirst = rangeScratch[0];
        out.mTrailingLast = rangeScratch[1];
        out.mTrailingWrapFirst = rangeScratch[2];
        out.mTrailingWrapLast = rangeScratch[3];

        final boolean validLanding =
                thermalTier != ThermalPolicyMachine.TIER_SEVERE
                        && landingFirst >= 0
                        && landingFirst < itemCount
                        && landingLast >= 0
                        && (circular || landingFirst <= landingLast);
        final boolean wrappedLanding = validLanding && landingFirst > landingLast;
        out.mLandingFirst = validLanding ? landingFirst : EMPTY;
        out.mLandingLast =
                validLanding
                        ? (wrappedLanding ? itemCount - 1 : Math.min(itemCount - 1, landingLast))
                        : EMPTY;
        out.mLandingWrapFirst = wrappedLanding ? 0 : EMPTY;
        out.mLandingWrapLast = wrappedLanding ? landingLast : EMPTY;
    }

    /** Walk from one visible edge, stopping before the other even for a full-cycle horizon. */
    private static void computeRange(
            final int count,
            final int first,
            final int last,
            final int itemCount,
            final boolean circular,
            final boolean forward,
            final int[] out) {
        // A wrapped viewport leaves just the gap between its two visible segments.
        final boolean wrapped = first > last;
        final int remainingAtEnd = itemCount - 1 - last;
        final int available = wrapped ? first - last - 1 : (forward ? remainingAtEnd : first);
        final int take = Math.min(count, available);
        final int acrossSeam =
                circular && !wrapped ? Math.min(count - take, forward ? first : remainingAtEnd) : 0;
        out[0] = take > 0 ? (forward ? last + 1 : first - take) : EMPTY;
        out[1] = take > 0 ? (forward ? last + take : first - 1) : EMPTY;
        out[2] = EMPTY;
        out[3] = EMPTY;
        if (acrossSeam > 0) {
            // At an exact seam the first item across it starts the primary segment.
            final int start = take == 0 ? 0 : 2;
            out[start] = forward ? 0 : itemCount - acrossSeam;
            out[start + 1] = forward ? acrossSeam - 1 : itemCount - 1;
        }
    }

    static boolean dispatchTierDiff(
            final DiffConsumer consumer,
            final int tier,
            final int src1First,
            final int src1Last,
            final int src2First,
            final int src2Last,
            final int ex1First,
            final int ex1Last,
            final int ex2First,
            final int ex2Last,
            final boolean entering) {
        if (src1First != EMPTY && src1Last >= src1First) {
            if (!dispatchRangeExcludingTwo(
                    consumer, tier, src1First, src1Last, ex1First, ex1Last, ex2First, ex2Last,
                    entering)) {
                return false;
            }
        }
        if (src2First != EMPTY && src2Last >= src2First) {
            return dispatchRangeExcludingTwo(
                    consumer, tier, src2First, src2Last, ex1First, ex1Last, ex2First, ex2Last,
                    entering);
        }
        return true;
    }

    private static boolean dispatchRangeExcludingTwo(
            final DiffConsumer consumer,
            final int tier,
            final int start,
            final int end,
            final int ex1First,
            final int ex1Last,
            final int ex2First,
            final int ex2Last,
            final boolean entering) {
        if (ex1First == EMPTY || ex1Last < ex1First || ex1Last < start || ex1First > end) {
            return dispatchRangeExcludingOne(
                    consumer, tier, start, end, ex2First, ex2Last, entering);
        }
        if (start < ex1First) {
            if (!dispatchRangeExcludingOne(
                    consumer, tier, start, ex1First - 1, ex2First, ex2Last, entering)) {
                return false;
            }
        }
        if (ex1Last < end) {
            return dispatchRangeExcludingOne(
                    consumer, tier, ex1Last + 1, end, ex2First, ex2Last, entering);
        }
        return true;
    }

    private static boolean dispatchRangeExcludingOne(
            final DiffConsumer consumer,
            final int tier,
            final int start,
            final int end,
            final int exFirst,
            final int exLast,
            final boolean entering) {
        if (exFirst == EMPTY || exLast < exFirst || exLast < start || exFirst > end) {
            return dispatchContiguous(consumer, tier, start, end, entering);
        }
        if (start < exFirst && !dispatchContiguous(consumer, tier, start, exFirst - 1, entering)) {
            return false;
        }
        if (exLast < end) {
            return dispatchContiguous(consumer, tier, exLast + 1, end, entering);
        }
        return true;
    }

    private static boolean dispatchContiguous(
            final DiffConsumer consumer,
            final int tier,
            final int start,
            final int end,
            final boolean entering) {
        for (int pos = start; pos <= end; pos++) {
            if (!consumer.onPosition(pos, tier, entering)) {
                return false;
            }
            if (pos == end) break;
        }
        return true;
    }

    static int itemsForScreens(
            final float screens,
            final int viewportExtentPx,
            final int averageItemExtentPx,
            final int visibleCount,
            final int itemCount) {
        if (screens <= 0f || itemCount <= 0) {
            return 0;
        }
        final double itemsPerScreen;
        if (viewportExtentPx > 0 && averageItemExtentPx > 0) {
            itemsPerScreen = (double) viewportExtentPx / (double) averageItemExtentPx;
        } else if (visibleCount > 0) {
            itemsPerScreen = visibleCount;
        } else {
            return 0;
        }
        final double exact = screens * itemsPerScreen;
        if (exact <= 0.0 || Double.isNaN(exact) || Double.isInfinite(exact)) {
            return 0;
        }
        if (exact >= itemCount) {
            return itemCount;
        }
        // Neutralize IEEE-754 float widening overshoot (e.g., (double) 0.4f * 5.0 = 2.0000000298).
        return (int) Math.ceil(Math.max(0.0, exact - 1e-5));
    }
}
