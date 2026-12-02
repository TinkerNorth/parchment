// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import java.time.Duration;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowLog;

@RunWith(RobolectricTestRunner.class)
public final class TouchTrialTest {
    @Test
    public void parchmentDragCrossesSlopBeforeTheMeasuredNinetySixPixels() {
        exercise(false, false, false);
    }

    @Test
    public void recyclerViewDragCrossesSlopBeforeTheMeasuredNinetySixPixels() {
        exercise(true, false, false);
    }

    @Test
    public void nestedParchmentReversalReturnsOnlyTheTargetCarouselToItsStartingPosition() {
        exercise(false, true, true);
    }

    @Test
    public void nestedRecyclerViewReversalReturnsOnlyTheTargetCarouselToItsStartingPosition() {
        exercise(true, true, true);
    }

    @Test
    public void activityRecordsMatchedNestedMotionForBothEngines() throws JSONException {
        for (final String engine : new String[] {"parchment", "recycler"}) {
            final JSONObject result = runActivity(engine, "nestedTouchReverse", true);
            assertThat(result.getInt("start_px")).isEqualTo((Cards.COUNT - 3) * Cards.UNIT);
            assertThat(result.getInt("end_px")).isEqualTo(result.getInt("start_px"));
            assertThat(result.getInt("turn_px")).isEqualTo(result.getInt("start_px") + 96);
            assertThat(result.getInt("travel_px")).isEqualTo(192);
            assertThat(result.getInt("sibling_travel_px")).isZero();
            assertThat(result.getInt("parent_travel_px")).isZero();
        }
    }

    @Test
    public void activityRecordsForwardAndReversingListDragsForBothEngines() throws JSONException {
        for (final String engine : new String[] {"parchment", "recycler"}) {
            for (final String workload : new String[] {"touchDrag", "touchReverse"}) {
                final JSONObject result = runActivity(engine, workload, false);
                final boolean reverse = workload.equals("touchReverse");
                assertThat(result.getInt("prime_travel_px")).isPositive();
                assertThat(result.getInt("turn_px")).isEqualTo(96);
                assertThat(result.getInt("end_px"))
                        .as(result.toString())
                        .isEqualTo(reverse ? 0 : 96);
                assertThat(result.getInt("travel_px")).isEqualTo(reverse ? 192 : 96);
            }
        }
    }

    private JSONObject runActivity(
            final String engine, final String workload, final boolean pattern)
            throws JSONException {
        final Intent intent =
                new Intent(RuntimeEnvironment.getApplication(), BenchmarkActivity.class);
        intent.putExtra("engine", engine);
        intent.putExtra("workload", workload);
        intent.putExtra("pattern", pattern);
        intent.putExtra("token", engine);
        ShadowLog.clear();
        Robolectric.buildActivity(BenchmarkActivity.class, intent).setup().visible();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5));
        final String prefix = "RESULT " + engine + " ";
        for (final ShadowLog.LogItem log : ShadowLog.getLogsForTag("ParchmentBench")) {
            if (log.msg.startsWith(prefix))
                return new JSONObject(log.msg.substring(prefix.length()));
            if (log.throwable != null) throw new AssertionError(log.msg, log.throwable);
        }
        throw new AssertionError("Missing result for " + engine);
    }

    private void exercise(final boolean androidX, final boolean pattern, final boolean reverse) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        final Surface target = create(activity, androidX, pattern);
        final Surface sibling = pattern ? create(activity, androidX, true) : null;
        final TouchTrial touch = new TouchTrial(target, sibling, reverse);
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final int width = pattern ? Cards.PAGE : 480;
        host.addView(touch.view(), width, touch.height());
        final int w = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int h = View.MeasureSpec.makeMeasureSpec(touch.height(), View.MeasureSpec.EXACTLY);
        host.measure(w, h);
        host.layout(0, 0, width, touch.height());
        if (pattern) target.jump(Cards.COUNT - 3);
        frame();
        host.measure(w, h);
        host.layout(0, 0, width, touch.height());
        final int initial = target.offset();
        touch.down();
        frame();
        touch.crossSlop();
        assertThat(target.offset()).isEqualTo(initial + 6);
        frame();
        touch.advance();
        assertThat(target.offset()).isEqualTo(initial + 12);
        frame();
        touch.align();
        frame();
        assertThat(touch.mPrimeTravel).isEqualTo(12);
        assertThat(target.offset()).isEqualTo(initial);
        final int steps = reverse ? 32 : 16;
        for (int step = 0; step < steps; step++) {
            touch.step(step);
            frame();
            if (step == 15)
                assertThat(target.offset()).isEqualTo((initial + 96) % (Cards.COUNT * Cards.UNIT));
        }
        frame();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300));
        touch.step(steps);
        frame();
        assertThat(target.offset()).isEqualTo(reverse ? initial : initial + 96);
        target.checkGeometry();
        if (sibling != null) {
            sibling.checkGeometry();
            assertThat(touch.mSiblingTravel).isZero();
            assertThat(touch.mParentTravel).isZero();
        }
    }

    private static Surface create(
            final Activity activity, final boolean androidX, final boolean pattern) {
        final Cards cards = new Cards(pattern);
        return androidX
                ? new Surface.AndroidX(activity, cards)
                : new Surface.Parchment(activity, cards, 2, 1);
    }

    private static void frame() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
    }
}
