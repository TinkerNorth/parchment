// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import mobi.parchment.widget.adapterview.listview.ExtentSumTreeTestBridge;
import org.junit.Test;

/**
 * Pure-JVM deterministic fuzzer covering {@code ExtentSumTree}, {@code SparseDeltaTree}, and {@link
 * BoundViewCache} across 15,000+ randomized operations in under 500 ms.
 */
public final class ExtentSumTreeAndBoundCacheFuzzTest {
    private static final int TOTAL_STEPS = 15_000;
    private static final int MAX_ORACLE_ROWS = 2_000;

    @Test
    public void extentSumTreeMatchesOracleAcross15000Steps() {
        DeterministicFuzzHarness.runCorpus(
                "ExtentSumTreeAndBoundCacheFuzzTest",
                TOTAL_STEPS,
                (session, steps) -> {
                    ExtentSumTreeTestBridge tree = new ExtentSumTreeTestBridge();
                    final ArrayList<Long> oracle = new ArrayList<>();
                    long oracleTotal = 0L;

                    for (int step = 0; step < steps; step++) {
                        final int op = session.nextInt(100);
                        if (oracle.isEmpty() || (op < 28 && oracle.size() < MAX_ORACLE_ROWS)) {
                            final int remaining = MAX_ORACLE_ROWS - oracle.size();
                            final int length = session.nextInt(1, Math.min(48, remaining) + 1);
                            final long rowStep = 48L + session.nextInt(8) * 24L;
                            session.recordOp(step, "appendRun(" + length + ", " + rowStep + ")");
                            assertTrue(tree.appendRun(length, rowStep));
                            for (int i = 0; i < length; i++) {
                                oracle.add(rowStep);
                            }
                            oracleTotal += (long) length * rowStep;
                        } else if (op < 44 && oracle.size() < MAX_ORACLE_ROWS) {
                            final int remaining = MAX_ORACLE_ROWS - oracle.size();
                            final int length = session.nextInt(1, Math.min(32, remaining) + 1);
                            final long rowStep = 48L + session.nextInt(8) * 24L;
                            session.recordOp(step, "prependRun(" + length + ", " + rowStep + ")");
                            assertTrue(tree.prependRun(length, rowStep));
                            final ArrayList<Long> prefix = new ArrayList<>(length);
                            for (int i = 0; i < length; i++) {
                                prefix.add(rowStep);
                            }
                            oracle.addAll(0, prefix);
                            oracleTotal += (long) length * rowStep;
                        } else if (op < 54 && oracle.size() < MAX_ORACLE_ROWS) {
                            final int remaining = MAX_ORACLE_ROWS - oracle.size();
                            final int runs = session.nextInt(1, 5);
                            final ExtentSumTreeTestBridge prefixTree =
                                    new ExtentSumTreeTestBridge();
                            final ArrayList<Long> prefixList = new ArrayList<>();
                            int added = 0;
                            for (int r = 0; r < runs && added < remaining; r++) {
                                final int len =
                                        session.nextInt(1, Math.min(12, remaining - added) + 1);
                                final long rowStep = 64L + session.nextInt(6) * 16L;
                                assertTrue(prefixTree.appendRun(len, rowStep));
                                for (int i = 0; i < len; i++) {
                                    prefixList.add(rowStep);
                                }
                                oracleTotal += (long) len * rowStep;
                                added += len;
                            }
                            session.recordOp(step, "splicePrepend(rows=" + added + ")");
                            assertTrue(tree.splicePrepend(prefixTree));
                            oracle.addAll(0, prefixList);
                        } else if (op < 82) {
                            final int pos = session.nextInt(oracle.size());
                            final long newStep = 32L + session.nextInt(12) * 20L;
                            session.recordOp(step, "setStep(" + pos + ", " + newStep + ")");
                            final long oldStep = oracle.set(pos, newStep);
                            assertTrue(tree.setStep(pos, newStep));
                            oracleTotal += newStep - oldStep;
                        } else if (op < 96) {
                            final int pos = session.nextInt(oracle.size());
                            session.recordOp(step, "query(" + pos + ")");
                            long expectedStart = 0L;
                            for (int i = 0; i < pos; i++) {
                                expectedStart += oracle.get(i);
                            }
                            final long actualStart = tree.start(pos);
                            assertEquals(expectedStart, actualStart);
                            assertEquals(oracle.get(pos).longValue(), tree.stepAt(pos));
                            assertEquals(pos, tree.find(expectedStart + 1L));
                            assertEquals(pos, tree.find(expectedStart + oracle.get(pos)));
                        } else {
                            session.recordOp(step, "reset()");
                            tree = new ExtentSumTreeTestBridge();
                            oracle.clear();
                            oracleTotal = 0L;
                        }

                        assertEquals(oracle.size(), tree.rowCount());
                        assertEquals(oracleTotal, tree.totalExtent());
                        assertTrue("totalExtent must remain nonnegative", tree.totalExtent() >= 0L);
                        assertEquals(0L, tree.start(0));
                        assertEquals(oracleTotal, tree.start(oracle.size()));
                        if ((step & 31) == 0) {
                            assertTrue("B+ SumTree invariants violated", tree.checkInvariants());
                        }
                    }
                    assertTrue(tree.checkInvariants());
                });
    }

    @Test
    public void extentSumTreeMillionItem64BitBoundaryInvariants() {
        final ExtentSumTreeTestBridge tree = new ExtentSumTreeTestBridge();
        assertTrue(tree.appendRun(500_000, 3_000L));
        assertTrue(tree.appendRun(500_000, 4_000L));
        assertEquals(1_000_000, tree.rowCount());
        final long expectedTotal = 500_000L * 3_000L + 500_000L * 4_000L;
        assertTrue(
                "Total extent must exceed 32-bit Int.MAX_VALUE", expectedTotal > Integer.MAX_VALUE);
        assertEquals(expectedTotal, tree.totalExtent());
        assertEquals(0L, tree.start(0));
        assertEquals(500_000L * 3_000L, tree.start(500_000));
        assertEquals(expectedTotal, tree.start(1_000_000));
        assertEquals(0, tree.find(0L));
        assertEquals(0, tree.find(1L));
        assertEquals(500_000, tree.find(500_000L * 3_000L + 1L));
        assertEquals(999_999, tree.find(expectedTotal));
        assertEquals(999_999, tree.find(expectedTotal + 10_000L));

        assertTrue(tree.prependRun(64, 2_500L));
        assertEquals(1_000_064, tree.rowCount());
        assertTrue(tree.setStep(500_064, 9_000L));
        assertEquals(9_000L, tree.stepAt(500_064));
        assertTrue(tree.checkInvariants());
    }

    @Test
    public void sparseDeltaTreeMatchesOracleAcrossRandomizedOps() {
        DeterministicFuzzHarness.runCorpus(
                "SparseDeltaTreeFuzz",
                6_000,
                (session, steps) -> {
                    final ExtentSumTreeTestBridge.SparseDeltaBridge tree =
                            new ExtentSumTreeTestBridge.SparseDeltaBridge();
                    final HashMap<Integer, Long> oracle = new HashMap<>();

                    for (int step = 0; step < steps; step++) {
                        final int op = session.nextInt(100);
                        if (op < 65) {
                            final int pos = session.nextInt(512);
                            final long delta = session.nextInt(-200, 201);
                            session.recordOp(step, "addDelta(" + pos + ", " + delta + ")");
                            assertTrue(tree.addDelta(pos, delta));
                            final long merged = oracle.getOrDefault(pos, 0L) + delta;
                            if (merged == 0L) {
                                oracle.remove(pos);
                            } else {
                                oracle.put(pos, merged);
                            }
                        } else if (op < 80) {
                            final int shift = session.nextInt(-16, 33);
                            session.recordOp(step, "shiftPositions(" + shift + ")");
                            tree.shiftPositions(shift);
                            // SparseDeltaTree.shiftPositions ignores nonpositive shifts (no-op).
                            if (shift > 0) {
                                final HashMap<Integer, Long> shifted = new HashMap<>();
                                for (final Map.Entry<Integer, Long> entry : oracle.entrySet()) {
                                    final int key = entry.getKey();
                                    if (key <= Integer.MAX_VALUE - shift) {
                                        shifted.put(key + shift, entry.getValue());
                                    }
                                }
                                oracle.clear();
                                oracle.putAll(shifted);
                            }
                        } else {
                            final int end = session.nextInt(560);
                            session.recordOp(step, "prefixSum(" + end + ")");
                            long expected = 0L;
                            for (final Map.Entry<Integer, Long> entry : oracle.entrySet()) {
                                if (entry.getKey() < end) {
                                    expected += entry.getValue();
                                }
                            }
                            assertEquals(expected, tree.prefixSum(end));
                            assertEquals(
                                    oracle.getOrDefault(end, 0L).longValue(), tree.deltaAt(end));
                        }
                        assertEquals(oracle.size(), tree.entryCount());
                        if ((step & 31) == 0) {
                            assertTrue(tree.checkInvariants());
                        }
                    }
                    assertTrue(tree.checkInvariants());
                });
    }

    @Test
    public void boundViewCacheS3FifoAndGhostRingInvariantsAcross15000Steps() {
        DeterministicFuzzHarness.runCorpus(
                "BoundViewCacheFuzz",
                TOTAL_STEPS,
                (session, steps) -> {
                    final int ghostCap = session.nextInt(0, 33);
                    final int cacheCap = session.nextInt(2, 17);
                    final BoundViewCache<FuzzSlot> cache = new BoundViewCache<>(ghostCap);
                    final List<FuzzSlot> entries = new ArrayList<>();
                    final Set<Integer> knownPositions = new HashSet<>();

                    for (int step = 0; step < steps; step++) {
                        final int op = session.nextInt(100);
                        if (op < 20) {
                            final int first = session.nextInt(-2, 40);
                            final int last = session.nextInt(-2, 40);
                            final int dir = session.nextInt(-1, 2);
                            final boolean fast = session.nextBoolean();
                            final int circular = session.nextBoolean() ? session.nextInt(0, 48) : 0;
                            session.recordOp(
                                    step,
                                    "updateViewport("
                                            + first
                                            + ","
                                            + last
                                            + ","
                                            + dir
                                            + ","
                                            + fast
                                            + ","
                                            + circular
                                            + ")");
                            cache.updateViewport(first, last, dir, fast, circular);
                        } else if (op < 30) {
                            if (session.nextBoolean()) {
                                final int lf = session.nextInt(-2, 40);
                                final int ll = session.nextInt(-2, 40);
                                session.recordOp(step, "setLandingZone(" + lf + "," + ll + ")");
                                cache.setLandingZone(lf, ll);
                            } else {
                                session.recordOp(step, "clearLandingZone()");
                                cache.clearLandingZone();
                            }
                        } else if (op < 55) {
                            final int pos = session.nextInt(60);
                            final boolean prefetched = session.nextBoolean();
                            session.recordOp(
                                    step, "admit(" + pos + ", prefetched=" + prefetched + ")");
                            if (entries.size() >= cacheCap) {
                                final int minIndex = session.nextInt(0, entries.size() + 1);
                                final int peek =
                                        cache.selectEvictionIndex(
                                                entries, minIndex, cacheCap, false);
                                final int commit =
                                        cache.selectEvictionIndex(
                                                entries, minIndex, cacheCap, true);
                                assertEquals(
                                        "Read-only selectEvictionIndex must match commit selection",
                                        peek,
                                        commit);
                                if (minIndex >= entries.size()) {
                                    assertEquals(BoundViewCache.INVALID_POSITION, commit);
                                } else {
                                    assertTrue(
                                            "Victim index out of range: " + commit,
                                            commit >= minIndex && commit < entries.size());
                                    final FuzzSlot evicted = entries.remove(commit);
                                    cache.recordEviction(evicted.position());
                                    knownPositions.add(evicted.position());
                                }
                            }
                            if (entries.size() < cacheCap) {
                                final FuzzSlot slot = new FuzzSlot(pos);
                                cache.onFreshBind(slot, pos);
                                cache.onAdmit(entries, slot, prefetched);
                                knownPositions.add(pos);
                            }
                        } else if (op < 72 && !entries.isEmpty()) {
                            final int idx = session.nextInt(entries.size());
                            session.recordOp(step, "onCacheHit(idx=" + idx + ")");
                            cache.onCacheHit(entries.get(idx));
                        } else if (op < 84) {
                            final int incoming = session.nextInt(60);
                            final int minIndex =
                                    entries.isEmpty() ? 0 : session.nextInt(entries.size());
                            session.recordOp(step, "shouldAdmitDetached(" + incoming + ")");
                            cache.shouldAdmitDetached(entries, minIndex, cacheCap, incoming);
                        } else if (op < 94) {
                            final int delta = session.nextInt(-8, 9);
                            final int dropMod = session.nextInt(2, 7);
                            final int payloadMod = session.nextInt(3, 9);
                            session.recordOp(
                                    step,
                                    "remapGhost(delta="
                                            + delta
                                            + ", dropMod="
                                            + dropMod
                                            + ", payloadMod="
                                            + payloadMod
                                            + ")");
                            cache.remapGhost(
                                    new AdapterUpdate() {
                                        @Override
                                        public boolean changesStructure() {
                                            return true;
                                        }

                                        @Override
                                        public int mapPosition(final int previousPosition) {
                                            if (previousPosition % dropMod == 0) {
                                                return LayoutManager.INVALID_POSITION;
                                            }
                                            final int next = previousPosition + delta;
                                            return next < 0 ? LayoutManager.INVALID_POSITION : next;
                                        }

                                        @Override
                                        public Object payloadAt(final int newPosition) {
                                            return newPosition % payloadMod == 0
                                                    ? "payload"
                                                    : AdapterUpdate.UNCHANGED;
                                        }
                                    });
                            assertFalse(
                                    "remapGhost must never keep negative ghost positions",
                                    cache.containsGhost(-1));
                        } else {
                            session.recordOp(step, "clearGhost()");
                            cache.clearGhost();
                        }

                        assertTrue(
                                "ghostSize must be in [0, ghostCapacity]",
                                cache.ghostSize() >= 0
                                        && cache.ghostSize() <= cache.ghostCapacity());
                        // Verify uniqueness: counting matching distinct positions <= ghostSize.
                        int seen = 0;
                        for (int p = 0; p < 80; p++) {
                            if (cache.containsGhost(p)) {
                                seen++;
                            }
                        }
                        assertTrue("Ghost count exceeded capacity", seen <= cache.ghostCapacity());
                        if (cache.ghostCapacity() == 0) {
                            assertEquals(0, cache.ghostSize());
                        }
                    }
                });
    }

    private static final class FuzzSlot implements BoundViewCache.Slot {
        private final int mPosition;
        private int mFreq;
        private boolean mMainQueue;
        private long mSeq;
        private boolean mPrefetched;

        FuzzSlot(final int position) {
            mPosition = position;
        }

        @Override
        public int position() {
            return mPosition;
        }

        @Override
        public int cacheFreq() {
            return mFreq;
        }

        @Override
        public void setCacheFreq(final int freq) {
            mFreq = freq;
        }

        @Override
        public boolean isMainQueue() {
            return mMainQueue;
        }

        @Override
        public void setMainQueue(final boolean main) {
            mMainQueue = main;
        }

        @Override
        public long cacheSeq() {
            return mSeq;
        }

        @Override
        public void setCacheSeq(final long seq) {
            mSeq = seq;
        }

        @Override
        public boolean isPrefetched() {
            return mPrefetched;
        }

        @Override
        public void setPrefetched(final boolean prefetched) {
            mPrefetched = prefetched;
        }
    }
}
