// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Optional row gestures. The listener owns adapter mutations and their notifications. */
public interface OnItemGestureListener {
    /** Whether the row can be picked up and moved. */
    boolean canDrag(int position);

    /** Whether the row accepts a swipe in the specified physical View.FOCUS_* direction. */
    boolean canSwipe(int position, int direction);

    /** Optional localized action name for a permitted swipe, such as “Show archive actions”. */
    default CharSequence getSwipeActionLabel(final int position, final int direction) {
        return null;
    }

    /** Moves the item to the destination index. Return true if the move was accepted. */
    boolean onMove(int from, int to);

    /** Handles a completed swipe. Return true if the action was accepted. */
    boolean onSwipe(int position, int direction);
}
