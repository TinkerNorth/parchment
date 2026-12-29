// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.adpf;

import android.os.Build;
import android.os.SystemClock;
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
 * the sink disables only GPU hints so CPU hints remain active on TV and mobile Power HALs that
 * support CPU boosts only. If both CPU and GPU hints are disabled by {@link #RESULT_NOT_SUPPORTED}
 * or the Power HAL reports {@link #RESULT_PIPE}, the sink closes its native session handle
 * immediately to avoid holding an idle {@code APerformanceHintSession} slot and short-circuits
 * subsequent hints without paying cross-process Binder IPC. If the HAL reports {@link
 * #RESULT_RATE_LIMITED}, the sink suppresses further dispatches during a lightweight 50&nbsp;ms
 * monotonic cooldown window.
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

    /**
     * Device Power HAL does not support or permit workload-increase hints ({@code ENOTSUP} or
     * {@code EPERM}).
     */
    public static final int RESULT_NOT_SUPPORTED = -4;

    /** IPC communication with the Power HAL failed ({@code EPIPE}). */
    public static final int RESULT_PIPE = -5;

    /** Hint request carried an invalid argument ({@code EINVAL}). */
    public static final int RESULT_INVALID_ARG = -6;

    /** Unrecognized error status returned by the native ADPF call. */
    public static final int RESULT_UNKNOWN = -7;

    /** Monotonic cooldown applied after {@link #RESULT_RATE_LIMITED} (50 ms). */
    static final long RATE_LIMIT_COOLDOWN_NANOS = 50_000_000L;

    interface Clock {
        long elapsedRealtimeNanos();
    }

    private static final Clock SYSTEM_CLOCK =
            new Clock() {
                @Override
                public long elapsedRealtimeNanos() {
                    return SystemClock.elapsedRealtimeNanos();
                }
            };

    private static volatile Clock sClockOverride;

    private final Object mLock = new Object();
    private final AdpfNativeBridge.Ops mOps;
    private long mNativeSessionHandle;
    private boolean mClosed;
    private boolean mCpuDisabledByHal;
    private boolean mGpuDisabledByHal;
    private boolean mInRateLimitCooldown;
    private long mLastRateLimitedNanos;
    private int mDispatchedHintCount;
    private int mAcceptedHintCount;
    private int mRateLimitedHintCount;
    private int mGpuDispatchedHintCount;
    private int mGpuAcceptedHintCount;
    private int mLastResultCode = RESULT_UNAVAILABLE;

    private AdpfWorkloadHintSink(final AdpfNativeBridge.Ops ops, final long nativeSessionHandle) {
        mOps = ops;
        mNativeSessionHandle = nativeSessionHandle;
    }

    static void setClockForTest(final Clock clock) {
        sClockOverride = clock;
    }

    private static long nowNanos() {
        final Clock override = sClockOverride;
        return override != null
                ? override.elapsedRealtimeNanos()
                : SYSTEM_CLOCK.elapsedRealtimeNanos();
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
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            return false;
        }
        return AdpfNativeBridge.ops().isSupported();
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
    @NonNull
    public static AdpfWorkloadHintSink create() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            return new AdpfWorkloadHintSink(null, 0L);
        }
        final AdpfNativeBridge.Ops ops = AdpfNativeBridge.ops();
        if (!ops.isSupported()) {
            return new AdpfWorkloadHintSink(null, 0L);
        }
        final long handle = ops.createSessionForCurrentThread(0L);
        if (handle == 0L) {
            return new AdpfWorkloadHintSink(null, 0L);
        }
        return new AdpfWorkloadHintSink(ops, handle);
    }

    /**
     * Reports whether this sink currently holds an active native ADPF session that can dispatch
     * hints.
     *
     * @return {@code true} if a native session is open, {@link #close()} has not been called, and
     *     the sink has not closed its session due to terminal HAL failures (both CPU and GPU
     *     disabled via {@link #RESULT_NOT_SUPPORTED}, or {@link #RESULT_PIPE})
     */
    public boolean isActive() {
        synchronized (mLock) {
            return !mClosed
                    && !(mCpuDisabledByHal && mGpuDisabledByHal)
                    && mOps != null
                    && mNativeSessionHandle != 0L;
        }
    }

    @Override
    public void notifyWorkloadIncrease(
            final boolean cpu, final boolean gpu, @NonNull final Reason reason) {
        Objects.requireNonNull(reason, "reason");
        dispatchLocked(cpu, gpu, AdpfNativeBridge.toReasonCode(reason));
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
        dispatchLocked(false, true, AdpfNativeBridge.REASON_GPU_BURST);
    }

    private void dispatchLocked(final boolean cpu, final boolean gpu, final int reasonCode) {
        synchronized (mLock) {
            if (mClosed || mOps == null || mNativeSessionHandle == 0L) {
                return;
            }
            final boolean effectiveCpu = cpu && !mCpuDisabledByHal;
            final boolean effectiveGpu = gpu && !mGpuDisabledByHal;
            if (!effectiveCpu && !effectiveGpu) {
                return;
            }
            if (mInRateLimitCooldown) {
                if (nowNanos() - mLastRateLimitedNanos < RATE_LIMIT_COOLDOWN_NANOS) {
                    return;
                }
                mInRateLimitCooldown = false;
            }
            mDispatchedHintCount++;
            if (effectiveGpu) {
                mGpuDispatchedHintCount++;
            }
            final int result =
                    mOps.notifyWorkloadIncrease(
                            mNativeSessionHandle, effectiveCpu, effectiveGpu, reasonCode);
            mLastResultCode = result;
            if (result == RESULT_OK) {
                mAcceptedHintCount++;
                if (effectiveGpu) {
                    mGpuAcceptedHintCount++;
                }
            } else if (result == RESULT_RATE_LIMITED) {
                mRateLimitedHintCount++;
                mInRateLimitCooldown = true;
                mLastRateLimitedNanos = nowNanos();
            } else if (result == RESULT_PIPE) {
                mCpuDisabledByHal = true;
                mGpuDisabledByHal = true;
                releaseSessionLocked();
            } else if (result == RESULT_NOT_SUPPORTED) {
                if (effectiveGpu) {
                    mGpuDisabledByHal = true;
                } else {
                    mCpuDisabledByHal = true;
                }
                if (mCpuDisabledByHal && mGpuDisabledByHal) {
                    releaseSessionLocked();
                }
            }
        }
    }

    private void releaseSessionLocked() {
        final long handle = mNativeSessionHandle;
        final AdpfNativeBridge.Ops ops = mOps;
        mNativeSessionHandle = 0L;
        if (ops != null && handle != 0L) {
            ops.closeSession(handle);
        }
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
        synchronized (mLock) {
            if (mClosed) {
                return;
            }
            mClosed = true;
            releaseSessionLocked();
        }
    }
}
