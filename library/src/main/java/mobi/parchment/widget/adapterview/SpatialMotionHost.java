// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Build;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Spatial and item-motion evaluation engine factored out of {@link CollectionMotionAndDrawHost}.
 *
 * <p>Coordinates {@link ItemMotionPolicy} and {@link SpatialMotionPolicy} evaluation, Z-order draw
 * sorting, dim/specular overlay buffers, and Layer-0 {@link ChildTransformArbiter} arbitration so
 * interactive leases ({@link ChildTransformArbiter#OWNER_ITEM_GESTURE}, {@link
 * ChildTransformArbiter#OWNER_CARD_DECK}) are never overwritten by base motion policies.
 */
final class SpatialMotionHost {
    private static final int[] EMPTY_INT_ARRAY = new int[0];
    private static final float[] EMPTY_FLOAT_ARRAY = new float[0];

    private final AbstractAdapterView<?, ?> mHost;
    private final CollectionMotionHitTestRouter mHitTestRouter;
    private final MotionTransform3D mMotionScratch = new MotionTransform3D();

    ItemMotionPolicy mItemMotionPolicy;
    private ParallaxMotionPreference mItemMotionPreference;
    private View mLastSkippedPinnedHeading;
    private boolean mHasAppliedItemMotion;
    int[] mMotionDrawOrder = EMPTY_INT_ARRAY;
    private float[] mMotionZBuffer = EMPTY_FLOAT_ARRAY;
    float[] mMotionDimBuffer = EMPTY_FLOAT_ARRAY;
    float[] mMotionSpecularBuffer = EMPTY_FLOAT_ARRAY;
    int mMotionChildCount;
    boolean mHasMotionDrawOrder;
    boolean mHasMotionOverlay;
    boolean mHasMotionCulling;

    SpatialMotionHost(
            final AbstractAdapterView<?, ?> host,
            final CollectionMotionHitTestRouter hitTestRouter) {
        mHost = host;
        mHitTestRouter = hitTestRouter;
    }

    void setItemMotionPolicy(@Nullable final ItemMotionPolicy policy) {
        if (mItemMotionPolicy == policy) {
            return;
        }
        final ItemMotionPolicy previous = mItemMotionPolicy;
        if (previous != null) {
            mHost.extensions().dispatchHostEvent(HostLifecycleHub.EVENT_MOTION_POLICY_CHANGED);
            if (mItemMotionPolicy != previous) return;
            resetAllItemMotion(previous);
        }
        mItemMotionPolicy = policy;
        mHost.transformArbiter().setHasBaseMotionWriter(policy != null);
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

    boolean hasSpatialMotionPolicy() {
        return mItemMotionPolicy instanceof SpatialMotionPolicy;
    }

    boolean isMotionCulledChildIndex(final int childCount, final int childIndex) {
        return mHasMotionCulling
                && mMotionChildCount == childCount
                && mHost.transformArbiter().isChildHiddenIndex(childCount, childIndex);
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
        mHost.transformArbiter().releaseLeasesForTarget(view);
        if (mItemMotionPolicy != null) {
            mItemMotionPolicy.reset(view);
        }
    }

    void applyItemMotionPolicyIfNeeded() {
        final ItemMotionPolicy policy = mItemMotionPolicy;
        if (policy == null || mHost.mAdapterViewInitializer == null) return;
        final ChildTransformArbiter arbiter = mHost.transformArbiter();
        final int count = mHost.getChildCount();
        if (count == 0) {
            mLastSkippedPinnedHeading = null;
            clearMotionSpatialState();
            arbiter.resetFrameState();
            return;
        }
        final LayoutManager<?> layoutManager = mHost.mAdapterViewInitializer.getLayoutManager();
        if (layoutManager == null) {
            return;
        }
        arbiter.beginFrame(count);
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
                && arbiter.activeLeaseOwner(pinnedHeading) == ChildTransformArbiter.OWNER_NONE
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
                    arbiter,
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
        applyStandardMotionPolicy(
                policy,
                arbiter,
                count,
                viewportStart,
                viewportEnd,
                vertical,
                reducedMotion,
                pinnedHeading);
    }

    private void applyStandardMotionPolicy(
            @NonNull final ItemMotionPolicy policy,
            @NonNull final ChildTransformArbiter arbiter,
            final int count,
            final int viewportStart,
            final int viewportEnd,
            final boolean vertical,
            final boolean reducedMotion,
            @Nullable final View pinnedHeading) {
        final InternalItemMotionPolicy internalPolicy =
                policy instanceof InternalItemMotionPolicy
                        ? (InternalItemMotionPolicy) policy
                        : null;
        final float velocity = resolveItemMotionVelocity(internalPolicy != null);

        final float viewportExtent = Math.max(0f, (float) (viewportEnd - viewportStart));
        final float halfViewport = viewportExtent * 0.5f;
        final float viewportCenter = viewportStart + halfViewport;
        for (int index = 0; index < count; index++) {
            final View child = mHost.getChildAt(index);
            if (child == null || child == pinnedHeading) {
                continue;
            }
            if (resolveOwner(arbiter, index, child) != ChildTransformArbiter.OWNER_BASE_MOTION) {
                continue;
            }
            if (internalPolicy != null) {
                final float childStart = vertical ? child.getTop() : child.getLeft();
                final float childEnd = vertical ? child.getBottom() : child.getRight();
                final float childExtent = Math.max(0f, childEnd - childStart);
                final float centerDistance = (childStart + (childExtent * 0.5f)) - viewportCenter;
                final float normalized =
                        halfViewport > 0f
                                ? ItemMotionPose.clampProgress(centerDistance / halfViewport)
                                : 0f;
                internalPolicy.applyRaw(child, normalized, centerDistance, vertical, reducedMotion);
            } else {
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
            }
            mHasAppliedItemMotion = true;
        }
    }

    private byte resolveOwner(
            final ChildTransformArbiter arbiter, final int index, final View child) {
        final CardDeckTouchController deck = mHost.mCardDeckController;
        if (deck != null && deck.mEngine.isParkedDismissedChild(child)) {
            arbiter.setChildFlag(index, ChildTransformArbiter.FLAG_PARKED, true);
            return ChildTransformArbiter.OWNER_NONE;
        }
        final byte lease = arbiter.activeLeaseOwner(child);
        final ItemTransitions transitions = mHost.mItemTransitions;
        if (lease != ChildTransformArbiter.OWNER_NONE) {
            arbiter.setChildOwner(index, lease);
        } else if (transitions != null && transitions.isAnimating(child)) {
            arbiter.setChildOwner(index, ChildTransformArbiter.OWNER_TRANSITION);
        } else {
            arbiter.setChildOwner(index, ChildTransformArbiter.OWNER_BASE_MOTION);
        }
        return arbiter.childOwner(index);
    }

    private void applySpatialMotionPolicy(
            @NonNull final SpatialMotionPolicy spatialPolicy,
            @NonNull final ChildTransformArbiter arbiter,
            final int count,
            final int viewportStart,
            final int viewportEnd,
            final boolean vertical,
            final boolean axisReversed,
            final boolean reducedMotion,
            @Nullable final View pinnedHeading) {
        if (mMotionDrawOrder.length < count) {
            final int capacity = Math.max(count, 8);
            mMotionDrawOrder = new int[capacity];
            mMotionZBuffer = new float[capacity];
            mMotionDimBuffer = new float[capacity];
            mMotionSpecularBuffer = new float[capacity];
        }
        final MotionTransform3D.InternalSpatialEvaluator internalEvaluator =
                spatialPolicy instanceof MotionTransform3D.InternalSpatialEvaluator
                        ? (MotionTransform3D.InternalSpatialEvaluator) spatialPolicy
                        : null;
        final float velocity = resolveItemMotionVelocity(internalEvaluator != null);
        final float viewportExtent = Math.max(0f, (float) (viewportEnd - viewportStart));
        final float halfViewport = viewportExtent * 0.5f;
        final float viewportCenter = viewportStart + halfViewport;
        final float density = ItemMotionPose.displayDensity(mHost);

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
                if (child == pinnedHeading) pinnedIndex = index;
                mMotionZBuffer[index] = Float.POSITIVE_INFINITY;
                mMotionDimBuffer[index] = 0f;
                mMotionSpecularBuffer[index] = 0f;
                continue;
            }
            final float zOrder;
            final byte owner = resolveOwner(arbiter, index, child);
            if (owner == ChildTransformArbiter.OWNER_NONE
                    || owner == ChildTransformArbiter.OWNER_TRANSITION) {
                final boolean parked = owner == ChildTransformArbiter.OWNER_NONE;
                zOrder = parked ? Float.NEGATIVE_INFINITY : 0f;
                mMotionZBuffer[index] = zOrder;
                mMotionDimBuffer[index] = 0f;
                mMotionSpecularBuffer[index] = 0f;
                hasCulling |= parked;
            } else {
                final boolean leasedByInteractive =
                        owner != ChildTransformArbiter.OWNER_BASE_MOTION;
                scratch.reset();
                final int position = mHost.getPositionForView(child);
                if (internalEvaluator != null) {
                    final float childStart = vertical ? child.getTop() : child.getLeft();
                    final float childEnd = vertical ? child.getBottom() : child.getRight();
                    final float childExtent = Math.max(0f, childEnd - childStart);
                    final float centerDistance =
                            (childStart + (childExtent * 0.5f)) - viewportCenter;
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
                    spatialPolicy.evaluate(
                            ItemMotionPose.measureForChild(
                                    child,
                                    position,
                                    viewportStart,
                                    viewportEnd,
                                    vertical,
                                    velocity,
                                    reducedMotion),
                            scratch);
                }
                if (!leasedByInteractive) {
                    scratch.applyToView(child, density);
                }
                mHasAppliedItemMotion = true;

                zOrder = scratch.getZOrder();
                final float dimAlpha = scratch.getDimAlpha();
                final float specular = scratch.getSpecularIntensity();
                final boolean culled = !leasedByInteractive && !scratch.isVisible();
                if (culled) arbiter.setChildFlag(index, ChildTransformArbiter.FLAG_CULLED, true);

                mMotionZBuffer[index] = zOrder;
                mMotionDimBuffer[index] = dimAlpha;
                mMotionSpecularBuffer[index] = specular;

                if (!culled) {
                    if (zOrder > maxNonPinnedZ) maxNonPinnedZ = zOrder;
                    if (child == focusedChild && !leasedByInteractive) focusedIndex = index;
                }
                if (dimAlpha > 0f || specular > 0f) hasOverlay = true;
                if (culled) hasCulling = true;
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
            mHitTestRouter.ensureOverlayPaint();
        }

        mMotionChildCount = count;
        mHasMotionOverlay = hasOverlay;
        mHasMotionCulling = hasCulling;

        final boolean needsDrawOrder = hasVaryingZ && count > 1;
        if (needsDrawOrder) {
            sortDrawOrder(count, pinnedIndex);
        }
        mHasMotionDrawOrder = needsDrawOrder;
        mHost.mMotionHost.updateChildrenDrawingOrderEnabled();
    }

    private void sortDrawOrder(final int count, final int pinnedIndex) {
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
                System.arraycopy(mMotionDrawOrder, pos + 1, mMotionDrawOrder, pos, count - 1 - pos);
                mMotionDrawOrder[count - 1] = pinnedIndex;
            }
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
        mHost.mMotionHost.updateChildrenDrawingOrderEnabled();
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

    private boolean isItemMotionReduced() {
        final ParallaxMotionPreference preference = mItemMotionPreference;
        if ((preference != null && !preference.isEnabled())
                || MotionSettings.isAnimatorGloballyDisabled()) {
            return true;
        }
        if (preference != null) {
            return false;
        }
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                && MotionSettings.isSystemReducedMotion(mHost.getContext());
    }
}
