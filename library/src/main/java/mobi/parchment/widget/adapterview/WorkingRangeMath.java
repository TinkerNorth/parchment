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
        int mVisibleFirst = EMPTY;
        int mVisibleLast = EMPTY;
        int mVisibleWrapFirst = EMPTY;
        int mVisibleWrapLast = EMPTY;
        int mDisplayFirst = EMPTY;
        int mDisplayLast = EMPTY;
        int mDisplayWrapFirst = EMPTY;
        int mDisplayWrapLast = EMPTY;
        int mPreloadFirst = EMPTY;
        int mPreloadLast = EMPTY;
        int mPreloadWrapFirst = EMPTY;
        int mPreloadWrapLast = EMPTY;
        int mTrailingFirst = EMPTY;
        int mTrailingLast = EMPTY;
        int mTrailingWrapFirst = EMPTY;
        int mTrailingWrapLast = EMPTY;
        int mLandingFirst = EMPTY;
        int mLandingLast = EMPTY;
        int mLandingWrapFirst = EMPTY;
        int mLandingWrapLast = EMPTY;
        int mScrollDirection;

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

        void copyFrom(final Bounds other) {
            mVisibleFirst = other.mVisibleFirst;
            mVisibleLast = other.mVisibleLast;
            mVisibleWrapFirst = other.mVisibleWrapFirst;
            mVisibleWrapLast = other.mVisibleWrapLast;
            mDisplayFirst = other.mDisplayFirst;
            mDisplayLast = other.mDisplayLast;
            mDisplayWrapFirst = other.mDisplayWrapFirst;
            mDisplayWrapLast = other.mDisplayWrapLast;
            mPreloadFirst = other.mPreloadFirst;
            mPreloadLast = other.mPreloadLast;
            mPreloadWrapFirst = other.mPreloadWrapFirst;
            mPreloadWrapLast = other.mPreloadWrapLast;
            mTrailingFirst = other.mTrailingFirst;
            mTrailingLast = other.mTrailingLast;
            mTrailingWrapFirst = other.mTrailingWrapFirst;
            mTrailingWrapLast = other.mTrailingWrapLast;
            mLandingFirst = other.mLandingFirst;
            mLandingLast = other.mLandingLast;
            mLandingWrapFirst = other.mLandingWrapFirst;
            mLandingWrapLast = other.mLandingWrapLast;
            mScrollDirection = other.mScrollDirection;
        }

        void setNormalized(
                final int visibleFirst,
                final int visibleLast,
                final int visibleWrapFirst,
                final int visibleWrapLast,
                final int displayFirst,
                final int displayLast,
                final int displayWrapFirst,
                final int displayWrapLast,
                final int preloadFirst,
                final int preloadLast,
                final int preloadWrapFirst,
                final int preloadWrapLast,
                final int trailingFirst,
                final int trailingLast,
                final int trailingWrapFirst,
                final int trailingWrapLast,
                final int landingFirst,
                final int landingLast,
                final int landingWrapFirst,
                final int landingWrapLast,
                final int scrollDirection) {
            final boolean validVis = isValidRange(visibleFirst, visibleLast);
            final boolean validVisWrap = isValidRange(visibleWrapFirst, visibleWrapLast);
            final boolean validDisp = isValidRange(displayFirst, displayLast);
            final boolean validDispWrap = isValidRange(displayWrapFirst, displayWrapLast);
            final boolean validPre = isValidRange(preloadFirst, preloadLast);
            final boolean validPreWrap = isValidRange(preloadWrapFirst, preloadWrapLast);
            final boolean validTrail = isValidRange(trailingFirst, trailingLast);
            final boolean validTrailWrap = isValidRange(trailingWrapFirst, trailingWrapLast);
            final boolean validLand = isValidRange(landingFirst, landingLast);
            final boolean validLandWrap = isValidRange(landingWrapFirst, landingWrapLast);

            mVisibleFirst = validVis ? visibleFirst : EMPTY;
            mVisibleLast = validVis ? visibleLast : EMPTY;
            mVisibleWrapFirst = validVisWrap ? visibleWrapFirst : EMPTY;
            mVisibleWrapLast = validVisWrap ? visibleWrapLast : EMPTY;
            mDisplayFirst = validDisp ? displayFirst : EMPTY;
            mDisplayLast = validDisp ? displayLast : EMPTY;
            mDisplayWrapFirst = validDispWrap ? displayWrapFirst : EMPTY;
            mDisplayWrapLast = validDispWrap ? displayWrapLast : EMPTY;
            mPreloadFirst = validPre ? preloadFirst : EMPTY;
            mPreloadLast = validPre ? preloadLast : EMPTY;
            mPreloadWrapFirst = validPreWrap ? preloadWrapFirst : EMPTY;
            mPreloadWrapLast = validPreWrap ? preloadWrapLast : EMPTY;
            mTrailingFirst = validTrail ? trailingFirst : EMPTY;
            mTrailingLast = validTrail ? trailingLast : EMPTY;
            mTrailingWrapFirst = validTrailWrap ? trailingWrapFirst : EMPTY;
            mTrailingWrapLast = validTrailWrap ? trailingWrapLast : EMPTY;
            mLandingFirst = validLand ? landingFirst : EMPTY;
            mLandingLast = validLand ? landingLast : EMPTY;
            mLandingWrapFirst = validLandWrap ? landingWrapFirst : EMPTY;
            mLandingWrapLast = validLandWrap ? landingWrapLast : EMPTY;
            mScrollDirection = Integer.signum(scrollDirection);
        }

        boolean isEmpty() {
            return mVisibleFirst == EMPTY
                    && mDisplayFirst == EMPTY
                    && mPreloadFirst == EMPTY
                    && mTrailingFirst == EMPTY
                    && mLandingFirst == EMPTY;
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

        boolean matches(final Bounds other) {
            return primaryMatches(other)
                    && mVisibleWrapFirst == other.mVisibleWrapFirst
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
        if (itemCount <= 0 || visibleFirst < 0 || visibleLast < 0 || visibleFirst >= itemCount) {
            out.clear();
            return;
        }
        final int rawVisFirst = visibleFirst;
        final int rawVisLast = Math.min(itemCount - 1, visibleLast);
        if (!circular && rawVisLast < rawVisFirst) {
            out.clear();
            return;
        }

        final boolean wrappedVisible = circular && rawVisFirst > rawVisLast;
        final int visFirst = rawVisFirst;
        final int visLast = wrappedVisible ? itemCount - 1 : rawVisLast;
        final int visWrapFirst = wrappedVisible ? 0 : EMPTY;
        final int visWrapLast = wrappedVisible ? rawVisLast : EMPTY;
        final int visibleCount =
                wrappedVisible
                        ? (itemCount - rawVisFirst) + (rawVisLast + 1)
                        : (rawVisLast - rawVisFirst + 1);
        final int dir = Integer.signum(scrollDirection);
        final boolean leadingForward = dir >= 0;

        final int displayItems =
                itemsForScreens(
                        effectiveDisplayScreens(spec, thermalTier),
                        viewportExtentPx,
                        averageItemExtentPx,
                        visibleCount,
                        itemCount);
        final int preloadItems =
                itemsForScreens(
                        effectivePreloadScreens(spec, thermalTier),
                        viewportExtentPx,
                        averageItemExtentPx,
                        visibleCount,
                        itemCount);
        final int trailingItems =
                itemsForScreens(
                        effectiveTrailingScreens(spec, thermalTier),
                        viewportExtentPx,
                        averageItemExtentPx,
                        visibleCount,
                        itemCount);

        final int displayFirst;
        final int displayLast;
        final int displayWrapFirst;
        final int displayWrapLast;
        final int preloadFirst;
        final int preloadLast;
        final int preloadWrapFirst;
        final int preloadWrapLast;
        final int trailingFirst;
        final int trailingLast;
        final int trailingWrapFirst;
        final int trailingWrapLast;

        if (wrappedVisible) {
            displayWrapFirst = EMPTY;
            displayWrapLast = EMPTY;
            preloadWrapFirst = EMPTY;
            preloadWrapLast = EMPTY;
            trailingWrapFirst = EMPTY;
            trailingWrapLast = EMPTY;
            final int gapFirst = rawVisLast + 1;
            final int gapLast = rawVisFirst - 1;
            if (gapFirst <= gapLast) {
                if (leadingForward) {
                    if (displayItems > 0) {
                        displayFirst = gapFirst;
                        displayLast =
                                (int) Math.min((long) gapLast, (long) gapFirst + displayItems - 1L);
                    } else {
                        displayFirst = EMPTY;
                        displayLast = EMPTY;
                    }
                    if (preloadItems > 0) {
                        preloadFirst = gapFirst;
                        preloadLast =
                                (int) Math.min((long) gapLast, (long) gapFirst + preloadItems - 1L);
                    } else {
                        preloadFirst = EMPTY;
                        preloadLast = EMPTY;
                    }
                    if (trailingItems > 0) {
                        trailingLast = gapLast;
                        trailingFirst =
                                (int)
                                        Math.max(
                                                (long) gapFirst,
                                                (long) gapLast - trailingItems + 1L);
                    } else {
                        trailingFirst = EMPTY;
                        trailingLast = EMPTY;
                    }
                } else {
                    if (displayItems > 0) {
                        displayLast = gapLast;
                        displayFirst =
                                (int) Math.max((long) gapFirst, (long) gapLast - displayItems + 1L);
                    } else {
                        displayFirst = EMPTY;
                        displayLast = EMPTY;
                    }
                    if (preloadItems > 0) {
                        preloadLast = gapLast;
                        preloadFirst =
                                (int) Math.max((long) gapFirst, (long) gapLast - preloadItems + 1L);
                    } else {
                        preloadFirst = EMPTY;
                        preloadLast = EMPTY;
                    }
                    if (trailingItems > 0) {
                        trailingFirst = gapFirst;
                        trailingLast =
                                (int)
                                        Math.min(
                                                (long) gapLast,
                                                (long) gapFirst + trailingItems - 1L);
                    } else {
                        trailingFirst = EMPTY;
                        trailingLast = EMPTY;
                    }
                }
            } else {
                displayFirst = EMPTY;
                displayLast = EMPTY;
                preloadFirst = EMPTY;
                preloadLast = EMPTY;
                trailingFirst = EMPTY;
                trailingLast = EMPTY;
            }
        } else if (leadingForward) {
            computeForwardRange(
                    displayItems, rawVisFirst, rawVisLast, itemCount, circular, rangeScratch);
            displayFirst = rangeScratch[0];
            displayLast = rangeScratch[1];
            displayWrapFirst = rangeScratch[2];
            displayWrapLast = rangeScratch[3];

            computeForwardRange(
                    preloadItems, rawVisFirst, rawVisLast, itemCount, circular, rangeScratch);
            preloadFirst = rangeScratch[0];
            preloadLast = rangeScratch[1];
            preloadWrapFirst = rangeScratch[2];
            preloadWrapLast = rangeScratch[3];

            computeBackwardRange(
                    trailingItems, rawVisFirst, rawVisLast, itemCount, circular, rangeScratch);
            trailingFirst = rangeScratch[0];
            trailingLast = rangeScratch[1];
            trailingWrapFirst = rangeScratch[2];
            trailingWrapLast = rangeScratch[3];
        } else {
            computeBackwardRange(
                    displayItems, rawVisFirst, rawVisLast, itemCount, circular, rangeScratch);
            displayFirst = rangeScratch[0];
            displayLast = rangeScratch[1];
            displayWrapFirst = rangeScratch[2];
            displayWrapLast = rangeScratch[3];

            computeBackwardRange(
                    preloadItems, rawVisFirst, rawVisLast, itemCount, circular, rangeScratch);
            preloadFirst = rangeScratch[0];
            preloadLast = rangeScratch[1];
            preloadWrapFirst = rangeScratch[2];
            preloadWrapLast = rangeScratch[3];

            computeForwardRange(
                    trailingItems, rawVisFirst, rawVisLast, itemCount, circular, rangeScratch);
            trailingFirst = rangeScratch[0];
            trailingLast = rangeScratch[1];
            trailingWrapFirst = rangeScratch[2];
            trailingWrapLast = rangeScratch[3];
        }

        final int normLandingFirst;
        final int normLandingLast;
        final int normLandingWrapFirst;
        final int normLandingWrapLast;
        if (thermalTier != ThermalPolicyMachine.TIER_SEVERE
                && landingFirst >= 0
                && landingLast >= 0
                && landingFirst < itemCount) {
            final int clampedLandingLast = Math.min(itemCount - 1, landingLast);
            if (clampedLandingLast >= landingFirst) {
                normLandingFirst = landingFirst;
                normLandingLast = clampedLandingLast;
                normLandingWrapFirst = EMPTY;
                normLandingWrapLast = EMPTY;
            } else if (circular) {
                normLandingFirst = landingFirst;
                normLandingLast = itemCount - 1;
                normLandingWrapFirst = 0;
                normLandingWrapLast = clampedLandingLast;
            } else {
                normLandingFirst = EMPTY;
                normLandingLast = EMPTY;
                normLandingWrapFirst = EMPTY;
                normLandingWrapLast = EMPTY;
            }
        } else {
            normLandingFirst = EMPTY;
            normLandingLast = EMPTY;
            normLandingWrapFirst = EMPTY;
            normLandingWrapLast = EMPTY;
        }

        out.setNormalized(
                visFirst,
                visLast,
                visWrapFirst,
                visWrapLast,
                displayFirst,
                displayLast,
                displayWrapFirst,
                displayWrapLast,
                preloadFirst,
                preloadLast,
                preloadWrapFirst,
                preloadWrapLast,
                trailingFirst,
                trailingLast,
                trailingWrapFirst,
                trailingWrapLast,
                normLandingFirst,
                normLandingLast,
                normLandingWrapFirst,
                normLandingWrapLast,
                dir);
    }

    static void computeForwardRange(
            final int count,
            final int rawVisFirst,
            final int rawVisLast,
            final int itemCount,
            final boolean circular,
            final int[] out) {
        if (count <= 0) {
            out[0] = EMPTY;
            out[1] = EMPTY;
            out[2] = EMPTY;
            out[3] = EMPTY;
            return;
        }
        final int tailAvail = (itemCount - 1) - rawVisLast;
        final int headAvail = rawVisFirst;
        if (tailAvail > 0) {
            final int take1 = Math.min(tailAvail, count);
            out[0] = rawVisLast + 1;
            out[1] = rawVisLast + take1;
            final int remaining = count - take1;
            if (circular && remaining > 0 && headAvail > 0) {
                final int take2 = Math.min(headAvail, remaining);
                out[2] = 0;
                out[3] = take2 - 1;
            } else {
                out[2] = EMPTY;
                out[3] = EMPTY;
            }
        } else if (circular && headAvail > 0) {
            final int take1 = Math.min(headAvail, count);
            out[0] = 0;
            out[1] = take1 - 1;
            out[2] = EMPTY;
            out[3] = EMPTY;
        } else {
            out[0] = EMPTY;
            out[1] = EMPTY;
            out[2] = EMPTY;
            out[3] = EMPTY;
        }
    }

    static void computeBackwardRange(
            final int count,
            final int rawVisFirst,
            final int rawVisLast,
            final int itemCount,
            final boolean circular,
            final int[] out) {
        if (count <= 0) {
            out[0] = EMPTY;
            out[1] = EMPTY;
            out[2] = EMPTY;
            out[3] = EMPTY;
            return;
        }
        final int headAvail = rawVisFirst;
        final int tailAvail = (itemCount - 1) - rawVisLast;
        if (headAvail > 0) {
            final int take1 = Math.min(headAvail, count);
            out[1] = rawVisFirst - 1;
            out[0] = rawVisFirst - take1;
            final int remaining = count - take1;
            if (circular && remaining > 0 && tailAvail > 0) {
                final int take2 = Math.min(tailAvail, remaining);
                out[3] = itemCount - 1;
                out[2] = itemCount - take2;
            } else {
                out[2] = EMPTY;
                out[3] = EMPTY;
            }
        } else if (circular && tailAvail > 0) {
            final int take1 = Math.min(tailAvail, count);
            out[1] = itemCount - 1;
            out[0] = itemCount - take1;
            out[2] = EMPTY;
            out[3] = EMPTY;
        } else {
            out[0] = EMPTY;
            out[1] = EMPTY;
            out[2] = EMPTY;
            out[3] = EMPTY;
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
