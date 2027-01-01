// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.adpf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import mobi.parchment.widget.adapterview.WorkloadHintSink;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.assertj.core.api.ThrowableAssert;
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
        AdpfNativeBridge.resetNativeLoadStateForTest();
    }

    @After
    public void tearDown() {
        AdpfNativeBridge.resetNativeLoadStateForTest();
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

        assertThat(AdpfWorkloadHintSink.isAvailable(Build.VERSION_CODES.VANILLA_ICE_CREAM, ops))
                .isFalse();
        assertThat(AdpfWorkloadHintSink.isAvailable(Build.VERSION.SDK_INT, ops)).isFalse();
        final AdpfWorkloadHintSink unsupported =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK);
        assertThat(unsupported.isActive()).isFalse();
        assertThat(ops.mCreateCalls).isZero();
        unsupported.close();

        ops.mSupported = true;
        ops.mNextHandle = 0L;
        assertThat(AdpfWorkloadHintSink.isAvailable(Build.VERSION.SDK_INT, ops)).isTrue();
        final AdpfWorkloadHintSink nullSession =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK);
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
        final FakeClock clock = new FakeClock(1_000_000_000L);

        final AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(Build.VERSION.SDK_INT, ops, clock);
        assertThat(sink.isActive()).isTrue();
        assertThat(ops.mLastInitialTargetNanos).isZero();
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_UNAVAILABLE);

        // Null reason throws NPE without calling native.
        assertThatThrownBy(new NullReasonCall(sink)).isInstanceOf(NullPointerException.class);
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

        // PERMISSION_DENIED (-8) is non-terminal, records last result code, and keeps session open.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_PERMISSION_DENIED;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(4);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(1);
        assertThat(sink.getRateLimitedHintCount()).isEqualTo(1);
        assertThat(sink.getLastResultCode())
                .isEqualTo(AdpfWorkloadHintSink.RESULT_PERMISSION_DENIED);
        assertThat(sink.isActive()).isTrue();
        assertThat(ops.mClosedHandles).isEmpty();

        // NOT_SUPPORTED on GPU-only hint downgrades ALL_ENABLED -> CPU_ONLY; session stays open.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED;
        sink.notifyWorkloadIncrease(false, true, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(5);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(1);
        assertThat(sink.getRateLimitedHintCount()).isEqualTo(1);
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED);
        assertThat(sink.isActive()).isTrue();
        assertThat(ops.mClosedHandles).isEmpty();

        // NOT_SUPPORTED on CPU hint transitions CPU_ONLY -> CLOSED and closes session immediately.
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(6);
        assertThat(sink.isActive()).isFalse();
        assertThat(ops.mClosedHandles).containsExactly(0x1234ABCDL);

        assertThat(ops.mDispatches).hasSize(6);
        assertDispatch(ops.mDispatches.get(0), 0x1234ABCDL, true, false, 0);
        assertDispatch(ops.mDispatches.get(1), 0x1234ABCDL, true, false, 1);
        assertDispatch(ops.mDispatches.get(2), 0x1234ABCDL, true, false, 1);
        assertDispatch(ops.mDispatches.get(3), 0x1234ABCDL, true, false, 0);
        assertDispatch(ops.mDispatches.get(4), 0x1234ABCDL, false, true, 2);
        assertDispatch(ops.mDispatches.get(5), 0x1234ABCDL, true, false, 0);

        // Idempotent close after HAL-triggered release never double-closes and post-close is no-op.
        sink.close();
        assertThat(sink.isActive()).isFalse();
        assertThat(ops.mClosedHandles).containsExactly(0x1234ABCDL);

        sink.close();
        assertThat(ops.mClosedHandles).containsExactly(0x1234ABCDL);

        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(6);
        assertThat(ops.mDispatches).hasSize(6);

        // PIPE on a fresh session records RESULT_PIPE and immediately closes the native session.
        ops.mNextHandle = 0x5678L;
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_PIPE;
        final AdpfWorkloadHintSink pipeSink =
                AdpfWorkloadHintSink.create(Build.VERSION.SDK_INT, ops, clock);
        pipeSink.notifyWorkloadIncrease(true, true, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(pipeSink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_PIPE);
        assertThat(pipeSink.isActive()).isFalse();
        assertDispatch(ops.mDispatches.get(6), 0x5678L, true, true, 0);
        assertThat(ops.mClosedHandles).containsExactly(0x1234ABCDL, 0x5678L);
        pipeSink.close();
        assertThat(ops.mClosedHandles).containsExactly(0x1234ABCDL, 0x5678L);
    }

    @Test
    @Config(sdk = 36)
    public void api36_cpuNotSupportedTransitionsDirectlyToClosedAndReleasesSessionImmediately() {
        final FakeOps ops = new FakeOps();
        ops.mNextHandle = 0x1111L;
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED;

        final AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK);
        assertThat(sink.isActive()).isTrue();

        // CPU NOT_SUPPORTED transitions ALL_ENABLED -> CLOSED and releases session immediately.
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getGpuDispatchedHintCount()).isZero();
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED);
        assertThat(sink.isActive()).isFalse();
        assertThat(ops.mClosedHandles).containsExactly(0x1111L);

        // Subsequent CPU and GPU hints short-circuit without crossing into native IPC.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        sink.notifyWorkloadIncrease(false, true, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
        sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getGpuDispatchedHintCount()).isZero();
        assertThat(sink.getAcceptedHintCount()).isZero();
        assertThat(ops.mDispatches).hasSize(1);

        // Explicit close() is idempotent and never double-closes the already-released handle.
        sink.close();
        assertThat(ops.mClosedHandles).containsExactly(0x1111L);
    }

    @Test
    @Config(sdk = 36)
    public void api36_permissionDeniedIsNonTerminalPreservesLatticeStateWithoutCooldown() {
        final FakeOps ops = new FakeOps();
        ops.mNextHandle = 0x6666L;
        final FakeClock clock = new FakeClock(2_000_000_000L);

        final AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(Build.VERSION.SDK_INT, ops, clock);
        assertThat(sink.isActive()).isTrue();

        // GPU-only RESULT_PERMISSION_DENIED does NOT downgrade ALL_ENABLED -> CPU_ONLY.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_PERMISSION_DENIED;
        sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
        assertThat(sink.isActive()).isTrue();
        assertThat(sink.getDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getAcceptedHintCount()).isZero();
        assertThat(sink.getGpuAcceptedHintCount()).isZero();
        assertThat(sink.getRateLimitedHintCount()).isZero();
        assertThat(sink.getLastResultCode())
                .isEqualTo(AdpfWorkloadHintSink.RESULT_PERMISSION_DENIED);
        assertThat(ops.mClosedHandles).isEmpty();

        // No cooldown was armed: next GPU+CPU hint dispatches immediately at same timestamp.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        sink.notifyWorkloadIncrease(true, true, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.isActive()).isTrue();
        assertThat(sink.getDispatchedHintCount()).isEqualTo(2);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(1);
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(2);
        assertThat(sink.getGpuAcceptedHintCount()).isEqualTo(1);
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_OK);
        assertDispatch(
                ops.mDispatches.get(1), 0x6666L, true, true, AdpfNativeBridge.REASON_TOUCH_DOWN);

        // CPU-only RESULT_PERMISSION_DENIED also keeps the session active.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_PERMISSION_DENIED;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        assertThat(sink.isActive()).isTrue();
        assertThat(sink.getDispatchedHintCount()).isEqualTo(3);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(1);
        assertThat(sink.getLastResultCode())
                .isEqualTo(AdpfWorkloadHintSink.RESULT_PERMISSION_DENIED);
        assertThat(ops.mClosedHandles).isEmpty();

        // Subsequent foreground hint succeeds immediately.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(4);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(2);

        sink.close();
        assertThat(sink.isActive()).isFalse();
        assertThat(ops.mClosedHandles).containsExactly(0x6666L);
    }

    @Test
    @Config(sdk = 36)
    public void api36_tvPowerHalGpuNotSupportedDisablesOnlyGpuAndKeepsCpuHintsActive() {
        final FakeOps ops = new FakeOps();
        ops.mNextHandle = 0x4444L;

        final AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK);
        assertThat(sink.isActive()).isTrue();

        // TV Power HAL accepts CPU hints.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(1);

        // TV Power HAL rejects GPU hint with RESULT_NOT_SUPPORTED -> ALL_ENABLED -> CPU_ONLY.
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

        // RESULT_PERMISSION_DENIED while in CPU_ONLY preserves CPU_ONLY state.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_PERMISSION_DENIED;
        sink.notifyWorkloadIncrease(true, true, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.isActive()).isTrue();
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getLastResultCode())
                .isEqualTo(AdpfWorkloadHintSink.RESULT_PERMISSION_DENIED);
        assertDispatch(
                ops.mDispatches.get(4), 0x4444L, true, false, AdpfNativeBridge.REASON_TOUCH_DOWN);

        sink.close();
        assertThat(sink.isActive()).isFalse();
        assertThat(ops.mClosedHandles).containsExactly(0x4444L);
    }

    @Test
    @Config(sdk = 36)
    public void api36_combinedCpuGpuNotSupportedDisablesGpuFirstThenRetriesCpuOnly() {
        final FakeOps ops = new FakeOps();
        ops.mNextHandle = 0x5555L;

        final AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK);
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

        final AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK);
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
        final FakeClock clock = new FakeClock(10_000_000_000L);

        final AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(Build.VERSION.SDK_INT, ops, clock);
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
    public void api36_supportsHighBitSet64BitGenerationalHandle() {
        final long highBitHandle = 0xB400007A00000001L;
        assertThat(highBitHandle).isNegative();

        final FakeOps ops = new FakeOps();
        ops.mNextHandle = highBitHandle;

        final AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK);
        assertThat(sink.isActive()).isTrue();
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(1);
        assertDispatch(
                ops.mDispatches.get(0),
                highBitHandle,
                true,
                false,
                AdpfNativeBridge.REASON_FLING_START);

        sink.close();
        assertThat(sink.isActive()).isFalse();
        assertThat(ops.mClosedHandles).containsExactly(highBitHandle);
    }

    @Test
    @Config(sdk = 36)
    public void api36_closeDoesNotBlockWhileNotifyWorkloadIncreaseIsInFlight() throws Exception {
        verifyCloseDoesNotBlockWhileNotifyParked(AdpfWorkloadHintSink.RESULT_OK);
        verifyCloseDoesNotBlockWhileNotifyParked(AdpfWorkloadHintSink.RESULT_PIPE);
    }

    @Test
    @Config(sdk = 36)
    public void api36_twoInFlightGpuRejectionsStillLeaveCpuAvailableUntilItsOwnRejection()
            throws Exception {
        final CountDownLatch entered = new CountDownLatch(2);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger closes = new AtomicInteger();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final AdpfNativeBridge.Ops ops =
                new ParkedNotifyOps(
                        0x8000000000000001L,
                        entered,
                        release,
                        AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED,
                        closes,
                        failure);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try (AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK)) {
            // Both calls entered the HAL with GPU enabled. The second result still describes
            // that request even though the first result has already disabled GPU hints.
            final Future<?> burst = pool.submit(() -> sink.notifyGpuWorkloadIncrease(true, 1L));
            final Future<?> combined =
                    pool.submit(() ->
                            sink.notifyWorkloadIncrease(
                                    true, true, WorkloadHintSink.Reason.FLING_START));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            release.countDown();
            burst.get(5, TimeUnit.SECONDS);
            combined.get(5, TimeUnit.SECONDS);
            assertThat(sink.isActive()).isTrue();
            assertThat(closes.get()).isZero();
            assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(2);

            sink.notifyGpuWorkloadIncrease(true, 1L);
            assertThat(sink.getDispatchedHintCount()).isEqualTo(2);
            sink.notifyWorkloadIncrease(true, true, WorkloadHintSink.Reason.TOUCH_DOWN);
            assertThat(sink.getDispatchedHintCount()).isEqualTo(3);
            assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(2);
            assertThat(sink.getAcceptedHintCount()).isZero();
            assertThat(sink.getLastResultCode())
                    .isEqualTo(AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED);
            assertThat(sink.isActive()).isFalse();
            assertThat(closes.get()).isOne();
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
        assertThat(failure.get()).isNull();
        assertThat(closes.get()).isOne();
    }

    @Test
    @Config(sdk = 36)
    public void api36_concurrentTerminalPipeResultsOnlyCloseNativeSessionOnce() throws Exception {
        final CountDownLatch bothInFlight = new CountDownLatch(2);
        final CountDownLatch releaseNotifies = new CountDownLatch(1);
        final AtomicInteger closeCalls = new AtomicInteger(0);
        final AtomicReference<Throwable> failure = new AtomicReference<>();

        final AdpfNativeBridge.Ops ops =
                new ParkedNotifyOps(
                        0x9999L,
                        bothInFlight,
                        releaseNotifies,
                        AdpfWorkloadHintSink.RESULT_PIPE,
                        closeCalls,
                        failure);
        final AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK);

        final ExecutorService pool = Executors.newFixedThreadPool(2);
        final CountDownLatch workersDone = new CountDownLatch(2);
        try {
            pool.execute(
                    new SingleNotifyRunnable(
                            sink, WorkloadHintSink.Reason.TOUCH_DOWN, workersDone, failure));
            pool.execute(
                    new SingleNotifyRunnable(
                            sink, WorkloadHintSink.Reason.FLING_START, workersDone, failure));

            assertThat(bothInFlight.await(5, TimeUnit.SECONDS)).isTrue();
            releaseNotifies.countDown();
            assertThat(workersDone.await(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            releaseNotifies.countDown();
            pool.shutdownNow();
        }

        assertThat(failure.get()).isNull();
        assertThat(sink.isActive()).isFalse();
        assertThat(closeCalls.get()).isEqualTo(1);
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_PIPE);
        sink.close();
        assertThat(closeCalls.get()).isEqualTo(1);
    }

    @Test
    @Config(sdk = 36)
    public void api36_concurrentNotifyAndCloseNeverDoubleClosesOrCorruptsState() throws Exception {
        final RefcountedHandleOps ops = new RefcountedHandleOps((1L << 32) | 1L);
        try (AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK)) {
            final int workers = 4;
            final ExecutorService pool = Executors.newFixedThreadPool(workers + 1);
            final CountDownLatch start = new CountDownLatch(1);
            final CountDownLatch done = new CountDownLatch(workers + 1);
            final AtomicReference<Throwable> failure = new AtomicReference<>();
            try {
                for (int w = 0; w < workers; w++) {
                    pool.execute(new NotifyLoopRunnable(sink, start, done, failure));
                }
                pool.execute(new CloseTwiceRunnable(sink, start, done, failure));
                start.countDown();
                assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
            } finally {
                pool.shutdownNow();
            }

            assertThat(failure.get()).isNull();
            assertThat(ops.mUsedAfterNativeRelease.get()).isFalse();
            assertThat(ops.mInFlight.get()).isZero();
            assertThat(ops.mCloseCalls.get()).isEqualTo(1);
            assertThat(ops.mNativeReleases.get()).isEqualTo(1);
            assertThat(sink.isActive()).isFalse();
            assertThat(sink.getDispatchedHintCount()).isEqualTo(sink.getAcceptedHintCount());
            assertThat(sink.getDispatchedHintCount()).isLessThanOrEqualTo(ops.mNotifyCalls.get());

            final int notifyBeforePostClose = ops.mNotifyCalls.get();
            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
            assertThat(ops.mNotifyCalls.get()).isEqualTo(notifyBeforePostClose);
        }
    }

    @Test
    @Config(sdk = 36)
    public void replacingAndClearingSinks_leavesEachSessionOpenUntilItsOwnerClosesIt() {
        final FakeOps ops = new FakeOps();
        final long firstHandle = 41L;
        final long nextHandle = 42L;
        ops.mNextHandle = firstHandle;
        final AdpfWorkloadHintSink first =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK);
        ops.mNextHandle = nextHandle;
        final AdpfWorkloadHintSink next =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK);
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
        list.setAdapter(new FixedRowAdapter(25));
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

        try (AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK)) {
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

    private static void verifyCloseDoesNotBlockWhileNotifyParked(final int notifyResult)
            throws Exception {
        final CountDownLatch enteredNotify = new CountDownLatch(1);
        final CountDownLatch allowNotifyReturn = new CountDownLatch(1);
        final AtomicInteger closeCalls = new AtomicInteger(0);
        final AtomicReference<Throwable> failure = new AtomicReference<>();

        final AdpfNativeBridge.Ops ops =
                new ParkedNotifyOps(
                        0x7777L,
                        enteredNotify,
                        allowNotifyReturn,
                        notifyResult,
                        closeCalls,
                        failure);
        final AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK);

        final ExecutorService pool = Executors.newSingleThreadExecutor();
        final CountDownLatch workerDone = new CountDownLatch(1);
        try {
            pool.execute(
                    new SingleNotifyRunnable(
                            sink, WorkloadHintSink.Reason.TOUCH_DOWN, workerDone, failure));

            assertThat(enteredNotify.await(5, TimeUnit.SECONDS)).isTrue();

            // Must return immediately without waiting for allowNotifyReturn.
            sink.close();
            assertThat(sink.isActive()).isFalse();
            assertThat(closeCalls.get()).isEqualTo(1);
            assertThat(sink.getDispatchedHintCount()).isZero();
            assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_UNAVAILABLE);

            allowNotifyReturn.countDown();
            assertThat(workerDone.await(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            allowNotifyReturn.countDown();
            pool.shutdownNow();
        }

        assertThat(failure.get()).isNull();
        assertThat(closeCalls.get()).isEqualTo(1);
        assertThat(sink.isActive()).isFalse();
        assertThat(sink.getDispatchedHintCount()).isZero();
        assertThat(sink.getAcceptedHintCount()).isZero();
        assertThat(sink.getLastResultCode()).isEqualTo(AdpfWorkloadHintSink.RESULT_UNAVAILABLE);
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

    private static final class NullReasonCall implements ThrowableAssert.ThrowingCallable {
        private final AdpfWorkloadHintSink mSink;

        NullReasonCall(final AdpfWorkloadHintSink sink) {
            mSink = sink;
        }

        @Override
        public void call() {
            mSink.notifyWorkloadIncrease(true, false, null);
        }
    }

    private static final class SingleNotifyRunnable implements Runnable {
        private final AdpfWorkloadHintSink mSink;
        private final WorkloadHintSink.Reason mReason;
        private final CountDownLatch mDone;
        private final AtomicReference<Throwable> mFailure;

        SingleNotifyRunnable(
                final AdpfWorkloadHintSink sink,
                final WorkloadHintSink.Reason reason,
                final CountDownLatch done,
                final AtomicReference<Throwable> failure) {
            mSink = sink;
            mReason = reason;
            mDone = done;
            mFailure = failure;
        }

        @Override
        public void run() {
            try {
                mSink.notifyWorkloadIncrease(true, false, mReason);
            } catch (final Throwable error) {
                mFailure.compareAndSet(null, error);
            } finally {
                mDone.countDown();
            }
        }
    }

    private static final class NotifyLoopRunnable implements Runnable {
        private final AdpfWorkloadHintSink mSink;
        private final CountDownLatch mStart;
        private final CountDownLatch mDone;
        private final AtomicReference<Throwable> mFailure;

        NotifyLoopRunnable(
                final AdpfWorkloadHintSink sink,
                final CountDownLatch start,
                final CountDownLatch done,
                final AtomicReference<Throwable> failure) {
            mSink = sink;
            mStart = start;
            mDone = done;
            mFailure = failure;
        }

        @Override
        public void run() {
            try {
                if (!mStart.await(5, TimeUnit.SECONDS)) {
                    throw new AssertionError("Timed out waiting to start notify worker");
                }
                for (int i = 0; i < 200; i++) {
                    mSink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
                }
            } catch (final Throwable error) {
                mFailure.compareAndSet(null, error);
            } finally {
                mDone.countDown();
            }
        }
    }

    private static final class CloseTwiceRunnable implements Runnable {
        private final AdpfWorkloadHintSink mSink;
        private final CountDownLatch mStart;
        private final CountDownLatch mDone;
        private final AtomicReference<Throwable> mFailure;

        CloseTwiceRunnable(
                final AdpfWorkloadHintSink sink,
                final CountDownLatch start,
                final CountDownLatch done,
                final AtomicReference<Throwable> failure) {
            mSink = sink;
            mStart = start;
            mDone = done;
            mFailure = failure;
        }

        @Override
        public void run() {
            try {
                if (!mStart.await(5, TimeUnit.SECONDS)) {
                    throw new AssertionError("Timed out waiting to start closer worker");
                }
                Thread.yield();
                mSink.close();
                mSink.close();
            } catch (final Throwable error) {
                mFailure.compareAndSet(null, error);
            } finally {
                mDone.countDown();
            }
        }
    }

    private static final class ParkedNotifyOps implements AdpfNativeBridge.Ops {
        private final long mHandle;
        private final CountDownLatch mEnteredNotify;
        private final CountDownLatch mAllowNotifyReturn;
        private final int mResult;
        private final AtomicInteger mCloseCalls;
        private final AtomicReference<Throwable> mFailure;

        ParkedNotifyOps(
                final long handle,
                final CountDownLatch enteredNotify,
                final CountDownLatch allowNotifyReturn,
                final int result,
                final AtomicInteger closeCalls,
                final AtomicReference<Throwable> failure) {
            mHandle = handle;
            mEnteredNotify = enteredNotify;
            mAllowNotifyReturn = allowNotifyReturn;
            mResult = result;
            mCloseCalls = closeCalls;
            mFailure = failure;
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
            mEnteredNotify.countDown();
            try {
                if (!mAllowNotifyReturn.await(5, TimeUnit.SECONDS)) {
                    mFailure.compareAndSet(
                            null, new AssertionError("Timed out waiting to release notify"));
                }
            } catch (final InterruptedException error) {
                Thread.currentThread().interrupt();
                mFailure.compareAndSet(null, error);
            }
            return mResult;
        }

        @Override
        public void closeSession(final long sessionHandle) {
            if (sessionHandle != mHandle) {
                mFailure.compareAndSet(
                        null, new AssertionError("Unexpected close handle: " + sessionHandle));
            }
            mCloseCalls.incrementAndGet();
        }
    }

    private static final class RefcountedHandleOps implements AdpfNativeBridge.Ops {
        private final Object mTableLock = new Object();
        private final long mHandle;
        private boolean mActive = true;
        private boolean mClosing;
        private boolean mNativeReleased;
        final AtomicBoolean mUsedAfterNativeRelease = new AtomicBoolean(false);
        final AtomicInteger mInFlight = new AtomicInteger(0);
        final AtomicInteger mCloseCalls = new AtomicInteger(0);
        final AtomicInteger mNativeReleases = new AtomicInteger(0);
        final AtomicInteger mNotifyCalls = new AtomicInteger(0);

        RefcountedHandleOps(final long handle) {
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
            synchronized (mTableLock) {
                if (sessionHandle != mHandle || !mActive) {
                    return AdpfWorkloadHintSink.RESULT_INVALID_HANDLE;
                }
                if (mNativeReleased) {
                    mUsedAfterNativeRelease.set(true);
                }
                mInFlight.incrementAndGet();
            }
            try {
                Thread.yield();
                if (mNativeReleased) {
                    mUsedAfterNativeRelease.set(true);
                }
                mNotifyCalls.incrementAndGet();
                return AdpfWorkloadHintSink.RESULT_OK;
            } finally {
                boolean releaseNow = false;
                synchronized (mTableLock) {
                    final int remaining = mInFlight.decrementAndGet();
                    if (mClosing && remaining == 0) {
                        mClosing = false;
                        mNativeReleased = true;
                        releaseNow = true;
                    }
                }
                if (releaseNow) {
                    mNativeReleases.incrementAndGet();
                }
            }
        }

        @Override
        public void closeSession(final long sessionHandle) {
            mCloseCalls.incrementAndGet();
            boolean releaseNow = false;
            synchronized (mTableLock) {
                if (sessionHandle == mHandle && mActive) {
                    mActive = false;
                    if (mInFlight.get() == 0) {
                        mNativeReleased = true;
                        releaseNow = true;
                    } else {
                        mClosing = true;
                    }
                }
            }
            if (releaseNow) {
                mNativeReleases.incrementAndGet();
            }
        }
    }

    private static final class FixedRowAdapter extends BaseAdapter {
        private final int mCount;

        FixedRowAdapter(final int count) {
            mCount = count;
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
            if (convertView != null) {
                return convertView;
            }
            final View row = new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(300, 100));
            return row;
        }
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
        final List<DispatchRecord> mDispatches = Collections.synchronizedList(new ArrayList<>());
        final List<Long> mClosedHandles = Collections.synchronizedList(new ArrayList<>());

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
