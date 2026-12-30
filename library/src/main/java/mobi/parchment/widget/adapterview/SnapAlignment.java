// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** A reading line for a list cell, grid row or pattern group. */
public final class SnapAlignment {
    /** Aligns the leading edge of a cell with the leading edge of the padded viewport. */
    public static final SnapAlignment START = new SnapAlignment(0.0, 0.0);

    /** Aligns the center of a cell with the center of the padded viewport. */
    public static final SnapAlignment CENTER = new SnapAlignment(0.5, 0.5);

    /** Aligns the trailing edge of a cell with the trailing edge of the padded viewport. */
    public static final SnapAlignment END = new SnapAlignment(1.0, 1.0);

    private final double mViewportFraction;
    private final double mCellFraction;
    private final int mOffsetPx;

    /**
     * Creates a keyline alignment placing the center of a cell at {@code viewportFraction} plus an
     * additional pixel offset.
     *
     * @param viewportFraction alignment point across the padded viewport in {@code [0, 1]}
     * @param offsetPx additional pixel offset applied after fractional alignment
     * @return keyline {@link SnapAlignment}
     */
    @NonNull
    public static SnapAlignment keyline(final double viewportFraction, final int offsetPx) {
        return new SnapAlignment(viewportFraction, 0.5, offsetPx);
    }

    /**
     * Computes a hinge-aware reading-line alignment that avoids centering items on a foldable
     * display hinge.
     *
     * @param hinge foldable hinge geometry in host coordinates, or {@code null}
     * @param hostWidthPx host viewport width in pixels
     * @param hostHeightPx host viewport height in pixels
     * @return hinge-aware {@link SnapAlignment}
     */
    @NonNull
    public static SnapAlignment forHinge(
            @Nullable final FoldHingeBounds hinge, final int hostWidthPx, final int hostHeightPx) {
        return FoldHingeBounds.snapAlignmentForHinge(hinge, hostWidthPx, hostHeightPx);
    }

    /**
     * Places a fraction of the cell at the given fraction of the padded viewport.
     *
     * @param viewportFraction alignment point across the padded viewport in {@code [0, 1]}
     * @param cellFraction alignment point across the cell in {@code [0, 1]}
     */
    public SnapAlignment(final double viewportFraction, final double cellFraction) {
        this(viewportFraction, cellFraction, 0);
    }

    /**
     * Fractions must be between zero and one inclusive. A positive offset moves the cell toward the
     * bottom or right. On an opted-in horizontal RTL host, fractions and positive offsets run from
     * right to left. The difference between the two fractional distances is truncated toward zero
     * before applying the offset. At least one pixel of a nonempty cell stays inside a nonempty
     * viewport.
     *
     * @param viewportFraction alignment point across the padded viewport in {@code [0, 1]}
     * @param cellFraction alignment point across the cell in {@code [0, 1]}
     * @param offsetPx additional pixel offset applied after fractional alignment
     */
    public SnapAlignment(
            final double viewportFraction, final double cellFraction, final int offsetPx) {
        if (!(viewportFraction >= 0
                && viewportFraction <= 1
                && cellFraction >= 0
                && cellFraction <= 1))
            throw new IllegalArgumentException("Snap fractions must be in [0, 1]");
        mViewportFraction = viewportFraction;
        mCellFraction = cellFraction;
        mOffsetPx = offsetPx;
    }

    /**
     * Returns the viewport anchor fraction in {@code [0, 1]}.
     *
     * @return viewport fraction
     */
    public double getViewportFraction() {
        return mViewportFraction;
    }

    /**
     * Returns the cell anchor fraction in {@code [0, 1]}.
     *
     * @return cell fraction
     */
    public double getCellFraction() {
        return mCellFraction;
    }

    /**
     * Returns the additional pixel offset applied after fractional alignment.
     *
     * @return pixel offset
     */
    public int getOffsetPx() {
        return mOffsetPx;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SnapAlignment)) {
            return false;
        }
        final SnapAlignment that = (SnapAlignment) other;
        return Double.compare(that.mViewportFraction, mViewportFraction) == 0
                && Double.compare(that.mCellFraction, mCellFraction) == 0
                && mOffsetPx == that.mOffsetPx;
    }

    @Override
    public int hashCode() {
        int result = Double.hashCode(mViewportFraction);
        result = 31 * result + Double.hashCode(mCellFraction);
        result = 31 * result + mOffsetPx;
        return result;
    }

    @NonNull
    @Override
    public String toString() {
        return "SnapAlignment{viewportFraction="
                + mViewportFraction
                + ", cellFraction="
                + mCellFraction
                + ", offsetPx="
                + mOffsetPx
                + '}';
    }

    long start(final int size, final long extent) {
        if (size <= 0) return 0;
        final long distance = (long) (size * mViewportFraction - extent * mCellFraction);
        final long leadingLimit = extent > 0 ? 1L - extent : 0;
        final long trailingLimit = extent > 0 ? size - 1L : size;
        return Math.max(leadingLimit, Math.min(trailingLimit, distance + mOffsetPx));
    }
}
