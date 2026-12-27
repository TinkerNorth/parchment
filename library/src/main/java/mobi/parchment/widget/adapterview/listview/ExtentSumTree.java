// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview;

import java.util.Arrays;

/**
 * Run-length compressed B+ SumTree of positive row steps, plus a sparse residual-delta B+ SumTree
 * for patching stale prefix entries in logarithmic time.
 */
final class ExtentSumTree {
    static final int MAX_ENTRIES = 32;
    static final int MIN_ENTRIES = 8;
    private static final int APPEND_LEFT_SPLIT = 24;
    private static final int EVEN_LEFT_SPLIT = MAX_ENTRIES / 2;
    private static final long NO_START = -1L;
    private static final int NO_POSITION = -1;
    private static final long OBJECT_HEADER_BYTES = 16L;
    private static final long ARRAY_HEADER_BYTES = 16L;
    private static final long INT_BYTES = 4L;
    private static final long LONG_BYTES = 8L;
    private static final long REF_BYTES = 8L;

    /** Callback supplying positive row steps ({@code extent + spacing}) on demand. */
    interface StepProvider {
        /**
         * Returns the positive row step at {@code position}, or {@code <= 0} when unavailable.
         *
         * @param position adapter item position
         * @return positive step in pixels, or {@code <= 0}
         */
        long stepAt(int position);
    }

    private RunNode mRoot;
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
        RunNode node = mRoot;
        while (!node.isLeaf()) {
            final RunInternal internal = (RunInternal) node;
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
        final RunLeaf leaf = (RunLeaf) node;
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
        RunNode node = mRoot;
        while (!node.isLeaf()) {
            final RunInternal internal = (RunInternal) node;
            for (int index = 0; index < internal.mSize; index++) {
                final int childRows = internal.mChildCounts[index];
                if (remaining < childRows) {
                    node = internal.mChildren[index];
                    break;
                }
                remaining -= childRows;
            }
        }
        final RunLeaf leaf = (RunLeaf) node;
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
        RunNode node = mRoot;
        while (!node.isLeaf()) {
            final RunInternal internal = (RunInternal) node;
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
        final RunLeaf leaf = (RunLeaf) node;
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
            final RunLeaf leaf = new RunLeaf();
            leaf.mLengths[0] = length;
            leaf.mSteps[0] = step;
            leaf.mSize = 1;
            leaf.mRowCount = length;
            leaf.mRunCount = 1;
            leaf.mSum = runSum;
            mRoot = leaf;
            mHeight = 0;
            return true;
        }
        final RunNode overflow = appendToRightEdge(mRoot, length, step, runSum);
        if (overflow != null) {
            final RunInternal newRoot = new RunInternal();
            newRoot.mChildren[0] = mRoot;
            newRoot.mChildren[1] = overflow;
            newRoot.mSize = 2;
            newRoot.refresh();
            mRoot = newRoot;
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
        final RunSplit first = splitByRow(mRoot, mHeight, position);
        final RunSplit second = splitByRow(first.mRight.mRoot, first.mRight.mHeight, 1);
        final RunLeaf single = new RunLeaf();
        single.mLengths[0] = 1;
        single.mSteps[0] = newStep;
        single.mSize = 1;
        single.mRowCount = 1;
        single.mRunCount = 1;
        single.mSum = newStep;
        final RunSubtree middle = new RunSubtree(single, 0);
        final RunSubtree merged =
                joinRunSubtreesCoalescing(
                        joinRunSubtreesCoalescing(first.mLeft, middle), second.mRight);
        setFromSubtree(merged);
        return true;
    }

    boolean invalidateRange(final int start, final int end, final StepProvider provider) {
        if (mRoot == null || start >= end) {
            return true;
        }
        final int clampedStart = Math.max(0, start);
        final int clampedEnd = Math.min(end, mRoot.mRowCount);
        if (clampedStart >= clampedEnd) {
            return true;
        }
        final ExtentSumTree replacement = new ExtentSumTree();
        for (int position = clampedStart; position < clampedEnd; position++) {
            final long step = provider.stepAt(position);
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
        final RunSplit first = splitByRow(mRoot, mHeight, clampedStart);
        final RunSplit second =
                splitByRow(first.mRight.mRoot, first.mRight.mHeight, clampedEnd - clampedStart);
        final RunSubtree middle = new RunSubtree(replacement.mRoot, replacement.mHeight);
        final RunSubtree merged =
                joinRunSubtreesCoalescing(
                        joinRunSubtreesCoalescing(first.mLeft, middle), second.mRight);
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
        final RunSplit split = splitByRow(mRoot, mHeight, newRowCount);
        setFromSubtree(split.mLeft);
    }

    boolean prependRun(final int length, final long step) {
        if (length < 0 || step <= 0L) {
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
            if (length > Integer.MAX_VALUE - mRoot.mRowCount) {
                return false;
            }
            if (runSum > Long.MAX_VALUE - mRoot.mSum) {
                return false;
            }
        }
        final ExtentSumTree prefix = new ExtentSumTree();
        if (!prefix.appendRun(length, step)) {
            return false;
        }
        return splicePrepend(prefix);
    }

    boolean splicePrepend(final ExtentSumTree prefix) {
        if (prefix == null || prefix.mRoot == null) {
            return true;
        }
        if (prefix == this) {
            return false;
        }
        if (mRoot != null) {
            if (prefix.mRoot.mRowCount > Integer.MAX_VALUE - mRoot.mRowCount) {
                return false;
            }
            if (prefix.mRoot.mSum > Long.MAX_VALUE - mRoot.mSum) {
                return false;
            }
        }
        final RunSubtree left = new RunSubtree(prefix.mRoot, prefix.mHeight);
        prefix.clear();
        if (mRoot == null) {
            setFromSubtree(left);
            return true;
        }
        final RunSubtree right = new RunSubtree(mRoot, mHeight);
        setFromSubtree(joinRunSubtreesCoalescing(left, right));
        return true;
    }

    boolean checkInvariants() {
        if (mRoot == null) {
            return mHeight == 0;
        }
        final long[] previousStep = new long[] {-1L};
        final int[] previousLength = new int[] {0};
        return verifyRunNode(mRoot, mHeight, true, previousStep, previousLength);
    }

    private static boolean verifyRunNode(
            final RunNode node,
            final int height,
            final boolean isRoot,
            final long[] previousStep,
            final int[] previousLength) {
        if (height == 0) {
            if (!node.isLeaf()) {
                return false;
            }
            final RunLeaf leaf = (RunLeaf) node;
            final int minSize = isRoot ? 1 : MIN_ENTRIES;
            if (leaf.mSize < minSize || leaf.mSize > MAX_ENTRIES || leaf.mRunCount != leaf.mSize) {
                return false;
            }
            int rows = 0;
            long sum = 0L;
            for (int index = 0; index < leaf.mSize; index++) {
                final int length = leaf.mLengths[index];
                final long step = leaf.mSteps[index];
                if (length <= 0 || step <= 0L) {
                    return false;
                }
                if (previousStep[0] == step && previousLength[0] <= Integer.MAX_VALUE - length) {
                    return false;
                }
                previousStep[0] = step;
                previousLength[0] = length;
                rows += length;
                sum += (long) length * step;
            }
            return rows == leaf.mRowCount && sum == leaf.mSum;
        }
        if (node.isLeaf()) {
            return false;
        }
        final RunInternal internal = (RunInternal) node;
        final int minSize = isRoot ? 2 : MIN_ENTRIES;
        if (internal.mSize < minSize || internal.mSize > MAX_ENTRIES) {
            return false;
        }
        int rows = 0;
        int runs = 0;
        long sum = 0L;
        for (int index = 0; index < internal.mSize; index++) {
            final RunNode child = internal.mChildren[index];
            if (child == null
                    || !verifyRunNode(child, height - 1, false, previousStep, previousLength)) {
                return false;
            }
            if (internal.mChildCounts[index] != child.mRowCount
                    || internal.mChildSums[index] != child.mSum) {
                return false;
            }
            rows += child.mRowCount;
            runs += child.mRunCount;
            sum += child.mSum;
        }
        return rows == internal.mRowCount && runs == internal.mRunCount && sum == internal.mSum;
    }

    private void setFromSubtree(final RunSubtree subtree) {
        if (subtree == null) {
            mRoot = null;
            mHeight = 0;
        } else {
            mRoot = subtree.mRoot;
            mHeight = subtree.mHeight;
        }
    }

    private static RunNode appendToRightEdge(
            final RunNode node, final int length, final long step, final long runSum) {
        if (node.isLeaf()) {
            final RunLeaf leaf = (RunLeaf) node;
            final int last = leaf.mSize - 1;
            if (leaf.mSteps[last] == step && leaf.mLengths[last] <= Integer.MAX_VALUE - length) {
                leaf.mLengths[last] += length;
                leaf.mRowCount += length;
                leaf.mSum += runSum;
                return null;
            }
            if (leaf.mSize < MAX_ENTRIES) {
                leaf.mLengths[leaf.mSize] = length;
                leaf.mSteps[leaf.mSize] = step;
                leaf.mSize++;
                leaf.mRowCount += length;
                leaf.mRunCount++;
                leaf.mSum += runSum;
                return null;
            }
            final RunLeaf right = new RunLeaf();
            final int moveCount = MAX_ENTRIES - APPEND_LEFT_SPLIT;
            System.arraycopy(leaf.mLengths, APPEND_LEFT_SPLIT, right.mLengths, 0, moveCount);
            System.arraycopy(leaf.mSteps, APPEND_LEFT_SPLIT, right.mSteps, 0, moveCount);
            right.mLengths[moveCount] = length;
            right.mSteps[moveCount] = step;
            right.mSize = moveCount + 1;
            leaf.mSize = APPEND_LEFT_SPLIT;
            leaf.refresh();
            right.refresh();
            return right;
        }
        final RunInternal internal = (RunInternal) node;
        final int last = internal.mSize - 1;
        final RunNode child = internal.mChildren[last];
        final int previousChildRuns = child.mRunCount;
        final RunNode overflow = appendToRightEdge(child, length, step, runSum);
        if (overflow == null) {
            internal.mChildCounts[last] = child.mRowCount;
            internal.mChildSums[last] = child.mSum;
            internal.mRowCount += length;
            internal.mRunCount += child.mRunCount - previousChildRuns;
            internal.mSum += runSum;
            return null;
        }
        return appendChildToInternal(internal, overflow, APPEND_LEFT_SPLIT);
    }

    private static RunInternal appendChildToInternal(
            final RunInternal node, final RunNode newChild, final int splitLeft) {
        if (node.mSize < MAX_ENTRIES) {
            node.mChildren[node.mSize] = newChild;
            node.mSize++;
            node.refresh();
            return null;
        }
        final RunInternal right = new RunInternal();
        final int moveCount = MAX_ENTRIES - splitLeft;
        System.arraycopy(node.mChildren, splitLeft, right.mChildren, 0, moveCount);
        Arrays.fill(node.mChildren, splitLeft, MAX_ENTRIES, null);
        right.mChildren[moveCount] = newChild;
        right.mSize = moveCount + 1;
        node.mSize = splitLeft;
        node.refresh();
        right.refresh();
        return right;
    }

    private static RunInternal insertChildInInternal(
            final RunInternal node, final int index, final RunNode newChild) {
        if (node.mSize < MAX_ENTRIES) {
            final int shiftCount = node.mSize - index;
            if (shiftCount > 0) {
                System.arraycopy(node.mChildren, index, node.mChildren, index + 1, shiftCount);
            }
            node.mChildren[index] = newChild;
            node.mSize++;
            node.refresh();
            return null;
        }
        final RunNode[] combined = new RunNode[MAX_ENTRIES + 1];
        System.arraycopy(node.mChildren, 0, combined, 0, index);
        combined[index] = newChild;
        System.arraycopy(node.mChildren, index, combined, index + 1, MAX_ENTRIES - index);
        final int rightSize = combined.length - EVEN_LEFT_SPLIT;
        System.arraycopy(combined, 0, node.mChildren, 0, EVEN_LEFT_SPLIT);
        Arrays.fill(node.mChildren, EVEN_LEFT_SPLIT, MAX_ENTRIES, null);
        node.mSize = EVEN_LEFT_SPLIT;
        node.refresh();
        final RunInternal right = new RunInternal();
        System.arraycopy(combined, EVEN_LEFT_SPLIT, right.mChildren, 0, rightSize);
        right.mSize = rightSize;
        right.refresh();
        return right;
    }

    private static RunSplit splitByRow(final RunNode node, final int height, final int rowIndex) {
        if (rowIndex == 0) {
            return new RunSplit(null, new RunSubtree(node, height));
        }
        if (rowIndex == node.mRowCount) {
            return new RunSplit(new RunSubtree(node, height), null);
        }
        if (height == 0) {
            final RunLeaf leaf = (RunLeaf) node;
            int remaining = rowIndex;
            for (int index = 0; index < leaf.mSize; index++) {
                final int runLength = leaf.mLengths[index];
                if (remaining < runLength) {
                    final RunLeaf left = new RunLeaf();
                    final RunLeaf right = new RunLeaf();
                    if (remaining == 0) {
                        System.arraycopy(leaf.mLengths, 0, left.mLengths, 0, index);
                        System.arraycopy(leaf.mSteps, 0, left.mSteps, 0, index);
                        left.mSize = index;
                        final int rightCount = leaf.mSize - index;
                        System.arraycopy(leaf.mLengths, index, right.mLengths, 0, rightCount);
                        System.arraycopy(leaf.mSteps, index, right.mSteps, 0, rightCount);
                        right.mSize = rightCount;
                    } else {
                        System.arraycopy(leaf.mLengths, 0, left.mLengths, 0, index);
                        System.arraycopy(leaf.mSteps, 0, left.mSteps, 0, index);
                        left.mLengths[index] = remaining;
                        left.mSteps[index] = leaf.mSteps[index];
                        left.mSize = index + 1;

                        right.mLengths[0] = runLength - remaining;
                        right.mSteps[0] = leaf.mSteps[index];
                        final int tailCount = leaf.mSize - index - 1;
                        if (tailCount > 0) {
                            System.arraycopy(
                                    leaf.mLengths, index + 1, right.mLengths, 1, tailCount);
                            System.arraycopy(leaf.mSteps, index + 1, right.mSteps, 1, tailCount);
                        }
                        right.mSize = tailCount + 1;
                    }
                    left.refresh();
                    right.refresh();
                    return new RunSplit(new RunSubtree(left, 0), new RunSubtree(right, 0));
                }
                remaining -= runLength;
            }
            throw new IllegalStateException("Row index out of leaf range: " + rowIndex);
        }
        final RunInternal internal = (RunInternal) node;
        int remaining = rowIndex;
        for (int index = 0; index < internal.mSize; index++) {
            final int childRows = internal.mChildCounts[index];
            if (remaining == 0) {
                final RunSubtree left = wrapRunChildren(internal, 0, index, height);
                final RunSubtree right = wrapRunChildren(internal, index, internal.mSize, height);
                return new RunSplit(left, right);
            }
            if (remaining < childRows) {
                final RunSplit childSplit =
                        splitByRow(internal.mChildren[index], height - 1, remaining);
                final RunSubtree leftPrefix = wrapRunChildren(internal, 0, index, height);
                final RunSubtree rightSuffix =
                        wrapRunChildren(internal, index + 1, internal.mSize, height);
                final RunSubtree left = joinRunSubtreesRaw(leftPrefix, childSplit.mLeft);
                final RunSubtree right = joinRunSubtreesRaw(childSplit.mRight, rightSuffix);
                return new RunSplit(left, right);
            }
            remaining -= childRows;
        }
        throw new IllegalStateException("Row index out of internal range: " + rowIndex);
    }

    private static RunSubtree wrapRunChildren(
            final RunInternal internal, final int from, final int to, final int parentHeight) {
        final int count = to - from;
        if (count <= 0) {
            return null;
        }
        if (count == 1) {
            return new RunSubtree(internal.mChildren[from], parentHeight - 1);
        }
        final RunInternal copy = new RunInternal();
        System.arraycopy(internal.mChildren, from, copy.mChildren, 0, count);
        copy.mSize = count;
        copy.refresh();
        return new RunSubtree(copy, parentHeight);
    }

    private static RunSubtree joinRunSubtreesCoalescing(
            final RunSubtree left, final RunSubtree right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        final RunLeaf leftEnd = rightmostRunLeaf(left.mRoot);
        final RunLeaf rightStart = leftmostRunLeaf(right.mRoot);
        final int leftLast = leftEnd.mSize - 1;
        final long leftStep = leftEnd.mSteps[leftLast];
        final long rightStep = rightStart.mSteps[0];
        final int leftLength = leftEnd.mLengths[leftLast];
        final int rightLength = rightStart.mLengths[0];
        if (leftStep == rightStep && leftLength <= Integer.MAX_VALUE - rightLength) {
            final RunSplit popped = splitByRow(right.mRoot, right.mHeight, rightLength);
            extendRightmostRun(left.mRoot, rightLength, (long) rightLength * leftStep);
            if (popped.mRight == null) {
                return left;
            }
            return joinRunSubtreesRaw(left, popped.mRight);
        }
        return joinRunSubtreesRaw(left, right);
    }

    private static RunLeaf rightmostRunLeaf(final RunNode root) {
        RunNode node = root;
        while (!node.isLeaf()) {
            final RunInternal internal = (RunInternal) node;
            node = internal.mChildren[internal.mSize - 1];
        }
        return (RunLeaf) node;
    }

    private static RunLeaf leftmostRunLeaf(final RunNode root) {
        RunNode node = root;
        while (!node.isLeaf()) {
            node = ((RunInternal) node).mChildren[0];
        }
        return (RunLeaf) node;
    }

    private static void extendRightmostRun(
            final RunNode node, final int addLength, final long addSum) {
        if (node.isLeaf()) {
            final RunLeaf leaf = (RunLeaf) node;
            leaf.mLengths[leaf.mSize - 1] += addLength;
            leaf.mRowCount += addLength;
            leaf.mSum += addSum;
            return;
        }
        final RunInternal internal = (RunInternal) node;
        final int last = internal.mSize - 1;
        extendRightmostRun(internal.mChildren[last], addLength, addSum);
        internal.mChildCounts[last] += addLength;
        internal.mChildSums[last] += addSum;
        internal.mRowCount += addLength;
        internal.mSum += addSum;
    }

    private static RunSubtree joinRunSubtreesRaw(final RunSubtree left, final RunSubtree right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        if (left.mHeight == right.mHeight) {
            if (left.mRoot.mSize + right.mRoot.mSize <= MAX_ENTRIES) {
                mergeRunNodes(left.mRoot, right.mRoot);
                return new RunSubtree(left.mRoot, left.mHeight);
            }
            if (left.mRoot.mSize < MIN_ENTRIES || right.mRoot.mSize < MIN_ENTRIES) {
                redistributeRunNodes(left.mRoot, right.mRoot);
            }
            final RunInternal newRoot = new RunInternal();
            newRoot.mChildren[0] = left.mRoot;
            newRoot.mChildren[1] = right.mRoot;
            newRoot.mSize = 2;
            newRoot.refresh();
            return new RunSubtree(newRoot, left.mHeight + 1);
        }
        if (left.mHeight > right.mHeight) {
            final RunNode overflow =
                    joinRightRun(left.mRoot, left.mHeight, right.mRoot, right.mHeight);
            if (overflow != null) {
                final RunInternal newRoot = new RunInternal();
                newRoot.mChildren[0] = left.mRoot;
                newRoot.mChildren[1] = overflow;
                newRoot.mSize = 2;
                newRoot.refresh();
                return new RunSubtree(newRoot, left.mHeight + 1);
            }
            return left;
        }
        final RunNode overflow = joinLeftRun(right.mRoot, right.mHeight, left.mRoot, left.mHeight);
        if (overflow != null) {
            final RunInternal newRoot = new RunInternal();
            newRoot.mChildren[0] = right.mRoot;
            newRoot.mChildren[1] = overflow;
            newRoot.mSize = 2;
            newRoot.refresh();
            return new RunSubtree(newRoot, right.mHeight + 1);
        }
        return right;
    }

    private static RunNode joinRightRun(
            final RunNode node, final int height, final RunNode right, final int rightHeight) {
        final RunInternal internal = (RunInternal) node;
        final int lastIndex = internal.mSize - 1;
        if (height == rightHeight + 1) {
            final RunNode last = internal.mChildren[lastIndex];
            if (right.mSize >= MIN_ENTRIES) {
                return appendChildToInternal(internal, right, EVEN_LEFT_SPLIT);
            }
            if (last.mSize + right.mSize <= MAX_ENTRIES) {
                mergeRunNodes(last, right);
                internal.refresh();
                return null;
            }
            redistributeRunNodes(last, right);
            return appendChildToInternal(internal, right, EVEN_LEFT_SPLIT);
        }
        final RunNode overflow =
                joinRightRun(internal.mChildren[lastIndex], height - 1, right, rightHeight);
        if (overflow == null) {
            internal.refresh();
            return null;
        }
        return appendChildToInternal(internal, overflow, EVEN_LEFT_SPLIT);
    }

    private static RunNode joinLeftRun(
            final RunNode node, final int height, final RunNode left, final int leftHeight) {
        final RunInternal internal = (RunInternal) node;
        if (height == leftHeight + 1) {
            final RunNode first = internal.mChildren[0];
            if (left.mSize >= MIN_ENTRIES) {
                return insertChildInInternal(internal, 0, left);
            }
            if (left.mSize + first.mSize <= MAX_ENTRIES) {
                prependRunNodes(left, first);
                internal.refresh();
                return null;
            }
            redistributeRunNodes(left, first);
            return insertChildInInternal(internal, 0, left);
        }
        final RunNode overflow = joinLeftRun(internal.mChildren[0], height - 1, left, leftHeight);
        if (overflow == null) {
            internal.refresh();
            return null;
        }
        return insertChildInInternal(internal, 1, overflow);
    }

    private static void mergeRunNodes(final RunNode target, final RunNode source) {
        if (target.isLeaf()) {
            final RunLeaf dst = (RunLeaf) target;
            final RunLeaf src = (RunLeaf) source;
            System.arraycopy(src.mLengths, 0, dst.mLengths, dst.mSize, src.mSize);
            System.arraycopy(src.mSteps, 0, dst.mSteps, dst.mSize, src.mSize);
            dst.mSize += src.mSize;
            dst.refresh();
            return;
        }
        final RunInternal dst = (RunInternal) target;
        final RunInternal src = (RunInternal) source;
        System.arraycopy(src.mChildren, 0, dst.mChildren, dst.mSize, src.mSize);
        dst.mSize += src.mSize;
        dst.refresh();
    }

    private static void prependRunNodes(final RunNode left, final RunNode target) {
        if (target.isLeaf()) {
            final RunLeaf src = (RunLeaf) left;
            final RunLeaf dst = (RunLeaf) target;
            System.arraycopy(dst.mLengths, 0, dst.mLengths, src.mSize, dst.mSize);
            System.arraycopy(dst.mSteps, 0, dst.mSteps, src.mSize, dst.mSize);
            System.arraycopy(src.mLengths, 0, dst.mLengths, 0, src.mSize);
            System.arraycopy(src.mSteps, 0, dst.mSteps, 0, src.mSize);
            dst.mSize += src.mSize;
            dst.refresh();
            return;
        }
        final RunInternal src = (RunInternal) left;
        final RunInternal dst = (RunInternal) target;
        System.arraycopy(dst.mChildren, 0, dst.mChildren, src.mSize, dst.mSize);
        System.arraycopy(src.mChildren, 0, dst.mChildren, 0, src.mSize);
        dst.mSize += src.mSize;
        dst.refresh();
    }

    private static void redistributeRunNodes(final RunNode left, final RunNode right) {
        final int total = left.mSize + right.mSize;
        final int targetLeft = total / 2;
        final int targetRight = total - targetLeft;
        if (left.isLeaf()) {
            final RunLeaf leftLeaf = (RunLeaf) left;
            final RunLeaf rightLeaf = (RunLeaf) right;
            if (leftLeaf.mSize < targetLeft) {
                final int move = targetLeft - leftLeaf.mSize;
                System.arraycopy(rightLeaf.mLengths, 0, leftLeaf.mLengths, leftLeaf.mSize, move);
                System.arraycopy(rightLeaf.mSteps, 0, leftLeaf.mSteps, leftLeaf.mSize, move);
                System.arraycopy(rightLeaf.mLengths, move, rightLeaf.mLengths, 0, targetRight);
                System.arraycopy(rightLeaf.mSteps, move, rightLeaf.mSteps, 0, targetRight);
            } else {
                final int move = leftLeaf.mSize - targetLeft;
                System.arraycopy(rightLeaf.mLengths, 0, rightLeaf.mLengths, move, rightLeaf.mSize);
                System.arraycopy(rightLeaf.mSteps, 0, rightLeaf.mSteps, move, rightLeaf.mSize);
                System.arraycopy(leftLeaf.mLengths, targetLeft, rightLeaf.mLengths, 0, move);
                System.arraycopy(leftLeaf.mSteps, targetLeft, rightLeaf.mSteps, 0, move);
            }
            leftLeaf.mSize = targetLeft;
            rightLeaf.mSize = targetRight;
            leftLeaf.refresh();
            rightLeaf.refresh();
            return;
        }
        final RunInternal leftInternal = (RunInternal) left;
        final RunInternal rightInternal = (RunInternal) right;
        if (leftInternal.mSize < targetLeft) {
            final int move = targetLeft - leftInternal.mSize;
            final int oldRight = rightInternal.mSize;
            System.arraycopy(
                    rightInternal.mChildren, 0, leftInternal.mChildren, leftInternal.mSize, move);
            System.arraycopy(
                    rightInternal.mChildren, move, rightInternal.mChildren, 0, targetRight);
            Arrays.fill(rightInternal.mChildren, targetRight, oldRight, null);
        } else {
            final int move = leftInternal.mSize - targetLeft;
            final int oldLeft = leftInternal.mSize;
            System.arraycopy(
                    rightInternal.mChildren, 0, rightInternal.mChildren, move, rightInternal.mSize);
            System.arraycopy(leftInternal.mChildren, targetLeft, rightInternal.mChildren, 0, move);
            Arrays.fill(leftInternal.mChildren, targetLeft, oldLeft, null);
        }
        leftInternal.mSize = targetLeft;
        rightInternal.mSize = targetRight;
        leftInternal.refresh();
        rightInternal.refresh();
    }

    private abstract static class RunNode {
        int mSize;
        int mRowCount;
        int mRunCount;
        long mSum;

        abstract boolean isLeaf();

        abstract long estimatedBytes();
    }

    private static final class RunLeaf extends RunNode {
        final int[] mLengths = new int[MAX_ENTRIES];
        final long[] mSteps = new long[MAX_ENTRIES];

        @Override
        boolean isLeaf() {
            return true;
        }

        @Override
        long estimatedBytes() {
            return OBJECT_HEADER_BYTES
                    + 3L * INT_BYTES
                    + LONG_BYTES
                    + (ARRAY_HEADER_BYTES + (long) mLengths.length * INT_BYTES)
                    + (ARRAY_HEADER_BYTES + (long) mSteps.length * LONG_BYTES);
        }

        void refresh() {
            int rows = 0;
            long sum = 0L;
            for (int index = 0; index < mSize; index++) {
                rows += mLengths[index];
                sum += (long) mLengths[index] * mSteps[index];
            }
            mRowCount = rows;
            mRunCount = mSize;
            mSum = sum;
        }
    }

    private static final class RunInternal extends RunNode {
        final int[] mChildCounts = new int[MAX_ENTRIES];
        final long[] mChildSums = new long[MAX_ENTRIES];
        final RunNode[] mChildren = new RunNode[MAX_ENTRIES];

        @Override
        boolean isLeaf() {
            return false;
        }

        @Override
        long estimatedBytes() {
            long bytes =
                    OBJECT_HEADER_BYTES
                            + 3L * INT_BYTES
                            + LONG_BYTES
                            + (ARRAY_HEADER_BYTES + (long) mChildCounts.length * INT_BYTES)
                            + (ARRAY_HEADER_BYTES + (long) mChildSums.length * LONG_BYTES)
                            + (ARRAY_HEADER_BYTES + (long) mChildren.length * REF_BYTES);
            for (int index = 0; index < mSize; index++) {
                bytes += mChildren[index].estimatedBytes();
            }
            return bytes;
        }

        void refresh() {
            int rows = 0;
            int runs = 0;
            long sum = 0L;
            for (int index = 0; index < mSize; index++) {
                final RunNode child = mChildren[index];
                mChildCounts[index] = child.mRowCount;
                mChildSums[index] = child.mSum;
                rows += child.mRowCount;
                runs += child.mRunCount;
                sum += child.mSum;
            }
            mRowCount = rows;
            mRunCount = runs;
            mSum = sum;
        }
    }

    private static final class RunSubtree {
        final RunNode mRoot;
        final int mHeight;

        RunSubtree(final RunNode root, final int height) {
            mRoot = root;
            mHeight = height;
        }
    }

    private static final class RunSplit {
        final RunSubtree mLeft;
        final RunSubtree mRight;

        RunSplit(final RunSubtree left, final RunSubtree right) {
            mLeft = left;
            mRight = right;
        }
    }

    /**
     * Sparse residual-delta B+ SumTree storing only patched {@code (position, delta)} pairs with
     * non-zero delta. Allocates zero nodes while empty.
     */
    static final class SparseDeltaTree {
        private DeltaNode mRoot;
        private int mHeight;

        int entryCount() {
            return mRoot == null ? 0 : mRoot.mEntryCount;
        }

        long estimatedBytes() {
            return mRoot == null ? 0L : mRoot.estimatedBytes();
        }

        long deltaAt(final int position) {
            if (mRoot == null || position < 0) {
                return 0L;
            }
            DeltaNode node = mRoot;
            while (!node.isLeaf()) {
                final DeltaInternal internal = (DeltaInternal) node;
                final int childIndex = findChildForKey(internal, position);
                if (childIndex < 0) {
                    return 0L;
                }
                node = internal.mChildren[childIndex];
            }
            final DeltaLeaf leaf = (DeltaLeaf) node;
            final int index = binarySearchKey(leaf.mPositions, leaf.mSize, position);
            return index >= 0 ? leaf.mDeltas[index] : 0L;
        }

        long prefixSum(final int exclusiveEnd) {
            if (mRoot == null || exclusiveEnd <= 0) {
                return 0L;
            }
            long sum = 0L;
            DeltaNode node = mRoot;
            while (!node.isLeaf()) {
                final DeltaInternal internal = (DeltaInternal) node;
                DeltaNode next = null;
                for (int index = 0; index < internal.mSize; index++) {
                    if (internal.mMaxKeys[index] < exclusiveEnd) {
                        sum += internal.mChildSums[index];
                    } else {
                        next = internal.mChildren[index];
                        break;
                    }
                }
                if (next == null) {
                    return sum;
                }
                node = next;
            }
            final DeltaLeaf leaf = (DeltaLeaf) node;
            for (int index = 0;
                    index < leaf.mSize && leaf.mPositions[index] < exclusiveEnd;
                    index++) {
                sum += leaf.mDeltas[index];
            }
            return sum;
        }

        boolean addDelta(final int position, final long delta) {
            if (position < 0) {
                return false;
            }
            if (delta == 0L) {
                return true;
            }
            if (mRoot == null) {
                final DeltaLeaf leaf = new DeltaLeaf();
                leaf.mPositions[0] = position;
                leaf.mDeltas[0] = delta;
                leaf.mSize = 1;
                leaf.refresh();
                mRoot = leaf;
                mHeight = 0;
                return true;
            }
            final long existing = deltaAt(position);
            if (willAddOverflow(existing, delta)) {
                return false;
            }
            final long updated = existing + delta;
            final long basePos = mRoot.mPosSum - (existing > 0L ? existing : 0L);
            final long baseNeg = mRoot.mNegSum - (existing < 0L ? existing : 0L);
            final long addPos = updated > 0L ? updated : 0L;
            final long addNeg = updated < 0L ? updated : 0L;
            if (willAddOverflow(basePos, addPos) || willAddOverflow(baseNeg, addNeg)) {
                return false;
            }
            if (existing != 0L && updated == 0L) {
                clearRangeLong(position, (long) position + 1L);
                return true;
            }
            final DeltaNode overflow = insertOrUpdateDelta(mRoot, position, delta);
            if (overflow != null) {
                final DeltaInternal newRoot = new DeltaInternal();
                newRoot.mChildren[0] = mRoot;
                newRoot.mChildren[1] = overflow;
                newRoot.mSize = 2;
                newRoot.refresh();
                mRoot = newRoot;
                mHeight++;
            }
            return true;
        }

        private static boolean willAddOverflow(final long a, final long b) {
            final long sum = a + b;
            return ((a ^ sum) & (b ^ sum)) < 0L;
        }

        void clearRange(final int start, final int end) {
            if (mRoot == null || start >= end) {
                return;
            }
            clearRangeLong(Math.max(0, start), end);
        }

        void shiftPositions(final int delta) {
            if (delta <= 0 || mRoot == null) {
                return;
            }
            final int maxSafeKey = Integer.MAX_VALUE - delta;
            if (mRoot.mMaxKey > maxSafeKey) {
                clearRangeLong((long) maxSafeKey + 1L, (long) Integer.MAX_VALUE + 1L);
                if (mRoot == null) {
                    return;
                }
            }
            shiftNodePositions(mRoot, delta);
        }

        private static void shiftNodePositions(final DeltaNode node, final int delta) {
            if (node.isLeaf()) {
                final DeltaLeaf leaf = (DeltaLeaf) node;
                for (int index = 0; index < leaf.mSize; index++) {
                    leaf.mPositions[index] += delta;
                }
                leaf.mMaxKey += delta;
                return;
            }
            final DeltaInternal internal = (DeltaInternal) node;
            for (int index = 0; index < internal.mSize; index++) {
                internal.mMaxKeys[index] += delta;
                shiftNodePositions(internal.mChildren[index], delta);
            }
            internal.mMaxKey += delta;
        }

        boolean checkInvariants() {
            if (mRoot == null) {
                return mHeight == 0;
            }
            final long[] previousKey = new long[] {-1L};
            return verifyDeltaNode(mRoot, mHeight, true, previousKey);
        }

        private static boolean verifyDeltaNode(
                final DeltaNode node,
                final int height,
                final boolean isRoot,
                final long[] previousKey) {
            if (height == 0) {
                if (!node.isLeaf()) {
                    return false;
                }
                final DeltaLeaf leaf = (DeltaLeaf) node;
                final int minSize = isRoot ? 1 : MIN_ENTRIES;
                if (leaf.mSize < minSize
                        || leaf.mSize > MAX_ENTRIES
                        || leaf.mEntryCount != leaf.mSize) {
                    return false;
                }
                long sum = 0L;
                long posSum = 0L;
                long negSum = 0L;
                for (int index = 0; index < leaf.mSize; index++) {
                    final int key = leaf.mPositions[index];
                    final long delta = leaf.mDeltas[index];
                    if (key < 0 || delta == 0L || (long) key <= previousKey[0]) {
                        return false;
                    }
                    previousKey[0] = key;
                    sum += delta;
                    if (delta > 0L) {
                        posSum += delta;
                    } else {
                        negSum += delta;
                    }
                }
                return sum == leaf.mSum
                        && posSum == leaf.mPosSum
                        && negSum == leaf.mNegSum
                        && leaf.mMaxKey == leaf.mPositions[leaf.mSize - 1];
            }
            if (node.isLeaf()) {
                return false;
            }
            final DeltaInternal internal = (DeltaInternal) node;
            final int minSize = isRoot ? 2 : MIN_ENTRIES;
            if (internal.mSize < minSize || internal.mSize > MAX_ENTRIES) {
                return false;
            }
            int entries = 0;
            long sum = 0L;
            long posSum = 0L;
            long negSum = 0L;
            for (int index = 0; index < internal.mSize; index++) {
                final DeltaNode child = internal.mChildren[index];
                if (child == null || !verifyDeltaNode(child, height - 1, false, previousKey)) {
                    return false;
                }
                if (internal.mMaxKeys[index] != child.mMaxKey
                        || internal.mChildSums[index] != child.mSum) {
                    return false;
                }
                entries += child.mEntryCount;
                sum += child.mSum;
                posSum += child.mPosSum;
                negSum += child.mNegSum;
            }
            return entries == internal.mEntryCount
                    && sum == internal.mSum
                    && posSum == internal.mPosSum
                    && negSum == internal.mNegSum
                    && internal.mMaxKey == internal.mMaxKeys[internal.mSize - 1];
        }

        private void clearRangeLong(final long start, final long end) {
            if (mRoot == null || start >= end) {
                return;
            }
            final DeltaSplit first = splitDeltaByKey(mRoot, mHeight, start);
            if (first.mRight == null) {
                return;
            }
            final DeltaSplit second =
                    splitDeltaByKey(first.mRight.mRoot, first.mRight.mHeight, end);
            setFromDeltaSubtree(joinDeltaSubtrees(first.mLeft, second.mRight));
        }

        private void setFromDeltaSubtree(final DeltaSubtree subtree) {
            if (subtree == null) {
                mRoot = null;
                mHeight = 0;
            } else {
                mRoot = subtree.mRoot;
                mHeight = subtree.mHeight;
            }
        }

        private static DeltaNode insertOrUpdateDelta(
                final DeltaNode node, final int position, final long delta) {
            if (node.isLeaf()) {
                final DeltaLeaf leaf = (DeltaLeaf) node;
                final int found = binarySearchKey(leaf.mPositions, leaf.mSize, position);
                if (found >= 0) {
                    leaf.mDeltas[found] += delta;
                    leaf.refresh();
                    return null;
                }
                final int insertIndex = ~found;
                if (leaf.mSize < MAX_ENTRIES) {
                    final int shift = leaf.mSize - insertIndex;
                    if (shift > 0) {
                        System.arraycopy(
                                leaf.mPositions,
                                insertIndex,
                                leaf.mPositions,
                                insertIndex + 1,
                                shift);
                        System.arraycopy(
                                leaf.mDeltas, insertIndex, leaf.mDeltas, insertIndex + 1, shift);
                    }
                    leaf.mPositions[insertIndex] = position;
                    leaf.mDeltas[insertIndex] = delta;
                    leaf.mSize++;
                    leaf.refresh();
                    return null;
                }
                final int[] combinedKeys = new int[MAX_ENTRIES + 1];
                final long[] combinedDeltas = new long[MAX_ENTRIES + 1];
                System.arraycopy(leaf.mPositions, 0, combinedKeys, 0, insertIndex);
                System.arraycopy(leaf.mDeltas, 0, combinedDeltas, 0, insertIndex);
                combinedKeys[insertIndex] = position;
                combinedDeltas[insertIndex] = delta;
                final int tail = MAX_ENTRIES - insertIndex;
                System.arraycopy(leaf.mPositions, insertIndex, combinedKeys, insertIndex + 1, tail);
                System.arraycopy(leaf.mDeltas, insertIndex, combinedDeltas, insertIndex + 1, tail);
                final int rightSize = combinedKeys.length - EVEN_LEFT_SPLIT;
                System.arraycopy(combinedKeys, 0, leaf.mPositions, 0, EVEN_LEFT_SPLIT);
                System.arraycopy(combinedDeltas, 0, leaf.mDeltas, 0, EVEN_LEFT_SPLIT);
                leaf.mSize = EVEN_LEFT_SPLIT;
                leaf.refresh();
                final DeltaLeaf right = new DeltaLeaf();
                System.arraycopy(combinedKeys, EVEN_LEFT_SPLIT, right.mPositions, 0, rightSize);
                System.arraycopy(combinedDeltas, EVEN_LEFT_SPLIT, right.mDeltas, 0, rightSize);
                right.mSize = rightSize;
                right.refresh();
                return right;
            }
            final DeltaInternal internal = (DeltaInternal) node;
            int childIndex = findChildForKey(internal, position);
            if (childIndex < 0) {
                childIndex = internal.mSize - 1;
            }
            final DeltaNode overflow =
                    insertOrUpdateDelta(internal.mChildren[childIndex], position, delta);
            if (overflow == null) {
                internal.refresh();
                return null;
            }
            return insertDeltaChildInInternal(internal, childIndex + 1, overflow);
        }

        private static DeltaInternal insertDeltaChildInInternal(
                final DeltaInternal node, final int index, final DeltaNode newChild) {
            if (node.mSize < MAX_ENTRIES) {
                final int shift = node.mSize - index;
                if (shift > 0) {
                    System.arraycopy(node.mChildren, index, node.mChildren, index + 1, shift);
                }
                node.mChildren[index] = newChild;
                node.mSize++;
                node.refresh();
                return null;
            }
            final DeltaNode[] combined = new DeltaNode[MAX_ENTRIES + 1];
            System.arraycopy(node.mChildren, 0, combined, 0, index);
            combined[index] = newChild;
            System.arraycopy(node.mChildren, index, combined, index + 1, MAX_ENTRIES - index);
            final int rightSize = combined.length - EVEN_LEFT_SPLIT;
            System.arraycopy(combined, 0, node.mChildren, 0, EVEN_LEFT_SPLIT);
            Arrays.fill(node.mChildren, EVEN_LEFT_SPLIT, MAX_ENTRIES, null);
            node.mSize = EVEN_LEFT_SPLIT;
            node.refresh();
            final DeltaInternal right = new DeltaInternal();
            System.arraycopy(combined, EVEN_LEFT_SPLIT, right.mChildren, 0, rightSize);
            right.mSize = rightSize;
            right.refresh();
            return right;
        }

        private static DeltaSplit splitDeltaByKey(
                final DeltaNode node, final int height, final long key) {
            if ((long) node.mMaxKey < key) {
                return new DeltaSplit(new DeltaSubtree(node, height), null);
            }
            if (height == 0) {
                final DeltaLeaf leaf = (DeltaLeaf) node;
                int splitIndex = 0;
                while (splitIndex < leaf.mSize && (long) leaf.mPositions[splitIndex] < key) {
                    splitIndex++;
                }
                if (splitIndex == 0) {
                    return new DeltaSplit(null, new DeltaSubtree(leaf, 0));
                }
                if (splitIndex == leaf.mSize) {
                    return new DeltaSplit(new DeltaSubtree(leaf, 0), null);
                }
                final DeltaLeaf left = new DeltaLeaf();
                System.arraycopy(leaf.mPositions, 0, left.mPositions, 0, splitIndex);
                System.arraycopy(leaf.mDeltas, 0, left.mDeltas, 0, splitIndex);
                left.mSize = splitIndex;
                left.refresh();
                final int rightSize = leaf.mSize - splitIndex;
                final DeltaLeaf right = new DeltaLeaf();
                System.arraycopy(leaf.mPositions, splitIndex, right.mPositions, 0, rightSize);
                System.arraycopy(leaf.mDeltas, splitIndex, right.mDeltas, 0, rightSize);
                right.mSize = rightSize;
                right.refresh();
                return new DeltaSplit(new DeltaSubtree(left, 0), new DeltaSubtree(right, 0));
            }
            final DeltaInternal internal = (DeltaInternal) node;
            int childIndex = 0;
            while (childIndex < internal.mSize && (long) internal.mMaxKeys[childIndex] < key) {
                childIndex++;
            }
            final DeltaSplit childSplit =
                    splitDeltaByKey(internal.mChildren[childIndex], height - 1, key);
            final DeltaSubtree leftPrefix = wrapDeltaChildren(internal, 0, childIndex, height);
            final DeltaSubtree rightSuffix =
                    wrapDeltaChildren(internal, childIndex + 1, internal.mSize, height);
            final DeltaSubtree left = joinDeltaSubtrees(leftPrefix, childSplit.mLeft);
            final DeltaSubtree right = joinDeltaSubtrees(childSplit.mRight, rightSuffix);
            return new DeltaSplit(left, right);
        }

        private static DeltaSubtree wrapDeltaChildren(
                final DeltaInternal internal,
                final int from,
                final int to,
                final int parentHeight) {
            final int count = to - from;
            if (count <= 0) {
                return null;
            }
            if (count == 1) {
                return new DeltaSubtree(internal.mChildren[from], parentHeight - 1);
            }
            final DeltaInternal copy = new DeltaInternal();
            System.arraycopy(internal.mChildren, from, copy.mChildren, 0, count);
            copy.mSize = count;
            copy.refresh();
            return new DeltaSubtree(copy, parentHeight);
        }

        private static DeltaSubtree joinDeltaSubtrees(
                final DeltaSubtree left, final DeltaSubtree right) {
            if (left == null) {
                return right;
            }
            if (right == null) {
                return left;
            }
            if (left.mHeight == right.mHeight) {
                if (left.mRoot.mSize + right.mRoot.mSize <= MAX_ENTRIES) {
                    mergeDeltaNodes(left.mRoot, right.mRoot);
                    return new DeltaSubtree(left.mRoot, left.mHeight);
                }
                if (left.mRoot.mSize < MIN_ENTRIES || right.mRoot.mSize < MIN_ENTRIES) {
                    redistributeDeltaNodes(left.mRoot, right.mRoot);
                }
                final DeltaInternal newRoot = new DeltaInternal();
                newRoot.mChildren[0] = left.mRoot;
                newRoot.mChildren[1] = right.mRoot;
                newRoot.mSize = 2;
                newRoot.refresh();
                return new DeltaSubtree(newRoot, left.mHeight + 1);
            }
            if (left.mHeight > right.mHeight) {
                final DeltaNode overflow =
                        joinRightDelta(left.mRoot, left.mHeight, right.mRoot, right.mHeight);
                if (overflow != null) {
                    final DeltaInternal newRoot = new DeltaInternal();
                    newRoot.mChildren[0] = left.mRoot;
                    newRoot.mChildren[1] = overflow;
                    newRoot.mSize = 2;
                    newRoot.refresh();
                    return new DeltaSubtree(newRoot, left.mHeight + 1);
                }
                return left;
            }
            final DeltaNode overflow =
                    joinLeftDelta(right.mRoot, right.mHeight, left.mRoot, left.mHeight);
            if (overflow != null) {
                final DeltaInternal newRoot = new DeltaInternal();
                newRoot.mChildren[0] = right.mRoot;
                newRoot.mChildren[1] = overflow;
                newRoot.mSize = 2;
                newRoot.refresh();
                return new DeltaSubtree(newRoot, right.mHeight + 1);
            }
            return right;
        }

        private static DeltaNode joinRightDelta(
                final DeltaNode node,
                final int height,
                final DeltaNode right,
                final int rightHeight) {
            final DeltaInternal internal = (DeltaInternal) node;
            final int lastIndex = internal.mSize - 1;
            if (height == rightHeight + 1) {
                final DeltaNode last = internal.mChildren[lastIndex];
                if (right.mSize >= MIN_ENTRIES) {
                    return insertDeltaChildInInternal(internal, internal.mSize, right);
                }
                if (last.mSize + right.mSize <= MAX_ENTRIES) {
                    mergeDeltaNodes(last, right);
                    internal.refresh();
                    return null;
                }
                redistributeDeltaNodes(last, right);
                return insertDeltaChildInInternal(internal, internal.mSize, right);
            }
            final DeltaNode overflow =
                    joinRightDelta(internal.mChildren[lastIndex], height - 1, right, rightHeight);
            if (overflow == null) {
                internal.refresh();
                return null;
            }
            return insertDeltaChildInInternal(internal, internal.mSize, overflow);
        }

        private static DeltaNode joinLeftDelta(
                final DeltaNode node,
                final int height,
                final DeltaNode left,
                final int leftHeight) {
            final DeltaInternal internal = (DeltaInternal) node;
            if (height == leftHeight + 1) {
                final DeltaNode first = internal.mChildren[0];
                if (left.mSize >= MIN_ENTRIES) {
                    return insertDeltaChildInInternal(internal, 0, left);
                }
                if (left.mSize + first.mSize <= MAX_ENTRIES) {
                    prependDeltaNodes(left, first);
                    internal.refresh();
                    return null;
                }
                redistributeDeltaNodes(left, first);
                return insertDeltaChildInInternal(internal, 0, left);
            }
            final DeltaNode overflow =
                    joinLeftDelta(internal.mChildren[0], height - 1, left, leftHeight);
            if (overflow == null) {
                internal.refresh();
                return null;
            }
            return insertDeltaChildInInternal(internal, 1, overflow);
        }

        private static void mergeDeltaNodes(final DeltaNode target, final DeltaNode source) {
            if (target.isLeaf()) {
                final DeltaLeaf dst = (DeltaLeaf) target;
                final DeltaLeaf src = (DeltaLeaf) source;
                System.arraycopy(src.mPositions, 0, dst.mPositions, dst.mSize, src.mSize);
                System.arraycopy(src.mDeltas, 0, dst.mDeltas, dst.mSize, src.mSize);
                dst.mSize += src.mSize;
                dst.refresh();
                return;
            }
            final DeltaInternal dst = (DeltaInternal) target;
            final DeltaInternal src = (DeltaInternal) source;
            System.arraycopy(src.mChildren, 0, dst.mChildren, dst.mSize, src.mSize);
            dst.mSize += src.mSize;
            dst.refresh();
        }

        private static void prependDeltaNodes(final DeltaNode left, final DeltaNode target) {
            if (target.isLeaf()) {
                final DeltaLeaf src = (DeltaLeaf) left;
                final DeltaLeaf dst = (DeltaLeaf) target;
                System.arraycopy(dst.mPositions, 0, dst.mPositions, src.mSize, dst.mSize);
                System.arraycopy(dst.mDeltas, 0, dst.mDeltas, src.mSize, dst.mSize);
                System.arraycopy(src.mPositions, 0, dst.mPositions, 0, src.mSize);
                System.arraycopy(src.mDeltas, 0, dst.mDeltas, 0, src.mSize);
                dst.mSize += src.mSize;
                dst.refresh();
                return;
            }
            final DeltaInternal src = (DeltaInternal) left;
            final DeltaInternal dst = (DeltaInternal) target;
            System.arraycopy(dst.mChildren, 0, dst.mChildren, src.mSize, dst.mSize);
            System.arraycopy(src.mChildren, 0, dst.mChildren, 0, src.mSize);
            dst.mSize += src.mSize;
            dst.refresh();
        }

        private static void redistributeDeltaNodes(final DeltaNode left, final DeltaNode right) {
            final int total = left.mSize + right.mSize;
            final int targetLeft = total / 2;
            final int targetRight = total - targetLeft;
            if (left.isLeaf()) {
                final DeltaLeaf leftLeaf = (DeltaLeaf) left;
                final DeltaLeaf rightLeaf = (DeltaLeaf) right;
                if (leftLeaf.mSize < targetLeft) {
                    final int move = targetLeft - leftLeaf.mSize;
                    System.arraycopy(
                            rightLeaf.mPositions, 0, leftLeaf.mPositions, leftLeaf.mSize, move);
                    System.arraycopy(rightLeaf.mDeltas, 0, leftLeaf.mDeltas, leftLeaf.mSize, move);
                    System.arraycopy(
                            rightLeaf.mPositions, move, rightLeaf.mPositions, 0, targetRight);
                    System.arraycopy(rightLeaf.mDeltas, move, rightLeaf.mDeltas, 0, targetRight);
                } else {
                    final int move = leftLeaf.mSize - targetLeft;
                    System.arraycopy(
                            rightLeaf.mPositions, 0, rightLeaf.mPositions, move, rightLeaf.mSize);
                    System.arraycopy(
                            rightLeaf.mDeltas, 0, rightLeaf.mDeltas, move, rightLeaf.mSize);
                    System.arraycopy(
                            leftLeaf.mPositions, targetLeft, rightLeaf.mPositions, 0, move);
                    System.arraycopy(leftLeaf.mDeltas, targetLeft, rightLeaf.mDeltas, 0, move);
                }
                leftLeaf.mSize = targetLeft;
                rightLeaf.mSize = targetRight;
                leftLeaf.refresh();
                rightLeaf.refresh();
                return;
            }
            final DeltaInternal leftInternal = (DeltaInternal) left;
            final DeltaInternal rightInternal = (DeltaInternal) right;
            if (leftInternal.mSize < targetLeft) {
                final int move = targetLeft - leftInternal.mSize;
                final int oldRight = rightInternal.mSize;
                System.arraycopy(
                        rightInternal.mChildren,
                        0,
                        leftInternal.mChildren,
                        leftInternal.mSize,
                        move);
                System.arraycopy(
                        rightInternal.mChildren, move, rightInternal.mChildren, 0, targetRight);
                Arrays.fill(rightInternal.mChildren, targetRight, oldRight, null);
            } else {
                final int move = leftInternal.mSize - targetLeft;
                final int oldLeft = leftInternal.mSize;
                System.arraycopy(
                        rightInternal.mChildren,
                        0,
                        rightInternal.mChildren,
                        move,
                        rightInternal.mSize);
                System.arraycopy(
                        leftInternal.mChildren, targetLeft, rightInternal.mChildren, 0, move);
                Arrays.fill(leftInternal.mChildren, targetLeft, oldLeft, null);
            }
            leftInternal.mSize = targetLeft;
            rightInternal.mSize = targetRight;
            leftInternal.refresh();
            rightInternal.refresh();
        }

        private static int findChildForKey(final DeltaInternal internal, final int key) {
            int low = 0;
            int high = internal.mSize - 1;
            if (key > internal.mMaxKeys[high]) {
                return -1;
            }
            while (low < high) {
                final int middle = (low + high) >>> 1;
                if (internal.mMaxKeys[middle] < key) {
                    low = middle + 1;
                } else {
                    high = middle;
                }
            }
            return low;
        }

        private static int binarySearchKey(final int[] keys, final int size, final int target) {
            int low = 0;
            int high = size - 1;
            while (low <= high) {
                final int middle = (low + high) >>> 1;
                final int value = keys[middle];
                if (value < target) {
                    low = middle + 1;
                } else if (value > target) {
                    high = middle - 1;
                } else {
                    return middle;
                }
            }
            return ~low;
        }

        private abstract static class DeltaNode {
            int mSize;
            int mEntryCount;
            int mMaxKey;
            long mSum;
            long mPosSum;
            long mNegSum;

            abstract boolean isLeaf();

            abstract long estimatedBytes();
        }

        private static final class DeltaLeaf extends DeltaNode {
            final int[] mPositions = new int[MAX_ENTRIES];
            final long[] mDeltas = new long[MAX_ENTRIES];

            @Override
            boolean isLeaf() {
                return true;
            }

            @Override
            long estimatedBytes() {
                return OBJECT_HEADER_BYTES
                        + 3L * INT_BYTES
                        + 3L * LONG_BYTES
                        + (ARRAY_HEADER_BYTES + (long) mPositions.length * INT_BYTES)
                        + (ARRAY_HEADER_BYTES + (long) mDeltas.length * LONG_BYTES);
            }

            void refresh() {
                long sum = 0L;
                long posSum = 0L;
                long negSum = 0L;
                for (int index = 0; index < mSize; index++) {
                    final long delta = mDeltas[index];
                    sum += delta;
                    if (delta > 0L) {
                        posSum += delta;
                    } else {
                        negSum += delta;
                    }
                }
                mEntryCount = mSize;
                mSum = sum;
                mPosSum = posSum;
                mNegSum = negSum;
                mMaxKey = mSize > 0 ? mPositions[mSize - 1] : 0;
            }
        }

        private static final class DeltaInternal extends DeltaNode {
            final int[] mMaxKeys = new int[MAX_ENTRIES];
            final long[] mChildSums = new long[MAX_ENTRIES];
            final DeltaNode[] mChildren = new DeltaNode[MAX_ENTRIES];

            @Override
            boolean isLeaf() {
                return false;
            }

            @Override
            long estimatedBytes() {
                long bytes =
                        OBJECT_HEADER_BYTES
                                + 3L * INT_BYTES
                                + 3L * LONG_BYTES
                                + (ARRAY_HEADER_BYTES + (long) mMaxKeys.length * INT_BYTES)
                                + (ARRAY_HEADER_BYTES + (long) mChildSums.length * LONG_BYTES)
                                + (ARRAY_HEADER_BYTES + (long) mChildren.length * REF_BYTES);
                for (int index = 0; index < mSize; index++) {
                    bytes += mChildren[index].estimatedBytes();
                }
                return bytes;
            }

            void refresh() {
                int entries = 0;
                long sum = 0L;
                long posSum = 0L;
                long negSum = 0L;
                for (int index = 0; index < mSize; index++) {
                    final DeltaNode child = mChildren[index];
                    mMaxKeys[index] = child.mMaxKey;
                    mChildSums[index] = child.mSum;
                    entries += child.mEntryCount;
                    sum += child.mSum;
                    posSum += child.mPosSum;
                    negSum += child.mNegSum;
                }
                mEntryCount = entries;
                mSum = sum;
                mPosSum = posSum;
                mNegSum = negSum;
                mMaxKey = mSize > 0 ? mMaxKeys[mSize - 1] : 0;
            }
        }

        private static final class DeltaSubtree {
            final DeltaNode mRoot;
            final int mHeight;

            DeltaSubtree(final DeltaNode root, final int height) {
                mRoot = root;
                mHeight = height;
            }
        }

        private static final class DeltaSplit {
            final DeltaSubtree mLeft;
            final DeltaSubtree mRight;

            DeltaSplit(final DeltaSubtree left, final DeltaSubtree right) {
                mLeft = left;
                mRight = right;
            }
        }
    }
}
