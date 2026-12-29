// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityManager;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.List;
import java.util.Objects;

/**
 * Lifecycle-, touch-, reduced-motion-, and accessibility-aware auto-play controller for {@link
 * AbstractAdapterView} hosts such as {@link MaskedCarouselView}.
 *
 * <p>Uses zero third-party or AndroidX runtime dependencies: frame timing relies on {@link
 * View#postOnAnimation(Runnable)} and {@link View#postDelayed(Runnable, long)}, pauses cleanly when
 * detached, hidden, touched, under system reduced motion, or under TalkBack touch exploration, and
 * unregisters every observer on {@link #detach()}.
 */
public final class CarouselAutoPlayController {

    /** Default dwell interval per slide in milliseconds ({@code 4000L}). */
    public static final long DEFAULT_INTERVAL_MILLIS = 4_000L;

    /** Default delay before resuming auto-play after a user touch interaction ({@code 1500L}). */
    public static final long DEFAULT_RESUME_DELAY_MILLIS = 1_500L;

    /** Boundary traversal policy when auto-play reaches the end of the adapter. */
    public enum LoopMode {
        /** Wraps from the final item back to item {@code 0}. */
        WRAP,
        /** Reverses direction at each end, oscillating back and forth across items. */
        PING_PONG,
        /** Stops auto-play cleanly once the final item finishes its dwell interval. */
        STOP
    }

    /** Callback receiving normalized dwell progress updates for the active slide. */
    public interface OnAutoPlayProgressListener {

        /**
         * Invoked when the active slide or its dwell progress changes.
         *
         * @param currentPosition current adapter position being displayed
         * @param progressFraction normalized elapsed dwell fraction in {@code [0, 1]}
         */
        void onAutoPlayProgress(int currentPosition, float progressFraction);
    }

    /** Package-private monotonic clock seam for deterministic unit testing. */
    interface Clock {
        long uptimeMillis();
    }

    @Nullable private final Clock mClock;
    private final ScheduledAction mTickRunnable = new ScheduledAction(this, false);
    private final ScheduledAction mResumeRunnable = new ScheduledAction(this, true);
    private final HostCallbacks mCallbacks = new HostCallbacks(this);

    private long mIntervalMillis = DEFAULT_INTERVAL_MILLIS;
    private boolean mPauseOnTouch = true;
    private boolean mPauseOnFocus = true;
    private long mResumeDelayMillis = DEFAULT_RESUME_DELAY_MILLIS;
    private boolean mPauseOnReducedMotion = true;
    private boolean mPauseOnTalkBack = true;
    private LoopMode mLoopMode = LoopMode.WRAP;
    private boolean mUserPaused;
    @Nullable private OnAutoPlayProgressListener mProgressListener;

    @Nullable private AbstractAdapterView<?, ?> mHost;
    @Nullable private AccessibilityManager mAccessibilityManager;
    @Nullable private ViewTreeObserver mObservedPreDrawTree;
    @Nullable private ViewTreeObserver mObservedFocusTree;
    @Nullable ContentResolver mObservedContentResolver;
    @Nullable private ReducedMotionObserver mReducedMotionObserver;
    private boolean mPreDrawRegistered;
    private boolean mWindowFocusRegistered;
    boolean mTouchExplorationRegistered;

    private boolean mTouchPaused;
    private boolean mStoppedAtEnd;
    private boolean mAdvancingProgrammatically;
    private int mPendingAdvanceCompletions;
    private boolean mBlockedSinceLastRun;
    private boolean mWindowFocusLost;
    private int mDirection = 1;
    private int mCurrentPosition;
    private long mStepStartTimeMs;
    private long mElapsedBeforePauseMs;
    private long mResumeRequestedAtMs;
    private long mResumeAtMs;
    private float mProgress;
    private boolean mHasScheduledTick;
    private boolean mHasScheduledResume;

    /** Creates an auto-play controller backed by {@link SystemClock#uptimeMillis()}. */
    public CarouselAutoPlayController() {
        mClock = null;
    }

    CarouselAutoPlayController(@NonNull final Clock clock) {
        mClock = Objects.requireNonNull(clock, "clock");
    }

    private long nowMillis() {
        return mClock != null ? mClock.uptimeMillis() : SystemClock.uptimeMillis();
    }

    /**
     * Attaches this controller to {@code host} and begins auto-play whenever lifecycle, visibility,
     * touch, reduced-motion, and TalkBack guards allow it. Detaches any previously attached host.
     *
     * @param host non-null collection host to drive
     */
    public void attach(@NonNull final AbstractAdapterView<?, ?> host) {
        Objects.requireNonNull(host, "host");
        if (mHost == host) {
            updateScheduling();
            return;
        }
        detach();
        mHost = host;
        final Context context = host.getContext();
        final Object service =
                context != null ? context.getSystemService(Context.ACCESSIBILITY_SERVICE) : null;
        mAccessibilityManager =
                service instanceof AccessibilityManager ? (AccessibilityManager) service : null;
        host.addOnAttachStateChangeListener(mCallbacks);
        host.addOnScrollListener(mCallbacks);
        host.addOnLayoutChangeListener(mCallbacks);
        if (host.isAttachedToWindow()) {
            setTouchExplorationListening(true);
            setReducedMotionObserving(host, true);
            setWindowFocusListening(host, true);
        }

        mTouchPaused = mPauseOnTouch && host.currentScrollState() == ScrollState.dragging;
        mStoppedAtEnd = false;
        mPendingAdvanceCompletions = 0;
        mBlockedSinceLastRun = false;
        mWindowFocusLost = false;
        mDirection = 1;
        mResumeRequestedAtMs = 0L;
        mResumeAtMs = 0L;
        mElapsedBeforePauseMs = 0L;
        mProgress = 0f;
        mCurrentPosition = readHostPosition(host);
        mStepStartTimeMs = nowMillis();
        updateScheduling();
    }

    /** Detaches from the current host and removes all scheduled callbacks and listeners. */
    public void detach() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return;
        }
        cancelCallbacks(host, true, true);
        setPreDrawListening(host, false);
        setWindowFocusListening(host, false);
        setReducedMotionObserving(host, false);
        setTouchExplorationListening(false);
        host.removeOnAttachStateChangeListener(mCallbacks);
        host.removeOnScrollListener(mCallbacks);
        host.removeOnLayoutChangeListener(mCallbacks);
        mHost = null;
        mAccessibilityManager = null;
        mTouchPaused = false;
        mStoppedAtEnd = false;
        mPendingAdvanceCompletions = 0;
        mBlockedSinceLastRun = false;
        mWindowFocusLost = false;
        mResumeRequestedAtMs = 0L;
        mResumeAtMs = 0L;
        mElapsedBeforePauseMs = 0L;
        mProgress = 0f;
    }

    /**
     * Returns whether this controller is currently attached to a host collection.
     *
     * @return {@code true} when attached
     */
    public boolean isAttached() {
        return mHost != null;
    }

    /**
     * Returns the dwell duration per slide in milliseconds.
     *
     * @return positive interval in milliseconds
     */
    public long getIntervalMillis() {
        return mIntervalMillis;
    }

    /**
     * Sets the dwell duration per slide in milliseconds.
     *
     * @param intervalMillis positive duration in milliseconds
     * @throws IllegalArgumentException if {@code intervalMillis <= 0}
     */
    public void setIntervalMillis(final long intervalMillis) {
        if (intervalMillis <= 0L) {
            throw new IllegalArgumentException(
                    "Auto-play interval must be positive: " + intervalMillis);
        }
        if (mIntervalMillis == intervalMillis) {
            return;
        }
        mIntervalMillis = intervalMillis;
        if (mElapsedBeforePauseMs >= intervalMillis) {
            mElapsedBeforePauseMs = Math.max(0L, intervalMillis - 1L);
            mProgress = clamp01((float) mElapsedBeforePauseMs / (float) mIntervalMillis);
        }
        updateScheduling();
    }

    /**
     * Returns whether user touch drags pause auto-play. The default is {@code true}.
     *
     * @return {@code true} when touch gestures pause auto-play
     */
    public boolean isPauseOnTouch() {
        return mPauseOnTouch;
    }

    /**
     * Configures whether user touch drags pause auto-play.
     *
     * @param pauseOnTouch {@code true} to pause on user drag and wait {@link #getResumeDelayMillis}
     *     after settling
     */
    public void setPauseOnTouch(final boolean pauseOnTouch) {
        if (mPauseOnTouch == pauseOnTouch) {
            return;
        }
        mPauseOnTouch = pauseOnTouch;
        if (!pauseOnTouch) {
            mTouchPaused = false;
            mResumeRequestedAtMs = 0L;
            mResumeAtMs = 0L;
        } else if (mHost != null && mHost.currentScrollState() == ScrollState.dragging) {
            mTouchPaused = true;
            mPendingAdvanceCompletions = 0;
            mResumeRequestedAtMs = 0L;
            mResumeAtMs = 0L;
            mElapsedBeforePauseMs = 0L;
            mProgress = 0f;
        }
        updateScheduling();
    }

    /**
     * Returns the delay in milliseconds before auto-play resumes after a user drag settles.
     *
     * @return nonnegative resume delay in milliseconds
     */
    public long getResumeDelayMillis() {
        return mResumeDelayMillis;
    }

    /**
     * Sets the delay in milliseconds before auto-play resumes after a user drag settles.
     *
     * @param resumeDelayMillis nonnegative resume delay in milliseconds
     * @throws IllegalArgumentException if {@code resumeDelayMillis < 0}
     */
    public void setResumeDelayMillis(final long resumeDelayMillis) {
        if (resumeDelayMillis < 0L) {
            throw new IllegalArgumentException(
                    "Resume delay must be nonnegative: " + resumeDelayMillis);
        }
        if (mResumeDelayMillis == resumeDelayMillis) {
            return;
        }
        mResumeDelayMillis = resumeDelayMillis;
        if (mResumeAtMs > 0L) {
            final long now = nowMillis();
            final long updatedResumeAt = mResumeRequestedAtMs + resumeDelayMillis;
            if (updatedResumeAt <= now) {
                mResumeAtMs = 0L;
                mResumeRequestedAtMs = 0L;
                mElapsedBeforePauseMs = 0L;
                mStepStartTimeMs = now;
                mProgress = 0f;
            } else {
                mResumeAtMs = updatedResumeAt;
            }
            updateScheduling();
        }
    }

    /**
     * Returns whether system reduced motion automatically pauses auto-play. The default is {@code
     * true}.
     *
     * @return {@code true} when reduced motion pauses auto-play
     */
    public boolean isPauseOnReducedMotion() {
        return mPauseOnReducedMotion;
    }

    /**
     * Configures whether system reduced motion ({@link ItemMotionPose#isReducedMotion()}) pauses
     * auto-play.
     *
     * @param pauseOnReducedMotion {@code true} to pause when system animations are disabled
     */
    public void setPauseOnReducedMotion(final boolean pauseOnReducedMotion) {
        if (mPauseOnReducedMotion == pauseOnReducedMotion) {
            return;
        }
        mPauseOnReducedMotion = pauseOnReducedMotion;
        updateScheduling();
    }

    /**
     * Returns whether View focus inside the host in non-touch mode automatically pauses auto-play.
     * The default is {@code true}.
     *
     * @return {@code true} when non-touch focus pauses auto-play
     */
    public boolean isPauseOnFocus() {
        return mPauseOnFocus;
    }

    /**
     * Configures whether View focus on the host or any descendant in non-touch mode (such as
     * Android TV D-pad navigation) pauses auto-play.
     *
     * @param pauseOnFocus {@code true} to pause while focused in non-touch mode
     */
    public void setPauseOnFocus(final boolean pauseOnFocus) {
        if (mPauseOnFocus == pauseOnFocus) {
            return;
        }
        mPauseOnFocus = pauseOnFocus;
        updateScheduling();
    }

    /**
     * Returns whether TalkBack touch exploration or spoken accessibility services automatically
     * pause auto-play. The default is {@code true}.
     *
     * @return {@code true} when TalkBack pauses auto-play
     */
    public boolean isPauseOnTalkBack() {
        return mPauseOnTalkBack;
    }

    /**
     * Configures whether active TalkBack (touch exploration or spoken feedback accessibility
     * services on Android TV) pauses auto-play.
     *
     * @param pauseOnTalkBack {@code true} to pause while TalkBack is active
     */
    public void setPauseOnTalkBack(final boolean pauseOnTalkBack) {
        if (mPauseOnTalkBack == pauseOnTalkBack) {
            return;
        }
        mPauseOnTalkBack = pauseOnTalkBack;
        updateScheduling();
    }

    /**
     * Returns the active boundary loop mode. The default is {@link LoopMode#WRAP}.
     *
     * @return active {@link LoopMode}
     */
    @NonNull
    public LoopMode getLoopMode() {
        return mLoopMode;
    }

    /**
     * Sets the boundary traversal mode applied when advancing past the first or final item.
     *
     * @param loopMode non-null loop mode
     */
    public void setLoopMode(@NonNull final LoopMode loopMode) {
        final LoopMode nonNull = Objects.requireNonNull(loopMode, "loopMode");
        if (mLoopMode == nonNull) {
            return;
        }
        mLoopMode = nonNull;
        mStoppedAtEnd = false;
        if (nonNull != LoopMode.PING_PONG) {
            mDirection = 1;
        }
        updateScheduling();
    }

    /**
     * Returns whether auto-play is explicitly paused via {@link #setPaused(boolean)}.
     *
     * @return {@code true} when manually paused
     */
    public boolean isPaused() {
        return mUserPaused;
    }

    /**
     * Manually pauses or resumes auto-play. Resuming clears any terminal {@link LoopMode#STOP}
     * latch.
     *
     * @param paused {@code true} to pause, {@code false} to resume
     */
    public void setPaused(final boolean paused) {
        if (mUserPaused == paused) {
            if (!paused && mStoppedAtEnd) {
                mStoppedAtEnd = false;
                mElapsedBeforePauseMs = 0L;
                mProgress = 0f;
                mStepStartTimeMs = nowMillis();
                updateScheduling();
            }
            return;
        }
        final long now = nowMillis();
        if (paused) {
            if (mHost != null && canRunNow(mHost, now)) {
                mElapsedBeforePauseMs =
                        Math.min(mIntervalMillis, Math.max(0L, now - mStepStartTimeMs));
                mProgress = clamp01((float) mElapsedBeforePauseMs / (float) mIntervalMillis);
            }
            mUserPaused = true;
        } else {
            mUserPaused = false;
            mStoppedAtEnd = false;
            mStepStartTimeMs = now - mElapsedBeforePauseMs;
        }
        updateScheduling();
    }

    /**
     * Returns whether auto-play is currently running without any active lifecycle, visibility,
     * touch, reduced-motion, TalkBack, manual-pause, or end-of-list block.
     *
     * @return {@code true} when auto-play is actively ticking
     */
    public boolean isRunning() {
        return mHost != null && canRunNow(mHost, nowMillis());
    }

    /**
     * Returns the current tracked adapter position.
     *
     * @return tracked adapter position
     */
    public int getCurrentPosition() {
        return mCurrentPosition;
    }

    /**
     * Returns the current slide's normalized elapsed progress in {@code [0, 1]}.
     *
     * @return elapsed progress fraction in {@code [0, 1]}
     */
    public float getProgress() {
        final long now = nowMillis();
        if (mHost != null && canRunNow(mHost, now)) {
            if (mBlockedSinceLastRun) {
                mBlockedSinceLastRun = false;
                mStepStartTimeMs = now - mElapsedBeforePauseMs;
            }
            final long elapsed = Math.max(0L, now - mStepStartTimeMs);
            mProgress = clamp01((float) elapsed / (float) mIntervalMillis);
        }
        return mProgress;
    }

    /**
     * Returns the registered progress listener, or {@code null}.
     *
     * @return active {@link OnAutoPlayProgressListener}, or {@code null}
     */
    @Nullable
    public OnAutoPlayProgressListener getOnAutoPlayProgressListener() {
        return mProgressListener;
    }

    /**
     * Registers a listener notified of normalized dwell progress updates ({@code 0f..1f}), suitable
     * for driving {@link CarouselIndicatorView.Style#SEGMENTED_BAR}.
     *
     * @param listener progress listener to install, or {@code null} to clear
     */
    public void setOnAutoPlayProgressListener(@Nullable final OnAutoPlayProgressListener listener) {
        if (mProgressListener == listener) {
            return;
        }
        mProgressListener = listener;
        updateScheduling();
    }

    /**
     * Immediately advances the attached host to the next item according to {@link #getLoopMode()},
     * resets the dwell timer, and notifies any registered progress listener.
     *
     * @return {@code true} if the controller advanced to a next position, {@code false} if
     *     detached, empty/singleton, or stopped at the final item in {@link LoopMode#STOP} mode
     */
    public boolean advanceNow() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return false;
        }
        final int stopCount = readStopCount(host);
        if (stopCount <= 1) {
            return false;
        }
        final int current = Math.max(0, Math.min(stopCount - 1, mCurrentPosition));
        final int next = computeNextPosition(current, stopCount);
        if (next < 0) {
            mStoppedAtEnd = true;
            mPendingAdvanceCompletions = 0;
            mElapsedBeforePauseMs = mIntervalMillis;
            mProgress = 1f;
            cancelCallbacks(host, true, true);
            notifyProgress(current, 1f);
            return false;
        }
        mStoppedAtEnd = false;
        mBlockedSinceLastRun = false;
        mCurrentPosition = next;
        mElapsedBeforePauseMs = 0L;
        mStepStartTimeMs = nowMillis();
        mProgress = 0f;
        mPendingAdvanceCompletions++;
        mAdvancingProgrammatically = true;
        final boolean accepted;
        try {
            accepted = host.smoothScrollToPosition(next, mCallbacks);
        } finally {
            mAdvancingProgrammatically = false;
        }
        if (!accepted && mPendingAdvanceCompletions > 0) {
            mPendingAdvanceCompletions--;
        }
        notifyProgress(next, 0f);
        updateScheduling();
        return true;
    }

    void onProgrammaticAdvanceFinished(final ScrollCompletion.Outcome outcome) {
        if (mHost == null) {
            return;
        }
        if (mPendingAdvanceCompletions > 0) {
            mPendingAdvanceCompletions--;
        }
        if (mPendingAdvanceCompletions == 0
                && (outcome == ScrollCompletion.Outcome.INTERRUPTED
                        || outcome == ScrollCompletion.Outcome.TARGET_REMOVED)) {
            final int hostPos = readHostPosition(mHost);
            mCurrentPosition = hostPos;
            if (mStoppedAtEnd && hostPos < readStopCount(mHost) - 1) {
                mStoppedAtEnd = false;
            }
            updateScheduling();
        }
    }

    private int computeNextPosition(final int current, final int count) {
        switch (mLoopMode) {
            case WRAP:
                return (current + 1) % count;
            case PING_PONG:
                if (mDirection >= 0) {
                    if (current + 1 < count) {
                        return current + 1;
                    }
                    mDirection = -1;
                    return current - 1;
                }
                if (current - 1 >= 0) {
                    return current - 1;
                }
                mDirection = 1;
                return current + 1;
            case STOP:
                return current + 1 < count ? current + 1 : -1;
            default:
                return (current + 1) % count;
        }
    }

    void onTick() {
        mHasScheduledTick = false;
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return;
        }
        final long now = nowMillis();
        if (mResumeAtMs > 0L) {
            if (now < mResumeAtMs) {
                scheduleResumeIfNeeded(host, mResumeAtMs - now);
                return;
            }
            mResumeAtMs = 0L;
            mResumeRequestedAtMs = 0L;
            mElapsedBeforePauseMs = 0L;
            mStepStartTimeMs = now;
            mProgress = 0f;
        }
        if (!canRunNow(host, now)) {
            freezeIfHiddenOrBlocked(host, now);
            return;
        }
        if (mBlockedSinceLastRun) {
            mBlockedSinceLastRun = false;
            mStepStartTimeMs = now - mElapsedBeforePauseMs;
        }
        final long elapsed = Math.max(0L, now - mStepStartTimeMs);
        if (elapsed >= mIntervalMillis) {
            advanceNow();
            return;
        }
        final float fraction = clamp01((float) elapsed / (float) mIntervalMillis);
        mProgress = fraction;
        notifyProgress(mCurrentPosition, fraction);
        scheduleNextTick(host, mIntervalMillis - elapsed);
    }

    void onResumeDelayElapsed() {
        mHasScheduledResume = false;
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return;
        }
        final long now = nowMillis();
        if (mResumeAtMs > now) {
            scheduleResumeIfNeeded(host, mResumeAtMs - now);
            return;
        }
        mResumeAtMs = 0L;
        mResumeRequestedAtMs = 0L;
        if (!mTouchPaused && !mUserPaused && !mStoppedAtEnd) {
            mElapsedBeforePauseMs = 0L;
            mStepStartTimeMs = now;
            mProgress = 0f;
        }
        updateScheduling();
    }

    void onHostAttached() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return;
        }
        mWindowFocusLost = false;
        mTouchPaused = mPauseOnTouch && host.currentScrollState() == ScrollState.dragging;
        setTouchExplorationListening(true);
        setReducedMotionObserving(host, true);
        setWindowFocusListening(host, true);
        mCurrentPosition = readHostPosition(host);
        mStepStartTimeMs = nowMillis() - mElapsedBeforePauseMs;
        updateScheduling();
    }

    void onHostDetached() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return;
        }
        final long now = nowMillis();
        if (!mBlockedSinceLastRun
                && !mUserPaused
                && !mTouchPaused
                && !mStoppedAtEnd
                && mResumeAtMs == 0L) {
            freezeElapsedDwell(now);
        }
        mPendingAdvanceCompletions = 0;
        mBlockedSinceLastRun = true;
        cancelCallbacks(host, true, true);
        setPreDrawListening(host, false);
        setWindowFocusListening(host, false);
        setReducedMotionObserving(host, false);
        setTouchExplorationListening(false);
    }

    void onHostScrollStateChanged(
            final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
        if (view != mHost) {
            return;
        }
        final long now = nowMillis();
        if (scrollState == ScrollState.dragging) {
            mPendingAdvanceCompletions = 0;
            if (mPauseOnTouch) {
                mTouchPaused = true;
                mResumeRequestedAtMs = 0L;
                mResumeAtMs = 0L;
                mElapsedBeforePauseMs = 0L;
                mProgress = 0f;
                cancelCallbacks(view, true, true);
                notifyProgress(mCurrentPosition, 0f);
            }
            return;
        }
        if (scrollState == ScrollState.idle) {
            final int settledPos = readHostPosition(view);
            if (!mAdvancingProgrammatically && mPendingAdvanceCompletions == 0) {
                mCurrentPosition = settledPos;
                if (mStoppedAtEnd && settledPos < readStopCount(view) - 1) {
                    mStoppedAtEnd = false;
                }
            }
            if (mTouchPaused) {
                mTouchPaused = false;
                mElapsedBeforePauseMs = 0L;
                mProgress = 0f;
                if (mResumeDelayMillis > 0L) {
                    mResumeRequestedAtMs = now;
                    mResumeAtMs = now + mResumeDelayMillis;
                    cancelCallbacks(view, true, true);
                    scheduleResumeIfNeeded(view, mResumeDelayMillis);
                    notifyProgress(mCurrentPosition, 0f);
                } else {
                    mResumeRequestedAtMs = 0L;
                    mResumeAtMs = 0L;
                    mStepStartTimeMs = now;
                    notifyProgress(mCurrentPosition, 0f);
                    updateScheduling();
                }
            }
        }
    }

    void onHostScrollItemsChanged(final AbstractAdapterView<?, ?> view) {
        if (view != mHost || mAdvancingProgrammatically || mPendingAdvanceCompletions > 0) {
            return;
        }
        if (!mTouchPaused && view.currentScrollState() == ScrollState.idle) {
            final int hostPos = readHostPosition(view);
            if (hostPos != mCurrentPosition) {
                mCurrentPosition = hostPos;
                if (mStoppedAtEnd && hostPos < readStopCount(view) - 1) {
                    mStoppedAtEnd = false;
                }
                if (!view.isInTouchMode()) {
                    noteNonTouchUserInteraction(view);
                    return;
                }
            }
        }
        updateScheduling();
    }

    void onHostScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
        if (view != mHost
                || displacement == 0
                || mAdvancingProgrammatically
                || mPendingAdvanceCompletions > 0
                || mTouchPaused) {
            return;
        }
        if (!view.isInTouchMode() && view.currentScrollState() == ScrollState.idle) {
            noteNonTouchUserInteraction(view);
        }
    }

    void onHostGlobalFocusChanged(@Nullable final View oldFocus, @Nullable final View newFocus) {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return;
        }
        if (!mAdvancingProgrammatically
                && mPendingAdvanceCompletions == 0
                && !host.isInTouchMode()
                && oldFocus != null
                && newFocus != null
                && oldFocus != newFocus
                && isDescendantOrSame(host, oldFocus)
                && isDescendantOrSame(host, newFocus)) {
            noteNonTouchUserInteraction(host);
            return;
        }
        updateScheduling();
    }

    private void noteNonTouchUserInteraction(final AbstractAdapterView<?, ?> host) {
        final long now = nowMillis();
        mElapsedBeforePauseMs = 0L;
        mProgress = 0f;
        mStepStartTimeMs = now;
        if (mResumeDelayMillis > 0L) {
            mResumeRequestedAtMs = now;
            mResumeAtMs = now + mResumeDelayMillis;
            cancelCallbacks(host, true, true);
        } else {
            mResumeRequestedAtMs = 0L;
            mResumeAtMs = 0L;
        }
        notifyProgress(mCurrentPosition, 0f);
        updateScheduling();
    }

    private static boolean isDescendantOrSame(final View ancestor, final View descendant) {
        View current = descendant;
        while (current != null) {
            if (current == ancestor) {
                return true;
            }
            final ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private boolean isFocusPaused(final AbstractAdapterView<?, ?> host) {
        return mPauseOnFocus && !host.isInTouchMode() && host.hasFocus();
    }

    private boolean isTalkBackActive() {
        final AccessibilityManager am = mAccessibilityManager;
        if (am == null) {
            return false;
        }
        if (am.isTouchExplorationEnabled()) {
            return true;
        }
        if (!am.isEnabled()) {
            return false;
        }
        try {
            final List<AccessibilityServiceInfo> services =
                    am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN);
            return services != null && !services.isEmpty();
        } catch (final RuntimeException ignored) {
            return false;
        }
    }

    void onHostWindowFocusChanged(final boolean hasFocus) {
        mWindowFocusLost = !hasFocus;
        updateScheduling();
    }

    void onHostPreDraw() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return;
        }
        if (isHostVisible(host)) {
            setPreDrawListening(host, false);
            updateScheduling();
        }
    }

    void onTouchExplorationStateChanged() {
        updateScheduling();
    }

    void updateScheduling() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return;
        }
        final long now = nowMillis();
        if (mResumeAtMs > 0L) {
            if (now < mResumeAtMs) {
                cancelCallbacks(host, true, false);
                final boolean reducedBlocked =
                        mPauseOnReducedMotion
                                && ItemMotionPose.isSystemReducedMotion(host.getContext());
                final boolean talkBackBlocked = mPauseOnTalkBack && isTalkBackActive();
                if (host.isAttachedToWindow()
                        && isHostVisible(host)
                        && !mUserPaused
                        && !mTouchPaused
                        && !isFocusPaused(host)
                        && !reducedBlocked
                        && !talkBackBlocked) {
                    scheduleResumeIfNeeded(host, mResumeAtMs - now);
                } else {
                    cancelCallbacks(host, false, true);
                    if (host.isAttachedToWindow()
                            && (!host.isShown() || host.getWindowVisibility() != View.VISIBLE)) {
                        setPreDrawListening(host, true);
                    }
                }
                return;
            }
            mResumeAtMs = 0L;
            mResumeRequestedAtMs = 0L;
            mStepStartTimeMs = now;
            mElapsedBeforePauseMs = 0L;
        }
        if (!canRunNow(host, now)) {
            freezeIfHiddenOrBlocked(host, now);
            return;
        }
        if (mBlockedSinceLastRun) {
            mBlockedSinceLastRun = false;
            mStepStartTimeMs = now - mElapsedBeforePauseMs;
        }
        setPreDrawListening(host, false);
        final long elapsed = Math.max(0L, now - mStepStartTimeMs);
        final long remaining = Math.max(0L, mIntervalMillis - elapsed);
        scheduleNextTick(host, remaining);
    }

    private void freezeIfHiddenOrBlocked(final AbstractAdapterView<?, ?> host, final long now) {
        cancelCallbacks(host, true, true);
        if (host.isAttachedToWindow()
                && (!host.isShown() || host.getWindowVisibility() != View.VISIBLE)) {
            setPreDrawListening(host, true);
        }
        if (mTouchPaused) {
            mProgress = 0f;
            mElapsedBeforePauseMs = 0L;
        } else if (!mBlockedSinceLastRun
                && !mUserPaused
                && !mStoppedAtEnd
                && mResumeAtMs == 0L
                && now >= mStepStartTimeMs) {
            freezeElapsedDwell(now);
        }
        mBlockedSinceLastRun = true;
    }

    private void freezeElapsedDwell(final long now) {
        final long elapsed = Math.max(0L, now - mStepStartTimeMs);
        if (elapsed >= mIntervalMillis) {
            mElapsedBeforePauseMs = 0L;
            mProgress = 0f;
        } else {
            mElapsedBeforePauseMs = elapsed;
            mProgress = clamp01((float) elapsed / (float) mIntervalMillis);
        }
    }

    private boolean canRunNow(final AbstractAdapterView<?, ?> host, final long now) {
        if (!host.isAttachedToWindow() || !isHostVisible(host)) {
            return false;
        }
        if (mUserPaused || mTouchPaused || mStoppedAtEnd || isFocusPaused(host)) {
            return false;
        }
        if (mResumeAtMs > 0L && now < mResumeAtMs) {
            return false;
        }
        if (mPauseOnReducedMotion && ItemMotionPose.isSystemReducedMotion(host.getContext())) {
            return false;
        }
        if (mPauseOnTalkBack && isTalkBackActive()) {
            return false;
        }
        return readStopCount(host) > 1;
    }

    private boolean isHostVisible(final AbstractAdapterView<?, ?> host) {
        return !mWindowFocusLost && host.isShown() && host.getWindowVisibility() == View.VISIBLE;
    }

    private void scheduleNextTick(final AbstractAdapterView<?, ?> host, final long remainingMs) {
        cancelCallbacks(host, true, false);
        mHasScheduledTick = true;
        if (mProgressListener != null || remainingMs <= 0L) {
            host.postOnAnimation(mTickRunnable);
        } else {
            host.postDelayed(mTickRunnable, remainingMs);
        }
    }

    private void scheduleResumeIfNeeded(final AbstractAdapterView<?, ?> host, final long delayMs) {
        cancelCallbacks(host, false, true);
        mHasScheduledResume = true;
        host.postDelayed(mResumeRunnable, Math.max(0L, delayMs));
    }

    private void cancelCallbacks(
            final AbstractAdapterView<?, ?> host, final boolean tick, final boolean resume) {
        if (tick && mHasScheduledTick) {
            host.removeCallbacks(mTickRunnable);
            mHasScheduledTick = false;
        }
        if (resume && mHasScheduledResume) {
            host.removeCallbacks(mResumeRunnable);
            mHasScheduledResume = false;
        }
    }

    private void setTouchExplorationListening(final boolean enable) {
        if (mAccessibilityManager == null || mTouchExplorationRegistered == enable) {
            return;
        }
        if (enable) {
            mAccessibilityManager.addTouchExplorationStateChangeListener(mCallbacks);
            mAccessibilityManager.addAccessibilityStateChangeListener(mCallbacks);
        } else {
            mAccessibilityManager.removeTouchExplorationStateChangeListener(mCallbacks);
            mAccessibilityManager.removeAccessibilityStateChangeListener(mCallbacks);
        }
        mTouchExplorationRegistered = enable;
    }

    private void setReducedMotionObserving(
            final AbstractAdapterView<?, ?> host, final boolean enable) {
        if (enable) {
            if (mObservedContentResolver != null) {
                return;
            }
            final Context context = host.getContext();
            final ContentResolver resolver = context != null ? context.getContentResolver() : null;
            final Uri uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE);
            if (resolver == null || uri == null) {
                return;
            }
            if (mReducedMotionObserver == null) {
                mReducedMotionObserver =
                        new ReducedMotionObserver(new Handler(Looper.getMainLooper()), this);
            }
            try {
                resolver.registerContentObserver(uri, false, mReducedMotionObserver);
                mObservedContentResolver = resolver;
            } catch (final RuntimeException ignored) {
                // Restricted environments may disallow registering system settings observers.
            }
            return;
        }
        final ContentResolver resolver = mObservedContentResolver;
        if (resolver == null) {
            return;
        }
        mObservedContentResolver = null;
        if (mReducedMotionObserver != null) {
            try {
                resolver.unregisterContentObserver(mReducedMotionObserver);
            } catch (final RuntimeException ignored) {
                // Best-effort cleanup on detach.
            }
        }
    }

    private void setPreDrawListening(final AbstractAdapterView<?, ?> host, final boolean enable) {
        if (mPreDrawRegistered == enable) {
            return;
        }
        if (enable) {
            final ViewTreeObserver observer = host.getViewTreeObserver();
            if (observer != null && observer.isAlive()) {
                observer.addOnPreDrawListener(mCallbacks);
                mObservedPreDrawTree = observer;
                mPreDrawRegistered = true;
            }
            return;
        }
        final ViewTreeObserver registered = mObservedPreDrawTree;
        mObservedPreDrawTree = null;
        mPreDrawRegistered = false;
        if (registered != null && registered.isAlive()) {
            registered.removeOnPreDrawListener(mCallbacks);
        } else {
            final ViewTreeObserver current = host.getViewTreeObserver();
            if (current != null && current.isAlive()) {
                current.removeOnPreDrawListener(mCallbacks);
            }
        }
    }

    private void setWindowFocusListening(
            final AbstractAdapterView<?, ?> host, final boolean enable) {
        if (mWindowFocusRegistered == enable) {
            return;
        }
        if (enable) {
            final ViewTreeObserver observer = host.getViewTreeObserver();
            if (observer != null && observer.isAlive()) {
                observer.addOnWindowFocusChangeListener(mCallbacks);
                observer.addOnGlobalFocusChangeListener(mCallbacks);
                mObservedFocusTree = observer;
                mWindowFocusRegistered = true;
            }
            return;
        }
        final ViewTreeObserver registered = mObservedFocusTree;
        mObservedFocusTree = null;
        mWindowFocusRegistered = false;
        if (registered != null && registered.isAlive()) {
            registered.removeOnWindowFocusChangeListener(mCallbacks);
            registered.removeOnGlobalFocusChangeListener(mCallbacks);
        } else {
            final ViewTreeObserver current = host.getViewTreeObserver();
            if (current != null && current.isAlive()) {
                current.removeOnWindowFocusChangeListener(mCallbacks);
                current.removeOnGlobalFocusChangeListener(mCallbacks);
            }
        }
    }

    private void notifyProgress(final int position, final float fraction) {
        final OnAutoPlayProgressListener listener = mProgressListener;
        if (listener != null) {
            listener.onAutoPlayProgress(position, fraction);
        }
    }

    private static int readStopCount(final AbstractAdapterView<?, ?> host) {
        final int count = host.getCount();
        if (count <= 0) {
            return 0;
        }
        if (host instanceof MaskedCarouselView) {
            return Math.max(
                    0, Math.min(count, ((MaskedCarouselView<?>) host).getAutoPlayStopCount()));
        }
        return count;
    }

    private static int readHostPosition(final AbstractAdapterView<?, ?> host) {
        final int stopCount = readStopCount(host);
        if (stopCount <= 0) {
            return 0;
        }
        final int pos;
        if (host instanceof MaskedCarouselView) {
            pos = ((MaskedCarouselView<?>) host).getCurrentFocalPosition();
        } else {
            pos = host.getFirstVisiblePosition();
        }
        if (pos < 0) {
            return 0;
        }
        return Math.min(stopCount - 1, pos);
    }

    private static float clamp01(final float value) {
        if (!Float.isFinite(value) || value <= 0f) {
            return 0f;
        }
        return Math.min(1f, value);
    }

    private static final class ScheduledAction implements Runnable {
        private final CarouselAutoPlayController mController;
        private final boolean mResume;

        ScheduledAction(final CarouselAutoPlayController controller, final boolean resume) {
            mController = controller;
            mResume = resume;
        }

        @Override
        public void run() {
            if (mResume) {
                mController.onResumeDelayElapsed();
            } else {
                mController.onTick();
            }
        }
    }

    private static final class HostCallbacks
            implements View.OnAttachStateChangeListener,
                    OnScrollListener,
                    View.OnLayoutChangeListener,
                    ViewTreeObserver.OnWindowFocusChangeListener,
                    ViewTreeObserver.OnGlobalFocusChangeListener,
                    ViewTreeObserver.OnPreDrawListener,
                    AccessibilityManager.TouchExplorationStateChangeListener,
                    AccessibilityManager.AccessibilityStateChangeListener,
                    ScrollCompletion {
        private final CarouselAutoPlayController mController;

        HostCallbacks(final CarouselAutoPlayController controller) {
            mController = controller;
        }

        @Override
        public void onViewAttachedToWindow(final View v) {
            mController.onHostAttached();
        }

        @Override
        public void onViewDetachedFromWindow(final View v) {
            mController.onHostDetached();
        }

        @Override
        public void onScrollItemsChanged(
                final AbstractAdapterView<?, ?> view, final ScrollItemState state) {
            mController.onHostScrollItemsChanged(view);
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            mController.onHostScrolled(view, displacement);
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
            mController.onHostScrollStateChanged(view, scrollState);
        }

        @Override
        public void onLayoutChange(
                final View v,
                final int left,
                final int top,
                final int right,
                final int bottom,
                final int oldLeft,
                final int oldTop,
                final int oldRight,
                final int oldBottom) {
            mController.updateScheduling();
        }

        @Override
        public void onWindowFocusChanged(final boolean hasFocus) {
            mController.onHostWindowFocusChanged(hasFocus);
        }

        @Override
        public void onGlobalFocusChanged(
                @Nullable final View oldFocus, @Nullable final View newFocus) {
            mController.onHostGlobalFocusChanged(oldFocus, newFocus);
        }

        @Override
        public boolean onPreDraw() {
            mController.onHostPreDraw();
            return true;
        }

        @Override
        public void onTouchExplorationStateChanged(final boolean enabled) {
            mController.onTouchExplorationStateChanged();
        }

        @Override
        public void onAccessibilityStateChanged(final boolean enabled) {
            mController.onTouchExplorationStateChanged();
        }

        @Override
        public void onFinished(final Outcome outcome) {
            mController.onProgrammaticAdvanceFinished(outcome);
        }
    }

    private static final class ReducedMotionObserver extends ContentObserver {
        private final CarouselAutoPlayController mController;

        ReducedMotionObserver(final Handler handler, final CarouselAutoPlayController controller) {
            super(handler);
            mController = controller;
        }

        @Override
        public void onChange(final boolean selfChange) {
            mController.updateScheduling();
        }
    }
}
