// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.Region;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Branch coverage for {@link ScrapPoolRegistry}, {@link AsyncPoolWarmer}, and {@link
 * HardwareSurfaceHostSlot}.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class ScrapPoolAsyncWarmerAndSurfaceSlotBranchTest {

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @Test
    public void scrapPoolRegistryEwmaCapacityOfferAndDrainBranches() {
        final ScrapPoolRegistry registry = new ScrapPoolRegistry();
        registry.takeAllForSwap(2);
        assertEquals(2, registry.typeCount());
        assertNull(registry.poolOrNull(-1));
        assertNull(registry.poolOrNull(2));
        final ScrapPoolRegistry.Pool pool0 = registry.poolOrNull(0);
        assertNotNull(pool0);

        // Cold estimates before recording samples.
        assertTrue(pool0.estimateLegacyBindCostNanos(true) > 0L);
        assertTrue(pool0.estimateLegacyBindCostNanos(false) > 0L);
        assertTrue(pool0.estimateLegacyTotalCostNanos(true) > 0L);
        assertTrue(pool0.estimateLegacyTotalCostNanos(false) > 0L);

        // Record prepare/create/bind/measure/warmup/legacy with first, equal, lower, higher,
        // spike-clamped, and huge (Long.MAX_VALUE / 2) samples.
        pool0.recordPrepare(100L);
        pool0.recordPrepare(100L);
        pool0.recordPrepare(40L);
        pool0.recordPrepare(1_000_000L);
        pool0.recordCreate(Long.MAX_VALUE / 2L);
        pool0.recordCreate(Long.MAX_VALUE / 2L);
        pool0.recordCreate(Long.MAX_VALUE);
        pool0.recordBind(200L);
        pool0.recordMeasure(300L);
        pool0.recordWarmup(400L);
        pool0.recordLegacy(true, 150L);
        pool0.recordLegacy(false, 250L);
        assertTrue(pool0.estimateLegacyBindCostNanos(true) > 0L);
        assertTrue(pool0.estimateLegacyTotalCostNanos(true) > 0L);
        assertTrue(pool0.estimateLegacyTotalCostNanos(false) > 0L);

        // remainingCapacity edge cases.
        final SharedTestAdapters.FixedExtentRows adapter =
                new SharedTestAdapters.FixedExtentRows(4, 100, 50);
        assertEquals(0, registry.remainingCapacity(null, 0));
        assertEquals(0, registry.remainingCapacity(adapter, -1));
        assertEquals(0, registry.remainingCapacity(adapter, 5));
        assertTrue(registry.remainingCapacity(adapter, 0) > 0);

        // offerWarmedView rejections & acceptance.
        final AdapterBindingStrategy emptyStrategy = AdapterBindingStrategy.EMPTY;
        assertFalse(registry.offerWarmedView(emptyStrategy, 0, null, true, 1));
        final View detached = new View(mActivity);
        assertFalse(registry.offerWarmedView(emptyStrategy, 0, detached, false, 1));
        assertFalse(registry.offerWarmedView(emptyStrategy, 0, detached, true, 1));

        final AdapterBindingStrategy strategy = AdapterBindingStrategy.forAdapter(adapter);
        assertFalse(registry.offerWarmedView(strategy, -1, detached, true, 1));
        assertFalse(registry.offerWarmedView(strategy, 9, detached, true, 1));
        final View attached = new View(mActivity);
        mRoot.addView(attached);
        assertFalse(registry.offerWarmedView(strategy, 0, attached, true, 1));
        final View transientView = new View(mActivity);
        transientView.setHasTransientState(true);
        assertFalse(registry.offerWarmedView(strategy, 0, transientView, true, 1));

        registry.setScrapLimit(1);
        assertTrue(registry.offerWarmedView(strategy, 0, detached, true, 1));
        // Full scrap limit rejects second warmed view.
        assertFalse(registry.offerWarmedView(strategy, 0, new View(mActivity), true, 1));
        assertEquals(1, registry.totalScrapCount());
        registry.resetScrapLimit();

        // canPreserveAllInParentCache & reserveJumpDonors & drainSharedScrap &
        // drainLifecycleAndSharedScrap.
        assertTrue(registry.canPreserveAllInParentCache());
        final List<AdapterViewManager.Entry> boundEntries = new ArrayList<>();
        boundEntries.add(new AdapterViewManager.Entry(transientView, 0));
        boundEntries.add(new AdapterViewManager.Entry(new View(mActivity), 0));
        registry.reserveJumpDonors(boundEntries);
        assertEquals(2, pool0.mJumpDonors);

        // Add transient scrap, RowLifecycle scrap, and shared-pool scrap.
        pool0.mViews.addLast(new AdapterViewManager.Entry(transientView, 0));
        assertFalse(registry.canPreserveAllInParentCache());
        registry.reserveJumpDonors(boundEntries);
        pool0.mViews.removeLast();

        final LifecycleRowView lifecycleView = new LifecycleRowView(mActivity);
        pool0.mViews.addLast(new AdapterViewManager.Entry(lifecycleView, 0));
        assertFalse(registry.canPreserveAllInParentCache());

        final SharedRowPool sharedPool = new SharedRowPool(4);
        final AdapterViewManager.Entry sharedEntry =
                new AdapterViewManager.Entry(new View(mActivity), 1);
        sharedEntry.mSharedPool = sharedPool;
        registry.pool(1).mViews.addLast(sharedEntry);
        assertFalse(registry.canPreserveAllInParentCache());

        final List<AdapterViewManager.Entry> drainedShared = registry.drainSharedScrap();
        assertNotNull(drainedShared);
        assertEquals(1, drainedShared.size());
        final List<AdapterViewManager.Entry> drainedLifecycle =
                registry.drainLifecycleAndSharedScrap();
        assertNotNull(drainedLifecycle);
        assertEquals(1, drainedLifecycle.size());

        // hasHealthyDonor with empty scrap & shared pool donor vs null.
        pool0.mViews.clear();
        assertFalse(registry.hasHealthyDonor(pool0, null, mActivity));
        assertFalse(registry.hasHealthyDonor(pool0, sharedPool, null));
        assertFalse(registry.hasHealthyDonor(pool0, sharedPool, mActivity));
        sharedPool.offer(mActivity, new View(mActivity));
        assertTrue(registry.hasHealthyDonor(pool0, sharedPool, mActivity));
        sharedPool.close();
    }

    @Test
    public void asyncPoolWarmerSharedPoolHostDetachHookAndFailureBranches() {
        final ManualQueueExecutor exec = new ManualQueueExecutor();
        final SharedRowPool pool = new SharedRowPool(4);
        final AsyncPoolWarmer warmer =
                new AsyncPoolWarmer(mActivity, android.R.style.Theme_Light, exec);

        // Validation guards.
        try {
            warmer.warm(pool, (ctx, p, t) -> new View(ctx), -1, 1);
            fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            // Expected.
        }
        try {
            warmer.warm(pool, (ctx, p, t) -> new View(ctx), 0, -1);
            fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            // Expected.
        }

        // Zero count and closed pool early returns.
        warmer.warm(pool, (ctx, p, t) -> new View(ctx), 0, 0);
        final SharedRowPool closedPool = new SharedRowPool(2);
        closedPool.close();
        warmer.warm(closedPool, (ctx, p, t) -> new View(ctx), 0, 1);

        // SharedRowPool warm with theme wrapper, factory returning null, factory throwing, and
        // view already transient on drain.
        final AtomicInteger released = new AtomicInteger();
        warmer.warm(
                pool,
                (ctx, parent, vt) -> {
                    final LifecycleRowView row = new LifecycleRowView(ctx, released);
                    row.setHasTransientState(true);
                    return row;
                },
                0,
                1);
        warmer.warm(pool, (ctx, parent, vt) -> null, 0, 1);
        warmer.warm(
                pool,
                (ctx, parent, vt) -> {
                    throw new IllegalStateException("boom");
                },
                0,
                1);
        exec.runAll();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, released.get());

        // Close pool between worker production and main-thread drain -> releases view.
        final SharedRowPool closingPool = new SharedRowPool(2);
        warmer.warm(closingPool, (ctx, p, vt) -> new LifecycleRowView(ctx, released), 0, 1);
        exec.runAll();
        closingPool.close();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(2, released.get());

        // Host warming: two concurrent requests share one HostDetachHook (refCount 1->2->1->0),
        // then another pair where host detaches mid-warm triggering HostDetachHook.onViewDetached!
        final SharedTestViews.VerticalListView<SharedTestAdapters.FixedExtentRows> host =
                new SharedTestViews.VerticalListView<>(mActivity);
        host.setAdapter(new SharedTestAdapters.FixedExtentRows(5, 200, 80));
        mRoot.addView(host);
        ParchmentViewTestFixtures.layoutExactly(host, 200, 240);

        // Host warm with non-TypedViewFactory adapter throws IllegalStateException.
        try {
            warmer.warm(host, 0, 1);
            fail("Expected IllegalStateException");
        } catch (final IllegalStateException expected) {
            // Expected.
        }

        warmer.warm(host, (ctx, p, vt) -> new View(ctx), 0, 1);
        warmer.warm(host, (ctx, p, vt) -> new View(ctx), 0, 1);
        exec.runAll();
        shadowOf(Looper.getMainLooper()).idle();

        // Warm both host and pool concurrently, then detach host before worker runs.
        warmer.warm(pool, (ctx, p, vt) -> new View(ctx), 0, 1);
        warmer.warm(host, (ctx, p, vt) -> new LifecycleRowView(ctx, released), 0, 1);
        mRoot.removeView(host);
        exec.runAll();
        shadowOf(Looper.getMainLooper()).idle();

        // Re-attach host, enqueue a warm request, and close warmer -> hits clearAllHostDetachHooks!
        mRoot.addView(host);
        warmer.warm(host, (ctx, p, vt) -> new LifecycleRowView(ctx, released), 0, 1);
        warmer.close();
        // Post-close warm early-returns.
        warmer.warm(pool, (ctx, p, vt) -> new View(ctx), 0, 1);
        warmer.warm(host, (ctx, p, vt) -> new View(ctx), 0, 1);
        exec.runAll();
        shadowOf(Looper.getMainLooper()).idle();

        // Executor throwing RejectedExecutionException is swallowed; RuntimeException rethrown.
        final AsyncPoolWarmer rejectingWarmer =
                new AsyncPoolWarmer(
                        mActivity,
                        r -> {
                            throw new RejectedExecutionException("full");
                        });
        rejectingWarmer.warm(pool, (ctx, p, vt) -> new View(ctx), 0, 1);
        rejectingWarmer.close();

        final AsyncPoolWarmer failingWarmer =
                new AsyncPoolWarmer(
                        mActivity,
                        r -> {
                            throw new IllegalStateException("fatal");
                        });
        try {
            failingWarmer.warm(pool, (ctx, p, vt) -> new View(ctx), 0, 1);
            fail("Expected IllegalStateException");
        } catch (final IllegalStateException expected) {
            // Expected.
        }
        failingWarmer.close();
        pool.close();
    }

    @Test
    public void hardwareSurfaceHostSlotAndSurfaceHostBranches() {
        final ParallaxView stage = new ParallaxView(mActivity);
        final SharedTestViews.VerticalListView<SharedTestAdapters.FixedExtentRows> bg =
                new SharedTestViews.VerticalListView<>(mActivity);
        final SharedTestViews.VerticalListView<SharedTestAdapters.FixedExtentRows> fg =
                new SharedTestViews.VerticalListView<>(mActivity);
        bg.setAdapter(new SharedTestAdapters.FixedExtentRows(4, 200, 100));
        fg.setAdapter(new SharedTestAdapters.FixedExtentRows(4, 200, 100));
        stage.addView(bg);
        stage.addView(fg);
        mRoot.addView(stage);
        ParchmentViewTestFixtures.layoutExactly(stage, 200, 300);

        final HardwareSurfaceHostSlot slot = new HardwareSurfaceHostSlot(stage);
        final HardwareParallaxPlane.ParallaxSurfaceHost hostA =
                new HardwareParallaxPlane.ParallaxSurfaceHost(mActivity);
        final HardwareParallaxPlane.ParallaxSurfaceHost hostB =
                new HardwareParallaxPlane.ParallaxSurfaceHost(mActivity);

        // No surface host attached yet.
        assertNull(slot.surfaceHost());
        assertFalse(slot.isInternalHardwareHost(hostA));
        assertEquals(2, slot.planeChildCount());
        assertSame(bg, slot.planeChildAt(0));
        assertSame(fg, slot.planeChildAt(1));
        assertNull(slot.planeChildAt(2));
        assertEquals(-1, slot.resolveChildDrawingOrder(2, 0));
        slot.measureToMatch(bg);
        slot.layoutToMatch(bg);
        slot.detach(null);
        slot.detachNow(null);

        // PreDraw deferred sync scheduling & dedup & cancellation.
        slot.setInHardwarePreDraw(true);
        slot.attach(hostA);
        slot.attach(hostA); // Hits mDeferredSyncPosted == true branch.
        slot.detach(hostA);
        slot.cancelDeferredDetach();
        slot.setInHardwarePreDraw(false);

        // Immediate attach, re-attach same host, measure/layout visible & GONE & null bg.
        slot.attach(hostA);
        assertSame(hostA, slot.surfaceHost());
        assertTrue(slot.isInternalHardwareHost(hostA));
        assertEquals(2, slot.planeChildCount());
        assertSame(fg, slot.planeChildAt(1));
        assertEquals(2, slot.resolveChildDrawingOrder(3, 0));
        assertEquals(0, slot.resolveChildDrawingOrder(3, 1));
        assertEquals(-1, slot.resolveChildDrawingOrder(1, 0));

        // Same host already attached fast path.
        slot.attach(hostA);
        slot.measureToMatch(bg);
        slot.layoutToMatch(bg);
        // Second layoutToMatch with matching dimensions skips re-measure.
        slot.layoutToMatch(bg);

        bg.setVisibility(View.GONE);
        slot.measureToMatch(bg);
        slot.layoutToMatch(bg);
        slot.layoutToMatch(bg); // Already 0x0 skips re-measure.
        slot.layoutToMatch(null);
        bg.setVisibility(View.VISIBLE);

        // Accessibility exclusion & hierarchy change notifications.
        final ArrayList<View> a11yChildren = new ArrayList<>();
        a11yChildren.add(hostA);
        a11yChildren.add(bg);
        slot.removeFromAccessibility(a11yChildren);
        assertFalse(a11yChildren.contains(hostA));
        assertTrue(slot.onInternalHierarchyChange(hostA, true));
        assertFalse(slot.onInternalHierarchyChange(bg, false));

        // Replace hostA with hostB, then run deferred sync (desired == null detaches hostB).
        slot.attach(hostB);
        assertSame(hostB, slot.surfaceHost());
        // Detaching non-current hostA leaves hostB attached.
        slot.detachNow(hostA);
        assertSame(hostB, slot.surfaceHost());
        slot.run();
        assertNull(slot.surfaceHost());

        // External removal notification branch.
        slot.attach(hostA);
        assertTrue(slot.onInternalHierarchyChange(hostA, false));
        assertNull(slot.surfaceHost());

        // ParallaxSurfaceHost draw/gatherTransparentRegion/touch/SurfaceHolder callbacks.
        final Canvas swCanvas = new Canvas(Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888));
        hostA.draw(swCanvas);
        hostA.dispatchDraw(swCanvas);
        assertTrue(hostA.gatherTransparentRegion(new Region()));
        hostA.setPunchHoleEnabled(false); // same value fast path
        hostA.setPunchHoleEnabled(true);
        assertTrue(hostA.isPunchHoleEnabled());
        hostA.draw(swCanvas);
        hostA.dispatchDraw(swCanvas);
        hostA.gatherTransparentRegion(new Region());
        assertFalse(
                hostA.dispatchTouchEvent(
                        MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 0, 0, 0)));
        hostA.surfaceCreated(hostA.getHolder());
        assertTrue(hostA.isSurfaceAvailable());
        hostA.surfaceChanged(hostA.getHolder(), PixelFormat.RGBA_8888, 100, 100);
        hostA.surfaceDestroyed(hostA.getHolder());
        assertFalse(hostA.isSurfaceAvailable());
        assertTrue(hostA.invalidationCountForTest() >= 0);
    }

    private static final class ManualQueueExecutor implements Executor {
        private final ArrayDeque<Runnable> mQueue = new ArrayDeque<>();

        @Override
        public void execute(final Runnable command) {
            mQueue.addLast(command);
        }

        void runAll() {
            while (!mQueue.isEmpty()) {
                mQueue.removeFirst().run();
            }
        }
    }

    private static final class LifecycleRowView extends View implements RowLifecycle {
        private final AtomicInteger mReleased;

        LifecycleRowView(final Context context) {
            this(context, new AtomicInteger());
        }

        LifecycleRowView(final Context context, final AtomicInteger released) {
            super(context);
            mReleased = released;
        }

        @Override
        public void onRowUnbound() {}

        @Override
        public void onRowReleased() {
            mReleased.incrementAndGet();
        }
    }
}
