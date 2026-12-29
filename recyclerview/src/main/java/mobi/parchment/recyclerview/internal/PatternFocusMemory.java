// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import android.graphics.Rect;
import android.os.Bundle;
import android.view.View;
import androidx.annotation.RestrictTo;
import androidx.recyclerview.widget.RecyclerView;

/**
 * Focused descendant memory state machine supporting TV/keyboard re-entry, adapter edits, and
 * instance-state restoration without sharing mutable scratch {@link Rect}s.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternFocusMemory {
    private static final String FOCUSED_POSITION = "focusedPosition";
    private static final String FOCUSED_ID = "focusedId";
    private static final String FOCUSED_DESCENDANT_ID = "focusedDescendantId";
    private static final String FOCUSED_IS_ROW = "focusedIsRow";

    /** Predicate checking whether an adapter position is currently visible in the viewport. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface VisibilityCheck {
        /**
         * Returns whether {@code position} intersects the committed viewport.
         *
         * @param position adapter item position
         * @return {@code true} if visible
         */
        boolean isPositionVisible(int position);
    }

    private int mPosition = RecyclerView.NO_POSITION;
    private long mId = RecyclerView.NO_ID;
    private int mDescendantId = View.NO_ID;
    private boolean mIsRow;
    private boolean mRestorePending;

    /** Creates an empty focus-memory state machine. */
    public PatternFocusMemory() {}

    /**
     * Records a focused item and optional descendant view ID.
     *
     * @param position adapter position of the focused item
     * @param itemId stable item ID, or {@link RecyclerView#NO_ID}
     * @param descendantId focused descendant view ID, or {@link View#NO_ID} when the row itself is
     *     focused
     * @param isRow {@code true} when the item root view itself holds focus
     */
    public void remember(
            final int position, final long itemId, final int descendantId, final boolean isRow) {
        if (position == RecyclerView.NO_POSITION) return;
        mPosition = position;
        mId = itemId;
        mIsRow = isRow;
        mDescendantId = isRow ? View.NO_ID : descendantId;
    }

    /**
     * Captures focus memory from a live {@link RecyclerView} child and focused descendant.
     *
     * @param parent host RecyclerView
     * @param layout layout manager resolving item position
     * @param child direct item root child view
     * @param focused focused view inside {@code child}
     */
    public void rememberChild(
            final RecyclerView parent,
            final RecyclerView.LayoutManager layout,
            final View child,
            final View focused) {
        if (parent == null || child == null || focused == null) return;
        final int position = layout.getPosition(child);
        if (position == RecyclerView.NO_POSITION) return;
        final RecyclerView.ViewHolder holder = parent.getChildViewHolder(child);
        final long id = holder != null ? holder.getItemId() : RecyclerView.NO_ID;
        final boolean isRow = focused == child;
        remember(position, id, isRow ? View.NO_ID : focused.getId(), isRow);
    }

    /** Clears all remembered focus coordinates, IDs, and pending restoration state. */
    public void clear() {
        mPosition = RecyclerView.NO_POSITION;
        mId = RecyclerView.NO_ID;
        mDescendantId = View.NO_ID;
        mIsRow = false;
        mRestorePending = false;
    }

    /**
     * Returns whether a remembered position or stable ID is recorded.
     *
     * @return {@code true} when focus memory is populated
     */
    public boolean hasMemory() {
        return mId != RecyclerView.NO_ID || mPosition != RecyclerView.NO_POSITION;
    }

    /**
     * Returns the last remembered adapter position, or {@link RecyclerView#NO_POSITION}.
     *
     * @return remembered adapter position
     */
    public int position() {
        return mPosition;
    }

    /**
     * Returns the last remembered stable item ID, or {@link RecyclerView#NO_ID}.
     *
     * @return remembered stable ID
     */
    public long id() {
        return mId;
    }

    /**
     * Returns the last remembered descendant view ID, or {@link View#NO_ID}.
     *
     * @return remembered descendant ID
     */
    public int descendantId() {
        return mDescendantId;
    }

    /**
     * Returns whether the remembered focus target was the item root itself.
     *
     * @return {@code true} when the item root held focus
     */
    public boolean isRow() {
        return mIsRow;
    }

    /**
     * Returns whether post-restore focus restoration is still pending.
     *
     * @return {@code true} if focus restore is pending
     */
    public boolean isRestorePending() {
        return mRestorePending;
    }

    /**
     * Updates the pending post-restore focus flag.
     *
     * @param pending {@code true} to mark focus restore pending
     */
    public void setRestorePending(final boolean pending) {
        mRestorePending = pending;
    }

    /**
     * Shifts remembered position forward when items are inserted at or before it.
     *
     * @param position insertion index
     * @param count number of inserted items
     */
    public void onItemsAdded(final int position, final int count) {
        if (mPosition != RecyclerView.NO_POSITION && position <= mPosition) {
            mPosition += count;
        }
    }

    /**
     * Updates or clears remembered focus when items are removed. Removing the remembered item
     * clears both position and stable ID so stale identities never hijack focus later.
     *
     * @param position first removed index
     * @param count number of removed items
     */
    public void onItemsRemoved(final int position, final int count) {
        if (mPosition == RecyclerView.NO_POSITION) return;
        if (mPosition >= position && mPosition < position + count) {
            clear();
        } else if (mPosition >= position + count) {
            mPosition -= count;
        }
    }

    /**
     * Remaps remembered position across a contiguous item move.
     *
     * @param from source start index
     * @param to destination start index
     * @param count number of moved items
     */
    public void onItemsMoved(final int from, final int to, final int count) {
        if (mPosition == RecyclerView.NO_POSITION) return;
        if (mPosition >= from && mPosition - from < count) {
            mPosition = to + (mPosition - from);
        } else {
            if (mPosition >= from + count) mPosition -= count;
            if (mPosition >= to) mPosition += count;
        }
    }

    /**
     * Drops a stale positional index after a full dataset refresh when a stable ID is available so
     * focus resolves by stable identity instead of an outdated ordinal.
     */
    public void onItemsChanged() {
        if (mId != RecyclerView.NO_ID) {
            mPosition = RecyclerView.NO_POSITION;
        }
    }

    /**
     * Writes remembered (or live) focus state into {@code state}.
     *
     * @param state destination bundle
     * @param host currently attached RecyclerView, or {@code null}
     * @param layout owning layout manager
     */
    public void saveTo(
            final Bundle state, final RecyclerView host, final RecyclerView.LayoutManager layout) {
        int focusedPosition = mPosition;
        long focusedId = mId;
        int focusedDescendantId = mDescendantId;
        boolean focusedIsRow = mIsRow;
        if (host != null) {
            final View liveFocus = host.findFocus();
            final View liveRow =
                    liveFocus != null ? layout.findContainingItemView(liveFocus) : null;
            if (liveRow != null) {
                final int livePos = layout.getPosition(liveRow);
                if (livePos != RecyclerView.NO_POSITION) {
                    focusedPosition = livePos;
                    final RecyclerView.ViewHolder holder = host.getChildViewHolder(liveRow);
                    focusedId = holder != null ? holder.getItemId() : RecyclerView.NO_ID;
                    focusedIsRow = liveFocus == liveRow;
                    focusedDescendantId = focusedIsRow ? View.NO_ID : liveFocus.getId();
                }
            }
        }
        if (focusedPosition != RecyclerView.NO_POSITION || focusedId != RecyclerView.NO_ID) {
            state.putInt(FOCUSED_POSITION, focusedPosition);
            state.putLong(FOCUSED_ID, focusedId);
            state.putInt(FOCUSED_DESCENDANT_ID, focusedDescendantId);
            state.putBoolean(FOCUSED_IS_ROW, focusedIsRow);
        }
    }

    /**
     * Restores remembered focus fields from {@code state}.
     *
     * @param state saved instance bundle
     * @param hasPendingJump {@code true} when an explicit jump suppresses automatic focus restore
     */
    public void restoreFrom(final Bundle state, final boolean hasPendingJump) {
        mPosition = state.getInt(FOCUSED_POSITION, RecyclerView.NO_POSITION);
        mId = state.getLong(FOCUSED_ID, RecyclerView.NO_ID);
        mDescendantId = state.getInt(FOCUSED_DESCENDANT_ID, View.NO_ID);
        mIsRow = state.getBoolean(FOCUSED_IS_ROW, false);
        mRestorePending = !hasPendingJump && hasMemory();
    }

    /**
     * Resolves the remembered focus target currently attached to {@code host}, or {@code null}.
     *
     * @param host attached RecyclerView
     * @param adapter current adapter, or {@code null}
     * @param layout owning layout manager
     * @param itemCount current item count
     * @param visibility visible-position predicate
     * @param laidOutViewport committed viewport rectangle when viewport intersection is required,
     *     or {@code null}
     * @return focusable target view, or {@code null}
     */
    public View findTarget(
            final RecyclerView host,
            final RecyclerView.Adapter<?> adapter,
            final RecyclerView.LayoutManager layout,
            final int itemCount,
            final VisibilityCheck visibility,
            final Rect laidOutViewport) {
        if (host == null || itemCount <= 0) return null;
        View row = null;
        if (mId != RecyclerView.NO_ID && adapter != null && adapter.hasStableIds()) {
            final RecyclerView.ViewHolder holder = host.findViewHolderForItemId(mId);
            if (holder != null) row = holder.itemView;
        }
        if (row == null && mPosition >= 0 && mPosition < itemCount) {
            row = layout.findViewByPosition(mPosition);
        }
        if (row == null) return null;
        final int position = layout.getPosition(row);
        if (!visibility.isPositionVisible(position)) return null;
        final View target;
        if (mIsRow) {
            target = row;
        } else if (mDescendantId != View.NO_ID) {
            target = row.findViewById(mDescendantId);
        } else {
            target = row;
        }
        if (target == null || target.getVisibility() != View.VISIBLE) return null;
        if (laidOutViewport != null && !laidOutViewport.isEmpty()) {
            final Rect bounds = new Rect(0, 0, target.getWidth(), target.getHeight());
            host.offsetDescendantRectToMyCoords(target, bounds);
            if (!Rect.intersects(bounds, laidOutViewport)) return null;
        }
        return target;
    }
}
