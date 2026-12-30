// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Looper;
import android.util.Size;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import com.bumptech.glide.Glide;
import com.bumptech.glide.request.Request;
import com.bumptech.glide.request.target.BitmapImageViewTarget;
import java.util.IdentityHashMap;
import java.util.Map;
import mobi.parchment.data.ArtworkSource;
import mobi.parchment.data.CoastalCatalog;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowPausedLooper;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CoastImageTest {
    @Before
    public void startWithColdImageRequests() {
        Glide.tearDown();
    }

    @Test
    public void samplingSizesMatchEveryBundledPrint() {
        final Resources resources = ApplicationProvider.getApplicationContext().getResources();
        for (int index = 0; index < CoastalCatalog.PLATE_COUNT; index++) {
            assertSourceSize(resources, CoastalCatalog.artwork(index));
        }
    }

    private static void assertSourceSize(final Resources resources, final int print) {
        final BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeResource(resources, print, bounds);
        assertThat(CoastImage.sourceSize(print))
                .isEqualTo(new Size(bounds.outWidth, bounds.outHeight));
    }

    @Test
    public void detachedMeasurementsSkipDecodingAndRecyclingShowsOnlyTheLatestArtwork() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout parent = new FrameLayout(activity);
        activity.setContentView(parent);
        final CoastImage image = new CoastImage(activity, null);
        image.show(R.drawable.atlas_pool, 0);
        image.measure(exactly(80), exactly(160));
        image.layout(0, 0, 80, 160);
        assertThat(image.getDrawable()).isNull();
        assertThat(new BitmapImageViewTarget(image).getRequest()).isNull();

        parent.addView(image, 80, 160);
        image.show(R.drawable.atlas_arch, 0);
        assertPlaceholderFills(image);
        final Bitmap arch = awaitBitmap(image);
        assertThat(arch.getWidth()).isBetween(80, 509);
        assertThat(arch.getHeight()).isLessThan(arch.getWidth() * 2);

        final Drawable drawing = image.getDrawable();
        parent.removeView(image);
        assertThat(image.getDrawable()).isSameAs(drawing);
        parent.addView(image, 80, 160);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(image.getDrawable()).isSameAs(drawing);
        image.setLayoutParams(new FrameLayout.LayoutParams(160, 80));
        image.measure(exactly(160), exactly(80));
        image.layout(0, 0, 160, 80);
        image.show(R.drawable.atlas_pool, 2);
        assertPlaceholderFills(image);
        final Bitmap pool = awaitBitmap(image);
        assertThat(Math.abs(pool.getHeight() - pool.getWidth() * 3)).isLessThanOrEqualTo(2);
        parent.removeView(image);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(new BitmapImageViewTarget(image).getRequest()).isNull();
        assertThat(image.getDrawable()).isInstanceOf(GradientDrawable.class);
    }

    private static int exactly(final int size) {
        return View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY);
    }

    private static void assertPlaceholderFills(final CoastImage image) {
        final Drawable placeholder = image.getDrawable();
        assertThat(placeholder).isInstanceOf(GradientDrawable.class);
        assertThat(placeholder.getIntrinsicWidth()).isNegative();
        assertThat(placeholder.getIntrinsicHeight()).isNegative();
        assertThat(image.getImageMatrix().isIdentity()).isTrue();
        final int right = image.getWidth() - 1;
        final int bottom = image.getHeight() - 1;
        final Bitmap frame = Bitmap.createBitmap(right + 1, bottom + 1, Bitmap.Config.ARGB_8888);
        image.draw(new Canvas(frame));
        final int topColor = frame.getPixel(0, 0);
        final int bottomColor = frame.getPixel(right, bottom);
        assertThat(Color.alpha(topColor)).isEqualTo(255);
        assertThat(Color.alpha(bottomColor)).isEqualTo(255);
        assertThat(topColor).isNotEqualTo(bottomColor);
        assertThat(frame.getPixel(right, 0)).isEqualTo(topColor);
        assertThat(frame.getPixel(0, bottom)).isEqualTo(bottomColor);
    }

    @Test
    @Config(shadows = MissingHostedArtwork.class)
    public void aFailedHostedRequestDisplaysTheBundledPrint() {
        assertThat(ArtworkSource.isHosted()).isTrue();
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout parent = new FrameLayout(activity);
        activity.setContentView(parent);
        final CoastImage image = new CoastImage(activity, null);
        parent.addView(image, 300, 300);
        image.layout(0, 0, 300, 300);
        image.show(R.drawable.atlas_pool, 2);
        assertPlaceholderFills(image);
        final Bitmap pool = awaitBitmap(image);
        assertThat(pool.getWidth()).isEqualTo(724);
        assertThat(pool.getHeight()).isEqualTo(2172);
    }

    @Implements(value = ArtworkSource.class, isInAndroidSdk = false)
    public static class MissingHostedArtwork {
        @Implementation
        protected static boolean isHosted() {
            return true;
        }

        @Implementation
        protected static Object model(final Context context, final int artwork) {
            return "file:///unavailable-artwork.webp";
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h600dp-port-mdpi")
    public void recycledPatternTilesStartOnlyOneRequestAtTheirNewSize() {
        final Context app = ApplicationProvider.getApplicationContext();
        final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(
                                DemoActivity.class,
                                SampleNavigator.intent(
                                        app, SampleDestination.demo(Preset.gridPatternView)))
                        .setup();
        final AbstractAdapterView<?, ?> grid = controller.get().findViewById(R.id.parchment_view);
        final TileRequests requests = new TileRequests();
        grid.setOnHierarchyChangeListener(requests);
        while (grid.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null)) {
            requests.afterLayout();
        }
        assertThat(requests.mGrowing).as("recycled mosaic tiles that grew").isPositive();
        assertThat(requests.mReplaced)
                .as(
                        "additional Glide requests after attachment, among %s growing tiles",
                        requests.mGrowing)
                .isZero();
        controller.pause().stop().destroy();
    }

    private static final class TileRequests implements ViewGroup.OnHierarchyChangeListener {
        private final Map<CoastImage, Request> mAttached = new IdentityHashMap<>();
        private int mGrowing;
        private int mReplaced;

        @Override
        public void onChildViewAdded(final View parent, final View child) {
            final CoastImage image = child.findViewById(R.id.demo_artwork);
            if (image.getWidth() > 0
                    && (image.getMeasuredWidth() > image.getWidth()
                            || image.getMeasuredHeight() > image.getHeight())) {
                mAttached.put(image, new BitmapImageViewTarget(image).getRequest());
            }
        }

        @Override
        public void onChildViewRemoved(final View parent, final View child) {
            mAttached.remove(child.<CoastImage>findViewById(R.id.demo_artwork));
        }

        void afterLayout() {
            for (final Map.Entry<CoastImage, Request> entry : mAttached.entrySet()) {
                final Request attached = entry.getValue();
                assertThat(attached).as("Glide target on recycled tile admission").isNotNull();
                mGrowing++;
                if (attached != new BitmapImageViewTarget(entry.getKey()).getRequest()) mReplaced++;
            }
            mAttached.clear();
        }
    }

    @Test
    public void closeUpsUseAllAvailablePixelsAndShareTheBitmapAcrossDifferentFramings() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout parent = new FrameLayout(activity);
        activity.setContentView(parent);
        final CoastImage left = new CoastImage(activity, null);
        final CoastImage right = new CoastImage(activity, null);
        parent.addView(left, 220, 180);
        parent.addView(right, 260, 200);
        shadowOf(Looper.getMainLooper()).idle();
        left.showScene(0, 3);
        final Bitmap complete = awaitBitmap(left);
        assertThat(complete.getWidth()).isEqualTo(480);
        assertThat(complete.getHeight()).isEqualTo(724);
        right.showScene(0, 4);
        assertThat(right.getDrawable()).isInstanceOf(BitmapDrawable.class);
        assertThat(((BitmapDrawable) right.getDrawable()).getBitmap()).isSameAs(complete);
        assertThat(left.getImageMatrix()).isNotEqualTo(right.getImageMatrix());
        parent.removeAllViews();
    }

    @Test
    public void artworkDeliveryAndClearingOnlyRemeasureParentsThatUseTheIntrinsicSize() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final CountingParent parent = new CountingParent(activity);
        activity.setContentView(parent);
        final CoastImage image = new CoastImage(activity, null);
        image.setMinimumWidth(40);
        parent.addView(image, 80, 80);
        shadowOf(Looper.getMainLooper()).idle();
        parent.mRequests = 0;
        image.show(R.drawable.atlas_arch, 0);
        assertThat(image.getDrawable()).isInstanceOf(GradientDrawable.class);
        assertThat(parent.mRequests).as("showing the exact-sized placeholder").isZero();
        awaitBitmap(image);
        assertThat(parent.mRequests).as("delivering an exact-sized print").isZero();
        Glide.with(image).clear(image);
        assertThat(parent.mRequests).as("clearing an exact-sized print").isZero();

        image.setLayoutParams(
                new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, 80));
        assertThat(parent.mRequests).as("changing the layout parameters").isPositive();
        shadowOf(Looper.getMainLooper()).idle();
        parent.mRequests = 0;
        image.show(R.drawable.atlas_wharf, 0);
        assertThat(image.getMeasuredWidth())
                .as("the placeholder has no intrinsic width")
                .isEqualTo(40);
        awaitBitmap(image);
        assertThat(parent.mRequests).as("growing to the print's width").isPositive();
        shadowOf(Looper.getMainLooper()).idle();
        parent.mRequests = 0;
        Glide.with(image).clear(image);
        assertThat(parent.mRequests).as("shrinking to the minimum width").isPositive();
    }

    private static final class CountingParent extends FrameLayout {
        private int mRequests;

        private CountingParent(final Context context) {
            super(context);
        }

        @Override
        public void requestLayout() {
            mRequests++;
            super.requestLayout();
        }
    }

    static Bitmap awaitBitmap(final CoastImage image) {
        final ShadowPausedLooper main = (ShadowPausedLooper) shadowOf(Looper.getMainLooper());
        for (int attempt = 0;
                attempt < 100 && !(image.getDrawable() instanceof BitmapDrawable);
                attempt++) {
            main.poll(50);
            main.idle();
        }
        assertThat(image.getDrawable()).isInstanceOf(BitmapDrawable.class);
        return ((BitmapDrawable) image.getDrawable()).getBitmap();
    }
}
