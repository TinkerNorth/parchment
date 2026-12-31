// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/**
 * Empirical ecosystem interop tests covering the 3-layer touch-intercept contract ({@code
 * ViewPager2} scoped pre-slop disallow with sub-slop boundary/cross-axis release, outer {@link
 * AbstractAdapterView} child-scroll deferral, and {@code NestedVerticalListTest} vertical
 * non-regression), the zero-dependency {@link NestedTouchConnection} SPI (restoring {@code
 * EdgeEffect} stretch), deferred {@code dispatchNestedFling(..., true)} at natural fling completion
 * (M3 {@code TopAppBar}), and index-0 {@code TYPE_NON_TOUCH} fling ({@code AppBarLayout}
 * expansion).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class NestedViewPager2AndAppBarLayoutInteropTest {
    private static final int WIDTH = 400;
    private static final int HEIGHT = 600;
    private static final int ITEM_EXTENT = 120;

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;
    private int mTouchSlop;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        mTouchSlop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
    }

    @After
    public void tearDown() {
        if (mController != null) {
            mController.destroy();
        }
    }

    @Test
    public void layerCClaimsPreSlopInsideHorizontalPagerAndReleasesSubSlopOnCrossAxisOrBoundary() {
        final RecordingPagerParent pager = new RecordingPagerParent(mActivity, true, false);
        final ListView<AxisAdapter> carousel = inflateHorizontalList();
        carousel.setNestedScrollingEnabled(false);
        carousel.setAdapter(new AxisAdapter(mActivity, 20, ITEM_EXTENT, false));
        pager.addView(carousel, new FrameLayout.LayoutParams(WIDTH, 200));
        mRoot.addView(pager, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(pager, WIDTH, HEIGHT);

        // At index 0: canScrollHorizontally(+1) is true, canScrollHorizontally(-1) is false.
        assertThat(carousel.canScrollHorizontally(1)).isTrue();
        assertThat(carousel.canScrollHorizontally(-1)).isFalse();

        // 1. ACTION_DOWN inside ViewPager2-like horizontal ancestor claims pre-slop disallow.
        final float subSlop = Math.max(2f, mTouchSlop * 0.6f);
        dispatch(carousel, MotionEvent.ACTION_DOWN, 0L, 200f, 100f);
        assertThat(pager.mDisallowHistory).containsExactly(true);

        // Sub-slop drag RIGHT (dx > 0 -> scrollDir = -1, at start boundary!) must release!
        dispatch(carousel, MotionEvent.ACTION_MOVE, 16L, 200f + subSlop, 100f);
        assertThat(pager.mDisallowHistory).containsExactly(true, false);
        dispatch(carousel, MotionEvent.ACTION_UP, 32L, 200f + subSlop, 100f);

        // 2. Sub-slop VERTICAL (cross-axis) drag must also release to vertical scroll parent.
        pager.mDisallowHistory.clear();
        dispatch(carousel, MotionEvent.ACTION_DOWN, 100L, 200f, 100f);
        assertThat(pager.mDisallowHistory).containsExactly(true);
        dispatch(carousel, MotionEvent.ACTION_MOVE, 116L, 200f, 100f + subSlop);
        assertThat(pager.mDisallowHistory).containsExactly(true, false);
        dispatch(carousel, MotionEvent.ACTION_UP, 132L, 200f, 100f + subSlop);

        // 3. Scrollable horizontal drag LEFT (dx < 0 -> scrollDir = +1) keeps disallow held.
        pager.mDisallowHistory.clear();
        dispatch(carousel, MotionEvent.ACTION_DOWN, 200L, 200f, 100f);
        dispatch(carousel, MotionEvent.ACTION_MOVE, 216L, 200f - subSlop, 100f);
        assertThat(pager.mDisallowHistory).containsExactly(true);
        dispatch(carousel, MotionEvent.ACTION_UP, 232L, 200f - subSlop, 100f);
    }

    @Test
    public void acceptedNestedScrollPreventsEarlySwipeClaimOnFirstDown() {
        final RecordingPagerParent pager = new RecordingPagerParent(mActivity, true, true);
        final ListView<AxisAdapter> list = mountSwipeList(pager);
        list.setOnItemGestureListener(new LeftOnlySwipe());
        dispatch(list, MotionEvent.ACTION_DOWN, 0L, 200f, 50f);
        assertThat(list.hasNestedScrollingParent()).isTrue();
        assertThat(pager.mDisallowHistory).isEmpty();
        dispatch(list, MotionEvent.ACTION_CANCEL, 16L, 200f, 50f);
    }

    @Test
    public void acceptedNestedScrollPreventsEarlyCardClaimOnFirstDown() {
        final RecordingPagerParent pager = new RecordingPagerParent(mActivity, true, true);
        final ListView<AxisAdapter> list = mountSwipeList(pager);
        final CardDeckTouchController deck = new CardDeckTouchController();
        deck.attach(list);
        final View front = deck.findCardInZOrder(null);
        assertThat(front).isNotNull();
        final float y = front.getTop() + 10f;
        dispatch(list, MotionEvent.ACTION_DOWN, 0L, 200f, y);
        assertThat(list.hasNestedScrollingParent()).isTrue();
        assertThat(pager.mDisallowHistory).isEmpty();
        dispatch(list, MotionEvent.ACTION_CANCEL, 16L, 200f, y);
        list.setNestedScrollingEnabled(false);
        dispatch(list, MotionEvent.ACTION_DOWN, 32L, 200f, y);
        assertThat(pager.mDisallowHistory).containsExactly(true);
        dispatch(list, MotionEvent.ACTION_CANCEL, 48L, 200f, y);
        assertThat(pager.mDisallowHistory).containsExactly(true, false);
        deck.close();
    }

    @Test
    public void verticalListUnderPagerHoldsOnlySupportedSwipeDirectionUntilClaim() {
        final RecordingPagerParent pager = new RecordingPagerParent(mActivity, true, false);
        final ListView<AxisAdapter> list = mountSwipeList(pager);
        list.setOnItemGestureListener(new LeftOnlySwipe());
        final float subSlop = mTouchSlop * 0.75f;
        dispatch(list, MotionEvent.ACTION_DOWN, 0L, 200f, 50f);
        dispatch(list, MotionEvent.ACTION_MOVE, 16L, 200f - subSlop, 50f);
        assertThat(pager.mDisallowHistory).containsExactly(true);
        dispatch(list, MotionEvent.ACTION_CANCEL, 32L, 200f, 50f);
        assertThat(pager.mDisallowHistory).containsExactly(true, false);

        pager.mDisallowHistory.clear();
        dispatch(list, MotionEvent.ACTION_DOWN, 64L, 200f, 50f);
        dispatch(list, MotionEvent.ACTION_MOVE, 80L, 200f + subSlop, 50f);
        assertThat(pager.mDisallowHistory).containsExactly(true, false);
        dispatch(list, MotionEvent.ACTION_CANCEL, 96L, 200f, 50f);
    }

    private ListView<AxisAdapter> mountSwipeList(final RecordingPagerParent parent) {
        final ListView<AxisAdapter> list = new ListView<>(mActivity);
        list.setNestedScrollingEnabled(true);
        list.setSnapAlignment(SnapAlignment.START);
        list.setAdapter(new AxisAdapter(mActivity, 5, ITEM_EXTENT, true));
        parent.addView(list, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        mRoot.addView(parent, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(parent, WIDTH, HEIGHT);
        final View first = ((AbstractAdapterView<?, ?>) list).sceneLayout().getViewForPosition(0);
        assertThat(first).isNotNull();
        assertThat(new ItemGestureBounds(list).contains(first, first, 200f, 50f)).isTrue();
        return list;
    }

    private static final class LeftOnlySwipe implements OnItemGestureListener {
        @Override
        public boolean canDrag(final int position) {
            return false;
        }

        @Override
        public boolean canSwipe(final int position, final int direction) {
            return direction == View.FOCUS_LEFT;
        }

        @Override
        public boolean onMove(final int from, final int to) {
            return false;
        }

        @Override
        public boolean onSwipe(final int position, final int direction) {
            return true;
        }
    }

    @Test
    public void layerCNeverClaimsActionDownInsideVerticalOrNonHorizontalParents() {
        // Regression guard for NestedVerticalListTest / DrawerLayout / SwipeRefreshLayout:
        // vertical ListView with nestedScrollingEnabled=false inside vertical-only parent must NOT
        // claim requestDisallowInterceptTouchEvent(true) on ACTION_DOWN.
        final RecordingPagerParent verticalParent =
                new RecordingPagerParent(mActivity, false, true);
        final ListView<AxisAdapter> verticalChild = new ListView<>(mActivity);
        verticalChild.setNestedScrollingEnabled(false);
        verticalChild.setAdapter(new AxisAdapter(mActivity, 20, ITEM_EXTENT, true));
        verticalParent.addView(verticalChild, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        mRoot.addView(verticalParent, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(verticalParent, WIDTH, HEIGHT);

        dispatch(verticalChild, MotionEvent.ACTION_DOWN, 0L, 200f, 300f);
        assertThat(verticalParent.mDisallowHistory).isEmpty();
        dispatch(verticalChild, MotionEvent.ACTION_CANCEL, 16L, 200f, 300f);

        // Even a horizontal child inside a DrawerLayout/SwipeRefreshLayout-like parent that
        // reports canScrollHorizontally == false must NOT claim ACTION_DOWN pre-slop disallow.
        final RecordingPagerParent drawerLikeParent =
                new RecordingPagerParent(mActivity, false, false);
        final ListView<AxisAdapter> horizontalChild = inflateHorizontalList();
        horizontalChild.setNestedScrollingEnabled(false);
        horizontalChild.setAdapter(new AxisAdapter(mActivity, 20, ITEM_EXTENT, false));
        drawerLikeParent.addView(horizontalChild, new FrameLayout.LayoutParams(WIDTH, 200));
        mRoot.addView(drawerLikeParent, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(drawerLikeParent, WIDTH, HEIGHT);

        dispatch(horizontalChild, MotionEvent.ACTION_DOWN, 100L, 20f, 100f);
        assertThat(drawerLikeParent.mDisallowHistory).isEmpty();
        dispatch(horizontalChild, MotionEvent.ACTION_CANCEL, 116L, 20f, 100f);
    }

    @Test
    public void layerBOuterAdapterViewDefersInterceptToScrollableSameAxisInnerCollection() {
        final ListView<NestedListAdapter> outer = new ListView<>(mActivity);
        final ListView<AxisAdapter> inner = new ListView<>(mActivity);
        inner.setAdapter(new AxisAdapter(mActivity, 20, ITEM_EXTENT, true));
        outer.setAdapter(new NestedListAdapter(mActivity, inner, 8));
        mRoot.addView(outer, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(outer, WIDTH, HEIGHT);
        layoutExact(inner, WIDTH, 300);

        assertThat(inner.canScrollVertically(1)).isTrue();
        final float dragY = mTouchSlop + 30f;
        final MotionEvent down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 100f, 200f, 0);
        final MotionEvent move =
                MotionEvent.obtain(0L, 16L, MotionEvent.ACTION_MOVE, 100f, 200f - dragY, 0);
        try {
            assertThat(outer.onInterceptTouchEvent(down)).isFalse();
            // Dragging upward inside the scrollable inner vertical list: outer must NOT intercept.
            assertThat(outer.onInterceptTouchEvent(move)).isFalse();
        } finally {
            down.recycle();
            move.recycle();
        }
    }

    @Test
    public void nestedTouchConnectionRestoresEdgeEffectStretchWhenParentConsumesZeroPixels() {
        final NestedScrollParent parent = new NestedScrollParent(mActivity);
        final ListView<AxisAdapter> list = new ListView<>(mActivity);
        list.setNestedScrollingEnabled(true);
        list.setAdapter(new AxisAdapter(mActivity, 20, ITEM_EXTENT, true));
        parent.addView(list, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        mRoot.addView(parent, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(parent, WIDTH, HEIGHT);

        final RecordingEdgeFactory edges1 = new RecordingEdgeFactory(mActivity);
        list.setEdgeEffectFactory(edges1);
        final RecordingNestedConnection conn = new RecordingNestedConnection();
        conn.mParentTouchConsumeY = 0; // Parent accepts session but consumes 0px!
        list.setNestedTouchConnection(conn);

        // Overscroll downward at index 0 -> unconsumed dy < 0, parent consumes 0 -> EdgeEffect
        // pulls cleanly!
        final float drag = mTouchSlop + 80f;
        dispatch(list, MotionEvent.ACTION_DOWN, 0L, 100f, 100f);
        dispatch(list, MotionEvent.ACTION_MOVE, 16L, 100f, 100f + drag);
        assertThat(conn.mTouchScrollCalls).isGreaterThan(0);
        assertThat(edges1.mPullCount).isGreaterThan(0);
        dispatch(list, MotionEvent.ACTION_UP, 32L, 100f, 100f + drag);

        // Now configure parent to consume 100% of unconsumed delta -> EdgeEffect must NOT pull.
        final ListView<AxisAdapter> list2 = new ListView<>(mActivity);
        final RecordingEdgeFactory edges2 = new RecordingEdgeFactory(mActivity);
        list2.setEdgeEffectFactory(edges2);
        list2.setNestedScrollingEnabled(true);
        list2.setAdapter(new AxisAdapter(mActivity, 20, ITEM_EXTENT, true));
        parent.removeAllViews();
        parent.addView(list2, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(parent, WIDTH, HEIGHT);

        final RecordingNestedConnection consumingConn = new RecordingNestedConnection();
        consumingConn.mConsumeAllUnconsumed = true;
        list2.setNestedTouchConnection(consumingConn);

        dispatch(list2, MotionEvent.ACTION_DOWN, 100L, 100f, 100f);
        dispatch(list2, MotionEvent.ACTION_MOVE, 116L, 100f, 100f + drag);
        assertThat(consumingConn.mTouchScrollCalls).isGreaterThan(0);
        assertThat(edges2.mPullCount).isZero();
        dispatch(list2, MotionEvent.ACTION_UP, 132L, 100f, 100f + drag);
    }

    @Test
    public void indexZeroFlingStartsNonTouchAndDefersDispatchNestedFlingUntilNaturalCompletion() {
        final NestedScrollParent parent = new NestedScrollParent(mActivity);
        final ListView<AxisAdapter> list = new ListView<>(mActivity);
        list.setNestedScrollingEnabled(true);
        list.setAdapter(new AxisAdapter(mActivity, 20, ITEM_EXTENT, true));
        parent.addView(list, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        mRoot.addView(parent, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(parent, WIDTH, HEIGHT);

        // At index 0, child cannot scroll further downward (direction = -1).
        assertThat(list.canScrollVertically(-1)).isFalse();

        final RecordingNestedConnection conn = new RecordingNestedConnection();
        list.setNestedFlingConnection(conn);
        final NestedDrag nestedDrag = ((AbstractAdapterView<?, ?>) list).nestedDrag();
        nestedDrag.start();

        // Prepare downward fling (velocityY = +2400 -> nested y = -2400, direction = -1).
        // With mFlingConnection != null, must return FLING_SHARED even at index 0 and DEFER
        // dispatchNestedFling(..., true) until natural completeFling().
        final int mode = nestedDrag.prepareFling(0f, 2_400f);
        assertThat(mode).isEqualTo(NestedDrag.FLING_SHARED);
        assertThat(conn.mFlingStarts).isOne();
        assertThat(parent.mNestedFlingCalls).isZero();

        // Natural completion closes TYPE_NON_TOUCH and dispatches deferred
        // post-fling(consumed=true).
        nestedDrag.completeFling();
        assertThat(conn.mFlingStops).isOne();
        assertThat(parent.mNestedFlingCalls).isOne();
        assertThat(parent.mLastFlingConsumed).isTrue();
        assertThat(parent.mLastFlingVelocityY).isEqualTo(-2_400f);

        // Interrupting a fling via stopFling() (e.g., ACTION_DOWN / stopScroll) must NOT fire
        // the deferred dispatchNestedFling.
        parent.mNestedFlingCalls = 0;
        nestedDrag.start();
        assertThat(nestedDrag.prepareFling(0f, 1_800f)).isEqualTo(NestedDrag.FLING_SHARED);
        nestedDrag.stopFling();
        assertThat(conn.mFlingStops).isEqualTo(2);
        assertThat(parent.mNestedFlingCalls).isZero();
    }

    @Test
    public void
            outerVerticalListScrollsWhenDraggingVerticallyOverHorizontalShelfWithShortButtons() {
        // Reproduces
        // ShelfHistoryInstrumentedTest#nativeFeedSeparatesPhysicalHorizontalAndVerticalDrags:
        // a horizontal shelf nested inside an outer vertical ListView contains 44px-tall Buttons
        // whose TextView.canScrollVertically(+1) returns true despite having no MovementMethod.
        final ListView<ButtonShelfFeedAdapter> outer = new ListView<>(mActivity);
        outer.setItemViewCacheSize(0);
        outer.setItemPrefetchEnabled(false);
        final ButtonShelfFeedAdapter outerAdapter = new ButtonShelfFeedAdapter(mActivity, this);
        outer.setAdapter(outerAdapter);
        mRoot.addView(outer, new FrameLayout.LayoutParams(240, 176));
        layoutExact(outer, 240, 176);

        final ListView<OverflowButtonCardAdapter> firstShelf = outerAdapter.mShelves.get(0);
        final ListView<OverflowButtonCardAdapter> secondShelf = outerAdapter.mShelves.get(1);
        assertThat(firstShelf).isNotNull();
        assertThat(secondShelf).isNotNull();

        final View button = secondShelf.getChildAt(1).findViewById(android.R.id.button1);
        assertThat(button).isInstanceOf(Button.class);
        assertThat(((Button) button).getMovementMethod()).isNull();
        assertThat(button.canScrollVertically(1)).isTrue();

        // 1. Horizontal drag on first shelf scrolls shelf and leaves outer list at 0.
        final int outerTopBeforeHorizontal = outer.getChildAt(0).getTop();
        final int shelf1LeftBefore = firstShelf.getChildAt(0).getLeft();
        dispatchDrag(outer, 190f, 44f, -136f, 0f, 0L);
        assertThat(outer.getChildAt(0).getTop()).isEqualTo(outerTopBeforeHorizontal);
        assertThat(firstShelf.getChildAt(0).getLeft()).isLessThan(shelf1LeftBefore);

        // 2. Vertical drag on second shelf (over its short overflowing Button) must scroll the
        // outer vertical ListView and leave the touched horizontal shelf untouched.
        final int outerBeforeVertical =
                outer.getPositionForView(outer.getChildAt(0)) * 88 - outer.getChildAt(0).getTop();
        final int shelf2LeftBefore = secondShelf.getChildAt(0).getLeft();
        dispatchDrag(outer, 128f, 88f + 66f, 0f, -106f, 300L);
        final int outerAfterVertical =
                outer.getPositionForView(outer.getChildAt(0)) * 88 - outer.getChildAt(0).getTop();
        assertThat(secondShelf.getChildAt(0).getLeft()).isEqualTo(shelf2LeftBefore);
        assertThat(outerAfterVertical).isGreaterThan(outerBeforeVertical);
    }

    @Test
    public void disablingNestedScrollOnVerticalListDoesNotDisallowParentInterceptDuringMove() {
        // Reproduces
        // NestedVerticalListTest#disablingNestedScrollLeavesTheGestureAvailableToTheColumn:
        // when nested scrolling is disabled on a scrollable vertical ListView inside a Compose
        // AndroidViewHolder/LazyColumn-like parent, dragging vertically must NOT call
        // parent.requestDisallowInterceptTouchEvent(true), leaving the gesture available to parent.
        final RecordingPagerParent composeLikeParent =
                new RecordingPagerParent(mActivity, false, true);
        final ListView<AxisAdapter> child = new ListView<>(mActivity);
        child.setAdapter(new AxisAdapter(mActivity, 40, ITEM_EXTENT, true));
        composeLikeParent.addView(child, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        mRoot.addView(composeLikeParent, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(composeLikeParent, WIDTH, HEIGHT);

        child.setNestedScrollingEnabled(false);
        assertThat(child.canScrollVertically(1)).isTrue();

        final float dragPastSlop = mTouchSlop + 48f;
        dispatch(child, MotionEvent.ACTION_DOWN, 0L, 200f, 320f);
        dispatch(child, MotionEvent.ACTION_MOVE, 16L, 200f, 320f - dragPastSlop);
        dispatch(child, MotionEvent.ACTION_MOVE, 32L, 200f, 320f - dragPastSlop * 2f);
        assertThat(composeLikeParent.mDisallowHistory).doesNotContain(true);
        dispatch(child, MotionEvent.ACTION_CANCEL, 48L, 200f, 320f - dragPastSlop * 2f);

        // Re-enabling nested scrolling restores normal drag-claim disallow on scrollable moves.
        composeLikeParent.mDisallowHistory.clear();
        child.setNestedScrollingEnabled(true);
        dispatch(child, MotionEvent.ACTION_DOWN, 100L, 200f, 320f);
        dispatch(child, MotionEvent.ACTION_MOVE, 116L, 200f, 320f - dragPastSlop);
        assertThat(composeLikeParent.mDisallowHistory).contains(true);
        dispatch(child, MotionEvent.ACTION_UP, 132L, 200f, 320f - dragPastSlop);
    }

    @Test
    public void expandedScrollViewKeepsDragBeginningInsideItsVisibleEdge() {
        final ScrollView child = mountScrollableRow();
        child.setScaleX(1.2f);
        assertChildDrag(child, 95f);
    }

    @Test
    public void shrunkenScrollViewLeavesItsOldBoundsToOuterList() {
        final ScrollView child = mountScrollableRow();
        child.setScaleX(0.8f);
        assertOuterDrag(child, 105f);
    }

    @Test
    public void nestedScaleAndScrollOffsetsAreMappedAtEachLevel() {
        final ScrollView child = mountScrollableRow();
        final View row = (View) child.getParent();
        row.setPivotX(0f);
        row.setScaleX(0.75f);
        row.setTranslationX(12f);
        row.scrollTo(20, 0);
        child.setScaleX(1.2f);
        // x=67.5 maps to 94 in row content, then to 3.33 in child coordinates.
        assertChildDrag(child, 67.5f);
    }

    @Test
    public void fractionalTranslationPreservesTheLastSubpixelInsideTheRightEdge() {
        final ScrollView child = mountScrollableRow();
        child.setTranslationX(0.25f);
        assertChildDrag(child, 200.125f);
    }

    @Test
    public void collapsedScrollViewDoesNotBlockDragAtItsFormerCenter() {
        final ScrollView child = mountScrollableRow();
        child.setScaleX(0f);
        assertOuterDrag(child, 150f);
    }

    @Test
    public void transformedChildAtItsScrollLimitLeavesTheDragToItsParent() {
        final ScrollView child = mountScrollableRow();
        child.setScaleX(1.2f);
        child.scrollTo(0, 1_200);
        assertThat(child.canScrollVertically(1)).isFalse();
        assertOuterDrag(child, 95f);
    }

    @Test
    public void mirroredChildAtItsLeadingEdgeSeesTheReverseDragDirection() {
        final ScrollView child = mountScrollableRow();
        child.setScaleY(-1f);
        assertOuterDrag(child, 150f);
    }

    @Test
    public void mirroredChildAtItsTrailingEdgeCanConsumeTheReverseDrag() {
        final ScrollView child = mountScrollableRow();
        child.setScaleY(-1f);
        child.scrollTo(0, 1_200);
        final int end = child.getScrollY();
        assertThat(child.canScrollVertically(1)).isFalse();
        final View row = (View) child.getParent();
        dispatchDrag((View) row.getParent(), 150f, 200f, 0f, -150f, 0L);
        assertThat(child.getScrollY()).isLessThan(end);
        assertThat(row.getTop()).isZero();
    }

    @Test
    public void movingOutOfTransformedBoundsAfterDragStartsKeepsTheChildInControl() {
        shrinkDuringDrag(true);
    }

    @Test
    public void shrinkingBeforeSlopDoesNotStealTheDragFromTheDownRecipient() {
        shrinkDuringDrag(false);
    }

    private void shrinkDuringDrag(final boolean moveBeforeResize) {
        final ScrollView child = mountScrollableRow();
        final View row = (View) child.getParent();
        final View outer = (View) row.getParent();
        child.setScaleX(1.2f);
        dispatch(outer, MotionEvent.ACTION_DOWN, 0L, 95f, 200f);
        if (moveBeforeResize) dispatch(outer, MotionEvent.ACTION_MOVE, 16L, 95f, 150f);
        child.setScaleX(0.8f);
        dispatch(outer, MotionEvent.ACTION_MOVE, 32L, 95f, 100f);
        dispatch(outer, MotionEvent.ACTION_MOVE, 48L, 95f, 50f);
        dispatch(outer, MotionEvent.ACTION_CANCEL, 64L, 95f, 50f);
        assertThat(child.getScrollY()).isGreaterThan(0);
        assertThat(row.getTop()).isZero();
    }

    @Test
    public void expandingUnderAnUnrelatedDownDoesNotClaimTheDrag() {
        final ScrollView child = mountScrollableRow();
        final View row = (View) child.getParent();
        final View outer = (View) row.getParent();
        child.setScaleX(0.8f);
        dispatch(outer, MotionEvent.ACTION_DOWN, 0L, 105f, 200f);
        child.setScaleX(1.2f);
        dispatch(outer, MotionEvent.ACTION_MOVE, 16L, 105f, 150f);
        dispatch(outer, MotionEvent.ACTION_MOVE, 32L, 105f, 100f);
        dispatch(outer, MotionEvent.ACTION_MOVE, 48L, 105f, 50f);
        dispatch(outer, MotionEvent.ACTION_CANCEL, 64L, 105f, 50f);
        assertThat(child.getScrollY()).isZero();
        assertThat(row.getTop()).isLessThan(0);
    }

    @Test
    public void scrollabilityIsCheckedWhenSlopIsCrossed() {
        final ScrollView child = mountScrollableRow();
        final View row = (View) child.getParent();
        final View outer = (View) row.getParent();
        child.setScaleX(1.2f);
        dispatch(outer, MotionEvent.ACTION_DOWN, 0L, 95f, 200f);
        child.scrollTo(0, 1_200);
        assertThat(child.canScrollVertically(1)).isFalse();
        dispatch(outer, MotionEvent.ACTION_MOVE, 16L, 95f, 150f);
        dispatch(outer, MotionEvent.ACTION_MOVE, 32L, 95f, 100f);
        dispatch(outer, MotionEvent.ACTION_MOVE, 48L, 95f, 50f);
        dispatch(outer, MotionEvent.ACTION_CANCEL, 64L, 95f, 50f);
        assertThat(row.getTop()).isLessThan(0);
    }

    @Test
    public void rotatedChildLeavesLocalHorizontalSwipesToItsParent() {
        final ScrollView child = mountScrollableRow();
        child.setRotation(-90f);
        assertOuterDrag(child, 150f);
    }

    @Test
    public void decorativeOverlayLeavesTheDragToTheExpandedScrollViewBelow() {
        final ScrollView child = mountScrollableRow();
        child.setScaleX(1.2f);
        addOverlay(child, false);
        assertChildDrag(child, 95f);
    }

    @Test
    public void clickableOverlayBlocksTheScrollViewBelow() {
        final ScrollView child = mountScrollableRow();
        child.setScaleX(1.2f);
        addOverlay(child, true);
        assertOuterDrag(child, 95f);
    }

    private void addOverlay(final ScrollView child, final boolean clickable) {
        final FrameLayout row = (FrameLayout) child.getParent();
        final View overlay = new View(mActivity);
        overlay.setClickable(clickable);
        row.addView(overlay, new FrameLayout.LayoutParams(WIDTH, 300));
        layoutExact(row, WIDTH, 300);
    }

    private ScrollView mountScrollableRow() {
        final ListView<NestedListAdapter> outer =
                new ListView<>(mActivity, Orientation.vertical, SnapPosition.onScreen);
        final FrameLayout row = new FrameLayout(mActivity);
        row.setClickable(true);
        final ScrollView child = new ScrollView(mActivity);
        final View content = new View(mActivity);
        content.setMinimumHeight(1_200);
        child.addView(content, new FrameLayout.LayoutParams(100, 1_200));
        final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(100, 300);
        params.leftMargin = 100;
        row.addView(child, params);
        outer.setAdapter(new NestedListAdapter(mActivity, row, 8));
        mRoot.addView(outer, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layoutExact(outer, WIDTH, HEIGHT);
        assertThat(child.isAttachedToWindow()).isTrue();
        assertThat(child.getLeft()).isEqualTo(100);
        assertThat(child.getRight()).isEqualTo(200);
        assertThat(child.canScrollVertically(1)).isTrue();
        assertThat(row.getTop()).isZero();
        assertThat(outer.canScrollVertically(1)).isTrue();
        return child;
    }

    private static void assertChildDrag(final ScrollView child, final float x) {
        final View row = (View) child.getParent();
        dispatchDrag((View) row.getParent(), x, 200f, 0f, -150f, 0L);
        assertThat(child.getScrollY()).isGreaterThan(0);
        assertThat(row.getTop()).isZero();
    }

    private static void assertOuterDrag(final ScrollView child, final float x) {
        final View row = (View) child.getParent();
        final int scrollY = child.getScrollY();
        dispatchDrag((View) row.getParent(), x, 200f, 0f, -150f, 0L);
        assertThat(child.getScrollY()).isEqualTo(scrollY);
        assertThat(row.getTop()).isLessThan(0);
    }

    private static void dispatchDrag(
            final View target,
            final float startX,
            final float startY,
            final float dx,
            final float dy,
            final long downTime) {
        final MotionEvent down =
                MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, startX, startY, 0);
        try {
            target.dispatchTouchEvent(down);
        } finally {
            down.recycle();
        }
        for (int step = 6; step <= 12; step++) {
            final float fraction = step / 12f;
            final MotionEvent move =
                    MotionEvent.obtain(
                            downTime,
                            downTime + step * 16L,
                            MotionEvent.ACTION_MOVE,
                            startX + dx * fraction,
                            startY + dy * fraction,
                            0);
            try {
                target.dispatchTouchEvent(move);
            } finally {
                move.recycle();
            }
        }
        final MotionEvent up =
                MotionEvent.obtain(
                        downTime,
                        downTime + 250L,
                        MotionEvent.ACTION_UP,
                        startX + dx,
                        startY + dy,
                        0);
        try {
            target.dispatchTouchEvent(up);
        } finally {
            up.recycle();
        }
    }

    @SuppressWarnings("unchecked")
    private <T extends BaseAdapter> ListView<T> inflateHorizontalList() {
        return (ListView<T>)
                View.inflate(mActivity, R.layout.attribute_parsing_inflated_horizontal, null);
    }

    private static void dispatch(
            final View target, final int action, final long timeMs, final float x, final float y) {
        final MotionEvent event = MotionEvent.obtain(0L, timeMs, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static void layoutExact(final View view, final int width, final int height) {
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, width, height);
    }

    private static final class RecordingEdgeFactory implements CollectionEdgeEffectFactory {
        private final Context mContext;
        int mPullCount;

        RecordingEdgeFactory(final Context context) {
            mContext = context;
        }

        @Override
        public EdgeEffect createEdgeEffect(final AbstractAdapterView<?, ?> host, final int edge) {
            return new EdgeEffect(mContext) {
                @Override
                public void onPull(final float deltaDistance) {
                    mPullCount++;
                    super.onPull(deltaDistance);
                }

                @Override
                public void onPull(final float deltaDistance, final float displacement) {
                    mPullCount++;
                    super.onPull(deltaDistance, displacement);
                }
            };
        }
    }

    private static final class RecordingPagerParent extends FrameLayout {
        private final boolean mCanScrollH;
        private final boolean mCanScrollV;
        final List<Boolean> mDisallowHistory = new ArrayList<>();

        RecordingPagerParent(
                final Context context, final boolean canScrollH, final boolean canScrollV) {
            super(context);
            mCanScrollH = canScrollH;
            mCanScrollV = canScrollV;
        }

        @Override
        public boolean onStartNestedScroll(
                final View child, final View target, final int nestedScrollAxes) {
            return mCanScrollV && (nestedScrollAxes & View.SCROLL_AXIS_VERTICAL) != 0;
        }

        @Override
        public boolean canScrollHorizontally(final int direction) {
            return mCanScrollH;
        }

        @Override
        public boolean canScrollVertically(final int direction) {
            return mCanScrollV;
        }

        @Override
        public void requestDisallowInterceptTouchEvent(final boolean disallowIntercept) {
            mDisallowHistory.add(disallowIntercept);
            super.requestDisallowInterceptTouchEvent(disallowIntercept);
        }
    }

    private static final class NestedScrollParent extends FrameLayout {
        int mNestedFlingCalls;
        boolean mLastFlingConsumed;
        float mLastFlingVelocityY;

        NestedScrollParent(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(
                final View child, final View target, final int nestedScrollAxes) {
            return (nestedScrollAxes & View.SCROLL_AXIS_VERTICAL) != 0;
        }

        @Override
        public boolean onNestedPreFling(
                final View target, final float velocityX, final float velocityY) {
            return false;
        }

        @Override
        public boolean onNestedFling(
                final View target,
                final float velocityX,
                final float velocityY,
                final boolean consumed) {
            mNestedFlingCalls++;
            mLastFlingVelocityY = velocityY;
            mLastFlingConsumed = consumed;
            return true;
        }
    }

    private static final class RecordingNestedConnection
            implements NestedFlingConnection, NestedTouchConnection {
        int mFlingStarts;
        int mFlingStops;
        int mTouchScrollCalls;
        int mParentTouchConsumeY;
        boolean mConsumeAllUnconsumed;

        @Override
        public boolean start(final int axis) {
            mFlingStarts++;
            return true;
        }

        @Override
        public int preScroll(final int distance) {
            return 0;
        }

        @Override
        public int scroll(final int consumed, final int unconsumed) {
            return unconsumed;
        }

        @Override
        public void stop() {
            mFlingStops++;
        }

        @Override
        public boolean dispatchNestedTouchScroll(
                final int dxConsumed,
                final int dyConsumed,
                final int dxUnconsumed,
                final int dyUnconsumed,
                @Nullable final int[] offsetInWindow,
                @NonNull final int[] consumed) {
            mTouchScrollCalls++;
            consumed[0] = 0;
            consumed[1] = mConsumeAllUnconsumed ? dyUnconsumed : mParentTouchConsumeY;
            return true;
        }
    }

    private static final class AxisAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mExtent;
        private final boolean mVertical;

        AxisAdapter(
                final Context context, final int count, final int extent, final boolean vertical) {
            mContext = context;
            mCount = count;
            mExtent = extent;
            mVertical = vertical;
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
            return position + 1L;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TextView row =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(mContext);
            row.setText("Item " + position);
            row.setLayoutParams(
                    mVertical
                            ? new ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, mExtent)
                            : new ViewGroup.LayoutParams(
                                    mExtent, ViewGroup.LayoutParams.MATCH_PARENT));
            return row;
        }
    }

    private static final class NestedListAdapter extends BaseAdapter {
        private final Context mContext;
        private final View mNested;
        private final int mCount;

        NestedListAdapter(final Context context, final View nested, final int count) {
            mContext = context;
            mNested = nested;
            mCount = count;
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
            return position + 1L;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return position == 0 ? 0 : 1;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (position == 0) {
                mNested.setLayoutParams(
                        new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 300));
                return mNested;
            }
            final TextView row =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(mContext);
            row.setText("Outer " + position);
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 200));
            return row;
        }
    }

    private static final class OverflowingShortButton extends Button {
        OverflowingShortButton(final Context context) {
            super(context);
        }

        @Override
        public boolean canScrollVertically(final int direction) {
            // Simulates API 35 xxhdpi Button (44px tall) where
            // TextView.computeVerticalScrollRange()
            // exceeds computeVerticalScrollExtent() despite having getMovementMethod() == null.
            return direction > 0;
        }
    }

    private static final class OverflowButtonCardAdapter extends BaseAdapter {
        private final Context mContext;

        OverflowButtonCardAdapter(final Context context) {
            mContext = context;
        }

        @Override
        public int getCount() {
            return 20;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position + 1L;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final LinearLayout card;
            if (convertView instanceof LinearLayout) {
                card = (LinearLayout) convertView;
            } else {
                card = new LinearLayout(mContext);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setLayoutParams(new ViewGroup.LayoutParams(80, 88));
                final OverflowingShortButton primary = new OverflowingShortButton(mContext);
                primary.setId(android.R.id.button1);
                primary.setText("Card " + position);
                card.addView(primary, new LinearLayout.LayoutParams(80, 44));
                final OverflowingShortButton secondary = new OverflowingShortButton(mContext);
                secondary.setId(android.R.id.button2);
                secondary.setText("More");
                card.addView(secondary, new LinearLayout.LayoutParams(48, 44));
            }
            return card;
        }
    }

    private static final class ButtonShelfFeedAdapter extends BaseAdapter {
        private final Context mContext;
        private final NestedViewPager2AndAppBarLayoutInteropTest mTest;
        final List<ListView<OverflowButtonCardAdapter>> mShelves = new ArrayList<>();

        ButtonShelfFeedAdapter(
                final Context context, final NestedViewPager2AndAppBarLayoutInteropTest test) {
            mContext = context;
            mTest = test;
        }

        @Override
        public int getCount() {
            return 8;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return (position + 1L) * 101L;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final FrameLayout row = new FrameLayout(mContext);
            row.setLayoutParams(new ViewGroup.LayoutParams(240, 88));
            final ListView<OverflowButtonCardAdapter> shelf = mTest.inflateHorizontalList();
            shelf.setUseLogicalDirection(true);
            shelf.setAdapter(new OverflowButtonCardAdapter(mContext));
            row.addView(shelf, new FrameLayout.LayoutParams(240, 88));
            while (mShelves.size() <= position) {
                mShelves.add(null);
            }
            mShelves.set(position, shelf);
            return row;
        }
    }
}
