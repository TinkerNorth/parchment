// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.FrameMetrics;
import android.view.Window;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.FrameMetricsBuilder;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowWindow;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class Phase14ReportDrainTest
        implements Phase14AbBridge.Scenario, Phase14AbBridge.ScenarioOutcome {
    private final CountDownLatch mResume = new CountDownLatch(1);
    private HandlerThread mWorker;
    private Phase14AbBridge.Session mSession;
    private int mCleanups;
    private JSONObject mReport;

    private void queueLastCallback() throws Exception {
        ShadowLog.clear();
        final Phase14AbActivity activity = Robolectric.buildActivity(Phase14AbActivity.class).get();
        final Phase14AbBridge.TrialSpec spec =
                new Phase14AbBridge.TrialSpec(ViewsWorkload.DECK, "deck", "drain", 0, 0, false);
        mSession = new Phase14AbBridge.Session(activity, spec, this);
        ReflectionHelpers.setField(mSession, "mEnvironment", BenchmarkTelemetry.ENV_EMULATOR);
        final Phase14FrameCollector frames =
                ReflectionHelpers.getField(mSession, "mFrameCollector");
        frames.attach(activity.getWindow());
        mWorker = ReflectionHelpers.getField(frames, "mThread");
        final FrameMetrics last =
                new FrameMetricsBuilder()
                        .setMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP, 12L)
                        .setMetric(FrameMetrics.VSYNC_TIMESTAMP, 12L)
                        .setMetric(FrameMetrics.DRAW_DURATION, 5L)
                        .setMetric(FrameMetrics.DEADLINE, 9L)
                        .build();
        final CountDownLatch entered = new CountDownLatch(1);
        final Handler queue = new Handler(mWorker.getLooper());
        assertTrue(
                queue.post(() -> {
                    frames.recordSample(1, 5, 9, 0, 0, 0, 0, 0, 0, 0, 0);
                    entered.countDown();
                    try {
                        mResume.await(5, TimeUnit.SECONDS);
                    } catch (final InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }));
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        assertTrue(queue.post(() -> frames.onFrameMetricsAvailable(activity.getWindow(), last, 3)));
        mSession.beginMeasurement(1L);
        mSession.completeMeasurement(20L, this);
    }

    @After
    public void release() throws InterruptedException {
        mResume.countDown();
        if (mSession != null) {
            mSession.destroy();
            mWorker.join(5000L);
            assertFalse(mWorker.isAlive());
        }
    }

    @Test
    public void queuedListenerCallbackIsIncludedBeforeWindowAndStageAreWritten() throws Exception {
        queueLastCallback();
        idle(180);
        assertNull(mReport);
        assertEquals(0, mCleanups);
        mResume.countDown();
        mWorker.join(5000L);
        assertFalse(mWorker.isAlive());
        idle(10);
        assertTrue(mSession.awaitDone(0, TimeUnit.MILLISECONDS));
        mSession.rethrowIfFailed();
        assertEquals(2, mReport.getInt("frameCount"));
        assertEquals(2, mReport.getInt("dragFrameCount"));
        assertEquals(3, mReport.getInt("droppedFrames"));
        mSession.destroy();
        idle(2500);
        mSession.rethrowIfFailed();
        assertEquals(1, mCleanups);
    }

    @Test
    public void unresponsiveListenerFailsTheReportWithoutPublishingPartialMetrics()
            throws Exception {
        queueLastCallback();
        idle(2500);
        assertNull(mReport);
        assertTrue(mSession.awaitDone(0, TimeUnit.MILLISECONDS));
        assertThrows(IllegalStateException.class, mSession::rethrowIfFailed);
        assertTrue(
                ShadowLog.getLogsForTag(TrialLog.TAG).stream()
                        .anyMatch(item -> "FAILED drain report".equals(item.msg)));
        assertEquals(1, mCleanups);
    }

    @Test
    public void destroyingDuringDrainCleansUpExactlyOnce() throws Exception {
        queueLastCallback();
        idle(180);
        mSession.destroy();
        mSession.destroy();
        mResume.countDown();
        idle(2500);
        assertNull(mReport);
        assertEquals(1, mCleanups);
        assertTrue(mSession.awaitDone(0, TimeUnit.MILLISECONDS));
        assertThrows(IllegalStateException.class, mSession::rethrowIfFailed);
    }

    @Test
    public void destroyingBeforeDrainCleansUpExactlyOnce() throws Exception {
        queueLastCallback();
        idle(179);
        mSession.destroy();
        idle(2500);
        assertNull(mReport);
        assertTrue(mSession.awaitDone(0, TimeUnit.MILLISECONDS));
        assertThrows(IllegalStateException.class, mSession::rethrowIfFailed);
        assertEquals(1, mCleanups);
    }

    @Test
    public void interruptionFailsTheReportAndPreservesInterruptStatus() throws Exception {
        queueLastCallback();
        Thread.currentThread().interrupt();
        try {
            idle(180);
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        assertTrue(mSession.awaitDone(0, TimeUnit.MILLISECONDS));
        assertThrows(IllegalStateException.class, mSession::rethrowIfFailed);
        assertNull(mReport);
        assertEquals(1, mCleanups);
    }

    @Test
    @Config(shadows = {RejectingWindow.class, RejectingPhoneWindow.class})
    public void failedRegistrationStopsListenerThread() throws Exception {
        final Window window = ShadowWindow.create(RuntimeEnvironment.getApplication());
        final Phase14FrameCollector frames = new Phase14FrameCollector();
        final HandlerThread worker = ReflectionHelpers.getField(frames, "mThread");
        try {
            assertThrows(IllegalArgumentException.class, () -> frames.attach(window));
            worker.join(1000L);
            assertFalse(worker.isAlive());
        } finally {
            worker.quitSafely();
            worker.join(5000L);
        }
    }

    @Test
    public void failedUnregisterCannotPublishEvenAfterTheWorkerExits() throws Exception {
        final Window window = ShadowWindow.create(RuntimeEnvironment.getApplication());
        final Phase14FrameCollector collector = new Phase14FrameCollector();
        final HandlerThread worker = ReflectionHelpers.getField(collector, "mThread");
        final List<Boolean> results = new ArrayList<>();
        collector.attach(window);
        try {
            window.removeOnFrameMetricsAvailableListener(collector);
            collector.drainAfter(0, results::add);
        } finally {
            collector.detach();
            worker.join(5000L);
        }
        assertFalse(worker.isAlive());
        idle(2500);
        assertEquals(List.of(false), results);
    }

    @Test
    public void anotherRequestCannotReplaceThePendingReport() {
        final Phase14FrameCollector collector = new Phase14FrameCollector();
        final List<Boolean> results = new ArrayList<>();
        collector.drainAfter(180, results::add);
        assertThrows(IllegalStateException.class, () -> collector.drainAfter(0, results::add));
        assertTrue(results.isEmpty());
        idle(180);
        assertEquals(List.of(true), results);
    }

    @Test
    public void destroyAfterWorkerExitedBeforeCompletionReachesMain() throws Exception {
        queueLastCallback();
        idle(180);
        mResume.countDown();
        mWorker.join(5000L);
        assertFalse(mWorker.isAlive());
        mSession.destroy();
        idle(2500);
        assertNull(mReport);
        assertEquals(1, mCleanups);
        assertTrue(mSession.awaitDone(0, TimeUnit.MILLISECONDS));
        assertThrows(IllegalStateException.class, mSession::rethrowIfFailed);
    }

    @Test
    public void interruptAfterWorkerExitedBeforeCompletionReachesMain() throws Exception {
        queueLastCallback();
        idle(180);
        mResume.countDown();
        mWorker.join(5000L);
        assertFalse(mWorker.isAlive());
        Thread.currentThread().interrupt();
        try {
            idle(5);
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        assertNull(mReport);
        assertEquals(1, mCleanups);
        assertTrue(mSession.awaitDone(0, TimeUnit.MILLISECONDS));
        assertThrows(IllegalStateException.class, mSession::rethrowIfFailed);
    }

    @Test
    public void stalledInsideCollectorLockStillTimesOutAndOnlyDeliversOnce() throws Exception {
        final Window window = ShadowWindow.create(RuntimeEnvironment.getApplication());
        final Phase14FrameCollector collector = new Phase14FrameCollector();
        collector.attach(window);
        final HandlerThread worker = ReflectionHelpers.getField(collector, "mThread");
        final CountDownLatch entered = new CountDownLatch(1);
        final List<Boolean> results = new ArrayList<>();
        try {
            new Handler(worker.getLooper())
                    .post(() -> {
                        synchronized (collector) {
                            entered.countDown();
                            try {
                                mResume.await(10, TimeUnit.SECONDS);
                            } catch (final InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            }
                        }
                    });
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            collector.drainAfter(180, results::add);
            idle(2179);
            assertTrue(results.isEmpty());
            idle(1);
            assertEquals(List.of(false), results);
        } finally {
            mResume.countDown();
            collector.detach();
            worker.join(5000L);
        }
        idle(3000);
        assertFalse(worker.isAlive());
        assertEquals(List.of(false), results);
    }

    @Implements(className = "com.android.internal.policy.PhoneWindow", isInAndroidSdk = false)
    public static class RejectingPhoneWindow extends RejectingWindow {}

    @Implements(Window.class)
    public static class RejectingWindow extends ShadowWindow {
        @Implementation
        @Override
        protected void addOnFrameMetricsAvailableListener(
                final Window.OnFrameMetricsAvailableListener listener, final Handler handler) {
            throw new IllegalArgumentException("Registration failed");
        }
    }

    private static void idle(final long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    @Override
    public void cleanup() {
        mCleanups++;
    }

    @Override
    public boolean isValid() {
        return true;
    }

    @Override
    public String validationDetail() {
        return "";
    }

    @Override
    public void writeMetrics(final JSONObject target, final Phase14FrameCollector frames)
            throws JSONException {
        frames.writeIntervalMetrics(target, "drag", new long[] {1}, new long[] {20}, 1);
        mReport = target;
    }

    @Override
    public void mount(
            final Phase14AbBridge.Session session,
            final Phase14AbActivity activity,
            final FrameLayout root) {}

    @Override
    public void onFrame(final Phase14AbBridge.Session session, final long vsync) {}
}
