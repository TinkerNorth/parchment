// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.Nullable;
import androidx.annotation.RestrictTo;

/**
 * Immutable foldable vertical-hinge pane and lane-slot geometry computed once per measure pass and
 * shared across grid measurement, layout, and span sizing.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class VerticalHingeLayout {
    private static final int MAX_MEASURE_SPEC_SIZE = (1 << 30) - 1;
    private static final int HASH_PRIME = 31;

    private final int mHostWidthPx;
    private final int mStartPaddingPx;
    private final int mEndPaddingPx;
    private final int mSpacingPx;
    private final int mLaneCount;
    private final int mLeftLaneCount;
    private final int mLeftPaneWidthPx;
    private final int mRightPaneStartPx;
    private final int mLeftAvailablePx;
    private final int mRightAvailablePx;

    private VerticalHingeLayout(
            final int hostWidthPx,
            final int startPaddingPx,
            final int endPaddingPx,
            final int spacingPx,
            final int laneCount,
            final int leftLaneCount,
            final int leftPaneWidthPx,
            final int rightPaneStartPx,
            final int leftAvailablePx,
            final int rightAvailablePx) {
        mHostWidthPx = hostWidthPx;
        mStartPaddingPx = startPaddingPx;
        mEndPaddingPx = endPaddingPx;
        mSpacingPx = spacingPx;
        mLaneCount = laneCount;
        mLeftLaneCount = leftLaneCount;
        mLeftPaneWidthPx = leftPaneWidthPx;
        mRightPaneStartPx = rightPaneStartPx;
        mLeftAvailablePx = leftAvailablePx;
        mRightAvailablePx = rightAvailablePx;
    }

    /**
     * Computes the effective usable breadth across both panes of a separating vertical hinge for
     * adaptive lane-count sizing, or returns {@code fallbackBreadthPx} when no split hinge applies.
     *
     * @param hinge optional fold hinge bounds
     * @param verticalScroll {@code true} for vertical scrolling collections
     * @param adaptive {@code true} when lane count is computed adaptively
     * @param widthSpecified {@code true} when the breadth measure spec is not {@code UNSPECIFIED}
     * @param hostWidthPx total host width in pixels
     * @param startPaddingPx leading cross-axis padding in pixels
     * @param endPaddingPx trailing cross-axis padding in pixels
     * @param fallbackBreadthPx default padded breadth when no vertical separating hinge applies
     * @return effective breadth in pixels
     */
    public static long effectiveBreadth(
            @Nullable final FoldHingeBounds hinge,
            final boolean verticalScroll,
            final boolean adaptive,
            final boolean widthSpecified,
            final int hostWidthPx,
            final int startPaddingPx,
            final int endPaddingPx,
            final long fallbackBreadthPx) {
        if (!adaptive
                || !verticalScroll
                || !widthSpecified
                || hostWidthPx <= 0
                || hinge == null
                || hinge.isEmpty()
                || !hinge.isVerticalHinge()
                || !hinge.isSeparating()) {
            return fallbackBreadthPx;
        }
        final long leftAvail =
                Math.max(0L, (long) hinge.leftPaneWidth(hostWidthPx) - startPaddingPx);
        final int rightStart = hinge.rightPaneStart(hostWidthPx);
        final long rightAvail = Math.max(0L, (long) (hostWidthPx - endPaddingPx) - rightStart);
        if (leftAvail > 0L && rightAvail > 0L) {
            return leftAvail + rightAvail;
        }
        return fallbackBreadthPx;
    }

    /**
     * Resolves an immutable {@link VerticalHingeLayout} for {@code hinge}, or {@code null} when no
     * active separating vertical hinge splits the lanes across two nonempty panes.
     *
     * @param hinge optional fold hinge bounds
     * @param verticalScroll {@code true} for vertical scrolling
     * @param hostWidthPx host width in pixels
     * @param startPaddingPx leading breadth padding in pixels
     * @param endPaddingPx trailing breadth padding in pixels
     * @param spacingPx inter-lane cell spacing in pixels
     * @param laneCount total lane count
     * @return immutable hinge layout, or {@code null} when hinge splitting does not apply
     */
    @Nullable
    public static VerticalHingeLayout resolve(
            @Nullable final FoldHingeBounds hinge,
            final boolean verticalScroll,
            final int hostWidthPx,
            final int startPaddingPx,
            final int endPaddingPx,
            final int spacingPx,
            final int laneCount) {
        if (!verticalScroll
                || laneCount < 2
                || hostWidthPx <= 0
                || hinge == null
                || hinge.isEmpty()
                || !hinge.isVerticalHinge()
                || !hinge.isSeparating()) {
            return null;
        }
        final int leftPaneWidth = hinge.leftPaneWidth(hostWidthPx);
        final int rightPaneStart = hinge.rightPaneStart(hostWidthPx);
        final int leftLanes = hinge.computeLeftLaneCount(hostWidthPx, laneCount);
        return of(
                hostWidthPx,
                leftPaneWidth,
                rightPaneStart,
                startPaddingPx,
                endPaddingPx,
                spacingPx,
                laneCount,
                leftLanes);
    }

    /**
     * Builds an immutable {@link VerticalHingeLayout} from primitive pane dimensions, returning
     * {@code null} if either pane has non-positive available width or zero assigned lanes.
     *
     * @param hostWidthPx host width in pixels
     * @param leftPaneWidthPx left pane right edge in host pixels
     * @param rightPaneStartPx right pane start edge in host pixels
     * @param startPaddingPx leading breadth padding in pixels
     * @param endPaddingPx trailing breadth padding in pixels
     * @param spacingPx inter-lane spacing in pixels
     * @param laneCount total lane count ({@code >= 2})
     * @param leftLaneCount lanes assigned to the left pane in {@code [1, laneCount - 1]}
     * @return immutable hinge layout, or {@code null} when invalid/inactive
     */
    @Nullable
    public static VerticalHingeLayout of(
            final int hostWidthPx,
            final int leftPaneWidthPx,
            final int rightPaneStartPx,
            final int startPaddingPx,
            final int endPaddingPx,
            final int spacingPx,
            final int laneCount,
            final int leftLaneCount) {
        if (hostWidthPx <= 0 || laneCount < 2 || leftLaneCount < 1 || leftLaneCount >= laneCount) {
            return null;
        }
        final int safeSpacing = Math.max(0, spacingPx);
        final int leftAvail = leftPaneWidthPx - startPaddingPx;
        final int rightAvail = (hostWidthPx - endPaddingPx) - rightPaneStartPx;
        if (leftAvail <= 0 || rightAvail <= 0) {
            return null;
        }
        return new VerticalHingeLayout(
                hostWidthPx,
                startPaddingPx,
                endPaddingPx,
                safeSpacing,
                laneCount,
                leftLaneCount,
                leftPaneWidthPx,
                rightPaneStartPx,
                leftAvail,
                rightAvail);
    }

    /**
     * Returns the host width in pixels used to compute this layout.
     *
     * @return host width in pixels
     */
    public int hostWidthPx() {
        return mHostWidthPx;
    }

    /**
     * Returns the total lane count across both panes.
     *
     * @return total lane count
     */
    public int laneCount() {
        return mLaneCount;
    }

    /**
     * Returns the number of lanes allocated to the left pane.
     *
     * @return left pane lane count in {@code [1, laneCount() - 1]}
     */
    public int leftLaneCount() {
        return mLeftLaneCount;
    }

    /**
     * Returns the number of lanes allocated to the right pane.
     *
     * @return right pane lane count in {@code [1, laneCount() - 1]}
     */
    public int rightLaneCount() {
        return mLaneCount - mLeftLaneCount;
    }

    /**
     * Returns the available usable width inside the left pane after start padding.
     *
     * @return positive left pane width in pixels
     */
    public int leftAvailablePx() {
        return mLeftAvailablePx;
    }

    /**
     * Returns the available usable width inside the right pane before end padding.
     *
     * @return positive right pane width in pixels
     */
    public int rightAvailablePx() {
        return mRightAvailablePx;
    }

    /**
     * Returns the hinge width in pixels between the left and right panes.
     *
     * @return nonnegative hinge gap in pixels
     */
    public int hingeGapPx() {
        return Math.max(0, mRightPaneStartPx - mLeftPaneWidthPx);
    }

    /**
     * Clamps {@code lane} into the valid pane range dictated by {@code policy}.
     *
     * @param lane requested starting lane index
     * @param policy optional hinge span policy
     * @return clamped starting lane index in {@code [0, laneCount() - 1]}
     */
    public int clampStartLane(final int lane, @Nullable final HingeSpanPolicy policy) {
        final int clamped = Math.max(0, Math.min(mLaneCount - 1, lane));
        if (policy == HingeSpanPolicy.LEFT_PANE_ONLY) {
            return Math.min(clamped, mLeftLaneCount - 1);
        }
        if (policy == HingeSpanPolicy.RIGHT_PANE_ONLY) {
            return Math.max(clamped, mLeftLaneCount);
        }
        return clamped;
    }

    /**
     * Clamps the inclusive ending lane for an item starting at {@code startLane} with {@code span}
     * under {@code policy}.
     *
     * @param startLane clamped starting lane index
     * @param span requested lane span
     * @param policy optional hinge span policy
     * @return clamped inclusive ending lane index in {@code [startLane, laneCount() - 1]}
     */
    public int clampEndLane(
            final int startLane, final int span, @Nullable final HingeSpanPolicy policy) {
        final int rawEnd = Math.min(mLaneCount - 1, startLane + Math.max(1, span) - 1);
        if (policy == HingeSpanPolicy.LEFT_PANE_ONLY) {
            return Math.max(startLane, Math.min(rawEnd, mLeftLaneCount - 1));
        }
        if (policy == HingeSpanPolicy.RIGHT_PANE_ONLY) {
            return Math.max(startLane, Math.min(rawEnd, mLaneCount - 1));
        }
        return Math.max(startLane, rawEnd);
    }

    /**
     * Returns the leading X coordinate in host pixels of {@code lane}.
     *
     * @param lane zero-based lane index in {@code [0, laneCount())}
     * @return leading X coordinate in pixels
     */
    public int slotStart(final int lane) {
        final int clamped = Math.max(0, Math.min(mLaneCount - 1, lane));
        if (clamped < mLeftLaneCount) {
            final long pitch = (long) mLeftAvailablePx + mSpacingPx;
            return (int) (mStartPaddingPx + (pitch * clamped) / mLeftLaneCount);
        }
        final int rightLanes = mLaneCount - mLeftLaneCount;
        final int rightLaneIndex = clamped - mLeftLaneCount;
        final long pitch = (long) mRightAvailablePx + mSpacingPx;
        return (int) (mRightPaneStartPx + (pitch * rightLaneIndex) / rightLanes);
    }

    /**
     * Returns the exclusive trailing X coordinate in host pixels of {@code lane}.
     *
     * @param lane zero-based lane index in {@code [0, laneCount())}
     * @return trailing X coordinate in pixels
     */
    public int slotEnd(final int lane) {
        final int clamped = Math.max(0, Math.min(mLaneCount - 1, lane));
        final int start = slotStart(clamped);
        if (clamped < mLeftLaneCount) {
            final long pitch = (long) mLeftAvailablePx + mSpacingPx;
            final long end =
                    mStartPaddingPx + (pitch * (clamped + 1L)) / mLeftLaneCount - mSpacingPx;
            return (int) Math.max(start, end);
        }
        final int rightLanes = mLaneCount - mLeftLaneCount;
        final int rightLaneIndex = clamped - mLeftLaneCount;
        final long pitch = (long) mRightAvailablePx + mSpacingPx;
        final long end =
                mRightPaneStartPx + (pitch * (rightLaneIndex + 1L)) / rightLanes - mSpacingPx;
        return (int) Math.max(start, end);
    }

    /**
     * Computes the exact pixel width spanning {@code span} lanes starting at {@code startLane},
     * clamped to Android's maximum {@code MeasureSpec} size.
     *
     * @param startLane starting lane index
     * @param span lane span count
     * @return nonnegative pixel width
     */
    public int laneWidth(final int startLane, final int span) {
        final int clampedStart = Math.max(0, Math.min(mLaneCount - 1, startLane));
        final int clampedEnd =
                Math.max(
                        clampedStart,
                        Math.min(mLaneCount - 1, clampedStart + Math.max(1, span) - 1));
        final int size = slotEnd(clampedEnd) - slotStart(clampedStart);
        return Math.min(MAX_MEASURE_SPEC_SIZE, Math.max(0, size));
    }

    /**
     * Computes the exact pixel width spanning {@code span} lanes starting at {@code startLane}
     * after applying {@code policy}.
     *
     * @param startLane requested starting lane index
     * @param span requested lane span count
     * @param policy optional hinge span policy
     * @return nonnegative pixel width
     */
    public int laneWidth(
            final int startLane, final int span, @Nullable final HingeSpanPolicy policy) {
        final int clampedStart = clampStartLane(startLane, policy);
        final int clampedEnd = clampEndLane(clampedStart, span, policy);
        final int size = slotEnd(clampedEnd) - slotStart(clampedStart);
        return Math.min(MAX_MEASURE_SPEC_SIZE, Math.max(0, size));
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) return true;
        if (!(other instanceof VerticalHingeLayout)) return false;
        final VerticalHingeLayout that = (VerticalHingeLayout) other;
        return mHostWidthPx == that.mHostWidthPx
                && mStartPaddingPx == that.mStartPaddingPx
                && mEndPaddingPx == that.mEndPaddingPx
                && mSpacingPx == that.mSpacingPx
                && mLaneCount == that.mLaneCount
                && mLeftLaneCount == that.mLeftLaneCount
                && mLeftPaneWidthPx == that.mLeftPaneWidthPx
                && mRightPaneStartPx == that.mRightPaneStartPx
                && mLeftAvailablePx == that.mLeftAvailablePx
                && mRightAvailablePx == that.mRightAvailablePx;
    }

    @Override
    public int hashCode() {
        int result = mHostWidthPx;
        result = HASH_PRIME * result + mStartPaddingPx;
        result = HASH_PRIME * result + mEndPaddingPx;
        result = HASH_PRIME * result + mSpacingPx;
        result = HASH_PRIME * result + mLaneCount;
        result = HASH_PRIME * result + mLeftLaneCount;
        result = HASH_PRIME * result + mLeftPaneWidthPx;
        result = HASH_PRIME * result + mRightPaneStartPx;
        return result;
    }

    @Override
    public String toString() {
        return "VerticalHingeLayout{hostWidthPx="
                + mHostWidthPx
                + ", lanes="
                + mLeftLaneCount
                + "+"
                + rightLaneCount()
                + ", leftAvailablePx="
                + mLeftAvailablePx
                + ", rightAvailablePx="
                + mRightAvailablePx
                + ", hingeGapPx="
                + hingeGapPx()
                + '}';
    }
}
