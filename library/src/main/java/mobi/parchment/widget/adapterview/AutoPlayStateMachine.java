// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Pure-JVM scheduling, dwell-timer, loop-traversal, and pause-guard state machine for {@link
 * CarouselAutoPlayController}. Zero {@code android.*} imports and zero per-frame allocations.
 */
final class AutoPlayStateMachine {
    static final long DEFAULT_INTERVAL_MILLIS = 4_000L;
    static final long DEFAULT_RESUME_DELAY_MILLIS = 1_500L;

    static final int LOOP_WRAP = 0;
    static final int LOOP_PING_PONG = 1;
    static final int LOOP_STOP = 2;

    static final int SCHEDULE_NONE = 0;
    static final int SCHEDULE_TICK = 1;
    static final int SCHEDULE_RESUME = 2;
    static final int SCHEDULE_BLOCKED = 3;

    long mIntervalMillis = DEFAULT_INTERVAL_MILLIS;
    boolean mPauseOnTouch = true;
    boolean mPauseOnFocus = true;
    long mResumeDelayMillis = DEFAULT_RESUME_DELAY_MILLIS;
    boolean mPauseOnReducedMotion = true;
    boolean mPauseOnTalkBack = true;
    int mLoopMode = LOOP_WRAP;
    boolean mUserPaused;

    boolean mTouchPaused, mStoppedAtEnd, mBlockedSinceLastRun, mWindowFocusLost;
    int mDirection = 1;
    int mCurrentPosition;
    long mStepStartTimeMs, mElapsedBeforePauseMs, mResumeRequestedAtMs, mResumeAtMs;
    float mProgress;
    long mNextDelayMs;

    void resetOnAttach(final boolean dragging, final int initialPosition, final long nowMs) {
        mTouchPaused = mPauseOnTouch && dragging;
        mStoppedAtEnd = false;
        mBlockedSinceLastRun = false;
        mWindowFocusLost = false;
        mDirection = 1;
        mResumeRequestedAtMs = 0L;
        mResumeAtMs = 0L;
        mElapsedBeforePauseMs = 0L;
        mProgress = 0f;
        mCurrentPosition = Math.max(0, initialPosition);
        mStepStartTimeMs = nowMs;
    }

    void resetOnDetach() {
        resetOnAttach(false, mCurrentPosition, 0L);
    }

    boolean setIntervalMillis(final long intervalMillis) {
        if (intervalMillis <= 0L) {
            throw new IllegalArgumentException(
                    "Auto-play interval must be positive: " + intervalMillis);
        }
        if (mIntervalMillis == intervalMillis) return false;
        mIntervalMillis = intervalMillis;
        if (mElapsedBeforePauseMs >= intervalMillis) {
            mElapsedBeforePauseMs = Math.max(0L, intervalMillis - 1L);
            mProgress = Math.max(0f, Math.min(1f, (float) mElapsedBeforePauseMs / intervalMillis));
        }
        return true;
    }

    boolean setPauseOnTouch(final boolean pauseOnTouch, final boolean hostDragging) {
        if (mPauseOnTouch == pauseOnTouch) return false;
        mPauseOnTouch = pauseOnTouch;
        if (!pauseOnTouch) {
            mTouchPaused = false;
            mResumeRequestedAtMs = 0L;
            mResumeAtMs = 0L;
        } else if (hostDragging) {
            mTouchPaused = true;
            mResumeRequestedAtMs = 0L;
            mResumeAtMs = 0L;
            mElapsedBeforePauseMs = 0L;
            mProgress = 0f;
        }
        return true;
    }

    boolean setResumeDelayMillis(final long resumeDelayMillis, final long nowMs) {
        if (resumeDelayMillis < 0L) {
            throw new IllegalArgumentException(
                    "Resume delay must be nonnegative: " + resumeDelayMillis);
        }
        if (mResumeDelayMillis == resumeDelayMillis) return false;
        mResumeDelayMillis = resumeDelayMillis;
        if (mResumeAtMs > 0L) {
            final long updatedResumeAt = resumeDeadline(mResumeRequestedAtMs, resumeDelayMillis);
            if (updatedResumeAt <= nowMs) {
                mResumeAtMs = 0L;
                mResumeRequestedAtMs = 0L;
                mElapsedBeforePauseMs = 0L;
                mStepStartTimeMs = nowMs;
                mProgress = 0f;
            } else {
                mResumeAtMs = updatedResumeAt;
            }
            return true;
        }
        return false;
    }

    boolean setLoopMode(final int loopMode) {
        if (mLoopMode == loopMode) return false;
        mLoopMode = loopMode;
        mStoppedAtEnd = false;
        if (loopMode != LOOP_PING_PONG) mDirection = 1;
        return true;
    }

    boolean setUserPaused(final boolean paused, final boolean canRunNow, final long nowMs) {
        if (mUserPaused == paused) {
            if (!paused && mStoppedAtEnd) {
                mStoppedAtEnd = false;
                mElapsedBeforePauseMs = 0L;
                mProgress = 0f;
                mStepStartTimeMs = nowMs;
                return true;
            }
            return false;
        }
        if (paused) {
            if (canRunNow) {
                mElapsedBeforePauseMs =
                        Math.min(mIntervalMillis, Math.max(0L, nowMs - mStepStartTimeMs));
                mProgress =
                        Math.max(0f, Math.min(1f, (float) mElapsedBeforePauseMs / mIntervalMillis));
            }
            mUserPaused = true;
        } else {
            mUserPaused = false;
            mStoppedAtEnd = false;
            mStepStartTimeMs = nowMs - mElapsedBeforePauseMs;
        }
        return true;
    }

    boolean canRunNow(
            final boolean attached,
            final boolean visible,
            final boolean focusPaused,
            final boolean reducedMotion,
            final boolean talkBackActive,
            final int stopCount,
            final long nowMs) {
        return attached
                && visible
                && !mUserPaused
                && !mTouchPaused
                && !mStoppedAtEnd
                && !focusPaused
                && (mResumeAtMs <= 0L || nowMs >= mResumeAtMs)
                && !(mPauseOnReducedMotion && reducedMotion)
                && !(mPauseOnTalkBack && talkBackActive)
                && stopCount > 1;
    }

    float readProgress(final boolean canRunNow, final long nowMs) {
        if (canRunNow) {
            if (mBlockedSinceLastRun) {
                mBlockedSinceLastRun = false;
                mStepStartTimeMs = nowMs - mElapsedBeforePauseMs;
            }
            final long elapsed = Math.max(0L, nowMs - mStepStartTimeMs);
            mProgress = Math.max(0f, Math.min(1f, (float) elapsed / (float) mIntervalMillis));
        }
        return mProgress;
    }

    int beginAdvance(final int stopCount, final long nowMs) {
        if (stopCount <= 1) return -2;
        final int current = Math.max(0, Math.min(stopCount - 1, mCurrentPosition));
        final int next;
        if (mLoopMode == LOOP_PING_PONG) {
            if (mDirection >= 0) {
                if (current + 1 < stopCount) {
                    next = current + 1;
                } else {
                    mDirection = -1;
                    next = current - 1;
                }
            } else if (current - 1 >= 0) {
                next = current - 1;
            } else {
                mDirection = 1;
                next = current + 1;
            }
        } else if (mLoopMode == LOOP_STOP) {
            next = current + 1 < stopCount ? current + 1 : -1;
        } else {
            next = (current + 1) % stopCount;
        }
        if (next < 0) {
            mStoppedAtEnd = true;
            mElapsedBeforePauseMs = mIntervalMillis;
            mProgress = 1f;
            return -1;
        }
        mStoppedAtEnd = false;
        mBlockedSinceLastRun = false;
        mCurrentPosition = next;
        mElapsedBeforePauseMs = 0L;
        mStepStartTimeMs = nowMs;
        mProgress = 0f;
        return next;
    }

    void onDragStarted() {
        if (mPauseOnTouch) {
            mTouchPaused = true;
            mResumeRequestedAtMs = 0L;
            mResumeAtMs = 0L;
            mElapsedBeforePauseMs = 0L;
            mProgress = 0f;
        }
    }

    void onScrollIdleAfterTouch(final long nowMs) {
        mTouchPaused = false;
        restartAfterInteraction(nowMs);
    }

    void restartAfterInteraction(final long nowMs) {
        mElapsedBeforePauseMs = 0L;
        mProgress = 0f;
        mStepStartTimeMs = nowMs;
        mResumeRequestedAtMs = mResumeDelayMillis > 0L ? nowMs : 0L;
        mResumeAtMs = mResumeDelayMillis > 0L ? resumeDeadline(nowMs, mResumeDelayMillis) : 0L;
    }

    private static long resumeDeadline(final long start, final long delay) {
        return start + Math.min(Long.MAX_VALUE - start, delay);
    }

    void syncExternalPosition(final int hostPos, final int stopCount) {
        mCurrentPosition = Math.max(0, hostPos);
        if (mStoppedAtEnd && hostPos < stopCount - 1) mStoppedAtEnd = false;
    }

    int evaluateSchedule(
            final boolean attached,
            final boolean visible,
            final boolean focusPaused,
            final boolean reducedMotion,
            final boolean talkBackActive,
            final int stopCount,
            final long nowMs) {
        mNextDelayMs = 0L;
        if (mResumeAtMs > 0L) {
            if (nowMs < mResumeAtMs) {
                if (attached
                        && visible
                        && !mUserPaused
                        && !mTouchPaused
                        && !focusPaused
                        && !(mPauseOnReducedMotion && reducedMotion)
                        && !(mPauseOnTalkBack && talkBackActive)) {
                    mNextDelayMs = mResumeAtMs - nowMs;
                    return SCHEDULE_RESUME;
                }
                return SCHEDULE_NONE;
            }
            mResumeAtMs = 0L;
            mResumeRequestedAtMs = 0L;
            mStepStartTimeMs = nowMs;
            mElapsedBeforePauseMs = 0L;
        }
        if (!canRunNow(
                attached, visible, focusPaused, reducedMotion, talkBackActive, stopCount, nowMs)) {
            freezeBlocked(nowMs);
            return SCHEDULE_BLOCKED;
        }
        if (mBlockedSinceLastRun) {
            mBlockedSinceLastRun = false;
            mStepStartTimeMs = nowMs - mElapsedBeforePauseMs;
        }
        mNextDelayMs = Math.max(0L, mIntervalMillis - Math.max(0L, nowMs - mStepStartTimeMs));
        return SCHEDULE_TICK;
    }

    void freezeBlocked(final long nowMs) {
        if (mTouchPaused) {
            mProgress = 0f;
            mElapsedBeforePauseMs = 0L;
        } else if (!mBlockedSinceLastRun
                && !mUserPaused
                && !mStoppedAtEnd
                && mResumeAtMs == 0L
                && nowMs >= mStepStartTimeMs) {
            final long elapsed = Math.max(0L, nowMs - mStepStartTimeMs);
            mElapsedBeforePauseMs = elapsed >= mIntervalMillis ? 0L : elapsed;
            mProgress =
                    elapsed >= mIntervalMillis
                            ? 0f
                            : Math.max(0f, Math.min(1f, (float) elapsed / mIntervalMillis));
        }
        mBlockedSinceLastRun = true;
    }
}
