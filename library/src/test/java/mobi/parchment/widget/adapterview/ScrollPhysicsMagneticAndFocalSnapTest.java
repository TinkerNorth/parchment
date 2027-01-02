// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.engine.CarouselEngine;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.assertj.core.api.ThrowableAssert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class ScrollPhysicsMagneticAndFocalSnapTest {

    private static final long NANOS_60_HZ = 16_666_667L;
    private static final long NANOS_120_HZ = 8_333_333L;
    private static final long LONG_PAUSE_NANOS = 2_000_000_000L;
    private static final int ITEM_EXTENT = 100;
    private static final int VIEWPORT_WIDTH = 400;
    private static final int VIEWPORT_HEIGHT = 400;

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
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void boundedFrictionAndSettlingControlsRejectInvalidValuesAndClampExtremes() {
        final Context context = ApplicationProvider.getApplicationContext();
        final ListView<FixedItemAdapter> list = new ListView<>(context);

        assertThat(list.getMaxSnapDurationMillis())
                .isEqualTo(ScrollAnimator.DEFAULT_MAX_SNAP_DURATION_MS);
        assertThat(list.getFlingFriction())
                .isBetween(ScrollAnimator.MIN_FLING_FRICTION, ScrollAnimator.MAX_FLING_FRICTION);

        for (final float invalid :
                new float[] {
                    0f, -0.015f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY
                }) {
            assertThatThrownBy(new SetFrictionCall(list, invalid))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        list.setFlingFriction(1e-7f);
        assertThat(list.getFlingFriction()).isEqualTo(ScrollAnimator.MIN_FLING_FRICTION);
        list.setFlingFriction(50f);
        assertThat(list.getFlingFriction()).isEqualTo(ScrollAnimator.MAX_FLING_FRICTION);
        list.setFlingFriction(0.05f);
        assertThat(list.getFlingFriction()).isEqualTo(0.05f);

        for (final int invalidDuration :
                new int[] {
                    -10,
                    0,
                    ScrollAnimator.MIN_SETTLE_DURATION_MS - 1,
                    ScrollAnimator.MAX_SETTLE_DURATION_MS + 1
                }) {
            assertThatThrownBy(new SetMaxSnapDurationCall(list, invalidDuration))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        list.setMaxSnapDurationMillis(ScrollAnimator.MIN_SETTLE_DURATION_MS);
        assertThat(list.getMaxSnapDurationMillis())
                .isEqualTo(ScrollAnimator.MIN_SETTLE_DURATION_MS);
        list.setMaxSnapDurationMillis(ScrollAnimator.MAX_SETTLE_DURATION_MS);
        assertThat(list.getMaxSnapDurationMillis())
                .isEqualTo(ScrollAnimator.MAX_SETTLE_DURATION_MS);

        final FakeClock clock = new FakeClock(1_000_000L);
        final ScrollAnimator animator = new ScrollAnimator(context, true, clock);
        animator.setMaxSnapDurationMillis(180);
        animator.snapTo(600);
        assertThat(animator.getDuration()).isEqualTo(180);
    }

    @Test
    public void deterministicFlingClockParityAcross60Hz120HzDroppedFramesAndLongPause() {
        final Context context = ApplicationProvider.getApplicationContext();
        final float launchVelocity = -3600f;

        final FlingTrace trace60 = runUniformFling(context, launchVelocity, NANOS_60_HZ);
        final FlingTrace trace120 = runUniformFling(context, launchVelocity, NANOS_120_HZ);
        final FlingTrace traceDropped =
                runStepSequenceFling(
                        context,
                        launchVelocity,
                        new long[] {
                            NANOS_60_HZ,
                            NANOS_60_HZ * 3L,
                            NANOS_120_HZ,
                            NANOS_60_HZ * 4L,
                            NANOS_60_HZ
                        });
        final FlingTrace traceLongPause =
                runStepSequenceFling(
                        context, launchVelocity, new long[] {NANOS_60_HZ, LONG_PAUSE_NANOS});

        assertThat(trace60.mTarget).isNegative();
        assertThat(trace120.mTarget).isEqualTo(trace60.mTarget);
        assertThat(traceDropped.mTarget).isEqualTo(trace60.mTarget);
        assertThat(traceLongPause.mTarget).isEqualTo(trace60.mTarget);

        assertThat(trace60.mFinalOffset).isEqualTo(trace60.mTarget);
        assertThat(trace120.mFinalOffset).isEqualTo(trace60.mTarget);
        assertThat(traceDropped.mFinalOffset).isEqualTo(trace60.mTarget);
        assertThat(traceLongPause.mFinalOffset).isEqualTo(trace60.mTarget);

        assertThat(trace60.mMonotonic).isTrue();
        assertThat(trace120.mMonotonic).isTrue();
        assertThat(traceDropped.mMonotonic).isTrue();
        assertThat(traceLongPause.mMonotonic).isTrue();

        assertThat(trace60.mAllFinite).isTrue();
        assertThat(trace120.mAllFinite).isTrue();
        assertThat(traceDropped.mAllFinite).isTrue();
        assertThat(traceLongPause.mAllFinite).isTrue();

        assertThat(trace60.mVelocityContinuous).isTrue();
        assertThat(trace120.mVelocityContinuous).isTrue();
        assertThat(traceDropped.mVelocityContinuous).isTrue();
        assertThat(traceLongPause.mVelocityContinuous).isTrue();
    }

    @Test
    public void touchInterruptStopsFlingImmediately() {
        final ProbeListView list = createVerticalList(40);

        triggerFling(list.mGestureListener, 0f, -2400f);
        assertThat(list.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.flinging);
        assertThat(list.mGestureListener.isScrollAnimatorFinished()).isFalse();

        final long now = SystemClock.uptimeMillis();
        final MotionEvent down =
                MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 100f, 150f, 0);
        try {
            list.dispatchTouchEvent(down);
        } finally {
            down.recycle();
        }
        assertThat(list.mGestureListener.isScrollAnimatorFinished()).isTrue();
        assertThat(list.mGestureListener.currentSignedVelocityPxPerSec()).isZero();
    }

    @Test
    public void magneticSnapPolicyBoundariesEscapeReversalAndTies() {
        assertThatThrownBy(new CreatePolicyCall(0, 1000f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(new CreatePolicyCall(-10, 1000f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(new CreatePolicyCall(40, -1f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(new CreatePolicyCall(40, Float.NaN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(new CreatePolicyCall(40, Float.POSITIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);

        final MagneticSnapPolicy policy = new MagneticSnapPolicy(40, 1500f);
        assertThat(policy.getCaptureRadiusPx()).isEqualTo(40);
        assertThat(policy.getEscapeVelocityPxPerSec()).isEqualTo(1500f);
        assertThat(policy).isEqualTo(new MagneticSnapPolicy(40, 1500f));
        assertThat(policy.hashCode()).isEqualTo(new MagneticSnapPolicy(40, 1500f).hashCode());
        assertThat(policy.toString()).contains("40").contains("1500.0");

        // Distance boundaries: just inside (39), exact boundary (40), just outside (41).
        assertThat(policy.shouldCapture(39, 1000f)).isTrue();
        assertThat(policy.shouldCapture(40, 1000f)).isTrue();
        assertThat(policy.shouldCapture(41, 1000f)).isFalse();
        assertThat(policy.shouldCapture(-40, -1000f)).isTrue();
        assertThat(policy.shouldCapture(-41, -1000f)).isFalse();

        // Velocity boundaries: just inside (1499), exact boundary (1500), just outside (1501).
        assertThat(policy.shouldCapture(20, 1499f)).isTrue();
        assertThat(policy.shouldCapture(20, 1500f)).isTrue();
        assertThat(policy.shouldCapture(20, 1501f)).isFalse();
        assertThat(policy.shouldCapture(20, -1500f)).isTrue();
        assertThat(policy.shouldCapture(20, -1501f)).isFalse();
        assertThat(policy.shouldCapture(20, Float.NaN)).isFalse();

        // Direction reversal guard: positive velocity must never reverse candidate to negative.
        assertThat(policy.evaluateTarget(10, -20, 600f)).isEqualTo(10);
        assertThat(policy.evaluateTarget(-10, 20, -600f)).isEqualTo(-10);
        // Settling to 0 (origin) is allowed when inside band.
        assertThat(policy.evaluateTarget(25, 0, 600f)).isEqualTo(0);

        // Midpoint ties break along travel direction, or toward origin at rest.
        assertThat(policy.selectCandidateTarget(150, 120, 180, 600f)).isEqualTo(180);
        assertThat(policy.selectCandidateTarget(-150, -180, -120, -600f)).isEqualTo(-180);
        assertThat(policy.selectCandidateTarget(150, 120, 180, 0f)).isEqualTo(120);
        // High-speed escape returns projected offset even on a tie inside radius.
        assertThat(policy.selectCandidateTarget(150, 120, 180, 2000f)).isEqualTo(150);
    }

    @Test
    public void listViewMagneticCaptureSnapsInsideBandAndEscapesOutsideBandOrHighSpeed() {
        final ProbeListView list = createVerticalList(40);
        assertThat(list.getMagneticSnapPolicy()).isNull();

        // Default (null policy): free scroll stays at fractional offset.
        list.scrollByPixels(25);
        layoutView(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        assertThat(list.getViewportState().getFirstVisibleEdgePixels()).isEqualTo(-25);

        // Install magnetic capture: 40 px radius, 1500 px/s escape velocity.
        final MagneticSnapPolicy policy = new MagneticSnapPolicy(40, 1500f);
        list.setMagneticSnapPolicy(policy);
        assertThat(list.getMagneticSnapPolicy()).isEqualTo(policy);

        // Drag released inside capture radius (25 px from item 0 start) snaps cleanly to 0.
        list.scrollToPositionWithOffset(0, 0);
        layoutView(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        releaseDragAt(list, 25);
        driveToRest(list);
        assertThat(list.getViewportState().getFirstVisiblePosition()).isZero();
        assertThat(list.getViewportState().getFirstVisibleEdgePixels()).isZero();

        // Drag released at exact boundary (40 px from item 0 start) captures and snaps to 0.
        list.scrollToPositionWithOffset(0, 0);
        layoutView(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        releaseDragAt(list, 40);
        driveToRest(list);
        assertThat(list.getViewportState().getFirstVisiblePosition()).isZero();
        assertThat(list.getViewportState().getFirstVisibleEdgePixels()).isZero();

        // Drag released outside capture radius (50 px from both item 0 and item 1) stays free.
        list.scrollToPositionWithOffset(0, 0);
        layoutView(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        releaseDragAt(list, 50);
        driveToRest(list);
        assertThat(list.getViewportState().getFirstVisiblePosition()).isZero();
        assertThat(list.getViewportState().getFirstVisibleEdgePixels()).isEqualTo(-50);

        // Slow fling below escape threshold whose projected landing is inside band settles cleanly
        // onto an exact item boundary.
        list.scrollToPositionWithOffset(0, 0);
        layoutView(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final float capturedVelocity = findFlingVelocityWithRemainder(mActivity, 900f, 1400f, 20);
        triggerFling(list.mGestureListener, 0f, -capturedVelocity);
        driveToRest(list);
        assertThat(list.getViewportState().getFirstVisibleEdgePixels()).isZero();

        // High-speed fling exceeding escape velocity escapes magnetic capture even if its free
        // projected landing falls inside the 40 px capture band.
        list.scrollToPositionWithOffset(0, 0);
        layoutView(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final float escapingVelocity = findFlingVelocityWithRemainder(mActivity, 3000f, 4500f, 22);
        triggerFling(list.mGestureListener, 0f, -escapingVelocity);
        driveToRest(list);
        assertThat(list.getViewportState().getFirstVisibleEdgePixels()).isNotZero();
    }

    @Test
    public void maskedCarouselFocalSnapDefaultsOffPreservingFreeScrolling() {
        final ProbeCarouselView carousel =
                createCarousel(MaskedCarouselView.Preset.HERO, View.LAYOUT_DIRECTION_LTR, 8);
        assertThat(carousel.isFocalSnapEnabled()).isFalse();

        final int step = carouselStep(carousel);
        final int partial = step / 3;
        assertThat(partial).isPositive().isLessThan(step);

        releaseCarouselDragAt(carousel, partial, false);
        driveToRest(carousel);
        assertThat(carousel.getScrollOffsetPixels()).isEqualTo(partial);
    }

    @Test
    public void maskedCarouselFocalSnapHeroAndMultiBrowseLtrRtlAndTerminalPreview() {
        // 1. HERO LTR: drag release below midpoint returns to focal 0; past midpoint snaps to 1.
        final ProbeCarouselView heroLtr =
                createCarousel(MaskedCarouselView.Preset.HERO, View.LAYOUT_DIRECTION_LTR, 8);
        heroLtr.setFocalSnapEnabled(true);
        assertThat(heroLtr.isFocalSnapEnabled()).isTrue();
        final int heroStep = carouselStep(heroLtr);

        releaseCarouselDragAt(heroLtr, heroStep / 4, false);
        driveToRest(heroLtr);
        assertThat(heroLtr.getScrollOffsetPixels()).isZero();

        releaseCarouselDragAt(heroLtr, (heroStep * 3) / 4, false);
        driveToRest(heroLtr);
        assertThat(heroLtr.getScrollOffsetPixels()).isEqualTo(heroStep);

        // HERO LTR fling lands on an exact reachable focal multiple of step.
        triggerFling(heroLtr.mGestureListener, -1600f, 0f);
        driveToRest(heroLtr);
        final long heroFlingScroll = heroLtr.getScrollOffsetPixels();
        assertThat(heroFlingScroll).isGreaterThan(heroStep);
        assertThat(heroFlingScroll % heroStep).isZero();

        // 2. MULTI_BROWSE LTR + terminal preview snap.
        mRoot.removeAllViews();
        final ProbeCarouselView multi =
                createCarousel(
                        MaskedCarouselView.Preset.MULTI_BROWSE, View.LAYOUT_DIRECTION_LTR, 8);
        multi.setPreferredCardWidth(140);
        multi.setFocalSnapEnabled(true);
        layoutView(multi, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        final int multiStep = carouselStep(multi);
        final CarouselEngine multiGeometry = carouselGeometry(multi);
        assertThat(multiGeometry.largeCount()).isGreaterThan(1);
        final long maxScroll = multiGeometry.maxScroll();
        assertThat(maxScroll).isPositive();

        // Move near terminal preview (past last midpoint) and release -> snaps to exact maxScroll.
        final int nearTerminal = (int) (maxScroll - multiStep / 4);
        releaseCarouselDragAt(multi, nearTerminal, false);
        driveToRest(multi);
        assertThat(multi.getScrollOffsetPixels()).isEqualTo(maxScroll);

        // 3. HERO RTL: drag release and fling settle onto exact focal offsets in RTL.
        mRoot.removeAllViews();
        final ProbeCarouselView heroRtl =
                createCarousel(MaskedCarouselView.Preset.HERO, View.LAYOUT_DIRECTION_RTL, 8);
        assertThat(heroRtl.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        heroRtl.setFocalSnapEnabled(true);
        final int rtlStep = carouselStep(heroRtl);

        releaseCarouselDragAt(heroRtl, (rtlStep * 3) / 4, true);
        driveToRest(heroRtl);
        // exactScrollOffset() is negated for RTL; logical focal scroll is rtlStep.
        assertThat(Math.abs(heroRtl.getScrollOffsetPixels())).isEqualTo(rtlStep);

        // Fling further into RTL content (positive physical velocity advances logical scroll).
        triggerFling(heroRtl.mGestureListener, 1500f, 0f);
        driveToRest(heroRtl);
        final long rtlFlingLogicalScroll = Math.abs(heroRtl.getScrollOffsetPixels());
        assertThat(rtlFlingLogicalScroll).isGreaterThan(rtlStep);
        assertThat(rtlFlingLogicalScroll % rtlStep).isZero();
    }

    private ProbeListView createVerticalList(final int count) {
        final ProbeListView list = new ProbeListView(mActivity);
        list.setAdapter(new FixedItemAdapter(count, VIEWPORT_WIDTH, ITEM_EXTENT));
        mRoot.addView(list, new FrameLayout.LayoutParams(VIEWPORT_WIDTH, VIEWPORT_HEIGHT));
        layoutView(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        return list;
    }

    private ProbeCarouselView createCarousel(
            final MaskedCarouselView.Preset preset, final int layoutDirection, final int count) {
        final ProbeCarouselView carousel = new ProbeCarouselView(mActivity);
        carousel.setLayoutDirection(layoutDirection);
        carousel.setPreset(preset);
        carousel.setAdapter(new FixedItemAdapter(count, 200, VIEWPORT_HEIGHT));
        mRoot.addView(carousel, new FrameLayout.LayoutParams(VIEWPORT_WIDTH, VIEWPORT_HEIGHT));
        layoutView(carousel, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        return carousel;
    }

    private static void layoutView(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static CarouselEngine carouselGeometry(final ProbeCarouselView carousel) {
        final MaskedCarouselLayout layout = (MaskedCarouselLayout) carousel.sceneLayout();
        return CarouselGeometry.create(
                VIEWPORT_WIDTH,
                layout.getCellSpacing(),
                carousel.getPreferredCardWidth(),
                Math.max(1, Math.round(48 * carousel.getResources().getDisplayMetrics().density)),
                carousel.getPreset(),
                carousel.getCount(),
                false);
    }

    private static int carouselStep(final ProbeCarouselView carousel) {
        return carouselGeometry(carousel).step();
    }

    private static void releaseDragAt(final ProbeListView list, final int offsetPx) {
        final MotionEvent down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 150f, 200f, 0);
        try {
            list.mGestureListener.onDown(down);
            list.mGestureListener.accumulateDrag(0f, offsetPx);
            final AbstractAdapterView<?, ?> host = list;
            final long now =
                    Math.max(
                                    host.mFramePipeline.currentFrameTimeNanos(),
                                    ScrollAnimator.defaultNowNanos())
                            + NANOS_120_HZ;
            host.mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            list.mGestureListener.onUp();
        } finally {
            down.recycle();
        }
    }

    private static void releaseCarouselDragAt(
            final ProbeCarouselView carousel, final int logicalOffsetPx, final boolean rtl) {
        final long currentLogical = Math.abs(carousel.getScrollOffsetPixels());
        final int logicalDelta = (int) (logicalOffsetPx - currentLogical);
        if (logicalDelta != 0) {
            carousel.scrollByPixels(rtl ? -logicalDelta : logicalDelta);
            layoutView(carousel, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        }
        final MotionEvent down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 200f, 150f, 0);
        try {
            carousel.mGestureListener.onDown(down);
            carousel.mGestureListener.accumulateDrag(0f, 0f);
            carousel.mGestureListener.onUp();
        } finally {
            down.recycle();
        }
    }

    private static void triggerFling(
            final ChildTouchGestureListener listener, final float vx, final float vy) {
        final MotionEvent down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 150f, 150f, 0);
        final MotionEvent move =
                MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_MOVE, 150f, 100f, 0);
        try {
            listener.onDown(down);
            listener.onFling(down, move, vx, vy);
            listener.onUp();
        } finally {
            down.recycle();
            move.recycle();
        }
    }

    private static void driveToRest(final AbstractAdapterView<?, ?> view) {
        long now =
                Math.max(
                        view.mFramePipeline.currentFrameTimeNanos(),
                        ScrollAnimator.defaultNowNanos());
        for (int frame = 0; frame < 300; frame++) {
            if (view.currentScrollState() == ScrollState.idle) {
                break;
            }
            now += NANOS_120_HZ;
            view.mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        layoutView(view, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
    }

    private static float findFlingVelocityWithRemainder(
            final Context context,
            final float minVelocity,
            final float maxVelocity,
            final int targetRemainder) {
        final FakeClock clock = new FakeClock(1_000_000L);
        final ScrollAnimator probe = new ScrollAnimator(context, true, clock);
        for (float v = minVelocity; v <= maxVelocity; v += 10f) {
            probe.flingBy(0f, -v);
            final int distance = Math.abs(probe.getFinalOffset());
            final int remainder = distance % ITEM_EXTENT;
            if (remainder >= targetRemainder - 4 && remainder <= targetRemainder + 4) {
                return v;
            }
        }
        throw new AssertionError("No fling velocity produced remainder near " + targetRemainder);
    }

    private static FlingTrace runUniformFling(
            final Context context, final float velocityY, final long stepNanos) {
        return runStepSequenceFling(context, velocityY, new long[] {stepNanos});
    }

    private static FlingTrace runStepSequenceFling(
            final Context context, final float velocityY, final long[] stepsNanos) {
        final FakeClock clock = new FakeClock(5_000_000L);
        final ScrollAnimator animator = new ScrollAnimator(context, true, clock);
        animator.flingBy(0f, velocityY);
        final int target = animator.getFinalOffset();
        double prevOffset = 0.0;
        double prevSpeed = Double.POSITIVE_INFINITY;
        boolean monotonic = true;
        boolean allFinite = true;
        boolean velocityContinuous = true;
        int index = 0;
        for (int guard = 0; guard < 1000 && !animator.isFinished(); guard++) {
            final long delta = stepsNanos[index % stepsNanos.length];
            index++;
            clock.advance(delta);
            animator.computeScrollOffset(clock.nowNanos());
            final double offset = animator.getCurrentExactOffset();
            final float signedVelocity = animator.getCurrentSignedVelocity();
            if (!Double.isFinite(offset) || !Float.isFinite(signedVelocity)) {
                allFinite = false;
            }
            if (velocityY < 0f && offset > prevOffset + 1e-6) {
                monotonic = false;
            }
            if (velocityY > 0f && offset < prevOffset - 1e-6) {
                monotonic = false;
            }
            final double speed = Math.abs((double) signedVelocity);
            if (speed > prevSpeed + 1e-3
                    || (signedVelocity != 0f && signedVelocity * velocityY < 0f)) {
                velocityContinuous = false;
            }
            prevOffset = offset;
            prevSpeed = speed;
        }
        return new FlingTrace(
                target, animator.getCurrrentOffset(), monotonic, allFinite, velocityContinuous);
    }

    private static final class ProbeListView extends ListView<FixedItemAdapter> {
        ChildTouchGestureListener mGestureListener;

        ProbeListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attrs) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttrs =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            true,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager manager =
                    new ListLayoutManager(this, this, recycler, layoutAttrs);
            final AdapterViewInitializer<View> init =
                    createAdapterViewInitializer(context, false, recycler, manager, true, null, 0);
            mGestureListener = init.getChildTouchListener();
            return init;
        }
    }

    private static final class ProbeCarouselView extends MaskedCarouselView<FixedItemAdapter> {
        ChildTouchGestureListener mGestureListener;

        ProbeCarouselView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attrs) {
            final AdapterViewInitializer<View> init =
                    super.getAdapterViewInitializer(context, attrs);
            mGestureListener = init.getChildTouchListener();
            return init;
        }
    }

    private static final class FakeClock implements ScrollAnimator.FrameClock {
        private long mNowNanos;

        FakeClock(final long initialNanos) {
            mNowNanos = initialNanos;
        }

        void advance(final long deltaNanos) {
            mNowNanos += deltaNanos;
        }

        @Override
        public long nowNanos() {
            return mNowNanos;
        }
    }

    private static final class FlingTrace {
        final int mTarget;
        final int mFinalOffset;
        final boolean mMonotonic;
        final boolean mAllFinite;
        final boolean mVelocityContinuous;

        FlingTrace(
                final int target,
                final int finalOffset,
                final boolean monotonic,
                final boolean allFinite,
                final boolean velocityContinuous) {
            mTarget = target;
            mFinalOffset = finalOffset;
            mMonotonic = monotonic;
            mAllFinite = allFinite;
            mVelocityContinuous = velocityContinuous;
        }
    }

    private static final class FixedItemAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        FixedItemAdapter(final int count, final int width, final int height) {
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View row = convertView != null ? convertView : new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return row;
        }
    }

    private static final class SetFrictionCall implements ThrowableAssert.ThrowingCallable {
        private final AbstractAdapterView<?, ?> mView;
        private final float mFriction;

        SetFrictionCall(final AbstractAdapterView<?, ?> view, final float friction) {
            mView = view;
            mFriction = friction;
        }

        @Override
        public void call() {
            mView.setFlingFriction(mFriction);
        }
    }

    private static final class SetMaxSnapDurationCall implements ThrowableAssert.ThrowingCallable {
        private final AbstractAdapterView<?, ?> mView;
        private final int mDurationMillis;

        SetMaxSnapDurationCall(final AbstractAdapterView<?, ?> view, final int durationMillis) {
            mView = view;
            mDurationMillis = durationMillis;
        }

        @Override
        public void call() {
            mView.setMaxSnapDurationMillis(mDurationMillis);
        }
    }

    private static final class CreatePolicyCall implements ThrowableAssert.ThrowingCallable {
        private final int mCaptureRadiusPx;
        private final float mEscapeVelocityPxPerSec;

        CreatePolicyCall(final int captureRadiusPx, final float escapeVelocityPxPerSec) {
            mCaptureRadiusPx = captureRadiusPx;
            mEscapeVelocityPxPerSec = escapeVelocityPxPerSec;
        }

        @Override
        public void call() {
            final MagneticSnapPolicy ignored =
                    new MagneticSnapPolicy(mCaptureRadiusPx, mEscapeVelocityPxPerSec);
            assertThat(ignored).isNotNull();
        }
    }
}
