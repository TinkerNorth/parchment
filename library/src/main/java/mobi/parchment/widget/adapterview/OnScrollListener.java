// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Receives movement and state changes from the collection supplied to each callback. */
public interface OnScrollListener {

    /**
     * Called after a frame or accepted seek changes the item snapshot.
     *
     * @param view the collection that produced this snapshot, when sharing a listener across hosts
     * @param state the immutable snapshot from that collection
     */
    default void onScrollItemsChanged(
            final AbstractAdapterView<?, ?> view, final ScrollItemState state) {}

    /**
     * Called when the collection moves along its scroll axis.
     *
     * @param view collection that scrolled
     * @param displacement signed scroll delta in pixels
     */
    public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement);

    /**
     * Called when the collection transitions between idle, dragging, and settling states.
     *
     * @param view collection whose motion state changed
     * @param scrollState new motion state
     */
    public void onScrollStateChanged(
            final AbstractAdapterView<?, ?> view, final ScrollState scrollState);
}
