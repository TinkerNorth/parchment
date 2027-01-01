// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.Region;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Looper;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.AlphaAnimation;
import android.webkit.WebView;
import android.widget.Adapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDecoration;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.VANILLA_ICE_CREAM, qualifiers = "mdpi")
public final class HardwareParallaxPlaneTest {

    private static final int VIEWPORT = 200;

    private Activity mActivity;
    private AnimationMatrixFrameLayout mRoot;
    private final List<ParallaxStage> mCreatedStages = new ArrayList<>();

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mActivity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
        mRoot = new AnimationMatrixFrameLayout(mActivity);
        mRoot.setBackgroundColor(Color.DKGRAY);
        mActivity.setContentView(mRoot);
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @After
    public void tearDown() {
        for (final ParallaxStage stage : mCreatedStages) {
            stage.setHardwareBackgroundPlaneEnabled(false);
            if (stage.getParent() instanceof ViewGroup) {
                ((ViewGroup) stage.getParent()).removeView(stage);
            }
        }
        mCreatedStages.clear();
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();
    }

    @Test
    public void defaultsToOffWithZeroSurfaceHostAndZeroAllocations() {
        final Mounted mounted = mountStage(new FakeBackend(), 1, 320, 1, 600);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneEnabled()).isFalse();
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(mounted.mStage.surfaceHostForTest()).isNull();
        assertThat(mounted.mStage.hardwareParallaxPlaneForTest()).isNull();
        assertThat(mounted.mStage.getChildCount()).isEqualTo(2);
        assertThat(mounted.mStage.isChildrenDrawingOrderEnabledForTest()).isFalse();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.N, qualifiers = "mdpi")
    public void api24_enablingIsSafeNoOpWithZeroHostAndZeroNativeState() {
        assertThat(HardwareParallaxPlane.defaultBackend(mActivity)).isNull();
        final ParallaxView stage = new ParallaxView(mActivity);
        mCreatedStages.add(stage);
        final TrackingListView background = new TrackingListView(mActivity);
        final ListView<SolidRows> foreground = new ListView<>(mActivity);
        background.setBackgroundColor(Color.BLACK);
        background.setAdapter(new SolidRows(4, 120, Color.BLUE));
        foreground.setAdapter(new SolidRows(4, 200, Color.TRANSPARENT));
        stage.addView(background);
        stage.addView(foreground);
        mRoot.addView(stage, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        layoutStage(stage, VIEWPORT, VIEWPORT);

        stage.setHardwareBackgroundPlaneEnabled(true);
        assertThat(stage.isHardwareBackgroundPlaneEnabled()).isTrue();
        assertThat(stage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(stage.surfaceHostForTest()).isNull();
        assertThat(stage.hardwareParallaxPlaneForTest()).isNull();
        assertThat(stage.getChildCount()).isEqualTo(2);
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();

        ((AbstractAdapterView<?, ?>) foreground).scrollForInput(-20);
        final Bitmap bitmap = Bitmap.createBitmap(VIEWPORT, VIEWPORT, Bitmap.Config.ARGB_8888);
        stage.draw(new Canvas(bitmap));
        bitmap.recycle();
        assertThat(stage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();
    }

    @Test
    public void hierarchyPreservationDrawingOrderAccessibilityAndTouchIsolation() {
        final FakeBackend backend = new FakeBackend();
        final ParallaxView stage = new ParallaxView(mActivity);
        mCreatedStages.add(stage);
        stage.installHardwareParallaxBackendForTest(backend);
        stage.setPadding(6, 8, 10, 12);

        final List<View> addedEvents = new ArrayList<>();
        final List<View> removedEvents = new ArrayList<>();
        stage.setOnHierarchyChangeListener(
                new ViewGroup.OnHierarchyChangeListener() {
                    @Override
                    public void onChildViewAdded(final View parent, final View child) {
                        addedEvents.add(child);
                    }

                    @Override
                    public void onChildViewRemoved(final View parent, final View child) {
                        removedEvents.add(child);
                    }
                });

        mRoot.addView(stage, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        forceHardwareAccelerated(stage);
        stage.setHardwareBackgroundPlaneEnabled(true);

        final HardwareParallaxPlane.ParallaxSurfaceHost host = stage.surfaceHostForTest();
        assertThat(host).isNotNull();
        assertThat(addedEvents).isEmpty();

        final TrackingListView background = new TrackingListView(mActivity);
        final ListView<SolidRows> foreground = new ListView<>(mActivity);
        background.setBackgroundColor(Color.BLACK);
        background.setAdapter(new SolidRows(4, 120, Color.BLUE));
        foreground.setAdapter(new SolidRows(4, 200, Color.TRANSPARENT));

        stage.addView(background);
        stage.addView(foreground);
        layoutStage(stage, VIEWPORT, VIEWPORT);

        assertThat(stage.getChildCount()).isEqualTo(3);
        assertThat(stage.getChildAt(0)).isSameAs(background);
        assertThat(stage.getChildAt(1)).isSameAs(foreground);
        assertThat(stage.getChildAt(2)).isSameAs(host);
        assertThat(addedEvents).containsExactly(background, foreground);

        assertThatThrownBy(() -> stage.addView(new ListView<>(mActivity)))
                .isInstanceOf(IllegalStateException.class);

        assertThat(stage.isChildrenDrawingOrderEnabledForTest()).isTrue();
        assertThat(stage.getChildDrawingOrder(3, 0)).isEqualTo(2);
        assertThat(stage.getChildDrawingOrder(3, 1)).isEqualTo(0);
        assertThat(stage.getChildDrawingOrder(3, 2)).isEqualTo(1);

        assertThat(host.getLeft()).isEqualTo(background.getLeft());
        assertThat(host.getTop()).isEqualTo(background.getTop());
        assertThat(host.getRight()).isEqualTo(background.getRight());
        assertThat(host.getBottom()).isEqualTo(background.getBottom());
        assertThat(host.isClickable()).isFalse();
        assertThat(host.isFocusable()).isFalse();
        assertThat(host.getImportantForAccessibility())
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);

        final MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 10f, 10f, 0);
        try {
            assertThat(host.dispatchTouchEvent(down)).isFalse();
        } finally {
            down.recycle();
        }

        final ArrayList<View> a11yChildren = new ArrayList<>();
        stage.addChildrenForAccessibility(a11yChildren);
        assertThat(a11yChildren).doesNotContain(background, host);
        assertThat(a11yChildren).contains(foreground);

        stage.setHardwareBackgroundPlaneEnabled(false);
        assertThat(stage.surfaceHostForTest()).isNull();
        assertThat(stage.getChildCount()).isEqualTo(2);
        assertThat(stage.isChildrenDrawingOrderEnabledForTest()).isFalse();
        assertThat(removedEvents).isEmpty();
    }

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
    public void globalActivePlaneCapEnforcesMaxTwoAndSingleDecrement() {
        final FakeBackend backend1 = new FakeBackend();
        final FakeBackend backend2 = new FakeBackend();
        final FakeBackend backend3 = new FakeBackend();
        final Mounted stage1 = mountStage(backend1, 1, 320, 1, 600);
        final Mounted stage2 = mountStage(backend2, 1, 320, 1, 600);
        final Mounted stage3 = mountStage(backend3, 1, 320, 1, 600);

        activateInitialFrame(stage1, backend1);
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isEqualTo(1);
        activateInitialFrame(stage2, backend2);
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isEqualTo(2);

        // Third stage exceeds global cap -> clean Canvas fallback, zero slot leak.
        enableAndSignalSurface(stage3, backend3);
        dispatchPreDraw(stage3.mStage);
        assertThat(stage3.mStage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(backend3.mTotalRenderRequests).isZero();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isEqualTo(2);

        // Disabling / detaching the non-slot-holding stage3 must NEVER decrement the global count!
        stage3.mStage.setHardwareBackgroundPlaneEnabled(false);
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isEqualTo(2);

        // Multiple teardown triggers on stage1 must decrement at most ONCE!
        final HardwareParallaxPlane plane1 = stage1.mStage.hardwareParallaxPlaneForTest();
        plane1.onStageHidden();
        plane1.fallbackToCanvas();
        plane1.onStageDetached();
        stage1.mStage.setHardwareBackgroundPlaneEnabled(false);
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isEqualTo(1);

        // Now stage3 can acquire the freed slot and activate!
        activateInitialFrame(stage3, backend3);
        assertThat(stage3.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isEqualTo(2);

        stage2.mStage.setHardwareBackgroundPlaneEnabled(false);
        stage3.mStage.setHardwareBackgroundPlaneEnabled(false);
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();
    }

    @Test
    public void everyEligibilityFallbackTriggerDeactivatesCleanlyAndRecovers() {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 320, 1, 600);
        activateInitialFrame(mounted, backend);

        // Alpha on background, stage, and ancestor.
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mBackground.setAlpha(0.5f),
                () -> mounted.mBackground.setAlpha(1f));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mStage.setAlpha(0.8f),
                () -> mounted.mStage.setAlpha(1f));
        assertFallbackAndRecover(
                mounted, backend, () -> mRoot.setAlpha(0.9f), () -> mRoot.setAlpha(1f));

        // Transforms (translation, scale, rotation) on background, stage, ancestor.
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mBackground.setTranslationX(4f),
                () -> mounted.mBackground.setTranslationX(0f));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mStage.setScaleX(1.1f),
                () -> mounted.mStage.setScaleX(1f));
        assertFallbackAndRecover(
                mounted, backend, () -> mRoot.setRotation(5f), () -> mRoot.setRotation(0f));

        // ClipToOutline (on stage AND non-root ancestor), ClipBounds, Animation, BlurEffects,
        // LayerType.
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mStage.setClipToOutline(true),
                () -> mounted.mStage.setClipToOutline(false));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mRoot.setClipToOutline(true),
                () -> mRoot.setClipToOutline(false));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mBackground.setClipBounds(new Rect(0, 0, 100, 100)),
                () -> mounted.mBackground.setClipBounds(null));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mStage.setAnimation(new AlphaAnimation(1f, 0.5f)),
                () -> mounted.mStage.clearAnimation());
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mBackground.setTag(R.id.parchment_blur_effect, Boolean.TRUE),
                () -> mounted.mBackground.setTag(R.id.parchment_blur_effect, null));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mStage.setLayerType(View.LAYER_TYPE_SOFTWARE, null),
                () -> mounted.mStage.setLayerType(View.LAYER_TYPE_NONE, null));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mBackground.setLayerType(View.LAYER_TYPE_HARDWARE, null),
                () -> mounted.mBackground.setLayerType(View.LAYER_TYPE_NONE, null));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mRoot.setLayerType(View.LAYER_TYPE_SOFTWARE, null),
                () -> mRoot.setLayerType(View.LAYER_TYPE_NONE, null));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mRoot.setLayerType(View.LAYER_TYPE_HARDWARE, null),
                () -> mRoot.setLayerType(View.LAYER_TYPE_NONE, null));

        // API 29+ transitionAlpha and animationMatrix.
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mBackground.setTransitionAlpha(0.5f),
                () -> mounted.mBackground.setTransitionAlpha(1f));
        final Matrix nonIdentity = new Matrix();
        nonIdentity.setTranslate(2f, 3f);
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mRoot.mAnimationMatrix = nonIdentity,
                () -> mRoot.mAnimationMatrix = null);

        // Scroll, clipChildren=false, always-visible scrollbars, and empty clipToPadding rect.
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mBackground.scrollTo(0, 5),
                () -> mounted.mBackground.scrollTo(0, 0));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mBackground.setClipChildren(false),
                () -> mounted.mBackground.setClipChildren(true));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> {
                    mounted.mBackground.setVerticalScrollBarEnabled(true);
                    mounted.mBackground.setScrollbarFadingEnabled(false);
                },
                () -> {
                    mounted.mBackground.setVerticalScrollBarEnabled(false);
                    mounted.mBackground.setScrollbarFadingEnabled(true);
                });
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> {
                    mounted.mBackground.setClipToPadding(true);
                    mounted.mBackground.setPadding(VIEWPORT / 2, 0, VIEWPORT / 2, 0);
                },
                () -> mounted.mBackground.setPadding(0, 0, 0, 0));

        // ThermalGovernor.Tier.SEVERE.
        final ThermalGovernor severe =
                new ThermalGovernor(
                        new ThermalGovernor.ThermalSignalSource() {
                            @Override
                            public float getThermalHeadroom(final int forecastSeconds) {
                                return Float.NaN;
                            }

                            @Override
                            public int getCurrentThermalStatus() {
                                return ThermalGovernor.STATUS_SEVERE;
                            }

                            @Override
                            public Map<Integer, Float> getThermalHeadroomThresholds() {
                                return null;
                            }
                        });
        severe.update(1L);
        final ThermalGovernor nominal = ThermalGovernor.create(mActivity);
        final AbstractAdapterView<?, ?> bgHost = mounted.mBackground;
        final AbstractAdapterView<?, ?> fgHost = mounted.mForeground;
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> bgHost.mFramePipeline.mTelemetry.installThermalGovernorForTest(severe),
                () -> bgHost.mFramePipeline.mTelemetry.installThermalGovernorForTest(nominal));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> fgHost.mFramePipeline.mTelemetry.installThermalGovernorForTest(severe),
                () -> fgHost.mFramePipeline.mTelemetry.installThermalGovernorForTest(nominal));

        // Motion disabled and ANIMATOR_DURATION_SCALE = 0.
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mStage.setMotionEnabled(false),
                () -> mounted.mStage.setMotionEnabled(true));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> {
                    Settings.Global.putFloat(
                            mActivity.getContentResolver(),
                            Settings.Global.ANIMATOR_DURATION_SCALE,
                            0f);
                    shadowOf(Looper.getMainLooper()).idle();
                },
                () -> {
                    Settings.Global.putFloat(
                            mActivity.getContentResolver(),
                            Settings.Global.ANIMATOR_DURATION_SCALE,
                            1f);
                    shadowOf(Looper.getMainLooper()).idle();
                });

        // Non-ColorDrawable backdrop, non-opaque ColorDrawable, and missing backdrop all the way
        // up to DecorView.
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mBackground.setBackground(new GradientDrawable()),
                () -> mounted.mBackground.setBackgroundColor(Color.BLACK));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mBackground.setBackground(new ColorDrawable(0x80000000)),
                () -> mounted.mBackground.setBackgroundColor(Color.BLACK));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> {
                    final ColorDrawable filtered = new ColorDrawable(Color.BLACK);
                    filtered.setColorFilter(
                            new PorterDuffColorFilter(Color.RED, PorterDuff.Mode.SRC_ATOP));
                    mounted.mBackground.setBackground(filtered);
                },
                () -> mounted.mBackground.setBackground(new ColorDrawable(Color.BLACK)));
        final Drawable savedDecorBg = mActivity.getWindow().getDecorView().getBackground();
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> {
                    for (View v = mounted.mBackground;
                            v != null;
                            v = v.getParent() instanceof View ? (View) v.getParent() : null) {
                        v.setBackground(null);
                    }
                },
                () -> {
                    mActivity.getWindow().getDecorView().setBackground(savedDecorBg);
                    mRoot.setBackgroundColor(Color.DKGRAY);
                    mounted.mBackground.setBackgroundColor(Color.BLACK);
                });

        // HardwareBuffer.isSupported == false triggers fallback when allocating a new slot.
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> {
                    backend.mBufferSupported = false;
                    mounted.mStage.onDescendantInvalidated(
                            mounted.mBackground, new View(mActivity));
                },
                () -> backend.mBufferSupported = true);

        // applyTransactionOnDraw returning false.
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> backend.mApplyTransactionSucceeds = false,
                () -> backend.mApplyTransactionSucceeds = true);

        // Window visibility != VISIBLE and stage visibility != VISIBLE.
        setWindowVisibility(mounted.mStage, View.GONE);
        mounted.mStage.onWindowVisibilityChanged(View.GONE);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();
        setWindowVisibility(mounted.mStage, View.VISIBLE);
        mounted.mStage.onWindowVisibilityChanged(View.VISIBLE);
        dispatchPreDraw(mounted.mStage);
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();

        assertFallbackAndRecover(
                mounted,
                backend,
                () -> mounted.mStage.setVisibility(View.INVISIBLE),
                () -> mounted.mStage.setVisibility(View.VISIBLE));

        // Hardware acceleration off.
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> setHardwareAccelerated(mounted.mStage, false),
                () -> setHardwareAccelerated(mounted.mStage, true));

        // surfaceDestroyed tears down immediately and surfaceCreated recovers cleanly.
        final HardwareParallaxPlane.ParallaxSurfaceHost host = mounted.mStage.surfaceHostForTest();
        host.surfaceDestroyed(host.getHolder());
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(host.isPunchHoleEnabled()).isFalse();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();
        host.surfaceCreated(host.getHolder());
        dispatchPreDraw(mounted.mStage);
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();

        // Removing foreground triggers fallback and releases global slot; re-adding recovers.
        mounted.mStage.removeView(mounted.mForeground);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();
        mounted.mStage.addView(mounted.mForeground);
        layoutStage(mounted.mStage, VIEWPORT, VIEWPORT);
        dispatchPreDraw(mounted.mStage);
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
    }

    @Test
    public void ineligibleBackgroundDescendantsAndOversizedDimensionsFallBackToCanvas() {
        final View animatedGrandchild = new View(mActivity);
        animatedGrandchild.setAnimation(new AlphaAnimation(1f, 0.5f));
        final View elevatedGrandchild = new View(mActivity);
        elevatedGrandchild.setElevation(4f);
        final View translatedZGrandchild = new View(mActivity);
        translatedZGrandchild.setTranslationZ(2f);
        final View[] badDescendants =
                new View[] {
                    new SurfaceView(mActivity),
                    new TextureView(mActivity),
                    new WebView(mActivity),
                    new EditText(mActivity),
                    new ProgressBar(mActivity),
                    new CarouselWindow(mActivity),
                    animatedGrandchild,
                    elevatedGrandchild,
                    translatedZGrandchild
                };
        for (final View bad : badDescendants) {
            final FakeBackend backend = new FakeBackend();
            final Mounted mounted = mountStageWithChildFactory(backend, () -> wrapInContainer(bad));
            enableAndSignalSurface(mounted, backend);
            dispatchPreDraw(mounted.mStage);
            assertThat(mounted.mStage.isHardwareBackgroundPlaneActive())
                    .as("descendant " + bad.getClass().getSimpleName())
                    .isFalse();
            assertThat(backend.mTotalRenderRequests).isZero();
            mounted.mStage.setHardwareBackgroundPlaneEnabled(false);
        }

        // Child with LAYER_TYPE_SOFTWARE, BlurEffects tag, or transient state.
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 320, 1, 600);
        activateInitialFrame(mounted, backend);
        final View row = mounted.mBackground.getChildAt(0);
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> row.setLayerType(View.LAYER_TYPE_SOFTWARE, null),
                () -> row.setLayerType(View.LAYER_TYPE_NONE, null));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> row.setTag(R.id.parchment_blur_effect, Boolean.TRUE),
                () -> row.setTag(R.id.parchment_blur_effect, null));
        assertFallbackAndRecover(
                mounted,
                backend,
                () -> row.setHasTransientState(true),
                () -> row.setHasTransientState(false));

        // Dimension > MAX_PLANE_DIMENSION_PX (4096) triggers fallback.
        final FakeBackend oversizedBackend = new FakeBackend();
        final Mounted oversized = mountStage(oversizedBackend, 1, 4100, 1, 600);
        enableAndSignalSurface(oversized, oversizedBackend);
        dispatchPreDraw(oversized.mStage);
        assertThat(oversized.mStage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(oversizedBackend.mTotalRenderRequests).isZero();
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void softwareCanvasSnapshotAlwaysDrawsBackgroundAndSkipsSurfaceHost() {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 320, 1, 600);
        activateInitialFrame(mounted, backend);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(mounted.mStage.hardwareParallaxPlaneForTest().shouldSkipCanvasBackgroundDraw())
                .isTrue();

        final Bitmap snapshot = Bitmap.createBitmap(VIEWPORT, VIEWPORT, Bitmap.Config.ARGB_8888);
        final Canvas softwareCanvas = new Canvas(snapshot);
        assertThat(softwareCanvas.isHardwareAccelerated()).isFalse();
        mounted.mStage.draw(softwareCanvas);

        // Background child painted solid Color.BLUE into software bitmap (not skipped / punched!).
        assertThat(snapshot.getPixel(VIEWPORT / 2, VIEWPORT / 2)).isEqualTo(Color.BLUE);
        snapshot.recycle();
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
    public void syncForegroundBeforePreDrawParityAndDeferredDisableInsidePreDraw() {
        final FakeBackend backend = new FakeBackend();
        final AtomicInteger syncCount = new AtomicInteger();
        final boolean[] disableDuringSync = new boolean[1];

        final ParallaxStage customStage =
                new ParallaxStage(mActivity) {
                    @Override
                    void syncForegroundBeforePreDraw() {
                        syncCount.incrementAndGet();
                        if (disableDuringSync[0]) {
                            setHardwareBackgroundPlaneEnabled(false);
                        }
                    }
                };
        mCreatedStages.add(customStage);
        customStage.installHardwareParallaxBackendForTest(backend);
        final TrackingListView background = new TrackingListView(mActivity);
        final ListView<SolidRows> foreground = new ListView<>(mActivity);
        background.setBackgroundColor(Color.BLACK);
        background.setAdapter(new SolidRows(1, 320, Color.BLUE));
        foreground.setAdapter(new SolidRows(1, 600, Color.TRANSPARENT));
        customStage.addView(background);
        customStage.addView(foreground);
        mRoot.addView(customStage, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        forceHardwareAccelerated(customStage);
        layoutStage(customStage, VIEWPORT, VIEWPORT);

        customStage.setHardwareBackgroundPlaneEnabled(true);
        signalSurfaceCreated(customStage);
        assertThat(customStage.isInternalHardwareHost(customStage.surfaceHostForTest())).isTrue();
        assertThat(customStage.backgroundPlaneView()).isSameAs(background);

        // PreDraw invokes syncForegroundBeforePreDraw() BEFORE evaluating hardware frame.
        dispatchPreDraw(customStage);
        assertThat(syncCount.get()).isEqualTo(1);
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(customStage);
        assertThat(syncCount.get()).isEqualTo(2);
        assertThat(customStage.isHardwareBackgroundPlaneActive()).isTrue();

        // Disabling inside onPreDraw defers ViewGroup.removeView(surfaceHost) via post(...)
        // and exits evaluateFrame() immediately without submitting additional work.
        final int rendersBeforeDisable = backend.mTotalRenderRequests;
        final HardwareParallaxPlane.ParallaxSurfaceHost host = customStage.surfaceHostForTest();
        disableDuringSync[0] = true;
        dispatchPreDraw(customStage);
        assertThat(customStage.isHardwareBackgroundPlaneEnabled()).isFalse();
        assertThat(customStage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(backend.mTotalRenderRequests).isEqualTo(rendersBeforeDisable);
        // Host was NOT synchronously removed while inside onPreDraw!
        assertThat(host.getParent()).isSameAs(customStage);
        // Once main looper processes posted runnable, host is cleanly detached!
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(host.getParent()).isNull();
        assertThat(customStage.surfaceHostForTest()).isNull();
        assertThat(customStage.getChildCount()).isEqualTo(2);
        assertThat(backend.allResourcesClosed()).isTrue();
    }

    @Test
    public void oneScenePresentationPansWithoutRedrawAndToggleRecaptures() {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 3, 320, 3, 600);
        mounted.mStage.setOptions(
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build());
        layoutStage(mounted.mStage, VIEWPORT, VIEWPORT);
        activateInitialFrame(mounted, backend);
        assertThat(backend.mTotalRenderRequests).isEqualTo(1);

        // Pan inside isolated oversized scene: zero redraw!
        ((AbstractAdapterView<?, ?>) mounted.mForeground).scrollForInput(-30);
        dispatchPreDraw(mounted.mStage);
        assertThat(backend.mTotalRenderRequests).isEqualTo(1);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();

        // Switching presentation ONE_SCENE -> STRIP marks content dirty and recaptures.
        mounted.mStage.setOptions(
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.STRIP)
                        .build());
        layoutStage(mounted.mStage, VIEWPORT, VIEWPORT);
        dispatchPreDraw(mounted.mStage);
        assertThat(backend.mTotalRenderRequests).isEqualTo(2);
    }

    @Test
    public void oneSceneRecycledConvertViewImmediatelyMissesAndUpdatesWithoutStaleScene() {
        final FakeBackend backend = new FakeBackend();
        final SolidRows bgAdapter = new SolidRows(4, VIEWPORT, Color.BLUE);
        final ParallaxView stage = new ParallaxView(mActivity);
        mCreatedStages.add(stage);
        stage.installHardwareParallaxBackendForTest(backend);
        final TrackingListView background = new TrackingListView(mActivity);
        final ListView<SolidRows> foreground = new ListView<>(mActivity);
        background.setBackgroundColor(Color.BLACK);
        background.setAdapter(bgAdapter);
        foreground.setAdapter(new SolidRows(4, VIEWPORT, Color.TRANSPARENT));
        stage.addView(background);
        stage.addView(foreground);
        stage.setOptions(
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build());
        mRoot.addView(stage, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        forceHardwareAccelerated(stage);
        layoutStage(stage, VIEWPORT, VIEWPORT);

        final Mounted mounted = new Mounted(stage, background, foreground);
        activateInitialFrame(mounted, backend);
        final HardwareParallaxPlane.ReleaseCallback slot0Release =
                backend.lastCommit().mReleaseCallback;
        final AbstractAdapterView<?, ?> bgHost = background;
        final View rowBefore = background.getChildAt(0);
        final int posBefore =
                bgHost.mAdapterViewInitializer.getAdapterViewManager().viewportPosition(rowBefore);
        final long genBefore =
                bgHost.mAdapterViewInitializer
                        .getAdapterViewManager()
                        .bindGenerationForView(rowBefore);
        assertThat(posBefore).isZero();
        assertThat(genBefore).isPositive();

        // Cut from Scene 0 to Scene 1; ListView recycles the exact same View instance at [0..200].
        ((AbstractAdapterView<?, ?>) foreground).scrollForInput(-VIEWPORT);
        final View rowAfter = background.getChildAt(0);
        assertThat(rowAfter).isSameAs(rowBefore);
        assertThat(rowAfter.getTop()).isZero();
        assertThat(rowAfter.getBottom()).isEqualTo(VIEWPORT);
        assertThat(
                        bgHost.mAdapterViewInitializer
                                .getAdapterViewManager()
                                .viewportPosition(rowAfter))
                .isEqualTo(1);
        assertThat(
                        bgHost.mAdapterViewInitializer
                                .getAdapterViewManager()
                                .bindGenerationForView(rowAfter))
                .isGreaterThan(genBefore);

        // Exact cut frame MUST miss cache, fall back to Canvas for 1 frame, and render Scene 1.
        dispatchPreDraw(stage);
        assertThat(stage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(backend.lastCommit().mVisibleSet).isTrue();
        assertThat(backend.lastCommit().mVisible).isFalse();
        assertThat(backend.mTotalRenderRequests).isEqualTo(2);

        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(stage);
        assertThat(stage.isHardwareBackgroundPlaneActive()).isTrue();

        // Compositor releases slot 0 once slot 1 is latched so ping-pong slot 0 is FREE again.
        slot0Release.onRelease(new FakeFence(true));
        backend.flushMainThreadQueue();

        // In-place rebind at the same position increments bindGeneration and forces recapture.
        final long genScene1 =
                bgHost.mAdapterViewInitializer
                        .getAdapterViewManager()
                        .bindGenerationForView(background.getChildAt(0));
        bgAdapter.notifyItemRangeChanged(1, 1, "rebind");
        layoutStage(stage, VIEWPORT, VIEWPORT);
        assertThat(
                        bgHost.mAdapterViewInitializer
                                .getAdapterViewManager()
                                .bindGenerationForView(background.getChildAt(0)))
                .isGreaterThan(genScene1);
        dispatchPreDraw(stage);
        assertThat(stage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(backend.mTotalRenderRequests).isEqualTo(3);
    }

    @Test
    public void syncThrowAndReentrantTeardownDuringRecordAndDrawNeverLeakOrWedgeSlot() {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 320, 1, 600);
        enableAndSignalSurface(mounted, backend);

        // (a) Synchronous throw inside recordAndDraw resets slot to FREE (never wedged).
        backend.mThrowOnRecordAndDraw = true;
        assertThatThrownBy(() -> dispatchPreDraw(mounted.mStage))
                .isInstanceOf(IllegalStateException.class);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();

        // Subsequent frame immediately uses the un-wedged slot and activates cleanly.
        dispatchPreDraw(mounted.mStage);
        assertThat(backend.mPendingRenders).hasSize(1);
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();

        // (b) Re-entrant disable + returning false during recordAndDraw closes retired slot now.
        backend.mOnRecordAndDrawHook =
                () -> mounted.mStage.setHardwareBackgroundPlaneEnabled(false);
        backend.mReturnFalseOnRecordAndDraw = true;
        mounted.mStage.onDescendantInvalidated(mounted.mBackground, new View(mActivity));
        dispatchPreDraw(mounted.mStage);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mounted.mStage.isHardwareBackgroundPlaneEnabled()).isFalse();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();
        assertThat(backend.allResourcesClosed()).isTrue();

        // (c) Re-entrant disable + synchronous throw during recordAndDraw also closes retired slot.
        final FakeBackend backend2 = new FakeBackend();
        mounted.mStage.installHardwareParallaxBackendForTest(backend2);
        enableAndSignalSurface(mounted, backend2);
        backend2.mOnRecordAndDrawHook =
                () -> mounted.mStage.setHardwareBackgroundPlaneEnabled(false);
        backend2.mThrowOnRecordAndDraw = true;
        assertThatThrownBy(() -> dispatchPreDraw(mounted.mStage))
                .isInstanceOf(IllegalStateException.class);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();
        assertThat(backend2.allResourcesClosed()).isTrue();
    }

    @Test
    public void visibleSectionDecorationsTriggersCanvasFallbackAndRecovers() {
        final FakeBackend backend = new FakeBackend();
        final ParallaxView stage = new ParallaxView(mActivity);
        mCreatedStages.add(stage);
        stage.installHardwareParallaxBackendForTest(backend);

        final GridPatternView<Adapter> background =
                View.inflate(mActivity, mobi.parchment.test.R.layout.sticky_pattern_vertical, null)
                        .findViewById(mobi.parchment.test.R.id.sticky_pattern);
        background.setBackgroundColor(Color.BLACK);
        final SectionAdapter sections = new SectionAdapter(8, false);
        sections.insertSection(0, new SolidRows(4, 120, Color.BLUE));
        background.setAdapter(sections);
        background.setSectionLayoutLookup(
                adapter -> SectionLayout.rows().withDecoration(new SectionDecoration() {}));

        final ListView<SolidRows> foreground = new ListView<>(mActivity);
        foreground.setAdapter(new SolidRows(4, 200, Color.TRANSPARENT));

        stage.addView(background);
        stage.addView(foreground);
        mRoot.addView(stage, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        forceHardwareAccelerated(stage);
        layoutStage(stage, VIEWPORT, VIEWPORT);

        stage.setHardwareBackgroundPlaneEnabled(true);
        signalSurfaceCreated(stage);
        assertThat(
                        ((AbstractAdapterView<?, ?>) background)
                                .sceneLayout()
                                .hasVisibleSectionDecorations())
                .isTrue();

        dispatchPreDraw(stage);
        assertThat(stage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(backend.mTotalRenderRequests).isZero();

        // Removing the visible section decoration allows clean recovery.
        background.setSectionLayoutLookup(adapter -> SectionLayout.rows());
        layoutStage(stage, VIEWPORT, VIEWPORT);
        assertThat(
                        ((AbstractAdapterView<?, ?>) background)
                                .sceneLayout()
                                .hasVisibleSectionDecorations())
                .isFalse();

        dispatchPreDraw(stage);
        assertThat(backend.mPendingRenders).hasSize(1);
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(stage);
        assertThat(stage.isHardwareBackgroundPlaneActive()).isTrue();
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
    public void surfaceDestroyedInvalidatesSurfaceHostToDropHolePunch() {
        final FakeBackend backend = new FakeBackend();
        final AtomicInteger transparentRegionRequests = new AtomicInteger();
        final ParallaxStage stage =
                new ParallaxStage(mActivity) {
                    @Override
                    public void requestTransparentRegion(final View child) {
                        if (isInternalHardwareHost(child)) {
                            transparentRegionRequests.incrementAndGet();
                        }
                        super.requestTransparentRegion(child);
                    }
                };
        mCreatedStages.add(stage);
        stage.installHardwareParallaxBackendForTest(backend);
        final TrackingListView background = new TrackingListView(mActivity);
        final ListView<SolidRows> foreground = new ListView<>(mActivity);
        background.setBackgroundColor(Color.BLACK);
        background.setAdapter(new SolidRows(6, 120, Color.BLUE));
        foreground.setAdapter(new SolidRows(6, 120, Color.TRANSPARENT));
        stage.addView(background);
        stage.addView(foreground);
        mRoot.addView(stage, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        forceHardwareAccelerated(stage);
        layoutStage(stage, VIEWPORT, VIEWPORT);

        final AbstractAdapterView<?, ?> bgHost = background;
        bgHost.placeScene(0, -50, false, false, 100, 0f);
        stage.setHardwareBackgroundPlaneEnabled(true);
        signalSurfaceCreated(stage);
        dispatchPreDraw(stage);
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(stage);
        assertThat(stage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(transparentRegionRequests.get()).isEqualTo(1);

        // Crossing a boundary drops hole-punch for 1 Canvas frame and re-enables it on latch
        // WITHOUT issuing a second full-window requestTransparentRegion() traversal!
        bgHost.placeScene(1, -50, false, false, 100, 0f);
        dispatchPreDraw(stage);
        assertThat(stage.isHardwareBackgroundPlaneActive()).isFalse();
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(stage);
        assertThat(stage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(transparentRegionRequests.get()).isEqualTo(1);

        // surfaceDestroyed() invalidates mSurfaceHost so its HWUI RenderNode drops punchHole.
        final HardwareParallaxPlane.ParallaxSurfaceHost host = stage.surfaceHostForTest();
        final int invalidationsBefore = host.invalidationCountForTest();
        host.surfaceDestroyed(host.getHolder());
        assertThat(host.isPunchHoleEnabled()).isFalse();
        assertThat(host.invalidationCountForTest()).isGreaterThan(invalidationsBefore);
        assertThat(stage.isHardwareBackgroundPlaneActive()).isFalse();

        // After surface recreation, transparent region is requested once again for the new surface.
        host.surfaceCreated(host.getHolder());
        dispatchPreDraw(stage);
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(stage);
        assertThat(stage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(transparentRegionRequests.get()).isEqualTo(2);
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
    public void hidePlaneForCanvasFrameFailureFallsBackAndReleasesSurface() {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 6, 120, 6, 120);
        final AbstractAdapterView<?, ?> bgHost = mounted.mBackground;
        bgHost.placeScene(0, -50, false, false, 100, 0f);
        activateInitialFrame(mounted, backend);
        final FakeSurface activeSurface = backend.mCreatedSurfaces.get(0);

        // Force applyTransactionOnDraw to fail when hidePlaneForCanvasFrame() runs on structural
        // miss; engine MUST fall back and tear down the SurfaceControl instead of leaving it shown.
        backend.mApplyTransactionSucceeds = false;
        bgHost.placeScene(1, -50, false, false, 100, 0f);
        dispatchPreDraw(mounted.mStage);

        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(activeSurface.mReleased).isTrue();
        assertThat(backend.mTeardownCommits).isNotEmpty();
        final FakeDrawCommit teardown =
                backend.mTeardownCommits.get(backend.mTeardownCommits.size() - 1);
        assertThat(teardown.mBufferCleared).isTrue();
        assertThat(teardown.mVisibleSet).isTrue();
        assertThat(teardown.mVisible).isFalse();
        assertThat(teardown.mReparentedNull).isTrue();
        assertThat(teardown.mApplied).isTrue();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();
    }

    @Test
    public void externalRemoveAllViewsAndReaddingPlanesRecoversSurfaceHost() {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 320, 1, 600);
        activateInitialFrame(mounted, backend);
        assertThat(mounted.mStage.surfaceHostForTest()).isNotNull();

        mounted.mStage.removeAllViews();
        assertThat(mounted.mStage.surfaceHostForTest()).isNull();
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();
        assertThat(backend.allResourcesClosed()).isTrue();

        // Re-adding both planes recovers the internal ParallaxSurfaceHost and hardware plane!
        mounted.mStage.addView(mounted.mBackground);
        mounted.mStage.addView(mounted.mForeground);
        layoutStage(mounted.mStage, VIEWPORT, VIEWPORT);
        assertThat(mounted.mStage.surfaceHostForTest()).isNotNull();
        assertThat(mounted.mStage.getChildCount()).isEqualTo(3);
        assertThat(mounted.mStage.getChildAt(0)).isSameAs(mounted.mBackground);
        assertThat(mounted.mStage.getChildAt(1)).isSameAs(mounted.mForeground);
        assertThat(mounted.mStage.getChildAt(2)).isSameAs(mounted.mStage.surfaceHostForTest());

        signalSurfaceCreated(mounted.mStage);
        dispatchPreDraw(mounted.mStage);
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
    }

    @Test
    public void horizontalRtlAndReverseLayoutPureDpuPanAndCrop() {
        final int savedAppFlags = mActivity.getApplicationInfo().flags;
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        try {
            checkHorizontalPureDpu(false, false);
            checkHorizontalPureDpu(true, false);
            checkHorizontalPureDpu(false, true);
            checkHorizontalPureDpu(true, true);
        } finally {
            mActivity.getApplicationInfo().flags = savedAppFlags;
        }
    }

    private void checkHorizontalPureDpu(final boolean rtl, final boolean reverseLayout) {
        final FakeBackend backend = new FakeBackend();
        final ParallaxView stage = new ParallaxView(mActivity);
        mCreatedStages.add(stage);
        stage.installHardwareParallaxBackendForTest(backend);
        final int layoutDir = rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR;
        stage.setLayoutDirection(layoutDir);

        final ListView<HorizontalSolidRows> background = inflateHorizontalList();
        final ListView<HorizontalSolidRows> foreground = inflateHorizontalList();
        background.setLayoutDirection(layoutDir);
        foreground.setLayoutDirection(layoutDir);
        final AbstractAdapterView<?, ?> bgHost = background;
        final AbstractAdapterView<?, ?> fgHost = foreground;
        if (rtl) {
            bgHost.sceneLayout().mWindow.setUseLogicalDirection(true);
            fgHost.sceneLayout().mWindow.setUseLogicalDirection(true);
        }
        if (reverseLayout) {
            bgHost.sceneLayout().mWindow.setReverseLayout(true);
            fgHost.sceneLayout().mWindow.setReverseLayout(true);
        }
        background.setBackgroundColor(Color.BLACK);
        background.setAdapter(new HorizontalSolidRows(1, 320, Color.BLUE));
        foreground.setAdapter(new HorizontalSolidRows(1, 600, Color.TRANSPARENT));
        stage.addView(background);
        stage.addView(foreground);
        mRoot.addView(stage, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        forceHardwareAccelerated(stage);
        layoutStage(stage, VIEWPORT, VIEWPORT);

        final boolean reversedAxis = rtl != reverseLayout;
        assertThat(bgHost.sceneLayout().axisDelta(1)).isEqualTo(reversedAxis ? -1 : 1);

        stage.setHardwareBackgroundPlaneEnabled(true);
        signalSurfaceCreated(stage);
        dispatchPreDraw(stage);
        assertThat(backend.mCreatedSlots).hasSize(1);
        assertThat(backend.mCreatedSlots.get(0).mWidth).isEqualTo(512);
        assertThat(backend.mCreatedSlots.get(0).mHeight).isEqualTo(VIEWPORT);
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(stage);
        assertThat(stage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(backend.mTotalRenderRequests).isEqualTo(1);

        // Integer horizontal pan along logical forward direction + sub-pixel residual -> ZERO
        // redraw!
        final int initialLeft = background.getChildAt(0).getLeft();
        fgHost.scrollForInput(reversedAxis ? 30 : -30);
        dispatchPreDraw(stage);
        assertThat(backend.mTotalRenderRequests).isEqualTo(1);
        final int expectedLeft = background.getChildAt(0).getLeft();
        assertThat(expectedLeft).isNotEqualTo(initialLeft);
        assertThat(backend.lastCommit().mPosX).isEqualTo((float) expectedLeft);
        assertThat(backend.lastCommit().mPosY).isEqualTo(0f);
        assertThat(backend.lastCommit().mCrop)
                .isEqualTo(new Rect(-expectedLeft, 0, -expectedLeft + VIEWPORT, VIEWPORT));

        final int startCoord =
                reversedAxis ? VIEWPORT - background.getChildAt(0).getRight() : expectedLeft;
        final float subpixel = reversedAxis ? 0.35f : -0.35f;
        bgHost.placeScene(0, startCoord, false, false, 100, subpixel);
        dispatchPreDraw(stage);
        assertThat(backend.mTotalRenderRequests).isEqualTo(1);
        final float expectedSubpixelX = (float) background.getChildAt(0).getLeft() + subpixel;
        assertThat(backend.lastCommit().mPosX).isEqualTo(expectedSubpixelX);
        assertThat(backend.lastCommit().mPosY).isEqualTo(0f);
        assertThat(backend.lastCommit().mCrop.left).isEqualTo((int) Math.floor(-expectedSubpixelX));
        assertThat(backend.lastCommit().mCrop.right)
                .isEqualTo(Math.min(320, (int) Math.ceil((float) VIEWPORT - expectedSubpixelX)));

        stage.setHardwareBackgroundPlaneEnabled(false);
        mRoot.removeView(stage);
    }

    @Test
    public void surfaceRecreationRetiresPresentedSlotAvoidsBlackHoleAndLatchesInFlightRender() {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 320, 1, 600);
        activateInitialFrame(mounted, backend);
        final FakeSurface initialSurface = backend.mCreatedSurfaces.get(0);
        final FakeSlot slot0 = backend.mCreatedSlots.get(0);

        // Start a dirty render into slot 1 while slot 0 is presented on initialSurface.
        mounted.mStage.onDescendantInvalidated(mounted.mBackground, new View(mActivity));
        dispatchPreDraw(mounted.mStage);
        assertThat(backend.mPendingRenders).hasSize(1);
        final FakeSlot slot1 = backend.mCreatedSlots.get(1);

        // Surface becomes invalid (surface recreation / display change).
        initialSurface.mReleased = true;
        final int drawsBeforeRecreate = backend.mAppliedDraws.size();
        dispatchPreDraw(mounted.mStage);

        // Must NOT call applyMoveTransaction on bufferless new surface (zero black hole!),
        // must retire slot 0, and must preserve slot 1's in-flight render!
        assertThat(backend.mCreatedSurfaces).hasSize(2);
        assertThat(slot0.mCloseCount).isEqualTo(1);
        assertThat(slot1.mCloseCount).isZero();
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(mounted.mStage.surfaceHostForTest().isPunchHoleEnabled()).isFalse();
        assertThat(backend.mAppliedDraws).hasSize(drawsBeforeRecreate);

        // Slot 1 completes and latches cleanly onto the recreated surface with full config!
        final FakeFence slot1Acquire = new FakeFence(true);
        backend.completeNextRender(true, slot1Acquire);
        backend.flushMainThreadQueue();
        dispatchPreDraw(mounted.mStage);

        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(mounted.mStage.surfaceHostForTest().isPunchHoleEnabled()).isTrue();
        assertThat(slot1Acquire.mCloseCount).isEqualTo(1);
        final FakeDrawCommit reLatch = backend.lastCommit();
        assertThat(reLatch.mBufferSet).isTrue();
        assertThat(reLatch.mSlot).isSameAs(slot1);
        assertThat(reLatch.mOpaqueSet).isTrue();
        assertThat(reLatch.mOpaque).isTrue();
        assertThat(reLatch.mDataSpaceSrgbSet).isTrue();
        assertThat(reLatch.mVisible).isTrue();
    }

    @Test
    public void surfaceRecreationWithoutInFlightRenderNeverPunchesBufferlessHole() {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 320, 1, 600);
        activateInitialFrame(mounted, backend);
        final FakeSurface initialSurface = backend.mCreatedSurfaces.get(0);
        final FakeSlot slot0 = backend.mCreatedSlots.get(0);

        initialSurface.mReleased = true;
        final int drawsBeforeRecreate = backend.mAppliedDraws.size();
        dispatchPreDraw(mounted.mStage);

        assertThat(backend.mCreatedSurfaces).hasSize(2);
        assertThat(slot0.mCloseCount).isEqualTo(1);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(mounted.mStage.surfaceHostForTest().isPunchHoleEnabled()).isFalse();
        assertThat(backend.mAppliedDraws).hasSize(drawsBeforeRecreate);
        assertThat(backend.mPendingRenders).hasSize(1);
        assertThat(backend.mCreatedSlots).hasSize(2);
        assertThat(backend.mCreatedSlots.get(1)).isNotSameAs(slot0);

        backend.completeNextRender(true, new FakeFence(true));
        backend.flushMainThreadQueue();
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(backend.lastCommit().mBufferSet).isTrue();
        assertThat(backend.lastCommit().mOpaqueSet).isTrue();
        assertThat(backend.lastCommit().mDataSpaceSrgbSet).isTrue();
    }

    @Test
    public void imeResizeSettleLatchSuppressesBufferThrashForVerticalAndHorizontalParallax() {
        // 1) Horizontal parallax: height changes every IME frame; without settle latch, every
        // frame would reallocate a brand-new HardwareBuffer and flicker Canvas <-> HWC.
        final FakeBackend hBackend = new FakeBackend();
        final ParallaxView hStage = new ParallaxView(mActivity);
        mCreatedStages.add(hStage);
        hStage.installHardwareParallaxBackendForTest(hBackend);
        final ListView<HorizontalSolidRows> hBg = inflateHorizontalList();
        final ListView<HorizontalSolidRows> hFg = inflateHorizontalList();
        hBg.setBackgroundColor(Color.BLACK);
        hBg.setAdapter(new HorizontalSolidRows(1, 320, Color.BLUE));
        hFg.setAdapter(new HorizontalSolidRows(1, 600, Color.TRANSPARENT));
        hStage.addView(hBg);
        hStage.addView(hFg);
        mRoot.addView(hStage, new FrameLayout.LayoutParams(VIEWPORT, 300));
        forceHardwareAccelerated(hStage);
        layoutStage(hStage, VIEWPORT, 300);

        hStage.setHardwareBackgroundPlaneEnabled(true);
        signalSurfaceCreated(hStage);
        dispatchPreDraw(hStage);
        hBackend.completeNextRender(true, new FakeFence(true));
        hBackend.flushMainThreadQueue();
        dispatchPreDraw(hStage);
        assertThat(hStage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(hBackend.mCreatedSurfaces).hasSize(1);
        assertThat(hBackend.mCreatedSlots).hasSize(1);
        assertThat(hBackend.mTotalRenderRequests).isEqualTo(1);

        final HardwareParallaxPlane.ParallaxSurfaceHost hHost = hStage.surfaceHostForTest();
        final int[] imeHeights = new int[] {280, 260, 240, 240, 220, 200, 180, 160};
        for (int i = 0; i < imeHeights.length; i++) {
            final int nextH = imeHeights[i];
            layoutStage(hStage, VIEWPORT, nextH);
            hHost.surfaceChanged(hHost.getHolder(), 0, VIEWPORT, nextH);
            dispatchPreDraw(hStage);
            assertThat(hStage.isHardwareBackgroundPlaneActive()).isFalse();
            assertThat(hHost.isPunchHoleEnabled()).isFalse();
            assertThat(hBackend.mCreatedSurfaces).hasSize(1);
            assertThat(hBackend.mCreatedSurfaces.get(0).mReleased).isFalse();
            assertThat(hBackend.mCreatedSlots).hasSize(1);
            assertThat(hBackend.mTotalRenderRequests).isEqualTo(1);
        }

        // Hold final height (160) for RESIZE_SETTLE_STABLE_FRAMES consecutive frames -> still
        // settling with zero allocations.
        for (int stable = 0; stable < HardwareBufferSession.RESIZE_SETTLE_STABLE_FRAMES; stable++) {
            dispatchPreDraw(hStage);
            assertThat(hStage.isHardwareBackgroundPlaneActive()).isFalse();
            assertThat(hBackend.mTotalRenderRequests).isEqualTo(1);
        }

        // Next frame after settle -> renders ONCE at final 160px height and re-latches cleanly!
        dispatchPreDraw(hStage);
        assertThat(hBackend.mTotalRenderRequests).isEqualTo(2);
        assertThat(hBackend.mCreatedSlots).hasSize(2);
        assertThat(hBackend.mCreatedSlots.get(1).mHeight).isEqualTo(160);
        hBackend.completeNextRender(true, new FakeFence(true));
        hBackend.flushMainThreadQueue();
        dispatchPreDraw(hStage);
        assertThat(hStage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(hBackend.mCreatedSurfaces).hasSize(1);
        hStage.setHardwareBackgroundPlaneEnabled(false);
        mRoot.removeView(hStage);

        // 2) Vertical parallax: shrinking height keeps existing 320px captured buffer valid after
        // settle -> ZERO extra renders and ZERO extra buffer allocations!
        final FakeBackend vBackend = new FakeBackend();
        final Mounted vMounted = mountStage(vBackend, 1, 320, 1, 600);
        activateInitialFrame(vMounted, vBackend);
        final HardwareParallaxPlane.ParallaxSurfaceHost vHost =
                vMounted.mStage.surfaceHostForTest();
        final int[] vHeights = new int[] {190, 180, 170, 160};
        for (int i = 0; i < vHeights.length; i++) {
            final int nextH = vHeights[i];
            layoutStage(vMounted.mStage, VIEWPORT, nextH);
            vHost.surfaceChanged(vHost.getHolder(), 0, VIEWPORT, nextH);
            dispatchPreDraw(vMounted.mStage);
            assertThat(vMounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
            assertThat(vBackend.mTotalRenderRequests).isEqualTo(1);
            assertThat(vBackend.mCreatedSurfaces).hasSize(1);
            assertThat(vBackend.mCreatedSurfaces.get(0).mReleased).isFalse();
        }
        for (int stable = 0; stable < HardwareBufferSession.RESIZE_SETTLE_STABLE_FRAMES; stable++) {
            dispatchPreDraw(vMounted.mStage);
            assertThat(vMounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
        }
        dispatchPreDraw(vMounted.mStage);
        assertThat(vMounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(vBackend.mCreatedSurfaces).hasSize(1);
        // Existing covering buffer re-shows immediately on the settled frame with the new 160px
        // crop while at most 1 post-settle background refresh runs (vs 4+ mid-resize thrash
        // renders without the latch).
        assertThat(vBackend.mTotalRenderRequests).isEqualTo(2);
        assertThat(vBackend.lastCommit().mBufferSet).isFalse();
        assertThat(vBackend.lastCommit().mCrop.height()).isEqualTo(160);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void clipToPaddingAppliesPaddedCropWithoutFallbackAndPaintsPaddingBackdrop() {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 320, 1, 600);
        mounted.mBackground.setBackgroundColor(Color.rgb(30, 40, 50));
        mounted.mBackground.setClipToPadding(true);
        mounted.mBackground.setPadding(12, 16, 8, 20);
        layoutStage(mounted.mStage, VIEWPORT, VIEWPORT);

        activateInitialFrame(mounted, backend);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        final FakeDrawCommit latch = backend.lastCommit();
        final int expectedTop = mounted.mBackground.getChildAt(0).getTop();
        final int expectedLeft = mounted.mBackground.getChildAt(0).getLeft();
        assertThat(latch.mPosX).isEqualTo((float) expectedLeft);
        assertThat(latch.mPosY).isEqualTo((float) expectedTop);
        assertThat(latch.mCrop)
                .isEqualTo(
                        new Rect(
                                12 - expectedLeft,
                                16 - expectedTop,
                                (VIEWPORT - 8) - expectedLeft,
                                (VIEWPORT - 20) - expectedTop));

        // Scrolling pans pure-DPU with updated padded crop and zero redraws.
        ((AbstractAdapterView<?, ?>) mounted.mForeground).scrollForInput(-30);
        dispatchPreDraw(mounted.mStage);
        assertThat(backend.mTotalRenderRequests).isEqualTo(1);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        final FakeDrawCommit moved = backend.lastCommit();
        final int pannedTop = mounted.mBackground.getChildAt(0).getTop();
        assertThat(moved.mPosY).isEqualTo((float) pannedTop);
        assertThat(moved.mCrop)
                .isEqualTo(
                        new Rect(
                                12 - expectedLeft,
                                16 - pannedTop,
                                (VIEWPORT - 8) - expectedLeft,
                                (VIEWPORT - 20) - pannedTop));

        // Padding backdrop helper paints the 4 opaque padding strips and leaves interior open.
        final Bitmap backdropCheck =
                Bitmap.createBitmap(VIEWPORT, VIEWPORT, Bitmap.Config.ARGB_8888);
        try {
            final Canvas checkCanvas = new Canvas(backdropCheck);
            mounted.mStage
                    .hardwareParallaxPlaneForTest()
                    .drawPaddingBackdropIfNeeded(checkCanvas, mounted.mBackground);
            final int expectedBackdrop = Color.rgb(30, 40, 50);
            assertThat(backdropCheck.getPixel(4, 4)).isEqualTo(expectedBackdrop);
            assertThat(backdropCheck.getPixel(4, VIEWPORT / 2)).isEqualTo(expectedBackdrop);
            assertThat(backdropCheck.getPixel(VIEWPORT - 4, VIEWPORT / 2))
                    .isEqualTo(expectedBackdrop);
            assertThat(backdropCheck.getPixel(VIEWPORT / 2, VIEWPORT - 4))
                    .isEqualTo(expectedBackdrop);
            assertThat(backdropCheck.getPixel(VIEWPORT / 2, VIEWPORT / 2))
                    .isEqualTo(Color.TRANSPARENT);
        } finally {
            backdropCheck.recycle();
        }

        // Padding that collapses clip rect to empty falls back cleanly and recovers when cleared.
        mounted.mBackground.setPadding(VIEWPORT / 2, 0, VIEWPORT / 2, 0);
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();

        mounted.mBackground.setPadding(12, 16, 8, 20);
        dispatchPreDraw(mounted.mStage);
        backend.completeNextRender(true, new FakeFence(true));
        backend.flushMainThreadQueue();
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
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

    @Test
    public void reducedMotionScaleZeroToOneRecoversWhenContentObserverFiresBeforeValueAnimator() {
        final FakeBackend backend = new FakeBackend();
        final Mounted mounted = mountStage(backend, 1, 320, 1, 600);
        activateInitialFrame(mounted, backend);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();

        try {
            // Transition 1 -> 0: both Settings.Global and ValueAnimator disable animations.
            Settings.Global.putFloat(
                    mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
            setAnimatorScale(0f);
            shadowOf(Looper.getMainLooper()).idle();
            dispatchPreDraw(mounted.mStage);
            assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
            assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();

            // Simulate the real Android 0 -> 1 IPC ordering race: SettingsProvider notifies
            // ParallaxMotionPreference.onChange() BEFORE WindowManagerService propagates
            // ValueAnimator.setDurationScale(1f) to the app process.
            // (Reset ValueAnimator to 0f after putFloat in case ShadowSettings eagerly synced it.)
            Settings.Global.putFloat(
                    mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            setAnimatorScale(0f);
            assertThat(MotionSettings.isAnimatorGloballyDisabled()).isTrue();
            shadowOf(Looper.getMainLooper()).idle();
            final ParallaxMotionPreference motion =
                    ReflectionHelpers.getField(mounted.mStage, "mMotion");
            assertThat(motion.isEnabled()).isFalse();
            // While ValueAnimator is still 0, hardware plane must remain inactive.
            dispatchPreDraw(mounted.mStage);
            assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
            assertThat(backend.mPendingRenders).isEmpty();

            // Now WindowManagerService updates ValueAnimator.setDurationScale(1f) with NO
            // second ContentObserver callback. ParallaxMotionPreference.mEnabled is still stale
            // (false), so ParallaxStage MUST refresh it and recover cleanly!
            setAnimatorScale(1f);
            assertThat(MotionSettings.isAnimatorGloballyDisabled()).isFalse();
            assertThat(motion.isEnabled()).isFalse();
            dispatchPreDraw(mounted.mStage);
            assertThat(motion.isEnabled()).isTrue();
            assertThat(backend.mPendingRenders).hasSize(1);
            backend.completeNextRender(true, new FakeFence(true));
            backend.flushMainThreadQueue();
            dispatchPreDraw(mounted.mStage);
            assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
            assertThat(mounted.mStage.surfaceHostForTest().isPunchHoleEnabled()).isTrue();
            assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isEqualTo(1);
        } finally {
            setAnimatorScale(1f);
            Settings.Global.putFloat(
                    mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    private static void setAnimatorScale(final float scale) {
        ReflectionHelpers.callStaticMethod(
                ValueAnimator.class,
                "setDurationScale",
                ReflectionHelpers.ClassParameter.from(float.class, scale));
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

    private ListView<HorizontalSolidRows> inflateHorizontalList() {
        final ViewGroup wrapper =
                (ViewGroup)
                        View.inflate(
                                mActivity,
                                mobi.parchment.test.R.layout.wrap_content_horizontal_list,
                                null);
        final ListView<HorizontalSolidRows> list =
                wrapper.findViewById(mobi.parchment.test.R.id.wrap_content_view);
        wrapper.removeView(list);
        list.setLayoutParams(
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return list;
    }

    private void assertFallbackAndRecover(
            final Mounted mounted,
            final FakeBackend backend,
            final Runnable triggerFallback,
            final Runnable restore) {
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        triggerFallback.run();
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isFalse();
        assertThat(mounted.mStage.surfaceHostForTest().isPunchHoleEnabled()).isFalse();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();

        restore.run();
        dispatchPreDraw(mounted.mStage);
        if (!backend.mPendingRenders.isEmpty()) {
            backend.completeNextRender(true, new FakeFence(true));
            dispatchPreDraw(mounted.mStage);
        }
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
        assertThat(mounted.mStage.surfaceHostForTest().isPunchHoleEnabled()).isTrue();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isEqualTo(1);
    }

    private Mounted mountStage(
            final FakeBackend backend,
            final int bgCount,
            final int bgRowH,
            final int fgCount,
            final int fgRowH) {
        final ParallaxView stage = new ParallaxView(mActivity);
        mCreatedStages.add(stage);
        stage.installHardwareParallaxBackendForTest(backend);
        final TrackingListView background = new TrackingListView(mActivity);
        final ListView<SolidRows> foreground = new ListView<>(mActivity);
        background.setBackgroundColor(Color.BLACK);
        background.setAdapter(new SolidRows(bgCount, bgRowH, Color.BLUE));
        foreground.setAdapter(new SolidRows(fgCount, fgRowH, Color.TRANSPARENT));
        stage.addView(background);
        stage.addView(foreground);
        mRoot.addView(stage, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        forceHardwareAccelerated(stage);
        layoutStage(stage, VIEWPORT, VIEWPORT);
        return new Mounted(stage, background, foreground);
    }

    private Mounted mountStageWithChildFactory(
            final FakeBackend backend, final ViewFactory childFactory) {
        final ParallaxView stage = new ParallaxView(mActivity);
        mCreatedStages.add(stage);
        stage.installHardwareParallaxBackendForTest(backend);
        final TrackingListView background = new TrackingListView(mActivity);
        final ListView<SolidRows> foreground = new ListView<>(mActivity);
        background.setBackgroundColor(Color.BLACK);
        background.setAdapter(new CustomChildRows(childFactory, 320));
        foreground.setAdapter(new SolidRows(1, 600, Color.TRANSPARENT));
        stage.addView(background);
        stage.addView(foreground);
        mRoot.addView(stage, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        forceHardwareAccelerated(stage);
        layoutStage(stage, VIEWPORT, VIEWPORT);
        return new Mounted(stage, background, foreground);
    }

    private View wrapInContainer(final View child) {
        final FrameLayout container = new FrameLayout(mActivity);
        if (child.getParent() instanceof ViewGroup) {
            ((ViewGroup) child.getParent()).removeView(child);
        }
        container.addView(child, new FrameLayout.LayoutParams(VIEWPORT, 100));
        return container;
    }

    private void enableAndSignalSurface(final Mounted mounted, final FakeBackend backend) {
        mounted.mStage.setHardwareBackgroundPlaneEnabled(true);
        signalSurfaceCreated(mounted.mStage);
        backend.mHostReady = true;
    }

    private void activateInitialFrame(final Mounted mounted, final FakeBackend backend) {
        enableAndSignalSurface(mounted, backend);
        dispatchPreDraw(mounted.mStage);
        assertThat(backend.mPendingRenders).isNotEmpty();
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
    }

    private static void signalSurfaceCreated(final ParallaxStage stage) {
        final HardwareParallaxPlane.ParallaxSurfaceHost host = stage.surfaceHostForTest();
        if (host != null) {
            host.surfaceCreated(host.getHolder());
        }
    }

    private static void dispatchPreDraw(final View view) {
        view.getViewTreeObserver().dispatchOnPreDraw();
    }

    private static void layoutStage(final View stage, final int width, final int height) {
        stage.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        stage.layout(0, 0, width, height);
    }

    private static void forceHardwareAccelerated(final View view) {
        setHardwareAccelerated(view, true);
        setWindowVisibility(view, View.VISIBLE);
    }

    private static void setHardwareAccelerated(final View view, final boolean enabled) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mHardwareAccelerated", enabled);
        }
    }

    private static void setWindowVisibility(final View view, final int visibility) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", visibility);
        }
    }

    private interface ViewFactory {
        View create();
    }

    private static final class AnimationMatrixFrameLayout extends FrameLayout {
        Matrix mAnimationMatrix;

        AnimationMatrixFrameLayout(final Context context) {
            super(context);
        }

        @Override
        public Matrix getAnimationMatrix() {
            return mAnimationMatrix;
        }
    }

    private static final class Mounted {
        final ParallaxView mStage;
        final TrackingListView mBackground;
        final ListView<SolidRows> mForeground;

        Mounted(
                final ParallaxView stage,
                final TrackingListView background,
                final ListView<SolidRows> foreground) {
            mStage = stage;
            mBackground = background;
            mForeground = foreground;
        }
    }

    private static final class TrackingListView extends ListView<IncrementalAdapter> {
        TrackingListView(final Context context) {
            super(context);
        }
    }

    private static final class SolidRows extends IncrementalAdapter
            implements FixedItemExtentProvider {
        private final int mCount;
        private final int mHeight;
        private final int mColor;

        SolidRows(final int count, final int height, final int color) {
            mCount = count;
            mHeight = height;
            mColor = color;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mHeight;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final SolidView view =
                    convertView instanceof SolidView
                            ? (SolidView) convertView
                            : new SolidView(parent.getContext(), mColor);
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeight));
            return view;
        }

        @Override
        public View getView(
                final int position,
                final View convertView,
                final ViewGroup parent,
                final Object payload) {
            return getView(position, convertView, parent);
        }
    }

    private static final class HorizontalSolidRows extends IncrementalAdapter
            implements FixedItemExtentProvider {
        private final int mCount;
        private final int mWidth;
        private final int mColor;

        HorizontalSolidRows(final int count, final int width, final int color) {
            mCount = count;
            mWidth = width;
            mColor = color;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mWidth;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final SolidView view =
                    convertView instanceof SolidView
                            ? (SolidView) convertView
                            : new SolidView(parent.getContext(), mColor);
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(mWidth, ViewGroup.LayoutParams.MATCH_PARENT));
            return view;
        }
    }

    private static final class CustomChildRows extends IncrementalAdapter
            implements FixedItemExtentProvider {
        private final ViewFactory mFactory;
        private final int mHeight;

        CustomChildRows(final ViewFactory factory, final int height) {
            mFactory = factory;
            mHeight = height;
        }

        @Override
        public int getCount() {
            return 1;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mHeight;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : mFactory.create();
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeight));
            return view;
        }
    }

    private static final class SolidView extends View {
        private final Paint mPaint = new Paint();

        SolidView(final Context context, final int color) {
            super(context);
            mPaint.setColor(color);
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            if (Color.alpha(mPaint.getColor()) != 0) {
                canvas.drawRect(0f, 0f, getWidth(), getHeight(), mPaint);
            }
        }
    }

    private static final class FakeFence implements HardwareParallaxPlane.FenceHandle {
        boolean mSignaled;
        int mAwaitZeroCalls;
        int mCloseCount;

        FakeFence(final boolean signaled) {
            mSignaled = signaled;
        }

        @Override
        public boolean awaitZero() {
            mAwaitZeroCalls++;
            return mSignaled;
        }

        @Override
        public void close() {
            mCloseCount++;
        }
    }

    private static final class FakeSurface implements HardwareParallaxPlane.PlaneSurface {
        boolean mReleased;

        @Override
        public boolean isValid() {
            return !mReleased;
        }

        @Override
        public void release() {
            mReleased = true;
        }
    }

    private static final class PendingRender {
        final FakeSlot mSlot;
        final int mContentW;
        final int mContentH;
        final int mBackdropColor;
        final HardwareParallaxPlane.RenderCallback mCallback;

        PendingRender(
                final FakeSlot slot,
                final int contentW,
                final int contentH,
                final int backdropColor,
                final HardwareParallaxPlane.RenderCallback callback) {
            mSlot = slot;
            mContentW = contentW;
            mContentH = contentH;
            mBackdropColor = backdropColor;
            mCallback = callback;
        }
    }

    private static final class FakeSlot implements HardwareParallaxPlane.BufferSlotBackend {
        final int mWidth;
        final int mHeight;
        final FakeBackend mBackend;
        int mCloseCount;

        FakeSlot(final int width, final int height, final FakeBackend backend) {
            mWidth = width;
            mHeight = height;
            mBackend = backend;
        }

        @Override
        public boolean recordAndDraw(
                final int contentW,
                final int contentH,
                final int backdropColor,
                final HardwareParallaxPlane.CanvasDrawer drawer,
                final HardwareParallaxPlane.RenderCallback callback) {
            mBackend.mTotalRenderRequests++;
            if (mBackend.mOnRecordAndDrawHook != null) {
                final Runnable hook = mBackend.mOnRecordAndDrawHook;
                mBackend.mOnRecordAndDrawHook = null;
                hook.run();
            }
            if (mBackend.mThrowOnRecordAndDraw) {
                mBackend.mThrowOnRecordAndDraw = false;
                throw new IllegalStateException("Synthetic draw failure");
            }
            if (mBackend.mReturnFalseOnRecordAndDraw) {
                mBackend.mReturnFalseOnRecordAndDraw = false;
                return false;
            }
            final Bitmap scratch =
                    Bitmap.createBitmap(
                            Math.max(1, contentW), Math.max(1, contentH), Bitmap.Config.ARGB_8888);
            try {
                final Canvas canvas = new Canvas(scratch);
                canvas.drawColor(backdropColor);
                drawer.draw(canvas);
            } finally {
                scratch.recycle();
            }
            mBackend.mPendingRenders.add(
                    new PendingRender(this, contentW, contentH, backdropColor, callback));
            return true;
        }

        @Override
        public void close() {
            mCloseCount++;
        }
    }

    private static final class FakeDrawCommit {
        boolean mBufferSet;
        boolean mBufferCleared;
        FakeSlot mSlot;
        HardwareParallaxPlane.ReleaseCallback mReleaseCallback;
        float mPosX;
        float mPosY;
        final Rect mCrop = new Rect();
        boolean mVisibleSet;
        boolean mVisible;
        boolean mOpaqueSet;
        boolean mOpaque;
        boolean mDataSpaceSrgbSet;
        boolean mReparentedNull;
        boolean mApplied;
        boolean mClosed;
    }

    private static final class FakeTransaction implements HardwareParallaxPlane.FrameTransaction {
        private final FakeBackend mBackend;
        FakeDrawCommit mCurrent = new FakeDrawCommit();
        boolean mClosed;

        FakeTransaction(final FakeBackend backend) {
            mBackend = backend;
        }

        @Override
        public void setBuffer(
                final HardwareParallaxPlane.PlaneSurface surface,
                final HardwareParallaxPlane.BufferSlotBackend slot,
                final HardwareParallaxPlane.FenceHandle acquireFence,
                final HardwareParallaxPlane.ReleaseCallback releaseCallback) {
            mCurrent.mBufferSet = true;
            mCurrent.mSlot = (FakeSlot) slot;
            mCurrent.mReleaseCallback = releaseCallback;
        }

        @Override
        public void clearBuffer(final HardwareParallaxPlane.PlaneSurface surface) {
            mCurrent.mBufferCleared = true;
        }

        @Override
        public void setPosition(
                final HardwareParallaxPlane.PlaneSurface surface, final float x, final float y) {
            mCurrent.mPosX = x;
            mCurrent.mPosY = y;
        }

        @Override
        public void setCrop(final HardwareParallaxPlane.PlaneSurface surface, final Rect crop) {
            mCurrent.mCrop.set(crop);
        }

        @Override
        public void setVisibility(
                final HardwareParallaxPlane.PlaneSurface surface, final boolean visible) {
            mCurrent.mVisibleSet = true;
            mCurrent.mVisible = visible;
        }

        @Override
        public void setOpaque(
                final HardwareParallaxPlane.PlaneSurface surface, final boolean opaque) {
            mCurrent.mOpaqueSet = true;
            mCurrent.mOpaque = opaque;
        }

        @Override
        public void setDataSpaceSrgb(final HardwareParallaxPlane.PlaneSurface surface) {
            mCurrent.mDataSpaceSrgbSet = true;
        }

        @Override
        public void reparentNull(final HardwareParallaxPlane.PlaneSurface surface) {
            mCurrent.mReparentedNull = true;
        }

        @Override
        public void apply() {
            mCurrent.mApplied = true;
            mBackend.mTeardownCommits.add(mCurrent);
            mCurrent = new FakeDrawCommit();
        }

        @Override
        public void close() {
            mClosed = true;
            if (!mBackend.mTeardownCommits.isEmpty()) {
                mBackend.mTeardownCommits.get(mBackend.mTeardownCommits.size() - 1).mClosed = true;
            }
        }

        FakeDrawCommit drainForDraw() {
            final FakeDrawCommit commit = mCurrent;
            mCurrent = new FakeDrawCommit();
            return commit;
        }
    }

    private static final class FakeBackend implements HardwareParallaxPlane.Backend {
        boolean mBufferSupported = true;
        boolean mHostReady = true;
        boolean mApplyTransactionSucceeds = true;
        boolean mThrowOnRecordAndDraw;
        boolean mReturnFalseOnRecordAndDraw;
        Runnable mOnRecordAndDrawHook;
        int mTotalRenderRequests;
        final List<FakeSurface> mCreatedSurfaces = new ArrayList<>();
        final List<FakeSlot> mCreatedSlots = new ArrayList<>();
        final List<FakeTransaction> mCreatedTransactions = new ArrayList<>();
        final List<PendingRender> mPendingRenders = new ArrayList<>();
        final List<FakeDrawCommit> mAppliedDraws = new ArrayList<>();
        final List<FakeDrawCommit> mTeardownCommits = new ArrayList<>();
        private final List<Runnable> mMainQueue = new ArrayList<>();

        @Override
        public boolean isBufferSupported(final int width, final int height) {
            return mBufferSupported;
        }

        @Override
        public boolean isHostReady(
                final ParallaxStage stage, final HardwareParallaxPlane.ParallaxSurfaceHost host) {
            return mHostReady && host != null && host.isSurfaceAvailable();
        }

        @Override
        public HardwareParallaxPlane.PlaneSurface createPlaneSurface(
                final HardwareParallaxPlane.ParallaxSurfaceHost host) {
            final FakeSurface surface = new FakeSurface();
            mCreatedSurfaces.add(surface);
            return surface;
        }

        @Override
        public HardwareParallaxPlane.FrameTransaction createTransaction() {
            final FakeTransaction tx = new FakeTransaction(this);
            mCreatedTransactions.add(tx);
            return tx;
        }

        @Override
        public boolean applyTransactionOnDraw(
                final ParallaxStage stage,
                final HardwareParallaxPlane.FrameTransaction transaction) {
            if (!mApplyTransactionSucceeds) {
                return false;
            }
            mAppliedDraws.add(((FakeTransaction) transaction).drainForDraw());
            return true;
        }

        @Override
        public HardwareParallaxPlane.BufferSlotBackend createBufferSlot(
                final int width, final int height) {
            final FakeSlot slot = new FakeSlot(width, height, this);
            mCreatedSlots.add(slot);
            return slot;
        }

        @Override
        public void executeOnMainThread(final Runnable action) {
            synchronized (mMainQueue) {
                mMainQueue.add(action);
            }
        }

        void flushMainThreadQueue() {
            final List<Runnable> copy;
            synchronized (mMainQueue) {
                copy = new ArrayList<>(mMainQueue);
                mMainQueue.clear();
            }
            for (final Runnable r : copy) {
                r.run();
            }
        }

        void completeNextRender(final boolean success, final FakeFence fence) {
            final PendingRender next = mPendingRenders.remove(0);
            next.mCallback.onRendered(success, fence);
        }

        FakeDrawCommit lastCommit() {
            return mAppliedDraws.get(mAppliedDraws.size() - 1);
        }

        boolean allResourcesClosed() {
            for (final FakeSurface s : mCreatedSurfaces) {
                if (!s.mReleased) return false;
            }
            for (final FakeSlot slot : mCreatedSlots) {
                if (slot.mCloseCount != 1) return false;
            }
            for (final FakeTransaction tx : mCreatedTransactions) {
                if (!tx.mClosed) return false;
            }
            return true;
        }
    }
}
