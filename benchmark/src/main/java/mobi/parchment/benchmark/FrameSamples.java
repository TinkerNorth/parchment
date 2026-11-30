// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.view.FrameMetrics;
import android.view.Window;
import java.util.Arrays;
import org.json.JSONException;
import org.json.JSONObject;

final class FrameSamples implements Window.OnFrameMetricsAvailableListener {
    private final long[] mDurations = new long[2048];
    private final long[] mDeadlines = new long[2048];
    private final long[] mVsync = new long[2048];
    private int mCount;
    private final int[] mDropped = new int[2048];

    @Override
    public synchronized void onFrameMetricsAvailable(
            final Window window, final FrameMetrics metrics, final int dropped) {

        if (mCount == mDurations.length) throw new IllegalStateException("Frame buffer exhausted");
        mDropped[mCount] = dropped;
        mVsync[mCount] = metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP);
        mDurations[mCount] = metrics.getMetric(FrameMetrics.TOTAL_DURATION);
        mDeadlines[mCount] = metrics.getMetric(FrameMetrics.DEADLINE);
        mCount++;
    }

    synchronized void report(final JSONObject result, final long start, final long end)
            throws JSONException {
        final long[] sample = new long[mCount];
        final long[] overruns = new long[mCount];
        int count = 0;
        int missed = 0;
        int overTwenty = 0;
        int dropped = 0;
        int invalid = 0;
        for (int i = 0; i < mCount; i++) {
            if (mVsync[i] < start || mVsync[i] > end) continue;
            dropped += mDropped[i];
            if (mDeadlines[i] <= 0 || mDurations[i] <= 0) {
                invalid++;
                continue;
            }
            overruns[count] = Math.max(0, mDurations[i] - mDeadlines[i]);
            sample[count++] = mDurations[i];
            if (mDurations[i] > mDeadlines[i]) missed++;
            if (mDurations[i] > 20000000) overTwenty++;
        }
        result.put("frames", count);
        result.put("invalid_reports", invalid);
        result.put("dropped_reports", dropped);
        if (count == 0) return;
        Arrays.sort(sample, 0, count);
        Arrays.sort(overruns, 0, count);
        result.put("positive_overrun_p95_ms", percentile(overruns, count, 0.95));
        result.put("positive_overrun_p99_ms", percentile(overruns, count, 0.99));
        result.put("missed_deadline_fraction", (double) missed / count);
        result.put("missed_deadline", missed);
        result.put("over_20ms", overTwenty);
        result.put("p50_ms", percentile(sample, count, 0.50));
        result.put("p95_ms", percentile(sample, count, 0.95));
        result.put("p99_ms", percentile(sample, count, 0.99));
    }

    private static double percentile(final long[] sample, final int count, final double quantile) {
        final int rank = (int) Math.ceil(count * quantile);
        return sample[rank - 1] / 1000000.0;
    }
}
