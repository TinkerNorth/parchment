// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.time.Duration;
import mobi.parchment.domain.spatial.SpatialMode;
import mobi.parchment.generated.SpatialGalleryCardFactory;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.spatial.SpatialCardAdapter;
import mobi.parchment.ui.widget.SpatialHostViews;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.HapticDetentConfig;
import mobi.parchment.widget.adapterview.SpatialMotionPolicy;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
public final class SpatialGalleryTest {

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void allSevenSpatialModesSwitchCleanlyAndCenterCardZeroOnFrameZero() {
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        final SpatialGalleryActivity activity = controller.get();
        shadowOf(Looper.getMainLooper()).idle();

        // 1. Cover Flow 3D default
        assertThat(activity.currentMode()).isEqualTo(SpatialMode.COVER_FLOW_3D);
        final SpatialHostViews.BaseSpatialHostView coverFlow = activity.activeHost();
        assertThat(coverFlow).isInstanceOf(SpatialHostViews.ShelfHostView.class);
        assertThat(coverFlow.getItemMotionPolicy()).isInstanceOf(SpatialMotionPolicy.class);
        assertThat(coverFlow.isTapToSnapEnabled()).isTrue();
        assertThat(coverFlow.getMagneticSnapPolicy()).isNotNull();
        assertThat(coverFlow.getHapticDetentConfig()).isEqualTo(HapticDetentConfig.defaults());
        assertThat(coverFlow.isGpuWorkloadHintsEnabled()).isTrue();
        assertThat(coverFlow.isTouchPredictionEnabled()).isTrue();
        assertThat(activity.<View>findViewById(R.id.spatial_deck_controls).getVisibility())
                .isEqualTo(View.GONE);
        final View coverZero = findChildByPosition(coverFlow, 0);
        assertThat(coverZero.getClipToOutline()).isTrue();
        assertThat(Math.abs(coverZero.getRotationY())).isLessThan(0.5f);
        assertThat(coverZero.getScaleX()).isCloseTo(1f, within(0.02f));
        final View coverOne = findChildByPosition(coverFlow, 1);
        assertThat(Math.abs(coverOne.getRotationY())).isGreaterThan(5f);

        // 2. Cylindrical Wheel (circular + aligned so card 0 starts centered at 0 degrees)
        activity.findViewById(R.id.spatial_mode_cylinder).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(activity.currentMode()).isEqualTo(SpatialMode.CYLINDRICAL_WHEEL);
        final SpatialHostViews.BaseSpatialHostView cylinder = activity.activeHost();
        assertThat(cylinder).isInstanceOf(SpatialHostViews.CircularWheelHostView.class);
        final View cylinderZero = findChildByPosition(cylinder, 0);
        assertThat(Math.abs(cylinderZero.getRotationY())).isLessThan(0.5f);
        assertThat(cylinderZero.getScaleX()).isCloseTo(1f, within(0.02f));
        assertThat(cylinder.getChildCount()).isGreaterThanOrEqualTo(3);

        // 3. Card Cube (pager)
        activity.findViewById(R.id.spatial_mode_cube).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(activity.currentMode()).isEqualTo(SpatialMode.CARD_CUBE);
        final SpatialHostViews.BaseSpatialHostView cube = activity.activeHost();
        assertThat(cube).isInstanceOf(SpatialHostViews.PagerHostView.class);
        assertThat(Math.abs(findChildByPosition(cube, 0).getRotationY())).isLessThan(0.5f);

        // 4. Book Flip (pager)
        activity.findViewById(R.id.spatial_mode_book).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(activity.currentMode()).isEqualTo(SpatialMode.BOOK_FLIP);
        final SpatialHostViews.BaseSpatialHostView book = activity.activeHost();
        assertThat(book).isInstanceOf(SpatialHostViews.PagerHostView.class);
        assertThat(Math.abs(findChildByPosition(book, 0).getRotationY())).isLessThan(0.5f);

        // 5. Accordion Fold (0dp spacing so creases meet cleanly)
        activity.findViewById(R.id.spatial_mode_accordion).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(activity.currentMode()).isEqualTo(SpatialMode.ACCORDION_FOLD);
        final SpatialHostViews.BaseSpatialHostView accordion = activity.activeHost();
        assertThat(accordion).isInstanceOf(SpatialHostViews.AccordionHostView.class);
        final View accZero = findChildByPosition(accordion, 0);
        final View accOne = findChildByPosition(accordion, 1);
        assertThat(accOne.getLeft()).isEqualTo(accZero.getRight());

        // 6. Helix Depth
        activity.findViewById(R.id.spatial_mode_helix).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(activity.currentMode()).isEqualTo(SpatialMode.HELIX_DEPTH);
        final SpatialHostViews.BaseSpatialHostView helix = activity.activeHost();
        assertThat(helix).isInstanceOf(SpatialHostViews.ShelfHostView.class);
        assertThat(Math.abs(findChildByPosition(helix, 0).getRotationY())).isLessThan(0.5f);
        assertThat(Math.abs(findChildByPosition(helix, 1).getTranslationY())).isGreaterThan(0.5f);

        // 7. Card Deck
        activity.findViewById(R.id.spatial_mode_deck).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(activity.currentMode()).isEqualTo(SpatialMode.CARD_DECK);
        final SpatialHostViews.BaseSpatialHostView deck = activity.activeHost();
        assertThat(deck).isInstanceOf(SpatialHostViews.DeckHostView.class);
        assertThat(activity.<View>findViewById(R.id.spatial_deck_controls).getVisibility())
                .isEqualTo(View.VISIBLE);
        assertThat(activity.deckController().isAttached()).isTrue();
        assertThat(activity.deckController().isTapBackgroundToFocusEnabled()).isTrue();

        controller.destroy();
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void interactivePinButtonTogglesInside3DCardsAcrossModesAndSurvivesRecreation() {
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        final SpatialGalleryActivity activity = controller.get();
        shadowOf(Looper.getMainLooper()).idle();

        final TextView status = activity.findViewById(R.id.spatial_status);
        final View cardZero = findChildByPosition(activity.activeHost(), 0);
        final Button pinZero = cardZero.findViewById(R.id.spatial_card_pin);
        assertThat(pinZero.getText().toString()).isEqualTo("★ Pin");

        pinZero.performClick();
        assertThat(pinZero.getText().toString()).isEqualTo("★ Pinned");
        assertThat(activity.pinnedCount()).isEqualTo(1);
        assertThat(status.getText().toString()).contains("1 pinned");

        // Click pin inside a 3D-rotated neighbor card as well.
        final View rotatedCard = findChildByPosition(activity.activeHost(), 1);
        assertThat(Math.abs(rotatedCard.getRotationY())).isGreaterThan(5f);
        final Button pinOne = rotatedCard.findViewById(R.id.spatial_card_pin);
        pinOne.performClick();
        assertThat(pinOne.getText().toString()).isEqualTo("★ Pinned");
        assertThat(activity.pinnedCount()).isEqualTo(2);
        assertThat(status.getText().toString()).contains("2 pinned");

        // Switch to Card Deck and toggle card 0 pin off inside the deck.
        activity.findViewById(R.id.spatial_mode_deck).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        final View deckFront = findChildByPosition(activity.activeHost(), 0);
        final Button deckPin = deckFront.findViewById(R.id.spatial_card_pin);
        assertThat(deckPin.getText().toString()).isEqualTo("★ Pinned");
        deckPin.performClick();
        assertThat(deckPin.getText().toString()).isEqualTo("★ Pin");
        assertThat(activity.pinnedCount()).isEqualTo(1);

        // Recreate preserves mode and pinned IDs.
        controller.recreate();
        shadowOf(Looper.getMainLooper()).idle();
        final SpatialGalleryActivity restored = controller.get();
        assertThat(restored.currentMode()).isEqualTo(SpatialMode.CARD_DECK);
        assertThat(restored.pinnedCount()).isEqualTo(1);
        final TextView restoredStatus = restored.findViewById(R.id.spatial_status);
        assertThat(restoredStatus.getText().toString()).contains("1 pinned");

        controller.destroy();
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void cardDeckSupportsDismissBadgesMultiStepUndoEmptyStateAndReset() {
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        final SpatialGalleryActivity activity = controller.get();
        activity.findViewById(R.id.spatial_mode_deck).performClick();
        shadowOf(Looper.getMainLooper()).idle();

        final Button undoButton = activity.findViewById(R.id.spatial_deck_undo);
        final View emptyOverlay = activity.findViewById(R.id.spatial_deck_empty);
        assertThat(activity.deckRemainingCount()).isEqualTo(SpatialCardAdapter.CARD_COUNT);
        assertThat(undoButton.getText().toString()).isEqualTo("Undo (0)");
        assertThat(undoButton.isEnabled()).isFalse();
        assertThat(emptyOverlay.getVisibility()).isEqualTo(View.GONE);

        // Verify swipe badge alpha updates directly without allocations.
        activity.updateSwipeBadges(0.8f, 0f, 0f);
        assertThat(activity.<View>findViewById(R.id.spatial_badge_like).getAlpha())
                .isCloseTo(0.8f, within(0.01f));
        activity.updateSwipeBadges(0f, 0.7f, 0f);
        assertThat(activity.<View>findViewById(R.id.spatial_badge_nope).getAlpha())
                .isCloseTo(0.7f, within(0.01f));
        activity.updateSwipeBadges(0f, 0f, 0.9f);
        assertThat(activity.<View>findViewById(R.id.spatial_badge_super).getAlpha())
                .isCloseTo(0.9f, within(0.01f));

        // Dismiss Left (Nope), Right (Like), and Up (Super).
        activity.findViewById(R.id.spatial_deck_nope).performClick();
        advanceDeckAnimations(activity.deckController());
        assertThat(activity.deckRemainingCount()).isEqualTo(SpatialCardAdapter.CARD_COUNT - 1);
        assertThat(activity.undoCount()).isEqualTo(1);
        assertThat(undoButton.getText().toString()).isEqualTo("Undo (1)");
        assertThat(undoButton.isEnabled()).isTrue();
        assertThat(activity.<View>findViewById(R.id.spatial_badge_super).getAlpha()).isEqualTo(0f);

        activity.findViewById(R.id.spatial_deck_like).performClick();
        advanceDeckAnimations(activity.deckController());
        activity.findViewById(R.id.spatial_deck_super).performClick();
        advanceDeckAnimations(activity.deckController());
        assertThat(activity.deckRemainingCount()).isEqualTo(SpatialCardAdapter.CARD_COUNT - 3);
        assertThat(activity.undoCount()).isEqualTo(3);
        assertThat(undoButton.getText().toString()).isEqualTo("Undo (3)");

        // Survives recreation and still supports multi-step undo.
        controller.recreate();
        shadowOf(Looper.getMainLooper()).idle();
        final SpatialGalleryActivity restored = controller.get();
        final Button restoredUndo = restored.findViewById(R.id.spatial_deck_undo);
        assertThat(restored.deckRemainingCount()).isEqualTo(SpatialCardAdapter.CARD_COUNT - 3);
        assertThat(restored.undoCount()).isEqualTo(3);
        assertThat(restoredUndo.getText().toString()).isEqualTo("Undo (3)");
        assertThat(restoredUndo.isEnabled()).isTrue();

        restoredUndo.performClick();
        shadowOf(Looper.getMainLooper()).idle();
        restoredUndo.performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(restored.deckRemainingCount()).isEqualTo(SpatialCardAdapter.CARD_COUNT - 1);
        assertThat(restored.undoCount()).isEqualTo(1);
        assertThat(restoredUndo.getText().toString()).isEqualTo("Undo (1)");

        // Dismiss all remaining cards to reach empty overlay, then reset.
        final View likeButton = restored.findViewById(R.id.spatial_deck_like);
        for (int guard = 0; guard < 20 && restored.deckRemainingCount() > 0; guard++) {
            likeButton.performClick();
            advanceDeckAnimations(restored.deckController());
        }
        assertThat(restored.deckRemainingCount()).isZero();
        assertThat(restored.<View>findViewById(R.id.spatial_deck_empty).getVisibility())
                .isEqualTo(View.VISIBLE);
        assertThat(restored.<View>findViewById(R.id.spatial_swipe_overlay).getVisibility())
                .isEqualTo(View.GONE);

        restored.findViewById(R.id.spatial_deck_empty_reset).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(restored.deckRemainingCount()).isEqualTo(SpatialCardAdapter.CARD_COUNT);
        assertThat(restored.undoCount()).isZero();
        assertThat(restored.<View>findViewById(R.id.spatial_deck_empty).getVisibility())
                .isEqualTo(View.GONE);
        assertThat(restoredUndo.getText().toString()).isEqualTo("Undo (0)");
        assertThat(restoredUndo.isEnabled()).isFalse();

        controller.destroy();
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void cardDeckPeekingBackgroundFocusPromotesCardToDeckTop() {
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        final SpatialGalleryActivity activity = controller.get();
        activity.findViewById(R.id.spatial_mode_deck).performClick();
        shadowOf(Looper.getMainLooper()).idle();

        final SpatialHostViews.BaseSpatialHostView deck = activity.activeHost();
        final long secondCardId = deck.getItemIdAtPosition(1);
        final CardDeckTouchController deckController = activity.deckController();
        assertThat(deckController.bringToFront(1)).isTrue();
        shadowOf(Looper.getMainLooper()).idle();

        assertThat(deck.getItemIdAtPosition(0)).isEqualTo(secondCardId);
        assertThat(activity.<TextView>findViewById(R.id.spatial_status).getText().toString())
                .contains("Focused");

        controller.destroy();
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void compiledFactoryMatchesXmlInflationAndAdpfSinkClosesOnDestroy() {
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        final SpatialGalleryActivity activity = controller.get();
        shadowOf(Looper.getMainLooper()).idle();

        assertThat(activity.activeAdapter().viewFactory())
                .isSameAs(SpatialGalleryCardFactory.INSTANCE);

        final FrameLayout stage = activity.findViewById(R.id.spatial_stage);
        final View compiled = SpatialGalleryCardFactory.INSTANCE.createView(activity, stage, 0);
        final View inflated =
                LayoutInflater.from(activity).inflate(R.layout.spatial_gallery_card, stage, false);

        assertThat(compiled.getClass()).isEqualTo(inflated.getClass());
        assertThat(((ViewGroup) compiled).getChildCount())
                .isEqualTo(((ViewGroup) inflated).getChildCount());
        assertThat(compiled.<View>findViewById(R.id.spatial_card_art)).isNotNull();
        assertThat(compiled.<View>findViewById(R.id.spatial_card_badge)).isNotNull();
        assertThat(compiled.<View>findViewById(R.id.spatial_card_pin)).isNotNull();
        assertThat(compiled.<View>findViewById(R.id.spatial_card_title)).isNotNull();
        assertThat(compiled.<View>findViewById(R.id.spatial_card_subtitle)).isNotNull();
        assertThat(compiled.<View>findViewById(R.id.spatial_card_pin).getMinimumHeight())
                .isGreaterThanOrEqualTo(48);

        final SpatialHostViews.BaseSpatialHostView host = activity.activeHost();
        assertThat(activity.adpfSink()).isNotNull();
        assertThat(host.getWorkloadHintSink()).isSameAs(activity.adpfSink());

        controller.destroy();
        assertThat(host.getWorkloadHintSink()).isNull();
        assertThat(activity.adpfSink()).isNull();
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void doubleFontScaleFitsSpatialControlsAndStageWithoutClipping() {
        RuntimeEnvironment.setFontScale(2f);
        final ActivityController<SpatialGalleryActivity> controller =
                Robolectric.buildActivity(SpatialGalleryActivity.class).setup();
        final SpatialGalleryActivity activity = controller.get();
        shadowOf(Looper.getMainLooper()).idle();

        final TextView status = activity.findViewById(R.id.spatial_status);
        assertThat(status.getLayout()).isNotNull();
        final int lines = status.getLayout().getLineCount();
        assertThat(status.getLayout().getLineEnd(lines - 1)).isEqualTo(status.length());
        assertThat(status.getHeight()).isGreaterThanOrEqualTo(status.getLayout().getHeight());

        final View stage = activity.findViewById(R.id.spatial_stage);
        assertThat(stage.getWidth()).isPositive();
        assertThat(stage.getHeight()).isPositive();
        assertThat(activity.activeHost().getChildCount()).isPositive();

        activity.findViewById(R.id.spatial_mode_deck).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(activity.<View>findViewById(R.id.spatial_deck_controls).getVisibility())
                .isEqualTo(View.VISIBLE);
        assertThat(activity.activeHost().getChildCount()).isPositive();

        controller.destroy();
    }

    @Test
    public void menuFlagshipCardsLaunchFlagshipActivitiesAndPreserveBrowseTopics() {
        final MenuActivity home = Robolectric.buildActivity(MenuActivity.class).setup().get();
        assertThat(GalleryDriver.titles(home))
                .containsExactly(
                        "Layouts",
                        "Sections & shelves",
                        "Parallax",
                        "Scrolling & paging",
                        "Touch & focus",
                        "Data & recycling",
                        "Code guides",
                        "Custom setup");

        assertLaunches(home, R.id.open_spatial, SpatialGalleryActivity.class.getName());
        assertLaunches(home, R.id.open_editorial, EditorialIssueActivity.class.getName());
        assertLaunches(home, R.id.open_cinema, CoastalCinemaActivity.class.getName());
    }

    private static void assertLaunches(
            final MenuActivity home, final int cardId, final String expectedClassName) {
        final View card = home.findViewById(cardId);
        assertThat(card).isNotNull();
        assertThat(card.isFocusable()).isTrue();
        assertThat(card.performClick()).isTrue();
        final Intent launched = shadowOf(home).getNextStartedActivity();
        assertThat(launched).isNotNull();
        assertThat(launched.getComponent().getClassName()).isEqualTo(expectedClassName);
    }

    private static void advanceDeckAnimations(final CardDeckTouchController controller) {
        for (int step = 0; step < 60 && controller.isAnimating(); step++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(controller.isAnimating()).isFalse();
    }

    private static View findChildByPosition(
            final SpatialHostViews.BaseSpatialHostView host, final int position) {
        for (int index = 0; index < host.getChildCount(); index++) {
            final View child = host.getChildAt(index);
            if (host.getPositionForView(child) == position) {
                return child;
            }
        }
        throw new AssertionError("Missing spatial card at adapter position " + position);
    }
}
