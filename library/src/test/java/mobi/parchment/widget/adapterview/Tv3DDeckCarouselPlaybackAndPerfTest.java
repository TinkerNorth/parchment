// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.robolectric.Shadows.shadowOf;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Looper;
import android.provider.Settings;
import android.view.Display;
import android.view.KeyEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.accessibility.AccessibilityManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import mobi.parchment.R;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDisplayManager;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class Tv3DDeckCarouselPlaybackAndPerfTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private LinearLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class);
        mActivity = mController.setup().get();
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        mRoot = new LinearLayout(mActivity);
        mRoot.setOrientation(LinearLayout.VERTICAL);
        mActivity.setContentView(mRoot);
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        setTouchExploration(false);
        setSpokenAccessibilityEnabled(false);
    }

    @After
    public void tearDown() {
        try {
            if (mActivity != null) {
                Settings.Global.putFloat(
                        mActivity.getContentResolver(),
                        Settings.Global.ANIMATOR_DURATION_SCALE,
                        1f);
                setTouchExploration(false);
                setSpokenAccessibilityEnabled(false);
            }
        } finally {
            ParchmentViewTestFixtures.closeActivity(mController);
        }
    }

    // -------------------------------------------------------------------------
    // 1. MaskedCarouselView D-pad focal opening, circular wrap, wide TV, RTL, Indicator
    // -------------------------------------------------------------------------

    @Test
    public void maskedCarousel_dpadOpensCroppedPreviewToFullFocalWidthAcrossAllFivePresets() {
        final MaskedCarouselView.Preset[] presets = {
            MaskedCarouselView.Preset.HERO,
            MaskedCarouselView.Preset.CENTERED_HERO,
            MaskedCarouselView.Preset.MULTI_BROWSE,
            MaskedCarouselView.Preset.UNCONTAINED,
            MaskedCarouselView.Preset.FULL_SCREEN
        };
        for (final MaskedCarouselView.Preset preset : presets) {
            mRoot.removeAllViews();
            final FocusableCardAdapter adapter = new FocusableCardAdapter(mActivity, 6, true);
            final MaskedCarouselView<FocusableCardAdapter> carousel =
                    mountCarousel(adapter, preset, 600, 200, 220, false, false);
            final MaskedCarouselLayout layout = (MaskedCarouselLayout) carousel.sceneLayout();
            final int fullWidth = layout.getChildWidthMeasureSpecSize(0);
            assertThat(fullWidth).isGreaterThan(0);

            final View card0 = layout.getViewForPosition(0);
            assertThat(card0).isNotNull();
            assertThat(card0.requestFocus()).isTrue();
            assertThat(carousel.getPositionForView(carousel.findFocus())).isZero();

            // Step through items 1, 2, 3 via DPAD_RIGHT: every focused card must open to full
            // width (never trapped inside a 48dp preview sliver) with unclipped descendants.
            for (int target = 1; target <= 3; target++) {
                assertThat(dispatchKeyTap(carousel, KeyEvent.KEYCODE_DPAD_RIGHT))
                        .as("DPAD_RIGHT to %d in preset %s", target, preset)
                        .isTrue();
                assertThat(carousel.getPositionForView(carousel.findFocus()))
                        .as("Focused position in preset %s", preset)
                        .isEqualTo(target);
                final View tile = layout.getViewForPosition(target);
                assertThat(tile).isNotNull();
                assertThat(tile instanceof CarouselWindow).isTrue();
                final CarouselWindow window = (CarouselWindow) tile;
                assertThat(window.isCropped())
                        .as("Target %d must not remain cropped in preset %s", target, preset)
                        .isFalse();
                assertThat(window.getWidth())
                        .as("Target %d full width in preset %s", target, preset)
                        .isEqualTo(fullWidth);
                if (preset == MaskedCarouselView.Preset.UNCONTAINED) {
                    assertThat(layout.isNonFocalPreview(window, target))
                            .as("UNCONTAINED target %d must be fully exposed", target)
                            .isFalse();
                }
            }

            // Step back via DPAD_LEFT: previously leading preview card re-opens to full width.
            assertThat(dispatchKeyTap(carousel, KeyEvent.KEYCODE_DPAD_LEFT)).isTrue();
            assertThat(carousel.getPositionForView(carousel.findFocus())).isEqualTo(2);
            final CarouselWindow backTile = (CarouselWindow) layout.getViewForPosition(2);
            assertThat(backTile).isNotNull();
            assertThat(backTile.isCropped()).isFalse();
            assertThat(backTile.getWidth()).isEqualTo(fullWidth);
        }
    }

    @Test
    public void maskedCarousel_circularDpadWrapsShortestPathBothDirections() {
        final FocusableCardAdapter adapter = new FocusableCardAdapter(mActivity, 5, false);
        final MaskedCarouselView<FocusableCardAdapter> carousel =
                mountCarousel(
                        adapter,
                        MaskedCarouselView.Preset.CENTERED_HERO,
                        600,
                        200,
                        220,
                        true,
                        false);
        final MaskedCarouselLayout layout = (MaskedCarouselLayout) carousel.sceneLayout();
        final int fullWidth = layout.getChildWidthMeasureSpecSize(0);

        assertThat(layout.getViewForPosition(0).requestFocus()).isTrue();
        final long scrollAt0 = carousel.exactScrollOffset();

        // DPAD_LEFT from 0 wraps backward to item 4 via shortest path (-1 step, not +4 steps).
        assertThat(dispatchKeyTap(carousel, KeyEvent.KEYCODE_DPAD_LEFT)).isTrue();
        assertThat(carousel.getPositionForView(carousel.findFocus())).isEqualTo(4);
        assertThat(carousel.getCurrentFocalPosition()).isEqualTo(4);
        assertThat(layout.getViewForPosition(4).getWidth()).isEqualTo(fullWidth);
        final long scrollAt4 = carousel.exactScrollOffset();
        assertThat(scrollAt4).isLessThan(scrollAt0);

        // DPAD_RIGHT from 4 wraps forward back to item 0 via shortest path (+1 step).
        assertThat(dispatchKeyTap(carousel, KeyEvent.KEYCODE_DPAD_RIGHT)).isTrue();
        assertThat(carousel.getPositionForView(carousel.findFocus())).isZero();
        assertThat(carousel.getCurrentFocalPosition()).isZero();
        assertThat(layout.getViewForPosition(0).getWidth()).isEqualTo(fullWidth);
        assertThat(carousel.exactScrollOffset()).isEqualTo(scrollAt0);
    }

    @Test
    public void maskedCarousel_nonOverflowingWideTvNavigatesAllCardsEvenWithoutScrollTarget() {
        // 1920px wide TV with 3 cards: fits completely without scrolling -> hasAScrollTarget=false!
        final FocusableCardAdapter adapter = new FocusableCardAdapter(mActivity, 3, false);
        final MaskedCarouselView<FocusableCardAdapter> carousel =
                mountCarousel(
                        adapter,
                        MaskedCarouselView.Preset.MULTI_BROWSE,
                        1920,
                        400,
                        360,
                        false,
                        false);
        final MaskedCarouselLayout layout = (MaskedCarouselLayout) carousel.sceneLayout();
        assertThat(layout.hasAScrollTarget()).isFalse();
        assertThat(carousel.getChildCount()).isEqualTo(3);

        assertThat(layout.getViewForPosition(0).requestFocus()).isTrue();
        assertThat(carousel.getPositionForView(carousel.findFocus())).isZero();

        assertThat(dispatchKeyTap(carousel, KeyEvent.KEYCODE_DPAD_RIGHT)).isTrue();
        assertThat(carousel.getPositionForView(carousel.findFocus())).isEqualTo(1);

        assertThat(dispatchKeyTap(carousel, KeyEvent.KEYCODE_DPAD_RIGHT)).isTrue();
        assertThat(carousel.getPositionForView(carousel.findFocus())).isEqualTo(2);

        assertThat(dispatchKeyTap(carousel, KeyEvent.KEYCODE_DPAD_LEFT)).isTrue();
        assertThat(carousel.getPositionForView(carousel.findFocus())).isEqualTo(1);

        assertThat(dispatchKeyTap(carousel, KeyEvent.KEYCODE_DPAD_LEFT)).isTrue();
        assertThat(carousel.getPositionForView(carousel.findFocus())).isZero();
    }

    @Test
    public void
            maskedCarousel_rtlSyncsScrollDirectionManagerForKeylineNavigationAndSpatialMotion() {
        final FocusableCardAdapter adapter = new FocusableCardAdapter(mActivity, 5, false);
        final MaskedCarouselView<FocusableCardAdapter> carousel =
                mountCarousel(adapter, MaskedCarouselView.Preset.HERO, 400, 180, 200, false, true);
        final MaskedCarouselLayout layout = (MaskedCarouselLayout) carousel.sceneLayout();
        assertThat(carousel.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        assertThat(layout.getScrollDirectionManager().reversed()).isTrue();

        // SpatialMotionPolicy receives axisReversed == true in RTL MaskedCarouselView.
        final List<Boolean> observedAxisReversed = new ArrayList<>();
        carousel.setItemMotionPolicy(
                new TestInternalSpatialPolicy(
                        (pos, axisReversed) -> observedAxisReversed.add(axisReversed)));
        assertThat(observedAxisReversed).isNotEmpty();
        assertThat(observedAxisReversed).containsOnly(true);

        // In RTL, DPAD_LEFT advances forward from 0 -> 1 and opens card 1 to full width!
        assertThat(layout.getViewForPosition(0).requestFocus()).isTrue();
        final int fullWidth = layout.getChildWidthMeasureSpecSize(0);
        assertThat(dispatchKeyTap(carousel, KeyEvent.KEYCODE_DPAD_LEFT)).isTrue();
        assertThat(carousel.getPositionForView(carousel.findFocus())).isEqualTo(1);
        assertThat(layout.getViewForPosition(1).getWidth()).isEqualTo(fullWidth);

        // Switching to vertical clears horizontal RTL reversal on ScrollDirectionManager.
        carousel.setVertical(true);
        layoutView(carousel, 400, 400);
        assertThat(layout.getScrollDirectionManager().reversed()).isFalse();

        // Switching back to horizontal RTL restores reversal immediately.
        carousel.setVertical(false);
        layoutView(carousel, 400, 180);
        assertThat(layout.getScrollDirectionManager().reversed()).isTrue();
    }

    @Test
    public void maskedCarousel_heroWithFocusableInfoButtonExpandsCard1OnDpadRightAndDirectFocus() {
        mRoot.removeAllViews();
        final CoastalStyleCarouselAdapter adapter = new CoastalStyleCarouselAdapter(mActivity, 6);
        final MaskedCarouselView<CoastalStyleCarouselAdapter> carousel =
                mountCarousel(adapter, MaskedCarouselView.Preset.HERO, 900, 320, 220, false, false);
        final MaskedCarouselLayout layout = (MaskedCarouselLayout) carousel.sceneLayout();
        final int fullWidth = layout.getChildWidthMeasureSpecSize(0);
        final long focal1 = carousel.focalOffsetForPosition(1);
        assertThat(focal1).isPositive();

        final CarouselWindow window0 = (CarouselWindow) layout.getViewForPosition(0);
        final CarouselWindow window1 = (CarouselWindow) layout.getViewForPosition(1);
        assertThat(window0).isNotNull();
        assertThat(window1).isNotNull();
        assertThat(window0.isCropped()).isFalse();
        assertThat(window1.isCropped()).isTrue();

        // 1. Focus Hero card 0 (which contains a focusable (i) ImageButton just like
        //    CoastalCarousel) and press DPAD_RIGHT -> card 1 scrolls to focalScroll(1) and expands!
        assertThat(window0.requestFocus()).isTrue();
        assertThat(carousel.getPositionForView(carousel.findFocus())).isZero();
        assertThat(dispatchKeyTap(carousel, KeyEvent.KEYCODE_DPAD_RIGHT)).isTrue();
        assertThat(carousel.getPositionForView(carousel.findFocus())).isEqualTo(1);
        assertThat(carousel.exactScrollOffset()).isEqualTo(focal1);
        final CarouselWindow expanded1 = (CarouselWindow) layout.getViewForPosition(1);
        assertThat(expanded1).isNotNull();
        assertThat(expanded1.isCropped()).isFalse();
        assertThat(expanded1.getWidth()).isEqualTo(fullWidth);

        // 2. Step back to card 0, then move focus directly onto cropped card 1's (i) button
        //    (simulating FocusFinder bypassing CollectionNavigation) -> requestChildFocus must
        //    smoothly scroll card 1 to focalScroll(1) and expand it to full Hero width!
        assertThat(dispatchKeyTap(carousel, KeyEvent.KEYCODE_DPAD_LEFT)).isTrue();
        assertThat(carousel.exactScrollOffset()).isZero();
        final CarouselWindow preview1 = (CarouselWindow) layout.getViewForPosition(1);
        assertThat(preview1).isNotNull();
        assertThat(preview1.isCropped()).isTrue();
        final View infoBtn1 = preview1.findViewById(CoastalStyleCarouselAdapter.INFO_BUTTON_ID);
        assertThat(infoBtn1).isNotNull();
        assertThat(infoBtn1.requestFocus()).isTrue();
        for (int frame = 0; frame < 60 && carousel.exactScrollOffset() != focal1; frame++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
        assertThat(carousel.exactScrollOffset()).isEqualTo(focal1);
        final CarouselWindow directExpanded1 = (CarouselWindow) layout.getViewForPosition(1);
        assertThat(directExpanded1).isNotNull();
        assertThat(directExpanded1.isCropped()).isFalse();
        assertThat(directExpanded1.getWidth()).isEqualTo(fullWidth);
        assertThat(carousel.getCurrentFocalPosition()).isEqualTo(1);
    }

    @Test
    public void nestedShelfWrappedInRowLayout_restoresRememberedCardAcrossVerticalDpad() {
        mRoot.removeAllViews();
        final ShelfStateStore store = new ShelfStateStore();
        final ListView<BaseAdapter> outer = new ListView<>(mActivity);
        final List<ListView<?>> rails = new ArrayList<>();
        outer.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 2;
                    }

                    @Override
                    public Object getItem(final int position) {
                        return position;
                    }

                    @Override
                    public long getItemId(final int position) {
                        return 100L + position;
                    }

                    @Override
                    public boolean hasStableIds() {
                        return true;
                    }

                    @Override
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final LinearLayout row = new LinearLayout(mActivity);
                        row.setOrientation(LinearLayout.VERTICAL);
                        row.setLayoutParams(new ViewGroup.LayoutParams(600, 140));
                        final TextView title = new TextView(mActivity);
                        title.setText("Rail " + position);
                        row.addView(title, new LinearLayout.LayoutParams(600, 30));
                        final HorizontalListView shelf = new HorizontalListView(mActivity);
                        row.addView(shelf, new LinearLayout.LayoutParams(600, 110));
                        store.bind(
                                100L + position,
                                shelf,
                                new FixedBoxAdapter(mActivity, 8, 120, 100, true));
                        while (rails.size() <= position) {
                            rails.add(null);
                        }
                        rails.set(position, shelf);
                        return row;
                    }
                });
        mRoot.addView(outer, new LinearLayout.LayoutParams(600, 320));
        layoutView(outer, 600, 320);
        makeWindowVisible(outer);

        final ListView<?> rail0 = rails.get(0);
        final ListView<?> rail1 = rails.get(1);
        assertThat(rail0).isNotNull();
        assertThat(rail1).isNotNull();

        // Focus card 3 on Rail 0, then move DPAD_DOWN to Rail 1 (focuses card 0).
        assertThat(rail0.sceneLayout().getViewForPosition(3).requestFocus()).isTrue();
        assertThat(rail0.getPositionForView(rail0.findFocus())).isEqualTo(3);

        assertThat(dispatchKeyTap(outer, KeyEvent.KEYCODE_DPAD_DOWN)).isTrue();
        assertThat(rail1.hasFocus()).isTrue();
        assertThat(rail1.getPositionForView(rail1.findFocus())).isZero();

        // Move DPAD_UP back to Rail 0: ShelfStateStore MUST restore card 3 (not card 0 at x=0)!
        assertThat(dispatchKeyTap(outer, KeyEvent.KEYCODE_DPAD_UP)).isTrue();
        assertThat(rail0.hasFocus()).isTrue();
        assertThat(rail0.getPositionForView(rail0.findFocus())).isEqualTo(3);
    }

    @Test
    public void carouselIndicator_localizesDescriptionAndTracksCentered3DSpatialHost() {
        final CarouselIndicatorView indicator = new CarouselIndicatorView(mActivity);
        indicator.setPageState(5, 2, 0f);
        assertThat(indicator.getContentDescription().toString())
                .isEqualTo(
                        mActivity.getString(R.string.parchment_page_indicator_description, 3, 5));

        // Mount a centered horizontal ListView with 3D CoverFlow (cards 200px wide in 600px host).
        final HorizontalListView list = new HorizontalListView(mActivity);
        list.setSnapAlignment(SnapAlignment.CENTER);
        list.setAdapter(new FixedBoxAdapter(mActivity, 5, 200, 160, false));
        list.setItemMotionPolicy(CardTransformPresets.coverFlow3D());
        mRoot.addView(list, new LinearLayout.LayoutParams(600, 160));
        mRoot.addView(indicator, new LinearLayout.LayoutParams(200, 24));
        layoutView(list, 600, 160);
        layoutView(indicator, 200, 24);
        makeWindowVisible(list);
        makeWindowVisible(indicator);

        indicator.attachTo(list);
        assertThat(indicator.getPageCount()).isEqualTo(5);
        assertThat(indicator.getCurrentPage()).isZero();
        assertThat(indicator.getPageOffsetFraction()).isCloseTo(0f, within(0.02f));

        // Scroll by 100px (halfway to card 1): centered focal is page 0 with fraction ~0.5f.
        list.scrollByPixels(100);
        assertThat(indicator.getCurrentPage()).isZero();
        assertThat(indicator.getPageOffsetFraction()).isCloseTo(0.5f, within(0.05f));

        // Scroll to center card 2 (400px total): firstVisiblePosition is 1, but indicator MUST
        // report centered focal page 2!
        list.scrollByPixels(300);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(indicator.getCurrentPage()).isEqualTo(2);
        assertThat(indicator.getPageOffsetFraction()).isCloseTo(0f, within(0.05f));

        // Scroll to final card 4 (800px total): indicator MUST reach final page 4!
        list.scrollByPixels(400);
        assertThat(indicator.getCurrentPage()).isEqualTo(4);
        assertThat(indicator.getContentDescription().toString()).isEqualTo("Page 5 of 5");

        indicator.detach();
    }

    // -------------------------------------------------------------------------
    // 2. CarouselAutoPlayController TV focus pause, D-pad dwell reset & TV TalkBack
    // -------------------------------------------------------------------------

    @Test
    public void
            carouselAutoPlay_pausesOnNonTouchFocusResetsDwellOnDpadAndDetectsSpokenTvTalkBack() {
        final View outsideFocus = new View(mActivity);
        outsideFocus.setFocusable(true);
        outsideFocus.setFocusableInTouchMode(true);
        mRoot.addView(outsideFocus, new LinearLayout.LayoutParams(100, 40));

        final FocusableCardAdapter adapter = new FocusableCardAdapter(mActivity, 5, false);
        final MaskedCarouselView<FocusableCardAdapter> carousel =
                mountCarousel(adapter, MaskedCarouselView.Preset.HERO, 400, 180, 200, false, false);
        assertThat(outsideFocus.requestFocus()).isTrue();
        assertThat(carousel.hasFocus()).isFalse();
        assertThat(carousel.isInTouchMode()).isFalse();

        final FakeClock clock = new FakeClock(10_000L);
        final CarouselAutoPlayController controller = new CarouselAutoPlayController(clock);
        controller.setIntervalMillis(4_000L);
        controller.setResumeDelayMillis(1_500L);
        assertThat(controller.isPauseOnFocus()).isTrue();

        controller.attach(carousel);
        assertThat(controller.isRunning()).isTrue();

        // 1. Moving non-touch focus into the carousel pauses auto-play immediately.
        final View card0 = carousel.sceneLayout().getViewForPosition(0);
        assertThat(card0).isNotNull();
        assertThat(card0.requestFocus()).isTrue();
        assertThat(carousel.hasFocus()).isTrue();
        assertThat(controller.isRunning()).isFalse();

        clock.advanceBy(8_000L);
        controller.onScheduledRun();
        assertThat(controller.getCurrentPosition()).isZero();

        // Leaving carousel resumes auto-play cleanly.
        assertThat(outsideFocus.requestFocus()).isTrue();
        assertThat(carousel.hasFocus()).isFalse();
        assertThat(controller.isRunning()).isTrue();

        // 2. With pauseOnFocus(false), TV D-pad navigation resets dwell & enforces resume delay.
        controller.setPauseOnFocus(false);
        assertThat(card0.requestFocus()).isTrue();
        assertThat(controller.isRunning()).isTrue();
        clock.advanceBy(2_000L);
        controller.onScheduledRun();
        assertThat(controller.getProgress()).isCloseTo(0.5f, within(0.02f));

        assertThat(dispatchKeyTap(carousel, KeyEvent.KEYCODE_DPAD_RIGHT)).isTrue();
        assertThat(controller.getCurrentPosition()).isEqualTo(1);
        assertThat(controller.getProgress()).isCloseTo(0f, within(0.001f));
        assertThat(controller.isRunning()).isFalse(); // Waiting during mResumeDelayMillis!

        clock.advanceBy(1_000L);
        controller.onScheduledRun();
        assertThat(controller.isRunning()).isFalse();

        clock.advanceBy(500L);
        controller.onScheduledRun();
        assertThat(controller.isRunning()).isTrue();

        // 3. Touchscreen-less Android TV TalkBack (isTouchExplorationEnabled == false,
        //    isEnabled == true, FEEDBACK_SPOKEN service active) pauses auto-play!
        setTouchExploration(false);
        setSpokenAccessibilityEnabled(true);
        controller.onTouchExplorationStateChanged();
        assertThat(controller.isRunning()).isFalse();

        setSpokenAccessibilityEnabled(false);
        controller.onTouchExplorationStateChanged();
        assertThat(controller.isRunning()).isTrue();

        controller.detach();
    }

    // -------------------------------------------------------------------------
    // 3. CardDeckTouchController D-pad/gamepad control & focus continuity
    // -------------------------------------------------------------------------

    @Test
    public void cardDeck_dpadGamepadDismissUndoAndFocusContinuity() {
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        final SoundRecordingHorizontalListView deck =
                new SoundRecordingHorizontalListView(mActivity);
        deck.setSnapAlignment(SnapAlignment.CENTER);
        deck.setAdapter(new FixedBoxAdapter(mActivity, 5, 160, 200, true));
        deck.setItemMotionPolicy(CardTransformPresets.cardDeckStack());
        mRoot.addView(deck, new LinearLayout.LayoutParams(600, 240));
        layoutView(deck, 600, 240);
        makeWindowVisible(deck);

        final CardDeckTouchController controller = new CardDeckTouchController();
        controller.setAllowedDirections(true, true, false, false);
        assertThat(controller.isKeyboardControlEnabled()).isTrue();

        final List<CardDeckTouchController.SwipeDirection> dismissed = new ArrayList<>();
        final List<Integer> undonePositions = new ArrayList<>();
        controller.setOnCardDismissedListener((pos, id, dir) -> dismissed.add(dir));
        controller.setOnCardUndoListener((pos, id, prevDir) -> undonePositions.add(pos));
        controller.attach(deck);

        final View card0 = deck.sceneLayout().getViewForPosition(0);
        final View card1 = deck.sceneLayout().getViewForPosition(1);
        final View card2 = deck.sceneLayout().getViewForPosition(2);
        assertThat(card0).isNotNull();
        assertThat(card1).isNotNull();
        assertThat(card2).isNotNull();
        assertThat(card0.requestFocus()).isTrue();
        assertThat(card0.hasFocus()).isTrue();

        // Disallowed UP/DOWN keys must NOT be swallowed so TV focus can escape the deck.
        assertThat(dispatchKeyTap(deck, KeyEvent.KEYCODE_DPAD_UP)).isFalse();
        assertThat(dispatchKeyTap(deck, KeyEvent.KEYCODE_DPAD_DOWN)).isFalse();
        // BUTTON_B must NOT be swallowed when undo stack is empty, and BACK is NEVER swallowed.
        assertThat(dispatchKeyTap(deck, KeyEvent.KEYCODE_BUTTON_B)).isFalse();
        assertThat(dispatchKeyTap(deck, KeyEvent.KEYCODE_BACK)).isFalse();

        // DPAD_RIGHT dismisses card 0, plays navigation sound, and transfers focus to card 1!
        deck.mSounds.clear();
        assertThat(dispatchKeyTap(deck, KeyEvent.KEYCODE_DPAD_RIGHT)).isTrue();
        assertThat(dismissed).containsExactly(CardDeckTouchController.SwipeDirection.RIGHT);
        assertThat(deck.mSounds).contains(SoundEffectConstants.NAVIGATION_RIGHT);
        assertThat(card0.hasFocus()).isFalse();
        assertThat(card1.hasFocus()).isTrue();

        // Gamepad BUTTON_X dismisses card 1 to LEFT and transfers focus to card 2!
        assertThat(dispatchKeyTap(deck, KeyEvent.KEYCODE_BUTTON_X)).isTrue();
        assertThat(dismissed)
                .containsExactly(
                        CardDeckTouchController.SwipeDirection.RIGHT,
                        CardDeckTouchController.SwipeDirection.LEFT);
        assertThat(card1.hasFocus()).isFalse();
        assertThat(card2.hasFocus()).isTrue();

        // KEYCODE_BACK is STILL never swallowed even when canUndo() is true!
        assertThat(controller.canUndo()).isTrue();
        assertThat(dispatchKeyTap(deck, KeyEvent.KEYCODE_BACK)).isFalse();

        // KEYCODE_BUTTON_B undoes card 1 in non-touch mode and transfers focus back to card 1!
        deck.mSounds.clear();
        assertThat(dispatchKeyTap(deck, KeyEvent.KEYCODE_BUTTON_B)).isTrue();
        assertThat(undonePositions).containsExactly(1);
        assertThat(deck.mSounds).contains(SoundEffectConstants.CLICK);
        assertThat(card1.hasFocus()).isTrue();

        // KEYCODE_DEL undoes card 0 and transfers focus back to card 0!
        assertThat(dispatchKeyTap(deck, KeyEvent.KEYCODE_DEL)).isTrue();
        assertThat(undonePositions).containsExactly(1, 0);
        assertThat(card0.hasFocus()).isTrue();

        // bringToFront(3) transfers focus to card 3!
        assertThat(controller.bringToFront(3)).isTrue();
        layoutView(deck, 600, 240);
        final View card3 = deck.sceneLayout().getViewForPosition(3);
        assertThat(card3).isNotNull();
        assertThat(card3.hasFocus()).isTrue();

        // Disabling keyboard control stops intercepting DPAD_RIGHT.
        controller.setKeyboardControlEnabled(false);
        assertThat(controller.isKeyboardControlEnabled()).isFalse();
        final int dismissedBefore = dismissed.size();
        dispatchKeyTap(deck, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(dismissed).hasSize(dismissedBefore);

        controller.detach();
    }

    // -------------------------------------------------------------------------
    // 4. 3D Spatial Motion: focus centering, Z-order boost, saveLayer-free draw, 4K camera
    // -------------------------------------------------------------------------

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void spatialMotion3D_focusCenteringZOrderSaveLayerFreeFastPathAndSevereSpecularSkip() {
        // 4a. Non-touch D-pad centers focused card cleanly under CoverFlow3D.
        final NonTouchHorizontalListView list = new NonTouchHorizontalListView(mActivity);
        list.setSnapAlignment(SnapAlignment.CENTER);
        list.setAdapter(new FixedBoxAdapter(mActivity, 8, 200, 180, true));
        list.setItemMotionPolicy(CardTransformPresets.coverFlow3D());
        mRoot.addView(list, new LinearLayout.LayoutParams(600, 200));
        layoutView(list, 600, 200);
        makeWindowVisible(list);
        assertThat(list.isInTouchMode()).isFalse();

        final View card0 = list.sceneLayout().getViewForPosition(0);
        assertThat(card0).isNotNull();
        assertThat(card0.requestFocus()).isTrue();

        // Move via DPAD_RIGHT to card 1 and card 2 -> each becomes centered & flat (rotationY ~ 0)!
        for (int target = 1; target <= 2; target++) {
            assertThat(dispatchKeyTap(list, KeyEvent.KEYCODE_DPAD_RIGHT)).isTrue();
            assertThat(list.getPositionForView(list.findFocus())).isEqualTo(target);
            final View focused = list.sceneLayout().getViewForPosition(target);
            assertThat(focused).isNotNull();
            final float center = (focused.getLeft() + focused.getRight()) * 0.5f;
            assertThat(center).isCloseTo(300f, within(2f));
            assertThat(Math.abs(focused.getRotationY())).isLessThan(1f);
        }

        // 4b. Focused non-culled child gets Z-order boost above overlapping siblings.
        final View leftSibling = list.sceneLayout().getViewForPosition(1);
        assertThat(leftSibling).isNotNull();
        assertThat(leftSibling.requestFocus()).isTrue();
        final int childCount = list.getChildCount();
        final int topChildIndex = list.getChildDrawingOrder(childCount, childCount - 1);
        assertThat(list.getChildAt(topChildIndex)).isSameAs(leftSibling);

        // 4c. Mali-G31 saveLayer-free fast path for opaque clipToOutline rounded-rect cards vs
        //     saveLayer + SRC_ATOP for unclipped transparent-corner shapes.
        mRoot.removeAllViews();
        final HorizontalListView opaqueList = new HorizontalListView(mActivity);
        opaqueList.setAdapter(new RoundedCardAdapter(mActivity, 2, true));
        mRoot.addView(opaqueList, new LinearLayout.LayoutParams(240, 120));
        layoutView(opaqueList, 240, 120);
        opaqueList.setItemMotionPolicy(
                (SpatialMotionPolicy)
                        (pose, out) -> {
                            out.setDimAlpha(0.5f);
                            out.setSpecularIntensity(0.3f);
                        });
        final Bitmap opaqueBmp = Bitmap.createBitmap(240, 120, Bitmap.Config.ARGB_8888);
        final SaveLayerCountingCanvas opaqueCanvas = new SaveLayerCountingCanvas(opaqueBmp);
        opaqueList.draw(opaqueCanvas);
        opaqueBmp.recycle();
        assertThat(opaqueCanvas.mSaveLayerCount).isZero();
        assertThat(opaqueCanvas.mRoundRectDrawCount)
                .isGreaterThanOrEqualTo(4); // 2 cards * (dim+spec)

        // Under ThermalGovernor.Tier.SEVERE, specular sheen is skipped (only dim draws: 2 vs 4)!
        final FakeThermalSource severeSource = new FakeThermalSource();
        severeSource.mStatus = ThermalGovernor.STATUS_SEVERE;
        final ThermalGovernor severeGov = new ThermalGovernor(severeSource);
        severeGov.update(1_000_000_000L);
        assertThat(severeGov.tier()).isEqualTo(ThermalGovernor.Tier.SEVERE);
        ((AbstractAdapterView<?, ?>) opaqueList)
                .mFramePipeline.mTelemetry.installThermalGovernorForTest(severeGov);
        final Bitmap severeBmp = Bitmap.createBitmap(240, 120, Bitmap.Config.ARGB_8888);
        final SaveLayerCountingCanvas severeCanvas = new SaveLayerCountingCanvas(severeBmp);
        opaqueList.draw(severeCanvas);
        severeBmp.recycle();
        assertThat(severeCanvas.mSaveLayerCount).isZero();
        assertThat(severeCanvas.mRoundRectDrawCount).isEqualTo(2); // dim only, specular skipped!

        // Unclipped GradientDrawable card (clipToOutline == false) still uses saveLayer + SRC_ATOP.
        mRoot.removeAllViews();
        final HorizontalListView unclippedList = new HorizontalListView(mActivity);
        unclippedList.setAdapter(new RoundedCardAdapter(mActivity, 1, false));
        mRoot.addView(unclippedList, new LinearLayout.LayoutParams(120, 120));
        layoutView(unclippedList, 120, 120);
        unclippedList.setItemMotionPolicy(
                (SpatialMotionPolicy)
                        (pose, out) -> {
                            out.setDimAlpha(0.5f);
                            out.setSpecularIntensity(0.2f);
                        });
        final Bitmap unclippedBmp = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888);
        final SaveLayerCountingCanvas unclippedCanvas = new SaveLayerCountingCanvas(unclippedBmp);
        unclippedList.draw(unclippedCanvas);
        assertThat(unclippedCanvas.mSaveLayerCount).isEqualTo(1);
        assertThat(unclippedBmp.getPixel(2, 2)).isEqualTo(Color.TRANSPARENT);
        unclippedBmp.recycle();

        // CarouselWindow also uses the saveLayer-free fast path!
        mRoot.removeAllViews();
        final MaskedCarouselView<FocusableCardAdapter> carousel =
                mountCarousel(
                        new FocusableCardAdapter(mActivity, 3, false),
                        MaskedCarouselView.Preset.HERO,
                        300,
                        120,
                        200,
                        false,
                        false);
        carousel.setCardCornerRadius(16f);
        carousel.setItemMotionPolicy((SpatialMotionPolicy) (pose, out) -> out.setDimAlpha(0.4f));
        final Bitmap cwBmp = Bitmap.createBitmap(300, 120, Bitmap.Config.ARGB_8888);
        final SaveLayerCountingCanvas cwCanvas = new SaveLayerCountingCanvas(cwBmp);
        carousel.draw(cwCanvas);
        cwBmp.recycle();
        assertThat(cwCanvas.mSaveLayerCount).isZero();
        assertThat(cwCanvas.mRoundRectDrawCount).isGreaterThan(0);

        // 4d. DepthBackdropLayer guards UNKNOWN_SCROLL_OFFSET (Long.MIN_VALUE).
        final DepthBackdropLayer layer =
                new DepthBackdropLayer(0.5f, 120f, Color.BLACK, Color.GRAY);
        assertThat(layer.computePhasePx(AbstractAdapterView.UNKNOWN_SCROLL_OFFSET, false)).isZero();
    }

    @Test
    public void motionTransform3D_cameraDistanceFiniteAndNonClippingAtTvDpi1080pAnd4K() {
        final float[] tvDensities = {1.33125f, 2.0f, 4.0f}; // tvdpi, 1080p, 4K UI
        final float[] cardExtents = {600f, 900f, 1200f};
        final float[] multipliers = {2f, MotionTransform3D.DEFAULT_CAMERA_DISTANCE_MULTIPLIER};
        for (final float density : tvDensities) {
            for (final float extent : cardExtents) {
                for (final float multiplier : multipliers) {
                    final float dist =
                            MotionTransform3D.computeCameraDistanceForView(
                                    multiplier, density, extent);
                    assertThat(Float.isFinite(dist)).isTrue();
                    assertThat(dist)
                            .as("density=%f extent=%f mult=%f", density, extent, multiplier)
                            .isGreaterThanOrEqualTo(4f * extent * density);
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // 5. ActivePlaybackFocusController TV focused-item preference & grid tie-break
    // -------------------------------------------------------------------------

    @Test
    public void
            activePlaybackFocus_prefersFocusedItemInNonTouchGridRespectsDwellAndTouchFallback() {
        assertThat(PlaybackFocusConfig.defaults().isPreferFocusedItem()).isTrue();
        final PlaybackFocusConfig disabledConfig =
                new PlaybackFocusConfig.Builder(PlaybackFocusConfig.defaults())
                        .preferFocusedItem(false)
                        .build();
        assertThat(disabledConfig.isPreferFocusedItem()).isFalse();
        assertThat(disabledConfig).isNotEqualTo(PlaybackFocusConfig.defaults());
        assertThat(disabledConfig.toString()).contains("preferFocusedItem=false");

        final TouchModeGridView grid = new TouchModeGridView(mActivity);
        grid.setFixedLaneCount(3);
        grid.setSnapAlignment(SnapAlignment.START);
        grid.setAdapter(new FixedBoxAdapter(mActivity, 12, 100, 100, true));
        mRoot.addView(grid, new LinearLayout.LayoutParams(300, 300));
        layoutView(grid, 300, 300);
        makeWindowVisible(grid);

        final PlaybackFocusConfig config =
                new PlaybackFocusConfig.Builder()
                        .minVisibleFraction(0.6f)
                        .targetFocusFraction(0.5f)
                        .dwellMillis(150L)
                        .hysteresisFraction(0f)
                        .preferFocusedItem(true)
                        .build();
        final ActivePlaybackFocusController controller =
                grid.observePlaybackFocus(config, (a, b, c, d, e) -> {});
        try {
            // Focus column 2 (position 2) in row 0: breaks multi-column grid tie cleanly!
            grid.mTouchMode = false;
            final View col2 = grid.sceneLayout().getViewForPosition(2);
            final View col1 = grid.sceneLayout().getViewForPosition(1);
            assertThat(col2).isNotNull();
            assertThat(col1).isNotNull();
            assertThat(col2.requestFocus()).isTrue();

            // Dwell timer prevents decoder thrash during rapid D-pad scrubbing.
            controller.evaluateNow();
            assertThat(controller.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            assertThat(controller.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);

            // Scrubbing to col 1 mid-dwell resets dwell cleanly.
            assertThat(col1.requestFocus()).isTrue();
            controller.onPreDraw();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            assertThat(controller.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
            assertThat(controller.getActivePosition()).isEqualTo(1);

            // Moving focus back to col 2 triggers preDraw dirty detection without scrolling.
            final int evalsBefore = controller.mEvaluationCount;
            assertThat(col2.requestFocus()).isTrue();
            controller.onPreDraw();
            assertThat(controller.mEvaluationCount).isGreaterThan(evalsBefore);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
            assertThat(controller.getActivePosition()).isEqualTo(2);

            // Switching to touch mode falls back strictly to geometric center winner (row 1 col 0
            // = position 3, NOT col 2!).
            grid.mTouchMode = true;
            controller.evaluateNow();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
            assertThat(controller.getActivePosition()).isEqualTo(3);
        } finally {
            controller.close();
        }
    }

    // -------------------------------------------------------------------------
    // 6. Touch-Only Interaction Controllers TV Fallbacks
    // -------------------------------------------------------------------------

    @Test
    public void gridPinchZoom_discreteTransitionPrefersFocusedChildInNonTouchMode() {
        final GridView<FixedBoxAdapter> grid = new GridView<>(mActivity);
        grid.setFixedLaneCount(3);
        grid.setSnapAlignment(SnapAlignment.START);
        grid.setAdapter(new FixedBoxAdapter(mActivity, 30, 100, 100, true));
        mRoot.addView(grid, new LinearLayout.LayoutParams(300, 300));
        layoutView(grid, 300, 300);
        makeWindowVisible(grid);

        // Focus position 8 (bottom-right, NOT viewport center which is position 4!).
        final View child8 = grid.sceneLayout().getViewForPosition(8);
        assertThat(child8).isNotNull();
        assertThat(child8.requestFocus()).isTrue();
        assertThat(grid.isInTouchMode()).isFalse();

        final int[] capturedFocal = {-1};
        final GridPinchZoomController controller =
                GridPinchZoomController.attach(
                        grid, new int[] {2, 3, 4}, (cols, tier, id, pos) -> capturedFocal[0] = pos);
        try {
            assertThat(controller.zoomIn()).isTrue();
            assertThat(capturedFocal[0]).isEqualTo(8);
        } finally {
            controller.close();
        }
    }

    @Test
    public void collapsingChromeTracker_snapsHeaderAfterDiscreteDpadScrollSettle() {
        final ListView<FixedBoxAdapter> list = new ListView<>(mActivity);
        list.setSnapAlignment(SnapAlignment.START);
        list.setAdapter(new FixedBoxAdapter(mActivity, 20, 300, 70, true));
        mRoot.addView(list, new LinearLayout.LayoutParams(300, 300));
        layoutView(list, 300, 300);
        makeWindowVisible(list);

        final CollapsingChromeTracker tracker =
                CollapsingChromeTracker.attach(list, 200f, 50f, 40f, null);
        tracker.setSnapHeaderToNearestEdge(true);
        try {
            // Discrete scroll stays in ScrollState.idle: mid-collapse 0.35 snaps to 0f on settle.
            list.scrollByPixels(70);
            assertThat(((AbstractAdapterView<?, ?>) list).currentScrollState())
                    .isEqualTo(ScrollState.idle);
            assertThat(tracker.getCollapseProgress()).isCloseTo(0.35f, within(0.01f));

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
            assertThat(tracker.getCollapseProgress()).isZero();

            // Next discrete scroll to 0.65 snaps cleanly to 1f on settle.
            list.scrollByPixels(130);
            assertThat(tracker.getCollapseProgress()).isCloseTo(0.65f, within(0.01f));
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
            assertThat(tracker.getCollapseProgress()).isEqualTo(1f);
        } finally {
            tracker.close();
        }
    }

    @Test
    public void dragRangeSelectAndItemGestures_tvDpadKeyboardFallbacksWorkCleanly() {
        // 6a. DragRangeSelectController keyboard/D-pad range select, confirm & BACK cancel.
        final GridView<FixedBoxAdapter> grid = new GridView<>(mActivity);
        grid.setFixedLaneCount(3);
        grid.setSnapAlignment(SnapAlignment.START);
        grid.setAdapter(new FixedBoxAdapter(mActivity, 12, 100, 100, true));
        grid.setMultiSelectEnabled(true);
        mRoot.addView(grid, new LinearLayout.LayoutParams(300, 300));
        layoutView(grid, 300, 300);
        makeWindowVisible(grid);

        grid.setItemChecked(0, true);
        final DragRangeSelectController lasso = DragRangeSelectController.attach(grid, null);
        try {
            final View cell1 = grid.sceneLayout().getViewForPosition(1);
            assertThat(cell1).isNotNull();
            assertThat(cell1.requestFocus()).isTrue();

            // Simulate keyboard long-press confirm on cell 1 -> starts lasso!
            assertThat(lasso.onItemLongClick(1)).isTrue();
            assertThat(lasso.isActive()).isTrue();
            assertThat(grid.isItemChecked(1)).isTrue();

            // DPAD_RIGHT extends selection to 2, DPAD_DOWN extends to 5!
            assertThat(dispatchKeyTap(grid, KeyEvent.KEYCODE_DPAD_RIGHT)).isTrue();
            assertThat(lasso.getCurrentPosition()).isEqualTo(2);
            assertThat(grid.isItemChecked(2)).isTrue();

            assertThat(dispatchKeyTap(grid, KeyEvent.KEYCODE_DPAD_DOWN)).isTrue();
            assertThat(lasso.getCurrentPosition()).isEqualTo(5);
            assertThat(grid.isItemChecked(3)).isTrue();
            assertThat(grid.isItemChecked(4)).isTrue();
            assertThat(grid.isItemChecked(5)).isTrue();

            // KEYCODE_BACK cancels and restores pre-lasso snapshot (only item 0 checked)!
            assertThat(dispatchKeyTap(grid, KeyEvent.KEYCODE_BACK)).isTrue();
            assertThat(lasso.isActive()).isFalse();
            assertThat(grid.isItemChecked(0)).isTrue();
            assertThat(grid.isItemChecked(1)).isFalse();
            assertThat(grid.isItemChecked(5)).isFalse();

            // Start again, extend with DPAD_RIGHT, confirm with DPAD_CENTER -> commits!
            assertThat(grid.sceneLayout().getViewForPosition(1).requestFocus()).isTrue();
            assertThat(lasso.onItemLongClick(1)).isTrue();
            assertThat(dispatchKeyTap(grid, KeyEvent.KEYCODE_DPAD_RIGHT)).isTrue();
            assertThat(dispatchKeyTap(grid, KeyEvent.KEYCODE_DPAD_CENTER)).isTrue();
            assertThat(lasso.isActive()).isFalse();
            assertThat(grid.isItemChecked(1)).isTrue();
            assertThat(grid.isItemChecked(2)).isTrue();
        } finally {
            lasso.close();
        }

        // 6b. ItemGestures programmatic moveItem() + TV keyboard long-press reorder mode.
        mRoot.removeAllViews();
        final ListView<FixedBoxAdapter> reorderList = new ListView<>(mActivity);
        reorderList.setSnapAlignment(SnapAlignment.START);
        reorderList.setAdapter(new FixedBoxAdapter(mActivity, 5, 300, 80, true));
        mRoot.addView(reorderList, new LinearLayout.LayoutParams(300, 400));
        layoutView(reorderList, 300, 400);
        makeWindowVisible(reorderList);

        final List<String> moves = new ArrayList<>();
        reorderList.setOnItemGestureListener(
                new OnItemGestureListener() {
                    @Override
                    public boolean canDrag(final int position) {
                        return true;
                    }

                    @Override
                    public boolean onMove(final int fromPosition, final int toPosition) {
                        moves.add(fromPosition + "->" + toPosition);
                        return true;
                    }

                    @Override
                    public boolean canSwipe(final int position, final int direction) {
                        return false;
                    }

                    @Override
                    public boolean onSwipe(final int position, final int direction) {
                        return false;
                    }
                });

        // Programmatic moveItem API.
        assertThat(reorderList.moveItem(0, 2)).isTrue();
        assertThat(moves).containsExactly("0->2");
        assertThat(reorderList.moveItem(1, 1)).isFalse();

        // Keyboard long-press enters reorder mode; DPAD_DOWN moves 0 -> 1 -> 2; DPAD_CENTER exits.
        moves.clear();
        final View row0 = reorderList.sceneLayout().getViewForPosition(0);
        assertThat(row0).isNotNull();
        assertThat(row0.requestFocus()).isTrue();
        final KeyEvent down =
                new KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0);
        assertThat(reorderList.dispatchKeyEvent(down)).isTrue();
        assertThat(reorderList.onKeyLongPress(KeyEvent.KEYCODE_DPAD_CENTER, down)).isTrue();
        final KeyEvent up =
                new KeyEvent(0L, 500L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0);
        reorderList.dispatchKeyEvent(up);

        assertThat(dispatchKeyTap(reorderList, KeyEvent.KEYCODE_DPAD_DOWN)).isTrue();
        assertThat(dispatchKeyTap(reorderList, KeyEvent.KEYCODE_DPAD_DOWN)).isTrue();
        assertThat(moves).containsExactly("0->1", "1->2");

        // Confirm exits reorder mode; subsequent DPAD_DOWN navigates normally without moving items.
        assertThat(dispatchKeyTap(reorderList, KeyEvent.KEYCODE_DPAD_CENTER)).isTrue();
        assertThat(dispatchKeyTap(reorderList, KeyEvent.KEYCODE_DPAD_DOWN)).isTrue();
        assertThat(moves).hasSize(2);
    }

    // -------------------------------------------------------------------------
    // 7. TV HDMI Refresh Rate (24/50/60Hz), ARR Clamping & Thermal Status Listener
    // -------------------------------------------------------------------------

    @Test
    @Config(sdk = 34)
    public void tvHdmiRefreshRateCacheInvalidatesOnDisplayModeChangeAndClampsArrVotes() {
        // 7a. Mode ID switch (60Hz -> 50Hz -> 24Hz) invalidates refresh caches WITHOUT
        //     onConfigurationChanged!
        final ListView<FixedBoxAdapter> list = new ListView<>(mActivity);
        list.setAdapter(new FixedBoxAdapter(mActivity, 4, 300, 100, false));
        mRoot.addView(list, new LinearLayout.LayoutParams(300, 300));
        layoutView(list, 300, 300);

        final Display display = list.getDisplay();
        assertThat(display).isNotNull();
        final Display.Mode mode60 = createDisplayMode(1, 1920, 1080, 60f);
        final Display.Mode mode50 = createDisplayMode(2, 1920, 1080, 50f);
        final Display.Mode mode24 = createDisplayMode(3, 1920, 1080, 24f);
        setDisplayMode(display, mode60, 60f);

        final FrameRateController.ViewArrTarget arrTarget =
                new FrameRateController.ViewArrTarget(list);
        assertThat(arrTarget.displayRefreshRate()).isCloseTo(60f, within(0.1f));
        final long interval60 = invokeDisplayFrameIntervalNanos(list);
        assertThat(interval60).isCloseTo(16_666_666L, within(10_000L));

        // Switch HDMI mode to 50Hz PAL without calling onConfigurationChanged().
        setDisplayMode(display, mode50, 50f);
        assertThat(arrTarget.displayRefreshRate()).isCloseTo(50f, within(0.1f));
        final long interval50 = invokeDisplayFrameIntervalNanos(list);
        assertThat(interval50).isCloseTo(20_000_000L, within(10_000L));

        // Switch HDMI mode to 24Hz cinema without calling onConfigurationChanged().
        setDisplayMode(display, mode24, 24f);
        assertThat(arrTarget.displayRefreshRate()).isCloseTo(24f, within(0.1f));
        final long interval24 = invokeDisplayFrameIntervalNanos(list);
        assertThat(interval24).isCloseTo(41_666_666L, within(10_000L));

        // 7b. ThermalGovernor.maxFrameRateHz(display) clamps to <= display.getRefreshRate().
        final FakeThermalSource source = new FakeThermalSource();
        final ThermalGovernor governor = new ThermalGovernor(source);
        source.mStatus = ThermalGovernor.STATUS_MODERATE;
        governor.update(0L);
        assertThat(governor.maxFrameRateHz(display)).isCloseTo(24f, within(0.1f));

        setDisplayMode(display, mode50, 50f);
        assertThat(governor.maxFrameRateHz(display)).isCloseTo(50f, within(0.1f));
        source.mStatus = ThermalGovernor.STATUS_SEVERE;
        governor.update(2_000_000_000L);
        assertThat(governor.maxFrameRateHz(display)).isCloseTo(50f, within(0.1f));

        // 7c. FrameRateController on non-ARR fixed-rate TV never votes HIGH or > refreshRate.
        final TvArrTarget tvTarget = new TvArrTarget();
        tvTarget.mFixedRateTv = true;
        tvTarget.mRefreshRate = 50f;
        final FrameRateController tvFrc = new FrameRateController(tvTarget);

        tvFrc.onTouchDown(ThermalGovernor.Tier.NOMINAL);
        tvFrc.onFrame(ScrollState.dragging, 20, 0f, 1_000_000_000L, ThermalGovernor.Tier.NOMINAL);
        tvFrc.onProgrammaticJump(ThermalGovernor.Tier.NOMINAL);
        assertThat(tvTarget.mRequestedRates)
                .doesNotContain(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        assertThat(Float.isNaN(tvFrc.lastRequestedFrameRate())).isTrue();

        tvFrc.onFrame(
                ScrollState.settling, 20, 1200f, 1_020_000_000L, ThermalGovernor.Tier.MODERATE);
        assertThat(tvFrc.lastRequestedFrameRate()).isEqualTo(50f);

        tvTarget.mRefreshRate = 24f;
        tvFrc.onFrame(ScrollState.settling, 20, 1200f, 1_061_666_666L, ThermalGovernor.Tier.SEVERE);
        assertThat(tvFrc.lastRequestedFrameRate()).isEqualTo(24f);

        // ViewArrTarget detects UI_MODE_TYPE_TELEVISION as fixed-rate TV when !hasArrSupport().
        final Configuration tvConfig =
                new Configuration(mActivity.getResources().getConfiguration());
        tvConfig.uiMode =
                (tvConfig.uiMode & ~Configuration.UI_MODE_TYPE_MASK)
                        | Configuration.UI_MODE_TYPE_TELEVISION;
        final Context tvContext = mActivity.createConfigurationContext(tvConfig);
        final View tvView = new View(tvContext);
        assertThat(new FrameRateController.ViewArrTarget(tvView).isFixedRateTelevision()).isTrue();
    }

    @Test
    @Config(sdk = 34)
    public void thermalGovernor_api29StatusListenerPushesTierAndEliminatesOneSecondBinderPolls() {
        // 7d. Push-based ThermalSignalSource eliminates 1s synchronous polls after attach().
        final PushStatusThermalSource source = new PushStatusThermalSource();
        final ThermalGovernor governor = new ThermalGovernor(source);
        governor.attach();
        assertThat(source.mRegistered).isTrue();
        assertThat(source.mStatusPollCount).isZero();

        // Pushing initial NONE status marks push active -> 30s of updates do ZERO Binder polls!
        source.pushStatus(ThermalGovernor.STATUS_NONE);
        assertThat(governor.tier()).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        for (int sec = 0; sec < 30; sec++) {
            governor.update((long) sec * 1_000_000_000L);
        }
        assertThat(source.mStatusPollCount).isZero();

        // Push MODERATE -> SEVERE -> NONE transitions tier immediately without polling!
        source.pushStatus(ThermalGovernor.STATUS_MODERATE);
        assertThat(governor.tier()).isEqualTo(ThermalGovernor.Tier.MODERATE);
        source.pushStatus(ThermalGovernor.STATUS_SEVERE);
        assertThat(governor.tier()).isEqualTo(ThermalGovernor.Tier.SEVERE);
        source.pushStatus(ThermalGovernor.STATUS_NONE);
        assertThat(governor.tier()).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(source.mStatusPollCount).isZero();

        // Detach unregisters cleanly.
        governor.detach();
        assertThat(source.mRegistered).isFalse();
        assertThat(source.mUnregisterCount).isEqualTo(1);

        // Production factory on API 34 attaches/detaches PowerManager listener safely.
        final ThermalGovernor prod = ThermalGovernor.create(mActivity);
        prod.attach();
        assertThat(prod.update(1_000_000_000L)).isEqualTo(ThermalGovernor.Tier.NOMINAL);
        prod.detach();
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private <A extends BaseAdapter> MaskedCarouselView<A> mountCarousel(
            final A adapter,
            final MaskedCarouselView.Preset preset,
            final int width,
            final int height,
            final int preferredCardWidth,
            final boolean circular,
            final boolean rtl) {
        final MaskedCarouselView<A> carousel = new MaskedCarouselView<>(mActivity);
        carousel.setPreset(preset);
        carousel.setPreferredCardWidth(preferredCardWidth);
        carousel.setCircularScroll(circular);
        if (rtl) {
            carousel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        }
        mRoot.addView(carousel, new LinearLayout.LayoutParams(width, height));
        carousel.setAdapter(adapter);
        shadowOf(Looper.getMainLooper()).idle();
        layoutView(carousel, width, height);
        makeWindowVisible(carousel);
        return carousel;
    }

    private static void layoutView(final View view, final int width, final int height) {
        view.forceLayout();
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void makeWindowVisible(final View view) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
        }
    }

    private static boolean dispatchKeyTap(final View target, final int keyCode) {
        final boolean down = target.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
        target.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
        return down;
    }

    private void setTouchExploration(final boolean enabled) {
        final AccessibilityManager manager =
                (AccessibilityManager) mActivity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (manager != null) {
            shadowOf(manager).setTouchExplorationEnabled(enabled);
        }
    }

    private void setSpokenAccessibilityEnabled(final boolean enabled) {
        final AccessibilityManager manager =
                (AccessibilityManager) mActivity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (manager != null) {
            shadowOf(manager).setEnabled(enabled);
            if (enabled) {
                final AccessibilityServiceInfo info = new AccessibilityServiceInfo();
                info.feedbackType = AccessibilityServiceInfo.FEEDBACK_SPOKEN;
                shadowOf(manager)
                        .setEnabledAccessibilityServiceList(Collections.singletonList(info));
            } else {
                shadowOf(manager).setEnabledAccessibilityServiceList(Collections.emptyList());
            }
        }
    }

    private static Display.Mode createDisplayMode(
            final int modeId, final int width, final int height, final float refreshRate) {
        return ReflectionHelpers.callConstructor(
                Display.Mode.class,
                ReflectionHelpers.ClassParameter.from(int.class, modeId),
                ReflectionHelpers.ClassParameter.from(int.class, width),
                ReflectionHelpers.ClassParameter.from(int.class, height),
                ReflectionHelpers.ClassParameter.from(float.class, refreshRate));
    }

    private static void setDisplayMode(
            final Display display, final Display.Mode mode, final float refreshRate) {
        final int displayId = display.getDisplayId();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            ShadowDisplayManager.setSupportedModes(displayId, mode);
            final java.util.function.Consumer<org.robolectric.android.internal.DisplayConfig>
                    updater =
                            config -> {
                                config.modeId = mode.getModeId();
                                config.defaultModeId = mode.getModeId();
                                config.supportedModes = new Display.Mode[] {mode};
                            };
            ReflectionHelpers.callStaticMethod(
                    ShadowDisplayManager.class,
                    "changeDisplay",
                    ReflectionHelpers.ClassParameter.from(int.class, displayId),
                    ReflectionHelpers.ClassParameter.from(
                            java.util.function.Consumer.class, updater));
        }
        shadowOf(display).setRefreshRate(refreshRate);
    }

    private static long invokeDisplayFrameIntervalNanos(final AbstractAdapterView<?, ?> view) {
        return view.mFramePipeline.mTelemetry.displayFrameIntervalNanos();
    }

    private static final class CoastalStyleCarouselAdapter extends BaseAdapter {
        static final int INFO_BUTTON_ID = 0x7f0b9901;
        private final Context mContext;
        private final int mCount;

        CoastalStyleCarouselAdapter(final Context context, final int count) {
            mContext = context;
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final FrameLayout card =
                    convertView instanceof FrameLayout
                            ? (FrameLayout) convertView
                            : new FrameLayout(mContext);
            card.setFocusable(true);
            card.setFocusableInTouchMode(true);
            if (card.getChildCount() == 0) {
                final ImageButton info = new ImageButton(mContext);
                info.setId(INFO_BUTTON_ID);
                info.setFocusable(true);
                info.setFocusableInTouchMode(true);
                final FrameLayout.LayoutParams lp =
                        new FrameLayout.LayoutParams(
                                48,
                                48,
                                android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
                card.addView(info, lp);
            }
            return card;
        }
    }

    private static final class FocusableCardAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final boolean mWithInnerButton;

        FocusableCardAdapter(
                final Context context, final int count, final boolean withInnerButton) {
            mContext = context;
            mCount = count;
            mWithInnerButton = withInnerButton;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (mWithInnerButton) {
                final FrameLayout card =
                        convertView instanceof FrameLayout
                                ? (FrameLayout) convertView
                                : new FrameLayout(mContext);
                if (card.getChildCount() == 0) {
                    final Button button = new Button(mContext);
                    button.setFocusable(true);
                    button.setFocusableInTouchMode(true);
                    card.addView(
                            button,
                            new FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT));
                }
                return card;
            }
            final View view = convertView != null ? convertView : new View(mContext);
            view.setFocusable(true);
            view.setFocusableInTouchMode(true);
            return view;
        }
    }

    private static final class FixedBoxAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mWidth;
        private final int mHeight;
        private final boolean mFocusable;

        FixedBoxAdapter(
                final Context context,
                final int count,
                final int width,
                final int height,
                final boolean focusable) {
            mContext = context;
            mCount = count;
            mWidth = width;
            mHeight = height;
            mFocusable = focusable;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return 100L + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(mContext);
            view.setFocusable(mFocusable);
            view.setFocusableInTouchMode(mFocusable);
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }
    }

    private static final class RoundedCardAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final boolean mClipToOutline;

        RoundedCardAdapter(final Context context, final int count, final boolean clipToOutline) {
            mContext = context;
            mCount = count;
            mClipToOutline = clipToOutline;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View card = new View(mContext);
            if (mClipToOutline) {
                card.setBackgroundColor(Color.WHITE);
                card.setOutlineProvider(
                        new ViewOutlineProvider() {
                            @Override
                            public void getOutline(final View view, final Outline outline) {
                                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), 20f);
                            }
                        });
                card.setClipToOutline(true);
            } else {
                final GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.WHITE);
                bg.setCornerRadius(24f);
                card.setBackground(bg);
            }
            card.setLayoutParams(new ViewGroup.LayoutParams(120, 120));
            return card;
        }
    }

    private static class HorizontalListView extends ListView<BaseAdapter> {
        HorizontalListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final android.util.AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            false);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            return createAdapterViewInitializer(context, false, recycler, layout, false, null, 0);
        }
    }

    private static final class NonTouchHorizontalListView extends HorizontalListView {
        NonTouchHorizontalListView(final Context context) {
            super(context);
        }

        @Override
        public boolean isInTouchMode() {
            return false;
        }
    }

    private static final class SoundRecordingHorizontalListView extends HorizontalListView {
        final List<Integer> mSounds = new ArrayList<>();

        SoundRecordingHorizontalListView(final Context context) {
            super(context);
        }

        @Override
        public void playSoundEffect(final int soundConstant) {
            mSounds.add(soundConstant);
            super.playSoundEffect(soundConstant);
        }
    }

    private static final class TouchModeGridView extends GridView<FixedBoxAdapter> {
        boolean mTouchMode;

        TouchModeGridView(final Context context) {
            super(context);
        }

        @Override
        public boolean isInTouchMode() {
            return mTouchMode;
        }
    }

    private static final class SaveLayerCountingCanvas extends Canvas {
        int mSaveLayerCount;
        int mRoundRectDrawCount;

        SaveLayerCountingCanvas(final Bitmap bitmap) {
            super(bitmap);
        }

        @Override
        public int saveLayer(@Nullable final RectF bounds, @Nullable final Paint paint) {
            mSaveLayerCount++;
            return super.saveLayer(bounds, paint);
        }

        @Override
        public int saveLayer(
                final float left,
                final float top,
                final float right,
                final float bottom,
                @Nullable final Paint paint) {
            mSaveLayerCount++;
            return super.saveLayer(left, top, right, bottom, paint);
        }

        @Override
        public void drawRoundRect(
                final float left,
                final float top,
                final float right,
                final float bottom,
                final float rx,
                final float ry,
                @NonNull final Paint paint) {
            mRoundRectDrawCount++;
            super.drawRoundRect(left, top, right, bottom, rx, ry, paint);
        }
    }

    private static final class TestInternalSpatialPolicy
            implements SpatialMotionPolicy, MotionTransform3D.InternalSpatialEvaluator {
        interface Observer {
            void onEvaluate(int position, boolean axisReversed);
        }

        private final Observer mObserver;

        TestInternalSpatialPolicy(final Observer observer) {
            mObserver = observer;
        }

        @Override
        public void evaluate(
                @NonNull final ItemMotionPose pose, @NonNull final MotionTransform3D out) {}

        @Override
        public void evaluateRaw(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {}

        @Override
        public void evaluateRawWithContext(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                final boolean axisReversed,
                final float density,
                @NonNull final MotionTransform3D out) {
            mObserver.onEvaluate(itemPosition, axisReversed);
        }
    }

    private static final class FakeClock implements CarouselAutoPlayController.Clock {
        private long mNowMs;

        FakeClock(final long initialMs) {
            mNowMs = initialMs;
        }

        void advanceBy(final long deltaMs) {
            mNowMs += deltaMs;
        }

        @Override
        public long uptimeMillis() {
            return mNowMs;
        }
    }

    private static final class FakeThermalSource implements ThermalGovernor.ThermalSignalSource {
        int mStatus = ThermalGovernor.STATUS_NONE;

        @Override
        public float getThermalHeadroom(final int forecastSeconds) {
            return Float.NaN;
        }

        @Override
        public int getCurrentThermalStatus() {
            return mStatus;
        }

        @Override
        public Map<Integer, Float> getThermalHeadroomThresholds() {
            return null;
        }
    }

    private static final class PushStatusThermalSource
            implements ThermalGovernor.ThermalSignalSource {
        ThermalGovernor.StatusObserver mObserver;
        boolean mRegistered;
        int mUnregisterCount;
        int mStatusPollCount;

        @Override
        public float getThermalHeadroom(final int forecastSeconds) {
            return Float.NaN;
        }

        @Override
        public int getCurrentThermalStatus() {
            mStatusPollCount++;
            return ThermalGovernor.STATUS_NONE;
        }

        @Override
        public Map<Integer, Float> getThermalHeadroomThresholds() {
            return null;
        }

        @Override
        public boolean registerStatusListener(final ThermalGovernor.StatusObserver observer) {
            mObserver = observer;
            mRegistered = true;
            return true;
        }

        @Override
        public void unregisterStatusListener() {
            mObserver = null;
            mRegistered = false;
            mUnregisterCount++;
        }

        void pushStatus(final int status) {
            if (mObserver != null) {
                mObserver.onThermalStatusChanged(status);
            }
        }
    }

    private static final class TvArrTarget implements FrameRateController.ArrTarget {
        boolean mFixedRateTv;
        float mRefreshRate = 60f;
        final List<Float> mRequestedRates = new ArrayList<>();

        @Override
        public void setFrameContentVelocity(final float pixelsPerSecond) {}

        @Override
        public void setRequestedFrameRate(final float frameRate) {
            mRequestedRates.add(frameRate);
        }

        @Override
        public boolean hasArrSupport() {
            return false;
        }

        @Override
        public float suggestedFrameRate(final int category) {
            return 0f;
        }

        @Override
        public float velocityForFrameRateHz(final float targetHz, final float density) {
            return Float.POSITIVE_INFINITY;
        }

        @Override
        public float displayRefreshRate() {
            return mRefreshRate;
        }

        @Override
        public boolean isFixedRateTelevision() {
            return mFixedRateTv;
        }
    }
}
