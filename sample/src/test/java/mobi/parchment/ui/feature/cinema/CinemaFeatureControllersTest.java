// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.cinema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import mobi.parchment.CoastalCinemaActivity;
import mobi.parchment.data.CinemaClip;
import mobi.parchment.domain.cinema.CinemaFeedState;
import mobi.parchment.domain.cinema.CinemaPlaybackSnapshot;
import mobi.parchment.domain.cinema.CinemaSeekCoalescer;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.fakes.RoboMenu;
import org.robolectric.fakes.RoboMenuItem;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "en-rUS-w393dp-h851dp-port-mdpi")
public final class CinemaFeatureControllersTest {

    @Test
    public void cinemaAdapterCoversXmlFallbackNullAndEmptyMutationsEligibilityAndBadges() {
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            final CinemaAdapter adapter = new CinemaAdapter(activity.getResources(), null);
            assertThat(adapter.hasStableIds()).isTrue();
            assertThat(adapter.isEligibleForPlayback(-1)).isFalse();
            assertThat(adapter.isEligibleForPlayback(0)).isFalse();
            assertThat(adapter.getClipOrNull(-1)).isNull();
            assertThat(adapter.getClipOrNull(0)).isNull();

            // Null/empty inputs are safe no-ops.
            adapter.setClips(null);
            adapter.appendClips(null);
            adapter.appendClips(Collections.emptyList());
            assertThat(adapter.getCount()).isZero();

            final List<CinemaClip> page =
                    CinemaClip.createPage(
                            activity.getResources(), 1, 1L, CinemaClip.INITIAL_PAGE_SIZE);
            adapter.setClips(page);
            assertThat(adapter.isEligibleForPlayback(0)).isTrue();
            assertThat(adapter.isEligibleForPlayback(3)).isFalse();
            assertThat(adapter.getClipOrNull(0)).isSameAs(page.get(0));
            assertThat(adapter.getClipOrNull(page.size())).isNull();

            // XML inflation fallback creates and binds clip rows cleanly.
            final ListView<CinemaAdapter> list = new ListView<>(activity);
            list.setAdapter(adapter);
            final FrameLayout parent = new FrameLayout(activity);
            final View row = adapter.getView(0, null, parent);
            assertThat(row.getClipToOutline()).isTrue();
            assertThat(row.<TextView>findViewById(R.id.cinema_row_title).getText().toString())
                    .isEqualTo(page.get(0).getTitle());

            // Update playback focus across PLAYING, FAST_SCROLL, NEXT, READY, and unchanged no-op.
            final CinemaPlaybackSnapshot fastScroll =
                    new CinemaPlaybackSnapshot(
                            CinemaFeedState.READY, false, false, true, 0, 1, 1, 1);
            adapter.updatePlaybackFocus(list, fastScroll);
            adapter.updatePlaybackFocus(list, fastScroll);
            final View fastRow = adapter.getView(0, row, parent);
            assertThat(fastRow.<TextView>findViewById(R.id.cinema_row_badge).getText().toString())
                    .isEqualTo(activity.getString(R.string.cinema_badge_fast_scroll));
            final View nextRow = adapter.getView(1, null, parent);
            assertThat(nextRow.<TextView>findViewById(R.id.cinema_row_badge).getText().toString())
                    .isEqualTo(activity.getString(R.string.cinema_badge_next));
            final View readyRow = adapter.getView(2, null, parent);
            assertThat(readyRow.<TextView>findViewById(R.id.cinema_row_badge).getText().toString())
                    .isEqualTo(activity.getString(R.string.cinema_badge_ready));
        }
    }

    @Test
    public void cinemaKeyHandlerAndControllerCoverRepeatsButtonFocusScrollFlushAndStates() {
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).create()) {
            final Activity activity = host.get();
            activity.setContentView(R.layout.activity_coastal_cinema);
            host.start().resume().visible();
            final AsyncPoolWarmer warmer = new AsyncPoolWarmer(activity);
            final CoastalCinemaController controller =
                    new CoastalCinemaController(activity, warmer, false, null, null);
            try {
                shadowOf(Looper.getMainLooper()).idle();

                // Repeat media/gamepad keys are consumed without state mutation.
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                                        repeat(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)))
                        .isTrue();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                                        repeat(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)))
                        .isTrue();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_MEDIA_REWIND,
                                        repeat(KeyEvent.KEYCODE_MEDIA_REWIND)))
                        .isTrue();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_X,
                                        repeat(KeyEvent.KEYCODE_BUTTON_X)))
                        .isTrue();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_Y,
                                        repeat(KeyEvent.KEYCODE_BUTTON_Y)))
                        .isTrue();
                assertThat(controller.isManuallyPaused()).isFalse();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_MENU, down(KeyEvent.KEYCODE_MENU)))
                        .isFalse();

                // BUTTON_A returns false when focus is on a Button, toggles play/pause otherwise.
                final Button seekBtn = activity.findViewById(R.id.cinema_seek_15);
                seekBtn.setFocusableInTouchMode(true);
                assertThat(seekBtn.requestFocus()).isTrue();
                shadowOf(activity).setCurrentFocus(seekBtn);
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_A, down(KeyEvent.KEYCODE_BUTTON_A)))
                        .isFalse();

                final View list = activity.findViewById(R.id.parchment_view);
                list.setFocusableInTouchMode(true);
                assertThat(list.requestFocus()).isTrue();
                shadowOf(activity).setCurrentFocus(list);
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_A,
                                        repeat(KeyEvent.KEYCODE_BUTTON_A)))
                        .isTrue();
                assertThat(controller.isManuallyPaused()).isFalse();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_A, down(KeyEvent.KEYCODE_BUTTON_A)))
                        .isTrue();
                assertThat(controller.isManuallyPaused()).isTrue();

                // Fast-forward twice adds onto pending seek; L1 flushes, second L1 replaces source.
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                                        down(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)))
                        .isTrue();
                assertThat(controller.seekCoalescer().getPendingPositionMs()).isEqualTo(30_000L);
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_R1,
                                        down(KeyEvent.KEYCODE_BUTTON_R1)))
                        .isTrue();
                assertThat(controller.seekCoalescer().getPendingPositionMs()).isEqualTo(60_000L);
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_L1,
                                        down(KeyEvent.KEYCODE_BUTTON_L1)))
                        .isTrue();
                assertThat(controller.seekCoalescer().getAppliedPositionMs()).isEqualTo(60_000L);
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_L1,
                                        down(KeyEvent.KEYCODE_BUTTON_L1)))
                        .isTrue();
                assertThat(controller.seekCoalescer().getSourceGeneration()).isEqualTo(1);

                // Scroll state change to idle without prior scroll is a no-op; after scrolling
                // it flushes pending seek.
                controller.onScrollStateChanged(ScrollState.idle);
                controller.seekCoalescer().requestSeek(15_000L);
                controller.onScrollStateChanged(ScrollState.dragging);
                controller.onScrollStateChanged(ScrollState.idle);
                assertThat(controller.seekCoalescer().getAppliedPositionMs()).isEqualTo(15_000L);
                // Second scroll-to-idle with no pending seek does not fail.
                controller.onScrollStateChanged(ScrollState.settling);
                controller.onScrollStateChanged(ScrollState.idle);

                // Fast-scroll focus callback renders fast-scroll status and badge.
                controller.onPlaybackFocusChanged(0, 1, true);
                final TextView status = activity.findViewById(R.id.cinema_status);
                assertThat(status.getText().toString()).contains("FAST SCROLL");

                // Clear playlist button + unknown action id + next page from EMPTY restores feed.
                controller.onActionClick(999_999);
                controller.onActionClick(R.id.cinema_clear_playlist);
                assertThat(controller.adapter().getCount()).isZero();
                // Playback focus callbacks while EMPTY are ignored.
                controller.onPlaybackFocusChanged(0, 1, false);
                controller.onActionClick(R.id.cinema_next_page);
                assertThat(controller.adapter().getCount()).isEqualTo(CinemaClip.INITIAL_PAGE_SIZE);

                // Error state blocks next-page when offline is off, and toggling offline recovers.
                controller.onActionClick(R.id.cinema_simulate_error);
                final int countBefore = controller.adapter().getCount();
                controller.onActionClick(R.id.cinema_next_page);
                assertThat(controller.adapter().getCount()).isEqualTo(countBefore);
                controller.adapter().clearClips();
                final CheckBox offline = activity.findViewById(R.id.cinema_offline);
                offline.performClick();
                assertThat(controller.adapter().getCount()).isEqualTo(CinemaClip.INITIAL_PAGE_SIZE);

                // Double close is idempotent and teardown state reflects closed session.
                controller.close();
                controller.close();
                assertThat(controller.isTornDown()).isTrue();
                assertThat(controller.prefetchTargetCount()).isZero();
                controller.onMemoryPressure();
            } finally {
                controller.close();
                warmer.close();
            }
        }
    }

    @Test
    public void cinemaUiMapperDebouncesPosterArtAndActivityHandlesMenuAndTrimLevels() {
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            activity.setContentView(R.layout.activity_coastal_cinema);
            final CinemaSeekCoalescer seek = new CinemaSeekCoalescer();
            final CinemaAdapter adapter = new CinemaAdapter(activity.getResources(), null);
            final CinemaUiMapper mapper = new CinemaUiMapper(activity, seek);

            // Empty adapter falls back to atlas_light poster with crop=-1.
            final CinemaPlaybackSnapshot empty =
                    new CinemaPlaybackSnapshot(
                            CinemaFeedState.EMPTY,
                            false,
                            false,
                            false,
                            AdapterView.INVALID_POSITION,
                            AdapterView.INVALID_POSITION,
                            0,
                            0);
            mapper.renderPoster(empty, adapter);
            mapper.renderStatus(empty);
            assertThat(activity.<TextView>findViewById(R.id.cinema_status).getText().toString())
                    .isEqualTo(activity.getString(R.string.cinema_status_empty));

            // Switching to a populated reel schedules debounced poster art update.
            adapter.setClips(
                    CinemaClip.createPage(
                            activity.getResources(), 1, 1L, CinemaClip.INITIAL_PAGE_SIZE));
            final CinemaPlaybackSnapshot ready =
                    new CinemaPlaybackSnapshot(
                            CinemaFeedState.READY, false, false, false, 0, 1, 0, 0);
            mapper.renderPoster(ready, adapter);
            // Calling again with unchanged poster cancels/skips redundant debounce.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
            mapper.renderPoster(ready, adapter);

            // Closing before debounce elapses cancels pending poster art safely.
            final CinemaPlaybackSnapshot next =
                    new CinemaPlaybackSnapshot(
                            CinemaFeedState.READY, false, false, false, 1, 2, 0, 0);
            mapper.renderPoster(next, adapter);
            mapper.close();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
        }

        // CoastalCinemaActivity options menu clears playlist and handles non-clear items + trims.
        try (final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup()) {
            final CoastalCinemaActivity activity = controller.get();
            final Menu menu = new RoboMenu(activity);
            assertThat(activity.onCreateOptionsMenu(menu)).isTrue();
            assertThat(menu.size()).isEqualTo(1);
            assertThat(activity.onOptionsItemSelected(menu.getItem(0))).isTrue();
            assertThat(activity.<View>findViewById(R.id.cinema_empty_panel).getVisibility())
                    .isEqualTo(View.VISIBLE);
            assertThat(activity.onOptionsItemSelected(new RoboMenuItem(android.R.id.copy)))
                    .isFalse();
            activity.onTrimMemory(5);
            activity.onTrimMemory(Activity.TRIM_MEMORY_UI_HIDDEN);
        }
    }

    private static KeyEvent down(final int keyCode) {
        return new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
    }

    private static KeyEvent repeat(final int keyCode) {
        return new KeyEvent(0L, 10L, KeyEvent.ACTION_DOWN, keyCode, 1);
    }
}
