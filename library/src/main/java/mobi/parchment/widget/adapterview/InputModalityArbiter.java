// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Pure-JVM, zero-allocation input modality arbitration state machine.
 *
 * <p>Coordinates touch, D-pad, gamepad joystick/HAT/trigger, generic scroll axis, and confirm-key
 * presses using direct primitive entry methods writing into a pre-allocated 2-deep re-entrancy
 * scratch stack of {@link EffectTape} buffers.
 */
final class InputModalityArbiter {
    // Key codes mirroring Android KeyEvent.KEYCODE_* values for zero-android purity.
    static final int KEY_UNKNOWN = 0;
    static final int KEY_DPAD_UP = 19;
    static final int KEY_DPAD_DOWN = 20;
    static final int KEY_DPAD_LEFT = 21;
    static final int KEY_DPAD_RIGHT = 22;
    static final int KEY_DPAD_CENTER = 23;
    static final int KEY_ENTER = 66;
    static final int KEY_PAGE_UP = 92;
    static final int KEY_PAGE_DOWN = 93;
    static final int KEY_BUTTON_A = 96;
    static final int KEY_BUTTON_L1 = 102;
    static final int KEY_BUTTON_R1 = 103;
    static final int KEY_MOVE_HOME = 122;
    static final int KEY_MOVE_END = 123;
    static final int KEY_NUMPAD_ENTER = 160;
    static final int KEY_CHANNEL_UP = 166;
    static final int KEY_CHANNEL_DOWN = 167;

    static final int MODALITY_NONE = 0;
    static final int MODALITY_TOUCH = 1;
    static final int MODALITY_DPAD = 2;
    static final int MODALITY_JOYSTICK = 3;
    static final int MODALITY_SCROLL_AXIS = 4;

    static final int SOURCE_DPAD = 1;
    static final int SOURCE_HAT = 2;
    static final int SOURCE_STICK = 3;
    static final int SOURCE_TRIGGER = 4;

    static final long NO_ROW_TOKEN = 0L;
    static final int NO_BIND_GEN = -1;

    static final long HAT_DPAD_DEDUPE_MS = 25L;
    static final long DPAD_REPEAT_MIN_INTERVAL_MS = 90L;
    static final float HAT_THRESHOLD = 0.5f;
    static final float STICK_ENGAGE_MIN = 0.55f;
    static final float STICK_RELEASE_MIN = 0.32f;
    static final float STICK_FLAT_ENGAGE_MULT = 1.5f;
    static final float STICK_FLAT_RELEASE_MULT = 1.1f;
    static final float STICK_DOMINANT_RATIO = 1.25f;
    static final long STICK_REPEAT_INITIAL_MS = 360L;
    static final long STICK_REPEAT_STEADY_MS = 120L;
    static final float TRIGGER_ENGAGE = 0.65f;
    static final float TRIGGER_RELEASE = 0.30f;

    // Effect opcodes recorded in EffectTape.
    static final int OP_NAVIGATE = 1;
    static final int OP_SCHEDULE_STICK_REPEAT = 2;
    static final int OP_CANCEL_STICK_REPEAT = 3;
    static final int OP_SCROLL_PIXELS = 4;
    static final int OP_CONSUME_NOOP = 5;
    static final int OP_CONFIRM_PRESS_START = 6;
    static final int OP_CONFIRM_LONG_PRESS = 7;
    static final int OP_CONFIRM_CLICK = 8;
    static final int OP_CLEAR_CONFIRM_PRESS = 9;

    static final int CONSUME_REASON_DEDUPED = 1;
    static final int CONSUME_REASON_THROTTLED = 2;
    static final int CONSUME_REASON_SWALLOWED_UP = 3;
    static final int CONSUME_REASON_STICK_HELD = 4;
    static final int CONSUME_REASON_SUBPIXEL_ACCUMULATED = 5;
    static final int CONSUME_REASON_CONFIRM_REPEAT = 6;

    /** Fixed-capacity zero-allocation primitive effect tape emitted by arbiter transitions. */
    static final class EffectTape {
        static final int CAPACITY = 16;

        final int[] mOp = new int[CAPACITY];
        final int[] mArg0 = new int[CAPACITY];
        final int[] mArg1 = new int[CAPACITY];
        int mCount;

        void reset() {
            mCount = 0;
        }

        void append(final int op, final int arg0, final int arg1) {
            if (mCount < CAPACITY) {
                mOp[mCount] = op;
                mArg0[mCount] = arg0;
                mArg1[mCount] = arg1;
                mCount++;
            }
        }

        int size() {
            return mCount;
        }

        boolean isEmpty() {
            return mCount == 0;
        }

        int op(final int index) {
            return mOp[index];
        }

        int arg0(final int index) {
            return mArg0[index];
        }

        int arg1(final int index) {
            return mArg1[index];
        }
    }

    /** Owned confirm-key press identity binding a key press to a row token and bind generation. */
    static final class ConfirmPressToken {
        final int mKeyCode;
        final long mRowToken;
        final int mBindGen;
        final boolean mLongPressed;

        ConfirmPressToken(
                final int keyCode,
                final long rowToken,
                final int bindGen,
                final boolean longPressed) {
            mKeyCode = keyCode;
            mRowToken = rowToken;
            mBindGen = bindGen;
            mLongPressed = longPressed;
        }

        boolean matches(final int keyCode, final long rowToken, final int bindGen) {
            return mKeyCode == keyCode
                    && mRowToken != NO_ROW_TOKEN
                    && mRowToken == rowToken
                    && mBindGen == bindGen;
        }
    }

    private static final int SCRATCH_STACK_DEPTH = 2;

    private final EffectTape[] mEffectTapes = new EffectTape[] {new EffectTape(), new EffectTape()};
    private int mDepth;

    private int mModality = MODALITY_NONE;
    private int mSelfMoveDepth;

    // Single swallowed key code awaiting matching ACTION_UP.
    private int mSwallowKeyCode = KEY_UNKNOWN;

    // D-pad repeat throttle state.
    private int mLastNavRepeatKeyCode = KEY_UNKNOWN;
    private long mLastNavRepeatEventTimeMs = -1L;

    // HAT <-> D-pad bidirectional outcome-gated deduplication state.
    private int mHatDirection = KEY_UNKNOWN;
    private int mLastHatKeyCode = KEY_UNKNOWN;
    private long mLastHatTimeMs = -1L;
    private int mLastDpadKeyCode = KEY_UNKNOWN;
    private long mLastDpadKeyTimeMs = -1L;

    // Left-stick latch & trigger Schmitt-gate state.
    private int mStickDirection = KEY_UNKNOWN;
    private boolean mStickRepeatScheduled;
    private boolean mLeftTriggerEngaged;
    private boolean mRightTriggerEngaged;

    // Generic scroll-axis fractional accumulator state.
    private int mScrollDevice;
    private int mScrollSource;
    private int mScrollAxis;
    private double mScrollFraction;

    // Touch tracking state.
    private boolean mTouchActive;
    private int mActiveTouchPointerId = -1;

    // Owned confirm-key press state (stored inline as primitives for zero allocation).
    private int mConfirmKeyCode = KEY_UNKNOWN;
    private long mConfirmRowToken = NO_ROW_TOKEN;
    private int mConfirmBindGen = NO_BIND_GEN;
    private boolean mConfirmLongPressed;

    private EffectTape acquireTape() {
        final EffectTape tape =
                mDepth < SCRATCH_STACK_DEPTH ? mEffectTapes[mDepth] : new EffectTape();
        mDepth++;
        tape.reset();
        return tape;
    }

    void releaseTape() {
        if (mDepth > 0) {
            mDepth--;
        }
    }

    int reentrancyDepth() {
        return mDepth;
    }

    int activeModality() {
        return mModality;
    }

    int swallowKeyCode() {
        return mSwallowKeyCode;
    }

    void swallowKeyUntilUp(final int keyCode) {
        mSwallowKeyCode = keyCode;
    }

    boolean consumeSwallowedKeyUp(final int keyCode) {
        if (mSwallowKeyCode != KEY_UNKNOWN && mSwallowKeyCode == keyCode) {
            mSwallowKeyCode = KEY_UNKNOWN;
            return true;
        }
        return false;
    }

    void beginSelfMoveTransaction() {
        mSelfMoveDepth++;
    }

    void endSelfMoveTransaction() {
        if (mSelfMoveDepth > 0) {
            mSelfMoveDepth--;
        }
    }

    boolean isInSelfMoveTransaction() {
        return mSelfMoveDepth > 0;
    }

    int stickDirection() {
        return mStickDirection;
    }

    boolean isStickRepeatScheduled() {
        return mStickRepeatScheduled;
    }

    int hatDirection() {
        return mHatDirection;
    }

    boolean isTouchActive() {
        return mTouchActive;
    }

    int confirmKeyCode() {
        return mConfirmKeyCode;
    }

    long confirmRowToken() {
        return mConfirmRowToken;
    }

    int confirmBindGen() {
        return mConfirmBindGen;
    }

    boolean isConfirmLongPressed() {
        return mConfirmLongPressed;
    }

    boolean hasActiveConfirmPress() {
        return mConfirmKeyCode != KEY_UNKNOWN && mConfirmRowToken != NO_ROW_TOKEN;
    }

    ConfirmPressToken snapshotConfirmPressToken() {
        if (!hasActiveConfirmPress()) {
            return null;
        }
        return new ConfirmPressToken(
                mConfirmKeyCode, mConfirmRowToken, mConfirmBindGen, mConfirmLongPressed);
    }

    /**
     * Evaluates a D-pad / navigation key event, enforcing single-key swallow, HAT-to-DPAD
     * deduplication, and held-repeat throttling.
     *
     * <p>Callers must pair every invocation with {@link #releaseTape()} in a {@code finally} block,
     * and invoke {@link #recordNavigationOutcome(int, int, long, boolean)} with the resulting move
     * outcome for outcome-gated deduplication.
     */
    EffectTape onDpadKey(
            final int keyCode,
            final boolean isDown,
            final int repeatCount,
            final long eventTimeMs,
            final boolean layoutRequested) {
        final EffectTape tape = acquireTape();
        if (!isDown) {
            if (keyCode == mLastNavRepeatKeyCode) {
                resetNavRepeatState();
            }
            if (consumeSwallowedKeyUp(keyCode)) {
                tape.append(OP_CONSUME_NOOP, CONSUME_REASON_SWALLOWED_UP, keyCode);
            }
            return tape;
        }
        if (!isNavigationKey(keyCode)) {
            return tape;
        }
        mModality = MODALITY_DPAD;
        final boolean repeating = repeatCount > 0;
        if (!repeating && isDirectionalKey(keyCode) && isRecentHatMatch(keyCode, eventTimeMs)) {
            mLastHatTimeMs = -1L;
            mSwallowKeyCode = keyCode;
            tape.append(OP_CONSUME_NOOP, CONSUME_REASON_DEDUPED, keyCode);
            return tape;
        }
        if (repeating) {
            if (layoutRequested) {
                tape.append(OP_CONSUME_NOOP, CONSUME_REASON_THROTTLED, keyCode);
                return tape;
            }
            if (mLastNavRepeatKeyCode == keyCode
                    && mLastNavRepeatEventTimeMs >= 0L
                    && eventTimeMs >= mLastNavRepeatEventTimeMs
                    && (eventTimeMs - mLastNavRepeatEventTimeMs) < DPAD_REPEAT_MIN_INTERVAL_MS) {
                tape.append(OP_CONSUME_NOOP, CONSUME_REASON_THROTTLED, keyCode);
                return tape;
            }
        }
        mLastNavRepeatKeyCode = keyCode;
        mLastNavRepeatEventTimeMs = eventTimeMs;
        tape.append(OP_NAVIGATE, keyCode, repeating ? 1 : 0);
        return tape;
    }

    /**
     * Backward-compatible D-pad deduplication query used by legacy callers that do not yet route
     * D-pad keys through {@link #onDpadKey(int, boolean, int, long, boolean)}.
     */
    boolean shouldDedupeDpadKey(final int keyCode, final long eventTimeMs) {
        if (isRecentHatMatch(keyCode, eventTimeMs)) {
            mLastHatTimeMs = -1L;
            return true;
        }
        mLastDpadKeyCode = keyCode;
        mLastDpadKeyTimeMs = eventTimeMs;
        return false;
    }

    /**
     * Records the actual navigation outcome for outcome-gated HAT/DPAD deduplication and stick
     * repeat lifecycle.
     */
    void recordNavigationOutcome(
            final int source, final int keyCode, final long eventTimeMs, final boolean handled) {
        if (source == SOURCE_DPAD) {
            if (handled && isDirectionalKey(keyCode)) {
                mLastDpadKeyCode = keyCode;
                mLastDpadKeyTimeMs = eventTimeMs;
                mSwallowKeyCode = keyCode;
            }
            return;
        }
        if (source == SOURCE_HAT) {
            if (handled && isDirectionalKey(keyCode)) {
                mLastHatKeyCode = keyCode;
                mLastHatTimeMs = eventTimeMs;
            } else if (mLastHatKeyCode == keyCode && mLastHatTimeMs == eventTimeMs) {
                mLastHatTimeMs = -1L;
            }
            return;
        }
        if (source == SOURCE_STICK && !handled && mStickDirection == keyCode) {
            mStickDirection = KEY_UNKNOWN;
            mStickRepeatScheduled = false;
        }
    }

    /**
     * Processes one gamepad/joystick {@code ACTION_MOVE} sample (HAT axes, left stick with deadzone
     * and hysteresis, and L/R analog triggers with Schmitt gate).
     */
    EffectTape onJoystickMove(
            final float rawHatX,
            final float rawHatY,
            final float rawStickX,
            final float rawStickY,
            final float rawFlatX,
            final float rawFlatY,
            final float rawLeftTrigger,
            final float rawRightTrigger,
            final long eventTimeMs) {
        final EffectTape tape = acquireTape();
        final float hatX = sanitizeAxis(rawHatX);
        final float hatY = sanitizeAxis(rawHatY);
        final int nextHat;
        if (Math.abs(hatX) >= HAT_THRESHOLD && Math.abs(hatX) >= Math.abs(hatY)) {
            nextHat = hatX < 0f ? KEY_DPAD_LEFT : KEY_DPAD_RIGHT;
        } else if (Math.abs(hatY) >= HAT_THRESHOLD) {
            nextHat = hatY < 0f ? KEY_DPAD_UP : KEY_DPAD_DOWN;
        } else {
            nextHat = KEY_UNKNOWN;
        }
        if (nextHat != mHatDirection) {
            mHatDirection = nextHat;
            if (nextHat != KEY_UNKNOWN) {
                mModality = MODALITY_JOYSTICK;
                if (isRecentDpadMatch(nextHat, eventTimeMs)) {
                    mLastDpadKeyTimeMs = -1L;
                    tape.append(OP_CONSUME_NOOP, CONSUME_REASON_DEDUPED, nextHat);
                } else {
                    tape.append(OP_NAVIGATE, nextHat, SOURCE_HAT);
                }
            }
        }

        final float x = sanitizeAxis(rawStickX);
        final float y = sanitizeAxis(rawStickY);
        final float flatX = sanitizeFlat(rawFlatX);
        final float flatY = sanitizeFlat(rawFlatY);
        final float engageX =
                Math.min(0.95f, Math.max(flatX * STICK_FLAT_ENGAGE_MULT, STICK_ENGAGE_MIN));
        final float releaseX =
                Math.min(engageX, Math.max(flatX * STICK_FLAT_RELEASE_MULT, STICK_RELEASE_MIN));
        final float engageY =
                Math.min(0.95f, Math.max(flatY * STICK_FLAT_ENGAGE_MULT, STICK_ENGAGE_MIN));
        final float releaseY =
                Math.min(engageY, Math.max(flatY * STICK_FLAT_RELEASE_MULT, STICK_RELEASE_MIN));
        final int candidate = resolveStickDirection(x, y, engageX, engageY);
        if (mStickDirection != KEY_UNKNOWN) {
            if (candidate != KEY_UNKNOWN && candidate != mStickDirection) {
                if (mStickRepeatScheduled) {
                    mStickRepeatScheduled = false;
                    tape.append(OP_CANCEL_STICK_REPEAT, 0, 0);
                }
                mModality = MODALITY_JOYSTICK;
                mStickDirection = candidate;
                tape.append(OP_NAVIGATE, candidate, SOURCE_STICK);
            } else if (!isStickHeld(mStickDirection, x, y, releaseX, releaseY)) {
                mStickDirection = KEY_UNKNOWN;
                if (mStickRepeatScheduled) {
                    mStickRepeatScheduled = false;
                    tape.append(OP_CANCEL_STICK_REPEAT, 0, 0);
                }
            } else {
                tape.append(OP_CONSUME_NOOP, CONSUME_REASON_STICK_HELD, mStickDirection);
            }
        } else if (candidate != KEY_UNKNOWN) {
            mModality = MODALITY_JOYSTICK;
            mStickDirection = candidate;
            tape.append(OP_NAVIGATE, candidate, SOURCE_STICK);
        }

        final float leftTrigger = sanitizeAxis(rawLeftTrigger);
        if (mLeftTriggerEngaged) {
            if (leftTrigger <= TRIGGER_RELEASE) {
                mLeftTriggerEngaged = false;
            }
        } else if (leftTrigger >= TRIGGER_ENGAGE) {
            mLeftTriggerEngaged = true;
            mModality = MODALITY_JOYSTICK;
            tape.append(OP_NAVIGATE, KEY_PAGE_UP, SOURCE_TRIGGER);
        }

        final float rightTrigger = sanitizeAxis(rawRightTrigger);
        if (mRightTriggerEngaged) {
            if (rightTrigger <= TRIGGER_RELEASE) {
                mRightTriggerEngaged = false;
            }
        } else if (rightTrigger >= TRIGGER_ENGAGE) {
            mRightTriggerEngaged = true;
            mModality = MODALITY_JOYSTICK;
            tape.append(OP_NAVIGATE, KEY_PAGE_DOWN, SOURCE_TRIGGER);
        }
        return tape;
    }

    /** Marks stick repeat as armed after an initial or repeated stick navigation succeeded. */
    void markStickRepeatScheduled(final boolean scheduled) {
        mStickRepeatScheduled = scheduled && mStickDirection != KEY_UNKNOWN;
    }

    /** Handles one scheduled joystick left-stick repeat timer firing. */
    EffectTape onStickRepeatTick(final boolean hostEnabled, final boolean hostAttached) {
        final EffectTape tape = acquireTape();
        mStickRepeatScheduled = false;
        if (mStickDirection == KEY_UNKNOWN || !hostEnabled || !hostAttached) {
            mStickDirection = KEY_UNKNOWN;
            tape.append(OP_CANCEL_STICK_REPEAT, 0, 0);
            return tape;
        }
        tape.append(OP_NAVIGATE, mStickDirection, SOURCE_STICK);
        return tape;
    }

    /**
     * Evaluates a wheel, touchpad, or rotary encoder scroll-axis event with fractional pixel
     * accumulation scoped to {@code (deviceId, source, axis)}.
     */
    EffectTape onScrollAxis(
            final int deviceId,
            final int source,
            final int axis,
            final double signedUnits,
            final float scale,
            final boolean canScrollInDir) {
        final EffectTape tape = acquireTape();
        if (signedUnits == 0.0
                || Double.isNaN(signedUnits)
                || Double.isInfinite(signedUnits)
                || !(scale > 0f)
                || Float.isInfinite(scale)) {
            return tape;
        }
        if (!canScrollInDir) {
            mScrollFraction = 0.0;
            return tape;
        }
        if (deviceId != mScrollDevice || source != mScrollSource || axis != mScrollAxis) {
            mScrollFraction = 0.0;
            mScrollDevice = deviceId;
            mScrollSource = source;
            mScrollAxis = axis;
        }
        mModality = MODALITY_SCROLL_AXIS;
        final double distance = signedUnits * scale + mScrollFraction;
        final int pixels =
                (int) Math.max(-Integer.MAX_VALUE, Math.min(Integer.MAX_VALUE, distance));
        mScrollFraction = Math.abs(distance) > Integer.MAX_VALUE ? 0.0 : distance - pixels;
        if (pixels == 0) {
            tape.append(OP_CONSUME_NOOP, CONSUME_REASON_SUBPIXEL_ACCUMULATED, 0);
            return tape;
        }
        tape.append(OP_SCROLL_PIXELS, pixels, 0);
        return tape;
    }

    /** Resets fractional scroll remainder when the host could not consume the full pixel delta. */
    void recordScrollApplied(final int requestedPixels, final int appliedPixels) {
        if (appliedPixels != requestedPixels) {
            mScrollFraction = 0.0;
        }
    }

    EffectTape onTouchDown(final int pointerId) {
        final EffectTape tape = acquireTape();
        mModality = MODALITY_TOUCH;
        mTouchActive = true;
        mActiveTouchPointerId = pointerId;
        mSwallowKeyCode = KEY_UNKNOWN;
        resetNavRepeatState();
        if (mStickDirection != KEY_UNKNOWN || mStickRepeatScheduled) {
            mStickDirection = KEY_UNKNOWN;
            mStickRepeatScheduled = false;
            tape.append(OP_CANCEL_STICK_REPEAT, 0, 0);
        }
        if (hasActiveConfirmPress()) {
            clearConfirmPressInternal();
            tape.append(OP_CLEAR_CONFIRM_PRESS, 0, 0);
        }
        return tape;
    }

    EffectTape onTouchMove(final int pointerId) {
        final EffectTape tape = acquireTape();
        if (!mTouchActive) {
            mTouchActive = true;
            mActiveTouchPointerId = pointerId;
            mModality = MODALITY_TOUCH;
        }
        return tape;
    }

    EffectTape onTouchEnd(final int pointerId, final boolean canceled) {
        final EffectTape tape = acquireTape();
        if (canceled || pointerId == mActiveTouchPointerId || mActiveTouchPointerId == -1) {
            mTouchActive = false;
            mActiveTouchPointerId = -1;
        }
        return tape;
    }

    /**
     * Evaluates a confirm key down/repeat event bound to an owned {@code (rowToken, bindGen)}
     * identity.
     */
    EffectTape onConfirmKeyDown(
            final int keyCode,
            final int repeatCount,
            final boolean isLongPress,
            final long rowToken,
            final int bindGen) {
        final EffectTape tape = acquireTape();
        if (!isConfirmKey(keyCode)) {
            return tape;
        }
        if (repeatCount == 0) {
            if (rowToken == NO_ROW_TOKEN) {
                return tape;
            }
            if (hasActiveConfirmPress()) {
                clearConfirmPressInternal();
                tape.append(OP_CLEAR_CONFIRM_PRESS, 0, 0);
            }
            mModality = MODALITY_DPAD;
            mConfirmKeyCode = keyCode;
            mConfirmRowToken = rowToken;
            mConfirmBindGen = bindGen;
            mConfirmLongPressed = false;
            mSwallowKeyCode = keyCode;
            tape.append(OP_CONFIRM_PRESS_START, keyCode, bindGen);
            return tape;
        }
        if (mConfirmKeyCode == keyCode && hasActiveConfirmPress()) {
            if (isLongPress && !mConfirmLongPressed) {
                mConfirmLongPressed = true;
                tape.append(OP_CONFIRM_LONG_PRESS, keyCode, mConfirmBindGen);
            } else {
                tape.append(OP_CONSUME_NOOP, CONSUME_REASON_CONFIRM_REPEAT, keyCode);
            }
        }
        return tape;
    }

    /**
     * Evaluates a confirm key up event, emitting {@link #OP_CONFIRM_CLICK} only when the live
     * target still matches the owned {@code (rowToken, bindGen)} token captured on key down.
     */
    EffectTape onConfirmKeyUp(
            final int keyCode,
            final boolean tracked,
            final boolean canceled,
            final long liveRowToken,
            final int liveBindGen) {
        final EffectTape tape = acquireTape();
        if (!isConfirmKey(keyCode) || mConfirmKeyCode != keyCode) {
            if (consumeSwallowedKeyUp(keyCode)) {
                tape.append(OP_CONSUME_NOOP, CONSUME_REASON_SWALLOWED_UP, keyCode);
            }
            return tape;
        }
        final boolean tokenMatches =
                liveRowToken != NO_ROW_TOKEN
                        && liveRowToken == mConfirmRowToken
                        && liveBindGen == mConfirmBindGen;
        final boolean longPressed = mConfirmLongPressed;
        clearConfirmPressInternal();
        if (mSwallowKeyCode == keyCode) {
            mSwallowKeyCode = KEY_UNKNOWN;
        }
        tape.append(OP_CLEAR_CONFIRM_PRESS, 0, 0);
        if (tracked && !canceled && !longPressed && tokenMatches) {
            tape.append(OP_CONFIRM_CLICK, keyCode, liveBindGen);
        }
        return tape;
    }

    /**
     * Responds to a {@link HostLifecycleHub} event, cancelling transient input latches cleanly
     * while honoring {@link #isInSelfMoveTransaction()} during self-initiated focus moves.
     */
    EffectTape onLifecycleEvent(final int event) {
        final EffectTape tape = acquireTape();
        if (event == HostLifecycleHub.EVENT_FOCUS_CHANGED && mSelfMoveDepth > 0) {
            return tape;
        }
        switch (event) {
            case HostLifecycleHub.EVENT_DETACHED:
            case HostLifecycleHub.EVENT_WINDOW_FOCUS_LOST:
            case HostLifecycleHub.EVENT_INTERACTION_CANCELLED:
            case HostLifecycleHub.EVENT_GRID_REFLOW:
            case HostLifecycleHub.EVENT_ADAPTER_REPLACED:
            case HostLifecycleHub.EVENT_DATASET_CHANGED:
                if (mStickDirection != KEY_UNKNOWN || mStickRepeatScheduled) {
                    tape.append(OP_CANCEL_STICK_REPEAT, 0, 0);
                }
                if (hasActiveConfirmPress()) {
                    tape.append(OP_CLEAR_CONFIRM_PRESS, 0, 0);
                }
                reset();
                break;
            case HostLifecycleHub.EVENT_FOCUS_CHANGED:
                if (hasActiveConfirmPress()) {
                    clearConfirmPressInternal();
                    tape.append(OP_CLEAR_CONFIRM_PRESS, 0, 0);
                }
                resetNavRepeatState();
                break;
            case HostLifecycleHub.EVENT_STOP_SCROLL:
                mScrollFraction = 0.0;
                break;
            default:
                break;
        }
        return tape;
    }

    void reset() {
        mScrollFraction = 0.0;
        mStickDirection = KEY_UNKNOWN;
        mStickRepeatScheduled = false;
        mHatDirection = KEY_UNKNOWN;
        mLeftTriggerEngaged = false;
        mRightTriggerEngaged = false;
        mLastHatKeyCode = KEY_UNKNOWN;
        mLastHatTimeMs = -1L;
        mLastDpadKeyCode = KEY_UNKNOWN;
        mLastDpadKeyTimeMs = -1L;
        mSwallowKeyCode = KEY_UNKNOWN;
        mTouchActive = false;
        mActiveTouchPointerId = -1;
        resetNavRepeatState();
        clearConfirmPressInternal();
    }

    private void resetNavRepeatState() {
        mLastNavRepeatKeyCode = KEY_UNKNOWN;
        mLastNavRepeatEventTimeMs = -1L;
    }

    private void clearConfirmPressInternal() {
        mConfirmKeyCode = KEY_UNKNOWN;
        mConfirmRowToken = NO_ROW_TOKEN;
        mConfirmBindGen = NO_BIND_GEN;
        mConfirmLongPressed = false;
    }

    private boolean isRecentHatMatch(final int keyCode, final long eventTimeMs) {
        return mLastHatKeyCode == keyCode
                && mLastHatTimeMs >= 0L
                && eventTimeMs >= mLastHatTimeMs
                && (eventTimeMs - mLastHatTimeMs) <= HAT_DPAD_DEDUPE_MS;
    }

    private boolean isRecentDpadMatch(final int keyCode, final long eventTimeMs) {
        return mLastDpadKeyCode == keyCode
                && mLastDpadKeyTimeMs >= 0L
                && eventTimeMs >= mLastDpadKeyTimeMs
                && (eventTimeMs - mLastDpadKeyTimeMs) <= HAT_DPAD_DEDUPE_MS;
    }

    static boolean isDirectionalKey(final int keyCode) {
        return keyCode == KEY_DPAD_LEFT
                || keyCode == KEY_DPAD_RIGHT
                || keyCode == KEY_DPAD_UP
                || keyCode == KEY_DPAD_DOWN;
    }

    static boolean isPageOrBoundaryKey(final int keyCode) {
        return keyCode == KEY_PAGE_UP
                || keyCode == KEY_PAGE_DOWN
                || keyCode == KEY_BUTTON_L1
                || keyCode == KEY_BUTTON_R1
                || keyCode == KEY_CHANNEL_UP
                || keyCode == KEY_CHANNEL_DOWN
                || keyCode == KEY_MOVE_HOME
                || keyCode == KEY_MOVE_END;
    }

    static boolean isNavigationKey(final int keyCode) {
        return isDirectionalKey(keyCode) || isPageOrBoundaryKey(keyCode);
    }

    static boolean isConfirmKey(final int keyCode) {
        return keyCode == KEY_DPAD_CENTER
                || keyCode == KEY_ENTER
                || keyCode == KEY_NUMPAD_ENTER
                || keyCode == KEY_BUTTON_A;
    }

    private static float sanitizeAxis(final float value) {
        return Float.isFinite(value) ? value : 0f;
    }

    private static float sanitizeFlat(final float value) {
        return Float.isFinite(value) && value > 0f ? value : 0f;
    }

    static int resolveStickDirection(
            final float x, final float y, final float engageX, final float engageY) {
        final float absX = Math.abs(x);
        final float absY = Math.abs(y);
        if (absX >= engageX && absX >= absY * STICK_DOMINANT_RATIO) {
            return x < 0f ? KEY_DPAD_LEFT : KEY_DPAD_RIGHT;
        }
        if (absY >= engageY && absY >= absX * STICK_DOMINANT_RATIO) {
            return y < 0f ? KEY_DPAD_UP : KEY_DPAD_DOWN;
        }
        return KEY_UNKNOWN;
    }

    static boolean isStickHeld(
            final int direction,
            final float x,
            final float y,
            final float releaseX,
            final float releaseY) {
        switch (direction) {
            case KEY_DPAD_LEFT:
                return x <= -releaseX;
            case KEY_DPAD_RIGHT:
                return x >= releaseX;
            case KEY_DPAD_UP:
                return y <= -releaseY;
            case KEY_DPAD_DOWN:
                return y >= releaseY;
            default:
                return false;
        }
    }
}
