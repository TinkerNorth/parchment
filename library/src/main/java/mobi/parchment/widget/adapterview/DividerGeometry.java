// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import java.util.ArrayList;

final class DividerGeometry {
    private final Rectangles mTiles = new Rectangles();

    void clear() {
        mTiles.clear();
    }

    int size() {
        return mTiles.size();
    }

    void add(final int start, final int bandStart, final int end, final int bandEnd) {
        mTiles.add(start, bandStart, end, bandEnd);
    }

    void edges(final int owners, final int thickness, final Rectangles segments) {
        segments.clear();
        for (int index = 0; index < owners; index++) {
            final Rect owner = mTiles.get(index);
            collect(owner, Axis.LENGTH, thickness, segments);
            collect(owner, Axis.BREADTH, thickness, segments);
        }
    }

    private void collect(
            final Rect owner, final Axis axis, final int thickness, final Rectangles segments) {
        final int start = axis.start(owner);
        final int end = axis.end(owner);
        for (int index = 0; index < mTiles.size(); index++) {
            final Rect neighbour = mTiles.get(index);
            final int nextStart = axis.start(neighbour);
            final int nextEnd = axis.end(neighbour);
            if (!CellEdges.isAcrossTheEndEdge(start, end, nextStart, nextEnd)) continue;
            if (!CellEdges.isAGap(end, nextStart)) continue;
            final int bandStart = Math.max(axis.bandStart(owner), axis.bandStart(neighbour));
            final int bandEnd = Math.min(axis.bandEnd(owner), axis.bandEnd(neighbour));
            if (!CellEdges.isAnOverlap(bandStart, bandEnd)) continue;
            if (occupied(axis, start, end, nextStart, nextEnd, bandStart, bandEnd)) continue;
            final int edge = CellDivider.getDividerStart(end, nextStart, thickness);
            if (axis == Axis.LENGTH) segments.add(edge, bandStart, edge + thickness, bandEnd);
            else segments.add(bandStart, edge, bandEnd, edge + thickness);
        }
    }

    private boolean occupied(
            final Axis axis,
            final int start,
            final int end,
            final int nextStart,
            final int nextEnd,
            final int bandStart,
            final int bandEnd) {
        for (int index = 0; index < mTiles.size(); index++) {
            final Rect item = mTiles.get(index);
            if (!CellEdges.isInTheGap(
                    start, end, nextStart, nextEnd, axis.start(item), axis.end(item))) continue;
            if (CellEdges.reachesTheBand(
                    bandStart, bandEnd, axis.bandStart(item), axis.bandEnd(item))) return true;
        }
        return false;
    }

    private enum Axis {
        LENGTH,
        BREADTH;

        int start(final Rect item) {
            return this == LENGTH ? item.left : item.top;
        }

        int end(final Rect item) {
            return this == LENGTH ? item.right : item.bottom;
        }

        int bandStart(final Rect item) {
            return this == LENGTH ? item.top : item.left;
        }

        int bandEnd(final Rect item) {
            return this == LENGTH ? item.bottom : item.right;
        }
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
