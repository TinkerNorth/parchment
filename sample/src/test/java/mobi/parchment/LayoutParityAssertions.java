// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/**
 * Shared layout-compiler parity assertions for {@code :sample} unit tests verifying compiled view
 * factories against XML-inflated rows.
 */
public final class LayoutParityAssertions {

    private LayoutParityAssertions() {}

    /** Asserts exact {@link ViewGroup.LayoutParams} class, size, gravity, weight, and margins. */
    public static void assertSameLayoutParams(final View compiled, final View inflated) {
        assertSameLayoutParams(compiled, inflated, true);
    }

    /**
     * Asserts {@link ViewGroup.LayoutParams} width, height, gravity, weight, and margins, with
     * optional exact {@link Class} equality.
     */
    public static void assertSameLayoutParams(
            final View compiled, final View inflated, final boolean exactClass) {
        final ViewGroup.LayoutParams compiledLp = compiled.getLayoutParams();
        final ViewGroup.LayoutParams inflatedLp = inflated.getLayoutParams();
        assertThat(compiledLp).isNotNull();
        assertThat(inflatedLp).isNotNull();
        if (exactClass) {
            assertThat(compiledLp.getClass()).isEqualTo(inflatedLp.getClass());
        }
        assertThat(compiledLp.width).isEqualTo(inflatedLp.width);
        assertThat(compiledLp.height).isEqualTo(inflatedLp.height);
        if (inflatedLp instanceof LinearLayout.LayoutParams) {
            final LinearLayout.LayoutParams compiledLinear = (LinearLayout.LayoutParams) compiledLp;
            final LinearLayout.LayoutParams inflatedLinear = (LinearLayout.LayoutParams) inflatedLp;
            assertThat(compiledLinear.gravity).isEqualTo(inflatedLinear.gravity);
            assertThat(compiledLinear.weight).isEqualTo(inflatedLinear.weight);
        }
        if (inflatedLp instanceof FrameLayout.LayoutParams) {
            final FrameLayout.LayoutParams compiledFrame = (FrameLayout.LayoutParams) compiledLp;
            final FrameLayout.LayoutParams inflatedFrame = (FrameLayout.LayoutParams) inflatedLp;
            assertThat(compiledFrame.gravity).isEqualTo(inflatedFrame.gravity);
        }
        if (inflatedLp instanceof ViewGroup.MarginLayoutParams) {
            final ViewGroup.MarginLayoutParams compiledMargins =
                    (ViewGroup.MarginLayoutParams) compiledLp;
            final ViewGroup.MarginLayoutParams inflatedMargins =
                    (ViewGroup.MarginLayoutParams) inflatedLp;
            assertThat(compiledMargins.leftMargin).isEqualTo(inflatedMargins.leftMargin);
            assertThat(compiledMargins.topMargin).isEqualTo(inflatedMargins.topMargin);
            assertThat(compiledMargins.rightMargin).isEqualTo(inflatedMargins.rightMargin);
            assertThat(compiledMargins.bottomMargin).isEqualTo(inflatedMargins.bottomMargin);
        }
    }

    /** Asserts all four physical padding edges match between compiled and inflated views. */
    public static void assertSamePaddings(final View compiled, final View inflated) {
        assertThat(compiled.getPaddingLeft()).isEqualTo(inflated.getPaddingLeft());
        assertThat(compiled.getPaddingTop()).isEqualTo(inflated.getPaddingTop());
        assertThat(compiled.getPaddingRight()).isEqualTo(inflated.getPaddingRight());
        assertThat(compiled.getPaddingBottom()).isEqualTo(inflated.getPaddingBottom());
    }

    /** Renders a laid-out {@link View} into a fresh {@link Bitmap.Config#ARGB_8888} bitmap. */
    public static Bitmap drawToBitmap(final View view) {
        final Bitmap bitmap =
                Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        view.draw(canvas);
        return bitmap;
    }

    /** Returns {@code true} when {@code bitmap} contains at least two distinct non-zero pixels. */
    public static boolean hasNonBlankPixels(final Bitmap bitmap) {
        int first = 0;
        boolean sawNonZero = false;
        for (int y = 0; y < bitmap.getHeight(); y++) {
            for (int x = 0; x < bitmap.getWidth(); x++) {
                final int pixel = bitmap.getPixel(x, y);
                if (pixel != 0) {
                    if (!sawNonZero) {
                        first = pixel;
                        sawNonZero = true;
                    } else if (pixel != first) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
