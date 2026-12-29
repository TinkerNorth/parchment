// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/** Pure-JVM chapter/section indexing and measured pixel lookup kernel for grid patterns. */
final class PatternChapterKernel {
    private static final int[] NO_BAND_EXTENTS = new int[0];

    private final TemplateKernel[] mTemplates;
    private final int[] mChapterItems;
    private final Sections mSections;
    private final int[] mChapterGroups;
    private final long[] mChapterLines;
    private final int mBreadth;

    static int[] copyStarts(final int... starts) {
        int previous = -1;
        for (int i = 0; i < starts.length; i++) {
            final int start = starts[i];
            if (start <= previous) {
                throw new IllegalArgumentException(
                        "Chapter starts must be nonnegative and strictly increasing");
            }
            previous = start;
        }
        final int first = starts.length > 0 && starts[0] == 0 ? 1 : 0;
        return Arrays.copyOfRange(starts, first, starts.length);
    }

    PatternChapterKernel(final TemplateKernel template, final int[] starts, final int itemCount) {
        this(new TemplateKernel[] {template}, chapterItems(starts, itemCount), null);
    }

    static PatternChapterKernel sections(
            final TemplateKernel fallback,
            final int[] counts,
            final PatternViewportEngine.SectionSpec[] specs) {
        if (counts.length != specs.length) {
            throw new IllegalArgumentException("Supply one section spec per section");
        }
        final IdentityHashMap<PatternViewportEngine.SectionSpec, Integer> longest =
                new IdentityHashMap<>();
        int runs = 0;
        int occupied = 0;
        int headingCount = 0;
        boolean hasBands = false;
        boolean hasPinnedHeaders = false;
        long total = 0L;
        for (int i = 0; i < counts.length; i++) {
            final int count = counts[i];
            total += count;
            if (count < 0 || total > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Invalid combined section item count");
            }
            if (count == 0) {
                continue;
            }
            occupied++;
            final PatternViewportEngine.SectionSpec spec = specs[i];
            final int body = spec == null ? count : spec.bodyCount(count);
            runs += count - body;
            if (spec != null && spec.headerExtentPx() > 0) {
                headingCount++;
            }
            hasBands |= body < count;
            hasPinnedHeaders |= spec != null && spec.isPinnedHeader();
            if (body == 0) {
                continue;
            }
            runs++;
            if (spec != null) {
                final Integer previous = longest.get(spec);
                if (previous == null || body > previous.intValue()) {
                    longest.put(spec, Integer.valueOf(body));
                }
            }
        }
        final TemplateKernel[] templates = new TemplateKernel[runs];
        final int[] items = new int[runs + 1];
        final Sections sections =
                new Sections(occupied, runs, headingCount, hasBands, hasPinnedHeaders);
        final int[] extents = hasBands ? new int[runs] : NO_BAND_EXTENTS;
        int run = 0;
        int section = 0;
        int heading = 0;
        int breadth = 1;
        for (int i = 0; i < counts.length; i++) {
            final int count = counts[i];
            if (count == 0) {
                continue;
            }
            final PatternViewportEngine.SectionSpec spec = specs[i];
            sections.mFirstRuns[section++] = run;
            if (spec != null && spec.headerExtentPx() > 0) {
                sections.mHeadingPositions[heading++] = items[run];
                sections.mBands[run] = spec.isPinnedHeader() ? Band.PINNED : Band.HEADER;
                extents[run] = spec.headerExtentPx();
                items[run + 1] = items[run] + 1;
                run++;
            }
            final int body = spec == null ? count : spec.bodyCount(count);
            if (body > 0) {
                final TemplateKernel template =
                        spec == null
                                ? fallback
                                : spec.template(fallback.mVertical, longest.get(spec).intValue());
                templates[run] = template;
                items[run + 1] = items[run] + body;
                if (hasBands) {
                    breadth = Math.max(breadth, template.breadth(body));
                }
                run++;
            }
            if (spec != null && spec.hasFooter(count)) {
                sections.mBands[run] = Band.FOOTER;
                extents[run] = spec.footerExtentPx();
                items[run + 1] = items[run] + 1;
                run++;
            }
        }
        sections.mFirstRuns[section] = run;
        if (hasBands) {
            installBands(fallback.mVertical, breadth, templates, extents);
        }
        return new PatternChapterKernel(templates, items, sections);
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
        final Band[] mBands;
        final boolean mHasPinnedHeaders;

        Sections(
                final int count,
                final int runs,
                final int headingCount,
                final boolean hasBands,
                final boolean hasPinnedHeaders) {
            mFirstRuns = new int[count + 1];
            mHeadingPositions = new int[headingCount];
            mBands = hasBands ? new Band[runs] : NO_BANDS;
            mHasPinnedHeaders = hasPinnedHeaders;
        }
    }

    private static void installBands(
            final boolean vertical,
            final int breadth,
            final TemplateKernel[] templates,
            final int[] extents) {
        final Map<Integer, TemplateKernel> byExtent = new HashMap<>();
        for (int run = 0; run < extents.length; run++) {
            final int extent = extents[run];
            if (extent == 0) {
                continue;
            }
            final Integer key = Integer.valueOf(extent);
            TemplateKernel template = byExtent.get(key);
            if (template == null) {
                final PatternGroupKernel band =
                        PatternGroupKernel.fullBand(vertical, breadth, extent);
                template = new TemplateKernel(vertical, new PatternGroupKernel[] {band});
                byExtent.put(key, template);
            }
            templates[run] = template;
        }
    }

    private PatternChapterKernel(
            final TemplateKernel[] templates, final int[] items, final Sections sections) {
        mSections = sections;
        mTemplates = templates;
        mChapterItems = items;
        mChapterGroups = new int[items.length];
        mChapterLines = new long[items.length];
        int breadth = 0;
        for (int chapter = 0; chapter < items.length - 1; chapter++) {
            final TemplateKernel template = template(chapter);
            final int length = items[chapter + 1] - items[chapter];
            breadth = Math.max(breadth, template.breadth(length));
            final int lastItem = length - 1;
            final int lastGroup = groupAt(template.mItems, lastItem);
            final int lastTile = lastItem - (int) beforeGroup(template.mItems, lastGroup);
            final int definition = lastGroup % template.mGroups.length;
            mChapterGroups[chapter + 1] = mChapterGroups[chapter] + lastGroup + 1;
            mChapterLines[chapter + 1] =
                    mChapterLines[chapter]
                            + beforeGroup(template.mLines, lastGroup)
                            + template.mOccupiedLines[definition][lastTile];
        }
        mBreadth = breadth;
    }

    private TemplateKernel template(final int chapter) {
        return mTemplates[mTemplates.length == 1 ? 0 : chapter];
    }

    private static int[] chapterItems(final int[] starts, final int itemCount) {
        if (itemCount == 0) {
            return new int[1];
        }
        final int match = Arrays.binarySearch(starts, itemCount);
        final int active = match >= 0 ? match : -match - 1;
        final int[] items = new int[active + 2];
        System.arraycopy(starts, 0, items, 1, active);
        items[items.length - 1] = itemCount;
        return items;
    }

    boolean hasChapterHeadings() {
        return mSections != null && mSections.mHeadingPositions.length > 0;
    }

    int adjacentHeading(final int position, final boolean forward) {
        if (mSections == null || position < 0 || position >= itemCount()) {
            return -1;
        }
        final int run = atOrBefore(mChapterItems, position);
        final int section = atOrBefore(mSections.mFirstRuns, run);
        final int start = mChapterItems[mSections.mFirstRuns[section]];
        final int[] headings = mSections.mHeadingPositions;
        final int found = Arrays.binarySearch(headings, start);
        final int insertion = found < 0 ? -found - 1 : found;
        final int target = forward ? (found < 0 ? insertion : found + 1) : insertion - 1;
        return target >= 0 && target < headings.length ? headings[target] : -1;
    }

    boolean isHeader(final int group) {
        final Band role = band(group);
        return role == Band.HEADER || role == Band.PINNED;
    }

    boolean isFooter(final int group) {
        return band(group) == Band.FOOTER;
    }

    boolean hasPinnedHeaders() {
        return mSections != null && mSections.mHasPinnedHeaders;
    }

    boolean isPinnedHeader(final int group) {
        return band(group) == Band.PINNED;
    }

    private Band band(final int group) {
        if (mSections == null
                || mSections.mBands.length == 0
                || group < 0
                || group >= groupCount()) {
            return null;
        }
        return mSections.mBands[atOrBefore(mChapterGroups, group)];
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
        if (position < 0 || itemCount() == 0) {
            return -1;
        }
        final int bounded = Math.min(position, itemCount() - 1);
        final int chapter = atOrBefore(mChapterItems, bounded);
        final int local = groupAt(template(chapter).mItems, bounded - mChapterItems[chapter]);
        return mChapterGroups[chapter] + local;
    }

    int first(final int group) {
        if (group == groupCount()) {
            return itemCount();
        }
        final int chapter = atOrBefore(mChapterGroups, group);
        final long local = beforeGroup(template(chapter).mItems, group - mChapterGroups[chapter]);
        return mChapterItems[chapter] + (int) local;
    }

    int count(final int group) {
        return first(group + 1) - first(group);
    }

    int definitionIndex(final int chapter, final int group) {
        return (group - mChapterGroups[chapter]) % template(chapter).mGroups.length;
    }

    long line(final int group) {
        final int chapter = atOrBefore(mChapterGroups, group);
        if (group == groupCount()) {
            return mChapterLines[chapter];
        }
        final int local = group - mChapterGroups[chapter];
        return mChapterLines[chapter] + beforeGroup(template(chapter).mLines, local);
    }

    Pixels measure(final int breadth, final int spacing, final float ratio) {
        final MeasuredTemplate[] measured = new MeasuredTemplate[mTemplates.length];
        for (int i = 0; i < measured.length; i++) {
            measured[i] = mTemplates[i].measure(breadth, spacing, ratio);
        }
        return new Pixels(this, measured);
    }

    private static long beforeGroup(final long[] starts, final int group) {
        final int length = starts.length - 1;
        return (group / length) * starts[length] + starts[group % length];
    }

    private static int groupAt(final long[] starts, final long value) {
        final int length = starts.length - 1;
        final long period = starts[length];
        if (period <= 0L) {
            return 0;
        }
        final long within = value % period;
        final int group = atOrBefore(starts, within);
        return (int) ((value / period) * length + group);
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
            if (starts[middle] <= value) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low - 1;
    }

    static final class TemplateKernel {
        final boolean mVertical;
        final PatternGroupKernel[] mGroups;
        final long[] mItems;
        final long[] mLines;
        final int[][] mOccupiedLines;
        final int[][] mOccupiedBreadths;
        private volatile MeasuredTemplate mMeasured;

        TemplateKernel(final boolean vertical, final PatternGroupKernel[] groups) {
            mVertical = vertical;
            mGroups = groups;
            mItems = new long[groups.length + 1];
            mLines = new long[groups.length + 1];
            mOccupiedLines = new int[groups.length][];
            mOccupiedBreadths = new int[groups.length][];
            int breadth = 0;
            for (int group = 0; group < groups.length; group++) {
                final PatternGroupKernel def = groups[group];
                final int count = def.itemCount();
                final int[] occupiedLines = new int[count];
                final int[] occupiedBreadths = new int[count];
                int lines = 0;
                for (int index = 0; index < count; index++) {
                    final int bottom = def.tileTop(index) + def.tileHeight(index);
                    final int right = def.tileLeft(index) + def.tileWidth(index);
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

        int capacity() {
            return (int) Math.min(Integer.MAX_VALUE, mItems[mItems.length - 1]);
        }

        int groupCount() {
            return mGroups.length;
        }

        MeasuredTemplate measure(final int breadth, final int spacing, final float ratio) {
            final MeasuredTemplate cached = mMeasured;
            if (cached != null && cached.mGeometry[0].matches(breadth, spacing, ratio)) {
                return cached;
            }
            final PatternIntervalKernel[] geometries = new PatternIntervalKernel[mGroups.length];
            for (int i = 0; i < geometries.length; i++) {
                geometries[i] = mGroups[i].geometry(breadth, spacing, ratio);
            }
            final MeasuredTemplate result = new MeasuredTemplate(this, geometries, spacing);
            mMeasured = result;
            return result;
        }

        int breadth(final int chapterLength) {
            if (chapterLength == 0) {
                return 0;
            }
            final long lastItem = Math.min(chapterLength, mItems[mItems.length - 1]) - 1L;
            final int group = atOrBefore(mItems, lastItem);
            final int tile = (int) (lastItem - mItems[group]);
            return mOccupiedBreadths[group][tile];
        }
    }

    static final class MeasuredTemplate {
        private final boolean mVertical;
        private final PatternIntervalKernel[] mGeometry;
        private final int mSpacing;
        private final long[] mStarts;

        MeasuredTemplate(
                final TemplateKernel template,
                final PatternIntervalKernel[] geometries,
                final int spacing) {
            mVertical = template.mVertical;
            mGeometry = geometries;
            mSpacing = spacing;
            mStarts = new long[mGeometry.length + 1];
            for (int group = 0; group < mGeometry.length; group++) {
                final int lastTile = template.mOccupiedLines[group].length - 1;
                mStarts[group + 1] = mStarts[group] + extent(group, lastTile) + spacing;
            }
        }

        int extent(final int group, final int tile) {
            final PatternIntervalKernel.Tile occupied = mGeometry[group].tile(tile);
            return mVertical ? occupied.mOccupiedHeight : occupied.mOccupiedWidth;
        }
    }

    static final class Pixels {
        private static final PatternPinnedHeader[] NO_HEADERS = new PatternPinnedHeader[0];

        private final PatternChapterKernel mIndex;
        private final MeasuredTemplate[] mMeasured;
        private final long[] mChapterStarts;
        private final PatternPinnedHeader[] mHeaders;
        private final PatternSectionRange[] mRanges;

        Pixels(final PatternChapterKernel index, final MeasuredTemplate[] measured) {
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
            final int sectionCount =
                    index.mSections == null
                            ? mChapterStarts.length - 1
                            : index.mSections.mFirstRuns.length - 1;
            mRanges = new PatternSectionRange[sectionCount];
            mHeaders =
                    index.mSections != null && index.mSections.mHasPinnedHeaders
                            ? measureHeaders(index.mSections)
                            : NO_HEADERS;
        }

        private PatternPinnedHeader[] measureHeaders(final Sections sections) {
            final PatternPinnedHeader[] headers =
                    new PatternPinnedHeader[mChapterStarts.length - 1];
            for (int section = 0; section < sectionCount(); section++) {
                final int first = firstRun(section);
                if (sections.mBands[first] != Band.PINNED) {
                    continue;
                }
                final PatternPinnedHeader header =
                        new PatternPinnedHeader(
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

        PatternIntervalKernel geometry(final int group) {
            final int chapter = atOrBefore(mIndex.mChapterGroups, group);
            return measured(chapter).mGeometry[mIndex.definitionIndex(chapter, group)];
        }

        long start(final int group) {
            final int chapter = atOrBefore(mIndex.mChapterGroups, group);
            if (group == mIndex.groupCount()) {
                return mChapterStarts[chapter];
            }
            final int local = group - mIndex.mChapterGroups[chapter];
            return mChapterStarts[chapter] + beforeGroup(measured(chapter).mStarts, local);
        }

        long scrollForTile(
                final int position, final int edgeFromPadding, final int viewportExtent) {
            if (mIndex.itemCount() == 0) {
                return 0L;
            }
            final int bounded = Math.max(0, Math.min(position, mIndex.itemCount() - 1));
            final int group = mIndex.groupForPosition(bounded);
            final int tile = bounded - mIndex.first(group);
            final long tileStart = start(group) + geometry(group).tile(tile).mStart;
            final long content = start(mIndex.groupCount()) - mMeasured[0].mSpacing;
            final long maximum = Math.max(0L, content - Math.max(0, viewportExtent));
            return Math.max(0L, Math.min(maximum, tileStart - edgeFromPadding));
        }

        PatternPinnedHeader pinnedHeaderAt(final long leading) {
            if (mHeaders.length == 0 || leading < 0L) {
                return null;
            }
            final int run = atOrBefore(mChapterStarts, leading);
            if (run >= mHeaders.length) {
                return null;
            }
            final PatternPinnedHeader header = mHeaders[run];
            return header != null && leading < header.occupiedEnd() ? header : null;
        }

        int sectionCount() {
            return mRanges.length;
        }

        int firstSectionIntersecting(final long start, final long end) {
            if (start >= end) {
                return -1;
            }
            int low = 0;
            int high = sectionCount();
            while (low < high) {
                final int mid = (low + high) >>> 1;
                if (occupiedEnd(mid) <= start) {
                    low = mid + 1;
                } else {
                    high = mid;
                }
            }
            return low < sectionCount() && mChapterStarts[firstRun(low)] < end ? low : -1;
        }

        PatternSectionRange section(final int ordinal) {
            final PatternSectionRange cached = mRanges[ordinal];
            if (cached != null) {
                return cached;
            }
            final int first = firstRun(ordinal);
            final int position = mIndex.mChapterItems[first];
            final int count = mIndex.mChapterItems[firstRun(ordinal + 1)] - position;
            final PatternSectionRange range =
                    new PatternSectionRange(
                            position, count, mChapterStarts[first], occupiedEnd(ordinal));
            mRanges[ordinal] = range;
            return range;
        }

        int groupForPixel(final long pixel) {
            final int last = mIndex.groupCount() - 1;
            if (last < 0 || pixel >= start(last)) {
                return last;
            }
            if (pixel < 0L) {
                return 0;
            }
            final int chapter = atOrBefore(mChapterStarts, pixel);
            final int local = groupAt(measured(chapter).mStarts, pixel - mChapterStarts[chapter]);
            return mIndex.mChapterGroups[chapter] + local;
        }
    }
}
