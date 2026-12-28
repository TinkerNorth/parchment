// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityManager;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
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

    private final Clock mClock;
    private final TickRunnable mTickRunnable = new TickRunnable(this);
    private final ResumeRunnable mResumeRunnable = new ResumeRunnable(this);
    private final HostAttachListener mAttachListener = new HostAttachListener(this);
    private final HostScrollListener mScrollListener = new HostScrollListener(this);
    private final HostLayoutListener mLayoutListener = new HostLayoutListener(this);
    private final HostWindowFocusListener mWindowFocusListener = new HostWindowFocusListener(this);
    private final HostVisibilityPreDrawListener mPreDrawListener =
            new HostVisibilityPreDrawListener(this);
    private final TouchExplorationListener mTouchExplorationListener =
            new TouchExplorationListener(this);

    private long mIntervalMillis = DEFAULT_INTERVAL_MILLIS;
    private boolean mPauseOnTouch = true;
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
    @Nullable private ContentResolver mObservedContentResolver;
    @Nullable private ReducedMotionObserver mReducedMotionObserver;
    private boolean mPreDrawRegistered;
    private boolean mWindowFocusRegistered;
    private boolean mTouchExplorationRegistered;

    private boolean mTouchPaused;
    private boolean mStoppedAtEnd;
    private boolean mAdvancingProgrammatically;
    private long mProgrammaticAdvanceGeneration;
    private long mInFlightAdvanceGeneration;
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
        this(SystemUptimeClock.INSTANCE);
    }

    CarouselAutoPlayController(@NonNull final Clock clock) {
        mClock = Objects.requireNonNull(clock, "clock");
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
        host.addOnAttachStateChangeListener(mAttachListener);
        host.addOnScrollListener(mScrollListener);
        host.addOnLayoutChangeListener(mLayoutListener);
        if (host.isAttachedToWindow()) {
            registerTouchExplorationListener();
            registerReducedMotionObserver(host);
            registerWindowFocusListener(host);
        }

        mTouchPaused = mPauseOnTouch && host.currentScrollState() == ScrollState.dragging;
        mStoppedAtEnd = false;
        mInFlightAdvanceGeneration = 0L;
        mBlockedSinceLastRun = false;
        mWindowFocusLost = false;
        mDirection = 1;
        mResumeRequestedAtMs = 0L;
        mResumeAtMs = 0L;
        mElapsedBeforePauseMs = 0L;
        mProgress = 0f;
        mCurrentPosition = readHostPosition(host);
        mStepStartTimeMs = mClock.uptimeMillis();
        updateScheduling();
    }

    /** Detaches from the current host and removes all scheduled callbacks and listeners. */
    public void detach() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return;
        }
        cancelScheduledCallbacks(host);
        unregisterPreDrawListener(host);
        unregisterWindowFocusListener(host);
        unregisterReducedMotionObserver();
        unregisterTouchExplorationListener();
        host.removeOnAttachStateChangeListener(mAttachListener);
        host.removeOnScrollListener(mScrollListener);
        host.removeOnLayoutChangeListener(mLayoutListener);
        mHost = null;
        mAccessibilityManager = null;
        mTouchPaused = false;
        mStoppedAtEnd = false;
        mInFlightAdvanceGeneration = 0L;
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
            mInFlightAdvanceGeneration = 0L;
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
            final long now = mClock.uptimeMillis();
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
     * Returns whether TalkBack touch exploration automatically pauses auto-play. The default is
     * {@code true}.
     *
     * @return {@code true} when TalkBack touch exploration pauses auto-play
     */
    public boolean isPauseOnTalkBack() {
        return mPauseOnTalkBack;
    }

    /**
     * Configures whether active TalkBack touch exploration pauses auto-play.
     *
     * @param pauseOnTalkBack {@code true} to pause while touch exploration is active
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
                mStepStartTimeMs = mClock.uptimeMillis();
                updateScheduling();
            }
            return;
        }
        final long now = mClock.uptimeMillis();
        if (paused) {
            if (isActivelyAdvancing(now)) {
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
        return isActivelyAdvancing(mClock.uptimeMillis());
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
        final long now = mClock.uptimeMillis();
        if (isActivelyAdvancing(now)) {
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
            mInFlightAdvanceGeneration = 0L;
            mElapsedBeforePauseMs = mIntervalMillis;
            mProgress = 1f;
            cancelScheduledCallbacks(host);
            notifyProgress(current, 1f);
            return false;
        }
        mStoppedAtEnd = false;
        mBlockedSinceLastRun = false;
        mCurrentPosition = next;
        mElapsedBeforePauseMs = 0L;
        mStepStartTimeMs = mClock.uptimeMillis();
        mProgress = 0f;
        final long generation = ++mProgrammaticAdvanceGeneration;
        mInFlightAdvanceGeneration = generation;
        mAdvancingProgrammatically = true;
        final boolean accepted;
        try {
            accepted = host.smoothScrollToPosition(next, new AdvanceCompletion(this, generation));
        } finally {
            mAdvancingProgrammatically = false;
        }
        if ((!accepted || host.currentScrollState() == ScrollState.idle)
                && mInFlightAdvanceGeneration == generation) {
            mInFlightAdvanceGeneration = 0L;
        }
        notifyProgress(next, 0f);
        updateScheduling();
        return true;
    }

    void onProgrammaticAdvanceFinished(
            final long generation, final ScrollCompletion.Outcome outcome) {
        if (mHost == null || generation != mInFlightAdvanceGeneration) {
            return;
        }
        mInFlightAdvanceGeneration = 0L;
        if (outcome == ScrollCompletion.Outcome.INTERRUPTED
                || outcome == ScrollCompletion.Outcome.TARGET_REMOVED) {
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
        final long now = mClock.uptimeMillis();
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
        final long now = mClock.uptimeMillis();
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
        registerTouchExplorationListener();
        registerReducedMotionObserver(host);
        registerWindowFocusListener(host);
        mCurrentPosition = readHostPosition(host);
        mStepStartTimeMs = mClock.uptimeMillis() - mElapsedBeforePauseMs;
        updateScheduling();
    }

    void onHostDetached() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return;
        }
        final long now = mClock.uptimeMillis();
        if (!mBlockedSinceLastRun
                && !mUserPaused
                && !mTouchPaused
                && !mStoppedAtEnd
                && mResumeAtMs == 0L) {
            freezeElapsedDwell(now);
        }
        mInFlightAdvanceGeneration = 0L;
        mBlockedSinceLastRun = true;
        cancelScheduledCallbacks(host);
        unregisterPreDrawListener(host);
        unregisterWindowFocusListener(host);
        unregisterReducedMotionObserver();
        unregisterTouchExplorationListener();
    }

    void onHostScrollStateChanged(
            final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
        if (view != mHost) {
            return;
        }
        final long now = mClock.uptimeMillis();
        if (scrollState == ScrollState.dragging) {
            mInFlightAdvanceGeneration = 0L;
            if (mPauseOnTouch) {
                mTouchPaused = true;
                mResumeRequestedAtMs = 0L;
                mResumeAtMs = 0L;
                mElapsedBeforePauseMs = 0L;
                mProgress = 0f;
                cancelScheduledCallbacks(view);
                notifyProgress(mCurrentPosition, 0f);
            }
            return;
        }
        if (scrollState == ScrollState.idle) {
            final int settledPos = readHostPosition(view);
            if (!mAdvancingProgrammatically && mInFlightAdvanceGeneration == 0L) {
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
                    cancelScheduledCallbacks(view);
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
        if (view != mHost || mAdvancingProgrammatically || mInFlightAdvanceGeneration != 0L) {
            return;
        }
        if (!mTouchPaused && view.currentScrollState() == ScrollState.idle) {
            final int hostPos = readHostPosition(view);
            if (hostPos != mCurrentPosition) {
                mCurrentPosition = hostPos;
                if (mStoppedAtEnd && hostPos < readStopCount(view) - 1) {
                    mStoppedAtEnd = false;
                }
            }
        }
        updateScheduling();
    }

    void onHostLayoutChanged() {
        updateScheduling();
    }

    void onHostWindowFocusChanged(final boolean hasFocus) {
        mWindowFocusLost = !hasFocus;
        updateScheduling();
    }

    void onReducedMotionSettingChanged() {
        updateScheduling();
    }

    void onHostPreDraw() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return;
        }
        if (isHostVisible(host)) {
            unregisterPreDrawListener(host);
            updateScheduling();
        }
    }

    void onTouchExplorationStateChanged() {
        updateScheduling();
    }

    private void updateScheduling() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return;
        }
        final long now = mClock.uptimeMillis();
        if (mResumeAtMs > 0L) {
            if (now < mResumeAtMs) {
                cancelTick(host);
                if (host.isAttachedToWindow()
                        && isHostVisible(host)
                        && !mUserPaused
                        && !mTouchPaused
                        && !isReducedMotionBlocked(host)
                        && !isTalkBackBlocked()) {
                    scheduleResumeIfNeeded(host, mResumeAtMs - now);
                } else {
                    cancelResume(host);
                    if (host.isAttachedToWindow() && !isViewHierarchyVisible(host)) {
                        registerPreDrawListener(host);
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
        unregisterPreDrawListener(host);
        final long elapsed = Math.max(0L, now - mStepStartTimeMs);
        final long remaining = Math.max(0L, mIntervalMillis - elapsed);
        scheduleNextTick(host, remaining);
    }

    private void freezeIfHiddenOrBlocked(final AbstractAdapterView<?, ?> host, final long now) {
        cancelScheduledCallbacks(host);
        if (host.isAttachedToWindow() && !isViewHierarchyVisible(host)) {
            registerPreDrawListener(host);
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

    private boolean isActivelyAdvancing(final long now) {
        final AbstractAdapterView<?, ?> host = mHost;
        return host != null && canRunNow(host, now);
    }

    private boolean canRunNow(final AbstractAdapterView<?, ?> host, final long now) {
        if (!host.isAttachedToWindow() || !isHostVisible(host)) {
            return false;
        }
        if (mUserPaused || mTouchPaused || mStoppedAtEnd) {
            return false;
        }
        if (mResumeAtMs > 0L && now < mResumeAtMs) {
            return false;
        }
        if (isReducedMotionBlocked(host) || isTalkBackBlocked()) {
            return false;
        }
        return readStopCount(host) > 1;
    }

    private boolean isViewHierarchyVisible(final AbstractAdapterView<?, ?> host) {
        return host.isShown() && host.getWindowVisibility() == View.VISIBLE;
    }

    private boolean isHostVisible(final AbstractAdapterView<?, ?> host) {
        return !mWindowFocusLost && isViewHierarchyVisible(host);
    }

    private boolean isReducedMotionBlocked(final AbstractAdapterView<?, ?> host) {
        return mPauseOnReducedMotion && ItemMotionPose.isSystemReducedMotion(host.getContext());
    }

    private boolean isTalkBackBlocked() {
        return mPauseOnTalkBack
                && mAccessibilityManager != null
                && mAccessibilityManager.isTouchExplorationEnabled();
    }

    private void scheduleNextTick(final AbstractAdapterView<?, ?> host, final long remainingMs) {
        cancelTick(host);
        mHasScheduledTick = true;
        if (mProgressListener != null || remainingMs <= 0L) {
            host.postOnAnimation(mTickRunnable);
        } else {
            host.postDelayed(mTickRunnable, remainingMs);
        }
    }

    private void scheduleResumeIfNeeded(final AbstractAdapterView<?, ?> host, final long delayMs) {
        cancelResume(host);
        mHasScheduledResume = true;
        host.postDelayed(mResumeRunnable, Math.max(0L, delayMs));
    }

    private void cancelScheduledCallbacks(final AbstractAdapterView<?, ?> host) {
        cancelTick(host);
        cancelResume(host);
    }

    private void cancelTick(final AbstractAdapterView<?, ?> host) {
        if (mHasScheduledTick) {
            host.removeCallbacks(mTickRunnable);
            mHasScheduledTick = false;
        }
    }

    private void cancelResume(final AbstractAdapterView<?, ?> host) {
        if (mHasScheduledResume) {
            host.removeCallbacks(mResumeRunnable);
            mHasScheduledResume = false;
        }
    }

    private void registerTouchExplorationListener() {
        if (mAccessibilityManager != null && !mTouchExplorationRegistered) {
            mAccessibilityManager.addTouchExplorationStateChangeListener(mTouchExplorationListener);
            mTouchExplorationRegistered = true;
        }
    }

    private void unregisterTouchExplorationListener() {
        if (mAccessibilityManager != null && mTouchExplorationRegistered) {
            mAccessibilityManager.removeTouchExplorationStateChangeListener(
                    mTouchExplorationListener);
            mTouchExplorationRegistered = false;
        }
    }

    private void registerReducedMotionObserver(final AbstractAdapterView<?, ?> host) {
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
    }

    private void unregisterReducedMotionObserver() {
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

    private void registerPreDrawListener(final AbstractAdapterView<?, ?> host) {
        if (mPreDrawRegistered) {
            return;
        }
        final ViewTreeObserver observer = host.getViewTreeObserver();
        if (observer != null && observer.isAlive()) {
            observer.addOnPreDrawListener(mPreDrawListener);
            mObservedPreDrawTree = observer;
            mPreDrawRegistered = true;
        }
    }

    private void unregisterPreDrawListener(final AbstractAdapterView<?, ?> host) {
        if (!mPreDrawRegistered) {
            return;
        }
        final ViewTreeObserver registered = mObservedPreDrawTree;
        mObservedPreDrawTree = null;
        mPreDrawRegistered = false;
        if (registered != null && registered.isAlive()) {
            registered.removeOnPreDrawListener(mPreDrawListener);
        } else {
            final ViewTreeObserver current = host.getViewTreeObserver();
            if (current != null && current.isAlive()) {
                current.removeOnPreDrawListener(mPreDrawListener);
            }
        }
    }

    private void registerWindowFocusListener(final AbstractAdapterView<?, ?> host) {
        if (mWindowFocusRegistered) {
            return;
        }
        final ViewTreeObserver observer = host.getViewTreeObserver();
        if (observer != null && observer.isAlive()) {
            observer.addOnWindowFocusChangeListener(mWindowFocusListener);
            mObservedFocusTree = observer;
            mWindowFocusRegistered = true;
        }
    }

    private void unregisterWindowFocusListener(final AbstractAdapterView<?, ?> host) {
        if (!mWindowFocusRegistered) {
            return;
        }
        final ViewTreeObserver registered = mObservedFocusTree;
        mObservedFocusTree = null;
        mWindowFocusRegistered = false;
        if (registered != null && registered.isAlive()) {
            registered.removeOnWindowFocusChangeListener(mWindowFocusListener);
        } else {
            final ViewTreeObserver current = host.getViewTreeObserver();
            if (current != null && current.isAlive()) {
                current.removeOnWindowFocusChangeListener(mWindowFocusListener);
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

    boolean isTouchExplorationListenerRegisteredForTest() {
        return mTouchExplorationRegistered;
    }

    boolean isReducedMotionObserverRegisteredForTest() {
        return mObservedContentResolver != null;
    }

    private static float clamp01(final float value) {
        if (!Float.isFinite(value) || value <= 0f) {
            return 0f;
        }
        return Math.min(1f, value);
    }

    private static final class SystemUptimeClock implements Clock {
        static final SystemUptimeClock INSTANCE = new SystemUptimeClock();

        private SystemUptimeClock() {}

        @Override
        public long uptimeMillis() {
            return SystemClock.uptimeMillis();
        }
    }

    private static final class TickRunnable implements Runnable {
        private final CarouselAutoPlayController mController;

        private TickRunnable(final CarouselAutoPlayController controller) {
            mController = controller;
        }

        @Override
        public void run() {
            mController.onTick();
        }
    }

    private static final class ResumeRunnable implements Runnable {
        private final CarouselAutoPlayController mController;

        private ResumeRunnable(final CarouselAutoPlayController controller) {
            mController = controller;
        }

        @Override
        public void run() {
            mController.onResumeDelayElapsed();
        }
    }

    private static final class HostAttachListener implements View.OnAttachStateChangeListener {
        private final CarouselAutoPlayController mController;

        private HostAttachListener(final CarouselAutoPlayController controller) {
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
    }

    private static final class HostScrollListener implements OnScrollListener {
        private final CarouselAutoPlayController mController;

        private HostScrollListener(final CarouselAutoPlayController controller) {
            mController = controller;
        }

        @Override
        public void onScrollItemsChanged(
                final AbstractAdapterView<?, ?> view, final ScrollItemState state) {
            mController.onHostScrollItemsChanged(view);
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {}

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
            mController.onHostScrollStateChanged(view, scrollState);
        }
    }

    private static final class HostLayoutListener implements View.OnLayoutChangeListener {
        private final CarouselAutoPlayController mController;

        private HostLayoutListener(final CarouselAutoPlayController controller) {
            mController = controller;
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
            mController.onHostLayoutChanged();
        }
    }

    private static final class HostWindowFocusListener
            implements ViewTreeObserver.OnWindowFocusChangeListener {
        private final CarouselAutoPlayController mController;

        private HostWindowFocusListener(final CarouselAutoPlayController controller) {
            mController = controller;
        }

        @Override
        public void onWindowFocusChanged(final boolean hasFocus) {
            mController.onHostWindowFocusChanged(hasFocus);
        }
    }

    private static final class AdvanceCompletion implements ScrollCompletion {
        private final CarouselAutoPlayController mController;
        private final long mGeneration;

        private AdvanceCompletion(
                final CarouselAutoPlayController controller, final long generation) {
            mController = controller;
            mGeneration = generation;
        }

        @Override
        public void onFinished(final Outcome outcome) {
            mController.onProgrammaticAdvanceFinished(mGeneration, outcome);
        }
    }

    private static final class ReducedMotionObserver extends ContentObserver {
        private final CarouselAutoPlayController mController;

        private ReducedMotionObserver(
                final Handler handler, final CarouselAutoPlayController controller) {
            super(handler);
            mController = controller;
        }

        @Override
        public void onChange(final boolean selfChange) {
            mController.onReducedMotionSettingChanged();
        }
    }

    private static final class HostVisibilityPreDrawListener
            implements ViewTreeObserver.OnPreDrawListener {
        private final CarouselAutoPlayController mController;

        private HostVisibilityPreDrawListener(final CarouselAutoPlayController controller) {
            mController = controller;
        }

        @Override
        public boolean onPreDraw() {
            mController.onHostPreDraw();
            return true;
        }
    }

    private static final class TouchExplorationListener
            implements AccessibilityManager.TouchExplorationStateChangeListener {
        private final CarouselAutoPlayController mController;

        private TouchExplorationListener(final CarouselAutoPlayController controller) {
            mController = controller;
        }

        @Override
        public void onTouchExplorationStateChanged(final boolean enabled) {
            mController.onTouchExplorationStateChanged();
        }
    }
}
