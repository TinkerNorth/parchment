// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.Adapter;
import android.widget.AdapterView;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Objects;

/**
 * Deterministic single-winner autoplay focus and pre-buffer lookahead controller for {@link
 * AbstractAdapterView} collections.
 *
 * <p>Uses {@link TileClipping} viewport geometry with zero per-frame allocations to select at most
 * one eligible visible item closest to {@link PlaybackFocusConfig#getTargetFocusFraction()},
 * applying hysteresis to avoid flip-flop oscillation, velocity gating to avoid spinning up media
 * decoders during fast flings, dwell timers before committing a new winner, and lookahead
 * computation of the next eligible item in the scroll direction.
 *
 * <p>Playback automatically pauses when the host view detaches, becomes invisible, or {@link
 * #close()} is called.
 */
public final class ActivePlaybackFocusController implements AutoCloseable {

    private static final long DEFAULT_FRAME_INTERVAL_MS = 16L;
    private static final long VELOCITY_IDLE_TIMEOUT_MS = 100L;
    private static final int MAX_NEXT_CANDIDATE_SCAN = 64;

    private final PlaybackFocusConfig mConfig;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final Watch mWatch = new Watch(this);
    private final TileClipping mGeometry = new TileClipping();
    private final Rect mViewportRect = new Rect();
    private final int[] mScreenLocationScratch = new int[2];

    @Nullable AbstractAdapterView<?, ?> mHost;
    @Nullable private PlaybackEligibilityPredicate mEligibility;
    @Nullable private OnActivePlaybackItemListener mListener;
    @Nullable private ViewTreeObserver mTree;
    @Nullable private Adapter mObservedAdapter;

    boolean mPreDrawSnapshotValid;
    private int mLastScreenX;
    private int mLastScreenY;
    private int mLastWidth;
    private int mLastHeight;
    private int mLastVisibility;
    private int mLastWindowVisibility;
    private boolean mLastShown;
    private boolean mLastAttached;
    private boolean mLastLaidOut;
    private boolean mLastPassive;
    private long mLastExactOffset;
    private int mLastBindingGeneration;
    private int mLastChildCount;
    private int mLastFirstChildPos;
    private int mLastFirstChildEdge;
    @Nullable private View mLastFocusedChild;
    private boolean mLastInTouchMode;
    @Nullable private Adapter mLastEvaluatedAdapter;
    private int mLastAdapterCount;
    int mEvaluationCount;

    private int mActivePosition = AdapterView.INVALID_POSITION;
    private long mActiveStableId = AdapterView.INVALID_ROW_ID;
    private int mNextCandidatePosition = AdapterView.INVALID_POSITION;
    private long mNextCandidateStableId = AdapterView.INVALID_ROW_ID;
    private boolean mScrollingTooFast;

    private int mPendingPosition = AdapterView.INVALID_POSITION;
    private long mPendingStableId = AdapterView.INVALID_ROW_ID;
    private long mPendingSinceMs = -1L;

    private int mScrollDirection = 1;
    private float mVelocityPxPerSec;
    private long mLastScrollTimeMs = -1L;
    private int mSameMsDisplacement;
    long mWakeAtMs = -1L;
    private boolean mClosed;

    static ActivePlaybackFocusController observe(
            @NonNull final AbstractAdapterView<?, ?> host,
            @NonNull final PlaybackFocusConfig config,
            @Nullable final PlaybackEligibilityPredicate eligibility,
            @NonNull final OnActivePlaybackItemListener listener) {
        return new ActivePlaybackFocusController(
                Objects.requireNonNull(host, "host"),
                Objects.requireNonNull(config, "config"),
                eligibility,
                Objects.requireNonNull(listener, "listener"));
    }

    private ActivePlaybackFocusController(
            @NonNull final AbstractAdapterView<?, ?> host,
            @NonNull final PlaybackFocusConfig config,
            @Nullable final PlaybackEligibilityPredicate eligibility,
            @NonNull final OnActivePlaybackItemListener listener) {
        mHost = host;
        mConfig = config;
        mEligibility = eligibility;
        mListener = listener;
        host.addOnAttachStateChangeListener(mWatch);
        host.addOnScrollListener(mWatch);
        if (host.isAttachedToWindow()) {
            attach();
        }
    }

    /**
     * Returns the adapter position of the currently active playback item, or {@link
     * AdapterView#INVALID_POSITION} when paused or no item qualifies.
     *
     * @return active adapter position, or {@link AdapterView#INVALID_POSITION}
     */
    public int getActivePosition() {
        return mActivePosition;
    }

    /**
     * Returns the stable ID of the currently active playback item, or {@link
     * AdapterView#INVALID_ROW_ID} when unavailable or paused.
     *
     * @return active stable item ID, or {@link AdapterView#INVALID_ROW_ID}
     */
    public long getActiveStableId() {
        return mActiveStableId;
    }

    /**
     * Returns the adapter position of the nearest eligible item ahead in the current scroll
     * direction for pre-buffering, or {@link AdapterView#INVALID_POSITION} when none exists.
     *
     * @return next pre-buffer candidate position, or {@link AdapterView#INVALID_POSITION}
     */
    public int getNextCandidatePosition() {
        return mNextCandidatePosition;
    }

    /**
     * Returns the stable ID of the next pre-buffer candidate, or {@link AdapterView#INVALID_ROW_ID}
     * when unavailable.
     *
     * @return next pre-buffer candidate stable ID, or {@link AdapterView#INVALID_ROW_ID}
     */
    public long getNextCandidateStableId() {
        return mNextCandidateStableId;
    }

    /**
     * Returns whether live scroll velocity currently exceeds {@link
     * PlaybackFocusConfig#getMaxScrollVelocityPxPerSec()}.
     *
     * @return {@code true} when active switching is suppressed due to high scroll velocity
     */
    public boolean isScrollingTooFast() {
        return mScrollingTooFast;
    }

    /**
     * Runs an immediate synchronous evaluation pass on the main thread, useful for deterministic
     * testing or refreshing focus after external eligibility state changes.
     */
    @MainThread
    public void evaluateNow() {
        mPreDrawSnapshotValid = false;
        evaluate(SystemClock.uptimeMillis());
    }

    /**
     * Stops observing the host view, cancels pending dwell timers, and emits a final paused state
     * if an active item, candidate, or velocity suppression state was present. Calling {@code
     * close()} more than once is safe.
     */
    @Override
    @MainThread
    public void close() {
        if (mClosed) {
            return;
        }
        mClosed = true;
        final AbstractAdapterView<?, ?> host = mHost;
        mHost = null;
        if (host != null) {
            host.removeOnAttachStateChangeListener(mWatch);
            host.removeOnScrollListener(mWatch);
            detachObserver(host);
        }
        wakeAt(-1L);
        clearPending();
        resetVelocity();
        mObservedAdapter = null;
        mPreDrawSnapshotValid = false;
        mLastFocusedChild = null;
        mLastEvaluatedAdapter = null;
        mEligibility = null;

        final boolean hadState =
                mActivePosition != AdapterView.INVALID_POSITION
                        || mActiveStableId != AdapterView.INVALID_ROW_ID
                        || mNextCandidatePosition != AdapterView.INVALID_POSITION
                        || mNextCandidateStableId != AdapterView.INVALID_ROW_ID
                        || mScrollingTooFast;
        mActivePosition = AdapterView.INVALID_POSITION;
        mActiveStableId = AdapterView.INVALID_ROW_ID;
        mNextCandidatePosition = AdapterView.INVALID_POSITION;
        mNextCandidateStableId = AdapterView.INVALID_ROW_ID;
        mScrollingTooFast = false;

        final OnActivePlaybackItemListener listener = mListener;
        mListener = null;
        if (hadState && listener != null) {
            listener.onActivePlaybackItemChanged(
                    AdapterView.INVALID_POSITION,
                    AdapterView.INVALID_ROW_ID,
                    AdapterView.INVALID_POSITION,
                    AdapterView.INVALID_ROW_ID,
                    false);
        }
    }

    void attach() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (mClosed || host == null) {
            return;
        }
        final ViewTreeObserver tree = host.getViewTreeObserver();
        if (tree != mTree) {
            detachObserver(host);
            mTree = tree;
            if (tree != null && tree.isAlive()) {
                tree.addOnPreDrawListener(mWatch);
                tree.addOnGlobalLayoutListener(mWatch);
                tree.addOnGlobalFocusChangeListener(mWatch);
            }
        }
        wakeAt(SystemClock.uptimeMillis());
    }

    void detach() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (host != null) {
            detachObserver(host);
        }
        wakeAt(-1L);
        clearPending();
        resetVelocity();
        mObservedAdapter = null;
        mPreDrawSnapshotValid = false;
        mLastFocusedChild = null;
        mLastEvaluatedAdapter = null;
        commitState(
                AdapterView.INVALID_POSITION,
                AdapterView.INVALID_ROW_ID,
                AdapterView.INVALID_POSITION,
                AdapterView.INVALID_ROW_ID,
                false);
    }

    private void detachObserver(@NonNull final AbstractAdapterView<?, ?> host) {
        final ViewTreeObserver observer =
                mTree != null && mTree.isAlive() ? mTree : host.getViewTreeObserver();
        if (observer != null && observer.isAlive()) {
            observer.removeOnPreDrawListener(mWatch);
            observer.removeOnGlobalLayoutListener(mWatch);
            observer.removeOnGlobalFocusChangeListener(mWatch);
        }
        mTree = null;
    }

    void onScrolledInternal(final int displacement) {
        final AbstractAdapterView<?, ?> host = mHost;
        if (mClosed || host == null || displacement == 0) {
            return;
        }
        final long now = SystemClock.uptimeMillis();
        final int direction = host.sceneLayout().physicalToAdapterDirection(displacement);
        if (direction != 0) {
            mScrollDirection = direction;
        }
        final int absDelta =
                displacement == Integer.MIN_VALUE ? Integer.MAX_VALUE : Math.abs(displacement);
        if (mLastScrollTimeMs < 0L) {
            mSameMsDisplacement = absDelta;
            mVelocityPxPerSec = (absDelta * 1000f) / (float) DEFAULT_FRAME_INTERVAL_MS;
        } else {
            final long dt = now - mLastScrollTimeMs;
            if (dt <= 0L) {
                mSameMsDisplacement =
                        absDelta > Integer.MAX_VALUE - mSameMsDisplacement
                                ? Integer.MAX_VALUE
                                : mSameMsDisplacement + absDelta;
                mVelocityPxPerSec =
                        (mSameMsDisplacement * 1000f) / (float) DEFAULT_FRAME_INTERVAL_MS;
            } else if (dt >= VELOCITY_IDLE_TIMEOUT_MS) {
                mSameMsDisplacement = absDelta;
                mVelocityPxPerSec = (absDelta * 1000f) / (float) DEFAULT_FRAME_INTERVAL_MS;
            } else {
                mSameMsDisplacement = absDelta;
                mVelocityPxPerSec = (absDelta * 1000f) / (float) dt;
            }
        }
        mLastScrollTimeMs = now;
        mPreDrawSnapshotValid = false;
        evaluate(now);
    }

    void onScrollStateChangedInternal(@NonNull final ScrollState scrollState) {
        if (mClosed) {
            return;
        }
        mPreDrawSnapshotValid = false;
        if (scrollState == ScrollState.idle) {
            resetVelocity();
            evaluate(SystemClock.uptimeMillis());
        }
    }

    void onPreDraw() {
        final AbstractAdapterView<?, ?> host = mHost;
        if (mClosed || host == null) {
            return;
        }
        final long now = SystemClock.uptimeMillis();
        if (mPreDrawSnapshotValid
                && !mScrollingTooFast
                && mPendingPosition == AdapterView.INVALID_POSITION
                && (mWakeAtMs < 0L || now < mWakeAtMs)
                && host.currentScrollState() == ScrollState.idle) {
            host.getLocationOnScreen(mScreenLocationScratch);
            if (mScreenLocationScratch[0] == mLastScreenX
                    && mScreenLocationScratch[1] == mLastScreenY
                    && host.getWidth() == mLastWidth
                    && host.getHeight() == mLastHeight
                    && host.getVisibility() == mLastVisibility
                    && host.getWindowVisibility() == mLastWindowVisibility
                    && host.isShown() == mLastShown
                    && host.isAttachedToWindow() == mLastAttached
                    && host.isLaidOut() == mLastLaidOut
                    && host.isPassiveCollection() == mLastPassive
                    && host.getFocusedChild() == mLastFocusedChild
                    && host.isInTouchMode() == mLastInTouchMode) {
                final Adapter adapter = host.getAdapter();
                final int adapterCount = adapter == null ? -1 : adapter.getCount();
                if (adapter == mLastEvaluatedAdapter && adapterCount == mLastAdapterCount) {
                    final LayoutManager<?> layout = host.sceneLayout();
                    final int childCount = host.getChildCount();
                    final int firstChildPos;
                    final int firstChildEdge;
                    if (childCount > 0) {
                        final View firstChild = host.getChildAt(0);
                        firstChildPos = layout.getAdapterViewManager().boundPosition(firstChild);
                        firstChildEdge =
                                layout.isVerticalScroll()
                                        ? firstChild.getTop()
                                        : firstChild.getLeft();
                    } else {
                        firstChildPos = AdapterView.INVALID_POSITION;
                        firstChildEdge = 0;
                    }
                    if (layout.bindingGeneration() == mLastBindingGeneration
                            && host.exactScrollOffset() == mLastExactOffset
                            && childCount == mLastChildCount
                            && firstChildPos == mLastFirstChildPos
                            && firstChildEdge == mLastFirstChildEdge) {
                        return;
                    }
                }
            }
        }
        evaluate(now);
    }

    private float currentVelocityPxPerSec(final long now) {
        if (mLastScrollTimeMs < 0L) {
            return 0f;
        }
        final long elapsed = now - mLastScrollTimeMs;
        if (elapsed >= VELOCITY_IDLE_TIMEOUT_MS) {
            resetVelocity();
            return 0f;
        }
        return mVelocityPxPerSec;
    }

    private void resetVelocity() {
        mVelocityPxPerSec = 0f;
        mLastScrollTimeMs = -1L;
        mSameMsDisplacement = 0;
    }

    void evaluate(final long now) {
        final AbstractAdapterView<?, ?> host = mHost;
        if (mClosed || host == null) {
            return;
        }
        mEvaluationCount++;
        host.getLocationOnScreen(mScreenLocationScratch);
        mLastScreenX = mScreenLocationScratch[0];
        mLastScreenY = mScreenLocationScratch[1];
        mLastWidth = host.getWidth();
        mLastHeight = host.getHeight();
        mLastVisibility = host.getVisibility();
        mLastWindowVisibility = host.getWindowVisibility();
        mLastShown = host.isShown();
        mLastAttached = host.isAttachedToWindow();
        mLastLaidOut = host.isLaidOut();
        mLastPassive = host.isPassiveCollection();
        mLastFocusedChild = host.getFocusedChild();
        mLastInTouchMode = host.isInTouchMode();
        final Adapter snapshotAdapter = host.getAdapter();
        mLastEvaluatedAdapter = snapshotAdapter;
        mLastAdapterCount = snapshotAdapter == null ? -1 : snapshotAdapter.getCount();
        final LayoutManager<?> snapshotLayout = host.sceneLayout();
        mLastBindingGeneration = snapshotLayout.bindingGeneration();
        mLastExactOffset = host.exactScrollOffset();
        final int snapshotChildCount = host.getChildCount();
        mLastChildCount = snapshotChildCount;
        if (snapshotChildCount > 0) {
            final View firstChild = host.getChildAt(0);
            mLastFirstChildPos = snapshotLayout.getAdapterViewManager().boundPosition(firstChild);
            mLastFirstChildEdge =
                    snapshotLayout.isVerticalScroll() ? firstChild.getTop() : firstChild.getLeft();
        } else {
            mLastFirstChildPos = AdapterView.INVALID_POSITION;
            mLastFirstChildEdge = 0;
        }
        mPreDrawSnapshotValid = true;
        if (!host.isAttachedToWindow()
                || !host.isShown()
                || host.getWindowVisibility() != View.VISIBLE
                || host.isPassiveCollection()) {
            wakeAt(-1L);
            clearPending();
            resetVelocity();
            commitState(
                    AdapterView.INVALID_POSITION,
                    AdapterView.INVALID_ROW_ID,
                    AdapterView.INVALID_POSITION,
                    AdapterView.INVALID_ROW_ID,
                    false);
            return;
        }

        final Adapter adapter = host.getAdapter();
        final boolean adapterSwapped = adapter != mObservedAdapter;
        if (adapterSwapped) {
            mObservedAdapter = adapter;
            clearPending();
        }
        if (adapter == null || adapter.getCount() <= 0) {
            wakeAt(-1L);
            clearPending();
            commitState(
                    AdapterView.INVALID_POSITION,
                    AdapterView.INVALID_ROW_ID,
                    AdapterView.INVALID_POSITION,
                    AdapterView.INVALID_ROW_ID,
                    false);
            return;
        }
        if (!host.isLaidOut()) {
            return;
        }

        final LayoutManager<?> layout = host.sceneLayout();
        final View heading = layout.getPinnedHeading();
        if (!mGeometry.viewport(host, heading)) {
            wakeAt(-1L);
            clearPending();
            commitState(
                    AdapterView.INVALID_POSITION,
                    AdapterView.INVALID_ROW_ID,
                    AdapterView.INVALID_POSITION,
                    AdapterView.INVALID_ROW_ID,
                    false);
            return;
        }

        mGeometry.viewportBounds(mViewportRect);
        final boolean vertical = layout.isVerticalScroll();
        final boolean reversed = layout.getScrollDirectionManager().reversed();
        final int vpMin = vertical ? mViewportRect.top : mViewportRect.left;
        final int vpMax = vertical ? mViewportRect.bottom : mViewportRect.right;
        final float vpExtent = vpMax - vpMin;
        if (vpExtent <= 0f) {
            wakeAt(-1L);
            clearPending();
            commitState(
                    AdapterView.INVALID_POSITION,
                    AdapterView.INVALID_ROW_ID,
                    AdapterView.INVALID_POSITION,
                    AdapterView.INVALID_ROW_ID,
                    false);
            return;
        }

        final float targetFocusFraction = mConfig.getTargetFocusFraction();
        final float focusCoord =
                reversed
                        ? vpMax - targetFocusFraction * vpExtent
                        : vpMin + targetFocusFraction * vpExtent;
        final float minVisible = mConfig.getMinVisibleFraction();
        final float hysteresis = mConfig.getHysteresisFraction();
        final AdapterViewManager manager = layout.getAdapterViewManager();
        final boolean adapterHasStableIds = manager.hasStableIds();
        final PlaybackEligibilityPredicate eligibility = mEligibility;
        final View preferredFocusedChild =
                mConfig.isPreferFocusedItem() && !host.isInTouchMode()
                        ? host.getFocusedChild()
                        : null;

        int winnerPos = AdapterView.INVALID_POSITION;
        long winnerStableId = AdapterView.INVALID_ROW_ID;
        float winnerScore = Float.POSITIVE_INFINITY;
        int focusedWinnerPos = AdapterView.INVALID_POSITION;
        long focusedWinnerStableId = AdapterView.INVALID_ROW_ID;

        boolean activeStillValid = false;
        int activeCurrentPos = AdapterView.INVALID_POSITION;
        int firstVisiblePos = AdapterView.INVALID_POSITION;
        int lastVisiblePos = AdapterView.INVALID_POSITION;

        final int childCount = host.getChildCount();
        for (int index = 0; index < childCount; index++) {
            final View row = host.getChildAt(index);
            final int position = manager.boundPosition(row);
            if (position < 0) {
                continue;
            }
            final View content = host.adapterContent(row);
            if (content == null || !mGeometry.measure(host, content)) {
                continue;
            }
            final double fraction = mGeometry.fraction(row == heading);
            if (fraction <= 0d) {
                continue;
            }
            if (firstVisiblePos == AdapterView.INVALID_POSITION || position < firstVisiblePos) {
                firstVisiblePos = position;
            }
            if (lastVisiblePos == AdapterView.INVALID_POSITION || position > lastVisiblePos) {
                lastVisiblePos = position;
            }
            if (fraction < minVisible) {
                continue;
            }
            final long stableId =
                    adapterHasStableIds && manager.hasRecordedId(row)
                            ? manager.recordedIdValue(row)
                            : AdapterView.INVALID_ROW_ID;
            if (eligibility != null && !eligibility.isEligibleForPlayback(position, stableId)) {
                continue;
            }

            final Rect bounds = mGeometry.bounds();
            final float itemCenter =
                    vertical
                            ? (bounds.top + bounds.bottom) * 0.5f
                            : (bounds.left + bounds.right) * 0.5f;
            float score = Math.abs(itemCenter - focusCoord) / vpExtent;
            final boolean isCurrentActive =
                    !adapterSwapped
                            && matchesIdentity(
                                    mActivePosition, mActiveStableId, position, stableId);
            if (isCurrentActive) {
                activeStillValid = true;
                activeCurrentPos = position;
                score -= hysteresis;
            }
            if (row == preferredFocusedChild) {
                focusedWinnerPos = position;
                focusedWinnerStableId = stableId;
            }
            if (score < winnerScore || (score == winnerScore && position < winnerPos)) {
                winnerScore = score;
                winnerPos = position;
                winnerStableId = stableId;
            }
        }
        if (focusedWinnerPos != AdapterView.INVALID_POSITION) {
            winnerPos = focusedWinnerPos;
            winnerStableId = focusedWinnerStableId;
        }

        final float velocity = currentVelocityPxPerSec(now);
        final boolean tooFast = Math.abs(velocity) > mConfig.getMaxScrollVelocityPxPerSec();
        long nextWake = -1L;
        if (tooFast && mLastScrollTimeMs >= 0L) {
            nextWake = safeAdd(mLastScrollTimeMs, VELOCITY_IDLE_TIMEOUT_MS);
        }

        final int itemCount = adapter.getCount();
        final int effectiveActivePos;
        final long effectiveActiveId;
        if (tooFast) {
            clearPending();
            if (!adapterSwapped && activeStillValid && activeCurrentPos < itemCount) {
                effectiveActivePos = activeCurrentPos;
                effectiveActiveId = mActiveStableId;
            } else {
                effectiveActivePos = AdapterView.INVALID_POSITION;
                effectiveActiveId = AdapterView.INVALID_ROW_ID;
            }
        } else if (winnerPos == AdapterView.INVALID_POSITION) {
            clearPending();
            effectiveActivePos = AdapterView.INVALID_POSITION;
            effectiveActiveId = AdapterView.INVALID_ROW_ID;
        } else if (!adapterSwapped
                && matchesIdentity(mActivePosition, mActiveStableId, winnerPos, winnerStableId)) {
            clearPending();
            effectiveActivePos = winnerPos;
            effectiveActiveId = winnerStableId;
        } else {
            final long dwellMillis = mConfig.getDwellMillis();
            if (dwellMillis <= 0L) {
                clearPending();
                effectiveActivePos = winnerPos;
                effectiveActiveId = winnerStableId;
            } else {
                if (!matchesIdentity(
                        mPendingPosition, mPendingStableId, winnerPos, winnerStableId)) {
                    mPendingPosition = winnerPos;
                    mPendingStableId = winnerStableId;
                    mPendingSinceMs = now;
                } else {
                    mPendingPosition = winnerPos;
                }
                final long elapsed = Math.max(0L, now - mPendingSinceMs);
                final long remaining = dwellMillis - elapsed;
                if (remaining <= 0L) {
                    clearPending();
                    effectiveActivePos = winnerPos;
                    effectiveActiveId = winnerStableId;
                } else {
                    final long due = safeAdd(now, remaining);
                    nextWake = nextWake < 0L || due < nextWake ? due : nextWake;
                    if (!adapterSwapped && activeStillValid) {
                        effectiveActivePos = activeCurrentPos;
                        effectiveActiveId = mActiveStableId;
                    } else {
                        effectiveActivePos = AdapterView.INVALID_POSITION;
                        effectiveActiveId = AdapterView.INVALID_ROW_ID;
                    }
                }
            }
        }

        final int anchorForNext;
        if (effectiveActivePos != AdapterView.INVALID_POSITION) {
            anchorForNext = effectiveActivePos;
        } else if (winnerPos != AdapterView.INVALID_POSITION) {
            anchorForNext = winnerPos;
        } else if (mScrollDirection >= 0) {
            anchorForNext = firstVisiblePos;
        } else {
            anchorForNext = lastVisiblePos;
        }
        final int nextPos =
                findNextCandidatePosition(
                        adapter,
                        adapter.hasStableIds(),
                        itemCount,
                        anchorForNext,
                        layout.isCircular(),
                        eligibility);
        final long nextId =
                nextPos != AdapterView.INVALID_POSITION && adapter.hasStableIds()
                        ? adapter.getItemId(nextPos)
                        : AdapterView.INVALID_ROW_ID;

        wakeAt(nextWake);
        commitState(effectiveActivePos, effectiveActiveId, nextPos, nextId, tooFast);
    }

    private int findNextCandidatePosition(
            @NonNull final Adapter adapter,
            final boolean hasStableIds,
            final int itemCount,
            final int anchorPosition,
            final boolean circular,
            @Nullable final PlaybackEligibilityPredicate eligibility) {
        if (anchorPosition == AdapterView.INVALID_POSITION || itemCount <= 0) {
            return AdapterView.INVALID_POSITION;
        }
        final int direction = mScrollDirection >= 0 ? 1 : -1;
        if (!circular) {
            int position = anchorPosition + direction;
            int scanned = 0;
            while (position >= 0 && position < itemCount && scanned < MAX_NEXT_CANDIDATE_SCAN) {
                final long stableId =
                        hasStableIds ? adapter.getItemId(position) : AdapterView.INVALID_ROW_ID;
                if (eligibility == null || eligibility.isEligibleForPlayback(position, stableId)) {
                    return position;
                }
                position += direction;
                scanned++;
            }
            return AdapterView.INVALID_POSITION;
        }
        if (itemCount <= 1) {
            return AdapterView.INVALID_POSITION;
        }
        final int maxSteps = Math.min(itemCount - 1, MAX_NEXT_CANDIDATE_SCAN);
        int position = anchorPosition;
        for (int scanned = 0; scanned < maxSteps; scanned++) {
            position += direction;
            if (position >= itemCount) {
                position = 0;
            } else if (position < 0) {
                position = itemCount - 1;
            }
            final long stableId =
                    hasStableIds ? adapter.getItemId(position) : AdapterView.INVALID_ROW_ID;
            if (eligibility == null || eligibility.isEligibleForPlayback(position, stableId)) {
                return position;
            }
        }
        return AdapterView.INVALID_POSITION;
    }

    private void commitState(
            final int activePosition,
            final long activeStableId,
            final int nextCandidatePosition,
            final long nextCandidateStableId,
            final boolean scrollingTooFast) {
        if (activePosition == mActivePosition
                && activeStableId == mActiveStableId
                && nextCandidatePosition == mNextCandidatePosition
                && nextCandidateStableId == mNextCandidateStableId
                && scrollingTooFast == mScrollingTooFast) {
            return;
        }
        mActivePosition = activePosition;
        mActiveStableId = activeStableId;
        mNextCandidatePosition = nextCandidatePosition;
        mNextCandidateStableId = nextCandidateStableId;
        mScrollingTooFast = scrollingTooFast;
        final OnActivePlaybackItemListener listener = mListener;
        if (listener != null) {
            listener.onActivePlaybackItemChanged(
                    activePosition,
                    activeStableId,
                    nextCandidatePosition,
                    nextCandidateStableId,
                    scrollingTooFast);
        }
    }

    private void clearPending() {
        mPendingPosition = AdapterView.INVALID_POSITION;
        mPendingStableId = AdapterView.INVALID_ROW_ID;
        mPendingSinceMs = -1L;
    }

    private void wakeAt(final long timeMs) {
        if (timeMs == mWakeAtMs) {
            return;
        }
        if (mWakeAtMs >= 0L) {
            mMain.removeCallbacks(mWatch);
        }
        mWakeAtMs = timeMs;
        if (timeMs >= 0L) {
            mMain.postAtTime(mWatch, timeMs);
        }
    }

    private static boolean matchesIdentity(
            final int storedPos,
            final long storedId,
            final int candidatePos,
            final long candidateId) {
        if (storedPos == AdapterView.INVALID_POSITION
                || candidatePos == AdapterView.INVALID_POSITION) {
            return false;
        }
        if (storedId != AdapterView.INVALID_ROW_ID && candidateId != AdapterView.INVALID_ROW_ID) {
            return storedId == candidateId;
        }
        return storedPos == candidatePos;
    }

    private static long safeAdd(final long base, final long delta) {
        return delta > Long.MAX_VALUE - base ? Long.MAX_VALUE : base + delta;
    }

    private static final class Watch
            implements Runnable,
                    View.OnAttachStateChangeListener,
                    ViewTreeObserver.OnPreDrawListener,
                    ViewTreeObserver.OnGlobalLayoutListener,
                    ViewTreeObserver.OnGlobalFocusChangeListener,
                    OnScrollListener {
        private final ActivePlaybackFocusController mOwner;

        Watch(@NonNull final ActivePlaybackFocusController owner) {
            mOwner = owner;
        }

        @Override
        public void run() {
            mOwner.mWakeAtMs = -1L;
            mOwner.evaluate(SystemClock.uptimeMillis());
        }

        @Override
        public void onGlobalLayout() {
            mOwner.mPreDrawSnapshotValid = false;
            mOwner.evaluate(SystemClock.uptimeMillis());
        }

        @Override
        public void onGlobalFocusChanged(
                @Nullable final View oldFocus, @Nullable final View newFocus) {
            final AbstractAdapterView<?, ?> host = mOwner.mHost;
            if (host != null
                    && mOwner.mConfig.isPreferFocusedItem()
                    && !host.isInTouchMode()
                    && host.getFocusedChild() != mOwner.mLastFocusedChild) {
                mOwner.mPreDrawSnapshotValid = false;
                mOwner.evaluate(SystemClock.uptimeMillis());
            }
        }

        @Override
        public boolean onPreDraw() {
            mOwner.onPreDraw();
            return true;
        }

        @Override
        public void onViewAttachedToWindow(final View host) {
            if (mOwner.mHost == host) {
                mOwner.attach();
            }
        }

        @Override
        public void onViewDetachedFromWindow(final View host) {
            if (mOwner.mHost == host) {
                mOwner.detach();
            }
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            if (mOwner.mHost == view) {
                mOwner.onScrolledInternal(displacement);
            }
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
            if (mOwner.mHost == view) {
                mOwner.onScrollStateChangedInternal(scrollState);
            }
        }
    }
}
