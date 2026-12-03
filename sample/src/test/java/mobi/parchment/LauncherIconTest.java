// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.VectorDrawable;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.sample.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
public class LauncherIconTest {
    private static final int CANVAS = 108;

    @Test
    @Config(sdk = 25)
    public void legacyLaunchersCanLoadBothIconShapes() {
        final Context context = ApplicationProvider.getApplicationContext();
        assertThat(context.getDrawable(R.mipmap.ic_launcher)).isInstanceOf(VectorDrawable.class);
        assertThat(context.getDrawable(R.mipmap.ic_launcher_round))
                .isInstanceOf(VectorDrawable.class);
    }

    @Test
    @Config(sdk = 36)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void roundAndStandardLaunchersUseTheSameSafeThemedMark() {
        final Context context = ApplicationProvider.getApplicationContext();
        for (final int id : new int[] {R.mipmap.ic_launcher, R.mipmap.ic_launcher_round}) {
            final AdaptiveIconDrawable icon = (AdaptiveIconDrawable) context.getDrawable(id);
            final Bitmap foreground = draw(icon.getForeground());
            final Bitmap themed = draw(icon.getMonochrome());
            assertThat(foreground.extractAlpha().sameAs(themed.extractAlpha())).isTrue();
            double radius = 0;
            for (int y = 0; y < CANVAS; y++) {
                for (int x = 0; x < CANVAS; x++) {
                    if (Color.alpha(foreground.getPixel(x, y)) != 0) {
                        radius =
                                Math.max(
                                        radius,
                                        Math.hypot(x + 0.5 - CANVAS / 2, y + 0.5 - CANVAS / 2));
                    }
                }
            }
            assertThat(radius).isBetween(29d, 33d);
        }
    }

    private static Bitmap draw(final Drawable layer) {
        final Bitmap image = Bitmap.createBitmap(CANVAS, CANVAS, Bitmap.Config.ARGB_8888);
        layer.setBounds(0, 0, CANVAS, CANVAS);
        layer.draw(new Canvas(image));
        return image;
    }
}
