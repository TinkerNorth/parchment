// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AnimationFrameTouchAndNestedDragTest extends AnimationFrameSchedulingTestSupport {

    @Test
    public void touchMovesApplyOnlyTravelBeyondSlopAndReverseBeforeAnyAnimationFrame() {
        final int slop = ViewConfiguration.get(mListView.getContext()).getScaledTouchSlop();
        final View tracked = firstChild();
        final int start = tracked.getLeft();
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        final int down = 200;
        touch(mListView, MotionEvent.ACTION_DOWN, down, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, down - slop, 150);
        assertThat(tracked.getLeft()).isEqualTo(start);
        touch(mListView, MotionEvent.ACTION_MOVE, down - slop - 4, 150);
        assertThat(tracked.getLeft()).isEqualTo(start - 4);
        touch(mListView, MotionEvent.ACTION_MOVE, down - slop - 14, 150);
        assertThat(tracked.getLeft()).isEqualTo(start - 14);
        touch(mListView, MotionEvent.ACTION_MOVE, down - slop - 2, 150);
        assertThat(tracked.getLeft()).isEqualTo(start - 2);
        assertThat(listener.mDisplacements).containsExactly(-4, -10, 12);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.dragging);
        assertThat(mListView.mFrameRequests).isZero();
        assertThat(mListView.mFramesRun).isZero();
        touch(mListView, MotionEvent.ACTION_CANCEL, down - slop - 2, 150);
        idleMainLooper();
        assertThat(tracked.getLeft()).isEqualTo(start);
        assertThat(listener.mScrollStates)
                .containsExactly(ScrollState.dragging, ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void aVerticalTouchSubtractsSlopInTheOppositeDirectionOncePerGesture() {
        final CountingListView list = countingListView(R.layout.counting_vertical_list_view);
        list.setSelection(4);
        layOut(list);
        final int slop = ViewConfiguration.get(list.getContext()).getScaledTouchSlop();
        final View tracked = list.getSelectedView();
        final int top = tracked.getTop();
        touch(list, MotionEvent.ACTION_DOWN, 150, 100);
        touch(list, MotionEvent.ACTION_MOVE, 150, 100 + slop + 5);
        assertThat(tracked.getTop()).isEqualTo(top + 5);
        touch(list, MotionEvent.ACTION_CANCEL, 150, 100 + slop + 5);
        idleMainLooper();
        final int settled = tracked.getTop();
        touch(list, MotionEvent.ACTION_DOWN, 150, 150);
        touch(list, MotionEvent.ACTION_MOVE, 150, 150 - slop - 6);
        assertThat(tracked.getTop()).isEqualTo(settled - 6);
    }

    @Test
    public void aTouchMoveWithARequestedChildResizeUsesItsNewSize() {
        final View first = firstChild();
        final View next = mListView.getChildAt(1);
        final int slop = ViewConfiguration.get(mListView.getContext()).getScaledTouchSlop();
        touch(mListView, MotionEvent.ACTION_DOWN, 200, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, 200 - slop - 10, 150);
        final int before = first.getLeft();
        first.setLayoutParams(new ViewGroup.LayoutParams(CELL_SIZE + 12, CELL_SIZE));
        assertThat(mListView.isLayoutRequested()).isTrue();
        touch(mListView, MotionEvent.ACTION_MOVE, 200 - slop - 20, 150);
        assertThat(first.getLeft()).isEqualTo(before - 10);
        assertThat(first.getWidth()).isEqualTo(CELL_SIZE + 12);
        assertThat(next.getLeft()).isEqualTo(first.getRight());
    }

    @Test
    public void aNestedParentReceivesFullFirstTravelAndOnlyTheChildsOwnDisplacement() {
        mContent.removeView(mListView);
        final TouchParent parent = new TouchParent(mListView.getContext());
        mContent.addView(parent, VIEW_SIZE, VIEW_SIZE);
        parent.addView(mListView, VIEW_SIZE, VIEW_SIZE);
        measureAndLayout();
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.reset();
        touch(mListView, MotionEvent.ACTION_DOWN, 200, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, 150, 150);
        assertThat(parent.mOffered).containsExactly(50);
        assertThat(parent.mChild).containsExactly(43);
        assertThat(parent.mRemainders).containsExactly(0);
        touch(mListView, MotionEvent.ACTION_MOVE, 180, 150);
        assertThat(parent.mOffered).containsExactly(50, -30);
        assertThat(parent.mChild).containsExactly(43, -23);
        assertThat(parent.mRemainders).containsExactly(0, 0);
        assertThat(listener.mDisplacements).containsExactly(-43, 23);
        assertThat(mListView.mFrameRequests).isZero();
        touch(mListView, MotionEvent.ACTION_CANCEL, 180, 150);
        assertThat(mListView.hasNestedScrollingParent()).isFalse();
    }

    @Test
    public void aReentrantScrollListenerCannotReplaceTheDisplacementReportedToTheNestedParent() {
        mContent.removeView(mListView);
        final TouchParent parent = new TouchParent(mListView.getContext());
        mContent.addView(parent, VIEW_SIZE, VIEW_SIZE);
        parent.addView(mListView, VIEW_SIZE, VIEW_SIZE);
        measureAndLayout();
        mListView.setOnScrollListener(new ScrollAgain());
        touch(mListView, MotionEvent.ACTION_DOWN, 200, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, 150, 150);
        assertThat(parent.mChild).containsExactly(43);
        assertThat(parent.mRemainders).containsExactly(0);
    }

    @Test
    public void aParentCancellingDuringPreScrollLeavesNoChildMovementOrNewDragState() {
        mContent.removeView(mListView);
        final TouchParent parent = new TouchParent(mListView.getContext());
        parent.mCancelDuringPre = true;
        mContent.addView(parent, VIEW_SIZE, VIEW_SIZE);
        parent.addView(mListView, VIEW_SIZE, VIEW_SIZE);
        measureAndLayout();
        final int before = firstChild().getLeft();
        touch(mListView, MotionEvent.ACTION_DOWN, 200, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, 150, 150);
        assertThat(firstChild().getLeft()).isEqualTo(before);
        assertThat(parent.mChild).isEmpty();
        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.hasNestedScrollingParent()).isFalse();
    }

    @Test
    public void replacingTheTouchDuringLayoutDoesNotSendOldTravelToTheNewStream() {
        final TouchParent parent = attachTouchParent();
        mListView.setOnScrollListener(new RestartTouch());
        touch(mListView, MotionEvent.ACTION_DOWN, 200, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, 150, 150);
        assertThat(parent.mOffered).containsExactly(50);
        assertThat(parent.mChild).isEmpty();
        touch(mListView, MotionEvent.ACTION_MOVE, 250, 150);
        assertThat(parent.mOffered).containsExactly(50, 30);
        assertThat(parent.mChild).containsExactly(23);
    }

    @Test
    public void anUnhandledMoveReturningAfterANewDragCannotMoveThatNewDrag() {
        final TouchParent parent = attachTouchParent();
        parent.mRestartDuringPre = true;
        mListView.mDetector.mReturnUnhandled = true;
        touch(mListView, MotionEvent.ACTION_DOWN, 200, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, 150, 150);
        assertThat(parent.mOffered).containsExactly(50, 30);
        assertThat(parent.mChild).containsExactly(23);
    }

    @Test
    public void oldPreScrollWindowOffsetLeavesReplacementMovesInTheirOwnCoordinates() {
        assertRestartedCoordinates(true);
    }

    @Test
    public void oldPostScrollWindowOffsetLeavesReplacementMovesInTheirOwnCoordinates() {
        assertRestartedCoordinates(false);
    }

    @Test
    public void directDragUpdatesAccessibilityActionsAndRecycledItemIndicesBeforeDrawing() {
        final CountingListView view = withinContentListView();
        final AccessibilityNodeInfo.AccessibilityAction forward =
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD;
        final AccessibilityNodeInfo.AccessibilityAction backward =
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD;
        assertThat(view.createAccessibilityNodeInfo().getActionList()).doesNotContain(backward);
        touch(view, MotionEvent.ACTION_DOWN, 200, 150);
        for (int move = 1; move <= 8; move++) {
            touch(view, MotionEvent.ACTION_MOVE, 200 - move * 100, 150);
        }
        assertThat(view.createAccessibilityNodeInfo().getActionList())
                .contains(backward)
                .doesNotContain(forward);
        final View last = view.getChildAt(view.getChildCount() - 1);
        final AccessibilityNodeInfo item = last.createAccessibilityNodeInfo();
        assertThat(item.getCollectionItemInfo().getColumnIndex()).isEqualTo(LAST_CELL);
        touch(view, MotionEvent.ACTION_MOVE, -500, 150);
        assertThat(view.createAccessibilityNodeInfo().getActionList()).contains(forward, backward);
    }

    @Test
    public void aClickableChildKeepsItsTapAndLosesItsClickWhenTheViewTakesTheDrag() {
        final View child = firstChild();
        final CountClicks clicks = new CountClicks();
        child.setOnClickListener(clicks);
        final int x = child.getLeft() + CELL_SIZE / 2;
        touch(mListView, MotionEvent.ACTION_DOWN, x, 150);
        touch(mListView, MotionEvent.ACTION_UP, x, 150);
        idleMainLooper();
        assertThat(clicks.mCount).isOne();
        touch(mListView, MotionEvent.ACTION_DOWN, x, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, x - 60, 150);
        touch(mListView, MotionEvent.ACTION_UP, x - 60, 150);
        idleMainLooper();
        assertThat(clicks.mCount).isOne();
    }

    private static final class RestartTouch implements OnScrollListener {
        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            view.setOnScrollListener(null);
            final CountingListView list = (CountingListView) view;
            touch(list, MotionEvent.ACTION_CANCEL, 150, 150);
            touch(list, MotionEvent.ACTION_DOWN, 280, 150);
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {}
    }

    private static final class ScrollAgain implements OnScrollListener {
        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            view.setOnScrollListener(null);
            view.scrollForInput(-5);
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {}
    }

    private void assertRestartedCoordinates(final boolean duringPreScroll) {
        final TouchParent parent = new TouchParent(mListView.getContext());
        mContent.removeView(mListView);
        mContent.addView(parent, VIEW_SIZE, VIEW_SIZE);
        parent.addView(mListView, VIEW_SIZE, VIEW_SIZE);
        measureAndLayout();
        parent.mOffsetBeforeRestart = duringPreScroll;
        parent.mOffsetAfterRestart = !duringPreScroll;
        touch(mListView, MotionEvent.ACTION_DOWN, 200, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, 150, 150);
        parent.mOffered.clear();
        touch(mListView, MotionEvent.ACTION_MOVE, 240, 150);
        assertThat(parent.mOffered).containsExactly(10);
    }

    private static final class CountClicks implements View.OnClickListener {
        int mCount;

        @Override
        public void onClick(final View view) {
            mCount++;
        }
    }
}
