// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import java.util.Arrays;
import java.util.Objects;

/**
 * Zero-steady-state-allocation {@link View} publisher managing active {@link
 * WorkingRangeSubscription} observers on top of pure-JVM {@link WorkingRangeMath}.
 */
final class WorkingRangeTracker {
    static final float MODERATE_MAX_PRELOAD_SCREENS = WorkingRangeMath.MODERATE_MAX_PRELOAD_SCREENS;
    static final float MODERATE_MAX_DISPLAY_SCREENS = WorkingRangeMath.MODERATE_MAX_DISPLAY_SCREENS;
    static final float MODERATE_MAX_TRAILING_SCREENS =
            WorkingRangeMath.MODERATE_MAX_TRAILING_SCREENS;

    private static final int EMPTY = WorkingRangeSnapshot.EMPTY_POSITION;
    private static final WorkingRangeSubscription[] EMPTY_SUBSCRIPTIONS =
            new WorkingRangeSubscription[0];
    private static final WorkingRangeTier[] TIER_BY_CODE =
            new WorkingRangeTier[] {
                WorkingRangeTier.PRELOAD, WorkingRangeTier.DISPLAY, WorkingRangeTier.TRAILING
            };

    private WorkingRangeSpec mSpec = WorkingRangeSpec.DEFAULT;
    private WorkingRangeSubscription[] mSubscriptions = EMPTY_SUBSCRIPTIONS;
    private WorkingRangeSnapshot mCurrentSnapshot = WorkingRangeSnapshot.EMPTY;
    private boolean mSnapshotDirty;

    private final WorkingRangeMath.Bounds mBounds = new WorkingRangeMath.Bounds();
    private final WorkingRangeMath.Bounds mNextBounds = new WorkingRangeMath.Bounds();
    private final int[] mRangeScratch = new int[4];
    private final SubscriberDiffDispatcher mDiffDispatcher = new SubscriberDiffDispatcher(this);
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
        return mBounds.isEmpty();
    }

    private WorkingRangeSnapshot materializeSnapshot() {
        if (WorkingRangeSnapshot.EMPTY.matches(
                mBounds.mVisibleFirst,
                mBounds.mVisibleLast,
                mBounds.mDisplayFirst,
                mBounds.mDisplayLast,
                mBounds.mPreloadFirst,
                mBounds.mPreloadLast,
                mBounds.mTrailingFirst,
                mBounds.mTrailingLast,
                mBounds.mLandingFirst,
                mBounds.mLandingLast,
                mBounds.mScrollDirection)) {
            return WorkingRangeSnapshot.EMPTY;
        }
        return new WorkingRangeSnapshot(
                mBounds.mVisibleFirst,
                mBounds.mVisibleLast,
                mBounds.mDisplayFirst,
                mBounds.mDisplayLast,
                mBounds.mPreloadFirst,
                mBounds.mPreloadLast,
                mBounds.mTrailingFirst,
                mBounds.mTrailingLast,
                mBounds.mLandingFirst,
                mBounds.mLandingLast,
                mBounds.mScrollDirection);
    }

    boolean hasSubscribers() {
        return mSubscriptions.length > 0;
    }

    int subscriberCount() {
        return mSubscriptions.length;
    }

    int visibleFirst() {
        return mBounds.mVisibleFirst;
    }

    int visibleLast() {
        return mBounds.mVisibleLast;
    }

    int visibleWrapFirst() {
        return mBounds.mVisibleWrapFirst;
    }

    int visibleWrapLast() {
        return mBounds.mVisibleWrapLast;
    }

    int displayFirst() {
        return mBounds.mDisplayFirst;
    }

    int displayLast() {
        return mBounds.mDisplayLast;
    }

    int displayWrapFirst() {
        return mBounds.mDisplayWrapFirst;
    }

    int displayWrapLast() {
        return mBounds.mDisplayWrapLast;
    }

    int preloadFirst() {
        return mBounds.mPreloadFirst;
    }

    int preloadLast() {
        return mBounds.mPreloadLast;
    }

    int preloadWrapFirst() {
        return mBounds.mPreloadWrapFirst;
    }

    int preloadWrapLast() {
        return mBounds.mPreloadWrapLast;
    }

    int trailingFirst() {
        return mBounds.mTrailingFirst;
    }

    int trailingLast() {
        return mBounds.mTrailingLast;
    }

    int trailingWrapFirst() {
        return mBounds.mTrailingWrapFirst;
    }

    int trailingWrapLast() {
        return mBounds.mTrailingWrapLast;
    }

    int landingFirst() {
        return mBounds.mLandingFirst;
    }

    int landingLast() {
        return mBounds.mLandingLast;
    }

    int landingWrapFirst() {
        return mBounds.mLandingWrapFirst;
    }

    int landingWrapLast() {
        return mBounds.mLandingWrapLast;
    }

    int scrollDirection() {
        return mBounds.mScrollDirection;
    }

    boolean containsVisible(final int position) {
        return mBounds.containsVisible(position);
    }

    boolean containsLanding(final int position) {
        return mBounds.containsLanding(position);
    }

    boolean containsAnyWorkingPosition(final int position) {
        return mBounds.containsAnyWorkingPosition(position);
    }

    boolean contains(final int position, final WorkingRangeTier tier) {
        Objects.requireNonNull(tier, "tier");
        switch (tier) {
            case PRELOAD:
                return mBounds.containsTier(position, WorkingRangeMath.TIER_PRELOAD);
            case DISPLAY:
                return mBounds.containsTier(position, WorkingRangeMath.TIER_DISPLAY);
            case TRAILING:
                return mBounds.containsTier(position, WorkingRangeMath.TIER_TRAILING);
            default:
                return false;
        }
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
        return WorkingRangeMath.effectivePreloadScreens(
                spec, ThermalGovernor.fromTier(thermalTier));
    }

    static float effectiveDisplayScreens(
            final WorkingRangeSpec spec, final ThermalGovernor.Tier thermalTier) {
        return WorkingRangeMath.effectiveDisplayScreens(
                spec, ThermalGovernor.fromTier(thermalTier));
    }

    static float effectiveTrailingScreens(
            final WorkingRangeSpec spec, final ThermalGovernor.Tier thermalTier) {
        return WorkingRangeMath.effectiveTrailingScreens(
                spec, ThermalGovernor.fromTier(thermalTier));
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
        WorkingRangeMath.computeBounds(
                spec,
                ThermalGovernor.fromTier(thermalTier),
                visibleFirst,
                visibleLast,
                itemCount,
                viewportExtentPx,
                averageItemExtentPx,
                scrollDirection,
                landingFirst,
                landingLast,
                circular,
                mRangeScratch,
                mNextBounds);
        return commitBounds(host, mNextBounds);
    }

    boolean clear(final View host) {
        mNextBounds.clear();
        return commitBounds(host, mNextBounds);
    }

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
        mNextBounds.setNormalized(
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
        return commitBounds(host, mNextBounds);
    }

    private boolean commitBounds(final View host, final WorkingRangeMath.Bounds next) {
        final boolean primaryMatches = mBounds.primaryMatches(next);
        if (mBounds.matches(next)) {
            return false;
        }

        final int oldDispFirst = mBounds.mDisplayFirst;
        final int oldDispLast = mBounds.mDisplayLast;
        final int oldDispWrapFirst = mBounds.mDisplayWrapFirst;
        final int oldDispWrapLast = mBounds.mDisplayWrapLast;
        final int oldPreFirst = mBounds.mPreloadFirst;
        final int oldPreLast = mBounds.mPreloadLast;
        final int oldPreWrapFirst = mBounds.mPreloadWrapFirst;
        final int oldPreWrapLast = mBounds.mPreloadWrapLast;
        final int oldTrailFirst = mBounds.mTrailingFirst;
        final int oldTrailLast = mBounds.mTrailingLast;
        final int oldTrailWrapFirst = mBounds.mTrailingWrapFirst;
        final int oldTrailWrapLast = mBounds.mTrailingWrapLast;

        final int normDispFirst = next.mDisplayFirst;
        final int normDispLast = next.mDisplayLast;
        final int normDispWrapFirst = next.mDisplayWrapFirst;
        final int normDispWrapLast = next.mDisplayWrapLast;
        final int normPreFirst = next.mPreloadFirst;
        final int normPreLast = next.mPreloadLast;
        final int normPreWrapFirst = next.mPreloadWrapFirst;
        final int normPreWrapLast = next.mPreloadWrapLast;
        final int normTrailFirst = next.mTrailingFirst;
        final int normTrailLast = next.mTrailingLast;
        final int normTrailWrapFirst = next.mTrailingWrapFirst;
        final int normTrailWrapLast = next.mTrailingWrapLast;

        mBounds.copyFrom(next);

        final int generation = ++mDispatchGeneration;
        final WorkingRangeSubscription[] subscribers = mSubscriptions;
        if (subscribers.length == 0) {
            if (!primaryMatches) {
                if (WorkingRangeSnapshot.EMPTY.matches(
                        mBounds.mVisibleFirst,
                        mBounds.mVisibleLast,
                        mBounds.mDisplayFirst,
                        mBounds.mDisplayLast,
                        mBounds.mPreloadFirst,
                        mBounds.mPreloadLast,
                        mBounds.mTrailingFirst,
                        mBounds.mTrailingLast,
                        mBounds.mLandingFirst,
                        mBounds.mLandingLast,
                        mBounds.mScrollDirection)) {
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

        final WorkingRangeSubscription[] prevSubscribers = mDiffDispatcher.mSubscribers;
        final int prevGeneration = mDiffDispatcher.mGeneration;
        mDiffDispatcher.mSubscribers = subscribers;
        mDiffDispatcher.mGeneration = generation;
        try {
            if (!WorkingRangeMath.dispatchTierDiff(
                    mDiffDispatcher,
                    WorkingRangeMath.TIER_PRELOAD,
                    oldPreFirst,
                    oldPreLast,
                    oldPreWrapFirst,
                    oldPreWrapLast,
                    normPreFirst,
                    normPreLast,
                    normPreWrapFirst,
                    normPreWrapLast,
                    false)) {
                return true;
            }
            if (!WorkingRangeMath.dispatchTierDiff(
                    mDiffDispatcher,
                    WorkingRangeMath.TIER_DISPLAY,
                    oldDispFirst,
                    oldDispLast,
                    oldDispWrapFirst,
                    oldDispWrapLast,
                    normDispFirst,
                    normDispLast,
                    normDispWrapFirst,
                    normDispWrapLast,
                    false)) {
                return true;
            }
            if (!WorkingRangeMath.dispatchTierDiff(
                    mDiffDispatcher,
                    WorkingRangeMath.TIER_TRAILING,
                    oldTrailFirst,
                    oldTrailLast,
                    oldTrailWrapFirst,
                    oldTrailWrapLast,
                    normTrailFirst,
                    normTrailLast,
                    normTrailWrapFirst,
                    normTrailWrapLast,
                    false)) {
                return true;
            }
            if (!WorkingRangeMath.dispatchTierDiff(
                    mDiffDispatcher,
                    WorkingRangeMath.TIER_PRELOAD,
                    normPreFirst,
                    normPreLast,
                    normPreWrapFirst,
                    normPreWrapLast,
                    oldPreFirst,
                    oldPreLast,
                    oldPreWrapFirst,
                    oldPreWrapLast,
                    true)) {
                return true;
            }
            if (!WorkingRangeMath.dispatchTierDiff(
                    mDiffDispatcher,
                    WorkingRangeMath.TIER_DISPLAY,
                    normDispFirst,
                    normDispLast,
                    normDispWrapFirst,
                    normDispWrapLast,
                    oldDispFirst,
                    oldDispLast,
                    oldDispWrapFirst,
                    oldDispWrapLast,
                    true)) {
                return true;
            }
            WorkingRangeMath.dispatchTierDiff(
                    mDiffDispatcher,
                    WorkingRangeMath.TIER_TRAILING,
                    normTrailFirst,
                    normTrailLast,
                    normTrailWrapFirst,
                    normTrailWrapLast,
                    oldTrailFirst,
                    oldTrailLast,
                    oldTrailWrapFirst,
                    oldTrailWrapLast,
                    true);
        } finally {
            mDiffDispatcher.mSubscribers = prevSubscribers;
            mDiffDispatcher.mGeneration = prevGeneration;
        }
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
        final int preWrapFirst = mBounds.mPreloadWrapFirst;
        final int preWrapLast = mBounds.mPreloadWrapLast;
        final int dispWrapFirst = mBounds.mDisplayWrapFirst;
        final int dispWrapLast = mBounds.mDisplayWrapLast;
        final int trailWrapFirst = mBounds.mTrailingWrapFirst;
        final int trailWrapLast = mBounds.mTrailingWrapLast;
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

    boolean isDispatchGenerationCurrent(final int generation) {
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

    boolean notifySubscribersPosition(
            final WorkingRangeSubscription[] subscribers,
            final int position,
            final WorkingRangeTier tier,
            final boolean entering,
            final int generation) {
        for (int i = 0; i < subscribers.length; i++) {
            final OnWorkingRangeListener listener = subscribers[i].activeListener();
            if (listener == null) {
                continue;
            }
            if (entering) {
                listener.onItemEnteredRange(position, tier);
            } else {
                listener.onItemExitedRange(position, tier);
            }
            if (!isDispatchGenerationCurrent(generation)) {
                return false;
            }
        }
        return true;
    }

    private static final class SubscriberDiffDispatcher implements WorkingRangeMath.DiffConsumer {
        private final WorkingRangeTracker mTracker;
        WorkingRangeSubscription[] mSubscribers;
        int mGeneration;

        SubscriberDiffDispatcher(final WorkingRangeTracker tracker) {
            mTracker = tracker;
        }

        @Override
        public boolean onPosition(final int position, final int tier, final boolean entering) {
            return mTracker.notifySubscribersPosition(
                    mSubscribers, position, TIER_BY_CODE[tier], entering, mGeneration);
        }
    }
}
