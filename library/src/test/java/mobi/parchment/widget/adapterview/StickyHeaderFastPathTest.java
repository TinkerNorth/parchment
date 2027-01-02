// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.time.Duration;
import java.util.BitSet;
import java.util.Collections;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManagerAttributes;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class StickyHeaderFastPathTest {
    private static final int HEADER_EXTENT = 48;
    private static final int START_PADDING = 7;

    private Activity mActivity;
    private TrackedStickyPatternView mView;
    private SectionAdapter mSections;
    private boolean mVertical;
    private int mWidth;
    private int mHeight;

    @Test
    public void verticalBodyGroupsRetainVisibleTilesWhileHeaderIsPinnedOnScreenAndInPinnedList()
            throws ReflectiveOperationException {
        verifyRetainsVisibleTiles(true);
    }

    @Test
    public void horizontalBodyGroupsRetainVisibleTilesWhileHeaderIsPinnedOnScreenAndInPinnedList()
            throws ReflectiveOperationException {
        verifyRetainsVisibleTiles(false);
    }

    private void verifyRetainsVisibleTiles(final boolean vertical)
            throws ReflectiveOperationException {
        final Cards pinnedSection = new Cards(13, 0, true);
        final Cards tailSection = new Cards(20, 100, false);
        open(
                vertical,
                new Cards[] {pinnedSection, tailSection},
                child ->
                        child == pinnedSection
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final CountingVisibleSet visible = countVisibleSets(mView.layoutManager());
        final CountingHeaderView header = (CountingHeaderView) at(0);

        // Phase A: header is pinned while its home group is still in mCells.
        scroll(10);
        assertThat(start(header)).isEqualTo(START_PADDING);
        assertThat(mView.sceneLayout().hasPinnedChildren()).isFalse();
        visible.mQueries = 0;
        header.resetCounters();
        mView.resetCounters();
        for (int frame = 0; frame < 20; frame++) {
            scroll(1);
        }
        assertThat(visible.mQueries).isZero();
        assertThat(header.mLayoutCalls).isZero();
        assertThat(header.mMeasureCalls).isZero();
        assertThat(mView.mBringChildToFrontCalls).isZero();
        assertThat(mView.mRequestLayoutCalls).isZero();
        assertThat(start(header)).isEqualTo(START_PADDING);

        // Phase B: header's home group scrolls off-screen into mPinned.
        scroll(60);
        assertThat(mView.sceneLayout().hasPinnedChildren()).isTrue();
        assertThat(at(0)).isSameAs(header);
        assertThat(start(header)).isEqualTo(START_PADDING);
        visible.mQueries = 0;
        header.resetCounters();
        mView.resetCounters();
        for (int frame = 0; frame < 25; frame++) {
            scroll(1);
        }
        assertThat(visible.mQueries).isZero();
        assertThat(header.mLayoutCalls).isZero();
        assertThat(header.mMeasureCalls).isZero();
        assertThat(mView.mBringChildToFrontCalls).isZero();
        assertThat(mView.mRequestLayoutCalls).isZero();
        assertThat(start(header)).isEqualTo(START_PADDING);
    }

    @Test
    public void verticalPinnedHeadingPositionsViaOffsetThroughPushOffAndReclaimWithoutLayout() {
        verifyOffsetPositioningAndReclaim(true);
    }

    @Test
    public void horizontalPinnedHeadingPositionsViaOffsetThroughPushOffAndReclaimWithoutLayout() {
        verifyOffsetPositioningAndReclaim(false);
    }

    private void verifyOffsetPositioningAndReclaim(final boolean vertical) {
        final Cards first = new Cards(5, 0, true);
        final Cards second = new Cards(13, 100, true);
        final Cards tail = new Cards(20, 200, false);
        open(
                vertical,
                new Cards[] {first, second, tail},
                child ->
                        child == tail
                                ? SectionLayout.rows()
                                : SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT));
        final CountingHeaderView header = (CountingHeaderView) at(0);
        assertThat(header.mLayoutCalls).isOne();
        header.resetCounters();
        mView.resetCounters();

        if (vertical) {
            header.setTranslationY(15f);
        } else {
            header.setTranslationX(15f);
        }

        // Stationary pinned frames (on-screen home group -> mPinned).
        scroll(16);
        assertThat(start(header)).isEqualTo(START_PADDING);
        scroll(84);
        assertThat(mView.sceneLayout().hasPinnedChildren()).isTrue();
        assertThat(start(header)).isEqualTo(START_PADDING);
        scroll(76);
        assertThat(start(header)).isEqualTo(START_PADDING);

        // Push-off frames against section 1 (occupiedEnd = 232, push-off starts at S = 184).
        scroll(12); // S = 188 -> 7 + 184 - 188 = 3
        assertThat(start(header)).isEqualTo(3);
        scroll(4); // S = 192 -> -1
        assertThat(start(header)).isEqualTo(-1);
        scroll(4); // S = 196 -> -5
        assertThat(start(header)).isEqualTo(-5);
        scroll(4); // S = 200 -> -9
        assertThat(start(header)).isEqualTo(-9);
        assertThat(vertical ? header.getTranslationY() : header.getTranslationX()).isEqualTo(15f);
        assertThat(header.mLayoutCalls).isZero();
        assertThat(header.mMeasureCalls).isZero();
        assertThat(mView.mBringChildToFrontCalls).isZero();
        assertThat(mView.mRequestLayoutCalls).isZero();

        // Scroll back into home group: takePinned reclaims header without measure or layout.
        scroll(-100); // S = 100, still in mPinned
        assertThat(mView.sceneLayout().hasPinnedChildren()).isTrue();
        assertThat(start(header)).isEqualTo(START_PADDING);
        scroll(-60); // S = 40, group 0 re-enters mCells and reclaims header via takePinned
        assertThat(mView.sceneLayout().hasPinnedChildren()).isFalse();
        assertThat(at(0)).isSameAs(header);
        assertThat(start(header)).isEqualTo(START_PADDING);
        scroll(-40); // S = 0
        assertThat(at(0)).isSameAs(header);
        assertThat(start(header)).isEqualTo(START_PADDING);
        assertThat(vertical ? header.getTranslationY() : header.getTranslationX()).isEqualTo(15f);
        assertThat(header.mMeasureCalls).isZero();
        assertThat(header.mLayoutCalls).isZero();
        assertThat(mView.mBringChildToFrontCalls).isZero();
        assertThat(mView.mRequestLayoutCalls).isZero();
    }

    @Test
    public void verticalPinEntryUnpinPushOffHandoffAndReleaseTriggerZeroBringToFrontOrRelayout() {
        verifyFullLifecycleTransitions(true);
    }

    @Test
    public void horizontalPinEntryUnpinPushOffHandoffAndReleaseTriggerZeroBringToFrontOrRelayout() {
        verifyFullLifecycleTransitions(false);
    }

    private void verifyFullLifecycleTransitions(final boolean vertical) {
        final Cards leadHeaderless = new Cards(4, 0, false);
        final Cards pinnedOne = new Cards(5, 100, true);
        final Cards pinnedTwo = new Cards(13, 200, true);
        final Cards tailHeaderless = new Cards(20, 300, false);
        open(
                vertical,
                new Cards[] {leadHeaderless, pinnedOne, pinnedTwo, tailHeaderless},
                child -> {
                    if (child == pinnedOne || child == pinnedTwo) {
                        return SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT);
                    }
                    return child == leadHeaderless ? SectionLayout.grid(2) : SectionLayout.rows();
                });

        // Headerless section 0 at start: custom drawing order disabled.
        assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        assertValidDrawingOrderBijection(mView, null);
        mView.resetCounters();

        // Pin entry into section 1 (starts at 184): at S = 200 header 1 (pos 4) is pinned.
        scroll(200);
        final CountingHeaderView headerOne = (CountingHeaderView) at(4);
        assertThat(start(headerOne)).isEqualTo(START_PADDING);
        assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isTrue();
        assertValidDrawingOrderBijection(mView, headerOne);
        headerOne.resetCounters();

        // Unpin back into headerless section 0 (S = 160): previousSticky restores via offset.
        scroll(-40);
        assertThat(at(4)).isSameAs(headerOne);
        assertThat(start(headerOne)).isEqualTo(START_PADDING + 184 - 160);
        assertThat(headerOne.mLayoutCalls).isZero();
        assertThat(headerOne.mMeasureCalls).isZero();
        assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        assertValidDrawingOrderBijection(mView, null);

        // Re-pin section 1 -> steady pinned in mPinned -> push-off -> handoff to section 2.
        scroll(40); // S = 200
        assertThat(start(headerOne)).isEqualTo(START_PADDING);
        assertThat(headerOne.mLayoutCalls).isZero();
        assertValidDrawingOrderBijection(mView, headerOne);

        scroll(80); // S = 280, headerOne in mPinned
        assertThat(mView.sceneLayout().hasPinnedChildren()).isTrue();
        assertThat(start(headerOne)).isEqualTo(START_PADDING);
        assertThat(headerOne.mLayoutCalls).isZero();
        assertValidDrawingOrderBijection(mView, headerOne);

        scroll(100); // S = 380, push-off (section 1 occupiedEnd = 416 -> 7 + 368 - 380 = -5)
        assertThat(start(headerOne)).isEqualTo(-5);
        assertThat(headerOne.mLayoutCalls).isZero();
        assertValidDrawingOrderBijection(mView, headerOne);

        scroll(40); // S = 420, inside 8px gap [416, 424)
        assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        assertValidDrawingOrderBijection(mView, null);

        scroll(20); // S = 440, handoff to section 2 header (pos 9)
        final CountingHeaderView headerTwo = (CountingHeaderView) at(9);
        assertThat(start(headerTwo)).isEqualTo(START_PADDING);
        assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isTrue();
        assertValidDrawingOrderBijection(mView, headerTwo);
        headerTwo.resetCounters();

        scroll(80); // S = 520, section 2 header in mPinned
        assertThat(start(headerTwo)).isEqualTo(START_PADDING);
        assertThat(headerTwo.mLayoutCalls).isZero();
        assertValidDrawingOrderBijection(mView, headerTwo);

        // Release into headerless section 3 (starts at 1032).
        scroll(540); // S = 1060
        assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        assertValidDrawingOrderBijection(mView, null);

        assertThat(mView.mBringChildToFrontCalls).isZero();
        assertThat(mView.mRequestLayoutCalls).isZero();
    }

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
        open(
                vertical,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final CountingHeaderView header = (CountingHeaderView) at(0);
        mView.resetCounters();

        // Scroll so header 0 stays at child index 0 in mPinned while body cards overlap it.
        scroll(100);
        assertThat(mView.indexOfChild(header)).isZero();
        assertThat(mView.getChildCount()).isGreaterThan(2);
        assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isTrue();
        assertValidDrawingOrderBijection(mView, header);
        assertThat(mView.mBringChildToFrontCalls).isZero();
        assertThat(mView.mRequestLayoutCalls).isZero();

        // Both header and body cards have 0f elevation, so paint & touch order come solely from
        // getChildDrawingOrder().
        assertThat(header.getZ()).isZero();
        final Bitmap rendered = drawHost();
        final int overlapX = vertical ? 140 : 25;
        final int overlapY = vertical ? 25 : 140;
        final int bodyOnlyX = vertical ? 140 : 70;
        final int bodyOnlyY = vertical ? 70 : 140;
        assertThat(rendered.getPixel(overlapX, overlapY)).isEqualTo(Color.RED);
        assertThat(rendered.getPixel(bodyOnlyX, bodyOnlyY)).isEqualTo(Color.BLUE);

        // Tap in the overlapping region must hit the pinned heading button, not the body card.
        tap(overlapX, overlapY);
        assertThat(pinned.mHeaderClicks).isOne();
        assertThat(pinned.mBodyClicks).isZero();

        // Tap in the uncovered body region hits the body card underneath.
        tap(bodyOnlyX, bodyOnlyY);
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
        open(
                vertical,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final View header = at(0);
        final int[] clickedPosition = {-1};
        final int[] longClickedPosition = {-1};
        mView.setOnItemClickListener((parent, view, position, id) -> clickedPosition[0] = position);
        mView.setOnItemLongClickListener((parent, view, position, id) -> {
            longClickedPosition[0] = position;
            return true;
        });

        scroll(100);
        assertThat(mView.indexOfChild(header)).isZero();
        assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isTrue();

        final int overlapX = vertical ? 140 : 25;
        final int overlapY = vertical ? 25 : 140;
        final int bodyOnlyX = vertical ? 140 : 90;
        final int bodyOnlyY = vertical ? 90 : 140;

        // Tap inside the pinned heading area overlapping body cards -> must fire position 0.
        tap(overlapX, overlapY);
        assertThat(clickedPosition[0]).isZero();

        // Tap inside uncovered body area -> fires a body position > 0.
        clickedPosition[0] = -1;
        tap(bodyOnlyX, bodyOnlyY);
        assertThat(clickedPosition[0]).isGreaterThan(0);

        // Long-press inside the overlapping area -> must fire position 0, not body underneath.
        longPressAndRelease(overlapX, overlapY);
        assertThat(longClickedPosition[0]).isZero();

        // Long-press inside uncovered body area -> fires a body position > 0.
        longClickedPosition[0] = -1;
        longPressAndRelease(bodyOnlyX, bodyOnlyY);
        assertThat(longClickedPosition[0]).isGreaterThan(0);
    }

    @Test
    public void itemGesturesSwipeDragPickupAndDropTargetHitPinnedHeadingInDrawingOrder() {
        final Cards pinned = new Cards(13, 0, true);
        pinned.mClickableHeaderButton = false;
        final Cards tail = new Cards(20, 100, false);
        open(
                true,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final View header = at(0);
        final RecordingGestureListener gestures = new RecordingGestureListener();
        mView.setOnItemGestureListener(gestures);

        scroll(100);
        assertThat(mView.indexOfChild(header)).isZero();
        assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isTrue();

        // 1. Cross-axis swipe starting in overlapping region hits pinned heading (pos 0).
        final long swipeDown = SystemClock.uptimeMillis();
        dispatchTouch(swipeDown, swipeDown, MotionEvent.ACTION_DOWN, 30, 25);
        dispatchTouch(swipeDown, swipeDown + 16, MotionEvent.ACTION_MOVE, 150, 25);
        dispatchTouch(swipeDown, swipeDown + 32, MotionEvent.ACTION_UP, 150, 25);
        assertThat(gestures.mSwipedPosition).isZero();
        assertThat(gestures.mSwipedDirection).isEqualTo(View.FOCUS_RIGHT);

        // 2. Long-press drag pickup in overlapping region picks up pinned heading (pos 0).
        final long pickupDown = SystemClock.uptimeMillis();
        dispatchTouch(pickupDown, pickupDown, MotionEvent.ACTION_DOWN, 140, 25);
        shadowOf(Looper.getMainLooper())
                .idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 100L));
        dispatchTouch(pickupDown, pickupDown + 700, MotionEvent.ACTION_MOVE, 140, 90);
        dispatchTouch(pickupDown, pickupDown + 720, MotionEvent.ACTION_UP, 140, 90);
        assertThat(gestures.mMovedFrom).isZero();
        assertThat(gestures.mMovedTo).isGreaterThan(0);

        // 3. Dragging an uncovered body card onto the overlapping header targets pos 0 on top.
        gestures.reset();
        final long dropDown = SystemClock.uptimeMillis();
        dispatchTouch(dropDown, dropDown, MotionEvent.ACTION_DOWN, 140, 90);
        shadowOf(Looper.getMainLooper())
                .idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 100L));
        dispatchTouch(dropDown, dropDown + 700, MotionEvent.ACTION_MOVE, 140, 35);
        drawHost();
        assertThat(gestures.mDropFrom).isGreaterThan(0);
        assertThat(gestures.mDropTo).isZero();
        assertThat(gestures.mDropTarget).isSameAs(header);
        dispatchTouch(dropDown, dropDown + 720, MotionEvent.ACTION_UP, 140, 35);
        assertThat(gestures.mMovedFrom).isGreaterThan(0);
        assertThat(gestures.mMovedTo).isZero();
    }

    @Test
    public void drawingOrderBijectionHoldsAcrossPinnedFocusedTransformedMismatchAndTeardown() {
        final Cards pinned = new Cards(13, 0, true);
        final Cards tail = new Cards(20, 100, false);
        open(
                true,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final View header = at(0);
        final View focusedCard = at(1);
        final View transformedCard = at(2);
        focusedCard.setFocusableInTouchMode(true);
        assertThat(focusedCard.requestFocus()).isTrue();
        transformedCard.setTranslationY(240f);
        mView.resetCounters();

        // Scroll far enough that header 0, focusedCard (pos 1), and transformedCard (pos 2) are all
        // held in mPinned simultaneously.
        scroll(110);
        scroll(110);
        assertThat(at(0)).isSameAs(header);
        assertThat(at(1)).isSameAs(focusedCard);
        assertThat(at(2)).isSameAs(transformedCard);
        assertThat(mView.mBringChildToFrontCalls).isZero();
        assertThat(mView.mRequestLayoutCalls).isZero();
        assertValidDrawingOrderBijection(mView, header);

        // Asynchronous childCount mismatch: direct calls with altered counts and an extra child
        // must still yield a strict bijection with header last and draw safely.
        final int count = mView.getChildCount();
        assertThat(mView.childDrawingOrderAt(0, 0)).isZero();
        assertThat(mView.childDrawingOrderAt(count, -1)).isEqualTo(-1);
        assertThat(mView.childDrawingOrderAt(count, count)).isEqualTo(count);
        assertValidDrawingOrderBijection(mView, count + 1, header);

        final View extra = new View(mActivity);
        mView.addViewInAdapterView(extra, count, new ViewGroup.LayoutParams(10, 10));
        extra.layout(0, 0, 10, 10);
        assertThat(mView.getChildCount()).isEqualTo(count + 1);
        assertValidDrawingOrderBijection(mView, header);
        drawHost();
        mView.removeViewInAdapterView(extra);

        // Removing the pinned section releases the heading and clears custom drawing order.
        mSections.removeSection(0);
        layout(mWidth, mHeight);
        assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        assertValidDrawingOrderBijection(mView, null);

        // setPassive(true) clears custom drawing order even when a heading was pinned.
        final Cards pinnedAgain = new Cards(13, 300, true);
        mSections.insertSection(0, pinnedAgain);
        mView.setSectionLayoutLookup(child ->
                child == pinnedAgain
                        ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                        : SectionLayout.rows());
        mView.scrollToPosition(0);
        layout(mWidth, mHeight);
        scroll(100);
        assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isTrue();
        final AbstractAdapterView<?, ?> host = mView;
        host.setSceneHost(null, true);
        assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        assertValidDrawingOrderBijection(mView, null);

        // destroy() clears custom drawing order.
        host.setSceneHost(null, false);
        mView.forceLayout();
        layout(mWidth, mHeight);
        scroll(100);
        assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isTrue();
        mView.sceneLayout().destroy();
        assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        assertValidDrawingOrderBijection(mView, null);
    }

    @Test
    public void pinnedHeadingSlowPathRunsMeasureAndLayoutWhenRequestedOrHostResized() {
        final Cards pinned = new Cards(13, 0, true);
        final Cards tail = new Cards(20, 100, false);
        open(
                true,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final CountingHeaderView header = (CountingHeaderView) at(0);
        scroll(100);
        assertThat(mView.sceneLayout().hasPinnedChildren()).isTrue();

        // Explicit requestLayout() on the pinned heading forces placeTileFast onto the layout slow
        // path once, then returns to the offset fast path on the following frame.
        header.resetCounters();
        header.requestLayout();
        scroll(4);
        assertThat(header.mMeasureCalls).isOne();
        assertThat(header.mLayoutCalls).isOne();
        scroll(4);
        assertThat(header.mMeasureCalls).isOne();
        assertThat(header.mLayoutCalls).isOne();

        // requestLayout() right before takePinned reclaim forces measureView + layoutTile.
        header.resetCounters();
        header.requestLayout();
        scroll(-68); // S = 40, group 0 re-enters mCells
        assertThat(mView.sceneLayout().hasPinnedChildren()).isFalse();
        assertThat(at(0)).isSameAs(header);
        assertThat(header.mMeasureCalls).isOne();
        assertThat(header.mLayoutCalls).isOne();

        // Resizing host breadth while pinned re-measures and lays out the pinned heading
        // immediately so reclaim back into its home group stays on the offset fast path.
        scroll(60); // S = 100, back into mPinned
        assertThat(mView.sceneLayout().hasPinnedChildren()).isTrue();
        final int widerWidth = mWidth + 40;
        final int expectedBreadth = widerWidth - mView.getPaddingLeft() - mView.getPaddingRight();
        header.resetCounters();
        layout(widerWidth, mHeight);
        assertThat(header.getMeasuredWidth()).isEqualTo(expectedBreadth);
        assertThat(header.getWidth()).isEqualTo(expectedBreadth);
        assertThat(header.mMeasureCalls).isOne();
        assertThat(header.mLayoutCalls).isOne();
        header.resetCounters();
        scroll(-60); // S = 40, reclaim into home group keeps already-resized measurement
        assertThat(header.getMeasuredWidth()).isEqualTo(expectedBreadth);
        assertThat(header.getWidth()).isEqualTo(expectedBreadth);
        assertThat(header.mMeasureCalls).isZero();
        assertThat(header.mLayoutCalls).isZero();
    }

    @Test
    public void wrapContentPinnedHeadingStaysOnOffsetFastPath() {
        final Cards pinned = new Cards(13, 0, true);
        pinned.mWrapContentHeader = true;
        final Cards tail = new Cards(20, 100, false);
        open(
                true,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final CountingHeaderView header = (CountingHeaderView) at(0);
        scroll(100);
        assertThat(mView.sceneLayout().hasPinnedChildren()).isTrue();
        assertThat(header.getMeasuredWidth()).isLessThan(header.getWidth());

        header.resetCounters();
        for (int step = 0; step < 10; step++) {
            scroll(4);
        }
        assertThat(header.mMeasureCalls).isZero();
        assertThat(header.mLayoutCalls).isZero();
    }

    @Test
    public void reverseLayoutVerticalPinnedHeadingUsesOffsetFastPathAndMatchesDirectionBounds() {
        verifyMirroredOffsetFastPath(true);
    }

    @Test
    public void horizontalRtlPinnedHeadingUsesOffsetFastPathAndMatchesDirectionBounds() {
        verifyMirroredOffsetFastPath(false);
    }

    private void verifyMirroredOffsetFastPath(final boolean verticalReverse) {
        final Cards first = new Cards(5, 0, true);
        final Cards second = new Cards(13, 100, true);
        final Cards tail = new Cards(20, 200, false);
        open(
                verticalReverse,
                verticalReverse
                        ? R.layout.sticky_pattern_vertical
                        : R.layout.sticky_pattern_horizontal,
                new Cards[] {first, second, tail},
                child ->
                        child == tail
                                ? SectionLayout.rows()
                                : SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT),
                view -> {
                    if (verticalReverse) {
                        view.setReverseLayout(true);
                    } else {
                        view.getContext().getApplicationInfo().flags |=
                                ApplicationInfo.FLAG_SUPPORTS_RTL;
                        view.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                        view.setUseLogicalDirection(true);
                    }
                });
        final ScrollDirectionManager direction = mView.sceneLayout().getScrollDirectionManager();
        assertThat(direction.reversed()).isTrue();
        final CountingHeaderView header = (CountingHeaderView) at(0);
        final int startPad = mView.sceneLayout().getStartSizePadding();
        assertThat(startPad).isEqualTo(13);
        assertMirroredHeaderBounds(header, direction, startPad, verticalReverse);
        assertValidDrawingOrderBijection(mView, header);

        header.resetCounters();
        mView.resetCounters();

        // Advance along the reversed axis: stationary pin in mCells -> mPinned -> push-off.
        final AbstractAdapterView<?, ?> host = mView;
        host.scrollForInput(16);
        assertMirroredHeaderBounds(header, direction, startPad, verticalReverse);
        host.scrollForInput(84); // S = 100, header in mPinned
        assertThat(mView.sceneLayout().hasPinnedChildren()).isTrue();
        assertMirroredHeaderBounds(header, direction, startPad, verticalReverse);
        host.scrollForInput(88); // S = 188, push-off = 184 - 188 = -4
        assertMirroredHeaderBounds(header, direction, startPad - 4, verticalReverse);
        host.scrollForInput(12); // S = 200, push-off = 184 - 200 = -16
        assertMirroredHeaderBounds(header, direction, startPad - 16, verticalReverse);
        assertValidDrawingOrderBijection(mView, header);

        // Scroll back to reclaim via takePinned and return to start without measure or layout.
        host.scrollForInput(-160); // S = 40
        assertThat(mView.sceneLayout().hasPinnedChildren()).isFalse();
        assertMirroredHeaderBounds(header, direction, startPad, verticalReverse);
        host.scrollForInput(-40); // S = 0
        assertMirroredHeaderBounds(header, direction, startPad, verticalReverse);
        assertValidDrawingOrderBijection(mView, header);
        assertThat(header.mMeasureCalls).isZero();
        assertThat(header.mLayoutCalls).isZero();
        assertThat(mView.mBringChildToFrontCalls).isZero();
        assertThat(mView.mRequestLayoutCalls).isZero();
    }

    private static void assertMirroredHeaderBounds(
            final View header,
            final ScrollDirectionManager direction,
            final int logicalStart,
            final boolean vertical) {
        final int expectedStart = direction.start(logicalStart, logicalStart + HEADER_EXTENT);
        final int expectedEnd = direction.end(logicalStart, logicalStart + HEADER_EXTENT);
        if (vertical) {
            assertThat(header.getTop()).isEqualTo(expectedStart);
            assertThat(header.getBottom()).isEqualTo(expectedEnd);
        } else {
            assertThat(header.getLeft()).isEqualTo(expectedStart);
            assertThat(header.getRight()).isEqualTo(expectedEnd);
        }
    }

    @Test
    public void circularScrollAcrossSeamKeepsZeroBringToFrontRelayoutOrHeaderLayout() {
        final Cards pinned = new Cards(5, 0, true);
        final Cards tail = new Cards(6, 100, false);
        open(
                true,
                R.layout.sticky_pattern_circular,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.grid(2),
                null);
        final CountingHeaderView header = (CountingHeaderView) at(0);
        header.resetCounters();
        mView.resetCounters();

        // Cross backward over the circular seam (unpins heading cleanly via offset).
        scroll(-16);
        assertThat(at(0)).isSameAs(header);
        assertThat(start(header)).isEqualTo(START_PADDING + 16);
        assertThat(header.mLayoutCalls).isZero();
        assertValidDrawingOrderBijection(mView, null);

        // Cross forward over the seam back into section 0 and through mPinned steady frames.
        scroll(32); // S = 16
        assertThat(at(0)).isSameAs(header);
        assertThat(start(header)).isEqualTo(START_PADDING);
        assertValidDrawingOrderBijection(mView, header);

        scroll(84); // S = 100, header in mPinned
        assertThat(mView.sceneLayout().hasPinnedChildren()).isTrue();
        for (int step = 0; step < 15; step++) {
            scroll(4);
            assertValidDrawingOrderBijection(mView, header);
        }
        assertThat(start(header)).isEqualTo(START_PADDING);
        assertThat(header.mLayoutCalls).isZero();
        assertThat(header.mMeasureCalls).isZero();

        // Continue forward across the full circular seam back into section 0.
        for (int step = 0; step < 30; step++) {
            scroll(16);
            assertValidDrawingOrderBijection(mView, mView.sceneLayout().getPinnedHeading());
        }
        assertThat(mView.mBringChildToFrontCalls).isZero();
        assertThat(mView.mRequestLayoutCalls).isZero();
    }

    @Test
    public void adapterViewManagerDefaultDimensionsSpecsCachingAndExactDimensionsWorkCorrectly() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout parent = new FrameLayout(activity);
        final int exact120 = View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY);
        final int exact48 = View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY);
        final int atMost120 = View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.AT_MOST);
        final int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);

        // Standard manager: null LayoutParams gets MATCH_PARENT for EXACTLY/AT_MOST,
        // WRAP_CONTENT for UNSPECIFIED.
        final AdapterViewManager standard = new AdapterViewManager();
        final SingleViewAdapter single = new SingleViewAdapter();
        standard.setAdapter(single);

        final SpecRecordingView nullExact = new SpecRecordingView(activity, 50, 20);
        single.mView = nullExact;
        standard.getView(parent, 0, exact120, exact48);
        nullExact.layout(0, 0, nullExact.getMeasuredWidth(), nullExact.getMeasuredHeight());
        assertThat(nullExact.getLayoutParams().width)
                .isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT);
        assertThat(nullExact.getLayoutParams().height)
                .isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT);
        assertThat(nullExact.mLastWidthSpec).isEqualTo(exact120);
        assertThat(nullExact.mLastHeightSpec).isEqualTo(exact48);
        assertThat(standard.isMeasuredFor(nullExact, exact120, exact48)).isTrue();
        assertThat(standard.isMeasuredFor(nullExact, atMost120, exact48)).isFalse();

        // Calling measureView again with identical specs hits cache (0 extra measure calls).
        final int callsAfterBind = nullExact.mMeasureCalls;
        standard.measureView(nullExact, exact120, exact48);
        assertThat(nullExact.mMeasureCalls).isEqualTo(callsAfterBind);

        // External view.measure(...) drift invalidates isMeasuredFor and forces re-measure.
        nullExact.measure(
                View.MeasureSpec.makeMeasureSpec(33, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(19, View.MeasureSpec.EXACTLY));
        assertThat(standard.isMeasuredFor(nullExact, exact120, exact48)).isFalse();
        standard.measureView(nullExact, exact120, exact48);
        assertThat(nullExact.getMeasuredWidth()).isEqualTo(120);
        assertThat(nullExact.getMeasuredHeight()).isEqualTo(48);
        assertThat(standard.isMeasuredFor(nullExact, exact120, exact48)).isTrue();

        // requestLayout() and null LayoutParams both return false from isMeasuredFor.
        nullExact.requestLayout();
        assertThat(standard.isMeasuredFor(nullExact, exact120, exact48)).isFalse();
        standard.measureView(nullExact, exact120, exact48);
        nullExact.layout(0, 0, nullExact.getMeasuredWidth(), nullExact.getMeasuredHeight());
        assertThat(standard.isMeasuredFor(nullExact, exact120, exact48)).isTrue();
        nullExact.mForceNullLayoutParams = true;
        assertThat(standard.isMeasuredFor(nullExact, exact120, exact48)).isFalse();
        nullExact.mForceNullLayoutParams = false;

        // AT_MOST + UNSPECIFIED with null LayoutParams.
        final SpecRecordingView nullAtMostUnspec = new SpecRecordingView(activity, 50, 20);
        single.mView = nullAtMostUnspec;
        standard.setAdapter(single);
        standard.getView(parent, 0, atMost120, unspecified);
        assertThat(nullAtMostUnspec.getLayoutParams().width)
                .isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT);
        assertThat(nullAtMostUnspec.getLayoutParams().height)
                .isEqualTo(ViewGroup.LayoutParams.WRAP_CONTENT);
        assertThat(nullAtMostUnspec.mLastWidthSpec).isEqualTo(atMost120);
        assertThat(nullAtMostUnspec.mLastHeightSpec).isEqualTo(unspecified);

        // Explicit MATCH_PARENT, WRAP_CONTENT, and fixed pixel LayoutParams under standard mode.
        final SpecRecordingView explicitWrap = new SpecRecordingView(activity, 50, 20);
        explicitWrap.setLayoutParams(
                new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        single.mView = explicitWrap;
        standard.setAdapter(single);
        standard.getView(parent, 0, exact120, exact48);
        assertThat(explicitWrap.mLastWidthSpec).isEqualTo(atMost120);
        assertThat(explicitWrap.mLastHeightSpec).isEqualTo(exact48);
        assertThat(explicitWrap.getMeasuredWidth()).isEqualTo(50);
        assertThat(explicitWrap.getMeasuredHeight()).isEqualTo(48);

        final SpecRecordingView explicitFixed = new SpecRecordingView(activity, 50, 20);
        explicitFixed.setLayoutParams(new ViewGroup.LayoutParams(60, 30));
        single.mView = explicitFixed;
        standard.setAdapter(single);
        standard.getView(parent, 0, exact120, exact48);
        assertThat(explicitFixed.getMeasuredWidth()).isEqualTo(60);
        assertThat(explicitFixed.getMeasuredHeight()).isEqualTo(30);

        // withExactItemDimensions() passes host specs straight through regardless of LayoutParams.
        final AdapterViewManager exactManager = AdapterViewManager.withExactItemDimensions();
        final SpecRecordingView exactOverride = new SpecRecordingView(activity, 50, 20);
        exactOverride.setLayoutParams(new ViewGroup.LayoutParams(60, 30));
        single.mView = exactOverride;
        exactManager.setAdapter(single);
        exactManager.getView(parent, 0, exact120, exact48);
        exactOverride.layout(
                0, 0, exactOverride.getMeasuredWidth(), exactOverride.getMeasuredHeight());
        assertThat(exactOverride.mLastWidthSpec).isEqualTo(exact120);
        assertThat(exactOverride.mLastHeightSpec).isEqualTo(exact48);
        assertThat(exactOverride.getMeasuredWidth()).isEqualTo(120);
        assertThat(exactOverride.getMeasuredHeight()).isEqualTo(48);
        assertThat(exactManager.isMeasuredFor(exactOverride, exact120, exact48)).isTrue();
    }

    @Test
    public void listViewTwoPassAtMostToExactlyKeepsRecycledAndFreshRowWidthsConsistent() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ListView<BaseAdapter> list = new ListView<>(activity);
        final BaseAdapter adapter =
                new BaseAdapter() {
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
                        return position;
                    }

                    @Override
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        if (convertView != null) {
                            return convertView;
                        }
                        // Leave LayoutParams null so AdapterViewManager.defaultLayoutDimension
                        // assigns them during Pass 1 (AT_MOST) and Pass 2 (EXACTLY).
                        return new SpecRecordingView(parent.getContext(), 80, 50);
                    }
                };
        list.setAdapter(adapter);
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        root.addView(
                list,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Pass 1: AT_MOST width (e.g., parent measuring WRAP_CONTENT width before final EXACTLY).
        list.measure(
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        // Pass 2: EXACTLY width 200 -> layout and scroll so recycled Pass-1 and fresh Pass-2
        // views coexist in the viewport.
        list.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 200, 200);
        final AbstractAdapterView<?, ?> host = list;
        host.scrollForInput(-150);

        assertThat(list.getChildCount()).isGreaterThanOrEqualTo(3);
        for (int index = 0; index < list.getChildCount(); index++) {
            final View child = list.getChildAt(index);
            assertThat(child.getLayoutParams().width)
                    .isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT);
            assertThat(child.getMeasuredWidth()).isEqualTo(200);
            assertThat(child.getWidth()).isEqualTo(200);
        }
    }

    @Test
    public void externalHeaderMeasureDriftForcesRemeasureAndLayoutOnNextPlaceTileFast() {
        final Cards pinned = new Cards(13, 0, true);
        final Cards tail = new Cards(20, 100, false);
        open(
                true,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final CountingHeaderView header = (CountingHeaderView) at(0);
        final int expectedWidth = header.getWidth();
        scroll(100);
        assertThat(mView.sceneLayout().hasPinnedChildren()).isTrue();

        // Externally measure header to mismatched dimensions without requesting layout.
        header.measure(
                View.MeasureSpec.makeMeasureSpec(52, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(20, View.MeasureSpec.EXACTLY));
        assertThat(header.isLayoutRequested()).isFalse();
        assertThat(header.getMeasuredWidth()).isEqualTo(52);

        header.resetCounters();
        scroll(4);
        assertThat(header.mMeasureCalls).isOne();
        assertThat(header.mLayoutCalls).isOne();
        assertThat(header.getMeasuredWidth()).isEqualTo(expectedWidth);
        assertThat(header.getMeasuredHeight()).isEqualTo(HEADER_EXTENT);

        // Next scroll frame stays back on the offset fast path.
        scroll(4);
        assertThat(header.mMeasureCalls).isOne();
        assertThat(header.mLayoutCalls).isOne();
    }

    @Test
    public void reentrantHierarchyRemoveDuringPositionPinnedChildrenUnpinIsSafe() {
        for (final boolean clearAdapter : new boolean[] {false, true}) {
            final Cards pinned = new Cards(5, 0, true);
            final Cards tail = new Cards(20, 100, false);
            open(
                    true,
                    new Cards[] {pinned, tail},
                    child ->
                            child == pinned
                                    ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                    : SectionLayout.rows());
            final CountingHeaderView header = (CountingHeaderView) at(0);
            scroll(100);
            assertThat(mView.sceneLayout().hasPinnedChildren()).isTrue();

            // Transient state forces synchronous removeViewInAdapterView -> onChildViewRemoved
            // directly inside positionPinnedChildren() when header unpins.
            header.setHasTransientState(true);
            final boolean[] fired = {false};
            mView.setOnHierarchyChangeListener(
                    new ViewGroup.OnHierarchyChangeListener() {
                        @Override
                        public void onChildViewAdded(final View parent, final View child) {}

                        @Override
                        public void onChildViewRemoved(final View parent, final View child) {
                            if (child == header && !fired[0]) {
                                fired[0] = true;
                                if (clearAdapter) {
                                    mView.setAdapter(null);
                                } else {
                                    mSections.notifyDataSetChanged();
                                }
                            }
                        }
                    });

            // Scroll past section 0 occupiedEnd (232) so positionPinnedChildren detaches header.
            scroll(140);
            assertThat(fired[0]).isTrue();
            assertThat(header.getParent()).isNull();
            header.setHasTransientState(false);
            mView.setOnHierarchyChangeListener(null);

            if (clearAdapter) {
                assertThat(mView.getChildCount()).isZero();
                assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
            } else {
                layout(mWidth, mHeight);
                assertValidDrawingOrderBijection(mView, mView.sceneLayout().getPinnedHeading());
            }
        }
    }

    @Test
    public void reentrantNotifyDataSetChangedDuringTakePinnedOnMeasureLeavesNoOrphans() {
        final Cards pinned = new Cards(13, 0, true);
        final Cards tail = new Cards(20, 100, false);
        open(
                true,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final CountingHeaderView header = (CountingHeaderView) at(0);
        scroll(100);
        assertThat(mView.sceneLayout().hasPinnedChildren()).isTrue();

        final boolean[] fired = {false};
        header.requestLayout();
        header.mOnMeasureHook =
                () -> {
                    if (!fired[0]) {
                        fired[0] = true;
                        mSections.notifyDataSetChanged();
                    }
                };

        // Reclaim header into group 0 -> placeTileFast slow path calls measureView -> onMeasure.
        scroll(-60);
        assertThat(fired[0]).isTrue();
        assertThat(mView.getChildCount()).isZero();
        assertThat(header.getParent()).isNull();

        header.mOnMeasureHook = null;
        layout(mWidth, mHeight);
        scroll(100);
        assertThat(at(0)).isNotNull();
        assertValidDrawingOrderBijection(mView, mView.sceneLayout().getPinnedHeading());
    }

    @Test
    public void reentrantNotifyDataSetChangedDuringEnsurePinnedOnChildViewAddedIsSafe() {
        final Cards pinned = new Cards(500, 0, true);
        open(true, new Cards[] {pinned}, child -> SectionLayout.grid(2).withPinnedHeader(48));

        final boolean[] fired = {false};
        mView.setOnHierarchyChangeListener(
                new ViewGroup.OnHierarchyChangeListener() {
                    @Override
                    public void onChildViewAdded(final View parent, final View child) {
                        if (child instanceof CountingHeaderView && !fired[0]) {
                            fired[0] = true;
                            mSections.notifyDataSetChanged();
                        }
                    }

                    @Override
                    public void onChildViewRemoved(final View parent, final View child) {}
                });

        // Distant jump forces ensurePinned(0) to attach a fresh CountingHeaderView.
        mView.scrollToPosition(301);
        layout(mWidth, mHeight);
        assertThat(fired[0]).isTrue();
        assertThat(mView.getChildCount()).isZero();

        mView.setOnHierarchyChangeListener(null);
        mView.forceLayout();
        layout(mWidth, mHeight);
        assertThat(at(0)).isNotNull();
        assertValidDrawingOrderBijection(mView, at(0));
    }

    @Test
    public void reentrantNotifyDataSetChangedDuringPlaceTileFastSetSelectedAbortsCleanly() {
        final Cards pinned = new Cards(13, 0, true);
        final Cards tail = new Cards(20, 100, false);
        open(
                true,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final CountingHeaderView header = (CountingHeaderView) at(0);
        scroll(100);
        assertThat(mView.sceneLayout().hasPinnedChildren()).isTrue();

        // Force view.isSelected() != isViewSelected(0) so placeTileFast invokes setSelected(false).
        header.setSelected(true);
        header.resetCounters();
        final boolean[] fired = {false};
        header.mOnSetSelectedHook =
                () -> {
                    if (!fired[0]) {
                        fired[0] = true;
                        mSections.notifyDataSetChanged();
                    }
                };

        scroll(4);
        assertThat(fired[0]).isTrue();
        assertThat(header.mMeasureCalls).isZero();
        assertThat(header.mLayoutCalls).isZero();

        header.mOnSetSelectedHook = null;
        layout(mWidth, mHeight);
        assertValidDrawingOrderBijection(mView, mView.sceneLayout().getPinnedHeading());
    }

    @Test
    public void regroupDrawnRowsAndAdapterClearResetCustomDrawingOrderWhenUnpinnedNonIdentity() {
        for (final boolean clearAdapter : new boolean[] {false, true}) {
            final Cards leadHeaderless = new Cards(4, 0, false);
            final Cards pinnedOne = new Cards(40, 100, true);
            open(
                    true,
                    new Cards[] {leadHeaderless, pinnedOne},
                    child ->
                            child == pinnedOne
                                    ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                    : SectionLayout.grid(2));

            // Jump into pinnedOne body so ensurePinned attaches headerOne at the end of mView.
            mView.scrollToPosition(12);
            layout(mWidth, mHeight);
            final View headerOne = at(4);
            assertThat(mView.indexOfChild(headerOne)).isEqualTo(mView.getChildCount() - 1);

            // Scroll back to S = 160 to reclaim headerOne into its home group and unpin into
            // leadHeaderless while pinnedOne's first body row remains visible after headerOne.
            // headerOne stays physically last while drawing order places it in the middle.
            scroll(-100);
            scroll(-100);
            scroll(-108);
            assertThat(at(4)).isSameAs(headerOne);
            assertThat(mView.sceneLayout().getPinnedHeading()).isNull();
            assertThat(mView.sceneLayout().hasPinnedChildren()).isFalse();
            assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isTrue();
            assertValidDrawingOrderBijection(mView, null);

            if (clearAdapter) {
                mView.setAdapter(null);
            } else {
                // Structural removal runs regroupDrawnRows() immediately before the next layout.
                pinnedOne.removeBodyItem(1);
            }
            assertThat(mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
        }
    }

    @Test
    public void nonAbstractAdapterViewHostFallsBackToBringChildToFrontAndHandlesTouchHitTest() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final PlainPatternHost plainHost = new PlainPatternHost(activity);
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        root.addView(plainHost, new FrameLayout.LayoutParams(192, 64));
        plainHost.measure(
                View.MeasureSpec.makeMeasureSpec(192, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(64, View.MeasureSpec.EXACTLY));
        plainHost.layout(0, 0, 192, 64);

        final AdapterViewManager views = new AdapterViewManager();
        views.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 200;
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
                        final View view =
                                convertView != null ? convertView : new View(parent.getContext());
                        view.setFocusableInTouchMode(true);
                        return view;
                    }
                });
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
        final BaseAdapter rows =
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 10;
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
                        final View view =
                                convertView != null ? convertView : new View(parent.getContext());
                        view.setLayoutParams(new ViewGroup.LayoutParams(200, 60));
                        return view;
                    }
                };
        badView.setAdapter(rows);
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        root.addView(badView, new FrameLayout.LayoutParams(200, 180));
        badView.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(180, View.MeasureSpec.EXACTLY));
        badView.layout(0, 0, 200, 180);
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

    private void open(
            final boolean vertical,
            final Cards[] sections,
            final SectionLayoutLookup<Adapter> lookup) {
        open(
                vertical,
                vertical ? R.layout.sticky_pattern_vertical : R.layout.sticky_pattern_horizontal,
                sections,
                lookup,
                null);
    }

    private void open(
            final boolean vertical,
            final int layoutRes,
            final Cards[] sections,
            final SectionLayoutLookup<Adapter> lookup,
            final HostConfigurator configurator) {
        mVertical = vertical;
        mWidth = vertical ? 196 : 172;
        mHeight = vertical ? 172 : 196;
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        final LayoutInflater inflater = LayoutInflater.from(mActivity).cloneInContext(mActivity);
        inflater.setFactory2(
                new LayoutInflater.Factory2() {
                    @Override
                    public View onCreateView(
                            final View parent,
                            final String name,
                            final Context context,
                            final AttributeSet attrs) {
                        if (GridPatternView.class.getName().equals(name)) {
                            return new TrackedStickyPatternView(context, attrs);
                        }
                        return null;
                    }

                    @Override
                    public View onCreateView(
                            final String name, final Context context, final AttributeSet attrs) {
                        return onCreateView(null, name, context, attrs);
                    }
                });
        mView = (TrackedStickyPatternView) inflater.inflate(layoutRes, null);
        mView.setPadding(
                vertical ? 9 : START_PADDING,
                vertical ? START_PADDING : 9,
                vertical ? 11 : 13,
                vertical ? 13 : 11);
        mView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (configurator != null) {
            configurator.configure(mView);
        }
        mSections = new SectionAdapter(8, true);
        for (int index = 0; index < sections.length; index++) {
            mSections.insertSection(index, sections[index]);
        }
        mView.setAdapter(mSections);
        mView.setSectionLayoutLookup(lookup);
        final FrameLayout root = new FrameLayout(mActivity);
        mActivity.setContentView(root);
        root.addView(mView, new FrameLayout.LayoutParams(mWidth, mHeight));
        layout(mWidth, mHeight);
    }

    private interface HostConfigurator {
        void configure(TrackedStickyPatternView view);
    }

    private void layout(final int width, final int height) {
        mView.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        mView.layout(0, 0, width, height);
    }

    private void scroll(final int distance) {
        final AbstractAdapterView<?, ?> host = mView;
        host.scrollForInput(-distance);
    }

    private Bitmap drawHost() {
        final Bitmap bitmap =
                Bitmap.createBitmap(mView.getWidth(), mView.getHeight(), Bitmap.Config.ARGB_8888);
        mView.draw(new Canvas(bitmap));
        return bitmap;
    }

    private void tap(final int x, final int y) {
        for (final int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            dispatchTouch(1, 1 + action, action, x, y);
        }
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void longPressAndRelease(final int x, final int y) {
        final long down = SystemClock.uptimeMillis();
        dispatchTouch(down, down, MotionEvent.ACTION_DOWN, x, y);
        shadowOf(Looper.getMainLooper())
                .idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 100L));
        dispatchTouch(
                down,
                down + ViewConfiguration.getLongPressTimeout() + 120L,
                MotionEvent.ACTION_UP,
                x,
                y);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void dispatchTouch(
            final long downTime, final long eventTime, final int action, final int x, final int y) {
        dispatchTouchTo(mView, downTime, eventTime, action, x, y);
    }

    private static void dispatchTouchTo(
            final View target,
            final long downTime,
            final long eventTime,
            final int action,
            final int x,
            final int y) {
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private int start(final View view) {
        return mVertical ? view.getTop() : view.getLeft();
    }

    private View at(final int position) {
        View found = null;
        for (int index = 0; index < mView.getChildCount(); index++) {
            final View child = mView.getChildAt(index);
            if (mView.getPositionForView(child) == position) {
                assertThat(found).isNull();
                found = child;
            }
        }
        assertThat(found).as("child at adapter position %d", position).isNotNull();
        return found;
    }

    private static void assertValidDrawingOrderBijection(
            final TrackedStickyPatternView view, final View expectedLast) {
        assertValidDrawingOrderBijection(view, view.getChildCount(), expectedLast);
    }

    private static void assertValidDrawingOrderBijection(
            final TrackedStickyPatternView view, final int childCount, final View expectedLast) {
        final boolean[] seen = new boolean[childCount];
        int lastMapped = -1;
        for (int drawingPosition = 0; drawingPosition < childCount; drawingPosition++) {
            final int childIndex = view.childDrawingOrderAt(childCount, drawingPosition);
            assertThat(childIndex).isBetween(0, childCount - 1);
            assertThat(seen[childIndex]).isFalse();
            seen[childIndex] = true;
            lastMapped = childIndex;
        }
        if (expectedLast != null && childCount > 0) {
            final int stickyIndex = view.indexOfChild(expectedLast);
            assertThat(stickyIndex).isBetween(0, childCount - 1);
            assertThat(lastMapped).isEqualTo(stickyIndex);
        }
    }

    private static CountingVisibleSet countVisibleSets(final LayoutManager<?> manager)
            throws ReflectiveOperationException {
        final CountingVisibleSet visible = new CountingVisibleSet();
        final Field scratch = GridPatternLayoutManager.class.getDeclaredField("mVisibleTiles");
        scratch.setAccessible(true);
        scratch.set(manager, visible);
        return visible;
    }

    private static final class CountingVisibleSet extends BitSet {
        private static final long serialVersionUID = 1L;
        private int mQueries;

        @Override
        public void clear() {
            mQueries++;
            super.clear();
        }
    }

    private static final class TrackedStickyPatternView extends GridPatternView<Adapter> {
        private int mBringChildToFrontCalls;
        private int mRequestLayoutCalls;

        TrackedStickyPatternView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        void resetCounters() {
            mBringChildToFrontCalls = 0;
            mRequestLayoutCalls = 0;
        }

        GridPatternLayoutManager layoutManager() {
            return (GridPatternLayoutManager) sceneLayout();
        }

        boolean isChildrenDrawingOrderEnabledPublic() {
            return isChildrenDrawingOrderEnabled();
        }

        int childDrawingOrderAt(final int childCount, final int drawingPosition) {
            return getChildDrawingOrder(childCount, drawingPosition);
        }

        @Override
        public void bringChildToFront(final View child) {
            mBringChildToFrontCalls++;
            super.bringChildToFront(child);
        }

        @Override
        public void requestLayout() {
            mRequestLayoutCalls++;
            super.requestLayout();
        }
    }

    private static final class CountingHeaderView extends LinearLayout {
        private int mMeasureCalls;
        private int mLayoutCalls;
        private Runnable mOnMeasureHook;
        private Runnable mOnSetSelectedHook;

        CountingHeaderView(final Context context) {
            super(context);
        }

        void resetCounters() {
            mMeasureCalls = 0;
            mLayoutCalls = 0;
        }

        @Override
        protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
            mMeasureCalls++;
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            if (mOnMeasureHook != null) {
                mOnMeasureHook.run();
            }
        }

        @Override
        public void setSelected(final boolean selected) {
            super.setSelected(selected);
            if (mOnSetSelectedHook != null) {
                mOnSetSelectedHook.run();
            }
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mLayoutCalls++;
            super.onLayout(changed, left, top, right, bottom);
        }
    }

    private static final class Cards extends IncrementalAdapter implements View.OnClickListener {
        private int mCount;
        private final long mOffset;
        private final boolean mHeader;
        private boolean mClickableHeaderButton = true;
        private boolean mWrapContentHeader;
        private int mHeaderClicks;
        private int mBodyClicks;

        Cards(final int count, final long offset, final boolean header) {
            mCount = count;
            mOffset = offset;
            mHeader = header;
        }

        void removeBodyItem(final int localPosition) {
            mCount--;
            notifyItemRangeRemoved(localPosition, 1);
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return mOffset + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return mHeader && position == 0 ? 1 : 0;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            if (getItemViewType(position) == 0) {
                final TextView body =
                        recycled == null ? new TextView(parent.getContext()) : (TextView) recycled;
                body.setText("");
                body.setBackgroundColor(Color.BLUE);
                body.setElevation(0f);
                if (mClickableHeaderButton) {
                    body.setOnClickListener(this);
                } else {
                    body.setOnClickListener(null);
                    body.setClickable(false);
                }
                return body;
            }
            if (recycled != null) return recycled;
            final CountingHeaderView header = new CountingHeaderView(parent.getContext());
            header.setBackgroundColor(Color.RED);
            header.setElevation(0f);
            if (mWrapContentHeader) {
                header.setLayoutParams(
                        new ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            if (mClickableHeaderButton) {
                final Button button = new Button(parent.getContext());
                button.setId(android.R.id.button2);
                button.setBackgroundColor(Color.TRANSPARENT);
                button.setOnClickListener(this);
                header.addView(
                        button,
                        mWrapContentHeader
                                ? new LinearLayout.LayoutParams(40, 24)
                                : new LinearLayout.LayoutParams(-1, -1));
            }
            return header;
        }

        @Override
        public void onClick(final View view) {
            if (view.getId() == android.R.id.button2) mHeaderClicks++;
            else mBodyClicks++;
        }
    }

    private static final class RecordingGestureListener implements OnItemGestureListener {
        private int mSwipedPosition = -1;
        private int mSwipedDirection = -1;
        private int mMovedFrom = -1;
        private int mMovedTo = -1;
        private int mDropFrom = -1;
        private int mDropTo = -1;
        private View mDropTarget;

        void reset() {
            mSwipedPosition = -1;
            mSwipedDirection = -1;
            mMovedFrom = -1;
            mMovedTo = -1;
            mDropFrom = -1;
            mDropTo = -1;
            mDropTarget = null;
        }

        @Override
        public boolean canDrag(final int position) {
            return true;
        }

        @Override
        public boolean canSwipe(final int position, final int direction) {
            return true;
        }

        @Override
        public void onDrawDropTarget(
                final Canvas canvas, final View target, final int from, final int to) {
            mDropTarget = target;
            mDropFrom = from;
            mDropTo = to;
        }

        @Override
        public boolean onMove(final int from, final int to) {
            mMovedFrom = from;
            mMovedTo = to;
            return true;
        }

        @Override
        public boolean onSwipe(final int position, final int direction) {
            mSwipedPosition = position;
            mSwipedDirection = direction;
            return true;
        }
    }

    private static final class SpecRecordingView extends View {
        private final int mIntrinsicWidth;
        private final int mIntrinsicHeight;
        private int mLastWidthSpec;
        private int mLastHeightSpec;
        private int mMeasureCalls;
        private boolean mForceNullLayoutParams;

        SpecRecordingView(
                final Context context, final int intrinsicWidth, final int intrinsicHeight) {
            super(context);
            mIntrinsicWidth = intrinsicWidth;
            mIntrinsicHeight = intrinsicHeight;
        }

        @Override
        public ViewGroup.LayoutParams getLayoutParams() {
            return mForceNullLayoutParams ? null : super.getLayoutParams();
        }

        @Override
        protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
            mMeasureCalls++;
            mLastWidthSpec = widthMeasureSpec;
            mLastHeightSpec = heightMeasureSpec;
            setMeasuredDimension(
                    resolveDimension(widthMeasureSpec, mIntrinsicWidth),
                    resolveDimension(heightMeasureSpec, mIntrinsicHeight));
        }

        private static int resolveDimension(final int spec, final int intrinsic) {
            final int mode = MeasureSpec.getMode(spec);
            final int size = MeasureSpec.getSize(spec);
            if (mode == MeasureSpec.EXACTLY) return size;
            if (mode == MeasureSpec.AT_MOST) return Math.min(intrinsic, size);
            return intrinsic;
        }
    }

    private static final class SingleViewAdapter extends BaseAdapter {
        private View mView;

        @Override
        public int getCount() {
            return mView == null ? 0 : 1;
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
            return mView;
        }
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
