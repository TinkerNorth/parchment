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
final class WorkingRangeTracker implements WorkingRangeMath.DiffConsumer {
    static final float MODERATE_MAX_PRELOAD_SCREENS = WorkingRangeMath.MODERATE_MAX_PRELOAD_SCREENS;
    static final float MODERATE_MAX_DISPLAY_SCREENS = WorkingRangeMath.MODERATE_MAX_DISPLAY_SCREENS;
    static final float MODERATE_MAX_TRAILING_SCREENS =
            WorkingRangeMath.MODERATE_MAX_TRAILING_SCREENS;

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

    private WorkingRangeMath.Bounds mBounds = new WorkingRangeMath.Bounds();
    private WorkingRangeMath.Bounds mPrevBounds = new WorkingRangeMath.Bounds();
    private WorkingRangeMath.Bounds mNextBounds = new WorkingRangeMath.Bounds();
    private final int[] mRangeScratch = new int[4];
    private WorkingRangeSubscription[] mDiffSubscribers;
    private int mDiffGeneration;
    private int mDispatchGeneration;
    private int mPendingInitial;
    private boolean mDispatching;
    private boolean mInterrupted;
    private boolean mSettled;
    private InitialDrain mDeferred;

    WorkingRangeTracker() {}

    WorkingRangeTracker(final WorkingRangeSpec spec) {
        mSpec = Objects.requireNonNull(spec, "spec");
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
        if (tier == WorkingRangeTier.PRELOAD) {
            return mBounds.containsTier(position, WorkingRangeMath.TIER_PRELOAD);
        }
        if (tier == WorkingRangeTier.DISPLAY) {
            return mBounds.containsTier(position, WorkingRangeMath.TIER_DISPLAY);
        }
        return tier == WorkingRangeTier.TRAILING
                && mBounds.containsTier(position, WorkingRangeMath.TIER_TRAILING);
    }

    WorkingRangeSubscription subscribe(final OnWorkingRangeListener listener) {
        Objects.requireNonNull(listener, "listener");
        final WorkingRangeSubscription subscription = new WorkingRangeSubscription(this, listener);
        final WorkingRangeSubscription[] current = mSubscriptions;
        final WorkingRangeSubscription[] next = Arrays.copyOf(current, current.length + 1);
        next[current.length] = subscription;
        mSubscriptions = next;
        mPendingInitial++;
        return subscription;
    }

    void remove(final WorkingRangeSubscription subscription) {
        final WorkingRangeSubscription[] current = mSubscriptions;
        final int length = current.length;
        for (int i = 0; i < length; i++) {
            if (current[i] != subscription) {
                continue;
            }
            markInitialized(subscription);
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
        return commitBounds(host, true);
    }

    boolean clear(final View host) {
        mNextBounds.clear();
        return commitBounds(host, true);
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
        mNextBounds.setPrimaryRanges(
                visibleFirst,
                visibleLast,
                displayFirst,
                displayLast,
                preloadFirst,
                preloadLast,
                trailingFirst,
                trailingLast,
                landingFirst,
                landingLast,
                scrollDirection);
        return commitBounds(host, true);
    }

    /** Retire old adapter work without announcing an initial layout to pending observers. */
    void resetBeforeLayout(final View host) {
        mNextBounds.clear();
        commitBounds(host, false);
    }

    private boolean commitBounds(final View host, final boolean settled) {
        // Even an empty-to-empty adapter reset invalidates a queued first snapshot.
        mSettled = settled;
        mDeferred = null;
        final boolean primaryMatches = mBounds.primaryMatches(mNextBounds);
        if (primaryMatches && mBounds.wrapMatches(mNextBounds)) {
            if (!mDispatching && (mInterrupted || (settled && mPendingInitial > 0))) {
                dispatchCurrent(host);
            }
            return false;
        }

        // Keep both sides of this diff stable if an observer computes an identical frame.
        // A nested change advances the generation and cancels the interrupted dispatch.
        final WorkingRangeMath.Bounds scratch = mPrevBounds;
        mPrevBounds = mBounds;
        mBounds = mNextBounds;
        mNextBounds = scratch;

        mDispatchGeneration++;
        if (!primaryMatches) {
            mSnapshotDirty = !mBounds.matchesEmptySnapshot();
            if (!mSnapshotDirty) mCurrentSnapshot = WorkingRangeSnapshot.EMPTY;
        }
        dispatchCurrent(host);
        return true;
    }

    private void dispatchCurrent(final View host) {
        // A callback may subscribe after a nested update. The outermost pass drains new
        // observers against the latest settled bounds. Yield long chains to the next frame
        // instead of recursing or waiting for an unrelated scroll.
        int remaining = 4;
        do {
            dispatchPass(host);
            if (mDispatching || !mSettled || mPendingInitial == 0) return;
        } while (remaining-- > 0);
        if (host != null && mDeferred == null) {
            mDeferred = new InitialDrain(this, host);
            host.postOnAnimation(mDeferred);
        }
    }

    private static final class InitialDrain implements Runnable {
        private final WorkingRangeTracker mTracker;
        private final View mHost;

        InitialDrain(final WorkingRangeTracker tracker, final View host) {
            mTracker = tracker;
            mHost = host;
        }

        @Override
        public void run() {
            if (mTracker.mDeferred != this) return;
            mTracker.mDeferred = null;
            if (mTracker.mPendingInitial > 0 && !mHost.isLayoutRequested()) {
                mTracker.dispatchCurrent(mHost);
            }
        }
    }

    private void dispatchPass(final View host) {
        final WorkingRangeSubscription[] subscribers = mSubscriptions;
        if (subscribers.length == 0) {
            mInterrupted = false;
            return;
        }
        final int generation = mDispatchGeneration;
        final boolean wasDispatching = mDispatching;
        final boolean reconcile = wasDispatching || mInterrupted || mPendingInitial > 0;
        mDispatching = true;
        try {
            if (!notifyChanged(subscribers, host, getCurrentSnapshot(), generation)) return;
            if (reconcile) {
                // A reentrant change may interrupt different observers at different positions.
                // Pending observers have seen no tier callbacks, even if the host has old bounds.
                if (!reconcileAll(subscribers, generation, false)) return;
                if (!reconcileAll(subscribers, generation, true)) return;
            } else {
                dispatchSharedDiff(subscribers, generation);
            }
            if (isDispatchGenerationCurrent(generation)) mInterrupted = false;
        } catch (final Throwable failure) {
            // If the caller recovers, complete undelivered work even on an identical retry.
            mInterrupted = true;
            throw failure;
        } finally {
            mDispatching = wasDispatching;
        }
    }

    private boolean reconcileAll(
            final WorkingRangeSubscription[] subscribers,
            final int generation,
            final boolean entering) {
        for (final WorkingRangeSubscription subscription : subscribers) {
            subscription.reconcile(mPrevBounds, mBounds, generation, entering);
            if (!isDispatchGenerationCurrent(generation)) return false;
        }
        return true;
    }

    private void dispatchSharedDiff(
            final WorkingRangeSubscription[] subscribers, final int generation) {
        mDiffSubscribers = subscribers;
        mDiffGeneration = generation;
        try {
            if (dispatchBoundsDiff(mPrevBounds, mBounds, false)) {
                dispatchBoundsDiff(mBounds, mPrevBounds, true);
            }
        } finally {
            mDiffSubscribers = null;
        }
    }

    private boolean dispatchBoundsDiff(
            final WorkingRangeMath.Bounds source,
            final WorkingRangeMath.Bounds other,
            final boolean entering) {
        return WorkingRangeMath.dispatchTierDiff(
                        this,
                        WorkingRangeMath.TIER_PRELOAD,
                        source.mPreloadFirst,
                        source.mPreloadLast,
                        source.mPreloadWrapFirst,
                        source.mPreloadWrapLast,
                        other.mPreloadFirst,
                        other.mPreloadLast,
                        other.mPreloadWrapFirst,
                        other.mPreloadWrapLast,
                        entering)
                && WorkingRangeMath.dispatchTierDiff(
                        this,
                        WorkingRangeMath.TIER_DISPLAY,
                        source.mDisplayFirst,
                        source.mDisplayLast,
                        source.mDisplayWrapFirst,
                        source.mDisplayWrapLast,
                        other.mDisplayFirst,
                        other.mDisplayLast,
                        other.mDisplayWrapFirst,
                        other.mDisplayWrapLast,
                        entering)
                && WorkingRangeMath.dispatchTierDiff(
                        this,
                        WorkingRangeMath.TIER_TRAILING,
                        source.mTrailingFirst,
                        source.mTrailingLast,
                        source.mTrailingWrapFirst,
                        source.mTrailingWrapLast,
                        other.mTrailingFirst,
                        other.mTrailingLast,
                        other.mTrailingWrapFirst,
                        other.mTrailingWrapLast,
                        entering);
    }

    private void markInitialized(final WorkingRangeSubscription subscription) {
        if (subscription.awaitsInitial()) {
            subscription.markInitialized();
            mPendingInitial--;
        }
    }

    void deliverInitialSnapshot(final WorkingRangeSubscription subscription, final View host) {
        // An enclosing pass will pick up a new subscriber after finishing its captured array.
        if (mDispatching || host == null || subscription == null || !subscription.awaitsInitial())
            return;
        mSettled = true;
        dispatchCurrent(host);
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
            if (!mSettled && subscribers[i].awaitsInitial()) continue;
            final OnWorkingRangeListener listener = subscribers[i].activeListener();
            if (listener == null) {
                continue;
            }
            if (!subscribers[i].beginSnapshot(generation)) continue;
            markInitialized(subscribers[i]);
            if (host != null) listener.onWorkingRangeChanged(host, snapshot);
            if (!isDispatchGenerationCurrent(generation)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean onPosition(final int position, final int tier, final boolean entering) {
        final WorkingRangeSubscription[] subscribers = mDiffSubscribers;
        final WorkingRangeTier rangeTier = TIER_BY_CODE[tier];
        final int generation = mDiffGeneration;
        for (int i = 0; i < subscribers.length; i++) {
            subscribers[i].send(rangeTier, position, entering);
            if (mDispatchGeneration != generation) return false;
        }
        return true;
    }
}
