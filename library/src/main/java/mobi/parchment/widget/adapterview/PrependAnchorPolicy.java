// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Controls how the viewport anchor behaves when new items are prepended at the start of a
 * collection.
 */
public enum PrependAnchorPolicy {
    /** Preserves Parchment's default data-update anchoring behavior. */
    DEFAULT,

    /**
     * Always holds the anchored visible item's exact pixel edge frozen in the viewport when items
     * are prepended ahead of it, even when the viewport was previously at index {@code 0} with zero
     * scroll offset.
     */
    MAINTAIN_VIEWPORT_ANCHOR,

    /**
     * Keeps the viewport pinned at index {@code 0} to reveal newly prepended items when the user
     * was already at the very top, while holding the anchored item's exact pixel edge frozen
     * whenever the user has scrolled down.
     */
    PIN_TOP_IF_AT_TOP
}
