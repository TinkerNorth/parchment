// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import java.time.Duration;
import mobi.parchment.sample.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w560dp-h320dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class GalleryViewportTest {
    @Test
    public void landscapeAtLargeTypeLeavesRoomToSwipeTheDispatches() {
        assertViewport(
                DispatchesActivity.class,
                R.id.dispatches_older,
                R.id.dispatches_receive,
                R.id.dispatches_latest);
    }

    @Test
    public void landscapeAtLargeTypeLeavesRoomToSwipeTheMotionDemo() {
        assertViewport(MotionActivity.class);
    }

    @Test
    public void landscapeAtLargeTypeLeavesRoomToSwipeTheSurvey() {
        assertViewport(
                SurveyIndexActivity.class, R.id.survey_start, R.id.survey_jump, R.id.survey_swap);
    }

    @Test
    public void landscapeAtLargeTypeLeavesRoomToSwipeTheSelection() {
        assertViewport(PrintSelectionActivity.class);
    }

    private static <T extends Activity> void assertViewport(
            final Class<T> activity, final int... actions) {
        RuntimeEnvironment.setFontScale(2f);
        final ActivityController<T> screen = Robolectric.buildActivity(activity).setup();
        try {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            final View gallery = screen.get().findViewById(R.id.parchment_view);
            assertThat(gallery.getHeight()).isGreaterThanOrEqualTo(80);
            assertThat(gallery.getWidth()).isGreaterThanOrEqualTo(240);
            for (final int id : actions) {
                final TextView action = screen.get().findViewById(id);
                assertThat(action.getLineCount())
                        .as("%s fits without splitting", action.getText())
                        .isEqualTo(1);
            }
        } finally {
            screen.pause().stop().destroy();
        }
    }
}
