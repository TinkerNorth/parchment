// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorSpace;
import android.graphics.HardwareBufferRenderer;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.Region;
import android.graphics.RenderNode;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.hardware.DataSpace;
import android.hardware.HardwareBuffer;
import android.hardware.SyncFence;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.AttachedSurfaceControl;
import android.view.MotionEvent;
import android.view.SurfaceControl;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.ProgressBar;
import androidx.annotation.RequiresApi;
import java.time.Duration;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Opt-in API 34+ Hardware Composer (HWC) DPU background parallax engine backed by {@code
 * SurfaceControl} and {@code HardwareBufferRenderer}.
 *
 * <p>All API 23/26/29/34 platform symbols are bytecode-isolated inside {@code @RequiresApi} static
 * helper classes so earlier Android releases never verify them.
 */
final class HardwareParallaxPlane {

    static final int MAX_ACTIVE_PLANES = 2;
    static final int MAX_PLANE_DIMENSION_PX = 4096;
    static final long MAX_PLANE_AREA_PX = 4096L * 2048L;
    static final int SCROLL_BUCKET_PX = 256;

    private static final AtomicInteger sActivePlaneCount = new AtomicInteger(0);

    interface CanvasDrawer {
        void draw(Canvas canvas);
    }

    interface FenceHandle {
        boolean awaitZero();

        void close();
    }

    interface ReleaseCallback {
        void onRelease(FenceHandle releaseFence);
    }

    interface RenderCallback {
        void onRendered(boolean success, FenceHandle acquireFence);
    }

    interface PlaneSurface {
        boolean isValid();

        void release();
    }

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
        return new Api34Backend(context);
    }

    static int activePlaneCountForTest() {
        return sActivePlaneCount.get();
    }

    private enum SlotState {
        FREE,
        RENDERING,
        READY,
        PRESENTED
    }

    private enum RenderStartResult {
        STARTED,
        BUSY,
        UNSUPPORTED
    }

    private final ParallaxStage mStage;
    private final Backend mBackend;
    private final ViewTreeObserver.OnPreDrawListener mPreDrawListener = this::onPreDraw;
    private final BufferSlot[] mSlots = new BufferSlot[2];
    private final int[] mBackdropColorScratch = new int[1];
    private final Rect mCaptureBoundsScratch = new Rect();
    private final Rect mIsoClipScratch = new Rect();
    private final HitResult mHitScratch = new HitResult();

    private ParallaxSurfaceHost mSurfaceHost;
    private ViewTreeObserver mObservedTree;
    private boolean mPreDrawRegistered;
    private PlaneSurface mPlaneSurface;
    private FrameTransaction mFrameTransaction;
    private BufferSlot mPresentedSlot;
    private long mNextRenderGen;
    private long mNextPresentGen;
    private boolean mHoldsGlobalSlot;
    private boolean mActive;
    private boolean mSurfaceVisible;
    private boolean mSurfaceConfigured;
    private long mContentGen = 1L;
    private boolean mPendingRenderWaitingForSlot;
    private boolean mTornDown;
    private boolean mHasLastMove;
    private float mLastMovePosX;
    private float mLastMovePosY;
    private int mLastMoveCropLeft;
    private int mLastMoveCropTop;
    private int mLastMoveCropRight;
    private int mLastMoveCropBottom;
    private AbstractAdapterView<?, ?> mDescendantCacheBackground;
    private long mDescendantCacheContentGen;
    private int mDescendantCacheBindingGen;
    private int mDescendantCacheChildCount;
    private View[] mDescendantCacheChildren;
    private int[] mDescendantCacheSubtreeChildCounts;
    private boolean mDescendantCacheValid;
    private boolean mDescendantCacheEligible;
    private int mDescendantWalkCount;
    private int[] mHitMatchedEpoch;
    private int mHitEpoch;

    HardwareParallaxPlane(final ParallaxStage stage, final Backend backend) {
        mStage = Objects.requireNonNull(stage, "stage");
        mBackend = Objects.requireNonNull(backend, "backend");
    }

    boolean isActive() {
        return mActive;
    }

    boolean shouldSkipCanvasBackgroundDraw() {
        return mActive && mSurfaceHost != null && mSurfaceHost.isPunchHoleEnabled();
    }

    ParallaxSurfaceHost surfaceHost() {
        return mSurfaceHost;
    }

    void onStageAttached() {
        if (!mStage.isHardwareBackgroundPlaneEnabled()) {
            return;
        }
        mTornDown = false;
        ensureSurfaceHostAttached();
        registerPreDrawListener();
        mStage.invalidate();
    }

    void onStageDetached() {
        mTornDown = true;
        unregisterPreDrawListener();
        releaseNativeResources();
        detachSurfaceHost();
    }

    void onDisabled() {
        mTornDown = true;
        unregisterPreDrawListener();
        releaseNativeResources();
        detachSurfaceHost();
    }

    void onStageHidden() {
        releaseNativeResources();
    }

    void onPlanesChanged() {
        mContentGen++;
        invalidateDescendantCache();
        releaseNativeResources();
        if (mSurfaceHost == null
                && !mTornDown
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
        invalidateDescendantCache();
    }

    int descendantWalkCountForTest() {
        return mDescendantWalkCount;
    }

    private void invalidateDescendantCache() {
        mDescendantCacheValid = false;
        mDescendantCacheBackground = null;
        if (mDescendantCacheChildren != null && mDescendantCacheChildCount > 0) {
            Arrays.fill(mDescendantCacheChildren, 0, mDescendantCacheChildCount, null);
        }
        mDescendantCacheChildCount = 0;
    }

    void fallbackToCanvas() {
        releaseNativeResources();
    }

    private void onSurfaceAvailable() {
        if (mTornDown || !mStage.isHardwareBackgroundPlaneEnabled()) {
            return;
        }
        mContentGen++;
        mStage.invalidate();
    }

    private void onSurfaceChanged() {
        if (mTornDown || !mStage.isHardwareBackgroundPlaneEnabled()) {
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
        if (mTornDown || !mStage.isHardwareBackgroundPlaneEnabled()) {
            releaseNativeResources();
            return;
        }
        mStage.syncForegroundBeforePreDraw();
        if (mTornDown || !mStage.isHardwareBackgroundPlaneEnabled()) {
            releaseNativeResources();
            return;
        }

        final AbstractAdapterView<?, ?> background = mStage.backgroundPlaneView();
        final View foreground = mStage.foregroundPlaneView();
        if (!isStructurallyAndDynamicallyEligible(background, foreground)) {
            fallbackToCanvas();
            return;
        }

        final int bgW = background.getWidth();
        final int bgH = background.getHeight();
        if (!computeCaptureBounds(background, bgW, bgH, mCaptureBoundsScratch)) {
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

        if (!resolveOpaqueBackdropColor(background, mBackdropColorScratch)) {
            fallbackToCanvas();
            return;
        }
        final int backdropColor = mBackdropColorScratch[0];

        if (mSurfaceHost == null || mSurfaceHost.getParent() != mStage) {
            ensureSurfaceHostAttached();
            releaseNativeResources();
            return;
        }
        if (!mBackend.isHostReady(mStage, mSurfaceHost)) {
            releaseNativeResources();
            return;
        }

        if (!tryAcquireGlobalSlot()) {
            fallbackToCanvas();
            return;
        }

        if (mPlaneSurface != null && !mPlaneSurface.isValid()) {
            releasePlaneSurfaceOnly();
        }
        if (mPlaneSurface == null) {
            mPlaneSurface = mBackend.createPlaneSurface(mSurfaceHost);
            if (mPlaneSurface == null || !mPlaneSurface.isValid()) {
                fallbackToCanvas();
                return;
            }
            mSurfaceConfigured = false;
            mSurfaceVisible = false;
        }

        final LayoutManager<?> layout = background.sceneLayout();
        final boolean isolated = layout.resolvePassiveSceneClip(mIsoClipScratch);
        final boolean vertical = layout.isVerticalScroll();

        final BufferSlot readySlot = findSlotInState(SlotState.READY);
        if (readySlot != null) {
            if (evaluateSceneHit(
                    readySlot.mScene,
                    background,
                    bgW,
                    bgH,
                    backdropColor,
                    isolated,
                    mIsoClipScratch,
                    mHitScratch)) {
                if (!applyLatchTransaction(
                        readySlot, mHitScratch.mPosX, mHitScratch.mPosY, mHitScratch.mCrop)) {
                    return;
                }
                if (readySlot.mScene.mContentGen != mContentGen) {
                    final RenderStartResult start =
                            startAsyncRenderIntoIdleSlot(
                                    background,
                                    mCaptureBoundsScratch,
                                    backdropColor,
                                    isolated,
                                    mIsoClipScratch,
                                    vertical);
                    if (start == RenderStartResult.UNSUPPORTED) {
                        fallbackToCanvas();
                    } else if (start == RenderStartResult.BUSY) {
                        mPendingRenderWaitingForSlot = true;
                        mStage.postInvalidateOnAnimation();
                    }
                }
                return;
            }
            readySlot.closeAcquireFence();
            readySlot.mState = SlotState.FREE;
            readySlot.mScene = null;
        }

        if (mPresentedSlot != null
                && evaluateSceneHit(
                        mPresentedSlot.mScene,
                        background,
                        bgW,
                        bgH,
                        backdropColor,
                        isolated,
                        mIsoClipScratch,
                        mHitScratch)) {
            if (!applyMoveTransaction(mHitScratch.mPosX, mHitScratch.mPosY, mHitScratch.mCrop)) {
                return;
            }
            if (mPresentedSlot.mScene.mContentGen != mContentGen) {
                final RenderStartResult start =
                        startAsyncRenderIntoIdleSlot(
                                background,
                                mCaptureBoundsScratch,
                                backdropColor,
                                isolated,
                                mIsoClipScratch,
                                vertical);
                if (start == RenderStartResult.UNSUPPORTED) {
                    fallbackToCanvas();
                } else if (start == RenderStartResult.BUSY) {
                    mPendingRenderWaitingForSlot = true;
                    mStage.postInvalidateOnAnimation();
                }
            }
            return;
        }

        final RenderStartResult start =
                startAsyncRenderIntoIdleSlot(
                        background,
                        mCaptureBoundsScratch,
                        backdropColor,
                        isolated,
                        mIsoClipScratch,
                        vertical);
        if (start == RenderStartResult.UNSUPPORTED) {
            fallbackToCanvas();
            return;
        }
        if (start == RenderStartResult.BUSY) {
            mPendingRenderWaitingForSlot = true;
            mStage.postInvalidateOnAnimation();
        }
        hidePlaneForCanvasFrame();
    }

    private boolean isStructurallyAndDynamicallyEligible(
            final AbstractAdapterView<?, ?> background, final View foreground) {
        if (!mStage.isAttachedToWindow()
                || mStage.getWindowVisibility() != View.VISIBLE
                || !mStage.isShown()) {
            return false;
        }
        if (background == null
                || foreground == null
                || background.getVisibility() != View.VISIBLE
                || foreground.getVisibility() != View.VISIBLE
                || !background.isShown()
                || !foreground.isShown()) {
            return false;
        }
        if (background.getChildCount() == 0
                || background.getWidth() <= 0
                || background.getHeight() <= 0) {
            return false;
        }
        if (!mStage.isHardwareAccelerated() || !background.isHardwareAccelerated()) {
            return false;
        }
        if (!mStage.isMotionEnabledForHardwarePlane()) {
            return false;
        }
        if (ItemMotionPose.isAnimatorGloballyDisabled()) {
            return false;
        }
        if (background.currentThermalTier() == ThermalGovernor.Tier.SEVERE) {
            return false;
        }
        if (foreground instanceof AbstractAdapterView
                && ((AbstractAdapterView<?, ?>) foreground).currentThermalTier()
                        == ThermalGovernor.Tier.SEVERE) {
            return false;
        }
        if (background.getScrollX() != 0
                || background.getScrollY() != 0
                || !background.getClipChildren()
                || background.isVerticalFadingEdgeEnabled()
                || background.isHorizontalFadingEdgeEnabled()
                || (!background.isScrollbarFadingEnabled()
                        && (background.isVerticalScrollBarEnabled()
                                || background.isHorizontalScrollBarEnabled()))
                || background.sceneLayout().getPinnedHeading() != null
                || background.sceneLayout().hasVisibleSectionDecorations()) {
            return false;
        }
        if (background.getClipToPadding()
                && (background.getPaddingLeft() != 0
                        || background.getPaddingTop() != 0
                        || background.getPaddingRight() != 0
                        || background.getPaddingBottom() != 0)) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && Api23ViewProperties.hasForegroundDrawable(background)) {
            return false;
        }
        if (background.getElevation() != 0f) {
            return false;
        }
        if (!hasIdentityVisualState(background, true) || !hasIdentityVisualState(mStage, true)) {
            return false;
        }
        ViewParent parent = mStage.getParent();
        while (parent instanceof View) {
            final View ancestor = (View) parent;
            final ViewParent nextParent = ancestor.getParent();
            // DecorView (the root View under ViewRootImpl) sets clipToOutline=true by default on
            // API 34+ for system window bounds; only non-root View ancestors clip sub-surfaces.
            final boolean isWindowRoot = !(nextParent instanceof View);
            if (!hasIdentityVisualState(ancestor, !isWindowRoot)) {
                return false;
            }
            parent = nextParent;
        }
        return areBackgroundDescendantsEligible(background);
    }

    private static boolean hasIdentityVisualState(
            final View view, final boolean checkClipToOutline) {
        if (view.getAlpha() != 1f
                || view.getTranslationX() != 0f
                || view.getTranslationY() != 0f
                || view.getTranslationZ() != 0f
                || view.getScaleX() != 1f
                || view.getScaleY() != 1f
                || view.getRotation() != 0f
                || view.getRotationX() != 0f
                || view.getRotationY() != 0f
                || (checkClipToOutline && view.getClipToOutline())
                || view.getClipBounds() != null
                || view.getAnimation() != null
                || BlurEffects.hasAppliedEffect(view)
                || view.getLayerType() != View.LAYER_TYPE_NONE) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                && !Api29ViewProperties.hasIdentityVisualState(view)) {
            return false;
        }
        return true;
    }

    private boolean areBackgroundDescendantsEligible(final AbstractAdapterView<?, ?> background) {
        final int count = background.getChildCount();
        final int bindingGen = background.sceneLayout().bindingGeneration();
        final View[] cached = mDescendantCacheChildren;
        final int[] cachedSubtreeCounts = mDescendantCacheSubtreeChildCounts;
        boolean cacheHit =
                mDescendantCacheValid
                        && mDescendantCacheEligible
                        && mDescendantCacheBackground == background
                        && mDescendantCacheContentGen == mContentGen
                        && mDescendantCacheBindingGen == bindingGen
                        && mDescendantCacheChildCount == count
                        && cached != null
                        && cached.length >= count
                        && cachedSubtreeCounts != null
                        && cachedSubtreeCounts.length >= count;
        for (int i = 0; i < count; i++) {
            final View child = background.getChildAt(i);
            if (child == null) {
                if (cacheHit && cached != null && cached[i] != null) {
                    cacheHit = false;
                }
                continue;
            }
            if (child.getVisibility() == View.VISIBLE) {
                if (child.getElevation() != 0f || !hasIdentityVisualState(child, true)) {
                    return false;
                }
            }
            if (!isDirectViewEligible(child)) {
                return false;
            }
            if (cacheHit && cached != null && cachedSubtreeCounts != null) {
                final int subCount =
                        child instanceof ViewGroup ? ((ViewGroup) child).getChildCount() : 0;
                if (cached[i] != child || cachedSubtreeCounts[i] != subCount) {
                    cacheHit = false;
                }
            }
        }
        if (cacheHit) {
            return true;
        }
        mDescendantWalkCount++;
        if (mDescendantCacheChildren == null || mDescendantCacheChildren.length < count) {
            mDescendantCacheChildren = new View[count];
            mDescendantCacheSubtreeChildCounts = new int[count];
        } else if (mDescendantCacheChildCount > count) {
            Arrays.fill(mDescendantCacheChildren, count, mDescendantCacheChildCount, null);
        }
        boolean eligible = true;
        for (int i = 0; i < count; i++) {
            final View child = background.getChildAt(i);
            mDescendantCacheChildren[i] = child;
            if (child instanceof ViewGroup) {
                final ViewGroup group = (ViewGroup) child;
                mDescendantCacheSubtreeChildCounts[i] = group.getChildCount();
                if (eligible && !areNestedDescendantsEligible(group)) {
                    eligible = false;
                }
            } else {
                mDescendantCacheSubtreeChildCounts[i] = 0;
            }
        }
        mDescendantCacheBackground = background;
        mDescendantCacheContentGen = mContentGen;
        mDescendantCacheBindingGen = bindingGen;
        mDescendantCacheChildCount = count;
        mDescendantCacheEligible = eligible;
        mDescendantCacheValid = true;
        return eligible;
    }

    private static boolean isDirectViewEligible(final View view) {
        return !(view instanceof SurfaceView
                || view instanceof TextureView
                || view instanceof WebView
                || view instanceof CarouselWindow
                || view instanceof EditText
                || view instanceof ProgressBar
                || view.getLayerType() == View.LAYER_TYPE_SOFTWARE
                || view.getAnimation() != null
                || view.getElevation() != 0f
                || view.getTranslationZ() != 0f
                || BlurEffects.hasAppliedEffect(view)
                || view.hasTransientState());
    }

    private static boolean areNestedDescendantsEligible(final ViewGroup group) {
        final int count = group.getChildCount();
        for (int i = 0; i < count; i++) {
            final View child = group.getChildAt(i);
            if (child != null && !isDescendantSubtreeEligible(child)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isDescendantSubtreeEligible(final View view) {
        if (!isDirectViewEligible(view)) {
            return false;
        }
        if (view instanceof ViewGroup) {
            return areNestedDescendantsEligible((ViewGroup) view);
        }
        return true;
    }

    static boolean resolveOpaqueBackdropColor(final View background, final int[] outColor) {
        View current = background;
        while (current != null) {
            final Drawable drawable = current.getBackground();
            if (drawable != null) {
                if (!(drawable instanceof ColorDrawable)) {
                    return false;
                }
                final ColorDrawable colorDrawable = (ColorDrawable) drawable;
                final int color = colorDrawable.getColor();
                if (Color.alpha(color) != 255
                        || colorDrawable.getAlpha() != 255
                        || colorDrawable.getColorFilter() != null) {
                    return false;
                }
                outColor[0] = color;
                return true;
            }
            final ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private static boolean computeCaptureBounds(
            final AbstractAdapterView<?, ?> background,
            final int bgW,
            final int bgH,
            final Rect out) {
        int capLeft = 0;
        int capTop = 0;
        int capRight = bgW;
        int capBottom = bgH;
        boolean hasVisibleIntersecting = false;
        final int count = background.getChildCount();
        for (int i = 0; i < count; i++) {
            final View child = background.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            final int left = child.getLeft();
            final int top = child.getTop();
            final int right = child.getRight();
            final int bottom = child.getBottom();
            if (left < capLeft) capLeft = left;
            if (top < capTop) capTop = top;
            if (right > capRight) capRight = right;
            if (bottom > capBottom) capBottom = bottom;
            if (right > 0 && left < bgW && bottom > 0 && top < bgH) {
                hasVisibleIntersecting = true;
            }
        }
        out.set(capLeft, capTop, capRight, capBottom);
        return hasVisibleIntersecting;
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

    private boolean evaluateSceneHit(
            final CapturedScene scene,
            final AbstractAdapterView<?, ?> background,
            final int bgW,
            final int bgH,
            final int backdropColor,
            final boolean isolated,
            final Rect currentIsoClip,
            final HitResult out) {
        if (scene == null || scene.mBackdropColor != backdropColor || scene.mIsolated != isolated) {
            return false;
        }
        final LayoutManager<?> layout = background.sceneLayout();
        final boolean vertical = layout.isVerticalScroll();
        final float renderOffset = background.subpixelOffset();
        final float subpixelX = vertical ? 0f : renderOffset;
        final float subpixelY = vertical ? renderOffset : 0f;

        if (mHitMatchedEpoch == null || mHitMatchedEpoch.length < scene.mChildCount) {
            mHitMatchedEpoch = new int[scene.mChildCount];
        }
        int epoch = ++mHitEpoch;
        if (epoch == 0) {
            Arrays.fill(mHitMatchedEpoch, 0);
            epoch = ++mHitEpoch;
        }

        final int childCount = background.getChildCount();
        boolean hasVisibleIntersecting = false;
        int intDx = 0;
        int intDy = 0;
        int searchHint = 0;
        for (int i = 0; i < childCount; i++) {
            final View child = background.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            final int left = child.getLeft();
            final int top = child.getTop();
            final int right = child.getRight();
            final int bottom = child.getBottom();
            final boolean intersectsInteger = right > 0 && left < bgW && bottom > 0 && top < bgH;
            final boolean intersectsSubpixel =
                    (float) right + subpixelX > 0f
                            && (float) left + subpixelX < (float) bgW
                            && (float) bottom + subpixelY > 0f
                            && (float) top + subpixelY < (float) bgH;
            if (!intersectsInteger && !intersectsSubpixel) {
                continue;
            }
            final int idx = scene.indexOfChild(child, searchHint);
            if (idx < 0) {
                return false;
            }
            searchHint = idx + 1;
            if (child.getWidth() != scene.mWidths[idx]
                    || child.getHeight() != scene.mHeights[idx]
                    || background.boundPositionForChild(child) != scene.mAdapterPositions[idx]
                    || background.bindGenerationForChild(child) != scene.mBindGenerations[idx]) {
                return false;
            }
            final int childDx = left - scene.mLefts[idx];
            final int childDy = top - scene.mTops[idx];
            if (!hasVisibleIntersecting) {
                intDx = childDx;
                intDy = childDy;
                hasVisibleIntersecting = true;
            } else if (childDx != intDx || childDy != intDy) {
                return false;
            }
            mHitMatchedEpoch[idx] = epoch;
        }
        if (!hasVisibleIntersecting) {
            return false;
        }
        final float dx = (float) intDx + subpixelX;
        final float dy = (float) intDy + subpixelY;
        for (int k = 0; k < scene.mChildCount; k++) {
            if (mHitMatchedEpoch[k] == epoch) {
                continue;
            }
            final float shiftedLeft = (float) scene.mLefts[k] + dx;
            final float shiftedTop = (float) scene.mTops[k] + dy;
            final float shiftedRight = shiftedLeft + (float) scene.mWidths[k];
            final float shiftedBottom = shiftedTop + (float) scene.mHeights[k];
            final boolean wouldBeVisible =
                    shiftedRight > 0f
                            && shiftedLeft < (float) bgW
                            && shiftedBottom > 0f
                            && shiftedTop < (float) bgH;
            if (!wouldBeVisible) {
                continue;
            }
            final View capturedChild = scene.mChildren[k];
            if (capturedChild.getParent() != background
                    || capturedChild.getVisibility() != View.VISIBLE
                    || capturedChild.getWidth() != scene.mWidths[k]
                    || capturedChild.getHeight() != scene.mHeights[k]
                    || capturedChild.getLeft() - scene.mLefts[k] != intDx
                    || capturedChild.getTop() - scene.mTops[k] != intDy
                    || background.boundPositionForChild(capturedChild) != scene.mAdapterPositions[k]
                    || background.bindGenerationForChild(capturedChild)
                            != scene.mBindGenerations[k]) {
                return false;
            }
        }
        if (isolated) {
            if (currentIsoClip.left != scene.mIsoClipLeft + intDx
                    || currentIsoClip.top != scene.mIsoClipTop + intDy
                    || currentIsoClip.right != scene.mIsoClipRight + intDx
                    || currentIsoClip.bottom != scene.mIsoClipBottom + intDy) {
                return false;
            }
        }
        final float posX = (float) scene.mCapLeft + dx;
        final float posY = (float) scene.mCapTop + dy;
        if (posX > 0f
                || posY > 0f
                || posX + (float) scene.mContentW < (float) bgW
                || posY + (float) scene.mContentH < (float) bgH) {
            return false;
        }
        out.mPosX = posX == 0f ? 0f : posX;
        out.mPosY = posY == 0f ? 0f : posY;
        final int cropLeft = clampInt((int) Math.floor(-posX), 0, scene.mContentW);
        final int cropTop = clampInt((int) Math.floor(-posY), 0, scene.mContentH);
        final int cropRight =
                clampInt((int) Math.ceil((float) bgW - posX), cropLeft, scene.mContentW);
        final int cropBottom =
                clampInt((int) Math.ceil((float) bgH - posY), cropTop, scene.mContentH);
        out.mCrop.set(cropLeft, cropTop, cropRight, cropBottom);
        return true;
    }

    private static CapturedScene captureScene(
            final AbstractAdapterView<?, ?> background,
            final Rect captureBounds,
            final int backdropColor,
            final long contentGen,
            final boolean isolated,
            final Rect isoClip) {
        final int count = background.getChildCount();
        int visibleCount = 0;
        for (int i = 0; i < count; i++) {
            final View child = background.getChildAt(i);
            if (child != null && child.getVisibility() == View.VISIBLE) {
                visibleCount++;
            }
        }
        final View[] children = new View[visibleCount];
        final int[] lefts = new int[visibleCount];
        final int[] tops = new int[visibleCount];
        final int[] widths = new int[visibleCount];
        final int[] heights = new int[visibleCount];
        final int[] adapterPositions = new int[visibleCount];
        final long[] bindGenerations = new long[visibleCount];
        int write = 0;
        for (int i = 0; i < count; i++) {
            final View child = background.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            children[write] = child;
            lefts[write] = child.getLeft();
            tops[write] = child.getTop();
            widths[write] = child.getWidth();
            heights[write] = child.getHeight();
            adapterPositions[write] = background.boundPositionForChild(child);
            bindGenerations[write] = background.bindGenerationForChild(child);
            write++;
        }
        return new CapturedScene(
                captureBounds.left,
                captureBounds.top,
                captureBounds.width(),
                captureBounds.height(),
                backdropColor,
                contentGen,
                isolated,
                isolated ? isoClip.left : 0,
                isolated ? isoClip.top : 0,
                isolated ? isoClip.right : 0,
                isolated ? isoClip.bottom : 0,
                children,
                lefts,
                tops,
                widths,
                heights,
                adapterPositions,
                bindGenerations,
                write);
    }

    private RenderStartResult startAsyncRenderIntoIdleSlot(
            final AbstractAdapterView<?, ?> background,
            final Rect captureBounds,
            final int backdropColor,
            final boolean isolated,
            final Rect isoClip,
            final boolean vertical) {
        if (findSlotInState(SlotState.RENDERING) != null) {
            return RenderStartResult.BUSY;
        }
        final int contentW = captureBounds.width();
        final int contentH = captureBounds.height();
        final int allocW = vertical ? contentW : computeBucketedExtent(contentW, contentH);
        final int allocH = vertical ? computeBucketedExtent(contentH, contentW) : contentH;

        int chosenIndex = -1;
        for (int i = 0; i < mSlots.length; i++) {
            final BufferSlot candidate = mSlots[i];
            if (candidate == null) {
                chosenIndex = i;
                break;
            }
            if (candidate == mPresentedSlot || candidate.mState == SlotState.PRESENTED) {
                continue;
            }
            if (candidate.mState == SlotState.READY) {
                candidate.closeAcquireFence();
                candidate.mState = SlotState.FREE;
                candidate.mScene = null;
            }
            if (candidate.mState == SlotState.FREE) {
                if (!tryClearSignaledReleaseFence(candidate)) {
                    continue;
                }
                chosenIndex = i;
                break;
            }
        }
        if (chosenIndex < 0) {
            return RenderStartResult.BUSY;
        }

        BufferSlot slot = mSlots[chosenIndex];
        final boolean needsAlloc =
                slot == null
                        || slot.mBackend == null
                        || slot.mAllocW < contentW
                        || slot.mAllocH < contentH
                        || (vertical
                                ? (slot.mAllocW != contentW
                                        || (slot.mAllocH > allocH && slot.mAllocH > contentH * 2))
                                : (slot.mAllocH != contentH
                                        || (slot.mAllocW > allocW && slot.mAllocW > contentW * 2)));
        if (needsAlloc) {
            if (slot != null) {
                retireSlot(chosenIndex);
            }
            if (!mBackend.isBufferSupported(allocW, allocH)) {
                return RenderStartResult.UNSUPPORTED;
            }
            final BufferSlotBackend backendSlot = mBackend.createBufferSlot(allocW, allocH);
            if (backendSlot == null) {
                return RenderStartResult.UNSUPPORTED;
            }
            slot = new BufferSlot();
            slot.mBackend = backendSlot;
            slot.mAllocW = allocW;
            slot.mAllocH = allocH;
            mSlots[chosenIndex] = slot;
        }

        final long contentGen = mContentGen;
        final CapturedScene scene =
                captureScene(
                        background, captureBounds, backdropColor, contentGen, isolated, isoClip);
        final long renderGen = ++mNextRenderGen;
        final BufferSlot targetSlot = slot;
        synchronized (targetSlot.mLock) {
            targetSlot.mState = SlotState.RENDERING;
            targetSlot.mRenderGen = renderGen;
            targetSlot.mScene = scene;
        }
        mPendingRenderWaitingForSlot = false;

        final float offsetX = (float) -captureBounds.left;
        final float offsetY = (float) -captureBounds.top;
        boolean submitted = false;
        try {
            submitted =
                    targetSlot.mBackend.recordAndDraw(
                            contentW,
                            contentH,
                            backdropColor,
                            canvas -> background.drawPassivePlaneToCanvas(canvas, offsetX, offsetY),
                            (success, acquireFence) ->
                                    onRenderComplete(targetSlot, renderGen, success, acquireFence));
        } finally {
            if (!submitted) {
                abortFailedRenderSubmission(targetSlot, renderGen);
            }
        }
        if (!submitted) {
            return RenderStartResult.UNSUPPORTED;
        }
        return RenderStartResult.STARTED;
    }

    private static void abortFailedRenderSubmission(final BufferSlot slot, final long renderGen) {
        final boolean closeRetired;
        synchronized (slot.mLock) {
            if (!slot.mRetired && slot.mRenderGen == renderGen) {
                slot.mState = SlotState.FREE;
                slot.mScene = null;
            }
            closeRetired = slot.mRetired;
        }
        if (closeRetired) {
            slot.closeBackendNow();
        }
    }

    private void onRenderComplete(
            final BufferSlot slot,
            final long renderGen,
            final boolean success,
            final FenceHandle acquireFence) {
        final boolean retired;
        final boolean stale;
        synchronized (slot.mLock) {
            retired = slot.mRetired;
            stale = mTornDown || slot.mRenderGen != renderGen;
            if (!retired && !stale) {
                if (success) {
                    slot.mState = SlotState.READY;
                } else {
                    slot.mState = SlotState.FREE;
                    slot.mScene = null;
                }
            }
        }
        if (retired) {
            try {
                if (acquireFence != null) {
                    acquireFence.close();
                }
            } finally {
                slot.closeBackendNow();
            }
            return;
        }
        if (stale || !success) {
            if (acquireFence != null) {
                acquireFence.close();
            }
            if (!mTornDown && !success) {
                mContentGen++;
                mStage.invalidate();
            }
            return;
        }
        slot.setAcquireFence(acquireFence);
        mStage.invalidate();
    }

    private void onSlotReleasedFromCompositor(
            final BufferSlot slot, final long presentGen, final FenceHandle releaseFence) {
        synchronized (slot.mLock) {
            if (slot.mRetired || slot.mPresentGen != presentGen) {
                if (releaseFence != null) {
                    releaseFence.close();
                }
                return;
            }
            if (slot.mReleaseFence != null) {
                slot.mReleaseFence.close();
            }
            slot.mReleaseFence = releaseFence;
        }
        mBackend.executeOnMainThread(() -> finishSlotReleaseOnMainThread(slot, presentGen));
    }

    private void finishSlotReleaseOnMainThread(final BufferSlot slot, final long presentGen) {
        synchronized (slot.mLock) {
            if (slot.mRetired || slot.mPresentGen != presentGen) {
                if (slot.mReleaseFence != null) {
                    slot.mReleaseFence.close();
                    slot.mReleaseFence = null;
                }
                return;
            }
            if (slot.mState == SlotState.PRESENTED && slot != mPresentedSlot) {
                slot.mState = SlotState.FREE;
            }
        }
        if (mPendingRenderWaitingForSlot && !mTornDown) {
            mPendingRenderWaitingForSlot = false;
            mStage.invalidate();
        }
    }

    private static boolean tryClearSignaledReleaseFence(final BufferSlot slot) {
        synchronized (slot.mLock) {
            if (slot.mReleaseFence == null) {
                return true;
            }
            if (!slot.mReleaseFence.awaitZero()) {
                return false;
            }
            slot.mReleaseFence.close();
            slot.mReleaseFence = null;
            return true;
        }
    }

    private boolean applyLatchTransaction(
            final BufferSlot slot, final float posX, final float posY, final Rect crop) {
        final FrameTransaction tx = obtainFrameTransaction();
        if (tx == null || mPlaneSurface == null) {
            fallbackToCanvas();
            return false;
        }
        final PlaneSurface surface = mPlaneSurface;
        final long presentGen = ++mNextPresentGen;
        synchronized (slot.mLock) {
            slot.mPresentGen = presentGen;
            slot.mState = SlotState.PRESENTED;
        }
        mPresentedSlot = slot;
        final FenceHandle acquireFence = slot.takeAcquireFence();
        boolean applied;
        try {
            tx.setBuffer(
                    surface,
                    slot.mBackend,
                    acquireFence,
                    releaseFence -> onSlotReleasedFromCompositor(slot, presentGen, releaseFence));
            tx.setPosition(surface, posX, posY);
            tx.setCrop(surface, crop);
            if (!mSurfaceConfigured) {
                tx.setOpaque(surface, true);
                tx.setDataSpaceSrgb(surface);
                mSurfaceConfigured = true;
            }
            tx.setVisibility(surface, true);
            applied = mBackend.applyTransactionOnDraw(mStage, tx);
        } catch (final RuntimeException unavailable) {
            applied = false;
        } finally {
            if (acquireFence != null) {
                acquireFence.close();
            }
        }
        if (!applied) {
            closeFrameTransaction();
            fallbackToCanvas();
            return false;
        }
        mSurfaceVisible = true;
        mHasLastMove = false;
        setActive(true);
        return true;
    }

    private boolean applyMoveTransaction(final float posX, final float posY, final Rect crop) {
        if (mSurfaceVisible
                && mHasLastMove
                && Float.compare(mLastMovePosX, posX) == 0
                && Float.compare(mLastMovePosY, posY) == 0
                && mLastMoveCropLeft == crop.left
                && mLastMoveCropTop == crop.top
                && mLastMoveCropRight == crop.right
                && mLastMoveCropBottom == crop.bottom) {
            setActive(true);
            return true;
        }
        final FrameTransaction tx = obtainFrameTransaction();
        if (tx == null || mPlaneSurface == null) {
            fallbackToCanvas();
            return false;
        }
        boolean applied;
        try {
            tx.setPosition(mPlaneSurface, posX, posY);
            tx.setCrop(mPlaneSurface, crop);
            if (!mSurfaceVisible) {
                tx.setVisibility(mPlaneSurface, true);
            }
            applied = mBackend.applyTransactionOnDraw(mStage, tx);
        } catch (final RuntimeException unavailable) {
            applied = false;
        }
        if (!applied) {
            closeFrameTransaction();
            fallbackToCanvas();
            return false;
        }
        mSurfaceVisible = true;
        mHasLastMove = true;
        mLastMovePosX = posX;
        mLastMovePosY = posY;
        mLastMoveCropLeft = crop.left;
        mLastMoveCropTop = crop.top;
        mLastMoveCropRight = crop.right;
        mLastMoveCropBottom = crop.bottom;
        setActive(true);
        return true;
    }

    private void hidePlaneForCanvasFrame() {
        if (mSurfaceVisible && mPlaneSurface != null && mPlaneSurface.isValid()) {
            final FrameTransaction tx = obtainFrameTransaction();
            if (tx == null) {
                closeFrameTransaction();
                fallbackToCanvas();
                return;
            }
            boolean applied;
            try {
                tx.setVisibility(mPlaneSurface, false);
                applied = mBackend.applyTransactionOnDraw(mStage, tx);
            } catch (final RuntimeException unavailable) {
                applied = false;
            }
            if (!applied) {
                closeFrameTransaction();
                fallbackToCanvas();
                return;
            }
            mSurfaceVisible = false;
            mHasLastMove = false;
        }
        setActive(false);
    }

    private void setActive(final boolean active) {
        final boolean changed = mActive != active;
        mActive = active;
        if (mSurfaceHost != null) {
            mSurfaceHost.setPunchHoleEnabled(active);
        }
        if (changed) {
            mStage.invalidate();
        }
    }

    private FrameTransaction obtainFrameTransaction() {
        if (mFrameTransaction == null) {
            mFrameTransaction = mBackend.createTransaction();
        }
        return mFrameTransaction;
    }

    private void closeFrameTransaction() {
        final FrameTransaction tx = mFrameTransaction;
        if (tx != null) {
            mFrameTransaction = null;
            tx.close();
        }
    }

    private void releasePlaneSurfaceOnly() {
        final PlaneSurface surface = mPlaneSurface;
        mPlaneSurface = null;
        mSurfaceVisible = false;
        mSurfaceConfigured = false;
        mHasLastMove = false;
        if (surface == null) {
            return;
        }
        try {
            if (surface.isValid()) {
                final FrameTransaction tx = mBackend.createTransaction();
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

    private void releaseNativeResources() {
        final boolean wasActive = mActive;
        invalidateDescendantCache();
        releasePlaneSurfaceOnly();
        closeFrameTransaction();
        for (int i = 0; i < mSlots.length; i++) {
            retireSlot(i);
        }
        mPresentedSlot = null;
        mPendingRenderWaitingForSlot = false;
        mActive = false;
        if (mSurfaceHost != null) {
            mSurfaceHost.setPunchHoleEnabled(false);
        }
        releaseGlobalSlot();
        if (wasActive) {
            mStage.invalidate();
        }
    }

    private void retireSlot(final int index) {
        final BufferSlot slot = mSlots[index];
        if (slot == null) {
            return;
        }
        mSlots[index] = null;
        if (mPresentedSlot == slot) {
            mPresentedSlot = null;
        }
        slot.closeAcquireFence();
        final boolean closeBackendNow;
        synchronized (slot.mLock) {
            slot.mRetired = true;
            if (slot.mReleaseFence != null) {
                slot.mReleaseFence.close();
                slot.mReleaseFence = null;
            }
            closeBackendNow = slot.mState != SlotState.RENDERING;
        }
        if (closeBackendNow) {
            slot.closeBackendNow();
        }
    }

    private BufferSlot findSlotInState(final SlotState state) {
        for (final BufferSlot slot : mSlots) {
            if (slot != null && slot.mState == state) {
                return slot;
            }
        }
        return null;
    }

    private boolean tryAcquireGlobalSlot() {
        if (mHoldsGlobalSlot) {
            return true;
        }
        while (true) {
            final int current = sActivePlaneCount.get();
            if (current >= MAX_ACTIVE_PLANES) {
                return false;
            }
            if (sActivePlaneCount.compareAndSet(current, current + 1)) {
                mHoldsGlobalSlot = true;
                return true;
            }
        }
    }

    private void releaseGlobalSlot() {
        if (!mHoldsGlobalSlot) {
            return;
        }
        mHoldsGlobalSlot = false;
        sActivePlaneCount.decrementAndGet();
    }

    private static int clampInt(final int value, final int min, final int max) {
        return Math.max(min, Math.min(max, value));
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

    private static final class BufferSlot {
        final Object mLock = new Object();
        SlotState mState = SlotState.FREE;
        BufferSlotBackend mBackend;
        int mAllocW;
        int mAllocH;
        CapturedScene mScene;
        long mRenderGen;
        long mPresentGen;
        FenceHandle mAcquireFence;
        FenceHandle mReleaseFence;
        boolean mRetired;

        void setAcquireFence(final FenceHandle fence) {
            closeAcquireFence();
            mAcquireFence = fence;
        }

        FenceHandle takeAcquireFence() {
            final FenceHandle fence = mAcquireFence;
            mAcquireFence = null;
            return fence;
        }

        void closeAcquireFence() {
            final FenceHandle fence = mAcquireFence;
            if (fence != null) {
                mAcquireFence = null;
                fence.close();
            }
        }

        void closeBackendNow() {
            final BufferSlotBackend backend;
            synchronized (mLock) {
                backend = mBackend;
                mBackend = null;
            }
            if (backend != null) {
                backend.close();
            }
        }
    }

    private static final class CapturedScene {
        private static final int INDEX_MAP_THRESHOLD = 8;

        final int mCapLeft;
        final int mCapTop;
        final int mContentW;
        final int mContentH;
        final int mBackdropColor;
        final long mContentGen;
        final boolean mIsolated;
        final int mIsoClipLeft;
        final int mIsoClipTop;
        final int mIsoClipRight;
        final int mIsoClipBottom;
        final View[] mChildren;
        final int[] mLefts;
        final int[] mTops;
        final int[] mWidths;
        final int[] mHeights;
        final int[] mAdapterPositions;
        final long[] mBindGenerations;
        final int mChildCount;
        final IdentityHashMap<View, Integer> mChildIndexMap;

        CapturedScene(
                final int capLeft,
                final int capTop,
                final int contentW,
                final int contentH,
                final int backdropColor,
                final long contentGen,
                final boolean isolated,
                final int isoClipLeft,
                final int isoClipTop,
                final int isoClipRight,
                final int isoClipBottom,
                final View[] children,
                final int[] lefts,
                final int[] tops,
                final int[] widths,
                final int[] heights,
                final int[] adapterPositions,
                final long[] bindGenerations,
                final int childCount) {
            mCapLeft = capLeft;
            mCapTop = capTop;
            mContentW = contentW;
            mContentH = contentH;
            mBackdropColor = backdropColor;
            mContentGen = contentGen;
            mIsolated = isolated;
            mIsoClipLeft = isoClipLeft;
            mIsoClipTop = isoClipTop;
            mIsoClipRight = isoClipRight;
            mIsoClipBottom = isoClipBottom;
            mChildren = children;
            mLefts = lefts;
            mTops = tops;
            mWidths = widths;
            mHeights = heights;
            mAdapterPositions = adapterPositions;
            mBindGenerations = bindGenerations;
            mChildCount = childCount;
            if (childCount > INDEX_MAP_THRESHOLD) {
                final IdentityHashMap<View, Integer> indexMap = new IdentityHashMap<>(childCount);
                for (int i = 0; i < childCount; i++) {
                    indexMap.put(children[i], i);
                }
                mChildIndexMap = indexMap;
            } else {
                mChildIndexMap = null;
            }
        }

        int indexOfChild(final View child, final int hint) {
            if (hint >= 0 && hint < mChildCount && mChildren[hint] == child) {
                return hint;
            }
            if (mChildIndexMap != null) {
                final Integer mapped = mChildIndexMap.get(child);
                return mapped == null ? -1 : mapped.intValue();
            }
            for (int i = 0; i < mChildCount; i++) {
                if (mChildren[i] == child) {
                    return i;
                }
            }
            return -1;
        }
    }

    private static final class HitResult {
        float mPosX;
        float mPosY;
        final Rect mCrop = new Rect();
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private static final class Api23ViewProperties {
        static boolean hasForegroundDrawable(final View view) {
            return view.getForeground() != null;
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static final class Api29ViewProperties {
        static boolean hasIdentityVisualState(final View view) {
            return view.getTransitionAlpha() == 1f && view.getAnimationMatrix() == null;
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private static final class Api34Backend implements Backend {
        private static final String SURFACE_NAME = "ParchmentParallaxPlane";
        private static final long BUFFER_USAGE =
                HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE
                        | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
                        | HardwareBuffer.USAGE_COMPOSER_OVERLAY;

        private final Executor mMainExecutor;

        Api34Backend(final Context context) {
            Executor executor = null;
            if (context != null) {
                try {
                    executor = context.getMainExecutor();
                } catch (final RuntimeException ignored) {
                    executor = null;
                }
            }
            if (executor == null) {
                final Handler handler = new Handler(Looper.getMainLooper());
                executor = handler::post;
            }
            mMainExecutor = executor;
        }

        @Override
        public boolean isBufferSupported(final int width, final int height) {
            try {
                return HardwareBuffer.isSupported(
                        width, height, HardwareBuffer.RGBA_8888, 1, BUFFER_USAGE);
            } catch (final RuntimeException unavailable) {
                return false;
            }
        }

        @Override
        public boolean isHostReady(final ParallaxStage stage, final ParallaxSurfaceHost host) {
            if (host == null || !host.isSurfaceAvailable()) {
                return false;
            }
            final AttachedSurfaceControl root = stage.getRootSurfaceControl();
            if (root == null) {
                return false;
            }
            final SurfaceControl hostSc = host.getSurfaceControl();
            return hostSc != null && hostSc.isValid();
        }

        @Override
        public PlaneSurface createPlaneSurface(final ParallaxSurfaceHost host) {
            final SurfaceControl parentSc = host.getSurfaceControl();
            if (parentSc == null || !parentSc.isValid()) {
                return null;
            }
            try {
                final SurfaceControl sc =
                        new SurfaceControl.Builder()
                                .setName(SURFACE_NAME)
                                .setParent(parentSc)
                                .setHidden(true)
                                .setOpaque(true)
                                .setFormat(PixelFormat.RGBA_8888)
                                .build();
                return new Api34PlaneSurface(sc);
            } catch (final RuntimeException unavailable) {
                return null;
            }
        }

        @Override
        public FrameTransaction createTransaction() {
            try {
                return new Api34Transaction(new SurfaceControl.Transaction());
            } catch (final RuntimeException unavailable) {
                return null;
            }
        }

        @Override
        public boolean applyTransactionOnDraw(
                final ParallaxStage stage, final FrameTransaction transaction) {
            final AttachedSurfaceControl root = stage.getRootSurfaceControl();
            if (root == null || !(transaction instanceof Api34Transaction)) {
                return false;
            }
            try {
                return root.applyTransactionOnDraw(((Api34Transaction) transaction).nativeTx());
            } catch (final RuntimeException unavailable) {
                return false;
            }
        }

        @Override
        public BufferSlotBackend createBufferSlot(final int width, final int height) {
            final HardwareBuffer buffer;
            try {
                buffer =
                        HardwareBuffer.create(
                                width, height, HardwareBuffer.RGBA_8888, 1, BUFFER_USAGE);
            } catch (final RuntimeException unavailable) {
                return null;
            }
            final HardwareBufferRenderer renderer;
            try {
                renderer = new HardwareBufferRenderer(buffer);
            } catch (final RuntimeException unavailable) {
                buffer.close();
                return null;
            }
            return new Api34BufferSlotBackend(buffer, renderer, mMainExecutor);
        }

        @Override
        public void executeOnMainThread(final Runnable action) {
            mMainExecutor.execute(action);
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private static final class Api34PlaneSurface implements PlaneSurface {
        private final SurfaceControl mSurfaceControl;
        private boolean mReleased;

        Api34PlaneSurface(final SurfaceControl surfaceControl) {
            mSurfaceControl = surfaceControl;
        }

        SurfaceControl nativeSurface() {
            return mSurfaceControl;
        }

        @Override
        public boolean isValid() {
            return !mReleased && mSurfaceControl.isValid();
        }

        @Override
        public void release() {
            if (mReleased) {
                return;
            }
            mReleased = true;
            mSurfaceControl.release();
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private static final class Api34FenceHandle implements FenceHandle {
        private final SyncFence mFence;
        private boolean mClosed;

        Api34FenceHandle(final SyncFence fence) {
            mFence = fence;
        }

        SyncFence validNativeFenceOrNull() {
            return !mClosed && mFence.isValid() ? mFence : null;
        }

        @Override
        public boolean awaitZero() {
            if (mClosed || !mFence.isValid()) {
                return true;
            }
            return mFence.await(Duration.ZERO);
        }

        @Override
        public void close() {
            if (mClosed) {
                return;
            }
            mClosed = true;
            mFence.close();
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private static final class Api34Transaction implements FrameTransaction {
        private final SurfaceControl.Transaction mTransaction;
        private boolean mClosed;

        Api34Transaction(final SurfaceControl.Transaction transaction) {
            mTransaction = transaction;
        }

        SurfaceControl.Transaction nativeTx() {
            return mTransaction;
        }

        @Override
        public void setBuffer(
                final PlaneSurface surface,
                final BufferSlotBackend slot,
                final FenceHandle acquireFence,
                final ReleaseCallback releaseCallback) {
            final SyncFence nativeFence =
                    acquireFence instanceof Api34FenceHandle
                            ? ((Api34FenceHandle) acquireFence).validNativeFenceOrNull()
                            : null;
            final Consumer<SyncFence> releaseConsumer =
                    releaseCallback == null
                            ? null
                            : fence ->
                                    releaseCallback.onRelease(
                                            fence != null ? new Api34FenceHandle(fence) : null);
            mTransaction.setBuffer(
                    ((Api34PlaneSurface) surface).nativeSurface(),
                    ((Api34BufferSlotBackend) slot).nativeBuffer(),
                    nativeFence,
                    releaseConsumer);
        }

        @Override
        public void clearBuffer(final PlaneSurface surface) {
            mTransaction.setBuffer(((Api34PlaneSurface) surface).nativeSurface(), null);
        }

        @Override
        public void setPosition(final PlaneSurface surface, final float x, final float y) {
            mTransaction.setPosition(((Api34PlaneSurface) surface).nativeSurface(), x, y);
        }

        @Override
        public void setCrop(final PlaneSurface surface, final Rect crop) {
            mTransaction.setCrop(((Api34PlaneSurface) surface).nativeSurface(), crop);
        }

        @Override
        public void setVisibility(final PlaneSurface surface, final boolean visible) {
            mTransaction.setVisibility(((Api34PlaneSurface) surface).nativeSurface(), visible);
        }

        @Override
        public void setOpaque(final PlaneSurface surface, final boolean opaque) {
            mTransaction.setOpaque(((Api34PlaneSurface) surface).nativeSurface(), opaque);
        }

        @Override
        public void setDataSpaceSrgb(final PlaneSurface surface) {
            mTransaction.setDataSpace(
                    ((Api34PlaneSurface) surface).nativeSurface(), DataSpace.DATASPACE_SRGB);
        }

        @Override
        public void reparentNull(final PlaneSurface surface) {
            mTransaction.reparent(((Api34PlaneSurface) surface).nativeSurface(), null);
        }

        @Override
        public void apply() {
            mTransaction.apply();
        }

        @Override
        public void close() {
            if (mClosed) {
                return;
            }
            mClosed = true;
            mTransaction.close();
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private static final class Api34BufferSlotBackend implements BufferSlotBackend {
        private static final String NODE_NAME = "ParchmentParallaxPlane";

        private final Executor mMainExecutor;
        private final RenderNode mNode = new RenderNode(NODE_NAME);
        private final HardwareBuffer mBuffer;
        private final HardwareBufferRenderer mRenderer;
        private boolean mClosed;

        Api34BufferSlotBackend(
                final HardwareBuffer buffer,
                final HardwareBufferRenderer renderer,
                final Executor mainExecutor) {
            mBuffer = buffer;
            mRenderer = renderer;
            mMainExecutor = mainExecutor;
        }

        HardwareBuffer nativeBuffer() {
            return mBuffer;
        }

        @Override
        public boolean recordAndDraw(
                final int contentW,
                final int contentH,
                final int backdropColor,
                final CanvasDrawer drawer,
                final RenderCallback callback) {
            if (mClosed || mRenderer.isClosed()) {
                return false;
            }
            final RecordingCanvas recording;
            try {
                mNode.setPosition(0, 0, contentW, contentH);
                mNode.setClipToBounds(true);
                recording = mNode.beginRecording(contentW, contentH);
            } catch (final RuntimeException unavailable) {
                mNode.discardDisplayList();
                return false;
            }
            if (recording == null) {
                mNode.discardDisplayList();
                return false;
            }
            boolean recorded = false;
            try {
                recording.drawColor(backdropColor, BlendMode.SRC);
                drawer.draw(recording);
                recorded = true;
            } finally {
                mNode.endRecording();
                if (!recorded) {
                    mNode.discardDisplayList();
                }
            }
            try {
                mRenderer.setContentRoot(mNode);
                mRenderer
                        .obtainRenderRequest()
                        .setColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                        .draw(
                                mMainExecutor,
                                result -> {
                                    final SyncFence fence =
                                            result != null ? result.getFence() : null;
                                    final boolean ok =
                                            result != null
                                                    && result.getStatus()
                                                            == HardwareBufferRenderer.RenderResult
                                                                    .SUCCESS;
                                    callback.onRendered(
                                            ok, fence != null ? new Api34FenceHandle(fence) : null);
                                });
                return true;
            } catch (final RuntimeException unavailable) {
                mNode.discardDisplayList();
                return false;
            }
        }

        @Override
        public void close() {
            if (mClosed) {
                return;
            }
            mClosed = true;
            mNode.discardDisplayList();
            try {
                mRenderer.close();
            } finally {
                mBuffer.close();
            }
        }
    }
}
