// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;

/** Item and physical viewport edge held across a section policy change. */
final class RuntimeLayoutAnchor {
    final UpdateTarget mItem;
    final int mEdge;
    final View mAccessibleRow;
    final UpdateTarget mHeading;
    final int mHeadingEdge;

    private RuntimeLayoutAnchor(
            final LayoutManager<?> layout,
            final View body,
            final int padding,
            final View accessibleRow,
            final View heading) {
        mItem = UpdateTarget.forDrawnView(body, layout);
        mEdge = layout.getViewStart(body) - padding;
        mAccessibleRow = accessibleRow;
        mHeading = heading == null ? null : UpdateTarget.forDrawnView(heading, layout);
        mHeadingEdge = heading == null ? 0 : layout.getViewStart(heading) - padding;
    }

    static RuntimeLayoutAnchor capture(
            final LayoutManager<?> layout,
            final UpdateTarget keyboard,
            final UpdateTarget first,
            final int previousPadding) {
        final ViewGroup host = layout.getViewGroup();
        final View accessible = focusedDescendant(host);
        View accessibleRow = accessible;
        while (accessibleRow != null
                && accessibleRow != host
                && accessibleRow.getParent() != host) {
            accessibleRow = (View) accessibleRow.getParent();
        }
        if (accessibleRow == null
                || accessibleRow == host
                || !layout.mUpdates.visibleGridDescendant(accessibleRow, accessible))
            accessibleRow = null;
        final View selected = layout.getViewForPosition(layout.getSelectedPosition());
        final View pinned = layout.getPinnedHeading();
        final View firstRow = first == null ? null : layout.getViewForPosition(first.getPosition());
        final boolean keyboardOnHeading =
                pinned != null
                        && host.getFocusedChild() == pinned
                        && layout.mUpdates.visibleGridDescendant(pinned, pinned.findFocus());
        final View active;
        if (keyboard != null || keyboardOnHeading) active = host.getFocusedChild();
        else if (accessibleRow != null) active = accessibleRow;
        else if (visible(layout, selected)) active = selected;
        else active = firstRow;
        if (active == null) return null;
        final boolean hasBody = active == pinned && firstRow != null && firstRow != pinned;
        return new RuntimeLayoutAnchor(
                layout,
                hasBody ? firstRow : active,
                previousPadding,
                accessibleRow,
                hasBody ? pinned : null);
    }

    static View focusedDescendant(final View view) {
        if (view.isAccessibilityFocused()) return view;
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                final View focused = focusedDescendant(group.getChildAt(i));
                if (focused != null) return focused;
            }
        }
        return null;
    }

    private static boolean visible(final LayoutManager<?> layout, final View row) {
        return row != null
                && row.getVisibility() == View.VISIBLE
                && layout.mUpdates.gridRectIntersectsViewport(
                        row.getLeft(), row.getTop(), row.getRight(), row.getBottom());
    }
}
