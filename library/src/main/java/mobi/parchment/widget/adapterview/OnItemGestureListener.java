// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.view.View;

/** Optional row gestures. The listener owns adapter mutations and their notifications. */
public interface OnItemGestureListener {
    /** Whether the row can be picked up and moved. */
    boolean canDrag(int position);

    /**
     * Returns the row or a visible, enabled descendant where a long press can start a drag. Return
     * null to decline touch pickup. The default accepts the whole row. This choice does not limit
     * accessibility moves or perpendicular swipes.
     */
    default View getDragHandle(final View row, final int position) {
        return row;
    }

    /**
     * Draws over the current drop destination in its clipped local coordinates. The indices follow
     * the same convention as onMove. Draw only, leaving the adapter and views unchanged.
     */
    default void onDrawDropTarget(
            final Canvas canvas, final View target, final int from, final int to) {}

    /** Whether the row accepts a swipe in the specified physical View.FOCUS_* direction. */
    boolean canSwipe(int position, int direction);

    /**
     * Optional localized name of the action for this position and physical View.FOCUS_* direction.
     * Return null or an empty label to use the directional default.
     */
    default CharSequence getSwipeActionLabel(final int position, final int direction) {
        return null;
    }

    /** Moves the item to the destination index. Return true if the move was accepted. */
    boolean onMove(int from, int to);

    /** Handles a completed swipe. Return true if the action was accepted. */
    boolean onSwipe(int position, int direction);
}
