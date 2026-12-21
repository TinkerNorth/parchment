// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import org.junit.Test;

public final class PatternViewportContractTest {
    private static final int BREADTH = 107;
    private static final int SPACING = 3;
    private static final float RATIO = 1.5f;
    private static final int VIEWPORT = 57;

    @Test
    public void verticalChaptersAndSectionsShareTileEdgesAndScrollLimits() {
        verify(true);
    }

    @Test
    public void horizontalChaptersAndSectionsShareTileEdgesAndScrollLimits() {
        verify(false);
    }

    private static void verify(final boolean vertical) {
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(
                        vertical,
                        Arrays.asList(
                                tile(vertical, 1, 2, 1, 1),
                                tile(vertical, 0, 0, 2, 2),
                                tile(vertical, 0, 2, 1, 1),
                                tile(vertical, 3, 0, 1, 3)));
        final PatternChapterIndex.Template template =
                new PatternChapterIndex.Template(vertical, Collections.singletonList(group));
        final PatternChapterIndex chapters = new PatternChapterIndex(template, new int[] {3}, 9);
        final SectionLayout mosaic = SectionLayout.mosaic(group);
        final SectionLayout[] layouts = {mosaic, mosaic};
        final PatternChapterIndex sections =
                PatternChapterIndex.sections(template, new int[] {3, 6}, layouts);
        verifyViewport(chapters, vertical);
        verifyViewport(sections, vertical);
    }

    private static GridPatternItemDefinition tile(
            final boolean vertical,
            final int line,
            final int lane,
            final int length,
            final int span) {
        return vertical
                ? new GridPatternItemDefinition(line, lane, length, span)
                : new GridPatternItemDefinition(lane, line, span, length);
    }

    private static void verifyViewport(final PatternChapterIndex index, final boolean vertical) {
        final PatternChapterIndex.Pixels pixels = index.measure(BREADTH, SPACING, RATIO);
        assertThat(index.groupCount()).isEqualTo(3);
        assertThat(index.first(1)).isEqualTo(3);
        assertThat(index.first(2)).isEqualTo(7);
        assertThat(pixels.start(0)).isZero();
        assertThat(pixels.start(1)).isEqualTo(104);
        assertThat(pixels.start(2)).isEqualTo(312);
        assertThat(pixels.start(3)).isEqualTo(416);
        final PatternGeometry first = pixels.geometry(0);
        final PatternGeometry full = pixels.geometry(1);
        assertBounds(first.tile(0), vertical, 72, 52, 105, 101);
        assertBounds(first.tile(1), vertical, 0, 0, 69, 101);
        assertBounds(first.tile(2), vertical, 72, 0, 105, 49);
        assertBounds(full.tile(3), vertical, 0, 156, 105, 205);
        verifyChapterBoundary(index, pixels);
        verifyScrollLimits(index, pixels);
    }

    private static void verifyChapterBoundary(
            final PatternChapterIndex index, final PatternChapterIndex.Pixels pixels) {
        final PatternGeometry first = pixels.geometry(0);
        final PatternGeometry full = pixels.geometry(1);
        final long offset = pixels.scrollForTile(3, 56, VIEWPORT);
        assertThat(offset).isEqualTo(100);
        assertThat(pixels.groupForPixel(offset)).isZero();
        assertThat(pixels.groupForPixel(offset + VIEWPORT - 1)).isOne();
        final BitSet visible = new BitSet();
        first.intersecting(offset, offset + VIEWPORT, index.count(0), visible);
        assertThat(visible.stream().toArray()).containsExactly(0, 1);
        final long next = offset - pixels.start(1);
        full.intersecting(next, next + VIEWPORT, index.count(1), visible);
        assertThat(visible.stream().toArray()).containsExactly(0, 1, 2);
        first.intersecting(101, 104, index.count(0), visible);
        assertThat(visible.isEmpty()).isTrue();
        full.intersecting(-3, 0, index.count(1), visible);
        assertThat(visible.isEmpty()).isTrue();
    }

    private static void verifyScrollLimits(
            final PatternChapterIndex index, final PatternChapterIndex.Pixels pixels) {
        assertThat(pixels.scrollForTile(1, 8, VIEWPORT)).isZero();
        assertThat(pixels.scrollForTile(3, -1, VIEWPORT)).isEqualTo(157);
        final long end = pixels.scrollForTile(7, 0, VIEWPORT);
        assertThat(end).isEqualTo(356);
        final long tail = end - pixels.start(2);
        final BitSet visible = new BitSet();
        final PatternGeometry last = pixels.geometry(2);
        last.intersecting(tail, tail + VIEWPORT, index.count(2), visible);
        assertThat(visible.stream().toArray()).containsExactly(0, 1);
    }

    private static void assertBounds(
            final PatternGeometry.Tile tile,
            final boolean vertical,
            final int across,
            final int start,
            final int far,
            final int end) {
        final int right = tile.mLeft + tile.mWidth;
        final int bottom = tile.mTop + tile.mHeight;
        assertThat(tile.mLeft).isEqualTo(vertical ? across : start);
        assertThat(tile.mTop).isEqualTo(vertical ? start : across);
        assertThat(right).isEqualTo(vertical ? far : end);
        assertThat(bottom).isEqualTo(vertical ? end : far);
    }
}
