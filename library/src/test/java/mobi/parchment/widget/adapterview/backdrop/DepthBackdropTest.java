// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.backdrop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class DepthBackdropTest {

    @Test
    public void layerValidationEqualityHashCodeToStringAndPhaseWrapping() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DepthBackdropLayer(Float.NaN, 100f, 1, 2));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DepthBackdropLayer(Float.POSITIVE_INFINITY, 100f, 1, 2));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DepthBackdropLayer(0.5f, Float.NaN, 1, 2));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DepthBackdropLayer(0.5f, 0f, 1, 2));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DepthBackdropLayer(0.5f, -10f, 1, 2));

        final DepthBackdropLayer a = new DepthBackdropLayer(0.5f, 100f, 0xFF112233, 0xFF445566);
        final DepthBackdropLayer same = new DepthBackdropLayer(0.5f, 100f, 0xFF112233, 0xFF445566);
        final DepthBackdropLayer diffSpeed =
                new DepthBackdropLayer(0.25f, 100f, 0xFF112233, 0xFF445566);
        final DepthBackdropLayer diffSpan =
                new DepthBackdropLayer(0.5f, 200f, 0xFF112233, 0xFF445566);
        final DepthBackdropLayer diffPrimary =
                new DepthBackdropLayer(0.5f, 100f, 0xFF000000, 0xFF445566);
        final DepthBackdropLayer diffAccent =
                new DepthBackdropLayer(0.5f, 100f, 0xFF112233, 0xFF000000);

        assertThat(a.equals(a)).isTrue();
        assertThat(a.equals(same)).isTrue();
        assertThat(a.hashCode()).isEqualTo(same.hashCode());
        assertThat(a.equals(null)).isFalse();
        assertThat(a.equals("layer")).isFalse();
        assertThat(a).isNotEqualTo(diffSpeed);
        assertThat(a).isNotEqualTo(diffSpan);
        assertThat(a).isNotEqualTo(diffPrimary);
        assertThat(a).isNotEqualTo(diffAccent);
        assertThat(a.toString()).contains("speed=0.5").contains("patternSpanPx=100.0");

        assertThat(a.computePhasePx(50L, true)).isZero();
        assertThat(new DepthBackdropLayer(0f, 100f, 1, 2).computePhasePx(50L, false)).isZero();
        assertThat(a.computePhasePx(Long.MIN_VALUE, false)).isZero();
        assertThat(a.computePhasePx(200L, false)).isZero();
        assertThat(a.computePhasePx(50L, false)).isEqualTo(25f);
        assertThat(a.computePhasePx(-50L, false)).isEqualTo(75f);

        // Tiny negative wrap rounds up in float to patternSpanPx and clamps back to 0f.
        final DepthBackdropLayer hugeSpan = new DepthBackdropLayer(1e-12f, 1000f, 1, 2);
        assertThat(hugeSpan.computePhasePx(-1L, false)).isZero();
    }

    @Test
    public void rendererConstructorValidationAndProjectedOffsetsCoverProjectionAndFallbacks() {
        assertThatNullPointerException().isThrownBy(() -> new DepthBackdropRenderer(null));
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> new DepthBackdropRenderer(Arrays.asList((DepthBackdropLayer) null)));

        final DepthBackdropLayer fixed = new DepthBackdropLayer(0f, 100f, 0xFF101010, 0xFF202020);
        final DepthBackdropLayer mid = new DepthBackdropLayer(0.5f, 100f, 0xFF303030, 0xFF404040);
        final DepthBackdropRenderer renderer = new DepthBackdropRenderer(Arrays.asList(fixed, mid));
        assertThat(renderer.getLayerCount()).isEqualTo(2);
        assertThat(renderer.getLayer(1)).isEqualTo(mid);
        assertThat(renderer.computeLayerPhasePx(1, 40L, false)).isEqualTo(20f);

        // Reduced motion, zero speed, and non-positive extents/viewport return 0f.
        assertThat(renderer.computeProjectedOffsetPx(1, 100L, 1000L, 600L, 200, true)).isZero();
        assertThat(renderer.computeProjectedOffsetPx(0, 100L, 1000L, 600L, 200, false)).isZero();
        assertThat(renderer.computeProjectedOffsetPx(1, 100L, 0L, 600L, 200, false)).isZero();
        assertThat(renderer.computeProjectedOffsetPx(1, 100L, 1000L, 0L, 200, false)).isZero();
        assertThat(renderer.computeProjectedOffsetPx(1, 100L, 1000L, 600L, 0, false)).isZero();

        // Standard projection resolves, then repeats with identical dimensions (FixedSpanPlane
        // cache).
        final float projectedFirst =
                renderer.computeProjectedOffsetPx(1, 400L, 1000L, 600L, 200, false);
        assertThat(projectedFirst).isEqualTo(200f);
        assertThat(renderer.computeProjectedOffsetPx(1, 400L, 1000L, 600L, 200, false))
                .isEqualTo(200f);
        assertThat(renderer.computeProjectedOffsetPx(1, 0L, 1000L, 600L, 200, false)).isZero();

        // Long.MIN_VALUE and extreme negative overflow route through
        // computeFallbackProjectedOffsetPx.
        assertThat(renderer.computeProjectedOffsetPx(1, Long.MIN_VALUE, 1000L, 600L, 200, false))
                .isZero();
        assertThat(renderer.computeProjectedOffsetPx(1, Long.MIN_VALUE, 1000L, 100L, 200, false))
                .isEqualTo(-50f);
        assertThat(renderer.computeProjectedOffsetPx(1, Long.MIN_VALUE, 1000L, 200L, 200, false))
                .isZero();
        assertThat(
                        renderer.computeProjectedOffsetPx(
                                1, -Long.MAX_VALUE + 50L, 1000L, 600L, 200, false))
                .isZero();

        // Trigger fallback when foreground travel <= 0 or foregroundScrollPx >= foregroundTravel.
        assertThat(renderer.computeProjectedOffsetPx(1, Long.MIN_VALUE, 100L, 600L, 200, false))
                .isZero();
        // Force fallback on huge extents where projection returns false (foregroundExtent =
        // Long.MAX_VALUE).
        assertThat(renderer.computeProjectedOffsetPx(1, 500L, Long.MAX_VALUE, 600L, 200, false))
                .isGreaterThanOrEqualTo(0f);
        assertThat(
                        renderer.computeProjectedOffsetPx(
                                1, Long.MAX_VALUE, Long.MAX_VALUE, 600L, 200, false))
                .isEqualTo(400f);
    }

    @Test
    public void rendererDrawHandlesEmptyTransparentAxisClampingAndTileCap() {
        final DepthBackdropRenderer empty = new DepthBackdropRenderer(Collections.emptyList());
        final RecordingCanvas canvas = new RecordingCanvas();

        assertThatNullPointerException()
                .isThrownBy(() -> empty.draw(null, 200, 200, 0L, true, false));
        empty.draw(canvas, 0, 200, 0L, true, false);
        empty.draw(canvas, 200, 0, 0L, true, false);
        empty.draw(canvas, 200, 200, 0L, true, false);
        assertThat(canvas.mRects).isEmpty();

        final DepthBackdropLayer invisible = new DepthBackdropLayer(0.5f, 40f, 0, 0);
        final DepthBackdropLayer primaryOnly = new DepthBackdropLayer(0.5f, 100f, 0xFF111111, 0);
        final DepthBackdropLayer accentOnly = new DepthBackdropLayer(0.5f, 100f, 0, 0xFF222222);
        final DepthBackdropLayer tinySpan =
                new DepthBackdropLayer(1f, 0.01f, 0xFF333333, 0xFF444444);

        final DepthBackdropRenderer renderer =
                new DepthBackdropRenderer(
                        Arrays.asList(invisible, primaryOnly, accentOnly, tinySpan));

        // Vertical draw with non-zero phase so first band clips below 0 and tinySpan caps steps.
        renderer.draw(canvas, 120, 240, 120L, true, false);
        assertThat(canvas.mRects).isNotEmpty();
        assertThat(canvas.mColors).doesNotContain(0);

        // Horizontal draw with reducedMotion = true.
        canvas.clear();
        renderer.draw(canvas, 240, 120, 120L, false, true);
        assertThat(canvas.mRects).isNotEmpty();
        assertThat(canvas.mRects.get(0).bottom).isEqualTo(120f);
    }

    private static final class RecordingCanvas extends Canvas {
        final List<RectF> mRects = new ArrayList<>();
        final List<Integer> mColors = new ArrayList<>();

        @Override
        public void drawRect(final RectF rect, final Paint paint) {
            mRects.add(new RectF(rect));
            mColors.add(paint.getColor());
        }

        void clear() {
            mRects.clear();
            mColors.clear();
        }
    }
}
