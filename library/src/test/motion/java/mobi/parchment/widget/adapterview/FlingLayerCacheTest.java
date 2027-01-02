// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.FRAME_60HZ_NANOS;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.ROW_H;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.VIEWPORT_H;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.VIEWPORT_W;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.drawWithRealRecordingCanvas;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.host;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.resetChildDrawCounts;
import static org.assertj.core.api.Assertions.assertThat;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.CountingAdapter;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.CountingRow;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.FakeHardwareCanvas;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.FakeLayerFactory;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.FakeLayerHandle;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.ProbeListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.VANILLA_ICE_CREAM, qualifiers = "mdpi")
public final class FlingLayerCacheTest {

    private final FlingLayerCacheTestSupport mHost = new FlingLayerCacheTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @After
    public void tearDown() {
        mHost.tearDown();
    }

    @Test
    public void defaultsToOffAndLeavesZeroCachedLayersDuringFastFling() {
        final ProbeListView list = new ProbeListView(mHost.mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        mHost.mount(list, VIEWPORT_W, VIEWPORT_H);

        assertThat(list.isFlingLayerCachingEnabled()).isFalse();
        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache()).isNull();

        mHost.startFastFling(list, -3000f);
        drawWithRealRecordingCanvas(list);

        assertThat(list.isFlingLayerCachingEnabled()).isFalse();
        assertThat(list.getCachedFlingLayerCount()).isZero();
    }

    @Test
    public void api35_realRenderNodeRecordsOnceReusesOnNextDrawAndRejectsSoftwareAndFakeHwCanvas() {
        final ProbeListView list = new ProbeListView(mHost.mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        mHost.mount(list, VIEWPORT_W, VIEWPORT_H);
        list.scrollByPixels(500);
        list.setFlingLayerCachingEnabled(true);

        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(
                        host(list)
                                .mFramePipeline
                                .needsParentRedrawOnMove(Build.VERSION_CODES.VANILLA_ICE_CREAM))
                .isFalse();

        mHost.startFastFling(list, -3000f);
        assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache().isActive()).isTrue();
        assertThat(
                        host(list)
                                .mFramePipeline
                                .needsParentRedrawOnMove(Build.VERSION_CODES.VANILLA_ICE_CREAM))
                .isTrue();

        final int visibleCount = list.getChildCount();
        assertThat(visibleCount).isGreaterThanOrEqualTo(3);

        resetChildDrawCounts(list);
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(visibleCount);
        for (int i = 0; i < visibleCount; i++) {
            assertThat(((CountingRow) list.getChildAt(i)).mDrawCount).isEqualTo(1);
        }

        // Second draw with unchanged children reuses RenderNode display lists without child.draw().
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(visibleCount);
        for (int i = 0; i < visibleCount; i++) {
            assertThat(((CountingRow) list.getChildAt(i)).mDrawCount).isEqualTo(1);
        }

        // Multi-frame fling persistence: advancing 3 real VSYNC frames moves retained children via
        // offsetTopAndBottom without invalidating or re-recording their cached RenderNodes.
        final CountingRow retainedRow = (CountingRow) list.getChildAt(list.getChildCount() - 1);
        final int retainedInitialTop = retainedRow.getTop();
        final int retainedDrawsBefore = retainedRow.mDrawCount;
        long nextFrameNanos = host(list).mFramePipeline.currentFrameTimeNanos() + FRAME_60HZ_NANOS;
        for (int frame = 0; frame < 3; frame++) {
            host(list)
                    .mVsyncScheduler
                    .dispatchFrameForTest(
                            nextFrameNanos, nextFrameNanos, nextFrameNanos + 8_000_000L);
            drawWithRealRecordingCanvas(list);
            nextFrameNanos += FRAME_60HZ_NANOS;
        }
        assertThat(retainedRow.getParent()).isSameAs(list);
        assertThat(retainedRow.getTop()).isNotEqualTo(retainedInitialTop);
        assertThat(retainedRow.mDrawCount).isEqualTo(retainedDrawsBefore);
        assertThat(list.getCachedFlingLayerCount()).isGreaterThanOrEqualTo(3);

        // Software Canvas draw falls back cleanly to real View draw without throwing.
        final int currentVisible = list.getChildCount();
        resetChildDrawCounts(list);
        final Bitmap bitmap = Bitmap.createBitmap(VIEWPORT_W, VIEWPORT_H, Bitmap.Config.ARGB_8888);
        list.draw(new Canvas(bitmap));
        bitmap.recycle();
        for (int i = 0; i < currentVisible; i++) {
            assertThat(((CountingRow) list.getChildAt(i)).mDrawCount).isEqualTo(1);
        }

        // Direct FlingLayerCache.drawChildCached on a software Canvas also rejects cleanly.
        final Bitmap swBmp = Bitmap.createBitmap(VIEWPORT_W, VIEWPORT_H, Bitmap.Config.ARGB_8888);
        assertThat(
                        host(list)
                                .mFramePipeline
                                .mTelemetry
                                .flingLayerCache()
                                .drawChildCached(
                                        new Canvas(swBmp), list.getChildAt(0), 0f, 0f, true))
                .isFalse();
        swBmp.recycle();

        // A non-RecordingCanvas claiming isHardwareAccelerated() == true is safely rejected.
        drawWithRealRecordingCanvas(list);
        final int cachedBeforeFakeHw = list.getCachedFlingLayerCount();
        assertThat(cachedBeforeFakeHw).isGreaterThan(0);
        assertThat(
                        host(list)
                                .mFramePipeline
                                .mTelemetry
                                .flingLayerCache()
                                .drawChildCached(
                                        new FakeHardwareCanvas(), list.getChildAt(0), 0f, 0f, true))
                .isFalse();
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(cachedBeforeFakeHw - 1);
    }

    @Test
    public void hysteresisThresholdsAndStateGating_enterAt600ExitBelow250AndRejectNonFlingStates() {
        final FakeLayerFactory factory = new FakeLayerFactory();
        final FlingLayerCache cache = new FlingLayerCache(mHost.mActivity, factory);
        final float density = 2f;
        final CountingRow row = mHost.makeMeasuredRow(VIEWPORT_W, ROW_H);
        cache.onChildAttached(row);
        final FakeHardwareCanvas canvas = new FakeHardwareCanvas();

        // 599 dp/s does not activate.
        assertThat(
                        cache.updateMotionState(
                                AdapterAnimator.State.flinging,
                                599f * density,
                                density,
                                ThermalGovernor.Tier.NOMINAL,
                                false,
                                false,
                                false))
                .isFalse();
        assertThat(cache.isActive()).isFalse();

        // Non-finite velocities never activate.
        cache.updateMotionState(
                AdapterAnimator.State.flinging,
                Float.POSITIVE_INFINITY,
                density,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        assertThat(cache.isActive()).isFalse();
        cache.updateMotionState(
                AdapterAnimator.State.flinging,
                Float.NaN,
                density,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        assertThat(cache.isActive()).isFalse();

        // 600 dp/s activates (negative velocity too).
        assertThat(
                        cache.updateMotionState(
                                AdapterAnimator.State.flinging,
                                -600f * density,
                                density,
                                ThermalGovernor.Tier.NOMINAL,
                                false,
                                false,
                                false))
                .isFalse();
        assertThat(cache.isActive()).isTrue();
        assertThat(cache.drawChildCached(canvas, row, 0.25f, -0.5f, true)).isTrue();
        assertThat(cache.getLiveLayerCount()).isEqualTo(1);
        final FakeLayerHandle handle = factory.mCreated.get(0);
        assertThat(handle.hasDisplayList()).isTrue();

        // Decelerating to exactly 250 dp/s stays active and keeps live layer.
        assertThat(
                        cache.updateMotionState(
                                AdapterAnimator.State.flinging,
                                -250f * density,
                                density,
                                ThermalGovernor.Tier.NOMINAL,
                                false,
                                false,
                                false))
                .isFalse();
        assertThat(cache.isActive()).isTrue();
        assertThat(cache.getLiveLayerCount()).isEqualTo(1);

        // Dropping to 249 dp/s exits and immediately discards ALL display lists.
        assertThat(
                        cache.updateMotionState(
                                AdapterAnimator.State.flinging,
                                -249f * density,
                                density,
                                ThermalGovernor.Tier.NOMINAL,
                                false,
                                false,
                                false))
                .isTrue();
        assertThat(cache.isActive()).isFalse();
        assertThat(cache.getLiveLayerCount()).isZero();
        assertThat(handle.hasDisplayList()).isFalse();

        // Every non-flinging AdapterAnimator.State never activates and immediately discards.
        final AdapterAnimator.State[] nonFlingStates = {
            AdapterAnimator.State.scrolling,
            AdapterAnimator.State.snapingTo,
            AdapterAnimator.State.animatingTo,
            AdapterAnimator.State.jumpingTo,
            AdapterAnimator.State.seekingTo,
            AdapterAnimator.State.notMoving
        };
        for (final AdapterAnimator.State rejected : nonFlingStates) {
            cache.updateMotionState(
                    rejected, 4000f, density, ThermalGovernor.Tier.NOMINAL, false, false, false);
            assertThat(cache.isActive()).as("state %s must not activate", rejected).isFalse();

            cache.updateMotionState(
                    AdapterAnimator.State.flinging,
                    1500f,
                    density,
                    ThermalGovernor.Tier.NOMINAL,
                    false,
                    false,
                    false);
            assertThat(cache.drawChildCached(canvas, row, 0f, 0f, true)).isTrue();
            assertThat(cache.getLiveLayerCount()).isEqualTo(1);

            final boolean discarded =
                    cache.updateMotionState(
                            rejected,
                            4000f,
                            density,
                            ThermalGovernor.Tier.NOMINAL,
                            false,
                            false,
                            false);
            assertThat(discarded).as("state %s must discard live layers", rejected).isTrue();
            assertThat(cache.isActive()).isFalse();
            assertThat(cache.getLiveLayerCount()).isZero();
            assertThat(handle.hasDisplayList()).isFalse();
        }
    }

    @Test
    public void dirtyInvalidation_discardsImmediatelyReRecordsOnceThenSuppressesUntilNextFling() {
        final ProbeListView list = new ProbeListView(mHost.mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        mHost.mount(list, VIEWPORT_W, VIEWPORT_H);
        list.scrollByPixels(500);
        list.setFlingLayerCachingEnabled(true);

        mHost.startFastFling(list, -3000f);
        resetChildDrawCounts(list);
        drawWithRealRecordingCanvas(list);
        final int initialCount = list.getCachedFlingLayerCount();
        assertThat(initialCount).isGreaterThanOrEqualTo(2);

        final CountingRow row0 = (CountingRow) list.getChildAt(0);
        final CountingRow row1 = (CountingRow) list.getChildAt(1);
        assertThat(row0.mDrawCount).isEqualTo(1);
        assertThat(row1.mDrawCount).isEqualTo(1);

        // 1st invalidation: immediately discards row0, triggers host invalidate, leaves row1 live.
        list.mInvalidateCalls = 0;
        list.onDescendantInvalidated(row0, row0);
        assertThat(list.mInvalidateCalls).isGreaterThanOrEqualTo(1);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(initialCount - 1);

        // Next draw re-records row0 (invalidation #1 < MAX_INVALIDATIONS_PER_FLING == 2).
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(initialCount);
        assertThat(row0.mDrawCount).isEqualTo(2);
        assertThat(row1.mDrawCount).isEqualTo(1);

        // 2nd invalidation in same fling: discards row0 and suppresses it for remainder of fling.
        list.mInvalidateCalls = 0;
        list.onDescendantInvalidated(row0, row0);
        assertThat(list.mInvalidateCalls).isGreaterThanOrEqualTo(1);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(initialCount - 1);

        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(initialCount - 1);
        assertThat(row0.mDrawCount).isEqualTo(3);
        assertThat(row1.mDrawCount).isEqualTo(1);

        // Subsequent dirty draw still bypasses cache for noisy row0 without thrashing.
        row0.invalidate();
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(initialCount - 1);
        assertThat(row0.mDrawCount).isEqualTo(4);
        assertThat(row1.mDrawCount).isEqualTo(1);

        // Stop fling and start a new fling: suppression resets so row0 caches and reuses again.
        list.stopScroll();
        assertThat(list.getCachedFlingLayerCount()).isZero();
        mHost.startFastFling(list, 3000f);
        assertThat(row0.getParent()).isSameAs(list);
        row0.mDrawCount = 0;
        drawWithRealRecordingCanvas(list);
        assertThat(row0.mDrawCount).isEqualTo(1);
        assertThat(list.getCachedFlingLayerCount()).isGreaterThanOrEqualTo(2);
        drawWithRealRecordingCanvas(list);
        assertThat(row0.mDrawCount).isEqualTo(1);
    }
}
