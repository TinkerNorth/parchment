// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** Checks every drag step, both resizes and the separate append. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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
        final GridDraws draws = new GridDraws(screen, grid);
        Map<Long, Rect> tiles = draws.record();
        for (int step = 1; step <= STEPS; step++) {
            final Map<Long, Rect> before = tiles;
            advance(scenario, screen, step);
            assertThat(grid.getWidth()).isEqualTo(WIDTH);
            assertThat(grid.getScrollOffsetPixels()).isEqualTo((long) step * TRAVEL);
            tiles = draws.record();
            checkTravel(before, tiles);
        }
        final Map<Long, Rect> endpoint = tiles;
        final long anchor = grid.getFirstVisiblePosition();
        assertThat(endpoint).containsKey(anchor);
        layout(screen);
        assertThat(draws.record()).isEqualTo(endpoint);
        advance(scenario, screen, STEPS + 1);
        assertThat(grid.getWidth()).isEqualTo(NARROW);
        final Map<Long, Rect> narrow = draws.record();
        assertThat(narrow).containsKey(anchor);
        assertThat(narrow.get(anchor).top).isEqualTo(endpoint.get(anchor).top);
        assertThat(narrow.get(anchor).width()).isLessThan(endpoint.get(anchor).width());
        advance(scenario, screen, STEPS + 2);
        assertThat(grid.getWidth()).isEqualTo(WIDTH);
        assertThat(grid.getCount()).isEqualTo(10000);
        assertThat(grid.getScrollOffsetPixels()).isEqualTo((long) STEPS * TRAVEL);
        assertThat(draws.record()).as("wide again").isEqualTo(endpoint);
        advance(scenario, screen, STEPS + 3);
        assertThat(grid.getCount()).isEqualTo(11000);
        assertThat(grid.getScrollOffsetPixels()).isEqualTo((long) STEPS * TRAVEL);
        assertThat(draws.record()).as("append").isEqualTo(endpoint);
        assertThat(scenario.advance(STEPS + 4)).isTrue();
        assertThat(scenario.isValid())
                .as("Workload rejection: %s", scenario.validationDetail())
                .isTrue();
        assertThat(grid.getScrollOffsetPixels()).isEqualTo((long) STEPS * TRAVEL);
        assertThat(draws.record()).as("complete").isEqualTo(endpoint);
    }

    private static final class GridDraws {
        // ViewsCards binds solid fills by stable ID, even when reusing a tile.
        private static final int[] COLORS = {0xff185779, 0xff277e82, 0xffc4683f, 0xff803248};
        private final FrameLayout mScreen;
        private final AbstractAdapterView<?, ?> mGrid;
        private final Bitmap mBitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        private final Canvas mCanvas = new Canvas(mBitmap);
        private final int[] mExpected = new int[WIDTH * HEIGHT];
        private final int[] mActual = new int[WIDTH * HEIGHT];
        private int mDraw;

        GridDraws(final FrameLayout screen, final AbstractAdapterView<?, ?> grid) {
            mScreen = screen;
            mGrid = grid;
        }

        Map<Long, Rect> record() {
            mDraw++;
            mBitmap.eraseColor(0);
            mScreen.draw(mCanvas);
            mBitmap.getPixels(mActual, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
            final Map<Long, Rect> tiles = visible(mGrid);
            Arrays.fill(mExpected, 0);
            int left = WIDTH;
            int right = 0;
            for (final Map.Entry<Long, Rect> tile : tiles.entrySet()) {
                final Rect bounds = tile.getValue();
                final int color = COLORS[tile.getKey().intValue() % COLORS.length];
                left = Math.min(left, bounds.left);
                right = Math.max(right, bounds.right);
                for (int y = Math.max(0, bounds.top); y < Math.min(HEIGHT, bounds.bottom); y++) {
                    final int row = y * WIDTH;
                    Arrays.fill(mExpected, row + bounds.left, row + bounds.right, color);
                }
            }
            assertThat(left).isZero();
            assertThat(right).isEqualTo(mGrid.getWidth());
            final int index = Arrays.mismatch(mExpected, mActual);
            if (index >= 0) {
                assertThat(mActual[index])
                        .as("draw %s, pixel (%s, %s)", mDraw, index % WIDTH, index / WIDTH)
                        .isEqualTo(mExpected[index]);
            }
            return tiles;
        }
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
