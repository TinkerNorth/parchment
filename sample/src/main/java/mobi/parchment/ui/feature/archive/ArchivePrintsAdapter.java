// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.archive;

import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import androidx.annotation.Nullable;
import mobi.parchment.domain.archive.ArchiveOrderState;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.OnItemGestureListener;
import mobi.parchment.widget.adapterview.TypedViewFactory;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class ArchivePrintsAdapter extends IncrementalAdapter
        implements OnItemGestureListener {
    public interface Actions extends View.OnClickListener {
        void toggle(int print);
    }

    private final ListView<?> mList;
    private final ArchiveOrderState mOrder;
    private final String[] mTitles;
    private final Drawable mInsertionLine;
    private final Actions mActions;
    @Nullable private final TypedViewFactory mFactory;

    public ArchivePrintsAdapter(
            final ListView<?> list,
            final ArchiveOrderState order,
            final String[] titles,
            final Drawable insertionLine,
            final Actions actions,
            @Nullable final TypedViewFactory factory) {
        mFactory = factory;
        mList = list;
        mOrder = order;
        mTitles = titles;
        mInsertionLine = insertionLine;
        mActions = actions;
    }

    @Override
    public int getCount() {
        return mOrder.size();
    }

    @Override
    public Integer getItem(final int position) {
        return mOrder.printAt(position);
    }

    @Override
    public long getItemId(final int position) {
        return getItem(position);
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public View getView(final int position, final View convert, final ViewGroup parent) {
        final View row;
        if (convert != null) {
            row = convert;
        } else if (mFactory != null) {
            row = mFactory.createView(parent.getContext(), parent, 0);
        } else {
            row =
                    LayoutInflater.from(parent.getContext())
                            .inflate(R.layout.archive_print_row, parent, false);
        }
        final ArchiveRowHolder holder = ArchiveRowHolder.from(row);
        final int print = getItem(position);
        final boolean open = mOrder.open() == print;
        final boolean moving = mOrder.moving() == print;
        row.setActivated(moving);
        holder.mGrip.setVisibility(showsGrip(position) ? View.VISIBLE : View.GONE);
        holder.mTitle.setText(mTitles[print]);
        final Button toggle = holder.mToggle;
        toggle.setText(open ? R.string.archive_cancel : R.string.archive_actions);
        toggle.setContentDescription(
                mList.getResources()
                        .getString(
                                open ? R.string.archive_hide_named : R.string.archive_show_named,
                                mTitles[print]));
        toggle.setOnClickListener(mActions);
        toggle.setTag(print);
        final Button archive = holder.mArchive;
        archive.setVisibility(open ? View.VISIBLE : View.GONE);
        archive.setContentDescription(
                mList.getResources().getString(R.string.archive_confirm_named, mTitles[print]));
        archive.setOnClickListener(mActions);
        archive.setTag(print);
        return row;
    }

    @Override
    public boolean canDrag(final int position) {
        final int count = getCount();
        return count > 1 && position >= 0 && position < count;
    }

    private boolean showsGrip(final int position) {
        return canDrag(position) && mOrder.open() != getItem(position);
    }

    @Override
    public View getDragHandle(final View row, final int position) {
        return showsGrip(position) ? ArchiveRowHolder.from(row).mGrip : null;
    }

    @Override
    public void onDrawDropTarget(
            final Canvas canvas, final View target, final int from, final int to) {
        final int height = mInsertionLine.getIntrinsicHeight();
        final int top = to < from ? 0 : target.getHeight() - height;
        final int left = target.getPaddingLeft() + height;
        mInsertionLine.setBounds(
                left, top, left + mInsertionLine.getIntrinsicWidth(), top + height);
        mInsertionLine.draw(canvas);
    }

    private boolean isRtl() {
        return mList.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    }

    private int openSwipeDirection() {
        return isRtl() ? View.FOCUS_RIGHT : View.FOCUS_LEFT;
    }

    private int closeSwipeDirection() {
        return isRtl() ? View.FOCUS_LEFT : View.FOCUS_RIGHT;
    }

    @Override
    public boolean canSwipe(final int position, final int direction) {
        if (position < 0 || position >= mOrder.size()) return false;
        final boolean open = mOrder.open() == getItem(position);
        return direction == (open ? closeSwipeDirection() : openSwipeDirection());
    }

    @Override
    public CharSequence getSwipeActionLabel(final int position, final int direction) {
        final int print = getItem(position);
        return mList.getResources()
                .getString(
                        direction == openSwipeDirection()
                                ? R.string.archive_show_named
                                : R.string.archive_hide_named,
                        mTitles[print]);
    }

    @Override
    public boolean onSwipe(final int position, final int direction) {
        mActions.toggle(getItem(position));
        return true;
    }

    @Override
    public boolean onMove(final int from, final int to) {
        final View first = mList.getChildAt(0);
        final int anchor = first == null ? ArchiveOrderState.NONE : mList.getPositionForView(first);
        final int top = first == null ? 0 : first.getTop() - mList.getPaddingTop();
        mOrder.move(from, to);
        notifyItemRangeMoved(from, to, 1);
        if (anchor >= Math.min(from, to) && anchor <= Math.max(from, to)) {
            mList.scrollToPositionWithOffset(anchor, top);
        }
        return true;
    }

    private static final class ArchiveRowHolder {
        private final View mGrip;
        private final TextView mTitle;
        private final Button mToggle;
        private final Button mArchive;

        private ArchiveRowHolder(final View row) {
            mGrip = row.findViewById(R.id.archive_grip);
            mTitle = row.findViewById(R.id.archive_print_title);
            mToggle = row.findViewById(R.id.archive_toggle);
            mArchive = row.findViewById(R.id.archive_confirm);
        }

        private static ArchiveRowHolder from(final View row) {
            final Object tag = row.getTag();
            if (tag instanceof ArchiveRowHolder) {
                return (ArchiveRowHolder) tag;
            }
            final ArchiveRowHolder holder = new ArchiveRowHolder(row);
            row.setTag(holder);
            return holder;
        }
    }
}
