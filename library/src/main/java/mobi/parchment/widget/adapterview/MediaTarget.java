// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** An upcoming stable item and the image target dimensions known before it is bound. */
public final class MediaTarget {
    /** Sentinel indicating a tile dimension is not yet known before binding. */
    public static final int UNKNOWN_SIZE = -1;

    private final long mId;
    private final int mPosition;
    private final int mWidth;
    private final int mHeight;

    MediaTarget(final long id, final int position, final int width, final int height) {
        mId = id;
        mPosition = position;
        mWidth = width;
        mHeight = height;
    }

    /**
     * Returns the stable adapter ID of the forecast item.
     *
     * @return stable item ID
     */
    public long getItemId() {
        return mId;
    }

    /**
     * Returns the adapter position of the forecast item.
     *
     * @return adapter item position
     */
    public int getPosition() {
        return mPosition;
    }

    /**
     * Returns the forecast target width in pixels, or {@link #UNKNOWN_SIZE}.
     *
     * @return target width in pixels, or {@link #UNKNOWN_SIZE}
     */
    public int getWidthPixels() {
        return mWidth;
    }

    /**
     * Returns the forecast target height in pixels, or {@link #UNKNOWN_SIZE}.
     *
     * @return target height in pixels, or {@link #UNKNOWN_SIZE}
     */
    public int getHeightPixels() {
        return mHeight;
    }

    boolean matches(final long id, final int position, final int width, final int height) {
        return id == mId && position == mPosition && width == mWidth && height == mHeight;
    }
}
