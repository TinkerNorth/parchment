// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.graphics.Rect;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Map;
import java.util.TreeMap;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/** Checks the visible result of the last drag, both resizes and the separate append. */
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w411dp-h914dp-420dpi")
public final class GridScrollEndTest {
    private static final int WIDTH = 1080;
    private static final int HEIGHT = 2400;
    private static final int NARROW = 840;
    private static final int STEPS = 180;
    private static final int TRAVEL = 47;

    @Test
    public void masonryReturnsEveryPhotoToItsScrollEndpointBeforeAppend() {
        checkEndpoint("masonry");
    }

    @Test
    public void justifiedReturnsEveryPhotoToItsScrollEndpointBeforeAppend() {
        checkEndpoint("justified");
    }

    private static void checkEndpoint(final String arm) {
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class)) {
            controller.setup();
            final Activity activity = controller.get();
            final FrameLayout screen = new FrameLayout(activity);
            activity.setContentView(screen);
            checkMounted(arm, screen);
        }
    }

    private static void checkMounted(final String arm, final FrameLayout screen) {
        final ViewsGridWorkload scenario = new ViewsGridWorkload(arm);
        scenario.install(screen);
        layout(screen);
        final AbstractAdapterView<?, ?> grid = (AbstractAdapterView<?, ?>) screen.getChildAt(0);
        assertThat(scenario.ready()).isTrue();
        for (int step = 1; step <= STEPS; step++) {
            final Map<Long, Rect> before = visible(grid);
            advance(scenario, screen, step);
            assertThat(grid.getWidth()).isEqualTo(WIDTH);
            assertThat(grid.getScrollOffsetPixels()).isEqualTo((long) step * TRAVEL);
            checkTravel(before, visible(grid));
        }
        final Map<Long, Rect> endpoint = visible(grid);
        final long anchor = grid.getFirstVisiblePosition();
        assertThat(endpoint).containsKey(anchor);
        layout(screen);
        assertThat(visible(grid)).isEqualTo(endpoint);
        advance(scenario, screen, STEPS + 1);
        assertThat(grid.getWidth()).isEqualTo(NARROW);
        final Map<Long, Rect> narrow = visible(grid);
        assertThat(narrow).containsKey(anchor);
        assertThat(narrow.get(anchor).top).isEqualTo(endpoint.get(anchor).top);
        assertThat(narrow.get(anchor).width()).isLessThan(endpoint.get(anchor).width());
        advance(scenario, screen, STEPS + 2);
        assertThat(grid.getWidth()).isEqualTo(WIDTH);
        assertThat(grid.getCount()).isEqualTo(10000);
        assertThat(grid.getScrollOffsetPixels()).isEqualTo((long) STEPS * TRAVEL);
        assertThat(visible(grid)).as("wide again").isEqualTo(endpoint);
        advance(scenario, screen, STEPS + 3);
        assertThat(grid.getCount()).isEqualTo(11000);
        assertThat(grid.getScrollOffsetPixels()).isEqualTo((long) STEPS * TRAVEL);
        assertThat(visible(grid)).as("append").isEqualTo(endpoint);
        assertThat(scenario.advance(STEPS + 4)).isTrue();
        assertThat(scenario.isValid())
                .as("Workload rejection: %s", scenario.validationDetail())
                .isTrue();
        assertThat(grid.getScrollOffsetPixels()).isEqualTo((long) STEPS * TRAVEL);
        assertThat(visible(grid)).as("complete").isEqualTo(endpoint);
    }

    private static void checkTravel(final Map<Long, Rect> before, final Map<Long, Rect> after) {
        for (final Map.Entry<Long, Rect> tile : before.entrySet()) {
            final Rect shifted = new Rect(tile.getValue());
            shifted.offset(0, -TRAVEL);
            if (shifted.bottom > 0) {
                assertThat(after).containsEntry(tile.getKey(), shifted);
            } else {
                assertThat(after).doesNotContainKey(tile.getKey());
            }
        }
        for (final Map.Entry<Long, Rect> tile : after.entrySet()) {
            if (tile.getValue().top < HEIGHT - TRAVEL) {
                assertThat(before).containsKey(tile.getKey());
            }
        }
    }

    private static Map<Long, Rect> visible(final AbstractAdapterView<?, ?> grid) {
        final Map<Long, Rect> tiles = new TreeMap<>();
        final int count = grid.getChildCount();
        for (int index = 0; index < count; index++) {
            final ViewsCards.Tile view = (ViewsCards.Tile) grid.getChildAt(index);
            final Rect bounds = new Rect();
            view.getHitRect(bounds);
            if (bounds.bottom <= 0 || bounds.top >= HEIGHT) continue;
            assertThat(view.getTranslationX()).isZero();
            assertThat(view.getTranslationY()).isZero();
            assertThat(bounds.left).isGreaterThanOrEqualTo(0);
            assertThat(bounds.right).isLessThanOrEqualTo(grid.getWidth());
            assertThat(bounds.isEmpty()).isFalse();
            final int position = grid.getPositionForView(view);
            assertThat(view.mBoundId).isEqualTo(position);
            final Rect previous = tiles.put(view.mBoundId, bounds);
            assertThat(previous).isNull();
        }
        assertThat(tiles).isNotEmpty();
        return tiles;
    }

    private static void advance(
            final ViewsGridWorkload scenario, final FrameLayout screen, final int tick) {
        assertThat(scenario.advance(tick)).isFalse();
        layout(screen);
    }

    private static void layout(final FrameLayout screen) {
        final int width = View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY);
        final int height = View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY);
        screen.measure(width, height);
        screen.layout(0, 0, WIDTH, HEIGHT);
    }
}
