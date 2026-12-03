// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.PointF;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Parcelable;
import android.view.FocusFinder;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.LinearSmoothScroller;
import androidx.recyclerview.widget.RecyclerView;
import java.util.BitSet;
import java.util.List;

/** Finite, repeating Parchment tile groups for an AndroidX RecyclerView. */
public final class PatternLayoutManager extends RecyclerView.LayoutManager
        implements RecyclerView.SmoothScroller.ScrollVectorProvider {
    private static final String POSITION = "position";
    private static final String REMAINDER = "remainder";
    private final boolean mVertical;
    private final PatternSequence mPattern;
    private final BitSet mVisible = new BitSet();
    private final Rect mDecor = new Rect();
    private long mOffset;
    private long mContent;
    private int mCount;
    private int mAnchor;
    private long mRemainder;
    private int mPendingPosition = RecyclerView.NO_POSITION;
    private int mRestoredTile = RecyclerView.NO_POSITION;

    /** Copies the supplied groups and repeats them in order until the adapter ends. */
    public PatternLayoutManager(
            final int orientation,
            final int spacing,
            final float ratio,
            final List<GridPatternGroupDefinition> groups) {
        if (orientation != RecyclerView.HORIZONTAL && orientation != RecyclerView.VERTICAL) {
            throw new IllegalArgumentException("Unknown scroll orientation");
        }
        mVertical = orientation == RecyclerView.VERTICAL;
        mPattern = new PatternSequence(mVertical, spacing, ratio, groups);
    }

    @Override
    public RecyclerView.LayoutParams generateDefaultLayoutParams() {
        return new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    @Override
    public boolean canScrollHorizontally() {
        return !mVertical;
    }

    @Override
    public boolean canScrollVertically() {
        return mVertical;
    }

    private int viewport() {
        return Math.max(
                0,
                mVertical
                        ? getHeight() - getPaddingTop() - getPaddingBottom()
                        : getWidth() - getPaddingLeft() - getPaddingRight());
    }

    @Override
    public void onLayoutChildren(
            final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        detachAndScrapAttachedViews(recycler);
        mCount = state.getItemCount();
        if (mCount == 0) {
            mContent = 0;
            mOffset = 0;
            return;
        }
        final int breadth =
                mVertical
                        ? getWidth() - getPaddingLeft() - getPaddingRight()
                        : getHeight() - getPaddingTop() - getPaddingBottom();
        mPattern.measure(Math.max(0, breadth));
        mContent = mPattern.size(mCount);
        final int last = mCount - 1;
        if (mPendingPosition != RecyclerView.NO_POSITION) {
            mOffset = clamp(mPattern.tileStart(Math.min(last, mPendingPosition)));
            mPendingPosition = RecyclerView.NO_POSITION;
        } else {
            final int anchor = Math.min(last, mAnchor);
            mOffset = clamp(mPattern.start(mPattern.groupForPosition(anchor)) + mRemainder);
        }
        fill(recycler, mOffset, mOffset + viewport());
        rememberAnchor();
        mRestoredTile = RecyclerView.NO_POSITION;
    }

    private long clamp(final long offset) {
        return Math.max(0L, Math.min(Math.max(0L, mContent - viewport()), offset));
    }

    private int currentGroup() {
        final int last = mPattern.groupForPosition(mCount - 1);
        return mPattern.groupForPixel(mOffset, last);
    }

    private void rememberAnchor() {
        final int group = currentGroup();
        mAnchor = mPattern.first(group);
        mRemainder = mOffset - mPattern.start(group);
    }

    @Override
    public int scrollHorizontallyBy(
            final int dx, final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        return mVertical ? 0 : scroll(dx, recycler);
    }

    @Override
    public int scrollVerticallyBy(
            final int dy, final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        return mVertical ? scroll(dy, recycler) : 0;
    }

    private int scroll(final int distance, final RecyclerView.Recycler recycler) {
        if (mCount == 0) return 0;
        final long destination = clamp(mOffset + distance);
        final int consumed = (int) (destination - mOffset);
        if (consumed == 0) return 0;
        mOffset = destination;
        for (int index = getChildCount() - 1; index >= 0; index--) {
            final View row = getChildAt(index);
            final int position = getPosition(row);
            if (!isPositionVisible(position)) removeAndRecycleViewAt(index, recycler);
        }
        if (mVertical) offsetChildrenVertical(-consumed);
        else offsetChildrenHorizontal(-consumed);
        fill(recycler, mOffset, mOffset + viewport());
        rememberAnchor();
        return consumed;
    }

    @Override
    public void collectInitialPrefetchPositions(
            final int itemCount, final LayoutPrefetchRegistry registry) {
        if (itemCount == 0) return;
        final int target =
                mPendingPosition == RecyclerView.NO_POSITION ? mRestoredTile : mPendingPosition;
        if (target != RecyclerView.NO_POSITION) {
            registry.addPosition(Math.min(itemCount - 1, target), 0);
            return;
        }
        final int group = mPattern.groupForPosition(Math.min(itemCount - 1, mAnchor));
        final int first = mPattern.first(group);
        final int leading = mPattern.leadingTile(group, mPattern.count(group, itemCount));
        final int previous = mPattern.leadingTile(group, leading);
        if (previous >= 0
                && mPattern.startLine(group, previous) == mPattern.startLine(group, leading)) {
            registry.addPosition(first + previous, 0);
        }
        registry.addPosition(first + leading, 0);
    }

    @Override
    public void collectAdjacentPrefetchPositions(
            final int dx,
            final int dy,
            final RecyclerView.State state,
            final LayoutPrefetchRegistry registry) {
        final int distance = mVertical ? dy : dx;
        if (distance == 0
                || mCount == 0
                || state.isPreLayout()
                || state.getItemCount() != mCount
                || mPendingPosition != RecyclerView.NO_POSITION) return;
        final int size = viewport();
        final boolean forward = distance > 0;
        final long edge = forward ? mOffset + size : mOffset;
        final long low = forward ? edge : Math.max(0, edge - size);
        final long high = forward ? Math.min(mContent, edge + size) : edge;
        if (low >= high) return;
        final int last = mPattern.groupForPosition(mCount - 1);
        final int front = mPattern.groupForPixel(low, last);
        final int back = mPattern.groupForPixel(high - 1, last);
        for (int group = forward ? front : back;
                group >= front && group <= back;
                group += forward ? 1 : -1) {
            if (registerNearestEdge(group, low, high, forward, registry)) return;
        }
    }

    private boolean registerNearestEdge(
            final int group,
            final long low,
            final long high,
            final boolean forward,
            final LayoutPrefetchRegistry registry) {
        final long start = mPattern.start(group);
        final PatternGeometry geometry = mPattern.geometry(group);
        geometry.intersecting(low - start, high - start, mPattern.count(group, mCount), mVisible);
        final int first = mPattern.first(group);
        long nearest = Long.MAX_VALUE;
        int candidate = RecyclerView.NO_POSITION;
        int neighbor = RecyclerView.NO_POSITION;
        for (int index = mVisible.nextSetBit(0);
                index >= 0;
                index = mVisible.nextSetBit(index + 1)) {
            final PatternGeometry.Tile tile = geometry.tile(index);
            final long gap = forward ? start + tile.mStart - low : high - (start + tile.mEnd);
            if (gap < 0 || gap > nearest) continue;
            if (gap == nearest && neighbor != RecyclerView.NO_POSITION) continue;
            final int position = first + index;
            if (findViewByPosition(position) != null) continue;
            if (gap < nearest) {
                nearest = gap;
                candidate = position;
                neighbor = RecyclerView.NO_POSITION;
            } else if (neighbor == RecyclerView.NO_POSITION) {
                neighbor = position;
            }
        }
        if (candidate == RecyclerView.NO_POSITION) return false;
        registry.addPosition(candidate, (int) nearest);
        if (neighbor != RecyclerView.NO_POSITION) registry.addPosition(neighbor, (int) nearest);
        return true;
    }

    boolean isPositionVisible(final int position) {
        if (position < 0 || position >= mCount) return false;
        final int group = mPattern.groupForPosition(position);
        final PatternGeometry.Tile tile =
                mPattern.geometry(group).tile(position - mPattern.first(group));
        final long start = mPattern.start(group) - mOffset;
        return start + tile.mEnd > 0 && start + tile.mStart < viewport();
    }

    private void fill(
            final RecyclerView.Recycler recycler, final long windowStart, final long windowEnd) {
        if (viewport() == 0) return;
        int child = 0;
        final int last = mPattern.groupForPosition(mCount - 1);
        int group = mPattern.groupForPixel(windowStart, last);
        while (true) {
            final long groupStart = mPattern.start(group);
            final long start = groupStart - mOffset;
            if (groupStart >= windowEnd) break;
            final PatternGeometry geometry = mPattern.geometry(group);
            geometry.intersecting(
                    windowStart - groupStart,
                    windowEnd - groupStart,
                    mPattern.count(group, mCount),
                    mVisible);
            final int first = mPattern.first(group);
            for (int index = mVisible.nextSetBit(0);
                    index >= 0;
                    index = mVisible.nextSetBit(index + 1)) {
                final int position = first + index;
                while (child < getChildCount() && getPosition(getChildAt(child)) < position)
                    child++;
                final View retained = getChildAt(child);
                if (retained == null || getPosition(retained) != position) {
                    final View entering = recycler.getViewForPosition(position);
                    addView(entering, child);
                    layoutTile(entering, geometry.tile(index), (int) start);
                }
                child++;
            }
            if (group == last) break;
            group++;
        }
    }

    private void layoutTile(final View child, final PatternGeometry.Tile tile, final int start) {
        calculateItemDecorationsForChild(child, mDecor);
        final RecyclerView.LayoutParams params =
                (RecyclerView.LayoutParams) child.getLayoutParams();
        final int width =
                Math.max(
                        0,
                        tile.mWidth
                                - mDecor.left
                                - mDecor.right
                                - params.leftMargin
                                - params.rightMargin);
        final int height =
                Math.max(
                        0,
                        tile.mHeight
                                - mDecor.top
                                - mDecor.bottom
                                - params.topMargin
                                - params.bottomMargin);
        child.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        final int left = getPaddingLeft() + tile.mLeft + (mVertical ? 0 : start);
        final int top = getPaddingTop() + tile.mTop + (mVertical ? start : 0);
        layoutDecoratedWithMargins(child, left, top, left + tile.mWidth, top + tile.mHeight);
    }

    @Override
    public void scrollToPosition(final int position) {
        mPendingPosition = Math.max(0, position);
        requestLayout();
    }

    @Override
    public void smoothScrollToPosition(
            final RecyclerView host, final RecyclerView.State state, final int position) {
        if (state.getItemCount() == 0) return;
        final LinearSmoothScroller scroller = new LinearSmoothScroller(host.getContext());
        scroller.setTargetPosition(Math.max(0, Math.min(position, state.getItemCount() - 1)));
        startSmoothScroll(scroller);
    }

    @Override
    public PointF computeScrollVectorForPosition(final int position) {
        if (mCount == 0) return null;
        final int target = Math.max(0, Math.min(mCount - 1, position));
        final int direction = Long.compare(mPattern.tileStart(target), mOffset);
        return new PointF(mVertical ? 0 : direction, mVertical ? direction : 0);
    }

    @Override
    public Parcelable onSaveInstanceState() {
        final Bundle state = new Bundle();
        state.putInt(POSITION, mAnchor);
        state.putLong(REMAINDER, mRemainder);
        state.putInt("pending", mPendingPosition);
        int tile = mRestoredTile;
        for (int index = 0; index < getChildCount(); index++) {
            final int position = getPosition(getChildAt(index));
            if (isPositionVisible(position)) {
                tile = position;
                break;
            }
        }
        state.putInt("tile", tile);
        return state;
    }

    @Override
    public void onRestoreInstanceState(final Parcelable saved) {
        if (!(saved instanceof Bundle)) return;
        final Bundle state = (Bundle) saved;
        mAnchor = Math.max(0, state.getInt(POSITION));
        mRemainder = Math.max(0L, state.getLong(REMAINDER));
        mPendingPosition = state.getInt("pending", RecyclerView.NO_POSITION);
        mRestoredTile = state.getInt("tile", RecyclerView.NO_POSITION);
        requestLayout();
    }

    @Override
    public void onItemsAdded(final RecyclerView host, final int position, final int count) {
        if (position <= mAnchor) mAnchor += count;
    }

    @Override
    public void onItemsRemoved(final RecyclerView host, final int position, final int count) {
        if (position <= mAnchor) mAnchor = Math.max(position, mAnchor - count);
    }

    @Override
    public void onItemsMoved(
            final RecyclerView host, final int from, final int to, final int count) {
        if (mAnchor >= from && mAnchor - from < count) {
            mAnchor = to + (mAnchor - from);
        } else {
            if (mAnchor >= from + count) mAnchor -= count;
            if (mAnchor >= to) mAnchor += count;
        }
    }

    @Override
    public View onFocusSearchFailed(
            final View focused,
            final int direction,
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state) {
        if (getChildCount() == 0) return null;
        final boolean forward =
                direction == View.FOCUS_FORWARD
                        || direction == (mVertical ? View.FOCUS_DOWN : View.FOCUS_RIGHT);
        final boolean backward =
                direction == View.FOCUS_BACKWARD
                        || direction == (mVertical ? View.FOCUS_UP : View.FOCUS_LEFT);
        if (!forward && !backward) return null;
        final int size = viewport();
        final long start = forward ? mOffset : Math.max(0, mOffset - size);
        final long end = forward ? Math.min(mContent, mOffset + 2L * size) : mOffset + size;
        if (start == mOffset && end <= mOffset + size) return null;
        fill(recycler, start, end);
        final ViewGroup host = (ViewGroup) getChildAt(0).getParent();
        return FocusFinder.getInstance().findNextFocus(host, focused, direction);
    }

    @Override
    public int getRowCountForAccessibility(
            final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        return mPattern.collectionSize(state.getItemCount(), mVertical);
    }

    @Override
    public int getColumnCountForAccessibility(
            final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        return mPattern.collectionSize(state.getItemCount(), !mVertical);
    }

    @Override
    public void onInitializeAccessibilityNodeInfoForItem(
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final View host,
            final AccessibilityNodeInfoCompat info) {
        final int position = getPosition(host);
        if (position < 0 || position >= state.getItemCount()) return;
        final int group = mPattern.groupForPosition(position);
        final long line = mPattern.line(group);
        final GridPatternItemDefinition tile = mPattern.item(group, position);
        final int row = PatternSequence.bounded((mVertical ? line : 0L) + tile.getTop());
        final int column = PatternSequence.bounded((mVertical ? 0L : line) + tile.getLeft());
        info.setCollectionItemInfo(
                AccessibilityNodeInfoCompat.CollectionItemInfoCompat.obtain(
                        row, tile.getHeight(), column, tile.getWidth(), false, host.isSelected()));
    }

    @Override
    public void onInitializeAccessibilityEvent(
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final AccessibilityEvent event) {
        super.onInitializeAccessibilityEvent(recycler, state, event);
        int first = RecyclerView.NO_POSITION;
        int last = RecyclerView.NO_POSITION;
        for (int index = 0; index < getChildCount(); index++) {
            final int position = getPosition(getChildAt(index));
            if (!isPositionVisible(position)) continue;
            if (first == RecyclerView.NO_POSITION) first = position;
            last = position;
        }
        event.setFromIndex(first);
        event.setToIndex(last);
    }

    private int metric(final long value) {
        // Preserve direction at both ends even when content exceeds the platform's int range.
        if (mContent <= Integer.MAX_VALUE) return (int) value;
        return (int) ((double) value / mContent * Integer.MAX_VALUE);
    }

    @Override
    public int computeHorizontalScrollOffset(final RecyclerView.State state) {
        return mVertical ? 0 : metric(mOffset);
    }

    @Override
    public int computeVerticalScrollOffset(final RecyclerView.State state) {
        return mVertical ? metric(mOffset) : 0;
    }

    @Override
    public int computeHorizontalScrollRange(final RecyclerView.State state) {
        return mVertical ? 0 : metric(mContent);
    }

    @Override
    public int computeVerticalScrollRange(final RecyclerView.State state) {
        return mVertical ? metric(mContent) : 0;
    }

    @Override
    public int computeHorizontalScrollExtent(final RecyclerView.State state) {
        return mVertical ? 0 : metric(Math.min(viewport(), mContent));
    }

    @Override
    public int computeVerticalScrollExtent(final RecyclerView.State state) {
        return mVertical ? metric(Math.min(viewport(), mContent)) : 0;
    }

    long snapDistance(final int position) {
        if (position < 0 || position >= mCount) return 0;
        final int group = mPattern.groupForPosition(position);
        if (group == mPattern.groupForPosition(mCount - 1) && mOffset == clamp(mContent)) return 0;
        return clamp(mPattern.start(group)) - mOffset;
    }

    int flingTarget(final int direction) {
        if (mCount == 0 || direction == 0) return RecyclerView.NO_POSITION;
        final int group = currentGroup();
        final int last = mPattern.groupForPosition(mCount - 1);
        if (direction > 0) {
            if (group == last || mOffset == clamp(mContent)) return RecyclerView.NO_POSITION;
            return mPattern.first(group + 1);
        }
        if (mOffset > mPattern.start(group)) return mPattern.first(group);
        return group == 0 ? RecyclerView.NO_POSITION : mPattern.first(group - 1);
    }
}
