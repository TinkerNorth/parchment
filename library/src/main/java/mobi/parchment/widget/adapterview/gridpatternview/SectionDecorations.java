// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import java.util.Arrays;

/** Paints the visible section ranges from the last completed layout. */
final class SectionDecorations {
    private static final int INITIAL_CAPACITY = 4;
    private static final byte EDGE_LEFT = 1;
    private static final byte EDGE_TOP = 2;
    private static final byte EDGE_RIGHT = 4;
    private static final byte EDGE_BOTTOM = 8;
    private static final int EXPAND_NONE = 0;
    private static final int EXPAND_MIN = 1;
    private static final int EXPAND_MAX = 2;

    private final Rect mViewport = new Rect();
    private final RectF mPinRect = new RectF();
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
    private byte[] mClippedEdges;
    private int mCount;
    private Path mPinClip;
    private PatternChapterIndex.Pixels mPixels;
    private long mLeading, mCycle;
    private boolean mVertical, mReversed, mDrawing, mInterrupted;
    private boolean mRedrawNeeded;
    private int mExtent, mStart, mEnd;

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
        final int left = host.getPaddingLeft(), top = host.getPaddingTop();
        final int right = host.getWidth() - host.getPaddingRight(),
                bottom = host.getHeight() - host.getPaddingBottom();
        final int extent = vertical ? host.getHeight() : host.getWidth();
        final int physicalStart = vertical ? top : left;
        final int physicalEnd = vertical ? bottom : right;
        final int edge = reversed ? extent - physicalEnd : physicalStart;
        final int start = Math.max(firstDrawn, edge);
        final int end = Math.min(lastDrawn, reversed ? extent - physicalStart : physicalEnd);
        if (mPixels == pixels
                && mVertical == vertical
                && mReversed == reversed
                && mExtent == extent
                && mLeading == leading
                && mCycle == cycle
                && mStart == start
                && mEnd == end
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
        if (pixels != null && !mViewport.isEmpty() && start < end) {
            final long from = leading + start - edge, to = leading + end - edge;
            if (cycle <= 0) {
                collect(from, to, leading, edge);
            } else {
                // The native circular window holds at most one occurrence of each group. Its drawn
                // limits choose the correct occurrence even when a full cycle fits inside the host.
                long origin = from - Math.floorMod(from, cycle);
                while (origin < to) {
                    collect(
                            Math.max(0, from - origin),
                            Math.min(cycle, to - origin),
                            leading - origin,
                            edge);
                    origin += cycle;
                }
            }
        }
        if (hadVisible || mCount > 0) mRedrawNeeded = true;
    }

    private void collect(final long start, final long end, final long leading, final int edge) {
        final int first = mPixels.firstSectionIntersecting(start, end);
        if (first < 0) return;
        for (int i = first; i < mPixels.sectionCount(); i++) {
            final PatternChapterIndex.SectionRange section = mPixels.section(i);
            if (section.mStart >= end) break;
            if (section.mLayout == null || section.mLayout.mDecoration == null) continue;
            final int logicalStart = (int) (edge + (Math.max(start, section.mStart) - leading));
            final int logicalEnd = (int) (edge + (Math.min(end, section.mOccupiedEnd) - leading));
            final int a = mReversed ? mExtent - logicalEnd : logicalStart;
            final int b = mReversed ? mExtent - logicalStart : logicalEnd;
            final boolean continuesLeading = section.mStart < start;
            final boolean continuesTrailing = section.mOccupiedEnd > end;
            final boolean continuesMinPhysical = mReversed ? continuesTrailing : continuesLeading;
            final boolean continuesMaxPhysical = mReversed ? continuesLeading : continuesTrailing;
            byte clippedEdges = 0;
            if (continuesMinPhysical && a == (mVertical ? mViewport.top : mViewport.left)) {
                clippedEdges |= mVertical ? EDGE_TOP : EDGE_LEFT;
            }
            if (continuesMaxPhysical && b == (mVertical ? mViewport.bottom : mViewport.right)) {
                clippedEdges |= mVertical ? EDGE_BOTTOM : EDGE_RIGHT;
            }
            final int slot = mCount;
            ensureCapacity(slot + 1);
            mSections[slot] = section;
            mCallbacks[slot] = section.mLayout.mDecoration;
            mBounds[slot] = null;
            mMinExpandedBounds[slot] = null;
            mMaxExpandedBounds[slot] = null;
            mLeadings[slot] = leading;
            mLefts[slot] = mVertical ? mViewport.left : a;
            mTops[slot] = mVertical ? a : mViewport.top;
            mRights[slot] = mVertical ? mViewport.right : b;
            mBottoms[slot] = mVertical ? b : mViewport.bottom;
            mClippedEdges[slot] = clippedEdges;
            mCount = slot + 1;
        }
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
            mClippedEdges = new byte[capacity];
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
        mClippedEdges = Arrays.copyOf(mClippedEdges, capacity);
    }

    void draw(final Canvas canvas, final View pinned, final boolean overlay) {
        draw(canvas, pinned, overlay, 0f, 0f, false);
    }

    void draw(
            final Canvas canvas,
            final View pinned,
            final boolean overlay,
            final float subpixelDx,
            final float subpixelDy,
            final boolean stationaryPinnedHeading) {
        if (mCount == 0 || mDrawing) return;
        final float dx = isFinite(subpixelDx) ? subpixelDx : 0f;
        final float dy = isFinite(subpixelDy) ? subpixelDy : 0f;
        final boolean translated = dx != 0f || dy != 0f;
        mInterrupted = false;
        final int pass = canvas.save();
        mDrawing = true;
        try {
            final boolean hasHeading =
                    overlay && pinned != null && pinned.getVisibility() == View.VISIBLE;
            if (!translated) {
                if (hasHeading) excludeHeading(canvas, pinned, Build.VERSION.SDK_INT, false);
            } else {
                if (!canvas.clipRect(mViewport)) return;
                if (hasHeading && stationaryPinnedHeading) {
                    excludeHeading(canvas, pinned, Build.VERSION.SDK_INT, false);
                }
                canvas.translate(dx, dy);
                if (hasHeading && !stationaryPinnedHeading) {
                    excludeHeading(canvas, pinned, Build.VERSION.SDK_INT, true);
                }
            }
            for (int i = 0; i < mCount && !mInterrupted; i++) {
                final int save = canvas.save();
                try {
                    final int edges = translated ? mClippedEdges[i] : 0;
                    int left = mLefts[i];
                    int top = mTops[i];
                    int right = mRights[i];
                    int bottom = mBottoms[i];
                    int expandState = EXPAND_NONE;
                    if (dy > 0f && (edges & EDGE_TOP) != 0) {
                        top--;
                        expandState = EXPAND_MIN;
                    } else if (dy < 0f && (edges & EDGE_BOTTOM) != 0) {
                        bottom++;
                        expandState = EXPAND_MAX;
                    } else if (dx > 0f && (edges & EDGE_LEFT) != 0) {
                        left--;
                        expandState = EXPAND_MIN;
                    } else if (dx < 0f && (edges & EDGE_RIGHT) != 0) {
                        right++;
                        expandState = EXPAND_MAX;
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
        if (bounds == null) {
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
        excludeHeading(canvas, heading, sdkInt, false);
    }

    private void excludeHeading(
            final Canvas canvas,
            final View heading,
            final int sdkInt,
            final boolean translatedViewport) {
        final int width = heading.getWidth();
        final int height = heading.getHeight();
        if (width <= 0 || height <= 0) return;
        final Matrix matrix = heading.getMatrix();
        if (sdkInt >= Build.VERSION_CODES.O && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (matrix.isIdentity()) {
                canvas.clipOutRect(
                        heading.getLeft(),
                        heading.getTop(),
                        heading.getRight(),
                        heading.getBottom());
                return;
            }
            if (matrix.rectStaysRect()) {
                mPinRect.set(0f, 0f, width, height);
                matrix.mapRect(mPinRect);
                mPinRect.offset(heading.getLeft(), heading.getTop());
                canvas.clipOutRect(mPinRect);
                return;
            }
            canvas.clipOutPath(pinClipPath(heading, width, height, matrix, false, false));
            return;
        }
        canvas.clipPath(pinClipPath(heading, width, height, matrix, true, translatedViewport));
    }

    private Path pinClipPath(
            final View heading,
            final int width,
            final int height,
            final Matrix matrix,
            final boolean evenOddWithViewport,
            final boolean padViewport) {
        if (mPinClip == null) mPinClip = new Path();
        mPinClip.reset();
        mPinClip.addRect(0f, 0f, width, height, Path.Direction.CW);
        mPinClip.transform(matrix);
        mPinClip.offset(heading.getLeft(), heading.getTop());
        if (evenOddWithViewport) {
            final int pad = padViewport ? 1 : 0;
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
