// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Parent participation in the non-touch phase of a user fling. Distances use scroll coordinates.
 */
public interface NestedFlingConnection {
    /**
     * Opens a session for the supplied View.SCROLL_AXIS_* axis.
     *
     * @param axis scroll axis bitmask ({@code View.SCROLL_AXIS_HORIZONTAL} or {@code
     *     View.SCROLL_AXIS_VERTICAL})
     * @return {@code true} if a nested scrolling parent accepted the session
     */
    boolean start(int axis);

    /**
     * Returns the signed part of the proposed distance consumed before child layout.
     *
     * @param distance proposed signed scroll delta in pixels
     * @return signed pixels consumed by the nested parent
     */
    int preScroll(int distance);

    /**
     * Returns the signed part of the child's unconsumed distance taken by the parent.
     *
     * @param consumed signed pixels consumed by the child
     * @param unconsumed remaining signed pixels not consumed by the child
     * @return signed pixels consumed by the nested parent
     */
    int scroll(int consumed, int unconsumed);

    /** Closes an accepted session. */
    void stop();
}
