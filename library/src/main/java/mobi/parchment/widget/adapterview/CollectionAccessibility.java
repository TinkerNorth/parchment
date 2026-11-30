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

    @SuppressWarnings("deprecation") // CollectionItemInfo.Builder requires API 33.
    void describeItem(final View child, final AccessibilityNodeInfo info) {
        final int position = mLayout.getPosition(child);
        if (position < 0 || position >= mView.getCount()) return;
        mLayout.getItemBoundsInCell(position, mBounds);
        final int cell = mLayout.getCellPosition(position);
        final long line = mLayout.getCollectionLine(cell);
        final long row = (mLayout.isVerticalScroll() ? line : 0) + mBounds.top;
        final long column = (mLayout.isVerticalScroll() ? 0 : line) + mBounds.left;
        final boolean selected = position == mView.getSelectedItemPosition();
        info.setCollectionItemInfo(
                CollectionItemInfo.obtain(
                        bounded(row),
                        mBounds.height(),
                        bounded(column),
                        mBounds.width(),
                        false,
                        selected));
    }

    @SuppressWarnings("deprecation") // CollectionInfo.Builder requires API 35.
    void describe(final AccessibilityNodeInfo info) {
        final int cells = Math.max(0, mLayout.getCellCount());
        final int length = bounded(mLayout.getCollectionLine(cells));
        final int breadth = cells == 0 ? 0 : mLayout.getCollectionBreadth();
        final boolean vertical = mLayout.isVerticalScroll();
        info.setCollectionInfo(
                CollectionInfo.obtain(
                        vertical ? length : breadth,
                        vertical ? breadth : length,
                        false,
                        CollectionInfo.SELECTION_MODE_SINGLE));
        final boolean forward = mView.isEnabled() && mLayout.canScrollForInput(1);
        final boolean backward = mView.isEnabled() && mLayout.canScrollForInput(-1);
        info.setScrollable(forward || backward);
        setAction(info, AccessibilityAction.ACTION_SCROLL_FORWARD, forward);
        setAction(info, AccessibilityAction.ACTION_SCROLL_BACKWARD, backward);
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
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) return 1;
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) return -1;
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
