// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.TextView;
import androidx.annotation.Nullable;
import mobi.parchment.domain.archive.ArchiveOrderState;
import mobi.parchment.generated.ArchivePrintRowFactory;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.archive.ArchivePrintsAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class ArchivePrintsActivity extends BaseSampleActivity
        implements ArchivePrintsAdapter.Actions {
    private static final int NONE = ArchiveOrderState.NONE;
    private ArchiveOrderState mOrder;
    private ArchivePrintsAdapter mPrints;
    private FocusMovingPrint mMoveFocus;
    private String[] mTitles;
    private boolean mAnimate;
    private Button mMoveModeButton;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_archive_prints);
        final boolean tvMode = isTv();
        mTitles = getResources().getStringArray(R.array.atlas_details);
        mOrder = new ArchiveOrderState(mTitles.length);
        if (state != null) {
            mAnimate = state.getBoolean("animate");
            mOrder.restore(
                    state.getIntegerArrayList("order"),
                    state.getInt("open", NONE),
                    state.getInt("archived", NONE),
                    state.getInt("next", NONE),
                    state.getInt("reordering", NONE));
        }
        final ListView<ArchivePrintsAdapter> list = findViewById(R.id.parchment_view);
        mMoveFocus = new FocusMovingPrint(list);
        final Drawable line = getDrawable(R.drawable.archive_insertion);
        mPrints =
                new ArchivePrintsAdapter(
                        list, mOrder, mTitles, line, this, ArchivePrintRowFactory.INSTANCE);
        list.setAdapter(mPrints);
        list.setOnItemGestureListener(mPrints);
        list.setItemAnimationsEnabled(mAnimate);
        findViewById(R.id.archive_undo).setOnClickListener(this);
        mMoveModeButton = findViewById(R.id.archive_move_mode);
        mMoveModeButton.setOnClickListener(this);
        if (tvMode) {
            mMoveModeButton.setVisibility(View.VISIBLE);
            TvMode.applyHorizontalOverscanPadding(findViewById(R.id.archive_header));
            TvMode.applyHorizontalOverscanPadding(list);
            TvMode.applyHorizontalOverscanPadding(findViewById(R.id.archive_result));
        }
        updateMoveModeChrome();
        showUndo();
    }

    @Override
    protected void onStop() {
        mMoveFocus.cancel();
        super.onStop();
    }

    @Override
    protected void onSaveInstanceState(final Bundle state) {
        super.onSaveInstanceState(state);
        state.putIntegerArrayList("order", mOrder.snapshot());
        state.putInt("open", mOrder.open());
        state.putBoolean("animate", mAnimate);
        state.putInt("archived", mOrder.archived());
        state.putInt("next", mOrder.next());
        state.putInt("reordering", mOrder.moving());
    }

    @Override
    protected boolean onSampleKeyDown(final int keyCode, final KeyEvent event) {
        final boolean repeating = event.getRepeatCount() > 0;
        if (mOrder.moving() != NONE) {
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
                final int pos = resolveFocusedRowPosition(false);
                if (pos >= 0 && pos < mOrder.size()) {
                    archive(pos);
                    if (tvAudio() != null) {
                        tvAudio().playDeckNope();
                    }
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L1) {
            if (!repeating && mOrder.archived() != NONE) {
                undo();
                if (tvAudio() != null) {
                    tvAudio().playDeckUndo();
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_TAB) {
            mMoveFocus.cancel();
        }
        return false;
    }

    private int resolveFocusedRowPosition(final boolean allowFirstVisible) {
        final ListView<?> list = findViewById(R.id.parchment_view);
        if (list == null || mOrder.size() == 0) {
            return NONE;
        }
        final View focused = list.findFocus();
        if (focused != null && focused != list) {
            final int pos = list.getPositionForView(focused);
            if (pos >= 0 && pos < mOrder.size()) {
                return pos;
            }
        }
        // A subsequent row choice takes precedence over the pending focus transfer.
        final int pending = mMoveFocus.mPendingPrint;
        if (pending != NONE) {
            return mOrder.indexOf(pending);
        }
        if (!allowFirstVisible) return NONE;
        final int first = list.getFirstVisiblePosition();
        return first >= 0 && first < mOrder.size() ? first : 0;
    }

    private void enterReorderModeForFocused() {
        if (mOrder.size() <= 1) {
            return;
        }
        final int position = resolveFocusedRowPosition(true);
        if (position < 0 || position >= mOrder.size()) {
            return;
        }
        mOrder.startMoving(position);
        mPrints.notifyItemRangeChanged(position, 1, null);
        updateMoveModeChrome();
        if (tvAudio() != null) {
            tvAudio().playSelectChime();
        }
    }

    private void exitReorderMode() {
        final int previous = mOrder.moving();
        mOrder.finishMoving();
        if (previous != NONE) {
            final int pos = mOrder.indexOf(previous);
            if (pos >= 0) {
                mPrints.notifyItemRangeChanged(pos, 1, null);
            }
        }
        updateMoveModeChrome();
        if (tvAudio() != null) {
            tvAudio().playSelectChime();
        }
    }

    private void moveReorderingPrint(final int delta) {
        final int from = mOrder.indexOf(mOrder.moving());
        if (from < 0) {
            exitReorderMode();
            return;
        }
        final int to = from + delta;
        if (to < 0 || to >= mOrder.size()) {
            return;
        }
        mPrints.onMove(from, to);
        final ListView<?> list = findViewById(R.id.parchment_view);
        list.scrollToPosition(to);
        mMoveFocus.schedule(mOrder.moving());
        if (tvAudio() != null) {
            tvAudio().playFocusTick();
        }
    }

    private static final class FocusMovingPrint
            implements ViewTreeObserver.OnPreDrawListener,
                    ViewTreeObserver.OnGlobalFocusChangeListener,
                    View.OnAttachStateChangeListener {
        private final ListView<?> mList;
        private int mPendingPrint = NONE;
        @Nullable private ViewTreeObserver mObserver;

        private FocusMovingPrint(final ListView<?> list) {
            mList = list;
        }

        private void schedule(final int print) {
            if (!mList.isAttachedToWindow()) return;
            if (mObserver == null) {
                // Row removal may already have left focus on Move. Watch only later choices,
                // including a trip to Sound and back to Move before the next draw.
                mObserver = mList.getViewTreeObserver();
                mObserver.addOnGlobalFocusChangeListener(this);
                mObserver.addOnPreDrawListener(this);
                mList.addOnAttachStateChangeListener(this);
            }
            mPendingPrint = print;
        }

        @Override
        public void onGlobalFocusChanged(
                @Nullable final View oldFocus, @Nullable final View newFocus) {
            if (newFocus != null && !mList.hasFocus()) cancel();
        }

        @Override
        public void onViewAttachedToWindow(final View view) {}

        @Override
        public void onViewDetachedFromWindow(final View view) {
            cancel();
        }

        private void cancel() {
            if (mObserver == null) return;
            if (mObserver.isAlive()) {
                mObserver.removeOnGlobalFocusChangeListener(this);
                mObserver.removeOnPreDrawListener(this);
            }
            mList.removeOnAttachStateChangeListener(this);
            mObserver = null;
            mPendingPrint = NONE;
        }

        @Override
        public boolean onPreDraw() {
            final int moving = mPendingPrint;
            cancel();
            if (moving != NONE) focusPrint(moving);
            return true;
        }

        private void focusPrint(final int moving) {
            final View focused = mList.findFocus();
            if (focused != null && focused != mList && mList.getPositionForView(focused) >= 0) {
                return;
            }
            final int count = mList.getChildCount();
            for (int index = 0; index < count; index++) {
                final View row = mList.getChildAt(index);
                final View toggle = row.findViewById(R.id.archive_toggle);
                if (Integer.valueOf(moving).equals(toggle.getTag())) {
                    toggle.requestFocus();
                    return;
                }
            }
        }
    }

    private void updateMoveModeChrome() {
        if (mMoveModeButton != null) {
            mMoveModeButton.setText(
                    mOrder.moving() == NONE
                            ? R.string.archive_move_mode
                            : R.string.archive_move_done);
        }
        final TextView instructions = findViewById(R.id.archive_instructions_view);
        if (instructions != null) {
            if (mOrder.moving() != NONE) {
                instructions.setText(
                        getString(R.string.archive_moving_status, mTitles[mOrder.moving()]));
            } else {
                instructions.setText(R.string.archive_instructions);
            }
        }
        if (isTv()) {
            if (mOrder.moving() != NONE) {
                setTvHint(getString(R.string.tv_hint_archive_moving, mTitles[mOrder.moving()]));
            } else {
                setTvHint(R.string.tv_hint_archive);
            }
        }
    }

    boolean isReorderingForTest() {
        return mOrder.moving() != NONE;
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
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onClick(final View control) {
        mMoveFocus.cancel();
        if (control.getId() == R.id.archive_undo) {
            undo();
            return;
        }
        if (control.getId() == R.id.archive_move_mode) {
            if (mOrder.moving() != NONE) {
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

    @Override
    public void toggle(final int print) {
        final int previous = mOrder.open();
        mOrder.toggle(print);
        if (previous != NONE) {
            final int previousIndex = mOrder.indexOf(previous);
            if (previousIndex >= 0) {
                mPrints.notifyItemRangeChanged(previousIndex, 1, null);
            }
        }
        if (mOrder.open() != NONE) {
            final int openIndex = mOrder.indexOf(mOrder.open());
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

    private void archive(final int position) {
        mMoveFocus.cancel();
        mOrder.archive(position);
        updateMoveModeChrome();
        mPrints.notifyItemRangeRemoved(position, 1);
        if (mOrder.size() == 1) mPrints.notifyItemRangeChanged(0, 1, null);
        showUndo();
    }

    private void undo() {
        final int position = mOrder.undo();
        if (position == NONE) return;
        mPrints.notifyItemRangeInserted(position, 1);
        if (mOrder.size() == 2) mPrints.notifyItemRangeChanged(1 - position, 1, null);
        showUndo();
    }

    private void showUndo() {
        final boolean available = mOrder.archived() != NONE;
        findViewById(R.id.archive_result).setVisibility(available ? View.VISIBLE : View.GONE);
        if (available) {
            this.<TextView>findViewById(R.id.archive_status)
                    .setText(getString(R.string.archive_status, mTitles[mOrder.archived()]));
        }
    }
}
