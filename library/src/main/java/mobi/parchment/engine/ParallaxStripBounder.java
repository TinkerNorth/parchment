// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

/**
 * Reusable zero-allocation exact progress, double-double subpixel accumulator, and strip-bound
 * evaluator owned by {@link ParallaxResolverKernel}.
 */
final class ParallaxStripBounder {
    private static final double SPLIT = 134217729.0;
    private static final double SCALE_21 = 2097152.0;
    private static final double SCALE_42 = 4398046511104.0;
    private static final long LIMB_MASK = 0x1FFFFFL;

    private final ParallaxDoubleDouble mDdNum = new ParallaxDoubleDouble();
    private final ParallaxDoubleDouble mDdDen = new ParallaxDoubleDouble();
    private final ParallaxDoubleDouble mDdU = new ParallaxDoubleDouble();
    private final ParallaxDoubleDouble mDdU2 = new ParallaxDoubleDouble();
    private final ParallaxDoubleDouble mDdTmp = new ParallaxDoubleDouble();
    private final ParallaxDoubleDouble mDdT = new ParallaxDoubleDouble();
    private final ParallaxDoubleDouble mDdScratch = new ParallaxDoubleDouble();

    long mWhole;
    double mFracHi;
    double mFracLo;
    double mSubpixel;
    double mFractionHi;
    double mFractionLo;

    void computeFraction(final long lowerSource, final long span, final double foregroundSubpixel) {
        if (foregroundSubpixel == 0.0) {
            mFractionHi = -(double) lowerSource / span;
            mFractionLo = 0.0;
            return;
        }
        mDdNum.setLong(-lowerSource);
        mDdNum.setAdd(mDdNum, -foregroundSubpixel);
        mDdDen.setLong(span);
        mDdU.setDiv(mDdNum, mDdDen, mDdScratch);
        mFractionHi = mDdU.mHi;
        mFractionLo = mDdU.mLo;
    }

    double handoffOffset(
            final long exit, final long entry, final double fraction, final double subpixel) {
        mDdNum.setLong(entry - exit);
        mDdU.setMulDouble(mDdNum, fraction);
        mDdDen.setLong(exit);
        mDdU.setAdd(mDdU, mDdDen);
        return mDdU.mHi + (mDdU.mLo + subpixel);
    }

    long linearProgress(final long numerator, final long denominator, final long travel) {
        if (travel == 0L || numerator == 0L) {
            mSubpixel = 0.0;
            return 0L;
        }
        if (numerator == denominator) {
            mSubpixel = 0.0;
            return travel;
        }
        long whole;
        long remainder;
        if (numerator <= Long.MAX_VALUE / travel) {
            final long product = numerator * travel;
            whole = product / denominator;
            remainder = product % denominator;
        } else {
            whole = 0L;
            remainder = 0L;
            for (long bit = Long.highestOneBit(travel); bit != 0L; bit >>>= 1) {
                whole *= 2L;
                if (remainder >= denominator - remainder) {
                    remainder -= denominator - remainder;
                    whole++;
                } else {
                    remainder += remainder;
                }
                if ((travel & bit) != 0L) {
                    if (remainder >= denominator - numerator) {
                        remainder -= denominator - numerator;
                        whole++;
                    } else {
                        remainder += numerator;
                    }
                }
            }
        }
        if (remainder == 0L) {
            mSubpixel = 0.0;
            return whole;
        }
        final long complement = denominator - remainder;
        if (remainder >= complement) {
            mSubpixel = (double) complement / denominator;
            return whole + 1L;
        }
        mSubpixel = -(double) remainder / denominator;
        return whole;
    }

    long fractionalProgress(
            final long lowerSource,
            final long upperSource,
            final double foregroundSubpixel,
            final boolean smooth,
            final long span) {
        final long lowerDist = -lowerSource;
        final long upperDist = upperSource;
        final long denominator = upperDist - lowerSource;
        final boolean complement =
                lowerDist > upperDist || (lowerDist == upperDist && foregroundSubpixel < 0.0);
        if (complement) {
            mDdNum.setLong(upperDist);
            if (foregroundSubpixel != 0.0) {
                mDdNum.setAdd(mDdNum, foregroundSubpixel);
            }
        } else {
            mDdNum.setLong(lowerDist);
            if (foregroundSubpixel != 0.0) {
                mDdNum.setAdd(mDdNum, -foregroundSubpixel);
            }
        }
        mDdDen.setLong(denominator);
        mDdU.setDiv(mDdNum, mDdDen, mDdScratch);
        if (smooth) {
            mDdU2.setMul(mDdU, mDdU);
            mDdTmp.set(-2.0 * mDdU.mHi, -2.0 * mDdU.mLo);
            mDdTmp.setAdd(mDdTmp, 3.0);
            mDdT.setMul(mDdU2, mDdTmp);
        } else {
            mDdT.set(mDdU.mHi, mDdU.mLo);
        }
        return scaleBySpan(mDdT, span, complement);
    }

    private long scaleBySpan(
            final ParallaxDoubleDouble t, final long span, final boolean complement) {
        final long s0 = span & LIMB_MASK;
        final long s1 = (span >>> 21) & LIMB_MASK;
        final long s2 = span >>> 42;
        mWhole = 0L;
        mFracHi = 0.0;
        mFracLo = 0.0;
        accumulateScaled(t.mHi, s2, s1, s0);
        accumulateScaled(t.mLo, s2, s1, s0);
        if (complement) {
            mWhole = span - mWhole;
            mFracHi = -mFracHi;
            mFracLo = -mFracLo;
        }
        final long wholeFrac = (long) mFracHi;
        mWhole += wholeFrac;
        final double remHi = mFracHi - wholeFrac;
        final double s = remHi + mFracLo;
        final double v = s - remHi;
        final double lo = (remHi - (s - v)) + (mFracLo - v);
        if (s > 0.5 || (s == 0.5 && lo >= 0.0)) {
            mWhole++;
            mSubpixel = normalizeZero((1.0 - s) - lo);
        } else if (s < -0.5 || (s == -0.5 && lo < 0.0)) {
            mWhole--;
            mSubpixel = normalizeZero((-1.0 - s) - lo);
        } else {
            mSubpixel = normalizeZero(-s);
        }
        return mWhole;
    }

    private void accumulateScaled(final double x, final long s2, final long s1, final long s0) {
        if (x == 0.0) {
            return;
        }
        final double c = SPLIT * x;
        final double xHi = c - (c - x);
        final double xLo = x - xHi;
        addExactTerm((xHi * s2) * SCALE_42);
        addExactTerm((xLo * s2) * SCALE_42);
        addExactTerm((xHi * s1) * SCALE_21);
        addExactTerm((xLo * s1) * SCALE_21);
        addExactTerm(xHi * s0);
        addExactTerm(xLo * s0);
    }

    private void addExactTerm(final double term) {
        final long q = (long) term;
        final double f = term - q;
        mWhole += q;
        final double s = mFracHi + f;
        final double v = s - mFracHi;
        final double e = (mFracHi - (s - v)) + (f - v) + mFracLo;
        final double hi = s + e;
        final double vh = hi - s;
        mFracHi = hi;
        mFracLo = (s - (hi - vh)) + (e - vh);
    }

    static double normalizeZero(final double value) {
        return value == 0.0 ? 0.0 : value;
    }

    static boolean boundStrip(
            final ParallaxResolverKernel state,
            final ParallaxProjectionEngine.Plane background,
            final ParallaxProjectionEngine.Config config) {
        final int viewport = background.viewport();
        final long extent = background.extent(state.mScene);
        if (extent < 0L) {
            return false;
        }
        if ((state.mStart < 0L || (state.mStart == 0L && state.mSubpixel <= 0.0))
                && (state.mStart + extent > viewport
                        || (state.mStart + extent == viewport && state.mSubpixel >= 0.0))) {
            return true;
        }
        final long gap = state.mWrap ? background.spacing() : 0L;
        final long underfillLimit = Math.max(0L, (long) viewport - gap);
        final long prefixLimit = Math.max(0L, state.mStart);
        long prefix = boundedDistance(background, config, 0, state.mScene, prefixLimit);
        if (prefix == ParallaxProjectionEngine.UNKNOWN) {
            return false;
        }
        final long suffixLimit = Math.max(underfillLimit - prefix, (long) viewport - state.mStart);
        final int last = background.count() - 1;
        final long suffix = boundedSuffix(background, config, state.mScene, last, suffixLimit);
        if (suffix == ParallaxProjectionEngine.UNKNOWN) {
            return false;
        }
        if (prefix + suffix <= underfillLimit && prefix > prefixLimit) {
            prefix = boundedDistance(background, config, 0, state.mScene, underfillLimit - suffix);
            if (prefix == ParallaxProjectionEngine.UNKNOWN) {
                return false;
            }
        }
        final long length = prefix + suffix;
        if (length + gap <= viewport) {
            final long remaining = viewport - length;
            final long inset;
            if (config.mUnderfill == ParallaxProjectionEngine.GRAVITY_START) {
                inset = 0L;
            } else if (config.mUnderfill == ParallaxProjectionEngine.GRAVITY_END) {
                inset = remaining;
            } else {
                inset = remaining / 2L;
            }
            state.mScene = 0;
            state.mStart = inset;
            state.mSubpixel = 0.0;
            state.mWrap = false;
        } else if (!state.mWrap && config.mEdges != ParallaxProjectionEngine.EDGES_GUTTERS) {
            final long minStart = viewport - suffix;
            if (state.mStart < minStart || (state.mStart == minStart && state.mSubpixel < 0.0)) {
                state.mStart = minStart;
                state.mSubpixel = 0.0;
            } else if (state.mStart > prefix || (state.mStart == prefix && state.mSubpixel > 0.0)) {
                state.mStart = prefix;
                state.mSubpixel = 0.0;
            }
        }
        return true;
    }

    private static long boundedDistance(
            final ParallaxProjectionEngine.Plane background,
            final ParallaxProjectionEngine.Config config,
            final int first,
            final int last,
            final long limit) {
        if (first == last) {
            return 0L;
        }
        final long indexed = background.distance(first, last, false);
        if (indexed != ParallaxProjectionEngine.UNKNOWN) {
            return indexed;
        }
        long dist = 0L;
        for (int cell = last - 1; cell >= first && dist <= limit; cell--) {
            final long extent = background.extent(cell);
            if (extent < 0L) {
                return ParallaxProjectionEngine.UNKNOWN;
            }
            final long step = extent + background.spacing();
            if (step <= 0L) {
                return measuredEdgeDistance(background, config, first, last);
            }
            dist += step;
        }
        return dist;
    }

    private static long boundedSuffix(
            final ParallaxProjectionEngine.Plane background,
            final ParallaxProjectionEngine.Config config,
            final int cell,
            final int last,
            final long limit) {
        final long extent = background.extent(cell);
        if (cell == last || extent < 0L) {
            return extent < 0L ? ParallaxProjectionEngine.UNKNOWN : extent;
        }
        if (extent > limit) {
            return extent;
        }
        final long indexed = background.distance(cell, last, false);
        if (indexed != ParallaxProjectionEngine.UNKNOWN) {
            final long finalExtent = background.extent(last);
            return finalExtent < 0L ? ParallaxProjectionEngine.UNKNOWN : indexed + finalExtent;
        }
        long length = extent;
        for (int i = cell + 1; i <= last && length <= limit; i++) {
            final long next = background.extent(i);
            if (next < 0L) {
                return ParallaxProjectionEngine.UNKNOWN;
            }
            final long step = background.spacing() + next;
            if (step <= 0L) {
                final long full = measuredEdgeDistance(background, config, cell, last);
                final long finalExtent = background.extent(last);
                return full == ParallaxProjectionEngine.UNKNOWN || finalExtent < 0L
                        ? ParallaxProjectionEngine.UNKNOWN
                        : full + finalExtent;
            }
            length += step;
        }
        return length;
    }

    private static long measuredEdgeDistance(
            final ParallaxProjectionEngine.Plane background,
            final ParallaxProjectionEngine.Config config,
            final int first,
            final int last) {
        if (config.mFallback == ParallaxProjectionEngine.FALLBACK_LOCAL) {
            return ParallaxProjectionEngine.UNKNOWN;
        }
        return background.distance(first, last, true);
    }
}
