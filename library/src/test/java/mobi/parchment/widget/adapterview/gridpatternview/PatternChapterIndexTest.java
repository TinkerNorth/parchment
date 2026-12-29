// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import mobi.parchment.engine.PatternViewportEngine;
import org.junit.Test;

public final class PatternChapterIndexTest {
    private static final int BREADTH = 244;
    private static final int GAP = 2;

    @Test
    public void recyclerView310CanStillResolveItsTileAndHeaderReturnTypes()
            throws ReflectiveOperationException {
        final Class<?> tile = Class.forName(PatternGeometry.class.getName() + "$Tile");
        final Class<?> heading =
                Class.forName(PatternChapterIndex.class.getName() + "$PinnedHeader");
        assertThat(PatternGeometry.class.getDeclaredMethod("tile", int.class).getReturnType())
                .isEqualTo(tile);
        assertThat(
                        PatternChapterIndex.Pixels.class
                                .getDeclaredMethod("pinnedHeaderAt", long.class)
                                .getReturnType())
                .isEqualTo(heading);
    }

    @Test
    public void sharedIntervalIndexUsesTheMeasuredTileSnapshotAndCropsPartialGroups() {
        final List<GridPatternGroupDefinition> definitions = templates(true);
        final PatternViewportEngine.Intervals geometry = geometries(definitions, BREADTH, GAP)[0];
        final BitSet visible = new BitSet();
        geometry.intersecting(82L, 162L, 2, visible);
        assertThat(visible.cardinality()).isOne();
        assertThat(visible.get(0)).isTrue();
        geometry.intersecting(82L, 162L, 3, visible);
        assertThat(visible.cardinality()).isEqualTo(2);
        assertThat(visible.get(2)).isTrue();
    }

    @Test
    public void sharedChapterIndexRetainsTheOriginalMeasuredGroupAfterAnArrayEdit() {
        final List<GridPatternGroupDefinition> definitions = templates(false);
        final PatternChapterIndex.Template template =
                new PatternChapterIndex.Template(false, definitions);
        final PatternChapterIndex index = new PatternChapterIndex(template, new int[] {4}, 8);
        final PatternViewportEngine.Chapters chapters = index;
        final int firstGroupAfterRestart = chapters.groupForPosition(4);
        assertThat(firstGroupAfterRestart).isEqualTo(2);
        final PatternGeometry[] measured = geometries(definitions, BREADTH, GAP);
        final PatternGeometry original = measured[0];
        final PatternChapterIndex.Pixels pixels = index.measure(template.measure(measured, GAP));
        measured[0] = measured[1];
        assertThat(pixels.geometry(firstGroupAfterRestart)).isSameAs(original);
        assertThat(pixels.groupForPixel(245L)).isOne();
        assertThat(pixels.groupForPixel(246L)).isEqualTo(2);
    }

    @Test
    public void severalChaptersCropPartialGroupsAndRestartTheFirstDefinitionOnBothAxes() {
        verifyChapters(true);
        verifyChapters(false);
    }

    private static void verifyChapters(final boolean vertical) {
        final List<GridPatternGroupDefinition> templates = templates(vertical);
        final int[] starts = {4, 5, 10, 14, 100};
        final PatternChapterIndex.Template template =
                new PatternChapterIndex.Template(vertical, templates);
        final PatternChapterIndex index = new PatternChapterIndex(template, starts, 14);
        final PatternChapterIndex.Pixels pixels =
                index.measure(template.measure(geometries(templates, BREADTH, GAP), GAP));
        final int[] first = {0, 3, 4, 5, 8, 10, 13, 14};
        final int[] lines = {0, 2, 3, 5, 7, 10, 12, 13};
        final int[] definitions = {0, 1, 0, 0, 1, 0, 1};
        assertThat(index.groupCount()).isEqualTo(definitions.length);
        assertThat(index.breadth()).isEqualTo(3);
        for (int group = 0; group < first.length; group++) {
            assertThat(index.first(group)).isEqualTo(first[group]);
            assertThat(index.line(group)).isEqualTo(lines[group]);
            assertThat(pixels.start(group)).isEqualTo(82L * lines[group]);
        }
        for (int group = 0; group < index.groupCount(); group++) {
            assertThat(index.definitionIndex(group)).isEqualTo(definitions[group]);
            assertThat(index.count(group)).isEqualTo(first[group + 1] - first[group]);
            for (int item = first[group]; item < first[group + 1]; item++) {
                assertThat(index.groupForPosition(item)).isEqualTo(group);
            }
            assertThat(pixels.groupForPixel(pixels.start(group))).isEqualTo(group);
            assertThat(pixels.groupForPixel(pixels.start(group + 1) - 1)).isEqualTo(group);
        }
        assertThat(pixels.groupForPixel(Long.MIN_VALUE)).isZero();
        assertThat(pixels.groupForPixel(Long.MAX_VALUE)).isEqualTo(index.groupCount() - 1);
        final PatternChapterIndex.Pixels narrower =
                index.measure(template.measure(geometries(templates, 122, 1), 1));
        assertThat(narrower.start(7)).isEqualTo(13L * 41);
        assertThat(pixels.start(7)).isEqualTo(13L * 82);
    }

    @Test
    public void emptyDataAndDormantStartsOnlyExposeOccupiedBreadth() {
        final List<GridPatternGroupDefinition> templates = templates(true);
        final int[] dormant = {2, 20};
        final PatternChapterIndex.Template template =
                new PatternChapterIndex.Template(true, templates);
        final PatternChapterIndex empty = new PatternChapterIndex(template, dormant, 0);
        assertThat(empty.itemCount()).isZero();
        assertThat(empty.groupCount()).isZero();
        assertThat(empty.breadth()).isZero();
        assertThat(empty.first(0)).isZero();
        assertThat(empty.line(0)).isZero();
        final PatternChapterIndex.Pixels pixels =
                empty.measure(template.measure(geometries(templates, 0, 0), 0));
        assertThat(pixels.start(0)).isZero();
        assertThat(pixels.groupForPixel(0)).isEqualTo(-1);
        final PatternChapterIndex one = new PatternChapterIndex(template, dormant, 1);
        assertThat(one.breadth()).isEqualTo(2);
        final PatternChapterIndex populated = new PatternChapterIndex(template, dormant, 3);
        assertThat(populated.breadth()).isEqualTo(3);
        assertThat(populated.first(1)).isEqualTo(2);
    }

    @Test
    public void indexedSeeksMatchWalkingSparseOverlappingGroupsAndUnequalChapters() {
        final GridPatternGroupDefinition sparse =
                new GridPatternGroupDefinition(
                        true,
                        Arrays.asList(
                                new GridPatternItemDefinition(4, 0, 2, 2),
                                new GridPatternItemDefinition(0, 4, 1, 1),
                                new GridPatternItemDefinition(7, 2, 1, 1)));
        final List<GridPatternGroupDefinition> patterns =
                Arrays.asList(sparse, templates(true).get(1));
        final PatternGeometry[] geometries = geometries(patterns, 73, 3);
        final PatternChapterIndex.Template templateIndex =
                new PatternChapterIndex.Template(true, patterns);
        final PatternChapterIndex.MeasuredTemplate measured = templateIndex.measure(geometries, 3);
        final Random random = new Random(1603);
        for (int run = 0; run < 64; run++) {
            final int count = 1 + random.nextInt(90);
            final int[] candidates = new int[count];
            int boundaries = 0;
            for (int position = 1; position < count; position++) {
                if (random.nextInt(7) == 0) candidates[boundaries++] = position;
            }
            final int[] starts = Arrays.copyOf(candidates, boundaries);
            final PatternChapterIndex index = new PatternChapterIndex(templateIndex, starts, count);
            final PatternChapterIndex.Pixels pixels = index.measure(measured);
            int group = 0;
            long line = 0;
            long pixel = 0;
            int position = 0;
            for (int chapter = 0; chapter <= starts.length; chapter++) {
                final int end = chapter == starts.length ? count : starts[chapter];
                int template = 0;
                while (position < end) {
                    final GridPatternGroupDefinition definition = patterns.get(template);
                    final int present = Math.min(end - position, definition.getNumberOfItems());
                    assertThat(index.first(group)).isEqualTo(position);
                    assertThat(index.count(group)).isEqualTo(present);
                    assertThat(index.line(group)).isEqualTo(line);
                    assertThat(pixels.start(group)).isEqualTo(pixel);
                    int lineExtent = 0;
                    int pixelExtent = 0;
                    for (int tile = 0; tile < present; tile++) {
                        final GridPatternItemDefinition item = definition.itemAt(tile);
                        lineExtent = Math.max(lineExtent, item.getTop() + item.getHeight());
                        pixelExtent = Math.max(pixelExtent, geometries[template].tile(tile).mEnd);
                        assertThat(index.groupForPosition(position + tile)).isEqualTo(group);
                    }
                    assertThat(pixels.groupForPixel(pixel + pixelExtent / 2)).isEqualTo(group);
                    position += present;
                    line += lineExtent;
                    pixel += pixelExtent + 3;
                    group++;
                    template = (template + 1) % patterns.size();
                }
            }
            assertThat(index.groupCount()).isEqualTo(group);
            assertThat(index.line(group)).isEqualTo(line);
            assertThat(pixels.start(group)).isEqualTo(pixel);
        }
    }

    @Test
    public void maximumAdapterCountUsesLongPixelAndLogicalCoordinates() {
        final GridPatternItemDefinition tall = new GridPatternItemDefinition(0, 0, 20, 1);
        final GridPatternGroupDefinition definition =
                new GridPatternGroupDefinition(true, Collections.singletonList(tall));
        final List<GridPatternGroupDefinition> templates = Collections.singletonList(definition);
        final int[] starts = {1, 321, Integer.MAX_VALUE - 1, Integer.MAX_VALUE};
        final PatternChapterIndex.Template template =
                new PatternChapterIndex.Template(true, templates);
        final PatternChapterIndex index =
                new PatternChapterIndex(template, starts, Integer.MAX_VALUE);
        final PatternChapterIndex.Pixels pixels =
                index.measure(template.measure(geometries(templates, 8, 0), 0));
        assertThat(index.groupCount()).isEqualTo(Integer.MAX_VALUE);
        assertThat(index.first(Integer.MAX_VALUE)).isEqualTo(Integer.MAX_VALUE);
        assertThat(index.line(Integer.MAX_VALUE)).isEqualTo(20L * Integer.MAX_VALUE);
        assertThat(pixels.start(Integer.MAX_VALUE)).isEqualTo(160L * Integer.MAX_VALUE);
        final int last = Integer.MAX_VALUE - 1;
        assertThat(index.groupForPosition(last)).isEqualTo(last);
        assertThat(index.count(last)).isOne();
        assertThat(pixels.groupForPixel(160L * last)).isEqualTo(last);
    }

    @Test
    public void countAndBoundaryEditsReuseOneMeasuredTemplateAfterTheHostResizes() {
        final List<GridPatternGroupDefinition> definitions = templates(true);
        final PatternChapterIndex.Template template =
                new PatternChapterIndex.Template(true, definitions);
        final PatternGeometry[] geometries = geometries(definitions, BREADTH, GAP);
        final PatternChapterIndex.MeasuredTemplate original = template.measure(geometries, GAP);
        final PatternChapterIndex before = new PatternChapterIndex(template, new int[] {4}, 6);
        assertThat(before.measure(original).start(2)).isEqualTo(246);
        final PatternGeometry[] smaller = geometries(definitions, 122, 1);
        System.arraycopy(smaller, 0, geometries, 0, geometries.length);
        final PatternChapterIndex after = new PatternChapterIndex(template, new int[] {5}, 7);
        assertThat(after.measure(original).start(2)).isEqualTo(410);
        assertThat(after.measure(template.measure(geometries, 1)).start(2)).isEqualTo(205);
    }

    @Test
    public void callerMayIncludeZeroAndReuseItsArray() {
        final int[] starts = {0, 4, 10};
        final int[] owned = PatternChapterIndex.copyStarts(starts);
        starts[1] = 8;
        assertThat(owned).containsExactly(4, 10);
        final int[] withoutZero = PatternChapterIndex.copyStarts(owned);
        owned[0] = 3;
        assertThat(withoutZero).containsExactly(4, 10);
        assertThat(PatternChapterIndex.copyStarts(0)).isEmpty();
        assertThat(PatternChapterIndex.copyStarts()).isEmpty();
    }

    @Test(expected = IllegalArgumentException.class)
    public void negativePositionIsRejected() {
        PatternChapterIndex.copyStarts(-1, 4);
    }

    @Test(expected = IllegalArgumentException.class)
    public void repeatedImplicitStartIsRejected() {
        PatternChapterIndex.copyStarts(0, 0);
    }

    @Test(expected = IllegalArgumentException.class)
    public void repeatedChapterIsRejected() {
        PatternChapterIndex.copyStarts(4, 4);
    }

    @Test(expected = IllegalArgumentException.class)
    public void descendingStartsAreRejected() {
        PatternChapterIndex.copyStarts(4, 1);
    }

    private static List<GridPatternGroupDefinition> templates(final boolean vertical) {
        final GridPatternGroupDefinition hero =
                new GridPatternGroupDefinition(
                        vertical,
                        Arrays.asList(
                                tile(vertical, 0, 0, 2, 2),
                                tile(vertical, 0, 2, 1, 1),
                                tile(vertical, 1, 2, 1, 1)));
        final GridPatternGroupDefinition bands =
                new GridPatternGroupDefinition(
                        vertical,
                        Arrays.asList(tile(vertical, 0, 0, 1, 3), tile(vertical, 1, 0, 2, 3)));
        return Arrays.asList(hero, bands);
    }

    private static GridPatternItemDefinition tile(
            final boolean vertical,
            final int line,
            final int lane,
            final int lines,
            final int lanes) {
        return vertical
                ? new GridPatternItemDefinition(line, lane, lines, lanes)
                : new GridPatternItemDefinition(lane, line, lanes, lines);
    }

    private static PatternGeometry[] geometries(
            final List<GridPatternGroupDefinition> templates,
            final int breadth,
            final int spacing) {
        final PatternGeometry[] geometries = new PatternGeometry[templates.size()];
        for (int index = 0; index < geometries.length; index++) {
            geometries[index] = templates.get(index).geometry(breadth, spacing, 1f);
        }
        return geometries;
    }
}
