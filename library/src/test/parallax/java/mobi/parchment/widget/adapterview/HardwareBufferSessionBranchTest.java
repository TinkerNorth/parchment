// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class HardwareBufferSessionBranchTest {

    private static final class FakeFence implements HardwareBufferSession.Fence {
        boolean mSignaled = true;
        int mClosed;

        FakeFence(final boolean signaled) {
            mSignaled = signaled;
        }

        @Override
        public boolean awaitZero() {
            return mSignaled;
        }

        @Override
        public void close() {
            mClosed++;
        }
    }

    private static final class FakeSurface implements HardwareBufferSession.SurfaceHandle {
        boolean mValid = true;
        int mReleased;

        @Override
        public boolean isValid() {
            return mValid;
        }

        @Override
        public void release() {
            mValid = false;
            mReleased++;
        }
    }

    private static final class FakeTx implements HardwareBufferSession.TransactionHandle<String> {
        boolean mThrowOnSet;
        boolean mThrowOnHide;
        HardwareBufferSession.ReleaseListener mLastRelease;
        int mApplied;
        int mClosed;

        @Override
        public void setBuffer(
                final HardwareBufferSession.SurfaceHandle surface,
                final String buffer,
                final HardwareBufferSession.Fence acquireFence,
                final HardwareBufferSession.ReleaseListener releaseListener) {
            if (mThrowOnSet) throw new IllegalStateException("setBuffer boom");
            mLastRelease = releaseListener;
        }

        @Override
        public void clearBuffer(final HardwareBufferSession.SurfaceHandle surface) {}

        @Override
        public void setPosition(
                final HardwareBufferSession.SurfaceHandle surface, final float x, final float y) {
            if (mThrowOnSet) throw new IllegalStateException("setPosition boom");
        }

        @Override
        public void setCrop(
                final HardwareBufferSession.SurfaceHandle surface,
                final int left,
                final int top,
                final int right,
                final int bottom) {}

        @Override
        public void setVisibility(
                final HardwareBufferSession.SurfaceHandle surface, final boolean visible) {
            if (!visible && mThrowOnHide) throw new IllegalStateException("hide boom");
        }

        @Override
        public void setOpaque(
                final HardwareBufferSession.SurfaceHandle surface, final boolean opaque) {}

        @Override
        public void setDataSpaceSrgb(final HardwareBufferSession.SurfaceHandle surface) {}

        @Override
        public void reparentNull(final HardwareBufferSession.SurfaceHandle surface) {}

        @Override
        public void apply() {
            mApplied++;
        }

        @Override
        public void close() {
            mClosed++;
        }
    }

    private static final class FakeHost implements HardwareBufferSession.SessionHost<String> {
        boolean mBufferSupported = true;
        boolean mNullSurface;
        boolean mNullBuffer;
        boolean mNullTx;
        boolean mApplyOnDraw = true;
        boolean mDeferMain;
        final List<Runnable> mMainQueue = new ArrayList<>();
        FakeSurface mLastSurface;
        FakeTx mLastTx;
        int mBuffersCreated;
        int mBuffersClosed;
        int mActiveChanges;
        int mInvalidates;
        int mPostInvalidates;
        int mRenderFailures;

        void drainMain() {
            final List<Runnable> copy = new ArrayList<>(mMainQueue);
            mMainQueue.clear();
            for (final Runnable r : copy) r.run();
        }

        @Override
        public boolean isBufferSupported(final int width, final int height) {
            return mBufferSupported;
        }

        @Override
        public HardwareBufferSession.SurfaceHandle createPlaneSurface() {
            if (mNullSurface) return null;
            mLastSurface = new FakeSurface();
            return mLastSurface;
        }

        @Override
        public String createBuffer(final int width, final int height) {
            if (mNullBuffer) return null;
            return "buf-" + (++mBuffersCreated) + "-" + width + "x" + height;
        }

        @Override
        public void closeBuffer(final String buffer) {
            mBuffersClosed++;
        }

        @Override
        public HardwareBufferSession.TransactionHandle<String> createTransaction() {
            if (mNullTx) return null;
            mLastTx = new FakeTx();
            return mLastTx;
        }

        @Override
        public boolean applyTransactionOnDraw(
                final HardwareBufferSession.TransactionHandle<String> transaction) {
            return mApplyOnDraw;
        }

        @Override
        public void executeOnMainThread(final Runnable action) {
            if (mDeferMain) mMainQueue.add(action);
            else action.run();
        }

        @Override
        public void onActiveChanged(final boolean active) {
            mActiveChanges++;
        }

        @Override
        public void onInvalidateRequested() {
            mInvalidates++;
        }

        @Override
        public void onPostInvalidateOnAnimationRequested() {
            mPostInvalidates++;
        }

        @Override
        public void onRenderFailedOnMainThread() {
            mRenderFailures++;
        }
    }

    @Test
    public void sessionCoversBucketingResizeSettleGlobalCapAllocationLatchMoveReleaseAndErrors() {
        // Bucketed extent: normal, zero crossAxis, and clamped by MAX_PLANE_AREA_PX.
        assertEquals(256, HardwareBufferSession.computeBucketedExtent(100, 200));
        assertEquals(256, HardwareBufferSession.computeBucketedExtent(100, 0));
        assertEquals(2048, HardwareBufferSession.computeBucketedExtent(1900, 4096));

        final AtomicInteger globalCount = new AtomicInteger(0);
        final FakeHost host = new FakeHost();
        final HardwareBufferSession<String, String> session =
                new HardwareBufferSession<>(host, globalCount);

        // Resize settle state machine: initial size sets baseline, size change starts settle, then
        // decays.
        assertFalse(session.checkResizeSettle(200, 300));
        assertFalse(session.isResizeSettling());
        assertTrue(session.checkResizeSettle(240, 300));
        assertTrue(session.isResizeSettling());
        session.handleResizeSettleFrame();
        assertEquals(1, host.mPostInvalidates);
        assertTrue(session.checkResizeSettle(240, 300));
        assertTrue(session.checkResizeSettle(240, 300));
        assertFalse(session.checkResizeSettle(240, 300));
        assertFalse(session.isResizeSettling());

        // Global slot cap exceeded -> tryAcquireGlobalSlot returns false.
        globalCount.set(HardwareBufferSession.MAX_ACTIVE_PLANES);
        assertFalse(session.tryAcquireGlobalSlot());
        globalCount.set(0);
        assertTrue(session.tryAcquireGlobalSlot());
        assertTrue(session.tryAcquireGlobalSlot()); // idempotent

        // ensureValidPlaneSurface: null surface, invalid surface, valid surface.
        host.mNullSurface = true;
        assertFalse(session.ensureValidPlaneSurface());
        host.mNullSurface = false;
        assertTrue(session.ensureValidPlaneSurface());
        host.mLastSurface.mValid = false;
        assertTrue(session.ensureValidPlaneSurface()); // recreates invalid surface

        // Unsupported dimensions / null buffer / submit failure.
        host.mBufferSupported = false;
        assertEquals(
                HardwareBufferSession.RenderStartResult.UNSUPPORTED,
                session.startAsyncRenderIntoIdleSlot(200, 300, true, "s0", (b, l) -> true));
        host.mBufferSupported = true;

        host.mNullBuffer = true;
        assertEquals(
                HardwareBufferSession.RenderStartResult.UNSUPPORTED,
                session.startAsyncRenderIntoIdleSlot(200, 300, true, "s0", (b, l) -> true));
        host.mNullBuffer = false;

        assertEquals(
                HardwareBufferSession.RenderStartResult.UNSUPPORTED,
                session.startAsyncRenderIntoIdleSlot(200, 300, true, "s0", (b, l) -> false));

        // Render slot 0 vertical, complete with acquire fence, latch, deduplicated move, actual
        // move, hide!
        final HardwareBufferSession.RenderListener[] listeners =
                new HardwareBufferSession.RenderListener[2];
        assertEquals(
                HardwareBufferSession.RenderStartResult.STARTED,
                session.startAsyncRenderIntoIdleSlot(
                        200,
                        300,
                        true,
                        "scene-0",
                        (b, l) -> {
                            listeners[0] = l;
                            return true;
                        }));
        assertNull(session.findReadySlot());
        assertNull(session.sceneOf(null));

        final FakeFence acq0 = new FakeFence(true);
        listeners[0].onRendered(true, acq0);
        final HardwareBufferSession.Slot<String, String> ready0 = session.findReadySlot();
        assertNotNull(ready0);
        assertEquals("scene-0", session.sceneOf(ready0));
        assertTrue(session.applyLatchTransaction(ready0, 0f, -10f, 0, 10, 200, 210));
        assertTrue(acq0.mClosed >= 1);
        final HardwareBufferSession.ReleaseListener rel0 = host.mLastTx.mLastRelease;
        assertNotNull(rel0);

        // Move with new coords, then identical coords (deduplicated fast path!), then changed crop!
        assertTrue(session.applyMoveTransaction(0f, -12f, 0, 12, 200, 212));
        assertTrue(session.applyMoveTransaction(0f, -12f, 0, 12, 200, 212));
        assertTrue(session.applyMoveTransaction(1f, -12f, 0, 12, 200, 212));

        // Hide plane for Canvas frame, then move makes surface visible again!
        session.hidePlaneForCanvasFrame();
        assertFalse(session.isActive());
        assertTrue(session.applyMoveTransaction(0f, -15f, 0, 15, 200, 215));
        assertTrue(session.isActive());

        // Start slot 1 while slot 0 is PRESENTED; both busy -> 3rd returns BUSY and sets
        // pendingRenderWaitingForSlot!
        assertEquals(
                HardwareBufferSession.RenderStartResult.STARTED,
                session.startAsyncRenderIntoIdleSlot(
                        200,
                        300,
                        true,
                        "scene-1",
                        (b, l) -> {
                            listeners[1] = l;
                            return true;
                        }));
        assertEquals(
                HardwareBufferSession.RenderStartResult.BUSY,
                session.startAsyncRenderIntoIdleSlot(200, 300, true, "scene-2", (b, l) -> true));

        // Complete slot 1, latch slot 1 (slot 0 becomes non-presented), fire release fence on slot
        // 0!
        listeners[1].onRendered(true, new FakeFence(true));
        final HardwareBufferSession.Slot<String, String> ready1 = session.findReadySlot();
        assertNotNull(ready1);
        assertTrue(session.applyLatchTransaction(ready1, 0f, -20f, 0, 20, 200, 220));
        final FakeFence relFence0 = new FakeFence(true);
        rel0.onRelease(
                relFence0); // fires finishSlotReleaseOnMainThread -> marks slot 0 FREE & triggers
        // invalidate!
        assertTrue(host.mInvalidates >= 2);

        // Reuse slot 0 with different cross-axis & horizontal orientation (needsBufferAllocation
        // horizontal & oversize shrink!).
        assertEquals(
                HardwareBufferSession.RenderStartResult.STARTED,
                session.startAsyncRenderIntoIdleSlot(
                        1024,
                        200,
                        false,
                        "horiz-big",
                        (b, l) -> {
                            l.onRendered(true, new FakeFence(true));
                            return true;
                        }));
        final HardwareBufferSession.Slot<String, String> readyH = session.findReadySlot();
        assertNotNull(readyH);
        session.discardReadySlot(readyH);
        session.discardReadySlot(null);

        // Now shrink horizontal contentW dramatically so slot.mAllocW > contentW * 2 ->
        // reallocates!
        assertEquals(
                HardwareBufferSession.RenderStartResult.STARTED,
                session.startAsyncRenderIntoIdleSlot(
                        120,
                        200,
                        false,
                        "horiz-small",
                        (b, l) -> {
                            l.onRendered(false, new FakeFence(true)); // render failure branch!
                            return true;
                        }));
        assertEquals(1, host.mRenderFailures);

        // Transaction failure / exception branches in hidePlaneForCanvasFrame,
        // applyMoveTransaction, applyLatchTransaction!
        host.mLastTx.mThrowOnHide = true;
        session.hidePlaneForCanvasFrame(); // catches RuntimeException -> releases resources
        assertFalse(session.isActive());

        // Re-acquire and test applyLatchTransaction when slot is not READY + when tx is null + when
        // apply fails.
        assertTrue(session.tryAcquireGlobalSlot());
        assertTrue(session.ensureValidPlaneSurface());
        assertEquals(
                HardwareBufferSession.RenderStartResult.STARTED,
                session.startAsyncRenderIntoIdleSlot(
                        200,
                        300,
                        true,
                        "err-slot",
                        (b, l) -> {
                            l.onRendered(true, new FakeFence(true));
                            return true;
                        }));
        final HardwareBufferSession.Slot<String, String> errReady = session.findReadySlot();
        host.mNullTx = true;
        assertFalse(session.applyLatchTransaction(errReady, 0f, 0f, 0, 0, 200, 300));
        assertFalse(session.applyMoveTransaction(0f, 0f, 0, 0, 200, 300));
        host.mNullTx = false;

        // Release plane surface only & full teardown with deferred release callback (retired
        // slot!).
        assertTrue(session.tryAcquireGlobalSlot());
        assertTrue(session.ensureValidPlaneSurface());
        host.mDeferMain = true;
        assertEquals(
                HardwareBufferSession.RenderStartResult.STARTED,
                session.startAsyncRenderIntoIdleSlot(
                        200,
                        300,
                        true,
                        "teardown-slot",
                        (b, l) -> {
                            l.onRendered(true, new FakeFence(true));
                            return true;
                        }));
        final HardwareBufferSession.Slot<String, String> tdReady = session.findReadySlot();
        assertTrue(session.applyLatchTransaction(tdReady, 0f, 0f, 0, 0, 200, 300));
        final HardwareBufferSession.ReleaseListener tdRel = host.mLastTx.mLastRelease;
        session.releasePlaneSurfaceOnly();
        final FakeFence lateFence = new FakeFence(true);
        tdRel.onRelease(lateFence);
        session.releaseNativeResources();
        host.drainMain(); // retired slot closes fence cleanly!
        assertTrue(lateFence.mClosed >= 1);
        assertEquals(0, globalCount.get());
    }
}
