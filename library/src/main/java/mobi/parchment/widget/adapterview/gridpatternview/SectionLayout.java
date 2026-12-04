// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import java.util.Arrays;
import java.util.Collections;

/** Immutable layout rules for one adapter section. Each section begins with its first group. */
public final class SectionLayout {
    private static final SectionLayout ROWS = new SectionLayout(1, null, 0);
    private final int mLanes;
    final int mPinnedHeaderExtent;
    private final GridPatternGroupDefinition[] mGroups;
    private volatile PatternChapterIndex.Template mVertical;
    private volatile PatternChapterIndex.Template mHorizontal;

    private SectionLayout(
            final int lanes, final GridPatternGroupDefinition[] groups, final int headerExtent) {
        mPinnedHeaderExtent = headerExtent;
        mLanes = lanes;
        mGroups = groups;
    }

    /** Places one geometric tile across the collection in each row or column. */
    public static SectionLayout rows() {
        return ROWS;
    }

    /** Places up to the specified number of equal-width lanes across each band. */
    public static SectionLayout grid(final int lanes) {
        if (lanes < 1)
            throw new IllegalArgumentException("A section grid needs a positive lane count");
        return lanes == 1 ? rows() : new SectionLayout(lanes, null, 0);
    }

    /**
     * Repeats the supplied groups in order. The policy takes a snapshot of the physical tile
     * coordinates. Supply at least one drawable tile per group.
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
        return new SectionLayout(0, owned, 0);
    }

    /**
     * Reserves the first item of each nonempty section for a full-breadth heading. Its extent along
     * the scrolling axis is in pixels. The following item starts the body pattern.
     */
    public SectionLayout withPinnedHeader(final int extentPx) {
        if (extentPx <= 0)
            throw new IllegalArgumentException("A pinned header needs a positive extent");
        return new SectionLayout(mLanes, mGroups, extentPx);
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
