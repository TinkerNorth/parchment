// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.view.View;
import android.widget.Adapter;
import java.util.ArrayList;
import java.util.List;

/**
 * Pooled slot table and cleanup registry for reusable {@link PreparedRowJob} instances.
 *
 * <p>Keeps slot lookup, eviction, cancellation, and seamless pickup cleanly separated from the
 * stage-advance scheduling logic in {@link PreparedRowPipeline}.
 */
final class PreparedJobPool {
    private static final int DEFAULT_PREPARATION_CAPACITY = 2;
    private static final int MIN_PREPARATION_CAPACITY = 2;
    private static final int MAX_PREPARATION_CAPACITY = 16;
    private static final int DEFAULT_PREPARED_JOB_LIMIT = 4;
    private static final int MAX_PREPARED_JOBS = 16;

    static final class PartialPickup {
        AdapterViewManager.Entry mS1DonorEntry;
        boolean mS1DonorFromLocalScrap;
        boolean mHasStagedPrepared;
        Object mStagedPrepared;
        SectionAdapter.AsyncPreparation mSectionPrep;

        void reset() {
            mS1DonorEntry = null;
            mS1DonorFromLocalScrap = false;
            mHasStagedPrepared = false;
            mStagedPrepared = null;
            mSectionPrep = null;
        }
    }

    static final class Cleanup {
        private List<PreparedRowJob.AsyncPrepareTask> mTasks;
        private List<AdapterViewManager.Entry> mUnbound;
        private List<AdapterViewManager.Entry> mBound;

        void addTask(final PreparedRowJob.AsyncPrepareTask task) {
            if (mTasks == null) mTasks = new ArrayList<>(4);
            mTasks.add(task);
        }

        void addUnbound(final AdapterViewManager.Entry entry) {
            if (mUnbound == null) mUnbound = new ArrayList<>(4);
            mUnbound.add(entry);
        }

        void addBound(final AdapterViewManager.Entry entry) {
            if (mBound == null) mBound = new ArrayList<>(2);
            mBound.add(entry);
        }

        void retire(
                final BoundAndUpdateCache cache,
                final boolean returnToScrap,
                final int swapGeneration,
                final AdapterViewManager.BindingGeneration generation) {
            if (mTasks != null) {
                for (int index = 0; index < mTasks.size(); index++) {
                    mTasks.get(index).cancel();
                }
            }
            if (mUnbound != null) {
                for (int index = 0; index < mUnbound.size(); index++) {
                    final AdapterViewManager.Entry entry = mUnbound.get(index);
                    if (returnToScrap
                            && cache.isAdapterSwapCurrent(swapGeneration)
                            && generation.isCurrent()) {
                        cache.addUnboundToScrap(entry);
                    } else {
                        cache.retireUnboundEntry(entry);
                    }
                }
            }
            if (mBound != null) {
                for (int index = 0; index < mBound.size(); index++) {
                    final AdapterViewManager.Entry entry = mBound.get(index);
                    if (returnToScrap
                            && cache.isAdapterSwapCurrent(swapGeneration)
                            && generation.isCurrent()) {
                        cache.addToScrap(entry);
                    } else {
                        cache.retireBoundEntry(entry);
                    }
                }
            }
        }
    }

    private final RecyclerEnvironment mEnv;
    private final BoundAndUpdateCache mCache;
    private final RowMeasureCache mMeasure;
    private final ScrapPoolRegistry mScrap;
    private final PartialPickup mPickupScratch = new PartialPickup();
    private PreparedRowJob[] mPreparedJobs;
    private int mPreparedJobLimit = DEFAULT_PREPARED_JOB_LIMIT;
    private int mPreparationCapacity = DEFAULT_PREPARATION_CAPACITY;
    private long mPreparedJobSeq;
    private ItemPreparations<?, ?> mPreparations;

    PreparedJobPool(
            final RecyclerEnvironment env,
            final BoundAndUpdateCache cache,
            final RowMeasureCache measure,
            final ScrapPoolRegistry scrap) {
        mEnv = env;
        mCache = cache;
        mMeasure = measure;
        mScrap = scrap;
    }

    ItemPreparations<?, ?> preparations() {
        return mPreparations;
    }

    PreparedRowJob[] jobs() {
        return mPreparedJobs;
    }

    PartialPickup pickupScratch() {
        return mPickupScratch;
    }

    ItemPreparations<?, ?> swapPreparationsForAdapter(final Adapter adapter) {
        final ItemPreparations<?, ?> oldPreparations = mPreparations;
        mPreparations = ItemPreparations.forAdapter(adapter);
        if (mPreparations != null && mPreparationCapacity != DEFAULT_PREPARATION_CAPACITY) {
            mPreparations.setCapacity(mPreparationCapacity);
        }
        return oldPreparations;
    }

    void setPreparationCapacity(final int capacity) {
        final int clamped =
                Math.max(MIN_PREPARATION_CAPACITY, Math.min(MAX_PREPARATION_CAPACITY, capacity));
        mPreparationCapacity = clamped;
        mPreparedJobLimit = Math.max(DEFAULT_PREPARED_JOB_LIMIT, clamped);
        if (mPreparations != null) {
            mPreparations.setCapacity(clamped);
        }
        if (mPreparedJobs != null) {
            final int swapGeneration = mCache.adapterSwapGeneration();
            final AdapterViewManager.BindingGeneration generation = mCache.mBindings;
            Cleanup cleanup = null;
            for (int index = mPreparedJobLimit; index < mPreparedJobs.length; index++) {
                final PreparedRowJob job = mPreparedJobs[index];
                if (job == null || job.isIdle()) continue;
                cleanup = collectForCleanup(cleanup, job);
                job.reset();
            }
            if (cleanup != null) {
                cleanup.retire(mCache, true, swapGeneration, generation);
            }
        }
    }

    boolean hasPendingPreparedJob(
            final AdapterBindingStrategy strategy, final boolean allowDisplayListWarmup) {
        if (mPreparedJobs == null || strategy.mAdapter == null) return false;
        final AdapterViewManager.BindingGeneration generation = mCache.mBindings;
        final int swapGeneration = mCache.adapterSwapGeneration();
        for (int index = 0; index < mPreparedJobs.length; index++) {
            final PreparedRowJob job = mPreparedJobs[index];
            if (job == null || job.isIdle() || !job.matches(generation, swapGeneration)) continue;
            final int stage = job.mStage;
            if (stage == PreparedRowJob.STAGE_S0_DONE
                    || stage == PreparedRowJob.STAGE_S1_DONE
                    || stage == PreparedRowJob.STAGE_S2_DONE) {
                return true;
            }
            if (allowDisplayListWarmup
                    && stage == PreparedRowJob.STAGE_S3_DONE
                    && PreparedRowJob.supportsDisplayListWarmup()
                    && mCache.hasUnwarmedBoundEntry(job.mPosition, job.mViewType)) {
                return true;
            }
        }
        return false;
    }

    int nextPendingPreparedPosition(
            final AdapterBindingStrategy strategy, final boolean allowDisplayListWarmup) {
        final PreparedRowJob[] jobs = mPreparedJobs;
        if (jobs == null || strategy.mAdapter == null) return LayoutManager.INVALID_POSITION;
        final AdapterViewManager.BindingGeneration generation = mCache.mBindings;
        final int swapGeneration = mCache.adapterSwapGeneration();
        int fallbackS1 = LayoutManager.INVALID_POSITION;
        int fallbackS0 = LayoutManager.INVALID_POSITION;
        int fallbackS3 = LayoutManager.INVALID_POSITION;
        for (int index = 0; index < jobs.length; index++) {
            final PreparedRowJob job = jobs[index];
            if (job == null || job.isIdle() || !job.matches(generation, swapGeneration)) continue;
            final int stage = job.mStage;
            if (stage == PreparedRowJob.STAGE_S2_DONE) return job.mPosition;
            if (stage == PreparedRowJob.STAGE_S1_DONE
                    && fallbackS1 == LayoutManager.INVALID_POSITION) {
                fallbackS1 = job.mPosition;
            } else if (stage == PreparedRowJob.STAGE_S0_DONE
                    && fallbackS0 == LayoutManager.INVALID_POSITION) {
                fallbackS0 = job.mPosition;
            } else if (allowDisplayListWarmup
                    && stage == PreparedRowJob.STAGE_S3_DONE
                    && fallbackS3 == LayoutManager.INVALID_POSITION
                    && PreparedRowJob.supportsDisplayListWarmup()
                    && mCache.hasUnwarmedBoundEntry(job.mPosition, job.mViewType)) {
                fallbackS3 = job.mPosition;
            }
        }
        if (fallbackS1 != LayoutManager.INVALID_POSITION) return fallbackS1;
        if (fallbackS0 != LayoutManager.INVALID_POSITION) return fallbackS0;
        return fallbackS3;
    }

    int nextPendingMeasurePosition(final AdapterBindingStrategy strategy) {
        final PreparedRowJob[] jobs = mPreparedJobs;
        if (jobs == null || strategy.mAdapter == null) return LayoutManager.INVALID_POSITION;
        final AdapterViewManager.BindingGeneration generation = mCache.mBindings;
        final int swapGeneration = mCache.adapterSwapGeneration();
        for (int index = 0; index < jobs.length; index++) {
            final PreparedRowJob job = jobs[index];
            if (job != null
                    && !job.isIdle()
                    && job.matches(generation, swapGeneration)
                    && job.mStage == PreparedRowJob.STAGE_S2_DONE) {
                return job.mPosition;
            }
        }
        return LayoutManager.INVALID_POSITION;
    }

    boolean cancelPreparedJob(final int position) {
        final PreparedRowJob job = findPreparedJob(position);
        if (job != null) {
            cancelSingleJob(job, true);
            return true;
        }
        return false;
    }

    boolean cancelNonWarmupPreparedJob(final int position) {
        final PreparedRowJob job = findPreparedJob(position);
        if (job != null && job.mStage != PreparedRowJob.STAGE_S3_DONE) {
            cancelSingleJob(job, true);
            return true;
        }
        return false;
    }

    void clearDisplayListWarmupJobs() {
        if (mPreparedJobs == null) return;
        for (int index = 0; index < mPreparedJobs.length; index++) {
            final PreparedRowJob job = mPreparedJobs[index];
            if (job != null && job.mStage == PreparedRowJob.STAGE_S3_DONE) {
                job.reset();
            }
        }
    }

    void clearS3DoneJob(final int position) {
        if (mPreparedJobs == null) return;
        for (int index = 0; index < mPreparedJobs.length; index++) {
            final PreparedRowJob job = mPreparedJobs[index];
            if (job != null
                    && job.mStage == PreparedRowJob.STAGE_S3_DONE
                    && job.mPosition == position) {
                job.reset();
            }
        }
    }

    boolean hasIncompleteUiJob(
            final AdapterBindingStrategy strategy,
            final int position,
            final boolean allowDisplayListWarmup) {
        if (mPreparedJobs == null || strategy.mAdapter == null || position < 0) return false;
        final PreparedRowJob job = findPreparedJob(position);
        if (job == null
                || job.mGeneration != mCache.mBindings
                || !mCache.isAdapterSwapCurrent(job.mSwapGeneration)) {
            return false;
        }
        final int stage = job.mStage;
        if (stage == PreparedRowJob.STAGE_S1_DONE || stage == PreparedRowJob.STAGE_S2_DONE) {
            return true;
        }
        return allowDisplayListWarmup
                && stage == PreparedRowJob.STAGE_S3_DONE
                && PreparedRowJob.supportsDisplayListWarmup()
                && mCache.hasUnwarmedBoundEntry(job.mPosition, job.mViewType);
    }

    void cancelPreparedContent(final boolean returnToScrap) {
        if (mPreparations != null) mPreparations.clear();
        final Cleanup cleanup = extractAllPreparedJobs();
        if (cleanup != null) {
            cleanup.retire(mCache, returnToScrap, mCache.adapterSwapGeneration(), mCache.mBindings);
        }
    }

    void cancelPreparedJobsOutside(
            final WorkingRangeTracker tracker,
            final int keepFirst,
            final int keepLast,
            final int landingFirst,
            final int landingLast) {
        if (mPreparations != null) {
            mPreparations.cancelOutside(tracker, keepFirst, keepLast, landingFirst, landingLast);
        }
        if (mPreparedJobs == null) return;
        final Cleanup cleanup =
                extractPreparedJobsOutside(tracker, keepFirst, keepLast, landingFirst, landingLast);
        if (cleanup != null) {
            cleanup.retire(mCache, true, mCache.adapterSwapGeneration(), mCache.mBindings);
        }
    }

    Cleanup extractAllPreparedJobs() {
        if (mPreparedJobs == null) return null;
        Cleanup cleanup = null;
        for (int index = 0; index < mPreparedJobs.length; index++) {
            final PreparedRowJob job = mPreparedJobs[index];
            if (job == null || job.isIdle()) continue;
            cleanup = collectForCleanup(cleanup, job);
            job.reset();
        }
        return cleanup;
    }

    View pickupPreparedForObtain(
            final int position,
            final int type,
            final int widthMeasureSpec,
            final int heightMeasureSpec,
            final boolean measureOnAttach,
            final AdapterViewManager.BindingGeneration generation,
            final int swapGeneration,
            final ScrapPoolRegistry.Pool pool,
            final PartialPickup outPickup,
            final boolean[] outInvalidated) {
        outPickup.reset();
        outInvalidated[0] = false;
        final PreparedRowJob job = findPreparedJob(position);
        if (job == null) return null;
        if (!job.matches(generation, swapGeneration)
                || job.mViewType != type
                || job.mStage == PreparedRowJob.STAGE_S3_DONE) {
            cancelSingleJob(job, true);
            if (!generation.isCurrent()) outInvalidated[0] = true;
            return null;
        }
        if (job.mStage == PreparedRowJob.STAGE_S2_DONE) {
            final AdapterViewManager.Entry boundEntry = job.mEntry;
            job.reset();
            if (boundEntry != null
                    && !boundEntry.mView.hasTransientState()
                    && boundEntry.mConfigGeneration == mCache.configGeneration()) {
                final long measureStart = pool != null ? mEnv.nanoTime() : 0L;
                final boolean didMeasure =
                        mMeasure.takeViewMeasured(
                                boundEntry,
                                widthMeasureSpec,
                                heightMeasureSpec,
                                false,
                                measureOnAttach);
                if (didMeasure && pool != null) {
                    pool.recordMeasure(mEnv.nanoTime() - measureStart);
                }
                return boundEntry.mView;
            }
            if (boundEntry != null) {
                mCache.releaseBound(boundEntry.mView);
                if (!generation.isCurrent()) outInvalidated[0] = true;
            }
            return null;
        }
        if (job.mStage == PreparedRowJob.STAGE_S1_DONE) {
            final AdapterViewManager.Entry s1Entry = job.mEntry;
            outPickup.mS1DonorFromLocalScrap = job.mDonorFromLocalScrap;
            outPickup.mHasStagedPrepared = job.mHasStagedPrepared;
            outPickup.mStagedPrepared = job.mPreparedPayload;
            outPickup.mSectionPrep = job.mSectionPrep;
            job.reset();
            if (s1Entry != null
                    && (s1Entry.mView.hasTransientState()
                            || s1Entry.mConfigGeneration != mCache.configGeneration())) {
                mCache.retireUnboundEntry(s1Entry);
                if (!generation.isCurrent()) outInvalidated[0] = true;
            } else {
                outPickup.mS1DonorEntry = s1Entry;
            }
        } else if (job.mStage == PreparedRowJob.STAGE_S0_DONE) {
            outPickup.mHasStagedPrepared = job.mHasStagedPrepared;
            outPickup.mStagedPrepared = job.mPreparedPayload;
            outPickup.mSectionPrep = job.mSectionPrep;
            job.reset();
        } else if (job.mStage == PreparedRowJob.STAGE_S0_PENDING) {
            final PreparedRowJob.AsyncPrepareTask task = job.mAsyncTask;
            final SectionAdapter.AsyncPreparation capturedPrep = job.mSectionPrep;
            job.reset();
            if (task != null) {
                if (task.isDone() && task.succeeded()) {
                    outPickup.mHasStagedPrepared = true;
                    outPickup.mStagedPrepared = task.result();
                    outPickup.mSectionPrep = capturedPrep;
                    if (pool != null && task.elapsedNanos() > 0L) {
                        pool.recordPrepare(task.elapsedNanos());
                    }
                } else {
                    task.cancel();
                }
            }
        }
        return null;
    }

    PreparedRowJob findPreparedJob(final int position) {
        if (mPreparedJobs == null) return null;
        for (int index = 0; index < mPreparedJobs.length; index++) {
            final PreparedRowJob job = mPreparedJobs[index];
            if (job != null && !job.isIdle() && job.mPosition == position) return job;
        }
        return null;
    }

    PreparedRowJob findCurrentJob(final int position, final int type) {
        final PreparedRowJob job = findPreparedJob(position);
        if (job == null) return null;
        if (job.mGeneration == mCache.mBindings
                && mCache.isAdapterSwapCurrent(job.mSwapGeneration)
                && job.mViewType == type) {
            return job;
        }
        return null;
    }

    PreparedRowJob findJobByStage(final int stage) {
        if (mPreparedJobs == null) return null;
        for (int index = 0; index < mPreparedJobs.length; index++) {
            final PreparedRowJob job = mPreparedJobs[index];
            if (job != null && job.mStage == stage) return job;
        }
        return null;
    }

    boolean isJobStillOwned(
            final PreparedRowJob job,
            final long jobSeq,
            final AdapterViewManager.BindingGeneration generation,
            final int swapGeneration) {
        return job != null
                && !job.isIdle()
                && job.mSeq == jobSeq
                && job.matches(generation, swapGeneration)
                && generation.isCurrent()
                && mCache.mPrefetchCount != 0
                && mCache.isAdapterSwapCurrent(swapGeneration);
    }

    static boolean isJobSlotMatching(
            final PreparedRowJob job,
            final long jobSeq,
            final AdapterViewManager.BindingGeneration generation,
            final int swapGeneration) {
        return job != null
                && !job.isIdle()
                && job.mSeq == jobSeq
                && job.matches(generation, swapGeneration);
    }

    static void resetJobIfMatching(
            final PreparedRowJob job,
            final long jobSeq,
            final AdapterViewManager.BindingGeneration generation,
            final int swapGeneration) {
        if (isJobSlotMatching(job, jobSeq, generation, swapGeneration)) {
            job.reset();
        }
    }

    PreparedRowJob acquireSlot(
            final int position,
            final int viewType,
            final int widthSpec,
            final int heightSpec,
            final AdapterViewManager.BindingGeneration generation,
            final int swapGeneration,
            final boolean allowEvictingWork) {
        if (mPreparedJobs == null) mPreparedJobs = new PreparedRowJob[MAX_PREPARED_JOBS];
        final PreparedRowJob[] jobs = mPreparedJobs;
        final int limit = Math.min(mPreparedJobLimit, jobs.length);
        PreparedRowJob idle = null;
        PreparedRowJob stale = null;
        PreparedRowJob s3Done = null;
        PreparedRowJob oldestS0 = null;
        PreparedRowJob oldestS1 = null;

        for (int index = 0; index < limit; index++) {
            PreparedRowJob slot = jobs[index];
            if (slot == null) {
                slot = new PreparedRowJob();
                jobs[index] = slot;
            }
            if (slot.isIdle()) {
                idle = slot;
                break;
            }
            if (!slot.matches(generation, swapGeneration)) {
                stale = slot;
            } else if (slot.mStage == PreparedRowJob.STAGE_S3_DONE) {
                if (s3Done == null || slot.mSeq < s3Done.mSeq) s3Done = slot;
            } else if (allowEvictingWork
                    && (slot.mStage == PreparedRowJob.STAGE_S0_PENDING
                            || slot.mStage == PreparedRowJob.STAGE_S0_DONE)) {
                if (oldestS0 == null || slot.mSeq < oldestS0.mSeq) oldestS0 = slot;
            } else if (allowEvictingWork && slot.mStage == PreparedRowJob.STAGE_S1_DONE) {
                if (oldestS1 == null || slot.mSeq < oldestS1.mSeq) oldestS1 = slot;
            }
        }
        final PreparedRowJob chosen =
                idle != null
                        ? idle
                        : stale != null
                                ? stale
                                : s3Done != null
                                        ? s3Done
                                        : allowEvictingWork
                                                ? (oldestS0 != null ? oldestS0 : oldestS1)
                                                : null;
        if (chosen == null) return null;
        if (!chosen.isIdle()) {
            cancelSingleJob(chosen, true);
            if (!generation.isCurrent()
                    || mCache.mPrefetchCount == 0
                    || !mCache.isAdapterSwapCurrent(swapGeneration)
                    || !chosen.isIdle()) {
                return null;
            }
        }
        chosen.init(
                position,
                viewType,
                widthSpec,
                heightSpec,
                generation,
                swapGeneration,
                ++mPreparedJobSeq);
        return chosen;
    }

    void cancelSingleJob(final PreparedRowJob job, final boolean returnToScrap) {
        if (job == null || job.isIdle()) return;
        final int jobSwapGen = job.mSwapGeneration;
        final AdapterViewManager.BindingGeneration jobGen = job.mGeneration;
        final PreparedRowJob.AsyncPrepareTask task = job.mAsyncTask;
        final AdapterViewManager.Entry entry = job.mEntry;
        final int stage = job.mStage;
        job.reset();
        if (task != null) task.cancel();
        if (entry == null) return;
        if (stage == PreparedRowJob.STAGE_S1_DONE) {
            if (returnToScrap
                    && mCache.isAdapterSwapCurrent(jobSwapGen)
                    && jobGen != null
                    && jobGen.isCurrent()) {
                mCache.addUnboundToScrap(entry);
            } else {
                mCache.retireUnboundEntry(entry);
            }
        } else if (stage == PreparedRowJob.STAGE_S2_DONE) {
            if (returnToScrap
                    && mCache.isAdapterSwapCurrent(jobSwapGen)
                    && jobGen != null
                    && jobGen.isCurrent()) {
                mCache.addToScrap(entry);
            } else {
                mCache.retireBoundEntry(entry);
            }
        }
    }

    private Cleanup extractPreparedJobsOutside(
            final WorkingRangeTracker tracker,
            final int keepFirst,
            final int keepLast,
            final int landingFirst,
            final int landingLast) {
        if (mPreparedJobs == null) return null;
        Cleanup cleanup = null;
        for (int index = 0; index < mPreparedJobs.length; index++) {
            final PreparedRowJob job = mPreparedJobs[index];
            if (job == null || job.isIdle()) continue;
            final int pos = job.mPosition;
            final boolean inKeep =
                    tracker != null
                            ? tracker.containsAnyWorkingPosition(pos)
                            : keepFirst >= 0 && pos >= keepFirst && pos <= keepLast;
            final boolean inLanding =
                    landingFirst >= 0
                            && landingLast >= landingFirst
                            && pos >= landingFirst
                            && pos <= landingLast;
            if (inKeep || inLanding) continue;
            cleanup = collectForCleanup(cleanup, job);
            job.reset();
        }
        return cleanup;
    }

    private static Cleanup collectForCleanup(final Cleanup existing, final PreparedRowJob job) {
        Cleanup cleanup = existing;
        if (job.mAsyncTask != null) {
            if (cleanup == null) cleanup = new Cleanup();
            cleanup.addTask(job.mAsyncTask);
        }
        if (job.mEntry != null) {
            if (job.mStage == PreparedRowJob.STAGE_S1_DONE) {
                if (cleanup == null) cleanup = new Cleanup();
                cleanup.addUnbound(job.mEntry);
            } else if (job.mStage == PreparedRowJob.STAGE_S2_DONE) {
                if (cleanup == null) cleanup = new Cleanup();
                cleanup.addBound(job.mEntry);
            }
        }
        return cleanup;
    }

    long estimateRemainingPrepNanos(final AdapterBindingStrategy strategy, final int position) {
        if (strategy.mAdapter == null || position < 0 || position >= strategy.count()) return 0L;
        final int type = strategy.itemViewType(position);
        if (type == Adapter.IGNORE_ITEM_VIEW_TYPE || type < 0 || type >= mScrap.typeCount()) {
            return 0L;
        }
        if (mCache.hasBoundEntry(position, type)) return 0L;
        final ScrapPoolRegistry.Pool pool = mScrap.pool(type);
        final PreparedRowJob job = findCurrentJob(position, type);
        if (job != null) {
            switch (job.mStage) {
                case PreparedRowJob.STAGE_S2_DONE:
                    return pool.estimateMeasureCostNanos(job.mReusedDonor);
                case PreparedRowJob.STAGE_S1_DONE:
                    return pool.estimateBindCostNanos()
                            + pool.estimateMeasureCostNanos(job.mReusedDonor);
                case PreparedRowJob.STAGE_S0_DONE:
                    return estimateUiPrepNanosFor(strategy, position, type, pool);
                case PreparedRowJob.STAGE_S0_PENDING:
                    final boolean done =
                            job.mUsesItemPreparations
                                    ? (mPreparations != null && mPreparations.isReady(position))
                                    : (job.mAsyncTask != null && job.mAsyncTask.isDone());
                    final long uiCost = estimateUiPrepNanosFor(strategy, position, type, pool);
                    return done ? uiCost : pool.estimatePrepareCostNanos() + uiCost;
                default:
                    break;
            }
        }
        final long uiCost = estimateUiPrepNanosFor(strategy, position, type, pool);
        final boolean needsS0 =
                (mPreparations != null
                                && mPreparations.supportsPosition(position)
                                && !mPreparations.isReady(position))
                        || strategy.supportsStagedAsyncPreparation(position);
        return needsS0 ? pool.estimatePrepareCostNanos() + uiCost : uiCost;
    }

    long estimateUiPrepNanos(final AdapterBindingStrategy strategy, final int position) {
        if (strategy.mAdapter == null || position < 0 || position >= strategy.count()) return 0L;
        final int type = strategy.itemViewType(position);
        if (type == Adapter.IGNORE_ITEM_VIEW_TYPE || type < 0 || type >= mScrap.typeCount()) {
            return 0L;
        }
        if (mCache.hasBoundEntry(position, type)) return 0L;
        final ScrapPoolRegistry.Pool pool = mScrap.pool(type);
        final PreparedRowJob job = findCurrentJob(position, type);
        if (job != null) {
            if (job.mStage == PreparedRowJob.STAGE_S2_DONE) {
                return pool.estimateMeasureCostNanos(job.mReusedDonor);
            }
            if (job.mStage == PreparedRowJob.STAGE_S1_DONE) {
                return pool.estimateBindCostNanos()
                        + pool.estimateMeasureCostNanos(job.mReusedDonor);
            }
        }
        return estimateUiPrepNanosFor(strategy, position, type, pool);
    }

    private long estimateUiPrepNanosFor(
            final AdapterBindingStrategy strategy,
            final int position,
            final int type,
            final ScrapPoolRegistry.Pool pool) {
        final SharedRowPool shared = strategy.sharedPool(type);
        final ChildCacheLifecycleHook hook = mCache.lifecycleHook();
        final Context context = hook == null ? null : hook.hostContext();
        final boolean hasDonor = hasHealthyDonorForPrefetch(pool, shared, type, context);
        if (strategy.supportsStagedViewCreation(position)) {
            final long createCost = hasDonor ? 0L : pool.estimateCreateCostNanos();
            return createCost
                    + pool.estimateBindCostNanos()
                    + pool.estimateMeasureCostNanos(hasDonor);
        }
        return pool.estimateLegacyTotalCostNanos(hasDonor);
    }

    boolean hasHealthyDonorForPrefetch(
            final ScrapPoolRegistry.Pool pool,
            final SharedRowPool shared,
            final int type,
            final Context context) {
        if (mScrap.hasHealthyDonor(pool, shared, context)) return true;
        return prefetchEviction(pool, type) != null;
    }

    AdapterViewManager.Entry prefetchEviction(final ScrapPoolRegistry.Pool pool, final int type) {
        final int limit = mCache.capacity();
        if (!pool.mViews.isEmpty()
                || mCache.mPriorBindingBudget != BoundAndUpdateCache.NO_BOUND_JUMP
                || mCache.mUpdateScrap != null
                || mCache.mJumpTarget != null
                || mCache.mBound.isEmpty()
                || mCache.mBound.size() < limit) return null;
        final int victim = mCache.mBoundCache.selectEvictionIndex(mCache.mBound, 0, limit, false);
        if (victim < 0) return null;
        final AdapterViewManager.Entry candidate = mCache.mBound.get(victim);
        return candidate.mType == type && !candidate.mView.hasTransientState() ? candidate : null;
    }

    boolean offerPrefetchEviction(
            final AdapterViewManager.Entry donor,
            final ScrapPoolRegistry.Pool pool,
            final AdapterViewManager.BindingGeneration generation) {
        final int limit = mCache.capacity();
        int victim = mCache.mBoundCache.selectEvictionIndex(mCache.mBound, 0, limit, true);
        if (victim < 0 || victim >= mCache.mBound.size() || mCache.mBound.get(victim) != donor) {
            victim = mCache.mBound.indexOf(donor);
            if (victim < 0) return false;
        }
        mCache.removeBound(victim);
        mCache.mBoundCache.recordEviction(donor.mPosition);
        mCache.onTeardownParentBoundCache(donor.mView);
        mCache.finalizeDetached(donor.mView);
        if (!(generation.isCurrent() && mCache.mPrefetchCount != 0)
                || donor.mView.hasTransientState()) {
            mCache.retireBoundEntry(donor);
            return false;
        }
        BoundAndUpdateCache.unbind(donor.mView);
        if (!(generation.isCurrent() && mCache.mPrefetchCount != 0)
                || donor.mView.hasTransientState()) {
            mCache.retireUnboundEntry(donor);
            return false;
        }
        pool.mViews.addFirst(donor);
        return true;
    }
}
