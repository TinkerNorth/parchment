// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Objects;

/**
 * Immutable foldable hinge geometry expressed in host-view local pixel coordinates.
 *
 * <p>Provides zero-dependency pane sizing, proportional lane splitting across vertical hinges, and
 * hinge-aware {@link SnapAlignment} calculation for tabletop and book postures.
 */
public final class FoldHingeBounds {

    /** Sentinel representing the absence of a foldable hinge. */
    public static final FoldHingeBounds NONE = new FoldHingeBounds(new Rect(), false, false);

    private final Rect mHingeRect;
    private final boolean mIsVerticalHinge;
    private final boolean mIsSeparating;

    /**
     * Creates an immutable foldable hinge descriptor in host-view pixel coordinates.
     *
     * @param hingeRectInHostPx hinge bounding rectangle relative to the host view's origin
     * @param isVerticalHinge {@code true} for a vertical book-mode hinge splitting left and right
     *     panes, {@code false} for a horizontal tabletop hinge splitting top and bottom panes
     * @param isSeparating {@code true} when the hinge physically or visually separates the panes
     * @throws NullPointerException if {@code hingeRectInHostPx} is {@code null}
     */
    public FoldHingeBounds(
            @NonNull final Rect hingeRectInHostPx,
            final boolean isVerticalHinge,
            final boolean isSeparating) {
        Objects.requireNonNull(hingeRectInHostPx, "hingeRectInHostPx");
        mHingeRect = new Rect(hingeRectInHostPx);
        mIsVerticalHinge = isVerticalHinge;
        mIsSeparating = isSeparating;
    }

    /**
     * Returns a defensive copy of the hinge bounding rectangle in host-view pixel coordinates.
     *
     * @return copy of the hinge rectangle
     */
    @NonNull
    public Rect getHingeRect() {
        return new Rect(mHingeRect);
    }

    /**
     * Returns whether this hinge runs vertically, splitting the host into left and right panes.
     *
     * @return {@code true} if vertical, {@code false} if horizontal
     */
    public boolean isVerticalHinge() {
        return mIsVerticalHinge;
    }

    /**
     * Returns whether the hinge separates content into distinct visual or physical panes.
     *
     * @return {@code true} if the hinge is separating
     */
    public boolean isSeparating() {
        return mIsSeparating;
    }

    /**
     * Returns whether no valid hinge geometry is present.
     *
     * <p>Zero-thickness creases (such as a vertical fold with {@code left == right} and positive
     * height, or a horizontal fold with {@code top == bottom} and positive width) are considered
     * non-empty.
     *
     * @return {@code true} when this descriptor represents an empty or absent hinge
     */
    public boolean isEmpty() {
        if (mHingeRect.right < mHingeRect.left || mHingeRect.bottom < mHingeRect.top) {
            return true;
        }
        if (mHingeRect.left == 0
                && mHingeRect.top == 0
                && mHingeRect.right == 0
                && mHingeRect.bottom == 0) {
            return true;
        }
        if (mIsVerticalHinge) {
            return mHingeRect.bottom <= mHingeRect.top;
        }
        return mHingeRect.right <= mHingeRect.left;
    }

    /**
     * Returns the hinge width in pixels, clamped to be nonnegative.
     *
     * @return hinge width in pixels
     */
    public int getHingeWidthPx() {
        return Math.max(0, mHingeRect.right - mHingeRect.left);
    }

    /**
     * Returns the hinge height in pixels, clamped to be nonnegative.
     *
     * @return hinge height in pixels
     */
    public int getHingeHeightPx() {
        return Math.max(0, mHingeRect.bottom - mHingeRect.top);
    }

    /**
     * Returns the width in pixels of the pane to the left of a vertical hinge.
     *
     * @param hostWidthPx host view width in pixels
     * @return left pane width in pixels in {@code [0, max(0, hostWidthPx)]}
     */
    public int leftPaneWidth(final int hostWidthPx) {
        if (hostWidthPx <= 0) {
            return 0;
        }
        if (isEmpty() || !mIsVerticalHinge) {
            return hostWidthPx;
        }
        return Math.max(0, Math.min(hostWidthPx, mHingeRect.left));
    }

    /**
     * Returns the starting X coordinate in pixels of the pane to the right of a vertical hinge.
     *
     * @param hostWidthPx host view width in pixels
     * @return right pane start X coordinate in pixels in {@code [0, max(0, hostWidthPx)]}
     */
    public int rightPaneStart(final int hostWidthPx) {
        if (hostWidthPx <= 0) {
            return 0;
        }
        if (isEmpty() || !mIsVerticalHinge) {
            return hostWidthPx;
        }
        return Math.max(0, Math.min(hostWidthPx, mHingeRect.right));
    }

    /**
     * Returns the width in pixels of the pane to the right of a vertical hinge.
     *
     * @param hostWidthPx host view width in pixels
     * @return right pane width in pixels in {@code [0, max(0, hostWidthPx)]}
     */
    public int rightPaneWidth(final int hostWidthPx) {
        if (hostWidthPx <= 0 || isEmpty() || !mIsVerticalHinge) {
            return 0;
        }
        return Math.max(0, hostWidthPx - rightPaneStart(hostWidthPx));
    }

    /**
     * Returns the height in pixels of the pane above a horizontal hinge.
     *
     * @param hostHeightPx host view height in pixels
     * @return top pane height in pixels in {@code [0, max(0, hostHeightPx)]}
     */
    public int topPaneHeight(final int hostHeightPx) {
        if (hostHeightPx <= 0) {
            return 0;
        }
        if (isEmpty() || mIsVerticalHinge) {
            return hostHeightPx;
        }
        return Math.max(0, Math.min(hostHeightPx, mHingeRect.top));
    }

    /**
     * Returns the starting Y coordinate in pixels of the pane below a horizontal hinge.
     *
     * @param hostHeightPx host view height in pixels
     * @return bottom pane start Y coordinate in pixels in {@code [0, max(0, hostHeightPx)]}
     */
    public int bottomPaneStart(final int hostHeightPx) {
        if (hostHeightPx <= 0) {
            return 0;
        }
        if (isEmpty() || mIsVerticalHinge) {
            return hostHeightPx;
        }
        return Math.max(0, Math.min(hostHeightPx, mHingeRect.bottom));
    }

    /**
     * Returns the height in pixels of the pane below a horizontal hinge.
     *
     * @param hostHeightPx host view height in pixels
     * @return bottom pane height in pixels in {@code [0, max(0, hostHeightPx)]}
     */
    public int bottomPaneHeight(final int hostHeightPx) {
        if (hostHeightPx <= 0 || isEmpty() || mIsVerticalHinge) {
            return 0;
        }
        return Math.max(0, hostHeightPx - bottomPaneStart(hostHeightPx));
    }

    /**
     * Computes the number of lanes assigned to the left pane for a vertical hinge split.
     *
     * <p>When both panes are non-empty and {@code totalLanes >= 2}, lanes are split proportionally
     * to pane widths with at least one lane assigned to each pane.
     *
     * @param hostWidthPx host view width in pixels
     * @param totalLanes total grid lanes across the host width
     * @return lane count allocated to the left pane in {@code [0, max(0, totalLanes)]}
     */
    public int computeLeftLaneCount(final int hostWidthPx, final int totalLanes) {
        if (totalLanes <= 0) {
            return 0;
        }
        if (hostWidthPx <= 0 || isEmpty() || !mIsVerticalHinge) {
            return totalLanes;
        }
        final int leftWidth = leftPaneWidth(hostWidthPx);
        final int rightWidth = rightPaneWidth(hostWidthPx);
        if (leftWidth <= 0 && rightWidth <= 0) {
            return totalLanes;
        }
        if (leftWidth <= 0) {
            return 0;
        }
        if (rightWidth <= 0) {
            return totalLanes;
        }
        if (totalLanes == 1) {
            return leftWidth >= rightWidth ? 1 : 0;
        }
        final long combinedWidth = (long) leftWidth + (long) rightWidth;
        final int proportional =
                (int) Math.round((double) totalLanes * (double) leftWidth / (double) combinedWidth);
        return Math.max(1, Math.min(totalLanes - 1, proportional));
    }

    /**
     * Computes a hinge-aware reading-line {@link SnapAlignment} that avoids centering items on a
     * fold hinge.
     *
     * <p>For a horizontal tabletop hinge, aligns cells to the center of the upper pane. For a
     * vertical book hinge, aligns cells to the center of the larger pane (preferring the left pane
     * on equal splits). Returns {@link SnapAlignment#CENTER} when {@code hinge} is {@code null} or
     * empty.
     *
     * @param hinge foldable hinge descriptor, or {@code null}
     * @param hostWidthPx host viewport width in pixels
     * @param hostHeightPx host viewport height in pixels
     * @return hinge-aware {@link SnapAlignment}
     */
    @NonNull
    public static SnapAlignment snapAlignmentForHinge(
            @Nullable final FoldHingeBounds hinge, final int hostWidthPx, final int hostHeightPx) {
        if (hinge == null || hinge.isEmpty()) {
            return SnapAlignment.CENTER;
        }
        if (!hinge.mIsVerticalHinge) {
            if (hostHeightPx <= 0) {
                return SnapAlignment.CENTER;
            }
            final int topHeight = hinge.topPaneHeight(hostHeightPx);
            if (topHeight <= 0) {
                return SnapAlignment.CENTER;
            }
            final double fraction = clampFraction(((double) topHeight * 0.5) / hostHeightPx);
            return new SnapAlignment(fraction, 0.5);
        }
        if (hostWidthPx <= 0) {
            return SnapAlignment.CENTER;
        }
        final int leftWidth = hinge.leftPaneWidth(hostWidthPx);
        final int rightStart = hinge.rightPaneStart(hostWidthPx);
        final int rightWidth = hinge.rightPaneWidth(hostWidthPx);
        if (leftWidth <= 0 && rightWidth <= 0) {
            return SnapAlignment.CENTER;
        }
        final double centerPx =
                rightWidth > leftWidth ? rightStart + (rightWidth * 0.5) : (leftWidth * 0.5);
        final double fraction = clampFraction(centerPx / hostWidthPx);
        return new SnapAlignment(fraction, 0.5);
    }

    private static double clampFraction(final double value) {
        if (!Double.isFinite(value)) {
            return 0.5;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof FoldHingeBounds)) {
            return false;
        }
        final FoldHingeBounds that = (FoldHingeBounds) other;
        return mIsVerticalHinge == that.mIsVerticalHinge
                && mIsSeparating == that.mIsSeparating
                && mHingeRect.equals(that.mHingeRect);
    }

    @Override
    public int hashCode() {
        int result = mHingeRect.hashCode();
        result = 31 * result + (mIsVerticalHinge ? 1 : 0);
        result = 31 * result + (mIsSeparating ? 1 : 0);
        return result;
    }

    @NonNull
    @Override
    public String toString() {
        return "FoldHingeBounds{rect="
                + mHingeRect
                + ", vertical="
                + mIsVerticalHinge
                + ", separating="
                + mIsSeparating
                + '}';
    }
}
