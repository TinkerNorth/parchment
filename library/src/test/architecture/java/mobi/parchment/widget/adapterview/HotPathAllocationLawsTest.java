// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.database.DataSetObserver;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.engine.CarouselEngine;
import mobi.parchment.engine.ExtentSumEngine;
import mobi.parchment.engine.ScrollPhysicsEngine;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Pure-JVM allocation laws verifying strict 0 B steady-state heap allocation on Layer-0 geometry,
 * physics, spatial index, parallax projection, and cache hot paths.
 *
 * <p>Runs WITHOUT Robolectric and requires {@code -XX:-DoEscapeAnalysis} (enforced by an explicit
 * escape-analysis canary) so HotSpot C2 scalar replacement cannot mask allocations that ART would
 * allocate on Android devices.
 */
public final class HotPathAllocationLawsTest {
    private static final int WARMUP_RUNS = 500;
    private static final int MEASUREMENT_TRIALS = 5;
    private static final int CANARY_WARMUP_ITERATIONS = 25_000;
    private static final int CANARY_MEASURED_ITERATIONS = 128;

    private static MethodHandle sGetAllocatedBytes;
    private static long sReadCostBytes;

    // Volatile sink prevents dead-code elimination without allocating.
    private static volatile long sSink;

    private static final class NonEscapingCanaryBox {
        final int mFirst;
        final int mSecond;

        NonEscapingCanaryBox(final int first, final int second) {
            mFirst = first;
            mSecond = second;
        }
    }

    @BeforeClass
    public static void setUpThreadAllocationTracking() throws Throwable {
        assertNoJacocoInstrumentation(ExtentSumEngine.class);
        // Resolve com.sun.management.ThreadMXBean via MethodHandle so unit-test javac compiles
        // cleanly against android.jar while invoking getCurrentThreadAllocatedBytes() with 0 B
        // runtime overhead on the host JVM.
        final Class<?> factoryClass = Class.forName("java.lang.management.ManagementFactory");
        final Object rawBean = factoryClass.getMethod("getThreadMXBean").invoke(null);
        final Class<?> sunThreadBeanClass = Class.forName("com.sun.management.ThreadMXBean");
        assertTrue(
                "HotPathAllocationLawsTest requires com.sun.management.ThreadMXBean",
                sunThreadBeanClass.isInstance(rawBean));
        final boolean supported =
                (Boolean)
                        sunThreadBeanClass
                                .getMethod("isThreadAllocatedMemorySupported")
                                .invoke(rawBean);
        assertTrue("JVM must support thread allocated memory measurement", supported);
        final boolean enabled =
                (Boolean)
                        sunThreadBeanClass
                                .getMethod("isThreadAllocatedMemoryEnabled")
                                .invoke(rawBean);
        if (!enabled) {
            sunThreadBeanClass
                    .getMethod("setThreadAllocatedMemoryEnabled", boolean.class)
                    .invoke(rawBean, Boolean.TRUE);
        }
        final Method getCurrentBytes =
                sunThreadBeanClass.getMethod("getCurrentThreadAllocatedBytes");
        sGetAllocatedBytes =
                MethodHandles.publicLookup().unreflect(getCurrentBytes).bindTo(rawBean);

        // Prime first-read overhead and calibrate back-to-back ThreadMXBean read cost.
        sSink ^= currentThreadAllocatedBytes();
        long minReadCost = Long.MAX_VALUE;
        for (int i = 0; i < 64; i++) {
            final long before = currentThreadAllocatedBytes();
            final long after = currentThreadAllocatedBytes();
            final long delta = Math.max(0L, after - before);
            if (delta < minReadCost) {
                minReadCost = delta;
            }
        }
        sReadCostBytes = minReadCost;
    }

    static void assertNoJacocoInstrumentation(final Class<?> probeTarget) {
        for (final Field field : probeTarget.getDeclaredFields()) {
            assertFalse(
                    probeTarget.getName()
                            + " carries $jacocoData; allocation laws must run via"
                            + " testDebugAllocationLaws without JaCoCo instrumentation",
                    "$jacocoData".equals(field.getName()));
        }
        try {
            Class.forName("org.jacoco.agent.rt.RT");
            fail(
                    "JaCoCo runtime agent (org.jacoco.agent.rt.RT) is active; allocation laws"
                            + " must run via testDebugAllocationLaws without JaCoCo"
                            + " instrumentation");
        } catch (final ClassNotFoundException expected) {
            // Expected: JVM is uninstrumented.
        }
    }

    private static long currentThreadAllocatedBytes() {
        try {
            return (long) sGetAllocatedBytes.invokeExact();
        } catch (final Throwable t) {
            throw new AssertionError("Failed to read thread allocated bytes", t);
        }
    }

    private static long fewestAllocatedBytesDuring(final int runs, final Runnable workload) {
        long minBytes = Long.MAX_VALUE;
        for (int trial = 0; trial < runs; trial++) {
            final long before = currentThreadAllocatedBytes();
            workload.run();
            final long after = currentThreadAllocatedBytes();
            final long allocated = Math.max(0L, (after - before) - sReadCostBytes);
            if (allocated < minBytes) {
                minBytes = allocated;
            }
        }
        return minBytes;
    }

    static void assertZeroBytesAllocated(final String label, final Runnable workload) {
        for (int i = 0; i < WARMUP_RUNS; i++) {
            workload.run();
        }
        final long bytes = fewestAllocatedBytesDuring(MEASUREMENT_TRIALS, workload);
        assertEquals(label + " must allocate 0 B in steady state", 0L, bytes);
    }

    @Test
    public void escapeAnalysisIsDisabledCanary() {
        long acc = 0L;
        for (int i = 0; i < CANARY_WARMUP_ITERATIONS; i++) {
            final NonEscapingCanaryBox box = new NonEscapingCanaryBox(i, i ^ 0x5A5A);
            acc += box.mFirst + box.mSecond;
        }
        sSink ^= acc;

        final long allocated =
                fewestAllocatedBytesDuring(
                        MEASUREMENT_TRIALS,
                        () -> {
                            long local = 0L;
                            for (int i = 0; i < CANARY_MEASURED_ITERATIONS; i++) {
                                final NonEscapingCanaryBox box =
                                        new NonEscapingCanaryBox(i, i ^ 0x5A5A);
                                local += box.mFirst + box.mSecond;
                            }
                            sSink ^= local;
                        });
        assertTrue(
                "Expected > 0 B for non-escaping allocations (is -XX:-DoEscapeAnalysis enabled?);"
                        + " got "
                        + allocated
                        + " B",
                allocated > 0L);
    }

    @Test
    public void extentSumEngineAndSparseDeltaQueriesAllocateZeroBytes() {
        final ExtentSumEngine tree = new ExtentSumEngine();
        for (int run = 0; run < 200; run++) {
            assertTrue(tree.appendRun(50, 96L + (run % 7) * 16L));
        }
        final ExtentSumEngine.SparseDeltaIndex deltas = new ExtentSumEngine.SparseDeltaIndex();
        for (int i = 0; i < 256; i++) {
            assertTrue(deltas.addDelta(i * 37, (i % 2 == 0 ? 12L : -8L)));
        }

        assertZeroBytesAllocated(
                "ExtentSumEngine + SparseDeltaIndex steady-state queries",
                new ExtentQueries(tree, deltas));
    }

    private static final class ExtentQueries implements Runnable {
        private final ExtentSumEngine mTree;
        private final ExtentSumEngine.SparseDeltaIndex mDeltas;
        private final long mTotal;

        private ExtentQueries(
                final ExtentSumEngine tree, final ExtentSumEngine.SparseDeltaIndex deltas) {
            mTree = tree;
            mDeltas = deltas;
            mTotal = tree.totalExtent();
        }

        @Override
        public void run() {
            long sum = 0L;
            for (int i = 0; i < 64; i++) {
                final int pos = (i * 151) % 10_000;
                final long start = mTree.start(pos);
                final long step = mTree.stepAt(pos);
                final int found = mTree.find(Math.min(mTotal, start + 1L));
                sum += start + step + found + mDeltas.deltaAt(pos) + mDeltas.prefixSum(pos);
            }
            sSink ^= sum;
        }
    }

    @Test
    public void scrollPhysicsSteadyStateStepsAndQueriesAllocateZeroBytes() {
        final ScrollPhysicsEngine physics = new ScrollPhysicsEngine();
        assertZeroBytesAllocated(
                "ScrollPhysicsEngine decelerate/linear/fling/spring step & queries",
                () -> {
                    long acc = 0L;
                    final long t0 = 1_000_000_000L;

                    physics.startDecelerate(1_200.0, 240_000_000L, t0);
                    for (int f = 1; f <= 16; f++) {
                        final long now = t0 + f * 16_000_000L;
                        physics.step(now);
                        acc += physics.currentOffsetInt();
                        acc += Double.doubleToRawLongBits(physics.velocityAtNanos(now));
                    }

                    physics.startLinear(-640.0, 180_000_000L, t0);
                    for (int f = 1; f <= 12; f++) {
                        final long now = t0 + f * 16_000_000L;
                        physics.step(now);
                        acc += Double.doubleToRawLongBits(physics.positionAtNanos(now));
                    }

                    physics.startFling(4_800.0, 0.015, 420f, t0);
                    for (int f = 1; f <= 20; f++) {
                        final long now = t0 + f * 16_000_000L;
                        physics.step(now);
                        acc += physics.currentOffsetInt();
                    }

                    final double omega = ScrollPhysicsEngine.chooseSnapOmega(320.0, 1_400.0, 420f);
                    physics.startCriticalSpring(0.0, 320.0, 1_400.0, omega, t0);
                    for (int f = 1; f <= 20; f++) {
                        final long now = t0 + f * 16_000_000L;
                        physics.step(now);
                        acc += Double.doubleToRawLongBits(physics.currentOffset());
                        acc += Double.doubleToRawLongBits(physics.currentVelocity());
                    }
                    sSink ^= acc;
                });
    }

    @Test
    public void carouselGeometrySteadyStateFrameEvaluationAllocatesZeroBytes() {
        final CarouselEngine[] geometries =
                new CarouselEngine[] {
                    CarouselGeometry.create(
                            1080, 16, 480, 120, MaskedCarouselView.Preset.HERO, 40, false),
                    CarouselGeometry.create(
                            1080, 16, 480, 120, MaskedCarouselView.Preset.CENTERED_HERO, 40, true),
                    CarouselGeometry.create(
                            1080, 16, 320, 96, MaskedCarouselView.Preset.MULTI_BROWSE, 40, false),
                    CarouselGeometry.create(
                            1080, 16, 360, 0, MaskedCarouselView.Preset.UNCONTAINED, 40, true),
                    CarouselGeometry.create(
                            1080, 0, 1080, 0, MaskedCarouselView.Preset.FULL_SCREEN, 40, true),
                };

        assertZeroBytesAllocated(
                "CarouselEngine all-preset frame evaluation",
                () -> {
                    long acc = 0L;
                    for (int g = 0; g < geometries.length; g++) {
                        final CarouselEngine geo = geometries[g];
                        final long scroll = (long) geo.step() * 7L + 137L;
                        final long first = geo.firstSlot(scroll);
                        final long end = geo.endExclusiveSlot(scroll);
                        acc += geo.focalPosition(scroll);
                        for (long slot = first; slot < end; slot++) {
                            final int start = geo.startForSlot(slot, scroll);
                            final int stop = geo.endForSlot(slot, scroll);
                            final int exposed = geo.exposedInViewport(start, stop);
                            acc += start + stop + exposed;
                            acc += Float.floatToRawIntBits(geo.maskFraction(exposed));
                            acc += Float.floatToRawIntBits(geo.focalFraction(exposed));
                            if (geo.isPrimarySlotForPosition(slot, scroll, first, end)) {
                                acc += geo.adapterPosition(slot);
                            }
                        }
                    }
                    sSink ^= acc;
                });
    }

    @Test
    public void parallaxProjectionSteadyStateResolveAllocatesZeroBytes() {
        final FixedUniformPlane fg = new FixedUniformPlane(24, 1080, 24, 520L, false);
        final FixedUniformPlane bg = new FixedUniformPlane(24, 1080, 0, 1440L, false);
        final FixedUniformPlane fgCirc = new FixedUniformPlane(12, 1080, 16, 480L, true);
        final FixedUniformPlane bgCirc = new FixedUniformPlane(12, 1080, 0, 1280L, true);
        final ParallaxOptions continuous = ParallaxOptions.DEFAULT;
        final ParallaxOptions isolated =
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build();
        final ParallaxOptions wrap =
                new ParallaxOptions.Builder().seam(ParallaxOptions.Seam.WRAP).build();
        final ParallaxProjection projection = new ParallaxProjection();

        assertZeroBytesAllocated(
                "ParallaxProjection continuous/subpixel/isolated/wrap resolve",
                () -> {
                    long acc = 0L;
                    for (int step = 0; step < 24; step++) {
                        final long start = -step * 23L;
                        final double subpixel = (step % 5 - 2) * 0.17;
                        if (projection.resolve(
                                fg,
                                6,
                                start,
                                subpixel,
                                SnapPosition.center,
                                bg,
                                continuous,
                                false)) {
                            acc += projection.mScene + projection.mStart;
                            acc += Double.doubleToRawLongBits(projection.mSubpixel);
                        }
                        if (projection.resolve(
                                fg, 6, start, 0.0, SnapPosition.start, bg, isolated, false)) {
                            acc += projection.handoffScene(1);
                            acc += Double.doubleToRawLongBits(projection.handoffDistancePx(1));
                        }
                        if (projection.resolve(
                                fgCirc,
                                11,
                                start,
                                0.25,
                                SnapPosition.center,
                                bgCirc,
                                wrap,
                                false)) {
                            acc += projection.peekTargetScene(11, bgCirc.count());
                        }
                    }
                    sSink ^= acc;
                });
    }

    @Test
    public void masonryIndexCollectVisibleAllocatesZeroBytes() {
        final int itemCount = 10_000;
        final ItemAspectRatios ratios =
                position -> {
                    switch (position % 4) {
                        case 0:
                            return 0.75f;
                        case 1:
                            return 1.0f;
                        case 2:
                            return 1.333f;
                        default:
                            return 1.5f;
                    }
                };
        final MasonryIndex index = new MasonryIndex(ratios, 1080, 3, 12, 12);
        index.ensurePosition(itemCount - 1, itemCount);
        final long maxTop = Math.max(0L, index.knownHeight() - 2400L);

        assertZeroBytesAllocated(
                "MasonryIndex.collectVisible 10k sliding viewport",
                () -> {
                    long acc = 0L;
                    for (int step = 0; step < 32; step++) {
                        final long start = (maxTop * step) / 32L;
                        final int visible = index.collectVisible(start, start + 1920L, itemCount);
                        for (int i = 0; i < visible; i++) {
                            final int pos = index.visiblePosition(i);
                            acc +=
                                    pos
                                            + index.left(pos)
                                            + index.width(pos)
                                            + index.lane(pos)
                                            + index.top(pos)
                                            + index.bottom(pos);
                        }
                    }
                    sSink ^= acc;
                });
    }

    @Test
    public void justifiedIndexCollectVisibleAllocatesZeroBytes() {
        final int itemCount = 10_000;
        final ItemAspectRatios ratios =
                position -> {
                    switch (position % 5) {
                        case 0:
                            return 1.6f;
                        case 1:
                            return 0.8f;
                        case 2:
                            return 1.25f;
                        case 3:
                            return 1.0f;
                        default:
                            return 1.45f;
                    }
                };
        final JustifiedIndex index = new JustifiedIndex(ratios, 1080, 220, 12);
        index.ensurePosition(itemCount - 1, itemCount);
        final long maxTop = Math.max(0L, index.knownHeight() - 2400L);

        assertZeroBytesAllocated(
                "JustifiedIndex.collectVisible 10k sliding viewport",
                () -> {
                    long acc = 0L;
                    for (int step = 0; step < 32; step++) {
                        final long start = (maxTop * step) / 32L;
                        final int visible = index.collectVisible(start, start + 1920L, itemCount);
                        for (int i = 0; i < visible; i++) {
                            final int pos = index.visiblePosition(i);
                            acc +=
                                    pos
                                            + index.left(pos)
                                            + index.width(pos)
                                            + index.lane(pos)
                                            + index.top(pos)
                                            + index.bottom(pos);
                        }
                    }
                    sSink ^= acc;
                });
    }

    @Test
    public void reusingARowForStableIdsAndBothPreparationEstimatesAllocatesZeroBytes() {
        final ScrapPoolRegistry scrap = new ScrapPoolRegistry();
        final AdapterViewManager recycler = new AdapterViewManager();
        final BoundAndUpdateCache cache = new BoundAndUpdateCache(recycler, scrap);
        final PreparedJobPool jobs = new PreparedJobPool(recycler, cache, null, scrap);
        final AdapterBindingStrategy rows = AdapterBindingStrategy.forAdapter(new StableRows());
        final AdapterViewManager.Entry reusable = new AdapterViewManager.Entry(null, 0);
        scrap.takeAllForSwap(1);
        // A legacy adapter without a donor or worker needs its entire estimate on the UI thread.
        final long cost = jobs.estimateUiPrepNanos(rows, 0);
        assertTrue(cost > 0L);
        assertEquals(cost, jobs.estimateRemainingPrepNanos(rows, 0));
        assertZeroBytesAllocated(
                "Stable row metadata and preparation estimates without a donor",
                () -> {
                    long sum = 0L;
                    for (int position = 0; position < rows.count(); position++) {
                        final AdapterViewManager.Entry entry =
                                cache.populateFreshEntry(reusable, null, 0, null, null, position);
                        cache.recordStableId(
                                rows,
                                entry,
                                recycler.bindingToken(),
                                cache.adapterSwapGeneration());
                        sum += entry.mId;
                        sum += jobs.estimateRemainingPrepNanos(rows, position);
                        sum += jobs.estimateUiPrepNanos(rows, position);
                    }
                    sSink = sum;
                });
        final long count = rows.count();
        assertEquals(count * (count - 1) / 2 + count * 2 * cost, sSink);
    }

    // Implement Adapter directly so the host JVM never constructs an Android BaseAdapter.
    private static final class StableRows implements Adapter {
        @Override
        public void registerDataSetObserver(final DataSetObserver observer) {}

        @Override
        public void unregisterDataSetObserver(final DataSetObserver observer) {}

        @Override
        public int getCount() {
            return 256;
        }

        @Override
        public boolean isEmpty() {
            return false;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public int getItemViewType(final int position) {
            return 0;
        }

        @Override
        public int getViewTypeCount() {
            return 1;
        }

        @Override
        public Object getItem(final int position) {
            throw new AssertionError("Estimating work must not fetch a model");
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            throw new AssertionError("Estimating work must not bind a view");
        }
    }

    @Test
    public void boundViewCacheSteadyStateSelectionAllocatesZeroBytes() {
        final BoundViewCache<FixedSlot> cache = new BoundViewCache<>(64);
        final List<FixedSlot> entries = new ArrayList<>(16);
        for (int i = 0; i < 16; i++) {
            final FixedSlot slot = new FixedSlot(i * 3);
            slot.setMainQueue(i % 2 == 0);
            slot.setCacheFreq(i % 3);
            slot.setCacheSeq(i + 1L);
            entries.add(slot);
        }
        cache.updateViewport(10, 18, 1, false);
        cache.setLandingZone(24, 30);
        cache.recordEviction(99);

        assertZeroBytesAllocated(
                "BoundViewCache steady-state victim selection & ghost lookup",
                () -> {
                    long acc = 0L;
                    for (int step = 0; step < 32; step++) {
                        cache.updateViewport(10 + step, 18 + step, 1, (step & 1) == 0);
                        acc += cache.selectEvictionIndex(entries, 0, 16, false);
                        acc += cache.shouldAdmitDetached(entries, 0, 16, 20 + step) ? 1 : 0;
                        acc += cache.containsGhost(99) ? 1 : 0;
                    }
                    sSink ^= acc;
                });
    }

    private static final class FixedUniformPlane implements ParallaxProjection.ViewPlane {
        private final int mCount;
        private final int mViewport;
        private final int mSpacing;
        private final long mCellExtent;
        private final boolean mCircular;

        FixedUniformPlane(
                final int count,
                final int viewport,
                final int spacing,
                final long cellExtent,
                final boolean circular) {
            mCount = count;
            mViewport = viewport;
            mSpacing = spacing;
            mCellExtent = cellExtent;
            mCircular = circular;
        }

        @Override
        public int count() {
            return mCount;
        }

        @Override
        public int viewport() {
            return mViewport;
        }

        @Override
        public int spacing() {
            return mSpacing;
        }

        @Override
        public boolean circular() {
            return mCircular;
        }

        @Override
        public long generation() {
            return 1L;
        }

        @Override
        public long key(final int cell) {
            return cell + 1L;
        }

        @Override
        public long extent(final int cell) {
            return mCellExtent;
        }

        @Override
        public long distance(final int first, final int last, final boolean traverse) {
            return (long) (last - first) * (mCellExtent + mSpacing);
        }
    }

    private static final class FixedSlot implements BoundViewCache.Slot {
        private final int mPosition;
        private int mFreq;
        private boolean mMainQueue;
        private long mSeq;
        private boolean mPrefetched;

        FixedSlot(final int position) {
            mPosition = position;
        }

        @Override
        public int position() {
            return mPosition;
        }

        @Override
        public int cacheFreq() {
            return mFreq;
        }

        @Override
        public void setCacheFreq(final int freq) {
            mFreq = freq;
        }

        @Override
        public boolean isMainQueue() {
            return mMainQueue;
        }

        @Override
        public void setMainQueue(final boolean main) {
            mMainQueue = main;
        }

        @Override
        public long cacheSeq() {
            return mSeq;
        }

        @Override
        public void setCacheSeq(final long seq) {
            mSeq = seq;
        }

        @Override
        public boolean isPrefetched() {
            return mPrefetched;
        }

        @Override
        public void setPrefetched(final boolean prefetched) {
            mPrefetched = prefetched;
        }
    }
}
