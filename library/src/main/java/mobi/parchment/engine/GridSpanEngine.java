// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RestrictTo;
import java.util.Arrays;

/**
 * Pure-JVM grid lane sizing, span-group indexing, hinge-aware slot allocation, and cross-axis pixel
 * placement engine.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class GridSpanEngine {

    /** Policy allowing an item to span across a vertical fold hinge without restriction. */
    public static final int HINGE_SPAN_ACROSS = 0;

    /** Policy confining an item to the left pane of a vertical fold hinge. */
    public static final int HINGE_LEFT_PANE_ONLY = 1;

    /** Policy confining an item to the right pane of a vertical fold hinge. */
    public static final int HINGE_RIGHT_PANE_ONLY = 2;

    private static final int INITIAL_CAPACITY = 16;

    /** Pure-JVM lookup supplying per-position grid spans and optional hinge-pane constraints. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface SpanLookup {
        /**
         * Returns the number of lanes occupied by {@code position} in {@code [1, laneCount]}.
         *
         * @param position adapter item position
         * @param laneCount total available lanes
         * @return lane span in {@code [1, laneCount]}
         */
        int getSpanSize(int position, int laneCount);

        /**
         * Returns the hinge placement policy constant for {@code position}.
         *
         * @param position adapter item position
         * @param laneCount total available lanes
         * @return one of {@link #HINGE_SPAN_ACROSS}, {@link #HINGE_LEFT_PANE_ONLY}, or {@link
         *     #HINGE_RIGHT_PANE_ONLY}
         */
        int getHingeSpanPolicy(int position, int laneCount);
    }

    private final int mBreadthPx;
    private final int mSpacingPx;
    private final int mEffectiveSpacingPx;
    private final int mLaneCount;
    private final int mLeftLanes;
    private final int mBaseLaneWidthPx;
    private final int mExtraLanePixels;
    @Nullable private final SpanLookup mLookup;

    private long[] mEnds;
    private int[] mSpanSizes;
    private byte[] mPolicies;
    private int mCount;

    private GridSpanEngine(
            final int breadthPx,
            final int spacingPx,
            final int laneCount,
            final int leftLanes,
            @Nullable final SpanLookup lookup) {
        if (laneCount < 1) {
            throw new IllegalArgumentException("Lane count must be positive");
        }
        mBreadthPx = Math.max(0, breadthPx);
        mSpacingPx = Math.max(0, spacingPx);
        mLaneCount = laneCount;
        mLeftLanes = leftLanes >= 1 && leftLanes < laneCount ? leftLanes : 0;
        mLookup = lookup;

        final int sparePixels = Math.max(0, mBreadthPx - mLaneCount);
        final int maxGap = mLaneCount > 1 ? sparePixels / (mLaneCount - 1) : 0;
        mEffectiveSpacingPx = Math.min(mSpacingPx, maxGap);
        final int spacingTotal = mEffectiveSpacingPx * (mLaneCount - 1);
        final int usable = mBreadthPx - spacingTotal;
        mBaseLaneWidthPx = usable / mLaneCount;
        mExtraLanePixels = usable % mLaneCount;

        if (lookup != null) {
            mEnds = new long[INITIAL_CAPACITY];
            if (mLeftLanes > 0) {
                mSpanSizes = new int[INITIAL_CAPACITY];
                mPolicies = new byte[INITIAL_CAPACITY];
            }
        }
    }

    /**
     * Resolves an adaptive lane count from available breadth, minimum lane breadth, and spacing.
     *
     * @param breadthPx available padded breadth in pixels
     * @param minLaneSizePx positive minimum lane size in pixels
     * @param spacingPx nonnegative inter-lane spacing in pixels
     * @return resolved lane count {@code >= 1}
     */
    public static int resolveAdaptiveLaneCount(
            final int breadthPx, final int minLaneSizePx, final int spacingPx) {
        if (minLaneSizePx < 1) {
            throw new IllegalArgumentException("Minimum lane size must be positive");
        }
        if (spacingPx < 0) {
            throw new IllegalArgumentException("Adaptive lanes require nonnegative spacing");
        }
        final long clampedBreadth = Math.max(0L, breadthPx);
        final long pitch = (long) minLaneSizePx + spacingPx;
        final long count = (clampedBreadth + spacingPx) / pitch;
        return (int) Math.max(1L, count);
    }

    /**
     * Creates a fixed-lane grid span engine.
     *
     * @param breadthPx available padded cross-axis breadth in pixels
     * @param spacingPx nonnegative cross-axis spacing in pixels
     * @param fixedLanes positive fixed lane count
     * @param lookup optional custom span lookup, or {@code null} for uniform 1-lane items
     * @return configured {@link GridSpanEngine}
     */
    @NonNull
    public static GridSpanEngine fixed(
            final int breadthPx,
            final int spacingPx,
            final int fixedLanes,
            @Nullable final SpanLookup lookup) {
        if (fixedLanes < 1) {
            throw new IllegalArgumentException("Lane count must be positive");
        }
        return new GridSpanEngine(breadthPx, spacingPx, fixedLanes, 0, lookup);
    }

    /**
     * Creates an adaptive-lane grid span engine resolving lane count from {@code minLaneSizePx}.
     *
     * @param breadthPx available padded cross-axis breadth in pixels
     * @param spacingPx nonnegative cross-axis spacing in pixels
     * @param minLaneSizePx positive minimum lane breadth in pixels
     * @param lookup optional custom span lookup, or {@code null} for uniform 1-lane items
     * @return configured {@link GridSpanEngine}
     */
    @NonNull
    public static GridSpanEngine adaptive(
            final int breadthPx,
            final int spacingPx,
            final int minLaneSizePx,
            @Nullable final SpanLookup lookup) {
        final int resolved = resolveAdaptiveLaneCount(breadthPx, minLaneSizePx, spacingPx);
        return new GridSpanEngine(breadthPx, spacingPx, resolved, 0, lookup);
    }

    /**
     * Creates a hinge-aware grid span engine partitioning lanes across a vertical fold.
     *
     * @param breadthPx available padded cross-axis breadth in pixels
     * @param spacingPx nonnegative cross-axis spacing in pixels
     * @param laneCount positive total lane count
     * @param leftPaneLanes number of lanes allocated to the left pane ({@code 0} disables split)
     * @param lookup optional custom span lookup, or {@code null} for uniform 1-lane items
     * @return configured {@link GridSpanEngine}
     */
    @NonNull
    public static GridSpanEngine withHinge(
            final int breadthPx,
            final int spacingPx,
            final int laneCount,
            final int leftPaneLanes,
            @Nullable final SpanLookup lookup) {
        return new GridSpanEngine(breadthPx, spacingPx, laneCount, leftPaneLanes, lookup);
    }

    /**
     * Returns the configured cross-axis breadth in pixels.
     *
     * @return nonnegative breadth in pixels
     */
    public int breadthPx() {
        return mBreadthPx;
    }

    /**
     * Returns the configured cross-axis spacing in pixels. Placement reduces the gap when necessary
     * to reserve a pixel for each lane. If lanes outnumber pixels, trailing lanes share the last
     * available pixel.
     *
     * @return nonnegative spacing in pixels
     */
    public int spacingPx() {
        return mSpacingPx;
    }

    /**
     * Returns the resolved number of grid lanes.
     *
     * @return positive lane count
     */
    public int laneCount() {
        return mLaneCount;
    }

    /**
     * Returns the number of lanes assigned to the left hinge pane, or {@code 0} when unsplit.
     *
     * @return left-pane lane count
     */
    public int leftPaneLaneCount() {
        return mLeftLanes;
    }

    /**
     * Discards cached span positions from {@code position} onward.
     *
     * @param position first invalidated adapter position
     */
    public void invalidateFrom(final int position) {
        if (mLookup == null) {
            return;
        }
        mCount = Math.min(mCount, Math.max(0, position));
    }

    /**
     * Re-checks cached spans in {@code [first, end)} and invalidates from the first change.
     *
     * @param first inclusive start position
     * @param end exclusive end position
     * @return {@code true} if any cached span or hinge policy changed
     */
    public boolean invalidateChanges(final int first, final int end) {
        if (mLookup == null) {
            return false;
        }
        final int start = Math.max(0, first);
        final int cachedEnd = Math.min(end, mCount);
        for (int position = start; position < cachedEnd; position++) {
            final int rawSpan = readSpan(position);
            if (mLeftLanes > 0) {
                final byte policy = readPolicy(position);
                final int effective = effectiveSpan(rawSpan, policy);
                if (effective != mSpanSizes[position] || policy != mPolicies[position]) {
                    invalidateFrom(position);
                    return true;
                }
            } else if (rawSpan != span(position)) {
                invalidateFrom(position);
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the zero-based band (row/column group) index containing {@code position}.
     *
     * @param position nonnegative adapter position
     * @return zero-based band index
     */
    public int band(final int position) {
        if (mLookup == null) {
            return position / mLaneCount;
        }
        return (int) ((end(position) - 1L) / mLaneCount);
    }

    /**
     * Returns the starting lane index of {@code position} within its band.
     *
     * @param position nonnegative adapter position
     * @return lane index in {@code [0, laneCount())}
     */
    public int lane(final int position) {
        if (mLookup == null) {
            return position % mLaneCount;
        }
        final long itemEnd = end(position);
        if (mLeftLanes > 0) {
            final int laneEnd = (int) ((itemEnd - 1L) % mLaneCount) + 1;
            return laneEnd - mSpanSizes[position];
        }
        final long bandStart = ((itemEnd - 1L) / mLaneCount) * mLaneCount;
        final long previous = position == 0 ? 0L : end(position - 1);
        return (int) Math.max(0L, previous - bandStart);
    }

    /**
     * Returns the effective lane span of {@code position}.
     *
     * @param position nonnegative adapter position
     * @return lane span in {@code [1, laneCount()]}
     */
    public int span(final int position) {
        if (mLookup == null) {
            return 1;
        }
        final long itemEnd = end(position);
        if (mLeftLanes > 0) {
            return mSpanSizes[position];
        }
        final int laneEnd = (int) ((itemEnd - 1L) % mLaneCount) + 1;
        return laneEnd - lane(position);
    }

    /**
     * Returns the total number of bands required to place {@code itemCount} items.
     *
     * @param itemCount nonnegative adapter item count
     * @return total band count
     */
    public int bandCount(final int itemCount) {
        if (itemCount <= 0) {
            return 0;
        }
        if (mLookup == null) {
            return (itemCount - 1) / mLaneCount + 1;
        }
        return band(itemCount - 1) + 1;
    }

    /**
     * Returns the first adapter position placed in {@code bandIndex}, or {@code itemCount} if past
     * the final occupied band.
     *
     * @param bandIndex nonnegative band index
     * @param itemCount nonnegative adapter item count
     * @return first adapter position in {@code bandIndex}
     */
    public int firstInBand(final int bandIndex, final int itemCount) {
        if (bandIndex <= 0 || itemCount <= 0) {
            return 0;
        }
        if (mLookup == null) {
            final long raw = (long) bandIndex * (long) mLaneCount;
            return (int) Math.min(raw, itemCount);
        }
        final long firstSlot = (long) bandIndex * (long) mLaneCount + 1L;
        while (mCount < itemCount && (mCount == 0 || mEnds[mCount - 1] < firstSlot)) {
            append();
        }
        final int limit = Math.min(itemCount, mCount);
        final int found = Arrays.binarySearch(mEnds, 0, limit, firstSlot);
        return found < 0 ? ~found : found;
    }

    /**
     * Returns the leading cross-axis pixel offset of {@code laneIndex} within the padded breadth.
     *
     * @param laneIndex lane index in {@code [0, laneCount())}
     * @return leading pixel offset
     */
    public int laneLeft(final int laneIndex) {
        if (mBaseLaneWidthPx == 0) {
            final int lastPixel = Math.max(0, mBreadthPx - 1);
            return Math.min(laneIndex, lastPixel);
        }
        final int stride = mBaseLaneWidthPx + mEffectiveSpacingPx;
        return laneIndex * stride + Math.min(laneIndex, mExtraLanePixels);
    }

    /**
     * Returns the pixel span occupied by {@code spanCount} contiguous lanes starting at {@code
     * laneIndex}, including internal cross-axis gaps.
     *
     * @param laneIndex starting lane index
     * @param spanCount number of spanned lanes
     * @return positive pixel width
     */
    public int spanWidth(final int laneIndex, final int spanCount) {
        final int extraCount =
                Math.max(
                        0,
                        Math.min(laneIndex + spanCount, mExtraLanePixels)
                                - Math.min(laneIndex, mExtraLanePixels));
        final int total = spanCount * mBaseLaneWidthPx + extraCount;
        return Math.max(1, total + mEffectiveSpacingPx * (spanCount - 1));
    }

    private long end(final int position) {
        if (position < 0) {
            throw new IllegalArgumentException("Invalid grid span position " + position);
        }
        while (mCount <= position) {
            append();
        }
        return mEnds[position];
    }

    private int readSpan(final int position) {
        final int span = mLookup.getSpanSize(position, mLaneCount);
        if (span < 1 || span > mLaneCount) {
            throw new IllegalArgumentException(
                    "Span "
                            + span
                            + " at position "
                            + position
                            + " must be between 1 and "
                            + mLaneCount);
        }
        return span;
    }

    private byte readPolicy(final int position) {
        final int policy = mLookup.getHingeSpanPolicy(position, mLaneCount);
        if (policy == HINGE_LEFT_PANE_ONLY) {
            return HINGE_LEFT_PANE_ONLY;
        }
        if (policy == HINGE_RIGHT_PANE_ONLY) {
            return HINGE_RIGHT_PANE_ONLY;
        }
        return HINGE_SPAN_ACROSS;
    }

    private int effectiveSpan(final int rawSpan, final byte policy) {
        if (mLeftLanes <= 0) {
            return rawSpan;
        }
        if (policy == HINGE_LEFT_PANE_ONLY) {
            return Math.min(rawSpan, mLeftLanes);
        }
        if (policy == HINGE_RIGHT_PANE_ONLY) {
            return Math.min(rawSpan, mLaneCount - mLeftLanes);
        }
        return rawSpan;
    }

    private void append() {
        final int rawSpan = readSpan(mCount);
        final byte policy = mLeftLanes > 0 ? readPolicy(mCount) : HINGE_SPAN_ACROSS;
        final int span = effectiveSpan(rawSpan, policy);
        if (mCount == mEnds.length) {
            final long capacity = (long) mCount + mCount / 2;
            final int nextCapacity = (int) Math.min(Integer.MAX_VALUE, capacity);
            mEnds = Arrays.copyOf(mEnds, nextCapacity);
            if (mLeftLanes > 0) {
                mSpanSizes = Arrays.copyOf(mSpanSizes, nextCapacity);
                mPolicies = Arrays.copyOf(mPolicies, nextCapacity);
            }
        }
        final long previous = mCount == 0 ? 0L : mEnds[mCount - 1];
        final long start;
        if (mLeftLanes <= 0 || policy == HINGE_SPAN_ACROSS) {
            final int remaining = mLaneCount - (int) (previous % mLaneCount);
            start = span > remaining ? previous + remaining : previous;
        } else {
            final int cursorInBand = (int) (previous % mLaneCount);
            final long bandStart = previous - cursorInBand;
            if (policy == HINGE_LEFT_PANE_ONLY) {
                start = span <= mLeftLanes - cursorInBand ? previous : bandStart + mLaneCount;
            } else {
                if (cursorInBand < mLeftLanes) {
                    start = bandStart + mLeftLanes;
                } else if (span <= mLaneCount - cursorInBand) {
                    start = previous;
                } else {
                    start = bandStart + mLaneCount + mLeftLanes;
                }
            }
        }
        if (mLeftLanes > 0) {
            mSpanSizes[mCount] = span;
            mPolicies[mCount] = policy;
        }
        mEnds[mCount++] = start + span;
    }
}
