// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Region;
import android.os.Build;
import android.view.View;
import android.widget.FrameLayout;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.VANILLA_ICE_CREAM, qualifiers = "mdpi")
public final class HardwareParallaxPlaneRenderingTest extends HardwareParallaxPlaneTestSupport {

    @Test
    public void coldStartSuppressesHolePunchUntilReadyThenLatchesAtomicallyOnPreDraw() {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 320, 1, 600);
        enableAndSignalSurface(mounted, backend);

        // Frame 0: kicks off async render, keeps Canvas active (zero black flash).
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(mounted.mStage.surfaceHostForTest().isPunchHoleEnabled()).isFalse();
        assertThat(mounted.mStage.surfaceHostForTest().gatherTransparentRegion(new Region()))
                .isTrue();
        assertThat(mounted.mStage.hardwareParallaxPlaneForTest().shouldSkipCanvasBackgroundDraw())
                .isFalse();
        assertThat(backend.mPendingRenders).hasSize(1);
        assertThat(backend.mAppliedDraws).isEmpty();
        assertThat(backend.mPendingRenders.get(0).mContentW).isEqualTo(VIEWPORT);
        assertThat(backend.mPendingRenders.get(0).mContentH).isEqualTo(320);
        assertThat(backend.mPendingRenders.get(0).mBackdropColor).isEqualTo(Color.BLACK);

        // Complete render with valid acquire fence.
        final FakeFence acquireFence = new FakeFence(true);
        backend.completeNextRender(true, acquireFence);
        assertThat(acquireFence.mCloseCount).isZero();

        // Frame 1: atomic latch via applyTransactionOnDraw; acquireFence closed right after.
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(mounted.mStage.surfaceHostForTest().isPunchHoleEnabled()).isTrue();
        assertThat(mounted.mStage.hardwareParallaxPlaneForTest().shouldSkipCanvasBackgroundDraw())
                .isTrue();
        assertThat(acquireFence.mCloseCount).isEqualTo(1);
        assertThat(backend.mAppliedDraws).hasSize(1);

        final FakeDrawCommit latch = backend.mAppliedDraws.get(0);
        assertThat(latch.mBufferSet).isTrue();
        assertThat(latch.mVisibleSet).isTrue();
        assertThat(latch.mVisible).isTrue();
        assertThat(latch.mOpaqueSet).isTrue();
        assertThat(latch.mOpaque).isTrue();
        assertThat(latch.mDataSpaceSrgbSet).isTrue();
        assertThat(latch.mPosX).isEqualTo(0f);
        assertThat(latch.mPosY).isEqualTo(-60f);
        assertThat(latch.mCrop).isEqualTo(new Rect(0, 60, VIEWPORT, 260));
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isEqualTo(1);
    }

    @Test
    public void pureDpuScrollZeroRedrawWithExactSubpixelPositionAndBufferLocalCrop() {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 320, 1, 600);
        activateInitialFrame(mounted, backend);
        assertThat(backend.mTotalRenderRequests).isEqualTo(1);

        // Integer foreground scroll pans background without re-recording or redrawing buffer.
        ((AbstractAdapterView<?, ?>) mounted.mForeground).scrollForInput(-40);
        dispatchPreDraw(mounted.mStage);
        assertThat(backend.mTotalRenderRequests).isEqualTo(1);
        assertThat(backend.mPendingRenders).isEmpty();
        final FakeDrawCommit moved = backend.lastCommit();
        assertThat(moved.mBufferSet).isFalse();
        assertThat(moved.mPosX).isEqualTo(0f);
        final int expectedTop = mounted.mBackground.getChildAt(0).getTop();
        assertThat(moved.mPosY).isEqualTo((float) expectedTop);
        assertThat(moved.mCrop)
                .isEqualTo(new Rect(0, -expectedTop, VIEWPORT, -expectedTop + VIEWPORT));

        // Sub-pixel residual translation: pure DPU setPosition + floor/ceil crop within contentH.
        ((AbstractAdapterView<?, ?>) mounted.mBackground)
                .placeScene(0, expectedTop, false, false, 100, -0.4f);
        dispatchPreDraw(mounted.mStage);
        assertThat(backend.mTotalRenderRequests).isEqualTo(1);
        final FakeDrawCommit subpixelCommit = backend.lastCommit();
        assertThat(subpixelCommit.mBufferSet).isFalse();
        assertThat(subpixelCommit.mPosX).isEqualTo(0f);
        final float expectedSubpixelY = (float) expectedTop - 0.4f;
        assertThat(subpixelCommit.mPosY).isEqualTo(expectedSubpixelY);
        assertThat(subpixelCommit.mCrop.top).isEqualTo((int) Math.floor(-expectedSubpixelY));
        assertThat(subpixelCommit.mCrop.bottom)
                .isEqualTo(Math.min(320, (int) Math.ceil((float) VIEWPORT - expectedSubpixelY)));
        assertThat(subpixelCommit.mCrop.bottom).isLessThanOrEqualTo(320);

        // Pure sub-pixel boundary near bottom edge: crop never exposes bucket padding [320..512].
        ((AbstractAdapterView<?, ?>) mounted.mBackground)
                .placeScene(0, -120, false, false, 100, 0f);
        dispatchPreDraw(mounted.mStage);
        assertThat(backend.mTotalRenderRequests).isEqualTo(1);
        final FakeDrawCommit bottomEdge = backend.lastCommit();
        assertThat(bottomEdge.mPosY).isEqualTo(-120f);
        assertThat(bottomEdge.mCrop).isEqualTo(new Rect(0, 120, VIEWPORT, 320));
    }

    @Test
    public void oldChildExitStrictSubsetReuseAchievesZeroRedrawAndNewChildSwapsPingPong() {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 6, 120, 6, 120);
        // Capture initial strip: rows 0 (0..120) and 1 (120..240), plus let's start at -10 so rows
        // 0 (-10..110), 1 (110..230) are attached, then shift down so row 0 (-120..0) exits while
        // row 1 (0..120) + row 2 (120..240) are present. First capture rows 0, 1, 2 together!
        ((AbstractAdapterView<?, ?>) mounted.mBackground).placeScene(0, -50, false, false, 100, 0f);
        // Row 0: [-50..70], Row 1: [70..190], Row 2: [190..310] -> contentH = 360 (capTop = -50).
        assertThat(mounted.mBackground.getChildCount()).isEqualTo(3);
        activateInitialFrame(mounted, backend);
        assertThat(backend.mTotalRenderRequests).isEqualTo(1);

        // Scroll 80px further: Row 0 exits completely, leaving strict subset {Row 1 [-10..110],
        // Row 2 [110..230]} inside captured range [-130..230] which still covers [0..200]!
        ((AbstractAdapterView<?, ?>) mounted.mBackground).placeScene(1, -10, false, false, 100, 0f);
        assertThat(mounted.mBackground.getChildCount()).isEqualTo(2);
        dispatchPreDraw(mounted.mStage);
        assertThat(backend.mTotalRenderRequests).isEqualTo(1);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(backend.lastCommit().mPosY).isEqualTo(-130f);
        assertThat(backend.lastCommit().mCrop).isEqualTo(new Rect(0, 130, VIEWPORT, 330));

        // Scroll further so NEW Row 3 enters (not in slot 0's captured scene):
        // Frame k falls back to Canvas for 1 frame (setVisibility(false)) and starts ping-pong
        // render into slot 1!
        ((AbstractAdapterView<?, ?>) mounted.mBackground).placeScene(1, -50, false, false, 100, 0f);
        assertThat(mounted.mBackground.getChildCount()).isEqualTo(3);
        final FakeSlot slot0 = backend.mCreatedSlots.get(0);

        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(mounted.mStage.surfaceHostForTest().isPunchHoleEnabled()).isFalse();
        assertThat(backend.lastCommit().mVisibleSet).isTrue();
        assertThat(backend.lastCommit().mVisible).isFalse();
        assertThat(backend.mTotalRenderRequests).isEqualTo(2);
        assertThat(backend.mCreatedSlots).hasSize(2);
        final FakeSlot slot1 = backend.mCreatedSlots.get(1);
        assertThat(slot1).isNotSameAs(slot0);

        // Complete slot 1 render -> Frame k+1 latches slot 1 atomically!
        final FakeFence slot1Acquire = new FakeFence(true);
        backend.completeNextRender(true, slot1Acquire);
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(mounted.mStage.surfaceHostForTest().isPunchHoleEnabled()).isTrue();
        assertThat(slot1Acquire.mCloseCount).isEqualTo(1);
        assertThat(backend.lastCommit().mSlot).isSameAs(slot1);
        assertThat(backend.lastCommit().mVisible).isTrue();
    }

    @Test
    public void glideStyleDescendantInvalidationKeepsFrontBufferActiveAndSwapsPingPong() {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 320, 1, 600);
        activateInitialFrame(mounted, backend);
        final FakeSlot slot0 = backend.mCreatedSlots.get(0);

        // Pure child offset does NOT mark content dirty.
        final View row0 = mounted.mBackground.getChildAt(0);
        final AbstractAdapterView<?, ?> bgHost = mounted.mBackground;
        final View prev = bgHost.beginChildOffset(row0);
        try {
            mounted.mStage.onDescendantInvalidated(mounted.mBackground, row0);
        } finally {
            bgHost.endChildOffset(prev);
        }
        dispatchPreDraw(mounted.mStage);
        assertThat(backend.mTotalRenderRequests).isEqualTo(1);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();

        // Glide finishes decoding image inside row0 -> triggers non-offset descendant invalidation.
        final View imageDescendant = new View(mActivity);
        mounted.mStage.onDescendantInvalidated(mounted.mBackground, imageDescendant);

        // Next onPreDraw: slot 0 STAYS ACTIVE & translating via DPU while slot 1 renders!
        ((AbstractAdapterView<?, ?>) mounted.mForeground).scrollForInput(-20);
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(mounted.mStage.surfaceHostForTest().isPunchHoleEnabled()).isTrue();
        assertThat(backend.lastCommit().mBufferSet).isFalse();
        assertThat(backend.mTotalRenderRequests).isEqualTo(2);
        assertThat(backend.mPendingRenders).hasSize(1);
        final FakeSlot slot1 = backend.mCreatedSlots.get(1);
        assertThat(slot1).isNotSameAs(slot0);

        // Slot 1 completes -> next frame swaps atomically to slot 1!
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(backend.lastCommit().mSlot).isSameAs(slot1);
    }

    @Test
    public void nonBlockingReleaseFencePollingAndBackgroundThreadReleaseCallback()
            throws InterruptedException {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 320, 1, 600);
        activateInitialFrame(mounted, backend);
        final HardwareParallaxPlane.ReleaseCallback slot0ReleaseCb =
                backend.lastCommit().mReleaseCallback;
        assertThat(slot0ReleaseCb).isNotNull();

        // Dirty -> renders into slot 1 and latches slot 1.
        mounted.mStage.onDescendantInvalidated(mounted.mBackground, new View(mActivity));
        dispatchPreDraw(mounted.mStage);
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(mounted.mStage);
        assertThat(backend.mTotalRenderRequests).isEqualTo(2);

        // Compositor releases slot 0 from a background Binder thread with an UNSIGNALED fence.
        final FakeFence unsignaledReleaseFence = new FakeFence(false);
        final CountDownLatch delivered = new CountDownLatch(1);
        final Thread binderThread =
                new Thread(() -> {
                    slot0ReleaseCb.onRelease(unsignaledReleaseFence);
                    delivered.countDown();
                });
        binderThread.start();
        assertThat(delivered.await(3, TimeUnit.SECONDS)).isTrue();
        backend.flushMainThreadQueue();

        // Trigger another content invalidation: slot 0's releaseFence is NOT signaled yet, so
        // UI thread MUST NOT block and MUST NOT start a render into slot 0 yet.
        mounted.mStage.onDescendantInvalidated(mounted.mBackground, new View(mActivity));
        dispatchPreDraw(mounted.mStage);
        assertThat(unsignaledReleaseFence.mAwaitZeroCalls).isEqualTo(1);
        assertThat(unsignaledReleaseFence.mCloseCount).isZero();
        assertThat(backend.mTotalRenderRequests).isEqualTo(2);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();

        // Once releaseFence signals, next onPreDraw closes it and reuses slot 0 cleanly!
        unsignaledReleaseFence.mSignaled = true;
        dispatchPreDraw(mounted.mStage);
        assertThat(unsignaledReleaseFence.mCloseCount).isEqualTo(1);
        assertThat(backend.mTotalRenderRequests).isEqualTo(3);
    }

    @Test
    public void syncFenceAndBufferTeardownOnErrorOverwriteLateRenderAndLateRelease()
            throws InterruptedException {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 320, 1, 600);
        enableAndSignalSurface(mounted, backend);

        // 1) Failed RenderResult closes its acquireFence cleanly and keeps Canvas fallback.
        dispatchPreDraw(mounted.mStage);
        final FakeFence failedFence = new FakeFence(true);
        backend.completeNextRender(false, failedFence);
        assertThat(failedFence.mCloseCount).isEqualTo(1);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();

        // 2) Ready slot superseded before latch closes its unlatched acquireFence cleanly.
        dispatchPreDraw(mounted.mStage);
        final FakeFence supersededFence = new FakeFence(true);
        backend.completeNextRender(true, supersededFence);
        // Move scene completely out of coverage before next onPreDraw!
        ((AbstractAdapterView<?, ?>) mounted.mBackground)
                .placeScene(0, -180, false, false, 100, 0f);
        dispatchPreDraw(mounted.mStage);
        assertThat(supersededFence.mCloseCount).isEqualTo(1);

        // 3) Teardown while slot is RENDERING defers renderer+buffer close until late callback!
        assertThat(backend.mPendingRenders).hasSize(1);
        final FakeSlot renderingSlot = backend.mPendingRenders.get(0).mSlot;
        final FakeSurface surfaceBeforeTeardown = backend.mCreatedSurfaces.get(0);
        assertThat(renderingSlot.mCloseCount).isZero();

        mounted.mStage.setHardwareBackgroundPlaneEnabled(false);
        assertThat(surfaceBeforeTeardown.mReleased).isTrue();
        assertThat(backend.mTeardownCommits).hasSize(1);
        final FakeDrawCommit teardown = backend.mTeardownCommits.get(0);
        assertThat(teardown.mBufferCleared).isTrue();
        assertThat(teardown.mVisibleSet).isTrue();
        assertThat(teardown.mVisible).isFalse();
        assertThat(teardown.mReparentedNull).isTrue();
        assertThat(teardown.mApplied).isTrue();
        assertThat(teardown.mClosed).isTrue();
        // Because slot was RENDERING, backend close is deferred until completion callback!
        assertThat(renderingSlot.mCloseCount).isZero();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();

        // Late RenderResult arrives after teardown: closes acquireFence AND closes slot!
        final FakeFence lateAcquire = new FakeFence(true);
        backend.completeNextRender(true, lateAcquire);
        assertThat(lateAcquire.mCloseCount).isEqualTo(1);
        assertThat(renderingSlot.mCloseCount).isEqualTo(1);

        // 4) Re-enable, latch, then disable -> late ReleaseCallback on background thread closes
        // releaseFence immediately!
        enableAndSignalSurface(mounted, backend);
        dispatchPreDraw(mounted.mStage);
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(mounted.mStage);
        final HardwareParallaxPlane.ReleaseCallback releaseCb =
                backend.lastCommit().mReleaseCallback;
        mounted.mStage.setHardwareBackgroundPlaneEnabled(false);

        final FakeFence lateRelease = new FakeFence(true);
        final CountDownLatch latch = new CountDownLatch(1);
        new Thread(
                        () -> {
                            releaseCb.onRelease(lateRelease);
                            latch.countDown();
                        })
                .start();
        assertThat(latch.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(lateRelease.mCloseCount).isEqualTo(1);
        assertThat(backend.allResourcesClosed()).isTrue();
    }

    @Test
    public void bucketedAllocationReusesWithinBucketAndShrinksWhenOverDouble() {
        assertThat(HardwareParallaxPlane.computeBucketedExtent(300, 200)).isEqualTo(512);
        assertThat(HardwareParallaxPlane.computeBucketedExtent(512, 200)).isEqualTo(512);
        assertThat(HardwareParallaxPlane.computeBucketedExtent(513, 200)).isEqualTo(768);
        assertThat(HardwareParallaxPlane.computeBucketedExtent(2048, 4096)).isEqualTo(2048);

        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 300, 1, 600);
        activateInitialFrame(mounted, backend);
        assertThat(backend.mCreatedSlots).hasSize(1);
        assertThat(backend.mCreatedSlots.get(0).mHeight).isEqualTo(512);

        // Release slot 0 by swapping to slot 1, then grow content to 480 (still fits 512 bucket!).
        mounted.mBackground.setAdapter(new SolidRows(1, 480, Color.GREEN));
        layoutStage(mounted.mStage, VIEWPORT, VIEWPORT);
        dispatchPreDraw(mounted.mStage);
        assertThat(backend.mCreatedSlots).hasSize(2);
        assertThat(backend.mCreatedSlots.get(1).mHeight).isEqualTo(512);
        final HardwareParallaxPlane.ReleaseCallback slot0Rel =
                backend.mAppliedDraws.get(0).mReleaseCallback;
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(mounted.mStage);
        final HardwareParallaxPlane.ReleaseCallback slot1Rel =
                backend.lastCommit().mReleaseCallback;
        slot0Rel.onRelease(new FakeFence(true));
        backend.flushMainThreadQueue();

        // Grow content to 600 (> 512) -> reallocates slot 0 to 768 and closes old 512 slot!
        final FakeSlot old512Slot0 = backend.mCreatedSlots.get(0);
        mounted.mBackground.setAdapter(new SolidRows(1, 600, Color.RED));
        layoutStage(mounted.mStage, VIEWPORT, VIEWPORT);
        dispatchPreDraw(mounted.mStage);
        assertThat(old512Slot0.mCloseCount).isEqualTo(1);
        assertThat(backend.mCreatedSlots).hasSize(3);
        assertThat(backend.mCreatedSlots.get(2).mHeight).isEqualTo(768);
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(mounted.mStage);
        assertThat(slot1Rel).isNotNull();
        slot1Rel.onRelease(new FakeFence(true));
        backend.flushMainThreadQueue();

        // Shrink content to 200 (allocH 512 > 200 * 2) -> reallocates down to 256!
        final FakeSlot old512Slot1 = backend.mCreatedSlots.get(1);
        mounted.mBackground.setAdapter(new SolidRows(1, 200, Color.YELLOW));
        layoutStage(mounted.mStage, VIEWPORT, VIEWPORT);
        dispatchPreDraw(mounted.mStage);
        assertThat(old512Slot1.mCloseCount).isEqualTo(1);
        assertThat(backend.mCreatedSlots.get(backend.mCreatedSlots.size() - 1).mHeight)
                .isEqualTo(256);
    }

    @Test
    public void shortParallaxPlaneDoesNotChurnGrallocBuffers() {
        final FakeBackend backend = new FakeBackend();
        final ParallaxView stage = new ParallaxView(mActivity);
        mCreatedStages.add(stage);
        stage.installHardwareParallaxBackendForTest(backend);
        final TrackingListView background = new TrackingListView(mActivity);
        final ListView<SolidRows> foreground = new ListView<>(mActivity);
        background.setBackgroundColor(Color.BLACK);
        background.setAdapter(new SolidRows(1, 100, Color.BLUE));
        foreground.setAdapter(new SolidRows(1, 200, Color.TRANSPARENT));
        stage.addView(background);
        stage.addView(foreground);
        mRoot.addView(stage, new FrameLayout.LayoutParams(VIEWPORT, 100));
        forceHardwareAccelerated(stage);
        layoutStage(stage, VIEWPORT, 100);

        final Mounted mounted = new Mounted(stage, background, foreground);
        activateInitialFrame(mounted, backend);
        assertThat(backend.mCreatedSlots).hasSize(1);
        assertThat(backend.mCreatedSlots.get(0).mHeight).isEqualTo(256);

        // Repeatedly invalidate & ping-pong swap on a 100px (< 128px) plane: zero buffer churn!
        HardwareParallaxPlane.ReleaseCallback prevRelease = backend.lastCommit().mReleaseCallback;
        for (int round = 0; round < 6; round++) {
            stage.onDescendantInvalidated(background, new View(mActivity));
            dispatchPreDraw(stage);
            backend.completeNextRender(true, new FakeFence(true));
            dispatchPreDraw(stage);
            final HardwareParallaxPlane.ReleaseCallback nextRelease =
                    backend.lastCommit().mReleaseCallback;
            if (prevRelease != null) {
                prevRelease.onRelease(new FakeFence(true));
                backend.flushMainThreadQueue();
            }
            prevRelease = nextRelease;
        }
        assertThat(backend.mCreatedSlots).hasSize(2);
    }

    @Test
    public void monotonicContentGenSurvivesDiscardedReadySlotOnScrollReversal() {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 6, 120, 6, 120);
        mounted.mBackground.setItemViewCacheSize(4);
        final AbstractAdapterView<?, ?> bgHost = mounted.mBackground;
        bgHost.placeScene(0, -50, false, false, 100, 0f);
        activateInitialFrame(mounted, backend);
        assertThat(backend.mTotalRenderRequests).isEqualTo(1);

        // Glide invalidation increments mContentGen while scrolling forward so slot 1 renders a
        // forward window {row1, row2, row3}.
        mounted.mStage.onDescendantInvalidated(mounted.mBackground, new View(mActivity));
        bgHost.placeScene(1, -50, false, false, 100, 0f);
        dispatchPreDraw(mounted.mStage);
        assertThat(backend.mTotalRenderRequests).isEqualTo(2);
        final FakeFence discardedReadyFence = new FakeFence(true);
        backend.completeNextRender(true, discardedReadyFence);

        // Before latching slot 1, scroll reverses back to {row0, row1, row2} (slot 0's geometry).
        // Slot 1 misses and is discarded, yet monotonic mContentGen detects slot 0 is stale and
        // immediately kicks off render #3 so the Glide update is NEVER lost!
        bgHost.placeScene(0, -50, false, false, 100, 0f);
        dispatchPreDraw(mounted.mStage);
        assertThat(discardedReadyFence.mCloseCount).isEqualTo(1);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(backend.mTotalRenderRequests).isEqualTo(3);
        assertThat(backend.mPendingRenders).hasSize(1);

        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(backend.lastCommit().mBufferSet).isTrue();
    }

    @Test
    public void workerThreadRenderFailureUpdatesContentGenStrictlyOnMainThread()
            throws InterruptedException {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 320, 1, 600);
        enableAndSignalSurface(mounted, backend);
        dispatchPreDraw(mounted.mStage);

        final HardwareParallaxPlane plane = mounted.mStage.hardwareParallaxPlaneForTest();
        final long contentGenBefore =
                ReflectionHelpers.<Long>getField(plane, "mContentGen").longValue();
        final FakeFence failedFence = new FakeFence(true);
        final CountDownLatch delivered = new CountDownLatch(1);
        final Thread worker =
                new Thread(new WorkerRenderFailureTrigger(backend, failedFence, delivered));
        worker.start();
        assertThat(delivered.await(3, TimeUnit.SECONDS)).isTrue();

        // Off-main-thread callback MUST close fence immediately without mutating mContentGen!
        assertThat(failedFence.mCloseCount).isEqualTo(1);
        assertThat(ReflectionHelpers.<Long>getField(plane, "mContentGen").longValue())
                .isEqualTo(contentGenBefore);

        // Main-thread queue dispatch performs the contentGen bump safely on the main thread.
        backend.flushMainThreadQueue();
        assertThat(ReflectionHelpers.<Long>getField(plane, "mContentGen").longValue())
                .isEqualTo(contentGenBefore + 1L);
    }

    private static final class WorkerRenderFailureTrigger implements Runnable {
        private final FakeBackend mBackend;
        private final FakeFence mFence;
        private final CountDownLatch mDone;

        WorkerRenderFailureTrigger(
                final FakeBackend backend, final FakeFence fence, final CountDownLatch done) {
            mBackend = backend;
            mFence = fence;
            mDone = done;
        }

        @Override
        public void run() {
            try {
                mBackend.completeNextRender(false, mFence);
            } finally {
                mDone.countDown();
            }
        }
    }
}
