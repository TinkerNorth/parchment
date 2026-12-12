// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import android.os.Build;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction;
import android.view.accessibility.AccessibilityNodeInfo.CollectionInfo;
import android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo;

final class CollectionAccessibility {
    private final AbstractAdapterView<?, ?> mView;
    private final LayoutManager<?> mLayout;
    private final Rect mBounds = new Rect();

    CollectionAccessibility(final AbstractAdapterView<?, ?> view, final LayoutManager<?> layout) {
        mView = view;
        mLayout = layout;
    }

    void describeItem(final View child, final AccessibilityNodeInfo info) {
        final int position = mLayout.getPosition(child);
        if (position < 0 || position >= mView.getCount()) return;
        mLayout.getItemBoundsInCell(position, mBounds);
        final int cell = mLayout.getCellPosition(position);
        final long line = mLayout.getCollectionLine(cell);
        final long row = (mLayout.isVerticalScroll() ? line : 0) + mBounds.top;
        final long column = (mLayout.isVerticalScroll() ? 0 : line) + mBounds.left;
        final boolean selected =
                mView.isMultiSelectEnabled()
                        ? mView.isItemChecked(position)
                        : position == mView.getSelectedItemPosition();
        final boolean heading = mLayout.isCollectionHeading(position);
        if (heading && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.setHeading(true);
        info.setCollectionItemInfo(
                itemInfo(
                        bounded(row),
                        mBounds.height(),
                        bounded(column),
                        mBounds.width(),
                        heading,
                        selected));
    }

    void describe(final AccessibilityNodeInfo info) {
        final int cells = Math.max(0, mLayout.getCellCount());
        final int length = bounded(mLayout.getCollectionLine(cells));
        final int breadth = cells == 0 ? 0 : mLayout.getCollectionBreadth();
        final boolean vertical = mLayout.isVerticalScroll();
        info.setCollectionInfo(
                collectionInfo(
                        vertical ? length : breadth,
                        vertical ? breadth : length,
                        mView.isMultiSelectEnabled()
                                ? CollectionInfo.SELECTION_MODE_MULTIPLE
                                : CollectionInfo.SELECTION_MODE_SINGLE));
        final boolean forward = mView.isEnabled() && mView.canScrollInDirection(1);
        final boolean backward = mView.isEnabled() && mView.canScrollInDirection(-1);
        info.setScrollable(forward || backward);
        final boolean reversed = mLayout.accessibilityForwardDirection() < 0;
        setAction(info, AccessibilityAction.ACTION_SCROLL_FORWARD, reversed ? backward : forward);
        setAction(info, AccessibilityAction.ACTION_SCROLL_BACKWARD, reversed ? forward : backward);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            setAction(
                    info,
                    vertical
                            ? AccessibilityAction.ACTION_SCROLL_DOWN
                            : AccessibilityAction.ACTION_SCROLL_RIGHT,
                    forward);
            setAction(
                    info,
                    vertical
                            ? AccessibilityAction.ACTION_SCROLL_UP
                            : AccessibilityAction.ACTION_SCROLL_LEFT,
                    backward);
        }
    }

    int direction(final int action) {
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            return mLayout.accessibilityForwardDirection();
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            return -mLayout.accessibilityForwardDirection();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            final boolean vertical = mLayout.isVerticalScroll();
            if (action
                    == (vertical
                                    ? AccessibilityAction.ACTION_SCROLL_DOWN
                                    : AccessibilityAction.ACTION_SCROLL_RIGHT)
                            .getId()) return 1;
            if (action
                    == (vertical
                                    ? AccessibilityAction.ACTION_SCROLL_UP
                                    : AccessibilityAction.ACTION_SCROLL_LEFT)
                            .getId()) return -1;
        }
        return 0;
    }

    @SuppressWarnings("deprecation") // API 21–29 expose only the pooled factory.
    private static CollectionItemInfo itemInfo(
            final int row,
            final int rowSpan,
            final int column,
            final int columnSpan,
            final boolean heading,
            final boolean selected) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return new CollectionItemInfo(row, rowSpan, column, columnSpan, heading, selected);
        }
        return CollectionItemInfo.obtain(row, rowSpan, column, columnSpan, heading, selected);
    }

    @SuppressWarnings("deprecation") // API 21–29 expose only the pooled factory.
    private static CollectionInfo collectionInfo(
            final int rows, final int columns, final int mode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return new CollectionInfo(rows, columns, false, mode);
        }
        return CollectionInfo.obtain(rows, columns, false, mode);
    }

    private static int bounded(final long coordinate) {
        return (int) Math.min(Integer.MAX_VALUE, coordinate);
    }

    private static void setAction(
            final AccessibilityNodeInfo info,
            final AccessibilityAction action,
            final boolean enabled) {
        if (enabled) info.addAction(action);
        else info.removeAction(action);
    }
}
