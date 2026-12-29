// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Pure-JVM double-buffered slot, sync-fence, retirement, surface-recreation, and resize-settle
 * state machine for {@link HardwareParallaxPlane}.
 *
 * <p>All per-slot mutable fields ({@code mState}, {@code mAcquireFence}, {@code mReleaseFence},
 * {@code mScene}, {@code mRetired}, {@code mRenderGen}, {@code mPresentGen}, {@code mBuffer}) are
 * mutated and observed atomically under {@code slot.mLock}. Fences and buffers are always closed
 * outside {@code slot.mLock}.
 */
final class HardwareBufferSession<B, S> {
    static final int MAX_ACTIVE_PLANES = 2;
    static final int MAX_PLANE_DIMENSION_PX = 4096;
    static final long MAX_PLANE_AREA_PX = 4096L * 2048L;
    static final int SCROLL_BUCKET_PX = 256;
    static final int RESIZE_SETTLE_STABLE_FRAMES = 2;

    private static final int SLOT_COUNT = 2;
    private static final AtomicInteger sGlobalActivePlaneCount = new AtomicInteger(0);

    enum SlotState {
        FREE,
        RENDERING,
        READY,
        PRESENTED
    }

    enum RenderStartResult {
        STARTED,
        BUSY,
        UNSUPPORTED
    }

    interface Fence {
        boolean awaitZero();

        void close();
    }

    interface ReleaseListener {
        void onRelease(Fence releaseFence);
    }

    interface RenderListener {
        void onRendered(boolean success, Fence acquireFence);
    }

    interface RenderSubmitter<B> {
        boolean submit(B buffer, RenderListener listener);
    }

    interface SurfaceHandle {
        boolean isValid();

        void release();
    }

    interface TransactionHandle<B> {
        void setBuffer(
                SurfaceHandle surface,
                B buffer,
                Fence acquireFence,
                ReleaseListener releaseListener);

        void clearBuffer(SurfaceHandle surface);

        void setPosition(SurfaceHandle surface, float x, float y);

        void setCrop(SurfaceHandle surface, int left, int top, int right, int bottom);

        void setVisibility(SurfaceHandle surface, boolean visible);

        void setOpaque(SurfaceHandle surface, boolean opaque);

        void setDataSpaceSrgb(SurfaceHandle surface);

        void reparentNull(SurfaceHandle surface);

        void apply();

        void close();
    }

    interface SessionHost<B> {
        boolean isBufferSupported(int width, int height);

        SurfaceHandle createPlaneSurface();

        B createBuffer(int width, int height);

        void closeBuffer(B buffer);

        TransactionHandle<B> createTransaction();

        boolean applyTransactionOnDraw(TransactionHandle<B> transaction);

        void executeOnMainThread(Runnable action);

        void onActiveChanged(boolean active);

        void onInvalidateRequested();

        void onPostInvalidateOnAnimationRequested();

        void onRenderFailedOnMainThread();
    }

    static final class Slot<B, S> {
        final Object mLock = new Object();
        SlotState mState = SlotState.FREE;
        B mBuffer;
        int mAllocW;
        int mAllocH;
        S mScene;
        long mRenderGen;
        long mPresentGen;
        Fence mAcquireFence;
        Fence mReleaseFence;
        boolean mRetired;
    }

    private final SessionHost<B> mHost;
    private final AtomicInteger mActivePlaneCounter;
    private Slot<B, S> mSlot0;
    private Slot<B, S> mSlot1;
    private SurfaceHandle mPlaneSurface;
    private TransactionHandle<B> mFrameTransaction;
    private Slot<B, S> mPresentedSlot;
    private long mNextRenderGen;
    private long mNextPresentGen;
    private boolean mHoldsGlobalSlot;
    private boolean mActive;
    private boolean mSurfaceVisible;
    private boolean mSurfaceConfigured;
    private boolean mPendingRenderWaitingForSlot;
    private volatile boolean mTornDown;
    private boolean mHasLastMove;
    private float mLastMovePosX;
    private float mLastMovePosY;
    private int mLastMoveCropLeft;
    private int mLastMoveCropTop;
    private int mLastMoveCropRight;
    private int mLastMoveCropBottom;
    private boolean mHasLastViewportSize;
    private int mLastViewportW;
    private int mLastViewportH;
    private int mResizeSettleRemainingFrames;

    HardwareBufferSession(final SessionHost<B> host) {
        this(host, sGlobalActivePlaneCount);
    }

    HardwareBufferSession(final SessionHost<B> host, final AtomicInteger activePlaneCounter) {
        mHost = Objects.requireNonNull(host, "host");
        mActivePlaneCounter = Objects.requireNonNull(activePlaneCounter, "activePlaneCounter");
    }

    static int activePlaneCount() {
        return sGlobalActivePlaneCount.get();
    }

    static int computeBucketedExtent(final int contentAxis, final int crossAxis) {
        final int bucketed =
                ((contentAxis + SCROLL_BUCKET_PX - 1) / SCROLL_BUCKET_PX) * SCROLL_BUCKET_PX;
        final int maxByArea =
                crossAxis > 0
                        ? (int) Math.min(MAX_PLANE_DIMENSION_PX, MAX_PLANE_AREA_PX / crossAxis)
                        : MAX_PLANE_DIMENSION_PX;
        final int capped = Math.min(bucketed, Math.min(MAX_PLANE_DIMENSION_PX, maxByArea));
        return Math.max(contentAxis, capped);
    }

    boolean isActive() {
        return mActive;
    }

    boolean isTornDown() {
        return mTornDown;
    }

    void markAttached() {
        mTornDown = false;
    }

    void markTornDown() {
        mTornDown = true;
    }

    boolean checkResizeSettle(final int viewportW, final int viewportH) {
        if (!mHasLastViewportSize) {
            mHasLastViewportSize = true;
            mLastViewportW = viewportW;
            mLastViewportH = viewportH;
            mResizeSettleRemainingFrames = 0;
            return false;
        }
        if (viewportW != mLastViewportW || viewportH != mLastViewportH) {
            mLastViewportW = viewportW;
            mLastViewportH = viewportH;
            mResizeSettleRemainingFrames = RESIZE_SETTLE_STABLE_FRAMES;
            return true;
        }
        if (mResizeSettleRemainingFrames > 0) {
            mResizeSettleRemainingFrames--;
            return true;
        }
        return false;
    }

    boolean isResizeSettling() {
        return mResizeSettleRemainingFrames > 0;
    }

    void resetResizeSettle() {
        mHasLastViewportSize = false;
        mLastViewportW = 0;
        mLastViewportH = 0;
        mResizeSettleRemainingFrames = 0;
    }

    void handleResizeSettleFrame() {
        if (mPlaneSurface != null && !mPlaneSurface.isValid()) {
            releasePlaneSurfaceOnly();
        }
        hidePlaneForCanvasFrame();
        mHost.onPostInvalidateOnAnimationRequested();
    }

    boolean tryAcquireGlobalSlot() {
        if (mHoldsGlobalSlot) {
            return true;
        }
        while (true) {
            final int current = mActivePlaneCounter.get();
            if (current >= MAX_ACTIVE_PLANES) {
                return false;
            }
            if (mActivePlaneCounter.compareAndSet(current, current + 1)) {
                mHoldsGlobalSlot = true;
                return true;
            }
        }
    }

    boolean ensureValidPlaneSurface() {
        if (mPlaneSurface != null && !mPlaneSurface.isValid()) {
            releasePlaneSurfaceOnly();
        }
        if (mPlaneSurface == null) {
            final SurfaceHandle created = mHost.createPlaneSurface();
            if (created == null || !created.isValid()) {
                if (created != null) {
                    created.release();
                }
                releaseNativeResources();
                return false;
            }
            mPlaneSurface = created;
            mSurfaceConfigured = false;
            mSurfaceVisible = false;
        }
        return true;
    }

    Slot<B, S> findReadySlot() {
        return findSlotInState(SlotState.READY);
    }

    Slot<B, S> presentedSlot() {
        return mPresentedSlot;
    }

    S sceneOf(final Slot<B, S> slot) {
        if (slot == null) {
            return null;
        }
        synchronized (slot.mLock) {
            return slot.mRetired ? null : slot.mScene;
        }
    }

    void discardReadySlot(final Slot<B, S> slot) {
        if (slot == null) {
            return;
        }
        final Fence fenceToClose;
        synchronized (slot.mLock) {
            if (slot.mRetired || slot.mState != SlotState.READY) {
                return;
            }
            fenceToClose = slot.mAcquireFence;
            slot.mAcquireFence = null;
            slot.mState = SlotState.FREE;
            slot.mScene = null;
        }
        if (fenceToClose != null) {
            fenceToClose.close();
        }
    }

    void markPendingRenderWaitingForSlot() {
        mPendingRenderWaitingForSlot = true;
        mHost.onPostInvalidateOnAnimationRequested();
    }

    RenderStartResult startAsyncRenderIntoIdleSlot(
            final int contentW,
            final int contentH,
            final boolean vertical,
            final S scene,
            final RenderSubmitter<B> submitter) {
        if (findSlotInState(SlotState.RENDERING) != null) {
            return RenderStartResult.BUSY;
        }
        final int allocW = vertical ? contentW : computeBucketedExtent(contentW, contentH);
        final int allocH = vertical ? computeBucketedExtent(contentH, contentW) : contentH;

        final int chosenIndex = selectIdleSlotIndex();
        if (chosenIndex < 0) {
            return RenderStartResult.BUSY;
        }

        Slot<B, S> slot = slotAt(chosenIndex);
        final boolean needsAlloc =
                needsBufferAllocation(slot, contentW, contentH, allocW, allocH, vertical);
        if (needsAlloc) {
            if (slot != null) {
                retireSlot(chosenIndex);
            }
            if (!mHost.isBufferSupported(allocW, allocH)) {
                return RenderStartResult.UNSUPPORTED;
            }
            final B buffer = mHost.createBuffer(allocW, allocH);
            if (buffer == null) {
                return RenderStartResult.UNSUPPORTED;
            }
            slot = new Slot<>();
            slot.mBuffer = buffer;
            slot.mAllocW = allocW;
            slot.mAllocH = allocH;
            setSlotAt(chosenIndex, slot);
        }

        final long renderGen = ++mNextRenderGen;
        final Slot<B, S> targetSlot = slot;
        final B targetBuffer;
        final Fence staleAcquire;
        synchronized (targetSlot.mLock) {
            staleAcquire = targetSlot.mAcquireFence;
            targetSlot.mAcquireFence = null;
            targetSlot.mState = SlotState.RENDERING;
            targetSlot.mRenderGen = renderGen;
            targetSlot.mScene = scene;
            targetBuffer = targetSlot.mBuffer;
        }
        if (staleAcquire != null) {
            staleAcquire.close();
        }
        mPendingRenderWaitingForSlot = false;

        boolean submitted = false;
        try {
            submitted =
                    submitter.submit(
                            targetBuffer,
                            new RenderCompletionCallback<>(this, targetSlot, renderGen));
        } finally {
            if (!submitted) {
                abortFailedRenderSubmission(targetSlot, renderGen);
            }
        }
        return submitted ? RenderStartResult.STARTED : RenderStartResult.UNSUPPORTED;
    }

    boolean applyLatchTransaction(
            final Slot<B, S> slot,
            final float posX,
            final float posY,
            final int cropLeft,
            final int cropTop,
            final int cropRight,
            final int cropBottom) {
        final TransactionHandle<B> tx = obtainFrameTransaction();
        if (tx == null || mPlaneSurface == null) {
            releaseNativeResources();
            return false;
        }
        final SurfaceHandle surface = mPlaneSurface;
        final long presentGen = ++mNextPresentGen;
        final B buffer;
        final Fence acquireFence;
        synchronized (slot.mLock) {
            if (slot.mRetired || slot.mState != SlotState.READY || slot.mBuffer == null) {
                buffer = null;
                acquireFence = null;
            } else {
                slot.mPresentGen = presentGen;
                slot.mState = SlotState.PRESENTED;
                buffer = slot.mBuffer;
                acquireFence = slot.mAcquireFence;
                slot.mAcquireFence = null;
            }
        }
        if (buffer == null) {
            releaseNativeResources();
            return false;
        }
        mPresentedSlot = slot;

        boolean applied;
        try {
            tx.setBuffer(
                    surface,
                    buffer,
                    acquireFence,
                    new SlotReleaseCallback<>(this, slot, presentGen));
            tx.setPosition(surface, posX, posY);
            tx.setCrop(surface, cropLeft, cropTop, cropRight, cropBottom);
            if (!mSurfaceConfigured) {
                tx.setOpaque(surface, true);
                tx.setDataSpaceSrgb(surface);
                mSurfaceConfigured = true;
            }
            tx.setVisibility(surface, true);
            applied = mHost.applyTransactionOnDraw(tx);
        } catch (final RuntimeException unavailable) {
            applied = false;
        } finally {
            if (acquireFence != null) {
                acquireFence.close();
            }
        }
        if (!applied) {
            closeFrameTransaction();
            releaseNativeResources();
            return false;
        }
        mSurfaceVisible = true;
        mHasLastMove = false;
        setActive(true);
        return true;
    }

    boolean applyMoveTransaction(
            final float posX,
            final float posY,
            final int cropLeft,
            final int cropTop,
            final int cropRight,
            final int cropBottom) {
        if (mSurfaceVisible
                && mHasLastMove
                && Float.compare(mLastMovePosX, posX) == 0
                && Float.compare(mLastMovePosY, posY) == 0
                && mLastMoveCropLeft == cropLeft
                && mLastMoveCropTop == cropTop
                && mLastMoveCropRight == cropRight
                && mLastMoveCropBottom == cropBottom) {
            setActive(true);
            return true;
        }
        final TransactionHandle<B> tx = obtainFrameTransaction();
        if (tx == null || mPlaneSurface == null) {
            releaseNativeResources();
            return false;
        }
        boolean applied;
        try {
            tx.setPosition(mPlaneSurface, posX, posY);
            tx.setCrop(mPlaneSurface, cropLeft, cropTop, cropRight, cropBottom);
            if (!mSurfaceVisible) {
                tx.setVisibility(mPlaneSurface, true);
            }
            applied = mHost.applyTransactionOnDraw(tx);
        } catch (final RuntimeException unavailable) {
            applied = false;
        }
        if (!applied) {
            closeFrameTransaction();
            releaseNativeResources();
            return false;
        }
        mSurfaceVisible = true;
        mHasLastMove = true;
        mLastMovePosX = posX;
        mLastMovePosY = posY;
        mLastMoveCropLeft = cropLeft;
        mLastMoveCropTop = cropTop;
        mLastMoveCropRight = cropRight;
        mLastMoveCropBottom = cropBottom;
        setActive(true);
        return true;
    }

    void hidePlaneForCanvasFrame() {
        if (mSurfaceVisible && mPlaneSurface != null && mPlaneSurface.isValid()) {
            final TransactionHandle<B> tx = obtainFrameTransaction();
            if (tx == null) {
                closeFrameTransaction();
                releaseNativeResources();
                return;
            }
            boolean applied;
            try {
                tx.setVisibility(mPlaneSurface, false);
                applied = mHost.applyTransactionOnDraw(tx);
            } catch (final RuntimeException unavailable) {
                applied = false;
            }
            if (!applied) {
                closeFrameTransaction();
                releaseNativeResources();
                return;
            }
            mSurfaceVisible = false;
            mHasLastMove = false;
        }
        setActive(false);
    }

    /**
     * Releases the current {@link SurfaceHandle} and retires every {@link SlotState#PRESENTED} slot
     * bound to that surface (including {@code mPresentedSlot}) while preserving any in-flight
     * {@link SlotState#RENDERING} or {@link SlotState#READY} slot so it can latch cleanly onto a
     * recreated surface.
     */
    void releasePlaneSurfaceOnly() {
        final SurfaceHandle surface = mPlaneSurface;
        mPlaneSurface = null;
        mSurfaceVisible = false;
        mSurfaceConfigured = false;
        mHasLastMove = false;
        for (int i = 0; i < SLOT_COUNT; i++) {
            final Slot<B, S> slot = slotAt(i);
            if (slot == null) {
                continue;
            }
            final boolean shouldRetire;
            if (slot == mPresentedSlot) {
                shouldRetire = true;
            } else {
                synchronized (slot.mLock) {
                    shouldRetire = slot.mState == SlotState.PRESENTED;
                }
            }
            if (shouldRetire) {
                retireSlot(i);
            }
        }
        mPresentedSlot = null;
        if (surface == null) {
            return;
        }
        try {
            if (surface.isValid()) {
                final TransactionHandle<B> tx = mHost.createTransaction();
                if (tx != null) {
                    try {
                        tx.clearBuffer(surface);
                        tx.setVisibility(surface, false);
                        tx.reparentNull(surface);
                        tx.apply();
                    } finally {
                        tx.close();
                    }
                }
            }
        } catch (final RuntimeException ignored) {
            // Best-effort native surface cleanup.
        } finally {
            surface.release();
        }
    }

    void releaseNativeResources() {
        final boolean wasActive = mActive;
        releasePlaneSurfaceOnly();
        closeFrameTransaction();
        for (int i = 0; i < SLOT_COUNT; i++) {
            retireSlot(i);
        }
        mPresentedSlot = null;
        mPendingRenderWaitingForSlot = false;
        resetResizeSettle();
        mActive = false;
        mHost.onActiveChanged(false);
        releaseGlobalSlot();
        if (wasActive) {
            mHost.onInvalidateRequested();
        }
    }

    void onRenderComplete(
            final Slot<B, S> slot,
            final long renderGen,
            final boolean success,
            final Fence acquireFence) {
        final Fence fenceToClose;
        final B bufferToClose;
        final boolean notifySuccess;
        final boolean notifyFailure;
        synchronized (slot.mLock) {
            final boolean retired = slot.mRetired;
            final boolean stale = mTornDown || slot.mRenderGen != renderGen;
            if (retired) {
                fenceToClose = acquireFence;
                bufferToClose = takeBufferLocked(slot);
                notifySuccess = false;
                notifyFailure = false;
            } else if (stale) {
                fenceToClose = acquireFence;
                bufferToClose = null;
                notifySuccess = false;
                notifyFailure = false;
            } else if (success) {
                fenceToClose = slot.mAcquireFence;
                slot.mAcquireFence = acquireFence;
                slot.mState = SlotState.READY;
                bufferToClose = null;
                notifySuccess = true;
                notifyFailure = false;
            } else {
                fenceToClose = acquireFence;
                slot.mState = SlotState.FREE;
                slot.mScene = null;
                bufferToClose = null;
                notifySuccess = false;
                notifyFailure = true;
            }
        }
        try {
            if (fenceToClose != null) {
                fenceToClose.close();
            }
        } finally {
            if (bufferToClose != null) {
                mHost.closeBuffer(bufferToClose);
            }
        }
        if (notifySuccess) {
            mHost.executeOnMainThread(new InvalidateOnRenderSuccessTask<>(this));
        } else if (notifyFailure) {
            mHost.executeOnMainThread(new RecoverOnRenderFailureTask<>(this));
        }
    }

    void onSlotReleasedFromCompositor(
            final Slot<B, S> slot, final long presentGen, final Fence releaseFence) {
        final Fence fenceToClose;
        final boolean dispatchMain;
        synchronized (slot.mLock) {
            if (slot.mRetired || slot.mPresentGen != presentGen) {
                fenceToClose = releaseFence;
                dispatchMain = false;
            } else {
                fenceToClose = slot.mReleaseFence;
                slot.mReleaseFence = releaseFence;
                dispatchMain = true;
            }
        }
        if (fenceToClose != null) {
            fenceToClose.close();
        }
        if (dispatchMain) {
            mHost.executeOnMainThread(new FinishSlotReleaseTask<>(this, slot, presentGen));
        }
    }

    private void finishSlotReleaseOnMainThread(final Slot<B, S> slot, final long presentGen) {
        final Fence fenceToClose;
        synchronized (slot.mLock) {
            if (slot.mRetired || slot.mPresentGen != presentGen) {
                fenceToClose = slot.mReleaseFence;
                slot.mReleaseFence = null;
            } else {
                fenceToClose = null;
                if (slot.mState == SlotState.PRESENTED && slot != mPresentedSlot) {
                    slot.mState = SlotState.FREE;
                }
            }
        }
        if (fenceToClose != null) {
            fenceToClose.close();
        }
        if (mPendingRenderWaitingForSlot && !mTornDown) {
            mPendingRenderWaitingForSlot = false;
            mHost.onInvalidateRequested();
        }
    }

    private void handleRenderSuccessOnMainThread() {
        if (!mTornDown) {
            mHost.onInvalidateRequested();
        }
    }

    private void handleRenderFailureOnMainThread() {
        if (!mTornDown) {
            mHost.onRenderFailedOnMainThread();
        }
    }

    private int selectIdleSlotIndex() {
        for (int i = 0; i < SLOT_COUNT; i++) {
            final Slot<B, S> candidate = slotAt(i);
            if (candidate == null) {
                return i;
            }
            if (candidate == mPresentedSlot) {
                continue;
            }
            Fence staleAcquire = null;
            Fence signaledRelease = null;
            boolean usable = false;
            synchronized (candidate.mLock) {
                if (candidate.mRetired || candidate.mState == SlotState.PRESENTED) {
                    continue;
                }
                if (candidate.mState == SlotState.READY) {
                    staleAcquire = candidate.mAcquireFence;
                    candidate.mAcquireFence = null;
                    candidate.mState = SlotState.FREE;
                    candidate.mScene = null;
                }
                if (candidate.mState == SlotState.FREE) {
                    if (candidate.mReleaseFence == null) {
                        usable = true;
                    } else if (candidate.mReleaseFence.awaitZero()) {
                        signaledRelease = candidate.mReleaseFence;
                        candidate.mReleaseFence = null;
                        usable = true;
                    }
                }
            }
            try {
                if (staleAcquire != null) {
                    staleAcquire.close();
                }
            } finally {
                if (signaledRelease != null) {
                    signaledRelease.close();
                }
            }
            if (usable) {
                return i;
            }
        }
        return -1;
    }

    private boolean needsBufferAllocation(
            final Slot<B, S> slot,
            final int contentW,
            final int contentH,
            final int allocW,
            final int allocH,
            final boolean vertical) {
        if (slot == null) {
            return true;
        }
        final boolean hasBuffer;
        synchronized (slot.mLock) {
            hasBuffer = slot.mBuffer != null;
        }
        if (!hasBuffer || slot.mAllocW < contentW || slot.mAllocH < contentH) {
            return true;
        }
        if (vertical) {
            return slot.mAllocW != contentW
                    || (slot.mAllocH > allocH && slot.mAllocH > contentH * 2);
        }
        return slot.mAllocH != contentH || (slot.mAllocW > allocW && slot.mAllocW > contentW * 2);
    }

    private void abortFailedRenderSubmission(final Slot<B, S> slot, final long renderGen) {
        final B bufferToClose;
        synchronized (slot.mLock) {
            if (!slot.mRetired && slot.mRenderGen == renderGen) {
                slot.mState = SlotState.FREE;
                slot.mScene = null;
            }
            bufferToClose = slot.mRetired ? takeBufferLocked(slot) : null;
        }
        if (bufferToClose != null) {
            mHost.closeBuffer(bufferToClose);
        }
    }

    private void retireSlot(final int index) {
        final Slot<B, S> slot = slotAt(index);
        if (slot == null) {
            return;
        }
        setSlotAt(index, null);
        if (mPresentedSlot == slot) {
            mPresentedSlot = null;
        }
        final Fence acquireToClose;
        final Fence releaseToClose;
        final B bufferToClose;
        synchronized (slot.mLock) {
            slot.mRetired = true;
            acquireToClose = slot.mAcquireFence;
            slot.mAcquireFence = null;
            releaseToClose = slot.mReleaseFence;
            slot.mReleaseFence = null;
            slot.mScene = null;
            bufferToClose = slot.mState != SlotState.RENDERING ? takeBufferLocked(slot) : null;
        }
        try {
            if (acquireToClose != null) {
                acquireToClose.close();
            }
        } finally {
            try {
                if (releaseToClose != null) {
                    releaseToClose.close();
                }
            } finally {
                if (bufferToClose != null) {
                    mHost.closeBuffer(bufferToClose);
                }
            }
        }
    }

    private Slot<B, S> findSlotInState(final SlotState state) {
        for (int i = 0; i < SLOT_COUNT; i++) {
            final Slot<B, S> slot = slotAt(i);
            if (slot == null) {
                continue;
            }
            synchronized (slot.mLock) {
                if (!slot.mRetired && slot.mState == state) {
                    return slot;
                }
            }
        }
        return null;
    }

    private Slot<B, S> slotAt(final int index) {
        return index == 0 ? mSlot0 : mSlot1;
    }

    private void setSlotAt(final int index, final Slot<B, S> slot) {
        if (index == 0) {
            mSlot0 = slot;
        } else {
            mSlot1 = slot;
        }
    }

    private B takeBufferLocked(final Slot<B, S> slot) {
        final B buffer = slot.mBuffer;
        slot.mBuffer = null;
        return buffer;
    }

    private void setActive(final boolean active) {
        final boolean changed = mActive != active;
        mActive = active;
        mHost.onActiveChanged(active);
        if (changed) {
            mHost.onInvalidateRequested();
        }
    }

    private TransactionHandle<B> obtainFrameTransaction() {
        if (mFrameTransaction == null) {
            mFrameTransaction = mHost.createTransaction();
        }
        return mFrameTransaction;
    }

    private void closeFrameTransaction() {
        final TransactionHandle<B> tx = mFrameTransaction;
        if (tx != null) {
            mFrameTransaction = null;
            tx.close();
        }
    }

    private void releaseGlobalSlot() {
        if (!mHoldsGlobalSlot) {
            return;
        }
        mHoldsGlobalSlot = false;
        mActivePlaneCounter.decrementAndGet();
    }

    private static final class RenderCompletionCallback<B, S> implements RenderListener {
        private final HardwareBufferSession<B, S> mSession;
        private final Slot<B, S> mSlot;
        private final long mRenderGen;

        RenderCompletionCallback(
                final HardwareBufferSession<B, S> session,
                final Slot<B, S> slot,
                final long renderGen) {
            mSession = session;
            mSlot = slot;
            mRenderGen = renderGen;
        }

        @Override
        public void onRendered(final boolean success, final Fence acquireFence) {
            mSession.onRenderComplete(mSlot, mRenderGen, success, acquireFence);
        }
    }

    private static final class SlotReleaseCallback<B, S> implements ReleaseListener {
        private final HardwareBufferSession<B, S> mSession;
        private final Slot<B, S> mSlot;
        private final long mPresentGen;

        SlotReleaseCallback(
                final HardwareBufferSession<B, S> session,
                final Slot<B, S> slot,
                final long presentGen) {
            mSession = session;
            mSlot = slot;
            mPresentGen = presentGen;
        }

        @Override
        public void onRelease(final Fence releaseFence) {
            mSession.onSlotReleasedFromCompositor(mSlot, mPresentGen, releaseFence);
        }
    }

    private static final class FinishSlotReleaseTask<B, S> implements Runnable {
        private final HardwareBufferSession<B, S> mSession;
        private final Slot<B, S> mSlot;
        private final long mPresentGen;

        FinishSlotReleaseTask(
                final HardwareBufferSession<B, S> session,
                final Slot<B, S> slot,
                final long presentGen) {
            mSession = session;
            mSlot = slot;
            mPresentGen = presentGen;
        }

        @Override
        public void run() {
            mSession.finishSlotReleaseOnMainThread(mSlot, mPresentGen);
        }
    }

    private static final class InvalidateOnRenderSuccessTask<B, S> implements Runnable {
        private final HardwareBufferSession<B, S> mSession;

        InvalidateOnRenderSuccessTask(final HardwareBufferSession<B, S> session) {
            mSession = session;
        }

        @Override
        public void run() {
            mSession.handleRenderSuccessOnMainThread();
        }
    }

    private static final class RecoverOnRenderFailureTask<B, S> implements Runnable {
        private final HardwareBufferSession<B, S> mSession;

        RecoverOnRenderFailureTask(final HardwareBufferSession<B, S> session) {
            mSession = session;
        }

        @Override
        public void run() {
            mSession.handleRenderFailureOnMainThread();
        }
    }
}
