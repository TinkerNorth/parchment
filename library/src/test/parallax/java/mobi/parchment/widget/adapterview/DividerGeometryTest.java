// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.graphics.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class DividerGeometryTest {

    private static final int DEFAULT_THICKNESS = 4;

    @Test
    public void emptyAndSingleTile_produceNoSegments() {
        final DividerGeometry geometry = new DividerGeometry();
        final DividerGeometry.Rectangles segments = new DividerGeometry.Rectangles();

        geometry.edges(0, DEFAULT_THICKNESS, segments);
        assertThat(segments.size()).isZero();

        geometry.add(0, 0, 100, 100);
        geometry.edges(1, DEFAULT_THICKNESS, segments);
        assertThat(segments.size()).isZero();

        geometry.add(110, 0, 210, 100);
        geometry.edges(0, DEFAULT_THICKNESS, segments);
        assertThat(segments.size()).isZero();
    }

    @Test
    public void touchingTilesWithZeroGap_straddleSharedEdges() {
        final int[][] tiles = {
            {0, 0, 100, 50},
            {100, 0, 200, 50},
            {0, 50, 100, 100},
            {100, 50, 200, 100},
        };
        final DividerGeometry.Rectangles segments =
                assertMatchesOracle(tiles, tiles.length, DEFAULT_THICKNESS);

        assertThat(segments.size()).isEqualTo(4);
        assertThat(segments.get(0)).isEqualTo(new Rect(98, 0, 102, 50));
        assertThat(segments.get(1)).isEqualTo(new Rect(0, 48, 100, 52));
        assertThat(segments.get(2)).isEqualTo(new Rect(100, 48, 200, 52));
        assertThat(segments.get(3)).isEqualTo(new Rect(98, 50, 102, 100));
    }

    @Test
    public void negativeCoordinatesAndWideGaps_matchOracle() {
        final int[][] tiles = {
            {-500, -300, -400, -100},
            {-200, -250, -100, -50},
            {-500, -50, -350, 120},
            {-50, -300, 80, 120},
            {-300, 20, -120, 120},
        };
        assertMatchesOracle(tiles, tiles.length, 3);
        assertMatchesOracle(tiles, tiles.length, 4);
        assertMatchesOracle(tiles, 2, 7);

        final int[][] extremeBand = {
            {0, Integer.MIN_VALUE, 10, -100},
            {20, Integer.MIN_VALUE, 30, Integer.MAX_VALUE},
            {0, -100, 10, 0},
            {0, 0, 10, Integer.MAX_VALUE},
            {40, Integer.MIN_VALUE, 50, Integer.MAX_VALUE},
        };
        assertMatchesOracle(extremeBand, extremeBand.length, DEFAULT_THICKNESS);
    }

    @Test
    public void coincidentBandEndpointsAndBlockers_matchOracle() {
        // Simultaneous bandStart/bandEnd ties, a blocker T ending right when C starts,
        // a partial blocker leaving a hole, and a later tile D entering after T ends.
        final int[][] handoffAtY50 = {
            {0, 0, 10, 100},
            {30, 0, 40, 100},
            {10, 0, 20, 50},
            {20, 50, 30, 100},
        };
        assertMatchesOracle(handoffAtY50, handoffAtY50.length, DEFAULT_THICKNESS);

        final int[][] partialBlockerWithHole = {
            {0, 0, 10, 100},
            {30, 0, 40, 100},
            {15, 0, 25, 50},
        };
        final DividerGeometry.Rectangles partial =
                assertMatchesOracle(
                        partialBlockerWithHole, partialBlockerWithHole.length, DEFAULT_THICKNESS);
        assertThat(partial.size()).isEqualTo(2);

        final int[][] secondTileAfterBlockerEnds = {
            {0, 0, 10, 100},
            {30, 0, 40, 100},
            {15, 20, 25, 40},
            {10, 60, 15, 80},
        };
        assertMatchesOracle(
                secondTileAfterBlockerEnds, secondTileAfterBlockerEnds.length, DEFAULT_THICKNESS);

        final int[][] simultaneousMiddleInsertionsAscending = {
            {0, 0, 10, 100},
            {40, 0, 50, 100},
            {10, 20, 20, 40},
            {20, 20, 30, 40},
            {30, 20, 40, 40},
        };
        assertMatchesOracle(
                simultaneousMiddleInsertionsAscending,
                simultaneousMiddleInsertionsAscending.length,
                DEFAULT_THICKNESS);

        final int[][] simultaneousMiddleInsertionsDescending = {
            {0, 0, 10, 100},
            {40, 0, 50, 100},
            {30, 20, 40, 40},
            {20, 20, 30, 40},
            {10, 20, 20, 40},
        };
        assertMatchesOracle(
                simultaneousMiddleInsertionsDescending,
                simultaneousMiddleInsertionsDescending.length,
                DEFAULT_THICKNESS);
    }

    @Test
    public void combLayoutExceedingTwoSegmentsPerTile_matchesOracle() {
        final int middleCount = 120;
        final int[][] tiles = new int[middleCount + 2][];
        tiles[0] = new int[] {0, 0, 10, middleCount * 15};
        for (int index = 0; index < middleCount; index++) {
            final int top = index * 15;
            tiles[index + 1] = new int[] {20, top, 30, top + 10};
        }
        tiles[middleCount + 1] = new int[] {40, 0, 50, middleCount * 15};

        final DividerGeometry.Rectangles segments =
                assertMatchesOracle(tiles, tiles.length, DEFAULT_THICKNESS);
        assertThat(segments.size()).isEqualTo(middleCount * 3 - 1);
    }

    @Test
    public void partialOwners_emitsOnlySegmentsOwnedByLeadingOwners() {
        final int[][] tiles = buildUniformGrid(4, 4, 40, 30, 6, 8);
        for (final int owners : new int[] {0, 1, 2, 5, 8, 15, 16}) {
            assertMatchesOracle(tiles, owners, DEFAULT_THICKNESS);
        }
    }

    @Test
    public void overlappingTiles_fallBackToExactCellEdgesSemantics() {
        final int[][] partialOverlap = {
            {0, 0, 60, 40},
            {40, 10, 100, 50},
            {110, 0, 160, 50},
        };
        assertMatchesOracle(partialOverlap, partialOverlap.length, DEFAULT_THICKNESS);

        final int[][] nestedTile = {
            {0, 0, 100, 100},
            {20, 20, 80, 80},
            {120, 0, 200, 100},
        };
        assertMatchesOracle(nestedTile, nestedTile.length, DEFAULT_THICKNESS);

        final int[][] identicalDuplicates = {
            {0, 0, 50, 50},
            {0, 0, 50, 50},
            {60, 0, 110, 50},
        };
        assertMatchesOracle(identicalDuplicates, identicalDuplicates.length, DEFAULT_THICKNESS);

        final int[][] negativeSpacingGrid = buildUniformGrid(3, 3, 50, 50, -8, -8);
        assertMatchesOracle(negativeSpacingGrid, negativeSpacingGrid.length, DEFAULT_THICKNESS);

        // Overlap strictly among non-owner tiles still triggers exact fallback.
        final int[][] nonOwnerOverlap = {
            {0, 0, 40, 100},
            {60, 0, 100, 100},
            {45, 10, 75, 50},
            {50, 20, 80, 60},
        };
        assertMatchesOracle(nonOwnerOverlap, 1, DEFAULT_THICKNESS);
    }

    @Test
    public void zeroAreaAndInvertedTiles_fallBackToExactCellEdgesSemantics() {
        final int[][] zeroWidthBlocker = {
            {0, 0, 40, 80},
            {60, 0, 100, 80},
            {50, 20, 50, 60},
        };
        assertMatchesOracle(zeroWidthBlocker, zeroWidthBlocker.length, DEFAULT_THICKNESS);

        final int[][] zeroWidthTouching = {
            {0, 0, 40, 80},
            {40, 0, 40, 80},
            {60, 0, 100, 80},
        };
        assertMatchesOracle(zeroWidthTouching, zeroWidthTouching.length, DEFAULT_THICKNESS);

        final int[][] zeroHeightAndInverted = {
            {0, 0, 40, 40},
            {50, 0, 90, 0},
            {100, 40, 60, 0},
            {120, 0, 160, 40},
        };
        assertMatchesOracle(zeroHeightAndInverted, zeroHeightAndInverted.length, DEFAULT_THICKNESS);
    }

    @Test
    public void reusingSingleInstanceAcrossMixedLayouts_leaksNoState() {
        final DividerGeometry geometry = new DividerGeometry();
        final DividerGeometry.Rectangles actual = new DividerGeometry.Rectangles();
        final DividerGeometry.Rectangles expected = new DividerGeometry.Rectangles();
        final Random random = new Random(0xA11CE_131L);

        final List<int[][]> sequence = new ArrayList<>();
        sequence.add(generateBspMosaic(random, 40, 200, 200, true));
        sequence.add(generateOverlappingRandom(random, 18));
        sequence.add(buildUniformGrid(1, 2, 50, 50, 0, 0));
        sequence.add(new int[][] {{0, 0, 30, 30}, {40, 10, 40, 20}, {50, 0, 80, 30}});
        sequence.add(generateMasonry(random, 5, 16, 4));
        sequence.add(new int[0][]);
        sequence.add(buildUniformGrid(4, 5, 30, 25, 5, 5));

        for (final int[][] tiles : sequence) {
            final int owners = tiles.length == 0 ? 0 : Math.max(1, tiles.length / 2);
            populate(geometry, tiles);
            geometry.edges(owners, DEFAULT_THICKNESS, actual);
            oracleEdges(tiles, owners, DEFAULT_THICKNESS, expected);
            assertRectanglesEqual(actual, expected, "reuse sequence length=" + tiles.length);
        }
    }

    @Test
    public void lateOverlapAndNextDisjointLayoutMatchTheOracleWithTheSameBuffers() {
        final int[][] tiles = new int[51][4];
        for (int i = 0; i < 50; i++) {
            final int y = 20 * i;
            tiles[i] = new int[] {0, y, 100, y + 10};
        }
        final DividerGeometry geometry = new DividerGeometry();
        final DividerGeometry.Rectangles actual = new DividerGeometry.Rectangles();
        final DividerGeometry.Rectangles expected = new DividerGeometry.Rectangles();
        for (final int y : new int[] {1000, 985, 1000}) {
            tiles[50] = new int[] {50, y, 150, y + 10};
            populate(geometry, tiles);
            geometry.edges(tiles.length, DEFAULT_THICKNESS, actual);
            oracleEdges(tiles, tiles.length, DEFAULT_THICKNESS, expected);
            assertRectanglesEqual(actual, expected, "last tile top=" + y);
        }
    }

    @Test
    public void oppositeInsertionOrdersReuseTheSameDividerStorageOnBothAxes() {
        final DividerGeometry geometry = new DividerGeometry();
        final DividerGeometry.Rectangles actual = new DividerGeometry.Rectangles();
        final int count = 600;
        for (final boolean horizontal : new boolean[] {true, false}) {
            for (final boolean reverse : new boolean[] {false, true}) {
                geometry.clear();
                for (int i = 0; i < count; i++) {
                    final int ordinal = reverse ? count - 1 - i : i;
                    final int x = horizontal ? 20 * ordinal : 0;
                    final int y = horizontal ? 0 : 20 * ordinal;
                    geometry.add(x, y, x + 10, y + 10);
                }
                geometry.edges(count, DEFAULT_THICKNESS, actual);
                assertThat(actual.size()).isEqualTo(count - 1);
            }
        }
    }

    @Test
    public void interleavedTileRunsMatchEveryOracleSegmentInOrder() {
        final int[][] tiles = new int[80][4];
        for (int i = 0; i < tiles.length; i++) {
            final int ordinal = i < 40 ? i * 2 : 2 * (tiles.length - i) - 1;
            final int x = 20 * ordinal;
            final int y = i % 5;
            tiles[i] = new int[] {x, y, x + 10, y + 10};
        }
        final DividerGeometry.Rectangles result =
                assertMatchesOracle(tiles, tiles.length, DEFAULT_THICKNESS);
        assertThat(result.size()).isPositive();
    }

    @Test
    public void fuzzTwoThousandFourHundredRandomizedLayouts_matchOracleExactly() {
        final Random random = new Random(0x5EED_131L);
        final DividerGeometry geometry = new DividerGeometry();
        final DividerGeometry.Rectangles actual = new DividerGeometry.Rectangles();
        final DividerGeometry.Rectangles expected = new DividerGeometry.Rectangles();
        final int[] thicknesses = {1, 2, 3, 4, 7, 16};
        final int casesPerFamily = 300;

        for (int family = 0; family < 8; family++) {
            for (int iteration = 0; iteration < casesPerFamily; iteration++) {
                final int[][] tiles = generateFamilyCase(random, family);
                final int owners =
                        tiles.length == 0
                                ? 0
                                : (iteration % 3 == 0
                                        ? tiles.length
                                        : random.nextInt(tiles.length + 1));
                final int thickness = thicknesses[random.nextInt(thicknesses.length)];

                populate(geometry, tiles);
                geometry.edges(owners, thickness, actual);
                oracleEdges(tiles, owners, thickness, expected);
                assertRectanglesEqual(
                        actual,
                        expected,
                        "family="
                                + family
                                + " iter="
                                + iteration
                                + " n="
                                + tiles.length
                                + " owners="
                                + owners
                                + " thickness="
                                + thickness);
            }
        }
    }

    @Test
    public void denseFourHundredTileMosaic_matchesOracleAndRunsFast() {
        final Random random = new Random(0x400_711EL);
        final int[][] tiles = generateBspMosaic(random, 400, 1200, 1200, true);
        assertThat(tiles.length).isEqualTo(400);

        final DividerGeometry geometry = new DividerGeometry();
        final DividerGeometry.Rectangles actual = new DividerGeometry.Rectangles();
        final DividerGeometry.Rectangles expected = new DividerGeometry.Rectangles();

        populate(geometry, tiles);
        geometry.edges(tiles.length, DEFAULT_THICKNESS, actual);
        oracleEdges(tiles, tiles.length, DEFAULT_THICKNESS, expected);
        assertRectanglesEqual(actual, expected, "400-tile dense non-uniform mosaic");
        assertThat(actual.size()).isGreaterThan(600);

        final int segmentCount = actual.size();
        final Rect[] pooledRects = new Rect[segmentCount];
        for (int index = 0; index < segmentCount; index++) {
            pooledRects[index] = actual.get(index);
        }

        // Verify deterministic steady-state reuse (zero new Rect allocations) and exact oracle
        // parity across repeated runs without wall-clock timing assumptions.
        final int repeatedRuns = 20;
        for (int run = 0; run < repeatedRuns; run++) {
            populate(geometry, tiles);
            geometry.edges(tiles.length, DEFAULT_THICKNESS, actual);
            assertThat(actual.size()).isEqualTo(expected.size());
        }
        for (int index = 0; index < segmentCount; index++) {
            assertThat(actual.get(index)).isSameAs(pooledRects[index]);
        }
        assertRectanglesEqual(actual, expected, "400-tile dense non-uniform mosaic after reuse");
    }

    @Test
    public void thousandTileGrid_matchesClosedFormSegmentsInExactOrder() {
        final int rows = 25;
        final int cols = 40;
        final int tileWidth = 30;
        final int tileHeight = 20;
        final int colGap = 6;
        final int rowGap = 4;
        final int[][] tiles = buildUniformGrid(rows, cols, tileWidth, tileHeight, colGap, rowGap);
        assertThat(tiles.length).isEqualTo(1000);

        final DividerGeometry geometry = new DividerGeometry();
        final DividerGeometry.Rectangles segments = new DividerGeometry.Rectangles();
        populate(geometry, tiles);
        geometry.edges(tiles.length, DEFAULT_THICKNESS, segments);

        final int expectedCount = rows * (cols - 1) + (rows - 1) * cols;
        assertThat(segments.size()).isEqualTo(expectedCount);

        int cursor = 0;
        for (int row = 0; row < rows; row++) {
            final int top = row * (tileHeight + rowGap);
            final int bottom = top + tileHeight;
            for (int col = 0; col < cols; col++) {
                final int left = col * (tileWidth + colGap);
                final int right = left + tileWidth;
                if (col + 1 < cols) {
                    final int edge =
                            CellDivider.getDividerStart(right, right + colGap, DEFAULT_THICKNESS);
                    assertThat(segments.get(cursor++))
                            .isEqualTo(new Rect(edge, top, edge + DEFAULT_THICKNESS, bottom));
                }
                if (row + 1 < rows) {
                    final int edge =
                            CellDivider.getDividerStart(bottom, bottom + rowGap, DEFAULT_THICKNESS);
                    assertThat(segments.get(cursor++))
                            .isEqualTo(new Rect(left, edge, right, edge + DEFAULT_THICKNESS));
                }
            }
        }
        assertThat(cursor).isEqualTo(expectedCount);
    }

    private static int[][] generateFamilyCase(final Random random, final int family) {
        if (family == 0) {
            final int rows = 1 + random.nextInt(6);
            final int cols = 1 + random.nextInt(6);
            final int w = 5 + random.nextInt(30);
            final int h = 5 + random.nextInt(30);
            final int gx = random.nextBoolean() ? 0 : random.nextInt(15);
            final int gy = random.nextBoolean() ? 0 : random.nextInt(15);
            final int[][] grid = buildUniformGrid(rows, cols, w, h, gx, gy);
            shuffle(random, grid);
            return grid;
        }
        if (family == 1) {
            final int cols = 1 + random.nextInt(6);
            final int perCol = 1 + random.nextInt(6);
            final int gap = random.nextBoolean() ? 0 : random.nextInt(12);
            final int[][] masonry = generateMasonry(random, cols, perCol, gap);
            shuffle(random, masonry);
            return masonry;
        }
        if (family == 2) {
            final int rows = 1 + random.nextInt(6);
            final int gap = random.nextBoolean() ? 0 : random.nextInt(12);
            final int[][] photo = generateJustifiedRows(random, rows, gap);
            shuffle(random, photo);
            return photo;
        }
        if (family == 3) {
            final int target = 2 + random.nextInt(35);
            final int[][] mosaic =
                    generateBspMosaic(random, target, 240, 240, random.nextBoolean());
            shuffle(random, mosaic);
            return mosaic;
        }
        if (family == 4) {
            return generateSparseDisjoint(random, 2 + random.nextInt(30), 80, -40);
        }
        if (family == 5) {
            return generateSparseDisjoint(random, 2 + random.nextInt(25), 12, -6);
        }
        if (family == 6) {
            return generateOverlappingRandom(random, 2 + random.nextInt(20));
        }
        return generateMixedDegenerate(random, 2 + random.nextInt(16));
    }

    private static int[][] buildUniformGrid(
            final int rows,
            final int cols,
            final int tileWidth,
            final int tileHeight,
            final int colGap,
            final int rowGap) {
        final int[][] tiles = new int[rows * cols][];
        int index = 0;
        for (int row = 0; row < rows; row++) {
            final int top = row * (tileHeight + rowGap);
            for (int col = 0; col < cols; col++) {
                final int left = col * (tileWidth + colGap);
                tiles[index++] = new int[] {left, top, left + tileWidth, top + tileHeight};
            }
        }
        return tiles;
    }

    private static int[][] generateMasonry(
            final Random random, final int cols, final int itemsPerCol, final int gap) {
        final List<int[]> tiles = new ArrayList<>(cols * itemsPerCol);
        int x = random.nextInt(21) - 10;
        for (int col = 0; col < cols; col++) {
            final int width = 10 + random.nextInt(30);
            int y = random.nextInt(21) - 10;
            for (int item = 0; item < itemsPerCol; item++) {
                final int height = 8 + random.nextInt(45);
                tiles.add(new int[] {x, y, x + width, y + height});
                y += height + gap;
            }
            x += width + gap;
        }
        return tiles.toArray(new int[0][]);
    }

    private static int[][] generateJustifiedRows(
            final Random random, final int rows, final int gap) {
        final List<int[]> tiles = new ArrayList<>();
        int y = random.nextInt(15) - 7;
        for (int row = 0; row < rows; row++) {
            final int height = 10 + random.nextInt(35);
            final int count = 1 + random.nextInt(6);
            int x = random.nextInt(15) - 7;
            for (int col = 0; col < count; col++) {
                final int width = 8 + random.nextInt(40);
                tiles.add(new int[] {x, y, x + width, y + height});
                x += width + gap;
            }
            y += height + gap;
        }
        return tiles.toArray(new int[0][]);
    }

    private static int[][] generateBspMosaic(
            final Random random,
            final int targetTiles,
            final int totalWidth,
            final int totalHeight,
            final boolean applyRandomInset) {
        final List<int[]> leaves = new ArrayList<>(targetTiles);
        leaves.add(new int[] {0, 0, totalWidth, totalHeight});
        int attempts = 0;
        while (leaves.size() < targetTiles && attempts < targetTiles * 10) {
            attempts++;
            final int pick = random.nextInt(leaves.size());
            final int[] rect = leaves.get(pick);
            final int width = rect[2] - rect[0];
            final int height = rect[3] - rect[1];
            final boolean canSplitX = width >= 8;
            final boolean canSplitY = height >= 8;
            if (!canSplitX && !canSplitY) continue;
            final boolean splitX;
            if (canSplitX && canSplitY) {
                splitX = width > height ? random.nextInt(4) != 0 : random.nextInt(4) == 0;
            } else {
                splitX = canSplitX;
            }
            if (splitX) {
                final int cut = rect[0] + 4 + random.nextInt(width - 7);
                leaves.set(pick, new int[] {rect[0], rect[1], cut, rect[3]});
                leaves.add(new int[] {cut, rect[1], rect[2], rect[3]});
            } else {
                final int cut = rect[1] + 4 + random.nextInt(height - 7);
                leaves.set(pick, new int[] {rect[0], rect[1], rect[2], cut});
                leaves.add(new int[] {rect[0], cut, rect[2], rect[3]});
            }
        }
        if (applyRandomInset) {
            for (final int[] rect : leaves) {
                final int maxInsetX = Math.min(2, (rect[2] - rect[0] - 2) / 2);
                final int maxInsetY = Math.min(2, (rect[3] - rect[1] - 2) / 2);
                if (maxInsetX > 0 && random.nextInt(3) != 0) {
                    final int inset = random.nextInt(maxInsetX + 1);
                    rect[0] += inset;
                    rect[2] -= inset;
                }
                if (maxInsetY > 0 && random.nextInt(3) != 0) {
                    final int inset = random.nextInt(maxInsetY + 1);
                    rect[1] += inset;
                    rect[3] -= inset;
                }
            }
        }
        return leaves.toArray(new int[0][]);
    }

    private static int[][] generateSparseDisjoint(
            final Random random, final int targetCount, final int span, final int origin) {
        final List<int[]> placed = new ArrayList<>(targetCount);
        final int maxTries = targetCount * 20;
        for (int attempt = 0; attempt < maxTries && placed.size() < targetCount; attempt++) {
            final int x0 = origin + random.nextInt(span);
            final int y0 = origin + random.nextInt(span);
            final int x1 = x0 + 1 + random.nextInt(Math.max(1, span / 3));
            final int y1 = y0 + 1 + random.nextInt(Math.max(1, span / 3));
            boolean overlaps = false;
            for (final int[] other : placed) {
                if (x0 < other[2] && x1 > other[0] && y0 < other[3] && y1 > other[1]) {
                    overlaps = true;
                    break;
                }
            }
            if (!overlaps) placed.add(new int[] {x0, y0, x1, y1});
        }
        return placed.toArray(new int[0][]);
    }

    private static int[][] generateOverlappingRandom(final Random random, final int count) {
        final int[][] tiles = new int[count][];
        for (int index = 0; index < count; index++) {
            final int x0 = random.nextInt(30) - 10;
            final int y0 = random.nextInt(30) - 10;
            final int x1 = x0 + 1 + random.nextInt(15);
            final int y1 = y0 + 1 + random.nextInt(15);
            tiles[index] = new int[] {x0, y0, x1, y1};
        }
        return tiles;
    }

    private static int[][] generateMixedDegenerate(final Random random, final int count) {
        final int[][] tiles = new int[count][];
        for (int index = 0; index < count; index++) {
            final int x0 = random.nextInt(25) - 10;
            final int y0 = random.nextInt(25) - 10;
            final int mode = random.nextInt(5);
            final int dx =
                    mode == 0 ? 0 : (mode == 1 ? -random.nextInt(8) : 1 + random.nextInt(12));
            final int dy =
                    mode == 2 ? 0 : (mode == 3 ? -random.nextInt(8) : 1 + random.nextInt(12));
            tiles[index] = new int[] {x0, y0, x0 + dx, y0 + dy};
        }
        return tiles;
    }

    private static void shuffle(final Random random, final int[][] tiles) {
        for (int index = tiles.length - 1; index > 0; index--) {
            final int swap = random.nextInt(index + 1);
            final int[] temp = tiles[index];
            tiles[index] = tiles[swap];
            tiles[swap] = temp;
        }
    }

    private static void populate(final DividerGeometry geometry, final int[][] tiles) {
        geometry.clear();
        for (final int[] tile : tiles) {
            geometry.add(tile[0], tile[1], tile[2], tile[3]);
        }
    }

    private static DividerGeometry.Rectangles assertMatchesOracle(
            final int[][] tiles, final int owners, final int thickness) {
        final DividerGeometry geometry = new DividerGeometry();
        populate(geometry, tiles);
        final DividerGeometry.Rectangles actual = new DividerGeometry.Rectangles();
        final DividerGeometry.Rectangles expected = new DividerGeometry.Rectangles();
        geometry.edges(owners, thickness, actual);
        oracleEdges(tiles, owners, thickness, expected);
        assertRectanglesEqual(actual, expected, "n=" + tiles.length + " owners=" + owners);
        return actual;
    }

    private static void assertRectanglesEqual(
            final DividerGeometry.Rectangles actual,
            final DividerGeometry.Rectangles expected,
            final String label) {
        assertThat(actual.size()).as(label + " count").isEqualTo(expected.size());
        for (int index = 0; index < expected.size(); index++) {
            assertThat(actual.get(index))
                    .as(label + " segment[" + index + "]")
                    .isEqualTo(expected.get(index));
        }
    }

    private static void oracleEdges(
            final int[][] tiles,
            final int owners,
            final int thickness,
            final DividerGeometry.Rectangles segments) {
        segments.clear();
        for (int ownerIndex = 0; ownerIndex < owners; ownerIndex++) {
            final int[] owner = tiles[ownerIndex];
            oracleCollect(tiles, owner, true, thickness, segments);
            oracleCollect(tiles, owner, false, thickness, segments);
        }
    }

    private static void oracleCollect(
            final int[][] tiles,
            final int[] owner,
            final boolean isLength,
            final int thickness,
            final DividerGeometry.Rectangles segments) {
        final int start = isLength ? owner[0] : owner[1];
        final int end = isLength ? owner[2] : owner[3];
        final int ownerBandStart = isLength ? owner[1] : owner[0];
        final int ownerBandEnd = isLength ? owner[3] : owner[2];
        for (final int[] neighbour : tiles) {
            final int nextStart = isLength ? neighbour[0] : neighbour[1];
            final int nextEnd = isLength ? neighbour[2] : neighbour[3];
            if (!CellEdges.isAcrossTheEndEdge(start, end, nextStart, nextEnd)) continue;
            if (!CellEdges.isAGap(end, nextStart)) continue;
            final int bandStart = Math.max(ownerBandStart, isLength ? neighbour[1] : neighbour[0]);
            final int bandEnd = Math.min(ownerBandEnd, isLength ? neighbour[3] : neighbour[2]);
            if (!CellEdges.isAnOverlap(bandStart, bandEnd)) continue;
            if (oracleOccupied(
                    tiles, isLength, start, end, nextStart, nextEnd, bandStart, bandEnd)) {
                continue;
            }
            final int edge = CellDivider.getDividerStart(end, nextStart, thickness);
            if (isLength) {
                segments.add(edge, bandStart, edge + thickness, bandEnd);
            } else {
                segments.add(bandStart, edge, bandEnd, edge + thickness);
            }
        }
    }

    private static boolean oracleOccupied(
            final int[][] tiles,
            final boolean isLength,
            final int start,
            final int end,
            final int nextStart,
            final int nextEnd,
            final int bandStart,
            final int bandEnd) {
        for (final int[] item : tiles) {
            final int itemStart = isLength ? item[0] : item[1];
            final int itemEnd = isLength ? item[2] : item[3];
            if (!CellEdges.isInTheGap(start, end, nextStart, nextEnd, itemStart, itemEnd)) continue;
            final int itemBandStart = isLength ? item[1] : item[0];
            final int itemBandEnd = isLength ? item[3] : item[2];
            if (CellEdges.reachesTheBand(bandStart, bandEnd, itemBandStart, itemBandEnd)) {
                return true;
            }
        }
        return false;
    }
}
