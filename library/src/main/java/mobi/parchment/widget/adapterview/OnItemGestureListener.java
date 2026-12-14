// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.view.View;

/** Optional row gestures. The listener owns adapter mutations and their notifications. */
public interface OnItemGestureListener {
    /**
     * Whether the row can be picked up and moved.
     *
     * @param position adapter item position
     * @return {@code true} if dragging is allowed for {@code position}
     */
    boolean canDrag(int position);

    /**
     * Returns the row or a visible, enabled descendant where a long press can start a drag. Return
     * null to decline touch pickup. The default accepts the whole row. This choice does not limit
     * accessibility moves or perpendicular swipes.
     *
     * @param row bound row view
     * @param position adapter item position
     * @return drag handle view inside {@code row}, or {@code null} to disallow touch pickup
     */
    default View getDragHandle(final View row, final int position) {
        return row;
    }

    /**
     * Draws over the current drop destination in its clipped local coordinates. The indices follow
     * the same convention as onMove. Draw only, leaving the adapter and views unchanged.
     *
     * @param canvas canvas positioned at the drop target
     * @param target current drop target row view
     * @param from adapter index of the dragged item
     * @param to current destination adapter index
     */
    default void onDrawDropTarget(
            final Canvas canvas, final View target, final int from, final int to) {}

    /**
     * Whether the row accepts a swipe in the specified physical View.FOCUS_* direction.
     *
     * @param position adapter item position
     * @param direction physical swipe direction ({@code View.FOCUS_LEFT}, {@code FOCUS_RIGHT},
     *     {@code FOCUS_UP}, or {@code FOCUS_DOWN})
     * @return {@code true} if swiping in {@code direction} is allowed
     */
    boolean canSwipe(int position, int direction);

    /**
     * Optional localized name of the action for this position and physical View.FOCUS_* direction.
     * Return null or an empty label to use the directional default.
     *
     * @param position adapter item position
     * @param direction physical swipe direction ({@code View.FOCUS_*})
     * @return custom accessibility action label, or {@code null} for the default label
     */
    default CharSequence getSwipeActionLabel(final int position, final int direction) {
        return null;
    }

    /**
     * Moves the item to the destination index. Return true if the move was accepted.
     *
     * @param from source adapter position
     * @param to destination adapter position
     * @return {@code true} if the move was applied to the adapter
     */
    boolean onMove(int from, int to);

    /**
     * Handles a completed swipe. Return true if the action was accepted.
     *
     * @param position adapter position of the swiped item
     * @param direction physical swipe direction ({@code View.FOCUS_*})
     * @return {@code true} if the swipe action was handled
     */
    boolean onSwipe(int position, int direction);
}
