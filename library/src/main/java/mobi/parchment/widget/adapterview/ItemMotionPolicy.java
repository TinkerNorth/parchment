// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import androidx.annotation.NonNull;

/**
 * Opt-in per-item visual transform policy driven by {@link AbstractAdapterView} after each layout
 * and scroll frame.
 *
 * <p>Implementations must restore any modified view properties inside {@link #reset(View)}, which
 * the host invokes automatically before recycling, detaching, replacing, or clearing the policy.
 */
public interface ItemMotionPolicy {

    /**
     * Applies visual transform properties to a laid-out child view for the current viewport pose.
     *
     * @param itemView laid-out child view
     * @param pose read-only motion pose describing the child's viewport position and velocity
     */
    void apply(@NonNull View itemView, @NonNull ItemMotionPose pose);

    /**
     * Resets any visual transform properties previously applied to the child view back to neutral
     * identity defaults.
     *
     * @param itemView child view being recycled, detached, or released from this policy
     */
    void reset(@NonNull View itemView);

    /**
     * Resets standard 2D/3D transform, opacity, translation Z, camera distance, and pivot
     * properties on a view to neutral identity values without modifying its baseline elevation.
     *
     * @param itemView target view to restore to neutral defaults
     */
    static void resetTransformProperties(@NonNull final View itemView) {
        itemView.setTranslationX(0f);
        itemView.setTranslationY(0f);
        itemView.setTranslationZ(0f);
        itemView.setScaleX(1f);
        itemView.setScaleY(1f);
        itemView.setRotation(0f);
        itemView.setRotationX(0f);
        itemView.setRotationY(0f);
        itemView.setAlpha(1f);
        ItemMotionPose.resetCameraDistanceAndPivot(itemView);
    }
}
