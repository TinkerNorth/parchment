// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import androidx.annotation.NonNull;

/**
 * Spatial 3D {@link ItemMotionPolicy} extension that evaluates per-item transforms into a reusable
 * {@link MotionTransform3D} container for zero-allocation rendering, automatic Z-ordered painting
 * and hit-testing, depth dimming, focal sheen, and back-face culling.
 *
 * <p>When attached to an {@link AbstractAdapterView}, the host invokes {@link
 * #evaluate(ItemMotionPose, MotionTransform3D)} with a scratch {@link MotionTransform3D} instance
 * so steady-state scrolling allocates zero transform objects per frame. External callers invoking
 * {@link #apply(View, ItemMotionPose)} continue to work seamlessly through the default
 * implementation.
 */
public interface SpatialMotionPolicy extends ItemMotionPolicy {

    /**
     * Evaluates the 3D spatial transform for a single item pose into {@code out}.
     *
     * <p>The host calls {@link MotionTransform3D#reset()} on {@code out} before invoking this
     * method, and implementations should write only the properties they wish to customize.
     *
     * @param pose read-only viewport motion pose for the child
     * @param out reusable output transform container populated by this policy
     */
    void evaluate(@NonNull ItemMotionPose pose, @NonNull MotionTransform3D out);

    /**
     * Applies this spatial policy directly to a standalone {@link View} by evaluating {@link
     * #evaluate(ItemMotionPose, MotionTransform3D)} into a local {@link MotionTransform3D}.
     *
     * @param itemView target view to transform
     * @param pose read-only motion pose describing the view's viewport position and velocity
     */
    @Override
    default void apply(@NonNull final View itemView, @NonNull final ItemMotionPose pose) {
        final MotionTransform3D out = new MotionTransform3D();
        evaluate(pose, out);
        out.applyToView(itemView, ItemMotionPose.displayDensity(itemView));
        MotionTransform3D.applyStandaloneVisibility(itemView, out.isVisible());
    }

    /**
     * Restores all 2D/3D transform properties, perspective camera distance, pivot, and
     * motion-culled visibility back to neutral identity defaults.
     *
     * @param itemView child view being recycled, detached, or released from this policy
     */
    @Override
    default void reset(@NonNull final View itemView) {
        ItemMotionPolicy.resetTransformProperties(itemView);
    }
}
