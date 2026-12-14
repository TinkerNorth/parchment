// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;

/** Visible geometry of one bound adapter item, in physical pixels local to its collection. */
public final class TileExposure {
    private final int mPosition;
    private final Long mStableId;
    private final Rect mBounds;
    private final double mFraction;

    TileExposure(final int position, final Long id, final Rect bounds, final double fraction) {
        mPosition = position;
        mStableId = id;
        mBounds = new Rect(bounds);
        mFraction = fraction;
    }

    /**
     * Returns the adapter position of the exposed item.
     *
     * @return adapter item position
     */
    public int getPosition() {
        return mPosition;
    }

    /**
     * Stable item ID, or null for a positional adapter. Every signed long is a valid identity.
     *
     * @return stable item ID, or {@code null} when the adapter has no stable IDs
     */
    public Long getStableId() {
        return mStableId;
    }

    /**
     * Returns a fresh copy. An item which has left the collection has empty bounds.
     *
     * @return clipped visible bounds in host pixels
     */
    public Rect getVisibleBounds() {
        return new Rect(mBounds);
    }

    /**
     * Area visible after clipping, divided by the full tile area.
     *
     * @return visible area fraction in {@code [0, 1]}
     */
    public double getVisibleFraction() {
        return mFraction;
    }
}
