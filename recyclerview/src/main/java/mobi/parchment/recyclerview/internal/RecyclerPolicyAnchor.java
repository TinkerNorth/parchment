// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import android.graphics.Rect;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.RestrictTo;
import androidx.recyclerview.widget.RecyclerView;
import mobi.parchment.engine.PatternPinnedHeader;
import mobi.parchment.engine.PatternViewportEngine;

/**
 * Captures and restores the anchored tile and focused control across runtime section-policy
 * switches and async empty restoration frames using {@link PatternViewportEngine}.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class RecyclerPolicyAnchor {

    /** Computes a tile's leading inset from the padded viewport edge. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface LeadingInsetMeasure {
        /**
         * Returns the signed pixel distance from the logical leading viewport edge to {@code
         * bounds}.
         *
         * @param bounds decorated child bounds in host coordinates
         * @param viewport padded viewport rectangle in host coordinates
         * @return leading inset in pixels
         */
        int leadingInset(Rect bounds, Rect viewport);
    }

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

    /**
     * Reads a serialized policy anchor from {@code state}, or returns {@code null}.
     *
     * @param state saved bundle, or {@code null}
     * @return restored anchor, or {@code null}
     */
    public static RecyclerPolicyAnchor read(final Bundle state) {
        return state == null ? null : new RecyclerPolicyAnchor(state);
    }

    /**
     * Serializes this policy anchor into a compact {@link Bundle}.
     *
     * @return serialized bundle
     */
    public Bundle save() {
        final Bundle state = new Bundle();
        state.putInt("position", mPosition);
        state.putLong("id", mId);
        state.putInt("edge", mEdge);
        state.putBoolean("pinned", mPinned);
        if (mKeyboard != null) state.putBundle("keyboard", mKeyboard.save());
        return state;
    }

    /**
     * Captures the highest-priority visible tile (keyboard focus, accessibility focus, or first
     * visible) and its leading inset prior to a section-policy switch.
     *
     * @param host attached RecyclerView, or {@code null}
     * @param layout owning layout manager
     * @param insetMeasure leading-inset calculator
     * @param viewport committed padded viewport bounds
     * @param pinned currently active pinned header, or {@code null}
     * @return captured policy anchor, or {@code null} when no visible tile exists
     */
    public static RecyclerPolicyAnchor capture(
            final RecyclerView host,
            final RecyclerView.LayoutManager layout,
            final LeadingInsetMeasure insetMeasure,
            final Rect viewport,
            final PatternPinnedHeader pinned) {
        if (host == null || viewport.isEmpty()) return null;
        final Rect bounds = new Rect();
        View first = null;
        Control keyboard = null;
        View accessible = null;
        for (int i = 0; i < layout.getChildCount(); i++) {
            final View row = layout.getChildAt(i);
            if (row == null) continue;
            final int position = layout.getPosition(row);
            if (position < 0 || !visible(host, row, viewport, bounds)) continue;
            if (first == null || position < layout.getPosition(first)) first = row;
            final View focus = row.findFocus();
            if (focus != null && visible(host, focus, viewport, bounds)) {
                keyboard = new Control(host, row, focus);
            }
            final View service = accessibleChild(row);
            if (service != null && visible(host, service, viewport, bounds)) accessible = row;
        }
        final View tile =
                keyboard != null ? keyboard.mRow : accessible != null ? accessible : first;
        if (tile == null) return null;
        layout.getDecoratedBoundsWithMargins(tile, bounds);
        final int edge = insetMeasure.leadingInset(bounds, viewport);
        return new RecyclerPolicyAnchor(
                host,
                tile,
                edge,
                pinned != null && layout.getPosition(tile) == pinned.position(),
                keyboard);
    }

    /**
     * Computes the scroll offset that preserves this anchor's leading edge in {@code engine}.
     *
     * @param position resolved adapter position
     * @param engine measured pattern viewport engine
     * @param extent padded viewport extent along scroll axis
     * @param fallback fallback scroll offset if a pinned header stays fixed
     * @return target content scroll offset
     */
    public long offset(
            final int position,
            final PatternViewportEngine engine,
            final int extent,
            final long fallback) {
        if (mPinned) {
            final PatternPinnedHeader pin = engine.pinnedHeaderAt(fallback);
            if (pin != null
                    && pin.position() == position
                    && pin.placedStart(fallback) - fallback == mEdge) {
                return fallback;
            }
        }
        return engine.scrollForTile(position, mEdge, extent);
    }

    /**
     * Resolves this anchor's current adapter position in {@code adapter}.
     *
     * @param adapter active adapter
     * @param count current item count
     * @return clamped adapter position
     */
    public int resolve(final RecyclerView.Adapter<?> adapter, final int count) {
        int position =
                mHolder == null ? RecyclerView.NO_POSITION : mHolder.getAbsoluteAdapterPosition();
        if (position < 0 || position >= count) position = Math.min(mPosition, count - 1);
        if (mId != RecyclerView.NO_ID && adapter != null && adapter.hasStableIds()) {
            final int found = PatternSectionIndexCache.findItemId(adapter, count, position, mId);
            if (found != RecyclerView.NO_POSITION) return found;
        }
        return position;
    }

    /**
     * Restores keyboard focus to the captured control when appropriate after layout completes.
     *
     * @param host attached RecyclerView, or {@code null}
     * @param layout owning layout manager
     * @param viewport committed padded viewport bounds
     * @param ownedKeyboard {@code true} if {@code host} owned keyboard focus before layout
     * @param position resolved adapter position
     */
    public void restoreFocus(
            final RecyclerView host,
            final RecyclerView.LayoutManager layout,
            final Rect viewport,
            final boolean ownedKeyboard,
            final int position) {
        if (host != null
                && mKeyboard != null
                && (ownedKeyboard || host.hasFocus() || host.getRootView().findFocus() == null)) {
            final View target = mKeyboard.find(host, layout, viewport, position);
            if (target != null && !target.isFocused()) target.requestFocus();
        }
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
                final RecyclerView.LayoutManager layout,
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
