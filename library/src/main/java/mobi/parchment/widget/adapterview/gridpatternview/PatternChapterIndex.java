// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Indexes each chapter by its repeated template and the occupied prefix of its last group. */
final class PatternChapterIndex {
    private static final int[] NO_BAND_EXTENTS = new int[0];
    private final Template[] mTemplates;
    private final int[] mChapterItems;
    private final Sections mSections;
    private final int[] mChapterGroups;
    private final long[] mChapterLines;
    private final int mBreadth;

    boolean hasChapterHeadings() {
        return mSections != null && mSections.mHeadingPositions.length > 0;
    }

    int adjacentHeading(final int position, final boolean forward) {
        if (mSections == null || position < 0 || position >= itemCount()) return -1;
        final int run = atOrBefore(mChapterItems, position);
        final int section = atOrBefore(mSections.mFirstRuns, run);
        final int start = mChapterItems[mSections.mFirstRuns[section]];
        final int[] headings = mSections.mHeadingPositions;
        final int found = Arrays.binarySearch(headings, start);
        final int insertion = found < 0 ? -found - 1 : found;
        final int target = forward ? (found < 0 ? insertion : found + 1) : insertion - 1;
        return target >= 0 && target < headings.length ? headings[target] : -1;
    }

    static int[] copyStarts(final int... starts) {
        int previous = -1;
        for (final int start : starts) {
            if (start <= previous) {
                throw new IllegalArgumentException(
                        "Chapter starts must be nonnegative and strictly increasing");
            }
            previous = start;
        }
        final int first = starts.length > 0 && starts[0] == 0 ? 1 : 0;
        return Arrays.copyOfRange(starts, first, starts.length);
    }

    PatternChapterIndex(final Template template, final int[] starts, final int itemCount) {
        this(new Template[] {template}, chapterItems(starts, itemCount), null);
    }

    static PatternChapterIndex sections(
            final Template fallback, final int[] counts, final SectionLayout[] layouts) {
        if (counts.length != layouts.length) {
            throw new IllegalArgumentException("Supply one layout per section");
        }
        final IdentityHashMap<SectionLayout, Integer> longest = new IdentityHashMap<>();
        int runs = 0;
        int occupied = 0;
        int headingCount = 0;
        boolean hasBands = false;
        boolean hasPinnedHeaders = false;
        boolean hasDecorations = false;
        long total = 0;
        for (int i = 0; i < counts.length; i++) {
            final int count = counts[i];
            total += count;
            if (count < 0 || total > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Invalid combined section item count");
            }
            if (count == 0) continue;
            occupied++;
            final SectionLayout layout = layouts[i];
            final int body = layout == null ? count : layout.bodyCount(count);
            runs += count - body;
            if (layout != null && layout.mHeaderExtent > 0) headingCount++;
            hasBands |= body < count;
            hasPinnedHeaders |= layout != null && layout.mPinnedHeader;
            hasDecorations |= layout != null && layout.mDecoration != null;
            if (body == 0) continue;
            runs++;
            if (layout != null) {
                final Integer previous = longest.get(layout);
                if (previous == null || body > previous) longest.put(layout, body);
            }
        }
        final Template[] templates = new Template[runs];
        final int[] items = new int[runs + 1];
        final Sections sections =
                new Sections(
                        occupied, runs, headingCount, hasBands, hasPinnedHeaders, hasDecorations);
        final int[] extents = hasBands ? new int[runs] : NO_BAND_EXTENTS;
        int run = 0;
        int section = 0;
        int heading = 0;
        int breadth = 1;
        for (int i = 0; i < counts.length; i++) {
            final int count = counts[i];
            if (count == 0) continue;
            final SectionLayout layout = layouts[i];
            sections.mLayouts[section] = layout;
            sections.mFirstRuns[section++] = run;
            if (layout != null && layout.mHeaderExtent > 0) {
                sections.mHeadingPositions[heading++] = items[run];
                sections.mBands[run] = layout.mPinnedHeader ? Band.PINNED : Band.HEADER;
                extents[run] = layout.mHeaderExtent;
                items[run + 1] = items[run] + 1;
                run++;
            }
            final int body = layout == null ? count : layout.bodyCount(count);
            if (body > 0) {
                final Template template =
                        layout == null
                                ? fallback
                                : layout.template(fallback.mVertical, longest.get(layout));
                templates[run] = template;
                items[run + 1] = items[run] + body;
                if (hasBands) breadth = Math.max(breadth, template.breadth(body));
                run++;
            }
            if (layout != null && layout.hasFooter(count)) {
                sections.mBands[run] = Band.FOOTER;
                extents[run] = layout.mFooterExtent;
                items[run + 1] = items[run] + 1;
                run++;
            }
        }
        sections.mFirstRuns[section] = run;
        if (hasBands) installBands(fallback.mVertical, breadth, templates, extents);
        return new PatternChapterIndex(templates, items, sections);
    }

    private enum Band {
        HEADER,
        PINNED,
        FOOTER
    }

    private static final class Sections {
        private static final Band[] NO_BANDS = new Band[0];
        final int[] mFirstRuns;
        final int[] mHeadingPositions;
        final SectionLayout[] mLayouts;
        final Band[] mBands;
        final boolean mHasPinnedHeaders;
        final boolean mHasDecorations;

        Sections(
                final int count,
                final int runs,
                final int headingCount,
                final boolean hasBands,
                final boolean hasPinnedHeaders,
                final boolean hasDecorations) {
            mFirstRuns = new int[count + 1];
            mHeadingPositions = new int[headingCount];
            mLayouts = new SectionLayout[count];
            mBands = hasBands ? new Band[runs] : NO_BANDS;
            mHasPinnedHeaders = hasPinnedHeaders;
            mHasDecorations = hasDecorations;
        }
    }

    private static void installBands(
            final boolean vertical,
            final int breadth,
            final Template[] templates,
            final int[] extents) {
        final Map<Integer, Template> byExtent = new HashMap<>();
        for (int run = 0; run < extents.length; run++) {
            final int extent = extents[run];
            if (extent == 0) continue;
            Template template = byExtent.get(extent);
            if (template == null) {
                final GridPatternGroupDefinition band =
                        GridPatternGroupDefinition.fullBand(vertical, breadth, extent);
                template = new Template(vertical, Collections.singletonList(band));
                byExtent.put(extent, template);
            }
            templates[run] = template;
        }
    }

    private PatternChapterIndex(
            final Template[] templates, final int[] items, final Sections sections) {
        mSections = sections;
        mTemplates = templates;
        mChapterItems = items;
        mChapterGroups = new int[items.length];
        mChapterLines = new long[items.length];
        int breadth = 0;
        for (int chapter = 0; chapter < items.length - 1; chapter++) {
            final Template template = template(chapter);
            final int length = items[chapter + 1] - items[chapter];
            breadth = Math.max(breadth, template.breadth(length));
            final int lastItem = length - 1;
            final int lastGroup = groupAt(template.mItems, lastItem);
            final int lastTile = lastItem - (int) beforeGroup(template.mItems, lastGroup);
            final int definition = lastGroup % template.mDefinitions.length;
            mChapterGroups[chapter + 1] = mChapterGroups[chapter] + lastGroup + 1;
            mChapterLines[chapter + 1] =
                    mChapterLines[chapter]
                            + beforeGroup(template.mLines, lastGroup)
                            + template.mOccupiedLines[definition][lastTile];
        }
        mBreadth = breadth;
    }

    private Template template(final int chapter) {
        return mTemplates[mTemplates.length == 1 ? 0 : chapter];
    }

    private static int[] chapterItems(final int[] starts, final int itemCount) {
        if (itemCount == 0) return new int[1];
        final int match = Arrays.binarySearch(starts, itemCount);
        final int active = match >= 0 ? match : -match - 1;
        final int[] items = new int[active + 2];
        System.arraycopy(starts, 0, items, 1, active);
        items[items.length - 1] = itemCount;
        return items;
    }

    boolean isHeader(final int group) {
        final Band role = band(group);
        return role == Band.HEADER || role == Band.PINNED;
    }

    boolean isFooter(final int group) {
        return band(group) == Band.FOOTER;
    }

    boolean hasDecorations() {
        return mSections != null && mSections.mHasDecorations;
    }

    boolean hasPinnedHeaders() {
        return mSections != null && mSections.mHasPinnedHeaders;
    }

    boolean isPinnedHeader(final int group) {
        return band(group) == Band.PINNED;
    }

    private Band band(final int group) {
        if (mSections == null || mSections.mBands.length == 0 || group < 0 || group >= groupCount())
            return null;
        return mSections.mBands[atOrBefore(mChapterGroups, group)];
    }

    /** Occupied extent and adapter items of one nonempty section in a measured snapshot. */
    static final class SectionRange {
        final int mFirstPosition;
        final int mItemCount;
        final long mStart;
        final long mOccupiedEnd;
        final SectionLayout mLayout;

        private SectionRange(
                final int first,
                final int count,
                final long start,
                final long end,
                final SectionLayout layout) {
            mFirstPosition = first;
            mItemCount = count;
            mStart = start;
            mOccupiedEnd = end;
            mLayout = layout;
        }
    }

    /** A heading in the measured snapshot, in content coordinates along the scroll axis. */
    static final class PinnedHeader {
        final int mGroup;
        final int mPosition;
        final long mNaturalStart;
        final long mOccupiedEnd;
        final int mExtent;

        private PinnedHeader(
                final int group,
                final int position,
                final long start,
                final long end,
                final int extent) {
            mGroup = group;
            mPosition = position;
            mNaturalStart = start;
            mOccupiedEnd = end;
            mExtent = extent;
        }

        long placedStart(final long leading) {
            return Math.max(mNaturalStart, Math.min(leading, mOccupiedEnd - mExtent));
        }
    }

    int itemCount() {
        return mChapterItems[mChapterItems.length - 1];
    }

    int groupCount() {
        return mChapterGroups[mChapterGroups.length - 1];
    }

    int breadth() {
        return mBreadth;
    }

    int groupForPosition(final int position) {
        if (position < 0 || itemCount() == 0) return -1;
        final int bounded = Math.min(position, itemCount() - 1);
        final int chapter = atOrBefore(mChapterItems, bounded);
        final int local = groupAt(template(chapter).mItems, bounded - mChapterItems[chapter]);
        return mChapterGroups[chapter] + local;
    }

    int first(final int group) {
        if (group == groupCount()) return itemCount();
        final int chapter = atOrBefore(mChapterGroups, group);
        final long local = beforeGroup(template(chapter).mItems, group - mChapterGroups[chapter]);
        return mChapterItems[chapter] + (int) local;
    }

    int count(final int group) {
        return first(group + 1) - first(group);
    }

    int definitionIndex(final int group) {
        final int chapter = atOrBefore(mChapterGroups, group);
        return definitionIndex(chapter, group);
    }

    GridPatternGroupDefinition definition(final int group) {
        final int chapter = atOrBefore(mChapterGroups, group);
        return template(chapter).mDefinitions[definitionIndex(chapter, group)];
    }

    private int definitionIndex(final int chapter, final int group) {
        return (group - mChapterGroups[chapter]) % template(chapter).mDefinitions.length;
    }

    long line(final int group) {
        final int chapter = atOrBefore(mChapterGroups, group);
        if (group == groupCount()) return mChapterLines[chapter];
        final int local = group - mChapterGroups[chapter];
        return mChapterLines[chapter] + beforeGroup(template(chapter).mLines, local);
    }

    private static long beforeGroup(final long[] starts, final int group) {
        final int length = starts.length - 1;
        return group / length * starts[length] + starts[group % length];
    }

    private static int groupAt(final long[] starts, final long value) {
        final int length = starts.length - 1;
        final long period = starts[length];
        if (period <= 0L) return 0;
        final long within = value % period;
        final int group = atOrBefore(starts, within);
        return (int) (value / period * length + group);
    }

    private static int atOrBefore(final int[] starts, final int value) {
        final int index = Arrays.binarySearch(starts, value);
        return index >= 0 ? index : -index - 2;
    }

    private static int atOrBefore(final long[] starts, final long value) {
        int low = 0;
        int high = starts.length;
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (starts[middle] <= value) low = middle + 1;
            else high = middle;
        }
        return low - 1;
    }

    static final class Template {
        private final boolean mVertical;
        private final GridPatternGroupDefinition[] mDefinitions;
        private final long[] mItems;
        private final long[] mLines;
        private final int[][] mOccupiedLines;
        private final int[][] mOccupiedBreadths;

        private volatile MeasuredTemplate mMeasured;

        Template(final boolean vertical, final List<GridPatternGroupDefinition> definitions) {
            mVertical = vertical;
            mDefinitions = definitions.toArray(new GridPatternGroupDefinition[0]);
            mItems = new long[definitions.size() + 1];
            mLines = new long[definitions.size() + 1];
            mOccupiedLines = new int[definitions.size()][];
            mOccupiedBreadths = new int[definitions.size()][];
            int breadth = 0;
            for (int group = 0; group < definitions.size(); group++) {
                final GridPatternGroupDefinition definition = definitions.get(group);
                final int count = definition.getNumberOfItems();
                final int[] occupiedLines = new int[count];
                final int[] occupiedBreadths = new int[count];
                int lines = 0;
                for (int index = 0; index < count; index++) {
                    final GridPatternItemDefinition tile = definition.itemAt(index);
                    final int bottom = tile.getTop() + tile.getHeight();
                    final int right = tile.getLeft() + tile.getWidth();
                    lines = Math.max(lines, vertical ? bottom : right);
                    breadth = Math.max(breadth, vertical ? right : bottom);
                    occupiedLines[index] = lines;
                    occupiedBreadths[index] = breadth;
                }
                mOccupiedLines[group] = occupiedLines;
                mOccupiedBreadths[group] = occupiedBreadths;
                mItems[group + 1] = mItems[group] + count;
                mLines[group + 1] = mLines[group] + lines;
            }
        }

        int firstGroupSize() {
            return mOccupiedLines[0].length;
        }

        private MeasuredTemplate measure(final int breadth, final int spacing, final float ratio) {
            final MeasuredTemplate cached = mMeasured;
            if (cached != null && cached.mGeometry[0].matches(breadth, spacing, ratio))
                return cached;
            final PatternGeometry[] geometries = new PatternGeometry[mDefinitions.length];
            for (int i = 0; i < geometries.length; i++) {
                geometries[i] = mDefinitions[i].geometry(breadth, spacing, ratio);
            }
            final MeasuredTemplate result = measure(geometries, spacing);
            mMeasured = result;
            return result;
        }

        MeasuredTemplate measure(final PatternGeometry[] geometries, final int spacing) {
            return new MeasuredTemplate(this, geometries, spacing);
        }

        private int breadth(final int chapterLength) {
            if (chapterLength == 0) return 0;
            final long lastItem = Math.min(chapterLength, mItems[mItems.length - 1]) - 1;
            final int group = atOrBefore(mItems, lastItem);
            final int tile = (int) (lastItem - mItems[group]);
            return mOccupiedBreadths[group][tile];
        }
    }

    Pixels measure(final MeasuredTemplate template) {
        return new Pixels(this, new MeasuredTemplate[] {template});
    }

    Pixels measure(final int breadth, final int spacing, final float ratio) {
        final MeasuredTemplate[] measured = new MeasuredTemplate[mTemplates.length];
        for (int i = 0; i < measured.length; i++) {
            measured[i] = mTemplates[i].measure(breadth, spacing, ratio);
        }
        return new Pixels(this, measured);
    }

    static final class MeasuredTemplate {
        private final boolean mVertical;
        private final PatternGeometry[] mGeometry;
        private final int mSpacing;
        private final long[] mStarts;

        private MeasuredTemplate(
                final Template template, final PatternGeometry[] geometries, final int spacing) {
            mVertical = template.mVertical;
            mGeometry = geometries.clone();
            mSpacing = spacing;
            mStarts = new long[mGeometry.length + 1];
            for (int group = 0; group < mGeometry.length; group++) {
                final int lastTile = template.mOccupiedLines[group].length - 1;
                mStarts[group + 1] = mStarts[group] + extent(group, lastTile) + spacing;
            }
        }

        private int extent(final int group, final int tile) {
            final PatternGeometry.Tile occupied = mGeometry[group].tile(tile);
            return mVertical ? occupied.mOccupiedHeight : occupied.mOccupiedWidth;
        }
    }

    static final class Pixels {
        private final PatternChapterIndex mIndex;
        private final MeasuredTemplate[] mMeasured;
        private final long[] mChapterStarts;
        private static final PinnedHeader[] NO_HEADERS = new PinnedHeader[0];
        private final PinnedHeader[] mHeaders;
        private final SectionRange[] mRanges;

        private Pixels(final PatternChapterIndex index, final MeasuredTemplate[] measured) {
            mIndex = index;
            mMeasured = measured;
            mChapterStarts = new long[index.mChapterGroups.length];
            for (int chapter = 0; chapter < mChapterStarts.length - 1; chapter++) {
                final MeasuredTemplate template = measured(chapter);
                final int localLast =
                        index.mChapterGroups[chapter + 1] - index.mChapterGroups[chapter] - 1;
                final int definition = localLast % template.mGeometry.length;
                final int length = index.mChapterItems[chapter + 1] - index.mChapterItems[chapter];
                final int lastTile =
                        length - (int) beforeGroup(index.template(chapter).mItems, localLast) - 1;
                final int extent = template.extent(definition, lastTile);
                mChapterStarts[chapter + 1] =
                        mChapterStarts[chapter]
                                + beforeGroup(template.mStarts, localLast)
                                + extent
                                + template.mSpacing;
            }
            mRanges =
                    new SectionRange
                            [index.mSections == null
                                    ? mChapterStarts.length - 1
                                    : index.mSections.mLayouts.length];
            final Sections sections = index.mSections;
            mHeaders =
                    sections != null && sections.mHasPinnedHeaders
                            ? measureHeaders(sections)
                            : NO_HEADERS;
        }

        private PinnedHeader[] measureHeaders(final Sections sections) {
            final PinnedHeader[] headers = new PinnedHeader[mChapterStarts.length - 1];
            for (int section = 0; section < sectionCount(); section++) {
                final int first = firstRun(section);
                if (sections.mBands[first] != Band.PINNED) continue;
                final PinnedHeader header =
                        new PinnedHeader(
                                mIndex.mChapterGroups[first],
                                mIndex.mChapterItems[first],
                                mChapterStarts[first],
                                occupiedEnd(section),
                                measured(first).extent(0, 0));
                Arrays.fill(headers, first, firstRun(section + 1), header);
            }
            return headers;
        }

        private int firstRun(final int section) {
            return mIndex.mSections == null ? section : mIndex.mSections.mFirstRuns[section];
        }

        private long occupiedEnd(final int section) {
            final int end = firstRun(section + 1);
            return mChapterStarts[end] - measured(end - 1).mSpacing;
        }

        private MeasuredTemplate measured(final int chapter) {
            return mMeasured[mMeasured.length == 1 ? 0 : chapter];
        }

        PatternGeometry geometry(final int group) {
            final int chapter = atOrBefore(mIndex.mChapterGroups, group);
            return measured(chapter).mGeometry[mIndex.definitionIndex(chapter, group)];
        }

        long start(final int group) {
            final int chapter = atOrBefore(mIndex.mChapterGroups, group);
            if (group == mIndex.groupCount()) return mChapterStarts[chapter];
            final int local = group - mIndex.mChapterGroups[chapter];
            return mChapterStarts[chapter] + beforeGroup(measured(chapter).mStarts, local);
        }

        long scrollForTile(
                final int position, final int edgeFromPadding, final int viewportExtent) {
            if (mIndex.itemCount() == 0) return 0;
            final int bounded = Math.max(0, Math.min(position, mIndex.itemCount() - 1));
            final int group = mIndex.groupForPosition(bounded);
            final int tile = bounded - mIndex.first(group);
            final long tileStart = start(group) + geometry(group).tile(tile).mStart;
            final long content = start(mIndex.groupCount()) - mMeasured[0].mSpacing;
            final long maximum = Math.max(0, content - Math.max(0, viewportExtent));
            return Math.max(0, Math.min(maximum, tileStart - edgeFromPadding));
        }

        /**
         * Returns the owner at the leading edge of a monotone pixel index, excluding section gaps.
         */
        PinnedHeader pinnedHeaderAt(final long leading) {
            if (mHeaders.length == 0 || leading < 0) return null;
            final int run = atOrBefore(mChapterStarts, leading);
            if (run >= mHeaders.length) return null;
            final PinnedHeader header = mHeaders[run];
            return header != null && leading < header.mOccupiedEnd ? header : null;
        }

        int sectionCount() {
            return mRanges.length;
        }

        /** First nonempty section intersecting the half-open viewport, or -1. */
        int firstSectionIntersecting(final long start, final long end) {
            if (start >= end) return -1;
            int low = 0;
            int high = sectionCount();
            while (low < high) {
                final int mid = (low + high) >>> 1;
                if (occupiedEnd(mid) <= start) low = mid + 1;
                else high = mid;
            }
            return low < sectionCount() && mChapterStarts[firstRun(low)] < end ? low : -1;
        }

        SectionRange section(final int ordinal) {
            final SectionRange cached = mRanges[ordinal];
            if (cached != null) return cached;
            final int first = firstRun(ordinal);
            final int position = mIndex.mChapterItems[first];
            final int count = mIndex.mChapterItems[firstRun(ordinal + 1)] - position;
            final SectionLayout layout =
                    mIndex.mSections == null ? null : mIndex.mSections.mLayouts[ordinal];
            final SectionRange range =
                    new SectionRange(
                            position, count, mChapterStarts[first], occupiedEnd(ordinal), layout);
            mRanges[ordinal] = range;
            return range;
        }

        int groupForPixel(final long pixel) {
            final int last = mIndex.groupCount() - 1;
            if (last < 0 || pixel >= start(last)) return last;
            if (pixel < 0) return 0;
            final int chapter = atOrBefore(mChapterStarts, pixel);
            final int local = groupAt(measured(chapter).mStarts, pixel - mChapterStarts[chapter]);
            return mIndex.mChapterGroups[chapter] + local;
        }
    }
}
