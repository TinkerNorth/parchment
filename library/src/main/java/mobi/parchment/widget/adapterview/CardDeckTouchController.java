// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.graphics.Matrix;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Adapter;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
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
public final class CardDeckTouchController {

    /** Default normalized displacement threshold required to commit a swipe ({@code 0.38f}). */
    public static final float DEFAULT_DISMISS_THRESHOLD_FRACTION = 0.38f;

    /** Default maximum rotational torque tilt in degrees during horizontal drags ({@code 16f}). */
    public static final float DEFAULT_MAX_TILT_DEGREES = 16f;

    /** Default scale delta applied to the underlying card as the top card peels ({@code 0.06f}). */
    public static final float DEFAULT_UNDERLYING_SCALE_STEP = 0.06f;

    /** Default O(1) bounded undo history capacity ({@code 64}). */
    public static final int DEFAULT_UNDO_CAPACITY = 64;

    private static final float DEFAULT_DISMISS_VELOCITY_DP_PER_SEC = 720f;
    private static final float DEFAULT_DENSITY_DPI = 160f;
    private static final float EXIT_DISTANCE_MULTIPLIER = 1.35f;
    private static final long DISMISS_ANIMATION_DURATION_NANOS = 240_000_000L;
    private static final long DETACHED_FRAME_DELAY_MS = 16L;
    private static final long STATIONARY_RELEASE_DECAY_MS = 100L;
    private static final float REVERSE_CANCEL_VELOCITY_FACTOR = 0.5f;
    private static final String KEY_UNDO_POSITIONS = "parchment.card_deck.undo_positions";
    private static final String KEY_UNDO_ITEM_IDS = "parchment.card_deck.undo_item_ids";
    private static final String KEY_UNDO_DIRECTIONS = "parchment.card_deck.undo_directions";
    private static final String KEY_FOCUSED_POSITION = "parchment.card_deck.focused_position";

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
            if (this == other) {
                return true;
            }
            if (!(other instanceof DismissedCard)) {
                return false;
            }
            final DismissedCard that = (DismissedCard) other;
            return mPosition == that.mPosition
                    && mItemId == that.mItemId
                    && mDirection == that.mDirection;
        }

        @Override
        public int hashCode() {
            int result = mPosition;
            result = 31 * result + (int) (mItemId ^ (mItemId >>> 32));
            result = 31 * result + mDirection.hashCode();
            return result;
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

    private enum State {
        IDLE,
        TRACKING_FRONT,
        TRACKING_BACKGROUND,
        DRAGGING,
        SNAPPING_BACK,
        DISMISSING
    }

    private final int mUndoCapacity;
    private final int[] mUndoPositions;
    private final long[] mUndoItemIds;
    private final SwipeDirection[] mUndoDirections;
    private final ScrollPhysics mPhysicsX = new ScrollPhysics();
    private final ScrollPhysics mPhysicsY = new ScrollPhysics();
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final HostCallbacks mHostCallbacks = new HostCallbacks(this);
    private final Matrix mInverseMatrix = new Matrix();
    private final float[] mTouchPoint = new float[2];
    private final int mActionDismissLeftId = R.id.parchment_card_deck_dismiss_left;
    private final int mActionDismissRightId = R.id.parchment_card_deck_dismiss_right;
    private final int mActionDismissUpId = R.id.parchment_card_deck_dismiss_up;
    private final int mActionDismissDownId = R.id.parchment_card_deck_dismiss_down;
    private final int mActionUndoId = R.id.parchment_card_deck_undo;

    private AbstractAdapterView<?, ?> mHost;
    private State mState = State.IDLE;
    private int mTouchSlop = 8;
    private float mDensity = 1f;
    private float mDensityDpi = DEFAULT_DENSITY_DPI;
    private float mDismissThresholdFraction = DEFAULT_DISMISS_THRESHOLD_FRACTION;
    private float mMaxTiltDegrees = DEFAULT_MAX_TILT_DEGREES;
    private float mUnderlyingScaleStep = DEFAULT_UNDERLYING_SCALE_STEP;
    private float mDismissVelocityThresholdPxPerSec = DEFAULT_DISMISS_VELOCITY_DP_PER_SEC;
    private boolean mHasCustomVelocityThreshold;
    private boolean mAllowLeft = true;
    private boolean mAllowRight = true;
    private boolean mAllowUp = true;
    private boolean mAllowDown = true;
    private boolean mTapBackgroundToFocusEnabled = true;
    private boolean mKeyboardControlEnabled = true;
    private int mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;

    private OnSwipeProgressListener mOnSwipeProgressListener;
    private OnCardDismissedListener mOnCardDismissedListener;
    private OnCardUndoListener mOnCardUndoListener;
    private OnCardFocusListener mOnCardFocusListener;

    private VelocityTracker mVelocityTracker;
    private int mActivePointerId = MotionEvent.INVALID_POINTER_ID;
    private View mActiveCard;
    private View mNextCard;
    private View mTappedBackgroundCard;
    private int mActivePosition = AbstractAdapterView.INVALID_POSITION;
    private long mActiveItemId = AbstractAdapterView.INVALID_ROW_ID;
    private int mTappedBackgroundPosition = AbstractAdapterView.INVALID_POSITION;
    private int mFocusedPosition = AbstractAdapterView.INVALID_POSITION;
    private int mPendingFocusPosition = AbstractAdapterView.INVALID_POSITION;

    private float mDownX;
    private float mDownY;
    private float mLastX;
    private float mLastY;
    private long mLastEventTimeMs;
    private float mDeltaVx;
    private float mDeltaVy;
    private float mCurrentDx;
    private float mCurrentDy;
    private float mSwipeProgressX;
    private float mSwipeProgressY;

    private float mBaseTranslationX;
    private float mBaseTranslationY;
    private float mBaseRotation;
    private float mBaseAlpha = 1f;
    private float mNextBaseScaleX = 1f;
    private float mNextBaseScaleY = 1f;
    private long mActiveBindGeneration;
    private long mNextBindGeneration;

    private float mAnimStartX;
    private float mAnimStartY;
    private float mDismissTargetX;
    private float mDismissTargetY;
    private int mLastCardWidth;
    private int mLastCardHeight;
    private SwipeDirection mPendingDismissDirection = SwipeDirection.NONE;
    private boolean mAnimationPosted;
    private final ArrayList<ParkedCard> mParkedDismissedCards = new ArrayList<>();

    private int mUndoHead;
    private int mUndoSize;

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
        if (undoCapacity < 0) {
            throw new IllegalArgumentException("undoCapacity must be nonnegative");
        }
        mUndoCapacity = undoCapacity;
        mUndoPositions = new int[undoCapacity];
        mUndoItemIds = new long[undoCapacity];
        mUndoDirections = new SwipeDirection[undoCapacity];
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
        if (mHost == host) {
            return;
        }
        detach();
        mHost = host;
        final Context context = host.getContext();
        final ViewConfiguration config = ViewConfiguration.get(context);
        mTouchSlop = Math.max(1, config.getScaledTouchSlop());
        final DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        mDensity =
                metrics != null && Float.isFinite(metrics.density) && metrics.density > 0f
                        ? metrics.density
                        : 1f;
        mDensityDpi =
                metrics != null && metrics.densityDpi > 0
                        ? metrics.densityDpi
                        : mDensity * DEFAULT_DENSITY_DPI;
        if (!mHasCustomVelocityThreshold) {
            final float minFling = config.getScaledMinimumFlingVelocity() * 3f;
            mDismissVelocityThresholdPxPerSec =
                    Math.max(minFling, DEFAULT_DISMISS_VELOCITY_DP_PER_SEC * mDensity);
        }
        host.setCardDeckTouchController(this);
        host.addOnAttachStateChangeListener(mHostCallbacks);
    }

    /** Detaches this controller from its current host and cancels any in-flight interaction. */
    @MainThread
    public void detach() {
        cancelActiveInteraction();
        mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;
        mPendingFocusPosition = AbstractAdapterView.INVALID_POSITION;
        restoreParkedCards(
                AbstractAdapterView.INVALID_POSITION, AbstractAdapterView.INVALID_ROW_ID, true);
        recycleVelocityTracker();
        final AbstractAdapterView<?, ?> host = mHost;
        mHost = null;
        if (host != null) {
            host.removeOnAttachStateChangeListener(mHostCallbacks);
            host.setCardDeckTouchController(null);
        }
    }

    /**
     * Returns whether this controller is currently attached to an {@link AbstractAdapterView}.
     *
     * @return {@code true} if attached
     */
    public boolean isAttached() {
        return mHost != null;
    }

    /**
     * Sets the normalized displacement threshold in {@code (0f, 1f]} required to commit a swipe.
     *
     * @param fraction fraction of card width or height in {@code (0f, 1f]}
     * @throws IllegalArgumentException if {@code fraction} is non-finite or outside {@code (0f,
     *     1f]}
     */
    public void setDismissThresholdFraction(final float fraction) {
        if (!Float.isFinite(fraction) || fraction <= 0f || fraction > 1f) {
            throw new IllegalArgumentException("dismissThresholdFraction must be in (0, 1]");
        }
        mDismissThresholdFraction = fraction;
    }

    /**
     * Returns the normalized displacement threshold required to commit a swipe.
     *
     * @return threshold fraction in {@code (0f, 1f]}
     */
    public float getDismissThresholdFraction() {
        return mDismissThresholdFraction;
    }

    /**
     * Sets the maximum rotational torque tilt in degrees applied during horizontal swipes.
     *
     * @param degrees finite tilt angle in {@code [0f, 90f]}
     * @throws IllegalArgumentException if {@code degrees} is outside {@code [0f, 90f]}
     */
    public void setMaxTiltDegrees(final float degrees) {
        if (!Float.isFinite(degrees) || degrees < 0f || degrees > 90f) {
            throw new IllegalArgumentException("maxTiltDegrees must be in [0, 90]");
        }
        mMaxTiltDegrees = degrees;
    }

    /**
     * Returns the maximum rotational torque tilt in degrees.
     *
     * @return maximum tilt in degrees
     */
    public float getMaxTiltDegrees() {
        return mMaxTiltDegrees;
    }

    /**
     * Sets the scale reduction step applied to the underlying card at rest and interpolated back to
     * {@code 1f} as the front card peels away.
     *
     * @param scaleStep finite scale step in {@code [0f, 0.5f]}
     * @throws IllegalArgumentException if {@code scaleStep} is outside {@code [0f, 0.5f]}
     */
    public void setUnderlyingScaleStep(final float scaleStep) {
        if (!Float.isFinite(scaleStep) || scaleStep < 0f || scaleStep > 0.5f) {
            throw new IllegalArgumentException("underlyingScaleStep must be in [0, 0.5]");
        }
        mUnderlyingScaleStep = scaleStep;
    }

    /**
     * Returns the underlying card scale step.
     *
     * @return scale step in {@code [0f, 0.5f]}
     */
    public float getUnderlyingScaleStep() {
        return mUnderlyingScaleStep;
    }

    /**
     * Sets the throw velocity threshold in pixels per second required to commit a fast fling swipe.
     *
     * @param velocityPxPerSecond positive finite velocity threshold in pixels per second
     * @throws IllegalArgumentException if {@code velocityPxPerSecond} is not finite and positive
     */
    public void setDismissVelocityThresholdPxPerSecond(final float velocityPxPerSecond) {
        if (!Float.isFinite(velocityPxPerSecond) || velocityPxPerSecond <= 0f) {
            throw new IllegalArgumentException(
                    "dismissVelocityThresholdPxPerSecond must be finite and positive");
        }
        mDismissVelocityThresholdPxPerSec = velocityPxPerSecond;
        mHasCustomVelocityThreshold = true;
    }

    /**
     * Returns the throw velocity threshold in pixels per second.
     *
     * @return velocity threshold in pixels per second
     */
    public float getDismissVelocityThresholdPxPerSecond() {
        return mDismissVelocityThresholdPxPerSec;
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
        mAllowLeft = left;
        mAllowRight = right;
        mAllowUp = up;
        mAllowDown = down;
    }

    /**
     * Returns whether {@code direction} is currently allowed to dismiss a card.
     *
     * @param direction cardinal direction to query
     * @return {@code true} if allowed
     * @throws NullPointerException if {@code direction} is {@code null}
     */
    public boolean isDirectionAllowed(@NonNull final SwipeDirection direction) {
        Objects.requireNonNull(direction, "direction");
        switch (direction) {
            case LEFT:
                return mAllowLeft;
            case RIGHT:
                return mAllowRight;
            case UP:
                return mAllowUp;
            case DOWN:
                return mAllowDown;
            case NONE:
            default:
                return false;
        }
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
     * to undo in non-touch mode when undo history is non-empty). Enabled by default.
     *
     * @param enabled {@code true} to handle D-pad/keyboard/gamepad deck controls
     */
    public void setKeyboardControlEnabled(final boolean enabled) {
        mKeyboardControlEnabled = enabled;
    }

    /**
     * Returns whether D-pad, keyboard, and gamepad deck controls are enabled. The default is {@code
     * true}.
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
        return mSwipeProgressX;
    }

    /**
     * Returns the latest vertical swipe progress in {@code [-1f, 1f]}.
     *
     * @return vertical swipe progress in {@code [-1f, 1f]}
     */
    public float getSwipeProgressY() {
        return mSwipeProgressY;
    }

    /**
     * Returns whether the user is currently dragging the frontmost card.
     *
     * @return {@code true} during an active 2D drag
     */
    public boolean isDragging() {
        return mState == State.DRAGGING;
    }

    /**
     * Returns whether a snap-back spring or off-screen dismiss animation is currently running.
     *
     * @return {@code true} while animating
     */
    public boolean isAnimating() {
        return mState == State.SNAPPING_BACK || mState == State.DISMISSING;
    }

    /**
     * Returns the most recent adapter position brought to the front via {@link #bringToFront(int)},
     * or {@link AbstractAdapterView#INVALID_POSITION} if none has been focused.
     *
     * @return focused adapter position, or {@link AbstractAdapterView#INVALID_POSITION}
     */
    public int getFocusedPosition() {
        return mFocusedPosition;
    }

    /**
     * Returns whether at least one dismissed card is available to undo.
     *
     * @return {@code true} if {@link #undoLastDismiss()} can restore a card
     */
    public boolean canUndo() {
        return mUndoSize > 0;
    }

    /**
     * Returns the current number of dismissed entries stored in the bounded undo stack.
     *
     * @return number of undoable dismissals
     */
    public int getDismissedCount() {
        return mUndoSize;
    }

    /**
     * Returns the maximum number of dismissed entries retained by the undo stack.
     *
     * @return bounded undo stack capacity
     */
    public int getUndoCapacity() {
        return mUndoCapacity;
    }

    /** Clears all stored entries in the undo history without invoking listeners. */
    @MainThread
    public void clearUndoHistory() {
        for (int i = 0; i < mUndoDirections.length; i++) {
            mUndoDirections[i] = null;
        }
        mUndoHead = 0;
        mUndoSize = 0;
    }

    /**
     * Captures this controller's ordered undo stack and focused position into a {@link Bundle} for
     * configuration changes or process state restoration.
     *
     * <p>The returned bundle preserves dismissed card positions, adapter item IDs, and swipe
     * directions from oldest to newest along with {@link #getFocusedPosition()}, and can be passed
     * to {@link #restoreState(Bundle)} on a newly created or reattached controller.
     *
     * @return non-null {@link Bundle} containing serialized deck undo history and focus state
     */
    @NonNull
    @MainThread
    public Bundle saveState() {
        final Bundle out = new Bundle();
        final int size = mUndoSize;
        final int[] positions = new int[size];
        final long[] itemIds = new long[size];
        final int[] directionOrdinals = new int[size];
        if (size > 0 && mUndoCapacity > 0) {
            final int oldest = (mUndoHead - size + mUndoCapacity) % mUndoCapacity;
            for (int i = 0; i < size; i++) {
                final int slot = (oldest + i) % mUndoCapacity;
                positions[i] = mUndoPositions[slot];
                itemIds[i] = mUndoItemIds[slot];
                final SwipeDirection dir = mUndoDirections[slot];
                directionOrdinals[i] = dir != null ? dir.ordinal() : SwipeDirection.NONE.ordinal();
            }
        }
        out.putIntArray(KEY_UNDO_POSITIONS, positions);
        out.putLongArray(KEY_UNDO_ITEM_IDS, itemIds);
        out.putIntArray(KEY_UNDO_DIRECTIONS, directionOrdinals);
        out.putInt(KEY_FOCUSED_POSITION, mFocusedPosition);
        return out;
    }

    /**
     * Restores the ordered undo stack and focused position previously captured by {@link
     * #saveState()}.
     *
     * <p>Passing {@code null} is a no-op. Existing undo history is replaced, malformed or
     * out-of-range entries are ignored, and if the saved undo stack exceeds {@link
     * #getUndoCapacity()} only the most recent {@link #getUndoCapacity()} entries are retained.
     *
     * @param state saved state bundle produced by {@link #saveState()}, or {@code null}
     */
    @MainThread
    public void restoreState(@Nullable final Bundle state) {
        if (state == null) {
            return;
        }
        clearUndoHistory();
        final int focused =
                state.getInt(KEY_FOCUSED_POSITION, AbstractAdapterView.INVALID_POSITION);
        mFocusedPosition = focused >= 0 ? focused : AbstractAdapterView.INVALID_POSITION;
        if (mUndoCapacity == 0) {
            return;
        }
        final int[] positions = state.getIntArray(KEY_UNDO_POSITIONS);
        final long[] itemIds = state.getLongArray(KEY_UNDO_ITEM_IDS);
        final int[] directionOrdinals = state.getIntArray(KEY_UNDO_DIRECTIONS);
        if (positions == null || itemIds == null || directionOrdinals == null) {
            return;
        }
        final int count =
                Math.min(positions.length, Math.min(itemIds.length, directionOrdinals.length));
        final SwipeDirection[] directions = SwipeDirection.values();
        for (int i = 0; i < count; i++) {
            final int pos = positions[i];
            final int ordinal = directionOrdinals[i];
            if (pos < 0 || ordinal < 0 || ordinal >= directions.length) {
                continue;
            }
            final SwipeDirection dir = directions[ordinal];
            if (dir == SwipeDirection.NONE) {
                continue;
            }
            pushUndoEntry(pos, itemIds[i], dir);
        }
    }

    /**
     * Programmatically dismisses the frontmost card in {@code direction}.
     *
     * <p>When system reduced motion is active, dismissal commits immediately without running an
     * off-screen flight animation.
     *
     * @param direction non-null target {@link SwipeDirection} (must not be {@link
     *     SwipeDirection#NONE})
     * @return {@code true} if dismissal was started or committed, {@code false} if detached,
     *     disallowed, awaiting layout after a data change, or no frontmost card is available
     * @throws NullPointerException if {@code direction} is {@code null}
     */
    @MainThread
    public boolean dismiss(@NonNull final SwipeDirection direction) {
        Objects.requireNonNull(direction, "direction");
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null
                || !host.isEnabled()
                || direction == SwipeDirection.NONE
                || !isDirectionAllowed(direction)) {
            return false;
        }
        final LayoutManager<?> layoutBefore = host.sceneLayout();
        final int generationBefore = layoutBefore != null ? layoutBefore.bindingGeneration() : 0;
        if (mState == State.DISMISSING) {
            finishPendingDismissImmediately();
        } else if (mState != State.IDLE) {
            cancelActiveInteraction();
        }
        final AbstractAdapterView<?, ?> currentHost = mHost;
        if (currentHost == null || !currentHost.isEnabled() || !isDirectionAllowed(direction)) {
            return false;
        }
        final View frontCard = findFrontmostCard();
        if (frontCard == null) {
            return false;
        }
        final int position = currentHost.getPositionForView(frontCard);
        if (position == AbstractAdapterView.INVALID_POSITION
                || !currentHost.isCardDeckTargetFresh(frontCard, position, generationBefore)) {
            return false;
        }
        mActiveCard = frontCard;
        mNextCard = findNextCardBehind(frontCard);
        mActivePosition = position;
        mActiveItemId = resolveItemId(position);
        captureCardBaselines(frontCard, mNextCard);
        startDismissAnimation(direction, 0f, 0f);
        return true;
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
        if (mUndoSize == 0) {
            return null;
        }
        if (mState == State.DISMISSING) {
            finishPendingDismissImmediately();
        } else if (mState != State.IDLE) {
            cancelActiveInteraction();
        }
        mUndoHead = (mUndoHead - 1 + mUndoCapacity) % mUndoCapacity;
        mUndoSize--;
        final int position = mUndoPositions[mUndoHead];
        final long itemId = mUndoItemIds[mUndoHead];
        final SwipeDirection previousDirection = mUndoDirections[mUndoHead];
        mUndoDirections[mUndoHead] = null;

        final AbstractAdapterView<?, ?> hostBefore = mHost;
        final boolean hadFocus = hostBefore != null && hostBefore.hasFocus();
        restoreParkedCards(position, itemId, false);

        final OnCardUndoListener listener = mOnCardUndoListener;
        if (listener != null) {
            listener.onCardUndo(position, itemId, previousDirection);
        }
        final AbstractAdapterView<?, ?> host = mHost;
        if (host != null) {
            final int count = host.getCount();
            if (position >= 0 && position < count) {
                final LayoutManager<?> layout = host.sceneLayout();
                final boolean center =
                        (layout != null && layout.getEffectiveSnapPosition() == SnapPosition.center)
                                || host.getItemMotionPolicy()
                                        instanceof MotionTransform3D.InternalSpatialEvaluator;
                final int offset = center ? computeCenteredOffset(host, position) : 0;
                host.scrollToPositionWithOffset(position, offset);
            }
            host.refreshItemMotion();
            if (hadFocus) {
                mPendingFocusPosition = position;
                final LayoutManager<?> layout = host.sceneLayout();
                final View restored =
                        layout != null && position >= 0
                                ? layout.getViewForPosition(position)
                                : null;
                if (restored != null && !isParkedDismissedChild(restored)) {
                    transferFocusToCard(host, restored, null);
                }
            }
            host.invalidate();
        }
        return new DismissedCard(position, itemId, previousDirection);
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
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null || position < 0 || position >= host.getCount()) {
            return false;
        }
        final boolean hadFocus = host.hasFocus();
        if (mState == State.DISMISSING) {
            finishPendingDismissImmediately();
        } else if (mState != State.IDLE) {
            cancelActiveInteraction();
        }
        final AbstractAdapterView<?, ?> currentHost = mHost;
        if (currentHost == null || position >= currentHost.getCount()) {
            return false;
        }
        restoreParkedCards(position, Long.MIN_VALUE, false);
        mFocusedPosition = position;
        final long itemId = resolveItemId(position);
        final LayoutManager<?> layout = currentHost.sceneLayout();
        final boolean center =
                (layout != null && layout.getEffectiveSnapPosition() == SnapPosition.center)
                        || currentHost.getItemMotionPolicy()
                                instanceof MotionTransform3D.InternalSpatialEvaluator;
        final int offset = center ? computeCenteredOffset(currentHost, position) : 0;
        currentHost.scrollToPositionWithOffset(position, offset);
        currentHost.refreshItemMotion();
        if (hadFocus) {
            mPendingFocusPosition = position;
            final View target = layout != null ? layout.getViewForPosition(position) : null;
            if (target != null && !isParkedDismissedChild(target)) {
                transferFocusToCard(currentHost, target, null);
            }
        }
        currentHost.invalidate();
        final OnCardFocusListener listener = mOnCardFocusListener;
        if (listener != null) {
            listener.onCardFocused(position, itemId);
        }
        return true;
    }

    /**
     * Returns the accessibility action ID registered for dismissing the frontmost card in {@code
     * direction}, or {@code 0} for {@link SwipeDirection#NONE}.
     *
     * @param direction cardinal direction
     * @return unique accessibility action ID, or {@code 0} for {@link SwipeDirection#NONE}
     * @throws NullPointerException if {@code direction} is {@code null}
     */
    public int getDismissActionId(@NonNull final SwipeDirection direction) {
        Objects.requireNonNull(direction, "direction");
        switch (direction) {
            case LEFT:
                return mActionDismissLeftId;
            case RIGHT:
                return mActionDismissRightId;
            case UP:
                return mActionDismissUpId;
            case DOWN:
                return mActionDismissDownId;
            case NONE:
            default:
                return 0;
        }
    }

    /**
     * Returns the accessibility action ID registered for {@link #undoLastDismiss()}.
     *
     * @return unique accessibility action ID for undo
     */
    public int getUndoActionId() {
        return mActionUndoId;
    }

    /**
     * Populates {@code info} with accessible swipe-dismiss and undo actions reflecting the
     * controller's currently allowed directions and undo state.
     *
     * @param info target {@link AccessibilityNodeInfo}
     * @throws NullPointerException if {@code info} is {@code null}
     */
    public void populateAccessibilityNodeInfo(@NonNull final AccessibilityNodeInfo info) {
        Objects.requireNonNull(info, "info");
        if (mHost == null || !mHost.isEnabled()) {
            return;
        }
        final boolean hasFrontCard = findFrontmostCard() != null;
        if (hasFrontCard) {
            if (mAllowLeft) {
                info.addAction(
                        new AccessibilityNodeInfo.AccessibilityAction(
                                mActionDismissLeftId,
                                mHost.getResources()
                                        .getText(R.string.parchment_card_deck_dismiss_left)));
            }
            if (mAllowRight) {
                info.addAction(
                        new AccessibilityNodeInfo.AccessibilityAction(
                                mActionDismissRightId,
                                mHost.getResources()
                                        .getText(R.string.parchment_card_deck_dismiss_right)));
            }
            if (mAllowUp) {
                info.addAction(
                        new AccessibilityNodeInfo.AccessibilityAction(
                                mActionDismissUpId,
                                mHost.getResources()
                                        .getText(R.string.parchment_card_deck_dismiss_up)));
            }
            if (mAllowDown) {
                info.addAction(
                        new AccessibilityNodeInfo.AccessibilityAction(
                                mActionDismissDownId,
                                mHost.getResources()
                                        .getText(R.string.parchment_card_deck_dismiss_down)));
            }
            if (mAllowLeft || mAllowRight || mAllowUp || mAllowDown) {
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_DISMISS);
            }
        }
        if (canUndo()) {
            info.addAction(
                    new AccessibilityNodeInfo.AccessibilityAction(
                            mActionUndoId,
                            mHost.getResources().getText(R.string.parchment_card_deck_undo)));
        }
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
        if (mHost == null || !mHost.isEnabled()) {
            return false;
        }
        if (action == mActionDismissLeftId) {
            return dismiss(SwipeDirection.LEFT);
        }
        if (action == mActionDismissRightId) {
            return dismiss(SwipeDirection.RIGHT);
        }
        if (action == mActionDismissUpId) {
            return dismiss(SwipeDirection.UP);
        }
        if (action == mActionDismissDownId) {
            return dismiss(SwipeDirection.DOWN);
        }
        if (action == AccessibilityNodeInfo.ACTION_DISMISS) {
            final SwipeDirection primary =
                    mAllowRight
                            ? SwipeDirection.RIGHT
                            : (mAllowLeft
                                    ? SwipeDirection.LEFT
                                    : (mAllowUp
                                            ? SwipeDirection.UP
                                            : (mAllowDown
                                                    ? SwipeDirection.DOWN
                                                    : SwipeDirection.NONE)));
            return primary != SwipeDirection.NONE && dismiss(primary);
        }
        if (action == mActionUndoId) {
            return undoLastDismiss() != null;
        }
        return false;
    }

    boolean isControllingChild(@Nullable final View view) {
        if (view == null) {
            return false;
        }
        if (mState != State.DRAGGING
                && mState != State.SNAPPING_BACK
                && mState != State.DISMISSING) {
            return false;
        }
        return view == mActiveCard || view == mNextCard;
    }

    boolean isParkedDismissedChild(@Nullable final View view) {
        if (view == null || mParkedDismissedCards.isEmpty()) {
            return false;
        }
        final AbstractAdapterView<?, ?> host = mHost;
        for (int index = mParkedDismissedCards.size() - 1; index >= 0; index--) {
            final ParkedCard parked = mParkedDismissedCards.get(index);
            if (host == null || parked.mView.getParent() != host) {
                if (host != null
                        && host.bindGenerationForChild(parked.mView) == parked.mBindGeneration) {
                    parked.mView.setTranslationX(parked.mBaseTranslationX);
                    parked.mView.setTranslationY(parked.mBaseTranslationY);
                    parked.mView.setRotation(parked.mBaseRotation);
                    parked.mView.setAlpha(parked.mBaseAlpha);
                }
                mParkedDismissedCards.remove(index);
                continue;
            }
            if (parked.mView == view) {
                if (host.bindGenerationForChild(view) != parked.mBindGeneration) {
                    mParkedDismissedCards.remove(index);
                    return false;
                }
                return true;
            }
        }
        return false;
    }

    boolean onHostKeyEvent(@NonNull final KeyEvent event) {
        final AbstractAdapterView<?, ?> host = mHost;
        final int keyCode = event.getKeyCode();
        final int action = event.getAction();
        if (action == KeyEvent.ACTION_UP && mHandledKeyCode == keyCode) {
            mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;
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
        if (focused != null && focused.onCheckIsTextEditor()) {
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_B || keyCode == KeyEvent.KEYCODE_DEL) {
            if (event.getRepeatCount() == 0 && !host.isInTouchMode() && canUndo()) {
                if (undoLastDismiss() != null) {
                    host.playSoundEffect(SoundEffectConstants.CLICK);
                    mHandledKeyCode = keyCode;
                    return true;
                }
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
        if (!isDirectionAllowed(direction)) {
            return false;
        }
        if (event.getRepeatCount() > 0) {
            return mState == State.DISMISSING || findFrontmostCard() != null;
        }
        if (dismiss(direction)) {
            host.playNavigationSound(focusDir, false);
            mHandledKeyCode = keyCode;
            return true;
        }
        return false;
    }

    boolean onHostTouchEvent(@NonNull final MotionEvent event) {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null || !host.isEnabled()) {
            return false;
        }
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            return handleActionDown(host, event);
        }
        if (mState == State.IDLE || mState == State.SNAPPING_BACK || mState == State.DISMISSING) {
            return false;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            final int pointerIndex = event.findPointerIndex(mActivePointerId);
            if (pointerIndex < 0) {
                return mState == State.DRAGGING;
            }
            final float x = event.getX(pointerIndex);
            final float y = event.getY(pointerIndex);
            final float dx = x - mDownX;
            final float dy = y - mDownY;
            if (mState == State.TRACKING_BACKGROUND) {
                if (host.isDisallowInterceptActive() || Math.hypot(dx, dy) > mTouchSlop) {
                    clearTrackingState();
                }
                return false;
            }
            recordMoveVelocity(event, x, y);
            if (mState == State.TRACKING_FRONT) {
                if (host.isDisallowInterceptActive()) {
                    clearTrackingState();
                    recycleVelocityTracker();
                    return false;
                }
                if (Math.hypot(dx, dy) <= mTouchSlop) {
                    return false;
                }
                final SwipeDirection initialDirection = resolveDragDirection(dx, dy);
                if (!isDirectionAllowed(initialDirection)
                        || mActiveCard == null
                        || mActiveCard.getParent() != host) {
                    clearTrackingState();
                    recycleVelocityTracker();
                    return false;
                }
                captureCardBaselines(mActiveCard, mNextCard);
                mState = State.DRAGGING;
                host.cancelCollectionTouch(event);
                if (mHost == null || mState != State.DRAGGING) {
                    return false;
                }
                final ViewParent parent = mHost.getParent();
                if (parent != null) {
                    parent.requestDisallowInterceptTouchEvent(true);
                }
                applyDragVisuals(dx, dy, true);
                return true;
            }
            if (mState == State.DRAGGING) {
                applyDragVisuals(dx, dy, true);
                return true;
            }
            return false;
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            if (mState == State.TRACKING_BACKGROUND) {
                clearTrackingState();
                return false;
            }
            return mState == State.DRAGGING;
        }
        if (action == MotionEvent.ACTION_POINTER_UP) {
            final int pointerIndex = event.getActionIndex();
            if (event.getPointerId(pointerIndex) != mActivePointerId) {
                return mState == State.DRAGGING;
            }
            if (mState == State.TRACKING_BACKGROUND) {
                clearTrackingState();
                return false;
            }
            if (event.getPointerCount() > 1
                    && (mState == State.DRAGGING || mState == State.TRACKING_FRONT)) {
                final int newPointerIndex = pointerIndex == 0 ? 1 : 0;
                final float oldX = event.getX(pointerIndex);
                final float oldY = event.getY(pointerIndex);
                final float newX = event.getX(newPointerIndex);
                final float newY = event.getY(newPointerIndex);
                if (mState == State.DRAGGING) {
                    mDownX = newX - mCurrentDx;
                    mDownY = newY - mCurrentDy;
                } else {
                    mDownX = newX - (oldX - mDownX);
                    mDownY = newY - (oldY - mDownY);
                }
                mActivePointerId = event.getPointerId(newPointerIndex);
                mLastX = newX;
                mLastY = newY;
                mLastEventTimeMs = event.getEventTime();
                mDeltaVx = 0f;
                mDeltaVy = 0f;
                if (mVelocityTracker != null) {
                    mVelocityTracker.clear();
                }
                return mState == State.DRAGGING;
            }
            if (mState == State.DRAGGING) {
                return handleActionUp(event);
            }
            clearTrackingState();
            recycleVelocityTracker();
            return false;
        }
        if (action == MotionEvent.ACTION_UP) {
            return handleActionUp(event);
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            if (mState == State.DRAGGING) {
                recycleVelocityTracker();
                final ViewParent parent = host.getParent();
                if (parent != null) {
                    parent.requestDisallowInterceptTouchEvent(false);
                }
                startSnapBackAnimation(mCurrentDx, mCurrentDy, 0f, 0f);
                return true;
            }
            clearTrackingState();
            recycleVelocityTracker();
            return false;
        }
        return mState == State.DRAGGING;
    }

    void onHostInteractionCancelled() {
        if (mState == State.DISMISSING) {
            finishPendingDismissImmediately();
        } else {
            cancelActiveInteraction();
        }
    }

    void cancelActiveInteraction() {
        stopAnimationTicker();
        recycleVelocityTracker();
        final State previousState = mState;
        final int previousPosition = mActivePosition;
        final boolean hadProgress =
                previousState == State.DRAGGING
                        || previousState == State.SNAPPING_BACK
                        || mSwipeProgressX != 0f
                        || mSwipeProgressY != 0f;
        if (previousState == State.DRAGGING && mHost != null) {
            final ViewParent parent = mHost.getParent();
            if (parent != null) {
                parent.requestDisallowInterceptTouchEvent(false);
            }
        }
        restoreActiveAndNextCards();
        clearTrackingState();
        final OnSwipeProgressListener listener = mOnSwipeProgressListener;
        if (hadProgress
                && listener != null
                && previousPosition != AbstractAdapterView.INVALID_POSITION) {
            listener.onSwipeProgress(previousPosition, 0f, 0f, SwipeDirection.NONE);
        }
    }

    void onHostChildRemoved(@NonNull final View child) {
        final AbstractAdapterView<?, ?> host = mHost;
        for (int index = mParkedDismissedCards.size() - 1; index >= 0; index--) {
            final ParkedCard parked = mParkedDismissedCards.get(index);
            if (parked.mView == child) {
                if (host == null || host.bindGenerationForChild(child) == parked.mBindGeneration) {
                    parked.mView.setTranslationX(parked.mBaseTranslationX);
                    parked.mView.setTranslationY(parked.mBaseTranslationY);
                    parked.mView.setRotation(parked.mBaseRotation);
                    parked.mView.setAlpha(parked.mBaseAlpha);
                }
                mParkedDismissedCards.remove(index);
            }
        }
        if (mState == State.DISMISSING && child == mNextCard && child != mActiveCard) {
            if (host == null || host.bindGenerationForChild(child) == mNextBindGeneration) {
                child.setScaleX(mNextBaseScaleX);
                child.setScaleY(mNextBaseScaleY);
            }
            mNextCard = null;
            return;
        }
        if (child == mActiveCard || child == mNextCard || child == mTappedBackgroundCard) {
            if (mState == State.DISMISSING && child == mActiveCard) {
                finishPendingDismissImmediately();
            } else {
                cancelActiveInteraction();
            }
        }
    }

    private boolean handleActionDown(
            @NonNull final AbstractAdapterView<?, ?> host, @NonNull final MotionEvent event) {
        if (mState == State.SNAPPING_BACK
                && mActiveCard != null
                && mActiveCard.getParent() == host
                && hitTestsChild(
                        mActiveCard,
                        event.getX(),
                        event.getY(),
                        host.getScrollX(),
                        host.getScrollY())) {
            stopAnimationTicker();
            final float x = event.getX();
            final float y = event.getY();
            mActivePointerId = event.getPointerId(0);
            mDownX = x - mCurrentDx;
            mDownY = y - mCurrentDy;
            mLastX = x;
            mLastY = y;
            mLastEventTimeMs = event.getEventTime();
            mDeltaVx = 0f;
            mDeltaVy = 0f;
            if (mVelocityTracker == null) {
                mVelocityTracker = VelocityTracker.obtain();
            } else {
                mVelocityTracker.clear();
            }
            mVelocityTracker.addMovement(event);
            mState = State.DRAGGING;
            final ViewParent parent = host.getParent();
            if (parent != null) {
                parent.requestDisallowInterceptTouchEvent(true);
            }
            return true;
        }
        if (mState == State.DISMISSING) {
            finishPendingDismissImmediately();
        } else if (mState != State.IDLE) {
            cancelActiveInteraction();
        }
        final AbstractAdapterView<?, ?> currentHost = mHost;
        if (currentHost == null
                || !currentHost.isEnabled()
                || !currentHost.isCardDeckTargetFresh(null, 0, Integer.MIN_VALUE)) {
            return false;
        }
        final View frontCard = findFrontmostCard();
        if (frontCard == null) {
            return false;
        }
        View hitCard = null;
        final LayoutManager<?> hitLayout = currentHost.sceneLayout();
        final View hitPinned = hitLayout != null ? hitLayout.getPinnedHeading() : null;
        final int hitChildCount = currentHost.getChildCount();
        final int hitScrollX = currentHost.getScrollX();
        final int hitScrollY = currentHost.getScrollY();
        final int[] hitOrder = currentHost.acquireHitTestOrder(hitChildCount);
        try {
            final int effectiveCount = Math.min(hitChildCount, hitOrder.length);
            for (int i = effectiveCount - 1; i >= 0; i--) {
                final View child = currentHost.childAtOrderedIndex(effectiveCount, hitOrder[i]);
                if (child == null || child == hitPinned || isParkedDismissedChild(child)) {
                    continue;
                }
                if (hitTestsChild(child, event.getX(), event.getY(), hitScrollX, hitScrollY)) {
                    hitCard = child;
                    break;
                }
            }
        } finally {
            currentHost.releaseHitTestOrder(hitOrder);
        }
        if (hitCard == null) {
            return false;
        }
        if (hitCard == frontCard) {
            final int position = currentHost.getPositionForView(frontCard);
            if (position == AbstractAdapterView.INVALID_POSITION
                    || !currentHost.isCardDeckTargetFresh(frontCard, position, Integer.MIN_VALUE)) {
                return false;
            }
            mActiveCard = frontCard;
            mNextCard = findNextCardBehind(frontCard);
            mActivePosition = position;
            mActiveItemId = resolveItemId(position);
            mActivePointerId = event.getPointerId(0);
            mDownX = event.getX();
            mDownY = event.getY();
            mLastX = mDownX;
            mLastY = mDownY;
            mLastEventTimeMs = event.getEventTime();
            mDeltaVx = 0f;
            mDeltaVy = 0f;
            captureCardBaselines(frontCard, mNextCard);
            if (mVelocityTracker == null) {
                mVelocityTracker = VelocityTracker.obtain();
            } else {
                mVelocityTracker.clear();
            }
            mVelocityTracker.addMovement(event);
            mState = State.TRACKING_FRONT;
            return false;
        }
        if (mTapBackgroundToFocusEnabled) {
            final int bgPosition = currentHost.getPositionForView(hitCard);
            if (bgPosition != AbstractAdapterView.INVALID_POSITION) {
                mTappedBackgroundCard = hitCard;
                mTappedBackgroundPosition = bgPosition;
                mActivePointerId = event.getPointerId(0);
                mDownX = event.getX();
                mDownY = event.getY();
                mState = State.TRACKING_BACKGROUND;
            }
        }
        return false;
    }

    private boolean handleActionUp(@NonNull final MotionEvent event) {
        if (mState == State.TRACKING_BACKGROUND) {
            final int targetPosition = mTappedBackgroundPosition;
            final boolean disallowed = mHost != null && mHost.isDisallowInterceptActive();
            clearTrackingState();
            if (!disallowed
                    && targetPosition >= 0
                    && mHost != null
                    && targetPosition < mHost.getCount()) {
                mHost.cancelCollectionTouch(event);
                bringToFront(targetPosition);
                return true;
            }
            return false;
        }
        if (mState == State.TRACKING_FRONT) {
            clearTrackingState();
            recycleVelocityTracker();
            return false;
        }
        if (mState != State.DRAGGING) {
            return false;
        }

        final int pointerIndex = event.findPointerIndex(mActivePointerId);
        if (pointerIndex >= 0) {
            final float x = event.getX(pointerIndex);
            final float y = event.getY(pointerIndex);
            if (x != mLastX || y != mLastY) {
                recordMoveVelocity(event, x, y);
            } else if (event.getEventTime() - mLastEventTimeMs > STATIONARY_RELEASE_DECAY_MS) {
                mDeltaVx = 0f;
                mDeltaVy = 0f;
            }
            mCurrentDx = x - mDownX;
            mCurrentDy = y - mDownY;
        }

        float vx = 0f;
        float vy = 0f;
        if (mVelocityTracker != null) {
            mVelocityTracker.computeCurrentVelocity(1000);
            vx = mVelocityTracker.getXVelocity(mActivePointerId);
            vy = mVelocityTracker.getYVelocity(mActivePointerId);
        }
        final float reverseVelocityThreshold =
                mDismissVelocityThresholdPxPerSec * REVERSE_CANCEL_VELOCITY_FACTOR;
        if (vx == 0f && mDeltaVx != 0f) {
            vx = mDeltaVx;
        } else if (mCurrentDx != 0f
                && mDeltaVx != 0f
                && mCurrentDx * mDeltaVx < 0f
                && Math.abs(mDeltaVx) >= reverseVelocityThreshold) {
            vx = mDeltaVx;
        }
        if (vy == 0f && mDeltaVy != 0f) {
            vy = mDeltaVy;
        } else if (mCurrentDy != 0f
                && mDeltaVy != 0f
                && mCurrentDy * mDeltaVy < 0f
                && Math.abs(mDeltaVy) >= reverseVelocityThreshold) {
            vy = mDeltaVy;
        }
        recycleVelocityTracker();

        if (mHost != null) {
            final ViewParent parent = mHost.getParent();
            if (parent != null) {
                parent.requestDisallowInterceptTouchEvent(false);
            }
        }

        final float cardWidth = mActiveCard != null ? Math.max(1f, mActiveCard.getWidth()) : 1f;
        final float cardHeight = mActiveCard != null ? Math.max(1f, mActiveCard.getHeight()) : 1f;
        final float distThresholdX = Math.max(1f, cardWidth * mDismissThresholdFraction);
        final float distThresholdY = Math.max(1f, cardHeight * mDismissThresholdFraction);
        final float absDx = Math.abs(mCurrentDx);
        final float absDy = Math.abs(mCurrentDy);
        final float absVx = Math.abs(vx);
        final float absVy = Math.abs(vy);
        final SwipeDirection hDir =
                mCurrentDx < 0f
                        ? SwipeDirection.LEFT
                        : (mCurrentDx > 0f
                                ? SwipeDirection.RIGHT
                                : (vx < 0f
                                        ? SwipeDirection.LEFT
                                        : (vx > 0f ? SwipeDirection.RIGHT : SwipeDirection.NONE)));
        final SwipeDirection vDir =
                mCurrentDy < 0f
                        ? SwipeDirection.UP
                        : (mCurrentDy > 0f
                                ? SwipeDirection.DOWN
                                : (vy < 0f
                                        ? SwipeDirection.UP
                                        : (vy > 0f ? SwipeDirection.DOWN : SwipeDirection.NONE)));
        final boolean hReverseCancel =
                mCurrentDx != 0f && mCurrentDx * vx < 0f && absVx >= reverseVelocityThreshold;
        final boolean hVelCommit =
                absVx >= mDismissVelocityThresholdPxPerSec
                        && (mCurrentDx == 0f || mCurrentDx * vx > 0f);
        final boolean hCommit =
                hDir != SwipeDirection.NONE
                        && isDirectionAllowed(hDir)
                        && !hReverseCancel
                        && (absDx >= distThresholdX || hVelCommit);
        final boolean vReverseCancel =
                mCurrentDy != 0f && mCurrentDy * vy < 0f && absVy >= reverseVelocityThreshold;
        final boolean vVelCommit =
                absVy >= mDismissVelocityThresholdPxPerSec
                        && (mCurrentDy == 0f || mCurrentDy * vy > 0f);
        final boolean vCommit =
                vDir != SwipeDirection.NONE
                        && isDirectionAllowed(vDir)
                        && !vReverseCancel
                        && (absDy >= distThresholdY || vVelCommit);
        final SwipeDirection commitDirection;
        if (hCommit && vCommit) {
            commitDirection = (absDx / distThresholdX) >= (absDy / distThresholdY) ? hDir : vDir;
        } else if (hCommit) {
            commitDirection = hDir;
        } else if (vCommit) {
            commitDirection = vDir;
        } else {
            commitDirection = SwipeDirection.NONE;
        }
        if (commitDirection != SwipeDirection.NONE) {
            startDismissAnimation(commitDirection, mCurrentDx, mCurrentDy);
        } else {
            startSnapBackAnimation(mCurrentDx, mCurrentDy, vx, vy);
        }
        return true;
    }

    private void recordMoveVelocity(
            @NonNull final MotionEvent event, final float x, final float y) {
        if (mVelocityTracker != null) {
            mVelocityTracker.addMovement(event);
        }
        final long timeMs = event.getEventTime();
        final long dtMs = timeMs - mLastEventTimeMs;
        if (dtMs > 0L) {
            mDeltaVx = ((x - mLastX) * 1000f) / (float) dtMs;
            mDeltaVy = ((y - mLastY) * 1000f) / (float) dtMs;
        }
        mLastX = x;
        mLastY = y;
        mLastEventTimeMs = timeMs;
    }

    private void captureCardBaselines(@NonNull final View activeCard, @Nullable final View next) {
        final AbstractAdapterView<?, ?> host = mHost;
        mBaseTranslationX = activeCard.getTranslationX();
        mBaseTranslationY = activeCard.getTranslationY();
        mBaseRotation = activeCard.getRotation();
        mBaseAlpha = activeCard.getAlpha();
        mActiveBindGeneration = host != null ? host.bindGenerationForChild(activeCard) : 0L;
        if (activeCard.getWidth() > 0) {
            mLastCardWidth = activeCard.getWidth();
        }
        if (activeCard.getHeight() > 0) {
            mLastCardHeight = activeCard.getHeight();
        }
        if (next != null) {
            mNextBaseScaleX = next.getScaleX();
            mNextBaseScaleY = next.getScaleY();
            mNextBindGeneration = host != null ? host.bindGenerationForChild(next) : 0L;
        } else {
            mNextBaseScaleX = 1f;
            mNextBaseScaleY = 1f;
            mNextBindGeneration = 0L;
        }
    }

    private void applyDragVisuals(
            final float dx, final float dy, final boolean updateUnderlyingCard) {
        mCurrentDx = dx;
        mCurrentDy = dy;
        final View activeCard = mActiveCard;
        if (activeCard == null) {
            return;
        }
        final float width = Math.max(1f, activeCard.getWidth());
        final float height = Math.max(1f, activeCard.getHeight());
        activeCard.setTranslationX(mBaseTranslationX + dx);
        activeCard.setTranslationY(mBaseTranslationY + dy);
        final float rawTiltRatio = dx / width;
        final float tilt =
                (Float.isFinite(rawTiltRatio) ? Math.max(-1f, Math.min(1f, rawTiltRatio)) : 0f)
                        * mMaxTiltDegrees;
        activeCard.setRotation(mBaseRotation + tilt);

        final float thresholdX = Math.max(1f, width * mDismissThresholdFraction);
        final float thresholdY = Math.max(1f, height * mDismissThresholdFraction);
        final float ratioX = dx / thresholdX;
        final float ratioY = dy / thresholdY;
        final float rawSx = Float.isFinite(ratioX) ? Math.max(-1f, Math.min(1f, ratioX)) : 0f;
        final float rawSy = Float.isFinite(ratioY) ? Math.max(-1f, Math.min(1f, ratioY)) : 0f;
        final float sx = (rawSx < 0f && !mAllowLeft) || (rawSx > 0f && !mAllowRight) ? 0f : rawSx;
        final float sy = (rawSy < 0f && !mAllowUp) || (rawSy > 0f && !mAllowDown) ? 0f : rawSy;
        mSwipeProgressX = sx;
        mSwipeProgressY = sy;

        if (updateUnderlyingCard && mNextCard != null && mNextCard.getParent() == mHost) {
            final float progress = Math.max(Math.abs(sx), Math.abs(sy));
            final float endScaleX =
                    Math.max(mNextBaseScaleX, Math.min(1f, mNextBaseScaleX + mUnderlyingScaleStep));
            final float endScaleY =
                    Math.max(mNextBaseScaleY, Math.min(1f, mNextBaseScaleY + mUnderlyingScaleStep));
            final float targetScaleX = mNextBaseScaleX + ((endScaleX - mNextBaseScaleX) * progress);
            final float targetScaleY = mNextBaseScaleY + ((endScaleY - mNextBaseScaleY) * progress);
            mNextCard.setScaleX(targetScaleX);
            mNextCard.setScaleY(targetScaleY);
        }

        final OnSwipeProgressListener listener = mOnSwipeProgressListener;
        if (listener != null) {
            final SwipeDirection rawDirection = resolveDragDirection(dx, dy);
            final SwipeDirection reportedDirection =
                    isDirectionAllowed(rawDirection) ? rawDirection : resolveDragDirection(sx, sy);
            listener.onSwipeProgress(mActivePosition, sx, sy, reportedDirection);
        }
    }

    private void startSnapBackAnimation(
            final float startDx, final float startDy, final float vx, final float vy) {
        if ((mHost != null && ItemMotionPose.isSystemReducedMotion(mHost.getContext()))
                || (startDx == 0f && startDy == 0f && vx == 0f && vy == 0f)) {
            finishSnapBack();
            return;
        }
        final long nowNanos = ScrollAnimator.defaultNowNanos();
        final double omegaX = ScrollPhysics.chooseSnapOmega(-startDx, vx, mDensityDpi);
        final double omegaY = ScrollPhysics.chooseSnapOmega(-startDy, vy, mDensityDpi);
        mPhysicsX.startCriticalSpring(startDx, 0.0, vx, omegaX, nowNanos);
        mPhysicsY.startCriticalSpring(startDy, 0.0, vy, omegaY, nowNanos);
        if (mPhysicsX.isFinished() && mPhysicsY.isFinished()) {
            finishSnapBack();
            return;
        }
        mState = State.SNAPPING_BACK;
        scheduleNextAnimationFrame();
    }

    private void startDismissAnimation(
            @NonNull final SwipeDirection direction, final float startDx, final float startDy) {
        mPendingDismissDirection = direction;
        final float hostW = mHost != null ? Math.max(1f, mHost.getWidth()) : 1f;
        final float hostH = mHost != null ? Math.max(1f, mHost.getHeight()) : 1f;
        final float cardW = mActiveCard != null ? Math.max(1f, mActiveCard.getWidth()) : hostW;
        final float cardH = mActiveCard != null ? Math.max(1f, mActiveCard.getHeight()) : hostH;
        final float exitX = Math.max(hostW, cardW) * EXIT_DISTANCE_MULTIPLIER;
        final float exitY = Math.max(hostH, cardH) * EXIT_DISTANCE_MULTIPLIER;

        final float targetX;
        final float targetY;
        switch (direction) {
            case LEFT:
                targetX = -exitX;
                targetY = startDy;
                break;
            case RIGHT:
                targetX = exitX;
                targetY = startDy;
                break;
            case UP:
                targetX = startDx;
                targetY = -exitY;
                break;
            case DOWN:
                targetX = startDx;
                targetY = exitY;
                break;
            case NONE:
            default:
                finishSnapBack();
                return;
        }
        mDismissTargetX = targetX;
        mDismissTargetY = targetY;
        if (mHost != null && ItemMotionPose.isSystemReducedMotion(mHost.getContext())) {
            commitDismiss(direction);
            return;
        }
        mAnimStartX = startDx;
        mAnimStartY = startDy;
        final long nowNanos = ScrollAnimator.defaultNowNanos();
        mPhysicsX.startDecelerate(targetX - startDx, DISMISS_ANIMATION_DURATION_NANOS, nowNanos);
        mPhysicsY.startDecelerate(targetY - startDy, DISMISS_ANIMATION_DURATION_NANOS, nowNanos);
        if (mPhysicsX.isFinished() && mPhysicsY.isFinished()) {
            commitDismiss(direction);
            return;
        }
        mState = State.DISMISSING;
        scheduleNextAnimationFrame();
    }

    void stepAnimationFrame() {
        mAnimationPosted = false;
        if (mHost == null
                || (mState != State.SNAPPING_BACK && mState != State.DISMISSING)
                || mActiveCard == null) {
            return;
        }
        final long nowNanos = ScrollAnimator.defaultNowNanos();
        mPhysicsX.step(nowNanos);
        mPhysicsY.step(nowNanos);

        if (mState == State.SNAPPING_BACK) {
            final float curX = (float) mPhysicsX.currentOffset();
            final float curY = (float) mPhysicsY.currentOffset();
            if (mPhysicsX.isFinished() && mPhysicsY.isFinished()) {
                finishSnapBack();
            } else {
                applyDragVisuals(curX, curY, true);
                scheduleNextAnimationFrame();
            }
            return;
        }

        if (mState == State.DISMISSING) {
            final float curX = mAnimStartX + (float) mPhysicsX.currentOffset();
            final float curY = mAnimStartY + (float) mPhysicsY.currentOffset();
            if (mPhysicsX.isFinished() && mPhysicsY.isFinished()) {
                commitDismiss(mPendingDismissDirection);
            } else {
                applyDragVisuals(curX, curY, true);
                scheduleNextAnimationFrame();
            }
        }
    }

    private void finishSnapBack() {
        stopAnimationTicker();
        final int position = mActivePosition;
        restoreActiveAndNextCards();
        clearTrackingState();
        final OnSwipeProgressListener listener = mOnSwipeProgressListener;
        if (listener != null && position != AbstractAdapterView.INVALID_POSITION) {
            listener.onSwipeProgress(position, 0f, 0f, SwipeDirection.NONE);
        }
    }

    private void finishPendingDismissImmediately() {
        final SwipeDirection direction = mPendingDismissDirection;
        if (direction == SwipeDirection.NONE) {
            cancelActiveInteraction();
            return;
        }
        commitDismiss(direction);
    }

    private void commitDismiss(@NonNull final SwipeDirection direction) {
        stopAnimationTicker();
        final View activeCard = mActiveCard;
        final View nextCard = mNextCard;
        final int position = mActivePosition;
        final long itemId = mActiveItemId;
        final AbstractAdapterView<?, ?> host = mHost;
        final float baseTx = mBaseTranslationX;
        final float baseTy = mBaseTranslationY;
        final float baseRot = mBaseRotation;
        final float baseAlpha = mBaseAlpha;
        final float nextBaseScaleX = mNextBaseScaleX;
        final float nextBaseScaleY = mNextBaseScaleY;
        final long activeBindGeneration = mActiveBindGeneration;
        final long nextBindGeneration = mNextBindGeneration;
        final float targetX = mDismissTargetX;
        final float targetY = mDismissTargetY;
        final boolean hadFocus =
                host != null && (host.hasFocus() || (activeCard != null && activeCard.hasFocus()));

        if (activeCard != null && host != null && activeCard.getParent() == host) {
            activeCard.setTranslationX(baseTx + targetX);
            activeCard.setTranslationY(baseTy + targetY);
            activeCard.setAlpha(0f);
            for (int index = mParkedDismissedCards.size() - 1; index >= 0; index--) {
                if (mParkedDismissedCards.get(index).mView == activeCard) {
                    mParkedDismissedCards.remove(index);
                }
            }
            mParkedDismissedCards.add(
                    new ParkedCard(
                            activeCard,
                            position,
                            itemId,
                            baseTx,
                            baseTy,
                            baseRot,
                            baseAlpha,
                            host.bindGenerationForChild(activeCard)));
        } else if (activeCard != null
                && (host == null
                        || host.bindGenerationForChild(activeCard) == activeBindGeneration)) {
            activeCard.setTranslationX(baseTx);
            activeCard.setTranslationY(baseTy);
            activeCard.setRotation(baseRot);
            activeCard.setAlpha(baseAlpha);
        }
        if (nextCard != null
                && (host == null
                        || (nextCard.getParent() == host
                                && host.bindGenerationForChild(nextCard) == nextBindGeneration))) {
            nextCard.setScaleX(nextBaseScaleX);
            nextCard.setScaleY(nextBaseScaleY);
        }
        clearTrackingState();

        if (position != AbstractAdapterView.INVALID_POSITION && direction != SwipeDirection.NONE) {
            pushUndoEntry(position, itemId, direction);
        }
        final OnSwipeProgressListener progressListener = mOnSwipeProgressListener;
        if (progressListener != null && position != AbstractAdapterView.INVALID_POSITION) {
            progressListener.onSwipeProgress(position, 0f, 0f, SwipeDirection.NONE);
        }
        final OnCardDismissedListener dismissedListener = mOnCardDismissedListener;
        if (dismissedListener != null
                && position != AbstractAdapterView.INVALID_POSITION
                && direction != SwipeDirection.NONE) {
            dismissedListener.onCardDismissed(position, itemId, direction);
        }
        final AbstractAdapterView<?, ?> currentHost = mHost;
        if (currentHost != null) {
            if (!currentHost.isLayoutRequested()) {
                currentHost.refreshItemMotion();
            }
            if (hadFocus) {
                transferFocusToCard(currentHost, null, activeCard);
            } else if (activeCard != null && activeCard.hasFocus()) {
                activeCard.clearFocus();
            }
            currentHost.invalidate();
        }
    }

    void onHostLayoutComplete() {
        final int pending = mPendingFocusPosition;
        if (pending == AbstractAdapterView.INVALID_POSITION) {
            return;
        }
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            mPendingFocusPosition = AbstractAdapterView.INVALID_POSITION;
            return;
        }
        final LayoutManager<?> layout = host.sceneLayout();
        if (layout != null && layout.hasPendingReveal()) {
            return;
        }
        mPendingFocusPosition = AbstractAdapterView.INVALID_POSITION;
        final View rootView = host.getRootView();
        final View rootFocus = rootView != null ? rootView.findFocus() : null;
        if (rootFocus != null && !host.hasFocus()) {
            return;
        }
        final View target = layout != null ? layout.getViewForPosition(pending) : null;
        transferFocusToCard(
                host, target != null && !isParkedDismissedChild(target) ? target : null, null);
    }

    private void transferFocusToCard(
            @NonNull final AbstractAdapterView<?, ?> host,
            @Nullable final View preferredCard,
            @Nullable final View excludedCard) {
        final View target =
                preferredCard != null && preferredCard != excludedCard
                        ? preferredCard
                        : findFrontmostCard();
        if (target != null && target != excludedCard) {
            if (target.hasFocus()
                    || target.requestFocus()
                    || (host.isInTouchMode() && target.requestFocusFromTouch())) {
                if (excludedCard != null && excludedCard.hasFocus()) {
                    excludedCard.clearFocus();
                }
                return;
            }
        }
        if (excludedCard != null && excludedCard.hasFocus()) {
            excludedCard.clearFocus();
        }
        if (!host.hasFocus()) {
            if (!host.requestFocus() && host.isInTouchMode()) {
                host.requestFocusFromTouch();
            }
        }
    }

    private void restoreParkedCards(final int position, final long itemId, final boolean clearAll) {
        if (mParkedDismissedCards.isEmpty()) {
            return;
        }
        final AbstractAdapterView<?, ?> host = mHost;
        if (clearAll) {
            for (int index = mParkedDismissedCards.size() - 1; index >= 0; index--) {
                final ParkedCard parked = mParkedDismissedCards.remove(index);
                if (host != null
                        && parked.mView.getParent() == host
                        && host.bindGenerationForChild(parked.mView) == parked.mBindGeneration) {
                    parked.mView.setTranslationX(parked.mBaseTranslationX);
                    parked.mView.setTranslationY(parked.mBaseTranslationY);
                    parked.mView.setRotation(parked.mBaseRotation);
                    parked.mView.setAlpha(parked.mBaseAlpha);
                }
            }
            return;
        }
        if (itemId == Long.MIN_VALUE) {
            for (int index = mParkedDismissedCards.size() - 1; index >= 0; index--) {
                final ParkedCard parked = mParkedDismissedCards.get(index);
                final boolean matchesPosition =
                        parked.mPosition == position
                                || (host != null
                                        && parked.mView.getParent() == host
                                        && host.getPositionForView(parked.mView) == position);
                if (matchesPosition) {
                    mParkedDismissedCards.remove(index);
                    if (host != null
                            && parked.mView.getParent() == host
                            && host.bindGenerationForChild(parked.mView)
                                    == parked.mBindGeneration) {
                        parked.mView.setTranslationX(parked.mBaseTranslationX);
                        parked.mView.setTranslationY(parked.mBaseTranslationY);
                        parked.mView.setRotation(parked.mBaseRotation);
                        parked.mView.setAlpha(parked.mBaseAlpha);
                    }
                }
            }
            return;
        }
        int matchIndex = -1;
        if (itemId != AbstractAdapterView.INVALID_ROW_ID) {
            for (int index = mParkedDismissedCards.size() - 1; index >= 0; index--) {
                final ParkedCard parked = mParkedDismissedCards.get(index);
                if (parked.mPosition == position && parked.mItemId == itemId) {
                    matchIndex = index;
                    break;
                }
            }
            if (matchIndex < 0) {
                for (int index = mParkedDismissedCards.size() - 1; index >= 0; index--) {
                    if (mParkedDismissedCards.get(index).mItemId == itemId) {
                        matchIndex = index;
                        break;
                    }
                }
            }
        }
        if (matchIndex < 0) {
            for (int index = mParkedDismissedCards.size() - 1; index >= 0; index--) {
                if (mParkedDismissedCards.get(index).mPosition == position) {
                    matchIndex = index;
                    break;
                }
            }
        }
        if (matchIndex >= 0) {
            final ParkedCard parked = mParkedDismissedCards.remove(matchIndex);
            if (host != null
                    && parked.mView.getParent() == host
                    && host.bindGenerationForChild(parked.mView) == parked.mBindGeneration) {
                parked.mView.setTranslationX(parked.mBaseTranslationX);
                parked.mView.setTranslationY(parked.mBaseTranslationY);
                parked.mView.setRotation(parked.mBaseRotation);
                parked.mView.setAlpha(parked.mBaseAlpha);
            }
        }
    }

    private void pushUndoEntry(
            final int position, final long itemId, @NonNull final SwipeDirection direction) {
        if (mUndoCapacity == 0) {
            return;
        }
        mUndoPositions[mUndoHead] = position;
        mUndoItemIds[mUndoHead] = itemId;
        mUndoDirections[mUndoHead] = direction;
        mUndoHead = (mUndoHead + 1) % mUndoCapacity;
        if (mUndoSize < mUndoCapacity) {
            mUndoSize++;
        }
    }

    private void restoreActiveAndNextCards() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (mActiveCard != null
                && (host == null
                        || host.bindGenerationForChild(mActiveCard) == mActiveBindGeneration)) {
            mActiveCard.setTranslationX(mBaseTranslationX);
            mActiveCard.setTranslationY(mBaseTranslationY);
            mActiveCard.setRotation(mBaseRotation);
            mActiveCard.setAlpha(mBaseAlpha);
        }
        if (mNextCard != null
                && (host == null
                        || host.bindGenerationForChild(mNextCard) == mNextBindGeneration)) {
            mNextCard.setScaleX(mNextBaseScaleX);
            mNextCard.setScaleY(mNextBaseScaleY);
        }
    }

    private void clearTrackingState() {
        mState = State.IDLE;
        mActivePointerId = MotionEvent.INVALID_POINTER_ID;
        mActiveCard = null;
        mNextCard = null;
        mTappedBackgroundCard = null;
        mActivePosition = AbstractAdapterView.INVALID_POSITION;
        mActiveItemId = AbstractAdapterView.INVALID_ROW_ID;
        mActiveBindGeneration = 0L;
        mNextBindGeneration = 0L;
        mTappedBackgroundPosition = AbstractAdapterView.INVALID_POSITION;
        mCurrentDx = 0f;
        mCurrentDy = 0f;
        mDismissTargetX = 0f;
        mDismissTargetY = 0f;
        mSwipeProgressX = 0f;
        mSwipeProgressY = 0f;
        mDeltaVx = 0f;
        mDeltaVy = 0f;
        mPendingDismissDirection = SwipeDirection.NONE;
    }

    private void scheduleNextAnimationFrame() {
        if (mAnimationPosted || mHost == null) {
            return;
        }
        mAnimationPosted = true;
        if (mHost.isAttachedToWindow()) {
            mHost.postOnAnimation(mHostCallbacks);
        } else {
            mMainHandler.postDelayed(mHostCallbacks, DETACHED_FRAME_DELAY_MS);
        }
    }

    private void stopAnimationTicker() {
        mAnimationPosted = false;
        if (mHost != null) {
            mHost.removeCallbacks(mHostCallbacks);
        }
        mMainHandler.removeCallbacks(mHostCallbacks);
    }

    private void recycleVelocityTracker() {
        if (mVelocityTracker != null) {
            mVelocityTracker.recycle();
            mVelocityTracker = null;
        }
    }

    @Nullable
    private View findFrontmostCard() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return null;
        }
        final LayoutManager<?> layout = host.sceneLayout();
        final View pinnedHeading = layout != null ? layout.getPinnedHeading() : null;
        final int childCount = host.getChildCount();
        final int[] order = host.acquireHitTestOrder(childCount);
        try {
            final int effectiveCount = Math.min(childCount, order.length);
            for (int i = effectiveCount - 1; i >= 0; i--) {
                final View child = host.childAtOrderedIndex(effectiveCount, order[i]);
                if (child == null
                        || child == pinnedHeading
                        || child.getVisibility() != View.VISIBLE
                        || isParkedDismissedChild(child)) {
                    continue;
                }
                if (host.getPositionForView(child) != AbstractAdapterView.INVALID_POSITION) {
                    return child;
                }
            }
        } finally {
            host.releaseHitTestOrder(order);
        }
        return null;
    }

    @Nullable
    private View findNextCardBehind(@NonNull final View frontCard) {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return null;
        }
        final LayoutManager<?> layout = host.sceneLayout();
        final View pinnedHeading = layout != null ? layout.getPinnedHeading() : null;
        final int childCount = host.getChildCount();
        final int[] order = host.acquireHitTestOrder(childCount);
        try {
            final int effectiveCount = Math.min(childCount, order.length);
            boolean seenFront = false;
            for (int i = effectiveCount - 1; i >= 0; i--) {
                final View child = host.childAtOrderedIndex(effectiveCount, order[i]);
                if (child == null
                        || child == pinnedHeading
                        || child.getVisibility() != View.VISIBLE
                        || isParkedDismissedChild(child)) {
                    continue;
                }
                if (!seenFront) {
                    if (child == frontCard) {
                        seenFront = true;
                    }
                    continue;
                }
                if (host.getPositionForView(child) != AbstractAdapterView.INVALID_POSITION) {
                    return child;
                }
            }
        } finally {
            host.releaseHitTestOrder(order);
        }
        return null;
    }

    private int computeCenteredOffset(
            @NonNull final AbstractAdapterView<?, ?> host, final int position) {
        final LayoutManager<?> layout = host.sceneLayout();
        final boolean vertical = layout != null && layout.isVerticalScroll();
        final int hostExtent =
                vertical
                        ? Math.max(
                                0,
                                host.getHeight() - host.getPaddingTop() - host.getPaddingBottom())
                        : Math.max(
                                0,
                                host.getWidth() - host.getPaddingLeft() - host.getPaddingRight());
        if (hostExtent <= 0) {
            return 0;
        }
        int cardExtent = 0;
        if (layout != null) {
            final View target = layout.getViewForPosition(position);
            if (target != null) {
                cardExtent = vertical ? target.getHeight() : target.getWidth();
            }
        }
        if (cardExtent <= 0) {
            final View pinnedHeading = layout != null ? layout.getPinnedHeading() : null;
            final int childCount = host.getChildCount();
            for (int index = 0; index < childCount; index++) {
                final View child = host.getChildAt(index);
                if (child == null || child == pinnedHeading) {
                    continue;
                }
                final int extent = vertical ? child.getHeight() : child.getWidth();
                if (extent > 0) {
                    cardExtent = extent;
                    break;
                }
            }
        }
        if (cardExtent <= 0) {
            cardExtent = vertical ? mLastCardHeight : mLastCardWidth;
        }
        if (cardExtent <= 0 || cardExtent >= hostExtent) {
            return 0;
        }
        return Math.max(0, (hostExtent - cardExtent) / 2);
    }

    private boolean hitTestsChild(
            @NonNull final View child,
            final float touchX,
            final float touchY,
            final int scrollX,
            final int scrollY) {
        if (child.getVisibility() != View.VISIBLE) {
            return false;
        }
        final int width = child.getWidth();
        final int height = child.getHeight();
        if (width <= 0 || height <= 0) {
            return false;
        }
        final float localX = touchX + scrollX - child.getLeft();
        final float localY = touchY + scrollY - child.getTop();
        final Matrix matrix = child.getMatrix();
        final float mappedX;
        final float mappedY;
        if (matrix == null) {
            mappedX = localX - child.getTranslationX();
            mappedY = localY - child.getTranslationY();
        } else if (matrix.isIdentity()) {
            mappedX = localX;
            mappedY = localY;
        } else {
            if (!matrix.invert(mInverseMatrix)) {
                return false;
            }
            mTouchPoint[0] = localX;
            mTouchPoint[1] = localY;
            mInverseMatrix.mapPoints(mTouchPoint);
            mappedX = mTouchPoint[0];
            mappedY = mTouchPoint[1];
        }
        return mappedX >= 0f && mappedX < width && mappedY >= 0f && mappedY < height;
    }

    private long resolveItemId(final int position) {
        final AbstractAdapterView<?, ?> host = mHost;
        final Adapter adapter = host != null ? host.getAdapter() : null;
        if (adapter == null || position < 0 || position >= adapter.getCount()) {
            return AbstractAdapterView.INVALID_ROW_ID;
        }
        return adapter.getItemId(position);
    }

    @NonNull
    private SwipeDirection resolveDragDirection(final float dx, final float dy) {
        final float absDx = Math.abs(dx);
        final float absDy = Math.abs(dy);
        if (absDx == 0f && absDy == 0f) {
            return SwipeDirection.NONE;
        }
        if (absDx >= absDy) {
            return dx < 0f ? SwipeDirection.LEFT : SwipeDirection.RIGHT;
        }
        return dy < 0f ? SwipeDirection.UP : SwipeDirection.DOWN;
    }

    private static final class HostCallbacks implements Runnable, View.OnAttachStateChangeListener {
        private final CardDeckTouchController mController;

        HostCallbacks(@NonNull final CardDeckTouchController controller) {
            mController = controller;
        }

        @Override
        public void run() {
            mController.stepAnimationFrame();
        }

        @Override
        public void onViewAttachedToWindow(@NonNull final View v) {}

        @Override
        public void onViewDetachedFromWindow(@NonNull final View v) {
            mController.onHostInteractionCancelled();
        }
    }

    private static final class ParkedCard {
        final View mView;
        final int mPosition;
        final long mItemId;
        final float mBaseTranslationX;
        final float mBaseTranslationY;
        final float mBaseRotation;
        final float mBaseAlpha;
        final long mBindGeneration;

        ParkedCard(
                @NonNull final View view,
                final int position,
                final long itemId,
                final float baseTranslationX,
                final float baseTranslationY,
                final float baseRotation,
                final float baseAlpha,
                final long bindGeneration) {
            mView = view;
            mPosition = position;
            mItemId = itemId;
            mBaseTranslationX = baseTranslationX;
            mBaseTranslationY = baseTranslationY;
            mBaseRotation = baseRotation;
            mBaseAlpha = baseAlpha;
            mBindGeneration = bindGeneration;
        }
    }
}
