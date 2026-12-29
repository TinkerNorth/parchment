// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.adpf;

import android.os.Build;
import android.os.SystemClock;
import androidx.annotation.CheckResult;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import java.util.Objects;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.WorkloadHintSink;

/**
 * Optional Android 16+ (API 36+) ADPF {@code APerformanceHint_notifyWorkloadIncrease} bridge
 * implementing Parchment's {@link WorkloadHintSink} SPI.
 *
 * <p>On API levels below 36, this class never loads {@code libparchment_adpf.so}: {@link
 * #isAvailable()} returns {@code false} and {@link #create()} returns an inactive no-op sink. On
 * API 36 and later, {@link #create()} binds a native performance-hint session to the calling
 * thread's Linux TID with an initial target work duration of {@code 0} nanoseconds so it does not
 * compete with HWUI's frame timing loop. Always call {@link #create()} on the UI thread that drives
 * the target Parchment collection so hints boost the UI thread rather than a background worker.
 *
 * <p>If the Power HAL reports {@link #RESULT_NOT_SUPPORTED} for a GPU hint ({@code gpu = true}),
 * the sink downgrades to CPU-only mode so CPU hints remain active on TV and mobile Power HALs that
 * support CPU boosts only. If the Power HAL reports {@link #RESULT_NOT_SUPPORTED} for a CPU-only
 * hint or reports {@link #RESULT_PIPE}, the sink closes its native session handle immediately to
 * avoid holding an idle {@code APerformanceHintSession} slot and short-circuits subsequent hints
 * without paying cross-process Binder IPC. If the HAL reports {@link #RESULT_PERMISSION_DENIED},
 * the denial is treated as non-terminal so the session stays active for subsequent foreground
 * hints. If the HAL reports {@link #RESULT_RATE_LIMITED}, the sink suppresses further dispatches
 * during a lightweight 50&nbsp;ms monotonic cooldown window.
 *
 * <p>Install the sink on a collection via {@link
 * AbstractAdapterView#setWorkloadHintSink(WorkloadHintSink)}, clear it on teardown with {@code
 * setWorkloadHintSink(null)}, and release the underlying native session by calling {@link
 * #close()}.
 */
public final class AdpfWorkloadHintSink implements WorkloadHintSink, AutoCloseable {

    /** Native hint was accepted by the ADPF HAL ({@code 0}). */
    public static final int RESULT_OK = 0;

    /** Native ADPF workload-increase symbols are unavailable on this runtime or device. */
    public static final int RESULT_UNAVAILABLE = -1;

    /** Native session handle was invalid or already closed. */
    public static final int RESULT_INVALID_HANDLE = -2;

    /** ADPF HAL rate-limited the hint ({@code EBUSY}). */
    public static final int RESULT_RATE_LIMITED = -3;

    /** Device Power HAL does not support workload-increase hints ({@code ENOTSUP}). */
    public static final int RESULT_NOT_SUPPORTED = -4;

    /** IPC communication with the Power HAL failed ({@code EPIPE}). */
    public static final int RESULT_PIPE = -5;

    /** Hint request carried an invalid argument ({@code EINVAL}). */
    public static final int RESULT_INVALID_ARG = -6;

    /** Unrecognized error status returned by the native ADPF call. */
    public static final int RESULT_UNKNOWN = -7;

    /**
     * Device Power HAL denied permission for this workload-increase hint ({@code EPERM}). Treated
     * as non-terminal so the session remains active for subsequent hints.
     */
    public static final int RESULT_PERMISSION_DENIED = -8;

    /** Monotonic cooldown applied after {@link #RESULT_RATE_LIMITED} (50 ms). */
    static final long RATE_LIMIT_COOLDOWN_NANOS = 50_000_000L;

    interface Clock {
        long elapsedRealtimeNanos();
    }

    private enum State {
        ALL_ENABLED,
        CPU_ONLY,
        CLOSED
    }

    static final Clock SYSTEM_CLOCK = new SystemClockSource();

    private final Object mLock = new Object();
    private final AdpfNativeBridge.Ops mOps;
    private final Clock mClock;
    private long mNativeSessionHandle;
    private State mState;
    private volatile boolean mClosed;
    private boolean mInRateLimitCooldown;
    private long mLastRateLimitedNanos;
    private int mDispatchedHintCount;
    private int mAcceptedHintCount;
    private int mRateLimitedHintCount;
    private int mGpuDispatchedHintCount;
    private int mGpuAcceptedHintCount;
    private int mLastResultCode = RESULT_UNAVAILABLE;

    AdpfWorkloadHintSink(
            final AdpfNativeBridge.Ops ops, final long nativeSessionHandle, final Clock clock) {
        mOps = ops;
        mClock = Objects.requireNonNull(clock, "clock");
        mNativeSessionHandle = nativeSessionHandle;
        final boolean active = ops != null && nativeSessionHandle != 0L;
        mState = active ? State.ALL_ENABLED : State.CLOSED;
        mClosed = !active;
    }

    /**
     * Reports whether the current Android runtime, native library, and device Power HAL expose API
     * 36+ ADPF workload-increase hints.
     *
     * <p>Returns {@code false} immediately on API levels below 36 without attempting to load {@code
     * libparchment_adpf.so}.
     *
     * @return {@code true} if native ADPF workload-increase symbols resolved cleanly and a Power
     *     HAL manager is available on API 36+
     */
    public static boolean isAvailable() {
        return isAvailable(Build.VERSION.SDK_INT, AdpfNativeBridge.ops());
    }

    static boolean isAvailable(final int sdkInt, final AdpfNativeBridge.Ops ops) {
        if (sdkInt < Build.VERSION_CODES.BAKLAVA) {
            return false;
        }
        return ops != null && ops.isSupported();
    }

    /**
     * Creates a workload-hint sink backed by an ADPF performance-hint session bound to the calling
     * thread, or a safe inactive no-op sink when unavailable.
     *
     * <p>Must be called on the UI thread that drives the target Parchment collection: the native
     * {@code APerformanceHint_createSession} call binds the session to the calling thread's Linux
     * TID ({@code gettid()}). Creating the sink on a background thread would bind the session to
     * that worker thread instead of the UI thread. The session is created with {@code
     * initialTargetWorkDurationNanos = 0} so it forwards burst hints without running a competing
     * work-duration loop. Never throws.
     *
     * @return active or safely inactive {@link AdpfWorkloadHintSink} owned by the caller
     */
    @MainThread
    @CheckResult
    @NonNull
    public static AdpfWorkloadHintSink create() {
        return create(Build.VERSION.SDK_INT, AdpfNativeBridge.ops(), SYSTEM_CLOCK);
    }

    static AdpfWorkloadHintSink create(
            final int sdkInt, final AdpfNativeBridge.Ops ops, final Clock clock) {
        if (sdkInt < Build.VERSION_CODES.BAKLAVA) {
            return new AdpfWorkloadHintSink(null, 0L, clock);
        }
        if (ops == null || !ops.isSupported()) {
            return new AdpfWorkloadHintSink(null, 0L, clock);
        }
        final long handle = ops.createSessionForCurrentThread(0L);
        if (handle == 0L) {
            return new AdpfWorkloadHintSink(null, 0L, clock);
        }
        return new AdpfWorkloadHintSink(ops, handle, clock);
    }

    /**
     * Reports whether this sink currently holds an active native ADPF session that can dispatch
     * hints.
     *
     * @return {@code true} if a native session is open, {@link #close()} has not been called, and
     *     the sink has not closed its session due to terminal HAL failures (CPU {@link
     *     #RESULT_NOT_SUPPORTED} or {@link #RESULT_PIPE})
     */
    public boolean isActive() {
        return !mClosed;
    }

    @Override
    public void notifyWorkloadIncrease(
            final boolean cpu, final boolean gpu, @NonNull final Reason reason) {
        Objects.requireNonNull(reason, "reason");
        dispatch(cpu, gpu, AdpfNativeBridge.toReasonCode(reason));
    }

    /**
     * Forwards a GPU workload-increase burst hint to the native ADPF session.
     *
     * <p>{@code durationNanos} is validated to be nonnegative per the {@link WorkloadHintSink}
     * contract, but Android 16's {@code APerformanceHint_notifyWorkloadIncrease(session, cpu, gpu,
     * debugName)} API does not accept a duration parameter, so {@code durationNanos} is a validated
     * pass-through that is not forwarded to the native call.
     *
     * @param gpu {@code true} to emit a GPU workload-increase hint; {@code false} is a no-op
     * @param durationNanos nonnegative expected burst duration in nanoseconds (validated only; not
     *     forwarded to Android 16 ADPF)
     * @throws IllegalArgumentException if {@code durationNanos} is negative
     */
    @Override
    public void notifyGpuWorkloadIncrease(final boolean gpu, final long durationNanos) {
        if (durationNanos < 0L) {
            throw new IllegalArgumentException(
                    "GPU workload duration must be nonnegative: " + durationNanos);
        }
        if (!gpu) {
            return;
        }
        dispatch(false, true, AdpfNativeBridge.REASON_GPU_BURST);
    }

    private void dispatch(final boolean cpu, final boolean gpu, final int reasonCode) {
        if (mClosed) {
            return;
        }
        final long handle;
        final boolean effectiveCpu;
        final boolean effectiveGpu;
        synchronized (mLock) {
            if (mState == State.CLOSED || mOps == null || mNativeSessionHandle == 0L) {
                return;
            }
            effectiveCpu = cpu;
            effectiveGpu = gpu && mState == State.ALL_ENABLED;
            if (!effectiveCpu && !effectiveGpu) {
                return;
            }
            if (mInRateLimitCooldown) {
                final long elapsedNanos = mClock.elapsedRealtimeNanos() - mLastRateLimitedNanos;
                if (elapsedNanos < RATE_LIMIT_COOLDOWN_NANOS) {
                    return;
                }
                mInRateLimitCooldown = false;
            }
            handle = mNativeSessionHandle;
        }

        final int result =
                mOps.notifyWorkloadIncrease(handle, effectiveCpu, effectiveGpu, reasonCode);

        long handleToClose = 0L;
        synchronized (mLock) {
            if (mClosed || mNativeSessionHandle != handle) {
                return;
            }
            mDispatchedHintCount++;
            if (effectiveGpu) {
                mGpuDispatchedHintCount++;
            }
            mLastResultCode = result;
            if (result == RESULT_OK) {
                mAcceptedHintCount++;
                if (effectiveGpu) {
                    mGpuAcceptedHintCount++;
                }
            } else if (result == RESULT_RATE_LIMITED) {
                mRateLimitedHintCount++;
                mInRateLimitCooldown = true;
                mLastRateLimitedNanos = mClock.elapsedRealtimeNanos();
            } else if (result == RESULT_PERMISSION_DENIED) {
                // Non-terminal permission denial (EPERM); keep session active.
            } else if (result == RESULT_PIPE) {
                handleToClose = transitionToClosedLocked();
            } else if (result == RESULT_NOT_SUPPORTED) {
                if (effectiveGpu) {
                    if (mState == State.ALL_ENABLED) {
                        mState = State.CPU_ONLY;
                    }
                } else {
                    handleToClose = transitionToClosedLocked();
                }
            }
        }

        if (handleToClose != 0L) {
            mOps.closeSession(handleToClose);
        }
    }

    private long transitionToClosedLocked() {
        final long handle = mNativeSessionHandle;
        mNativeSessionHandle = 0L;
        mState = State.CLOSED;
        mClosed = true;
        return handle;
    }

    /**
     * Returns the total number of workload-increase hints forwarded to the native ADPF session.
     *
     * @return total dispatched hint count
     */
    public int getDispatchedHintCount() {
        synchronized (mLock) {
            return mDispatchedHintCount;
        }
    }

    /**
     * Returns the number of dispatched hints accepted with {@link #RESULT_OK}.
     *
     * @return accepted hint count
     */
    public int getAcceptedHintCount() {
        synchronized (mLock) {
            return mAcceptedHintCount;
        }
    }

    /**
     * Returns the number of dispatched hints rejected due to HAL rate limiting ({@link
     * #RESULT_RATE_LIMITED}).
     *
     * @return rate-limited hint count
     */
    public int getRateLimitedHintCount() {
        synchronized (mLock) {
            return mRateLimitedHintCount;
        }
    }

    /**
     * Returns the number of dispatched hints carrying {@code gpu = true}.
     *
     * @return dispatched GPU hint count
     */
    public int getGpuDispatchedHintCount() {
        synchronized (mLock) {
            return mGpuDispatchedHintCount;
        }
    }

    /**
     * Returns the number of dispatched GPU hints accepted with {@link #RESULT_OK}.
     *
     * @return accepted GPU hint count
     */
    public int getGpuAcceptedHintCount() {
        synchronized (mLock) {
            return mGpuAcceptedHintCount;
        }
    }

    /**
     * Returns the native status code from the most recent dispatched workload hint (one of the
     * {@code RESULT_*} constants), or {@link #RESULT_UNAVAILABLE} if no hint has been dispatched.
     *
     * @return most recent native result code
     */
    public int getLastResultCode() {
        synchronized (mLock) {
            return mLastResultCode;
        }
    }

    /**
     * Closes the underlying native ADPF performance-hint session if active. Subsequent calls are
     * safe no-ops, and any subsequent {@link #notifyWorkloadIncrease(boolean, boolean, Reason)}
     * calls become no-ops.
     */
    @Override
    public void close() {
        if (mClosed) {
            return;
        }
        final long handleToClose;
        synchronized (mLock) {
            if (mState == State.CLOSED) {
                return;
            }
            handleToClose = transitionToClosedLocked();
        }
        if (mOps != null && handleToClose != 0L) {
            mOps.closeSession(handleToClose);
        }
    }

    private static final class SystemClockSource implements Clock {
        @Override
        public long elapsedRealtimeNanos() {
            return SystemClock.elapsedRealtimeNanos();
        }
    }
}
