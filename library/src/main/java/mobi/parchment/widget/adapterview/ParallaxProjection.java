// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Resolves a committed physical pose in coordinates local to its first drawn logical cell. */
final class ParallaxProjection {
    static final long UNKNOWN = Long.MIN_VALUE;
    private static final double SPLIT = 134217729.0;
    private static final double SCALE_21 = 2097152.0;
    private static final double SCALE_42 = 4398046511104.0;
    private static final long LIMB_MASK = 0x1FFFFFL;
    private static final long HIGH_BITS_MASK = ~0x3FFFFFL;
    private static final double MAX_SUBPIXEL_SHIFT = 4611686018427387904.0;

    interface Plane {
        int count();

        int viewport();

        int spacing();

        boolean circular();

        long generation();

        long key(int cell);

        long extent(int cell);

        /** Start-to-start distance between two ordered cells in one occurrence. */
        long distance(int first, int last, boolean traverse);

        default SnapAlignment snapAlignment() {
            return null;
        }

        default SnapPosition boundAlignment(final SnapPosition fallback) {
            return fallback;
        }

        default boolean boundsToContent() {
            return true;
        }
    }

    private enum Pose {
        ALIGNED,
        ENTRY,
        EXIT,
        CONTENT_START,
        CONTENT_END
    }

    private static final class Stop {
        long mSource;
        int mTarget;
        int mChapter;
        int mCycle;
        Pose mPose;

        void set(
                final long source,
                final int target,
                final int chapter,
                final int cycle,
                final Pose pose) {
            mSource = source;
            mTarget = target;
            mChapter = chapter;
            mCycle = cycle;
            mPose = pose;
        }
    }

    private static final class Chapter {
        int mFirst;
        int mLast;
        int mTarget;
        int mCycle;
        long mStart;
        long mExtent;
        long mEntry;
        long mExit;
        long mAligned;
    }

    private static final class DoubleDouble {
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

        void setAdd(final DoubleDouble a, final DoubleDouble b) {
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

        void setAdd(final DoubleDouble a, final double b) {
            final double s = a.mHi + b;
            final double v = s - a.mHi;
            final double e = (a.mHi - (s - v)) + (b - v) + a.mLo;
            final double hi = s + e;
            final double vh = hi - s;
            mHi = hi;
            mLo = (s - (hi - vh)) + (e - vh);
        }

        void setMul(final DoubleDouble a, final DoubleDouble b) {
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

        void setMulDouble(final DoubleDouble a, final double b) {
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

        void setDiv(final DoubleDouble a, final DoubleDouble b, final DoubleDouble scratch) {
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

    int mScene;
    int mForegroundFirstCell = -1;
    int mForegroundLastCell = -1;
    int mForwardHandoffScene = -1;
    double mForwardHandoffDistancePx = Double.POSITIVE_INFINITY;
    int mBackwardHandoffScene = -1;
    double mBackwardHandoffDistancePx = Double.POSITIVE_INFINITY;
    long mStart;
    double mSubpixel;
    boolean mIsolated;
    boolean mWrap;
    int mReadingLine;

    private final Stop mLower = new Stop();
    private final Stop mUpper = new Stop();
    private final Chapter mAnchor = new Chapter();
    private final Chapter mNeighbor = new Chapter();
    private final Chapter mNext = new Chapter();
    private final DoubleDouble mDdNum = new DoubleDouble();
    private final DoubleDouble mDdDen = new DoubleDouble();
    private final DoubleDouble mDdU = new DoubleDouble();
    private final DoubleDouble mDdU2 = new DoubleDouble();
    private final DoubleDouble mDdTmp = new DoubleDouble();
    private final DoubleDouble mDdT = new DoubleDouble();
    private final DoubleDouble mDdScratch = new DoubleDouble();
    private long mWhole;
    private double mFracHi;
    private double mFracLo;
    private double mForegroundSubpixel;
    private Plane mForeground;
    private Plane mBackground;
    private ParallaxOptions mOptions;
    private SnapPosition mAlignment;
    private SnapAlignment mCustomAlignment;
    private boolean mReduced;
    private ParallaxSceneMap mMap;
    private Plane mMappedForeground;
    private Plane mMappedBackground;
    private long mForegroundGeneration;
    private long mBackgroundGeneration;
    private int[] mTargets;
    private int[] mFirst;
    private int[] mLast;
    private int mOrderConflict = -1;
    private int mPreviousTargetScene;

    void clear() {
        mForeground = null;
        mBackground = null;
        mOptions = null;
        mWrap = false;
        mSubpixel = 0.0;
        mForegroundSubpixel = 0.0;
        mForegroundFirstCell = -1;
        mForegroundLastCell = -1;
        mForwardHandoffScene = -1;
        mForwardHandoffDistancePx = Double.POSITIVE_INFINITY;
        mBackwardHandoffScene = -1;
        mBackwardHandoffDistancePx = Double.POSITIVE_INFINITY;
        clearMap();
    }

    /**
     * Read-only lookup mapping a foreground cell ordinal to its target background scene ordinal
     * using cached {@code mTargets} (or 1:1 ordinal pairing when unmapped), applying {@code mWrap}
     * modulo safely when active and returning {@code -1} when out of bounds or unpaired.
     */
    int peekTargetScene(final int foregroundCell, final int backgroundCount) {
        if (backgroundCount <= 0) {
            return -1;
        }
        final int[] targets = mTargets;
        if (mMap != null && targets != null) {
            final int foregroundCount = targets.length;
            if (foregroundCount <= 0) {
                return -1;
            }
            final int cell;
            if (foregroundCell >= 0 && foregroundCell < foregroundCount) {
                cell = foregroundCell;
            } else if (mWrap) {
                cell = floorMod(foregroundCell, foregroundCount);
            } else {
                return -1;
            }
            final int target = targets[cell];
            return target >= 0 && target < backgroundCount ? target : -1;
        }
        if (mOptions != null && mOptions.mSceneMap != null) {
            return -1;
        }
        if (foregroundCell >= 0 && foregroundCell < backgroundCount) {
            return foregroundCell;
        }
        if (mWrap) {
            return floorMod(foregroundCell, backgroundCount);
        }
        return -1;
    }

    private static int floorMod(final int value, final int modulus) {
        final int remainder = value % modulus;
        return remainder < 0 ? remainder + modulus : remainder;
    }

    private void clearMap() {
        mMap = null;
        mMappedForeground = null;
        mMappedBackground = null;
        mTargets = null;
        mFirst = null;
        mLast = null;
    }

    boolean resolve(
            final Plane foreground,
            final int foregroundCell,
            final long foregroundStart,
            final SnapPosition effectiveAlignment,
            final Plane background,
            final ParallaxOptions options,
            final boolean reducedMotion) {
        return resolve(
                foreground,
                foregroundCell,
                foregroundStart,
                0.0,
                effectiveAlignment,
                background,
                options,
                reducedMotion);
    }

    boolean resolve(
            final Plane foreground,
            final int foregroundCell,
            final long foregroundStart,
            final double foregroundSubpixel,
            final SnapPosition effectiveAlignment,
            final Plane background,
            final ParallaxOptions options,
            final boolean reducedMotion) {
        mForeground = foreground;
        mBackground = background;
        mOptions = options;
        mReduced = reducedMotion;
        mIsolated =
                reducedMotion || options.mPresentation == ParallaxOptions.Presentation.ONE_SCENE;
        mWrap = foreground.circular() && options.mSeam == ParallaxOptions.Seam.WRAP;
        mAlignment = alignment(options.mAlignment, effectiveAlignment);
        mCustomAlignment =
                options.mAlignment == ParallaxOptions.Alignment.SNAP
                        ? foreground.snapAlignment()
                        : null;
        mReadingLine = (int) -aligned(0, background.viewport(), mAlignment, mCustomAlignment);
        mScene = -1;
        mForegroundFirstCell = -1;
        mForegroundLastCell = -1;
        mForwardHandoffScene = -1;
        mForwardHandoffDistancePx = Double.POSITIVE_INFINITY;
        mBackwardHandoffScene = -1;
        mBackwardHandoffDistancePx = Double.POSITIVE_INFINITY;
        mSubpixel = 0.0;
        if (Double.isNaN(foregroundSubpixel) || Double.isInfinite(foregroundSubpixel)) return false;
        long start = foregroundStart;
        double subpixel = normalizeZero(foregroundSubpixel);
        if (subpixel < -0.5 || subpixel > 0.5) {
            final double rounded = Math.rint(subpixel);
            if (Math.abs(rounded) >= MAX_SUBPIXEL_SHIFT) return false;
            final long shift = (long) rounded;
            if ((shift > 0 && start > Long.MAX_VALUE - shift)
                    || (shift < 0 && start < Long.MIN_VALUE - shift)) return false;
            start += shift;
            subpixel = normalizeZero(subpixel - rounded);
        }
        if (start == Long.MIN_VALUE) return false;
        mForegroundSubpixel = subpixel;
        if (foregroundCell < 0
                || foregroundCell >= foreground.count()
                || background.count() <= 0
                || foreground.viewport() <= 0
                || background.viewport() <= 0) return false;
        if (!prepareMap()) return false;
        final int first = first(foregroundCell);
        final long fromFirst = distance(foreground, first, foregroundCell);
        if (fromFirst == UNKNOWN || !chapter(mAnchor, first, start - fromFirst, 0)) return false;

        mLower.mPose = null;
        mUpper.mPose = null;
        offerChapter(mAnchor);
        final boolean overlap = foreground.spacing() < 0 || mAnchor.mExtent == 0;
        if ((mLower.mPose == null || overlap) && !neighbors(-1)) return false;
        if ((mUpper.mPose == null || overlap) && !neighbors(1)) return false;
        if (options.mEdges == ParallaxOptions.Edges.ENDS_TOGETHER
                && !foreground.circular()
                && !mIsolated
                && !offerEndpoints(foregroundCell, start, effectiveAlignment)) return false;
        if (!place()) return false;
        if (!mIsolated && !boundStrip()) {
            mSubpixel = 0.0;
            return false;
        }
        return true;
    }

    private static SnapPosition alignment(
            final ParallaxOptions.Alignment requested, final SnapPosition nativeSnap) {
        switch (requested) {
            case START:
                return SnapPosition.start;
            case END:
                return SnapPosition.end;
            case CENTER:
                return SnapPosition.center;
            default:
                return nativeSnap == SnapPosition.onScreen ? SnapPosition.center : nativeSnap;
        }
    }

    private static long aligned(
            final long extent,
            final int viewport,
            final SnapPosition alignment,
            final SnapAlignment custom) {
        if (custom != null) return -custom.start(viewport, extent);
        final long difference = extent - viewport;
        switch (alignment) {
            case start:
                return 0;
            case end:
                return difference;
            default:
                return difference / 2;
        }
    }

    private boolean prepareMap() {
        if (mOptions.mSceneMap == null) {
            if (mMap != null) clearMap();
            return mForeground.count() == mBackground.count();
        }
        final long foregroundGeneration = mForeground.generation();
        final long backgroundGeneration = mBackground.generation();
        if (mOptions.mSceneMap == mMap
                && mForeground == mMappedForeground
                && mBackground == mMappedBackground
                && foregroundGeneration == mForegroundGeneration
                && backgroundGeneration == mBackgroundGeneration
                && mTargets.length == mForeground.count()) return validateMapOrder();
        final int[] targets;
        try {
            targets =
                    mOptions.mSceneMap.resolve(
                            mForeground, mBackground, foregroundGeneration, backgroundGeneration);
        } catch (final RuntimeException changed) {
            if (foregroundGeneration == mForeground.generation()
                    && backgroundGeneration == mBackground.generation()) throw changed;
            return false;
        }
        if (targets == null
                || foregroundGeneration != mForeground.generation()
                || backgroundGeneration != mBackground.generation()) return false;
        final int count = targets.length;
        final int[] first = new int[count];
        final int[] last = new int[count];
        mOrderConflict = -1;
        int known = -1;
        for (int i = 0; i < count; i++) {
            if (targets[i] >= 0) {
                if (known >= 0 && targets[known] > targets[i] && mOrderConflict < 0) {
                    mOrderConflict = i;
                    mPreviousTargetScene = known;
                }
                known = i;
            }
            final boolean continues = i > 0 && targets[i] >= 0 && targets[i] == targets[i - 1];
            first[i] = continues ? first[i - 1] : i;
        }
        for (int i = count - 1; i >= 0; i--) {
            final boolean continues = i + 1 < count && first[i + 1] == first[i];
            last[i] = continues ? last[i + 1] : i;
        }
        mMap = mOptions.mSceneMap;
        mMappedForeground = mForeground;
        mMappedBackground = mBackground;
        mForegroundGeneration = foregroundGeneration;
        mBackgroundGeneration = backgroundGeneration;
        mTargets = targets;
        mFirst = first;
        mLast = last;
        return validateMapOrder();
    }

    private boolean validateMapOrder() {
        if (!mIsolated && mOrderConflict >= 0) throw conflict(mPreviousTargetScene, mOrderConflict);
        return true;
    }

    private int first(final int cell) {
        return mMap == null ? cell : mFirst[cell];
    }

    private int last(final int cell) {
        return mMap == null ? cell : mLast[cell];
    }

    private int target(final int cell) {
        return mMap == null ? cell : mTargets[cell];
    }

    private long distance(final Plane plane, final int first, final int last) {
        if (first == last) return 0;
        return plane.distance(first, last, mOptions.mFallback == ParallaxOptions.Fallback.MEASURE);
    }

    private boolean chapter(final Chapter out, final int first, final long start, final int cycle) {
        final int last = last(first);
        final long distance = distance(mForeground, first, last);
        final long lastExtent = mForeground.extent(last);
        if (distance == UNKNOWN || lastExtent < 0) return false;
        out.mFirst = first;
        out.mLast = last;
        out.mCycle = cycle;
        out.mStart = start;
        out.mTarget = target(first);
        out.mExtent = distance + lastExtent;
        final int viewport = mForeground.viewport();
        out.mAligned = start + aligned(out.mExtent, viewport, mAlignment, mCustomAlignment);
        final boolean pan =
                out.mExtent > viewport && mOptions.mInterior == ParallaxOptions.Interior.PAN;
        out.mEntry = pan ? start : out.mAligned;
        out.mExit = pan ? start + out.mExtent - viewport : out.mAligned;
        return true;
    }

    private void offerChapter(final Chapter chapter) {
        if (chapter.mEntry == chapter.mExit) {
            offer(chapter, chapter.mAligned, Pose.ALIGNED);
            return;
        }
        offer(chapter, chapter.mEntry, Pose.ENTRY);
        if (chapter.mAligned > chapter.mEntry && chapter.mAligned < chapter.mExit) {
            offer(chapter, chapter.mAligned, Pose.ALIGNED);
        }
        offer(chapter, chapter.mExit, Pose.EXIT);
    }

    private boolean isAtOrBeforeOrigin(final long source) {
        return mForegroundSubpixel > 0.0 ? source < 0 : source <= 0;
    }

    private boolean isAtOrAfterOrigin(final long source) {
        return mForegroundSubpixel < 0.0 ? source > 0 : source >= 0;
    }

    private void offer(final Chapter chapter, final long source, final Pose pose) {
        if (isAtOrBeforeOrigin(source)
                && (mLower.mPose == null
                        || source > mLower.mSource
                        || recoversMissing(mLower, source, chapter))) {
            mLower.set(source, chapter.mTarget, chapter.mFirst, chapter.mCycle, pose);
        }
        if (isAtOrAfterOrigin(source)
                && (mUpper.mPose == null
                        || source < mUpper.mSource
                        || recoversMissing(mUpper, source, chapter))) {
            mUpper.set(source, chapter.mTarget, chapter.mFirst, chapter.mCycle, pose);
        }
    }

    private static boolean recoversMissing(
            final Stop stop, final long source, final Chapter chapter) {
        return stop.mSource == source && stop.mTarget < 0 && chapter.mTarget >= 0;
    }

    private boolean neighbors(final int step) {
        Chapter previous = mAnchor;
        Chapter next = mNeighbor;
        final long count = mForeground.count();
        for (long visited = 0; visited < count; ) {
            final boolean forward = step > 0;
            int member = forward ? previous.mLast + 1 : previous.mFirst - 1;
            int cycle = previous.mCycle;
            if (member == count || member < 0) {
                if (!mForeground.circular()) return true;
                member = forward ? 0 : (int) count - 1;
                cycle += step;
            }
            final int first = first(member);
            if (forward) {
                final long start = previous.mStart + previous.mExtent + mForeground.spacing();
                if (!chapter(next, first, start, cycle)) return false;
                validateAdjacent(previous, next);
            } else {
                if (!chapter(next, first, 0, cycle)) return false;
                final long start = previous.mStart - mForeground.spacing() - next.mExtent;
                next.mStart += start;
                next.mEntry += start;
                next.mAligned += start;
                next.mExit += start;
                validateAdjacent(next, previous);
            }
            offerChapter(next);
            final Stop bound = forward ? mUpper : mLower;
            final long lastStop = forward ? next.mExit : next.mEntry;
            final boolean coincidentMissing =
                    bound.mPose != null
                            && bound.mTarget < 0
                            && lastStop == bound.mSource
                            && (mForeground.spacing() < 0 || next.mExtent == 0);
            if (bound.mPose != null && !coincidentMissing) return true;
            visited += (long) next.mLast - first + 1;
            previous = next;
            next = previous == mNeighbor ? mNext : mNeighbor;
        }
        return true;
    }

    private void validateAdjacent(final Chapter left, final Chapter right) {
        if (left.mExit > right.mEntry) throw conflict(left.mFirst, right.mFirst);
        if (left.mCycle == right.mCycle
                && !mIsolated
                && left.mTarget >= 0
                && right.mTarget >= 0
                && left.mTarget > right.mTarget) throw conflict(left.mFirst, right.mFirst);
        if (left.mExit != right.mEntry || left.mTarget < 0 || right.mTarget < 0) return;
        if (mIsolated && left.mTarget != right.mTarget) throw conflict(left.mFirst, right.mFirst);
        final Pose leftPose = left.mEntry == left.mExit ? Pose.ALIGNED : Pose.EXIT;
        final Pose rightPose = right.mEntry == right.mExit ? Pose.ALIGNED : Pose.ENTRY;
        final long travel = targetTravel(left.mTarget, right.mTarget, right.mCycle != left.mCycle);
        final long leftOffset = offset(left.mTarget, leftPose);
        final long rightOffset = offset(right.mTarget, rightPose);
        if (travel != UNKNOWN
                && leftOffset != UNKNOWN
                && rightOffset != UNKNOWN
                && leftOffset != travel + rightOffset) throw conflict(left.mFirst, right.mFirst);
    }

    private IllegalArgumentException conflict(final int first, final int last) {
        return new IllegalArgumentException(
                "Conflicting parallax landmarks for foreground scenes "
                        + keyLabel(first)
                        + " and "
                        + keyLabel(last));
    }

    private String keyLabel(final int cell) {
        return mMap != null && mMap.usesKeys()
                ? Long.toString(mForeground.key(cell))
                : Integer.toString(cell);
    }

    private boolean offerEndpoints(final int cell, final long start, final SnapPosition snap) {
        final int last = mForeground.count() - 1;
        final long prefix = distance(mForeground, 0, cell);
        final long suffix = distance(mForeground, cell, last);
        final long firstExtent = mForeground.extent(0);
        final long lastExtent = mForeground.extent(last);
        if (prefix == UNKNOWN || suffix == UNKNOWN || firstExtent < 0 || lastExtent < 0)
            return false;
        final int viewport = mForeground.viewport();
        final boolean bound = mForeground.boundsToContent();
        final SnapPosition nativeSnap = mForeground.boundAlignment(snap);
        final long begin =
                start
                        - prefix
                        + (bound
                                ? 0
                                : aligned(
                                        firstExtent,
                                        viewport,
                                        nativeSnap,
                                        mForeground.snapAlignment()));
        final long end =
                start
                        + suffix
                        + (bound
                                ? lastExtent - viewport
                                : aligned(
                                        lastExtent,
                                        viewport,
                                        nativeSnap,
                                        mForeground.snapAlignment()));
        if (begin >= end) return true;
        registerEndpoint(begin, 0, 0, Pose.CONTENT_START, true);
        registerEndpoint(end, mBackground.count() - 1, last, Pose.CONTENT_END, false);
        return true;
    }

    private void registerEndpoint(
            final long source,
            final int target,
            final int chapter,
            final Pose pose,
            final boolean first) {
        final boolean outside = first ? isAtOrAfterOrigin(source) : isAtOrBeforeOrigin(source);
        if (outside) {
            mLower.set(source, target, chapter, 0, pose);
            mUpper.set(source, target, chapter, 0, pose);
            return;
        }
        final Stop stop = first ? mLower : mUpper;
        final boolean closer = first ? stop.mSource <= source : stop.mSource >= source;
        if (stop.mPose == null || closer) stop.set(source, target, chapter, 0, pose);
    }

    private long offset(final int target, final Pose pose) {
        final long extent = mBackground.extent(target);
        if (extent < 0) return UNKNOWN;
        final long travel = extent - mBackground.viewport();
        if (pose == Pose.CONTENT_START) return 0;
        if (pose == Pose.CONTENT_END) return travel;
        if (travel > 0 && !mReduced) {
            if (pose == Pose.ENTRY) return 0;
            if (pose == Pose.EXIT) return travel;
        }
        return aligned(extent, mBackground.viewport(), mAlignment, mCustomAlignment);
    }

    private void recordForegroundChapter(final int chapterFirst) {
        if (chapterFirst < 0) {
            mForegroundFirstCell = -1;
            mForegroundLastCell = -1;
            return;
        }
        mForegroundFirstCell = chapterFirst;
        if (mMap != null && mLast != null && chapterFirst < mLast.length) {
            mForegroundLastCell = mLast[chapterFirst];
        } else {
            mForegroundLastCell = chapterFirst;
        }
    }

    private boolean hold(final Stop stop) {
        if (stop.mTarget < 0) return false;
        final long offset = offset(stop.mTarget, stop.mPose);
        if (offset == UNKNOWN) return false;
        mScene = stop.mTarget;
        recordForegroundChapter(stop.mChapter);
        mStart = -offset;
        mSubpixel = 0.0;
        return true;
    }

    private boolean place() {
        if (mLower.mPose == null) return mUpper.mPose != null && hold(mUpper);
        if (mUpper.mPose == null || mLower.mSource == mUpper.mSource) {
            if (mIsolated && mAnchor.mExtent > 0L) {
                final double stride =
                        (double) Math.max(1L, mAnchor.mExtent + mForeground.spacing());
                mForwardHandoffDistancePx = mOptions.mHandoff * stride;
                mBackwardHandoffDistancePx = (1.0 - mOptions.mHandoff) * stride;
            }
            return hold(mLower);
        }
        if (mLower.mTarget < 0 || mUpper.mTarget < 0) return false;
        final long span = mUpper.mSource - mLower.mSource;
        final double fraction;
        final double fractionLo;
        if (mForegroundSubpixel == 0.0) {
            fraction = -(double) mLower.mSource / span;
            fractionLo = 0.0;
        } else {
            mDdNum.setLong(-mLower.mSource);
            mDdNum.setAdd(mDdNum, -mForegroundSubpixel);
            mDdDen.setLong(span);
            mDdU.setDiv(mDdNum, mDdDen, mDdScratch);
            fraction = mDdU.mHi;
            fractionLo = mDdU.mLo;
        }
        final boolean seam = mLower.mCycle != mUpper.mCycle;
        final boolean transition = seam || mLower.mChapter != mUpper.mChapter;
        if (transition && (mIsolated || (seam && !mWrap))) {
            final boolean holdAcrossSeam = seam && mOptions.mSeam == ParallaxOptions.Seam.HOLD;
            final boolean reachedHandoff =
                    fraction > mOptions.mHandoff
                            || (fraction == mOptions.mHandoff && fractionLo >= 0.0);
            final boolean later = !holdAcrossSeam && reachedHandoff;
            if (mIsolated) {
                final double spanPx = (double) span;
                if (!later) {
                    if (!holdAcrossSeam && mUpper.mTarget != mLower.mTarget) {
                        mForwardHandoffScene = mUpper.mTarget;
                        mForwardHandoffDistancePx =
                                Math.max(0.0, (mOptions.mHandoff - fraction) * spanPx);
                    }
                    mBackwardHandoffDistancePx =
                            Math.max(0.0, (fraction + (1.0 - mOptions.mHandoff)) * spanPx);
                } else {
                    if (mLower.mTarget != mUpper.mTarget) {
                        mBackwardHandoffScene = mLower.mTarget;
                        mBackwardHandoffDistancePx =
                                Math.max(0.0, (fraction - mOptions.mHandoff) * spanPx);
                    }
                    mForwardHandoffDistancePx =
                            Math.max(0.0, ((1.0 - fraction) + mOptions.mHandoff) * spanPx);
                }
            }
            return hold(later ? mUpper : mLower);
        }
        return interpolate(fraction, seam);
    }

    int handoffScene(final int adapterDirection) {
        return adapterDirection > 0 ? mForwardHandoffScene : mBackwardHandoffScene;
    }

    double handoffDistancePx(final int adapterDirection) {
        return adapterDirection > 0 ? mForwardHandoffDistancePx : mBackwardHandoffDistancePx;
    }

    private long targetTravel(final int from, final int to, final boolean seam) {
        if (!seam) {
            if (from > to) return UNKNOWN;
            return distance(mBackground, from, to);
        }
        final int last = mBackground.count() - 1;
        final long tail = distance(mBackground, from, last);
        final long finalExtent = mBackground.extent(last);
        final long head = distance(mBackground, 0, to);
        if (tail == UNKNOWN || head == UNKNOWN || finalExtent < 0) return UNKNOWN;
        return tail + finalExtent + mBackground.spacing() + head;
    }

    private boolean interpolate(final double fraction, final boolean seam) {
        final long start = offset(mLower.mTarget, mLower.mPose);
        final long end = offset(mUpper.mTarget, mUpper.mPose);
        final long travel = targetTravel(mLower.mTarget, mUpper.mTarget, seam);
        if (start == UNKNOWN || end == UNKNOWN || travel == UNKNOWN) return false;
        final long span = travel + end - start;
        if (span < 0) throw conflict(mLower.mChapter, mUpper.mChapter);
        final boolean smooth = mOptions.mCurve == ParallaxOptions.Curve.SMOOTHSTEP;
        final double t = smooth ? fraction * fraction * (3 - 2 * fraction) : fraction;
        final long progress;
        if (span == 0) {
            mSubpixel = 0.0;
            progress = 0;
        } else if (!smooth && mForegroundSubpixel == 0.0) {
            progress = linearProgress(-mLower.mSource, mUpper.mSource - mLower.mSource, span);
        } else {
            progress = fractionalProgress(smooth, span);
        }
        if (t <= 0.5) {
            mScene = mLower.mTarget;
            recordForegroundChapter(mLower.mChapter);
            mStart = -start - progress;
        } else {
            mScene = mUpper.mTarget;
            recordForegroundChapter(mUpper.mChapter);
            mStart = travel - start - progress;
        }
        return true;
    }

    private long linearProgress(final long numerator, final long denominator, final long travel) {
        if (travel == 0 || numerator == 0) {
            mSubpixel = 0.0;
            return 0;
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
            // A distant sparse target can exceed double's pixel precision. Divide the product
            // bit by bit, keeping the remainder smaller than the denominator throughout.
            whole = 0;
            remainder = 0;
            for (long bit = Long.highestOneBit(travel); bit != 0; bit >>>= 1) {
                whole *= 2;
                if (remainder >= denominator - remainder) {
                    remainder -= denominator - remainder;
                    whole++;
                } else {
                    remainder += remainder;
                }
                if ((travel & bit) != 0) {
                    if (remainder >= denominator - numerator) {
                        remainder -= denominator - numerator;
                        whole++;
                    } else {
                        remainder += numerator;
                    }
                }
            }
        }
        if (remainder == 0) {
            mSubpixel = 0.0;
            return whole;
        }
        final long complement = denominator - remainder;
        if (remainder >= complement) {
            mSubpixel = (double) complement / denominator;
            return whole + 1;
        }
        mSubpixel = -(double) remainder / denominator;
        return whole;
    }

    private long fractionalProgress(final boolean smooth, final long span) {
        final long lowerDist = -mLower.mSource;
        final long upperDist = mUpper.mSource;
        final long denominator = upperDist - mLower.mSource;
        final boolean complement =
                lowerDist > upperDist || (lowerDist == upperDist && mForegroundSubpixel < 0.0);
        if (complement) {
            mDdNum.setLong(upperDist);
            if (mForegroundSubpixel != 0.0) mDdNum.setAdd(mDdNum, mForegroundSubpixel);
        } else {
            mDdNum.setLong(lowerDist);
            if (mForegroundSubpixel != 0.0) mDdNum.setAdd(mDdNum, -mForegroundSubpixel);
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

    private long scaleBySpan(final DoubleDouble t, final long span, final boolean complement) {
        final long s0 = span & LIMB_MASK;
        final long s1 = (span >>> 21) & LIMB_MASK;
        final long s2 = span >>> 42;
        mWhole = 0;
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
        if (x == 0.0) return;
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

    private static double normalizeZero(final double value) {
        return value == 0.0 ? 0.0 : value;
    }

    private boolean boundStrip() {
        final int viewport = mBackground.viewport();
        final long extent = mBackground.extent(mScene);
        if (extent < 0) return false;
        if ((mStart < 0 || (mStart == 0 && mSubpixel <= 0.0))
                && (mStart + extent > viewport
                        || (mStart + extent == viewport && mSubpixel >= 0.0))) return true;
        final long gap = mWrap ? mBackground.spacing() : 0;
        final long underfillLimit = Math.max(0, (long) viewport - gap);
        final long prefixLimit = Math.max(0, mStart);
        long prefix = boundedDistance(0, mScene, prefixLimit);
        if (prefix == UNKNOWN) return false;
        final long suffixLimit = Math.max(underfillLimit - prefix, (long) viewport - mStart);
        final int last = mBackground.count() - 1;
        final long suffix = boundedSuffix(mScene, last, suffixLimit);
        if (suffix == UNKNOWN) return false;
        if (prefix + suffix <= underfillLimit && prefix > prefixLimit) {
            prefix = boundedDistance(0, mScene, underfillLimit - suffix);
            if (prefix == UNKNOWN) return false;
        }
        final long length = prefix + suffix;
        if (length + gap <= viewport) {
            final long remaining = viewport - length;
            final long inset;
            switch (mOptions.mUnderfill) {
                case START:
                    inset = 0;
                    break;
                case END:
                    inset = remaining;
                    break;
                default:
                    inset = remaining / 2;
                    break;
            }
            mScene = 0;
            mStart = inset;
            mSubpixel = 0.0;
            mWrap = false;
        } else if (!mWrap && mOptions.mEdges != ParallaxOptions.Edges.GUTTERS) {
            final long minStart = viewport - suffix;
            if (mStart < minStart || (mStart == minStart && mSubpixel < 0.0)) {
                mStart = minStart;
                mSubpixel = 0.0;
            } else if (mStart > prefix || (mStart == prefix && mSubpixel > 0.0)) {
                mStart = prefix;
                mSubpixel = 0.0;
            }
        }
        return true;
    }

    // For a measured-only strip, stop as soon as the unseen edge cannot constrain this viewport.
    private long boundedDistance(final int first, final int last, final long limit) {
        if (first == last) return 0;
        final long indexed = mBackground.distance(first, last, false);
        if (indexed != UNKNOWN) return indexed;
        long distance = 0;
        for (int cell = last - 1; cell >= first && distance <= limit; cell--) {
            final long extent = mBackground.extent(cell);
            if (extent < 0) return UNKNOWN;
            final long step = extent + mBackground.spacing();
            if (step <= 0) return measuredEdgeDistance(first, last);
            distance += step;
        }
        return distance;
    }

    private long boundedSuffix(final int cell, final int last, final long limit) {
        final long extent = mBackground.extent(cell);
        if (cell == last || extent < 0) return extent < 0 ? UNKNOWN : extent;
        if (extent > limit) return extent;
        final long indexed = mBackground.distance(cell, last, false);
        if (indexed != UNKNOWN) {
            final long finalExtent = mBackground.extent(last);
            return finalExtent < 0 ? UNKNOWN : indexed + finalExtent;
        }
        long length = extent;
        for (int i = cell + 1; i <= last && length <= limit; i++) {
            final long next = mBackground.extent(i);
            if (next < 0) return UNKNOWN;
            final long step = mBackground.spacing() + next;
            if (step <= 0) {
                final long full = measuredEdgeDistance(cell, last);
                final long finalExtent = mBackground.extent(last);
                return full == UNKNOWN || finalExtent < 0 ? UNKNOWN : full + finalExtent;
            }
            length += step;
        }
        return length;
    }

    private long measuredEdgeDistance(final int first, final int last) {
        if (mOptions.mFallback == ParallaxOptions.Fallback.LOCAL) return UNKNOWN;
        return mBackground.distance(first, last, true);
    }
}
