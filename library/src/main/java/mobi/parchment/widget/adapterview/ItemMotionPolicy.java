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
     * Resets standard 2D/3D transform, opacity, translation Z, camera distance, pivot, and
     * motion-culled visibility properties on a view to neutral identity values without modifying
     * its baseline elevation or application-set visibility.
     *
     * @param itemView target view to restore to neutral defaults
     */
    static void resetTransformProperties(@NonNull final View itemView) {
        if (Float.compare(itemView.getTranslationX(), 0f) != 0) {
            itemView.setTranslationX(0f);
        }
        if (Float.compare(itemView.getTranslationY(), 0f) != 0) {
            itemView.setTranslationY(0f);
        }
        if (Float.compare(itemView.getTranslationZ(), 0f) != 0) {
            itemView.setTranslationZ(0f);
        }
        if (Float.compare(itemView.getScaleX(), 1f) != 0) {
            itemView.setScaleX(1f);
        }
        if (Float.compare(itemView.getScaleY(), 1f) != 0) {
            itemView.setScaleY(1f);
        }
        if (Float.compare(itemView.getRotation(), 0f) != 0) {
            itemView.setRotation(0f);
        }
        if (Float.compare(itemView.getRotationX(), 0f) != 0) {
            itemView.setRotationX(0f);
        }
        if (Float.compare(itemView.getRotationY(), 0f) != 0) {
            itemView.setRotationY(0f);
        }
        if (Float.compare(itemView.getAlpha(), 1f) != 0) {
            itemView.setAlpha(1f);
        }
        ItemMotionPose.resetCameraDistanceAndPivot(itemView);
        MotionTransform3D.restoreStandaloneVisibility(itemView);
    }
}
