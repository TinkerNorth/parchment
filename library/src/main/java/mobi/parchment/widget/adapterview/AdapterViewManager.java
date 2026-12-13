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
    private final List<Pool> mScrap = new ArrayList<>();
    private final List<Entry> mBound = new ArrayList<>();
    private SparseArray<Entry> mUpdateScrap;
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
    private int mSceneBindingDepth;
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

    private static final class Entry {
        private final View mView;
        private final int mType;
        private int mPosition;
        private long mId;
        private boolean mHasId;
        private boolean mMeasured;
        private int mWidthSpec;
        private int mHeightSpec;
        private boolean mFromUpdateScrap;
        private SharedRowPool mSharedPool;
        private Context mHostContext;

        private Entry(final View view, final int type) {
            mView = view;
            mType = type;
        }
    }

    void discard(final View row) {
        if (mAttached.remove(row) == null || !(row instanceof RowLifecycle)) return;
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

    /**
     * Returns a detached child view to the scrap pool or releases it when unrecyclable.
     *
     * @param removedView detached child view
     */
    public void recycle(final View removedView) {
        final Entry entry = mAttached.remove(removedView);
        if (entry != null) addToScrap(entry);
    }

    private void addToScrap(final Entry entry) {
        final int generation = bindingGeneration();
        finalizeDetached(entry.mView);
        if (generation != bindingGeneration() || !canKeepBinding(entry)) {
            releaseBound(entry.mView);
            return;
        }
        unbind(entry.mView);
        if (generation != bindingGeneration()) {
            release(entry.mView);
            return;
        }
        if (entry.mSharedPool != null
                && mPriorBindingBudget == NO_BOUND_JUMP
                && entry.mView.getParent() == null
                && !entry.mView.isAttachedToWindow()) {
            entry.mSharedPool.offer(entry.mHostContext, entry.mView);
            return;
        }
        final ArrayDeque<Entry> scrap = mScrap.get(entry.mType).mViews;
        if (scrap.size() < mScrapLimit && !entry.mView.hasTransientState()) {
            scrap.addLast(entry);
        } else {
            release(entry.mView);
        }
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
        trimBoundViews(capacity());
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
        trimBoundViews(capacity());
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

    void remapBoundPosition(final View view, final int position) {
        final Entry entry = mAttached.get(view);
        entry.mPosition = position;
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
        final Entry entry = mAttached.remove(view);
        if (entry == null) return;
        if (canKeepBinding(entry)) mJumpTarget = entry;
        else releaseBound(view);
    }

    void finishJump() {
        if (mJumpTarget != null) {
            addToScrap(mJumpTarget);
            mJumpTarget = null;
        }
        if (mPriorBindingBudget != NO_BOUND_JUMP) {
            mPriorBindingBudget = NO_BOUND_JUMP;
            mPriorBindings = 0;
            trimBoundViews(capacity());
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

    private void trimScrap(final int budget) {
        int remaining = budget;
        for (final Pool pool : mScrap) {
            final int limit = Math.min(remaining, MAX_SCRAP_PER_TYPE);
            while (pool.mViews.size() > limit) release(pool.mViews.removeLast().mView);
            remaining -= pool.mViews.size();
        }
    }

    void recycleOutgoing(final View view) {
        if (mPriorBindingBudget == NO_BOUND_JUMP) {
            recycle(view);
            return;
        }
        final Entry entry = mAttached.remove(view);
        if (entry == null) {
            return;
        }
        recycleOutgoingEntry(entry);
    }

    private void recycleOutgoingEntry(final Entry entry) {
        final int generation = bindingGeneration();
        finalizeDetached(entry.mView);
        if (generation != bindingGeneration() || !canKeepBinding(entry)) {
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
        mBound.add(entry);
    }

    boolean canKeepBinding(final View view) {
        final Entry entry = mAttached.get(view);
        return entry != null && canKeepBinding(entry);
    }

    private static boolean canKeepBinding(final Entry entry) {
        return entry.mType != Adapter.IGNORE_ITEM_VIEW_TYPE && !entry.mView.hasTransientState();
    }

    int bindingGeneration() {
        return mBindings.mNumber;
    }

    private int advanceBindingGeneration() {
        mBindings.mCurrent = false;
        final int next = mBindings.mNumber + 1;
        mBindings = new BindingGeneration(next);
        return next;
    }

    int updateBoundViews(final AdapterUpdate update) {
        final int generation = advanceBindingGeneration();
        cancelPreparedContent();
        if (mJumpTarget != null) {
            final boolean keep = remapUnchanged(mJumpTarget, update, generation);
            if (generation != bindingGeneration()) return generation;
            if (!keep) {
                final Entry target = mJumpTarget;
                mJumpTarget = null;
                addToScrap(target);
            }
        }
        for (int index = mBound.size() - 1;
                index >= 0 && generation == bindingGeneration();
                index--) {
            final Entry entry = mBound.get(index);
            final boolean keep = remapUnchanged(entry, update, generation);
            if (generation != bindingGeneration()) return generation;
            if (!keep) addToScrap(removeBound(index));
        }
        if (generation != bindingGeneration()) return generation;
        if (mUpdateScrap != null) {
            final SparseArray<Entry> previous = mUpdateScrap;
            mUpdateScrap = null;
            for (int index = 0; index < previous.size(); index++) {
                keepForUpdate(previous.valueAt(index), update, generation);
            }
        }
        return generation;
    }

    int reflowPosition(
            final ViewGroup parent,
            final View row,
            final AdapterUpdate update,
            final boolean refresh) {
        final Entry entry = mAttached.get(row);
        if (entry == null) return LayoutManager.INVALID_POSITION;
        final int generation = bindingGeneration();
        if (update != null) {
            return remapUnchanged(entry, update, generation)
                    ? entry.mPosition
                    : LayoutManager.INVALID_POSITION;
        }
        if (!refresh) return entry.mPosition;
        final int previous = entry.mPosition;
        final int next = !entry.mHasId ? previous : findStableIdPrimitive(entry.mId, previous);
        if (next < 0 || next >= getAdapterCount() || generation != bindingGeneration())
            return LayoutManager.INVALID_POSITION;
        if (!rebind(parent, row, next, null) || generation != bindingGeneration())
            return LayoutManager.INVALID_POSITION;
        entry.mPosition = next;
        return next;
    }

    void scrapForUpdate(final View view, final AdapterUpdate update) {
        final Entry entry = mAttached.remove(view);
        if (entry != null) keepForUpdate(entry, update, bindingGeneration());
    }

    private void keepForUpdate(
            final Entry entry, final AdapterUpdate update, final int generation) {
        final boolean retain =
                generation == bindingGeneration()
                        && canKeepBinding(entry)
                        && (update == null || remapUnchanged(entry, update, generation));
        if (generation != bindingGeneration()) {
            releaseBound(entry.mView);
            return;
        }
        if (!retain) {
            addToScrap(entry);
            return;
        }
        if (mUpdateScrap == null) mUpdateScrap = new SparseArray<>();
        mUpdateScrap.put(entry.mPosition, entry);
    }

    void finishUpdateLayout() {
        if (mUpdateScrap == null) return;
        final SparseArray<Entry> remaining = mUpdateScrap;
        mUpdateScrap = null;
        final int generation = bindingGeneration();
        for (int index = 0; index < remaining.size(); index++) {
            final Entry entry = remaining.valueAt(index);
            if (generation != bindingGeneration()) {
                releaseBound(entry.mView);
            } else if (mPriorBindingBudget != NO_BOUND_JUMP) {
                recycleOutgoingEntry(entry);
            } else {
                addToScrap(entry);
            }
        }
    }

    void recycleMeasured(final View view, final int generation) {
        if (mUpdateScrap != null && generation == bindingGeneration()) {
            final Entry entry = mAttached.get(view);
            if (entry != null && entry.mFromUpdateScrap && canKeepBinding(entry)) {
                mAttached.remove(view);
                mUpdateScrap.put(entry.mPosition, entry);
                return;
            }
        }
        recycle(view);
    }

    private boolean remapUnchanged(
            final Entry entry, final AdapterUpdate update, final int generation) {
        final int next = update.mapPosition(entry.mPosition);
        if (next == LayoutManager.INVALID_POSITION
                || update.payloadAt(next) != AdapterUpdate.UNCHANGED) return false;
        if (entry.mView.hasTransientState()
                || mAdapter.getItemViewType(next) != entry.mType
                || generation != bindingGeneration()) return false;
        if (entry.mHasId && mAdapter.getItemId(next) != entry.mId) return false;
        if (generation != bindingGeneration()) return false;
        entry.mPosition = next;
        return true;
    }

    void invalidateBoundViews() {
        advanceBindingGeneration();
        finishUpdateLayout();
        cancelPreparedContent();
        finishJump();
        trimBoundViews(0);
    }

    private void trimBoundViews(final int limit) {
        while (mBound.size() > limit) addToScrap(removeBound(0));
    }

    void recycleDetached(final View view) {
        final Entry entry = mAttached.remove(view);
        if (entry == null) return;
        final int limit = capacity();
        if (limit == 0
                || entry.mType == Adapter.IGNORE_ITEM_VIEW_TYPE
                || view.hasTransientState()) {
            addToScrap(entry);
            return;
        }
        trimBoundViews(limit - 1);
        mBound.add(entry);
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

    private Entry takeScrap(final Pool pool, final int type) {
        Entry scrap = pool.mViews.pollFirst();
        while (scrap != null && scrap.mView.hasTransientState()) {
            release(scrap.mView);
            scrap = pool.mViews.pollFirst();
        }
        if (scrap != null || mPriorBindingBudget == NO_BOUND_JUMP) return scrap;
        for (int index = 0;
                index < mPriorBindings && mPriorBindings > mPriorBindingBudget;
                index++) {
            final Entry prior = mBound.get(index);
            if (prior.mType != type) continue;
            removeBound(index);
            final boolean reusable = !prior.mView.hasTransientState();
            unbind(prior.mView);
            if (reusable && !prior.mView.hasTransientState()) return prior;
            release(prior.mView);
            index--;
        }
        return null;
    }

    int getPrefetchEvictionPosition() {
        if (mBound.isEmpty() || mBound.size() < capacity()) return LayoutManager.INVALID_POSITION;
        return mBound.get(0).mPosition;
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
            if (mBound.size() < capacity()) {
                final Entry entry = mAttached.remove(view);
                if (entry == null) return false;
                mBound.add(entry);
                return true;
            }
            addToScrap(removeBound(0));
        }
        discard(view);
        return false;
    }

    private Entry prefetchEviction(final Pool pool, final int type) {
        if (!pool.mViews.isEmpty()
                || mPriorBindingBudget != NO_BOUND_JUMP
                || mUpdateScrap != null
                || mJumpTarget != null
                || getPrefetchEvictionPosition() == LayoutManager.INVALID_POSITION) return null;
        final Entry oldest = mBound.get(0);
        return oldest.mType == type && !oldest.mView.hasTransientState() ? oldest : null;
    }

    private boolean offerPrefetchEviction(
            final Entry donor, final Pool pool, final BindingGeneration generation) {
        removeBound(0);
        unbind(donor.mView);
        if (!canPrefetch(generation) || donor.mView.hasTransientState()) {
            release(donor.mView);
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
            return takeView(bound, widthMeasureSpec, heightMeasureSpec, false);
        }
        final Pool pool = type == Adapter.IGNORE_ITEM_VIEW_TYPE ? null : mScrap.get(type);
        final SharedRowPool shared =
                pool != null && mAdapter instanceof SharedRowPoolProvider
                        ? ((SharedRowPoolProvider) mAdapter).getSharedRowPool(type)
                        : null;
        if (!generation.mCurrent) return null;
        final Entry scrap = pool == null ? null : takeScrap(pool, type);
        final View convert =
                scrap != null
                        ? scrap.mView
                        : shared == null || !generation.mCurrent
                                ? null
                                : shared.take(viewGroup.getContext());
        if (!generation.mCurrent) {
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
            release(convert);
            throw failure;
        }
        if (view != convert) release(convert);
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
        mAttached.put(view, entry);
        if (fresh) {
            entry.mMeasured = false;
        }
        measureView(view, width, height);
        return view;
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
            layoutParams = new LayoutParams(widthMeasureSpec, heightMeasureSpec);
            view.setLayoutParams(layoutParams);
        }

        final int childWidthMeasureSpec =
                mExactItemDimensions
                        ? widthMeasureSpec
                        : ViewGroup.getChildMeasureSpec(widthMeasureSpec, 0, layoutParams.width);
        final int childHeightMeasureSpec =
                mExactItemDimensions
                        ? heightMeasureSpec
                        : ViewGroup.getChildMeasureSpec(heightMeasureSpec, 0, layoutParams.height);

        final Entry entry = mAttached.get(view);
        final boolean alreadyMeasured =
                entry != null
                        && entry.mMeasured
                        && !view.isLayoutRequested()
                        && entry.mWidthSpec == childWidthMeasureSpec
                        && entry.mHeightSpec == childHeightMeasureSpec;
        if (alreadyMeasured) {
            return layoutParams;
        }

        view.measure(childWidthMeasureSpec, childHeightMeasureSpec);

        if (entry != null) {
            entry.mMeasured = true;
            entry.mWidthSpec = childWidthMeasureSpec;
            entry.mHeightSpec = childHeightMeasureSpec;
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
        advanceBindingGeneration();
        cancelPreparedContent();
        mDataSetObserverManager.setAdapter(adapter);
        mAdapter = adapter;
        mPreparations = ItemPreparations.forAdapter(adapter);

        final int typeCount = adapter == null ? 0 : adapter.getViewTypeCount();

        clearRecycledViews();
        for (final Entry entry : mAttached.values()) releaseBound(entry.mView);
        mAttached.clear();
        mScrap.clear();
        for (int index = 0; index < typeCount; index++) mScrap.add(new Pool());
    }

    /** Releases all cached, prefetched, and scrap views held by this manager. */
    public void clearRecycledViews() {
        advanceBindingGeneration();
        finishUpdateLayout();
        cancelPreparedContent();
        if (mJumpTarget != null) releaseBound(mJumpTarget.mView);
        mJumpTarget = null;
        mScrapLimit = MAX_SCRAP_PER_TYPE;
        mPriorBindingBudget = NO_BOUND_JUMP;
        mPartialJumpRemaining = NO_BOUND_JUMP;
        mPriorBindings = 0;
        while (!mBound.isEmpty()) releaseBound(mBound.remove(mBound.size() - 1).mView);
        trimScrap(0);
    }

    void detach() {
        invalidateBoundViews();
        final List<View> retiring = new ArrayList<>();
        for (final Pool pool : mScrap) {
            final Iterator<Entry> views = pool.mViews.iterator();
            while (views.hasNext()) {
                final View row = views.next().mView;
                if (row instanceof RowLifecycle) {
                    views.remove();
                    retiring.add(row);
                }
            }
        }
        for (final View row : retiring) release(row);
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
