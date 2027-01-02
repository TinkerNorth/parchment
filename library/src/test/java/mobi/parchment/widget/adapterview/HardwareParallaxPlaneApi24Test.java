// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Build;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.N, qualifiers = "mdpi")
public final class HardwareParallaxPlaneApi24Test extends HardwareParallaxPlaneTestSupport {

    @Test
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
}
