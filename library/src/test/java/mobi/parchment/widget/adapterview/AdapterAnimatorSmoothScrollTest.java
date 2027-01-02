// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.ADAPTER_SIZE;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.A_DRAG;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.A_WHOLE_ANIMATION;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.CENTRED_CELL_START;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.CIRCULAR;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.EMPTY_ADAPTER;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.FIFTH_CELL;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.FIRST_CELL;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.FLING_VELOCITY;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.FOURTH_CELL;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.LAST_CELL;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.NOT_CIRCULAR;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.NO_SELECT_ON_SNAP;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.ONE_CELL_PER_GESTURE;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.ONE_FRAME;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.REFUSES_EVERY_FRAME;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.SCROLL_PAST_CONTENT;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.SCROLL_WITHIN_CONTENT;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.SECOND_CELL;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.SELECT_ON_SNAP;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.SEVENTH_CELL;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.SIXTH_CELL;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.START_OF_THE_VIEW;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.THIRD_CELL;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.TWO_CELLS;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.VIEWPORT_PAGING;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.VIEW_GROUP_SIZE;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.VIEW_SIZE;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.down;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.moveTo;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.up;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.RecordingSelectedListener;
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
public class AdapterAnimatorSmoothScrollTest {

    private static final int PAST_THE_END = 50;
    private static final int A_NEGATIVE_POSITION = -3;
    private static final int FAR_CELL_SIZE = 600;
    private static final int FIRST_FAR_CELL = 3;
    private static final int CENTRED_FAR_CELL_START = (VIEW_GROUP_SIZE - FAR_CELL_SIZE) / 2;
    private static final int FRAMES_OF_THE_FIRST_SEEK = 9;
    private static final int A_FULL_SEEK_STEP = 102;
    private static final long FRAMES_UNTIL_THE_SEVENTH_CELL_IS_DRAWN = 4 * ONE_FRAME;
    private static final int THE_END_ALIGNED_CELL_START = VIEW_GROUP_SIZE - VIEW_SIZE;

    private final AdapterAnimatorTestSupport mHost = new AdapterAnimatorTestSupport();

    @Before
    public void setup() {
        mHost.setup();
    }

    @Test
    public void smoothScrollToPosition_toADrawnCell_landsWithoutASeek() {
        mHost.layOutCenterSnappingList();
        mHost.mFrameScheduler.mRequests = 0;

        mHost.mAdapterAnimator.smoothScrollToPosition(SECOND_CELL);

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.animatingTo);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(1);
        assertThat(mHost.mViewGroup.isLayoutRequested()).isFalse();
    }

    @Test
    public void smoothScrollToPosition_toACellNotDrawn_seeksFirst() {
        mHost.layOutCenterSnappingList();
        mHost.mFrameScheduler.mRequests = 0;

        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.seekingTo);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(1);
        assertThat(mHost.mViewGroup.isLayoutRequested()).isFalse();
    }

    @Test
    public void smoothScrollToPosition_theFrameTheTargetIsDrawn_handsOffToTheLandingInThatFrame() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);
        ShadowSystemClock.advanceBy(Duration.ofMillis(FRAMES_UNTIL_THE_SEVENTH_CELL_IS_DRAWN));

        mHost.frame();

        final View target = mHost.mLayoutManager.getViewForPosition(SEVENTH_CELL);
        assertThat(target).isNotNull();
        assertThat(target.getLeft()).isGreaterThan(CENTRED_CELL_START);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.animatingTo);

        ShadowSystemClock.advanceBy(Duration.ofMillis(A_WHOLE_ANIMATION));
        mHost.frame();

        assertThat(target.getLeft()).isEqualTo(CENTRED_CELL_START);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
    }

    @Test
    public void
            smoothScrollToPosition_duringAPageFling_takesAnAnimationOfItsOwnAndCrossesThePages() {
        mHost.layOutList(true, SnapPosition.start, true, ONE_CELL_PER_GESTURE);
        mHost.layout();
        mHost.mAdapterAnimator.onFling(down(), up(), FLING_VELOCITY, 0f);
        mHost.mAdapterAnimator.onUp();
        final int theFlingsAnimationId = mHost.mAdapterAnimator.getAnimation().getId();

        mHost.mAdapterAnimator.smoothScrollToPosition(SIXTH_CELL);

        final Animation animation = mHost.mAdapterAnimator.getAnimation();
        assertThat(animation.isAGesture()).isFalse();
        assertThat(animation.getId()).isNotEqualTo(theFlingsAnimationId);

        mHost.runToRest();

        assertThat(mHost.mLayoutManager.getViewForPosition(SIXTH_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);
    }

    @Test
    public void smoothScrollToPosition_aSeekFrameTheLayoutRefuses_restsInsteadOfSeekingForever() {
        mHost.layOutList(
                true,
                SnapPosition.center,
                false,
                VIEWPORT_PAGING,
                ADAPTER_SIZE,
                NO_SELECT_ON_SNAP,
                SCROLL_PAST_CONTENT,
                NOT_CIRCULAR,
                null,
                TestAdapter.horizontal(VIEW_SIZE),
                REFUSES_EVERY_FRAME);
        final List<String> outcomes = new ArrayList<>();
        assertThat(
                        mHost.mAdapterAnimator.smoothScrollToPosition(
                                SEVENTH_CELL, new Receipt(outcomes, "refused")))
                .isTrue();
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.seekingTo);

        ShadowSystemClock.advanceBy(Duration.ofMillis(ONE_FRAME));
        mHost.frame();

        assertThat(mHost.mAdapterAnimator.getState()).isNotEqualTo(AdapterAnimator.State.seekingTo);
        mHost.runToRest();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mHost.mLayoutManager.getViewForPosition(SEVENTH_CELL)).isNull();
        assertThat(outcomes).containsExactly("refused INTERRUPTED");
    }

    @Test
    public void smoothScrollToPosition_aSeekThatEndsShortOfTheTarget_seeksAgainWithoutStopping() {
        mHost.layOutCenterSnappingList(new FarTailAdapter());
        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);

        final List<Integer> seekDisplacements = mHost.runTheSeek();

        assertThat(seekDisplacements.size()).isGreaterThan(FRAMES_OF_THE_FIRST_SEEK);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.animatingTo);

        mHost.runToRest();

        assertThat(mHost.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_FAR_CELL_START);
    }

    @Test
    public void smoothScrollToPosition_aReSeek_keepsEveryFrameMovingAFullStep() {
        mHost.layOutCenterSnappingList(new FarTailAdapter());
        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);

        final List<Integer> seekDisplacements = mHost.runTheSeek();

        assertThat(seekDisplacements.size()).isGreaterThan(FRAMES_OF_THE_FIRST_SEEK);
        assertThat(Collections.min(seekDisplacements)).isGreaterThanOrEqualTo(A_FULL_SEEK_STEP);
    }

    @Test
    public void
            smoothScrollToPosition_onScreen_aFrameThatWouldPassTheTarget_restsWithItAtTheEdgeItCameFrom() {
        mHost.layOutList(true, SnapPosition.onScreen, false, VIEWPORT_PAGING);
        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_WHOLE_ANIMATION));

        mHost.frame();
        mHost.runToRest();

        assertThat(mHost.mLayoutManager.getViewForPosition(SEVENTH_CELL).getRight())
                .isEqualTo(VIEW_GROUP_SIZE);
    }

    @Test
    public void
            smoothScrollToPosition_aFrameThatWouldPassTheTarget_keepsTheEdgeCellDrawnAndLandsWithoutComingBack() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_WHOLE_ANIMATION));

        mHost.frame();

        assertThat(mHost.mLayoutManager.getViewForPosition(THIRD_CELL).getRight())
                .isEqualTo(START_OF_THE_VIEW);
        assertThat(mHost.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(VIEW_GROUP_SIZE);

        final List<Integer> displacements = mHost.runToRestCollectingDisplacements();

        assertThat(mHost.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(displacements).doesNotContain(0);
        assertThat(Collections.max(displacements)).isLessThan(0);
    }

    @Test
    public void smoothScrollToPosition_aSeekFrameThatLandsExactlyOnTheTarget_restsInThatFrame() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.smoothScrollToPosition(FIFTH_CELL);
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_WHOLE_ANIMATION));
        mHost.mFrameScheduler.mRequests = 0;

        mHost.frame();

        assertThat(mHost.mLayoutManager.getViewForPosition(FIFTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(0);
    }

    @Test
    public void smoothScrollToPosition_thenAnEmptyAdapterIsSet_rests() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);
        final TestAdapter emptyAdapter = TestAdapter.horizontal(VIEW_SIZE);
        mHost.mAdapterViewManager.setAdapter(emptyAdapter);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.seekingTo);

        ShadowSystemClock.advanceBy(Duration.ofMillis(ONE_FRAME));
        mHost.frame();

        assertThat(mHost.mAdapterAnimator.getState()).isNotEqualTo(AdapterAnimator.State.seekingTo);
        mHost.runToRest();
    }

    @Test
    public void smoothScrollToPosition_theLandingEndsOnTheTargetsSnapPoint_andRestsWithoutASnap() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.smoothScrollToPosition(SECOND_CELL);
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_WHOLE_ANIMATION));
        mHost.mFrameScheduler.mRequests = 0;

        mHost.frame();

        assertThat(mHost.mLayoutManager.getViewForPosition(SECOND_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(0);
    }

    @Test
    public void
            smoothScrollToPosition_toTheCellAlreadyAtTheSnapPosition_changesNoStateAndRequestsNoFrame() {
        mHost.layOutCenterSnappingList();
        mHost.mFrameScheduler.mRequests = 0;

        mHost.mAdapterAnimator.smoothScrollToPosition(FIRST_CELL);

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(0);
    }

    @Test
    public void smoothScrollToPosition_pastTheEnd_scrollsToTheLastCell() {
        mHost.layOutCenterSnappingList();

        mHost.mAdapterAnimator.smoothScrollToPosition(PAST_THE_END);
        mHost.runToRest();

        assertThat(mHost.mLayoutManager.getViewForPosition(LAST_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void smoothScrollToPosition_negative_scrollsToTheFirstCell() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);
        mHost.runToRest();
        assertThat(mHost.mLayoutManager.getViewForPosition(FIRST_CELL)).isNull();

        mHost.mAdapterAnimator.smoothScrollToPosition(A_NEGATIVE_POSITION);
        mHost.runToRest();

        assertThat(mHost.mLayoutManager.getViewForPosition(FIRST_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void smoothScrollToPosition_onAnEmptyAdapter_doesNothing() {
        mHost.layOutList(true, SnapPosition.center, false, VIEWPORT_PAGING, EMPTY_ADAPTER);
        mHost.mFrameScheduler.mRequests = 0;

        mHost.mAdapterAnimator.smoothScrollToPosition(FIRST_CELL);

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(0);
    }

    @Test
    public void smoothScrollToPosition_beforeAnyLayout_doesNothing() {
        mHost.setup(true, SnapPosition.center);
        final TestAdapter adapter = TestAdapter.horizontal(VIEW_SIZE);
        mHost.mAdapterViewManager.setAdapter(adapter);
        adapter.setAdapterSize(ADAPTER_SIZE);
        mHost.mFrameScheduler.mRequests = 0;

        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(0);
    }

    @Test
    public void smoothScrollToPosition_thenATouchDown_stopsAndSnapsLikeAnInterruptedFling() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);
        ShadowSystemClock.advanceBy(Duration.ofMillis(ONE_FRAME));
        mHost.frame();
        assertThat(mHost.mLayoutManager.getViewForPosition(FIRST_CELL).getLeft())
                .isNotEqualTo(CENTRED_CELL_START);

        mHost.mAdapterAnimator.onDown(down());

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.snapingTo);

        mHost.runToRest();

        assertThat(mHost.cellStarts()).contains(CENTRED_CELL_START);
    }

    @Test
    public void smoothScrollToPosition_thenASetSelection_restsAtTheJump() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);

        mHost.mLayoutManager.setSelected(FOURTH_CELL, mHost.mViewGroup);

        ShadowSystemClock.advanceBy(Duration.ofMillis(ONE_FRAME));
        mHost.frame();

        assertThat(mHost.mLayoutManager.getViewForPosition(FOURTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
    }

    @Test
    public void
            smoothScrollToPosition_thenADataSetChangeRemovingTheTarget_restsWithoutSeekingForever() {
        final TestAdapter adapter = TestAdapter.horizontal(VIEW_SIZE);
        mHost.layOutCenterSnappingList(adapter);
        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);

        adapter.setAdapterSize(TWO_CELLS);

        ShadowSystemClock.advanceBy(Duration.ofMillis(ONE_FRAME));
        mHost.frame();

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
    }

    @Test
    public void smoothScrollToPosition_thenASmallerAdapterIsSet_restsOnItsLastCell() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);
        final TestAdapter smallerAdapter = TestAdapter.horizontal(VIEW_SIZE);
        smallerAdapter.setAdapterSize(TWO_CELLS);
        mHost.mAdapterViewManager.setAdapter(smallerAdapter);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.seekingTo);

        mHost.runToRest();

        assertThat(mHost.mLayoutManager.getViewForPosition(SECOND_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void smoothScrollToPosition_withSelectOnSnap_selectsTheTargetOnceWhenItLands() {
        final RecordingSelectedListener selections = new RecordingSelectedListener();
        mHost.layOutList(
                true,
                SnapPosition.center,
                false,
                VIEWPORT_PAGING,
                ADAPTER_SIZE,
                SELECT_ON_SNAP,
                SCROLL_PAST_CONTENT,
                NOT_CIRCULAR,
                selections,
                TestAdapter.horizontal(VIEW_SIZE));
        selections.mSelections = 0;

        mHost.mAdapterAnimator.smoothScrollToPosition(SECOND_CELL);
        assertThat(selections.mSelections).isEqualTo(0);
        mHost.runToRest();

        assertThat(mHost.mLayoutManager.getSelectedPosition()).isEqualTo(SECOND_CELL);
    }

    @Test
    public void smoothScrollToPosition_withoutSnapToPosition_stillLandsOnTheSnapPoint() {
        mHost.layOutList(false, SnapPosition.center, false, VIEWPORT_PAGING);

        mHost.mAdapterAnimator.smoothScrollToPosition(SECOND_CELL);
        mHost.runToRest();

        assertThat(mHost.mLayoutManager.getViewForPosition(SECOND_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void smoothScrollToPosition_asAViewPager_crossesMoreThanOnePage() {
        mHost.layOutList(true, SnapPosition.start, true, ONE_CELL_PER_GESTURE);
        mHost.layout();

        mHost.mAdapterAnimator.smoothScrollToPosition(FOURTH_CELL);
        mHost.runToRest();

        assertThat(mHost.mLayoutManager.getViewForPosition(FOURTH_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);
    }

    @Test
    public void
            smoothScrollToPosition_scrollWithinContent_toACellHeldShortOfItsSnapPoint_restsAtTheBound() {
        mHost.layOutList(
                true,
                SnapPosition.start,
                false,
                VIEWPORT_PAGING,
                ADAPTER_SIZE,
                NO_SELECT_ON_SNAP,
                SCROLL_WITHIN_CONTENT,
                NOT_CIRCULAR,
                null,
                TestAdapter.horizontal(VIEW_SIZE));

        mHost.mAdapterAnimator.smoothScrollToPosition(LAST_CELL);
        mHost.runToRest();

        assertThat(mHost.mLayoutManager.getViewForPosition(LAST_CELL).getRight())
                .isEqualTo(VIEW_GROUP_SIZE);
    }

    @Test
    public void smoothScrollToPosition_circular_takesTheShorterWayRound() {
        mHost.layOutList(
                true,
                SnapPosition.center,
                false,
                VIEWPORT_PAGING,
                ADAPTER_SIZE,
                NO_SELECT_ON_SNAP,
                SCROLL_PAST_CONTENT,
                CIRCULAR,
                null,
                TestAdapter.horizontal(VIEW_SIZE));

        mHost.mAdapterAnimator.smoothScrollToPosition(LAST_CELL);
        mHost.runToRest();

        final int lastCellStart = mHost.mLayoutManager.getViewForPosition(LAST_CELL).getLeft();
        final int firstCellStart = mHost.mLayoutManager.getViewForPosition(FIRST_CELL).getLeft();
        assertThat(lastCellStart).isGreaterThanOrEqualTo(START_OF_THE_VIEW);
        assertThat(lastCellStart).isLessThan(THE_END_ALIGNED_CELL_START);
        assertThat(firstCellStart).isEqualTo(lastCellStart + VIEW_SIZE);
    }

    @Test
    public void getAnimation_whileSeeking_carriesTheSeekDisplacement() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);
        ShadowSystemClock.advanceBy(Duration.ofMillis(ONE_FRAME));

        assertThat(mHost.nextFrameDisplacement()).isLessThan(0);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.seekingTo);
    }

    @Test
    public void getAnimation_beforeTheSeekOffsetIsComputed_appliesNothingAndKeepsSeeking() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);

        final Animation animation = mHost.mAdapterAnimator.getAnimation();

        assertThat(animation.getDisplacement()).isEqualTo(0);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.seekingTo);
    }

    @Test
    public void smoothScrollToPosition_isIgnoredWhileTheFingerIsDown() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(A_DRAG), A_DRAG, 0f);
        mHost.layout();
        mHost.mFrameScheduler.mRequests = 0;

        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.scrolling);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(0);
        assertThat(mHost.nextFrameDisplacement()).isEqualTo(0);
    }

    /**
     * Three cells of the usual size and then cells so large that an estimate from the usual size,
     * even with its overshoot, runs short of the target.
     */
    private static final class FarTailAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return ADAPTER_SIZE;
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
            final FrameLayout view = new FrameLayout(ApplicationProvider.getApplicationContext());
            view.setTag(position);
            final int size = position >= FIRST_FAR_CELL ? FAR_CELL_SIZE : VIEW_SIZE;
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(size, ViewGroup.LayoutParams.MATCH_PARENT));
            return view;
        }
    }
}
