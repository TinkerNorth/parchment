// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * A finite sequence of focal arrangements. Intermediate card edges interpolate in logical pixels.
 */
final class CarouselGeometry {
    private final int mWidth;
    private final int mCount;
    private final int mLarge;
    private final int mFullWidth;
    private final int mGap;
    private final int mPeek;
    private final int mMargin;

    CarouselGeometry(
            final int width,
            final int spacing,
            final int preferred,
            final int preview,
            final boolean multi,
            final int count) {
        mWidth = Math.max(0, width);
        mCount = count;
        mGap = count < 2 ? 0 : Math.min(spacing, Math.max(0, mWidth - 2));
        final int maxPeek = multi ? Math.min(preview, preferred - 1) : preview;
        final int requestedPeek =
                Math.min(maxPeek, Math.min(mWidth / 3, Math.max(0, mWidth - mGap - 1)));
        final int lanes = multi ? (int) ((mWidth - requestedPeek) / (preferred + (long) mGap)) : 1;
        mLarge = Math.min(mCount, Math.max(1, lanes));
        if (mLarge == 0 || mWidth == 0) {
            mFullWidth = 0;
            mPeek = 0;
            mMargin = 0;
        } else if (mLarge == mCount) {
            final int space = mWidth - (mLarge - 1) * mGap;
            mFullWidth = space / mLarge;
            mMargin = (space % mLarge) / 2;
            mPeek = 0;
        } else {
            mFullWidth = (mWidth - requestedPeek - mLarge * mGap) / mLarge;
            final int remainder = mWidth - mLarge * (mFullWidth + mGap);
            mPeek = Math.min(remainder, Math.min(maxPeek, mFullWidth));
            mMargin = (remainder - mPeek) / 2;
        }
    }

    int fullWidth() {
        return mFullWidth;
    }

    int largeCount() {
        return mLarge;
    }

    int step() {
        return mFullWidth + mGap;
    }

    long maxScroll() {
        return (long) (mCount - mLarge) * step();
    }

    long clamp(final long scroll) {
        return Math.max(0L, Math.min(maxScroll(), scroll));
    }

    long focalScroll(final int position) {
        return clamp((long) position * step());
    }

    long scrollForEdge(final int position, final int physicalEdge, final boolean rtl) {
        final long focal = focalScroll(position);
        final long target = rtl ? (long) mWidth - physicalEdge : physicalEdge;
        final int initial = edge(position, focal, rtl);
        if (target == initial) return focal;
        final int direction = target > initial ? -1 : 1;
        final long limit =
                direction < 0
                        ? clamp(((long) position - mLarge - 1) * step())
                        : clamp(((long) position + 1) * step());
        long low = 0;
        long high = Math.abs(limit - focal);
        while (low < high) {
            final long middle = (low + high + 1) >>> 1;
            final long scroll = focal + direction * middle;
            final int candidate = edge(position, scroll, rtl);
            final boolean beforeTarget = direction < 0 ? candidate <= target : candidate >= target;
            if (beforeTarget && end(position, scroll) > start(position, scroll)) low = middle;
            else high = middle - 1;
        }
        return focal + direction * low;
    }

    int first(final long scroll) {
        if (step() == 0 || mCount == mLarge) return 0;
        return (int) Math.min(mCount - mLarge - 1, clamp(scroll) / step());
    }

    int endExclusive(final long scroll) {
        return (int) Math.min(mCount, (long) first(scroll) + mLarge + 2);
    }

    int start(final int position, final long scroll) {
        return edge(position, scroll, false);
    }

    int end(final int position, final long scroll) {
        return edge(position, scroll, true);
    }

    private int edge(final int position, final long scroll, final boolean end) {
        final long bounded = clamp(scroll);
        final int frame = first(bounded);
        final int from = restingEdge(position, frame, end);
        if (mCount == mLarge || step() == 0) return from;
        final long fraction = bounded - (long) frame * step();
        final int to = restingEdge(position, frame + 1, end);
        return (int) (((step() - fraction) * from + fraction * to + step() / 2) / step());
    }

    private int restingEdge(final int position, final int frame, final boolean end) {
        if (mCount == mLarge) return mMargin + position * step() + (end ? mFullWidth : 0);
        final int local = position - frame;
        final boolean last = frame == mCount - mLarge;
        if (last && local == -1) return mMargin + (end ? mPeek : 0);
        if (local < 0) return mMargin;
        if (local < mLarge) {
            final int start = mMargin + (last ? mPeek + mGap : 0) + local * step();
            return start + (end ? mFullWidth : 0);
        }
        final int occupiedEnd = mMargin + mLarge * step() + mPeek;
        if (!last && local == mLarge && !end) return occupiedEnd - mPeek;
        return occupiedEnd;
    }
}
