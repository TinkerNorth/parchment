// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Controls how multi-lane items or banners align relative to a foldable display hinge. */
public enum HingeSpanPolicy {
    /** Allows the item to span across both panes including the hinge area. */
    SPAN_ACROSS,
    /** Constrains the item to the left pane on the leading side of a vertical hinge. */
    LEFT_PANE_ONLY,
    /** Constrains the item to the right pane on the trailing side of a vertical hinge. */
    RIGHT_PANE_ONLY
}
