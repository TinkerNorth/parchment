// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

/** Pure-JVM state-machine and concurrency tests for {@link HardwareBufferSession}. */
public final class HardwareBufferSessionTest {

    @Test
    public void coldStartRenderAndAtomicLatchConsumesAndClosesAcquireFence() {
        final AtomicInteger activeCounter = new AtomicInteger(0);
        final PureHost host = new PureHost();
        final HardwareBufferSession<PureBuffer, String> session =
                new HardwareBufferSession<>(host, activeCounter);
        session.markAttached();

        assertThat(session.tryAcquireGlobalSlot()).isTrue();
        assertThat(activeCounter.get()).isEqualTo(1);
        assertThat(session.ensureValidPlaneSurface()).isTrue();
        assertThat(host.mCreatedSurfaces).hasSize(1);

        final HardwareBufferSession.RenderStartResult started =
                session.startAsyncRenderIntoIdleSlot(
                        200, 320, true, "scene-0", new RecordingSubmitter(host));
        assertThat(started).isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);
        assertThat(session.isActive()).isFalse();
        assertThat(host.mCreatedBuffers).hasSize(1);
        assertThat(host.mCreatedBuffers.get(0).mWidth).isEqualTo(200);
        assertThat(host.mCreatedBuffers.get(0).mHeight).isEqualTo(512);

        final PureFence acquireFence = new PureFence(true);
        host.completeNextRender(true, acquireFence);
        assertThat(acquireFence.mCloseCount.get()).isZero();
        assertThat(host.mMainQueueSize()).isEqualTo(1);
        host.flushMainQueue();
        assertThat(host.mInvalidateCount).isEqualTo(1);

        final HardwareBufferSession.Slot<PureBuffer, String> ready = session.findReadySlot();
        assertThat(ready).isNotNull();
        assertThat(session.sceneOf(ready)).isEqualTo("scene-0");

        assertThat(session.applyLatchTransaction(ready, 0f, -60f, 0, 60, 200, 260)).isTrue();
        assertThat(acquireFence.mCloseCount.get()).isEqualTo(1);
        assertThat(session.isActive()).isTrue();
        assertThat(session.presentedSlot()).isSameAs(ready);
        final PureCommit latch = host.lastDrawCommit();
        assertThat(latch.mBufferSet).isTrue();
        assertThat(latch.mAcquireFence).isSameAs(acquireFence);
        assertThat(latch.mOpaqueSet).isTrue();
        assertThat(latch.mOpaque).isTrue();
        assertThat(latch.mDataSpaceSrgbSet).isTrue();
        assertThat(latch.mVisibleSet).isTrue();
        assertThat(latch.mVisible).isTrue();
        assertThat(latch.mPosX).isEqualTo(0f);
        assertThat(latch.mPosY).isEqualTo(-60f);
        assertThat(latch.mCropLeft).isEqualTo(0);
        assertThat(latch.mCropTop).isEqualTo(60);
        assertThat(latch.mCropRight).isEqualTo(200);
        assertThat(latch.mCropBottom).isEqualTo(260);

        session.markTornDown();
        session.releaseNativeResources();
        assertThat(activeCounter.get()).isZero();
        assertThat(host.allResourcesClosed()).isTrue();
    }

    @Test
    public void surfaceRecreationRetiresPresentedSlotWithoutHoleAndPreservesInFlightRender() {
        final AtomicInteger activeCounter = new AtomicInteger(0);
        final PureHost host = new PureHost();
        final HardwareBufferSession<PureBuffer, String> session =
                new HardwareBufferSession<>(host, activeCounter);
        session.markAttached();
        assertThat(session.tryAcquireGlobalSlot()).isTrue();
        assertThat(session.ensureValidPlaneSurface()).isTrue();

        // Latch slot 0 onto surface 0.
        assertThat(
                        session.startAsyncRenderIntoIdleSlot(
                                200, 320, true, "scene-0", new RecordingSubmitter(host)))
                .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);
        host.completeNextRender(true, new PureFence(true));
        host.flushMainQueue();
        final HardwareBufferSession.Slot<PureBuffer, String> slot0 = session.findReadySlot();
        assertThat(session.applyLatchTransaction(slot0, 0f, -20f, 0, 20, 200, 220)).isTrue();
        final HardwareBufferSession.ReleaseListener slot0ReleaseListener =
                host.lastDrawCommit().mReleaseListener;
        final PureSurface surface0 = host.mCreatedSurfaces.get(0);
        final PureBuffer buffer0 = host.mCreatedBuffers.get(0);

        // Kick off an in-flight render into slot 1 before surface 0 becomes invalid.
        assertThat(
                        session.startAsyncRenderIntoIdleSlot(
                                200, 320, true, "scene-1", new RecordingSubmitter(host)))
                .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);
        final PureBuffer buffer1 = host.mCreatedBuffers.get(1);
        assertThat(buffer1).isNotSameAs(buffer0);

        // Invalidate surface 0 (simulating surface recreation / display change).
        surface0.mValid = false;
        assertThat(session.ensureValidPlaneSurface()).isTrue();
        assertThat(host.mCreatedSurfaces).hasSize(2);
        final PureSurface surface1 = host.mCreatedSurfaces.get(1);
        assertThat(surface0.mReleased).isTrue();
        assertThat(surface1.isValid()).isTrue();

        // Slot 0 MUST be retired and mPresentedSlot MUST be null (preventing bufferless move).
        assertThat(session.presentedSlot()).isNull();
        assertThat(buffer0.mCloseCount.get()).isEqualTo(1);
        // Slot 1 (RENDERING) MUST remain untouched so its in-flight render finishes cleanly!
        assertThat(buffer1.mCloseCount.get()).isZero();
        assertThat(
                        session.startAsyncRenderIntoIdleSlot(
                                200, 320, true, "scene-2", new RecordingSubmitter(host)))
                .isEqualTo(HardwareBufferSession.RenderStartResult.BUSY);

        // Hide plane for Canvas fallback while waiting for slot 1 -> zero black hole!
        session.hidePlaneForCanvasFrame();
        assertThat(session.isActive()).isFalse();
        assertThat(host.mActiveStates.get(host.mActiveStates.size() - 1)).isFalse();

        // Late release callback from dead surface 0 closes fence without resurrecting slot 0.
        final PureFence lateReleaseFence = new PureFence(true);
        slot0ReleaseListener.onRelease(lateReleaseFence);
        assertThat(lateReleaseFence.mCloseCount.get()).isEqualTo(1);

        // Slot 1 finishes rendering and latches cleanly onto fresh surface 1 with full config!
        final PureFence slot1Acquire = new PureFence(true);
        host.completeNextRender(true, slot1Acquire);
        host.flushMainQueue();
        final HardwareBufferSession.Slot<PureBuffer, String> readySlot1 = session.findReadySlot();
        assertThat(readySlot1).isNotNull();
        assertThat(session.sceneOf(readySlot1)).isEqualTo("scene-1");

        assertThat(session.applyLatchTransaction(readySlot1, 0f, -30f, 0, 30, 200, 230)).isTrue();
        assertThat(slot1Acquire.mCloseCount.get()).isEqualTo(1);
        assertThat(session.isActive()).isTrue();
        final PureCommit reLatch = host.lastDrawCommit();
        assertThat(reLatch.mSurface).isSameAs(surface1);
        assertThat(reLatch.mBuffer).isSameAs(buffer1);
        assertThat(reLatch.mBufferSet).isTrue();
        assertThat(reLatch.mOpaqueSet).isTrue();
        assertThat(reLatch.mDataSpaceSrgbSet).isTrue();
        assertThat(reLatch.mVisible).isTrue();

        session.markTornDown();
        session.releaseNativeResources();
        assertThat(activeCounter.get()).isZero();
        assertThat(host.allResourcesClosed()).isTrue();
    }

    @Test
    public void surfaceRecreationWithoutInFlightRenderNeverReusesOldPresentedBuffer() {
        final AtomicInteger activeCounter = new AtomicInteger(0);
        final PureHost host = new PureHost();
        final HardwareBufferSession<PureBuffer, String> session =
                new HardwareBufferSession<>(host, activeCounter);
        session.markAttached();
        assertThat(session.tryAcquireGlobalSlot()).isTrue();
        assertThat(session.ensureValidPlaneSurface()).isTrue();

        assertThat(
                        session.startAsyncRenderIntoIdleSlot(
                                200, 320, true, "scene-0", new RecordingSubmitter(host)))
                .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);
        host.completeNextRender(true, new PureFence(true));
        final HardwareBufferSession.Slot<PureBuffer, String> slot0 = session.findReadySlot();
        assertThat(session.applyLatchTransaction(slot0, 0f, 0f, 0, 0, 200, 200)).isTrue();
        final PureBuffer buffer0 = host.mCreatedBuffers.get(0);

        // Invalidate surface 0 with no other slot rendering.
        host.mCreatedSurfaces.get(0).mValid = false;
        assertThat(session.ensureValidPlaneSurface()).isTrue();
        assertThat(session.presentedSlot()).isNull();
        assertThat(session.findReadySlot()).isNull();
        assertThat(buffer0.mCloseCount.get()).isEqualTo(1);

        // Next render MUST allocate a brand-new buffer rather than reusing buffer0 before fence.
        assertThat(
                        session.startAsyncRenderIntoIdleSlot(
                                200, 320, true, "scene-0", new RecordingSubmitter(host)))
                .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);
        assertThat(host.mCreatedBuffers).hasSize(2);
        assertThat(host.mCreatedBuffers.get(1)).isNotSameAs(buffer0);

        session.markTornDown();
        session.releaseNativeResources();
        host.completeNextRender(true, new PureFence(true));
        assertThat(activeCounter.get()).isZero();
        assertThat(host.allResourcesClosed()).isTrue();
    }

    @Test
    public void surfaceRecreationWithReadySlotImmediatelyLatchesOntoNewSurface() {
        final AtomicInteger activeCounter = new AtomicInteger(0);
        final PureHost host = new PureHost();
        final HardwareBufferSession<PureBuffer, String> session =
                new HardwareBufferSession<>(host, activeCounter);
        session.markAttached();
        assertThat(session.tryAcquireGlobalSlot()).isTrue();
        assertThat(session.ensureValidPlaneSurface()).isTrue();

        // Latch slot 0, then complete dirty render into slot 1 (leaving slot 1 READY).
        assertThat(
                        session.startAsyncRenderIntoIdleSlot(
                                200, 320, true, "scene-0", new RecordingSubmitter(host)))
                .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);
        host.completeNextRender(true, new PureFence(true));
        assertThat(session.applyLatchTransaction(session.findReadySlot(), 0f, 0f, 0, 0, 200, 200))
                .isTrue();

        assertThat(
                        session.startAsyncRenderIntoIdleSlot(
                                200, 320, true, "scene-1", new RecordingSubmitter(host)))
                .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);
        final PureFence readyFence = new PureFence(true);
        host.completeNextRender(true, readyFence);

        // Surface 0 becomes invalid; surface 1 is created while READY slot 1 stays intact.
        host.mCreatedSurfaces.get(0).mValid = false;
        assertThat(session.ensureValidPlaneSurface()).isTrue();
        assertThat(session.presentedSlot()).isNull();
        final HardwareBufferSession.Slot<PureBuffer, String> readySlot = session.findReadySlot();
        assertThat(readySlot).isNotNull();
        assertThat(session.sceneOf(readySlot)).isEqualTo("scene-1");
        assertThat(readyFence.mCloseCount.get()).isZero();

        // Latches onto surface 1 immediately with full opaque + sRGB configuration.
        assertThat(session.applyLatchTransaction(readySlot, 0f, -10f, 0, 10, 200, 210)).isTrue();
        assertThat(readyFence.mCloseCount.get()).isEqualTo(1);
        final PureCommit latch = host.lastDrawCommit();
        assertThat(latch.mSurface).isSameAs(host.mCreatedSurfaces.get(1));
        assertThat(latch.mAcquireFence).isSameAs(readyFence);
        assertThat(latch.mOpaqueSet).isTrue();
        assertThat(latch.mDataSpaceSrgbSet).isTrue();

        session.markTornDown();
        session.releaseNativeResources();
        assertThat(host.allResourcesClosed()).isTrue();
    }

    @Test
    public void concurrentRenderCompleteAndLatchOrRetireNeverLeaksFenceOrTears()
            throws InterruptedException {
        final AtomicInteger activeCounter = new AtomicInteger(0);
        for (int iter = 0; iter < 150; iter++) {
            final boolean raceWithRetire = (iter & 1) == 0;
            final PureHost host = new PureHost();
            final HardwareBufferSession<PureBuffer, String> session =
                    new HardwareBufferSession<>(host, activeCounter);
            session.markAttached();
            assertThat(session.tryAcquireGlobalSlot()).isTrue();
            assertThat(session.ensureValidPlaneSurface()).isTrue();
            assertThat(
                            session.startAsyncRenderIntoIdleSlot(
                                    200, 320, true, "scene", new RecordingSubmitter(host)))
                    .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);

            final PendingPureRender pending = host.takeNextPendingRender();
            final PureFence expectedFence = new PureFence(true);
            final CountDownLatch go = new CountDownLatch(1);
            final CountDownLatch workerDone = new CountDownLatch(1);
            final Thread worker =
                    new Thread(new RenderCompleteWorker(pending, expectedFence, go, workerDone));
            worker.start();
            go.countDown();

            if (raceWithRetire) {
                session.releaseNativeResources();
                assertThat(workerDone.await(3, TimeUnit.SECONDS)).isTrue();
            } else {
                HardwareBufferSession.Slot<PureBuffer, String> ready = null;
                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                while (ready == null && System.nanoTime() < deadline) {
                    ready = session.findReadySlot();
                }
                assertThat(ready).isNotNull();
                assertThat(session.applyLatchTransaction(ready, 0f, 0f, 0, 0, 200, 200)).isTrue();
                // Atomicity proof: whenever READY was observed, its acquireFence was ALREADY
                // installed under slot.mLock so SurfaceFlinger NEVER receives a null fence!
                assertThat(host.lastDrawCommit().mAcquireFence).isSameAs(expectedFence);
                assertThat(workerDone.await(3, TimeUnit.SECONDS)).isTrue();
                session.releaseNativeResources();
            }

            assertThat(expectedFence.mCloseCount.get()).isEqualTo(1);
            assertThat(host.allResourcesClosed()).isTrue();
            assertThat(activeCounter.get()).isZero();
        }
    }

    @Test
    public void completionBetweenTeardownAndRetirementClosesBufferAndFenceExactlyOnce() {
        for (final boolean success : new boolean[] {true, false}) {
            final PureHost host = new PureHost();
            final AtomicInteger activeCount = new AtomicInteger();
            final HardwareBufferSession<PureBuffer, String> session =
                    new HardwareBufferSession<>(host, activeCount);
            session.markAttached();
            assertThat(session.tryAcquireGlobalSlot()).isTrue();
            assertThat(session.ensureValidPlaneSurface()).isTrue();
            assertThat(
                            session.startAsyncRenderIntoIdleSlot(
                                    200, 320, true, "pending", new RecordingSubmitter(host)))
                    .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);

            // The worker finishes after detach starts but before the main thread retires the slot.
            final PureFence fence = new PureFence(false);
            session.markTornDown();
            host.completeNextRender(success, fence);
            assertThat(session.findReadySlot()).isNull();
            assertThat(host.mMainQueueSize()).isZero();
            session.releaseNativeResources();
            session.releaseNativeResources();

            assertThat(fence.mCloseCount.get()).isEqualTo(1);
            assertThat(host.mCreatedBuffers.get(0).mCloseCount.get()).isEqualTo(1);
            assertThat(activeCount.get()).isZero();
            assertThat(host.allResourcesClosed()).isTrue();
        }
    }

    @Test
    public void discardedFrameWaitsForGpuBeforeReusingTheOnlyBackBuffer() {
        checkBackBufferReuse(true, true);
    }

    @Test
    public void frameCompletedBeforeSlotSelectionAlsoWaitsForGpuBeforeReuse() {
        checkBackBufferReuse(true, false);
    }

    @Test
    public void failedFrameWithUnsignaledFenceAlsoWaitsForGpuBeforeReuse() {
        checkBackBufferReuse(false, false);
    }

    private static void checkBackBufferReuse(
            final boolean success, final boolean discardBeforeSelection) {
        final PureHost host = new PureHost();
        final HardwareBufferSession<PureBuffer, String> session =
                new HardwareBufferSession<>(host, new AtomicInteger());
        final RecordingSubmitter submitter = new RecordingSubmitter(host);
        session.markAttached();
        assertThat(session.ensureValidPlaneSurface()).isTrue();
        assertThat(session.startAsyncRenderIntoIdleSlot(200, 320, true, "front", submitter))
                .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);
        host.completeNextRender(true, new PureFence(true));
        assertThat(session.applyLatchTransaction(session.findReadySlot(), 0f, 0f, 0, 0, 200, 200))
                .isTrue();

        assertThat(session.startAsyncRenderIntoIdleSlot(200, 320, true, "back", submitter))
                .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);
        assertThat(session.findReadySlot()).isNull();
        final PureBuffer back = host.mCreatedBuffers.get(1);
        final PureFence gpu = new PureFence(false);
        host.completeNextRender(success, gpu);
        if (discardBeforeSelection) {
            session.discardReadySlot(session.findReadySlot());
            assertThat(session.findReadySlot()).isNull();
        }

        assertThat(session.startAsyncRenderIntoIdleSlot(200, 320, true, "next", submitter))
                .isEqualTo(HardwareBufferSession.RenderStartResult.BUSY);
        assertThat(host.mPendingRenders).isEmpty();
        assertThat(gpu.mCloseCount.get()).isZero();
        assertThat(back.mCloseCount.get()).isZero();
        assertThat(session.isActive()).isTrue();

        gpu.mSignaled.set(true);
        assertThat(session.startAsyncRenderIntoIdleSlot(200, 320, true, "next", submitter))
                .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);
        assertThat(gpu.mCloseCount.get()).isEqualTo(1);
        assertThat(host.mPendingRenders.get(0).mBuffer).isSameAs(back);
        assertThat(host.mCreatedBuffers).hasSize(2);
        host.completeNextRender(true, new PureFence(true));
        session.releaseNativeResources();
        assertThat(host.allResourcesClosed()).isTrue();
        assertThat(gpu.mCloseCount.get()).isEqualTo(1);
    }

    @Test
    public void renderFailureDispatchesRecoveryStrictlyViaMainThreadExecutor()
            throws InterruptedException {
        final AtomicInteger activeCounter = new AtomicInteger(0);
        final PureHost host = new PureHost();
        final HardwareBufferSession<PureBuffer, String> session =
                new HardwareBufferSession<>(host, activeCounter);
        session.markAttached();
        assertThat(session.tryAcquireGlobalSlot()).isTrue();
        assertThat(session.ensureValidPlaneSurface()).isTrue();
        assertThat(
                        session.startAsyncRenderIntoIdleSlot(
                                200, 320, true, "scene", new RecordingSubmitter(host)))
                .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);

        final PendingPureRender pending = host.takeNextPendingRender();
        final PureFence failedFence = new PureFence(true);
        final CountDownLatch done = new CountDownLatch(1);
        final Thread worker = new Thread(new FailedRenderWorker(pending, failedFence, done));
        worker.start();
        assertThat(done.await(3, TimeUnit.SECONDS)).isTrue();

        // Failure fence closed immediately, recovery NOT executed on worker thread!
        assertThat(failedFence.mCloseCount.get()).isEqualTo(1);
        assertThat(host.mRenderFailedMainCount).isZero();
        assertThat(host.mMainQueueSize()).isEqualTo(1);

        // Flushing main-thread queue runs recovery on main thread.
        host.flushMainQueue();
        assertThat(host.mRenderFailedMainCount).isEqualTo(1);

        // After teardown, queued failure recovery is a safe no-op.
        assertThat(
                        session.startAsyncRenderIntoIdleSlot(
                                200, 320, true, "scene-2", new RecordingSubmitter(host)))
                .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);
        final PendingPureRender pending2 = host.takeNextPendingRender();
        final PureFence failedFence2 = new PureFence(true);
        pending2.mListener.onRendered(false, failedFence2);
        session.markTornDown();
        session.releaseNativeResources();
        host.flushMainQueue();
        assertThat(failedFence2.mCloseCount.get()).isEqualTo(1);
        assertThat(host.mRenderFailedMainCount).isEqualTo(1);
        assertThat(host.allResourcesClosed()).isTrue();
    }

    @Test
    public void resizeSettleLatchHoldsCanvasAcrossChangingFramesAndSettlesAfterTwoStableFrames() {
        final AtomicInteger activeCounter = new AtomicInteger(0);
        final PureHost host = new PureHost();
        final HardwareBufferSession<PureBuffer, String> session =
                new HardwareBufferSession<>(host, activeCounter);
        session.markAttached();

        // Cold start does NOT delay.
        assertThat(session.checkResizeSettle(300, 600)).isFalse();
        assertThat(session.isResizeSettling()).isFalse();

        // Latch active plane.
        assertThat(session.tryAcquireGlobalSlot()).isTrue();
        assertThat(session.ensureValidPlaneSurface()).isTrue();
        assertThat(
                        session.startAsyncRenderIntoIdleSlot(
                                300, 600, true, "scene-0", new RecordingSubmitter(host)))
                .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);
        host.completeNextRender(true, new PureFence(true));
        assertThat(session.applyLatchTransaction(session.findReadySlot(), 0f, 0f, 0, 0, 300, 600))
                .isTrue();
        assertThat(session.isActive()).isTrue();
        final int drawsBeforeResize = host.mDrawCommits.size();
        final PureSurface initialSurface = host.mCreatedSurfaces.get(0);

        // Simulate 60-120Hz IME shrink including a repeated intermediate height frame.
        final int[] heights = new int[] {560, 520, 480, 480, 440, 400};
        for (int i = 0; i < heights.length; i++) {
            assertThat(session.checkResizeSettle(300, heights[i])).isTrue();
            session.handleResizeSettleFrame();
            assertThat(session.isActive()).isFalse();
            assertThat(initialSurface.mReleased).isFalse();
            assertThat(host.mCreatedBuffers).hasSize(1);
        }
        // Only ONE setVisibility(false) transaction emitted across all 6 resize frames!
        assertThat(host.mDrawCommits).hasSize(drawsBeforeResize + 1);
        assertThat(host.lastDrawCommit().mVisibleSet).isTrue();
        assertThat(host.lastDrawCommit().mVisible).isFalse();
        assertThat(host.mPostInvalidateCount).isEqualTo(heights.length);

        // Hold settled height (300, 400) for RESIZE_SETTLE_STABLE_FRAMES (2) consecutive frames.
        for (int stable = 0; stable < HardwareBufferSession.RESIZE_SETTLE_STABLE_FRAMES; stable++) {
            assertThat(session.checkResizeSettle(300, 400)).isTrue();
            session.handleResizeSettleFrame();
        }
        // Next frame is settled and re-enables HWC without ever tearing down initialSurface!
        assertThat(session.checkResizeSettle(300, 400)).isFalse();
        assertThat(initialSurface.mReleased).isFalse();
        assertThat(host.mCreatedSurfaces).hasSize(1);
        assertThat(session.applyMoveTransaction(0f, 0f, 0, 0, 300, 400)).isTrue();
        assertThat(session.isActive()).isTrue();

        // Teardown resets resize-settle so next cold start has zero delay.
        session.releaseNativeResources();
        assertThat(session.checkResizeSettle(300, 600)).isFalse();
        assertThat(host.allResourcesClosed()).isTrue();
    }

    @Test
    public void nonBlockingReleaseFencePollingGlobalCapAndNoOpMoveDeduplication() {
        final AtomicInteger activeCounter = new AtomicInteger(0);
        final PureHost host1 = new PureHost();
        final PureHost host2 = new PureHost();
        final PureHost host3 = new PureHost();
        final HardwareBufferSession<PureBuffer, String> s1 =
                new HardwareBufferSession<>(host1, activeCounter);
        final HardwareBufferSession<PureBuffer, String> s2 =
                new HardwareBufferSession<>(host2, activeCounter);
        final HardwareBufferSession<PureBuffer, String> s3 =
                new HardwareBufferSession<>(host3, activeCounter);

        assertThat(s1.tryAcquireGlobalSlot()).isTrue();
        assertThat(s2.tryAcquireGlobalSlot()).isTrue();
        assertThat(s3.tryAcquireGlobalSlot()).isFalse();
        assertThat(activeCounter.get()).isEqualTo(2);

        // Verify no-op move deduplication on s1.
        assertThat(s1.ensureValidPlaneSurface()).isTrue();
        assertThat(
                        s1.startAsyncRenderIntoIdleSlot(
                                200, 320, true, "s0", new RecordingSubmitter(host1)))
                .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);
        host1.completeNextRender(true, new PureFence(true));
        assertThat(s1.applyLatchTransaction(s1.findReadySlot(), 0f, -10f, 0, 10, 200, 210))
                .isTrue();
        final HardwareBufferSession.ReleaseListener slot0Release =
                host1.lastDrawCommit().mReleaseListener;
        final int afterLatchDraws = host1.mDrawCommits.size();
        assertThat(s1.applyMoveTransaction(0f, -12f, 0, 12, 200, 212)).isTrue();
        assertThat(host1.mDrawCommits).hasSize(afterLatchDraws + 1);
        assertThat(s1.applyMoveTransaction(0f, -12f, 0, 12, 200, 212)).isTrue();
        assertThat(host1.mDrawCommits).hasSize(afterLatchDraws + 1);

        // Swap to slot 1 and release slot 0 with unsignaled fence.
        assertThat(
                        s1.startAsyncRenderIntoIdleSlot(
                                200, 320, true, "s1", new RecordingSubmitter(host1)))
                .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);
        host1.completeNextRender(true, new PureFence(true));
        assertThat(s1.applyLatchTransaction(s1.findReadySlot(), 0f, -12f, 0, 12, 200, 212))
                .isTrue();
        final PureFence unsignaledRelease = new PureFence(false);
        slot0Release.onRelease(unsignaledRelease);
        host1.flushMainQueue();

        // Slot 0 release fence is unsignaled -> BUSY, never blocks, never closes fence yet.
        assertThat(
                        s1.startAsyncRenderIntoIdleSlot(
                                200, 320, true, "s2", new RecordingSubmitter(host1)))
                .isEqualTo(HardwareBufferSession.RenderStartResult.BUSY);
        assertThat(unsignaledRelease.mAwaitZeroCalls.get()).isEqualTo(1);
        assertThat(unsignaledRelease.mCloseCount.get()).isZero();

        // Once signaled -> closes fence and reuses slot 0 without reallocating.
        unsignaledRelease.mSignaled.set(true);
        assertThat(
                        s1.startAsyncRenderIntoIdleSlot(
                                200, 320, true, "s2", new RecordingSubmitter(host1)))
                .isEqualTo(HardwareBufferSession.RenderStartResult.STARTED);
        assertThat(unsignaledRelease.mCloseCount.get()).isEqualTo(1);
        assertThat(host1.mCreatedBuffers).hasSize(2);

        s1.releaseNativeResources();
        host1.completeNextRender(true, new PureFence(true));
        s2.releaseNativeResources();
        s3.releaseNativeResources();
        assertThat(activeCounter.get()).isZero();
        assertThat(host1.allResourcesClosed()).isTrue();
    }

    @Test
    public void computeBucketedExtentRespectsBucketAndAreaCaps() {
        assertThat(HardwareBufferSession.computeBucketedExtent(1, 200)).isEqualTo(256);
        assertThat(HardwareBufferSession.computeBucketedExtent(256, 200)).isEqualTo(256);
        assertThat(HardwareBufferSession.computeBucketedExtent(257, 200)).isEqualTo(512);
        assertThat(HardwareBufferSession.computeBucketedExtent(2048, 4096)).isEqualTo(2048);
        assertThat(HardwareBufferSession.computeBucketedExtent(4096, 100)).isEqualTo(4096);
    }

    private static final class PureFence implements HardwareBufferSession.Fence {
        final AtomicBoolean mSignaled;
        final AtomicInteger mAwaitZeroCalls = new AtomicInteger();
        final AtomicInteger mCloseCount = new AtomicInteger();

        PureFence(final boolean signaled) {
            mSignaled = new AtomicBoolean(signaled);
        }

        @Override
        public boolean awaitZero() {
            mAwaitZeroCalls.incrementAndGet();
            return mSignaled.get();
        }

        @Override
        public void close() {
            mCloseCount.incrementAndGet();
        }
    }

    private static final class PureSurface implements HardwareBufferSession.SurfaceHandle {
        boolean mValid = true;
        boolean mReleased;

        @Override
        public boolean isValid() {
            return mValid && !mReleased;
        }

        @Override
        public void release() {
            mReleased = true;
        }
    }

    private static final class PureBuffer {
        final int mWidth;
        final int mHeight;
        final AtomicInteger mCloseCount = new AtomicInteger();

        PureBuffer(final int width, final int height) {
            mWidth = width;
            mHeight = height;
        }
    }

    private static final class PendingPureRender {
        final PureBuffer mBuffer;
        final HardwareBufferSession.RenderListener mListener;

        PendingPureRender(
                final PureBuffer buffer, final HardwareBufferSession.RenderListener listener) {
            mBuffer = buffer;
            mListener = listener;
        }
    }

    private static final class PureCommit {
        PureSurface mSurface;
        PureBuffer mBuffer;
        boolean mBufferSet;
        boolean mBufferCleared;
        HardwareBufferSession.Fence mAcquireFence;
        HardwareBufferSession.ReleaseListener mReleaseListener;
        float mPosX;
        float mPosY;
        int mCropLeft;
        int mCropTop;
        int mCropRight;
        int mCropBottom;
        boolean mVisibleSet;
        boolean mVisible;
        boolean mOpaqueSet;
        boolean mOpaque;
        boolean mDataSpaceSrgbSet;
        boolean mReparentedNull;
        boolean mApplied;
    }

    private static final class PureTransaction
            implements HardwareBufferSession.TransactionHandle<PureBuffer> {
        private final PureHost mHost;
        private PureCommit mCurrent = new PureCommit();
        boolean mClosed;

        PureTransaction(final PureHost host) {
            mHost = host;
        }

        @Override
        public void setBuffer(
                final HardwareBufferSession.SurfaceHandle surface,
                final PureBuffer buffer,
                final HardwareBufferSession.Fence acquireFence,
                final HardwareBufferSession.ReleaseListener releaseListener) {
            mCurrent.mSurface = (PureSurface) surface;
            mCurrent.mBuffer = buffer;
            mCurrent.mBufferSet = true;
            mCurrent.mAcquireFence = acquireFence;
            mCurrent.mReleaseListener = releaseListener;
        }

        @Override
        public void clearBuffer(final HardwareBufferSession.SurfaceHandle surface) {
            mCurrent.mSurface = (PureSurface) surface;
            mCurrent.mBufferCleared = true;
        }

        @Override
        public void setPosition(
                final HardwareBufferSession.SurfaceHandle surface, final float x, final float y) {
            mCurrent.mSurface = (PureSurface) surface;
            mCurrent.mPosX = x;
            mCurrent.mPosY = y;
        }

        @Override
        public void setCrop(
                final HardwareBufferSession.SurfaceHandle surface,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mCurrent.mSurface = (PureSurface) surface;
            mCurrent.mCropLeft = left;
            mCurrent.mCropTop = top;
            mCurrent.mCropRight = right;
            mCurrent.mCropBottom = bottom;
        }

        @Override
        public void setVisibility(
                final HardwareBufferSession.SurfaceHandle surface, final boolean visible) {
            mCurrent.mSurface = (PureSurface) surface;
            mCurrent.mVisibleSet = true;
            mCurrent.mVisible = visible;
        }

        @Override
        public void setOpaque(
                final HardwareBufferSession.SurfaceHandle surface, final boolean opaque) {
            mCurrent.mSurface = (PureSurface) surface;
            mCurrent.mOpaqueSet = true;
            mCurrent.mOpaque = opaque;
        }

        @Override
        public void setDataSpaceSrgb(final HardwareBufferSession.SurfaceHandle surface) {
            mCurrent.mSurface = (PureSurface) surface;
            mCurrent.mDataSpaceSrgbSet = true;
        }

        @Override
        public void reparentNull(final HardwareBufferSession.SurfaceHandle surface) {
            mCurrent.mSurface = (PureSurface) surface;
            mCurrent.mReparentedNull = true;
        }

        @Override
        public void apply() {
            mCurrent.mApplied = true;
            mHost.mTeardownCommits.add(mCurrent);
            mCurrent = new PureCommit();
        }

        @Override
        public void close() {
            mClosed = true;
        }

        PureCommit drain() {
            final PureCommit commit = mCurrent;
            mCurrent = new PureCommit();
            return commit;
        }
    }

    private static final class RecordingSubmitter
            implements HardwareBufferSession.RenderSubmitter<PureBuffer> {
        private final PureHost mHost;

        RecordingSubmitter(final PureHost host) {
            mHost = host;
        }

        @Override
        public boolean submit(
                final PureBuffer buffer, final HardwareBufferSession.RenderListener listener) {
            mHost.mPendingRenders.add(new PendingPureRender(buffer, listener));
            return true;
        }
    }

    private static final class RenderCompleteWorker implements Runnable {
        private final PendingPureRender mPending;
        private final PureFence mFence;
        private final CountDownLatch mGo;
        private final CountDownLatch mDone;

        RenderCompleteWorker(
                final PendingPureRender pending,
                final PureFence fence,
                final CountDownLatch go,
                final CountDownLatch done) {
            mPending = pending;
            mFence = fence;
            mGo = go;
            mDone = done;
        }

        @Override
        public void run() {
            try {
                mGo.await(3, TimeUnit.SECONDS);
                mPending.mListener.onRendered(true, mFence);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                mDone.countDown();
            }
        }
    }

    private static final class FailedRenderWorker implements Runnable {
        private final PendingPureRender mPending;
        private final PureFence mFence;
        private final CountDownLatch mDone;

        FailedRenderWorker(
                final PendingPureRender pending, final PureFence fence, final CountDownLatch done) {
            mPending = pending;
            mFence = fence;
            mDone = done;
        }

        @Override
        public void run() {
            try {
                mPending.mListener.onRendered(false, mFence);
            } finally {
                mDone.countDown();
            }
        }
    }

    private static final class PureHost implements HardwareBufferSession.SessionHost<PureBuffer> {
        final List<PureSurface> mCreatedSurfaces = new ArrayList<>();
        final List<PureBuffer> mCreatedBuffers = new ArrayList<>();
        final List<PureTransaction> mCreatedTransactions = new ArrayList<>();
        final List<PendingPureRender> mPendingRenders = new ArrayList<>();
        final List<PureCommit> mDrawCommits = new ArrayList<>();
        final List<PureCommit> mTeardownCommits = new ArrayList<>();
        final List<Boolean> mActiveStates = new ArrayList<>();
        private final List<Runnable> mMainQueue = new ArrayList<>();
        int mInvalidateCount;
        int mPostInvalidateCount;
        int mRenderFailedMainCount;

        @Override
        public boolean isBufferSupported(final int width, final int height) {
            return true;
        }

        @Override
        public HardwareBufferSession.SurfaceHandle createPlaneSurface() {
            final PureSurface surface = new PureSurface();
            mCreatedSurfaces.add(surface);
            return surface;
        }

        @Override
        public PureBuffer createBuffer(final int width, final int height) {
            final PureBuffer buffer = new PureBuffer(width, height);
            mCreatedBuffers.add(buffer);
            return buffer;
        }

        @Override
        public void closeBuffer(final PureBuffer buffer) {
            buffer.mCloseCount.incrementAndGet();
        }

        @Override
        public HardwareBufferSession.TransactionHandle<PureBuffer> createTransaction() {
            final PureTransaction tx = new PureTransaction(this);
            mCreatedTransactions.add(tx);
            return tx;
        }

        @Override
        public boolean applyTransactionOnDraw(
                final HardwareBufferSession.TransactionHandle<PureBuffer> transaction) {
            mDrawCommits.add(((PureTransaction) transaction).drain());
            return true;
        }

        @Override
        public void executeOnMainThread(final Runnable action) {
            synchronized (mMainQueue) {
                mMainQueue.add(action);
            }
        }

        @Override
        public void onActiveChanged(final boolean active) {
            mActiveStates.add(active);
        }

        @Override
        public void onInvalidateRequested() {
            mInvalidateCount++;
        }

        @Override
        public void onPostInvalidateOnAnimationRequested() {
            mPostInvalidateCount++;
        }

        @Override
        public void onRenderFailedOnMainThread() {
            mRenderFailedMainCount++;
        }

        int mMainQueueSize() {
            synchronized (mMainQueue) {
                return mMainQueue.size();
            }
        }

        void flushMainQueue() {
            final List<Runnable> copy;
            synchronized (mMainQueue) {
                copy = new ArrayList<>(mMainQueue);
                mMainQueue.clear();
            }
            for (int i = 0; i < copy.size(); i++) {
                copy.get(i).run();
            }
        }

        PendingPureRender takeNextPendingRender() {
            return mPendingRenders.remove(0);
        }

        void completeNextRender(final boolean success, final PureFence fence) {
            final PendingPureRender next = mPendingRenders.remove(0);
            next.mListener.onRendered(success, fence);
        }

        PureCommit lastDrawCommit() {
            return mDrawCommits.get(mDrawCommits.size() - 1);
        }

        boolean allResourcesClosed() {
            for (int i = 0; i < mCreatedSurfaces.size(); i++) {
                if (!mCreatedSurfaces.get(i).mReleased) {
                    return false;
                }
            }
            for (int i = 0; i < mCreatedBuffers.size(); i++) {
                if (mCreatedBuffers.get(i).mCloseCount.get() != 1) {
                    return false;
                }
            }
            for (int i = 0; i < mCreatedTransactions.size(); i++) {
                if (!mCreatedTransactions.get(i).mClosed) {
                    return false;
                }
            }
            return true;
        }
    }
}
