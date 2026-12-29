// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.VectorDrawable;
import androidx.test.core.app.ApplicationProvider;
import java.util.HashSet;
import java.util.Set;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.host.SampleColors;
import mobi.parchment.sample.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
public final class SampleResourcesTest {
    @Test
    public void debugExportsTheLauncherAndAllSevenCaptureScreensWithOrWithoutUsbArtwork()
            throws Exception {
        final Context context = ApplicationProvider.getApplicationContext();
        final PackageManager packages = context.getPackageManager();
        final PackageManager.PackageInfoFlags flags =
                PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES);
        final ActivityInfo[] entries =
                packages.getPackageInfo(context.getPackageName(), flags).activities;
        final Set<String> exported = new HashSet<>();
        assertThat(entries).hasSize(18);
        for (final ActivityInfo entry : entries) {
            final Class<?> screen = Class.forName(entry.name);
            assertThat(BaseSampleActivity.class.isAssignableFrom(screen)).as(entry.name).isTrue();
            if (entry.exported) exported.add(entry.name);
        }
        assertThat(exported)
                .containsExactlyInAnyOrder(
                        "mobi.parchment.MenuActivity",
                        "mobi.parchment.SpatialGalleryActivity",
                        "mobi.parchment.DemoActivity",
                        "mobi.parchment.ParallaxGalleryActivity",
                        "mobi.parchment.EditorialIssueActivity",
                        "mobi.parchment.CoastalCinemaActivity",
                        "mobi.parchment.PrintSelectionActivity",
                        "mobi.parchment.MotionActivity");
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void fallbackHasTheVectorDimensionsAndCoastalColors() {
        final Bitmap banner = BitmapFactory.decodeFile("src/main/res/drawable-xhdpi/tv_banner.png");
        assertThat(banner.getWidth()).isEqualTo(320);
        assertThat(banner.getHeight()).isEqualTo(180);
        assertThat(banner.getPixel(0, 20)).isEqualTo(0xff2e3440);
        assertThat(banner.getPixel(140, 96)).isEqualTo(0xffebcb8b);
        assertThat(banner.getPixel(170, 115)).isEqualTo(0xff88c0d0);
    }

    @Test
    @Config(sdk = 24, qualifiers = "television-xhdpi")
    public void api24PrefersTheVectorOverTheMatchingDensityRaster() {
        final Context context = ApplicationProvider.getApplicationContext();
        assertThat(context.getDrawable(R.drawable.tv_banner)).isInstanceOf(VectorDrawable.class);
    }

    @Test
    public void colorResolutionFollowsAliasesAndPreservesAlpha() {
        final Context context = ApplicationProvider.getApplicationContext();
        final Resources resources = context.getResources();
        assertThat(SampleColors.resolve(resources, R.color.spatial_badge_nope_ink))
                .isEqualTo(0xffeb999f);
        assertThat(SampleColors.resolve(resources, R.color.suite_focus)).isEqualTo(0x3888c0d0);
    }
}
