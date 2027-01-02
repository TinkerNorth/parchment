// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingGridPatternView;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingGridView;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingListView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AnimationFrameScrollListenerTest extends AnimationFrameSchedulingTestSupport {

    @Test
    public void aDragReleaseSnapAndRest_reportsDraggingThenSettlingThenIdleEachExactlyOnce() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();
        mListView.mGestureListener.onUp();
        idleMainLooper();

        assertThat(firstChild().getLeft()).isEqualTo(100);
        assertThat(listener.mScrollStates)
                .containsExactly(ScrollState.dragging, ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void aFling_reportsDraggingThenSettlingThenIdle() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();
        mListView.mGestureListener.onFling(down(), moveTo(100f), FLING_VELOCITY, 0f);
        mListView.mGestureListener.onUp();
        idleMainLooper();

        assertThat(listener.mScrollStates)
                .containsExactly(ScrollState.dragging, ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void aTapToSnapFromRest_reportsSettlingThenIdleWithoutADragging() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onSingleTapUp(up());
        mListView.mGestureListener.onUp();
        idleMainLooper();

        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void aProgrammaticMoveFromRest_reportsSettlingThenIdleWithoutADragging() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.mGestureListener.setAnimateToDistance(-CELL_SIZE);
        idleMainLooper();

        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void aGestureUnderTheTouchSlop_reportsNothing() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(199f), 1f, 0f);
        mListView.mGestureListener.onUp();
        idleMainLooper();

        assertThat(mListView.mFrameRequests).isEqualTo(0);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void aDragThatEndsOnTheSnapPosition_stillReportsIdle() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(100f), 100f, 0f);
        idleMainLooper();
        assertThat(firstChild().getLeft()).isEqualTo(0);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.dragging);
        mListView.reset();

        mListView.mGestureListener.onUp();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.mFrameRequests).isEqualTo(1);

        idleMainLooper();

        assertThat(listener.mScrollStates).containsExactly(ScrollState.dragging, ScrollState.idle);
    }

    @Test
    public void aFrameThatMovesNothing_reportsNoDisplacement() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.requestAnimationFrame();
        idleMainLooper();

        assertThat(mListView.mFramesRun).isEqualTo(1);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void theSummedDisplacementOfAFling_isTheDistanceTheContentMoved() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        final int before = mListView.mLayoutManager.getViewForPosition(0).getLeft();

        fling();
        idleMainLooper();

        final int after = mListView.mLayoutManager.getViewForPosition(0).getLeft();
        assertThat(after - before).isLessThan(0);
        assertThat(listener.mDisplacementSum).isEqualTo(after - before);
    }

    @Test
    public void aFlingBack_reportsPositiveDisplacementSummingToTheDistanceTheContentMoved() {
        dragForwardAndSettle();
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        final int trackedPosition = mListView.getPositionForView(firstChild());
        final int before = firstChild().getLeft();

        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onFling(down(), moveTo(300f), -FLING_VELOCITY, 0f);
        mListView.mGestureListener.onUp();
        idleMainLooper();

        final int after = mListView.mLayoutManager.getViewForPosition(trackedPosition).getLeft();
        assertThat(after - before).isGreaterThan(0);
        assertThat(listener.mDisplacementSum).isEqualTo(after - before);
    }

    @Test
    public void theCallbacks_runAfterTheFramesLayout_soAListenerSeesTheCellsWhereTheyLanded() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        assertThat(firstChild().getLeft()).isEqualTo(100);

        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();

        assertThat(firstChild().getLeft()).isEqualTo(55);
        assertThat(listener.mFirstChildLeftAtFirstCallback).isEqualTo(55);
    }

    @Test
    public void aFrameWithMovementAndAStateChange_reportsTheDisplacementBeforeTheState() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();

        assertThat(listener.mCalls).containsExactly("scrolled:-45", "state:dragging");
    }

    @Test
    public void aListenerRemovedMidFling_getsNoFurtherCallbacks() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        fling();
        runOneFrame();
        final int callsBeforeRemoval = listener.mCalls.size();
        assertThat(callsBeforeRemoval).isGreaterThan(0);

        mListView.setOnScrollListener(null);
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(listener.mCalls).hasSize(callsBeforeRemoval);
    }

    @Test
    public void aListenerRemovedFromInsideOnScrolled_getsNoStateChangeInThatFrame() {
        final SelfRemovingScrollListener listener = new SelfRemovingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();

        assertThat(listener.mScrolledCalls).isEqualTo(1);
        assertThat(listener.mStateChanges).isEqualTo(0);
    }

    @Test
    public void detachingTheViewMidFling_stopsTheCallbacks() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        fling();
        runOneFrame();
        final int callsBeforeDetach = listener.mCalls.size();
        assertThat(callsBeforeDetach).isGreaterThan(0);

        mContent.removeView(mListView);
        assertThat(mListView.isAttachedToWindow()).isFalse();
        idleMainLooper();

        assertThat(listener.mCalls).hasSize(callsBeforeDetach);
    }

    @Test
    public void aListenerAttachedMidFling_isToldTheCurrentStateOnTheNextFrame() {
        fling();
        runOneFrame();
        final RecordingScrollListener listener = new RecordingScrollListener();

        mListView.setOnScrollListener(listener);
        idleMainLooper();

        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void circularScroll_reportsDraggingThenSettlingThenIdleWithoutEverReachingAnEnd() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout content = new FrameLayout(activity);
        activity.setContentView(content);
        final CountingListView listView =
                (CountingListView)
                        View.inflate(activity, R.layout.counting_circular_list_view, null);
        listView.setAdapter(new FixedSizeAdapter(activity));
        content.addView(listView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        layOut(listView);
        final RecordingScrollListener listener = new RecordingScrollListener();
        listView.setOnScrollListener(listener);
        final View trackedCell = listView.getChildAt(listView.getChildCount() - 1);
        final int trackedPosition = listView.getPositionForView(trackedCell);
        final int before = trackedCell.getLeft();

        listView.mGestureListener.onDown(down());
        listView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();
        listView.mGestureListener.onFling(down(), moveTo(100f), FLING_VELOCITY, 0f);
        listView.mGestureListener.onUp();
        idleMainLooper();

        final int after = listView.mLayoutManager.getViewForPosition(trackedPosition).getLeft();
        assertThat(listener.mScrollStates)
                .containsExactly(ScrollState.dragging, ScrollState.settling, ScrollState.idle);
        assertThat(listener.mDisplacementSum).isEqualTo(after - before);
    }

    @Test
    public void aGridView_reportsTheDragAndTheRestToItsListener() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout content = new FrameLayout(activity);
        activity.setContentView(content);
        final CountingGridView gridView =
                (CountingGridView) View.inflate(activity, R.layout.counting_grid_view, null);
        gridView.setAdapter(new FixedSizeAdapter(activity));
        content.addView(gridView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        layOut(gridView);
        final RecordingScrollListener listener = new RecordingScrollListener();
        gridView.setOnScrollListener(listener);

        final int before = gridView.getChildAt(0).getLeft();

        gridView.mGestureListener.onDown(down());
        gridView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();

        assertThat(gridView.getChildAt(0).getLeft() - before).isEqualTo(-45);
        assertThat(listener.mCalls).containsExactly("scrolled:-45", "state:dragging");

        gridView.mGestureListener.onUp();
        idleMainLooper();

        assertThat(gridView.getChildAt(0).getLeft()).isEqualTo(before);
        assertThat(listener.mScrollStates)
                .containsExactly(ScrollState.dragging, ScrollState.settling, ScrollState.idle);
        assertThat(listener.mDisplacementSum).isEqualTo(0);
    }

    @Test
    public void aGridPatternView_withoutSnapping_reportsTheDragAndTheRestToItsListener() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout content = new FrameLayout(activity);
        activity.setContentView(content);
        final CountingGridPatternView patternView =
                (CountingGridPatternView)
                        View.inflate(activity, R.layout.counting_grid_pattern_view, null);
        final List<GridPatternItemDefinition> itemDefinitions =
                new ArrayList<GridPatternItemDefinition>();
        itemDefinitions.add(new GridPatternItemDefinition(0, 0, 1, 1));
        itemDefinitions.add(new GridPatternItemDefinition(0, 1, 1, 1));
        patternView.addGridPatternGroupDefinition(itemDefinitions);
        patternView.setAdapter(new FixedSizeAdapter(activity));
        content.addView(patternView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        layOut(patternView);
        final RecordingScrollListener listener = new RecordingScrollListener();
        patternView.setOnScrollListener(listener);
        final int before = patternView.getChildAt(0).getLeft();

        patternView.mGestureListener.onDown(down());
        patternView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();
        patternView.mGestureListener.onUp();
        idleMainLooper();

        assertThat(patternView.getChildAt(0).getLeft() - before).isEqualTo(-45);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.dragging, ScrollState.idle);
        assertThat(listener.mDisplacementSum).isEqualTo(-45);
    }

    @Test
    public void aListenerAttachedMidDrag_isToldTheDraggingStateOnTheNextFrame() {
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();
        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.scrolling);
        final RecordingScrollListener listener = new RecordingScrollListener();

        mListView.setOnScrollListener(listener);
        idleMainLooper();

        assertThat(listener.mScrollStates).containsExactly(ScrollState.dragging);
    }

    @Test
    public void aListenerAttachedMidDragAndThenReleased_isToldTheRestOfTheGesture() {
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        idleMainLooper();

        mListView.mGestureListener.onUp();
        idleMainLooper();

        assertThat(listener.mScrollStates)
                .containsExactly(ScrollState.dragging, ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void reAttachingTheSameListenerMidDrag_doesNotReportDraggingTwice() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();
        assertThat(listener.mScrollStates).containsExactly(ScrollState.dragging);

        mListView.setOnScrollListener(listener);
        mListView.mGestureListener.onScroll(down(), moveTo(145f), 10f, 0f);
        idleMainLooper();

        assertThat(listener.mScrollStates).containsExactly(ScrollState.dragging);
    }

    @Test
    public void aListenerReplacedFromInsideACallback_isNotToldTheStateItsPredecessorGot() {
        final RecordingScrollListener replacement = new RecordingScrollListener();
        mListView.setOnScrollListener(new ReplacingScrollListener(replacement));
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();

        mListView.mGestureListener.onScroll(down(), moveTo(145f), 10f, 0f);
        idleMainLooper();

        assertThat(replacement.mCalls).containsExactly("scrolled:-10");
    }

    @Test
    public void aDragReleaseSnapAndRest_withAListener_runsTheSameFramesAsWithout() {
        dragReleaseAndSettle();
        final int framesWithoutAListener = mListView.mFramesRun;
        assertThat(framesWithoutAListener).isGreaterThan(1);

        setup();
        mListView.setOnScrollListener(new RecordingScrollListener());
        dragReleaseAndSettle();

        assertThat(mListView.mFramesRun).isEqualTo(framesWithoutAListener);
    }

    @Test
    public void setSelection_isAJumpAndNotAScroll_soItReportsNoDisplacement() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        final int before = mListView.getPositionForView(firstChild());

        mListView.setSelection(6);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.getPositionForView(firstChild())).isNotEqualTo(before);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void aDataSetChange_isAJumpAndNotAScroll_soItReportsNoDisplacement() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        final ResizableAdapter adapter = new ResizableAdapter(mListView.getContext());
        mListView.setAdapter(adapter);
        measureAndLayout();
        mListView.setOnScrollListener(listener);

        adapter.setCount(2);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.getChildCount()).isEqualTo(2);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void aVerticalDrag_reportsTheDistanceTheCellsMovedDown() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout content = new FrameLayout(activity);
        activity.setContentView(content);
        final CountingListView listView =
                (CountingListView)
                        View.inflate(activity, R.layout.counting_vertical_list_view, null);
        listView.setAdapter(new FixedSizeAdapter(activity));
        content.addView(listView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        layOut(listView);
        final RecordingScrollListener listener = new RecordingScrollListener();
        listView.setOnScrollListener(listener);
        final int before = listView.getChildAt(0).getTop();

        listView.mGestureListener.onDown(down());
        listView.mGestureListener.onScroll(down(), moveDownTo(105f), 0f, 45f);
        idleMainLooper();

        assertThat(listView.getChildAt(0).getTop() - before).isEqualTo(-45);
        assertThat(listener.mCalls).containsExactly("scrolled:-45", "state:dragging");
    }

    @Test
    public void aViewPagerGestureHeldAtItsPage_reportsOnlyTheDistanceTheCellsMoved() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout content = new FrameLayout(activity);
        activity.setContentView(content);
        final CountingListView listView =
                (CountingListView)
                        View.inflate(activity, R.layout.counting_view_pager_list_view, null);
        listView.setAdapter(new FixedSizeAdapter(activity));
        content.addView(listView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        layOut(listView);
        layOut(listView);
        final RecordingScrollListener listener = new RecordingScrollListener();
        listView.setOnScrollListener(listener);
        final int before = listView.getChildAt(0).getLeft();

        listView.mGestureListener.onDown(down());
        listView.mGestureListener.onFling(down(), moveTo(100f), FLING_VELOCITY, 0f);
        listView.mGestureListener.onUp();
        idleMainLooper();

        assertThat(listView.mLayoutManager.getViewForPosition(1).getLeft()).isEqualTo(0);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
        assertThat(listener.mDisplacementSum).isEqualTo(before - CELL_SIZE);
    }

    @Test
    public void firstFlingFrameReportsTheDistanceActuallyMovedSinceTheFlingStarted() {
        fling();
        final int before = firstChild().getLeft();
        final int frameMillis = 16;
        ShadowSystemClock.advanceBy(Duration.ofMillis(frameMillis));
        measureAndLayout();

        final int pixels = Math.abs(firstChild().getLeft() - before);
        assertThat(pixels).isPositive();
        assertThat(mListView.mLastVelocity).isEqualTo(pixels * 1000f / frameMillis);
    }

    @Test
    public void smoothScrollReportsPositiveContentVelocityDuringMotionAndClearsItOnRest() {
        mListView.smoothScrollToPosition(SEVENTH_CELL);
        idleMainLooper();
        assertThat(mListView.mPeakVelocity).isPositive();
        assertThat(mListView.mLastVelocity).isZero();
    }

    @Test
    public void nativeFlingReportsPositiveContentVelocityInBothDirections() {
        mListView.setSelection(SEVENTH_CELL);
        idleMainLooper();
        fling(mListView);
        idleMainLooper();
        assertThat(mListView.mPeakVelocity).isPositive();
        assertThat(mListView.mLastVelocity).isZero();
        mListView.mPeakVelocity = 0;
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onFling(down(), moveTo(100f), -FLING_VELOCITY, 0f);
        mListView.mGestureListener.onUp();
        idleMainLooper();
        assertThat(mListView.mPeakVelocity).isPositive();
        assertThat(mListView.mLastVelocity).isZero();
    }

    private void dragReleaseAndSettle() {
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();
        mListView.mGestureListener.onUp();
        idleMainLooper();
    }

    private void dragForwardAndSettle() {
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(-100f), 300f, 0f);
        idleMainLooper();
        mListView.mGestureListener.onUp();
        idleMainLooper();
    }

    private static MotionEvent up() {
        return MotionEvent.obtain(0, 50, MotionEvent.ACTION_UP, 200f, 150f, 0);
    }

    private static MotionEvent moveDownTo(final float y) {
        return MotionEvent.obtain(0, 10, MotionEvent.ACTION_MOVE, 200f, y, 0);
    }

    private static final class SelfRemovingScrollListener implements OnScrollListener {
        int mScrolledCalls;
        int mStateChanges;

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            mScrolledCalls++;
            view.setOnScrollListener(null);
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
            mStateChanges++;
        }
    }

    private static final class ReplacingScrollListener implements OnScrollListener {
        private final OnScrollListener mReplacement;

        ReplacingScrollListener(final OnScrollListener replacement) {
            mReplacement = replacement;
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {}

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
            view.setOnScrollListener(mReplacement);
        }
    }
}
