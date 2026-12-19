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

    private int mVisibleFirst = EMPTY;
    private int mVisibleLast = EMPTY;
    private int mDisplayFirst = EMPTY;
    private int mDisplayLast = EMPTY;
    private int mPreloadFirst = EMPTY;
    private int mPreloadLast = EMPTY;
    private int mTrailingFirst = EMPTY;
    private int mTrailingLast = EMPTY;
    private int mLandingFirst = EMPTY;
    private int mLandingLast = EMPTY;
    private int mScrollDirection;
    private int mDispatchGeneration;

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
        return mCurrentSnapshot;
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

    int displayFirst() {
        return mDisplayFirst;
    }

    int displayLast() {
        return mDisplayLast;
    }

    int preloadFirst() {
        return mPreloadFirst;
    }

    int preloadLast() {
        return mPreloadLast;
    }

    int trailingFirst() {
        return mTrailingFirst;
    }

    int trailingLast() {
        return mTrailingLast;
    }

    int landingFirst() {
        return mLandingFirst;
    }

    int landingLast() {
        return mLandingLast;
    }

    int scrollDirection() {
        return mScrollDirection;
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
        final int preloadFirst;
        final int preloadLast;
        final int trailingFirst;
        final int trailingLast;

        if (wrappedVisible) {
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
            if (displayItems > 0 && rawVisLast + 1 < itemCount) {
                displayFirst = rawVisLast + 1;
                displayLast =
                        (int) Math.min((long) itemCount - 1L, (long) rawVisLast + displayItems);
            } else if (circular
                    && displayItems > 0
                    && rawVisLast == itemCount - 1
                    && rawVisFirst > 0) {
                displayFirst = 0;
                displayLast = (int) Math.min((long) rawVisFirst - 1L, (long) displayItems - 1L);
            } else {
                displayFirst = EMPTY;
                displayLast = EMPTY;
            }
            if (preloadItems > 0 && rawVisLast + 1 < itemCount) {
                preloadFirst = rawVisLast + 1;
                preloadLast =
                        (int) Math.min((long) itemCount - 1L, (long) rawVisLast + preloadItems);
            } else if (circular
                    && preloadItems > 0
                    && rawVisLast == itemCount - 1
                    && rawVisFirst > 0) {
                preloadFirst = 0;
                preloadLast = (int) Math.min((long) rawVisFirst - 1L, (long) preloadItems - 1L);
            } else {
                preloadFirst = EMPTY;
                preloadLast = EMPTY;
            }
            if (trailingItems > 0 && rawVisFirst > 0) {
                trailingLast = rawVisFirst - 1;
                trailingFirst = (int) Math.max(0L, (long) rawVisFirst - trailingItems);
            } else if (circular
                    && trailingItems > 0
                    && rawVisFirst == 0
                    && rawVisLast + 1 < itemCount) {
                trailingLast = itemCount - 1;
                trailingFirst =
                        (int) Math.max((long) rawVisLast + 1L, (long) itemCount - trailingItems);
            } else {
                trailingFirst = EMPTY;
                trailingLast = EMPTY;
            }
        } else {
            if (displayItems > 0 && rawVisFirst > 0) {
                displayLast = rawVisFirst - 1;
                displayFirst = (int) Math.max(0L, (long) rawVisFirst - displayItems);
            } else if (circular
                    && displayItems > 0
                    && rawVisFirst == 0
                    && rawVisLast + 1 < itemCount) {
                displayLast = itemCount - 1;
                displayFirst =
                        (int) Math.max((long) rawVisLast + 1L, (long) itemCount - displayItems);
            } else {
                displayFirst = EMPTY;
                displayLast = EMPTY;
            }
            if (preloadItems > 0 && rawVisFirst > 0) {
                preloadLast = rawVisFirst - 1;
                preloadFirst = (int) Math.max(0L, (long) rawVisFirst - preloadItems);
            } else if (circular
                    && preloadItems > 0
                    && rawVisFirst == 0
                    && rawVisLast + 1 < itemCount) {
                preloadLast = itemCount - 1;
                preloadFirst =
                        (int) Math.max((long) rawVisLast + 1L, (long) itemCount - preloadItems);
            } else {
                preloadFirst = EMPTY;
                preloadLast = EMPTY;
            }
            if (trailingItems > 0 && rawVisLast + 1 < itemCount) {
                trailingFirst = rawVisLast + 1;
                trailingLast =
                        (int) Math.min((long) itemCount - 1L, (long) rawVisLast + trailingItems);
            } else if (circular
                    && trailingItems > 0
                    && rawVisLast == itemCount - 1
                    && rawVisFirst > 0) {
                trailingFirst = 0;
                trailingLast = (int) Math.min((long) rawVisFirst - 1L, (long) trailingItems - 1L);
            } else {
                trailingFirst = EMPTY;
                trailingLast = EMPTY;
            }
        }

        final int normLandingFirst;
        final int normLandingLast;
        if (thermalTier != ThermalGovernor.Tier.SEVERE
                && landingFirst >= 0
                && landingLast >= landingFirst
                && landingFirst < itemCount) {
            normLandingFirst = landingFirst;
            normLandingLast = Math.min(itemCount - 1, landingLast);
        } else {
            normLandingFirst = EMPTY;
            normLandingLast = EMPTY;
        }

        return publish(
                host,
                visFirst,
                visLast,
                displayFirst,
                displayLast,
                preloadFirst,
                preloadLast,
                trailingFirst,
                trailingLast,
                normLandingFirst,
                normLandingLast,
                dir);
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
        final boolean validVis = WorkingRangeSnapshot.isValidRange(visibleFirst, visibleLast);
        final boolean validDisp = WorkingRangeSnapshot.isValidRange(displayFirst, displayLast);
        final boolean validPre = WorkingRangeSnapshot.isValidRange(preloadFirst, preloadLast);
        final boolean validTrail = WorkingRangeSnapshot.isValidRange(trailingFirst, trailingLast);
        final boolean validLand = WorkingRangeSnapshot.isValidRange(landingFirst, landingLast);

        final int normVisFirst = validVis ? visibleFirst : EMPTY;
        final int normVisLast = validVis ? visibleLast : EMPTY;
        final int normDispFirst = validDisp ? displayFirst : EMPTY;
        final int normDispLast = validDisp ? displayLast : EMPTY;
        final int normPreFirst = validPre ? preloadFirst : EMPTY;
        final int normPreLast = validPre ? preloadLast : EMPTY;
        final int normTrailFirst = validTrail ? trailingFirst : EMPTY;
        final int normTrailLast = validTrail ? trailingLast : EMPTY;
        final int normLandFirst = validLand ? landingFirst : EMPTY;
        final int normLandLast = validLand ? landingLast : EMPTY;
        final int normDir = Integer.signum(scrollDirection);

        if (mCurrentSnapshot.matches(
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
            return false;
        }

        final int oldDispFirst = mDisplayFirst;
        final int oldDispLast = mDisplayLast;
        final int oldPreFirst = mPreloadFirst;
        final int oldPreLast = mPreloadLast;
        final int oldTrailFirst = mTrailingFirst;
        final int oldTrailLast = mTrailingLast;

        mVisibleFirst = normVisFirst;
        mVisibleLast = normVisLast;
        mDisplayFirst = normDispFirst;
        mDisplayLast = normDispLast;
        mPreloadFirst = normPreFirst;
        mPreloadLast = normPreLast;
        mTrailingFirst = normTrailFirst;
        mTrailingLast = normTrailLast;
        mLandingFirst = normLandFirst;
        mLandingLast = normLandLast;
        mScrollDirection = normDir;

        final WorkingRangeSnapshot snapshot;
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
            snapshot = WorkingRangeSnapshot.EMPTY;
        } else {
            snapshot =
                    new WorkingRangeSnapshot(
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
                            normDir);
        }
        mCurrentSnapshot = snapshot;

        final int generation = ++mDispatchGeneration;
        final WorkingRangeSubscription[] subscribers = mSubscriptions;
        if (subscribers.length == 0) {
            return true;
        }

        if (host != null && !notifyChanged(subscribers, host, snapshot, generation)) {
            return true;
        }
        if (!dispatchExits(
                subscribers,
                WorkingRangeTier.PRELOAD,
                oldPreFirst,
                oldPreLast,
                normPreFirst,
                normPreLast,
                generation)) {
            return true;
        }
        if (!dispatchExits(
                subscribers,
                WorkingRangeTier.DISPLAY,
                oldDispFirst,
                oldDispLast,
                normDispFirst,
                normDispLast,
                generation)) {
            return true;
        }
        if (!dispatchExits(
                subscribers,
                WorkingRangeTier.TRAILING,
                oldTrailFirst,
                oldTrailLast,
                normTrailFirst,
                normTrailLast,
                generation)) {
            return true;
        }
        if (!dispatchEnters(
                subscribers,
                WorkingRangeTier.PRELOAD,
                oldPreFirst,
                oldPreLast,
                normPreFirst,
                normPreLast,
                generation)) {
            return true;
        }
        if (!dispatchEnters(
                subscribers,
                WorkingRangeTier.DISPLAY,
                oldDispFirst,
                oldDispLast,
                normDispFirst,
                normDispLast,
                generation)) {
            return true;
        }
        dispatchEnters(
                subscribers,
                WorkingRangeTier.TRAILING,
                oldTrailFirst,
                oldTrailLast,
                normTrailFirst,
                normTrailLast,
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
        final WorkingRangeSnapshot snapshot = mCurrentSnapshot;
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
                generation)) {
            return;
        }
        if (!deliverInitialEnters(
                subscription,
                WorkingRangeTier.DISPLAY,
                snapshot.getDisplayFirst(),
                snapshot.getDisplayLast(),
                generation)) {
            return;
        }
        deliverInitialEnters(
                subscription,
                WorkingRangeTier.TRAILING,
                snapshot.getTrailingFirst(),
                snapshot.getTrailingLast(),
                generation);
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

    private boolean dispatchExits(
            final WorkingRangeSubscription[] subscribers,
            final WorkingRangeTier tier,
            final int oldFirst,
            final int oldLast,
            final int newFirst,
            final int newLast,
            final int generation) {
        if (oldFirst == EMPTY || oldLast < oldFirst) {
            return true;
        }
        if (newFirst == EMPTY || newLast < newFirst || newLast < oldFirst || newFirst > oldLast) {
            for (int pos = oldFirst; pos <= oldLast; pos++) {
                if (!notifyItemExited(subscribers, pos, tier, generation)) {
                    return false;
                }
            }
            return true;
        }
        for (int pos = oldFirst; pos < newFirst; pos++) {
            if (!notifyItemExited(subscribers, pos, tier, generation)) {
                return false;
            }
        }
        for (int pos = newLast + 1; pos <= oldLast; pos++) {
            if (!notifyItemExited(subscribers, pos, tier, generation)) {
                return false;
            }
        }
        return true;
    }

    private boolean dispatchEnters(
            final WorkingRangeSubscription[] subscribers,
            final WorkingRangeTier tier,
            final int oldFirst,
            final int oldLast,
            final int newFirst,
            final int newLast,
            final int generation) {
        if (newFirst == EMPTY || newLast < newFirst) {
            return true;
        }
        if (oldFirst == EMPTY || oldLast < oldFirst || oldLast < newFirst || oldFirst > newLast) {
            for (int pos = newFirst; pos <= newLast; pos++) {
                if (!notifyItemEntered(subscribers, pos, tier, generation)) {
                    return false;
                }
            }
            return true;
        }
        for (int pos = newFirst; pos < oldFirst; pos++) {
            if (!notifyItemEntered(subscribers, pos, tier, generation)) {
                return false;
            }
        }
        for (int pos = oldLast + 1; pos <= newLast; pos++) {
            if (!notifyItemEntered(subscribers, pos, tier, generation)) {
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
