// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.ConditionVariable;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.testing.rules.AnimatorScaleRule;
import mobi.parchment.widget.adapterview.backdrop.DepthBackdropLayer;
import mobi.parchment.widget.adapterview.backdrop.DepthBackdropRenderer;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.foldable.FoldHingeBounds;
import mobi.parchment.widget.haptics.HapticDetentConfig;
import mobi.parchment.widget.haptics.HapticDetentController;
import mobi.parchment.widget.haptics.HapticDetentTestSupport;
import mobi.parchment.widget.haptics.HapticDetentType;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.RuleChain;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;

/**
 * Instrumented on-device/emulator verification suite for Stage 08–10 motion, 3D spatial transforms,
 * Material 3 carousels, pinch-to-zoom, prepend anchoring, playback focus, haptics, lasso range
 * selection, collapsible sections, collapsing chrome, and foldable hinge layout splitting.
 */
@RunWith(AndroidJUnit4.class)
public final class ViewStage08To10MotionInstrumentedTest {

    private final AnimatorScaleRule mAnimatorScale = new AnimatorScaleRule(1f);

    private final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Rule public final TestRule mRules = RuleChain.outerRule(mAnimatorScale).around(mRule);

    @Test
    public void magneticSnapPolicyCapturesSlowReleaseAndEscapesFastFling() {
        mRule.getScenario()
                .onActivity(activity -> {
                    final ConfigurableListView listView =
                            ConfigurableListView.create(activity, true);
                    listView.setAdapter(new StableRowsAdapter(30, 100, true, 100L));
                    mountAndLayout(activity, listView, 300, 400);

                    final MagneticSnapPolicy policy = new MagneticSnapPolicy(64, 1_200f);
                    listView.setMagneticSnapPolicy(policy);
                    assertEquals(policy, listView.getMagneticSnapPolicy());

                    // Slow release within capture radius captures the snap candidate.
                    assertTrue(policy.shouldCapture(48, 800f));
                    assertEquals(300, policy.evaluateTarget(260, 300, 800f));
                    assertEquals(300, policy.selectCandidateTarget(260, 200, 300, 800f));

                    // High-velocity fling above escape ceiling escapes magnetic capture.
                    assertFalse(policy.shouldCapture(48, 2_400f));
                    assertEquals(260, policy.evaluateTarget(260, 300, 2_400f));
                    assertEquals(260, policy.selectCandidateTarget(260, 200, 300, 2_400f));

                    // Candidate outside capture radius leaves free scroll untouched.
                    assertFalse(policy.shouldCapture(90, 400f));
                    assertEquals(210, policy.evaluateTarget(210, 300, 400f));
                });
    }

    @Test
    public void coverFlow3DAppliesAutomaticZOrderDrawingAndReverseTouchHitTesting() {
        mRule.getScenario()
                .onActivity(activity -> {
                    final ConfigurableListView listView =
                            ConfigurableListView.create(activity, false);
                    listView.setAdapter(new StableRowsAdapter(5, 100, false, 1L));
                    mountAndLayout(activity, listView, 500, 240);

                    // Verify coverFlow3D spatial Z-order math directly (independent of
                    // emulator animator_duration_scale).
                    final SpatialMotionPolicy coverFlow = CardTransformPresets.coverFlow3D();
                    final MotionTransform3D centerOut = new MotionTransform3D();
                    final MotionTransform3D outerOut = new MotionTransform3D();
                    coverFlow.evaluate(
                            new ItemMotionPose(2, 0f, 0f, 1f, 500f, 0f, false, false), centerOut);
                    coverFlow.evaluate(
                            new ItemMotionPose(0, -200f, -0.8f, 1f, 500f, 0f, false, false),
                            outerOut);
                    assertTrue(
                            "Center card must sort strictly in front of outer card",
                            centerOut.getZOrder() > outerOut.getZOrder());
                    assertEquals(1f, centerOut.getScaleX(), 0.001f);
                    assertTrue(outerOut.getScaleX() < 1f);
                    assertNotEquals(0f, outerOut.getRotationY(), 0.001f);

                    // Install coverFlow3D on the live horizontal ListView.
                    listView.setItemMotionPolicy(coverFlow);
                    assertEquals(5, listView.getChildCount());
                    assertFalse(
                            "AnimatorScaleRule must disable system reduced motion",
                            MotionSettings.isSystemReducedMotion(activity));
                    // Center child (index 2) draws strictly last (frontmost).
                    assertEquals(2, listView.getChildDrawingOrder(5, 4));
                    assertSame(
                            listView.getChildAt(2),
                            ((AbstractAdapterView<?, ?>) listView)
                                    .mMotionHost.mHitTestRouter.childInDrawingOrder(5, 4));

                    // Verify automatic reverse-Z touch hit-testing on overlapping cards:
                    // translate card 0 (child 0) directly over card 1's box [100, 200] with
                    // strictly higher Z-order so tapping the overlap hits card 0, not 1.
                    final SpatialMotionPolicy overlapPolicy =
                            (pose, out) -> {
                                if (pose.getPosition() == 0) {
                                    out.setTranslationX(100f);
                                    out.setZOrder(10f);
                                } else if (pose.getPosition() == 1) {
                                    out.setZOrder(1f);
                                } else {
                                    out.setZOrder(0f);
                                }
                            };
                    listView.setItemMotionPolicy(overlapPolicy);
                    assertEquals(0, listView.getChildDrawingOrder(5, 4));

                    final AtomicInteger clickedPosition = new AtomicInteger(-1);
                    listView.setOnItemClickListener(
                            (parent, view, position, id) -> clickedPosition.set(position));
                    dispatchTap(listView, 150f, 120f);
                    assertEquals(
                            "Overlapping tap must hit frontmost higher-Z card 0",
                            0,
                            clickedPosition.get());
                });
    }

    @Test
    public void cardDeckTouchControllerRealSwipeDismissAndUndoLastDismiss() {
        final ConditionVariable dismissedSignal = new ConditionVariable();
        final AtomicInteger dismissedPosition = new AtomicInteger(-1);
        final AtomicReference<CardDeckTouchController.SwipeDirection> dismissedDir =
                new AtomicReference<>(CardDeckTouchController.SwipeDirection.NONE);
        final AtomicInteger undoPosition = new AtomicInteger(-1);
        final AtomicReference<CardDeckTouchController> controllerRef = new AtomicReference<>();

        mRule.getScenario()
                .onActivity(activity -> {
                    final ConfigurableListView deck = ConfigurableListView.create(activity, true);
                    deck.setAdapter(new StableRowsAdapter(6, 260, true, 500L));
                    deck.setItemMotionPolicy(CardTransformPresets.cardDeckStack());
                    mountAndLayout(activity, deck, 300, 400);

                    final CardDeckTouchController controller = new CardDeckTouchController();
                    controller.attach(deck);
                    controller.setOnCardDismissedListener((position, itemId, direction) -> {
                        dismissedPosition.set(position);
                        dismissedDir.set(direction);
                        dismissedSignal.open();
                    });
                    controller.setOnCardUndoListener(
                            (position, itemId, prevDir) -> undoPosition.set(position));
                    controllerRef.set(controller);

                    // Real horizontal swipe right past 0.38 * 300 = 114px threshold.
                    final long down = SystemClock.uptimeMillis();
                    dispatchTouch(deck, down, down, MotionEvent.ACTION_DOWN, 60f, 150f);
                    dispatchTouch(deck, down, down + 16L, MotionEvent.ACTION_MOVE, 120f, 150f);
                    dispatchTouch(deck, down, down + 32L, MotionEvent.ACTION_MOVE, 240f, 150f);
                    dispatchTouch(deck, down, down + 48L, MotionEvent.ACTION_UP, 260f, 150f);
                });

        assertTrue("Swipe dismiss never completed", dismissedSignal.block(4_000L));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        mRule.getScenario()
                .onActivity(activity -> {
                    final CardDeckTouchController controller = controllerRef.get();
                    assertNotNull(controller);
                    try {
                        assertEquals(0, dismissedPosition.get());
                        assertEquals(
                                CardDeckTouchController.SwipeDirection.RIGHT, dismissedDir.get());
                        assertTrue(controller.canUndo());
                        assertEquals(1, controller.getDismissedCount());

                        final CardDeckTouchController.DismissedCard undone =
                                controller.undoLastDismiss();
                        assertNotNull(undone);
                        assertEquals(0, undone.getPosition());
                        assertEquals(500L, undone.getItemId());
                        assertEquals(
                                CardDeckTouchController.SwipeDirection.RIGHT,
                                undone.getDirection());
                        assertEquals(0, undoPosition.get());
                        assertFalse(controller.canUndo());
                    } finally {
                        controller.detach();
                    }
                });
    }

    @Test
    public void imageCropParallaxShiftsInnerImageAcrossRealScroll() {
        mRule.getScenario()
                .onActivity(activity -> {
                    final ConfigurableListView listView =
                            ConfigurableListView.create(activity, true);
                    final ParallaxFrameAdapter adapter = new ParallaxFrameAdapter(16, 160);
                    final ImageCropParallax cropParallax = new ImageCropParallax(0.6f, 40f);
                    listView.setAdapter(adapter);
                    listView.setItemMotionPolicy(
                            new ItemMotionPolicy() {
                                @Override
                                public void apply(
                                        @NonNull final View itemView,
                                        @NonNull final ItemMotionPose pose) {
                                    final View image =
                                            itemView.findViewById(ParallaxFrameAdapter.IMAGE_ID);
                                    if (image != null) {
                                        // Apply using a non-reduced pose copy so crop shift
                                        // is verified deterministically across scroll.
                                        final ItemMotionPose activePose =
                                                new ItemMotionPose(
                                                        pose.getPosition(),
                                                        pose.getCenterDistancePx(),
                                                        pose.getNormalizedProgress(),
                                                        pose.getVisibilityFraction(),
                                                        pose.getViewportExtentPx(),
                                                        pose.getScrollVelocityPxPerSecond(),
                                                        pose.isVertical(),
                                                        false);
                                        cropParallax.applyToImageView(image, activePose, 40f);
                                    }
                                }

                                @Override
                                public void reset(@NonNull final View itemView) {
                                    final View image =
                                            itemView.findViewById(ParallaxFrameAdapter.IMAGE_ID);
                                    if (image != null) {
                                        ImageCropParallax.resetImageView(image);
                                    }
                                }
                            });
                    mountAndLayout(activity, listView, 300, 400);

                    final View row1Before = listView.sceneLayout().getViewForPosition(1);
                    assertNotNull(row1Before);
                    final View imageBefore = row1Before.findViewById(ParallaxFrameAdapter.IMAGE_ID);
                    final float txBefore = imageBefore.getTranslationY();

                    listView.scrollByPixels(140);
                    layoutView(listView, 300, 400);

                    final View row1After = listView.sceneLayout().getViewForPosition(1);
                    assertNotNull(row1After);
                    final View imageAfter = row1After.findViewById(ParallaxFrameAdapter.IMAGE_ID);
                    final float txAfter = imageAfter.getTranslationY();

                    assertNotEquals(
                            "Image crop parallax translation must shift across scroll",
                            txBefore,
                            txAfter,
                            0.5f);
                    assertTrue(Math.abs(txAfter) <= 40f);

                    ImageCropParallax.resetImageView(imageAfter);
                    assertEquals(0f, imageAfter.getTranslationY(), 0.001f);
                });
    }

    @Test
    public void depthBackdropRendererPaintsDistinctPixelsAcrossScrollOnRealBitmap() {
        final DepthBackdropRenderer renderer =
                new DepthBackdropRenderer(
                        Arrays.asList(
                                new DepthBackdropLayer(0.5f, 80f, Color.RED, Color.BLUE),
                                new DepthBackdropLayer(0.25f, 40f, 0x8000FF00, 0x80FFFF00)));
        final int width = 160;
        final int height = 160;
        final Bitmap atZero = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        final Bitmap atScrolled = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        final Bitmap atReduced = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            renderer.draw(new Canvas(atZero), width, height, 0L, true, false);
            renderer.draw(new Canvas(atScrolled), width, height, 80L, true, false);
            renderer.draw(new Canvas(atReduced), width, height, 80L, true, true);

            // At scroll=0, phase=0 -> y=10 sits in primary band; at scroll=80, speed=0.5 shifts
            // phase by 40px (exact half-span) into the accent band!
            assertNotEquals(
                    "Painted bitmap pixel at (80, 10) must change across scroll",
                    atZero.getPixel(80, 10),
                    atScrolled.getPixel(80, 10));

            int changedPixels = 0;
            for (int y = 0; y < height; y += 4) {
                if (atZero.getPixel(80, y) != atScrolled.getPixel(80, y)) {
                    changedPixels++;
                }
                assertEquals(
                        "Reduced motion must freeze painted backdrop pixels at y=" + y,
                        atZero.getPixel(80, y),
                        atReduced.getPixel(80, y));
            }
            assertTrue(
                    "Expected substantial shifted pixel bands, got " + changedPixels,
                    changedPixels >= 10);
        } finally {
            atZero.recycle();
            atScrolled.recycle();
            atReduced.recycle();
        }
    }

    @Test
    public void maskedCarouselCenteredHeroAndFullScreenWithAutoPlayAndIndicator() {
        mRule.getScenario()
                .onActivity(activity -> {
                    final MaskedCarouselView<BaseAdapter> carousel =
                            new MaskedCarouselView<>(activity);
                    carousel.setAdapter(new StableRowsAdapter(8, 200, false, 1L));
                    carousel.setPreset(MaskedCarouselView.Preset.CENTERED_HERO);
                    mountAndLayout(activity, carousel, 360, 160);

                    assertEquals(MaskedCarouselView.Preset.CENTERED_HERO, carousel.getPreset());
                    assertTrue(
                            "CENTERED_HERO should render hero plus preview(s)",
                            carousel.getChildCount() >= 2);

                    // Switch to FULL_SCREEN and confirm the single card fills the viewport.
                    carousel.setPreset(MaskedCarouselView.Preset.FULL_SCREEN);
                    layoutView(carousel, 360, 160);
                    assertEquals(MaskedCarouselView.Preset.FULL_SCREEN, carousel.getPreset());
                    final View fullCard = carousel.getChildAt(0);
                    assertNotNull(fullCard);
                    assertEquals(360, fullCard.getWidth());

                    final CarouselIndicatorView indicator = new CarouselIndicatorView(activity);
                    indicator.setStyle(CarouselIndicatorView.Style.EXPANDING_PILL);
                    activity.content().addView(indicator, new FrameLayout.LayoutParams(240, 32));
                    layoutView(indicator, 240, 32);

                    final CarouselAutoPlayController autoPlay = new CarouselAutoPlayController();
                    autoPlay.setPauseOnReducedMotion(false);
                    autoPlay.setPauseOnTalkBack(false);
                    autoPlay.setIntervalMillis(1_000L);
                    try {
                        indicator.attachTo(carousel);
                        assertEquals(8, indicator.getPageCount());
                        assertEquals(0, indicator.getCurrentPage());

                        autoPlay.attach(carousel);
                        assertTrue(autoPlay.isAttached());
                        assertTrue(autoPlay.advanceNow());
                        assertEquals(1, autoPlay.getCurrentPosition());

                        // Switch indicator to SCROLLING_DOTS and verify O(1) draw works.
                        indicator.setStyle(CarouselIndicatorView.Style.SCROLLING_DOTS);
                        indicator.setPageState(8, 1, 0.25f);
                        assertEquals(1, indicator.getCurrentPage());
                        final Bitmap indicatorBitmap =
                                Bitmap.createBitmap(240, 32, Bitmap.Config.ARGB_8888);
                        try {
                            indicator.draw(new Canvas(indicatorBitmap));
                        } finally {
                            indicatorBitmap.recycle();
                        }
                    } finally {
                        autoPlay.detach();
                        indicator.detach();
                    }
                });
    }

    @Test
    public void gridPinchZoomControllerSwitchesTiersAndMaintainsFocalAnchorStability() {
        mRule.getScenario()
                .onActivity(activity -> {
                    final GridView<BaseAdapter> grid = new GridView<>(activity);
                    grid.setFixedLaneCount(3);
                    final StableRowsAdapter adapter = new StableRowsAdapter(60, 100, true, 1_000L);
                    grid.setAdapter(adapter);
                    mountAndLayout(activity, grid, 300, 400);

                    grid.scrollByPixels(300);
                    layoutView(grid, 300, 400);

                    final View centerChild = findChildNearCenter(grid, 150f, 200f);
                    assertNotNull(centerChild);
                    final int expectedFocalPos = grid.getPositionForView(centerChild);
                    final long expectedFocalId = adapter.getItemId(expectedFocalPos);
                    final int expectedFocalTop = centerChild.getTop();

                    final AtomicInteger lastColumns = new AtomicInteger(-1);
                    final AtomicInteger lastPos = new AtomicInteger(-1);
                    final AtomicReference<Long> lastStableId = new AtomicReference<>(-1L);

                    final GridPinchZoomController controller =
                            GridPinchZoomController.attach(
                                    grid,
                                    new int[] {1, 2, 3, 4},
                                    (cols, tier, id, pos) -> {
                                        lastColumns.set(cols);
                                        lastStableId.set(id);
                                        lastPos.set(pos);
                                    });
                    try {
                        assertEquals(3, controller.getCurrentColumnCount());
                        assertTrue(controller.zoomIn());
                        layoutView(grid, 300, 400);

                        assertEquals(2, controller.getCurrentColumnCount());
                        assertEquals(2, grid.getResolvedLaneCount());
                        assertEquals(2, lastColumns.get());
                        assertEquals(expectedFocalPos, lastPos.get());
                        assertEquals(Long.valueOf(expectedFocalId), lastStableId.get());

                        final View reanchored =
                                grid.sceneLayout().getViewForPosition(expectedFocalPos);
                        assertNotNull(
                                "Focal item must remain visible after tier morph", reanchored);
                        assertTrue(
                                "Focal anchor top drifted from "
                                        + expectedFocalTop
                                        + " to "
                                        + reanchored.getTop(),
                                Math.abs(reanchored.getTop() - expectedFocalTop) <= 2);

                        assertTrue(controller.setColumnCount(4));
                        layoutView(grid, 300, 400);
                        assertEquals(4, grid.getResolvedLaneCount());
                    } finally {
                        controller.close();
                    }
                });
    }

    @Test
    public void prependAnchorPolicyMaintainViewportAnchorHasZeroPixelDrift() {
        mRule.getScenario()
                .onActivity(activity -> {
                    final ConfigurableListView listView =
                            ConfigurableListView.create(activity, true);
                    final MutableStableRowsAdapter adapter = new MutableStableRowsAdapter(20, 80);
                    listView.setAdapter(adapter);
                    listView.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
                    mountAndLayout(activity, listView, 300, 400);

                    // Case A: Prepend while anchored at index 0 (0px offset) -> 0px drift.
                    final View anchorZero = listView.sceneLayout().getViewForPosition(0);
                    assertNotNull(anchorZero);
                    final long anchorZeroId = adapter.getItemId(0);
                    final int topZeroBefore = anchorZero.getTop();

                    adapter.prepend(5);
                    layoutView(listView, 300, 400);

                    final int shiftedZeroPos = adapter.positionOfId(anchorZeroId);
                    assertEquals(5, shiftedZeroPos);
                    final View anchorZeroAfter =
                            listView.sceneLayout().getViewForPosition(shiftedZeroPos);
                    assertNotNull(anchorZeroAfter);
                    assertEquals(
                            "MAINTAIN_VIEWPORT_ANCHOR must keep 0px drift at top",
                            topZeroBefore,
                            anchorZeroAfter.getTop());

                    // Case B: Prepend while scrolled mid-feed -> 0px drift.
                    listView.scrollByPixels(195);
                    layoutView(listView, 300, 400);
                    final int firstPos = listView.getFirstVisiblePosition();
                    final long scrolledAnchorId = adapter.getItemId(firstPos);
                    final int scrolledTopBefore =
                            listView.sceneLayout().getViewForPosition(firstPos).getTop();

                    adapter.prepend(4);
                    layoutView(listView, 300, 400);

                    final int shiftedScrolledPos = adapter.positionOfId(scrolledAnchorId);
                    assertEquals(firstPos + 4, shiftedScrolledPos);
                    final View scrolledAfter =
                            listView.sceneLayout().getViewForPosition(shiftedScrolledPos);
                    assertNotNull(scrolledAfter);
                    assertEquals(
                            "MAINTAIN_VIEWPORT_ANCHOR must keep 0px drift mid-scroll",
                            scrolledTopBefore,
                            scrolledAfter.getTop());
                });
    }

    @Test
    public void activePlaybackFocusControllerSelectsCenterWinnerAndAutoPausesOnDetach() {
        mRule.getScenario()
                .onActivity(activity -> {
                    final ConfigurableListView listView =
                            ConfigurableListView.create(activity, true);
                    final StableRowsAdapter adapter = new StableRowsAdapter(12, 100, true, 7_000L);
                    listView.setAdapter(adapter);
                    mountAndLayout(activity, listView, 300, 400);

                    final AtomicInteger reportedActive =
                            new AtomicInteger(AdapterView.INVALID_POSITION);
                    final AtomicBoolean sawPausedOnDetach = new AtomicBoolean(false);
                    final PlaybackFocusConfig config =
                            new PlaybackFocusConfig.Builder()
                                    .dwellMillis(0L)
                                    .targetFocusFraction(0.5f)
                                    .minVisibleFraction(0.5f)
                                    .build();

                    final ActivePlaybackFocusController controller =
                            listView.observePlaybackFocus(
                                    config,
                                    null,
                                    (activePos, activeId, nextPos, nextId, tooFast) -> {
                                        reportedActive.set(activePos);
                                        if (activePos == AdapterView.INVALID_POSITION) {
                                            sawPausedOnDetach.set(true);
                                        }
                                    });
                    try {
                        controller.evaluateNow();
                        final int active = controller.getActivePosition();
                        assertTrue(
                                "Expected center item 1 or 2 to win playback focus, got " + active,
                                active == 1 || active == 2);
                        assertEquals(adapter.getItemId(active), controller.getActiveStableId());
                        assertEquals(active + 1, controller.getNextCandidatePosition());
                        assertEquals(active, reportedActive.get());

                        // Detach host from window -> controller must auto-pause cleanly.
                        sawPausedOnDetach.set(false);
                        activity.content().removeView(listView);
                        assertEquals(AdapterView.INVALID_POSITION, controller.getActivePosition());
                        assertEquals(AdapterView.INVALID_ROW_ID, controller.getActiveStableId());
                        assertTrue(sawPausedOnDetach.get());
                    } finally {
                        controller.close();
                    }
                });
    }

    @Test
    public void hapticDetentControllerGatesByVelocityCooldownAndCategory() {
        mRule.getScenario()
                .onActivity(activity -> {
                    final CountingHapticView host = new CountingHapticView(activity);
                    activity.content().addView(host, new FrameLayout.LayoutParams(100, 100));

                    final long[] fakeNow = {1_000L};
                    final HapticDetentConfig config =
                            new HapticDetentConfig.Builder()
                                    .setMinIntervalMs(50L)
                                    .setMaxVelocityPxPerSec(2_000f)
                                    .build();
                    final HapticDetentController controller =
                            HapticDetentTestSupport.createWithClock(config, () -> fakeNow[0]);

                    // Low-velocity snap tick triggers.
                    assertTrue(controller.trigger(host, HapticDetentType.SNAP_TICK, 500f));
                    assertEquals(1, host.mHapticCount);

                    // Immediate re-trigger inside 50ms cooldown is suppressed.
                    fakeNow[0] += 20L;
                    assertFalse(controller.trigger(host, HapticDetentType.SNAP_TICK, 500f));
                    assertEquals(1, host.mHapticCount);

                    // After cooldown, high-velocity snap tick is suppressed.
                    fakeNow[0] += 60L;
                    assertFalse(controller.trigger(host, HapticDetentType.SNAP_TICK, 3_500f));
                    assertEquals(1, host.mHapticCount);

                    // Gesture detent (DRAG_START) is not velocity-gated.
                    assertTrue(controller.trigger(host, HapticDetentType.DRAG_START, 3_500f));
                    assertEquals(2, host.mHapticCount);

                    // Disabled config never fires.
                    final HapticDetentController disabled =
                            HapticDetentTestSupport.createWithClock(
                                    HapticDetentConfig.disabled(), () -> fakeNow[0] + 500L);
                    assertFalse(disabled.trigger(host, HapticDetentType.CONFIRM, 0f));
                    assertEquals(2, host.mHapticCount);
                });
    }

    @Test
    public void dragRangeSelectControllerExtendsContractsAndPreservesPreLassoSelection() {
        mRule.getScenario()
                .onActivity(activity -> {
                    final ConfigurableListView listView =
                            ConfigurableListView.create(activity, true);
                    listView.setAdapter(new StableRowsAdapter(15, 60, true, 10L));
                    mountAndLayout(activity, listView, 300, 480);

                    listView.setMultiSelectEnabled(true);
                    listView.setItemChecked(0, true);

                    final AtomicInteger lastCount = new AtomicInteger(-1);
                    final DragRangeSelectController lasso =
                            DragRangeSelectController.attach(
                                    listView,
                                    (anchor, current, selectedCount) ->
                                            lastCount.set(selectedCount));
                    try {
                        lasso.startSelection(2);
                        assertTrue(lasso.isActive());
                        assertEquals(2, lasso.getAnchorPosition());
                        assertTrue(listView.isItemChecked(2));
                        assertEquals(2, lastCount.get());

                        // Extend lasso range 2..5.
                        lasso.updateSelection(5);
                        assertEquals(5, lasso.getCurrentPosition());
                        assertEquals(5, lastCount.get());
                        assertTrue(listView.isItemChecked(0));
                        assertFalse(listView.isItemChecked(1));
                        for (int pos = 2; pos <= 5; pos++) {
                            assertTrue(
                                    "Position " + pos + " should be checked",
                                    listView.isItemChecked(pos));
                        }

                        // Contract lasso back to 2..3 -> positions 4 & 5 revert to unchecked.
                        lasso.updateSelection(3);
                        assertEquals(3, lastCount.get());
                        assertTrue(listView.isItemChecked(0));
                        assertTrue(listView.isItemChecked(2));
                        assertTrue(listView.isItemChecked(3));
                        assertFalse(listView.isItemChecked(4));
                        assertFalse(listView.isItemChecked(5));

                        lasso.endSelection();
                        assertFalse(lasso.isActive());
                        assertEquals(3, listView.getCheckedItemIds().length);
                    } finally {
                        lasso.close();
                    }
                });
    }

    @Test
    public void sectionAdapterCollapseExpandAndBundleSaveRestoreRoundTripsThroughParcel() {
        mRule.getScenario()
                .onActivity(activity -> {
                    final SectionAdapter sections =
                            new SectionAdapter(
                                    4,
                                    SectionAdapter.StableIdMode.SHARED,
                                    SectionAdapter.ViewTypeMode.ISOLATED);
                    sections.insertSection(0, new StableRowsAdapter(4, 60, true, 100L), 10);
                    sections.insertSection(1, new StableRowsAdapter(5, 60, true, 200L), 20);
                    sections.setSectionCollapseMode(
                            10, SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER);
                    sections.setSectionCollapseMode(20, SectionAdapter.CollapseMode.HIDE_ALL);

                    final ConfigurableListView listView =
                            ConfigurableListView.create(activity, true);
                    listView.setAdapter(sections);
                    mountAndLayout(activity, listView, 300, 480);
                    assertEquals(9, sections.getCount());

                    sections.setSectionExpanded(10, false);
                    assertFalse(sections.isSectionExpanded(10));
                    assertEquals(6, sections.getCount());

                    sections.setSectionExpanded(20, false);
                    assertFalse(sections.isSectionExpanded(20));
                    assertEquals(1, sections.getCount());

                    final Bundle parcelled = roundTripBundle(sections.saveExpandedState());

                    final SectionAdapter restored =
                            new SectionAdapter(
                                    4,
                                    SectionAdapter.StableIdMode.SHARED,
                                    SectionAdapter.ViewTypeMode.ISOLATED);
                    restored.insertSection(0, new StableRowsAdapter(4, 60, true, 100L), 10);
                    restored.insertSection(1, new StableRowsAdapter(5, 60, true, 200L), 20);
                    restored.setSectionCollapseMode(
                            10, SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER);
                    restored.setSectionCollapseMode(20, SectionAdapter.CollapseMode.HIDE_ALL);
                    restored.restoreExpandedState(parcelled);

                    assertFalse(restored.isSectionExpanded(10));
                    assertFalse(restored.isSectionExpanded(20));
                    assertEquals(1, restored.getCount());

                    restored.setSectionExpanded(10, true);
                    restored.setSectionExpanded(20, true);
                    assertEquals(9, restored.getCount());
                });
    }

    @Test
    public void collapsingChromeTrackerTracksProgressAndDirectionalHysteresis() {
        mRule.getScenario()
                .onActivity(activity -> {
                    final ConfigurableListView listView =
                            ConfigurableListView.create(activity, true);
                    listView.setAdapter(new StableRowsAdapter(30, 80, true, 1L));
                    mountAndLayout(activity, listView, 300, 400);

                    final AtomicReference<Float> lastProgress = new AtomicReference<>(0f);
                    final AtomicBoolean lastVisible = new AtomicBoolean(true);
                    final CollapsingChromeTracker tracker =
                            CollapsingChromeTracker.attach(
                                    listView,
                                    200f,
                                    80f,
                                    60f,
                                    (progress, visible) -> {
                                        lastProgress.set(progress);
                                        lastVisible.set(visible);
                                    });
                    try {
                        assertEquals(0f, tracker.getCollapseProgress(), 0.001f);
                        assertTrue(tracker.isChromeVisible());

                        // Scroll down 100px: 50% collapsed and chrome hides (>= 80px).
                        listView.scrollByPixels(100);
                        assertEquals(0.5f, tracker.getCollapseProgress(), 0.02f);
                        assertFalse(tracker.isChromeVisible());
                        assertFalse(lastVisible.get());

                        // Scroll down another 120px: clamped at 1.0 collapsed, still hidden.
                        listView.scrollByPixels(120);
                        assertEquals(1.0f, tracker.getCollapseProgress(), 0.001f);
                        assertFalse(tracker.isChromeVisible());

                        // Scroll up 30px (< 60px show threshold): still hidden.
                        listView.scrollByPixels(-30);
                        assertFalse(tracker.isChromeVisible());

                        // Scroll up another 40px (total 70px >= 60px): chrome reveals!
                        listView.scrollByPixels(-40);
                        assertTrue(tracker.isChromeVisible());
                        assertTrue(lastVisible.get());
                        assertEquals(0.75f, lastProgress.get(), 0.05f);
                    } finally {
                        tracker.close();
                    }
                });
    }

    @Test
    public void foldHingeBoundsSplitsVerticalGridLanesCleanlyAcrossSeparatingHinge() {
        mRule.getScenario()
                .onActivity(activity -> {
                    final GridView<BaseAdapter> grid = new GridView<>(activity);
                    grid.setFixedLaneCount(4);
                    grid.setAdapter(new StableRowsAdapter(20, 100, true, 1L));

                    final FoldHingeBounds hinge =
                            new FoldHingeBounds(new Rect(280, 0, 320, 400), true, true);
                    assertEquals(2, hinge.computeLeftLaneCount(600, 4));
                    grid.setFoldHingeBounds(hinge);
                    mountAndLayout(activity, grid, 600, 400);

                    boolean sawLeftPane = false;
                    boolean sawRightPane = false;
                    assertTrue(grid.getChildCount() >= 4);
                    for (int index = 0; index < grid.getChildCount(); index++) {
                        final View child = grid.getChildAt(index);
                        final boolean inLeft = child.getRight() <= 280;
                        final boolean inRight = child.getLeft() >= 320;
                        assertTrue(
                                "Child ["
                                        + child.getLeft()
                                        + ", "
                                        + child.getRight()
                                        + "] must not cross vertical hinge [280, 320]",
                                inLeft || inRight);
                        sawLeftPane |= inLeft;
                        sawRightPane |= inRight;
                    }
                    assertTrue("Expected lanes in left pane", sawLeftPane);
                    assertTrue("Expected lanes in right pane", sawRightPane);

                    // Clearing hinge restores continuous 4-lane layout across full 600px.
                    grid.setFoldHingeBounds(FoldHingeBounds.NONE);
                    layoutView(grid, 600, 400);
                    final View lane1 = grid.sceneLayout().getViewForPosition(1);
                    final View lane2 = grid.sceneLayout().getViewForPosition(2);
                    assertNotNull(lane1);
                    assertNotNull(lane2);
                    assertEquals(300, lane1.getRight());
                    assertEquals(300, lane2.getLeft());
                });
    }

    // -------------------------------------------------------------------------
    // Helpers & Fixtures
    // -------------------------------------------------------------------------

    private static void mountAndLayout(
            final HarnessActivity activity, final View view, final int width, final int height) {
        activity.content().removeAllViews();
        activity.content().addView(view, new FrameLayout.LayoutParams(width, height));
        layoutView(view, width, height);
    }

    private static void layoutView(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static void dispatchTouch(
            final View target,
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static void dispatchTap(final View target, final float x, final float y) {
        final long down = SystemClock.uptimeMillis();
        dispatchTouch(target, down, down, MotionEvent.ACTION_DOWN, x, y);
        dispatchTouch(target, down, down + 16L, MotionEvent.ACTION_UP, x, y);
    }

    private static View findChildNearCenter(
            final ViewGroup group, final float centerX, final float centerY) {
        View best = null;
        float bestDistSq = Float.POSITIVE_INFINITY;
        for (int index = 0; index < group.getChildCount(); index++) {
            final View child = group.getChildAt(index);
            final float cx = (child.getLeft() + child.getRight()) * 0.5f;
            final float cy = (child.getTop() + child.getBottom()) * 0.5f;
            final float dx = cx - centerX;
            final float dy = cy - centerY;
            final float distSq = dx * dx + dy * dy;
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                best = child;
            }
        }
        return best;
    }

    private static Bundle roundTripBundle(final Bundle source) {
        final Parcel out = Parcel.obtain();
        final byte[] bytes;
        try {
            out.writeBundle(source);
            bytes = out.marshall();
        } finally {
            out.recycle();
        }
        final Parcel in = Parcel.obtain();
        try {
            in.unmarshall(bytes, 0, bytes.length);
            in.setDataPosition(0);
            return in.readBundle(ViewStage08To10MotionInstrumentedTest.class.getClassLoader());
        } finally {
            in.recycle();
        }
    }

    private static final class ConfigurableListView extends ListView<BaseAdapter> {
        private static final ThreadLocal<Boolean> PENDING_VERTICAL = new ThreadLocal<>();

        private ConfigurableListView(final Context context) {
            super(context);
        }

        static ConfigurableListView create(final Context context, final boolean vertical) {
            PENDING_VERTICAL.set(vertical);
            try {
                return new ConfigurableListView(context);
            } finally {
                PENDING_VERTICAL.remove();
            }
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final Boolean pending = PENDING_VERTICAL.get();
            final boolean vertical = pending == null || pending;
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
                            vertical);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            return createAdapterViewInitializer(
                    context, false, recycler, layout, vertical, null, 0);
        }
    }

    private static final class StableRowsAdapter extends IncrementalAdapter {
        private final int mCount;
        private final int mExtentPx;
        private final boolean mVertical;
        private final long mBaseId;

        StableRowsAdapter(
                final int count, final int extentPx, final boolean vertical, final long baseId) {
            mCount = count;
            mExtentPx = extentPx;
            mVertical = vertical;
            mBaseId = baseId;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Long getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return mBaseId + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TextView row =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(parent.getContext());
            row.setText("Card " + position);
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            mVertical ? ViewGroup.LayoutParams.MATCH_PARENT : mExtentPx,
                            mVertical ? mExtentPx : ViewGroup.LayoutParams.MATCH_PARENT));
            return row;
        }
    }

    private static final class MutableStableRowsAdapter extends IncrementalAdapter {
        private final List<Long> mIds = new ArrayList<>();
        private final int mHeightPx;
        private long mNextPrependId = 1_000L;

        MutableStableRowsAdapter(final int initialCount, final int heightPx) {
            mHeightPx = heightPx;
            for (int i = 0; i < initialCount; i++) {
                mIds.add(10_000L + i);
            }
        }

        void prepend(final int count) {
            for (int i = 0; i < count; i++) {
                mIds.add(0, mNextPrependId++);
            }
            notifyItemRangeInserted(0, count);
        }

        int positionOfId(final long id) {
            return mIds.indexOf(id);
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Long getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TextView row =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(parent.getContext());
            row.setText("Row " + mIds.get(position));
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeightPx));
            return row;
        }
    }

    private static final class ParallaxFrameAdapter extends BaseAdapter {
        static final int IMAGE_ID = View.generateViewId();
        private final int mCount;
        private final int mHeightPx;

        ParallaxFrameAdapter(final int count, final int heightPx) {
            mCount = count;
            mHeightPx = heightPx;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position + 1L;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (convertView instanceof FrameLayout) {
                return convertView;
            }
            final FrameLayout frame = new FrameLayout(parent.getContext());
            frame.setClipChildren(true);
            frame.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeightPx));
            final ImageView image = new ImageView(parent.getContext());
            image.setId(IMAGE_ID);
            frame.addView(
                    image,
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, mHeightPx + 80));
            return frame;
        }
    }

    private static final class CountingHapticView extends View {
        int mHapticCount;

        CountingHapticView(final Context context) {
            super(context);
        }

        @Override
        public boolean performHapticFeedback(final int feedbackConstant) {
            mHapticCount++;
            return true;
        }
    }
}
