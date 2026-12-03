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
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.util.Size;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import com.bumptech.glide.Glide;
import mobi.parchment.sample.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowPausedLooper;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CoastImageTest {
    @Test
    public void samplingSizesMatchEveryBundledPrint() {
        final Resources resources = ApplicationProvider.getApplicationContext().getResources();
        for (final int print : AtlasAdapter.PRINTS) assertSourceSize(resources, print);
        assertSourceSize(resources, R.drawable.atlas_pool);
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
        image.layout(0, 0, 80, 80);
        assertThat(image.getDrawable()).isNull();

        parent.addView(image, 80, 80);
        image.show(R.drawable.atlas_arch, 0);
        final Bitmap arch = awaitBitmap(image);
        assertThat(arch.getWidth()).isBetween(80, 509);
        assertThat(arch.getHeight()).isLessThan(arch.getWidth() * 2);

        parent.removeView(image);
        assertThat(image.getDrawable()).isNull();
        parent.addView(image, 80, 80);
        assertThat(awaitBitmap(image)).isSameAs(arch);
        image.show(R.drawable.atlas_pool, 0);
        final Bitmap pool = awaitBitmap(image);
        assertThat(Math.abs(pool.getHeight() - pool.getWidth() * 3)).isLessThanOrEqualTo(2);
        parent.removeView(image);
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
        left.showScene(0, 3);
        right.showScene(0, 4);
        final Bitmap complete = awaitBitmap(left);
        assertThat(complete.getWidth()).isEqualTo(480);
        assertThat(complete.getHeight()).isEqualTo(724);
        assertThat(awaitBitmap(right)).isSameAs(complete);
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
        for (int attempt = 0; attempt < 100 && image.getDrawable() == null; attempt++) {
            main.poll(50);
            main.idle();
        }
        assertThat(image.getDrawable()).isInstanceOf(BitmapDrawable.class);
        return ((BitmapDrawable) image.getDrawable()).getBitmap();
    }
}
