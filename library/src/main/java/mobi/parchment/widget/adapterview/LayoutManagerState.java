// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Parcel;
import android.os.Parcelable;
import android.view.View;

/**
 * Saved scroll anchor state for a {@link LayoutManager}.
 *
 * @param <Cell> layout cell type managed by the host
 */
public class LayoutManagerState<Cell> extends View.BaseSavedState {

    private final int mOffset;
    private final int mStartCellPosition;

    /**
     * Captures the superclass state along with the anchor cell offset and start position.
     *
     * @param superState saved state from the superclass
     * @param offset leading edge offset of the anchor cell in pixels
     * @param startOffset adapter position of the anchor cell
     */
    protected LayoutManagerState(
            final Parcelable superState, final int offset, final int startOffset) {
        super(superState);
        mOffset = offset;
        mStartCellPosition = startOffset;
    }

    LayoutManagerState(final Parcel in) {
        super(in);
        mOffset = in.readInt();
        mStartCellPosition = in.readInt();
    }

    @Override
    public void writeToParcel(Parcel out, int flags) {
        super.writeToParcel(out, flags);
        out.writeInt(mOffset);
        out.writeInt(mStartCellPosition);
    }

    /** Parcel creator for restoring saved layout manager state. */
    public static final Parcelable.Creator<LayoutManagerState<?>> CREATOR =
            new Parcelable.Creator<LayoutManagerState<?>>() {
                @Override
                public LayoutManagerState<?> createFromParcel(Parcel in) {
                    return new LayoutManagerState<>(in);
                }

                @Override
                public LayoutManagerState<?>[] newArray(int size) {
                    return new LayoutManagerState<?>[size];
                }
            };

    /**
     * Returns the saved leading edge offset of the anchor cell.
     *
     * @return offset in pixels
     */
    public int getOffset() {
        return mOffset;
    }

    /**
     * Returns the saved adapter position of the anchor cell.
     *
     * @return adapter position
     */
    public int getStartCellPosition() {
        return mStartCellPosition;
    }
}
