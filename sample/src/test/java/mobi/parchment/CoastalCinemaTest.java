// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.database.DataSetObserver;
import android.os.Bundle;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;
import java.time.Duration;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.data.CinemaClip;
import mobi.parchment.data.SampleBundleCodecs;
import mobi.parchment.domain.cinema.CinemaSeekCoalescer;
import mobi.parchment.generated.CinemaClipRowFactory;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.cinema.CinemaAdapter;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController;
import mobi.parchment.widget.adapterview.HapticDetentConfig;
import mobi.parchment.widget.adapterview.PlaybackFocusConfig;
import mobi.parchment.widget.adapterview.TypedViewFactory;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public final class CoastalCinemaTest {

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    public void mediaKeysKeepTheActiveRowAndPosterInSync() {
        try (final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup()) {
            final CoastalCinemaActivity activity = controller.get();
            final View row = activeCinemaRow(activity);
            assertPlaybackBadges(activity, row, R.string.cinema_badge_playing);
            pressMediaKey(activity, KeyEvent.KEYCODE_MEDIA_PAUSE);
            assertPlaybackBadges(activity, row, R.string.cinema_badge_paused);
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            final int position = list.getPositionForView(row);
            final View rebound = activity.adapterForTest().getView(position, null, list);
            assertPlaybackBadges(activity, rebound, R.string.cinema_badge_paused);
            pressMediaKey(activity, KeyEvent.KEYCODE_MEDIA_PLAY);
            assertPlaybackBadges(activity, row, R.string.cinema_badge_playing);
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    public void manualPauseSurvivesRecreationAndReacquisitionOfPlaybackFocus() {
        try (final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup()) {
            final CoastalCinemaActivity activity = controller.get();
            assertPlaybackBadges(
                    activity, activeCinemaRow(activity), R.string.cinema_badge_playing);
            pressMediaKey(activity, KeyEvent.KEYCODE_MEDIA_PAUSE);
            assertThat(activity.isManuallyPausedForTest()).isTrue();

            controller.recreate();
            final CoastalCinemaActivity restored = controller.get();
            final View row = activeCinemaRow(restored);
            assertThat(restored.isManuallyPausedForTest()).isTrue();
            assertPlaybackBadges(restored, row, R.string.cinema_badge_paused);
            pressMediaKey(restored, KeyEvent.KEYCODE_MEDIA_PLAY);
            assertPlaybackBadges(restored, row, R.string.cinema_badge_playing);
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    public void retryBeforeTheNextFrameReacquiresPlaybackAfterAnError() {
        try (final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup()) {
            final CoastalCinemaActivity activity = controller.get();
            assertPlaybackBadges(
                    activity, activeCinemaRow(activity), R.string.cinema_badge_playing);
            pressMediaKey(activity, KeyEvent.KEYCODE_MEDIA_PAUSE);
            activity.findViewById(R.id.cinema_simulate_error).performClick();
            final View retry = activity.findViewById(R.id.cinema_retry);
            assertThat(retry.isShown()).isTrue();
            assertThat(retry.performClick()).isTrue();
            final View row = activeCinemaRow(activity);
            assertPlaybackBadges(activity, row, R.string.cinema_badge_paused);
            pressMediaKey(activity, KeyEvent.KEYCODE_MEDIA_PLAY);
            assertPlaybackBadges(activity, row, R.string.cinema_badge_playing);
        }
    }

    private static View activeCinemaRow(final CoastalCinemaActivity activity) {
        final ListView<?> list = activity.findViewById(R.id.parchment_view);
        makeWindowVisible(list);
        final ActivePlaybackFocusController focus = activity.playbackFocusForTest();
        focus.evaluateNow();
        shadowOf(Looper.getMainLooper())
                .idleFor(Duration.ofMillis(PlaybackFocusConfig.DEFAULT_DWELL_MILLIS + 50L));
        focus.evaluateNow();
        shadowOf(Looper.getMainLooper()).idle();
        final int active = focus.getActivePosition();
        assertThat(active).isNotEqualTo(AdapterView.INVALID_POSITION);
        final View row = findChildForPosition(list, active);
        assertThat(row).isNotNull();
        return row;
    }

    private static void assertPlaybackBadges(
            final CoastalCinemaActivity activity, final View row, final int expected) {
        final TextView poster = activity.findViewById(R.id.cinema_poster_badge);
        final TextView badge = row.findViewById(R.id.cinema_row_badge);
        final String text = activity.getString(expected);
        assertThat(poster.getText().toString()).isEqualTo(text);
        assertThat(badge.getText().toString()).isEqualTo(text);
        assertThat(row.getContentDescription().toString()).contains(text);
        final View header = activity.findViewById(R.id.cinema_player_header);
        assertThat(header.getContentDescription().toString()).contains(text);
        if (row.isAttachedToWindow()) {
            final String title =
                    row.<TextView>findViewById(R.id.cinema_row_title).getText().toString();
            assertThat(row.createAccessibilityNodeInfo().getContentDescription().toString())
                    .contains(title, text);
            assertThat(header.createAccessibilityNodeInfo().getContentDescription().toString())
                    .contains(title, text);
        }
    }

    private static void pressMediaKey(final CoastalCinemaActivity activity, final int key) {
        activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
    }

    @Test
    public void warmedRowRetainsTheSameHolderAcrossPlaybackAndStillBindings() {
        final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup();
        try {
            final CoastalCinemaActivity activity = controller.get();
            final ListView<CinemaAdapter> list = activity.findViewById(R.id.parchment_view);
            final CinemaAdapter adapter = activity.adapterForTest();
            final View warmed = CinemaClipRowFactory.INSTANCE.createView(activity, list, 0);
            final View reel = adapter.getView(0, warmed, list);
            assertThat(reel).isSameAs(warmed);
            final Object holder = reel.getTag();
            assertThat(holder).isNotNull();
            final View still = adapter.getView(3, reel, list);
            assertThat(still).isSameAs(reel);
            assertThat(still.getTag()).isSameAs(holder);
            final TextView badge = still.findViewById(R.id.cinema_row_badge);
            assertThat(badge.getText().toString())
                    .isEqualTo(activity.getString(R.string.cinema_badge_still));
            assertThat(still.getContentDescription().toString())
                    .contains(adapter.getItem(3).getTitle());
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void playbackFocusSelectsVideoWinnerSkipsStillsAndUpdatesBadgesWithoutDataSetChange() {
        final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup();
        try {
            final CoastalCinemaActivity activity = controller.get();
            final ListView<CinemaAdapter> list = activity.findViewById(R.id.parchment_view);
            final CinemaAdapter adapter = activity.adapterForTest();
            assertThat(adapter.getCount()).isEqualTo(CinemaClip.INITIAL_PAGE_SIZE);
            assertThat(adapter.getItem(0).isVideo()).isTrue();
            assertThat(adapter.getItem(3).isVideo()).isFalse();
            assertThat(adapter.getItem(7).isVideo()).isFalse();

            final CountingDataSetObserver observer = new CountingDataSetObserver();
            adapter.registerDataSetObserver(observer);

            final ActivePlaybackFocusController focus = activity.playbackFocusForTest();
            assertThat(focus).isNotNull();
            final View winnerRow = activeCinemaRow(activity);
            final int winner = focus.getActivePosition();
            assertThat(adapter.getItem(winner).isVideo()).isTrue();

            final int nextCandidate = focus.getNextCandidatePosition();
            assertThat(nextCandidate).isNotEqualTo(AdapterView.INVALID_POSITION);
            assertThat(adapter.getItem(nextCandidate).isVideo()).isTrue();

            assertPlaybackBadges(activity, winnerRow, R.string.cinema_badge_playing);

            // Bring still photo interstitial (position 3) directly into the viewport and verify
            // eligibility predicate skips it.
            list.scrollToPositionWithOffset(3, 0);
            shadowOf(Looper.getMainLooper()).idle();
            focus.evaluateNow();
            shadowOf(Looper.getMainLooper())
                    .idleFor(Duration.ofMillis(PlaybackFocusConfig.DEFAULT_DWELL_MILLIS + 50L));
            focus.evaluateNow();
            shadowOf(Looper.getMainLooper()).idle();

            final int scrolledWinner = focus.getActivePosition();
            assertThat(scrolledWinner).isNotEqualTo(AdapterView.INVALID_POSITION);
            assertThat(scrolledWinner).isNotEqualTo(3);
            assertThat(adapter.getItem(scrolledWinner).isVideo()).isTrue();
            final View stillRow = findChildForPosition(list, 3);
            assertThat(stillRow).isNotNull();
            assertThat(stillRow.<TextView>findViewById(R.id.cinema_row_badge).getText().toString())
                    .isEqualTo(activity.getString(R.string.cinema_badge_still));

            // Focus transitions must update visible badges directly without notifyDataSetChanged().
            assertThat(observer.mChangedCount).isZero();
            adapter.unregisterDataSetObserver(observer);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void tileExposureCommitsDwellImpressionsAndPersistsAcrossRecreation() {
        final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup();
        try {
            final CoastalCinemaActivity activity = controller.get();
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            makeWindowVisible(list);
            list.getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(650L));
            shadowOf(Looper.getMainLooper()).idle();

            final int impressions = activity.impressionCountForTest();
            assertThat(impressions).isPositive();
            final TextView status = activity.findViewById(R.id.cinema_status);
            assertThat(status.getText().toString()).contains("Imp " + impressions);

            controller.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(controller.get().impressionCountForTest())
                    .isGreaterThanOrEqualTo(impressions);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void upcomingMediaForecastPreloadsAndIncrementsPrefetchCount() {
        final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup();
        try {
            final CoastalCinemaActivity activity = controller.get();
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            shadowOf(Looper.getMainLooper()).idle();
            final int initialPrefetch = activity.prefetchCountForTest();
            assertThat(initialPrefetch).isPositive();

            list.scrollByPixels(260);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.prefetchCountForTest()).isGreaterThan(initialPrefetch);
            final TextView status = activity.findViewById(R.id.cinema_status);
            assertThat(status.getText().toString())
                    .contains("Prefetch " + activity.prefetchCountForTest());
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void seekCoalescerCoalescesFlushesBumpsGenerationAndRoundTripsBundle() {
        final CinemaSeekCoalescer coalescer = new CinemaSeekCoalescer();
        assertThat(coalescer.getAppliedPositionMs()).isZero();
        assertThat(coalescer.getPendingPositionMs()).isEqualTo(CinemaSeekCoalescer.NO_PENDING_SEEK);
        assertThat(coalescer.getAppliedCount()).isZero();
        assertThat(coalescer.getDroppedCount()).isZero();
        assertThat(coalescer.getSourceGeneration()).isZero();
        assertThat(coalescer.flushAtRest()).isFalse();

        coalescer.requestSeek(15_000L);
        assertThat(coalescer.hasPendingSeek()).isTrue();
        assertThat(coalescer.getPendingPositionMs()).isEqualTo(15_000L);
        assertThat(coalescer.getDroppedCount()).isZero();

        coalescer.requestSeek(30_000L);
        assertThat(coalescer.getPendingPositionMs()).isEqualTo(30_000L);
        assertThat(coalescer.getDroppedCount()).isEqualTo(1);
        assertThat(coalescer.getAppliedCount()).isZero();

        assertThat(coalescer.flushAtRest()).isTrue();
        assertThat(coalescer.hasPendingSeek()).isFalse();
        assertThat(coalescer.getAppliedPositionMs()).isEqualTo(30_000L);
        assertThat(coalescer.getAppliedCount()).isEqualTo(1);
        assertThat(coalescer.getDroppedCount()).isEqualTo(1);
        assertThat(coalescer.flushAtRest()).isFalse();

        // Pending seek before source replacement is cancelled and never applied to new source.
        coalescer.requestSeek(15_000L);
        assertThat(coalescer.replaceSource()).isEqualTo(1);
        assertThat(coalescer.hasPendingSeek()).isFalse();
        assertThat(coalescer.getAppliedPositionMs()).isZero();
        assertThat(coalescer.getSourceGeneration()).isEqualTo(1);
        assertThat(coalescer.getDroppedCount()).isEqualTo(2);
        assertThat(coalescer.flushAtRest()).isFalse();

        coalescer.requestSeek(45_000L);
        final Bundle saved = SampleBundleCodecs.saveSeek(coalescer);
        final CinemaSeekCoalescer restored = new CinemaSeekCoalescer();
        SampleBundleCodecs.restoreSeek(restored, saved);
        assertThat(restored.getAppliedPositionMs()).isZero();
        assertThat(restored.getPendingPositionMs()).isEqualTo(45_000L);
        assertThat(restored.getAppliedCount()).isEqualTo(1);
        assertThat(restored.getDroppedCount()).isEqualTo(2);
        assertThat(restored.getSourceGeneration()).isEqualTo(1);
    }

    @Test
    @Config(qualifiers = "w851dp-h393dp-land-mdpi")
    public void cinemaControlsRestoreAcrossLandscapeAndPortrait() {
        try (final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup()) {
            final CoastalCinemaActivity landscape = controller.get();
            assertThat(landscape.<LinearLayout>findViewById(R.id.cinema_root).getOrientation())
                    .isEqualTo(LinearLayout.HORIZONTAL);
            final CheckBox offline = landscape.findViewById(R.id.cinema_offline);
            offline.performClick();
            assertThat(offline.isChecked()).isTrue();
            assertThat(landscape.findViewById(R.id.cinema_next_page).performClick()).isTrue();
            assertThat(landscape.findViewById(R.id.cinema_seek_30).performClick()).isTrue();

            RuntimeEnvironment.setQualifiers("w393dp-h851dp-port-mdpi");
            controller.recreate();
            final CoastalCinemaActivity portrait = controller.get();
            assertThat(portrait.<LinearLayout>findViewById(R.id.cinema_root).getOrientation())
                    .isEqualTo(LinearLayout.VERTICAL);
            assertThat(portrait.<CheckBox>findViewById(R.id.cinema_offline).isChecked()).isTrue();
            assertThat(portrait.adapterForTest().getCount())
                    .isEqualTo(CinemaClip.INITIAL_PAGE_SIZE + CinemaClip.NEXT_PAGE_SIZE);
            assertThat(portrait.findViewById(R.id.cinema_flush_seek).performClick()).isTrue();
            assertThat(portrait.seekCoalescerForTest().getAppliedPositionMs()).isEqualTo(30_000L);

            RuntimeEnvironment.setQualifiers("w851dp-h393dp-land-mdpi");
            controller.recreate();
            final CoastalCinemaActivity restored = controller.get();
            assertThat(restored.<LinearLayout>findViewById(R.id.cinema_root).getOrientation())
                    .isEqualTo(LinearLayout.HORIZONTAL);
            assertThat(restored.<CheckBox>findViewById(R.id.cinema_offline).isChecked()).isTrue();
            assertThat(restored.adapterForTest().getCount())
                    .isEqualTo(CinemaClip.INITIAL_PAGE_SIZE + CinemaClip.NEXT_PAGE_SIZE);
            assertThat(restored.seekCoalescerForTest().getAppliedPositionMs()).isEqualTo(30_000L);
        }
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void seekUiButtonsAndOfflineErrorRetryAndNextPageSurviveRecreation() {
        final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup();
        try {
            final CoastalCinemaActivity activity = controller.get();
            activity.findViewById(R.id.cinema_seek_15).performClick();
            activity.findViewById(R.id.cinema_seek_30).performClick();
            activity.findViewById(R.id.cinema_flush_seek).performClick();
            assertThat(activity.seekCoalescerForTest().getAppliedPositionMs()).isEqualTo(30_000L);
            assertThat(activity.seekCoalescerForTest().getDroppedCount()).isEqualTo(1);
            assertThat(activity.<TextView>findViewById(R.id.cinema_timecode).getText().toString())
                    .contains("00:30");

            activity.findViewById(R.id.cinema_seek_15).performClick();
            activity.findViewById(R.id.cinema_replace_src).performClick();
            assertThat(activity.seekCoalescerForTest().getSourceGeneration()).isEqualTo(1);
            assertThat(activity.seekCoalescerForTest().getAppliedPositionMs()).isZero();
            assertThat(activity.<TextView>findViewById(R.id.cinema_timecode).getText().toString())
                    .contains("gen 1");

            // Simulate error without offline cache shows error panel and survives recreate().
            activity.findViewById(R.id.cinema_simulate_error).performClick();
            assertThat(activity.<View>findViewById(R.id.cinema_error_panel).getVisibility())
                    .isEqualTo(View.VISIBLE);
            assertThat(activity.<View>findViewById(R.id.parchment_view).getVisibility())
                    .isEqualTo(View.GONE);

            controller.recreate();
            final CoastalCinemaActivity recreatedError = controller.get();
            assertThat(recreatedError.<View>findViewById(R.id.cinema_error_panel).getVisibility())
                    .isEqualTo(View.VISIBLE);
            assertThat(recreatedError.seekCoalescerForTest().getSourceGeneration()).isEqualTo(1);

            // Retry recovers cleanly.
            recreatedError.findViewById(R.id.cinema_retry).performClick();
            assertThat(recreatedError.<View>findViewById(R.id.cinema_error_panel).getVisibility())
                    .isEqualTo(View.GONE);
            assertThat(recreatedError.<View>findViewById(R.id.parchment_view).getVisibility())
                    .isEqualTo(View.VISIBLE);

            // Offline cache bypasses simulated error.
            final CheckBox offline = recreatedError.findViewById(R.id.cinema_offline);
            offline.performClick();
            assertThat(offline.isChecked()).isTrue();
            recreatedError.findViewById(R.id.cinema_simulate_error).performClick();
            assertThat(recreatedError.<View>findViewById(R.id.cinema_error_panel).getVisibility())
                    .isEqualTo(View.GONE);
            assertThat(recreatedError.<View>findViewById(R.id.parchment_view).getVisibility())
                    .isEqualTo(View.VISIBLE);

            // Next page appends 6 reels and survives recreate().
            final int beforePage = recreatedError.adapterForTest().getCount();
            recreatedError.findViewById(R.id.cinema_next_page).performClick();
            assertThat(recreatedError.adapterForTest().getCount())
                    .isEqualTo(beforePage + CinemaClip.NEXT_PAGE_SIZE);

            controller.recreate();
            final CoastalCinemaActivity recreatedPaged = controller.get();
            assertThat(recreatedPaged.adapterForTest().getCount())
                    .isEqualTo(beforePage + CinemaClip.NEXT_PAGE_SIZE);
            assertThat(recreatedPaged.<CheckBox>findViewById(R.id.cinema_offline).isChecked())
                    .isTrue();

            // Empty state and restore button recover playlist cleanly.
            recreatedPaged.enterEmptyState();
            assertThat(recreatedPaged.<View>findViewById(R.id.cinema_empty_panel).getVisibility())
                    .isEqualTo(View.VISIBLE);
            recreatedPaged.findViewById(R.id.cinema_restore).performClick();
            assertThat(recreatedPaged.<View>findViewById(R.id.cinema_empty_panel).getVisibility())
                    .isEqualTo(View.GONE);
            assertThat(recreatedPaged.adapterForTest().getCount())
                    .isEqualTo(CinemaClip.INITIAL_PAGE_SIZE);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void compiledCinemaClipRowFactoryMatchesInflatedRowStructureAndLayoutParams() {
        final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup();
        try {
            final CoastalCinemaActivity activity = controller.get();
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            final TypedViewFactory factory = CinemaClipRowFactory.INSTANCE;
            final LayoutInflater inflater = LayoutInflater.from(activity);

            final View inflated = inflater.inflate(R.layout.cinema_clip_row, list, false);
            final View compiled = factory.createView(activity, list, 0);
            assertThat(compiled.getClass()).isEqualTo(inflated.getClass());
            assertThat(compiled).isInstanceOf(LinearLayout.class);
            assertThat(((ViewGroup) compiled).getChildCount())
                    .isEqualTo(((ViewGroup) inflated).getChildCount());
            assertThat(compiled.<View>findViewById(R.id.cinema_row_art))
                    .isInstanceOf(CoastImage.class);
            assertThat(compiled.<View>findViewById(R.id.cinema_row_title))
                    .isInstanceOf(TextView.class);
            assertThat(compiled.<View>findViewById(R.id.cinema_row_meta))
                    .isInstanceOf(TextView.class);
            assertThat(compiled.<View>findViewById(R.id.cinema_row_badge))
                    .isInstanceOf(TextView.class);
            assertThat(compiled.getMinimumHeight()).isEqualTo(inflated.getMinimumHeight());
            assertThat(compiled.getPaddingStart()).isEqualTo(inflated.getPaddingStart());
            assertThat(compiled.getPaddingEnd()).isEqualTo(inflated.getPaddingEnd());

            // Detached creation (parent == null) for AsyncPoolWarmer.
            final View detached = factory.createView(activity, null, 0);
            assertThat(detached).isInstanceOf(LinearLayout.class);
            assertThat(detached.getLayoutParams()).isNotNull();
            assertThat(detached.getLayoutParams().width)
                    .isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT);

            final ViewGroup[] parents = {
                new LinearLayout(activity), new FrameLayout(activity), new RelativeLayout(activity)
            };
            for (final ViewGroup parent : parents) {
                final View parentInflated =
                        inflater.inflate(R.layout.cinema_clip_row, parent, false);
                final View parentCompiled = factory.createView(activity, parent, 0);
                assertThat(parentCompiled.getLayoutParams().getClass())
                        .isEqualTo(parentInflated.getLayoutParams().getClass());
                assertThat(parentCompiled.getLayoutParams().width)
                        .isEqualTo(parentInflated.getLayoutParams().width);
                assertThat(parentCompiled.getLayoutParams().height)
                        .isEqualTo(parentInflated.getLayoutParams().height);
            }
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void perfKnobsAdpfAndSubscriptionsConfigureAndTearDownCleanly() {
        final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup();
        final CoastalCinemaActivity activity = controller.get();
        final ListView<?> list = activity.findViewById(R.id.parchment_view);
        assertThat(list.getWorkloadHintSink()).isInstanceOf(AdpfWorkloadHintSink.class);
        assertThat(list.isGpuWorkloadHintsEnabled()).isTrue();
        assertThat(list.getHapticDetentConfig()).isEqualTo(HapticDetentConfig.defaults());
        assertThat(list.isTouchPredictionEnabled()).isTrue();
        assertThat(list.isFlingLayerCachingEnabled()).isTrue();
        assertThat(activity.isTornDownForTest()).isFalse();

        controller.pause().stop().destroy();
        assertThat(list.getWorkloadHintSink()).isNull();
        assertThat(activity.isTornDownForTest()).isTrue();

        // Destroying an uncreated activity must be a clean no-op.
        Robolectric.buildActivity(CoastalCinemaActivity.class).destroy();
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-port-mdpi")
    public void largeTypeFontScaleTwoPreservesReadableStageAndListLayout() {
        RuntimeEnvironment.setFontScale(2f);
        final ActivityController<CoastalCinemaActivity> controller =
                Robolectric.buildActivity(CoastalCinemaActivity.class).setup();
        try {
            final CoastalCinemaActivity activity = controller.get();
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            assertThat(list.getHeight()).isGreaterThan(120);
            assertThat(list.getChildCount()).isPositive();
            assertTextFits(activity.findViewById(R.id.cinema_poster_title));
            assertTextFits(activity.findViewById(R.id.cinema_timecode));
            assertTextFits(activity.findViewById(R.id.cinema_status));
        } finally {
            controller.pause().stop().destroy();
        }
    }

    private static void makeWindowVisible(final View view) {
        // Robolectric's headless window reports GONE after its real view hierarchy is attached.
        final Object attachment = ReflectionHelpers.getField(view, "mAttachInfo");
        ReflectionHelpers.setField(attachment, "mWindowVisibility", View.VISIBLE);
    }

    private static View findChildForPosition(final ListView<?> list, final int targetPosition) {
        final int count = list.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = list.getChildAt(index);
            if (list.getPositionForView(child) == targetPosition) {
                return child;
            }
        }
        return null;
    }

    private static void assertTextFits(final TextView text) {
        assertThat(text.getLayout()).isNotNull();
        final int lines = text.getLayout().getLineCount();
        assertThat(lines).isPositive();
        final int bottom = text.getLayout().getLineBottom(lines - 1);
        assertThat(
                        text.getHeight()
                                - text.getCompoundPaddingTop()
                                - text.getCompoundPaddingBottom())
                .isGreaterThanOrEqualTo(bottom);
    }

    private static final class CountingDataSetObserver extends DataSetObserver {
        private int mChangedCount;

        @Override
        public void onChanged() {
            mChangedCount++;
        }
    }
}
