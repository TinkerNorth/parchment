// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;
import java.util.concurrent.Executor;

/**
 * Interruptible 5-stage prefetch scheduler ({@code S0}–{@code S4}) advancing {@link PreparedRowJob}
 * work within per-frame deadlines.
 */
final class PreparedRowPipeline {
    private final RecyclerEnvironment mEnv;
    private final BoundAndUpdateCache mCache;
    private final RowMeasureCache mMeasure;
    private final ScrapPoolRegistry mScrap;
    private final PreparedJobPool mJobs;
    private Executor mStagedPrepareExecutor;

    PreparedRowPipeline(
            final RecyclerEnvironment env,
            final BoundAndUpdateCache cache,
            final RowMeasureCache measure,
            final ScrapPoolRegistry scrap,
            final PreparedJobPool jobs) {
        mEnv = env;
        mCache = cache;
        mMeasure = measure;
        mScrap = scrap;
        mJobs = jobs;
    }

    void setStagedPrepareExecutorForTest(final Executor executor) {
        mStagedPrepareExecutor = executor;
    }

    boolean prepareWorkerOnly(
            final AdapterBindingStrategy strategy,
            final int position,
            final int widthSpec,
            final int heightSpec) {
        if (mCache.mPrefetchCount == 0 || strategy.mAdapter == null || position < 0) return false;
        final AdapterViewManager.BindingGeneration generation = mCache.mBindings;
        final int swapGeneration = mCache.adapterSwapGeneration();
        if (position >= strategy.count() || !canPrefetch(generation)) return false;
        final int type = strategy.itemViewType(position);
        if (type < 0
                || type >= mScrap.typeCount()
                || !canPrefetch(generation)
                || !mCache.isAdapterSwapCurrent(swapGeneration)) {
            return false;
        }
        if (mCache.hasBoundEntry(position, type)) return false;
        final ItemPreparations<?, ?> preps = mJobs.preparations();
        if (preps != null) {
            final boolean ready = preps.readyForView(position, widthSpec, heightSpec);
            if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                return false;
            }
            if (!ready) {
                PreparedRowJob job = mJobs.findPreparedJob(position);
                if (job != null
                        && (!job.matches(generation, swapGeneration) || job.mViewType != type)) {
                    mJobs.cancelSingleJob(job, true);
                    if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                        return false;
                    }
                    job = null;
                }
                if (job == null) {
                    job =
                            mJobs.acquireSlot(
                                    position,
                                    type,
                                    widthSpec,
                                    heightSpec,
                                    generation,
                                    swapGeneration,
                                    true);
                }
                if (job != null && job.mStage < PreparedRowJob.STAGE_S0_DONE) {
                    job.mUsesItemPreparations = true;
                    job.mStage = PreparedRowJob.STAGE_S0_PENDING;
                }
                return true;
            }
            if (preps.hasPendingOrReady(position)) return true;
        }
        if (!strategy.supportsStagedAsyncPreparation(position)
                || !canPrefetch(generation)
                || !mCache.isAdapterSwapCurrent(swapGeneration)) {
            return false;
        }
        PreparedRowJob job = mJobs.findPreparedJob(position);
        if (job != null) {
            if (!job.matches(generation, swapGeneration)
                    || job.mViewType != type
                    || job.mStage == PreparedRowJob.STAGE_S3_DONE) {
                mJobs.cancelSingleJob(job, true);
                if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                    return false;
                }
                job = null;
            } else {
                return true;
            }
        }
        job =
                mJobs.acquireSlot(
                        position, type, widthSpec, heightSpec, generation, swapGeneration, true);
        if (job == null) return false;
        final long jobSeq = job.mSeq;
        if (!dispatchAsyncPrepare(strategy, job, position)) {
            PreparedJobPool.resetJobIfMatching(job, jobSeq, generation, swapGeneration);
            return false;
        }
        return true;
    }

    boolean prefetchStep(
            final AdapterBindingStrategy strategy,
            final ViewGroup parent,
            final int position,
            final int widthSpec,
            final int heightSpec,
            final long deadlineNanos,
            final boolean allowDisplayListWarmup) {
        if (mCache.mPrefetchCount == 0 || strategy.mAdapter == null) return false;
        final AdapterViewManager.BindingGeneration generation = mCache.mBindings;
        final int swapGeneration = mCache.adapterSwapGeneration();
        boolean didWork = false;

        final PreparedRowJob pendingMeasure = mJobs.findJobByStage(PreparedRowJob.STAGE_S2_DONE);
        if (pendingMeasure != null) {
            if (!pendingMeasure.matches(generation, swapGeneration)
                    || pendingMeasure.mEntry == null
                    || pendingMeasure.mEntry.mView.hasTransientState()) {
                mJobs.cancelSingleJob(pendingMeasure, true);
                if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                    return false;
                }
            } else {
                if (position >= 0 && pendingMeasure.mPosition == position) {
                    pendingMeasure.mWidthSpec = widthSpec;
                    pendingMeasure.mHeightSpec = heightSpec;
                }
                final int pendingResult =
                        finishMeasureStage(
                                pendingMeasure,
                                generation,
                                swapGeneration,
                                deadlineNanos,
                                allowDisplayListWarmup,
                                0L,
                                false,
                                0L);
                if (pendingResult <= 0) return false;
                didWork = true;
                if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                    return false;
                }
            }
        }

        if (position < 0) {
            if (allowDisplayListWarmup
                    && PreparedRowJob.supportsDisplayListWarmup()
                    && canPrefetch(generation)
                    && mCache.isAdapterSwapCurrent(swapGeneration)
                    && tryFinishPendingWarmup(generation, swapGeneration, deadlineNanos)) {
                didWork = true;
            }
            return didWork;
        }
        if (position >= strategy.count()
                || !canPrefetch(generation)
                || !mCache.isAdapterSwapCurrent(swapGeneration)) {
            return didWork;
        }
        final int type = strategy.itemViewType(position);
        if (type < 0
                || type >= mScrap.typeCount()
                || !canPrefetch(generation)
                || !mCache.isAdapterSwapCurrent(swapGeneration)) {
            return didWork;
        }

        final int cached = mCache.cachedIndex(position, type, generation);
        if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) return false;
        if (cached >= 0) {
            return finishCachedPrefetchWarmup(
                    position,
                    type,
                    generation,
                    swapGeneration,
                    deadlineNanos,
                    allowDisplayListWarmup);
        }

        PreparedRowJob job = mJobs.findPreparedJob(position);
        long jobSeq = 0L;
        if (job != null) {
            if (!job.matches(generation, swapGeneration)
                    || job.mViewType != type
                    || job.mStage == PreparedRowJob.STAGE_S3_DONE) {
                mJobs.cancelSingleJob(job, true);
                if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                    return false;
                }
                job = null;
            } else {
                job.mWidthSpec = widthSpec;
                job.mHeightSpec = heightSpec;
                jobSeq = job.mSeq;
            }
        }

        final ScrapPoolRegistry.Pool pool = mScrap.pool(type);
        final ItemPreparations<?, ?> preps = mJobs.preparations();

        // S0 (PREPARE_DATA)
        if (job == null || job.mStage == PreparedRowJob.STAGE_S0_PENDING) {
            if (preps != null && (job == null || job.mUsesItemPreparations)) {
                if (mEnv.nanoTime() >= deadlineNanos) return didWork;
                final boolean ready = preps.readyForView(position, widthSpec, heightSpec);
                if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                    return false;
                }
                if (job != null
                        && !mJobs.isJobStillOwned(job, jobSeq, generation, swapGeneration)) {
                    job = null;
                    jobSeq = 0L;
                }
                if (!ready) {
                    if (job == null) {
                        job =
                                mJobs.acquireSlot(
                                        position,
                                        type,
                                        widthSpec,
                                        heightSpec,
                                        generation,
                                        swapGeneration,
                                        true);
                    }
                    if (job != null) {
                        job.mUsesItemPreparations = true;
                        job.mStage = PreparedRowJob.STAGE_S0_PENDING;
                    }
                    return true;
                }
                if (job != null && job.mUsesItemPreparations) {
                    job.mStage = PreparedRowJob.STAGE_S0_DONE;
                }
            }
            if (job == null || job.mStage == PreparedRowJob.STAGE_S0_PENDING) {
                final boolean supportsAsync = strategy.supportsStagedAsyncPreparation(position);
                if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                    return false;
                }
                if (job != null
                        && !mJobs.isJobStillOwned(job, jobSeq, generation, swapGeneration)) {
                    job = null;
                    jobSeq = 0L;
                }
                if (supportsAsync) {
                    if (job != null && job.mAsyncTask != null) {
                        if (!job.mAsyncTask.isDone()) return true;
                        harvestStagedAsyncTask(job, pool);
                    } else {
                        if (mEnv.nanoTime() >= deadlineNanos) return didWork;
                        if (job == null) {
                            job =
                                    mJobs.acquireSlot(
                                            position,
                                            type,
                                            widthSpec,
                                            heightSpec,
                                            generation,
                                            swapGeneration,
                                            true);
                            if (job == null) return didWork;
                            jobSeq = job.mSeq;
                        }
                        if (dispatchAsyncPrepare(strategy, job, position)) return true;
                        if (!canPrefetch(generation)
                                || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                            return false;
                        }
                        if (!mJobs.isJobStillOwned(job, jobSeq, generation, swapGeneration)) {
                            job = null;
                            jobSeq = 0L;
                        }
                    }
                }
            }
        }

        final SharedRowPool shared = strategy.sharedPool(type);
        if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) return false;
        final boolean stagedCreate = strategy.supportsStagedViewCreation(position);
        if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) return false;
        if (job != null && !mJobs.isJobStillOwned(job, jobSeq, generation, swapGeneration)) {
            job = null;
            jobSeq = 0L;
        }
        if (job != null
                && job.mStage == PreparedRowJob.STAGE_S1_DONE
                && (job.mEntry == null || job.mEntry.mView.hasTransientState())) {
            mJobs.cancelSingleJob(job, true);
            if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                return false;
            }
            job = null;
            jobSeq = 0L;
        }

        // S1 (CREATE_VIEW)
        final boolean hasS1Entry = job != null && job.mStage == PreparedRowJob.STAGE_S1_DONE;
        long cachedNow = 0L;
        boolean hasCachedNow = false;
        if (!hasS1Entry && stagedCreate) {
            final boolean donorAvailable =
                    mJobs.hasHealthyDonorForPrefetch(pool, shared, type, parent.getContext());
            if (!donorAvailable) {
                final long beforeCreate = mEnv.nanoTime();
                if (deadlineNanos - beforeCreate <= pool.estimateCreateCostNanos()) return didWork;
                final View created = strategy.createStagedView(parent, position, type);
                final long afterCreate = mEnv.nanoTime();
                if (created == null) return false;
                if (!canPrefetch(generation)
                        || !mCache.isAdapterSwapCurrent(swapGeneration)
                        || created.hasTransientState()) {
                    mCache.finalizeDetached(created);
                    BoundAndUpdateCache.release(created);
                    return false;
                }
                pool.recordCreate(afterCreate - beforeCreate);
                if (job != null
                        && !mJobs.isJobStillOwned(job, jobSeq, generation, swapGeneration)) {
                    job = null;
                    jobSeq = 0L;
                }
                final AdapterViewManager.Entry s1Entry =
                        new AdapterViewManager.Entry(created, type);
                s1Entry.mConfigGeneration = mCache.configGeneration();
                s1Entry.mSharedPool = shared;
                s1Entry.mHostContext = shared == null ? null : parent.getContext();
                if (job == null) {
                    if (mJobs.findPreparedJob(position) != null) {
                        mCache.addUnboundToScrap(s1Entry);
                        return true;
                    }
                    job =
                            mJobs.acquireSlot(
                                    position,
                                    type,
                                    widthSpec,
                                    heightSpec,
                                    generation,
                                    swapGeneration,
                                    true);
                    if (job == null) {
                        mCache.addUnboundToScrap(s1Entry);
                        return true;
                    }
                    jobSeq = job.mSeq;
                }
                job.mEntry = s1Entry;
                job.mReusedDonor = false;
                job.mDonorFromLocalScrap = false;
                job.mStage = PreparedRowJob.STAGE_S1_DONE;
                didWork = true;
                cachedNow = afterCreate;
                hasCachedNow = true;
            }
        }

        // S2 (BIND_VIEW) + S3 (MEASURE) + S4 (WARMUP)
        return runBindMeasureAndWarmupStages(
                strategy,
                parent,
                position,
                type,
                widthSpec,
                heightSpec,
                deadlineNanos,
                allowDisplayListWarmup,
                generation,
                swapGeneration,
                pool,
                shared,
                stagedCreate,
                job,
                jobSeq,
                didWork,
                hasCachedNow,
                cachedNow);
    }

    private boolean finishCachedPrefetchWarmup(
            final int position,
            final int type,
            final AdapterViewManager.BindingGeneration generation,
            final int swapGeneration,
            final long deadlineNanos,
            final boolean allowDisplayListWarmup) {
        final PreparedRowJob existing = mJobs.findPreparedJob(position);
        if (existing != null && existing.mStage != PreparedRowJob.STAGE_S3_DONE) {
            mJobs.cancelSingleJob(existing, true);
            if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                return false;
            }
        }
        if (allowDisplayListWarmup && PreparedRowJob.supportsDisplayListWarmup()) {
            final int liveIdx = mCache.cachedIndex(position, type, generation);
            if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                return false;
            }
            if (liveIdx >= 0) {
                final AdapterViewManager.Entry bound = mCache.mBound.get(liveIdx);
                if (!bound.mDisplayListWarmed
                        && bound.mMeasured
                        && !bound.mView.hasTransientState()) {
                    final ScrapPoolRegistry.Pool pool = mScrap.pool(type);
                    final long now = mEnv.nanoTime();
                    if (deadlineNanos - now > pool.estimateWarmupCostNanos()) {
                        mJobs.clearS3DoneJob(position);
                        runWarmupStage(bound, pool, now, generation, swapGeneration);
                    }
                } else {
                    mJobs.clearS3DoneJob(position);
                }
            }
            if (canPrefetch(generation) && mCache.isAdapterSwapCurrent(swapGeneration)) {
                tryFinishPendingWarmup(generation, swapGeneration, deadlineNanos);
            }
        } else {
            mJobs.clearS3DoneJob(position);
        }
        return true;
    }

    private boolean runBindMeasureAndWarmupStages(
            final AdapterBindingStrategy strategy,
            final ViewGroup parent,
            final int position,
            final int type,
            final int widthSpec,
            final int heightSpec,
            final long deadlineNanos,
            final boolean allowDisplayListWarmup,
            final AdapterViewManager.BindingGeneration generation,
            final int swapGeneration,
            final ScrapPoolRegistry.Pool pool,
            final SharedRowPool shared,
            final boolean stagedCreate,
            PreparedRowJob job,
            long jobSeq,
            boolean didWork,
            final boolean hasCachedNow,
            final long cachedNow) {
        final boolean usingS1Entry = job != null && job.mStage == PreparedRowJob.STAGE_S1_DONE;
        final AdapterViewManager.Entry evictionDonor;
        final boolean hasDonorForCost;
        if (usingS1Entry) {
            evictionDonor = null;
            hasDonorForCost = true;
        } else if (mScrap.hasHealthyDonor(pool, shared, parent.getContext())) {
            evictionDonor = null;
            hasDonorForCost = true;
        } else {
            evictionDonor = mJobs.prefetchEviction(pool, type);
            hasDonorForCost = evictionDonor != null;
        }
        final long s2Estimate =
                usingS1Entry || (stagedCreate && hasDonorForCost)
                        ? pool.estimateBindCostNanos()
                        : pool.estimateLegacyBindCostNanos(hasDonorForCost);
        final long beforeBind = hasCachedNow ? cachedNow : mEnv.nanoTime();
        if (deadlineNanos - beforeBind <= s2Estimate) return didWork;

        AdapterViewManager.Entry donorEntry = null;
        View convert = null;
        boolean donorFromLocalScrap = false;
        boolean hasStagedPrepared = false;
        Object stagedPrepared = null;
        SectionAdapter.AsyncPreparation sectionPrep = null;

        if (usingS1Entry) {
            donorEntry = job.mEntry;
            convert = donorEntry.mView;
            donorFromLocalScrap = job.mDonorFromLocalScrap;
            hasStagedPrepared = job.mHasStagedPrepared;
            stagedPrepared = job.mPreparedPayload;
            sectionPrep = job.mSectionPrep;
            job.mEntry = null;
            job.mHasStagedPrepared = false;
            job.mPreparedPayload = null;
            job.mSectionPrep = null;
            job.mStage = PreparedRowJob.STAGE_S0_DONE;
        } else {
            if (job != null && job.mStage == PreparedRowJob.STAGE_S0_DONE) {
                hasStagedPrepared = job.mHasStagedPrepared;
                stagedPrepared = job.mPreparedPayload;
                sectionPrep = job.mSectionPrep;
                job.mHasStagedPrepared = false;
                job.mPreparedPayload = null;
                job.mSectionPrep = null;
            }
            if (evictionDonor != null
                    && !mJobs.offerPrefetchEviction(evictionDonor, pool, generation)) {
                PreparedJobPool.resetJobIfMatching(job, jobSeq, generation, swapGeneration);
                return false;
            }
            final AdapterViewManager.Entry scrap = mCache.takeScrap(pool, type, generation);
            if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                if (scrap != null) mCache.retireUnboundEntry(scrap);
                PreparedJobPool.resetJobIfMatching(job, jobSeq, generation, swapGeneration);
                return false;
            }
            if (scrap != null) {
                donorEntry = scrap;
                convert = scrap.mView;
                donorFromLocalScrap = true;
            } else if (shared != null) {
                convert = shared.take(parent.getContext());
            }
            if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                mCache.finalizeDetached(convert);
                BoundAndUpdateCache.release(convert);
                PreparedJobPool.resetJobIfMatching(job, jobSeq, generation, swapGeneration);
                return false;
            }
        }
        if (sectionPrep != null && !sectionPrep.isCurrent()) {
            hasStagedPrepared = false;
            stagedPrepared = null;
        }
        if (convert == null && stagedCreate) {
            convert = strategy.createStagedView(parent, position, type);
            if (convert == null
                    || !canPrefetch(generation)
                    || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                mCache.finalizeDetached(convert);
                BoundAndUpdateCache.release(convert);
                PreparedJobPool.resetJobIfMatching(job, jobSeq, generation, swapGeneration);
                return false;
            }
        }

        final boolean isLegacySinglePath = !stagedCreate;
        final View boundView;
        try {
            boundView =
                    mEnv.bindView(
                            position,
                            convert,
                            parent,
                            widthSpec,
                            heightSpec,
                            generation,
                            AdapterViewManager.BindingMode.staged(hasStagedPrepared),
                            stagedPrepared);
        } catch (final RuntimeException | Error failure) {
            mCache.finalizeDetached(convert);
            BoundAndUpdateCache.release(convert);
            PreparedJobPool.resetJobIfMatching(job, jobSeq, generation, swapGeneration);
            throw failure;
        }
        final long afterBind = mEnv.nanoTime();
        final boolean reusedDonor = finishBinding(boundView, convert);
        if (boundView == null
                || !canPrefetch(generation)
                || !mCache.isAdapterSwapCurrent(swapGeneration)) {
            if (boundView != null) mCache.releaseBound(boundView);
            PreparedJobPool.resetJobIfMatching(job, jobSeq, generation, swapGeneration);
            return false;
        }

        final boolean reused = reusedDonor && !usingS1Entry;
        final boolean reuseEntryObj = boundView == convert && donorEntry != null;
        final AdapterViewManager.Entry boundEntry =
                reuseEntryObj ? donorEntry : new AdapterViewManager.Entry(boundView, type);
        boundEntry.mConfigGeneration = mCache.configGeneration();
        boundEntry.mSharedPool = shared;
        boundEntry.mHostContext = shared == null ? null : parent.getContext();
        boundEntry.mPosition = position;
        boundEntry.mBindGeneration = ++mCache.mNextBindGeneration;
        boundEntry.mMeasured = false;
        boundEntry.mPrefetchMeasured = false;
        boundEntry.mDisplayListWarmed = false;
        mCache.mBoundCache.onFreshBind(boundEntry, position);
        final boolean hasStableId =
                strategy.hasStableIds()
                        && position >= 0
                        && position < strategy.count()
                        && mCache.isAdapterSwapCurrent(swapGeneration);
        boundEntry.mHasId = hasStableId;
        boundEntry.mId = hasStableId ? strategy.itemId(position) : 0L;
        if (!canPrefetch(generation)
                || !mCache.isAdapterSwapCurrent(swapGeneration)
                || boundView.hasTransientState()) {
            mCache.releaseBound(boundView);
            PreparedJobPool.resetJobIfMatching(job, jobSeq, generation, swapGeneration);
            return false;
        }
        if (stagedCreate) pool.recordBind(afterBind - beforeBind);
        if (job != null && !mJobs.isJobStillOwned(job, jobSeq, generation, swapGeneration)) {
            job = null;
            jobSeq = 0L;
        }
        final boolean anotherS2Pending = mJobs.findJobByStage(PreparedRowJob.STAGE_S2_DONE) != null;
        if (job == null && !anotherS2Pending && mJobs.findPreparedJob(position) == null) {
            job =
                    mJobs.acquireSlot(
                            position,
                            type,
                            widthSpec,
                            heightSpec,
                            generation,
                            swapGeneration,
                            true);
            if (job != null) jobSeq = job.mSeq;
        }
        if (job == null || anotherS2Pending) {
            PreparedJobPool.resetJobIfMatching(job, jobSeq, generation, swapGeneration);
            if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                mCache.retireBoundEntry(boundEntry);
                return false;
            }
            try {
                mMeasure.measureEntry(boundEntry, widthSpec, heightSpec);
            } catch (final RuntimeException | Error failure) {
                mCache.retireBoundEntry(boundEntry);
                throw failure;
            }
            boundEntry.mPrefetchMeasured = true;
            if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                mCache.retireBoundEntry(boundEntry);
                return false;
            }
            return cachePrefetchedEntry(boundEntry, generation);
        }
        job.mEntry = boundEntry;
        job.mReusedDonor = reused;
        job.mDonorFromLocalScrap = donorFromLocalScrap;
        job.mStage = PreparedRowJob.STAGE_S2_DONE;
        didWork = true;

        final int s3Result =
                finishMeasureStage(
                        job,
                        generation,
                        swapGeneration,
                        deadlineNanos,
                        allowDisplayListWarmup,
                        afterBind,
                        isLegacySinglePath,
                        beforeBind);
        if (s3Result < 0) return false;
        if (s3Result == 0 && isLegacySinglePath) {
            pool.recordLegacy(reused, afterBind - beforeBind);
        }
        if (allowDisplayListWarmup
                && PreparedRowJob.supportsDisplayListWarmup()
                && canPrefetch(generation)
                && mCache.isAdapterSwapCurrent(swapGeneration)) {
            tryFinishPendingWarmup(generation, swapGeneration, deadlineNanos);
        }
        return didWork;
    }

    private int finishMeasureStage(
            final PreparedRowJob job,
            final AdapterViewManager.BindingGeneration generation,
            final int swapGeneration,
            final long deadlineNanos,
            final boolean allowDisplayListWarmup,
            final long suppliedNow,
            final boolean isLegacySinglePath,
            final long legacyStart) {
        final AdapterViewManager.Entry entry = job.mEntry;
        if (entry == null
                || entry.mType < 0
                || entry.mType >= mScrap.typeCount()
                || entry.mView.hasTransientState()) {
            mJobs.cancelSingleJob(job, true);
            return -1;
        }
        final ScrapPoolRegistry.Pool pool = mScrap.pool(entry.mType);
        final long now = suppliedNow != 0L ? suppliedNow : mEnv.nanoTime();
        if (deadlineNanos - now <= pool.estimateMeasureCostNanos(job.mReusedDonor)) return 0;
        final int position = job.mPosition;
        final int type = entry.mType;
        final int widthSpec = job.mWidthSpec;
        final int heightSpec = job.mHeightSpec;
        final boolean reused = job.mReusedDonor;
        job.mEntry = null;
        job.reset();

        try {
            mMeasure.measureEntry(entry, widthSpec, heightSpec);
        } catch (final RuntimeException | Error failure) {
            mCache.retireBoundEntry(entry);
            throw failure;
        }
        entry.mPrefetchMeasured = true;
        final long afterMeasure = mEnv.nanoTime();
        if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
            mCache.retireBoundEntry(entry);
            return -1;
        }
        pool.recordMeasure(afterMeasure - now);
        if (isLegacySinglePath) pool.recordLegacy(reused, afterMeasure - legacyStart);
        if (!cachePrefetchedEntry(entry, generation)) return -1;
        if (allowDisplayListWarmup && PreparedRowJob.supportsDisplayListWarmup()) {
            if (deadlineNanos - afterMeasure > pool.estimateWarmupCostNanos()) {
                final int liveIdx = mCache.cachedIndex(position, type, generation);
                if (canPrefetch(generation)
                        && mCache.isAdapterSwapCurrent(swapGeneration)
                        && liveIdx >= 0) {
                    final AdapterViewManager.Entry bound = mCache.mBound.get(liveIdx);
                    if (!bound.mDisplayListWarmed
                            && bound.mMeasured
                            && !bound.mView.hasTransientState()) {
                        runWarmupStage(bound, pool, afterMeasure, generation, swapGeneration);
                    }
                }
            } else {
                final PreparedRowJob s4Slot =
                        mJobs.acquireSlot(
                                position,
                                type,
                                widthSpec,
                                heightSpec,
                                generation,
                                swapGeneration,
                                false);
                if (s4Slot != null) s4Slot.mStage = PreparedRowJob.STAGE_S3_DONE;
            }
        }
        return 1;
    }

    private void runWarmupStage(
            final AdapterViewManager.Entry bound,
            final ScrapPoolRegistry.Pool pool,
            final long startNanos,
            final AdapterViewManager.BindingGeneration generation,
            final int swapGeneration) {
        final View view = bound.mView;
        final int width = view.getMeasuredWidth();
        final int height = view.getMeasuredHeight();
        if (width <= 0 || height <= 0) {
            if (generation.isCurrent() && mCache.isAdapterSwapCurrent(swapGeneration)) {
                bound.mDisplayListWarmed = true;
            }
            return;
        }
        final boolean warmed = PreparedRowJob.warmupDisplayList(view, width, height);
        final long afterWarmup = mEnv.nanoTime();
        if (warmed && generation.isCurrent() && mCache.isAdapterSwapCurrent(swapGeneration)) {
            bound.mDisplayListWarmed = true;
            bound.mPrefetchMeasured = false;
            pool.recordWarmup(afterWarmup - startNanos);
        }
    }

    private boolean tryFinishPendingWarmup(
            final AdapterViewManager.BindingGeneration generation,
            final int swapGeneration,
            final long deadlineNanos) {
        final PreparedRowJob[] jobs = mJobs.jobs();
        if (jobs == null) return false;
        boolean didWarm = false;
        for (int index = 0; index < jobs.length; index++) {
            final PreparedRowJob job = jobs[index];
            if (job == null || job.mStage != PreparedRowJob.STAGE_S3_DONE) continue;
            final long jobSeq = job.mSeq;
            if (!job.matches(generation, swapGeneration)) {
                job.reset();
                continue;
            }
            final int idx = mCache.cachedIndex(job.mPosition, job.mViewType, generation);
            if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                return didWarm;
            }
            if (idx < 0) {
                PreparedJobPool.resetJobIfMatching(job, jobSeq, generation, swapGeneration);
                continue;
            }
            final AdapterViewManager.Entry bound = mCache.mBound.get(idx);
            if (bound.mDisplayListWarmed || !bound.mMeasured || bound.mView.hasTransientState()) {
                PreparedJobPool.resetJobIfMatching(job, jobSeq, generation, swapGeneration);
                continue;
            }
            final ScrapPoolRegistry.Pool pool = mScrap.pool(job.mViewType);
            final long now = mEnv.nanoTime();
            if (deadlineNanos - now <= pool.estimateWarmupCostNanos()) return didWarm;
            PreparedJobPool.resetJobIfMatching(job, jobSeq, generation, swapGeneration);
            runWarmupStage(bound, pool, now, generation, swapGeneration);
            didWarm = true;
            if (!canPrefetch(generation) || !mCache.isAdapterSwapCurrent(swapGeneration)) {
                return didWarm;
            }
        }
        return didWarm;
    }

    private boolean canPrefetch(final AdapterViewManager.BindingGeneration generation) {
        return generation.isCurrent() && mCache.mPrefetchCount != 0;
    }

    private boolean cachePrefetchedEntry(
            final AdapterViewManager.Entry entry,
            final AdapterViewManager.BindingGeneration generation) {
        final View view = entry.mView;
        while (canPrefetch(generation) && !view.hasTransientState()) {
            final int limit = mCache.capacity();
            if (mCache.mBound.size() < limit) {
                mCache.mBoundCache.onAdmit(mCache.mBound, entry, true);
                return true;
            }
            if (mCache.mBound.isEmpty()) break;
            final int victim =
                    mCache.mBoundCache.selectEvictionIndex(mCache.mBound, 0, limit, true);
            final AdapterViewManager.Entry evicted = mCache.removeBound(victim < 0 ? 0 : victim);
            mCache.mBoundCache.recordEviction(evicted.mPosition);
            mCache.addToScrap(evicted);
        }
        mCache.retireBoundEntry(entry);
        return false;
    }

    private boolean finishBinding(final View view, final View convert) {
        if (convert == null) return false;
        if (view == convert || (view != null && mEnv.adapterContent(view) == convert)) return true;
        mCache.finalizeDetached(convert);
        BoundAndUpdateCache.release(convert);
        return false;
    }

    private boolean dispatchAsyncPrepare(
            final AdapterBindingStrategy strategy, final PreparedRowJob job, final int position) {
        final Executor executor =
                mStagedPrepareExecutor != null
                        ? mStagedPrepareExecutor
                        : PrefetchExecutors.workerExecutor();
        return strategy.dispatchStagedAsyncPrepare(job, position, executor);
    }

    private static void harvestStagedAsyncTask(
            final PreparedRowJob job, final ScrapPoolRegistry.Pool pool) {
        final PreparedRowJob.AsyncPrepareTask task = job.mAsyncTask;
        job.mAsyncTask = null;
        if (task != null && task.succeeded()) {
            job.mHasStagedPrepared = true;
            job.mPreparedPayload = task.result();
            if (pool != null && task.elapsedNanos() > 0L) {
                pool.recordPrepare(task.elapsedNanos());
            }
        } else {
            job.mHasStagedPrepared = false;
            job.mPreparedPayload = null;
            job.mSectionPrep = null;
        }
        job.mStage = PreparedRowJob.STAGE_S0_DONE;
    }
}
