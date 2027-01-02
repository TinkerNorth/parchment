// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.CELL_SIZE;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.FRAME_120HZ_NANOS;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.VIEWPORT;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.advance120HzFrames;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.assertMonotonicNegative;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.downEvent;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.drive120HzToRest;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.host;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.layoutExact;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.moveEvent;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.sum;
import static mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.triggerFling;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import java.time.Duration;
import mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.ProbeGridView;
import mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.ProbeListView;
import mobi.parchment.widget.adapterview.NanosecondPhysicsTestSupport.RecordingScrollListener;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedExtentRows;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class NanosecondPhysicsAndArrIntegrationTest {

    private final NanosecondPhysicsTestSupport mHost = new NanosecondPhysicsTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @Test
    public void
            listViewAndGridView_flingSnap_settlesMonotonicallyViaCriticalSpringFasterThanSpline() {
        // 1. ListView vertical center-snap fling.
        final ProbeListView list =
                ProbeListView.create(mHost.mActivity, true, true, false, SnapPosition.center);
        list.setAdapter(new FixedExtentRows(30, VIEWPORT, CELL_SIZE));
        mHost.mount(list, VIEWPORT, VIEWPORT);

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
        mHost.mRoot.removeAllViews();
        final ProbeGridView grid =
                ProbeGridView.create(mHost.mActivity, 2, true, SnapPosition.center);
        grid.setAdapter(new FixedExtentRows(40, VIEWPORT / 2, CELL_SIZE));
        mHost.mount(grid, VIEWPORT, VIEWPORT);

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
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        baseline.setAdapter(new FixedExtentRows(100, VIEWPORT, CELL_SIZE));
        mHost.mount(baseline, VIEWPORT, VIEWPORT);
        final RecordingScrollListener baselineListener = new RecordingScrollListener();
        baseline.setOnScrollListener(baselineListener);
        triggerFling(baseline.mGestureListener, 0f, -1500f);
        drive120HzToRest(baseline);
        final int standaloneTravel = Math.abs(sum(baselineListener.mDisplacements));
        assertThat(standaloneTravel).isGreaterThan(CELL_SIZE);

        // Same-direction catch-and-re-fling within ~50 ms (< 350 ms window) chains 0.65x velocity.
        mHost.mRoot.removeAllViews();
        final ProbeListView chained =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        chained.setAdapter(new FixedExtentRows(100, VIEWPORT, CELL_SIZE));
        mHost.mount(chained, VIEWPORT, VIEWPORT);
        triggerFling(chained.mGestureListener, 0f, -1500f);
        advance120HzFrames(chained, 6);
        final RecordingScrollListener chainedSecondLeg = new RecordingScrollListener();
        chained.setOnScrollListener(chainedSecondLeg);
        triggerFling(chained.mGestureListener, 0f, -1500f);
        drive120HzToRest(chained);
        final int chainedLegTravel = Math.abs(sum(chainedSecondLeg.mDisplacements));
        assertThat(chainedLegTravel).isGreaterThan(standaloneTravel + 100);

        // Opposite-direction re-fling does NOT chain.
        mHost.mRoot.removeAllViews();
        final ProbeListView reversed =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        reversed.setAdapter(new FixedExtentRows(100, VIEWPORT, CELL_SIZE));
        mHost.mount(reversed, VIEWPORT, VIEWPORT);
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
        mHost.mRoot.removeAllViews();
        final ProbeListView timedOut =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        timedOut.setAdapter(new FixedExtentRows(100, VIEWPORT, CELL_SIZE));
        mHost.mount(timedOut, VIEWPORT, VIEWPORT);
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
        mHost.mRoot.removeAllViews();
        final ProbeListView opposedDrag =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        opposedDrag.setAdapter(new FixedExtentRows(100, VIEWPORT, CELL_SIZE));
        mHost.mount(opposedDrag, VIEWPORT, VIEWPORT);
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
        final int maxVelocity =
                ViewConfiguration.get(mHost.mActivity).getScaledMaximumFlingVelocity();
        mHost.mRoot.removeAllViews();
        final ProbeListView capped =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        capped.setAdapter(new FixedExtentRows(500, VIEWPORT, CELL_SIZE));
        mHost.mount(capped, VIEWPORT, VIEWPORT);
        triggerFling(capped.mGestureListener, 0f, -maxVelocity);
        advance120HzFrames(capped, 2);
        triggerFling(capped.mGestureListener, 0f, -maxVelocity);
        assertThat(Math.abs(capped.mGestureListener.currentSignedVelocityPxPerSec()))
                .isLessThanOrEqualTo(maxVelocity + 5f);

        // ViewPager mode does NOT chain momentum across pages.
        mHost.mRoot.removeAllViews();
        final ProbeListView pager =
                ProbeListView.create(mHost.mActivity, false, true, true, SnapPosition.start);
        pager.setAdapter(new FixedExtentRows(20, VIEWPORT, VIEWPORT));
        mHost.mount(pager, VIEWPORT, VIEWPORT);
        triggerFling(pager.mGestureListener, -2000f, 0f);
        advance120HzFrames(pager, 4);
        triggerFling(pager.mGestureListener, -2000f, 0f);
        drive120HzToRest(pager);
        assertThat(pager.getFirstVisiblePosition()).isLessThanOrEqualTo(2);
    }

    @Test
    public void deferredLayoutVsyncTimestamp_isPreservedAndNeverRewindsScroll() {
        final ProbeListView list =
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        list.setAdapter(new FixedExtentRows(40, VIEWPORT, CELL_SIZE));
        mHost.mount(list, VIEWPORT, VIEWPORT);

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
                ProbeListView.createCircular(mHost.mActivity, true, true, SnapPosition.center);
        circular.setAdapter(new FixedExtentRows(30, VIEWPORT, CELL_SIZE));
        mHost.mount(circular, VIEWPORT, VIEWPORT);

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
                ProbeListView.create(mHost.mActivity, true, false, false, SnapPosition.onScreen);
        detached.setAdapter(new FixedExtentRows(20, VIEWPORT, CELL_SIZE));

        assertThat(detached.isAttachedToWindow()).isFalse();
        detached.requestAnimationFrame();
        assertThat(host(detached).mVsyncScheduler.isScheduled()).isFalse();

        mHost.mRoot.addView(detached, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        assertThat(detached.isAttachedToWindow()).isTrue();
        assertThat(host(detached).mVsyncScheduler.isScheduled()).isTrue();

        mHost.mRoot.removeView(detached);
        assertThat(host(detached).mVsyncScheduler.isScheduled()).isFalse();
    }
}
