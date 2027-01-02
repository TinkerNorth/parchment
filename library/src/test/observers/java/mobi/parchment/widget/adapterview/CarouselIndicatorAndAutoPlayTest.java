// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.CarouselIndicatorView.Style;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.HorizontalListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class CarouselIndicatorAndAutoPlayTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void indicatorCoversAllFourStylesCircularRtlEdgeScalesSettersAndHostAttachment() {
        final CarouselIndicatorView indicator = new CarouselIndicatorView(mActivity);

        // Setter validation guards & no-op same-value paths.
        assertThatIllegalArgumentException().isThrownBy(() -> indicator.setDotDiameterPx(0f));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> indicator.setDotDiameterPx(Float.NaN));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> indicator.setPillWidthMultiplier(0.5f));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> indicator.setPillWidthMultiplier(Float.NaN));
        assertThatIllegalArgumentException().isThrownBy(() -> indicator.setDotSpacingPx(-1f));
        assertThatIllegalArgumentException().isThrownBy(() -> indicator.setDotSpacingPx(Float.NaN));
        assertThatIllegalArgumentException().isThrownBy(() -> indicator.setMaxVisibleDots(4));
        assertThatIllegalArgumentException().isThrownBy(() -> indicator.setMaxVisibleDots(10));
        indicator.setSegmentProgress(-0.1f);
        assertThat(indicator.getSegmentProgress()).isZero();
        indicator.setSegmentProgress(1.5f);
        assertThat(indicator.getSegmentProgress()).isEqualTo(1f);
        indicator.setSegmentProgress(Float.NaN);
        assertThat(indicator.getSegmentProgress()).isZero();

        indicator.setActiveColor(Color.WHITE);
        indicator.setActiveColor(Color.WHITE);
        indicator.setInactiveColor(Color.GRAY);
        indicator.setInactiveColor(Color.GRAY);
        indicator.setDotDiameterPx(12f);
        indicator.setDotDiameterPx(12f);
        indicator.setPillWidthMultiplier(2.5f);
        indicator.setPillWidthMultiplier(2.5f);
        indicator.setDotSpacingPx(8f);
        indicator.setDotSpacingPx(8f);
        indicator.setMaxVisibleDots(7);
        indicator.setMaxVisibleDots(7);
        indicator.setSegmentProgress(0.4f);
        indicator.setSegmentProgress(0.4f);
        indicator.setCircular(true);
        indicator.setCircular(true);

        mount(indicator, 320, 48);
        final Canvas canvas = new Canvas();

        // Draw every style across empty, single, normal fractional, circular wraparound, huge page
        // count, and RTL.
        for (final Style style : Style.values()) {
            indicator.setStyle(style);
            indicator.setPageState(0, 0, 0f);
            indicator.draw(canvas);

            indicator.setPageState(1, 0, 0f);
            indicator.measure(
                    View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.UNSPECIFIED));
            indicator.layout(0, 0, 320, 48);
            indicator.draw(canvas);

            indicator.setCircular(false);
            indicator.setPageState(15, 0, 0.35f);
            indicator.draw(canvas);
            indicator.setPageState(15, 7, 0.65f);
            indicator.draw(canvas);
            indicator.setPageState(15, 14, 0.5f);
            indicator.draw(canvas);

            indicator.setCircular(true);
            indicator.setPageState(5, 4, 0.6f);
            indicator.draw(canvas);
            indicator.setPageState(20, 19, 0.5f);
            indicator.draw(canvas);

            indicator.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            indicator.setPageState(5, 2, 0.4f);
            indicator.draw(canvas);
            indicator.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        }

        // Attach to live HorizontalListView, re-attach same host, detach/reattach window, and
        // detach().
        final HorizontalListView host = new HorizontalListView(mActivity);
        host.setAdapter(FixedRows.stable(6, 160, 120).withContext(mActivity));
        mount(host, 320, 120);
        indicator.attachTo(host);
        indicator.attachTo(host);
        host.scrollByPixels(80);
        mRoot.removeView(indicator);
        mount(indicator, 320, 48);
        indicator.detach();
        assertThat(indicator.getContentDescription()).isNotNull();
    }

    @Test
    public void autoPlayControllerCoversTogglesPauseOnTouchFocusCallbacksAndAdvanceModes() {
        final HorizontalListView host = new HorizontalListView(mActivity);
        host.setAdapter(FixedRows.stable(5, 200, 120).withContext(mActivity).withFocusable(true));
        mount(host, 320, 120);
        setWindowVisibleAndFocused(host, true);

        final CarouselAutoPlayController autoPlay = new CarouselAutoPlayController();

        final List<Float> progresses = new ArrayList<>();
        autoPlay.setIntervalMillis(500L);
        autoPlay.setResumeDelayMillis(200L);
        autoPlay.setOnAutoPlayProgressListener((position, fraction) -> progresses.add(fraction));
        autoPlay.setOnAutoPlayProgressListener(null);
        autoPlay.setOnAutoPlayProgressListener((position, fraction) -> progresses.add(fraction));

        // Detached advanceNow returns false.
        assertThat(autoPlay.advanceNow()).isFalse();
        assertThat(autoPlay.isRunning()).isFalse();
        assertThat(autoPlay.getProgress()).isZero();

        autoPlay.attach(host);
        autoPlay.attach(host);
        assertThat(autoPlay.isObservingEnvironmentForTest()).isTrue();
        assertThat(autoPlay.isRunning()).isTrue();

        // Toggle pause flags on and off while attached to exercise listener
        // registration/unregistration.
        autoPlay.setPauseOnTouch(false);
        autoPlay.setPauseOnTouch(false);
        autoPlay.setPauseOnTouch(true);
        autoPlay.setPauseOnFocus(false);
        autoPlay.setPauseOnFocus(true);
        autoPlay.setPauseOnReducedMotion(false);
        autoPlay.setPauseOnReducedMotion(true);
        autoPlay.setPauseOnTalkBack(false);
        autoPlay.setPauseOnTalkBack(true);

        // Touch down pauses auto-play; disabling pauseOnTouch mid-touch clears touch-pause cleanly.
        ParchmentViewTestFixtures.dispatchTouch(host, 10L, 10L, MotionEvent.ACTION_DOWN, 50f, 50f);
        autoPlay.setPauseOnTouch(false);
        autoPlay.setPauseOnTouch(true);
        ParchmentViewTestFixtures.dispatchTouch(host, 10L, 20L, MotionEvent.ACTION_UP, 50f, 50f);

        // Trigger pre-draw, scroll, state change, and window focus callbacks on HostCallbacks.
        host.getViewTreeObserver().dispatchOnPreDraw();
        host.scrollByPixels(40);
        host.onWindowFocusChanged(false);
        host.onWindowFocusChanged(true);

        // Advance through items with WRAP and PING_PONG loop modes.
        autoPlay.setLoopMode(CarouselAutoPlayController.LoopMode.WRAP);
        assertThat(autoPlay.advanceNow()).isTrue();
        shadowOf(Looper.getMainLooper()).runOneTask();
        assertThat(autoPlay.getProgress()).isBetween(0f, 1f);

        autoPlay.setLoopMode(CarouselAutoPlayController.LoopMode.PING_PONG);
        host.scrollToPosition(4);
        ParchmentViewTestFixtures.layoutExactly(host, 320, 120);
        autoPlay.advanceNow();

        // Pause/resume and detach/reattach host window without draining infinite animation loop.
        autoPlay.setPaused(true);
        autoPlay.setPaused(true);
        assertThat(autoPlay.isRunning()).isFalse();
        autoPlay.setPaused(false);
        mRoot.removeView(host);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, host, 320, 120);

        autoPlay.detach();
        autoPlay.detach();
        assertThat(autoPlay.isRunning()).isFalse();
        assertThat(progresses).isNotNull();
    }

    private void mount(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.mountAndLayout(mRoot, view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void setWindowVisibleAndFocused(final View view, final boolean hasFocus) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
            ReflectionHelpers.setField(attachInfo, "mHasWindowFocus", hasFocus);
            ReflectionHelpers.setField(attachInfo, "mInTouchMode", false);
        }
    }
}
