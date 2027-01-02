// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.CardTransformPresets;
import mobi.parchment.widget.adapterview.CarouselAutoPlayController;
import mobi.parchment.widget.adapterview.CarouselIndicatorView;
import mobi.parchment.widget.adapterview.CollapsingChromeTracker;
import mobi.parchment.widget.adapterview.DragRangeSelectController;
import mobi.parchment.widget.adapterview.GridPinchZoomController;
import mobi.parchment.widget.adapterview.ImageCropParallax;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.ItemMotionPose;
import mobi.parchment.widget.adapterview.MagneticSnapPolicy;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.MotionTransform3D;
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener;
import mobi.parchment.widget.adapterview.OnPrependAnchorListener;
import mobi.parchment.widget.adapterview.PlaybackEligibilityPredicate;
import mobi.parchment.widget.adapterview.PlaybackFocusConfig;
import mobi.parchment.widget.adapterview.PrependAnchorPolicy;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.SharedRowPool;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.SpatialMotionPolicy;
import mobi.parchment.widget.adapterview.StagedAdapter;
import mobi.parchment.widget.adapterview.backdrop.DepthBackdropLayer;
import mobi.parchment.widget.adapterview.backdrop.DepthBackdropRenderer;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.foldable.FoldHingeBounds;
import mobi.parchment.widget.haptics.HapticDetentConfig;
import mobi.parchment.widget.haptics.HapticDetentController;
import mobi.parchment.widget.haptics.HapticDetentType;

final class CandidateStageProbes {
    private static final int VIEWPORT_WIDTH = 360;
    private static final int VIEWPORT_HEIGHT = 256;
    private static final int ROW_HEIGHT = 60;
    private static final int CAROUSEL_CARD_WIDTH = 160;
    private static final int CAROUSEL_CARD_HEIGHT = 120;
    private static final int MAGNETIC_RADIUS_PX = 48;
    private static final float MAGNETIC_ESCAPE_VELOCITY = 900f;
    private static final int UNDO_CAPACITY = 8;
    private static final float CROP_SPEED = 0.8f;
    private static final float CROP_MAX_TRAVEL_PX = 24f;
    private static final float CROP_OVERSCAN_PX = 16f;
    private static final float BACKDROP_SPEED = 0.25f;
    private static final float BACKDROP_SPAN_PX = 120f;
    private static final int BACKDROP_PRIMARY = 0xFF102030;
    private static final int BACKDROP_ACCENT = 0xFF203040;
    private static final int POOL_CAPACITY = 4;
    private static final int WARM_COUNT = 2;
    private static final long AUTO_PLAY_INTERVAL_MS = 2_000L;
    private static final int MAX_VISIBLE_DOTS = 7;
    private static final float MAX_HAPTIC_VELOCITY = 2_000f;
    private static final float COLLAPSE_RANGE_PX = 120f;
    private static final float CHROME_HIDE_PX = 24f;
    private static final float CHROME_SHOW_PX = 16f;
    private static final int HINGE_LEFT_PX = 176;
    private static final int HINGE_RIGHT_PX = 184;
    private static final int SECTION_KEY_FIRST = 1;
    private static final int SECTION_KEY_SECOND = 2;

    private CandidateStageProbes() {}

    static void verifyCore(final Activity activity) {
        CandidateCallbacks.verify(activity);
        verifyMagneticAndSpatialMotion(activity);
        verifyCardDeckParallaxBackdropAndWarmer(activity);
        verifyCarouselAutoPlayIndicatorAndPinch(activity);
        verifyPrependAnchorPlaybackHapticsAndLasso(activity);
        verifyAccordionChromeAndHinge(activity);
    }

    private static void verifyMagneticAndSpatialMotion(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final ListView<Rows> list = JavaContractProbe.inflateVerticalList(activity, host);
        final Rows rows = new Rows(ROW_HEIGHT, true);
        final MagneticSnapPolicy policy =
                new MagneticSnapPolicy(MAGNETIC_RADIUS_PX, MAGNETIC_ESCAPE_VELOCITY);
        list.setMagneticSnapPolicy(policy);
        JavaContractProbe.check(
                policy.equals(list.getMagneticSnapPolicy()),
                "Expected MagneticSnapPolicy round-trip on ListView");
        JavaContractProbe.check(
                policy.shouldCapture(32, 400f),
                "Expected MagneticSnapPolicy to capture within radius and velocity");
        JavaContractProbe.check(
                policy.evaluateTarget(100, 120, 400f) == 120,
                "Expected MagneticSnapPolicy.evaluateTarget to capture nearby candidate");
        JavaContractProbe.check(
                policy.evaluateTarget(100, 120, 1500f) == 100,
                "Expected MagneticSnapPolicy.evaluateTarget to escape above threshold");

        final SpatialMotionPolicy coverFlow = CardTransformPresets.coverFlow3D();
        list.setItemMotionPolicy(coverFlow);
        list.setAdapter(rows);
        host.addView(list);
        JavaContractProbe.measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        JavaContractProbe.check(
                list.getItemMotionPolicy() == coverFlow,
                "Expected SpatialMotionPolicy coverFlow3D installed on ListView");

        final MotionTransform3D out = new MotionTransform3D();
        final ItemMotionPose sidePose =
                new ItemMotionPose(1, 90f, 0.5f, 0.8f, VIEWPORT_HEIGHT, 0f, false, false);
        coverFlow.evaluate(sidePose, out);
        JavaContractProbe.check(
                Math.abs(out.getRotationY()) > 0f && out.getScaleX() < 1f && out.isVisible(),
                "Expected coverFlow3D to tilt and scale non-centered card");

        final ItemMotionPose reducedPose =
                new ItemMotionPose(1, 90f, 0.5f, 0.8f, VIEWPORT_HEIGHT, 0f, false, true);
        coverFlow.evaluate(reducedPose, out);
        JavaContractProbe.check(
                out.getRotationY() == 0f && out.getScaleX() == 1f,
                "Expected coverFlow3D reduced motion to reset to identity");

        final SpatialMotionPolicy[] presets =
                new SpatialMotionPolicy[] {
                    CardTransformPresets.cylindricalWheel(),
                    CardTransformPresets.cardCube(),
                    CardTransformPresets.bookFlip(),
                    CardTransformPresets.accordionFold(),
                    CardTransformPresets.helixDepthWheel(),
                    CardTransformPresets.cardDeckStack(),
                };
        for (int index = 0; index < presets.length; index++) {
            presets[index].evaluate(sidePose, out);
            JavaContractProbe.check(
                    Float.isFinite(out.getAlpha()) && Float.isFinite(out.getZOrder()),
                    "Expected finite spatial motion preset output at index " + index);
        }
        list.setItemMotionPolicy(null);
    }

    private static void verifyCardDeckParallaxBackdropAndWarmer(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final ListView<Rows> deckList = JavaContractProbe.inflateVerticalList(activity, host);
        deckList.setItemMotionPolicy(CardTransformPresets.cardDeckStack());
        deckList.setAdapter(new Rows(ROW_HEIGHT, true));
        host.addView(deckList);
        JavaContractProbe.measureAndLayout(deckList, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);

        final CardDeckTouchController deck = new CardDeckTouchController(UNDO_CAPACITY);
        deck.setAllowedDirections(true, true, false, false);
        deck.attach(deckList);
        JavaContractProbe.check(deck.isAttached(), "Expected CardDeckTouchController attached");
        final boolean dismissed = deck.dismiss(CardDeckTouchController.SwipeDirection.RIGHT);
        JavaContractProbe.check(dismissed, "Expected programmatic card dismiss to succeed");
        final boolean focused = deck.bringToFront(1);
        JavaContractProbe.check(
                focused && deck.getFocusedPosition() == 1,
                "Expected CardDeckTouchController.bringToFront(1) to update focused position");
        JavaContractProbe.check(
                deck.canUndo() && deck.getDismissedCount() == 1,
                "Expected dismissed card recorded on undo stack");
        final CardDeckTouchController.DismissedCard undone = deck.undoLastDismiss();
        JavaContractProbe.check(
                undone != null
                        && undone.getDirection() == CardDeckTouchController.SwipeDirection.RIGHT
                        && !deck.canUndo(),
                "Expected CardDeckTouchController.undoLastDismiss to restore dismissed card");
        deck.detach();
        JavaContractProbe.check(!deck.isAttached(), "Expected CardDeckTouchController detached");

        final ImageCropParallax cropParallax =
                new ImageCropParallax(CROP_SPEED, CROP_MAX_TRAVEL_PX);
        final ItemMotionPose verticalPose =
                new ItemMotionPose(0, 100f, 0.5f, 1f, VIEWPORT_HEIGHT, 0f, true, false);
        final float clampedShift =
                cropParallax.computeTranslationPx(verticalPose, CROP_OVERSCAN_PX);
        JavaContractProbe.check(
                Math.abs(clampedShift) <= CROP_OVERSCAN_PX && clampedShift != 0f,
                "Expected ImageCropParallax bounded within overscan");
        final TextView sampleImage = new TextView(activity);
        cropParallax.applyToImageView(sampleImage, verticalPose, CROP_OVERSCAN_PX);
        JavaContractProbe.check(
                sampleImage.getTranslationY() == clampedShift,
                "Expected ImageCropParallax applied to Y axis");
        ImageCropParallax.resetImageView(sampleImage);
        JavaContractProbe.check(
                sampleImage.getTranslationY() == 0f,
                "Expected ImageCropParallax.resetImageView to restore zero translation");

        final DepthBackdropLayer layer =
                new DepthBackdropLayer(
                        BACKDROP_SPEED, BACKDROP_SPAN_PX, BACKDROP_PRIMARY, BACKDROP_ACCENT);
        final DepthBackdropRenderer renderer =
                new DepthBackdropRenderer(Collections.singletonList(layer));
        JavaContractProbe.check(
                renderer.getLayerCount() == 1
                        && renderer.computeLayerPhasePx(0, 40L, false) > 0f
                        && renderer.computeLayerPhasePx(0, 40L, true) == 0f,
                "Expected DepthBackdropRenderer phase and reduced-motion zero fallback");
        final Bitmap backdropBitmap =
                Bitmap.createBitmap(VIEWPORT_WIDTH, ROW_HEIGHT, Bitmap.Config.ARGB_8888);
        try {
            renderer.draw(new Canvas(backdropBitmap), VIEWPORT_WIDTH, ROW_HEIGHT, 40L, true, false);
        } finally {
            backdropBitmap.recycle();
        }

        final StagedTextAdapter stagedAdapter = new StagedTextAdapter(ROW_HEIGHT);
        final ListView<StagedTextAdapter> stagedList =
                JavaContractProbe.inflateVerticalList(activity, host);
        stagedList.setAdapter(stagedAdapter);
        host.removeAllViews();
        host.addView(stagedList);
        JavaContractProbe.measureAndLayout(stagedList, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        JavaContractProbe.check(
                stagedList.getChildCount() > 0 && stagedAdapter.bindCalls() > 0,
                "Expected StagedAdapter rows laid out and bound");
        try (SharedRowPool pool = new SharedRowPool(POOL_CAPACITY);
                AsyncPoolWarmer warmer = new AsyncPoolWarmer(activity, new DirectExecutor())) {
            warmer.warm(pool, stagedAdapter, 0, WARM_COUNT);
            JavaContractProbe.check(
                    stagedAdapter.createdCalls() >= WARM_COUNT,
                    "Expected AsyncPoolWarmer to invoke TypedViewFactory.createView");
        }
    }

    private static void verifyCarouselAutoPlayIndicatorAndPinch(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final MaskedCarouselView<Rows> carousel = new MaskedCarouselView<>(activity);
        final Rows carouselRows = new Rows(CAROUSEL_CARD_WIDTH, CAROUSEL_CARD_HEIGHT, true);
        carousel.setPreset(MaskedCarouselView.Preset.UNCONTAINED);
        carousel.setPreset(MaskedCarouselView.Preset.FULL_SCREEN);
        carousel.setPreset(MaskedCarouselView.Preset.CENTERED_HERO);
        carousel.setAdapter(carouselRows);
        host.addView(carousel);
        JavaContractProbe.measureAndLayout(carousel, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        JavaContractProbe.check(
                carousel.getPreset() == MaskedCarouselView.Preset.CENTERED_HERO
                        && carousel.getChildCount() > 0,
                "Expected MaskedCarouselView CENTERED_HERO to lay out cards");

        final CarouselIndicatorView indicator = new CarouselIndicatorView(activity);
        indicator.setStyle(CarouselIndicatorView.Style.SCROLLING_DOTS);
        indicator.setMaxVisibleDots(MAX_VISIBLE_DOTS);
        indicator.attachTo(carousel);
        host.addView(indicator);
        JavaContractProbe.measureAndLayout(indicator, VIEWPORT_WIDTH, ROW_HEIGHT);
        JavaContractProbe.check(
                indicator.getPageCount() == carouselRows.getCount(),
                "Expected CarouselIndicatorView synced to carousel page count");
        final Bitmap indicatorBitmap =
                Bitmap.createBitmap(VIEWPORT_WIDTH, ROW_HEIGHT, Bitmap.Config.ARGB_8888);
        try {
            indicator.draw(new Canvas(indicatorBitmap));
        } finally {
            indicatorBitmap.recycle();
        }
        indicator.detach();

        final CarouselAutoPlayController autoPlay = new CarouselAutoPlayController();
        autoPlay.setLoopMode(CarouselAutoPlayController.LoopMode.PING_PONG);
        autoPlay.setIntervalMillis(AUTO_PLAY_INTERVAL_MS);
        autoPlay.attach(carousel);
        JavaContractProbe.check(
                autoPlay.isAttached(), "Expected CarouselAutoPlayController attached");
        autoPlay.setPaused(true);
        final boolean advanced = autoPlay.advanceNow();
        JavaContractProbe.check(
                advanced && autoPlay.getCurrentPosition() == 1,
                "Expected CarouselAutoPlayController.advanceNow to advance to position 1");
        autoPlay.detach();

        final GridView<Rows> grid = new GridView<>(activity);
        grid.setFixedLaneCount(2);
        grid.setAdapter(new Rows(ROW_HEIGHT, true));
        host.removeAllViews();
        host.addView(grid);
        JavaContractProbe.measureAndLayout(grid, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final RecordingPinchListener tierListener = new RecordingPinchListener();
        try (GridPinchZoomController pinch =
                GridPinchZoomController.attach(grid, new int[] {1, 2, 4}, tierListener)) {
            JavaContractProbe.check(
                    pinch.getCurrentColumnCount() == 2,
                    "Expected initial pinch tier column count 2");
            JavaContractProbe.check(
                    pinch.zoomOut() && pinch.getCurrentColumnCount() == 4,
                    "Expected GridPinchZoomController.zoomOut to switch to 4 columns");
            JavaContractProbe.check(
                    pinch.zoomIn() && pinch.getCurrentColumnCount() == 2,
                    "Expected GridPinchZoomController.zoomIn to switch back to 2 columns");
            JavaContractProbe.check(
                    pinch.setColumnCount(1) && pinch.getCurrentColumnCount() == 1,
                    "Expected GridPinchZoomController.setColumnCount(1) to succeed");
            JavaContractProbe.check(
                    tierListener.lastColumns() == 1,
                    "Expected OnColumnTierChangedListener to observe final tier 1");
        }
    }

    private static void verifyPrependAnchorPlaybackHapticsAndLasso(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final ListView<PrependableAdapter> list =
                JavaContractProbe.inflateVerticalList(activity, host);
        final PrependableAdapter adapter = new PrependableAdapter(ROW_HEIGHT);
        final RecordingPrependListener prependListener = new RecordingPrependListener();
        list.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
        list.setOnPrependAnchorListener(prependListener);
        list.setAdapter(adapter);
        host.addView(list);
        JavaContractProbe.measureAndLayout(host, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        JavaContractProbe.measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        JavaContractProbe.check(
                list.getPrependAnchorPolicy() == PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                "Expected MAINTAIN_VIEWPORT_ANCHOR installed");
        final long anchorIdBefore = adapter.getItemId(0);
        adapter.prependBatch(3);
        JavaContractProbe.measureAndLayout(host, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        JavaContractProbe.measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int firstVisibleAfter = list.getFirstVisiblePosition();
        JavaContractProbe.check(
                firstVisibleAfter == 3 && adapter.getItemId(firstVisibleAfter) == anchorIdBefore,
                "Expected MAINTAIN_VIEWPORT_ANCHOR to keep original first item anchored at index"
                        + " 3");
        JavaContractProbe.check(
                prependListener.lastPrependedCount() == 3,
                "Expected OnPrependAnchorListener to report 3 prepended items");

        final PlaybackFocusConfig focusConfig =
                new PlaybackFocusConfig.Builder()
                        .minVisibleFraction(0.5f)
                        .targetFocusFraction(0.5f)
                        .dwellMillis(0L)
                        .build();
        final RecordingPlaybackListener playbackListener = new RecordingPlaybackListener();
        final ActivePlaybackFocusController playback =
                list.observePlaybackFocus(focusConfig, new EvenEligibility(), playbackListener);
        try {
            playback.evaluateNow();
            if (list.getWindowVisibility() == View.VISIBLE) {
                JavaContractProbe.check(
                        playback.getActivePosition() >= 0 && playbackListener.updateCount() > 0,
                        "Expected ActivePlaybackFocusController to select an eligible visible"
                                + " item");
            } else {
                JavaContractProbe.check(
                        playback.getActivePosition() == AdapterView.INVALID_POSITION
                                && !playback.isScrollingTooFast(),
                        "Expected ActivePlaybackFocusController to pause while window is not"
                                + " visible");
            }
        } finally {
            playback.close();
        }
        JavaContractProbe.check(
                playback.getActivePosition() == AdapterView.INVALID_POSITION
                        && playback.getActiveStableId() == AdapterView.INVALID_ROW_ID,
                "Expected closed ActivePlaybackFocusController to clear active playback state");

        final HapticDetentConfig hapticConfig =
                new HapticDetentConfig.Builder()
                        .setMinIntervalMs(0L)
                        .setMaxVelocityPxPerSec(MAX_HAPTIC_VELOCITY)
                        .build();
        list.setHapticDetentConfig(hapticConfig);
        JavaContractProbe.check(
                hapticConfig.equals(list.getHapticDetentConfig()),
                "Expected HapticDetentConfig installed on ListView");
        final HapticDetentController haptics = new HapticDetentController(hapticConfig);
        JavaContractProbe.check(
                haptics.trigger(list, HapticDetentType.SNAP_TICK, 400f),
                "Expected HapticDetentController to trigger below max velocity");
        JavaContractProbe.check(
                !haptics.trigger(list, HapticDetentType.SNAP_TICK, 5_000f),
                "Expected HapticDetentController to gate above max velocity");
        haptics.reset();

        list.setMultiSelectEnabled(true);
        final RecordingLassoListener lassoListener = new RecordingLassoListener();
        try (DragRangeSelectController lasso =
                DragRangeSelectController.attach(list, lassoListener)) {
            lasso.startSelection(0);
            lasso.updateSelection(2);
            JavaContractProbe.check(
                    lasso.isActive()
                            && lasso.getAnchorPosition() == 0
                            && lasso.getCurrentPosition() == 2
                            && list.isItemChecked(0)
                            && list.isItemChecked(1)
                            && list.isItemChecked(2)
                            && lassoListener.lastSelectedCount() == 3,
                    "Expected DragRangeSelectController to check range [0..2]");
            lasso.endSelection();
            JavaContractProbe.check(
                    !lasso.isActive(), "Expected DragRangeSelectController inactive after end");
        }
    }

    private static void verifyAccordionChromeAndHinge(final Activity activity) {
        final SectionAdapter sections =
                new SectionAdapter(
                        2,
                        SectionAdapter.StableIdMode.ISOLATED,
                        SectionAdapter.ViewTypeMode.ISOLATED);
        final int matchParent = ViewGroup.LayoutParams.MATCH_PARENT;
        final Rows first = new Rows(matchParent, ROW_HEIGHT, true, 4);
        final Rows second = new Rows(matchParent, ROW_HEIGHT, true, 4);
        sections.insertSection(0, first, SECTION_KEY_FIRST);
        sections.insertSection(1, second, SECTION_KEY_SECOND);
        sections.setSectionCollapseMode(
                SECTION_KEY_FIRST, SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER);
        sections.setSectionCollapseMode(SECTION_KEY_SECOND, SectionAdapter.CollapseMode.HIDE_ALL);
        sections.setSectionExpanded(SECTION_KEY_FIRST, false);
        sections.setSectionExpanded(SECTION_KEY_SECOND, false);
        JavaContractProbe.check(
                sections.getCount() == 1
                        && !sections.isSectionExpanded(SECTION_KEY_FIRST)
                        && !sections.isSectionExpanded(SECTION_KEY_SECOND),
                "Expected collapsed SectionAdapter to keep only first header row");

        final Bundle saved = sections.saveExpandedState();
        final Bundle restoredBundle = Parcels.roundTripBundle(saved, activity.getClassLoader());
        final SectionAdapter restored =
                new SectionAdapter(
                        2,
                        SectionAdapter.StableIdMode.ISOLATED,
                        SectionAdapter.ViewTypeMode.ISOLATED);
        restored.insertSection(0, new Rows(matchParent, ROW_HEIGHT, true, 4), SECTION_KEY_FIRST);
        restored.insertSection(1, new Rows(matchParent, ROW_HEIGHT, true, 4), SECTION_KEY_SECOND);
        restored.setSectionCollapseMode(
                SECTION_KEY_FIRST, SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER);
        restored.setSectionCollapseMode(SECTION_KEY_SECOND, SectionAdapter.CollapseMode.HIDE_ALL);
        restored.restoreExpandedState(restoredBundle);
        JavaContractProbe.check(
                !restored.isSectionExpanded(SECTION_KEY_FIRST)
                        && !restored.isSectionExpanded(SECTION_KEY_SECOND)
                        && restored.getCount() == 1,
                "Expected SectionAdapter expanded state to survive Bundle parcel round-trip");
        restored.setSectionExpanded(SECTION_KEY_FIRST, true);
        restored.setSectionExpanded(SECTION_KEY_SECOND, true);
        JavaContractProbe.check(
                restored.getCount() == 8,
                "Expected expanded SectionAdapter to restore full 8 rows");

        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final ListView<Rows> list = JavaContractProbe.inflateVerticalList(activity, host);
        list.setAdapter(new Rows(ROW_HEIGHT, true));
        host.addView(list);
        JavaContractProbe.measureAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);

        final RecordingChromeListener chromeListener = new RecordingChromeListener();
        try (CollapsingChromeTracker chrome =
                CollapsingChromeTracker.attach(
                        list, COLLAPSE_RANGE_PX, CHROME_HIDE_PX, CHROME_SHOW_PX, chromeListener)) {
            chrome.setSnapHeaderToNearestEdge(true);
            JavaContractProbe.check(
                    chrome.isSnapHeaderToNearestEdge() && chrome.isChromeVisible(),
                    "Expected CollapsingChromeTracker initial chrome visible");
            Touches.drag(list, true, 220f, 80f, 4, 16L);
            JavaContractProbe.check(
                    chrome.getCollapseProgress() > 0f && chromeListener.updates() > 0,
                    "Expected CollapsingChromeTracker progress to advance on downward scroll");
            chrome.reset();
            JavaContractProbe.check(
                    chrome.getCollapseProgress() == 0f && chrome.isChromeVisible(),
                    "Expected CollapsingChromeTracker.reset to restore expanded visible state");
        }

        final FoldHingeBounds hinge =
                new FoldHingeBounds(
                        new Rect(HINGE_LEFT_PX, 0, HINGE_RIGHT_PX, VIEWPORT_HEIGHT), true, true);
        JavaContractProbe.check(
                !hinge.isEmpty()
                        && hinge.leftPaneWidth(VIEWPORT_WIDTH) == HINGE_LEFT_PX
                        && hinge.rightPaneWidth(VIEWPORT_WIDTH) == HINGE_LEFT_PX
                        && hinge.computeLeftLaneCount(VIEWPORT_WIDTH, 4) == 2,
                "Expected FoldHingeBounds pane geometry and lane split");
        list.setFoldHingeBounds(hinge);
        JavaContractProbe.check(
                hinge.equals(list.getFoldHingeBounds()),
                "Expected FoldHingeBounds retained on ListView");
        list.setSnapAlignment(SnapAlignment.CENTER);
        final SnapAlignment flatAlignment =
                SnapAlignment.forHinge(FoldHingeBounds.NONE, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final SnapAlignment splitAlignment =
                SnapAlignment.forHinge(hinge, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        JavaContractProbe.check(
                SnapAlignment.CENTER.equals(flatAlignment)
                        && !SnapAlignment.CENTER.equals(splitAlignment),
                "Expected SnapAlignment.forHinge to shift off-center for vertical book hinge");
    }

    private static final class DirectExecutor implements Executor {
        @Override
        public void execute(final Runnable command) {
            command.run();
        }
    }

    private static final class StagedTextAdapter extends BaseAdapter implements StagedAdapter {
        private static final int ITEM_COUNT = 12;

        private final int mHeight;
        private int mCreatedCalls;
        private int mBindCalls;

        StagedTextAdapter(final int height) {
            mHeight = height;
        }

        @Override
        public int getCount() {
            return ITEM_COUNT;
        }

        @Override
        public String getItem(final int position) {
            return "staged-" + position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View createView(final Context context, final ViewGroup parent, final int viewType) {
            mCreatedCalls++;
            final TextView row = new TextView(context);
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeight));
            return row;
        }

        @Override
        public void bindView(final int position, final View view, final ViewGroup parent) {
            mBindCalls++;
            ((TextView) view).setText(getItem(position));
        }

        @Override
        public boolean supportsAsyncPreparation() {
            return true;
        }

        @Override
        public Object prepareItem(final int position) {
            return "prepared-" + position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View row =
                    convertView != null ? convertView : createView(parent.getContext(), parent, 0);
            bindView(position, row, parent);
            return row;
        }

        int createdCalls() {
            return mCreatedCalls;
        }

        int bindCalls() {
            return mBindCalls;
        }
    }

    private static final class PrependableAdapter extends IncrementalAdapter {
        private final int mHeight;
        private final List<Long> mIds = new ArrayList<>();
        private long mNextPrependId = 1_000L;

        PrependableAdapter(final int height) {
            mHeight = height;
            for (long id = 10L; id < 22L; id++) {
                mIds.add(id);
            }
        }

        void prependBatch(final int count) {
            for (int index = 0; index < count; index++) {
                mIds.add(0, mNextPrependId++);
            }
            notifyItemRangeInserted(0, count);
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
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeight));
            row.setText("item-" + mIds.get(position));
            return row;
        }
    }

    private static final class RecordingPinchListener
            implements GridPinchZoomController.OnColumnTierChangedListener {
        private int mLastColumns;

        @Override
        public void onColumnTierChanged(
                final int columnCount,
                final int tierIndex,
                final long focalStableId,
                final int focalPosition) {
            mLastColumns = columnCount;
        }

        int lastColumns() {
            return mLastColumns;
        }
    }

    private static final class RecordingPrependListener implements OnPrependAnchorListener {
        private int mLastPrependedCount;

        @Override
        public void onItemsPrepended(final int prependedCount, final int firstNewItemPosition) {
            mLastPrependedCount = prependedCount;
        }

        int lastPrependedCount() {
            return mLastPrependedCount;
        }
    }

    private static final class EvenEligibility implements PlaybackEligibilityPredicate {
        @Override
        public boolean isEligibleForPlayback(final int position, final long stableId) {
            return stableId != AdapterView.INVALID_ROW_ID && (stableId % 2L == 0L);
        }
    }

    private static final class RecordingPlaybackListener implements OnActivePlaybackItemListener {
        private int mUpdateCount;

        @Override
        public void onActivePlaybackItemChanged(
                final int activePosition,
                final long activeStableId,
                final int nextCandidatePosition,
                final long nextCandidateStableId,
                final boolean scrollingTooFast) {
            mUpdateCount++;
        }

        int updateCount() {
            return mUpdateCount;
        }
    }

    private static final class RecordingLassoListener
            implements DragRangeSelectController.OnRangeSelectListener {
        private int mLastSelectedCount;

        @Override
        public void onRangeSelectionChanged(
                final int anchorPosition, final int currentPosition, final int selectedCount) {
            mLastSelectedCount = selectedCount;
        }

        int lastSelectedCount() {
            return mLastSelectedCount;
        }
    }

    private static final class RecordingChromeListener
            implements CollapsingChromeTracker.OnChromeStateChangedListener {
        private int mUpdates;

        @Override
        public void onChromeStateChanged(
                final float collapseProgress, final boolean chromeVisible) {
            mUpdates++;
        }

        int updates() {
            return mUpdates;
        }
    }
}
