// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.util.SparseArray;
import android.view.View;
import android.widget.Adapter;
import java.util.ArrayList;
import java.util.List;

/**
 * Coordinates adapter swaps, incremental bound-view remapping, full invalidation, memory trimming,
 * live configuration rebuilds, and host detachment for {@link AdapterViewManager}.
 */
final class AdapterSwapCoordinator {
    private final RecyclerEnvironment mEnv;
    private final BoundAndUpdateCache mCache;
    private final ScrapPoolRegistry mScrap;
    private final PreparedJobPool mJobs;
    private final DataSetObserverManager mObservers;

    AdapterSwapCoordinator(
            final RecyclerEnvironment env,
            final BoundAndUpdateCache cache,
            final ScrapPoolRegistry scrap,
            final PreparedJobPool jobs,
            final DataSetObserverManager observers) {
        mEnv = env;
        mCache = cache;
        mScrap = scrap;
        mJobs = jobs;
        mObservers = observers;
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
