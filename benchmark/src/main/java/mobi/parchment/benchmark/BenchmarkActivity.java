// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import java.util.concurrent.CountDownLatch;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.ChildTouchGestureListener;
import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.json.JSONException;
import org.json.JSONObject;

public final class BenchmarkActivity extends Activity implements Choreographer.FrameCallback {
    private static final String TAG = "ParchmentBench";
    private static final int WARM_FRAMES = 24;
    private static final int MOVE_FRAMES = 48;
    private static final int SETTLE_LIMIT = 180;
    private static final int MAX_SUITE_FRAMES = 4096;
    private static final long SUITE_REPORT_DELAY_MS = 160L;
    private final FrameSamples mFrames = new FrameSamples();
    private final HandlerThread mMetricsThread = new HandlerThread("BenchmarkFrameMetrics");
    private boolean mMetricsRegistered;
    private SuiteSession mSuiteSession;
    private ReleaseSuiteConfig mSuiteConfig;
    private SuiteCounters mSuiteCounters;
    private FrameLayout mSuiteContainer;
    private BenchmarkTelemetry.StepTimer mSuiteStepTimer;
    private String mSuiteEnvironment;
    private Long mSuiteAllocatedBefore;
    private long mSuiteMeasureStartNs;
    private int mSuiteFrameCount;
    private boolean mSuiteMeasuringStarted;
    private Surface mSurface;
    private Surface mBackground;
    private String mPairedArm;
    private int mColdFrontBinds;
    private int mColdBackBinds;
    private int mColdFrontMetadata;
    private int mColdBackMetadata;
    private PhaseProbe mProbe;
    final CountDownLatch mInputReady = new CountDownLatch(1);
    final CountDownLatch mInputDone = new CountDownLatch(1);
    private boolean mSystemDrag;
    private float mLastX;
    private int mSystemRelease = -1;
    final int[] mInputOrigin = new int[2];
    private TouchTrial mTouch;
    private int mFlingVelocity;
    private int mCacheSize;
    private int mPrefetchCount;
    private String mCase;
    private String mEngine;
    private String mTrialId;
    private int mStep;
    private long mStart;
    private long mEnd;
    private int mInitial;
    private int mPrevious;
    private int mTravel;
    private int mOffsetAtTurn;
    private int mQuiet;
    private int mRevision;
    private int mChanges;

    private boolean mReported;

    @Override
    protected void onCreate(final Bundle saved) {
        super.onCreate(saved);
        try {
            mTrialId = TrialLog.requireTrialId(getIntent().getStringExtra("token"));
            if (getIntent().getBooleanExtra("suite_mode", false)) {
                startSuiteMode();
            } else {
                startScrollMode();
            }
        } catch (final RuntimeException failure) {
            mSuiteSession = null;
            TrialLog.failed(mTrialId, TrialLog.Stage.SETUP);
            finish();
        }
    }

    private void startScrollMode() {
        final boolean pattern = getIntent().getBooleanExtra("pattern", false);
        mCase = getIntent().getStringExtra("workload");
        mEngine = getIntent().getStringExtra("engine");
        if (mCase == null || mEngine == null) {
            throw new IllegalArgumentException("Missing workload or engine");
        }
        mFlingVelocity = getMatchedFlingVelocity();
        final Cards cards = new Cards(pattern);
        mCacheSize = getIntent().getIntExtra("cache_size", BenchmarkAdapter.DEFAULT_CACHE_SIZE);
        mPrefetchCount = getIntent().getIntExtra("prefetch_count", 1);
        cards.mStyled = getIntent().getBooleanExtra("styled", false);
        if (getIntent().hasExtra("layout_cache")) {
            if (!cards.mStyled)
                throw new IllegalArgumentException("Layout cache requires styled cards");
            cards.mLayoutCache =
                    new StyledListing.Cache(getIntent().getIntExtra("layout_cache", 0));
        }
        cards.mPayloadUpdates = "payloadChange".equals(mCase);
        mPairedArm = getIntent().getStringExtra("paired_arm");
        cards.mIndexed = mPairedArm != null;
        if (cards.mIndexed) mFrames.enablePairedMetrics();
        mSurface = createSurface(cards);
        if (mPairedArm != null && !"foreground".equals(mPairedArm)) {
            final Cards background = new Cards(false);
            background.mIndexed = true;
            background.mListWidth = 96;
            mBackground = createSurface(background);
        }
        mSystemDrag = "systemDrag".equals(mCase);
        if (getIntent().getBooleanExtra("phase_probe", false)) {
            mProbe = new PhaseProbe(mSurface);
            mFrames.enablePhases();
            if (mSurface instanceof Surface.AndroidX) {
                final androidx.recyclerview.widget.RecyclerView view =
                        (androidx.recyclerview.widget.RecyclerView) mSurface.view();
                view.setItemViewCacheSize(mCacheSize);
                view.getLayoutManager().setItemPrefetchEnabled(mPrefetchCount > 0);
            }
        }
        if ("touchDrag".equals(mCase) || "touchReverse".equals(mCase)) {
            mTouch = new TouchTrial(mSurface, null, "touchReverse".equals(mCase));
        } else if ("nestedTouchReverse".equals(mCase)) {
            mTouch = new TouchTrial(mSurface, createSurface(new Cards(true)), true);
        }
        final FrameLayout container = new FrameLayout(this);
        final boolean operationProbe = "short".equals(mCase) || "singleChange".equals(mCase);
        final int width = pattern ? Cards.PAGE : operationProbe ? 300 : 480;
        if (mPairedArm == null) {
            container.addView(
                    mTouch == null ? mSurface.view() : mTouch.view(),
                    new FrameLayout.LayoutParams(
                            width,
                            mTouch == null ? Cards.BREADTH : mTouch.height(),
                            Gravity.CENTER));
        } else {
            final View back = mBackground == null ? null : mBackground.view();
            final FrameLayout stage =
                    BenchmarkAdapter.pairedStage(this, mPairedArm, mSurface.view(), back);
            container.addView(
                    stage,
                    new FrameLayout.LayoutParams(
                            width, Cards.BREADTH + Cards.UNIT / 2, Gravity.CENTER));
        }
        setContentView(container);
        mMetricsThread.start();
        getWindow()
                .addOnFrameMetricsAvailableListener(
                        mFrames, new Handler(mMetricsThread.getLooper()));
        mMetricsRegistered = true;
        Choreographer.getInstance().postFrameCallback(this);
    }

    private Surface createSurface(final Cards cards) {
        switch (mEngine) {
            case "page":
                return new PageSurface(this, cards);
            case "recycler":
                return new Surface.AndroidX(this, cards);
            case "parchment":
                return new Surface.Parchment(this, cards, mCacheSize, mPrefetchCount);
            default:
                throw new IllegalArgumentException("Unknown engine");
        }
    }

    private int getMatchedFlingVelocity() {
        final android.widget.Scroller legacy = new android.widget.Scroller(this);
        final android.widget.OverScroller modern = new android.widget.OverScroller(this);
        // The two framework scrollers round their predictions differently at some densities.
        for (int velocity = 2400; velocity < 2500; velocity++) {
            legacy.forceFinished(true);
            modern.forceFinished(true);
            legacy.fling(0, 0, -velocity, 0, Integer.MIN_VALUE, Integer.MAX_VALUE, 0, 0);
            modern.fling(0, 0, velocity, 0, Integer.MIN_VALUE, Integer.MAX_VALUE, 0, 0);
            if (-legacy.getFinalX() == modern.getFinalX()) return velocity;
        }
        throw new IllegalStateException("No shared fling distance near 2400 px/s");
    }

    @Override
    protected void onDestroy() {
        Choreographer.getInstance().removeFrameCallback(this);
        if (mMetricsRegistered) {
            getWindow().removeOnFrameMetricsAvailableListener(mFrames);
            mMetricsRegistered = false;
        }
        mMetricsThread.quitSafely();
        super.onDestroy();
    }

    @Override
    public void doFrame(final long frameTime) {
        if (mSuiteSession != null) {
            doSuiteFrame(frameTime);
            return;
        }
        try {
            if (mProbe != null) mProbe.frame(frameTime);
            if (mSurface.view().getChildCount() == 0) {
                next();
                return;
            }
            if (mStep == 0 && mPairedArm != null) {
                mColdFrontBinds = mSurface.mCards.mBinds;
                mColdFrontMetadata = mSurface.mCards.mMetadataReads;
                if (mBackground != null) {
                    mColdBackBinds = mBackground.mCards.mBinds;
                    mColdBackMetadata = mBackground.mCards.mMetadataReads;
                }
            }
            if (mStep == 0 && mSurface.mCards.mPattern) mSurface.jump(Cards.COUNT - 3);
            if (mStep >= 4 && mStep < 4 + WARM_FRAMES) {
                mSurface.scroll(mStep < 4 + WARM_FRAMES / 2 ? 8 : -8);
            }
            if (mStep == 5 + WARM_FRAMES) mSurface.release();
            final int step = mStep - WARM_FRAMES - 16;
            if (mTouch != null) {
                if (step == -8) mTouch.down();
                if (step == -6) mTouch.crossSlop();
                if (step == -4) mTouch.advance();
                if (step == -2) mTouch.align();
            }
            if (step == 0) {
                mSurface.checkGeometry();
                mInitial = mSurface.offset();
                mPrevious = mInitial;
                final int expected = mSurface.mCards.mPattern ? (Cards.COUNT - 3) * Cards.UNIT : 0;
                if (mInitial != expected)
                    throw new IllegalStateException(
                            "Warm-up left offset " + mInitial + " expected " + expected);
                mRevision = mSurface.firstVisible().mRevision;
                mSurface.mCards.resetOperations();
                if (mBackground != null) mBackground.mCards.resetOperations();

                mStart = frameTime;
                if (mProbe != null) mProbe.start();
                if (mSystemDrag) {
                    final View target = mSurface.view();
                    target.getLocationOnScreen(mInputOrigin);
                    TouchInjector.positionStart(
                            mInputOrigin,
                            target.getWidth(),
                            target.getHeight(),
                            getWindowManager().getCurrentWindowMetrics(),
                            ViewConfiguration.get(this).getScaledTouchSlop());
                    mInputReady.countDown();
                }
            }
            if (step >= 0) {
                final int offset = mSurface.offset();
                final int delta = distance(offset, mPrevious);
                mTravel += Math.abs(delta);
                mPrevious = offset;
                final int turnStep = mTouch == null ? MOVE_FRAMES / 2 : TouchTrial.LEG_STEPS;
                if (step == turnStep) mOffsetAtTurn = offset;
                final int lastAction = runWorkload(step);
                if (step > lastAction + 2) {
                    mQuiet = delta == 0 ? mQuiet + 1 : 0;
                    if (mQuiet >= 6) {
                        finishTrial(frameTime);
                        return;
                    }
                }
                if (step > lastAction + SETTLE_LIMIT)
                    throw new IllegalStateException("Trial did not settle");
            }
            mStep++;
            next();
        } catch (final RuntimeException failure) {
            TrialLog.failed(mTrialId, TrialLog.Stage.FRAME);
            finish();
        }
    }

    private void next() {
        Choreographer.getInstance().postFrameCallback(this);
    }

    private int runWorkload(final int step) {
        if (mSystemDrag) {
            if (step > 1800) throw new IllegalStateException("Input producer timed out");
            return mSystemRelease < 0 ? step : mSystemRelease;
        }
        if (mTouch != null) {
            final int moves =
                    "touchDrag".equals(mCase) ? TouchTrial.LEG_STEPS : 2 * TouchTrial.LEG_STEPS;
            if (mProbe != null) {
                if (step < moves) {
                    final int leg = step < TouchTrial.LEG_STEPS ? step + 1 : moves - step - 1;
                    final int target = (mInitial + leg * 6) % (Cards.COUNT * Cards.UNIT);
                    mProbe.action(SystemClock.elapsedRealtimeNanos(), target, mSurface.offset());
                } else if (step == moves) {
                    mProbe.mHoldNs = SystemClock.elapsedRealtimeNanos();
                }
            }
            final int release = mTouch.step(step);
            if (mProbe != null && mTouch.released() && mProbe.mUpNs == 0)
                mProbe.mUpNs = SystemClock.elapsedRealtimeNanos();
            return release;
        }
        switch (mCase) {
            case "short":
                if (step == 0) mSurface.scroll(8);
                if (step == 2) mSurface.release();
                return 2;
            case "singleChange":
                if (step == 0) {
                    mSurface.changed(mSurface.firstVisible().mPosition);
                    mChanges++;
                }
                return 1;
            case "steady":
                if (step < MOVE_FRAMES) mSurface.scroll(8);
                if (step == MOVE_FRAMES + 1) mSurface.release();
                return MOVE_FRAMES + 1;
            case "reverse":
                if (step < MOVE_FRAMES) mSurface.scroll(step < MOVE_FRAMES / 2 ? 8 : -8);
                if (step == MOVE_FRAMES + 1) mSurface.release();
                return MOVE_FRAMES + 1;
            case "fling":
                if (step == 0) mSurface.fling(mFlingVelocity);
                return 1;
            case "payloadChange":
            case "change":
                if (step < MOVE_FRAMES && step % 2 == 0) {
                    mSurface.changed(mSurface.firstVisible().mPosition);
                    mChanges++;
                }
                return MOVE_FRAMES;
            case "jump":
                if (step < MOVE_FRAMES && step % 3 == 0) {
                    final int position = step % 6 == 0 ? 900 : 60;
                    if (mProbe != null) mProbe.jump(position);
                    else mSurface.jump(position);
                }
                return MOVE_FRAMES;
            default:
                throw new IllegalArgumentException("Unknown workload");
        }
    }

    private int distance(final int offset, final int previous) {
        if (!mSurface.mCards.mPattern) return offset - previous;
        final int length = Cards.COUNT * Cards.UNIT;
        return Math.floorMod(offset - previous + length / 2, length) - length / 2;
    }

    private void finishTrial(final long frameTime) {
        mEnd = frameTime;
        if (mProbe != null) mProbe.stop();

        mSurface.checkGeometry();
        if (mChanges != 0 && mSurface.firstVisible().mRevision != mRevision + mChanges) {
            throw new IllegalStateException("Visible update was lost");
        }
        final int offset = mSurface.offset();
        if ("short".equals(mCase)
                && (mSurface.view().getChildCount() != 5 || offset - mInitial != 8))
            throw new IllegalStateException("Short drag changed its window");
        if ("jump".equals(mCase) && offset != 60 * Cards.UNIT)
            throw new IllegalStateException("Jump left offset " + offset);
        if ("reverse".equals(mCase) && offset != mInitial)
            throw new IllegalStateException("Reverse did not return");
        if ("steady".equals(mCase) && distance(offset, mInitial) != MOVE_FRAMES * 8)
            throw new IllegalStateException("Steady scroll lost movement");
        if (mSurface.mCards.mPattern && offset % Cards.PAGE != 0)
            throw new IllegalStateException("Carousel did not snap to a page");
        mSurface.view().postDelayed(new Reporter(this), 160);
    }

    private void report() {
        if (mReported) return;
        mReported = true;
        final JSONObject result = new JSONObject();
        try {
            mFrames.report(result, mStart, mEnd);
            if (mProbe != null) {
                mProbe.log(mTrialId);
                mFrames.logPhases(mTrialId, mStart, mEnd);
                final long before = System.nanoTime();
                final long boot = SystemClock.elapsedRealtimeNanos();
                final long after = System.nanoTime();
                result.put("boot_minus_monotonic_ns", boot - (before + (after - before) / 2));
                result.put("clock_sample_span_ns", after - before);
                result.put("hold_start_ns", mProbe.mHoldNs);
                result.put("up_ns", mProbe.mUpNs);
                result.put("payload_binds", mSurface.mCards.mPayloadBinds);
                result.put("text_wall_ns", mSurface.mCards.mTextNanos);
                result.put("text_cpu_ns", mSurface.mCards.mTextCpuNanos);
                result.put("configured_cache", mCacheSize);
                result.put("prefetch_enabled", mPrefetchCount > 0);
                result.put("styled", mSurface.mCards.mStyled);
                final StyledListing.Cache layouts = mSurface.mCards.mLayoutCache;
                if (layouts != null) {
                    result.put("layout_cache_capacity", getIntent().getIntExtra("layout_cache", 0));
                    result.put("layout_cache_size", layouts.size());
                    result.put("layout_cache_hits", layouts.mHits);
                    result.put("layout_cache_builds", layouts.mBuilds);
                }
                result.put(
                        "visible_accessible_cards",
                        PageControlSnapshot.visibleAccessibleCards(mSurface));
                if (mSurface.mCards.mStyled)
                    result.put("visible_card_pixels_sha256", VisiblePixels.digest(mSurface));
            }
            if (mPairedArm != null) recordPaired(result);
            result.put("engine", mEngine);
            result.put("workload", mCase);
            result.put("fling_velocity_px_s", mFlingVelocity);
            result.put("scene", mSurface.mCards.mPattern ? "carousel" : "list");
            result.put("start_px", mInitial);
            result.put("attached", mSurface.cardCount());
            if (mSurface instanceof Surface.Parchment) {
                result.put("requested_prefetch_count", mPrefetchCount);
                result.put("cache_size", BenchmarkAdapter.effectiveCacheSize(mCacheSize));
            }
            if (getIntent().getBooleanExtra("page_control", false)) {
                PageControlSnapshot.record(mSurface, result);
            }
            result.put("end_px", mSurface.offset());
            result.put("travel_px", mTravel);
            if ("reverse".equals(mCase) || mTouch != null) result.put("turn_px", mOffsetAtTurn);
            if (mTouch != null) mTouch.report(result);
            result.put("creates", mSurface.mCards.mCreates);
            result.put("binds", mSurface.mCards.mBinds);
            result.put("measures", mSurface.mCards.mMeasures);
            result.put("layouts", mSurface.mCards.mLayouts);
            result.put("refresh_hz", mSurface.view().getDisplay().getRefreshRate());
            result.put("elapsed_ms", (mEnd - mStart) / 1000000.0);
            result.put("updates", mChanges);
            Log.i(TAG, "RESULT " + mTrialId + " " + result);
        } catch (final JSONException | RuntimeException failure) {
            TrialLog.failed(mTrialId, TrialLog.Stage.REPORT);
        }
        mInputDone.countDown();
        finish();
    }

    private void recordPaired(final JSONObject result) throws JSONException {
        result.put("paired_arm", mPairedArm);
        result.put("process_pss_kib", android.os.Debug.getPss());
        result.put("cold_foreground_binds", mColdFrontBinds);
        result.put("cold_background_binds", mColdBackBinds);
        result.put("cold_foreground_metadata", mColdFrontMetadata);
        result.put("cold_background_metadata", mColdBackMetadata);
        result.put("foreground_metadata", mSurface.mCards.mMetadataReads);
        result.put("foreground_cache", pairedCache(mSurface));
        if (mBackground == null) return;
        result.put("background_metadata", mBackground.mCards.mMetadataReads);
        result.put("background_cache", pairedCache(mBackground));
        result.put("background_creates", mBackground.mCards.mCreates);
        result.put("background_binds", mBackground.mCards.mBinds);
        result.put("background_measures", mBackground.mCards.mMeasures);
        result.put("background_layouts", mBackground.mCards.mLayouts);
        result.put("background_attached", mBackground.cardCount());
        final Cards.Card first = mBackground.firstVisible();
        result.put("background_first", first.mPosition);
        result.put("background_first_start", first.getLeft());
    }

    private static JSONObject pairedCache(final Surface surface) throws JSONException {
        final JSONObject cache = new JSONObject();
        final BenchList list = (BenchList) surface.view();
        try {
            BenchmarkAdapter.recordCache(list.mRecycler, cache);
        } catch (final ReflectiveOperationException failure) {
            throw new IllegalStateException(
                    "Cannot inspect the paired benchmark recycler", failure);
        }
        return cache;
    }

    @Override
    public boolean dispatchTouchEvent(final MotionEvent event) {
        if (mSystemDrag && mProbe != null && mInputReady.getCount() == 0) {
            final int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_MOVE) {
                if (event.getX() != mLastX) {
                    final long stamp =
                            android.os.Build.VERSION.SDK_INT >= 34
                                    ? event.getEventTimeNanos()
                                    : event.getEventTime() * 1000000L;
                    final long boot = SystemClock.elapsedRealtimeNanos();
                    mProbe.action(boot - (System.nanoTime() - stamp), -1, mSurface.offset());
                } else if (mProbe.mHoldNs == 0) {
                    mProbe.mHoldNs = SystemClock.elapsedRealtimeNanos();
                }
            } else if (action == MotionEvent.ACTION_UP) {
                mProbe.mUpNs = SystemClock.elapsedRealtimeNanos();
                mSystemRelease = mStep - WARM_FRAMES - 16;
            }
            mLastX = event.getX();
        }
        return super.dispatchTouchEvent(event);
    }

    private void startSuiteMode() {
        final String engineId = getIntent().getStringExtra("engine");
        final String workloadId = getIntent().getStringExtra("workload");
        final String profileId = getIntent().getStringExtra("content_profile");
        final String directionId = getIntent().getStringExtra("layout_direction");
        final float fontScale =
                getIntent().getFloatExtra("font_scale", ReleaseSuiteConfig.DEFAULT_FONT_SCALE);
        final String runKindId = getIntent().getStringExtra("run_kind");
        final int iteration = getIntent().getIntExtra("iteration", 0);
        final int orderIndex = getIntent().getIntExtra("order_index", 0);
        final int cacheSize =
                getIntent().getIntExtra("cache_size", ReleaseSuiteConfig.DEFAULT_CACHE_SIZE);
        final int prefetchCount =
                getIntent()
                        .getIntExtra("prefetch_count", ReleaseSuiteConfig.DEFAULT_PREFETCH_COUNT);
        final String motionMode = getIntent().getStringExtra("motion_mode");
        final ReleaseSuiteConfig.Builder builder =
                ReleaseSuiteConfig.builder(
                                ReleaseSuiteConfig.Workload.fromId(workloadId),
                                ReleaseSuiteConfig.Engine.fromId(engineId))
                        .contentProfile(ReleaseSuiteConfig.ContentProfile.fromId(profileId))
                        .direction(ReleaseSuiteConfig.Direction.fromId(directionId))
                        .fontScale(fontScale)
                        .runKind(ReleaseSuiteConfig.RunKind.fromId(runKindId))
                        .iteration(iteration)
                        .orderIndex(orderIndex)
                        .cacheSize(cacheSize)
                        .prefetchCount(prefetchCount);
        if (getIntent().hasExtra("motion_mode")) {
            if (!"ci-deterministic".equals(motionMode)
                    && !"real-motion".equals(motionMode)
                    && !"host-jvm-deterministic".equals(motionMode)) {
                throw new IllegalArgumentException("Unknown motion mode");
            }
            builder.motionMode(motionMode);
        }
        mSuiteConfig = builder.build();
        mSuiteContainer = new FrameLayout(this);
        mSuiteCounters = new SuiteCounters();
        mSuiteStepTimer = new BenchmarkTelemetry.StepTimer();
        mSuiteEnvironment = BenchmarkTelemetry.detectEnvironment();
        final Context themedContext =
                SuiteFixtures.configuredContext(
                        this, mSuiteConfig.mDirection, mSuiteConfig.mFontScale);
        setContentView(mSuiteContainer);
        mSuiteSession =
                ReleaseSuiteRunner.createSession(
                        themedContext, mSuiteContainer, mSuiteConfig, mSuiteCounters);
        mSuiteSession.prepare();
        mMetricsThread.start();
        getWindow()
                .addOnFrameMetricsAvailableListener(
                        mFrames, new Handler(mMetricsThread.getLooper()));
        mMetricsRegistered = true;
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void doSuiteFrame(final long frameTime) {
        try {
            if (mSuiteFrameCount >= MAX_SUITE_FRAMES) {
                throw new IllegalStateException(
                        "Suite session exceeded frame limit: " + mSuiteConfig.mWorkload.id());
            }
            final boolean wasMeasuring = mSuiteMeasuringStarted;
            final Long preStepAllocated =
                    wasMeasuring
                            ? null
                            : BenchmarkTelemetry.currentAllocatedBytes(mSuiteEnvironment);
            final long stepStartNs = System.nanoTime();
            final boolean more = mSuiteSession.step(frameTime);
            final long stepEndNs = System.nanoTime();
            final boolean nowMeasuring = mSuiteSession.isMeasuring();
            if (!wasMeasuring && nowMeasuring) {
                mSuiteMeasuringStarted = true;
                mStart = frameTime;
                mSuiteAllocatedBefore = preStepAllocated;
                mSuiteMeasureStartNs = stepStartNs;
            }
            if (nowMeasuring) {
                mSuiteStepTimer.record(stepEndNs - stepStartNs);
            }
            mSuiteFrameCount++;
            if (more) {
                next();
                return;
            }
            mEnd = frameTime;
            final Long allocatedAfter = BenchmarkTelemetry.currentAllocatedBytes(mSuiteEnvironment);
            final double elapsedMs =
                    mSuiteMeasureStartNs > 0L
                            ? BenchmarkTelemetry.nanosToMs(stepEndNs - mSuiteMeasureStartNs)
                            : 0.0;
            final SuiteFixtures.WorkloadOutcome outcome = mSuiteSession.finish();
            mSuiteSession = null;
            mSuiteContainer.postDelayed(
                    new SuiteModeReporter(this, outcome, allocatedAfter, elapsedMs),
                    SUITE_REPORT_DELAY_MS);
        } catch (final RuntimeException failure) {
            mSuiteSession = null;
            TrialLog.failed(mTrialId, TrialLog.Stage.FRAME);
            finish();
        }
    }

    private void reportSuiteMode(
            final SuiteFixtures.WorkloadOutcome outcome,
            final Long allocatedAfter,
            final double elapsedMs) {
        if (mReported) {
            return;
        }
        mReported = true;
        try {
            final Long allocatedDelta =
                    BenchmarkTelemetry.allocatedBytesDelta(mSuiteAllocatedBefore, allocatedAfter);
            final BenchmarkRecord record =
                    ReleaseSuiteRunner.buildRecord(
                            this,
                            mSuiteContainer,
                            mSuiteConfig,
                            mSuiteCounters,
                            outcome,
                            mSuiteStepTimer,
                            elapsedMs,
                            allocatedDelta,
                            mFrames,
                            mStart,
                            mEnd);
            Log.i(TAG, "SUITE_RESULT " + mTrialId + " " + record.toJson());
        } catch (final JSONException | RuntimeException failure) {
            TrialLog.failed(mTrialId, TrialLog.Stage.REPORT);
        }
        mInputDone.countDown();
        finish();
    }

    private static final class SuiteModeReporter implements Runnable {
        private final BenchmarkActivity mActivity;
        private final SuiteFixtures.WorkloadOutcome mOutcome;
        private final Long mAllocatedAfter;
        private final double mElapsedMs;

        SuiteModeReporter(
                final BenchmarkActivity activity,
                final SuiteFixtures.WorkloadOutcome outcome,
                final Long allocatedAfter,
                final double elapsedMs) {
            mActivity = activity;
            mOutcome = outcome;
            mAllocatedAfter = allocatedAfter;
            mElapsedMs = elapsedMs;
        }

        @Override
        public void run() {
            mActivity.reportSuiteMode(mOutcome, mAllocatedAfter, mElapsedMs);
        }
    }

    private static final class Reporter implements Runnable {
        private final BenchmarkActivity mActivity;

        Reporter(final BenchmarkActivity activity) {
            mActivity = activity;
        }

        @Override
        public void run() {
            mActivity.report();
        }
    }

    public static final class BenchList extends ListView<Cards.PlatformAdapter> {
        AdapterViewManager mRecycler;
        ChildTouchGestureListener mController;

        public BenchList(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        @Override
        protected AdapterViewInitializer<View> createAdapterViewInitializer(
                final Context context,
                final boolean pager,
                final AdapterViewManager views,
                final LayoutManager<View> manager,
                final boolean vertical,
                final Drawable divider,
                final int size) {
            mRecycler = views;
            final AdapterViewInitializer<View> initializer =
                    super.createAdapterViewInitializer(
                            context, pager, views, manager, vertical, divider, size);
            mController = initializer.getChildTouchListener();
            return initializer;
        }
    }

    public static final class BenchPattern extends GridPatternView<Cards.PlatformAdapter> {
        AdapterViewManager mRecycler;
        ChildTouchGestureListener mController;

        public BenchPattern(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        @Override
        protected AdapterViewInitializer<GridPatternGroup> createAdapterViewInitializer(
                final Context context,
                final boolean pager,
                final AdapterViewManager views,
                final LayoutManager<GridPatternGroup> manager,
                final boolean vertical,
                final Drawable divider,
                final int size) {
            mRecycler = views;
            final AdapterViewInitializer<GridPatternGroup> initializer =
                    super.createAdapterViewInitializer(
                            context, pager, views, manager, vertical, divider, size);
            mController = initializer.getChildTouchListener();
            return initializer;
        }
    }
}
