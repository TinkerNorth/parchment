// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

/** Run-length compressed B+ SumTree of positive row steps supporting O(log N) queries and edits. */
final class ExtentRunTree {
    interface StepReader {
        /**
         * Returns the positive row step at {@code position}, or {@code <= 0} when unavailable.
         *
         * @param position adapter item position
         * @return positive step in pixels, or {@code <= 0}
         */
        long stepAt(int position);
    }

    private static final long NO_START = -1L;
    private static final int NO_POSITION = -1;

    private ExtentRunNodes.RunNode mRoot;
    private int mHeight;

    int rowCount() {
        return mRoot == null ? 0 : mRoot.mRowCount;
    }

    int runCount() {
        return mRoot == null ? 0 : mRoot.mRunCount;
    }

    long totalExtent() {
        return mRoot == null ? 0L : mRoot.mSum;
    }

    long estimatedBytes() {
        return mRoot == null ? 0L : mRoot.estimatedBytes();
    }

    void clear() {
        mRoot = null;
        mHeight = 0;
    }

    long start(final int cell) {
        if (cell < 0 || cell > rowCount()) {
            return NO_START;
        }
        if (cell == 0) {
            return 0L;
        }
        if (cell == mRoot.mRowCount) {
            return mRoot.mSum;
        }
        int remaining = cell;
        long offset = 0L;
        ExtentRunNodes.RunNode node = mRoot;
        while (!node.isLeaf()) {
            final ExtentRunNodes.RunInternal internal = (ExtentRunNodes.RunInternal) node;
            for (int index = 0; index < internal.mSize; index++) {
                final int childRows = internal.mChildCounts[index];
                if (remaining < childRows) {
                    node = internal.mChildren[index];
                    break;
                }
                remaining -= childRows;
                offset += internal.mChildSums[index];
            }
        }
        final ExtentRunNodes.RunLeaf leaf = (ExtentRunNodes.RunLeaf) node;
        for (int index = 0; index < leaf.mSize; index++) {
            final int runLength = leaf.mLengths[index];
            final long step = leaf.mSteps[index];
            if (remaining < runLength) {
                return offset + (long) remaining * step;
            }
            remaining -= runLength;
            offset += (long) runLength * step;
        }
        return offset;
    }

    long stepAt(final int position) {
        if (mRoot == null || position < 0 || position >= mRoot.mRowCount) {
            return NO_START;
        }
        int remaining = position;
        ExtentRunNodes.RunNode node = mRoot;
        while (!node.isLeaf()) {
            final ExtentRunNodes.RunInternal internal = (ExtentRunNodes.RunInternal) node;
            for (int index = 0; index < internal.mSize; index++) {
                final int childRows = internal.mChildCounts[index];
                if (remaining < childRows) {
                    node = internal.mChildren[index];
                    break;
                }
                remaining -= childRows;
            }
        }
        final ExtentRunNodes.RunLeaf leaf = (ExtentRunNodes.RunLeaf) node;
        for (int index = 0; index < leaf.mSize; index++) {
            final int runLength = leaf.mLengths[index];
            if (remaining < runLength) {
                return leaf.mSteps[index];
            }
            remaining -= runLength;
        }
        return NO_START;
    }

    int find(final long minimumNextStart) {
        if (mRoot == null || mRoot.mRowCount == 0) {
            return NO_POSITION;
        }
        if (minimumNextStart <= 0L) {
            return 0;
        }
        if (minimumNextStart > mRoot.mSum) {
            return mRoot.mRowCount - 1;
        }
        long remaining = minimumNextStart;
        int cell = 0;
        ExtentRunNodes.RunNode node = mRoot;
        while (!node.isLeaf()) {
            final ExtentRunNodes.RunInternal internal = (ExtentRunNodes.RunInternal) node;
            for (int index = 0; index < internal.mSize; index++) {
                final long childSum = internal.mChildSums[index];
                if (remaining <= childSum) {
                    node = internal.mChildren[index];
                    break;
                }
                remaining -= childSum;
                cell += internal.mChildCounts[index];
            }
        }
        final ExtentRunNodes.RunLeaf leaf = (ExtentRunNodes.RunLeaf) node;
        for (int index = 0; index < leaf.mSize; index++) {
            final int runLength = leaf.mLengths[index];
            final long step = leaf.mSteps[index];
            final long runSum = (long) runLength * step;
            if (remaining <= runSum) {
                final long offsetInRun = (remaining - 1L) / step;
                return cell + (int) offsetInRun;
            }
            remaining -= runSum;
            cell += runLength;
        }
        return mRoot.mRowCount - 1;
    }

    boolean appendRun(final int length, final long step) {
        if (length <= 0 || step <= 0L) {
            return false;
        }
        if (step > Long.MAX_VALUE / length) {
            return false;
        }
        final long runSum = (long) length * step;
        if (mRoot != null) {
            if (mRoot.mRowCount > Integer.MAX_VALUE - length) {
                return false;
            }
            if (mRoot.mSum > Long.MAX_VALUE - runSum) {
                return false;
            }
        }
        if (mRoot == null) {
            mRoot = ExtentRunNodes.createSingleRunLeaf(length, step, runSum);
            mHeight = 0;
            return true;
        }
        final ExtentRunNodes.RunNode overflow =
                ExtentRunNodes.appendToRightEdge(mRoot, length, step, runSum);
        if (overflow != null) {
            mRoot = ExtentRunNodes.parentOf(mRoot, overflow);
            mHeight++;
        }
        return true;
    }

    boolean setStep(final int position, final long newStep) {
        if (mRoot == null || position < 0 || position >= mRoot.mRowCount || newStep <= 0L) {
            return false;
        }
        final long currentStep = stepAt(position);
        if (currentStep == newStep) {
            return true;
        }
        final long delta = newStep - currentStep;
        if (delta > 0L && mRoot.mSum > Long.MAX_VALUE - delta) {
            return false;
        }
        final ExtentRunNodes.RunSplit first = ExtentRunNodes.splitByRow(mRoot, mHeight, position);
        final ExtentRunNodes.RunSplit second =
                ExtentRunNodes.splitByRow(first.mRight.mRoot, first.mRight.mHeight, 1);
        final ExtentRunNodes.RunSubtree middle =
                new ExtentRunNodes.RunSubtree(
                        ExtentRunNodes.createSingleRunLeaf(1, newStep, newStep), 0);
        final ExtentRunNodes.RunSubtree merged =
                ExtentRunNodes.joinRunSubtreesCoalescing(
                        ExtentRunNodes.joinRunSubtreesCoalescing(first.mLeft, middle),
                        second.mRight);
        setFromSubtree(merged);
        return true;
    }

    boolean invalidateRange(final int start, final int end, final StepReader source) {
        if (mRoot == null || start >= end) {
            return true;
        }
        final int clampedStart = Math.max(0, start);
        final int clampedEnd = Math.min(end, mRoot.mRowCount);
        if (clampedStart >= clampedEnd) {
            return true;
        }
        final ExtentRunTree replacement = new ExtentRunTree();
        for (int position = clampedStart; position < clampedEnd; position++) {
            final long step = source.stepAt(position);
            if (step <= 0L || !replacement.appendRun(1, step)) {
                return false;
            }
        }
        if (mRoot == null
                || clampedEnd > mRoot.mRowCount
                || replacement.rowCount() != clampedEnd - clampedStart) {
            return false;
        }
        final long oldRangeSum = start(clampedEnd) - start(clampedStart);
        final long newRangeSum = replacement.totalExtent();
        final long delta = newRangeSum - oldRangeSum;
        if (delta > 0L && mRoot.mSum > Long.MAX_VALUE - delta) {
            return false;
        }
        final ExtentRunNodes.RunSplit first =
                ExtentRunNodes.splitByRow(mRoot, mHeight, clampedStart);
        final ExtentRunNodes.RunSplit second =
                ExtentRunNodes.splitByRow(
                        first.mRight.mRoot, first.mRight.mHeight, clampedEnd - clampedStart);
        final ExtentRunNodes.RunSubtree middle =
                new ExtentRunNodes.RunSubtree(replacement.mRoot, replacement.mHeight);
        final ExtentRunNodes.RunSubtree merged =
                ExtentRunNodes.joinRunSubtreesCoalescing(
                        ExtentRunNodes.joinRunSubtreesCoalescing(first.mLeft, middle),
                        second.mRight);
        setFromSubtree(merged);
        return true;
    }

    void truncate(final int newRowCount) {
        if (mRoot == null || newRowCount >= mRoot.mRowCount) {
            return;
        }
        if (newRowCount <= 0) {
            clear();
            return;
        }
        final ExtentRunNodes.RunSplit split =
                ExtentRunNodes.splitByRow(mRoot, mHeight, newRowCount);
        setFromSubtree(split.mLeft);
    }

    boolean prependRun(final int length, final long step) {
        return insertRunAt(0, length, step);
    }

    boolean insertRunAt(final int index, final int length, final long step) {
        final int currentCount = rowCount();
        if (index < 0 || index > currentCount || length < 0 || step <= 0L) {
            return false;
        }
        if (length == 0) {
            return true;
        }
        if (step > Long.MAX_VALUE / length) {
            return false;
        }
        final long runSum = (long) length * step;
        if (mRoot != null) {
            if (length > Integer.MAX_VALUE - currentCount) {
                return false;
            }
            if (runSum > Long.MAX_VALUE - mRoot.mSum) {
                return false;
            }
        }
        if (index == currentCount) {
            return appendRun(length, step);
        }
        final ExtentRunNodes.RunSubtree inserted =
                new ExtentRunNodes.RunSubtree(
                        ExtentRunNodes.createSingleRunLeaf(length, step, runSum), 0);
        if (index == 0) {
            final ExtentRunNodes.RunSubtree right = new ExtentRunNodes.RunSubtree(mRoot, mHeight);
            setFromSubtree(ExtentRunNodes.joinRunSubtreesCoalescing(inserted, right));
            return true;
        }
        final ExtentRunNodes.RunSplit split = ExtentRunNodes.splitByRow(mRoot, mHeight, index);
        final ExtentRunNodes.RunSubtree merged =
                ExtentRunNodes.joinRunSubtreesCoalescing(
                        ExtentRunNodes.joinRunSubtreesCoalescing(split.mLeft, inserted),
                        split.mRight);
        setFromSubtree(merged);
        return true;
    }

    boolean splicePrepend(final ExtentRunTree prefix) {
        return spliceInsertAt(0, prefix);
    }

    boolean spliceInsertAt(final int index, final ExtentRunTree inserted) {
        final int currentCount = rowCount();
        if (index < 0 || index > currentCount) {
            return false;
        }
        if (inserted == null || inserted.mRoot == null) {
            return true;
        }
        if (inserted == this) {
            return false;
        }
        if (mRoot != null) {
            if (inserted.mRoot.mRowCount > Integer.MAX_VALUE - currentCount) {
                return false;
            }
            if (inserted.mRoot.mSum > Long.MAX_VALUE - mRoot.mSum) {
                return false;
            }
        }
        final ExtentRunNodes.RunSubtree middle =
                new ExtentRunNodes.RunSubtree(inserted.mRoot, inserted.mHeight);
        inserted.clear();
        if (mRoot == null) {
            setFromSubtree(middle);
            return true;
        }
        if (index == 0) {
            setFromSubtree(
                    ExtentRunNodes.joinRunSubtreesCoalescing(
                            middle, new ExtentRunNodes.RunSubtree(mRoot, mHeight)));
            return true;
        }
        if (index == currentCount) {
            setFromSubtree(
                    ExtentRunNodes.joinRunSubtreesCoalescing(
                            new ExtentRunNodes.RunSubtree(mRoot, mHeight), middle));
            return true;
        }
        final ExtentRunNodes.RunSplit split = ExtentRunNodes.splitByRow(mRoot, mHeight, index);
        final ExtentRunNodes.RunSubtree merged =
                ExtentRunNodes.joinRunSubtreesCoalescing(
                        ExtentRunNodes.joinRunSubtreesCoalescing(split.mLeft, middle),
                        split.mRight);
        setFromSubtree(merged);
        return true;
    }

    boolean checkInvariants() {
        if (mRoot == null) {
            return mHeight == 0;
        }
        final long[] previousStep = new long[] {-1L};
        final int[] previousLength = new int[] {0};
        return ExtentRunNodes.verifyRunNode(mRoot, mHeight, true, previousStep, previousLength);
    }

    private void setFromSubtree(final ExtentRunNodes.RunSubtree subtree) {
        if (subtree == null) {
            mRoot = null;
            mHeight = 0;
        } else {
            mRoot = subtree.mRoot;
            mHeight = subtree.mHeight;
        }
    }
}
