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

/** One laid-out pattern cell holding bound tile views in {@link GridPatternView}. */
public class GridPatternGroup {

    private GridPatternGroupDefinition mGridPatternGroupDefinition;
    private final ViewGroup mViewGroup;
    private final boolean mIsVerticalScroll;
    private final float mStretchRatio;
    private int mCellSpacing;
    private int mStartOffset;
    private PatternGeometry mVisibleGeometry;
    private int mViewportEnd;
    private int mSelectedPosition;
    private int mMinimumStart;
    private int mMaximumStart;

    private int mFirstPosition = -1;
    private int mLogicalCount;
    long mAnchorId;
    boolean mHasAnchorId;
    private final SparseBooleanArray mTileIndices = new SparseBooleanArray(0);

    private final List<View> mViews = new ArrayList<View>();

    /**
     * Creates a pattern group backed by the supplied group definition.
     *
     * @param gridPatternGroupDefinition tile template definition
     * @param viewGroup host collection view
     * @param isVerticalScroll {@code true} for vertical scrolling, {@code false} for horizontal
     * @param stretchRatio height-to-width ratio of one grid unit
     * @param cellSpacing spacing between tiles in pixels
     */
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

    void clearForPool() {
        mGridPatternGroupDefinition = null;
        mCellSpacing = 0;
        mStartOffset = 0;
        mVisibleGeometry = null;
        mViewportEnd = 0;
        mSelectedPosition = 0;
        mMinimumStart = 0;
        mMaximumStart = 0;
        mFirstPosition = -1;
        mLogicalCount = 0;
        mAnchorId = 0L;
        mHasAnchorId = false;
        mTileIndices.clear();
        mViews.clear();
    }

    void reset(final GridPatternGroupDefinition definition, final int cellSpacing) {
        clearForPool();
        mGridPatternGroupDefinition = definition;
        mCellSpacing = cellSpacing;
    }

    boolean matchesHost(
            final ViewGroup viewGroup, final boolean isVerticalScroll, final float stretchRatio) {
        return mViewGroup == viewGroup
                && mIsVerticalScroll == isVerticalScroll
                && Float.compare(mStretchRatio, stretchRatio) == 0;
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

    boolean retainsStartInDirection(
            final PatternGeometry geometry,
            final int viewportEnd,
            final long nextStart,
            final boolean forward) {
        if (geometry == null || mVisibleGeometry != geometry || mViewportEnd != viewportEnd) {
            return false;
        }
        if (forward) {
            return nextStart >= mMinimumStart;
        }
        return nextStart <= mMaximumStart;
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

    boolean containsPosition(final int position) {
        return mFirstPosition >= 0
                && position >= mFirstPosition
                && position - mFirstPosition < mLogicalCount;
    }

    boolean retainsSingleTile(final int tile) {
        return mViews.size() == 1 && tileIndex(0) == tile;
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

    /**
     * Returns the number of logical items represented by this group.
     *
     * @return logical item count
     */
    public int getLogicalItemCount() {
        return mFirstPosition < 0 ? mViews.size() : mLogicalCount;
    }

    /**
     * Returns a key identifying the resolved pixel geometry of this group.
     *
     * @return geometry cache key
     */
    public Object getGeometryKey() {
        return geometry();
    }

    /**
     * Writes group-local pixel bounds for the given tile index.
     *
     * @param tileIndex zero-based tile index within this group
     * @param bounds rectangle populated with local tile coordinates
     */
    public void getTileBounds(final int tileIndex, final Rect bounds) {
        final PatternGeometry.Tile tile = geometry().tile(tileIndex);
        bounds.set(tile.mLeft, tile.mTop, tile.mLeft + tile.mWidth, tile.mTop + tile.mHeight);
    }

    PatternGeometry geometry() {
        return mGridPatternGroupDefinition.geometry(mViewGroup, mCellSpacing, mStretchRatio);
    }

    /**
     * Sets the leading coordinate of this group along the scroll axis.
     *
     * @param startOffset leading offset in host pixels
     */
    public void setStartOffset(final int startOffset) {
        mStartOffset = startOffset;
    }

    /**
     * Returns the top edge of this group in host coordinates.
     *
     * @return top coordinate in pixels
     */
    public int getTop() {
        if (mIsVerticalScroll) {
            return mStartOffset;
        }

        return mViewGroup.getPaddingTop();
    }

    /**
     * Returns the template definition governing this group's tiles.
     *
     * @return group definition
     */
    public GridPatternGroupDefinition getGridPatternGroupDefinition() {
        return mGridPatternGroupDefinition;
    }

    /**
     * Returns the bottom edge of this group in host coordinates.
     *
     * @return bottom coordinate in pixels
     */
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

    /**
     * Returns the left edge of this group in host coordinates.
     *
     * @return left coordinate in pixels
     */
    public int getLeft() {
        if (!mIsVerticalScroll) {
            return mStartOffset;
        }
        if (mFirstPosition >= 0) {
            final int tile = mGridPatternGroupDefinition.getFirstGridGroupPosition(mLogicalCount);
            return mViewGroup.getPaddingLeft() + geometry().tile(tile).mLeft;
        }
        final View firstView = getFirstView();
        if (firstView == null) {
            return mViewGroup.getPaddingLeft();
        }
        return firstView.getLeft();
    }

    /**
     * Returns the right edge of this group in host coordinates.
     *
     * @return right coordinate in pixels
     */
    public int getRight() {
        final int left = getLeft();
        final int width = getWidth();
        final int right = left + width;
        return right;
    }

    /**
     * Returns the bound view at the trailing tile position of this group.
     *
     * @return trailing child view, or {@code null} when not bound
     */
    public View getLastView() {
        final int lastGridGroupPosition =
                mGridPatternGroupDefinition.getLastGridGroupPosition(getLogicalItemCount());
        return viewForTile(lastGridGroupPosition);
    }

    /**
     * Returns the bound view at the leading tile position of this group.
     *
     * @return leading child view, or {@code null} when not bound
     */
    public View getFirstView() {
        final int firstGridGroupPosition =
                mGridPatternGroupDefinition.getFirstGridGroupPosition(getLogicalItemCount());
        return viewForTile(firstGridGroupPosition);
    }

    View viewForTile(final int tile) {
        final int index = mFirstPosition < 0 ? tile : mTileIndices.indexOfKey(tile);
        return index < 0 || index >= mViews.size() ? null : mViews.get(index);
    }

    /** Removes all bound views from this group. */
    public void clear() {
        mViews.clear();
    }

    /**
     * Returns the number of currently bound views in this group.
     *
     * @return bound view count
     */
    public int getNumberOfItems() {
        return mViews.size();
    }

    /**
     * Appends a bound view to this group.
     *
     * @param view bound tile view
     */
    public void addView(final View view) {
        mViews.add(view);
    }

    /**
     * Returns the group's extent perpendicular to the scroll axis.
     *
     * @return breadth in pixels
     */
    public int getBreadth() {
        if (!mIsVerticalScroll) {
            return mGridPatternGroupDefinition.getGroupHeight(
                    mViewGroup, mCellSpacing, mStretchRatio);
        }

        return mGridPatternGroupDefinition.getGroupWidth(mViewGroup, mCellSpacing, mStretchRatio);
    }

    /**
     * Returns whether this group holds no bound views.
     *
     * @return {@code true} when empty
     */
    public boolean isEmpty() {
        return mViews.isEmpty();
    }

    /**
     * Returns the list of bound views in this group.
     *
     * @return bound child views
     */
    public List<View> getViews() {
        return mViews;
    }

    /**
     * Returns the bound view at the given list index.
     *
     * @param index zero-based bound view index
     * @return bound child view
     */
    public View getView(final int index) {
        return mViews.get(index);
    }

    /**
     * Returns the occupied width of this group in pixels.
     *
     * @return occupied width in pixels
     */
    public int getWidth() {
        final int count = getLogicalItemCount();
        if (count == 0) return 0;
        return geometry().tile(count - 1).mOccupiedWidth;
    }

    /**
     * Returns the occupied height of this group in pixels.
     *
     * @return occupied height in pixels
     */
    public int getHeight() {
        final int count = getLogicalItemCount();
        if (count == 0) return 0;
        return geometry().tile(count - 1).mOccupiedHeight;
    }
}
