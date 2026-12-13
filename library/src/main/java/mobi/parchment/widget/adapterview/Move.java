// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Direction of cell movement along the collection's scroll axis. */
public enum Move {
    /** Advancing toward higher adapter positions. */
    forward,
    /** Moving toward lower adapter positions. */
    back,
    /** No directional motion. */
    none
}
