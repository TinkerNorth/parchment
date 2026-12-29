// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import mobi.parchment.widget.adapterview.LayoutManager;

/**
 * Maintains custom paint and touch drawing order for overlapping pattern tiles and pinned sticky
 * headings without downcasting the host view group.
 */
final class PatternDrawOrderHelper {
    private static final int CHILD_INDEX_MAP_THRESHOLD = 8;

    private final GridPatternLayoutManager mLayout;
    private final ViewGroup mViewGroup;
    private final List<View> mDrawingOrder = new ArrayList<>();
    private IdentityHashMap<View, Integer> mChildIndexScratch;
    private int[] mChildDrawingIndices;
    private boolean[] mSeenChildIndices;
    private int mCustomDrawingOrderCount;

    PatternDrawOrderHelper(final GridPatternLayoutManager layout, final ViewGroup viewGroup) {
        mLayout = layout;
        mViewGroup = viewGroup;
    }

    boolean hasCustomDrawingOrder() {
        return mCustomDrawingOrderCount != 0;
    }

    int getChildDrawingOrder(
            final int childCount, final int drawingPosition, final View stickyView) {
        if (drawingPosition < 0 || drawingPosition >= childCount) return drawingPosition;
        if (mCustomDrawingOrderCount == childCount && mChildDrawingIndices != null) {
            final int mapped = mChildDrawingIndices[drawingPosition];
            if (mapped >= 0 && mapped < childCount) return mapped;
        }
        if (stickyView != null) {
            final int stickyIndex = mViewGroup.indexOfChild(stickyView);
            if (stickyIndex >= 0 && stickyIndex < childCount) {
                if (drawingPosition == childCount - 1) return stickyIndex;
                return drawingPosition < stickyIndex ? drawingPosition : drawingPosition + 1;
            }
        }
        return drawingPosition;
    }

    void clearCustomDrawingOrder(final boolean invalidateIfActive) {
        final boolean wasActive = mCustomDrawingOrderCount != 0;
        mCustomDrawingOrderCount = 0;
        mLayout.setPatternCustomDrawingOrderEnabled(false);
        if (invalidateIfActive && wasActive) mViewGroup.invalidate();
    }

    void restoreDrawingOrder(
            final List<GridPatternGroup> cells, final List<View> pinned, final View stickyView) {
        for (int index = 1; index < pinned.size(); index++) {
            final View child = pinned.get(index);
            int slot = index;
            while (slot > 0 && precedes(child, pinned.get(slot - 1))) {
                pinned.set(slot, pinned.get(slot - 1));
                slot--;
            }
            pinned.set(slot, child);
        }
        int pin = 0;
        while (pin < pinned.size() && mLayout.patternViewStart(pinned.get(pin)) < 0) {
            mDrawingOrder.add(pinned.get(pin++));
        }
        for (int cell = 0; cell < cells.size(); cell++) {
            final GridPatternGroup group = cells.get(cell);
            for (int child = 0; child < group.getNumberOfItems(); child++) {
                mDrawingOrder.add(group.getView(child));
            }
        }
        while (pin < pinned.size()) mDrawingOrder.add(pinned.get(pin++));
        if (mLayout.supportsPatternCustomDrawingOrder()) {
            applyCustomDrawingOrder(stickyView);
        } else {
            if (stickyView != null && mDrawingOrder.remove(stickyView)) {
                mDrawingOrder.add(stickyView);
            }
            int index = 0;
            while (index < mDrawingOrder.size()
                    && mViewGroup.getChildAt(index) == mDrawingOrder.get(index)) index++;
            for (; index < mDrawingOrder.size(); index++) {
                mViewGroup.bringChildToFront(mDrawingOrder.get(index));
            }
        }
        mDrawingOrder.clear();
    }

    private void applyCustomDrawingOrder(final View stickyView) {
        final int childCount = mViewGroup.getChildCount();
        if (childCount <= 1) {
            clearCustomDrawingOrder(true);
            return;
        }
        final int previousCount = mCustomDrawingOrderCount;
        if (mChildDrawingIndices == null || mChildDrawingIndices.length < childCount) {
            mChildDrawingIndices = new int[childCount];
        }
        if (mSeenChildIndices == null || mSeenChildIndices.length < childCount) {
            mSeenChildIndices = new boolean[childCount];
        } else {
            Arrays.fill(mSeenChildIndices, 0, childCount, false);
        }
        IdentityHashMap<View, Integer> childIndices = null;
        if (childCount > CHILD_INDEX_MAP_THRESHOLD) {
            childIndices = mChildIndexScratch;
            if (childIndices == null) {
                childIndices = new IdentityHashMap<>(childCount);
                mChildIndexScratch = childIndices;
            } else {
                childIndices.clear();
            }
            for (int i = 0; i < childCount; i++) {
                final View child = mViewGroup.getChildAt(i);
                if (child != null) childIndices.put(child, i);
            }
        }
        final int stickyIndex;
        if (stickyView == null) {
            stickyIndex = LayoutManager.INVALID_POSITION;
        } else if (childIndices != null) {
            final Integer mapped = childIndices.get(stickyView);
            stickyIndex = mapped != null ? mapped.intValue() : LayoutManager.INVALID_POSITION;
        } else {
            stickyIndex = mViewGroup.indexOfChild(stickyView);
        }
        final boolean hasStickyChild = stickyIndex >= 0 && stickyIndex < childCount;
        final int nonStickyCount = hasStickyChild ? childCount - 1 : childCount;
        if (hasStickyChild) mSeenChildIndices[stickyIndex] = true;
        int out = 0;
        boolean identity = true;
        boolean changed = previousCount != childCount;
        for (int index = 0; index < mDrawingOrder.size() && out < nonStickyCount; index++) {
            final View target = mDrawingOrder.get(index);
            final int childIndex;
            if (childIndices != null) {
                final Integer mapped = target != null ? childIndices.get(target) : null;
                childIndex = mapped != null ? mapped.intValue() : LayoutManager.INVALID_POSITION;
            } else {
                childIndex = mViewGroup.indexOfChild(target);
            }
            if (childIndex < 0 || childIndex >= childCount || mSeenChildIndices[childIndex]) {
                continue;
            }
            mSeenChildIndices[childIndex] = true;
            if (childIndex != out) identity = false;
            if (!changed && mChildDrawingIndices[out] != childIndex) changed = true;
            mChildDrawingIndices[out++] = childIndex;
        }
        if (childIndices != null) childIndices.clear();
        if (out < nonStickyCount) {
            for (int childIndex = 0; childIndex < childCount; childIndex++) {
                if (mSeenChildIndices[childIndex]) continue;
                if (childIndex != out) identity = false;
                if (!changed && mChildDrawingIndices[out] != childIndex) changed = true;
                mChildDrawingIndices[out++] = childIndex;
            }
        }
        if (hasStickyChild) {
            if (stickyIndex != out) identity = false;
            if (!changed && mChildDrawingIndices[out] != stickyIndex) changed = true;
            mChildDrawingIndices[out] = stickyIndex;
        }
        if (identity) {
            clearCustomDrawingOrder(true);
            return;
        }
        mCustomDrawingOrderCount = childCount;
        mLayout.setPatternCustomDrawingOrderEnabled(true);
        if (changed) mViewGroup.invalidate();
    }

    private boolean precedes(final View first, final View second) {
        final int firstPosition = mLayout.getPosition(first);
        final int secondPosition = mLayout.getPosition(second);
        if (mLayout.getCellPosition(firstPosition) == mLayout.getCellPosition(secondPosition)) {
            return firstPosition < secondPosition;
        }
        return mLayout.patternViewStart(first) < mLayout.patternViewStart(second);
    }
}
