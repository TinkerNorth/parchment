// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.SystemClock;
import android.view.Display;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.widget.AdapterView;
import androidx.annotation.Nullable;
import mobi.parchment.widget.haptics.HapticDetentConfig;
import mobi.parchment.widget.haptics.HapticDetentController;
import mobi.parchment.widget.haptics.HapticDetentType;

/**
 * Owns frame-rate voting, thermal tier polling, workload-hint throttling, fling layer caching,
 * haptic snap detents, scroll accessibility event throttling, display refresh-interval caching, and
 * viewport/item state snapshots for {@link CollectionFramePipeline}.
 */
final class CollectionViewportTelemetry {
    private static final long SCROLL_ACCESSIBILITY_EVENT_INTERVAL_MS = 100L;
    private static final long NO_SCROLL_ACCESSIBILITY_EVENT = -1L;
    static final long WORKLOAD_HINT_COOLDOWN_NANOS = 250_000_000L;
    static final long POST_IDLE_REST_NANOS = 100_000_000L;

    private final AbstractAdapterView<?, ?> mHost;
    private final CollectionFramePipeline mPipeline;
    private final FlingLayerCache.Host mFlingHost;
    private final ViewportObservers.Source mViewportSource;
    private final Runnable mClearJumpVoteRunnable;
    private final Runnable mScrollA11yRunnable;

    private FrameRateController mFrameRateController;
    private ThermalGovernor mThermalGovernor;
    private ViewportObservers mViewportObservers;
    private ViewportState mViewportState = ViewportState.EMPTY;
    private ScrollItemState mItemState = ScrollItemState.EMPTY;
    private int mLastSettledItem = AdapterView.INVALID_POSITION;
    private boolean mHasScrollLayout;
    private boolean mPendingProgrammaticJumpVote;

    private boolean mFlingLayerCachingEnabled;
    private FlingLayerCache mFlingLayerCache;

    private int mCachedRefreshDisplayId = -1;
    private int mCachedRefreshModeId = -1;
    private long mCachedDisplayFrameIntervalNanos;

    private WorkloadHintSink mWorkloadHintSink;
    private boolean mGpuWorkloadHintsEnabled;
    private boolean mHasLastWorkloadHint;
    private long mLastWorkloadHintNanos;
    private boolean mHasLastMotionEnd;
    private long mLastMotionEndNanos;
    private boolean mWasMovingForWorkloadHint;

    private long mLastScrollAccessibilityEventTime = NO_SCROLL_ACCESSIBILITY_EVENT;
    private boolean mScrollAccessibilityEventPending;

    @Nullable private HapticDetentConfig mHapticDetentConfig;
    @Nullable private HapticDetentController mHapticDetentController;
    private int mLastHapticSnapItem = AdapterView.INVALID_POSITION;
    private long mLastHapticScrollNanos;

    CollectionViewportTelemetry(
            final AbstractAdapterView<?, ?> host,
            final CollectionFramePipeline pipeline,
            final Context context,
            final FlingLayerCache.Host flingHost,
            final ViewportObservers.Source viewportSource,
            final Runnable clearJumpVoteRunnable,
            final Runnable scrollA11yRunnable) {
        mHost = host;
        mPipeline = pipeline;
        mFlingHost = flingHost;
        mViewportSource = viewportSource;
        mClearJumpVoteRunnable = clearJumpVoteRunnable;
        mScrollA11yRunnable = scrollA11yRunnable;
        mFrameRateController = FrameRateController.create(host);
        mThermalGovernor = ThermalGovernor.create(context);
    }

    boolean wasMovingForWorkloadHint() {
        return mWasMovingForWorkloadHint;
    }

    void markMovingForWorkloadHint() {
        mWasMovingForWorkloadHint = true;
    }

    boolean hasPendingProgrammaticJumpVote() {
        return mPendingProgrammaticJumpVote;
    }

    FlingLayerCache flingLayerCache() {
        return mFlingLayerCache;
    }

    boolean isFlingLayerCachingEnabled() {
        return mFlingLayerCachingEnabled;
    }

    int getCachedFlingLayerCount() {
        return mFlingLayerCache == null ? 0 : mFlingLayerCache.getLiveLayerCount();
    }

    ThermalGovernor.Tier currentThermalTier() {
        return mThermalGovernor.tier();
    }

    ThermalGovernor.Tier updateThermalTier(final long nowNanos) {
        return mThermalGovernor.update(nowNanos);
    }

    ThermalGovernor.Tier updateThermalTierAndApplyPrefetch() {
        final ThermalGovernor.Tier tier = mThermalGovernor.update(mPipeline.nowFrameTimeNanos());
        mHost.mPrefetchCoordinator.applyEffectivePrefetchCount(tier, false);
        return tier;
    }

    ThermalGovernor.Tier syncPassiveThermalTier(final ThermalGovernor.Tier foregroundTier) {
        final ThermalGovernor.Tier localTier =
                mThermalGovernor.update(mPipeline.nowFrameTimeNanos());
        final ThermalGovernor.Tier effectiveTier =
                foregroundTier != null && foregroundTier.ordinal() > localTier.ordinal()
                        ? foregroundTier
                        : localTier;
        mHost.mPrefetchCoordinator.applyEffectivePrefetchCount(effectiveTier, false);
        return effectiveTier;
    }

    void installThermalGovernorForTest(final ThermalGovernor governor) {
        if (governor == null) {
            throw new IllegalArgumentException("governor must not be null");
        }
        if (mThermalGovernor != null) {
            mThermalGovernor.detach();
        }
        mThermalGovernor = governor;
        if (mHost.isAttachedToWindow()) {
            attachThermalGovernor();
        }
        mHost.mPrefetchCoordinator.applyEffectivePrefetchCount(mThermalGovernor.tier(), false);
    }

    void installFrameRateControllerForTest(final FrameRateController controller) {
        if (controller == null) {
            throw new IllegalArgumentException("controller must not be null");
        }
        mFrameRateController = controller;
    }

    void reportPassiveVelocity(final float velocityPxPerSec, final ThermalGovernor.Tier tier) {
        mFrameRateController.reportPassiveVelocity(velocityPxPerSec, tier);
    }

    void onIdleFrameRate() {
        mFrameRateController.onIdle();
    }

    void markSettlingStart(final long nowNanos) {
        mFrameRateController.markSettlingStart(nowNanos);
    }

    void onTouchDownFrameRate(final ThermalGovernor.Tier tier) {
        mFrameRateController.onTouchDown(tier);
    }

    void onProgrammaticJumpFrameRate(final ThermalGovernor.Tier tier) {
        mFrameRateController.onProgrammaticJump(tier);
    }

    void onFrameRateFrame(
            final ScrollState state,
            final int frameDisplacement,
            final float velocityPxPerSec,
            final long frameTimeNanos,
            final ThermalGovernor.Tier thermalTier) {
        mFrameRateController.onFrame(
                state, frameDisplacement, velocityPxPerSec, frameTimeNanos, thermalTier);
    }

    void setWorkloadHintSink(@Nullable final WorkloadHintSink sink) {
        mWorkloadHintSink = sink;
    }

    @Nullable
    WorkloadHintSink getWorkloadHintSink() {
        return mWorkloadHintSink;
    }

    void setGpuWorkloadHintsEnabled(final boolean enabled) {
        mGpuWorkloadHintsEnabled = enabled;
    }

    boolean isGpuWorkloadHintsEnabled() {
        return mGpuWorkloadHintsEnabled;
    }

    void notifyGpuWorkloadIncrease(final long durationNanos) {
        if (durationNanos < 0L) {
            throw new IllegalArgumentException(
                    "GPU workload duration must be nonnegative: " + durationNanos);
        }
        if (!mGpuWorkloadHintsEnabled) {
            return;
        }
        final long nowNanos = mPipeline.nowFrameTimeNanos();
        final ThermalGovernor.Tier thermalTier = mThermalGovernor.update(nowNanos);
        if (!canDispatchWorkloadHint(thermalTier, nowNanos)) {
            return;
        }
        final WorkloadHintSink sink = mWorkloadHintSink;
        mHasLastWorkloadHint = true;
        mLastWorkloadHintNanos = nowNanos;
        sink.notifyGpuWorkloadIncrease(true, durationNanos);
    }

    void setHapticDetentConfig(@Nullable final HapticDetentConfig config) {
        mHapticDetentConfig = config;
        mHapticDetentController =
                config != null && config.isEnabled() ? new HapticDetentController(config) : null;
        mLastHapticSnapItem =
                mHasScrollLayout
                        ? mHost.sceneLayout().mMetrics.currentScrollItem()
                        : AdapterView.INVALID_POSITION;
        mLastHapticScrollNanos = 0L;
    }

    @Nullable
    HapticDetentConfig getHapticDetentConfig() {
        return mHapticDetentConfig;
    }

    @Nullable
    HapticDetentController getHapticDetentController() {
        return mHapticDetentController;
    }

    private void attachThermalGovernor() {
        final LayoutManager<?> layout = mHost.sceneLayout();
        mThermalGovernor.attach(
                layout instanceof ThermalGovernor.TierListener
                        ? (ThermalGovernor.TierListener) layout
                        : null);
    }

    void onAttachedToWindow() {
        attachThermalGovernor();
        if (mFlingLayerCachingEnabled) {
            ensureFlingLayerCacheAttached();
        }
    }

    void onDetachedFromWindow() {
        clearScrollItems();
        cancelScrollAccessibilityEvent();
        detachFlingLayerCache();
        mThermalGovernor.detach();
        mHasLastWorkloadHint = false;
        mLastWorkloadHintNanos = 0L;
        mHasLastMotionEnd = false;
        mLastMotionEndNanos = 0L;
        mWasMovingForWorkloadHint = false;
        clearPendingProgrammaticJumpVote();
        mCachedRefreshDisplayId = -1;
        mCachedRefreshModeId = -1;
        mCachedDisplayFrameIntervalNanos = 0L;
        mFrameRateController.onDetached();
    }

    void onDisplayConfigurationChanged() {
        mCachedRefreshDisplayId = -1;
        mCachedRefreshModeId = -1;
        mCachedDisplayFrameIntervalNanos = 0L;
        mFrameRateController.onDisplayChanged();
    }

    void onVisibilityHidden() {
        discardFlingLayers(false);
        if (mPendingProgrammaticJumpVote) {
            clearPendingProgrammaticJumpVote();
            if (mHost.mAdapterViewInitializer != null
                    && !mHost.mTouchCoordinator.isPointerDown()
                    && mHost.currentScrollState() == ScrollState.idle) {
                mFrameRateController.onIdle();
            }
        }
    }

    void onPassiveChanged(final boolean passive) {
        cancelScrollAccessibilityEvent();
        clearPendingProgrammaticJumpVote();
        mWasMovingForWorkloadHint = false;
        mFrameRateController.onIdle();
        if (passive) {
            discardFlingLayers(false);
        }
    }

    void onAdapterSwapped() {
        discardFlingLayers(true);
        cancelScrollAccessibilityEvent();
        clearScrollItems();
        mWasMovingForWorkloadHint = false;
        clearPendingProgrammaticJumpVote();
        mFrameRateController.onIdle();
    }

    void onDataSetChanged() {
        clearScrollItems();
        discardFlingLayers(true);
        cancelScrollAccessibilityEvent();
    }

    void onItemsUpdatedStructureChanged(final AdapterUpdate update) {
        if (mLastSettledItem != AdapterView.INVALID_POSITION) {
            mLastSettledItem = update.mapPosition(mLastSettledItem);
        }
        mHasScrollLayout = false;
    }

    void syncAfterRetainedWindow() {
        final ScrollState state = mHost.currentScrollState();
        commitScrollItems(state);
        if (mHapticDetentController != null && !mHost.mPassive && mHasScrollLayout) {
            mLastHapticSnapItem = mHost.sceneLayout().mMetrics.currentScrollItem();
        }
        if (mHost.mPrefetchCoordinator.hasSubscribers()
                || mHost.mPrefetchCoordinator.effectivePrefetchCount() > 0) {
            mHost.mPrefetchCoordinator.refreshWorkingRangeNow(mThermalGovernor.tier());
        }
    }

    void setFlingLayerCachingEnabled(final boolean enabled) {
        if (mFlingLayerCachingEnabled == enabled) {
            return;
        }
        mFlingLayerCachingEnabled = enabled;
        if (!enabled) {
            if (mFlingLayerCache != null) {
                final boolean discarded = mFlingLayerCache.deactivateAndDiscard(true);
                mFlingLayerCache.detach();
                mFlingLayerCache = null;
                if (discarded) {
                    mHost.invalidate();
                }
            }
            return;
        }
        if (mHost.isAttachedToWindow()) {
            ensureFlingLayerCacheAttached();
        }
    }

    void onChildAttachedForFlingCache(final View child) {
        if (mFlingLayerCache != null) {
            mFlingLayerCache.onChildAttached(child);
        }
    }

    void removeChildFromFlingCache(final View view) {
        if (mFlingLayerCache != null && mFlingLayerCache.removeChild(view)) {
            if (mPipeline.isInLayoutFrame()) {
                mHost.mChildrenChanged = true;
            } else {
                mHost.invalidate();
            }
        }
    }

    void discardFlingLayers(final boolean clearSlots) {
        if (mFlingLayerCache == null) {
            return;
        }
        final boolean discarded = mFlingLayerCache.deactivateAndDiscard(clearSlots);
        if (discarded) {
            if (mPipeline.isInLayoutFrame()) {
                mHost.mChildrenChanged = true;
            } else {
                mHost.invalidate();
            }
        }
    }

    void updateFlingLayerCacheMotionState(
            final AdapterAnimator.State state,
            final float velocityPxPerSec,
            final ThermalGovernor.Tier thermalTier) {
        if (mFlingLayerCache == null) return;
        final boolean inactive =
                !mHost.isEnabled()
                        || mHost.getVisibility() != View.VISIBLE
                        || mHost.getWindowVisibility() != View.VISIBLE
                        || !mHost.isShown();
        final boolean discarded =
                mFlingLayerCache.updateMotionState(
                        inactive ? AdapterAnimator.State.notMoving : state,
                        velocityPxPerSec,
                        mHost.getResources().getDisplayMetrics().density,
                        thermalTier,
                        mHost.edges().isActive(),
                        mHost.mPassive,
                        mHost.getLayerType() == View.LAYER_TYPE_SOFTWARE);
        if (discarded) {
            mHost.mChildrenChanged = true;
        }
    }

    void onFlingStarted(final float launchVelocityPxPerSec) {
        if (mHost.mPassive) {
            return;
        }
        mWasMovingForWorkloadHint = true;
        if (mWorkloadHintSink == null || !Float.isFinite(launchVelocityPxPerSec)) {
            return;
        }
        final float rawDensity = mHost.getResources().getDisplayMetrics().density;
        final float density = rawDensity > 0f && Float.isFinite(rawDensity) ? rawDensity : 1f;
        final float speedDpPerSec = Math.abs(launchVelocityPxPerSec) / density;
        if (speedDpPerSec < FlingLayerCache.ENTER_VELOCITY_DP_PER_SEC) {
            return;
        }
        final long nowNanos = mPipeline.nowFrameTimeNanos();
        maybeNotifyWorkloadIncrease(
                WorkloadHintSink.Reason.FLING_START, mThermalGovernor.update(nowNanos), nowNanos);
    }

    void onDrawFinishedForJumpVote() {
        if (mPendingProgrammaticJumpVote
                && mHost.currentScrollState() == ScrollState.idle
                && !mHost.mTouchCoordinator.isPointerDown()) {
            mPendingProgrammaticJumpVote = false;
            mHost.removeCallbacks(mClearJumpVoteRunnable);
            if (mHost.isAttachedToWindow()) {
                mHost.postOnAnimation(mClearJumpVoteRunnable);
            } else {
                mFrameRateController.onIdle();
            }
        }
    }

    void runClearJumpVote() {
        if (mHost.currentScrollState() == ScrollState.idle
                && !mHost.mTouchCoordinator.isPointerDown()
                && !mPendingProgrammaticJumpVote) {
            mFrameRateController.onIdle();
        }
    }

    void armProgrammaticJumpVote(final boolean emitWorkloadHint) {
        clearPendingProgrammaticJumpVote();
        if (mHost.isAttachedToWindow()
                && mHost.getVisibility() == View.VISIBLE
                && mHost.isShown()) {
            mPendingProgrammaticJumpVote = true;
            final long nowNanos = mPipeline.nowFrameTimeNanos();
            final ThermalGovernor.Tier thermalTier = mThermalGovernor.update(nowNanos);
            mFrameRateController.onProgrammaticJump(thermalTier);
            if (emitWorkloadHint) {
                maybeNotifyWorkloadIncrease(
                        WorkloadHintSink.Reason.PROGRAMMATIC_JUMP, thermalTier, nowNanos);
            }
        } else if (!mHost.mTouchCoordinator.isPointerDown()
                && mHost.currentScrollState() == ScrollState.idle) {
            mFrameRateController.onIdle();
        }
    }

    void clearPendingProgrammaticJumpVote() {
        mPendingProgrammaticJumpVote = false;
        mHost.removeCallbacks(mClearJumpVoteRunnable);
    }

    void recordMotionEndedForWorkloadHint(final long nowNanos) {
        mWasMovingForWorkloadHint = false;
        mHasLastMotionEnd = true;
        mLastMotionEndNanos = nowNanos;
    }

    boolean hasSatisfiedPostIdleRest(final long nowNanos) {
        if (!mHasLastMotionEnd) {
            return true;
        }
        return (nowNanos - mLastMotionEndNanos) >= POST_IDLE_REST_NANOS;
    }

    void maybeNotifyWorkloadIncrease(
            final WorkloadHintSink.Reason reason,
            final ThermalGovernor.Tier thermalTier,
            final long nowNanos) {
        if (!canDispatchWorkloadHint(thermalTier, nowNanos)) {
            return;
        }
        final WorkloadHintSink sink = mWorkloadHintSink;
        mHasLastWorkloadHint = true;
        mLastWorkloadHintNanos = nowNanos;
        sink.notifyWorkloadIncrease(true, mGpuWorkloadHintsEnabled, reason);
    }

    void addOnViewportChangedListener(final OnViewportChangedListener listener) {
        if (listener == null) return;
        if (mViewportObservers == null) {
            mViewportObservers = new ViewportObservers(mViewportSource);
        }
        mViewportObservers.add(mHost, listener);
    }

    void removeOnViewportChangedListener(final OnViewportChangedListener listener) {
        if (mViewportObservers != null) mViewportObservers.remove(listener);
    }

    void viewportChanged() {
        if (mViewportObservers != null) mViewportObservers.changed(mHost);
    }

    ViewportState getViewportState() {
        if (mHost.mPassive
                || !mHost.isAttachedToWindow()
                || !mHost.isLaidOut()
                || mHost.isLayoutRequested()) {
            return ViewportState.EMPTY;
        }
        final LayoutManager<?> layout = mHost.sceneLayout();
        final int generation = layout.bindingGeneration();
        final int count = mHost.getCount();
        if (generation != layout.bindingGeneration()) return ViewportState.EMPTY;
        final int first =
                count == 0 ? AdapterView.INVALID_POSITION : layout.getFirstVisibleAdapterPosition();
        final int last =
                count == 0 ? AdapterView.INVALID_POSITION : layout.getLastVisibleAdapterPosition();
        final View leading = first < 0 ? null : layout.getViewForPosition(first);
        final boolean vertical = layout.isVerticalScroll();
        final int edge;
        if (leading == null) edge = 0;
        else if (vertical) edge = leading.getTop() - mHost.getPaddingTop();
        else edge = leading.getLeft() - mHost.getPaddingLeft();
        final long offset =
                count == 0 ? AbstractAdapterView.UNKNOWN_SCROLL_OFFSET : layout.exactScrollOffset();
        final int width =
                Math.max(0, mHost.getWidth() - mHost.getPaddingLeft() - mHost.getPaddingRight());
        final int height =
                Math.max(0, mHost.getHeight() - mHost.getPaddingTop() - mHost.getPaddingBottom());
        final ScrollState motion =
                ScrollState.from(mHost.mAdapterViewInitializer.getChildTouchListener().getState());
        if (mHost.isLayoutRequested() || generation != layout.bindingGeneration()) {
            return ViewportState.EMPTY;
        }
        mViewportState =
                ViewportState.capture(
                        mViewportState,
                        first,
                        last,
                        edge,
                        count,
                        width,
                        height,
                        offset,
                        vertical,
                        motion);
        return mViewportState;
    }

    ScrollItemState getScrollItemState() {
        if (!mHasScrollLayout || mHost.mPassive) return ScrollItemState.EMPTY;
        final LayoutManager<?> layout = mHost.sceneLayout();
        final int current = layout.mMetrics.currentScrollItem();
        if (current == AdapterView.INVALID_POSITION) return ScrollItemState.EMPTY;
        final AdapterAnimator animator = mHost.mAdapterViewInitializer.getChildTouchListener();
        final int target = animator.itemTarget(current);
        final ScrollState motion = ScrollState.from(animator.getState());
        if (!mItemState.matches(current, target, mLastSettledItem, motion)) {
            mItemState = new ScrollItemState(current, target, mLastSettledItem, motion);
        }
        return mItemState;
    }

    void commitScrollItems(final ScrollState state) {
        viewportChanged();
        mHasScrollLayout = !mHost.mPassive && mHost.getChildCount() != 0;
        if (state == ScrollState.idle) {
            mLastSettledItem =
                    mHasScrollLayout
                            ? mHost.sceneLayout().mMetrics.currentScrollItem()
                            : AdapterView.INVALID_POSITION;
        }
    }

    void clearScrollItems() {
        viewportChanged();
        mLastSettledItem = AdapterView.INVALID_POSITION;
        mHasScrollLayout = false;
        mLastHapticSnapItem = AdapterView.INVALID_POSITION;
        mLastHapticScrollNanos = 0L;
    }

    void maybeEmitSnapCrossingHaptic(final int displacement, final ScrollState state) {
        final HapticDetentController controller = mHapticDetentController;
        if (controller == null || mHost.mPassive || !mHasScrollLayout) {
            return;
        }
        final int current = mHost.sceneLayout().mMetrics.currentScrollItem();
        if (current == AdapterView.INVALID_POSITION) {
            mLastHapticSnapItem = AdapterView.INVALID_POSITION;
            mLastHapticScrollNanos = 0L;
            return;
        }
        if (state == ScrollState.idle && displacement == 0) {
            mLastHapticSnapItem = current;
            mLastHapticScrollNanos = 0L;
            return;
        }
        final long nowNanos = mPipeline.nowFrameTimeNanos();
        if (mLastHapticSnapItem == AdapterView.INVALID_POSITION) {
            mLastHapticSnapItem = current;
            mLastHapticScrollNanos = state == ScrollState.idle ? 0L : nowNanos;
            return;
        }
        if (current != mLastHapticSnapItem) {
            float velocityPxPerSec = 0f;
            if (displacement != 0) {
                final long dtNanos;
                if (mLastHapticScrollNanos != 0L && nowNanos > mLastHapticScrollNanos) {
                    dtNanos = nowNanos - mLastHapticScrollNanos;
                } else {
                    dtNanos = displayFrameIntervalNanos();
                }
                if (dtNanos > 0L) {
                    velocityPxPerSec =
                            (float) (Math.abs((double) displacement) * 1_000_000_000.0 / dtNanos);
                }
            }
            controller.trigger(mHost, HapticDetentType.SNAP_TICK, velocityPxPerSec);
            mLastHapticSnapItem = current;
        }
        mLastHapticScrollNanos = (state == ScrollState.idle && displacement == 0) ? 0L : nowNanos;
    }

    void dispatchPendingScrollAccessibilityEvent() {
        mScrollAccessibilityEventPending = false;
        if (mHost.mPassive || !mHost.shouldDispatchScrollAccessibilityEvent()) {
            return;
        }
        mLastScrollAccessibilityEventTime = SystemClock.uptimeMillis();
        mHost.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SCROLLED);
    }

    void scheduleScrollAccessibilityEvent(final int applied) {
        if (mHost.mPassive || !mHost.shouldDispatchScrollAccessibilityEvent()) {
            if (mScrollAccessibilityEventPending) {
                mHost.removeCallbacks(mScrollA11yRunnable);
                mScrollAccessibilityEventPending = false;
            }
            return;
        }
        if (applied == 0) {
            return;
        }
        final long now = SystemClock.uptimeMillis();
        final long elapsed = now - mLastScrollAccessibilityEventTime;
        if (mLastScrollAccessibilityEventTime == NO_SCROLL_ACCESSIBILITY_EVENT
                || elapsed >= SCROLL_ACCESSIBILITY_EVENT_INTERVAL_MS
                || elapsed < 0L) {
            mHost.removeCallbacks(mScrollA11yRunnable);
            mScrollAccessibilityEventPending = false;
            mLastScrollAccessibilityEventTime = now;
            mHost.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SCROLLED);
        } else if (!mScrollAccessibilityEventPending) {
            mScrollAccessibilityEventPending = true;
            mHost.postDelayed(
                    mScrollA11yRunnable, SCROLL_ACCESSIBILITY_EVENT_INTERVAL_MS - elapsed);
        }
    }

    void flushScrollAccessibilityEventIfPending() {
        if (mScrollAccessibilityEventPending) {
            flushScrollAccessibilityEvent();
        }
    }

    void flushScrollAccessibilityEvent() {
        mHost.removeCallbacks(mScrollA11yRunnable);
        mScrollAccessibilityEventPending = false;
        if (mHost.mPassive || !mHost.shouldDispatchScrollAccessibilityEvent()) {
            return;
        }
        mLastScrollAccessibilityEventTime = SystemClock.uptimeMillis();
        mHost.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SCROLLED);
    }

    void cancelScrollAccessibilityEvent() {
        mHost.removeCallbacks(mScrollA11yRunnable);
        mScrollAccessibilityEventPending = false;
        mLastScrollAccessibilityEventTime = NO_SCROLL_ACCESSIBILITY_EVENT;
    }

    long displayFrameIntervalNanos() {
        final Display display = mHost.getDisplay();
        if (display == null) {
            mCachedRefreshDisplayId = -1;
            mCachedRefreshModeId = -1;
            mCachedDisplayFrameIntervalNanos = 0L;
            return 16_666_667L;
        }
        final int displayId = display.getDisplayId();
        final int modeId = FrameRateController.displayModeId(display);
        if (mCachedRefreshDisplayId == displayId
                && mCachedRefreshModeId == modeId
                && mCachedDisplayFrameIntervalNanos > 0L) {
            return mCachedDisplayFrameIntervalNanos;
        }
        final float rate = display.getRefreshRate();
        final long interval =
                rate > 0f && !Float.isNaN(rate) && !Float.isInfinite(rate)
                        ? (long) (1_000_000_000.0 / (double) rate)
                        : 16_666_667L;
        mCachedRefreshDisplayId = displayId;
        mCachedRefreshModeId = modeId;
        mCachedDisplayFrameIntervalNanos = interval;
        return interval;
    }

    private void ensureFlingLayerCacheAttached() {
        if (!mFlingLayerCachingEnabled) {
            return;
        }
        if (mFlingLayerCache == null) {
            mFlingLayerCache =
                    new FlingLayerCache(
                            mHost.getContext(), FlingLayerCache.defaultLayerFactory(), mFlingHost);
        }
        mFlingLayerCache.attach();
        if (!mFlingLayerCache.isSupported()) {
            return;
        }
        final int count = mHost.getChildCount();
        for (int index = 0; index < count; index++) {
            mFlingLayerCache.onChildAttached(mHost.getChildAt(index));
        }
    }

    private void detachFlingLayerCache() {
        if (mFlingLayerCache == null) {
            return;
        }
        mFlingLayerCache.deactivateAndDiscard(true);
        mFlingLayerCache.detach();
        mFlingLayerCache = null;
    }

    private boolean canDispatchWorkloadHint(
            final ThermalGovernor.Tier thermalTier, final long nowNanos) {
        if (mWorkloadHintSink == null
                || mHost.mPassive
                || !mHost.isAttachedToWindow()
                || mHost.getVisibility() != View.VISIBLE
                || mHost.getWindowVisibility() != View.VISIBLE
                || !mHost.isShown()
                || !mHost.isEnabled()
                || mHost.getCount() == 0
                || thermalTier == ThermalGovernor.Tier.SEVERE) {
            return false;
        }
        if (mHasLastWorkloadHint) {
            final long elapsed = nowNanos - mLastWorkloadHintNanos;
            if (elapsed < WORKLOAD_HINT_COOLDOWN_NANOS) {
                return false;
            }
        }
        return true;
    }
}
