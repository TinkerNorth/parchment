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
    private static final long HAT_DPAD_DEDUPE_MS = 25L;
    private static final float HAT_THRESHOLD = 0.5f;
    private static final float STICK_ENGAGE_MIN = 0.55f;
    private static final float STICK_RELEASE_MIN = 0.32f;
    private static final float STICK_FLAT_ENGAGE_MULT = 1.5f;
    private static final float STICK_FLAT_RELEASE_MULT = 1.1f;
    private static final float STICK_DOMINANT_RATIO = 1.25f;
    private static final long STICK_REPEAT_INITIAL_MS = 360L;
    private static final long STICK_REPEAT_STEADY_MS = 120L;
    private static final float TRIGGER_ENGAGE = 0.65f;
    private static final float TRIGGER_RELEASE = 0.30f;

    private final AbstractAdapterView<?, ?> mView;
    private final boolean mVertical;
    private final TypedValue mLegacySize = new TypedValue();
    private int mDevice;
    private int mSource;
    private int mAxis;
    private double mFraction;

    private int mHatDirection = KeyEvent.KEYCODE_UNKNOWN;
    private int mLastHatKeyCode = KeyEvent.KEYCODE_UNKNOWN;
    private long mLastHatTimeMs = -1L;
    private int mLastDpadKeyCode = KeyEvent.KEYCODE_UNKNOWN;
    private long mLastDpadKeyTimeMs = -1L;

    private int mStickDirection = KeyEvent.KEYCODE_UNKNOWN;
    private boolean mStickRepeatScheduled;
    private boolean mLeftTriggerEngaged;
    private boolean mRightTriggerEngaged;

    GenericScrollInput(final AbstractAdapterView<?, ?> view, final boolean vertical) {
        mView = view;
        mVertical = vertical;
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
        if (action == MotionEvent.ACTION_MOVE
                && (event.isFromSource(InputDevice.SOURCE_JOYSTICK)
                        || event.isFromSource(InputDevice.SOURCE_GAMEPAD))) {
            return handleJoystickMove(event);
        }
        if (action != MotionEvent.ACTION_SCROLL) return false;
        final boolean vertical = isVertical();
        final int axis = axis(event, vertical);
        if (axis < 0) return false;
        final double units = event.getAxisValue(axis);
        if (units == 0 || Double.isNaN(units) || Double.isInfinite(units)) return false;
        final boolean forwardPositive = !vertical && axis != MotionEvent.AXIS_VSCROLL;
        final double signed = forwardPositive ? -units : units;
        if (!mView.canScrollInDirection(signed > 0 ? -1 : 1)) {
            mFraction = 0;
            return false;
        }
        final float scale = factor(vertical);
        if (scale <= 0) return false;
        if (event.getDeviceId() != mDevice || event.getSource() != mSource || axis != mAxis) {
            mFraction = 0;
            mDevice = event.getDeviceId();
            mSource = event.getSource();
            mAxis = axis;
        }
        final double distance = signed * scale + mFraction;
        final int pixels =
                (int) Math.max(-Integer.MAX_VALUE, Math.min(Integer.MAX_VALUE, distance));
        mFraction = Math.abs(distance) > Integer.MAX_VALUE ? 0 : distance - pixels;
        if (pixels == 0) return true;
        final int applied = mView.scrollForInput(pixels);
        if (applied != pixels) mFraction = 0;
        return applied != 0;
    }

    boolean shouldDedupeDpadKey(final int keyCode, final long eventTimeMs) {
        if (mLastHatKeyCode == keyCode
                && mLastHatTimeMs >= 0L
                && eventTimeMs >= mLastHatTimeMs
                && (eventTimeMs - mLastHatTimeMs) <= HAT_DPAD_DEDUPE_MS) {
            mLastHatTimeMs = -1L;
            return true;
        }
        mLastDpadKeyCode = keyCode;
        mLastDpadKeyTimeMs = eventTimeMs;
        return false;
    }

    private boolean handleJoystickMove(final MotionEvent event) {
        boolean handled = false;
        final float hatX = sanitizeAxis(event.getAxisValue(MotionEvent.AXIS_HAT_X));
        final float hatY = sanitizeAxis(event.getAxisValue(MotionEvent.AXIS_HAT_Y));
        final int nextHat;
        if (Math.abs(hatX) >= HAT_THRESHOLD && Math.abs(hatX) >= Math.abs(hatY)) {
            nextHat = hatX < 0f ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
        } else if (Math.abs(hatY) >= HAT_THRESHOLD) {
            nextHat = hatY < 0f ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN;
        } else {
            nextHat = KeyEvent.KEYCODE_UNKNOWN;
        }
        if (nextHat != mHatDirection) {
            mHatDirection = nextHat;
            if (nextHat != KeyEvent.KEYCODE_UNKNOWN) {
                final long eventTime = event.getEventTime();
                if (mLastDpadKeyCode == nextHat
                        && mLastDpadKeyTimeMs >= 0L
                        && eventTime >= mLastDpadKeyTimeMs
                        && (eventTime - mLastDpadKeyTimeMs) <= HAT_DPAD_DEDUPE_MS) {
                    mLastDpadKeyTimeMs = -1L;
                    handled = true;
                } else {
                    mLastHatKeyCode = nextHat;
                    mLastHatTimeMs = eventTime;
                    if (mView.navigateFromJoystick(nextHat, false)) {
                        handled = true;
                    }
                }
            }
        }

        final float x = sanitizeAxis(event.getAxisValue(MotionEvent.AXIS_X));
        final float y = sanitizeAxis(event.getAxisValue(MotionEvent.AXIS_Y));
        final float flatX = axisFlat(event, MotionEvent.AXIS_X);
        final float flatY = axisFlat(event, MotionEvent.AXIS_Y);
        final float engageX =
                Math.min(0.95f, Math.max(flatX * STICK_FLAT_ENGAGE_MULT, STICK_ENGAGE_MIN));
        final float releaseX =
                Math.min(engageX, Math.max(flatX * STICK_FLAT_RELEASE_MULT, STICK_RELEASE_MIN));
        final float engageY =
                Math.min(0.95f, Math.max(flatY * STICK_FLAT_ENGAGE_MULT, STICK_ENGAGE_MIN));
        final float releaseY =
                Math.min(engageY, Math.max(flatY * STICK_FLAT_RELEASE_MULT, STICK_RELEASE_MIN));
        final int candidate = resolveStickDirection(x, y, engageX, engageY);
        if (mStickDirection != KeyEvent.KEYCODE_UNKNOWN) {
            if (candidate != KeyEvent.KEYCODE_UNKNOWN && candidate != mStickDirection) {
                cancelStickRepeat();
                mStickDirection = candidate;
                if (mView.navigateFromJoystick(candidate, false)) {
                    scheduleStickRepeat(STICK_REPEAT_INITIAL_MS);
                    handled = true;
                }
            } else if (!isStickHeld(mStickDirection, x, y, releaseX, releaseY)) {
                cancelStickRepeat();
            } else {
                handled = true;
            }
        } else if (candidate != KeyEvent.KEYCODE_UNKNOWN) {
            mStickDirection = candidate;
            if (mView.navigateFromJoystick(candidate, false)) {
                scheduleStickRepeat(STICK_REPEAT_INITIAL_MS);
                handled = true;
            }
        }

        final float leftTrigger =
                Math.max(
                        sanitizeAxis(event.getAxisValue(MotionEvent.AXIS_LTRIGGER)),
                        sanitizeAxis(event.getAxisValue(MotionEvent.AXIS_BRAKE)));
        if (mLeftTriggerEngaged) {
            if (leftTrigger <= TRIGGER_RELEASE) {
                mLeftTriggerEngaged = false;
            }
        } else if (leftTrigger >= TRIGGER_ENGAGE) {
            mLeftTriggerEngaged = true;
            if (mView.navigateFromJoystick(KeyEvent.KEYCODE_PAGE_UP, false)) {
                handled = true;
            }
        }

        final float rightTrigger =
                Math.max(
                        sanitizeAxis(event.getAxisValue(MotionEvent.AXIS_RTRIGGER)),
                        sanitizeAxis(event.getAxisValue(MotionEvent.AXIS_GAS)));
        if (mRightTriggerEngaged) {
            if (rightTrigger <= TRIGGER_RELEASE) {
                mRightTriggerEngaged = false;
            }
        } else if (rightTrigger >= TRIGGER_ENGAGE) {
            mRightTriggerEngaged = true;
            if (mView.navigateFromJoystick(KeyEvent.KEYCODE_PAGE_DOWN, false)) {
                handled = true;
            }
        }
        return handled;
    }

    private void scheduleStickRepeat(final long delayMs) {
        mView.removeCallbacks(this);
        mStickRepeatScheduled = true;
        mView.postDelayed(this, delayMs);
    }

    private void cancelStickRepeat() {
        mStickDirection = KeyEvent.KEYCODE_UNKNOWN;
        if (mStickRepeatScheduled) {
            mView.removeCallbacks(this);
        }
        mStickRepeatScheduled = false;
    }

    @Override
    public void run() {
        mStickRepeatScheduled = false;
        if (mStickDirection == KeyEvent.KEYCODE_UNKNOWN
                || !mView.isEnabled()
                || !mView.isAttachedToWindow()) {
            cancelStickRepeat();
            return;
        }
        if (mView.navigateFromJoystick(mStickDirection, true)) {
            scheduleStickRepeat(STICK_REPEAT_STEADY_MS);
        } else {
            cancelStickRepeat();
        }
    }

    private static float sanitizeAxis(final float value) {
        return Float.isFinite(value) ? value : 0f;
    }

    private static float axisFlat(final MotionEvent event, final int axis) {
        final InputDevice device = event.getDevice();
        if (device == null) return 0f;
        final InputDevice.MotionRange range = device.getMotionRange(axis, event.getSource());
        if (range == null) return 0f;
        final float flat = range.getFlat();
        return Float.isFinite(flat) && flat > 0f ? flat : 0f;
    }

    private static int resolveStickDirection(
            final float x, final float y, final float engageX, final float engageY) {
        final float absX = Math.abs(x);
        final float absY = Math.abs(y);
        if (absX >= engageX && absX >= absY * STICK_DOMINANT_RATIO) {
            return x < 0f ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
        }
        if (absY >= engageY && absY >= absX * STICK_DOMINANT_RATIO) {
            return y < 0f ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN;
        }
        return KeyEvent.KEYCODE_UNKNOWN;
    }

    private static boolean isStickHeld(
            final int direction,
            final float x,
            final float y,
            final float releaseX,
            final float releaseY) {
        switch (direction) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return x <= -releaseX;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return x >= releaseX;
            case KeyEvent.KEYCODE_DPAD_UP:
                return y <= -releaseY;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return y >= releaseY;
            default:
                return false;
        }
    }

    void reset() {
        mFraction = 0;
        cancelStickRepeat();
        mHatDirection = KeyEvent.KEYCODE_UNKNOWN;
        mLeftTriggerEngaged = false;
        mRightTriggerEngaged = false;
        mLastHatKeyCode = KeyEvent.KEYCODE_UNKNOWN;
        mLastHatTimeMs = -1L;
        mLastDpadKeyCode = KeyEvent.KEYCODE_UNKNOWN;
        mLastDpadKeyTimeMs = -1L;
    }

    private int axis(final MotionEvent event, final boolean vertical) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER))
            return MotionEvent.AXIS_SCROLL;
        if (!event.isFromSource(InputDevice.SOURCE_CLASS_POINTER)
                && !event.isFromSource(InputDevice.SOURCE_TOUCHPAD)) return -1;
        if (vertical) return MotionEvent.AXIS_VSCROLL;
        if ((event.getMetaState() & KeyEvent.META_SHIFT_ON) != 0) return MotionEvent.AXIS_VSCROLL;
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
                .resolveAttribute(android.R.attr.listPreferredItemHeight, mLegacySize, true))
            return 0;
        return mLegacySize.getDimension(context.getResources().getDisplayMetrics());
    }
}
