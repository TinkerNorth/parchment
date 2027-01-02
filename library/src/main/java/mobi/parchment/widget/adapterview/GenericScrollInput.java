// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.Build;
import android.util.TypedValue;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

final class GenericScrollInput implements Runnable {
    private final AbstractAdapterView<?, ?> mView;
    private final boolean mVertical;
    private final TypedValue mLegacySize = new TypedValue();
    private final InputModalityArbiter mArbiter;

    GenericScrollInput(final AbstractAdapterView<?, ?> view, final boolean vertical) {
        this(view, vertical, new InputModalityArbiter());
    }

    GenericScrollInput(
            final AbstractAdapterView<?, ?> view,
            final boolean vertical,
            final InputModalityArbiter arbiter) {
        mView = view;
        mVertical = vertical;
        mArbiter = arbiter;
    }

    InputModalityArbiter arbiter() {
        return mArbiter;
    }

    private boolean isVertical() {
        final LayoutManager<?> layout = mView != null ? mView.sceneLayout() : null;
        return layout != null ? layout.isVerticalScroll() : mVertical;
    }

    boolean scroll(final MotionEvent event) {
        if (!mView.isEnabled()) {
            reset();
            return false;
        }
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL
                && (event.isFromSource(InputDevice.SOURCE_JOYSTICK)
                        || event.isFromSource(InputDevice.SOURCE_GAMEPAD))) {
            reset();
            return false;
        }
        if (action == MotionEvent.ACTION_MOVE
                && (event.isFromSource(InputDevice.SOURCE_JOYSTICK)
                        || event.isFromSource(InputDevice.SOURCE_GAMEPAD))) {
            return handleJoystickMove(event);
        }
        if (action != MotionEvent.ACTION_SCROLL) {
            return false;
        }
        final boolean vertical = isVertical();
        final int axis = axis(event, vertical);
        if (axis < 0) {
            return false;
        }
        final double units = event.getAxisValue(axis);
        if (units == 0 || Double.isNaN(units) || Double.isInfinite(units)) {
            return false;
        }
        final boolean forwardPositive = !vertical && axis != MotionEvent.AXIS_VSCROLL;
        final double signed = forwardPositive ? -units : units;
        final boolean canScroll = mView.mInputRouter.canScrollInDirection(signed > 0 ? -1 : 1);
        final float scale = canScroll ? factor(vertical) : 0f;
        final InputModalityArbiter.EffectTape tape =
                mArbiter.onScrollAxis(
                        event.getDeviceId(), event.getSource(), axis, signed, scale, canScroll);
        try {
            if (tape.isEmpty()) {
                return false;
            }
            final int op = tape.op(0);
            if (op == InputModalityArbiter.OP_CONSUME_NOOP) {
                return true;
            }
            if (op == InputModalityArbiter.OP_SCROLL_PIXELS) {
                final int pixels = tape.arg0(0);
                final int applied = mView.scrollForInput(pixels);
                mArbiter.recordScrollApplied(pixels, applied);
                return applied != 0;
            }
            return false;
        } finally {
            mArbiter.releaseTape();
        }
    }

    boolean shouldDedupeDpadKey(final int keyCode, final long eventTimeMs) {
        return mArbiter.shouldDedupeDpadKey(keyCode, eventTimeMs);
    }

    private boolean handleJoystickMove(final MotionEvent event) {
        final float hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X);
        final float hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y);
        final float x = event.getAxisValue(MotionEvent.AXIS_X);
        final float y = event.getAxisValue(MotionEvent.AXIS_Y);
        final float flatX = axisFlat(event, MotionEvent.AXIS_X);
        final float flatY = axisFlat(event, MotionEvent.AXIS_Y);
        final float leftTrigger =
                Math.max(
                        sanitizeTrigger(event.getAxisValue(MotionEvent.AXIS_LTRIGGER)),
                        sanitizeTrigger(event.getAxisValue(MotionEvent.AXIS_BRAKE)));
        final float rightTrigger =
                Math.max(
                        sanitizeTrigger(event.getAxisValue(MotionEvent.AXIS_RTRIGGER)),
                        sanitizeTrigger(event.getAxisValue(MotionEvent.AXIS_GAS)));
        final long eventTime = event.getEventTime();

        final InputModalityArbiter.EffectTape tape =
                mArbiter.onJoystickMove(
                        hatX, hatY, x, y, flatX, flatY, leftTrigger, rightTrigger, eventTime);
        boolean handled = false;
        try {
            final int count = tape.size();
            for (int i = 0; i < count; i++) {
                final int op = tape.op(i);
                if (op == InputModalityArbiter.OP_CANCEL_STICK_REPEAT) {
                    mView.removeCallbacks(this);
                } else if (op == InputModalityArbiter.OP_CONSUME_NOOP) {
                    handled = true;
                } else if (op == InputModalityArbiter.OP_NAVIGATE) {
                    final int keyCode = tape.arg0(i);
                    final int source = tape.arg1(i);
                    final boolean moved =
                            (source == InputModalityArbiter.SOURCE_HAT
                                            && dispatchHatToGestures(keyCode, eventTime))
                                    || mView.mInputRouter.navigateFromJoystick(keyCode, false);
                    mArbiter.recordNavigationOutcome(source, keyCode, eventTime, moved);
                    if (moved) {
                        handled = true;
                        if (source == InputModalityArbiter.SOURCE_STICK) {
                            scheduleStickRepeat(InputModalityArbiter.STICK_REPEAT_INITIAL_MS);
                        }
                    }
                }
            }
        } finally {
            mArbiter.releaseTape();
        }
        return handled;
    }

    boolean hasDirectionalGestures() {
        return mView.mCardDeckController != null
                || mView.extensions().hasCapability(CollectionHostExtension.CAP_MODAL_KEY);
    }

    private boolean dispatchHatToGestures(final int keyCode, final long time) {
        if (!hasDirectionalGestures()) return false;
        final CollectionHostExtension.Registry extensions = mView.extensions();
        // A HAT transition is a complete press. Keep both edges inside the gesture registry
        // so a later, unrelated physical key release cannot finish this action.
        final KeyEvent down = new KeyEvent(time, time, KeyEvent.ACTION_DOWN, keyCode, 0);
        if (!extensions.dispatchKeyEvent(down, mView.mNavigation)) return false;
        extensions.dispatchKeyEvent(
                KeyEvent.changeAction(down, KeyEvent.ACTION_UP), mView.mNavigation);
        return true;
    }

    private void scheduleStickRepeat(final long delayMs) {
        mView.removeCallbacks(this);
        mArbiter.markStickRepeatScheduled(true);
        mView.postDelayed(this, delayMs);
    }

    void cancelRepeatOnFocusLoss() {
        if (mArbiter.isStickRepeatScheduled()) {
            mArbiter.recordNavigationOutcome(
                    InputModalityArbiter.SOURCE_STICK, mArbiter.stickDirection(), 0L, false);
            cancelStickRepeat();
        }
    }

    private void cancelStickRepeat() {
        mView.removeCallbacks(this);
        mArbiter.markStickRepeatScheduled(false);
    }

    @Override
    public void run() {
        final InputModalityArbiter.EffectTape tape =
                mArbiter.onStickRepeatTick(
                        mView.isEnabled() && mView.hasFocus(), mView.isAttachedToWindow());
        try {
            final int count = tape.size();
            for (int i = 0; i < count; i++) {
                final int op = tape.op(i);
                if (op == InputModalityArbiter.OP_CANCEL_STICK_REPEAT) {
                    cancelStickRepeat();
                } else if (op == InputModalityArbiter.OP_NAVIGATE) {
                    final int direction = tape.arg0(i);
                    if (mView.mInputRouter.navigateFromJoystick(direction, true)) {
                        scheduleStickRepeat(InputModalityArbiter.STICK_REPEAT_STEADY_MS);
                    } else {
                        mArbiter.recordNavigationOutcome(
                                InputModalityArbiter.SOURCE_STICK, direction, 0L, false);
                        cancelStickRepeat();
                    }
                }
            }
        } finally {
            mArbiter.releaseTape();
        }
    }

    private static float sanitizeTrigger(final float value) {
        return Float.isFinite(value) ? value : 0f;
    }

    private static float axisFlat(final MotionEvent event, final int axis) {
        final InputDevice device = event.getDevice();
        if (device == null) {
            return 0f;
        }
        final InputDevice.MotionRange range = device.getMotionRange(axis, event.getSource());
        if (range == null) {
            return 0f;
        }
        final float flat = range.getFlat();
        return Float.isFinite(flat) && flat > 0f ? flat : 0f;
    }

    void reset() {
        mView.removeCallbacks(this);
        mArbiter.reset();
    }

    private int axis(final MotionEvent event, final boolean vertical) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            return MotionEvent.AXIS_SCROLL;
        }
        if (!event.isFromSource(InputDevice.SOURCE_CLASS_POINTER)
                && !event.isFromSource(InputDevice.SOURCE_TOUCHPAD)) {
            return -1;
        }
        if (vertical) {
            return MotionEvent.AXIS_VSCROLL;
        }
        if ((event.getMetaState() & KeyEvent.META_SHIFT_ON) != 0) {
            return MotionEvent.AXIS_VSCROLL;
        }
        return MotionEvent.AXIS_HSCROLL;
    }

    private float factor(final boolean vertical) {
        final Context context = mView.getContext();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            final ViewConfiguration config = ViewConfiguration.get(context);
            return vertical
                    ? config.getScaledVerticalScrollFactor()
                    : config.getScaledHorizontalScrollFactor();
        }
        if (!context.getTheme()
                .resolveAttribute(android.R.attr.listPreferredItemHeight, mLegacySize, true)) {
            return 0;
        }
        return mLegacySize.getDimension(context.getResources().getDisplayMetrics());
    }
}
