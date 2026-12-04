// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.Rect;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import androidx.recyclerview.widget.RecyclerView;

/** The real item at a physical padded edge when the caller changes section policy. */
final class RecyclerPolicyAnchor {
    private final RecyclerView.ViewHolder mHolder;
    private final int mPosition;
    private final long mId;
    private final int mEdge;
    private final boolean mPinned;
    private final Control mKeyboard;

    private RecyclerPolicyAnchor(
            final RecyclerView host,
            final View tile,
            final int edge,
            final boolean pinned,
            final Control keyboard) {
        mHolder = host.getChildViewHolder(tile);
        mPosition = mHolder.getLayoutPosition();
        mId = mHolder.getItemId();
        mEdge = edge;
        mPinned = pinned;
        mKeyboard = keyboard;
    }

    private RecyclerPolicyAnchor(final Bundle saved) {
        mHolder = null;
        mPosition = saved.getInt("position");
        mId = saved.getLong("id", RecyclerView.NO_ID);
        mEdge = saved.getInt("edge");
        mPinned = saved.getBoolean("pinned");
        mKeyboard = Control.read(saved.getBundle("keyboard"));
    }

    static RecyclerPolicyAnchor read(final Bundle state) {
        return state == null ? null : new RecyclerPolicyAnchor(state);
    }

    Bundle save() {
        final Bundle state = new Bundle();
        state.putInt("position", mPosition);
        state.putLong("id", mId);
        state.putInt("edge", mEdge);
        state.putBoolean("pinned", mPinned);
        if (mKeyboard != null) state.putBundle("keyboard", mKeyboard.save());
        return state;
    }

    static RecyclerPolicyAnchor capture(
            final RecyclerView host,
            final PatternLayoutManager layout,
            final Rect viewport,
            final PatternChapterIndex.PinnedHeader pinned) {
        if (host == null || viewport.isEmpty()) return null;
        final Rect bounds = new Rect();
        View first = null;
        Control keyboard = null;
        View accessible = null;
        for (int i = 0; i < layout.getChildCount(); i++) {
            final View row = layout.getChildAt(i);
            final int position = layout.getPosition(row);
            if (position < 0 || !visible(host, row, viewport, bounds)) continue;
            if (first == null || position < layout.getPosition(first)) first = row;
            final View focus = row.findFocus();
            if (focus != null && visible(host, focus, viewport, bounds))
                keyboard = new Control(host, row, focus);
            final View service = accessibleChild(row);
            if (service != null && visible(host, service, viewport, bounds)) accessible = row;
        }
        final View tile =
                keyboard != null ? keyboard.mRow : accessible != null ? accessible : first;
        if (tile == null) return null;
        layout.getDecoratedBoundsWithMargins(tile, bounds);
        final int edge =
                layout.canScrollVertically()
                        ? bounds.top - viewport.top
                        : bounds.left - viewport.left;
        return new RecyclerPolicyAnchor(
                host,
                tile,
                edge,
                pinned != null && layout.getPosition(tile) == pinned.mPosition,
                keyboard);
    }

    private static View accessibleChild(final View view) {
        if (view.isAccessibilityFocused()) return view;
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                final View match = accessibleChild(group.getChildAt(i));
                if (match != null) return match;
            }
        }
        return null;
    }

    private static boolean visible(
            final RecyclerView host, final View view, final Rect viewport, final Rect bounds) {
        if (view.getVisibility() != View.VISIBLE) return false;
        bounds.set(0, 0, view.getWidth(), view.getHeight());
        host.offsetDescendantRectToMyCoords(view, bounds);
        return Rect.intersects(bounds, viewport);
    }

    long offset(
            final int position,
            final PatternChapterIndex.Pixels pixels,
            final int extent,
            final long fallback) {
        if (mPinned) {
            final PatternChapterIndex.PinnedHeader pin = pixels.pinnedHeaderAt(fallback);
            if (pin != null
                    && pin.mPosition == position
                    && pin.placedStart(fallback) - fallback == mEdge) return fallback;
        }
        return pixels.scrollForTile(position, mEdge, extent);
    }

    int resolve(final RecyclerView.Adapter<?> adapter, final int count) {
        int position =
                mHolder == null ? RecyclerView.NO_POSITION : mHolder.getAbsoluteAdapterPosition();
        if (position < 0 || position >= count) position = Math.min(mPosition, count - 1);
        if (mId != RecyclerView.NO_ID && adapter.hasStableIds()) {
            final int found = RecyclerSections.findItemId(adapter, count, position, mId);
            if (found != RecyclerView.NO_POSITION) return found;
        }
        return position;
    }

    void restoreFocus(
            final RecyclerView host,
            final PatternLayoutManager layout,
            final Rect viewport,
            final boolean ownedKeyboard,
            final int position) {
        if (mKeyboard != null
                && (ownedKeyboard || host.hasFocus() || host.getRootView().findFocus() == null)) {
            final View target = mKeyboard.find(host, layout, viewport, position);
            if (target != null && !target.isFocused()) target.requestFocus();
        }
    }

    private static final class Control {
        final View mRow;
        final View mDescendant;
        final long mId;
        final int mDescendantId;
        final boolean mIsRow;

        Control(final RecyclerView host, final View row, final View target) {
            mRow = row;
            mDescendant = target;
            mDescendantId = target.getId();
            mIsRow = target == row;
            final RecyclerView.ViewHolder holder = host.getChildViewHolder(row);
            mId = holder.getItemId();
        }

        private Control(final Bundle state) {
            mRow = null;
            mDescendant = null;
            mId = state.getLong("id", RecyclerView.NO_ID);
            mDescendantId = state.getInt("descendant", View.NO_ID);
            mIsRow = state.getBoolean("row");
        }

        static Control read(final Bundle state) {
            return state == null ? null : new Control(state);
        }

        Bundle save() {
            if (!mIsRow && mDescendantId == View.NO_ID) return null;
            final Bundle state = new Bundle();
            state.putLong("id", mId);
            state.putInt("descendant", mDescendantId);
            state.putBoolean("row", mIsRow);
            return state;
        }

        View find(
                final RecyclerView host,
                final PatternLayoutManager layout,
                final Rect viewport,
                final int position) {
            final View row;
            if (mId != RecyclerView.NO_ID) {
                final RecyclerView.ViewHolder holder = host.findViewHolderForItemId(mId);
                row = holder == null ? null : holder.itemView;
            } else {
                row = layout.findViewByPosition(position);
            }
            if (row == null) return null;
            final View target;
            if (mIsRow) target = row;
            else if (mDescendant != null && host.findContainingItemView(mDescendant) == row)
                target = mDescendant;
            else target = row.findViewById(mDescendantId);
            return target != null && visible(host, target, viewport, new Rect()) ? target : null;
        }
    }
}
