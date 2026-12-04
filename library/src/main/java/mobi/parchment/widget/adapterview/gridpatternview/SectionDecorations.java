// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Region;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;

/** Paints the visible section ranges from the last completed layout. */
final class SectionDecorations {
    private final ArrayList<SectionDrawBounds> mVisible = new ArrayList<>();
    private final ArrayList<SectionDecoration> mCallbacks = new ArrayList<>();
    private final Rect mNextViewport = new Rect();
    private final Rect mViewport = new Rect();
    private final Path mPinClip = new Path();
    private PatternChapterIndex.Pixels mPixels;
    private long mLeading, mCycle;
    private boolean mVertical, mDrawing;
    private int mStart, mEnd, mGeneration;

    void clear() {
        mGeneration++;
        mPixels = null;
        mVisible.clear();
        mCallbacks.clear();
    }

    void commit(
            final ViewGroup host,
            final PatternChapterIndex.Pixels pixels,
            final boolean vertical,
            final long leading,
            final long cycle) {
        commit(host, pixels, vertical, leading, cycle, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    void commit(
            final ViewGroup host,
            final PatternChapterIndex.Pixels pixels,
            final boolean vertical,
            final long leading,
            final long cycle,
            final int firstDrawn,
            final int lastDrawn) {
        final int left = host.getPaddingLeft(), top = host.getPaddingTop();
        final int right = host.getWidth() - host.getPaddingRight(),
                bottom = host.getHeight() - host.getPaddingBottom();
        final int start = Math.max(firstDrawn, vertical ? top : left);
        final int end = Math.min(lastDrawn, vertical ? bottom : right);
        mNextViewport.set(left, top, right, bottom);
        if (mPixels == pixels
                && mVertical == vertical
                && mLeading == leading
                && mCycle == cycle
                && mStart == start
                && mEnd == end
                && mViewport.equals(mNextViewport)) return;
        clear();
        mViewport.set(left, top, right, bottom);
        mPixels = pixels;
        mLeading = leading;
        mCycle = cycle;
        mVertical = vertical;
        mStart = start;
        mEnd = end;
        if (pixels == null || mViewport.isEmpty() || start >= end) return;
        final int edge = vertical ? top : left;
        final long from = leading + start - edge, to = leading + end - edge;
        if (cycle <= 0) {
            collect(from, to, leading, edge);
            return;
        }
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

    private void collect(final long start, final long end, final long leading, final int edge) {
        final int first = mPixels.firstSectionIntersecting(start, end);
        if (first < 0) return;
        for (int i = first; i < mPixels.sectionCount(); i++) {
            final PatternChapterIndex.SectionRange section = mPixels.section(i);
            if (section.mStart >= end) break;
            if (section.mLayout == null || section.mLayout.mDecoration == null) continue;
            final int a = (int) (edge + (Math.max(start, section.mStart) - leading));
            final int b = (int) (edge + (Math.min(end, section.mOccupiedEnd) - leading));
            mCallbacks.add(section.mLayout.mDecoration);
            mVisible.add(
                    new SectionDrawBounds(
                            section,
                            mVertical,
                            leading,
                            mVertical ? mViewport.left : a,
                            mVertical ? a : mViewport.top,
                            mVertical ? mViewport.right : b,
                            mVertical ? b : mViewport.bottom));
        }
    }

    void draw(final Canvas canvas, final View pinned, final boolean overlay) {
        if (mVisible.isEmpty() || mDrawing) return;
        final int generation = mGeneration;
        final int pass = canvas.save();
        mDrawing = true;
        try {
            if (overlay && pinned != null && pinned.getVisibility() == View.VISIBLE)
                excludeHeading(canvas, pinned);
            for (int i = 0; i < mVisible.size() && generation == mGeneration; i++) {
                final SectionDrawBounds bounds = mVisible.get(i);
                final int save = canvas.save();
                try {
                    if (!canvas.clipRect(
                            bounds.getLeft(),
                            bounds.getTop(),
                            bounds.getRight(),
                            bounds.getBottom())) continue;
                    final SectionDecoration decoration = mCallbacks.get(i);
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

    @SuppressWarnings("deprecation") // clipOutPath requires API 26.
    private void excludeHeading(final Canvas canvas, final View heading) {
        mPinClip.reset();
        mPinClip.addRect(0, 0, heading.getWidth(), heading.getHeight(), Path.Direction.CW);
        mPinClip.transform(heading.getMatrix());
        mPinClip.offset(heading.getLeft(), heading.getTop());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) canvas.clipOutPath(mPinClip);
        else canvas.clipPath(mPinClip, Region.Op.DIFFERENCE);
    }
}
