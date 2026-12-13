// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.LinkedHashMap;
import java.util.Map;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import mobi.parchment.widget.adapterview.ParallaxView;

final class ParallaxWorkloads {
    private static final int ITEM_COUNT = 240;
    private static final int VIEWPORT_WIDTH_PX = 480;
    private static final int PLANE_HEIGHT_PX = 128;
    private static final int FOREGROUND_CARD_WIDTH_PX = 64;
    private static final int BACKGROUND_SCENE_WIDTH_PX = 96;
    private static final int FRONT_TOP_MARGIN_PX = 32;
    private static final int STAGE_HEIGHT_PX = PLANE_HEIGHT_PX + FRONT_TOP_MARGIN_PX;
    private static final int CONTINUOUS_LEG_STEPS = 24;
    private static final int HANDOFF_LEG_STEPS = 32;
    private static final int STEP_PX = 8;
    private static final int WARMUP_DELTA_PX = STEP_PX * 4;
    private static final double SCENE_HANDOFF_FRACTION = 0.5;
    private static final int MIN_BACKGROUND_TRANSITIONS = 2;

    private ParallaxWorkloads() {}

    static SuiteSession createParallaxContinuous(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        return new PairedSession(context, container, config, counters, false, CONTINUOUS_LEG_STEPS);
    }

    static SuiteSession createSceneHandoff(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters) {
        return new PairedSession(context, container, config, counters, true, HANDOFF_LEG_STEPS);
    }

    static int stripBackgroundScrollPx(final int fgOffsetPx) {
        final int fgCenter = fgOffsetPx + (VIEWPORT_WIDTH_PX - FOREGROUND_CARD_WIDTH_PX) / 2;
        final int numerator = fgCenter * BACKGROUND_SCENE_WIDTH_PX + FOREGROUND_CARD_WIDTH_PX / 2;
        final int projected = numerator / FOREGROUND_CARD_WIDTH_PX;
        final int rawBgScroll = projected - (VIEWPORT_WIDTH_PX - BACKGROUND_SCENE_WIDTH_PX) / 2;
        final int maxScroll = ITEM_COUNT * BACKGROUND_SCENE_WIDTH_PX - VIEWPORT_WIDTH_PX;
        return Math.max(0, Math.min(maxScroll, rawBgScroll));
    }

    static int oneSceneOrdinal(final int fgOffsetPx) {
        final int fgCenter =
                fgOffsetPx
                        + (VIEWPORT_WIDTH_PX - FOREGROUND_CARD_WIDTH_PX) / 2
                        + FOREGROUND_CARD_WIDTH_PX / 2;
        final int ordinal = fgCenter / FOREGROUND_CARD_WIDTH_PX;
        return Math.max(0, Math.min(ITEM_COUNT - 1, ordinal));
    }

    private static PairedRig createRig(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters,
            final boolean oneScene) {
        if (config.mEngine == ReleaseSuiteConfig.Engine.PARCHMENT) {
            return createParchmentRig(context, container, config, counters, oneScene);
        }
        return createRecyclerRig(context, container, config, counters, oneScene);
    }

    private static PairedRig createParchmentRig(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters,
            final boolean oneScene) {
        final ParallaxView stage = new ParallaxView(context);
        final ParallaxOptions.Builder optionsBuilder =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.CENTER)
                        .edges(ParallaxOptions.Edges.CONTENT);
        if (oneScene) {
            optionsBuilder
                    .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                    .handoff(SCENE_HANDOFF_FRACTION);
        } else {
            optionsBuilder.presentation(ParallaxOptions.Presentation.STRIP);
        }
        stage.setOptions(optionsBuilder.build());
        stage.setMotionEnabled(true);

        final TrackedViews.TrackedListView background =
                SuiteFixtures.inflateTrackedList(context, stage, R.layout.suite_horizontal_list);
        background.setCounters(counters);
        BenchmarkAdapter.configure(background, config.mCacheSize, config.mPrefetchCount);
        background.setAdapter(
                new SuiteFixtures.FixedCardAdapter(
                        ITEM_COUNT,
                        BACKGROUND_SCENE_WIDTH_PX,
                        PLANE_HEIGHT_PX,
                        config.mContentProfile,
                        counters,
                        false));

        final TrackedViews.TrackedListView foreground =
                SuiteFixtures.inflateTrackedList(context, stage, R.layout.suite_horizontal_list);
        foreground.setCounters(counters);
        BenchmarkAdapter.configure(foreground, config.mCacheSize, config.mPrefetchCount);
        foreground.setAdapter(
                new SuiteFixtures.FixedCardAdapter(
                        ITEM_COUNT,
                        FOREGROUND_CARD_WIDTH_PX,
                        PLANE_HEIGHT_PX,
                        config.mContentProfile,
                        counters,
                        false));

        final FrameLayout.LayoutParams backParams =
                new FrameLayout.LayoutParams(VIEWPORT_WIDTH_PX, PLANE_HEIGHT_PX);
        final FrameLayout.LayoutParams frontParams =
                new FrameLayout.LayoutParams(VIEWPORT_WIDTH_PX, PLANE_HEIGHT_PX);
        frontParams.topMargin = FRONT_TOP_MARGIN_PX;
        stage.addView(background, backParams);
        stage.addView(foreground, frontParams);
        container.addView(stage, new FrameLayout.LayoutParams(VIEWPORT_WIDTH_PX, STAGE_HEIGHT_PX));
        SuiteFixtures.measureAndLayout(container, VIEWPORT_WIDTH_PX, STAGE_HEIGHT_PX);
        return new ParchmentPairedRig(foreground, background);
    }

    private static PairedRig createRecyclerRig(
            final Context context,
            final FrameLayout container,
            final ReleaseSuiteConfig config,
            final SuiteCounters counters,
            final boolean oneScene) {
        final FrameLayout stage = new FrameLayout(context);

        final TrackedViews.TrackedRecyclerView background =
                new TrackedViews.TrackedRecyclerView(context);
        background.setCounters(counters);
        final LinearLayoutManager backLayout =
                new LinearLayoutManager(context, RecyclerView.HORIZONTAL, false);
        backLayout.setItemPrefetchEnabled(config.mPrefetchCount > 0);
        background.setLayoutManager(backLayout);
        background.setItemViewCacheSize(config.mCacheSize);
        background.setItemAnimator(null);
        background.setAdapter(
                new SuiteFixtures.FixedCardRecyclerAdapter(
                        ITEM_COUNT,
                        BACKGROUND_SCENE_WIDTH_PX,
                        PLANE_HEIGHT_PX,
                        config.mContentProfile,
                        counters));

        final TrackedViews.TrackedRecyclerView foreground =
                new TrackedViews.TrackedRecyclerView(context);
        foreground.setCounters(counters);
        final LinearLayoutManager frontLayout =
                new LinearLayoutManager(context, RecyclerView.HORIZONTAL, false);
        frontLayout.setItemPrefetchEnabled(config.mPrefetchCount > 0);
        foreground.setLayoutManager(frontLayout);
        foreground.setItemViewCacheSize(config.mCacheSize);
        foreground.setItemAnimator(null);
        foreground.setAdapter(
                new SuiteFixtures.FixedCardRecyclerAdapter(
                        ITEM_COUNT,
                        FOREGROUND_CARD_WIDTH_PX,
                        PLANE_HEIGHT_PX,
                        config.mContentProfile,
                        counters));

        final FrameLayout.LayoutParams backParams = buildRecyclerBackgroundParams(oneScene);
        final FrameLayout.LayoutParams frontParams =
                new FrameLayout.LayoutParams(VIEWPORT_WIDTH_PX, PLANE_HEIGHT_PX);
        frontParams.topMargin = FRONT_TOP_MARGIN_PX;
        stage.addView(background, backParams);
        stage.addView(foreground, frontParams);
        container.addView(stage, new FrameLayout.LayoutParams(VIEWPORT_WIDTH_PX, STAGE_HEIGHT_PX));
        SuiteFixtures.measureAndLayout(container, VIEWPORT_WIDTH_PX, STAGE_HEIGHT_PX);

        final RecyclerParallaxSync sync =
                new RecyclerParallaxSync(foreground, background, backLayout, oneScene);
        foreground.addOnScrollListener(sync);
        sync.initializeBackground();
        SuiteFixtures.measureAndLayout(container, VIEWPORT_WIDTH_PX, STAGE_HEIGHT_PX);
        return new RecyclerPairedRig(foreground, background);
    }

    private static FrameLayout.LayoutParams buildRecyclerBackgroundParams(final boolean oneScene) {
        if (!oneScene) {
            return new FrameLayout.LayoutParams(VIEWPORT_WIDTH_PX, PLANE_HEIGHT_PX);
        }
        final int centeredMargin = (VIEWPORT_WIDTH_PX - BACKGROUND_SCENE_WIDTH_PX) / 2;
        final FrameLayout.LayoutParams params =
                new FrameLayout.LayoutParams(BACKGROUND_SCENE_WIDTH_PX, PLANE_HEIGHT_PX);
        params.leftMargin = centeredMargin;
        return params;
    }

    private static boolean verifyBackgroundParallax(
            final ViewGroup background,
            final boolean oneScene,
            final int initialOrdinal,
            final int initialLeft,
            final int finalOrdinal,
            final int finalLeft,
            final int maxOrdinal,
            final int transitions) {
        if (finalOrdinal != initialOrdinal || finalLeft != initialLeft) {
            return false;
        }
        if (maxOrdinal <= initialOrdinal || transitions < MIN_BACKGROUND_TRANSITIONS) {
            return false;
        }
        if (oneScene) {
            final int centeredLeft = (VIEWPORT_WIDTH_PX - BACKGROUND_SCENE_WIDTH_PX) / 2;
            return finalLeft == centeredLeft && SuiteFixtures.visibleCards(background).size() == 1;
        }
        return SuiteFixtures.verifyHorizontalListGeometry(
                background, BACKGROUND_SCENE_WIDTH_PX, PLANE_HEIGHT_PX, ITEM_COUNT, false);
    }

    private static final class PairedSession implements SuiteSession {
        private static final int STAGE_WARMUP = 0;
        private static final int STAGE_MEASURE = 1;
        private static final int STAGE_RELEASE = 2;

        private final Context mContext;
        private final FrameLayout mContainer;
        private final ReleaseSuiteConfig mConfig;
        private final SuiteCounters mCounters;
        private final boolean mOneScene;
        private final int mLegSteps;

        private PairedRig mRig;
        private int mStage = STAGE_WARMUP;
        private int mWarmupFrame;
        private int mMeasureStep;
        private int mInitialFgOffset;
        private int mInitialBgOrdinal;
        private int mInitialBgLeft;
        private int mPreviousFgOffset;
        private int mTotalTravel;
        private int mSceneTransitions;
        private int mLastBgOrdinal;
        private int mMaxBgOrdinal;
        private long mMeasureStartNs;
        private long mFirstVisibleNs;
        private double mTimeToSettleMs;
        private boolean mMeasuring;

        PairedSession(
                final Context context,
                final FrameLayout container,
                final ReleaseSuiteConfig config,
                final SuiteCounters counters,
                final boolean oneScene,
                final int legSteps) {
            mContext = context;
            mContainer = container;
            mConfig = config;
            mCounters = counters;
            mOneScene = oneScene;
            mLegSteps = legSteps;
        }

        @Override
        public void prepare() {
            mContainer.removeAllViews();
            mRig = createRig(mContext, mContainer, mConfig, mCounters, mOneScene);
            if (mConfig.mRunKind != ReleaseSuiteConfig.RunKind.WARM) {
                mStage = STAGE_MEASURE;
            }
        }

        @Override
        public boolean isMeasuring() {
            return mMeasuring;
        }

        @Override
        public boolean step(final long frameTimeNanos) {
            if (mStage == STAGE_WARMUP) {
                return stepWarmup();
            }
            if (mStage == STAGE_MEASURE) {
                return stepMeasured();
            }
            observeFrameState();
            mRig.releaseForeground();
            mTimeToSettleMs = BenchmarkTelemetry.nanosToMs(System.nanoTime() - mMeasureStartNs);
            return false;
        }

        private boolean stepWarmup() {
            if (mWarmupFrame == 0) {
                mRig.scrollForeground(WARMUP_DELTA_PX);
            } else if (mWarmupFrame == 1) {
                mRig.scrollForeground(-WARMUP_DELTA_PX);
            } else if (mWarmupFrame == 2) {
                mRig.releaseForeground();
            } else {
                mCounters.reset();
                mStage = STAGE_MEASURE;
            }
            mWarmupFrame++;
            return true;
        }

        private boolean stepMeasured() {
            if (!mMeasuring) {
                mMeasuring = true;
                mMeasureStartNs = System.nanoTime();
                mInitialFgOffset = mRig.foregroundOffset();
                mInitialBgOrdinal = mRig.backgroundFirstPosition();
                mInitialBgLeft = mRig.backgroundFirstLeft();
                mPreviousFgOffset = mInitialFgOffset;
                mLastBgOrdinal = mInitialBgOrdinal;
                mMaxBgOrdinal = mInitialBgOrdinal;
            } else {
                observeFrameState();
            }
            final int totalSteps = mLegSteps * 2;
            if (mMeasureStep < totalSteps) {
                final int delta = mMeasureStep < mLegSteps ? STEP_PX : -STEP_PX;
                mRig.scrollForeground(delta);
                mMeasureStep++;
                return true;
            }
            mStage = STAGE_RELEASE;
            return true;
        }

        private void observeFrameState() {
            final int currentFgOffset = mRig.foregroundOffset();
            if (mFirstVisibleNs == 0L && currentFgOffset != mInitialFgOffset) {
                mFirstVisibleNs = System.nanoTime();
            }
            mTotalTravel += Math.abs(currentFgOffset - mPreviousFgOffset);
            mPreviousFgOffset = currentFgOffset;
            final int currentBgOrdinal = mRig.backgroundFirstPosition();
            if (currentBgOrdinal != mLastBgOrdinal) {
                mSceneTransitions++;
                mLastBgOrdinal = currentBgOrdinal;
            }
            if (currentBgOrdinal > mMaxBgOrdinal) {
                mMaxBgOrdinal = currentBgOrdinal;
            }
        }

        @Override
        public SuiteFixtures.WorkloadOutcome finish() {
            final int finalFgOffset = mRig.foregroundOffset();
            final int finalBgOrdinal = mRig.backgroundFirstPosition();
            final int finalBgLeft = mRig.backgroundFirstLeft();
            final int expectedTravel = mLegSteps * STEP_PX * 2;
            final boolean foregroundValid =
                    SuiteFixtures.verifyHorizontalListGeometry(
                            mRig.foreground(),
                            FOREGROUND_CARD_WIDTH_PX,
                            PLANE_HEIGHT_PX,
                            ITEM_COUNT,
                            false);
            final boolean foregroundGeometryOk =
                    mTotalTravel == expectedTravel
                            && finalFgOffset == mInitialFgOffset
                            && foregroundValid;
            final boolean backgroundGeometryOk =
                    verifyBackgroundParallax(
                            mRig.background(),
                            mOneScene,
                            mInitialBgOrdinal,
                            mInitialBgLeft,
                            finalBgOrdinal,
                            finalBgLeft,
                            mMaxBgOrdinal,
                            mSceneTransitions);
            final boolean focusOk = SuiteFixtures.verifyFocusParity(mRig.foreground());
            final boolean accessibilityOk =
                    SuiteFixtures.verifyAccessibilityParity(
                            mRig.foreground(), mConfig.mFontScale, false);
            final double inputToVisibleMs =
                    mFirstVisibleNs == 0L
                            ? 0.0
                            : BenchmarkTelemetry.nanosToMs(mFirstVisibleNs - mMeasureStartNs);
            final Map<String, Object> capabilities = new LinkedHashMap<>();
            capabilities.put("parallaxMode", mOneScene ? "one-scene-handoff" : "continuous-strip");
            capabilities.put("backgroundTransitions", mSceneTransitions);
            capabilities.put("backgroundMaxOrdinal", mMaxBgOrdinal);
            capabilities.put("backgroundReturnedLeftPx", finalBgLeft);
            return new SuiteFixtures.WorkloadOutcome(
                    mTotalTravel,
                    inputToVisibleMs,
                    mTimeToSettleMs,
                    foregroundGeometryOk && backgroundGeometryOk,
                    focusOk,
                    accessibilityOk,
                    finalFgOffset == mInitialFgOffset && !mRig.foreground().isLayoutRequested(),
                    capabilities);
        }
    }

    private interface PairedRig {
        ViewGroup foreground();

        ViewGroup background();

        void scrollForeground(int deltaPx);

        void releaseForeground();

        default int foregroundOffset() {
            return SuiteFixtures.horizontalLogicalOffset(
                    foreground(), FOREGROUND_CARD_WIDTH_PX, false);
        }

        default int backgroundFirstPosition() {
            final TrackedViews.SuiteCardView card =
                    SuiteFixtures.firstLogicalVisibleCard(background(), false);
            return card == null ? -1 : card.mPosition;
        }

        default int backgroundFirstLeft() {
            final TrackedViews.SuiteCardView card =
                    SuiteFixtures.firstLogicalVisibleCard(background(), false);
            if (card == null) {
                return Integer.MIN_VALUE;
            }
            return background().getLeft() + card.getLeft();
        }
    }

    private static final class ParchmentPairedRig implements PairedRig {
        private final TrackedViews.TrackedListView mForeground;
        private final TrackedViews.TrackedListView mBackground;
        private final SuiteFixtures.ControllerDrag mDrag;

        ParchmentPairedRig(
                final TrackedViews.TrackedListView foreground,
                final TrackedViews.TrackedListView background) {
            mForeground = foreground;
            mBackground = background;
            mDrag = new SuiteFixtures.ControllerDrag(foreground.mController, false);
        }

        @Override
        public ViewGroup foreground() {
            return mForeground;
        }

        @Override
        public ViewGroup background() {
            return mBackground;
        }

        @Override
        public void scrollForeground(final int deltaPx) {
            mDrag.scroll(deltaPx, 0);
        }

        @Override
        public void releaseForeground() {
            mDrag.release();
        }
    }

    private static final class RecyclerPairedRig implements PairedRig {
        private final TrackedViews.TrackedRecyclerView mForeground;
        private final TrackedViews.TrackedRecyclerView mBackground;

        RecyclerPairedRig(
                final TrackedViews.TrackedRecyclerView foreground,
                final TrackedViews.TrackedRecyclerView background) {
            mForeground = foreground;
            mBackground = background;
        }

        @Override
        public ViewGroup foreground() {
            return mForeground;
        }

        @Override
        public ViewGroup background() {
            return mBackground;
        }

        @Override
        public void scrollForeground(final int deltaPx) {
            mForeground.scrollBy(deltaPx, 0);
        }

        @Override
        public void releaseForeground() {}
    }

    private static final class RecyclerParallaxSync extends RecyclerView.OnScrollListener {
        private final TrackedViews.TrackedRecyclerView mForeground;
        private final TrackedViews.TrackedRecyclerView mBackground;
        private final LinearLayoutManager mBackLayout;
        private final boolean mOneScene;
        private int mCurrentBgScrollPx;
        private int mLastOrdinal = -1;

        RecyclerParallaxSync(
                final TrackedViews.TrackedRecyclerView foreground,
                final TrackedViews.TrackedRecyclerView background,
                final LinearLayoutManager backLayout,
                final boolean oneScene) {
            mForeground = foreground;
            mBackground = background;
            mBackLayout = backLayout;
            mOneScene = oneScene;
        }

        void initializeBackground() {
            final int fgOffset =
                    SuiteFixtures.horizontalLogicalOffset(
                            mForeground, FOREGROUND_CARD_WIDTH_PX, false);
            if (fgOffset < 0) {
                return;
            }
            if (mOneScene) {
                final int ordinal = oneSceneOrdinal(fgOffset);
                mLastOrdinal = ordinal;
                mBackLayout.scrollToPositionWithOffset(ordinal, 0);
            } else {
                final int bgScroll = stripBackgroundScrollPx(fgOffset);
                final int ordinal = bgScroll / BACKGROUND_SCENE_WIDTH_PX;
                final int inset = bgScroll % BACKGROUND_SCENE_WIDTH_PX;
                mCurrentBgScrollPx = bgScroll;
                mBackLayout.scrollToPositionWithOffset(ordinal, -inset);
            }
        }

        @Override
        public void onScrolled(final RecyclerView recyclerView, final int dx, final int dy) {
            final int fgOffset =
                    SuiteFixtures.horizontalLogicalOffset(
                            mForeground, FOREGROUND_CARD_WIDTH_PX, false);
            if (fgOffset < 0) {
                return;
            }
            if (mOneScene) {
                syncOneScene(fgOffset);
            } else {
                syncContinuousStrip(fgOffset);
            }
        }

        private void syncOneScene(final int fgOffset) {
            final int ordinal = oneSceneOrdinal(fgOffset);
            if (ordinal == mLastOrdinal) {
                return;
            }
            final int deltaPx = (ordinal - mLastOrdinal) * BACKGROUND_SCENE_WIDTH_PX;
            mLastOrdinal = ordinal;
            mBackground.scrollBy(deltaPx, 0);
        }

        private void syncContinuousStrip(final int fgOffset) {
            final int targetBgScroll = stripBackgroundScrollPx(fgOffset);
            final int deltaBg = targetBgScroll - mCurrentBgScrollPx;
            if (deltaBg != 0) {
                mBackground.scrollBy(deltaBg, 0);
                mCurrentBgScrollPx += deltaBg;
            }
        }
    }
}
