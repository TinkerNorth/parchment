// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Receives notifications when items are prepended above the anchored viewport under a non-default
 * {@link PrependAnchorPolicy}.
 */
public interface OnPrependAnchorListener {
    /**
     * Called when newly prepended items are anchored above the current viewport without shifting
     * the visible content.
     *
     * @param prependedCount positive number of items prepended ahead of the anchor
     * @param firstNewItemPosition adapter position of the first newly prepended item (typically
     *     {@code 0})
     */
    void onItemsPrepended(int prependedCount, int firstNewItemPosition);
}
