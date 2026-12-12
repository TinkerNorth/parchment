// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Main-thread geometric visibility transitions for a tile's identity. */
public interface OnTileExposureListener {
    void onTileEntered(TileExposure tile);

    void onTileExited(TileExposure tile);
}
