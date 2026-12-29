// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.TextView;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import mobi.parchment.generated.ArchivePrintRowFactory;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.OnItemGestureListener;
import mobi.parchment.widget.adapterview.TypedViewFactory;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class ArchivePrintsActivity extends Activity implements View.OnClickListener {
    private static final int NONE = -1;
    private final ArrayList<Integer> mOrder = new ArrayList<>();
    private final Prints mPrints =
            new Prints(R.layout.archive_print_row, ArchivePrintRowFactory.INSTANCE);
    private String[] mTitles;
    private Drawable mInsertionLine;
    private int mOpen = NONE;
    private boolean mAnimate;
    private int mArchived = NONE;
    private int mNext = NONE;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_archive_prints);
        getActionBar().setDisplayHomeAsUpEnabled(true);
        mInsertionLine = getDrawable(R.drawable.archive_insertion);
        mTitles = getResources().getStringArray(R.array.atlas_details);
        if (state == null) {
            for (int print = 0; print < mTitles.length; print++) mOrder.add(print);
        } else {
            final ArrayList<Integer> savedOrder = state.getIntegerArrayList("order");
            if (savedOrder != null) {
                mOrder.addAll(savedOrder);
            } else {
                for (int print = 0; print < mTitles.length; print++) mOrder.add(print);
            }
            mAnimate = state.getBoolean("animate");
            mOpen = state.getInt("open", NONE);
            mArchived = state.getInt("archived", NONE);
            mNext = state.getInt("next", NONE);
        }
        final ListView<Prints> list = findViewById(R.id.parchment_view);
        list.setAdapter(mPrints);
        list.setOnItemGestureListener(mPrints);
        list.setItemAnimationsEnabled(mAnimate);
        findViewById(R.id.archive_undo).setOnClickListener(this);
        showUndo();
    }

    @Override
    protected void onSaveInstanceState(final Bundle state) {
        super.onSaveInstanceState(state);
        state.putIntegerArrayList("order", new ArrayList<>(mOrder));
        state.putInt("open", mOpen);
        state.putBoolean("animate", mAnimate);
        state.putInt("archived", mArchived);
        state.putInt("next", mNext);
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        getMenuInflater().inflate(R.menu.archive, menu);
        showAnimationAction(menu.findItem(R.id.archive_animate));
        return true;
    }

    private void showAnimationAction(final MenuItem item) {
        item.setTitle(mAnimate ? R.string.archive_no_animations : R.string.archive_animate);
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (item.getItemId() == R.id.archive_animate) {
            mAnimate = !mAnimate;
            this.<ListView<?>>findViewById(R.id.parchment_view).setItemAnimationsEnabled(mAnimate);
            showAnimationAction(item);
            return true;
        }
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    @Override
    public void onClick(final View control) {
        if (control.getId() == R.id.archive_undo) {
            undo();
            return;
        }
        final int print = (Integer) control.getTag();
        final int position = mOrder.indexOf(print);
        if (position < 0) return;
        if (control.getId() == R.id.archive_confirm) archive(position);
        else toggle(print);
    }

    private void toggle(final int print) {
        final int previous = mOpen;
        mOpen = mOpen == print ? NONE : print;
        if (previous != NONE) {
            final int previousIndex = mOrder.indexOf(previous);
            if (previousIndex >= 0) {
                mPrints.notifyItemRangeChanged(previousIndex, 1, null);
            }
        }
        if (mOpen != NONE) {
            final int openIndex = mOrder.indexOf(mOpen);
            if (openIndex >= 0) {
                mPrints.notifyItemRangeChanged(openIndex, 1, null);
            }
        }
        // Changing the available buttons also changes the custom actions on their parent row.
        final View list = findViewById(R.id.parchment_view);
        list.getParent()
                .notifySubtreeAccessibilityStateChanged(
                        list, list, AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE);
    }

    private boolean isRtl() {
        final View list = findViewById(R.id.parchment_view);
        if (list != null) {
            return list.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        }
        return getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    }

    private void archive(final int position) {
        mArchived = mOrder.remove(position);
        mNext = position < mOrder.size() ? mOrder.get(position) : NONE;
        mOpen = NONE;
        mPrints.notifyItemRangeRemoved(position, 1);
        if (mOrder.size() == 1) mPrints.notifyItemRangeChanged(0, 1, null);
        showUndo();
    }

    private void undo() {
        if (mArchived == NONE) return;
        final int next = mOrder.indexOf(mNext);
        final int position = next < 0 ? mOrder.size() : next;
        mOrder.add(position, mArchived);
        mArchived = NONE;
        mNext = NONE;
        mPrints.notifyItemRangeInserted(position, 1);
        if (mOrder.size() == 2) mPrints.notifyItemRangeChanged(1 - position, 1, null);
        showUndo();
    }

    private void showUndo() {
        final boolean available = mArchived != NONE;
        findViewById(R.id.archive_result).setVisibility(available ? View.VISIBLE : View.GONE);
        if (available) {
            this.<TextView>findViewById(R.id.archive_status)
                    .setText(getString(R.string.archive_status, mTitles[mArchived]));
        }
    }

    private final class Prints extends IncrementalAdapter implements OnItemGestureListener {
        private final int mLayout;
        @Nullable private final TypedViewFactory mViewFactory;

        Prints(final int layout, @Nullable final TypedViewFactory viewFactory) {
            mLayout = layout;
            mViewFactory = viewFactory;
        }

        @Override
        public int getCount() {
            return mOrder.size();
        }

        @Override
        public Integer getItem(final int position) {
            return mOrder.get(position);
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
            } else if (mViewFactory != null) {
                row = mViewFactory.createView(parent.getContext(), parent, 0);
            } else {
                row = LayoutInflater.from(parent.getContext()).inflate(mLayout, parent, false);
            }
            final int print = getItem(position);
            final boolean open = mOpen == print;
            row.findViewById(R.id.archive_grip)
                    .setVisibility(showsGrip(position) ? View.VISIBLE : View.GONE);
            row.<TextView>findViewById(R.id.archive_print_title).setText(mTitles[print]);
            final Button toggle = row.findViewById(R.id.archive_toggle);
            toggle.setText(open ? R.string.archive_cancel : R.string.archive_actions);
            toggle.setContentDescription(
                    getString(
                            open ? R.string.archive_hide_named : R.string.archive_show_named,
                            mTitles[print]));
            toggle.setOnClickListener(ArchivePrintsActivity.this);
            toggle.setTag(print);
            final Button archive = row.findViewById(R.id.archive_confirm);
            archive.setVisibility(open ? View.VISIBLE : View.GONE);
            archive.setContentDescription(
                    getString(R.string.archive_confirm_named, mTitles[print]));
            archive.setOnClickListener(ArchivePrintsActivity.this);
            archive.setTag(print);
            return row;
        }

        @Override
        public boolean canDrag(final int position) {
            final int count = getCount();
            return count > 1 && position >= 0 && position < count;
        }

        private boolean showsGrip(final int position) {
            return canDrag(position) && mOpen != getItem(position);
        }

        @Override
        public View getDragHandle(final View row, final int position) {
            return showsGrip(position) ? row.findViewById(R.id.archive_grip) : null;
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

        private int openSwipeDirection() {
            return isRtl() ? View.FOCUS_RIGHT : View.FOCUS_LEFT;
        }

        private int closeSwipeDirection() {
            return isRtl() ? View.FOCUS_LEFT : View.FOCUS_RIGHT;
        }

        @Override
        public boolean canSwipe(final int position, final int direction) {
            if (position < 0 || position >= mOrder.size()) return false;
            final boolean open = mOpen == getItem(position);
            return direction == (open ? closeSwipeDirection() : openSwipeDirection());
        }

        @Override
        public CharSequence getSwipeActionLabel(final int position, final int direction) {
            final int print = getItem(position);
            return getString(
                    direction == openSwipeDirection()
                            ? R.string.archive_show_named
                            : R.string.archive_hide_named,
                    mTitles[print]);
        }

        @Override
        public boolean onSwipe(final int position, final int direction) {
            toggle(getItem(position));
            return true;
        }

        @Override
        public boolean onMove(final int from, final int to) {
            final ListView<?> list = findViewById(R.id.parchment_view);
            final View first = list.getChildAt(0);
            final int anchor = first == null ? NONE : list.getPositionForView(first);
            final int top = first == null ? 0 : first.getTop() - list.getPaddingTop();
            mOrder.add(to, mOrder.remove(from));
            notifyItemRangeMoved(from, to, 1);
            if (anchor >= Math.min(from, to) && anchor <= Math.max(from, to)) {
                list.scrollToPositionWithOffset(anchor, top);
            }
            return true;
        }
    }
}
