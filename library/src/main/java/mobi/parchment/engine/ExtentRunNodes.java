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
        return appendChildToInternal(internal, overflow, APPEND_LEFT_SPLIT);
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
}
