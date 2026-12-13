// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Main-thread geometric visibility transitions for a tile's identity. */
public interface OnTileExposureListener {
    /**
     * Called once a tile remains visible above the threshold for the configured dwell duration.
     *
     * @param tile visible exposure snapshot for the tile
     */
    void onTileEntered(TileExposure tile);

    /**
     * Called when a previously entered tile leaves visibility or loses its identity.
     *
     * @param tile last exposure snapshot for the exiting tile
     */
    void onTileExited(TileExposure tile);
}
