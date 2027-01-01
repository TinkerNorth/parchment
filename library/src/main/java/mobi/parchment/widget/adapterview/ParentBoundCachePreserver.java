// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.res.Configuration;
import android.content.res.Resources;
import android.database.DataSetObserver;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;

/**
 * Preserves and validates nested collection bound-view snapshots across transient parent detach /
 * reattach cycles, and tracks pre-attach layout snapshots so re-attachment avoids redundant
 * re-measurement when environment and geometry remain identical.
 */
final class ParentBoundCachePreserver {
    private final AbstractAdapterView<?, ?> mHost;
    private final DataSetObserver mObserver;

    private boolean mAttachAnimationLayoutOnly;
    private boolean mCleanPreAttachLayout;
    private int mPreAttachBindingGen;
    private int mPreAttachWidth;
    private int mPreAttachHeight;
    private int mPreAttachPaddingLeft;
    private int mPreAttachPaddingTop;
    private int mPreAttachPaddingRight;
    private int mPreAttachPaddingBottom;
    private int mPreAttachLayoutDirection;
    private float mPreAttachFontScale;
    private int mPreAttachDensityDpi;
    private int mPreAttachUiMode;

    private boolean mRetainedInParentBoundCache;
    private boolean mPreservedInParentBoundCache;
    private boolean mPreservedReattachLayoutOnly;
    private Adapter mCachedBoundAdapter;
    private ShelfStateStore.Binding mCachedBoundShelfBinding;
    private int mCachedBoundAdapterCount;
    private boolean mCachedBoundHasStableIds;
    private int mCachedBoundEntryCount;
    private int[] mCachedBoundPositions;
    private int[] mCachedBoundViewTypes;
    private long[] mCachedBoundStableIds;
    private int mCachedBoundWidth;
    private int mCachedBoundHeight;
    private int mCachedBoundPaddingLeft;
    private int mCachedBoundPaddingTop;
    private int mCachedBoundPaddingRight;
    private int mCachedBoundPaddingBottom;
    private int mCachedBoundLayoutDirection;
    private float mCachedBoundFontScale;
    private int mCachedBoundDensityDpi;
    private int mCachedBoundUiMode;
    private Adapter mCachedObservedAdapter;
    private boolean mCachedDataSetDirty;

    ParentBoundCachePreserver(
            final AbstractAdapterView<?, ?> host, final DataSetObserver observer) {
        mHost = host;
        mObserver = observer;
    }

    boolean isPreserved() {
        return mPreservedInParentBoundCache;
    }

    static void enterParentBoundCache(final View view) {
        if (view == null || !view.isAttachedToWindow()) {
            return;
        }
        final AbstractAdapterView<?, ?> nested = AbstractAdapterView.asAdapterViewFromView(view);
        if (nested != null) {
            if (nested.mBoundCachePreserver.canEnterParentBoundCache()) {
                nested.mBoundCachePreserver.mRetainedInParentBoundCache = true;
            }
            return;
        }
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            final int childCount = group.getChildCount();
            for (int index = 0; index < childCount; index++) {
                enterParentBoundCache(group.getChildAt(index));
            }
        }
    }

    static void clearRetainedInParentBoundCache(final View view) {
        if (view == null) {
            return;
        }
        final AbstractAdapterView<?, ?> nested = AbstractAdapterView.asAdapterViewFromView(view);
        if (nested != null) {
            nested.mBoundCachePreserver.mRetainedInParentBoundCache = false;
            return;
        }
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            final int childCount = group.getChildCount();
            for (int index = 0; index < childCount; index++) {
                clearRetainedInParentBoundCache(group.getChildAt(index));
            }
        }
    }

    static void teardownParentBoundCache(final View view) {
        if (view == null) {
            return;
        }
        final AbstractAdapterView<?, ?> nested = AbstractAdapterView.asAdapterViewFromView(view);
        if (nested != null) {
            nested.mBoundCachePreserver.teardownPreservedParentBoundCache();
            return;
        }
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            final int childCount = group.getChildCount();
            for (int index = 0; index < childCount; index++) {
                teardownParentBoundCache(group.getChildAt(index));
            }
        }
    }

    static int prepareNestedCollectionsForReattach(final View root) {
        if (root == null) return LayoutManager.REATTACH_NONE;
        final AbstractAdapterView<?, ?> nested = AbstractAdapterView.asAdapterViewFromView(root);
        if (nested != null) {
            return nested.mBoundCachePreserver.prepareForParentReattach();
        }
        if (!(root instanceof ViewGroup)) return LayoutManager.REATTACH_NONE;
        final ViewGroup group = (ViewGroup) root;
        int result = LayoutManager.REATTACH_NONE;
        final int childCount = group.getChildCount();
        for (int index = 0; index < childCount; index++) {
            final int childResult = prepareNestedCollectionsForReattach(group.getChildAt(index));
            if (childResult == LayoutManager.REATTACH_REBUILD)
                return LayoutManager.REATTACH_REBUILD;
            if (childResult == LayoutManager.REATTACH_PRESERVED) result = childResult;
        }
        return result;
    }

    int prepareForParentReattach() {
        if (!mPreservedInParentBoundCache) {
            return mHost.sceneLayout().mDetached
                    ? LayoutManager.REATTACH_REBUILD
                    : LayoutManager.REATTACH_NONE;
        }
        if (validateSnapshot()) {
            return LayoutManager.REATTACH_PRESERVED;
        }
        teardownPreservedParentBoundCache();
        return LayoutManager.REATTACH_REBUILD;
    }

    boolean onAttachedToWindow(
            final LayoutManager<?> layoutManager, final CollectionDetachedChildHost detachedHost) {
        final boolean preservedValid = mPreservedInParentBoundCache && validateSnapshot();
        if (mPreservedInParentBoundCache && !preservedValid) {
            clearState();
            layoutManager.destroy();
            detachedHost.finishDetachedViews();
            detachedHost.cancelPendingDetachedCleanup();
        } else {
            unregisterCachedDataSetObserver();
            mRetainedInParentBoundCache = false;
            mCachedDataSetDirty = false;
        }
        return preservedValid;
    }

    void finishPreservedReattach(final LayoutManager<?> layoutManager) {
        mPreservedInParentBoundCache = false;
        mCachedBoundAdapter = null;
        mCachedBoundShelfBinding = null;
        if (!layoutManager.mDetached
                && !layoutManager.mCells.isEmpty()
                && !mHost.isLayoutRequested()) {
            mPreservedReattachLayoutOnly = true;
            layoutManager.requestRelayoutAfterReattach();
        }
    }

    void markAttachAnimationIfClean(
            final AdapterViewManager adapterViewManager,
            final LayoutManager<?> layoutManager,
            final int deferredLayoutDepth) {
        if (!mHost.isInLayout()) {
            final boolean attachAnimationOnly =
                    mCleanPreAttachLayout
                            && adapterViewManager.bindingGeneration() == mPreAttachBindingGen
                            && !layoutManager.mRequests.hasPendingJump()
                            && !layoutManager.mRequests.hasPendingReveal()
                            && !layoutManager.mState.hasPendingRestore()
                            && !layoutManager.mDetached
                            && !layoutManager.mCells.isEmpty()
                            && !hasChildLayoutRequested();
            mHost.requestLayoutForCollection();
            if (attachAnimationOnly && deferredLayoutDepth == 0) {
                mAttachAnimationLayoutOnly = true;
            }
        }
    }

    void clearCleanPreAttach() {
        mCleanPreAttachLayout = false;
    }

    void clearPreAttachFlags() {
        mAttachAnimationLayoutOnly = false;
        mCleanPreAttachLayout = false;
    }

    void clearForDeferredRequest() {
        mAttachAnimationLayoutOnly = false;
        mPreservedReattachLayoutOnly = false;
        mCleanPreAttachLayout = false;
    }

    void clearOnRequestLayout(final boolean inSetLayoutParams) {
        mAttachAnimationLayoutOnly = false;
        mPreservedReattachLayoutOnly = false;
        if (!inSetLayoutParams || mHost.isAttachedToWindow()) {
            mCleanPreAttachLayout = false;
        }
    }

    void clearOnDetach() {
        mAttachAnimationLayoutOnly = false;
        mCleanPreAttachLayout = false;
        mPreservedReattachLayoutOnly = false;
    }

    boolean onDetachedFromWindow(
            final LayoutManager<?> layoutManager,
            final AdapterViewManager adapterViewManager,
            final CollectionDetachedChildHost detachedHost) {
        final boolean preserveChildren =
                mRetainedInParentBoundCache && captureSnapshot(layoutManager, adapterViewManager);
        if (preserveChildren) {
            adapterViewManager.unregisterDataSetObserver(layoutManager);
            mPreservedInParentBoundCache = true;
            detachedHost.finishDetachedViews();
            detachedHost.cancelPendingDetachedCleanup();
        } else {
            clearState();
            layoutManager.destroy();
            detachedHost.finishDetachedViews();
            detachedHost.cancelPendingDetachedCleanup();
        }
        return preserveChildren;
    }

    void onAdapterSwap(final boolean preserveRecycledViews, final LayoutManager<?> layoutForReset) {
        clearPreAttachFlags();
        if (!mHost.isAttachedToWindow() && mPreservedInParentBoundCache && !preserveRecycledViews) {
            teardownPreservedParentBoundCache();
        } else {
            final boolean wasPreserved = mPreservedInParentBoundCache;
            clearState();
            if (wasPreserved && !mHost.isAttachedToWindow()) {
                layoutForReset.mDetached = true;
            }
        }
    }

    boolean shouldSkipOnMeasureForPreservedReattach(
            final int widthMeasureSpec,
            final int heightMeasureSpec,
            final int width,
            final int height) {
        if (mHost.mPassive || !mPreservedReattachLayoutOnly) return false;
        if (View.MeasureSpec.getMode(widthMeasureSpec) == View.MeasureSpec.EXACTLY
                && View.MeasureSpec.getMode(heightMeasureSpec) == View.MeasureSpec.EXACTLY
                && width == mCachedBoundWidth
                && height == mCachedBoundHeight
                && mHost.getPaddingLeft() == mCachedBoundPaddingLeft
                && mHost.getPaddingTop() == mCachedBoundPaddingTop
                && mHost.getPaddingRight() == mCachedBoundPaddingRight
                && mHost.getPaddingBottom() == mCachedBoundPaddingBottom
                && matchesCachedBoundEnvironment()
                && !hasChildLayoutRequested()) {
            return true;
        }
        mPreservedReattachLayoutOnly = false;
        return false;
    }

    int consumeOnLayoutReuseMode(final boolean changed, final int width, final int height) {
        final boolean attachAnimationOnly =
                !changed
                        && mAttachAnimationLayoutOnly
                        && width == mPreAttachWidth
                        && height == mPreAttachHeight
                        && mHost.getPaddingLeft() == mPreAttachPaddingLeft
                        && mHost.getPaddingTop() == mPreAttachPaddingTop
                        && mHost.getPaddingRight() == mPreAttachPaddingRight
                        && mHost.getPaddingBottom() == mPreAttachPaddingBottom
                        && matchesPreAttachEnvironment()
                        && !hasChildLayoutRequested();
        final boolean preservedSameSize =
                mPreservedReattachLayoutOnly
                        && width == mCachedBoundWidth
                        && height == mCachedBoundHeight
                        && mHost.getPaddingLeft() == mCachedBoundPaddingLeft
                        && mHost.getPaddingTop() == mCachedBoundPaddingTop
                        && mHost.getPaddingRight() == mCachedBoundPaddingRight
                        && mHost.getPaddingBottom() == mCachedBoundPaddingBottom
                        && matchesCachedBoundEnvironment()
                        && !hasChildLayoutRequested();
        mAttachAnimationLayoutOnly = false;
        mCleanPreAttachLayout = false;
        mPreservedReattachLayoutOnly = false;
        return (attachAnimationOnly ? 1 : 0) | (preservedSameSize ? 2 : 0);
    }

    void recordCleanPreAttachSnapshot(
            final int width,
            final int height,
            final LayoutManager<?> layoutManager,
            final AdapterViewManager recycler) {
        if (layoutManager == null
                || recycler == null
                || layoutManager.mCells.isEmpty()
                || layoutManager.mDetached
                || layoutManager.mRequests.hasPendingJump()
                || layoutManager.mRequests.hasPendingReveal()
                || layoutManager.mState.hasPendingRestore()
                || hasChildLayoutRequested()) {
            return;
        }
        final Resources resources = mHost.getResources();
        final Configuration config = resources == null ? null : resources.getConfiguration();
        mCleanPreAttachLayout = true;
        mPreAttachBindingGen = recycler.bindingGeneration();
        mPreAttachWidth = width;
        mPreAttachHeight = height;
        mPreAttachPaddingLeft = mHost.getPaddingLeft();
        mPreAttachPaddingTop = mHost.getPaddingTop();
        mPreAttachPaddingRight = mHost.getPaddingRight();
        mPreAttachPaddingBottom = mHost.getPaddingBottom();
        mPreAttachLayoutDirection = mHost.getLayoutDirection();
        mPreAttachFontScale = config == null ? 0f : config.fontScale;
        mPreAttachDensityDpi = config == null ? 0 : config.densityDpi;
        mPreAttachUiMode = config == null ? 0 : config.uiMode;
    }

    void onCachedDataSetInvalidated() {
        mCachedDataSetDirty = true;
        unregisterCachedDataSetObserver();
    }

    boolean hasChildLayoutRequested() {
        return hasDescendantLayoutRequested(mHost);
    }

    static boolean hasDescendantLayoutRequested(final ViewGroup parent) {
        final int count = parent.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = parent.getChildAt(index);
            if (child == null) {
                continue;
            }
            if (child.isLayoutRequested()) {
                return true;
            }
            if (child instanceof ViewGroup && hasDescendantLayoutRequested((ViewGroup) child)) {
                return true;
            }
        }
        return false;
    }

    private boolean canEnterParentBoundCache() {
        final AdapterViewInitializer<?> initializer = mHost.mAdapterViewInitializer;
        if (mHost.mPassive
                || mHost.getAdapter() == null
                || mHost.mCheckedItems != null
                || initializer == null
                || mHost.isLayoutRequested()
                || hasChildLayoutRequested()) {
            return false;
        }
        final LayoutManager<?> layoutManager = initializer.getLayoutManager();
        final AdapterViewManager manager = initializer.getAdapterViewManager();
        return layoutManager != null
                && manager != null
                && layoutManager.usesStandardCellLayout()
                && !layoutManager.mCells.isEmpty()
                && !layoutManager.mDetached
                && layoutManager.mMetrics.hasExactBreadth()
                && !layoutManager.mRequests.hasPendingJump()
                && !layoutManager.mRequests.hasPendingReveal()
                && !layoutManager.mState.hasPendingRestore()
                && manager.canPreserveDrawnChildrenInParentCache();
    }

    private boolean captureSnapshot(
            final LayoutManager<?> layoutManager, final AdapterViewManager manager) {
        final Adapter adapter = mHost.getAdapter();
        if (adapter == null || !canEnterParentBoundCache()) {
            return false;
        }
        final int adapterCount = adapter.getCount();
        final boolean hasStableIds = adapter.hasStableIds();
        final int viewportCount = manager.viewportCount();
        final int boundCount = manager.boundCount();
        final int totalCount = viewportCount + boundCount;
        if (totalCount > 0) {
            int[] positions = mCachedBoundPositions;
            int[] viewTypes = mCachedBoundViewTypes;
            long[] stableIds = mCachedBoundStableIds;
            if (positions == null
                    || positions.length < totalCount
                    || viewTypes == null
                    || viewTypes.length < totalCount
                    || stableIds == null
                    || stableIds.length < totalCount) {
                positions = new int[totalCount];
                viewTypes = new int[totalCount];
                stableIds = new long[totalCount];
                mCachedBoundPositions = positions;
                mCachedBoundViewTypes = viewTypes;
                mCachedBoundStableIds = stableIds;
            }
            int writeIndex = 0;
            for (int index = 0; index < viewportCount; index++) {
                final int position = manager.viewportPositionAt(index);
                if (position < 0
                        || position >= adapterCount
                        || manager.viewportHasStableIdAt(index) != hasStableIds) {
                    return false;
                }
                positions[writeIndex] = position;
                viewTypes[writeIndex] = manager.viewportViewTypeAt(index);
                stableIds[writeIndex] = hasStableIds ? manager.viewportStableIdAt(index) : 0L;
                writeIndex++;
            }
            for (int index = 0; index < boundCount; index++) {
                final int position = manager.boundPositionAt(index);
                if (position < 0
                        || position >= adapterCount
                        || manager.boundHasStableIdAt(index) != hasStableIds) {
                    return false;
                }
                positions[writeIndex] = position;
                viewTypes[writeIndex] = manager.boundViewTypeAt(index);
                stableIds[writeIndex] = hasStableIds ? manager.boundStableIdAt(index) : 0L;
                writeIndex++;
            }
        }
        final Resources resources = mHost.getResources();
        final Configuration config = resources == null ? null : resources.getConfiguration();
        mCachedBoundAdapter = adapter;
        mCachedBoundShelfBinding = mHost.mShelfBinding;
        mCachedBoundAdapterCount = adapterCount;
        mCachedBoundHasStableIds = hasStableIds;
        mCachedBoundEntryCount = totalCount;
        mCachedBoundWidth = mHost.getWidth();
        mCachedBoundHeight = mHost.getHeight();
        mCachedBoundPaddingLeft = mHost.getPaddingLeft();
        mCachedBoundPaddingTop = mHost.getPaddingTop();
        mCachedBoundPaddingRight = mHost.getPaddingRight();
        mCachedBoundPaddingBottom = mHost.getPaddingBottom();
        mCachedBoundLayoutDirection = mHost.getLayoutDirection();
        mCachedBoundFontScale = config == null ? 0f : config.fontScale;
        mCachedBoundDensityDpi = config == null ? 0 : config.densityDpi;
        mCachedBoundUiMode = config == null ? 0 : config.uiMode;
        mCachedDataSetDirty = false;
        unregisterCachedDataSetObserver();
        adapter.registerDataSetObserver(mObserver);
        mCachedObservedAdapter = adapter;
        return !layoutManager.mCells.isEmpty();
    }

    private boolean matchesCachedBoundEnvironment() {
        if (mHost.getLayoutDirection() != mCachedBoundLayoutDirection) {
            return false;
        }
        final Resources resources = mHost.getResources();
        final Configuration config = resources == null ? null : resources.getConfiguration();
        final float fontScale = config == null ? 0f : config.fontScale;
        final int densityDpi = config == null ? 0 : config.densityDpi;
        final int uiMode = config == null ? 0 : config.uiMode;
        return Float.compare(fontScale, mCachedBoundFontScale) == 0
                && densityDpi == mCachedBoundDensityDpi
                && uiMode == mCachedBoundUiMode;
    }

    private boolean matchesPreAttachEnvironment() {
        if (mHost.getLayoutDirection() != mPreAttachLayoutDirection) {
            return false;
        }
        final Resources resources = mHost.getResources();
        final Configuration config = resources == null ? null : resources.getConfiguration();
        final float fontScale = config == null ? 0f : config.fontScale;
        final int densityDpi = config == null ? 0 : config.densityDpi;
        final int uiMode = config == null ? 0 : config.uiMode;
        return Float.compare(fontScale, mPreAttachFontScale) == 0
                && densityDpi == mPreAttachDensityDpi
                && uiMode == mPreAttachUiMode;
    }

    private boolean validateSnapshot() {
        final Adapter adapter = mHost.getAdapter();
        if (!mPreservedInParentBoundCache
                || mCachedDataSetDirty
                || mHost.isLayoutRequested()
                || hasChildLayoutRequested()
                || !matchesCachedBoundEnvironment()
                || adapter == null
                || adapter != mCachedBoundAdapter
                || mHost.mCheckedItems != null
                || mHost.mShelfBinding != mCachedBoundShelfBinding) {
            return false;
        }
        final ShelfStateStore.Binding binding = mHost.mShelfBinding;
        if (binding != null && !binding.hasMatchingPreparedState()) {
            return false;
        }
        final int count = adapter.getCount();
        if (count != mCachedBoundAdapterCount
                || adapter.hasStableIds() != mCachedBoundHasStableIds) {
            return false;
        }
        final int entryCount = mCachedBoundEntryCount;
        if (entryCount > 0) {
            final int[] positions = mCachedBoundPositions;
            final int[] viewTypes = mCachedBoundViewTypes;
            final long[] stableIds = mCachedBoundStableIds;
            if (positions == null
                    || positions.length < entryCount
                    || viewTypes == null
                    || viewTypes.length < entryCount
                    || stableIds == null
                    || stableIds.length < entryCount) {
                return false;
            }
            for (int index = 0; index < entryCount; index++) {
                final int position = positions[index];
                if (position < 0 || position >= count) {
                    return false;
                }
                if (adapter.getItemViewType(position) != viewTypes[index]) {
                    return false;
                }
                if (mCachedBoundHasStableIds && adapter.getItemId(position) != stableIds[index]) {
                    return false;
                }
            }
        }
        return true;
    }

    private void unregisterCachedDataSetObserver() {
        final Adapter observed = mCachedObservedAdapter;
        mCachedObservedAdapter = null;
        if (observed != null) {
            observed.unregisterDataSetObserver(mObserver);
        }
    }

    private void clearState() {
        unregisterCachedDataSetObserver();
        mRetainedInParentBoundCache = false;
        mPreservedInParentBoundCache = false;
        mPreservedReattachLayoutOnly = false;
        mCachedBoundAdapter = null;
        mCachedBoundShelfBinding = null;
        mCachedBoundAdapterCount = 0;
        mCachedBoundHasStableIds = false;
        mCachedBoundEntryCount = 0;
        mCachedDataSetDirty = false;
    }

    private void teardownPreservedParentBoundCache() {
        final boolean wasPreserved = mPreservedInParentBoundCache;
        clearState();
        final AdapterViewInitializer<?> initializer = mHost.mAdapterViewInitializer;
        if (wasPreserved && !mHost.isAttachedToWindow() && initializer != null) {
            final LayoutManager<?> layoutManager = initializer.getLayoutManager();
            if (layoutManager != null) {
                layoutManager.destroy();
            }
            mHost.mDetachedHost.finishDetachedViews();
            mHost.mDetachedHost.cancelPendingDetachedCleanup();
        }
    }
}
