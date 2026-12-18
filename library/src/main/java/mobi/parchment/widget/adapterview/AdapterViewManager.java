// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.database.DataSetObserver;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewGroup.LayoutParams;
import android.widget.Adapter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Coordinates adapter observation, child view binding, caching, prefetching, and recycling. */
public class AdapterViewManager {

    private static final int MAX_SCRAP_PER_TYPE = 5;
    private static final int NO_BOUND_JUMP = -1;
    private final DataSetObserverManager mDataSetObserverManager = new DataSetObserverManager();
    private final Map<View, Entry> mAttached = new IdentityHashMap<>();
    private List<Entry> mViewportEntries = new ArrayList<>();
    private boolean mHasOrphanViewportEntries;
    private final List<Pool> mScrap = new ArrayList<>();
    private final List<Entry> mBound = new ArrayList<>();
    private final BoundViewCache<Entry> mBoundCache = new BoundViewCache<>();
    private SparseArray<Entry> mUpdateScrap;
    private SparseArray<Entry> mUpdateScrapSpare;
    private Entry mJumpTarget;
    private int mScrapLimit = MAX_SCRAP_PER_TYPE;
    // Prior bindings precede the outgoing window in mBound until its replacement is attached.
    private int mPriorBindings;
    private int mPriorBindingBudget = NO_BOUND_JUMP;
    private int mPartialJumpRemaining = NO_BOUND_JUMP;
    private boolean mRetainedPartialRow;
    private int mCacheSize;
    private int mPrefetchCount;
    private BindingGeneration mBindings = new BindingGeneration(0);
    private int mAdapterSwapGeneration;
    private int mSceneBindingDepth;
    private int mLayoutPassDepth;
    private int mPassiveLayoutPassDepth;
    private final boolean mExactItemDimensions;
    private AbstractAdapterView<?, ?> mDetachedHost;

    /** Creates a view recycler using standard child layout-parameter measurement. */
    public AdapterViewManager() {
        this(false);
    }

    AdapterViewManager(final boolean exactItemDimensions) {
        mExactItemDimensions = exactItemDimensions;
    }

    /**
     * Creates a recycler for layouts that assign both dimensions of each item.
     *
     * @return new view manager measuring children with exact specs
     */
    public static AdapterViewManager withExactItemDimensions() {
        return new AdapterViewManager(true);
    }

    static final class BindingGeneration {
        private final int mNumber;
        private boolean mCurrent = true;

        private BindingGeneration(final int number) {
            mNumber = number;
        }
    }

    void beginSceneBindings() {
        mSceneBindingDepth++;
    }

    void endSceneBindings() {
        mSceneBindingDepth--;
    }

    void beginLayoutPass() {
        mLayoutPassDepth++;
    }

    void endLayoutPass() {
        if (mLayoutPassDepth > 0) {
            mLayoutPassDepth--;
        }
    }

    void beginPassiveLayoutPass() {
        mLayoutPassDepth++;
        mPassiveLayoutPassDepth++;
    }

    void endPassiveLayoutPass() {
        if (mPassiveLayoutPassDepth > 0) {
            mPassiveLayoutPassDepth--;
        }
        endLayoutPass();
    }

    boolean isInLayoutPass() {
        return mLayoutPassDepth > 0;
    }

    static final class StaleSceneBinding extends IllegalStateException {
        private static final long serialVersionUID = 1L;
    }

    private static final class Pool {
        private final ArrayDeque<Entry> mViews = new ArrayDeque<>();
        private int mJumpDonors;
        private long mCreateCost;
        private long mReuseCost;

        private long estimatedCost() {
            if (mReuseCost == 0 || mViews.isEmpty()) return mCreateCost;
            if (!mViews.getFirst().mView.hasTransientState()) return mReuseCost;
            for (final Entry donor : mViews) {
                if (!donor.mView.hasTransientState()) return mReuseCost;
            }
            return mCreateCost;
        }

        private void record(final boolean reused, final long cost) {
            if (reused) {
                mReuseCost = updatedEstimate(mReuseCost, cost);
            } else {
                mCreateCost = updatedEstimate(mCreateCost, cost);
            }
        }

        private static long updatedEstimate(final long previous, final long observed) {
            if (observed >= previous) return observed;
            return previous - (previous - observed) / 4;
        }
    }

    private Adapter mAdapter;
    private ItemPreparations<?, ?> mPreparations;

    private static final class Entry implements BoundViewCache.Slot {
        private final View mView;
        private final int mType;
        private int mPosition;
        private long mId;
        private boolean mHasId;
        private boolean mMeasured;
        private int mWidthSpec;
        private int mHeightSpec;
        private int mMeasuredWidth;
        private int mMeasuredHeight;
        private boolean mFromUpdateScrap;
        private int mViewportSlot = -1;
        private SharedRowPool mSharedPool;
        private Context mHostContext;
        private int mCacheFreq;
        private boolean mMainQueue;
        private long mCacheSeq;
        private boolean mPrefetched;

        private Entry(final View view, final int type) {
            mView = view;
            mType = type;
        }

        @Override
        public int position() {
            return mPosition;
        }

        @Override
        public int cacheFreq() {
            return mCacheFreq;
        }

        @Override
        public void setCacheFreq(final int freq) {
            mCacheFreq = freq;
        }

        @Override
        public boolean isMainQueue() {
            return mMainQueue;
        }

        @Override
        public void setMainQueue(final boolean main) {
            mMainQueue = main;
        }

        @Override
        public long cacheSeq() {
            return mCacheSeq;
        }

        @Override
        public void setCacheSeq(final long seq) {
            mCacheSeq = seq;
        }

        @Override
        public boolean isPrefetched() {
            return mPrefetched;
        }

        @Override
        public void setPrefetched(final boolean prefetched) {
            mPrefetched = prefetched;
        }
    }

    void updateBoundCacheViewport(
            final int firstPosition,
            final int lastPosition,
            final int scrollDirection,
            final boolean fastScroll) {
        mBoundCache.updateViewport(firstPosition, lastPosition, scrollDirection, fastScroll);
    }

    void updateBoundCacheViewport(
            final int firstPosition,
            final int lastPosition,
            final int scrollDirection,
            final boolean fastScroll,
            final int circularItemCount) {
        mBoundCache.updateViewport(
                firstPosition, lastPosition, scrollDirection, fastScroll, circularItemCount);
    }

    void setBoundCacheLandingZone(final int firstPosition, final int lastPosition) {
        mBoundCache.setLandingZone(firstPosition, lastPosition);
    }

    void clearBoundCacheLandingZone() {
        mBoundCache.clearLandingZone();
    }

    void clearBoundCacheKinematics() {
        mBoundCache.clearKinematicState();
    }

    private Entry detachEntry(final View view) {
        final Entry entry = mAttached.remove(view);
        if (entry != null && entry.mViewportSlot >= 0) {
            removeViewportEntry(entry);
        }
        return entry;
    }

    private void removeViewportEntry(final Entry entry) {
        final int slot = entry.mViewportSlot;
        final int lastIndex = mViewportEntries.size() - 1;
        if (slot >= 0 && slot <= lastIndex && mViewportEntries.get(slot) == entry) {
            final Entry moved = mViewportEntries.remove(lastIndex);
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

    private Entry findOrphanViewportEntry(final View view) {
        if (view == null || !mHasOrphanViewportEntries) {
            return null;
        }
        final int count = mViewportEntries.size();
        for (int index = 0; index < count; index++) {
            final Entry entry = mViewportEntries.get(index);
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
        Entry entry = mAttached.get(view);
        if (entry == null) {
            final Entry orphan = findOrphanViewportEntry(view);
            if (orphan != null) {
                removeViewportEntry(orphan);
            }
            entry = new Entry(view, Adapter.IGNORE_ITEM_VIEW_TYPE);
            mAttached.put(view, entry);
        }
        entry.mPosition = position;
        if (entry.mViewportSlot < 0) {
            entry.mViewportSlot = mViewportEntries.size();
            mViewportEntries.add(entry);
        }
    }

    boolean clearInViewport(final View view) {
        if (view == null) {
            return false;
        }
        Entry entry = mAttached.get(view);
        if (entry == null) {
            entry = findOrphanViewportEntry(view);
        }
        if (entry == null || entry.mViewportSlot < 0) {
            return false;
        }
        removeViewportEntry(entry);
        return true;
    }

    boolean isInViewport(final View view) {
        if (view == null) {
            return false;
        }
        Entry entry = mAttached.get(view);
        if (entry == null) {
            entry = findOrphanViewportEntry(view);
        }
        return entry != null && entry.mViewportSlot >= 0;
    }

    int viewportPosition(final View view) {
        if (view == null) {
            return LayoutManager.INVALID_POSITION;
        }
        Entry entry = mAttached.get(view);
        if (entry == null) {
            entry = findOrphanViewportEntry(view);
        }
        return entry != null && entry.mViewportSlot >= 0
                ? entry.mPosition
                : LayoutManager.INVALID_POSITION;
    }

    int viewportCount() {
        return mViewportEntries.size();
    }

    View findViewportView(final int position) {
        final int count = mViewportEntries.size();
        for (int index = 0; index < count; index++) {
            final Entry entry = mViewportEntries.get(index);
            if (entry.mPosition == position) {
                return entry.mView;
            }
        }
        return null;
    }

    View viewportViewAt(final int index) {
        return mViewportEntries.get(index).mView;
    }

    int viewportPositionAt(final int index) {
        return mViewportEntries.get(index).mPosition;
    }

    void remapViewportPositions(final AdapterUpdate update) {
        final int count = mViewportEntries.size();
        for (int index = 0; index < count; index++) {
            final Entry entry = mViewportEntries.get(index);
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

    void discard(final View row) {
        if (detachEntry(row) == null) return;
        finalizeDetached(row);
        if (!(row instanceof RowLifecycle)) return;
        if (row.isAttachedToWindow()) {
            row.addOnAttachStateChangeListener(ReleaseAfterDetach.INSTANCE);
        } else {
            releaseBound(row);
        }
    }

    void setDetachedHost(final AbstractAdapterView<?, ?> detachedHost) {
        mDetachedHost = detachedHost;
    }

    private void finalizeDetached(final View view) {
        if (mDetachedHost != null && view != null) {
            mDetachedHost.finishDetachedView(view);
        }
    }

    private static final class ReleaseAfterDetach implements View.OnAttachStateChangeListener {
        private static final ReleaseAfterDetach INSTANCE = new ReleaseAfterDetach();

        @Override
        public void onViewAttachedToWindow(final View row) {}

        @Override
        public void onViewDetachedFromWindow(final View row) {
            row.removeOnAttachStateChangeListener(this);
            unbind(row);
            release(row);
        }
    }

    private static void unbind(final View row) {
        if (row instanceof RowLifecycle) ((RowLifecycle) row).onRowUnbound();
    }

    private static void release(final View row) {
        SharedRowPool.release(row);
    }

    private void releaseBound(final View row) {
        finalizeDetached(row);
        unbind(row);
        release(row);
    }

    private static boolean canOfferToSharedPool(final Entry entry) {
        return entry.mSharedPool != null
                && entry.mView.getParent() == null
                && !entry.mView.isAttachedToWindow()
                && !entry.mView.hasTransientState();
    }

    private void retireBoundEntry(final Entry entry) {
        final View view = entry.mView;
        finalizeDetached(view);
        unbind(view);
        if (canOfferToSharedPool(entry)) {
            entry.mSharedPool.offer(entry.mHostContext, view);
        } else {
            release(view);
        }
    }

    private void retireUnboundEntry(final Entry entry) {
        final View view = entry.mView;
        finalizeDetached(view);
        if (canOfferToSharedPool(entry)) {
            entry.mSharedPool.offer(entry.mHostContext, view);
        } else {
            release(view);
        }
    }

    /**
     * Returns a detached child view to the scrap pool or releases it when unrecyclable.
     *
     * @param removedView detached child view
     */
    public void recycle(final View removedView) {
        final Entry entry = detachEntry(removedView);
        if (entry != null) addToScrap(entry);
    }

    private void addToScrap(final Entry entry) {
        final BindingGeneration generation = mBindings;
        final boolean keepTemporarilyDetached =
                mPassiveLayoutPassDepth > 0 && canKeepBinding(entry) && entry.mSharedPool == null;
        if (!keepTemporarilyDetached) {
            finalizeDetached(entry.mView);
        }
        if (!canKeepBinding(entry)) {
            releaseBound(entry.mView);
            return;
        }
        if (!generation.mCurrent) {
            retireBoundEntry(entry);
            return;
        }
        unbind(entry.mView);
        if (!generation.mCurrent) {
            retireUnboundEntry(entry);
            return;
        }
        if (mPriorBindingBudget == NO_BOUND_JUMP && canOfferToSharedPool(entry)) {
            entry.mSharedPool.offer(entry.mHostContext, entry.mView);
            return;
        }
        final ArrayDeque<Entry> scrap = mScrap.get(entry.mType).mViews;
        if (!entry.mView.hasTransientState()) {
            if (keepTemporarilyDetached && mScrapLimit > 0) {
                while (scrap.size() >= mScrapLimit) {
                    retireUnboundEntry(scrap.removeLast());
                    if (!generation.mCurrent || entry.mView.hasTransientState()) {
                        retireUnboundEntry(entry);
                        return;
                    }
                }
                scrap.addFirst(entry);
                return;
            }
            if (scrap.size() < mScrapLimit) {
                scrap.addLast(entry);
                return;
            }
        }
        retireUnboundEntry(entry);
    }

    /**
     * Sets the maximum number of bound off-screen views retained for rapid reattachment.
     *
     * @param size nonnegative cache capacity
     */
    public void setItemViewCacheSize(final int size) {
        if (size < 0)
            throw new IllegalArgumentException("Item view cache size must be nonnegative");
        mCacheSize = size;
        trimBoundViews(true, true);
    }

    /**
     * Enables or disables adjacent-item prefetching.
     *
     * @param enabled {@code true} to prefetch one adjacent item within frame deadlines
     */
    public void setItemPrefetchEnabled(final boolean enabled) {
        setPrefetchCount(enabled ? 1 : 0);
    }

    int getPrefetchCount() {
        return mPrefetchCount;
    }

    void setPrefetchCount(final int count) {
        if (count < 0 || count > 2) {
            throw new IllegalArgumentException("Item prefetch count must be between 0 and 2");
        }
        if (count == 0) cancelPreparedContent();
        mPrefetchCount = count;
        trimBoundViews(true, true);
    }

    boolean hasStableIds() {
        return mAdapter != null && mAdapter.hasStableIds();
    }

    boolean hasStableIdAt(final int position) {
        return hasStableIds() && position >= 0 && position < getAdapterCount();
    }

    long stableIdValueAt(final int position) {
        return mAdapter.getItemId(position);
    }

    Long stableIdAt(final int position) {
        if (!hasStableIdAt(position)) return null;
        return mAdapter.getItemId(position);
    }

    int boundPosition(final View view) {
        final Entry entry = mAttached.get(view);
        return entry == null ? LayoutManager.INVALID_POSITION : entry.mPosition;
    }

    Long getBoundId(final View view) {
        return view != null && hasStableIds() ? recordedId(view) : null;
    }

    Long recordedId(final View view) {
        final Entry entry = mAttached.get(view);
        return entry == null || !entry.mHasId ? null : entry.mId;
    }

    int findStableId(final Long id, final int previous) {
        if (id == null) {
            return LayoutManager.INVALID_POSITION;
        }
        return findStableIdPrimitive(id.longValue(), previous);
    }

    int findStableIdPrimitive(final long id, final int previous) {
        if (!hasStableIds()) {
            return LayoutManager.INVALID_POSITION;
        }
        final int count = getAdapterCount();
        if (previous >= 0 && previous < count && mAdapter.getItemId(previous) == id) {
            return previous;
        }
        return findStableId(mAdapter, id, count);
    }

    static int findStableId(final Adapter adapter, final long id, final int count) {
        if (adapter instanceof StableIdLookup) {
            final int indexed = ((StableIdLookup) adapter).positionForStableId(id);
            if (indexed == LayoutManager.INVALID_POSITION) return indexed;
            if (indexed >= 0 && indexed < count && adapter.getItemId(indexed) == id) return indexed;
        }
        for (int position = 0; position < count; position++) {
            if (adapter.getItemId(position) == id) return position;
        }
        return LayoutManager.INVALID_POSITION;
    }

    boolean hasCompatibleType(final View view, final int position) {
        final Entry entry = mAttached.get(view);
        final int type = mAdapter.getItemViewType(position);
        return type >= 0 && entry != null && entry.mType == type;
    }

    boolean rebind(
            final ViewGroup parent, final View view, final int position, final Object payload) {
        if (!hasCompatibleType(view, position)) return false;
        final View content = adapterContent(view);
        final View bound;
        if (payload == null) {
            bound = mAdapter.getView(position, content, parent);
        } else {
            bound = ((IncrementalAdapter) mAdapter).getView(position, content, parent, payload);
        }
        if (bound == content) return true;
        releaseBound(bound);
        return false;
    }

    View adapterContent(final View view) {
        return view;
    }

    private int capacity() {
        return mPrefetchCount != 0 ? Math.max(1, mCacheSize) : mCacheSize;
    }

    void beginJump(final int outgoingViewCount, final boolean bindingsAreCurrent) {
        finishJump();
        final int limit = capacity();
        if (bindingsAreCurrent && outgoingViewCount > 0 && limit > 0) {
            mPriorBindingBudget = Math.max(0, limit - outgoingViewCount);
            if (outgoingViewCount > limit) reserveJumpDonors(limit);
            mPriorBindings = mBound.size();
        }
        mScrapLimit = Math.max(MAX_SCRAP_PER_TYPE, outgoingViewCount);
    }

    private void reserveJumpDonors(final int limit) {
        mPartialJumpRemaining = limit;
        for (final Pool pool : mScrap) {
            pool.mJumpDonors = 0;
            for (final Entry scrap : pool.mViews) {
                if (!scrap.mView.hasTransientState()) pool.mJumpDonors++;
            }
        }
        for (final Entry prior : mBound) {
            if (!prior.mView.hasTransientState()) mScrap.get(prior.mType).mJumpDonors++;
        }
    }

    void keepJumpTarget(final View view) {
        final Entry entry = detachEntry(view);
        if (entry == null) return;
        if (canKeepBinding(entry)) mJumpTarget = entry;
        else releaseBound(view);
    }

    void finishJump() {
        if (mJumpTarget != null) {
            final Entry target = mJumpTarget;
            mJumpTarget = null;
            addToScrap(target);
        }
        if (mPriorBindingBudget != NO_BOUND_JUMP) {
            mPriorBindingBudget = NO_BOUND_JUMP;
            mPriorBindings = 0;
            trimBoundViews(true, true);
            final boolean reservedBindings =
                    mPartialJumpRemaining == NO_BOUND_JUMP || mRetainedPartialRow;
            trimScrap(reservedBindings ? capacity() - mBound.size() : Integer.MAX_VALUE);
        } else if (mScrapLimit > MAX_SCRAP_PER_TYPE) {
            trimScrap(Integer.MAX_VALUE);
        }
        mScrapLimit = MAX_SCRAP_PER_TYPE;
        mPartialJumpRemaining = NO_BOUND_JUMP;
        mRetainedPartialRow = false;
    }

    int adapterSwapGeneration() {
        return mAdapterSwapGeneration;
    }

    boolean isAdapterSwapCurrent(final int swapGeneration) {
        return mAdapterSwapGeneration == swapGeneration;
    }

    private void trimScrap(final int budget) {
        final int swapGeneration = adapterSwapGeneration();
        int remaining = budget;
        for (int index = 0;
                index < mScrap.size() && isAdapterSwapCurrent(swapGeneration);
                index++) {
            final Pool pool = mScrap.get(index);
            final int limit = Math.max(0, Math.min(remaining, MAX_SCRAP_PER_TYPE));
            while (pool.mViews.size() > limit && isAdapterSwapCurrent(swapGeneration)) {
                retireUnboundEntry(pool.mViews.removeLast());
            }
            remaining = Math.max(0, remaining - pool.mViews.size());
        }
    }

    void recycleOutgoing(final View view) {
        if (mPriorBindingBudget == NO_BOUND_JUMP) {
            recycle(view);
            return;
        }
        final Entry entry = detachEntry(view);
        if (entry == null) {
            return;
        }
        recycleOutgoingEntry(entry);
    }

    private void recycleOutgoingEntry(final Entry entry) {
        final BindingGeneration generation = mBindings;
        if (mLayoutPassDepth == 0) {
            finalizeDetached(entry.mView);
            if (!generation.mCurrent || !canKeepBinding(entry)) {
                releaseBound(entry.mView);
                return;
            }
        } else if (!canKeepBinding(entry)) {
            releaseBound(entry.mView);
            return;
        }
        if (mPartialJumpRemaining != NO_BOUND_JUMP) {
            final Pool pool = mScrap.get(entry.mType);
            if (mPartialJumpRemaining == 0 || pool.mJumpDonors == 0) {
                addToScrap(entry);
                return;
            }
            mPartialJumpRemaining--;
            pool.mJumpDonors--;
            mRetainedPartialRow = true;
        }
        mBoundCache.onAdmit(mBound, entry, false);
    }

    boolean canKeepBinding(final View view) {
        final Entry entry = mAttached.get(view);
        return entry != null && canKeepBinding(entry);
    }

    boolean canReuseInPass(final View view) {
        final Entry entry = mAttached.get(view);
        return entry != null && canKeepBinding(entry) && entry.mSharedPool == null;
    }

    boolean canCacheDetached(final View view) {
        return capacity() > 0 && canKeepBinding(view);
    }

    boolean canCacheOutgoing(final View view) {
        return mPriorBindingBudget != NO_BOUND_JUMP && canKeepBinding(view);
    }

    private static boolean canKeepBinding(final Entry entry) {
        return entry.mType != Adapter.IGNORE_ITEM_VIEW_TYPE && !entry.mView.hasTransientState();
    }

    int bindingGeneration() {
        return mBindings.mNumber;
    }

    private static boolean isCurrent(final BindingGeneration generation) {
        return generation.mCurrent;
    }

    private BindingGeneration advanceBindingGeneration() {
        mBindings.mCurrent = false;
        final BindingGeneration next = new BindingGeneration(mBindings.mNumber + 1);
        mBindings = next;
        return next;
    }

    private SparseArray<Entry> obtainUpdateScrap() {
        final SparseArray<Entry> scrap = mUpdateScrapSpare;
        if (scrap != null) {
            mUpdateScrapSpare = null;
            return scrap;
        }
        return new SparseArray<>();
    }

    private void recycleUpdateScrap(final SparseArray<Entry> scrap) {
        scrap.clear();
        if (mUpdateScrapSpare == null) {
            mUpdateScrapSpare = scrap;
        }
    }

    int updateBoundViews(final AdapterUpdate update) {
        final BindingGeneration generation = advanceBindingGeneration();
        mBoundCache.remapGhost(update);
        final List<Entry> previousBound = mBound.isEmpty() ? null : new ArrayList<>(mBound);
        final int previousPrior = mPriorBindings;
        mBound.clear();
        mPriorBindings = 0;
        cancelPreparedContent();
        if (!isCurrent(generation)) {
            retireEntriesBound(previousBound);
            return generation.mNumber;
        }
        if (mJumpTarget != null) {
            final Entry target = mJumpTarget;
            mJumpTarget = null;
            final boolean keep = remapUnchanged(target, update, generation);
            if (!isCurrent(generation)) {
                retireBoundEntry(target);
                retireEntriesBound(previousBound);
                return generation.mNumber;
            }
            if (keep && mJumpTarget == null) {
                mJumpTarget = target;
            } else {
                addToScrap(target);
            }
        }
        if (previousBound != null) {
            for (int index = 0; index < previousBound.size(); index++) {
                final Entry entry = previousBound.get(index);
                if (!isCurrent(generation)) {
                    retireBoundEntry(entry);
                    continue;
                }
                final boolean keep = remapUnchanged(entry, update, generation);
                if (!isCurrent(generation)) {
                    retireBoundEntry(entry);
                    continue;
                }
                if (!keep) {
                    addToScrap(entry);
                    continue;
                }
                if (mPriorBindingBudget != NO_BOUND_JUMP) {
                    if (index < previousPrior) {
                        final int insertAt = Math.min(mPriorBindings, mBound.size());
                        mBound.add(insertAt, entry);
                        mPriorBindings = insertAt + 1;
                    } else {
                        mBound.add(entry);
                    }
                } else if (mBound.size() < capacity()) {
                    mBound.add(entry);
                } else {
                    addToScrap(entry);
                }
            }
        }
        if (!isCurrent(generation)) return generation.mNumber;
        if (mUpdateScrap != null) {
            final SparseArray<Entry> previous = mUpdateScrap;
            mUpdateScrap = null;
            try {
                for (int index = 0; index < previous.size(); index++) {
                    keepForUpdate(previous.valueAt(index), update, generation);
                }
            } finally {
                recycleUpdateScrap(previous);
            }
        }
        return generation.mNumber;
    }

    int reflowPosition(
            final ViewGroup parent,
            final View row,
            final AdapterUpdate update,
            final boolean refresh) {
        final Entry entry = mAttached.get(row);
        if (entry == null) return LayoutManager.INVALID_POSITION;
        final BindingGeneration generation = mBindings;
        if (update != null) {
            return remapUnchanged(entry, update, generation)
                    ? entry.mPosition
                    : LayoutManager.INVALID_POSITION;
        }
        if (!refresh) return entry.mPosition;
        final int previous = entry.mPosition;
        final int next = !entry.mHasId ? previous : findStableIdPrimitive(entry.mId, previous);
        if (next < 0 || next >= getAdapterCount() || !generation.mCurrent)
            return LayoutManager.INVALID_POSITION;
        if (!rebind(parent, row, next, null) || !generation.mCurrent)
            return LayoutManager.INVALID_POSITION;
        entry.mPosition = next;
        return next;
    }

    void scrapForUpdate(final View view, final AdapterUpdate update) {
        final Entry entry = detachEntry(view);
        if (entry != null) keepForUpdate(entry, update, mBindings);
    }

    private void keepForUpdate(
            final Entry entry, final AdapterUpdate update, final BindingGeneration generation) {
        final boolean retain =
                generation.mCurrent
                        && canKeepBinding(entry)
                        && (update == null || remapUnchanged(entry, update, generation));
        if (!generation.mCurrent) {
            releaseBound(entry.mView);
            return;
        }
        if (!retain) {
            addToScrap(entry);
            return;
        }
        if (mUpdateScrap == null) mUpdateScrap = obtainUpdateScrap();
        mUpdateScrap.put(entry.mPosition, entry);
    }

    void finishUpdateLayout() {
        if (mUpdateScrap == null) return;
        final SparseArray<Entry> remaining = mUpdateScrap;
        mUpdateScrap = null;
        final BindingGeneration generation = mBindings;
        try {
            for (int index = 0; index < remaining.size(); index++) {
                final Entry entry = remaining.valueAt(index);
                if (!generation.mCurrent) {
                    retireBoundEntry(entry);
                } else if (mPriorBindingBudget != NO_BOUND_JUMP) {
                    recycleOutgoingEntry(entry);
                } else {
                    addToScrap(entry);
                }
            }
        } finally {
            recycleUpdateScrap(remaining);
        }
    }

    void recycleMeasured(final View view, final int generation) {
        if (mUpdateScrap != null && generation == bindingGeneration()) {
            final Entry entry = mAttached.get(view);
            if (entry != null && entry.mFromUpdateScrap && canKeepBinding(entry)) {
                detachEntry(view);
                mUpdateScrap.put(entry.mPosition, entry);
                return;
            }
        }
        recycle(view);
    }

    private boolean remapUnchanged(
            final Entry entry, final AdapterUpdate update, final BindingGeneration generation) {
        final int next = update.mapPosition(entry.mPosition);
        if (next == LayoutManager.INVALID_POSITION
                || update.payloadAt(next) != AdapterUpdate.UNCHANGED) return false;
        if (entry.mView.hasTransientState()
                || mAdapter.getItemViewType(next) != entry.mType
                || !generation.mCurrent) return false;
        if (entry.mHasId && mAdapter.getItemId(next) != entry.mId) return false;
        if (!generation.mCurrent) return false;
        entry.mPosition = next;
        return true;
    }

    void invalidateBoundViews() {
        final BindingGeneration generation = advanceBindingGeneration();
        mBoundCache.clearGhost();
        final boolean hadJump =
                mPriorBindingBudget != NO_BOUND_JUMP || mScrapLimit > MAX_SCRAP_PER_TYPE;
        final Entry jumpTarget = mJumpTarget;
        mJumpTarget = null;
        resetJumpState();
        finishUpdateLayout();
        if (jumpTarget != null) {
            if (isCurrent(generation)) {
                addToScrap(jumpTarget);
            } else {
                retireBoundEntry(jumpTarget);
            }
        }
        if (!isCurrent(generation)) return;
        cancelPreparedContent();
        if (!isCurrent(generation)) return;
        trimBoundViews(false, false);
        if (!isCurrent(generation)) return;
        if (hadJump) {
            trimScrap(Integer.MAX_VALUE);
        }
    }

    private void trimBoundViews(final boolean recordGhost, final boolean useLiveCapacity) {
        final BindingGeneration generation = mBindings;
        while (isCurrent(generation)) {
            final int target = useLiveCapacity ? capacity() : 0;
            if (mBound.size() <= target) return;
            final Entry evicted;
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
        final Entry entry = detachEntry(view);
        if (entry == null) return;
        if (entry.mType == Adapter.IGNORE_ITEM_VIEW_TYPE || view.hasTransientState()) {
            addToScrap(entry);
            return;
        }
        final BindingGeneration generation = mBindings;
        while (isCurrent(generation) && !view.hasTransientState()) {
            final int currentLimit = capacity();
            if (currentLimit == 0) {
                addToScrap(entry);
                return;
            }
            if (mBound.size() < currentLimit) {
                mBoundCache.onAdmit(mBound, entry, false);
                return;
            }
            final int victim = mBoundCache.selectEvictionIndex(mBound, 0, currentLimit, true);
            final Entry evicted = removeBound(victim < 0 ? 0 : victim);
            mBoundCache.recordEviction(evicted.mPosition);
            addToScrap(evicted);
        }
        addToScrap(entry);
    }

    private int cachedIndex(
            final int position, final int type, final BindingGeneration generation) {
        for (int index = mBound.size() - 1; index >= 0; index--) {
            final Entry entry = mBound.get(index);
            if (entry.mPosition != position || entry.mType != type) continue;
            if (!entry.mView.hasTransientState()) return index;
            releaseBound(removeBound(index).mView);
            if (!generation.mCurrent) return -1;
            index = Math.min(index, mBound.size());
        }
        return -1;
    }

    private Entry removeBound(final int index) {
        if (index < mPriorBindings) mPriorBindings--;
        return mBound.remove(index);
    }

    private Entry takeScrap(final Pool pool, final int type, final BindingGeneration generation) {
        Entry scrap = pool.mViews.pollFirst();
        while (scrap != null && scrap.mView.hasTransientState()) {
            finalizeDetached(scrap.mView);
            release(scrap.mView);
            if (!generation.mCurrent) return null;
            scrap = pool.mViews.pollFirst();
        }
        if (scrap != null || mPriorBindingBudget == NO_BOUND_JUMP) return scrap;
        for (int index = 0;
                index < mPriorBindings && mPriorBindings > mPriorBindingBudget;
                index++) {
            final Entry prior = mBound.get(index);
            if (prior.mType != type) continue;
            removeBound(index);
            mBoundCache.recordEviction(prior.mPosition);
            finalizeDetached(prior.mView);
            if (!generation.mCurrent || prior.mView.hasTransientState()) {
                releaseBound(prior.mView);
                if (!generation.mCurrent) return null;
                index--;
                continue;
            }
            unbind(prior.mView);
            if (!generation.mCurrent || prior.mView.hasTransientState()) {
                release(prior.mView);
                if (!generation.mCurrent) return null;
                index--;
                continue;
            }
            return prior;
        }
        return null;
    }

    int getPrefetchEvictionPosition() {
        final int limit = capacity();
        if (mBound.isEmpty() || mBound.size() < limit) return LayoutManager.INVALID_POSITION;
        final int victim = mBoundCache.selectEvictionIndex(mBound, 0, limit, false);
        return victim < 0 ? LayoutManager.INVALID_POSITION : mBound.get(victim).mPosition;
    }

    boolean prefetch(
            final ViewGroup parent,
            final int position,
            final int width,
            final int height,
            final long deadline) {
        if (mPrefetchCount == 0 || position < 0) return false;
        final BindingGeneration generation = mBindings;
        if (position >= getAdapterCount() || !canPrefetch(generation)) return false;
        final int type = mAdapter.getItemViewType(position);
        if (type == Adapter.IGNORE_ITEM_VIEW_TYPE || !canPrefetch(generation)) return false;
        final int cached = cachedIndex(position, type, generation);
        if (!canPrefetch(generation)) return false;
        if (cached >= 0) return true;
        if (mPreparations != null) {
            if (nanoTime() >= deadline) return false;
            final boolean ready = mPreparations.readyForView(position, width, height);
            if (!canPrefetch(generation)) return false;
            if (!ready) return true;
        }
        final Pool pool = mScrap.get(type);
        final Entry donor = prefetchEviction(pool, type);
        final long estimate =
                donor != null && pool.mReuseCost != 0 ? pool.mReuseCost : pool.estimatedCost();
        if (estimate == 0 || deadline - nanoTime() <= estimate) return false;
        if (donor != null && !offerPrefetchEviction(donor, pool, generation)) return false;
        final View view = obtainView(parent, position, width, height, generation, type);
        return view != null && cachePrefetched(view, generation);
    }

    private boolean canPrefetch(final BindingGeneration generation) {
        return generation.mCurrent && mPrefetchCount != 0;
    }

    private boolean cachePrefetched(final View view, final BindingGeneration generation) {
        while (canPrefetch(generation) && !view.hasTransientState()) {
            final int limit = capacity();
            if (mBound.size() < limit) {
                final Entry entry = detachEntry(view);
                if (entry == null) return false;
                mBoundCache.onAdmit(mBound, entry, true);
                return true;
            }
            if (mBound.isEmpty()) break;
            final int victim = mBoundCache.selectEvictionIndex(mBound, 0, limit, true);
            final Entry evicted = removeBound(victim < 0 ? 0 : victim);
            mBoundCache.recordEviction(evicted.mPosition);
            addToScrap(evicted);
        }
        discard(view);
        return false;
    }

    private Entry prefetchEviction(final Pool pool, final int type) {
        final int limit = capacity();
        if (!pool.mViews.isEmpty()
                || mPriorBindingBudget != NO_BOUND_JUMP
                || mUpdateScrap != null
                || mJumpTarget != null
                || mBound.isEmpty()
                || mBound.size() < limit) return null;
        final int victim = mBoundCache.selectEvictionIndex(mBound, 0, limit, false);
        if (victim < 0) return null;
        final Entry candidate = mBound.get(victim);
        return candidate.mType == type && !candidate.mView.hasTransientState() ? candidate : null;
    }

    private boolean offerPrefetchEviction(
            final Entry donor, final Pool pool, final BindingGeneration generation) {
        final int limit = capacity();
        int victim = mBoundCache.selectEvictionIndex(mBound, 0, limit, true);
        if (victim < 0 || victim >= mBound.size() || mBound.get(victim) != donor) {
            victim = mBound.indexOf(donor);
            if (victim < 0) return false;
        }
        removeBound(victim);
        mBoundCache.recordEviction(donor.mPosition);
        unbind(donor.mView);
        if (!canPrefetch(generation) || donor.mView.hasTransientState()) {
            retireUnboundEntry(donor);
            return false;
        }
        pool.mViews.addFirst(donor);
        return true;
    }

    long nanoTime() {
        return System.nanoTime();
    }

    /**
     * Obtains, binds if needed, and measures the child view for {@code position}.
     *
     * @param viewGroup host collection view
     * @param position adapter position to bind
     * @param widthMeasureSpec width measure specification for the child
     * @param heightMeasureSpec height measure specification for the child
     * @return bound and measured child view
     */
    public View getView(
            final ViewGroup viewGroup,
            final int position,
            final int widthMeasureSpec,
            final int heightMeasureSpec) {
        final BindingGeneration generation = mBindings;
        View view =
                obtainView(
                        viewGroup,
                        position,
                        widthMeasureSpec,
                        heightMeasureSpec,
                        mBindings,
                        mAdapter.getItemViewType(position));
        while (view == null) {
            if (mSceneBindingDepth != 0 && !generation.mCurrent) throw new StaleSceneBinding();
            if (position < 0 || position >= getAdapterCount())
                throw new IllegalStateException(
                        "Adapter removed position " + position + " during binding");
            view =
                    obtainView(
                            viewGroup,
                            position,
                            widthMeasureSpec,
                            heightMeasureSpec,
                            mBindings,
                            mAdapter.getItemViewType(position));
        }
        if (mSceneBindingDepth != 0 && !generation.mCurrent) {
            discard(view);
            throw new StaleSceneBinding();
        }
        return view;
    }

    private View obtainView(
            final ViewGroup viewGroup,
            final int position,
            final int widthMeasureSpec,
            final int heightMeasureSpec,
            final BindingGeneration generation,
            final int type) {
        if (!generation.mCurrent) return null;
        if (mUpdateScrap != null) {
            final int slot = mUpdateScrap.indexOfKey(position);
            if (slot >= 0) {
                final Entry entry = mUpdateScrap.valueAt(slot);
                mUpdateScrap.removeAt(slot);
                if (entry.mType == type && canKeepBinding(entry)) {
                    final View retained =
                            takeView(entry, widthMeasureSpec, heightMeasureSpec, false);
                    entry.mFromUpdateScrap = true;
                    return retained;
                }
                addToScrap(entry);
                if (!generation.mCurrent) return null;
            }
        }
        if (mJumpTarget != null
                && mJumpTarget.mPosition == position
                && mJumpTarget.mType == type
                && !mJumpTarget.mView.hasTransientState()) {
            final Entry prepared = mJumpTarget;
            mJumpTarget = null;
            return takeView(prepared, widthMeasureSpec, heightMeasureSpec, false);
        }
        final int index = cachedIndex(position, type, generation);
        if (!generation.mCurrent) return null;
        if (index >= 0) {
            final Entry bound = removeBound(index);
            mBoundCache.onCacheHit(bound);
            return takeView(bound, widthMeasureSpec, heightMeasureSpec, false);
        }
        final Pool pool = type == Adapter.IGNORE_ITEM_VIEW_TYPE ? null : mScrap.get(type);
        final SharedRowPool shared =
                pool != null && mAdapter instanceof SharedRowPoolProvider
                        ? ((SharedRowPoolProvider) mAdapter).getSharedRowPool(type)
                        : null;
        if (!generation.mCurrent) return null;
        final Entry scrap = pool == null ? null : takeScrap(pool, type, generation);
        final View convert =
                scrap != null
                        ? scrap.mView
                        : shared == null || !generation.mCurrent
                                ? null
                                : shared.take(viewGroup.getContext());
        if (!generation.mCurrent) {
            finalizeDetached(convert);
            release(convert);
            return null;
        }
        final long start = mPrefetchCount != 0 ? nanoTime() : 0;
        final View view;
        try {
            view =
                    bindView(
                            position,
                            convert,
                            viewGroup,
                            widthMeasureSpec,
                            heightMeasureSpec,
                            generation);
        } catch (final RuntimeException | Error failure) {
            finalizeDetached(convert);
            release(convert);
            throw failure;
        }
        if (view != convert) {
            finalizeDetached(convert);
            release(convert);
        }
        if (view == null) return null;
        if (!generation.mCurrent) {
            releaseBound(view);
            return null;
        }
        final boolean reused = view == convert;
        final boolean localDonor = reused && scrap != null;
        final Entry entry = localDonor ? scrap : new Entry(view, type);
        entry.mSharedPool = shared;
        entry.mHostContext = shared == null ? null : viewGroup.getContext();
        entry.mPosition = position;
        mBoundCache.onFreshBind(entry, position);
        final boolean hasStableId = hasStableIdAt(position);
        entry.mHasId = hasStableId;
        entry.mId = hasStableId ? mAdapter.getItemId(position) : 0L;
        takeView(entry, widthMeasureSpec, heightMeasureSpec, !localDonor);
        if (mPrefetchCount != 0 && pool != null) pool.record(reused, nanoTime() - start);
        return view;
    }

    View bindView(
            final int position,
            final View convert,
            final ViewGroup parent,
            final int width,
            final int height,
            final BindingGeneration generation) {
        if (mPreparations != null) {
            final View prepared =
                    mPreparations.bindIfReady(position, width, height, convert, parent);
            if (prepared != null) return prepared;
            if (!generation.mCurrent) return null;
        }
        return Objects.requireNonNull(mAdapter.getView(position, convert, parent));
    }

    void cancelPreparedContent() {
        if (mPreparations != null) mPreparations.clear();
    }

    private View takeView(
            final Entry entry, final int width, final int height, final boolean fresh) {
        entry.mFromUpdateScrap = false;
        final View view = entry.mView;
        if (mHasOrphanViewportEntries) {
            final Entry orphan = findOrphanViewportEntry(view);
            if (orphan != null) {
                removeViewportEntry(orphan);
            }
        }
        mAttached.put(view, entry);
        if (fresh) {
            entry.mMeasured = false;
        }
        measureView(view, width, height);
        return view;
    }

    private int childMeasureSpec(final int parentSpec, final int childDimension) {
        return mExactItemDimensions
                ? parentSpec
                : ViewGroup.getChildMeasureSpec(parentSpec, 0, childDimension);
    }

    private static int defaultLayoutDimension(final int measureSpec) {
        return View.MeasureSpec.getMode(measureSpec) == View.MeasureSpec.UNSPECIFIED
                ? LayoutParams.WRAP_CONTENT
                : LayoutParams.MATCH_PARENT;
    }

    boolean isMeasuredFor(
            final View view, final int widthMeasureSpec, final int heightMeasureSpec) {
        final Entry entry = mAttached.get(view);
        if (entry == null || !entry.mMeasured || view.isLayoutRequested()) {
            return false;
        }
        final LayoutParams layoutParams = view.getLayoutParams();
        if (layoutParams == null) {
            return false;
        }
        return entry.mWidthSpec == childMeasureSpec(widthMeasureSpec, layoutParams.width)
                && entry.mHeightSpec == childMeasureSpec(heightMeasureSpec, layoutParams.height)
                && entry.mMeasuredWidth == view.getMeasuredWidth()
                && entry.mMeasuredHeight == view.getMeasuredHeight();
    }

    /**
     * Measures a child view under the supplied host specifications and records the measurement.
     *
     * @param view child view to measure
     * @param widthMeasureSpec width measure specification
     * @param heightMeasureSpec height measure specification
     * @return layout parameters attached to {@code view}
     */
    public LayoutParams measureView(
            final View view, final int widthMeasureSpec, final int heightMeasureSpec) {
        LayoutParams layoutParams = view.getLayoutParams();

        if (layoutParams == null) {
            layoutParams =
                    new LayoutParams(
                            defaultLayoutDimension(widthMeasureSpec),
                            defaultLayoutDimension(heightMeasureSpec));
            view.setLayoutParams(layoutParams);
        }

        final int childWidthMeasureSpec = childMeasureSpec(widthMeasureSpec, layoutParams.width);
        final int childHeightMeasureSpec = childMeasureSpec(heightMeasureSpec, layoutParams.height);

        final Entry entry = mAttached.get(view);
        final boolean alreadyMeasured =
                entry != null
                        && entry.mMeasured
                        && !view.isLayoutRequested()
                        && entry.mWidthSpec == childWidthMeasureSpec
                        && entry.mHeightSpec == childHeightMeasureSpec
                        && entry.mMeasuredWidth == view.getMeasuredWidth()
                        && entry.mMeasuredHeight == view.getMeasuredHeight();
        if (alreadyMeasured) {
            return layoutParams;
        }

        view.measure(childWidthMeasureSpec, childHeightMeasureSpec);

        if (entry != null) {
            entry.mMeasured = true;
            entry.mWidthSpec = childWidthMeasureSpec;
            entry.mHeightSpec = childHeightMeasureSpec;
            entry.mMeasuredWidth = view.getMeasuredWidth();
            entry.mMeasuredHeight = view.getMeasuredHeight();
        }
        return layoutParams;
    }

    /**
     * Returns the current item count reported by the installed adapter.
     *
     * @return adapter item count, or {@code 0} when no adapter is installed
     */
    public int getAdapterCount() {
        if (mAdapter == null) return 0;
        return mAdapter.getCount();
    }

    /**
     * Returns whether the installed adapter has no items.
     *
     * @return {@code true} when item count is zero
     */
    public boolean isEmpty() {
        return getAdapterCount() == 0;
    }

    /**
     * Replaces the active adapter, clearing recycled pools and reattaching data-set observers.
     *
     * @param adapter new adapter, or {@code null}
     */
    public void setAdapter(final Adapter adapter) {
        setAdapter(adapter, false);
    }

    boolean setAdapter(final Adapter adapter, final boolean preserveRecycledViews) {
        final Adapter oldAdapter = mAdapter;
        final int typeCount = adapter == null ? 0 : adapter.getViewTypeCount();
        final boolean preserveScrap =
                preserveRecycledViews
                        && oldAdapter != null
                        && adapter != null
                        && typeCount > 0
                        && oldAdapter.getViewTypeCount() == typeCount
                        && mScrap.size() == typeCount;

        final int swapGeneration = ++mAdapterSwapGeneration;
        final BindingGeneration generation = advanceBindingGeneration();
        mBoundCache.clearGhost();
        cancelPreparedContent();

        final List<Entry> attached = detachAttachedEntriesForSwap();
        final List<Entry> oldScrap = preserveScrap ? null : takeAllScrapEntriesForSwap(typeCount);

        mDataSetObserverManager.setAdapter(adapter);
        mAdapter = adapter;
        mPreparations = ItemPreparations.forAdapter(adapter);

        resetJumpState();
        if (preserveScrap) {
            finishUpdateLayout();
        } else {
            retireUpdateScrap();
        }
        if (!isAdapterSwapCurrent(swapGeneration)) {
            retireEntriesUnbound(oldScrap);
            retireEntriesBound(attached);
            return false;
        }

        if (mJumpTarget != null) {
            final Entry target = mJumpTarget;
            mJumpTarget = null;
            if (preserveScrap && generation.mCurrent) {
                addToScrap(target);
            } else {
                retireBoundEntry(target);
            }
        }
        if (!isAdapterSwapCurrent(swapGeneration)) {
            retireEntriesUnbound(oldScrap);
            retireEntriesBound(attached);
            return false;
        }

        while (!mBound.isEmpty() && isAdapterSwapCurrent(swapGeneration)) {
            final Entry entry = mBound.remove(mBound.size() - 1);
            if (preserveScrap && generation.mCurrent) {
                addToScrap(entry);
            } else {
                retireBoundEntry(entry);
            }
        }
        if (!isAdapterSwapCurrent(swapGeneration)) {
            retireEntriesUnbound(oldScrap);
            retireEntriesBound(attached);
            return false;
        }

        if (preserveScrap) {
            if (generation.mCurrent) {
                flushSharedScrap();
                if (!isAdapterSwapCurrent(swapGeneration)) {
                    retireEntriesBound(attached);
                    return false;
                }
                trimScrap(Integer.MAX_VALUE);
            } else {
                trimScrap(0);
            }
        } else {
            retireEntriesUnbound(oldScrap);
        }
        if (!isAdapterSwapCurrent(swapGeneration)) {
            retireEntriesBound(attached);
            return false;
        }

        retireEntriesBound(attached);
        return isAdapterSwapCurrent(swapGeneration);
    }

    private void resetJumpState() {
        mScrapLimit = MAX_SCRAP_PER_TYPE;
        mPriorBindingBudget = NO_BOUND_JUMP;
        mPartialJumpRemaining = NO_BOUND_JUMP;
        mPriorBindings = 0;
        mRetainedPartialRow = false;
    }

    private void retireUpdateScrap() {
        if (mUpdateScrap == null) return;
        final SparseArray<Entry> remaining = mUpdateScrap;
        mUpdateScrap = null;
        try {
            for (int index = 0; index < remaining.size(); index++) {
                retireBoundEntry(remaining.valueAt(index));
            }
        } finally {
            recycleUpdateScrap(remaining);
        }
    }

    private List<Entry> detachAttachedEntriesForSwap() {
        final List<Entry> attached =
                mAttached.isEmpty() ? null : new ArrayList<>(mAttached.values());
        mAttached.clear();
        if (!mViewportEntries.isEmpty()) {
            for (int index = 0; index < mViewportEntries.size(); index++) {
                final Entry previous = mViewportEntries.get(index);
                final Entry orphan = new Entry(previous.mView, Adapter.IGNORE_ITEM_VIEW_TYPE);
                orphan.mPosition = previous.mPosition;
                orphan.mViewportSlot = index;
                previous.mViewportSlot = -1;
                mViewportEntries.set(index, orphan);
            }
            mHasOrphanViewportEntries = true;
        }
        return attached;
    }

    private List<Entry> takeAllScrapEntriesForSwap(final int nextTypeCount) {
        List<Entry> oldScrap = null;
        for (int index = 0; index < mScrap.size(); index++) {
            final ArrayDeque<Entry> views = mScrap.get(index).mViews;
            while (!views.isEmpty()) {
                if (oldScrap == null) oldScrap = new ArrayList<>();
                oldScrap.add(views.removeLast());
            }
        }
        mScrap.clear();
        for (int index = 0; index < nextTypeCount; index++) mScrap.add(new Pool());
        return oldScrap;
    }

    private void retireEntriesUnbound(final List<Entry> entries) {
        if (entries == null) return;
        for (int index = 0; index < entries.size(); index++) {
            retireUnboundEntry(entries.get(index));
        }
    }

    private void retireEntriesBound(final List<Entry> entries) {
        if (entries == null) return;
        for (int index = 0; index < entries.size(); index++) {
            retireBoundEntry(entries.get(index));
        }
    }

    private void flushSharedScrap() {
        List<Entry> shared = null;
        for (int index = 0; index < mScrap.size(); index++) {
            final Iterator<Entry> views = mScrap.get(index).mViews.iterator();
            while (views.hasNext()) {
                final Entry entry = views.next();
                if (entry.mSharedPool != null) {
                    views.remove();
                    if (shared == null) shared = new ArrayList<>();
                    shared.add(entry);
                }
            }
        }
        retireEntriesUnbound(shared);
    }

    /** Releases all cached, prefetched, and scrap views held by this manager. */
    public void clearRecycledViews() {
        final int swapGeneration = adapterSwapGeneration();
        advanceBindingGeneration();
        mBoundCache.clearGhost();
        resetJumpState();
        retireUpdateScrap();
        cancelPreparedContent();
        if (!isAdapterSwapCurrent(swapGeneration)) return;
        if (mJumpTarget != null) {
            final Entry target = mJumpTarget;
            mJumpTarget = null;
            retireBoundEntry(target);
        }
        while (!mBound.isEmpty() && isAdapterSwapCurrent(swapGeneration)) {
            retireBoundEntry(mBound.remove(mBound.size() - 1));
        }
        if (!isAdapterSwapCurrent(swapGeneration)) return;
        trimScrap(0);
    }

    void detach() {
        invalidateBoundViews();
        List<Entry> retiring = null;
        for (int index = 0; index < mScrap.size(); index++) {
            final Iterator<Entry> views = mScrap.get(index).mViews.iterator();
            while (views.hasNext()) {
                final Entry entry = views.next();
                if (entry.mSharedPool != null || entry.mView instanceof RowLifecycle) {
                    views.remove();
                    if (retiring == null) retiring = new ArrayList<>();
                    retiring.add(entry);
                }
            }
        }
        if (retiring != null) {
            for (int index = 0; index < retiring.size(); index++) {
                retireUnboundEntry(retiring.get(index));
            }
        }
    }

    /**
     * Registers an observer to receive data-set notifications across adapter replacements.
     *
     * @param dataSetObserver observer to register
     */
    public void registerDataSetObserver(final DataSetObserver dataSetObserver) {
        mDataSetObserverManager.registerDataSetObserver(dataSetObserver);
    }

    /**
     * Unregisters a previously registered data-set observer.
     *
     * @param dataSetObserver observer to unregister
     */
    public void unregisterDataSetObserver(final DataSetObserver dataSetObserver) {
        mDataSetObserverManager.unregisterDataSetObserver(dataSetObserver);
    }
}
