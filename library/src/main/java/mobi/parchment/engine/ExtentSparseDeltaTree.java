// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import java.util.Arrays;

/**
 * Sparse residual-delta B+ SumTree storing only patched {@code (position, delta)} pairs with
 * non-zero delta. Allocates zero nodes while empty.
 */
final class ExtentSparseDeltaTree {
    private static final int MAX_ENTRIES = ExtentRunNodes.MAX_ENTRIES;
    private static final int MIN_ENTRIES = ExtentRunNodes.MIN_ENTRIES;
    private static final int EVEN_LEFT_SPLIT = MAX_ENTRIES / 2;
    private static final long OBJECT_HEADER_BYTES = 16L;
    private static final long ARRAY_HEADER_BYTES = 16L;
    private static final long INT_BYTES = 4L;
    private static final long LONG_BYTES = 8L;
    private static final long REF_BYTES = 8L;

    private DeltaNode mRoot;
    private int mHeight;

    int entryCount() {
        return mRoot == null ? 0 : mRoot.mEntryCount;
    }

    long estimatedBytes() {
        return mRoot == null ? 0L : mRoot.estimatedBytes();
    }

    void clear() {
        mRoot = null;
        mHeight = 0;
    }

    long deltaAt(final int position) {
        int local = position;
        if (mRoot == null || position < 0) {
            return 0L;
        }
        DeltaNode node = mRoot;
        while (!node.isLeaf()) {
            final DeltaInternal internal = (DeltaInternal) node;
            local -= node.mShift;
            final int childIndex = findChildForKey(internal, local);
            if (childIndex < 0) {
                return 0L;
            }
            node = internal.mChildren[childIndex];
        }
        final DeltaLeaf leaf = (DeltaLeaf) node;
        final int localLeaf = local - leaf.mShift;
        final int index = binarySearchKey(leaf.mPositions, leaf.mSize, localLeaf);
        return index >= 0 ? leaf.mDeltas[index] : 0L;
    }

    long prefixSum(final int exclusiveEnd) {
        int local = exclusiveEnd;
        if (mRoot == null || exclusiveEnd <= 0) {
            return 0L;
        }
        long sum = 0L;
        DeltaNode node = mRoot;
        while (!node.isLeaf()) {
            final DeltaInternal internal = (DeltaInternal) node;
            local -= node.mShift;
            DeltaNode next = null;
            for (int index = 0; index < internal.mSize; index++) {
                if (internal.mMaxKeys[index] < local) {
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
        final int localEnd = local - leaf.mShift;
        for (int index = 0; index < leaf.mSize && leaf.mPositions[index] < localEnd; index++) {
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

    void clearRange(final int start, final int end) {
        if (mRoot == null || start >= end) {
            return;
        }
        clearRangeLong(Math.max(0, start), end);
    }

    void shiftPositions(final int delta) {
        shiftPositionsFrom(0, delta);
    }

    void shiftPositionsFrom(final int fromPosition, final int delta) {
        if (delta <= 0 || mRoot == null) {
            return;
        }
        final int clampedFrom = Math.max(0, fromPosition);
        final int maxSafeKey = Integer.MAX_VALUE - delta;
        if (mRoot.mMaxKey > maxSafeKey) {
            clearRangeLong(
                    Math.max((long) clampedFrom, (long) maxSafeKey + 1L),
                    (long) Integer.MAX_VALUE + 1L);
            if (mRoot == null) {
                return;
            }
        }
        if (mRoot.mMaxKey >= clampedFrom) {
            shiftSuffix(mRoot, clampedFrom, delta);
        }
    }

    boolean checkInvariants() {
        if (mRoot == null) {
            return mHeight == 0;
        }
        final long[] previousKey = new long[] {-1L};
        return verifyDeltaNode(mRoot, mHeight, true, previousKey, 0L);
    }

    private static boolean willAddOverflow(final long a, final long b) {
        final long sum = a + b;
        return ((a ^ sum) & (b ^ sum)) < 0L;
    }

    private static void shiftSuffix(final DeltaNode node, final int start, final int delta) {
        final int localStart = start - node.mShift;
        if (localStart <= 0) {
            shiftWholeNode(node, delta);
            return;
        }
        node.mMaxKey += delta;
        if (node.isLeaf()) {
            final DeltaLeaf leaf = (DeltaLeaf) node;
            final int found = binarySearchKey(leaf.mPositions, leaf.mSize, localStart);
            final int first = found < 0 ? ~found : found;
            shiftLeafKeys(leaf, first, delta);
            return;
        }
        final DeltaInternal internal = (DeltaInternal) node;
        final int boundary = findChildForKey(internal, localStart);
        shiftSuffix(internal.mChildren[boundary], localStart, delta);
        internal.mMaxKeys[boundary] += delta;
        shiftChildren(internal, boundary + 1, delta);
    }

    private static void shiftWholeNode(final DeltaNode node, final int delta) {
        node.mShift += delta;
        node.mMaxKey += delta;
    }

    private static void shiftChildren(final DeltaInternal node, final int first, final int delta) {
        for (int index = first; index < node.mSize; index++) {
            shiftWholeNode(node.mChildren[index], delta);
            node.mMaxKeys[index] += delta;
        }
    }

    private static void shiftLeafKeys(final DeltaLeaf leaf, final int first, final int delta) {
        for (int index = first; index < leaf.mSize; index++) {
            leaf.mPositions[index] += delta;
        }
    }

    private static void applyPendingShift(final DeltaNode node) {
        final int delta = node.mShift;
        if (delta == 0) {
            return;
        }
        node.mShift = 0;
        if (node.isLeaf()) {
            shiftLeafKeys((DeltaLeaf) node, 0, delta);
        } else {
            shiftChildren((DeltaInternal) node, 0, delta);
        }
    }

    private static boolean verifyDeltaNode(
            final DeltaNode node,
            final int height,
            final boolean isRoot,
            final long[] previousKey,
            final long inherited) {
        final long accumulated = inherited + node.mShift;
        if (node.mShift < 0 || accumulated > Integer.MAX_VALUE) {
            return false;
        }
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
                final long key = leaf.mPositions[index] + accumulated;
                final long delta = leaf.mDeltas[index];
                if (key < 0 || key > Integer.MAX_VALUE || delta == 0L || key <= previousKey[0]) {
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
                    && leaf.mMaxKey == (long) leaf.mPositions[leaf.mSize - 1] + leaf.mShift;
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
            if (child == null
                    || !verifyDeltaNode(child, height - 1, false, previousKey, accumulated)) {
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
                && internal.mMaxKey
                        == (long) internal.mMaxKeys[internal.mSize - 1] + internal.mShift;
    }

    private void clearRangeLong(final long start, final long end) {
        if (mRoot == null || start >= end) {
            return;
        }
        final DeltaSplit first = splitDeltaByKey(mRoot, mHeight, start);
        if (first.mRight == null) {
            return;
        }
        final DeltaSplit second = splitDeltaByKey(first.mRight.mRoot, first.mRight.mHeight, end);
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
        applyPendingShift(node);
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
                            leaf.mPositions, insertIndex, leaf.mPositions, insertIndex + 1, shift);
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
        applyPendingShift(node);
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
            final DeltaInternal internal, final int from, final int to, final int parentHeight) {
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
            final DeltaNode node, final int height, final DeltaNode right, final int rightHeight) {
        applyPendingShift(node);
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
            final DeltaNode node, final int height, final DeltaNode left, final int leftHeight) {
        applyPendingShift(node);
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
        applyPendingShift(target);
        applyPendingShift(source);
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
        applyPendingShift(left);
        applyPendingShift(target);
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
        applyPendingShift(left);
        applyPendingShift(right);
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
                System.arraycopy(rightLeaf.mPositions, move, rightLeaf.mPositions, 0, targetRight);
                System.arraycopy(rightLeaf.mDeltas, move, rightLeaf.mDeltas, 0, targetRight);
            } else {
                final int move = leftLeaf.mSize - targetLeft;
                System.arraycopy(
                        rightLeaf.mPositions, 0, rightLeaf.mPositions, move, rightLeaf.mSize);
                System.arraycopy(rightLeaf.mDeltas, 0, rightLeaf.mDeltas, move, rightLeaf.mSize);
                System.arraycopy(leftLeaf.mPositions, targetLeft, rightLeaf.mPositions, 0, move);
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
        // mMaxKey includes this translation. Stored keys and children remain node-local
        // until a structural change needs them in the parent's coordinate system.
        int mShift;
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
                    + 4L * INT_BYTES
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
                            + 4L * INT_BYTES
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
