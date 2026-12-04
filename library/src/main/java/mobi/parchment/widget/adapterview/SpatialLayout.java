// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** An adapter window whose items can overlap along the scroll axis. */
interface SpatialLayout {
    int placeWindow(int anchor, int anchorOffset, int displacement, int viewportSize);

    int gapAnchorPosition();

    int gapAnchorOffset();

    int neighbor(int source, int direction);
}
