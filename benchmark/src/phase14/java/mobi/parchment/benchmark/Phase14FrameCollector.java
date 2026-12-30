// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.FrameMetrics;
import android.view.Window;
import java.util.Arrays;
import java.util.function.Consumer;
import org.json.JSONException;
import org.json.JSONObject;

final class Phase14FrameCollector implements Window.OnFrameMetricsAvailableListener {
    private static final int INITIAL_CAPACITY = 4096;
    private static final double NANOS_PER_MS = 1_000_000.0;

    private static final long DRAIN_TIMEOUT_MS = 2_000L;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final Runnable mBeginDrain = this::beginDrain;
    private final Runnable mTimeout = () -> completeDrain(false);
    private Consumer<Boolean> mPendingDrain;
    private final HandlerThread mThread =
            new HandlerThread("Phase14FrameMetrics") {
                @Override
                public void run() {
                    super.run();
                    // Shutdown drains every accepted immediate observer callback, even one
                    // still iterating the native frame buffers when the listener was removed.
                    mMain.post(() -> completeDrain(mWindow == null));
                }
            };
    private Window mWindow;

    private long[] mIntendedVsync = new long[INITIAL_CAPACITY];
    private long[] mTotal = new long[INITIAL_CAPACITY];
    private long[] mDeadline = new long[INITIAL_CAPACITY];
    private long[] mInput = new long[INITIAL_CAPACITY];
    private long[] mLayoutMeasure = new long[INITIAL_CAPACITY];
    private long[] mDraw = new long[INITIAL_CAPACITY];
    private long[] mSync = new long[INITIAL_CAPACITY];
    private long[] mCommandIssue = new long[INITIAL_CAPACITY];
    private long[] mGpu = new long[INITIAL_CAPACITY];
    private long[] mRenderThread = new long[INITIAL_CAPACITY];
    private int[] mDropped = new int[INITIAL_CAPACITY];
    private boolean[] mFirstDraw = new boolean[INITIAL_CAPACITY];
    private int mCount;

    void attach(final Window window) {
        if (mWindow != null) {
            return;
        }
        mThread.start();
        try {
            window.addOnFrameMetricsAvailableListener(this, new Handler(mThread.getLooper()));
            mWindow = window;
        } finally {
            if (mWindow == null) {
                mThread.quitSafely();
            }
        }
    }

    // Lifecycle operations and completion all run on the main looper. No report reads are
    // allowed on failure, including a timeout while a callback holds this collector's lock.
    void drainAfter(final long delayMillis, final Consumer<Boolean> completion) {
        if (mPendingDrain != null) {
            throw new IllegalStateException("Report already pending");
        }
        mPendingDrain = completion;
        if (delayMillis == 0) {
            beginDrain();
        } else if (!mMain.postDelayed(mBeginDrain, delayMillis)) {
            detach();
        }
    }

    private void beginDrain() {
        if (mWindow == null) {
            completeDrain(mThread.getState() == Thread.State.NEW);
        } else if (!stop()
                || Thread.currentThread().isInterrupted()
                || !mMain.postDelayed(mTimeout, DRAIN_TIMEOUT_MS)) {
            completeDrain(false);
        }
    }

    private void completeDrain(final boolean success) {
        final Consumer<Boolean> completion = mPendingDrain;
        if (completion != null) {
            mPendingDrain = null;
            mMain.removeCallbacks(mBeginDrain);
            mMain.removeCallbacks(mTimeout);
            completion.accept(success && !Thread.currentThread().isInterrupted());
        }
    }

    void detach() {
        if (mWindow != null) {
            stop();
        }
        completeDrain(false);
    }

    private boolean stop() {
        final boolean quitting;
        try {
            mWindow.removeOnFrameMetricsAvailableListener(this);
        } catch (final RuntimeException failure) {
            return false;
        } finally {
            mWindow = null;
            quitting = mThread.quitSafely();
        }
        return quitting;
    }

    @Override
    public synchronized void onFrameMetricsAvailable(
            final Window window, final FrameMetrics metrics, final int dropped) {
        final long intendedVsync = metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP);
        final long total = metrics.getMetric(FrameMetrics.TOTAL_DURATION);
        final long deadline = metrics.getMetric(FrameMetrics.DEADLINE);
        final long input = metrics.getMetric(FrameMetrics.INPUT_HANDLING_DURATION);
        final long layoutMeasure = metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION);
        final long draw = metrics.getMetric(FrameMetrics.DRAW_DURATION);
        final long sync = metrics.getMetric(FrameMetrics.SYNC_DURATION);
        final long commandIssue = metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION);
        final long swapBuffers = metrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION);
        final long gpu = metrics.getMetric(FrameMetrics.GPU_DURATION);
        final boolean firstDraw = metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) != 0L;
        final long renderThread =
                Math.max(0L, sync) + Math.max(0L, commandIssue) + Math.max(0L, swapBuffers);
        recordSample(
                intendedVsync,
                total,
                deadline,
                input,
                layoutMeasure,
                draw,
                sync,
                commandIssue,
                gpu,
                renderThread,
                dropped,
                firstDraw);
    }

    synchronized void recordSample(
            final long intendedVsync,
            final long total,
            final long deadline,
            final long input,
            final long layoutMeasure,
            final long draw,
            final long sync,
            final long commandIssue,
            final long gpu,
            final long renderThread,
            final int dropped) {
        recordSample(
                intendedVsync,
                total,
                deadline,
                input,
                layoutMeasure,
                draw,
                sync,
                commandIssue,
                gpu,
                renderThread,
                dropped,
                false);
    }

    synchronized void recordSample(
            final long intendedVsync,
            final long total,
            final long deadline,
            final long input,
            final long layoutMeasure,
            final long draw,
            final long sync,
            final long commandIssue,
            final long gpu,
            final long renderThread,
            final int dropped,
            final boolean firstDraw) {
        ensureCapacity(mCount + 1);
        mIntendedVsync[mCount] = intendedVsync;
        mTotal[mCount] = total;
        mDeadline[mCount] = deadline;
        mInput[mCount] = input;
        mLayoutMeasure[mCount] = layoutMeasure;
        mDraw[mCount] = draw;
        mSync[mCount] = sync;
        mCommandIssue[mCount] = commandIssue;
        mGpu[mCount] = gpu;
        mRenderThread[mCount] = renderThread;
        mDropped[mCount] = Math.max(0, dropped);
        mFirstDraw[mCount] = firstDraw;
        mCount++;
    }

    synchronized void writeWindowMetrics(
            final JSONObject target, final long startVsyncNanos, final long endVsyncNanos)
            throws JSONException {
        final long[] totals = new long[mCount];
        final long[] scratch = new long[mCount];
        int validCount = 0;
        int overrunCount = 0;
        int droppedFrames = 0;
        int invalidReports = 0;
        int firstDrawFrames = 0;
        for (int i = 0; i < mCount; i++) {
            if (mIntendedVsync[i] < startVsyncNanos || mIntendedVsync[i] > endVsyncNanos) {
                continue;
            }
            if (mFirstDraw[i]) {
                firstDrawFrames++;
                continue;
            }
            droppedFrames += mDropped[i];
            if (mDeadline[i] <= 0L || mTotal[i] <= 0L) {
                invalidReports++;
                continue;
            }
            totals[validCount++] = mTotal[i];
            if (mTotal[i] > mDeadline[i]) {
                overrunCount++;
            }
        }
        target.put("frameCount", validCount);
        target.put("firstDrawFrames", firstDrawFrames);
        target.put("droppedFrames", droppedFrames);
        target.put("invalidFrameReports", invalidReports);
        target.put("overrunCount", overrunCount);
        target.put(
                "missedDeadlineFraction",
                validCount > 0 ? (double) overrunCount / (double) validCount : 0.0);
        if (validCount == 0) {
            putNullFrameMetrics(target);
            return;
        }
        Arrays.sort(totals, 0, validCount);
        target.put("totalMsP50", percentileMs(totals, validCount, 0.50));
        target.put("totalMsP95", percentileMs(totals, validCount, 0.95));
        target.put("totalMsP99", percentileMs(totals, validCount, 0.99));
        target.put("totalMsMax", totals[validCount - 1] / NANOS_PER_MS);

        writePhasePercentiles(
                target, "inputMs", mInput, startVsyncNanos, endVsyncNanos, scratch, false);
        writePhasePercentiles(
                target,
                "layoutMeasureMs",
                mLayoutMeasure,
                startVsyncNanos,
                endVsyncNanos,
                scratch,
                target.optInt("schemaVersion") >= 2);
        writePhasePercentiles(
                target, "drawMs", mDraw, startVsyncNanos, endVsyncNanos, scratch, true);
        writePhasePercentiles(
                target, "syncMs", mSync, startVsyncNanos, endVsyncNanos, scratch, false);
        writePhasePercentiles(
                target,
                "commandIssueMs",
                mCommandIssue,
                startVsyncNanos,
                endVsyncNanos,
                scratch,
                false);
        writePhasePercentiles(target, "gpuMs", mGpu, startVsyncNanos, endVsyncNanos, scratch, true);
        writePhasePercentiles(
                target,
                "renderThreadMs",
                mRenderThread,
                startVsyncNanos,
                endVsyncNanos,
                scratch,
                false);
    }

    /** Aggregates a workload stage across all of its half-open vsync intervals. */
    synchronized void writeIntervalMetrics(
            final JSONObject target,
            final String prefix,
            final long[] starts,
            final long[] ends,
            final int count)
            throws JSONException {
        final long[] totals = new long[mCount];
        int matched = 0;
        for (int i = 0; i < mCount; i++) {
            if (mFirstDraw[i] || mDeadline[i] <= 0L || mTotal[i] <= 0L) {
                continue;
            }
            final long vsync = mIntendedVsync[i];
            for (int j = 0; j < count; j++) {
                if (vsync >= starts[j] && vsync < ends[j]) {
                    totals[matched++] = mTotal[i];
                    break;
                }
            }
        }
        Arrays.sort(totals, 0, matched);
        target.put(prefix + "FrameCount", matched);
        target.put(
                prefix + "TotalMsP50",
                matched == 0 ? JSONObject.NULL : percentileMs(totals, matched, 0.50));
        target.put(
                prefix + "TotalMsP95",
                matched == 0 ? JSONObject.NULL : percentileMs(totals, matched, 0.95));
        target.put(
                prefix + "TotalMsP99",
                matched == 0 ? JSONObject.NULL : percentileMs(totals, matched, 0.99));
        target.put(
                prefix + "TotalMsMax",
                matched == 0 ? JSONObject.NULL : totals[matched - 1] / NANOS_PER_MS);
    }

    synchronized void writeBurstSliceMetrics(
            final JSONObject target,
            final long[] burstStartNanos,
            final long[] burstEndNanos,
            final int burstCount,
            final int firstNFrames)
            throws JSONException {
        final long[] collected = new long[Math.max(1, burstCount * firstNFrames)];
        int totalFrames = 0;
        int overruns = 0;
        for (int b = 0; b < burstCount; b++) {
            final long start = burstStartNanos[b];
            final long end = burstEndNanos[b];
            int taken = 0;
            for (int i = 0; i < mCount && taken < firstNFrames; i++) {
                if (mIntendedVsync[i] < start || mIntendedVsync[i] > end) {
                    continue;
                }
                if (mFirstDraw[i] || mDeadline[i] <= 0L || mTotal[i] <= 0L) {
                    continue;
                }
                collected[totalFrames++] = mTotal[i];
                if (mTotal[i] > mDeadline[i]) {
                    overruns++;
                }
                taken++;
            }
        }
        target.put("burstFirst6FrameCount", totalFrames);
        target.put("burstFirst6Overruns", overruns);
        if (totalFrames == 0) {
            target.put("burstFirst6FramesP50Ms", JSONObject.NULL);
            target.put("burstFirst6FramesP95Ms", JSONObject.NULL);
            target.put("burstFirst6FramesMaxMs", JSONObject.NULL);
            return;
        }
        Arrays.sort(collected, 0, totalFrames);
        target.put("burstFirst6FramesP50Ms", percentileMs(collected, totalFrames, 0.50));
        target.put("burstFirst6FramesP95Ms", percentileMs(collected, totalFrames, 0.95));
        target.put("burstFirst6FramesMaxMs", collected[totalFrames - 1] / NANOS_PER_MS);
    }

    private void writePhasePercentiles(
            final JSONObject target,
            final String prefix,
            final long[] values,
            final long startVsyncNanos,
            final long endVsyncNanos,
            final long[] scratch,
            final boolean includeP99)
            throws JSONException {
        int count = 0;
        for (int i = 0; i < mCount; i++) {
            if (mIntendedVsync[i] >= startVsyncNanos
                    && mIntendedVsync[i] <= endVsyncNanos
                    && !mFirstDraw[i]
                    && mDeadline[i] > 0L
                    && mTotal[i] > 0L
                    && values[i] >= 0L) {
                scratch[count++] = values[i];
            }
        }
        if (count == 0) {
            target.put(prefix + "P50", JSONObject.NULL);
            target.put(prefix + "P95", JSONObject.NULL);
            if (includeP99) {
                target.put(prefix + "P99", JSONObject.NULL);
            }
            return;
        }
        Arrays.sort(scratch, 0, count);
        target.put(prefix + "P50", percentileMs(scratch, count, 0.50));
        target.put(prefix + "P95", percentileMs(scratch, count, 0.95));
        if (includeP99) {
            target.put(prefix + "P99", percentileMs(scratch, count, 0.99));
        }
    }

    private static void putNullFrameMetrics(final JSONObject target) throws JSONException {
        target.put("totalMsP50", JSONObject.NULL);
        target.put("totalMsP95", JSONObject.NULL);
        target.put("totalMsP99", JSONObject.NULL);
        target.put("totalMsMax", JSONObject.NULL);
        target.put("inputMsP50", JSONObject.NULL);
        target.put("inputMsP95", JSONObject.NULL);
        target.put("layoutMeasureMsP50", JSONObject.NULL);
        target.put("layoutMeasureMsP95", JSONObject.NULL);
        if (target.optInt("schemaVersion") >= 2) {
            target.put("layoutMeasureMsP99", JSONObject.NULL);
        }
        target.put("drawMsP50", JSONObject.NULL);
        target.put("drawMsP95", JSONObject.NULL);
        target.put("drawMsP99", JSONObject.NULL);
        target.put("syncMsP50", JSONObject.NULL);
        target.put("syncMsP95", JSONObject.NULL);
        target.put("commandIssueMsP50", JSONObject.NULL);
        target.put("commandIssueMsP95", JSONObject.NULL);
        target.put("gpuMsP50", JSONObject.NULL);
        target.put("gpuMsP95", JSONObject.NULL);
        target.put("gpuMsP99", JSONObject.NULL);
        target.put("renderThreadMsP50", JSONObject.NULL);
        target.put("renderThreadMsP95", JSONObject.NULL);
    }

    private void ensureCapacity(final int required) {
        if (required <= mIntendedVsync.length) {
            return;
        }
        final int next = Math.max(required, mIntendedVsync.length * 2);
        mIntendedVsync = Arrays.copyOf(mIntendedVsync, next);
        mTotal = Arrays.copyOf(mTotal, next);
        mDeadline = Arrays.copyOf(mDeadline, next);
        mInput = Arrays.copyOf(mInput, next);
        mLayoutMeasure = Arrays.copyOf(mLayoutMeasure, next);
        mDraw = Arrays.copyOf(mDraw, next);
        mSync = Arrays.copyOf(mSync, next);
        mCommandIssue = Arrays.copyOf(mCommandIssue, next);
        mGpu = Arrays.copyOf(mGpu, next);
        mRenderThread = Arrays.copyOf(mRenderThread, next);
        mDropped = Arrays.copyOf(mDropped, next);
        mFirstDraw = Arrays.copyOf(mFirstDraw, next);
    }

    static double percentileMs(final long[] sortedNanos, final int count, final double quantile) {
        if (count <= 0) {
            return 0.0;
        }
        final int rank = (int) Math.ceil(count * quantile);
        final int index = Math.max(0, Math.min(count - 1, rank - 1));
        return sortedNanos[index] / NANOS_PER_MS;
    }

    static double percentileDouble(
            final double[] sortedValues, final int count, final double quantile) {
        if (count <= 0) {
            return 0.0;
        }
        final int rank = (int) Math.ceil(count * quantile);
        final int index = Math.max(0, Math.min(count - 1, rank - 1));
        return sortedValues[index];
    }
}
