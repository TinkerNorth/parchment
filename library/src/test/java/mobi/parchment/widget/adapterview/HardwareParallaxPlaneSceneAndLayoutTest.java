// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.FrameLayout;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDecoration;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.VANILLA_ICE_CREAM, qualifiers = "mdpi")
public final class HardwareParallaxPlaneSceneAndLayoutTest
        extends HardwareParallaxPlaneTestSupport {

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
            hHost.surfaceChanged(hHost.getHolder(), PixelFormat.RGBA_8888, VIEWPORT, nextH);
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
            vHost.surfaceChanged(vHost.getHolder(), PixelFormat.RGBA_8888, VIEWPORT, nextH);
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

    private void checkHorizontalPureDpu(final boolean rtl, final boolean reverseLayout) {
        final FakeBackend backend = new FakeBackend();
        final ParallaxView stage = new ParallaxView(mActivity);
        mCreatedStages.add(stage);
        stage.installHardwareParallaxBackendForTest(backend);
        stage.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);

        final ListView<HorizontalSolidRows> background = inflateHorizontalList();
        final ListView<HorizontalSolidRows> foreground = inflateHorizontalList();
        background.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        foreground.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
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
}
