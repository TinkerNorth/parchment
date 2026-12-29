// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.ActionBar;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.LinearLayout;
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
    private int mReorderingPrint = NONE;
    private Button mMoveModeButton;
    private boolean mTvMode;
    @Nullable private TvAudioFeedback mAudio;
    @Nullable private TvControllerHintBar mHintBar;
    private int mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_archive_prints);
        mTvMode = TvMode.isTelevision(this);
        final ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            if (mTvMode) {
                actionBar.hide();
            } else {
                actionBar.setDisplayHomeAsUpEnabled(true);
            }
        }
        mAudio = mTvMode ? new TvAudioFeedback(this) : null;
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
            mReorderingPrint = state.getInt("reordering", NONE);
            if (mReorderingPrint != NONE && !mOrder.contains(mReorderingPrint)) {
                mReorderingPrint = NONE;
            }
        }
        final ListView<Prints> list = findViewById(R.id.parchment_view);
        list.setAdapter(mPrints);
        list.setOnItemGestureListener(mPrints);
        list.setItemAnimationsEnabled(mAnimate);
        findViewById(R.id.archive_undo).setOnClickListener(this);
        mMoveModeButton = findViewById(R.id.archive_move_mode);
        mMoveModeButton.setOnClickListener(this);
        if (mTvMode) {
            mMoveModeButton.setVisibility(View.VISIBLE);
            final LinearLayout root = findViewById(R.id.archive_root);
            final View header = findViewById(R.id.archive_header);
            final View result = findViewById(R.id.archive_result);
            clearMarginsForTvOverscan(header, true);
            clearMarginsForTvOverscan(list, false);
            clearMarginsForTvOverscan(result, false);
            TvMode.applyTopAndHorizontalOverscanPadding(header);
            TvMode.applyHorizontalOverscanPadding(list);
            TvMode.applyHorizontalOverscanPadding(result);
            if (mAudio != null) {
                mAudio.manageNavigationAudio(list);
            }
            mHintBar = TvControllerHintBar.attachIfTv(root, R.string.tv_hint_archive, mAudio);
        }
        updateMoveModeChrome();
        showUndo();
    }

    private static void clearMarginsForTvOverscan(final View view, final boolean clearTop) {
        if (view != null && view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            final ViewGroup.MarginLayoutParams lp =
                    (ViewGroup.MarginLayoutParams) view.getLayoutParams();
            lp.setMarginStart(0);
            lp.setMarginEnd(0);
            if (clearTop) {
                lp.topMargin = 0;
            }
            view.setLayoutParams(lp);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (mAudio != null) {
            mAudio.onStart();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mAudio != null) {
            mAudio.onResume();
        }
        if (mHintBar != null) {
            mHintBar.refreshSoundChip();
        }
    }

    @Override
    protected void onStop() {
        if (mAudio != null) {
            mAudio.onStop();
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (mAudio != null) {
            mAudio.release();
            mAudio = null;
        }
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(final Bundle state) {
        super.onSaveInstanceState(state);
        state.putIntegerArrayList("order", new ArrayList<>(mOrder));
        state.putInt("open", mOpen);
        state.putBoolean("animate", mAnimate);
        state.putInt("archived", mArchived);
        state.putInt("next", mNext);
        state.putInt("reordering", mReorderingPrint);
    }

    @Override
    public boolean dispatchKeyEvent(final KeyEvent event) {
        final int keyCode = event.getKeyCode();
        final int action = event.getAction();
        if (action == KeyEvent.ACTION_UP && mHandledKeyCode == keyCode) {
            mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;
            return true;
        }
        if (action == KeyEvent.ACTION_DOWN && event.hasNoModifiers()) {
            if (handleArchiveKeyDown(keyCode, event)) {
                mHandledKeyCode = keyCode;
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleArchiveKeyDown(final int keyCode, final KeyEvent event) {
        final boolean repeating = event.getRepeatCount() > 0;
        if (keyCode == KeyEvent.KEYCODE_M) {
            if (!mTvMode || TvMode.isEditingText(this)) {
                return false;
            }
            if (!repeating && mAudio != null) {
                final boolean on = mAudio.toggleUserEnabled();
                if (mHintBar != null) {
                    mHintBar.refreshSoundChip();
                }
                if (on) {
                    mAudio.playSelectChime();
                }
            }
            return true;
        }
        if (mReorderingPrint != NONE) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                moveReorderingPrint(-1);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                moveReorderingPrint(1);
                return true;
            }
            if (TvMode.isConfirmKey(keyCode)
                    || keyCode == KeyEvent.KEYCODE_BUTTON_Y
                    || keyCode == KeyEvent.KEYCODE_BACK
                    || keyCode == KeyEvent.KEYCODE_BUTTON_B) {
                if (!repeating) {
                    exitReorderMode();
                }
                return true;
            }
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_Y) {
            if (!repeating) {
                enterReorderModeForFocused();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_X) {
            if (!repeating) {
                final int pos = resolveFocusedRowPosition();
                if (pos >= 0 && pos < mOrder.size()) {
                    archive(pos);
                    if (mAudio != null) {
                        mAudio.playDeckNope();
                    }
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L1) {
            if (!repeating && mArchived != NONE) {
                undo();
                if (mAudio != null) {
                    mAudio.playDeckUndo();
                }
            }
            return true;
        }
        return false;
    }

    private int resolveFocusedRowPosition() {
        final ListView<?> list = findViewById(R.id.parchment_view);
        if (list == null || mOrder.isEmpty()) {
            return NONE;
        }
        final View focused = list.findFocus();
        if (focused != null && focused != list) {
            final int pos = list.getPositionForView(focused);
            if (pos >= 0 && pos < mOrder.size()) {
                return pos;
            }
        }
        final int first = list.getFirstVisiblePosition();
        return first >= 0 && first < mOrder.size() ? first : 0;
    }

    private void enterReorderModeForFocused() {
        if (mOrder.size() <= 1) {
            return;
        }
        final int position = resolveFocusedRowPosition();
        if (position < 0 || position >= mOrder.size()) {
            return;
        }
        mReorderingPrint = mOrder.get(position);
        mPrints.notifyItemRangeChanged(position, 1, null);
        updateMoveModeChrome();
        if (mAudio != null) {
            mAudio.playSelectChime();
        }
    }

    private void exitReorderMode() {
        final int previous = mReorderingPrint;
        mReorderingPrint = NONE;
        if (previous != NONE) {
            final int pos = mOrder.indexOf(previous);
            if (pos >= 0) {
                mPrints.notifyItemRangeChanged(pos, 1, null);
            }
        }
        updateMoveModeChrome();
        if (mAudio != null) {
            mAudio.playSelectChime();
        }
    }

    private void moveReorderingPrint(final int delta) {
        final int from = mOrder.indexOf(mReorderingPrint);
        if (from < 0) {
            exitReorderMode();
            return;
        }
        final int to = from + delta;
        if (to < 0 || to >= mOrder.size()) {
            return;
        }
        mPrints.onMove(from, to);
        ensureRowVisibleAndFocused(to);
        if (mAudio != null) {
            mAudio.playFocusTick();
        }
    }

    private void ensureRowVisibleAndFocused(final int position) {
        final ListView<?> list = findViewById(R.id.parchment_view);
        if (list == null) {
            return;
        }
        final View row = findChildAtPosition(list, position);
        final boolean fullyVisible =
                row != null
                        && (list.getHeight() <= 0
                                || (row.getTop() >= list.getPaddingTop()
                                        && row.getBottom()
                                                <= list.getHeight() - list.getPaddingBottom()));
        if (fullyVisible) {
            focusRow(row);
            return;
        }
        list.scrollToPosition(position);
        if (!focusRowAtPosition(position)) {
            list.post(new FocusRowRunnable(this, position));
        }
    }

    boolean focusRowAtPosition(final int position) {
        final ListView<?> list = findViewById(R.id.parchment_view);
        if (list == null) {
            return false;
        }
        final View row = findChildAtPosition(list, position);
        if (row == null) {
            return false;
        }
        focusRow(row);
        return true;
    }

    @Nullable
    private static View findChildAtPosition(final ListView<?> list, final int position) {
        final int count = list.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = list.getChildAt(index);
            if (list.getPositionForView(child) == position) {
                return child;
            }
        }
        return null;
    }

    private static void focusRow(final View row) {
        final View toggle = row.findViewById(R.id.archive_toggle);
        if (toggle != null) {
            toggle.requestFocus();
        } else {
            row.requestFocus();
        }
    }

    private void updateMoveModeChrome() {
        if (mMoveModeButton != null) {
            mMoveModeButton.setText(
                    mReorderingPrint == NONE
                            ? R.string.archive_move_mode
                            : R.string.archive_move_done);
        }
        final TextView instructions = findViewById(R.id.archive_instructions_view);
        if (instructions != null) {
            if (mReorderingPrint != NONE) {
                instructions.setText(
                        getString(R.string.archive_moving_status, mTitles[mReorderingPrint]));
            } else {
                instructions.setText(R.string.archive_instructions);
            }
        }
        if (mHintBar != null) {
            if (mReorderingPrint != NONE) {
                mHintBar.setHintText(
                        getString(R.string.tv_hint_archive_moving, mTitles[mReorderingPrint]));
            } else {
                mHintBar.setHintText(R.string.tv_hint_archive);
            }
        }
    }

    @Nullable
    TvAudioFeedback audioForTest() {
        return mAudio;
    }

    boolean isReorderingForTest() {
        return mReorderingPrint != NONE;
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
        if (control.getId() == R.id.archive_move_mode) {
            if (mReorderingPrint != NONE) {
                exitReorderMode();
            } else {
                enterReorderModeForFocused();
            }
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
        final boolean exitedReorder =
                mReorderingPrint != NONE && (mReorderingPrint == mArchived || mOrder.size() <= 1);
        if (exitedReorder) {
            mReorderingPrint = NONE;
        }
        mPrints.notifyItemRangeRemoved(position, 1);
        if (mOrder.size() == 1) mPrints.notifyItemRangeChanged(0, 1, null);
        if (exitedReorder) {
            updateMoveModeChrome();
        }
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
            final boolean moving = mReorderingPrint == print;
            row.setActivated(moving);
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

    private static final class FocusRowRunnable implements Runnable {
        private final ArchivePrintsActivity mActivity;
        private final int mPosition;

        private FocusRowRunnable(final ArchivePrintsActivity activity, final int position) {
            mActivity = activity;
            mPosition = position;
        }

        @Override
        public void run() {
            if (!mActivity.isFinishing() && !mActivity.isDestroyed()) {
                mActivity.focusRowAtPosition(mPosition);
            }
        }
    }
}
