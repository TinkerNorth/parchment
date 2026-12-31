// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.FrameMetrics;
import android.view.MotionEvent;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.FrameMetricsBuilder;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class BenchmarkActivityDrainTest {
    private final CountDownLatch mResume = new CountDownLatch(1);
    private ActivityController<BenchmarkActivity> mController;
    private HandlerThread mWorker;
    private FrameSamples mFrames;
    private long mStart;

    private void holdLastReport(final boolean suite) throws Exception {
        holdLastReport(suite, false);
    }

    private void holdLastReport(final boolean suite, final boolean drag) throws Exception {
        ShadowLog.clear();
        final Intent intent =
                new Intent(RuntimeEnvironment.getApplication(), BenchmarkActivity.class)
                        .putExtra("token", "arrival")
                        .putExtra("engine", "parchment")
                        .putExtra("workload", suite ? "resize-lane-boundary" : "steady")
                        .putExtra("suite_mode", suite)
                        .putExtra("content_profile", "fixed")
                        .putExtra("layout_direction", "ltr")
                        .putExtra("font_scale", 1.0f)
                        .putExtra("run_kind", "warm")
                        .putExtra("iteration", 0)
                        .putExtra("order_index", 0);
        if (!suite) intent.putExtra("paired_arm", "foreground");
        if (drag) intent.putExtra("workload", "systemDrag").putExtra("phase_probe", true);
        mController = Robolectric.buildActivity(BenchmarkActivity.class, intent).setup().visible();
        final BenchmarkActivity activity = mController.get();
        mFrames = ReflectionHelpers.getField(activity, "mFrames");
        mWorker = ReflectionHelpers.getField(mFrames, "mThread");
        final Handler queue = new Handler(mWorker.getLooper());
        final CountDownLatch paused = new CountDownLatch(1);
        assertThat(
                        queue.post(() -> {
                            paused.countDown();
                            try {
                                mResume.await(10, TimeUnit.SECONDS);
                            } catch (final InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            }
                        }))
                .isTrue();
        assertThat(paused.await(5, TimeUnit.SECONDS)).isTrue();
        if (drag) releaseDrag(activity);
        // Stop at the final gesture before advancing through the 160 ms grace period.
        BenchmarkActivityDriver.advanceToLastFrame(activity);
        mStart = ReflectionHelpers.getField(activity, "mStart");
        final long end = ReflectionHelpers.getField(activity, "mEnd");
        assertThat(end).isGreaterThan(mStart);
        final FrameMetrics first = frame(mStart);
        final FrameMetrics last = frame(end);
        mFrames.onFrameMetricsAvailable(activity.getWindow(), first, 0);
        assertThat(queue.post(() -> mFrames.onFrameMetricsAvailable(activity.getWindow(), last, 3)))
                .isTrue();
        idle(200);
    }

    private static FrameMetrics frame(final long time) throws Exception {
        return new FrameMetricsBuilder()
                .setMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP, time)
                .setMetric(FrameMetrics.VSYNC_TIMESTAMP, time)
                .setMetric(FrameMetrics.DRAW_DURATION, 5L)
                .setMetric(FrameMetrics.DEADLINE, 9L)
                .build();
    }

    private static void idle(final int ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    private static long results() {
        return ShadowLog.getLogsForTag(TrialLog.TAG).stream()
                .filter(log ->
                        log.msg.startsWith("RESULT arrival ")
                                || log.msg.startsWith("SUITE_RESULT arrival "))
                .count();
    }

    private void resume() throws Exception {
        mResume.countDown();
        mWorker.join(5000);
        assertThat(mWorker.isAlive()).isFalse();
        idle(20);
    }

    @After
    public void close() throws Exception {
        mResume.countDown();
        if (mController != null) mController.destroy();
        if (mWorker != null) mWorker.join(5000);
    }

    @Test
    public void pairedReportIncludesTheLastQueuedLoss() throws Exception {
        holdLastReport(false);
        assertThat(results()).isZero();
        resume();
        assertThat(results()).isOne();
        assertThat(mController.get().awaitInputResult(0, TimeUnit.SECONDS)).isTrue();
        final String prefix = "RESULT arrival ";
        final String raw =
                ShadowLog.getLogsForTag(TrialLog.TAG).stream()
                        .map(log -> log.msg)
                        .filter(line -> line.startsWith(prefix))
                        .findFirst()
                        .orElseThrow();
        final JSONObject row = new JSONObject(raw.substring(prefix.length()));
        assertThat(row.getString("paired_arm")).isEqualTo("foreground");
        assertThat(row.getInt("frames")).isEqualTo(2);
        assertThat(row.getInt("dropped_reports")).isEqualTo(3);
    }

    @Test
    public void inputWaiterReceivesSuccessAfterPublication() throws Exception {
        checkInputResult(true);
    }

    @Test
    public void inputWaiterRejectsACompletedDrainWhoseReportFailed() throws Exception {
        checkInputResult(false);
    }

    private void checkInputResult(final boolean publish) throws Exception {
        // Keep Choreographer from running through the input timeout before the test can send UP.
        final boolean paused = ShadowChoreographer.isPaused();
        ShadowChoreographer.setPaused(true);
        try {
            holdLastReport(false, true);
        } finally {
            ShadowChoreographer.setPaused(paused);
        }
        final BenchmarkActivity activity = mController.get();
        // Requesting a page snapshot of a list forces a failure during reporting.
        if (!publish) activity.getIntent().putExtra("page_control", true);
        final CountDownLatch started = new CountDownLatch(1);
        final FutureTask<Boolean> waiter =
                new FutureTask<>(() -> {
                    started.countDown();
                    return activity.awaitInputResult(10, TimeUnit.SECONDS);
                });
        new Thread(waiter).start();
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(activity.mInputDone.getCount()).isOne();
        assertThat(waiter.isDone()).isFalse();
        resume();
        assertThat(waiter.get(5, TimeUnit.SECONDS)).isEqualTo(publish);
        assertThat(results()).isEqualTo(publish ? 1L : 0L);
        if (!publish) {
            assertThat(ShadowLog.getLogsForTag(TrialLog.TAG))
                    .anyMatch(item -> item.msg.equals("FAILED arrival report"));
        }
    }

    private static void releaseDrag(final BenchmarkActivity activity) {
        for (int i = 0; i < 140 && activity.mInputReady.getCount() != 0; i++) idle(16);
        assertThat(activity.mInputReady.getCount()).isZero();
        final long down = SystemClock.uptimeMillis();
        final int[] origin = activity.mInputOrigin;
        for (final int action :
                new int[] {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP
                }) {
            final int x = origin[0] - (action == MotionEvent.ACTION_DOWN ? 0 : 48);
            final MotionEvent event =
                    MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, origin[1], 0);
            try {
                activity.dispatchTouchEvent(event);
            } finally {
                event.recycle();
            }
            idle(16);
        }
    }

    @Test
    public void releaseSuiteWaitsForTheLastQueuedCallback() throws Exception {
        holdLastReport(true);
        assertThat(results()).isZero();
        resume();
        assertThat(results()).isOne();
        assertThat(mController.get().mInputDone.getCount()).isZero();
        final JSONObject row = new JSONObject();
        final long end = ReflectionHelpers.getField(mController.get(), "mEnd");
        mFrames.report(row, mStart, end);
        // Host suite results omit Android metrics. Exercise the device writer on this same window.
        final BenchmarkRecord.Builder builder = recordBuilder();
        ReleaseSuiteRunner.attachAndroidFrameMetrics(builder, mFrames, mStart, end);
        assertThat(builder.build().toJson().getInt("droppedFrames")).isEqualTo(3);
        assertThat(row.getInt("frames")).isEqualTo(2);
        assertThat(row.getInt("dropped_reports")).isEqualTo(3);
    }

    @Test
    public void stalledReleaseSuiteDoesNotPublish() throws Exception {
        holdLastReport(true);
        idle(2500);
        assertThat(mController.get().mInputDone.getCount()).isZero();
        assertThat(results()).isZero();
        resume();
        assertThat(results()).isZero();
    }

    @Test
    public void destroyingTheActivityCancelsLatePublication() throws Exception {
        holdLastReport(false);
        final BenchmarkActivity activity = mController.get();
        mController.destroy();
        mController = null;
        resume();
        assertThat(results()).isZero();
        assertThat(activity.mInputDone.getCount()).isZero();
        assertThat(activity.awaitInputResult(0, TimeUnit.SECONDS)).isFalse();
    }

    @Test
    public void aValidFrameCannotHideAnInvalidDeadlineInsideTheWindow() throws Exception {
        final FrameSamples frames = new FrameSamples();
        final BenchmarkRecord.Builder builder = recordBuilder();
        final FrameMetrics invalid =
                new FrameMetricsBuilder()
                        .setMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP, 21L)
                        .setMetric(FrameMetrics.VSYNC_TIMESTAMP, 21L)
                        .setMetric(FrameMetrics.DRAW_DURATION, 5L)
                        .setMetric(FrameMetrics.DEADLINE, 0L)
                        .build();
        frames.onFrameMetricsAvailable(null, frame(15L), 0);
        frames.onFrameMetricsAvailable(null, invalid, 0);
        ReleaseSuiteRunner.attachAndroidFrameMetrics(builder, frames, 10L, 20L);
        assertThatThrownBy(() ->
                        ReleaseSuiteRunner.attachAndroidFrameMetrics(builder, frames, 10L, 21L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("invalid");
    }

    private static BenchmarkRecord.Builder recordBuilder() {
        return BenchmarkRecord.builder(
                ReleaseSuiteConfig.builder(
                                ReleaseSuiteConfig.Workload.DRAG_REVERSAL,
                                ReleaseSuiteConfig.Engine.PARCHMENT)
                        .runKind(ReleaseSuiteConfig.RunKind.WARM)
                        .iteration(0)
                        .orderIndex(0)
                        .build());
    }
}
