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
import java.util.concurrent.Executor;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;

/** Coordinates adapter observation, child view binding, caching, prefetching, and recycling. */
public class AdapterViewManager {

    private static final int MAX_SCRAP_PER_TYPE = 5;
    private static final int NO_BOUND_JUMP = -1;
    private static final int DEFAULT_PREPARATION_CAPACITY = 2;
    private static final int MIN_PREPARATION_CAPACITY = 2;
    private static final int MAX_PREPARATION_CAPACITY = 16;
    private static final int DEFAULT_PREPARED_JOB_LIMIT = 4;
    private static final int MAX_PREPARED_JOBS = 16;
    private static final long COLD_PREPARE_NANOS = 1_000_000L;
    private static final long COLD_CREATE_NANOS = 1_500_000L;
    private static final long COLD_BIND_NANOS = 500_000L;
    private static final long COLD_MEASURE_NANOS = 400_000L;
    private static final long COLD_WARMUP_NANOS = 500_000L;
    private static final long COLD_CREATE_AND_BIND_NANOS = 2_000_000L;
    private static final long COLD_REUSE_BIND_NANOS = 500_000L;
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
    private int mPreJumpDetachedCount;
    private int mAdjacentCacheBudget;
    private int mFillBoundHeadroom;
    private int mJumpTargetPosition = LayoutManager.INVALID_POSITION;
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
    private RowMeasurement mRows;
    private PreparedRowJob[] mPreparedJobs;
    private int mPreparedJobLimit = DEFAULT_PREPARED_JOB_LIMIT;
    private int mPreparationCapacity = DEFAULT_PREPARATION_CAPACITY;
    private long mPreparedJobSeq;
    private Executor mStagedPrepareExecutor;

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

    static boolean usesExactItemDimensions(final AdapterViewManager manager) {
        return manager.mExactItemDimensions;
    }

    boolean tracksLayoutDirection() {
        return mExactItemDimensions || mRows != null;
    }

    static RowMeasurement rows(final AdapterViewManager manager) {
        return manager.mRows;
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
        if (mLayoutPassDepth == 0 && mRows != null) mRows.finishPass();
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
        private long mPrepareCostNanos = COLD_PREPARE_NANOS;
        private int mPrepareSamples;
        private long mCreateCostNanos = COLD_CREATE_NANOS;
        private int mCreateSamples;
        private long mBindCostNanos = COLD_BIND_NANOS;
        private int mBindSamples;
        private long mMeasureCostNanos = COLD_MEASURE_NANOS;
        private int mMeasureSamples;
        private long mWarmupCostNanos = COLD_WARMUP_NANOS;
        private int mWarmupSamples;
        private long mCreateAndBindCostNanos = COLD_CREATE_AND_BIND_NANOS;
        private int mCreateAndBindSamples;
        private long mReuseBindCostNanos = COLD_REUSE_BIND_NANOS;
        private int mReuseBindSamples;

        private boolean hasHealthyScrap() {
            if (mViews.isEmpty()) return false;
            if (!mViews.getFirst().mView.hasTransientState()) return true;
            for (final Entry donor : mViews) {
                if (!donor.mView.hasTransientState()) return true;
            }
            return false;
        }

        private long estimatePrepareCostNanos() {
            return mPrepareCostNanos;
        }

        private long estimateCreateCostNanos() {
            return mCreateCostNanos;
        }

        private long estimateBindCostNanos() {
            return mBindCostNanos;
        }

        private long estimateMeasureCostNanos(final boolean reused) {
            if (mMeasureSamples > 0) return mMeasureCostNanos;
            if (reused && mReuseBindSamples > 0) {
                return Math.min(COLD_MEASURE_NANOS, Math.max(1L, mReuseBindCostNanos / 4L));
            }
            if (!reused && mCreateAndBindSamples > 0) {
                return Math.min(COLD_MEASURE_NANOS, Math.max(1L, mCreateAndBindCostNanos / 4L));
            }
            return mMeasureCostNanos;
        }

        private long estimateWarmupCostNanos() {
            return mWarmupCostNanos;
        }

        private long estimateLegacyBindCostNanos(final boolean hasHealthyDonor) {
            if (hasHealthyDonor) {
                return mReuseBindSamples > 0 ? mReuseBindCostNanos : COLD_REUSE_BIND_NANOS;
            }
            return mCreateAndBindCostNanos;
        }

        private long estimateLegacyTotalCostNanos(final boolean hasHealthyDonor) {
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

        private void recordPrepare(final long cost) {
            mPrepareCostNanos = updateEwma(mPrepareCostNanos, mPrepareSamples, cost);
            if (mPrepareSamples < Integer.MAX_VALUE) mPrepareSamples++;
        }

        private void recordCreate(final long cost) {
            mCreateCostNanos = updateEwma(mCreateCostNanos, mCreateSamples, cost);
            if (mCreateSamples < Integer.MAX_VALUE) mCreateSamples++;
        }

        private void recordBind(final long cost) {
            mBindCostNanos = updateEwma(mBindCostNanos, mBindSamples, cost);
            if (mBindSamples < Integer.MAX_VALUE) mBindSamples++;
        }

        private void recordMeasure(final long cost) {
            mMeasureCostNanos = updateEwma(mMeasureCostNanos, mMeasureSamples, cost);
            if (mMeasureSamples < Integer.MAX_VALUE) mMeasureSamples++;
        }

        private void recordWarmup(final long cost) {
            mWarmupCostNanos = updateEwma(mWarmupCostNanos, mWarmupSamples, cost);
            if (mWarmupSamples < Integer.MAX_VALUE) mWarmupSamples++;
        }

        private void recordLegacy(final boolean reused, final long cost) {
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

    private Adapter mAdapter;
    private ItemPreparations<?, ?> mPreparations;
    private long mNextBindGeneration;
    private long mViewportBindGeneration;

    static final class Entry implements BoundViewCache.Slot {
        final View mView;
        private final int mType;
        private int mPosition;
        private long mBindGeneration;
        private long mId;
        private boolean mHasId;
        private boolean mMeasured;
        private boolean mMeasuredRtl;
        private boolean mMeasuringRow;
        private boolean mRetireAfterMeasurement;
        private long mDeferredLegacyNanos;
        private boolean mDeferredReuse;
        private boolean mPrefetchMeasured;
        private boolean mDisplayListWarmed;
        private int mWidthSpec;
        private int mHeightSpec;
        private int mMeasuredWidth;
        private int mMeasuredHeight;
        private boolean mFromUpdateScrap;
        private boolean mFromDataUpdate;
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

    long bindGenerationForView(final View view) {
        if (view == null) {
            return 0L;
        }
        Entry entry = mAttached.get(view);
        if (entry == null) {
            entry = findOrphanViewportEntry(view);
        }
        return entry != null ? entry.mBindGeneration : 0L;
    }

    long viewportBindGeneration() {
        return mViewportBindGeneration;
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

    int viewportViewTypeAt(final int index) {
        return mViewportEntries.get(index).mType;
    }

    boolean viewportHasStableIdAt(final int index) {
        return mViewportEntries.get(index).mHasId;
    }

    long viewportStableIdAt(final int index) {
        return mViewportEntries.get(index).mId;
    }

    int boundCount() {
        return mBound.size();
    }

    int boundCapacity() {
        return capacity();
    }

    int boundPositionAt(final int index) {
        return mBound.get(index).mPosition;
    }

    int boundViewTypeAt(final int index) {
        return mBound.get(index).mType;
    }

    boolean boundHasStableIdAt(final int index) {
        return mBound.get(index).mHasId;
    }

    long boundStableIdAt(final int index) {
        return mBound.get(index).mId;
    }

    boolean hasBoundCached(final int position) {
        final Adapter adapter = mAdapter;
        if (adapter == null || position < 0 || position >= getAdapterCount()) {
            return false;
        }
        final int type = adapter.getItemViewType(position);
        return type >= 0 && hasBoundEntry(position, type);
    }

    View peekBoundView(final int position) {
        final Adapter adapter = mAdapter;
        if (adapter == null || position < 0 || position >= getAdapterCount()) {
            return null;
        }
        final int type = adapter.getItemViewType(position);
        if (type < 0) {
            return null;
        }
        for (int index = mBound.size() - 1; index >= 0; index--) {
            final Entry entry = mBound.get(index);
            if (entry.mPosition == position
                    && entry.mType == type
                    && !entry.mView.hasTransientState()) {
                return entry.mView;
            }
        }
        return null;
    }

    void setFillBoundHeadroom(final int headroom) {
        mFillBoundHeadroom = Math.max(0, headroom);
    }

    void clearFillBoundHeadroom() {
        mFillBoundHeadroom = 0;
        if (mPriorBindingBudget == NO_BOUND_JUMP) {
            trimBoundViews(true, true);
        }
    }

    boolean canPreserveDrawnChildrenInParentCache() {
        final int viewportCount = mViewportEntries.size();
        for (int index = 0; index < viewportCount; index++) {
            final Entry entry = mViewportEntries.get(index);
            if (entry.mSharedPool != null
                    || entry.mView instanceof RowLifecycle
                    || entry.mView.hasTransientState()) {
                return false;
            }
        }
        final int boundCount = mBound.size();
        for (int index = 0; index < boundCount; index++) {
            final Entry entry = mBound.get(index);
            if (entry.mSharedPool != null
                    || entry.mView instanceof RowLifecycle
                    || entry.mView.hasTransientState()) {
                return false;
            }
        }
        final int poolCount = mScrap.size();
        for (int poolIndex = 0; poolIndex < poolCount; poolIndex++) {
            final ArrayDeque<Entry> views = mScrap.get(poolIndex).mViews;
            for (final Entry entry : views) {
                if (entry.mSharedPool != null
                        || entry.mView instanceof RowLifecycle
                        || entry.mView.hasTransientState()) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void enterParentBoundCache(final View view) {
        AbstractAdapterView.enterParentBoundCache(view);
    }

    private static void clearRetainedInParentBoundCache(final View view) {
        AbstractAdapterView.clearRetainedInParentBoundCache(view);
    }

    private static void teardownParentBoundCache(final View view) {
        AbstractAdapterView.teardownParentBoundCache(view);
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
        teardownParentBoundCache(row);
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
        final LayoutManager<?> layout = detachedHost.sceneLayout();
        mRows =
                getClass() == AdapterViewManager.class
                                && (layout.getClass() == ListLayoutManager.class
                                        || layout.getClass() == GridLayoutManager.class)
                                && layout.getAdapterViewManager() == this
                        ? new RowMeasurement(detachedHost)
                        : null;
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
            teardownParentBoundCache(row);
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
        teardownParentBoundCache(row);
        finalizeDetached(row);
        unbind(row);
        release(row);
    }

    private boolean offerToSharedPool(final Entry entry) {
        final SharedRowPool sharedPool = entry.mSharedPool;
        if (sharedPool == null
                || entry.mView.getParent() != null
                || entry.mView.isAttachedToWindow()
                || entry.mView.hasTransientState()) {
            return false;
        }
        final View row = takePoolContent(entry.mView);
        sharedPool.offer(entry.mHostContext, row);
        return true;
    }

    View takePoolContent(final View row) {
        return row;
    }

    private void retireBoundEntry(final Entry entry) {
        if (entry.mMeasuringRow) {
            entry.mRetireAfterMeasurement = true;
            return;
        }
        final View view = entry.mView;
        if (mRows != null && view.getParent() == mDetachedHost && !isAttached(view)) {
            mDetachedHost.removeViewInAdapterView(view);
        }
        teardownParentBoundCache(view);
        finalizeDetached(view);
        unbind(view);
        if (!offerToSharedPool(entry)) {
            release(view);
        }
    }

    private void retireUnboundEntry(final Entry entry) {
        final View view = entry.mView;
        finalizeDetached(view);
        if (!offerToSharedPool(entry)) {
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
        entry.mFromDataUpdate = false;
        teardownParentBoundCache(entry.mView);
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
        entry.mPrefetchMeasured = false;
        entry.mDisplayListWarmed = false;
        if (!generation.mCurrent) {
            retireUnboundEntry(entry);
            return;
        }
        if (mPriorBindingBudget == NO_BOUND_JUMP && offerToSharedPool(entry)) {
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

    private void addUnboundToScrap(final Entry entry) {
        final BindingGeneration generation = mBindings;
        entry.mFromDataUpdate = false;
        finalizeDetached(entry.mView);
        entry.mPrefetchMeasured = false;
        entry.mDisplayListWarmed = false;
        if (entry.mType < 0
                || entry.mType >= mScrap.size()
                || entry.mView.hasTransientState()
                || !generation.mCurrent) {
            retireUnboundEntry(entry);
            return;
        }
        if (mPriorBindingBudget == NO_BOUND_JUMP && offerToSharedPool(entry)) {
            return;
        }
        final ArrayDeque<Entry> scrap = mScrap.get(entry.mType).mViews;
        if (scrap.size() < mScrapLimit) {
            scrap.addLast(entry);
            return;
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
        final int swap = adapterSwapGeneration();
        return hasStableIds()
                && position >= 0
                && position < getAdapterCount()
                && isAdapterSwapCurrent(swap);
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

    boolean hasRecordedId(final View view) {
        final Entry entry = mAttached.get(view);
        return entry != null && entry.mHasId;
    }

    long recordedIdValue(final View view) {
        final Entry entry = mAttached.get(view);
        return entry == null ? 0L : entry.mId;
    }

    int findStableId(final Long id, final int previous) {
        if (id == null) {
            return LayoutManager.INVALID_POSITION;
        }
        return findStableIdPrimitive(id.longValue(), previous);
    }

    int findStableIdPrimitive(final long id, final int previous) {
        final BindingGeneration generation = mBindings;
        if (!hasStableIds() || !generation.mCurrent) return LayoutManager.INVALID_POSITION;
        final int count = getAdapterCount();
        if (!generation.mCurrent) return LayoutManager.INVALID_POSITION;
        if (previous >= 0 && previous < count) {
            final long current = mAdapter.getItemId(previous);
            if (!generation.mCurrent) return LayoutManager.INVALID_POSITION;
            if (current == id) return previous;
        }
        return findStableId(mAdapter, id, count, generation);
    }

    static int findStableId(final Adapter adapter, final long id, final int count) {
        return findStableId(adapter, id, count, null);
    }

    private static int findStableId(
            final Adapter adapter,
            final long id,
            final int count,
            final BindingGeneration generation) {
        if (adapter instanceof StableIdLookup) {
            final int indexed = ((StableIdLookup) adapter).positionForStableId(id);
            if (generation != null && !generation.mCurrent) return LayoutManager.INVALID_POSITION;
            if (indexed == LayoutManager.INVALID_POSITION) return indexed;
            if (indexed >= 0 && indexed < count) {
                final long current = adapter.getItemId(indexed);
                if (generation != null && !generation.mCurrent)
                    return LayoutManager.INVALID_POSITION;
                if (current == id) return indexed;
            }
        }
        for (int position = 0; position < count; position++) {
            final long current = adapter.getItemId(position);
            if (generation != null && !generation.mCurrent) return LayoutManager.INVALID_POSITION;
            if (current == id) return position;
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
            if (mAdapter instanceof StagedAdapter) {
                ((StagedAdapter) mAdapter).bindView(position, content, parent);
                bound = content;
            } else if (mAdapter instanceof SectionAdapter
                    && ((SectionAdapter) mAdapter).supportsStagedBind(position)) {
                bound =
                        ((SectionAdapter) mAdapter)
                                .bindSectionView(position, content, parent, false, null);
            } else {
                bound = mAdapter.getView(position, content, parent);
            }
        } else {
            bound = ((IncrementalAdapter) mAdapter).getView(position, content, parent, payload);
        }
        if (bound == content) {
            final Entry entry = mAttached.get(view);
            if (entry != null) {
                entry.mBindGeneration = ++mNextBindGeneration;
                if (entry.mViewportSlot >= 0) {
                    mViewportBindGeneration++;
                }
                entry.mPrefetchMeasured = false;
                entry.mDisplayListWarmed = false;
            }
            return true;
        }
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
        beginJump(outgoingViewCount, bindingsAreCurrent, LayoutManager.INVALID_POSITION);
    }

    void beginJump(
            final int outgoingViewCount,
            final boolean bindingsAreCurrent,
            final int jumpTargetPosition) {
        finishJump();
        mPreJumpDetachedCount = mBound.size() + totalScrapCount();
        mJumpTargetPosition = jumpTargetPosition;
        final int limit = capacity();
        mAdjacentCacheBudget =
                jumpTargetPosition != LayoutManager.INVALID_POSITION
                        ? Math.max(0, limit - mPreJumpDetachedCount)
                        : 0;
        if (bindingsAreCurrent && outgoingViewCount > 0 && limit > 0) {
            mPriorBindingBudget = Math.max(0, limit - outgoingViewCount);
            if (outgoingViewCount > limit) reserveJumpDonors(limit);
            mPriorBindings = mBound.size();
        }
        mScrapLimit = Math.max(MAX_SCRAP_PER_TYPE, outgoingViewCount);
    }

    private int totalScrapCount() {
        int total = 0;
        for (int index = 0; index < mScrap.size(); index++) {
            total += mScrap.get(index).mViews.size();
        }
        return total;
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
        } else if (mScrapLimit > MAX_SCRAP_PER_TYPE) {
            trimScrap(Integer.MAX_VALUE);
        }
        mScrapLimit = MAX_SCRAP_PER_TYPE;
        mPartialJumpRemaining = NO_BOUND_JUMP;
        mRetainedPartialRow = false;
        mPreJumpDetachedCount = 0;
        mAdjacentCacheBudget = 0;
        mJumpTargetPosition = LayoutManager.INVALID_POSITION;
    }

    int adapterSwapGeneration() {
        return mAdapterSwapGeneration;
    }

    boolean isAdapterSwapCurrent(final int swapGeneration) {
        return mAdapterSwapGeneration == swapGeneration;
    }

    int remainingScrapCapacity(final int viewType) {
        if (mAdapter == null || viewType < 0 || viewType >= mScrap.size()) {
            return 0;
        }
        return Math.max(0, mScrapLimit - mScrap.get(viewType).mViews.size());
    }

    boolean offerWarmedView(final int viewType, final View view, final int swapGeneration) {
        if (view == null) return false;
        if (!isAdapterSwapCurrent(swapGeneration)
                || mAdapter == null
                || viewType < 0
                || viewType >= mScrap.size()
                || view.getParent() != null
                || view.isAttachedToWindow()
                || view.hasTransientState()) {
            release(view);
            return false;
        }
        final Pool pool = mScrap.get(viewType);
        if (pool.mViews.size() >= mScrapLimit) {
            release(view);
            return false;
        }
        pool.mViews.addLast(new Entry(view, viewType));
        if (mAdapter instanceof SectionAdapter) {
            ((SectionAdapter) mAdapter).registerWarmedDonor(view, viewType);
        }
        return true;
    }

    void setStagedPrepareExecutorForTest(final Executor executor) {
        mStagedPrepareExecutor = executor;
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
            final int swapGeneration = adapterSwapGeneration();
            final BindingGeneration generation = mBindings;
            PreparedJobCleanup cleanup = null;
            for (int index = mPreparedJobLimit; index < mPreparedJobs.length; index++) {
                final PreparedRowJob job = mPreparedJobs[index];
                if (job == null || job.isIdle()) continue;
                cleanup = collectForCleanup(cleanup, job);
                job.reset();
            }
            if (cleanup != null) {
                cleanup.retire(this, true, swapGeneration, generation);
            }
        }
    }

    boolean hasPendingPreparedJob() {
        return hasPendingPreparedJob(true);
    }

    boolean hasPendingPreparedJob(final boolean allowDisplayListWarmup) {
        if (mPreparedJobs == null || mAdapter == null) return false;
        final BindingGeneration generation = mBindings;
        final int swapGeneration = adapterSwapGeneration();
        for (int index = 0; index < mPreparedJobs.length; index++) {
            final PreparedRowJob job = mPreparedJobs[index];
            if (job == null || job.isIdle() || !job.matches(generation, swapGeneration)) {
                continue;
            }
            final int stage = job.mStage;
            if (stage == PreparedRowJob.STAGE_S0_DONE
                    || stage == PreparedRowJob.STAGE_S1_DONE
                    || stage == PreparedRowJob.STAGE_S2_DONE) {
                return true;
            }
            if (allowDisplayListWarmup
                    && stage == PreparedRowJob.STAGE_S3_DONE
                    && PreparedRowJob.supportsDisplayListWarmup()
                    && hasUnwarmedBoundEntry(job.mPosition, job.mViewType)) {
                return true;
            }
        }
        return false;
    }

    int nextPendingPreparedPosition(final boolean allowDisplayListWarmup) {
        final PreparedRowJob[] jobs = mPreparedJobs;
        if (jobs == null || mAdapter == null) return LayoutManager.INVALID_POSITION;
        final BindingGeneration generation = mBindings;
        final int swapGeneration = adapterSwapGeneration();
        int fallbackS1 = LayoutManager.INVALID_POSITION;
        int fallbackS0 = LayoutManager.INVALID_POSITION;
        int fallbackS3 = LayoutManager.INVALID_POSITION;
        for (int index = 0; index < jobs.length; index++) {
            final PreparedRowJob job = jobs[index];
            if (job == null || job.isIdle() || !job.matches(generation, swapGeneration)) {
                continue;
            }
            final int stage = job.mStage;
            if (stage == PreparedRowJob.STAGE_S2_DONE) {
                return job.mPosition;
            }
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
                    && hasUnwarmedBoundEntry(job.mPosition, job.mViewType)) {
                fallbackS3 = job.mPosition;
            }
        }
        if (fallbackS1 != LayoutManager.INVALID_POSITION) return fallbackS1;
        if (fallbackS0 != LayoutManager.INVALID_POSITION) return fallbackS0;
        return fallbackS3;
    }

    int nextPendingMeasurePosition() {
        final PreparedRowJob[] jobs = mPreparedJobs;
        if (jobs == null || mAdapter == null) return LayoutManager.INVALID_POSITION;
        final BindingGeneration generation = mBindings;
        final int swapGeneration = adapterSwapGeneration();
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

    boolean hasIncompleteUiJob(final int position) {
        return hasIncompleteUiJob(position, true);
    }

    boolean hasIncompleteUiJob(final int position, final boolean allowDisplayListWarmup) {
        if (mPreparedJobs == null || mAdapter == null || position < 0) return false;
        final PreparedRowJob job = findPreparedJob(position);
        if (job == null
                || job.mGeneration != mBindings
                || !isAdapterSwapCurrent(job.mSwapGeneration)) {
            return false;
        }
        final int stage = job.mStage;
        if (stage == PreparedRowJob.STAGE_S1_DONE || stage == PreparedRowJob.STAGE_S2_DONE) {
            return true;
        }
        return allowDisplayListWarmup
                && stage == PreparedRowJob.STAGE_S3_DONE
                && PreparedRowJob.supportsDisplayListWarmup()
                && hasUnwarmedBoundEntry(job.mPosition, job.mViewType);
    }

    private boolean hasUnwarmedBoundEntry(final int position, final int type) {
        for (int index = mBound.size() - 1; index >= 0; index--) {
            final Entry entry = mBound.get(index);
            if (entry.mPosition == position && entry.mType == type) {
                return !entry.mDisplayListWarmed
                        && entry.mMeasured
                        && !entry.mView.hasTransientState();
            }
        }
        return false;
    }

    private boolean hasBoundEntry(final int position, final int type) {
        for (int index = mBound.size() - 1; index >= 0; index--) {
            final Entry entry = mBound.get(index);
            if (entry.mPosition == position
                    && entry.mType == type
                    && !entry.mView.hasTransientState()) {
                return true;
            }
        }
        return false;
    }

    long estimateRemainingPrepNanos(final int position) {
        if (mAdapter == null || position < 0 || position >= getAdapterCount()) return 0L;
        final int type = mAdapter.getItemViewType(position);
        if (type == Adapter.IGNORE_ITEM_VIEW_TYPE || type < 0 || type >= mScrap.size()) return 0L;
        if (hasBoundEntry(position, type)) return 0L;
        final Pool pool = mScrap.get(type);
        final PreparedRowJob job = findCurrentJob(position, type);
        if (job != null) {
            switch (job.mStage) {
                case PreparedRowJob.STAGE_S2_DONE:
                    return pool.estimateMeasureCostNanos(job.mReusedDonor);
                case PreparedRowJob.STAGE_S1_DONE:
                    return pool.estimateBindCostNanos()
                            + pool.estimateMeasureCostNanos(job.mReusedDonor);
                case PreparedRowJob.STAGE_S0_DONE:
                    return estimateUiPrepNanosFor(position, type, pool);
                case PreparedRowJob.STAGE_S0_PENDING:
                    final boolean done =
                            job.mUsesItemPreparations
                                    ? (mPreparations != null && mPreparations.isReady(position))
                                    : (job.mAsyncTask != null && job.mAsyncTask.isDone());
                    final long uiCost = estimateUiPrepNanosFor(position, type, pool);
                    return done ? uiCost : pool.estimatePrepareCostNanos() + uiCost;
                default:
                    break;
            }
        }
        final long uiCost = estimateUiPrepNanosFor(position, type, pool);
        final boolean needsS0 =
                (mPreparations != null
                                && mPreparations.supportsPosition(position)
                                && !mPreparations.isReady(position))
                        || supportsStagedAsyncPreparation(position);
        return needsS0 ? pool.estimatePrepareCostNanos() + uiCost : uiCost;
    }

    long estimateUiPrepNanos(final int position) {
        if (mAdapter == null || position < 0 || position >= getAdapterCount()) return 0L;
        final int type = mAdapter.getItemViewType(position);
        if (type == Adapter.IGNORE_ITEM_VIEW_TYPE || type < 0 || type >= mScrap.size()) return 0L;
        if (hasBoundEntry(position, type)) return 0L;
        final Pool pool = mScrap.get(type);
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
        return estimateUiPrepNanosFor(position, type, pool);
    }

    private long estimateUiPrepNanosFor(final int position, final int type, final Pool pool) {
        final SharedRowPool shared =
                mAdapter instanceof SharedRowPoolProvider
                        ? ((SharedRowPoolProvider) mAdapter).getSharedRowPool(type)
                        : null;
        final Context context = mDetachedHost == null ? null : mDetachedHost.getContext();
        final boolean hasDonor = hasHealthyDonorForPrefetch(pool, shared, type, context);
        if (supportsStagedViewCreation(position)) {
            final long createCost = hasDonor ? 0L : pool.estimateCreateCostNanos();
            return createCost
                    + pool.estimateBindCostNanos()
                    + pool.estimateMeasureCostNanos(hasDonor);
        }
        return pool.estimateLegacyTotalCostNanos(hasDonor);
    }

    boolean prepareWorkerOnly(final int position, final int widthSpec, final int heightSpec) {
        if (mPrefetchCount == 0 || mAdapter == null || position < 0) return false;
        final BindingGeneration generation = mBindings;
        final int swapGeneration = adapterSwapGeneration();
        if (position >= getAdapterCount() || !canPrefetch(generation)) return false;
        final int type = mAdapter.getItemViewType(position);
        if (type < 0
                || type >= mScrap.size()
                || !canPrefetch(generation)
                || !isAdapterSwapCurrent(swapGeneration)) {
            return false;
        }
        if (hasBoundEntry(position, type)) return false;
        if (mPreparations != null) {
            final boolean ready = mPreparations.readyForView(position, widthSpec, heightSpec);
            if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) return false;
            if (!ready) {
                PreparedRowJob job = findPreparedJob(position);
                if (job != null
                        && (!job.matches(generation, swapGeneration) || job.mViewType != type)) {
                    cancelSingleJob(job, true);
                    if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
                        return false;
                    }
                    job = null;
                }
                if (job == null) {
                    job =
                            acquirePreparedJobSlot(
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
            if (mPreparations.hasPendingOrReady(position)) {
                return true;
            }
        }
        if (!supportsStagedAsyncPreparation(position)
                || !canPrefetch(generation)
                || !isAdapterSwapCurrent(swapGeneration)) {
            return false;
        }
        PreparedRowJob job = findPreparedJob(position);
        if (job != null) {
            if (!job.matches(generation, swapGeneration)
                    || job.mViewType != type
                    || job.mStage == PreparedRowJob.STAGE_S3_DONE) {
                cancelSingleJob(job, true);
                if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
                    return false;
                }
                job = null;
            } else {
                return true;
            }
        }
        job =
                acquirePreparedJobSlot(
                        position, type, widthSpec, heightSpec, generation, swapGeneration, true);
        if (job == null) return false;
        final long jobSeq = job.mSeq;
        if (!dispatchStagedAsyncPrepare(job, position)) {
            if (isJobSlotMatching(job, jobSeq, generation, swapGeneration)) {
                job.reset();
            }
            return false;
        }
        return true;
    }

    void cancelAllPreparedJobs() {
        cancelPreparedContent(true);
    }

    void cancelPreparedJobsOutside(
            final int keepFirst,
            final int keepLast,
            final int landingFirst,
            final int landingLast) {
        if (mPreparations != null) {
            mPreparations.cancelOutside(null, keepFirst, keepLast, landingFirst, landingLast);
        }
        if (mPreparedJobs == null) return;
        final int swapGeneration = adapterSwapGeneration();
        final BindingGeneration generation = mBindings;
        final PreparedJobCleanup cleanup =
                extractPreparedJobsOutside(null, keepFirst, keepLast, landingFirst, landingLast);
        if (cleanup != null) {
            cleanup.retire(this, true, swapGeneration, generation);
        }
    }

    void cancelPreparedJobsOutside(
            final WorkingRangeTracker tracker, final int landingFirst, final int landingLast) {
        if (mPreparations != null) {
            mPreparations.cancelOutside(tracker, -1, -1, landingFirst, landingLast);
        }
        if (mPreparedJobs == null) return;
        final int swapGeneration = adapterSwapGeneration();
        final BindingGeneration generation = mBindings;
        final PreparedJobCleanup cleanup =
                extractPreparedJobsOutside(tracker, -1, -1, landingFirst, landingLast);
        if (cleanup != null) {
            cleanup.retire(this, true, swapGeneration, generation);
        }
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
        entry.mFromDataUpdate = false;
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
        enterParentBoundCache(entry.mView);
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
        entry.mFromDataUpdate = update != null;
        if (mUpdateScrap == null) mUpdateScrap = obtainUpdateScrap();
        mUpdateScrap.put(entry.mPosition, entry);
    }

    void finishUpdateLayout() {
        finishUpdateLayout(true);
    }

    void finishUpdateLayout(final boolean retainInBound) {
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
                } else if (retainInBound && tryAdmitUpdateScrapToBound(entry, generation)) {
                    // Entry admitted to mBound.
                } else if (!generation.mCurrent) {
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
            final Entry entry, final BindingGeneration generation) {
        final int limit = capacity();
        if (entry.mFromDataUpdate
                || limit <= 0
                || mBound.size() >= limit
                || !canKeepBinding(entry)) {
            return false;
        }
        enterParentBoundCache(entry.mView);
        finalizeDetached(entry.mView);
        if (!generation.mCurrent || !canKeepBinding(entry) || mBound.size() >= capacity()) {
            teardownParentBoundCache(entry.mView);
            return false;
        }
        entry.mFromDataUpdate = false;
        mBoundCache.onAdmit(mBound, entry, false);
        return true;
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
        finishUpdateLayout(false);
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

    void recyclePassiveOutgoing(
            final View view,
            final int incomingFirst,
            final int incomingLast,
            final boolean incomingWraps,
            final boolean protectVictim) {
        final int limit = capacity();
        if (limit > 0 && mBound.size() >= limit) {
            if (protectVictim) {
                recycle(view);
                return;
            }
            if (incomingFirst >= 0 && incomingLast >= 0) {
                final int victim = mBoundCache.selectEvictionIndex(mBound, 0, limit, false);
                if (victim >= 0 && victim < mBound.size()) {
                    final int victimPos = mBound.get(victim).mPosition;
                    final boolean protectsIncoming =
                            incomingWraps
                                    ? (victimPos >= incomingFirst || victimPos <= incomingLast)
                                    : (victimPos >= incomingFirst && victimPos <= incomingLast);
                    if (protectsIncoming) {
                        recycle(view);
                        return;
                    }
                }
            }
        }
        recycleDetached(view);
    }

    void recycleDetached(final View view) {
        final Entry entry = detachEntry(view);
        if (entry == null) return;
        entry.mFromDataUpdate = false;
        if (entry.mType == Adapter.IGNORE_ITEM_VIEW_TYPE || view.hasTransientState()) {
            addToScrap(entry);
            return;
        }
        final BindingGeneration generation = mBindings;
        while (isCurrent(generation) && !view.hasTransientState()) {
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
                enterParentBoundCache(entry.mView);
                mBoundCache.onAdmit(mBound, entry, false);
                return;
            }
            if (!mBoundCache.shouldAdmitDetached(mBound, 0, currentLimit, entry.mPosition)) {
                addToScrap(entry);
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
            teardownParentBoundCache(prior.mView);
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

    boolean wouldEvictNonPrefetchedOnPrefetch() {
        final int limit = capacity();
        if (mBound.isEmpty() || mBound.size() < limit) return false;
        final int victim = mBoundCache.selectEvictionIndex(mBound, 0, limit, false);
        return victim >= 0 && !mBound.get(victim).mPrefetched;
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
        if (mPrefetchCount == 0 || mAdapter == null) return false;
        final BindingGeneration generation = mBindings;
        final int swapGeneration = adapterSwapGeneration();
        boolean didWork = false;

        final PreparedRowJob pendingMeasure = findJobByStage(PreparedRowJob.STAGE_S2_DONE);
        if (pendingMeasure != null) {
            if (!pendingMeasure.matches(generation, swapGeneration)
                    || pendingMeasure.mEntry == null
                    || pendingMeasure.mEntry.mView.hasTransientState()) {
                cancelSingleJob(pendingMeasure, true);
                if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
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
                if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
                    return false;
                }
            }
        }

        if (position < 0) {
            if (allowDisplayListWarmup
                    && PreparedRowJob.supportsDisplayListWarmup()
                    && canPrefetch(generation)
                    && isAdapterSwapCurrent(swapGeneration)
                    && tryFinishPendingWarmup(generation, swapGeneration, deadlineNanos)) {
                didWork = true;
            }
            return didWork;
        }
        if (position >= getAdapterCount()
                || !canPrefetch(generation)
                || !isAdapterSwapCurrent(swapGeneration)) {
            return didWork;
        }
        final int type = mAdapter.getItemViewType(position);
        if (type < 0
                || type >= mScrap.size()
                || !canPrefetch(generation)
                || !isAdapterSwapCurrent(swapGeneration)) {
            return didWork;
        }

        final int cached = cachedIndex(position, type, generation);
        if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) return false;
        if (cached >= 0) {
            final PreparedRowJob existing = findPreparedJob(position);
            if (existing != null && existing.mStage != PreparedRowJob.STAGE_S3_DONE) {
                cancelSingleJob(existing, true);
                if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
                    return false;
                }
            }
            if (allowDisplayListWarmup && PreparedRowJob.supportsDisplayListWarmup()) {
                final int liveIdx = cachedIndex(position, type, generation);
                if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
                    return false;
                }
                if (liveIdx >= 0) {
                    final Entry bound = mBound.get(liveIdx);
                    if (!bound.mDisplayListWarmed
                            && bound.mMeasured
                            && !bound.mView.hasTransientState()) {
                        final Pool pool = mScrap.get(type);
                        final long now = nanoTime();
                        if (deadlineNanos - now > pool.estimateWarmupCostNanos()) {
                            clearS3DoneJob(position);
                            runWarmupStage(bound, pool, now, generation, swapGeneration);
                        }
                    } else {
                        clearS3DoneJob(position);
                    }
                }
                if (canPrefetch(generation) && isAdapterSwapCurrent(swapGeneration)) {
                    tryFinishPendingWarmup(generation, swapGeneration, deadlineNanos);
                }
            } else {
                clearS3DoneJob(position);
            }
            return true;
        }

        PreparedRowJob job = findPreparedJob(position);
        long jobSeq = 0L;
        if (job != null) {
            if (!job.matches(generation, swapGeneration)
                    || job.mViewType != type
                    || job.mStage == PreparedRowJob.STAGE_S3_DONE) {
                cancelSingleJob(job, true);
                if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
                    return false;
                }
                job = null;
            } else {
                job.mWidthSpec = widthSpec;
                job.mHeightSpec = heightSpec;
                jobSeq = job.mSeq;
            }
        }

        final Pool pool = mScrap.get(type);

        // S0 (PREPARE_DATA)
        if (job == null || job.mStage == PreparedRowJob.STAGE_S0_PENDING) {
            if (mPreparations != null && (job == null || job.mUsesItemPreparations)) {
                if (nanoTime() >= deadlineNanos) return didWork;
                final boolean ready = mPreparations.readyForView(position, widthSpec, heightSpec);
                if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
                    return false;
                }
                if (job != null && !isJobStillOwned(job, jobSeq, generation, swapGeneration)) {
                    job = null;
                    jobSeq = 0L;
                }
                if (!ready) {
                    if (job == null) {
                        job =
                                acquirePreparedJobSlot(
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
                final boolean supportsAsync = supportsStagedAsyncPreparation(position);
                if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
                    return false;
                }
                if (job != null && !isJobStillOwned(job, jobSeq, generation, swapGeneration)) {
                    job = null;
                    jobSeq = 0L;
                }
                if (supportsAsync) {
                    if (job != null && job.mAsyncTask != null) {
                        if (!job.mAsyncTask.isDone()) {
                            return true;
                        }
                        harvestStagedAsyncTask(job, pool);
                    } else {
                        if (nanoTime() >= deadlineNanos) return didWork;
                        if (job == null) {
                            job =
                                    acquirePreparedJobSlot(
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
                        if (dispatchStagedAsyncPrepare(job, position)) {
                            return true;
                        }
                        if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
                            return false;
                        }
                        if (!isJobStillOwned(job, jobSeq, generation, swapGeneration)) {
                            job = null;
                            jobSeq = 0L;
                        }
                    }
                }
            }
        }

        final SharedRowPool shared =
                mAdapter instanceof SharedRowPoolProvider
                        ? ((SharedRowPoolProvider) mAdapter).getSharedRowPool(type)
                        : null;
        if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) return false;

        final boolean stagedCreate = supportsStagedViewCreation(position);
        if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) return false;
        if (job != null && !isJobStillOwned(job, jobSeq, generation, swapGeneration)) {
            job = null;
            jobSeq = 0L;
        }

        if (job != null && job.mStage == PreparedRowJob.STAGE_S1_DONE) {
            if (job.mEntry == null || job.mEntry.mView.hasTransientState()) {
                cancelSingleJob(job, true);
                if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
                    return false;
                }
                job = null;
                jobSeq = 0L;
            }
        }

        // S1 (CREATE_VIEW)
        final boolean hasS1Entry = job != null && job.mStage == PreparedRowJob.STAGE_S1_DONE;
        long cachedNow = 0L;
        boolean hasCachedNow = false;
        if (!hasS1Entry && stagedCreate) {
            final boolean donorAvailable =
                    hasHealthyDonorForPrefetch(pool, shared, type, parent.getContext());
            if (!donorAvailable) {
                final long beforeCreate = nanoTime();
                if (deadlineNanos - beforeCreate <= pool.estimateCreateCostNanos()) {
                    return didWork;
                }
                final View created = createStagedView(parent, position, type);
                final long afterCreate = nanoTime();
                if (created == null) return false;
                if (!canPrefetch(generation)
                        || !isAdapterSwapCurrent(swapGeneration)
                        || created.hasTransientState()) {
                    finalizeDetached(created);
                    release(created);
                    return false;
                }
                pool.recordCreate(afterCreate - beforeCreate);
                if (job != null && !isJobStillOwned(job, jobSeq, generation, swapGeneration)) {
                    job = null;
                    jobSeq = 0L;
                }
                final Entry s1Entry = new Entry(created, type);
                s1Entry.mSharedPool = shared;
                s1Entry.mHostContext = shared == null ? null : parent.getContext();
                if (job == null) {
                    if (findPreparedJob(position) != null) {
                        addUnboundToScrap(s1Entry);
                        return true;
                    }
                    job =
                            acquirePreparedJobSlot(
                                    position,
                                    type,
                                    widthSpec,
                                    heightSpec,
                                    generation,
                                    swapGeneration,
                                    true);
                    if (job == null) {
                        addUnboundToScrap(s1Entry);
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

        // S2 (BIND_VIEW)
        final boolean usingS1Entry = job != null && job.mStage == PreparedRowJob.STAGE_S1_DONE;
        final Entry evictionDonor;
        final boolean hasDonorForCost;
        if (usingS1Entry) {
            evictionDonor = null;
            hasDonorForCost = true;
        } else if (pool.hasHealthyScrap()
                || (shared != null && shared.hasDonorFor(parent.getContext()))) {
            evictionDonor = null;
            hasDonorForCost = true;
        } else {
            evictionDonor = prefetchEviction(pool, type);
            hasDonorForCost = evictionDonor != null;
        }

        final long s2Estimate =
                usingS1Entry || (stagedCreate && hasDonorForCost)
                        ? pool.estimateBindCostNanos()
                        : pool.estimateLegacyBindCostNanos(hasDonorForCost);
        final long beforeBind = hasCachedNow ? cachedNow : nanoTime();
        if (deadlineNanos - beforeBind <= s2Estimate) {
            return didWork;
        }

        Entry donorEntry = null;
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
            if (evictionDonor != null && !offerPrefetchEviction(evictionDonor, pool, generation)) {
                resetJobIfMatching(job, jobSeq, generation, swapGeneration);
                return false;
            }
            final Entry scrap = takeScrap(pool, type, generation);
            if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
                if (scrap != null) retireUnboundEntry(scrap);
                resetJobIfMatching(job, jobSeq, generation, swapGeneration);
                return false;
            }
            if (scrap != null) {
                donorEntry = scrap;
                convert = scrap.mView;
                donorFromLocalScrap = true;
            } else if (shared != null) {
                convert = shared.take(parent.getContext());
            }
            if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
                finalizeDetached(convert);
                release(convert);
                resetJobIfMatching(job, jobSeq, generation, swapGeneration);
                return false;
            }
        }

        if (sectionPrep != null && !sectionPrep.isCurrent()) {
            hasStagedPrepared = false;
            stagedPrepared = null;
        }

        if (convert == null && stagedCreate) {
            convert = createStagedView(parent, position, type);
            if (convert == null
                    || !canPrefetch(generation)
                    || !isAdapterSwapCurrent(swapGeneration)) {
                finalizeDetached(convert);
                release(convert);
                resetJobIfMatching(job, jobSeq, generation, swapGeneration);
                return false;
            }
        }

        final boolean isLegacySinglePath = !stagedCreate;
        final View boundView;
        try {
            boundView =
                    bindView(
                            position,
                            convert,
                            parent,
                            widthSpec,
                            heightSpec,
                            generation,
                            BindingMode.staged(hasStagedPrepared),
                            stagedPrepared);
        } catch (final RuntimeException | Error failure) {
            finalizeDetached(convert);
            release(convert);
            resetJobIfMatching(job, jobSeq, generation, swapGeneration);
            throw failure;
        }
        final long afterBind = nanoTime();

        final boolean reusedDonor = finishBinding(boundView, convert);
        if (boundView == null
                || !canPrefetch(generation)
                || !isAdapterSwapCurrent(swapGeneration)) {
            if (boundView != null) releaseBound(boundView);
            resetJobIfMatching(job, jobSeq, generation, swapGeneration);
            return false;
        }

        final boolean reused = reusedDonor && !usingS1Entry;
        final boolean reuseEntryObj = boundView == convert && donorEntry != null;
        final Entry boundEntry = reuseEntryObj ? donorEntry : new Entry(boundView, type);
        boundEntry.mSharedPool = shared;
        boundEntry.mHostContext = shared == null ? null : parent.getContext();
        boundEntry.mPosition = position;
        boundEntry.mBindGeneration = ++mNextBindGeneration;
        boundEntry.mMeasured = false;
        boundEntry.mPrefetchMeasured = false;
        boundEntry.mDisplayListWarmed = false;
        mBoundCache.onFreshBind(boundEntry, position);
        final boolean hasStableId = hasStableIdAt(position);
        boundEntry.mHasId = hasStableId;
        boundEntry.mId = hasStableId ? mAdapter.getItemId(position) : 0L;
        if (!canPrefetch(generation)
                || !isAdapterSwapCurrent(swapGeneration)
                || boundView.hasTransientState()) {
            releaseBound(boundView);
            resetJobIfMatching(job, jobSeq, generation, swapGeneration);
            return false;
        }

        if (stagedCreate) {
            pool.recordBind(afterBind - beforeBind);
        }

        if (job != null && !isJobStillOwned(job, jobSeq, generation, swapGeneration)) {
            job = null;
            jobSeq = 0L;
        }

        final boolean anotherS2Pending = findJobByStage(PreparedRowJob.STAGE_S2_DONE) != null;
        if (job == null && !anotherS2Pending && findPreparedJob(position) == null) {
            job =
                    acquirePreparedJobSlot(
                            position,
                            type,
                            widthSpec,
                            heightSpec,
                            generation,
                            swapGeneration,
                            true);
            if (job != null) {
                jobSeq = job.mSeq;
            }
        }
        if (job == null || anotherS2Pending) {
            if (job != null && isJobSlotMatching(job, jobSeq, generation, swapGeneration)) {
                job.reset();
            }
            if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
                retireBoundEntry(boundEntry);
                return false;
            }
            try {
                measureEntry(boundEntry, widthSpec, heightSpec);
            } catch (final RuntimeException | Error failure) {
                retireBoundEntry(boundEntry);
                throw failure;
            }
            boundEntry.mPrefetchMeasured = true;
            if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
                retireBoundEntry(boundEntry);
                return false;
            }
            return cachePrefetchedEntry(boundEntry, generation);
        }
        job.mEntry = boundEntry;
        job.mReusedDonor = reused;
        job.mDonorFromLocalScrap = donorFromLocalScrap;
        job.mStage = PreparedRowJob.STAGE_S2_DONE;
        didWork = true;

        // S3 (MEASURE_VIEW) + optional S4 (WARMUP_DISPLAY_LIST)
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
                && isAdapterSwapCurrent(swapGeneration)) {
            tryFinishPendingWarmup(generation, swapGeneration, deadlineNanos);
        }
        return didWork;
    }

    /**
     * Advances a {@link PreparedRowJob#STAGE_S2_DONE} job through {@code S3} (measure + promote to
     * {@code mBound}) and optionally {@code S4}. Returns {@code 1} when {@code S3} completed,
     * {@code 0} when budget was insufficient to start {@code S3}, or {@code -1} when prefetch was
     * invalidated or evicted during promotion.
     */
    private int finishMeasureStage(
            final PreparedRowJob job,
            final BindingGeneration generation,
            final int swapGeneration,
            final long deadlineNanos,
            final boolean allowDisplayListWarmup,
            final long suppliedNow,
            final boolean isLegacySinglePath,
            final long legacyStart) {
        final Entry entry = job.mEntry;
        if (entry == null
                || entry.mType < 0
                || entry.mType >= mScrap.size()
                || entry.mView.hasTransientState()) {
            cancelSingleJob(job, true);
            return -1;
        }
        final Pool pool = mScrap.get(entry.mType);
        final long now = suppliedNow != 0L ? suppliedNow : nanoTime();
        if (deadlineNanos - now <= pool.estimateMeasureCostNanos(job.mReusedDonor)) {
            return 0;
        }
        final int position = job.mPosition;
        final int type = entry.mType;
        final int widthSpec = job.mWidthSpec;
        final int heightSpec = job.mHeightSpec;
        final boolean reused = job.mReusedDonor;
        job.mEntry = null;
        job.reset();

        try {
            measureEntry(entry, widthSpec, heightSpec);
        } catch (final RuntimeException | Error failure) {
            retireBoundEntry(entry);
            throw failure;
        }
        entry.mPrefetchMeasured = true;
        final long afterMeasure = nanoTime();
        if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) {
            retireBoundEntry(entry);
            return -1;
        }
        pool.recordMeasure(afterMeasure - now);
        if (isLegacySinglePath) {
            pool.recordLegacy(reused, afterMeasure - legacyStart);
        }
        if (!cachePrefetchedEntry(entry, generation)) {
            return -1;
        }
        if (allowDisplayListWarmup && PreparedRowJob.supportsDisplayListWarmup()) {
            if (deadlineNanos - afterMeasure > pool.estimateWarmupCostNanos()) {
                final int liveIdx = cachedIndex(position, type, generation);
                if (canPrefetch(generation)
                        && isAdapterSwapCurrent(swapGeneration)
                        && liveIdx >= 0) {
                    final Entry bound = mBound.get(liveIdx);
                    if (!bound.mDisplayListWarmed
                            && bound.mMeasured
                            && !bound.mView.hasTransientState()) {
                        runWarmupStage(bound, pool, afterMeasure, generation, swapGeneration);
                    }
                }
            } else {
                final PreparedRowJob s4Slot =
                        acquirePreparedJobSlot(
                                position,
                                type,
                                widthSpec,
                                heightSpec,
                                generation,
                                swapGeneration,
                                false);
                if (s4Slot != null) {
                    s4Slot.mStage = PreparedRowJob.STAGE_S3_DONE;
                }
            }
        }
        return 1;
    }

    private void runWarmupStage(
            final Entry bound,
            final Pool pool,
            final long startNanos,
            final BindingGeneration generation,
            final int swapGeneration) {
        final View view = bound.mView;
        final int width = view.getMeasuredWidth();
        final int height = view.getMeasuredHeight();
        if (width <= 0 || height <= 0) {
            if (generation.mCurrent && isAdapterSwapCurrent(swapGeneration)) {
                bound.mDisplayListWarmed = true;
            }
            return;
        }
        final boolean warmed = PreparedRowJob.warmupDisplayList(view, width, height);
        final long afterWarmup = nanoTime();
        if (warmed && generation.mCurrent && isAdapterSwapCurrent(swapGeneration)) {
            bound.mDisplayListWarmed = true;
            bound.mPrefetchMeasured = false;
            pool.recordWarmup(afterWarmup - startNanos);
        }
    }

    private boolean tryFinishPendingWarmup(
            final BindingGeneration generation,
            final int swapGeneration,
            final long deadlineNanos) {
        if (mPreparedJobs == null) return false;
        boolean didWarm = false;
        for (int index = 0; index < mPreparedJobs.length; index++) {
            final PreparedRowJob job = mPreparedJobs[index];
            if (job == null || job.mStage != PreparedRowJob.STAGE_S3_DONE) continue;
            final long jobSeq = job.mSeq;
            if (!job.matches(generation, swapGeneration)) {
                job.reset();
                continue;
            }
            final int pos = job.mPosition;
            final int type = job.mViewType;
            final int idx = cachedIndex(pos, type, generation);
            if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) return didWarm;
            if (idx < 0) {
                resetJobIfMatching(job, jobSeq, generation, swapGeneration);
                continue;
            }
            final Entry bound = mBound.get(idx);
            if (bound.mDisplayListWarmed || !bound.mMeasured || bound.mView.hasTransientState()) {
                resetJobIfMatching(job, jobSeq, generation, swapGeneration);
                continue;
            }
            final Pool pool = mScrap.get(type);
            final long now = nanoTime();
            if (deadlineNanos - now <= pool.estimateWarmupCostNanos()) {
                return didWarm;
            }
            resetJobIfMatching(job, jobSeq, generation, swapGeneration);
            runWarmupStage(bound, pool, now, generation, swapGeneration);
            didWarm = true;
            if (!canPrefetch(generation) || !isAdapterSwapCurrent(swapGeneration)) return didWarm;
        }
        return didWarm;
    }

    private boolean canPrefetch(final BindingGeneration generation) {
        return generation.mCurrent && mPrefetchCount != 0;
    }

    private boolean cachePrefetchedEntry(final Entry entry, final BindingGeneration generation) {
        final View view = entry.mView;
        while (canPrefetch(generation) && !view.hasTransientState()) {
            final int limit = capacity();
            if (mBound.size() < limit) {
                mBoundCache.onAdmit(mBound, entry, true);
                return true;
            }
            if (mBound.isEmpty()) break;
            final int victim = mBoundCache.selectEvictionIndex(mBound, 0, limit, true);
            final Entry evicted = removeBound(victim < 0 ? 0 : victim);
            mBoundCache.recordEviction(evicted.mPosition);
            addToScrap(evicted);
        }
        retireBoundEntry(entry);
        return false;
    }

    private boolean hasHealthyDonorForPrefetch(
            final Pool pool, final SharedRowPool shared, final int type, final Context context) {
        if (pool.hasHealthyScrap()) return true;
        if (shared != null && context != null && shared.hasDonorFor(context)) return true;
        return prefetchEviction(pool, type) != null;
    }

    private boolean supportsStagedViewCreation(final int position) {
        if (mAdapter instanceof TypedViewFactory) return true;
        if (mAdapter instanceof SectionAdapter) {
            return ((SectionAdapter) mAdapter).supportsStagedViewCreation(position);
        }
        return false;
    }

    private boolean supportsStagedAsyncPreparation(final int position) {
        if (mAdapter instanceof SectionAdapter) {
            return ((SectionAdapter) mAdapter).supportsAsyncPreparation(position);
        }
        if (mAdapter instanceof ItemContentAdapter) {
            return false;
        }
        return mAdapter instanceof StagedAdapter
                && ((StagedAdapter) mAdapter).supportsAsyncPreparation();
    }

    private View createStagedView(final ViewGroup parent, final int position, final int viewType) {
        if (mAdapter instanceof TypedViewFactory) {
            return Objects.requireNonNull(
                    ((TypedViewFactory) mAdapter)
                            .createView(parent.getContext(), parent, viewType));
        }
        if (mAdapter instanceof SectionAdapter) {
            return ((SectionAdapter) mAdapter)
                    .createSectionView(parent.getContext(), parent, position);
        }
        return null;
    }

    enum BindingMode {
        LEGACY,
        STAGED,
        PREPARED;

        static BindingMode staged(final boolean prepared) {
            return prepared ? PREPARED : STAGED;
        }
    }

    View bindView(
            final int position,
            final View convert,
            final ViewGroup parent,
            final int width,
            final int height,
            final BindingGeneration generation,
            final BindingMode mode,
            final Object stagedPrepared) {
        if (mPreparations != null) {
            final View prepared =
                    mPreparations.bindIfReady(position, width, height, convert, parent);
            if (prepared != null) return prepared;
            if (!generation.mCurrent) return null;
        }
        final boolean hasStagedPrepared = mode == BindingMode.PREPARED;
        if (mode != BindingMode.LEGACY && mAdapter instanceof SectionAdapter) {
            return ((SectionAdapter) mAdapter)
                    .bindSectionView(position, convert, parent, hasStagedPrepared, stagedPrepared);
        }
        if (mode != BindingMode.LEGACY && mAdapter instanceof StagedAdapter) {
            final StagedAdapter staged = (StagedAdapter) mAdapter;
            if (hasStagedPrepared) {
                staged.bindView(position, convert, parent, stagedPrepared);
            } else {
                staged.bindView(position, convert, parent);
            }
            return convert;
        }
        return Objects.requireNonNull(mAdapter.getView(position, convert, parent));
    }

    private boolean dispatchStagedAsyncPrepare(final PreparedRowJob job, final int position) {
        final Executor executor =
                mStagedPrepareExecutor != null
                        ? mStagedPrepareExecutor
                        : PrefetchExecutors.workerExecutor();
        if (mAdapter instanceof SectionAdapter) {
            final SectionAdapter.AsyncPreparation captured =
                    ((SectionAdapter) mAdapter).captureAsyncPreparation(position);
            if (captured == null) {
                job.mStage = PreparedRowJob.STAGE_S0_DONE;
                return false;
            }
            return job.startAsyncPrepare(null, captured, position, executor);
        }
        if (mAdapter instanceof StagedAdapter) {
            return job.startAsyncPrepare((StagedAdapter) mAdapter, null, position, executor);
        }
        job.mStage = PreparedRowJob.STAGE_S0_DONE;
        return false;
    }

    private void harvestStagedAsyncTask(final PreparedRowJob job, final Pool pool) {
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

    private PreparedRowJob[] ensurePreparedJobPool() {
        if (mPreparedJobs == null) {
            mPreparedJobs = new PreparedRowJob[MAX_PREPARED_JOBS];
        }
        return mPreparedJobs;
    }

    private PreparedRowJob findPreparedJob(final int position) {
        if (mPreparedJobs == null) return null;
        for (int index = 0; index < mPreparedJobs.length; index++) {
            final PreparedRowJob job = mPreparedJobs[index];
            if (job != null && !job.isIdle() && job.mPosition == position) {
                return job;
            }
        }
        return null;
    }

    private PreparedRowJob findCurrentJob(final int position, final int type) {
        final PreparedRowJob job = findPreparedJob(position);
        if (job == null) return null;
        if (job.mGeneration == mBindings
                && isAdapterSwapCurrent(job.mSwapGeneration)
                && job.mViewType == type) {
            return job;
        }
        return null;
    }

    private PreparedRowJob findJobByStage(final int stage) {
        if (mPreparedJobs == null) return null;
        for (int index = 0; index < mPreparedJobs.length; index++) {
            final PreparedRowJob job = mPreparedJobs[index];
            if (job != null && job.mStage == stage) {
                return job;
            }
        }
        return null;
    }

    private void clearS3DoneJob(final int position) {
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

    private boolean isJobStillOwned(
            final PreparedRowJob job,
            final long jobSeq,
            final BindingGeneration generation,
            final int swapGeneration) {
        return job != null
                && !job.isIdle()
                && job.mSeq == jobSeq
                && job.matches(generation, swapGeneration)
                && canPrefetch(generation)
                && isAdapterSwapCurrent(swapGeneration);
    }

    private static boolean isJobSlotMatching(
            final PreparedRowJob job,
            final long jobSeq,
            final BindingGeneration generation,
            final int swapGeneration) {
        return job != null
                && !job.isIdle()
                && job.mSeq == jobSeq
                && job.matches(generation, swapGeneration);
    }

    private static void resetJobIfMatching(
            final PreparedRowJob job,
            final long jobSeq,
            final BindingGeneration generation,
            final int swapGeneration) {
        if (isJobSlotMatching(job, jobSeq, generation, swapGeneration)) {
            job.reset();
        }
    }

    private PreparedRowJob acquirePreparedJobSlot(
            final int position,
            final int viewType,
            final int widthSpec,
            final int heightSpec,
            final BindingGeneration generation,
            final int swapGeneration,
            final boolean allowEvictingWork) {
        final PreparedRowJob[] jobs = ensurePreparedJobPool();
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
            if (!canPrefetch(generation)
                    || !isAdapterSwapCurrent(swapGeneration)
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

    private void cancelSingleJob(final PreparedRowJob job, final boolean returnToScrap) {
        if (job == null || job.isIdle()) return;
        final int jobSwapGen = job.mSwapGeneration;
        final BindingGeneration jobGen = job.mGeneration;
        final PreparedRowJob.AsyncPrepareTask task = job.mAsyncTask;
        final Entry entry = job.mEntry;
        final int stage = job.mStage;
        job.reset();
        if (task != null) {
            task.cancel();
        }
        if (entry == null) return;
        if (stage == PreparedRowJob.STAGE_S1_DONE) {
            if (returnToScrap
                    && isAdapterSwapCurrent(jobSwapGen)
                    && jobGen != null
                    && jobGen.mCurrent) {
                addUnboundToScrap(entry);
            } else {
                retireUnboundEntry(entry);
            }
        } else if (stage == PreparedRowJob.STAGE_S2_DONE) {
            if (returnToScrap
                    && isAdapterSwapCurrent(jobSwapGen)
                    && jobGen != null
                    && jobGen.mCurrent) {
                addToScrap(entry);
            } else {
                retireBoundEntry(entry);
            }
        }
    }

    private PreparedJobCleanup extractAllPreparedJobs() {
        if (mPreparedJobs == null) return null;
        PreparedJobCleanup cleanup = null;
        for (int index = 0; index < mPreparedJobs.length; index++) {
            final PreparedRowJob job = mPreparedJobs[index];
            if (job == null || job.isIdle()) continue;
            cleanup = collectForCleanup(cleanup, job);
            job.reset();
        }
        return cleanup;
    }

    private PreparedJobCleanup extractPreparedJobsOutside(
            final WorkingRangeTracker tracker,
            final int keepFirst,
            final int keepLast,
            final int landingFirst,
            final int landingLast) {
        if (mPreparedJobs == null) return null;
        PreparedJobCleanup cleanup = null;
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

    private static PreparedJobCleanup collectForCleanup(
            final PreparedJobCleanup existing, final PreparedRowJob job) {
        PreparedJobCleanup cleanup = existing;
        if (job.mAsyncTask != null) {
            if (cleanup == null) cleanup = new PreparedJobCleanup();
            cleanup.addTask(job.mAsyncTask);
        }
        if (job.mEntry != null) {
            if (job.mStage == PreparedRowJob.STAGE_S1_DONE) {
                if (cleanup == null) cleanup = new PreparedJobCleanup();
                cleanup.addUnbound(job.mEntry);
            } else if (job.mStage == PreparedRowJob.STAGE_S2_DONE) {
                if (cleanup == null) cleanup = new PreparedJobCleanup();
                cleanup.addBound(job.mEntry);
            }
        }
        return cleanup;
    }

    private static final class PreparedJobCleanup {
        private List<PreparedRowJob.AsyncPrepareTask> mTasks;
        private List<Entry> mUnbound;
        private List<Entry> mBound;

        private void addTask(final PreparedRowJob.AsyncPrepareTask task) {
            if (mTasks == null) mTasks = new ArrayList<>(4);
            mTasks.add(task);
        }

        private void addUnbound(final Entry entry) {
            if (mUnbound == null) mUnbound = new ArrayList<>(4);
            mUnbound.add(entry);
        }

        private void addBound(final Entry entry) {
            if (mBound == null) mBound = new ArrayList<>(2);
            mBound.add(entry);
        }

        private void retire(
                final AdapterViewManager manager,
                final boolean returnToScrap,
                final int swapGeneration,
                final BindingGeneration generation) {
            if (mTasks != null) {
                for (int index = 0; index < mTasks.size(); index++) {
                    mTasks.get(index).cancel();
                }
            }
            if (mUnbound != null) {
                for (int index = 0; index < mUnbound.size(); index++) {
                    final Entry entry = mUnbound.get(index);
                    if (returnToScrap
                            && manager.isAdapterSwapCurrent(swapGeneration)
                            && generation.mCurrent) {
                        manager.addUnboundToScrap(entry);
                    } else {
                        manager.retireUnboundEntry(entry);
                    }
                }
            }
            if (mBound != null) {
                for (int index = 0; index < mBound.size(); index++) {
                    final Entry entry = mBound.get(index);
                    if (returnToScrap
                            && manager.isAdapterSwapCurrent(swapGeneration)
                            && generation.mCurrent) {
                        manager.addToScrap(entry);
                    } else {
                        manager.retireBoundEntry(entry);
                    }
                }
            }
        }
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
        teardownParentBoundCache(donor.mView);
        finalizeDetached(donor.mView);
        if (!canPrefetch(generation) || donor.mView.hasTransientState()) {
            retireBoundEntry(donor);
            return false;
        }
        unbind(donor.mView);
        if (!canPrefetch(generation) || donor.mView.hasTransientState()) {
            retireUnboundEntry(donor);
            return false;
        }
        pool.mViews.addFirst(donor);
        return true;
    }

    long nanoTime() {
        return ScrollAnimator.defaultNowNanos();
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
        if (mRows != null && viewGroup == mDetachedHost) {
            return mRows.obtain(position, widthMeasureSpec, heightMeasureSpec);
        }
        return getView(viewGroup, position, widthMeasureSpec, heightMeasureSpec, false);
    }

    View getView(
            final ViewGroup viewGroup,
            final int position,
            final int widthMeasureSpec,
            final int heightMeasureSpec,
            final boolean measureOnAttach) {
        final BindingGeneration generation = mBindings;
        View view =
                obtainView(
                        viewGroup,
                        position,
                        widthMeasureSpec,
                        heightMeasureSpec,
                        measureOnAttach,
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
                            measureOnAttach,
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
            final boolean measureOnAttach,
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
                            takeView(
                                    entry,
                                    widthMeasureSpec,
                                    heightMeasureSpec,
                                    false,
                                    measureOnAttach);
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
            return takeView(prepared, widthMeasureSpec, heightMeasureSpec, false, measureOnAttach);
        }
        final int index = cachedIndex(position, type, generation);
        if (!generation.mCurrent) return null;
        if (index >= 0) {
            clearS3DoneJob(position);
            final Entry bound = removeBound(index);
            clearRetainedInParentBoundCache(bound.mView);
            if (mFillBoundHeadroom > 0) {
                mFillBoundHeadroom--;
            }
            mBoundCache.onCacheHit(bound);
            return takeView(bound, widthMeasureSpec, heightMeasureSpec, false, measureOnAttach);
        }

        final Pool pool = type == Adapter.IGNORE_ITEM_VIEW_TYPE ? null : mScrap.get(type);
        final int swapGeneration = adapterSwapGeneration();

        // Seamless partial pickup from PreparedRowJob (S2 -> S1 -> S0).
        Entry s1DonorEntry = null;
        boolean s1DonorFromLocalScrap = false;
        boolean hasStagedPrepared = false;
        Object stagedPrepared = null;
        SectionAdapter.AsyncPreparation sectionPrep = null;

        PreparedRowJob job = findPreparedJob(position);
        if (job != null) {
            if (!job.matches(generation, swapGeneration)
                    || job.mViewType != type
                    || job.mStage == PreparedRowJob.STAGE_S3_DONE) {
                cancelSingleJob(job, true);
                if (!generation.mCurrent) return null;
                job = null;
            } else if (job.mStage == PreparedRowJob.STAGE_S2_DONE) {
                final Entry boundEntry = job.mEntry;
                job.reset();
                if (boundEntry != null && !boundEntry.mView.hasTransientState()) {
                    final long measureStart = pool != null ? nanoTime() : 0L;
                    final boolean didMeasure =
                            takeViewMeasured(
                                    boundEntry,
                                    widthMeasureSpec,
                                    heightMeasureSpec,
                                    false,
                                    measureOnAttach);
                    if (didMeasure && pool != null) {
                        pool.recordMeasure(nanoTime() - measureStart);
                    }
                    return boundEntry.mView;
                }
                if (boundEntry != null) {
                    releaseBound(boundEntry.mView);
                    if (!generation.mCurrent) return null;
                }
            } else if (job.mStage == PreparedRowJob.STAGE_S1_DONE) {
                s1DonorEntry = job.mEntry;
                s1DonorFromLocalScrap = job.mDonorFromLocalScrap;
                hasStagedPrepared = job.mHasStagedPrepared;
                stagedPrepared = job.mPreparedPayload;
                sectionPrep = job.mSectionPrep;
                job.reset();
                if (s1DonorEntry != null && s1DonorEntry.mView.hasTransientState()) {
                    retireUnboundEntry(s1DonorEntry);
                    s1DonorEntry = null;
                    if (!generation.mCurrent) return null;
                }
            } else if (job.mStage == PreparedRowJob.STAGE_S0_DONE) {
                hasStagedPrepared = job.mHasStagedPrepared;
                stagedPrepared = job.mPreparedPayload;
                sectionPrep = job.mSectionPrep;
                job.reset();
            } else if (job.mStage == PreparedRowJob.STAGE_S0_PENDING) {
                final PreparedRowJob.AsyncPrepareTask task = job.mAsyncTask;
                final SectionAdapter.AsyncPreparation capturedPrep = job.mSectionPrep;
                job.reset();
                if (task != null) {
                    if (task.isDone() && task.succeeded()) {
                        hasStagedPrepared = true;
                        stagedPrepared = task.result();
                        sectionPrep = capturedPrep;
                        if (pool != null && task.elapsedNanos() > 0L) {
                            pool.recordPrepare(task.elapsedNanos());
                        }
                    } else {
                        task.cancel();
                    }
                }
            }
        }

        if (sectionPrep != null && !sectionPrep.isCurrent()) {
            hasStagedPrepared = false;
            stagedPrepared = null;
        }

        final SharedRowPool shared =
                pool != null && mAdapter instanceof SharedRowPoolProvider
                        ? ((SharedRowPoolProvider) mAdapter).getSharedRowPool(type)
                        : null;
        if (!generation.mCurrent) {
            if (s1DonorEntry != null) retireUnboundEntry(s1DonorEntry);
            return null;
        }

        final Entry scrap;
        final View convert;
        final boolean donorFromLocalScrap;
        if (s1DonorEntry != null) {
            scrap = s1DonorEntry;
            convert = s1DonorEntry.mView;
            donorFromLocalScrap = s1DonorFromLocalScrap;
        } else {
            scrap = pool == null ? null : takeScrap(pool, type, generation);
            donorFromLocalScrap = scrap != null;
            convert =
                    scrap != null
                            ? scrap.mView
                            : shared == null || !generation.mCurrent
                                    ? null
                                    : shared.take(viewGroup.getContext());
        }
        if (!generation.mCurrent) {
            finalizeDetached(convert);
            release(convert);
            return null;
        }

        final boolean stagedCreate =
                type != Adapter.IGNORE_ITEM_VIEW_TYPE && supportsStagedViewCreation(position);
        if (!generation.mCurrent) {
            finalizeDetached(convert);
            release(convert);
            return null;
        }

        if (stagedCreate) {
            final long t0 = pool != null ? nanoTime() : 0L;
            View target = convert;
            boolean createdFresh = false;
            if (target == null) {
                target = createStagedView(viewGroup, position, type);
                if (!generation.mCurrent) {
                    finalizeDetached(target);
                    release(target);
                    return null;
                }
                if (target != null) {
                    createdFresh = true;
                }
            }
            if (target != null) {
                final long afterCreate = createdFresh && pool != null ? nanoTime() : t0;
                if (createdFresh && pool != null) {
                    pool.recordCreate(afterCreate - t0);
                }
                final View view;
                try {
                    view =
                            bindView(
                                    position,
                                    target,
                                    viewGroup,
                                    widthMeasureSpec,
                                    heightMeasureSpec,
                                    generation,
                                    BindingMode.staged(hasStagedPrepared),
                                    stagedPrepared);
                } catch (final RuntimeException | Error failure) {
                    finalizeDetached(target);
                    release(target);
                    throw failure;
                }
                final long afterBind = pool != null ? nanoTime() : 0L;
                finishBinding(view, target);
                if (view == null) return null;
                if (!generation.mCurrent) {
                    releaseBound(view);
                    return null;
                }
                if (pool != null) {
                    pool.recordBind(afterBind - afterCreate);
                }
                final boolean reuseEntry = view == convert && scrap != null;
                final Entry entry = reuseEntry ? scrap : new Entry(view, type);
                entry.mSharedPool = shared;
                entry.mHostContext = shared == null ? null : viewGroup.getContext();
                entry.mPosition = position;
                entry.mBindGeneration = ++mNextBindGeneration;
                entry.mPrefetchMeasured = false;
                entry.mDisplayListWarmed = false;
                mBoundCache.onFreshBind(entry, position);
                final boolean hasStableId = hasStableIdAt(position);
                entry.mHasId = hasStableId;
                entry.mId = hasStableId ? mAdapter.getItemId(position) : 0L;
                final boolean didMeasure =
                        takeViewMeasured(
                                entry,
                                widthMeasureSpec,
                                heightMeasureSpec,
                                !(reuseEntry && donorFromLocalScrap),
                                measureOnAttach);
                if (didMeasure && pool != null) {
                    pool.recordMeasure(nanoTime() - afterBind);
                }
                return view;
            }
        }

        final long start = pool != null ? nanoTime() : 0L;
        final View view;
        try {
            view =
                    bindView(
                            position,
                            convert,
                            viewGroup,
                            widthMeasureSpec,
                            heightMeasureSpec,
                            generation,
                            BindingMode.LEGACY,
                            null);
        } catch (final RuntimeException | Error failure) {
            finalizeDetached(convert);
            release(convert);
            throw failure;
        }
        final boolean sameRow = view == convert;
        final boolean reused = finishBinding(view, convert);
        if (view == null) return null;
        if (!generation.mCurrent) {
            releaseBound(view);
            return null;
        }
        final boolean localDonor = sameRow && scrap != null && donorFromLocalScrap;
        final Entry entry = sameRow && scrap != null ? scrap : new Entry(view, type);
        entry.mSharedPool = shared;
        entry.mHostContext = shared == null ? null : viewGroup.getContext();
        entry.mPosition = position;
        entry.mBindGeneration = ++mNextBindGeneration;
        entry.mPrefetchMeasured = false;
        entry.mDisplayListWarmed = false;
        mBoundCache.onFreshBind(entry, position);
        final boolean hasStableId = hasStableIdAt(position);
        entry.mHasId = hasStableId;
        entry.mId = hasStableId ? mAdapter.getItemId(position) : 0L;
        takeView(entry, widthMeasureSpec, heightMeasureSpec, !localDonor, measureOnAttach);
        if (pool != null) {
            final long elapsed = nanoTime() - start;
            if (entry.mMeasured) {
                pool.recordLegacy(reused, elapsed);
            } else {
                entry.mDeferredLegacyNanos = elapsed;
                entry.mDeferredReuse = reused;
            }
        }
        return view;
    }

    private boolean finishBinding(final View view, final View convert) {
        if (convert == null) return false;
        if (view == convert || (view != null && adapterContent(view) == convert)) return true;
        finalizeDetached(convert);
        release(convert);
        return false;
    }

    void cancelPreparedContent() {
        cancelPreparedContent(true);
    }

    private void cancelPreparedContent(final boolean returnToScrap) {
        if (mPreparations != null) mPreparations.clear();
        final PreparedJobCleanup cleanup = extractAllPreparedJobs();
        if (cleanup != null) {
            cleanup.retire(this, returnToScrap, adapterSwapGeneration(), mBindings);
        }
    }

    private View takeView(
            final Entry entry,
            final int width,
            final int height,
            final boolean fresh,
            final boolean measureOnAttach) {
        takeViewMeasured(entry, width, height, fresh, measureOnAttach);
        return entry.mView;
    }

    private boolean takeViewMeasured(
            final Entry entry,
            final int width,
            final int height,
            final boolean fresh,
            final boolean measureOnAttach) {
        entry.mFromUpdateScrap = false;
        final View view = entry.mView;
        if (mHasOrphanViewportEntries) {
            final Entry orphan = findOrphanViewportEntry(view);
            if (orphan != null) {
                removeViewportEntry(orphan);
            }
        }
        mAttached.put(view, entry);
        final boolean deferred =
                measureOnAttach
                        && (mRows == null
                                ? !view.canResolveLayoutDirection()
                                : mRows.needsDirection(view));
        if (deferred
                && !fresh
                && view.isAttachedToWindow()
                && view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                && (mRows == null
                        || (view.isLayoutDirectionResolved()
                                && mDetachedHost.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL))
                && entry.mMeasuredRtl
                && isMeasuredFor(view, width, height)) {
            return false;
        }
        if (fresh || deferred) {
            entry.mMeasured = false;
            entry.mPrefetchMeasured = false;
        }
        if (deferred) {
            entry.mDeferredLegacyNanos = -1L;
            ensureLayoutParams(view, width, height);
            return false;
        }
        return measureEntry(entry, width, height);
    }

    Entry beginRowMeasurement(final View row) {
        final Entry entry = mAttached.get(row);
        if (entry == null) throw new StaleSceneBinding();
        entry.mMeasuringRow = true;
        return entry;
    }

    void endRowMeasurement(final Entry entry) {
        entry.mMeasuringRow = false;
        if (entry.mRetireAfterMeasurement) retireBoundEntry(entry);
    }

    void measureAfterAttachment(final View view, final int width, final int height) {
        final Entry entry = mAttached.get(view);
        if (entry == null) return;
        if (entry.mMeasured) {
            if (directionChanged(entry)) measureEntry(entry, width, height);
            return;
        }
        final Pool pool = entry.mType < 0 ? null : mScrap.get(entry.mType);
        final long bindCost = entry.mDeferredLegacyNanos;
        final boolean reused = entry.mDeferredReuse;
        final long start = pool != null ? nanoTime() : 0L;
        view.forceLayout();
        measureEntry(entry, width, height);
        if (pool == null) return;
        final long cost = nanoTime() - start;
        if (bindCost < 0L) {
            pool.recordMeasure(cost);
        } else {
            pool.recordLegacy(reused, bindCost + cost);
        }
    }

    private static LayoutParams ensureLayoutParams(
            final View view, final int widthMeasureSpec, final int heightMeasureSpec) {
        LayoutParams layoutParams = view.getLayoutParams();

        if (layoutParams == null) {
            layoutParams =
                    new LayoutParams(
                            defaultLayoutDimension(widthMeasureSpec),
                            defaultLayoutDimension(heightMeasureSpec));
            view.setLayoutParams(layoutParams);
        }
        return layoutParams;
    }

    boolean measureEntry(
            final Entry entry, final int widthMeasureSpec, final int heightMeasureSpec) {
        final View view = entry.mView;
        final LayoutParams layoutParams =
                ensureLayoutParams(view, widthMeasureSpec, heightMeasureSpec);

        final int childWidthMeasureSpec = childMeasureSpec(widthMeasureSpec, layoutParams.width);
        final int childHeightMeasureSpec = childMeasureSpec(heightMeasureSpec, layoutParams.height);

        if (entry.mMeasured && directionChanged(entry)) {
            entry.mMeasured = false;
            view.forceLayout();
        }
        final boolean alreadyMeasured =
                entry.mMeasured
                        && (!view.isLayoutRequested() || entry.mPrefetchMeasured)
                        && entry.mWidthSpec == childWidthMeasureSpec
                        && entry.mHeightSpec == childHeightMeasureSpec
                        && entry.mMeasuredWidth == view.getMeasuredWidth()
                        && entry.mMeasuredHeight == view.getMeasuredHeight();
        if (alreadyMeasured) {
            entry.mPrefetchMeasured = false;
            return false;
        }

        view.measure(childWidthMeasureSpec, childHeightMeasureSpec);

        entry.mMeasured = true;
        entry.mMeasuredRtl =
                tracksLayoutDirection() && view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        entry.mPrefetchMeasured = false;
        entry.mWidthSpec = childWidthMeasureSpec;
        entry.mHeightSpec = childHeightMeasureSpec;
        entry.mMeasuredWidth = view.getMeasuredWidth();
        entry.mMeasuredHeight = view.getMeasuredHeight();
        return true;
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

    private boolean directionChanged(final Entry entry) {
        if (!tracksLayoutDirection()) return false;
        final boolean rtl = entry.mView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        return rtl != entry.mMeasuredRtl;
    }

    boolean isMeasuredFor(
            final View view, final int widthMeasureSpec, final int heightMeasureSpec) {
        final Entry entry = mAttached.get(view);
        if (entry == null
                || !entry.mMeasured
                || view.isLayoutRequested()
                || directionChanged(entry)) {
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
        final Entry entry = mAttached.get(view);
        if (entry != null) {
            if (mRows != null && mRows.needsPassiveProbe(view)) {
                mRows.measureProbe(entry, widthMeasureSpec, heightMeasureSpec, true);
            } else {
                measureEntry(entry, widthMeasureSpec, heightMeasureSpec);
            }
            return view.getLayoutParams();
        }
        final LayoutParams layoutParams =
                ensureLayoutParams(view, widthMeasureSpec, heightMeasureSpec);

        final int childWidthMeasureSpec = childMeasureSpec(widthMeasureSpec, layoutParams.width);
        final int childHeightMeasureSpec = childMeasureSpec(heightMeasureSpec, layoutParams.height);

        view.measure(childWidthMeasureSpec, childHeightMeasureSpec);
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
        final PreparedJobCleanup pendingJobs = extractAllPreparedJobs();
        final ItemPreparations<?, ?> oldPreparations = mPreparations;
        mPreparations = null;

        final List<Entry> attached = detachAttachedEntriesForSwap();
        final List<Entry> oldScrap = preserveScrap ? null : takeAllScrapEntriesForSwap(typeCount);

        mDataSetObserverManager.setAdapter(adapter);
        mAdapter = adapter;
        mPreparations = ItemPreparations.forAdapter(adapter);
        if (mPreparations != null && mPreparationCapacity != DEFAULT_PREPARATION_CAPACITY) {
            mPreparations.setCapacity(mPreparationCapacity);
        }

        if (oldPreparations != null) oldPreparations.clear();
        if (pendingJobs != null) {
            pendingJobs.retire(this, false, swapGeneration, generation);
        }
        if (!isAdapterSwapCurrent(swapGeneration)) {
            retireEntriesUnbound(oldScrap);
            retireEntriesBound(attached);
            return false;
        }

        resetJumpState();
        if (preserveScrap) {
            finishUpdateLayout(false);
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
        mPreJumpDetachedCount = 0;
        mAdjacentCacheBudget = 0;
        mJumpTargetPosition = LayoutManager.INVALID_POSITION;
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
        cancelPreparedContent(false);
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

    private void observe(final DataSetObserver observer, final boolean listen) {
        if (observer instanceof LayoutManager) {
            final LayoutManager<?> layout = (LayoutManager<?>) observer;
            if (layout.mAdapterViewManager == this) {
                LayoutManager.ObserverAccess.get(layout).setListening(listen);
                return;
            }
        }
        if (listen) mDataSetObserverManager.registerDataSetObserver(observer);
        else mDataSetObserverManager.unregisterDataSetObserver(observer);
    }

    static final class ObserverAccess {
        private ObserverAccess() {}

        static void setRegistered(
                final AdapterViewManager manager,
                final LayoutObserver observer,
                final boolean listen) {
            manager.observe(observer, listen);
        }
    }
}
