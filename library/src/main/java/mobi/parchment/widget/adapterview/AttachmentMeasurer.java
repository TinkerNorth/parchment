// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;

/**
 * Layer-3 deferred RTL row and pattern-tile measurement coordinator implementing {@link
 * DeferredMeasurementHook}.
 *
 * <p>Replaces the legacy {@code RowMeasurement} and {@code PatternTileBridge} attachment bridges
 * without downcasting the host to {@link AbstractAdapterView} or switching on concrete layout
 * manager classes.
 */
final class AttachmentMeasurer implements DeferredMeasurementHook {
    private final LayoutHostPort mHost;
    private final ViewGroup mViewGroup;
    private final LayoutManager<?> mLayout;
    private final AdapterViewManager mViews;
    private final boolean mInterceptGetView;
    private int mIndex = -1;
    private long mMinimum;
    private boolean mResolving;
    private boolean mPending;
    private ViewGroup mMeasuringTileHost;
    private ViewGroup mPendingTileHost;

    AttachmentMeasurer(
            final LayoutHostPort host,
            final LayoutManager<?> layout,
            final boolean interceptGetView) {
        mHost = host;
        mViewGroup = host.asViewGroup();
        mLayout = layout;
        mViews = layout.getAdapterViewManager();
        mInterceptGetView = interceptGetView;
    }

    boolean isMultiViewCellLayout() {
        return mLayout.usesMultiViewCells();
    }

    @Override
    public boolean interceptsGetView() {
        return mInterceptGetView;
    }

    @Override
    public boolean needsDirection(final View row) {
        return (mViewGroup.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                        || row.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL)
                && !row.canResolveLayoutDirection();
    }

    @Override
    public boolean needsPassiveProbe(final View row) {
        return mInterceptGetView
                && row.getParent() == null
                && !row.isAttachedToWindow()
                && mLayout.isPassive()
                && needsDirection(row);
    }

    void admit(final int index, final long minimum) {
        mIndex = index;
        mMinimum = minimum;
    }

    void endAdmission() {
        mIndex = -1;
    }

    @Override
    public boolean coalesceLayoutRequest() {
        if (mMeasuringTileHost != null) {
            mPendingTileHost = mMeasuringTileHost;
            return true;
        }
        if (!mResolving) return false;
        mPending = true;
        return true;
    }

    @Override
    public boolean handlesHost(final ViewGroup host) {
        return mInterceptGetView && host == mViewGroup;
    }

    @Override
    public View obtainDeferred(
            final int position, final int widthMeasureSpec, final int heightMeasureSpec) {
        return obtain(position, widthMeasureSpec, heightMeasureSpec);
    }

    @Override
    public void measurePassiveProbe(
            final AdapterViewManager.Entry entry,
            final int widthMeasureSpec,
            final int heightMeasureSpec) {
        measureProbe(entry, widthMeasureSpec, heightMeasureSpec, true);
    }

    @Override
    public void finishLayoutPass() {
        finishTilePass();
        finishPass();
    }

    void finishPass() {
        if (!mPending) return;
        mPending = false;
        if (mViewGroup.isLayoutRequested()) return;
        for (int index = 0; index < mViewGroup.getChildCount(); index++) {
            if (mViewGroup.getChildAt(index).isLayoutRequested()) {
                mViewGroup.requestLayout();
                return;
            }
        }
    }

    private void finishTilePass() {
        if (mViews.isInLayoutPass() || mPendingTileHost == null) return;
        final ViewGroup host = mPendingTileHost;
        mPendingTileHost = null;
        if (host.isLayoutRequested()) return;
        for (int index = 0; index < host.getChildCount(); index++) {
            if (host.getChildAt(index).isLayoutRequested()) {
                host.requestLayout();
                return;
            }
        }
    }

    View obtain(final int position, final int width, final int height) {
        final int index = mIndex;
        final long minimum = mMinimum;
        endAdmission();
        final boolean multiView = mLayout.usesMultiViewCells();
        try {
            return obtain(position, width, height, index, minimum, multiView);
        } finally {
            if (multiView && index >= 0) admit(index, minimum);
        }
    }

    private View obtain(
            final int position,
            final int width,
            final int height,
            final int index,
            final long minimum,
            final boolean multiView) {
        final int generation = mLayout.bindingGeneration();
        final int clears = mLayout.passiveClearCount();
        final int direction = mViewGroup.getLayoutDirection();
        final View row = mViews.getView(mViewGroup, position, width, height, true);
        if (!needsDirection(row)
                && direction == mViewGroup.getLayoutDirection()
                && clears == mLayout.passiveClearCount()) {
            return row;
        }
        final AdapterViewManager.Entry entry = mViews.beginRowMeasurement(row);
        final boolean previous = mResolving;
        mResolving = false;
        boolean complete = false;
        try {
            checkBinding(generation, direction);
            if (clears != mLayout.passiveClearCount()) {
                throw new AdapterViewManager.StaleSceneBinding();
            }
            if (row.isAttachedToWindow() && row.getLayoutDirection() != direction) {
                mHost.finishDetachedView(row);
                checkBinding(generation, direction);
            }
            final boolean rtl = direction == View.LAYOUT_DIRECTION_RTL;
            final boolean alreadyMeasured =
                    entry.mMeasured
                            && entry.mWidthSpec == width
                            && entry.mHeightSpec == height
                            && entry.mMeasuredRtl == rtl
                            && !row.isLayoutRequested();
            final boolean probe = index < 0 || minimum > 0;
            final boolean probed = probe && !alreadyMeasured;
            if (probed) {
                measureProbe(entry, width, height, false);
                checkBinding(generation, direction);
                if (clears != mLayout.passiveClearCount()) {
                    throw new AdapterViewManager.StaleSceneBinding();
                }
            }
            if (!multiView && index >= 0 && (!probe || mLayout.getViewSize(row) >= minimum)) {
                mLayout.prepareNestedCollectionViewForReattach(row);
                checkBinding(generation, direction);
                mLayout.attachViewportView(row, position, index);
                checkBinding(generation, direction);
                if (alreadyMeasured
                        && row.isLayoutDirectionResolved()
                        && !row.isLayoutRequested()) {
                    complete = true;
                    return row;
                }
                // Attachment can change padding even when the measured direction still matches.
                // Resolve inherited direction on the mounted row so callbacks can request layout.
                if (entry.mMeasured && row.isLayoutRequested()) {
                    // A prefetch can cover its own request, never a later one from attachment.
                    entry.mPrefetchMeasured = false;
                    measureAttachedProbe(row, width, height, true);
                } else {
                    measureEntering(row, width, height, false);
                }
                checkBinding(generation, direction);
            }
            complete = true;
            return row;
        } finally {
            mResolving = previous;
            try {
                if (!complete) mLayout.releaseSupersededViewportView(row);
            } finally {
                mViews.endRowMeasurement(entry);
            }
        }
    }

    void attachGridMember(
            final View view,
            final int position,
            final int index,
            final boolean probe,
            final boolean retained) {
        final int generation = mLayout.bindingGeneration();
        final int clears = mLayout.passiveClearCount();
        final int direction = mViewGroup.getLayoutDirection();
        final boolean inherited = needsDirection(view);
        final AdapterViewManager.Entry entry = mViews.beginRowMeasurement(view);
        try {
            final int nested = mLayout.prepareNestedCollectionViewForReattach(view);
            checkViewport(generation, clears, direction);
            mLayout.attachViewportView(view, position, index);
            checkViewport(generation, clears, direction);
            final int width = mLayout.prefetchWidthMeasureSpec(position);
            final int height = mLayout.prefetchHeightMeasureSpec(position);
            final boolean resolve =
                    inherited
                            || (direction == View.LAYOUT_DIRECTION_RTL
                                    && !view.isLayoutDirectionResolved());
            if (retained && resolve) {
                measureAttachedProbe(view, width, height, true);
            } else {
                measureEntering(view, width, height, probe && resolve);
            }
            if (nested != LayoutManager.REATTACH_NONE && view.isLayoutRequested()) {
                checkViewport(generation, clears, direction);
                mViews.measureView(view, width, height);
            }
        } finally {
            mViews.endRowMeasurement(entry);
        }
        checkViewport(generation, clears, direction);
    }

    private void measureEntering(
            final View row, final int width, final int height, final boolean probe) {
        if (probe) {
            measureAttachedProbe(row, width, height, false);
            return;
        }
        final boolean previous = mResolving;
        mResolving = !row.isLayoutDirectionResolved();
        try {
            mViews.measureAfterAttachment(row, width, height);
        } finally {
            mResolving = previous;
        }
    }

    void measureAttachedProbe(
            final View row, final int width, final int height, final boolean retained) {
        final boolean previous = mResolving;
        mResolving = !row.isLayoutDirectionResolved();
        try {
            if (retained) {
                row.forceLayout();
                mViews.measureView(row, width, height);
                return;
            }
            if (mResolving) {
                final int generation = mLayout.bindingGeneration();
                final int clears = mLayout.passiveClearCount();
                final int direction = mViewGroup.getLayoutDirection();
                try {
                    row.setLayoutDirection(direction);
                } finally {
                    row.setLayoutDirection(View.LAYOUT_DIRECTION_INHERIT);
                }
                checkBinding(generation, direction);
                if (clears != mLayout.passiveClearCount()) return;
            }
            if (row.isLayoutDirectionResolved()
                    && !row.isLayoutRequested()
                    && mViews.isMeasuredFor(row, width, height)) {
                return;
            }
            mViews.measureAfterAttachment(row, width, height);
        } finally {
            mResolving = previous;
        }
    }

    void measureProbe(
            final AdapterViewManager.Entry entry,
            final int width,
            final int height,
            final boolean retained) {
        final View row = entry.mView;
        final boolean temporary = !row.isAttachedToWindow();
        final int generation = mLayout.bindingGeneration();
        final int direction = mViewGroup.getLayoutDirection();
        final int clears = mLayout.passiveClearCount();
        try {
            if (temporary) {
                row.setLayoutDirection(direction);
                checkBinding(generation, direction);
            }
            if (clears != mLayout.passiveClearCount()) return;
            if (retained) mViews.measureEntry(entry, width, height);
            else mViews.measureAfterAttachment(row, width, height);
        } finally {
            if (temporary && row.getLayoutDirection() == direction) {
                row.setLayoutDirection(View.LAYOUT_DIRECTION_INHERIT);
            }
        }
        if (retained) checkBinding(generation, direction);
    }

    static View bindOverlappingTile(
            final AdapterViewManager views,
            final ViewGroup host,
            final int position,
            final int widthSpec,
            final int heightSpec) {
        views.beginSceneBindings();
        try {
            if (views.tracksLayoutDirection()
                    && host.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) {
                return views.getView(host, position, widthSpec, heightSpec, true);
            }
            return views.getView(host, position, widthSpec, heightSpec);
        } catch (final AdapterViewManager.StaleSceneBinding changed) {
            return null;
        } finally {
            views.endSceneBindings();
        }
    }

    void measureOverlappingTile(
            final ViewGroup host, final View view, final int width, final int height) {
        measureTile(
                host,
                view,
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
    }

    void measureTile(final ViewGroup host, final View view, final int width, final int height) {
        final ViewGroup previous = mMeasuringTileHost;
        mMeasuringTileHost =
                mViews.isInLayoutPass() && !view.isLayoutDirectionResolved() ? host : null;
        try {
            mViews.measureAfterAttachment(view, width, height);
        } finally {
            mMeasuringTileHost = previous;
        }
    }

    static View attachPatternTile(
            final LayoutManager<?> layout,
            final int position,
            final int index,
            final int widthSpec,
            final int heightSpec,
            final int generation,
            final int clearCount) {
        final AdapterViewManager views = layout.getAdapterViewManager();
        final ViewGroup host = layout.mViewGroup;
        final boolean tracksDirection = views.tracksLayoutDirection();
        final View view = bindOverlappingTile(views, host, position, widthSpec, heightSpec);
        if (view == null) return null;
        if (layout.isViewportPassValid(generation, clearCount)) {
            layout.attachViewportView(view, position, index);
        }
        if (tracksDirection && layout.isViewportPassValid(generation, clearCount)) {
            final AttachmentMeasurer measurer = layout.attachmentMeasurer();
            if (measurer != null) {
                measurer.measureTile(host, view, widthSpec, heightSpec);
            } else {
                views.measureAfterAttachment(view, widthSpec, heightSpec);
            }
        }
        if (layout.isViewportPassValid(generation, clearCount)) return view;
        layout.releaseSupersededViewportView(view);
        return null;
    }

    private void checkViewport(final int generation, final int clears, final int direction) {
        if (!mLayout.isViewportPassValid(generation, clears)) {
            throw new AdapterViewManager.StaleSceneBinding();
        }
        checkDirection(direction);
    }

    private void checkBinding(final int generation, final int direction) {
        if (generation != mLayout.bindingGeneration()) {
            throw new AdapterViewManager.StaleSceneBinding();
        }
        checkDirection(direction);
    }

    private void checkDirection(final int direction) {
        if (direction != mViewGroup.getLayoutDirection()) {
            if (mLayout.isPassive()) {
                mLayout.reconfigureSceneGeometry();
                mHost.clearScene();
            }
            mLayout.postRequestLayout();
            throw new AdapterViewManager.StaleSceneBinding();
        }
    }
}
