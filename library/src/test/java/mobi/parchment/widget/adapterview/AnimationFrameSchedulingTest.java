// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.gridview.Group;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.assertj.core.api.Condition;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
public class AnimationFrameSchedulingTest {

    private static final int VIEW_SIZE = 300;
    private static final int CELL_SIZE = 100;
    private static final int ADAPTER_SIZE = 10;
    private static final float FLING_VELOCITY = -1000f;
    private static final int FIRST_CELL = 0;
    private static final int SECOND_CELL = 1;
    private static final int THIRD_CELL = 2;
    private static final int SEVENTH_CELL = 6;
    private static final int LAST_CELL = ADAPTER_SIZE - 1;
    private static final int CENTRED_CELL_START = (VIEW_SIZE - CELL_SIZE) / 2;
    private static final int TWO_CELLS_OF_MOVEMENT = 2 * CELL_SIZE;
    private static final int FRAMES_INTO_THE_FLING = 3;
    private static final int SHRUNK_ADAPTER_SIZE = 8;
    private static final int EMPTY_ADAPTER = 0;
    private static final long A_LATE_FRAME = 5000;
    private static final int A_LONG_ADAPTER = 30;
    private static final int A_CELL_FAR_DOWN_THE_LIST = 20;
    private static final int FOURTH_CELL = 3;
    private static final int FIFTH_CELL = 4;
    private static final int TWO_CELLS = 2;
    private static final int START_OF_THE_VIEW = 0;
    private static final List<Integer> A_DRAG_JUMP_DRAG_AND_RELEASE =
            Arrays.asList(-45, -20, -14, -11, -6, -4);

    private FrameLayout mContent;
    private CountingListView mListView;

    @Before
    public void setup() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mContent = new FrameLayout(activity);
        activity.setContentView(mContent);
        mListView = (CountingListView) View.inflate(activity, R.layout.counting_list_view, null);
        mListView.setAdapter(new FixedSizeAdapter(activity));
        mContent.addView(mListView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        assertThat(mListView.isAttachedToWindow()).isTrue();
        measureAndLayout();
        mListView.reset();
    }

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

    private TouchParent attachTouchParent() {
        mContent.removeView(mListView);
        final TouchParent parent = new TouchParent(mListView.getContext());
        mContent.addView(parent, VIEW_SIZE, VIEW_SIZE);
        parent.addView(mListView, VIEW_SIZE, VIEW_SIZE);
        measureAndLayout();
        return parent;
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

    private static final class ReportingDetector extends AdapterViewGestureDetector {
        boolean mReturnUnhandled;

        ReportingDetector(final Context context, final ChildTouchGestureListener listener) {
            super(context, listener);
        }

        @Override
        public boolean onTouchEvent(final MotionEvent event) {
            final boolean unhandled =
                    mReturnUnhandled && event.getActionMasked() == MotionEvent.ACTION_MOVE;
            if (unhandled) mReturnUnhandled = false;
            final boolean handled = super.onTouchEvent(event);
            return !unhandled && handled;
        }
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

    @Test
    public void oldPreScrollWindowOffsetLeavesReplacementMovesInTheirOwnCoordinates() {
        assertRestartedCoordinates(true);
    }

    @Test
    public void oldPostScrollWindowOffsetLeavesReplacementMovesInTheirOwnCoordinates() {
        assertRestartedCoordinates(false);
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

    private static final class TouchParent extends FrameLayout {
        private boolean mOffsetBeforeRestart;
        private boolean mOffsetAfterRestart;

        private boolean mCancelDuringPre;
        private boolean mRestartDuringPre;
        final List<Integer> mOffered = new ArrayList<>();
        final List<Integer> mChild = new ArrayList<>();
        final List<Integer> mRemainders = new ArrayList<>();

        TouchParent(final Context context) {
            super(context);
        }

        private void moveThenRestart(final View target) {
            target.offsetLeftAndRight(35);
            final CountingListView list = (CountingListView) target;
            touch(list, MotionEvent.ACTION_CANCEL, 150, 150);
            touch(list, MotionEvent.ACTION_DOWN, 280, 150);
            touch(list, MotionEvent.ACTION_MOVE, 250, 150);
        }

        @Override
        public boolean onStartNestedScroll(final View child, final View target, final int axes) {
            return axes == View.SCROLL_AXIS_HORIZONTAL;
        }

        @Override
        public void onNestedPreScroll(
                final View target, final int dx, final int dy, final int[] consumed) {
            mOffered.add(dx);
            if (mOffsetBeforeRestart) {
                mOffsetBeforeRestart = false;
                moveThenRestart(target);
            }
            if (mRestartDuringPre) {
                mRestartDuringPre = false;
                final CountingListView list = (CountingListView) target;
                touch(list, MotionEvent.ACTION_CANCEL, 150, 150);
                touch(list, MotionEvent.ACTION_DOWN, 280, 150);
                touch(list, MotionEvent.ACTION_MOVE, 250, 150);
            }
            if (mCancelDuringPre)
                touch((CountingListView) target, MotionEvent.ACTION_CANCEL, 150, 150);
            consumed[0] = Integer.signum(dx) * Math.min(7, Math.abs(dx));
        }

        @Override
        public void onNestedScroll(
                final View target,
                final int dx,
                final int dy,
                final int remainingX,
                final int remainingY) {
            mChild.add(dx);
            if (mOffsetAfterRestart) {
                mOffsetAfterRestart = false;
                moveThenRestart(target);
            }
            mRemainders.add(remainingX);
        }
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

    private static final class CountClicks implements View.OnClickListener {
        int mCount;

        @Override
        public void onClick(final View view) {
            mCount++;
        }
    }

    private static void touch(
            final CountingListView list, final int action, final int x, final int y) {
        final MotionEvent event = MotionEvent.obtain(0, 16, action, x, y, 0);
        try {
            assertThat(list.dispatchTouchEvent(event)).isTrue();
        } finally {
            event.recycle();
        }
    }

    @Test
    public void aFlingOffersMotionAfterFingerUpAndTheParentCanConsumeAllOfIt() {
        final SettlingParent parent = new SettlingParent();
        mListView.setNestedFlingConnection(parent);
        fling();
        idleMainLooper();
        assertThat(parent.mAxis).isEqualTo(View.SCROLL_AXIS_HORIZONTAL);
        assertThat(parent.mDistances).isGreaterThan(0);
        assertThat(parent.mChild).isZero();
        assertThat(parent.mRemainders).isZero();
        assertThat(parent.mStops).isOne();
        assertThat(firstChild().getLeft()).isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void aCollapsingParentCanTakeMoreThanOneFlingFramePastTheFiniteEdge() {
        final SettlingParent parent = new SettlingParent();
        parent.mConsumeBefore = false;
        mListView.setNestedFlingConnection(parent);
        mListView.mGestureListener.onFling(down(), moveTo(100f), -12_000f, 0f);
        mListView.mGestureListener.onUp();
        idleMainLooper();
        assertThat(parent.mChild).isEqualTo((ADAPTER_SIZE - 1) * CELL_SIZE);
        assertThat(parent.mRemainderFrames).isGreaterThan(1);
        assertThat(parent.mRemainders).isEqualTo(parent.mDistances - parent.mChild);
        assertThat(parent.mStops).isOne();
    }

    @Test
    public void aFlingPastTheWholeWindowOffersOnlyTravelBeyondTheEndpointToTheParent() {
        final SettlingParent parent = new SettlingParent();
        parent.mConsumeBefore = false;
        mListView.setNestedFlingConnection(parent);
        mListView.mGestureListener.onFling(down(), moveTo(100f), -12_000f, 0f);
        mListView.mGestureListener.onUp();
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        idleMainLooper();

        assertThat(parent.mChild).isEqualTo((ADAPTER_SIZE - 1) * CELL_SIZE);
        assertThat(parent.mRemainderFrames).isOne();
        assertThat(parent.mRemainders).isEqualTo(parent.mDistances - parent.mChild);
        assertThat(parent.mStops).isOne();
    }

    @Test
    public void aSaturatedNegativeFlingStillOffersPositiveScrollToTheParent() {
        final SettlingParent parent = new SettlingParent();
        parent.mConsumeBefore = false;
        mListView.setNestedFlingConnection(parent);
        fling();
        mListView.mGestureListener.scrollAnimator().setFinalOffset(Integer.MIN_VALUE);
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        idleMainLooper();

        assertThat(parent.mDistances).isEqualTo(Integer.MAX_VALUE);
        assertThat(parent.mChild).isEqualTo((ADAPTER_SIZE - 1) * CELL_SIZE);
        assertThat(parent.mRemainders).isEqualTo(Integer.MAX_VALUE - parent.mChild);
        assertThat(parent.mStops).isOne();
    }

    @Test
    public void aDragPastBothEndpointsConsumesTravelWithoutReportingJumpsAsScrolls() {
        final TouchParent parent = attachTouchParent();
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        touch(mListView, MotionEvent.ACTION_DOWN, 200, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, -1800, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, 200, 150);

        final int travel = (ADAPTER_SIZE - 1) * CELL_SIZE;
        assertThat(parent.mChild).containsExactly(travel, -travel);
        assertThat(parent.mRemainders).containsExactly(2000 - 7 - travel, -2000 + 7 + travel);
        assertThat(listener.mDisplacements).isEmpty();
        touch(mListView, MotionEvent.ACTION_CANCEL, 200, 150);
    }

    @Test
    public void offscreenPointerCoordinatesKeepNestedScrollTravelInTheRightDirection() {
        final TouchParent parent = attachTouchParent();
        touch(mListView, MotionEvent.ACTION_DOWN, 200, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, 150, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, Integer.MIN_VALUE, 150);
        assertThat(mListView.getLastVisiblePosition()).isEqualTo(LAST_CELL);
        touch(mListView, MotionEvent.ACTION_MOVE, Integer.MAX_VALUE, 150);
        assertThat(mListView.getFirstVisiblePosition()).isEqualTo(FIRST_CELL);

        final int travel = (ADAPTER_SIZE - 1) * CELL_SIZE;
        assertThat(parent.mChild).containsExactly(43, travel - 43, -travel);
        assertThat(parent.mRemainders.get(1)).isPositive();
        assertThat(parent.mRemainders.get(2)).isNegative();
        touch(mListView, MotionEvent.ACTION_CANCEL, 200, 150);
    }

    @Test
    public void offscreenPointerCoordinatesKeepTheStandaloneViewportPopulated() {
        mListView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        touch(mListView, MotionEvent.ACTION_DOWN, 200, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, 150, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, Integer.MIN_VALUE, 150);
        assertThat(mListView.getLastVisiblePosition()).isEqualTo(LAST_CELL);
        touch(mListView, MotionEvent.ACTION_MOVE, Integer.MAX_VALUE, 150);
        assertThat(mListView.getFirstVisiblePosition()).isEqualTo(FIRST_CELL);
        assertThat(firstChild().getLeft()).isEqualTo(CENTRED_CELL_START);
        touch(mListView, MotionEvent.ACTION_CANCEL, 200, 150);
    }

    @Test
    public void aPixelScrollFromFlingPreScrollIsAppliedOnlyOnce() {
        final SettlingParent parent = new SettlingParent();
        parent.mBefore = () -> assertThat(mListView.scrollByPixels(10)).isEqualTo(10);
        mListView.setNestedFlingConnection(parent);
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        fling();
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        idleMainLooper();

        assertThat(parent.mStops).isOne();
        assertThat(listener.mDisplacements).containsExactly(-10);
        assertThat(firstChild().getLeft()).isEqualTo(CENTRED_CELL_START - 10);
    }

    @Test
    public void aNewTouchFromFlingPreScrollCancelsTheOldStep() {
        final SettlingParent parent = new SettlingParent();
        parent.mBefore = () -> touch(mListView, MotionEvent.ACTION_DOWN, 200, 150);
        mListView.setNestedFlingConnection(parent);
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        fling();
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        idleMainLooper();

        assertThat(parent.mStops).isOne();
        assertThat(listener.mDisplacements).isEmpty();
        assertThat(firstChild().getLeft()).isEqualTo(CENTRED_CELL_START);
        touch(mListView, MotionEvent.ACTION_CANCEL, 200, 150);
    }

    @Test
    public void publicStopEndsTheNonTouchParentOnceAndPreventsFurtherMotion() {
        final SettlingParent parent = new SettlingParent();
        mListView.setNestedFlingConnection(parent);
        fling();
        runFrames(3);
        final int before = parent.mDistances;
        assertThat(before).isPositive();
        mListView.stopScroll();
        mListView.stopScroll();
        idleMainLooper();
        assertThat(parent.mDistances).isEqualTo(before);
        assertThat(parent.mStops).isOne();
        assertThat(mListView.getScrollItemState().getScrollState()).isEqualTo(ScrollState.idle);
    }

    @Test
    public void aNewTouchStopsTheNonTouchSessionImmediately() {
        final SettlingParent parent = new SettlingParent();
        mListView.setNestedFlingConnection(parent);
        fling();
        runFrames(3);
        assertThat(parent.mDistances).isPositive();
        mListView.mGestureListener.onDown(down());
        assertThat(parent.mStops).isOne();
        final int before = parent.mDistances;
        idleMainLooper();
        assertThat(parent.mDistances).isEqualTo(before);
        assertThat(parent.mStops).isOne();
    }

    @Test
    public void disablingNestedScrollingStopsTheFlingSessionAndAProgrammaticSeekNeverRestartsIt() {
        final SettlingParent parent = new SettlingParent();
        mListView.setNestedFlingConnection(parent);
        fling();
        runFrames(3);
        mListView.setNestedScrollingEnabled(false);
        assertThat(parent.mStops).isOne();
        idleMainLooper();
        mListView.setNestedScrollingEnabled(true);
        mListView.smoothScrollToPosition(0);
        idleMainLooper();
        assertThat(parent.mStarts).isOne();
    }

    @Test
    public void detachingDuringAFlingStopsTheNestedParentExactlyOnce() {
        final SettlingParent parent = new SettlingParent();
        mListView.setNestedFlingConnection(parent);
        fling();
        runFrames(3);
        mContent.removeView(mListView);
        assertThat(parent.mStops).isOne();
        mContent.addView(mListView);
        idleMainLooper();
        assertThat(parent.mStarts).isOne();
        assertThat(parent.mStops).isOne();
    }

    @Test
    public void aParentThatDeclinesReceivesNoMoreFlingCalls() {
        final SettlingParent parent = new SettlingParent();
        parent.mAccept = false;
        mListView.setNestedFlingConnection(parent);
        fling();
        idleMainLooper();
        assertThat(parent.mStarts).isOne();
        assertThat(parent.mStops).isZero();
        assertThat(parent.mDistances).isZero();
        assertThat(mListView.getChildAt(2).getLeft()).isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void replacingTheConnectionDuringStartBalancesTheAcceptingParentOnly() {
        final SettlingParent original = new SettlingParent();
        final SettlingParent replacement = new SettlingParent();
        original.mList = mListView;
        original.mReplacement = replacement;
        mListView.setNestedFlingConnection(original);
        fling();
        assertThat(original.mStops).isOne();
        idleMainLooper();
        assertThat(original.mDistances).isZero();
        assertThat(replacement.mStarts).isZero();
        assertThat(replacement.mDistances).isZero();
        assertThat(replacement.mStops).isZero();
    }

    @Test
    public void disablingNestedScrollingDuringStartClosesTheAcceptedSession() {
        final SettlingParent original = new SettlingParent();
        original.mList = mListView;
        mListView.setNestedFlingConnection(original);
        fling();
        assertThat(original.mStops).isOne();
        idleMainLooper();
        assertThat(original.mDistances).isZero();
        assertThat(original.mStops).isOne();
    }

    @Test
    public void removingTheConnectionDuringStartClosesTheAcceptedSession() {
        final SettlingParent original = new SettlingParent();
        original.mRemove = true;
        original.mList = mListView;
        mListView.setNestedFlingConnection(original);
        fling();
        assertThat(original.mStops).isOne();
        idleMainLooper();
        assertThat(original.mDistances).isZero();
    }

    @Test
    public void cancellingFromFlingPreScrollDoesNotConsumeOrOpenAFrame() {
        final NestedDrag drag = new NestedDrag(mListView, false);
        final CancellingFling parent = new CancellingFling(drag, true);
        drag.setFlingConnection(parent);
        assertThat(drag.startFling()).isTrue();
        final Animation frame = new Animation();
        frame.setDisplacement(-17);
        final NestedDrag.Fling session = drag.beforeFlingLayout(frame, true);
        assertThat(drag.afterFlingLayout(session, 17, -5, 600, -17.0)).isFalse();
        assertThat(frame.getDisplacement()).isEqualTo(-17);
        assertThat(drag.deferFlingStop()).isFalse();
        assertThat(parent.mStops).isOne();
    }

    @Test
    public void cancellingFromFlingPostScrollDoesNotStopTheChildWithTheOldRemainder() {
        final NestedDrag drag = new NestedDrag(mListView, false);
        final CancellingFling parent = new CancellingFling(drag, false);
        drag.setFlingConnection(parent);
        assertThat(drag.startFling()).isTrue();
        final Animation frame = new Animation();
        frame.setDisplacement(-17);
        final NestedDrag.Fling session = drag.beforeFlingLayout(frame, true);
        assertThat(drag.afterFlingLayout(session, 17, -5, 600, -17.0)).isFalse();
        assertThat(parent.mStops).isOne();
    }

    private static final class CancellingFling implements NestedFlingConnection {
        private final NestedDrag mDrag;
        private final boolean mPre;
        int mStops;

        CancellingFling(final NestedDrag drag, final boolean pre) {
            mDrag = drag;
            mPre = pre;
        }

        @Override
        public boolean start(final int axis) {
            return true;
        }

        @Override
        public int preScroll(final int distance) {
            if (!mPre) return 0;
            mDrag.stopFling();
            return distance;
        }

        @Override
        public int scroll(final int consumed, final int unconsumed) {
            mDrag.stopFling();
            return 0;
        }

        @Override
        public void stop() {
            mStops++;
        }
    }

    private static final class SettlingParent implements NestedFlingConnection {
        private CountingListView mList;
        private SettlingParent mReplacement;
        private boolean mRemove;
        private int mStarts;
        private int mStops;
        private int mAxis;
        private int mDistances;
        private int mChild;
        private int mRemainders;
        private int mRemainderFrames;
        private boolean mConsumeBefore = true;
        private Runnable mBefore;
        private boolean mAccept = true;

        @Override
        public boolean start(final int axis) {
            mStarts++;
            mAxis = axis;
            if (mList != null) {
                if (mRemove || mReplacement != null) mList.setNestedFlingConnection(mReplacement);
                else mList.setNestedScrollingEnabled(false);
            }
            return mAccept;
        }

        @Override
        public int preScroll(final int distance) {
            mDistances += distance;
            if (mBefore != null) mBefore.run();
            return mConsumeBefore ? distance : 0;
        }

        @Override
        public int scroll(final int consumed, final int unconsumed) {
            mChild += consumed;
            mRemainders += unconsumed;
            if (unconsumed != 0) mRemainderFrames++;
            return unconsumed;
        }

        @Override
        public void stop() {
            mStops++;
        }
    }

    private void measureAndLayout() {
        final int measureSpec =
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY);
        mListView.forceLayout();
        mListView.measure(measureSpec, measureSpec);
        mListView.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
    }

    private void idleMainLooper() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private View firstChild() {
        return mListView.getChildAt(0);
    }

    @Test
    public void prefetchUsesTheEarlierOfThePreferredDeadlineAndTheReservedNextCallback() {
        final long start = 1_000_000_000L;
        // 100 Hz => 10 ms interval, margin = min(1 ms, 2.5 ms) = 1 ms.
        assertThat(AdjacentPrefetch.deadline(start, 100f, start + 3_000_000L))
                .isEqualTo(start + 2_000_000L);
        assertThat(AdjacentPrefetch.deadline(start, 100f, start + 20_000_000L))
                .isEqualTo(start + 9_000_000L);
        assertThat(AdjacentPrefetch.deadline(start, 100f, Long.MAX_VALUE))
                .isEqualTo(start + 9_000_000L);
        assertThat(AdjacentPrefetch.deadline(start, 100f, 0L)).isEqualTo(start + 9_000_000L);
        // Unpopulated placeholder deadline <= frameTime falls back to interval - margin.
        assertThat(AdjacentPrefetch.deadline(start, 100f, 10L)).isEqualTo(start + 9_000_000L);
        // Tight real deadline inside render margin yields a deadline before frameTime (no budget).
        assertThat(AdjacentPrefetch.deadline(start, 100f, start + 500_000L))
                .isEqualTo(start - 500_000L);
        // 240 Hz => 4_166_666 ns interval, interval/4 = 1_041_666 ns -> margin stays 1 ms.
        final long interval240 = (long) (1_000_000_000L / 240.0);
        assertThat(AdjacentPrefetch.deadline(start, 240f, start + 3_000_000L))
                .isEqualTo(start + 2_000_000L);
        assertThat(AdjacentPrefetch.deadline(start, 240f, Long.MAX_VALUE))
                .isEqualTo(start + interval240 - AdjacentPrefetch.RENDER_MARGIN_NANOS);
        // Ultra-high refresh (400 Hz => 2.5 ms interval): margin clamps to interval / 4 = 625 us.
        assertThat(AdjacentPrefetch.deadline(start, 400f, start + 1_500_000L))
                .isEqualTo(start + 875_000L);
        assertThat(AdjacentPrefetch.deadline(start, 400f, Long.MAX_VALUE))
                .isEqualTo(start + 1_875_000L);
        assertThat(AdjacentPrefetch.deadline(start, 0f, Long.MAX_VALUE)).isZero();
        assertThat(AdjacentPrefetch.deadline(start, Float.NaN, Long.MAX_VALUE)).isZero();
        assertThat(AdjacentPrefetch.deadline(start, Float.POSITIVE_INFINITY, Long.MAX_VALUE))
                .isZero();
    }

    @Test
    public void firstLayout_centersTheFirstCell() {
        assertThat(mListView.getChildCount()).isGreaterThan(0);
        assertThat(firstChild().getLeft()).isEqualTo(100);
    }

    @Test
    public void requestAnimationFrame_runsTheFrameOnTheNextLooperPassNotSynchronously() {
        mListView.requestAnimationFrame();

        assertThat(mListView.mFramesRun).isEqualTo(0);

        idleMainLooper();

        assertThat(mListView.mFramesRun).isEqualTo(1);
        assertThat(mListView.mLayoutRequests).isEqualTo(0);
        assertThat(mListView.mLayoutPasses).isEqualTo(0);
    }

    @Test
    public void aFrame_movesTheCellsWithoutALayoutPass() {
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);

        idleMainLooper();

        assertThat(firstChild().getLeft()).isEqualTo(55);
        assertThat(mListView.mFramesRun).isEqualTo(1);
        assertThat(mListView.mLayoutPasses).isEqualTo(0);
        assertThat(mListView.mLayoutRequests).isEqualTo(0);
        assertThat(mListView.isLayoutRequested()).isFalse();
    }

    @Test
    public void aFling_runsToRestOnAnimationFramesWithoutLayoutPasses() {
        fling();

        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.mFramesRun).isGreaterThan(1);
        assertThat(mListView.mLayoutPasses).isEqualTo(0);
        assertThat(mListView.mLayoutRequests).isEqualTo(0);
        assertThat(mListView.getChildAt(2).getLeft()).isEqualTo(100);
    }

    @Test
    public void aFrame_whileALayoutIsPending_leavesTheWorkToTheLayoutPass() {
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        mListView.requestLayout();
        assertThat(mListView.mLayoutRequests).isEqualTo(1);

        idleMainLooper();

        assertThat(firstChild().getLeft()).isEqualTo(55);
        assertThat(mListView.mFramesRun).isEqualTo(1);
        assertThat(mListView.mLayoutPasses).isEqualTo(1);
        assertThat(mListView.mLayoutRequests).isEqualTo(1);
    }

    @Test
    public void requestAnimationFrame_twiceBeforeTheFrame_runsOneFrame() {
        mListView.requestAnimationFrame();
        mListView.requestAnimationFrame();

        idleMainLooper();

        assertThat(mListView.mFramesRun).isEqualTo(1);
    }

    @Test
    public void requestAnimationFrame_afterTheFrameRan_runsAnotherFrame() {
        mListView.requestAnimationFrame();
        idleMainLooper();

        mListView.requestAnimationFrame();
        idleMainLooper();

        assertThat(mListView.mFramesRun).isEqualTo(2);
    }

    @Test
    public void detachingTheView_dropsThePendingFrameAndAcceptsANewOne() {
        mListView.requestAnimationFrame();

        mContent.removeView(mListView);
        assertThat(mListView.isAttachedToWindow()).isFalse();
        mContent.addView(mListView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        mListView.reset();

        mListView.requestAnimationFrame();
        idleMainLooper();

        assertThat(mListView.mFramesRun).isEqualTo(1);
    }

    @Test
    public void preAttachDragFrame_runsBeforeNextChoreographerCallbackAfterAttach() {
        final Context context = mContent.getContext();
        final CountingListView detached =
                (CountingListView) View.inflate(context, R.layout.counting_list_view, null);
        detached.setAdapter(new FixedSizeAdapter(context));
        detached.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY));
        detached.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
        assertThat(detached.isAttachedToWindow()).isFalse();
        assertThat(detached.getChildAt(0).getLeft()).isEqualTo(100);
        detached.reset();

        final int[] firstChildLeftAtNextFrame = {Integer.MIN_VALUE};
        final boolean[] scheduledImmediatelyAfterAttach = {false};
        android.view.Choreographer.getInstance()
                .postFrameCallback(frame1Nanos -> {
                    detached.mGestureListener.onDown(down());
                    detached.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
                    android.view.Choreographer.getInstance()
                            .postFrameCallback(frame2Nanos ->
                                    firstChildLeftAtNextFrame[0] =
                                            detached.getChildAt(0).getLeft());
                    mContent.addView(detached, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
                    scheduledImmediatelyAfterAttach[0] =
                            ((AbstractAdapterView<?, ?>) detached)
                                    .vsyncSchedulerForTest()
                                    .isScheduled();
                });

        idleMainLooper();

        assertThat(scheduledImmediatelyAfterAttach[0]).isTrue();
        assertThat(((AbstractAdapterView<?, ?>) detached).vsyncSchedulerForTest().isScheduled())
                .isFalse();
        assertThat(detached.mFramesRun).isEqualTo(0);
        assertThat(detached.getChildAt(0).getLeft()).isEqualTo(55);
        assertThat(firstChildLeftAtNextFrame[0]).isEqualTo(55);
    }

    @Test
    public void attachingDuringLayoutWithPendingAnimationFrame_skipsRequestLayoutAndDrainsFrame() {
        final Context context = mContent.getContext();
        final CountingListView detached =
                (CountingListView) View.inflate(context, R.layout.counting_list_view, null);
        detached.setAdapter(new FixedSizeAdapter(context));
        detached.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY));
        detached.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
        assertThat(detached.isAttachedToWindow()).isFalse();
        assertThat(detached.getChildAt(0).getLeft()).isEqualTo(100);
        detached.reset();

        detached.mGestureListener.onDown(down());
        detached.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        assertThat(((AbstractAdapterView<?, ?>) detached).vsyncSchedulerForTest().isScheduled())
                .isFalse();
        assertThat(detached.mLayoutRequests).isEqualTo(0);

        final boolean[] attachedDuringLayout = {false};
        final boolean[] inLayoutAtAttach = {false};
        final int[] layoutRequestsRightAfterAttach = {-1};
        final boolean[] scheduledRightAfterAttach = {false};
        final FrameLayout host =
                new FrameLayout(context) {
                    private boolean mAttachedChild;

                    @Override
                    protected void onLayout(
                            final boolean changed,
                            final int left,
                            final int top,
                            final int right,
                            final int bottom) {
                        super.onLayout(changed, left, top, right, bottom);
                        if (!mAttachedChild) {
                            mAttachedChild = true;
                            addViewInLayout(
                                    detached,
                                    -1,
                                    new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE),
                                    true);
                            attachedDuringLayout[0] = detached.isAttachedToWindow();
                            inLayoutAtAttach[0] = detached.isInLayout();
                            layoutRequestsRightAfterAttach[0] = detached.mLayoutRequests;
                            scheduledRightAfterAttach[0] =
                                    ((AbstractAdapterView<?, ?>) detached)
                                            .vsyncSchedulerForTest()
                                            .isScheduled();
                        }
                    }
                };
        mContent.addView(host, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        host.requestLayout();

        idleMainLooper();

        assertThat(attachedDuringLayout[0]).isTrue();
        assertThat(inLayoutAtAttach[0]).isTrue();
        assertThat(layoutRequestsRightAfterAttach[0]).isEqualTo(0);
        assertThat(scheduledRightAfterAttach[0]).isTrue();
        assertThat(detached.mLayoutRequests).isEqualTo(0);
        assertThat(detached.mFramesRun).isEqualTo(1);
        assertThat(((AbstractAdapterView<?, ?>) detached).vsyncSchedulerForTest().isScheduled())
                .isFalse();
        assertThat(detached.getChildAt(0).getLeft()).isEqualTo(55);
    }

    @Test
    public void aDrag_movesTheCellsOnTheNextFrameWithoutRequestingLayoutDuringLayout() {
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);

        assertThat(mListView.mFrameRequests).isEqualTo(1);
        assertThat(mListView.mLayoutRequests).isEqualTo(0);
        idleMainLooper();
        assertThat(mListView.mFramesRun).isEqualTo(1);

        measureAndLayout();

        assertThat(firstChild().getLeft()).isEqualTo(55);
        assertThat(mListView.mLayoutRequestsDuringLayout).isEqualTo(0);
    }

    @Test
    public void onLayout_whileAnimating_requestsTheNextFrameThroughTheScheduler() {
        fling();
        mListView.reset();

        measureAndLayout();

        assertThat(mListView.mFrameRequests).isEqualTo(1);
        assertThat(mListView.mLayoutRequestsDuringLayout).isEqualTo(0);
    }

    @Test
    public void aFlingThatEndsInsideOnLayout_comesToRestOnTheSnapPosition() {
        fling();
        ShadowSystemClock.advanceBy(Duration.ofSeconds(5));
        mListView.reset();

        measureAndLayout();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.getChildAt(2).getLeft()).isEqualTo(100);
        assertThat(mListView.mLayoutRequestsDuringLayout).isEqualTo(0);
        assertThat(mListView.mLayoutRequests).isEqualTo(0);
    }

    @Test
    public void anAnimationThatEndsInsideOnLayoutOffTheSnapPosition_handsOffToItsSnapInThatFrame() {
        mListView.mGestureListener.setAnimateToDistance(-45);
        ShadowSystemClock.advanceBy(Duration.ofSeconds(5));
        mListView.reset();

        measureAndLayout();

        assertThat(firstChild().getLeft()).isEqualTo(55);
        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.snapingTo);
        assertThat(mListView.mFramesRun).isEqualTo(0);
        assertThat(mListView.mLayoutRequestsDuringLayout).isEqualTo(0);
        assertThat(mListView.mLayoutRequests).isEqualTo(0);

        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.mFramesRun).isGreaterThan(1);
        assertThat(mListView.mLayoutRequestsDuringLayout).isEqualTo(0);
        assertThat(firstChild().getLeft()).isEqualTo(100);
    }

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
    public void regroupingCancelsTheOldPageFlingAndTheNextFlingPagesByTheNewBand() {
        final CountingGridView grid = adaptivePager();
        flingPage(grid);
        assertThat(grid.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.flinging);
        resizePager(grid, 3 * CELL_SIZE);
        idleMainLooper();
        assertThat(grid.getFirstVisiblePosition()).isZero();

        flingPage(grid);
        idleMainLooper();
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(3);
        assertThat(grid.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.notMoving);
    }

    private CountingGridView adaptivePager() {
        final Context context = mContent.getContext();
        final CountingGridView grid =
                (CountingGridView)
                        View.inflate(context, R.layout.counting_adaptive_pager_grid, null);
        grid.setAdapter(new FixedSizeAdapter(context));
        mContent.addView(grid);
        resizePager(grid, 2 * CELL_SIZE);
        return grid;
    }

    @Test
    public void pagingAdvancesFromTheHeaderToTheFeaturedBandAndThenToTheNextThreeCards() {
        final CountingGridView grid = adaptivePager();
        grid.setSpanSizeLookup(GallerySpans.INSTANCE);
        resizePager(grid, 3 * CELL_SIZE);
        flingPage(grid);
        idleMainLooper();
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(grid.mLayoutManager.getViewForPosition(2).getLeft()).isZero();

        flingPage(grid);
        idleMainLooper();
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(3);
        assertThat(grid.mLayoutManager.getViewForPosition(5).getLeft()).isZero();
    }

    @Test
    public void circularGridPlacesTheHeaderAfterThePartiallyFilledLastBand() {
        final Context context = mContent.getContext();
        final View inflated = View.inflate(context, R.layout.adaptive_grid_circular, null);
        final GridView<BaseAdapter> grid = inflated.findViewById(R.id.surface_grid_view);
        grid.setFixedLaneCount(3);
        grid.setSpanSizeLookup(GallerySpans.INSTANCE);
        grid.setAdapter(new FixedSizeAdapter(context));
        mContent.addView(grid, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        layOut(grid);
        final AbstractAdapterView<?, ?> host = grid;
        for (int band = 0; band < 4; band++) host.scrollForInput(-CELL_SIZE);
        host.scrollForInput(-9);
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(LAST_CELL);
        assertThat(host.sceneLayout().getViewForPosition(LAST_CELL).getLeft()).isEqualTo(-9);
        assertThat(host.sceneLayout().getViewForPosition(0).getLeft()).isEqualTo(CELL_SIZE - 9);
    }

    private enum GallerySpans implements GridSpanSizeLookup {
        INSTANCE;

        @Override
        public int getSpanSize(final int position, final int laneCount) {
            if (position == 0) return laneCount;
            if (position == 1) return Math.min(2, laneCount);
            return 1;
        }
    }

    @Test
    public void aResizeDuringDragDiscardsTheOldPointerUntilTheNextDown() {
        final CountingGridView grid = adaptivePager();
        final long firstDown = SystemClock.uptimeMillis();
        dragEvent(grid, firstDown, 0, MotionEvent.ACTION_DOWN, 250);
        dragEvent(grid, firstDown, 16, MotionEvent.ACTION_MOVE, 200);
        resizePager(grid, 3 * CELL_SIZE);
        final int afterResize = grid.getChildAt(0).getLeft();
        dragEvent(grid, firstDown, 32, MotionEvent.ACTION_MOVE, 140);
        assertThat(grid.getChildAt(0).getLeft()).isEqualTo(afterResize);
        dragEvent(grid, firstDown, 48, MotionEvent.ACTION_UP, 140);
        idleMainLooper();

        final View tracked = grid.getChildAt(0);
        final int beforeDrag = tracked.getLeft();
        final long nextDown = SystemClock.uptimeMillis() + 64;
        dragEvent(grid, nextDown, 0, MotionEvent.ACTION_DOWN, 250);
        dragEvent(grid, nextDown, 16, MotionEvent.ACTION_MOVE, 210);
        assertThat(tracked.getLeft()).isLessThan(beforeDrag);
        dragEvent(grid, nextDown, 32, MotionEvent.ACTION_CANCEL, 210);
    }

    @Test
    public void aPendingSelectionBeforeResizeAlsoCancelsTheHeldPointer() {
        final CountingGridView grid = adaptivePager();
        final long firstDown = SystemClock.uptimeMillis();
        dragEvent(grid, firstDown, 0, MotionEvent.ACTION_DOWN, 250);
        dragEvent(grid, firstDown, 16, MotionEvent.ACTION_MOVE, 200);
        grid.setSelection(3);
        resizePager(grid, 3 * CELL_SIZE);
        assertThat(grid.getSelectedItemPosition()).isEqualTo(3);
        final View tracked = grid.getSelectedView();
        assertThat(tracked).isNotNull();
        final int oldLeft = tracked.getLeft();
        dragEvent(grid, firstDown, 32, MotionEvent.ACTION_MOVE, 140);
        assertThat(tracked.getLeft()).isEqualTo(oldLeft);
    }

    @Test
    public void changingAnOccupiedSpanDuringADragDiscardsTheHeldPointer() {
        final CountingGridView grid = adaptivePager();
        final MutableSpans spans = new MutableSpans();
        grid.setSpanSizeLookup(spans);
        resizePager(grid, 2 * CELL_SIZE);
        final long downTime = SystemClock.uptimeMillis();
        dragEvent(grid, downTime, 0, MotionEvent.ACTION_DOWN, 250);
        dragEvent(grid, downTime, 16, MotionEvent.ACTION_MOVE, 200);
        spans.mFirst = 2;
        grid.getAdapter().notifyDataSetChanged();
        resizePager(grid, 2 * CELL_SIZE);
        final int before = grid.getChildAt(0).getLeft();
        dragEvent(grid, downTime, 32, MotionEvent.ACTION_MOVE, 140);
        assertThat(grid.getChildAt(0).getLeft()).isEqualTo(before);
    }

    @Test
    public void payloadWithUnchangedSpanContinuesThePageFlingAndAResizedSpanCancelsIt() {
        final CountingGridView grid = adaptivePager();
        final MutableSpans spans = new MutableSpans();
        final PagerRows rows = new PagerRows();
        grid.setAdapter(rows);
        grid.setSpanSizeLookup(spans);
        resizePager(grid, 2 * CELL_SIZE);
        flingPage(grid);
        rows.notifyItemRangeChanged(0, 1, "label");
        resizePager(grid, 2 * CELL_SIZE);
        idleMainLooper();
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(2);

        flingPage(grid);
        spans.mFirst = 2;
        rows.notifyItemRangeChanged(0, 1, "wide");
        assertThat(grid.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        resizePager(grid, 2 * CELL_SIZE);
        final int afterReflow = grid.getFirstVisiblePosition();
        idleMainLooper();
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(afterReflow);
    }

    private static final class MutableSpans implements GridSpanSizeLookup {
        private int mFirst = 1;

        @Override
        public int getSpanSize(final int position, final int laneCount) {
            return position == 0 ? Math.min(mFirst, laneCount) : 1;
        }
    }

    private static final class PagerRows extends IncrementalAdapter {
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
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            if (recycled != null) return recycled;
            final View row = new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(CELL_SIZE, CELL_SIZE));
            return row;
        }
    }

    private static void dragEvent(
            final View grid,
            final long downTime,
            final long elapsed,
            final int action,
            final int x) {
        final MotionEvent event =
                MotionEvent.obtain(downTime, downTime + elapsed, action, x, 50, 0);
        try {
            grid.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static void resizePager(final CountingGridView grid, final int height) {
        grid.setLayoutParams(new FrameLayout.LayoutParams(VIEW_SIZE, height));
        grid.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        grid.layout(0, 0, VIEW_SIZE, height);
    }

    private static void flingPage(final CountingGridView grid) {
        grid.mGestureListener.onDown(down());
        grid.mGestureListener.onFling(down(), moveTo(100f), FLING_VELOCITY, 0f);
        grid.mGestureListener.onUp();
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

    @Test
    public void aSmoothScrollToPositionFromRest_reportsSettlingThenIdleOnceEach() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.smoothScrollToPosition(SEVENTH_CELL);
        idleMainLooper();

        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void aSmoothScrollToADrawnCell_reportsSettlingThenIdleOnceEach() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.smoothScrollToPosition(SECOND_CELL);
        idleMainLooper();

        assertThat(mListView.mLayoutManager.getViewForPosition(SECOND_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void theSummedDisplacementOfASmoothScroll_isTheDistanceTheContentMoved() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        final int before = mListView.mLayoutManager.getViewForPosition(FIRST_CELL).getLeft();

        mListView.smoothScrollToPosition(THIRD_CELL);
        idleMainLooper();

        final int after = mListView.mLayoutManager.getViewForPosition(FIRST_CELL).getLeft();
        assertThat(after - before).isEqualTo(-TWO_CELLS_OF_MOVEMENT);
        assertThat(listener.mDisplacementSum).isEqualTo(after - before);
    }

    @Test
    public void aSmoothScrollToTheCellAlreadyInPlace_reportsNothing() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.smoothScrollToPosition(FIRST_CELL);
        idleMainLooper();

        assertThat(mListView.mFrameRequests).isEqualTo(0);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void aSmoothScroll_runsOnAnimationFramesWithoutLayoutPasses() {
        mListView.smoothScrollToPosition(SEVENTH_CELL);
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.mFramesRun).isGreaterThan(1);
        assertThat(mListView.mLayoutPasses).isEqualTo(0);
        assertThat(mListView.mLayoutRequests).isEqualTo(0);
        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void aSmoothScroll_whileALayoutIsPending_isCarriedForwardByTheLayoutPass() {
        mListView.smoothScrollToPosition(SEVENTH_CELL);
        mListView.requestLayout();
        assertThat(mListView.mLayoutRequests).isEqualTo(1);

        idleMainLooper();

        assertThat(mListView.mLayoutPasses).isEqualTo(1);
        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void detachingTheViewMidSmoothScroll_stopsTheCallbacks() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.smoothScrollToPosition(SEVENTH_CELL);
        runOneFrame();
        final int callsBeforeDetach = listener.mCalls.size();
        assertThat(callsBeforeDetach).isGreaterThan(0);

        mContent.removeView(mListView);
        assertThat(mListView.isAttachedToWindow()).isFalse();
        idleMainLooper();

        assertThat(listener.mCalls).hasSize(callsBeforeDetach);
    }

    @Test
    public void setSelectionMidFling_restsAtTheJumpAndReportsIdle() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        fling();
        runFrames(FRAMES_INTO_THE_FLING);
        assertThat(firstChild().getLeft()).isNotEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling);

        mListView.setSelection(SEVENTH_CELL);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);

        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void setSelectionMidFling_withSelectOnSnap_selectsTheCellThatRestsOnce() {
        final CountingListView listView = selectOnSnapListView();
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        listView.setOnItemSelectedListener(selections);
        fling(listView);
        runFrames(FRAMES_INTO_THE_FLING);

        listView.setSelection(SEVENTH_CELL);
        layOut(listView);
        idleMainLooper();

        assertThat(listView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(selections.mPositions).containsExactly(FIRST_CELL, SEVENTH_CELL);

        layOut(listView);
        idleMainLooper();

        assertThat(listView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(selections.mPositions).containsExactly(FIRST_CELL, SEVENTH_CELL);
    }

    @Test
    public void aDataSetChangeMidFling_restsAtTheJumpAndReportsIdle() {
        final ResizableAdapter adapter = new ResizableAdapter(mListView.getContext());
        mListView.setAdapter(adapter);
        measureAndLayout();
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        fling();
        runFrames(FRAMES_INTO_THE_FLING);
        assertThat(childLefts()).doesNotContain(CENTRED_CELL_START);

        adapter.setCount(SHRUNK_ADAPTER_SIZE);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(childLefts()).contains(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);

        measureAndLayout();
        idleMainLooper();

        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void setSelectionMidSmoothScroll_restsAtTheJumpAndReportsIdle() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.smoothScrollToPosition(LAST_CELL);
        runFrames(FRAMES_INTO_THE_FLING);
        assertThat(firstChild().getLeft()).isNotEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling);

        mListView.setSelection(SEVENTH_CELL);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void setSelection_atRest_runsNoFrameAndReportsNothing() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.setSelection(SEVENTH_CELL);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(mListView.mFrameRequests).isEqualTo(0);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void setSelectionToTheCellInPlace_atRest_runsNoFrameAndReportsNothing() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.setSelection(FIRST_CELL);
        measureAndLayout();
        idleMainLooper();

        assertThat(firstChild().getLeft()).isEqualTo(CENTRED_CELL_START);
        assertThat(mListView.mFrameRequests).isEqualTo(0);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void aDataSetChangeKeepingTheCount_atRest_runsNoFrameAndReportsNothing() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        final ResizableAdapter adapter = new ResizableAdapter(mListView.getContext());
        mListView.setAdapter(adapter);
        measureAndLayout();
        mListView.setOnScrollListener(listener);
        mListView.reset();

        adapter.setCount(ADAPTER_SIZE);
        measureAndLayout();
        idleMainLooper();

        assertThat(firstChild().getLeft()).isEqualTo(CENTRED_CELL_START);
        assertThat(mListView.mFrameRequests).isEqualTo(0);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void aDataSetChangeEmptyingTheAdapter_atRest_runsNoFrameAndReportsNothing() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        final ResizableAdapter adapter = new ResizableAdapter(mListView.getContext());
        mListView.setAdapter(adapter);
        measureAndLayout();
        mListView.setOnScrollListener(listener);
        mListView.reset();

        adapter.setCount(EMPTY_ADAPTER);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.getChildCount()).isEqualTo(EMPTY_ADAPTER);
        assertThat(mListView.mFrameRequests).isEqualTo(0);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void setSelectionDuringADrag_leavesTheDragToTheFinger() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();

        mListView.setSelection(FOURTH_CELL);
        measureAndLayout();
        mListView.mGestureListener.onScroll(down(), moveTo(135f), 20f, 0f);
        idleMainLooper();
        mListView.mGestureListener.onUp();
        idleMainLooper();

        assertThat(listener.mScrollStates)
                .containsExactly(ScrollState.dragging, ScrollState.settling, ScrollState.idle);
        assertThat(listener.mDisplacements).isEqualTo(A_DRAG_JUMP_DRAG_AND_RELEASE);
        assertThat(mListView.mLayoutManager.getViewForPosition(FOURTH_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);
    }

    @Test
    public void aDataSetChangeDuringADrag_leavesTheDragToTheFinger() {
        final ResizableAdapter adapter = new ResizableAdapter(mListView.getContext());
        mListView.setAdapter(adapter);
        measureAndLayout();
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();

        adapter.setCount(SHRUNK_ADAPTER_SIZE);
        measureAndLayout();
        mListView.mGestureListener.onScroll(down(), moveTo(135f), 20f, 0f);
        idleMainLooper();
        mListView.mGestureListener.onUp();
        idleMainLooper();

        assertThat(listener.mScrollStates)
                .containsExactly(ScrollState.dragging, ScrollState.settling, ScrollState.idle);
        assertThat(listener.mDisplacements).isEqualTo(A_DRAG_JUMP_DRAG_AND_RELEASE);
    }

    @Test
    public void aJumpDuringADragOnAPager_pagesFromWhereItRests() {
        final CountingListView listView = viewPagerListView();
        listView.mGestureListener.onDown(down());
        listView.mGestureListener.onScroll(down(), moveTo(155f), 45f, 0f);
        idleMainLooper();

        listView.setSelection(FOURTH_CELL);
        layOut(listView);
        listView.mGestureListener.onUp();
        idleMainLooper();
        assertThat(listView.mLayoutManager.getViewForPosition(FOURTH_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);

        layOut(listView);
        fling(listView);
        idleMainLooper();

        assertThat(listView.mLayoutManager.getViewForPosition(FIFTH_CELL).getLeft())
                .isEqualTo(START_OF_THE_VIEW);
    }

    @Test
    public void aDataSetChangeShrinkingBelowTheView_scrollWithinContent_atRest_runsNoFrame() {
        final CountingListView listView = withinContentListView();
        final ResizableAdapter adapter = new ResizableAdapter(listView.getContext());
        listView.setAdapter(adapter);
        layOut(listView);
        final RecordingScrollListener listener = new RecordingScrollListener();
        listView.setOnScrollListener(listener);
        listView.reset();

        adapter.setCount(TWO_CELLS);
        layOut(listView);
        idleMainLooper();

        assertThat(listView.getChildCount()).isEqualTo(TWO_CELLS);
        assertThat(listView.mFrameRequests).isEqualTo(0);
        assertThat(listener.mScrollStates).isEmpty();
    }

    @Test
    public void setSelectionThenDetach_theFirstLayoutAfterReattachAppliesTheFrameNormally() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.setSelection(SEVENTH_CELL);
        mContent.removeView(mListView);
        idleMainLooper();
        mContent.addView(mListView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        mListView.reset();

        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(mListView.mFrameRequests).isEqualTo(0);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void aFlingRefusedAtTheStart_movesNothingAndReportsNothing() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        final int before = firstChild().getLeft();

        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onScroll(down(), moveTo(245f), -45f, 0f);
        idleMainLooper();
        mListView.mGestureListener.onFling(down(), moveTo(300f), -FLING_VELOCITY, 0f);
        mListView.mGestureListener.onUp();
        idleMainLooper();

        assertThat(firstChild().getLeft()).isEqualTo(before);
        assertThat(listener.mCalls).isEmpty();
    }

    @Test
    public void aSmoothScrollThatEndsInItsFirstFrame_stillReportsSettlingThenIdle() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        mListView.smoothScrollToPosition(SEVENTH_CELL);
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        idleMainLooper();

        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mMovementSources).containsOnly(mListView);
        assertThat(listener.mStateSources).containsOnly(mListView);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void aFlingThatEndsInItsFirstFrame_stillReportsSettlingThenIdle() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);

        fling();
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void
            aFlingThatEndsOnASnapPoint_withSelectOnSnap_reportsTheSelectionWithoutALayoutPass() {
        final CountingListView listView = selectOnSnapListView();
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        listView.setOnItemSelectedListener(selections);
        listView.reset();

        fling(listView);
        idleMainLooper();

        assertThat(listView.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(listView.mLayoutPasses).isEqualTo(0);
        assertThat(selections.mPositions).containsExactly(FIRST_CELL, THIRD_CELL);
    }

    @Test
    public void
            aTapUnderCircularScroll_withSelectOnSnap_reportsTheTappedCellOnceInTheFrameThatRests() {
        final CountingListView listView = circularSelectOnSnapListView();
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        listView.setOnItemSelectedListener(selections);
        final View tappedCell = listView.mLayoutManager.getViewForPosition(SECOND_CELL);
        listView.reset();

        tap(listView, tappedCell);
        idleMainLooper();

        assertThat(listView.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(selections.mPositions).containsExactly(SECOND_CELL);

        layOut(listView);
        idleMainLooper();

        assertThat(selections.mPositions).containsExactly(SECOND_CELL);
    }

    @Test
    public void aFlingUnderCircularScroll_withSelectOnSnap_reportsNoSelection() {
        final CountingListView listView = circularSelectOnSnapListView();
        final RecordingItemSelectedListener selections = new RecordingItemSelectedListener();
        listView.setOnItemSelectedListener(selections);

        fling(listView);
        idleMainLooper();

        assertThat(listView.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(selections.mPositions).isEmpty();
    }

    @Test
    public void reattachingMidSeekAfterAStall_neverStepsBackAndLandsExactly() {
        final ResizableAdapter adapter = new ResizableAdapter(mListView.getContext());
        adapter.setCount(A_LONG_ADAPTER);
        mListView.setAdapter(adapter);
        measureAndLayout();
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.smoothScrollToPosition(A_CELL_FAR_DOWN_THE_LIST);
        runFrames(FRAMES_INTO_THE_FLING);
        mContent.removeView(mListView);
        idleMainLooper();
        mContent.addView(mListView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));

        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mLayoutManager.getViewForPosition(A_CELL_FAR_DOWN_THE_LIST).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mDisplacements).are(new IsNegative());
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void replacingTheAdapterMidFlingWithAnEmptyOneSettlesWithoutChildren() {
        fling();
        runFrames(FRAMES_INTO_THE_FLING);
        assertThat(mListView.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.flinging);
        final ResizableAdapter replacement = new ResizableAdapter(mListView.getContext());
        replacement.setCount(EMPTY_ADAPTER);

        mListView.setAdapter(replacement);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.getChildCount()).isZero();
        assertThat(mListView.getLastVisiblePosition()).isEqualTo(AdapterView.INVALID_POSITION);
    }

    @Test
    public void replacingTheAdapterMidFlingWithAShorterOneSettlesOnItsChildren() {
        fling();
        runFrames(FRAMES_INTO_THE_FLING);
        final View oldChild = mListView.getChildAt(0);
        assertThat(mListView.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.flinging);
        final ResizableAdapter replacement = new ResizableAdapter(mListView.getContext());
        replacement.setCount(2);

        mListView.setAdapter(replacement);
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(oldChild.getParent()).isNull();
        assertThat(mListView.getLastVisiblePosition()).isEqualTo(1);
        assertThat(mListView.getChildCount()).isEqualTo(2);
    }

    @Test
    public void reattachingTheViewAfterADetachMidSmoothScroll_resumesTheScrollAndLands() {
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        mListView.smoothScrollToPosition(SEVENTH_CELL);
        runOneFrame();
        mContent.removeView(mListView);
        idleMainLooper();

        mContent.addView(mListView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        measureAndLayout();
        idleMainLooper();

        assertThat(mListView.mGestureListener.getState())
                .isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(mListView.mLayoutManager.getViewForPosition(SEVENTH_CELL).getLeft())
                .isEqualTo(CENTRED_CELL_START);
        assertThat(listener.mScrollStates).containsExactly(ScrollState.settling, ScrollState.idle);
    }

    @Test
    public void
            preAttachAnimationDrain_atUnchangedBounds_usesMovementFrameWithoutRelayingOutChildren() {
        final Context context = mContent.getContext();
        final CountingListView detached =
                (CountingListView) View.inflate(context, R.layout.counting_list_view, null);
        final int[] childLayouts = {0};
        detached.setAdapter(
                new BaseAdapter() {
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        if (convertView != null) return convertView;
                        final FrameLayout row =
                                new FrameLayout(context) {
                                    @Override
                                    protected void onLayout(
                                            final boolean changed,
                                            final int left,
                                            final int top,
                                            final int right,
                                            final int bottom) {
                                        childLayouts[0]++;
                                        super.onLayout(changed, left, top, right, bottom);
                                    }
                                };
                        row.setLayoutParams(new ViewGroup.LayoutParams(CELL_SIZE, CELL_SIZE));
                        return row;
                    }
                });
        detached.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY));
        detached.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
        assertThat(detached.isAttachedToWindow()).isFalse();
        assertThat(detached.getChildAt(0).getLeft()).isEqualTo(100);
        childLayouts[0] = 0;

        // Queue a pre-attach drag frame, then attach and lay out at unchanged bounds.
        detached.mGestureListener.onDown(down());
        detached.mGestureListener.onScroll(down(), moveTo(180f), 20f, 0f);
        mContent.addView(detached, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        detached.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY));
        detached.layout(0, 0, VIEW_SIZE, VIEW_SIZE);

        // Pre-attach drag drained cleanly without re-laying out already-placed visible children.
        assertThat(detached.getChildAt(0).getLeft()).isEqualTo(80);
        assertThat(childLayouts[0]).isZero();
        mContent.removeView(detached);
    }

    @Test
    public void preAttachAnimationDrain_invalidatedByRtlOrRequestLayout_performsFullLayout() {
        final Context context = mContent.getContext();
        context.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;

        // 1) Pre-attach layoutDirection change (LTR -> RTL) must invalidate the clean pre-attach
        // fast-path and perform a full layout on attach even when bounds are unchanged.
        final int[] rtlChildLayouts = {0};
        final CountingListView rtlList = createDetachedCountingList(context, rtlChildLayouts);
        rtlList.mGestureListener.onDown(down());
        rtlList.mGestureListener.onScroll(down(), moveTo(180f), 20f, 0f);
        rtlList.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mContent.addView(rtlList, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        rtlList.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY));
        rtlList.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
        assertThat(rtlChildLayouts[0]).isGreaterThan(0);
        mContent.removeView(rtlList);

        // 2) Explicit pre-attach requestLayout() must invalidate the clean pre-attach fast-path
        // and perform a full layout on attach even when bounds are unchanged.
        final int[] relayoutChildLayouts = {0};
        final CountingListView relayoutList =
                createDetachedCountingList(context, relayoutChildLayouts);
        relayoutList.mGestureListener.onDown(down());
        relayoutList.mGestureListener.onScroll(down(), moveTo(180f), 20f, 0f);
        relayoutList.requestLayout();
        mContent.addView(relayoutList, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        relayoutList.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY));
        relayoutList.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
        assertThat(relayoutChildLayouts[0]).isGreaterThan(0);
        mContent.removeView(relayoutList);
    }

    private static CountingListView createDetachedCountingList(
            final Context context, final int[] childLayouts) {
        final CountingListView detached =
                (CountingListView) View.inflate(context, R.layout.counting_list_view, null);
        detached.setAdapter(
                new BaseAdapter() {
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        if (convertView != null) return convertView;
                        final FrameLayout row =
                                new FrameLayout(context) {
                                    @Override
                                    protected void onLayout(
                                            final boolean changed,
                                            final int left,
                                            final int top,
                                            final int right,
                                            final int bottom) {
                                        childLayouts[0]++;
                                        super.onLayout(changed, left, top, right, bottom);
                                    }
                                };
                        row.setLayoutParams(new ViewGroup.LayoutParams(CELL_SIZE, CELL_SIZE));
                        return row;
                    }
                });
        detached.measure(
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY));
        detached.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
        childLayouts[0] = 0;
        return detached;
    }

    private static void layOut(final View view) {
        final int measureSpec =
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(measureSpec, measureSpec);
        view.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
    }

    private void runFrames(final int frames) {
        for (int frame = 0; frame < frames; frame++) {
            runOneFrame();
        }
    }

    private List<Integer> childLefts() {
        final List<Integer> lefts = new ArrayList<Integer>();
        for (int index = 0; index < mListView.getChildCount(); index++) {
            lefts.add(mListView.getChildAt(index).getLeft());
        }
        return lefts;
    }

    private CountingListView viewPagerListView() {
        return countingListView(R.layout.counting_view_pager_list_view);
    }

    private CountingListView withinContentListView() {
        return countingListView(R.layout.counting_within_content_list_view);
    }

    private CountingListView countingListView(final int layoutId) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout content = new FrameLayout(activity);
        activity.setContentView(content);
        final CountingListView listView = (CountingListView) View.inflate(activity, layoutId, null);
        listView.setAdapter(new FixedSizeAdapter(activity));
        content.addView(listView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        layOut(listView);
        return listView;
    }

    private CountingListView selectOnSnapListView() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout content = new FrameLayout(activity);
        activity.setContentView(content);
        final CountingListView listView =
                (CountingListView)
                        View.inflate(activity, R.layout.counting_select_on_snap_list_view, null);
        listView.setAdapter(new FixedSizeAdapter(activity));
        content.addView(listView, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
        layOut(listView);
        return listView;
    }

    private CountingListView circularSelectOnSnapListView() {
        return countingListView(R.layout.counting_circular_select_on_snap_list_view);
    }

    private static void tap(final CountingListView listView, final View cell) {
        final int cellStart = cell.getLeft();
        final int cellEnd = cell.getRight();
        final float cellCentre = (cellStart + cellEnd) / 2f;
        listView.mGestureListener.onDown(downAt(cellCentre));
        listView.mGestureListener.onSingleTapUp(upAt(cellCentre));
        listView.mGestureListener.onUp();
    }

    private static void fling(final CountingListView listView) {
        listView.mGestureListener.onDown(down());
        listView.mGestureListener.onFling(down(), moveTo(100f), FLING_VELOCITY, 0f);
        listView.mGestureListener.onUp();
    }

    private void runOneFrame() {
        shadowOf(Looper.getMainLooper()).runOneTask();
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

    private void fling() {
        mListView.mGestureListener.onDown(down());
        mListView.mGestureListener.onFling(down(), moveTo(100f), FLING_VELOCITY, 0f);
        mListView.mGestureListener.onUp();
        assertThat(mListView.mGestureListener.getState()).isEqualTo(AdapterAnimator.State.flinging);
    }

    private static MotionEvent up() {
        return MotionEvent.obtain(0, 50, MotionEvent.ACTION_UP, 200f, 150f, 0);
    }

    private static MotionEvent upAt(final float x) {
        return MotionEvent.obtain(0, 50, MotionEvent.ACTION_UP, x, 150f, 0);
    }

    private static MotionEvent moveDownTo(final float y) {
        return MotionEvent.obtain(0, 10, MotionEvent.ACTION_MOVE, 200f, y, 0);
    }

    private static MotionEvent down() {
        return MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 200f, 150f, 0);
    }

    private static MotionEvent downAt(final float x) {
        return MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, 150f, 0);
    }

    private static MotionEvent moveTo(final float x) {
        return MotionEvent.obtain(0, 10, MotionEvent.ACTION_MOVE, x, 150f, 0);
    }

    public static final class CountingListView extends ListView<BaseAdapter> {
        int mLayoutRequests;
        int mLayoutRequestsDuringLayout;
        int mFrameRequests;
        int mFramesRun;
        int mLayoutPasses;
        ChildTouchGestureListener mGestureListener;
        ReportingDetector mDetector;
        LayoutManager<View> mLayoutManager;
        private boolean mInLayout;

        private float mPeakVelocity;
        private float mLastVelocity;

        @Override
        public void setFrameContentVelocity(final float pixelsPerSecond) {
            mPeakVelocity = Math.max(mPeakVelocity, pixelsPerSecond);
            mLastVelocity = pixelsPerSecond;
        }

        public CountingListView(final Context context, final AttributeSet attributeSet) {
            super(context, attributeSet);
        }

        void reset() {
            mLayoutRequests = 0;
            mLayoutRequestsDuringLayout = 0;
            mFrameRequests = 0;
            mFramesRun = 0;
            mLayoutPasses = 0;
        }

        @Override
        protected AdapterViewInitializer<View> createAdapterViewInitializer(
                final Context context,
                final boolean isViewPager,
                final AdapterViewManager adapterViewManager,
                final LayoutManager<View> layoutManager,
                final boolean isVerticalScroll,
                final Drawable divider,
                final int dividerSize) {
            final AdapterViewInitializer<View> initializer =
                    super.createAdapterViewInitializer(
                            context,
                            isViewPager,
                            adapterViewManager,
                            layoutManager,
                            isVerticalScroll,
                            divider,
                            dividerSize);
            mGestureListener = initializer.getChildTouchListener();
            mLayoutManager = layoutManager;
            mDetector = new ReportingDetector(context, mGestureListener);
            return new AdapterViewInitializer<>(
                    mGestureListener,
                    mDetector,
                    layoutManager,
                    adapterViewManager,
                    initializer.getCellDivider());
        }

        @Override
        public void requestLayout() {
            mLayoutRequests++;
            if (mInLayout) mLayoutRequestsDuringLayout++;
            super.requestLayout();
        }

        @Override
        public void requestAnimationFrame() {
            mFrameRequests++;
            super.requestAnimationFrame();
        }

        @Override
        protected void onAnimationFrame() {
            mFramesRun++;
            super.onAnimationFrame();
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mLayoutPasses++;
            mInLayout = true;
            super.onLayout(changed, left, top, right, bottom);
            mInLayout = false;
        }
    }

    public static final class CountingGridView extends GridView<BaseAdapter> {
        ChildTouchGestureListener mGestureListener;
        LayoutManager<Group> mLayoutManager;

        public CountingGridView(final Context context, final AttributeSet attributeSet) {
            super(context, attributeSet);
        }

        @Override
        protected AdapterViewInitializer<Group> createAdapterViewInitializer(
                final Context context,
                final boolean isViewPager,
                final AdapterViewManager adapterViewManager,
                final LayoutManager<Group> layoutManager,
                final boolean isVerticalScroll,
                final Drawable divider,
                final int dividerSize) {
            final AdapterViewInitializer<Group> initializer =
                    super.createAdapterViewInitializer(
                            context,
                            isViewPager,
                            adapterViewManager,
                            layoutManager,
                            isVerticalScroll,
                            divider,
                            dividerSize);
            mGestureListener = initializer.getChildTouchListener();
            mLayoutManager = layoutManager;
            return initializer;
        }
    }

    public static final class CountingGridPatternView extends GridPatternView<BaseAdapter> {
        ChildTouchGestureListener mGestureListener;
        LayoutManager<GridPatternGroup> mLayoutManager;

        public CountingGridPatternView(final Context context, final AttributeSet attributeSet) {
            super(context, attributeSet);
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
            final AdapterViewInitializer<GridPatternGroup> initializer =
                    super.createAdapterViewInitializer(
                            context,
                            isViewPager,
                            adapterViewManager,
                            layoutManager,
                            isVerticalScroll,
                            divider,
                            dividerSize);
            mGestureListener = initializer.getChildTouchListener();
            mLayoutManager = layoutManager;
            return initializer;
        }
    }

    private static final class RecordingScrollListener implements OnScrollListener {
        static final int NOT_RECORDED = Integer.MIN_VALUE;

        final List<ScrollState> mScrollStates = new ArrayList<ScrollState>();
        final List<String> mCalls = new ArrayList<String>();
        final List<Integer> mDisplacements = new ArrayList<Integer>();
        final List<AbstractAdapterView<?, ?>> mMovementSources = new ArrayList<>();
        final List<AbstractAdapterView<?, ?>> mStateSources = new ArrayList<>();
        int mDisplacementSum;
        int mFirstChildLeftAtFirstCallback = NOT_RECORDED;

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            mMovementSources.add(view);
            mDisplacementSum += displacement;
            mDisplacements.add(displacement);
            mCalls.add("scrolled:" + displacement);
            recordFirstChildLeft(view);
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
            mStateSources.add(view);
            mScrollStates.add(scrollState);
            mCalls.add("state:" + scrollState);
            recordFirstChildLeft(view);
        }

        private void recordFirstChildLeft(final AbstractAdapterView<?, ?> view) {
            if (mFirstChildLeftAtFirstCallback != NOT_RECORDED) return;
            if (view.getChildCount() == 0) return;
            mFirstChildLeftAtFirstCallback = view.getChildAt(0).getLeft();
        }
    }

    private static final class IsNegative extends Condition<Integer> {
        @Override
        public boolean matches(final Integer displacement) {
            return displacement < 0;
        }
    }

    private static final class RecordingItemSelectedListener
            implements AdapterView.OnItemSelectedListener {
        private final List<Integer> mPositions = new ArrayList<Integer>();

        @Override
        public void onItemSelected(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mPositions.add(position);
        }

        @Override
        public void onNothingSelected(final AdapterView<?> parent) {}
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

    private static final class ResizableAdapter extends BaseAdapter {
        private final Context mContext;
        private int mCount = ADAPTER_SIZE;

        ResizableAdapter(final Context context) {
            mContext = context;
        }

        void setCount(final int count) {
            mCount = count;
            notifyDataSetChanged();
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (convertView != null) return convertView;
            final FrameLayout view = new FrameLayout(mContext);
            view.setLayoutParams(new ViewGroup.LayoutParams(CELL_SIZE, CELL_SIZE));
            return view;
        }
    }

    private static final class FixedSizeAdapter extends BaseAdapter {
        private final Context mContext;

        FixedSizeAdapter(final Context context) {
            mContext = context;
        }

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
            if (convertView != null) return convertView;
            final FrameLayout view = new FrameLayout(mContext);
            view.setLayoutParams(new ViewGroup.LayoutParams(CELL_SIZE, CELL_SIZE));
            return view;
        }
    }
}
