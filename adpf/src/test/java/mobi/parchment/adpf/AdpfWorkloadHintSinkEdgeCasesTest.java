// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.adpf;

import static org.assertj.core.api.Assertions.assertThat;

import android.os.Build;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import mobi.parchment.widget.adapterview.WorkloadHintSink;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * Pure-JVM edge-case and concurrency tests for {@link AdpfWorkloadHintSink} covering {@link
 * AdpfWorkloadHintSink#RESULT_INVALID_HANDLE} terminal closure, null/zero guard paths, double
 * close, and deterministic lock-handoff races between {@code dispatch()} and {@code close()}.
 */
public final class AdpfWorkloadHintSinkEdgeCasesTest {

    @Before
    public void setUp() {
        AdpfNativeBridge.resetNativeLoadStateForTest();
    }

    @After
    public void tearDown() {
        AdpfNativeBridge.resetNativeLoadStateForTest();
    }

    @Test
    public void nullOpsAndZeroHandleGuardsProduceInactiveNoOpSinks() {
        final RecordingClock clock = new RecordingClock(1_000L);
        final RecordingOps ops = new RecordingOps(0x1234L);

        assertThat(AdpfWorkloadHintSink.isAvailable(Build.VERSION_CODES.BAKLAVA, null)).isFalse();

        final AdpfWorkloadHintSink nullOpsSink =
                AdpfWorkloadHintSink.create(Build.VERSION_CODES.BAKLAVA, null, clock);
        assertThat(nullOpsSink.isActive()).isFalse();
        nullOpsSink.notifyWorkloadIncrease(true, true, WorkloadHintSink.Reason.TOUCH_DOWN);
        nullOpsSink.close();
        assertThat(nullOpsSink.getDispatchedHintCount()).isZero();

        final AdpfWorkloadHintSink zeroHandleSink = new AdpfWorkloadHintSink(ops, 0L, clock);
        assertThat(zeroHandleSink.isActive()).isFalse();
        zeroHandleSink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        zeroHandleSink.close();
        zeroHandleSink.close();
        assertThat(ops.mNotifyCalls).isEmpty();
        assertThat(ops.mClosedHandles).isEmpty();
    }

    @Test
    public void invalidHandleTransitionsToClosedImmediatelyAndShortCircuitsSubsequentHints() {
        final RecordingOps ops = new RecordingOps(0xCAFE0001L);
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_INVALID_HANDLE;
        final RecordingClock clock = new RecordingClock(10_000L);

        final AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(Build.VERSION_CODES.BAKLAVA, ops, clock);
        assertThat(sink.isActive()).isTrue();

        sink.notifyWorkloadIncrease(true, true, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.isActive()).isFalse();
        assertThat(sink.getDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getAcceptedHintCount()).isZero();
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_INVALID_HANDLE);
        assertThat(ops.mClosedHandles).containsExactly(0xCAFE0001L);

        // Subsequent hints short-circuit without calling native; explicit close() never
        // double-closes.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
        sink.close();
        sink.close();
        assertThat(sink.getDispatchedHintCount()).isEqualTo(1);
        assertThat(ops.mNotifyCalls).hasSize(1);
        assertThat(ops.mClosedHandles).containsExactly(0xCAFE0001L);
    }

    @Test
    public void invalidHandleInCpuOnlyStateAlsoClosesSessionCleanly() {
        final RecordingOps ops = new RecordingOps(0xCAFE0002L);
        final RecordingClock clock = new RecordingClock(20_000L);

        final AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(Build.VERSION_CODES.BAKLAVA, ops, clock);

        // Downgrade ALL_ENABLED -> CPU_ONLY first.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED;
        sink.notifyGpuWorkloadIncrease(true, 8_000_000L);
        assertThat(sink.isActive()).isTrue();
        assertThat(ops.mClosedHandles).isEmpty();

        // CPU hint returning RESULT_INVALID_HANDLE closes session immediately.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_INVALID_HANDLE;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
        assertThat(sink.isActive()).isFalse();
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_INVALID_HANDLE);
        assertThat(ops.mClosedHandles).containsExactly(0xCAFE0002L);

        sink.close();
        assertThat(ops.mClosedHandles).containsExactly(0xCAFE0002L);
    }

    @Test
    public void doubleCloseReleasesHandleExactlyOnce() {
        final RecordingOps ops = new RecordingOps(0xABCDL);
        final AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(
                        Build.VERSION_CODES.BAKLAVA, ops, new RecordingClock(0L));
        assertThat(sink.isActive()).isTrue();

        sink.close();
        sink.close();
        assertThat(sink.isActive()).isFalse();
        assertThat(ops.mClosedHandles).containsExactly(0xABCDL);
    }

    @Test
    public void concurrentDispatchAndCloseWaitingOnLockObserveClosedStateWithoutDoubleClose()
            throws Exception {
        final RecordingOps ops = new RecordingOps(0xBEEFL);
        final CountDownLatch enteredClock = new CountDownLatch(1);
        final CountDownLatch releaseClock = new CountDownLatch(1);
        final AtomicBoolean closeInsideClock = new AtomicBoolean(false);
        final AtomicReference<AdpfWorkloadHintSink> sinkRef = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();

        final AdpfWorkloadHintSink.Clock blockingClock =
                new AdpfWorkloadHintSink.Clock() {
                    @Override
                    public long elapsedRealtimeNanos() {
                        enteredClock.countDown();
                        try {
                            if (!releaseClock.await(5, TimeUnit.SECONDS)) {
                                failure.compareAndSet(
                                        null,
                                        new AssertionError("Timed out waiting to release clock"));
                            }
                        } catch (final InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            failure.compareAndSet(null, ex);
                        }
                        if (closeInsideClock.compareAndSet(false, true)) {
                            // Reentrant on mLock while queued dispatch() and close() threads have
                            // already passed the unlocked mClosed check and are blocked on mLock.
                            sinkRef.get().close();
                        }
                        return 50_000_000L;
                    }
                };

        try (AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(Build.VERSION_CODES.BAKLAVA, ops, blockingClock)) {
            sinkRef.set(sink);

            // Warm up classes/paths on the sink with a normal OK dispatch.
            ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
            assertThat(sink.getAcceptedHintCount()).isEqualTo(1);

            // Trigger RESULT_RATE_LIMITED so worker 1 calls blockingClock while holding mLock.
            ops.mNextResult = AdpfWorkloadHintSink.RESULT_RATE_LIMITED;
            final Thread rateLimitedThread =
                    new Thread(
                            () -> {
                                try {
                                    sink.notifyWorkloadIncrease(
                                            true, false, WorkloadHintSink.Reason.FLING_START);
                                } catch (final Throwable t) {
                                    failure.compareAndSet(null, t);
                                }
                            },
                            "adpf-rate-limited");
            final Thread racingDispatchThread =
                    new Thread(
                            () -> {
                                try {
                                    sink.notifyWorkloadIncrease(
                                            true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
                                } catch (final Throwable t) {
                                    failure.compareAndSet(null, t);
                                }
                            },
                            "adpf-racing-dispatch");
            final Thread racingCloseThread =
                    new Thread(
                            () -> {
                                try {
                                    sinkRef.get().close();
                                } catch (final Throwable t) {
                                    failure.compareAndSet(null, t);
                                }
                            },
                            "adpf-racing-close");

            rateLimitedThread.start();
            assertThat(enteredClock.await(5, TimeUnit.SECONDS)).isTrue();

            // Both threads pass the unlocked `if (mClosed)` check and block on synchronized
            // (mLock).
            racingDispatchThread.start();
            racingCloseThread.start();
            awaitBlocked(racingDispatchThread);
            awaitBlocked(racingCloseThread);

            // Release clock -> reentrant sink.close() closes state before mLock is released to
            // waiters.
            releaseClock.countDown();
            rateLimitedThread.join(5_000L);
            racingDispatchThread.join(5_000L);
            racingCloseThread.join(5_000L);

            assertThat(rateLimitedThread.isAlive()).isFalse();
            assertThat(racingDispatchThread.isAlive()).isFalse();
            assertThat(racingCloseThread.isAlive()).isFalse();
            assertThat(failure.get()).isNull();
            assertThat(sink.isActive()).isFalse();
            assertThat(ops.mNotifyCalls).hasSize(2);
            assertThat(ops.mClosedHandles).containsExactly(0xBEEFL);
        }
    }

    private static void awaitBlocked(final Thread thread) throws InterruptedException {
        final long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5L);
        while (thread.getState() != Thread.State.BLOCKED) {
            if (System.nanoTime() > deadlineNanos) {
                throw new AssertionError(
                        "Timed out waiting for "
                                + thread.getName()
                                + " to enter BLOCKED state (was "
                                + thread.getState()
                                + ")");
            }
            Thread.yield();
        }
    }

    private static final class RecordingOps implements AdpfNativeBridge.Ops {
        private final long mHandle;
        volatile int mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        final List<Integer> mNotifyCalls = Collections.synchronizedList(new ArrayList<>());
        final List<Long> mClosedHandles = Collections.synchronizedList(new ArrayList<>());

        RecordingOps(final long handle) {
            mHandle = handle;
        }

        @Override
        public boolean isSupported() {
            return true;
        }

        @Override
        public long createSessionForCurrentThread(final long initialTargetWorkDurationNanos) {
            return mHandle;
        }

        @Override
        public int notifyWorkloadIncrease(
                final long sessionHandle,
                final boolean cpu,
                final boolean gpu,
                final int reasonCode) {
            mNotifyCalls.add(reasonCode);
            return mNextResult;
        }

        @Override
        public void closeSession(final long sessionHandle) {
            mClosedHandles.add(sessionHandle);
        }
    }

    private static final class RecordingClock implements AdpfWorkloadHintSink.Clock {
        private final long mNowNanos;

        RecordingClock(final long nowNanos) {
            mNowNanos = nowNanos;
        }

        @Override
        public long elapsedRealtimeNanos() {
            return mNowNanos;
        }
    }
}
