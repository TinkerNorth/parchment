// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import java.util.List;
import mobi.parchment.widget.adapterview.LayoutManager;

/**
 * Owns sticky pinned-heading state, visual delta projection, z-ordering, and section decoration
 * rendering for {@link GridPatternLayoutManager}.
 */
final class PatternStickyHeadingController {
    private final GridPatternLayoutManager mLayout;
    private final ViewGroup mViewGroup;
    private final PinnedHeadingZ mHeadingZ = new PinnedHeadingZ();
    private SectionDecorations mDecorations;
    private View mStickyView;
    private int mStickyStart;
    private PatternChapterIndex.PinnedHeader mStickyHeader;
    private long mStickyLeading;

    PatternStickyHeadingController(
            final GridPatternLayoutManager layout, final ViewGroup viewGroup) {
        mLayout = layout;
        mViewGroup = viewGroup;
    }

    View stickyView() {
        return mStickyView;
    }

    int stickyStart() {
        return mStickyStart;
    }

    void clearDecorations() {
        if (mDecorations != null) mDecorations.clear();
    }

    void clearHeadingZ() {
        mHeadingZ.clear();
    }

    void resetAll() {
        clearDecorations();
        mHeadingZ.clear();
        mStickyView = null;
        mStickyHeader = null;
        mStickyLeading = 0L;
    }

    void clearHeadingZIfStickyChanged(final int stickyPosition) {
        if (mStickyView != null && mLayout.getPosition(mStickyView) != stickyPosition) {
            mHeadingZ.clear();
        }
    }

    void updateStickyView(final View stickyView) {
        mStickyView = stickyView;
        if (mStickyView == null) {
            mStickyHeader = null;
        } else {
            final int delta = mStickyStart - mLayout.patternViewStart(mStickyView);
            if (delta != 0) mLayout.patternDirection().offsetView(mStickyView, delta);
        }
    }

    void placeHeadingZ() {
        mHeadingZ.place(mViewGroup, mStickyView);
    }

    int resolvePinnedHeader(
            final List<GridPatternGroup> cells,
            final boolean hasSectionLookup,
            final boolean circular) {
        mStickyHeader = null;
        if (!hasSectionLookup
                || cells.isEmpty()
                || mLayout.getCellSpacing() < 0
                || !mLayout.chapters().hasPinnedHeaders()) {
            return LayoutManager.INVALID_POSITION;
        }
        final GridPatternGroup first = cells.get(0);
        long leading = mLayout.contentLeading(first);
        if (circular) {
            final long cycle = mLayout.patternIndexedCellStart(mLayout.patternCellCount());
            if (cycle <= 0) return LayoutManager.INVALID_POSITION;
            leading %= cycle;
            if (leading < 0) leading += cycle;
        }
        final PatternChapterIndex.Pixels pixels = mLayout.chapterPixels();
        final PatternChapterIndex.PinnedHeader header = pixels.pinnedHeaderAt(leading);
        if (header == null) return LayoutManager.INVALID_POSITION;
        mStickyHeader = header;
        mStickyLeading = leading;
        mStickyStart =
                (int) (mLayout.patternStartSizePadding() + (header.placedStart(leading) - leading));
        return header.mPosition;
    }

    void commitSectionDecorations(
            final List<GridPatternGroup> cells,
            final boolean hasSectionLookup,
            final PatternChapterIndex chapters,
            final boolean circular) {
        if (!hasSectionLookup
                || chapters == null
                || !chapters.hasDecorations()
                || cells.isEmpty()
                || mLayout.getCellSpacing() < 0) {
            clearDecorations();
            return;
        }
        final GridPatternGroup first = cells.get(0);
        final long leading = mLayout.contentLeading(first);
        final long cycle =
                circular ? mLayout.patternIndexedCellStart(mLayout.patternCellCount()) : 0;
        if (mDecorations == null) mDecorations = new SectionDecorations();
        mDecorations.commit(
                mViewGroup,
                mLayout.chapterPixels(),
                mLayout.isVerticalScroll(),
                leading,
                cycle,
                mLayout.getCellStart(first),
                mLayout.getCellEnd(cells.get(cells.size() - 1)),
                mLayout.patternDirection().reversed(),
                mLayout.patternLeadingAdmissionMargin(),
                mLayout.patternTrailingAdmissionMargin());
    }

    void drawSectionDecorations(
            final Canvas canvas,
            final boolean overlay,
            final float subpixelDx,
            final float subpixelDy,
            final boolean stationaryPinnedHeading,
            final boolean hasCells) {
        if (mDecorations != null && hasCells) {
            mDecorations.draw(
                    canvas, mStickyView, overlay, subpixelDx, subpixelDy, stationaryPinnedHeading);
        }
    }

    void drawSectionDecorations(
            final Canvas canvas,
            final boolean overlay,
            final float subpixelDx,
            final float subpixelDy,
            final float pinnedHeadingDelta,
            final boolean hasCells) {
        if (mDecorations != null && hasCells) {
            mDecorations.draw(
                    canvas, mStickyView, overlay, subpixelDx, subpixelDy, pinnedHeadingDelta);
        }
    }

    boolean isPinnedHeadingStationary() {
        return mStickyView != null && mStickyStart == mLayout.patternStartSizePadding();
    }

    float getPinnedHeadingVisualDelta(final float renderOffset) {
        if (mStickyView == null || renderOffset == 0f || !Float.isFinite(renderOffset)) return 0f;
        final PatternChapterIndex.PinnedHeader header = mStickyHeader;
        if (header == null) return isPinnedHeadingStationary() ? 0f : renderOffset;
        final int axisSign = mLayout.patternDirection().reversed() ? -1 : 1;
        final double logicalRenderOffset = (double) axisSign * (double) renderOffset;
        final double predictedLeading = (double) mStickyLeading - logicalRenderOffset;
        final double minStart = (double) header.mNaturalStart;
        final double maxStart = (double) (header.mOccupiedEnd - header.mExtent);
        final double clamped = Math.max(minStart, Math.min(predictedLeading, maxStart));
        final double predictedLogicalStickyStart =
                (double) mLayout.patternStartSizePadding() + (clamped - predictedLeading);
        final double logicalDelta = predictedLogicalStickyStart - (double) mStickyStart;
        final float physicalDelta = (float) ((double) axisSign * logicalDelta);
        return (Float.isFinite(physicalDelta) && physicalDelta != 0f) ? physicalDelta : 0f;
    }

    boolean consumeSectionDecorationRedraw() {
        return mDecorations != null && mDecorations.consumeRedrawNeeded();
    }

    boolean hasVisibleSectionDecorations() {
        return mDecorations != null && mDecorations.hasVisibleDecorations();
    }
}
