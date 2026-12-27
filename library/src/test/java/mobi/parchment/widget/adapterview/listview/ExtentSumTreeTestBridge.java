// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview;

/** Test-only bridge exposing package-private {@link ExtentSumTree} operations to parent tests. */
public final class ExtentSumTreeTestBridge {
    private final ExtentSumTree mTree = new ExtentSumTree();

    public ExtentSumTreeTestBridge() {}

    public boolean appendRun(final int length, final long step) {
        return mTree.appendRun(length, step);
    }

    public boolean prependRun(final int length, final long step) {
        return mTree.prependRun(length, step);
    }

    public boolean splicePrepend(final ExtentSumTreeTestBridge prefix) {
        return mTree.splicePrepend(prefix == null ? null : prefix.mTree);
    }

    public boolean setStep(final int position, final long step) {
        return mTree.setStep(position, step);
    }

    public int rowCount() {
        return mTree.rowCount();
    }

    public int runCount() {
        return mTree.runCount();
    }

    public long totalExtent() {
        return mTree.totalExtent();
    }

    public long estimatedBytes() {
        return mTree.estimatedBytes();
    }

    public long start(final int cell) {
        return mTree.start(cell);
    }

    public long stepAt(final int position) {
        return mTree.stepAt(position);
    }

    public int find(final long minimumNextStart) {
        return mTree.find(minimumNextStart);
    }

    public boolean checkInvariants() {
        return mTree.checkInvariants();
    }

    /** Test-only bridge for {@link ExtentSumTree.SparseDeltaTree}. */
    public static final class SparseDeltaBridge {
        private final ExtentSumTree.SparseDeltaTree mDeltas = new ExtentSumTree.SparseDeltaTree();

        public SparseDeltaBridge() {}

        public boolean addDelta(final int position, final long delta) {
            return mDeltas.addDelta(position, delta);
        }

        public void shiftPositions(final int delta) {
            mDeltas.shiftPositions(delta);
        }

        public long deltaAt(final int position) {
            return mDeltas.deltaAt(position);
        }

        public long prefixSum(final int exclusiveEnd) {
            return mDeltas.prefixSum(exclusiveEnd);
        }

        public int entryCount() {
            return mDeltas.entryCount();
        }

        public boolean checkInvariants() {
            return mDeltas.checkInvariants();
        }
    }
}
