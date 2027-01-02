// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.FLING_DISTANCE;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.FLING_DURATION;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.FLING_VELOCITY;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.MAX_SNAP_DURATION;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.SEVENTH_CELL;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.VIEWPORT_PAGING;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.VIEW_GROUP_SIZE;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.VIEW_SIZE;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.down;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.moveTo;
import static mobi.parchment.widget.adapterview.AdapterAnimatorTestSupport.up;
import static org.assertj.core.api.Assertions.assertThat;

import android.view.View;
import java.time.Duration;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AdapterAnimatorTest {

    private static final boolean A_GESTURE = true;
    private static final boolean NOT_A_GESTURE = false;

    private final AdapterAnimatorTestSupport mHost = new AdapterAnimatorTestSupport();

    @Before
    public void setup() {
        mHost.setup();
    }

    @Test
    public void getAnimation_beforeAnyScrollOffsetIsComputed_appliesNothingAndKeepsFlinging() {
        mHost.mAdapterAnimator.onFling(down(), up(), 1000f, 0f);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.flinging);

        final Animation animation = mHost.mAdapterAnimator.getAnimation();

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.flinging);
        assertThat(animation.getDisplacement()).isEqualTo(0);
    }

    @Test
    public void anAnimationThatEndsThisFrameOffTheSnapPosition_handsOffToItsSnapInTheSameFrame() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.setAnimateToDistance(-45);
        ShadowSystemClock.advanceBy(Duration.ofMillis(MAX_SNAP_DURATION + 1));
        mHost.mFrameScheduler.mRequests = 0;

        mHost.layout();
        assertThat(mHost.mLayoutManager.getViewForPosition(0).getLeft()).isEqualTo(55);
        mHost.mAdapterAnimator.onFrameLaidOut();

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.snapingTo);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(1);

        ShadowSystemClock.advanceBy(Duration.ofMillis(16));
        assertThat(mHost.nextFrameDisplacement()).isNotEqualTo(0);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.snapingTo);
    }

    @Test
    public void onFling_withSnapping_endsTheFlingOnTheNearestSnapPosition() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.onFling(down(), up(), FLING_VELOCITY, 0f);
        mHost.mAdapterAnimator.onUp();
        ShadowSystemClock.advanceBy(Duration.ofMillis(FLING_DURATION + 1));
        mHost.mFrameScheduler.mRequests = 0;

        mHost.layout();
        mHost.mAdapterAnimator.onFrameLaidOut();

        assertThat(mHost.mLayoutManager.getViewForPosition(2).getLeft()).isEqualTo(100);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(0);
    }

    @Test
    public void onFling_withoutSnapping_keepsTheNaturalFlingEnd() {
        mHost.layOutList(false, SnapPosition.onScreen, false, VIEWPORT_PAGING);
        mHost.mAdapterAnimator.onFling(down(), up(), FLING_VELOCITY, 0f);
        mHost.mAdapterAnimator.onUp();
        ShadowSystemClock.advanceBy(Duration.ofMillis(FLING_DURATION + 1));

        mHost.layout();

        assertThat(mHost.mLayoutManager.getViewForPosition(0)).isNull();
        assertThat(mHost.mLayoutManager.getViewForPosition(1).getLeft())
                .isEqualTo(VIEW_SIZE + FLING_DISTANCE);
    }

    @Test
    public void anAnimationThatEndsOnTheSnapPosition_comesToRestWithoutASnap() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.setAnimateToDistance(-VIEW_GROUP_SIZE);
        ShadowSystemClock.advanceBy(Duration.ofMillis(MAX_SNAP_DURATION + 1));
        mHost.mFrameScheduler.mRequests = 0;

        mHost.layout();
        assertThat(mHost.mLayoutManager.getViewForPosition(3).getLeft()).isEqualTo(100);
        mHost.mAdapterAnimator.onFrameLaidOut();

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(0);
    }

    @Test
    public void onFrameLaidOut_whileStillAnimating_keepsTheAnimationGoing() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.onFling(down(), up(), FLING_VELOCITY, 0f);
        mHost.mAdapterAnimator.onUp();
        ShadowSystemClock.advanceBy(Duration.ofMillis(16));
        mHost.layout();

        mHost.mAdapterAnimator.onFrameLaidOut();

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.flinging);
    }

    @Test
    public void onFrameLaidOut_whileDragging_keepsScrolling() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(45f), 45f, 0f);
        mHost.layout();

        mHost.mAdapterAnimator.onFrameLaidOut();

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.scrolling);
    }

    @Test
    public void onFrameLaidOut_atRest_staysAtRest() {
        mHost.layOutCenterSnappingList();
        mHost.mFrameScheduler.mRequests = 0;

        mHost.mAdapterAnimator.onFrameLaidOut();

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(0);
    }

    @Test
    public void computeScrollOffset_afterTheScrollerEndedInAnEarlierFrame_stillHandsOff() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.setAnimateToDistance(-45);
        ShadowSystemClock.advanceBy(Duration.ofMillis(MAX_SNAP_DURATION + 1));
        mHost.layout();

        assertThat(mHost.nextFrameDisplacement()).isEqualTo(0);

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.snapingTo);
    }

    @Test
    public void computeScrollOffset_atRestAwayFromTheSnapPosition_startsTheSnap() {
        mHost.layOutCenterSnappingList();
        mHost.mAnimation.newAnimation();
        mHost.mAnimation.setDisplacement(-45);
        mHost.mLayoutManager.layout(
                mHost.mViewGroup, mHost.mAnimation, 0, 0, VIEW_GROUP_SIZE, VIEW_GROUP_SIZE);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);

        assertThat(mHost.nextFrameDisplacement()).isEqualTo(0);

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.snapingTo);
    }

    @Test
    public void getAnimation_afterTheScrollOffsetIsComputed_keepsFlinging() {
        mHost.mAdapterAnimator.onFling(down(), up(), 1000f, 0f);
        mHost.mAdapterAnimator.computeScrollOffset();

        mHost.mAdapterAnimator.getAnimation();

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.flinging);
    }

    @Test
    public void onScroll_twiceBeforeALayout_accumulatesTheDisplacement() {
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(100f), -100f, 0f);
        mHost.mAdapterAnimator.onScroll(down(), moveTo(130f), -30f, 0f);

        assertThat(mHost.nextFrameDisplacement()).isEqualTo(130);
    }

    @Test
    public void getAnimation_whileScrolling_consumesTheDisplacement() {
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(100f), -100f, 0f);
        assertThat(mHost.nextFrameDisplacement()).isEqualTo(100);

        assertThat(mHost.nextFrameDisplacement()).isEqualTo(0);
        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.scrolling);
    }

    @Test
    public void onScroll_afterTheDisplacementWasConsumed_startsFromZero() {
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(100f), -100f, 0f);
        mHost.nextFrameDisplacement();

        mHost.mAdapterAnimator.onScroll(down(), moveTo(120f), -20f, 0f);

        assertThat(mHost.nextFrameDisplacement()).isEqualTo(20);
    }

    @Test
    public void onDown_dropsAScrollDisplacementThatWasNeverLaidOut() {
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(100f), -100f, 0f);

        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(105f), -5f, 0f);

        assertThat(mHost.nextFrameDisplacement()).isEqualTo(5);
    }

    @Test
    public void onFling_dropsAScrollDisplacementThatWasNeverLaidOut() {
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(100f), -100f, 0f);
        mHost.mAdapterAnimator.onFling(down(), up(), 1000f, 0f);

        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(105f), -5f, 0f);

        assertThat(mHost.nextFrameDisplacement()).isEqualTo(5);
    }

    @Test
    public void onFling_requestsAnAnimationFrameInsteadOfALayout() {
        mHost.mAdapterAnimator.onFling(down(), up(), 1000f, 0f);

        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(1);
        assertThat(mHost.mViewGroup.isLayoutRequested()).isFalse();
    }

    @Test
    public void onScroll_requestsAnAnimationFrameInsteadOfALayout() {
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(100f), -100f, 0f);

        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(1);
        assertThat(mHost.mViewGroup.isLayoutRequested()).isFalse();
    }

    @Test
    public void onSingleTapUp_onAView_requestsAnAnimationFrameInsteadOfALayout() {
        mHost.mAdapterAnimator.onSingleTapUp(up(), new View(mHost.mContext));

        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(1);
        assertThat(mHost.mViewGroup.isLayoutRequested()).isFalse();
    }

    @Test
    public void setAnimateToDistance_requestsAnAnimationFrameInsteadOfALayout() {
        mHost.mAdapterAnimator.setAnimateToDistance(50);

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.animatingTo);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(1);
        assertThat(mHost.mViewGroup.isLayoutRequested()).isFalse();
    }

    @Test
    public void onUp_afterADragThatNeedsASnap_requestsAnAnimationFrameInsteadOfALayout() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(45f), 45f, 0f);
        mHost.layout();
        assertThat(mHost.mLayoutManager.getViewForPosition(0).getLeft()).isEqualTo(55);
        mHost.mFrameScheduler.mRequests = 0;

        mHost.mAdapterAnimator.onUp();

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.snapingTo);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(1);
        assertThat(mHost.mViewGroup.isLayoutRequested()).isFalse();
    }

    @Test
    public void onUp_afterADragThatEndsOnTheSnapPosition_doesNotRequestAFrame() {
        mHost.layOutCenterSnappingList();
        mHost.mFrameScheduler.mRequests = 0;

        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onUp();

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(0);
    }

    @Test
    public void scrollState_whileTheFingerDragsPastTheTouchSlop_isDragging() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(45f), 45f, 0f);

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.scrolling);
        assertThat(mHost.scrollState()).isEqualTo(ScrollState.dragging);
    }

    @Test
    public void scrollState_forEveryAnimatorStateThatMovesTheContentOnItsOwn_isSettling() {
        assertThat(ScrollState.from(AdapterAnimator.State.flinging))
                .isEqualTo(ScrollState.settling);
        assertThat(ScrollState.from(AdapterAnimator.State.snapingTo))
                .isEqualTo(ScrollState.settling);
        assertThat(ScrollState.from(AdapterAnimator.State.animatingTo))
                .isEqualTo(ScrollState.settling);
        assertThat(ScrollState.from(AdapterAnimator.State.jumpingTo))
                .isEqualTo(ScrollState.settling);
        assertThat(ScrollState.from(AdapterAnimator.State.seekingTo))
                .isEqualTo(ScrollState.settling);
    }

    @Test
    public void scrollState_atRest_isIdle() {
        mHost.layOutCenterSnappingList();

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mHost.scrollState()).isEqualTo(ScrollState.idle);
    }

    @Test
    public void scrollState_afterAReleaseThatNeedsASnap_isSettlingWithoutPassingThroughIdle() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(45f), 45f, 0f);
        mHost.layout();
        assertThat(mHost.scrollState()).isEqualTo(ScrollState.dragging);

        mHost.mAdapterAnimator.onUp();

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.snapingTo);
        assertThat(mHost.scrollState()).isEqualTo(ScrollState.settling);
    }

    @Test
    public void scrollState_afterAReleaseThatNeedsNoSnap_isIdle() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(VIEW_SIZE), VIEW_SIZE, 0f);
        mHost.layout();
        assertThat(mHost.scrollState()).isEqualTo(ScrollState.dragging);

        mHost.mAdapterAnimator.onUp();

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mHost.scrollState()).isEqualTo(ScrollState.idle);
    }

    @Test
    public void scrollState_afterAFling_isSettlingUntilTheFlingComesToRest() {
        mHost.layOutCenterSnappingList();

        mHost.mAdapterAnimator.onFling(down(), up(), FLING_VELOCITY, 0f);
        mHost.mAdapterAnimator.onUp();

        assertThat(mHost.scrollState()).isEqualTo(ScrollState.settling);

        ShadowSystemClock.advanceBy(Duration.ofMillis(FLING_DURATION + 1));
        mHost.layout();
        mHost.mAdapterAnimator.onFrameLaidOut();

        assertThat(mHost.scrollState()).isEqualTo(ScrollState.idle);
    }

    @Test
    public void scrollState_afterATapToSnapFromRest_isSettlingAndNeverDragging() {
        mHost.layOutCenterSnappingList();
        final View tappedView = mHost.mLayoutManager.getViewForPosition(2);

        mHost.mAdapterAnimator.onDown(down());
        assertThat(mHost.scrollState()).isEqualTo(ScrollState.idle);

        mHost.mAdapterAnimator.onSingleTapUp(up(), tappedView);

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.flinging);
        assertThat(mHost.scrollState()).isEqualTo(ScrollState.settling);
    }

    @Test
    public void scrollState_forAGestureUnderTheTouchSlop_staysIdle() {
        mHost.layOutCenterSnappingList();

        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(1f), 1f, 0f);
        mHost.mAdapterAnimator.onUp();

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mHost.scrollState()).isEqualTo(ScrollState.idle);
    }

    @Test
    public void scrollState_afterAProgrammaticMoveFromRest_isSettlingAndNeverDragging() {
        mHost.layOutCenterSnappingList();

        mHost.mAdapterAnimator.setAnimateToDistance(-VIEW_SIZE);

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.animatingTo);
        assertThat(mHost.scrollState()).isEqualTo(ScrollState.settling);
    }

    @Test
    public void onUp_afterADragThatNeedsNoSnap_withNoScrollListener_requestsNoFrame() {
        mHost.layOutCenterSnappingList();
        mHost.mAdapterAnimator.onDown(down());
        mHost.mAdapterAnimator.onScroll(down(), moveTo(VIEW_SIZE), VIEW_SIZE, 0f);
        mHost.layout();
        mHost.mFrameScheduler.mRequests = 0;

        mHost.mAdapterAnimator.onUp();

        assertThat(mHost.mAdapterAnimator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mHost.mFrameScheduler.mRequests).isEqualTo(0);
    }

    @Test
    public void isAGesture_forTheStatesAFingerStarts_isTrue() {
        assertThat(AdapterAnimator.State.scrolling.isAGesture()).isTrue();
        assertThat(AdapterAnimator.State.flinging.isAGesture()).isTrue();
        assertThat(AdapterAnimator.State.snapingTo.isAGesture()).isTrue();
    }

    @Test
    public void isAGesture_forTheProgrammaticStates_isFalse() {
        assertThat(AdapterAnimator.State.animatingTo.isAGesture()).isFalse();
        assertThat(AdapterAnimator.State.jumpingTo.isAGesture()).isFalse();
        assertThat(AdapterAnimator.State.seekingTo.isAGesture()).isFalse();
    }

    @Test
    public void anAnimation_startedByAGesture_isAGesture() {
        mHost.mAnimation.newAnimation(A_GESTURE);

        assertThat(mHost.mAnimation.isAGesture()).isTrue();
    }

    @Test
    public void anAnimation_startedProgrammatically_isNotAGesture() {
        mHost.mAnimation.newAnimation(NOT_A_GESTURE);

        assertThat(mHost.mAnimation.isAGesture()).isFalse();
    }

    @Test
    public void anAnimation_startedWithoutSaying_isAGesture() {
        mHost.mAnimation.newAnimation();

        assertThat(mHost.mAnimation.isAGesture()).isTrue();
    }

    @Test
    public void aSmoothScroll_startsAnAnimationThatIsNotAGesture() {
        mHost.layOutCenterSnappingList();

        mHost.mAdapterAnimator.smoothScrollToPosition(SEVENTH_CELL);

        assertThat(mHost.mAdapterAnimator.getAnimation().isAGesture()).isFalse();
    }

    @Test
    public void aFling_startsAnAnimationThatIsAGesture() {
        mHost.layOutCenterSnappingList();

        mHost.mAdapterAnimator.onFling(down(), up(), FLING_VELOCITY, 0f);

        assertThat(mHost.mAdapterAnimator.getAnimation().isAGesture()).isTrue();
    }
}
