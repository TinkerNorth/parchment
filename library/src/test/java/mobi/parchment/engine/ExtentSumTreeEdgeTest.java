// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Pure-JVM edge, overflow, splice, and structural-verifier tests for ExtentSumEngine trees. */
public final class ExtentSumTreeEdgeTest {

    @Test
    public void runTreeValidationOverflowSpliceAndTruncateEdgeBranches() {
        final ExtentSumEngine engine = new ExtentSumEngine();

        // Empty tree guards
        assertFalse(engine.appendRun(0, 10L));
        assertFalse(engine.appendRun(1, 0L));
        assertFalse(engine.setStep(0, 10L));
        assertTrue(engine.invalidateRange(0, 5, pos -> 10L));
        engine.truncate(0);
        engine.truncate(5);
        assertFalse(engine.insertRunAt(-1, 1, 10L));
        assertFalse(engine.insertRunAt(1, 1, 10L));
        assertFalse(engine.spliceInsertAt(-1, null));
        assertFalse(engine.spliceInsertAt(1, null));
        assertTrue(engine.spliceInsertAt(0, null));
        assertTrue(engine.spliceInsertAt(0, new ExtentSumEngine()));

        // Splice into empty target engine
        final ExtentSumEngine initial = new ExtentSumEngine();
        assertTrue(initial.appendRun(5, 20L));
        assertTrue(engine.spliceInsertAt(0, initial));
        assertEquals(5, engine.rowCount());
        assertEquals(0, initial.rowCount());

        // Out-of-bounds & invalid argument guards on non-empty tree
        assertEquals(ExtentSumEngine.NO_START, engine.stepAt(-1));
        assertEquals(ExtentSumEngine.NO_START, engine.stepAt(5));
        assertFalse(engine.setStep(-1, 10L));
        assertFalse(engine.setStep(5, 10L));
        assertFalse(engine.setStep(0, 0L));
        assertTrue(engine.setStep(0, 20L)); // no-op same step
        assertTrue(engine.invalidateRange(3, 3, pos -> 10L));
        assertTrue(engine.invalidateRange(10, 20, pos -> 10L)); // clampedStart >= clampedEnd
        engine.truncate(99); // newRowCount >= rowCount is no-op
        assertEquals(5, engine.rowCount());

        // invalidateRange sum overflow rejection
        final ExtentSumEngine nearMax = new ExtentSumEngine();
        assertTrue(nearMax.appendRun(2, Long.MAX_VALUE / 2L));
        assertFalse(nearMax.invalidateRange(0, 1, pos -> Long.MAX_VALUE));
        assertTrue(nearMax.checkInvariants());

        // insertRunAt overflow and end-append branches
        assertFalse(engine.insertRunAt(0, 10, Long.MAX_VALUE / 5L));
        assertTrue(engine.insertRunAt(5, 3, 30L)); // index == currentCount delegates to appendRun
        assertEquals(8, engine.rowCount());
        assertEquals(190L, engine.totalExtent());

        // spliceInsertAt: self-splice, at end (index == currentCount), rowCount overflow, sum
        // overflow
        assertFalse(engine.spliceInsertAt(0, engine));
        final ExtentSumEngine tail = new ExtentSumEngine();
        assertTrue(tail.appendRun(2, 30L)); // coalesces at end
        assertTrue(engine.spliceInsertAt(8, tail));
        assertEquals(10, engine.rowCount());
        assertEquals(2, engine.runCount());

        final ExtentSumEngine hugeRows = new ExtentSumEngine();
        assertTrue(hugeRows.appendRun(Integer.MAX_VALUE - 2, 1L));
        final ExtentSumEngine extraRows = new ExtentSumEngine();
        assertTrue(extraRows.appendRun(5, 1L));
        assertFalse(hugeRows.spliceInsertAt(0, extraRows));
        assertEquals(5, extraRows.rowCount());

        final ExtentSumEngine hugeSum = new ExtentSumEngine();
        assertTrue(hugeSum.appendRun(1, Long.MAX_VALUE - 10L));
        final ExtentSumEngine extraSum = new ExtentSumEngine();
        assertTrue(extraSum.appendRun(1, 20L));
        assertFalse(hugeSum.spliceInsertAt(0, extraSum));
        assertEquals(1, extraSum.rowCount());

        // Coalescing near Integer.MAX_VALUE length must NOT overflow int run length.
        final ExtentSumEngine maxLen = new ExtentSumEngine();
        assertTrue(maxLen.appendRun(Integer.MAX_VALUE - 10, 1L));
        assertTrue(maxLen.appendRun(5, 1L));
        assertEquals(1, maxLen.runCount());
        assertTrue(maxLen.checkInvariants());
    }

    @Test
    public void runNodesVerifyDetectsEveryStructuralInvariantViolation() {
        final long[] prevStep = new long[] {-1L};
        final int[] prevLen = new int[] {0};

        // Leaf node checks at height 0 and wrong type at height > 0
        final ExtentRunNodes.RunLeaf leaf = ExtentRunNodes.createSingleRunLeaf(2, 10L, 20L);
        assertTrue(ExtentRunNodes.verifyRunNode(leaf, 0, true, new long[] {-1L}, new int[] {0}));
        assertFalse(ExtentRunNodes.verifyRunNode(leaf, 1, true, prevStep, prevLen));

        // Leaf with bad size / bad runCount / non-positive length / non-positive step / bad sum
        final ExtentRunNodes.RunLeaf badSize = new ExtentRunNodes.RunLeaf();
        badSize.mSize = 0;
        assertFalse(
                ExtentRunNodes.verifyRunNode(badSize, 0, true, new long[] {-1L}, new int[] {0}));

        final ExtentRunNodes.RunLeaf badRunCount = ExtentRunNodes.createSingleRunLeaf(2, 10L, 20L);
        badRunCount.mRunCount = 99;
        assertFalse(
                ExtentRunNodes.verifyRunNode(
                        badRunCount, 0, true, new long[] {-1L}, new int[] {0}));

        final ExtentRunNodes.RunLeaf nonPosLen = ExtentRunNodes.createSingleRunLeaf(0, 10L, 0L);
        assertFalse(
                ExtentRunNodes.verifyRunNode(nonPosLen, 0, true, new long[] {-1L}, new int[] {0}));

        final ExtentRunNodes.RunLeaf nonPosStep = ExtentRunNodes.createSingleRunLeaf(2, 0L, 0L);
        assertFalse(
                ExtentRunNodes.verifyRunNode(nonPosStep, 0, true, new long[] {-1L}, new int[] {0}));

        final ExtentRunNodes.RunLeaf uncoalesced = new ExtentRunNodes.RunLeaf();
        uncoalesced.mLengths[0] = 2;
        uncoalesced.mSteps[0] = 10L;
        uncoalesced.mLengths[1] = 3;
        uncoalesced.mSteps[1] = 10L;
        uncoalesced.mSize = 2;
        uncoalesced.refresh();
        assertFalse(
                ExtentRunNodes.verifyRunNode(
                        uncoalesced, 0, true, new long[] {-1L}, new int[] {0}));

        final ExtentRunNodes.RunLeaf badSum = ExtentRunNodes.createSingleRunLeaf(2, 10L, 20L);
        badSum.mSum = 999L;
        assertFalse(ExtentRunNodes.verifyRunNode(badSum, 0, true, new long[] {-1L}, new int[] {0}));

        final ExtentRunNodes.RunLeaf badRows = ExtentRunNodes.createSingleRunLeaf(2, 10L, 20L);
        badRows.mRowCount = 99;
        assertFalse(
                ExtentRunNodes.verifyRunNode(badRows, 0, true, new long[] {-1L}, new int[] {0}));

        // Internal node checks: at height 0, under-filled, null child, child count/sum mismatch,
        // aggregate row/run/sum mismatch.
        final ExtentRunNodes.RunLeaf c1 = new ExtentRunNodes.RunLeaf();
        final ExtentRunNodes.RunLeaf c2 = new ExtentRunNodes.RunLeaf();
        for (int i = 0; i < ExtentRunNodes.MIN_ENTRIES; i++) {
            c1.mLengths[i] = 1;
            c1.mSteps[i] = 10L + i;
            c2.mLengths[i] = 1;
            c2.mSteps[i] = 50L + i;
        }
        c1.mSize = ExtentRunNodes.MIN_ENTRIES;
        c2.mSize = ExtentRunNodes.MIN_ENTRIES;
        c1.refresh();
        c2.refresh();

        final ExtentRunNodes.RunInternal parent = ExtentRunNodes.parentOf(c1, c2);
        assertTrue(ExtentRunNodes.verifyRunNode(parent, 1, true, new long[] {-1L}, new int[] {0}));
        assertFalse(ExtentRunNodes.verifyRunNode(parent, 0, true, new long[] {-1L}, new int[] {0}));
        assertFalse(
                ExtentRunNodes.verifyRunNode(parent, 1, false, new long[] {-1L}, new int[] {0}));

        parent.mChildCounts[0] = 999;
        assertFalse(ExtentRunNodes.verifyRunNode(parent, 1, true, new long[] {-1L}, new int[] {0}));
        parent.refresh();
        parent.mChildSums[0] = 999L;
        assertFalse(ExtentRunNodes.verifyRunNode(parent, 1, true, new long[] {-1L}, new int[] {0}));
        parent.refresh();
        parent.mRowCount = 999;
        assertFalse(ExtentRunNodes.verifyRunNode(parent, 1, true, new long[] {-1L}, new int[] {0}));
        parent.refresh();
        parent.mRunCount = 999;
        assertFalse(ExtentRunNodes.verifyRunNode(parent, 1, true, new long[] {-1L}, new int[] {0}));
        parent.refresh();
        parent.mSum = 999L;
        assertFalse(ExtentRunNodes.verifyRunNode(parent, 1, true, new long[] {-1L}, new int[] {0}));
        parent.refresh();
        parent.mChildren[1] = null;
        assertFalse(ExtentRunNodes.verifyRunNode(parent, 1, true, new long[] {-1L}, new int[] {0}));
        parent.mChildren[1] = badSum;
        assertFalse(ExtentRunNodes.verifyRunNode(parent, 1, true, new long[] {-1L}, new int[] {0}));
    }

    @Test
    public void deepHeightRunTreeAndSparseDeltaTreeSplitsJoinsAndEdgeClears() {
        // Build a height-2+ ExtentSumEngine (> 32 * 32 = 1024 distinct runs) and splice a
        // height-0 tree into the front, middle, and back to exercise joinEdge(levels > 1) and
        // internal-node repartitioning.
        final ExtentSumEngine tall = new ExtentSumEngine();
        for (int i = 0; i < 1200; i++) {
            assertTrue(tall.appendRun(2, 10L + (i % 50)));
        }
        assertTrue(tall.checkInvariants());
        assertEquals(2400, tall.rowCount());
        assertTrue(tall.estimatedBytes() > 0L);

        // Prepend & append single-run engines into tall tree (height diff >= 2)
        final ExtentSumEngine front = new ExtentSumEngine();
        assertTrue(front.appendRun(3, 999L));
        assertTrue(tall.splicePrepend(front));
        assertTrue(tall.checkInvariants());

        final ExtentSumEngine back = new ExtentSumEngine();
        assertTrue(back.appendRun(3, 888L));
        assertTrue(tall.spliceInsertAt(tall.rowCount(), back));
        assertTrue(tall.checkInvariants());

        // Splice a medium height-1 tree right in the middle at an exact internal child boundary
        final ExtentSumEngine mid = new ExtentSumEngine();
        for (int i = 0; i < 40; i++) {
            assertTrue(mid.appendRun(1, 200L + (i % 7)));
        }
        assertTrue(tall.spliceInsertAt(1200, mid));
        assertTrue(tall.checkInvariants());
        assertTrue(tall.start(tall.rowCount()) == tall.totalExtent());
        assertEquals(tall.rowCount() - 1, tall.find(tall.totalExtent()));

        // Deep SparseDeltaIndex (> 1024 entries -> height >= 2): clear ranges before/after/across
        // and overflow shift wiping the entire tree to empty (mRoot == null branch).
        final ExtentSumEngine.SparseDeltaIndex deltas = new ExtentSumEngine.SparseDeltaIndex();
        deltas.clearRange(0, 10); // empty no-op
        deltas.clearRange(10, 5); // start >= end no-op
        for (int i = 0; i < 1200; i++) {
            assertTrue(deltas.addDelta(i * 10, (i & 1) == 0 ? 5L : -3L));
        }
        assertTrue(deltas.checkInvariants());
        assertEquals(0L, deltas.deltaAt(-1));
        assertEquals(0L, deltas.deltaAt(99_999));
        assertEquals(deltas.prefixSum(12_000), deltas.prefixSum(99_999));

        // Clear range strictly past maxKey and reversed range
        deltas.clearRange(20_000, 30_000);
        deltas.clearRange(50, 50);
        assertEquals(1200, deltas.entryCount());
        // Clear middle chunk spanning multiple internal subtrees to trigger multi-level joinEdge
        deltas.clearRange(100, 11_000);
        assertTrue(deltas.checkInvariants());
        assertTrue(deltas.entryCount() > 0 && deltas.entryCount() < 200);

        // Shift positions by 1 then Integer.MAX_VALUE so every key overflows -> clears tree to
        // empty!
        deltas.shiftPositionsFrom(0, 1);
        deltas.shiftPositionsFrom(0, Integer.MAX_VALUE);
        assertEquals(0, deltas.entryCount());
        assertEquals(0L, deltas.estimatedBytes());
        assertTrue(deltas.checkInvariants());

        // Trigger multi-level joinEdge overflow on ExtentSparseDeltaTree.
        final ExtentSumEngine.SparseDeltaIndex deepJoin = new ExtentSumEngine.SparseDeltaIndex();
        for (int i = 0; i < 4096; i++) {
            assertTrue(deepJoin.addDelta(i * 2, 1L));
        }
        for (int cut = 1; cut <= 8; cut++) {
            deepJoin.clearRange(cut * 10, cut * 10 + 180);
            assertTrue(deepJoin.checkInvariants());
        }
        deepJoin.clearRange(0, 2);
        assertTrue(deepJoin.checkInvariants());

        // invalidateRange where replacement StepSource overflows total sum inside replacement tree.
        final ExtentSumEngine repOverflow = new ExtentSumEngine();
        assertTrue(repOverflow.appendRun(3, 10L));
        assertFalse(repOverflow.invalidateRange(0, 2, pos -> Long.MAX_VALUE - 1L));
        assertTrue(repOverflow.checkInvariants());
    }
}
