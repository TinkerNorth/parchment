// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import java.util.Arrays;
import java.util.Objects;

/**
 * Zero-steady-state-allocation tracker managing concentric working-range bounds, thermal tier
 * scaling, and active {@link WorkingRangeSubscription} observers.
 */
final class WorkingRangeTracker {
    static final float MODERATE_MAX_PRELOAD_SCREENS = 1.0f;
    static final float MODERATE_MAX_DISPLAY_SCREENS = 0.5f;
    static final float MODERATE_MAX_TRAILING_SCREENS = WorkingRangeSpec.DEFAULT_TRAILING_SCREENS;

    private static final int EMPTY = WorkingRangeSnapshot.EMPTY_POSITION;
    private static final WorkingRangeSubscription[] EMPTY_SUBSCRIPTIONS =
            new WorkingRangeSubscription[0];

    private WorkingRangeSpec mSpec = WorkingRangeSpec.DEFAULT;
    private WorkingRangeSubscription[] mSubscriptions = EMPTY_SUBSCRIPTIONS;
    private WorkingRangeSnapshot mCurrentSnapshot = WorkingRangeSnapshot.EMPTY;
    private boolean mSnapshotDirty;

    private int mVisibleFirst = EMPTY;
    private int mVisibleLast = EMPTY;
    private int mVisibleWrapFirst = EMPTY;
    private int mVisibleWrapLast = EMPTY;
    private int mDisplayFirst = EMPTY;
    private int mDisplayLast = EMPTY;
    private int mDisplayWrapFirst = EMPTY;
    private int mDisplayWrapLast = EMPTY;
    private int mPreloadFirst = EMPTY;
    private int mPreloadLast = EMPTY;
    private int mPreloadWrapFirst = EMPTY;
    private int mPreloadWrapLast = EMPTY;
    private int mTrailingFirst = EMPTY;
    private int mTrailingLast = EMPTY;
    private int mTrailingWrapFirst = EMPTY;
    private int mTrailingWrapLast = EMPTY;
    private int mLandingFirst = EMPTY;
    private int mLandingLast = EMPTY;
    private int mLandingWrapFirst = EMPTY;
    private int mLandingWrapLast = EMPTY;
    private int mScrollDirection;
    private int mDispatchGeneration;
    private final int[] mRangeScratch = new int[4];

    WorkingRangeTracker() {}

    WorkingRangeTracker(final WorkingRangeSpec spec) {
        mSpec = Objects.requireNonNull(spec, "spec");
    }

    WorkingRangeSpec getSpec() {
        return mSpec;
    }

    void setSpec(final WorkingRangeSpec spec) {
        mSpec = Objects.requireNonNull(spec, "spec");
    }

    WorkingRangeSnapshot getCurrentSnapshot() {
        if (mSnapshotDirty) {
            mCurrentSnapshot = materializeSnapshot();
            mSnapshotDirty = false;
        }
        return mCurrentSnapshot;
    }

    WorkingRangeSnapshot peekCachedSnapshotForTest() {
        return mCurrentSnapshot;
    }

    boolean isEmpty() {
        return mVisibleFirst == EMPTY
                && mDisplayFirst == EMPTY
                && mPreloadFirst == EMPTY
                && mTrailingFirst == EMPTY
                && mLandingFirst == EMPTY;
    }

    private WorkingRangeSnapshot materializeSnapshot() {
        if (WorkingRangeSnapshot.EMPTY.matches(
                mVisibleFirst,
                mVisibleLast,
                mDisplayFirst,
                mDisplayLast,
                mPreloadFirst,
                mPreloadLast,
                mTrailingFirst,
                mTrailingLast,
                mLandingFirst,
                mLandingLast,
                mScrollDirection)) {
            return WorkingRangeSnapshot.EMPTY;
        }
        return new WorkingRangeSnapshot(
                mVisibleFirst,
                mVisibleLast,
                mDisplayFirst,
                mDisplayLast,
                mPreloadFirst,
                mPreloadLast,
                mTrailingFirst,
                mTrailingLast,
                mLandingFirst,
                mLandingLast,
                mScrollDirection);
    }

    boolean hasSubscribers() {
        return mSubscriptions.length > 0;
    }

    int subscriberCount() {
        return mSubscriptions.length;
    }

    int visibleFirst() {
        return mVisibleFirst;
    }

    int visibleLast() {
        return mVisibleLast;
    }

    int visibleWrapFirst() {
        return mVisibleWrapFirst;
    }

    int visibleWrapLast() {
        return mVisibleWrapLast;
    }

    int displayFirst() {
        return mDisplayFirst;
    }

    int displayLast() {
        return mDisplayLast;
    }

    int displayWrapFirst() {
        return mDisplayWrapFirst;
    }

    int displayWrapLast() {
        return mDisplayWrapLast;
    }

    int preloadFirst() {
        return mPreloadFirst;
    }

    int preloadLast() {
        return mPreloadLast;
    }

    int preloadWrapFirst() {
        return mPreloadWrapFirst;
    }

    int preloadWrapLast() {
        return mPreloadWrapLast;
    }

    int trailingFirst() {
        return mTrailingFirst;
    }

    int trailingLast() {
        return mTrailingLast;
    }

    int trailingWrapFirst() {
        return mTrailingWrapFirst;
    }

    int trailingWrapLast() {
        return mTrailingWrapLast;
    }

    int landingFirst() {
        return mLandingFirst;
    }

    int landingLast() {
        return mLandingLast;
    }

    int landingWrapFirst() {
        return mLandingWrapFirst;
    }

    int landingWrapLast() {
        return mLandingWrapLast;
    }

    int scrollDirection() {
        return mScrollDirection;
    }

    boolean containsVisible(final int position) {
        return containsInSegments(
                position, mVisibleFirst, mVisibleLast, mVisibleWrapFirst, mVisibleWrapLast);
    }

    boolean containsLanding(final int position) {
        return containsInSegments(
                position, mLandingFirst, mLandingLast, mLandingWrapFirst, mLandingWrapLast);
    }

    boolean containsAnyWorkingPosition(final int position) {
        return containsInSegments(
                        position, mVisibleFirst, mVisibleLast, mVisibleWrapFirst, mVisibleWrapLast)
                || containsInSegments(
                        position, mDisplayFirst, mDisplayLast, mDisplayWrapFirst, mDisplayWrapLast)
                || containsInSegments(
                        position, mPreloadFirst, mPreloadLast, mPreloadWrapFirst, mPreloadWrapLast)
                || containsInSegments(
                        position,
                        mTrailingFirst,
                        mTrailingLast,
                        mTrailingWrapFirst,
                        mTrailingWrapLast)
                || containsInSegments(
                        position, mLandingFirst, mLandingLast, mLandingWrapFirst, mLandingWrapLast);
    }

    boolean contains(final int position, final WorkingRangeTier tier) {
        Objects.requireNonNull(tier, "tier");
        switch (tier) {
            case PRELOAD:
                return containsInSegments(
                        position, mPreloadFirst, mPreloadLast, mPreloadWrapFirst, mPreloadWrapLast);
            case DISPLAY:
                return containsInSegments(
                        position, mDisplayFirst, mDisplayLast, mDisplayWrapFirst, mDisplayWrapLast);
            case TRAILING:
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

    private static boolean containsInSegments(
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

    WorkingRangeSubscription subscribe(final OnWorkingRangeListener listener) {
        Objects.requireNonNull(listener, "listener");
        final WorkingRangeSubscription subscription = new WorkingRangeSubscription(this, listener);
        final WorkingRangeSubscription[] current = mSubscriptions;
        final WorkingRangeSubscription[] next = Arrays.copyOf(current, current.length + 1);
        next[current.length] = subscription;
        mSubscriptions = next;
        return subscription;
    }

    void remove(final WorkingRangeSubscription subscription) {
        final WorkingRangeSubscription[] current = mSubscriptions;
        final int length = current.length;
        for (int i = 0; i < length; i++) {
            if (current[i] != subscription) {
                continue;
            }
            if (length == 1) {
                mSubscriptions = EMPTY_SUBSCRIPTIONS;
            } else {
                final WorkingRangeSubscription[] next = new WorkingRangeSubscription[length - 1];
                System.arraycopy(current, 0, next, 0, i);
                System.arraycopy(current, i + 1, next, i, length - 1 - i);
                mSubscriptions = next;
            }
            return;
        }
    }

    static float effectivePreloadScreens(
            final WorkingRangeSpec spec, final ThermalGovernor.Tier thermalTier) {
        final float configured = spec.getPreloadLeadingScreens();
        if (thermalTier == null) {
            return configured;
        }
        switch (thermalTier) {
            case SEVERE:
                return 0f;
            case MODERATE:
                return Math.min(configured, MODERATE_MAX_PRELOAD_SCREENS);
            case NOMINAL:
            default:
                return configured;
        }
    }

    static float effectiveDisplayScreens(
            final WorkingRangeSpec spec, final ThermalGovernor.Tier thermalTier) {
        final float configured = spec.getDisplayLeadingScreens();
        if (thermalTier == null) {
            return configured;
        }
        switch (thermalTier) {
            case SEVERE:
                return 0f;
            case MODERATE:
                return Math.min(configured, MODERATE_MAX_DISPLAY_SCREENS);
            case NOMINAL:
            default:
                return configured;
        }
    }

    static float effectiveTrailingScreens(
            final WorkingRangeSpec spec, final ThermalGovernor.Tier thermalTier) {
        final float configured = spec.getTrailingScreens();
        if (thermalTier == null) {
            return configured;
        }
        switch (thermalTier) {
            case SEVERE:
                return 0f;
            case MODERATE:
                return Math.min(configured, MODERATE_MAX_TRAILING_SCREENS);
            case NOMINAL:
            default:
                return configured;
        }
    }

    /**
     * Recomputes concentric working ranges from viewport geometry and thermal tier, dispatching
     * delta callbacks only when bounds or direction change.
     *
     * @return {@code true} if the committed working-range snapshot changed
     */
    boolean update(
            final View host,
            final ThermalGovernor.Tier thermalTier,
            final int visibleFirst,
            final int visibleLast,
            final int itemCount,
            final int viewportExtentPx,
            final int averageItemExtentPx,
            final int scrollDirection,
            final int landingFirst,
            final int landingLast) {
        return update(
                host,
                mSpec,
                thermalTier,
                visibleFirst,
                visibleLast,
                itemCount,
                viewportExtentPx,
                averageItemExtentPx,
                scrollDirection,
                landingFirst,
                landingLast,
                false);
    }

    boolean update(
            final View host,
            final ThermalGovernor.Tier thermalTier,
            final int visibleFirst,
            final int visibleLast,
            final int itemCount,
            final int viewportExtentPx,
            final int averageItemExtentPx,
            final int scrollDirection,
            final int landingFirst,
            final int landingLast,
            final boolean circular) {
        return update(
                host,
                mSpec,
                thermalTier,
                visibleFirst,
                visibleLast,
                itemCount,
                viewportExtentPx,
                averageItemExtentPx,
                scrollDirection,
                landingFirst,
                landingLast,
                circular);
    }

    boolean update(
            final View host,
            final WorkingRangeSpec spec,
            final ThermalGovernor.Tier thermalTier,
            final int visibleFirst,
            final int visibleLast,
            final int itemCount,
            final int viewportExtentPx,
            final int averageItemExtentPx,
            final int scrollDirection,
            final int landingFirst,
            final int landingLast) {
        return update(
                host,
                spec,
                thermalTier,
                visibleFirst,
                visibleLast,
                itemCount,
                viewportExtentPx,
                averageItemExtentPx,
                scrollDirection,
                landingFirst,
                landingLast,
                false);
    }

    boolean update(
            final View host,
            final WorkingRangeSpec spec,
            final ThermalGovernor.Tier thermalTier,
            final int visibleFirst,
            final int visibleLast,
            final int itemCount,
            final int viewportExtentPx,
            final int averageItemExtentPx,
            final int scrollDirection,
            final int landingFirst,
            final int landingLast,
            final boolean circular) {
        Objects.requireNonNull(spec, "spec");
        if (itemCount <= 0 || visibleFirst < 0 || visibleLast < 0 || visibleFirst >= itemCount) {
            return clear(host);
        }

        final int rawVisFirst = visibleFirst;
        final int rawVisLast = Math.min(itemCount - 1, visibleLast);
        if (!circular && rawVisLast < rawVisFirst) {
            return clear(host);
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
                    displayItems, rawVisFirst, rawVisLast, itemCount, circular, mRangeScratch);
            displayFirst = mRangeScratch[0];
            displayLast = mRangeScratch[1];
            displayWrapFirst = mRangeScratch[2];
            displayWrapLast = mRangeScratch[3];

            computeForwardRange(
                    preloadItems, rawVisFirst, rawVisLast, itemCount, circular, mRangeScratch);
            preloadFirst = mRangeScratch[0];
            preloadLast = mRangeScratch[1];
            preloadWrapFirst = mRangeScratch[2];
            preloadWrapLast = mRangeScratch[3];

            computeBackwardRange(
                    trailingItems, rawVisFirst, rawVisLast, itemCount, circular, mRangeScratch);
            trailingFirst = mRangeScratch[0];
            trailingLast = mRangeScratch[1];
            trailingWrapFirst = mRangeScratch[2];
            trailingWrapLast = mRangeScratch[3];
        } else {
            computeBackwardRange(
                    displayItems, rawVisFirst, rawVisLast, itemCount, circular, mRangeScratch);
            displayFirst = mRangeScratch[0];
            displayLast = mRangeScratch[1];
            displayWrapFirst = mRangeScratch[2];
            displayWrapLast = mRangeScratch[3];

            computeBackwardRange(
                    preloadItems, rawVisFirst, rawVisLast, itemCount, circular, mRangeScratch);
            preloadFirst = mRangeScratch[0];
            preloadLast = mRangeScratch[1];
            preloadWrapFirst = mRangeScratch[2];
            preloadWrapLast = mRangeScratch[3];

            computeForwardRange(
                    trailingItems, rawVisFirst, rawVisLast, itemCount, circular, mRangeScratch);
            trailingFirst = mRangeScratch[0];
            trailingLast = mRangeScratch[1];
            trailingWrapFirst = mRangeScratch[2];
            trailingWrapLast = mRangeScratch[3];
        }

        final int normLandingFirst;
        final int normLandingLast;
        final int normLandingWrapFirst;
        final int normLandingWrapLast;
        if (thermalTier != ThermalGovernor.Tier.SEVERE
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

        return publish(
                host,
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

    private static void computeForwardRange(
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

    private static void computeBackwardRange(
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

    /**
     * Clears all ranges back to {@link WorkingRangeSnapshot#EMPTY}, emitting exits if non-empty.
     */
    boolean clear(final View host) {
        return publish(
                host, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, 0);
    }

    /**
     * Publishes explicit range bounds and dispatches change, exit, and enter callbacks only when
     * the normalized bounds or scroll direction differ from the previously committed state.
     *
     * @return {@code true} if the snapshot changed
     */
    boolean publish(
            final View host,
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
        return publish(
                host,
                visibleFirst,
                visibleLast,
                EMPTY,
                EMPTY,
                displayFirst,
                displayLast,
                EMPTY,
                EMPTY,
                preloadFirst,
                preloadLast,
                EMPTY,
                EMPTY,
                trailingFirst,
                trailingLast,
                EMPTY,
                EMPTY,
                landingFirst,
                landingLast,
                EMPTY,
                EMPTY,
                scrollDirection);
    }

    private boolean publish(
            final View host,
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
        final boolean validVis = WorkingRangeSnapshot.isValidRange(visibleFirst, visibleLast);
        final boolean validVisWrap =
                WorkingRangeSnapshot.isValidRange(visibleWrapFirst, visibleWrapLast);
        final boolean validDisp = WorkingRangeSnapshot.isValidRange(displayFirst, displayLast);
        final boolean validDispWrap =
                WorkingRangeSnapshot.isValidRange(displayWrapFirst, displayWrapLast);
        final boolean validPre = WorkingRangeSnapshot.isValidRange(preloadFirst, preloadLast);
        final boolean validPreWrap =
                WorkingRangeSnapshot.isValidRange(preloadWrapFirst, preloadWrapLast);
        final boolean validTrail = WorkingRangeSnapshot.isValidRange(trailingFirst, trailingLast);
        final boolean validTrailWrap =
                WorkingRangeSnapshot.isValidRange(trailingWrapFirst, trailingWrapLast);
        final boolean validLand = WorkingRangeSnapshot.isValidRange(landingFirst, landingLast);
        final boolean validLandWrap =
                WorkingRangeSnapshot.isValidRange(landingWrapFirst, landingWrapLast);

        final int normVisFirst = validVis ? visibleFirst : EMPTY;
        final int normVisLast = validVis ? visibleLast : EMPTY;
        final int normVisWrapFirst = validVisWrap ? visibleWrapFirst : EMPTY;
        final int normVisWrapLast = validVisWrap ? visibleWrapLast : EMPTY;
        final int normDispFirst = validDisp ? displayFirst : EMPTY;
        final int normDispLast = validDisp ? displayLast : EMPTY;
        final int normDispWrapFirst = validDispWrap ? displayWrapFirst : EMPTY;
        final int normDispWrapLast = validDispWrap ? displayWrapLast : EMPTY;
        final int normPreFirst = validPre ? preloadFirst : EMPTY;
        final int normPreLast = validPre ? preloadLast : EMPTY;
        final int normPreWrapFirst = validPreWrap ? preloadWrapFirst : EMPTY;
        final int normPreWrapLast = validPreWrap ? preloadWrapLast : EMPTY;
        final int normTrailFirst = validTrail ? trailingFirst : EMPTY;
        final int normTrailLast = validTrail ? trailingLast : EMPTY;
        final int normTrailWrapFirst = validTrailWrap ? trailingWrapFirst : EMPTY;
        final int normTrailWrapLast = validTrailWrap ? trailingWrapLast : EMPTY;
        final int normLandFirst = validLand ? landingFirst : EMPTY;
        final int normLandLast = validLand ? landingLast : EMPTY;
        final int normLandWrapFirst = validLandWrap ? landingWrapFirst : EMPTY;
        final int normLandWrapLast = validLandWrap ? landingWrapLast : EMPTY;
        final int normDir = Integer.signum(scrollDirection);

        final boolean primaryMatches =
                mVisibleFirst == normVisFirst
                        && mVisibleLast == normVisLast
                        && mDisplayFirst == normDispFirst
                        && mDisplayLast == normDispLast
                        && mPreloadFirst == normPreFirst
                        && mPreloadLast == normPreLast
                        && mTrailingFirst == normTrailFirst
                        && mTrailingLast == normTrailLast
                        && mLandingFirst == normLandFirst
                        && mLandingLast == normLandLast
                        && mScrollDirection == normDir;
        if (primaryMatches
                && mVisibleWrapFirst == normVisWrapFirst
                && mVisibleWrapLast == normVisWrapLast
                && mDisplayWrapFirst == normDispWrapFirst
                && mDisplayWrapLast == normDispWrapLast
                && mPreloadWrapFirst == normPreWrapFirst
                && mPreloadWrapLast == normPreWrapLast
                && mTrailingWrapFirst == normTrailWrapFirst
                && mTrailingWrapLast == normTrailWrapLast
                && mLandingWrapFirst == normLandWrapFirst
                && mLandingWrapLast == normLandWrapLast) {
            return false;
        }

        final int oldDispFirst = mDisplayFirst;
        final int oldDispLast = mDisplayLast;
        final int oldDispWrapFirst = mDisplayWrapFirst;
        final int oldDispWrapLast = mDisplayWrapLast;
        final int oldPreFirst = mPreloadFirst;
        final int oldPreLast = mPreloadLast;
        final int oldPreWrapFirst = mPreloadWrapFirst;
        final int oldPreWrapLast = mPreloadWrapLast;
        final int oldTrailFirst = mTrailingFirst;
        final int oldTrailLast = mTrailingLast;
        final int oldTrailWrapFirst = mTrailingWrapFirst;
        final int oldTrailWrapLast = mTrailingWrapLast;

        mVisibleFirst = normVisFirst;
        mVisibleLast = normVisLast;
        mVisibleWrapFirst = normVisWrapFirst;
        mVisibleWrapLast = normVisWrapLast;
        mDisplayFirst = normDispFirst;
        mDisplayLast = normDispLast;
        mDisplayWrapFirst = normDispWrapFirst;
        mDisplayWrapLast = normDispWrapLast;
        mPreloadFirst = normPreFirst;
        mPreloadLast = normPreLast;
        mPreloadWrapFirst = normPreWrapFirst;
        mPreloadWrapLast = normPreWrapLast;
        mTrailingFirst = normTrailFirst;
        mTrailingLast = normTrailLast;
        mTrailingWrapFirst = normTrailWrapFirst;
        mTrailingWrapLast = normTrailWrapLast;
        mLandingFirst = normLandFirst;
        mLandingLast = normLandLast;
        mLandingWrapFirst = normLandWrapFirst;
        mLandingWrapLast = normLandWrapLast;
        mScrollDirection = normDir;

        final int generation = ++mDispatchGeneration;
        final WorkingRangeSubscription[] subscribers = mSubscriptions;
        if (subscribers.length == 0) {
            if (!primaryMatches) {
                if (WorkingRangeSnapshot.EMPTY.matches(
                        normVisFirst,
                        normVisLast,
                        normDispFirst,
                        normDispLast,
                        normPreFirst,
                        normPreLast,
                        normTrailFirst,
                        normTrailLast,
                        normLandFirst,
                        normLandLast,
                        normDir)) {
                    mCurrentSnapshot = WorkingRangeSnapshot.EMPTY;
                    mSnapshotDirty = false;
                } else {
                    mSnapshotDirty = true;
                }
            }
            return true;
        }

        final WorkingRangeSnapshot snapshot;
        if (!mSnapshotDirty && primaryMatches) {
            snapshot = mCurrentSnapshot;
        } else {
            snapshot = materializeSnapshot();
            mCurrentSnapshot = snapshot;
            mSnapshotDirty = false;
        }

        if (host != null && !notifyChanged(subscribers, host, snapshot, generation)) {
            return true;
        }
        if (!dispatchTierDiff(
                subscribers,
                WorkingRangeTier.PRELOAD,
                oldPreFirst,
                oldPreLast,
                oldPreWrapFirst,
                oldPreWrapLast,
                normPreFirst,
                normPreLast,
                normPreWrapFirst,
                normPreWrapLast,
                false,
                generation)) {
            return true;
        }
        if (!dispatchTierDiff(
                subscribers,
                WorkingRangeTier.DISPLAY,
                oldDispFirst,
                oldDispLast,
                oldDispWrapFirst,
                oldDispWrapLast,
                normDispFirst,
                normDispLast,
                normDispWrapFirst,
                normDispWrapLast,
                false,
                generation)) {
            return true;
        }
        if (!dispatchTierDiff(
                subscribers,
                WorkingRangeTier.TRAILING,
                oldTrailFirst,
                oldTrailLast,
                oldTrailWrapFirst,
                oldTrailWrapLast,
                normTrailFirst,
                normTrailLast,
                normTrailWrapFirst,
                normTrailWrapLast,
                false,
                generation)) {
            return true;
        }
        if (!dispatchTierDiff(
                subscribers,
                WorkingRangeTier.PRELOAD,
                normPreFirst,
                normPreLast,
                normPreWrapFirst,
                normPreWrapLast,
                oldPreFirst,
                oldPreLast,
                oldPreWrapFirst,
                oldPreWrapLast,
                true,
                generation)) {
            return true;
        }
        if (!dispatchTierDiff(
                subscribers,
                WorkingRangeTier.DISPLAY,
                normDispFirst,
                normDispLast,
                normDispWrapFirst,
                normDispWrapLast,
                oldDispFirst,
                oldDispLast,
                oldDispWrapFirst,
                oldDispWrapLast,
                true,
                generation)) {
            return true;
        }
        dispatchTierDiff(
                subscribers,
                WorkingRangeTier.TRAILING,
                normTrailFirst,
                normTrailLast,
                normTrailWrapFirst,
                normTrailWrapLast,
                oldTrailFirst,
                oldTrailLast,
                oldTrailWrapFirst,
                oldTrailWrapLast,
                true,
                generation);
        return true;
    }

    void deliverInitialSnapshot(final WorkingRangeSubscription subscription, final View host) {
        if (subscription == null || host == null) {
            return;
        }
        final OnWorkingRangeListener listener = subscription.activeListener();
        if (listener == null) {
            return;
        }
        final WorkingRangeSnapshot snapshot = getCurrentSnapshot();
        final int preWrapFirst = mPreloadWrapFirst;
        final int preWrapLast = mPreloadWrapLast;
        final int dispWrapFirst = mDisplayWrapFirst;
        final int dispWrapLast = mDisplayWrapLast;
        final int trailWrapFirst = mTrailingWrapFirst;
        final int trailWrapLast = mTrailingWrapLast;
        final int generation = mDispatchGeneration;
        listener.onWorkingRangeChanged(host, snapshot);
        if (!isDispatchGenerationCurrent(generation)) {
            return;
        }
        if (!deliverInitialEnters(
                        subscription,
                        WorkingRangeTier.PRELOAD,
                        snapshot.getPreloadFirst(),
                        snapshot.getPreloadLast(),
                        generation)
                || !deliverInitialEnters(
                        subscription,
                        WorkingRangeTier.PRELOAD,
                        preWrapFirst,
                        preWrapLast,
                        generation)) {
            return;
        }
        if (!deliverInitialEnters(
                        subscription,
                        WorkingRangeTier.DISPLAY,
                        snapshot.getDisplayFirst(),
                        snapshot.getDisplayLast(),
                        generation)
                || !deliverInitialEnters(
                        subscription,
                        WorkingRangeTier.DISPLAY,
                        dispWrapFirst,
                        dispWrapLast,
                        generation)) {
            return;
        }
        if (!deliverInitialEnters(
                subscription,
                WorkingRangeTier.TRAILING,
                snapshot.getTrailingFirst(),
                snapshot.getTrailingLast(),
                generation)) {
            return;
        }
        deliverInitialEnters(
                subscription, WorkingRangeTier.TRAILING, trailWrapFirst, trailWrapLast, generation);
    }

    private boolean deliverInitialEnters(
            final WorkingRangeSubscription subscription,
            final WorkingRangeTier tier,
            final int first,
            final int last,
            final int generation) {
        if (first == EMPTY || last < first) {
            return true;
        }
        for (int pos = first; pos <= last; pos++) {
            final OnWorkingRangeListener listener = subscription.activeListener();
            if (listener == null) {
                return false;
            }
            listener.onItemEnteredRange(pos, tier);
            if (!isDispatchGenerationCurrent(generation)) {
                return false;
            }
        }
        return true;
    }

    private boolean isDispatchGenerationCurrent(final int generation) {
        return mDispatchGeneration == generation;
    }

    private boolean notifyChanged(
            final WorkingRangeSubscription[] subscribers,
            final View host,
            final WorkingRangeSnapshot snapshot,
            final int generation) {
        for (int i = 0; i < subscribers.length; i++) {
            final OnWorkingRangeListener listener = subscribers[i].activeListener();
            if (listener == null) {
                continue;
            }
            listener.onWorkingRangeChanged(host, snapshot);
            if (!isDispatchGenerationCurrent(generation)) {
                return false;
            }
        }
        return true;
    }

    private boolean dispatchTierDiff(
            final WorkingRangeSubscription[] subscribers,
            final WorkingRangeTier tier,
            final int src1First,
            final int src1Last,
            final int src2First,
            final int src2Last,
            final int ex1First,
            final int ex1Last,
            final int ex2First,
            final int ex2Last,
            final boolean entering,
            final int generation) {
        if (src1First != EMPTY && src1Last >= src1First) {
            if (!dispatchRangeExcludingTwo(
                    subscribers,
                    tier,
                    src1First,
                    src1Last,
                    ex1First,
                    ex1Last,
                    ex2First,
                    ex2Last,
                    entering,
                    generation)) {
                return false;
            }
        }
        if (src2First != EMPTY && src2Last >= src2First) {
            return dispatchRangeExcludingTwo(
                    subscribers,
                    tier,
                    src2First,
                    src2Last,
                    ex1First,
                    ex1Last,
                    ex2First,
                    ex2Last,
                    entering,
                    generation);
        }
        return true;
    }

    private boolean dispatchRangeExcludingTwo(
            final WorkingRangeSubscription[] subscribers,
            final WorkingRangeTier tier,
            final int start,
            final int end,
            final int ex1First,
            final int ex1Last,
            final int ex2First,
            final int ex2Last,
            final boolean entering,
            final int generation) {
        if (ex1First == EMPTY || ex1Last < ex1First || ex1Last < start || ex1First > end) {
            return dispatchRangeExcludingOne(
                    subscribers, tier, start, end, ex2First, ex2Last, entering, generation);
        }
        if (start < ex1First) {
            if (!dispatchRangeExcludingOne(
                    subscribers,
                    tier,
                    start,
                    ex1First - 1,
                    ex2First,
                    ex2Last,
                    entering,
                    generation)) {
                return false;
            }
        }
        if (ex1Last < end) {
            return dispatchRangeExcludingOne(
                    subscribers, tier, ex1Last + 1, end, ex2First, ex2Last, entering, generation);
        }
        return true;
    }

    private boolean dispatchRangeExcludingOne(
            final WorkingRangeSubscription[] subscribers,
            final WorkingRangeTier tier,
            final int start,
            final int end,
            final int exFirst,
            final int exLast,
            final boolean entering,
            final int generation) {
        if (exFirst == EMPTY || exLast < exFirst || exLast < start || exFirst > end) {
            return dispatchContiguous(subscribers, tier, start, end, entering, generation);
        }
        if (start < exFirst
                && !dispatchContiguous(
                        subscribers, tier, start, exFirst - 1, entering, generation)) {
            return false;
        }
        if (exLast < end) {
            return dispatchContiguous(subscribers, tier, exLast + 1, end, entering, generation);
        }
        return true;
    }

    private boolean dispatchContiguous(
            final WorkingRangeSubscription[] subscribers,
            final WorkingRangeTier tier,
            final int start,
            final int end,
            final boolean entering,
            final int generation) {
        for (int pos = start; pos <= end; pos++) {
            final boolean keepGoing =
                    entering
                            ? notifyItemEntered(subscribers, pos, tier, generation)
                            : notifyItemExited(subscribers, pos, tier, generation);
            if (!keepGoing) {
                return false;
            }
        }
        return true;
    }

    private boolean notifyItemExited(
            final WorkingRangeSubscription[] subscribers,
            final int position,
            final WorkingRangeTier tier,
            final int generation) {
        for (int i = 0; i < subscribers.length; i++) {
            final OnWorkingRangeListener listener = subscribers[i].activeListener();
            if (listener == null) {
                continue;
            }
            listener.onItemExitedRange(position, tier);
            if (!isDispatchGenerationCurrent(generation)) {
                return false;
            }
        }
        return true;
    }

    private boolean notifyItemEntered(
            final WorkingRangeSubscription[] subscribers,
            final int position,
            final WorkingRangeTier tier,
            final int generation) {
        for (int i = 0; i < subscribers.length; i++) {
            final OnWorkingRangeListener listener = subscribers[i].activeListener();
            if (listener == null) {
                continue;
            }
            listener.onItemEnteredRange(position, tier);
            if (!isDispatchGenerationCurrent(generation)) {
                return false;
            }
        }
        return true;
    }

    private static int itemsForScreens(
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
