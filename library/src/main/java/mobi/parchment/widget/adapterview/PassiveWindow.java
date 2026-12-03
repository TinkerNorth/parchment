// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** A contiguous window of distinct occurrences with half-open clip admission. */
final class PassiveWindow<Cell> {
    private final LayoutManager<Cell> mLayout;
    private final SceneGeometry<Cell> mGeometry;
    private long mFirst;
    private long mStart;
    private int mSize;
    private int mCount;

    PassiveWindow(final LayoutManager<Cell> layout, final SceneGeometry<Cell> geometry) {
        mLayout = layout;
        mGeometry = geometry;
    }

    int size() {
        return mSize;
    }

    int ordinal(final long occurrence) {
        return (int) Math.floorMod(occurrence, (long) mCount);
    }

    int first() {
        return ordinal(mFirst);
    }

    int start() {
        return (int) mStart;
    }

    void locate(
            final long seed,
            final long start,
            final boolean single,
            final boolean wrap,
            final int clipStart,
            final int clipEnd,
            final int line) {
        mCount = mGeometry.count();
        mSize = 0;
        if (mCount == 0 || clipEnd <= clipStart) return;
        mFirst = seed;
        mStart = start;
        if (single) {
            final long extent = extent(seed);
            if (extent > 0 && start < clipEnd && start + extent > clipStart) mSize = 1;
            return;
        }
        final long seedExtent = extent(seed);
        if (seedExtent < 0) return;
        if ((start > clipEnd || start + seedExtent <= clipStart) && mGeometry.indexed()) {
            seek(clipStart, wrap);
        }
        final long earliest = wrap ? mFirst - mCount : 0;
        final long startAfterPreviousClipEdge = (long) clipStart + mGeometry.spacing();
        while (mFirst > earliest && mStart > startAfterPreviousClipEdge) {
            final long step = step(mFirst - 1);
            if (step < 0) return;
            mStart -= step;
            mFirst--;
        }
        final long limit = wrap ? mFirst + 2L * mCount : mCount;
        findIntersecting(limit, clipStart, clipEnd, line);
    }

    private void seek(final int clipStart, final boolean wrap) {
        final long origin = mLayout.getIndexedCellStart(ordinal(mFirst));
        long pixel = origin + clipStart - mStart;
        if (wrap) {
            final long cycle = mLayout.getIndexedCellStart(mCount);
            if (cycle <= 0) return;
            pixel = Math.floorMod(pixel, cycle);
        }
        final int cell = mLayout.findIndexedCell(pixel + mGeometry.spacing() + 1, mCount);
        mFirst = cell;
        mStart = mLayout.getIndexedCellStart(cell) - pixel + clipStart;
    }

    private void findIntersecting(
            final long limit, final int clipStart, final int clipEnd, final int line) {
        long cursor = mStart;
        long lastVisible = mFirst - 1;
        long cycle = 0;
        for (long occurrence = mFirst; occurrence < limit && cursor < clipEnd; occurrence++) {
            final long extent = extent(occurrence);
            if (extent < 0) return;
            if (occurrence == mFirst + mCount) cycle = cursor - mStart;
            if (extent > 0 && cursor + extent > clipStart) {
                if (lastVisible < mFirst) {
                    mFirst = occurrence;
                    mStart = cursor;
                }
                lastVisible = occurrence;
            }
            if (occurrence + 1 < limit) cursor += step(occurrence, extent);
        }
        chooseDistinctOccurrences(lastVisible, cycle, line);
    }

    private void chooseDistinctOccurrences(long last, final long cycle, final int line) {
        while (last >= mFirst + mCount) {
            final long extent = extent(mFirst);
            if (extent < 0) return;
            final long distance = 2L * (mStart - line) + extent;
            if (extent > 0 && Math.abs(distance) <= Math.abs(distance + 2L * cycle)) {
                last = mFirst + mCount - 1;
                break;
            }
            mStart += step(mFirst, extent);
            mFirst++;
        }
        mSize = (int) Math.max(0, last - mFirst + 1);
    }

    private long extent(final long occurrence) {
        return mGeometry.extent(ordinal(occurrence));
    }

    private long step(final long occurrence) {
        final long extent = extent(occurrence);
        return extent < 0 ? -1 : step(occurrence, extent);
    }

    private long step(final long occurrence, final long extent) {
        final long step = extent + mGeometry.spacing();
        if (step < 0) {
            throw new IllegalArgumentException(
                    "Background cell starts decrease at scene " + ordinal(occurrence));
        }
        return step;
    }
}
