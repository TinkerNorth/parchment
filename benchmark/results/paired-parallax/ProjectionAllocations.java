// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;

/** Standalone HotSpot allocation measurement of the geometry calculation after map construction. */
public final class ProjectionAllocations {
    private static final int CELLS = 4096;
    private static final int REPETITIONS = 2_000_000;
    private static volatile long mChecksum;

    private ProjectionAllocations() {}

    public static void main(final String[] args) {
        final ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        final ParallaxProjection projection = new ParallaxProjection();
        final FixedPlane front = new FixedPlane(64);
        final FixedPlane back = new FixedPlane(96);
        final long[] keys = new long[CELLS];
        for (int i = 0; i < CELLS; i++) keys[i] = i;
        final ParallaxOptions keyed =
                new ParallaxOptions.Builder().sceneMap(new ParallaxSceneMap(keys, keys)).build();
        measure("ordinal", bean, projection, front, back, ParallaxOptions.DEFAULT);
        measure("keyed", bean, projection, front, back, keyed);
    }

    private static void measure(
            final String mode,
            final ThreadMXBean bean,
            final ParallaxProjection projection,
            final FixedPlane front,
            final FixedPlane back,
            final ParallaxOptions options) {
        run(projection, front, back, options, REPETITIONS);
        final long cpuStart = bean.getCurrentThreadCpuTime();
        final long before = bean.getCurrentThreadAllocatedBytes();
        run(projection, front, back, options, REPETITIONS);
        final long allocated = bean.getCurrentThreadAllocatedBytes() - before;
        final long cpu = bean.getCurrentThreadCpuTime() - cpuStart;
        System.out.println(
                mode
                        + " resolutions="
                        + REPETITIONS
                        + " bytes="
                        + allocated
                        + " cpu_ns="
                        + cpu
                        + " checksum="
                        + mChecksum);
    }

    private static void run(
            final ParallaxProjection projection,
            final FixedPlane front,
            final FixedPlane back,
            final ParallaxOptions options,
            final int iterations) {
        long sum = 0;
        for (int i = 0; i < iterations; i++) {
            final int position = (i / 64) % CELLS;
            final long start = -(i % 64);
            if (!projection.resolve(
                    front, position, start, SnapPosition.center, back, options, false)) {
                throw new AssertionError("Missing projection");
            }
            sum += (long) projection.mScene * 96 - projection.mStart;
        }
        mChecksum = sum;
    }

    private static final class FixedPlane implements ParallaxProjection.ViewPlane {
        private final int mWidth;

        FixedPlane(final int width) {
            mWidth = width;
        }

        @Override
        public long extent(final int cell) {
            return mWidth;
        }

        @Override
        public int viewport() {
            return 480;
        }

        @Override
        public long distance(final int first, final int last, final boolean traverse) {
            return (long) (last - first) * mWidth;
        }

        @Override
        public long key(final int cell) {
            return cell;
        }

        @Override
        public long generation() {
            return 0;
        }

        @Override
        public boolean circular() {
            return false;
        }

        @Override
        public int spacing() {
            return 0;
        }

        @Override
        public int count() {
            return CELLS;
        }
    }
}
