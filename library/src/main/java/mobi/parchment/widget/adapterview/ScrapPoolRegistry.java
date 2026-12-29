// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.view.View;
import android.widget.Adapter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Per-view-type unbound scrap pool registry with EWMA stage cost estimators and {@link
 * SharedRowPool} handoff.
 */
final class ScrapPoolRegistry {
    static final int MAX_SCRAP_PER_TYPE = 5;

    private static final long COLD_PREPARE_NANOS = 1_000_000L;
    private static final long COLD_CREATE_NANOS = 1_500_000L;
    private static final long COLD_BIND_NANOS = 500_000L;
    private static final long COLD_MEASURE_NANOS = 400_000L;
    private static final long COLD_WARMUP_NANOS = 500_000L;
    private static final long COLD_CREATE_AND_BIND_NANOS = 2_000_000L;
    private static final long COLD_REUSE_BIND_NANOS = 500_000L;

    static final class Pool {
        final ArrayDeque<AdapterViewManager.Entry> mViews = new ArrayDeque<>();
        int mJumpDonors;
        long mPrepareCostNanos = COLD_PREPARE_NANOS;
        int mPrepareSamples;
        long mCreateCostNanos = COLD_CREATE_NANOS;
        int mCreateSamples;
        long mBindCostNanos = COLD_BIND_NANOS;
        int mBindSamples;
        long mMeasureCostNanos = COLD_MEASURE_NANOS;
        int mMeasureSamples;
        long mWarmupCostNanos = COLD_WARMUP_NANOS;
        int mWarmupSamples;
        long mCreateAndBindCostNanos = COLD_CREATE_AND_BIND_NANOS;
        int mCreateAndBindSamples;
        long mReuseBindCostNanos = COLD_REUSE_BIND_NANOS;
        int mReuseBindSamples;

        boolean hasHealthyScrap() {
            if (mViews.isEmpty()) return false;
            if (!mViews.getFirst().mView.hasTransientState()) return true;
            for (final AdapterViewManager.Entry donor : mViews) {
                if (!donor.mView.hasTransientState()) return true;
            }
            return false;
        }

        long estimatePrepareCostNanos() {
            return mPrepareCostNanos;
        }

        long estimateCreateCostNanos() {
            return mCreateCostNanos;
        }

        long estimateBindCostNanos() {
            return mBindCostNanos;
        }

        long estimateMeasureCostNanos(final boolean reused) {
            if (mMeasureSamples > 0) return mMeasureCostNanos;
            if (reused && mReuseBindSamples > 0) {
                return Math.min(COLD_MEASURE_NANOS, Math.max(1L, mReuseBindCostNanos / 4L));
            }
            if (!reused && mCreateAndBindSamples > 0) {
                return Math.min(COLD_MEASURE_NANOS, Math.max(1L, mCreateAndBindCostNanos / 4L));
            }
            return mMeasureCostNanos;
        }

        long estimateWarmupCostNanos() {
            return mWarmupCostNanos;
        }

        long estimateLegacyBindCostNanos(final boolean hasHealthyDonor) {
            if (hasHealthyDonor) {
                return mReuseBindSamples > 0 ? mReuseBindCostNanos : COLD_REUSE_BIND_NANOS;
            }
            return mCreateAndBindCostNanos;
        }

        long estimateLegacyTotalCostNanos(final boolean hasHealthyDonor) {
            if (hasHealthyDonor) {
                if (mReuseBindSamples > 0) {
                    return mReuseBindCostNanos;
                }
                return COLD_REUSE_BIND_NANOS + COLD_MEASURE_NANOS;
            }
            if (mCreateAndBindSamples > 0) {
                return mCreateAndBindCostNanos;
            }
            return COLD_CREATE_AND_BIND_NANOS + COLD_MEASURE_NANOS;
        }

        void recordPrepare(final long cost) {
            mPrepareCostNanos = updateEwma(mPrepareCostNanos, mPrepareSamples, cost);
            if (mPrepareSamples < Integer.MAX_VALUE) mPrepareSamples++;
        }

        void recordCreate(final long cost) {
            mCreateCostNanos = updateEwma(mCreateCostNanos, mCreateSamples, cost);
            if (mCreateSamples < Integer.MAX_VALUE) mCreateSamples++;
        }

        void recordBind(final long cost) {
            mBindCostNanos = updateEwma(mBindCostNanos, mBindSamples, cost);
            if (mBindSamples < Integer.MAX_VALUE) mBindSamples++;
        }

        void recordMeasure(final long cost) {
            mMeasureCostNanos = updateEwma(mMeasureCostNanos, mMeasureSamples, cost);
            if (mMeasureSamples < Integer.MAX_VALUE) mMeasureSamples++;
        }

        void recordWarmup(final long cost) {
            mWarmupCostNanos = updateEwma(mWarmupCostNanos, mWarmupSamples, cost);
            if (mWarmupSamples < Integer.MAX_VALUE) mWarmupSamples++;
        }

        void recordLegacy(final boolean reused, final long cost) {
            if (reused) {
                mReuseBindCostNanos = updateEwma(mReuseBindCostNanos, mReuseBindSamples, cost);
                if (mReuseBindSamples < Integer.MAX_VALUE) mReuseBindSamples++;
            } else {
                mCreateAndBindCostNanos =
                        updateEwma(mCreateAndBindCostNanos, mCreateAndBindSamples, cost);
                if (mCreateAndBindSamples < Integer.MAX_VALUE) mCreateAndBindSamples++;
            }
        }

        private static long updateEwma(
                final long previous, final int previousSamples, final long rawObserved) {
            final long observed = Math.max(1L, rawObserved);
            if (previousSamples == 0) {
                return observed;
            }
            if (observed < previous) {
                final long delta = Math.max(1L, (previous - observed) / 4L);
                return Math.max(observed, previous - delta);
            }
            if (observed == previous) {
                return previous;
            }
            final long effective;
            if (previousSamples >= 2) {
                final long maxSpike =
                        previous > Long.MAX_VALUE / 3L ? Long.MAX_VALUE : previous * 3L;
                effective = Math.min(observed, maxSpike);
            } else {
                effective = observed;
            }
            final long delta = (effective - previous) / 4L;
            return previous + (delta > 0L ? delta : 1L);
        }
    }

    private final List<Pool> mScrap = new ArrayList<>();
    private int mScrapLimit = MAX_SCRAP_PER_TYPE;

    List<Pool> pools() {
        return mScrap;
    }

    int typeCount() {
        return mScrap.size();
    }

    Pool pool(final int viewType) {
        return mScrap.get(viewType);
    }

    Pool poolOrNull(final int viewType) {
        return viewType < 0 || viewType >= mScrap.size() ? null : mScrap.get(viewType);
    }

    int scrapLimit() {
        return mScrapLimit;
    }

    void setScrapLimit(final int limit) {
        mScrapLimit = limit;
    }

    void resetScrapLimit() {
        mScrapLimit = MAX_SCRAP_PER_TYPE;
    }

    int totalScrapCount() {
        int total = 0;
        for (int index = 0; index < mScrap.size(); index++) {
            total += mScrap.get(index).mViews.size();
        }
        return total;
    }

    int remainingCapacity(final Adapter adapter, final int viewType) {
        if (adapter == null || viewType < 0 || viewType >= mScrap.size()) {
            return 0;
        }
        return Math.max(0, mScrapLimit - mScrap.get(viewType).mViews.size());
    }

    boolean canPreserveAllInParentCache() {
        final int poolCount = mScrap.size();
        for (int poolIndex = 0; poolIndex < poolCount; poolIndex++) {
            final ArrayDeque<AdapterViewManager.Entry> views = mScrap.get(poolIndex).mViews;
            for (final AdapterViewManager.Entry entry : views) {
                if (entry.mSharedPool != null
                        || entry.mView instanceof RowLifecycle
                        || entry.mView.hasTransientState()) {
                    return false;
                }
            }
        }
        return true;
    }

    void reserveJumpDonors(final List<AdapterViewManager.Entry> boundEntries) {
        for (int index = 0; index < mScrap.size(); index++) {
            final Pool pool = mScrap.get(index);
            pool.mJumpDonors = 0;
            for (final AdapterViewManager.Entry scrap : pool.mViews) {
                if (!scrap.mView.hasTransientState()) pool.mJumpDonors++;
            }
        }
        for (int index = 0; index < boundEntries.size(); index++) {
            final AdapterViewManager.Entry prior = boundEntries.get(index);
            if (!prior.mView.hasTransientState()) {
                mScrap.get(prior.mType).mJumpDonors++;
            }
        }
    }

    boolean offerWarmedView(
            final AdapterBindingStrategy strategy,
            final int viewType,
            final View view,
            final boolean swapCurrent,
            final int configGeneration) {
        if (view == null) return false;
        if (!swapCurrent
                || strategy.mAdapter == null
                || viewType < 0
                || viewType >= mScrap.size()
                || view.getParent() != null
                || view.isAttachedToWindow()
                || view.hasTransientState()) {
            SharedRowPool.release(view);
            return false;
        }
        final Pool pool = mScrap.get(viewType);
        if (pool.mViews.size() >= mScrapLimit) {
            SharedRowPool.release(view);
            return false;
        }
        final AdapterViewManager.Entry entry = new AdapterViewManager.Entry(view, viewType);
        entry.mConfigGeneration = configGeneration;
        pool.mViews.addLast(entry);
        strategy.registerWarmedDonor(view, viewType);
        return true;
    }

    List<AdapterViewManager.Entry> takeAllForSwap(final int nextTypeCount) {
        List<AdapterViewManager.Entry> oldScrap = null;
        for (int index = 0; index < mScrap.size(); index++) {
            final ArrayDeque<AdapterViewManager.Entry> views = mScrap.get(index).mViews;
            while (!views.isEmpty()) {
                if (oldScrap == null) oldScrap = new ArrayList<>();
                oldScrap.add(views.removeLast());
            }
        }
        mScrap.clear();
        for (int index = 0; index < nextTypeCount; index++) {
            mScrap.add(new Pool());
        }
        return oldScrap;
    }

    List<AdapterViewManager.Entry> drainSharedScrap() {
        List<AdapterViewManager.Entry> shared = null;
        for (int index = 0; index < mScrap.size(); index++) {
            final Iterator<AdapterViewManager.Entry> views = mScrap.get(index).mViews.iterator();
            while (views.hasNext()) {
                final AdapterViewManager.Entry entry = views.next();
                if (entry.mSharedPool != null) {
                    views.remove();
                    if (shared == null) shared = new ArrayList<>();
                    shared.add(entry);
                }
            }
        }
        return shared;
    }

    List<AdapterViewManager.Entry> drainLifecycleAndSharedScrap() {
        List<AdapterViewManager.Entry> retiring = null;
        for (int index = 0; index < mScrap.size(); index++) {
            final Iterator<AdapterViewManager.Entry> views = mScrap.get(index).mViews.iterator();
            while (views.hasNext()) {
                final AdapterViewManager.Entry entry = views.next();
                if (entry.mSharedPool != null || entry.mView instanceof RowLifecycle) {
                    views.remove();
                    if (retiring == null) retiring = new ArrayList<>();
                    retiring.add(entry);
                }
            }
        }
        return retiring;
    }

    boolean hasHealthyDonor(final Pool pool, final SharedRowPool shared, final Context context) {
        if (pool.hasHealthyScrap()) return true;
        return shared != null && context != null && shared.hasDonorFor(context);
    }
}
