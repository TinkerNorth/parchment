// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.Build;
import android.view.MotionEvent;
import android.view.MotionPredictor;
import androidx.annotation.RequiresApi;

/**
 * Zero-allocation high-rate touch ingestion ring buffer and velocity-gated ephemeral visual drag
 * predictor.
 *
 * <p>Ingests historical and live single-pointer {@link MotionEvent} samples into a fixed-capacity
 * primitive ring buffer, feeds strictly advancing physical coordinate deltas into {@link
 * ScrollTrajectoryPredictor}, delegates API 34+ stylus prediction to {@link MotionPredictor} when
 * available, and computes bounded, deceleration-braked, headroom-clamped visual drag offsets.
 */
final class TouchPredictionController {

    static final int CAPACITY = 32;
    static final long DEFAULT_FRAME_INTERVAL_NANOS = 16_666_667L;
    static final long MAX_HORIZON_NANOS = 12_000_000L;
    static final double MAX_HORIZON_FRAME_MULTIPLIER = 1.25;
    static final double VELOCITY_GATE_LOW_DP_PER_SEC = 150.0;
    static final double VELOCITY_GATE_HIGH_DP_PER_SEC = 450.0;
    static final double DECEL_RESIDUAL_SNAP_DP = 2.0;

    private static final double VELOCITY_GATE_SPAN_DP_PER_SEC =
            VELOCITY_GATE_HIGH_DP_PER_SEC - VELOCITY_GATE_LOW_DP_PER_SEC;
    private static final double SECONDS_PER_NANO = 1e-9;
    private static final long NANOS_PER_MILLI = 1_000_000L;

    interface StylusPredictorBridge {
        boolean isPredictionAvailable(int deviceId, int source);

        void record(MotionEvent event);

        MotionEvent predict(long predictionTimeNanos);
    }

    private final Context mContext;
    private final long[] mTimeNanos = new long[CAPACITY];
    private final float[] mCoordPx = new float[CAPACITY];
    private int mHead;
    private int mCount;
    private int mActivePointerId = MotionEvent.INVALID_POINTER_ID;
    private long mLastSampleTimeNanos;
    private long mLastMovementTimeNanos;
    private float mLastCoordPx;
    private float mLastRawDeltaPx;
    private int mLastToolType = MotionEvent.TOOL_TYPE_UNKNOWN;
    private int mLastDeviceId = -1;
    private int mLastSource;
    private boolean mLastVertical;
    private boolean mHasSample;
    private boolean mHasMovement;
    private boolean mFedPredictor;
    private boolean mStylusStrokeActive;

    private StylusPredictorBridge mStylusPredictor;
    private boolean mStylusInitialized;

    TouchPredictionController(final Context context) {
        mContext = context;
    }

    /**
     * Records all historical and current samples from a single-pointer {@link MotionEvent} and
     * feeds strictly advancing non-zero physical deltas into {@code predictor}. Multi-pointer,
     * pointer-up, up, and cancel events immediately reset prediction state.
     */
    void recordMotionEvent(
            final MotionEvent event,
            final boolean vertical,
            final ScrollTrajectoryPredictor predictor) {
        if (event == null) {
            return;
        }
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            forwardTerminalOrTransitionStylusEvent(event);
            reset();
            return;
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN
                || action == MotionEvent.ACTION_POINTER_UP
                || event.getPointerCount() != 1) {
            forwardTerminalOrTransitionStylusEvent(event);
            reset();
            return;
        }

        final int pointerId = event.getPointerId(0);
        if (action == MotionEvent.ACTION_DOWN) {
            reset();
            mActivePointerId = pointerId;
        } else if (mActivePointerId == MotionEvent.INVALID_POINTER_ID) {
            mActivePointerId = pointerId;
        } else if (pointerId != mActivePointerId) {
            reset();
            mActivePointerId = pointerId;
        }

        final int toolType = event.getToolType(0);
        mLastToolType = toolType;
        mLastDeviceId = event.getDeviceId();
        mLastSource = event.getSource();
        mLastVertical = vertical;

        if (toolType == MotionEvent.TOOL_TYPE_STYLUS) {
            final StylusPredictorBridge stylus = ensureStylusPredictor();
            if (stylus != null && stylus.isPredictionAvailable(mLastDeviceId, mLastSource)) {
                stylus.record(event);
                mStylusStrokeActive = true;
            }
        }

        final int historySize = event.getHistorySize();
        for (int h = 0; h < historySize; h++) {
            final long sampleTimeNanos = extractHistoricalTimeNanos(event, h);
            final float sampleCoordPx =
                    vertical ? event.getHistoricalY(0, h) : event.getHistoricalX(0, h);
            ingestSample(sampleTimeNanos, sampleCoordPx, predictor);
        }
        final long currentTimeNanos = extractEventTimeNanos(event);
        final float currentCoordPx = vertical ? event.getY(0) : event.getX(0);
        ingestSample(currentTimeNanos, currentCoordPx, predictor);
    }

    /**
     * Returns whether no non-zero pointer movement has been observed within {@link
     * #MAX_HORIZON_NANOS} of {@code nowNanos} (including non-monotonic or overflowing timestamps).
     */
    boolean isHoldStale(final long nowNanos) {
        if (!mHasMovement || nowNanos < mLastMovementTimeNanos) {
            return true;
        }
        final long sinceMoveNanos = nowNanos - mLastMovementTimeNanos;
        return sinceMoveNanos < 0L || sinceMoveNanos > MAX_HORIZON_NANOS;
    }

    /**
     * Computes the bounded ephemeral visual drag prediction offset in physical screen pixels for
     * {@code presentationTimeNanos}.
     */
    float computePredictionOffset(
            final long frameTimeNanos,
            final long presentationTimeNanos,
            final long frameIntervalNanos,
            final float density,
            final ScrollTrajectoryPredictor predictor,
            final int remainingHeadroomPx,
            final int confirmedPhysicalDirection) {
        if (!mHasSample
                || !mHasMovement
                || predictor == null
                || !predictor.hasDragSample()
                || remainingHeadroomPx <= 0) {
            return 0f;
        }
        if (isHoldStale(mLastSampleTimeNanos)) {
            return 0f;
        }

        final long safeIntervalNanos =
                frameIntervalNanos > 0L ? frameIntervalNanos : DEFAULT_FRAME_INTERVAL_NANOS;
        if (frameTimeNanos >= mLastMovementTimeNanos) {
            final long sinceMoveNanos = frameTimeNanos - mLastMovementTimeNanos;
            if (sinceMoveNanos < 0L || sinceMoveNanos > MAX_HORIZON_NANOS) {
                return 0f;
            }
        } else {
            final long postVsyncLeadNanos = mLastMovementTimeNanos - frameTimeNanos;
            if (postVsyncLeadNanos < 0L || postVsyncLeadNanos > safeIntervalNanos) {
                return 0f;
            }
        }
        final long maxHorizonNanos = computeMaxHorizonNanos(safeIntervalNanos);
        if (presentationTimeNanos <= mLastSampleTimeNanos) {
            return 0f;
        }
        final long rawDtNanos = presentationTimeNanos - mLastSampleTimeNanos;
        if (rawDtNanos < 0L || rawDtNanos > ScrollTrajectoryPredictor.MAX_DT_NANOS) {
            return 0f;
        }
        final long dtNanos = Math.min(rawDtNanos, maxHorizonNanos);

        final double vPx = predictor.dragVelocityPxPerSec();
        final double aPx = predictor.dragAccelerationPxPerSecSq();
        if (!Double.isFinite(vPx) || !Double.isFinite(aPx) || vPx == 0.0) {
            return 0f;
        }
        if (predictor.shouldCancelOnReversal()) {
            return 0f;
        }
        if (mLastRawDeltaPx != 0f && ((double) mLastRawDeltaPx) * vPx < 0.0) {
            return 0f;
        }
        final int velocityDir = vPx > 0.0 ? 1 : -1;
        if (confirmedPhysicalDirection != 0
                && Integer.signum(confirmedPhysicalDirection) != velocityDir) {
            return 0f;
        }

        final float safeDensity = (density > 0f && Float.isFinite(density)) ? density : 1f;
        final double vDp = Math.abs(vPx) / (double) safeDensity;
        final double gain = velocityGateGain(vDp);
        if (gain <= 0.0) {
            return 0f;
        }

        double stylusDeltaPx = Double.NaN;
        if (mLastToolType == MotionEvent.TOOL_TYPE_STYLUS) {
            final StylusPredictorBridge stylus = ensureStylusPredictor();
            if (stylus != null && stylus.isPredictionAvailable(mLastDeviceId, mLastSource)) {
                final long targetTimeNanos = safeAddNanos(mLastSampleTimeNanos, dtNanos);
                final MotionEvent predicted = stylus.predict(targetTimeNanos);
                try {
                    if (predicted != null && predicted.getPointerCount() > 0) {
                        final float predictedCoord =
                                mLastVertical ? predicted.getY(0) : predicted.getX(0);
                        if (Float.isFinite(predictedCoord)) {
                            final double candidateDelta =
                                    (double) predictedCoord - (double) mLastCoordPx;
                            if (candidateDelta * vPx <= 0.0) {
                                return 0f;
                            }
                            stylusDeltaPx = candidateDelta;
                        }
                    }
                } finally {
                    if (predicted != null) {
                        predicted.recycle();
                    }
                }
            }
        }

        final boolean useStylusDelta = Double.isFinite(stylusDeltaPx);
        double dtSec = dtNanos * SECONDS_PER_NANO;
        final double rawPx;
        if (vPx * aPx < 0.0) {
            final double tStop = -vPx / aPx;
            if (tStop <= 0.0) {
                return 0f;
            }
            dtSec = Math.min(dtSec, tStop);
            final double brake = Math.max(0.0, 1.0 - (Math.abs(aPx) * dtSec) / Math.abs(vPx));
            if (useStylusDelta) {
                rawPx = stylusDeltaPx * gain * brake;
            } else {
                rawPx = (vPx * dtSec + 0.5 * aPx * dtSec * dtSec) * gain * brake;
            }
            if (Math.abs(rawPx) < DECEL_RESIDUAL_SNAP_DP * (double) safeDensity) {
                return 0f;
            }
        } else {
            rawPx = useStylusDelta ? (stylusDeltaPx * gain) : (vPx * dtSec * gain);
        }

        if (!Double.isFinite(rawPx) || rawPx == 0.0) {
            return 0f;
        }
        final double maxMag = (double) remainingHeadroomPx;
        final double clamped = rawPx > 0.0 ? Math.min(rawPx, maxMag) : Math.max(rawPx, -maxMag);
        final float result = (float) clamped;
        if (!Float.isFinite(result) || result == 0f) {
            return 0f;
        }
        return result;
    }

    /** Clears active gesture samples and prediction state without discarding lazy caches. */
    void reset() {
        mHead = 0;
        mCount = 0;
        mActivePointerId = MotionEvent.INVALID_POINTER_ID;
        mLastSampleTimeNanos = 0L;
        mLastMovementTimeNanos = 0L;
        mLastCoordPx = 0f;
        mLastRawDeltaPx = 0f;
        mLastToolType = MotionEvent.TOOL_TYPE_UNKNOWN;
        mLastDeviceId = -1;
        mLastSource = 0;
        mHasSample = false;
        mHasMovement = false;
        mFedPredictor = false;
        mStylusStrokeActive = false;
    }

    boolean hasSample() {
        return mHasSample;
    }

    boolean hasFedPredictor() {
        return mFedPredictor;
    }

    int sampleCount() {
        return mCount;
    }

    long lastSampleTimeNanos() {
        return mLastSampleTimeNanos;
    }

    float lastCoordPx() {
        return mLastCoordPx;
    }

    float lastRawDeltaPx() {
        return mLastRawDeltaPx;
    }

    int lastToolType() {
        return mLastToolType;
    }

    long sampleTimeNanosAt(final int oldestIndex) {
        if (oldestIndex < 0 || oldestIndex >= mCount) {
            throw new IndexOutOfBoundsException("index=" + oldestIndex + ", count=" + mCount);
        }
        final int start = (mHead - mCount + CAPACITY) & (CAPACITY - 1);
        return mTimeNanos[(start + oldestIndex) & (CAPACITY - 1)];
    }

    float sampleCoordPxAt(final int oldestIndex) {
        if (oldestIndex < 0 || oldestIndex >= mCount) {
            throw new IndexOutOfBoundsException("index=" + oldestIndex + ", count=" + mCount);
        }
        final int start = (mHead - mCount + CAPACITY) & (CAPACITY - 1);
        return mCoordPx[(start + oldestIndex) & (CAPACITY - 1)];
    }

    boolean isStylusPredictorInstantiated() {
        return mStylusPredictor != null;
    }

    void setStylusPredictorForTest(final StylusPredictorBridge bridge) {
        mStylusPredictor = bridge;
        mStylusInitialized = true;
    }

    static long computeMaxHorizonNanos(final long frameIntervalNanos) {
        final long safeInterval =
                frameIntervalNanos > 0L ? frameIntervalNanos : DEFAULT_FRAME_INTERVAL_NANOS;
        final long scaledInterval =
                Math.round(MAX_HORIZON_FRAME_MULTIPLIER * (double) safeInterval);
        return Math.min(MAX_HORIZON_NANOS, scaledInterval);
    }

    static double velocityGateGain(final double speedDpPerSec) {
        if (!Double.isFinite(speedDpPerSec) || speedDpPerSec <= VELOCITY_GATE_LOW_DP_PER_SEC) {
            return 0.0;
        }
        if (speedDpPerSec >= VELOCITY_GATE_HIGH_DP_PER_SEC) {
            return 1.0;
        }
        final double u =
                (speedDpPerSec - VELOCITY_GATE_LOW_DP_PER_SEC) / VELOCITY_GATE_SPAN_DP_PER_SEC;
        return u * u * (3.0 - 2.0 * u);
    }

    static long safeAddNanos(final long base, final long delta) {
        if (delta <= 0L) {
            return base;
        }
        if (base > Long.MAX_VALUE - delta) {
            return Long.MAX_VALUE;
        }
        return base + delta;
    }

    private void ingestSample(
            final long timeNanos, final float coordPx, final ScrollTrajectoryPredictor predictor) {
        if (!Float.isFinite(coordPx)) {
            return;
        }
        if (!mHasSample) {
            pushSample(timeNanos, coordPx);
            mHasSample = true;
            mHasMovement = false;
            mLastSampleTimeNanos = timeNanos;
            mLastMovementTimeNanos = 0L;
            mLastCoordPx = coordPx;
            mLastRawDeltaPx = 0f;
            return;
        }
        if (timeNanos <= mLastSampleTimeNanos) {
            return;
        }
        final float deltaPx = coordPx - mLastCoordPx;
        pushSample(timeNanos, coordPx);
        mLastSampleTimeNanos = timeNanos;
        mLastCoordPx = coordPx;
        mLastRawDeltaPx = deltaPx;
        if (deltaPx != 0f) {
            mLastMovementTimeNanos = timeNanos;
            mHasMovement = true;
            if (predictor != null) {
                predictor.observeDrag((double) deltaPx, timeNanos);
                mFedPredictor = true;
            }
        }
    }

    private void pushSample(final long timeNanos, final float coordPx) {
        mTimeNanos[mHead] = timeNanos;
        mCoordPx[mHead] = coordPx;
        mHead = (mHead + 1) & (CAPACITY - 1);
        if (mCount < CAPACITY) {
            mCount++;
        }
    }

    private void forwardTerminalOrTransitionStylusEvent(final MotionEvent event) {
        if (mStylusStrokeActive && mStylusPredictor != null) {
            if (mStylusPredictor.isPredictionAvailable(mLastDeviceId, mLastSource)) {
                mStylusPredictor.record(event);
            }
            return;
        }
        if (hasStylusPointer(event)) {
            final StylusPredictorBridge stylus = ensureStylusPredictor();
            if (stylus != null
                    && stylus.isPredictionAvailable(event.getDeviceId(), event.getSource())) {
                stylus.record(event);
            }
        }
    }

    private static boolean hasStylusPointer(final MotionEvent event) {
        final int pointerCount = event.getPointerCount();
        for (int index = 0; index < pointerCount; index++) {
            if (event.getToolType(index) == MotionEvent.TOOL_TYPE_STYLUS) {
                return true;
            }
        }
        return false;
    }

    private StylusPredictorBridge ensureStylusPredictor() {
        if (mStylusInitialized) {
            return mStylusPredictor;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || mContext == null) {
            return null;
        }
        mStylusInitialized = true;
        mStylusPredictor = Api34StylusPredictor.create(mContext);
        return mStylusPredictor;
    }

    private static long extractHistoricalTimeNanos(final MotionEvent event, final int pos) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return Api34TouchTime.getHistoricalEventTimeNanos(event, pos);
        }
        return safeMillisToNanos(event.getHistoricalEventTime(pos));
    }

    private static long extractEventTimeNanos(final MotionEvent event) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return Api34TouchTime.getEventTimeNanos(event);
        }
        return safeMillisToNanos(event.getEventTime());
    }

    private static long safeMillisToNanos(final long millis) {
        if (millis <= 0L) {
            return 0L;
        }
        if (millis > Long.MAX_VALUE / NANOS_PER_MILLI) {
            return Long.MAX_VALUE;
        }
        return millis * NANOS_PER_MILLI;
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private static final class Api34TouchTime {
        private Api34TouchTime() {}

        static long getHistoricalEventTimeNanos(final MotionEvent event, final int pos) {
            return event.getHistoricalEventTimeNanos(pos);
        }

        static long getEventTimeNanos(final MotionEvent event) {
            return event.getEventTimeNanos();
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private static final class Api34StylusPredictor implements StylusPredictorBridge {
        private final MotionPredictor mPredictor;

        private Api34StylusPredictor(final MotionPredictor predictor) {
            mPredictor = predictor;
        }

        static StylusPredictorBridge create(final Context context) {
            try {
                return new Api34StylusPredictor(new MotionPredictor(context));
            } catch (final RuntimeException ignored) {
                return null;
            }
        }

        @Override
        public boolean isPredictionAvailable(final int deviceId, final int source) {
            try {
                return mPredictor.isPredictionAvailable(deviceId, source);
            } catch (final RuntimeException ignored) {
                return false;
            }
        }

        @Override
        public void record(final MotionEvent event) {
            try {
                mPredictor.record(event);
            } catch (final RuntimeException ignored) {
                // Ignore platform predictor errors and fall back to Kalman velocity prediction.
            }
        }

        @Override
        public MotionEvent predict(final long predictionTimeNanos) {
            try {
                return mPredictor.predict(predictionTimeNanos);
            } catch (final RuntimeException ignored) {
                return null;
            }
        }
    }
}
