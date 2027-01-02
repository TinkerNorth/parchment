// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.host;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.SpatialGalleryActivity;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPausedLooper;

@RunWith(RobolectricTestRunner.class)
public final class CaptureWalkHarnessTest {

    @After
    public void restoreCaptureDriver() {
        CaptureWalkHarness.install();
    }

    @Test
    public void shouldHideChromeAndAttachInternalValidateIntentsAndGuardrails() {
        final Intent blankCapture =
                new Intent(RuntimeEnvironment.getApplication(), Activity.class)
                        .putExtra(CaptureWalkHarness.EXTRA_CAPTURE, "   ");
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class, blankCapture).setup()) {
            final Activity activity = controller.get();
            final FrameLayout stage = new FrameLayout(activity);
            assertThat(CaptureWalkHarness.shouldHideChrome(activity)).isFalse();
            assertThat(CaptureWalkHarness.attachScroll(activity, stage, null)).isNull();

            // Null intent returns false / null cleanly.
            activity.setIntent(null);
            assertThat(CaptureWalkHarness.shouldHideChrome(activity)).isFalse();
            assertThat(CaptureWalkHarness.attachScroll(activity, stage, null)).isNull();

            // "live" capture id hides chrome + centers stage, returns null harness.
            final LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            final View sibling = new View(activity);
            final View chrome = new View(activity);
            chrome.setId(R.id.spatial_status);
            root.addView(chrome);
            root.addView(sibling);
            root.addView(stage);
            activity.setContentView(root);
            activity.setIntent(
                    new Intent()
                            .putExtra(CaptureWalkHarness.EXTRA_CAPTURE, "live_preview")
                            .putExtra(CaptureWalkHarness.EXTRA_FULL_STAGE, false));
            assertThat(CaptureWalkHarness.shouldHideChrome(activity)).isTrue();
            assertThat(
                            CaptureWalkHarness.attachScroll(
                                    activity, stage, null, R.id.spatial_status, 999_999))
                    .isNull();
            assertThat(chrome.getVisibility()).isEqualTo(View.GONE);
            assertThat(sibling.getVisibility()).isEqualTo(View.GONE);
            assertThat(stage.getLayoutParams()).isInstanceOf(LinearLayout.LayoutParams.class);

            // Invalid capture id is rejected.
            activity.setIntent(
                    new Intent()
                            .putExtra(CaptureWalkHarness.EXTRA_CAPTURE, "../escape")
                            .putExtra(CaptureWalkHarness.EXTRA_FULL_STAGE, true));
            assertThat(CaptureWalkHarness.attachScroll(activity, stage, null)).isNull();

            // Valid capture id with null scroller returns null.
            activity.setIntent(
                    new Intent()
                            .putExtra(CaptureWalkHarness.EXTRA_CAPTURE, "valid_id")
                            .putExtra(CaptureWalkHarness.EXTRA_POSITIONS, "0,100"));
            assertThat(CaptureWalkHarness.attachScroll(activity, stage, null)).isNull();

            // Valid scroller with missing or invalid positions returns null.
            final ListView<ArrayAdapter<String>> list = createPopulatedList(activity);
            stage.addView(list);
            activity.setIntent(new Intent().putExtra(CaptureWalkHarness.EXTRA_CAPTURE, "valid_id"));
            assertThat(CaptureWalkHarness.attachScroll(activity, stage, list)).isNull();
        }
    }

    @Test
    public void parsePositionsHandlesEmptyWhitespaceBlankTokensAndBounds() {
        assertThat(CaptureWalkHarness.parsePositions(null)).isEmpty();
        assertThat(CaptureWalkHarness.parsePositions("   ")).isEmpty();
        assertThat(CaptureWalkHarness.parsePositions("0, , 120, , -40"))
                .containsExactly(0, 120, -40);
        assertThat(CaptureWalkHarness.parsePositions("100000000, -100000000"))
                .containsExactly(100_000_000, -100_000_000);
        assertThat(CaptureWalkHarness.parsePositions("100000001")).isEmpty();
        assertThat(CaptureWalkHarness.parsePositions("-100000001")).isEmpty();
    }

    @Test
    public void scrollWalkPreparesDirWaitsForLayoutAndArtworkChunksScrollAndFinishes()
            throws Exception {
        final Intent intent =
                new Intent(RuntimeEnvironment.getApplication(), Activity.class)
                        .putExtra(CaptureWalkHarness.EXTRA_CAPTURE, "walk_scroll_test")
                        .putExtra(CaptureWalkHarness.EXTRA_POSITIONS, "0, 600, 100, 90000")
                        .putExtra(CaptureWalkHarness.EXTRA_STEPS, 1)
                        .putExtra(CaptureWalkHarness.EXTRA_HOLD, 0);
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class, intent).setup()) {
            final Activity activity = controller.get();
            // Pre-populate stale frame and subdirectory in output dir so prepareOutputDir cleans
            // files while skipping subdirectories.
            final File outDir = new File(activity.getFilesDir(), "walk_scroll_test");
            assertThat(outDir.mkdirs()).isTrue();
            final File stale = new File(outDir, "stale.jpg");
            assertThat(stale.createNewFile()).isTrue();
            final File nestedDir = new File(outDir, "keep_dir");
            assertThat(nestedDir.mkdir()).isTrue();

            final FrameLayout stage = new FrameLayout(activity);
            final ListView<ArrayAdapter<String>> list = createPopulatedList(activity);
            final ToggleArtwork artwork = new ToggleArtwork(activity);
            stage.addView(list, ViewGroup.LayoutParams.MATCH_PARENT, 400);
            stage.addView(artwork, 40, 40);

            // Start before layout (width == 0) so tick defers until attached and laid out.
            final CaptureWalkHarness harness =
                    CaptureWalkHarness.attachScroll(activity, stage, list);
            assertThat(harness).isNotNull();
            assertThat(stale).doesNotExist();
            assertThat(nestedDir).isDirectory();
            advanceFrames(2);

            // Attach & lay out stage while artwork is still loading.
            activity.setContentView(stage);
            advanceFrames(3);

            // Mark artwork ready and run the walk to completion.
            artwork.mLoaded = true;
            drainWalk(30);

            // Closing again is a safe no-op; output dir holds captured JPEG frames + preserved dir.
            harness.close();
            final File[] outputs = outDir.listFiles();
            assertThat(outputs).isNotNull();
            for (final File output : outputs) {
                assertThat(output.delete()).isTrue();
            }
            assertThat(outDir.delete()).isTrue();
        }
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.N)
    public void preApi26ScrollWalkSkipsPixelCopyAndCompletesSchedule() {
        final Intent intent =
                new Intent(RuntimeEnvironment.getApplication(), Activity.class)
                        .putExtra(CaptureWalkHarness.EXTRA_CAPTURE, "walk_api24_test")
                        .putExtra(CaptureWalkHarness.EXTRA_POSITIONS, "0, 120")
                        .putExtra(CaptureWalkHarness.EXTRA_STEPS, 1)
                        .putExtra(CaptureWalkHarness.EXTRA_HOLD, 0);
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class, intent).setup()) {
            final Activity activity = controller.get();
            final FrameLayout stage = new FrameLayout(activity);
            final ListView<ArrayAdapter<String>> list = createPopulatedList(activity);
            stage.addView(list, ViewGroup.LayoutParams.MATCH_PARENT, 400);
            activity.setContentView(stage);

            final CaptureWalkHarness harness =
                    CaptureWalkHarness.attachScroll(activity, stage, list);
            assertThat(harness).isNotNull();
            drainWalk(20);
            harness.close();
        }
    }

    @Test
    public void finishingOrClosingMidWalkStopsTickArtworkAndCaptureSafely() {
        final Intent intent =
                new Intent(RuntimeEnvironment.getApplication(), Activity.class)
                        .putExtra(CaptureWalkHarness.EXTRA_CAPTURE, "walk_abort_test")
                        .putExtra(CaptureWalkHarness.EXTRA_POSITIONS, "0, 100")
                        .putExtra(CaptureWalkHarness.EXTRA_STEPS, 2)
                        .putExtra(CaptureWalkHarness.EXTRA_HOLD, 1);
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class, intent).setup()) {
            final Activity activity = controller.get();
            final FrameLayout stage = new FrameLayout(activity);
            final ListView<ArrayAdapter<String>> list = createPopulatedList(activity);
            final ToggleArtwork artwork = new ToggleArtwork(activity);
            stage.addView(list, ViewGroup.LayoutParams.MATCH_PARENT, 400);
            stage.addView(artwork, 40, 40);
            activity.setContentView(stage);

            // Abort while waiting on artwork by closing harness.
            final CaptureWalkHarness first = CaptureWalkHarness.attachScroll(activity, stage, list);
            assertThat(first).isNotNull();
            advanceFrames(2);
            first.close();
            advanceFrames(2);

            // Abort when activity is finishing during artwork wait and capture.
            artwork.mLoaded = true;
            final CaptureWalkHarness second =
                    CaptureWalkHarness.attachScroll(activity, stage, list);
            assertThat(second).isNotNull();
            advanceFrames(1);
            activity.finish();
            advanceFrames(4);
            second.close();
        }
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void cardDeckCaptureWalkDrivesTouchesAnimationsAndUndoToCompletion() {
        final Intent intent =
                new Intent(RuntimeEnvironment.getApplication(), SpatialGalleryActivity.class)
                        .putExtra(SpatialGalleryActivity.EXTRA_MODE, "deck")
                        .putExtra(CaptureWalkHarness.EXTRA_CAPTURE, "deck_walk_test")
                        .putExtra(CaptureWalkHarness.EXTRA_STEPS, 1)
                        .putExtra(CaptureWalkHarness.EXTRA_HOLD, 0);
        try (final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class, intent).setup()) {
            final SpatialGalleryActivity activity = controller.get();
            // Hide artwork readiness blockers so the walk focuses on deck touch/undo states.
            final View stage = activity.findViewById(R.id.spatial_stage);
            hideCoastImages(stage);
            drainWalk(160);
            assertThat(activity.isFinishing()).isFalse();
        }
    }

    @Test
    public void captureHooksHandlesAbsentAndCustomDriversCleanly() {
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = controller.get();
            final FrameLayout stage = new FrameLayout(activity);
            final CardDeckTouchController deck = new CardDeckTouchController();

            CaptureHooks.setDriver(null);
            assertThat(CaptureHooks.shouldHideChrome(activity)).isFalse();
            assertThat(CaptureHooks.attachScroll(activity, stage, null)).isNull();
            assertThat(CaptureHooks.attachSpatial(activity, stage, null, deck, true)).isNull();

            CaptureWalkHarness.install();
            assertThat(CaptureHooks.shouldHideChrome(activity)).isFalse();
            assertThat(CaptureHooks.attachScroll(activity, stage, null)).isNull();
            deck.close();
        }
    }

    private static ListView<ArrayAdapter<String>> createPopulatedList(final Activity activity) {
        final List<String> rows = new ArrayList<>();
        for (int index = 0; index < 40; index++) {
            rows.add("Plate " + index);
        }
        final ListView<ArrayAdapter<String>> list = new ListView<>(activity);
        list.setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_list_item_1, rows));
        return list;
    }

    private static void hideCoastImages(final View view) {
        if (view instanceof ArtworkReadiness) {
            view.setVisibility(View.INVISIBLE);
            return;
        }
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                hideCoastImages(group.getChildAt(index));
            }
        }
    }

    private static void advanceFrames(final int frames) {
        final ShadowPausedLooper main = (ShadowPausedLooper) shadowOf(Looper.getMainLooper());
        for (int frame = 0; frame < frames; frame++) {
            main.idleFor(Duration.ofMillis(20));
        }
    }

    private static void drainWalk(final int steps) {
        final ShadowPausedLooper main = (ShadowPausedLooper) shadowOf(Looper.getMainLooper());
        for (int step = 0; step < steps; step++) {
            main.poll(10);
            main.idleFor(Duration.ofMillis(20));
        }
    }

    private static final class ToggleArtwork extends View implements ArtworkReadiness {
        private boolean mLoaded;

        private ToggleArtwork(final Activity activity) {
            super(activity);
        }

        @Override
        public boolean isArtworkLoaded() {
            return mLoaded;
        }
    }
}
