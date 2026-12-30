// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/** Pure-JVM chapter/section indexing and measured pixel lookup kernel for grid patterns. */
class PatternChapterKernel {
    private static final int[] NO_BAND_EXTENTS = new int[0];

    private final TemplateIndex[] mTemplates;
    private final int[] mChapterItems;
    private final Sections mSections;
    private final int[] mChapterGroups;
    private final long[] mChapterLines;
    private final int mBreadth;

    /**
     * Validates chapter restarts before the adapter supplies its item count.
     *
     * @param starts strictly increasing chapter starts
     * @return a defensive copy without the implicit zero start
     */
    public static int[] copyStarts(final int... starts) {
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

    PatternChapterKernel(final TemplateIndex template, final int[] starts, final int itemCount) {
        this(new TemplateIndex[] {template}, chapterItems(starts, itemCount), null);
    }

    public interface SectionPolicy<S> {
        int headerExtent(S layout);

        int footerExtent(S layout);

        boolean pinned(S layout);

        TemplateIndex template(S layout, boolean vertical, int count);

        TemplateIndex band(boolean vertical, int breadth, int extent);
    }

    <S> PatternChapterKernel(
            final TemplateIndex fallback,
            final int[] counts,
            final S[] specs,
            final SectionPolicy<S> policy) {
        this(indexSections(fallback, counts, specs, policy));
    }

    private PatternChapterKernel(final Sections sections) {
        this(sections.mTemplates, sections.mItems, sections);
    }

    /**
     * Reserves real adapter items for the requested bands.
     *
     * @param count section item count
     * @param header header extent in pixels, or zero
     * @param footer footer extent in pixels, or zero
     * @return number of items left for the repeated body template
     */
    public static int bodyCount(final int count, final int header, final int footer) {
        final int bands = (header > 0 ? 1 : 0) + (footer > 0 ? 1 : 0);
        return Math.max(0, count - bands);
    }

    /**
     * Gives the heading priority if one item must serve both roles.
     *
     * @param count section item count
     * @param header header extent in pixels, or zero
     * @param footer footer extent in pixels, or zero
     * @return whether an item remains for the footer after reserving a header
     */
    public static boolean hasFooter(final int count, final int header, final int footer) {
        return footer > 0 && count > (header > 0 ? 1 : 0);
    }

    private static <S> Sections indexSections(
            final TemplateIndex fallback,
            final int[] counts,
            final S[] specs,
            final SectionPolicy<S> policy) {
        final IdentityHashMap<S, Integer> longest = new IdentityHashMap<>();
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
            final S spec = specs[i];
            final int header = spec == null ? 0 : policy.headerExtent(spec);
            final int footer = spec == null ? 0 : policy.footerExtent(spec);
            final int body = bodyCount(count, header, footer);
            runs += count - body;
            if (header > 0) {
                headingCount++;
            }
            hasBands |= body < count;
            hasPinnedHeaders |= spec != null && policy.pinned(spec);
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
        final Sections sections =
                new Sections(occupied, runs, headingCount, hasBands, hasPinnedHeaders);
        final TemplateIndex[] templates = sections.mTemplates;
        final int[] items = sections.mItems;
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
            final S spec = specs[i];
            final int header = spec == null ? 0 : policy.headerExtent(spec);
            final int footer = spec == null ? 0 : policy.footerExtent(spec);
            sections.mFirstRuns[section++] = run;
            if (header > 0) {
                sections.mHeadingPositions[heading++] = items[run];
                sections.mBands[run] = policy.pinned(spec) ? Band.PINNED : Band.HEADER;
                extents[run] = header;
                items[run + 1] = items[run] + 1;
                run++;
            }
            final int body = bodyCount(count, header, footer);
            if (body > 0) {
                final TemplateIndex template =
                        spec == null
                                ? fallback
                                : policy.template(
                                        spec, fallback.mVertical, longest.get(spec).intValue());
                templates[run] = template;
                items[run + 1] = items[run] + body;
                if (hasBands) {
                    breadth = Math.max(breadth, template.breadth(body));
                }
                run++;
            }
            if (hasFooter(count, header, footer)) {
                sections.mBands[run] = Band.FOOTER;
                extents[run] = footer;
                items[run + 1] = items[run] + 1;
                run++;
            }
        }
        sections.mFirstRuns[section] = run;
        if (hasBands) {
            installBands(fallback.mVertical, breadth, templates, extents, policy);
        }
        return sections;
    }

    private enum Band {
        HEADER,
        PINNED,
        FOOTER
    }

    private static final class Sections {
        private static final Band[] NO_BANDS = new Band[0];
        final TemplateIndex[] mTemplates;
        final int[] mItems;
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
            mTemplates = new TemplateIndex[runs];
            mItems = new int[runs + 1];
            mFirstRuns = new int[count + 1];
            mHeadingPositions = new int[headingCount];
            mBands = hasBands ? new Band[runs] : NO_BANDS;
            mHasPinnedHeaders = hasPinnedHeaders;
        }
    }

    private static void installBands(
            final boolean vertical,
            final int breadth,
            final TemplateIndex[] templates,
            final int[] extents,
            final SectionPolicy<?> policy) {
        final Map<Integer, TemplateIndex> byExtent = new HashMap<>();
        for (int run = 0; run < extents.length; run++) {
            final int extent = extents[run];
            if (extent == 0) {
                continue;
            }
            final Integer key = Integer.valueOf(extent);
            TemplateIndex template = byExtent.get(key);
            if (template == null) {
                template = policy.band(vertical, breadth, extent);
                byExtent.put(key, template);
            }
            templates[run] = template;
        }
    }

    private PatternChapterKernel(
            final TemplateIndex[] templates, final int[] items, final Sections sections) {
        mSections = sections;
        mTemplates = templates;
        mChapterItems = items;
        mChapterGroups = new int[items.length];
        mChapterLines = new long[items.length];
        int breadth = 0;
        for (int chapter = 0; chapter < items.length - 1; chapter++) {
            final TemplateIndex template = template(chapter);
            final int length = items[chapter + 1] - items[chapter];
            breadth = Math.max(breadth, template.breadth(length));
            final int lastItem = length - 1;
            final int lastGroup = groupAt(template.mItems, lastItem);
            final int lastTile = lastItem - (int) beforeGroup(template.mItems, lastGroup);
            final int definition = lastGroup % template.groupCount();
            mChapterGroups[chapter + 1] = mChapterGroups[chapter] + lastGroup + 1;
            mChapterLines[chapter + 1] =
                    mChapterLines[chapter]
                            + beforeGroup(template.mLines, lastGroup)
                            + template.mOccupiedLines[definition][lastTile];
        }
        mBreadth = breadth;
    }

    /**
     * Resolves the shared template or the template selected by a section.
     *
     * @param chapter zero-based chapter ordinal
     * @return template repeated from the start of that chapter
     */
    protected final TemplateIndex template(final int chapter) {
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

    /**
     * Checks whether heading navigation is available.
     *
     * @return whether any nonempty section has a heading
     */
    public final boolean hasChapterHeadings() {
        return mSections != null && mSections.mHeadingPositions.length > 0;
    }

    /**
     * Skips the section containing the anchor when seeking a heading.
     *
     * @param position anchor adapter position
     * @param forward whether to seek toward later sections
     * @return adapter position of the adjacent heading, or -1 if absent
     */
    public final int adjacentHeading(final int position, final boolean forward) {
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

    /**
     * Recognizes both pinned and in-flow headings.
     *
     * @param group zero-based group ordinal
     * @return whether the group is a section heading
     */
    public final boolean isHeader(final int group) {
        final Band role = band(group);
        return role == Band.HEADER || role == Band.PINNED;
    }

    /**
     * Checks the trailing band of an occupied section.
     *
     * @param group zero-based group ordinal
     * @return whether the group is a section footer
     */
    public final boolean isFooter(final int group) {
        return band(group) == Band.FOOTER;
    }

    /**
     * Checks whether sticky positioning is needed.
     *
     * @return whether any nonempty section pins its heading
     */
    public final boolean hasPinnedHeaders() {
        return mSections != null && mSections.mHasPinnedHeaders;
    }

    /**
     * Tests the role of a group in its section.
     *
     * @param group zero-based group ordinal
     * @return whether the group is a pinned section heading
     */
    public final boolean isPinnedHeader(final int group) {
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

    /**
     * Counts the adapter items represented by the index.
     *
     * @return total indexed item count, including headers and footers
     */
    public final int itemCount() {
        return mChapterItems[mChapterItems.length - 1];
    }

    /**
     * Counts full and partial groups across all chapter restarts.
     *
     * @return total number of occupied groups
     */
    public final int groupCount() {
        return mChapterGroups[mChapterGroups.length - 1];
    }

    /**
     * Measures logical breadth using only the occupied prefix of each template.
     *
     * @return maximum occupied cross-axis span in grid units
     */
    public final int breadth() {
        return mBreadth;
    }

    /**
     * Finds the group that contains an adapter position.
     *
     * @param position adapter position, clamped to the final item
     * @return containing group, or -1 for negative positions or an empty index
     */
    public final int groupForPosition(final int position) {
        if (position < 0 || itemCount() == 0) {
            return -1;
        }
        final int bounded = Math.min(position, itemCount() - 1);
        final int chapter = atOrBefore(mChapterItems, bounded);
        final int local = groupAt(template(chapter).mItems, bounded - mChapterItems[chapter]);
        return mChapterGroups[chapter] + local;
    }

    /**
     * Maps a group boundary to an adapter boundary.
     *
     * @param group group ordinal or the exclusive group count
     * @return first adapter position, or the item count at the end
     */
    public final int first(final int group) {
        if (group == groupCount()) {
            return itemCount();
        }
        final int chapter = atOrBefore(mChapterGroups, group);
        final long local = beforeGroup(template(chapter).mItems, group - mChapterGroups[chapter]);
        return mChapterItems[chapter] + (int) local;
    }

    /**
     * Clips the final group at its chapter boundary.
     *
     * @param group zero-based group ordinal
     * @return number of occupied tiles in the group
     */
    public final int count(final int group) {
        return first(group + 1) - first(group);
    }

    /**
     * Locates the repeated definition for a global group.
     *
     * @param group zero-based group ordinal
     * @return position of the group within its repeated template
     */
    public final int definitionIndex(final int group) {
        final int chapter = atOrBefore(mChapterGroups, group);
        return definitionIndex(chapter, group);
    }

    /**
     * Finds the template restart preceding or at a group.
     *
     * @param group zero-based group ordinal
     * @return chapter containing the group
     */
    protected final int chapterForGroup(final int group) {
        return atOrBefore(mChapterGroups, group);
    }

    /**
     * Resolves a definition without a second chapter search.
     *
     * @param chapter zero-based chapter ordinal
     * @param group zero-based group ordinal
     * @return position within the template for the known chapter
     */
    protected final int definitionIndex(final int chapter, final int group) {
        return (group - mChapterGroups[chapter]) % template(chapter).groupCount();
    }

    /**
     * Maps a group boundary to a logical row or column.
     *
     * @param group group ordinal or the exclusive group count
     * @return logical scroll-axis line at the group boundary
     */
    public final long line(final int group) {
        final int chapter = atOrBefore(mChapterGroups, group);
        if (group == groupCount()) {
            return mChapterLines[chapter];
        }
        final int local = group - mChapterGroups[chapter];
        return mChapterLines[chapter] + beforeGroup(template(chapter).mLines, local);
    }

    Pixels measureViewport(final int breadth, final int spacing, final float ratio) {
        return new Pixels(this, measureTemplates(breadth, spacing, ratio));
    }

    /**
     * Counts the ranges needed to describe the occupied content.
     *
     * @return nonempty section count, or the chapter count without sections
     */
    protected final int sectionCount() {
        return mSections == null ? mChapterItems.length - 1 : mSections.mFirstRuns.length - 1;
    }

    /**
     * Reuses matching snapshots across chapter and count changes.
     *
     * @param breadth cross-axis size in pixels
     * @param spacing gap between tiles in pixels
     * @param ratio scroll-axis stretch ratio
     * @return measurements in chapter template order
     */
    protected final MeasuredTemplate[] measureTemplates(
            final int breadth, final int spacing, final float ratio) {
        final MeasuredTemplate[] measured = new MeasuredTemplate[mTemplates.length];
        for (int i = 0; i < measured.length; i++) {
            measured[i] = mTemplates[i].measure(breadth, spacing, ratio);
        }
        return measured;
    }

    private static long beforeGroup(final long[] starts, final int group) {
        final int length = starts.length - 1;
        return (group / length) * starts[length] + starts[group % length];
    }

    /**
     * Finds a group by dividing out complete repetitions.
     *
     * @param starts group boundaries for one repetition, including its exclusive end
     * @param value position within the repeating sequence
     * @return containing group, or zero when the repetition has no length
     */
    public static int groupAt(final long[] starts, final long value) {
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

    public interface GroupShape<D> {
        int count(D definition);

        int bottom(D definition, int index);

        int right(D definition, int index);
    }

    public abstract static class TemplateIndex {
        final boolean mVertical;
        final long[] mItems;
        final long[] mLines;
        final int[][] mOccupiedLines;
        final int[][] mOccupiedBreadths;
        private volatile MeasuredTemplate mMeasured;

        protected <D> TemplateIndex(
                final boolean vertical, final D[] groups, final GroupShape<D> shape) {
            mVertical = vertical;
            mItems = new long[groups.length + 1];
            mLines = new long[groups.length + 1];
            mOccupiedLines = new int[groups.length][];
            mOccupiedBreadths = new int[groups.length][];
            int breadth = 0;
            for (int group = 0; group < groups.length; group++) {
                final D def = groups[group];
                final int count = shape.count(def);
                final int[] occupiedLines = new int[count];
                final int[] occupiedBreadths = new int[count];
                int lines = 0;
                for (int index = 0; index < count; index++) {
                    final int bottom = shape.bottom(def, index);
                    final int right = shape.right(def, index);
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

        protected abstract PatternIntervalKernel geometry(
                int group, int breadth, int spacing, float ratio);

        public final int firstGroupSize() {
            return mOccupiedLines[0].length;
        }

        int capacity() {
            return (int) Math.min(Integer.MAX_VALUE, mItems[mItems.length - 1]);
        }

        int groupCount() {
            return mOccupiedLines.length;
        }

        MeasuredTemplate measure(final int breadth, final int spacing, final float ratio) {
            final MeasuredTemplate cached = mMeasured;
            if (cached != null && cached.mGeometry[0].matches(breadth, spacing, ratio)) {
                return cached;
            }
            final PatternIntervalKernel[] geometries = new PatternIntervalKernel[groupCount()];
            for (int i = 0; i < geometries.length; i++) {
                geometries[i] = geometry(i, breadth, spacing, ratio);
            }
            final MeasuredTemplate result = new MeasuredTemplate(this, geometries, spacing);
            mMeasured = result;
            return result;
        }

        public final MeasuredTemplate measure(
                final PatternViewportEngine.Intervals[] geometries, final int spacing) {
            return new MeasuredTemplate(this, geometries.clone(), spacing);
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

    public static final class MeasuredTemplate {
        private final boolean mVertical;
        private final PatternIntervalKernel[] mGeometry;
        private final int mSpacing;
        private final long[] mStarts;

        MeasuredTemplate(
                final TemplateIndex template,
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
            final PatternIntervalKernel.MeasuredTile occupied = mGeometry[group].tile(tile);
            return mVertical ? occupied.mOccupiedHeight : occupied.mOccupiedWidth;
        }
    }

    /** A heading in the measured snapshot, in content coordinates along the scroll axis. */
    public static class HeaderBounds {
        public final int mGroup;
        public final int mPosition;
        public final long mNaturalStart;
        public final long mOccupiedEnd;
        public final int mExtent;

        protected HeaderBounds(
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

        /**
         * Computes the clamped placed leading coordinate for the given viewport leading edge.
         *
         * @param leading current viewport leading pixel in content coordinates
         * @return placed header start pixel in content coordinates
         */
        public final long placedStart(final long leading) {
            return Math.max(mNaturalStart, Math.min(leading, mOccupiedEnd - mExtent));
        }
    }

    /**
     * Creates a descriptor for all runs of one pinned section.
     *
     * @param group zero-based group ordinal
     * @param position adapter position of the heading
     * @param start natural leading edge in content pixels
     * @param end exclusive occupied end of the section
     * @param extent scroll-axis heading size in pixels
     * @return header descriptor for the host snapshot
     */
    protected HeaderBounds createHeader(
            final int group,
            final int position,
            final long start,
            final long end,
            final int extent) {
        return new PatternPinnedHeader(group, position, start, end, extent);
    }

    static final class Pixels extends PixelIndex<PatternSectionRange> {
        Pixels(final PatternChapterKernel index, final MeasuredTemplate[] measured) {
            super(index, measured, new PatternSectionRange[index.sectionCount()]);
        }

        @Override
        protected PatternSectionRange createRange(
                final int ordinal,
                final int position,
                final int count,
                final long start,
                final long end) {
            return new PatternSectionRange(position, count, start, end);
        }

        PatternIntervalKernel geometry(final int group) {
            return groupGeometry(group);
        }

        PatternPinnedHeader pinnedHeaderAt(final long leading) {
            return (PatternPinnedHeader) headerAt(leading);
        }
    }

    public abstract static class PixelIndex<R> {
        private static final HeaderBounds[] NO_HEADERS = new HeaderBounds[0];

        private final PatternChapterKernel mIndex;
        private final MeasuredTemplate[] mMeasured;
        private final long[] mChapterStarts;
        private final HeaderBounds[] mHeaders;
        private final R[] mRanges;

        protected PixelIndex(
                final PatternChapterKernel index,
                final MeasuredTemplate[] measured,
                final R[] ranges) {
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
            mRanges = ranges;
            mHeaders =
                    index.mSections != null && index.mSections.mHasPinnedHeaders
                            ? measureHeaders(index.mSections)
                            : NO_HEADERS;
        }

        private HeaderBounds[] measureHeaders(final Sections sections) {
            final HeaderBounds[] headers = new HeaderBounds[mChapterStarts.length - 1];
            for (int section = 0; section < sectionCount(); section++) {
                final int first = firstRun(section);
                if (sections.mBands[first] != Band.PINNED) {
                    continue;
                }
                final HeaderBounds header =
                        mIndex.createHeader(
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

        protected final PatternIntervalKernel groupGeometry(final int group) {
            final int chapter = atOrBefore(mIndex.mChapterGroups, group);
            return measured(chapter).mGeometry[mIndex.definitionIndex(chapter, group)];
        }

        public final long start(final int group) {
            final int chapter = atOrBefore(mIndex.mChapterGroups, group);
            if (group == mIndex.groupCount()) {
                return mChapterStarts[chapter];
            }
            final int local = group - mIndex.mChapterGroups[chapter];
            return mChapterStarts[chapter] + beforeGroup(measured(chapter).mStarts, local);
        }

        public final long scrollForTile(
                final int position, final int edgeFromPadding, final int viewportExtent) {
            if (mIndex.itemCount() == 0) {
                return 0L;
            }
            final int bounded = Math.max(0, Math.min(position, mIndex.itemCount() - 1));
            final int group = mIndex.groupForPosition(bounded);
            final int tile = bounded - mIndex.first(group);
            final long tileStart = start(group) + groupGeometry(group).tile(tile).mStart;
            final long content = start(mIndex.groupCount()) - mMeasured[0].mSpacing;
            final long maximum = Math.max(0L, content - Math.max(0, viewportExtent));
            return Math.max(0L, Math.min(maximum, tileStart - edgeFromPadding));
        }

        protected final HeaderBounds headerAt(final long leading) {
            if (mHeaders.length == 0 || leading < 0L) {
                return null;
            }
            final int run = atOrBefore(mChapterStarts, leading);
            if (run >= mHeaders.length) {
                return null;
            }
            final HeaderBounds header = mHeaders[run];
            return header != null && leading < header.mOccupiedEnd ? header : null;
        }

        public final int sectionCount() {
            return mRanges.length;
        }

        public final int firstSectionIntersecting(final long start, final long end) {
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

        protected abstract R createRange(
                int ordinal, int position, int count, long start, long end);

        public final R section(final int ordinal) {
            final R cached = mRanges[ordinal];
            if (cached != null) {
                return cached;
            }
            final int first = firstRun(ordinal);
            final int position = mIndex.mChapterItems[first];
            final int count = mIndex.mChapterItems[firstRun(ordinal + 1)] - position;
            final R range =
                    createRange(
                            ordinal, position, count, mChapterStarts[first], occupiedEnd(ordinal));
            mRanges[ordinal] = range;
            return range;
        }

        public final int groupForPixel(final long pixel) {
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
