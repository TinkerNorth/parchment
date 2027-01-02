// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RestrictTo;

/**
 * Pure-JVM masonry and justified spatial layout engine exposing a zero-allocation primitive
 * visible-window query API.
 *
 * <p>Callers query visible items via {@link #queryVisible(long, long, int)} + {@link
 * #visibleCount()} + {@link #visiblePosition(int)} (or copy into a reusable primitive buffer via
 * {@link #collectVisible(long, long, int, int[])}) and read geometry through primitive accessors
 * ({@link #itemStart(int)}, {@link #itemEnd(int)}, {@link #itemMainSize(int)}, {@link
 * #itemCrossStart(int)}, {@link #itemCrossSize(int)}, {@link #itemLane(int)}, {@link
 * #itemRow(int)}) with {@code 0 B/op} steady-state heap allocation.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class SpatialIndexEngine {

    /** Lookahead horizon in rows used by the justified Knuth-Plass packer. */
    public static final double JUSTIFIED_HORIZON_ROWS = JustifiedKernel.HORIZON_ROWS;

    /** Maximum lookahead window in items used by the justified Knuth-Plass packer. */
    public static final int JUSTIFIED_MAX_HORIZON_ITEMS = JustifiedKernel.MAX_HORIZON_ITEMS;

    /** Pure-JVM provider supplying positive finite width-to-height aspect ratios per position. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface AspectRatioLookup extends SpatialKernel.RatioLookup {}

    private final SpatialKernel mKernel;
    private final int mWidthPx;
    private int mLastVisibleCount;

    private SpatialIndexEngine(final SpatialKernel kernel, final int widthPx) {
        mKernel = kernel;
        mWidthPx = widthPx;
    }

    /**
     * Creates a masonry spatial layout index engine.
     *
     * @param ratios optional aspect ratio provider ({@code null} defaults to {@code 1.0f})
     * @param widthPx nonnegative content breadth in pixels
     * @param columns positive requested column count
     * @param horizontalGapPx nonnegative inter-column gap in pixels
     * @param verticalGapPx nonnegative vertical gap between stacked tiles in pixels
     * @return configured masonry {@link SpatialIndexEngine}
     */
    @NonNull
    public static SpatialIndexEngine masonry(
            @Nullable final AspectRatioLookup ratios,
            final int widthPx,
            final int columns,
            final int horizontalGapPx,
            final int verticalGapPx) {
        return masonry(ratios, widthPx, columns, horizontalGapPx, verticalGapPx, null);
    }

    /**
     * Creates a masonry index with a host-specific height limit for each column width.
     *
     * @param ratios optional aspect ratio provider
     * @param widthPx nonnegative content breadth in pixels
     * @param columns positive requested column count
     * @param horizontalGapPx nonnegative inter-column gap in pixels
     * @param verticalGapPx nonnegative gap between stacked tiles in pixels
     * @param limit immutable host limit, or null for the default Android measured size
     * @return configured masonry index
     */
    @NonNull
    public static SpatialIndexEngine masonry(
            @Nullable final AspectRatioLookup ratios,
            final int widthPx,
            final int columns,
            final int horizontalGapPx,
            final int verticalGapPx,
            @Nullable final TileExtentLimit limit) {
        return masonry(ratios, widthPx, columns, horizontalGapPx, verticalGapPx, limit, 0);
    }

    /**
     * Creates a masonry index with a host-specific height limit and an initial backing-array
     * capacity hint to avoid repeated array reallocations when repacking a known prefix.
     *
     * @param ratios optional aspect ratio provider
     * @param widthPx nonnegative content breadth in pixels
     * @param columns positive requested column count
     * @param horizontalGapPx nonnegative inter-column gap in pixels
     * @param verticalGapPx nonnegative vertical gap between stacked tiles in pixels
     * @param limit immutable host limit, or null for the default Android measured size
     * @param initialCapacity expected packed item count hint ({@code <= 0} uses default capacity)
     * @return configured masonry index
     */
    @NonNull
    public static SpatialIndexEngine masonry(
            @Nullable final AspectRatioLookup ratios,
            final int widthPx,
            final int columns,
            final int horizontalGapPx,
            final int verticalGapPx,
            @Nullable final TileExtentLimit limit,
            final int initialCapacity) {
        final MasonryKernel kernel =
                new MasonryKernel(
                        ratios,
                        widthPx,
                        columns,
                        horizontalGapPx,
                        verticalGapPx,
                        limit,
                        initialCapacity);
        return new SpatialIndexEngine(kernel, widthPx);
    }

    /**
     * Creates a justified row-packing spatial layout index engine.
     *
     * @param ratios optional aspect ratio provider ({@code null} defaults to {@code 1.0f})
     * @param widthPx nonnegative content breadth in pixels
     * @param targetRowHeightPx positive target row height in pixels
     * @param gapPx nonnegative uniform tile gap in pixels
     * @return configured justified {@link SpatialIndexEngine}
     */
    @NonNull
    public static SpatialIndexEngine justified(
            @Nullable final AspectRatioLookup ratios,
            final int widthPx,
            final int targetRowHeightPx,
            final int gapPx) {
        return justified(ratios, widthPx, targetRowHeightPx, gapPx, null);
    }

    /**
     * Creates a justified index with a host-specific height limit for each row.
     *
     * <p>The limit callback may read packed geometry. Packing more items from that callback or
     * invalidating the row being measured throws {@link IllegalStateException}. Invalidation takes
     * effect even if the callback throws.
     *
     * @param ratios optional aspect ratio provider
     * @param widthPx nonnegative content breadth in pixels
     * @param targetRowHeightPx positive target row height in pixels
     * @param gapPx nonnegative uniform tile gap in pixels
     * @param limit immutable host limit, or null for the default Android measured size
     * @return configured justified index
     */
    @NonNull
    public static SpatialIndexEngine justified(
            @Nullable final AspectRatioLookup ratios,
            final int widthPx,
            final int targetRowHeightPx,
            final int gapPx,
            @Nullable final TileExtentLimit limit) {
        final JustifiedKernel kernel =
                new JustifiedKernel(ratios, widthPx, targetRowHeightPx, gapPx, limit);
        return new SpatialIndexEngine(kernel, widthPx);
    }

    /**
     * Returns the configured content width in pixels.
     *
     * @return nonnegative content width in pixels
     */
    public int widthPx() {
        return mWidthPx;
    }

    /**
     * Returns the effective number of columns packed so far.
     *
     * @return nonnegative column count
     */
    public int columnCount() {
        return mKernel.columnCount();
    }

    /**
     * Returns the number of items packed so far.
     *
     * @return nonnegative packed item count
     */
    public int packedCount() {
        return mKernel.packedCount();
    }

    /**
     * Returns the number of rows packed so far.
     *
     * @return nonnegative packed row count
     */
    public int knownRowCount() {
        return mKernel.knownRowCount();
    }

    /**
     * Returns the total packed content extent along the scroll axis in pixels.
     *
     * @return nonnegative packed extent in pixels
     */
    public long totalExtent() {
        return mKernel.knownHeight();
    }

    /**
     * Ensures layout geometry is packed through at least {@code position}.
     *
     * @param position target item position
     * @param itemCount total adapter item count
     */
    public void ensurePosition(final int position, final int itemCount) {
        mKernel.ensurePosition(position, itemCount);
    }

    /**
     * Ensures layout geometry is packed through at least pixel coordinate {@code endPixel}.
     *
     * @param endPixel scroll-axis end coordinate in pixels
     * @param itemCount total adapter item count
     */
    public void ensureThrough(final long endPixel, final int itemCount) {
        mKernel.ensureThrough(endPixel, itemCount);
    }

    /**
     * Clamps {@code position} into {@code [0, itemCount)}, ensures it is packed, and returns its
     * leading scroll-axis coordinate in pixels.
     *
     * @param position desired adapter position
     * @param itemCount total adapter item count
     * @return leading pixel coordinate, or {@code 0} when empty or zero-width
     */
    public long topOf(final int position, final int itemCount) {
        if (itemCount <= 0 || mWidthPx <= 0) {
            return 0L;
        }
        final int bounded = Math.max(0, Math.min(position, itemCount - 1));
        mKernel.ensurePosition(bounded, itemCount);
        return mKernel.top(bounded);
    }

    /**
     * Queries all items intersecting {@code [viewportStart, viewportEnd)} without allocating on the
     * heap, populating the internal primitive visible slot view readable via {@link
     * #visibleCount()} and {@link #visiblePosition(int)}.
     *
     * @param viewportStart inclusive leading viewport pixel
     * @param viewportEnd exclusive trailing viewport pixel
     * @param itemCount total adapter item count
     * @return number of visible items
     */
    public int queryVisible(final long viewportStart, final long viewportEnd, final int itemCount) {
        final int count = mKernel.collectVisible(viewportStart, viewportEnd, itemCount);
        mLastVisibleCount = count;
        return count;
    }

    /**
     * Queries all items intersecting {@code [viewportStart, viewportEnd)} and writes up to {@code
     * outPositions.length} visible adapter positions into the caller-supplied reusable array with
     * zero heap allocation.
     *
     * @param viewportStart inclusive leading viewport pixel
     * @param viewportEnd exclusive trailing viewport pixel
     * @param itemCount total adapter item count
     * @param outPositions optional reusable destination buffer, or {@code null} to query only
     * @return total number of visible items (may exceed {@code outPositions.length})
     */
    public int collectVisible(
            final long viewportStart,
            final long viewportEnd,
            final int itemCount,
            @Nullable final int[] outPositions) {
        final int count = queryVisible(viewportStart, viewportEnd, itemCount);
        if (outPositions != null && count > 0) {
            final int copyCount = Math.min(count, outPositions.length);
            for (int slot = 0; slot < copyCount; slot++) {
                outPositions[slot] = mKernel.visiblePosition(slot);
            }
        }
        return count;
    }

    /**
     * Returns the visible item count produced by the most recent {@link #queryVisible(long, long,
     * int)} or {@link #collectVisible(long, long, int, int[])} call.
     *
     * @return nonnegative visible item count
     */
    public int visibleCount() {
        return mLastVisibleCount;
    }

    /**
     * Returns the adapter position for visible slot {@code slot} in {@code [0, visibleCount())}.
     *
     * @param slot zero-based visible slot index
     * @return adapter item position
     */
    public int visiblePosition(final int slot) {
        return mKernel.visiblePosition(slot);
    }

    /**
     * Returns the leading scroll-axis coordinate (top) of packed {@code position} in pixels.
     *
     * @param position packed adapter item position
     * @return leading coordinate in pixels
     */
    public long itemStart(final int position) {
        return mKernel.top(position);
    }

    /**
     * Returns the trailing scroll-axis coordinate (bottom) of packed {@code position} in pixels.
     *
     * @param position packed adapter item position
     * @return trailing coordinate in pixels
     */
    public long itemEnd(final int position) {
        return mKernel.bottom(position);
    }

    /**
     * Returns the scroll-axis extent (height) of packed {@code position} clamped to at least {@code
     * 1} pixel.
     *
     * @param position packed adapter item position
     * @return positive scroll-axis size in pixels
     */
    public int itemMainSize(final int position) {
        final long span = mKernel.bottom(position) - mKernel.top(position);
        if (span <= 1L) {
            return 1;
        }
        return span >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) span;
    }

    /**
     * Returns the leading cross-axis coordinate (left) of packed {@code position} in pixels.
     *
     * @param position packed adapter item position
     * @return cross-axis start coordinate in pixels
     */
    public int itemCrossStart(final int position) {
        return mKernel.left(position);
    }

    /**
     * Returns the cross-axis extent (width) of packed {@code position} in pixels.
     *
     * @param position packed adapter item position
     * @return cross-axis size in pixels
     */
    public int itemCrossSize(final int position) {
        return mKernel.width(position);
    }

    /**
     * Returns the cross-axis lane (column) index of packed {@code position}.
     *
     * @param position packed adapter item position
     * @return zero-based lane index
     */
    public int itemLane(final int position) {
        return mKernel.lane(position);
    }

    /**
     * Returns the row ordinal of packed {@code position}.
     *
     * @param position packed adapter item position
     * @return zero-based row ordinal
     */
    public int itemRow(final int position) {
        return mKernel.row(position);
    }

    /**
     * Resolves the anchor item position nearest to scroll coordinate {@code pixel} when {@code
     * pixel} falls inside an inter-item gap.
     *
     * @param pixel scroll-axis pixel coordinate
     * @param itemCount total adapter item count
     * @return anchor item position, or {@code -1} when unavailable
     */
    public int gapAnchor(final long pixel, final int itemCount) {
        return mKernel.gapAnchor(pixel, itemCount);
    }

    /**
     * Discards packed geometry from {@code position} onward.
     *
     * @param position first invalidated adapter position
     */
    public void invalidateFrom(final int position) {
        mLastVisibleCount = 0;
        mKernel.invalidateFrom(position);
    }

    /**
     * Invalidates a half-open position range {@code [firstPosition, endPosition)}, using lazy
     * coupling when {@code structureChanged} is {@code false} and supported by the backing kernel.
     *
     * @param firstPosition inclusive first changed position
     * @param endPosition exclusive end changed position
     * @param structureChanged {@code true} if item counts or ordering changed
     */
    public void invalidateRange(
            final int firstPosition, final int endPosition, final boolean structureChanged) {
        mLastVisibleCount = 0;
        mKernel.invalidateRange(firstPosition, endPosition, structureChanged);
    }

    /**
     * Returns the masonry item at {@code (lane, row)}, or {@code -1} when unavailable or backed by
     * a justified index.
     *
     * @param lane zero-based lane index
     * @param row zero-based row index within {@code lane}
     * @param itemCount total adapter item count
     * @return adapter item position, or {@code -1}
     */
    public int positionInLane(final int lane, final int row, final int itemCount) {
        return mKernel.positionInLane(lane, row, itemCount);
    }

    /**
     * Returns the masonry row nearest to {@code y} in {@code lane}, or {@code -1} when unavailable
     * or backed by a justified index.
     *
     * @param lane zero-based lane index
     * @param y scroll-axis pixel coordinate
     * @param itemCount total adapter item count
     * @return zero-based row ordinal, or {@code -1}
     */
    public int rowNear(final int lane, final long y, final int itemCount) {
        return mKernel.rowNear(lane, y, itemCount);
    }

    /**
     * Returns the first adapter position in justified {@code row}, or {@code -1} when unavailable
     * or backed by a masonry index.
     *
     * @param row zero-based row index
     * @param itemCount total adapter item count
     * @return first item position in {@code row}, or {@code -1}
     */
    public int firstInRow(final int row, final int itemCount) {
        return mKernel.firstInRow(row, itemCount);
    }

    /**
     * Returns the exclusive end adapter position of justified {@code row}, or {@code -1} when
     * unavailable or backed by a masonry index.
     *
     * @param row zero-based row index
     * @param itemCount total adapter item count
     * @return exclusive end item position in {@code row}, or {@code -1}
     */
    public int endOfRow(final int row, final int itemCount) {
        return mKernel.endOfRow(row, itemCount);
    }
}
