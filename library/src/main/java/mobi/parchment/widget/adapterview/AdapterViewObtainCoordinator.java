// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import java.util.ArrayList;
import java.util.List;

/**
 * Coordinates foreground view obtaining, seamless staged pickup, binding, rebinding, reflow
 * remapping, adapter swaps, incremental bound-view remapping, memory trimming, and live
 * configuration rebuilds for {@link AdapterViewManager}.
 */
final class AdapterViewObtainCoordinator {
    private final AdapterViewManager mEnv;
    private final BoundAndUpdateCache mCache;
    private final RowMeasureCache mMeasure;
    private final ScrapPoolRegistry mScrap;
    private final PreparedJobPool mJobs;
    private final DataSetObserverManager mObservers;
    private final boolean[] mPickupInvalidated = new boolean[1];

    AdapterViewObtainCoordinator(
            final AdapterViewManager env,
            final BoundAndUpdateCache cache,
            final RowMeasureCache measure,
            final ScrapPoolRegistry scrap,
            final PreparedJobPool jobs,
            final DataSetObserverManager observers) {
        mEnv = env;
        mCache = cache;
        mMeasure = measure;
        mScrap = scrap;
        mJobs = jobs;
        mObservers = observers;
    }

    View obtainView(
            final AdapterBindingStrategy strategy,
            final ViewGroup viewGroup,
            final int position,
            final int widthMeasureSpec,
            final int heightMeasureSpec,
            final boolean measureOnAttach,
            final AdapterViewManager.BindingGeneration generation,
            final int type) {
        if (!generation.isCurrent()) return null;
        if (mCache.mUpdateScrap != null) {
            final int slot = mCache.mUpdateScrap.indexOfKey(position);
            if (slot >= 0) {
                final AdapterViewManager.Entry entry = mCache.mUpdateScrap.valueAt(slot);
                mCache.mUpdateScrap.removeAt(slot);
                if (entry.mType == type
                        && entry.mConfigGeneration == mCache.configGeneration()
                        && BoundAndUpdateCache.canKeepBinding(entry)) {
                    mMeasure.takeViewMeasured(
                            entry, widthMeasureSpec, heightMeasureSpec, false, measureOnAttach);
                    entry.mFromUpdateScrap = true;
                    return entry.mView;
                }
                mCache.addToScrap(entry);
                if (!generation.isCurrent()) return null;
            }
        }
        if (mCache.mJumpTarget != null
                && mCache.mJumpTarget.mPosition == position
                && mCache.mJumpTarget.mType == type
                && mCache.mJumpTarget.mConfigGeneration == mCache.configGeneration()
                && !mCache.mJumpTarget.mView.hasTransientState()) {
            final AdapterViewManager.Entry prepared = mCache.mJumpTarget;
            mCache.mJumpTarget = null;
            mMeasure.takeViewMeasured(
                    prepared, widthMeasureSpec, heightMeasureSpec, false, measureOnAttach);
            return prepared.mView;
        }
        final int index = mCache.cachedIndex(position, type, generation);
        if (!generation.isCurrent()) return null;
        if (index >= 0) {
            mJobs.clearS3DoneJob(position);
            final AdapterViewManager.Entry bound = mCache.removeBound(index);
            mCache.onClearRetainedInParentBoundCache(bound.mView);
            if (mCache.mFillBoundHeadroom > 0) mCache.mFillBoundHeadroom--;
            mCache.mBoundCache.onCacheHit(bound);
            mMeasure.takeViewMeasured(
                    bound, widthMeasureSpec, heightMeasureSpec, false, measureOnAttach);
            return bound.mView;
        }

        final ScrapPoolRegistry.Pool pool =
                type == Adapter.IGNORE_ITEM_VIEW_TYPE ? null : mScrap.pool(type);
        final PreparedJobPool.PartialPickup pickup = mJobs.pickupScratch();
        final View s2View =
                mJobs.pickupPreparedForObtain(
                        position,
                        type,
                        widthMeasureSpec,
                        heightMeasureSpec,
                        measureOnAttach,
                        generation,
                        mCache.adapterSwapGeneration(),
                        pool,
                        pickup,
                        mPickupInvalidated);
        if (s2View != null) return s2View;
        if (mPickupInvalidated[0]) return null;

        final AdapterViewManager.Entry s1DonorEntry = pickup.mS1DonorEntry;
        final boolean s1DonorFromLocalScrap = pickup.mS1DonorFromLocalScrap;
        boolean hasStagedPrepared = pickup.mHasStagedPrepared;
        Object stagedPrepared = pickup.mStagedPrepared;
        final SectionAdapter.AsyncPreparation sectionPrep = pickup.mSectionPrep;
        pickup.reset();
        if (sectionPrep != null && !sectionPrep.isCurrent()) {
            hasStagedPrepared = false;
            stagedPrepared = null;
        }

        final SharedRowPool shared = pool != null ? strategy.sharedPool(type) : null;
        if (!generation.isCurrent()) {
            if (s1DonorEntry != null) mCache.retireUnboundEntry(s1DonorEntry);
            return null;
        }

        final AdapterViewManager.Entry scrap;
        final View convert;
        final boolean donorFromLocalScrap;
        if (s1DonorEntry != null) {
            scrap = s1DonorEntry;
            convert = s1DonorEntry.mView;
            donorFromLocalScrap = s1DonorFromLocalScrap;
        } else {
            scrap = pool == null ? null : mCache.takeScrap(pool, type, generation);
            donorFromLocalScrap = scrap != null;
            convert =
                    scrap != null
                            ? scrap.mView
                            : shared == null || !generation.isCurrent()
                                    ? null
                                    : shared.take(viewGroup.getContext());
        }
        if (!generation.isCurrent()) {
            mCache.finalizeDetached(convert);
            BoundAndUpdateCache.release(convert);
            return null;
        }

        final boolean stagedCreate =
                type != Adapter.IGNORE_ITEM_VIEW_TYPE
                        && strategy.supportsStagedViewCreation(position);
        if (!generation.isCurrent()) {
            mCache.finalizeDetached(convert);
            BoundAndUpdateCache.release(convert);
            return null;
        }

        if (stagedCreate) {
            final View stagedResult =
                    obtainStagedView(
                            strategy,
                            viewGroup,
                            position,
                            type,
                            widthMeasureSpec,
                            heightMeasureSpec,
                            measureOnAttach,
                            generation,
                            pool,
                            shared,
                            scrap,
                            convert,
                            donorFromLocalScrap,
                            hasStagedPrepared,
                            stagedPrepared);
            if (stagedResult != null || !generation.isCurrent()) return stagedResult;
        }

        final long start = pool != null ? mEnv.nanoTime() : 0L;
        final View view;
        try {
            view =
                    mEnv.bindView(
                            position,
                            convert,
                            viewGroup,
                            widthMeasureSpec,
                            heightMeasureSpec,
                            generation,
                            AdapterViewManager.BindingMode.LEGACY,
                            null);
        } catch (final RuntimeException | Error failure) {
            mCache.finalizeDetached(convert);
            BoundAndUpdateCache.release(convert);
            throw failure;
        }
        final boolean sameRow = view == convert;
        final boolean reused = finishBinding(view, convert);
        if (view == null) return null;
        if (!generation.isCurrent()) {
            mCache.releaseBound(view);
            return null;
        }
        final boolean localDonor = sameRow && scrap != null && donorFromLocalScrap;
        final AdapterViewManager.Entry entry =
                populateFreshEntry(
                        strategy, sameRow ? scrap : null, view, type, shared, viewGroup, position);
        mMeasure.takeViewMeasured(
                entry, widthMeasureSpec, heightMeasureSpec, !localDonor, measureOnAttach);
        if (pool != null) {
            final long elapsed = mEnv.nanoTime() - start;
            if (entry.mMeasured) {
                pool.recordLegacy(reused, elapsed);
            } else {
                entry.mDeferredLegacyNanos = elapsed;
                entry.mDeferredReuse = reused;
            }
        }
        return view;
    }

    private View obtainStagedView(
            final AdapterBindingStrategy strategy,
            final ViewGroup viewGroup,
            final int position,
            final int type,
            final int widthMeasureSpec,
            final int heightMeasureSpec,
            final boolean measureOnAttach,
            final AdapterViewManager.BindingGeneration generation,
            final ScrapPoolRegistry.Pool pool,
            final SharedRowPool shared,
            final AdapterViewManager.Entry scrap,
            final View convert,
            final boolean donorFromLocalScrap,
            final boolean hasStagedPrepared,
            final Object stagedPrepared) {
        final long t0 = pool != null ? mEnv.nanoTime() : 0L;
        View target = convert;
        boolean createdFresh = false;
        if (target == null) {
            target = strategy.createStagedView(viewGroup, position, type);
            if (!generation.isCurrent()) {
                mCache.finalizeDetached(target);
                BoundAndUpdateCache.release(target);
                return null;
            }
            if (target != null) createdFresh = true;
        }
        if (target == null) return null;
        final long afterCreate = createdFresh && pool != null ? mEnv.nanoTime() : t0;
        if (createdFresh && pool != null) pool.recordCreate(afterCreate - t0);
        final View view;
        try {
            view =
                    mEnv.bindView(
                            position,
                            target,
                            viewGroup,
                            widthMeasureSpec,
                            heightMeasureSpec,
                            generation,
                            AdapterViewManager.BindingMode.staged(hasStagedPrepared),
                            stagedPrepared);
        } catch (final RuntimeException | Error failure) {
            mCache.finalizeDetached(target);
            BoundAndUpdateCache.release(target);
            throw failure;
        }
        final long afterBind = pool != null ? mEnv.nanoTime() : 0L;
        finishBinding(view, target);
        if (view == null) return null;
        if (!generation.isCurrent()) {
            mCache.releaseBound(view);
            return null;
        }
        if (pool != null) pool.recordBind(afterBind - afterCreate);
        final boolean reuseEntry = view == convert && scrap != null;
        final AdapterViewManager.Entry entry =
                populateFreshEntry(
                        strategy,
                        reuseEntry ? scrap : null,
                        view,
                        type,
                        shared,
                        viewGroup,
                        position);
        final boolean didMeasure =
                mMeasure.takeViewMeasured(
                        entry,
                        widthMeasureSpec,
                        heightMeasureSpec,
                        !(reuseEntry && donorFromLocalScrap),
                        measureOnAttach);
        if (didMeasure && pool != null) pool.recordMeasure(mEnv.nanoTime() - afterBind);
        return view;
    }

    private AdapterViewManager.Entry populateFreshEntry(
            final AdapterBindingStrategy strategy,
            final AdapterViewManager.Entry reusable,
            final View view,
            final int type,
            final SharedRowPool shared,
            final ViewGroup parent,
            final int position) {
        final AdapterViewManager.Entry entry =
                reusable != null ? reusable : new AdapterViewManager.Entry(view, type);
        entry.mConfigGeneration = mCache.configGeneration();
        entry.mSharedPool = shared;
        entry.mHostContext = shared == null ? null : parent.getContext();
        entry.mPosition = position;
        entry.mBindGeneration = ++mCache.mNextBindGeneration;
        entry.mPrefetchMeasured = false;
        entry.mDisplayListWarmed = false;
        mCache.mBoundCache.onFreshBind(entry, position);
        final int swap = mCache.adapterSwapGeneration();
        final boolean hasStableId =
                strategy.hasStableIds()
                        && position >= 0
                        && position < strategy.count()
                        && mCache.isAdapterSwapCurrent(swap);
        entry.mHasId = hasStableId;
        entry.mId = hasStableId ? strategy.itemId(position) : 0L;
        return entry;
    }

    private boolean finishBinding(final View view, final View convert) {
        if (convert == null) return false;
        if (view == convert || (view != null && mEnv.adapterContent(view) == convert)) return true;
        mCache.finalizeDetached(convert);
        BoundAndUpdateCache.release(convert);
        return false;
    }

    boolean rebind(
            final AdapterBindingStrategy strategy,
            final ViewGroup parent,
            final View view,
            final int position,
            final Object payload) {
        final AdapterViewManager.Entry existing = mCache.mAttached.get(view);
        final int type = strategy.itemViewType(position);
        if (type < 0 || existing == null || existing.mType != type) return false;
        final View content = mEnv.adapterContent(view);
        final View bound = strategy.rebindView(parent, content, position, payload);
        if (bound == content) {
            final AdapterViewManager.Entry entry = mCache.mAttached.get(view);
            if (entry != null) {
                entry.mBindGeneration = ++mCache.mNextBindGeneration;
                if (entry.mViewportSlot >= 0) mCache.mViewportBindGeneration++;
                entry.mPrefetchMeasured = false;
                entry.mDisplayListWarmed = false;
            }
            return true;
        }
        mCache.releaseBound(bound);
        return false;
    }

    int reflowPosition(
            final AdapterBindingStrategy strategy,
            final ViewGroup parent,
            final View row,
            final AdapterUpdate update,
            final boolean refresh,
            final int stableIdFallbackPos) {
        final AdapterViewManager.Entry entry = mCache.mAttached.get(row);
        if (entry == null) return LayoutManager.INVALID_POSITION;
        final AdapterViewManager.BindingGeneration generation = mCache.mBindings;
        if (update != null) {
            return mCache.remapUnchanged(entry, update, generation, strategy)
                    ? entry.mPosition
                    : LayoutManager.INVALID_POSITION;
        }
        if (!refresh) return entry.mPosition;
        final int next = stableIdFallbackPos;
        if (next < 0 || next >= strategy.count() || !generation.isCurrent()) {
            return LayoutManager.INVALID_POSITION;
        }
        if (!rebind(strategy, parent, row, next, null) || !generation.isCurrent()) {
            return LayoutManager.INVALID_POSITION;
        }
        entry.mPosition = next;
        return next;
    }

    int updateBoundViews(final AdapterBindingStrategy strategy, final AdapterUpdate update) {
        final AdapterViewManager.BindingGeneration generation = mCache.advanceBindingGeneration();
        mCache.mBoundCache.remapGhost(update);
        final List<AdapterViewManager.Entry> previousBound =
                mCache.mBound.isEmpty() ? null : new ArrayList<>(mCache.mBound);
        final int previousPrior = mCache.mPriorBindings;
        mCache.mBound.clear();
        mCache.mPriorBindings = 0;
        mJobs.cancelPreparedContent(true);
        if (!generation.isCurrent()) {
            mCache.retireEntriesBound(previousBound);
            return generation.number();
        }
        if (mCache.mJumpTarget != null) {
            final AdapterViewManager.Entry target = mCache.mJumpTarget;
            mCache.mJumpTarget = null;
            final boolean keep = mCache.remapUnchanged(target, update, generation, strategy);
            if (!generation.isCurrent()) {
                mCache.retireBoundEntry(target);
                mCache.retireEntriesBound(previousBound);
                return generation.number();
            }
            if (keep && mCache.mJumpTarget == null) mCache.mJumpTarget = target;
            else mCache.addToScrap(target);
        }
        if (previousBound != null) {
            for (int index = 0; index < previousBound.size(); index++) {
                final AdapterViewManager.Entry entry = previousBound.get(index);
                if (!generation.isCurrent()) {
                    mCache.retireBoundEntry(entry);
                    continue;
                }
                final boolean keep = mCache.remapUnchanged(entry, update, generation, strategy);
                if (!generation.isCurrent()) {
                    mCache.retireBoundEntry(entry);
                    continue;
                }
                if (!keep) {
                    mCache.addToScrap(entry);
                    continue;
                }
                if (mCache.mPriorBindingBudget != BoundAndUpdateCache.NO_BOUND_JUMP) {
                    if (index < previousPrior) {
                        final int insertAt = Math.min(mCache.mPriorBindings, mCache.mBound.size());
                        mCache.mBound.add(insertAt, entry);
                        mCache.mPriorBindings = insertAt + 1;
                    } else {
                        mCache.mBound.add(entry);
                    }
                } else if (mCache.mBound.size() < mCache.capacity()) {
                    mCache.mBound.add(entry);
                } else {
                    mCache.addToScrap(entry);
                }
            }
        }
        if (!generation.isCurrent()) return generation.number();
        if (mCache.mUpdateScrap != null) {
            final SparseArray<AdapterViewManager.Entry> previous = mCache.mUpdateScrap;
            mCache.mUpdateScrap = null;
            try {
                for (int index = 0; index < previous.size(); index++) {
                    mCache.keepForUpdate(previous.valueAt(index), update, generation, strategy);
                }
            } finally {
                mCache.recycleUpdateScrap(previous);
            }
        }
        return generation.number();
    }

    void invalidateBoundViews() {
        final AdapterViewManager.BindingGeneration generation = mCache.advanceBindingGeneration();
        mCache.mBoundCache.clearGhost();
        final boolean hadJump =
                mCache.mPriorBindingBudget != BoundAndUpdateCache.NO_BOUND_JUMP
                        || mScrap.scrapLimit() > ScrapPoolRegistry.MAX_SCRAP_PER_TYPE;
        final AdapterViewManager.Entry jumpTarget = mCache.mJumpTarget;
        mCache.mJumpTarget = null;
        mCache.resetJumpState();
        mCache.finishUpdateLayout(false);
        if (jumpTarget != null) {
            if (generation.isCurrent()) mCache.addToScrap(jumpTarget);
            else mCache.retireBoundEntry(jumpTarget);
        }
        if (!generation.isCurrent()) return;
        mJobs.cancelPreparedContent(true);
        if (!generation.isCurrent()) return;
        mCache.trimBoundViews(false, false);
        if (!generation.isCurrent()) return;
        if (hadJump) mCache.trimScrap(Integer.MAX_VALUE);
    }

    void clearRecycledViews() {
        final int swapGeneration = mCache.adapterSwapGeneration();
        final boolean inLayoutPass = mCache.mLayoutPassDepth > 0;
        if (!inLayoutPass) {
            mCache.advanceBindingGeneration();
        }
        mCache.mBoundCache.clearGhost();
        mCache.resetJumpState();
        if (!inLayoutPass) {
            mCache.retireUpdateScrap();
        }
        mJobs.cancelPreparedContent(false);
        if (!mCache.isAdapterSwapCurrent(swapGeneration)) return;
        if (mCache.mJumpTarget != null) {
            final AdapterViewManager.Entry target = mCache.mJumpTarget;
            mCache.mJumpTarget = null;
            mCache.retireBoundEntry(target);
        }
        while (!mCache.mBound.isEmpty() && mCache.isAdapterSwapCurrent(swapGeneration)) {
            mCache.retireBoundEntry(mCache.mBound.remove(mCache.mBound.size() - 1));
        }
        if (!mCache.isAdapterSwapCurrent(swapGeneration)) return;
        mCache.trimScrap(0);
    }

    void onConfigurationChanged(final AdapterBindingStrategy strategy) {
        mCache.advanceConfigGeneration();
        mCache.advanceBindingGeneration();
        final int swapGeneration = mCache.adapterSwapGeneration();
        if (strategy.mSharedPoolProvider != null) {
            final int types = mScrap.typeCount();
            for (int type = 0; type < types; type++) {
                final SharedRowPool shared = strategy.sharedPool(type);
                if (shared != null) shared.clear();
            }
        }
        clearRecycledViews();
        if (!mCache.isAdapterSwapCurrent(swapGeneration)) return;
        for (final AdapterViewManager.Entry entry : mCache.mAttached.values()) {
            entry.mMeasured = false;
            entry.mPrefetchMeasured = false;
            entry.mDisplayListWarmed = false;
            entry.mView.forceLayout();
        }
    }

    void detach() {
        invalidateBoundViews();
        mCache.retireEntriesUnbound(mScrap.drainLifecycleAndSharedScrap());
    }

    void recyclePassiveOutgoing(
            final View view,
            final int incomingFirst,
            final int incomingLast,
            final boolean incomingWraps,
            final boolean protectVictim) {
        final int limit = mCache.capacity();
        if (limit > 0 && mCache.mBound.size() >= limit) {
            if (protectVictim) {
                final AdapterViewManager.Entry entry = mCache.detachEntry(view);
                if (entry != null) mCache.addToScrap(entry);
                return;
            }
            if (incomingFirst >= 0 && incomingLast >= 0) {
                final int victim =
                        mCache.mBoundCache.selectEvictionIndex(mCache.mBound, 0, limit, false);
                if (victim >= 0 && victim < mCache.mBound.size()) {
                    final int victimPos = mCache.mBound.get(victim).mPosition;
                    final boolean protectsIncoming =
                            incomingWraps
                                    ? (victimPos >= incomingFirst || victimPos <= incomingLast)
                                    : (victimPos >= incomingFirst && victimPos <= incomingLast);
                    if (protectsIncoming) {
                        final AdapterViewManager.Entry entry = mCache.detachEntry(view);
                        if (entry != null) mCache.addToScrap(entry);
                        return;
                    }
                }
            }
        }
        mCache.recycleDetached(view);
    }

    boolean swapAdapter(
            final AdapterBindingStrategy currentStrategy,
            final Adapter adapter,
            final boolean preserveRecycledViews) {
        final Adapter oldAdapter = currentStrategy.mAdapter;
        final int typeCount = adapter == null ? 0 : adapter.getViewTypeCount();
        final boolean preserveScrap =
                preserveRecycledViews
                        && oldAdapter != null
                        && adapter != null
                        && typeCount > 0
                        && oldAdapter.getViewTypeCount() == typeCount
                        && mScrap.typeCount() == typeCount;

        final int swapGeneration = mCache.advanceAdapterSwapGeneration();
        final AdapterViewManager.BindingGeneration generation = mCache.advanceBindingGeneration();
        mCache.mBoundCache.clearGhost();
        final PreparedJobPool.Cleanup pendingJobs = mJobs.extractAllPreparedJobs();
        final ItemPreparations<?, ?> oldPreparations = mJobs.swapPreparationsForAdapter(adapter);
        final List<AdapterViewManager.Entry> attached = mCache.detachAttachedEntriesForSwap();
        final List<AdapterViewManager.Entry> oldScrap =
                preserveScrap ? null : mScrap.takeAllForSwap(typeCount);

        mObservers.setAdapter(adapter);
        mEnv.installStrategy(AdapterBindingStrategy.forAdapter(adapter));

        if (oldPreparations != null) oldPreparations.clear();
        if (pendingJobs != null) {
            pendingJobs.retire(mCache, false, swapGeneration, generation);
        }
        if (!mCache.isAdapterSwapCurrent(swapGeneration)) {
            mCache.retireEntriesUnbound(oldScrap);
            mCache.retireEntriesBound(attached);
            return false;
        }
        mCache.resetJumpState();
        if (preserveScrap) mCache.finishUpdateLayout(false);
        else mCache.retireUpdateScrap();
        if (!mCache.isAdapterSwapCurrent(swapGeneration)) {
            mCache.retireEntriesUnbound(oldScrap);
            mCache.retireEntriesBound(attached);
            return false;
        }
        if (mCache.mJumpTarget != null) {
            final AdapterViewManager.Entry target = mCache.mJumpTarget;
            mCache.mJumpTarget = null;
            if (preserveScrap && generation.isCurrent()) mCache.addToScrap(target);
            else mCache.retireBoundEntry(target);
        }
        if (!mCache.isAdapterSwapCurrent(swapGeneration)) {
            mCache.retireEntriesUnbound(oldScrap);
            mCache.retireEntriesBound(attached);
            return false;
        }
        while (!mCache.mBound.isEmpty() && mCache.isAdapterSwapCurrent(swapGeneration)) {
            final AdapterViewManager.Entry entry = mCache.mBound.remove(mCache.mBound.size() - 1);
            if (preserveScrap && generation.isCurrent()) mCache.addToScrap(entry);
            else mCache.retireBoundEntry(entry);
        }
        if (!mCache.isAdapterSwapCurrent(swapGeneration)) {
            mCache.retireEntriesUnbound(oldScrap);
            mCache.retireEntriesBound(attached);
            return false;
        }
        if (preserveScrap) {
            if (generation.isCurrent()) {
                mCache.retireEntriesUnbound(mScrap.drainSharedScrap());
                if (!mCache.isAdapterSwapCurrent(swapGeneration)) {
                    mCache.retireEntriesBound(attached);
                    return false;
                }
                mCache.trimScrap(Integer.MAX_VALUE);
            } else {
                mCache.trimScrap(0);
            }
        } else {
            mCache.retireEntriesUnbound(oldScrap);
        }
        if (!mCache.isAdapterSwapCurrent(swapGeneration)) {
            mCache.retireEntriesBound(attached);
            return false;
        }
        mCache.retireEntriesBound(attached);
        return mCache.isAdapterSwapCurrent(swapGeneration);
    }
}
