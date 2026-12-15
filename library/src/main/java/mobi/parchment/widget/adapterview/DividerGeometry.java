// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import java.util.ArrayList;
import java.util.Arrays;

final class DividerGeometry {
    private static final int NONE = -1;
    private static final int INITIAL_CAPACITY = 16;
    private static final int INSERTION_SORT_THRESHOLD = 16;
    private static final long EVENT_ADD_BIT = 1L << 31;
    private static final long SEGMENT_BREADTH_BIT = 1L << 31;
    private static final long LOW_31_BITS = 0x7FFFFFFFL;

    private int[] mLeft = new int[INITIAL_CAPACITY];
    private int[] mTop = new int[INITIAL_CAPACITY];
    private int[] mRight = new int[INITIAL_CAPACITY];
    private int[] mBottom = new int[INITIAL_CAPACITY];
    private int mTileCount;

    private int[] mLeftChild = new int[INITIAL_CAPACITY];
    private int[] mRightChild = new int[INITIAL_CAPACITY];
    private int[] mParent = new int[INITIAL_CAPACITY];
    private int[] mHeight = new int[INITIAL_CAPACITY];
    private int[] mRightCandidate = new int[INITIAL_CAPACITY];
    private int mRoot = NONE;

    private long[] mEvents = new long[INITIAL_CAPACITY * 2];
    private long[] mSegmentKeys = new long[INITIAL_CAPACITY * 4];
    private int mSegmentCount;

    void clear() {
        mTileCount = 0;
    }

    int size() {
        return mTileCount;
    }

    void add(final int start, final int bandStart, final int end, final int bandEnd) {
        final int index = mTileCount;
        if (index == mLeft.length) {
            final int nextCapacity = index << 1;
            mLeft = Arrays.copyOf(mLeft, nextCapacity);
            mTop = Arrays.copyOf(mTop, nextCapacity);
            mRight = Arrays.copyOf(mRight, nextCapacity);
            mBottom = Arrays.copyOf(mBottom, nextCapacity);
        }
        mLeft[index] = start;
        mTop[index] = bandStart;
        mRight[index] = end;
        mBottom[index] = bandEnd;
        mTileCount = index + 1;
    }

    void edges(final int owners, final int thickness, final Rectangles segments) {
        segments.clear();
        final int count = mTileCount;
        final int ownerCount = Math.min(owners, count);
        if (ownerCount <= 0 || count <= 1) return;
        if (!hasPositiveDimensions(count)) {
            edgesFallback(ownerCount, thickness, segments);
            return;
        }
        ensureSweepCapacity(count);
        mSegmentCount = 0;
        if (!sweepAxis(ownerCount, count, mLeft, mRight, mTop, mBottom, 0L)
                || !sweepAxis(
                        ownerCount, count, mTop, mBottom, mLeft, mRight, SEGMENT_BREADTH_BIT)) {
            edgesFallback(ownerCount, thickness, segments);
            return;
        }
        emitSortedSegments(thickness, segments);
    }

    private boolean hasPositiveDimensions(final int count) {
        for (int index = 0; index < count; index++) {
            if (mRight[index] <= mLeft[index] || mBottom[index] <= mTop[index]) return false;
        }
        return true;
    }

    private void ensureSweepCapacity(final int count) {
        if (mLeftChild.length < count) {
            int nextCapacity = mLeftChild.length;
            while (nextCapacity < count) nextCapacity <<= 1;
            mLeftChild = new int[nextCapacity];
            mRightChild = new int[nextCapacity];
            mParent = new int[nextCapacity];
            mHeight = new int[nextCapacity];
            mRightCandidate = new int[nextCapacity];
        }
        final int eventCount = count << 1;
        if (mEvents.length < eventCount) {
            int nextCapacity = mEvents.length;
            while (nextCapacity < eventCount) nextCapacity <<= 1;
            mEvents = new long[nextCapacity];
        }
    }

    private boolean sweepAxis(
            final int owners,
            final int count,
            final int[] primaryStarts,
            final int[] primaryEnds,
            final int[] bandStarts,
            final int[] bandEnds,
            final long axisBit) {
        final long[] events = mEvents;
        int eventCount = 0;
        for (int tile = 0; tile < count; tile++) {
            events[eventCount++] = ((long) bandStarts[tile] << 32) | EVENT_ADD_BIT | tile;
            events[eventCount++] = ((long) bandEnds[tile] << 32) | tile;
        }
        sortLongs(events, eventCount);

        mRoot = NONE;
        Arrays.fill(mRightCandidate, 0, count, NONE);

        int cursor = 0;
        while (cursor < eventCount) {
            final int coord = (int) (events[cursor] >> 32);

            while (cursor < eventCount) {
                final long event = events[cursor];
                if ((int) (event >> 32) != coord || (event & EVENT_ADD_BIT) != 0L) break;
                final int tile = (int) (event & LOW_31_BITS);
                final int right = mRightCandidate[tile];
                if (right != NONE) {
                    if (tile < owners) recordSegment(tile, axisBit, right);
                    mRightCandidate[tile] = NONE;
                }
                final int prev = bstPrev(tile);
                if (prev != NONE && mRightCandidate[prev] == tile) {
                    if (prev < owners) recordSegment(prev, axisBit, tile);
                    mRightCandidate[prev] = NONE;
                }
                bstRemove(tile);
                cursor++;
            }

            final int addStart = cursor;
            while (cursor < eventCount) {
                final long event = events[cursor];
                if ((int) (event >> 32) != coord) break;
                final int tile = (int) (event & LOW_31_BITS);
                bstInsert(tile, primaryStarts, primaryEnds);
                final int prev = bstPrev(tile);
                if (prev != NONE) {
                    if (primaryEnds[prev] > primaryStarts[tile]) return false;
                    mRightCandidate[prev] = NONE;
                }
                final int next = bstNext(tile);
                if (next != NONE && primaryEnds[tile] > primaryStarts[next]) return false;
                cursor++;
            }

            for (int index = addStart; index < cursor; index++) {
                final int tile = (int) (events[index] & LOW_31_BITS);
                final int prev = bstPrev(tile);
                if (prev != NONE) mRightCandidate[prev] = tile;
                final int next = bstNext(tile);
                if (next != NONE) mRightCandidate[tile] = next;
            }
        }
        return true;
    }

    private void recordSegment(final int owner, final long axisBit, final int neighbour) {
        final int index = mSegmentCount;
        if (index == mSegmentKeys.length) {
            mSegmentKeys = Arrays.copyOf(mSegmentKeys, index << 1);
        }
        mSegmentKeys[index] = ((long) owner << 32) | axisBit | neighbour;
        mSegmentCount = index + 1;
    }

    private void emitSortedSegments(final int thickness, final Rectangles segments) {
        final int segmentCount = mSegmentCount;
        if (segmentCount == 0) return;
        sortLongs(mSegmentKeys, segmentCount);
        for (int index = 0; index < segmentCount; index++) {
            final long key = mSegmentKeys[index];
            final int owner = (int) (key >>> 32);
            final boolean isLength = (key & SEGMENT_BREADTH_BIT) == 0L;
            final int neighbour = (int) (key & LOW_31_BITS);
            if (isLength) {
                final int bandStart = Math.max(mTop[owner], mTop[neighbour]);
                final int bandEnd = Math.min(mBottom[owner], mBottom[neighbour]);
                final int edge =
                        CellDivider.getDividerStart(mRight[owner], mLeft[neighbour], thickness);
                segments.add(edge, bandStart, edge + thickness, bandEnd);
            } else {
                final int bandStart = Math.max(mLeft[owner], mLeft[neighbour]);
                final int bandEnd = Math.min(mRight[owner], mRight[neighbour]);
                final int edge =
                        CellDivider.getDividerStart(mBottom[owner], mTop[neighbour], thickness);
                segments.add(bandStart, edge, bandEnd, edge + thickness);
            }
        }
    }

    private void edgesFallback(final int owners, final int thickness, final Rectangles segments) {
        final int count = mTileCount;
        for (int owner = 0; owner < owners; owner++) {
            collectFallback(owner, count, mLeft, mRight, mTop, mBottom, true, thickness, segments);
            collectFallback(owner, count, mTop, mBottom, mLeft, mRight, false, thickness, segments);
        }
    }

    private static void collectFallback(
            final int owner,
            final int count,
            final int[] primaryStarts,
            final int[] primaryEnds,
            final int[] bandStarts,
            final int[] bandEnds,
            final boolean isLength,
            final int thickness,
            final Rectangles segments) {
        final int start = primaryStarts[owner];
        final int end = primaryEnds[owner];
        final int ownerBandStart = bandStarts[owner];
        final int ownerBandEnd = bandEnds[owner];
        for (int neighbour = 0; neighbour < count; neighbour++) {
            final int nextStart = primaryStarts[neighbour];
            final int nextEnd = primaryEnds[neighbour];
            if (!CellEdges.isAcrossTheEndEdge(start, end, nextStart, nextEnd)) continue;
            if (!CellEdges.isAGap(end, nextStart)) continue;
            final int bandStart = Math.max(ownerBandStart, bandStarts[neighbour]);
            final int bandEnd = Math.min(ownerBandEnd, bandEnds[neighbour]);
            if (!CellEdges.isAnOverlap(bandStart, bandEnd)) continue;
            if (isOccupied(
                    count,
                    primaryStarts,
                    primaryEnds,
                    bandStarts,
                    bandEnds,
                    start,
                    end,
                    nextStart,
                    nextEnd,
                    bandStart,
                    bandEnd)) {
                continue;
            }
            final int edge = CellDivider.getDividerStart(end, nextStart, thickness);
            if (isLength) {
                segments.add(edge, bandStart, edge + thickness, bandEnd);
            } else {
                segments.add(bandStart, edge, bandEnd, edge + thickness);
            }
        }
    }

    private static boolean isOccupied(
            final int count,
            final int[] primaryStarts,
            final int[] primaryEnds,
            final int[] bandStarts,
            final int[] bandEnds,
            final int start,
            final int end,
            final int nextStart,
            final int nextEnd,
            final int bandStart,
            final int bandEnd) {
        for (int index = 0; index < count; index++) {
            if (!CellEdges.isInTheGap(
                    start, end, nextStart, nextEnd, primaryStarts[index], primaryEnds[index])) {
                continue;
            }
            if (CellEdges.reachesTheBand(bandStart, bandEnd, bandStarts[index], bandEnds[index])) {
                return true;
            }
        }
        return false;
    }

    private void bstInsert(final int tile, final int[] starts, final int[] ends) {
        mLeftChild[tile] = NONE;
        mRightChild[tile] = NONE;
        mParent[tile] = NONE;
        mHeight[tile] = 1;
        if (mRoot == NONE) {
            mRoot = tile;
            return;
        }
        final int tileStart = starts[tile];
        final int tileEnd = ends[tile];
        int current = mRoot;
        while (true) {
            final int currentStart = starts[current];
            final boolean goLeft;
            if (tileStart != currentStart) {
                goLeft = tileStart < currentStart;
            } else {
                final int currentEnd = ends[current];
                goLeft = tileEnd != currentEnd ? tileEnd < currentEnd : tile < current;
            }
            if (goLeft) {
                final int left = mLeftChild[current];
                if (left == NONE) {
                    mLeftChild[current] = tile;
                    mParent[tile] = current;
                    break;
                }
                current = left;
            } else {
                final int right = mRightChild[current];
                if (right == NONE) {
                    mRightChild[current] = tile;
                    mParent[tile] = current;
                    break;
                }
                current = right;
            }
        }
        rebalanceUp(current);
    }

    private void bstRemove(final int node) {
        final int left = mLeftChild[node];
        final int right = mRightChild[node];
        final int parent = mParent[node];
        final int rebalanceStart;
        if (left == NONE || right == NONE) {
            final int child = left != NONE ? left : right;
            replaceChild(parent, node, child);
            if (child != NONE) mParent[child] = parent;
            rebalanceStart = parent;
        } else {
            int successor = right;
            while (mLeftChild[successor] != NONE) {
                successor = mLeftChild[successor];
            }
            final int successorParent = mParent[successor];
            if (successorParent == node) {
                replaceChild(parent, node, successor);
                mParent[successor] = parent;
                mLeftChild[successor] = left;
                mParent[left] = successor;
                rebalanceStart = successor;
            } else {
                final int successorRight = mRightChild[successor];
                mLeftChild[successorParent] = successorRight;
                if (successorRight != NONE) mParent[successorRight] = successorParent;
                replaceChild(parent, node, successor);
                mParent[successor] = parent;
                mLeftChild[successor] = left;
                mParent[left] = successor;
                mRightChild[successor] = right;
                mParent[right] = successor;
                rebalanceStart = successorParent;
            }
        }
        mLeftChild[node] = NONE;
        mRightChild[node] = NONE;
        mParent[node] = NONE;
        mHeight[node] = 0;
        rebalanceUp(rebalanceStart);
    }

    private void replaceChild(final int parent, final int oldChild, final int newChild) {
        if (parent == NONE) {
            mRoot = newChild;
        } else if (mLeftChild[parent] == oldChild) {
            mLeftChild[parent] = newChild;
        } else {
            mRightChild[parent] = newChild;
        }
    }

    private int bstPrev(final int node) {
        int current = mLeftChild[node];
        if (current != NONE) {
            while (mRightChild[current] != NONE) current = mRightChild[current];
            return current;
        }
        current = node;
        int parent = mParent[current];
        while (parent != NONE && current == mLeftChild[parent]) {
            current = parent;
            parent = mParent[current];
        }
        return parent;
    }

    private int bstNext(final int node) {
        int current = mRightChild[node];
        if (current != NONE) {
            while (mLeftChild[current] != NONE) current = mLeftChild[current];
            return current;
        }
        current = node;
        int parent = mParent[current];
        while (parent != NONE && current == mRightChild[parent]) {
            current = parent;
            parent = mParent[current];
        }
        return parent;
    }

    private int nodeHeight(final int node) {
        return node == NONE ? 0 : mHeight[node];
    }

    private void updateHeight(final int node) {
        final int leftHeight = nodeHeight(mLeftChild[node]);
        final int rightHeight = nodeHeight(mRightChild[node]);
        mHeight[node] = (leftHeight > rightHeight ? leftHeight : rightHeight) + 1;
    }

    private int balanceFactor(final int node) {
        return nodeHeight(mLeftChild[node]) - nodeHeight(mRightChild[node]);
    }

    private int rotateLeft(final int pivot) {
        final int child = mRightChild[pivot];
        final int grandChild = mLeftChild[child];
        final int parent = mParent[pivot];

        mRightChild[pivot] = grandChild;
        if (grandChild != NONE) mParent[grandChild] = pivot;

        mLeftChild[child] = pivot;
        mParent[pivot] = child;
        mParent[child] = parent;
        replaceChild(parent, pivot, child);

        updateHeight(pivot);
        updateHeight(child);
        return child;
    }

    private int rotateRight(final int pivot) {
        final int child = mLeftChild[pivot];
        final int grandChild = mRightChild[child];
        final int parent = mParent[pivot];

        mLeftChild[pivot] = grandChild;
        if (grandChild != NONE) mParent[grandChild] = pivot;

        mRightChild[child] = pivot;
        mParent[pivot] = child;
        mParent[child] = parent;
        replaceChild(parent, pivot, child);

        updateHeight(pivot);
        updateHeight(child);
        return child;
    }

    private void rebalanceUp(final int startNode) {
        int node = startNode;
        while (node != NONE) {
            updateHeight(node);
            final int balance = balanceFactor(node);
            if (balance > 1) {
                if (balanceFactor(mLeftChild[node]) < 0) rotateLeft(mLeftChild[node]);
                node = rotateRight(node);
            } else if (balance < -1) {
                if (balanceFactor(mRightChild[node]) > 0) rotateRight(mRightChild[node]);
                node = rotateLeft(node);
            }
            node = mParent[node];
        }
    }

    private static void sortLongs(final long[] array, final int length) {
        if (length <= 1) return;
        final int maxDepth = (31 - Integer.numberOfLeadingZeros(length)) * 2;
        introSort(array, 0, length - 1, maxDepth);
    }

    private static void introSort(
            final long[] array, final int startLow, final int startHigh, final int startLimit) {
        int low = startLow;
        int high = startHigh;
        int depthLimit = startLimit;
        while (high - low > INSERTION_SORT_THRESHOLD) {
            if (depthLimit == 0) {
                heapSort(array, low, high);
                return;
            }
            depthLimit--;
            final int pivot = partition(array, low, high);
            if (pivot - low < high - pivot) {
                introSort(array, low, pivot, depthLimit);
                low = pivot + 1;
            } else {
                introSort(array, pivot + 1, high, depthLimit);
                high = pivot;
            }
        }
        insertionSort(array, low, high);
    }

    private static int partition(final long[] array, final int low, final int high) {
        final int mid = (low + high) >>> 1;
        if (array[mid] < array[low]) swap(array, low, mid);
        if (array[high] < array[low]) swap(array, low, high);
        if (array[high] < array[mid]) swap(array, mid, high);
        final long pivot = array[mid];
        int left = low - 1;
        int right = high + 1;
        while (true) {
            do {
                left++;
            } while (array[left] < pivot);
            do {
                right--;
            } while (array[right] > pivot);
            if (left >= right) return right;
            swap(array, left, right);
        }
    }

    private static void heapSort(final long[] array, final int low, final int high) {
        final int length = high - low + 1;
        for (int index = (length >>> 1) - 1; index >= 0; index--) {
            siftDown(array, low, index, length);
        }
        for (int end = length - 1; end > 0; end--) {
            swap(array, low, low + end);
            siftDown(array, low, 0, end);
        }
    }

    private static void siftDown(
            final long[] array, final int offset, final int startRoot, final int length) {
        int root = startRoot;
        final long value = array[offset + root];
        final int half = length >>> 1;
        while (root < half) {
            int child = (root << 1) + 1;
            long childValue = array[offset + child];
            final int right = child + 1;
            if (right < length && array[offset + right] > childValue) {
                child = right;
                childValue = array[offset + right];
            }
            if (value >= childValue) break;
            array[offset + root] = childValue;
            root = child;
        }
        array[offset + root] = value;
    }

    private static void insertionSort(final long[] array, final int low, final int high) {
        for (int index = low + 1; index <= high; index++) {
            final long key = array[index];
            int cursor = index - 1;
            while (cursor >= low && array[cursor] > key) {
                array[cursor + 1] = array[cursor];
                cursor--;
            }
            array[cursor + 1] = key;
        }
    }

    private static void swap(final long[] array, final int first, final int second) {
        final long temp = array[first];
        array[first] = array[second];
        array[second] = temp;
    }

    static final class Rectangles {
        private final ArrayList<Rect> mBounds = new ArrayList<>();
        private int mSize;

        void clear() {
            mSize = 0;
        }

        void add(final int left, final int top, final int right, final int bottom) {
            if (mSize == mBounds.size()) mBounds.add(new Rect());
            mBounds.get(mSize).set(left, top, right, bottom);
            mSize++;
        }

        int size() {
            return mSize;
        }

        Rect get(final int index) {
            return mBounds.get(index);
        }
    }
}
