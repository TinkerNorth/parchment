// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.view.View;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.Arrays;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleGridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "420dpi")
public class SnapSettleCircularPatternFlingTest extends SnapSettleTestSupport {

    @Test
    public void circularPatternFling_landsAcrossTheSeamOnTheDistanceBasedSnapCurve() {
        final int width = 192;
        final int height = 128;
        final int count = 1200;
        final int lastPage = count - 3;
        final SettleGridPatternView view =
                (SettleGridPatternView)
                        View.inflate(mActivity, R.layout.settle_grid_pattern_carousel, null);
        view.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 2, 2),
                        new GridPatternItemDefinition(0, 2, 1, 1),
                        new GridPatternItemDefinition(1, 2, 1, 1)));
        view.setAdapter(new StretchAdapter(mActivity, count));
        mContent.addView(view, new FrameLayout.LayoutParams(width, height));
        layoutAtSize(view, width, height);
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        view.setOnItemSelectedListener(selections);
        view.setSelection(lastPage);
        layoutAtSize(view, width, height);
        assertThat(leftOfPosition(view, lastPage)).isZero();
        assertThat(selections.mPositions).containsExactly(lastPage);

        final int velocity = -2402;
        final ScrollAnimator flight = new ScrollAnimator(mActivity, false);
        flight.flingBy(velocity, 0);
        final int naturalEnd = flight.getFinalOffset();
        final int adjustment = view.getLayoutManager().getFlingSnapAdjustment(view, naturalEnd);
        final int target = naturalEnd + adjustment;
        assertThat(target).isEqualTo(-2 * width);
        final ScrollAnimator landing = new ScrollAnimator(mActivity, false);
        landing.snapTo(target);
        assertThat(landing.getDuration()).isLessThan(flight.getDuration());

        final RecordingScrollListener scroll = new RecordingScrollListener();
        view.setOnScrollListener(scroll);
        final ChildTouchGestureListener gesture = view.getGestureListener();
        gesture.onDown(down());
        gesture.onFling(down(), moveBy(DRAG_DISTANCE), velocity, 0);
        gesture.onUp();
        final int half = landing.getDuration() / 2;
        ShadowSystemClock.advanceBy(Duration.ofMillis(half));
        landing.computeScrollOffset();
        layoutAtSize(view, width, height);
        assertThat(gesture.getState()).isEqualTo(AdapterAnimator.State.flinging);
        assertThat(view.getLayoutManager().getFrameDisplacement())
                .isEqualTo(landing.getCurrrentOffset());

        // The rounded page can already be flush while the deceleration is still running.
        // Keep driving those zero-displacement frames through the actual end of the curve.
        final int duration = landing.getDuration();
        final int tail = duration - duration / 8;
        int remaining = leftOfPosition(view, 3);
        int previous = half;
        boolean flushWhileSettling = false;
        for (int elapsed = tail; elapsed <= duration; elapsed++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(elapsed - previous));
            previous = elapsed;
            layoutAtSize(view, width, height);
            final int left = leftOfPosition(view, 3);
            assertThat(left).as("remaining at %d ms", elapsed).isBetween(0, remaining);
            final double timeLeft = (double) (duration - elapsed) / duration;
            assertThat(left).isEqualTo((int) Math.round(-target * timeLeft * timeLeft));
            assertThat(view.getLayoutManager().getFrameDisplacement()).isEqualTo(left - remaining);
            remaining = left;
            if (elapsed < duration) {
                assertThat(gesture.getState()).isEqualTo(AdapterAnimator.State.flinging);
                assertThat(scroll.mStates).containsExactly(ScrollState.settling);
                if (left == 0) flushWhileSettling = true;
            }
        }
        assertThat(flushWhileSettling).isTrue();
        assertThat(remaining).isZero();
        assertThat(gesture.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(scroll.mStates).containsExactly(ScrollState.settling, ScrollState.idle);
        assertThat(selections.mPositions).containsExactly(lastPage);

        ShadowSystemClock.advanceBy(Duration.ofMillis(ONE_FRAME));
        layoutAtSize(view, width, height);
        assertThat(gesture.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(leftOfPosition(view, 3)).isZero();
        assertThat(scroll.mStates).containsExactly(ScrollState.settling, ScrollState.idle);
        assertThat(scroll.mDisplacements).are(new IsNegative());
        int delivered = 0;
        for (final int delta : scroll.mDisplacements) delivered += delta;
        assertThat(delivered).isEqualTo(target);
        assertThat(selections.mPositions).containsExactly(lastPage);
    }
}
