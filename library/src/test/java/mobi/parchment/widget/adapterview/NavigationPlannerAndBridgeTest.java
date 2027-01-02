// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Parcel;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class NavigationPlannerAndBridgeTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void navigationPlannerCoversKeysPageStepsBoundaryCircularAndCellNeighborTies() {
        assertTrue(NavigationPlanner.isDirectionalKey(InputModalityArbiter.KEY_DPAD_LEFT));
        assertTrue(NavigationPlanner.isPageOrBoundaryKey(InputModalityArbiter.KEY_PAGE_DOWN));
        assertTrue(NavigationPlanner.isNavigationKey(InputModalityArbiter.KEY_MOVE_HOME));
        assertEquals(
                NavigationPlanner.FOCUS_LEFT,
                NavigationPlanner.focusDirection(InputModalityArbiter.KEY_DPAD_LEFT));
        assertEquals(
                NavigationPlanner.FOCUS_RIGHT,
                NavigationPlanner.focusDirection(InputModalityArbiter.KEY_DPAD_RIGHT));
        assertEquals(
                NavigationPlanner.FOCUS_UP,
                NavigationPlanner.focusDirection(InputModalityArbiter.KEY_DPAD_UP));
        assertEquals(
                NavigationPlanner.FOCUS_DOWN,
                NavigationPlanner.focusDirection(InputModalityArbiter.KEY_DPAD_DOWN));
        assertTrue(NavigationPlanner.isPhysicalForward(InputModalityArbiter.KEY_DPAD_RIGHT));
        assertTrue(NavigationPlanner.isPhysicalForward(InputModalityArbiter.KEY_DPAD_DOWN));
        assertFalse(NavigationPlanner.isPhysicalForward(InputModalityArbiter.KEY_DPAD_LEFT));
        assertTrue(NavigationPlanner.isHorizontalKey(InputModalityArbiter.KEY_DPAD_LEFT));
        assertTrue(NavigationPlanner.isHorizontalKey(InputModalityArbiter.KEY_DPAD_RIGHT));
        assertFalse(NavigationPlanner.isHorizontalKey(InputModalityArbiter.KEY_DPAD_UP));
        assertTrue(NavigationPlanner.isVerticalKey(InputModalityArbiter.KEY_DPAD_UP));
        assertTrue(NavigationPlanner.isVerticalKey(InputModalityArbiter.KEY_DPAD_DOWN));
        assertFalse(NavigationPlanner.isVerticalKey(InputModalityArbiter.KEY_DPAD_LEFT));
        assertFalse(NavigationPlanner.resolveLogicalForward(true, true, -1));
        assertTrue(NavigationPlanner.resolveLogicalForward(true, false, -1));
        assertEquals(
                NavigationPlanner.FOCUS_UP, NavigationPlanner.axisFocusDirection(true, true, -1));
        assertEquals(
                NavigationPlanner.FOCUS_DOWN, NavigationPlanner.axisFocusDirection(true, true, 1));
        assertEquals(
                NavigationPlanner.FOCUS_LEFT,
                NavigationPlanner.axisFocusDirection(true, false, -1));
        assertEquals(
                NavigationPlanner.FOCUS_RIGHT,
                NavigationPlanner.axisFocusDirection(true, false, 1));
        assertEquals(20, NavigationPlanner.singleOversizedItemStepPx(100));
        assertEquals(1, NavigationPlanner.singleOversizedItemStepPx(0));

        // estimatePageStep: invalid range, single item, covered <= viewport, covered > viewport.
        assertEquals(3, NavigationPlanner.estimatePageStep(-1, 2, 3, 200, 400));
        assertEquals(1, NavigationPlanner.estimatePageStep(0, 0, 1, 200, 400));
        assertEquals(4, NavigationPlanner.estimatePageStep(0, 3, 4, 200, 180));
        assertEquals(2, NavigationPlanner.estimatePageStep(0, 3, 4, 200, 400));

        // findBoundaryTarget & findFirstEnabled (empty, circular wrap fwd & bwd, OOB, none
        // enabled).
        assertEquals(-1, NavigationPlanner.findBoundaryTarget(true, 0, p -> true));
        assertEquals(4, NavigationPlanner.findBoundaryTarget(true, 5, p -> true));
        assertEquals(1, NavigationPlanner.findBoundaryTarget(false, 5, p -> p >= 1));
        assertEquals(-1, NavigationPlanner.findFirstEnabled(0, 4, true, 0, false, p -> true));
        assertEquals(-1, NavigationPlanner.findFirstEnabled(-1, 4, true, 5, false, p -> true));
        assertEquals(0, NavigationPlanner.findFirstEnabled(4, 4, true, 5, true, p -> p == 0));
        assertEquals(4, NavigationPlanner.findFirstEnabled(0, 0, false, 5, true, p -> p == 4));
        assertEquals(-1, NavigationPlanner.findFirstEnabled(0, 4, true, 5, true, p -> false));

        // resolvePageTarget: circular (hit & miss), linear (fwd/bwd, fallback between source and
        // raw, edge at raw==source).
        assertEquals(-1, NavigationPlanner.resolvePageTarget(-1, 3, true, 10, false, p -> true));
        assertEquals(-1, NavigationPlanner.resolvePageTarget(9, 3, true, 10, false, p -> true));
        assertEquals(4, NavigationPlanner.resolvePageTarget(1, 3, true, 10, false, p -> true));
        assertEquals(3, NavigationPlanner.resolvePageTarget(1, 4, true, 10, false, p -> p < 4));
        assertEquals(5, NavigationPlanner.resolvePageTarget(8, 4, false, 10, false, p -> p > 4));
        assertEquals(-1, NavigationPlanner.resolvePageTarget(1, 3, true, 10, false, p -> p == 1));
        assertEquals(2, NavigationPlanner.resolvePageTarget(8, 4, true, 10, true, p -> true));
        assertEquals(6, NavigationPlanner.resolvePageTarget(0, 4, false, 10, true, p -> true));
        assertEquals(-1, NavigationPlanner.resolvePageTarget(0, 2, true, 4, true, p -> p == 0));

        // findCellNeighbor: 2x3 grid geometry testing same-cell, cross-cell, circular wrap,
        // non-overlap tiebreak, horizontal & vertical!
        final NavigationPlanner.CellGeometrySource grid =
                new NavigationPlanner.CellGeometrySource() {
                    @Override
                    public int windowCellLimit() {
                        return 3;
                    }

                    @Override
                    public int getCellPosition(final int adapterPosition) {
                        return adapterPosition / 2;
                    }

                    @Override
                    public int getCellBreadthUnits(final int cell) {
                        return 2;
                    }

                    @Override
                    public int getFirstAdapterPositionInCell(final int cell) {
                        return cell * 2;
                    }

                    @Override
                    public int getLastAdapterPositionInCell(final int cell) {
                        return cell * 2 + 1;
                    }

                    @Override
                    public void getItemBoundsInCell(final int pos, final int[] out) {
                        final int col = pos % 2;
                        out[0] = col * 100;
                        out[1] = 0;
                        out[2] = col * 100 + 100;
                        out[3] = 100;
                    }
                };
        final int[] src = new int[4];
        final int[] cand = new int[4];
        assertEquals(
                -1,
                NavigationPlanner.findCellNeighbor(
                        -1, true, true, false, 6, false, grid, p -> true, src, cand));
        // Horizontal within same cell: 0 -> 1, 1 -> 0, and boundary miss when !along.
        assertEquals(
                1,
                NavigationPlanner.findCellNeighbor(
                        0, true, true, false, 6, false, grid, p -> true, src, cand));
        assertEquals(
                0,
                NavigationPlanner.findCellNeighbor(
                        1, true, false, false, 6, false, grid, p -> true, src, cand));
        assertEquals(
                -1,
                NavigationPlanner.findCellNeighbor(
                        1, true, true, false, 6, false, grid, p -> true, src, cand));
        // Vertical along cells: 0 -> 2, circular wrap 4 -> 0, backward circular wrap 0 -> 4,
        // non-overlap fallback when direct col disabled!
        assertEquals(
                2,
                NavigationPlanner.findCellNeighbor(
                        0, false, true, true, 6, false, grid, p -> true, src, cand));
        assertEquals(
                3,
                NavigationPlanner.findCellNeighbor(
                        0, false, true, true, 6, false, grid, p -> p != 2, src, cand));
        assertEquals(
                0,
                NavigationPlanner.findCellNeighbor(
                        4, false, true, true, 6, true, grid, p -> true, src, cand));
        assertEquals(
                4,
                NavigationPlanner.findCellNeighbor(
                        0, false, false, true, 6, true, grid, p -> true, src, cand));
        assertEquals(
                -1,
                NavigationPlanner.findCellNeighbor(
                        4, false, true, true, 6, false, grid, p -> true, src, cand));
    }

    @Test
    public void layoutManagerBridgeNullAndLiveFocusKeylineAndParcelableCreatorsCovered() {
        // Null layoutManager guards in LayoutManagerBridge!
        final LayoutManagerBridge nullBridge = new LayoutManagerBridge(null);
        assertEquals(0, nullBridge.onSingleTapUp(mRoot, new View(mActivity)));
        assertEquals(0, nullBridge.snapTo(mRoot));
        assertEquals(LayoutManager.INVALID_POSITION, nullBridge.projectedScrollItem(mRoot, -50));
        assertFalse(nullBridge.snapsToItem());
        assertFalse(nullBridge.settlesFlingWithSpring());
        assertFalse(nullBridge.hasPatternFlingTarget());
        nullBridge.onFlingStarted(500f);
        assertNull(nullBridge.adapterToken());
        assertEquals(0, nullBridge.adapterCount());
        assertEquals(0, nullBridge.bindingGeneration());
        assertEquals(LayoutManager.INVALID_POSITION, nullBridge.findStableId(1L, 0));
        nullBridge.beginStableSeek(SnapAlignment.CENTER);
        nullBridge.clearStableSeekLine();
        nullBridge.finishStableSeek(0);
        assertEquals(0, nullBridge.getFlingSnapAdjustment(mRoot, -100));
        assertFalse(nullBridge.hasFocalSnap());
        assertEquals(0, nullBridge.getFocalSnapDistance());
        assertEquals(0, nullBridge.getFocalFlingSnapAdjustment(-100, -500f));
        assertEquals(LayoutManager.INVALID_POSITION, nullBridge.projectedFocalScrollItem(-100));
        assertEquals(0, nullBridge.getMagneticSnapAdjustment(mRoot, -100, -500f));
        assertFalse(nullBridge.hasAScrollTarget());
        assertEquals(5, nullBridge.clampToAdapter(5));
        assertFalse(nullBridge.isPositionDrawn(0));
        assertEquals(0, nullBridge.getScrollToPositionDistance(mRoot, 0));

        // Live LayoutManagerBridge methods.
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        list.setAdapter(SharedTestAdapters.FixedRows.stable(12, 200, 100).withFocusable(true));
        list.setSnapAlignment(SnapAlignment.CENTER);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 300);
        final LayoutManager<?> lm = ((AbstractAdapterView<?, ?>) list).sceneLayout();
        final LayoutManagerBridge liveBridge = new LayoutManagerBridge(lm);
        liveBridge.onSingleTapUp(list, list.getChildAt(1));
        liveBridge.snapTo(list);
        liveBridge.projectedScrollItem(list, -120);
        liveBridge.snapsToItem();
        liveBridge.settlesFlingWithSpring();
        liveBridge.hasPatternFlingTarget();
        liveBridge.onFlingStarted(2000f);
        assertNotNull(liveBridge.adapterToken());
        assertEquals(12, liveBridge.adapterCount());
        assertEquals(0, liveBridge.findStableId(0L, 0));
        liveBridge.beginStableSeek(SnapAlignment.START);
        liveBridge.clearStableSeekLine();
        liveBridge.finishStableSeek(1);
        liveBridge.getFlingSnapAdjustment(list, -100);
        liveBridge.hasFocalSnap();
        liveBridge.getFocalSnapDistance();
        liveBridge.getFocalFlingSnapAdjustment(-100, -500f);
        liveBridge.projectedFocalScrollItem(-100);
        liveBridge.getMagneticSnapAdjustment(list, -100, -500f);
        assertTrue(liveBridge.hasAScrollTarget());
        assertEquals(11, liveBridge.clampToAdapter(99));
        assertTrue(liveBridge.isPositionDrawn(0));
        liveBridge.getScrollToPositionDistance(list, 1);

        // FocusKeylineController: request, afterLayout, cancel, run, distance (vertical/horizontal,
        // fromEnd, pinned heading forward & reversed, untransformed bounds).
        final AtomicInteger scrolled = new AtomicInteger();
        final FocusKeylineController keyline =
                new FocusKeylineController(SnapAlignment.CENTER) {
                    @Override
                    protected int distance(final ViewGroup host, final View focus) {
                        return distance(host, focus, true, false);
                    }

                    @Override
                    protected void scroll(final ViewGroup host, final int dist) {
                        scrolled.addAndGet(dist);
                    }
                };
        keyline.request(null);
        final FrameLayout hostBox = new FrameLayout(mActivity);
        final View heading = new View(mActivity);
        final View item = new View(mActivity);
        item.setFocusable(true);
        hostBox.addView(heading, new FrameLayout.LayoutParams(200, 40));
        hostBox.addView(item, new FrameLayout.LayoutParams(200, 60));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, hostBox, 200, 300);
        heading.layout(0, 0, 200, 40);
        item.layout(0, 200, 200, 260);
        // Test vertical/horizontal, fromEnd true/false, reversed true/false with pinned heading!
        keyline.distance(hostBox, item, true, false, heading, false);
        keyline.distance(hostBox, item, true, true, heading, true);
        keyline.distance(hostBox, item, false, false, heading, false);
        keyline.distance(hostBox, item, false, true, heading, true);
        assertEquals(0, keyline.distance(hostBox, new View(mActivity), true, false, null, false));
        assertFalse(FocusKeylineController.computeUntransformedBounds(null, item, new Rect()));
        assertFalse(FocusKeylineController.computeUntransformedBounds(hostBox, null, new Rect()));
        keyline.afterLayout(hostBox);
        keyline.request(hostBox);
        keyline.request(hostBox); // already posted
        keyline.run();
        keyline.cancel();

        // Parcelable CREATOR.newArray + createFromParcel for LayoutManagerState,
        // StableLayoutManagerState, SectionScrubber.SavedState!
        assertEquals(2, LayoutManagerState.CREATOR.newArray(2).length);
        assertEquals(2, StableLayoutManagerState.CREATOR.newArray(2).length);
        assertEquals(2, SectionScrubber.SavedState.CREATOR.newArray(2).length);
        final LayoutManagerState<View> lms =
                new LayoutManagerState<>(View.BaseSavedState.EMPTY_STATE, 3, 12);
        final Parcel p1 = Parcel.obtain();
        lms.writeToParcel(p1, 0);
        p1.setDataPosition(0);
        assertEquals(3, LayoutManagerState.CREATOR.createFromParcel(p1).getOffset());
        p1.recycle();

        // SpatialPolicyBase apply/reset via CardTransformPresets.coverFlow3D().
        final SpatialMotionPolicy cover = CardTransformPresets.coverFlow3D();
        final ItemMotionPose pose = new ItemMotionPose(0, 0f, 0.5f, 1f, 0f, 100f, true, false);
        cover.apply(item, pose);
        cover.reset(item);
    }
}
