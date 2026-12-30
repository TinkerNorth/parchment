// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

/**
 * Pure-JVM internal parallax pose resolver owned by {@link ParallaxProjectionEngine}, operating
 * with zero steady-state heap allocations.
 */
final class ParallaxResolverKernel {
    private static final double MAX_SUBPIXEL_SHIFT = 4611686018427387904.0;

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
        long mChapterStart;
        long mChapterEnd;
        long mEntry;
        long mExit;

        void set(final Chapter chapter, final long source, final Pose pose) {
            set(source, chapter.mTarget, chapter.mFirst, chapter.mCycle, pose);
            mChapterStart = chapter.mStart;
            mChapterEnd = chapter.mStart + chapter.mExtent;
            mEntry = chapter.mEntry;
            mExit = chapter.mExit;
        }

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
    int mForegroundFirstCell = -1;
    int mForegroundLastCell = -1;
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
    private final ParallaxStripBounder mBounder = new ParallaxStripBounder();

    private double mForegroundSubpixel;
    private ParallaxProjectionEngine.Plane mForeground;
    private ParallaxProjectionEngine.Plane mBackground;
    private ParallaxProjectionEngine.Config mConfig;
    private int mAlignment;
    private boolean mUseCustomAlignment;
    private boolean mReduced;
    private Object mMapToken;
    private boolean mMapUsesKeys;
    private Object mMappedForegroundToken;
    private Object mMappedBackgroundToken;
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
        mConfig = null;
        mWrap = false;
        mSubpixel = 0.0;
        mForegroundSubpixel = 0.0;
        mForegroundFirstCell = -1;
        mForegroundLastCell = -1;
        clearMap();
    }

    int peekTargetScene(final int foregroundCell, final int backgroundCount) {
        if (backgroundCount <= 0) {
            return -1;
        }
        final int[] targets = mTargets;
        if (mMapToken != null && targets != null) {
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
        if (mConfig != null && mConfig.mSceneMapping != null) {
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

    boolean resolve(
            final ParallaxProjectionEngine.Plane foreground,
            final Object foregroundToken,
            final int foregroundCell,
            final long foregroundStart,
            final double foregroundSubpixel,
            final int effectiveAlignment,
            final ParallaxProjectionEngine.Plane background,
            final Object backgroundToken,
            final ParallaxProjectionEngine.Config config,
            final boolean reducedMotion) {
        mForeground = foreground;
        mBackground = background;
        mConfig = config;
        mReduced = reducedMotion;
        mIsolated =
                reducedMotion
                        || config.mPresentation == ParallaxProjectionEngine.PRESENTATION_ONE_SCENE;
        mWrap = foreground.circular() && config.mSeam == ParallaxProjectionEngine.SEAM_WRAP;
        mAlignment = alignment(config.mAlignment, effectiveAlignment);
        mUseCustomAlignment =
                config.mAlignment == ParallaxProjectionEngine.ALIGNMENT_SNAP
                        && foreground.hasCustomAlignment();
        mReadingLine =
                (int)
                        -aligned(
                                0L,
                                background.viewport(),
                                mAlignment,
                                mUseCustomAlignment,
                                foreground);
        mScene = -1;
        mForegroundFirstCell = -1;
        mForegroundLastCell = -1;
        mSubpixel = 0.0;
        if (Double.isNaN(foregroundSubpixel) || Double.isInfinite(foregroundSubpixel)) {
            return false;
        }
        long start = foregroundStart;
        double subpixel = ParallaxStripBounder.normalizeZero(foregroundSubpixel);
        if (subpixel < -0.5 || subpixel > 0.5) {
            final double rounded = Math.rint(subpixel);
            if (Math.abs(rounded) >= MAX_SUBPIXEL_SHIFT) {
                return false;
            }
            final long shift = (long) rounded;
            if ((shift > 0L && start > Long.MAX_VALUE - shift)
                    || (shift < 0L && start < Long.MIN_VALUE - shift)) {
                return false;
            }
            start += shift;
            subpixel = ParallaxStripBounder.normalizeZero(subpixel - rounded);
        }
        if (start == Long.MIN_VALUE) {
            return false;
        }
        mForegroundSubpixel = subpixel;
        if (foregroundCell < 0
                || foregroundCell >= foreground.count()
                || background.count() <= 0
                || foreground.viewport() <= 0
                || background.viewport() <= 0) {
            return false;
        }
        if (!prepareMap(foregroundToken, backgroundToken)) {
            return false;
        }
        if (mIsolated && mMapToken == null) {
            mForegroundGeneration = foreground.generation();
            mBackgroundGeneration = background.generation();
        }
        final int first = first(foregroundCell);
        final long fromFirst = distance(foreground, first, foregroundCell);
        if (fromFirst == ParallaxProjectionEngine.UNKNOWN
                || !chapter(mAnchor, first, start - fromFirst, 0)) {
            return false;
        }

        mLower.mPose = null;
        mUpper.mPose = null;
        offerChapter(mAnchor);
        final boolean overlap = foreground.spacing() < 0 || mAnchor.mExtent == 0L;
        if ((mLower.mPose == null || overlap) && !neighbors(-1)) {
            return false;
        }
        if ((mUpper.mPose == null || overlap) && !neighbors(1)) {
            return false;
        }
        if (config.mEdges == ParallaxProjectionEngine.EDGES_ENDS_TOGETHER
                && !foreground.circular()
                && !mIsolated
                && !offerEndpoints(foregroundCell, start, effectiveAlignment)) {
            return false;
        }
        if (!place()) {
            return false;
        }
        if (!mIsolated && !ParallaxStripBounder.boundStrip(this, mBackground, mConfig)) {
            mSubpixel = 0.0;
            return false;
        }
        return true;
    }

    private void clearMap() {
        mMapToken = null;
        mMapUsesKeys = false;
        mMappedForegroundToken = null;
        mMappedBackgroundToken = null;
        mTargets = null;
        mFirst = null;
        mLast = null;
    }

    private static int floorMod(final int value, final int modulus) {
        final int remainder = value % modulus;
        return remainder < 0 ? remainder + modulus : remainder;
    }

    private static int alignment(final int requested, final int nativeSnap) {
        switch (requested) {
            case ParallaxProjectionEngine.ALIGNMENT_START:
                return ParallaxProjectionEngine.SNAP_START;
            case ParallaxProjectionEngine.ALIGNMENT_END:
                return ParallaxProjectionEngine.SNAP_END;
            case ParallaxProjectionEngine.ALIGNMENT_CENTER:
                return ParallaxProjectionEngine.SNAP_CENTER;
            default:
                return nativeSnap == ParallaxProjectionEngine.SNAP_ON_SCREEN
                        ? ParallaxProjectionEngine.SNAP_CENTER
                        : nativeSnap;
        }
    }

    private static long aligned(
            final long extent,
            final int viewport,
            final int alignment,
            final boolean useCustom,
            final ParallaxProjectionEngine.Plane customSource) {
        if (useCustom) {
            return -customSource.customAlignedStart(viewport, extent);
        }
        final long difference = extent - viewport;
        if (alignment == ParallaxProjectionEngine.SNAP_START) {
            return 0L;
        }
        if (alignment == ParallaxProjectionEngine.SNAP_END) {
            return difference;
        }
        return difference / 2L;
    }

    private boolean prepareMap(final Object foregroundToken, final Object backgroundToken) {
        final ParallaxProjectionEngine.SceneMapping mapping = mConfig.mSceneMapping;
        if (mapping == null) {
            if (mMapToken != null) {
                clearMap();
            }
            return mForeground.count() == mBackground.count();
        }
        final Object mapToken = mConfig.mSceneMapToken;
        final long foregroundGeneration = mForeground.generation();
        final long backgroundGeneration = mBackground.generation();
        if (mapToken == mMapToken
                && foregroundToken == mMappedForegroundToken
                && backgroundToken == mMappedBackgroundToken
                && foregroundGeneration == mForegroundGeneration
                && backgroundGeneration == mBackgroundGeneration
                && mTargets != null
                && mTargets.length == mForeground.count()) {
            return validateMapOrder();
        }
        final int[] targets;
        try {
            targets =
                    mapping.resolve(
                            mForeground, mBackground, foregroundGeneration, backgroundGeneration);
        } catch (final RuntimeException changed) {
            if (foregroundGeneration == mForeground.generation()
                    && backgroundGeneration == mBackground.generation()) {
                throw changed;
            }
            return false;
        }
        if (targets == null
                || foregroundGeneration != mForeground.generation()
                || backgroundGeneration != mBackground.generation()) {
            return false;
        }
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
        mMapToken = mapToken;
        mMapUsesKeys = mapping.usesKeys();
        mMappedForegroundToken = foregroundToken;
        mMappedBackgroundToken = backgroundToken;
        mForegroundGeneration = foregroundGeneration;
        mBackgroundGeneration = backgroundGeneration;
        mTargets = targets;
        mFirst = first;
        mLast = last;
        return validateMapOrder();
    }

    private boolean validateMapOrder() {
        if (!mIsolated && mOrderConflict >= 0) {
            throw conflict(mPreviousTargetScene, mOrderConflict);
        }
        return true;
    }

    private int first(final int cell) {
        return mMapToken == null ? cell : mFirst[cell];
    }

    private int last(final int cell) {
        return mMapToken == null ? cell : mLast[cell];
    }

    private int target(final int cell) {
        return mMapToken == null ? cell : mTargets[cell];
    }

    private long distance(
            final ParallaxProjectionEngine.Plane plane, final int first, final int last) {
        if (first == last) {
            return 0L;
        }
        return plane.distance(
                first, last, mConfig.mFallback == ParallaxProjectionEngine.FALLBACK_MEASURE);
    }

    private boolean chapter(final Chapter out, final int first, final long start, final int cycle) {
        return chapter(
                out,
                first,
                start,
                cycle,
                mConfig.mFallback == ParallaxProjectionEngine.FALLBACK_MEASURE);
    }

    private boolean chapter(
            final Chapter out,
            final int first,
            final long start,
            final int cycle,
            final boolean traverse) {
        final int last = last(first);
        final long dist = first == last ? 0L : mForeground.distance(first, last, traverse);
        if (dist == ParallaxProjectionEngine.UNKNOWN) return false;
        final long lastExtent = mForeground.extent(last);
        if (lastExtent < 0L) return false;
        out.mFirst = first;
        out.mLast = last;
        out.mCycle = cycle;
        out.mStart = start;
        out.mTarget = target(first);
        out.mExtent = dist + lastExtent;
        final int viewport = mForeground.viewport();
        out.mAligned =
                start
                        + aligned(
                                out.mExtent,
                                viewport,
                                mAlignment,
                                mUseCustomAlignment,
                                mForeground);
        final boolean pan =
                out.mExtent > viewport
                        && mConfig.mInterior == ParallaxProjectionEngine.INTERIOR_PAN;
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
        return mForegroundSubpixel > 0.0 ? source < 0L : source <= 0L;
    }

    private boolean isAtOrAfterOrigin(final long source) {
        return mForegroundSubpixel < 0.0 ? source > 0L : source >= 0L;
    }

    private void offer(final Chapter chapter, final long source, final Pose pose) {
        if (isAtOrBeforeOrigin(source)
                && (mLower.mPose == null
                        || source > mLower.mSource
                        || recoversMissing(mLower, source, chapter))) {
            mLower.set(chapter, source, pose);
        }
        if (isAtOrAfterOrigin(source)
                && (mUpper.mPose == null
                        || source < mUpper.mSource
                        || recoversMissing(mUpper, source, chapter))) {
            mUpper.set(chapter, source, pose);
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
        for (long visited = 0L; visited < count; ) {
            final boolean forward = step > 0;
            int member = forward ? previous.mLast + 1 : previous.mFirst - 1;
            int cycle = previous.mCycle;
            if (member == count || member < 0) {
                if (!mForeground.circular()) {
                    return true;
                }
                member = forward ? 0 : (int) count - 1;
                cycle += step;
            }
            final int first = first(member);
            if (forward) {
                final long start = previous.mStart + previous.mExtent + mForeground.spacing();
                if (!chapter(next, first, start, cycle)) {
                    return false;
                }
                validateAdjacent(previous, next);
            } else {
                if (!chapter(next, first, 0L, cycle)) {
                    return false;
                }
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
                            && (mForeground.spacing() < 0 || next.mExtent == 0L);
            if (bound.mPose != null && !coincidentMissing) {
                return true;
            }
            visited += (long) next.mLast - first + 1L;
            previous = next;
            next = previous == mNeighbor ? mNext : mNeighbor;
        }
        return true;
    }

    private void validateAdjacent(final Chapter left, final Chapter right) {
        if (left.mExit > right.mEntry) {
            throw conflict(left.mFirst, right.mFirst);
        }
        if (left.mCycle == right.mCycle
                && !mIsolated
                && left.mTarget >= 0
                && right.mTarget >= 0
                && left.mTarget > right.mTarget) {
            throw conflict(left.mFirst, right.mFirst);
        }
        if (left.mExit != right.mEntry || left.mTarget < 0 || right.mTarget < 0) {
            return;
        }
        if (mIsolated && left.mTarget != right.mTarget) {
            throw conflict(left.mFirst, right.mFirst);
        }
        final Pose leftPose = left.mEntry == left.mExit ? Pose.ALIGNED : Pose.EXIT;
        final Pose rightPose = right.mEntry == right.mExit ? Pose.ALIGNED : Pose.ENTRY;
        final long travel = targetTravel(left.mTarget, right.mTarget, right.mCycle != left.mCycle);
        final long leftOffset = offset(left.mTarget, leftPose);
        final long rightOffset = offset(right.mTarget, rightPose);
        if (travel != ParallaxProjectionEngine.UNKNOWN
                && leftOffset != ParallaxProjectionEngine.UNKNOWN
                && rightOffset != ParallaxProjectionEngine.UNKNOWN
                && leftOffset != travel + rightOffset) {
            throw conflict(left.mFirst, right.mFirst);
        }
    }

    private IllegalArgumentException conflict(final int first, final int last) {
        return new IllegalArgumentException(
                "Conflicting parallax landmarks for foreground scenes "
                        + keyLabel(first)
                        + " and "
                        + keyLabel(last));
    }

    private String keyLabel(final int cell) {
        return mMapToken != null && mMapUsesKeys
                ? Long.toString(mForeground.key(cell))
                : Integer.toString(cell);
    }

    private boolean offerEndpoints(final int cell, final long start, final int snap) {
        final int last = mForeground.count() - 1;
        final long prefix = distance(mForeground, 0, cell);
        final long suffix = distance(mForeground, cell, last);
        final long firstExtent = mForeground.extent(0);
        final long lastExtent = mForeground.extent(last);
        if (prefix == ParallaxProjectionEngine.UNKNOWN
                || suffix == ParallaxProjectionEngine.UNKNOWN
                || firstExtent < 0L
                || lastExtent < 0L) {
            return false;
        }
        final int viewport = mForeground.viewport();
        final boolean bound = mForeground.boundsToContent();
        final int nativeSnap = mForeground.boundAlignment(snap);
        final boolean fgHasCustom = mForeground.hasCustomAlignment();
        final long begin =
                start
                        - prefix
                        + (bound
                                ? 0L
                                : aligned(
                                        firstExtent,
                                        viewport,
                                        nativeSnap,
                                        fgHasCustom,
                                        mForeground));
        final long end =
                start
                        + suffix
                        + (bound
                                ? lastExtent - viewport
                                : aligned(
                                        lastExtent,
                                        viewport,
                                        nativeSnap,
                                        fgHasCustom,
                                        mForeground));
        if (begin >= end) {
            return true;
        }
        registerEndpoint(begin, target(0) < 0 ? -1 : 0, 0, Pose.CONTENT_START, true);
        registerEndpoint(
                end,
                target(last) < 0 ? -1 : mBackground.count() - 1,
                first(last),
                Pose.CONTENT_END,
                false);
        return true;
    }

    private void registerEndpoint(
            final long source,
            final int target,
            final int chapter,
            final Pose pose,
            final boolean first) {
        final Stop stop = first ? mLower : mUpper;
        if (target < 0 && stop.mPose != null && stop.mSource == source && stop.mTarget >= 0) {
            return;
        }
        final boolean outside = first ? isAtOrAfterOrigin(source) : isAtOrBeforeOrigin(source);
        if (outside) {
            mLower.set(source, target, chapter, 0, pose);
            mUpper.set(source, target, chapter, 0, pose);
            return;
        }
        final boolean closer = first ? stop.mSource <= source : stop.mSource >= source;
        if (stop.mPose == null || closer) {
            stop.set(source, target, chapter, 0, pose);
        }
    }

    private long offset(final int target, final Pose pose) {
        final long extent = mBackground.extent(target);
        if (extent < 0L) {
            return ParallaxProjectionEngine.UNKNOWN;
        }
        final long travel = extent - mBackground.viewport();
        if (pose == Pose.CONTENT_START) {
            return 0L;
        }
        if (pose == Pose.CONTENT_END) {
            return travel;
        }
        if (travel > 0L && !mReduced) {
            if (pose == Pose.ENTRY) {
                return 0L;
            }
            if (pose == Pose.EXIT) {
                return travel;
            }
        }
        return aligned(
                extent, mBackground.viewport(), mAlignment, mUseCustomAlignment, mForeground);
    }

    private void recordForegroundChapter(final int chapterFirst) {
        if (chapterFirst < 0) {
            mForegroundFirstCell = -1;
            mForegroundLastCell = -1;
            return;
        }
        mForegroundFirstCell = chapterFirst;
        if (mMapToken != null && mLast != null && chapterFirst < mLast.length) {
            mForegroundLastCell = mLast[chapterFirst];
        } else {
            mForegroundLastCell = chapterFirst;
        }
    }

    private boolean hold(final Stop stop) {
        if (stop.mTarget < 0) {
            return false;
        }
        final long offset = offset(stop.mTarget, stop.mPose);
        if (offset == ParallaxProjectionEngine.UNKNOWN) {
            return false;
        }
        mScene = stop.mTarget;
        recordForegroundChapter(stop.mChapter);
        mStart = -offset;
        mSubpixel = 0.0;
        return true;
    }

    private boolean place() {
        if (mLower.mPose == null) {
            return mUpper.mPose != null && hold(mUpper);
        }
        if (mUpper.mPose == null || mLower.mSource == mUpper.mSource) {
            return hold(mLower);
        }
        if (mLower.mTarget < 0 || mUpper.mTarget < 0) {
            return false;
        }
        final long span = mUpper.mSource - mLower.mSource;
        mBounder.computeFraction(mLower.mSource, span, mForegroundSubpixel);
        final double fraction = mBounder.mFractionHi;
        final double fractionLo = mBounder.mFractionLo;
        final boolean seam = mLower.mCycle != mUpper.mCycle;
        final boolean transition = seam || mLower.mChapter != mUpper.mChapter;
        if (transition && (mIsolated || (seam && !mWrap))) {
            final boolean holdAcrossSeam =
                    seam && mConfig.mSeam == ParallaxProjectionEngine.SEAM_HOLD;
            final boolean reachedHandoff =
                    fraction > mConfig.mHandoff
                            || (fraction == mConfig.mHandoff && fractionLo >= 0.0);
            final boolean later = !holdAcrossSeam && reachedHandoff;
            return hold(later ? mUpper : mLower);
        }
        return interpolate(fraction, seam);
    }

    private int adjacentCell(final boolean forward) {
        if (!mIsolated
                || mForegroundFirstCell < 0
                || mForeground.generation() != mForegroundGeneration
                || mBackground.generation() != mBackgroundGeneration) return -1;
        final int cell = forward ? mForegroundLastCell + 1 : mForegroundFirstCell - 1;
        final int count = mForeground.count();
        if (count == 0 || (mTargets != null && mTargets.length != count)) return -1;
        if (cell >= 0 && cell < count) return cell;
        if (!mForeground.circular()) return -1;
        return forward ? 0 : count - 1;
    }

    int handoffScene(final int direction) {
        final int cell = adjacentCell(direction > 0);
        final int scene = cell < 0 ? -1 : target(cell);
        return scene == mScene ? -1 : scene;
    }

    double handoffDistancePx(final int direction) {
        final boolean forward = direction > 0;
        final int cell = adjacentCell(forward);
        if (cell < 0 || target(cell) < 0 || target(cell) == mScene) return Double.POSITIVE_INFINITY;
        final boolean seam = forward ? cell == 0 : mForegroundFirstCell == 0;
        final Stop active =
                mLower.mPose != null && mLower.mChapter == mForegroundFirstCell ? mLower : mUpper;
        final Stop adjacent = forward ? mUpper : mLower;
        final long exit;
        final long entry;
        if (adjacent.mPose != null && adjacent.mChapter == first(cell)) {
            exit = mLower.mSource;
            entry = mUpper.mSource;
        } else {
            // A drag can cross the cut before leaving a pan. Only query the next
            // chapter on demand, never walk the intervening cells for speculation.
            if (!chapter(mNext, first(cell), 0L, 0, false)
                    || mForeground.generation() != mForegroundGeneration) {
                return Double.POSITIVE_INFINITY;
            }
            final int gap = mForeground.spacing();
            exit =
                    forward
                            ? active.mExit
                            : active.mChapterStart - gap - mNext.mExtent + mNext.mExit;
            entry = forward ? active.mChapterEnd + gap + mNext.mEntry : active.mEntry;
        }
        if (exit >= entry) return Double.POSITIVE_INFINITY;
        final double handoff =
                seam && mConfig.mSeam == ParallaxProjectionEngine.SEAM_HOLD
                        ? 1.0
                        : mConfig.mHandoff;
        final double offset = mBounder.handoffOffset(exit, entry, handoff, mForegroundSubpixel);
        return Math.max(0.0, forward ? offset : -offset);
    }

    private long targetTravel(final int from, final int to, final boolean seam) {
        if (!seam) {
            if (from > to) {
                return ParallaxProjectionEngine.UNKNOWN;
            }
            return distance(mBackground, from, to);
        }
        final int last = mBackground.count() - 1;
        final long tail = distance(mBackground, from, last);
        final long finalExtent = mBackground.extent(last);
        final long head = distance(mBackground, 0, to);
        if (tail == ParallaxProjectionEngine.UNKNOWN
                || head == ParallaxProjectionEngine.UNKNOWN
                || finalExtent < 0L) {
            return ParallaxProjectionEngine.UNKNOWN;
        }
        return tail + finalExtent + mBackground.spacing() + head;
    }

    private boolean interpolate(final double fraction, final boolean seam) {
        final long start = offset(mLower.mTarget, mLower.mPose);
        final long end = offset(mUpper.mTarget, mUpper.mPose);
        final long travel = targetTravel(mLower.mTarget, mUpper.mTarget, seam);
        if (start == ParallaxProjectionEngine.UNKNOWN
                || end == ParallaxProjectionEngine.UNKNOWN
                || travel == ParallaxProjectionEngine.UNKNOWN) {
            return false;
        }
        final long span = travel + end - start;
        if (span < 0L) {
            // A short edge scene can put both stops beyond the same finite bound.
            // The strip bounder supplies the inset when the whole strip fits.
            if (mLower.mPose == Pose.CONTENT_START) return hold(mLower);
            if (mUpper.mPose == Pose.CONTENT_END) return hold(mUpper);
            throw conflict(mLower.mChapter, mUpper.mChapter);
        }
        final boolean smooth = mConfig.mCurve == ParallaxProjectionEngine.CURVE_SMOOTHSTEP;
        final double t = smooth ? fraction * fraction * (3.0 - 2.0 * fraction) : fraction;
        final long progress;
        if (span == 0L) {
            mSubpixel = 0.0;
            progress = 0L;
        } else if (!smooth && mForegroundSubpixel == 0.0) {
            progress =
                    mBounder.linearProgress(-mLower.mSource, mUpper.mSource - mLower.mSource, span);
            mSubpixel = mBounder.mSubpixel;
        } else {
            progress =
                    mBounder.fractionalProgress(
                            mLower.mSource, mUpper.mSource, mForegroundSubpixel, smooth, span);
            mSubpixel = mBounder.mSubpixel;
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
}
