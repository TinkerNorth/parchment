// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Owns attached viewport entries, S3-FIFO off-screen bound views, update scrap, jump donor budgets,
 * binding/config generations, and measurement caching for {@link AdapterViewManager}.
 */
final class BoundAndUpdateCache {
    static final int NO_BOUND_JUMP = -1;

    static volatile ChildCacheLifecycleHook sDefaultParentBoundCacheHook;

    private final AdapterViewManager mEnv;
    private final ScrapPoolRegistry mScrap;
    final Map<View, AdapterViewManager.Entry> mAttached = new IdentityHashMap<>();
    List<AdapterViewManager.Entry> mViewportEntries = new ArrayList<>();
    boolean mHasOrphanViewportEntries;
    final List<AdapterViewManager.Entry> mBound = new ArrayList<>();
    final BoundViewCache<AdapterViewManager.Entry> mBoundCache = new BoundViewCache<>();
    SparseArray<AdapterViewManager.Entry> mUpdateScrap;
    SparseArray<AdapterViewManager.Entry> mUpdateScrapSpare;
    AdapterViewManager.Entry mJumpTarget;

    // Prior bindings precede the outgoing window in mBound until its replacement is attached.
    int mPriorBindings;
    int mPriorBindingBudget = NO_BOUND_JUMP;
    int mPartialJumpRemaining = NO_BOUND_JUMP;
    int mPreJumpDetachedCount;
    int mAdjacentCacheBudget;
    int mFillBoundHeadroom;
    int mJumpTargetPosition = LayoutManager.INVALID_POSITION;
    boolean mRetainedPartialRow;
    int mCacheSize;
    int mPrefetchCount;
    AdapterViewManager.BindingGeneration mBindings = new AdapterViewManager.BindingGeneration(0);
    int mAdapterSwapGeneration;
    int mConfigGeneration;
    long mNextBindGeneration;
    long mViewportBindGeneration;
    int mLayoutPassDepth;
    int mPassiveLayoutPassDepth;

    private ChildCacheLifecycleHook mLifecycleHook;
    private DeferredMeasurementHook mDeferredMeasurement;

    BoundAndUpdateCache(final AdapterViewManager env, final ScrapPoolRegistry scrap) {
        mEnv = env;
        mScrap = scrap;
    }

    void setLifecycleHook(final ChildCacheLifecycleHook hook) {
        mLifecycleHook = hook;
    }

    ChildCacheLifecycleHook lifecycleHook() {
        return mLifecycleHook;
    }

    void setDeferredMeasurementHook(final DeferredMeasurementHook hook) {
        mDeferredMeasurement = hook;
    }

    DeferredMeasurementHook deferredMeasurementHook() {
        return mDeferredMeasurement;
    }

    int configGeneration() {
        return mConfigGeneration;
    }

    int advanceConfigGeneration() {
        mConfigGeneration++;
        return mConfigGeneration;
    }

    boolean canRetainPrefetch(final AdapterViewManager.BindingGeneration generation) {
        return generation.isCurrent() && mPrefetchCount != 0;
    }

    int capacity() {
        return mPrefetchCount != 0 ? Math.max(1, mCacheSize) : mCacheSize;
    }

    int bindingGeneration() {
        return mBindings.number();
    }

    AdapterViewManager.BindingGeneration advanceBindingGeneration() {
        mBindings.invalidate();
        final AdapterViewManager.BindingGeneration next =
                new AdapterViewManager.BindingGeneration(mBindings.number() + 1);
        mBindings = next;
        return next;
    }

    int adapterSwapGeneration() {
        return mAdapterSwapGeneration;
    }

    boolean isAdapterSwapCurrent(final int swapGeneration) {
        return mAdapterSwapGeneration == swapGeneration;
    }

    int advanceAdapterSwapGeneration() {
        return ++mAdapterSwapGeneration;
    }

    void onEnterParentBoundCache(final View view) {
        final ChildCacheLifecycleHook hook =
                mLifecycleHook != null ? mLifecycleHook : sDefaultParentBoundCacheHook;
        if (hook != null) hook.onEnterParentBoundCache(view);
    }

    void onClearRetainedInParentBoundCache(final View view) {
        final ChildCacheLifecycleHook hook =
                mLifecycleHook != null ? mLifecycleHook : sDefaultParentBoundCacheHook;
        if (hook != null) hook.onClearRetainedInParentBoundCache(view);
    }

    void onTeardownParentBoundCache(final View view) {
        final ChildCacheLifecycleHook hook =
                mLifecycleHook != null ? mLifecycleHook : sDefaultParentBoundCacheHook;
        if (hook != null) hook.onTeardownParentBoundCache(view);
    }

    void finalizeDetached(final View view) {
        if (mLifecycleHook != null && view != null) {
            mLifecycleHook.onFinalizeDetached(view);
        }
    }

    static void unbind(final View row) {
        if (row instanceof RowLifecycle) ((RowLifecycle) row).onRowUnbound();
    }

    static void release(final View row) {
        SharedRowPool.release(row);
    }

    void releaseUnbound(final View row) {
        finalizeDetached(row);
        release(row);
    }

    AdapterViewManager.Entry populateFreshEntry(
            final AdapterViewManager.Entry reusable,
            final View view,
            final int type,
            final SharedRowPool shared,
            final ViewGroup parent,
            final int position) {
        final AdapterViewManager.Entry entry =
                reusable != null ? reusable : new AdapterViewManager.Entry(view, type);
        entry.mConfigGeneration = configGeneration();
        entry.mSharedPool = shared;
        entry.mHostContext = shared == null ? null : parent.getContext();
        entry.mPosition = position;
        entry.mBindGeneration = ++mNextBindGeneration;
        entry.mPrefetchMeasured = false;
        entry.mDisplayListWarmed = false;
        mBoundCache.onFreshBind(entry, position);
        return entry;
    }

    void recordStableId(
            final AdapterBindingStrategy strategy,
            final AdapterViewManager.Entry entry,
            final AdapterViewManager.BindingGeneration generation,
            final int swapGeneration) {
        final int position = entry.mPosition;
        final boolean hasStableId =
                strategy.hasStableIds()
                        && generation.isCurrent()
                        && position >= 0
                        && position < strategy.count()
                        && generation.isCurrent()
                        && isAdapterSwapCurrent(swapGeneration);
        entry.mHasId = hasStableId;
        entry.mId = hasStableId ? strategy.itemId(position) : 0L;
    }

    boolean finishBinding(final View view, final View convert) {
        if (convert == null) return false;
        if (view == convert || (view != null && mEnv.adapterContent(view) == convert)) return true;
        releaseUnbound(convert);
        return false;
    }

    void releaseBound(final View row) {
        onTeardownParentBoundCache(row);
        finalizeDetached(row);
        unbind(row);
        release(row);
    }

    boolean offerToSharedPool(final AdapterViewManager.Entry entry) {
        final SharedRowPool sharedPool = entry.mSharedPool;
        if (sharedPool == null
                || entry.mConfigGeneration != mConfigGeneration
                || entry.mView.getParent() != null
                || entry.mView.isAttachedToWindow()
                || entry.mView.hasTransientState()) {
            return false;
        }
        final View row = mEnv.takePoolContent(entry.mView);
        sharedPool.offer(entry.mHostContext, row);
        return true;
    }

    void retireBoundEntry(final AdapterViewManager.Entry entry) {
        if (entry.mMeasurementDepth > 0) {
            entry.mRetireAfterMeasurement = true;
            return;
        }
        final View view = entry.mView;
        if (mDeferredMeasurement != null
                && mLifecycleHook != null
                && !isAttached(view)
                && view.getParent() != null) {
            mLifecycleHook.onRemoveOrphanedChild(view);
        }
        onTeardownParentBoundCache(view);
        finalizeDetached(view);
        unbind(view);
        if (!offerToSharedPool(entry)) {
            release(view);
        }
    }

    void retireUnboundEntry(final AdapterViewManager.Entry entry) {
        final View view = entry.mView;
        finalizeDetached(view);
        if (!offerToSharedPool(entry)) {
            release(view);
        }
    }

    void retireEntriesUnbound(final List<AdapterViewManager.Entry> entries) {
        if (entries == null) return;
        for (int index = 0; index < entries.size(); index++) {
            retireUnboundEntry(entries.get(index));
        }
    }

    void retireEntriesBound(final List<AdapterViewManager.Entry> entries) {
        if (entries == null) return;
        for (int index = 0; index < entries.size(); index++) {
            retireBoundEntry(entries.get(index));
        }
    }

    AdapterViewManager.Entry detachEntry(final View view) {
        final AdapterViewManager.Entry entry = mAttached.remove(view);
        if (entry != null && entry.mViewportSlot >= 0) {
            removeViewportEntry(entry);
        }
        return entry;
    }

    void removeViewportEntry(final AdapterViewManager.Entry entry) {
        final int slot = entry.mViewportSlot;
        final int lastIndex = mViewportEntries.size() - 1;
        if (slot >= 0 && slot <= lastIndex && mViewportEntries.get(slot) == entry) {
            final AdapterViewManager.Entry moved = mViewportEntries.remove(lastIndex);
            if (slot < lastIndex) {
                mViewportEntries.set(slot, moved);
                moved.mViewportSlot = slot;
            }
        }
        entry.mViewportSlot = -1;
        if (mViewportEntries.isEmpty()) {
            mHasOrphanViewportEntries = false;
        }
    }

    AdapterViewManager.Entry findOrphanViewportEntry(final View view) {
        if (view == null || !mHasOrphanViewportEntries) {
            return null;
        }
        final int count = mViewportEntries.size();
        for (int index = 0; index < count; index++) {
            final AdapterViewManager.Entry entry = mViewportEntries.get(index);
            if (entry.mView == view) {
                return entry;
            }
        }
        return null;
    }

    boolean isAttached(final View view) {
        return view != null && mAttached.containsKey(view);
    }

    void markInViewport(final View view, final int position) {
        AdapterViewManager.Entry entry = mAttached.get(view);
        if (entry == null) {
            final AdapterViewManager.Entry orphan = findOrphanViewportEntry(view);
            if (orphan != null) {
                removeViewportEntry(orphan);
            }
            entry = new AdapterViewManager.Entry(view, Adapter.IGNORE_ITEM_VIEW_TYPE);
            entry.mConfigGeneration = mConfigGeneration;
            entry.mBindGeneration = ++mNextBindGeneration;
            mAttached.put(view, entry);
        }
        final boolean positionChanged = entry.mPosition != position;
        entry.mPosition = position;
        if (entry.mViewportSlot < 0) {
            entry.mViewportSlot = mViewportEntries.size();
            mViewportEntries.add(entry);
            mViewportBindGeneration++;
        } else if (positionChanged) {
            mViewportBindGeneration++;
        }
    }

    private AdapterViewManager.Entry findBinding(final View view) {
        if (view == null) return null;
        final AdapterViewManager.Entry entry = mAttached.get(view);
        return entry != null ? entry : findOrphanViewportEntry(view);
    }

    boolean clearInViewport(final View view) {
        final AdapterViewManager.Entry entry = findBinding(view);
        if (entry == null || entry.mViewportSlot < 0) return false;
        removeViewportEntry(entry);
        return true;
    }

    boolean isInViewport(final View view) {
        final AdapterViewManager.Entry entry = findBinding(view);
        return entry != null && entry.mViewportSlot >= 0;
    }

    int viewportPosition(final View view) {
        final AdapterViewManager.Entry entry = findBinding(view);
        return entry != null && entry.mViewportSlot >= 0
                ? entry.mPosition
                : LayoutManager.INVALID_POSITION;
    }

    long bindGenerationForView(final View view) {
        final AdapterViewManager.Entry entry = findBinding(view);
        return entry != null ? entry.mBindGeneration : 0L;
    }

    View findViewportView(final int position) {
        final int count = mViewportEntries.size();
        for (int index = 0; index < count; index++) {
            final AdapterViewManager.Entry entry = mViewportEntries.get(index);
            if (entry.mPosition == position) return entry.mView;
        }
        return null;
    }

    void remapViewportPositions(final AdapterUpdate update) {
        final int count = mViewportEntries.size();
        for (int index = 0; index < count; index++) {
            final AdapterViewManager.Entry entry = mViewportEntries.get(index);
            entry.mPosition = update.mapPosition(entry.mPosition);
        }
    }

    void clearAllInViewport() {
        final int count = mViewportEntries.size();
        for (int index = 0; index < count; index++) {
            mViewportEntries.get(index).mViewportSlot = -1;
        }
        mViewportEntries.clear();
        mHasOrphanViewportEntries = false;
    }

    boolean canPreserveDrawnChildrenInParentCache() {
        return canPreserve(mViewportEntries)
                && canPreserve(mBound)
                && mScrap.canPreserveAllInParentCache();
    }

    private static boolean canPreserve(final List<AdapterViewManager.Entry> entries) {
        final int count = entries.size();
        for (int index = 0; index < count; index++) {
            final AdapterViewManager.Entry entry = entries.get(index);
            if (entry.mSharedPool != null
                    || entry.mView instanceof RowLifecycle
                    || entry.mView.hasTransientState()) {
                return false;
            }
        }
        return true;
    }

    void discard(final View row) {
        if (detachEntry(row) == null) return;
        onTeardownParentBoundCache(row);
        finalizeDetached(row);
        if (!(row instanceof RowLifecycle)) return;
        if (row.isAttachedToWindow()) {
            row.addOnAttachStateChangeListener(new ReleaseAfterDetach(mLifecycleHook));
        } else {
            releaseBound(row);
        }
    }

    private static final class ReleaseAfterDetach implements View.OnAttachStateChangeListener {
        private final ChildCacheLifecycleHook mHook;

        ReleaseAfterDetach(final ChildCacheLifecycleHook hook) {
            mHook = hook;
        }

        @Override
        public void onViewAttachedToWindow(final View row) {}

        @Override
        public void onViewDetachedFromWindow(final View row) {
            row.removeOnAttachStateChangeListener(this);
            final ChildCacheLifecycleHook hook =
                    mHook != null ? mHook : sDefaultParentBoundCacheHook;
            if (hook != null) hook.onTeardownParentBoundCache(row);
            unbind(row);
            release(row);
        }
    }

    void addToScrap(final AdapterViewManager.Entry entry) {
        // A host swap can recycle its visible cells from inside a retained row's onMeasure.
        if (entry.mMeasurementDepth > 0) {
            entry.mRetireAfterMeasurement = true;
            return;
        }
        final AdapterViewManager.BindingGeneration generation = mBindings;
        entry.mFromDataUpdate = false;
        onTeardownParentBoundCache(entry.mView);
        final boolean keepTemporarilyDetached =
                mPassiveLayoutPassDepth > 0 && canKeepBinding(entry) && entry.mSharedPool == null;
        if (!keepTemporarilyDetached) {
            finalizeDetached(entry.mView);
        }
        if (!canKeepBinding(entry) || entry.mConfigGeneration != mConfigGeneration) {
            releaseBound(entry.mView);
            return;
        }
        if (!generation.isCurrent()) {
            retireBoundEntry(entry);
            return;
        }
        unbind(entry.mView);
        entry.mPrefetchMeasured = false;
        entry.mDisplayListWarmed = false;
        if (!generation.isCurrent()) {
            retireUnboundEntry(entry);
            return;
        }
        if (mPriorBindingBudget == NO_BOUND_JUMP && offerToSharedPool(entry)) {
            return;
        }
        final int scrapLimit = mScrap.scrapLimit();
        final ScrapPoolRegistry.Pool pool = mScrap.pool(entry.mType);
        if (!entry.mView.hasTransientState()) {
            if (keepTemporarilyDetached && scrapLimit > 0) {
                while (pool.mViews.size() >= scrapLimit) {
                    retireUnboundEntry(pool.mViews.removeLast());
                    if (!generation.isCurrent() || entry.mView.hasTransientState()) {
                        retireUnboundEntry(entry);
                        return;
                    }
                }
                pool.mViews.addFirst(entry);
                return;
            }
            if (pool.mViews.size() < scrapLimit) {
                pool.mViews.addLast(entry);
                return;
            }
        }
        retireUnboundEntry(entry);
    }

    void addUnboundToScrap(final AdapterViewManager.Entry entry) {
        final AdapterViewManager.BindingGeneration generation = mBindings;
        entry.mFromDataUpdate = false;
        finalizeDetached(entry.mView);
        entry.mPrefetchMeasured = false;
        entry.mDisplayListWarmed = false;
        if (entry.mType < 0
                || entry.mType >= mScrap.typeCount()
                || entry.mConfigGeneration != mConfigGeneration
                || entry.mView.hasTransientState()
                || !generation.isCurrent()) {
            retireUnboundEntry(entry);
            return;
        }
        if (mPriorBindingBudget == NO_BOUND_JUMP && offerToSharedPool(entry)) {
            return;
        }
        final ScrapPoolRegistry.Pool pool = mScrap.pool(entry.mType);
        if (pool.mViews.size() < mScrap.scrapLimit()) {
            pool.mViews.addLast(entry);
            return;
        }
        retireUnboundEntry(entry);
    }

    void trimScrap(final int budget) {
        final int swapGeneration = mAdapterSwapGeneration;
        int remaining = budget;
        for (int index = 0;
                index < mScrap.typeCount() && isAdapterSwapCurrent(swapGeneration);
                index++) {
            final ScrapPoolRegistry.Pool pool = mScrap.pool(index);
            final int limit =
                    Math.max(0, Math.min(remaining, ScrapPoolRegistry.MAX_SCRAP_PER_TYPE));
            while (pool.mViews.size() > limit && isAdapterSwapCurrent(swapGeneration)) {
                retireUnboundEntry(pool.mViews.removeLast());
            }
            remaining = Math.max(0, remaining - pool.mViews.size());
        }
    }

    static boolean canKeepBinding(final AdapterViewManager.Entry entry) {
        return entry.mType != Adapter.IGNORE_ITEM_VIEW_TYPE && !entry.mView.hasTransientState();
    }

    void beginJump(
            final int outgoingViewCount,
            final boolean bindingsAreCurrent,
            final int jumpTargetPosition) {
        finishJump();
        mPreJumpDetachedCount = mBound.size() + mScrap.totalScrapCount();
        mJumpTargetPosition = jumpTargetPosition;
        final int limit = capacity();
        mAdjacentCacheBudget =
                jumpTargetPosition != LayoutManager.INVALID_POSITION
                        ? Math.max(0, limit - mPreJumpDetachedCount)
                        : 0;
        if (bindingsAreCurrent && outgoingViewCount > 0 && limit > 0) {
            mPriorBindingBudget = Math.max(0, limit - outgoingViewCount);
            if (outgoingViewCount > limit) {
                mPartialJumpRemaining = limit;
                mScrap.reserveJumpDonors(mBound);
            }
            mPriorBindings = mBound.size();
        }
        mScrap.setScrapLimit(Math.max(ScrapPoolRegistry.MAX_SCRAP_PER_TYPE, outgoingViewCount));
    }

    void keepJumpTarget(final View view) {
        final AdapterViewManager.Entry entry = detachEntry(view);
        if (entry == null) return;
        if (canKeepBinding(entry) && entry.mConfigGeneration == mConfigGeneration) {
            mJumpTarget = entry;
        } else {
            releaseBound(view);
        }
    }

    void finishJump() {
        if (mJumpTarget != null) {
            final AdapterViewManager.Entry target = mJumpTarget;
            mJumpTarget = null;
            addToScrap(target);
        }
        final int preJumpDetached = mPreJumpDetachedCount;
        if (mPriorBindingBudget != NO_BOUND_JUMP) {
            mPriorBindingBudget = NO_BOUND_JUMP;
            mPriorBindings = 0;
            trimBoundViews(true, true);
            final boolean reservedBindings =
                    mPartialJumpRemaining == NO_BOUND_JUMP || mRetainedPartialRow;
            final int retainedBudget = Math.max(capacity(), preJumpDetached);
            trimScrap(
                    reservedBindings
                            ? Math.max(0, retainedBudget - mBound.size())
                            : Integer.MAX_VALUE);
        } else if (mScrap.scrapLimit() > ScrapPoolRegistry.MAX_SCRAP_PER_TYPE) {
            trimScrap(Integer.MAX_VALUE);
        }
        resetJumpState();
    }

    void resetJumpState() {
        mScrap.resetScrapLimit();
        mPriorBindingBudget = NO_BOUND_JUMP;
        mPartialJumpRemaining = NO_BOUND_JUMP;
        mPriorBindings = 0;
        mPreJumpDetachedCount = 0;
        mAdjacentCacheBudget = 0;
        mJumpTargetPosition = LayoutManager.INVALID_POSITION;
        mRetainedPartialRow = false;
    }

    void recycleOutgoing(final View view) {
        if (mPriorBindingBudget == NO_BOUND_JUMP) {
            final AdapterViewManager.Entry entry = detachEntry(view);
            if (entry != null) addToScrap(entry);
            return;
        }
        final AdapterViewManager.Entry entry = detachEntry(view);
        if (entry == null) return;
        recycleOutgoingEntry(entry);
    }

    void recycleOutgoingEntry(final AdapterViewManager.Entry entry) {
        final AdapterViewManager.BindingGeneration generation = mBindings;
        entry.mFromDataUpdate = false;
        if (mLayoutPassDepth == 0) {
            finalizeDetached(entry.mView);
            if (!generation.isCurrent()
                    || !canKeepBinding(entry)
                    || entry.mConfigGeneration != mConfigGeneration) {
                releaseBound(entry.mView);
                return;
            }
        } else if (!canKeepBinding(entry) || entry.mConfigGeneration != mConfigGeneration) {
            releaseBound(entry.mView);
            return;
        }
        if (mPartialJumpRemaining != NO_BOUND_JUMP) {
            final ScrapPoolRegistry.Pool pool = mScrap.pool(entry.mType);
            final boolean adjacentToTarget =
                    mAdjacentCacheBudget > 0
                            && mJumpTargetPosition != LayoutManager.INVALID_POSITION
                            && Math.abs((long) entry.mPosition - mJumpTargetPosition) <= capacity();
            if (mPartialJumpRemaining == 0 || (pool.mJumpDonors == 0 && !adjacentToTarget)) {
                addToScrap(entry);
                return;
            }
            mPartialJumpRemaining--;
            if (pool.mJumpDonors > 0) {
                pool.mJumpDonors--;
            } else {
                mAdjacentCacheBudget--;
            }
            mRetainedPartialRow = true;
        }
        onEnterParentBoundCache(entry.mView);
        mBoundCache.onAdmit(mBound, entry, false);
    }

    SparseArray<AdapterViewManager.Entry> obtainUpdateScrap() {
        final SparseArray<AdapterViewManager.Entry> scrap = mUpdateScrapSpare;
        if (scrap != null) {
            mUpdateScrapSpare = null;
            return scrap;
        }
        return new SparseArray<>();
    }

    void recycleUpdateScrap(final SparseArray<AdapterViewManager.Entry> scrap) {
        scrap.clear();
        if (mUpdateScrapSpare == null) {
            mUpdateScrapSpare = scrap;
        }
    }

    void retireUpdateScrap() {
        if (mUpdateScrap == null) return;
        final SparseArray<AdapterViewManager.Entry> remaining = mUpdateScrap;
        mUpdateScrap = null;
        try {
            for (int index = 0; index < remaining.size(); index++) {
                retireBoundEntry(remaining.valueAt(index));
            }
        } finally {
            recycleUpdateScrap(remaining);
        }
    }

    void keepForUpdate(
            final AdapterViewManager.Entry entry,
            final AdapterUpdate update,
            final AdapterViewManager.BindingGeneration generation,
            final AdapterBindingStrategy strategy) {
        final boolean retain =
                generation.isCurrent()
                        && canKeepBinding(entry)
                        && entry.mConfigGeneration == mConfigGeneration
                        && (update == null || remapUnchanged(entry, update, generation, strategy));
        if (!generation.isCurrent()) {
            releaseBound(entry.mView);
            return;
        }
        if (!retain) {
            addToScrap(entry);
            return;
        }
        entry.mFromDataUpdate = update != null;
        if (mUpdateScrap == null) mUpdateScrap = obtainUpdateScrap();
        mUpdateScrap.put(entry.mPosition, entry);
    }

    void finishUpdateLayout(final boolean retainInBound) {
        if (mUpdateScrap == null) return;
        final SparseArray<AdapterViewManager.Entry> remaining = mUpdateScrap;
        mUpdateScrap = null;
        final AdapterViewManager.BindingGeneration generation = mBindings;
        try {
            for (int index = 0; index < remaining.size(); index++) {
                final AdapterViewManager.Entry entry = remaining.valueAt(index);
                if (!generation.isCurrent()) {
                    retireBoundEntry(entry);
                } else if (mPriorBindingBudget != NO_BOUND_JUMP) {
                    recycleOutgoingEntry(entry);
                } else if (retainInBound && tryAdmitUpdateScrapToBound(entry, generation)) {
                    // Entry admitted to mBound.
                } else if (!generation.isCurrent()) {
                    retireBoundEntry(entry);
                } else {
                    addToScrap(entry);
                }
            }
        } finally {
            recycleUpdateScrap(remaining);
        }
    }

    private boolean tryAdmitUpdateScrapToBound(
            final AdapterViewManager.Entry entry,
            final AdapterViewManager.BindingGeneration generation) {
        final int limit = capacity();
        if (entry.mFromDataUpdate
                || entry.mConfigGeneration != mConfigGeneration
                || limit <= 0
                || mBound.size() >= limit
                || !canKeepBinding(entry)) {
            return false;
        }
        onEnterParentBoundCache(entry.mView);
        finalizeDetached(entry.mView);
        if (!generation.isCurrent() || !canKeepBinding(entry) || mBound.size() >= capacity()) {
            onTeardownParentBoundCache(entry.mView);
            return false;
        }
        entry.mFromDataUpdate = false;
        mBoundCache.onAdmit(mBound, entry, false);
        return true;
    }

    boolean remapUnchanged(
            final AdapterViewManager.Entry entry,
            final AdapterUpdate update,
            final AdapterViewManager.BindingGeneration generation,
            final AdapterBindingStrategy strategy) {
        final int next = update.mapPosition(entry.mPosition);
        if (next == LayoutManager.INVALID_POSITION
                || update.payloadAt(next) != AdapterUpdate.UNCHANGED) return false;
        if (entry.mView.hasTransientState()
                || entry.mConfigGeneration != mConfigGeneration
                || strategy.itemViewType(next) != entry.mType
                || !generation.isCurrent()) return false;
        if (entry.mHasId && strategy.itemId(next) != entry.mId) return false;
        if (!generation.isCurrent()) return false;
        entry.mPosition = next;
        return true;
    }

    void trimBoundViews(final boolean recordGhost, final boolean useLiveCapacity) {
        final AdapterViewManager.BindingGeneration generation = mBindings;
        while (generation.isCurrent()) {
            final int target = useLiveCapacity ? capacity() : 0;
            if (mBound.size() <= target) return;
            final AdapterViewManager.Entry evicted;
            if (target == 0) {
                evicted = removeBound(0);
            } else {
                final int victim = mBoundCache.selectEvictionIndex(mBound, 0, target, true);
                evicted = removeBound(victim < 0 ? 0 : victim);
            }
            if (recordGhost) {
                mBoundCache.recordEviction(evicted.mPosition);
            }
            addToScrap(evicted);
        }
    }

    void recycleDetached(final View view) {
        final AdapterViewManager.Entry entry = detachEntry(view);
        if (entry == null) return;
        entry.mFromDataUpdate = false;
        if (entry.mType == Adapter.IGNORE_ITEM_VIEW_TYPE
                || entry.mConfigGeneration != mConfigGeneration
                || view.hasTransientState()) {
            addToScrap(entry);
            return;
        }
        final AdapterViewManager.BindingGeneration generation = mBindings;
        while (generation.isCurrent() && !view.hasTransientState()) {
            final int baseLimit = capacity();
            if (baseLimit == 0) {
                addToScrap(entry);
                return;
            }
            final int currentLimit =
                    mFillBoundHeadroom > Integer.MAX_VALUE - baseLimit
                            ? Integer.MAX_VALUE
                            : baseLimit + mFillBoundHeadroom;
            if (mBound.size() < currentLimit) {
                onEnterParentBoundCache(entry.mView);
                mBoundCache.onAdmit(mBound, entry, false);
                return;
            }
            if (!mBoundCache.shouldAdmitDetached(mBound, 0, currentLimit, entry.mPosition)) {
                addToScrap(entry);
                return;
            }
            final int victim = mBoundCache.selectEvictionIndex(mBound, 0, currentLimit, true);
            final AdapterViewManager.Entry evicted = removeBound(victim < 0 ? 0 : victim);
            mBoundCache.recordEviction(evicted.mPosition);
            addToScrap(evicted);
        }
        addToScrap(entry);
    }

    int cachedIndex(
            final int position,
            final int type,
            final AdapterViewManager.BindingGeneration generation) {
        for (int index = mBound.size() - 1; index >= 0; index--) {
            final AdapterViewManager.Entry entry = mBound.get(index);
            if (entry.mPosition != position || entry.mType != type) continue;
            if (!entry.mView.hasTransientState() && entry.mConfigGeneration == mConfigGeneration) {
                return index;
            }
            releaseBound(removeBound(index).mView);
            if (!generation.isCurrent()) return -1;
            index = Math.min(index, mBound.size());
        }
        return -1;
    }

    boolean hasUnwarmedBoundEntry(final int position, final int type) {
        for (int index = mBound.size() - 1; index >= 0; index--) {
            final AdapterViewManager.Entry entry = mBound.get(index);
            if (entry.mPosition == position && entry.mType == type) {
                return !entry.mDisplayListWarmed
                        && entry.mMeasured
                        && entry.mConfigGeneration == mConfigGeneration
                        && !entry.mView.hasTransientState();
            }
        }
        return false;
    }

    AdapterViewManager.Entry removeBound(final int index) {
        if (index < mPriorBindings) mPriorBindings--;
        return mBound.remove(index);
    }

    AdapterViewManager.Entry takeScrap(
            final ScrapPoolRegistry.Pool pool,
            final int type,
            final AdapterViewManager.BindingGeneration generation) {
        AdapterViewManager.Entry scrap = pool.mViews.pollFirst();
        while (scrap != null
                && (scrap.mView.hasTransientState()
                        || scrap.mConfigGeneration != mConfigGeneration)) {
            releaseUnbound(scrap.mView);
            if (!generation.isCurrent()) return null;
            scrap = pool.mViews.pollFirst();
        }
        if (scrap != null || mPriorBindingBudget == NO_BOUND_JUMP) return scrap;
        for (int index = 0;
                index < mPriorBindings && mPriorBindings > mPriorBindingBudget;
                index++) {
            final AdapterViewManager.Entry prior = mBound.get(index);
            if (prior.mType != type) continue;
            removeBound(index);
            mBoundCache.recordEviction(prior.mPosition);
            onTeardownParentBoundCache(prior.mView);
            finalizeDetached(prior.mView);
            if (!generation.isCurrent()
                    || prior.mView.hasTransientState()
                    || prior.mConfigGeneration != mConfigGeneration) {
                releaseBound(prior.mView);
                if (!generation.isCurrent()) return null;
                index--;
                continue;
            }
            unbind(prior.mView);
            if (!generation.isCurrent() || prior.mView.hasTransientState()) {
                release(prior.mView);
                if (!generation.isCurrent()) return null;
                index--;
                continue;
            }
            return prior;
        }
        return null;
    }

    List<AdapterViewManager.Entry> detachAttachedEntriesForSwap() {
        final List<AdapterViewManager.Entry> attached =
                mAttached.isEmpty() ? null : new ArrayList<>(mAttached.values());
        mAttached.clear();
        if (!mViewportEntries.isEmpty()) {
            for (int index = 0; index < mViewportEntries.size(); index++) {
                final AdapterViewManager.Entry previous = mViewportEntries.get(index);
                final AdapterViewManager.Entry orphan =
                        new AdapterViewManager.Entry(previous.mView, Adapter.IGNORE_ITEM_VIEW_TYPE);
                orphan.mPosition = previous.mPosition;
                orphan.mConfigGeneration = mConfigGeneration;
                orphan.mBindGeneration = ++mNextBindGeneration;
                orphan.mViewportSlot = index;
                previous.mViewportSlot = -1;
                mViewportEntries.set(index, orphan);
            }
            mViewportBindGeneration++;
            mHasOrphanViewportEntries = true;
        }
        return attached;
    }

    boolean hasBoundCached(final AdapterBindingStrategy strategy, final int position) {
        return peekBoundView(strategy, position) != null;
    }

    View peekBoundView(final AdapterBindingStrategy strategy, final int position) {
        final int type = checkedViewType(strategy, position);
        return type < 0 ? null : peekBoundView(position, type);
    }

    int checkedViewType(final AdapterBindingStrategy strategy, final int position) {
        final AdapterViewManager.BindingGeneration generation = mBindings;
        if (position < 0 || position >= strategy.count() || !generation.isCurrent()) {
            return Adapter.IGNORE_ITEM_VIEW_TYPE;
        }
        final int type = strategy.itemViewType(position);
        return generation.isCurrent() ? type : Adapter.IGNORE_ITEM_VIEW_TYPE;
    }

    View peekBoundView(final int position, final int type) {
        for (int index = mBound.size() - 1; index >= 0; index--) {
            final AdapterViewManager.Entry entry = mBound.get(index);
            if (entry.mPosition == position
                    && entry.mType == type
                    && entry.mConfigGeneration == mConfigGeneration
                    && !entry.mView.hasTransientState()) {
                return entry.mView;
            }
        }
        return null;
    }

    int findStableIdPrimitive(
            final AdapterBindingStrategy strategy, final long id, final int previous) {
        final AdapterViewManager.BindingGeneration generation = mBindings;
        if (!strategy.hasStableIds() || !generation.isCurrent()) {
            return LayoutManager.INVALID_POSITION;
        }
        final int count = strategy.count();
        if (!generation.isCurrent()) return LayoutManager.INVALID_POSITION;
        if (previous >= 0 && previous < count) {
            final long current = strategy.itemId(previous);
            if (!generation.isCurrent()) return LayoutManager.INVALID_POSITION;
            if (current == id) return previous;
        }
        return strategy.findStableId(id, count, generation);
    }

    boolean tryRecycleMeasuredToUpdateScrap(final View view, final int generation) {
        if (mUpdateScrap == null || generation != bindingGeneration()) return false;
        final AdapterViewManager.Entry entry = mAttached.get(view);
        if (entry != null && entry.mFromUpdateScrap && canKeepBinding(entry)) {
            detachEntry(view);
            mUpdateScrap.put(entry.mPosition, entry);
            return true;
        }
        return false;
    }

    int getPrefetchEvictionPosition() {
        final int limit = capacity();
        if (mBound.isEmpty() || mBound.size() < limit) return LayoutManager.INVALID_POSITION;
        final int victim = mBoundCache.selectEvictionIndex(mBound, 0, limit, false);
        return victim < 0 ? LayoutManager.INVALID_POSITION : mBound.get(victim).mPosition;
    }

    boolean wouldEvictNonPrefetchedOnPrefetch() {
        final int limit = capacity();
        if (mBound.isEmpty() || mBound.size() < limit) return false;
        final int victim = mBoundCache.selectEvictionIndex(mBound, 0, limit, false);
        return victim >= 0 && !mBound.get(victim).mPrefetched;
    }
}
