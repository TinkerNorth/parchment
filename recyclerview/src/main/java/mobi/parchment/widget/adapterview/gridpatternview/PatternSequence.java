// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import java.util.Arrays;
import java.util.List;

/** Indexes a single period; repeated groups and the final partial group are computed on demand. */
final class PatternSequence {
    private final boolean mVertical;
    private final int mSpacing;
    private final float mRatio;
    private final GridPatternGroupDefinition[] mDefinitions;
    private final PatternGeometry[] mGeometry;
    private final long[] mItemStarts;
    private final long[] mPixelStarts;
    private final long[] mLineStarts;
    private int mBreadth = -1;

    PatternSequence(
            final boolean vertical,
            final int spacing,
            final float ratio,
            final List<GridPatternGroupDefinition> groups) {
        if (spacing < 0
                || Float.isNaN(ratio)
                || Float.isInfinite(ratio)
                || ratio <= 0
                || groups.isEmpty()) {
            throw new IllegalArgumentException(
                    "Supply a pattern, nonnegative spacing and a positive finite ratio");
        }
        mVertical = vertical;
        mSpacing = spacing;
        mRatio = ratio;
        mDefinitions = new GridPatternGroupDefinition[groups.size()];
        mGeometry = new PatternGeometry[groups.size()];
        mItemStarts = new long[groups.size() + 1];
        mPixelStarts = new long[groups.size() + 1];
        mLineStarts = new long[groups.size() + 1];
        for (int index = 0; index < groups.size(); index++) {
            final GridPatternGroupDefinition snapshot =
                    new GridPatternGroupDefinition(groups.get(index), vertical);
            if (snapshot.getNumberOfItems() == 0)
                throw new IllegalArgumentException("Pattern groups must contain drawable tiles");
            mDefinitions[index] = snapshot;
            mLineStarts[index + 1] =
                    mLineStarts[index] + (vertical ? snapshot.getHeight() : snapshot.getWidth());
            mItemStarts[index + 1] = mItemStarts[index] + snapshot.getNumberOfItems();
        }
    }

    void measure(final int breadth) {
        if (mBreadth == breadth) return;
        mBreadth = breadth;
        for (int index = 0; index < mGeometry.length; index++) {
            final GridPatternGroupDefinition group = mDefinitions[index];
            mGeometry[index] = group.geometry(breadth, mSpacing, mRatio);
            mPixelStarts[index + 1] =
                    mPixelStarts[index] + extent(index, group.getNumberOfItems()) + mSpacing;
        }
    }

    private int extent(final int index, final int count) {
        final PatternGeometry.Tile last = mGeometry[index].tile(count - 1);
        return mVertical ? last.mOccupiedHeight : last.mOccupiedWidth;
    }

    PatternGeometry geometry(final int group) {
        return mGeometry[group % mGeometry.length];
    }

    int count(final int group, final int itemCount) {
        return Math.min(
                mDefinitions[group % mGeometry.length].getNumberOfItems(),
                itemCount - first(group));
    }

    long size(final int itemCount) {
        if (itemCount == 0) return 0;
        final int last = groupForPosition(itemCount - 1);
        return start(last) + extent(last % mGeometry.length, itemCount - first(last));
    }

    int groupForPosition(final int position) {
        return groupAt(mItemStarts, position);
    }

    int groupForPixel(final long pixel, final int lastGroup) {
        if (pixel >= start(lastGroup)) return lastGroup;
        return groupAt(mPixelStarts, pixel);
    }

    private int groupAt(final long[] starts, final long value) {
        final long period = starts[mGeometry.length];
        final long remainder = value % period;
        final int found = Arrays.binarySearch(starts, remainder);
        final int local = found >= 0 ? found : -found - 2;
        return (int) (value / period * mGeometry.length + local);
    }

    int first(final int group) {
        return (int) coordinate(mItemStarts, group);
    }

    long start(final int group) {
        return coordinate(mPixelStarts, group);
    }

    private long coordinate(final long[] starts, final int group) {
        return group / mGeometry.length * starts[mGeometry.length]
                + starts[group % mGeometry.length];
    }

    long line(final int group) {
        return coordinate(mLineStarts, group);
    }

    GridPatternItemDefinition item(final int group, final int position) {
        return mDefinitions[group % mGeometry.length].itemAt(position - first(group));
    }

    int leadingTile(final int group, final int count) {
        return mDefinitions[group % mDefinitions.length].getFirstGridGroupPosition(count);
    }

    int startLine(final int group, final int index) {
        final GridPatternItemDefinition tile =
                mDefinitions[group % mDefinitions.length].itemAt(index);
        return mVertical ? tile.getTop() : tile.getLeft();
    }

    int collectionSize(final int count, final boolean along) {
        if (count == 0) return 0;
        final int last = groupForPosition(count - 1);
        final int first = first(last);
        long extent = 0;
        if (!along) {
            for (int index = 0; index < Math.min(last, mDefinitions.length); index++) {
                final GridPatternGroupDefinition definition = mDefinitions[index];
                extent =
                        Math.max(
                                extent, mVertical ? definition.getWidth() : definition.getHeight());
            }
        }
        for (int position = first; position < count; position++) {
            final GridPatternItemDefinition item = item(last, position);
            final int end =
                    along == mVertical
                            ? item.getTop() + item.getHeight()
                            : item.getLeft() + item.getWidth();
            extent = Math.max(extent, end);
        }
        return bounded((along ? line(last) : 0) + extent);
    }

    static int bounded(final long coordinate) {
        return (int) Math.min(Integer.MAX_VALUE, coordinate);
    }

    long tileStart(final int position) {
        final int group = groupForPosition(position);
        return start(group) + geometry(group).tile(position - first(group)).mStart;
    }
}
