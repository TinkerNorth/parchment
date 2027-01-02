// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import com.sun.management.HotSpotDiagnosticMXBean;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import mobi.parchment.compose.lazy.testing.AllocationFrame;
import mobi.parchment.compose.lazy.testing.AllocationRunner;
import mobi.parchment.compose.lazy.testing.AllocationWorkloads;

/** Measures steady-state frame work on one thread in a fresh, uninstrumented host VM. */
public final class AllocHotPathSuite implements AllocationRunner {
    private static final int TRIALS = 5;
    private static final int CONTROL_ITERATIONS = 25_000;
    private static final int CONTROL_BYTES = 32;
    private final Sampler mSampler;
    private final List<Probe> mProbes = new ArrayList<>();

    private record Probe(String name, int iterations, AllocationFrame frame) {}

    private AllocHotPathSuite() {
        final HotSpotDiagnosticMXBean vm =
                ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
        if (!"false".equals(vm.getVMOption("DoEscapeAnalysis").getValue())) {
            throw new IllegalStateException("Run with -XX:-DoEscapeAnalysis");
        }
        final ThreadMXBean counter = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        if (!counter.isThreadAllocatedMemoryEnabled()
                || counter.getCurrentThreadAllocatedBytes() < 0) {
            throw new IllegalStateException("Current-thread allocation counters unavailable");
        }
        mSampler = new Sampler(counter);
    }

    public static void main(final String[] args) {
        final AllocHotPathSuite suite = new AllocHotPathSuite();
        suite.verifyCounter();
        System.out.println(System.getProperty("java.version"));
        // Resolve every fixture name and set up its state before any frame becomes hot.
        new AllocationWorkloads().run(suite);
        for (final Probe probe : suite.mProbes) {
            suite.report(probe);
        }
        System.err.println("Frame checksum " + suite.mSampler.mSink);
    }

    // Initialize the sampling loop before the first workload. HotSpot can allocate strings on
    // the measuring thread when compiling a hot loop during an early trial.
    private void verifyCounter() {
        final long[] bytes =
                mSampler.sample(new CounterControl(), 0, CONTROL_ITERATIONS, new long[TRIALS]);
        for (final long observed : bytes) {
            if (observed < CONTROL_ITERATIONS * CONTROL_BYTES) {
                throw new IllegalStateException("Failed to measure known byte array allocations");
            }
        }
    }

    private static final class CounterControl implements AllocationFrame {
        private volatile byte[] mBuffer;

        @Override
        public long run(final int iteration) {
            mBuffer = new byte[CONTROL_BYTES];
            return mBuffer.length;
        }
    }

    @Override
    public void measure(final String name, final int iterations, final AllocationFrame frame) {
        mProbes.add(new Probe(name, iterations, frame));
    }

    private void report(final Probe probe) {
        final int iterations = probe.iterations();
        final int warmup = iterations / 5;
        final long[] elapsed = new long[TRIALS];
        final long[] allocated = mSampler.sample(probe.frame(), warmup, iterations, elapsed);
        for (int trial = 0; trial < TRIALS; trial++) {
            System.out.printf(
                    Locale.ROOT,
                    "%s %d %d %d %d%n",
                    probe.name(),
                    warmup,
                    iterations,
                    elapsed[trial],
                    allocated[trial]);
        }
    }

    // Keep string constants out of the class that owns the hot loop. Resolving even
    // an unused diagnostic message during compilation can charge bytes to this thread.
    private static final class Sampler {
        private final ThreadMXBean mCounter;
        private long mSink;

        Sampler(final ThreadMXBean counter) {
            mCounter = counter;
        }

        private long[] sample(
                final AllocationFrame frame,
                final int warmup,
                final int iterations,
                final long[] elapsed) {
            for (int i = 0; i < warmup; i++) {
                mSink += frame.run(i);
            }
            final long[] allocated = new long[TRIALS];
            for (int trial = 0; trial < TRIALS; trial++) {
                final long before = mCounter.getCurrentThreadAllocatedBytes();
                final long start = System.nanoTime();
                for (int i = 0; i < iterations; i++) {
                    mSink += frame.run(trial * iterations + i);
                }
                elapsed[trial] = System.nanoTime() - start;
                allocated[trial] = mCounter.getCurrentThreadAllocatedBytes() - before;
            }
            return allocated;
        }
    }
}
