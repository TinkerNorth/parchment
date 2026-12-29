// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Build;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.widget.Adapter;
import android.widget.AdapterView;
import android.widget.ListAdapter;
import androidx.annotation.RequiresApi;

/**
 * Routes keyboard, D-pad, gamepad, generic-motion, accessibility scroll actions, and item click /
 * long-click / selection dispatch for {@link AbstractAdapterView}.
 */
final class CollectionInputRouter {
    private static final long DPAD_REPEAT_MIN_INTERVAL_MS = 90L;

    private final AbstractAdapterView<?, ?> mHost;
    private int mConfirmKeyCode = KeyEvent.KEYCODE_UNKNOWN;
    private boolean mConfirmLongPressed;
    private View mConfirmTargetRow;
    private long mLastNavRepeatEventTimeMs = -1L;
    private int mLastNavRepeatKeyCode = KeyEvent.KEYCODE_UNKNOWN;

    CollectionInputRouter(final AbstractAdapterView<?, ?> host) {
        mHost = host;
    }

    boolean dispatchKeyEvent(final KeyEvent event) {
        if (mHost.mPassive) return false;
        final int keyCode = event.getKeyCode();
        final int action = event.getAction();
        if (action == KeyEvent.ACTION_UP && keyCode == mLastNavRepeatKeyCode) {
            resetNavRepeatState();
        }
        final ItemGestures gestures = mHost.itemGestures();
        final CollectionNavigation navigation = mHost.navigation();
        if (gestures != null && gestures.key(event, navigation)) return true;
        final DragRangeSelectController dragSelect = mHost.getDragRangeSelectController();
        if (dragSelect != null && dragSelect.onHostKeyEvent(event, navigation)) return true;
        final CardDeckTouchController cardDeck = mHost.cardDeckController();
        if (cardDeck != null && cardDeck.onHostKeyEvent(event)) return true;
        final CheckedItems checked = mHost.getCheckedItems();
        if (checked != null && checked.key(event, navigation)) return true;
        if (keyCode == KeyEvent.KEYCODE_TAB
                && action == KeyEvent.ACTION_DOWN
                && (event.hasNoModifiers() || event.hasModifiers(KeyEvent.META_SHIFT_ON))
                && mHost.sceneLayout().supportsTabFocusNavigation()
                && mHost.hasFocus()
                && mHost.focusCoordinator().canRevealTab()) {
            return mHost.focusCoordinator().dispatchTabKey(event);
        }
        if (mHost.superDispatchKeyEvent(event)) return true;
        if (isConfirmKey(keyCode)
                && !mHost.isFocused()
                && (action == KeyEvent.ACTION_UP
                        ? mConfirmKeyCode == keyCode
                        : event.hasNoModifiers() || mConfirmKeyCode == keyCode)) {
            return event.dispatch(mHost, mHost.getKeyDispatcherState(), mHost);
        }
        if (action != KeyEvent.ACTION_DOWN || !event.hasNoModifiers()) return false;
        if (mHost.isFocused() && CollectionNavigation.isPageOrBoundaryKey(keyCode)) return false;
        return dispatchNavigationKey(keyCode, event);
    }

    boolean onKeyDown(final int keyCode, final KeyEvent event) {
        if (!mHost.mPassive && event != null) {
            if (isConfirmKey(keyCode)) {
                final int repeatCount = event.getRepeatCount();
                if (repeatCount == 0) {
                    if (event.hasNoModifiers() && beginConfirmKey(keyCode, event)) {
                        return true;
                    }
                } else if (mConfirmKeyCode == keyCode) {
                    if (event.isLongPress()
                            && !mConfirmLongPressed
                            && mHost.getKeyDispatcherState() == null) {
                        onKeyLongPress(keyCode, event);
                    }
                    return true;
                }
            } else if (event.hasNoModifiers()
                    && CollectionNavigation.isPageOrBoundaryKey(keyCode)
                    && dispatchNavigationKey(keyCode, event)) {
                return true;
            }
        }
        return mHost.superOnKeyDown(keyCode, event);
    }

    boolean onKeyLongPress(final int keyCode, final KeyEvent event) {
        if (!mHost.mPassive && isConfirmKey(keyCode) && mConfirmKeyCode == keyCode) {
            final View row = resolveLiveConfirmRow();
            clearConfirmPressedState();
            final ItemGestures gestures = mHost.itemGestures();
            if (row != null
                    && ((gestures != null && gestures.pickUpFromKeyboard(row))
                            || mHost.onLongClick(row))) {
                mConfirmLongPressed = true;
                mHost.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                return true;
            }
            return false;
        }
        return mHost.superOnKeyLongPress(keyCode, event);
    }

    boolean onKeyUp(final int keyCode, final KeyEvent event) {
        if (!mHost.mPassive
                && event != null
                && isConfirmKey(keyCode)
                && mConfirmKeyCode == keyCode) {
            final boolean tracked = event.isTracking() || mHost.getKeyDispatcherState() == null;
            final boolean canceled = event.isCanceled();
            final boolean longPressed = mConfirmLongPressed;
            final View row = resolveLiveConfirmRow();
            resetConfirmKeyState();
            if (tracked && !canceled && !longPressed && row != null) {
                if (mHost.getOnItemClickListener() == null) {
                    mHost.playSoundEffect(SoundEffectConstants.CLICK);
                }
                mHost.onClick(row);
            }
            return true;
        }
        return mHost.superOnKeyUp(keyCode, event);
    }

    boolean onGenericMotionEvent(final MotionEvent event) {
        if (!mHost.mPassive
                && mHost.mAdapterViewInitializer.getChildTouchListener().getState()
                        != AdapterAnimator.State.scrolling
                && mHost.genericScroll().scroll(event)) {
            return true;
        }
        return mHost.superOnGenericMotionEvent(event);
    }

    boolean performAccessibilityAction(final int action, final Bundle arguments) {
        if (mHost.mPassive) return false;
        final CardDeckTouchController cardDeck = mHost.cardDeckController();
        if (cardDeck != null && cardDeck.performAccessibilityAction(action)) {
            return true;
        }
        final int direction = mHost.accessibility().direction(action);
        if (direction == 0) return mHost.superPerformAccessibilityAction(action, arguments);
        if (!mHost.isEnabled() || !canScrollInDirection(direction)) return false;
        final int page =
                mHost.mAdapterViewInitializer.getLayoutManager().getSizeInsidePadding(mHost);
        return mHost.scrollForInput(-direction * page) != 0;
    }

    boolean canScrollInDirection(final int direction) {
        final LayoutManager<?> layout = mHost.sceneLayout();
        return !mHost.mPassive && layout.canScrollForInput(layout.axisDelta(direction));
    }

    boolean canScrollHorizontally(final int direction) {
        return mHost.mAdapterViewInitializer != null
                && !mHost.mAdapterViewInitializer.getLayoutManager().isVerticalScroll()
                && canScrollInDirection(direction);
    }

    boolean canScrollVertically(final int direction) {
        return mHost.mAdapterViewInitializer != null
                && mHost.mAdapterViewInitializer.getLayoutManager().isVerticalScroll()
                && canScrollInDirection(direction);
    }

    boolean navigateFromJoystick(final int keyCode, final boolean repeating) {
        if (mHost.mPassive || !mHost.isEnabled()) return false;
        final CollectionNavigation navigation = mHost.navigation();
        if (navigation.move(keyCode, repeating)) {
            return true;
        }
        if (CollectionNavigation.isDirectionalKey(keyCode)
                && mHost.isInTouchMode()
                && mHost.findFocus() == null) {
            return navigation.enterVisibleFocus(keyCode);
        }
        return false;
    }

    void playNavigationSound(final int direction, final boolean repeating) {
        final int effect = resolveNavigationSoundEffect(direction, repeating);
        if (effect >= 0) {
            mHost.playSoundEffect(effect);
        }
    }

    void onClick(final View view) {
        final int clickModifiers = mHost.touchCoordinator().consumeClickModifiers();
        if (mHost.mPassive || !mHost.isEnabled()) return;
        final LayoutManager<?> layoutManager = mHost.mAdapterViewInitializer.getLayoutManager();
        final Adapter adapter = mHost.getAdapter();
        if (layoutManager == null || adapter == null || !isRowViewEnabled(view)) return;

        final int position = mHost.getPositionForView(view);
        if (!isPositionEnabled(position)) return;
        final long id = adapter.getItemId(position);
        if (mHost.willConsumeClickForFocus(view, position)) {
            mHost.performItemClick(view, position, id);
            return;
        }
        layoutManager.onItemClick(view, position, id);
        final CheckedItems checked = mHost.getCheckedItems();
        if (checked != null) checked.click(position, clickModifiers);
        mHost.performItemClick(view, position, id);
        if (layoutManager.isTapToSnapEnabled()
                && !mHost.mAdapterViewInitializer
                        .getChildTouchListener()
                        .isDispatchingSingleTapUp()) {
            final int size = layoutManager.getSizeInsidePadding(mHost);
            if (layoutManager.getTapSnapDistanceForView(size, view) != 0) {
                mHost.mAdapterViewInitializer.getChildTouchListener().snapToTapTarget(view);
            }
        }
    }

    boolean onLongClick(final View view) {
        if (mHost.mPassive || !mHost.isEnabled() || !isRowViewEnabled(view)) return false;
        final LayoutManager<?> layoutManager = mHost.mAdapterViewInitializer.getLayoutManager();
        final Adapter adapter = mHost.getAdapter();
        if (layoutManager == null || adapter == null) return false;

        final int position = mHost.getPositionForView(view);
        if (!isPositionEnabled(position)) return false;
        final ItemGestures gestures = mHost.itemGestures();
        if (gestures != null && gestures.pickUp(view)) return true;
        final DragRangeSelectController dragSelect = mHost.getDragRangeSelectController();
        if (dragSelect != null && dragSelect.onItemLongClick(position)) return true;

        final AdapterView.OnItemLongClickListener onItemLongClickListener =
                mHost.getOnItemLongClickListener();
        if (onItemLongClickListener == null) return false;
        final long id = adapter.getItemId(position);
        return onItemLongClickListener.onItemLongClick(
                mHost, mHost.adapterContent(view), position, id);
    }

    void onSelected(final View view) {
        final AdapterView.OnItemSelectedListener listener = mHost.itemSelectedListener();
        if (mHost.mPassive || listener == null) {
            return;
        }
        if (view != null) {
            final LayoutManager<?> layoutManager = mHost.mAdapterViewInitializer.getLayoutManager();
            final Adapter adapter = mHost.getAdapter();
            if (layoutManager == null || adapter == null) return;
            final int position = mHost.getPositionForView(view);
            if (position == AdapterView.INVALID_POSITION) return;
            final long id = adapter.getItemId(position);
            listener.onItemSelected(mHost, mHost.adapterContent(view), position, id);
        } else {
            listener.onNothingSelected(mHost);
        }
    }

    boolean isPositionEnabled(final int position) {
        final Adapter adapter = mHost.getAdapter();
        if (mHost.mPassive || !mHost.isEnabled() || adapter == null) {
            return false;
        }
        if (position < 0 || position >= adapter.getCount()) {
            return false;
        }
        if (adapter instanceof ListAdapter && !((ListAdapter) adapter).isEnabled(position)) {
            return false;
        }
        return true;
    }

    boolean isRowViewEnabled(final View view) {
        if (view == null || !view.isEnabled()) {
            return false;
        }
        final View content = mHost.adapterContent(view);
        return content == null || content.isEnabled();
    }

    boolean isItemEnabled(final View view) {
        if (!isRowViewEnabled(view)) {
            return false;
        }
        final int position = mHost.getPositionForView(view);
        return isPositionEnabled(position);
    }

    boolean isItemEnabled(final View view, final int position) {
        if (!isPositionEnabled(position)) {
            return false;
        }
        if (view != null) {
            return isRowViewEnabled(view);
        }
        final LayoutManager<?> layoutManager =
                mHost.mAdapterViewInitializer != null
                        ? mHost.mAdapterViewInitializer.getLayoutManager()
                        : null;
        final View boundRow =
                layoutManager != null ? layoutManager.getViewForPosition(position) : null;
        return boundRow == null || isRowViewEnabled(boundRow);
    }

    void clearConfirmTargetIfMatches(final View view) {
        if (mConfirmTargetRow == view) {
            clearConfirmPressedState();
        }
    }

    void resetConfirmKeyState() {
        clearConfirmPressedState();
        mConfirmKeyCode = KeyEvent.KEYCODE_UNKNOWN;
        mConfirmLongPressed = false;
    }

    void resetNavRepeatState() {
        mLastNavRepeatKeyCode = KeyEvent.KEYCODE_UNKNOWN;
        mLastNavRepeatEventTimeMs = -1L;
    }

    private void clearConfirmPressedState() {
        final View target = mConfirmTargetRow;
        if (target != null) {
            mConfirmTargetRow = null;
            target.setPressed(false);
        }
    }

    private static boolean isConfirmKey(final int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                || keyCode == KeyEvent.KEYCODE_BUTTON_A;
    }

    private boolean beginConfirmKey(final int keyCode, final KeyEvent event) {
        final View focused = mHost.findFocus();
        if (focused != null && focused.onCheckIsTextEditor()) return false;
        final View row = resolveConfirmTargetRow();
        if (row == null) return false;
        final int position = mHost.getPositionForView(row);
        if (!canHandleConfirmRow(row, position)) return false;
        clearConfirmPressedState();
        mConfirmKeyCode = keyCode;
        mConfirmLongPressed = false;
        mConfirmTargetRow = row;
        row.setPressed(true);
        event.startTracking();
        return true;
    }

    private View resolveConfirmTargetRow() {
        if (mHost.mPassive || !mHost.isEnabled() || mHost.getAdapter() == null) return null;
        final View focusedChild = mHost.getFocusedChild();
        if (focusedChild != null) {
            final int pos = mHost.getPositionForView(focusedChild);
            if (pos != AdapterView.INVALID_POSITION && isItemEnabled(focusedChild, pos)) {
                return focusedChild;
            }
            return null;
        }
        final int selected = mHost.getSelectedItemPosition();
        if (selected != AdapterView.INVALID_POSITION && isPositionEnabled(selected)) {
            final View row = mHost.sceneLayout().getViewForPosition(selected);
            if (row != null && isRowViewEnabled(row)) {
                return row;
            }
        }
        return null;
    }

    private View resolveLiveConfirmRow() {
        final View tracked = mConfirmTargetRow;
        if (tracked != null
                && tracked.getParent() == mHost
                && mHost.getPositionForView(tracked) != AdapterView.INVALID_POSITION
                && isItemEnabled(tracked)) {
            return tracked;
        }
        return resolveConfirmTargetRow();
    }

    private boolean canHandleConfirmRow(final View row, final int position) {
        if (!isPositionEnabled(position)) return false;
        final LayoutManager<?> layout = mHost.sceneLayout();
        return mHost.getOnItemClickListener() != null
                || mHost.getOnItemLongClickListener() != null
                || mHost.getCheckedItems() != null
                || layout.isTapToSnapEnabled()
                || mHost.willConsumeClickForFocus(row, position)
                || mHost.itemGestures() != null
                || mHost.getDragRangeSelectController() != null;
    }

    private boolean dispatchNavigationKey(final int keyCode, final KeyEvent event) {
        if (!CollectionNavigation.isNavigationKey(keyCode)) return false;
        final int repeatCount = event.getRepeatCount();
        final boolean repeating = repeatCount > 0;
        final long eventTime = event.getEventTime();
        if (!repeating
                && CollectionNavigation.isDirectionalKey(keyCode)
                && mHost.genericScroll().shouldDedupeDpadKey(keyCode, eventTime)) {
            return true;
        }
        if (repeating) {
            if (mHost.isLayoutRequested()) return true;
            if (mLastNavRepeatKeyCode == keyCode
                    && mLastNavRepeatEventTimeMs >= 0L
                    && eventTime >= mLastNavRepeatEventTimeMs
                    && (eventTime - mLastNavRepeatEventTimeMs) < DPAD_REPEAT_MIN_INTERVAL_MS) {
                return true;
            }
        }
        mLastNavRepeatKeyCode = keyCode;
        mLastNavRepeatEventTimeMs = eventTime;
        final CollectionNavigation navigation = mHost.navigation();
        if (navigation.move(keyCode, repeating)) {
            return true;
        }
        if (CollectionNavigation.isDirectionalKey(keyCode)
                && mHost.isInTouchMode()
                && mHost.findFocus() == null) {
            return navigation.enterVisibleFocus(keyCode);
        }
        return false;
    }

    private int resolveNavigationSoundEffect(final int direction, final boolean repeating) {
        final int normalized = normalizeFocusDirection(direction);
        if (normalized != View.FOCUS_LEFT
                && normalized != View.FOCUS_RIGHT
                && normalized != View.FOCUS_UP
                && normalized != View.FOCUS_DOWN) {
            return -1;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return Api31SoundEffects.constantForFocusDirection(normalized, repeating);
        }
        switch (normalized) {
            case View.FOCUS_LEFT:
                return SoundEffectConstants.NAVIGATION_LEFT;
            case View.FOCUS_RIGHT:
                return SoundEffectConstants.NAVIGATION_RIGHT;
            case View.FOCUS_UP:
                return SoundEffectConstants.NAVIGATION_UP;
            case View.FOCUS_DOWN:
            default:
                return SoundEffectConstants.NAVIGATION_DOWN;
        }
    }

    private int normalizeFocusDirection(final int direction) {
        if (direction == View.FOCUS_FORWARD || direction == View.FOCUS_BACKWARD) {
            final boolean forward = direction == View.FOCUS_FORWARD;
            if (mHost.sceneLayout().isVerticalScroll()) {
                return forward ? View.FOCUS_DOWN : View.FOCUS_UP;
            }
            final boolean rtl = mHost.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            return (forward != rtl) ? View.FOCUS_RIGHT : View.FOCUS_LEFT;
        }
        return direction;
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private static final class Api31SoundEffects {
        private Api31SoundEffects() {}

        static int constantForFocusDirection(final int direction, final boolean repeating) {
            return SoundEffectConstants.getConstantForFocusDirection(direction, repeating);
        }
    }
}
