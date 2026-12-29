// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Pure-JVM state machine, O(1) bounded undo ring buffer, and gesture-commit/tilt/exit math for
 * {@link CardDeckTouchController}. Zero {@code android.*} imports and zero per-frame allocations.
 */
final class CardDeckStateMachine {
    static final int DIR_NONE = 0;
    static final int DIR_LEFT = 1;
    static final int DIR_RIGHT = 2;
    static final int DIR_UP = 3;
    static final int DIR_DOWN = 4;

    static final int ALLOW_LEFT = 1;
    static final int ALLOW_RIGHT = 1 << 1;
    static final int ALLOW_UP = 1 << 2;
    static final int ALLOW_DOWN = 1 << 3;
    static final int ALLOW_ALL = ALLOW_LEFT | ALLOW_RIGHT | ALLOW_UP | ALLOW_DOWN;

    static final int STATE_IDLE = 0;
    static final int STATE_TRACKING_FRONT = 1;
    static final int STATE_TRACKING_BACKGROUND = 2;
    static final int STATE_DRAGGING = 3;
    static final int STATE_SNAPPING_BACK = 4;
    static final int STATE_DISMISSING = 5;

    static final float DEFAULT_DISMISS_THRESHOLD_FRACTION = 0.38f;
    static final float DEFAULT_MAX_TILT_DEGREES = 16f;
    static final float DEFAULT_UNDERLYING_SCALE_STEP = 0.06f;
    static final float DEFAULT_DISMISS_VELOCITY_DP_PER_SEC = 720f;
    static final float EXIT_DISTANCE_MULTIPLIER = 1.35f;
    static final float REVERSE_CANCEL_VELOCITY_FACTOR = 0.5f;
    static final int INVALID_POSITION = -1;
    static final long INVALID_ROW_ID = Long.MIN_VALUE;

    final int mUndoCapacity;
    private final int[] mUndoPositions;
    private final long[] mUndoItemIds;
    private final int[] mUndoDirections;

    int mState = STATE_IDLE;
    float mDismissThresholdFraction = DEFAULT_DISMISS_THRESHOLD_FRACTION;
    float mMaxTiltDegrees = DEFAULT_MAX_TILT_DEGREES;
    float mUnderlyingScaleStep = DEFAULT_UNDERLYING_SCALE_STEP;
    float mDismissVelocityThresholdPxPerSec = DEFAULT_DISMISS_VELOCITY_DP_PER_SEC;
    boolean mHasCustomVelocityThreshold;
    int mAllowedDirectionMask = ALLOW_ALL;

    int mActivePosition = INVALID_POSITION;
    long mActiveItemId = INVALID_ROW_ID;
    int mFocusedPosition = INVALID_POSITION;
    int mPendingDismissDirection = DIR_NONE;

    float mCurrentDx;
    float mCurrentDy;
    float mSwipeProgressX;
    float mSwipeProgressY;
    float mTiltDeg;
    float mUnderlyingProgress;
    int mReportedDirection = DIR_NONE;
    float mDismissTargetX;
    float mDismissTargetY;

    int mLastPoppedPosition = INVALID_POSITION;
    long mLastPoppedItemId = INVALID_ROW_ID;
    int mLastPoppedDirection = DIR_NONE;

    private int mUndoHead;
    int mUndoSize;

    CardDeckStateMachine(final int undoCapacity) {
        if (undoCapacity < 0) {
            throw new IllegalArgumentException("undoCapacity must be nonnegative");
        }
        mUndoCapacity = undoCapacity;
        mUndoPositions = new int[undoCapacity];
        mUndoItemIds = new long[undoCapacity];
        mUndoDirections = new int[undoCapacity];
    }

    void setAllowedDirections(
            final boolean left, final boolean right, final boolean up, final boolean down) {
        int mask = 0;
        if (left) mask |= ALLOW_LEFT;
        if (right) mask |= ALLOW_RIGHT;
        if (up) mask |= ALLOW_UP;
        if (down) mask |= ALLOW_DOWN;
        mAllowedDirectionMask = mask;
    }

    boolean isDirectionAllowed(final int direction) {
        switch (direction) {
            case DIR_LEFT:
                return (mAllowedDirectionMask & ALLOW_LEFT) != 0;
            case DIR_RIGHT:
                return (mAllowedDirectionMask & ALLOW_RIGHT) != 0;
            case DIR_UP:
                return (mAllowedDirectionMask & ALLOW_UP) != 0;
            case DIR_DOWN:
                return (mAllowedDirectionMask & ALLOW_DOWN) != 0;
            case DIR_NONE:
            default:
                return false;
        }
    }

    int firstAllowedDirection() {
        if ((mAllowedDirectionMask & ALLOW_RIGHT) != 0) return DIR_RIGHT;
        if ((mAllowedDirectionMask & ALLOW_LEFT) != 0) return DIR_LEFT;
        if ((mAllowedDirectionMask & ALLOW_UP) != 0) return DIR_UP;
        if ((mAllowedDirectionMask & ALLOW_DOWN) != 0) return DIR_DOWN;
        return DIR_NONE;
    }

    void pushUndo(final int position, final long itemId, final int direction) {
        if (mUndoCapacity == 0 || position == INVALID_POSITION || direction == DIR_NONE) {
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

    boolean popUndo() {
        if (mUndoSize == 0) {
            mLastPoppedPosition = INVALID_POSITION;
            mLastPoppedItemId = INVALID_ROW_ID;
            mLastPoppedDirection = DIR_NONE;
            return false;
        }
        mUndoHead = (mUndoHead - 1 + mUndoCapacity) % mUndoCapacity;
        mUndoSize--;
        mLastPoppedPosition = mUndoPositions[mUndoHead];
        mLastPoppedItemId = mUndoItemIds[mUndoHead];
        mLastPoppedDirection = mUndoDirections[mUndoHead];
        mUndoDirections[mUndoHead] = DIR_NONE;
        return true;
    }

    void clearUndoHistory() {
        for (int i = 0; i < mUndoDirections.length; i++) {
            mUndoDirections[i] = DIR_NONE;
        }
        mUndoHead = 0;
        mUndoSize = 0;
    }

    void copyUndoSnapshot(
            final int[] outPositions, final long[] outItemIds, final int[] outDirections) {
        final int size = mUndoSize;
        if (size <= 0 || mUndoCapacity <= 0) {
            return;
        }
        final int oldest = (mUndoHead - size + mUndoCapacity) % mUndoCapacity;
        for (int i = 0; i < size; i++) {
            final int slot = (oldest + i) % mUndoCapacity;
            outPositions[i] = mUndoPositions[slot];
            outItemIds[i] = mUndoItemIds[slot];
            outDirections[i] = mUndoDirections[slot];
        }
    }

    void restoreUndoSnapshot(
            final int focusedPosition,
            final int[] positions,
            final long[] itemIds,
            final int[] directions) {
        clearUndoHistory();
        mFocusedPosition = focusedPosition >= 0 ? focusedPosition : INVALID_POSITION;
        if (mUndoCapacity == 0 || positions == null || itemIds == null || directions == null) {
            return;
        }
        final int count = Math.min(positions.length, Math.min(itemIds.length, directions.length));
        for (int i = 0; i < count; i++) {
            final int pos = positions[i];
            final int dir = directions[i];
            if (pos >= 0 && dir >= DIR_LEFT && dir <= DIR_DOWN) {
                pushUndo(pos, itemIds[i], dir);
            }
        }
    }

    void resetTracking() {
        mState = STATE_IDLE;
        mActivePosition = INVALID_POSITION;
        mActiveItemId = INVALID_ROW_ID;
        mCurrentDx = 0f;
        mCurrentDy = 0f;
        mDismissTargetX = 0f;
        mDismissTargetY = 0f;
        mSwipeProgressX = 0f;
        mSwipeProgressY = 0f;
        mTiltDeg = 0f;
        mUnderlyingProgress = 0f;
        mReportedDirection = DIR_NONE;
        mPendingDismissDirection = DIR_NONE;
    }

    void computeDragMetrics(
            final float dx, final float dy, final float cardWidth, final float cardHeight) {
        mCurrentDx = dx;
        mCurrentDy = dy;
        final float safeW = Math.max(1f, cardWidth);
        final float safeH = Math.max(1f, cardHeight);
        final float rawTiltRatio = dx / safeW;
        mTiltDeg =
                (Float.isFinite(rawTiltRatio) ? Math.max(-1f, Math.min(1f, rawTiltRatio)) : 0f)
                        * mMaxTiltDegrees;
        final float thresholdX = Math.max(1f, safeW * mDismissThresholdFraction);
        final float thresholdY = Math.max(1f, safeH * mDismissThresholdFraction);
        final float ratioX = dx / thresholdX;
        final float ratioY = dy / thresholdY;
        final float rawSx = Float.isFinite(ratioX) ? Math.max(-1f, Math.min(1f, ratioX)) : 0f;
        final float rawSy = Float.isFinite(ratioY) ? Math.max(-1f, Math.min(1f, ratioY)) : 0f;
        final float sx =
                (rawSx < 0f && !isDirectionAllowed(DIR_LEFT))
                                || (rawSx > 0f && !isDirectionAllowed(DIR_RIGHT))
                        ? 0f
                        : rawSx;
        final float sy =
                (rawSy < 0f && !isDirectionAllowed(DIR_UP))
                                || (rawSy > 0f && !isDirectionAllowed(DIR_DOWN))
                        ? 0f
                        : rawSy;
        mSwipeProgressX = sx;
        mSwipeProgressY = sy;
        mUnderlyingProgress = Math.max(Math.abs(sx), Math.abs(sy));
        final int rawDir = resolveDragDirection(dx, dy);
        mReportedDirection = isDirectionAllowed(rawDir) ? rawDir : resolveDragDirection(sx, sy);
    }

    float resolveReleaseVelocity(final float disp, final float trackerV, final float deltaV) {
        final float reverseThreshold =
                mDismissVelocityThresholdPxPerSec * REVERSE_CANCEL_VELOCITY_FACTOR;
        if (trackerV == 0f && deltaV != 0f) {
            return deltaV;
        }
        if (disp != 0f
                && deltaV != 0f
                && disp * deltaV < 0f
                && Math.abs(deltaV) >= reverseThreshold) {
            return deltaV;
        }
        return trackerV;
    }

    int evaluateReleaseCommitDirection(
            final float dx,
            final float dy,
            final float vx,
            final float vy,
            final float cardWidth,
            final float cardHeight) {
        final float safeW = Math.max(1f, cardWidth);
        final float safeH = Math.max(1f, cardHeight);
        final float distThresholdX = Math.max(1f, safeW * mDismissThresholdFraction);
        final float distThresholdY = Math.max(1f, safeH * mDismissThresholdFraction);
        final float reverseThreshold =
                mDismissVelocityThresholdPxPerSec * REVERSE_CANCEL_VELOCITY_FACTOR;
        final float absDx = Math.abs(dx);
        final float absDy = Math.abs(dy);
        final float absVx = Math.abs(vx);
        final float absVy = Math.abs(vy);

        final int hDir =
                dx < 0f
                        ? DIR_LEFT
                        : (dx > 0f ? DIR_RIGHT : (vx < 0f ? DIR_LEFT : (vx > 0f ? DIR_RIGHT : 0)));
        final int vDir =
                dy < 0f
                        ? DIR_UP
                        : (dy > 0f ? DIR_DOWN : (vy < 0f ? DIR_UP : (vy > 0f ? DIR_DOWN : 0)));
        final boolean hReverseCancel = dx != 0f && dx * vx < 0f && absVx >= reverseThreshold;
        final boolean hVelCommit =
                absVx >= mDismissVelocityThresholdPxPerSec && (dx == 0f || dx * vx > 0f);
        final boolean hCommit =
                hDir != DIR_NONE
                        && isDirectionAllowed(hDir)
                        && !hReverseCancel
                        && (absDx >= distThresholdX || hVelCommit);

        final boolean vReverseCancel = dy != 0f && dy * vy < 0f && absVy >= reverseThreshold;
        final boolean vVelCommit =
                absVy >= mDismissVelocityThresholdPxPerSec && (dy == 0f || dy * vy > 0f);
        final boolean vCommit =
                vDir != DIR_NONE
                        && isDirectionAllowed(vDir)
                        && !vReverseCancel
                        && (absDy >= distThresholdY || vVelCommit);

        if (hCommit && vCommit) {
            return (absDx / distThresholdX) >= (absDy / distThresholdY) ? hDir : vDir;
        }
        if (hCommit) {
            return hDir;
        }
        return vCommit ? vDir : DIR_NONE;
    }

    boolean computeExitTarget(
            final int direction,
            final float startDx,
            final float startDy,
            final float hostWidth,
            final float hostHeight,
            final float cardWidth,
            final float cardHeight) {
        final float exitX = Math.max(Math.max(1f, hostWidth), cardWidth) * EXIT_DISTANCE_MULTIPLIER;
        final float exitY =
                Math.max(Math.max(1f, hostHeight), cardHeight) * EXIT_DISTANCE_MULTIPLIER;
        switch (direction) {
            case DIR_LEFT:
                mDismissTargetX = -exitX;
                mDismissTargetY = startDy;
                return true;
            case DIR_RIGHT:
                mDismissTargetX = exitX;
                mDismissTargetY = startDy;
                return true;
            case DIR_UP:
                mDismissTargetX = startDx;
                mDismissTargetY = -exitY;
                return true;
            case DIR_DOWN:
                mDismissTargetX = startDx;
                mDismissTargetY = exitY;
                return true;
            case DIR_NONE:
            default:
                return false;
        }
    }

    static int resolveDragDirection(final float dx, final float dy) {
        final float absDx = Math.abs(dx);
        final float absDy = Math.abs(dy);
        if (absDx == 0f && absDy == 0f) {
            return DIR_NONE;
        }
        if (absDx >= absDy) {
            return dx < 0f ? DIR_LEFT : DIR_RIGHT;
        }
        return dy < 0f ? DIR_UP : DIR_DOWN;
    }
}
