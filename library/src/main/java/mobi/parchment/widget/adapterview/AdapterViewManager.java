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
import java.util.List;
import java.util.concurrent.Executor;

/** Coordinates adapter observation, child view binding, caching, prefetching, and recycling. */
public class AdapterViewManager {

    private final DataSetObserverManager mDataSetObserverManager = new DataSetObserverManager();
    private final boolean mExactItemDimensions;
    private final ScrapPoolRegistry mScrap = new ScrapPoolRegistry();
    private final BoundAndUpdateCache mCache;
    private final RowMeasureCache mMeasure;
    private final PreparedJobPool mJobs;
    private final PreparedRowPipeline mPipeline;
    private final AdapterViewObtainCoordinator mObtain;
    private AdapterBindingStrategy mStrategy = AdapterBindingStrategy.EMPTY;
    private DataSetObserver mSharedObserverTarget;
    private SharedDataSetObserverHost mSharedObserverHost;
    private int mSceneBindingDepth;
    private int mBindingGeneration;
    private BindingGeneration mBindings = new BindingGeneration();

    /** Creates a view recycler using standard child layout-parameter measurement. */
    public AdapterViewManager() {
        this(false);
    }

    AdapterViewManager(final boolean exactItemDimensions) {
        mExactItemDimensions = exactItemDimensions;
        mCache = new BoundAndUpdateCache(this, mScrap);
        mMeasure = new RowMeasureCache(this, mCache, mScrap);
        mJobs = new PreparedJobPool(this, mCache, mMeasure, mScrap);
        mPipeline = new PreparedRowPipeline(this, mCache, mMeasure, mScrap, mJobs);
        mObtain =
                new AdapterViewObtainCoordinator(
                        this, mCache, mMeasure, mScrap, mJobs, mDataSetObserverManager);
    }

    /**
     * Creates a recycler for layouts that assign both dimensions of each item.
     *
     * @return new view manager measuring children with exact specs
     */
    public static AdapterViewManager withExactItemDimensions() {
        return new AdapterViewManager(true);
    }

    static boolean usesExactItemDimensions(final AdapterViewManager manager) {
        return manager.mExactItemDimensions;
    }

    boolean exactItemDimensions() {
        return mExactItemDimensions;
    }

    boolean tracksLayoutDirection() {
        return mExactItemDimensions || mCache.deferredMeasurementHook() != null;
    }

    void setLifecycleHook(final ChildCacheLifecycleHook hook) {
        mCache.setLifecycleHook(hook);
    }

    void setDeferredMeasurementHook(final DeferredMeasurementHook hook) {
        mCache.setDeferredMeasurementHook(hook);
    }

    static final class BindingGeneration extends AdapterBindingStrategy.LookupGuard {
        private boolean mCurrent = true;

        @Override
        boolean isCurrent() {
            return mCurrent;
        }

        void invalidate() {
            mCurrent = false;
        }
    }

    static final class StaleSceneBinding extends IllegalStateException {
        private static final long serialVersionUID = 1L;
    }

    static final class Entry implements BoundViewCache.Slot {
        final View mView;
        final int mType;
        int mPosition;
        long mBindGeneration;
        long mId;
        boolean mHasId;
        boolean mMeasured;
        boolean mMeasuredRtl;
        byte mMeasurementDepth;
        boolean mRetireAfterMeasurement;
        long mDeferredLegacyNanos;
        boolean mDeferredReuse;
        boolean mPrefetchMeasured;
        boolean mDisplayListWarmed;
        int mConfigGeneration;
        int mWidthSpec;
        int mHeightSpec;
        int mMeasuredWidth;
        int mMeasuredHeight;
        boolean mFromUpdateScrap;
        boolean mFromDataUpdate;
        int mViewportSlot = -1;
        SharedRowPool mSharedPool;
        Context mHostContext;
        int mCacheFreq;
        boolean mMainQueue;
        long mCacheSeq;
        boolean mPrefetched;

        Entry(final View view, final int type) {
            mView = view;
            mType = type;
        }

        void beginMeasurement() {
            if (mMeasurementDepth == Byte.MAX_VALUE) {
                throw new IllegalStateException("Too many nested row measurements");
            }
            mMeasurementDepth++;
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

    enum BindingMode {
        LEGACY,
        STAGED,
        PREPARED;

        static BindingMode staged(final boolean prepared) {
            return prepared ? PREPARED : STAGED;
        }
    }

    void installStrategy(final AdapterBindingStrategy strategy) {
        mStrategy = strategy;
    }

    void beginSceneBindings() {
        mSceneBindingDepth++;
    }

    void endSceneBindings() {
        mSceneBindingDepth--;
    }

    void beginLayoutPass() {
        mCache.mLayoutPassDepth++;
    }

    void endLayoutPass() {
        if (mCache.mLayoutPassDepth > 0) mCache.mLayoutPassDepth--;
        final DeferredMeasurementHook hook = mCache.deferredMeasurementHook();
        if (mCache.mLayoutPassDepth == 0 && hook != null) hook.finishLayoutPass();
    }

    void beginPassiveLayoutPass() {
        mCache.mLayoutPassDepth++;
        mCache.mPassiveLayoutPassDepth++;
    }

    void endPassiveLayoutPass() {
        if (mCache.mPassiveLayoutPassDepth > 0) mCache.mPassiveLayoutPassDepth--;
        endLayoutPass();
    }

    boolean isInLayoutPass() {
        return mCache.mLayoutPassDepth > 0;
    }

    void updateBoundCacheViewport(
            final int firstPosition,
            final int lastPosition,
            final int scrollDirection,
            final boolean fastScroll) {
        mCache.mBoundCache.updateViewport(firstPosition, lastPosition, scrollDirection, fastScroll);
    }

    void updateBoundCacheViewport(
            final int firstPosition,
            final int lastPosition,
            final int scrollDirection,
            final boolean fastScroll,
            final int circularItemCount) {
        mCache.mBoundCache.updateViewport(
                firstPosition, lastPosition, scrollDirection, fastScroll, circularItemCount);
    }

    void setBoundCacheLandingZone(final int firstPosition, final int lastPosition) {
        mCache.mBoundCache.setLandingZone(firstPosition, lastPosition);
    }

    void clearBoundCacheLandingZone() {
        mCache.mBoundCache.clearLandingZone();
    }

    void clearBoundCacheKinematics() {
        mCache.mBoundCache.clearKinematicState();
    }

    boolean isAttached(final View view) {
        return mCache.isAttached(view);
    }

    void markInViewport(final View view, final int position) {
        mCache.markInViewport(view, position);
    }

    boolean clearInViewport(final View view) {
        return mCache.clearInViewport(view);
    }

    boolean isInViewport(final View view) {
        return mCache.isInViewport(view);
    }

    int viewportPosition(final View view) {
        return mCache.viewportPosition(view);
    }

    long bindGenerationForView(final View view) {
        return mCache.bindGenerationForView(view);
    }

    long viewportBindGeneration() {
        return mCache.mViewportBindGeneration;
    }

    int viewportCount() {
        return mCache.mViewportEntries.size();
    }

    View findViewportView(final int position) {
        return mCache.findViewportView(position);
    }

    View viewportViewAt(final int index) {
        return mCache.mViewportEntries.get(index).mView;
    }

    int viewportPositionAt(final int index) {
        return mCache.mViewportEntries.get(index).mPosition;
    }

    int viewportViewTypeAt(final int index) {
        return mCache.mViewportEntries.get(index).mType;
    }

    boolean viewportHasStableIdAt(final int index) {
        return mCache.mViewportEntries.get(index).mHasId;
    }

    long viewportStableIdAt(final int index) {
        return mCache.mViewportEntries.get(index).mId;
    }

    int boundCount() {
        return mCache.mBound.size();
    }

    int boundCapacity() {
        return mCache.capacity();
    }

    int boundPositionAt(final int index) {
        return mCache.mBound.get(index).mPosition;
    }

    int boundViewTypeAt(final int index) {
        return mCache.mBound.get(index).mType;
    }

    boolean boundHasStableIdAt(final int index) {
        return mCache.mBound.get(index).mHasId;
    }

    long boundStableIdAt(final int index) {
        return mCache.mBound.get(index).mId;
    }

    boolean hasBoundCached(final int position) {
        return mCache.hasBoundCached(mStrategy, position);
    }

    View peekBoundView(final int position) {
        return mCache.peekBoundView(mStrategy, position);
    }

    void setFillBoundHeadroom(final int headroom) {
        mCache.mFillBoundHeadroom = Math.max(0, headroom);
    }

    void clearFillBoundHeadroom() {
        mCache.mFillBoundHeadroom = 0;
        if (mCache.mPriorBindingBudget == BoundAndUpdateCache.NO_BOUND_JUMP) {
            mCache.trimBoundViews(true, true);
        }
    }

    boolean canPreserveDrawnChildrenInParentCache() {
        return mCache.canPreserveDrawnChildrenInParentCache();
    }

    void remapViewportPositions(final AdapterUpdate update) {
        mCache.remapViewportPositions(update);
    }

    void clearAllInViewport() {
        mCache.clearAllInViewport();
    }

    void discard(final View row) {
        mCache.discard(row);
    }

    View takePoolContent(final View row) {
        return row;
    }

    View adapterContent(final View view) {
        return view;
    }

    View bindView(
            final int position,
            final View convert,
            final ViewGroup parent,
            final int widthSpec,
            final int heightSpec,
            final BindingGeneration generation,
            final BindingMode mode,
            final Object prepared) {
        return mStrategy.bindView(
                position,
                convert,
                parent,
                widthSpec,
                heightSpec,
                generation,
                mode,
                prepared,
                mJobs.preparations());
    }

    long nanoTime() {
        return ScrollAnimator.defaultNowNanos();
    }

    /**
     * Returns a detached child view to the scrap pool or releases it when unrecyclable.
     *
     * @param removedView detached child view
     */
    public void recycle(final View removedView) {
        final Entry entry = mCache.detachEntry(removedView);
        if (entry != null) mCache.addToScrap(entry);
    }

    /**
     * Sets the maximum number of bound off-screen views retained for rapid reattachment.
     *
     * @param size nonnegative cache capacity
     */
    public void setItemViewCacheSize(final int size) {
        if (size < 0) {
            throw new IllegalArgumentException("Item view cache size must be nonnegative");
        }
        mCache.mCacheSize = size;
        mCache.trimBoundViews(true, true);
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
        return mCache.mPrefetchCount;
    }

    void setPrefetchCount(final int count) {
        if (count < 0 || count > 2) {
            throw new IllegalArgumentException("Item prefetch count must be between 0 and 2");
        }
        if (count == 0) cancelPreparedContent();
        mCache.mPrefetchCount = count;
        mCache.trimBoundViews(true, true);
    }

    boolean hasStableIds() {
        return mStrategy.hasStableIds();
    }

    boolean hasStableIdAt(final int position) {
        final BindingGeneration generation = mBindings;
        return hasStableIds()
                && generation.isCurrent()
                && position >= 0
                && position < getAdapterCount()
                && generation.isCurrent();
    }

    long stableIdValueAt(final int position) {
        return mStrategy.itemId(position);
    }

    Long stableIdAt(final int position) {
        if (!hasStableIdAt(position)) return null;
        final BindingGeneration generation = mBindings;
        final long id = mStrategy.itemId(position);
        return generation.isCurrent() ? id : null;
    }

    int boundPosition(final View view) {
        final Entry entry = mCache.mAttached.get(view);
        return entry == null ? LayoutManager.INVALID_POSITION : entry.mPosition;
    }

    Long getBoundId(final View view) {
        return view != null && hasStableIds() ? recordedId(view) : null;
    }

    Long recordedId(final View view) {
        final Entry entry = mCache.mAttached.get(view);
        return entry == null || !entry.mHasId ? null : entry.mId;
    }

    boolean hasRecordedId(final View view) {
        final Entry entry = mCache.mAttached.get(view);
        return entry != null && entry.mHasId;
    }

    long recordedIdValue(final View view) {
        final Entry entry = mCache.mAttached.get(view);
        return entry == null ? 0L : entry.mId;
    }

    int findStableId(final Long id, final int previous) {
        return id == null ? LayoutManager.INVALID_POSITION : findStableIdPrimitive(id, previous);
    }

    int findStableIdPrimitive(final long id, final int previous) {
        return mCache.findStableIdPrimitive(mStrategy, id, previous);
    }

    boolean hasCompatibleType(final View view, final int position) {
        final Entry entry = mCache.mAttached.get(view);
        final int type = mStrategy.itemViewType(position);
        return type >= 0 && entry != null && entry.mType == type;
    }

    boolean rebind(
            final ViewGroup parent, final View view, final int position, final Object payload) {
        return mObtain.rebind(mStrategy, parent, view, position, payload);
    }

    void beginJump(final int outgoingViewCount, final boolean bindingsAreCurrent) {
        mCache.beginJump(outgoingViewCount, bindingsAreCurrent, LayoutManager.INVALID_POSITION);
    }

    void beginJump(
            final int outgoingViewCount,
            final boolean bindingsAreCurrent,
            final int jumpTargetPosition) {
        mCache.beginJump(outgoingViewCount, bindingsAreCurrent, jumpTargetPosition);
    }

    void keepJumpTarget(final View view) {
        mCache.keepJumpTarget(view);
    }

    void finishJump() {
        mCache.finishJump();
    }

    int adapterSwapGeneration() {
        return mCache.adapterSwapGeneration();
    }

    boolean isAdapterSwapCurrent(final int swapGeneration) {
        return mCache.isAdapterSwapCurrent(swapGeneration);
    }

    int remainingScrapCapacity(final int viewType) {
        return mScrap.remainingCapacity(mStrategy.mAdapter, viewType);
    }

    boolean offerWarmedView(final int viewType, final View view, final int swapGeneration) {
        return mScrap.offerWarmedView(
                mStrategy,
                viewType,
                view,
                isAdapterSwapCurrent(swapGeneration),
                mCache.configGeneration());
    }

    void setStagedPrepareExecutorForTest(final Executor executor) {
        mPipeline.setStagedPrepareExecutorForTest(executor);
    }

    void setPreparationCapacity(final int capacity) {
        mJobs.setPreparationCapacity(capacity);
    }

    boolean hasPendingPreparedJob() {
        return mJobs.hasPendingPreparedJob(mStrategy, true);
    }

    boolean hasPendingPreparedJob(final boolean allowDisplayListWarmup) {
        return mJobs.hasPendingPreparedJob(mStrategy, allowDisplayListWarmup);
    }

    int nextPendingPreparedPosition(final boolean allowDisplayListWarmup) {
        return mJobs.nextPendingPreparedPosition(mStrategy, allowDisplayListWarmup);
    }

    int nextPendingMeasurePosition() {
        return mJobs.nextPendingMeasurePosition(mStrategy);
    }

    boolean cancelPreparedJob(final int position) {
        return mJobs.cancelPreparedJob(position);
    }

    boolean cancelNonWarmupPreparedJob(final int position) {
        return mJobs.cancelNonWarmupPreparedJob(position);
    }

    void clearDisplayListWarmupJobs() {
        mJobs.clearDisplayListWarmupJobs();
    }

    boolean hasIncompleteUiJob(final int position) {
        return mJobs.hasIncompleteUiJob(mStrategy, position, true);
    }

    boolean hasIncompleteUiJob(final int position, final boolean allowDisplayListWarmup) {
        return mJobs.hasIncompleteUiJob(mStrategy, position, allowDisplayListWarmup);
    }

    long estimateRemainingPrepNanos(final int position) {
        return mJobs.estimateRemainingPrepNanos(mStrategy, position);
    }

    long estimateUiPrepNanos(final int position) {
        return mJobs.estimateUiPrepNanos(mStrategy, position);
    }

    boolean prepareWorkerOnly(final int position, final int widthSpec, final int heightSpec) {
        return mPipeline.prepareWorkerOnly(mStrategy, position, widthSpec, heightSpec);
    }

    void cancelAllPreparedJobs() {
        mJobs.cancelPreparedContent(true);
    }

    void cancelPreparedContent() {
        mJobs.cancelPreparedContent(true);
    }

    void cancelPreparedJobsOutside(
            final int keepFirst,
            final int keepLast,
            final int landingFirst,
            final int landingLast) {
        mJobs.cancelPreparedJobsOutside(null, keepFirst, keepLast, landingFirst, landingLast);
    }

    void cancelPreparedJobsOutside(
            final WorkingRangeTracker tracker, final int landingFirst, final int landingLast) {
        mJobs.cancelPreparedJobsOutside(tracker, -1, -1, landingFirst, landingLast);
    }

    void recycleOutgoing(final View view) {
        mCache.recycleOutgoing(view);
    }

    boolean canKeepBinding(final View view) {
        final Entry entry = mCache.mAttached.get(view);
        return entry != null && BoundAndUpdateCache.canKeepBinding(entry);
    }

    boolean canReuseInPass(final View view) {
        final Entry entry = mCache.mAttached.get(view);
        return entry != null
                && BoundAndUpdateCache.canKeepBinding(entry)
                && entry.mSharedPool == null;
    }

    boolean canCacheDetached(final View view) {
        return mCache.capacity() > 0 && canKeepBinding(view);
    }

    boolean canCacheOutgoing(final View view) {
        return mCache.mPriorBindingBudget != BoundAndUpdateCache.NO_BOUND_JUMP
                && canKeepBinding(view);
    }

    int bindingGeneration() {
        return mBindingGeneration;
    }

    final BindingGeneration bindingToken() {
        return mBindings;
    }

    final BindingGeneration advanceBindingGeneration() {
        mBindings.invalidate();
        final BindingGeneration next = new BindingGeneration();
        mBindingGeneration++;
        mBindings = next;
        return next;
    }

    int configGeneration() {
        return mCache.configGeneration();
    }

    void onConfigurationChanged() {
        mObtain.onConfigurationChanged(mStrategy);
    }

    int updateBoundViews(final AdapterUpdate update) {
        return mObtain.updateBoundViews(mStrategy, update);
    }

    int reflowPosition(
            final ViewGroup parent,
            final View row,
            final AdapterUpdate update,
            final boolean refresh) {
        final Entry entry = mCache.mAttached.get(row);
        if (entry == null) return LayoutManager.INVALID_POSITION;
        final int fallback =
                update == null && refresh && entry.mHasId
                        ? findStableIdPrimitive(entry.mId, entry.mPosition)
                        : entry.mPosition;
        return mObtain.reflowPosition(mStrategy, parent, row, update, refresh, fallback);
    }

    void scrapForUpdate(final View view, final AdapterUpdate update) {
        final Entry entry = mCache.detachEntry(view);
        if (entry != null) mCache.keepForUpdate(entry, update, mBindings, mStrategy);
    }

    void finishUpdateLayout() {
        mCache.finishUpdateLayout(true);
    }

    void finishUpdateLayout(final boolean retainInBound) {
        mCache.finishUpdateLayout(retainInBound);
    }

    void recycleMeasured(final View view, final int generation) {
        if (!mCache.tryRecycleMeasuredToUpdateScrap(view, generation)) recycle(view);
    }

    void invalidateBoundViews() {
        mObtain.invalidateBoundViews();
    }

    void recyclePassiveOutgoing(
            final View view,
            final int incomingFirst,
            final int incomingLast,
            final boolean incomingWraps,
            final boolean protectVictim) {
        mObtain.recyclePassiveOutgoing(
                view, incomingFirst, incomingLast, incomingWraps, protectVictim);
    }

    void recycleDetached(final View view) {
        mCache.recycleDetached(view);
    }

    int getPrefetchEvictionPosition() {
        return mCache.getPrefetchEvictionPosition();
    }

    boolean wouldEvictNonPrefetchedOnPrefetch() {
        return mCache.wouldEvictNonPrefetchedOnPrefetch();
    }

    boolean prefetch(
            final ViewGroup parent,
            final int position,
            final int width,
            final int height,
            final long deadline) {
        return prefetchStep(parent, position, width, height, deadline, false);
    }

    boolean prefetchStep(
            final ViewGroup parent,
            final int position,
            final int widthSpec,
            final int heightSpec,
            final long deadlineNanos,
            final boolean allowDisplayListWarmup) {
        return mPipeline.prefetchStep(
                mStrategy,
                parent,
                position,
                widthSpec,
                heightSpec,
                deadlineNanos,
                allowDisplayListWarmup);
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
        final DeferredMeasurementHook hook = mCache.deferredMeasurementHook();
        if (hook != null && hook.handlesHost(viewGroup)) {
            return hook.obtainDeferred(position, widthMeasureSpec, heightMeasureSpec);
        }
        return getView(viewGroup, position, widthMeasureSpec, heightMeasureSpec, false);
    }

    View getView(
            final ViewGroup viewGroup,
            final int position,
            final int widthMeasureSpec,
            final int heightMeasureSpec,
            final boolean measureOnAttach) {
        for (int attempt = 0; attempt < 8; attempt++) {
            final BindingGeneration generation = mBindings;
            if (attempt > 0) {
                // A replacement can itself be replaced while reporting its size.
                final int count = getAdapterCount();
                if (!generation.isCurrent()) continue;
                if (position < 0 || position >= count) {
                    throw new IllegalStateException(
                            "Adapter removed position " + position + " during binding");
                }
            }
            final int swap = mCache.adapterSwapGeneration();
            final View view =
                    mObtain.obtainView(
                            mStrategy,
                            viewGroup,
                            position,
                            widthMeasureSpec,
                            heightMeasureSpec,
                            measureOnAttach,
                            generation,
                            mStrategy.itemViewType(position));
            if (view != null) {
                if (generation.isCurrent()) return view;
                // A swap retires the previous entries itself. A release callback can already
                // have rebound the same view in the new adapter.
                if (mCache.isAdapterSwapCurrent(swap)) discard(view);
            }
            if (mSceneBindingDepth != 0 && !generation.isCurrent()) throw new StaleSceneBinding();
        }
        throw new IllegalStateException("Adapter changed repeatedly during binding");
    }

    Entry beginRowMeasurement(final View row) {
        final Entry entry = mCache.mAttached.get(row);
        if (entry == null) throw new StaleSceneBinding();
        entry.beginMeasurement();
        return entry;
    }

    void endRowMeasurement(final Entry entry) {
        if (--entry.mMeasurementDepth == 0 && entry.mRetireAfterMeasurement) {
            entry.mRetireAfterMeasurement = false;
            mCache.retireBoundEntry(entry);
        }
    }

    void measureAfterAttachment(final View view, final int width, final int height) {
        mMeasure.measureAfterAttachment(view, width, height);
    }

    boolean measureEntry(
            final Entry entry, final int widthMeasureSpec, final int heightMeasureSpec) {
        return mMeasure.measureEntry(entry, widthMeasureSpec, heightMeasureSpec);
    }

    boolean isMeasuredFor(
            final View view, final int widthMeasureSpec, final int heightMeasureSpec) {
        return mMeasure.isMeasuredFor(view, widthMeasureSpec, heightMeasureSpec);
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
        return mMeasure.measureView(view, widthMeasureSpec, heightMeasureSpec);
    }

    /**
     * Returns the current item count reported by the installed adapter.
     *
     * @return adapter item count, or {@code 0} when no adapter is installed
     */
    public int getAdapterCount() {
        return mStrategy.count();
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
        return mObtain.swapAdapter(mStrategy, adapter, preserveRecycledViews);
    }

    /** Releases all cached, prefetched, and scrap views held by this manager. */
    public void clearRecycledViews() {
        mObtain.clearRecycledViews();
    }

    void detach() {
        mObtain.detach();
    }

    /**
     * Registers an observer to receive data-set notifications across adapter replacements.
     *
     * @param dataSetObserver observer to register
     */
    public void registerDataSetObserver(final DataSetObserver dataSetObserver) {
        observe(dataSetObserver, true);
    }

    /**
     * Unregisters a previously registered data-set observer.
     *
     * @param dataSetObserver observer to unregister
     */
    public void unregisterDataSetObserver(final DataSetObserver dataSetObserver) {
        observe(dataSetObserver, false);
    }

    void installSharedObserver(final DataSetObserver target, final SharedDataSetObserverHost host) {
        mDataSetObserverManager.unregisterDataSetObserver(target);
        mSharedObserverTarget = target;
        mSharedObserverHost = host;
        host.setSharedObserverListening(true);
    }

    private void observe(final DataSetObserver observer, final boolean listen) {
        if (observer == mSharedObserverTarget && mSharedObserverHost != null) {
            mSharedObserverHost.setSharedObserverListening(listen);
            return;
        }
        setRawDataSetObserverRegistered(observer, listen);
    }

    void setRawDataSetObserverRegistered(final DataSetObserver observer, final boolean listen) {
        if (listen) mDataSetObserverManager.registerDataSetObserver(observer);
        else mDataSetObserverManager.unregisterDataSetObserver(observer);
    }

    List<Entry> boundEntriesForTest() {
        return mCache.mBound;
    }

    BoundViewCache<Entry> boundCacheForTest() {
        return mCache.mBoundCache;
    }

    List<ScrapPoolRegistry.Pool> scrapPoolsForTest() {
        return mScrap.pools();
    }

    List<Entry> viewportEntriesForTest() {
        return mCache.mViewportEntries;
    }

    SparseArray<Entry> updateScrapSpareForTest() {
        return mCache.mUpdateScrapSpare;
    }

    int attachedCountForTest() {
        return mCache.mAttached.size();
    }

    boolean hasDeferredRowMeasurement() {
        final DeferredMeasurementHook hook = mCache.deferredMeasurementHook();
        return hook != null && hook.interceptsGetView();
    }

    boolean coalesceDeferredLayoutRequest() {
        final DeferredMeasurementHook hook = mCache.deferredMeasurementHook();
        return hook != null && hook.coalesceLayoutRequest();
    }
}
