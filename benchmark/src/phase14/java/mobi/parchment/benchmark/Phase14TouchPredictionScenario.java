// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.app.UiAutomation;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.InputDevice;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowMetrics;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.json.JSONException;
import org.json.JSONObject;

final class Phase14TouchPredictionScenario implements Phase14AbBridge.Scenario {
    private static final int ITEM_COUNT = 240;
    private static final int START_POSITION = 60;
    private static final int CARD_HEIGHT_DP = 124;
    private static final int WARMUP_SETTLE_FRAMES = 24;

    private static final int RAMP_STEPS = 15;
    private static final int STEADY_STEPS = 105;
    private static final int STEADY_SETTLE_SKIP_STEPS = 10;
    private static final int MIN_STEADY_DRAG_FRAMES = 20;
    private static final long STEP_INTERVAL_MS = 4L;
    private static final double TARGET_VELOCITY_PX_PER_SEC = 2000.0;
    private static final long HOLD_GRACE_MS = 32L;
    private static final int HOLD_EVENT_COUNT = 9;
    private static final long HOLD_EVENT_INTERVAL_MS = 16L;
    private static final long POST_UP_WAIT_MS = 90L;

    private static final int PHASE_IDLE = 0;
    private static final int PHASE_DRAG = 1;
    private static final int PHASE_STEADY_DRAG = 2;
    private static final int PHASE_HOLD_GRACE = 3;
    private static final int PHASE_HOLD_ASSERT = 4;
    private static final int PHASE_POST_UP = 5;

    private final boolean mTreatment;
    private final Phase14AbBridge.ScrollDistanceTracker mScrollTracker =
            new Phase14AbBridge.ScrollDistanceTracker();
    private TouchPredictionListView mListView;
    private ViewTreeObserver.OnPreDrawListener mPreDrawListener;
    private int mWarmupFrames;
    private boolean mPositioned;
    private boolean mReadySignaled;
    private int mGestureX;
    private int mGestureStartY;
    private int mGestureEndY;
    private double mMeasuredVelocityPxPerSec;

    private volatile int mPhase = PHASE_IDLE;
    private float mHoldResidualMaxPx;
    private int mHoldAssertSamples;

    Phase14TouchPredictionScenario(final boolean treatment) {
        mTreatment = treatment;
    }

    @Override
    public void mount(
            final Phase14AbBridge.Session session,
            final Phase14AbActivity activity,
            final FrameLayout root) {
        final LayoutInflater inflater = LayoutInflater.from(activity);
        mListView =
                (TouchPredictionListView)
                        inflater.inflate(R.layout.phase14_touch_list, root, false);
        mListView.setScenario(this);
        mListView.setItemViewCacheSize(4);
        mListView.setItemPrefetchCount(2);
        mListView.setTouchPredictionEnabled(mTreatment);
        mListView.addOnScrollListener(mScrollTracker);
        final int cardHeightPx =
                Math.max(
                        1,
                        Math.round(
                                CARD_HEIGHT_DP
                                        * activity.getResources().getDisplayMetrics().density));
        mListView.setAdapter(new TouchCardAdapter(ITEM_COUNT, cardHeightPx));
        root.addView(
                mListView,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mPreDrawListener =
                () -> {
                    if (mListView != null) {
                        mListView.onFramePreDraw();
                    }
                    return true;
                };
        mListView.getViewTreeObserver().addOnPreDrawListener(mPreDrawListener);
    }

    @Override
    public void destroy() {
        if (mListView != null && mPreDrawListener != null) {
            final ViewTreeObserver observer = mListView.getViewTreeObserver();
            if (observer.isAlive()) {
                observer.removeOnPreDrawListener(mPreDrawListener);
            }
        }
        mPreDrawListener = null;
    }

    @Override
    public void onFrame(final Phase14AbBridge.Session session, final long frameTimeNanos) {
        if (mListView == null) {
            return;
        }
        if (!mReadySignaled) {
            if (mListView.getChildCount() == 0
                    || mListView.getWidth() <= 0
                    || mListView.getHeight() <= 0) {
                return;
            }
            if (!mPositioned) {
                mListView.scrollToPosition(START_POSITION);
                mPositioned = true;
                return;
            }
            if (!BenchmarkTelemetry.ENV_HOST_JVM.equals(session.environment())
                    && !session.activity().hasWindowFocus()) {
                return;
            }
            mWarmupFrames++;
            if (mWarmupFrames >= WARMUP_SETTLE_FRAMES) {
                computeGestureTrack(session.activity());
                mReadySignaled = true;
                session.markInputReady();
            }
            return;
        }
        final int phase = mPhase;
        if (phase == PHASE_HOLD_ASSERT || phase == PHASE_POST_UP) {
            sampleHoldResidual();
        }
    }

    private void computeGestureTrack(final Phase14AbActivity activity) {
        final int[] origin = new int[2];
        mListView.getLocationOnScreen(origin);
        final WindowMetrics metrics = activity.getWindowManager().getCurrentWindowMetrics();
        final Rect bounds = metrics.getBounds();
        final Insets gestures =
                metrics.getWindowInsets().getInsets(WindowInsets.Type.systemGestures());
        final int safeLeft = Math.max(origin[0], bounds.left + gestures.left);
        final int safeRight =
                Math.min(origin[0] + mListView.getWidth(), bounds.right - gestures.right);
        final int safeTop = Math.max(origin[1], bounds.top + gestures.top) + 48;
        final int safeBottom =
                Math.min(origin[1] + mListView.getHeight(), bounds.bottom - gestures.bottom) - 48;
        if (safeRight <= safeLeft || safeBottom - safeTop < 320) {
            throw new IllegalStateException(
                    "Insufficient gesture-safe vertical viewport for touch-prediction");
        }
        mGestureX = (safeLeft + safeRight) / 2;
        mGestureStartY = safeBottom;
        mGestureEndY = safeTop;
    }

    void sampleHoldResidual() {
        if (mListView == null) {
            return;
        }
        final float residual = Math.abs(mListView.getVisualDragPredictionOffsetPx());
        if (residual > mHoldResidualMaxPx) {
            mHoldResidualMaxPx = residual;
        }
        mHoldAssertSamples++;
    }

    int currentPhase() {
        return mPhase;
    }

    static void driveInstrumentation(
            final UiAutomation automation,
            final Phase14AbActivity activity,
            final Phase14AbBridge.Session session)
            throws InterruptedException {
        final Phase14TouchPredictionScenario scenario =
                (Phase14TouchPredictionScenario) session.scenario();

        final CountDownLatch started = new CountDownLatch(1);
        activity.runOnUiThread(() -> {
            scenario.mListView.resetCounters();
            scenario.mHoldResidualMaxPx = 0f;
            scenario.mHoldAssertSamples = 0;
            scenario.mScrollTracker.start();
            scenario.mPhase = PHASE_DRAG;
            session.beginMeasurement(System.nanoTime());
            started.countDown();
        });
        if (!started.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out arming touch-prediction measurement");
        }

        final float safeSpan = (float) (scenario.mGestureStartY - scenario.mGestureEndY);
        final double nominalRampPx =
                TARGET_VELOCITY_PX_PER_SEC * (STEP_INTERVAL_MS / 1000.0) * (RAMP_STEPS + 1) / 2.0;
        final double nominalSteadyPx =
                TARGET_VELOCITY_PX_PER_SEC * (STEP_INTERVAL_MS / 1000.0) * STEADY_STEPS;
        final double nominalTotalPx = nominalRampPx + nominalSteadyPx;
        final double scale = Math.min(1.0, (safeSpan - 24.0) / nominalTotalPx);
        final double steadyVelPxPerSec = TARGET_VELOCITY_PX_PER_SEC * scale;
        final double dtSec = STEP_INTERVAL_MS / 1000.0;

        final long downTime = SystemClock.uptimeMillis();
        long lastEventTime = downTime;
        final float x = scenario.mGestureX;
        double y = scenario.mGestureStartY;
        injectTouch(automation, downTime, downTime, MotionEvent.ACTION_DOWN, x, (float) y);

        final int totalMoveSteps = RAMP_STEPS + STEADY_STEPS;
        long steadyStartMs = 0L;
        double steadyStartY = y;
        for (int i = 0; i < totalMoveSteps; i++) {
            final long targetMs = downTime + (i + 1L) * STEP_INTERVAL_MS;
            final long sleepMs = targetMs - SystemClock.uptimeMillis();
            if (sleepMs > 0L) {
                SystemClock.sleep(sleepMs);
            }
            while (SystemClock.uptimeMillis() <= lastEventTime) {
                SystemClock.sleep(1L);
            }
            final double stepVel =
                    i < RAMP_STEPS
                            ? steadyVelPxPerSec * ((double) (i + 1) / (double) RAMP_STEPS)
                            : steadyVelPxPerSec;
            y -= stepVel * dtSec;
            if (y < scenario.mGestureEndY) {
                y = scenario.mGestureEndY;
            }
            if (i == RAMP_STEPS + STEADY_SETTLE_SKIP_STEPS) {
                scenario.mPhase = PHASE_STEADY_DRAG;
                steadyStartMs = SystemClock.uptimeMillis();
                steadyStartY = y;
            }
            lastEventTime = SystemClock.uptimeMillis();
            injectTouch(automation, downTime, lastEventTime, MotionEvent.ACTION_MOVE, x, (float) y);
        }
        final long steadyEndMs = SystemClock.uptimeMillis();
        final double steadyDurationSec = Math.max(0.001, (steadyEndMs - steadyStartMs) / 1000.0);
        scenario.mMeasuredVelocityPxPerSec = Math.abs(steadyStartY - y) / steadyDurationSec;

        scenario.mPhase = PHASE_HOLD_GRACE;
        final long holdStartMs = SystemClock.uptimeMillis();
        for (int h = 0; h < HOLD_EVENT_COUNT; h++) {
            final long targetMs = holdStartMs + (h + 1L) * HOLD_EVENT_INTERVAL_MS;
            final long sleepMs = targetMs - SystemClock.uptimeMillis();
            if (sleepMs > 0L) {
                SystemClock.sleep(sleepMs);
            }
            while (SystemClock.uptimeMillis() <= lastEventTime) {
                SystemClock.sleep(1L);
            }
            if (SystemClock.uptimeMillis() - holdStartMs >= HOLD_GRACE_MS) {
                scenario.mPhase = PHASE_HOLD_ASSERT;
            }
            lastEventTime = SystemClock.uptimeMillis();
            injectTouch(automation, downTime, lastEventTime, MotionEvent.ACTION_MOVE, x, (float) y);
        }

        while (SystemClock.uptimeMillis() <= lastEventTime) {
            SystemClock.sleep(1L);
        }
        injectTouch(
                automation,
                downTime,
                SystemClock.uptimeMillis(),
                MotionEvent.ACTION_UP,
                x,
                (float) y);
        scenario.mPhase = PHASE_POST_UP;
        SystemClock.sleep(POST_UP_WAIT_MS);

        activity.runOnUiThread(() -> {
            scenario.sampleHoldResidual();
            scenario.mPhase = PHASE_IDLE;
            scenario.mScrollTracker.stop();
            final long scrollDistancePx = scenario.mScrollTracker.totalPx();
            final Phase14AbBridge.ScenarioOutcome outcome = scenario.buildOutcome(scrollDistancePx);
            session.completeMeasurement(System.nanoTime(), outcome);
        });
    }

    private Phase14AbBridge.ScenarioOutcome buildOutcome(final long scrollDistancePx) {
        final boolean enabled = mListView.isTouchPredictionEnabled();
        final int rawMoveEvents = mListView.mRawMoveEventsDelivered;
        final int batchedHistory = mListView.mBatchedHistorySamples;
        final int steadyFrames = mListView.mSteadyDragFrames;
        final double callbacksPerFrame =
                steadyFrames > 0
                        ? (double) mListView.mSteadyTouchCallbacks / (double) steadyFrames
                        : 0.0;
        final double latencyP50Ms = mListView.latencyP50Ms();
        final double latencyP95Ms = mListView.latencyP95Ms();
        final double leadP50Px = mListView.visualLeadP50Px();
        final double leadP95Px = mListView.visualLeadP95Px();
        final double velPxPerMs = Math.max(0.001, mMeasuredVelocityPxPerSec / 1000.0);
        final double lagReductionMs = leadP50Px / velPxPerMs;
        final float holdResidual = mHoldResidualMaxPx;
        final int holdSamples = mHoldAssertSamples;

        final StringBuilder detail = new StringBuilder();
        if (enabled != mTreatment) {
            detail.append("touchPredictionEnabled=").append(enabled).append(" ");
        }
        if (rawMoveEvents <= 0) {
            detail.append("rawMoveEventsDelivered=0 ");
        }
        if (steadyFrames < MIN_STEADY_DRAG_FRAMES) {
            detail.append("steadyDragFrames=").append(steadyFrames).append(" ");
        }
        if (scrollDistancePx <= 0L) {
            detail.append("scrollDistancePx=0 ");
        }
        if (holdSamples <= 0) {
            detail.append("holdAssertFrames=0 ");
        }
        if (holdResidual != 0f) {
            detail.append("holdResidualPredictionPx=").append(holdResidual).append(" ");
        }
        if (mTreatment && leadP50Px <= 0.0) {
            detail.append("treatmentEffectiveVisualLeadP50Px=0 ");
        }
        final boolean valid = detail.length() == 0;
        final String detailText = detail.toString().trim();

        return new Phase14AbBridge.ScenarioOutcome() {
            @Override
            public boolean isValid() {
                return valid;
            }

            @Override
            public String validationDetail() {
                return detailText;
            }

            @Override
            public void writeMetrics(final JSONObject target, final Phase14FrameCollector collector)
                    throws JSONException {
                target.put("touchPredictionEnabled", enabled);
                target.put("rawMoveEventsDelivered", rawMoveEvents);
                target.put("batchedHistorySamples", batchedHistory);
                target.put("steadyDragFrames", steadyFrames);
                target.put("touchCallbacksPerFrame", callbacksPerFrame);
                target.put("dragEventToDrawLatencyP50Ms", latencyP50Ms);
                target.put("dragEventToDrawLatencyP95Ms", latencyP95Ms);
                target.put("effectiveVisualLeadP50Px", leadP50Px);
                target.put("effectiveVisualLeadP95Px", leadP95Px);
                target.put("effectiveLagReductionMs", lagReductionMs);
                target.put("holdResidualPredictionPx", (double) holdResidual);
                target.put("holdAssertFrames", holdSamples);
                target.put("measuredVelocityPxPerSec", mMeasuredVelocityPxPerSec);
                target.put("scrollDistancePx", scrollDistancePx);
            }
        };
    }

    static void injectTouch(
            final UiAutomation automation,
            final long downTimeMs,
            final long eventTimeMs,
            final int action,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTimeMs, eventTimeMs, action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            if (!automation.injectInputEvent(event, false)) {
                throw new IllegalStateException(
                        "UiAutomation rejected touch event action=" + action);
            }
        } finally {
            event.recycle();
        }
    }

    private static long eventTimeNanos(final MotionEvent event) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return event.getEventTimeNanos();
        }
        return event.getEventTime() * 1_000_000L;
    }

    public static final class TouchPredictionListView extends ListView<BaseAdapter> {
        private static final int SAMPLE_CAPACITY = 512;

        private Phase14TouchPredictionScenario mScenario;
        int mRawMoveEventsDelivered;
        int mBatchedHistorySamples;
        int mSteadyDragFrames;
        int mSteadyTouchCallbacks;
        private int mTouchCallbacksSinceLastDraw;
        private long mLatestMoveEventTimeNanos;
        private long[] mLatencyNanos = new long[SAMPLE_CAPACITY];
        private int mLatencyCount;
        private double[] mVisualLeadPx = new double[SAMPLE_CAPACITY];
        private int mLeadCount;

        public TouchPredictionListView(final Context context) {
            super(context);
        }

        public TouchPredictionListView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        public TouchPredictionListView(
                final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
        }

        void setScenario(final Phase14TouchPredictionScenario scenario) {
            mScenario = scenario;
        }

        void resetCounters() {
            mRawMoveEventsDelivered = 0;
            mBatchedHistorySamples = 0;
            mSteadyDragFrames = 0;
            mSteadyTouchCallbacks = 0;
            mTouchCallbacksSinceLastDraw = 0;
            mLatestMoveEventTimeNanos = 0L;
            mLatencyCount = 0;
            mLeadCount = 0;
        }

        @Override
        public boolean dispatchTouchEvent(final MotionEvent event) {
            if (mScenario != null && event != null) {
                final int phase = mScenario.currentPhase();
                if ((phase == PHASE_DRAG || phase == PHASE_STEADY_DRAG)
                        && event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    mRawMoveEventsDelivered++;
                    mBatchedHistorySamples += event.getHistorySize();
                    if (phase == PHASE_STEADY_DRAG) {
                        mTouchCallbacksSinceLastDraw++;
                    }
                    mLatestMoveEventTimeNanos = eventTimeNanos(event);
                }
            }
            return super.dispatchTouchEvent(event);
        }

        void onFramePreDraw() {
            if (mScenario == null) {
                return;
            }
            final int phase = mScenario.currentPhase();
            if (phase == PHASE_STEADY_DRAG) {
                mSteadyDragFrames++;
                mSteadyTouchCallbacks += mTouchCallbacksSinceLastDraw;
                mTouchCallbacksSinceLastDraw = 0;
                if (mLatestMoveEventTimeNanos > 0L) {
                    final long latency =
                            Math.max(0L, System.nanoTime() - mLatestMoveEventTimeNanos);
                    recordLatency(latency);
                }
                recordLead(Math.abs(getVisualDragPredictionOffsetPx()));
            } else if (phase == PHASE_HOLD_ASSERT || phase == PHASE_POST_UP) {
                mScenario.sampleHoldResidual();
            }
        }

        private void recordLatency(final long nanos) {
            if (mLatencyCount == mLatencyNanos.length) {
                mLatencyNanos = Arrays.copyOf(mLatencyNanos, mLatencyNanos.length * 2);
            }
            mLatencyNanos[mLatencyCount++] = nanos;
        }

        private void recordLead(final double leadPx) {
            if (mLeadCount == mVisualLeadPx.length) {
                mVisualLeadPx = Arrays.copyOf(mVisualLeadPx, mVisualLeadPx.length * 2);
            }
            mVisualLeadPx[mLeadCount++] = leadPx;
        }

        double latencyP50Ms() {
            if (mLatencyCount == 0) {
                return 0.0;
            }
            final long[] sorted = Arrays.copyOf(mLatencyNanos, mLatencyCount);
            Arrays.sort(sorted);
            return Phase14FrameCollector.percentileMs(sorted, mLatencyCount, 0.50);
        }

        double latencyP95Ms() {
            if (mLatencyCount == 0) {
                return 0.0;
            }
            final long[] sorted = Arrays.copyOf(mLatencyNanos, mLatencyCount);
            Arrays.sort(sorted);
            return Phase14FrameCollector.percentileMs(sorted, mLatencyCount, 0.95);
        }

        double visualLeadP50Px() {
            if (mLeadCount == 0) {
                return 0.0;
            }
            final double[] sorted = Arrays.copyOf(mVisualLeadPx, mLeadCount);
            Arrays.sort(sorted);
            return Phase14FrameCollector.percentileDouble(sorted, mLeadCount, 0.50);
        }

        double visualLeadP95Px() {
            if (mLeadCount == 0) {
                return 0.0;
            }
            final double[] sorted = Arrays.copyOf(mVisualLeadPx, mLeadCount);
            Arrays.sort(sorted);
            return Phase14FrameCollector.percentileDouble(sorted, mLeadCount, 0.95);
        }
    }

    private static final class TouchCardAdapter extends BaseAdapter {
        private final int mCount;
        private final int mCardHeightPx;

        TouchCardAdapter(final int count, final int cardHeightPx) {
            mCount = count;
            mCardHeightPx = cardHeightPx;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TouchCardView card =
                    convertView instanceof TouchCardView
                            ? (TouchCardView) convertView
                            : new TouchCardView(parent.getContext());
            card.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mCardHeightPx));
            card.bind(position);
            return card;
        }
    }

    public static final class TouchCardView extends View {
        private static final int[] PALETTE = {
            0xFF234E70, 0xFF2E6F5E, 0xFF7B3E4A, 0xFF4A4E69, 0xFF8C5A32, 0xFF355C7D
        };

        private final Paint mCardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mAccentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mRect = new RectF();
        private final RectF mBarRect = new RectF();
        private int mPosition;
        private String mTitle = "";

        public TouchCardView(final Context context) {
            super(context);
            init(context);
        }

        public TouchCardView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
            init(context);
        }

        public TouchCardView(final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
            init(context);
        }

        private void init(final Context context) {
            final float density = context.getResources().getDisplayMetrics().density;
            mCardPaint.setColor(0xFFF6F2EA);
            mLinePaint.setColor(0xFFD6CCB8);
            mLinePaint.setStrokeWidth(Math.max(1f, density));
            mTextPaint.setColor(Color.WHITE);
            mTextPaint.setTextSize(15f * density);
        }

        void bind(final int position) {
            mPosition = position;
            mAccentPaint.setColor(PALETTE[position % PALETTE.length]);
            mTitle = "Entry #" + position;
            invalidate();
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            final int w = getWidth();
            final int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            final float pad = 16f;
            mRect.set(pad, 8f, w - pad, h - 8f);
            canvas.drawRoundRect(mRect, 18f, 18f, mCardPaint);
            mBarRect.set(pad + 18f, 24f, w - pad - 18f, h * 0.56f);
            canvas.drawRoundRect(mBarRect, 12f, 12f, mAccentPaint);
            canvas.drawText(mTitle, pad + 36f, h * 0.42f, mTextPaint);
            final float fillRatio = 0.25f + ((mPosition * 17) % 65) / 100f;
            canvas.drawLine(
                    pad + 18f,
                    h * 0.78f,
                    pad + 18f + (w - 2f * pad - 36f) * fillRatio,
                    h * 0.78f,
                    mLinePaint);
        }
    }
}
