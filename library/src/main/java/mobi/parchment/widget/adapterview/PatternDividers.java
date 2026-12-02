// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;

final class PatternDividers {
    private static final int MAX_PATTERN_PAIRS = 8;
    private final PatternPair[] mPatterns = new PatternPair[MAX_PATTERN_PAIRS];
    private final Rect mTile = new Rect();
    private final DividerGeometry mGeometry;
    private final int mDividerSize;
    private final boolean mVertical;
    private int mNextPatternSlot;

    PatternDividers(final DividerGeometry geometry, final int dividerSize, final boolean vertical) {
        mGeometry = geometry;
        mDividerSize = dividerSize;
        mVertical = vertical;
    }

    DividerGeometry.Rectangles segments(
            final GridPatternGroup group, final GridPatternGroup next, final int offset) {
        final Object key = group.getGeometryKey();
        final Object nextKey = next == null ? null : next.getGeometryKey();
        final int count = group.getLogicalItemCount();
        final int nextCount = next == null ? 0 : next.getLogicalItemCount();
        for (final PatternPair entry : mPatterns) {
            if (entry != null && entry.matches(key, nextKey, count, nextCount, offset))
                return entry.mSegments;
        }
        PatternPair entry = mPatterns[mNextPatternSlot];
        if (entry == null) {
            entry = new PatternPair();
            mPatterns[mNextPatternSlot] = entry;
        }
        entry.set(key, nextKey, count, nextCount, offset);
        mGeometry.clear();
        appendTiles(group, count, 0);
        if (next != null) appendTiles(next, nextCount, offset);
        mGeometry.edges(count, mDividerSize, entry.mSegments);
        mNextPatternSlot = (mNextPatternSlot + 1) % mPatterns.length;
        return entry.mSegments;
    }

    private void appendTiles(final GridPatternGroup group, final int count, final int offset) {
        for (int index = 0; index < count; index++) {
            group.getTileBounds(index, mTile);
            if (mVertical) {
                mGeometry.add(mTile.top + offset, mTile.left, mTile.bottom + offset, mTile.right);
            } else {
                mGeometry.add(mTile.left + offset, mTile.top, mTile.right + offset, mTile.bottom);
            }
        }
    }

    private static final class PatternPair {
        private final DividerGeometry.Rectangles mSegments = new DividerGeometry.Rectangles();
        private Object mGeometry;
        private Object mNextGeometry;
        private int mCount;
        private int mNextCount;
        private int mOffset;

        private void set(
                final Object geometry,
                final Object nextGeometry,
                final int count,
                final int nextCount,
                final int offset) {
            mGeometry = geometry;
            mNextGeometry = nextGeometry;
            mCount = count;
            mNextCount = nextCount;
            mOffset = offset;
        }

        private boolean matches(
                final Object geometry,
                final Object nextGeometry,
                final int count,
                final int nextCount,
                final int offset) {
            return mGeometry == geometry
                    && mNextGeometry == nextGeometry
                    && mCount == count
                    && mNextCount == nextCount
                    && mOffset == offset;
        }
    }
}
