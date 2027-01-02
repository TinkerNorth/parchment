// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.widget;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.atlas.AtlasDepthBackdropController;
import mobi.parchment.ui.feature.atlas.HardwarePlaneStatusMonitor;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.RecyclerParallaxView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public final class CoastImageAndAtlasMonitorTest {

    @Before
    public void tearDownGlideBefore() {
        Glide.tearDown();
    }

    @After
    public void tearDownGlideAfter() {
        Glide.tearDown();
    }

    @Test
    public void coastImageIsArtworkLoadedAndBackdropTopFramingsCoverAllReadinessBranches() {
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = controller.get();
            final FrameLayout parent = new FrameLayout(activity);
            activity.setContentView(parent);
            final CoastImage image = new CoastImage(activity, null);

            // Before any show() call (mArtwork == 0) the image is trivially ready.
            assertThat(image.isArtworkLoaded()).isTrue();

            // Detached after show(): drawable is still null -> not loaded.
            image.showBackdrop(R.drawable.atlas_arch);
            assertThat(image.isArtworkLoaded()).isFalse();

            // Non-placeholder drawable with <= 0 intrinsic width -> not loaded.
            image.setImageDrawable(new ColorDrawable(Color.BLUE));
            assertThat(image.isArtworkLoaded()).isFalse();

            // Drawable with positive intrinsic width but <= 0 intrinsic height -> not loaded.
            image.setImageDrawable(new FixedSizeDrawable(24, 0));
            assertThat(image.isArtworkLoaded()).isFalse();

            // Drawable with positive width and height -> loaded.
            final Bitmap bitmap = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888);
            image.setImageDrawable(new BitmapDrawable(activity.getResources(), bitmap));
            assertThat(image.isArtworkLoaded()).isTrue();

            // Attached with placeholder drawable -> not loaded until decoded drawable arrives.
            parent.addView(image, 120, 90);
            image.layout(0, 0, 120, 90);
            image.showTop(R.drawable.atlas_pool);
            assertThat(image.isArtworkLoaded()).isFalse();

            // Detaching clears the Glide request when the deferred runnable executes.
            parent.removeView(image);
            shadowOf(Looper.getMainLooper()).idle();
            bitmap.recycle();
        }
    }

    @Test
    public void hardwarePlaneStatusMonitorCoversAttachDetachPreDrawProbesAndFinishingActivity() {
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = controller.get();
            final FrameLayout root = new FrameLayout(activity);
            final TextView status = new TextView(activity);
            root.addView(status);
            activity.setContentView(root);

            final HardwarePlaneStatusMonitor monitor =
                    new HardwarePlaneStatusMonitor(activity, status);

            // observe(null) hides status; update() with null pair is a no-op.
            monitor.observe(null);
            assertThat(status.getVisibility()).isEqualTo(View.GONE);
            assertThat(monitor.hasAttachListener()).isFalse();
            monitor.update();

            // Detached plain View: does not attach PreDraw until added to window.
            final View plain = new View(activity);
            monitor.observe(plain);
            assertThat(status.getVisibility()).isEqualTo(View.VISIBLE);
            assertThat(monitor.hasAttachListener()).isTrue();
            assertThat(monitor.isObserving()).isFalse();
            assertThat(status.getText().toString())
                    .isEqualTo(activity.getString(R.string.atlas_hardware_plane_fallback));

            // Foreign attach/detach events are ignored.
            final View foreign = new View(activity);
            monitor.onViewAttachedToWindow(foreign);
            monitor.onViewDetachedFromWindow(foreign);
            assertThat(monitor.hasAttachListener()).isTrue();

            // Attaching plain view registers PreDraw observer.
            root.addView(plain);
            assertThat(monitor.isObserving()).isTrue();

            // Probe changes active state; onPreDraw schedules once and renders on frame.
            final ToggleProbe probe = new ToggleProbe();
            monitor.setProbeForTest(probe);
            probe.mActive = true;
            assertThat(monitor.onPreDraw()).isTrue();
            assertThat(monitor.onPreDraw()).isTrue();
            assertThat(monitor.dispatchCountForTest()).isEqualTo(2);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(status.getText().toString())
                    .isEqualTo(activity.getString(R.string.atlas_hardware_plane_active));

            // Detaching clears observation cleanly.
            root.removeView(plain);
            assertThat(monitor.hasAttachListener()).isFalse();
            assertThat(monitor.isObserving()).isFalse();

            // Native ParallaxView and RecyclerParallaxView without probe exercise instanceof paths.
            final ParallaxView nativeParallax = new ParallaxView(activity);
            root.addView(nativeParallax);
            monitor.setProbeForTest(null);
            monitor.observe(nativeParallax);
            assertThat(status.getText().toString())
                    .isEqualTo(activity.getString(R.string.atlas_hardware_plane_fallback));

            final RecyclerParallaxView recyclerParallax = new RecyclerParallaxView(activity);
            root.addView(recyclerParallax);
            monitor.observe(recyclerParallax);
            assertThat(status.getText().toString())
                    .isEqualTo(activity.getString(R.string.atlas_hardware_plane_fallback));

            // Finishing activity suppresses render/update/attach/preDraw cleanly.
            activity.finish();
            monitor.update();
            monitor.onPreDraw();
            monitor.onViewAttachedToWindow(recyclerParallax);
            monitor.clear();
        }
    }

    @Test
    public void atlasDepthBackdropControllerHandlesScrollListenersUnknownOffsetAndClear() {
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = controller.get();
            final FrameLayout stage = new FrameLayout(activity);
            activity.setContentView(stage);

            final AtlasDepthBackdropController depth = new AtlasDepthBackdropController(stage);
            // setReducedMotion and clear before show() are safe no-ops.
            depth.setReducedMotion(true);
            depth.clear();
            assertThat(depth.backdrop()).isNull();

            // Pair with Parchment AbstractAdapterView foreground and no background view.
            final FrameLayout parchmentPair = new FrameLayout(activity);
            final ListView<?> parchmentFg = new ListView<>(activity);
            parchmentFg.setId(R.id.atlas_foreground);
            parchmentPair.addView(parchmentFg);
            depth.show(parchmentPair, false, false);
            assertThat(depth.backdrop()).isNotNull();
            assertThat(depth.blurredBackground()).isNull();
            // Foreign AbstractAdapterView scroll event is ignored.
            depth.onScrolled(new ListView<>(activity), 20);
            assertThat(depth.backdrop().getScrollOffset()).isZero();
            // Matching AbstractAdapterView with UNKNOWN_SCROLL_OFFSET falls back to displacement.
            depth.onScrolled(parchmentFg, -35);
            assertThat(depth.backdrop().getScrollOffset()).isEqualTo(35L);
            depth.onScrollStateChanged(
                    parchmentFg, mobi.parchment.widget.adapterview.ScrollState.idle);

            // Pair with RecyclerView foreground exercises horizontal & vertical scroll offsets.
            final FrameLayout recyclerPair = new FrameLayout(activity);
            final RecyclerView recyclerFg = new RecyclerView(activity);
            recyclerFg.setId(R.id.atlas_foreground);
            recyclerFg.setLayoutManager(new LinearLayoutManager(activity));
            recyclerPair.addView(recyclerFg);
            depth.show(recyclerPair, true, false);
            depth.onScrolled(new RecyclerView(activity), 10, 10);
            assertThat(depth.backdrop().getScrollOffset()).isZero();
            depth.onScrolled(recyclerFg, 12, 40);
            assertThat(depth.backdrop().getScrollOffset()).isEqualTo(40L);

            depth.show(recyclerPair, false, false);
            depth.onScrolled(recyclerFg, 25, 40);
            assertThat(depth.backdrop().getScrollOffset()).isEqualTo(25L);
            depth.clear();
        }
    }

    private static final class ToggleProbe implements HardwarePlaneStatusMonitor.ActivePlaneProbe {
        private boolean mActive;

        @Override
        public boolean isHardwarePlaneActive(final View pair) {
            return mActive;
        }
    }

    private static final class FixedSizeDrawable extends ColorDrawable {
        private final int mWidth;
        private final int mHeight;

        private FixedSizeDrawable(final int width, final int height) {
            super(Color.RED);
            mWidth = width;
            mHeight = height;
        }

        @Override
        public int getIntrinsicWidth() {
            return mWidth;
        }

        @Override
        public int getIntrinsicHeight() {
            return mHeight;
        }
    }
}
