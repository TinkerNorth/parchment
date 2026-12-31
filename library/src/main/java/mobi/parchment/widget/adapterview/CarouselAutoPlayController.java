// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.SystemClock;
import android.view.View;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Objects;

/**
 * Lifecycle-, touch-, reduced-motion-, and accessibility-aware auto-play controller for {@link
 * AbstractAdapterView} hosts such as {@link MaskedCarouselView}.
 *
 * <p>Uses zero third-party or AndroidX runtime dependencies and reads cached reduced-motion and
 * TalkBack state through the host's {@link SystemEnvironmentHub} (zero per-tick Binder IPC).
 */
public final class CarouselAutoPlayController implements AutoCloseable {

    /** Default dwell interval per slide in milliseconds ({@code 4000L}). */
    public static final long DEFAULT_INTERVAL_MILLIS = AutoPlayStateMachine.DEFAULT_INTERVAL_MILLIS;

    /** Default delay before resuming auto-play after a user touch interaction ({@code 1500L}). */
    public static final long DEFAULT_RESUME_DELAY_MILLIS =
            AutoPlayStateMachine.DEFAULT_RESUME_DELAY_MILLIS;

    private static final LoopMode[] LOOP_MODES = LoopMode.values();

    /** Boundary traversal policy when auto-play reaches the end of the adapter. */
    public enum LoopMode {
        /** Wraps from the final item back to item {@code 0}. */
        WRAP,
        /** Reverses direction at each end, oscillating back and forth across items. */
        PING_PONG,
        /**
         * Stops when the final item finishes its dwell interval. If more stops become reachable,
         * playback can resume without repeating that dwell.
         */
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
    private final AutoPlayStateMachine mState = new AutoPlayStateMachine();
    @Nullable private HostCallbacks mCallbacks;

    @Nullable private OnAutoPlayProgressListener mProgressListener;
    @Nullable private AbstractAdapterView<?, ?> mHost;
    @Nullable private SystemEnvironmentHub.Subscription mEnvSubscription;
    @Nullable private ViewTreeObserver mObservedPreDrawTree;
    @Nullable private ViewTreeObserver mObservedFocusTree;
    private boolean mPreDrawRegistered;
    private boolean mWindowFocusRegistered;
    private boolean mAdvancingProgrammatically;
    private int mPendingAdvanceCompletions;
    private boolean mHasScheduledCallback;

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
        mCallbacks = new HostCallbacks(this);
        host.addOnAttachStateChangeListener(mCallbacks);
        host.addOnScrollListener(mCallbacks);
        host.addOnLayoutChangeListener(mCallbacks);
        if (host.isAttachedToWindow()) {
            setEnvironmentObserving(host, true);
            setWindowFocusListening(host, true);
        }
        mPendingAdvanceCompletions = 0;
        mState.resetOnAttach(
                host.currentScrollState() == ScrollState.dragging,
                FocalItemResolver.readFocalPosition(host),
                nowMillis());
        updateScheduling();
    }

    /** Detaches from the current host and removes all scheduled callbacks and listeners. */
    public void detach() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return;
        }
        cancelScheduledCallback(host);
        setPreDrawListening(host, false);
        setWindowFocusListening(host, false);
        setEnvironmentObserving(host, false);
        host.removeOnAttachStateChangeListener(mCallbacks);
        host.removeOnScrollListener(mCallbacks);
        host.removeOnLayoutChangeListener(mCallbacks);
        // Scroll completions and snapshot listener dispatches may outlive this attachment.
        mCallbacks.mController = null;
        mCallbacks = null;
        mHost = null;
        mAdvancingProgrammatically = false;
        mPendingAdvanceCompletions = 0;
        mState.resetOnDetach();
    }

    /** Alias for {@link #detach()} supporting try-with-resources cleanup. */
    @Override
    public void close() {
        detach();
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
        return mState.mIntervalMillis;
    }

    /**
     * Sets the dwell duration per slide in milliseconds.
     *
     * @param intervalMillis positive duration in milliseconds
     */
    public void setIntervalMillis(final long intervalMillis) {
        if (mState.setIntervalMillis(intervalMillis)) {
            updateScheduling();
        }
    }

    /**
     * Returns whether user touch drags pause auto-play. The default is {@code true}.
     *
     * @return {@code true} when touch gestures pause auto-play
     */
    public boolean isPauseOnTouch() {
        return mState.mPauseOnTouch;
    }

    /**
     * Configures whether user touch drags pause auto-play.
     *
     * @param pauseOnTouch {@code true} to pause on user drag and wait {@link #getResumeDelayMillis}
     *     after settling
     */
    public void setPauseOnTouch(final boolean pauseOnTouch) {
        final boolean dragging =
                mHost != null && mHost.currentScrollState() == ScrollState.dragging;
        if (mState.setPauseOnTouch(pauseOnTouch, dragging)) {
            if (pauseOnTouch && dragging) {
                mPendingAdvanceCompletions = 0;
            }
            updateScheduling();
        }
    }

    /**
     * Returns the delay in milliseconds before auto-play resumes after a user drag settles.
     *
     * @return nonnegative resume delay in milliseconds
     */
    public long getResumeDelayMillis() {
        return mState.mResumeDelayMillis;
    }

    /**
     * Sets the delay in milliseconds before auto-play resumes after a user drag settles.
     *
     * @param resumeDelayMillis nonnegative resume delay in milliseconds
     */
    public void setResumeDelayMillis(final long resumeDelayMillis) {
        if (mState.setResumeDelayMillis(resumeDelayMillis, nowMillis())) {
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
        return mState.mPauseOnReducedMotion;
    }

    /**
     * Configures whether system reduced motion pauses auto-play.
     *
     * @param pauseOnReducedMotion {@code true} to pause when system animations are disabled
     */
    public void setPauseOnReducedMotion(final boolean pauseOnReducedMotion) {
        if (mState.mPauseOnReducedMotion == pauseOnReducedMotion) {
            return;
        }
        mState.mPauseOnReducedMotion = pauseOnReducedMotion;
        if (mHost != null) {
            mHost.systemEnvironmentHub().refreshReducedMotion();
        }
        updateScheduling();
    }

    /**
     * Returns whether View focus inside the host in non-touch mode automatically pauses auto-play.
     *
     * @return {@code true} when non-touch focus pauses auto-play
     */
    public boolean isPauseOnFocus() {
        return mState.mPauseOnFocus;
    }

    /**
     * Configures whether View focus on the host or any descendant in non-touch mode pauses
     * auto-play.
     *
     * @param pauseOnFocus {@code true} to pause while focused in non-touch mode
     */
    public void setPauseOnFocus(final boolean pauseOnFocus) {
        if (mState.mPauseOnFocus == pauseOnFocus) {
            return;
        }
        mState.mPauseOnFocus = pauseOnFocus;
        updateScheduling();
    }

    /**
     * Returns whether TalkBack touch exploration or spoken accessibility services automatically
     * pause auto-play.
     *
     * @return {@code true} when TalkBack pauses auto-play
     */
    public boolean isPauseOnTalkBack() {
        return mState.mPauseOnTalkBack;
    }

    /**
     * Configures whether active TalkBack pauses auto-play.
     *
     * @param pauseOnTalkBack {@code true} to pause while TalkBack is active
     */
    public void setPauseOnTalkBack(final boolean pauseOnTalkBack) {
        if (mState.mPauseOnTalkBack == pauseOnTalkBack) {
            return;
        }
        mState.mPauseOnTalkBack = pauseOnTalkBack;
        updateScheduling();
    }

    /**
     * Returns the active boundary loop mode. The default is {@link LoopMode#WRAP}.
     *
     * @return active {@link LoopMode}
     */
    @NonNull
    public LoopMode getLoopMode() {
        return LOOP_MODES[mState.mLoopMode];
    }

    /**
     * Sets the boundary traversal mode applied when advancing past the first or final item.
     *
     * @param loopMode non-null loop mode
     */
    public void setLoopMode(@NonNull final LoopMode loopMode) {
        final LoopMode nonNull = Objects.requireNonNull(loopMode, "loopMode");
        if (mState.setLoopMode(nonNull.ordinal())) {
            updateScheduling();
        }
    }

    /**
     * Returns whether auto-play is explicitly paused via {@link #setPaused(boolean)}.
     *
     * @return {@code true} when manually paused
     */
    public boolean isPaused() {
        return mState.mUserPaused;
    }

    /**
     * Manually pauses or resumes auto-play. Resuming clears any terminal {@link LoopMode#STOP}
     * latch.
     *
     * @param paused {@code true} to pause, {@code false} to resume
     */
    public void setPaused(final boolean paused) {
        final long now = nowMillis();
        final boolean canRun = mHost != null && canRunNow(mHost, now);
        if (mState.setUserPaused(paused, canRun, now)) {
            updateScheduling();
        }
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
        return mState.mCurrentPosition;
    }

    /**
     * Returns the current slide's normalized elapsed progress in {@code [0, 1]}.
     *
     * @return elapsed progress fraction in {@code [0, 1]}
     */
    public float getProgress() {
        final long now = nowMillis();
        return mState.readProgress(mHost != null && canRunNow(mHost, now), now);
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
     * Registers a listener notified of normalized dwell progress updates ({@code 0f..1f}).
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
     * Asks the attached host to advance according to {@link #getLoopMode()}. An accepted advance
     * resets the dwell timer and reports progress for the new item. If the host rejects the
     * request, the controller keeps the current item and progress.
     *
     * @return {@code true} if the controller advanced to a next position, {@code false} otherwise
     */
    public boolean advanceNow() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) {
            return false;
        }
        final int stopCount = FocalItemResolver.readAutoPlayStopCount(host);
        final int next = mState.nextPosition(stopCount);
        if (next == AutoPlayStateMachine.NO_ADVANCE) {
            return false;
        }
        if (next == AutoPlayStateMachine.END_REACHED) {
            final int current = stopCount - 1;
            mState.commitAdvance(next, nowMillis());
            mPendingAdvanceCompletions = 0;
            cancelScheduledCallback(host);
            if (mProgressListener != null) mProgressListener.onAutoPlayProgress(current, 1f);
            return false;
        }
        final HostCallbacks session = mCallbacks;
        mPendingAdvanceCompletions++;
        mAdvancingProgrammatically = true;
        final boolean accepted;
        try {
            accepted = host.smoothScrollToPosition(next, session);
        } finally {
            if (mCallbacks == session) mAdvancingProgrammatically = false;
        }
        if (mCallbacks != session) return accepted;
        if (!accepted) {
            if (mPendingAdvanceCompletions > 0) mPendingAdvanceCompletions--;
            // A rejected due tick must not retry on every frame while the host is busy.
            if (!mHasScheduledCallback && canRunNow(host, nowMillis())) {
                scheduleDelayed(host, mState.mIntervalMillis);
            }
            return false;
        }
        mState.commitAdvance(next, nowMillis());
        updateScheduling();
        if (mCallbacks == session && mProgressListener != null) {
            mProgressListener.onAutoPlayProgress(next, 0f);
        }
        return true;
    }

    boolean isObservingEnvironmentForTest() {
        return mEnvSubscription != null
                && mEnvSubscription.isActive()
                && mHost != null
                && mHost.systemEnvironmentHub().isObserving();
    }

    void onProgrammaticAdvanceFinished(final ScrollCompletion.Outcome outcome) {
        if (mHost == null) return;
        if (mPendingAdvanceCompletions > 0) {
            mPendingAdvanceCompletions--;
        }
        if (mPendingAdvanceCompletions == 0
                && (outcome == ScrollCompletion.Outcome.INTERRUPTED
                        || outcome == ScrollCompletion.Outcome.TARGET_REMOVED)) {
            mState.syncExternalPosition(
                    FocalItemResolver.readFocalPosition(mHost),
                    FocalItemResolver.readAutoPlayStopCount(mHost));
            updateScheduling();
        }
    }

    void onScheduledRun() {
        mHasScheduledCallback = false;
        updateScheduling(true);
    }

    void onHostAttached() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) return;
        mState.mWindowFocusLost = false;
        mState.mTouchPaused =
                mState.mPauseOnTouch && host.currentScrollState() == ScrollState.dragging;
        setEnvironmentObserving(host, true);
        setWindowFocusListening(host, true);
        mState.mCurrentPosition = FocalItemResolver.readFocalPosition(host);
        mState.mStepStartTimeMs = nowMillis() - mState.mElapsedBeforePauseMs;
        updateScheduling();
    }

    void onHostDetached() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) return;
        mState.freezeBlocked(nowMillis());
        mPendingAdvanceCompletions = 0;
        cancelScheduledCallback(host);
        setPreDrawListening(host, false);
        setWindowFocusListening(host, false);
        setEnvironmentObserving(host, false);
    }

    void onHostScrollStateChanged(
            final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
        if (view != mHost) return;
        final long now = nowMillis();
        if (scrollState == ScrollState.dragging) {
            mPendingAdvanceCompletions = 0;
            if (mState.mPauseOnTouch) {
                mState.onDragStarted();
                cancelScheduledCallback(view);
                if (mProgressListener != null) {
                    mProgressListener.onAutoPlayProgress(mState.mCurrentPosition, 0f);
                }
            }
            return;
        }
        if (scrollState == ScrollState.idle) {
            if (!mAdvancingProgrammatically && mPendingAdvanceCompletions == 0) {
                mState.syncExternalPosition(
                        FocalItemResolver.readFocalPosition(view),
                        FocalItemResolver.readAutoPlayStopCount(view));
            }
            if (mState.mTouchPaused) {
                mState.onScrollIdleAfterTouch(now);
                scheduleAndReportRestart();
            }
        }
    }

    void onHostScrollItemsChanged(final AbstractAdapterView<?, ?> view) {
        if (view != mHost || mAdvancingProgrammatically || mPendingAdvanceCompletions > 0) return;
        if (!mState.mTouchPaused && view.currentScrollState() == ScrollState.idle) {
            final int hostPos = FocalItemResolver.readFocalPosition(view);
            if (hostPos != mState.mCurrentPosition) {
                mState.syncExternalPosition(hostPos, FocalItemResolver.readAutoPlayStopCount(view));
                if (!view.isInTouchMode()) {
                    noteNonTouchUserInteraction();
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
                || mState.mTouchPaused) {
            return;
        }
        if (!view.isInTouchMode() && view.currentScrollState() == ScrollState.idle) {
            noteNonTouchUserInteraction();
        }
    }

    void onHostGlobalFocusChanged(@Nullable final View oldFocus, @Nullable final View newFocus) {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) return;
        if (!mAdvancingProgrammatically
                && mPendingAdvanceCompletions == 0
                && !host.isInTouchMode()
                && oldFocus != null
                && newFocus != null
                && oldFocus != newFocus
                && isDescendantOrSame(host, oldFocus)
                && isDescendantOrSame(host, newFocus)) {
            noteNonTouchUserInteraction();
            return;
        }
        updateScheduling();
    }

    void onTouchExplorationStateChanged() {
        if (mHost != null) {
            mHost.systemEnvironmentHub().refreshAccessibility();
        }
        updateScheduling();
    }

    private void updateScheduling() {
        updateScheduling(false);
    }

    private void updateScheduling(final boolean fromTimer) {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host == null) return;
        final long now = nowMillis();
        final SystemEnvironmentHub hub = host.systemEnvironmentHub();
        final boolean visible =
                !mState.mWindowFocusLost
                        && host.isShown()
                        && host.getWindowVisibility() == View.VISIBLE;
        final boolean tick = fromTimer && mState.mResumeAtMs == 0L;
        final int stopCount = FocalItemResolver.readAutoPlayStopCount(host);
        mState.syncStopCount(stopCount);
        final int action =
                mState.evaluateSchedule(
                        host.isAttachedToWindow(),
                        visible,
                        mState.mPauseOnFocus && !host.isInTouchMode() && host.hasFocus(),
                        hub.isReducedMotion(),
                        hub.isTalkBackActive(),
                        stopCount,
                        now);
        cancelScheduledCallback(host);
        if (action == AutoPlayStateMachine.SCHEDULE_NONE
                || action == AutoPlayStateMachine.SCHEDULE_BLOCKED) {
            setPreDrawListening(host, host.isAttachedToWindow() && !visible);
            return;
        }
        setPreDrawListening(host, false);
        if (tick && mState.mNextDelayMs == 0L) {
            advanceNow();
            return;
        }
        // Publish the schedule before calling clients. A listener can pause, close or reattach.
        final boolean frame =
                action == AutoPlayStateMachine.SCHEDULE_TICK
                        && (mProgressListener != null || mState.mNextDelayMs == 0L);
        if (frame) {
            mHasScheduledCallback = true;
            host.postOnAnimation(mCallbacks);
        } else {
            scheduleDelayed(host, mState.mNextDelayMs);
        }
        if (tick && mProgressListener != null) {
            mProgressListener.onAutoPlayProgress(
                    mState.mCurrentPosition, mState.readProgress(true, now));
        }
    }

    private void scheduleDelayed(final AbstractAdapterView<?, ?> host, final long delayMs) {
        final long delay = Math.min(delayMs, Long.MAX_VALUE - SystemClock.uptimeMillis());
        mHasScheduledCallback = host.postDelayed(mCallbacks, delay);
    }

    private void noteNonTouchUserInteraction() {
        mState.restartAfterInteraction(nowMillis());
        scheduleAndReportRestart();
    }

    private void scheduleAndReportRestart() {
        updateScheduling();
        if (mProgressListener != null) {
            mProgressListener.onAutoPlayProgress(mState.mCurrentPosition, 0f);
        }
    }

    private boolean canRunNow(final AbstractAdapterView<?, ?> host, final long now) {
        final SystemEnvironmentHub hub = host.systemEnvironmentHub();
        return mState.canRunNow(
                host.isAttachedToWindow(),
                !mState.mWindowFocusLost
                        && host.isShown()
                        && host.getWindowVisibility() == View.VISIBLE,
                mState.mPauseOnFocus && !host.isInTouchMode() && host.hasFocus(),
                hub.isReducedMotion(),
                hub.isTalkBackActive(),
                FocalItemResolver.readAutoPlayStopCount(host),
                now);
    }

    private void cancelScheduledCallback(final AbstractAdapterView<?, ?> host) {
        if (mHasScheduledCallback) {
            host.removeCallbacks(mCallbacks);
            mHasScheduledCallback = false;
        }
    }

    private void setEnvironmentObserving(
            final AbstractAdapterView<?, ?> host, final boolean enable) {
        if (enable) {
            if (mEnvSubscription == null || !mEnvSubscription.isActive()) {
                mEnvSubscription = host.systemEnvironmentHub().subscribe(mCallbacks);
            }
            return;
        }
        final SystemEnvironmentHub.Subscription sub = mEnvSubscription;
        mEnvSubscription = null;
        if (sub != null) {
            sub.close();
        }
    }

    private void setPreDrawListening(final AbstractAdapterView<?, ?> host, final boolean enable) {
        if (mPreDrawRegistered == enable) return;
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
        final ViewTreeObserver target =
                registered != null && registered.isAlive()
                        ? registered
                        : host.getViewTreeObserver();
        if (target != null && target.isAlive()) {
            target.removeOnPreDrawListener(mCallbacks);
        }
    }

    private void setWindowFocusListening(
            final AbstractAdapterView<?, ?> host, final boolean enable) {
        if (mWindowFocusRegistered == enable) return;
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
        final ViewTreeObserver target =
                registered != null && registered.isAlive()
                        ? registered
                        : host.getViewTreeObserver();
        if (target != null && target.isAlive()) {
            target.removeOnWindowFocusChangeListener(mCallbacks);
            target.removeOnGlobalFocusChangeListener(mCallbacks);
        }
    }

    private static boolean isDescendantOrSame(final View ancestor, final View descendant) {
        View current = descendant;
        while (current != null) {
            if (current == ancestor) return true;
            final ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private static final class HostCallbacks
            implements View.OnAttachStateChangeListener,
                    OnScrollListener,
                    View.OnLayoutChangeListener,
                    ViewTreeObserver.OnWindowFocusChangeListener,
                    ViewTreeObserver.OnGlobalFocusChangeListener,
                    ViewTreeObserver.OnPreDrawListener,
                    SystemEnvironmentHub.Listener,
                    ScrollCompletion,
                    Runnable {
        @Nullable CarouselAutoPlayController mController;

        HostCallbacks(final CarouselAutoPlayController controller) {
            mController = controller;
        }

        @Override
        public void run() {
            if (mController == null) return;
            mController.onScheduledRun();
        }

        @Override
        public void onViewAttachedToWindow(final View v) {
            if (mController == null) return;
            mController.onHostAttached();
        }

        @Override
        public void onViewDetachedFromWindow(final View v) {
            if (mController == null) return;
            mController.onHostDetached();
        }

        @Override
        public void onScrollItemsChanged(
                final AbstractAdapterView<?, ?> view, final ScrollItemState state) {
            if (mController == null) return;
            mController.onHostScrollItemsChanged(view);
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            if (mController == null) return;
            mController.onHostScrolled(view, displacement);
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
            if (mController == null) return;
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
            if (mController == null) return;
            mController.updateScheduling();
        }

        @Override
        public void onWindowFocusChanged(final boolean hasFocus) {
            if (mController == null) return;
            mController.mState.mWindowFocusLost = !hasFocus;
            mController.updateScheduling();
        }

        @Override
        public void onGlobalFocusChanged(
                @Nullable final View oldFocus, @Nullable final View newFocus) {
            if (mController == null) return;
            mController.onHostGlobalFocusChanged(oldFocus, newFocus);
        }

        @Override
        public boolean onPreDraw() {
            if (mController == null) return true;
            final AbstractAdapterView<?, ?> host = mController.mHost;
            if (host != null
                    && !mController.mState.mWindowFocusLost
                    && host.isShown()
                    && host.getWindowVisibility() == View.VISIBLE) {
                mController.setPreDrawListening(host, false);
                mController.updateScheduling();
            }
            return true;
        }

        @Override
        public void onEnvironmentChanged(final int changedMask) {
            if (mController == null) return;
            if ((changedMask
                            & (SystemEnvironmentHub.CHANGE_REDUCED_MOTION
                                    | SystemEnvironmentHub.CHANGE_TALKBACK))
                    != 0) {
                mController.updateScheduling();
            }
        }

        @Override
        public void onFinished(final Outcome outcome) {
            if (mController == null) return;
            mController.onProgrammaticAdvanceFinished(outcome);
        }
    }
}
