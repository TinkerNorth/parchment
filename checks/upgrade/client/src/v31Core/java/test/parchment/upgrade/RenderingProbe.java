// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade;

import static test.parchment.upgrade.JavaContractProbe.check;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.Executor;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.BlurEffects;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.SharedRowPool;
import mobi.parchment.widget.adapterview.TypedViewFactory;

final class RenderingProbe {
    private static final float CORNER_RADIUS_PX = 12f;
    private static final float BLUR_RADIUS_PX = 8f;
    private static final int WARM_COUNT = 2;

    private RenderingProbe() {}

    static void verify(final Activity activity) {
        verifyMaskedCards(activity);
        verifyBlur(activity);
        verifyCompiledRows(activity);
        final ParallaxView stage = new ParallaxView(activity);
        stage.setHardwareBackgroundPlaneEnabled(true);
        check(stage.isHardwareBackgroundPlaneEnabled(), "Hardware plane opt-in lost");
        check(!stage.isHardwareBackgroundPlaneActive(), "Detached plane must be inactive");
        stage.setHardwareBackgroundPlaneEnabled(false);
        check(!stage.isHardwareBackgroundPlaneEnabled(), "Hardware plane opt-out lost");
    }

    private static void verifyMaskedCards(final Activity activity) {
        final View root = activity.getLayoutInflater().inflate(R.layout.rounded_cards, null);
        final MaskedCarouselView<?> cards = (MaskedCarouselView<?>) root;
        check(cards.getCardCornerRadius() == CORNER_RADIUS_PX, "Lost XML corner radius");
        cards.setHardwareShaderMaskingEnabled(true);
        check(cards.isHardwareShaderMaskingEnabled(), "Shader opt-in lost");
        cards.setHardwareShaderMaskingEnabled(false);
        check(!cards.isHardwareShaderMaskingActive(), "Shader masking must be inactive");
        cards.setCardCornerRadius(0f);
        check(cards.getCardCornerRadius() == 0f, "Expected square cards");
    }

    private static void verifyBlur(final Activity activity) {
        final View target = new View(activity);
        final boolean supported = BlurEffects.isBlurSupported();
        final boolean applied = BlurEffects.apply(target, BLUR_RADIUS_PX);
        check(applied == supported, "Blur support and application disagreed");
        BlurEffects.clear(target);
        try (BlurEffects.DownsampledBlur blur = new BlurEffects.DownsampledBlur()) {
            check(blur.getScale() == BlurEffects.DEFAULT_DOWNSAMPLE_SCALE, "Lost blur scale");
            final Canvas software = new Canvas();
            final boolean drawn = blur.draw(software, target, BLUR_RADIUS_PX);
            check(!drawn, "Software canvas must fall back without a RenderNode");
            blur.discard();
        }
    }

    private static void verifyCompiledRows(final Activity activity) {
        final CountingFactory factory = new CountingFactory();
        try (SharedRowPool pool = new SharedRowPool(WARM_COUNT);
                AsyncPoolWarmer warmer = new AsyncPoolWarmer(activity, new DirectExecutor())) {
            warmer.warm(pool, factory, 0, WARM_COUNT);
            check(factory.mCalls == WARM_COUNT, "Expected a compiled row for each donation");
            warmer.cancel();
        }
    }

    private static final class CountingFactory implements TypedViewFactory {
        private final TypedViewFactory mFactory = new CompiledRowFactory();
        private int mCalls;

        @Override
        public View createView(final Context context, final ViewGroup parent, final int viewType) {
            final View row = mFactory.createView(context, parent, viewType);
            final LinearLayout layout = (LinearLayout) row;
            check(layout.getOrientation() == LinearLayout.VERTICAL, "Wrong row orientation");
            final View label = layout.findViewById(R.id.compiled_label);
            check(label instanceof TextView, "Generated row missing its label");
            mCalls++;
            return row;
        }
    }

    private static final class DirectExecutor implements Executor {
        @Override
        public void execute(final Runnable command) {
            command.run();
        }
    }
}
