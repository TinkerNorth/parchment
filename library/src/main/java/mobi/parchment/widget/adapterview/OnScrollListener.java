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

    public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement);

    public void onScrollStateChanged(
            final AbstractAdapterView<?, ?> view, final ScrollState scrollState);
}
