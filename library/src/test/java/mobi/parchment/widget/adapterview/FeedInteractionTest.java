// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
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
import org.robolectric.annotation.GraphicsMode;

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

    @Test
    public void onlyTheVisiblePartOfANestedHandleCanStartATouchDrag() {
        final HandleActions actions = attachHandles();
        final View row = mView.getChildAt(0);
        final View handle = row.findViewById(GripRows.HANDLE);
        final int left = row.getLeft();
        handle.setClipBounds(new Rect(6, 0, 28, 36));
        assertDeclined(row, left + 72);
        assertDeclined(row, left + 26);
        handle.setVisibility(View.INVISIBLE);
        assertDeclined(row, left + 35);
        handle.setVisibility(View.VISIBLE);
        handle.setEnabled(false);
        assertDeclined(row, left + 35);
        handle.setEnabled(true);
        actions.mHandle = mView.getChildAt(1).findViewById(GripRows.HANDLE);
        actions.mHandle.setTranslationY(-100);
        assertDeclined(row, left + 35);
        actions.mHandle = null;
        down(left + 35, 40);
        assertTrue(mView.onLongClick(row));
        touch(MotionEvent.ACTION_MOVE, left + 35, 145);
        touch(MotionEvent.ACTION_UP, left + 35, 145);
        assertEquals(1, actions.mDestination);
        assertEquals(1, actions.mCalls);
    }

    private void assertDeclined(final View row, final int x) {
        down(x, 40);
        assertFalse(mView.onLongClick(row));
        touch(MotionEvent.ACTION_CANCEL, x, 40);
    }

    @Test
    public void touchPickupCanBeDisabledWithoutRestrictingAccessibleMovesOrSwipes() {
        final HandleActions actions = attachHandles();
        actions.mNoHandle = true;
        final View row = mView.getChildAt(0);
        assertDeclined(row, row.getLeft() + 35);
        final int later = action(row, "Move later");
        assertNotEquals(0, later);
        assertTrue(row.performAccessibilityAction(later, null));
        assertEquals(1, actions.mDestination);
        down(110, 150);
        touch(MotionEvent.ACTION_MOVE, 195, 150);
        touch(MotionEvent.ACTION_UP, 195, 150);
        assertEquals(View.FOCUS_RIGHT, actions.mDirection);
        assertEquals(2, actions.mCalls);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void targetPaintStaysInsideTheDestinationAndClearsOnCancelAndDrop() {
        final HandleActions actions = attachHandles();
        final View source = mView.getChildAt(0);
        final int grip = source.getLeft() + 35;
        final View target = mView.getChildAt(2);
        final Bitmap image = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(image);
        final int save = canvas.getSaveCount();
        down(grip, 40);
        assertTrue(mView.onLongClick(source));
        touch(MotionEvent.ACTION_MOVE, grip, 245);
        mView.draw(canvas);
        assertSame(target, actions.mTarget);
        assertEquals(0, actions.mFrom);
        assertEquals(2, actions.mTo);
        assertEquals(Color.MAGENTA, image.getPixel(grip, 201));
        assertNotEquals(Color.MAGENTA, image.getPixel(grip, 199));
        assertNotEquals(Color.MAGENTA, image.getPixel(target.getLeft() - 1, 201));
        assertEquals(save, canvas.getSaveCount());
        assertEquals(0, actions.mCalls);
        touch(MotionEvent.ACTION_CANCEL, grip, 245);
        actions.mTarget = null;
        image.eraseColor(Color.TRANSPARENT);
        mView.draw(canvas);
        assertNull(actions.mTarget);
        assertNotEquals(Color.MAGENTA, image.getPixel(grip, 201));
        down(grip, 40);
        assertTrue(mView.onLongClick(source));
        touch(MotionEvent.ACTION_MOVE, grip, 145);
        mView.draw(canvas);
        assertEquals(1, actions.mTo);
        touch(MotionEvent.ACTION_UP, grip, 145);
        assertEquals(actions.mTo, actions.mDestination);
        assertEquals(1, actions.mCalls);
        actions.mTarget = null;
        mView.draw(canvas);
        assertNull(actions.mTarget);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void aDisabledDestinationGetsNeitherFeedbackNorACommittedMove() {
        final HandleActions actions = attachHandles();
        mRows.mDisabled = 2;
        final View row = mView.getChildAt(0);
        final int grip = row.getLeft() + 35;
        down(grip, 40);
        assertTrue(mView.onLongClick(row));
        touch(MotionEvent.ACTION_MOVE, grip, 245);
        drawRows();
        assertNull(actions.mTarget);
        touch(MotionEvent.ACTION_UP, grip, 245);
        assertEquals(0, actions.mCalls);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void aStationaryGripFollowsTheDropTargetBeyondTheRecycledSource() {
        final HandleActions actions = attachHandles();
        final View source = mView.getChildAt(0);
        final int grip = source.getLeft() + 35;
        down(grip, 40);
        assertTrue(mView.onLongClick(source));
        touch(MotionEvent.ACTION_MOVE, grip, SIZE - 2);
        drawRows();
        assertEquals(2, actions.mTo);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        assertTrue(mView.getFirstVisiblePosition() > 0);
        drawRows();
        final int last = mView.getLastVisiblePosition();
        assertTrue(last > 2);
        assertEquals(last, actions.mTo);
        assertEquals(0f, source.getTranslationZ(), 0f);
        assertEquals(last, mView.getPositionForView(actions.mTarget));
        touch(MotionEvent.ACTION_UP, grip, SIZE - 2);
        assertEquals(0, actions.mPosition);
        assertEquals(last, actions.mDestination);
        assertEquals(0f, source.getTranslationY(), 0f);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theHorizontalTargetMatchesTheDestinationWhenMovingEarlier() {
        attach(R.layout.surface_list_view);
        final HandleActions actions = attachHandles();
        final View source = mView.getChildAt(2);
        final int y = source.getTop() + 40;
        down(source.getLeft() + 35, y);
        assertTrue(mView.onLongClick(source));
        touch(MotionEvent.ACTION_MOVE, 45, y);
        drawRows();
        assertSame(mView.getChildAt(0), actions.mTarget);
        assertEquals(2, actions.mFrom);
        assertEquals(0, actions.mTo);
        touch(MotionEvent.ACTION_UP, 45, y);
        assertEquals(actions.mTo, actions.mDestination);
    }

    @Test
    public void removingTheGestureListenerWhileResolvingTheGripDeclinesPickup() {
        final HandleActions actions = attachHandles();
        actions.mRemoveOnLookup = mView;
        final View row = mView.getChildAt(0);
        assertDeclined(row, row.getLeft() + 35);
        assertEquals(0, actions.mCalls);
    }

    @Test
    public void disablingReorderFromTheFinalEligibilityCheckAbandonsTheDrop() {
        final HandleActions actions = attachHandles();
        final View source = mView.getChildAt(0);
        final int grip = source.getLeft() + 35;
        down(grip, 40);
        assertTrue(mView.onLongClick(source));
        touch(MotionEvent.ACTION_MOVE, grip, 245);
        actions.mRemoveOnCheck = mView;
        touch(MotionEvent.ACTION_UP, grip, 245);
        assertEquals(0, actions.mCalls);
        assertEquals(0f, source.getTranslationY(), 0f);
    }

    @Test
    public void aHostClipExcludesBothTheGripAndTheDropDestination() {
        final HandleActions actions = attachHandles();
        final View source = mView.getChildAt(0);
        final int grip = source.getLeft() + 35;
        mView.setClipBounds(new Rect(0, 50, SIZE, SIZE));
        assertDeclined(source, grip);
        mView.setClipBounds(new Rect(0, 0, SIZE, 230));
        down(grip, 40);
        assertTrue(mView.onLongClick(source));
        touch(MotionEvent.ACTION_MOVE, grip, 245);
        touch(MotionEvent.ACTION_UP, grip, 245);
        assertEquals(0, actions.mCalls);
    }

    @Test
    public void removingTheListenerDuringProgrammaticDragPermissionAbandonsTheMove() {
        final HandleActions actions = attachHandles();
        actions.mRemoveOnCheck = mView;
        assertFalse(mView.moveItem(0, 1));
        assertEquals(0, actions.mCalls);
    }

    @Test
    public void removingTheListenerDuringAccessibleSwipePermissionAbandonsTheSwipe() {
        final HandleActions actions = attachHandles();
        final View row = mView.getChildAt(0);
        final int swipe = action(row, "Swipe left");
        assertNotEquals(0, swipe);
        actions.mRemoveOnSwipe = mView;
        assertFalse(row.performAccessibilityAction(swipe, null));
        assertEquals(0, actions.mCalls);
    }

    @Test
    public void removingTheListenerFromCanDragSkipsTheGripCallback() {
        final HandleActions actions = attachHandles();
        final View source = mView.getChildAt(0);
        final int grip = source.getLeft() + 35;
        down(grip, 40);
        actions.mRemoveOnCheck = mView;
        assertFalse(mView.onLongClick(source));
        assertEquals(0, actions.mLookups);
        touch(MotionEvent.ACTION_CANCEL, grip, 40);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void disablingReorderDuringDestinationValidationClearsTheMarkerBeforeDrawing() {
        final HandleActions actions = attachHandles();
        final View source = mView.getChildAt(0);
        final int grip = source.getLeft() + 35;
        down(grip, 40);
        assertTrue(mView.onLongClick(source));
        touch(MotionEvent.ACTION_MOVE, grip, 145);
        drawRows();
        assertSame(mView.getChildAt(1), actions.mTarget);
        actions.mTarget = null;

        // Destination eligibility is evaluated on movement, never by the draw pass.
        mRows.mRemoveAtDestination = mView;
        touch(MotionEvent.ACTION_MOVE, grip, 245);
        assertNull(mRows.mRemoveAtDestination);
        drawRows();
        assertNull(actions.mTarget);
        assertEquals(0f, source.getTranslationY(), 0f);
        touch(MotionEvent.ACTION_UP, grip, 245);
        assertEquals(0, actions.mCalls);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void drawingAStationaryMarkerDoesNotAskForDragPermissionAgain() {
        final HandleActions actions = attachHandles();
        final View source = mView.getChildAt(0);
        final int grip = source.getLeft() + 35;
        down(grip, 40);
        assertTrue(mView.onLongClick(source));
        touch(MotionEvent.ACTION_MOVE, grip, 245);
        final int checks = actions.mChecks;
        drawRows();
        drawRows();
        assertEquals(2, actions.mTo);
        assertEquals(checks, actions.mChecks);
        touch(MotionEvent.ACTION_CANCEL, grip, 245);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theMarkerAccountsForHostScrollExactlyOnce() {
        final HandleActions actions = attachHandles();
        final View source = mView.getChildAt(0);
        final int grip = source.getLeft() + 35;
        mView.scrollTo(0, 10);
        down(grip, 30);
        assertTrue(mView.onLongClick(source));
        touch(MotionEvent.ACTION_MOVE, grip, 235);
        final Bitmap image = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        mHost.draw(new Canvas(image));
        assertEquals(2, actions.mTo);
        assertEquals(Color.MAGENTA, image.getPixel(grip, 191));
        assertNotEquals(Color.MAGENTA, image.getPixel(grip, 181));
        touch(MotionEvent.ACTION_CANCEL, grip, 235);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void aDisabledOverlappingRowBlocksTheDestinationBeneathIt() {
        final HandleActions actions = attachHandles();
        final View source = mView.getChildAt(0);
        final int grip = source.getLeft() + 35;
        final View cover = mView.getChildAt(2);
        cover.setEnabled(false);
        cover.setTranslationY(-100);
        down(grip, 40);
        assertTrue(mView.onLongClick(source));
        touch(MotionEvent.ACTION_MOVE, grip, 145);
        drawRows();
        assertNull(actions.mTarget);
        touch(MotionEvent.ACTION_UP, grip, 145);
        assertEquals(0, actions.mCalls);
    }

    @Test
    public void aPickedRowRisesAboveItsNeighborsAndReturnsToItsOriginalDepth() {
        final HandleActions actions = attachHandles();
        final View source = mView.getChildAt(0);
        final int grip = source.getLeft() + 35;
        source.setElevation(2f);
        source.setTranslationZ(3f);
        final View destination = mView.getChildAt(1);
        destination.setElevation(9f);
        down(grip, 40);
        assertTrue(mView.onLongClick(source));
        touch(MotionEvent.ACTION_MOVE, grip, 140);
        assertTrue(source.getZ() > destination.getZ());
        touch(MotionEvent.ACTION_CANCEL, grip, 140);
        assertEquals(3f, source.getTranslationZ(), 0f);
        assertEquals(2f, source.getElevation(), 0f);
        down(grip, 40);
        assertTrue(mView.onLongClick(source));
        touch(MotionEvent.ACTION_MOVE, grip, 140);
        touch(MotionEvent.ACTION_UP, grip, 140);
        assertEquals(3f, source.getTranslationZ(), 0f);
        assertEquals(1, actions.mDestination);
    }

    private void drawRows() {
        mView.draw(new Canvas(Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)));
    }

    private HandleActions attachHandles() {
        final HandleActions actions = new HandleActions();
        mRows = new GripRows();
        mView.setAdapter(mRows);
        mView.setOnItemGestureListener(actions);
        layout();
        return actions;
    }

    private static final class HandleActions extends Actions {
        private final Paint mPaint = new Paint();
        private int mChecks;
        private int mLookups;
        private boolean mNoHandle;
        private AbstractAdapterView<?, ?> mRemoveOnLookup;
        private AbstractAdapterView<?, ?> mRemoveOnCheck;
        private AbstractAdapterView<?, ?> mRemoveOnSwipe;

        @Override
        public boolean canSwipe(final int position, final int direction) {
            if (mRemoveOnSwipe != null) mRemoveOnSwipe.setOnItemGestureListener(null);
            return super.canSwipe(position, direction);
        }

        private View mHandle;
        private View mTarget;
        private int mFrom = -1;
        private int mTo = -1;

        @Override
        public boolean canDrag(final int position) {
            mChecks++;
            if (mRemoveOnCheck != null) mRemoveOnCheck.setOnItemGestureListener(null);
            return super.canDrag(position);
        }

        @Override
        public View getDragHandle(final View row, final int position) {
            mLookups++;
            if (mRemoveOnLookup != null) mRemoveOnLookup.setOnItemGestureListener(null);
            if (mNoHandle) return null;
            return mHandle != null ? mHandle : row.findViewById(GripRows.HANDLE);
        }

        @Override
        public void onDrawDropTarget(
                final Canvas canvas, final View target, final int from, final int to) {
            mTarget = target;
            mFrom = from;
            mTo = to;
            mPaint.setColor(Color.MAGENTA);
            canvas.drawRect(-20, -20, target.getWidth() + 20, 4, mPaint);
            canvas.translate(25, 45);
        }
    }

    private static final class GripRows extends Rows {
        static final int HANDLE = 902;

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            if (recycled instanceof FrameLayout) return recycled;
            final FrameLayout row = new FrameLayout(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            final FrameLayout group = new FrameLayout(parent.getContext());
            final FrameLayout.LayoutParams panel = new FrameLayout.LayoutParams(68, 76);
            panel.leftMargin = 12;
            panel.topMargin = 15;
            row.addView(group, panel);
            final View handle = new View(parent.getContext());
            handle.setId(HANDLE);
            final FrameLayout.LayoutParams grip = new FrameLayout.LayoutParams(28, 36);
            grip.leftMargin = 6;
            grip.topMargin = 8;
            group.addView(handle, grip);
            group.scrollTo(2, 0);
            handle.setTranslationX(7);
            return row;
        }
    }

    private static class Actions implements OnItemGestureListener {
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

    private static class Rows extends IncrementalAdapter {
        static final float ALPHA = 0.75f;
        int mCount = 8;
        int mDisabled = -1;
        private AbstractAdapterView<?, ?> mRemoveAtDestination;

        @Override
        public boolean isEnabled(final int position) {
            if (position == 2 && mRemoveAtDestination != null) {
                final AbstractAdapterView<?, ?> host = mRemoveAtDestination;
                mRemoveAtDestination = null;
                host.setOnItemGestureListener(null);
            }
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
