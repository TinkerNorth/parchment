// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.NonNull;

/**
 * Optional callback notified when a Parchment collection enters a transient scroll burst that may
 * benefit from an upfront performance hint (such as Android 16+ ADPF {@code
 * APerformanceHint_notifyWorkloadIncrease}).
 *
 * <p>Core {@code :library} remains pure Java with zero native binaries; install an optional
 * implementation via {@link AbstractAdapterView#setWorkloadHintSink(WorkloadHintSink)}.
 */
public interface WorkloadHintSink {

    /** Scroll lifecycle transition that triggered a transient workload-increase hint. */
    enum Reason {
        /** User touched down on an idle collection after sufficient idle dwell. */
        TOUCH_DOWN,
        /** User launched a fast fling meeting or exceeding the burst velocity threshold. */
        FLING_START,
        /** Application initiated a programmatic scroll, jump, or selection seek. */
        PROGRAMMATIC_JUMP
    }

    /**
     * Notifies the sink of an upcoming transient workload increase.
     *
     * @param cpu {@code true} to hint an upcoming CPU workload increase
     * @param gpu {@code true} to hint an upcoming GPU workload increase
     * @param reason scroll lifecycle transition that triggered this hint
     */
    void notifyWorkloadIncrease(boolean cpu, boolean gpu, @NonNull Reason reason);

    /**
     * Optionally notifies the sink of an upcoming GPU-heavy rendering burst (such as rounded shader
     * masking, multi-plane parallax composition, or 3D card transforms).
     *
     * <p>The default implementation preserves source and binary compatibility with existing {@link
     * WorkloadHintSink} implementations by delegating active GPU requests to {@link
     * #notifyWorkloadIncrease(boolean, boolean, Reason)} with {@code cpu = false}, {@code gpu =
     * true}, and {@link Reason#PROGRAMMATIC_JUMP}.
     *
     * @param gpu {@code true} to emit a GPU workload-increase hint; {@code false} is a no-op
     * @param durationNanos nonnegative expected burst duration hint in nanoseconds ({@code 0L} when
     *     unspecified)
     * @throws IllegalArgumentException if {@code durationNanos} is negative
     */
    default void notifyGpuWorkloadIncrease(final boolean gpu, final long durationNanos) {
        if (durationNanos < 0L) {
            throw new IllegalArgumentException(
                    "GPU workload duration must be nonnegative: " + durationNanos);
        }
        if (!gpu) {
            return;
        }
        notifyWorkloadIncrease(false, true, Reason.PROGRAMMATIC_JUMP);
    }

    /**
     * Convenience overload notifying the sink of an upcoming GPU-heavy rendering burst with an
     * unspecified duration.
     */
    default void notifyGpuWorkloadIncrease() {
        notifyGpuWorkloadIncrease(true, 0L);
    }
}
