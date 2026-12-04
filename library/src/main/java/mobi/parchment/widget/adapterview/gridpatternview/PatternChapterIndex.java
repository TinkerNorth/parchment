// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import java.util.Arrays;
import java.util.List;

/** Group boundaries for one template period and the occupied prefix of each chapter. */
final class PatternChapterIndex {
    private final Template mTemplate;
    private final int[] mChapterItems;
    private final int[] mChapterGroups;
    private final long[] mChapterLines;
    private final int mBreadth;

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
        mTemplate = template;
        mChapterItems = chapterItems(starts, itemCount);
        mChapterGroups = new int[mChapterItems.length];
        mChapterLines = new long[mChapterItems.length];
        int longestChapter = 0;
        for (int chapter = 1; chapter < mChapterItems.length; chapter++) {
            final int length = mChapterItems[chapter] - mChapterItems[chapter - 1];
            longestChapter = Math.max(longestChapter, length);
        }
        mBreadth = template.breadth(longestChapter);
        for (int chapter = 0; chapter < mChapterItems.length - 1; chapter++) {
            final int lastItem = mChapterItems[chapter + 1] - mChapterItems[chapter] - 1;
            final int lastGroup = groupAt(mTemplate.mItems, lastItem);
            final int lastTile = lastItem - (int) beforeGroup(mTemplate.mItems, lastGroup);
            final int definition = lastGroup % mTemplate.mOccupiedLines.length;
            mChapterGroups[chapter + 1] = mChapterGroups[chapter] + lastGroup + 1;
            mChapterLines[chapter + 1] =
                    mChapterLines[chapter]
                            + beforeGroup(mTemplate.mLines, lastGroup)
                            + mTemplate.mOccupiedLines[definition][lastTile];
        }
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
        final int local = groupAt(mTemplate.mItems, bounded - mChapterItems[chapter]);
        return mChapterGroups[chapter] + local;
    }

    int first(final int group) {
        if (group == groupCount()) return itemCount();
        final int chapter = atOrBefore(mChapterGroups, group);
        final long local = beforeGroup(mTemplate.mItems, group - mChapterGroups[chapter]);
        return mChapterItems[chapter] + (int) local;
    }

    int count(final int group) {
        return first(group + 1) - first(group);
    }

    int definitionIndex(final int group) {
        final int chapter = atOrBefore(mChapterGroups, group);
        return (group - mChapterGroups[chapter]) % mTemplate.mOccupiedLines.length;
    }

    long line(final int group) {
        return coordinate(mChapterLines, mTemplate.mLines, group);
    }

    private long coordinate(final long[] chapters, final long[] template, final int group) {
        final int chapter = atOrBefore(mChapterGroups, group);
        return chapters[chapter] + beforeGroup(template, group - mChapterGroups[chapter]);
    }

    private static long beforeGroup(final long[] starts, final int group) {
        final int length = starts.length - 1;
        return group / length * starts[length] + starts[group % length];
    }

    private static int groupAt(final long[] starts, final long value) {
        final int length = starts.length - 1;
        final long period = starts[length];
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
        private final long[] mItems;
        private final long[] mLines;
        private final int[][] mOccupiedLines;
        private final int[][] mOccupiedBreadths;

        Template(final boolean vertical, final List<GridPatternGroupDefinition> definitions) {
            mVertical = vertical;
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
        return new Pixels(this, template);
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
        private final long[] mTemplateStarts;
        private final long[] mChapterStarts;

        private Pixels(final PatternChapterIndex index, final MeasuredTemplate template) {
            mIndex = index;
            mTemplateStarts = template.mStarts;
            mChapterStarts = new long[index.mChapterGroups.length];
            for (int chapter = 0; chapter < mChapterStarts.length - 1; chapter++) {
                final int localLast =
                        index.mChapterGroups[chapter + 1] - index.mChapterGroups[chapter] - 1;
                final int definition = localLast % template.mGeometry.length;
                final int length = index.mChapterItems[chapter + 1] - index.mChapterItems[chapter];
                final int lastTile =
                        length - (int) beforeGroup(index.mTemplate.mItems, localLast) - 1;
                final int extent = template.extent(definition, lastTile);
                mChapterStarts[chapter + 1] =
                        mChapterStarts[chapter]
                                + beforeGroup(mTemplateStarts, localLast)
                                + extent
                                + template.mSpacing;
            }
        }

        long start(final int group) {
            return mIndex.coordinate(mChapterStarts, mTemplateStarts, group);
        }

        int groupForPixel(final long pixel) {
            final int last = mIndex.groupCount() - 1;
            if (last < 0 || pixel >= start(last)) return last;
            if (pixel < 0) return 0;
            final int chapter = atOrBefore(mChapterStarts, pixel);
            final int local = groupAt(mTemplateStarts, pixel - mChapterStarts[chapter]);
            return mIndex.mChapterGroups[chapter] + local;
        }
    }
}
