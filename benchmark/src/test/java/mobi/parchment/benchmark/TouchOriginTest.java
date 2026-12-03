// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import android.graphics.Insets;
import android.graphics.Rect;
import android.view.WindowInsets;
import android.view.WindowMetrics;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class TouchOriginTest {
    @Test
    public void narrowGestureNavigationWindowKeepsDownOutsideTheBackGestureRegion() {
        final int[] origin = {30, 542};
        TouchInjector.positionStart(origin, 480, 128, window(0, 0, 540, 1212, 78, 0, 78, 0), 21);
        assertThat(origin).containsExactly(452, 606);
    }

    @Test
    public void wideWindowKeepsTheMeasuredPixelOrigin() {
        final int[] origin = {300, 1148};
        TouchInjector.positionStart(origin, 480, 128, window(0, 0, 1080, 2424, 78, 0, 78, 0), 21);
        assertThat(origin).containsExactly(770, 1212);
    }

    @Test
    public void noSystemGesturesKeepTheOriginalNarrowOrigin() {
        final int[] origin = {30, 542};
        TouchInjector.positionStart(origin, 480, 128, window(0, 0, 540, 1212, 0, 0, 0, 0), 21);
        assertThat(origin).containsExactly(500, 606);
    }

    @Test
    public void offsetWindowClipsTheWidgetAndLeavesTheFixedTravelInsideIt() {
        final int[] origin = {85, 160};
        // The visible widget begins at x=100. Only x=223..225 can fit a 123px drag.
        TouchInjector.positionStart(
                origin, 480, 128, window(100, 200, 490, 962, 60, 40, 264, 0), 21);
        assertThat(origin).containsExactly(223, 240);
    }

    @Test(expected = IllegalStateException.class)
    public void aWindowWithoutRoomForTheFixedGestureFailsBeforeInjection() {
        final int[] origin = {0, 0};
        TouchInjector.positionStart(origin, 480, 128, window(0, 0, 170, 400, 70, 0, 55, 0), 21);
    }

    private static WindowMetrics window(
            final int left,
            final int top,
            final int right,
            final int bottom,
            final int insetLeft,
            final int insetTop,
            final int insetRight,
            final int insetBottom) {
        final WindowInsets insets =
                new WindowInsets.Builder()
                        .setInsets(
                                WindowInsets.Type.systemGestures(),
                                Insets.of(insetLeft, insetTop, insetRight, insetBottom))
                        .build();
        return new WindowMetrics(new Rect(left, top, right, bottom), insets, 2.625f);
    }
}
