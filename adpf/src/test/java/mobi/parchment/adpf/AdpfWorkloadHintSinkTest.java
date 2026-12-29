// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.adpf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import mobi.parchment.widget.adapterview.WorkloadHintSink;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public final class AdpfWorkloadHintSinkTest {

    @Before
    public void setUp() {
        AdpfNativeBridge.setOpsForTest(null);
        AdpfNativeBridge.resetNativeLoadStateForTest();
        AdpfWorkloadHintSink.setClockForTest(null);
    }

    @After
    public void tearDown() {
        AdpfNativeBridge.setOpsForTest(null);
        AdpfNativeBridge.resetNativeLoadStateForTest();
        AdpfWorkloadHintSink.setClockForTest(null);
    }

    @Test
    @Config(sdk = 35)
    public void belowApi36_isUnavailableNeverLoadsNativeLibraryAndCreatesNoOpSink() {
        assertThat(AdpfWorkloadHintSink.isAvailable()).isFalse();
        assertThat(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest()).isFalse();

        final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
        assertThat(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest()).isFalse();
        assertThat(sink.isActive()).isFalse();
        assertThat(sink.getDispatchedHintCount()).isZero();
        assertThat(sink.getAcceptedHintCount()).isZero();
        assertThat(sink.getRateLimitedHintCount()).isZero();
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_UNAVAILABLE);

        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
        assertThat(sink.getDispatchedHintCount()).isZero();
        assertThat(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest()).isFalse();

        sink.close();
        sink.close();
        assertThat(sink.isActive()).isFalse();
    }

    @Test
    @Config(sdk = 36)
    public void api36_isAvailableReflectsNativeSupportAndCreateHandlesFailureSafely() {
        final FakeOps ops = new FakeOps();
        ops.mSupported = false;
        AdpfNativeBridge.setOpsForTest(ops);

        assertThat(AdpfWorkloadHintSink.isAvailable()).isFalse();
        final AdpfWorkloadHintSink unsupported = AdpfWorkloadHintSink.create();
        assertThat(unsupported.isActive()).isFalse();
        assertThat(ops.mCreateCalls).isZero();
        unsupported.close();

        ops.mSupported = true;
        ops.mNextHandle = 0L;
        assertThat(AdpfWorkloadHintSink.isAvailable()).isTrue();
        final AdpfWorkloadHintSink nullSession = AdpfWorkloadHintSink.create();
        assertThat(ops.mCreateCalls).isEqualTo(1);
        assertThat(ops.mLastInitialTargetNanos).isZero();
        assertThat(nullSession.isActive()).isFalse();
        nullSession.close();
        assertThat(ops.mClosedHandles).isEmpty();
    }

    @Test
    @Config(sdk = 36)
    public void api36_dispatchesHintsTracksAllTelemetryStatusCodesAndEnforcesValidation() {
        final FakeOps ops = new FakeOps();
        ops.mNextHandle = 0x1234ABCDL;
        AdpfNativeBridge.setOpsForTest(ops);
        final FakeClock clock = new FakeClock(1_000_000_000L);
        AdpfWorkloadHintSink.setClockForTest(clock);

        final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
        assertThat(sink.isActive()).isTrue();
        assertThat(ops.mLastInitialTargetNanos).isZero();
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_UNAVAILABLE);

        // Null reason throws NPE without calling native.
        assertThatThrownBy(() -> sink.notifyWorkloadIncrease(true, false, null))
                .isInstanceOf(NullPointerException.class);
        assertThat(sink.getDispatchedHintCount()).isZero();

        // (!cpu && !gpu) is skipped cleanly.
        sink.notifyWorkloadIncrease(false, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.getDispatchedHintCount()).isZero();
        assertThat(ops.mDispatches).isEmpty();

        // OK -> TOUCH_DOWN (0)
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(1);
        assertThat(sink.getRateLimitedHintCount()).isZero();
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_OK);

        // RATE_LIMITED -> FLING_START (1)
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_RATE_LIMITED;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(2);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(1);
        assertThat(sink.getRateLimitedHintCount()).isEqualTo(1);
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_RATE_LIMITED);

        // Advance past the rate-limit cooldown before dispatching the next hint.
        clock.advanceNanos(AdpfWorkloadHintSink.RATE_LIMIT_COOLDOWN_NANOS);

        // INVALID_ARG -> FLING_START (1) does not trip the permanent HAL circuit breaker.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_INVALID_ARG;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_INVALID_ARG);
        assertThat(sink.isActive()).isTrue();

        // NOT_SUPPORTED on GPU-only hint disables only GPU; CPU hints remain active and the
        // session stays open.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED;
        sink.notifyWorkloadIncrease(false, true, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(4);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(1);
        assertThat(sink.getRateLimitedHintCount()).isEqualTo(1);
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED);
        assertThat(sink.isActive()).isTrue();
        assertThat(ops.mClosedHandles).isEmpty();

        // NOT_SUPPORTED on CPU hint too disables both domains and closes the native session
        // immediately.
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(5);
        assertThat(sink.isActive()).isFalse();
        assertThat(ops.mClosedHandles).containsExactly(0x1234ABCDL);

        assertThat(ops.mDispatches).hasSize(5);
        assertDispatch(ops.mDispatches.get(0), 0x1234ABCDL, true, false, 0);
        assertDispatch(ops.mDispatches.get(1), 0x1234ABCDL, true, false, 1);
        assertDispatch(ops.mDispatches.get(2), 0x1234ABCDL, true, false, 1);
        assertDispatch(ops.mDispatches.get(3), 0x1234ABCDL, false, true, 2);
        assertDispatch(ops.mDispatches.get(4), 0x1234ABCDL, true, false, 0);

        // Idempotent close after HAL-triggered release never double-closes and post-close is no-op.
        sink.close();
        assertThat(sink.isActive()).isFalse();
        assertThat(ops.mClosedHandles).containsExactly(0x1234ABCDL);

        sink.close();
        assertThat(ops.mClosedHandles).containsExactly(0x1234ABCDL);

        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(5);
        assertThat(ops.mDispatches).hasSize(5);

        // PIPE on a fresh session records RESULT_PIPE and immediately closes the native session.
        ops.mNextHandle = 0x5678L;
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_PIPE;
        final AdpfWorkloadHintSink pipeSink = AdpfWorkloadHintSink.create();
        pipeSink.notifyWorkloadIncrease(true, true, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(pipeSink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_PIPE);
        assertThat(pipeSink.isActive()).isFalse();
        assertDispatch(ops.mDispatches.get(5), 0x5678L, true, true, 0);
        assertThat(ops.mClosedHandles).containsExactly(0x1234ABCDL, 0x5678L);
        pipeSink.close();
        assertThat(ops.mClosedHandles).containsExactly(0x1234ABCDL, 0x5678L);
    }

    @Test
    @Config(sdk = 36)
    public void api36_notSupportedTripsPerDomainBreakerAndClosesSessionWhenBothDisabled() {
        final FakeOps ops = new FakeOps();
        ops.mNextHandle = 0x1111L;
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED;
        AdpfNativeBridge.setOpsForTest(ops);

        final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
        assertThat(sink.isActive()).isTrue();

        // CPU NOT_SUPPORTED disables CPU while keeping the session open for GPU probing.
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED);
        assertThat(sink.isActive()).isTrue();
        assertThat(ops.mClosedHandles).isEmpty();

        // Subsequent CPU-only hint short-circuits with zero IPC.
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(1);

        // GPU hint also returns NOT_SUPPORTED -> both domains disabled -> native session closes
        // immediately without waiting for close().
        sink.notifyWorkloadIncrease(false, true, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(2);
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.isActive()).isFalse();
        assertThat(ops.mClosedHandles).containsExactly(0x1111L);

        // Subsequent CPU and GPU hints short-circuit without crossing into native IPC.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        sink.notifyWorkloadIncrease(false, true, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
        sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(2);
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getAcceptedHintCount()).isZero();
        assertThat(ops.mDispatches).hasSize(2);

        // Explicit close() is idempotent and never double-closes the already-released handle.
        sink.close();
        assertThat(ops.mClosedHandles).containsExactly(0x1111L);
    }

    @Test
    @Config(sdk = 36)
    public void api36_tvPowerHalGpuNotSupportedDisablesOnlyGpuAndKeepsCpuHintsActive() {
        final FakeOps ops = new FakeOps();
        ops.mNextHandle = 0x4444L;
        AdpfNativeBridge.setOpsForTest(ops);

        final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
        assertThat(sink.isActive()).isTrue();

        // TV Power HAL accepts CPU hints.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(1);

        // TV Power HAL rejects GPU hint with RESULT_NOT_SUPPORTED.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED;
        sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(2);
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.isActive()).isTrue();
        assertThat(ops.mClosedHandles).isEmpty();

        // Subsequent GPU-only hints short-circuit with zero native IPC.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
        sink.notifyWorkloadIncrease(false, true, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(2);
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(1);

        // CPU-only hints continue to succeed on the same open session.
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(3);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(2);
        assertDispatch(
                ops.mDispatches.get(2), 0x4444L, true, false, AdpfNativeBridge.REASON_FLING_START);

        // Combined (cpu=true, gpu=true) downgrades to (cpu=true, gpu=false) so CPU still boosts.
        sink.notifyWorkloadIncrease(true, true, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(4);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(3);
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(1);
        assertDispatch(
                ops.mDispatches.get(3),
                0x4444L,
                true,
                false,
                AdpfNativeBridge.REASON_PROGRAMMATIC_JUMP);

        sink.close();
        assertThat(sink.isActive()).isFalse();
        assertThat(ops.mClosedHandles).containsExactly(0x4444L);
    }

    @Test
    @Config(sdk = 36)
    public void api36_combinedCpuGpuNotSupportedDisablesGpuFirstThenRetriesCpuOnly() {
        final FakeOps ops = new FakeOps();
        ops.mNextHandle = 0x5555L;
        AdpfNativeBridge.setOpsForTest(ops);

        final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED;
        sink.notifyWorkloadIncrease(true, true, WorkloadHintSink.Reason.FLING_START);
        assertThat(sink.isActive()).isTrue();
        assertThat(ops.mClosedHandles).isEmpty();
        assertDispatch(
                ops.mDispatches.get(0), 0x5555L, true, true, AdpfNativeBridge.REASON_FLING_START);

        // Next combined hint drops GPU and succeeds on CPU-only.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        sink.notifyWorkloadIncrease(true, true, WorkloadHintSink.Reason.FLING_START);
        assertThat(sink.isActive()).isTrue();
        assertThat(sink.getAcceptedHintCount()).isEqualTo(1);
        assertDispatch(
                ops.mDispatches.get(1), 0x5555L, true, false, AdpfNativeBridge.REASON_FLING_START);

        // If CPU-only later fails with NOT_SUPPORTED, the session closes immediately.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.isActive()).isFalse();
        assertThat(ops.mClosedHandles).containsExactly(0x5555L);
        sink.close();
        assertThat(ops.mClosedHandles).containsExactly(0x5555L);
    }

    @Test
    @Config(sdk = 36)
    public void api36_pipeFailureClosesNativeSessionImmediatelyAndShortCircuitsSubsequentHints() {
        final FakeOps ops = new FakeOps();
        ops.mNextHandle = 0x2222L;
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_PIPE;
        AdpfNativeBridge.setOpsForTest(ops);

        final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
        assertThat(sink.isActive()).isTrue();

        sink.notifyGpuWorkloadIncrease(true, 12_000_000L);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_PIPE);
        assertThat(sink.isActive()).isFalse();
        // Session handle must be released immediately on RESULT_PIPE without waiting for close().
        assertThat(ops.mClosedHandles).containsExactly(0x2222L);

        ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        sink.notifyGpuWorkloadIncrease(true, 12_000_000L);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(1);
        assertThat(ops.mDispatches).hasSize(1);

        // Explicit close() must not double-close.
        sink.close();
        assertThat(ops.mClosedHandles).containsExactly(0x2222L);
    }

    @Test
    @Config(sdk = 36)
    public void api36_rateLimitedAppliesMonotonicCooldownAndRecoversAfterExpiry() {
        final FakeOps ops = new FakeOps();
        ops.mNextHandle = 0x3333L;
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_RATE_LIMITED;
        AdpfNativeBridge.setOpsForTest(ops);
        final FakeClock clock = new FakeClock(10_000_000_000L);
        AdpfWorkloadHintSink.setClockForTest(clock);

        final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.isActive()).isTrue();
        assertThat(sink.getDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getRateLimitedHintCount()).isEqualTo(1);
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_RATE_LIMITED);
        assertThat(ops.mDispatches).hasSize(1);

        // Suppressed throughout the 50 ms cooldown window.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        clock.advanceNanos(25_000_000L);
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
        clock.advanceNanos(24_999_999L);
        sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getGpuDispatchedHintCount()).isZero();
        assertThat(ops.mDispatches).hasSize(1);

        // At exact cooldown expiry (50 ms), dispatch resumes and succeeds.
        clock.advanceNanos(1L);
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(2);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(1);
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_OK);
        assertThat(ops.mDispatches).hasSize(2);

        // Subsequent hints dispatch immediately once cooldown has cleared.
        sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(3);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(2);
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getGpuAcceptedHintCount()).isEqualTo(1);
        assertThat(ops.mDispatches).hasSize(3);

        // A second EBUSY re-arms a fresh 50 ms cooldown window.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_RATE_LIMITED;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(4);
        assertThat(sink.getRateLimitedHintCount()).isEqualTo(2);

        ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        clock.advanceNanos(AdpfWorkloadHintSink.RATE_LIMIT_COOLDOWN_NANOS - 1L);
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(4);

        clock.advanceNanos(1L);
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(5);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(3);

        sink.close();
        assertThat(ops.mClosedHandles).containsExactly(0x3333L);
    }

    @Test
    @Config(sdk = 36)
    public void api36_supportsHighBitSet64BitTaggedPointerHandle() {
        final long taggedHandle = 0xB400007A12345678L;
        assertThat(taggedHandle).isNegative();

        final FakeOps ops = new FakeOps();
        ops.mNextHandle = taggedHandle;
        AdpfNativeBridge.setOpsForTest(ops);

        final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
        assertThat(sink.isActive()).isTrue();
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(1);
        assertDispatch(
                ops.mDispatches.get(0),
                taggedHandle,
                true,
                false,
                AdpfNativeBridge.REASON_FLING_START);

        sink.close();
        assertThat(sink.isActive()).isFalse();
        assertThat(ops.mClosedHandles).containsExactly(taggedHandle);
    }

    @Test
    @Config(sdk = 36)
    public void api36_concurrentNotifyAndCloseNeverUseAfterFreeOrDoubleClose() throws Exception {
        final AtomicBoolean closed = new AtomicBoolean(false);
        final AtomicBoolean usedAfterClose = new AtomicBoolean(false);
        final AtomicBoolean closedWhileNotifyInFlight = new AtomicBoolean(false);
        final AtomicInteger inFlightNotify = new AtomicInteger(0);
        final AtomicInteger closeCount = new AtomicInteger(0);
        final AtomicInteger notifyCount = new AtomicInteger(0);

        AdpfNativeBridge.setOpsForTest(
                new AdpfNativeBridge.Ops() {
                    @Override
                    public boolean isSupported() {
                        return true;
                    }

                    @Override
                    public long createSessionForCurrentThread(
                            final long initialTargetWorkDurationNanos) {
                        return 42L;
                    }

                    @Override
                    public int notifyWorkloadIncrease(
                            final long sessionHandle,
                            final boolean cpu,
                            final boolean gpu,
                            final int reasonCode) {
                        inFlightNotify.incrementAndGet();
                        try {
                            if (closed.get() || sessionHandle != 42L) {
                                usedAfterClose.set(true);
                            }
                            Thread.yield();
                            notifyCount.incrementAndGet();
                            return AdpfWorkloadHintSink.RESULT_OK;
                        } finally {
                            inFlightNotify.decrementAndGet();
                        }
                    }

                    @Override
                    public void closeSession(final long sessionHandle) {
                        if (inFlightNotify.get() != 0) {
                            closedWhileNotifyInFlight.set(true);
                        }
                        if (sessionHandle != 42L) {
                            usedAfterClose.set(true);
                        }
                        closed.set(true);
                        closeCount.incrementAndGet();
                    }
                });

        final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
        final int workers = 4;
        final ExecutorService pool = Executors.newFixedThreadPool(workers + 1);
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(workers + 1);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            for (int w = 0; w < workers; w++) {
                pool.execute(() -> {
                    try {
                        start.await(5, TimeUnit.SECONDS);
                        for (int i = 0; i < 200; i++) {
                            sink.notifyWorkloadIncrease(
                                    true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
                        }
                    } catch (final Throwable error) {
                        failure.compareAndSet(null, error);
                    } finally {
                        done.countDown();
                    }
                });
            }
            pool.execute(() -> {
                try {
                    start.await(5, TimeUnit.SECONDS);
                    Thread.yield();
                    sink.close();
                    sink.close();
                } catch (final Throwable error) {
                    failure.compareAndSet(null, error);
                } finally {
                    done.countDown();
                }
            });
            start.countDown();
            assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
        }

        assertThat(failure.get()).isNull();
        assertThat(usedAfterClose.get()).isFalse();
        assertThat(closedWhileNotifyInFlight.get()).isFalse();
        assertThat(inFlightNotify.get()).isZero();
        assertThat(closeCount.get()).isEqualTo(1);
        assertThat(sink.isActive()).isFalse();
        assertThat(sink.getDispatchedHintCount()).isEqualTo(notifyCount.get());
        assertThat(sink.getAcceptedHintCount()).isEqualTo(notifyCount.get());
    }

    @Test
    @Config(sdk = 36)
    public void replacingAndClearingSinks_leavesEachSessionOpenUntilItsOwnerClosesIt() {
        final FakeOps ops = new FakeOps();
        AdpfNativeBridge.setOpsForTest(ops);
        final long firstHandle = 41L;
        final long nextHandle = 42L;
        ops.mNextHandle = firstHandle;
        final AdpfWorkloadHintSink first = AdpfWorkloadHintSink.create();
        ops.mNextHandle = nextHandle;
        final AdpfWorkloadHintSink next = AdpfWorkloadHintSink.create();
        final Context context = ApplicationProvider.getApplicationContext();
        final ListView<BaseAdapter> list = new ListView<>(context);
        list.setWorkloadHintSink(first);
        final WorkloadHintSink retained = list.getWorkloadHintSink();
        assertThat(retained).isSameAs(first);

        list.setWorkloadHintSink(next);
        assertThat(first.isActive()).isTrue();
        assertThat(ops.mClosedHandles).isEmpty();
        first.close();
        first.close();
        retained.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(ops.mDispatches).isEmpty();
        assertThat(ops.mClosedHandles).containsExactly(firstHandle);

        final WorkloadHintSink current = list.getWorkloadHintSink();
        assertThat(current).isSameAs(next);
        current.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        assertThat(ops.mDispatches).hasSize(1);
        final DispatchRecord hint = ops.mDispatches.get(0);
        assertDispatch(hint, nextHandle, true, false, AdpfNativeBridge.REASON_FLING_START);

        list.setWorkloadHintSink(null);
        assertThat(list.getWorkloadHintSink()).isNull();
        assertThat(next.isActive()).isTrue();
        next.close();
        assertThat(ops.mClosedHandles).containsExactly(firstHandle, nextHandle);
    }

    @Test
    @Config(sdk = 36)
    public void api36_endToEndListViewRoutesBurstHintsToAdpfSink() {
        final FakeOps ops = new FakeOps();
        ops.mNextHandle = 77L;
        AdpfNativeBridge.setOpsForTest(ops);

        final Activity activity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        final ListView<BaseAdapter> list = new ListView<>(activity);
        list.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 25;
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        if (convertView != null) {
                            return convertView;
                        }
                        final View row = new View(parent.getContext());
                        row.setLayoutParams(new ViewGroup.LayoutParams(300, 100));
                        return row;
                    }
                });
        root.addView(list, new FrameLayout.LayoutParams(300, 300));
        list.measure(
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 300, 300);
        // Robolectric's headless window leaves AttachInfo.mWindowVisibility as GONE after attach.
        final Object attachInfo = ReflectionHelpers.getField(list, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
        }

        try (AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create()) {
            list.setWorkloadHintSink(sink);
            final long now = SystemClock.uptimeMillis();
            final MotionEvent down =
                    MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 150f, 150f, 0);
            final MotionEvent up =
                    MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, 150f, 150f, 0);
            try {
                list.dispatchTouchEvent(down);
                list.dispatchTouchEvent(up);
            } finally {
                down.recycle();
                up.recycle();
            }
            assertThat(sink.getDispatchedHintCount()).isEqualTo(1);
            assertThat(sink.getAcceptedHintCount()).isEqualTo(1);
            assertDispatch(
                    ops.mDispatches.get(0), 77L, true, false, AdpfNativeBridge.REASON_TOUCH_DOWN);
            list.setWorkloadHintSink(null);
        }
        assertThat(ops.mClosedHandles).containsExactly(77L);
    }

    private static void assertDispatch(
            final DispatchRecord record,
            final long handle,
            final boolean cpu,
            final boolean gpu,
            final int reasonCode) {
        assertThat(record.mHandle).isEqualTo(handle);
        assertThat(record.mCpu).isEqualTo(cpu);
        assertThat(record.mGpu).isEqualTo(gpu);
        assertThat(record.mReasonCode).isEqualTo(reasonCode);
    }

    private static final class DispatchRecord {
        final long mHandle;
        final boolean mCpu;
        final boolean mGpu;
        final int mReasonCode;

        DispatchRecord(
                final long handle, final boolean cpu, final boolean gpu, final int reasonCode) {
            mHandle = handle;
            mCpu = cpu;
            mGpu = gpu;
            mReasonCode = reasonCode;
        }
    }

    private static final class FakeOps implements AdpfNativeBridge.Ops {
        boolean mSupported = true;
        long mNextHandle = 1L;
        int mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        int mCreateCalls;
        long mLastInitialTargetNanos = -1L;
        final List<DispatchRecord> mDispatches = new ArrayList<>();
        final List<Long> mClosedHandles = new ArrayList<>();

        @Override
        public boolean isSupported() {
            return mSupported;
        }

        @Override
        public long createSessionForCurrentThread(final long initialTargetWorkDurationNanos) {
            mCreateCalls++;
            mLastInitialTargetNanos = initialTargetWorkDurationNanos;
            return mNextHandle;
        }

        @Override
        public int notifyWorkloadIncrease(
                final long sessionHandle,
                final boolean cpu,
                final boolean gpu,
                final int reasonCode) {
            mDispatches.add(new DispatchRecord(sessionHandle, cpu, gpu, reasonCode));
            return mNextResult;
        }

        @Override
        public void closeSession(final long sessionHandle) {
            mClosedHandles.add(sessionHandle);
        }
    }

    private static final class FakeClock implements AdpfWorkloadHintSink.Clock {
        private long mNowNanos;

        FakeClock(final long initialNanos) {
            mNowNanos = initialNanos;
        }

        void advanceNanos(final long deltaNanos) {
            mNowNanos += deltaNanos;
        }

        @Override
        public long elapsedRealtimeNanos() {
            return mNowNanos;
        }
    }
}
