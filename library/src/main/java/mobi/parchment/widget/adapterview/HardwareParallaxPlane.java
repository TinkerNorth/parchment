// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Region;
import android.os.Build;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import java.util.Objects;

/**
 * Opt-in API 34+ Hardware Composer (HWC) DPU background parallax coordinator backed by {@link
 * HardwarePlaneEligibility}, {@link HardwareSceneMatcher}, {@link HardwareBufferSession}, and
 * {@link Api34HardwareParallaxBackend}.
 */
final class HardwareParallaxPlane
        implements HardwareBufferSession.SessionHost<HardwareParallaxPlane.BufferSlotBackend> {

    static final int MAX_ACTIVE_PLANES = HardwareBufferSession.MAX_ACTIVE_PLANES;
    static final int MAX_PLANE_DIMENSION_PX = HardwareBufferSession.MAX_PLANE_DIMENSION_PX;
    static final long MAX_PLANE_AREA_PX = HardwareBufferSession.MAX_PLANE_AREA_PX;
    static final int SCROLL_BUCKET_PX = HardwareBufferSession.SCROLL_BUCKET_PX;

    interface CanvasDrawer {
        void draw(Canvas canvas);
    }

    interface FenceHandle extends HardwareBufferSession.Fence {}

    interface ReleaseCallback {
        void onRelease(FenceHandle releaseFence);
    }

    interface RenderCallback {
        void onRendered(boolean success, FenceHandle acquireFence);
    }

    interface PlaneSurface extends HardwareBufferSession.SurfaceHandle {}

    interface BufferSlotBackend {
        boolean recordAndDraw(
                int contentW,
                int contentH,
                int backdropColor,
                CanvasDrawer drawer,
                RenderCallback callback);

        void close();
    }

    interface FrameTransaction {
        void setBuffer(
                PlaneSurface surface,
                BufferSlotBackend slot,
                FenceHandle acquireFence,
                ReleaseCallback releaseCallback);

        void clearBuffer(PlaneSurface surface);

        void setPosition(PlaneSurface surface, float x, float y);

        void setCrop(PlaneSurface surface, Rect crop);

        void setVisibility(PlaneSurface surface, boolean visible);

        void setOpaque(PlaneSurface surface, boolean opaque);

        void setDataSpaceSrgb(PlaneSurface surface);

        void reparentNull(PlaneSurface surface);

        void apply();

        void close();
    }

    interface Backend {
        boolean isBufferSupported(int width, int height);

        boolean isHostReady(ParallaxStage stage, ParallaxSurfaceHost host);

        PlaneSurface createPlaneSurface(ParallaxSurfaceHost host);

        FrameTransaction createTransaction();

        boolean applyTransactionOnDraw(ParallaxStage stage, FrameTransaction transaction);

        BufferSlotBackend createBufferSlot(int width, int height);

        void executeOnMainThread(Runnable action);
    }

    static Backend defaultBackend(final Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return null;
        }
        return new Api34HardwareParallaxBackend(context);
    }

    static int activePlaneCountForTest() {
        return HardwareBufferSession.activePlaneCount();
    }

    static boolean resolveOpaqueBackdropColor(final View background, final int[] outColor) {
        return HardwarePlaneEligibility.resolveOpaqueBackdropColor(background, outColor);
    }

    static int computeBucketedExtent(final int contentAxis, final int crossAxis) {
        return HardwareBufferSession.computeBucketedExtent(contentAxis, crossAxis);
    }

    private final ParallaxStage mStage;
    private final Backend mBackend;
    private final ViewTreeObserver.OnPreDrawListener mPreDrawListener;
    private final HardwarePlaneEligibility mEligibility = new HardwarePlaneEligibility();
    private final HardwareSceneMatcher mMatcher = new HardwareSceneMatcher();
    private final HardwareBufferSession<BufferSlotBackend, HardwareSceneMatcher.CapturedScene>
            mSession;
    private final int[] mBackdropColorScratch = new int[1];
    private final Rect mVisibleClipScratch = new Rect();
    private final Rect mCaptureBoundsScratch = new Rect();
    private final Rect mIsoClipScratch = new Rect();
    private final HardwareSceneMatcher.HitResult mHitScratch = new HardwareSceneMatcher.HitResult();
    private final Paint mPaddingBackdropPaint = new Paint();

    private ParallaxSurfaceHost mSurfaceHost;
    private ViewTreeObserver mObservedTree;
    private boolean mPreDrawRegistered;
    private volatile long mContentGen = 1L;
    private int mLastBackdropColor;
    private boolean mHasAppliedClip;
    private int mLastAppliedClipLeft;
    private int mLastAppliedClipTop;
    private int mLastAppliedClipRight;
    private int mLastAppliedClipBottom;

    HardwareParallaxPlane(final ParallaxStage stage, final Backend backend) {
        mStage = Objects.requireNonNull(stage, "stage");
        mBackend = Objects.requireNonNull(backend, "backend");
        mPreDrawListener = new PreDrawCallback(this);
        mSession = new HardwareBufferSession<>(this);
    }

    boolean isActive() {
        return mSession.isActive();
    }

    boolean shouldSkipCanvasBackgroundDraw() {
        return mSession.isActive() && mSurfaceHost != null && mSurfaceHost.isPunchHoleEnabled();
    }

    ParallaxSurfaceHost surfaceHost() {
        return mSurfaceHost;
    }

    void drawPaddingBackdropIfNeeded(
            final Canvas canvas, final AbstractAdapterView<?, ?> background) {
        if (!background.getClipToPadding()) {
            return;
        }
        final int padLeft = background.getPaddingLeft();
        final int padTop = background.getPaddingTop();
        final int padRight = background.getPaddingRight();
        final int padBottom = background.getPaddingBottom();
        if ((padLeft | padTop | padRight | padBottom) == 0) {
            return;
        }
        final int bgLeft = background.getLeft();
        final int bgTop = background.getTop();
        final int bgRight = background.getRight();
        final int bgBottom = background.getBottom();
        final int clipTop = bgTop + padTop;
        final int clipBottom = bgBottom - padBottom;
        mPaddingBackdropPaint.setColor(mLastBackdropColor);
        if (padTop > 0) {
            canvas.drawRect(bgLeft, bgTop, bgRight, clipTop, mPaddingBackdropPaint);
        }
        if (padBottom > 0) {
            canvas.drawRect(bgLeft, clipBottom, bgRight, bgBottom, mPaddingBackdropPaint);
        }
        if (padLeft > 0 && clipBottom > clipTop) {
            canvas.drawRect(bgLeft, clipTop, bgLeft + padLeft, clipBottom, mPaddingBackdropPaint);
        }
        if (padRight > 0 && clipBottom > clipTop) {
            canvas.drawRect(
                    bgRight - padRight, clipTop, bgRight, clipBottom, mPaddingBackdropPaint);
        }
    }

    void onStageAttached() {
        if (!mStage.isHardwareBackgroundPlaneEnabled()) {
            return;
        }
        mSession.markAttached();
        ensureSurfaceHostAttached();
        registerPreDrawListener();
        mStage.invalidate();
    }

    void onStageDetached() {
        mSession.markTornDown();
        unregisterPreDrawListener();
        releaseNativeResources();
        detachSurfaceHost();
    }

    void onDisabled() {
        mSession.markTornDown();
        unregisterPreDrawListener();
        releaseNativeResources();
        detachSurfaceHost();
    }

    void onStageHidden() {
        releaseNativeResources();
    }

    void onPlanesChanged() {
        mContentGen++;
        mEligibility.invalidateDescendantCache();
        releaseNativeResources();
        if (mSurfaceHost == null
                && !mSession.isTornDown()
                && mStage.isHardwareBackgroundPlaneEnabled()
                && mStage.isAttachedToWindow()
                && mStage.backgroundPlaneView() != null
                && mStage.foregroundPlaneView() != null) {
            ensureSurfaceHostAttached();
        } else if (mSurfaceHost != null) {
            mStage.layoutInternalSurfaceHost();
        }
    }

    void onSurfaceHostRemovedExternally() {
        mSurfaceHost = null;
        releaseNativeResources();
    }

    void markContentDirty() {
        mContentGen++;
        mEligibility.invalidateDescendantCache();
    }

    int descendantWalkCountForTest() {
        return mEligibility.descendantWalkCount();
    }

    void fallbackToCanvas() {
        releaseNativeResources();
    }

    private void onSurfaceAvailable() {
        if (mSession.isTornDown() || !mStage.isHardwareBackgroundPlaneEnabled()) {
            return;
        }
        mContentGen++;
        mStage.invalidate();
    }

    private void onSurfaceChanged() {
        if (mSession.isTornDown() || !mStage.isHardwareBackgroundPlaneEnabled()) {
            return;
        }
        mStage.invalidate();
    }

    private void onSurfaceDestroyed() {
        releaseNativeResources();
    }

    private void ensureSurfaceHostAttached() {
        if (mSurfaceHost != null) {
            if (mSurfaceHost.getParent() == mStage) {
                mStage.cancelDeferredSurfaceHostDetach();
                return;
            }
            mStage.attachInternalSurfaceHost(mSurfaceHost);
            return;
        }
        final ParallaxSurfaceHost host = new ParallaxSurfaceHost(mStage.getContext(), this);
        mSurfaceHost = host;
        mStage.attachInternalSurfaceHost(host);
    }

    private void detachSurfaceHost() {
        final ParallaxSurfaceHost host = mSurfaceHost;
        mSurfaceHost = null;
        if (host != null) {
            host.setPunchHoleEnabled(false);
            mStage.detachInternalSurfaceHost(host);
        }
    }

    private void registerPreDrawListener() {
        if (mPreDrawRegistered) {
            if (mObservedTree != null && mObservedTree.isAlive()) {
                return;
            }
            mPreDrawRegistered = false;
            mObservedTree = null;
        }
        final ViewTreeObserver observer = mStage.getViewTreeObserver();
        if (observer != null && observer.isAlive()) {
            observer.addOnPreDrawListener(mPreDrawListener);
            mObservedTree = observer;
            mPreDrawRegistered = true;
        }
    }

    private void unregisterPreDrawListener() {
        if (!mPreDrawRegistered) {
            return;
        }
        final ViewTreeObserver observer = mObservedTree;
        mObservedTree = null;
        mPreDrawRegistered = false;
        if (observer != null && observer.isAlive()) {
            observer.removeOnPreDrawListener(mPreDrawListener);
        } else {
            final ViewTreeObserver current = mStage.getViewTreeObserver();
            if (current != null && current.isAlive()) {
                current.removeOnPreDrawListener(mPreDrawListener);
            }
        }
    }

    private boolean onPreDraw() {
        mStage.setInHardwarePreDraw(true);
        try {
            evaluateFrame();
        } finally {
            mStage.setInHardwarePreDraw(false);
        }
        return true;
    }

    private void evaluateFrame() {
        if (mSession.isTornDown() || !mStage.isHardwareBackgroundPlaneEnabled()) {
            releaseNativeResources();
            return;
        }
        mStage.syncForegroundBeforePreDraw();
        if (mSession.isTornDown() || !mStage.isHardwareBackgroundPlaneEnabled()) {
            releaseNativeResources();
            return;
        }

        final AbstractAdapterView<?, ?> background = mStage.backgroundPlaneView();
        final View foreground = mStage.foregroundPlaneView();
        if (!mEligibility.isEligible(
                mStage, background, foreground, mContentGen, mVisibleClipScratch)) {
            fallbackToCanvas();
            return;
        }

        if (mSurfaceHost == null || mSurfaceHost.getParent() != mStage) {
            ensureSurfaceHostAttached();
            releaseNativeResources();
            return;
        }
        if (!mBackend.isHostReady(mStage, mSurfaceHost)) {
            releaseNativeResources();
            return;
        }

        final int bgW = background.getWidth();
        final int bgH = background.getHeight();
        if (mSession.checkResizeSettle(bgW, bgH)) {
            mSession.handleResizeSettleFrame();
            return;
        }

        if (!HardwareSceneMatcher.computeCaptureBounds(
                background, mVisibleClipScratch, mCaptureBoundsScratch)) {
            fallbackToCanvas();
            return;
        }

        final int contentW = mCaptureBoundsScratch.width();
        final int contentH = mCaptureBoundsScratch.height();
        if (contentW <= 0
                || contentH <= 0
                || contentW > MAX_PLANE_DIMENSION_PX
                || contentH > MAX_PLANE_DIMENSION_PX
                || (long) contentW * (long) contentH > MAX_PLANE_AREA_PX) {
            fallbackToCanvas();
            return;
        }

        if (!HardwarePlaneEligibility.resolveOpaqueBackdropColor(
                background, mBackdropColorScratch)) {
            fallbackToCanvas();
            return;
        }
        final int backdropColor = mBackdropColorScratch[0];

        if (!mSession.tryAcquireGlobalSlot()) {
            fallbackToCanvas();
            return;
        }
        if (!mSession.ensureValidPlaneSurface()) {
            mEligibility.invalidateDescendantCache();
            return;
        }

        final LayoutManager<?> layout = background.sceneLayout();
        final boolean isolated = layout.resolvePassiveSceneClip(mIsoClipScratch);
        final boolean vertical = layout.isVerticalScroll();

        final HardwareBufferSession.Slot<BufferSlotBackend, HardwareSceneMatcher.CapturedScene>
                readySlot = mSession.findReadySlot();
        if (readySlot != null) {
            final HardwareSceneMatcher.CapturedScene readyScene = mSession.sceneOf(readySlot);
            if (mMatcher.evaluateSceneHit(
                    readyScene,
                    background,
                    mVisibleClipScratch,
                    backdropColor,
                    isolated,
                    mIsoClipScratch,
                    mHitScratch)) {
                if (!mSession.applyLatchTransaction(
                        readySlot,
                        mHitScratch.mPosX,
                        mHitScratch.mPosY,
                        mHitScratch.mCrop.left,
                        mHitScratch.mCrop.top,
                        mHitScratch.mCrop.right,
                        mHitScratch.mCrop.bottom)) {
                    mEligibility.invalidateDescendantCache();
                    return;
                }
                syncPaddingBackdropState(backdropColor, mVisibleClipScratch);
                if (readyScene.mContentGen != mContentGen) {
                    startRefreshRender(background, backdropColor, isolated, vertical);
                }
                return;
            }
            mSession.discardReadySlot(readySlot);
        }

        final HardwareBufferSession.Slot<BufferSlotBackend, HardwareSceneMatcher.CapturedScene>
                presentedSlot = mSession.presentedSlot();
        if (presentedSlot != null) {
            final HardwareSceneMatcher.CapturedScene presentedScene =
                    mSession.sceneOf(presentedSlot);
            if (mMatcher.evaluateSceneHit(
                    presentedScene,
                    background,
                    mVisibleClipScratch,
                    backdropColor,
                    isolated,
                    mIsoClipScratch,
                    mHitScratch)) {
                if (!mSession.applyMoveTransaction(
                        mHitScratch.mPosX,
                        mHitScratch.mPosY,
                        mHitScratch.mCrop.left,
                        mHitScratch.mCrop.top,
                        mHitScratch.mCrop.right,
                        mHitScratch.mCrop.bottom)) {
                    mEligibility.invalidateDescendantCache();
                    return;
                }
                syncPaddingBackdropState(backdropColor, mVisibleClipScratch);
                if (presentedScene.mContentGen != mContentGen) {
                    startRefreshRender(background, backdropColor, isolated, vertical);
                }
                return;
            }
        }

        final HardwareBufferSession.RenderStartResult start =
                startAsyncRender(background, backdropColor, isolated, vertical);
        if (start == HardwareBufferSession.RenderStartResult.UNSUPPORTED) {
            fallbackToCanvas();
            return;
        }
        if (start == HardwareBufferSession.RenderStartResult.BUSY) {
            mSession.markPendingRenderWaitingForSlot();
        }
        mSession.hidePlaneForCanvasFrame();
    }

    private void startRefreshRender(
            final AbstractAdapterView<?, ?> background,
            final int backdropColor,
            final boolean isolated,
            final boolean vertical) {
        final HardwareBufferSession.RenderStartResult start =
                startAsyncRender(background, backdropColor, isolated, vertical);
        if (start == HardwareBufferSession.RenderStartResult.UNSUPPORTED) {
            fallbackToCanvas();
        } else if (start == HardwareBufferSession.RenderStartResult.BUSY) {
            mSession.markPendingRenderWaitingForSlot();
        }
    }

    private HardwareBufferSession.RenderStartResult startAsyncRender(
            final AbstractAdapterView<?, ?> background,
            final int backdropColor,
            final boolean isolated,
            final boolean vertical) {
        final int contentW = mCaptureBoundsScratch.width();
        final int contentH = mCaptureBoundsScratch.height();
        final HardwareSceneMatcher.CapturedScene scene =
                HardwareSceneMatcher.captureScene(
                        background,
                        mCaptureBoundsScratch,
                        backdropColor,
                        mContentGen,
                        isolated,
                        mIsoClipScratch);
        final float offsetX = (float) -mCaptureBoundsScratch.left;
        final float offsetY = (float) -mCaptureBoundsScratch.top;
        final PassivePlaneRenderSubmitter submitter =
                new PassivePlaneRenderSubmitter(
                        background, contentW, contentH, backdropColor, offsetX, offsetY);
        return mSession.startAsyncRenderIntoIdleSlot(
                contentW, contentH, vertical, scene, submitter);
    }

    private void syncPaddingBackdropState(final int backdropColor, final Rect visibleClip) {
        final boolean changed =
                mHasAppliedClip
                        && (mLastBackdropColor != backdropColor
                                || mLastAppliedClipLeft != visibleClip.left
                                || mLastAppliedClipTop != visibleClip.top
                                || mLastAppliedClipRight != visibleClip.right
                                || mLastAppliedClipBottom != visibleClip.bottom);
        mLastBackdropColor = backdropColor;
        mHasAppliedClip = true;
        mLastAppliedClipLeft = visibleClip.left;
        mLastAppliedClipTop = visibleClip.top;
        mLastAppliedClipRight = visibleClip.right;
        mLastAppliedClipBottom = visibleClip.bottom;
        if (changed) {
            mStage.invalidate();
        }
    }

    private void releaseNativeResources() {
        mEligibility.invalidateDescendantCache();
        mHasAppliedClip = false;
        mSession.releaseNativeResources();
    }

    @Override
    public boolean isBufferSupported(final int width, final int height) {
        return mBackend.isBufferSupported(width, height);
    }

    @Override
    public HardwareBufferSession.SurfaceHandle createPlaneSurface() {
        return mBackend.createPlaneSurface(mSurfaceHost);
    }

    @Override
    public BufferSlotBackend createBuffer(final int width, final int height) {
        return mBackend.createBufferSlot(width, height);
    }

    @Override
    public void closeBuffer(final BufferSlotBackend buffer) {
        buffer.close();
    }

    @Override
    public HardwareBufferSession.TransactionHandle<BufferSlotBackend> createTransaction() {
        final FrameTransaction tx = mBackend.createTransaction();
        return tx != null ? new TransactionHandleBridge(tx) : null;
    }

    @Override
    public boolean applyTransactionOnDraw(
            final HardwareBufferSession.TransactionHandle<BufferSlotBackend> transaction) {
        return mBackend.applyTransactionOnDraw(
                mStage, ((TransactionHandleBridge) transaction).mDelegate);
    }

    @Override
    public void executeOnMainThread(final Runnable action) {
        mBackend.executeOnMainThread(action);
    }

    @Override
    public void onActiveChanged(final boolean active) {
        if (mSurfaceHost != null) {
            mSurfaceHost.setPunchHoleEnabled(active);
        }
    }

    @Override
    public void onInvalidateRequested() {
        mStage.invalidate();
    }

    @Override
    public void onPostInvalidateOnAnimationRequested() {
        mStage.postInvalidateOnAnimation();
    }

    @Override
    public void onRenderFailedOnMainThread() {
        mContentGen++;
        mEligibility.invalidateDescendantCache();
        mStage.invalidate();
    }

    /**
     * Opt-in internal {@link SurfaceView} host anchoring the hardware parallax plane at {@code z =
     * -2} behind the app window without allocating any {@code BLASTBufferQueue} buffers.
     */
    static final class ParallaxSurfaceHost extends SurfaceView implements SurfaceHolder.Callback {
        private final HardwareParallaxPlane mOwner;
        private boolean mPunchHoleEnabled;
        private boolean mSurfaceAvailable;
        private boolean mTransparentRegionRequested;
        private int mInvalidationCount;

        ParallaxSurfaceHost(final Context context) {
            this(context, null);
        }

        ParallaxSurfaceHost(final Context context, final HardwareParallaxPlane owner) {
            super(context);
            mOwner = owner;
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            final SurfaceHolder holder = getHolder();
            holder.setFormat(PixelFormat.TRANSLUCENT);
            holder.addCallback(this);
        }

        void setPunchHoleEnabled(final boolean enabled) {
            if (mPunchHoleEnabled == enabled) {
                return;
            }
            mPunchHoleEnabled = enabled;
            if (enabled && !mTransparentRegionRequested) {
                final ViewParent parent = getParent();
                if (parent != null) {
                    mTransparentRegionRequested = true;
                    parent.requestTransparentRegion(this);
                }
            }
            invalidate();
        }

        boolean isPunchHoleEnabled() {
            return mPunchHoleEnabled;
        }

        boolean isSurfaceAvailable() {
            return mSurfaceAvailable;
        }

        int invalidationCountForTest() {
            return mInvalidationCount;
        }

        @Override
        public void invalidate() {
            mInvalidationCount++;
            super.invalidate();
        }

        @Override
        protected void onDetachedFromWindow() {
            mTransparentRegionRequested = false;
            super.onDetachedFromWindow();
        }

        @Override
        public void draw(final Canvas canvas) {
            if (!mPunchHoleEnabled || !canvas.isHardwareAccelerated()) {
                return;
            }
            super.draw(canvas);
        }

        @Override
        protected void dispatchDraw(final Canvas canvas) {
            if (!mPunchHoleEnabled || !canvas.isHardwareAccelerated()) {
                return;
            }
            super.dispatchDraw(canvas);
        }

        @Override
        public boolean gatherTransparentRegion(final Region region) {
            if (!mPunchHoleEnabled) {
                return true;
            }
            return super.gatherTransparentRegion(region);
        }

        @Override
        public boolean dispatchTouchEvent(final MotionEvent event) {
            return false;
        }

        @Override
        public void surfaceCreated(final SurfaceHolder holder) {
            mSurfaceAvailable = true;
            if (mOwner != null) {
                mOwner.onSurfaceAvailable();
            }
        }

        @Override
        public void surfaceChanged(
                final SurfaceHolder holder, final int format, final int width, final int height) {
            mSurfaceAvailable = true;
            if (mOwner != null) {
                mOwner.onSurfaceChanged();
            }
        }

        @Override
        public void surfaceDestroyed(final SurfaceHolder holder) {
            mSurfaceAvailable = false;
            mTransparentRegionRequested = false;
            setPunchHoleEnabled(false);
            if (mOwner != null) {
                mOwner.onSurfaceDestroyed();
            }
        }
    }

    private static final class PreDrawCallback implements ViewTreeObserver.OnPreDrawListener {
        private final HardwareParallaxPlane mPlane;

        PreDrawCallback(final HardwareParallaxPlane plane) {
            mPlane = plane;
        }

        @Override
        public boolean onPreDraw() {
            return mPlane.onPreDraw();
        }
    }

    private static final class PassivePlaneRenderSubmitter
            implements HardwareBufferSession.RenderSubmitter<BufferSlotBackend>,
                    CanvasDrawer,
                    RenderCallback {
        private final AbstractAdapterView<?, ?> mBackground;
        private final int mContentW;
        private final int mContentH;
        private final int mBackdropColor;
        private final float mOffsetX;
        private final float mOffsetY;
        private HardwareBufferSession.RenderListener mListener;

        PassivePlaneRenderSubmitter(
                final AbstractAdapterView<?, ?> background,
                final int contentW,
                final int contentH,
                final int backdropColor,
                final float offsetX,
                final float offsetY) {
            mBackground = background;
            mContentW = contentW;
            mContentH = contentH;
            mBackdropColor = backdropColor;
            mOffsetX = offsetX;
            mOffsetY = offsetY;
        }

        @Override
        public boolean submit(
                final BufferSlotBackend buffer,
                final HardwareBufferSession.RenderListener listener) {
            mListener = listener;
            return buffer.recordAndDraw(mContentW, mContentH, mBackdropColor, this, this);
        }

        @Override
        public void draw(final Canvas canvas) {
            mBackground.drawPassivePlaneToCanvas(canvas, mOffsetX, mOffsetY);
        }

        @Override
        public void onRendered(final boolean success, final FenceHandle acquireFence) {
            mListener.onRendered(success, acquireFence);
        }
    }

    private static final class ReleaseCallbackBridge implements ReleaseCallback {
        private final HardwareBufferSession.ReleaseListener mListener;

        ReleaseCallbackBridge(final HardwareBufferSession.ReleaseListener listener) {
            mListener = listener;
        }

        @Override
        public void onRelease(final FenceHandle releaseFence) {
            mListener.onRelease(releaseFence);
        }
    }

    private static final class TransactionHandleBridge
            implements HardwareBufferSession.TransactionHandle<BufferSlotBackend> {
        final FrameTransaction mDelegate;
        private final Rect mCropScratch = new Rect();

        TransactionHandleBridge(final FrameTransaction delegate) {
            mDelegate = delegate;
        }

        @Override
        public void setBuffer(
                final HardwareBufferSession.SurfaceHandle surface,
                final BufferSlotBackend buffer,
                final HardwareBufferSession.Fence acquireFence,
                final HardwareBufferSession.ReleaseListener releaseListener) {
            final FenceHandle nativeFence =
                    acquireFence instanceof FenceHandle ? (FenceHandle) acquireFence : null;
            final ReleaseCallback releaseCallback =
                    releaseListener != null ? new ReleaseCallbackBridge(releaseListener) : null;
            mDelegate.setBuffer((PlaneSurface) surface, buffer, nativeFence, releaseCallback);
        }

        @Override
        public void clearBuffer(final HardwareBufferSession.SurfaceHandle surface) {
            mDelegate.clearBuffer((PlaneSurface) surface);
        }

        @Override
        public void setPosition(
                final HardwareBufferSession.SurfaceHandle surface, final float x, final float y) {
            mDelegate.setPosition((PlaneSurface) surface, x, y);
        }

        @Override
        public void setCrop(
                final HardwareBufferSession.SurfaceHandle surface,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mCropScratch.set(left, top, right, bottom);
            mDelegate.setCrop((PlaneSurface) surface, mCropScratch);
        }

        @Override
        public void setVisibility(
                final HardwareBufferSession.SurfaceHandle surface, final boolean visible) {
            mDelegate.setVisibility((PlaneSurface) surface, visible);
        }

        @Override
        public void setOpaque(
                final HardwareBufferSession.SurfaceHandle surface, final boolean opaque) {
            mDelegate.setOpaque((PlaneSurface) surface, opaque);
        }

        @Override
        public void setDataSpaceSrgb(final HardwareBufferSession.SurfaceHandle surface) {
            mDelegate.setDataSpaceSrgb((PlaneSurface) surface);
        }

        @Override
        public void reparentNull(final HardwareBufferSession.SurfaceHandle surface) {
            mDelegate.reparentNull((PlaneSurface) surface);
        }

        @Override
        public void apply() {
            mDelegate.apply();
        }

        @Override
        public void close() {
            mDelegate.close();
        }
    }
}
