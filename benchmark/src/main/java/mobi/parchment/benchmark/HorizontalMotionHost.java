// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSnapHelper;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Map;

final class HorizontalMotionHost {
    static final int HOLD_FRAMES = 17;
    static final int SETTLE_QUIET_FRAMES = 6;
    static final int MAX_SETTLE_FRAMES = 140;
    static final float LTR_DRAG_START_X = 360f;
    static final float RTL_DRAG_START_X = 120f;
    static final float CENTER_Y = SuiteFixtures.VIEWPORT_HEIGHT_PX / 2f;

    private static final int WARMUP_STEP_CAP_PX = 32;
    private static final float FLING_DOWN_X = 200f;
    private static final float FLING_MOVE_X = 120f;
    private static final long FLING_MOVE_OFFSET_MS = 10L;

    private HorizontalMotionHost() {}

    enum SnapMode {
        NONE,
        START,
        PAGER
    }

    static ViewGroup mount(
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
                SuiteHostFixtures.createLinearRecycler(
                        context, counters, RecyclerView.HORIZONTAL, config);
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

    static void triggerHorizontalFling(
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

    static final class HorizontalWarmup {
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
