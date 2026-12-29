// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

/** Package-private pure-JVM carousel arrangement math backing {@link CarouselEngine}. */
final class CarouselSlotKernel {
    final CarouselEngine.Preset mPreset;
    final int mWidth;
    final int mCount;
    final int mLarge;
    final int mFullWidth;
    final int mGap;
    final int mPeek;
    final int mMargin;
    final boolean mCircularActive;
    final boolean mSymmetricPreviews;
    final boolean mTwoCardCentered;
    final long mEpochCycles;
    final long mPeriodLength;
    final long mMaxScroll;
    final long mCenterScrollOffset;

    CarouselSlotKernel(
            final int width,
            final int spacing,
            final int preferred,
            final int preview,
            final CarouselEngine.Preset preset,
            final int count,
            final boolean circular,
            final long circularEpochCycles) {
        mWidth = Math.max(0, width);
        mCount = Math.max(0, count);
        mPreset = preset != null ? preset : CarouselEngine.Preset.HERO;
        mEpochCycles = Math.max(0L, circularEpochCycles);

        final int safeSpacing = Math.max(0, spacing);
        final int safePreferred = Math.max(1, preferred);
        final int safePreview = Math.max(0, preview);

        if (mPreset == CarouselEngine.Preset.FULL_SCREEN) {
            mGap = mCount < 2 || mWidth == 0 ? 0 : safeSpacing;
            mSymmetricPreviews = false;
            mTwoCardCentered = false;
            mLarge = (mCount == 0 || mWidth == 0) ? 0 : 1;
            mFullWidth = (mCount == 0 || mWidth == 0) ? 0 : mWidth;
            mPeek = 0;
            mMargin = 0;
            mCircularActive = circular && mCount >= 2 && mFullWidth > 0 && step() > 0;
        } else if (mPreset == CarouselEngine.Preset.UNCONTAINED) {
            mGap = mCount < 2 || mWidth == 0 ? 0 : Math.min(safeSpacing, Math.max(0, mWidth - 2));
            mSymmetricPreviews = false;
            mTwoCardCentered = false;
            if (mCount == 0 || mWidth == 0) {
                mLarge = 0;
                mFullWidth = 0;
            } else {
                mFullWidth = Math.min(mWidth, safePreferred);
                final int st = mFullWidth + mGap;
                final int visibleFull = st > 0 ? Math.max(1, (mWidth + mGap) / st) : 1;
                mLarge = Math.min(mCount, visibleFull);
            }
            mPeek = 0;
            mMargin = 0;
            final int st = mFullWidth + mGap;
            final int minCircularItems = st <= 0 ? Integer.MAX_VALUE : ((mWidth + st - 1) / st) + 1;
            final long totalFiniteExtent =
                    mCount > 0 ? (long) mCount * mFullWidth + (long) (mCount - 1) * mGap : 0L;
            final boolean enoughForCircular =
                    mEpochCycles > 0L ? mCount >= minCircularItems : totalFiniteExtent > mWidth;
            mCircularActive =
                    circular && mCount > 1 && mFullWidth > 0 && st > 0 && enoughForCircular;
        } else if (mPreset == CarouselEngine.Preset.CENTERED_HERO) {
            mTwoCardCentered = mCount == 2 && mWidth > 0;
            if (mCount < 2 || mWidth == 0) {
                mGap = 0;
            } else if (mTwoCardCentered) {
                mGap = Math.min(safeSpacing, Math.max(0, mWidth - 2));
            } else {
                mGap = Math.min(safeSpacing, Math.max(0, mWidth - 3) / 2);
            }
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
            } else if (mTwoCardCentered) {
                mLarge = 1;
                mSymmetricPreviews = false;
                final int requestedPeek =
                        Math.min(safePreview, Math.min(mWidth / 3, Math.max(0, mWidth - mGap - 1)));
                mFullWidth = Math.max(1, mWidth - requestedPeek - mGap);
                final int remainder = Math.max(0, mWidth - (mFullWidth + mGap));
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
            final int minCenteredCircular = mEpochCycles > 0L ? 3 : 2;
            mCircularActive =
                    circular && mCount >= minCenteredCircular && mFullWidth > 0 && step() > 0;
        } else {
            mTwoCardCentered = false;
            mSymmetricPreviews = false;
            mGap = mCount < 2 || mWidth == 0 ? 0 : Math.min(safeSpacing, Math.max(0, mWidth - 2));
            final boolean multi = mPreset == CarouselEngine.Preset.MULTI_BROWSE;
            final int maxPeek =
                    multi ? Math.min(safePreview, Math.max(0, safePreferred - 1)) : safePreview;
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
                mFullWidth = Math.max(1, (mWidth - requestedPeek - mLarge * mGap) / mLarge);
                final int remainder = Math.max(0, mWidth - mLarge * (mFullWidth + mGap));
                mPeek = Math.min(remainder, Math.min(maxPeek, mFullWidth));
                mMargin = (remainder - mPeek) / 2;
            }
            final int minCircular = mEpochCycles > 0L ? mLarge + 2 : mLarge + 1;
            mCircularActive =
                    circular && mWidth > 0 && mFullWidth > 0 && step() > 0 && mCount >= minCircular;
        }

        final int st = step();
        if (mCircularActive && st > 0 && mCount > 0) {
            mPeriodLength = (long) mCount * (long) st;
            if (mEpochCycles > 0L) {
                mMaxScroll = mPeriodLength * mEpochCycles;
                mCenterScrollOffset = mPeriodLength * (mEpochCycles / 2L);
            } else {
                mMaxScroll = mPeriodLength;
                mCenterScrollOffset = 0L;
            }
        } else {
            mPeriodLength = 0L;
            mCenterScrollOffset = 0L;
            if (mCount <= 1 || mWidth == 0 || mFullWidth == 0 || st <= 0) {
                mMaxScroll = 0L;
            } else if (mPreset == CarouselEngine.Preset.UNCONTAINED) {
                final long total = (long) mCount * mFullWidth + (long) (mCount - 1) * mGap;
                mMaxScroll = Math.max(0L, total - mWidth);
            } else {
                mMaxScroll = (long) (mCount - mLarge) * st;
            }
        }
    }

    int step() {
        return mFullWidth <= 0 ? 0 : mFullWidth + mGap;
    }

    boolean isUncontainedFlow() {
        return mPreset == CarouselEngine.Preset.UNCONTAINED
                || mPreset == CarouselEngine.Preset.FULL_SCREEN;
    }

    long clamp(final long scroll) {
        if (mCircularActive && mEpochCycles == 0L) {
            return scroll;
        }
        return Math.max(0L, Math.min(mMaxScroll, scroll));
    }

    long focalScroll(final int position) {
        final int st = step();
        if (mCount <= 1 || st <= 0) {
            return 0L;
        }
        if (mCircularActive) {
            final long index = floorModInt(position, mCount);
            return mEpochCycles > 0L ? clamp(mCenterScrollOffset + index * st) : index * st;
        }
        return clamp((long) Math.max(0, Math.min(mCount - 1, position)) * st);
    }

    long nearestFocalScroll(final int position, final long currentScroll) {
        if (mCount <= 0) {
            return 0L;
        }
        if (!mCircularActive || mPeriodLength <= 0L) {
            return focalScroll(Math.max(0, Math.min(mCount - 1, position)));
        }
        final long targetInPeriod = (long) floorModInt(position, mCount) * (long) step();
        if (mEpochCycles == 0L) {
            final long currentCycle = floorDivLong(currentScroll, mPeriodLength);
            final long base = currentCycle * mPeriodLength + targetInPeriod;
            long best = base;
            long bestDist = Math.abs(base - currentScroll);
            final long prev = base - mPeriodLength;
            if (Math.abs(prev - currentScroll) < bestDist) {
                best = prev;
                bestDist = Math.abs(prev - currentScroll);
            }
            final long next = base + mPeriodLength;
            if (Math.abs(next - currentScroll) < bestDist) {
                best = next;
            }
            return best;
        }
        return resolveNearestCircularScroll(
                currentScroll, mPeriodLength, targetInPeriod, mMaxScroll);
    }

    int maxFocalIndex() {
        final int st = step();
        if (mCount <= 1 || st <= 0) {
            return 0;
        }
        if (mCircularActive) {
            return mCount - 1;
        }
        if (mMaxScroll <= 0L) {
            return 0;
        }
        return (int) Math.min(mCount - 1L, (mMaxScroll - 1L) / st + 1L);
    }

    int focalPosition(final long scroll) {
        if (mCount <= 0) {
            return CarouselEngine.INVALID_POSITION;
        }
        final int st = step();
        if (mCount == 1 || st <= 0) {
            return 0;
        }
        if (mCircularActive) {
            final long mod = floorModLong(scroll, mPeriodLength);
            final long nearest = (mod + st / 2L) / st;
            return floorModLongToInt(nearest, mCount);
        }
        final long bounded = clamp(scroll);
        if (mMaxScroll <= 0L) {
            return 0;
        }
        final int maxIdx = maxFocalIndex();
        final int lowerIdx = (int) Math.min(maxIdx, bounded / st);
        final int upperIdx = Math.min(maxIdx, lowerIdx + 1);
        final long distLower = bounded - focalScroll(lowerIdx);
        final long distUpper = focalScroll(upperIdx) - bounded;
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
        final long slot =
                mCircularActive
                        ? (mEpochCycles > 0L ? focal / st : floorModInt(position, mCount))
                        : position;
        final int initial = edgeForSlot(slot, focal, rtl);
        if (target == initial) {
            return focal;
        }
        final int direction = target > initial ? -1 : 1;
        final int reachBack = mSymmetricPreviews ? mLarge + 2 : mLarge + 1;
        final int reachForward = mSymmetricPreviews ? 2 : 1;
        final long limit =
                direction < 0 ? clamp((slot - reachBack) * st) : clamp((slot + reachForward) * st);
        long low = 0L;
        long high = Math.abs(limit - focal);
        while (low < high) {
            final long middle = (low + high + 1L) >>> 1;
            final long scroll = focal + direction * middle;
            final int candidate = edgeForSlot(slot, scroll, rtl);
            final boolean beforeTarget = direction < 0 ? candidate <= target : candidate >= target;
            if (beforeTarget
                    && edgeForSlot(slot, scroll, true) > edgeForSlot(slot, scroll, false)) {
                low = middle;
            } else {
                high = middle - 1L;
            }
        }
        return focal + direction * low;
    }

    long firstSlot(final long scroll) {
        final int st = step();
        if (mCount == 0 || mWidth == 0 || mFullWidth == 0 || st <= 0) {
            return 0L;
        }
        if (isUncontainedFlow()) {
            final long bounded = clamp(scroll);
            if (mEpochCycles > 0L || !mCircularActive) {
                final long base = bounded / st;
                final int remainder = (int) (bounded % st);
                final long candidate = remainder >= mFullWidth ? base + 1L : base;
                return mCircularActive ? candidate : Math.max(0L, Math.min(mCount - 1L, candidate));
            }
            return floorDivLong(bounded - mFullWidth, st) + 1L;
        }
        if (mCircularActive) {
            final long frame = floorDivLong(clamp(scroll), st);
            return mSymmetricPreviews ? frame - 1L : frame;
        }
        if (mCount <= mLarge || mTwoCardCentered) {
            return 0L;
        }
        final long frame = finiteFrame(clamp(scroll));
        return mSymmetricPreviews ? Math.max(0L, frame - 1L) : frame;
    }

    long endExclusiveSlot(final long scroll) {
        final int st = step();
        if (mCount == 0 || mWidth == 0 || mFullWidth == 0 || st <= 0) {
            return 0L;
        }
        if (isUncontainedFlow()) {
            final long bounded = clamp(scroll);
            final long endEx = floorDivLong(bounded + mWidth - 1L, st) + 1L;
            if (mCircularActive) {
                return endEx;
            }
            final long first = firstSlot(scroll);
            return Math.max(first, Math.min(mCount, endEx));
        }
        if (mCircularActive) {
            final long frame = floorDivLong(clamp(scroll), st);
            return mSymmetricPreviews ? frame + 3L : frame + mLarge + 2L;
        }
        if (mCount <= mLarge || mTwoCardCentered) {
            return mCount;
        }
        final long frame = finiteFrame(clamp(scroll));
        return mSymmetricPreviews
                ? Math.min(mCount, frame + 3L)
                : Math.min(mCount, frame + mLarge + 2L);
    }

    int adapterPosition(final long slot) {
        if (mCount <= 0) {
            return 0;
        }
        return mCircularActive
                ? floorModLongToInt(slot, mCount)
                : (int) Math.max(0L, Math.min(mCount - 1L, slot));
    }

    boolean isPrimarySlotForPosition(
            final long slot, final long scroll, final long firstSlot, final long endSlot) {
        if (mCount <= 0) {
            return false;
        }
        if (!mCircularActive || endSlot - firstSlot <= mCount) {
            return true;
        }
        final int myExposed =
                exposedInViewport(
                        edgeForSlot(slot, scroll, false), edgeForSlot(slot, scroll, true));
        if (myExposed <= 0) {
            return false;
        }
        final int targetPos = adapterPosition(slot);
        for (long other = firstSlot; other < endSlot; other++) {
            if (other == slot || adapterPosition(other) != targetPos) {
                continue;
            }
            final int otherStart = edgeForSlot(other, scroll, false);
            final int otherEnd = edgeForSlot(other, scroll, true);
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

    int edgeForPosition(final int position, final long scroll, final boolean end) {
        if (!mCircularActive) {
            return edgeForSlot(position, scroll, end);
        }
        final long firstV = firstSlot(scroll);
        final long endV = endExclusiveSlot(scroll);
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

    int edgeForSlot(final long slot, final long scroll, final boolean end) {
        if (mCount == 0 || mWidth == 0 || mFullWidth == 0) {
            return 0;
        }
        final int st = step();
        if (isUncontainedFlow()) {
            final long bounded = clamp(scroll);
            final long rawStart = slot * (long) st - bounded;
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
            final long bounded = clamp(scroll);
            final long frame = floorDivLong(bounded, st);
            final long fraction = bounded - frame * st;
            final int from = circularRestingEdge(slot, frame, end);
            if (fraction == 0L || st == 0) {
                return from;
            }
            final int to = circularRestingEdge(slot, frame + 1L, end);
            return interpolateEdge(from, to, fraction, st);
        }
        final long bounded = clamp(scroll);
        final int frame = (int) finiteFrame(bounded);
        final int from = finiteRestingEdge((int) slot, frame, end);
        if (mCount == mLarge || st == 0) {
            return from;
        }
        final long fraction = bounded - (long) frame * st;
        final int to = finiteRestingEdge((int) slot, frame + 1, end);
        return interpolateEdge(from, to, fraction, st);
    }

    private long finiteFrame(final long bounded) {
        final int st = step();
        if (st == 0 || mCount <= mLarge) {
            return 0L;
        }
        return Math.min((long) (mCount - mLarge - 1), bounded / st);
    }

    private int circularRestingEdge(final long slot, final long frame, final boolean end) {
        final long local = slot - frame;
        if (mPreset == CarouselEngine.Preset.CENTERED_HERO && mSymmetricPreviews) {
            final int occupiedEnd = mMargin + mFullWidth + 2 * mPeek + 2 * mGap;
            if (local < -1L) {
                return mMargin;
            }
            if (local == -1L) {
                return mMargin + (end ? mPeek : 0);
            }
            if (local == 0L) {
                return mMargin + mPeek + mGap + (end ? mFullWidth : 0);
            }
            if (local == 1L) {
                return occupiedEnd - mPeek + (end ? mPeek : 0);
            }
            return occupiedEnd;
        }
        final int occupiedEnd = mMargin + mLarge * step() + mPeek;
        if (local < 0L) {
            return mMargin;
        }
        if (local < mLarge) {
            return mMargin + (int) local * step() + (end ? mFullWidth : 0);
        }
        if (local == mLarge && !end) {
            return occupiedEnd - mPeek;
        }
        return occupiedEnd;
    }

    private int finiteRestingEdge(final int position, final int frame, final boolean end) {
        if (mCount == mLarge) {
            return mMargin + position * step() + (end ? mFullWidth : 0);
        }
        if (mPreset == CarouselEngine.Preset.CENTERED_HERO && mSymmetricPreviews) {
            final int occupiedEnd = mMargin + mFullWidth + 2 * mPeek + 2 * mGap;
            final int local = position - frame;
            if (frame == 0) {
                if (local < 0) {
                    return mMargin;
                }
                if (local == 0) {
                    return mMargin + (end ? mFullWidth : 0);
                }
                if (local == 1) {
                    return mMargin + mFullWidth + mGap + (end ? mPeek : 0);
                }
                if (local == 2) {
                    return occupiedEnd - mPeek + (end ? mPeek : 0);
                }
                return occupiedEnd;
            }
            if (frame == mCount - 1) {
                if (local < -2) {
                    return mMargin;
                }
                if (local == -2) {
                    return mMargin + (end ? mPeek : 0);
                }
                if (local == -1) {
                    return mMargin + mPeek + mGap + (end ? mPeek : 0);
                }
                if (local == 0) {
                    return mMargin + 2 * mPeek + 2 * mGap + (end ? mFullWidth : 0);
                }
                return occupiedEnd;
            }
            if (local < -1) {
                return mMargin;
            }
            if (local == -1) {
                return mMargin + (end ? mPeek : 0);
            }
            if (local == 0) {
                return mMargin + mPeek + mGap + (end ? mFullWidth : 0);
            }
            if (local == 1) {
                return occupiedEnd - mPeek + (end ? mPeek : 0);
            }
            return occupiedEnd;
        }
        final int local = position - frame;
        final boolean last = frame == mCount - mLarge;
        if (last && local == -1) {
            return mMargin + (end ? mPeek : 0);
        }
        if (local < 0) {
            return mMargin;
        }
        if (local < mLarge) {
            return mMargin + (last ? mPeek + mGap : 0) + local * step() + (end ? mFullWidth : 0);
        }
        final int occupiedEnd = mMargin + mLarge * step() + mPeek;
        if (!last && local == mLarge && !end) {
            return occupiedEnd - mPeek;
        }
        return occupiedEnd;
    }

    private static int interpolateEdge(
            final int from, final int to, final long fraction, final int step) {
        final long stepLong = step;
        final long numerator = (stepLong - fraction) * from + fraction * to + stepLong / 2L;
        return (int) (numerator / stepLong);
    }

    private static long resolveNearestCircularScroll(
            final long currentOffset,
            final long periodLength,
            final long targetInPeriod,
            final long maxScroll) {
        final long normalizedTarget = floorModLong(targetInPeriod, periodLength);
        final long currentCycle = floorDivLong(currentOffset, periodLength);
        final long base = currentCycle * periodLength + normalizedTarget;
        long best = Math.max(0L, Math.min(maxScroll, base));
        long bestDist = Math.abs(best - currentOffset);
        final long prev = base - periodLength;
        if (prev >= 0L && prev <= maxScroll && Math.abs(prev - currentOffset) < bestDist) {
            best = prev;
            bestDist = Math.abs(prev - currentOffset);
        }
        final long next = base + periodLength;
        if (next >= 0L && next <= maxScroll && Math.abs(next - currentOffset) < bestDist) {
            best = next;
        }
        return best;
    }

    private static long floorDivLong(final long x, final long y) {
        long r = x / y;
        if ((x ^ y) < 0L && (r * y != x)) {
            r--;
        }
        return r;
    }

    private static long floorModLong(final long x, final long y) {
        final long r = x % y;
        return r < 0L ? r + y : r;
    }

    private static int floorModInt(final int x, final int y) {
        final int r = x % y;
        return r < 0 ? r + y : r;
    }

    private static int floorModLongToInt(final long x, final int y) {
        final long r = x % y;
        return (int) (r < 0L ? r + y : r);
    }
}
