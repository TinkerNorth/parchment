// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Region;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Adapter;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.HorizontalListView;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class HardwareSceneMatcherTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void resolveVisibleClipRectAndComputeCaptureBoundsCoverClipPaddingAndVisibility() {
        final VerticalListView<Adapter> bg = new VerticalListView<>(mActivity);
        bg.setAdapter(FixedRows.stable(12, 200, 50).withContext(mActivity));
        mount(bg, 200, 300);

        final Rect clip = new Rect();
        assertThat(HardwareSceneMatcher.resolveVisibleClipRect(bg, 0, 300, clip)).isFalse();
        assertThat(HardwareSceneMatcher.resolveVisibleClipRect(bg, 200, 0, clip)).isFalse();

        bg.setClipToPadding(false);
        assertThat(HardwareSceneMatcher.resolveVisibleClipRect(bg, 200, 300, clip)).isTrue();
        assertThat(clip).isEqualTo(new Rect(0, 0, 200, 300));

        bg.setClipToPadding(true);
        bg.setPadding(10, 20, 15, 25);
        assertThat(HardwareSceneMatcher.resolveVisibleClipRect(bg, 200, 300, clip)).isTrue();
        assertThat(clip).isEqualTo(new Rect(10, 20, 185, 275));

        bg.setPadding(150, 0, 100, 0);
        assertThat(HardwareSceneMatcher.resolveVisibleClipRect(bg, 200, 300, clip)).isFalse();
        bg.setPadding(0, 200, 0, 200);
        assertThat(HardwareSceneMatcher.resolveVisibleClipRect(bg, 200, 300, clip)).isFalse();
        bg.setPadding(0, 0, 0, 0);

        // Hide all children -> computeCaptureBounds returns false.
        final Rect cap = new Rect();
        for (int i = 0; i < bg.getChildCount(); i++) {
            bg.getChildAt(i).setVisibility(View.INVISIBLE);
        }
        assertThat(HardwareSceneMatcher.computeCaptureBounds(bg, new Rect(0, 0, 200, 300), cap))
                .isFalse();

        // Restore children and place one extending outside clip on all 4 sides -> expands capture
        // bounds.
        for (int i = 0; i < bg.getChildCount(); i++) {
            bg.getChildAt(i).setVisibility(View.VISIBLE);
        }
        bg.getChildAt(0).layout(-20, -30, 220, 380);
        assertThat(HardwareSceneMatcher.computeCaptureBounds(bg, new Rect(0, 0, 200, 300), cap))
                .isTrue();
        assertThat(cap).isEqualTo(new Rect(-20, -30, 220, 380));
    }

    @Test
    public void evaluateSceneHitCoversLargeChildMapIsolatedClipsMismatchesAndOutOfCoverage() {
        // 12 visible children (> INDEX_MAP_THRESHOLD=8) exercise IdentityHashMap lookup path.
        final VerticalListView<Adapter> bg = new VerticalListView<>(mActivity);
        bg.setAdapter(FixedRows.stable(20, 200, 30).withContext(mActivity));
        mount(bg, 200, 360);
        assertThat(bg.getChildCount()).isGreaterThan(8);

        final Rect visibleClip = new Rect(0, 0, 200, 360);
        final Rect capBounds = new Rect();
        assertThat(HardwareSceneMatcher.computeCaptureBounds(bg, visibleClip, capBounds)).isTrue();
        final Rect isoClip = new Rect(10, 20, 190, 340);
        final HardwareSceneMatcher.CapturedScene scene =
                HardwareSceneMatcher.captureScene(bg, capBounds, Color.BLACK, 1L, true, isoClip);

        final HardwareSceneMatcher matcher = new HardwareSceneMatcher();
        final HardwareSceneMatcher.HitResult out = new HardwareSceneMatcher.HitResult();

        // Guard mismatches: null scene, wrong color, wrong isolated flag, empty clip.
        assertThat(matcher.evaluateSceneHit(null, bg, visibleClip, Color.BLACK, true, isoClip, out))
                .isFalse();
        assertThat(
                        matcher.evaluateSceneHit(
                                scene, bg, visibleClip, Color.WHITE, true, isoClip, out))
                .isFalse();
        assertThat(
                        matcher.evaluateSceneHit(
                                scene, bg, visibleClip, Color.BLACK, false, isoClip, out))
                .isFalse();
        assertThat(
                        matcher.evaluateSceneHit(
                                scene,
                                bg,
                                new Rect(50, 0, 50, 360),
                                Color.BLACK,
                                true,
                                isoClip,
                                out))
                .isFalse();
        assertThat(
                        matcher.evaluateSceneHit(
                                scene,
                                bg,
                                new Rect(0, 50, 200, 50),
                                Color.BLACK,
                                true,
                                isoClip,
                                out))
                .isFalse();

        // Exact hit with matching isolated clip.
        assertThat(
                        matcher.evaluateSceneHit(
                                scene, bg, visibleClip, Color.BLACK, true, isoClip, out))
                .isTrue();
        assertThat(out.mCrop).isEqualTo(new Rect(0, 0, 200, 360));

        // Mismatched isolated clip rejects on each of left/top/right/bottom.
        assertThat(
                        matcher.evaluateSceneHit(
                                scene,
                                bg,
                                visibleClip,
                                Color.BLACK,
                                true,
                                new Rect(11, 20, 190, 340),
                                out))
                .isFalse();
        assertThat(
                        matcher.evaluateSceneHit(
                                scene,
                                bg,
                                visibleClip,
                                Color.BLACK,
                                true,
                                new Rect(10, 21, 190, 340),
                                out))
                .isFalse();
        assertThat(
                        matcher.evaluateSceneHit(
                                scene,
                                bg,
                                visibleClip,
                                Color.BLACK,
                                true,
                                new Rect(10, 20, 191, 340),
                                out))
                .isFalse();
        assertThat(
                        matcher.evaluateSceneHit(
                                scene,
                                bg,
                                visibleClip,
                                Color.BLACK,
                                true,
                                new Rect(10, 20, 190, 341),
                                out))
                .isFalse();

        // Non-uniform translation of one child -> childDy != intDy -> rejects.
        final View child1 = bg.getChildAt(1);
        final int origTop = child1.getTop();
        final int origBottom = child1.getBottom();
        child1.layout(child1.getLeft(), origTop + 5, child1.getRight(), origBottom + 5);
        assertThat(
                        matcher.evaluateSceneHit(
                                scene, bg, visibleClip, Color.BLACK, true, isoClip, out))
                .isFalse();

        // Changed child height -> rejects.
        child1.layout(child1.getLeft(), origTop, child1.getRight(), origBottom + 4);
        assertThat(
                        matcher.evaluateSceneHit(
                                scene, bg, visibleClip, Color.BLACK, true, isoClip, out))
                .isFalse();
        child1.layout(child1.getLeft(), origTop, child1.getRight(), origBottom);

        // Hiding a captured child that would be visible -> second-loop visibility guard rejects.
        child1.setVisibility(View.INVISIBLE);
        assertThat(
                        matcher.evaluateSceneHit(
                                scene, bg, visibleClip, Color.BLACK, true, isoClip, out))
                .isFalse();
        child1.setVisibility(View.VISIBLE);

        // Uniform shift that exposes uncovered area past capTop -> coverage check rejects.
        for (int i = 0; i < bg.getChildCount(); i++) {
            final View c = bg.getChildAt(i);
            c.offsetTopAndBottom(10);
        }
        assertThat(
                        matcher.evaluateSceneHit(
                                scene,
                                bg,
                                visibleClip,
                                Color.BLACK,
                                true,
                                new Rect(10, 30, 190, 350),
                                out))
                .isFalse();

        // Horizontal small-child-count scene (linear scan path, !isolated) + unknown new child
        // rejection.
        final HorizontalListView hBg = new HorizontalListView(mActivity);
        hBg.setAdapter(FixedRows.stable(10, 100, 100).withContext(mActivity));
        mount(hBg, 200, 100);
        final Rect hClip = new Rect(0, 0, 200, 100);
        final Rect hCap = new Rect();
        HardwareSceneMatcher.computeCaptureBounds(hBg, hClip, hCap);
        final HardwareSceneMatcher.CapturedScene hScene =
                HardwareSceneMatcher.captureScene(hBg, hCap, Color.BLUE, 2L, false, null);
        assertThat(matcher.evaluateSceneHit(hScene, hBg, hClip, Color.BLUE, false, null, out))
                .isTrue();

        // Scroll horizontally so a new uncaptured child enters -> indexOfChild returns -1 -> false.
        hBg.scrollByPixels(150);
        assertThat(matcher.evaluateSceneHit(hScene, hBg, hClip, Color.BLUE, false, null, out))
                .isFalse();
    }

    @Test
    public void parallaxSurfaceHostLifecycleTracksSurfaceCallbacksPunchHoleAndTouchPassThrough() {
        final HardwareParallaxPlane.ParallaxSurfaceHost host =
                new HardwareParallaxPlane.ParallaxSurfaceHost(mActivity);
        assertThat(host.isSurfaceAvailable()).isFalse();
        host.setPunchHoleEnabled(false);
        assertThat(host.gatherTransparentRegion(new Region())).isTrue();
        host.dispatchDraw(new Canvas());
        host.setPunchHoleEnabled(true);
        host.gatherTransparentRegion(new Region());
        host.dispatchDraw(new Canvas());

        final MotionEvent down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 5f, 5f, 0);
        try {
            assertThat(host.dispatchTouchEvent(down)).isFalse();
        } finally {
            down.recycle();
        }

        host.surfaceCreated(host.getHolder());
        assertThat(host.isSurfaceAvailable()).isTrue();
        host.surfaceChanged(host.getHolder(), PixelFormat.RGBA_8888, 200, 300);
        assertThat(host.isSurfaceAvailable()).isTrue();
        host.surfaceDestroyed(host.getHolder());
        assertThat(host.isSurfaceAvailable()).isFalse();
    }

    private void mount(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.mountAndLayout(mRoot, view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }
}
