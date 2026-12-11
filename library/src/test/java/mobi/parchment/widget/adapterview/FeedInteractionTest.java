// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import mobi.parchment.test.R;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class FeedInteractionTest {
    private static final int SIZE = 300;
    private AbstractAdapterView<BaseAdapter, ?> mView;
    private FrameLayout mHost;
    private Activity mActivity;
    private Rows mRows;
    private final Actions mActions = new Actions();
    private long mDown;

    @Before
    public void setup() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mHost = new FrameLayout(mActivity);
        mActivity.setContentView(mHost);
        attach(R.layout.surface_vertical_list_view);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
        layout();
    }

    private void attach(final int layout) {
        mHost.removeAllViews();
        final View root = mActivity.getLayoutInflater().inflate(layout, mHost, false);
        mView = root.findViewById(root.getId());
        mHost.addView(mView, SIZE, SIZE);
        mRows = new Rows();
        mView.setAdapter(mRows);
        layout();
    }

    private void layout() {
        final int spec = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        mView.measure(spec, spec);
        mView.layout(0, 0, SIZE, SIZE);
    }

    @Test
    public void swipingAcrossAVerticalListSendsOneRightSwipeAndRestoresTranslation() {
        mView.setOnItemGestureListener(mActions);
        final View row = mView.getChildAt(1);
        down(110, 150);
        touch(MotionEvent.ACTION_MOVE, 195, 150);
        assertTrue(row.getTranslationX() > 0);
        touch(MotionEvent.ACTION_UP, 195, 150);
        assertEquals(1, mActions.mPosition);
        assertEquals(View.FOCUS_RIGHT, mActions.mDirection);
        assertEquals(0f, row.getTranslationX(), 0f);
        assertEquals(1, mActions.mCalls);
    }

    @Test
    public void horizontalRowsAllowUpwardsSwipeAndRejectShortOrCancelledSwipes() {
        attach(R.layout.surface_list_view);
        mView.setOnItemGestureListener(mActions);
        down(150, 190);
        touch(MotionEvent.ACTION_MOVE, 150, 155);
        touch(MotionEvent.ACTION_UP, 150, 155);
        assertEquals(0, mActions.mCalls);
        down(150, 190);
        touch(MotionEvent.ACTION_MOVE, 150, 105);
        touch(MotionEvent.ACTION_CANCEL, 150, 105);
        assertEquals(0, mActions.mCalls);
        down(150, 190);
        touch(MotionEvent.ACTION_MOVE, 150, 105);
        touch(MotionEvent.ACTION_UP, 150, 105);
        assertEquals(View.FOCUS_UP, mActions.mDirection);
    }

    @Test
    public void pressAndDragCommitsTheDropAtTheCurrentAdapterPosition() {
        mView.setOnItemGestureListener(mActions);
        down(150, 50);
        assertTrue(mView.onLongClick(mView.getChildAt(0)));
        touch(MotionEvent.ACTION_MOVE, 150, 245);
        touch(MotionEvent.ACTION_UP, 150, 245);
        assertEquals(0, mActions.mPosition);
        assertEquals(2, mActions.mDestination);
        assertEquals(1, mActions.mCalls);
    }

    @Test
    public void disabledGesturesAndRecycledTouchTargetsNeverDispatchAnAction() {
        mView.setOnItemGestureListener(mActions);
        mActions.mAllowed = false;
        down(110, 150);
        touch(MotionEvent.ACTION_MOVE, 195, 150);
        touch(MotionEvent.ACTION_UP, 195, 150);
        assertEquals(0, mActions.mCalls);
        mActions.mAllowed = true;
        down(110, 150);
        touch(MotionEvent.ACTION_MOVE, 195, 150);
        mRows.mCount--;
        mRows.notifyItemRangeRemoved(1, 1);
        layout();
        touch(MotionEvent.ACTION_UP, 195, 150);
        assertEquals(0, mActions.mCalls);
        assertEquals(0f, mView.getChildAt(1).getTranslationX(), 0f);
    }

    @Test
    public void swipeActionsCanDescribeTheResultForEachBoundRowAndDirection() {
        mActions.mNamed = true;
        mView.setOnItemGestureListener(mActions);
        final View second = mView.getChildAt(1);
        final int show = action(second, "Show archive actions for 1");
        assertNotEquals(0, show);
        assertNotEquals(0, action(second, "Move earlier"));
        assertNotEquals(0, action(second, "Swipe right"));
        assertTrue(second.performAccessibilityAction(show, null));
        assertEquals(1, mActions.mPosition);
        assertEquals(View.FOCUS_LEFT, mActions.mDirection);
        assertEquals(0, action(mView.getChildAt(0), "Show archive actions for 1"));
        mActions.mAllowed = false;
        assertEquals(0, action(second, "Show archive actions for 1"));
    }

    @Test
    public void moveAndSwipeAccessibilityActionsReuseTheCallbacksAndHonorEdges() {
        mView.setOnItemGestureListener(mActions);
        final View row = mView.getChildAt(0);
        assertEquals(0, action(row, "Move earlier"));
        final int move = action(row, "Move later");
        assertNotEquals(0, move);
        assertTrue(row.performAccessibilityAction(move, null));
        assertEquals(1, mActions.mDestination);
        final int swipe = action(row, "Swipe left");
        assertNotEquals(0, swipe);
        mActions.mAllowed = false;
        assertFalse(row.performAccessibilityAction(swipe, null));
        mView.setOnItemGestureListener(null);
        assertEquals(0, action(row, "Swipe left"));
    }

    @Test
    public void insertedAndShiftedRowsAnimateFromTheirOldGeometryThenRestoreAdapterProperties() {
        mView.setItemAnimationsEnabled(true);
        mRows.mCount++;
        mRows.notifyItemRangeInserted(1, 1);
        layout();
        final View inserted = mView.getChildAt(1);
        final View moved = mView.getChildAt(2);
        assertEquals(0f, inserted.getAlpha(), 0.01f);
        assertEquals(-100f, moved.getTranslationY(), 0.01f);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        assertEquals(Rows.ALPHA, inserted.getAlpha(), 0.01f);
        assertEquals(0f, moved.getTranslationY(), 0.01f);
    }

    @Test
    public void removedVisibleRowLivesInTheOverlayOnlyUntilTheAnimationIsDisabled() {
        mView.setItemAnimationsEnabled(true);
        final View removed = mView.getChildAt(1);
        mRows.mCount--;
        mRows.notifyItemRangeRemoved(1, 1);
        layout();
        assertNotNull(removed.getParent());
        assertNotSame(mView, removed.getParent());
        mView.setItemAnimationsEnabled(false);
        assertNull(removed.getParent());
        assertEquals(Rows.ALPHA, removed.getAlpha(), 0f);
    }

    @Test
    public void overlayRowRetainsItsResourcesUntilTheAnimationIsReleased() {
        mView.setItemAnimationsEnabled(true);
        final RowLifecycleTest.Row removed = (RowLifecycleTest.Row) mView.getChildAt(1);
        removed.mEvents.clear();
        mRows.mCount--;
        mRows.notifyItemRangeRemoved(1, 1);
        layout();
        assertTrue(removed.mEvents.isEmpty());
        mView.setItemAnimationsEnabled(false);
        assertEquals(java.util.Arrays.asList("unbind", "release"), removed.mEvents);
    }

    @Test
    public void detachingTheHostReleasesDrawnRows() {
        final RowLifecycleTest.Row row = (RowLifecycleTest.Row) mView.getChildAt(0);
        row.mEvents.clear();
        mHost.removeView(mView);
        assertEquals(java.util.Arrays.asList("unbind", "release"), row.mEvents);
    }

    @Test
    public void aSecondEditBeforeLayoutComposesThePositionsOfSurvivingRows() {
        mView.setItemAnimationsEnabled(true);
        mRows.mCount++;
        mRows.notifyItemRangeInserted(1, 1);
        mRows.mCount++;
        mRows.notifyItemRangeInserted(1, 1);
        layout();
        assertEquals(-200f, mView.getChildAt(3).getTranslationY(), 0.01f);
    }

    @Test
    public void disablingOrDetachingRestoresAnActivePayloadTransition() {
        mView.setItemAnimationsEnabled(true);
        final View changed = mView.getChildAt(1);
        mRows.notifyItemRangeChanged(1, 1, "changed");
        layout();
        assertTrue(changed.getAlpha() < Rows.ALPHA);
        mHost.removeView(mView);
        assertEquals(Rows.ALPHA, changed.getAlpha(), 0f);
    }

    @Test
    public void updatesLeaveAdapterPropertiesAloneUntilAnimationsAreEnabled() {
        mRows.mCount++;
        mRows.notifyItemRangeInserted(1, 1);
        layout();
        assertEquals(Rows.ALPHA, mView.getChildAt(1).getAlpha(), 0f);
        assertEquals(0f, mView.getChildAt(2).getTranslationY(), 0f);
    }

    @Test
    public void holdingDraggedRowAtEdgeCanDropBeyondTheInitialViewport() {
        mView.setOnItemGestureListener(mActions);
        final View picked = mView.getChildAt(0);
        down(150, 50);
        assertTrue(mView.onLongClick(picked));
        touch(MotionEvent.ACTION_MOVE, 150, 298);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        final int last = mView.getLastVisiblePosition();
        assertTrue(last > 2);
        touch(MotionEvent.ACTION_UP, 150, 298);
        assertEquals(0, mActions.mPosition);
        assertEquals(last, mActions.mDestination);
        assertEquals(0f, picked.getTranslationY(), 0.01f);
    }

    @Test
    public void cancellingAnEdgeDragRestoresThePickedRowAndStopsAutoScroll() {
        mView.setOnItemGestureListener(mActions);
        final View picked = mView.getChildAt(1);
        picked.setTranslationX(4f);
        picked.setTranslationY(6f);
        final int startTop = picked.getTop();

        down(150, 150);
        assertTrue(mView.onLongClick(picked));
        touch(MotionEvent.ACTION_MOVE, 160, 298);
        for (int task = 0; task < 100 && picked.getTop() == startTop; task++) {
            shadowOf(Looper.getMainLooper()).runOneTask();
        }
        final int scrolledTop = picked.getTop();
        assertSame(mView, picked.getParent());
        assertTrue("The edge drag should start scrolling", scrolledTop < startTop);
        assertEquals(1, mView.getPositionForView(picked));
        assertTrue(mView.canScrollVertically(1));
        assertTrue(picked.getTranslationY() > 6f);

        touch(MotionEvent.ACTION_CANCEL, 160, 298);
        assertEquals(4f, picked.getTranslationX(), 0f);
        assertEquals(6f, picked.getTranslationY(), 0f);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        assertSame(mView, picked.getParent());
        assertEquals(scrolledTop, picked.getTop());
        assertEquals(0, mActions.mCalls);
    }

    @Test
    public void disablingTheWidgetCancelsASwipeBeforeTheNextTouchEvent() {
        mView.setOnItemGestureListener(mActions);
        final View row = mView.getChildAt(1);
        down(110, 150);
        touch(MotionEvent.ACTION_MOVE, 195, 150);
        assertTrue(row.getTranslationX() > 0);
        mView.setEnabled(false);
        assertEquals(0f, row.getTranslationX(), 0f);
        touch(MotionEvent.ACTION_UP, 195, 150);
        assertEquals(0, mActions.mCalls);
    }

    @Test
    public void noAnimationPropertiesRemainOnRowsRecycledDuringAnActiveTransition() {
        mView.setItemAnimationsEnabled(true);
        mRows.mCount++;
        mRows.notifyItemRangeInserted(1, 1);
        layout();
        final View inserted = mView.getChildAt(1);
        assertEquals(0f, inserted.getAlpha(), 0.01f);
        assertTrue(
                mView.performAccessibilityAction(
                        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null));
        assertTrue(
                mView.performAccessibilityAction(
                        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null));
        assertEquals(Rows.ALPHA, inserted.getAlpha(), 0.01f);
        assertEquals(0f, inserted.getTranslationY(), 0.01f);
    }

    @Test
    public void aDisabledDestinationCannotReceiveATouchDrop() {
        mRows.mDisabled = 1;
        mView.setOnItemGestureListener(mActions);
        down(150, 50);
        assertTrue(mView.onLongClick(mView.getChildAt(0)));
        touch(MotionEvent.ACTION_MOVE, 150, 150);
        touch(MotionEvent.ACTION_UP, 150, 150);
        assertEquals(0, mActions.mCalls);
    }

    @Test
    public void moveActionsRequireAnEnabledDestinationWhenAdvertisedAndWhenInvoked() {
        mView.setOnItemGestureListener(mActions);
        final View first = mView.getChildAt(0);
        final View third = mView.getChildAt(2);
        final int later = action(first, "Move later");
        final int earlier = action(third, "Move earlier");
        assertNotEquals(0, later);
        assertNotEquals(0, earlier);
        mRows.mDisabled = 1;
        assertEquals(0, action(first, "Move later"));
        assertEquals(0, action(third, "Move earlier"));
        assertFalse(first.performAccessibilityAction(later, null));
        assertFalse(third.performAccessibilityAction(earlier, null));
        assertEquals(0, mActions.mCalls);
    }

    @Test
    public void aDropOutsideTheViewportCannotMoveToAnAttachedOffscreenRow() {
        mView.setOnItemGestureListener(mActions);
        down(150, 50);
        assertTrue(mView.onLongClick(mView.getChildAt(0)));
        touch(MotionEvent.ACTION_MOVE, 150, 320);
        touch(MotionEvent.ACTION_UP, 150, 320);
        assertEquals(0, mActions.mCalls);
    }

    private static int action(final View view, final String label) {
        for (final AccessibilityNodeInfo.AccessibilityAction action :
                view.createAccessibilityNodeInfo().getActionList()) {
            if (label.contentEquals(String.valueOf(action.getLabel()))) return action.getId();
        }
        return 0;
    }

    private void down(final int x, final int y) {
        mDown = SystemClock.uptimeMillis();
        touch(MotionEvent.ACTION_DOWN, x, y);
    }

    private void touch(final int action, final int x, final int y) {
        final long elapsed =
                action == MotionEvent.ACTION_DOWN ? 0 : action == MotionEvent.ACTION_MOVE ? 20 : 40;
        final MotionEvent event = MotionEvent.obtain(mDown, mDown + elapsed, action, x, y, 0);
        try {
            mView.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static final class Actions implements OnItemGestureListener {
        boolean mAllowed = true;
        boolean mNamed;

        @Override
        public CharSequence getSwipeActionLabel(final int position, final int direction) {
            return mNamed && direction == View.FOCUS_LEFT
                    ? "Show archive actions for " + position
                    : null;
        }

        int mCalls, mPosition = -1, mDirection, mDestination = -1;

        @Override
        public boolean canDrag(final int position) {
            return mAllowed;
        }

        @Override
        public boolean canSwipe(final int position, final int direction) {
            return mAllowed;
        }

        @Override
        public boolean onMove(final int from, final int to) {
            mCalls++;
            mPosition = from;
            mDestination = to;
            return true;
        }

        @Override
        public boolean onSwipe(final int position, final int direction) {
            mCalls++;
            mPosition = position;
            mDirection = direction;
            return true;
        }
    }

    private static final class Rows extends IncrementalAdapter {
        static final float ALPHA = 0.75f;
        int mCount = 8;
        int mDisabled = -1;

        @Override
        public boolean isEnabled(final int position) {
            return position != mDisabled;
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
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View view =
                    recycled == null ? new RowLifecycleTest.Row(parent.getContext()) : recycled;
            view.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            view.setAlpha(ALPHA);
            return view;
        }
    }
}
