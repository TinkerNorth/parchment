// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.ADAPTER_SIZE;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.A_DRAG;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.A_WHOLE_ANIMATION;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.CENTRED_CELL_START;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.CIRCULAR;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.EMPTY_ADAPTER;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.FIRST_CELL;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.FLING_VELOCITY;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.FOURTH_CELL;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.LAST_CELL;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.MAX_SNAP_DURATION;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.NO_SELECT_ON_SNAP;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.ONE_CELL_PER_GESTURE;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.SCROLL_PAST_CONTENT;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.SECOND_CELL;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.SEVENTH_CELL;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.START_OF_THE_VIEW;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.THIRD_CELL;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.TWO_CELLS;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.VIEWPORT_PAGING;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.VIEW_SIZE;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.down;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.moveTo;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.up;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.ProjectingCountBridge;
import mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.SeekingCountAdapter;
import mobi.parchment.widget.adapterview.ScrollCompletionTest.Receipt;
import mobi.parchment.widget.adapterview.SharedTestAdapters.TestAdapter;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AdapterAnimatorPagingAndReentrantSeekTest {

    private final AdapterAnimatorTestSupport mHost = new AdapterAnimatorTestSupport();

    @Before
    public void setup() {
        mHost.setup();
    }

    @Test
    public void anAcceptedSeekDuringTouchReleaseReachesItsOwnRow() {
        final SeekingCountAdapter rows = mHost.boundedSnapList(false);
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(A_DRAG), A_DRAG, 0f);
        mHost.frame();
        assertThat(mHost.mLayoutManager.getViewForPosition(FIRST_CELL).getLeft()).isNegative();
        rows.mSeekOnNextCount = true;
        mHost.mAdapterAnimator.onUp();
        mHost.assertCountSeekLanded(rows);
    }

    @Test
    public void anAcceptedSeekDuringTapMeasurementReachesItsOwnRow() {
        final SeekingCountAdapter rows = mHost.boundedSnapList(false);
        final View tapped = mHost.mLayoutManager.getViewForPosition(THIRD_CELL);
        mHost.mAdapterAnimator.onDown(down());
        rows.mSeekOnNextCount = true;
        assertThat(mHost.mAdapterAnimator.onSingleTapUp(up(), tapped)).isTrue();
        mHost.assertCountSeekLanded(rows);
    }

    @Test
    public void anAcceptedSeekWhileProjectingATapReachesItsOwnRow() {
        final SeekingCountAdapter rows = mHost.boundedSnapList(false);
        rows.mTarget = THIRD_CELL;
        final ProjectingCountBridge bridge = mHost.new ProjectingCountBridge(rows);
        mHost.useAnimatorBridge(bridge, false);
        final View tapped = mHost.mLayoutManager.getViewForPosition(FIRST_CELL);
        mHost.mAdapterAnimator.onDown(down());
        bridge.mSeekOnProjection = true;
        assertThat(mHost.mAdapterAnimator.onSingleTapUp(up(), tapped)).isTrue();
        assertThat(bridge.mSeekOnProjection).isFalse();
        mHost.assertCountSeekLanded(rows);
    }

    @Test
    public void anAcceptedSeekWhileProjectingAReleaseReachesItsOwnRow() {
        final SeekingCountAdapter rows = mHost.boundedSnapList(false);
        rows.mTarget = THIRD_CELL;
        final ProjectingCountBridge bridge = mHost.new ProjectingCountBridge(rows);
        mHost.useAnimatorBridge(bridge, false);
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(A_DRAG), A_DRAG, 0f);
        mHost.frame();
        bridge.mSeekOnProjection = true;
        mHost.mAdapterAnimator.onUp();
        assertThat(bridge.mSeekOnProjection).isFalse();
        mHost.assertCountSeekLanded(rows);
    }

    @Test
    public void aPageFlingBeforeTheFirstDragFrame_advancesOneCellAfterOneLayout() {
        mHost.layOutList(true, SnapPosition.start, true, ONE_CELL_PER_GESTURE);

        mHost.flingBeforeTheFirstDragFrame(FLING_VELOCITY);

        assertThat(mHost.mLayoutManager.getViewForPosition(SECOND_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);
    }

    @Test
    public void consecutivePageFlingsBeforeTheFirstDragFrame_startAtEachNewAnchor() {
        mHost.layOutList(true, SnapPosition.start, true, ONE_CELL_PER_GESTURE);
        mHost.layout();
        mHost.flingBeforeTheFirstDragFrame(FLING_VELOCITY);
        assertThat(mHost.mLayoutManager.getViewForPosition(SECOND_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);

        mHost.flingBeforeTheFirstDragFrame(FLING_VELOCITY);
        assertThat(mHost.mLayoutManager.getViewForPosition(THIRD_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);
        mHost.flingBeforeTheFirstDragFrame(-FLING_VELOCITY);
        assertThat(mHost.mLayoutManager.getViewForPosition(SECOND_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);
    }

    @Test
    public void aViewportPageFlingBeforeTheFirstDragFrame_countsTheCellsThatFit() {
        mHost.layOutList(true, SnapPosition.start, true, VIEWPORT_PAGING);
        mHost.flingBeforeTheFirstDragFrame(FLING_VELOCITY);
        assertThat(mHost.mLayoutManager.getViewForPosition(FOURTH_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);
    }

    @Test
    public void aPageFlingBeforeTheFirstDragFrame_withAShortAdapter_stopsAtItsLastCell() {
        mHost.layOutList(true, SnapPosition.start, true, VIEWPORT_PAGING, TWO_CELLS);
        mHost.flingBeforeTheFirstDragFrame(FLING_VELOCITY);
        assertThat(mHost.mLayoutManager.getViewForPosition(SECOND_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);
        mHost.flingBeforeTheFirstDragFrame(FLING_VELOCITY);
        assertThat(mHost.mLayoutManager.getViewForPosition(SECOND_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);
    }

    @Test
    public void aPageFlingBeforeTheFirstDragFrame_wrapsBackAcrossACircularAdapter() {
        mHost.layOutList(
                true,
                SnapPosition.start,
                true,
                ONE_CELL_PER_GESTURE,
                ADAPTER_SIZE,
                NO_SELECT_ON_SNAP,
                SCROLL_PAST_CONTENT,
                CIRCULAR,
                null,
                TestAdapter.horizontal(VIEW_SIZE));
        mHost.flingBeforeTheFirstDragFrame(-FLING_VELOCITY);
        assertThat(mHost.mLayoutManager.getViewForPosition(LAST_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);
    }

    @Test
    public void aPageFlingBeforeTheFirstDragFrame_withNoDrawnCells_staysAtRest() {
        mHost.layOutList(true, SnapPosition.start, true, ONE_CELL_PER_GESTURE, EMPTY_ADAPTER);
        mHost.flingBeforeTheFirstDragFrame(FLING_VELOCITY);
        assertThat(mHost.mLayoutManager.getViewForPosition(FIRST_CELL)).isNull();
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
    }

    @Test
    public void aPageFlingAfterARenderedDrag_keepsTheOriginalAnchorAndCountsTheDragOnce() {
        mHost.layOutList(true, SnapPosition.start, true, ONE_CELL_PER_GESTURE);
        final float pastHalfACell = VIEW_SIZE * 0.75f;
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(-pastHalfACell), pastHalfACell, 0f);
        mHost.frame();
        assertThat(mHost.mLayoutManager.getViewForPosition(SECOND_CELL).getLeft())
                .isEqualTo(VIEW_SIZE - (int) pastHalfACell);

        mHost.mAdapterAnimator.onFling(down(), up(), FLING_VELOCITY, 0f);
        mHost.mAdapterAnimator.onUp();
        mHost.runToRest();

        assertThat(mHost.mLayoutManager.getViewForPosition(SECOND_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);
    }

    @Test
    public void anAcceptedSeekDuringFlingMeasurementReachesItsOwnRow() {
        assertCountSeekSurvivesFling(false);
    }

    @Test
    public void anAcceptedSeekDuringPageFlingMeasurementReachesItsOwnRow() {
        assertCountSeekSurvivesFling(true);
    }

    @Test
    public void anAcceptedSeekDuringFlingProjectionReachesItsOwnRow() {
        assertCountSeekSurvivesFlingProjection(false);
    }

    @Test
    public void anAcceptedSeekDuringPageFlingProjectionReachesItsOwnRow() {
        assertCountSeekSurvivesFlingProjection(true);
    }

    private void assertCountSeekSurvivesFling(final boolean isViewPager) {
        final SeekingCountAdapter rows = mHost.boundedSnapList(isViewPager);
        rows.mTarget = THIRD_CELL;
        mHost.mAdapterAnimator.onDown(down());
        rows.mSeekOnNextCount = true;
        flingAndCheckCountSeek(rows);
    }

    private void assertCountSeekSurvivesFlingProjection(final boolean isViewPager) {
        final SeekingCountAdapter rows = mHost.boundedSnapList(isViewPager);
        rows.mTarget = THIRD_CELL;
        final ProjectingCountBridge bridge = mHost.new ProjectingCountBridge(rows);
        mHost.useAnimatorBridge(bridge, isViewPager);
        mHost.mAdapterAnimator.onDown(down());
        bridge.mSeekOnProjection = true;
        flingAndCheckCountSeek(rows);
        assertThat(bridge.mSeekOnProjection).isFalse();
    }

    private void flingAndCheckCountSeek(final SeekingCountAdapter rows) {
        assertThat(mHost.mAdapterAnimator.onFling(down(), up(), FLING_VELOCITY, 0f)).isTrue();
        assertThat(rows.mSeekOnNextCount).isFalse();
        assertThat(mHost.mAdapterAnimator.itemTarget(FIRST_CELL)).isEqualTo(rows.mTarget);
        mHost.assertCountSeekLanded(rows);
    }

    @Test
    public void onFling_asAViewPager_movesExactlyOnePage() {
        mHost.layOutList(true, SnapPosition.start, true, ONE_CELL_PER_GESTURE);
        mHost.layout();
        mHost.mFrameScheduler.mRequests = 0;

        mHost.mAdapterAnimator.onFling(down(), up(), FLING_VELOCITY, 0f);
        mHost.mAdapterAnimator.onUp();
        ShadowSystemClock.advanceBy(Duration.ofMillis(MAX_SNAP_DURATION + 1));

        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(1);
        assertThat(mHost.nextFrameDisplacement()).isEqualTo(-VIEW_SIZE);
    }

    @Test
    public void onFling_asAViewPagerInTheOtherDirection_movesExactlyOneCellBack() {
        mHost.layOutList(true, SnapPosition.start, true, ONE_CELL_PER_GESTURE);
        mHost.layout();

        mHost.mAdapterAnimator.onFling(down(), up(), FLING_VELOCITY, 0f);
        mHost.mAdapterAnimator.onUp();
        ShadowSystemClock.advanceBy(Duration.ofMillis(MAX_SNAP_DURATION + 1));
        mHost.layout();
        mHost.mAdapterAnimator.onFrameLaidOut();

        assertThat(mHost.mLayoutManager.getViewForPosition(1).getLeft()).isEqualTo(0);

        mHost.layout();
        mHost.mFrameScheduler.mRequests = 0;

        mHost.mAdapterAnimator.onFling(down(), up(), -FLING_VELOCITY, 0f);
        mHost.mAdapterAnimator.onUp();
        ShadowSystemClock.advanceBy(Duration.ofMillis(MAX_SNAP_DURATION + 1));

        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(1);
        assertThat(mHost.nextFrameDisplacement()).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void aReplacementDuringTheNextFrameMovesToItsOwnTarget() {
        mHost.layOutCenterSnappingList();
        final ReplacingBridge bridge = new ReplacingBridge();
        mHost.useAnimatorBridge(bridge, false);
        assertThat(
                        mHost.mAdapterAnimator.smoothScrollToPosition(
                                SEVENTH_CELL, new Receipt(bridge.mReceipts, "old")))
                .isTrue();
        bridge.mReplaceOnNextFrame = true;
        mHost.runToRest();
        shadowOf(Looper.getMainLooper()).idle();

        assertThat(bridge.mReceipts).containsExactly("old REPLACED", "new COMPLETED");

        assertThat(mHost.mLayoutManager.getViewForPosition(SECOND_CELL)).isNotNull();
        assertThat(mHost.mLayoutManager.getViewForPosition(SECOND_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void aReplacementDuringSeekStepMeasurementLandsAtItsOwnReadingLine() {
        mHost.layOutCenterSnappingList();
        final ReplacingBridge bridge = new ReplacingBridge();
        mHost.useAnimatorBridge(bridge, false);
        assertThat(
                        mHost.mAdapterAnimator.smoothScrollToPosition(
                                SEVENTH_CELL, new Receipt(bridge.mReceipts, "old")))
                .isTrue();
        bridge.mReplaceDuringStep = true;
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_WHOLE_ANIMATION));
        mHost.frame();
        mHost.runToRest();
        shadowOf(Looper.getMainLooper()).idle();

        assertThat(bridge.mReceipts).containsExactly("old REPLACED", "new COMPLETED");
        final View target = mHost.mLayoutManager.getViewForPosition(SECOND_CELL);
        assertThat(target).isNotNull();
        assertThat(target.getLeft()).isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void aSeekStartedWhileCheckingDrawnRowsCannotBeOverwrittenByTheOuterSeek() {
        checkReentrantMeasurement(SEVENTH_CELL, true);
    }

    @Test
    public void aSeekStartedWhileMeasuringAnAttachedRowKeepsItsNewDestination() {
        checkReentrantMeasurement(SECOND_CELL, false);
    }

    @Test
    public void aSeekStartedWhileMeasuringAnOffscreenRowKeepsItsNewDestination() {
        checkReentrantMeasurement(SEVENTH_CELL, false);
    }

    private void checkReentrantMeasurement(final int target, final boolean duringDrawnCheck) {
        mHost.layOutCenterSnappingList();
        mHost.useAnimatorBridge(new ReentrantMeasurementBridge(target, duringDrawnCheck), false);
        mHost.mFrameScheduler.mRequests = 0;
        mHost.mAdapterAnimator.smoothScrollToPosition(target);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mHost.mFrameScheduler.mRequests).isZero();
    }

    private final class ReplacingBridge extends LayoutManagerBridge {
        private final List<String> mReceipts = new ArrayList<>();
        private boolean mReplaceOnNextFrame;
        private boolean mReplaceDuringStep;

        ReplacingBridge() {
            super(mHost.mLayoutManager);
        }

        @Override
        public boolean hasAScrollTarget() {
            final boolean supported = super.hasAScrollTarget();
            if (mReplaceDuringStep) {
                mReplaceDuringStep = false;
                mHost.mAdapterAnimator.smoothScrollToPosition(
                        SECOND_CELL, new Receipt(mReceipts, "new"));
            }
            return supported;
        }

        @Override
        public int clampToAdapter(final int position) {
            final int target = super.clampToAdapter(position);
            if (mReplaceOnNextFrame && position == SEVENTH_CELL) {
                mReplaceOnNextFrame = false;
                mHost.mAdapterAnimator.smoothScrollToPosition(
                        SECOND_CELL, new Receipt(mReceipts, "new"));
            }
            return target;
        }
    }

    private final class ReentrantMeasurementBridge extends LayoutManagerBridge {
        private final int mTarget;
        private final boolean mDuringDrawnCheck;

        ReentrantMeasurementBridge(final int target, final boolean duringDrawnCheck) {
            super(mHost.mLayoutManager);
            mTarget = target;
            mDuringDrawnCheck = duringDrawnCheck;
        }

        @Override
        public boolean isPositionDrawn(final int position) {
            final boolean drawn = super.isPositionDrawn(position);
            if (mDuringDrawnCheck && position == mTarget) {
                mHost.mAdapterAnimator.smoothScrollToPosition(FIRST_CELL);
            }
            return drawn;
        }

        @Override
        public int getScrollToPositionDistance(final ViewGroup host, final int position) {
            final int distance = super.getScrollToPositionDistance(host, position);
            replaceDuringMeasurement(position);
            return distance;
        }

        @Override
        public int getSeekDistance(final ViewGroup host, final int position) {
            final int distance = super.getSeekDistance(host, position);
            replaceDuringMeasurement(position);
            return distance;
        }

        private void replaceDuringMeasurement(final int position) {
            if (!mDuringDrawnCheck && position == mTarget) {
                mHost.mAdapterAnimator.smoothScrollToPosition(FIRST_CELL);
            }
        }
    }
}
