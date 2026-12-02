// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.view.View;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SnapHelper;

/** Aligns pattern group starts with the padded viewport start and stops at finite content edges. */
public final class PatternSnapHelper extends SnapHelper {
    @Override
    public int[] calculateDistanceToFinalSnap(
            final RecyclerView.LayoutManager layout, final View target) {
        final int[] distance = new int[2];
        if (layout instanceof PatternLayoutManager) {
            final int position = layout.getPosition(target);
            if (position >= 0) {
                final long delta = ((PatternLayoutManager) layout).snapDistance(position);
                distance[layout.canScrollVertically() ? 1 : 0] =
                        (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, delta));
            }
        }
        return distance;
    }

    @Override
    public View findSnapView(final RecyclerView.LayoutManager layout) {
        if (!(layout instanceof PatternLayoutManager)) return null;
        final PatternLayoutManager pattern = (PatternLayoutManager) layout;
        View nearest = null;
        long distance = Long.MAX_VALUE;
        for (int index = 0; index < layout.getChildCount(); index++) {
            final View child = layout.getChildAt(index);
            final int position = layout.getPosition(child);
            if (!pattern.isPositionVisible(position)) continue;
            final long delta = Math.abs(pattern.snapDistance(position));
            if (delta < distance) {
                nearest = child;
                distance = delta;
            }
        }
        return nearest;
    }

    @Override
    public int findTargetSnapPosition(
            final RecyclerView.LayoutManager layout, final int vx, final int vy) {
        if (!(layout instanceof PatternLayoutManager)) return RecyclerView.NO_POSITION;
        final int velocity = layout.canScrollVertically() ? vy : vx;
        return ((PatternLayoutManager) layout).flingTarget(Integer.signum(velocity));
    }
}
