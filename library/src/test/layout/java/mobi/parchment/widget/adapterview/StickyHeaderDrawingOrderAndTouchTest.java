// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.HEADER_EXTENT;
import static mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.assertValidDrawingOrderBijection;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.Collections;
import mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.Cards;
import mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.CountingHeaderView;
import mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.RecordingGestureListener;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManagerAttributes;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class StickyHeaderDrawingOrderAndTouchTest {
    private final StickyHeaderFastPathTestSupport mHost = new StickyHeaderFastPathTestSupport();

    @Test
    public void verticalCustomDrawingOrderPaintsHeadingOnTopAndRoutesOverlappingTapsToHeading() {
        verifyPaintAndTouchOrdering(true);
    }

    @Test
    public void horizontalCustomDrawingOrderPaintsHeadingOnTopAndRoutesOverlappingTapsToHeading() {
        verifyPaintAndTouchOrdering(false);
    }

    private void verifyPaintAndTouchOrdering(final boolean vertical) {
        final Cards pinned = new Cards(13, 0, true);
        final Cards tail = new Cards(20, 100, false);
        mHost.open(
                vertical,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final CountingHeaderView header = (CountingHeaderView) mHost.at(0);
        mHost.mView.resetCounters();

        // Scroll so header 0 stays at child index 0 in mPinned while body cards overlap it.
        mHost.scroll(100);
        assertThat(mHost.mView.indexOfChild(header)).isZero();
        assertThat(mHost.mView.getChildCount()).isGreaterThan(2);
        assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isTrue();
        assertValidDrawingOrderBijection(mHost.mView, header);
        assertThat(mHost.mView.mBringChildToFrontCalls).isZero();
        assertThat(mHost.mView.mRequestLayoutCalls).isZero();

        // Both header and body cards have 0f elevation, so paint & touch order come solely from
        // getChildDrawingOrder().
        assertThat(header.getZ()).isZero();
        final Bitmap rendered = mHost.drawHost();
        final int overlapX = vertical ? 140 : 25;
        final int overlapY = vertical ? 25 : 140;
        final int bodyOnlyX = vertical ? 140 : 70;
        final int bodyOnlyY = vertical ? 70 : 140;
        assertThat(rendered.getPixel(overlapX, overlapY)).isEqualTo(Color.RED);
        assertThat(rendered.getPixel(bodyOnlyX, bodyOnlyY)).isEqualTo(Color.BLUE);

        // Tap in the overlapping region must hit the pinned heading button, not the body card.
        mHost.tap(overlapX, overlapY);
        assertThat(pinned.mHeaderClicks).isOne();
        assertThat(pinned.mBodyClicks).isZero();

        // Tap in the uncovered body region hits the body card underneath.
        mHost.tap(bodyOnlyX, bodyOnlyY);
        assertThat(pinned.mHeaderClicks).isOne();
        assertThat(pinned.mBodyClicks).isOne();
    }

    @Test
    public void hostOnItemClickAndLongClickRouteOverlappingEventsToVerticalPinnedHeading() {
        verifyHostItemClickAndLongClick(true);
    }

    @Test
    public void hostOnItemClickAndLongClickRouteOverlappingEventsToHorizontalPinnedHeading() {
        verifyHostItemClickAndLongClick(false);
    }

    private void verifyHostItemClickAndLongClick(final boolean vertical) {
        final Cards pinned = new Cards(13, 0, true);
        pinned.mClickableHeaderButton = false;
        final Cards tail = new Cards(20, 100, false);
        mHost.open(
                vertical,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final View header = mHost.at(0);
        final int[] clickedPosition = {-1};
        final int[] longClickedPosition = {-1};
        mHost.mView.setOnItemClickListener(
                (parent, view, position, id) -> clickedPosition[0] = position);
        mHost.mView.setOnItemLongClickListener((parent, view, position, id) -> {
            longClickedPosition[0] = position;
            return true;
        });

        mHost.scroll(100);
        assertThat(mHost.mView.indexOfChild(header)).isZero();
        assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isTrue();

        final int overlapX = vertical ? 140 : 25;
        final int overlapY = vertical ? 25 : 140;
        final int bodyOnlyX = vertical ? 140 : 90;
        final int bodyOnlyY = vertical ? 90 : 140;

        // Tap inside the pinned heading area overlapping body cards -> must fire position 0.
        mHost.tap(overlapX, overlapY);
        assertThat(clickedPosition[0]).isZero();

        // Tap inside uncovered body area -> fires a body position > 0.
        clickedPosition[0] = -1;
        mHost.tap(bodyOnlyX, bodyOnlyY);
        assertThat(clickedPosition[0]).isGreaterThan(0);

        // Long-press inside the overlapping area -> must fire position 0, not body underneath.
        mHost.longPressAndRelease(overlapX, overlapY);
        assertThat(longClickedPosition[0]).isZero();

        // Long-press inside uncovered body area -> fires a body position > 0.
        longClickedPosition[0] = -1;
        mHost.longPressAndRelease(bodyOnlyX, bodyOnlyY);
        assertThat(longClickedPosition[0]).isGreaterThan(0);
    }

    @Test
    public void itemGesturesSwipeDragPickupAndDropTargetHitPinnedHeadingInDrawingOrder() {
        final Cards pinned = new Cards(13, 0, true);
        pinned.mClickableHeaderButton = false;
        final Cards tail = new Cards(20, 100, false);
        mHost.open(
                true,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final View header = mHost.at(0);
        final RecordingGestureListener gestures = new RecordingGestureListener();
        mHost.mView.setOnItemGestureListener(gestures);

        mHost.scroll(100);
        assertThat(mHost.mView.indexOfChild(header)).isZero();
        assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isTrue();

        // 1. Cross-axis swipe starting in overlapping region hits pinned heading (pos 0).
        final long swipeDown = SystemClock.uptimeMillis();
        mHost.dispatchTouch(swipeDown, swipeDown, MotionEvent.ACTION_DOWN, 30, 25);
        mHost.dispatchTouch(swipeDown, swipeDown + 16, MotionEvent.ACTION_MOVE, 150, 25);
        mHost.dispatchTouch(swipeDown, swipeDown + 32, MotionEvent.ACTION_UP, 150, 25);
        assertThat(gestures.mSwipedPosition).isZero();
        assertThat(gestures.mSwipedDirection).isEqualTo(View.FOCUS_RIGHT);

        // 2. Long-press drag pickup in overlapping region picks up pinned heading (pos 0).
        final long pickupDown = SystemClock.uptimeMillis();
        mHost.dispatchTouch(pickupDown, pickupDown, MotionEvent.ACTION_DOWN, 140, 25);
        shadowOf(Looper.getMainLooper())
                .idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 100L));
        mHost.dispatchTouch(pickupDown, pickupDown + 700, MotionEvent.ACTION_MOVE, 140, 90);
        mHost.dispatchTouch(pickupDown, pickupDown + 720, MotionEvent.ACTION_UP, 140, 90);
        assertThat(gestures.mMovedFrom).isZero();
        assertThat(gestures.mMovedTo).isGreaterThan(0);

        // 3. Dragging an uncovered body card onto the overlapping header targets pos 0 on top.
        gestures.reset();
        final long dropDown = SystemClock.uptimeMillis();
        mHost.dispatchTouch(dropDown, dropDown, MotionEvent.ACTION_DOWN, 140, 90);
        shadowOf(Looper.getMainLooper())
                .idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 100L));
        mHost.dispatchTouch(dropDown, dropDown + 700, MotionEvent.ACTION_MOVE, 140, 35);
        mHost.drawHost();
        assertThat(gestures.mDropFrom).isGreaterThan(0);
        assertThat(gestures.mDropTo).isZero();
        assertThat(gestures.mDropTarget).isSameAs(header);
        mHost.dispatchTouch(dropDown, dropDown + 720, MotionEvent.ACTION_UP, 140, 35);
        assertThat(gestures.mMovedFrom).isGreaterThan(0);
        assertThat(gestures.mMovedTo).isZero();
    }

    @Test
    public void drawingOrderBijectionHoldsAcrossPinnedFocusedTransformedMismatchAndTeardown() {
        final Cards pinned = new Cards(13, 0, true);
        final Cards tail = new Cards(20, 100, false);
        mHost.open(
                true,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final View header = mHost.at(0);
        final View focusedCard = mHost.at(1);
        final View transformedCard = mHost.at(2);
        focusedCard.setFocusableInTouchMode(true);
        assertThat(focusedCard.requestFocus()).isTrue();
        transformedCard.setTranslationY(240f);
        mHost.mView.resetCounters();

        // Scroll far enough that header 0, focusedCard (pos 1), and transformedCard (pos 2) are all
        // held in mPinned simultaneously.
        mHost.scroll(110);
        mHost.scroll(110);
        assertThat(mHost.at(0)).isSameAs(header);
        assertThat(mHost.at(1)).isSameAs(focusedCard);
        assertThat(mHost.at(2)).isSameAs(transformedCard);
        assertThat(mHost.mView.mBringChildToFrontCalls).isZero();
        assertThat(mHost.mView.mRequestLayoutCalls).isZero();
        assertValidDrawingOrderBijection(mHost.mView, header);

        // Asynchronous childCount mismatch: direct calls with altered counts and an extra child
        // must still yield a strict bijection with header last and draw safely.
        final int count = mHost.mView.getChildCount();
        assertThat(mHost.mView.childDrawingOrderAt(0, 0)).isZero();
        assertThat(mHost.mView.childDrawingOrderAt(count, -1)).isEqualTo(-1);
        assertThat(mHost.mView.childDrawingOrderAt(count, count)).isEqualTo(count);
        assertValidDrawingOrderBijection(mHost.mView, count + 1, header);

        final View extra = new View(mHost.mActivity);
        mHost.mView.addViewInAdapterView(extra, count, new ViewGroup.LayoutParams(10, 10));
        extra.layout(0, 0, 10, 10);
        assertThat(mHost.mView.getChildCount()).isEqualTo(count + 1);
        assertValidDrawingOrderBijection(mHost.mView, header);
        mHost.drawHost();
        mHost.mView.removeViewInAdapterView(extra);

        // Removing the pinned section releases the heading and clears custom drawing order.
        mHost.mSections.removeSection(0);
        mHost.layout(mHost.mWidth, mHost.mHeight);
        assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        assertValidDrawingOrderBijection(mHost.mView, null);

        // setPassive(true) clears custom drawing order even when a heading was pinned.
        final Cards pinnedAgain = new Cards(13, 300, true);
        mHost.mSections.insertSection(0, pinnedAgain);
        mHost.mView.setSectionLayoutLookup(child ->
                child == pinnedAgain
                        ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                        : SectionLayout.rows());
        mHost.mView.scrollToPosition(0);
        mHost.layout(mHost.mWidth, mHost.mHeight);
        mHost.scroll(100);
        assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isTrue();
        final AbstractAdapterView<?, ?> host = mHost.mView;
        host.setSceneHost(null, true);
        assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        assertValidDrawingOrderBijection(mHost.mView, null);

        // destroy() clears custom drawing order.
        host.setSceneHost(null, false);
        mHost.mView.forceLayout();
        mHost.layout(mHost.mWidth, mHost.mHeight);
        mHost.scroll(100);
        assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isTrue();
        mHost.mView.sceneLayout().destroy();
        assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        assertValidDrawingOrderBijection(mHost.mView, null);
    }

    @Test
    public void regroupDrawnRowsAndAdapterClearResetCustomDrawingOrderWhenUnpinnedNonIdentity() {
        for (final boolean clearAdapter : new boolean[] {false, true}) {
            final Cards leadHeaderless = new Cards(4, 0, false);
            final Cards pinnedOne = new Cards(40, 100, true);
            mHost.open(
                    true,
                    new Cards[] {leadHeaderless, pinnedOne},
                    child ->
                            child == pinnedOne
                                    ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                    : SectionLayout.grid(2));

            // Jump into pinnedOne body so ensurePinned attaches headerOne at the end of mView.
            mHost.mView.scrollToPosition(12);
            mHost.layout(mHost.mWidth, mHost.mHeight);
            final View headerOne = mHost.at(4);
            assertThat(mHost.mView.indexOfChild(headerOne))
                    .isEqualTo(mHost.mView.getChildCount() - 1);

            // Scroll back to S = 160 to reclaim headerOne into its home group and unpin into
            // leadHeaderless while pinnedOne's first body row remains visible after headerOne.
            // headerOne stays physically last while drawing order places it in the middle.
            mHost.scroll(-100);
            mHost.scroll(-100);
            mHost.scroll(-108);
            assertThat(mHost.at(4)).isSameAs(headerOne);
            assertThat(mHost.mView.sceneLayout().getPinnedHeading()).isNull();
            assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isFalse();
            assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isTrue();
            assertValidDrawingOrderBijection(mHost.mView, null);

            if (clearAdapter) {
                mHost.mView.setAdapter(null);
            } else {
                // Structural removal runs regroupDrawnRows() immediately before the next layout.
                pinnedOne.removeBodyItem(1);
            }
            assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        }
    }

    @Test
    public void nonAbstractAdapterViewHostFallsBackToBringChildToFrontAndHandlesTouchHitTest() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final PlainPatternHost plainHost = new PlainPatternHost(activity);
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        ParchmentViewTestFixtures.mountAndLayout(root, plainHost, 192, 64);

        final AdapterViewManager views = new AdapterViewManager();
        views.setAdapter(SharedTestAdapters.FixedRows.unmeasured(200).withFocusable(true));
        final GridPatternLayoutManagerAttributes attributes =
                new GridPatternLayoutManagerAttributes(
                        false,
                        false,
                        false,
                        0,
                        SnapPosition.start,
                        true,
                        0,
                        false,
                        false,
                        false,
                        1f);
        final GridPatternLayoutManager manager =
                new GridPatternLayoutManager(plainHost, null, views, attributes);
        manager.addGridPatternGroupDefinition(
                new GridPatternGroupDefinition(
                        false,
                        Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1))));
        manager.layout(plainHost, new Animation(), 0, 0, 192, 64);

        final View focused = manager.getViewForPosition(1);
        assertThat(focused.requestFocus()).isTrue();
        final Animation jump = new Animation();
        jump.setDisplacement(-192);
        manager.layout(plainHost, jump, 0, 0, 192, 64);
        assertThat(manager.getViewForPosition(1)).isSameAs(focused);

        // Perturb child order so restoreDrawingOrder() must repair it via bringChildToFront().
        plainHost.bringChildToFront(focused);
        assertThat(plainHost.getChildAt(0)).isNotSameAs(focused);
        plainHost.mBringChildToFrontCalls = 0;

        final Animation nudge = new Animation();
        nudge.setDisplacement(-8);
        manager.layout(plainHost, nudge, 0, 0, 192, 64);
        assertThat(plainHost.mBringChildToFrontCalls).isGreaterThan(0);
        assertThat(plainHost.getChildAt(0)).isSameAs(focused);

        // ChildTouchGestureListener.onDown() hits the visible child cleanly on a plain ViewGroup.
        final View[] tapped = {null};
        final ChildTouchGestureListener gesture =
                new ChildTouchGestureListener(
                        plainHost,
                        () -> {},
                        false,
                        false,
                        view -> tapped[0] = view,
                        null,
                        new LayoutManagerBridge(manager),
                        ViewConfiguration.get(activity),
                        new ScrollListenerDispatcher());
        final View target = plainHost.getChildAt(1);
        final float hitX = target.getLeft() + target.getWidth() / 2f;
        final float hitY = target.getTop() + target.getHeight() / 2f;
        final MotionEvent down = MotionEvent.obtain(1, 1, MotionEvent.ACTION_DOWN, hitX, hitY, 0);
        final MotionEvent up = MotionEvent.obtain(1, 2, MotionEvent.ACTION_UP, hitX, hitY, 0);
        try {
            gesture.onDown(down);
            gesture.onSingleTapUp(up);
        } finally {
            down.recycle();
            up.recycle();
        }
        assertThat(tapped[0]).isSameAs(target);
    }

    @Test
    public void outOfRangeCustomDrawingOrderGuardsAgainstNpeInHitTestingAndGestures() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final BadDrawingOrderView badView = new BadDrawingOrderView(activity);
        badView.setAdapter(new SharedTestAdapters.FixedRows(10, 200, 60));
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        ParchmentViewTestFixtures.mountAndLayout(root, badView, 200, 180);
        final AbstractAdapterView<?, ?> host = badView;
        host.mMotionHost.setChildrenDrawingOrderEnabledForLayout(true);

        final int childCount = badView.getChildCount();
        assertThat(childCount).isGreaterThanOrEqualTo(3);
        for (int index = 0; index < childCount; index++) {
            assertThat(host.mMotionHost.mHitTestRouter.childInDrawingOrder(childCount, index))
                    .isSameAs(badView.getChildAt(index));
        }

        final int[] clicked = {-1};
        badView.setOnItemClickListener((parent, view, position, id) -> clicked[0] = position);
        final RecordingGestureListener gestures = new RecordingGestureListener();

        // ChildTouchGestureListener.onDown() calls
        // host.mMotionHost.mHitTestRouter.childInDrawingOrder() without NPE.
        final long tapTime = SystemClock.uptimeMillis();
        final MotionEvent tapDown =
                MotionEvent.obtain(tapTime, tapTime, MotionEvent.ACTION_DOWN, 100, 90, 0);
        final MotionEvent tapUp =
                MotionEvent.obtain(tapTime, tapTime + 10, MotionEvent.ACTION_UP, 100, 90, 0);
        try {
            badView.mGestureListener.onDown(tapDown);
            badView.mGestureListener.onSingleTapUp(tapUp);
        } finally {
            tapDown.recycle();
            tapUp.recycle();
        }
        assertThat(clicked[0]).isOne();

        // ItemGestures.hit() calls host.mMotionHost.mHitTestRouter.childInDrawingOrder() without
        // NPE.
        final ItemGestures itemGestures =
                new ItemGestures(badView, gestures, badView.sceneLayout());
        final long swipeTime = SystemClock.uptimeMillis();
        final MotionEvent swipeDown =
                MotionEvent.obtain(swipeTime, swipeTime, MotionEvent.ACTION_DOWN, 20, 90, 0);
        final MotionEvent swipeMove =
                MotionEvent.obtain(swipeTime, swipeTime + 16, MotionEvent.ACTION_MOVE, 160, 90, 0);
        final MotionEvent swipeUp =
                MotionEvent.obtain(swipeTime, swipeTime + 32, MotionEvent.ACTION_UP, 160, 90, 0);
        try {
            itemGestures.touch(swipeDown);
            itemGestures.touch(swipeMove);
            itemGestures.touch(swipeUp);
        } finally {
            swipeDown.recycle();
            swipeMove.recycle();
            swipeUp.recycle();
        }
        assertThat(gestures.mSwipedPosition).isOne();
        assertThat(gestures.mSwipedDirection).isEqualTo(View.FOCUS_RIGHT);
    }

    private static final class PlainPatternHost extends FrameLayout implements AdapterViewHandler {
        private int mBringChildToFrontCalls;

        PlainPatternHost(final Context context) {
            super(context);
        }

        @Override
        public void bringChildToFront(final View child) {
            mBringChildToFrontCalls++;
            super.bringChildToFront(child);
        }

        @Override
        public boolean addViewInAdapterView(
                final View child, final int index, final ViewGroup.LayoutParams layoutParams) {
            final ViewGroup.LayoutParams params =
                    layoutParams != null
                            ? layoutParams
                            : new ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT);
            return addViewInLayout(child, Math.min(index, getChildCount()), params, true);
        }

        @Override
        public void removeViewInAdapterView(final View view) {
            removeViewInLayout(view);
        }
    }

    private static final class BadDrawingOrderView extends ListView<BaseAdapter> {
        private ChildTouchGestureListener mGestureListener;

        BadDrawingOrderView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributeSet) {
            final LayoutManagerAttributes attributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.start,
                            true,
                            0,
                            false,
                            false,
                            true);
            final AdapterViewManager views = new AdapterViewManager();
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, views, attributes) {
                        @Override
                        protected int getChildDrawingOrder(
                                final int childCount, final int drawingPosition) {
                            return (drawingPosition & 1) == 0 ? -5 : childCount + 10;
                        }
                    };
            final AdapterViewInitializer<View> initializer =
                    createAdapterViewInitializer(context, false, views, layout, true, null, 0);
            mGestureListener = initializer.getChildTouchListener();
            return initializer;
        }
    }
}
