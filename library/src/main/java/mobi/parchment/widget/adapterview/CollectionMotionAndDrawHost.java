// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;

/**
 * Coordinates per-item visual motion policies, 3D spatial draw ordering, and canvas drawing for
 * {@link AbstractAdapterView}, delegating hit-test/culling routing to {@link
 * CollectionMotionHitTestRouter} and overlay rendering to {@link CollectionMotionOverlayRenderer}.
 */
final class CollectionMotionAndDrawHost {
    private static final int[] EMPTY_INT_ARRAY = new int[0];
    private static final float[] EMPTY_FLOAT_ARRAY = new float[0];
    private static final boolean[] EMPTY_BOOLEAN_ARRAY = new boolean[0];

    private final AbstractAdapterView<?, ?> mHost;
    private final CollectionMotionHitTestRouter mHitTestRouter;
    private final CollectionMotionOverlayRenderer mOverlayRenderer;
    private final MotionTransform3D mMotionScratch = new MotionTransform3D();
    private final Rect mPassiveSceneClipScratch = new Rect();

    private ItemMotionPolicy mItemMotionPolicy;
    private ParallaxMotionPreference mItemMotionPreference;
    private View mLastSkippedPinnedHeading;
    private boolean mHasAppliedItemMotion;
    private int[] mMotionDrawOrder = EMPTY_INT_ARRAY;
    private float[] mMotionZBuffer = EMPTY_FLOAT_ARRAY;
    private float[] mMotionDimBuffer = EMPTY_FLOAT_ARRAY;
    private float[] mMotionSpecularBuffer = EMPTY_FLOAT_ARRAY;
    private boolean[] mMotionCulledBuffer = EMPTY_BOOLEAN_ARRAY;
    private int mMotionChildCount;
    private boolean mLayoutWantsDrawingOrder;
    private boolean mHasMotionDrawOrder;
    private boolean mHasMotionOverlay;
    private boolean mHasMotionCulling;

    CollectionMotionAndDrawHost(final AbstractAdapterView<?, ?> host) {
        mHost = host;
        mHitTestRouter = new CollectionMotionHitTestRouter(host, this);
        mOverlayRenderer = new CollectionMotionOverlayRenderer(host);
    }

    void setItemMotionPolicy(@Nullable final ItemMotionPolicy policy) {
        if (mItemMotionPolicy == policy) {
            return;
        }
        final ItemMotionPolicy previous = mItemMotionPolicy;
        if (previous != null) {
            resetAllItemMotion(previous);
        }
        mItemMotionPolicy = policy;
        if (policy == null) {
            if (mItemMotionPreference != null) {
                if (mHost.isAttachedToWindow()) {
                    mItemMotionPreference.stop();
                }
                mItemMotionPreference = null;
            }
            mHost.invalidate();
            return;
        }
        if (mItemMotionPreference == null) {
            mItemMotionPreference = new ParallaxMotionPreference(mHost);
            if (mHost.isAttachedToWindow()) {
                mItemMotionPreference.observe();
            }
        } else {
            mItemMotionPreference.onChange(false);
        }
        mHost.framePipeline().setSubpixelOffset(0f);
        mHost.framePipeline().clearDragPredictionAndInvalidateIfNeeded();
        applyItemMotionPolicyIfNeeded();
        mHost.invalidate();
    }

    @Nullable
    ItemMotionPolicy getItemMotionPolicy() {
        return mItemMotionPolicy;
    }

    boolean hasSpatialMotionPolicy() {
        return mItemMotionPolicy instanceof SpatialMotionPolicy;
    }

    boolean hasMotionCulling() {
        return mHasMotionCulling;
    }

    boolean isMotionCulledChildIndex(final int childCount, final int childIndex) {
        return mHasMotionCulling
                && mMotionChildCount == childCount
                && childIndex >= 0
                && childIndex < mMotionChildCount
                && mMotionCulledBuffer[childIndex];
    }

    boolean needsParentRedrawForMotion() {
        return (mItemMotionPolicy instanceof SpatialMotionPolicy)
                || mHasMotionDrawOrder
                || mHasMotionOverlay
                || mHasMotionCulling;
    }

    void refreshItemMotion() {
        if (mItemMotionPolicy == null) {
            return;
        }
        if (mItemMotionPreference != null) {
            mItemMotionPreference.onChange(false);
        }
        applyItemMotionPolicyIfNeeded();
        mHost.invalidate();
    }

    void onItemTransitionsEnded() {
        if (mItemMotionPolicy != null && mHost.isAttachedToWindow()) {
            applyItemMotionPolicyIfNeeded();
            mHost.invalidate();
        }
    }

    void onAttachedToWindow() {
        if (mItemMotionPolicy != null && mItemMotionPreference != null) {
            mItemMotionPreference.observe();
        }
    }

    void applyAfterAttachIfNeeded() {
        if (mItemMotionPolicy != null && mHost.getChildCount() > 0) {
            applyItemMotionPolicyIfNeeded();
            mHost.invalidate();
        }
    }

    void onDetachedFromWindow() {
        mHitTestRouter.onDetachedFromWindow();
        if (mItemMotionPreference != null) {
            mItemMotionPreference.stop();
        }
        if (mItemMotionPolicy != null) {
            resetAllItemMotion(mItemMotionPolicy);
        }
        mLastSkippedPinnedHeading = null;
        mHasAppliedItemMotion = false;
    }

    void clearSkippedPinnedHeadingIfMatches(final View view) {
        if (mLastSkippedPinnedHeading == view) {
            mLastSkippedPinnedHeading = null;
        }
    }

    void onChildRemoved(final View view) {
        mMotionChildCount = 0;
        mHitTestRouter.onChildRemoved(view);
        if (mItemMotionPolicy != null) {
            mItemMotionPolicy.reset(view);
        }
    }

    void setChildrenDrawingOrderEnabledForLayout(final boolean enabled) {
        mLayoutWantsDrawingOrder = enabled;
        updateChildrenDrawingOrderEnabled();
    }

    int getChildDrawingOrder(final int childCount, final int drawingPosition) {
        if (drawingPosition < 0 || drawingPosition >= childCount) {
            return drawingPosition;
        }
        if (mHasMotionDrawOrder && mMotionChildCount == childCount) {
            final int mapped = mMotionDrawOrder[drawingPosition];
            if (mapped >= 0 && mapped < childCount) {
                return mapped;
            }
        }
        if (mHost.mAdapterViewInitializer == null) {
            return drawingPosition;
        }
        final LayoutManager<?> layoutManager = mHost.mAdapterViewInitializer.getLayoutManager();
        if (layoutManager == null) {
            return drawingPosition;
        }
        return layoutManager.getChildDrawingOrder(childCount, drawingPosition);
    }

    int[] acquireHitTestOrder(final int childCount) {
        return mHitTestRouter.acquireHitTestOrder(childCount);
    }

    void releaseHitTestOrder(@NonNull final int[] order) {
        mHitTestRouter.releaseHitTestOrder(order);
    }

    @Nullable
    View childAtOrderedIndex(final int childCount, final int childIndex) {
        return mHitTestRouter.childAtOrderedIndex(childCount, childIndex);
    }

    View childInDrawingOrder(final int childCount, final int drawingPosition) {
        return mHitTestRouter.childInDrawingOrder(childCount, drawingPosition);
    }

    boolean isMotionCulledChild(@Nullable final View child) {
        return mHitTestRouter.isMotionCulledChild(child);
    }

    void removeMotionCulledViews(final ArrayList<View> views, final int start) {
        mHitTestRouter.removeMotionCulledViews(views, start);
    }

    boolean dispatchTouchWithCulling(final MotionEvent event, final int action) {
        return mHitTestRouter.dispatchTouchWithCulling(event, action);
    }

    boolean dispatchHoverEvent(final MotionEvent event) {
        return mHitTestRouter.dispatchHoverEvent(event);
    }

    boolean dispatchGenericPointerEvent(final MotionEvent event) {
        return mHitTestRouter.dispatchGenericPointerEvent(event);
    }

    boolean dispatchGenericFocusedEvent(final MotionEvent event) {
        return mHitTestRouter.dispatchGenericFocusedEvent(event);
    }

    void applyItemMotionPolicyIfNeeded() {
        final ItemMotionPolicy policy = mItemMotionPolicy;
        if (policy == null || mHost.mAdapterViewInitializer == null) {
            return;
        }
        final int count = mHost.getChildCount();
        if (count == 0) {
            mLastSkippedPinnedHeading = null;
            clearMotionSpatialState();
            return;
        }
        final LayoutManager<?> layoutManager = mHost.mAdapterViewInitializer.getLayoutManager();
        if (layoutManager == null) {
            return;
        }
        final boolean vertical = layoutManager.isVerticalScroll();
        final boolean axisReversed = layoutManager.getScrollDirectionManager().reversed();
        final int viewportStart = vertical ? mHost.getPaddingTop() : mHost.getPaddingLeft();
        final int viewportEnd =
                vertical
                        ? mHost.getHeight() - mHost.getPaddingBottom()
                        : mHost.getWidth() - mHost.getPaddingRight();
        final boolean reducedMotion = isItemMotionReduced();
        final View pinnedHeading = layoutManager.getPinnedHeading();
        if (pinnedHeading != null
                && pinnedHeading != mLastSkippedPinnedHeading
                && mHasAppliedItemMotion) {
            final float savedElevation = pinnedHeading.getElevation();
            policy.reset(pinnedHeading);
            if (pinnedHeading.getElevation() != savedElevation) {
                pinnedHeading.setElevation(savedElevation);
            }
        }
        mLastSkippedPinnedHeading = pinnedHeading;
        if (policy instanceof SpatialMotionPolicy) {
            applySpatialMotionPolicy(
                    (SpatialMotionPolicy) policy,
                    count,
                    viewportStart,
                    viewportEnd,
                    vertical,
                    axisReversed,
                    reducedMotion,
                    pinnedHeading);
            return;
        }
        if (mMotionChildCount != 0
                || mHasMotionDrawOrder
                || mHasMotionOverlay
                || mHasMotionCulling) {
            clearMotionSpatialState();
        }
        final InternalItemMotionPolicy internalPolicy =
                policy instanceof InternalItemMotionPolicy
                        ? (InternalItemMotionPolicy) policy
                        : null;
        final float velocity = resolveItemMotionVelocity(internalPolicy != null);
        final ItemTransitions itemTransitions = mHost.itemTransitions();
        final CardDeckTouchController cardDeck = mHost.cardDeckController();
        if (internalPolicy != null) {
            final float viewportExtent = Math.max(0f, (float) (viewportEnd - viewportStart));
            final float halfViewport = viewportExtent * 0.5f;
            final float viewportCenter = viewportStart + halfViewport;
            for (int index = 0; index < count; index++) {
                final View child = mHost.getChildAt(index);
                if (child == null
                        || child == pinnedHeading
                        || (itemTransitions != null && itemTransitions.isAnimating(child))
                        || (cardDeck != null
                                && (cardDeck.isControllingChild(child)
                                        || cardDeck.isParkedDismissedChild(child)))) {
                    continue;
                }
                final float childStart = vertical ? child.getTop() : child.getLeft();
                final float childEnd = vertical ? child.getBottom() : child.getRight();
                final float childExtent = Math.max(0f, childEnd - childStart);
                final float centerDistance = (childStart + (childExtent * 0.5f)) - viewportCenter;
                final float normalized =
                        halfViewport > 0f
                                ? ItemMotionPose.clampProgress(centerDistance / halfViewport)
                                : 0f;
                internalPolicy.applyRaw(child, normalized, centerDistance, vertical, reducedMotion);
                mHasAppliedItemMotion = true;
            }
            return;
        }
        for (int index = 0; index < count; index++) {
            final View child = mHost.getChildAt(index);
            if (child == null
                    || child == pinnedHeading
                    || (itemTransitions != null && itemTransitions.isAnimating(child))
                    || (cardDeck != null
                            && (cardDeck.isControllingChild(child)
                                    || cardDeck.isParkedDismissedChild(child)))) {
                continue;
            }
            final int position = mHost.getPositionForView(child);
            final ItemMotionPose pose =
                    ItemMotionPose.measureForChild(
                            child,
                            position,
                            viewportStart,
                            viewportEnd,
                            vertical,
                            velocity,
                            reducedMotion);
            policy.apply(child, pose);
            mHasAppliedItemMotion = true;
        }
    }

    void dispatchDraw(final Canvas canvas) {
        final CollectionFramePipeline pipeline = mHost.framePipeline();
        final FlingLayerCache flingCache = pipeline.flingLayerCache();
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
                    layoutManager.clipPassiveScene(canvas);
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
                final ItemGestures gestures = mHost.itemGestures();
                if (gestures != null) gestures.drawDropTarget(canvas);
            } finally {
                if (passive) canvas.restoreToCount(save);
            }
            if (!mHost.mPassive) mHost.edges().draw(canvas);
            pipeline.onDrawFinishedForJumpVote();
        } finally {
            if (flingCache != null) {
                flingCache.endDispatchDraw();
            }
        }
    }

    boolean drawChild(final Canvas canvas, final View child, final long drawingTime) {
        int motionChildIndex = -1;
        if ((mHasMotionCulling || mHasMotionOverlay)
                && mMotionChildCount == mHost.getChildCount()) {
            motionChildIndex = mHost.indexOfChild(child);
            if (motionChildIndex >= 0
                    && motionChildIndex < mMotionChildCount
                    && mMotionCulledBuffer[motionChildIndex]) {
                return false;
            }
        }
        final float dimAlpha =
                motionChildIndex >= 0 && motionChildIndex < mMotionChildCount
                        ? mMotionDimBuffer[motionChildIndex]
                        : 0f;
        final float rawSpecular =
                motionChildIndex >= 0 && motionChildIndex < mMotionChildCount
                        ? mMotionSpecularBuffer[motionChildIndex]
                        : 0f;
        final CollectionFramePipeline pipeline = mHost.framePipeline();
        final float specularIntensity =
                pipeline.currentThermalTier() == ThermalGovernor.Tier.SEVERE ? 0f : rawSpecular;
        final boolean hasMotionOverlay = dimAlpha > 0f || specularIntensity > 0f;

        final float renderOffset = pipeline.totalRenderOffset();
        final LayoutManager<?> layoutManager = mHost.mAdapterViewInitializer.getLayoutManager();
        final boolean isPinnedHeading =
                layoutManager != null && child == layoutManager.getPinnedHeading();
        final FlingLayerCache flingCache = pipeline.flingLayerCache();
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
                return mOverlayRenderer.drawChildWithMotionOverlay(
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
                return mOverlayRenderer.drawChildWithMotionOverlay(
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
            if (layoutManager.resolvePassiveSceneClip(mPassiveSceneClipScratch)) {
                canvas.clipRect(mPassiveSceneClipScratch);
            }
            layoutManager.drawSectionDecorations(canvas, false, 0f, 0f, 0f);
            final int childCount = mHost.getChildCount();
            final boolean clipChildren = mHost.getClipChildren();
            for (int drawingPosition = 0; drawingPosition < childCount; drawingPosition++) {
                final View child = childInDrawingOrder(childCount, drawingPosition);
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

    private void resetAllItemMotion(@NonNull final ItemMotionPolicy policy) {
        final LayoutManager<?> layoutManager =
                mHost.mAdapterViewInitializer != null
                        ? mHost.mAdapterViewInitializer.getLayoutManager()
                        : null;
        final View pinnedHeading = layoutManager != null ? layoutManager.getPinnedHeading() : null;
        final int count = mHost.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = mHost.getChildAt(index);
            if (child != null && child != pinnedHeading) {
                policy.reset(child);
            }
        }
        mLastSkippedPinnedHeading = null;
        mHasAppliedItemMotion = false;
        clearMotionSpatialState();
    }

    private void clearMotionSpatialState() {
        mMotionChildCount = 0;
        mHasMotionDrawOrder = false;
        mHasMotionOverlay = false;
        mHasMotionCulling = false;
        updateChildrenDrawingOrderEnabled();
    }

    private void updateChildrenDrawingOrderEnabled() {
        final boolean enabled = mLayoutWantsDrawingOrder || mHasMotionDrawOrder;
        if (mHost.isChildrenDrawingOrderEnabledInternal() != enabled) {
            mHost.setChildrenDrawingOrderEnabledInternal(enabled);
        }
    }

    private void ensureMotionBuffers(final int count) {
        if (mMotionDrawOrder.length < count) {
            final int capacity = Math.max(count, 8);
            mMotionDrawOrder = new int[capacity];
            mMotionZBuffer = new float[capacity];
            mMotionDimBuffer = new float[capacity];
            mMotionSpecularBuffer = new float[capacity];
            mMotionCulledBuffer = new boolean[capacity];
        }
    }

    private float resolveItemMotionVelocity(final boolean skipVelocity) {
        if (skipVelocity || mHost.mAdapterViewInitializer == null) {
            return 0f;
        }
        final ChildTouchGestureListener touchListener =
                mHost.mAdapterViewInitializer.getChildTouchListener();
        if (touchListener == null) {
            return 0f;
        }
        if (touchListener.getState() == AdapterAnimator.State.scrolling) {
            final ScrollTrajectoryPredictor predictor = mHost.trajectoryPredictor();
            return predictor != null ? (float) predictor.dragVelocityPxPerSec() : 0f;
        }
        return touchListener.currentSignedVelocityPxPerSec();
    }

    private void applySpatialMotionPolicy(
            @NonNull final SpatialMotionPolicy spatialPolicy,
            final int count,
            final int viewportStart,
            final int viewportEnd,
            final boolean vertical,
            final boolean axisReversed,
            final boolean reducedMotion,
            @Nullable final View pinnedHeading) {
        ensureMotionBuffers(count);
        final MotionTransform3D.InternalSpatialEvaluator internalEvaluator =
                spatialPolicy instanceof MotionTransform3D.InternalSpatialEvaluator
                        ? (MotionTransform3D.InternalSpatialEvaluator) spatialPolicy
                        : null;
        final float velocity = resolveItemMotionVelocity(internalEvaluator != null);
        final float viewportExtent = Math.max(0f, (float) (viewportEnd - viewportStart));
        final float halfViewport = viewportExtent * 0.5f;
        final float viewportCenter = viewportStart + halfViewport;
        final float density = ItemMotionPose.displayDensity(mHost);
        final ItemTransitions itemTransitions = mHost.itemTransitions();
        final CardDeckTouchController cardDeck = mHost.cardDeckController();
        final MotionTransform3D scratch = mMotionScratch;
        final View focusedChild = mHost.getFocusedChild();

        int pinnedIndex = -1;
        int focusedIndex = -1;
        float maxNonPinnedZ = Float.NEGATIVE_INFINITY;
        boolean hasOverlay = false;
        boolean hasCulling = false;
        boolean hasFirstNonPinnedZ = false;
        float firstNonPinnedZ = 0f;
        boolean hasVaryingZ = false;

        for (int index = 0; index < count; index++) {
            final View child = mHost.getChildAt(index);
            mMotionDrawOrder[index] = index;
            if (child == null || child == pinnedHeading) {
                if (child == pinnedHeading) {
                    pinnedIndex = index;
                }
                mMotionZBuffer[index] = Float.POSITIVE_INFINITY;
                mMotionDimBuffer[index] = 0f;
                mMotionSpecularBuffer[index] = 0f;
                mMotionCulledBuffer[index] = false;
                continue;
            }
            if (cardDeck != null && cardDeck.isParkedDismissedChild(child)) {
                mMotionZBuffer[index] = Float.NEGATIVE_INFINITY;
                mMotionDimBuffer[index] = 0f;
                mMotionSpecularBuffer[index] = 0f;
                mMotionCulledBuffer[index] = true;
                hasCulling = true;
                if (!hasFirstNonPinnedZ) {
                    hasFirstNonPinnedZ = true;
                    firstNonPinnedZ = Float.NEGATIVE_INFINITY;
                } else if (Float.compare(Float.NEGATIVE_INFINITY, firstNonPinnedZ) != 0) {
                    hasVaryingZ = true;
                }
                continue;
            }
            if (itemTransitions != null && itemTransitions.isAnimating(child)) {
                mMotionZBuffer[index] = 0f;
                mMotionDimBuffer[index] = 0f;
                mMotionSpecularBuffer[index] = 0f;
                mMotionCulledBuffer[index] = false;
                if (!hasFirstNonPinnedZ) {
                    hasFirstNonPinnedZ = true;
                    firstNonPinnedZ = 0f;
                } else if (Float.compare(0f, firstNonPinnedZ) != 0) {
                    hasVaryingZ = true;
                }
                continue;
            }
            final boolean controlledByCardDeck =
                    cardDeck != null && cardDeck.isControllingChild(child);
            scratch.reset();
            final int position = mHost.getPositionForView(child);
            if (internalEvaluator != null) {
                final float childStart = vertical ? child.getTop() : child.getLeft();
                final float childEnd = vertical ? child.getBottom() : child.getRight();
                final float childExtent = Math.max(0f, childEnd - childStart);
                final float centerDistance = (childStart + (childExtent * 0.5f)) - viewportCenter;
                final float normalized =
                        halfViewport > 0f
                                ? ItemMotionPose.clampProgress(centerDistance / halfViewport)
                                : 0f;
                internalEvaluator.evaluateRawWithContext(
                        position,
                        normalized,
                        centerDistance,
                        viewportExtent,
                        childExtent,
                        vertical,
                        reducedMotion,
                        axisReversed,
                        density,
                        scratch);
            } else {
                final ItemMotionPose pose =
                        ItemMotionPose.measureForChild(
                                child,
                                position,
                                viewportStart,
                                viewportEnd,
                                vertical,
                                velocity,
                                reducedMotion);
                spatialPolicy.evaluate(pose, scratch);
            }
            if (!controlledByCardDeck) {
                scratch.applyToView(child, density);
            }
            mHasAppliedItemMotion = true;

            final float zOrder = scratch.getZOrder();
            final float dimAlpha = scratch.getDimAlpha();
            final float specular = scratch.getSpecularIntensity();
            final boolean culled = !controlledByCardDeck && !scratch.isVisible();

            mMotionZBuffer[index] = zOrder;
            mMotionDimBuffer[index] = dimAlpha;
            mMotionSpecularBuffer[index] = specular;
            mMotionCulledBuffer[index] = culled;

            if (!culled) {
                if (zOrder > maxNonPinnedZ) {
                    maxNonPinnedZ = zOrder;
                }
                if (child == focusedChild && !controlledByCardDeck) {
                    focusedIndex = index;
                }
            }
            if (dimAlpha > 0f || specular > 0f) {
                hasOverlay = true;
            }
            if (culled) {
                hasCulling = true;
            }
            if (!hasFirstNonPinnedZ) {
                hasFirstNonPinnedZ = true;
                firstNonPinnedZ = zOrder;
            } else if (Float.compare(zOrder, firstNonPinnedZ) != 0) {
                hasVaryingZ = true;
            }
        }

        if (focusedIndex >= 0 && maxNonPinnedZ > Float.NEGATIVE_INFINITY) {
            final float boostedZ = Math.max(mMotionZBuffer[focusedIndex], maxNonPinnedZ + 1f);
            if (Float.compare(boostedZ, mMotionZBuffer[focusedIndex]) != 0) {
                mMotionZBuffer[focusedIndex] = boostedZ;
                if (count > 1) {
                    hasVaryingZ = true;
                }
            }
        }

        if (hasOverlay) {
            mOverlayRenderer.ensureOverlayPaint();
        }

        mMotionChildCount = count;
        mHasMotionOverlay = hasOverlay;
        mHasMotionCulling = hasCulling;

        final boolean needsDrawOrder = hasVaryingZ && count > 1;
        if (needsDrawOrder) {
            for (int i = 1; i < count; i++) {
                final int keyIndex = mMotionDrawOrder[i];
                final float keyZ = mMotionZBuffer[keyIndex];
                int j = i - 1;
                while (j >= 0 && mMotionZBuffer[mMotionDrawOrder[j]] > keyZ) {
                    mMotionDrawOrder[j + 1] = mMotionDrawOrder[j];
                    j--;
                }
                mMotionDrawOrder[j + 1] = keyIndex;
            }
            if (pinnedIndex >= 0 && mMotionDrawOrder[count - 1] != pinnedIndex) {
                int pos = -1;
                for (int i = 0; i < count; i++) {
                    if (mMotionDrawOrder[i] == pinnedIndex) {
                        pos = i;
                        break;
                    }
                }
                if (pos >= 0) {
                    System.arraycopy(
                            mMotionDrawOrder, pos + 1, mMotionDrawOrder, pos, count - 1 - pos);
                    mMotionDrawOrder[count - 1] = pinnedIndex;
                }
            }
        }
        mHasMotionDrawOrder = needsDrawOrder;
        updateChildrenDrawingOrderEnabled();
    }

    private boolean isItemMotionReduced() {
        final ParallaxMotionPreference preference = mItemMotionPreference;
        if ((preference != null && !preference.isEnabled())
                || ItemMotionPose.isAnimatorGloballyDisabled()) {
            return true;
        }
        if (preference != null) {
            return false;
        }
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                && ItemMotionPose.isSystemReducedMotion(mHost.getContext());
    }
}
