// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import androidx.annotation.NonNull;

/**
 * Package-private zero-allocation fast path for built-in {@link ItemMotionPolicy} presets invoked
 * directly by {@link AbstractAdapterView} without allocating per-child {@link ItemMotionPose}
 * snapshots.
 */
interface InternalItemMotionPolicy extends ItemMotionPolicy {
    void applyRaw(
            @NonNull View itemView,
            int itemPosition,
            float normalizedProgress,
            float centerDistancePx,
            float viewportExtentPx,
            float itemExtentPx,
            boolean vertical,
            boolean reducedMotion);
}
