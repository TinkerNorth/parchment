// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.Rect;
import android.util.SparseBooleanArray;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.utilities.ViewGroupUtilities;

public class GridPatternGroup {

    private final GridPatternGroupDefinition mGridPatternGroupDefinition;
    private final ViewGroup mViewGroup;
    private final boolean mIsVerticalScroll;
    private final float mStretchRatio;
    private final int mCellSpacing;
    private int mStartOffset;
    private PatternGeometry mVisibleGeometry;
    private int mViewportEnd;
    private int mSelectedPosition;
    private int mMinimumStart;
    private int mMaximumStart;

    private int mFirstPosition = -1;
    private int mLogicalCount;
    Long mAnchorId;
    private final SparseBooleanArray mTileIndices = new SparseBooleanArray(0);

    private final List<View> mViews = new ArrayList<View>();

    public GridPatternGroup(
            final GridPatternGroupDefinition gridPatternGroupDefinition,
            final ViewGroup viewGroup,
            final boolean isVerticalScroll,
            final float stretchRatio,
            final int cellSpacing) {
        mGridPatternGroupDefinition = gridPatternGroupDefinition;
        mViewGroup = viewGroup;
        mIsVerticalScroll = isVerticalScroll;
        mStretchRatio = stretchRatio;
        mCellSpacing = cellSpacing;
    }

    void virtualize(final int firstPosition, final int itemCount) {
        mFirstPosition = firstPosition;
        mLogicalCount = itemCount;
    }

    boolean retainsVisibleTiles(
            final PatternGeometry geometry,
            final int start,
            final int viewportEnd,
            final int selected) {
        return mVisibleGeometry == geometry
                && mViewportEnd == viewportEnd
                && mSelectedPosition == selected
                && start >= mMinimumStart
                && start <= mMaximumStart;
    }

    void rememberViewport(
            final PatternGeometry geometry,
            final int viewportEnd,
            final int selected,
            final int minimumStart,
            final int maximumStart) {
        mVisibleGeometry = geometry;
        mViewportEnd = viewportEnd;
        mSelectedPosition = selected;
        mMinimumStart = minimumStart;
        mMaximumStart = maximumStart;
    }

    void invalidateViewport() {
        mVisibleGeometry = null;
    }

    int firstPosition() {
        return mFirstPosition;
    }

    int tileIndex(final int childIndex) {
        return mFirstPosition < 0 ? childIndex : mTileIndices.keyAt(childIndex);
    }

    void insert(final int childIndex, final int tile, final View view) {
        mTileIndices.put(tile, true);
        mViews.add(childIndex, view);
    }

    void remove(final int childIndex) {
        mTileIndices.delete(mTileIndices.keyAt(childIndex));
        mViews.remove(childIndex);
    }

    public int getLogicalItemCount() {
        return mFirstPosition < 0 ? mViews.size() : mLogicalCount;
    }

    public Object getGeometryKey() {
        return geometry();
    }

    public void getTileBounds(final int tileIndex, final Rect bounds) {
        final PatternGeometry.Tile tile = geometry().tile(tileIndex);
        bounds.set(tile.mLeft, tile.mTop, tile.mLeft + tile.mWidth, tile.mTop + tile.mHeight);
    }

    PatternGeometry geometry() {
        return mGridPatternGroupDefinition.geometry(mViewGroup, mCellSpacing, mStretchRatio);
    }

    public void setStartOffset(final int startOffset) {
        mStartOffset = startOffset;
    }

    public int getTop() {
        if (mIsVerticalScroll) {
            return mStartOffset;
        }

        return mViewGroup.getPaddingTop();
    }

    public GridPatternGroupDefinition getGridPatternGroupDefinition() {
        return mGridPatternGroupDefinition;
    }

    public int getBottom() {
        if (mIsVerticalScroll) {
            final int top = getTop();
            final int height = getHeight();
            final int bottom = top + height;
            return bottom;
        }

        final int viewGroupHeight = ViewGroupUtilities.getViewGroupMeasuredHeight(mViewGroup);
        return viewGroupHeight - mViewGroup.getPaddingBottom();
    }

    public int getLeft() {
        if (!mIsVerticalScroll) {
            return mStartOffset;
        }
        if (mFirstPosition >= 0) {
            final int tile = mGridPatternGroupDefinition.getFirstGridGroupPosition(mLogicalCount);
            return mViewGroup.getPaddingLeft() + geometry().tile(tile).mLeft;
        }
        final View firstView = getFirstView();
        final int left = firstView.getLeft();
        return left;
    }

    public int getRight() {
        final int left = getLeft();
        final int width = getWidth();
        final int right = left + width;
        return right;
    }

    public View getLastView() {
        final int lastGridGroupPosition =
                mGridPatternGroupDefinition.getLastGridGroupPosition(getLogicalItemCount());
        return viewForTile(lastGridGroupPosition);
    }

    public View getFirstView() {
        final int firstGridGroupPosition =
                mGridPatternGroupDefinition.getFirstGridGroupPosition(getLogicalItemCount());
        return viewForTile(firstGridGroupPosition);
    }

    View viewForTile(final int tile) {
        final int index = mFirstPosition < 0 ? tile : mTileIndices.indexOfKey(tile);
        return index < 0 || index >= mViews.size() ? null : mViews.get(index);
    }

    public void clear() {
        mViews.clear();
    }

    public int getNumberOfItems() {
        return mViews.size();
    }

    public void addView(final View view) {
        mViews.add(view);
    }

    public int getBreadth() {
        if (!mIsVerticalScroll) {
            return mGridPatternGroupDefinition.getGroupHeight(
                    mViewGroup, mCellSpacing, mStretchRatio);
        }

        return mGridPatternGroupDefinition.getGroupWidth(mViewGroup, mCellSpacing, mStretchRatio);
    }

    public boolean isEmpty() {
        return mViews.isEmpty();
    }

    public List<View> getViews() {
        return mViews;
    }

    public View getView(final int index) {
        return mViews.get(index);
    }

    public int getWidth() {
        final int count = getLogicalItemCount();
        if (count == 0) return 0;
        return geometry().tile(count - 1).mOccupiedWidth;
    }

    public int getHeight() {
        final int count = getLogicalItemCount();
        if (count == 0) return 0;
        return geometry().tile(count - 1).mOccupiedHeight;
    }
}
