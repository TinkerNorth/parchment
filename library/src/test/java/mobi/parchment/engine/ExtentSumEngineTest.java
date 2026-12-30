// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import org.junit.Test;

public final class ExtentSumEngineTest {
    private static final long MEMORY_BUDGET_BYTES = 15L * 1024L;

    @Test
    public void sparseDeltaEmptyStateUsesZeroBytesAndReturnsZero() {
        final ExtentSumEngine.SparseDeltaIndex deltas = new ExtentSumEngine.SparseDeltaIndex();
        assertThat(deltas.entryCount()).isZero();
        assertThat(deltas.estimatedBytes()).isZero();
        assertThat(deltas.deltaAt(0)).isZero();
        assertThat(deltas.deltaAt(999_999)).isZero();
        assertThat(deltas.deltaAt(-1)).isZero();
        assertThat(deltas.prefixSum(0)).isZero();
        assertThat(deltas.prefixSum(1)).isZero();
        assertThat(deltas.prefixSum(Integer.MAX_VALUE)).isZero();
        assertThat(deltas.checkInvariants()).isTrue();
    }

    @Test
    public void sparseDeltaAddMergeAndCancelToZeroRestoresZeroBytes() {
        final ExtentSumEngine.SparseDeltaIndex deltas = new ExtentSumEngine.SparseDeltaIndex();
        assertThat(deltas.addDelta(0, 0L)).isTrue();
        assertThat(deltas.addDelta(-1, 5L)).isFalse();
        assertThat(deltas.entryCount()).isZero();
        assertThat(deltas.estimatedBytes()).isZero();

        assertThat(deltas.addDelta(0, 17L)).isTrue();
        assertThat(deltas.addDelta(0, -5L)).isTrue();
        assertThat(deltas.addDelta(Integer.MAX_VALUE, -42L)).isTrue();
        assertThat(deltas.entryCount()).isEqualTo(2);
        assertThat(deltas.deltaAt(0)).isEqualTo(12L);
        assertThat(deltas.deltaAt(Integer.MAX_VALUE)).isEqualTo(-42L);
        assertThat(deltas.prefixSum(0)).isZero();
        assertThat(deltas.prefixSum(1)).isEqualTo(12L);
        assertThat(deltas.prefixSum(Integer.MAX_VALUE)).isEqualTo(12L);
        assertThat(deltas.checkInvariants()).isTrue();

        assertThat(deltas.addDelta(0, -12L)).isTrue();
        assertThat(deltas.entryCount()).isEqualTo(1);
        assertThat(deltas.deltaAt(0)).isZero();
        assertThat(deltas.prefixSum(Integer.MAX_VALUE)).isZero();
        assertThat(deltas.checkInvariants()).isTrue();

        assertThat(deltas.addDelta(Integer.MAX_VALUE, 42L)).isTrue();
        assertThat(deltas.entryCount()).isZero();
        assertThat(deltas.estimatedBytes()).isZero();
        assertThat(deltas.checkInvariants()).isTrue();
    }

    @Test
    public void sparseDeltaRejectsSigned64BitOverflowAndLongMinValueWithoutMutating() {
        final ExtentSumEngine.SparseDeltaIndex deltas = new ExtentSumEngine.SparseDeltaIndex();
        assertThat(deltas.addDelta(0, Long.MIN_VALUE)).isTrue();
        assertThat(deltas.addDelta(0, -1L)).isFalse();
        assertThat(deltas.addDelta(1, -1L)).isFalse();
        assertThat(deltas.entryCount()).isEqualTo(1);
        assertThat(deltas.deltaAt(0)).isEqualTo(Long.MIN_VALUE);
        assertThat(deltas.checkInvariants()).isTrue();

        assertThat(deltas.addDelta(5, Long.MAX_VALUE)).isTrue();
        assertThat(deltas.addDelta(5, 1L)).isFalse();
        assertThat(deltas.addDelta(6, 1L)).isFalse();
        assertThat(deltas.entryCount()).isEqualTo(2);
        assertThat(deltas.prefixSum(1)).isEqualTo(Long.MIN_VALUE);
        assertThat(deltas.prefixSum(6)).isEqualTo(-1L);
        assertThat(deltas.checkInvariants()).isTrue();

        deltas.clearRange(0, 1);
        assertThat(deltas.addDelta(1, -1L)).isTrue();
        assertThat(deltas.prefixSum(6)).isEqualTo(Long.MAX_VALUE - 1L);
        assertThat(deltas.checkInvariants()).isTrue();
    }

    @Test
    public void sparseDeltaPrefixSumAndClearRangeHandleBoundariesAndMultiLeafTrees() {
        final ExtentSumEngine.SparseDeltaIndex deltas = new ExtentSumEngine.SparseDeltaIndex();
        for (int index = 0; index < 200; index++) {
            final int position = index * 5_000;
            final long delta = (index % 2 == 0) ? (index + 1L) : -(index + 1L);
            assertThat(deltas.addDelta(position, delta)).isTrue();
        }
        assertThat(deltas.entryCount()).isEqualTo(200);
        assertThat(deltas.checkInvariants()).isTrue();

        long expectedSum = 0L;
        for (int index = 0; index < 200; index++) {
            final int position = index * 5_000;
            final long delta = (index % 2 == 0) ? (index + 1L) : -(index + 1L);
            assertThat(deltas.deltaAt(position)).isEqualTo(delta);
            assertThat(deltas.prefixSum(position)).isEqualTo(expectedSum);
            expectedSum += delta;
            assertThat(deltas.prefixSum(position + 1)).isEqualTo(expectedSum);
        }

        // Clear a middle range spanning multiple leaves [25 * 5000, 175 * 5000).
        deltas.clearRange(25 * 5_000, 175 * 5_000);
        assertThat(deltas.entryCount()).isEqualTo(50);
        assertThat(deltas.checkInvariants()).isTrue();
        long remainingSum = 0L;
        for (int index = 0; index < 200; index++) {
            final int position = index * 5_000;
            final long expectedDelta =
                    (index >= 25 && index < 175)
                            ? 0L
                            : ((index % 2 == 0) ? (index + 1L) : -(index + 1L));
            assertThat(deltas.deltaAt(position)).isEqualTo(expectedDelta);
            assertThat(deltas.prefixSum(position)).isEqualTo(remainingSum);
            remainingSum += expectedDelta;
            assertThat(deltas.prefixSum(position + 1)).isEqualTo(remainingSum);
        }

        // Clearing everything returns to 0 bytes.
        deltas.clearRange(0, Integer.MAX_VALUE);
        assertThat(deltas.entryCount()).isZero();
        assertThat(deltas.estimatedBytes()).isZero();
        assertThat(deltas.checkInvariants()).isTrue();
    }

    @Test
    public void sparseDeltaOneMillionRowSparseMemoryStaysUnder15Kb() {
        final ExtentSumEngine.SparseDeltaIndex deltas = new ExtentSumEngine.SparseDeltaIndex();
        final int totalRows = 1_000_000;
        final int patchedCount = 128;
        final int stride = totalRows / patchedCount;
        long totalDelta = 0L;
        for (int index = 0; index < patchedCount; index++) {
            final int position = index * stride + 17;
            final long delta = (index % 3 == 0) ? -13L : 29L;
            assertThat(deltas.addDelta(position, delta)).isTrue();
            totalDelta += delta;
        }
        assertThat(deltas.entryCount()).isEqualTo(patchedCount);
        assertThat(deltas.estimatedBytes()).isLessThan(MEMORY_BUDGET_BYTES);
        assertThat(deltas.prefixSum(totalRows)).isEqualTo(totalDelta);
        assertThat(deltas.checkInvariants()).isTrue();
    }

    @Test
    public void sparseDeltaRandomizedFuzzingMatchesFlatReferenceArray() {
        final int size = 1024;
        final long[] reference = new long[size];
        final ExtentSumEngine.SparseDeltaIndex deltas = new ExtentSumEngine.SparseDeltaIndex();
        final Random random = new Random(0x5EED1337L);

        for (int step = 0; step < 5_000; step++) {
            final int op = random.nextInt(10);
            if (op < 6) {
                final int pos = random.nextInt(size);
                final long delta =
                        (op == 5 && reference[pos] != 0L)
                                ? -reference[pos]
                                : (random.nextInt(41) - 20);
                reference[pos] += delta;
                assertThat(deltas.addDelta(pos, delta)).isTrue();
            } else if (op < 8) {
                final int a = random.nextInt(size + 1);
                final int b = random.nextInt(size + 1);
                final int start = Math.min(a, b);
                final int end = Math.max(a, b);
                for (int index = start; index < end; index++) {
                    reference[index] = 0L;
                }
                deltas.clearRange(start, end);
            } else {
                final int pos = random.nextInt(size);
                assertThat(deltas.deltaAt(pos)).isEqualTo(reference[pos]);
            }

            if (step % 50 == 0) {
                assertThat(deltas.checkInvariants()).isTrue();
                long running = 0L;
                int nonZero = 0;
                for (int index = 0; index < size; index++) {
                    assertThat(deltas.deltaAt(index)).isEqualTo(reference[index]);
                    assertThat(deltas.prefixSum(index)).isEqualTo(running);
                    running += reference[index];
                    if (reference[index] != 0L) {
                        nonZero++;
                    }
                }
                assertThat(deltas.prefixSum(size)).isEqualTo(running);
                assertThat(deltas.entryCount()).isEqualTo(nonZero);
                if (nonZero == 0) {
                    assertThat(deltas.estimatedBytes()).isZero();
                }
            }
        }
    }

    @Test
    public void runTreeEmptyAndBoundaryQueriesAreExact() {
        final ExtentSumEngine tree = new ExtentSumEngine();
        assertThat(tree.rowCount()).isZero();
        assertThat(tree.runCount()).isZero();
        assertThat(tree.totalExtent()).isZero();
        assertThat(tree.estimatedBytes()).isZero();
        assertThat(tree.start(0)).isZero();
        assertThat(tree.start(1)).isEqualTo(-1L);
        assertThat(tree.start(-1)).isEqualTo(-1L);
        assertThat(tree.stepAt(0)).isEqualTo(-1L);
        assertThat(tree.find(0L)).isEqualTo(-1);
        assertThat(tree.find(100L)).isEqualTo(-1);
        assertThat(tree.checkInvariants()).isTrue();
    }

    @Test
    public void runTreeOneMillionPiecewiseUniformRowsStayUnder15Kb() {
        final ExtentSumEngine tree = new ExtentSumEngine();
        final int sectionCount = 50;
        final int rowsPerSection = 20_000;
        final long[] sectionSteps = new long[sectionCount];
        long expectedTotal = 0L;
        for (int section = 0; section < sectionCount; section++) {
            final long step = 32L + (section % 7) * 16L;
            sectionSteps[section] = step;
            for (int row = 0; row < rowsPerSection; row++) {
                assertThat(tree.appendRun(1, step)).isTrue();
            }
            expectedTotal += (long) rowsPerSection * step;
        }
        assertThat(tree.rowCount()).isEqualTo(1_000_000);
        assertThat(tree.runCount()).isEqualTo(sectionCount);
        assertThat(tree.totalExtent()).isEqualTo(expectedTotal);
        assertThat(tree.estimatedBytes()).isLessThan(MEMORY_BUDGET_BYTES);
        assertThat(tree.checkInvariants()).isTrue();

        long offset = 0L;
        for (int section = 0; section < sectionCount; section++) {
            final int firstRow = section * rowsPerSection;
            final int midRow = firstRow + rowsPerSection / 2;
            final long step = sectionSteps[section];
            assertThat(tree.start(firstRow)).isEqualTo(offset);
            assertThat(tree.start(midRow)).isEqualTo(offset + (long) (rowsPerSection / 2) * step);
            assertThat(tree.find(offset + 1L)).isEqualTo(firstRow);
            assertThat(tree.find(offset + step)).isEqualTo(firstRow);
            assertThat(tree.find(offset + step + 1L)).isEqualTo(firstRow + 1);
            offset += (long) rowsPerSection * step;
        }
        assertThat(tree.start(1_000_000)).isEqualTo(expectedTotal);
        assertThat(tree.find(expectedTotal)).isEqualTo(999_999);
        assertThat(tree.find(expectedTotal + 1_000L)).isEqualTo(999_999);
        assertThat(tree.find(0L)).isZero();
        assertThat(tree.find(-50L)).isZero();

        // Patch one interior row -> splits 1 run into 3, then restoring coalesces back to 50.
        final int patchedRow = 500_000 + 7_777;
        final long originalStep = tree.stepAt(patchedRow);
        assertThat(tree.setStep(patchedRow, originalStep + 19L)).isTrue();
        assertThat(tree.runCount()).isEqualTo(sectionCount + 2);
        assertThat(tree.totalExtent()).isEqualTo(expectedTotal + 19L);
        assertThat(tree.estimatedBytes()).isLessThan(MEMORY_BUDGET_BYTES);
        assertThat(tree.checkInvariants()).isTrue();

        assertThat(tree.setStep(patchedRow, originalStep)).isTrue();
        assertThat(tree.runCount()).isEqualTo(sectionCount);
        assertThat(tree.totalExtent()).isEqualTo(expectedTotal);
        assertThat(tree.checkInvariants()).isTrue();
    }

    @Test
    public void runTreeSetStepCoalescesAcrossLeafBoundaries() {
        final ExtentSumEngine tree = new ExtentSumEngine();
        final int runs = 120;
        for (int index = 0; index < runs; index++) {
            final long step = (index % 2 == 0) ? 40L : 80L;
            assertThat(tree.appendRun(1, step)).isTrue();
        }
        assertThat(tree.rowCount()).isEqualTo(runs);
        assertThat(tree.runCount()).isEqualTo(runs);
        assertThat(tree.checkInvariants()).isTrue();

        // Flip every odd row from 80 to 40 -> entire tree collapses into 1 single run!
        for (int index = 1; index < runs; index += 2) {
            assertThat(tree.setStep(index, 40L)).isTrue();
            assertThat(tree.checkInvariants()).isTrue();
        }
        assertThat(tree.runCount()).isEqualTo(1);
        assertThat(tree.rowCount()).isEqualTo(runs);
        assertThat(tree.totalExtent()).isEqualTo(runs * 40L);
        assertThat(tree.start(runs)).isEqualTo(runs * 40L);
        assertThat(tree.find(runs * 40L)).isEqualTo(runs - 1);
    }

    @Test
    public void runTreeInvalidateAndTruncateWorkIncrementally() {
        final ExtentSumEngine tree = new ExtentSumEngine();
        final long[] backing = new long[500];
        for (int index = 0; index < backing.length; index++) {
            backing[index] = 30L + (index / 25) * 5L;
            assertThat(tree.appendRun(1, backing[index])).isTrue();
        }
        assertThat(tree.checkInvariants()).isTrue();

        final ArraySteps source = new ArraySteps(0, backing);
        backing[100] = 777L;
        backing[101] = 777L;
        assertThat(tree.invalidateRange(100, 102, source)).isTrue();
        assertThat(source.mReads).isEqualTo(2);
        assertThat(tree.stepAt(100)).isEqualTo(777L);
        assertThat(tree.stepAt(101)).isEqualTo(777L);
        assertThat(tree.checkInvariants()).isTrue();

        // Failed StepSource in invalidateRange leaves tree intact.
        final long totalBeforeFailure = tree.totalExtent();
        assertThat(tree.invalidateRange(10, 15, new ArraySteps(10, 50L, 50L, 0L, 50L, 50L)))
                .isFalse();
        assertThat(tree.totalExtent()).isEqualTo(totalBeforeFailure);
        assertThat(tree.checkInvariants()).isTrue();

        tree.truncate(50);
        assertThat(tree.rowCount()).isEqualTo(50);
        assertThat(tree.totalExtent()).isEqualTo(25L * 30L + 25L * 35L);
        assertThat(tree.checkInvariants()).isTrue();

        tree.truncate(0);
        assertThat(tree.rowCount()).isZero();
        assertThat(tree.estimatedBytes()).isZero();
        assertThat(tree.checkInvariants()).isTrue();
    }

    @Test
    public void runTreeInvalidateRangeAbortsCleanlyOnReentrantClearOrTruncate() {
        final ExtentSumEngine cleared = new ExtentSumEngine();
        for (int index = 0; index < 80; index++) {
            assertThat(cleared.appendRun(1, 32L + (index % 3) * 8L)).isTrue();
        }
        assertThat(cleared.invalidateRange(10, 20, new ClearingSteps(cleared))).isFalse();
        assertThat(cleared.rowCount()).isZero();
        assertThat(cleared.checkInvariants()).isTrue();

        final ExtentSumEngine truncated = new ExtentSumEngine();
        for (int index = 0; index < 80; index++) {
            assertThat(truncated.appendRun(1, 32L + (index % 3) * 8L)).isTrue();
        }
        assertThat(truncated.invalidateRange(10, 20, new TruncatingSteps(truncated))).isFalse();
        assertThat(truncated.rowCount()).isEqualTo(5);
        assertThat(truncated.checkInvariants()).isTrue();
    }

    @Test
    public void runTreeSixtyFourBitOverflowSafety() {
        final ExtentSumEngine tree = new ExtentSumEngine();
        final long hugeStep = (long) Integer.MAX_VALUE + 123L;
        assertThat(tree.appendRun(1_000_000, hugeStep)).isTrue();
        final long expectedTotal = 1_000_000L * hugeStep;
        assertThat(tree.totalExtent()).isEqualTo(expectedTotal);
        assertThat(tree.start(500_000)).isEqualTo(500_000L * hugeStep);
        assertThat(tree.find(500_000L * hugeStep)).isEqualTo(499_999);
        assertThat(tree.find(500_000L * hugeStep + 1L)).isEqualTo(500_000);
        assertThat(tree.checkInvariants()).isTrue();

        // Overflowing appendRun and setStep are rejected without mutating the tree.
        assertThat(tree.appendRun(1, Long.MAX_VALUE)).isFalse();
        assertThat(tree.appendRun(10, Long.MAX_VALUE / 5L)).isFalse();
        assertThat(tree.appendRun(Integer.MAX_VALUE, 1L)).isFalse();
        assertThat(tree.setStep(0, Long.MAX_VALUE)).isFalse();
        assertThat(tree.rowCount()).isEqualTo(1_000_000);
        assertThat(tree.totalExtent()).isEqualTo(expectedTotal);
        assertThat(tree.checkInvariants()).isTrue();
    }

    @Test
    public void runTreeRandomizedFuzzingMatchesReferenceList() {
        final ExtentSumEngine tree = new ExtentSumEngine();
        final List<Long> reference = new ArrayList<Long>();
        final Random random = new Random(0xCAFEBABEL);
        final long[] palette = new long[] {19L, 32L, 48L, 70L, 128L};

        for (int iteration = 0; iteration < 2_500; iteration++) {
            final int op = random.nextInt(100);
            if (reference.isEmpty() || (op < 40 && reference.size() < 2_000)) {
                final int len = 1 + random.nextInt(12);
                final long step = palette[random.nextInt(palette.length)];
                assertThat(tree.appendRun(len, step)).isTrue();
                for (int index = 0; index < len; index++) {
                    reference.add(step);
                }
            } else if (op < 70) {
                final int pos = random.nextInt(reference.size());
                final long step = palette[random.nextInt(palette.length)];
                assertThat(tree.setStep(pos, step)).isTrue();
                reference.set(pos, step);
            } else if (op < 90) {
                final int start = random.nextInt(reference.size());
                final int len = 1 + random.nextInt(Math.min(20, reference.size() - start));
                final long[] replacements = new long[len];
                for (int index = 0; index < len; index++) {
                    replacements[index] = palette[random.nextInt(palette.length)];
                    reference.set(start + index, replacements[index]);
                }
                assertThat(
                                tree.invalidateRange(
                                        start, start + len, new ArraySteps(start, replacements)))
                        .isTrue();
            } else {
                final int newSize = random.nextInt(reference.size() + 1);
                tree.truncate(newSize);
                while (reference.size() > newSize) {
                    reference.remove(reference.size() - 1);
                }
            }

            if (iteration % 25 == 0) {
                assertMatchesReference(tree, reference);
            }
        }
        assertMatchesReference(tree, reference);
    }

    private static void assertMatchesReference(
            final ExtentSumEngine tree, final List<Long> reference) {
        assertThat(tree.checkInvariants()).isTrue();
        assertThat(tree.rowCount()).isEqualTo(reference.size());
        long offset = 0L;
        for (int index = 0; index < reference.size(); index++) {
            final long step = reference.get(index);
            assertThat(tree.start(index)).isEqualTo(offset);
            assertThat(tree.stepAt(index)).isEqualTo(step);
            assertThat(tree.find(offset + 1L)).isEqualTo(index);
            assertThat(tree.find(offset + step)).isEqualTo(index);
            offset += step;
        }
        assertThat(tree.start(reference.size())).isEqualTo(offset);
        assertThat(tree.totalExtent()).isEqualTo(offset);
        if (reference.isEmpty()) {
            assertThat(tree.find(0L)).isEqualTo(-1);
            assertThat(tree.estimatedBytes()).isZero();
        } else {
            assertThat(tree.find(-10L)).isZero();
            assertThat(tree.find(0L)).isZero();
            assertThat(tree.find(offset + 1L)).isEqualTo(reference.size() - 1);
            assertThat(tree.find(Long.MAX_VALUE)).isEqualTo(reference.size() - 1);
        }
    }

    @Test
    public void runTreePrependRunOneMillionRowsCoalescesAndGuardsOverflow() {
        final ExtentSumEngine tree = new ExtentSumEngine();
        assertThat(tree.prependRun(0, 40L)).isTrue();
        assertThat(tree.prependRun(-1, 40L)).isFalse();
        assertThat(tree.prependRun(1, 0L)).isFalse();
        assertThat(tree.prependRun(0, 0L)).isFalse();
        assertThat(tree.rowCount()).isZero();

        final int sections = 50;
        final int rowsPerSection = 20_000;
        long expectedTotal = 0L;
        for (int section = 0; section < sections; section++) {
            final long step = 32L + (section % 7) * 16L;
            assertThat(tree.appendRun(rowsPerSection, step)).isTrue();
            expectedTotal += (long) rowsPerSection * step;
        }
        assertThat(tree.rowCount()).isEqualTo(1_000_000);
        assertThat(tree.runCount()).isEqualTo(sections);
        assertThat(tree.checkInvariants()).isTrue();

        // Prepending matching step coalesces into the leftmost run.
        assertThat(tree.prependRun(100_000, 32L)).isTrue();
        expectedTotal += 100_000L * 32L;
        assertThat(tree.rowCount()).isEqualTo(1_100_000);
        assertThat(tree.runCount()).isEqualTo(sections);
        assertThat(tree.totalExtent()).isEqualTo(expectedTotal);
        assertThat(tree.estimatedBytes()).isLessThan(MEMORY_BUDGET_BYTES);
        assertThat(tree.checkInvariants()).isTrue();

        // Prepending a distinct step adds one run at index 0.
        assertThat(tree.prependRun(50_000, 77L)).isTrue();
        expectedTotal += 50_000L * 77L;
        assertThat(tree.rowCount()).isEqualTo(1_150_000);
        assertThat(tree.runCount()).isEqualTo(sections + 1);
        assertThat(tree.totalExtent()).isEqualTo(expectedTotal);
        assertThat(tree.stepAt(0)).isEqualTo(77L);
        assertThat(tree.stepAt(49_999)).isEqualTo(77L);
        assertThat(tree.stepAt(50_000)).isEqualTo(32L);
        assertThat(tree.start(50_000)).isEqualTo(50_000L * 77L);
        assertThat(tree.find(50_000L * 77L)).isEqualTo(49_999);
        assertThat(tree.find(50_000L * 77L + 1L)).isEqualTo(50_000);
        assertThat(tree.checkInvariants()).isTrue();

        // Row count overflow and sum overflow are rejected without mutation.
        final ExtentSumEngine nearMaxRows = new ExtentSumEngine();
        assertThat(nearMaxRows.appendRun(Integer.MAX_VALUE - 5, 1L)).isTrue();
        assertThat(nearMaxRows.prependRun(6, 1L)).isFalse();
        assertThat(nearMaxRows.rowCount()).isEqualTo(Integer.MAX_VALUE - 5);
        assertThat(nearMaxRows.checkInvariants()).isTrue();

        final ExtentSumEngine nearMaxSum = new ExtentSumEngine();
        assertThat(nearMaxSum.appendRun(1, Long.MAX_VALUE - 10L)).isTrue();
        assertThat(nearMaxSum.prependRun(1, 11L)).isFalse();
        assertThat(nearMaxSum.totalExtent()).isEqualTo(Long.MAX_VALUE - 10L);
        assertThat(nearMaxSum.checkInvariants()).isTrue();
    }

    @Test
    public void runTreeSplicePrependJoinsMultiHeightTreesAndCoalescesBoundary() {
        final ExtentSumEngine prefix = new ExtentSumEngine();
        final ExtentSumEngine target = new ExtentSumEngine();
        final List<Long> reference = new ArrayList<>();

        for (int index = 0; index < 120; index++) {
            final long step = (index % 2 == 0) ? 25L : 50L;
            assertThat(prefix.appendRun(2, step)).isTrue();
            reference.add(step);
            reference.add(step);
        }
        // First run of target matches last run of prefix (50L) to test cross-tree coalescing.
        for (int index = 0; index < 120; index++) {
            final long step = (index % 2 == 0) ? 50L : 75L;
            assertThat(target.appendRun(2, step)).isTrue();
            reference.add(step);
            reference.add(step);
        }

        assertThat(target.splicePrepend(target)).isFalse();
        assertThat(target.splicePrepend(null)).isTrue();
        assertThat(target.splicePrepend(new ExtentSumEngine())).isTrue();
        assertThat(target.splicePrepend(prefix)).isTrue();
        assertThat(prefix.rowCount()).isZero();
        assertThat(prefix.checkInvariants()).isTrue();
        assertMatchesReference(target, reference);
    }

    @Test
    public void sparseShiftsRemainExactAfterSplitsClearsJoinsAndOverflow() {
        final ExtentSumEngine.SparseDeltaIndex deltas = new ExtentSumEngine.SparseDeltaIndex();
        final TreeMap<Integer, Long> reference = new TreeMap<>();
        final Random random = new Random(42031L);
        for (int i = 0; i < 4096; i++) {
            final long value = (i & 1) == 0 ? 3L : -2L;
            assertThat(deltas.addDelta(i * 3, value)).isTrue();
            reference.put(i * 3, value);
        }
        for (int step = 0; step < 96; step++) {
            final int start = step % 7 == 0 ? 0 : random.nextInt(12_288);
            final int delta = step == 95 ? Integer.MAX_VALUE - 8192 : random.nextInt(80) + 1;
            deltas.shiftPositionsFrom(start, delta);
            final List<Integer> keys =
                    new ArrayList<>(reference.tailMap(start, true).descendingKeySet());
            for (final int key : keys) {
                final long value = reference.remove(key);
                if (key <= Integer.MAX_VALUE - delta) {
                    reference.put(key + delta, value);
                }
            }
            final int end = start + random.nextInt(64);
            deltas.clearRange(start, end);
            reference.subMap(start, end).clear();
            for (int i = 0; i < 20; i++) {
                final int key = random.nextInt(14_000);
                final long value = reference.getOrDefault(key, 0L);
                final long change = value == 0 ? 5L : -value;
                assertThat(deltas.addDelta(key, change)).isTrue();
                if (value == 0) {
                    reference.put(key, change);
                } else {
                    reference.remove(key);
                }
            }
            assertThat(deltas.entryCount()).isEqualTo(reference.size());
            assertThat(deltas.checkInvariants()).isTrue();
            long sum = 0L;
            for (final int key : reference.keySet()) {
                final long value = reference.get(key);
                assertThat(deltas.deltaAt(key)).isEqualTo(value);
                assertThat(deltas.prefixSum(key)).isEqualTo(sum);
                sum += value;
            }
        }
    }

    @Test
    public void shiftedSparseEntriesAtTheLastKeyKeepSeparatePositiveAndNegativeLimits() {
        final ExtentSumEngine.SparseDeltaIndex deltas = new ExtentSumEngine.SparseDeltaIndex();
        for (int position = 0; position < 64; position++) {
            final long value = position % 2 == 0 ? 1L : -1L;
            assertThat(deltas.addDelta(position, value)).isTrue();
        }
        final long positive = Long.MAX_VALUE - 32L;
        final long negative = Long.MIN_VALUE + 32L;
        assertThat(deltas.addDelta(64, positive)).isTrue();
        assertThat(deltas.addDelta(65, negative)).isTrue();

        final int last = Integer.MAX_VALUE;
        final int prepend = 7;
        final int split = 32 + prepend;
        final int shiftedLast = 65 + prepend;
        deltas.shiftPositions(prepend);
        deltas.shiftPositionsFrom(split, last - shiftedLast);
        assertThat(deltas.addDelta(split, 1L)).isFalse();
        assertThat(deltas.addDelta(split, -1L)).isFalse();
        assertThat(deltas.addDelta(last - 1, 33L)).isFalse();
        assertThat(deltas.addDelta(last, -33L)).isFalse();
        assertThat(deltas.entryCount()).isEqualTo(66);
        assertThat(deltas.deltaAt(last)).isEqualTo(negative);
        assertThat(deltas.prefixSum(last)).isEqualTo(positive);
        assertThat(deltas.checkInvariants()).isTrue();

        deltas.clearRange(last - 1, last);
        assertThat(deltas.addDelta(split, positive)).isTrue();
        assertThat(deltas.addDelta(split + 1, -1L)).isFalse();
        deltas.shiftPositionsFrom(last, 1);
        assertThat(deltas.deltaAt(last)).isZero();
        assertThat(deltas.addDelta(split + 1, negative)).isTrue();
        assertThat(deltas.prefixSum(last)).isEqualTo(-1L);
        assertThat(deltas.checkInvariants()).isTrue();
    }

    @Test
    public void sparseDeltaShiftPositionsUpdatesMultiLeafTreeAndGuardsOverflow() {
        final ExtentSumEngine.SparseDeltaIndex deltas = new ExtentSumEngine.SparseDeltaIndex();
        deltas.shiftPositions(10);
        assertThat(deltas.entryCount()).isZero();
        assertThat(deltas.checkInvariants()).isTrue();

        for (int index = 0; index < 150; index++) {
            final int pos = index * 100;
            final long delta = (index % 2 == 0) ? (index + 1L) : -(index + 1L);
            assertThat(deltas.addDelta(pos, delta)).isTrue();
        }
        deltas.shiftPositions(0);
        deltas.shiftPositions(-10);
        assertThat(deltas.deltaAt(0)).isEqualTo(1L);

        deltas.shiftPositions(500);
        assertThat(deltas.entryCount()).isEqualTo(150);
        assertThat(deltas.checkInvariants()).isTrue();
        long running = 0L;
        for (int index = 0; index < 150; index++) {
            final int shiftedPos = index * 100 + 500;
            final long expected = (index % 2 == 0) ? (index + 1L) : -(index + 1L);
            assertThat(deltas.deltaAt(shiftedPos)).isEqualTo(expected);
            assertThat(deltas.prefixSum(shiftedPos)).isEqualTo(running);
            running += expected;
            assertThat(deltas.prefixSum(shiftedPos + 1)).isEqualTo(running);
        }
        assertThat(deltas.deltaAt(0)).isZero();
        assertThat(deltas.prefixSum(500)).isZero();

        // Overflowing keys are discarded safely while safe keys shift cleanly.
        final ExtentSumEngine.SparseDeltaIndex edge = new ExtentSumEngine.SparseDeltaIndex();
        assertThat(edge.addDelta(10, 7L)).isTrue();
        assertThat(edge.addDelta(Integer.MAX_VALUE - 5, 9L)).isTrue();
        edge.shiftPositions(10);
        assertThat(edge.entryCount()).isEqualTo(1);
        assertThat(edge.deltaAt(20)).isEqualTo(7L);
        assertThat(edge.deltaAt(Integer.MAX_VALUE - 5)).isZero();
        assertThat(edge.checkInvariants()).isTrue();
    }

    @Test
    public void runTreeRandomizedPrependAndSpliceFuzzMatchesReferenceList() {
        final ExtentSumEngine tree = new ExtentSumEngine();
        final List<Long> reference = new ArrayList<>();
        final Random random = new Random(0xC0FFEE42L);
        final long[] palette = new long[] {20L, 40L, 60L, 80L, 100L};

        for (int iteration = 0; iteration < 600; iteration++) {
            final int op = random.nextInt(100);
            if (reference.isEmpty() || op < 30) {
                final int len = 1 + random.nextInt(10);
                final long step = palette[random.nextInt(palette.length)];
                assertThat(tree.prependRun(len, step)).isTrue();
                for (int index = 0; index < len; index++) {
                    reference.add(0, step);
                }
            } else if (op < 55) {
                final int runs = 1 + random.nextInt(8);
                final ExtentSumEngine prefix = new ExtentSumEngine();
                final List<Long> prefixRef = new ArrayList<>();
                for (int r = 0; r < runs; r++) {
                    final int len = 1 + random.nextInt(5);
                    final long step = palette[random.nextInt(palette.length)];
                    assertThat(prefix.appendRun(len, step)).isTrue();
                    for (int index = 0; index < len; index++) {
                        prefixRef.add(step);
                    }
                }
                assertThat(tree.splicePrepend(prefix)).isTrue();
                reference.addAll(0, prefixRef);
            } else if (op < 75) {
                final int len = 1 + random.nextInt(10);
                final long step = palette[random.nextInt(palette.length)];
                assertThat(tree.appendRun(len, step)).isTrue();
                for (int index = 0; index < len; index++) {
                    reference.add(step);
                }
            } else if (op < 90) {
                final int pos = random.nextInt(reference.size());
                final long step = palette[random.nextInt(palette.length)];
                assertThat(tree.setStep(pos, step)).isTrue();
                reference.set(pos, step);
            } else {
                final int newSize = random.nextInt(reference.size() + 1);
                tree.truncate(newSize);
                while (reference.size() > newSize) {
                    reference.remove(reference.size() - 1);
                }
            }

            if (iteration % 20 == 0) {
                assertMatchesReference(tree, reference);
            }
        }
        assertMatchesReference(tree, reference);
    }

    private static final class ArraySteps implements ExtentSumEngine.StepSource {
        private final int mStart;
        private final long[] mSteps;
        private int mReads;

        private ArraySteps(final int start, final long... steps) {
            mStart = start;
            mSteps = steps;
        }

        @Override
        public long stepAt(final int position) {
            mReads++;
            return mSteps[position - mStart];
        }
    }

    private static final class ClearingSteps implements ExtentSumEngine.StepSource {
        private final ExtentSumEngine mTree;

        private ClearingSteps(final ExtentSumEngine tree) {
            mTree = tree;
        }

        @Override
        public long stepAt(final int position) {
            if (position == 15) {
                mTree.clear();
            }
            return 48L;
        }
    }

    private static final class TruncatingSteps implements ExtentSumEngine.StepSource {
        private final ExtentSumEngine mTree;

        private TruncatingSteps(final ExtentSumEngine tree) {
            mTree = tree;
        }

        @Override
        public long stepAt(final int position) {
            if (position == 15) {
                mTree.truncate(5);
            }
            return 48L;
        }
    }
}
