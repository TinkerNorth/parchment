// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** An upcoming stable item and the image target dimensions known before it is bound. */
public final class MediaTarget {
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

    public long getItemId() {
        return mId;
    }

    public int getPosition() {
        return mPosition;
    }

    public int getWidthPixels() {
        return mWidth;
    }

    public int getHeightPixels() {
        return mHeight;
    }

    boolean matches(final long id, final int position, final int width, final int height) {
        return id == mId && position == mPosition && width == mWidth && height == mHeight;
    }
}
