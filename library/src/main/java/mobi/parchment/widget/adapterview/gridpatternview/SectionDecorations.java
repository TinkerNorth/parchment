// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Region;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import java.lang.reflect.Method;
import java.util.Arrays;

/** Paints the visible section ranges from the last completed layout. */
final class SectionDecorations {
    private static final int INITIAL_CAPACITY = 4;
    private static final int EXPAND_NONE = 0;
    private static final int EXPAND_MIN = 1;
    private static final int EXPAND_MAX = 2;

    private final Rect mViewport = new Rect();
    private final RectF mPinRect = new RectF();
    private Object[] mApi21ClipArgs;
    private PatternChapterIndex.SectionRange[] mSections;
    private SectionDecoration[] mCallbacks;
    private SectionDrawBounds[] mBounds;
    private SectionDrawBounds[] mMinExpandedBounds;
    private SectionDrawBounds[] mMaxExpandedBounds;
    private long[] mLeadings;
    private int[] mLefts;
    private int[] mTops;
    private int[] mRights;
    private int[] mBottoms;
    private int[] mMinOverflow;
    private int[] mMaxOverflow;
    private int mCount;
    private Path mPinClip;
    private PatternChapterIndex.Pixels mPixels;
    private long mLeading, mCycle;
    private boolean mVertical, mReversed, mDrawing, mInterrupted;
    private boolean mRedrawNeeded;
    private int mExtent, mStart, mEnd, mFirstDrawn, mLastDrawn;

    void clear() {
        if (mCount > 0) {
            mRedrawNeeded = true;
            Arrays.fill(mSections, 0, mCount, null);
            Arrays.fill(mCallbacks, 0, mCount, null);
            Arrays.fill(mBounds, 0, mCount, null);
            Arrays.fill(mMinExpandedBounds, 0, mCount, null);
            Arrays.fill(mMaxExpandedBounds, 0, mCount, null);
            mCount = 0;
        }
        mInterrupted = true;
        mPixels = null;
    }

    boolean consumeRedrawNeeded() {
        final boolean needed = mRedrawNeeded;
        mRedrawNeeded = false;
        return needed;
    }

    boolean hasVisibleDecorations() {
        return mCount > 0;
    }

    void commit(
            final ViewGroup host,
            final PatternChapterIndex.Pixels pixels,
            final boolean vertical,
            final long leading,
            final long cycle,
            final int firstDrawn,
            final int lastDrawn,
            final boolean reversed) {
        commit(host, pixels, vertical, leading, cycle, firstDrawn, lastDrawn, reversed, 0, 0);
    }

    void commit(
            final ViewGroup host,
            final PatternChapterIndex.Pixels pixels,
            final boolean vertical,
            final long leading,
            final long cycle,
            final int firstDrawn,
            final int lastDrawn,
            final boolean reversed,
            final int leadingAdmissionMargin,
            final int trailingAdmissionMargin) {
        final int left = host.getPaddingLeft(), top = host.getPaddingTop();
        final int right = host.getWidth() - host.getPaddingRight(),
                bottom = host.getHeight() - host.getPaddingBottom();
        final int extent = vertical ? host.getHeight() : host.getWidth();
        final int physicalStart = vertical ? top : left;
        final int physicalEnd = vertical ? bottom : right;
        final int edge = reversed ? extent - physicalEnd : physicalStart;
        final int viewportLogicalEnd = reversed ? extent - physicalStart : physicalEnd;
        final int safeLeading = Math.max(0, leadingAdmissionMargin);
        final int safeTrailing = Math.max(0, trailingAdmissionMargin);
        final int start = Math.max(firstDrawn, edge - safeLeading);
        final int end = Math.min(lastDrawn, viewportLogicalEnd + safeTrailing);
        if (mPixels == pixels
                && mVertical == vertical
                && mReversed == reversed
                && mExtent == extent
                && mLeading == leading
                && mCycle == cycle
                && mStart == start
                && mEnd == end
                && mFirstDrawn == firstDrawn
                && mLastDrawn == lastDrawn
                && mViewport.left == left
                && mViewport.top == top
                && mViewport.right == right
                && mViewport.bottom == bottom) return;
        final boolean hadVisible = mCount > 0;
        clear();
        mViewport.set(left, top, right, bottom);
        mPixels = pixels;
        mLeading = leading;
        mCycle = cycle;
        mVertical = vertical;
        mReversed = reversed;
        mExtent = extent;
        mStart = start;
        mEnd = end;
        mFirstDrawn = firstDrawn;
        mLastDrawn = lastDrawn;
        if (pixels != null && !mViewport.isEmpty() && start < end) {
            final long from = leading + (long) start - edge;
            final long to = leading + (long) end - edge;
            if (cycle <= 0) {
                final long limitStart =
                        firstDrawn == Integer.MIN_VALUE
                                ? Long.MIN_VALUE
                                : leading + (long) firstDrawn - edge;
                final long limitEnd =
                        lastDrawn == Integer.MAX_VALUE
                                ? Long.MAX_VALUE
                                : leading + (long) lastDrawn - edge;
                collect(from, to, leading, edge, limitStart, limitEnd);
            } else {
                // The native circular window holds at most one occurrence of each group. Its drawn
                // limits choose the correct occurrence even when a full cycle fits inside the host.
                long origin = from - Math.floorMod(from, cycle);
                while (origin < to) {
                    final long limitStart =
                            firstDrawn == Integer.MIN_VALUE
                                    ? 0L
                                    : Math.max(0L, leading + (long) firstDrawn - edge - origin);
                    final long limitEnd =
                            lastDrawn == Integer.MAX_VALUE
                                    ? cycle
                                    : Math.min(cycle, leading + (long) lastDrawn - edge - origin);
                    collect(
                            Math.max(0, from - origin),
                            Math.min(cycle, to - origin),
                            leading - origin,
                            edge,
                            limitStart,
                            limitEnd);
                    origin += cycle;
                }
            }
        }
        if (hadVisible || mCount > 0) mRedrawNeeded = true;
    }

    private void collect(
            final long start,
            final long end,
            final long leading,
            final int edge,
            final long limitStart,
            final long limitEnd) {
        final int first = mPixels.firstSectionIntersecting(start, end);
        if (first < 0) return;
        final int vpMin = mVertical ? mViewport.top : mViewport.left;
        final int vpMax = mVertical ? mViewport.bottom : mViewport.right;
        for (int i = first; i < mPixels.sectionCount(); i++) {
            final PatternChapterIndex.SectionRange section = mPixels.section(i);
            if (section.mStart >= end) break;
            if (section.mLayout == null || section.mLayout.mDecoration == null) continue;
            final long sectionLo = Math.max(section.mStart, limitStart);
            final long sectionHi = Math.min(section.mOccupiedEnd, limitEnd);
            if (sectionLo >= sectionHi) continue;
            final long rawLogStart = (long) edge + (sectionLo - leading);
            final long rawLogEnd = (long) edge + (sectionHi - leading);
            final long rawPhysA = mReversed ? (long) mExtent - rawLogEnd : rawLogStart;
            final long rawPhysB = mReversed ? (long) mExtent - rawLogStart : rawLogEnd;
            final int baseA;
            final int baseB;
            final int minOverflow;
            final int maxOverflow;
            if (rawPhysA < (long) vpMax && rawPhysB > (long) vpMin) {
                baseA = (int) Math.max((long) vpMin, rawPhysA);
                baseB = (int) Math.min((long) vpMax, rawPhysB);
                minOverflow =
                        baseA == vpMin && rawPhysA < (long) vpMin
                                ? clampPositiveInt((long) vpMin - rawPhysA)
                                : 0;
                maxOverflow =
                        baseB == vpMax && rawPhysB > (long) vpMax
                                ? clampPositiveInt(rawPhysB - (long) vpMax)
                                : 0;
            } else {
                final int logicalStart = (int) (edge + (Math.max(start, sectionLo) - leading));
                final int logicalEnd = (int) (edge + (Math.min(end, sectionHi) - leading));
                baseA = mReversed ? mExtent - logicalEnd : logicalStart;
                baseB = mReversed ? mExtent - logicalStart : logicalEnd;
                minOverflow =
                        rawPhysA < (long) baseA ? clampPositiveInt((long) baseA - rawPhysA) : 0;
                maxOverflow =
                        rawPhysB > (long) baseB ? clampPositiveInt(rawPhysB - (long) baseB) : 0;
            }
            if (baseA >= baseB) continue;
            final int slot = mCount;
            ensureCapacity(slot + 1);
            mSections[slot] = section;
            mCallbacks[slot] = section.mLayout.mDecoration;
            mBounds[slot] = null;
            mMinExpandedBounds[slot] = null;
            mMaxExpandedBounds[slot] = null;
            mLeadings[slot] = leading;
            mLefts[slot] = mVertical ? mViewport.left : baseA;
            mTops[slot] = mVertical ? baseA : mViewport.top;
            mRights[slot] = mVertical ? mViewport.right : baseB;
            mBottoms[slot] = mVertical ? baseB : mViewport.bottom;
            mMinOverflow[slot] = minOverflow;
            mMaxOverflow[slot] = maxOverflow;
            mCount = slot + 1;
        }
    }

    private static int clampPositiveInt(final long value) {
        if (value <= 0L) return 0;
        return value > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) value;
    }

    private void ensureCapacity(final int needed) {
        if (mSections != null && needed <= mSections.length) return;
        if (mSections == null) {
            final int capacity = Math.max(INITIAL_CAPACITY, needed);
            mSections = new PatternChapterIndex.SectionRange[capacity];
            mCallbacks = new SectionDecoration[capacity];
            mBounds = new SectionDrawBounds[capacity];
            mMinExpandedBounds = new SectionDrawBounds[capacity];
            mMaxExpandedBounds = new SectionDrawBounds[capacity];
            mLeadings = new long[capacity];
            mLefts = new int[capacity];
            mTops = new int[capacity];
            mRights = new int[capacity];
            mBottoms = new int[capacity];
            mMinOverflow = new int[capacity];
            mMaxOverflow = new int[capacity];
            return;
        }
        final int grown =
                mSections.length > (Integer.MAX_VALUE >> 1)
                        ? Integer.MAX_VALUE
                        : mSections.length << 1;
        final int capacity = Math.max(needed, grown);
        mSections = Arrays.copyOf(mSections, capacity);
        mCallbacks = Arrays.copyOf(mCallbacks, capacity);
        mBounds = Arrays.copyOf(mBounds, capacity);
        mMinExpandedBounds = Arrays.copyOf(mMinExpandedBounds, capacity);
        mMaxExpandedBounds = Arrays.copyOf(mMaxExpandedBounds, capacity);
        mLeadings = Arrays.copyOf(mLeadings, capacity);
        mLefts = Arrays.copyOf(mLefts, capacity);
        mTops = Arrays.copyOf(mTops, capacity);
        mRights = Arrays.copyOf(mRights, capacity);
        mBottoms = Arrays.copyOf(mBottoms, capacity);
        mMinOverflow = Arrays.copyOf(mMinOverflow, capacity);
        mMaxOverflow = Arrays.copyOf(mMaxOverflow, capacity);
    }

    void draw(final Canvas canvas, final View pinned, final boolean overlay) {
        draw(canvas, pinned, overlay, 0f, 0f, 0f);
    }

    void draw(
            final Canvas canvas,
            final View pinned,
            final boolean overlay,
            final float subpixelDx,
            final float subpixelDy,
            final boolean stationaryPinnedHeading) {
        final float axisOffset = mVertical ? subpixelDy : subpixelDx;
        draw(
                canvas,
                pinned,
                overlay,
                subpixelDx,
                subpixelDy,
                stationaryPinnedHeading ? 0f : axisOffset);
    }

    void draw(
            final Canvas canvas,
            final View pinned,
            final boolean overlay,
            final float subpixelDx,
            final float subpixelDy,
            final float pinnedHeadingDelta) {
        if (mCount == 0 || mDrawing) return;
        final float dx = isFinite(subpixelDx) ? subpixelDx : 0f;
        final float dy = isFinite(subpixelDy) ? subpixelDy : 0f;
        final float headingDelta = isFinite(pinnedHeadingDelta) ? pinnedHeadingDelta : 0f;
        final float headingDx = mVertical ? 0f : headingDelta;
        final float headingDy = mVertical ? headingDelta : 0f;
        final boolean translated = dx != 0f || dy != 0f;
        final int pad = translated ? (int) Math.ceil(Math.abs(dx != 0f ? dx : dy)) : 0;
        mInterrupted = false;
        final int pass = canvas.save();
        mDrawing = true;
        try {
            final boolean hasHeading =
                    overlay && pinned != null && pinned.getVisibility() == View.VISIBLE;
            if (!translated) {
                if (hasHeading) {
                    excludeHeading(canvas, pinned, Build.VERSION.SDK_INT, 0f, 0f, 0);
                }
            } else {
                if (!canvas.clipRect(mViewport)) return;
                if (hasHeading) {
                    excludeHeading(
                            canvas, pinned, Build.VERSION.SDK_INT, headingDx, headingDy, pad);
                }
                canvas.translate(dx, dy);
            }
            for (int i = 0; i < mCount && !mInterrupted; i++) {
                int left = mLefts[i];
                int top = mTops[i];
                int right = mRights[i];
                int bottom = mBottoms[i];
                if (!translated
                        && (right <= mViewport.left
                                || left >= mViewport.right
                                || bottom <= mViewport.top
                                || top >= mViewport.bottom)) {
                    continue;
                }
                final int save = canvas.save();
                try {
                    int expandState = EXPAND_NONE;
                    if (translated) {
                        final int minOver = mMinOverflow[i];
                        final int maxOver = mMaxOverflow[i];
                        if (dy > 0f && minOver > 0) {
                            final int neededMin = mViewport.top - (int) Math.ceil(Math.abs(dy));
                            if (top > neededMin) {
                                top -= Math.min(top - neededMin, minOver);
                                expandState = EXPAND_MIN;
                            }
                        } else if (dy < 0f && maxOver > 0) {
                            final int neededMax = mViewport.bottom + (int) Math.ceil(Math.abs(dy));
                            if (bottom < neededMax) {
                                bottom += Math.min(neededMax - bottom, maxOver);
                                expandState = EXPAND_MAX;
                            }
                        } else if (dx > 0f && minOver > 0) {
                            final int neededMin = mViewport.left - (int) Math.ceil(Math.abs(dx));
                            if (left > neededMin) {
                                left -= Math.min(left - neededMin, minOver);
                                expandState = EXPAND_MIN;
                            }
                        } else if (dx < 0f && maxOver > 0) {
                            final int neededMax = mViewport.right + (int) Math.ceil(Math.abs(dx));
                            if (right < neededMax) {
                                right += Math.min(neededMax - right, maxOver);
                                expandState = EXPAND_MAX;
                            }
                        }
                    }
                    if (!canvas.clipRect(left, top, right, bottom)) continue;
                    final SectionDecoration decoration = mCallbacks[i];
                    final SectionDrawBounds bounds =
                            boundsAt(i, expandState, left, top, right, bottom);
                    if (overlay) decoration.drawOverlay(canvas, bounds);
                    else decoration.drawBackground(canvas, bounds);
                } finally {
                    canvas.restoreToCount(save);
                }
            }
        } finally {
            mDrawing = false;
            canvas.restoreToCount(pass);
        }
    }

    private SectionDrawBounds boundsAt(
            final int index,
            final int expandState,
            final int left,
            final int top,
            final int right,
            final int bottom) {
        final SectionDrawBounds[] cache;
        if (expandState == EXPAND_MIN) {
            cache = mMinExpandedBounds;
        } else if (expandState == EXPAND_MAX) {
            cache = mMaxExpandedBounds;
        } else {
            cache = mBounds;
        }
        SectionDrawBounds bounds = cache[index];
        if (bounds == null
                || bounds.getLeft() != left
                || bounds.getTop() != top
                || bounds.getRight() != right
                || bounds.getBottom() != bottom) {
            bounds =
                    new SectionDrawBounds(
                            mSections[index],
                            mVertical,
                            mLeadings[index],
                            left,
                            top,
                            right,
                            bottom);
            cache[index] = bounds;
        }
        return bounds;
    }

    void excludeHeading(final Canvas canvas, final View heading, final int sdkInt) {
        excludeHeading(canvas, heading, sdkInt, 0f, 0f, 0);
    }

    void excludeHeading(
            final Canvas canvas,
            final View heading,
            final int sdkInt,
            final float headingDx,
            final float headingDy,
            final int padViewport) {
        final int width = heading.getWidth();
        final int height = heading.getHeight();
        if (width <= 0 || height <= 0) return;
        final Matrix matrix = heading.getMatrix();
        if (sdkInt >= Build.VERSION_CODES.O && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (matrix.isIdentity()) {
                if (headingDx == 0f && headingDy == 0f) {
                    canvas.clipOutRect(
                            heading.getLeft(),
                            heading.getTop(),
                            heading.getRight(),
                            heading.getBottom());
                } else {
                    canvas.clipOutRect(
                            heading.getLeft() + headingDx,
                            heading.getTop() + headingDy,
                            heading.getRight() + headingDx,
                            heading.getBottom() + headingDy);
                }
                return;
            }
            if (matrix.rectStaysRect()) {
                mPinRect.set(0f, 0f, width, height);
                matrix.mapRect(mPinRect);
                mPinRect.offset(heading.getLeft() + headingDx, heading.getTop() + headingDy);
                canvas.clipOutRect(mPinRect);
                return;
            }
            canvas.clipOutPath(
                    pinClipPath(heading, width, height, matrix, headingDx, headingDy, false, 0));
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P
                && (matrix.isIdentity() || matrix.rectStaysRect())) {
            computePinRect(heading, width, height, matrix, headingDx, headingDy);
            if (clipOutRectApi21(canvas, mPinRect)) {
                return;
            }
        }
        canvas.clipPath(
                pinClipPath(
                        heading, width, height, matrix, headingDx, headingDy, true, padViewport));
    }

    private void computePinRect(
            final View heading,
            final int width,
            final int height,
            final Matrix matrix,
            final float headingDx,
            final float headingDy) {
        if (matrix.isIdentity()) {
            mPinRect.set(
                    heading.getLeft() + headingDx,
                    heading.getTop() + headingDy,
                    heading.getRight() + headingDx,
                    heading.getBottom() + headingDy);
            return;
        }
        mPinRect.set(0f, 0f, width, height);
        matrix.mapRect(mPinRect);
        mPinRect.offset(heading.getLeft() + headingDx, heading.getTop() + headingDy);
    }

    private boolean clipOutRectApi21(final Canvas canvas, final RectF rect) {
        final Method clipRectDiff = Api21RectClipOut.CLIP_RECT_METHOD;
        final Region.Op difference = Api21RectClipOut.DIFFERENCE_OP;
        if (clipRectDiff == null || difference == null) {
            return false;
        }
        if (mApi21ClipArgs == null) {
            mApi21ClipArgs = new Object[] {rect, difference};
        } else {
            mApi21ClipArgs[0] = rect;
            mApi21ClipArgs[1] = difference;
        }
        try {
            clipRectDiff.invoke(canvas, mApi21ClipArgs);
            return true;
        } catch (final ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    private static final class Api21RectClipOut {
        static final Method CLIP_RECT_METHOD = resolveClipRectMethod();
        static final Region.Op DIFFERENCE_OP = resolveDifferenceOp();

        private Api21RectClipOut() {}

        private static Method resolveClipRectMethod() {
            try {
                return Canvas.class.getMethod("clipRect", RectF.class, Region.Op.class);
            } catch (final NoSuchMethodException ignored) {
                return null;
            }
        }

        private static Region.Op resolveDifferenceOp() {
            try {
                return Region.Op.valueOf("DIFFERENCE");
            } catch (final IllegalArgumentException ignored) {
                return null;
            }
        }
    }

    private Path pinClipPath(
            final View heading,
            final int width,
            final int height,
            final Matrix matrix,
            final float headingDx,
            final float headingDy,
            final boolean evenOddWithViewport,
            final int padViewport) {
        if (mPinClip == null) mPinClip = new Path();
        mPinClip.reset();
        mPinClip.addRect(0f, 0f, width, height, Path.Direction.CW);
        mPinClip.transform(matrix);
        mPinClip.offset(heading.getLeft() + headingDx, heading.getTop() + headingDy);
        if (evenOddWithViewport) {
            final int pad = Math.max(0, padViewport);
            mPinClip.addRect(
                    mViewport.left - pad,
                    mViewport.top - pad,
                    mViewport.right + pad,
                    mViewport.bottom + pad,
                    Path.Direction.CW);
            mPinClip.setFillType(Path.FillType.EVEN_ODD);
        } else {
            mPinClip.setFillType(Path.FillType.WINDING);
        }
        return mPinClip;
    }

    private static boolean isFinite(final float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value);
    }

    Path pinClip() {
        return mPinClip;
    }

    int visibleCount() {
        return mCount;
    }

    SectionDrawBounds cachedBounds(final int index) {
        return mBounds != null && index >= 0 && index < mBounds.length ? mBounds[index] : null;
    }

    int retainedReferenceCount() {
        if (mSections == null) return 0;
        int retained = 0;
        for (int i = 0; i < mSections.length; i++) {
            if (mSections[i] != null) retained++;
            if (mCallbacks[i] != null) retained++;
            if (mBounds[i] != null) retained++;
            if (mMinExpandedBounds[i] != null) retained++;
            if (mMaxExpandedBounds[i] != null) retained++;
        }
        return retained;
    }
}
