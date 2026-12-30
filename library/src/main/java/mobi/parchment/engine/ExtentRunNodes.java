// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import java.util.Arrays;

/**
 * B+ tree nodes and structural split/join/merge/verify primitives backing {@link ExtentRunTree}.
 */
final class ExtentRunNodes {
    static final int MAX_ENTRIES = 32;
    static final int MIN_ENTRIES = 8;
    static final int APPEND_LEFT_SPLIT = 24;
    static final int EVEN_LEFT_SPLIT = MAX_ENTRIES / 2;

    private static final long OBJECT_HEADER_BYTES = 16L;
    private static final long ARRAY_HEADER_BYTES = 16L;
    private static final long INT_BYTES = 4L;
    private static final long LONG_BYTES = 8L;
    private static final long REF_BYTES = 8L;

    private ExtentRunNodes() {}

    abstract static class RunNode {
        int mSize;
        int mRowCount;
        int mRunCount;
        long mSum;

        abstract boolean isLeaf();

        abstract void refresh();

        abstract long estimatedBytes();
    }

    static final class RunLeaf extends RunNode {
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

        @Override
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

    static final class RunInternal extends RunNode {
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

        @Override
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

    static final class RunSubtree {
        final RunNode mRoot;
        final int mHeight;

        RunSubtree(final RunNode root, final int height) {
            mRoot = root;
            mHeight = height;
        }
    }

    static final class RunSplit {
        final RunSubtree mLeft;
        final RunSubtree mRight;

        RunSplit(final RunSubtree left, final RunSubtree right) {
            mLeft = left;
            mRight = right;
        }
    }

    static RunLeaf createSingleRunLeaf(final int length, final long step, final long runSum) {
        final RunLeaf leaf = new RunLeaf();
        leaf.mLengths[0] = length;
        leaf.mSteps[0] = step;
        leaf.mSize = 1;
        leaf.mRowCount = length;
        leaf.mRunCount = 1;
        leaf.mSum = runSum;
        return leaf;
    }

    static boolean verifyRunNode(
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

    static RunNode appendToRightEdge(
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
        return insertChild(internal, internal.mSize, overflow, APPEND_LEFT_SPLIT);
    }

    static RunSplit splitByRow(final RunNode node, final int height, final int rowIndex) {
        if (rowIndex == 0) {
            return new RunSplit(null, new RunSubtree(node, height));
        }
        if (rowIndex == node.mRowCount) {
            return new RunSplit(new RunSubtree(node, height), null);
        }
        if (height == 0) {
            return splitLeaf((RunLeaf) node, rowIndex);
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

    static RunSubtree joinRunSubtreesCoalescing(final RunSubtree left, final RunSubtree right) {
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

    private static RunSplit splitLeaf(final RunLeaf leaf, final int rowIndex) {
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
                        System.arraycopy(leaf.mLengths, index + 1, right.mLengths, 1, tailCount);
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

    private static RunInternal insertChild(
            final RunInternal node, final int index, final RunNode child, final int leftCount) {
        final RunInternal right = node.mSize == MAX_ENTRIES ? new RunInternal() : null;
        final int split = right == null ? node.mSize + 1 : leftCount;
        ExtentNodeArrays.openSlot(
                node.mChildren, right == null ? null : right.mChildren, node.mSize, split, index);
        if (right != null && index >= split) right.mChildren[index - split] = child;
        else node.mChildren[index] = child;
        if (right != null) {
            Arrays.fill(node.mChildren, split, MAX_ENTRIES, null);
            right.mSize = MAX_ENTRIES + 1 - split;
            right.refresh();
        }
        node.mSize = split;
        node.refresh();
        return right;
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
            final int total = left.mRoot.mSize + right.mRoot.mSize;
            if (total <= MAX_ENTRIES) {
                repartition(left.mRoot, right.mRoot, total);
                return left;
            }
            if (left.mRoot.mSize < MIN_ENTRIES || right.mRoot.mSize < MIN_ENTRIES) {
                repartition(left.mRoot, right.mRoot, total / 2);
            }
            return new RunSubtree(parentOf(left.mRoot, right.mRoot), left.mHeight + 1);
        }
        final boolean prepend = left.mHeight < right.mHeight;
        final RunSubtree tall = prepend ? right : left;
        final RunSubtree small = prepend ? left : right;
        final RunNode overflow =
                joinEdge(tall.mRoot, tall.mHeight - small.mHeight, small.mRoot, prepend);
        return overflow == null
                ? tall
                : new RunSubtree(parentOf(tall.mRoot, overflow), tall.mHeight + 1);
    }

    static RunInternal parentOf(final RunNode left, final RunNode right) {
        final RunInternal parent = new RunInternal();
        parent.mChildren[0] = left;
        parent.mChildren[1] = right;
        parent.mSize = 2;
        parent.refresh();
        return parent;
    }

    private static RunNode joinEdge(
            final RunNode node, final int levels, final RunNode sibling, final boolean prepend) {
        final RunInternal parent = (RunInternal) node;
        final int index = prepend ? 0 : parent.mSize - 1;
        final RunNode edge = parent.mChildren[index];
        if (levels > 1) {
            final RunNode overflow = joinEdge(edge, levels - 1, sibling, prepend);
            if (overflow != null) return insertChild(parent, index + 1, overflow, EVEN_LEFT_SPLIT);
            parent.refresh();
            return null;
        }
        if (sibling.mSize < MIN_ENTRIES) {
            final int total = edge.mSize + sibling.mSize;
            final RunNode left = prepend ? sibling : edge;
            final RunNode right = prepend ? edge : sibling;
            if (total <= MAX_ENTRIES) {
                repartition(left, right, prepend ? 0 : total);
                parent.refresh();
                return null;
            }
            repartition(left, right, total / 2);
        }
        return insertChild(parent, prepend ? 0 : parent.mSize, sibling, EVEN_LEFT_SPLIT);
    }

    private static void repartition(final RunNode left, final RunNode right, final int split) {
        final int leftSize = left.mSize;
        final int rightSize = right.mSize;
        final int remaining = leftSize + rightSize - split;
        if (left.isLeaf()) {
            final RunLeaf a = (RunLeaf) left;
            final RunLeaf b = (RunLeaf) right;
            ExtentNodeArrays.partition(a.mLengths, leftSize, b.mLengths, rightSize, split);
            ExtentNodeArrays.partition(a.mSteps, leftSize, b.mSteps, rightSize, split);
        } else {
            final RunInternal a = (RunInternal) left;
            final RunInternal b = (RunInternal) right;
            ExtentNodeArrays.partition(a.mChildren, leftSize, b.mChildren, rightSize, split);
            if (split < leftSize) Arrays.fill(a.mChildren, split, leftSize, null);
            if (remaining < rightSize) Arrays.fill(b.mChildren, remaining, rightSize, null);
        }
        left.mSize = split;
        right.mSize = remaining;
        if (split > 0) left.refresh();
        if (remaining > 0) right.refresh();
    }
}
