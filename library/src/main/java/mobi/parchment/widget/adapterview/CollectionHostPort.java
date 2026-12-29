// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.Adapter;

/**
 * Layer-4 adapter exposing {@link AbstractAdapterView} capabilities through {@link LayoutHostPort},
 * {@link ChildOffsetObserver}, and {@link ChildCacheLifecycleHook} without adding interfaces to
 * {@link AbstractAdapterView}'s public generic class signature.
 */
final class CollectionHostPort
        implements LayoutHostPort, ChildOffsetObserver, ChildCacheLifecycleHook {
    private final AbstractAdapterView<?, ?> mHost;
    private boolean mHasHostPreviewScale;
    private float mSavedHostScaleX = 1f;
    private float mSavedHostScaleY = 1f;
    private boolean mSavedHostPivotSet;
    private float mSavedHostPivotX;
    private float mSavedHostPivotY;

    CollectionHostPort(final AbstractAdapterView<?, ?> host) {
        mHost = host;
    }

    void setHostPreviewScale(final float scale, final float pivotX, final float pivotY) {
        if (!mHasHostPreviewScale) {
            mHasHostPreviewScale = true;
            mSavedHostScaleX = mHost.getScaleX();
            mSavedHostScaleY = mHost.getScaleY();
            mSavedHostPivotSet =
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P
                            && ItemMotionPose.Api28Pivot.isPivotSet(mHost);
            mSavedHostPivotX = mHost.getPivotX();
            mSavedHostPivotY = mHost.getPivotY();
        }
        if (Float.compare(mHost.getPivotX(), pivotX) != 0) {
            mHost.setPivotX(pivotX);
        }
        if (Float.compare(mHost.getPivotY(), pivotY) != 0) {
            mHost.setPivotY(pivotY);
        }
        final float targetX = mSavedHostScaleX * scale;
        final float targetY = mSavedHostScaleY * scale;
        if (Float.compare(mHost.getScaleX(), targetX) != 0) {
            mHost.setScaleX(targetX);
        }
        if (Float.compare(mHost.getScaleY(), targetY) != 0) {
            mHost.setScaleY(targetY);
        }
    }

    void clearHostPreviewScale() {
        if (!mHasHostPreviewScale) {
            return;
        }
        mHasHostPreviewScale = false;
        if (Float.compare(mHost.getScaleX(), mSavedHostScaleX) != 0) {
            mHost.setScaleX(mSavedHostScaleX);
        }
        if (Float.compare(mHost.getScaleY(), mSavedHostScaleY) != 0) {
            mHost.setScaleY(mSavedHostScaleY);
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P
                && !mSavedHostPivotSet) {
            if (ItemMotionPose.Api28Pivot.isPivotSet(mHost)) {
                ItemMotionPose.Api28Pivot.resetPivot(mHost);
            }
            return;
        }
        if (Float.compare(mHost.getPivotX(), mSavedHostPivotX) != 0) {
            mHost.setPivotX(mSavedHostPivotX);
        }
        if (Float.compare(mHost.getPivotY(), mSavedHostPivotY) != 0) {
            mHost.setPivotY(mSavedHostPivotY);
        }
    }

    @Override
    public boolean isInCollectionLayoutPass() {
        return mHost.isInCollectionLayoutPass();
    }

    @Override
    public void invalidatePassiveScene(final boolean force, final boolean moved) {
        mHost.invalidatePassiveScene(force, moved);
    }

    @Override
    public void sceneDataChanged() {
        mHost.sceneDataChanged();
    }

    @Override
    public void cancelForGridReflow() {
        mHost.cancelForGridReflow();
    }

    @Override
    public void setChildrenDrawingOrderEnabledForLayout(final boolean enabled) {
        mHost.setChildrenDrawingOrderEnabledForLayout(enabled);
    }

    @Override
    public boolean supportsCustomDrawingOrder() {
        return true;
    }

    @Override
    public int prepareForParentReattach() {
        return mHost.prepareForParentReattach();
    }

    @Override
    public Adapter getHostAdapter() {
        return mHost.getAdapter();
    }

    @Override
    public boolean canRestoreShelfFocus() {
        return mHost.canRestoreShelfFocus();
    }

    @Override
    public boolean isBoundShelf() {
        return mHost.shelfBinding() != null;
    }

    @Override
    public void notifyShelfFocused() {
        final ShelfStateStore.Binding binding = mHost.shelfBinding();
        if (binding != null) {
            binding.store().focused(mHost);
        }
    }

    @Override
    public boolean isItemEnabled(final View child) {
        return mHost.isItemEnabled(child);
    }

    @Override
    public boolean isItemEnabled(final View child, final int position) {
        return mHost.isItemEnabled(child, position);
    }

    @Override
    public void detachViewForLayout(final View child, final int removalReason) {
        mHost.detachedHost().detachViewForLayout(child, removalReason);
    }

    @Override
    public void finishDetachedViews() {
        mHost.finishDetachedViews();
    }

    @Override
    public void finishDetachedView(final View child) {
        mHost.finishDetachedView(child);
    }

    @Override
    public void requestLayoutForCollection() {
        mHost.requestLayoutForCollection();
    }

    @Override
    public void scrollForInput(final int delta) {
        mHost.scrollForInput(delta);
    }

    @Override
    public float subpixelOffset() {
        return mHost.subpixelOffset();
    }

    @Override
    public boolean hasSceneHost() {
        return mHost.hasSceneHost();
    }

    @Override
    public void clearScene() {
        mHost.clearScene();
    }

    @Override
    public void onFlingStarted(final float launchVelocityPxPerSec) {
        mHost.onFlingStarted(launchVelocityPxPerSec);
    }

    @Override
    public int[] acquireHitTestOrder(final int childCount) {
        return mHost.acquireHitTestOrder(childCount);
    }

    @Override
    public View childAtOrderedIndex(final int effectiveCount, final int orderedIndex) {
        return mHost.childAtOrderedIndex(effectiveCount, orderedIndex);
    }

    @Override
    public void releaseHitTestOrder(final int[] order) {
        mHost.releaseHitTestOrder(order);
    }

    @Override
    public boolean isUserActivelyScrolling() {
        final AdapterViewInitializer<?> init = mHost.mAdapterViewInitializer;
        final boolean fingerDown = init != null && init.getChildTouchListener().isAFingerDown();
        return mHost.mTouchCoordinator.isPointerDown()
                || fingerDown
                || mHost.currentScrollState() != ScrollState.idle;
    }

    @Override
    public boolean canHostScrollInDirection(final int direction) {
        return mHost.canScrollInDirection(direction);
    }

    @Override
    public boolean hasHostNestedScrollingParent() {
        return mHost.hasNestedScrollingParent();
    }

    @Override
    public boolean requestHostFocus() {
        return mHost.requestFocus();
    }

    @Override
    public View findEnclosingLayoutPassHostView() {
        for (ViewParent parent = mHost.getParent();
                parent instanceof View;
                parent = parent.getParent()) {
            final AbstractAdapterView<?, ?> host =
                    AbstractAdapterView.asAdapterViewFromParent(parent);
            if (host != null && host.isInCollectionLayoutPass()) {
                return host;
            }
        }
        return null;
    }

    @Override
    public int prepareNestedCollectionsForReattach(final View root) {
        return ParentBoundCachePreserver.prepareNestedCollectionsForReattach(root);
    }

    @Override
    public LayoutHostPort findBoundNestedShelf(final View row, final View descendant) {
        for (ViewParent parent = descendant == null ? null : descendant.getParent();
                parent != null && parent != row && parent != mHost;
                parent = parent.getParent()) {
            final AbstractAdapterView<?, ?> nested =
                    AbstractAdapterView.asAdapterViewFromParent(parent);
            if (nested != null && nested.shelfBinding() != null) {
                return nested.hostPort();
            }
        }
        return null;
    }

    @Override
    public LayoutHostPort findFirstBoundNestedShelf(final View root) {
        return findFirstBoundNestedShelfRecursive(root, mHost);
    }

    @Override
    public ViewGroup asViewGroup() {
        return mHost;
    }

    @Override
    public View beginChildOffset(final View child) {
        return mHost.beginChildOffset(child);
    }

    @Override
    public void endChildOffset(final View previousOffsetChild) {
        mHost.endChildOffset(previousOffsetChild);
    }

    @Override
    public void onEnterParentBoundCache(final View view) {
        ParentBoundCachePreserver.enterParentBoundCache(view);
    }

    @Override
    public void onClearRetainedInParentBoundCache(final View view) {
        ParentBoundCachePreserver.clearRetainedInParentBoundCache(view);
    }

    @Override
    public void onTeardownParentBoundCache(final View view) {
        ParentBoundCachePreserver.teardownParentBoundCache(view);
    }

    @Override
    public void onFinalizeDetached(final View view) {
        mHost.finishDetachedView(view);
    }

    @Override
    public void onRemoveOrphanedChild(final View view) {
        if (view != null && view.getParent() == mHost) {
            mHost.removeViewInAdapterView(view);
        }
    }

    @Override
    public Context hostContext() {
        return mHost.getContext();
    }

    @Override
    public int hostLayoutDirection() {
        return mHost.getLayoutDirection();
    }

    private static LayoutHostPort findFirstBoundNestedShelfRecursive(
            final View view, final View exclude) {
        if (view == null) return null;
        final AbstractAdapterView<?, ?> nested = AbstractAdapterView.asAdapterViewFromView(view);
        if (nested != null && nested != exclude && nested.shelfBinding() != null) {
            return nested.hostPort();
        }
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            for (int i = 0, count = group.getChildCount(); i < count; i++) {
                final LayoutHostPort found =
                        findFirstBoundNestedShelfRecursive(group.getChildAt(i), exclude);
                if (found != null) return found;
            }
        }
        return null;
    }

    static TileExposureSubscription.Source exposureSource(final AbstractAdapterView<?, ?> host) {
        return new NativeExposure(host);
    }

    static MediaForecastSubscription.Source mediaSource(final AbstractAdapterView<?, ?> host) {
        return new NativeMedia(host);
    }

    private static final class NativeExposure implements TileExposureSubscription.Source {
        private final AbstractAdapterView<?, ?> mHost;

        NativeExposure(final AbstractAdapterView<?, ?> host) {
            mHost = host;
        }

        @Override
        public Object adapter() {
            return mHost.mPassive ? null : mHost.getAdapter();
        }

        @Override
        public long revision() {
            return mHost.sceneLayout().bindingGeneration();
        }

        @Override
        public boolean ready() {
            return !mHost.mPassive && !mHost.isLayoutRequested() && mHost.isLaidOut();
        }

        @Override
        public View pinned() {
            return mHost.sceneLayout().getPinnedHeading();
        }

        @Override
        public int position(final View child) {
            return mHost.mAdapterViewInitializer.getAdapterViewManager().boundPosition(child);
        }

        @Override
        public Long stableId(final View child) {
            return mHost.mAdapterViewInitializer.getAdapterViewManager().recordedId(child);
        }

        @Override
        public boolean supportsPrimitiveStableIds() {
            return true;
        }

        @Override
        public boolean hasStableIds() {
            return mHost.mAdapterViewInitializer.getAdapterViewManager().hasStableIds();
        }

        @Override
        public boolean hasStableId(final View child) {
            return mHost.mAdapterViewInitializer.getAdapterViewManager().hasRecordedId(child);
        }

        @Override
        public long stableIdValue(final View child) {
            return mHost.mAdapterViewInitializer.getAdapterViewManager().recordedIdValue(child);
        }

        @Override
        public View content(final View child) {
            return mHost.adapterContent(child);
        }

        @Override
        public void release() {}
    }

    private static final class NativeMedia
            implements MediaForecastSubscription.Source, OnScrollListener {
        private final AbstractAdapterView<?, ?> mHost;
        private MediaForecastSubscription mObservation;

        NativeMedia(final AbstractAdapterView<?, ?> host) {
            mHost = host;
        }

        @Override
        public void start(final MediaForecastSubscription observation) {
            mObservation = observation;
            mHost.addOnScrollListener(this);
        }

        @Override
        public void stop() {
            mHost.removeOnScrollListener(this);
            mObservation = null;
        }

        @Override
        public Object adapter() {
            return mHost.getAdapter();
        }

        @Override
        public boolean collect(final int direction, final MediaForecastSubscription sink) {
            final Adapter adapter = mHost.getAdapter();
            return adapter != null
                    && !mHost.mPassive
                    && !mHost.isLayoutRequested()
                    && mHost.sceneLayout().collectUpcomingMedia(direction, adapter, sink);
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int delta) {
            mObservation.changed(-Integer.signum(delta));
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {}
    }
}
