// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static mobi.parchment.TvExperienceTestFixture.advanceDeck;
import static mobi.parchment.TvExperienceTestFixture.dispatchKey;
import static mobi.parchment.TvExperienceTestFixture.openSpatialGallery;
import static mobi.parchment.TvExperienceTestFixture.trackWindowFocus;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.domain.spatial.SpatialMode;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.SpatialHostViews;
import mobi.parchment.ui.widget.TvFocusHelper;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
public final class TvSpatialGalleryExperienceTest {
    private final TvExperienceTestFixture mFixture = new TvExperienceTestFixture();

    @Before
    public void resetTvState() {
        mFixture.setUp();
    }

    @After
    public void tearDownTvState() {
        mFixture.tearDown();
    }

    @Test
    public void channelSwitchFromPinnedPlateKeepsDeckActionsOnTopCard() {
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(SampleDestination.SPATIAL)) {
            final SpatialGalleryActivity activity = controller.get();
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.activeHost().getPositionForView(activity.getCurrentFocus()))
                    .isEqualTo(1);
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER);
            assertThat(activity.pinnedCount()).isEqualTo(1);

            dispatchKey(activity, KeyEvent.KEYCODE_CHANNEL_DOWN);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.CARD_DECK);
            final SpatialHostViews.BaseSpatialHostView deck = activity.activeHost();
            assertThat(deck.hasFocus()).isTrue();
            assertThat(deck.getPositionForView(activity.getCurrentFocus())).isZero();
            final int initialCount = activity.deckRemainingCount();
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 1);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_B);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount);
            assertThat(deck.getPositionForView(activity.getCurrentFocus())).isZero();
            dispatchKey(activity, KeyEvent.KEYCODE_CHANNEL_UP);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.COVER_FLOW_3D);
            assertThat(activity.activeHost().getPositionForView(activity.getCurrentFocus()))
                    .isZero();
        }
    }

    @Test
    public void centerPinsTheRestoredSecondPlateWithoutDismissingItOrLeavingTheDeck() {
        final SampleDestination deck = SampleDestination.spatial(SpatialMode.CARD_DECK);
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(deck)) {
            final SpatialGalleryActivity activity = controller.get();
            final int initial = activity.deckRemainingCount();
            final long secondId = activity.activeAdapter().getItemId(1);
            dismissFirstTwoPlates(activity);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_B);
            shadowOf(Looper.getMainLooper()).idle();
            final View restored = assertFocusedPlate(activity, 2);
            assertThat(activity.activeAdapter().getItemId(0)).isEqualTo(secondId);
            assertThat(activity.deckRemainingCount()).isEqualTo(initial - 1);
            assertThat(restored.<TextView>findViewById(R.id.spatial_card_pin).getText().toString())
                    .isEqualTo(activity.getString(R.string.spatial_pin));

            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER);
            shadowOf(Looper.getMainLooper()).idle();
            final View pinned = assertFocusedPlate(activity, 2);
            assertThat(activity.deckRemainingCount()).isEqualTo(initial - 1);
            assertThat(activity.undoCount()).isEqualTo(1);
            assertThat(activity.pinnedCount()).isEqualTo(1);
            assertThat(pinned.<TextView>findViewById(R.id.spatial_card_pin).getText().toString())
                    .isEqualTo(activity.getString(R.string.spatial_pinned));
        }
    }

    @Test
    public void recreatedDeckRestoresDismissedPlatesInReverseOrder() {
        final SampleDestination deck = SampleDestination.spatial(SpatialMode.CARD_DECK);
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(deck)) {
            final int initial = controller.get().deckRemainingCount();
            dismissFirstTwoPlates(controller.get());
            controller.recreate();
            final SpatialGalleryActivity activity = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            trackWindowFocus(activity);
            assertFocusedPlate(activity, 3);
            assertThat(activity.undoCount()).isEqualTo(2);

            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_B);
            shadowOf(Looper.getMainLooper()).idle();
            assertFocusedPlate(activity, 2);
            assertThat(activity.deckRemainingCount()).isEqualTo(initial - 1);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_B);
            shadowOf(Looper.getMainLooper()).idle();
            assertFocusedPlate(activity, 1);
            assertThat(activity.deckRemainingCount()).isEqualTo(initial);
            assertThat(activity.undoCount()).isZero();
        }
    }

    @Test
    public void cyclingEveryModeWithTheRightShoulderKeepsFocusOnAPlate() {
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(SampleDestination.SPATIAL)) {
            final SpatialGalleryActivity activity = controller.get();
            final SpatialMode[] modes = SpatialMode.values();
            for (int step = 1; step <= modes.length; step++) {
                dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_R1);
                shadowOf(Looper.getMainLooper()).idle();
                assertThat(activity.currentMode()).isEqualTo(modes[step % modes.length]);
                final View focused = activity.getCurrentFocus();
                final int position = activity.activeHost().getPositionForView(focused);
                assertThat(position)
                        .as("Focused plate in %s", activity.currentMode())
                        .isBetween(0, activity.activeAdapter().getCount() - 1);
                if (activity.currentMode() == SpatialMode.CARD_DECK) {
                    assertFocusedPlate(activity, 1);
                }
            }
        }
    }

    @Test
    public void shoulderSwitchFromModeStripKeepsFocusOnTheChosenChip() {
        final SampleDestination deck = SampleDestination.spatial(SpatialMode.CARD_DECK);
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(deck)) {
            final SpatialGalleryActivity activity = controller.get();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.CARD_DECK);
            assertThat(activity.activeHost().hasFocus())
                    .as("Current focus %s", activity.getCurrentFocus())
                    .isTrue();
            assertThat(activity.activeHost().getPositionForView(activity.getCurrentFocus()))
                    .isZero();
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_UP);
            final View chip = activity.findViewById(R.id.spatial_mode_deck);
            assertThat(activity.getCurrentFocus()).isSameAs(chip);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_L1);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.HELIX_DEPTH);
            assertThat(activity.getCurrentFocus()).isSameAs(chip);
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void spatialGalleryDownShelvesTheTopCardAndAdvertisesItsAction() {
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(SampleDestination.SPATIAL)) {
            final SpatialGalleryActivity activity = controller.get();
            assertThat(activity.activeHost().requestFocusFromTouch()).isTrue();
            dispatchKey(activity, KeyEvent.KEYCODE_CHANNEL_DOWN);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.activeHost().hasFocus()).isTrue();
            final int initialCount = activity.deckRemainingCount();
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_DOWN);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 1);
            assertThat(activity.undoCount()).isEqualTo(1);
            final TextView status = activity.findViewById(R.id.spatial_status);
            assertThat(status.getText().toString()).contains("Shelved");
            final TextView hint = activity.findViewById(R.id.tv_hint_text);
            assertThat(hint.getText().toString()).contains("Shelve");
            assertThat(hint.getLayout().getEllipsisCount(0)).isZero();
        }
    }

    @Test
    public void spatialGalleryFocusBeforeWindowAttachmentDoesNotCancelFirstCardFocus() {
        final Context app = ApplicationProvider.getApplicationContext();
        final FrameLayout root = new FrameLayout(app);
        final FrameLayout host = new FrameLayout(app);
        final View strip = new View(app);
        root.addView(strip);
        root.addView(host);
        host.setFocusableInTouchMode(true);
        strip.setFocusableInTouchMode(true);
        assertThat(host.requestFocus()).isTrue();
        TvFocusHelper.requestInitialContentFocus(host);
        assertThat(strip.requestFocus()).isTrue();
        final View card = new View(app);
        card.setFocusableInTouchMode(true);
        host.addView(card);
        final int size = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY);
        root.measure(size, size);
        root.layout(0, 0, 480, 480);
        assertThat(root.findFocus()).isSameAs(card);
    }

    @Test
    public void spatialGalleryConsecutiveChannelSwitchesBeforeLayoutKeepStageFocus() {
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(SampleDestination.SPATIAL)) {
            final SpatialGalleryActivity activity = controller.get();
            dispatchKey(activity, KeyEvent.KEYCODE_CHANNEL_DOWN);
            dispatchKey(activity, KeyEvent.KEYCODE_CHANNEL_UP);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.COVER_FLOW_3D);
            assertThat(activity.activeHost().hasFocus()).isTrue();
        }
    }

    @Test
    public void spatialGalleryUpBeforeFirstDeckLayoutKeepsFocusOnTheModeStrip() {
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(SampleDestination.SPATIAL)) {
            final SpatialGalleryActivity activity = controller.get();
            dispatchKey(activity, KeyEvent.KEYCODE_CHANNEL_DOWN);
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_UP);
            final View chip = activity.findViewById(R.id.spatial_mode_deck);
            assertThat(activity.getCurrentFocus()).isSameAs(chip);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.getCurrentFocus()).isSameAs(chip);
        }
    }

    @Test
    public void lastDismissalMovesFocusToResetAndUndoReturnsItToTheRestoredPlate() {
        final SampleDestination deck = SampleDestination.spatial(SpatialMode.CARD_DECK);
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(deck)) {
            final SpatialGalleryActivity activity = controller.get();
            final int count = activity.deckRemainingCount();
            for (int plate = 1; plate <= count; plate++) {
                assertFocusedPlate(activity, plate);
                dispatchKey(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
                advanceDeck(activity.deckController());
            }
            assertThat(activity.deckRemainingCount()).isZero();
            final View reset = activity.findViewById(R.id.spatial_deck_empty_reset);
            assertThat(reset.isShown()).isTrue();
            assertThat(reset.isFocused()).isTrue();
            controller.recreate();
            final SpatialGalleryActivity restored = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            trackWindowFocus(restored);
            assertThat(restored.deckRemainingCount()).isZero();
            assertThat(restored.findViewById(R.id.spatial_deck_empty_reset).isShown()).isTrue();
            assertThat(restored.getCurrentFocus())
                    .isSameAs(restored.findViewById(R.id.spatial_deck_empty_reset));
            dispatchKey(restored, KeyEvent.KEYCODE_BUTTON_B);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(restored.deckRemainingCount()).isEqualTo(1);
            assertFocusedPlate(restored, count);
        }
    }

    @Test
    public void spatialGalleryUpAfterUndoKeepsFocusOnTheModeStrip() {
        try (final ActivityController<SpatialGalleryActivity> controller =
                openSpatialGallery(SampleDestination.SPATIAL)) {
            final SpatialGalleryActivity activity = controller.get();
            dispatchKey(activity, KeyEvent.KEYCODE_CHANNEL_DOWN);
            shadowOf(Looper.getMainLooper()).idle();
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
            advanceDeck(activity.deckController());
            assertThat(activity.undoCount()).isEqualTo(1);
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_B);
            assertThat(activity.undoCount()).isZero();
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_UP);
            final View chip = activity.findViewById(R.id.spatial_mode_deck);
            assertThat(activity.getCurrentFocus()).isSameAs(chip);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.getCurrentFocus()).isSameAs(chip);
        }
    }

    @Test
    public void spatialGalleryClampsWideDeckWidthCyclesModesWithShouldersAndSupportsDeckGamepad() {
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        try {
            shadowOf(Looper.getMainLooper()).idle();
            final SpatialGalleryActivity activity = controller.get();
            trackWindowFocus(activity);
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.COVER_FLOW_3D);

            // S5a & S5c: Cold launch focuses Card 0 inside spatial_stage and applies 48dp/27dp
            // overscan.
            final View statusView = activity.findViewById(R.id.spatial_status);
            assertThat(statusView.getPaddingLeft())
                    .isGreaterThanOrEqualTo(TvMode.overscanHorizontalPx(activity));
            assertThat(statusView.getPaddingTop())
                    .isGreaterThanOrEqualTo(TvMode.overscanVerticalPx(activity));
            assertThat(activity.activeHost().hasFocus()).isTrue();
            assertThat(activity.activeHost().getPositionForView(activity.activeHost().findFocus()))
                    .isZero();

            // Compact TV chrome leaves >= 62% of the 540dp viewport for the 3D stage.
            final View stage = activity.findViewById(R.id.spatial_stage);
            final int rootHeight = activity.<View>findViewById(R.id.spatial_root).getHeight();
            assertThat(rootHeight).isPositive();
            assertThat((float) stage.getHeight() / rootHeight).isGreaterThanOrEqualTo(0.62f);

            // R1 / L1 cycle through all 7 modes.
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_R1);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.CYLINDRICAL_WHEEL);
            assertThat(activity.activeHost().hasFocus()).isTrue();

            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_L1);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.COVER_FLOW_3D);

            // Wrapping backward from COVER_FLOW_3D reaches CARD_DECK directly.
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_L1);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.currentMode()).isEqualTo(SpatialMode.CARD_DECK);

            // Card Deck width is clamped to balanced editorial proportions, never 912dp pancake.
            final float density = activity.getResources().getDisplayMetrics().density;
            final int deckWidthDp = Math.round(activity.activeCardWidthPxForTest() / density);
            assertThat(deckWidthDp).isBetween(240, 420);

            // S5c: Buried Card Deck cards (depth > 0) hide subtitle text while top card shows it.
            final SpatialHostViews.BaseSpatialHostView deckHost = activity.activeHost();
            assertThat(deckHost).isNotNull();
            assertThat(deckHost.hasFocus()).isTrue();
            for (int index = 0; index < deckHost.getChildCount(); index++) {
                final View card = deckHost.getChildAt(index);
                final int pos = deckHost.getPositionForView(card);
                final View subtitle = card.findViewById(R.id.spatial_card_subtitle);
                if (pos == 0) {
                    assertThat(subtitle.getAlpha()).isEqualTo(1f);
                } else if (pos > 0) {
                    assertThat(subtitle.getAlpha()).isZero();
                }
            }

            // Verify DPAD_LEFT, DPAD_RIGHT, DPAD_UP, BUTTON_X, BUTTON_A, BUTTON_Y, BUTTON_B undo.
            final int initialCount = activity.deckRemainingCount();
            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_LEFT);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 1);

            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 2);

            dispatchKey(activity, KeyEvent.KEYCODE_DPAD_UP);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 2);
            assertThat(activity.<View>findViewById(R.id.spatial_mode_strip).hasFocus()).isTrue();
            assertThat(deckHost.getChildAt(0).requestFocus()).isTrue();
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 3);

            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_X);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 4);

            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_A);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 5);

            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_Y);
            advanceDeck(activity.deckController());
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 6);

            // S5b: BUTTON_B undoes the last dismiss and keeps focus firmly on restored top deck
            // card
            // (never jumping up to Cover Flow 3D in spatial_mode_strip!).
            dispatchKey(activity, KeyEvent.KEYCODE_BUTTON_B);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.deckRemainingCount()).isEqualTo(initialCount - 5);
            assertThat(activity.activeHost().hasFocus()).isTrue();
            assertThat(activity.activeHost().getPositionForView(activity.activeHost().findFocus()))
                    .isZero();
            assertThat(activity.<View>findViewById(R.id.spatial_mode_strip).hasFocus()).isFalse();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    private static void dismissFirstTwoPlates(final SpatialGalleryActivity activity) {
        assertFocusedPlate(activity, 1);
        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        advanceDeck(activity.deckController());
        assertFocusedPlate(activity, 2);
        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_LEFT);
        advanceDeck(activity.deckController());
        assertFocusedPlate(activity, 3);
        assertThat(activity.undoCount()).isEqualTo(2);
    }

    private static View assertFocusedPlate(final SpatialGalleryActivity activity, final int plate) {
        assertThat(activity.currentMode()).isEqualTo(SpatialMode.CARD_DECK);
        final View focused = activity.getCurrentFocus();
        assertThat(focused).isNotNull();
        assertThat(activity.activeHost().getPositionForView(focused)).isZero();
        final TextView badge = focused.findViewById(R.id.spatial_card_badge);
        assertThat(badge.getText().toString())
                .isEqualTo(activity.getString(R.string.spatial_card_badge, plate));
        return focused;
    }
}
