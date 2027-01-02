// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;

/**
 * Coordinates canvas drawing, extension overlay dispatch, and custom child drawing order for {@link
 * AbstractAdapterView}, pairing with {@link SpatialMotionHost} and {@link
 * CollectionMotionHitTestRouter}.
 */
final class CollectionMotionAndDrawHost {
    private final AbstractAdapterView<?, ?> mHost;
    final CollectionMotionHitTestRouter mHitTestRouter;
    final SpatialMotionHost mSpatialHost;
    private final Rect mPassiveSceneClipScratch = new Rect();
    private boolean mLayoutWantsDrawingOrder;

    CollectionMotionAndDrawHost(final AbstractAdapterView<?, ?> host) {
        mHost = host;
        mHitTestRouter = new CollectionMotionHitTestRouter(host, this);
        mSpatialHost = new SpatialMotionHost(host, mHitTestRouter);
    }

    void onDetachedFromWindow() {
        mHitTestRouter.onDetachedFromWindow();
        mSpatialHost.onDetachedFromWindow();
    }

    void onChildRemoved(final View view) {
        mHitTestRouter.onChildRemoved(view);
        mSpatialHost.onChildRemoved(view);
    }

    void setChildrenDrawingOrderEnabledForLayout(final boolean enabled) {
        mLayoutWantsDrawingOrder = enabled;
        updateChildrenDrawingOrderEnabled();
    }

    void updateChildrenDrawingOrderEnabled() {
        final boolean enabled = mLayoutWantsDrawingOrder || mSpatialHost.mHasMotionDrawOrder;
        if (mHost.isChildrenDrawingOrderEnabledInternal() != enabled) {
            mHost.setChildrenDrawingOrderEnabledInternal(enabled);
        }
    }

    int getChildDrawingOrder(final int childCount, final int drawingPosition) {
        if (drawingPosition < 0 || drawingPosition >= childCount) {
            return drawingPosition;
        }
        if (mSpatialHost.mHasMotionDrawOrder && mSpatialHost.mMotionChildCount == childCount) {
            final int mapped = mSpatialHost.mMotionDrawOrder[drawingPosition];
            if (mapped >= 0 && mapped < childCount) {
                return mapped;
            }
        }
        if (mHost.mAdapterViewInitializer == null) {
            return drawingPosition;
        }
        final LayoutManager<?> layoutManager = mHost.mAdapterViewInitializer.getLayoutManager();
        return layoutManager == null
                ? drawingPosition
                : layoutManager.getChildDrawingOrder(childCount, drawingPosition);
    }

    void dispatchDraw(final Canvas canvas) {
        final CollectionFramePipeline pipeline = mHost.mFramePipeline;
        final FlingLayerCache flingCache = pipeline.mTelemetry.flingLayerCache();
        if (flingCache != null) {
            flingCache.beginDispatchDraw();
        }
        try {
            final LayoutManager<?> layoutManager = mHost.mAdapterViewInitializer.getLayoutManager();
            final CellDivider cellDivider = mHost.mAdapterViewInitializer.getCellDivider();
            final boolean passive = mHost.mPassive;
            final float renderOffset = pipeline.totalRenderOffset();
            final boolean vertical = layoutManager.isVerticalScroll();
            final float dx = vertical ? 0f : renderOffset;
            final float dy = vertical ? renderOffset : 0f;
            final float pinnedDelta =
                    renderOffset != 0f
                            ? layoutManager.getPinnedHeadingVisualDelta(renderOffset)
                            : 0f;
            final int save = passive ? canvas.save() : 0;
            try {
                if (passive) {
                    layoutManager.mPassive.clipPassiveScene(canvas);
                }
                layoutManager.drawSectionDecorations(canvas, false, dx, dy, pinnedDelta);
                mHost.superDispatchDraw(canvas);
                if (renderOffset != 0f) {
                    if (cellDivider.hasDivider()) {
                        final int divSave = canvas.save();
                        try {
                            if (mHost.getClipToPadding() && Math.abs(renderOffset) > 0.5f) {
                                if (vertical) {
                                    canvas.clipRect(
                                            0,
                                            mHost.getPaddingTop(),
                                            mHost.getWidth(),
                                            mHost.getHeight() - mHost.getPaddingBottom());
                                } else {
                                    canvas.clipRect(
                                            mHost.getPaddingLeft(),
                                            0,
                                            mHost.getWidth() - mHost.getPaddingRight(),
                                            mHost.getHeight());
                                }
                            }
                            canvas.translate(dx, dy);
                            cellDivider.draw(canvas, layoutManager);
                        } finally {
                            canvas.restoreToCount(divSave);
                        }
                    }
                } else {
                    cellDivider.draw(canvas, layoutManager);
                }
                layoutManager.drawSectionDecorations(canvas, true, dx, dy, pinnedDelta);
                mHost.extensions().dispatchDrawOverlay(canvas);
            } finally {
                if (passive) canvas.restoreToCount(save);
            }
            if (!mHost.mPassive) mHost.edges().draw(canvas);
            pipeline.mTelemetry.onDrawFinishedForJumpVote();
        } finally {
            if (flingCache != null) {
                flingCache.endDispatchDraw();
            }
        }
    }

    boolean drawChild(final Canvas canvas, final View child, final long drawingTime) {
        int motionChildIndex = -1;
        if ((mSpatialHost.mHasMotionCulling || mSpatialHost.mHasMotionOverlay)
                && mSpatialHost.mMotionChildCount == mHost.getChildCount()) {
            final int childCount = mSpatialHost.mMotionChildCount;
            motionChildIndex = mHost.indexOfChild(child);
            if (mSpatialHost.isMotionCulledChildIndex(childCount, motionChildIndex)) {
                return false;
            }
        }
        final CollectionFramePipeline pipeline = mHost.mFramePipeline;
        final float renderOffset = pipeline.totalRenderOffset();
        final FlingLayerCache flingCache = pipeline.mTelemetry.flingLayerCache();
        if (motionChildIndex < 0 && renderOffset == 0f && flingCache == null) {
            return mHost.superDrawChild(canvas, child, drawingTime);
        }
        final boolean validIndex =
                motionChildIndex >= 0 && motionChildIndex < mSpatialHost.mMotionChildCount;
        final float dimAlpha = validIndex ? mSpatialHost.mMotionDimBuffer[motionChildIndex] : 0f;
        final float rawSpecular =
                validIndex ? mSpatialHost.mMotionSpecularBuffer[motionChildIndex] : 0f;
        final boolean suppressSpecular =
                rawSpecular > 0f
                        && pipeline.mTelemetry.currentThermalTier() == ThermalGovernor.Tier.SEVERE;
        final float specularIntensity = suppressSpecular ? 0f : rawSpecular;
        final boolean hasMotionOverlay = dimAlpha > 0f || specularIntensity > 0f;

        final LayoutManager<?> layoutManager = mHost.mAdapterViewInitializer.getLayoutManager();
        final boolean isPinnedHeading =
                layoutManager != null && child == layoutManager.getPinnedHeading();
        if (isPinnedHeading) {
            if (flingCache != null) {
                flingCache.discardChild(child);
            }
        } else if (!hasMotionOverlay
                && flingCache != null
                && flingCache.isActive()
                && canvas.isHardwareAccelerated()) {
            final boolean vertical = layoutManager != null && layoutManager.isVerticalScroll();
            final float dx = vertical ? 0f : renderOffset;
            final float dy = vertical ? renderOffset : 0f;
            if (flingCache.drawChildCached(canvas, child, dx, dy, mHost.getClipChildren())) {
                return false;
            }
        }
        if (renderOffset == 0f) {
            if (hasMotionOverlay) {
                return mHitTestRouter.drawChildWithMotionOverlay(
                        canvas, child, drawingTime, dimAlpha, specularIntensity);
            }
            return mHost.superDrawChild(canvas, child, drawingTime);
        }
        final float childOffset;
        if (isPinnedHeading) {
            childOffset = layoutManager.getPinnedHeadingVisualDelta(renderOffset);
            if (childOffset == 0f) {
                return mHost.superDrawChild(canvas, child, drawingTime);
            }
        } else {
            childOffset = renderOffset;
        }
        final int save = canvas.save();
        try {
            if (layoutManager != null && layoutManager.isVerticalScroll()) {
                canvas.translate(0f, childOffset);
            } else {
                canvas.translate(childOffset, 0f);
            }
            if (hasMotionOverlay) {
                return mHitTestRouter.drawChildWithMotionOverlay(
                        canvas, child, drawingTime, dimAlpha, specularIntensity);
            }
            return mHost.superDrawChild(canvas, child, drawingTime);
        } finally {
            canvas.restoreToCount(save);
        }
    }

    void drawPassivePlaneToCanvas(final Canvas canvas, final float offsetX, final float offsetY) {
        final LayoutManager<?> layoutManager = mHost.mAdapterViewInitializer.getLayoutManager();
        final CellDivider cellDivider = mHost.mAdapterViewInitializer.getCellDivider();
        final int save = canvas.save();
        try {
            canvas.translate(offsetX, offsetY);
            if (layoutManager.mPassive.resolvePassiveSceneClip(mPassiveSceneClipScratch)) {
                canvas.clipRect(mPassiveSceneClipScratch);
            }
            layoutManager.drawSectionDecorations(canvas, false, 0f, 0f, 0f);
            final int childCount = mHost.getChildCount();
            final boolean clipChildren = mHost.getClipChildren();
            for (int drawingPosition = 0; drawingPosition < childCount; drawingPosition++) {
                final View child = mHitTestRouter.childInDrawingOrder(childCount, drawingPosition);
                if (child == null || child.getVisibility() != View.VISIBLE) {
                    continue;
                }
                final int childSave = canvas.save();
                try {
                    canvas.translate(child.getLeft(), child.getTop());
                    if (clipChildren) {
                        canvas.clipRect(0, 0, child.getWidth(), child.getHeight());
                    }
                    final int scrollX = child.getScrollX();
                    final int scrollY = child.getScrollY();
                    if (scrollX != 0 || scrollY != 0) {
                        canvas.translate(-scrollX, -scrollY);
                    }
                    child.draw(canvas);
                } finally {
                    canvas.restoreToCount(childSave);
                }
            }
            cellDivider.draw(canvas, layoutManager);
            layoutManager.drawSectionDecorations(canvas, true, 0f, 0f, 0f);
        } finally {
            canvas.restoreToCount(save);
        }
    }
}
