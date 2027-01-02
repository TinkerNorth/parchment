// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import mobi.parchment.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.AttributeSetBuilderImpl;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class CarouselHardeningRegressionTest {

    private ActivityController<Activity> mWindow;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mWindow = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mWindow.get();
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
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
    public void incrementalPrependUpdatesCarouselScrollStateAndPreservesAnchor() {
        final MutableCards adapter = new MutableCards(10);
        final MaskedCarouselView<MutableCards> carousel = mountCarousel(adapter, 300, 100, 10);
        final MaskedCarouselLayout layout = (MaskedCarouselLayout) carousel.sceneLayout();
        assertFalse(layout.canShiftDrawnCells());

        final int step = (int) carousel.focalOffsetForPosition(1);
        assertTrue(step > 0);
        carousel.scrollByPixels(2 * step);
        assertEquals(2, carousel.getCurrentFocalPosition());
        assertEquals(2L * step, carousel.getScrollOffsetPixels());
        final long focalId = adapter.getItemId(2);

        adapter.prepend(2);
        layoutExactly(carousel, 300, 100);

        assertEquals(4, carousel.getCurrentFocalPosition());
        assertEquals(4L * step, carousel.getScrollOffsetPixels());
        assertEquals(focalId, adapter.getItemId(carousel.getCurrentFocalPosition()));
    }

    @Test
    public void incrementalAdapterCountChangesReflowCountDependentPresets() {
        // CENTERED_HERO 2 -> 3 items reflows from asymmetric 2-card layout to symmetric previews.
        final MutableCards centeredAdapter = new MutableCards(2);
        final MaskedCarouselView<MutableCards> centered =
                mountCarousel(centeredAdapter, 300, 100, 10);
        centered.setPreset(MaskedCarouselView.Preset.CENTERED_HERO);
        layoutExactly(centered, 300, 100);

        final int twoItemFullWidth = CarouselWindow.contentOf(tileFor(centered, 0)).getWidth();
        assertEquals(242, twoItemFullWidth);

        centeredAdapter.append(1);
        layoutExactly(centered, 300, 100);

        final int threeItemFullWidth = CarouselWindow.contentOf(tileFor(centered, 0)).getWidth();
        assertTrue(
                "3-item CENTERED_HERO should narrow hero for symmetric previews",
                threeItemFullWidth < twoItemFullWidth);
        centered.scrollToPosition(1);
        layoutExactly(centered, 300, 100);
        final View prev = tileFor(centered, 0);
        final View hero = tileFor(centered, 1);
        final View next = tileFor(centered, 2);
        assertEquals(prev.getWidth(), next.getWidth());
        assertTrue(hero.getWidth() > prev.getWidth());

        // HERO 1 -> 2 items on prepend shrinks full width and preserves original item at index 1.
        final MutableCards heroAdapter = new MutableCards(1);
        final MaskedCarouselView<MutableCards> heroCarousel =
                mountCarousel(heroAdapter, 300, 100, 10);
        final long originalId = heroAdapter.getItemId(0);
        assertEquals(300, tileFor(heroCarousel, 0).getWidth());

        heroAdapter.prepend(1);
        layoutExactly(heroCarousel, 300, 100);
        assertEquals(1, heroCarousel.getCurrentFocalPosition());
        assertEquals(originalId, heroAdapter.getItemId(1));
        assertTrue(tileFor(heroCarousel, 1).getWidth() < 300);

        // MULTI_BROWSE shrinking from 5 -> 2 removes overflow and clamps scroll cleanly.
        final MutableCards multiAdapter = new MutableCards(5);
        final MaskedCarouselView<MutableCards> multi = mountCarousel(multiAdapter, 400, 100, 10);
        multi.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
        multi.setPreferredCardWidth(100);
        layoutExactly(multi, 400, 100);
        multi.scrollByPixels(10_000);
        assertTrue(multi.getScrollOffsetPixels() > 0L);

        multiAdapter.removeRange(2, 3);
        layoutExactly(multi, 400, 100);
        assertEquals(0L, multi.getScrollOffsetPixels());
        assertEquals(2, multi.getChildCount());
    }

    @Test
    public void circularMaskedCarouselOverridesIsCircularAndPreservesWrappedVisibleRange() {
        final MutableCards adapter = new MutableCards(5);
        final MaskedCarouselView<MutableCards> carousel = mountCarousel(adapter, 300, 100, 10);
        final LayoutManager<?> layout = carousel.sceneLayout();

        assertFalse(layout.isCircular());

        carousel.setPreset(MaskedCarouselView.Preset.CENTERED_HERO);
        carousel.setCircularScroll(true);
        layoutExactly(carousel, 300, 100);

        assertTrue(layout.isCircular());
        final int[] visibleRange = new int[2];
        assertTrue(layout.resolveVisibleRange(visibleRange));
        assertEquals(4, visibleRange[0]);
        assertEquals(1, visibleRange[1]);

        // Singleton dataset disables circularity even when circularScroll flag is enabled.
        adapter.removeRange(1, 4);
        layoutExactly(carousel, 300, 100);
        assertFalse(layout.isCircular());
    }

    @Test
    public void circularCenteredHeroToggleOffAtZeroPreservesFocalZeroAndSurvivesCountChanges() {
        final MutableCards adapter = new MutableCards(5);
        final MaskedCarouselView<MutableCards> carousel = mountCarousel(adapter, 300, 100, 10);
        carousel.setPreset(MaskedCarouselView.Preset.CENTERED_HERO);
        carousel.setCircularScroll(true);
        layoutExactly(carousel, 300, 100);
        assertEquals(0, carousel.getCurrentFocalPosition());

        // Toggling circular off at item 0 must keep focal item 0 (never teleport to count - 1).
        carousel.setCircularScroll(false);
        layoutExactly(carousel, 300, 100);
        assertEquals(0, carousel.getCurrentFocalPosition());
        assertEquals(0L, carousel.getScrollOffsetPixels());

        // Wrapping backward to item 4 then toggling circular off must preserve focal item 4.
        carousel.setCircularScroll(true);
        layoutExactly(carousel, 300, 100);
        final int step = (int) carousel.focalOffsetForPosition(1);
        carousel.scrollByPixels(-step);
        assertEquals(4, carousel.getCurrentFocalPosition());

        carousel.setCircularScroll(false);
        layoutExactly(carousel, 300, 100);
        assertEquals(4, carousel.getCurrentFocalPosition());

        // Re-enable circular at focal 0 and test remove-last, append, and prepend anchoring.
        carousel.scrollToPosition(0);
        carousel.setCircularScroll(true);
        layoutExactly(carousel, 300, 100);
        assertEquals(0, carousel.getCurrentFocalPosition());
        final long idZero = adapter.getItemId(0);

        adapter.removeRange(4, 1);
        layoutExactly(carousel, 300, 100);
        assertEquals(0, carousel.getCurrentFocalPosition());
        assertEquals(idZero, adapter.getItemId(carousel.getCurrentFocalPosition()));

        adapter.append(1);
        layoutExactly(carousel, 300, 100);
        assertEquals(0, carousel.getCurrentFocalPosition());
        assertEquals(idZero, adapter.getItemId(carousel.getCurrentFocalPosition()));

        adapter.prepend(1);
        layoutExactly(carousel, 300, 100);
        assertEquals(1, carousel.getCurrentFocalPosition());
        assertEquals(idZero, adapter.getItemId(carousel.getCurrentFocalPosition()));
    }

    @Test
    public void smallCountCircularCarouselsNeverMountDuplicateAdapterPositionsMidScroll() {
        // 1. HERO with count = 2.
        assertNoDuplicatePositionsAcrossScroll(
                MaskedCarouselView.Preset.HERO, 2, 300, 180, 10, true);
        // 2. CENTERED_HERO with count = 2 and count = 3.
        assertNoDuplicatePositionsAcrossScroll(
                MaskedCarouselView.Preset.CENTERED_HERO, 2, 300, 180, 10, true);
        assertNoDuplicatePositionsAcrossScroll(
                MaskedCarouselView.Preset.CENTERED_HERO, 3, 300, 180, 10, true);
        // 3. MULTI_BROWSE with count = largeCount + 1 (largeCount = 2 -> count = 3).
        assertNoDuplicatePositionsAcrossScroll(
                MaskedCarouselView.Preset.MULTI_BROWSE, 3, 300, 100, 10, true);
        // 4. UNCONTAINED with count = 2 fitting completely in viewport disables circular wrapping.
        assertNoDuplicatePositionsAcrossScroll(
                MaskedCarouselView.Preset.UNCONTAINED, 2, 400, 150, 10, false);
        // 5. UNCONTAINED with count = 2 and count = 3 overflowing viewport stays circular without
        // duplicates mid-scroll.
        assertNoDuplicatePositionsAcrossScroll(
                MaskedCarouselView.Preset.UNCONTAINED, 2, 400, 250, 10, true);
        assertNoDuplicatePositionsAcrossScroll(
                MaskedCarouselView.Preset.UNCONTAINED, 3, 400, 150, 10, true);
    }

    @Test
    public void tapToFocusRespectsItemEnabledHandlesUnwrappedContentAndSuppressesChoiceMode() {
        final MutableCards adapter = new MutableCards(5);
        adapter.setPositionEnabled(1, false);
        final MaskedCarouselView<MutableCards> carousel = mountCarousel(adapter, 300, 100, 0);
        carousel.setTapToFocusEnabled(true);
        carousel.setMultiSelectEnabled(true);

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

        // 1. Disabled preview item via ListAdapter.isEnabled(1) == false must not focus or click.
        assertFalse(carousel.performItemClick(tileFor(carousel, 1), 1, adapter.getItemId(1)));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertEquals(0, carousel.getCurrentFocalPosition());
        assertFalse(carousel.isItemChecked(1));
        assertTrue(clicked.isEmpty());

        tap(carousel, 275f, 50f);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertEquals(0, carousel.getCurrentFocalPosition());
        assertFalse(carousel.isItemChecked(1));
        assertTrue(clicked.isEmpty());

        // 2. Re-enable adapter item 1, disable content view directly -> must still block focus.
        adapter.setPositionEnabled(1, true);
        final View content1 = CarouselWindow.contentOf(tileFor(carousel, 1));
        content1.setEnabled(false);
        assertFalse(carousel.performItemClick(tileFor(carousel, 1), 1, adapter.getItemId(1)));
        assertFalse(carousel.performItemClick(content1, 1, adapter.getItemId(1)));
        assertEquals(0, carousel.getCurrentFocalPosition());
        content1.setEnabled(true);

        // 3. Enabled preview tap in multi-select mode focuses WITHOUT toggling checked state or
        // firing OnItemClickListener.
        tap(carousel, 275f, 50f);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        assertEquals(1, carousel.getCurrentFocalPosition());
        assertFalse(
                "Tap-to-focus must not toggle CheckedItems on preview tap",
                carousel.isItemChecked(1));
        assertTrue("Tap-to-focus must not fire onItemClick on preview tap", clicked.isEmpty());

        // 4. Tapping the now-focal item 1 toggles CheckedItems and fires OnItemClickListener.
        tap(carousel, 120f, 50f);
        assertTrue(carousel.isItemChecked(1));
        assertEquals(1, clicked.size());
        assertEquals(Integer.valueOf(1), clicked.get(0));
        clicked.clear();

        // 5. Passing unwrapped content view for preview card 2 to performItemClick focuses it.
        final View content2 = CarouselWindow.contentOf(tileFor(carousel, 2));
        assertTrue(carousel.performItemClick(content2, 2, adapter.getItemId(2)));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        assertEquals(2, carousel.getCurrentFocalPosition());
        assertTrue(clicked.isEmpty());
    }

    @Test
    public void autoPlayUnregistersA11yAndReducedMotionObserversOnWindowDetachAndReattaches() {
        final MutableCards adapter = new MutableCards(4);
        final MaskedCarouselView<MutableCards> carousel = mountCarousel(adapter, 300, 100, 0);
        final FakeClock clock = new FakeClock(1_000L);
        final CarouselAutoPlayController controller = new CarouselAutoPlayController(clock);
        controller.attach(carousel);

        assertTrue(controller.isRunning());
        assertTrue(controller.isObservingEnvironmentForTest());

        mRoot.removeView(carousel);
        assertFalse(controller.isRunning());
        assertFalse(controller.isObservingEnvironmentForTest());

        mRoot.addView(carousel, new FrameLayout.LayoutParams(300, 100));
        final Object attachInfo = ReflectionHelpers.getField(carousel, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
        }
        assertTrue(controller.isObservingEnvironmentForTest());
        assertTrue(controller.isRunning());

        controller.detach();
        assertFalse(controller.isObservingEnvironmentForTest());
    }

    @Test
    public void autoPlayFiniteMultiBrowseAndUncontainedRespectReachableStopsWithoutLooping() {
        // Finite MULTI_BROWSE: count = 5, width = 400 (peek=48, spacing=10) -> largeCount = 3,
        // maxFocalIndex = 2 (stops 0, 1, 2).
        final MutableCards multiAdapter = new MutableCards(5);
        final MaskedCarouselView<MutableCards> multi = mountCarousel(multiAdapter, 400, 100, 10);
        multi.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
        multi.setPreferredCardWidth(100);
        layoutExactly(multi, 400, 100);
        assertEquals(3, multi.getAutoPlayStopCount());

        final FakeClock clock = new FakeClock(1_000L);
        final CarouselAutoPlayController controller = new CarouselAutoPlayController(clock);
        controller.setIntervalMillis(2_000L);
        controller.attach(multi);

        // WRAP mode with real animation frames driven to rest: 0 -> 1 -> 2 -> 0.
        controller.setLoopMode(CarouselAutoPlayController.LoopMode.WRAP);
        advanceAndSettle(controller, multi, 400, 100, clock, 2_000L);
        assertEquals(1, controller.getCurrentPosition());
        assertEquals(1, multi.getCurrentFocalPosition());

        advanceAndSettle(controller, multi, 400, 100, clock, 2_000L);
        assertEquals(2, controller.getCurrentPosition());
        assertEquals(2, multi.getCurrentFocalPosition());

        advanceAndSettle(controller, multi, 400, 100, clock, 2_000L);
        assertEquals(0, controller.getCurrentPosition());
        assertEquals(0, multi.getCurrentFocalPosition());

        // PING_PONG mode: 0 -> 1 -> 2 -> 1 -> 0.
        controller.setLoopMode(CarouselAutoPlayController.LoopMode.PING_PONG);
        advanceAndSettle(controller, multi, 400, 100, clock, 2_000L);
        assertEquals(1, controller.getCurrentPosition());
        advanceAndSettle(controller, multi, 400, 100, clock, 2_000L);
        assertEquals(2, controller.getCurrentPosition());
        advanceAndSettle(controller, multi, 400, 100, clock, 2_000L);
        assertEquals(1, controller.getCurrentPosition());
        advanceAndSettle(controller, multi, 400, 100, clock, 2_000L);
        assertEquals(0, controller.getCurrentPosition());

        // STOP mode: stops cleanly at maxFocalIndex (2) and stays stopped across idle callbacks.
        controller.setLoopMode(CarouselAutoPlayController.LoopMode.STOP);
        advanceAndSettle(controller, multi, 400, 100, clock, 2_000L);
        assertEquals(1, controller.getCurrentPosition());
        advanceAndSettle(controller, multi, 400, 100, clock, 2_000L);
        assertEquals(2, controller.getCurrentPosition());
        assertFalse(controller.advanceNow());
        assertFalse(controller.isRunning());
        controller.onHostScrollStateChanged(multi, ScrollState.idle);
        assertFalse(controller.isRunning());

        // Circular MULTI_BROWSE visits all 5 stops.
        multi.setCircularScroll(true);
        layoutExactly(multi, 400, 100);
        assertEquals(5, multi.getAutoPlayStopCount());
        controller.detach();

        // Finite UNCONTAINED: count = 5, maxFocalIndex = 3 -> 4 stops (0, 1, 2, 3).
        final MutableCards uncontainedAdapter = new MutableCards(5);
        final MaskedCarouselView<MutableCards> uncontained =
                mountCarousel(uncontainedAdapter, 1080, 300, 24);
        uncontained.setPreset(MaskedCarouselView.Preset.UNCONTAINED);
        uncontained.setPreferredCardWidth(525);
        layoutExactly(uncontained, 1080, 300);
        assertEquals(4, uncontained.getAutoPlayStopCount());

        final CarouselAutoPlayController uncontainedAutoPlay =
                new CarouselAutoPlayController(clock);
        uncontainedAutoPlay.setLoopMode(CarouselAutoPlayController.LoopMode.WRAP);
        uncontainedAutoPlay.attach(uncontained);
        assertTrue(uncontainedAutoPlay.advanceNow());
        assertEquals(1, uncontainedAutoPlay.getCurrentPosition());
        assertTrue(uncontainedAutoPlay.advanceNow());
        assertEquals(2, uncontainedAutoPlay.getCurrentPosition());
        assertTrue(uncontainedAutoPlay.advanceNow());
        assertEquals(3, uncontainedAutoPlay.getCurrentPosition());
        assertTrue(uncontainedAutoPlay.advanceNow());
        assertEquals(0, uncontainedAutoPlay.getCurrentPosition());
        uncontainedAutoPlay.detach();
    }

    @Test
    public void autoPlayReducedMotionObserverTouchHoldAttachResumeDelayRescheduleAndHiddenClamp() {
        final MutableCards adapter = new MutableCards(4);
        final MaskedCarouselView<MutableCards> carousel = mountCarousel(adapter, 300, 100, 0);
        final FakeClock clock = new FakeClock(10_000L);
        final CarouselAutoPlayController controller = new CarouselAutoPlayController(clock);
        controller.setIntervalMillis(4_000L);
        controller.setResumeDelayMillis(5_000L);
        controller.attach(carousel);
        assertTrue(controller.isRunning());

        // 1. Runtime reduced-motion ContentObserver automatically pauses and resumes without
        // manual onScheduledRun().
        setReducedMotion(true);
        mActivity
                .getContentResolver()
                .notifyChange(
                        Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), null);
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(controller.isRunning());

        setReducedMotion(false);
        mActivity
                .getContentResolver()
                .notifyChange(
                        Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), null);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(controller.isRunning());

        // 2. Reschedule pending resume delay when setResumeDelayMillis() is shortened mid-wait.
        controller.onHostScrollStateChanged(carousel, ScrollState.dragging);
        assertFalse(controller.isRunning());
        controller.onHostScrollStateChanged(carousel, ScrollState.idle);
        clock.advanceBy(500L);
        assertFalse(controller.isRunning());

        controller.setResumeDelayMillis(1_000L);
        assertFalse(controller.isRunning());
        clock.advanceBy(500L);
        controller.onScheduledRun();
        assertTrue(controller.isRunning());

        // Setting resumeDelayMillis <= already-elapsed delay resumes immediately.
        controller.setResumeDelayMillis(5_000L);
        controller.onHostScrollStateChanged(carousel, ScrollState.dragging);
        controller.onHostScrollStateChanged(carousel, ScrollState.idle);
        clock.advanceBy(200L);
        controller.setResumeDelayMillis(100L);
        assertTrue(controller.isRunning());

        // 3. Window focus transitions pause and resume cleanly.
        mWindow.windowFocusChanged(false);
        assertFalse(controller.isRunning());
        mWindow.windowFocusChanged(true);
        assertTrue(controller.isRunning());

        // 4. Hidden dwell clamping: elapsed >= interval while hidden resets dwell instead of
        // jumping immediately on first visible frame. Disable focus pause because Robolectric
        // leaves the window out of touch mode, so GONE -> VISIBLE auto-focuses the sole carousel.
        controller.setPauseOnFocus(false);
        carousel.setVisibility(View.GONE);
        clock.advanceBy(10_000L);
        controller.onScheduledRun();
        assertFalse(controller.isRunning());
        assertEquals(0, controller.getCurrentPosition());

        carousel.setVisibility(View.VISIBLE);
        carousel.getViewTreeObserver().dispatchOnPreDraw();
        assertTrue(controller.isRunning());
        assertEquals(0, controller.getCurrentPosition());
        assertEquals(0f, controller.getProgress(), 0.001f);
        controller.detach();

        // 5. Attaching while host is already dragging starts touch-paused immediately.
        final long downTime = SystemClock.uptimeMillis();
        final MotionEvent down =
                MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 200f, 50f, 0);
        final MotionEvent move =
                MotionEvent.obtain(downTime, downTime + 10L, MotionEvent.ACTION_MOVE, 120f, 50f, 0);
        try {
            carousel.dispatchTouchEvent(down);
            carousel.dispatchTouchEvent(move);
        } finally {
            down.recycle();
            move.recycle();
        }
        assertEquals(ScrollState.dragging, carousel.currentScrollState());

        final CarouselAutoPlayController midDragController = new CarouselAutoPlayController(clock);
        midDragController.attach(carousel);
        assertFalse(
                "Attaching during active drag must initialize touch-paused",
                midDragController.isRunning());
        midDragController.detach();
        final MotionEvent cancel =
                MotionEvent.obtain(
                        downTime, downTime + 20L, MotionEvent.ACTION_CANCEL, 120f, 50f, 0);
        try {
            carousel.dispatchTouchEvent(cancel);
        } finally {
            cancel.recycle();
        }
    }

    @Test
    public void carouselIndicatorViewCircularSmallCountsRtlReverseSyncCircularToggleXmlAndDetach() {
        // 1. Circular SCROLLING_DOTS for pageCount in {2, 3, 4} never collapses dots.
        final CarouselIndicatorView indicator = new CarouselIndicatorView(mActivity);
        indicator.setStyle(CarouselIndicatorView.Style.SCROLLING_DOTS);
        indicator.setCircular(true);
        for (final int pageCount : new int[] {2, 3, 4}) {
            indicator.setPageState(pageCount, 0, 0f);
            measureAndLayoutIndicator(indicator);
            drawToCanvas(indicator);
            assertEquals(
                    "Resting circular dot count for " + pageCount,
                    pageCount,
                    indicator.lastDrawnDotCountForTest());
            assertEquals(1f, indicator.lastDrawnMinDotScaleForTest(), 0.001f);

            indicator.setPageState(pageCount, pageCount - 1, 0.5f);
            drawToCanvas(indicator);
            assertEquals(
                    "Wrapping circular dot count for " + pageCount,
                    pageCount,
                    indicator.lastDrawnDotCountForTest());
            assertEquals(1f, indicator.lastDrawnMinDotScaleForTest(), 0.001f);
        }

        // 2. syncFromHost() updates circular flag and triggers redraw when circular toggles.
        final MutableCards carouselAdapter = new MutableCards(5);
        final MaskedCarouselView<MutableCards> carousel =
                mountCarousel(carouselAdapter, 300, 100, 10);
        final InvalidationCountingIndicator countingIndicator =
                new InvalidationCountingIndicator(mActivity);
        mRoot.addView(countingIndicator, new FrameLayout.LayoutParams(200, 20));
        countingIndicator.attachTo(carousel);
        assertFalse(countingIndicator.isCircular());
        final int invalidationsBefore = countingIndicator.mInvalidationCount;

        carousel.setCircularScroll(true);
        layoutExactly(carousel, 300, 100);
        countingIndicator.syncFromHost();
        assertTrue(countingIndicator.isCircular());
        assertTrue(
                "Toggling circular state must invalidate indicator",
                countingIndicator.mInvalidationCount > invalidationsBefore);

        // 3. Window detach unregisters host listeners and re-attach re-registers + syncs.
        assertTrue(countingIndicator.mHostListenersRegistered);
        mRoot.removeView(countingIndicator);
        assertFalse(countingIndicator.mHostListenersRegistered);
        final int step = (int) carousel.focalOffsetForPosition(1);
        carousel.scrollByPixels(step);
        assertEquals(0, countingIndicator.getCurrentPage());

        mRoot.addView(countingIndicator, new FrameLayout.LayoutParams(200, 20));
        assertTrue(countingIndicator.mHostListenersRegistered);
        assertEquals(1, countingIndicator.getCurrentPage());
        countingIndicator.detach();

        // 4. Horizontal RTL & vertical reverseLayout (+ cellSpacing) ListView syncFromHost().
        final MutableCards listAdapter = new MutableCards(6, 100, 100);
        final AttributeSet horizontalAttrs =
                new ListViewAttributeSetBuilder(mActivity, "horizontal", "0px").build();
        final ListView<MutableCards> rtlList = new ListView<>(mActivity, horizontalAttrs);
        rtlList.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rtlList.setUseLogicalDirection(true);
        rtlList.setAdapter(listAdapter);
        mRoot.addView(rtlList, new FrameLayout.LayoutParams(200, 100));
        shadowOf(Looper.getMainLooper()).idle();
        layoutExactly(rtlList, 200, 100);
        assertTrue(rtlList.sceneLayout().getScrollDirectionManager().reversed());

        final CarouselIndicatorView rtlIndicator = new CarouselIndicatorView(mActivity);
        rtlIndicator.attachTo(rtlList);
        assertEquals(0, rtlIndicator.getCurrentPage());
        assertEquals(0f, rtlIndicator.getPageOffsetFraction(), 0.01f);

        // In logical RTL horizontal ListView, negative scroll reveals higher items to the left.
        assertEquals(-50, rtlList.scrollByPixels(-50));
        assertEquals(0, rtlIndicator.getCurrentPage());
        assertEquals(0.5f, rtlIndicator.getPageOffsetFraction(), 0.02f);
        rtlIndicator.detach();

        final AttributeSet spacedVerticalAttrs =
                new ListViewAttributeSetBuilder(mActivity, "vertical", "20px").build();
        final ListView<MutableCards> reversedList = new ListView<>(mActivity, spacedVerticalAttrs);
        reversedList.setReverseLayout(true);
        reversedList.setAdapter(listAdapter);
        mRoot.addView(reversedList, new FrameLayout.LayoutParams(100, 200));
        shadowOf(Looper.getMainLooper()).idle();
        layoutExactly(reversedList, 100, 200);
        assertTrue(reversedList.sceneLayout().getScrollDirectionManager().reversed());

        final CarouselIndicatorView reverseIndicator = new CarouselIndicatorView(mActivity);
        reverseIndicator.attachTo(reversedList);
        assertEquals(0, reverseIndicator.getCurrentPage());
        assertEquals(0f, reverseIndicator.getPageOffsetFraction(), 0.01f);
        // Item height 100 + cellSpacing 20 = 120px step; scrolling -60 reveals 50% toward item 1.
        assertEquals(-60, reversedList.scrollByPixels(-60));
        assertEquals(0, reverseIndicator.getCurrentPage());
        assertEquals(0.5f, reverseIndicator.getPageOffsetFraction(), 0.02f);
        reverseIndicator.detach();

        // 5. XML inflation parses <declare-styleable name="CarouselIndicatorView"> attributes.
        final View inflated =
                LayoutInflater.from(mActivity)
                        .inflate(
                                mobi.parchment.test.R.layout.carousel_indicator_styled,
                                mRoot,
                                false);
        final CarouselIndicatorView xmlIndicator =
                inflated.findViewById(mobi.parchment.test.R.id.carousel_indicator_styled);
        assertNotNull(xmlIndicator);
        assertEquals(CarouselIndicatorView.Style.SCROLLING_DOTS, xmlIndicator.getStyle());
        assertEquals(0xFF112233, xmlIndicator.getActiveColor());
        assertEquals(0x66445566, xmlIndicator.getInactiveColor());
        assertEquals(10f, xmlIndicator.getDotDiameterPx(), 0.001f);
        assertEquals(6f, xmlIndicator.getDotSpacingPx(), 0.001f);
        assertEquals(3.0f, xmlIndicator.getPillWidthMultiplier(), 0.001f);
        assertEquals(9, xmlIndicator.getMaxVisibleDots());
        assertTrue(xmlIndicator.isCircular());

        // Verify enum attribute resolution across all four styles.
        final String[] styleNames = {"worm", "expandingPill", "scrollingDots", "segmentedBar"};
        final CarouselIndicatorView.Style[] expectedStyles = {
            CarouselIndicatorView.Style.WORM,
            CarouselIndicatorView.Style.EXPANDING_PILL,
            CarouselIndicatorView.Style.SCROLLING_DOTS,
            CarouselIndicatorView.Style.SEGMENTED_BAR
        };
        for (int i = 0; i < styleNames.length; i++) {
            final AttributeSet attrs =
                    new IndicatorAttributeSetBuilder(mActivity, styleNames[i]).build();
            final CarouselIndicatorView parsed = new CarouselIndicatorView(mActivity, attrs);
            assertEquals(expectedStyles[i], parsed.getStyle());
        }
    }

    @Test
    public void carouselPolishCircularScrollBarBoundsMaxFlingItemsAndResolvePixelRange() {
        final MutableCards adapter = new MutableCards(10);
        for (final boolean rtl : new boolean[] {false, true}) {
            final MaskedCarouselView<MutableCards> carousel = mountCarousel(adapter, 300, 100, 10);
            carousel.setLayoutDirection(
                    rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
            carousel.setPreset(MaskedCarouselView.Preset.HERO);
            carousel.setCircularScroll(true);
            layoutExactly(carousel, 300, 100);

            final MaskedCarouselLayout layout = (MaskedCarouselLayout) carousel.sceneLayout();
            final int step = (int) carousel.focalOffsetForPosition(1);
            final int[] testScrolls = {0, step / 2, step * 9 + step / 2, -step, -step * 3};
            for (final int delta : testScrolls) {
                carousel.scrollByPixels(delta);
                final float range = layout.getScrollBarRange();
                final float extent = layout.getScrollBarExtent();
                final float offset = layout.getScrollBarOffset();
                assertTrue("range > 0", range > 0f);
                assertTrue("extent > 0 && extent <= range", extent > 0f && extent <= range);
                assertTrue("offset >= 0", offset >= 0f);
                assertTrue(
                        "offset ("
                                + offset
                                + ") + extent ("
                                + extent
                                + ") <= range ("
                                + range
                                + ")",
                        offset + extent <= range + 0.01f);
            }

            // Enforce getMaxFlingItems() in both focal fling and magnetic snap methods.
            carousel.scrollToPosition(0);
            layoutExactly(carousel, 300, 100);
            carousel.setFocalSnapEnabled(true);
            carousel.setMaxFlingItems(1);
            final LayoutManagerBridge bridge = new LayoutManagerBridge(layout);
            final int bigForwardDisp = rtl ? 5 * step : -5 * step;
            final float bigVelocity = rtl ? 5000f : -5000f;

            final int focalAdj = bridge.getFocalFlingSnapAdjustment(bigForwardDisp, bigVelocity);
            assertEquals(rtl ? step : -step, bigForwardDisp + focalAdj);

            final int magneticAdj =
                    bridge.getMagneticSnapAdjustment(carousel, bigForwardDisp, bigVelocity);
            assertEquals(rtl ? step : -step, bigForwardDisp + magneticAdj);

            // Finite mode maxFlingItems(2) also clamps large fling to 2 stops.
            carousel.setCircularScroll(false);
            layoutExactly(carousel, 300, 100);
            carousel.setMaxFlingItems(2);
            final int finiteFocalAdj =
                    bridge.getFocalFlingSnapAdjustment(bigForwardDisp, bigVelocity);
            assertEquals(rtl ? 2 * step : -2 * step, bigForwardDisp + finiteFocalAdj);
            final int finiteMagneticAdj =
                    bridge.getMagneticSnapAdjustment(carousel, bigForwardDisp, bigVelocity);
            assertEquals(rtl ? 2 * step : -2 * step, bigForwardDisp + finiteMagneticAdj);
        }

        // Circular resolvePixelRange wraps negative and overflow pixel intervals.
        final MaskedCarouselView<MutableCards> circular = mountCarousel(adapter, 300, 100, 10);
        circular.setPreset(MaskedCarouselView.Preset.HERO);
        circular.setCircularScroll(true);
        layoutExactly(circular, 300, 100);
        final MaskedCarouselLayout layout = (MaskedCarouselLayout) circular.sceneLayout();
        final int step = (int) circular.focalOffsetForPosition(1);
        final int[] range = new int[2];

        assertTrue(layout.resolvePixelRange(-step, 0, 300, range));
        assertEquals(9, range[0]);
        assertEquals(9, range[1]);

        final long cycle = 10L * step;
        assertTrue(layout.resolvePixelRange(cycle, cycle + step, 300, range));
        assertEquals(0, range[0]);
        assertEquals(0, range[1]);
    }

    private void assertNoDuplicatePositionsAcrossScroll(
            final MaskedCarouselView.Preset preset,
            final int count,
            final int width,
            final int preferred,
            final int spacing,
            final boolean expectedCircular) {
        final MutableCards adapter = new MutableCards(count);
        final MaskedCarouselView<MutableCards> carousel =
                mountCarousel(adapter, width, 100, spacing);
        carousel.setPreset(preset);
        carousel.setPreferredCardWidth(preferred);
        carousel.setCircularScroll(true);
        layoutExactly(carousel, width, 100);

        assertEquals(
                "Circular active mismatch for " + preset + " count=" + count,
                expectedCircular,
                carousel.sceneLayout().isCircular());

        final int step = Math.max(1, (int) carousel.focalOffsetForPosition(1));
        final int[] deltas = {
            0, step / 4, step / 4, step / 4, step / 4, step / 2, -step, -step / 2, -step / 2
        };
        for (final int delta : deltas) {
            if (delta != 0) {
                carousel.scrollByPixels(delta);
            }
            final Set<Integer> seen = new HashSet<>();
            for (int i = 0; i < carousel.getChildCount(); i++) {
                final int pos = carousel.getPositionForView(carousel.getChildAt(i));
                assertTrue(
                        "Duplicate adapter position "
                                + pos
                                + " for "
                                + preset
                                + " count="
                                + count
                                + " scroll="
                                + carousel.getScrollOffsetPixels(),
                        seen.add(pos));
            }
            assertTrue(seen.size() <= count);
        }
        mRoot.removeView(carousel);
    }

    @Test
    public void advanceBeforeLayoutDoesNotPublishASlideOrRestartItsDwell() {
        final MaskedCarouselView<MutableCards> carousel = new MaskedCarouselView<>(mActivity);
        carousel.setPreset(MaskedCarouselView.Preset.FULL_SCREEN);
        carousel.setAdapter(new MutableCards(3));
        mRoot.addView(carousel, new FrameLayout.LayoutParams(300, 100));
        final FakeClock clock = new FakeClock(1_000L);
        final ProgressLog progress = new ProgressLog();
        try (CarouselAutoPlayController controller = new CarouselAutoPlayController(clock)) {
            controller.setPauseOnFocus(false);
            controller.setOnAutoPlayProgressListener(progress);
            controller.attach(carousel);
            assertTrue(carousel.isAttachedToWindow());
            assertEquals(0, carousel.getChildCount());
            assertFalse(carousel.smoothScrollToPosition(1, null));
            assertFalse(controller.advanceNow());
            assertEquals(0, controller.getCurrentPosition());
            assertTrue(progress.mPositions.isEmpty());

            layoutExactly(carousel, 300, 100);
            assertTrue(controller.advanceNow());
            assertEquals(1, controller.getCurrentPosition());
            assertEquals(List.of(1), progress.mPositions);
            assertEquals(0f, progress.mLastFraction, 0f);
            driveToRest(carousel, 300, 100);
            assertEquals(1, carousel.getCurrentFocalPosition());
        }
    }

    @Test
    public void dragRejectsManualAndTimedAdvancesAndTheNextSeekStillLandsOnSlideOne() {
        final MaskedCarouselView<MutableCards> carousel =
                mountCarousel(new MutableCards(3), 300, 100, 0);
        carousel.setPreset(MaskedCarouselView.Preset.FULL_SCREEN);
        layoutExactly(carousel, 300, 100);
        final FakeClock clock = new FakeClock(1_000L);
        final ProgressLog progress = new ProgressLog();
        final boolean paused = ShadowChoreographer.isPaused();
        try (CarouselAutoPlayController controller = new CarouselAutoPlayController(clock)) {
            ShadowChoreographer.setPaused(true);
            controller.setPauseOnTouch(false);
            controller.setPauseOnFocus(false);
            controller.attach(carousel);
            controller.setOnAutoPlayProgressListener(progress);
            final long down = SystemClock.uptimeMillis();
            dispatchDragEvent(carousel, down, 0, MotionEvent.ACTION_DOWN, 240f);
            dispatchDragEvent(carousel, down, 20, MotionEvent.ACTION_MOVE, 200f);
            assertEquals(ScrollState.dragging, carousel.currentScrollState());
            assertFalse(carousel.smoothScrollToPosition(1, null));
            clock.advanceBy(2_000L);
            assertEquals(0.5f, controller.getProgress(), 0f);
            assertFalse(controller.advanceNow());
            assertEquals(0.5f, controller.getProgress(), 0f);
            clock.advanceBy(2_000L);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40));
            assertTrue(progress.mPositions.isEmpty());
            assertEquals(0, controller.getCurrentPosition());
            assertEquals(ScrollState.dragging, carousel.currentScrollState());

            dispatchDragEvent(carousel, down, 40, MotionEvent.ACTION_CANCEL, 200f);
            driveToRest(carousel, 300, 100);
            assertEquals(0, carousel.getCurrentFocalPosition());
            assertTrue(controller.advanceNow());
            assertEquals(List.of(1), progress.mPositions);
            driveToRest(carousel, 300, 100);
            assertEquals(1, carousel.getCurrentFocalPosition());
        } finally {
            ShadowChoreographer.setPaused(paused);
        }
    }

    @Test
    public void stopRearmsOnAppendWithoutMovingTheFocalItemOrOverridingManualPause() {
        final MutableCards adapter = new MutableCards(3);
        final MaskedCarouselView<MutableCards> carousel = mountCarousel(adapter, 300, 100, 0);
        carousel.setPreset(MaskedCarouselView.Preset.FULL_SCREEN);
        carousel.scrollToPosition(2);
        layoutExactly(carousel, 300, 100);
        final FakeClock clock = new FakeClock(1_000L);
        try (CarouselAutoPlayController controller = new CarouselAutoPlayController(clock)) {
            controller.setLoopMode(CarouselAutoPlayController.LoopMode.STOP);
            controller.setPauseOnFocus(false);
            controller.attach(carousel);
            assertEquals(2, controller.getCurrentPosition());
            assertTrue(controller.isRunning());
            clock.advanceBy(controller.getIntervalMillis());
            controller.onScheduledRun();
            layoutExactly(carousel, 300, 100);
            assertFalse(controller.isRunning());
            assertEquals(1f, controller.getProgress(), 0f);

            adapter.append(1);
            layoutExactly(carousel, 300, 100);
            assertEquals(2, carousel.getCurrentFocalPosition());
            assertEquals(4, carousel.getAutoPlayStopCount());
            assertTrue(controller.isRunning());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
            driveToRest(carousel, 300, 100);
            assertEquals(3, carousel.getCurrentFocalPosition());
            assertEquals(3, controller.getCurrentPosition());
            assertFalse(controller.advanceNow());
            controller.setPaused(true);
            adapter.append(1);
            layoutExactly(carousel, 300, 100);
            assertTrue(controller.isPaused());
            assertFalse(controller.isRunning());
            assertEquals(3, controller.getCurrentPosition());
        }
    }

    @Test
    public void stopRearmsAfterAnAppendWhileDetachedButWaitsForTheHost() {
        final MutableCards adapter = new MutableCards(3);
        final MaskedCarouselView<MutableCards> carousel = mountCarousel(adapter, 300, 100, 0);
        carousel.setPreset(MaskedCarouselView.Preset.FULL_SCREEN);
        carousel.scrollToPosition(2);
        layoutExactly(carousel, 300, 100);
        try (CarouselAutoPlayController controller = new CarouselAutoPlayController()) {
            controller.setLoopMode(CarouselAutoPlayController.LoopMode.STOP);
            controller.setPauseOnFocus(false);
            controller.attach(carousel);
            assertTrue(controller.isRunning());
            assertFalse(controller.advanceNow());
            assertFalse(controller.isRunning());
            mRoot.removeView(carousel);
            assertFalse(carousel.isAttachedToWindow());
            adapter.append(1);
            assertFalse(controller.isRunning());
            mRoot.addView(carousel, new FrameLayout.LayoutParams(300, 100));
            layoutExactly(carousel, 300, 100);
            assertTrue(carousel.isAttachedToWindow());
            assertEquals(2, carousel.getCurrentFocalPosition());
            assertTrue(controller.isRunning());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
            driveToRest(carousel, 300, 100);
            assertEquals(3, carousel.getCurrentFocalPosition());
        }
    }

    private static void dispatchDragEvent(
            final View view, final long down, final int elapsed, final int action, final float x) {
        final MotionEvent event = MotionEvent.obtain(down, down + elapsed, action, x, 50f, 0);
        try {
            assertTrue(view.dispatchTouchEvent(event));
        } finally {
            event.recycle();
        }
    }

    private static final class ProgressLog
            implements CarouselAutoPlayController.OnAutoPlayProgressListener {
        private final List<Integer> mPositions = new ArrayList<>();
        private float mLastFraction = Float.NaN;

        @Override
        public void onAutoPlayProgress(final int position, final float fraction) {
            mPositions.add(position);
            mLastFraction = fraction;
        }
    }

    private MaskedCarouselView<MutableCards> mountCarousel(
            final MutableCards adapter, final int width, final int height, final int spacingPx) {
        final MaskedCarouselView<MutableCards> carousel;
        if (spacingPx == 10) {
            final View inflated =
                    LayoutInflater.from(mActivity)
                            .inflate(mobi.parchment.test.R.layout.masked_carousel, mRoot, false);
            @SuppressWarnings("unchecked")
            final MaskedCarouselView<MutableCards> cast =
                    inflated.findViewById(mobi.parchment.test.R.id.masked_carousel);
            carousel = cast;
        } else if (spacingPx > 0) {
            final AttributeSet attrs =
                    new SpacingAttributeSetBuilder(mActivity, spacingPx + "px").build();
            carousel = new MaskedCarouselView<>(mActivity, attrs);
        } else {
            carousel = new MaskedCarouselView<>(mActivity);
        }
        carousel.setPadding(0, 0, 0, 0);
        mRoot.addView(carousel, new FrameLayout.LayoutParams(width, height));
        carousel.setAdapter(adapter);
        shadowOf(Looper.getMainLooper()).idle();
        layoutExactly(carousel, width, height);
        final Object attachInfo = ReflectionHelpers.getField(carousel, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
        }
        return carousel;
    }

    private static void layoutExactly(final View view, final int width, final int height) {
        view.forceLayout();
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static View tileFor(final MaskedCarouselView<?> carousel, final int position) {
        final View tile = carousel.sceneLayout().getViewForPosition(position);
        assertNotNull("Expected drawn tile at position " + position, tile);
        return tile;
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

    private static void advanceAndSettle(
            final CarouselAutoPlayController controller,
            final MaskedCarouselView<?> carousel,
            final int width,
            final int height,
            final FakeClock clock,
            final long deltaMs) {
        clock.advanceBy(deltaMs);
        controller.onScheduledRun();
        driveToRest(carousel, width, height);
    }

    private static void driveToRest(
            final AbstractAdapterView<?, ?> view, final int width, final int height) {
        long now =
                Math.max(
                        view.mFramePipeline.currentFrameTimeNanos(),
                        ScrollAnimator.defaultNowNanos());
        for (int frame = 0; frame < 400; frame++) {
            if (view.currentScrollState() == ScrollState.idle) {
                break;
            }
            now += 8_333_333L;
            view.mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
        }
        shadowOf(Looper.getMainLooper()).idle();
        layoutExactly(view, width, height);
    }

    private static void measureAndLayoutIndicator(final CarouselIndicatorView indicator) {
        indicator.measure(
                View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.AT_MOST));
        indicator.layout(0, 0, indicator.getMeasuredWidth(), indicator.getMeasuredHeight());
    }

    private static void drawToCanvas(final CarouselIndicatorView indicator) {
        final int w = Math.max(1, indicator.getWidth());
        final int h = Math.max(1, indicator.getHeight());
        final Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        indicator.draw(new Canvas(bitmap));
    }

    private void setReducedMotion(final boolean reduced) {
        Settings.Global.putFloat(
                mActivity.getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE,
                reduced ? 0f : 1f);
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

    private static final class InvalidationCountingIndicator extends CarouselIndicatorView {
        int mInvalidationCount;

        private InvalidationCountingIndicator(final Context context) {
            super(context);
        }

        @Override
        public void invalidate() {
            mInvalidationCount++;
            super.invalidate();
        }
    }

    private static final class IndicatorAttributeSetBuilder extends AttributeSetBuilderImpl {
        private IndicatorAttributeSetBuilder(final Context context, final String styleName) {
            super(new ArscResourceResolver(context));
            addAttribute(R.attr.parchment_indicatorStyle, styleName);
        }
    }

    private static final class SpacingAttributeSetBuilder extends AttributeSetBuilderImpl {
        private SpacingAttributeSetBuilder(final Context context, final String spacingDimen) {
            super(new ArscResourceResolver(context));
            addAttribute(R.attr.parchment_cellSpacing, spacingDimen);
        }
    }

    private static final class ListViewAttributeSetBuilder extends AttributeSetBuilderImpl {
        private ListViewAttributeSetBuilder(
                final Context context, final String orientation, final String spacingDimen) {
            super(new ArscResourceResolver(context));
            addAttribute(R.attr.parchment_orientation, orientation);
            addAttribute(R.attr.parchment_cellSpacing, spacingDimen);
        }
    }

    private static final class MutableCards extends IncrementalAdapter {
        private final List<Long> mIds = new ArrayList<>();
        private final Set<Integer> mDisabledPositions = new HashSet<>();
        private final int mFixedWidth;
        private final int mFixedHeight;
        private long mNextId = 100L;

        private MutableCards(final int count) {
            this(count, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }

        private MutableCards(final int count, final int width, final int height) {
            mFixedWidth = width;
            mFixedHeight = height;
            for (int i = 0; i < count; i++) {
                mIds.add(mNextId++);
            }
        }

        void prepend(final int count) {
            for (int i = 0; i < count; i++) {
                mIds.add(0, mNextId++);
            }
            notifyItemRangeInserted(0, count);
        }

        void append(final int count) {
            final int start = mIds.size();
            for (int i = 0; i < count; i++) {
                mIds.add(mNextId++);
            }
            notifyItemRangeInserted(start, count);
        }

        void removeRange(final int start, final int count) {
            for (int i = 0; i < count; i++) {
                mIds.remove(start);
            }
            notifyItemRangeRemoved(start, count);
        }

        void setPositionEnabled(final int position, final boolean enabled) {
            if (enabled) {
                mDisabledPositions.remove(position);
            } else {
                mDisabledPositions.add(position);
            }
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
        public boolean isEnabled(final int position) {
            return !mDisabledPositions.contains(position);
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setTag(mIds.get(position));
            view.setLayoutParams(new ViewGroup.LayoutParams(mFixedWidth, mFixedHeight));
            return view;
        }
    }
}
