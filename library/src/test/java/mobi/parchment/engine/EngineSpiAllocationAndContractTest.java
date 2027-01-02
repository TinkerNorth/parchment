// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Pure-JVM contract and zero-allocation proof suite for all 7 {@code mobi.parchment.engine.*}
 * Topology-Y SPI engines.
 *
 * <p>Runs without Robolectric under {@code -XX:-DoEscapeAnalysis} and proves {@code 0 B/op}
 * steady-state heap allocation on hot paths, including 10,000-item Masonry and Justified visible
 * window queries.
 */
public final class EngineSpiAllocationAndContractTest {
    private static final int WARMUP_RUNS = 500;
    private static final int MEASUREMENT_TRIALS = 5;
    private static final int CANARY_WARMUP = 25_000;
    private static final int CANARY_MEASURED = 128;

    private static MethodHandle sGetAllocatedBytes;
    private static long sReadCostBytes;
    private static volatile long sSink;

    private static final class NonEscapingCanaryBox {
        final int mA;
        final int mB;

        NonEscapingCanaryBox(final int a, final int b) {
            mA = a;
            mB = b;
        }
    }

    @BeforeClass
    public static void setUpAllocationMeasurement() throws Throwable {
        for (final Field field : ExtentSumEngine.class.getDeclaredFields()) {
            assertFalse(
                    "ExtentSumEngine carries $jacocoData; allocation laws must run via"
                            + " testDebugAllocationLaws without JaCoCo instrumentation",
                    "$jacocoData".equals(field.getName()));
        }
        try {
            Class.forName("org.jacoco.agent.rt.RT");
            fail(
                    "JaCoCo runtime agent (org.jacoco.agent.rt.RT) is active; allocation laws"
                            + " must run via testDebugAllocationLaws without JaCoCo"
                            + " instrumentation");
        } catch (final ClassNotFoundException expected) {
            // Expected: JVM is uninstrumented.
        }
        final Class<?> factoryClass = Class.forName("java.lang.management.ManagementFactory");
        final Object rawBean = factoryClass.getMethod("getThreadMXBean").invoke(null);
        final Class<?> sunBeanClass = Class.forName("com.sun.management.ThreadMXBean");
        assertTrue(sunBeanClass.isInstance(rawBean));
        final boolean supported =
                (Boolean)
                        sunBeanClass.getMethod("isThreadAllocatedMemorySupported").invoke(rawBean);
        assertTrue(supported);
        final boolean enabled =
                (Boolean) sunBeanClass.getMethod("isThreadAllocatedMemoryEnabled").invoke(rawBean);
        if (!enabled) {
            sunBeanClass
                    .getMethod("setThreadAllocatedMemoryEnabled", boolean.class)
                    .invoke(rawBean, Boolean.TRUE);
        }
        final Method getter = sunBeanClass.getMethod("getCurrentThreadAllocatedBytes");
        sGetAllocatedBytes = MethodHandles.publicLookup().unreflect(getter).bindTo(rawBean);

        sSink ^= currentThreadAllocatedBytes();
        long minCost = Long.MAX_VALUE;
        for (int i = 0; i < 64; i++) {
            final long before = currentThreadAllocatedBytes();
            final long after = currentThreadAllocatedBytes();
            final long delta = Math.max(0L, after - before);
            if (delta < minCost) {
                minCost = delta;
            }
        }
        sReadCostBytes = minCost;
    }

    private static long currentThreadAllocatedBytes() {
        try {
            return (long) sGetAllocatedBytes.invokeExact();
        } catch (final Throwable t) {
            throw new AssertionError("Failed to read thread allocated bytes", t);
        }
    }

    private static long fewestAllocatedBytes(final int trials, final Runnable workload) {
        long minBytes = Long.MAX_VALUE;
        for (int trial = 0; trial < trials; trial++) {
            final long before = currentThreadAllocatedBytes();
            workload.run();
            final long after = currentThreadAllocatedBytes();
            final long allocated = Math.max(0L, (after - before) - sReadCostBytes);
            if (allocated < minBytes) {
                minBytes = allocated;
            }
        }
        return minBytes;
    }

    private static void assertZeroBytesAllocated(final String label, final Runnable workload) {
        for (int i = 0; i < WARMUP_RUNS; i++) {
            workload.run();
        }
        final long bytes = fewestAllocatedBytes(MEASUREMENT_TRIALS, workload);
        assertEquals(label + " must allocate 0 B/op", 0L, bytes);
    }

    @Test
    public void sparseIndexSplitsAllocateOnlyTheRetainedNodesAndColumns() {
        final int entries = 4096;
        final ExtentSumEngine.SparseDeltaIndex index = new ExtentSumEngine.SparseDeltaIndex();
        final Runnable fill =
                () -> {
                    index.clear();
                    for (int i = 0; i < entries; i++) {
                        if (!index.addDelta(i, i + 1L)) throw new AssertionError(i);
                    }
                };
        fill.run();
        final long bytes = fewestAllocatedBytes(MEASUREMENT_TRIALS, fill);
        assertTrue(index.checkInvariants());
        assertEquals(entries, index.entryCount());
        assertEquals((long) entries * (entries + 1) / 2, index.prefixSum(entries));
        // Allow per-VM header and alignment differences, but not two extra columns per split.
        final long retained = index.estimatedBytes();
        assertTrue(
                "Allocated " + bytes + " bytes for " + retained + " retained",
                bytes <= retained + retained / 4);
    }

    @Test
    public void escapeAnalysisDisabledCanary() {
        long acc = 0L;
        for (int i = 0; i < CANARY_WARMUP; i++) {
            final NonEscapingCanaryBox box = new NonEscapingCanaryBox(i, i ^ 0x3333);
            acc += box.mA + box.mB;
        }
        sSink ^= acc;
        final long allocated =
                fewestAllocatedBytes(
                        MEASUREMENT_TRIALS,
                        () -> {
                            long local = 0L;
                            for (int i = 0; i < CANARY_MEASURED; i++) {
                                final NonEscapingCanaryBox box =
                                        new NonEscapingCanaryBox(i, i ^ 0x3333);
                                local += box.mA + box.mB;
                            }
                            sSink ^= local;
                        });
        assertTrue("Expected > 0 B with -XX:-DoEscapeAnalysis, got " + allocated, allocated > 0L);
    }

    private static final class ColdMasonryAnchor implements Runnable {
        private static final int COUNT = 96;
        private static final int MAX_BYTES = 10 * 1024;

        @Override
        public void run() {
            final SpatialIndexEngine engine = SpatialIndexEngine.masonry(null, 1080, 3, 21, 21);
            engine.ensurePosition(COUNT - 1, COUNT);
            sSink ^= engine.totalExtent();
        }
    }

    @Test
    public void masonryColdAnchorLimitsTransientCopies() {
        final Runnable restore = new ColdMasonryAnchor();
        restore.run();
        final long bytes = fewestAllocatedBytes(MEASUREMENT_TRIALS, restore);
        // Include all four position arrays, lane indexes and headers, allowing for VM alignment.
        assertTrue(
                "Cold anchor allocated " + bytes + " bytes", bytes <= ColdMasonryAnchor.MAX_BYTES);
    }

    @Test
    public void masonryInitialCapacityHintMatchesDefaultAndEliminatesGrowthCopies() {
        final int count = 256;
        final float[] ratios = new float[count];
        for (int i = 0; i < count; i++) {
            ratios[i] = (60 + (i * 37) % 121) / 100f;
        }
        final SpatialIndexEngine.AspectRatioLookup lookup = pos -> ratios[pos];
        final SpatialIndexEngine baseline = SpatialIndexEngine.masonry(lookup, 840, 3, 21, 21);
        final SpatialIndexEngine hinted =
                SpatialIndexEngine.masonry(lookup, 840, 3, 21, 21, null, count);
        baseline.ensurePosition(count - 1, count);
        hinted.ensurePosition(count - 1, count);
        assertEquals(baseline.packedCount(), hinted.packedCount());
        assertEquals(baseline.totalExtent(), hinted.totalExtent());
        assertEquals(baseline.knownRowCount(), hinted.knownRowCount());
        for (int pos = 0; pos < count; pos++) {
            assertEquals(baseline.itemStart(pos), hinted.itemStart(pos));
            assertEquals(baseline.itemEnd(pos), hinted.itemEnd(pos));
            assertEquals(baseline.itemCrossStart(pos), hinted.itemCrossStart(pos));
            assertEquals(baseline.itemCrossSize(pos), hinted.itemCrossSize(pos));
            assertEquals(baseline.itemLane(pos), hinted.itemLane(pos));
            assertEquals(baseline.itemRow(pos), hinted.itemRow(pos));
        }
        final Runnable defaultPack =
                () -> {
                    final SpatialIndexEngine engine =
                            SpatialIndexEngine.masonry(lookup, 840, 3, 21, 21);
                    engine.ensurePosition(count - 1, count);
                    sSink ^= engine.totalExtent();
                };
        final Runnable hintedPack =
                () -> {
                    final SpatialIndexEngine engine =
                            SpatialIndexEngine.masonry(lookup, 840, 3, 21, 21, null, count);
                    engine.ensurePosition(count - 1, count);
                    sSink ^= engine.totalExtent();
                };
        defaultPack.run();
        hintedPack.run();
        final long defaultBytes = fewestAllocatedBytes(MEASUREMENT_TRIALS, defaultPack);
        final long hintedBytes = fewestAllocatedBytes(MEASUREMENT_TRIALS, hintedPack);
        assertTrue(
                "Expected initialCapacity hint ("
                        + hintedBytes
                        + " B) to allocate strictly fewer bytes than default ("
                        + defaultBytes
                        + " B)",
                hintedBytes < defaultBytes);
    }

    @Test
    public void masonryHeapPreservesTiesAndExclusiveEdgesAcrossPrefixRebuilds() {
        final int columns = 6;
        final int count = 384;
        final int pitch = 103;
        final SpatialIndexEngine engine = SpatialIndexEngine.masonry(null, 600, columns, 0, 3);
        engine.ensurePosition(71, count);
        assertEquals(72, engine.packedCount());
        engine.ensureThrough(24L * pitch, count);
        assertEquals(24 * columns, engine.packedCount());
        final int inLane = engine.positionInLane(4, 30, count);
        assertEquals(30 * columns + 4, inLane);
        engine.ensurePosition(count - 1, count);
        engine.invalidateRange(63, 65, false);
        engine.ensureThrough(Long.MAX_VALUE, count);
        engine.invalidateFrom(128);
        engine.ensurePosition(count - 1, count);
        for (int index = 0; index < count; index++) {
            final int row = index / columns;
            assertEquals(index % columns, engine.itemLane(index));
            assertEquals(row, engine.itemRow(index));
            assertEquals((long) row * pitch, engine.itemStart(index));
        }
    }

    private static final class InterruptedRatios implements SpatialIndexEngine.AspectRatioLookup {
        private int mNext;

        @Override
        public float getItemAspectRatio(final int position) {
            assertEquals(mNext, position);
            if (position == 9) {
                return Float.NaN;
            }
            mNext++;
            return 1f;
        }
    }

    @Test
    public void masonryDistantAnchorCannotForceAllocationPastAnEarlyFailure() {
        final InterruptedRatios lookup = new InterruptedRatios();
        final SpatialIndexEngine engine = SpatialIndexEngine.masonry(lookup, 1080, 3, 0, 0);
        try {
            engine.ensurePosition(Integer.MAX_VALUE - 1, Integer.MAX_VALUE);
            throw new AssertionError("Invalid ratio was accepted");
        } catch (final IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("position 9"));
        }
        assertEquals(9, engine.packedCount());
        assertEquals(1080L, engine.totalExtent());
        assertEquals(8, engine.positionInLane(2, 2, 9));
    }

    private enum LookupAction {
        RESET,
        SHRINK,
        PACK,
        PACK_AGAIN,
        QUERY,
        HOST_FAILURE,
        DROP_LOOKAHEAD,
        REWIND_HORIZON,
        PACK_CACHED_TAIL
    }

    private static final class ReentrantRatios implements SpatialIndexEngine.AspectRatioLookup {
        private final IllegalStateException mStale = new IllegalStateException();
        private SpatialIndexEngine mEngine;
        private int mTrigger;
        private LookupAction mAction;

        void arm(final SpatialIndexEngine engine, final int trigger, final LookupAction action) {
            mEngine = engine;
            mTrigger = trigger;
            mAction = action;
        }

        void expectAbort(
                final SpatialIndexEngine engine, final int trigger, final LookupAction action) {
            arm(engine, trigger, action);
            try {
                engine.ensurePosition(11, 12);
                throw new AssertionError("Accepted " + action + " during ratio lookup");
            } catch (final IllegalStateException expected) {
                assertNull(mAction);
                if (action == LookupAction.HOST_FAILURE) {
                    assertSame(mStale, expected);
                }
            }
        }

        @Override
        public float getItemAspectRatio(final int position) {
            if (position != mTrigger || mAction == null) {
                return 1f;
            }
            final LookupAction action = mAction;
            mAction = null;
            switch (action) {
                case RESET:
                    mEngine.invalidateFrom(0);
                    break;
                case SHRINK:
                    assertEquals(960L, mEngine.itemEnd(7));
                    mEngine.invalidateFrom(3);
                    break;
                case PACK:
                    // The first nested request is allowed. Reject further recursion.
                    mAction = LookupAction.PACK_AGAIN;
                    mEngine.ensurePosition(position, 12);
                    break;
                case PACK_AGAIN:
                    mEngine.ensurePosition(position, 12);
                    break;
                case QUERY:
                    assertEquals(2, mEngine.queryVisible(361L, 479L, 12));
                    assertEquals(6, mEngine.visiblePosition(0));
                    assertEquals(7, mEngine.visiblePosition(1));
                    break;
                case HOST_FAILURE:
                    mEngine.invalidateRange(3, 5, false);
                    throw mStale;
                case DROP_LOOKAHEAD:
                    mEngine.invalidateFrom(2);
                    break;
                case REWIND_HORIZON:
                    mEngine.invalidateFrom(7);
                    break;
                case PACK_CACHED_TAIL:
                    mEngine.ensurePosition(3, 4);
                    break;
            }
            return 1f;
        }
    }

    @Test
    public void masonryLookupCanReadThePrefixButCannotCommitAfterInvalidation() {
        final ReentrantRatios ratios = new ReentrantRatios();
        final SpatialIndexEngine engine = SpatialIndexEngine.masonry(ratios, 120, 1, 0, 0);
        // Reset before the first growth, then shrink to a nonzero prefix during growth.
        ratios.expectAbort(engine, 7, LookupAction.RESET);
        assertEquals(0, engine.packedCount());
        ratios.expectAbort(engine, 8, LookupAction.SHRINK);
        assertEquals(3, engine.packedCount());
        engine.ensurePosition(11, 12);
        assertEquals(12, engine.knownRowCount());
        assertEquals(1440L, engine.totalExtent());
    }

    @Test
    public void masonryLookupRejectsRecursivePackingAndPreservesHostExceptions() {
        final ReentrantRatios ratios = new ReentrantRatios();
        final SpatialIndexEngine engine = SpatialIndexEngine.masonry(ratios, 120, 1, 0, 0);
        ratios.expectAbort(engine, 8, LookupAction.PACK);
        assertEquals(8, engine.packedCount());
        ratios.expectAbort(engine, 8, LookupAction.HOST_FAILURE);
        assertEquals(3, engine.packedCount());
        engine.ensurePosition(11, 12);
        assertEquals(1440L, engine.totalExtent());
    }

    @Test
    public void justifiedLookupRejectsStaleAndRecursivePackingEvenWithCachedRatios() {
        final ReentrantRatios ratios = new ReentrantRatios();
        final SpatialIndexEngine engine = SpatialIndexEngine.justified(ratios, 300, 100, 0);
        ratios.expectAbort(engine, 4, LookupAction.DROP_LOOKAHEAD);
        assertEquals(0, engine.packedCount());
        engine.ensurePosition(0, 12);
        assertEquals(3, engine.packedCount());
        // The next six ratios are cached. A nested one-item tail needs no further lookup.
        ratios.expectAbort(engine, 9, LookupAction.PACK_CACHED_TAIL);
        assertEquals(3, engine.packedCount());
        engine.ensurePosition(11, 12);
        assertEquals(4, engine.knownRowCount());
        assertEquals(400L, engine.totalExtent());
    }

    @Test
    public void justifiedFutureEditCanRewindAnEarlierRowDuringLookup() {
        final ReentrantRatios ratios = new ReentrantRatios();
        final SpatialIndexEngine engine = SpatialIndexEngine.justified(ratios, 300, 100, 0);
        engine.ensurePosition(11, 12);
        // Retain the first row with horizon 9 but clear its cached lookahead.
        engine.invalidateFrom(10);
        assertEquals(3, engine.packedCount());
        // Reading position 3 triggers an edit at 7 that rewinds even that retained row.
        ratios.expectAbort(engine, 3, LookupAction.REWIND_HORIZON);
        assertEquals(0, engine.packedCount());
        engine.ensurePosition(11, 12);
        assertEquals(4, engine.knownRowCount());
        assertEquals(400L, engine.totalExtent());
    }

    private enum LimitAction {
        PACK,
        DROP_HORIZON,
        RESET,
        HOST_FAILURE
    }

    private static final class ReentrantLimit implements TileExtentLimit {
        private final IllegalStateException mStale = new IllegalStateException();
        private SpatialIndexEngine mEngine;
        private LimitAction mAction;

        void expectAbort(final SpatialIndexEngine engine, final LimitAction action) {
            mEngine = engine;
            mAction = action;
            try {
                engine.ensurePosition(11, 12);
                throw new AssertionError("Accepted " + action + " during tile limit lookup");
            } catch (final IllegalStateException expected) {
                assertNull(mAction);
                if (action == LimitAction.HOST_FAILURE) {
                    assertSame(mStale, expected);
                }
            }
        }

        @Override
        public int maxExtentPx(final int breadthPx) {
            if (mEngine.packedCount() != 2 || mAction == null) {
                return 1000;
            }
            final LimitAction action = mAction;
            mAction = null;
            assertEquals(200L, mEngine.itemEnd(1));
            switch (action) {
                case PACK:
                    mEngine.ensurePosition(7, 12);
                    break;
                case DROP_HORIZON:
                    // The third row reads through position 4. Only this row reaches the boundary.
                    mEngine.invalidateFrom(5);
                    break;
                case RESET:
                    mEngine.invalidateFrom(0);
                    break;
                case HOST_FAILURE:
                    mEngine.invalidateFrom(0);
                    throw mStale;
            }
            return 1000;
        }
    }

    @Test
    public void justifiedLimitCannotReenterPackingOrCommitAnInvalidatedRow() {
        final ReentrantLimit limit = new ReentrantLimit();
        final SpatialIndexEngine engine = SpatialIndexEngine.justified(null, 100, 100, 0, limit);
        limit.expectAbort(engine, LimitAction.PACK);
        assertEquals(2, engine.packedCount());
        limit.expectAbort(engine, LimitAction.DROP_HORIZON);
        assertEquals(2, engine.packedCount());
        limit.expectAbort(engine, LimitAction.RESET);
        assertEquals(0, engine.packedCount());
        limit.expectAbort(engine, LimitAction.HOST_FAILURE);
        assertEquals(0, engine.packedCount());
        engine.ensurePosition(11, 12);
        assertEquals(12, engine.knownRowCount());
        assertEquals(1200L, engine.totalExtent());
    }

    private static final class MasonryWidthLimit implements TileExtentLimit {
        private int mCalls;

        @Override
        public int maxExtentPx(final int breadthPx) {
            mCalls++;
            return 112 - breadthPx;
        }
    }

    @Test
    public void masonryCapturesBothWidthLimitsBeforePacking() {
        final MasonryWidthLimit limit = new MasonryWidthLimit();
        final SpatialIndexEngine engine = SpatialIndexEngine.masonry(null, 201, 2, 0, 0, limit);
        assertEquals(2, limit.mCalls);
        engine.ensurePosition(11, 12);
        assertEquals(11, engine.itemMainSize(0));
        assertEquals(12, engine.itemMainSize(1));
        engine.invalidateFrom(0);
        engine.ensurePosition(11, 12);
        assertEquals(2, limit.mCalls);
    }

    @Test
    public void nestedMasonryQueryCannotOverwriteTheNewLaneOrLeakItsCrossings() {
        final ReentrantRatios ratios = new ReentrantRatios();
        final SpatialIndexEngine engine = SpatialIndexEngine.masonry(ratios, 240, 2, 0, 0);
        ratios.arm(engine, 4, LookupAction.QUERY);
        assertEquals(6, engine.queryVisible(0, 360, 12));
        for (int slot = 0; slot < 6; slot++) {
            assertEquals(slot, engine.visiblePosition(slot));
        }
        assertEquals(8, engine.packedCount());
        engine.ensurePosition(11, 12);
        for (int i = 0; i < 12; i++) {
            assertEquals(i / 2, engine.itemRow(i));
            assertEquals(i % 2, engine.itemLane(i));
            assertEquals(i / 2 * 120L, engine.itemStart(i));
        }
    }

    @Test
    public void nestedJustifiedQueryDoesNotOverwriteTheShiftedLookahead() {
        final ReentrantRatios ratios = new ReentrantRatios();
        final SpatialIndexEngine engine = SpatialIndexEngine.justified(ratios, 240, 120, 0);
        ratios.arm(engine, 8, LookupAction.QUERY);
        assertEquals(6, engine.queryVisible(0, 360, 12));
        assertEquals(8, engine.packedCount());
        engine.ensurePosition(11, 12);
        assertEquals(6, engine.knownRowCount());
        for (int i = 0; i < 12; i++) {
            assertEquals(i / 2, engine.itemRow(i));
            assertEquals(i % 2, engine.itemLane(i));
            assertEquals(i / 2 * 120L, engine.itemStart(i));
        }
    }

    @Test
    public void masonry10kVisibleWindowQueryAllocatesZeroBytes() {
        final int itemCount = 10_000;
        final float[] ratios = new float[itemCount];
        for (int i = 0; i < itemCount; i++) {
            ratios[i] = 0.65f + (i % 9) * 0.15f;
        }
        final SpatialIndexEngine engine =
                SpatialIndexEngine.masonry(position -> ratios[position], 1080, 3, 12, 12);
        engine.ensurePosition(itemCount - 1, itemCount);
        final long totalHeight = engine.totalExtent();
        final int[] reusableOut = new int[256];

        assertZeroBytesAllocated(
                "masonry_10k_visible_window_query",
                () -> {
                    long acc = 0L;
                    for (int step = 0; step < 32; step++) {
                        final long viewportStart = (totalHeight * step) / 36L;
                        final long viewportEnd = viewportStart + 2400L;
                        final int count =
                                engine.collectVisible(
                                        viewportStart, viewportEnd, itemCount, reusableOut);
                        final int read = Math.min(count, reusableOut.length);
                        for (int slot = 0; slot < read; slot++) {
                            final int pos = reusableOut[slot];
                            acc +=
                                    engine.itemStart(pos)
                                            + engine.itemEnd(pos)
                                            + engine.itemMainSize(pos)
                                            + engine.itemCrossStart(pos)
                                            + engine.itemCrossSize(pos)
                                            + engine.itemLane(pos)
                                            + engine.itemRow(pos);
                        }
                    }
                    sSink ^= acc;
                });
    }

    @Test
    public void justified10kVisibleWindowQueryAllocatesZeroBytes() {
        final int itemCount = 10_000;
        final float[] ratios = new float[itemCount];
        for (int i = 0; i < itemCount; i++) {
            ratios[i] = 0.75f + (i % 7) * 0.25f;
        }
        final SpatialIndexEngine engine =
                SpatialIndexEngine.justified(position -> ratios[position], 1080, 220, 8);
        engine.ensurePosition(itemCount - 1, itemCount);
        final long totalHeight = engine.totalExtent();
        final int[] reusableOut = new int[256];

        assertZeroBytesAllocated(
                "justified_10k_visible_window_query",
                () -> {
                    long acc = 0L;
                    for (int step = 0; step < 32; step++) {
                        final long viewportStart = (totalHeight * step) / 36L;
                        final long viewportEnd = viewportStart + 2400L;
                        final int count =
                                engine.collectVisible(
                                        viewportStart, viewportEnd, itemCount, reusableOut);
                        final int read = Math.min(count, reusableOut.length);
                        for (int slot = 0; slot < read; slot++) {
                            final int pos = reusableOut[slot];
                            acc +=
                                    engine.itemStart(pos)
                                            + engine.itemEnd(pos)
                                            + engine.itemMainSize(pos)
                                            + engine.itemCrossStart(pos)
                                            + engine.itemCrossSize(pos)
                                            + engine.itemLane(pos)
                                            + engine.itemRow(pos);
                        }
                    }
                    sSink ^= acc;
                });
    }

    @Test
    public void extentSumEngineInsertRunAtAndZeroAllocQueries() {
        final ExtentSumEngine engine = new ExtentSumEngine();
        assertTrue(engine.appendRun(1, 80L)); // header
        assertTrue(engine.appendRun(5, 100L)); // body
        assertTrue(engine.appendRun(1, 60L)); // footer
        assertTrue(engine.checkInvariants());
        assertEquals(7, engine.rowCount());
        assertEquals(640L, engine.totalExtent());

        // Insert 3 rows of height 100 right before footer (at index 6): coalesces with body run!
        assertTrue(engine.insertRunAt(6, 3, 100L));
        assertTrue(engine.checkInvariants());
        assertEquals(10, engine.rowCount());
        assertEquals(3, engine.runCount());
        assertEquals(940L, engine.totalExtent());
        assertEquals(80L, engine.stepAt(0));
        assertEquals(100L, engine.stepAt(8));
        assertEquals(60L, engine.stepAt(9));
        assertEquals(880L, engine.start(9));

        // Insert 2 rows of height 120 after leading header (at index 1): Paging 3 prepend behind
        // header.
        assertTrue(engine.insertRunAt(1, 2, 120L));
        assertTrue(engine.checkInvariants());
        assertEquals(12, engine.rowCount());
        assertEquals(1180L, engine.totalExtent());
        assertEquals(80L, engine.start(1));
        assertEquals(320L, engine.start(3));

        // Splice an auxiliary engine at index 3.
        final ExtentSumEngine splice = new ExtentSumEngine();
        assertTrue(splice.appendRun(2, 120L));
        assertTrue(engine.spliceInsertAt(3, splice));
        assertTrue(engine.checkInvariants());
        assertEquals(14, engine.rowCount());
        assertEquals(1420L, engine.totalExtent());

        // SparseDeltaIndex shiftPositionsFrom leaves keys < fromPosition untouched.
        final ExtentSumEngine.SparseDeltaIndex deltas = new ExtentSumEngine.SparseDeltaIndex();
        assertTrue(deltas.addDelta(0, 15L));
        assertTrue(deltas.addDelta(2, -10L));
        assertTrue(deltas.addDelta(5, 25L));
        deltas.shiftPositionsFrom(2, 4);
        assertTrue(deltas.checkInvariants());
        assertEquals(15L, deltas.deltaAt(0));
        assertEquals(0L, deltas.deltaAt(2));
        assertEquals(-10L, deltas.deltaAt(6));
        assertEquals(25L, deltas.deltaAt(9));
        assertEquals(5L, deltas.prefixSum(7));

        // Verify steady-state 0 B/op queries.
        final long total = engine.totalExtent();
        assertZeroBytesAllocated(
                "ExtentSumEngine steady-state queries",
                () -> {
                    long acc = 0L;
                    for (int i = 0; i < 14; i++) {
                        final long s = engine.start(i);
                        acc += s + engine.stepAt(i) + engine.find(Math.min(total, s + 1L));
                        acc += deltas.deltaAt(i) + deltas.prefixSum(i);
                    }
                    sSink ^= acc;
                });
    }

    @Test
    public void sparseSuffixShiftsDoNotAllocateOrRebuildTheTree() {
        final ExtentSumEngine.SparseDeltaIndex deltas = new ExtentSumEngine.SparseDeltaIndex();
        for (int i = 0; i < 4096; i++) {
            assertTrue(deltas.addDelta(i * 4, i + 1L));
        }
        final long bytes = deltas.estimatedBytes();
        assertZeroBytesAllocated("Sparse suffix shift", new ShiftSuffix(deltas));
        final int shift = WARMUP_RUNS + MEASUREMENT_TRIALS;
        assertEquals(bytes, deltas.estimatedBytes());
        assertEquals(1L, deltas.deltaAt(0));
        assertEquals(2L, deltas.deltaAt(4 + shift));
        assertEquals(4096L, deltas.deltaAt(4095 * 4 + shift));
        assertTrue(deltas.checkInvariants());
    }

    private static final class ShiftSuffix implements Runnable {
        private final ExtentSumEngine.SparseDeltaIndex mIndex;

        ShiftSuffix(final ExtentSumEngine.SparseDeltaIndex index) {
            mIndex = index;
        }

        @Override
        public void run() {
            mIndex.shiftPositionsFrom(4, 1);
        }
    }

    @Test
    public void gridSpanEngineContractAndZeroAllocQueries() {
        assertEquals(3, GridSpanEngine.resolveAdaptiveLaneCount(1000, 300, 16));
        assertEquals(4, GridSpanEngine.fixed(1000, 16, 4, null).laneCount());

        final int itemCount = 1000;
        final GridSpanEngine.SpanLookup lookup =
                new GridSpanEngine.SpanLookup() {
                    @Override
                    public int getSpanSize(final int position, final int laneCount) {
                        return (position % 7 == 0) ? laneCount : 1;
                    }

                    @Override
                    public int getHingeSpanPolicy(final int position, final int laneCount) {
                        if (laneCount >= 4 && position % 7 == 0) {
                            return GridSpanEngine.HINGE_SPAN_ACROSS;
                        }
                        return position % 2 == 0
                                ? GridSpanEngine.HINGE_LEFT_PANE_ONLY
                                : GridSpanEngine.HINGE_RIGHT_PANE_ONLY;
                    }
                };
        final GridSpanEngine engine = GridSpanEngine.fixed(1000, 16, 4, lookup);
        final GridSpanEngine hinged = GridSpanEngine.withHinge(1000, 16, 4, 2, lookup);
        assertEquals(0, hinged.lane(0));
        assertEquals(4, hinged.span(0));
        assertEquals(2, hinged.lane(1));
        assertEquals(0, hinged.lane(2));
        assertEquals(0, engine.lane(0));
        assertEquals(4, engine.span(0));
        assertEquals(0, engine.band(0));
        assertEquals(1, engine.band(1));
        assertEquals(0, engine.lane(1));
        assertEquals(1, engine.lane(2));
        assertEquals(2, engine.lane(3));
        assertEquals(3, engine.lane(4));
        final int totalBands = engine.bandCount(itemCount);
        assertTrue(totalBands > 250);

        assertZeroBytesAllocated(
                "GridSpanEngine steady-state queries",
                () -> {
                    long acc = 0L;
                    for (int i = 0; i < 64; i++) {
                        final int pos = (i * 13) % itemCount;
                        final int band = engine.band(pos);
                        final int lane = engine.lane(pos);
                        final int span = engine.span(pos);
                        acc +=
                                band
                                        + engine.firstInBand(band, itemCount)
                                        + lane
                                        + span
                                        + engine.laneLeft(lane)
                                        + engine.spanWidth(lane, span);
                    }
                    sSink ^= acc;
                });
    }

    @Test
    public void patternViewportEngineContractAndZeroAllocQueries() {
        final PatternViewportEngine.GroupSpec group =
                PatternViewportEngine.GroupSpec.of(
                        true,
                        Arrays.asList(
                                new PatternViewportEngine.TileSpec(0, 0, 2, 2),
                                new PatternViewportEngine.TileSpec(0, 2, 1, 1),
                                new PatternViewportEngine.TileSpec(1, 2, 1, 1)));
        final PatternViewportEngine.Template template =
                PatternViewportEngine.Template.of(true, Collections.singletonList(group));
        final PatternViewportEngine.SectionSpec[] specs =
                new PatternViewportEngine.SectionSpec[] {
                    PatternViewportEngine.SectionSpec.grid(3, 80, true, 0),
                    PatternViewportEngine.SectionSpec.mosaic(
                            Collections.singletonList(group), 80, true, 40)
                };
        final PatternViewportEngine engine =
                PatternViewportEngine.forSections(template, new int[] {10, 14}, specs, 900, 12, 1f);

        assertEquals(24, engine.itemCount());
        assertEquals(2, engine.sectionCount());
        assertTrue(engine.hasPinnedHeaders());
        assertTrue(engine.hasChapterHeadings());
        assertEquals(-1, engine.adjacentHeading(-1, true));
        assertEquals(10, engine.adjacentHeading(0, true));
        assertEquals(0, engine.adjacentHeading(10, false));

        final PatternPinnedHeader pinned = engine.pinnedHeaderAt(100L);
        assertNotNull(pinned);
        assertEquals(0, pinned.position());
        assertEquals(80, pinned.extent());
        assertTrue(pinned.placedStart(100L) >= 100L);
        assertEquals(0, engine.firstSectionIntersecting(0L, 200L));
        final PatternSectionRange sec0 = engine.section(0);
        assertEquals(0, sec0.firstPosition());
        assertEquals(10, sec0.itemCount());

        assertZeroBytesAllocated(
                "PatternViewportEngine steady-state visible window query",
                () -> {
                    long acc = 0L;
                    for (int step = 0; step < 16; step++) {
                        final long offset = step * 120L;
                        final int count = engine.queryVisible(offset, 600);
                        for (int slot = 0; slot < count; slot++) {
                            acc +=
                                    engine.visiblePosition(slot)
                                            + engine.visibleWidth(slot)
                                            + engine.visibleHeight(slot)
                                            + engine.visibleMainEdge(slot)
                                            + engine.visibleCrossEdge(slot);
                        }
                        acc += engine.adjacentEdge(offset, true);
                    }
                    sSink ^= acc;
                });
    }

    @Test
    public void carouselEngineAllPresetsAndZeroAllocQueries() {
        final CarouselEngine[] engines =
                new CarouselEngine[] {
                    CarouselEngine.create(
                            1080, 16, 480, 120, CarouselEngine.Preset.HERO, 40, false),
                    CarouselEngine.create(
                            1080, 16, 480, 120, CarouselEngine.Preset.CENTERED_HERO, 40, true),
                    CarouselEngine.create(
                            1080, 16, 320, 96, CarouselEngine.Preset.MULTI_BROWSE, 40, false),
                    CarouselEngine.create(
                            1080, 16, 360, 0, CarouselEngine.Preset.UNCONTAINED, 40, true),
                    CarouselEngine.create(
                            1080, 0, 1080, 0, CarouselEngine.Preset.FULL_SCREEN, 40, true)
                };

        for (final CarouselEngine engine : engines) {
            final long scroll = engine.centerScrollOffset() + (long) engine.step() * 5L;
            final int focal = engine.focalPosition(scroll);
            assertTrue(focal >= 0 && focal < 40);
            final int mapped = engine.adapterPosition(engine.firstSlot(scroll) + 40L);
            assertTrue(mapped >= 0 && mapped < 40);
            assertTrue(engine.focalScroll(3) >= 0L || engine.isCircular());
        }

        assertZeroBytesAllocated(
                "CarouselEngine all-preset frame evaluation",
                () -> {
                    long acc = 0L;
                    for (final CarouselEngine engine : engines) {
                        final long scroll =
                                engine.centerScrollOffset() + (long) engine.step() * 7L + 137L;
                        final long first = engine.firstSlot(scroll);
                        final long end = engine.endExclusiveSlot(scroll);
                        acc += engine.focalPosition(scroll);
                        for (long slot = first; slot < end; slot++) {
                            final long bounds = engine.slotBounds(slot, scroll);
                            final int start = CarouselEngine.unpackSlotStart(bounds);
                            final int stop = CarouselEngine.unpackSlotEnd(bounds);
                            final int exposed = engine.exposedInViewport(start, stop);
                            acc +=
                                    start
                                            + stop
                                            + exposed
                                            + engine.adapterPosition(slot)
                                            + Float.floatToRawIntBits(engine.maskFraction(exposed))
                                            + Float.floatToRawIntBits(
                                                    engine.focalFraction(exposed));
                        }
                    }
                    sSink ^= acc;
                });
    }

    @Test
    public void sceneMappingsCompareBySnapshotIncludingUnorderedKeyPairs() {
        final int[] positions = {1, -1, 0};
        final ParallaxProjectionEngine.SceneMapping positional =
                ParallaxProjectionEngine.mapByPosition(positions);
        positions[0] = 2;
        final ParallaxProjectionEngine.SceneMapping samePositions =
                ParallaxProjectionEngine.mapByPosition(new int[] {1, -1, 0});
        assertEquals(positional, samePositions);
        assertEquals(positional.hashCode(), samePositions.hashCode());

        final long[] keys = {1L, 2L};
        final long[] values = {30L, 10L};
        final ParallaxProjectionEngine.SceneMapping keyed =
                ParallaxProjectionEngine.mapByKeys(keys, values);
        keys[0] = 4L;
        values[1] = 20L;
        final ParallaxProjectionEngine.SceneMapping reordered =
                ParallaxProjectionEngine.mapByKeys(new long[] {2L, 1L}, new long[] {10L, 30L});
        assertEquals(keyed, reordered);
        assertEquals(keyed.hashCode(), reordered.hashCode());
    }

    @Test
    public void parallaxProjectionEngineContractAndZeroAllocQueries() {
        final ParallaxProjectionEngine.StripPlane fg =
                new ParallaxProjectionEngine.StripPlane(
                        1000, 20, new long[] {1L, 2L, 3L}, new int[] {1000, 1200, 1000});
        final ParallaxProjectionEngine.StripPlane bg =
                new ParallaxProjectionEngine.StripPlane(
                        1000, 0, new long[] {10L, 20L, 30L}, new int[] {1400, 1600, 1400});
        final ParallaxProjectionEngine.SceneMapping keyMap =
                ParallaxProjectionEngine.mapByKeys(
                        new long[] {1L, 2L, 3L}, new long[] {10L, 20L, 30L});
        final ParallaxProjectionEngine.Config stripCfg =
                new ParallaxProjectionEngine.Config()
                        .set(
                                ParallaxProjectionEngine.PRESENTATION_STRIP,
                                ParallaxProjectionEngine.ALIGNMENT_CENTER,
                                ParallaxProjectionEngine.EDGES_CONTENT,
                                ParallaxProjectionEngine.GRAVITY_CENTER,
                                ParallaxProjectionEngine.FALLBACK_LOCAL,
                                ParallaxProjectionEngine.SEAM_WRAP,
                                ParallaxProjectionEngine.INTERIOR_PAN,
                                ParallaxProjectionEngine.CURVE_SMOOTHSTEP,
                                0.5,
                                keyMap,
                                keyMap);
        final ParallaxProjectionEngine.Config isoCfg =
                new ParallaxProjectionEngine.Config()
                        .set(
                                ParallaxProjectionEngine.PRESENTATION_ONE_SCENE,
                                ParallaxProjectionEngine.ALIGNMENT_CENTER,
                                ParallaxProjectionEngine.EDGES_CONTENT,
                                ParallaxProjectionEngine.GRAVITY_CENTER,
                                ParallaxProjectionEngine.FALLBACK_LOCAL,
                                ParallaxProjectionEngine.SEAM_CUT,
                                ParallaxProjectionEngine.INTERIOR_LANDMARK,
                                ParallaxProjectionEngine.CURVE_LINEAR,
                                0.5,
                                keyMap,
                                keyMap);
        final ParallaxProjectionEngine engine = new ParallaxProjectionEngine();
        assertTrue(engine.resolveStripOffset(fg, 500L, bg, stripCfg, false));
        assertEquals(0, engine.peekTargetScene(0, 3));
        assertEquals(2, engine.peekTargetScene(2, 3));
        assertTrue(engine.resolveStripOffset(fg, 1100L, bg, isoCfg, false));
        assertTrue(engine.isIsolated());

        assertZeroBytesAllocated(
                "ParallaxProjectionEngine steady-state resolveStripOffset",
                () -> {
                    long acc = 0L;
                    for (int i = 0; i < 16; i++) {
                        final ParallaxProjectionEngine.Config cfg =
                                (i & 1) == 0 ? stripCfg : isoCfg;
                        if (engine.resolveStripOffset(fg, i * 120L, bg, cfg, false)) {
                            acc +=
                                    engine.scene()
                                            + engine.start()
                                            + Double.doubleToRawLongBits(engine.subpixel())
                                            + engine.readingLine();
                        }
                    }
                    sSink ^= acc;
                });
    }

    @Test
    public void scrollPhysicsAndTrajectoryTrackerContractAndZeroAlloc() {
        assertEquals(100L, ScrollPhysicsEngine.alignedStart(0.5, 0.5, 0, 400, 200L));
        assertTrue(ScrollPhysicsEngine.splineImpactVelocity(4000.0, 100.0, 1000.0) > 0.0);
        assertTrue(
                ScrollPhysicsEngine.chooseSnapOmega(320.0, 1200.0, 420f)
                        >= ScrollPhysicsEngine.MIN_SNAP_OMEGA);

        final ScrollPhysicsEngine physics = new ScrollPhysicsEngine();
        final ScrollPhysicsEngine.TrajectoryTracker tracker =
                new ScrollPhysicsEngine.TrajectoryTracker(
                        ScrollPhysicsEngine.TrajectoryTracker.defaultHysteresisThresholdPx(24, 3f));
        final ScrollPhysicsEngine.TrajectoryOracle oracle =
                new ScrollPhysicsEngine.TrajectoryOracle() {
                    @Override
                    public double predictOffsetAtNanos(final long timeNanos) {
                        return physics.positionAtNanos(timeNanos);
                    }

                    @Override
                    public double predictVelocityAtNanos(final long timeNanos) {
                        return physics.velocityAtNanos(timeNanos);
                    }
                };

        // Reversal hysteresis check (threshold=24px; two consecutive opposite frames trigger).
        long ts = 1_000_000_000L;
        tracker.observeDrag(40.0, ts);
        tracker.observeDrag(40.0, ts + 16_000_000L);
        assertEquals(1, tracker.confirmedDirection());
        assertFalse(tracker.shouldCancelOnReversal());
        tracker.observeDrag(-10.0, ts + 32_000_000L);
        assertFalse(tracker.shouldCancelOnReversal());
        assertEquals(1, tracker.consecutiveOppositeFrames());
        tracker.observeDrag(-10.0, ts + 48_000_000L);
        assertTrue(tracker.shouldCancelOnReversal());
        assertTrue(tracker.consumePendingReversal());
        assertEquals(-1, tracker.confirmedDirection());

        assertZeroBytesAllocated(
                "ScrollPhysicsEngine + TrajectoryTracker steady-state",
                () -> {
                    long acc = 0L;
                    final long t0 = 2_000_000_000L;
                    physics.startFling(4_500.0, 0.015, 420f, t0);
                    for (int f = 1; f <= 10; f++) {
                        final long now = t0 + f * 16_000_000L;
                        physics.step(now);
                        acc += physics.currentOffsetInt();
                    }
                    final int planned =
                            tracker.planSettlingCandidates(
                                    10,
                                    15,
                                    20,
                                    25,
                                    16,
                                    25,
                                    16,
                                    30,
                                    1,
                                    40,
                                    180,
                                    1080,
                                    t0 + 160_000_000L,
                                    physics.targetOffset() - physics.currentOffset(),
                                    Math.max(1L, physics.durationNanos() - 160_000_000L),
                                    physics.currentVelocity(),
                                    oracle,
                                    4_000_000L,
                                    1_500_000L,
                                    16_666_667L,
                                    false,
                                    500);
                    for (int i = 0; i < planned; i++) {
                        acc += tracker.candidatePosition(i) + tracker.candidateTier(i);
                    }
                    tracker.observeDrag(12.0, t0 + 16_000_000L);
                    acc += Double.doubleToRawLongBits(tracker.predictDragDisplacement(0.1));
                    sSink ^= acc;
                });

        // Verify empty pinned header returns null cleanly.
        final PatternViewportEngine.GroupSpec oneTile =
                PatternViewportEngine.GroupSpec.of(
                        true,
                        Collections.singletonList(new PatternViewportEngine.TileSpec(0, 0, 1, 1)));
        final PatternViewportEngine plain =
                PatternViewportEngine.forChapters(
                        PatternViewportEngine.Template.of(true, Collections.singletonList(oneTile)),
                        null,
                        4,
                        400,
                        0,
                        1f);
        assertNull(plain.pinnedHeaderAt(10L));
    }
}
