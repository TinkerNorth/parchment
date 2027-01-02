// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.animation.ValueAnimator;
import android.graphics.Color;
import android.os.Build;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.FrameLayout;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.VANILLA_ICE_CREAM, qualifiers = "mdpi")
public final class HardwareParallaxPlaneSurfaceLifecycleTest
        extends HardwareParallaxPlaneTestSupport {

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
}
