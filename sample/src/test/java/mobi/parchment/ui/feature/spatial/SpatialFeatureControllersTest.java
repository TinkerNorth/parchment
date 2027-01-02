// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.spatial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import mobi.parchment.data.SpatialCatalog;
import mobi.parchment.data.SpatialCatalog.SpatialCard;
import mobi.parchment.domain.spatial.SpatialCardSizing;
import mobi.parchment.domain.spatial.SpatialGalleryState;
import mobi.parchment.domain.spatial.SpatialMode;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.SpatialHostViews;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.SharedRowPool;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w480dp-h800dp-port-mdpi")
public final class SpatialFeatureControllersTest {

    @After
    public void clearTvOverride() {
        TvMode.setOverrideForTest(null);
    }

    @Test
    public void spatialCardAdapterCoversXmlFallbackExtentsDimensionsConvertTagsAndPinUpdates() {
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = controller.get();
            final List<SpatialCard> cards = SpatialCatalog.buildCatalog(activity.getResources());
            final SharedRowPool pool = new SharedRowPool(4);
            final RecordingPinToggle pinToggle = new RecordingPinToggle();

            // Default constructor without tvMode.
            final SpatialCardAdapter defaultAdapter =
                    new SpatialCardAdapter(
                            activity.getResources(),
                            pool,
                            cards,
                            Collections.emptySet(),
                            220,
                            300,
                            pinToggle);
            assertThat(defaultAdapter.cardWidthPx()).isEqualTo(220);
            assertThat(defaultAdapter.cardHeightPx()).isEqualTo(300);
            assertThat(defaultAdapter.getSharedRowPool(0)).isSameAs(pool);
            assertThat(defaultAdapter.getSharedRowPool(1)).isNull();
            assertThat(defaultAdapter.getFixedItemExtent(null, true)).isEqualTo(300);
            assertThat(defaultAdapter.getFixedItemExtent(null, false)).isEqualTo(220);
            assertThat(defaultAdapter.getItemExtent(0, null, true)).isEqualTo(300);
            assertThat(defaultAdapter.getItemExtent(0, null, false)).isEqualTo(220);
            assertThat(defaultAdapter.getItemExtentPrefix(3, null, true)).isEqualTo(900L);
            assertThat(defaultAdapter.getItemExtentPrefix(3, null, false)).isEqualTo(660L);

            // setCardDimensions no-op when unchanged, updates when changed.
            defaultAdapter.setCardDimensions(220, 300);
            assertThat(defaultAdapter.cardWidthPx()).isEqualTo(220);
            defaultAdapter.setCardDimensions(0, 0);
            assertThat(defaultAdapter.getItemExtentPrefix(3, null, true)).isEqualTo(-1L);
            assertThat(defaultAdapter.getItemExtentPrefix(3, null, false)).isEqualTo(-1L);

            // XML inflation fallback (viewFactory == null) + convertView with foreign tag.
            final FrameLayout parent = new FrameLayout(activity);
            final SpatialCardAdapter xmlAdapter =
                    new SpatialCardAdapter(
                            activity.getResources(),
                            pool,
                            null,
                            cards,
                            Collections.emptySet(),
                            0,
                            0,
                            false,
                            pinToggle);
            final View created = xmlAdapter.getView(0, null, parent);
            assertThat(created.getLayoutParams().width)
                    .isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT);
            assertThat(created.getLayoutParams().height)
                    .isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT);

            // Reuse convertView with a non-CardHolder tag and null LayoutParams (detached inflate).
            final View detached =
                    android.view.LayoutInflater.from(activity)
                            .inflate(R.layout.spatial_gallery_card, null);
            detached.setTag("foreign");
            assertThat(detached.getLayoutParams()).isNull();
            xmlAdapter.setCardDimensions(200, 260);
            final View rebound = xmlAdapter.getView(1, detached, parent);
            assertThat(rebound).isSameAs(detached);
            assertThat(rebound.getLayoutParams().width).isEqualTo(200);
            assertThat(rebound.getLayoutParams().height).isEqualTo(260);

            // Clicking pin triggers callback with bound card id.
            rebound.<Button>findViewById(R.id.spatial_card_pin).performClick();
            assertThat(pinToggle.mLastCardId).isEqualTo(cards.get(1).mId);

            // updatePinnedState handles null host and mixed children cleanly.
            final Set<Long> pins = new HashSet<>();
            pins.add(Long.valueOf(cards.get(1).mId));
            xmlAdapter.updatePinnedState(null, pins);
            parent.addView(new View(activity));
            parent.addView(rebound);
            xmlAdapter.updatePinnedState(parent, pins);
            assertThat(rebound.<Button>findViewById(R.id.spatial_card_pin).getText().toString())
                    .isEqualTo(activity.getString(R.string.spatial_pinned));
            pool.close();
        }
    }

    @Test
    public void spatialStageControllerCoversGuardBranchesModeSelectionResizeAndClose() {
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).create()) {
            final Activity activity = controller.get();
            activity.getTheme().applyStyle(R.style.Playground_AlignedLoop, true);
            activity.setContentView(R.layout.activity_spatial_gallery);
            controller.start().resume().visible();
            final SharedRowPool pool = new SharedRowPool(8);
            final RecordingChrome chrome = new RecordingChrome();
            final SpatialStageController stage =
                    new SpatialStageController(
                            activity, chrome, pool, true, null, "COVER_FLOW_3D", null);
            try {
                shadowOf(Looper.getMainLooper()).idle();
                final SpatialHostViews.BaseSpatialHostView initialHost = stage.activeHost();

                // Selecting the already-active mode is a no-op.
                stage.selectMode(SpatialMode.COVER_FLOW_3D);
                assertThat(stage.activeHost()).isSameAs(initialHost);

                // Toggling an unknown card id is a no-op.
                stage.onTogglePin(-999L);
                assertThat(stage.pinnedCount()).isZero();

                // Invalid and unchanged stage dimensions are ignored.
                stage.onStageSizeChanged(0, 400);
                stage.onStageSizeChanged(400, 0);
                final int prevWidth = stage.activeCardWidthPxForTest();
                stage.onStageSizeChanged(480, 600);
                stage.onStageSizeChanged(480, 600);
                assertThat(stage.activeCardWidthPxForTest()).isPositive();
                assertThat(prevWidth).isPositive();

                // Switch to CARD_DECK and verify resize preserves deck top focus on TV.
                stage.selectMode(SpatialMode.CARD_DECK);
                shadowOf(Looper.getMainLooper()).idle();
                stage.onStageSizeChanged(420, 560);
                shadowOf(Looper.getMainLooper()).idle();
                assertThat(stage.currentMode()).isEqualTo(SpatialMode.CARD_DECK);

                // Handling non-deck command while in 3D mode is a no-op.
                stage.selectMode(SpatialMode.HELIX_DEPTH);
                shadowOf(Looper.getMainLooper()).idle();
                stage.handleDeckCommand(R.id.spatial_deck_like);
                assertThat(stage.undoCount()).isZero();

                // Double close is idempotent.
                stage.close();
                stage.close();
                assertThat(stage.activeCardWidthPxForTest()).isZero();
                assertThat(stage.adpfSink()).isNull();
            } finally {
                stage.close();
                pool.close();
            }
        }
    }

    @Test
    public void spatialKeyInputHandlerCoversRepeatsChromePinButtonsAndDeckShortcuts() {
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).create()) {
            final Activity activity = controller.get();
            activity.getTheme().applyStyle(R.style.Playground_AlignedLoop, true);
            activity.setContentView(R.layout.activity_spatial_gallery);
            controller.start().resume().visible();
            final SharedRowPool pool = new SharedRowPool(8);
            final SpatialStageController stage =
                    new SpatialStageController(
                            activity,
                            new RecordingChrome(),
                            pool,
                            false,
                            null,
                            "COVER_FLOW_3D",
                            null);
            try {
                shadowOf(Looper.getMainLooper()).idle();

                // Repeating shoulder keys are consumed without cycling modes.
                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_R1,
                                        repeat(KeyEvent.KEYCODE_BUTTON_R1)))
                        .isTrue();
                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_L1,
                                        repeat(KeyEvent.KEYCODE_BUTTON_L1)))
                        .isTrue();
                assertThat(stage.currentMode()).isEqualTo(SpatialMode.COVER_FLOW_3D);

                // Confirm key with focus in chrome returns false.
                final View chip = activity.findViewById(R.id.spatial_mode_book);
                chip.setFocusableInTouchMode(true);
                assertThat(chip.requestFocus()).isTrue();
                shadowOf(activity).setCurrentFocus(chip);
                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_ENTER, down(KeyEvent.KEYCODE_ENTER)))
                        .isFalse();

                // Confirm key with focus on the card pin button returns false so button click runs.
                final SpatialHostViews.BaseSpatialHostView host = stage.activeHost();
                final View pinButton = host.getChildAt(0).findViewById(R.id.spatial_card_pin);
                pinButton.setFocusableInTouchMode(true);
                assertThat(pinButton.requestFocus()).isTrue();
                shadowOf(activity).setCurrentFocus(pinButton);
                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_DPAD_CENTER,
                                        down(KeyEvent.KEYCODE_DPAD_CENTER)))
                        .isFalse();

                // Confirm key with focus on host falls back to first visible / card 0 and pins.
                host.setFocusableInTouchMode(true);
                assertThat(host.requestFocus()).isTrue();
                shadowOf(activity).setCurrentFocus(host);
                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_NUMPAD_ENTER,
                                        down(KeyEvent.KEYCODE_NUMPAD_ENTER)))
                        .isTrue();
                assertThat(stage.pinnedCount()).isEqualTo(1);
                // Repeat confirm key returns false without unpinning.
                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_DPAD_CENTER,
                                        repeat(KeyEvent.KEYCODE_DPAD_CENTER)))
                        .isFalse();
                assertThat(stage.pinnedCount()).isEqualTo(1);

                // Switch to CARD_DECK and exercise L2 undo, DEL back, START reset, ENTER, unknown.
                stage.selectMode(SpatialMode.CARD_DECK);
                shadowOf(Looper.getMainLooper()).idle();
                final SpatialHostViews.BaseSpatialHostView deckHost = stage.activeHost();
                deckHost.setFocusableInTouchMode(true);
                assertThat(deckHost.requestFocus()).isTrue();
                shadowOf(activity).setCurrentFocus(deckHost);

                // Dismiss one card, then undo with KEYCODE_BUTTON_L2.
                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_DPAD_RIGHT,
                                        down(KeyEvent.KEYCODE_DPAD_RIGHT)))
                        .isTrue();
                advanceDeck(stage.deckController());
                assertThat(stage.undoCount()).isEqualTo(1);

                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_L2,
                                        down(KeyEvent.KEYCODE_BUTTON_L2)))
                        .isTrue();
                shadowOf(Looper.getMainLooper()).idle();
                assertThat(stage.undoCount()).isZero();

                // Dismiss again, undo with KEYCODE_DEL.
                assertThat(deckHost.requestFocus()).isTrue();
                shadowOf(activity).setCurrentFocus(deckHost);
                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_DPAD_LEFT,
                                        down(KeyEvent.KEYCODE_DPAD_LEFT)))
                        .isTrue();
                advanceDeck(stage.deckController());
                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_DEL, down(KeyEvent.KEYCODE_DEL)))
                        .isTrue();
                shadowOf(Looper.getMainLooper()).idle();
                assertThat(stage.undoCount()).isZero();

                // Dismiss again, reset with KEYCODE_BUTTON_START.
                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_Y, down(KeyEvent.KEYCODE_BUTTON_Y)))
                        .isTrue();
                advanceDeck(stage.deckController());
                assertThat(stage.deckRemainingCount()).isEqualTo(SpatialCardAdapter.CARD_COUNT - 1);
                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_START,
                                        down(KeyEvent.KEYCODE_BUTTON_START)))
                        .isTrue();
                shadowOf(Looper.getMainLooper()).idle();
                assertThat(stage.deckRemainingCount()).isEqualTo(SpatialCardAdapter.CARD_COUNT);

                // Unknown key passes through (returns false).
                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_VOLUME_UP,
                                        down(KeyEvent.KEYCODE_VOLUME_UP)))
                        .isFalse();

                // DPAD_UP focuses mode strip chip in CARD_DECK; repeat deck keys return CONSUME.
                activity.findViewById(R.id.spatial_mode_deck).setFocusableInTouchMode(true);
                assertThat(deckHost.requestFocus()).isTrue();
                shadowOf(activity).setCurrentFocus(deckHost);
                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_DPAD_RIGHT,
                                        repeat(KeyEvent.KEYCODE_DPAD_RIGHT)))
                        .isTrue();
                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_DPAD_UP, down(KeyEvent.KEYCODE_DPAD_UP)))
                        .isTrue();

                // Empty adapter in 3D mode returns false on confirm key cleanly.
                stage.selectMode(SpatialMode.COVER_FLOW_3D);
                shadowOf(Looper.getMainLooper()).idle();
                stage.activeAdapter().setCards(Collections.emptyList());
                shadowOf(activity).setCurrentFocus(null);
                assertThat(
                                stage.handleSpatialKeyDown(
                                        KeyEvent.KEYCODE_DPAD_CENTER,
                                        down(KeyEvent.KEYCODE_DPAD_CENTER)))
                        .isFalse();
            } finally {
                stage.close();
                pool.close();
            }
        }
    }

    @Test
    public void spatialDeckControllerClampsSwipeBadgesAndGuardsUnknownIdsAndEmptyDeck() {
        assertThat(SpatialDeckController.clampUnit(Float.NaN)).isZero();
        assertThat(SpatialDeckController.clampUnit(Float.POSITIVE_INFINITY)).isZero();
        assertThat(SpatialDeckController.clampUnit(-0.25f)).isZero();
        assertThat(SpatialDeckController.clampUnit(0f)).isZero();
        assertThat(SpatialDeckController.clampUnit(0.45f)).isCloseTo(0.45f, within(1e-5f));
        assertThat(SpatialDeckController.clampUnit(1.8f)).isEqualTo(1f);

        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).create()) {
            final Activity activity = controller.get();
            activity.getTheme().applyStyle(R.style.Playground_AlignedLoop, true);
            activity.setContentView(R.layout.activity_spatial_gallery);
            controller.start().resume().visible();
            final SharedRowPool pool = new SharedRowPool(8);
            final SpatialStageController stage =
                    new SpatialStageController(
                            activity, new RecordingChrome(), pool, true, null, "CARD_DECK", null);
            final List<SpatialCard> catalog = SpatialCatalog.buildCatalog(activity.getResources());
            final Map<Long, SpatialCard> byId = new HashMap<>();
            final java.util.ArrayList<Long> ids = new java.util.ArrayList<>();
            for (final SpatialCard card : catalog) {
                ids.add(Long.valueOf(card.mId));
                byId.put(Long.valueOf(card.mId), card);
            }
            final SpatialGalleryState state = new SpatialGalleryState(ids);
            final SpatialCardSizing sizing = new SpatialCardSizing(1f, true, 0);
            final SpatialGalleryChrome controls =
                    new SpatialGalleryChrome(activity, stage, catalog.size(), true);
            final SpatialDeckController deck =
                    new SpatialDeckController(
                            activity, stage, state, sizing, byId, controls, null, true);
            try {
                shadowOf(Looper.getMainLooper()).idle();

                // Unknown ids are safely ignored by dismiss, focus, and undo restore.
                deck.onCardDismissed(-1L, CardDeckTouchController.SwipeDirection.LEFT);
                deck.onCardFocused(-1L);
                deck.restoreCardToDeckTop(-1L);
                assertThat(state.order()).hasSize(catalog.size());

                // Focusing the already-top card updates status without reordering.
                deck.onCardFocused(ids.get(0).longValue());
                final TextView status = activity.findViewById(R.id.spatial_status);
                assertThat(status.getText().toString()).contains(catalog.get(0).mTitle);

                // Unknown command id is safely ignored; reset command resets cleanly.
                deck.handleCommand(999_999);
                deck.handleCommand(R.id.spatial_deck_reset);
                assertThat(status.getText().toString())
                        .contains(activity.getString(R.string.spatial_action_reset));

                // Dismissing with DOWN and NONE directions works cleanly.
                deck.onCardDismissed(
                        ids.get(0).longValue(), CardDeckTouchController.SwipeDirection.DOWN);
                deck.onCardDismissed(
                        ids.get(1).longValue(), CardDeckTouchController.SwipeDirection.NONE);
                assertThat(state.order()).hasSize(catalog.size() - 2);

                // Undo restores card when undo button holds focus and stack becomes empty.
                final View undoButton = activity.findViewById(R.id.spatial_deck_undo);
                undoButton.setFocusableInTouchMode(true);
                undoButton.setEnabled(true);
                undoButton.requestFocus();
                deck.restoreCardToDeckTop(ids.get(1).longValue());
                assertThat(state.order().get(0)).isEqualTo(ids.get(1));

                // Empty state resolves to empty list and skips centering/focusing.
                for (final Long id : new java.util.ArrayList<>(state.order())) {
                    state.dismiss(id);
                }
                assertThat(deck.resolveDeckCards()).isEmpty();
                deck.centerTopCard();
                deck.focusTopCardAfterRelayout();
            } finally {
                deck.close();
                stage.close();
                pool.close();
            }
        }
    }

    private static KeyEvent down(final int keyCode) {
        return new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
    }

    private static KeyEvent repeat(final int keyCode) {
        return new KeyEvent(0L, 10L, KeyEvent.ACTION_DOWN, keyCode, 1);
    }

    private static void advanceDeck(final CardDeckTouchController controller) {
        for (int step = 0; step < 60 && controller.isAnimating(); step++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class RecordingChrome implements SpatialStageController.Chrome {
        @Override
        public void onHostAttached(final View host, final int hint) {}
    }

    private static final class RecordingPinToggle
            implements SpatialCardAdapter.OnPinToggleListener {
        private long mLastCardId = -1L;

        @Override
        public void onTogglePin(final long cardId) {
            mLastCardId = cardId;
        }
    }
}
