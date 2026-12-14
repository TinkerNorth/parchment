// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSnapHelper;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;
import java.util.LinkedHashMap;
import java.util.Map;

final class MotionWorkloads {
    private static final int DRAG_LEG_STEPS = 16;
    private static final int DRAG_STEP_PX = 6;
    private static final int EDGE_PULL_STEPS = 12;
    private static final int EDGE_PULL_STEP_PX = 8;
    private static final int PAGE_COUNT = 48;
    private static final int PAGE_DRAG_STEPS = 12;
    private static final int PAGE_DRAG_STEP_PX = 12;
    private static final int HOLD_FRAMES = 17;
    private static final int SETTLE_QUIET_FRAMES = 6;
    private static final int MAX_SETTLE_FRAMES = 140;
    private static final int WARMUP_STEP_CAP_PX = 32;
    private static final float LTR_DRAG_START_X = 360f;
    private static final float RTL_DRAG_START_X = 120f;
    private static final float PAGE_FORWARD_START_X = 220f;
    private static final float PAGE_BACKWARD_START_X = 20f;
    private static final float FLING_DOWN_X = 200f;
    private static final float FLING_MOVE_X = 120f;
    private static final float CENTER_Y = SuiteFixtures.VIEWPORT_HEIGHT_PX / 2f;
    private static final long FLING_MOVE_OFFSET_MS = 10L;

    private MotionWorkloads() {}

    static SuiteSession createDragReversal(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        return new DragReversalSession(context, container, config, counters);
    }

    static SuiteSession createFlingSnap(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        return new FlingSnapSession(context, container, config, counters);
    }

    static SuiteSession createEdgeStretch(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        return new EdgeStretchSession(context, container, config, counters);
    }

    static SuiteSession createPagedRelease(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        return new PagedReleaseSession(context, container, config, counters);
    }

    private static ViewGroup mountHorizontalHost(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters,
            final int parchmentLayoutRes,
            final int itemCount,
            final int itemWidthPx,
            final int viewportWidthPx,
            final SnapMode snapMode,
            final EdgeStretchTracker edgeTracker,
            final Map<String, Object> capabilities) {
        container.removeAllViews();
        final ViewGroup host =
                config.mEngine == ReleaseSuiteConfig.Engine.PARCHMENT
                        ? mountParchmentHorizontalHost(
                                context,
                                container,
                                config,
                                counters,
                                parchmentLayoutRes,
                                itemCount,
                                itemWidthPx,
                                edgeTracker,
                                capabilities)
                        : mountRecyclerHorizontalHost(
                                context,
                                config,
                                counters,
                                itemCount,
                                itemWidthPx,
                                snapMode,
                                edgeTracker,
                                capabilities);
        final FrameLayout.LayoutParams params =
                new FrameLayout.LayoutParams(viewportWidthPx, SuiteFixtures.VIEWPORT_HEIGHT_PX);
        container.addView(host, params);
        SuiteFixtures.measureAndLayout(
                container, viewportWidthPx, SuiteFixtures.VIEWPORT_HEIGHT_PX);
        return host;
    }

    private static ViewGroup mountParchmentHorizontalHost(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters,
            final int layoutRes,
            final int itemCount,
            final int itemWidthPx,
            final EdgeStretchTracker edgeTracker,
            final Map<String, Object> capabilities) {
        final TrackedViews.TrackedListView list =
                SuiteFixtures.inflateTrackedList(context, container, layoutRes);
        list.setCounters(counters);
        BenchmarkAdapter.configure(list, config.mCacheSize, config.mPrefetchCount);
        if (edgeTracker != null) {
            ReleaseSuiteCompat.installEdgeTracker(list, edgeTracker);
        }
        final boolean rtl = config.mDirection == ReleaseSuiteConfig.Direction.RTL;
        if (rtl) {
            SuiteFixtures.applyLayoutDirection(list, config.mDirection);
            final boolean rtlEnabled = ReleaseSuiteCompat.enableLogicalDirection(list);
            capabilities.put("logicalRtlSupported", rtlEnabled);
        }
        final SuiteFixtures.FixedCardAdapter adapter =
                new SuiteFixtures.FixedCardAdapter(
                        itemCount,
                        itemWidthPx,
                        SuiteFixtures.CARD_HEIGHT_PX,
                        config.mContentProfile,
                        counters,
                        false);
        list.setAdapter(adapter);
        return list;
    }

    private static ViewGroup mountRecyclerHorizontalHost(
            final Context context,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters,
            final int itemCount,
            final int itemWidthPx,
            final SnapMode snapMode,
            final EdgeStretchTracker edgeTracker,
            final Map<String, Object> capabilities) {
        final TrackedViews.TrackedRecyclerView recycler =
                new TrackedViews.TrackedRecyclerView(context);
        recycler.setCounters(counters);
        final LinearLayoutManager layoutManager =
                new LinearLayoutManager(context, RecyclerView.HORIZONTAL, false);
        layoutManager.setItemPrefetchEnabled(config.mPrefetchCount > 0);
        recycler.setLayoutManager(layoutManager);
        recycler.setItemViewCacheSize(config.mCacheSize);
        recycler.setItemAnimator(null);
        if (edgeTracker != null) {
            recycler.setEdgeEffectFactory(new EdgeStretchTracker.RecyclerEdgeFactory(edgeTracker));
        }
        final boolean rtl = config.mDirection == ReleaseSuiteConfig.Direction.RTL;
        if (snapMode == SnapMode.START) {
            new StartEdgeSnapHelper(rtl).attachToRecyclerView(recycler);
        } else if (snapMode == SnapMode.PAGER) {
            new PagerSnapHelper().attachToRecyclerView(recycler);
        }
        if (rtl) {
            SuiteFixtures.applyLayoutDirection(recycler, config.mDirection);
            capabilities.put("logicalRtlSupported", true);
        }
        final SuiteFixtures.FixedCardRecyclerAdapter adapter =
                new SuiteFixtures.FixedCardRecyclerAdapter(
                        itemCount,
                        itemWidthPx,
                        SuiteFixtures.CARD_HEIGHT_PX,
                        config.mContentProfile,
                        counters);
        recycler.setAdapter(adapter);
        return recycler;
    }

    private static void triggerHorizontalFling(
            final ViewGroup host,
            final ReleaseSuiteConfig.Engine engine,
            final int velocity,
            final boolean rtl) {
        if (engine == ReleaseSuiteConfig.Engine.PARCHMENT) {
            triggerParchmentFling((TrackedViews.TrackedListView) host, velocity, rtl);
        } else {
            triggerRecyclerFling((TrackedViews.TrackedRecyclerView) host, velocity, rtl);
        }
    }

    private static void triggerParchmentFling(
            final TrackedViews.TrackedListView list, final int velocity, final boolean rtl) {
        final long now = SuiteFixtures.uptimeMillis();
        final MotionEvent down =
                MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, FLING_DOWN_X, CENTER_Y, 0);
        final MotionEvent move =
                MotionEvent.obtain(
                        now,
                        now + FLING_MOVE_OFFSET_MS,
                        MotionEvent.ACTION_MOVE,
                        FLING_MOVE_X,
                        CENTER_Y,
                        0);
        try {
            final float flingVelocityX = rtl ? velocity : -velocity;
            list.mController.onDown(down);
            list.mController.onFling(down, move, flingVelocityX, 0f);
            list.mController.onUp();
        } finally {
            down.recycle();
            move.recycle();
        }
    }

    private static void triggerRecyclerFling(
            final TrackedViews.TrackedRecyclerView recycler,
            final int velocity,
            final boolean rtl) {
        final int recyclerVelocityX = rtl ? -velocity : velocity;
        recycler.fling(recyclerVelocityX, 0);
    }

    private enum SnapMode {
        NONE,
        START,
        PAGER
    }

    private static final class HorizontalWarmup {
        private static final int WARMUP_FRAMES = 6;
        private final ViewGroup mHost;
        private final ReleaseSuiteConfig.Engine mEngine;
        private final boolean mRtl;
        private final int mStepPx;
        private final SuiteFixtures.ControllerDrag mParchmentDrag;
        private int mFrame;
        private boolean mFinished;

        HorizontalWarmup(
                final ViewGroup host,
                final ReleaseSuiteConfig.Engine engine,
                final boolean rtl,
                final int itemWidthPx,
                final boolean enabled) {
            mHost = host;
            mEngine = engine;
            mRtl = rtl;
            mStepPx = Math.min(WARMUP_STEP_CAP_PX, itemWidthPx / 2);
            mParchmentDrag =
                    engine == ReleaseSuiteConfig.Engine.PARCHMENT
                            ? new SuiteFixtures.ControllerDrag(
                                    ((TrackedViews.TrackedListView) host).mController, false)
                            : null;
            mFinished = !enabled;
        }

        boolean isFinished() {
            return mFinished;
        }

        void step() {
            if (mFinished) {
                return;
            }
            final int signedStep = mRtl ? -mStepPx : mStepPx;
            if (mFrame == 0) {
                scrollBy(signedStep);
            } else if (mFrame == 1) {
                scrollBy(-signedStep);
            } else if (mFrame == 2) {
                releaseAndResetToZero();
            }
            mFrame++;
            if (mFrame >= WARMUP_FRAMES) {
                mFinished = true;
            }
        }

        private void scrollBy(final int signedStep) {
            if (mEngine == ReleaseSuiteConfig.Engine.PARCHMENT) {
                mParchmentDrag.scroll(signedStep, 0);
            } else {
                ((TrackedViews.TrackedRecyclerView) mHost).scrollBy(signedStep, 0);
            }
        }

        private void releaseAndResetToZero() {
            if (mEngine == ReleaseSuiteConfig.Engine.PARCHMENT) {
                mParchmentDrag.release();
                ((TrackedViews.TrackedListView) mHost).setSelection(0);
            } else {
                final TrackedViews.TrackedRecyclerView recycler =
                        (TrackedViews.TrackedRecyclerView) mHost;
                final LinearLayoutManager manager =
                        (LinearLayoutManager) recycler.getLayoutManager();
                if (manager != null) {
                    manager.scrollToPositionWithOffset(0, 0);
                }
            }
        }
    }

    private static final class DragReversalSession implements SuiteSession {
        private static final int STAGE_WARMUP = 0;
        private static final int STAGE_DOWN = 1;
        private static final int STAGE_CROSS_SLOP = 2;
        private static final int STAGE_ALIGN_PRIME = 3;
        private static final int STAGE_MOVE = 4;
        private static final int STAGE_HOLD = 5;
        private static final int STAGE_SETTLE = 6;

        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final boolean mRtl;
        private final int mForwardSign;
        private final Map<String, Object> mCapabilities = new LinkedHashMap<>();

        private ViewGroup mHost;
        private HorizontalWarmup mWarmup;
        private int mStage = STAGE_WARMUP;
        private int mSlop;
        private long mDownMs;
        private float mCurrentX;
        private int mInitialOffset;
        private int mBaseOffset;
        private int mPreviousOffset;
        private int mTotalTravel;
        private int mOffsetAtTurn;
        private int mMoveStep;
        private int mHoldStep;
        private int mQuietFrames;
        private int mSettleFrames;
        private long mMeasureStartNs;
        private long mInputDispatchNs;
        private double mInputToVisibleMs;
        private double mTimeToSettleMs;
        private boolean mMeasuring;
        private boolean mSettled;

        DragReversalSession(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters) {
            mContext = context;
            mContainer = container;
            mConfig = config;
            mCounters = counters;
            mRtl = config.mDirection == ReleaseSuiteConfig.Direction.RTL;
            mForwardSign = mRtl ? 1 : -1;
        }

        @Override
        public void prepare() {
            mHost =
                    mountHorizontalHost(
                            mContext,
                            mContainer,
                            mConfig,
                            mCounters,
                            R.layout.suite_horizontal_list,
                            SuiteFixtures.DEFAULT_ITEM_COUNT,
                            SuiteFixtures.CARD_WIDTH_PX,
                            SuiteFixtures.VIEWPORT_WIDTH_PX,
                            SnapMode.NONE,
                            null,
                            mCapabilities);
            mSlop = ViewConfiguration.get(mContext).getScaledTouchSlop();
            final boolean warm = mConfig.mRunKind == ReleaseSuiteConfig.RunKind.WARM;
            mWarmup =
                    new HorizontalWarmup(
                            mHost, mConfig.mEngine, mRtl, SuiteFixtures.CARD_WIDTH_PX, warm);
            if (!warm) {
                mStage = STAGE_DOWN;
            }
        }

        @Override
        public boolean isMeasuring() {
            return mMeasuring;
        }

        @Override
        public boolean step(final long frameTimeNanos) {
            if (mStage == STAGE_WARMUP) {
                mWarmup.step();
                if (mWarmup.isFinished()) {
                    mCounters.reset();
                    mStage = STAGE_DOWN;
                }
                return true;
            }
            if (mStage == STAGE_DOWN) {
                beginDrag();
                return true;
            }
            if (mStage == STAGE_CROSS_SLOP) {
                crossTouchSlop();
                return true;
            }
            if (mStage == STAGE_ALIGN_PRIME) {
                alignAfterPrime();
                return true;
            }
            if (mStage == STAGE_MOVE) {
                advanceMoveStep();
                return true;
            }
            if (mStage == STAGE_HOLD) {
                advanceHoldStep();
                return true;
            }
            return advanceSettleStep();
        }

        private void beginDrag() {
            mMeasuring = true;
            mMeasureStartNs = System.nanoTime();
            mDownMs = SuiteFixtures.uptimeMillis();
            mCurrentX = mRtl ? RTL_DRAG_START_X : LTR_DRAG_START_X;
            mInitialOffset =
                    SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
            SuiteFixtures.dispatchTouch(
                    mHost, mDownMs, mDownMs, MotionEvent.ACTION_DOWN, mCurrentX, CENTER_Y);
            mStage = STAGE_CROSS_SLOP;
        }

        private void crossTouchSlop() {
            mCurrentX += mForwardSign * (mSlop + DRAG_STEP_PX);
            mInputDispatchNs = System.nanoTime();
            final long nowMs = SuiteFixtures.uptimeMillis();
            SuiteFixtures.dispatchTouch(
                    mHost, mDownMs, nowMs, MotionEvent.ACTION_MOVE, mCurrentX, CENTER_Y);
            mStage = STAGE_ALIGN_PRIME;
        }

        private void alignAfterPrime() {
            mInputToVisibleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mInputDispatchNs);
            final int primedOffset =
                    SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
            final int primeDelta = primedOffset - mInitialOffset;
            if (primeDelta > 0) {
                mCurrentX -= mForwardSign * primeDelta;
                final long nowMs = SuiteFixtures.uptimeMillis();
                SuiteFixtures.dispatchTouch(
                        mHost, mDownMs, nowMs, MotionEvent.ACTION_MOVE, mCurrentX, CENTER_Y);
            }
            mStage = STAGE_MOVE;
        }

        private void advanceMoveStep() {
            final int currentBefore =
                    SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
            if (mMoveStep == 0) {
                mBaseOffset = currentBefore;
                mPreviousOffset = currentBefore;
            } else {
                mTotalTravel += Math.abs(currentBefore - mPreviousOffset);
                mPreviousOffset = currentBefore;
                if (mMoveStep == DRAG_LEG_STEPS) {
                    mOffsetAtTurn = currentBefore;
                }
            }
            final int totalMoves = DRAG_LEG_STEPS * 2;
            if (mMoveStep < totalMoves) {
                final int directionSign = mMoveStep < DRAG_LEG_STEPS ? mForwardSign : -mForwardSign;
                mCurrentX += directionSign * DRAG_STEP_PX;
                final long nowMs = SuiteFixtures.uptimeMillis();
                SuiteFixtures.dispatchTouch(
                        mHost, mDownMs, nowMs, MotionEvent.ACTION_MOVE, mCurrentX, CENTER_Y);
                mMoveStep++;
                return;
            }
            mStage = STAGE_HOLD;
        }

        private void advanceHoldStep() {
            final long nowMs = SuiteFixtures.uptimeMillis();
            if (mHoldStep < HOLD_FRAMES) {
                SuiteFixtures.dispatchTouch(
                        mHost, mDownMs, nowMs, MotionEvent.ACTION_MOVE, mCurrentX, CENTER_Y);
                mHoldStep++;
                return;
            }
            SuiteFixtures.dispatchTouch(
                    mHost, mDownMs, nowMs, MotionEvent.ACTION_UP, mCurrentX, CENTER_Y);
            mStage = STAGE_SETTLE;
        }

        private boolean advanceSettleStep() {
            final int currentOffset =
                    SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
            final int delta = currentOffset - mPreviousOffset;
            mTotalTravel += Math.abs(delta);
            mPreviousOffset = currentOffset;
            if (delta == 0) {
                mQuietFrames++;
            } else {
                mQuietFrames = 0;
            }
            mSettleFrames++;
            if (mQuietFrames >= SETTLE_QUIET_FRAMES || mSettleFrames >= MAX_SETTLE_FRAMES) {
                mSettled = mQuietFrames >= SETTLE_QUIET_FRAMES;
                mTimeToSettleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mMeasureStartNs);
                return false;
            }
            return true;
        }

        @Override
        public SuiteFixtures.WorkloadOutcome finish() {
            final int endOffset =
                    SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
            final int expectedLeg = DRAG_LEG_STEPS * DRAG_STEP_PX;
            final boolean motionMatched =
                    mOffsetAtTurn == mBaseOffset + expectedLeg
                            && endOffset == mBaseOffset
                            && mTotalTravel == expectedLeg * 2;
            final boolean geometryValid =
                    SuiteFixtures.verifyHorizontalListGeometry(
                            mHost,
                            SuiteFixtures.CARD_WIDTH_PX,
                            SuiteFixtures.CARD_HEIGHT_PX,
                            SuiteFixtures.DEFAULT_ITEM_COUNT,
                            mRtl);
            final boolean geometryOk = motionMatched && geometryValid;
            final boolean focusOk = SuiteFixtures.verifyFocusParity(mHost);
            final boolean accessibilityOk =
                    SuiteFixtures.verifyAccessibilityParity(mHost, mConfig.mFontScale, false);
            return new SuiteFixtures.WorkloadOutcome(
                    mTotalTravel,
                    mInputToVisibleMs,
                    mTimeToSettleMs,
                    geometryOk,
                    focusOk,
                    accessibilityOk,
                    mSettled,
                    mCapabilities);
        }
    }

    private static final class FlingSnapSession implements SuiteSession {
        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final boolean mRtl;
        private final Map<String, Object> mCapabilities = new LinkedHashMap<>();

        private ViewGroup mHost;
        private HorizontalWarmup mWarmup;
        private int mVelocity;
        private int mPreviousOffset;
        private int mTotalTravel;
        private int mQuietFrames;
        private int mElapsedFrames;
        private long mMeasureStartNs;
        private long mFirstMoveNs;
        private double mTimeToSettleMs;
        private boolean mFlingStarted;
        private boolean mMeasuring;

        FlingSnapSession(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters) {
            mContext = context;
            mContainer = container;
            mConfig = config;
            mCounters = counters;
            mRtl = config.mDirection == ReleaseSuiteConfig.Direction.RTL;
        }

        @Override
        public void prepare() {
            mHost =
                    mountHorizontalHost(
                            mContext,
                            mContainer,
                            mConfig,
                            mCounters,
                            R.layout.suite_horizontal_snap_list,
                            SuiteFixtures.DEFAULT_ITEM_COUNT,
                            SuiteFixtures.CARD_WIDTH_PX,
                            SuiteFixtures.VIEWPORT_WIDTH_PX,
                            SnapMode.START,
                            null,
                            mCapabilities);
            mVelocity = SuiteFixtures.matchedFlingVelocity(mContext);
            final boolean warm = mConfig.mRunKind == ReleaseSuiteConfig.RunKind.WARM;
            mWarmup =
                    new HorizontalWarmup(
                            mHost, mConfig.mEngine, mRtl, SuiteFixtures.CARD_WIDTH_PX, warm);
        }

        @Override
        public boolean isMeasuring() {
            return mMeasuring;
        }

        @Override
        public boolean step(final long frameTimeNanos) {
            if (!mWarmup.isFinished()) {
                mWarmup.step();
                if (mWarmup.isFinished()) {
                    mCounters.reset();
                }
                return true;
            }
            if (!mFlingStarted) {
                mMeasuring = true;
                mMeasureStartNs = System.nanoTime();
                mPreviousOffset =
                        SuiteFixtures.horizontalLogicalOffset(
                                mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
                triggerHorizontalFling(mHost, mConfig.mEngine, mVelocity, mRtl);
                mFlingStarted = true;
                return true;
            }
            final int currentOffset =
                    SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
            final int delta = currentOffset - mPreviousOffset;
            if (delta != 0) {
                if (mFirstMoveNs == 0L) {
                    mFirstMoveNs = System.nanoTime();
                }
                mTotalTravel += Math.abs(delta);
                mQuietFrames = 0;
            } else {
                mQuietFrames++;
            }
            mPreviousOffset = currentOffset;
            mElapsedFrames++;
            final boolean doneQuiet = mQuietFrames >= SETTLE_QUIET_FRAMES && mTotalTravel > 0;
            if (doneQuiet || mElapsedFrames >= MAX_SETTLE_FRAMES) {
                mTimeToSettleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mMeasureStartNs);
                return false;
            }
            return true;
        }

        @Override
        public SuiteFixtures.WorkloadOutcome finish() {
            final int endOffset =
                    SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
            final boolean snappedOnBoundary = endOffset % SuiteFixtures.CARD_WIDTH_PX == 0;
            final boolean settled = mQuietFrames >= SETTLE_QUIET_FRAMES && snappedOnBoundary;
            final boolean geometryValid =
                    SuiteFixtures.verifyHorizontalListGeometry(
                            mHost,
                            SuiteFixtures.CARD_WIDTH_PX,
                            SuiteFixtures.CARD_HEIGHT_PX,
                            SuiteFixtures.DEFAULT_ITEM_COUNT,
                            mRtl);
            final boolean geometryOk =
                    mTotalTravel >= SuiteFixtures.CARD_WIDTH_PX
                            && snappedOnBoundary
                            && geometryValid;
            final boolean focusOk = SuiteFixtures.verifyFocusParity(mHost);
            final boolean accessibilityOk =
                    SuiteFixtures.verifyAccessibilityParity(mHost, mConfig.mFontScale, false);
            final double inputToVisibleMs =
                    mFirstMoveNs == 0L
                            ? 0.0
                            : BenchmarkTelemetry.nanosToMs(mFirstMoveNs - mMeasureStartNs);
            mCapabilities.put("flingVelocityPxPerSec", mVelocity);
            mCapabilities.put("settledOffsetPx", endOffset);
            return new SuiteFixtures.WorkloadOutcome(
                    mTotalTravel,
                    inputToVisibleMs,
                    mTimeToSettleMs,
                    geometryOk,
                    focusOk,
                    accessibilityOk,
                    settled,
                    mCapabilities);
        }
    }

    private static final class EdgeStretchSession implements SuiteSession {
        private static final int STAGE_WARMUP = 0;
        private static final int STAGE_DOWN = 1;
        private static final int STAGE_CROSS_SLOP = 2;
        private static final int STAGE_PULL = 3;
        private static final int STAGE_SETTLE = 4;

        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final boolean mRtl;
        private final int mOutwardSign;
        private final EdgeStretchTracker mTracker = new EdgeStretchTracker();
        private final Map<String, Object> mCapabilities = new LinkedHashMap<>();

        private ViewGroup mHost;
        private HorizontalWarmup mWarmup;
        private int mStage = STAGE_WARMUP;
        private int mSlop;
        private long mDownMs;
        private float mCurrentX;
        private int mPullStep;
        private int mQuietFrames;
        private int mPreviousOffset;
        private long mMeasureStartNs;
        private long mPullStartNs;
        private double mInputToVisibleMs;
        private double mTimeToSettleMs;
        private boolean mMeasuring;
        private boolean mSettled;

        EdgeStretchSession(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters) {
            mContext = context;
            mContainer = container;
            mConfig = config;
            mCounters = counters;
            mRtl = config.mDirection == ReleaseSuiteConfig.Direction.RTL;
            mOutwardSign = mRtl ? -1 : 1;
        }

        @Override
        public void prepare() {
            mHost =
                    mountHorizontalHost(
                            mContext,
                            mContainer,
                            mConfig,
                            mCounters,
                            R.layout.suite_horizontal_list,
                            SuiteFixtures.DEFAULT_ITEM_COUNT,
                            SuiteFixtures.CARD_WIDTH_PX,
                            SuiteFixtures.VIEWPORT_WIDTH_PX,
                            SnapMode.NONE,
                            mTracker,
                            mCapabilities);
            mHost.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
            mSlop = ViewConfiguration.get(mContext).getScaledTouchSlop();
            final boolean warm = mConfig.mRunKind == ReleaseSuiteConfig.RunKind.WARM;
            mWarmup =
                    new HorizontalWarmup(
                            mHost, mConfig.mEngine, mRtl, SuiteFixtures.CARD_WIDTH_PX, warm);
            if (!warm) {
                mStage = STAGE_DOWN;
            }
        }

        @Override
        public boolean isMeasuring() {
            return mMeasuring;
        }

        @Override
        public boolean step(final long frameTimeNanos) {
            if (mStage == STAGE_WARMUP) {
                mWarmup.step();
                if (mWarmup.isFinished()) {
                    mCounters.reset();
                    mTracker.resetCounts();
                    mStage = STAGE_DOWN;
                }
                return true;
            }
            if (mStage == STAGE_DOWN) {
                mMeasuring = true;
                mMeasureStartNs = System.nanoTime();
                mDownMs = SuiteFixtures.uptimeMillis();
                mCurrentX = mRtl ? LTR_DRAG_START_X : RTL_DRAG_START_X;
                SuiteFixtures.dispatchTouch(
                        mHost, mDownMs, mDownMs, MotionEvent.ACTION_DOWN, mCurrentX, CENTER_Y);
                mStage = STAGE_CROSS_SLOP;
                return true;
            }
            if (mStage == STAGE_CROSS_SLOP) {
                mCurrentX += mOutwardSign * (mSlop + EDGE_PULL_STEP_PX);
                mPullStartNs = System.nanoTime();
                final long nowMs = SuiteFixtures.uptimeMillis();
                SuiteFixtures.dispatchTouch(
                        mHost, mDownMs, nowMs, MotionEvent.ACTION_MOVE, mCurrentX, CENTER_Y);
                mStage = STAGE_PULL;
                return true;
            }
            if (mStage == STAGE_PULL) {
                if (mPullStep == 0) {
                    mInputToVisibleMs =
                            BenchmarkTelemetry.nanosToMs(System.nanoTime() - mPullStartNs);
                }
                final long nowMs = SuiteFixtures.uptimeMillis();
                if (mPullStep < EDGE_PULL_STEPS) {
                    mCurrentX += mOutwardSign * EDGE_PULL_STEP_PX;
                    SuiteFixtures.dispatchTouch(
                            mHost, mDownMs, nowMs, MotionEvent.ACTION_MOVE, mCurrentX, CENTER_Y);
                    mPullStep++;
                    return true;
                }
                SuiteFixtures.dispatchTouch(
                        mHost, mDownMs, nowMs, MotionEvent.ACTION_UP, mCurrentX, CENTER_Y);
                mPreviousOffset =
                        SuiteFixtures.horizontalLogicalOffset(
                                mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
                mStage = STAGE_SETTLE;
                return true;
            }
            final int currentOffset =
                    SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
            if (currentOffset == mPreviousOffset) {
                mQuietFrames++;
            } else {
                mQuietFrames = 0;
            }
            mPreviousOffset = currentOffset;
            if (mQuietFrames >= SETTLE_QUIET_FRAMES) {
                mSettled = true;
                mTimeToSettleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mMeasureStartNs);
                return false;
            }
            return true;
        }

        @Override
        public SuiteFixtures.WorkloadOutcome finish() {
            final int endOffset =
                    SuiteFixtures.horizontalLogicalOffset(mHost, SuiteFixtures.CARD_WIDTH_PX, mRtl);
            final boolean stretchEngaged =
                    !mTracker.isSupported()
                            || (mTracker.pullCount() > 0
                                    && mTracker.releaseCount() > 0
                                    && mTracker.maxPullDistance() > 0f);
            final boolean geometryValid =
                    SuiteFixtures.verifyHorizontalListGeometry(
                            mHost,
                            SuiteFixtures.CARD_WIDTH_PX,
                            SuiteFixtures.CARD_HEIGHT_PX,
                            SuiteFixtures.DEFAULT_ITEM_COUNT,
                            mRtl);
            final boolean geometryOk = endOffset == 0 && stretchEngaged && geometryValid;
            final boolean focusOk = SuiteFixtures.verifyFocusParity(mHost);
            final boolean accessibilityOk =
                    SuiteFixtures.verifyAccessibilityParity(mHost, mConfig.mFontScale, false);
            mCapabilities.put("edgeStretchSupported", mTracker.isSupported());
            mCapabilities.put("edgePullCount", mTracker.pullCount());
            mCapabilities.put("edgeReleaseCount", mTracker.releaseCount());
            mCapabilities.put("maxEdgePullDistance", (double) mTracker.maxPullDistance());
            return new SuiteFixtures.WorkloadOutcome(
                    0,
                    mInputToVisibleMs,
                    mTimeToSettleMs,
                    geometryOk,
                    focusOk,
                    accessibilityOk,
                    mSettled,
                    mCapabilities);
        }
    }

    private static final class PagedReleaseSession implements SuiteSession {
        private static final int STAGE_WARMUP = 0;
        private static final int STAGE_DOWN = 1;
        private static final int STAGE_CROSS_SLOP = 2;
        private static final int STAGE_DRAG = 3;
        private static final int STAGE_HOLD = 4;
        private static final int STAGE_SETTLE = 5;

        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final boolean mRtl;
        private final int mForwardSign;
        private final Map<String, Object> mCapabilities = new LinkedHashMap<>();

        private ViewGroup mHost;
        private HorizontalWarmup mWarmup;
        private int mStage = STAGE_WARMUP;
        private int mLegIndex;
        private int mSlop;
        private long mDownMs;
        private float mCurrentX;
        private int mDragStep;
        private int mHoldStep;
        private int mQuietFrames;
        private int mSettleFrames;
        private int mPreviousOffset;
        private int mTotalTravel;
        private int mAfterForwardOffset = -1;
        private int mAfterReturnOffset = -1;
        private boolean mForwardSettled;
        private boolean mReturnSettled;
        private long mMeasureStartNs;
        private long mInputDispatchNs;
        private double mInputToVisibleMs;
        private double mTimeToSettleMs;
        private boolean mMeasuring;

        PagedReleaseSession(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters) {
            mContext = context;
            mContainer = container;
            mConfig = config;
            mCounters = counters;
            mRtl = config.mDirection == ReleaseSuiteConfig.Direction.RTL;
            mForwardSign = mRtl ? 1 : -1;
        }

        @Override
        public void prepare() {
            mHost =
                    mountHorizontalHost(
                            mContext,
                            mContainer,
                            mConfig,
                            mCounters,
                            R.layout.suite_horizontal_pager,
                            PAGE_COUNT,
                            SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX,
                            SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX,
                            SnapMode.PAGER,
                            null,
                            mCapabilities);
            mSlop = ViewConfiguration.get(mContext).getScaledTouchSlop();
            final boolean warm = mConfig.mRunKind == ReleaseSuiteConfig.RunKind.WARM;
            mWarmup =
                    new HorizontalWarmup(
                            mHost,
                            mConfig.mEngine,
                            mRtl,
                            SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX,
                            warm);
            if (!warm) {
                mStage = STAGE_DOWN;
            }
        }

        @Override
        public boolean isMeasuring() {
            return mMeasuring;
        }

        @Override
        public boolean step(final long frameTimeNanos) {
            if (mStage == STAGE_WARMUP) {
                mWarmup.step();
                if (mWarmup.isFinished()) {
                    mCounters.reset();
                    mStage = STAGE_DOWN;
                }
                return true;
            }
            final int directionSign = mLegIndex == 0 ? mForwardSign : -mForwardSign;
            if (mStage == STAGE_DOWN) {
                startPageLeg(directionSign);
                return true;
            }
            if (mStage == STAGE_CROSS_SLOP) {
                crossPageSlop(directionSign);
                return true;
            }
            if (mStage == STAGE_DRAG) {
                advancePageDrag(directionSign);
                return true;
            }
            if (mStage == STAGE_HOLD) {
                advancePageHold();
                return true;
            }
            return advancePageSettle();
        }

        private void startPageLeg(final int directionSign) {
            if (!mMeasuring) {
                mMeasuring = true;
                mMeasureStartNs = System.nanoTime();
            }
            mDownMs = SuiteFixtures.uptimeMillis();
            mCurrentX = directionSign < 0 ? PAGE_FORWARD_START_X : PAGE_BACKWARD_START_X;
            mPreviousOffset =
                    SuiteFixtures.horizontalLogicalOffset(
                            mHost, SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX, mRtl);
            mDragStep = 0;
            mHoldStep = 0;
            mQuietFrames = 0;
            mSettleFrames = 0;
            SuiteFixtures.dispatchTouch(
                    mHost, mDownMs, mDownMs, MotionEvent.ACTION_DOWN, mCurrentX, CENTER_Y);
            mStage = STAGE_CROSS_SLOP;
        }

        private void crossPageSlop(final int directionSign) {
            mCurrentX += directionSign * (mSlop + PAGE_DRAG_STEP_PX);
            if (mLegIndex == 0) {
                mInputDispatchNs = System.nanoTime();
            }
            final long nowMs = SuiteFixtures.uptimeMillis();
            SuiteFixtures.dispatchTouch(
                    mHost, mDownMs, nowMs, MotionEvent.ACTION_MOVE, mCurrentX, CENTER_Y);
            mStage = STAGE_DRAG;
        }

        private void advancePageDrag(final int directionSign) {
            final int currentOffset =
                    SuiteFixtures.horizontalLogicalOffset(
                            mHost, SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX, mRtl);
            if (mLegIndex == 0 && mDragStep == 0) {
                mInputToVisibleMs =
                        BenchmarkTelemetry.nanosToMs(System.nanoTime() - mInputDispatchNs);
            }
            mTotalTravel += Math.abs(currentOffset - mPreviousOffset);
            mPreviousOffset = currentOffset;
            if (mDragStep < PAGE_DRAG_STEPS) {
                mCurrentX += directionSign * PAGE_DRAG_STEP_PX;
                final long nowMs = SuiteFixtures.uptimeMillis();
                SuiteFixtures.dispatchTouch(
                        mHost, mDownMs, nowMs, MotionEvent.ACTION_MOVE, mCurrentX, CENTER_Y);
                mDragStep++;
                return;
            }
            mStage = STAGE_HOLD;
        }

        private void advancePageHold() {
            final long nowMs = SuiteFixtures.uptimeMillis();
            if (mHoldStep < HOLD_FRAMES) {
                SuiteFixtures.dispatchTouch(
                        mHost, mDownMs, nowMs, MotionEvent.ACTION_MOVE, mCurrentX, CENTER_Y);
                mHoldStep++;
                return;
            }
            SuiteFixtures.dispatchTouch(
                    mHost, mDownMs, nowMs, MotionEvent.ACTION_UP, mCurrentX, CENTER_Y);
            mStage = STAGE_SETTLE;
        }

        private boolean advancePageSettle() {
            final int currentOffset =
                    SuiteFixtures.horizontalLogicalOffset(
                            mHost, SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX, mRtl);
            final int delta = currentOffset - mPreviousOffset;
            mTotalTravel += Math.abs(delta);
            mPreviousOffset = currentOffset;
            if (delta == 0) {
                mQuietFrames++;
            } else {
                mQuietFrames = 0;
            }
            mSettleFrames++;
            final boolean legComplete =
                    mQuietFrames >= SETTLE_QUIET_FRAMES || mSettleFrames >= MAX_SETTLE_FRAMES;
            if (!legComplete) {
                return true;
            }
            final boolean onBoundary = currentOffset % SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX == 0;
            final boolean legSettled = mQuietFrames >= SETTLE_QUIET_FRAMES && onBoundary;
            if (mLegIndex == 0) {
                mAfterForwardOffset = currentOffset;
                mForwardSettled = legSettled;
                mLegIndex = 1;
                mStage = STAGE_DOWN;
                return true;
            }
            mAfterReturnOffset = currentOffset;
            mReturnSettled = legSettled;
            mTimeToSettleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mMeasureStartNs);
            return false;
        }

        @Override
        public SuiteFixtures.WorkloadOutcome finish() {
            final boolean settled = mForwardSettled && mReturnSettled;
            final boolean landedPagesCorrectly =
                    mAfterForwardOffset == SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX
                            && mAfterReturnOffset == 0;
            final boolean geometryValid =
                    SuiteFixtures.verifyHorizontalListGeometry(
                            mHost,
                            SuiteFixtures.PAGE_VIEWPORT_WIDTH_PX,
                            SuiteFixtures.CARD_HEIGHT_PX,
                            PAGE_COUNT,
                            mRtl);
            final boolean geometryOk = landedPagesCorrectly && geometryValid;
            final boolean focusOk = SuiteFixtures.verifyFocusParity(mHost);
            final boolean accessibilityOk =
                    SuiteFixtures.verifyAccessibilityParity(mHost, mConfig.mFontScale, false);
            mCapabilities.put("pageAfterForwardOffsetPx", mAfterForwardOffset);
            mCapabilities.put("pageAfterReturnOffsetPx", mAfterReturnOffset);
            return new SuiteFixtures.WorkloadOutcome(
                    mTotalTravel,
                    mInputToVisibleMs,
                    mTimeToSettleMs,
                    geometryOk,
                    focusOk,
                    accessibilityOk,
                    settled,
                    mCapabilities);
        }
    }

    private static final class StartEdgeSnapHelper extends LinearSnapHelper {
        private final boolean mRtl;

        StartEdgeSnapHelper(final boolean rtl) {
            mRtl = rtl;
        }

        private int distanceFromStartEdge(
                final RecyclerView.LayoutManager layoutManager, final View child) {
            if (mRtl) {
                final int startEdge = layoutManager.getWidth() - layoutManager.getPaddingRight();
                return child.getRight() - startEdge;
            }
            return child.getLeft() - layoutManager.getPaddingLeft();
        }

        @Override
        public View findSnapView(final RecyclerView.LayoutManager layoutManager) {
            View nearest = null;
            int bestDistance = Integer.MAX_VALUE;
            for (int index = 0; index < layoutManager.getChildCount(); index++) {
                final View child = layoutManager.getChildAt(index);
                if (child == null) {
                    continue;
                }
                final int distance = Math.abs(distanceFromStartEdge(layoutManager, child));
                if (distance < bestDistance) {
                    bestDistance = distance;
                    nearest = child;
                }
            }
            return nearest;
        }

        @Override
        public int[] calculateDistanceToFinalSnap(
                final RecyclerView.LayoutManager layoutManager, final View targetView) {
            final int delta = distanceFromStartEdge(layoutManager, targetView);
            return new int[] {delta, 0};
        }
    }
}
