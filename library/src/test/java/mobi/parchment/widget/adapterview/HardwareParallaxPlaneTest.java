// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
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
import android.view.animation.AlphaAnimation;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.R;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.VANILLA_ICE_CREAM, qualifiers = "mdpi")
public final class HardwareParallaxPlaneTest extends HardwareParallaxPlaneTestSupport {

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
        final SharedTestViews.FakeThermalSource severeSource =
                new SharedTestViews.FakeThermalSource();
        severeSource.mStatus = ThermalGovernor.STATUS_SEVERE;
        final ThermalGovernor severe = new ThermalGovernor(severeSource);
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

    private interface ViewFactory {
        View create();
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
}
