// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Random;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternGeometryTest {

    @Test
    public void bruteForceOracleFuzzMatchesIntersectingAndViewportBoundsAcrossRandomizedPatterns() {
        final Random random = new Random(131071L);
        final int[] fixedCounts = {0, 1, 2, 3, 4, 5, 7, 8, 15, 16, 31, 32, 63, 64};
        final int totalPatterns = 550;
        final BitSet actual = new BitSet();
        final BitSet expected = new BitSet();
        final BitSet probe = new BitSet();
        final RecordingGroup group = new RecordingGroup(0);

        for (int pattern = 0; pattern < totalPatterns; pattern++) {
            final int count =
                    pattern < fixedCounts.length
                            ? fixedCounts[pattern]
                            : pickFuzzTileCount(random, pattern);
            final int[] starts = new int[count];
            final int[] ends = new int[count];
            final boolean allPositive = populateRandomPattern(random, pattern % 6, starts, ends);
            final PatternGeometry geometry = new PatternGeometry(starts, ends);

            assertThat(geometry.treeDepth()).isLessThanOrEqualTo(maxAllowedDepth(count));

            for (int query = 0; query < 8; query++) {
                final long qStart = pickQueryCoordinate(random, starts, ends);
                final long qEnd = pickQueryEnd(random, qStart);
                final int limit = pickLimit(random, count, query);

                actual.set(0, Math.max(1, count));
                geometry.intersecting(qStart, qEnd, limit, actual);
                bruteForceIntersecting(starts, ends, qStart, qEnd, limit, expected);
                assertThat(actual).isEqualTo(expected);
            }

            for (int query = 0; query < 8; query++) {
                final int start = pickViewportStart(random, starts, ends, query);
                final int viewportEnd = pickViewportEnd(random, query);
                final int limit = pickLimit(random, count, query);
                final int selected = query - 2;
                group.virtualize(0, limit);

                geometry.visibleTiles(group, start, viewportEnd, selected, actual);
                bruteForceVisible(starts, ends, start, viewportEnd, limit, expected);
                assertThat(actual).isEqualTo(expected);

                final int minStart = group.mRecordedMinimumStart;
                final int maxStart = group.mRecordedMaximumStart;
                assertThat(minStart).isLessThanOrEqualTo(start);
                assertThat(maxStart).isGreaterThanOrEqualTo(start);
                assertThat(group.retainsVisibleTiles(geometry, start, viewportEnd, selected))
                        .isTrue();
                assertThat(group.retainsVisibleTiles(geometry, minStart, viewportEnd, selected))
                        .isTrue();
                assertThat(group.retainsVisibleTiles(geometry, maxStart, viewportEnd, selected))
                        .isTrue();
                assertThat(group.retainsStartInDirection(geometry, viewportEnd, minStart, true))
                        .isTrue();
                final boolean retainedForward =
                        group.retainsStartInDirection(
                                geometry, viewportEnd, (long) minStart - 1L, true);
                assertThat(retainedForward).isFalse();
                assertThat(group.retainsStartInDirection(geometry, viewportEnd, maxStart, false))
                        .isTrue();
                final boolean retainedBackward =
                        group.retainsStartInDirection(
                                geometry, viewportEnd, (long) maxStart + 1L, false);
                assertThat(retainedBackward).isFalse();

                bruteForceVisible(starts, ends, minStart, viewportEnd, limit, probe);
                assertThat(probe).isEqualTo(expected);
                bruteForceVisible(starts, ends, maxStart, viewportEnd, limit, probe);
                assertThat(probe).isEqualTo(expected);
                final int midStart = (int) (((long) minStart + maxStart) / 2L);
                bruteForceVisible(starts, ends, midStart, viewportEnd, limit, probe);
                assertThat(probe).isEqualTo(expected);

                if (limit == count && viewportEnd > 0 && (allPositive || viewportEnd >= 2)) {
                    if (minStart > Integer.MIN_VALUE) {
                        bruteForceVisible(starts, ends, minStart - 1, viewportEnd, limit, probe);
                        assertThat(probe).isNotEqualTo(expected);
                    }
                    if (maxStart < Integer.MAX_VALUE) {
                        bruteForceVisible(starts, ends, maxStart + 1, viewportEnd, limit, probe);
                        assertThat(probe).isNotEqualTo(expected);
                    }
                }
            }
        }
    }

    @Test
    public void spanningHeroTilesMaintainLogarithmicQueryVisitsOn8192TilePattern() {
        final int smallTiles = 8_192;
        final int heroTiles = 4;
        final int total = smallTiles + heroTiles;
        final int[] starts = new int[total];
        final int[] ends = new int[total];
        for (int index = 0; index < heroTiles; index++) {
            starts[index] = 0;
            ends[index] = 1_000_000;
        }
        for (int index = 0; index < smallTiles; index++) {
            final int start = index * 120;
            starts[heroTiles + index] = start;
            ends[heroTiles + index] = start + 120;
        }

        final PatternGeometry geometry = new PatternGeometry(starts, ends);
        assertThat(geometry.treeDepth()).isLessThanOrEqualTo(maxAllowedDepth(total));

        final BitSet actual = new BitSet();
        final BitSet expected = new BitSet();
        geometry.intersecting(900_000L, 900_500L, total, actual);
        bruteForceIntersecting(starts, ends, 900_000L, 900_500L, total, expected);
        assertThat(actual).isEqualTo(expected);
        for (int hero = 0; hero < heroTiles; hero++) {
            assertThat(actual.get(hero)).isTrue();
        }
        assertThat(actual.cardinality()).isEqualTo(heroTiles + 5);

        final int visits = geometry.countQueryVisits(900_000L, 900_500L);
        assertThat(visits).isLessThan(128);
        assertThat(geometry.countQueryVisits(0L, 500L)).isLessThan(128);
        assertThat(geometry.countQueryVisits(500_000L, 500_500L)).isLessThan(128);
        assertThat(geometry.countQueryVisits(1_000_000L, 1_000_500L)).isLessThanOrEqualTo(1);
    }

    @Test
    public void tenThousandTileHeroAndSharedEdgePatternsStaySublinear() {
        final int total = 10_000;
        final int[] starts = new int[total];
        final int[] ends = new int[total];
        starts[0] = 0;
        ends[0] = 100_000;
        for (int index = 1; index < total; index++) {
            starts[index] = index * 10;
            ends[index] = starts[index] + 10;
        }
        final PatternGeometry heroGeometry = new PatternGeometry(starts, ends);
        final BitSet actual = new BitSet();
        final BitSet expected = new BitSet();
        heroGeometry.intersecting(90_000L, 90_050L, total, actual);
        bruteForceIntersecting(starts, ends, 90_000L, 90_050L, total, expected);
        assertThat(actual).isEqualTo(expected);
        assertThat(heroGeometry.countQueryVisits(90_000L, 90_050L)).isLessThan(128);
        assertThat(heroGeometry.treeDepth()).isLessThanOrEqualTo(maxAllowedDepth(total));

        final int fanCount = 8_192;
        final int[] sharedStarts = new int[fanCount];
        final int[] sharedStartEnds = new int[fanCount];
        final int[] sharedEndStarts = new int[fanCount];
        final int[] sharedEnds = new int[fanCount];
        for (int index = 0; index < fanCount; index++) {
            sharedStarts[index] = 0;
            sharedStartEnds[index] = index + 1;
            sharedEndStarts[index] = index;
            sharedEnds[index] = fanCount;
        }
        final PatternGeometry sharedStartGeometry =
                new PatternGeometry(sharedStarts, sharedStartEnds);
        sharedStartGeometry.intersecting(fanCount - 4L, fanCount, fanCount, actual);
        bruteForceIntersecting(
                sharedStarts, sharedStartEnds, fanCount - 4L, fanCount, fanCount, expected);
        assertThat(actual).isEqualTo(expected);
        assertThat(actual.cardinality()).isEqualTo(4);
        assertThat(sharedStartGeometry.countQueryVisits(fanCount - 4L, fanCount)).isLessThan(64);

        final PatternGeometry sharedEndGeometry = new PatternGeometry(sharedEndStarts, sharedEnds);
        sharedEndGeometry.intersecting(0L, 4L, fanCount, actual);
        bruteForceIntersecting(sharedEndStarts, sharedEnds, 0L, 4L, fanCount, expected);
        assertThat(actual).isEqualTo(expected);
        assertThat(actual.cardinality()).isEqualTo(4);
        assertThat(sharedEndGeometry.countQueryVisits(0L, 4L)).isLessThan(64);
    }

    @Test
    public void emptyAndSingleTileGeometriesHandleAllBoundaryConditions() {
        final PatternGeometry empty = new PatternGeometry(new int[0], new int[0]);
        final BitSet visible = new BitSet();
        visible.set(3);
        empty.intersecting(0L, 100L, 10, visible);
        assertThat(visible.isEmpty()).isTrue();
        assertThat(empty.countQueryVisits(0L, 100L)).isZero();
        assertThat(empty.treeDepth()).isZero();

        final RecordingGroup group = new RecordingGroup(0);
        visible.set(2);
        empty.visibleTiles(group, 15, 200, -1, visible);
        assertThat(visible.isEmpty()).isTrue();
        assertThat(group.mRecordedMinimumStart).isEqualTo(Integer.MIN_VALUE);
        assertThat(group.mRecordedMaximumStart).isEqualTo(Integer.MAX_VALUE);

        final PatternGeometry single = new PatternGeometry(new int[] {100}, new int[] {200});
        assertThat(single.treeDepth()).isOne();
        single.intersecting(0L, 100L, 1, visible);
        assertThat(visible.isEmpty()).isTrue();
        single.intersecting(200L, 300L, 1, visible);
        assertThat(visible.isEmpty()).isTrue();
        single.intersecting(150L, 150L, 1, visible);
        assertThat(visible.isEmpty()).isTrue();
        single.intersecting(160L, 140L, 1, visible);
        assertThat(visible.isEmpty()).isTrue();
        single.intersecting(99L, 101L, 1, visible);
        assertThat(visible.get(0)).isTrue();
        single.intersecting(199L, 201L, 1, visible);
        assertThat(visible.get(0)).isTrue();
        single.intersecting(120L, 180L, 0, visible);
        assertThat(visible.isEmpty()).isTrue();

        group.virtualize(0, 1);
        single.visibleTiles(group, 0, 50, -1, visible);
        assertThat(visible.isEmpty()).isTrue();
        assertThat(group.mRecordedMinimumStart).isEqualTo(-50);
        assertThat(group.mRecordedMaximumStart).isEqualTo(Integer.MAX_VALUE);

        single.visibleTiles(group, -120, 50, -1, visible);
        assertThat(visible.get(0)).isTrue();
        assertThat(group.mRecordedMinimumStart).isEqualTo(-199);
        assertThat(group.mRecordedMaximumStart).isEqualTo(-51);

        single.visibleTiles(group, -300, 50, -1, visible);
        assertThat(visible.isEmpty()).isTrue();
        assertThat(group.mRecordedMinimumStart).isEqualTo(Integer.MIN_VALUE);
        assertThat(group.mRecordedMaximumStart).isEqualTo(-200);
    }

    @Test
    public void extremeIntegerStartAndCoordinateBoundsNeverOverflow() {
        final int[] starts = {
            Integer.MIN_VALUE, Integer.MIN_VALUE, -50, 0, Integer.MAX_VALUE - 100
        };
        final int[] ends = {Integer.MIN_VALUE + 100, Integer.MAX_VALUE, 50, 100, Integer.MAX_VALUE};
        final PatternGeometry geometry = new PatternGeometry(starts, ends);
        final int[] testStarts = {
            Integer.MIN_VALUE,
            Integer.MIN_VALUE + 1,
            -100,
            -1,
            0,
            1,
            100,
            Integer.MAX_VALUE - 1,
            Integer.MAX_VALUE
        };
        final int[] testViewports = {-10, 0, 1, 100, Integer.MAX_VALUE};
        final RecordingGroup group = new RecordingGroup(starts.length);
        final BitSet actual = new BitSet();
        final BitSet expected = new BitSet();
        final BitSet probe = new BitSet();

        for (final int start : testStarts) {
            for (final int viewportEnd : testViewports) {
                geometry.visibleTiles(group, start, viewportEnd, -1, actual);
                bruteForceVisible(starts, ends, start, viewportEnd, starts.length, expected);
                assertThat(actual).isEqualTo(expected);

                final int minStart = group.mRecordedMinimumStart;
                final int maxStart = group.mRecordedMaximumStart;
                assertThat(minStart).isLessThanOrEqualTo(start);
                assertThat(maxStart).isGreaterThanOrEqualTo(start);

                bruteForceVisible(starts, ends, minStart, viewportEnd, starts.length, probe);
                assertThat(probe).isEqualTo(expected);
                bruteForceVisible(starts, ends, maxStart, viewportEnd, starts.length, probe);
                assertThat(probe).isEqualTo(expected);

                if (viewportEnd > 0) {
                    if (minStart > Integer.MIN_VALUE) {
                        bruteForceVisible(
                                starts, ends, minStart - 1, viewportEnd, starts.length, probe);
                        assertThat(probe).isNotEqualTo(expected);
                    }
                    if (maxStart < Integer.MAX_VALUE) {
                        bruteForceVisible(
                                starts, ends, maxStart + 1, viewportEnd, starts.length, probe);
                        assertThat(probe).isNotEqualTo(expected);
                    }
                }
            }
        }
    }

    @Test
    public void zeroSizeTilesNegativeCoordinatesAndDuplicatesMatchBruteForce() {
        final int[] zeroStarts = {Integer.MIN_VALUE, -20, 50, 50, Integer.MAX_VALUE};
        final int[] zeroEnds = {Integer.MIN_VALUE, -20, 50, 50, Integer.MAX_VALUE};
        final PatternGeometry zeroGeometry = new PatternGeometry(zeroStarts, zeroEnds);
        final RecordingGroup group = new RecordingGroup(zeroStarts.length);
        final BitSet actual = new BitSet();
        final BitSet expected = new BitSet();
        final BitSet probe = new BitSet();

        for (final int viewportEnd : new int[] {1, 2, 10}) {
            for (final int start : new int[] {-51, -50, -49, -48, 19, 20, 21}) {
                zeroGeometry.visibleTiles(group, start, viewportEnd, -1, actual);
                bruteForceVisible(
                        zeroStarts, zeroEnds, start, viewportEnd, zeroStarts.length, expected);
                assertThat(actual).isEqualTo(expected);
                assertThat(group.mRecordedMinimumStart).isLessThanOrEqualTo(start);
                assertThat(group.mRecordedMaximumStart).isGreaterThanOrEqualTo(start);

                bruteForceVisible(
                        zeroStarts,
                        zeroEnds,
                        group.mRecordedMinimumStart,
                        viewportEnd,
                        zeroStarts.length,
                        probe);
                assertThat(probe).isEqualTo(expected);
                bruteForceVisible(
                        zeroStarts,
                        zeroEnds,
                        group.mRecordedMaximumStart,
                        viewportEnd,
                        zeroStarts.length,
                        probe);
                assertThat(probe).isEqualTo(expected);
            }
        }

        final int[] dupStarts = new int[50];
        final int[] dupEnds = new int[50];
        for (int index = 0; index < 50; index++) {
            dupStarts[index] = -100;
            dupEnds[index] = -40;
        }
        final PatternGeometry duplicates = new PatternGeometry(dupStarts, dupEnds);
        assertThat(duplicates.treeDepth()).isOne();
        duplicates.intersecting(-120L, -100L, 50, actual);
        assertThat(actual.isEmpty()).isTrue();
        duplicates.intersecting(-40L, 0L, 50, actual);
        assertThat(actual.isEmpty()).isTrue();
        duplicates.intersecting(-70L, -60L, 50, actual);
        assertThat(actual.cardinality()).isEqualTo(50);
    }

    @Test
    public void partialLastGroupLimitExcludesTrailingTilesWithoutCorruptingBounds() {
        final int[] starts = {0, 100, 200, 50, 150, 250, 0};
        final int[] ends = {100, 200, 300, 175, 225, 350, 400};
        final PatternGeometry geometry = new PatternGeometry(starts, ends);
        final RecordingGroup group = new RecordingGroup(0);
        final BitSet actual = new BitSet();
        final BitSet expected = new BitSet();
        final BitSet probe = new BitSet();

        for (int limit = 0; limit <= starts.length; limit++) {
            group.virtualize(0, limit);
            for (int start = -350; start <= 100; start += 25) {
                geometry.visibleTiles(group, start, 80, -1, actual);
                bruteForceVisible(starts, ends, start, 80, limit, expected);
                assertThat(actual).isEqualTo(expected);
                final int minStart = group.mRecordedMinimumStart;
                final int maxStart = group.mRecordedMaximumStart;
                assertThat(minStart).isLessThanOrEqualTo(start);
                assertThat(maxStart).isGreaterThanOrEqualTo(start);

                bruteForceVisible(starts, ends, minStart, 80, limit, probe);
                assertThat(probe).isEqualTo(expected);
                bruteForceVisible(starts, ends, maxStart, 80, limit, probe);
                assertThat(probe).isEqualTo(expected);
            }
        }
    }

    @Test
    public void measuredGridPatternGroupDefinitionIntegratesTreeAndTileMetrics() {
        verifyMeasuredPattern(true);
        verifyMeasuredPattern(false);
    }

    private static void verifyMeasuredPattern(final boolean vertical) {
        final int smallCount = 1_000;
        final List<GridPatternItemDefinition> items = new ArrayList<>(smallCount + 1);
        items.add(
                vertical
                        ? new GridPatternItemDefinition(0, 0, smallCount, 1)
                        : new GridPatternItemDefinition(0, 0, 1, smallCount));
        for (int line = 0; line < smallCount; line++) {
            items.add(
                    vertical
                            ? new GridPatternItemDefinition(line, 1, 1, 1)
                            : new GridPatternItemDefinition(1, line, 1, 1));
        }
        final GridPatternGroupDefinition definition =
                new GridPatternGroupDefinition(vertical, items);
        final PatternGeometry geometry = definition.geometry(300, 4, 1.5f);
        assertThat(geometry.matches(300, 4, 1.5f)).isTrue();
        assertThat(geometry.matches(301, 4, 1.5f)).isFalse();
        assertThat(geometry.matches(300, 5, 1.5f)).isFalse();
        assertThat(geometry.matches(300, 4, 1.0f)).isFalse();

        final PatternGeometry.Tile hero = geometry.tile(0);
        final PatternGeometry.Tile last = geometry.tile(smallCount);
        assertThat(hero.mStart).isZero();
        assertThat(hero.mEnd).isEqualTo(last.mEnd);

        final int total = smallCount + 1;
        final int[] starts = new int[total];
        final int[] ends = new int[total];
        for (int index = 0; index < total; index++) {
            final PatternGeometry.Tile tile = geometry.tile(index);
            starts[index] = tile.mStart;
            ends[index] = tile.mEnd;
        }

        final int queryStart = last.mStart - 500;
        final int viewportEnd = 400;
        final RecordingGroup group = new RecordingGroup(total);
        final BitSet firstRun = new BitSet();
        final BitSet secondRun = new BitSet();
        final BitSet expected = new BitSet();

        geometry.visibleTiles(group, -queryStart, viewportEnd, -1, firstRun);
        geometry.intersecting(queryStart, (long) queryStart + viewportEnd, total, secondRun);
        bruteForceVisible(starts, ends, -queryStart, viewportEnd, total, expected);
        assertThat(firstRun).isEqualTo(expected);
        assertThat(secondRun).isEqualTo(expected);
        assertThat(firstRun.get(0)).isTrue();
        assertThat(geometry.countQueryVisits(queryStart, (long) queryStart + viewportEnd))
                .isLessThan(128);

        final int minStart = group.mRecordedMinimumStart;
        final int maxStart = group.mRecordedMaximumStart;
        final BitSet probe = new BitSet();
        bruteForceVisible(starts, ends, minStart, viewportEnd, total, probe);
        assertThat(probe).isEqualTo(expected);
        bruteForceVisible(starts, ends, maxStart, viewportEnd, total, probe);
        assertThat(probe).isEqualTo(expected);
        bruteForceVisible(starts, ends, minStart - 1, viewportEnd, total, probe);
        assertThat(probe).isNotEqualTo(expected);
        bruteForceVisible(starts, ends, maxStart + 1, viewportEnd, total, probe);
        assertThat(probe).isNotEqualTo(expected);
    }

    private static int pickFuzzTileCount(final Random random, final int pattern) {
        if (pattern % 11 == 0) return 500 + random.nextInt(1_501);
        if (pattern % 5 == 0) return 65 + random.nextInt(435);
        return random.nextInt(65);
    }

    private static boolean populateRandomPattern(
            final Random random, final int mode, final int[] starts, final int[] ends) {
        final int count = starts.length;
        boolean allPositive = true;
        final int domain = 100 + random.nextInt(50_000);
        final int origin = mode == 3 ? -domain / 2 : 0;
        for (int index = 0; index < count; index++) {
            final int start;
            final int end;
            if (mode == 0 && index < Math.min(4, count)) {
                start = origin;
                end = origin + domain;
            } else if (mode == 1) {
                start = origin + random.nextInt(domain);
                end = start + 1;
            } else if (mode == 2 && random.nextInt(3) == 0) {
                start = origin + random.nextInt(domain);
                end = start;
            } else if (mode == 4) {
                final int a = pickExtremeCoord(random);
                final int b = pickExtremeCoord(random);
                start = Math.min(a, b);
                end = Math.max(a, b);
            } else if (mode == 5) {
                final int bucket = random.nextInt(Math.max(1, Math.min(8, count)));
                start = origin + bucket * 50;
                end = start + (1 + random.nextInt(5)) * 50;
            } else {
                final int offset = random.nextInt(domain);
                final int span = 1 + random.nextInt(Math.max(1, domain / 5));
                start = origin + offset;
                end = (int) Math.min(Integer.MAX_VALUE, (long) start + span);
            }
            starts[index] = start;
            ends[index] = end;
            if (end <= start) allPositive = false;
        }
        return allPositive;
    }

    private static int pickExtremeCoord(final Random random) {
        final int pick = random.nextInt(8);
        if (pick == 0) return Integer.MIN_VALUE;
        if (pick == 1) return Integer.MIN_VALUE + random.nextInt(1_000);
        if (pick == 2) return Integer.MAX_VALUE;
        if (pick == 3) return Integer.MAX_VALUE - random.nextInt(1_000);
        return random.nextInt(20_000) - 10_000;
    }

    private static long pickQueryCoordinate(
            final Random random, final int[] starts, final int[] ends) {
        if (starts.length == 0 || random.nextInt(5) == 0) {
            return random.nextInt(100_000) - 50_000L;
        }
        final int tile = random.nextInt(starts.length);
        final int base = random.nextBoolean() ? starts[tile] : ends[tile];
        return (long) base + random.nextInt(11) - 5L;
    }

    private static long pickQueryEnd(final Random random, final long qStart) {
        final int kind = random.nextInt(8);
        if (kind == 0) return qStart;
        if (kind == 1) return qStart - 5L;
        if (kind == 2) return qStart + 1L;
        return qStart + 1L + random.nextInt(5_000);
    }

    private static int pickViewportStart(
            final Random random, final int[] starts, final int[] ends, final int query) {
        if (query == 0) return Integer.MIN_VALUE;
        if (query == 1) return Integer.MAX_VALUE;
        if (starts.length == 0 || random.nextInt(4) == 0) {
            return random.nextInt(100_000) - 50_000;
        }
        final int tile = random.nextInt(starts.length);
        final int anchor = random.nextBoolean() ? starts[tile] : ends[tile];
        final long candidate = -(long) anchor + random.nextInt(41) - 20L;
        if (candidate <= Integer.MIN_VALUE) return Integer.MIN_VALUE;
        if (candidate >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
        return (int) candidate;
    }

    private static int pickViewportEnd(final Random random, final int query) {
        if (query == 2) return 0;
        if (query == 3) return -5;
        if (query == 4) return 1;
        if (query == 5) return 2;
        if (query == 6) return Integer.MAX_VALUE;
        return 1 + random.nextInt(2_000);
    }

    private static int pickLimit(final Random random, final int count, final int query) {
        if (count == 0 || query % 3 != 0) return count;
        if (query == 0) return 0;
        return random.nextInt(count + 1);
    }

    private static int maxAllowedDepth(final int count) {
        if (count == 0) return 0;
        return 1 + (31 - Integer.numberOfLeadingZeros(count));
    }

    private static void bruteForceIntersecting(
            final int[] starts,
            final int[] ends,
            final long queryStart,
            final long queryEnd,
            final int limit,
            final BitSet out) {
        out.clear();
        if (queryStart >= queryEnd || limit <= 0) return;
        final int bound = Math.min(limit, starts.length);
        for (int index = 0; index < bound; index++) {
            if (ends[index] > queryStart && starts[index] < queryEnd) {
                out.set(index);
            }
        }
    }

    private static void bruteForceVisible(
            final int[] starts,
            final int[] ends,
            final int start,
            final int viewportEnd,
            final int limit,
            final BitSet out) {
        if (viewportEnd <= 0) {
            out.clear();
            return;
        }
        final long left = -(long) start;
        final long right = (long) viewportEnd - start;
        bruteForceIntersecting(starts, ends, left, right, limit, out);
    }

    private static final class RecordingGroup extends GridPatternGroup {
        private int mRecordedMinimumStart;
        private int mRecordedMaximumStart;

        private RecordingGroup(final int limit) {
            super(null, null, true, 1f, 0);
            virtualize(0, limit);
        }

        @Override
        void rememberViewport(
                final PatternGeometry geometry,
                final int viewportEnd,
                final int selected,
                final int minimumStart,
                final int maximumStart) {
            mRecordedMinimumStart = minimumStart;
            mRecordedMaximumStart = maximumStart;
            super.rememberViewport(geometry, viewportEnd, selected, minimumStart, maximumStart);
        }
    }
}
