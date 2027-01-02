// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.XmlResourceParser;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.Xml;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDecoration;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDrawBounds;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManager;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManagerAttributes;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.gridview.Group;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowSystemClock;
import org.xmlpull.v1.XmlPullParser;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class NanosecondPhysicsAndArrIntegrationTest {

    private static final int VIEWPORT = 300;
    private static final int CELL_SIZE = 100;
    private static final long FRAME_120HZ_NANOS = 8_333_333L;

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void
            listViewAndGridView_flingSnap_settlesMonotonicallyViaCriticalSpringFasterThanSpline() {
        // 1. ListView vertical center-snap fling.
        final ProbeListView list =
                ProbeListView.create(mActivity, true, true, false, SnapPosition.center);
        list.setAdapter(new FixedRows(30, VIEWPORT, CELL_SIZE));
        mount(list, VIEWPORT, VIEWPORT);

        final RecordingScrollListener listListener = new RecordingScrollListener();
        list.setOnScrollListener(listListener);
        triggerFling(list.mGestureListener, 0f, -1000f);

        final float[] listPeakSpeed = new float[1];
        final int listFrames = drive120HzToRest(list, list.mGestureListener, listPeakSpeed);
        final double listDurationMs = (listFrames * (double) FRAME_120HZ_NANOS) / 1_000_000.0;

        assertThat(list.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(host(list).mFramePipeline.subpixelOffset()).isZero();
        assertThat(list.sceneLayout().snapTo(list)).isZero();
        assertThat(listDurationMs).isLessThanOrEqualTo(420.0).isLessThan(555.0);
        assertThat(listPeakSpeed[0]).isLessThanOrEqualTo(1000.0f + 1e-2f);
        assertMonotonicNegative(listListener.mDisplacements);
        assertThat(sum(listListener.mDisplacements)).isEqualTo(-2 * CELL_SIZE);

        // 2. GridView vertical center-snap fling (2 columns).
        mRoot.removeAllViews();
        final ProbeGridView grid = ProbeGridView.create(mActivity, 2, true, SnapPosition.center);
        grid.setAdapter(new FixedRows(40, VIEWPORT / 2, CELL_SIZE));
        mount(grid, VIEWPORT, VIEWPORT);

        final RecordingScrollListener gridListener = new RecordingScrollListener();
        grid.setOnScrollListener(gridListener);
        triggerFling(grid.mGestureListener, 0f, -1000f);

        final float[] gridPeakSpeed = new float[1];
        final int gridFrames = drive120HzToRest(grid, grid.mGestureListener, gridPeakSpeed);
        final double gridDurationMs = (gridFrames * (double) FRAME_120HZ_NANOS) / 1_000_000.0;

        assertThat(grid.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(host(grid).mFramePipeline.subpixelOffset()).isZero();
        assertThat(grid.sceneLayout().snapTo(grid)).isZero();
        assertThat(gridDurationMs).isLessThanOrEqualTo(420.0).isLessThan(555.0);
        assertThat(gridPeakSpeed[0]).isLessThanOrEqualTo(1000.0f + 1e-2f);
        assertMonotonicNegative(gridListener.mDisplacements);
        assertThat(sum(gridListener.mDisplacements)).isEqualTo(-2 * CELL_SIZE);
    }

    @Test
    public void
            catchAndReFling_chainsSameDirectionWithinWindowAndSkipsOppositeTimeoutCapAndPager() {
        // Standalone baseline fling distance (free-scrolling list so exact fling throw is visible).
        final ProbeListView baseline =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        baseline.setAdapter(new FixedRows(100, VIEWPORT, CELL_SIZE));
        mount(baseline, VIEWPORT, VIEWPORT);
        final RecordingScrollListener baselineListener = new RecordingScrollListener();
        baseline.setOnScrollListener(baselineListener);
        triggerFling(baseline.mGestureListener, 0f, -1500f);
        drive120HzToRest(baseline);
        final int standaloneTravel = Math.abs(sum(baselineListener.mDisplacements));
        assertThat(standaloneTravel).isGreaterThan(CELL_SIZE);

        // Same-direction catch-and-re-fling within ~50 ms (< 350 ms window) chains 0.65x velocity.
        mRoot.removeAllViews();
        final ProbeListView chained =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        chained.setAdapter(new FixedRows(100, VIEWPORT, CELL_SIZE));
        mount(chained, VIEWPORT, VIEWPORT);
        triggerFling(chained.mGestureListener, 0f, -1500f);
        advance120HzFrames(chained, 6);
        final RecordingScrollListener chainedSecondLeg = new RecordingScrollListener();
        chained.setOnScrollListener(chainedSecondLeg);
        triggerFling(chained.mGestureListener, 0f, -1500f);
        drive120HzToRest(chained);
        final int chainedLegTravel = Math.abs(sum(chainedSecondLeg.mDisplacements));
        assertThat(chainedLegTravel).isGreaterThan(standaloneTravel + 100);

        // Opposite-direction re-fling does NOT chain.
        mRoot.removeAllViews();
        final ProbeListView reversed =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        reversed.setAdapter(new FixedRows(100, VIEWPORT, CELL_SIZE));
        mount(reversed, VIEWPORT, VIEWPORT);
        reversed.scrollToPosition(50);
        layoutExact(reversed, VIEWPORT, VIEWPORT);
        triggerFling(reversed.mGestureListener, 0f, -1500f);
        advance120HzFrames(reversed, 6);
        final RecordingScrollListener reverseLeg = new RecordingScrollListener();
        reversed.setOnScrollListener(reverseLeg);
        triggerFling(reversed.mGestureListener, 0f, 1500f);
        drive120HzToRest(reversed);
        final int reverseTravel = Math.abs(sum(reverseLeg.mDisplacements));
        assertThat(reverseTravel).isCloseTo(standaloneTravel, within(15));

        // Re-fling after > 350 ms catch window does NOT chain.
        mRoot.removeAllViews();
        final ProbeListView timedOut =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        timedOut.setAdapter(new FixedRows(100, VIEWPORT, CELL_SIZE));
        mount(timedOut, VIEWPORT, VIEWPORT);
        triggerFling(timedOut.mGestureListener, 0f, -1500f);
        advance120HzFrames(timedOut, 6);
        final MotionEvent downLate = downEvent(150f, 150f);
        final MotionEvent moveLate = moveEvent(150f, 100f);
        try {
            timedOut.mGestureListener.onDown(downLate);
            ShadowSystemClock.advanceBy(Duration.ofMillis(400));
            final RecordingScrollListener timedOutLeg = new RecordingScrollListener();
            timedOut.setOnScrollListener(timedOutLeg);
            timedOut.mGestureListener.onFling(downLate, moveLate, 0f, -1500f);
            timedOut.mGestureListener.onUp();
            drive120HzToRest(timedOut);
            assertThat(Math.abs(sum(timedOutLeg.mDisplacements)))
                    .isCloseTo(standaloneTravel, within(15));
        } finally {
            downLate.recycle();
            moveLate.recycle();
        }

        // Opposing drag between onDown and onFling clears caught momentum.
        mRoot.removeAllViews();
        final ProbeListView opposedDrag =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        opposedDrag.setAdapter(new FixedRows(100, VIEWPORT, CELL_SIZE));
        mount(opposedDrag, VIEWPORT, VIEWPORT);
        opposedDrag.scrollToPosition(30);
        layoutExact(opposedDrag, VIEWPORT, VIEWPORT);
        triggerFling(opposedDrag.mGestureListener, 0f, -1500f);
        advance120HzFrames(opposedDrag, 6);
        final MotionEvent downOpp = downEvent(150f, 150f);
        final MotionEvent moveOpp = moveEvent(150f, 100f);
        try {
            opposedDrag.mGestureListener.onDown(downOpp);
            opposedDrag.mGestureListener.accumulateDrag(0f, -20f);
            final RecordingScrollListener opposedLeg = new RecordingScrollListener();
            opposedDrag.setOnScrollListener(opposedLeg);
            opposedDrag.mGestureListener.onFling(downOpp, moveOpp, 0f, -1500f);
            opposedDrag.mGestureListener.onUp();
            drive120HzToRest(opposedDrag);
            assertThat(Math.abs(sum(opposedLeg.mDisplacements)))
                    .isCloseTo(standaloneTravel, within(15));
        } finally {
            downOpp.recycle();
            moveOpp.recycle();
        }

        // Chained velocity respects ViewConfiguration.getScaledMaximumFlingVelocity().
        final int maxVelocity = ViewConfiguration.get(mActivity).getScaledMaximumFlingVelocity();
        mRoot.removeAllViews();
        final ProbeListView capped =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        capped.setAdapter(new FixedRows(500, VIEWPORT, CELL_SIZE));
        mount(capped, VIEWPORT, VIEWPORT);
        triggerFling(capped.mGestureListener, 0f, -maxVelocity);
        advance120HzFrames(capped, 2);
        triggerFling(capped.mGestureListener, 0f, -maxVelocity);
        assertThat(Math.abs(capped.mGestureListener.currentSignedVelocityPxPerSec()))
                .isLessThanOrEqualTo(maxVelocity + 5f);

        // ViewPager mode does NOT chain momentum across pages.
        mRoot.removeAllViews();
        final ProbeListView pager =
                ProbeListView.create(mActivity, false, true, true, SnapPosition.start);
        pager.setAdapter(new FixedRows(20, VIEWPORT, VIEWPORT));
        mount(pager, VIEWPORT, VIEWPORT);
        triggerFling(pager.mGestureListener, -2000f, 0f);
        advance120HzFrames(pager, 4);
        triggerFling(pager.mGestureListener, -2000f, 0f);
        drive120HzToRest(pager);
        assertThat(pager.getFirstVisiblePosition()).isLessThanOrEqualTo(2);
    }

    @Test
    public void hybridSubpixelRendering_translatesCanvasWithoutMutatingChildrenOrPinnedHeading() {
        // 1. ListView vertical sub-pixel canvas translation and zero child View translation.
        final ProbeListView list =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        list.setAdapter(new FixedRows(30, VIEWPORT, CELL_SIZE));
        mount(list, VIEWPORT, VIEWPORT);

        // Slow fling produces many frames with fractional residuals and 0-int-px sub-pixel steps.
        triggerFling(list.mGestureListener, 0f, -300f);

        int fractionalFrames = 0;
        int zeroIntStepSubpixelInvalidates = 0;
        long now = list.mGestureListener.nowNanos();
        while (list.mGestureListener.getState() != AdapterAnimator.State.notMoving) {
            final int topBefore = list.getChildAt(0).getTop();
            final float subpixelBefore = host(list).mFramePipeline.subpixelOffset();
            list.mInvalidates = 0;
            now += FRAME_120HZ_NANOS;
            host(list).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);

            final float subpixel = host(list).mFramePipeline.subpixelOffset();
            assertThat(subpixel).isBetween(-0.5f, 0.5f);
            if (list.mGestureListener.getState() != AdapterAnimator.State.notMoving) {
                if (Math.abs(subpixel) > 0.02f) {
                    fractionalFrames++;
                    final RecordingCanvas canvas = new RecordingCanvas();
                    list.draw(canvas);
                    assertThat(canvas.mTranslatedDy).contains(subpixel);
                    for (int i = 0; i < list.getChildCount(); i++) {
                        assertThat(list.getChildAt(i).getTranslationX()).isZero();
                        assertThat(list.getChildAt(i).getTranslationY()).isZero();
                    }
                }
                final int topAfter = list.getChildAt(0).getTop();
                if (topAfter == topBefore && Float.compare(subpixel, subpixelBefore) != 0) {
                    assertThat(list.mInvalidates).isPositive();
                    zeroIntStepSubpixelInvalidates++;
                }
            }
        }
        assertThat(fractionalFrames).isGreaterThan(5);
        assertThat(zeroIntStepSubpixelInvalidates).isPositive();
        assertThat(host(list).mFramePipeline.subpixelOffset()).isZero();

        final RecordingCanvas idleCanvas = new RecordingCanvas();
        list.draw(idleCanvas);
        for (final float dy : idleCanvas.mTranslatedDy) {
            assertThat(Math.abs(dy) >= 1f || dy == 0f).isTrue();
        }

        // 2. GridPatternView with pinned sticky heading: body children translate, pinned does NOT.
        mRoot.removeAllViews();
        final ProbeGridPatternView pattern = ProbeGridPatternView.createVertical(mActivity);
        final SectionAdapter sections = new SectionAdapter(4, false);
        final FixedRows section0 = new FixedRows(16, VIEWPORT / 2, 80);
        final FixedRows section1 = new FixedRows(16, VIEWPORT / 2, 80);
        sections.insertSection(0, section0);
        sections.insertSection(1, section1);
        pattern.setAdapter(sections);
        pattern.setSectionLayoutLookup(child -> SectionLayout.grid(2).withPinnedHeader(60));
        mount(pattern, VIEWPORT, VIEWPORT);

        host(pattern).scrollForInput(-40);
        final View pinned = pattern.sceneLayout().getPinnedHeading();
        assertThat(pinned).isNotNull();

        triggerFling(pattern.mGestureListener, 0f, -600f);
        now = pattern.mGestureListener.nowNanos();
        boolean verifiedPinnedIsolation = false;
        for (int frame = 0;
                frame < 60
                        && pattern.mGestureListener.getState() != AdapterAnimator.State.notMoving;
                frame++) {
            now += FRAME_120HZ_NANOS;
            host(pattern).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            final float subpixel = host(pattern).mFramePipeline.subpixelOffset();
            final View activePinned = pattern.sceneLayout().getPinnedHeading();
            if (activePinned != null && Math.abs(subpixel) > 0.05f) {
                pattern.mChildCanvasDy.clear();
                pattern.draw(new RecordingCanvas());
                assertThat(pattern.mChildCanvasDy).containsKey(activePinned);
                assertThat(pattern.mChildCanvasDy.get(activePinned)).isZero();
                int translatedBodyChildren = 0;
                for (int i = 0; i < pattern.getChildCount(); i++) {
                    final View child = pattern.getChildAt(i);
                    assertThat(child.getTranslationY()).isZero();
                    if (child != activePinned && pattern.mChildCanvasDy.containsKey(child)) {
                        assertThat(pattern.mChildCanvasDy.get(child))
                                .isCloseTo(subpixel, within(1e-4f));
                        translatedBodyChildren++;
                    }
                }
                assertThat(translatedBodyChildren).isPositive();
                verifiedPinnedIsolation = true;
                break;
            }
        }
        assertThat(verifiedPinnedIsolation).isTrue();
    }

    @Test
    public void
            parallaxStage_threeToFourRatio_forwardsSubpixelVelocityAndThermalSevereReducedMotion() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .presentation(ParallaxOptions.Presentation.STRIP)
                        .build());

        final ProbeListView background =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        final ProbeListView foreground =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);

        // 3:4 exact ratio: foreground 400 px cells, background 300 px cells.
        background.setAdapter(new FixedRows(20, VIEWPORT, 300));
        foreground.setAdapter(new FixedRows(20, VIEWPORT, 400));

        final RecordingArrTarget bgArr = new RecordingArrTarget();
        final FakeThermalSource thermalSource = new FakeThermalSource();
        final ThermalGovernor governor = new ThermalGovernor(thermalSource);
        host(foreground).mFramePipeline.mTelemetry.installThermalGovernorForTest(governor);
        host(background)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(bgArr));

        stage.addView(background);
        stage.addView(foreground);
        mount(stage, VIEWPORT, VIEWPORT);

        // Drive a foreground fling at 120 Hz: verify 3:4 background sub-pixel + ARR velocity.
        triggerFling(foreground.mGestureListener, 0f, -1200f);
        long now = foreground.mGestureListener.nowNanos();
        int nonZeroBgSubpixelFrames = 0;
        boolean verifiedBgCanvasTranslate = false;
        while (foreground.mGestureListener.getState() != AdapterAnimator.State.notMoving) {
            now += FRAME_120HZ_NANOS;
            host(foreground).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            final float bgSubpixel = host(background).mFramePipeline.subpixelOffset();
            assertThat(bgSubpixel).isBetween(-0.5f, 0.5f);
            if (Math.abs(bgSubpixel) > 0.02f) {
                nonZeroBgSubpixelFrames++;
                if (!verifiedBgCanvasTranslate) {
                    final RecordingCanvas canvas = new RecordingCanvas();
                    background.draw(canvas);
                    assertThat(canvas.mTranslatedDy).contains(bgSubpixel);
                    for (int i = 0; i < background.getChildCount(); i++) {
                        assertThat(background.getChildAt(i).getTranslationY()).isZero();
                    }
                    verifiedBgCanvasTranslate = true;
                }
            }
        }
        assertThat(nonZeroBgSubpixelFrames).isGreaterThan(10);
        assertThat(verifiedBgCanvasTranslate).isTrue();
        assertThat(bgArr.mPeakVelocity).isPositive();
        assertThat(host(background).mFramePipeline.subpixelOffset()).isZero();
        assertThat(bgArr.mLastVelocity).isZero();
        assertThat(Float.isNaN(bgArr.mLastFrameRate)).isTrue();

        // Escalate thermal governor to SEVERE -> parallax degrades to reduced-motion snap cuts.
        thermalSource.mHeadroom = 0.92f;
        thermalSource.mStatus = ThermalGovernor.STATUS_SEVERE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11));
        now = foreground.mGestureListener.nowNanos();
        bgArr.reset();

        triggerFling(foreground.mGestureListener, 0f, -1200f);
        while (foreground.mGestureListener.getState() != AdapterAnimator.State.notMoving) {
            now += FRAME_120HZ_NANOS;
            host(foreground).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            assertThat(host(background).mFramePipeline.subpixelOffset()).isZero();
        }
        assertThat(host(foreground).mFramePipeline.mTelemetry.currentThermalTier())
                .isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(bgArr.mPeakVelocity).isZero();

        // Cool back to NOMINAL -> continuous sub-pixel parallax & background ARR resume.
        thermalSource.mHeadroom = 0.30f;
        thermalSource.mStatus = ThermalGovernor.STATUS_NONE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11));
        now = foreground.mGestureListener.nowNanos();
        bgArr.reset();

        triggerFling(foreground.mGestureListener, 0f, -1200f);
        int resumedBgSubpixelFrames = 0;
        while (foreground.mGestureListener.getState() != AdapterAnimator.State.notMoving) {
            now += FRAME_120HZ_NANOS;
            host(foreground).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            if (Math.abs(host(background).mFramePipeline.subpixelOffset()) > 0.02f) {
                resumedBgSubpixelFrames++;
            }
        }
        assertThat(host(foreground).mFramePipeline.mTelemetry.currentThermalTier())
                .isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(resumedBgSubpixelFrames).isGreaterThan(5);
        assertThat(bgArr.mPeakVelocity).isPositive();
    }

    @Test
    public void arrAndThermalGovernor_upfrontVotesSustainedDragIdleCollapseAndThreeTierPrefetch() {
        final ProbeListView list =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        list.setAdapter(new FixedRows(200, VIEWPORT, CELL_SIZE));

        final RecordingArrTarget arr = new RecordingArrTarget();
        final FakeThermalSource thermal = new FakeThermalSource();
        final ThermalGovernor governor = new ThermalGovernor(thermal);
        host(list)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(arr));
        host(list).mFramePipeline.mTelemetry.installThermalGovernorForTest(governor);
        list.setItemPrefetchCount(2);
        mount(list, VIEWPORT, VIEWPORT);

        // 1. Touch-down emits upfront HIGH frame rate vote.
        arr.reset();
        final MotionEvent down = downEvent(150f, 200f);
        list.dispatchTouchEvent(down);
        down.recycle();
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);

        final MotionEvent cancel =
                MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_CANCEL, 150f, 200f, 0);
        list.dispatchTouchEvent(cancel);
        cancel.recycle();
        // Releasing or cancelling without entering a scroll collapses upfront HIGH back to DEFAULT.
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 2. Programmatic jumps emit upfront HIGH, survive onLayout() through draw(), then idle.
        arr.reset();
        list.setSelection(10);
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        layoutExact(list, VIEWPORT, VIEWPORT);
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        list.draw(new Canvas());
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        arr.reset();
        list.scrollToPosition(20);
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        layoutExact(list, VIEWPORT, VIEWPORT);
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        list.draw(new Canvas());
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        arr.reset();
        list.smoothScrollToPosition(25);
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        drive120HzToRest(list);
        assertThat(arr.mLastVelocity).isZero();
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 3. Sustained > 5s drag continuously reports positive nanosecond velocity votes.
        arr.reset();
        list.scrollToPosition(0);
        layoutExact(list, VIEWPORT, VIEWPORT);
        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        float y = 250f;
        final MotionEvent dragDown = downEvent(150f, y);
        list.dispatchTouchEvent(dragDown);
        dragDown.recycle();
        y -= (slop + 10f);
        final MotionEvent crossSlop = moveEvent(150f, y);
        list.dispatchTouchEvent(crossSlop);
        crossSlop.recycle();

        int votesPastFiveSeconds = 0;
        for (int step = 0; step < 360; step++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(16));
            y -= 8f;
            final MotionEvent move = moveEvent(150f, y);
            list.dispatchTouchEvent(move);
            move.recycle();
            if (step >= 320 && arr.mLastVelocity > 0f) {
                votesPastFiveSeconds++;
            }
        }
        assertThat(votesPastFiveSeconds).isGreaterThan(30);

        // stopScroll collapses immediately to 0f + DEFAULT.
        list.stopScroll();
        assertThat(arr.mLastVelocity).isZero();
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 4. Three-tier thermal prefetch clamping and restoration.
        assertThat(host(list).mPrefetchCoordinator.configuredPrefetchCount()).isEqualTo(2);
        assertThat(host(list).mPrefetchCoordinator.effectivePrefetchCount()).isEqualTo(2);
        assertThat(list.mRecycler.getPrefetchCount()).isEqualTo(2);

        // Escalate to MODERATE -> prefetch clamped to 1, ARR capped at 90 Hz.
        thermal.mHeadroom = 0.78f;
        thermal.mStatus = ThermalGovernor.STATUS_MODERATE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11));
        arr.reset();
        triggerFling(list.mGestureListener, 0f, -1500f);
        advance120HzFrames(list, 3);
        assertThat(host(list).mFramePipeline.mTelemetry.currentThermalTier())
                .isEqualTo(ThermalGovernor.Tier.MODERATE);
        assertThat(host(list).mPrefetchCoordinator.configuredPrefetchCount()).isEqualTo(2);
        assertThat(host(list).mPrefetchCoordinator.effectivePrefetchCount()).isEqualTo(1);
        assertThat(list.mRecycler.getPrefetchCount()).isEqualTo(1);
        assertThat(arr.mLastFrameRate).isEqualTo(ThermalGovernor.MODERATE_MAX_FRAME_RATE_HZ);

        // Escalate to SEVERE -> prefetch suspended (0), ARR capped at 60 Hz.
        thermal.mHeadroom = 0.92f;
        thermal.mStatus = ThermalGovernor.STATUS_SEVERE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11));
        arr.reset();
        triggerFling(list.mGestureListener, 0f, -1500f);
        advance120HzFrames(list, 3);
        assertThat(host(list).mFramePipeline.mTelemetry.currentThermalTier())
                .isEqualTo(ThermalGovernor.Tier.SEVERE);
        assertThat(host(list).mPrefetchCoordinator.configuredPrefetchCount()).isEqualTo(2);
        assertThat(host(list).mPrefetchCoordinator.effectivePrefetchCount()).isZero();
        assertThat(list.mRecycler.getPrefetchCount()).isZero();
        assertThat(arr.mLastFrameRate).isEqualTo(ThermalGovernor.SEVERE_MAX_FRAME_RATE_HZ);

        // Cool back to NOMINAL -> effective prefetch restores to configured 2.
        thermal.mHeadroom = 0.30f;
        thermal.mStatus = ThermalGovernor.STATUS_NONE;
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11));
        triggerFling(list.mGestureListener, 0f, -1500f);
        advance120HzFrames(list, 2);
        assertThat(host(list).mFramePipeline.mTelemetry.currentThermalTier())
                .isEqualTo(ThermalGovernor.Tier.NOMINAL);
        assertThat(host(list).mPrefetchCoordinator.configuredPrefetchCount()).isEqualTo(2);
        assertThat(host(list).mPrefetchCoordinator.effectivePrefetchCount()).isEqualTo(2);
        assertThat(list.mRecycler.getPrefetchCount()).isEqualTo(2);

        // 5. Detach while flinging collapses ARR immediately.
        mRoot.removeView(list);
        assertThat(arr.mLastVelocity).isZero();
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();
    }

    @Test
    public void deferredLayoutVsyncTimestamp_isPreservedAndNeverRewindsScroll() {
        final ProbeListView list =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        list.setAdapter(new FixedRows(40, VIEWPORT, CELL_SIZE));
        mount(list, VIEWPORT, VIEWPORT);

        final RecordingScrollListener listener = new RecordingScrollListener();
        list.setOnScrollListener(listener);
        triggerFling(list.mGestureListener, 0f, -1500f);

        final long startNanos = list.mGestureListener.nowNanos();
        final long pendingPresentation = startNanos + 25_000_000L;
        final long pendingFrameTime = startNanos + 16_000_000L;
        final long pendingDeadline = startNanos + 23_000_000L;

        // Request layout before VSYNC arrives so onAnimationFrame defers to layoutFrame.
        list.requestLayout();
        host(list)
                .mVsyncScheduler
                .dispatchFrameForTest(pendingPresentation, pendingFrameTime, pendingDeadline);
        assertThat(listener.mDisplacements).isEmpty();

        // Subsequent layout consumes the exact deferred VSYNC timestamps.
        layoutExact(list, VIEWPORT, VIEWPORT);
        assertThat(host(list).mFramePipeline.currentFrameTimeNanos()).isEqualTo(pendingFrameTime);
        assertThat(host(list).mFramePipeline.currentDeadlineNanos()).isEqualTo(pendingDeadline);
        final int advancedAfterLayout = sum(listener.mDisplacements);
        assertThat(advancedAfterLayout).isNegative();

        // A retrograde timestamp on the following frame never rewinds scroll offset.
        final long retrogradePresentation = startNanos + 10_000_000L;
        host(list)
                .mVsyncScheduler
                .dispatchFrameForTest(
                        retrogradePresentation, retrogradePresentation, retrogradePresentation);
        assertThat(sum(listener.mDisplacements)).isEqualTo(advancedAfterLayout);
    }

    @Test
    public void circularListWithEffectiveOnScreenSnap_followsNaturalSpline() {
        final ProbeListView circular =
                ProbeListView.createCircular(mActivity, true, true, SnapPosition.center);
        circular.setAdapter(new FixedRows(30, VIEWPORT, CELL_SIZE));
        mount(circular, VIEWPORT, VIEWPORT);

        assertThat(circular.sceneLayout().mSnap.hasReadingLineFlingSnap()).isFalse();

        final RecordingScrollListener listener = new RecordingScrollListener();
        circular.setOnScrollListener(listener);
        triggerFling(circular.mGestureListener, 0f, -1000f);

        final int frames = drive120HzToRest(circular);
        final double durationMs = (frames * (double) FRAME_120HZ_NANOS) / 1_000_000.0;
        // Natural 160 dpi AOSP spline: 555 ms duration (retargeted by onScreen adjustment to -200,
        // NOT shortened onto the reading-line spring/decelerate curve).
        assertThat(durationMs).isGreaterThan(540.0);
        assertThat(sum(listener.mDisplacements)).isEqualTo(-200);
    }

    @Test
    public void detachedRequestAnimationFrame_defersUntilAttachAndCancelsOnDetach() {
        final ProbeListView detached =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        detached.setAdapter(new FixedRows(20, VIEWPORT, CELL_SIZE));

        assertThat(detached.isAttachedToWindow()).isFalse();
        detached.requestAnimationFrame();
        assertThat(host(detached).mVsyncScheduler.isScheduled()).isFalse();

        mRoot.addView(detached, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        assertThat(detached.isAttachedToWindow()).isTrue();
        assertThat(host(detached).mVsyncScheduler.isScheduled()).isTrue();

        mRoot.removeView(detached);
        assertThat(host(detached).mVsyncScheduler.isScheduled()).isFalse();
    }

    @Test
    public void parallaxStage_idleCleanupOnDragReleaseStopScrollAndBoundaryClamp() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .presentation(ParallaxOptions.Presentation.STRIP)
                        .build());

        final ProbeListView background =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        final ProbeListView foreground =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        background.setAdapter(new FixedRows(12, VIEWPORT, 150));
        foreground.setAdapter(new FixedRows(12, VIEWPORT, 200));

        final RecordingArrTarget bgArr = new RecordingArrTarget();
        host(background)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(bgArr));
        stage.addView(background);
        stage.addView(foreground);
        mount(stage, VIEWPORT, VIEWPORT);

        // 1. Drag-release without snap must collapse passive background ARR velocity to 0 + idle.
        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        float y = 260f;
        long eventTime = 0L;
        final MotionEvent down =
                MotionEvent.obtain(0L, eventTime, MotionEvent.ACTION_DOWN, 150f, y, 0);
        foreground.dispatchTouchEvent(down);
        down.recycle();
        eventTime += 16L;
        y -= (slop + 12f);
        final MotionEvent move1 =
                MotionEvent.obtain(0L, eventTime, MotionEvent.ACTION_MOVE, 150f, y, 0);
        foreground.dispatchTouchEvent(move1);
        move1.recycle();
        for (int i = 0; i < 4; i++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(16));
            eventTime += 16L;
            y -= 12f;
            final MotionEvent move =
                    MotionEvent.obtain(0L, eventTime, MotionEvent.ACTION_MOVE, 150f, y, 0);
            foreground.dispatchTouchEvent(move);
            move.recycle();
        }
        assertThat(foreground.getChildAt(0).getTop()).isNegative();
        assertThat(host(foreground).currentScrollState()).isEqualTo(ScrollState.dragging);
        assertThat(bgArr.mLastVelocity).isPositive();

        // Hold finger still before lifting so VelocityTracker does not fire a fling on UP.
        eventTime += 250L;
        final MotionEvent hold =
                MotionEvent.obtain(0L, eventTime, MotionEvent.ACTION_MOVE, 150f, y, 0);
        foreground.dispatchTouchEvent(hold);
        hold.recycle();
        eventTime += 16L;
        final MotionEvent up = MotionEvent.obtain(0L, eventTime, MotionEvent.ACTION_UP, 150f, y, 0);
        foreground.dispatchTouchEvent(up);
        up.recycle();
        assertThat(host(foreground).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(bgArr.mLastVelocity).isZero();
        assertThat(Float.isNaN(bgArr.mLastFrameRate)).isTrue();
        assertThat(host(background).mFramePipeline.subpixelOffset()).isZero();

        // 2. stopScroll() mid-fling immediately zeroes passive background sub-pixel and ARR.
        bgArr.reset();
        triggerFling(foreground.mGestureListener, 0f, -1200f);
        advance120HzFrames(foreground, 4);
        assertThat(host(foreground).currentScrollState()).isEqualTo(ScrollState.settling);
        assertThat(bgArr.mLastVelocity).isPositive();

        foreground.stopScroll();
        assertThat(bgArr.mLastVelocity).isZero();
        assertThat(Float.isNaN(bgArr.mLastFrameRate)).isTrue();
        assertThat(host(background).mFramePipeline.subpixelOffset()).isZero();

        // 3. Fling into end boundary stop clears passive background sub-pixel and ARR.
        foreground.scrollToPosition(11);
        layoutExact(stage, VIEWPORT, VIEWPORT);
        host(foreground).scrollForInput(60);
        bgArr.reset();
        triggerFling(foreground.mGestureListener, 0f, -2000f);
        drive120HzToRest(foreground);
        assertThat(host(foreground).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(bgArr.mLastVelocity).isZero();
        assertThat(Float.isNaN(bgArr.mLastFrameRate)).isTrue();
        assertThat(host(background).mFramePipeline.subpixelOffset()).isZero();
    }

    @Test
    public void parallaxStage_circularSeamWrap_reportsShortVelocityWithoutFullCycleSpike() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .presentation(ParallaxOptions.Presentation.STRIP)
                        .seam(ParallaxOptions.Seam.WRAP)
                        .build());

        final ProbeListView background =
                ProbeListView.createCircular(mActivity, true, false, SnapPosition.onScreen);
        final ProbeListView foreground =
                ProbeListView.createCircular(mActivity, true, false, SnapPosition.onScreen);
        // 4 scenes of 300 px each -> 1200 px full background cycle.
        background.setAdapter(new FixedRows(4, VIEWPORT, 300));
        foreground.setAdapter(new FixedRows(4, VIEWPORT, 300));

        final RecordingArrTarget bgArr = new RecordingArrTarget();
        host(background)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(bgArr));
        stage.addView(background);
        stage.addView(foreground);
        mount(stage, VIEWPORT, VIEWPORT);

        // Start near the wrap seam (scene 3) and fling across scene 3 -> scene 0.
        foreground.scrollToPosition(3);
        layoutExact(stage, VIEWPORT, VIEWPORT);
        bgArr.reset();
        triggerFling(foreground.mGestureListener, 0f, -2000f);

        long now = foreground.mGestureListener.nowNanos();
        boolean sawScene3 = false;
        boolean crossedToScene0 = false;
        for (int frame = 0;
                frame < 80
                        && foreground.mGestureListener.getState()
                                != AdapterAnimator.State.notMoving;
                frame++) {
            now += FRAME_120HZ_NANOS;
            host(foreground).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            final int first = foreground.getFirstVisiblePosition();
            if (first == 3) sawScene3 = true;
            else if (sawScene3 && first == 0) crossedToScene0 = true;
        }
        assertThat(sawScene3).isTrue();
        assertThat(crossedToScene0).isTrue();
        // Full-cycle wrap bug would spike > 100,000 px/s; shortest signed shift stays ~<= 2,500.
        assertThat(bgArr.mPeakVelocity).isPositive().isLessThan(4_000f);
    }

    @Test
    public void arrVotes_zeroDistanceSeekNoLeak_touchDownAndDirectOnTouchEventAndConfigChange() {
        final ProbeListView list =
                ProbeListView.create(mActivity, true, true, false, SnapPosition.start);
        list.setAdapter(new FixedRows(40, VIEWPORT, CELL_SIZE));

        final RecordingArrTarget arr = new RecordingArrTarget();
        host(list)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(arr));
        mount(list, VIEWPORT, VIEWPORT);

        // 1. Zero-distance smoothScrollToPosition(0) and seekStableItem(0) never leak HIGH.
        arr.reset();
        assertThat(list.smoothScrollToPosition(0, null)).isTrue();
        assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();
        assertThat(arr.mLastVelocity).isZero();

        arr.reset();
        assertThat(list.seekStableItemForTest(0L)).isTrue();
        assertThat(host(list).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();
        assertThat(arr.mLastVelocity).isZero();

        // 2. Fling-catch ACTION_DOWN preserves HIGH across an intervening idle onLayout().
        mRoot.removeAllViews();
        final ProbeListView freeList =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        freeList.setAdapter(new FixedRows(40, VIEWPORT, CELL_SIZE));
        final RecordingArrTarget freeArr = new RecordingArrTarget();
        host(freeList)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(freeArr));
        mount(freeList, VIEWPORT, VIEWPORT);

        triggerFling(freeList.mGestureListener, 0f, -1500f);
        advance120HzFrames(freeList, 3);
        freeArr.reset();
        final MotionEvent catchDown = downEvent(150f, 150f);
        freeList.dispatchTouchEvent(catchDown);
        catchDown.recycle();
        assertThat(host(freeList).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(freeArr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);

        layoutExact(freeList, VIEWPORT, VIEWPORT);
        assertThat(freeArr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);

        final MotionEvent catchUp =
                MotionEvent.obtain(0L, 20L, MotionEvent.ACTION_UP, 150f, 150f, 0);
        freeList.dispatchTouchEvent(catchUp);
        catchUp.recycle();
        assertThat(host(freeList).currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat(Float.isNaN(freeArr.mLastFrameRate)).isTrue();

        // 3. Direct onTouchEvent DOWN -> UP / CANCEL collapses to DEFAULT cleanly.
        mRoot.removeAllViews();
        mount(list, VIEWPORT, VIEWPORT);
        list.scrollToPosition(0);
        layoutExact(list, VIEWPORT, VIEWPORT);
        list.draw(new Canvas());
        shadowOf(Looper.getMainLooper()).idle();

        arr.reset();
        final MotionEvent directDown = downEvent(150f, 50f);
        list.onTouchEvent(directDown);
        directDown.recycle();
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        final MotionEvent directUp =
                MotionEvent.obtain(0L, 15L, MotionEvent.ACTION_UP, 150f, 50f, 0);
        list.onTouchEvent(directUp);
        directUp.recycle();
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        arr.reset();
        final MotionEvent directDown2 = downEvent(150f, 50f);
        list.onTouchEvent(directDown2);
        directDown2.recycle();
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        final MotionEvent directCancel =
                MotionEvent.obtain(0L, 15L, MotionEvent.ACTION_CANCEL, 150f, 50f, 0);
        list.onTouchEvent(directCancel);
        directCancel.recycle();
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 4. onConfigurationChanged invalidates display ARR cache; non-finite sub-pixel clamps to
        // +0f.
        final int beforeDisplayChange = arr.mDisplayChangedCount;
        list.onConfigurationChanged(new Configuration());
        assertThat(arr.mDisplayChangedCount).isEqualTo(beforeDisplayChange + 1);

        for (final float bad :
                new float[] {Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NaN, -0.0f}) {
            host(list).mFramePipeline.setSubpixelOffset(bad);
            assertThat(Float.floatToRawIntBits(host(list).mFramePipeline.subpixelOffset()))
                    .isZero();
        }
    }

    @Test
    public void passiveParallax_preservesClipToPaddingAndAdmitsDetachesEdgeCellOnSubpixel() {
        final ParallaxView stage = new ParallaxView(mActivity);
        final ProbeListView background =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        final ProbeListView foreground =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        // Padded viewport height is 300 - 20 - 20 = 260 px, matching cell 0 exactly.
        background.setPadding(0, 20, 0, 20);
        background.setClipToPadding(true);
        background.setAdapter(new FixedRows(10, VIEWPORT, 260));
        foreground.setAdapter(new FixedRows(10, VIEWPORT, 300));
        stage.addView(background);
        stage.addView(foreground);
        mount(stage, VIEWPORT, VIEWPORT);

        // At rest (0f subpixel), only cell 0 is admitted and attached.
        assertThat(background.getChildCount()).isEqualTo(1);

        // Negative sub-pixel (-0.35f) reveals trailing 1 px edge -> cell 1 is bound and attached.
        host(background).placeScene(0, 0, false, false, 0, -0.35f);
        assertThat(background.getChildCount()).isEqualTo(2);

        final RecordingCanvas canvas = new RecordingCanvas();
        background.draw(canvas);
        // Untranslated padding clip rect (0, 20, 300, 280) is applied BEFORE child sub-pixel shift.
        assertThat(canvas.mClipRects).contains(new Rect(0, 20, VIEWPORT, VIEWPORT - 20));
        assertThat(canvas.mFirstClipIndex).isGreaterThanOrEqualTo(0);
        assertThat(canvas.mFirstSubpixelTranslateIndex).isGreaterThan(canvas.mFirstClipIndex);
        assertThat(canvas.mTranslatedDy).contains(-0.35f);

        // Returning to 0f detaches the 1-px edge-admitted cell cleanly.
        host(background).placeScene(0, 0, false, false, 0, 0f);
        assertThat(background.getChildCount()).isEqualTo(1);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void
            sectionDecorations_locksOverlayToSubpixelAndTracksStationaryVsPushedStickyHeading() {
        final ProbeGridPatternView pattern = ProbeGridPatternView.createVertical(mActivity);
        final SectionAdapter sections = new SectionAdapter(4, false);
        sections.insertSection(0, new FixedRows(6, VIEWPORT / 2, 80));
        sections.insertSection(1, new FixedRows(16, VIEWPORT / 2, 80));
        pattern.setAdapter(sections);

        final List<Float> bgTranslateY = new ArrayList<>();
        final List<Float> overlayTranslateY = new ArrayList<>();
        final SectionDecoration recordingDecoration =
                new SectionDecoration() {
                    @Override
                    public void drawBackground(
                            final Canvas canvas, final SectionDrawBounds bounds) {
                        if (canvas instanceof RecordingCanvas) {
                            bgTranslateY.add(((RecordingCanvas) canvas).currentSubpixelDy());
                        }
                    }

                    @Override
                    public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {
                        if (canvas instanceof RecordingCanvas) {
                            overlayTranslateY.add(((RecordingCanvas) canvas).currentSubpixelDy());
                        }
                    }
                };
        pattern.setSectionLayoutLookup(child ->
                SectionLayout.grid(2).withPinnedHeader(60).withDecoration(recordingDecoration));
        mount(pattern, VIEWPORT, VIEWPORT);

        // 1. Stationary pinned heading: pinned at top edge, heading does NOT translate, overlay
        // DOES.
        host(pattern).scrollForInput(-40);
        final View stationaryPinned = pattern.sceneLayout().getPinnedHeading();
        assertThat(stationaryPinned).isNotNull();
        assertThat(pattern.sceneLayout().isPinnedHeadingStationary()).isTrue();

        host(pattern).mFramePipeline.setSubpixelOffset(-0.3f);
        bgTranslateY.clear();
        overlayTranslateY.clear();
        pattern.mChildCanvasDy.clear();
        pattern.draw(new RecordingCanvas());
        assertThat(pattern.mChildCanvasDy.get(stationaryPinned)).isZero();
        assertThat(bgTranslateY).isNotEmpty().allMatch(dy -> Math.abs(dy + 0.3f) < 1e-4f);
        assertThat(overlayTranslateY).isNotEmpty().allMatch(dy -> Math.abs(dy + 0.3f) < 1e-4f);

        // 2. Pushed-offscreen sticky heading: header 0 pushed above padding edge -> translates 1:1.
        host(pattern).mFramePipeline.setSubpixelOffset(0f);
        // Scroll until section 1's header pushes section 0's pinned heading upward.
        boolean foundPushed = false;
        for (int step = 0; step < 80; step++) {
            host(pattern).scrollForInput(-10);
            final View heading = pattern.sceneLayout().getPinnedHeading();
            if (heading != null && !pattern.sceneLayout().isPinnedHeadingStationary()) {
                host(pattern).mFramePipeline.setSubpixelOffset(-0.25f);
                pattern.mChildCanvasDy.clear();
                overlayTranslateY.clear();
                pattern.draw(new RecordingCanvas());
                assertThat(pattern.mChildCanvasDy.get(heading)).isCloseTo(-0.25f, within(1e-4f));
                assertThat(overlayTranslateY)
                        .isNotEmpty()
                        .allMatch(dy -> Math.abs(dy + 0.25f) < 1e-4f);
                foundPushed = true;
                break;
            }
        }
        assertThat(foundPushed).isTrue();
    }

    @Test
    public void maskedCarouselView_optsOutOfSubpixelCanvasTranslation() {
        final MaskedCarouselView<Adapter> carousel = new MaskedCarouselView<>(mActivity);
        carousel.setAdapter(new FixedRows(20, 180, VIEWPORT));
        mount(carousel, VIEWPORT, VIEWPORT);

        assertThat(carousel.sceneLayout().supportsSubpixelCanvasTranslation()).isFalse();
        carousel.smoothScrollToPosition(5);
        long now = ScrollAnimator.defaultNowNanos();
        for (int frame = 0;
                frame < 40 && carousel.currentScrollState() != ScrollState.idle;
                frame++) {
            now += FRAME_120HZ_NANOS;
            host(carousel).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            assertThat(host(carousel).mFramePipeline.subpixelOffset()).isZero();
        }
        assertThat(host(carousel).mFramePipeline.subpixelOffset()).isZero();
    }

    @Test
    public void nestedFlingConsumptionAndPartialEdgeClamp_zeroSubpixelAndArrVelocity() {
        // 1. 100% nested parent preScroll consumption -> 0f subpixel and 0f ARR velocity.
        final ProbeListView nested =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        nested.setAdapter(new FixedRows(40, VIEWPORT, CELL_SIZE));
        final RecordingArrTarget arr = new RecordingArrTarget();
        host(nested)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(arr));
        nested.setNestedScrollingEnabled(true);
        nested.setNestedFlingConnection(
                new NestedFlingConnection() {
                    @Override
                    public boolean start(final int axis) {
                        return true;
                    }

                    @Override
                    public int preScroll(final int distance) {
                        return distance;
                    }

                    @Override
                    public int scroll(final int consumed, final int unconsumed) {
                        return unconsumed;
                    }

                    @Override
                    public void stop() {}
                });
        mount(nested, VIEWPORT, VIEWPORT);

        arr.reset();
        triggerFling(nested.mGestureListener, 0f, -1500f);
        long now = nested.mGestureListener.nowNanos();
        for (int i = 0; i < 5; i++) {
            now += FRAME_120HZ_NANOS;
            host(nested).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            assertThat(host(nested).mFramePipeline.subpixelOffset()).isZero();
            assertThat(arr.mLastVelocity).isZero();
        }

        // 2. Partial edge clamp with deferred fling stop -> 0f subpixel on the clamped frame.
        mRoot.removeAllViews();
        final ProbeListView clamped =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        clamped.setAdapter(new FixedRows(5, VIEWPORT, CELL_SIZE));
        clamped.setNestedScrollingEnabled(true);
        clamped.setNestedFlingConnection(
                new NestedFlingConnection() {
                    @Override
                    public boolean start(final int axis) {
                        return true;
                    }

                    @Override
                    public int preScroll(final int distance) {
                        return 0;
                    }

                    @Override
                    public int scroll(final int consumed, final int unconsumed) {
                        return unconsumed;
                    }

                    @Override
                    public void stop() {}
                });
        mount(clamped, VIEWPORT, VIEWPORT);
        // Total content = 500 px, viewport = 300 px -> max scroll = 200 px; move 195 px so 5 px
        // left.
        host(clamped).scrollForInput(-195);
        triggerFling(clamped.mGestureListener, 0f, -1500f);
        now = clamped.mGestureListener.nowNanos() + FRAME_120HZ_NANOS;
        host(clamped).mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
        assertThat(host(clamped).mFramePipeline.subpixelOffset()).isZero();
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void paddedCellDivider_usesIdenticalClipAtRestAndDuringSubpixelMotion() {
        final RecordingDividerDrawable divider = new RecordingDividerDrawable();
        final ProbeListView list = ProbeListView.createWithDivider(mActivity, divider, 4, 10);
        list.setPadding(12, 24, 12, 24);
        list.setClipToPadding(true);
        list.setAdapter(new FixedRows(10, VIEWPORT - 24, CELL_SIZE));
        mount(list, VIEWPORT, VIEWPORT);

        // Scroll -115 px so the gap between cell 0 ([-91, 9]) and cell 1 ([19, 119]) places its
        // divider at y=[12, 16], strictly inside the top padding region [0, 24).
        host(list).scrollForInput(-115);

        divider.reset();
        host(list).mFramePipeline.setSubpixelOffset(0f);
        list.draw(new RecordingCanvas());
        final List<Rect> restBounds = new ArrayList<>(divider.mDrawnBounds);
        final List<Rect> restClips = new ArrayList<>(divider.mClipBounds);
        assertThat(restBounds).isNotEmpty();
        assertThat(restBounds).anyMatch(r -> r.top < 24 && r.bottom <= 24);
        assertThat(restClips).allMatch(c -> c.top == 0 && c.bottom == VIEWPORT);

        divider.reset();
        host(list).mFramePipeline.setSubpixelOffset(-0.35f);
        list.draw(new RecordingCanvas());
        // Exact same divider segments (including inside padding) drawn with identical unclipped
        // padding contract, shifted purely by dy = -0.35f.
        assertThat(divider.mDrawnBounds).isEqualTo(restBounds);
        assertThat(divider.mDrawnDy).isNotEmpty().allMatch(dy -> Math.abs(dy + 0.35f) < 1e-4f);
        assertThat(divider.mClipBounds).allMatch(c -> c.top <= 1 && c.bottom >= VIEWPORT);
    }

    @Test
    public void programmaticJumpArrVote_ignoresHiddenViewsAndClearsOnVisibilityLoss() {
        final ProbeListView list =
                ProbeListView.create(mActivity, true, false, false, SnapPosition.onScreen);
        list.setAdapter(new FixedRows(40, VIEWPORT, CELL_SIZE));
        final RecordingArrTarget arr = new RecordingArrTarget();
        host(list)
                .mFramePipeline
                .mTelemetry
                .installFrameRateControllerForTest(new FrameRateController(arr));
        mount(list, VIEWPORT, VIEWPORT);

        // 1. INVISIBLE view: scrollToPosition and setSelection must NOT emit HIGH.
        list.setVisibility(View.INVISIBLE);
        arr.reset();
        list.scrollToPosition(10);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();
        list.setSelection(12);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 2. GONE view: scrollToPosition and setSelection must NOT emit HIGH.
        list.setVisibility(View.GONE);
        arr.reset();
        list.scrollToPosition(15);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();
        list.setSelection(16);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 3. VISIBLE view inside an INVISIBLE ancestor (!isShown()): must NOT emit HIGH.
        list.setVisibility(View.VISIBLE);
        mRoot.setVisibility(View.INVISIBLE);
        arr.reset();
        list.scrollToPosition(18);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 4. VISIBLE -> INVISIBLE transition before dispatchDraw() clears armed HIGH vote.
        mRoot.setVisibility(View.VISIBLE);
        arr.reset();
        list.scrollToPosition(20);
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        list.setVisibility(View.INVISIBLE);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();

        // 5. Ancestor VISIBLE -> GONE transition before dispatchDraw() clears armed HIGH vote.
        list.setVisibility(View.VISIBLE);
        arr.reset();
        list.setSelection(22);
        assertThat(arr.mLastFrameRate).isEqualTo(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        mRoot.setVisibility(View.GONE);
        assertThat(Float.isNaN(arr.mLastFrameRate)).isTrue();
        mRoot.setVisibility(View.VISIBLE);
    }

    private static AbstractAdapterView<?, ?> host(final AbstractAdapterView<?, ?> view) {
        return view;
    }

    private void mount(final View view, final int width, final int height) {
        mRoot.addView(view, new FrameLayout.LayoutParams(width, height));
        layoutExact(view, width, height);
    }

    private static void layoutExact(final View view, final int width, final int height) {
        final int wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int hSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        view.measure(wSpec, hSpec);
        view.layout(0, 0, width, height);
    }

    private static void triggerFling(
            final ChildTouchGestureListener listener, final float vx, final float vy) {
        final MotionEvent down = downEvent(150f, 150f);
        final MotionEvent move = moveEvent(150f, 100f);
        try {
            listener.onDown(down);
            listener.onFling(down, move, vx, vy);
            listener.onUp();
        } finally {
            down.recycle();
            move.recycle();
        }
    }

    private static int drive120HzToRest(final AbstractAdapterView<?, ?> view) {
        return drive120HzToRest(view, null, null);
    }

    private static int drive120HzToRest(
            final AbstractAdapterView<?, ?> view,
            final ChildTouchGestureListener gesture,
            final float[] peakSpeedOut) {
        long now =
                Math.max(
                        view.mFramePipeline.currentFrameTimeNanos(),
                        ScrollAnimator.defaultNowNanos());
        if (gesture != null && peakSpeedOut != null) {
            peakSpeedOut[0] =
                    Math.max(peakSpeedOut[0], Math.abs(gesture.currentSignedVelocityPxPerSec()));
        }
        int frames = 0;
        while (view.currentScrollState() != ScrollState.idle && frames < 300) {
            now += FRAME_120HZ_NANOS;
            view.mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            if (gesture != null && peakSpeedOut != null) {
                peakSpeedOut[0] =
                        Math.max(
                                peakSpeedOut[0], Math.abs(gesture.currentSignedVelocityPxPerSec()));
            }
            frames++;
        }
        return frames;
    }

    private static void advance120HzFrames(final AbstractAdapterView<?, ?> view, final int count) {
        long now =
                Math.max(
                        view.mFramePipeline.currentFrameTimeNanos(),
                        ScrollAnimator.defaultNowNanos());
        for (int i = 0; i < count; i++) {
            now += FRAME_120HZ_NANOS;
            view.mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
        }
        ShadowSystemClock.advanceBy(Duration.ofNanos(count * FRAME_120HZ_NANOS));
    }

    private static void assertMonotonicNegative(final List<Integer> displacements) {
        assertThat(displacements).isNotEmpty();
        for (final int d : displacements) {
            assertThat(d).isNegative();
        }
    }

    private static int sum(final List<Integer> values) {
        int total = 0;
        for (final int v : values) {
            total += v;
        }
        return total;
    }

    private static MotionEvent downEvent(final float x, final float y) {
        return MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, x, y, 0);
    }

    private static MotionEvent moveEvent(final float x, final float y) {
        return MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_MOVE, x, y, 0);
    }

    private static final class RecordingScrollListener implements OnScrollListener {
        private final List<Integer> mDisplacements = new ArrayList<>();

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            if (displacement != 0) {
                mDisplacements.add(displacement);
            }
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {}
    }

    private static final class RecordingCanvas extends Canvas {
        private final List<Float> mTranslatedDy = new ArrayList<>();
        private final List<Rect> mClipRects = new ArrayList<>();
        private final List<Float> mSubpixelDyStack = new ArrayList<>();
        private int mEventSequence;
        private int mFirstClipIndex = -1;
        private int mFirstSubpixelTranslateIndex = -1;
        private float mCurrentSubpixelDy;

        RecordingCanvas() {
            super(Bitmap.createBitmap(VIEWPORT, VIEWPORT, Bitmap.Config.ARGB_8888));
        }

        @Override
        public int save() {
            mSubpixelDyStack.add(mCurrentSubpixelDy);
            return super.save();
        }

        @Override
        public void restore() {
            if (!mSubpixelDyStack.isEmpty()) {
                mCurrentSubpixelDy = mSubpixelDyStack.remove(mSubpixelDyStack.size() - 1);
            }
            super.restore();
        }

        @Override
        public void restoreToCount(final int saveCount) {
            while (mSubpixelDyStack.size() >= saveCount && !mSubpixelDyStack.isEmpty()) {
                mCurrentSubpixelDy = mSubpixelDyStack.remove(mSubpixelDyStack.size() - 1);
            }
            super.restoreToCount(saveCount);
        }

        @Override
        public boolean clipRect(final int left, final int top, final int right, final int bottom) {
            if (mFirstClipIndex < 0) {
                mFirstClipIndex = mEventSequence;
            }
            mEventSequence++;
            mClipRects.add(new Rect(left, top, right, bottom));
            return super.clipRect(left, top, right, bottom);
        }

        @Override
        public void translate(final float dx, final float dy) {
            if (dy != 0f && Math.abs(dy) <= 0.5f) {
                if (mFirstSubpixelTranslateIndex < 0) {
                    mFirstSubpixelTranslateIndex = mEventSequence;
                }
                mCurrentSubpixelDy += dy;
            }
            mEventSequence++;
            mTranslatedDy.add(dy);
            super.translate(dx, dy);
        }

        float currentSubpixelDy() {
            return mCurrentSubpixelDy;
        }
    }

    private static final class RecordingArrTarget implements FrameRateController.ArrTarget {
        private float mLastVelocity;
        private float mPeakVelocity;
        private float mLastFrameRate = FrameRateController.FRAME_RATE_CATEGORY_DEFAULT;
        private int mDisplayChangedCount;

        void reset() {
            mLastVelocity = 0f;
            mPeakVelocity = 0f;
            mLastFrameRate = FrameRateController.FRAME_RATE_CATEGORY_DEFAULT;
        }

        @Override
        public void setFrameContentVelocity(final float pixelsPerSecond) {
            mLastVelocity = pixelsPerSecond;
            mPeakVelocity = Math.max(mPeakVelocity, pixelsPerSecond);
        }

        @Override
        public void setRequestedFrameRate(final float frameRate) {
            mLastFrameRate = frameRate;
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
        public void onDisplayChanged() {
            mDisplayChangedCount++;
        }
    }

    private static final class FakeThermalSource implements ThermalGovernor.ThermalSignalSource {
        private float mHeadroom = 0.25f;
        private int mStatus = ThermalGovernor.STATUS_NONE;

        @Override
        public float getThermalHeadroom(final int forecastSeconds) {
            return mHeadroom;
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

    private static final class FixedRows extends BaseAdapter implements FixedItemExtentProvider {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        private FixedRows(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup parent, final boolean isVertical) {
            return isVertical ? mHeight : mWidth;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            if (convert != null) {
                return convert;
            }
            final View row = new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return row;
        }
    }

    private static final class RecordingDividerDrawable extends ColorDrawable {
        private final List<Rect> mDrawnBounds = new ArrayList<>();
        private final List<Rect> mClipBounds = new ArrayList<>();
        private final List<Float> mDrawnDy = new ArrayList<>();

        void reset() {
            mDrawnBounds.clear();
            mClipBounds.clear();
            mDrawnDy.clear();
        }

        @Override
        public void draw(final Canvas canvas) {
            mDrawnBounds.add(new Rect(getBounds()));
            final Rect clip = new Rect();
            canvas.getClipBounds(clip);
            mClipBounds.add(clip);
            if (canvas instanceof RecordingCanvas) {
                mDrawnDy.add(((RecordingCanvas) canvas).currentSubpixelDy());
            }
        }
    }

    private static final class ProbeListView extends ListView<Adapter> {
        private static boolean sVertical;
        private static boolean sCircular;
        private static boolean sSnapToPosition;
        private static boolean sViewPager;
        private static SnapPosition sSnapPosition = SnapPosition.onScreen;
        private static Drawable sDivider;
        private static int sDividerSize;
        private static int sCellSpacing;

        private ChildTouchGestureListener mGestureListener;
        private AdapterViewManager mRecycler;
        private int mInvalidates;

        static ProbeListView create(
                final Context context,
                final boolean vertical,
                final boolean snapToPosition,
                final boolean viewPager,
                final SnapPosition snapPosition) {
            sVertical = vertical;
            sCircular = false;
            sSnapToPosition = snapToPosition;
            sViewPager = viewPager;
            sSnapPosition = snapPosition;
            sDivider = null;
            sDividerSize = 0;
            sCellSpacing = 0;
            return new ProbeListView(context);
        }

        static ProbeListView createCircular(
                final Context context,
                final boolean vertical,
                final boolean snapToPosition,
                final SnapPosition snapPosition) {
            sVertical = vertical;
            sCircular = true;
            sSnapToPosition = snapToPosition;
            sViewPager = false;
            sSnapPosition = snapPosition;
            sDivider = null;
            sDividerSize = 0;
            sCellSpacing = 0;
            return new ProbeListView(context);
        }

        static ProbeListView createWithDivider(
                final Context context,
                final Drawable divider,
                final int dividerSize,
                final int cellSpacing) {
            sVertical = true;
            sCircular = false;
            sSnapToPosition = false;
            sViewPager = false;
            sSnapPosition = SnapPosition.onScreen;
            sDivider = divider;
            sDividerSize = dividerSize;
            sCellSpacing = cellSpacing;
            return new ProbeListView(context);
        }

        private ProbeListView(final Context context) {
            super(context);
        }

        boolean seekStableItemForTest(final long itemId) {
            return seekStableItem(itemId, null, null);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            mRecycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            sCircular,
                            sSnapToPosition,
                            sViewPager,
                            sCellSpacing,
                            sSnapPosition,
                            false,
                            0,
                            false,
                            false,
                            sVertical);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, mRecycler, layoutAttributes);
            final AdapterViewInitializer<View> init =
                    createAdapterViewInitializer(
                            context,
                            sViewPager,
                            mRecycler,
                            layout,
                            sVertical,
                            sDivider,
                            sDividerSize);
            mGestureListener = init.getChildTouchListener();
            return init;
        }

        @Override
        public void invalidate() {
            mInvalidates++;
            super.invalidate();
        }
    }

    private static final class ProbeGridView extends GridView<Adapter> {
        private static int sColumns = 2;
        private static boolean sSnapToPosition = true;
        private static SnapPosition sSnapPosition = SnapPosition.center;

        private ChildTouchGestureListener mGestureListener;

        static ProbeGridView create(
                final Context context,
                final int columns,
                final boolean snapToPosition,
                final SnapPosition snapPosition) {
            sColumns = columns;
            sSnapToPosition = snapToPosition;
            sSnapPosition = snapPosition;
            return new ProbeGridView(context);
        }

        private ProbeGridView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<Group> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final GridLayoutManagerAttributes layoutAttributes =
                    new GridLayoutManagerAttributes(
                            sColumns,
                            false,
                            sSnapToPosition,
                            false,
                            0,
                            sSnapPosition,
                            false,
                            0,
                            false,
                            false,
                            true,
                            false,
                            false,
                            false,
                            false);
            final GridLayoutManager layout =
                    new GridLayoutManager(this, this, recycler, layoutAttributes);
            final AdapterViewInitializer<Group> init =
                    createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
            mGestureListener = init.getChildTouchListener();
            return init;
        }
    }

    private static final class ProbeGridPatternView extends GridPatternView<Adapter> {
        private ChildTouchGestureListener mGestureListener;
        private final Map<View, Float> mChildCanvasDy = new IdentityHashMap<>();

        static ProbeGridPatternView createVertical(final Context context) {
            try (XmlResourceParser parser =
                    context.getResources()
                            .getLayout(mobi.parchment.test.R.layout.sticky_pattern_vertical)) {
                int event = parser.getEventType();
                while (event != XmlPullParser.START_TAG && event != XmlPullParser.END_DOCUMENT) {
                    event = parser.next();
                }
                return new ProbeGridPatternView(context, Xml.asAttributeSet(parser));
            } catch (final Exception failure) {
                throw new AssertionError("Failed to parse vertical pattern attributes", failure);
            }
        }

        private ProbeGridPatternView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        @Override
        protected AdapterViewInitializer<GridPatternGroup> createAdapterViewInitializer(
                final Context context,
                final boolean isViewPager,
                final AdapterViewManager adapterViewManager,
                final LayoutManager<GridPatternGroup> layoutManager,
                final boolean isVerticalScroll,
                final Drawable divider,
                final int dividerSize) {
            final AdapterViewInitializer<GridPatternGroup> init =
                    super.createAdapterViewInitializer(
                            context,
                            isViewPager,
                            adapterViewManager,
                            layoutManager,
                            isVerticalScroll,
                            divider,
                            dividerSize);
            mGestureListener = init.getChildTouchListener();
            return init;
        }

        @Override
        protected boolean drawChild(final Canvas canvas, final View child, final long drawingTime) {
            if (canvas instanceof RecordingCanvas) {
                final RecordingCanvas recording = (RecordingCanvas) canvas;
                final int start = recording.mTranslatedDy.size();
                final boolean more = super.drawChild(canvas, child, drawingTime);
                float subpixelDy = 0f;
                for (int i = start; i < recording.mTranslatedDy.size(); i++) {
                    final float dy = recording.mTranslatedDy.get(i);
                    if (dy != 0f && Math.abs(dy) <= 0.5f) {
                        subpixelDy = dy;
                        break;
                    }
                }
                mChildCanvasDy.put(child, subpixelDy);
                return more;
            }
            return super.drawChild(canvas, child, drawingTime);
        }
    }
}
