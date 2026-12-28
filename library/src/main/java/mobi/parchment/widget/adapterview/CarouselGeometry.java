// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Computes carousel slot arrangements for Material 3 carousel presets. Intermediate card edges
 * interpolate smoothly in logical pixels along the active scroll axis.
 */
final class CarouselGeometry {
    private final int mWidth;
    private final int mCount;
    private final int mLarge;
    private final int mFullWidth;
    private final int mGap;
    private final int mPeek;
    private final int mMargin;
    private final MaskedCarouselView.Preset mPreset;
    private final boolean mCircularActive;
    private final boolean mSymmetricPreviews;

    CarouselGeometry(
            final int width,
            final int spacing,
            final int preferred,
            final int preview,
            final boolean multi,
            final int count) {
        this(
                width,
                spacing,
                preferred,
                preview,
                multi ? MaskedCarouselView.Preset.MULTI_BROWSE : MaskedCarouselView.Preset.HERO,
                count,
                false);
    }

    CarouselGeometry(
            final int width,
            final int spacing,
            final int preferred,
            final int preview,
            final MaskedCarouselView.Preset preset,
            final int count) {
        this(width, spacing, preferred, preview, preset, count, false);
    }

    CarouselGeometry(
            final int width,
            final int spacing,
            final int preferred,
            final int preview,
            final MaskedCarouselView.Preset preset,
            final int count,
            final boolean circular) {
        mWidth = Math.max(0, width);
        mCount = Math.max(0, count);
        mPreset = preset != null ? preset : MaskedCarouselView.Preset.HERO;
        mGap = mCount < 2 ? 0 : Math.min(Math.max(0, spacing), Math.max(0, mWidth - 2));

        final int safePreferred = Math.max(1, preferred);
        final int safePreview = Math.max(0, preview);

        if (mPreset == MaskedCarouselView.Preset.FULL_SCREEN) {
            mSymmetricPreviews = false;
            if (mCount == 0 || mWidth == 0) {
                mLarge = 0;
                mFullWidth = 0;
                mPeek = 0;
                mMargin = 0;
            } else {
                mLarge = 1;
                mFullWidth = mWidth;
                mPeek = 0;
                mMargin = 0;
            }
            mCircularActive = circular && mCount > 1 && mFullWidth > 0 && step() > 0;
            return;
        }

        if (mPreset == MaskedCarouselView.Preset.UNCONTAINED) {
            mSymmetricPreviews = false;
            if (mCount == 0 || mWidth == 0) {
                mLarge = 0;
                mFullWidth = 0;
                mPeek = 0;
                mMargin = 0;
            } else {
                mFullWidth = Math.min(mWidth, safePreferred);
                final int st = mFullWidth + mGap;
                final int visibleFull = st > 0 ? Math.max(1, (mWidth + mGap) / st) : 1;
                mLarge = Math.min(mCount, visibleFull);
                mPeek = 0;
                mMargin = 0;
            }
            final long totalFiniteExtent =
                    mCount > 0 ? (long) mCount * mFullWidth + (long) (mCount - 1) * mGap : 0L;
            mCircularActive =
                    circular
                            && mCount > 1
                            && mFullWidth > 0
                            && step() > 0
                            && totalFiniteExtent > mWidth;
            return;
        }

        if (mPreset == MaskedCarouselView.Preset.CENTERED_HERO) {
            if (mCount == 0 || mWidth == 0) {
                mLarge = 0;
                mFullWidth = 0;
                mPeek = 0;
                mMargin = 0;
                mSymmetricPreviews = false;
            } else if (mCount == 1) {
                mLarge = 1;
                mFullWidth = mWidth;
                mPeek = 0;
                mMargin = 0;
                mSymmetricPreviews = false;
            } else if (mCount == 2) {
                mLarge = 1;
                mSymmetricPreviews = false;
                final int requestedPeek =
                        Math.min(safePreview, Math.min(mWidth / 3, Math.max(0, mWidth - mGap - 1)));
                mFullWidth = mWidth - requestedPeek - mGap;
                final int remainder = mWidth - (mFullWidth + mGap);
                mPeek = Math.min(remainder, Math.min(safePreview, mFullWidth));
                mMargin = (remainder - mPeek) / 2;
            } else {
                mLarge = 1;
                final int twoGaps = 2 * mGap;
                final int maxSymPeek = mWidth > twoGaps + 1 ? (mWidth - twoGaps - 1) / 2 : 0;
                final int requestedPeek = Math.min(safePreview, Math.min(mWidth / 4, maxSymPeek));
                final int availForHero = mWidth - 2 * requestedPeek - twoGaps;
                if (availForHero >= 1) {
                    mFullWidth = availForHero;
                    mPeek = Math.min(requestedPeek, mFullWidth);
                    final int occupied = mFullWidth + 2 * mPeek + twoGaps;
                    mMargin = Math.max(0, (mWidth - occupied) / 2);
                    mSymmetricPreviews = mPeek > 0;
                } else {
                    mFullWidth = Math.max(1, mWidth);
                    mPeek = 0;
                    mMargin = 0;
                    mSymmetricPreviews = false;
                }
            }
            mCircularActive = circular && mCount > 1 && mFullWidth > 0 && step() > 0;
            return;
        }

        // HERO and MULTI_BROWSE preserve exact legacy geometry.
        mSymmetricPreviews = false;
        final boolean multi = mPreset == MaskedCarouselView.Preset.MULTI_BROWSE;
        final int maxPeek = multi ? Math.min(safePreview, safePreferred - 1) : safePreview;
        final int requestedPeek =
                Math.min(maxPeek, Math.min(mWidth / 3, Math.max(0, mWidth - mGap - 1)));
        final int lanes =
                multi ? (int) ((mWidth - requestedPeek) / (safePreferred + (long) mGap)) : 1;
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
        mCircularActive = circular && mCount > mLarge && mFullWidth > 0 && step() > 0;
    }

    MaskedCarouselView.Preset preset() {
        return mPreset;
    }

    int width() {
        return mWidth;
    }

    int fullWidth() {
        return mFullWidth;
    }

    int largeCount() {
        return mLarge;
    }

    int peek() {
        return mPeek;
    }

    int step() {
        return mFullWidth + mGap;
    }

    boolean isCircularActive() {
        return mCircularActive;
    }

    boolean hasSymmetricPreviews() {
        return mSymmetricPreviews;
    }

    boolean isUncontainedFlow() {
        return mPreset == MaskedCarouselView.Preset.UNCONTAINED
                || mPreset == MaskedCarouselView.Preset.FULL_SCREEN;
    }

    long cycleLength() {
        return mCount <= 0 ? 0L : (long) mCount * step();
    }

    long maxScroll() {
        if (mCount == 0 || mWidth == 0 || mFullWidth == 0) {
            return 0L;
        }
        if (mCircularActive) {
            return cycleLength();
        }
        if (mPreset == MaskedCarouselView.Preset.UNCONTAINED) {
            final long total = (long) mCount * mFullWidth + (long) (mCount - 1) * mGap;
            return Math.max(0L, total - mWidth);
        }
        return (long) (mCount - mLarge) * step();
    }

    long clamp(final long scroll) {
        if (mCircularActive) {
            return scroll;
        }
        return Math.max(0L, Math.min(maxScroll(), scroll));
    }

    long focalScroll(final int position) {
        if (mCount == 0 || step() == 0) {
            return 0L;
        }
        if (mCircularActive) {
            return (long) floorModInt(position, mCount) * step();
        }
        return clamp((long) position * step());
    }

    int maxFocalIndex() {
        if (mCount <= 1) {
            return 0;
        }
        final int st = step();
        if (st <= 0) {
            return 0;
        }
        if (mCircularActive) {
            return mCount - 1;
        }
        final long max = maxScroll();
        if (max <= 0L) {
            return 0;
        }
        return (int) Math.min(mCount - 1L, (max - 1L) / st + 1L);
    }

    int focalPosition(final long scroll) {
        if (mCount <= 0) {
            return LayoutManager.INVALID_POSITION;
        }
        final int st = step();
        if (mCount == 1 || st <= 0) {
            return 0;
        }
        if (mCircularActive) {
            final long mod = floorModLong(scroll, cycleLength());
            final long nearest = (mod + st / 2L) / st;
            return floorModLongToInt(nearest, mCount);
        }
        final long bounded = clamp(scroll);
        final long max = maxScroll();
        if (max <= 0L) {
            return 0;
        }
        final int maxIdx = maxFocalIndex();
        final int lowerIdx = (int) Math.min(maxIdx, bounded / st);
        final int upperIdx = Math.min(maxIdx, lowerIdx + 1);
        final long lowerScroll = focalScroll(lowerIdx);
        final long upperScroll = focalScroll(upperIdx);
        final long distLower = bounded - lowerScroll;
        final long distUpper = upperScroll - bounded;
        return distUpper <= distLower ? upperIdx : lowerIdx;
    }

    long scrollForEdge(final int position, final int physicalEdge, final boolean rtl) {
        final int st = step();
        if (st <= 0 || mCount <= 0) {
            return 0L;
        }
        if (isUncontainedFlow()) {
            final long base = (long) position * st;
            final long desired =
                    rtl ? base + mFullWidth - ((long) mWidth - physicalEdge) : base - physicalEdge;
            return clamp(desired);
        }
        final long focal = focalScroll(position);
        final long target = rtl ? (long) mWidth - physicalEdge : physicalEdge;
        final long slot = mCircularActive ? floorModInt(position, mCount) : position;
        final int initial = edgeForSlot(slot, focal, rtl);
        if (target == initial) return focal;
        final int direction = target > initial ? -1 : 1;
        final int reachBack = mSymmetricPreviews ? mLarge + 2 : mLarge + 1;
        final int reachForward = mSymmetricPreviews ? 2 : 1;
        final long limit =
                direction < 0 ? clamp((slot - reachBack) * st) : clamp((slot + reachForward) * st);
        long low = 0;
        long high = Math.abs(limit - focal);
        while (low < high) {
            final long middle = (low + high + 1) >>> 1;
            final long scroll = focal + direction * middle;
            final int candidate = edgeForSlot(slot, scroll, rtl);
            final boolean beforeTarget = direction < 0 ? candidate <= target : candidate >= target;
            if (beforeTarget && endForSlot(slot, scroll) > startForSlot(slot, scroll)) low = middle;
            else high = middle - 1;
        }
        return focal + direction * low;
    }

    long firstVirtual(final long scroll) {
        final int st = step();
        if (mCount == 0 || mWidth == 0 || mFullWidth == 0 || st <= 0) {
            return 0L;
        }
        if (isUncontainedFlow()) {
            final long s = mCircularActive ? scroll : clamp(scroll);
            final long first = floorDivLong(s - mFullWidth, st) + 1L;
            return mCircularActive ? first : Math.max(0L, Math.min(mCount, first));
        }
        if (mCircularActive) {
            final long frame = floorDivLong(scroll, st);
            return mSymmetricPreviews ? frame - 1L : frame;
        }
        if (mCount <= mLarge) {
            return 0L;
        }
        final long frame = finiteFrame(clamp(scroll));
        if (mSymmetricPreviews) {
            return Math.max(0L, frame - 1L);
        }
        return frame;
    }

    long endVirtualExclusive(final long scroll) {
        final int st = step();
        if (mCount == 0 || mWidth == 0 || mFullWidth == 0 || st <= 0) {
            return 0L;
        }
        if (isUncontainedFlow()) {
            final long s = mCircularActive ? scroll : clamp(scroll);
            final long endEx = floorDivLong(s + mWidth - 1L, st) + 1L;
            if (mCircularActive) {
                return endEx;
            }
            final long first = firstVirtual(scroll);
            return Math.max(first, Math.min(mCount, endEx));
        }
        if (mCircularActive) {
            final long frame = floorDivLong(scroll, st);
            return mSymmetricPreviews ? frame + 3L : frame + mLarge + 2L;
        }
        if (mCount <= mLarge) {
            return mCount;
        }
        final long frame = finiteFrame(clamp(scroll));
        if (mSymmetricPreviews) {
            return Math.min(mCount, frame + 3L);
        }
        return Math.min(mCount, frame + mLarge + 2L);
    }

    int adapterPosition(final long slot) {
        if (mCount <= 0) {
            return 0;
        }
        return mCircularActive
                ? floorModLongToInt(slot, mCount)
                : (int) Math.max(0L, Math.min(mCount - 1L, slot));
    }

    /**
     * Returns whether {@code slot} is the unique primary visible slot for its adapter position
     * within {@code [firstSlot, endSlot)}, preventing small circular carousels from mounting
     * duplicate views for the same adapter position mid-scroll.
     */
    boolean isPrimarySlotForPosition(
            final long slot, final long scroll, final long firstSlot, final long endSlot) {
        if (mCount <= 0) {
            return false;
        }
        if (!mCircularActive || endSlot - firstSlot <= mCount) {
            return true;
        }
        final int myStart = startForSlot(slot, scroll);
        final int myEnd = endForSlot(slot, scroll);
        final int myExposed = exposedInViewport(myStart, myEnd);
        if (myExposed <= 0) {
            return false;
        }
        final int targetPos = adapterPosition(slot);
        for (long other = firstSlot; other < endSlot; other++) {
            if (other == slot || adapterPosition(other) != targetPos) {
                continue;
            }
            final int otherStart = startForSlot(other, scroll);
            final int otherEnd = endForSlot(other, scroll);
            if (otherEnd <= otherStart) {
                continue;
            }
            final int otherExposed = exposedInViewport(otherStart, otherEnd);
            if (otherExposed > myExposed || (otherExposed == myExposed && other > slot)) {
                return false;
            }
        }
        return true;
    }

    int first(final long scroll) {
        return (int) firstVirtual(scroll);
    }

    int endExclusive(final long scroll) {
        return (int) endVirtualExclusive(scroll);
    }

    int start(final int position, final long scroll) {
        return edge(position, scroll, false);
    }

    int end(final int position, final long scroll) {
        return edge(position, scroll, true);
    }

    int startForSlot(final long slot, final long scroll) {
        return edgeForSlot(slot, scroll, false);
    }

    int endForSlot(final long slot, final long scroll) {
        return edgeForSlot(slot, scroll, true);
    }

    int exposedInViewport(final int start, final int end) {
        if (end <= start || mWidth <= 0) {
            return 0;
        }
        if (isUncontainedFlow()) {
            final int clippedStart = Math.max(0, start);
            final int clippedEnd = Math.min(mWidth, end);
            return Math.max(0, clippedEnd - clippedStart);
        }
        return Math.max(0, Math.min(mFullWidth, end - start));
    }

    float maskFraction(final int exposedExtentPx) {
        if (mFullWidth <= 0 || exposedExtentPx <= 0) {
            return 0f;
        }
        if (exposedExtentPx >= mFullWidth) {
            return 1f;
        }
        return (float) exposedExtentPx / (float) mFullWidth;
    }

    float focalFraction(final int exposedExtentPx) {
        if (mFullWidth <= 0 || exposedExtentPx <= 0) {
            return 0f;
        }
        if (exposedExtentPx >= mFullWidth) {
            return 1f;
        }
        if (isUncontainedFlow() || mPeek <= 0 || mPeek >= mFullWidth) {
            return maskFraction(exposedExtentPx);
        }
        if (exposedExtentPx <= mPeek) {
            return 0f;
        }
        return (float) (exposedExtentPx - mPeek) / (float) (mFullWidth - mPeek);
    }

    private int edge(final int position, final long scroll, final boolean end) {
        if (!mCircularActive) {
            return edgeForSlot(position, scroll, end);
        }
        final long firstV = firstVirtual(scroll);
        final long endV = endVirtualExclusive(scroll);
        if (position >= firstV && position < endV) {
            return edgeForSlot(position, scroll, end);
        }
        final int targetPos = floorModInt(position, mCount);
        long bestSlot = position;
        int bestSpan = -1;
        for (long slot = firstV; slot < endV; slot++) {
            if (floorModLongToInt(slot, mCount) == targetPos) {
                final int span = edgeForSlot(slot, scroll, true) - edgeForSlot(slot, scroll, false);
                if (span > bestSpan) {
                    bestSpan = span;
                    bestSlot = slot;
                }
            }
        }
        return edgeForSlot(bestSlot, scroll, end);
    }

    private int edgeForSlot(final long slot, final long scroll, final boolean end) {
        if (mCount == 0 || mWidth == 0 || mFullWidth == 0) {
            return 0;
        }
        final int st = step();
        if (isUncontainedFlow()) {
            final long s = mCircularActive ? scroll : clamp(scroll);
            final long rawStart = slot * st - s;
            final long rawEnd = rawStart + mFullWidth;
            if (rawEnd <= 0L) {
                return 0;
            }
            if (rawStart >= mWidth) {
                return mWidth;
            }
            return (int) (end ? rawEnd : rawStart);
        }
        if (mCircularActive) {
            final long frame = floorDivLong(scroll, st);
            final long fraction = scroll - frame * st;
            final int from = circularRestingEdge(slot, frame, end);
            if (fraction == 0L || st == 0) {
                return from;
            }
            final int to = circularRestingEdge(slot, frame + 1L, end);
            return (int) (((st - fraction) * from + fraction * to + st / 2) / st);
        }
        final long bounded = clamp(scroll);
        final int frame = (int) finiteFrame(bounded);
        final int from = finiteRestingEdge((int) slot, frame, end);
        if (mCount == mLarge || st == 0) {
            return from;
        }
        final long fraction = bounded - (long) frame * st;
        final int to = finiteRestingEdge((int) slot, frame + 1, end);
        return (int) (((st - fraction) * from + fraction * to + st / 2) / st);
    }

    private long finiteFrame(final long bounded) {
        final int st = step();
        if (st == 0 || mCount <= mLarge) {
            return 0L;
        }
        return Math.min(mCount - mLarge - 1L, bounded / st);
    }

    private int circularRestingEdge(final long slot, final long frame, final boolean end) {
        final long local = slot - frame;
        if (mPreset == MaskedCarouselView.Preset.CENTERED_HERO && mSymmetricPreviews) {
            final int occupiedEnd = mMargin + mFullWidth + 2 * mPeek + 2 * mGap;
            if (local < -1L) return mMargin;
            if (local == -1L) return mMargin + (end ? mPeek : 0);
            if (local == 0L) {
                final int start = mMargin + mPeek + mGap;
                return start + (end ? mFullWidth : 0);
            }
            if (local == 1L) {
                final int start = occupiedEnd - mPeek;
                return start + (end ? mPeek : 0);
            }
            return occupiedEnd;
        }
        final int occupiedEnd = mMargin + mLarge * step() + mPeek;
        if (local < 0L) return mMargin;
        if (local < mLarge) {
            final int start = mMargin + (int) local * step();
            return start + (end ? mFullWidth : 0);
        }
        if (local == mLarge && !end) return occupiedEnd - mPeek;
        return occupiedEnd;
    }

    private int finiteRestingEdge(final int position, final int frame, final boolean end) {
        if (mCount == mLarge) {
            return mMargin + position * step() + (end ? mFullWidth : 0);
        }
        if (mPreset == MaskedCarouselView.Preset.CENTERED_HERO && mSymmetricPreviews) {
            final int occupiedEnd = mMargin + mFullWidth + 2 * mPeek + 2 * mGap;
            final int local = position - frame;
            if (frame == 0) {
                if (local < 0) return mMargin;
                if (local == 0) return mMargin + (end ? mFullWidth : 0);
                if (local == 1) {
                    final int start = mMargin + mFullWidth + mGap;
                    return start + (end ? mPeek : 0);
                }
                if (local == 2) {
                    final int start = occupiedEnd - mPeek;
                    return start + (end ? mPeek : 0);
                }
                return occupiedEnd;
            }
            if (frame == mCount - 1) {
                if (local < -2) return mMargin;
                if (local == -2) return mMargin + (end ? mPeek : 0);
                if (local == -1) {
                    final int start = mMargin + mPeek + mGap;
                    return start + (end ? mPeek : 0);
                }
                if (local == 0) {
                    final int start = mMargin + 2 * mPeek + 2 * mGap;
                    return start + (end ? mFullWidth : 0);
                }
                return occupiedEnd;
            }
            if (local < -1) return mMargin;
            if (local == -1) return mMargin + (end ? mPeek : 0);
            if (local == 0) {
                final int start = mMargin + mPeek + mGap;
                return start + (end ? mFullWidth : 0);
            }
            if (local == 1) {
                final int start = occupiedEnd - mPeek;
                return start + (end ? mPeek : 0);
            }
            return occupiedEnd;
        }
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

    static long floorDivLong(final long x, final long y) {
        long r = x / y;
        if ((x ^ y) < 0L && (r * y != x)) {
            r--;
        }
        return r;
    }

    static long floorModLong(final long x, final long y) {
        final long r = x % y;
        return r < 0L ? r + y : r;
    }

    static int floorModInt(final int x, final int y) {
        final int r = x % y;
        return r < 0 ? r + y : r;
    }

    static int floorModLongToInt(final long x, final int y) {
        final long r = x % y;
        return (int) (r < 0L ? r + y : r);
    }
}
