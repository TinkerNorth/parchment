// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Resolves a committed physical pose in coordinates local to its first drawn logical cell. */
final class ParallaxProjection {
    static final long UNKNOWN = Long.MIN_VALUE;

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

    int mScene;
    long mStart;
    boolean mIsolated;
    boolean mWrap;
    int mReadingLine;

    private final Stop mLower = new Stop();
    private final Stop mUpper = new Stop();
    private final Chapter mAnchor = new Chapter();
    private final Chapter mNeighbor = new Chapter();
    private final Chapter mNext = new Chapter();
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
        clearMap();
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
        if (foregroundCell < 0
                || foregroundCell >= foreground.count()
                || background.count() <= 0
                || foreground.viewport() <= 0
                || background.viewport() <= 0) return false;
        if (!prepareMap()) return false;
        final int first = first(foregroundCell);
        final long fromFirst = distance(foreground, first, foregroundCell);
        if (fromFirst == UNKNOWN || !chapter(mAnchor, first, foregroundStart - fromFirst, 0))
            return false;

        mLower.mPose = null;
        mUpper.mPose = null;
        offerChapter(mAnchor);
        final boolean overlap = foreground.spacing() < 0 || mAnchor.mExtent == 0;
        if ((mLower.mPose == null || overlap) && !neighbors(-1)) return false;
        if ((mUpper.mPose == null || overlap) && !neighbors(1)) return false;
        if (options.mEdges == ParallaxOptions.Edges.ENDS_TOGETHER
                && !foreground.circular()
                && !mIsolated
                && !offerEndpoints(foregroundCell, foregroundStart, effectiveAlignment))
            return false;
        return place() && (mIsolated || boundStrip());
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

    private void offer(final Chapter chapter, final long source, final Pose pose) {
        if (source <= 0
                && (mLower.mPose == null
                        || source > mLower.mSource
                        || recoversMissing(mLower, source, chapter))) {
            mLower.set(source, chapter.mTarget, chapter.mFirst, chapter.mCycle, pose);
        }
        if (source >= 0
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
                    bound.mTarget < 0
                            && lastStop == 0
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
        final boolean outside = first ? source >= 0 : source <= 0;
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

    private boolean hold(final Stop stop) {
        if (stop.mTarget < 0) return false;
        final long offset = offset(stop.mTarget, stop.mPose);
        if (offset == UNKNOWN) return false;
        mScene = stop.mTarget;
        mStart = -offset;
        return true;
    }

    private boolean place() {
        if (mLower.mPose == null) return mUpper.mPose != null && hold(mUpper);
        if (mUpper.mPose == null || mLower.mSource == mUpper.mSource) return hold(mLower);
        if (mLower.mTarget < 0 || mUpper.mTarget < 0) return false;
        final long span = mUpper.mSource - mLower.mSource;
        final double fraction = -(double) mLower.mSource / span;
        final boolean seam = mLower.mCycle != mUpper.mCycle;
        final boolean transition = seam || mLower.mChapter != mUpper.mChapter;
        if (transition && (mIsolated || (seam && !mWrap))) {
            final boolean holdAcrossSeam = seam && mOptions.mSeam == ParallaxOptions.Seam.HOLD;
            final boolean later = !holdAcrossSeam && fraction >= mOptions.mHandoff;
            return hold(later ? mUpper : mLower);
        }
        return interpolate(fraction, seam);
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
        final long progress =
                smooth
                        ? Math.round(t * span)
                        : roundedTravel(-mLower.mSource, mUpper.mSource - mLower.mSource, span);
        if (t <= 0.5) {
            mScene = mLower.mTarget;
            mStart = -start - progress;
        } else {
            mScene = mUpper.mTarget;
            mStart = travel - start - progress;
        }
        return true;
    }

    private static long roundedTravel(
            final long numerator, final long denominator, final long travel) {
        if (travel == 0) return 0;
        if (numerator <= Long.MAX_VALUE / travel) {
            final long product = numerator * travel;
            final long remainder = product % denominator;
            final boolean roundUp = remainder >= denominator - remainder;
            return product / denominator + (roundUp ? 1 : 0);
        }
        // A distant sparse target can exceed double's pixel precision. Divide the product
        // bit by bit, keeping the remainder smaller than the denominator throughout.
        long whole = 0;
        long remainder = 0;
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
        return whole + (remainder >= denominator - remainder ? 1 : 0);
    }

    private boolean boundStrip() {
        final int viewport = mBackground.viewport();
        final long extent = mBackground.extent(mScene);
        if (extent < 0) return false;
        if (mStart <= 0 && mStart + extent >= viewport) return true;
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
            mWrap = false;
        } else if (!mWrap && mOptions.mEdges != ParallaxOptions.Edges.GUTTERS) {
            mStart = Math.min(prefix, Math.max(viewport - suffix, mStart));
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
