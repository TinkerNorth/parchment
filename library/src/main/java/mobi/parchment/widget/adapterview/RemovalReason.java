// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Semantic reason constants describing why a child view is leaving the active layout viewport. */
final class RemovalReason {
    /** Child scrolled beyond the active viewport window. */
    static final int SCROLL_OFF = 0;

    /** Child detached transiently while rebuilding or regrouping for an adapter update. */
    static final int UPDATE_REBUILD = 1;

    /** Child permanently torn down on adapter swap, clear, or host detach. */
    static final int DISCARD = 2;

    /** Child removed while reconciling a passive parallax scene window. */
    static final int PASSIVE_RECONCILE = 3;

    private RemovalReason() {}
}
