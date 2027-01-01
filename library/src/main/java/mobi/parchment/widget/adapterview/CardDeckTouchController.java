// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Adapter;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Objects;
import mobi.parchment.R;

/**
 * Interactive 2D swipe-peel and wallet-focus touch controller for {@link AbstractAdapterView} card
 * decks.
 *
 * <p>Attach this controller to any {@link AbstractAdapterView} (such as a {@code ListView} paired
 * with {@link CardTransformPresets#cardDeckStack()}) to enable 2D drag-to-peel with rotational
 * torque on the frontmost card, live scaling of the underlying card, distance- and velocity-gated
 * off-screen dismissal with an O(1) bounded undo stack, critically damped zero-overshoot spring
 * snap-back on cancel, Apple Wallet tap-background-card-to-focus via {@link #bringToFront(int)},
 * reduced-motion instant cuts, and accessibility swipe/undo actions.
 */
public final class CardDeckTouchController implements AutoCloseable {

    /** Default normalized displacement threshold required to commit a swipe ({@code 0.38f}). */
    public static final float DEFAULT_DISMISS_THRESHOLD_FRACTION =
            CardDeckStateMachine.DEFAULT_DISMISS_THRESHOLD_FRACTION;

    /** Default maximum rotational torque tilt in degrees during horizontal drags ({@code 16f}). */
    public static final float DEFAULT_MAX_TILT_DEGREES =
            CardDeckStateMachine.DEFAULT_MAX_TILT_DEGREES;

    /** Default scale delta applied to the underlying card as the top card peels ({@code 0.06f}). */
    public static final float DEFAULT_UNDERLYING_SCALE_STEP =
            CardDeckStateMachine.DEFAULT_UNDERLYING_SCALE_STEP;

    /** Default O(1) bounded undo history capacity ({@code 64}). */
    public static final int DEFAULT_UNDO_CAPACITY = 64;

    private static final String KEY_UNDO_POSITIONS = "parchment.card_deck.undo_positions";
    private static final String KEY_UNDO_ITEM_IDS = "parchment.card_deck.undo_item_ids";
    private static final String KEY_UNDO_DIRECTIONS = "parchment.card_deck.undo_directions";
    private static final String KEY_FOCUSED_POSITION = "parchment.card_deck.focused_position";
    private static final SwipeDirection[] DIRECTIONS_BY_CODE = SwipeDirection.values();
    private static final int[] DISMISS_ACTION_IDS = {
        0,
        R.id.parchment_card_deck_dismiss_left,
        R.id.parchment_card_deck_dismiss_right,
        R.id.parchment_card_deck_dismiss_up,
        R.id.parchment_card_deck_dismiss_down
    };
    private static final int[] DISMISS_LABEL_IDS = {
        0,
        R.string.parchment_card_deck_dismiss_left,
        R.string.parchment_card_deck_dismiss_right,
        R.string.parchment_card_deck_dismiss_up,
        R.string.parchment_card_deck_dismiss_down
    };

    /** Cardinal swipe directions recognized by {@link CardDeckTouchController}. */
    public enum SwipeDirection {
        /** No active or committed swipe direction. */
        NONE,
        /** Swipe toward the left edge. */
        LEFT,
        /** Swipe toward the right edge. */
        RIGHT,
        /** Swipe toward the top edge. */
        UP,
        /** Swipe toward the bottom edge. */
        DOWN
    }

    /** Immutable record of one dismissed card stored in the controller's bounded undo stack. */
    public static final class DismissedCard {
        private final int mPosition;
        private final long mItemId;
        private final SwipeDirection mDirection;

        DismissedCard(
                final int position, final long itemId, @NonNull final SwipeDirection direction) {
            mPosition = position;
            mItemId = itemId;
            mDirection = Objects.requireNonNull(direction, "direction");
        }

        /**
         * Returns the adapter position of the dismissed card at dismissal time.
         *
         * @return adapter position
         */
        public int getPosition() {
            return mPosition;
        }

        /**
         * Returns the adapter item ID of the dismissed card.
         *
         * @return adapter item ID, or {@link AbstractAdapterView#INVALID_ROW_ID}
         */
        public long getItemId() {
            return mItemId;
        }

        /**
         * Returns the swipe direction in which the card was dismissed.
         *
         * @return non-null {@link SwipeDirection}
         */
        @NonNull
        public SwipeDirection getDirection() {
            return mDirection;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) return true;
            if (!(other instanceof DismissedCard)) return false;
            final DismissedCard that = (DismissedCard) other;
            return mPosition == that.mPosition
                    && mItemId == that.mItemId
                    && mDirection == that.mDirection;
        }

        @Override
        public int hashCode() {
            int result = mPosition;
            result = 31 * result + (int) (mItemId ^ (mItemId >>> 32));
            return 31 * result + mDirection.hashCode();
        }

        @NonNull
        @Override
        public String toString() {
            return "DismissedCard{position="
                    + mPosition
                    + ", itemId="
                    + mItemId
                    + ", direction="
                    + mDirection
                    + '}';
        }
    }

    /** Receives live normalized 2D swipe progress updates during drags and settle animations. */
    public interface OnSwipeProgressListener {
        /**
         * Called whenever the active card's normalized swipe progress changes.
         *
         * @param position adapter position of the card being swiped
         * @param swipeProgressX horizontal progress normalized to {@code [-1f, 1f]}
         * @param swipeProgressY vertical progress normalized to {@code [-1f, 1f]}
         * @param direction dominant active {@link SwipeDirection}
         */
        void onSwipeProgress(
                int position,
                float swipeProgressX,
                float swipeProgressY,
                @NonNull SwipeDirection direction);
    }

    /** Receives notification when a card completes dismissal. */
    public interface OnCardDismissedListener {
        /**
         * Called after a card is dismissed interactively, programmatically, or via accessibility.
         *
         * @param position adapter position of the dismissed card
         * @param itemId adapter item ID of the dismissed card
         * @param direction committed {@link SwipeDirection}
         */
        void onCardDismissed(int position, long itemId, @NonNull SwipeDirection direction);
    }

    /** Receives notification when {@link #undoLastDismiss()} restores a dismissed card. */
    public interface OnCardUndoListener {
        /**
         * Called when the most recently dismissed card is popped from the undo stack.
         *
         * @param position adapter position recorded at dismissal time
         * @param itemId adapter item ID recorded at dismissal time
         * @param previousDirection swipe direction from the undone dismissal
         */
        void onCardUndo(int position, long itemId, @NonNull SwipeDirection previousDirection);
    }

    /** Receives notification when a card is brought to the front of the deck. */
    public interface OnCardFocusListener {
        /**
         * Called when {@link #bringToFront(int)} or a background-card tap focuses {@code position}.
         *
         * @param position adapter position brought to the front
         * @param itemId adapter item ID of the focused card
         */
        void onCardFocused(int position, long itemId);
    }

    private final CardDeckStateMachine mState;
    final CardDeckEngine mEngine;
    boolean mTapBackgroundToFocusEnabled = true;
    boolean mKeyboardControlEnabled = true;
    OnSwipeProgressListener mOnSwipeProgressListener;
    OnCardDismissedListener mOnCardDismissedListener;
    OnCardUndoListener mOnCardUndoListener;
    OnCardFocusListener mOnCardFocusListener;

    /** Creates a card deck controller with {@link #DEFAULT_UNDO_CAPACITY}. */
    public CardDeckTouchController() {
        this(DEFAULT_UNDO_CAPACITY);
    }

    /**
     * Creates a card deck controller with a bounded O(1) undo ring buffer of capacity {@code
     * undoCapacity}.
     *
     * @param undoCapacity nonnegative maximum number of dismissed cards retained for undo
     * @throws IllegalArgumentException if {@code undoCapacity} is negative
     */
    public CardDeckTouchController(final int undoCapacity) {
        mState = new CardDeckStateMachine(undoCapacity);
        mEngine = new CardDeckEngine(this, mState);
    }

    /**
     * Attaches this controller to {@code host}, intercepting 2D swipe-peel gestures on the
     * frontmost card and registering card-deck accessibility actions.
     *
     * @param host non-null {@link AbstractAdapterView} deck host
     * @throws NullPointerException if {@code host} is {@code null}
     */
    @MainThread
    public void attach(@NonNull final AbstractAdapterView<?, ?> host) {
        Objects.requireNonNull(host, "host");
        mEngine.attach(host);
    }

    /** Detaches this controller from its current host and cancels any in-flight interaction. */
    @MainThread
    public void detach() {
        mEngine.detach();
    }

    /** Alias for {@link #detach()} supporting try-with-resources cleanup. */
    @Override
    @MainThread
    public void close() {
        mEngine.detach();
    }

    /**
     * Returns whether this controller is currently attached to an {@link AbstractAdapterView}.
     *
     * @return {@code true} if attached
     */
    public boolean isAttached() {
        return mEngine.mHost != null;
    }

    /**
     * Sets the normalized displacement threshold in {@code (0f, 1f]} required to commit a swipe.
     *
     * @param fraction fraction of card width or height in {@code (0f, 1f]}
     */
    public void setDismissThresholdFraction(final float fraction) {
        if (!Float.isFinite(fraction) || fraction <= 0f || fraction > 1f) {
            throw new IllegalArgumentException("dismissThresholdFraction must be in (0, 1]");
        }
        mState.mDismissThresholdFraction = fraction;
    }

    /**
     * Returns the normalized displacement threshold required to commit a swipe.
     *
     * @return threshold fraction in {@code (0f, 1f]}
     */
    public float getDismissThresholdFraction() {
        return mState.mDismissThresholdFraction;
    }

    /**
     * Sets the maximum rotational torque tilt in degrees applied during horizontal swipes.
     *
     * @param degrees finite tilt angle in {@code [0f, 90f]}
     */
    public void setMaxTiltDegrees(final float degrees) {
        if (!Float.isFinite(degrees) || degrees < 0f || degrees > 90f) {
            throw new IllegalArgumentException("maxTiltDegrees must be in [0, 90]");
        }
        mState.mMaxTiltDegrees = degrees;
    }

    /**
     * Returns the maximum rotational torque tilt in degrees.
     *
     * @return maximum tilt in degrees
     */
    public float getMaxTiltDegrees() {
        return mState.mMaxTiltDegrees;
    }

    /**
     * Sets the scale reduction step applied to the underlying card at rest and interpolated back to
     * {@code 1f} as the front card peels away.
     *
     * @param scaleStep finite scale step in {@code [0f, 0.5f]}
     */
    public void setUnderlyingScaleStep(final float scaleStep) {
        if (!Float.isFinite(scaleStep) || scaleStep < 0f || scaleStep > 0.5f) {
            throw new IllegalArgumentException("underlyingScaleStep must be in [0, 0.5]");
        }
        mState.mUnderlyingScaleStep = scaleStep;
    }

    /**
     * Returns the underlying card scale step.
     *
     * @return scale step in {@code [0f, 0.5f]}
     */
    public float getUnderlyingScaleStep() {
        return mState.mUnderlyingScaleStep;
    }

    /**
     * Sets the throw velocity threshold in pixels per second required to commit a fast fling swipe.
     *
     * @param velocityPxPerSecond positive finite velocity threshold in pixels per second
     */
    public void setDismissVelocityThresholdPxPerSecond(final float velocityPxPerSecond) {
        if (!Float.isFinite(velocityPxPerSecond) || velocityPxPerSecond <= 0f) {
            throw new IllegalArgumentException(
                    "dismissVelocityThresholdPxPerSecond must be finite and positive");
        }
        mState.mDismissVelocityThresholdPxPerSec = velocityPxPerSecond;
        mState.mHasCustomVelocityThreshold = true;
    }

    /**
     * Returns the throw velocity threshold in pixels per second.
     *
     * @return velocity threshold in pixels per second
     */
    public float getDismissVelocityThresholdPxPerSecond() {
        return mState.mDismissVelocityThresholdPxPerSec;
    }

    /**
     * Configures which cardinal directions may commit a card dismissal.
     *
     * @param left {@code true} to allow {@link SwipeDirection#LEFT}
     * @param right {@code true} to allow {@link SwipeDirection#RIGHT}
     * @param up {@code true} to allow {@link SwipeDirection#UP}
     * @param down {@code true} to allow {@link SwipeDirection#DOWN}
     */
    public void setAllowedDirections(
            final boolean left, final boolean right, final boolean up, final boolean down) {
        mState.setAllowedDirections(left, right, up, down);
    }

    /**
     * Returns whether {@code direction} is currently allowed to dismiss a card.
     *
     * @param direction cardinal direction to query
     * @return {@code true} if allowed
     */
    public boolean isDirectionAllowed(@NonNull final SwipeDirection direction) {
        Objects.requireNonNull(direction, "direction");
        return mState.isDirectionAllowed(direction.ordinal());
    }

    /**
     * Enables or disables Apple Wallet tap-background-card-to-focus behavior. Enabled by default.
     *
     * @param enabled {@code true} to call {@link #bringToFront(int)} when a non-frontmost card is
     *     tapped
     */
    public void setTapBackgroundToFocusEnabled(final boolean enabled) {
        mTapBackgroundToFocusEnabled = enabled;
    }

    /**
     * Returns whether tapping a background card brings it to the front.
     *
     * @return {@code true} if tap-background-to-focus is enabled
     */
    public boolean isTapBackgroundToFocusEnabled() {
        return mTapBackgroundToFocusEnabled;
    }

    /**
     * Enables or disables D-pad, keyboard, and gamepad deck controls ({@code DPAD_LEFT/RIGHT/UP/
     * DOWN} and {@code BUTTON_X} to dismiss along allowed directions; {@code BUTTON_B}/{@code DEL}
     * to undo when undo history is non-empty). Enabled by default.
     *
     * @param enabled {@code true} to handle D-pad/keyboard/gamepad deck controls
     */
    public void setKeyboardControlEnabled(final boolean enabled) {
        mKeyboardControlEnabled = enabled;
    }

    /**
     * Returns whether D-pad, keyboard, and gamepad deck controls are enabled.
     *
     * @return {@code true} when keyboard and D-pad deck controls are enabled
     */
    public boolean isKeyboardControlEnabled() {
        return mKeyboardControlEnabled;
    }

    /**
     * Registers or clears the listener notified of live 2D swipe progress.
     *
     * @param listener swipe progress listener, or {@code null} to clear
     */
    public void setOnSwipeProgressListener(@Nullable final OnSwipeProgressListener listener) {
        mOnSwipeProgressListener = listener;
    }

    /**
     * Registers or clears the listener notified when a card dismissal commits.
     *
     * @param listener dismissal listener, or {@code null} to clear
     */
    public void setOnCardDismissedListener(@Nullable final OnCardDismissedListener listener) {
        mOnCardDismissedListener = listener;
    }

    /**
     * Registers or clears the listener notified when {@link #undoLastDismiss()} restores a card.
     *
     * @param listener undo listener, or {@code null} to clear
     */
    public void setOnCardUndoListener(@Nullable final OnCardUndoListener listener) {
        mOnCardUndoListener = listener;
    }

    /**
     * Registers or clears the listener notified when a card is brought to the front.
     *
     * @param listener focus listener, or {@code null} to clear
     */
    public void setOnCardFocusListener(@Nullable final OnCardFocusListener listener) {
        mOnCardFocusListener = listener;
    }

    /**
     * Returns the latest horizontal swipe progress in {@code [-1f, 1f]}.
     *
     * @return horizontal swipe progress in {@code [-1f, 1f]}
     */
    public float getSwipeProgressX() {
        return mState.mSwipeProgressX;
    }

    /**
     * Returns the latest vertical swipe progress in {@code [-1f, 1f]}.
     *
     * @return vertical swipe progress in {@code [-1f, 1f]}
     */
    public float getSwipeProgressY() {
        return mState.mSwipeProgressY;
    }

    /**
     * Returns whether the user is currently dragging the frontmost card.
     *
     * @return {@code true} during an active 2D drag
     */
    public boolean isDragging() {
        return mState.mState == CardDeckStateMachine.STATE_DRAGGING;
    }

    /**
     * Returns whether a snap-back spring or off-screen dismiss animation is currently running.
     *
     * @return {@code true} while animating
     */
    public boolean isAnimating() {
        return mState.mState == CardDeckStateMachine.STATE_SNAPPING_BACK
                || mState.mState == CardDeckStateMachine.STATE_DISMISSING;
    }

    /**
     * Returns the most recent adapter position brought to the front via {@link #bringToFront(int)},
     * or {@link AbstractAdapterView#INVALID_POSITION} if none has been focused.
     *
     * @return focused adapter position, or {@link AbstractAdapterView#INVALID_POSITION}
     */
    public int getFocusedPosition() {
        return mState.mFocusedPosition;
    }

    /**
     * Returns whether at least one dismissed card is available to undo.
     *
     * @return {@code true} if {@link #undoLastDismiss()} can restore a card
     */
    public boolean canUndo() {
        return mState.mUndoSize > 0;
    }

    /**
     * Returns the current number of dismissed entries stored in the bounded undo stack.
     *
     * @return number of undoable dismissals
     */
    public int getDismissedCount() {
        return mState.mUndoSize;
    }

    /**
     * Returns the maximum number of dismissed entries retained by the undo stack.
     *
     * @return bounded undo stack capacity
     */
    public int getUndoCapacity() {
        return mState.mUndoCapacity;
    }

    /** Clears all stored entries in the undo history without invoking listeners. */
    @MainThread
    public void clearUndoHistory() {
        mState.clearUndoHistory();
    }

    /**
     * Captures this controller's ordered undo stack and focused position into a {@link Bundle} for
     * configuration changes or process state restoration.
     *
     * @return non-null {@link Bundle} containing serialized deck undo history and focus state
     */
    @NonNull
    @MainThread
    public Bundle saveState() {
        final Bundle out = new Bundle();
        final int size = mState.mUndoSize;
        final int[] positions = new int[size];
        final long[] itemIds = new long[size];
        final int[] directionOrdinals = new int[size];
        mState.copyUndoSnapshot(positions, itemIds, directionOrdinals);
        out.putIntArray(KEY_UNDO_POSITIONS, positions);
        out.putLongArray(KEY_UNDO_ITEM_IDS, itemIds);
        out.putIntArray(KEY_UNDO_DIRECTIONS, directionOrdinals);
        out.putInt(KEY_FOCUSED_POSITION, mState.mFocusedPosition);
        return out;
    }

    /**
     * Restores the ordered undo stack and focused position previously captured by {@link
     * #saveState()}.
     *
     * @param state saved state bundle produced by {@link #saveState()}, or {@code null}
     */
    @MainThread
    public void restoreState(@Nullable final Bundle state) {
        if (state == null) return;
        mState.restoreUndoSnapshot(
                state.getInt(KEY_FOCUSED_POSITION, AbstractAdapterView.INVALID_POSITION),
                state.getIntArray(KEY_UNDO_POSITIONS),
                state.getLongArray(KEY_UNDO_ITEM_IDS),
                state.getIntArray(KEY_UNDO_DIRECTIONS));
    }

    /**
     * Cancels any active drag, snap-back, or in-flight dismiss animation, restores card visual
     * baselines, releases transform leases, and emits neutral swipe progress without firing {@link
     * OnCardDismissedListener}.
     */
    @MainThread
    public void cancelActiveInteraction() {
        mEngine.cancelActiveInteraction();
    }

    /**
     * Programmatically dismisses the frontmost card in {@code direction}.
     *
     * @param direction non-null target {@link SwipeDirection} (must not be {@link
     *     SwipeDirection#NONE})
     * @return {@code true} if dismissal was started or committed, {@code false} otherwise
     */
    @MainThread
    public boolean dismiss(@NonNull final SwipeDirection direction) {
        Objects.requireNonNull(direction, "direction");
        return mEngine.dismiss(direction);
    }

    /**
     * Pops and restores the most recently dismissed card from the O(1) bounded undo stack,
     * refreshes host layout/motion, and notifies {@link OnCardUndoListener}.
     *
     * @return popped {@link DismissedCard} record, or {@code null} if the undo stack is empty
     */
    @Nullable
    @MainThread
    public DismissedCard undoLastDismiss() {
        return mEngine.undoLastDismiss();
    }

    /**
     * Brings the card at {@code position} to the front of the deck (Apple Wallet focus behavior)
     * and notifies {@link OnCardFocusListener}.
     *
     * @param position target adapter position
     * @return {@code true} if the position was valid and focused, {@code false} otherwise
     */
    @MainThread
    public boolean bringToFront(final int position) {
        return mEngine.bringToFront(position);
    }

    /**
     * Returns the accessibility action ID registered for dismissing the frontmost card in {@code
     * direction}, or {@code 0} for {@link SwipeDirection#NONE}.
     *
     * @param direction cardinal direction
     * @return unique accessibility action ID, or {@code 0} for {@link SwipeDirection#NONE}
     */
    public int getDismissActionId(@NonNull final SwipeDirection direction) {
        Objects.requireNonNull(direction, "direction");
        return DISMISS_ACTION_IDS[direction.ordinal()];
    }

    /**
     * Returns the accessibility action ID registered for {@link #undoLastDismiss()}.
     *
     * @return unique accessibility action ID for undo
     */
    public int getUndoActionId() {
        return R.id.parchment_card_deck_undo;
    }

    /**
     * Populates {@code info} with accessible swipe-dismiss and undo actions reflecting the
     * controller's currently allowed directions and undo state.
     *
     * @param info target {@link AccessibilityNodeInfo}
     */
    public void populateAccessibilityNodeInfo(@NonNull final AccessibilityNodeInfo info) {
        Objects.requireNonNull(info, "info");
        final AbstractAdapterView<?, ?> host = mEngine.mHost;
        if (host == null || !host.isEnabled()) return;
        if (findCardInZOrder(null) != null) {
            for (int dir = CardDeckStateMachine.DIR_LEFT;
                    dir <= CardDeckStateMachine.DIR_DOWN;
                    dir++) {
                if (mState.isDirectionAllowed(dir)) {
                    addA11yAction(host, info, DISMISS_ACTION_IDS[dir], DISMISS_LABEL_IDS[dir]);
                }
            }
            if (mState.mAllowedDirectionMask != 0) {
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_DISMISS);
            }
        }
        if (canUndo()) {
            addA11yAction(
                    host, info, R.id.parchment_card_deck_undo, R.string.parchment_card_deck_undo);
        }
    }

    private static void addA11yAction(
            final AbstractAdapterView<?, ?> host,
            final AccessibilityNodeInfo info,
            final int id,
            final int labelResId) {
        info.addAction(
                new AccessibilityNodeInfo.AccessibilityAction(
                        id, host.getResources().getText(labelResId)));
    }

    /**
     * Executes a card-deck accessibility action previously advertised by {@link
     * #populateAccessibilityNodeInfo(AccessibilityNodeInfo)}.
     *
     * @param action accessibility action ID
     * @return {@code true} if the action was handled
     */
    @MainThread
    public boolean performAccessibilityAction(final int action) {
        final AbstractAdapterView<?, ?> host = mEngine.mHost;
        if (host == null || !host.isEnabled()) return false;
        for (int dir = CardDeckStateMachine.DIR_LEFT; dir <= CardDeckStateMachine.DIR_DOWN; dir++) {
            if (action == DISMISS_ACTION_IDS[dir]) return dismiss(DIRECTIONS_BY_CODE[dir]);
        }
        if (action == AccessibilityNodeInfo.ACTION_DISMISS) {
            final int primary = mState.firstAllowedDirection();
            return primary != CardDeckStateMachine.DIR_NONE && dismiss(toSwipeDirection(primary));
        }
        return action == R.id.parchment_card_deck_undo && undoLastDismiss() != null;
    }

    boolean handleHostKeyEvent(@NonNull final KeyEvent event) {
        final AbstractAdapterView<?, ?> host = mEngine.mHost;
        final int keyCode = event.getKeyCode();
        final int action = event.getAction();
        if (action == KeyEvent.ACTION_UP && mEngine.mHandledKeyCode == keyCode) {
            mEngine.mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;
            return true;
        }
        if (!mKeyboardControlEnabled
                || host == null
                || !host.isEnabled()
                || action != KeyEvent.ACTION_DOWN
                || !event.hasNoModifiers()) {
            return false;
        }
        final View focused = host.findFocus();
        if (focused != null && focused.onCheckIsTextEditor()) return false;
        if (keyCode == KeyEvent.KEYCODE_BUTTON_B || keyCode == KeyEvent.KEYCODE_DEL) {
            if (event.getRepeatCount() == 0 && mState.mUndoSize > 0 && undoLastDismiss() != null) {
                host.playSoundEffect(SoundEffectConstants.CLICK);
                mEngine.mHandledKeyCode = keyCode;
                return true;
            }
            return false;
        }
        final SwipeDirection direction;
        final int focusDir;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_BUTTON_X:
                direction = SwipeDirection.LEFT;
                focusDir = View.FOCUS_LEFT;
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                direction = SwipeDirection.RIGHT;
                focusDir = View.FOCUS_RIGHT;
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                direction = SwipeDirection.UP;
                focusDir = View.FOCUS_UP;
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                direction = SwipeDirection.DOWN;
                focusDir = View.FOCUS_DOWN;
                break;
            default:
                return false;
        }
        if (!mState.isDirectionAllowed(direction.ordinal())) return false;
        if (event.getRepeatCount() > 0) {
            return mState.mState == CardDeckStateMachine.STATE_DISMISSING
                    || findCardInZOrder(null) != null;
        }
        if (dismiss(direction)) {
            host.mInputRouter.playNavigationSound(focusDir, false);
            mEngine.mHandledKeyCode = keyCode;
            return true;
        }
        return false;
    }

    boolean onHostTouchEvent(@NonNull final MotionEvent event) {
        final AbstractAdapterView<?, ?> host = mEngine.mHost;
        if (host == null || !host.isEnabled()) return false;
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) return mEngine.handleActionDown(host, event);
        final int st = mState.mState;
        if (st == CardDeckStateMachine.STATE_IDLE
                || st == CardDeckStateMachine.STATE_SNAPPING_BACK
                || st == CardDeckStateMachine.STATE_DISMISSING) {
            return false;
        }
        if (action == MotionEvent.ACTION_MOVE) return mEngine.handleActionMove(host, event);
        if (action == MotionEvent.ACTION_POINTER_DOWN) return mEngine.handlePointerDown();
        if (action == MotionEvent.ACTION_POINTER_UP) return mEngine.handlePointerUp(event);
        if (action == MotionEvent.ACTION_UP) return mEngine.handleActionUp(event);
        if (action == MotionEvent.ACTION_CANCEL) return mEngine.handleActionCancel();
        return st == CardDeckStateMachine.STATE_DRAGGING;
    }

    void applyDragVisuals(final float dx, final float dy, final boolean updateUnderlyingCard) {
        final View activeCard = mEngine.mActiveCard;
        if (activeCard == null) return;
        mState.computeDragMetrics(dx, dy, activeCard.getWidth(), activeCard.getHeight());
        activeCard.setTranslationX(mEngine.mBaseTranslationX + dx);
        activeCard.setTranslationY(mEngine.mBaseTranslationY + dy);
        activeCard.setRotation(mEngine.mBaseRotation + mState.mTiltDeg);
        final View nextCard = mEngine.mNextCard;
        if (updateUnderlyingCard && nextCard != null && nextCard.getParent() == mEngine.mHost) {
            final float p = mState.mUnderlyingProgress;
            final float step = mState.mUnderlyingScaleStep;
            final float baseX = mEngine.mNextBaseScaleX;
            final float baseY = mEngine.mNextBaseScaleY;
            final float endX = Math.max(baseX, Math.min(1f, baseX + step));
            final float endY = Math.max(baseY, Math.min(1f, baseY + step));
            nextCard.setScaleX(baseX + ((endX - baseX) * p));
            nextCard.setScaleY(baseY + ((endY - baseY) * p));
        }
        final OnSwipeProgressListener listener = mOnSwipeProgressListener;
        if (listener != null) {
            listener.onSwipeProgress(
                    mState.mActivePosition,
                    mState.mSwipeProgressX,
                    mState.mSwipeProgressY,
                    toSwipeDirection(mState.mReportedDirection));
        }
    }

    @Nullable
    View findCardInZOrder(@Nullable final View afterCard) {
        final AbstractAdapterView<?, ?> host = mEngine.mHost;
        if (host == null) return null;
        final LayoutManager<?> layout = host.sceneLayout();
        final View pinnedHeading = layout != null ? layout.getPinnedHeading() : null;
        final int childCount = host.getChildCount();
        final int[] order = host.mMotionHost.mHitTestRouter.acquireHitTestOrder(childCount);
        try {
            final int effectiveCount = Math.min(childCount, order.length);
            boolean seenTarget = afterCard == null;
            for (int i = effectiveCount - 1; i >= 0; i--) {
                final View child =
                        host.mMotionHost.mHitTestRouter.childAtOrderedIndex(
                                effectiveCount, order[i]);
                if (child == null
                        || child == pinnedHeading
                        || child.getVisibility() != View.VISIBLE
                        || mEngine.isParkedDismissedChild(child)) {
                    continue;
                }
                if (!seenTarget) {
                    if (child == afterCard) seenTarget = true;
                    continue;
                }
                if (host.getPositionForView(child) != AbstractAdapterView.INVALID_POSITION) {
                    return child;
                }
            }
        } finally {
            host.mMotionHost.mHitTestRouter.releaseHitTestOrder(order);
        }
        return null;
    }

    void transferFocusToCard(
            @NonNull final AbstractAdapterView<?, ?> host,
            @Nullable final View preferredCard,
            @Nullable final View excludedCard) {
        final View target =
                preferredCard != null && preferredCard != excludedCard
                        ? preferredCard
                        : findCardInZOrder(null);
        if (target != null && target != excludedCard) {
            if (target.hasFocus()
                    || target.requestFocus()
                    || (host.isInTouchMode() && target.requestFocusFromTouch())) {
                if (excludedCard != null && excludedCard.hasFocus()) excludedCard.clearFocus();
                return;
            }
        }
        if (excludedCard != null && excludedCard.hasFocus()) excludedCard.clearFocus();
        if (!host.hasFocus() && !host.requestFocus() && host.isInTouchMode()) {
            host.requestFocusFromTouch();
        }
    }

    int computeCenteredOffsetIfNeeded(
            @NonNull final AbstractAdapterView<?, ?> host,
            final int position,
            final int lastCardWidth,
            final int lastCardHeight) {
        final LayoutManager<?> layout = host.sceneLayout();
        final boolean center =
                (layout != null && layout.getEffectiveSnapPosition() == SnapPosition.center)
                        || host.getItemMotionPolicy()
                                instanceof MotionTransform3D.InternalSpatialEvaluator;
        if (!center) return 0;
        final boolean vertical = layout != null && layout.isVerticalScroll();
        return FocalItemResolver.computeCenteredOffset(
                host, position, vertical ? lastCardHeight : lastCardWidth);
    }

    long resolveItemId(final int position) {
        final Adapter adapter = mEngine.mHost != null ? mEngine.mHost.getAdapter() : null;
        return adapter == null || position < 0 || position >= adapter.getCount()
                ? AbstractAdapterView.INVALID_ROW_ID
                : adapter.getItemId(position);
    }

    static SwipeDirection toSwipeDirection(final int code) {
        return code >= 0 && code < DIRECTIONS_BY_CODE.length
                ? DIRECTIONS_BY_CODE[code]
                : SwipeDirection.NONE;
    }
}
