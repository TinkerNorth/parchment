// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Looper;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.engine.CarouselEngine;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class M3CarouselAutoPlayIndicatorTest {

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        setReducedMotion(false);
        setTouchExploration(false);
    }

    @After
    public void tearDown() {
        setReducedMotion(false);
        setTouchExploration(false);
    }

    @Test
    public void carouselGeometry_allFivePresetsComputeExpectedSlotArrangements() {
        // 1. HERO: one large card + trailing preview.
        final CarouselEngine hero =
                CarouselGeometry.create(300, 10, 100, 40, MaskedCarouselView.Preset.HERO, 5, false);
        assertEquals(250, hero.fullWidth());
        assertEquals(1, hero.largeCount());
        assertSlot(hero, 0, 0, 0, 250);
        assertSlot(hero, 1, 0, 260, 300);

        // 2. MULTI_BROWSE: multiple preferred-width cards + preview.
        final CarouselEngine multi =
                CarouselGeometry.create(
                        370, 10, 100, 40, MaskedCarouselView.Preset.MULTI_BROWSE, 10, false);
        assertEquals(3, multi.largeCount());
        assertEquals(100, multi.fullWidth());
        assertSlot(multi, 0, 0, 0, 100);
        assertSlot(multi, 1, 0, 110, 210);
        assertSlot(multi, 2, 0, 220, 320);
        assertSlot(multi, 3, 0, 330, 370);

        // 3. CENTERED_HERO: symmetric previews on leading & trailing edges framing center hero.
        final CarouselEngine centered =
                CarouselGeometry.create(
                        300, 10, 180, 40, MaskedCarouselView.Preset.CENTERED_HERO, 5, false);
        assertEquals(200, centered.fullWidth());
        assertEquals(40, centered.peek());
        assertEquals(210, centered.step());
        // Frame 0: hero + 2 trailing previews fill viewport with zero dead space.
        assertSlot(centered, 0, 0, 0, 200);
        assertSlot(centered, 1, 0, 210, 250);
        assertSlot(centered, 2, 0, 260, 300);
        // Interior frame 2: symmetric 40px leading & trailing previews framing centered 200px hero.
        final long frame2 = centered.focalScroll(2);
        assertEquals(420L, frame2);
        assertSlot(centered, 1, frame2, 0, 40);
        assertSlot(centered, 2, frame2, 50, 250);
        assertSlot(centered, 3, frame2, 260, 300);
        assertEquals(
                centered.end(1, frame2) - centered.start(1, frame2),
                centered.end(3, frame2) - centered.start(3, frame2));
        assertEquals(centered.start(2, frame2), 300 - centered.end(2, frame2));
        // Last frame 4: 2 leading previews + trailing hero.
        final long frame4 = centered.maxScroll();
        assertSlot(centered, 2, frame4, 0, 40);
        assertSlot(centered, 3, frame4, 50, 90);
        assertSlot(centered, 4, frame4, 100, 300);

        // 4. UNCONTAINED: uniform preferred-width cards flowing smoothly off viewport edge.
        final CarouselEngine uncontained =
                CarouselGeometry.create(
                        400, 10, 150, 40, MaskedCarouselView.Preset.UNCONTAINED, 5, false);
        assertEquals(150, uncontained.fullWidth());
        assertEquals(160, uncontained.step());
        assertEquals(390L, uncontained.maxScroll());
        assertSlot(uncontained, 0, 0, 0, 150);
        assertSlot(uncontained, 1, 0, 160, 310);
        assertSlot(uncontained, 2, 0, 320, 470);
        assertEquals(150, uncontained.end(2, 0) - uncontained.start(2, 0));
        assertEquals(80, uncontained.exposedInViewport(320, 470));
        assertSlot(uncontained, 4, uncontained.maxScroll(), 250, 400);
        assertSlot(uncontained, 3, uncontained.maxScroll(), 90, 240);
        assertSlot(uncontained, 2, uncontained.maxScroll(), -70, 80);

        // 5. FULL_SCREEN: 100% viewport extent with optional spacing.
        final CarouselEngine fullScreen =
                CarouselGeometry.create(
                        320, 12, 100, 40, MaskedCarouselView.Preset.FULL_SCREEN, 4, false);
        assertEquals(320, fullScreen.fullWidth());
        assertEquals(332, fullScreen.step());
        assertEquals(996L, fullScreen.maxScroll());
        assertSlot(fullScreen, 0, 0, 0, 320);
        assertSlot(fullScreen, 1, 332L, 0, 320);
        assertSlot(fullScreen, 0, 166L, -166, 154);
        assertSlot(fullScreen, 1, 166L, 166, 486);
        assertEquals(12, fullScreen.start(1, 166L) - fullScreen.end(0, 166L));
    }

    @Test
    public void carouselGeometry_circularWrappingSupportsNegativeAndForwardWrapping() {
        final CarouselEngine centeredCircular =
                CarouselGeometry.create(
                        300, 10, 180, 40, MaskedCarouselView.Preset.CENTERED_HERO, 5, true);
        assertTrue(centeredCircular.isCircular());
        assertEquals(1050L, centeredCircular.periodLength());
        // Even at scroll 0, item 4 is the leading symmetric preview and item 1 is trailing preview.
        assertEquals(-1L, centeredCircular.firstSlot(0L));
        assertEquals(3L, centeredCircular.endExclusiveSlot(0L));
        assertEquals(4, centeredCircular.adapterPosition(-1L));
        assertEquals(0, centeredCircular.startForSlot(-1L, 0L));
        assertEquals(40, centeredCircular.endForSlot(-1L, 0L));
        assertEquals(50, centeredCircular.startForSlot(0L, 0L));
        assertEquals(250, centeredCircular.endForSlot(0L, 0L));
        assertEquals(260, centeredCircular.startForSlot(1L, 0L));
        assertEquals(300, centeredCircular.endForSlot(1L, 0L));

        // Negative scroll wraps smoothly backward to item 4 centered.
        assertEquals(4, centeredCircular.focalPosition(-210L));
        // Full cycle forward lands back on item 0.
        assertEquals(0, centeredCircular.focalPosition(1050L));

        final CarouselEngine fullScreenCircular =
                CarouselGeometry.create(
                        300, 0, 180, 40, MaskedCarouselView.Preset.FULL_SCREEN, 3, true);
        assertEquals(-1L, fullScreenCircular.firstSlot(-150L));
        assertEquals(2, fullScreenCircular.adapterPosition(-1L));
        assertEquals(-150, fullScreenCircular.startForSlot(-1L, -150L));
        assertEquals(150, fullScreenCircular.endForSlot(-1L, -150L));
        assertEquals(150, fullScreenCircular.startForSlot(0L, -150L));
        assertEquals(450, fullScreenCircular.endForSlot(0L, -150L));
    }

    @Test
    public void maskedCarouselView_verticalOrientationSupportsFullScreenCenteredHeroAndTouchDrag() {
        final MaskAwareCards adapter = new MaskAwareCards(5);
        final MaskedCarouselView<MaskAwareCards> carousel = mountCarousel(adapter, 200, 400);
        carousel.setVertical(true);
        carousel.setPreset(MaskedCarouselView.Preset.FULL_SCREEN);
        layoutCarousel(carousel, 200, 400);

        assertTrue(carousel.isVertical());
        assertTrue(carousel.canScrollVertically(1));
        assertFalse(carousel.canScrollHorizontally(1));

        final View firstTile = tileFor(carousel, 0);
        assertEquals(0, firstTile.getLeft());
        assertEquals(200, firstTile.getRight());
        assertEquals(0, firstTile.getTop());
        assertEquals(400, firstTile.getBottom());

        // Programmatic vertical scroll moves cleanly to card 1.
        assertEquals(400, carousel.scrollByPixels(400));
        assertEquals(1, carousel.getCurrentFocalPosition());
        final View secondTile = tileFor(carousel, 1);
        assertEquals(0, secondTile.getTop());
        assertEquals(400, secondTile.getBottom());

        // Vertical touch drag (finger moving up) advances scroll past touch slop natively.
        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        dragVertical(carousel, 100f, 320f, 200f);
        assertEquals(400L + (120 - slop), carousel.getScrollOffsetPixels());
        carousel.stopScroll();

        // CENTERED_HERO in vertical mode frames center hero with symmetric top/bottom previews.
        carousel.setPreset(MaskedCarouselView.Preset.CENTERED_HERO);
        layoutCarousel(carousel, 200, 400);
        carousel.scrollToPosition(2);
        layoutCarousel(carousel, 200, 400);
        final View prev = tileFor(carousel, 1);
        final View hero = tileFor(carousel, 2);
        final View next = tileFor(carousel, 3);
        assertEquals(prev.getHeight(), next.getHeight());
        assertTrue(hero.getHeight() > prev.getHeight());
        assertEquals(hero.getTop(), 400 - hero.getBottom());
    }

    @Test
    public void maskedCarouselView_circularScrollWrapsInBothDirections() {
        final MaskAwareCards adapter = new MaskAwareCards(5);
        final MaskedCarouselView<MaskAwareCards> carousel = mountCarousel(adapter, 300, 100);
        carousel.setPreset(MaskedCarouselView.Preset.HERO);
        carousel.setCircularScroll(true);
        layoutCarousel(carousel, 300, 100);

        assertTrue(carousel.isCircularScroll());
        assertTrue(carousel.canScrollHorizontally(-1));
        assertTrue(carousel.canScrollHorizontally(1));

        final int step = (int) carousel.focalOffsetForPosition(1);
        assertEquals(252, step);

        // Scrolling backward past item 0 wraps cleanly to item 4.
        assertEquals(-step, carousel.scrollByPixels(-step));
        assertEquals(4, carousel.getCurrentFocalPosition());

        // Smooth scroll from item 4 to item 0 takes the shortest forward wrap (+step, not rewind).
        final int seekDist = carousel.sceneLayout().getScrollToPositionDistance(carousel, 0);
        assertEquals(-step, seekDist);
        assertTrue(carousel.smoothScrollToPosition(0, null));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        assertEquals(0, carousel.getCurrentFocalPosition());
    }

    @Test
    public void maskedCarouselView_maskAwareListenerAndItemMaskParallaxFactor() {
        final MaskAwareCards adapter = new MaskAwareCards(5);
        final MaskedCarouselView<MaskAwareCards> carousel = mountCarousel(adapter, 300, 100);
        final List<MaskEvent> events = new ArrayList<>();
        carousel.setOnCarouselItemMaskListener(
                (host, itemView, position, maskFraction, focalFraction, exposedPx, fullPx) ->
                        events.add(
                                new MaskEvent(
                                        position, maskFraction, focalFraction, exposedPx, fullPx)));

        // Initial HERO state at scroll 0: card 0 full (252px), card 1 preview (48px).
        final MaskAwareCard card0 = cardFor(carousel, 0);
        final MaskAwareCard card1 = cardFor(carousel, 1);
        assertEquals(1f, card0.mMaskFraction, 0.001f);
        assertEquals(1f, card0.mFocalFraction, 0.001f);
        assertEquals(252, card0.mExposedPx);
        assertEquals(252, card0.mFullPx);

        assertEquals(48f / 252f, card1.mMaskFraction, 0.001f);
        assertEquals(0f, card1.mFocalFraction, 0.001f);
        assertEquals(48, card1.mExposedPx);
        assertEquals(252, card1.mFullPx);
        assertFalse(events.isEmpty());

        // Verify itemMaskParallaxFactor shifts inner content cleanly across 0f, 0.5f, 1f.
        // Excess for card 1 = 252 - 48 = 204.
        assertEquals(0.5f, carousel.getItemMaskParallaxFactor(), 0.0001f);
        assertEquals(-102, card1.getLeft());

        carousel.setItemMaskParallaxFactor(0f);
        assertEquals(0f, carousel.getItemMaskParallaxFactor(), 0.0001f);
        assertEquals(0, card1.getLeft());

        carousel.setItemMaskParallaxFactor(1f);
        assertEquals(1f, carousel.getItemMaskParallaxFactor(), 0.0001f);
        assertEquals(-204, card1.getLeft());

        // Invalid parallax factors throw IllegalArgumentException.
        try {
            carousel.setItemMaskParallaxFactor(-0.1f);
            fail("Expected IllegalArgumentException for negative factor");
        } catch (final IllegalArgumentException expected) {
            // Expected.
        }
        try {
            carousel.setItemMaskParallaxFactor(1.1f);
            fail("Expected IllegalArgumentException for factor > 1");
        } catch (final IllegalArgumentException expected) {
            // Expected.
        }

        // Scroll halfway to card 1 -> maskFraction & focalFraction both advance smoothly.
        carousel.setItemMaskParallaxFactor(0.5f);
        carousel.scrollByPixels(126);
        assertTrue(card1.mMaskFraction > 0.5f && card1.mMaskFraction < 1f);
        assertEquals(0.5f, card1.mFocalFraction, 0.02f);
    }

    @Test
    public void maskedCarouselView_tapToFocusScrollsPreviewToFocalOffsetWhenEnabled() {
        final MaskAwareCards adapter = new MaskAwareCards(5);
        final MaskedCarouselView<MaskAwareCards> carousel = mountCarousel(adapter, 300, 100);
        final List<Integer> clicked = new ArrayList<>();
        carousel.setOnItemClickListener(
                new AdapterView.OnItemClickListener() {
                    @Override
                    public void onItemClick(
                            final AdapterView<?> parent,
                            final View view,
                            final int position,
                            final long id) {
                        clicked.add(position);
                    }
                });

        // Default tapToFocusEnabled == false: tapping preview card 1 delivers item click directly.
        assertFalse(carousel.isTapToFocusEnabled());
        tap(carousel, 275f, 50f);
        assertEquals(1, clicked.size());
        assertEquals(Integer.valueOf(1), clicked.get(0));
        assertEquals(0L, carousel.getScrollOffsetPixels());
        clicked.clear();

        // Enable tapToFocusEnabled: tapping preview card 1 scrolls smoothly to focal offset 1.
        carousel.setTapToFocusEnabled(true);
        assertTrue(carousel.isTapToFocusEnabled());
        assertEquals(252L, carousel.focalOffsetForPosition(1));
        tap(carousel, 275f, 50f);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));

        assertTrue(
                "Cropped preview tap should focus instead of activating item", clicked.isEmpty());
        assertEquals(1, carousel.getCurrentFocalPosition());
        assertEquals(carousel.focalOffsetForPosition(1), carousel.getScrollOffsetPixels());

        // Tapping the now-focal full card 1 delivers item click normally.
        tap(carousel, 120f, 50f);
        assertEquals(1, clicked.size());
        assertEquals(Integer.valueOf(1), clicked.get(0));
    }

    @Test
    public void autoPlayController_closeDuringProgressLeavesNoPendingTickOrResume() {
        final FakeClock clock = new FakeClock(1_000L);
        final CarouselAutoPlayController controller = new CarouselAutoPlayController(clock);
        final RecordingCarousel carousel = new RecordingCarousel(mActivity);
        mountCarousel(carousel, new MaskAwareCards(3), 300, 100);
        controller.setPauseOnFocus(false);
        controller.setOnAutoPlayProgressListener(new CloseOnProgress(controller));
        controller.attach(carousel);
        assertTrue(controller.isRunning());
        clock.advanceBy(500L);
        carousel.runTick();
        assertFalse(controller.isAttached());
        assertFalse(carousel.hasPendingWork());

        controller.setOnAutoPlayProgressListener(null);
        controller.attach(carousel);
        controller.onHostScrollStateChanged(carousel, ScrollState.dragging);
        controller.setOnAutoPlayProgressListener(new CloseOnProgress(controller));
        controller.onHostScrollStateChanged(carousel, ScrollState.idle);
        assertFalse(controller.isAttached());
        assertFalse(carousel.hasPendingWork());
    }

    @Test
    public void autoPlayController_retiredCompletionAndTickCannotDriveAnotherAttachment() {
        final FakeClock clock = new FakeClock(1_000L);
        final CarouselAutoPlayController controller = new CarouselAutoPlayController(clock);
        final RecordingCarousel first = new RecordingCarousel(mActivity);
        mountCarousel(first, new MaskAwareCards(3), 300, 100);
        controller.setPauseOnFocus(false);
        controller.attach(first);
        assertTrue(controller.advanceNow());
        final Runnable oldTick = first.mDelay;
        final ScrollCompletion oldCompletion = first.mCompletion;
        assertNotNull(oldTick);
        assertNotNull(oldCompletion);
        controller.close();

        final RecordingCarousel second = new RecordingCarousel(mActivity);
        mountCarousel(second, new MaskAwareCards(3), 300, 100);
        controller.attach(second);
        assertTrue(controller.advanceNow());
        oldCompletion.onFinished(ScrollCompletion.Outcome.INTERRUPTED);
        assertEquals(1, controller.getCurrentPosition());
        clock.advanceBy(controller.getIntervalMillis());
        oldTick.run();
        assertEquals(1, controller.getCurrentPosition());
        second.mCompletion.onFinished(ScrollCompletion.Outcome.TARGET_REMOVED);
        assertEquals(0, controller.getCurrentPosition());

        final ScrollCompletion priorSession = second.mCompletion;
        controller.close();
        controller.attach(second);
        assertTrue(controller.advanceNow());
        priorSession.onFinished(ScrollCompletion.Outcome.INTERRUPTED);
        assertEquals(1, controller.getCurrentPosition());
        controller.close();
    }

    @Test
    public void rejectedTimedSeekRetriesWithoutSpinningOrLosingAPendingCompletion() {
        final FakeClock clock = new FakeClock(1_000L);
        final RecordingCarousel carousel = new RecordingCarousel(mActivity);
        mountCarousel(carousel, new MaskAwareCards(3), 300, 100);
        try (CarouselAutoPlayController controller = new CarouselAutoPlayController(clock)) {
            controller.setPauseOnFocus(false);
            controller.attach(carousel);
            assertTrue(controller.advanceNow());
            final ScrollCompletion pending = carousel.mCompletion;
            assertNotNull(pending);
            assertEquals(1, controller.getCurrentPosition());

            carousel.mReject = true;
            clock.advanceBy(controller.getIntervalMillis());
            carousel.runDelay();
            assertEquals(2, carousel.mRequested);
            assertEquals(1, controller.getCurrentPosition());
            assertNotNull(carousel.mDelay);
            assertTrue(carousel.mDelayMillis > 0L);
            pending.onFinished(ScrollCompletion.Outcome.INTERRUPTED);
            assertEquals(0, controller.getCurrentPosition());

            carousel.mReject = false;
            clock.advanceBy(controller.getIntervalMillis());
            controller.onScheduledRun();
            assertEquals(1, carousel.mRequested);
            assertEquals(1, controller.getCurrentPosition());
        }
        assertFalse(carousel.hasPendingWork());
    }

    private static final class CloseOnProgress
            implements CarouselAutoPlayController.OnAutoPlayProgressListener {
        private final CarouselAutoPlayController mController;

        CloseOnProgress(final CarouselAutoPlayController controller) {
            mController = controller;
        }

        @Override
        public void onAutoPlayProgress(final int position, final float progress) {
            mController.close();
        }
    }

    private static final class RecordingCarousel extends MaskedCarouselView<MaskAwareCards> {
        private Runnable mTick;
        private Runnable mDelay;
        private long mDelayMillis;
        private boolean mReject;
        private int mRequested;
        private ScrollCompletion mCompletion;

        @Override
        public boolean smoothScrollToPosition(
                final int position, final ScrollCompletion completion) {
            mRequested = position;
            if (mReject) return false;
            mCompletion = completion;
            return true;
        }

        RecordingCarousel(final Context context) {
            super(context);
        }

        @Override
        public void postOnAnimation(final Runnable action) {
            mTick = action;
        }

        @Override
        public boolean postDelayed(final Runnable action, final long delayMillis) {
            mDelay = action;
            mDelayMillis = delayMillis;
            return true;
        }

        @Override
        public boolean removeCallbacks(final Runnable action) {
            if (action == mTick) mTick = null;
            if (action == mDelay) mDelay = null;
            return super.removeCallbacks(action);
        }

        boolean hasPendingWork() {
            return mTick != null || mDelay != null;
        }

        void runDelay() {
            final Runnable delay = mDelay;
            assertNotNull(delay);
            mDelay = null;
            delay.run();
        }

        void runTick() {
            final Runnable tick = mTick;
            assertNotNull(tick);
            mTick = null;
            tick.run();
        }
    }

    @Test
    public void autoPlayController_wrapPingPongAndStopModesWithDeterministicClock() {
        final MaskAwareCards adapter = new MaskAwareCards(3);
        final MaskedCarouselView<MaskAwareCards> carousel = mountCarousel(adapter, 300, 100);
        final FakeClock clock = new FakeClock(1_000L);
        final CarouselAutoPlayController controller = new CarouselAutoPlayController(clock);
        controller.setIntervalMillis(4_000L);

        final List<ProgressEvent> progressEvents = new ArrayList<>();
        controller.setOnAutoPlayProgressListener(
                (pos, frac) -> progressEvents.add(new ProgressEvent(pos, frac)));

        controller.attach(carousel);
        assertTrue(controller.isAttached());
        assertTrue(controller.isRunning());
        assertEquals(0, controller.getCurrentPosition());

        // Half-interval emits progress == 0.5f.
        clock.advanceBy(2_000L);
        controller.onScheduledRun();
        assertEquals(0.5f, controller.getProgress(), 0.001f);
        assertFalse(progressEvents.isEmpty());
        final ProgressEvent mid = progressEvents.get(progressEvents.size() - 1);
        assertEquals(0, mid.mPosition);
        assertEquals(0.5f, mid.mFraction, 0.001f);

        // WRAP mode: 0 -> 1 -> 2 -> 0.
        clock.advanceBy(2_000L);
        controller.onScheduledRun();
        assertEquals(1, controller.getCurrentPosition());
        clock.advanceBy(4_000L);
        controller.onScheduledRun();
        assertEquals(2, controller.getCurrentPosition());
        clock.advanceBy(4_000L);
        controller.onScheduledRun();
        assertEquals(0, controller.getCurrentPosition());

        // PING_PONG mode: 0 -> 1 -> 2 -> 1 -> 0 -> 1.
        controller.setLoopMode(CarouselAutoPlayController.LoopMode.PING_PONG);
        assertTrue(controller.advanceNow());
        assertEquals(1, controller.getCurrentPosition());
        assertTrue(controller.advanceNow());
        assertEquals(2, controller.getCurrentPosition());
        assertTrue(controller.advanceNow());
        assertEquals(1, controller.getCurrentPosition());
        assertTrue(controller.advanceNow());
        assertEquals(0, controller.getCurrentPosition());
        assertTrue(controller.advanceNow());
        assertEquals(1, controller.getCurrentPosition());

        // STOP mode: advances to last item (2), then stops cleanly.
        controller.setLoopMode(CarouselAutoPlayController.LoopMode.STOP);
        assertTrue(controller.advanceNow());
        assertEquals(2, controller.getCurrentPosition());
        assertFalse(controller.advanceNow());
        assertEquals(2, controller.getCurrentPosition());
        assertEquals(1f, controller.getProgress(), 0.001f);
        assertFalse(controller.isRunning());

        controller.detach();
        assertFalse(controller.isAttached());
    }

    @Test
    public void autoPlayController_pausesOnTouchResumeDelayReducedMotionAndTalkBack() {
        final MaskAwareCards adapter = new MaskAwareCards(4);
        final MaskedCarouselView<MaskAwareCards> carousel = mountCarousel(adapter, 300, 100);
        final FakeClock clock = new FakeClock(10_000L);
        final CarouselAutoPlayController controller = new CarouselAutoPlayController(clock);
        controller.setIntervalMillis(4_000L);
        controller.setResumeDelayMillis(1_500L);
        controller.attach(carousel);
        assertTrue(controller.isRunning());

        // 1. Touch drag pauses auto-play; settling enforces resumeDelayMillis before resuming.
        controller.onHostScrollStateChanged(carousel, ScrollState.dragging);
        assertFalse(controller.isRunning());
        clock.advanceBy(5_000L);
        controller.onScheduledRun();
        assertEquals(0, controller.getCurrentPosition());

        controller.onHostScrollStateChanged(carousel, ScrollState.idle);
        clock.advanceBy(1_000L);
        controller.onScheduledRun();
        assertFalse("Should still wait during resume delay", controller.isRunning());
        assertEquals(0, controller.getCurrentPosition());

        clock.advanceBy(500L);
        controller.onScheduledRun();
        assertTrue(controller.isRunning());
        clock.advanceBy(4_000L);
        controller.onScheduledRun();
        assertEquals(1, controller.getCurrentPosition());

        // 2. Reduced motion pauses auto-play and resumes without skipping when restored.
        setReducedMotion(true);
        controller.onScheduledRun();
        assertFalse(controller.isRunning());
        clock.advanceBy(10_000L);
        controller.onScheduledRun();
        assertEquals(1, controller.getCurrentPosition());

        setReducedMotion(false);
        controller.onScheduledRun();
        assertTrue(controller.isRunning());
        assertEquals(1, controller.getCurrentPosition());
        clock.advanceBy(4_000L);
        controller.onScheduledRun();
        assertEquals(2, controller.getCurrentPosition());

        // 3. TalkBack touch exploration pauses auto-play.
        setTouchExploration(true);
        controller.onTouchExplorationStateChanged();
        assertFalse(controller.isRunning());
        clock.advanceBy(10_000L);
        controller.onScheduledRun();
        assertEquals(2, controller.getCurrentPosition());

        setTouchExploration(false);
        controller.onTouchExplorationStateChanged();
        assertTrue(controller.isRunning());

        // 4. Manual pause preserves progress and blocks ticks.
        clock.advanceBy(1_000L);
        controller.setPaused(true);
        assertTrue(controller.isPaused());
        assertFalse(controller.isRunning());
        assertEquals(0.25f, controller.getProgress(), 0.01f);
        clock.advanceBy(10_000L);
        controller.onScheduledRun();
        assertEquals(2, controller.getCurrentPosition());

        controller.setPaused(false);
        assertFalse(controller.isPaused());
        assertTrue(controller.isRunning());
        clock.advanceBy(3_000L);
        controller.onScheduledRun();
        assertEquals(3, controller.getCurrentPosition());

        controller.detach();
    }

    @Test
    public void carouselIndicatorView_allFourStylesWrapContent100kDotsCircularAndSegmentedBar() {
        final CarouselIndicatorView indicator = new CarouselIndicatorView(mActivity);
        indicator.setDotDiameterPx(8f);
        indicator.setDotSpacingPx(8f);
        indicator.setPillWidthMultiplier(2.5f);
        indicator.setActiveColor(Color.BLACK);
        indicator.setInactiveColor(Color.LTGRAY);

        // 1. WORM wrap_content sizing & accessibility contentDescription.
        indicator.setStyle(CarouselIndicatorView.Style.WORM);
        indicator.setPageState(5, 1, 0.4f);
        measureWrapContent(indicator);
        assertEquals(72, indicator.getMeasuredWidth());
        assertEquals(8, indicator.getMeasuredHeight());
        assertEquals("Page 2 of 5", indicator.getContentDescription().toString());
        drawToCanvas(indicator);
        assertEquals(5, indicator.lastDrawnDotCountForTest());

        // 2. EXPANDING_PILL wrap_content sizing (4 * 8 + 20 + 4 * 8 = 84).
        indicator.setStyle(CarouselIndicatorView.Style.EXPANDING_PILL);
        measureWrapContent(indicator);
        assertEquals(84, indicator.getMeasuredWidth());
        assertEquals(8, indicator.getMeasuredHeight());
        drawToCanvas(indicator);
        assertEquals(5, indicator.lastDrawnDotCountForTest());

        // 3. SCROLLING_DOTS with 100,000 items renders in strict O(1) draw calls with edge scaling.
        indicator.setStyle(CarouselIndicatorView.Style.SCROLLING_DOTS);
        indicator.setMaxVisibleDots(7);
        indicator.setPageState(100_000, 50_000, 0f);
        measureWrapContent(indicator);
        // 7 dots * 8px + 6 gaps * 8px = 104px regardless of 100,000 items!
        assertEquals(104, indicator.getMeasuredWidth());
        assertEquals(8, indicator.getMeasuredHeight());
        assertEquals("Page 50001 of 100000", indicator.getContentDescription().toString());
        drawToCanvas(indicator);
        assertEquals(7, indicator.lastDrawnDotCountForTest());
        assertTrue(
                "Edge dots should scale down below 0.6",
                indicator.lastDrawnMinDotScaleForTest() < 0.6f);
        assertEquals(1f, indicator.lastDrawnMaxDotScaleForTest(), 0.001f);

        // Mid-transition stays strictly bounded (<= maxVisibleDots + 1).
        indicator.setPageState(100_000, 50_000, 0.5f);
        drawToCanvas(indicator);
        assertTrue(indicator.lastDrawnDotCountForTest() <= 8);

        // Circular wrapping across final-to-first boundary.
        indicator.setCircular(true);
        indicator.setPageState(100_000, 99_999, 0.5f);
        drawToCanvas(indicator);
        assertTrue(indicator.lastDrawnDotCountForTest() <= 8);

        indicator.setStyle(CarouselIndicatorView.Style.WORM);
        indicator.setPageState(5, 4, 0.5f);
        measureWrapContent(indicator);
        drawToCanvas(indicator);
        assertEquals(5, indicator.lastDrawnDotCountForTest());

        // 4. SEGMENTED_BAR synced to CarouselAutoPlayController progress.
        final MaskAwareCards adapter = new MaskAwareCards(4);
        final MaskedCarouselView<MaskAwareCards> carousel = mountCarousel(adapter, 300, 100);
        final FakeClock clock = new FakeClock(5_000L);
        final CarouselAutoPlayController autoPlay = new CarouselAutoPlayController(clock);
        autoPlay.setIntervalMillis(4_000L);

        mRoot.addView(indicator, new FrameLayout.LayoutParams(200, 20));
        indicator.setCircular(false);
        indicator.setStyle(CarouselIndicatorView.Style.SEGMENTED_BAR);
        indicator.attachTo(carousel);
        autoPlay.setOnAutoPlayProgressListener((currentPosition, progressFraction) -> {
            indicator.setPageState(carousel.getCount(), currentPosition, 0f);
            indicator.setSegmentProgress(progressFraction);
        });
        autoPlay.attach(carousel);

        clock.advanceBy(2_000L);
        autoPlay.onScheduledRun();
        assertEquals(0.5f, indicator.getSegmentProgress(), 0.001f);
        indicator.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(8, View.MeasureSpec.AT_MOST));
        indicator.layout(0, 0, indicator.getMeasuredWidth(), indicator.getMeasuredHeight());
        drawToCanvas(indicator);
        assertEquals(4, indicator.lastDrawnDotCountForTest());

        // Attaching to carousel tracks exact fractional scroll offset.
        autoPlay.detach();
        indicator.setStyle(CarouselIndicatorView.Style.WORM);
        carousel.scrollByPixels(126); // Half of HERO step 252.
        assertEquals(4, indicator.getPageCount());
        assertEquals(0, indicator.getCurrentPage());
        assertEquals(0.5f, indicator.getPageOffsetFraction(), 0.02f);

        carousel.scrollByPixels(126);
        assertEquals(1, indicator.getCurrentPage());
        assertEquals("Page 2 of 4", indicator.getContentDescription().toString());

        indicator.detach();
        carousel.scrollByPixels(252);
        assertEquals(1, indicator.getCurrentPage());
    }

    private MaskedCarouselView<MaskAwareCards> mountCarousel(
            final MaskAwareCards adapter, final int width, final int height) {
        return mountCarousel(new MaskedCarouselView<>(mActivity), adapter, width, height);
    }

    private MaskedCarouselView<MaskAwareCards> mountCarousel(
            final MaskedCarouselView<MaskAwareCards> carousel,
            final MaskAwareCards adapter,
            final int width,
            final int height) {
        mRoot.addView(carousel, new FrameLayout.LayoutParams(width, height));
        carousel.setAdapter(adapter);
        shadowOf(Looper.getMainLooper()).idle();
        layoutCarousel(carousel, width, height);
        final Object attachInfo = ReflectionHelpers.getField(carousel, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
        }
        return carousel;
    }

    private static void layoutCarousel(
            final MaskedCarouselView<?> carousel, final int width, final int height) {
        carousel.forceLayout();
        carousel.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        carousel.layout(0, 0, width, height);
    }

    private static View tileFor(final MaskedCarouselView<?> carousel, final int position) {
        final View tile = carousel.sceneLayout().getViewForPosition(position);
        assertNotNull("Expected drawn tile at position " + position, tile);
        return tile;
    }

    private static MaskAwareCard cardFor(final MaskedCarouselView<?> carousel, final int position) {
        final View content = CarouselWindow.contentOf(tileFor(carousel, position));
        assertTrue("Expected MaskAwareCard", content instanceof MaskAwareCard);
        return (MaskAwareCard) content;
    }

    private static void assertSlot(
            final CarouselEngine geometry,
            final int position,
            final long scroll,
            final int expectedStart,
            final int expectedEnd) {
        assertEquals(expectedStart, geometry.start(position, scroll));
        assertEquals(expectedEnd, geometry.end(position, scroll));
    }

    private static void tap(final View target, final float x, final float y) {
        final MotionEvent down = MotionEvent.obtain(1L, 2L, MotionEvent.ACTION_DOWN, x, y, 0);
        final MotionEvent up = MotionEvent.obtain(1L, 20L, MotionEvent.ACTION_UP, x, y, 0);
        try {
            target.dispatchTouchEvent(down);
            target.dispatchTouchEvent(up);
        } finally {
            down.recycle();
            up.recycle();
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
    }

    private static void dragVertical(
            final View target, final float x, final float startY, final float endY) {
        final MotionEvent down = MotionEvent.obtain(1L, 2L, MotionEvent.ACTION_DOWN, x, startY, 0);
        final MotionEvent move = MotionEvent.obtain(1L, 20L, MotionEvent.ACTION_MOVE, x, endY, 0);
        final MotionEvent up = MotionEvent.obtain(1L, 40L, MotionEvent.ACTION_UP, x, endY, 0);
        try {
            target.dispatchTouchEvent(down);
            target.dispatchTouchEvent(move);
            target.dispatchTouchEvent(up);
        } finally {
            down.recycle();
            move.recycle();
            up.recycle();
        }
    }

    private static void measureWrapContent(final CarouselIndicatorView indicator) {
        indicator.measure(
                View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.AT_MOST));
        indicator.layout(0, 0, indicator.getMeasuredWidth(), indicator.getMeasuredHeight());
    }

    private static void drawToCanvas(final CarouselIndicatorView indicator) {
        final int w = Math.max(1, indicator.getWidth());
        final int h = Math.max(1, indicator.getHeight());
        final Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        indicator.draw(canvas);
    }

    private void setReducedMotion(final boolean reduced) {
        Settings.Global.putFloat(
                mActivity.getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE,
                reduced ? 0f : 1f);
        mActivity
                .getContentResolver()
                .notifyChange(
                        Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), null);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void setTouchExploration(final boolean enabled) {
        final AccessibilityManager manager =
                (AccessibilityManager) mActivity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (manager != null) {
            shadowOf(manager).setTouchExplorationEnabled(enabled);
        }
    }

    private static final class FakeClock implements CarouselAutoPlayController.Clock {
        private long mNowMs;

        private FakeClock(final long initialMs) {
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

    private static final class MaskEvent {
        final int mPosition;
        final float mMaskFraction;
        final float mFocalFraction;
        final int mExposedPx;
        final int mFullPx;

        private MaskEvent(
                final int position,
                final float maskFraction,
                final float focalFraction,
                final int exposedPx,
                final int fullPx) {
            mPosition = position;
            mMaskFraction = maskFraction;
            mFocalFraction = focalFraction;
            mExposedPx = exposedPx;
            mFullPx = fullPx;
        }
    }

    private static final class ProgressEvent {
        final int mPosition;
        final float mFraction;

        private ProgressEvent(final int position, final float fraction) {
            mPosition = position;
            mFraction = fraction;
        }
    }

    private static final class MaskAwareCard extends View implements CarouselMaskAware {
        float mMaskFraction;
        float mFocalFraction;
        int mExposedPx;
        int mFullPx;

        private MaskAwareCard(@NonNull final Context context) {
            super(context);
        }

        @Override
        public void onCarouselMaskChanged(
                final float maskFraction,
                final float focalFraction,
                final int exposedExtentPx,
                final int fullExtentPx) {
            mMaskFraction = maskFraction;
            mFocalFraction = focalFraction;
            mExposedPx = exposedExtentPx;
            mFullPx = fullExtentPx;
        }
    }

    private static final class MaskAwareCards extends BaseAdapter {
        private final int mCount;

        private MaskAwareCards(final int count) {
            mCount = count;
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
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final MaskAwareCard card =
                    convertView instanceof MaskAwareCard
                            ? (MaskAwareCard) convertView
                            : new MaskAwareCard(parent.getContext());
            card.setTag(position);
            return card;
        }
    }
}
