// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

/** Reusable mutable double-double arithmetic register for exact subpixel parallax interpolation. */
final class ParallaxDoubleDouble {
    private static final double SPLIT = 134217729.0;
    private static final long HIGH_BITS_MASK = ~0x3FFFFFL;

    double mHi;
    double mLo;

    void set(final double hi, final double lo) {
        mHi = hi;
        mLo = lo;
    }

    void setLong(final long value) {
        final long hiBits = value & HIGH_BITS_MASK;
        final long loBits = value - hiBits;
        final double a = hiBits;
        final double b = loBits;
        final double s = a + b;
        final double v = s - a;
        mHi = s;
        mLo = (a - (s - v)) + (b - v);
    }

    void negate() {
        mHi = -mHi;
        mLo = -mLo;
    }

    void setAdd(final ParallaxDoubleDouble a, final ParallaxDoubleDouble b) {
        final double s1 = a.mHi + b.mHi;
        final double v1 = s1 - a.mHi;
        final double s2 = (a.mHi - (s1 - v1)) + (b.mHi - v1);
        final double t1 = a.mLo + b.mLo;
        final double v2 = t1 - a.mLo;
        final double t2 = (a.mLo - (t1 - v2)) + (b.mLo - v2);
        final double c = s2 + t1;
        final double vh = s1 + c;
        final double vl = c - (vh - s1);
        final double w = t2 + vl;
        final double hi = vh + w;
        mHi = hi;
        mLo = w - (hi - vh);
    }

    void setAdd(final ParallaxDoubleDouble a, final double b) {
        final double s = a.mHi + b;
        final double v = s - a.mHi;
        final double e = (a.mHi - (s - v)) + (b - v) + a.mLo;
        final double hi = s + e;
        final double vh = hi - s;
        mHi = hi;
        mLo = (s - (hi - vh)) + (e - vh);
    }

    void setMul(final ParallaxDoubleDouble a, final ParallaxDoubleDouble b) {
        final double p = a.mHi * b.mHi;
        final double ca = SPLIT * a.mHi;
        final double aHi = ca - (ca - a.mHi);
        final double aLo = a.mHi - aHi;
        final double cb = SPLIT * b.mHi;
        final double bHi = cb - (cb - b.mHi);
        final double bLo = b.mHi - bHi;
        final double err =
                ((aHi * bHi - p) + aHi * bLo + aLo * bHi)
                        + aLo * bLo
                        + a.mHi * b.mLo
                        + a.mLo * b.mHi;
        final double hi = p + err;
        mHi = hi;
        mLo = err - (hi - p);
    }

    void setMulDouble(final ParallaxDoubleDouble a, final double b) {
        final double p = a.mHi * b;
        final double ca = SPLIT * a.mHi;
        final double aHi = ca - (ca - a.mHi);
        final double aLo = a.mHi - aHi;
        final double cb = SPLIT * b;
        final double bHi = cb - (cb - b);
        final double bLo = b - bHi;
        final double err = ((aHi * bHi - p) + aHi * bLo + aLo * bHi) + aLo * bLo + a.mLo * b;
        final double hi = p + err;
        mHi = hi;
        mLo = err - (hi - p);
    }

    void setDiv(
            final ParallaxDoubleDouble a,
            final ParallaxDoubleDouble b,
            final ParallaxDoubleDouble scratch) {
        final double q1 = a.mHi / b.mHi;
        scratch.setMulDouble(b, q1);
        scratch.negate();
        scratch.setAdd(a, scratch);
        final double q2 = scratch.mHi / b.mHi;
        final double rHi = scratch.mHi;
        final double rLo = scratch.mLo;
        scratch.setMulDouble(b, q2);
        final double s1 = rHi - scratch.mHi;
        final double v = s1 - rHi;
        final double s2 = (rHi - (s1 - v)) + (-scratch.mHi - v) + rLo - scratch.mLo;
        final double q3 = (s1 + s2) / b.mHi;
        final double hi = q1 + q2;
        final double vq = hi - q1;
        final double lo = (q1 - (hi - vq)) + (q2 - vq) + q3;
        final double normHi = hi + lo;
        mHi = normHi;
        mLo = lo - (normHi - hi);
    }
}
