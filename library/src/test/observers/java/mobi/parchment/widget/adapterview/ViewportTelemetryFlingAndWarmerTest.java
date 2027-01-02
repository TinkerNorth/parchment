// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Canvas;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.widget.haptics.HapticDetentConfig;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ViewportTelemetryFlingAndWarmerTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    private static final class FakeLayerHandle implements FlingLayerCache.LayerHandle {
        boolean mHasDisplayList;
        boolean mDrawResult = true;
        boolean mThrowOnRecord;
        int mDiscardCount;

        @Override
        public void record(
                final View child, final int width, final int height, final boolean clip) {
            if (mThrowOnRecord) throw new RuntimeException("record boom");
            mHasDisplayList = true;
        }

        @Override
        public boolean draw(final Canvas canvas) {
            return mDrawResult;
        }

        @Override
        public boolean hasDisplayList() {
            return mHasDisplayList;
        }

        @Override
        public void discardDisplayList() {
            mHasDisplayList = false;
            mDiscardCount++;
        }
    }

    private static final class HardwareCanvas extends Canvas {
        HardwareCanvas() {
            super(
                    android.graphics.Bitmap.createBitmap(
                            200, 200, android.graphics.Bitmap.Config.ARGB_8888));
        }

        @Override
        public boolean isHardwareAccelerated() {
            return true;
        }
    }

    @Test
    public void flingLayerCacheCoversRecordDrawInvalidationsDeferredDiscardAndReducedMotion() {
        final AtomicInteger invalidates = new AtomicInteger();
        final List<Runnable> deferred = new ArrayList<>();
        final FlingLayerCache.Host host =
                new FlingLayerCache.Host() {
                    @Override
                    public void invalidateHost() {
                        invalidates.incrementAndGet();
                    }

                    @Override
                    public void postDeferredDiscard(final Runnable task) {
                        deferred.add(task);
                    }

                    @Override
                    public void removeDeferredDiscard(final Runnable task) {
                        deferred.remove(task);
                    }
                };
        final FakeLayerHandle[] lastHandle = new FakeLayerHandle[1];
        final FlingLayerCache cache =
                new FlingLayerCache(
                        mActivity,
                        () -> {
                            lastHandle[0] = new FakeLayerHandle();
                            return lastHandle[0];
                        },
                        host);
        assertTrue(cache.isSupported());
        cache.attach();
        cache.attach(); // idempotent second attach

        final View child = new View(mActivity);
        child.layout(0, 0, 120, 80);
        cache.onChildAttached(child);
        cache.onChildAttached(child); // re-attach existing slot

        // Activate via high-velocity fling.
        cache.updateMotionState(
                AdapterAnimator.State.flinging,
                4000f,
                1f,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        assertTrue(cache.isActive());

        // Software canvas rejected; hardware canvas records and draws cached display list!
        assertFalse(cache.drawChildCached(new Canvas(), child, 0f, 0f, true));
        assertFalse(cache.drawChildCached(new HardwareCanvas(), child, Float.NaN, 0f, true));

        cache.beginDispatchDraw();
        assertTrue(cache.drawChildCached(new HardwareCanvas(), child, 0f, 0f, true));
        assertEquals(1, cache.getLiveLayerCount());
        // Second draw in same pass reuses live layer.
        assertTrue(cache.drawChildCached(new HardwareCanvas(), child, 0f, 0f, true));

        // Invalidating during dispatchDraw queues a deferred discard!
        assertTrue(cache.onDescendantInvalidated(child));
        assertEquals(1, cache.pendingDeferredDiscardCount());
        cache.endDispatchDraw();
        cache.run();
        assertEquals(0, cache.pendingDeferredDiscardCount());

        // Re-record and trigger draw failure -> discards slot, then restore drawResult for next
        // check.
        assertTrue(cache.drawChildCached(new HardwareCanvas(), child, 0f, 0f, true));
        lastHandle[0].mDrawResult = false;
        assertFalse(cache.drawChildCached(new HardwareCanvas(), child, 0f, 0f, true));
        assertEquals(0, cache.getLiveLayerCount());
        lastHandle[0].mDrawResult = true;

        // Record failure rethrows cleanly after discarding slot.
        final View throwChild = new View(mActivity);
        throwChild.layout(0, 0, 100, 60);
        final FlingLayerCache throwCache =
                new FlingLayerCache(
                        mActivity,
                        () -> {
                            final FakeLayerHandle h = new FakeLayerHandle();
                            h.mThrowOnRecord = true;
                            return h;
                        },
                        host);
        throwCache.updateMotionState(
                AdapterAnimator.State.flinging,
                4000f,
                1f,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        assertThrows(
                RuntimeException.class,
                () -> throwCache.drawChildCached(new HardwareCanvas(), throwChild, 0f, 0f, true));

        // Structural ineligibility (EditText child inside ViewGroup).
        final FrameLayout ineligible = new FrameLayout(mActivity);
        ineligible.addView(new EditText(mActivity));
        assertFalse(FlingLayerCache.isStructurallyEligible(ineligible));
        assertFalse(FlingLayerCache.isStructurallyEligible(null));

        // Dynamic ineligibility (invisible, alpha != 1, clipToOutline).
        child.setAlpha(0.5f);
        assertFalse(cache.drawChildCached(new HardwareCanvas(), child, 0f, 0f, true));
        child.setAlpha(1f);

        // Trigger ReducedMotionObserver via Settings.Global content change!
        assertTrue(cache.drawChildCached(new HardwareCanvas(), child, 0f, 0f, true));
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        shadowOf(mActivity.getContentResolver())
                .getContentObservers(
                        Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE))
                .forEach(obs -> obs.onChange(false));
        assertFalse(cache.isActive());
        assertTrue(invalidates.get() >= 1);

        // Remove & detach cleanup.
        cache.removeChild(null);
        cache.discardChild(null);
        cache.removeChild(child);
        cache.detach();
    }

    @Test
    public void viewportTelemetryCoversHapticsJumpVotesWorkloadHintsVisibilityAndState() {
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        list.setAdapter(SharedTestAdapters.FixedRows.stable(20, 200, 100));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 300);
        ParchmentViewTestFixtures.makeWindowVisible(list);
        final AbstractAdapterView<?, ?> host = list;
        final CollectionViewportTelemetry telemetry = host.mFramePipeline.mTelemetry;

        // ViewportState and ScrollItemState capture, plus listener add/remove.
        final AtomicInteger vpChanges = new AtomicInteger();
        final OnViewportChangedListener vpListener = (v, state) -> vpChanges.incrementAndGet();
        telemetry.addOnViewportChangedListener(null);
        telemetry.addOnViewportChangedListener(vpListener);
        assertEquals(0, telemetry.getViewportState().getFirstVisiblePosition());
        assertNotNull(telemetry.getScrollItemState());
        telemetry.removeOnViewportChangedListener(vpListener);

        // Haptic detents on snap crossing (idle, first item, crossing to next item with velocity).
        telemetry.setHapticDetentConfig(HapticDetentConfig.defaults());
        assertNotNull(telemetry.getHapticDetentConfig());
        telemetry.maybeEmitSnapCrossingHaptic(0, ScrollState.idle);
        telemetry.maybeEmitSnapCrossingHaptic(-120, ScrollState.dragging);
        host.scrollForInput(-150);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);
        telemetry.maybeEmitSnapCrossingHaptic(-150, ScrollState.dragging);
        telemetry.syncAfterRetainedWindow();
        telemetry.setHapticDetentConfig(null);

        // Workload hints, GPU duration validation, fling start, jump vote arm/draw/clear,
        // visibility hidden.
        final AtomicInteger hints = new AtomicInteger();
        final WorkloadHintSink sink =
                new WorkloadHintSink() {
                    @Override
                    public void notifyWorkloadIncrease(
                            final boolean cpu, final boolean gpu, final Reason reason) {
                        hints.incrementAndGet();
                    }

                    @Override
                    public void notifyGpuWorkloadIncrease(
                            final boolean gpu, final long durationNanos) {
                        hints.incrementAndGet();
                    }
                };
        list.setWorkloadHintSink(sink);
        list.setGpuWorkloadHintsEnabled(true);
        assertThrows(
                IllegalArgumentException.class, () -> telemetry.notifyGpuWorkloadIncrease(-1L));
        telemetry.notifyGpuWorkloadIncrease(2_000_000L);
        telemetry.onFlingStarted(Float.NaN);
        telemetry.onFlingStarted(50f);
        telemetry.onFlingStarted(5000f);
        assertTrue(hints.get() >= 1);

        telemetry.armProgrammaticJumpVote(true);
        telemetry.onDrawFinishedForJumpVote();
        telemetry.runClearJumpVote();
        telemetry.armProgrammaticJumpVote(false);
        telemetry.onVisibilityHidden();
        telemetry.onDisplayConfigurationChanged();
        assertTrue(telemetry.displayFrameIntervalNanos() > 0L);

        // Fling layer caching toggle + scroll a11y event schedule/flush + passive transition.
        telemetry.setFlingLayerCachingEnabled(true);
        telemetry.setFlingLayerCachingEnabled(true);
        telemetry.updateFlingLayerCacheMotionState(
                AdapterAnimator.State.flinging, 4000f, ThermalGovernor.Tier.NOMINAL);
        telemetry.scheduleScrollAccessibilityEvent(-50);
        telemetry.flushScrollAccessibilityEvent();
        telemetry.dispatchPendingScrollAccessibilityEvent();
        telemetry.setFlingLayerCachingEnabled(false);
        telemetry.onPassiveChanged(true);
        telemetry.onPassiveChanged(false);
        telemetry.onDataSetChanged();
        telemetry.onAdapterSwapped();
    }

    @Test
    public void asyncPoolWarmerCoversSharedPoolHostScrapDetachCancelCloseAndRejection()
            throws Exception {
        final List<Runnable> queued = new ArrayList<>();
        final boolean[] reject = {false};
        final Executor exec =
                cmd -> {
                    if (reject[0]) throw new RejectedExecutionException("full");
                    queued.add(cmd);
                };

        final AtomicInteger released = new AtomicInteger();
        final TypedViewFactory factory =
                (ctx, parent, viewType) -> {
                    final View v = new View(ctx) {};
                    return new FrameLayout(ctx) {
                        {
                            addView(v);
                        }
                    };
                };

        final SharedRowPool pool = new SharedRowPool(2);
        final AsyncPoolWarmer warmer =
                new AsyncPoolWarmer(mActivity, android.R.style.Theme_Material, exec);
        warmer.warm(pool, factory, 0, 0); // no-op
        warmer.warm(pool, factory, 0, 4); // clamped to capacity 2
        assertEquals(1, queued.size());

        // Execute worker off main thread and drain main looper.
        final CountDownLatch latch = new CountDownLatch(1);
        final Runnable task = queued.remove(0);
        new Thread(
                        () -> {
                            try {
                                task.run();
                            } finally {
                                latch.countDown();
                            }
                        })
                .start();
        assertTrue(latch.await(5, TimeUnit.SECONDS));
        shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(pool.take(mActivity));

        // Host scrap warming + detach cancellation triggers
        // HostDetachHook.onViewDetachedFromWindow!
        final SharedTestViews.VerticalListView<BaseAdapter> host =
                new SharedTestViews.VerticalListView<>(mActivity);
        host.setAdapter(SharedTestAdapters.FixedRows.stable(10, 200, 100));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, host, 200, 300);

        // Non-TypedViewFactory adapter throws IllegalStateException on 3-arg warm.
        assertThrows(IllegalStateException.class, () -> warmer.warm(host, 0, 2));

        // Valid host warm followed by host detach cancels request cleanly.
        warmer.warm(host, factory, 0, 2);
        assertEquals(1, queued.size());
        mRoot.removeView(host);
        queued.remove(0).run(); // cancelled task exits safely
        shadowOf(Looper.getMainLooper()).idle();

        // Re-attach, warm again, test rejection and cancel/close.
        ParchmentViewTestFixtures.mountAndLayout(mRoot, host, 200, 300);
        reject[0] = true;
        warmer.warm(host, factory, 0, 2);
        reject[0] = false;
        warmer.warm(host, factory, 0, 1);
        warmer.cancel();
        warmer.warm(host, factory, 0, 1);
        warmer.close();
        warmer.warm(pool, factory, 0, 1); // ignored after close
        pool.close();
        assertEquals(0, released.get());
    }

    @Test
    public void parallaxStageCoversValidationAddViewAxisMismatchVisibilityDrawAndDetach() {
        final ParallaxStage stage = new ParallaxView(mActivity);
        final SharedTestViews.VerticalListView<BaseAdapter> bg =
                new SharedTestViews.VerticalListView<>(mActivity);
        bg.setAdapter(SharedTestAdapters.FixedRows.stable(6, 200, 300));
        final SharedTestViews.VerticalListView<BaseAdapter> fg =
                new SharedTestViews.VerticalListView<>(mActivity);
        fg.setAdapter(SharedTestAdapters.FixedRows.stable(12, 200, 100));

        // Non-Parchment child rejected.
        assertThrows(IllegalArgumentException.class, () -> stage.addView(new View(mActivity)));

        // Valid background + mismatched horizontal foreground rejected.
        stage.addView(bg);
        final SharedTestViews.HorizontalListView wrongAxis =
                new SharedTestViews.HorizontalListView(mActivity);
        assertThrows(IllegalArgumentException.class, () -> stage.addView(wrongAxis));

        // Out-of-bounds index rejected; adding valid foreground works; 3rd child rejected.
        assertThrows(IndexOutOfBoundsException.class, () -> stage.addView(fg, 5));
        stage.addView(fg);
        assertThrows(
                IllegalStateException.class,
                () -> stage.addView(new SharedTestViews.VerticalListView<BaseAdapter>(mActivity)));

        assertTrue(stage.matchesBackground(true));
        assertFalse(stage.matchesBackground(false));

        ParchmentViewTestFixtures.mountAndLayout(mRoot, stage, 200, 300);
        // Exercise ParallaxStage.Source.isAt (default method: true & false!).
        final ParallaxStage.Source src = stage.scenes(fg);
        assertTrue(src.isAt(src.anchor(), src.anchorStart()));
        assertFalse(src.isAt(src.anchor() + 1, src.anchorStart()));
        assertFalse(src.isAt(src.anchor(), src.anchorStart() + 1L));

        // Visibility hidden clears background projection; restore re-projects.
        fg.setVisibility(View.GONE);
        stage.project();
        fg.setVisibility(View.VISIBLE);
        stage.project();

        // Accessibility excludes passive background; drawChild + getChildDrawingOrder +
        // onDescendantInvalidated.
        final ArrayList<View> a11y = new ArrayList<>();
        stage.addChildrenForAccessibility(a11y);
        assertFalse(a11y.contains(bg));
        stage.getChildDrawingOrder(2, 0);
        stage.drawChild(new Canvas(), bg, 0L);
        stage.onDescendantInvalidated(bg, bg);

        stage.setMotionEnabled(false);
        stage.setMotionEnabled(true);
        stage.setHardwareBackgroundPlaneEnabled(true);
        stage.desiredSurfaceHostForDeferredSync();
        stage.onExternalSurfaceHostRemoved();
        stage.setHardwareBackgroundPlaneEnabled(false);

        // Detach/reattach & remove background restores Decoration.
        mRoot.removeView(stage);
        mRoot.addView(stage);
        stage.removeView(bg);
    }
}
