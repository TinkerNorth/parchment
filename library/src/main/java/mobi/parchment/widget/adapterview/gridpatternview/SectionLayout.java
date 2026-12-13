// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import java.util.Arrays;
import java.util.Collections;

/**
 * Immutable layout rules for one adapter section. A header reserves its first real item and a
 * footer reserves its last. Empty sections occupy no space. In a one-item section with both roles,
 * the item is the header. Each section starts its body at the first group of its pattern.
 */
public final class SectionLayout {
    private static final SectionLayout ROWS = new SectionLayout(1, null, 0, false, 0, null);
    final SectionDecoration mDecoration;
    private final int mLanes;
    final int mHeaderExtent;
    final boolean mPinnedHeader;
    final int mFooterExtent;
    private final GridPatternGroupDefinition[] mGroups;
    private volatile PatternChapterIndex.Template mVertical;
    private volatile PatternChapterIndex.Template mHorizontal;

    private SectionLayout(
            final int lanes,
            final GridPatternGroupDefinition[] groups,
            final int headerExtent,
            final boolean pinnedHeader,
            final int footerExtent,
            final SectionDecoration decoration) {
        mDecoration = decoration;
        mLanes = lanes;
        mGroups = groups;
        mHeaderExtent = headerExtent;
        mPinnedHeader = pinnedHeader;
        mFooterExtent = footerExtent;
    }

    /**
     * Places one geometric tile across the collection in each row or column.
     *
     * @return single-lane section layout policy
     */
    public static SectionLayout rows() {
        return ROWS;
    }

    /**
     * Places up to the specified number of equal-width lanes across each band.
     *
     * @param lanes positive number of lanes across the breadth axis
     * @return equal-lane grid section layout policy
     */
    public static SectionLayout grid(final int lanes) {
        if (lanes < 1)
            throw new IllegalArgumentException("A section grid needs a positive lane count");
        return lanes == 1 ? rows() : new SectionLayout(lanes, null, 0, false, 0, null);
    }

    /**
     * Repeats the supplied groups in order. The policy takes a snapshot of the physical tile
     * coordinates. Supply at least one drawable tile per group.
     *
     * @param groups one or more repeating tile group definitions
     * @return mosaic section layout policy
     */
    public static SectionLayout mosaic(final GridPatternGroupDefinition... groups) {
        if (groups == null || groups.length == 0) {
            throw new IllegalArgumentException("A section mosaic needs at least one group");
        }
        final GridPatternGroupDefinition[] owned = new GridPatternGroupDefinition[groups.length];
        for (int i = 0; i < groups.length; i++) {
            final GridPatternGroupDefinition snapshot =
                    new GridPatternGroupDefinition(groups[i], true);
            if (snapshot.getNumberOfItems() == 0) {
                throw new IllegalArgumentException(
                        "Section mosaic group " + i + " has no drawable tiles");
            }
            owned[i] = snapshot;
        }
        return new SectionLayout(0, owned, 0, false, 0, null);
    }

    /**
     * Reserves the first item of each nonempty section for a full-breadth heading. Its extent along
     * the scrolling axis is in pixels. The first unreserved item starts the body pattern.
     *
     * @param extentPx positive extent of the pinned header in pixels
     * @return derived policy with a pinned header
     */
    public SectionLayout withPinnedHeader(final int extentPx) {
        return withHeader(extentPx, true);
    }

    /**
     * Reserves the first item of a nonempty section for a full-breadth, in-flow heading. Its extent
     * along the scrolling axis must be positive, in pixels. Calling this on a policy with a pinned
     * heading makes the new heading scroll with its section.
     *
     * @param extentPx positive extent of the in-flow header in pixels
     * @return derived policy with an in-flow header
     */
    public SectionLayout withHeader(final int extentPx) {
        return withHeader(extentPx, false);
    }

    private SectionLayout withHeader(final int extentPx, final boolean pinned) {
        if (extentPx <= 0)
            throw new IllegalArgumentException("A section header needs a positive extent");
        return new SectionLayout(mLanes, mGroups, extentPx, pinned, mFooterExtent, mDecoration);
    }

    /**
     * Reserves the last item of a nonempty section for a full-breadth footer. Its extent along the
     * scrolling axis must be positive, in pixels. In a section with both roles and only one item,
     * that item is the heading. Two items form a heading and a footer with no body.
     *
     * @param extentPx positive extent of the footer in pixels
     * @return derived policy with a footer
     */
    public SectionLayout withFooter(final int extentPx) {
        if (extentPx <= 0)
            throw new IllegalArgumentException("A section footer needs a positive extent");
        return new SectionLayout(
                mLanes, mGroups, mHeaderExtent, mPinnedHeader, extentPx, mDecoration);
    }

    /**
     * Returns a policy that paints this section. Passing null clears its decoration. Changes to the
     * drawing object's own appearance need only invalidate the host view.
     *
     * @param decoration background/overlay painter for the section, or {@code null} to clear
     * @return derived policy with the requested decoration
     */
    public SectionLayout withDecoration(final SectionDecoration decoration) {
        if (decoration == mDecoration) return this;
        return new SectionLayout(
                mLanes, mGroups, mHeaderExtent, mPinnedHeader, mFooterExtent, decoration);
    }

    int bodyCount(final int count) {
        final int bands = (mHeaderExtent > 0 ? 1 : 0) + (mFooterExtent > 0 ? 1 : 0);
        return Math.max(0, count - bands);
    }

    boolean hasFooter(final int count) {
        return mFooterExtent > 0 && count > (mHeaderExtent > 0 ? 1 : 0);
    }

    PatternChapterIndex.Template template(final boolean vertical, final int count) {
        final PatternChapterIndex.Template previous = vertical ? mVertical : mHorizontal;
        final int occupied = Math.min(mLanes, count);
        if (previous != null && previous.firstGroupSize() >= occupied) return previous;
        final PatternChapterIndex.Template resolved =
                mGroups == null
                        ? new PatternChapterIndex.Template(
                                vertical,
                                Collections.singletonList(
                                        new GridPatternGroupDefinition(vertical, mLanes, occupied)))
                        : mosaicTemplate(vertical);
        if (vertical) mVertical = resolved;
        else mHorizontal = resolved;
        return resolved;
    }

    private PatternChapterIndex.Template mosaicTemplate(final boolean vertical) {
        if (vertical) return new PatternChapterIndex.Template(true, Arrays.asList(mGroups));
        final GridPatternGroupDefinition[] horizontal =
                new GridPatternGroupDefinition[mGroups.length];
        for (int i = 0; i < horizontal.length; i++) {
            horizontal[i] = new GridPatternGroupDefinition(mGroups[i], false);
        }
        return new PatternChapterIndex.Template(false, Arrays.asList(horizontal));
    }
}
